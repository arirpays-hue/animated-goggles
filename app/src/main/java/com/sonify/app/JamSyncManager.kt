package com.sonify.app

import android.net.Uri
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class JamRemoteEvent(
    val type: String,
    val senderId: String,
    val senderName: String,
    val sentAtMs: Long,
    val track: Track? = null,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val guestsCanControlQueue: Boolean = true,
    val guestsCanControlVolume: Boolean = false,
    val volumeFraction: Float? = null
)

sealed class ParsedSonifyLink {
    data class JamLink(val code: String, val trackId: String? = null, val startSec: Int = 0) : ParsedSonifyLink()
    data class TrackLink(val videoId: String, val startSec: Int = 0) : ParsedSonifyLink()
    data class PlaylistLink(val playlistId: String) : ParsedSonifyLink()
    data class SearchQuery(val query: String) : ParsedSonifyLink()
}

object SonifyLinkCodec {

    fun buildSmartJamLink(code: String, track: Track?, positionMs: Long): String {
        val cleanCode = code.trim().uppercase()
        if (track == null || track.source != StreamSource.YOUTUBE || track.id.length != 11) {
            return "sonify:jam:$cleanCode"
        }
        val sec = (positionMs / 1000L).coerceAtLeast(0L)
        return "sonify:jam:$cleanCode?v=${track.id}&t=$sec"
    }

    fun buildSmartTrackLink(track: Track, positionMs: Long): String {
        val sec = (positionMs / 1000L).coerceAtLeast(0L)
        return if (sec > 3) "sonify:track:${track.id}?t=$sec" else "sonify:track:${track.id}"
    }

    private fun parseYoutubeTimeSeconds(raw: String?): Int {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return 0
        clean.trimEnd('s', 'S').toIntOrNull()?.let { return it.coerceAtLeast(0) }
        val h = Regex("(\\d+)h", RegexOption.IGNORE_CASE).find(clean)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val m = Regex("(\\d+)m", RegexOption.IGNORE_CASE).find(clean)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val s = Regex("(\\d+)s", RegexOption.IGNORE_CASE).find(clean)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return (h * 3600 + m * 60 + s).coerceAtLeast(0)
    }

    fun parse(rawInput: String): ParsedSonifyLink {
        val input = rawInput.trim().trimEnd('.', ',', '!', '?', ';', ':', ')', ']', '}', '"', '\'', '>')
        if (input.isBlank()) return ParsedSonifyLink.SearchQuery("")

        if (input.startsWith("sonify:jam:", ignoreCase = true)) {
            val after = input.substringAfter("sonify:jam:")
            val code = after.substringBefore("?").trim().uppercase()
            val queryPart = after.substringAfter("?", "")
            val vId = Regex("(?:^|&)v=([a-zA-Z0-9_-]{11})").find(queryPart)?.groupValues?.get(1)
            val tSec = parseYoutubeTimeSeconds(Regex("(?:^|&)t=([^&]+)").find(queryPart)?.groupValues?.get(1))
            if (code.length >= 4) return ParsedSonifyLink.JamLink(code, vId, tSec)
        }

        if (input.startsWith("sonify:track:", ignoreCase = true)) {
            val after = input.substringAfter("sonify:track:")
            val id = after.substringBefore("?").trim()
            val queryPart = after.substringAfter("?", "")
            val tSec = parseYoutubeTimeSeconds(Regex("(?:^|&)t=([^&]+)").find(queryPart)?.groupValues?.get(1))
            if (id.isNotBlank()) return ParsedSonifyLink.TrackLink(id, tSec)
        }

        if (input.startsWith("sonify:playlist:", ignoreCase = true)) {
            val pid = input.substringAfter("sonify:playlist:").substringBefore("?").trim()
            if (pid.isNotBlank()) return ParsedSonifyLink.PlaylistLink(pid)
        }

        if (input.contains("list=", ignoreCase = true) && !input.contains("watch?v=", ignoreCase = true)) {
            val pid = input.substringAfter("list=").substringBefore("&").trim()
            if (pid.isNotBlank()) return ParsedSonifyLink.PlaylistLink(pid)
        }

        if (input.contains("youtu.be/", ignoreCase = true) ||
            input.contains("youtube.com/watch", ignoreCase = true) ||
            input.contains("youtube.com/shorts/", ignoreCase = true)
        ) {
            val uri = runCatching { Uri.parse(input) }.getOrNull()
            val vid = when {
                input.contains("youtu.be/", ignoreCase = true) ->
                    input.substringAfter("youtu.be/").substringBefore("?").substringBefore("/").take(11)
                input.contains("youtube.com/shorts/", ignoreCase = true) ->
                    input.substringAfter("youtube.com/shorts/").substringBefore("?").substringBefore("/").take(11)
                else -> uri?.getQueryParameter("v")?.take(11).orEmpty()
            }
            val tSec = parseYoutubeTimeSeconds(uri?.getQueryParameter("t"))
            if (vid.length == 11) return ParsedSonifyLink.TrackLink(vid, tSec)
        }

        if (input.matches(Regex("^[A-Za-z0-9]{6}$"))) {
            return ParsedSonifyLink.JamLink(input.uppercase())
        }

        return ParsedSonifyLink.SearchQuery(input)
    }
}

class JamSyncManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val streamClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val postClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    val clientId: String = UUID.randomUUID().toString().take(8)
    private var listenJob: Job? = null
    @Volatile private var activeCall: okhttp3.Call? = null
    private val connectionGen = AtomicLong(0L)

    @Volatile private var currentTopic: String = ""
    @Volatile private var currentBaseUrl: String = "https://ntfy.sh"
    @Volatile private var isConnectedFlag: Boolean = false

    private fun sanitizeServerUrl(raw: String): String {
        val cleaned = raw.trim().trimEnd('/')
        return if (cleaned.startsWith("https://", true) || cleaned.startsWith("http://", true)) {
            cleaned
        } else {
            "https://ntfy.sh"
        }
    }

    private fun postToMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block()
        else mainHandler.post(block)
    }

    fun connect(
        roomCode: String,
        serverBaseUrl: String,
        senderName: String,
        onConnectionChanged: (Boolean) -> Unit,
        onEvent: (JamRemoteEvent) -> Unit
    ) {
        disconnect(senderName, sendLeave = false)
        val cleanCode = roomCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (cleanCode.length < 4) return

        val myGen = connectionGen.incrementAndGet()
        currentBaseUrl = sanitizeServerUrl(serverBaseUrl)
        currentTopic = "sonify_jam_v10_$cleanCode"

        listenJob = scope.launch {
            var retryDelayMs = 1500L
            var lastSeenMsgId: String? = null
            val seenIds = LinkedHashSet<String>()

            while (isActive && connectionGen.get() == myGen && currentTopic.isNotBlank()) {
                val sinceParam = lastSeenMsgId?.takeIf { it.isNotBlank() } ?: "45s"
                val url = "$currentBaseUrl/$currentTopic/json?since=$sinceParam"
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Sonify-Jam/12.2")
                    .build()

                try {
                    val call = streamClient.newCall(req)
                    activeCall = call
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) {
                            if (isConnectedFlag && connectionGen.get() == myGen) {
                                isConnectedFlag = false
                                postToMain { if (connectionGen.get() == myGen) onConnectionChanged(false) }
                            }
                            delay(retryDelayMs)
                            retryDelayMs = (retryDelayMs * 2).coerceAtMost(10_000L)
                            return@use
                        }

                        retryDelayMs = 1500L
                        val body = resp.body ?: return@use
                        BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                            while (isActive && connectionGen.get() == myGen) {
                                val line = reader.readLine() ?: break
                                if (line.isBlank()) continue
                                val envelope = runCatching { JSONObject(line) }.getOrNull() ?: continue
                                when (envelope.optString("event")) {
                                    "open" -> {
                                        if (!isConnectedFlag && connectionGen.get() == myGen) {
                                            isConnectedFlag = true
                                            postToMain { if (connectionGen.get() == myGen) onConnectionChanged(true) }
                                            publish(JamRemoteEvent("JOIN", clientId, senderName, System.currentTimeMillis()))
                                        }
                                    }
                                    "message" -> {
                                        val msgId = envelope.optString("id").trim()
                                        if (msgId.isNotBlank()) {
                                            if (msgId in seenIds) continue
                                            seenIds.add(msgId)
                                            if (seenIds.size > 160) {
                                                seenIds.iterator().let { it.next(); it.remove() }
                                            }
                                            lastSeenMsgId = msgId
                                        }
                                        val msgStr = envelope.optString("message")
                                        parsePayload(msgStr)?.let { ev ->
                                            if (ev.senderId != clientId && connectionGen.get() == myGen) {
                                                postToMain { if (connectionGen.get() == myGen) onEvent(ev) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    if (connectionGen.get() != myGen) break
                    if (isConnectedFlag) {
                        isConnectedFlag = false
                        postToMain { if (connectionGen.get() == myGen) onConnectionChanged(false) }
                    }
                    delay(retryDelayMs)
                    retryDelayMs = (retryDelayMs * 2).coerceAtMost(10_000L)
                }
            }
        }
    }

    fun publish(event: JamRemoteEvent) {
        val topic = currentTopic
        val base = currentBaseUrl
        if (topic.isBlank() || (!base.startsWith("https://", true) && !base.startsWith("http://", true))) return

        val payload = JSONObject().apply {
            put("type", event.type)
            put("sid", event.senderId)
            put("sname", event.senderName.take(24))
            put("ts", event.sentAtMs)
            put("pos", event.positionMs)
            put("play", event.isPlaying)
            put("gq", event.guestsCanControlQueue)
            put("gv", event.guestsCanControlVolume)
            event.volumeFraction?.let { put("vol", it.toDouble()) }
            event.track?.let { t ->
                put("track", JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("artist", t.artist)
                    put("art", t.artworkUrl)
                    put("dur", t.durationMs)
                    put("src", t.source.name)
                })
            }
        }.toString()

        scope.launch {
            runCatching {
                val req = Request.Builder()
                    .url("$base/$topic")
                    .post(payload.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .header("User-Agent", "Sonify-Jam/12.2")
                    .build()
                postClient.newCall(req).execute().close()
            }
        }
    }

    fun disconnect(senderName: String = "", sendLeave: Boolean = true) {
        if (sendLeave && currentTopic.isNotBlank() && senderName.isNotBlank()) {
            publish(JamRemoteEvent("LEAVE", clientId, senderName, System.currentTimeMillis()))
        }
        connectionGen.incrementAndGet()
        currentTopic = ""
        isConnectedFlag = false
        runCatching { activeCall?.cancel() }
        activeCall = null
        listenJob?.cancel()
        listenJob = null
    }

    private fun parsePayload(raw: String): JamRemoteEvent? {
        if (!raw.trimStart().startsWith("{")) return null
        return runCatching {
            val o = JSONObject(raw)
            val type = o.optString("type")
            val sid = o.optString("sid")
            if (type.isBlank() || sid.isBlank()) return null

            val trkObj = o.optJSONObject("track")
            val trk = trkObj?.let { t ->
                val id = t.optString("id")
                if (id.isBlank()) null
                else Track(
                    id = id,
                    title = t.optString("title", "Shared Track"),
                    artist = t.optString("artist", "Artist"),
                    artworkUrl = upgradeArtworkUrlGlobal(t.optString("art")),
                    durationMs = t.optLong("dur", 0L),
                    source = runCatching { StreamSource.valueOf(t.optString("src")) }.getOrDefault(StreamSource.YOUTUBE)
                )
            }

            JamRemoteEvent(
                type = type,
                senderId = sid,
                senderName = o.optString("sname", "Guest"),
                sentAtMs = o.optLong("ts", System.currentTimeMillis()),
                track = trk,
                positionMs = o.optLong("pos", 0L),
                isPlaying = o.optBoolean("play", false),
                guestsCanControlQueue = o.optBoolean("gq", true),
                guestsCanControlVolume = o.optBoolean("gv", false),
                volumeFraction = if (o.has("vol")) o.optDouble("vol").toFloat() else null
            )
        }.getOrNull()
    }
}
