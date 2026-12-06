package com.sonify.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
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
        val cleanCode = code.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (track == null || track.source != StreamSource.YOUTUBE || track.id.length != 11) {
            return "sonify://jam/$cleanCode"
        }
        val sec = (positionMs / 1000L).coerceAtLeast(0L)
        return "sonify://jam/$cleanCode?v=${track.id}&t=$sec"
    }

    fun buildSmartTrackLink(track: Track, positionMs: Long): String {
        val sec = (positionMs / 1000L).coerceAtLeast(0L)
        return if (sec > 3) "sonify://track/${track.id}?t=$sec" else "sonify://track/${track.id}"
    }

    fun parse(rawInput: String): ParsedSonifyLink {
        val extracted = SonifyShareLinks.extractFirstLinkFromSharedText(rawInput)
        val input = extracted.trim().trimEnd('.', ',', '!', '?', ';', ':', ')', ']', '}', '"', '\'', '>')
        if (input.isBlank()) return ParsedSonifyLink.SearchQuery("")

        val jamMatch = Regex("(?:sonify://jam/|sonify:jam:|sonify\\.link/jam/)([A-Za-z0-9\\-_]{4,12})", RegexOption.IGNORE_CASE).find(input)
        if (jamMatch != null) {
            val code = jamMatch.groupValues[1].uppercase().replace(Regex("[^A-Z0-9]"), "")
            val vId = SonifyShareLinks.extractQueryParam(input, "v")?.takeIf { it.length == 11 }
            val tSec = SonifyShareLinks.parseTimeSeconds(SonifyShareLinks.extractQueryParam(input, "t"))
            if (code.length >= 4) return ParsedSonifyLink.JamLink(code, vId, tSec)
        }

        val trackMatch = Regex("(?:sonify://track/|sonify:track:|sonify\\.link/track/)([A-Za-z0-9_\\-]{6,})", RegexOption.IGNORE_CASE).find(input)
        if (trackMatch != null) {
            val id = trackMatch.groupValues[1].trim()
            val tSec = SonifyShareLinks.parseTimeSeconds(SonifyShareLinks.extractQueryParam(input, "t"))
            if (id.isNotBlank()) return ParsedSonifyLink.TrackLink(id, tSec)
        }

        val plMatch = Regex("(?:sonify://playlist/|sonify:playlist:|sonify\\.link/playlist/)([^?&#\\s]+)", RegexOption.IGNORE_CASE).find(input)
        if (plMatch != null) {
            val pid = plMatch.groupValues[1].trim()
            if (pid.isNotBlank()) return ParsedSonifyLink.PlaylistLink(pid)
        }

        if (input.contains("list=", ignoreCase = true) && !input.contains("watch?v=", ignoreCase = true)) {
            val pid = SonifyShareLinks.extractQueryParam(input, "list")
                ?: input.substringAfter("list=").substringBefore("&").trim()
            if (pid.isNotBlank()) return ParsedSonifyLink.PlaylistLink(pid)
        }

        if (input.contains("youtu.be/", ignoreCase = true) ||
            input.contains("youtube.com/watch", ignoreCase = true) ||
            input.contains("youtube.com/shorts/", ignoreCase = true) ||
            input.contains("youtube.com/live/", ignoreCase = true)
        ) {
            val vid = when {
                input.contains("youtu.be/", ignoreCase = true) ->
                    input.substringAfter("youtu.be/").substringBefore("?").substringBefore("/").take(11)
                input.contains("youtube.com/shorts/", ignoreCase = true) ->
                    input.substringAfter("youtube.com/shorts/").substringBefore("?").substringBefore("/").take(11)
                input.contains("youtube.com/live/", ignoreCase = true) ->
                    input.substringAfter("youtube.com/live/").substringBefore("?").substringBefore("/").take(11)
                else -> SonifyShareLinks.extractQueryParam(input, "v")?.take(11).orEmpty()
            }
            val tSec = SonifyShareLinks.parseTimeSeconds(
                SonifyShareLinks.extractQueryParam(input, "t") ?: SonifyShareLinks.extractQueryParam(input, "start")
            )
            if (vid.length == 11) return ParsedSonifyLink.TrackLink(vid, tSec)
        }

        val normalizedCode = input.uppercase().replace(Regex("[\\s\\-_]+"), "")
        if (normalizedCode.matches(Regex("^[A-Z0-9]{6}$"))) {
            return ParsedSonifyLink.JamLink(normalizedCode)
        }

        return ParsedSonifyLink.SearchQuery(rawInput.trim())
    }
}

/**
 * Multi-Transport Real-Time Jam Engine:
 * Runs simultaneously over MQTT-over-WebSocket (EMQX / HiveMQ with retained SYNC snapshots),
 * ntfy WebSocket relay, and Direct Local Wi-Fi UDP P2P — all E2E encrypted with AES-256-GCM!
 */
class JamSyncManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mqttClient = MqttWsBrokerClient("jam")
    private val ntfyTransport = NtfyRelayTransport()
    private val lanRelay = LanUdpPeerRelay(port = 45872)

    @Volatile var clientId: String = UUID.randomUUID().toString().take(8)
        private set

    fun setPersistentClientId(id: String) {
        val clean = id.trim()
        if (clean.length >= 6) clientId = clean.take(16)
    }

    private val connectionGen = AtomicLong(0L)
    private val seenEventIds = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var currentRoomCode: String = ""
    @Volatile private var currentBaseUrl: String = "https://ntfy.sh"
    @Volatile private var mqttUp: Boolean = false
    @Volatile private var ntfyUp: Boolean = false
    @Volatile private var lastReportedConnected: Boolean = false
    @Volatile private var statusCallback: ((Boolean) -> Unit)? = null

    private fun mqttTopic(code: String) = "sonify/v13/jam/$code"
    private fun ntfyTopic(code: String) = "sonify_jam_v13_$code"

    private fun notifyAggregatedConnection(myGen: Long) {
        if (connectionGen.get() != myGen) return
        val anyUp = mqttUp || ntfyUp || lanRelay.isActiveNow
        if (anyUp != lastReportedConnected) {
            lastReportedConnected = anyUp
            val cb = statusCallback
            MeshMainThread.post {
                if (connectionGen.get() == myGen) cb?.invoke(anyUp)
            }
        }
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
        currentRoomCode = cleanCode
        currentBaseUrl = ntfyTransport.sanitizeBase(serverBaseUrl)
        statusCallback = onConnectionChanged
        mqttUp = false
        ntfyUp = false
        lastReportedConnected = false
        seenEventIds.clear()

        fun handleRawEncrypted(raw: String) {
            if (connectionGen.get() != myGen) return
            val plain = SonifyRoomCrypto.decrypt(cleanCode, "jam", raw) ?: return
            val parsed = parsePayload(plain) ?: return
            val (evId, ev) = parsed
            if (ev.senderId == clientId) return
            if (evId.isNotBlank() && !seenEventIds.add(evId)) return
            if (seenEventIds.size > 300) seenEventIds.clear()
            MeshMainThread.post {
                if (connectionGen.get() == myGen) onEvent(ev)
            }
        }

        // 1. Direct LAN Wi-Fi UDP P2P (<5ms on same Wi-Fi/Hotspot)
        lanRelay.start { rm, ch, rawPayload ->
            if (ch == "jam" && rm.equals(cleanCode, ignoreCase = true)) {
                handleRawEncrypted(rawPayload)
            }
        }

        // 2. Primary Real-Time MQTT-over-WebSocket (EMQX / HiveMQ)
        mqttClient.start(
            topics = setOf(mqttTopic(cleanCode)),
            onStatus = { up, _ ->
                mqttUp = up
                notifyAggregatedConnection(myGen)
            },
            onMessage = { _, payload ->
                handleRawEncrypted(payload)
            }
        )

        // 3. Secondary ntfy WebSocket Relay
        ntfyTransport.connectTopic(
            topic = ntfyTopic(cleanCode),
            serverBaseUrl = currentBaseUrl,
            defaultSince = "90s",
            onStatus = { up ->
                ntfyUp = up
                notifyAggregatedConnection(myGen)
            },
            onPayload = { payload ->
                handleRawEncrypted(payload)
            }
        )
    }

    fun publish(event: JamRemoteEvent, onResult: ((Boolean) -> Unit)? = null) {
        val code = currentRoomCode
        val base = currentBaseUrl
        if (code.length < 4) {
            onResult?.let { cb -> MeshMainThread.post { cb(false) } }
            return
        }

        val eventId = UUID.randomUUID().toString().replace("-", "").take(12)
        val plain = JSONObject().apply {
            put("eid", eventId)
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

        val encrypted = SonifyRoomCrypto.encrypt(code, "jam", plain)
        val shouldRetain = event.type == "SYNC" || event.type == "PLAY" || event.type == "PAUSE"

        scope.launch {
            val lanOk = lanRelay.broadcast(code, "jam", encrypted)
            val mqttOk = mqttClient.publish(mqttTopic(code), encrypted, retain = shouldRetain)
            val ntfyOk = ntfyTransport.postBlocking(ntfyTopic(code), base, encrypted)
            val anyDelivered = mqttOk || ntfyOk || lanOk
            onResult?.let { cb -> MeshMainThread.post { cb(anyDelivered) } }
        }
    }

    fun disconnect(senderName: String = "", sendLeave: Boolean = true) {
        if (sendLeave && currentRoomCode.length >= 4 && senderName.isNotBlank()) {
            publish(JamRemoteEvent("LEAVE", clientId, senderName, System.currentTimeMillis()))
        }
        connectionGen.incrementAndGet()
        currentRoomCode = ""
        mqttUp = false
        ntfyUp = false
        lastReportedConnected = false
        statusCallback = null
        mqttClient.stop()
        ntfyTransport.disconnect()
        lanRelay.stop()
    }

    private fun parsePayload(raw: String): Pair<String, JamRemoteEvent>? {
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

            val eid = o.optString("eid", "${sid}_${type}_${o.optLong("ts")}")
            eid to JamRemoteEvent(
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
