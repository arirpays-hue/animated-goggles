package com.sonify.app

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
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Cloudless real-time friend chat relay over public ntfy.sh rooms (zero accounts, zero servers to maintain).
 */
class CloudlessChatSync {
    val clientId: String = UUID.randomUUID().toString().take(8)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val sseClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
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
        if (activeRoom == cleanCode && activeBaseUrl == base && listenJob?.isActive == true) return

        disconnect()
        val myGen = connectionGen.incrementAndGet()
        activeRoom = cleanCode
        activeBaseUrl = base

        listenJob = scope.launch(Dispatchers.IO) {
            var retryDelayMs = 2_000L
            var lastSeenEventId: String? = null
            val seenIds = LinkedHashSet<String>()

            while (isActive && connectionGen.get() == myGen && activeRoom == cleanCode) {
                val sinceParam = lastSeenEventId?.takeIf { it.isNotBlank() } ?: "10m"
                val url = "$base/${topicFor(cleanCode)}/sse?since=$sinceParam"
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("Accept", "text/event-stream")
                        .header("User-Agent", "Sonify-Chat/12.2")
                        .build()
                    val call = sseClient.newCall(req)
                    activeCall = call
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) {
                            if (connectionGen.get() == myGen) {
                                postToMain { if (connectionGen.get() == myGen) onConnectedChanged(false) }
                            }
                            delay(retryDelayMs)
                            retryDelayMs = (retryDelayMs * 2).coerceAtMost(12_000L)
                            return@use
                        }
                        retryDelayMs = 2_000L
                        if (connectionGen.get() == myGen) {
                            postToMain { if (connectionGen.get() == myGen) onConnectedChanged(true) }
                        }
                        val bodyStream = resp.body?.byteStream() ?: return@use
                        BufferedReader(InputStreamReader(bodyStream, Charsets.UTF_8)).use { reader ->
                            var line: String? = null
                            while (isActive && connectionGen.get() == myGen && reader.readLine().also { line = it } != null) {
                                val l = line ?: continue
                                if (!l.startsWith("data:")) continue
                                val raw = l.removePrefix("data:").trim()
                                if (raw.isBlank()) continue
                                runCatching {
                                    val envelope = JSONObject(raw)
                                    if (envelope.optString("event") != "message") return@runCatching
                                    val envId = envelope.optString("id").trim()
                                    if (envId.isNotBlank()) {
                                        if (envId in seenIds) return@runCatching
                                        seenIds.add(envId)
                                        if (seenIds.size > 200) {
                                            seenIds.iterator().let { it.next(); it.remove() }
                                        }
                                        lastSeenEventId = envId
                                    }
                                    val payloadStr = envelope.optString("message")
                                    if (payloadStr.isBlank()) return@runCatching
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
                                            source = StreamSource.YOUTUBE
                                        )
                                    }
                                    val ts = o.optInt("tSec", -1)
                                    val msg = ChatMessage(
                                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                                        friendThread = "",
                                        sender = o.optString("sender", "חבר"),
                                        text = o.optString("text", ""),
                                        sharedTrack = trk,
                                        sharedPlaylistName = o.optString("plName").takeIf { it.isNotBlank() },
                                        sharedPlaylistCode = o.optString("plCode").takeIf { it.isNotBlank() },
                                        sharedJamCode = o.optString("jam").takeIf { it.isNotBlank() },
                                        trackTimestampSec = if (ts >= 0) ts else null,
                                        timestampMs = o.optLong("ts", System.currentTimeMillis())
                                    )
                                    if (connectionGen.get() == myGen) {
                                        postToMain { if (connectionGen.get() == myGen) onMessage(msg) }
                                    }
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    if (connectionGen.get() != myGen) break
                    postToMain { if (connectionGen.get() == myGen) onConnectedChanged(false) }
                    delay(retryDelayMs)
                    retryDelayMs = (retryDelayMs * 2).coerceAtMost(12_000L)
                }
            }
            if (connectionGen.get() == myGen) {
                postToMain { if (connectionGen.get() == myGen) onConnectedChanged(false) }
            }
        }
    }

    fun send(scope: CoroutineScope, roomCode: String, serverBaseUrl: String, msg: ChatMessage) {
        val cleanCode = roomCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "")
        if (cleanCode.length < 4) return
        val base = sanitizeServerUrl(serverBaseUrl)
        scope.launch(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject().apply {
                    put("cid", clientId)
                    put("id", msg.id)
                    put("sender", msg.sender)
                    put("text", msg.text)
                    put("ts", msg.timestampMs)
                    put("tSec", msg.trackTimestampSec ?: -1)
                    put("plName", msg.sharedPlaylistName ?: "")
                    put("plCode", msg.sharedPlaylistCode ?: "")
                    put("jam", msg.sharedJamCode ?: "")
                    msg.sharedTrack?.let { t ->
                        put("trk", JSONObject().apply {
                            put("id", t.id)
                            put("t", t.title)
                            put("a", t.artist)
                            put("art", t.artworkUrl)
                            put("d", t.durationMs)
                        })
                    }
                }
                val req = Request.Builder()
                    .url("$base/${topicFor(cleanCode)}")
                    .post(payload.toString().toRequestBody("text/plain; charset=utf-8".toMediaType()))
                    .header("User-Agent", "Sonify-Chat/12.2")
                    .build()
                postClient.newCall(req).execute().close()
            }
        }
    }

    fun disconnect() {
        connectionGen.incrementAndGet()
        activeRoom = ""
        runCatching { activeCall?.cancel() }
        activeCall = null
        listenJob?.cancel()
        listenJob = null
    }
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

fun AppViewModel.buildMyBlendTasteCode(): String {
    val st = _uiState.value
    val appCtx = getApplication<android.app.Application>()
    val myArtists = PersonalTasteAiEngine.computeRankedTasteArtists(
        context = appCtx,
        likedTracks = st.likedTracks,
        recentTracks = st.recentTracks,
        followedArtists = st.followedArtists,
        stats = st.stats,
        excludedArtists = st.excludedArtistsFromTaste
    ).map { it.name }.take(8)

    val myTrackIds = PersonalTasteAiEngine.pickBestRadioSeedTracks(
        context = appCtx,
        likedTracks = st.likedTracks,
        recentTracks = st.recentTracks,
        stats = st.stats,
        limit = 6
    ).map { it.id }.ifEmpty {
        st.likedTracks
            .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 }
            .map { it.id }
            .distinct()
            .take(6)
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
    val friendName = decoded?.name ?: friendCodeOrName.trim().ifBlank { s.t("חבר", "Friend") }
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
        val appCtx = getApplication<android.app.Application>()
        val myRankedArtists = PersonalTasteAiEngine.computeRankedTasteArtists(
            context = appCtx,
            likedTracks = st.likedTracks,
            recentTracks = st.recentTracks,
            followedArtists = st.followedArtists,
            stats = st.stats,
            excludedArtists = st.excludedArtistsFromTaste
        ).map { it.name.lowercase().trim() }.toSet()

        val friendTracks = coroutineScope {
            val idJobs = friendTrackIds.take(6).map { id -> async(Dispatchers.IO) { runCatching { repo.fetchTrackMetadataById(id) }.getOrNull() } }
            val artJobs = friendArtists.take(4).map { a -> async(Dispatchers.IO) { runCatching { repo.searchTracks(a, st.settings, maxResults = 6) }.getOrDefault(emptyList()) } }
            (idJobs.awaitAll().filterNotNull() + artJobs.awaitAll().flatten())
        }

        val myPool = filterByTaste((st.likedTracks.take(12) + st.recentTracks.take(8) + st.trendingSongs.take(8)).distinctBy { it.id })
        val fallbackPool = if (friendTracks.isEmpty()) {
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
    val code = UUID.randomUUID().toString().take(6).uppercase()
    val st = _uiState.value
    val s = st.strings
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
    val extracted = SonifyShareLinks.extractFirstLinkFromSharedText(rawCode)
    val parsed = SonifyLinkCodec.parse(extracted)
    val urlCodeFallback = Regex("(?:sonify\\.link/jam/|sonify://jam/|sonify:jam:)([A-Za-z0-9]+)", RegexOption.IGNORE_CASE)
        .find(extracted)?.groupValues?.get(1)?.uppercase()
    val (code, vid, sec) = when (parsed) {
        is ParsedSonifyLink.JamLink -> Triple(parsed.code, initialVideoId ?: parsed.trackId, if (initialStartSec > 0) initialStartSec else parsed.startSec)
        else -> Triple(
            urlCodeFallback ?: extracted.trim().uppercase().replace(Regex("[^A-Z0-9]"), ""),
            initialVideoId,
            initialStartSec
        )
    }
    if (code.length < 4) return
    val st = _uiState.value
    val s = st.strings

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

private fun AppViewModel.connectLiveJamRoom(code: String, isHost: Boolean) {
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
                    if (isHost) publishJamState("SYNC")
                    else jamSync.publish(JamRemoteEvent("REQ_SYNC", jamSync.clientId, myName, System.currentTimeMillis()))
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
    volumeOverride: Float? = null
) {
    val st = _uiState.value
    if (!st.jamState.active || !st.settings.jamLiveSyncEnabled) return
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

    if (ev.senderName.isNotBlank()) {
        _uiState.update { cur ->
            val list = when (ev.type) {
                "LEAVE" -> cur.jamState.participants.filterNot { it == ev.senderName }
                else -> (cur.jamState.participants + ev.senderName).distinct()
            }
            cur.copy(jamState = cur.jamState.copy(participants = list))
        }
    }

    if (ev.type == "JOIN" || ev.type == "REQ_SYNC") {
        if (st.jamState.isHost) publishJamState("SYNC")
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
        } else {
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
    publishJamState("SYNC")
}

fun AppViewModel.setVolumeFromDevicesSheet(fraction: Float) {
    audioEngine.setSystemVolumeFraction(fraction)
    val st = _uiState.value
    if (st.jamState.active && (st.jamState.isHost || st.jamState.guestsCanControlVolume)) {
        publishJamState("VOLUME", volumeOverride = fraction)
    }
}

fun AppViewModel.inviteFriendToJam(friendName: String) {
    val jam = _uiState.value.jamState
    if (!jam.active) startJamSession(openDevicesSheet = false)
    val activeJam = _uiState.value.jamState
    if (friendName !in activeJam.participants) {
        _uiState.update { it.copy(jamState = activeJam.copy(participants = activeJam.participants + friendName)) }
    }
    sendMessage(
        text = _uiState.value.strings.t("הזמנתי אותך ל-Jam חי! קוד: ${activeJam.code}", "Invited you to a Live Jam! Code: ${activeJam.code}"),
        friendThread = friendName,
        sharedJamCode = activeJam.code
    )
}

// ---------- Cloudless Real-Time Friend Chat ----------
fun AppViewModel.selectChatFriend(name: String) {
    _uiState.update { it.copy(activeChatFriend = name) }
    connectActiveChatFriendIfRoom()
}

fun AppViewModel.createLiveChatRoom(friendName: String): String {
    val cleanName = friendName.trim().ifBlank { _uiState.value.strings.t("חדר חברים", "Friends Room") }
    val existing = _uiState.value.friends.firstOrNull { it.name.equals(cleanName, true) && it.roomCode.isNotBlank() }
    val roomCode = existing?.roomCode ?: UUID.randomUUID().toString().take(6).uppercase()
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
    connectActiveChatFriendIfRoom()
    return roomCode
}

fun AppViewModel.joinLiveChatRoom(rawCode: String, friendName: String = "") {
    val cleanCode = rawCode.trim().uppercase().replace(Regex("[^A-Z0-9]"), "").take(10)
    if (cleanCode.length < 4) return
    val existing = _uiState.value.friends.firstOrNull { it.roomCode.equals(cleanCode, true) }
    val name = existing?.name ?: friendName.trim().ifBlank { "חדר $cleanCode" }
    val updatedFriend = FriendProfile(name, _uiState.value.strings.t("מחובר לחדר חי • $cleanCode", "Live Room • $cleanCode"), true, cleanCode)
    val updatedList = (listOf(updatedFriend) + _uiState.value.friends.filterNot { it.name.equals(name, true) || it.roomCode.equals(cleanCode, true) }).take(25)
    prefs.edit().putString("friends_v11", AppStatePersistence.encodeFriends(updatedList)).apply()
    _uiState.update {
        it.copy(
            friends = updatedList,
            activeChatFriend = name,
            statusMessage = it.strings.t("הצטרפת לחדר הצ'אט החי ($cleanCode)!", "Joined live chat room ($cleanCode)!")
        )
    }
    connectActiveChatFriendIfRoom()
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
    val updated = _uiState.value.messages.filterNot { it.id == messageId }
    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
    _uiState.update { it.copy(messages = updated) }
}

internal fun AppViewModel.connectActiveChatFriendIfRoom() {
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
        onConnectedChanged = { ok -> _uiState.update { it.copy(activeChatLiveConnected = ok) } },
        onMessage = { incoming ->
            // Resolve current thread name dynamically by roomCode so renaming a room never orphans live messages!
            val liveThreadName = _uiState.value.friends
                .firstOrNull { it.roomCode.equals(roomCode, ignoreCase = true) }
                ?.name
                ?: activeName
            val assigned = incoming.copy(friendThread = liveThreadName)
            _uiState.update { cur ->
                if (cur.messages.any { it.id == assigned.id }) cur
                else {
                    val updated = (cur.messages + assigned).takeLast(120)
                    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()
                    cur.copy(messages = updated)
                }
            }
        }
    )
}

fun AppViewModel.sendMessage(
    text: String,
    sharedTrack: Track? = null,
    timestampSec: Int? = null,
    friendThread: String = _uiState.value.activeChatFriend,
    sharedPlaylistName: String? = null,
    sharedPlaylistCode: String? = null,
    sharedJamCode: String? = null
) {
    if (text.isBlank() && sharedTrack == null && sharedJamCode == null && sharedPlaylistCode == null) return
    val effectiveTrack = if (_uiState.value.settings.shareListeningActivity || sharedTrack != null) sharedTrack else null
    val msg = ChatMessage(
        friendThread = friendThread,
        sender = effectiveJamName(),
        text = text.trim(),
        sharedTrack = effectiveTrack,
        sharedPlaylistName = sharedPlaylistName,
        sharedPlaylistCode = sharedPlaylistCode,
        sharedJamCode = sharedJamCode,
        trackTimestampSec = timestampSec
    )
    val updated = (_uiState.value.messages + msg).takeLast(120)
    prefs.edit().putString("messages", AppStatePersistence.encodeMessages(updated)).apply()

    val friendObj = _uiState.value.friends.firstOrNull { it.name == friendThread }
    if (friendObj != null && friendObj.roomCode.length >= 4 && !_uiState.value.settings.offlineMode) {
        chatSync.send(viewModelScope, friendObj.roomCode, _uiState.value.settings.jamSyncServerUrl, msg)
    }

    _uiState.update {
        it.copy(
            messages = updated,
            activeChatFriend = friendThread,
            statusMessage = if (sharedTrack != null || sharedJamCode != null || sharedPlaylistCode != null) it.strings.t("נשלח ל-$friendThread", "Sent to $friendThread") else null
        )
    }
}

fun AppViewModel.clearChatThread(friendName: String) {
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
