package com.sonify.app

import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Cloudless real-time friend chat relay over ntfy.sh NDJSON streams:
 * - Uses `/json?since=12h` (instead of flaky SSE 10m) so messages sent while chat was closed are NEVER missed.
 * - Uses a persistent client ID so app restarts never echo your own messages back as foreign messages.
 * - Verifies HTTP delivery on every message, auto-retries once on transient failure, and reports failure to UI.
 */
class CloudlessChatSync {
    @Volatile var clientId: String = UUID.randomUUID().toString().take(8)
        private set

    fun setPersistentClientId(id: String) {
        val clean = id.trim()
        if (clean.length >= 6) clientId = clean.take(16)
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private val streamClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val postClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    private var listenJob: Job? = null
    @Volatile private var activeCall: Call? = null
    private val connectionGen = AtomicLong(0L)
    @Volatile private var activeRoom: String = ""
    @Volatile private var activeBaseUrl: String = "https://ntfy.sh"
    @Volatile private var isConnectedFlag: Boolean = false
    private val lastEventIdByRoom = ConcurrentHashMap<String, String>()

    private fun topicFor(roomCode: String): String {
        val clean = roomCode.uppercase().replace(Regex("[^A-Z0-9]"), "")
        return "sonify_chat_v11_$clean"
    }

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
        scope: CoroutineScope,
        roomCode: String,
        serverBaseUrl: String,
        forceReconnect: Boolean = false,
        onConnectedChanged: (Boolean) -> Unit,
        onMessage: (ChatMessage) -> Unit
    ) {
        val cleanCode = roomCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (cleanCode.length < 4) {
            disconnect()
            postToMain { onConnectedChanged(false) }
            return
        }
        val base = sanitizeServerUrl(serverBaseUrl)
        if (!forceReconnect && activeRoom == cleanCode && activeBaseUrl == base && listenJob?.isActive == true) return

        disconnect()
        val myGen = connectionGen.incrementAndGet()
        activeRoom = cleanCode
        activeBaseUrl = base
        isConnectedFlag = false

        listenJob = scope.launch(Dispatchers.IO) {
            var retryDelayMs = 1_800L
            val seenEventIds = LinkedHashSet<String>()

            while (isActive && connectionGen.get() == myGen && activeRoom == cleanCode) {
                val sinceParam = lastEventIdByRoom[cleanCode]?.takeIf { it.isNotBlank() } ?: "12h"
                val url = "$base/${topicFor(cleanCode)}/json?since=$sinceParam"
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Sonify-Chat/12.3")
                        .build()
                    val call = streamClient.newCall(req)
                    activeCall = call
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) {
                            if (isConnectedFlag && connectionGen.get() == myGen) {
                                isConnectedFlag = false
                                postToMain { if (connectionGen.get() == myGen) onConnectedChanged(false) }
                            }
                            delay(retryDelayMs)
                            retryDelayMs = (retryDelayMs * 2).coerceAtMost(12_000L)
                            return@use
                        }

                        retryDelayMs = 1_800L
                        val bodyStream = resp.body?.byteStream() ?: return@use
                        BufferedReader(InputStreamReader(bodyStream, Charsets.UTF_8)).use { reader ->
                            var line: String? = null
                            while (isActive && connectionGen.get() == myGen && reader.readLine().also { line = it } != null) {
                                val raw = line?.trim().orEmpty()
                                if (raw.isBlank() || !raw.startsWith("{")) continue
                                runCatching {
                                    val envelope = JSONObject(raw)
                                    when (envelope.optString("event")) {
                                        "open", "keepalive" -> {
                                            if (!isConnectedFlag && connectionGen.get() == myGen) {
                                                isConnectedFlag = true
                                                postToMain { if (connectionGen.get() == myGen) onConnectedChanged(true) }
                                            }
                                        }
                                        "message" -> {
                                            if (!isConnectedFlag && connectionGen.get() == myGen) {
                                                isConnectedFlag = true
                                                postToMain { if (connectionGen.get() == myGen) onConnectedChanged(true) }
                                            }
                                            val envId = envelope.optString("id").trim()
                                            if (envId.isNotBlank()) {
                                                if (envId in seenEventIds) return@runCatching
                                                seenEventIds.add(envId)
                                                if (seenEventIds.size > 240) {
                                                    seenEventIds.iterator().let { it.next(); it.remove() }
                                                }
                                                lastEventIdByRoom[cleanCode] = envId
                                            }
                                            val payloadStr = envelope.optString("message")
                                            if (payloadStr.isBlank() || !payloadStr.trimStart().startsWith("{")) return@runCatching
                                            val o = JSONObject(payloadStr)
                                            if (o.optString("cid") == clientId) return@runCatching
                                            val trackObj = o.optJSONObject("trk")
                                            val trk = trackObj?.let { tObj ->
                                                val tid = tObj.optString("id").trim()
                                                if (tid.isBlank()) null
                                                else Track(
                                                    id = tid,
                                                    title = tObj.optString("t"),
                                                    artist = tObj.optString("a"),
                                                    artworkUrl = upgradeArtworkUrlGlobal(tObj.optString("art")),
                                                    durationMs = tObj.optLong("d", 0L),
                                                    source = runCatching { StreamSource.valueOf(tObj.optString("src", StreamSource.YOUTUBE.name)) }
                                                        .getOrDefault(StreamSource.YOUTUBE)
                                                )
                                            }
                                            val ts = o.optInt("tSec", -1)
                                            val msg = ChatMessage(
                                                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                                                friendThread = "",
                                                sender = o.optString("sender", "").trim(),
                                                text = o.optString("text", ""),
                                                sharedTrack = trk,
                                                sharedPlaylistName = o.optString("plName").takeIf { it.isNotBlank() },
                                                sharedPlaylistCode = o.optString("plCode").takeIf { it.isNotBlank() },
                                                sharedJamCode = o.optString("jam").takeIf { it.isNotBlank() },
                                                trackTimestampSec = if (ts >= 0) ts else null,
                                                timestampMs = o.optLong("ts", System.currentTimeMillis()),
                                                isFromMe = false,
                                                sharedBlendCode = o.optString("blend").takeIf { it.isNotBlank() },
                                                deliveryFailed = false
                                            )
                                            if (connectionGen.get() == myGen) {
                                                postToMain { if (connectionGen.get() == myGen) onMessage(msg) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    if (connectionGen.get() != myGen) break
                    if (isConnectedFlag) {
                        isConnectedFlag = false
                        postToMain { if (connectionGen.get() == myGen) onConnectedChanged(false) }
                    }
                    delay(retryDelayMs)
                    retryDelayMs = (retryDelayMs * 2).coerceAtMost(12_000L)
                }
            }
            if (connectionGen.get() == myGen) {
                isConnectedFlag = false
                postToMain { if (connectionGen.get() == myGen) onConnectedChanged(false) }
            }
        }
    }

    fun send(
        scope: CoroutineScope,
        roomCode: String,
        serverBaseUrl: String,
        msg: ChatMessage,
        onResult: ((Boolean) -> Unit)? = null
    ) {
        val cleanCode = roomCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (cleanCode.length < 4) {
            onResult?.let { cb -> postToMain { cb(false) } }
            return
        }
        val base = sanitizeServerUrl(serverBaseUrl)
        scope.launch(Dispatchers.IO) {
            val payload = JSONObject().apply {
                put("cid", clientId)
                put("id", msg.id)
                put("sender", msg.sender.take(28))
                put("text", msg.text.take(1200))
                put("ts", msg.timestampMs)
                put("tSec", msg.trackTimestampSec ?: -1)
                put("plName", msg.sharedPlaylistName?.take(48) ?: "")
                put("plCode", msg.sharedPlaylistCode ?: "")
                put("jam", msg.sharedJamCode ?: "")
                put("blend", msg.sharedBlendCode ?: "")
                msg.sharedTrack?.let { t ->
                    put("trk", JSONObject().apply {
                        put("id", t.id)
                        put("t", t.title.take(120))
                        put("a", t.artist.take(80))
                        put("art", t.artworkUrl)
                        put("d", t.durationMs)
                        put("src", t.source.name)
                    })
                }
            }.toString()

            var delivered = false
            for (attempt in 0..1) {
                val ok = runCatching {
                    val req = Request.Builder()
                        .url("$base/${topicFor(cleanCode)}")
                        .post(payload.toRequestBody("text/plain; charset=utf-8".toMediaType()))
                        .header("User-Agent", "Sonify-Chat/12.3")
                        .build()
                    postClient.newCall(req).execute().use { it.isSuccessful }
                }.getOrDefault(false)
                if (ok) {
                    delivered = true
                    break
                }
                if (attempt == 0) delay(900L)
            }
            onResult?.let { cb -> postToMain { cb(delivered) } }
        }
    }

    fun disconnect() {
        connectionGen.incrementAndGet()
        activeRoom = ""
        isConnectedFlag = false
        runCatching { activeCall?.cancel() }
        activeCall = null
        listenJob?.cancel()
        listenJob = null
    }
}

// ---------- Persistent Client ID & Deleted/Cleared Message Guards ----------
internal fun AppViewModel.ensureSocialClientId(): String {
    val saved = prefs.getString("sonify_social_client_id", "").orEmpty().trim()
    val id = if (saved.length >= 6) saved else UUID.randomUUID().toString().replace("-", "").take(10).also {
        prefs.edit().putString("sonify_social_client_id", it).apply()
    }
    chatSync.setPersistentClientId(id)
    jamSync.setPersistentClientId(id)
    return id
}

private fun AppViewModel.getDeletedChatMsgIds(): Set<String> =
    prefs.getStringSet("deleted_chat_msg_ids", emptySet())?.toSet() ?: emptySet()

private fun AppViewModel.recordDeletedChatMsgId(msgId: String) {
    if (msgId.isBlank()) return
    val next = (getDeletedChatMsgIds() + msgId).toList().takeLast(120).toSet()
    prefs.edit().putStringSet("deleted_chat_msg_ids", next).apply()
}

private fun AppViewModel.getRoomClearedAtMs(roomCode: String): Long {
    val clean = roomCode.trim().uppercase()
    if (clean.isBlank()) return 0L
    return prefs.getLong("chat_room_cleared_$clean", 0L)
}

private fun AppViewModel.markRoomClearedNow(roomCode: String) {
    val clean = roomCode.trim().uppercase()
    if (clean.isBlank()) return
    prefs.edit().putLong("chat_room_cleared_$clean", System.currentTimeMillis()).apply()
}

// ---------- Podcast Episode Comments ----------
fun AppViewModel.addPodcastComment(trackId: String, text: String, includeTimestamp: Boolean) {
    val clean = text.trim()
    if (clean.isBlank()) return
    val s = _uiState.value.strings
    val tsSec = if (includeTimestamp) (_uiState.value.positionMs / 1000L).toInt() else null
    val comment = PodcastComment(
        author = effectiveJamName(),
        text = clean,
        timeAgo = s.t("עכשיו", "Just now"),
        likes = 1,
        timestampSec = tsSec
    )
    val curMap = _uiState.value.podcastComments.toMutableMap()
    val updatedList = (listOf(comment) + curMap[trackId].orEmpty()).take(40)
    curMap[trackId] = updatedList
    prefs.edit().putString("podcast_comments", AppStatePersistence.encodePodcastComments(curMap)).apply()
    _uiState.update { it.copy(podcastComments = curMap, statusMessage = s.t("התגובה פורסמה!", "Comment posted!")) }
}

fun AppViewModel.likePodcastComment(trackId: String, commentId: String) {
    val curMap = _uiState.value.podcastComments.toMutableMap()
    val list = curMap[trackId] ?: return
    curMap[trackId] = list.map { if (it.id == commentId) it.copy(likes = it.likes + 1) else it }
    prefs.edit().putString("podcast_comments", AppStatePersistence.encodePodcastComments(curMap)).apply()
    _uiState.update { it.copy(podcastComments = curMap) }
}

// ---------- Cloudless Friend Blend, Live Jam & Real Cloudless Live Chat Rooms ----------
fun AppViewModel.effectiveJamName(): String {
    val custom = _uiState.value.settings.jamUserDisplayName.trim()
    return if (custom.isNotBlank()) custom else _uiState.value.strings.t("אתה", "You")
}

fun AppViewModel.updateDisplayNameQuick(newName: String) {
    val clean = newName.trim().take(24)
    val cur = _uiState.value.settings
    updateSettings(cur.copy(jamUserDisplayName = clean))
    val s = _uiState.value.strings
    notifyStatus(
        if (clean.isNotBlank()) s.t("שם התצוגה שלך עודכן ל-\"$clean\"", "Display name set to \"$clean\"")
        else s.t("שם התצוגה אופס", "Display name cleared")
    )
}

fun AppViewModel.buildMyBlendTasteCode(): String {
    val st = _uiState.value
    val appCtx = getApplication<Application>()
    val myArtists = PersonalTasteAiEngine.computeRankedTasteArtists(
        context = appCtx,
        likedTracks = st.likedTracks,
        recentTracks = st.recentTracks,
        followedArtists = st.followedArtists,
        stats = st.stats,
        excludedArtists = st.excludedArtistsFromTaste
    ).map { it.name }.take(10)

    val myTrackIds = PersonalTasteAiEngine.pickBestRadioSeedTracks(
        context = appCtx,
        likedTracks = st.likedTracks,
        recentTracks = st.recentTracks,
        stats = st.stats,
        limit = 8
    ).map { it.id }.ifEmpty {
        (st.likedTracks + st.recentTracks + st.playlists.flatMap { it.tracks })
            .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 }
            .map { it.id }
            .distinct()
            .take(8)
    }
    return BlendTasteCodec.encodeTaste(effectiveJamName(), myArtists, myTrackIds)
}

fun AppViewModel.createBlend(friendName: String) {
    createBlendFromFriendCode(friendCodeOrName = friendName, manualArtists = "")
}

fun AppViewModel.createBlendFromFriendCode(friendCodeOrName: String, manualArtists: String = "") {
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        _uiState.update {
            it.copy(
                showCreateSheet = false,
                statusMessage = s.t("יצירת Blend דורשת חיבור לאינטרנט", "Creating a Blend requires internet")
            )
        }
        return
    }
    val decoded = BlendTasteCodec.decodeTaste(friendCodeOrName)
    val rawNameClean = if (decoded != null) decoded.name else {
        friendCodeOrName.trim()
            .takeUnless { it.contains("sonify", true) || it.contains("http", true) }
            .orEmpty()
    }
    val friendName = rawNameClean.ifBlank { s.t("חבר", "Friend") }
    val friendArtists = decoded?.artists?.takeIf { it.isNotEmpty() }
        ?: manualArtists.split(",", "،", "\n").map { it.trim() }.filter { it.length >= 2 }
    val friendTrackIds = decoded?.trackIds.orEmpty()

    _uiState.update {
        it.copy(
            showCreateSheet = false,
            isBuildingAiPlaylist = true,
            statusMessage = s.t("ממזג טעם מוזיקלי עם $friendName...", "Blending music taste with $friendName...")
        )
    }

    viewModelScope.launch {
        val appCtx = getApplication<Application>()
        val myRankedArtists = PersonalTasteAiEngine.computeRankedTasteArtists(
            context = appCtx,
            likedTracks = st.likedTracks,
            recentTracks = st.recentTracks,
            followedArtists = st.followedArtists,
            stats = st.stats,
            excludedArtists = st.excludedArtistsFromTaste
        ).map { it.name.lowercase().trim() }.toSet()

        val friendTracks = coroutineScope {
            val idJobs = friendTrackIds.take(8).map { id -> async(Dispatchers.IO) { runCatching { repo.fetchTrackMetadataById(id) }.getOrNull() } }
            val artJobs = friendArtists.take(4).map { a -> async(Dispatchers.IO) { runCatching { repo.searchTracks(a, st.settings, maxResults = 6) }.getOrDefault(emptyList()) } }
            (idJobs.awaitAll().filterNotNull() + artJobs.awaitAll().flatten())
        }

        val myPool = filterByTaste(
            (st.likedTracks.take(12) + st.recentTracks.take(8) + st.playlists.flatMap { it.tracks }.take(8) + st.trendingSongs.take(8))
                .filterNot { it.isPodcastOrAudiobook }
                .distinctBy { it.id }
        )
        val fallbackPool = if (friendTracks.isEmpty() || myPool.size < 4) {
            runCatching { repo.searchTracks("top hits 2026", st.settings, maxResults = 16) }.getOrDefault(emptyList())
        } else emptyList()

        val friendUnique = filterByTaste((friendTracks + fallbackPool).distinctBy { it.id })
        val merged = mutableListOf<Track>()
        val maxLen = maxOf(myPool.size, friendUnique.size)
        for (i in 0 until maxLen) {
            myPool.getOrNull(i)?.let { t -> if (merged.none { it.id == t.id }) merged.add(t) }
            friendUnique.getOrNull(i)?.let { t -> if (merged.none { it.id == t.id }) merged.add(t) }
            if (merged.size >= 28) break
        }

        if (merged.isEmpty()) {
            _uiState.update {
                it.copy(
                    isBuildingAiPlaylist = false,
                    statusMessage = s.t("לא הצלחנו לבנות Blend כרגע — בדוק את החיבור לאינטרנט", "Could not build Blend right now — check internet")
                )
            }
            return@launch
        }

        val overlapCount = friendArtists.count { fa -> myRankedArtists.any { ma -> ma.contains(fa.lowercase()) || fa.lowercase().contains(ma) } }
        val match = if (friendArtists.isNotEmpty()) {
            (68 + (overlapCount * 30 / friendArtists.size.coerceAtLeast(1))).coerceIn(68, 99)
        } else (76..95).random()

        val desc = buildString {
            append("${s.t("התאמה מוזיקלית", "Taste Match")}: $match%")
            if (friendArtists.isNotEmpty()) append(" • ${friendArtists.take(3).joinToString(", ")}")
        }
        val pl = Playlist(
            name = "Blend • ${effectiveJamName()} + $friendName",
            creator = "Blend",
            description = desc,
            coverUrl = merged.firstOrNull()?.artworkUrl ?: "",
            customCoverBgHex = 0xFF9C27B0,
            tracks = merged,
            isBlend = true,
            blendMatchPercent = match,
            aiStyleTag = "BLEND"
        )
        savePlaylists(listOf(pl) + _uiState.value.playlists)
        _uiState.update {
            it.copy(
                isBuildingAiPlaylist = false,
                openedPlaylist = pl,
                selectedTab = MainTab.LIBRARY,
                statusMessage = "Blend • $match% (${merged.size} ${s.songs})"
            )
        }
    }
}

fun AppViewModel.startJamSession(openDevicesSheet: Boolean = true) {
    ensureSocialClientId()
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        notifyStatus(s.t("Jam חי דורש חיבור לאינטרנט — כבה מצב אופליין", "Live Jam requires internet — disable Offline Mode"))
        return
    }
    val code = UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
    val smartUrl = SonifyShareLinks.jamUrl(code, st.currentTrack, st.positionMs)
    val hostLabel = "${effectiveJamName()} (${s.t("מארח", "Host")})"

    _uiState.update {
        it.copy(
            jamState = JamState(
                active = true, code = code, joinUrl = smartUrl, isHost = true,
                guestsCanControlQueue = true, guestsCanControlVolume = false,
                participants = listOf(hostLabel),
                liveConnected = false,
                syncStatus = if (it.settings.jamLiveSyncEnabled) s.t("מתחבר לחדר חי...", "Connecting live room...") else s.t("מצב קישור מקומי", "Local link mode")
            ),
            showCreateSheet = false,
            showDevicesSheet = if (openDevicesSheet) true else it.showDevicesSheet,
            statusMessage = "Jam • $code"
        )
    }
    if (st.settings.jamLiveSyncEnabled) connectLiveJamRoom(code, isHost = true)
}

fun AppViewModel.joinJamByCode(rawCode: String, initialVideoId: String? = null, initialStartSec: Int = 0) {
    ensureSocialClientId()
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        notifyStatus(s.t("הצטרפות ל-Jam דורשת חיבור לאינטרנט", "Joining Jam requires internet"))
        return
    }
    val extracted = SonifyShareLinks.extractFirstLinkFromSharedText(rawCode)
    val parsed = SonifyLinkCodec.parse(extracted)
    val urlCodeFallback = Regex("(?:sonify\\.link/jam/|sonify://jam/|sonify:jam:)([A-Za-z0-9\\-_]+)", RegexOption.IGNORE_CASE)
        .find(extracted)?.groupValues?.get(1)?.uppercase()?.replace(Regex("[^A-Z0-9]"), "")
    val (code, vid, sec) = when (parsed) {
        is ParsedSonifyLink.JamLink -> Triple(parsed.code, initialVideoId ?: parsed.trackId, if (initialStartSec > 0) initialStartSec else parsed.startSec)
        else -> Triple(
            urlCodeFallback ?: extracted.trim().uppercase().replace(Regex("[^A-Z0-9]"), ""),
            initialVideoId,
            initialStartSec
        )
    }
    if (code.length < 4) {
        notifyStatus(s.t("קוד Jam לא תקין — הזן קוד של 6 תווים או קישור הזמנה", "Invalid Jam code — enter a 6-character code or invite link"))
        return
    }
    if (st.jamState.active && st.jamState.code.equals(code, ignoreCase = true)) {
        forceSyncJamNow()
        return
    }

    _uiState.update {
        it.copy(
            jamState = JamState(
                active = true, code = code, joinUrl = SonifyShareLinks.jamUrl(code), isHost = false,
                guestsCanControlQueue = true,
                participants = listOf(s.t("מארח ה-Jam", "Jam Host"), effectiveJamName()),
                liveConnected = false,
                syncStatus = if (it.settings.jamLiveSyncEnabled) s.t("מתחבר למארח...", "Syncing with host...") else s.t("קישור בלבד", "Link snapshot")
            ),
            showCreateSheet = false,
            statusMessage = s.t("הצטרפת ל-Jam ($code)!", "Joined Jam ($code)!")
        )
    }

    if (!vid.isNullOrBlank() && vid.length == 11) {
        viewModelScope.launch {
            val realTrack = repo.fetchTrackMetadataById(vid)
            playTrack(realTrack, listOf(realTrack), startAtMs = sec * 1000L, fromRemoteJam = true)
        }
    }

    if (st.settings.jamLiveSyncEnabled) connectLiveJamRoom(code, isHost = false)
}

fun AppViewModel.forceSyncJamNow() {
    val st = _uiState.value
    val s = st.strings
    if (!st.jamState.active) return
    if (st.settings.offlineMode) {
        notifyStatus(s.t("מצב אופליין פעיל — לא ניתן לסנכרן Jam", "Offline mode active — cannot sync Jam"))
        return
    }
    if (!st.jamState.liveConnected) {
        connectLiveJamRoom(st.jamState.code, isHost = st.jamState.isHost)
        notifyStatus(s.t("מתחבר מחדש לחדר ה-Jam...", "Reconnecting to Jam room..."))
        return
    }
    if (st.jamState.isHost) {
        publishJamState("SYNC", bypassCooldown = true)
        notifyStatus(s.t("מצב הניגון שודר לכל המשתתפים!", "Synced playback to all participants!"))
    } else {
        jamSync.publish(JamRemoteEvent("REQ_SYNC", jamSync.clientId, effectiveJamName(), System.currentTimeMillis()))
        notifyStatus(s.t("מבקש סנכרון עדכני מהמארח...", "Requesting fresh sync from host..."))
    }
}

private fun AppViewModel.connectLiveJamRoom(code: String, isHost: Boolean) {
    ensureSocialClientId()
    val st = _uiState.value
    val myName = effectiveJamName()
    jamSync.connect(
        roomCode = code,
        serverBaseUrl = st.settings.jamSyncServerUrl,
        senderName = myName,
        onConnectionChanged = { connected ->
            viewModelScope.launch {
                val s = _uiState.value.strings
                _uiState.update { cur ->
                    if (!cur.jamState.active) cur
                    else cur.copy(
                        jamState = cur.jamState.copy(
                            liveConnected = connected,
                            syncStatus = if (connected) s.liveJamConnected else s.t("מתחבר מחדש...", "Reconnecting...")
                        )
                    )
                }
                if (connected) {
                    if (isHost) publishJamState("SYNC", bypassCooldown = true)
                    else jamSync.publish(JamRemoteEvent("JOIN", jamSync.clientId, myName, System.currentTimeMillis()))
                }
            }
        },
        onEvent = { ev -> viewModelScope.launch { handleIncomingJamEvent(ev) } }
    )
}

internal fun AppViewModel.publishJamState(
    type: String,
    trackOverride: Track? = null,
    posOverride: Long? = null,
    playingOverride: Boolean? = null,
    volumeOverride: Float? = null,
    bypassCooldown: Boolean = false
) {
    val st = _uiState.value
    if (!st.jamState.active || !st.settings.jamLiveSyncEnabled || st.settings.offlineMode) return
    if (!bypassCooldown && (isApplyingRemoteJam || System.currentTimeMillis() < ignoreLocalJamBroadcastUntilMs)) return
    // Guests cannot broadcast playback/seek events when host disabled guest queue control
    if (!st.jamState.isHost && type != "VOLUME" && type != "JOIN" && type != "REQ_SYNC" && type != "LEAVE" && !st.jamState.guestsCanControlQueue) {
        return
    }
    jamSync.publish(
        JamRemoteEvent(
            type = type,
            senderId = jamSync.clientId,
            senderName = effectiveJamName(),
            sentAtMs = System.currentTimeMillis(),
            track = trackOverride ?: st.currentTrack,
            positionMs = posOverride ?: st.positionMs,
            isPlaying = playingOverride ?: st.isPlaying,
            guestsCanControlQueue = st.jamState.guestsCanControlQueue,
            guestsCanControlVolume = st.jamState.guestsCanControlVolume,
            volumeFraction = volumeOverride
        )
    )
}

private fun AppViewModel.handleIncomingJamEvent(ev: JamRemoteEvent) {
    val st = _uiState.value
    if (!st.jamState.active) return

    if (ev.senderName.isNotBlank() && ev.senderName != "אתה" && ev.senderName != "You") {
        _uiState.update { cur ->
            val list = when (ev.type) {
                "LEAVE" -> cur.jamState.participants.filterNot { it == ev.senderName }
                else -> (cur.jamState.participants + ev.senderName).distinct()
            }
            cur.copy(jamState = cur.jamState.copy(participants = list))
        }
    }

    if (ev.type == "JOIN" || ev.type == "REQ_SYNC") {
        if (st.jamState.isHost) publishJamState("SYNC", bypassCooldown = true)
        return
    }
    if (ev.type == "LEAVE") return

    if (!st.jamState.isHost) {
        _uiState.update { cur ->
            cur.copy(
                jamState = cur.jamState.copy(
                    guestsCanControlQueue = ev.guestsCanControlQueue,
                    guestsCanControlVolume = ev.guestsCanControlVolume
                )
            )
        }
    }

    isApplyingRemoteJam = true
    ignoreLocalJamBroadcastUntilMs = System.currentTimeMillis() + 1_100L
    try {
        if (ev.type == "VOLUME") {
            if (ev.volumeFraction != null && (st.jamState.isHost || st.jamState.guestsCanControlVolume)) {
                audioEngine.setSystemVolumeFraction(ev.volumeFraction)
            }
            return
        }

        // Enforce Host permission: ignore guest playback/queue commands when guestsCanControlQueue is disabled!
        if (st.jamState.isHost && !st.jamState.guestsCanControlQueue) {
            return
        }

        val latencyMs = (System.currentTimeMillis() - ev.sentAtMs).coerceIn(0L, 4_000L)
        val targetPos = (ev.positionMs + if (ev.isPlaying) latencyMs else 0L).coerceAtLeast(0L)
        val toleranceMs = st.settings.jamSyncToleranceSec.coerceIn(1, 10) * 1000L

        val remoteTrack = ev.track
        if (remoteTrack != null && remoteTrack.id != st.currentTrack?.id) {
            playTrack(
                track = remoteTrack,
                list = listOf(remoteTrack),
                startAtMs = targetPos,
                fromRemoteJam = true,
                autoPlay = ev.isPlaying
            )
        } else if (!st.isResolvingStream) {
            val drift = abs(st.positionMs - targetPos)
            if (ev.type == "SEEK" || drift > toleranceMs) {
                seekTo(targetPos)
            }
            if (ev.type == "PLAY" || ev.type == "PAUSE" || ev.type == "SYNC") {
                if (ev.isPlaying != st.isPlaying || ev.isPlaying != audioEngine.isCurrentlyPlaying()) {
                    setPlayingExplicit(ev.isPlaying)
                }
            }
        }
    } finally {
        isApplyingRemoteJam = false
    }
}

fun AppViewModel.endJamSession() {
    jamSync.disconnect(effectiveJamName(), sendLeave = true)
    _uiState.update { it.copy(jamState = JamState(), statusMessage = it.strings.t("סשן ה-Jam הסתיים", "Jam session ended")) }
}

fun AppViewModel.toggleJamPermission(perm: String) {
    val curJam = _uiState.value.jamState
    if (!curJam.isHost) {
        notifyStatus(_uiState.value.strings.t("רק מארח ה-Jam יכול לשנות הרשאות", "Only the Jam host can change permissions"))
        return
    }
    _uiState.update { st ->
        val j = st.jamState
        st.copy(
            jamState = when (perm) {
                "queue" -> j.copy(guestsCanControlQueue = !j.guestsCanControlQueue)
                "volume" -> j.copy(guestsCanControlVolume = !j.guestsCanControlVolume)
                else -> j
            }
        )
    }
    publishJamState("SYNC", bypassCooldown = true)
}

fun AppViewModel.setVolumeFromDevicesSheet(fraction: Float) {
    audioEngine.setSystemVolumeFraction(fraction)
    val st = _uiState.value
    if (st.jamState.active && (st.jamState.isHost || st.jamState.guestsCanControlVolume)) {
        publishJamState("VOLUME", volumeOverride = fraction)
    }
}

fun AppViewModel.inviteFriendToJam(friendName: String) {
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        notifyStatus(s.t("הזמנה ל-Jam דורשת חיבור לאינטרנט", "Jam invites require internet"))
        return
    }
    val jam = st.jamState
    if (!jam.active) startJamSession(openDevicesSheet = false)
    val activeJam = _uiState.value.jamState
    if (!activeJam.active) return

    val isLocalNotes = friendName == "כללי"
    if (!isLocalNotes && friendName !in activeJam.participants) {
        _uiState.update { it.copy(jamState = activeJam.copy(participants = activeJam.participants + friendName)) }
    }
    sendMessage(
        text = if (isLocalNotes) {
            s.t("חדר Jam חי מוכן לשיתוף! קוד: ${activeJam.code}", "Live Jam room ready to share! Code: ${activeJam.code}")
        } else {
            s.t("הזמנתי אותך ל-Jam חי! קוד: ${activeJam.code}", "Invited you to a Live Jam! Code: ${activeJam.code}")
        },
        friendThread = friendName,
        sharedJamCode = activeJam.code
    )
    if (isLocalNotes) {
        notifyStatus(s.t("נוצר כרטיס Jam בפתקים — לחץ שתף כדי לשלוח לחבר או פתח חדר צ'אט חי", "Jam card saved — tap Share to send to a friend or open a live room"))
    }
}

// ---------- Cloudless Real-Time Friend Chat ----------
fun AppViewModel.selectChatFriend(name: String) {
    _uiState.update { it.copy(activeChatFriend = name) }
    connectActiveChatFriendIfRoom()
}

fun AppViewModel.reconnectActiveChatRoom() {
    connectActiveChatFriendIfRoom(forceReconnect = true)
}

fun AppViewModel.createLiveChatRoom(friendName: String): String {
    ensureSocialClientId()
    val cleanName = friendName.trim().ifBlank { _uiState.value.strings.t("חדר חברים", "Friends Room") }
    val existing = _uiState.value.friends.firstOrNull { it.name.equals(cleanName, true) && it.roomCode.isNotBlank() }
    val roomCode = existing?.roomCode ?: UUID.randomUUID().toString().replace("-", "").take(6).uppercase()
    val updatedFriend = FriendProfile(cleanName, _uiState.value.strings.t("חדר צ'אט חי • $roomCode", "Live Chat Room • $roomCode"), true, roomCode)
    val updatedList = (listOf(updatedFriend) + _uiState.value.friends.filterNot { it.name.equals(cleanName, true) }).take(25)
    prefs.edit().putString("friends_v11", AppStatePersistence.encodeFriends(updatedList)).apply()
    _uiState.update {
        it.copy(
            friends = updatedList,
            activeChatFriend = cleanName,
            statusMessage = it.strings.t("חדר הצ'אט \"$cleanName\" נפתח (קוד: $roomCode)", "Live chat room opened ($roomCode)")
        )
    }
    connectActiveChatFriendIfRoom(forceReconnect = true)
    return roomCode
}

fun AppViewModel.joinLiveChatRoom(rawCode: String, friendName: String = "") {
    ensureSocialClientId()
    val s = _uiState.value.strings
    val cleanCode = rawCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "").take(10)
    if (cleanCode.length < 4) {
        notifyStatus(s.t("קוד חדר לא תקין — הזן קוד של 6 תווים או הדבק קישור", "Invalid room code — enter 6 characters or paste an invite link"))
        return
    }
    val existing = _uiState.value.friends.firstOrNull { it.roomCode.equals(cleanCode, true) }
    val name = existing?.name ?: friendName.trim().takeUnless { it == "אתה" || it == "You" }?.ifBlank { null } ?: "חדר $cleanCode"
    val updatedFriend = FriendProfile(name, s.t("מחובר לחדר חי • $cleanCode", "Live Room • $cleanCode"), true, cleanCode)
    val updatedList = (listOf(updatedFriend) + _uiState.value.friends.filterNot { it.name.equals(name, true) || it.roomCode.equals(cleanCode, true) }).take(25)
    prefs.edit().putString("friends_v11", AppStatePersistence.encodeFriends(updatedList)).apply()
    _uiState.update {
        it.copy(
            friends = updatedList,
            activeChatFriend = name,
            statusMessage = s.t("הצטרפת לחדר הצ'אט החי ($cleanCode)!", "Joined live chat room ($cleanCode)!")
        )
    }
    connectActiveChatFriendIfRoom(forceReconnect = true)
}

fun AppViewModel.renameFriend(oldName: String, newName: String) {
    val cleanNew = newName.trim()
    if (cleanNew.isBlank() || oldName == "כללי" || oldName == cleanNew) return
    val updatedFriends = _uiState.value.friends.map {
        if (it.name == oldName) it.copy(name = cleanNew) else it
    }
    val updatedMsgs = _uiState.value.messages.map {
        if (it.friendThread == oldName) it.copy(friendThread = cleanNew) else it
    }
    prefs.edit()
        .putString("friends_v11", AppStatePersistence.encodeFriends(updatedFriends))
        .putString("messages", AppStatePersistence.encodeMessages(updatedMsgs))
        .apply()
    _uiState.update {
        it.copy(
            friends = updatedFriends,
            messages = updatedMsgs,
            activeChatFriend = if (it.activeChatFriend == oldName) cleanNew else it.activeChatFriend,
            statusMessage = it.strings.t("שם החדר עודכן ל-\"$cleanNew\"", "Renamed chat to \"$cleanNew\"")
        )
    }
}

fun AppViewModel.deleteChatMessage(messageId: String) {
    recordDeletedChatMsgId(messageId)
    val updated = _uiState.value.messages.filterNot { it.id == messageId }
    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
    _uiState.update { it.copy(messages = updated) }
}

internal fun AppViewModel.connectActiveChatFriendIfRoom(forceReconnect: Boolean = false) {
    ensureSocialClientId()
    val st = _uiState.value
    val activeName = st.activeChatFriend
    val friend = st.friends.firstOrNull { it.name == activeName }
    val roomCode = friend?.roomCode.orEmpty()
    if (roomCode.length < 4 || st.settings.offlineMode) {
        chatSync.disconnect()
        _uiState.update { it.copy(activeChatLiveConnected = false) }
        return
    }
    chatSync.connect(
        scope = viewModelScope,
        roomCode = roomCode,
        serverBaseUrl = st.settings.jamSyncServerUrl,
        forceReconnect = forceReconnect,
        onConnectedChanged = { ok -> _uiState.update { it.copy(activeChatLiveConnected = ok) } },
        onMessage = { incoming ->
            val clearedAt = getRoomClearedAtMs(roomCode)
            if (incoming.id in getDeletedChatMsgIds()) return@connect
            if (clearedAt > 0L && incoming.timestampMs <= clearedAt) return@connect

            // Resolve current thread name dynamically by roomCode so renaming a room never orphans live messages!
            var liveThreadName = _uiState.value.friends
                .firstOrNull { it.roomCode.equals(roomCode, ignoreCase = true) }
                ?.name
                ?: activeName

            // Auto-learn friend's real name if room currently has a placeholder name like "חדר ABC123"
            val incomingRealSender = incoming.sender.trim()
                .takeUnless { it.isBlank() || it == "אתה" || it == "You" || it == "חבר" || it == "Friend" }
            if (incomingRealSender != null && (liveThreadName.startsWith("חדר ") || liveThreadName.startsWith("Room "))) {
                renameFriend(liveThreadName, incomingRealSender)
                liveThreadName = incomingRealSender
            }

            val safeSenderLabel = incomingRealSender ?: liveThreadName
            val assigned = incoming.copy(
                friendThread = liveThreadName,
                sender = safeSenderLabel,
                isFromMe = false,
                deliveryFailed = false
            )
            _uiState.update { cur ->
                if (cur.messages.any { it.id == assigned.id }) cur
                else {
                    val updated = (cur.messages + assigned).takeLast(140)
                    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
                    cur.copy(messages = updated)
                }
            }
        }
    )
}

fun AppViewModel.playSharedTrackFromChat(track: Track, startSec: Int = 0) {
    val startMs = (startSec.coerceAtLeast(0)) * 1000L
    if (track.source == StreamSource.YOUTUBE && track.id.length == 11) {
        playTrack(track, listOf(track), startAtMs = startMs)
        setShowNowPlaying(true)
        return
    }
    // Fallback for local/legacy non-YouTube IDs shared in chat: resolve by title + artist!
    val st = _uiState.value
    val s = st.strings
    if (track.source == StreamSource.LOCAL && !track.localUri.isNullOrBlank()) {
        playTrack(track, listOf(track), startAtMs = startMs)
        setShowNowPlaying(true)
        return
    }
    if (st.settings.offlineMode) {
        notifyStatus(s.t("השיר דורש חיבור לאינטרנט כדי להיטען", "This shared song requires internet to load"))
        return
    }
    notifyStatus(s.t("מחפש את \"${track.title}\"...", "Finding \"${track.title}\"..."))
    viewModelScope.launch {
        val q = "${track.title} ${track.artist}".trim()
        val match = runCatching { repo.searchTracks(q, _uiState.value.settings, maxResults = 3).firstOrNull() }.getOrNull()
        if (match != null) {
            playTrack(match, listOf(match), startAtMs = startMs)
            setShowNowPlaying(true)
        } else {
            notifyStatus(s.t("לא הצלחנו למצוא את השיר המשותף", "Could not find the shared track"))
        }
    }
}

fun AppViewModel.sendMessage(
    text: String,
    sharedTrack: Track? = null,
    timestampSec: Int? = null,
    friendThread: String = _uiState.value.activeChatFriend,
    sharedPlaylistName: String? = null,
    sharedPlaylistCode: String? = null,
    sharedJamCode: String? = null,
    sharedBlendCode: String? = null
) {
    ensureSocialClientId()
    val trimmedText = text.trim()
    if (trimmedText.isBlank() && sharedTrack == null && sharedJamCode == null && sharedPlaylistCode == null && sharedBlendCode == null) return

    val st = _uiState.value
    val s = st.strings
    val friendObj = st.friends.firstOrNull { it.name == friendThread }
    val isLiveRoom = friendObj != null && friendObj.roomCode.length >= 4

    // Guard against sending a purely local file to a live friend room (it won't exist on the friend's phone)
    if (isLiveRoom && sharedTrack != null && sharedTrack.source == StreamSource.LOCAL) {
        notifyStatus(s.t("קובץ מקומי נשלח לפי שם — אצל החבר יימצא אוטומטית ברשת", "Local track sent by name — will auto-match online for your friend"))
    }

    val offlineLiveFail = isLiveRoom && st.settings.offlineMode
    val msg = ChatMessage(
        friendThread = friendThread,
        sender = effectiveJamName(),
        text = trimmedText,
        sharedTrack = sharedTrack,
        sharedPlaylistName = sharedPlaylistName,
        sharedPlaylistCode = sharedPlaylistCode,
        sharedJamCode = sharedJamCode,
        trackTimestampSec = timestampSec,
        isFromMe = true,
        sharedBlendCode = sharedBlendCode,
        deliveryFailed = offlineLiveFail
    )
    val updated = (st.messages + msg).takeLast(140)
    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()

    _uiState.update { cur ->
        cur.copy(
            messages = updated,
            activeChatFriend = if (cur.showMessagesSheet) friendThread else cur.activeChatFriend,
            statusMessage = when {
                offlineLiveFail -> s.t("אופליין — נשמר מקומית (לחץ לשליחה חוזרת כשתתחבר)", "Offline — saved locally (tap Retry when online)")
                sharedTrack != null || sharedJamCode != null || sharedPlaylistCode != null || sharedBlendCode != null ->
                    s.t("נשלח ל-$friendThread", "Sent to $friendThread")
                else -> cur.statusMessage
            }
        )
    }

    if (isLiveRoom && !st.settings.offlineMode) {
        val roomCode = friendObj.roomCode
        chatSync.send(viewModelScope, roomCode, st.settings.jamSyncServerUrl, msg) { delivered ->
            if (!delivered) {
                markChatMessageDeliveryState(msg.id, failed = true)
                notifyStatus(s.t("שליחה לחדר $roomCode נכשלה — לחץ על ההודעה לניסיון חוזר", "Send to room $roomCode failed — tap Retry"))
            }
        }
    }
}

fun AppViewModel.retrySendChatMessage(messageId: String) {
    ensureSocialClientId()
    val st = _uiState.value
    val s = st.strings
    val target = st.messages.firstOrNull { it.id == messageId } ?: return
    val friendObj = st.friends.firstOrNull { it.name == target.friendThread }
    if (friendObj == null || friendObj.roomCode.length < 4) {
        markChatMessageDeliveryState(messageId, failed = false)
        return
    }
    if (st.settings.offlineMode) {
        notifyStatus(s.t("כבה מצב אופליין כדי לשלוח הודעות לחדר החי", "Disable Offline Mode to send messages"))
        return
    }
    markChatMessageDeliveryState(messageId, failed = false)
    chatSync.send(viewModelScope, friendObj.roomCode, st.settings.jamSyncServerUrl, target.copy(deliveryFailed = false)) { delivered ->
        if (delivered) {
            notifyStatus(s.t("ההודעה נשלחה בהצלחה!", "Message sent!"))
        } else {
            markChatMessageDeliveryState(messageId, failed = true)
            notifyStatus(s.t("השליחה נכשלה שוב — בדוק את החיבור לאינטרנט", "Send failed again — check internet"))
        }
    }
}

private fun AppViewModel.markChatMessageDeliveryState(messageId: String, failed: Boolean) {
    _uiState.update { cur ->
        val updated = cur.messages.map { if (it.id == messageId) it.copy(deliveryFailed = failed) else it }
        prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
        cur.copy(messages = updated)
    }
}

fun AppViewModel.clearChatThread(friendName: String) {
    val friendObj = _uiState.value.friends.firstOrNull { it.name == friendName }
    if (friendObj != null && friendObj.roomCode.isNotBlank()) {
        markRoomClearedNow(friendObj.roomCode)
    }
    val updated = _uiState.value.messages.filterNot { it.friendThread == friendName }
    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
    _uiState.update { it.copy(messages = updated, statusMessage = it.strings.t("השיחה נוקתה", "Chat cleared")) }
}

fun AppViewModel.addFriend(name: String) {
    val clean = name.trim()
    if (clean.isBlank()) return
    createLiveChatRoom(clean)
}

fun AppViewModel.removeFriend(name: String) {
    if (name == "כללי") return
    val updated = _uiState.value.friends.filterNot { it.name == name }
    prefs.edit().putString("friends_v11", AppStatePersistence.encodeFriends(updated)).apply()
    _uiState.update { it.copy(friends = updated, activeChatFriend = if (it.activeChatFriend == name) "כללי" else it.activeChatFriend) }
    connectActiveChatFriendIfRoom()
}
