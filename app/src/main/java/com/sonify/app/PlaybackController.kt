package com.sonify.app

// Sonify PlaybackController — Educational, Workout & Comedy Stage Player integrated

import android.app.Application
import android.os.SystemClock

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

internal var activeResolveTrackJob: Job? = null
@Volatile private var activeResolveWantsAutoPlay: Boolean = false
private var activeVideoToggleJob: Job? = null
private var activeStartupStallWatchdogJob: Job? = null
private var activeArtworkHeadStartJob: Job? = null
private var activeSponsorBlockJob: Job? = null

internal data class AdSkipSegment(
    val startMs: Long,
    val endMs: Long,
    val category: String
)

/**
 * Automatic In-Stream Ad & Sponsor Skip Shield for Playlist & Podcast Streaming:
 * - Fetches verified `sponsor` & `selfpromo` segments from SponsorBlock asynchronously (cached per videoId).
 * - Never delays playback startup and skips each ad segment at most once per track session.
 */
internal object PlaylistAdSkipShield {
    private val segmentCache = ConcurrentHashMap<String, List<AdSkipSegment>>()
    private val skippedKeysForSession = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var activeTrackId: String = ""

    fun onTrackSessionChanged(trackId: String) {
        if (activeTrackId != trackId) {
            activeTrackId = trackId
            skippedKeysForSession.clear()
        }
    }

    fun fetchSegmentsSync(http: okhttp3.OkHttpClient, videoId: String): List<AdSkipSegment> {
        if (videoId.length != 11) return emptyList()
        segmentCache[videoId]?.let { return it }
        val parsed = runCatching {
            val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&categories=%5B%22sponsor%22%2C%22selfpromo%22%5D"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "OmniBeat/12.4 (Android)")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONArray(resp.body?.string() ?: return@use emptyList())
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val seg = obj.optJSONArray("segment") ?: continue
                        if (seg.length() < 2) continue
                        val startMs = (seg.optDouble(0, -1.0) * 1000.0).toLong()
                        val endMs = (seg.optDouble(1, -1.0) * 1000.0).toLong()
                        val cat = obj.optString("category", "sponsor")
                        if (startMs >= 0L && (endMs - startMs) >= 3_000L) {
                            add(AdSkipSegment(startMs, endMs, cat))
                        }
                    }
                }.sortedBy { it.startMs }
            }
        }.getOrDefault(emptyList())
        if (segmentCache.size > 160) segmentCache.clear()
        segmentCache[videoId] = parsed
        return parsed
    }

    fun checkAdSkipTargetMs(trackId: String, posMs: Long, durationMs: Long): Long? {
        if (trackId.length != 11 || trackId != activeTrackId) return null
        val segs = segmentCache[trackId] ?: return null
        if (segs.isEmpty()) return null
        for (seg in segs) {
            if (posMs in (seg.startMs - 250L)..(seg.endMs - 1_200L)) {
                val key = "${trackId}_${seg.startMs}_${seg.endMs}"
                if (skippedKeysForSession.add(key)) {
                    val safeEnd = if (durationMs > 3_000L) seg.endMs.coerceAtMost(durationMs - 1_000L) else seg.endMs
                    if (safeEnd > posMs + 1_500L) return safeEnd
                }
            }
        }
        return null
    }
}

private var activeAdSkipFetchJob: Job? = null

internal var activeErrorRetryJob: Job? = null

/**
 * True Fisher-Yates Non-Repeating Shuffle & Strict Playlist Lock Engine:
 * - Guarantees EVERY song in the queue plays once before ANY song repeats.
 * - Maintains an exact played-history stack so Previous works accurately in Shuffle mode.
 * - Locks playback strictly inside a defined playlist whenever Smart Shuffle is OFF.
 */
private object ShuffleDeckManager {
    private var queueSignature: String = ""
    private val playedIdsInCycle = LinkedHashSet<String>()
    private val shuffledDeck = ArrayDeque<String>()
    private val playHistoryBackStack = ArrayDeque<String>()
    private var lockedPlaylistId: String? = null
    private var lockedPlaylistTrackIds: Set<String> = emptySet()

    @Synchronized
    fun setPlaylistLock(playlist: Playlist?) {
        if (playlist == null) {
            lockedPlaylistId = null
            lockedPlaylistTrackIds = emptySet()
        } else {
            lockedPlaylistId = playlist.id
            lockedPlaylistTrackIds = playlist.tracks.map { it.id }.toSet()
        }
    }

    @Synchronized
    fun isStrictlyLockedToPlaylist(): Boolean =
        lockedPlaylistId != null && lockedPlaylistTrackIds.isNotEmpty()

    @Synchronized
    fun clearPlaylistLock() {
        lockedPlaylistId = null
        lockedPlaylistTrackIds = emptySet()
    }

    private fun computeSignature(queue: List<Track>): String =
        queue.joinToString(",") { it.id }

    @Synchronized
    fun onTrackStarted(trackId: String, queue: List<Track>, recordInHistory: Boolean = true) {
        val sig = computeSignature(queue)
        if (sig != queueSignature) {
            queueSignature = sig
            playedIdsInCycle.clear()
            shuffledDeck.clear()
            playHistoryBackStack.clear()
        }
        playedIdsInCycle.add(trackId)
        shuffledDeck.remove(trackId)
        if (recordInHistory) {
            if (playHistoryBackStack.lastOrNull() != trackId) {
                playHistoryBackStack.addLast(trackId)
                while (playHistoryBackStack.size > 120) playHistoryBackStack.removeFirst()
            }
        }
    }

    @Synchronized
    fun resetCycleKeepCurrent(currentTrackId: String?, queue: List<Track>) {
        queueSignature = computeSignature(queue)
        playedIdsInCycle.clear()
        shuffledDeck.clear()
        if (!currentTrackId.isNullOrBlank()) {
            playedIdsInCycle.add(currentTrackId)
        }
        rebuildDeckFromUnplayed(queue, currentTrackId)
    }

    private fun rebuildDeckFromUnplayed(queue: List<Track>, excludeId: String?) {
        shuffledDeck.clear()
        val unplayed = queue
            .map { it.id }
            .distinct()
            .filter { it !in playedIdsInCycle && it != excludeId }
            .shuffled()
        unplayed.forEach { shuffledDeck.addLast(it) }
    }

    /**
     * Picks the next unplayed index in Shuffle mode.
     * Returns -1 when ALL tracks in the queue have been played once and RepeatMode is OFF.
     */
    @Synchronized
    fun nextShuffledIndex(queue: List<Track>, currentIndex: Int, repeatAll: Boolean): Int {
        if (queue.isEmpty()) return -1
        val curId = queue.getOrNull(currentIndex)?.id
        val sig = computeSignature(queue)
        if (sig != queueSignature) {
            queueSignature = sig
            playedIdsInCycle.clear()
            shuffledDeck.clear()
            if (curId != null) playedIdsInCycle.add(curId)
        }
        if (curId != null) playedIdsInCycle.add(curId)

        // Drop stale IDs that are no longer in the queue or were already played
        val validIds = queue.map { it.id }.toSet()
        while (shuffledDeck.isNotEmpty()) {
            val head = shuffledDeck.first()
            if (head in validIds && head !in playedIdsInCycle && head != curId) break
            shuffledDeck.removeFirst()
        }

        // Refill from any remaining unplayed tracks in this cycle
        if (shuffledDeck.isEmpty()) {
            rebuildDeckFromUnplayed(queue, curId)
        }

        // All songs in the playlist/queue have been heard once!
        if (shuffledDeck.isEmpty()) {
            if (!repeatAll) return -1
            // Start a fresh non-repeating cycle, avoiding immediate back-to-back repeat of last song
            playedIdsInCycle.clear()
            val freshOrder = queue.map { it.id }.distinct().shuffled().toMutableList()
            if (freshOrder.size > 1 && curId != null && freshOrder.first() == curId) {
                freshOrder.removeAt(0)
                freshOrder.add(curId)
            }
            freshOrder.forEach { shuffledDeck.addLast(it) }
        }

        val nextId = shuffledDeck.removeFirstOrNull() ?: return -1
        return queue.indexOfFirst { it.id == nextId }
    }

    @Synchronized
    fun previousHistoryIndex(queue: List<Track>, currentTrackId: String?): Int {
        if (playHistoryBackStack.size < 2) return -1
        if (playHistoryBackStack.lastOrNull() == currentTrackId) {
            playHistoryBackStack.removeLast()
        }
        while (playHistoryBackStack.isNotEmpty()) {
            val prevId = playHistoryBackStack.last()
            val idx = queue.indexOfFirst { it.id == prevId }
            if (idx >= 0 && prevId != currentTrackId) {
                return idx
            }
            playHistoryBackStack.removeLast()
        }
        return -1
    }
}

/**
 * Playback, Queue, Video Clip Switching (Clip-Native Audio), Lyrics Translation,
 * Sleep Timer, AI Per-Track Sound Mastering, Stutter Recovery & 30-Day Snooze controller.
 */
internal fun AppViewModel.isTrackHiddenOrSnoozed(trackId: String): Boolean {
    val st = _uiState.value
    return trackId in st.hiddenTrackIds || SnoozeTrackHelper.isSnoozed(trackId, st.snoozedTracks)
}

internal fun AppViewModel.isAutoSkippedByVersionShield(track: Track): Boolean {
    val ctx = getApplication<Application>()
    val skippedVer = VersionSkipShieldStore.shouldAutoSkip(ctx, track)
    if (skippedVer) {
        VersionSkipShieldStore.recordSkipped(ctx, 1)
        return true
    }
    return TrackDurationGuardStore.shouldAutoSkip(ctx, track)
}

fun AppViewModel.toggleSnoozeTrack(track: Track) {
    val now = System.currentTimeMillis()
    val pruned = SnoozeTrackHelper.pruneExpired(_uiState.value.snoozedTracks, now).toMutableMap()
    val wasSnoozed = SnoozeTrackHelper.isSnoozed(track.id, pruned, now)
    if (wasSnoozed) {
        pruned.remove(track.id)
    } else {
        pruned[track.id] = now + SnoozeTrackHelper.SNOOZE_DURATION_MS
    }
    prefs.edit().putString("snoozed_tracks", SnoozeTrackHelper.encode(pruned)).apply()
    val s = _uiState.value.strings
    val isCurrentlyPlayingThis = _uiState.value.currentTrack?.id == track.id && !wasSnoozed
    _uiState.update {
        it.copy(
            snoozedTracks = pruned,
            trackForOptions = null,
            statusMessage = if (wasSnoozed) s.t("השיר הוחזר מהשהיית 30 יום", "Track unsnoozed")
            else s.t("השיר הושהה ל-30 יום (ידולג אוטומטית)", "Snoozed for 30 days")
        )
    }
    if (isCurrentlyPlayingThis && _uiState.value.queue.size > 1) {
        skipNext()
    }
}

/**
 * Called ONCE per song session when active listening crosses the Taste AI threshold (e.g. 30s).
 * Prevents quick-skipped songs from polluting recentTracks, play counts, or taste recommendations,
 * and strictly honors Private Session & Playlist `excludeFromTaste`.
 */
internal fun AppViewModel.commitQualifiedTrackListen(track: Track) {
    val st = _uiState.value
    if (st.settings.privateSession || st.samplesFeed != null) return
    if (activePlaylistContext?.excludeFromTaste == true) return

    val updatedRecent = (listOf(track) + st.recentTracks.filterNot { it.id == track.id }).take(30)
    val tCounts = st.stats.trackPlayCounts.toMutableMap()
    tCounts[track.id] = (tCounts[track.id] ?: 0) + 1
    val aCounts = st.stats.artistPlayCounts.toMutableMap()
    if (track.source != StreamSource.LOCAL && !track.artist.contains("unknown", true) && track.artist != "אמן לא ידוע") {
        aCounts[track.artist] = (aCounts[track.artist] ?: 0) + 1
    }
    val updatedStats = st.stats.copy(trackPlayCounts = tCounts, artistPlayCounts = aCounts)
    _uiState.update { it.copy(recentTracks = updatedRecent, stats = updatedStats) }
    viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            prefs.edit().putString("recent_tracks", AppStatePersistence.encodeTracks(updatedRecent)).apply()
            AppStatePersistence.saveStats(prefs, updatedStats)
        }
    }
}

fun AppViewModel.clearAllSnoozedTracks() {
    prefs.edit().putString("snoozed_tracks", "{}").apply()
    _uiState.update {
        it.copy(
            snoozedTracks = emptyMap(),
            statusMessage = it.strings.t("כל השירים המושהים ל-30 יום שוחזרו", "All snoozed tracks restored")
        )
    }
}

fun AppViewModel.saveCurrentQueueAsPlaylist(customName: String = "") {
    val st = _uiState.value
    val s = st.strings
    val tracks = st.queue.distinctBy { it.id }
    if (tracks.isEmpty()) {
        _uiState.update { it.copy(statusMessage = s.t("אין שירים בתור לשמירה", "Queue is empty")) }
        return
    }
    val name = customName.trim().ifBlank {
        val anchor = st.currentTrack?.title?.take(18)?.takeIf { it.isNotBlank() }
        if (anchor != null) s.t("התור שלי • $anchor", "Queue Mix • $anchor")
        else s.t("פלייליסט מתור ההשמעה", "Saved Queue Playlist")
    }
    val pl = Playlist(
        name = name,
        creator = effectiveJamName(),
        description = s.t("נשמר מתוך תור ההשמעה (${tracks.size} שירים)", "Saved from playback queue (${tracks.size} tracks)"),
        coverUrl = tracks.first().artworkUrl,
        tracks = tracks
    )
    savePlaylists(listOf(pl) + st.playlists)
    _uiState.update {
        it.copy(
            showStatsSheet = false,
            openedPlaylist = pl,
            selectedTab = MainTab.LIBRARY,
            statusMessage = s.t("תור ההשמעה נשמר כפלייליסט \"$name\"!", "Queue saved as \"$name\"!")
        )
    }
}

fun AppViewModel.clearUpcomingQueue() {
    val st = _uiState.value
    val cur = st.currentTrack ?: return
    _uiState.update {
        it.copy(
            queue = listOf(cur),
            currentIndex = 0,
            statusMessage = it.strings.t("השירים הבאים בתור נוקו", "Upcoming queue cleared")
        )
    }
}

fun AppViewModel.skipByDelta(deltaMs: Long) {
    val st = _uiState.value
    val maxDur = st.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE
    val target = (st.positionMs + deltaMs).coerceIn(0L, maxDur)
    seekTo(target)
}

internal fun AppViewModel.refreshAiAudioProfileForTrack(track: Track) {
    aiEnhanceJob?.cancel()
    val ctx = getApplication<Application>()
    val lab = AiSoundLabStore.ensureLoaded(ctx)
    val learnedPref = AiSoundLabStore.findLearnedForArtist(ctx, track.artist)
    val st = _uiState.value

    if (!st.aiMusicEnhanceEnabled) {
        if (st.activeAiSoundProfile != null) {
            _uiState.update { it.copy(activeAiSoundProfile = null) }
        }
        applyEffectiveAudioSettings()
        return
    }

    val accentHex = st.dynamicAccentColor
    val instant = AiAudioEnhancerEngine.buildInstantLocalProfile(
        track = track,
        mode = st.aiMusicEnhanceMode,
        dynamicAccentHex = accentHex,
        labSettings = lab,
        learnedPref = learnedPref
    )
    _uiState.update { it.copy(activeAiSoundProfile = instant) }
    applyEffectiveAudioSettings()

    aiEnhanceJob = viewModelScope.launch {
        delay(750L)
        if (_uiState.value.currentTrack?.id != track.id || !_uiState.value.aiMusicEnhanceEnabled) return@launch
        val refined = AiAudioEnhancerEngine.resolveProfileForTrack(
            track = track,
            mode = _uiState.value.aiMusicEnhanceMode,
            settings = _uiState.value.settings,
            aiClient = repo.aiClient,
            dynamicAccentHex = _uiState.value.dynamicAccentColor,
            labSettings = lab,
            learnedPref = learnedPref,
            context = ctx
        )
        if (_uiState.value.currentTrack?.id == track.id && _uiState.value.aiMusicEnhanceEnabled) {
            _uiState.update { it.copy(activeAiSoundProfile = refined) }
            applyEffectiveAudioSettings()
        }
    }
}

fun AppViewModel.onAiSoundLabSettingsChanged() {
    val cur = _uiState.value.currentTrack
    if (cur != null) {
        refreshAiAudioProfileForTrack(cur)
    } else {
        applyEffectiveAudioSettings()
    }
}

fun AppViewModel.saveCurrentSoundLabProfileForArtist(artistName: String) {
    val ctx = getApplication<Application>()
    val st = _uiState.value
    AiSoundLabStore.saveArtistPreference(
        context = ctx,
        artistName = artistName,
        mode = st.aiMusicEnhanceMode,
        strength = st.aiMusicEnhanceStrength
    )
    st.currentTrack?.let { refreshAiAudioProfileForTrack(it) } ?: applyEffectiveAudioSettings()
    _uiState.update {
        it.copy(
            statusMessage = it.strings.t(
                "פרופיל הסאונד נשמר אוטומטית עבור $artistName",
                "Saved sound profile for $artistName"
            )
        )
    }
}

fun AppViewModel.clearOfficialVideoLookupCache() {
    val ctx = getApplication<Application>()
    officialVideoCache.clear()
    resolvedVideoCache.clear()
    OfficialVideoResolver.clearCache(ctx)
    _uiState.update {
        it.copy(
            statusMessage = it.strings.t(
                "מטמון זיהוי הקליפים הרשמיים נוקה",
                "Official clip lookup cache cleared"
            )
        )
    }
}

internal fun ResolvedStreams.isVerifiedLosslessStream(): Boolean {
    return isLossless ||
        codecLabel.contains("FLAC", ignoreCase = true) ||
        codecLabel.contains("Lossless", ignoreCase = true) ||
        codecLabel.contains("Hi-Res", ignoreCase = true)
}

internal fun ResolvedStreams.isVerified320KbpsStream(): Boolean {
    return isVerifiedLosslessStream() ||
        codecLabel.contains("320", ignoreCase = true) ||
        audioUrl.contains("saavncdn.com", ignoreCase = true) ||
        audioUrl.contains("jiosaavn.com", ignoreCase = true) ||
        audioUrl.contains("audius.co", ignoreCase = true)
}

internal suspend fun AppViewModel.resolveFastWithCache(track: Track, settings: AppSettings, attempt: Int = 0): ResolvedStreams? {
    val wantLossless = !track.isPodcastOrAudiobook && repo.isLosslessRequested(settings, forDownload = false)
    val want320 = !track.isPodcastOrAudiobook && repo.is320KbpsRequested(settings, forDownload = false)
    val wantHighTier = wantLossless || want320
    if (attempt == 0) {
        val offlineFile = repo.getOfflineFile(track.id)
        if (offlineFile.exists() && offlineFile.length() > 4096) {
            return ResolvedStreams(offlineFile.toURI().toString(), isLossless = track.source != StreamSource.YOUTUBE, isOffline = true, codecLabel = "OFFLINE")
        }
        if (!wantHighTier) {
            val precacheFile = repo.getPrecachedAudioFile(track.id)
            if (precacheFile.exists() && precacheFile.length() > 48_000) {
                precacheFile.setLastModified(System.currentTimeMillis())
                return ResolvedStreams(precacheFile.toURI().toString(), isOffline = true, codecLabel = "DISK CACHE")
            }
        }
    }
    if (attempt == 0 && track.source == StreamSource.YOUTUBE && !settings.offlineMode) {
        val cached = resolvedStreamCache[track.id]
        val cachedMeetsTier = cached != null &&
            (!wantLossless || cached.first.isVerifiedLosslessStream()) &&
            (!want320 || cached.first.isVerified320KbpsStream())
        if (cached != null && (System.currentTimeMillis() - cached.second) < 90L * 60_000L && cachedMeetsTier) {
            return cached.first
        }
        PlaybackDiskManager.getInstantCachedStream(getApplication(), track.id)
            ?.takeIf { (!wantLossless || it.isVerifiedLosslessStream()) && (!want320 || it.isVerified320KbpsStream()) }
            ?.let { diskHit ->
                resolvedStreamCache[track.id] = diskHit to System.currentTimeMillis()
                return diskHit
            }
        if (!wantHighTier) {
            val prefKbps = repo.effectiveQuality(settings, forDownload = false).kbps.coerceIn(48, 320)
            InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id, prefKbps)?.let { hit ->
                resolvedStreamCache[track.id] = hit to System.currentTimeMillis()
                PlaybackDiskManager.rememberResolvedStream(getApplication(), track.id, hit)
                return hit
            }
        }
    }
    val fresh = repo.resolveStreams(track, settings, attemptIndex = attempt)
    if (fresh != null && !fresh.isOffline && track.source == StreamSource.YOUTUBE) {
        resolvedStreamCache[track.id] = fresh to System.currentTimeMillis()
        PlaybackDiskManager.rememberResolvedStream(getApplication(), track.id, fresh)
        webFallbackTrackIds.remove(track.id)
    }
    return fresh
}

internal suspend fun AppViewModel.resolveOnlineVideoStreams(
    videoId: String,
    attempt: Int = 0,
    maxHeightOverride: Int = 0
): ResolvedStreams? = withContext(Dispatchers.IO) {
    val preferSafeLowRes = attempt >= 1
    if (!preferSafeLowRes && maxHeightOverride <= 0) {
        val cached = resolvedVideoCache[videoId]
        if (cached != null && (System.currentTimeMillis() - cached.second) < 25L * 60_000L && cached.first.hasVideoClip && !cached.first.isOffline) {
            return@withContext cached.first
        }
    }

    // Primary: Verified network-adaptive HD video + clip's own audio extractor (full ExoPlayer + 10-band DSP EQ!)
    val hd = runCatching {
        repo.resolveHdVideoStreams(
            videoId = videoId,
            preferLowBitrateFallback = preferSafeLowRes,
            maxHeightOverride = maxHeightOverride
        )
    }.getOrNull()
    if (hd != null && hd.hasVideoClip && !hd.isOffline) {
        resolvedVideoCache[videoId] = hd to System.currentTimeMillis()
        return@withContext hd
    }

    val settings = _uiState.value.settings
    val baseMaxH = when {
        settings.dataSaver || repo.isWeakNetwork() -> 360
        !repo.isOnWifi() -> 480
        else -> 720
    }
    val maxH = if (preferSafeLowRes) {
        if (repo.isOnWifi()) minOf(baseMaxH, 480) else 360
    } else baseMaxH

    data class ClientSpec(val name: String, val ver: String, val ua: String, val idHdr: String, val extra: JSONObject.() -> Unit)
    val clients = listOf(
        ClientSpec(
            "IOS", "20.14.2",
            "com.google.ios.youtube/20.14.2 (iPhone16,2; U; CPU iOS 18_4_0 like Mac OS X)",
            "5"
        ) {
            put("deviceMake", "Apple"); put("deviceModel", "iPhone16,2")
            put("osName", "iPhone"); put("osVersion", "18.4.0.22E240"); put("hl", "he"); put("gl", "IL")
        },
        ClientSpec(
            "ANDROID_VR", "1.65.10",
            "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            "28"
        ) {
            put("androidSdkVersion", 32); put("osName", "Android"); put("osVersion", "12L")
            put("deviceMake", "Oculus"); put("deviceModel", "Quest 3"); put("hl", "he"); put("gl", "IL")
        }
    )

    for (spec in clients) {
        val res = runCatching {
            val clientObj = JSONObject().apply {
                put("clientName", spec.name); put("clientVersion", spec.ver); spec.extra(this)
            }
            val body = JSONObject().apply {
                put("videoId", videoId); put("contentCheckOk", true); put("racyCheckOk", true)
                put("context", JSONObject().apply { put("client", clientObj) })
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .header("User-Agent", spec.ua)
                .header("X-YouTube-Client-Name", spec.idHdr)
                .header("X-YouTube-Client-Version", spec.ver)
                .build()

            videoStreamHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string() ?: return@use null)
                if (root.optJSONObject("playabilityStatus")?.optString("status") != "OK") return@use null
                val sd = root.optJSONObject("streamingData") ?: return@use null
                val hls = sd.optString("hlsManifestUrl").takeIf { it.startsWith("http") }

                var muxedVideo: String? = null
                sd.optJSONArray("formats")?.let { formats ->
                    for (i in 0 until formats.length()) {
                        val u = formats.optJSONObject(i)?.optString("url").orEmpty()
                        if (u.startsWith("http")) muxedVideo = u
                    }
                }

                var bestAudio: String? = null
                var bestAudioKbps = 0
                val videoCandidates = mutableListOf<Pair<Int, String>>()
                sd.optJSONArray("adaptiveFormats")?.let { adaptive ->
                    for (i in 0 until adaptive.length()) {
                        val f = adaptive.optJSONObject(i) ?: continue
                        val mime = f.optString("mimeType").lowercase()
                        val u = f.optString("url")
                        if (!u.startsWith("http") || u.contains("adformat=", true) || u.contains("oad=", true) || u.contains("dai.google.com", true)) continue
                        if (mime.startsWith("audio/")) {
                            val kbps = f.optInt("bitrate", 128000) / 1000
                            if (kbps >= bestAudioKbps) { bestAudioKbps = kbps; bestAudio = u }
                        } else if (mime.startsWith("video/mp4")) {
                            val h = f.optInt("height", 360)
                            val fps = f.optInt("fps", 30)
                            val isAvc1 = mime.contains("avc1")
                            val isHeavyAv1 = mime.contains("av01")
                            if (h in 360..maxH && !isHeavyAv1) {
                                val rank = (if (isAvc1) 20000 else 0) + (if (fps <= 35) 5000 else 0) + h
                                videoCandidates.add(rank to u)
                            }
                        }
                    }
                }

                val bestVideoPair = videoCandidates.sortedBy { it.first }.lastOrNull()?.let { (rk, u) -> (rk % 5000) to u }
                val bestVideoOnly = if (spec.name == "IOS" && !hls.isNullOrBlank()) null else bestVideoPair?.second
                val chosenAudio = if (spec.name == "IOS" && !hls.isNullOrBlank()) hls else (bestAudio ?: hls ?: muxedVideo ?: return@use null)
                val chosenMuxed = hls ?: muxedVideo
                if (bestVideoOnly.isNullOrBlank() && chosenMuxed.isNullOrBlank()) return@use null

                ResolvedStreams(
                    audioUrl = chosenAudio,
                    videoUrl = chosenMuxed,
                    videoOnlyUrl = bestVideoOnly,
                    userAgent = spec.ua,
                    codecLabel = if (bestVideoPair != null) "${bestVideoPair.first}p Video" else "Clip Video"
                )
            }
        }.getOrNull()
        if (res != null && res.hasVideoClip) {
            resolvedVideoCache[videoId] = res to System.currentTimeMillis()
            return@withContext res
        }
    }
    null
}

internal fun AppViewModel.prefetchNextTracksInQueue(queue: List<Track>, currentIndex: Int) {
    prefetchJob?.cancel()
    val st0 = _uiState.value
    val settings = st0.settings
    val legacyNet = NetworkUsageModeStore.isLegacyEnabled(getApplication())
    val power = SonifyPowerPrefsStore.ensureLoaded(getApplication())
    val srvCfgPrefetch = VerifiedStreamingServersStore.ensureLoaded(getApplication())
    if (settings.offlineMode || settings.ytEngineMode == YouTubeEngineMode.WEB_DIRECT || srvCfgPrefetch.youtubeStreamOnly || st0.isVideoMode || st0.isFindingVideoClip || power.prewarmPausedByUser) return
    val onWifiNow = repo.isOnWifi()
    if (power.weakSignalProfileEnabled && !onWifiNow) return

    val anchorTrackId = st0.currentTrack?.id ?: return
    val next1 = queue.getOrNull(currentIndex + 1)
    val next2 = if (legacyNet || onWifiNow) queue.getOrNull(currentIndex + 2) else null
    val next3 = if (legacyNet) queue.getOrNull(currentIndex + 3) else null
    if (next1 == null && next2 == null) return

    prefetchJob = viewModelScope.launch(Dispatchers.IO) {
        // Audio-First: wait until the active track is actually playing before using ANY background network!
        withTimeoutOrNull(6_500L) {
            _uiState.first { it.currentTrack?.id != anchorTrackId || (it.isPlaying && !it.isResolvingStream && !it.isPlayerBuffering) }
        }
        if (!isActive || _uiState.value.currentTrack?.id != anchorTrackId || _uiState.value.isVideoMode || _uiState.value.isFindingVideoClip) return@launch

        // STAGE 1 (Ultra-Lean URL-Only Prefetch — ~3 KB JSON, 0 audio bytes!):
        // Starts after just 1.6s of playback so tapping Next never waits for YouTube API resolution!
        delay(if (legacyNet) 350L else 1_600L)
        if (!isActive || _uiState.value.currentTrack?.id != anchorTrackId || _uiState.value.isVideoMode || _uiState.value.isFindingVideoClip) return@launch

        val offlineSet = _uiState.value.offlineTrackIds
        fun isAlreadyOffline(t: Track): Boolean =
            t.source == StreamSource.LOCAL ||
                t.id in offlineSet ||
                repo.getOfflineFile(t.id).let { it.exists() && it.length() > 4096L }

        val want320Prefetch = repo.isLosslessRequested(settings, forDownload = false) || repo.is320KbpsRequested(settings, forDownload = false)
        if (want320Prefetch) {
            if (next1 != null && next1.source == StreamSource.YOUTUBE && !next1.isPodcastOrAudiobook && !isAlreadyOffline(next1)) {
                runCatching { resolveFastWithCache(next1, settings, attempt = 0) }
            }
        } else {
            val upcomingYtIds = listOfNotNull(next1, next2, next3)
                .filter { it.source == StreamSource.YOUTUBE && it.id.length == 11 && !isAlreadyOffline(it) }
                .map { it.id }
            if (upcomingYtIds.isNotEmpty()) {
                val prefKbps = repo.effectiveQuality(settings, forDownload = false).kbps.coerceIn(48, 320)
                runCatching {
                    InnerTubeTurboStreamEngine.prefetchQueueTracks(
                        context = getApplication(),
                        videoIds = upcomingYtIds,
                        preferredKbps = prefKbps
                    )
                }
            }
        }

        // Strict Data Saver guard: in Data Saver mode keep Stage-1 ~3KB URLs ONLY (0 preloaded audio bytes!)
        if (_uiState.value.settings.dataSaver) return@launch

        // STAGE 2 (Micro-Head Disk Prewarm — ONLY 220–320 KB instead of 4–6 MB full song!):
        // Waits past rapid-skip clicks (3.5s Wi-Fi / 6.5s Cellular), then warms ~15-20s of the next song
        // onto local disk so transition/Next starts in ~1-15ms while saving ~85–92% data!
        if (!legacyNet) {
            val minCommitMs = if (onWifiNow) 3_500L else 6_500L
            withTimeoutOrNull(25_000L) {
                _uiState.first { s ->
                    s.currentTrack?.id != anchorTrackId ||
                        (s.isPlaying && !s.isPlayerBuffering && (
                            s.positionMs >= minCommitMs ||
                                (s.durationMs > 24_000L && (s.durationMs - s.positionMs) <= 24_000L)
                            ))
                }
            }
        }
        if (!isActive || _uiState.value.currentTrack?.id != anchorTrackId || _uiState.value.isVideoMode || _uiState.value.isFindingVideoClip) return@launch

        var waited = 0
        while (waited < 10 && isActive) {
            if (_uiState.value.currentTrack?.id != anchorTrackId) return@launch
            val ready = withContext(Dispatchers.Main) { audioEngine.isComfortablyBuffered() }
            if (ready) break
            delay(350L)
            waited++
        }
        if (!isActive || _uiState.value.currentTrack?.id != anchorTrackId || _uiState.value.isVideoMode || _uiState.value.isFindingVideoClip) return@launch

        if (next1 != null && next1.source == StreamSource.YOUTUBE && !isAlreadyOffline(next1)) {
            if (!PlaybackDiskManager.isTrackWarmedOnDisk(getApplication(), next1.id)) {
                val res1 = resolveFastWithCache(next1, settings, attempt = 0)
                if (res1 != null && !res1.isOffline && isActive && _uiState.value.currentTrack?.id == anchorTrackId) {
                    val headBytes = if (repo.isOnWifi()) PlaybackDiskManager.MICRO_HEAD_WIFI_BYTES else PlaybackDiskManager.MICRO_HEAD_CELLULAR_BYTES
                    val ua1 = res1.userAgent?.takeIf { it.isNotBlank() }
                    if (ua1 != null) {
                        PlaybackDiskManager.prewarmTrackHeadOnDisk(
                            context = getApplication(),
                            trackId = next1.id,
                            audioUrl = res1.audioUrl,
                            userAgent = ua1,
                            maxBytes = headBytes
                        )
                    } else {
                        audioEngine.prewarmNextTrackDiskCache(next1, res1)
                    }
                }
            }
        }

        // On Wi-Fi only, also micro-warm next2's 320 KB head for zero-latency multi-skip!
        if (next2 != null && next2.source == StreamSource.YOUTUBE && !isAlreadyOffline(next2) && repo.isOnWifi() && !_uiState.value.settings.dataSaver) {
            delay(700L)
            if (!isActive || _uiState.value.currentTrack?.id != anchorTrackId || _uiState.value.isVideoMode || _uiState.value.isFindingVideoClip) return@launch
            if (!PlaybackDiskManager.isTrackWarmedOnDisk(getApplication(), next2.id)) {
                val res2 = resolveFastWithCache(next2, settings, attempt = 0)
                if (res2 != null && !res2.isOffline && isActive && _uiState.value.currentTrack?.id == anchorTrackId) {
                    val ua2 = res2.userAgent?.takeIf { it.isNotBlank() }
                    if (ua2 != null) {
                        PlaybackDiskManager.prewarmTrackHeadOnDisk(
                            context = getApplication(),
                            trackId = next2.id,
                            audioUrl = res2.audioUrl,
                            userAgent = ua2,
                            maxBytes = PlaybackDiskManager.MICRO_HEAD_WIFI_BYTES
                        )
                    } else {
                        audioEngine.prewarmNextTrackDiskCache(next2, res2)
                    }
                }
            }
        }
    }
}

fun AppViewModel.startSongOrArtistRadio(track: Track) {
    val s = _uiState.value.strings
    if (_uiState.value.settings.offlineMode) {
        _uiState.update { it.copy(trackForOptions = null, statusMessage = s.t("רדיו שיר דורש חיבור לאינטרנט", "Song radio requires internet")) }
        return
    }
    _uiState.update { it.copy(trackForOptions = null, statusMessage = s.t("מכין רדיו מבוסס על ${track.title}...", "Building radio for ${track.title}...")) }
    viewModelScope.launch {
        val related = repo.searchTracks("${track.artist} ${track.title}", _uiState.value.settings, maxResults = 25)
            .filterNot { it.id == track.id || isTrackHiddenOrSnoozed(it.id) || isAutoSkippedByVersionShield(it) }
            .take(24)
        val radioList = listOf(track) + related
        playTrack(track, radioList)
        _uiState.update { it.copy(showNowPlaying = true, statusMessage = "${s.startRadio} • ${track.artist} (${radioList.size})") }
    }
}

fun AppViewModel.playTrack(
    track: Track,
    list: List<Track> = listOf(track),
    openVideoImmediately: Boolean = false,
    startAtMs: Long = 0L,
    keepDjActive: Boolean = false,
    fromRemoteJam: Boolean = false,
    isSamplePreview: Boolean = false,
    autoPlay: Boolean = true,
    sourcePlaylist: Playlist? = null,
    restoredLyrics: List<LyricLine>? = null,
    restoredShowTranslated: Boolean = false,
    restoredExtras: NowPlayingExtras? = null,
    forceAudioOnly: Boolean = false
) {
    val state = _uiState.value
    val s = state.strings

    val prevTrack = state.currentTrack
    if (prevTrack != null && prevTrack.id != track.id && state.positionMs > 0L && state.samplesFeed == null) {
        if (prevTrack.isPodcastOrAudiobook) {
            savePodcastProgress(prevTrack.id, state.positionMs, forceDisk = true)
        } else if (!state.settings.privateSession) {
            LongTrackResumeStore.saveProgressIfEligible(getApplication(), prevTrack, state.positionMs, state.durationMs)
        }
    }

    val settings = state.settings
    val wantLossless = !isSamplePreview && !track.isPodcastOrAudiobook && !settings.offlineMode &&
        repo.isLosslessRequested(settings, forDownload = false)
    val want320 = wantLossless || (!isSamplePreview && !track.isPodcastOrAudiobook && !settings.offlineMode &&
        repo.is320KbpsRequested(settings, forDownload = false))
    val offlineFile = repo.getOfflineFile(track.id)
    val precacheFile = repo.getPrecachedAudioFile(track.id)
    val instantLocalStream: ResolvedStreams? = when {
        offlineFile.exists() && offlineFile.length() > 4096L ->
            ResolvedStreams(
                audioUrl = offlineFile.toURI().toString(),
                isLossless = track.source != StreamSource.YOUTUBE,
                isOffline = true,
                codecLabel = "OFFLINE"
            )
        track.source == StreamSource.LOCAL && !track.localUri.isNullOrBlank() -> {
            val isFlac = track.title.endsWith(".flac", true) || track.album.contains("FLAC", true)
            ResolvedStreams(
                audioUrl = track.localUri,
                isLossless = isFlac,
                isOffline = true,
                codecLabel = if (isFlac) "FLAC Lossless" else "LOCAL"
            )
        }
        !want320 && precacheFile.exists() && precacheFile.length() > 48_000L -> {
            precacheFile.setLastModified(System.currentTimeMillis())
            ResolvedStreams(
                audioUrl = precacheFile.toURI().toString(),
                isOffline = true,
                codecLabel = "DISK CACHE"
            )
        }
        else -> null
    }

    val isDiskWarmed = PlaybackDiskManager.isTrackWarmedOnDisk(getApplication(), track.id)
    val isOfflineReady = instantLocalStream != null ||
        track.id in state.offlineTrackIds ||
        track.source == StreamSource.LOCAL

    if (state.settings.offlineMode && !isOfflineReady) {
        _uiState.update { it.copy(statusMessage = s.t("מצב אופליין פעיל — השיר הזה לא הורד", "Offline Mode ON — track not downloaded")) }
        return
    }

    val streamServerCfg = VerifiedStreamingServersStore.ensureLoaded(getApplication())
    if (streamServerCfg.wifiOnlyStreaming && !isOfflineReady && !isDiskWarmed && !repo.isOnWifi()) {
        _uiState.update {
            it.copy(
                statusMessage = s.t(
                    "הזרמה ב-Wi-Fi בלבד פעילה — התחבר ל-Wi-Fi או נגן שיר שהורד",
                    "Wi-Fi Only Streaming is ON — connect to Wi-Fi or play downloaded tracks"
                )
            )
        }
        return
    }

    val isWorkoutDirectTrack = SonifyWorkoutHub.isDirectWorkoutTrack(track)
    val isComedyDirectTrack = SonifyComedyHub.isDirectComedyTrack(track)
    val isEduDirectTrack = SonifyEducationalHub.isDirectEducationalTrack(track) || isWorkoutDirectTrack || isComedyDirectTrack
    val isHeadlessBg = forceAudioOnly || !OmniBeatDynamicAppIcon.isAppCurrentlyInForeground()
    // Detached WebView freezes when the app is closed (no Activity window) -> use native ExoPlayer in background!
    val ytStreamOnlyMode = !isHeadlessBg &&
        streamServerCfg.youtubeStreamOnly &&
        track.source == StreamSource.YOUTUBE &&
        !isEduDirectTrack &&
        !settings.offlineMode

    // Offline / Local files ALWAYS take #1 priority.
    // When YouTube Stream Only is active, bypass InnerTube/320kbps stream caches for online YouTube tracks!
    // When 320kbps is selected, NEVER let a pre-warmed 128k YouTube InnerTube URL bypass verified 320kbps servers!
    val cachedStream: ResolvedStreams? = if (instantLocalStream != null) {
        instantLocalStream
    } else if (ytStreamOnlyMode) {
        null
    } else if (track.source == StreamSource.YOUTUBE && !settings.offlineMode) {
        val prefKbpsNow = repo.effectiveQuality(settings, forDownload = false).kbps.coerceIn(48, 320)
        resolvedStreamCache[track.id]
            ?.takeIf {
                (System.currentTimeMillis() - it.second) < 90L * 60_000L &&
                    (!wantLossless || it.first.isVerifiedLosslessStream()) &&
                    (!want320 || it.first.isVerified320KbpsStream())
            }
            ?.first
            ?: PlaybackDiskManager.getInstantCachedStream(getApplication(), track.id)
                ?.takeIf { (!wantLossless || it.isVerifiedLosslessStream()) && (!want320 || it.isVerified320KbpsStream()) }
                ?.also { hit ->
                    resolvedStreamCache[track.id] = hit to System.currentTimeMillis()
                }
            ?: if (!want320) {
                InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id, prefKbpsNow)?.also { hit ->
                    resolvedStreamCache[track.id] = hit to System.currentTimeMillis()
                    PlaybackDiskManager.rememberResolvedStream(getApplication(), track.id, hit)
                }
            } else null
    } else null

    activeResolveTrackJob?.cancel()
    activeVideoToggleJob?.cancel()
    activeStartupStallWatchdogJob?.cancel()
    activeArtworkHeadStartJob?.cancel()
    activeSponsorBlockJob?.cancel()
    activeAdSkipFetchJob?.cancel()
    PlaylistAdSkipShield.onTrackSessionChanged(track.id)
    activeErrorRetryJob?.cancel()
    prefetchJob?.cancel()
    lyricsJob?.cancel()
    extrasJob?.cancel()
    if (!isSamplePreview) {
        // If the tapped song is NOT already pre-warmed/offline, abort all background pre-warm sockets
        // immediately so this song gets 100% of the network pipe!
        PlaybackDiskManager.cancelActivePrewarm()
        if (cachedStream == null && !isOfflineReady && !isDiskWarmed) {
            InnerTubeTurboStreamEngine.cancelAllBackgroundWork()
        }
        // Zero-teardown Audio -> Audio switching: only full-stop when exiting WebView or Video Mode!
        // For cold Audio -> Audio switches, pause cleanly without destroying AudioTrack/decoder/WifiLock!
        if (prevTrack != null && prevTrack.id != track.id) {
            val stayingInWebStream = state.isUsingWebEngine && ytStreamOnlyMode && cachedStream == null && !isOfflineReady && !state.isVideoMode
            if (stayingInWebStream) {
                audioEngine.webEngine.pauseForFastWebSwitch()
            } else if (state.isUsingWebEngine || state.isVideoMode) {
                audioEngine.stopImmediately()
            } else if (cachedStream == null) {
                audioEngine.pauseForTrackSwitch()
            }
        }
    }

    if (!isSamplePreview) {
        samplePlayJob?.cancel()
        sampleWatchdogJob?.cancel()
        samplePrefetchJob?.cancel()
        sampleUserPaused = false
        audioEngine.webEngine.setVideoObjectFitCover(false)
        if (sourcePlaylist != null) {
            activePlaylistContext = sourcePlaylist
            ShuffleDeckManager.setPlaylistLock(sourcePlaylist)
            recordRecentPlaylistProgress(sourcePlaylist, track)
        } else {
            val activePl = activePlaylistContext
            if (activePl != null && activePl.tracks.any { it.id == track.id }) {
                ShuffleDeckManager.setPlaylistLock(activePl)
                recordRecentPlaylistProgress(activePl, track)
            } else {
                activePlaylistContext = null
                ShuffleDeckManager.clearPlaylistLock()
            }
        }
    }

    val audioLabPrefs = SonifyAudioLabStore.ensureLoaded(getApplication())
    val customTrimStartMs = if (!isSamplePreview) (TrackTrimStore.getTrim(track.id)?.startMs ?: 0L) else 0L
    val effectiveStartMs = when {
        startAtMs > 0L -> startAtMs
        !isSamplePreview && track.isPodcastOrAudiobook -> {
            val saved = state.podcastProgressMap[track.id] ?: 0L
            val dur = track.durationMs
            when {
                saved > 3_000L && (dur == 0L || saved < dur - 15_000L) -> saved
                customTrimStartMs > 0L && (dur == 0L || customTrimStartMs < dur - 5_000L) -> customTrimStartMs
                audioLabPrefs.podcastAutoSkipIntroSec > 0 && (dur == 0L || dur > (audioLabPrefs.podcastAutoSkipIntroSec * 1000L + 30_000L)) ->
                    audioLabPrefs.podcastAutoSkipIntroSec * 1000L
                else -> 0L
            }
        }
        !isSamplePreview && LongTrackResumeStore.getResumePositionMs(getApplication(), track) > 0L ->
            LongTrackResumeStore.getResumePositionMs(getApplication(), track)
        !isSamplePreview && customTrimStartMs > 0L && (track.durationMs == 0L || customTrimStartMs < track.durationMs - 5_000L) ->
            customTrimStartMs
        else -> 0L
    }
    lastOutroTrimSkipKey = "" 

    retryAttemptForCurrent = 0
    pendingUiSeekMs = if (effectiveStartMs > 0L) effectiveStartMs else -1L
    uiSeekLockUntilMs = if (effectiveStartMs > 0L) System.currentTimeMillis() + 1_800L else 0L
    resetPositionStabilizer(track.id, effectiveStartMs)

    // When playing a defined playlist WITHOUT Smart Shuffle, strip any stray smart-injected tracks
    val baseFiltered = if (!state.smartShuffleEnabled && activePlaylistContext != null) {
        list.filterNot { it.isSmartInjected && it.id != track.id }
    } else list
    val cleanList = baseFiltered.filterNot { (isTrackHiddenOrSnoozed(it.id) || isAutoSkippedByVersionShield(it)) && it.id != track.id }
    val finalQueue = if (cleanList.any { it.id == track.id }) cleanList else listOf(track) + cleanList
    val idx = finalQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
    if (!isSamplePreview) {
        ShuffleDeckManager.onTrackStarted(track.id, finalQueue, recordInHistory = true)
        TrackRepeatCounterManager.clearIfTrackChanged(track.id)
        ArtistCooldownStore.recordArtistPlayed(track.artist)
    }

    // Start live Personal Taste AI session (finalizes previous track as quick-skip or completed listen!).
    // Songs are NO LONGER counted into recentTracks / playCounts at 0:00 — they only count after genuine listening!
    val excludedByPlaylist = activePlaylistContext?.excludeFromTaste == true
    PersonalTasteAiEngine.onTrackSessionStarted(
        context = getApplication(),
        track = track,
        durationMs = track.durationMs,
        excludedFromTaste = excludedByPlaylist,
        isPrivateSession = state.settings.privateSession,
        isSamplePreview = isSamplePreview
    )

    // Podcasts/Audiobooks still appear immediately in recentTracks so resume progress tiles work right away
    val updatedRecent = if (!isSamplePreview && !state.settings.privateSession && track.isPodcastOrAudiobook) {
        (listOf(track) + state.recentTracks.filterNot { it.id == track.id }).take(30)
    } else state.recentTracks

    val updatedStats = state.stats

    if (!isSamplePreview && !state.settings.privateSession && track.isPodcastOrAudiobook) {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                prefs.edit().putString("recent_tracks", AppStatePersistence.encodeTracks(updatedRecent)).apply()
            }
        }
    }



    if (!isSamplePreview) {
        val openedFromComedyHub = ComedyClubController.isHubOpen.value
        val openedFromComedyPlaylist = sourcePlaylist?.let { SonifyComedyHub.isRegisteredComedyPlaylist(it.id) } == true ||
            state.openedPlaylist?.let { SonifyComedyHub.isRegisteredComedyPlaylist(it.id) } == true
        val stayingInComedyQueue = ComedyClubController.isActiveComedySession.value &&
            (track.id in ComedyClubController.sessionTrackIds)
        val activateComedyMode = openedFromComedyHub || openedFromComedyPlaylist || isComedyDirectTrack || stayingInComedyQueue

        if (activateComedyMode) {
            WorkoutPlayerController.clearSession()
            finalQueue.forEach { t ->
                if (!SonifyComedyHub.isComedyTrack(t.id)) {
                    SonifyComedyHub.registerComedyTrack(t)
                }
            }
            ComedyClubController.activateComedySession(finalQueue.map { it.id })
            if (autoPlay && (openedFromComedyHub || openedFromComedyPlaylist || isComedyDirectTrack)) {
                ComedyClubController.openPlayer()
            }
        } else {
            ComedyClubController.clearSession()
            val openedFromWorkoutHub = state.openedCategoryHub?.let { SonifyWorkoutHub.isWorkoutCategory(it.category) } == true
            val openedFromWorkoutPlaylist = sourcePlaylist?.let { SonifyWorkoutHub.isRegisteredWorkoutPlaylist(it.id) } == true ||
                state.openedPlaylist?.let { SonifyWorkoutHub.isRegisteredWorkoutPlaylist(it.id) } == true
            val stayingInWorkoutQueue = WorkoutPlayerController.isActiveWorkoutSession.value &&
                (track.id in WorkoutPlayerController.sessionTrackIds)
            val activateWorkoutMode = openedFromWorkoutHub || openedFromWorkoutPlaylist || isWorkoutDirectTrack || stayingInWorkoutQueue
            if (activateWorkoutMode) {
                finalQueue.forEach { t ->
                    if (!SonifyWorkoutHub.isWorkoutTrack(t.id)) {
                        SonifyWorkoutHub.registerWorkoutTrack(t)
                    }
                }
                WorkoutPlayerController.activateSession(finalQueue.map { it.id })
                if (autoPlay && (openedFromWorkoutHub || openedFromWorkoutPlaylist || isWorkoutDirectTrack)) {
                    WorkoutPlayerController.open()
                }
            } else {
                WorkoutPlayerController.clearSession()
            }
        }
    }
    val useWebDirect = (
        !isHeadlessBg &&
            ytStreamOnlyMode &&
            cachedStream == null &&
            !isOfflineReady
        ) || (
        !isHeadlessBg &&
            !want320 &&
            track.source == StreamSource.YOUTUBE &&
            !isEduDirectTrack &&
            cachedStream == null &&
            !isOfflineReady &&
            !isDiskWarmed &&
            !settings.offlineMode &&
            (settings.ytEngineMode == YouTubeEngineMode.WEB_DIRECT || (isSamplePreview && track.id in webFallbackTrackIds))
        )

    val updatedJam = if (!isSamplePreview && state.jamState.active) {
        state.jamState.copy(joinUrl = SonifyShareLinks.jamUrl(state.jamState.code, track, effectiveStartMs))
    } else state.jamState

    val weakNet = !isOfflineReady && !isDiskWarmed && cachedStream == null && !settings.offlineMode && repo.isWeakNetwork()
    val cachedExtras = restoredExtras ?: nowPlayingExtrasCache[track.id]

    val skipLocalLyrics = track.source == StreamSource.LOCAL && (
        track.artist.isBlank() ||
            track.artist.contains("unknown", true) ||
            track.artist == "אמן לא ידוע" ||
            track.artist == "אמן"
        )
    val hasRestoredLyrics = !restoredLyrics.isNullOrEmpty()
    val shouldFetchLyrics = !isSamplePreview && !skipLocalLyrics && !hasRestoredLyrics

    val preferredTrackMode = if (!isSamplePreview) SonifyPowerPrefsStore.preferredModeFor(getApplication(), track) else TrackPreferredPlaybackMode.AUTO
    val shouldAutoVideo = !isHeadlessBg && !isSamplePreview && !isEduDirectTrack && !settings.offlineMode && track.source == StreamSource.YOUTUBE && (
        openVideoImmediately || when (preferredTrackMode) {
            TrackPreferredPlaybackMode.ALWAYS_VIDEO -> true
            TrackPreferredPlaybackMode.ALWAYS_AUDIO -> false
            TrackPreferredPlaybackMode.AUTO -> (
                instantLocalStream == null &&
                    settings.autoVideoOnWifi &&
                    repo.isOnWifi() &&
                    !settings.dataSaver &&
                    !(track.isPodcastOrAudiobook && settings.audioOnlyPodcasts)
                )
        }
    )

    if (autoPlay) userExplicitlyPausedAtMs = 0L
    val willResolveAsync = !shouldAutoVideo && !useWebDirect && cachedStream == null
    activeResolveWantsAutoPlay = autoPlay && willResolveAsync

    _uiState.update {
        it.copy(
            queue = finalQueue, currentIndex = idx, currentTrack = track, recentTracks = updatedRecent,
            stats = updatedStats, resolvedStreams = cachedStream, activeVideoClipId = null,
            videoAspectRatio = 16f / 9f, isSampleVideoReady = false, sampleFirstFrameRendered = false,
            isFindingVideoClip = shouldAutoVideo,
            nowPlayingExtras = cachedExtras,
            isLoadingNowPlayingExtras = !isSamplePreview && cachedExtras == null && !settings.offlineMode && track.source != StreamSource.LOCAL,
            isAiDjActive = if (keepDjActive) it.isAiDjActive else false,
            activeDjStyleLabel = if (keepDjActive) it.activeDjStyleLabel else "",
            isUsingWebEngine = useWebDirect && !shouldAutoVideo, isWeakNetworkActive = weakNet,
            isResolvingStream = willResolveAsync,
            isPlayerBuffering = useWebDirect || shouldAutoVideo,
            isVideoMode = false, positionMs = effectiveStartMs, durationMs = track.durationMs,
            lyrics = restoredLyrics?.takeIf { hasRestoredLyrics } ?: emptyList(),
            isLoadingLyrics = shouldFetchLyrics,
            showTranslatedLyrics = if (hasRestoredLyrics) restoredShowTranslated else false,
            isTranslatingLyrics = false, lyricsTranslateError = null,
            jamState = updatedJam
        )
    }

    // Persist current track & queue immediately so Home-Screen Widget cold-start always resumes the latest song
    if (!isSamplePreview) {
        WidgetActionBridge.persistLastTrackSnapshot(getApplication(), track)
    }
    if (!isSamplePreview && !state.settings.privateSession && finalQueue.isNotEmpty()) {
        val snapQueue = finalQueue
        val snapIdx = idx
        val snapPos = effectiveStartMs
        val snapShuf = state.shuffleEnabled
        val snapRep = state.repeatMode
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                SessionRestoreStore.saveSession(
                    context = getApplication(),
                    queue = snapQueue,
                    currentIndex = snapIdx,
                    positionMs = snapPos,
                    shuffleEnabled = snapShuf,
                    repeatMode = snapRep
                )
            }
        }
    }

    val needsAudioHeadStart = !isSamplePreview && !isOfflineReady && !isDiskWarmed && cachedStream == null && track.source == StreamSource.YOUTUBE && !settings.offlineMode
    if (!isSamplePreview) {
        val isLiked = state.likedTracks.any { it.id == track.id }
        // Anchor MediaSession metadata & reset timer to effectiveStartMs IMMEDIATELY (eliminates stale 00:10 & app-icon flash on HyperIsland!)
        audioEngine.prepareForTrackSwitch(track, effectiveStartMs, autoPlay)
        val instantArtBmp = audioEngine.getCachedMediaArtwork(track.artworkUrl, track.id)
        syncTopMediaPill(track, autoPlay, bitmap = instantArtBmp, force = true)
        refreshAiAudioProfileForTrack(track)
        pushWidgetAsync(track.title, track.artist, track.artworkUrl, autoPlay, isLiked, 0)
        // When in background (HyperIsland / Widget) or artwork is already cached, fetch artwork IMMEDIATELY with 0ms delay!
        val delayArtForFgAudio = needsAudioHeadStart && OmniBeatDynamicAppIcon.isAppCurrentlyInForeground() && instantArtBmp == null
        if (delayArtForFgAudio) {
            val headStartMs = LowEndDeviceTurboBooster.ensureLoaded(getApplication()).artworkHeadStartDelayMs
            activeArtworkHeadStartJob = viewModelScope.launch {
                delay(headStartMs)
                if (_uiState.value.currentTrack?.id != track.id) return@launch
                pushWidgetAsync(track.title, track.artist, track.artworkUrl, autoPlay, isLiked, 0)
                pushWidgetQuickTiles()
                extractDynamicColorAndWidgetArt(track)
            }
        } else {
            pushWidgetQuickTiles()
            extractDynamicColorAndWidgetArt(track)
        }
    } else {
        extractDynamicColorAndWidgetArt(track)
    }

    if (shouldAutoVideo) {
        // Go straight to clip's own video+audio stream without starting a conflicting audio-only stream first
        toggleVideoClipMode()
    } else if (useWebDirect) {
        audioEngine.playViaWebEngine(
            videoId = track.id,
            startAtMs = effectiveStartMs,
            title = track.title,
            artist = track.artist,
            objectFitCover = isSamplePreview,
            autoPlay = autoPlay,
            audioOnlyFast = !isSamplePreview && !shouldAutoVideo
        )
        if (autoPlay && !isSamplePreview && track.source == StreamSource.YOUTUBE && !settings.offlineMode) {
            val expectedPos = effectiveStartMs
            activeStartupStallWatchdogJob = viewModelScope.launch {
                // Parallel Safety Net: wait 750ms for fast WebView start; if still loading, quietly pre-resolve
                // direct YouTube InnerTube audio in parallel so slow songs switch instantaneously at 2.6s!
                delay(750L)
                val stEarly = _uiState.value
                if (stEarly.currentTrack?.id != track.id || !stEarly.isUsingWebEngine || audioEngine.isActuallyPlaying()) {
                    return@launch
                }
                val preResolvedJob = viewModelScope.launch(Dispatchers.IO) {
                    runCatching {
                        val prefKbps = repo.effectiveQuality(settings, forDownload = false).kbps.coerceIn(64, 256)
                        val fastYt = InnerTubeTurboStreamEngine.resolveTrackFast(
                            context = getApplication(),
                            videoId = track.id,
                            preferredKbps = prefKbps,
                            needVideo = false,
                            forceRefresh = false,
                            forDownload = false
                        )
                        if (fastYt != null) {
                            val rs = ResolvedStreams(
                                audioUrl = fastYt.audioUrl,
                                videoUrl = fastYt.videoUrl,
                                userAgent = fastYt.sourceClient.userAgent,
                                codecLabel = fastYt.codecLabel
                            )
                            resolvedStreamCache[track.id] = rs to System.currentTimeMillis()
                        }
                    }
                }
                delay(850L)
                val st1 = _uiState.value
                if (st1.currentTrack?.id == track.id && st1.isUsingWebEngine && audioEngine.isPlaybackDesired() && !audioEngine.isActuallyPlaying()) {
                    audioEngine.webEngine.ensureBackgroundAlive(resumePlaybackIfPlaying = true)
                    audioEngine.webEngine.play()
                } else {
                    preResolvedJob.cancel()
                    return@launch
                }
                delay(1_100L)
                val st2 = _uiState.value
                val webStillFrozen = st2.currentTrack?.id == track.id &&
                    st2.isUsingWebEngine &&
                    !st2.isVideoMode &&
                    audioEngine.isPlaybackDesired() &&
                    !audioEngine.isActuallyPlaying() &&
                    kotlin.math.abs(st2.positionMs - expectedPos) < 500L
                if (webStillFrozen) {
                    val readyFast = resolvedStreamCache[track.id]?.first
                    if (readyFast != null) {
                        preResolvedJob.cancel()
                        audioEngine.webEngine.stopAndDeactivate()
                        audioEngine.playResolved(readyFast, track, videoMode = false, startPositionMs = expectedPos, autoPlay = true)
                        _uiState.update {
                            it.copy(
                                isUsingWebEngine = false,
                                resolvedStreams = readyFast,
                                isResolvingStream = false,
                                isVideoMode = false
                            )
                        }
                    } else {
                        preResolvedJob.cancel()
                        audioEngine.webEngine.stopAndDeactivate()
                        _uiState.update { it.copy(isUsingWebEngine = false, isResolvingStream = true) }
                        resolveAndStartTrack(track, attempt = 0, forceVideo = false, startAtMs = expectedPos, autoPlay = true, skipWebFallback = true)
                    }
                } else {
                    preResolvedJob.cancel()
                }
            }
        }
    } else if (cachedStream != null) {
        audioEngine.playResolved(cachedStream, track, videoMode = false, startPositionMs = effectiveStartMs, autoPlay = autoPlay)
        if (autoPlay && track.source == StreamSource.YOUTUBE && !cachedStream.isOffline && !settings.offlineMode) {
            val expectedPos = effectiveStartMs
            activeStartupStallWatchdogJob = viewModelScope.launch {
                val startBufMs = audioEngine.getCurrentBufferedPositionMs()
                val baseWaitMs = when {
                    cachedStream.isVerifiedLosslessStream() -> 11_500L
                    isEduDirectTrack -> 10_500L
                    cachedStream.isVerified320KbpsStream() -> 9_500L
                    else -> 4_500L
                }
                delay(baseWaitMs)
                if (!audioEngine.isActuallyPlaying() &&
                    (audioEngine.getCurrentBufferedPositionMs() > startBufMs + 1_000L || audioEngine.getBufferedAheadMs() >= 1_200L)
                ) {
                    delay(4_500L)
                }
                val st = _uiState.value
                val stillStuck = st.currentTrack?.id == track.id &&
                    audioEngine.isPlaybackDesired() &&
                    !st.isUsingWebEngine &&
                    !st.isVideoMode &&
                    st.samplesFeed == null &&
                    !st.isResolvingStream &&
                    !audioEngine.isActuallyPlaying() &&
                    audioEngine.getBufferedAheadMs() < 1_500L &&
                    kotlin.math.abs(st.positionMs - expectedPos) < 400L
                if (stillStuck) {
                    InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id, cachedStream.codecLabel)
                    resolvedStreamCache.remove(track.id)
                    PlaybackDiskManager.invalidateResolvedStream(getApplication(), track.id)
                    handleStreamStutterRecovery()
                }
            }
        }
    } else {
        resolveAndStartTrack(track, attempt = 0, forceVideo = false, startAtMs = effectiveStartMs, autoPlay = autoPlay)
    }

    if (!isSamplePreview && !fromRemoteJam && state.jamState.active && (state.jamState.isHost || state.jamState.guestsCanControlQueue)) {
        publishJamState("TRACK", trackOverride = track, posOverride = effectiveStartMs, playingOverride = autoPlay)
    }

    val legacyNetPlay = NetworkUsageModeStore.isLegacyEnabled(getApplication())
    if (!isSamplePreview) {
        prefetchNextTracksInQueue(finalQueue, idx)
        if (streamServerCfg.enableSponsorBlockAdShield && !settings.offlineMode && !settings.dataSaver && track.source == StreamSource.YOUTUBE && track.id.length == 11) {
            activeAdSkipFetchJob = viewModelScope.launch(Dispatchers.IO) {
                withTimeoutOrNull(4_000L) {
                    _uiState.first { it.currentTrack?.id != track.id || (it.isPlaying && !it.isResolvingStream && !it.isPlayerBuffering) }
                }
                delay(1_200L)
                if (_uiState.value.currentTrack?.id == track.id) {
                    PlaylistAdSkipShield.fetchSegmentsSync(videoStreamHttp, track.id)
                }
            }
        }
        if (audioLabPrefs.sponsorBlockAutoSkipEnabled &&
            (legacyNetPlay || !settings.dataSaver) &&
            !track.isPodcastOrAudiobook &&
            track.source == StreamSource.YOUTUBE &&
            track.id.length == 11 &&
            effectiveStartMs < 3_000L &&
            !settings.offlineMode
        ) {
            activeSponsorBlockJob = viewModelScope.launch(Dispatchers.IO) {
                val introSeg = SonifyAudioLabStore.fetchLeadingNonMusicIntro(track.id) ?: return@launch
                withTimeoutOrNull(4_500L) {
                    _uiState.first { it.currentTrack?.id != track.id || (!it.isResolvingStream && it.isPlaying) }
                }
                val stNow = _uiState.value
                if (stNow.currentTrack?.id == track.id && stNow.positionMs in 0L..(introSeg.endMs - 1_500L)) {
                    withContext(Dispatchers.Main) {
                        seekTo(introSeg.endMs)
                        notifyStatus(
                            stNow.strings.t(
                                "SponsorBlock • דילג על פתיח לא-מוזיקלי (${introSeg.endMs / 1000L}s)",
                                "SponsorBlock • Skipped non-music intro (${introSeg.endMs / 1000L}s)"
                            )
                        )
                    }
                }
            }
        }
    }

    if (!isSamplePreview) {
        lyricsJob?.cancel()
        ActiveLyricsSourceStore.clearExclusions(track.id)
        lastLyricsTrackId = track.id
        lastLyricsDurationUsedMs = 0L
        midSongLyricsResyncAttemptedForTrackId = ""
        midSongEmptyRetryAttemptedForTrackId = ""
        if (shouldFetchLyrics) {
            lyricsJob = viewModelScope.launch {
                // Reactively wait for audio startup / decoded duration without Main-thread polling!
                val waitCapMs = if (needsAudioHeadStart || track.durationMs <= 0L) 2_600L else 1_200L
                withTimeoutOrNull(waitCapMs) {
                    _uiState.first {
                        it.currentTrack?.id != track.id ||
                            (!it.isResolvingStream && it.durationMs > 15_000L && (it.isPlaying || !needsAudioHeadStart))
                    }
                }
                if (_uiState.value.currentTrack?.id != track.id) return@launch
                // Data-Saving Anti-Skip Window: if full Now Playing screen isn't open, wait briefly so rapid skips spend 0 bytes on lyrics!
                if (!legacyNetPlay && !_uiState.value.showNowPlaying && !settings.offlineMode) {
                    withTimeoutOrNull(2_000L) {
                        _uiState.first { it.currentTrack?.id != track.id || it.showNowPlaying }
                    }
                    if (_uiState.value.currentTrack?.id != track.id) return@launch
                }
                val decodedDurMs = withContext(Dispatchers.Main) { audioEngine.getExactDecodedDurationMs(track.id) }
                val actualDurMs = decodedDurMs.takeIf { it > 15_000L }
                    ?: _uiState.value.durationMs.takeIf { it > 15_000L }
                    ?: track.durationMs
                val lyricTrack = if (actualDurMs > 15_000L && actualDurMs != track.durationMs) {
                    track.copy(durationMs = actualDurMs)
                } else track
                val lyrics = runCatching {
                    if (lyricTrack.isPodcastOrAudiobook) repo.fetchPodcastTranscript(lyricTrack, offlineOnly = settings.offlineMode)
                    else repo.fetchSyncedLyrics(lyricTrack, offlineOnly = settings.offlineMode, settings = settings)
                }.getOrDefault(emptyList())
                if (_uiState.value.currentTrack?.id == track.id) {
                    lastLyricsTrackId = track.id
                    lastLyricsDurationUsedMs = actualDurMs
                    _uiState.update { it.copy(lyrics = lyrics, isLoadingLyrics = false) }
                    if (lyrics.isNotEmpty() && !track.isPodcastOrAudiobook && !settings.offlineMode && settings.autoTranslateLyrics && repo.aiClient.hasValidConfig(settings)) {
                        toggleTranslateLyrics()
                    }
                }
            }
        }

        extrasJob?.cancel()
        if (cachedExtras == null && track.source != StreamSource.LOCAL && (legacyNetPlay || (!settings.offlineMode && !settings.dataSaver))) {
            extrasJob = viewModelScope.launch {
                // Lazy on-demand fetch in Smart Data-Saving mode; immediate fetch in Legacy Network mode
                if (!legacyNetPlay && !_uiState.value.showNowPlaying) {
                    _uiState.first { it.currentTrack?.id != track.id || it.showNowPlaying }
                    if (_uiState.value.currentTrack?.id != track.id) return@launch
                }
                if (needsAudioHeadStart) {
                    withTimeoutOrNull(if (legacyNetPlay) 2_200L else 2_400L) {
                        _uiState.first { it.currentTrack?.id != track.id || (!it.isResolvingStream && it.isPlaying) }
                    }
                } else if (!legacyNetPlay) {
                    delay(900L)
                }
                if (_uiState.value.currentTrack?.id != track.id) return@launch
                val extras = runCatching { repo.fetchNowPlayingExtras(track, settings) }.getOrNull()
                if (extras != null) nowPlayingExtrasCache[track.id] = extras
                if (_uiState.value.currentTrack?.id == track.id) {
                    _uiState.update { it.copy(nowPlayingExtras = extras, isLoadingNowPlayingExtras = false) }
                }
            }
        } else if (cachedExtras == null && !legacyNetPlay && (settings.dataSaver || settings.offlineMode)) {
            _uiState.update { it.copy(isLoadingNowPlayingExtras = false) }
        }
    }
}

internal fun AppViewModel.activateWebFallback(
    track: Track,
    startAtMs: Long = 0L,
    autoPlay: Boolean = true,
    videoIdOverride: String? = null,
    forSampleVideo: Boolean = false
) {
    if (_uiState.value.settings.offlineMode) return
    val targetVideoId = videoIdOverride?.takeIf { it.length == 11 } ?: track.id
    if (SonifyEducationalHub.isDirectEducationalTrack(track) || SonifyWorkoutHub.isDirectWorkoutTrack(track) || SonifyComedyHub.isDirectComedyTrack(track) || targetVideoId.length != 11) {
        _uiState.update {
            it.copy(
                isUsingWebEngine = false,
                isResolvingStream = false,
                isPlayerBuffering = false,
                statusMessage = it.strings.t("לא ניתן להזרים את הפרק כרגע — נסה לטעון מחדש", "Could not stream this episode right now — try reloading")
            )
        }
        return
    }
    webFallbackTrackIds.add(track.id)
    _uiState.update {
        it.copy(
            isUsingWebEngine = true,
            isVideoMode = if (forSampleVideo) true else it.isVideoMode,
            activeVideoClipId = if (forSampleVideo || it.isVideoMode) targetVideoId else it.activeVideoClipId,
            isSampleVideoReady = forSampleVideo,
            sampleFirstFrameRendered = false,
            isResolvingStream = false,
            isPlayerBuffering = autoPlay
        )
    }
    audioEngine.playViaWebEngine(targetVideoId, startAtMs, track.title, track.artist, objectFitCover = forSampleVideo, autoPlay = autoPlay)
}

internal fun AppViewModel.resolveAndStartTrack(
    track: Track,
    attempt: Int,
    forceVideo: Boolean = false,
    startAtMs: Long = 0L,
    autoPlay: Boolean = true,
    videoIdOverride: String? = null,
    skipWebFallback: Boolean = false
) {
    activeResolveTrackJob?.cancel()
    activeResolveTrackJob = viewModelScope.launch {
        val settings = _uiState.value.settings
        val targetVideoId = videoIdOverride?.takeIf { it.length == 11 } ?: track.id

        // Signal foreground priority so background pre-warming immediately yields 100% bandwidth to this track!
        InnerTubeTurboStreamEngine.beginForegroundOperation()
        val resolved = try {
            // When forceVideo == true, ALWAYS resolve the clip's own video+audio stream (never the offline/audio-only track!)
            if (forceVideo && track.source == StreamSource.YOUTUBE && !settings.offlineMode) {
                resolveOnlineVideoStreams(targetVideoId, attempt = attempt)
            } else {
                resolveFastWithCache(track, settings, attempt = attempt)
            }
        } finally {
            InnerTubeTurboStreamEngine.endForegroundOperation()
        }

        val curState = _uiState.value
        if (curState.currentTrack?.id != track.id) return@launch
        if (!forceVideo && curState.isVideoMode) return@launch
        val effectiveAutoPlay = autoPlay && (activeResolveWantsAutoPlay || audioEngine.isPlaybackDesired() || curState.isResolvingStream)

        if (resolved == null) {
            val srvCfgRes = VerifiedStreamingServersStore.ensureLoaded(getApplication())
            val allowWebFb = srvCfgRes.youtubeStreamOnly ||
                srvCfgRes.allowWebViewAutoFallback ||
                settings.ytEngineMode == YouTubeEngineMode.WEB_DIRECT
            val canUseWebFallback = !skipWebFallback && allowWebFb &&
                OmniBeatDynamicAppIcon.isAppCurrentlyInForeground() &&
                track.source == StreamSource.YOUTUBE &&
                (srvCfgRes.youtubeStreamOnly || settings.ytEngineMode != YouTubeEngineMode.EXOPLAYER_ONLY) &&
                !settings.offlineMode
            if (!OmniBeatDynamicAppIcon.isAppCurrentlyInForeground() && track.source == StreamSource.YOUTUBE && !settings.offlineMode && attempt < 3) {
                delay(350L)
                resolveAndStartTrack(track, attempt = attempt + 1, forceVideo = false, startAtMs = startAtMs, autoPlay = effectiveAutoPlay)
            } else if (canUseWebFallback) {
                activateWebFallback(track, startAtMs, effectiveAutoPlay, videoIdOverride = if (forceVideo) targetVideoId else null)
            } else {
                audioEngine.stopImmediately()
                _uiState.update { it.copy(isPlaying = false, isResolvingStream = false, isPlayerBuffering = false, statusMessage = it.strings.t("לא נמצא זרם זמין", "No stream available")) }
                if (curState.samplesFeed == null) {
                    val isLikedNow = curState.likedTracks.any { it.id == track.id }
                    syncTopMediaPill(track, false, force = true)
                    pushWidgetAsync(track.title, track.artist, track.artworkUrl, false, isLikedNow, 0)
                }
            }
            return@launch
        }

        val allowVideo = forceVideo && !settings.offlineMode && resolved.hasVideoClip
        val effectiveTrack = if (allowVideo) track.copy(id = targetVideoId) else track
        val vidCapH = if (allowVideo) {
            val baseH = repo.recommendedMaxVideoHeight(settings)
            if (attempt >= 1) if (repo.isOnWifi()) minOf(baseH, 480) else 360 else baseH
        } else 720
        audioEngine.playResolved(resolved, effectiveTrack, videoMode = allowVideo, startPositionMs = startAtMs, autoPlay = effectiveAutoPlay, maxVideoHeight = vidCapH)
        _uiState.update {
            it.copy(
                isUsingWebEngine = false,
                resolvedStreams = resolved,
                activeVideoClipId = if (allowVideo) targetVideoId else null,
                isResolvingStream = false,
                isVideoMode = allowVideo
            )
        }

        // Startup Stall Watchdog: 10s for external RSS/Archive podcast/workout servers, 3s for YouTube music streams
        activeStartupStallWatchdogJob?.cancel()
        val isEduDirect = SonifyEducationalHub.isDirectEducationalTrack(track) || SonifyWorkoutHub.isDirectWorkoutTrack(track) || SonifyComedyHub.isDirectComedyTrack(track)
        if (autoPlay && track.source == StreamSource.YOUTUBE && !resolved.isOffline && !settings.offlineMode && !allowVideo) {
            val expectedPos = startAtMs
            activeStartupStallWatchdogJob = viewModelScope.launch {
                val startBufMs = audioEngine.getCurrentBufferedPositionMs()
                val baseWaitMs = when {
                    resolved.isVerifiedLosslessStream() -> 11_500L
                    isEduDirect -> 10_500L
                    resolved.isVerified320KbpsStream() -> 9_500L
                    else -> 4_500L
                }
                delay(baseWaitMs)
                if (!audioEngine.isActuallyPlaying() &&
                    (audioEngine.getCurrentBufferedPositionMs() > startBufMs + 1_000L || audioEngine.getBufferedAheadMs() >= 1_200L)
                ) {
                    delay(4_500L)
                }
                val st = _uiState.value
                val stillStuck = st.currentTrack?.id == track.id &&
                    audioEngine.isPlaybackDesired() &&
                    !st.isUsingWebEngine &&
                    !st.isVideoMode &&
                    st.samplesFeed == null &&
                    !st.isResolvingStream &&
                    !audioEngine.isActuallyPlaying() &&
                    audioEngine.getBufferedAheadMs() < 1_500L &&
                    kotlin.math.abs(st.positionMs - expectedPos) < 400L
                if (stillStuck) {
                    InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id, resolved.codecLabel)
                    resolvedStreamCache.remove(track.id)
                    PlaybackDiskManager.invalidateResolvedStream(getApplication(), track.id)
                    if (isEduDirect) {
                        if (SonifyEducationalHub.isDirectEducationalTrack(track)) SonifyEducationalHub.clearCachedStreamForTrack(track.id)
                        if (SonifyWorkoutHub.isDirectWorkoutTrack(track)) SonifyWorkoutHub.clearCachedStreamForTrack(track.id)
    if (SonifyComedyHub.isDirectComedyTrack(track)) SonifyComedyHub.clearCachedStreamForTrack(track.id)
                        if (attempt < 2) {
                            handleStreamStutterRecovery()
                        } else {
                            handleFinalUnplayableTrack(track, "PODCAST_STREAM_TIMEOUT")
                        }
                    } else if (attempt < 3) {
                        handleStreamStutterRecovery()
                    } else if ((VerifiedStreamingServersStore.ensureLoaded(getApplication()).allowWebViewAutoFallback || st.settings.ytEngineMode == YouTubeEngineMode.WEB_DIRECT) && OmniBeatDynamicAppIcon.isAppCurrentlyInForeground() && st.settings.ytEngineMode != YouTubeEngineMode.EXOPLAYER_ONLY) {
                        activateWebFallback(track, startAtMs = expectedPos, autoPlay = true)
                    }
                }
            }
        }
    }
}

/**
 * Automatically switches off a choppy/throttled CDN stream when repeated buffering stalls occur.
 */
internal fun AppViewModel.handleStreamStutterRecovery() {
    val state = _uiState.value
    val track = state.currentTrack ?: return
    if (!audioEngine.isPlaybackDesired()) return
    if (track.source != StreamSource.YOUTUBE || state.settings.offlineMode || state.isResolvingStream) return
    if (!state.isVideoMode && (audioEngine.isActuallyPlaying() || audioEngine.getBufferedAheadMs() >= 2_500L)) return

    if (state.isVideoMode) {
        val clipId = state.activeVideoClipId ?: track.id
        resolvedVideoCache.remove(clipId)
        val resumePos = state.positionMs
        retryAttemptForCurrent = (retryAttemptForCurrent + 1).coerceAtMost(4)
        _uiState.update { it.copy(isWeakNetworkActive = true, isResolvingStream = true) }
        resolveAndStartTrack(
            track = track,
            attempt = retryAttemptForCurrent,
            forceVideo = true,
            startAtMs = resumePos,
            autoPlay = true,
            videoIdOverride = clipId
        )
        return
    }

    InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id, state.resolvedStreams?.codecLabel)
    resolvedStreamCache.remove(track.id)
                    PlaybackDiskManager.invalidateResolvedStream(getApplication(), track.id)
    SonifyStabilityEventLog.record("STUTTER_HEAL", "Switched source for ${track.title} after buffer stall", countsAsHeal = true)
    val resumePos = state.positionMs
    retryAttemptForCurrent = (retryAttemptForCurrent + 1).coerceAtMost(4)
    _uiState.update { it.copy(isWeakNetworkActive = true, isResolvingStream = true) }
    resolveAndStartTrack(
        track = track,
        attempt = retryAttemptForCurrent,
        forceVideo = false,
        startAtMs = resumePos,
        autoPlay = true
    )
}

internal fun AppViewModel.handlePlaybackError(code: String) {
    val state = _uiState.value
    val track = state.currentTrack ?: return
    val clipId = state.activeVideoClipId ?: track.id
    resolvedStreamCache.remove(track.id)
                    PlaybackDiskManager.invalidateResolvedStream(getApplication(), track.id)
    if (state.isVideoMode) {
        resolvedVideoCache.remove(track.id)
        resolvedVideoCache.remove(clipId)
    }
    if (track.source == StreamSource.YOUTUBE && !state.settings.offlineMode) {
        if (state.samplesFeed != null && state.settings.ytEngineMode != YouTubeEngineMode.EXOPLAYER_ONLY) {
            SampleSpeedBoostEngine.evict(track.id)
            val useSampleVid = SampleSpeedStore.ensureLoaded(getApplication()) == SampleLoadMode.FAST_AUDIO_AND_WIFI_VIDEO &&
                !state.settings.dataSaver && repo.isOnWifi()
            activateWebFallback(
                track = track,
                startAtMs = state.positionMs,
                autoPlay = true,
                videoIdOverride = track.id,
                forSampleVideo = useSampleVid
            )
            return
        }

        val isNetworkErr = code.contains("NETWORK", true) || code.contains("TIMEOUT", true) || code.contains("IO_", true)
        if (isNetworkErr) hadNetworkPlaybackFailure = true
        // In Video Mode, if native ExoPlayer clip stream fails after 2 tries, immediately hand off BOTH video+audio to WebView clip!
        val isEduDirect = SonifyEducationalHub.isDirectEducationalTrack(track) || SonifyWorkoutHub.isDirectWorkoutTrack(track) || SonifyComedyHub.isDirectComedyTrack(track)
        if (SonifyEducationalHub.isDirectEducationalTrack(track)) SonifyEducationalHub.clearCachedStreamForTrack(track.id)
        if (SonifyWorkoutHub.isDirectWorkoutTrack(track)) SonifyWorkoutHub.clearCachedStreamForTrack(track.id)
    if (SonifyComedyHub.isDirectComedyTrack(track)) SonifyComedyHub.clearCachedStreamForTrack(track.id)
        val maxRetries = when {
            isEduDirect -> 2
            state.isVideoMode -> 2
            else -> 5
        }
        if (retryAttemptForCurrent < maxRetries) {
            retryAttemptForCurrent++
            activeResolveWantsAutoPlay = true
            val resumePos = state.positionMs
            val backoffMs = if (isNetworkErr) 900L else 220L
            InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id, state.resolvedStreams?.codecLabel)
            if (!OmniBeatDynamicAppIcon.isAppCurrentlyInForeground()) {
                SonifyWidgetPlaybackService.ensureKeepAliveStarted(getApplication(), track.title, track.artist)
            }
            SonifyStabilityEventLog.record("RETRY", "${track.title} ($code) try #$retryAttemptForCurrent")
            _uiState.update { it.copy(isResolvingStream = true, isWeakNetworkActive = repo.isWeakNetwork()) }
            activeErrorRetryJob?.cancel()
            activeErrorRetryJob = viewModelScope.launch {
                delay(backoffMs)
                if (_uiState.value.currentTrack?.id == track.id && userExplicitlyPausedAtMs == 0L) {
                    resolveAndStartTrack(
                        track = track,
                        attempt = retryAttemptForCurrent,
                        forceVideo = state.isVideoMode && OmniBeatDynamicAppIcon.isAppCurrentlyInForeground(),
                        startAtMs = resumePos,
                        autoPlay = true,
                        videoIdOverride = if (state.isVideoMode) clipId else null
                    )
                }
            }
        } else if (!isEduDirect && (VerifiedStreamingServersStore.ensureLoaded(getApplication()).allowWebViewAutoFallback || state.settings.ytEngineMode == YouTubeEngineMode.WEB_DIRECT) && OmniBeatDynamicAppIcon.isAppCurrentlyInForeground() && state.settings.ytEngineMode != YouTubeEngineMode.EXOPLAYER_ONLY) {
            SonifyStabilityEventLog.record("WEB_FALLBACK", "Switched ${track.title} to WebView fallback", countsAsHeal = true)
            activateWebFallback(track, startAtMs = state.positionMs, videoIdOverride = if (state.isVideoMode) clipId else null)
        } else {
            handleFinalUnplayableTrack(track, code)
        }
    } else {
        handleFinalUnplayableTrack(track, code)
    }
}

fun AppViewModel.toggleVideoClipMode() {
    val state = _uiState.value
    val track = state.currentTrack ?: return
    val s = state.strings

    activeResolveTrackJob?.cancel()
    activeVideoToggleJob?.cancel()
    activeStartupStallWatchdogJob?.cancel()
    activeErrorRetryJob?.cancel()

    if (state.isVideoMode) {
        val pos = state.positionMs
        val playing = state.isPlaying
        resetPositionStabilizer(track.id, pos)

        // Immediately silence & stop the video clip (both ExoPlayer video & WebView) before returning to clean audio
        audioEngine.stopImmediately()

        val offlineFile = repo.getOfflineFile(track.id)
        val precacheFile = repo.getPrecachedAudioFile(track.id)
        val instantLocal: ResolvedStreams? = when {
            offlineFile.exists() && offlineFile.length() > 4096 ->
                ResolvedStreams(offlineFile.toURI().toString(), isLossless = track.source != StreamSource.YOUTUBE, isOffline = true, codecLabel = "OFFLINE")
            precacheFile.exists() && precacheFile.length() > 48_000 ->
                ResolvedStreams(precacheFile.toURI().toString(), isOffline = true, codecLabel = "DISK CACHE")
            track.source == StreamSource.LOCAL && !track.localUri.isNullOrBlank() ->
                ResolvedStreams(track.localUri, codecLabel = "LOCAL")
            else -> null
        }

        val ytStreamOnlyExit = VerifiedStreamingServersStore.ensureLoaded(getApplication()).youtubeStreamOnly &&
            track.source == StreamSource.YOUTUBE && !state.settings.offlineMode
        val want320Audio = !ytStreamOnlyExit && !track.isPodcastOrAudiobook && !state.settings.offlineMode &&
            (repo.isLosslessRequested(state.settings, forDownload = false) || repo.is320KbpsRequested(state.settings, forDownload = false))
        val cachedAudio = instantLocal
            ?: if (ytStreamOnlyExit) null else {
                resolvedStreamCache[track.id]
                    ?.takeIf { (System.currentTimeMillis() - it.second) < 90L * 60_000L && (!want320Audio || it.first.isVerified320KbpsStream()) }
                    ?.first
                ?: PlaybackDiskManager.getInstantCachedStream(getApplication(), track.id)
                    ?.takeIf { !want320Audio || it.isVerified320KbpsStream() }
                ?: if (!want320Audio) InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id) else null
            }

        if (cachedAudio != null) {
            audioEngine.playResolved(cachedAudio, track, videoMode = false, startPositionMs = pos, autoPlay = playing)
            _uiState.update {
                it.copy(
                    isVideoMode = false,
                    activeVideoClipId = null,
                    isFindingVideoClip = false,
                    isUsingWebEngine = false,
                    resolvedStreams = cachedAudio,
                    isResolvingStream = false
                )
            }
            return
        }

        if (!want320Audio && track.source == StreamSource.YOUTUBE && !state.settings.offlineMode &&
            (ytStreamOnlyExit || state.settings.ytEngineMode == YouTubeEngineMode.WEB_DIRECT || track.id in webFallbackTrackIds)
        ) {
            _uiState.update { it.copy(isVideoMode = false, activeVideoClipId = null, isFindingVideoClip = false, isResolvingStream = false) }
            activateWebFallback(track, startAtMs = pos, autoPlay = playing)
            return
        }

        _uiState.update { it.copy(isVideoMode = false, activeVideoClipId = null, isFindingVideoClip = false, isResolvingStream = true) }
        resolveAndStartTrack(track, attempt = 0, forceVideo = false, startAtMs = pos, autoPlay = playing)
        return
    }

    if (state.settings.offlineMode || track.source != StreamSource.YOUTUBE) {
        _uiState.update { it.copy(statusMessage = s.t("קליפ וידאו אינו זמין במצב אופליין", "Music video is unavailable in Offline Mode")) }
        return
    }

    activeVideoToggleJob = viewModelScope.launch {
        prefetchJob?.cancel()
        InnerTubeTurboStreamEngine.cancelAllBackgroundWork()
        _uiState.update { it.copy(isFindingVideoClip = true) }
        val matchedOfficialId = if (track.isPodcastOrAudiobook) {
            track.id
        } else {
            officialVideoCache[track.id] ?: repo.findOfficialMusicVideoId(track, state.settings)?.also { officialVideoCache[track.id] = it }
        }
        val officialId = matchedOfficialId ?: track.id

        val latest = _uiState.value
        if (latest.currentTrack?.id != track.id || latest.settings.offlineMode) {
            _uiState.update { it.copy(isFindingVideoClip = false) }
            return@launch
        }

        // Always resolve the CLIP's own video+audio streams (never reuse audio-only/offline stream!)
        val ytStreamOnlyVid = VerifiedStreamingServersStore.ensureLoaded(getApplication()).youtubeStreamOnly
        val nativeVideo = if (!ytStreamOnlyVid && latest.settings.ytEngineMode != YouTubeEngineMode.WEB_DIRECT) {
            resolveOnlineVideoStreams(officialId)
        } else null

        val afterResolve = _uiState.value
        if (afterResolve.currentTrack?.id != track.id || afterResolve.settings.offlineMode) {
            _uiState.update { it.copy(isFindingVideoClip = false) }
            return@launch
        }

        // Capture live timestamp right before switching so there is zero jump, then STOP old audio stream completely!
        val pos = afterResolve.positionMs
        val clipTrack = track.copy(id = officialId)
        audioEngine.stopImmediately()

        val switchNotice = when {
            officialId != track.id -> s.t("הוחלף לקליפ הרשמי (שמע ווידאו מהקליפ)", "Switched to official music video & clip audio")
            matchedOfficialId == null && !track.isPodcastOrAudiobook -> s.t("מציג את סרטון המקור (לא נמצא קליפ רשמי נפרד)", "Showing original track video (no separate official clip)")
            else -> null
        }

        retryAttemptForCurrent = 0
        resetPositionStabilizer(track.id, pos)
        if (nativeVideo != null && nativeVideo.hasVideoClip) {
            val vidCapH = repo.recommendedMaxVideoHeight(afterResolve.settings)
            audioEngine.playResolved(nativeVideo, clipTrack, videoMode = true, startPositionMs = pos, autoPlay = true, maxVideoHeight = vidCapH)
            _uiState.update {
                it.copy(
                    isVideoMode = true,
                    isUsingWebEngine = false,
                    resolvedStreams = nativeVideo,
                    activeVideoClipId = officialId,
                    videoAspectRatio = 16f / 9f,
                    isFindingVideoClip = false,
                    isResolvingStream = false,
                    statusMessage = switchNotice
                )
            }
        } else {
            audioEngine.playViaWebEngine(officialId, pos, track.title, track.artist, objectFitCover = false)
            _uiState.update {
                it.copy(
                    isVideoMode = true,
                    isUsingWebEngine = true,
                    activeVideoClipId = officialId,
                    videoAspectRatio = 16f / 9f,
                    isFindingVideoClip = false,
                    isResolvingStream = false,
                    statusMessage = switchNotice
                )
            }
        }
    }
}

/**
 * Live Clip Quality & Engine Switcher (720p / 480p / 360p / WebView) at the EXACT playing timestamp!
 */
fun AppViewModel.switchClipQualityOrEngine(targetMaxHeight: Int, forceWebEngine: Boolean) {
    val st = _uiState.value
    val track = st.currentTrack ?: return
    if (!st.isVideoMode || st.settings.offlineMode || track.source != StreamSource.YOUTUBE) return
    val clipId = st.activeVideoClipId?.takeIf { it.isNotBlank() } ?: track.id
    val pos = st.positionMs.coerceAtLeast(0L)
    val s = st.strings

    activeResolveTrackJob?.cancel()
    activeVideoToggleJob?.cancel()

    if (forceWebEngine) {
        audioEngine.stopImmediately()
        resetPositionStabilizer(track.id, pos)
        audioEngine.playViaWebEngine(clipId, pos, track.title, track.artist, objectFitCover = false)
        _uiState.update {
            it.copy(
                isUsingWebEngine = true,
                isVideoMode = true,
                isResolvingStream = false,
                statusMessage = s.t("הוחלף לנגן WebView לקליפ", "Switched clip to WebView engine")
            )
        }
        return
    }

    val safeH = targetMaxHeight.coerceIn(360, 720)
    resolvedVideoCache.remove(clipId)
    activeVideoToggleJob = viewModelScope.launch {
        _uiState.update { it.copy(isFindingVideoClip = true) }
        val freshVid = resolveOnlineVideoStreams(clipId, attempt = 0, maxHeightOverride = safeH)
        if (_uiState.value.currentTrack?.id != track.id || !_uiState.value.isVideoMode) {
            _uiState.update { it.copy(isFindingVideoClip = false) }
            return@launch
        }
        val livePos = _uiState.value.positionMs.coerceAtLeast(0L)
        if (freshVid != null && freshVid.hasVideoClip) {
            audioEngine.stopImmediately()
            resetPositionStabilizer(track.id, livePos)
            audioEngine.playResolved(freshVid, track.copy(id = clipId), videoMode = true, startPositionMs = livePos, autoPlay = true, maxVideoHeight = safeH)
            _uiState.update {
                it.copy(
                    isUsingWebEngine = false,
                    resolvedStreams = freshVid,
                    isFindingVideoClip = false,
                    statusMessage = s.t("איכות הקליפ הוגדרה ל-${safeH}p", "Clip quality set to ${safeH}p")
                )
            }
        } else {
            _uiState.update { it.copy(isFindingVideoClip = false, statusMessage = s.t("לא ניתן היה להחליף איכות כרגע", "Could not switch clip quality right now")) }
        }
    }
}

fun AppViewModel.setPlayingExplicit(willPlay: Boolean) {
    val state = _uiState.value
    val current = state.currentTrack
    if (state.samplesFeed != null) {
        sampleUserPaused = !willPlay
    }
    if (willPlay) {
        userExplicitlyPausedAtMs = 0L
        gentleFadeJob?.cancel()
        BedtimeFadeOutStore.consumeSavedVolumeToRestore(getApplication())?.let { savedVol ->
            audioEngine.setSystemVolumeFraction(savedVol)
        }
    }
    if (!willPlay) {
        userExplicitlyPausedAtMs = SystemClock.elapsedRealtime()
        activeResolveWantsAutoPlay = false
        taskSurvivalJob?.cancel()
        gentleFadeJob?.cancel()
        BedtimeFadeOutStore.clearActiveFadeOnly()
        // Cancel any in-flight startup watchdog, error retry, stream resolution, or video clip switch
        // and clear pending network-recovery flag so NOTHING can auto-resume behind the user's back after Pause!
        hadNetworkPlaybackFailure = false
        activeStartupStallWatchdogJob?.cancel()
        activeErrorRetryJob?.cancel()
        if (state.isResolvingStream) activeResolveTrackJob?.cancel()
        if (state.isFindingVideoClip) activeVideoToggleJob?.cancel()
        if (current != null && current.isPodcastOrAudiobook && state.positionMs > 0L) {
            savePodcastProgress(current.id, state.positionMs, forceDisk = true)
        }
    }
    audioEngine.setPlaying(
        playing = willPlay,
        onNeedRetry = {
            if (current != null) {
                val inFg = OmniBeatDynamicAppIcon.isAppCurrentlyInForeground()
                val allowVidRetry = state.isVideoMode && inFg
                val clipId = if (allowVidRetry) (state.activeVideoClipId ?: current.id) else null
                val want320Retry = !allowVidRetry && !current.isPodcastOrAudiobook && !state.settings.offlineMode &&
                    (repo.isLosslessRequested(state.settings, forDownload = false) || repo.is320KbpsRequested(state.settings, forDownload = false))
                val ytOnlyRetry = VerifiedStreamingServersStore.ensureLoaded(getApplication()).youtubeStreamOnly
                val preferWebDirectOnly = inFg &&
                    !want320Retry &&
                    current.source == StreamSource.YOUTUBE &&
                    !SonifyEducationalHub.isDirectEducationalTrack(current) &&
                    !SonifyWorkoutHub.isDirectWorkoutTrack(current) &&
                    !SonifyComedyHub.isDirectComedyTrack(current) &&
                    !state.settings.offlineMode &&
                    (ytOnlyRetry || state.settings.ytEngineMode == YouTubeEngineMode.WEB_DIRECT)
                if (preferWebDirectOnly) {
                    activateWebFallback(current, startAtMs = state.positionMs, autoPlay = true, videoIdOverride = clipId)
                } else {
                    resolvedStreamCache.remove(current.id)
                    PlaybackDiskManager.invalidateResolvedStream(getApplication(), current.id)
                    InnerTubeTurboStreamEngine.markStreamSlowAndEvict(current.id, state.resolvedStreams?.codecLabel)
                    retryAttemptForCurrent = 0
                    activeResolveWantsAutoPlay = true
                    if (!inFg) {
                        SonifyWidgetPlaybackService.ensureKeepAliveStarted(getApplication(), current.title, current.artist)
                    }
                    _uiState.update { it.copy(isResolvingStream = true, isUsingWebEngine = false, isVideoMode = allowVidRetry) }
                    resolveAndStartTrack(
                        track = current,
                        attempt = 0,
                        forceVideo = allowVidRetry,
                        startAtMs = state.positionMs,
                        autoPlay = true,
                        videoIdOverride = clipId
                    )
                }
            }
        }
    )
    _uiState.update {
        it.copy(
            isPlaying = willPlay,
            isResolvingStream = if (!willPlay) false else it.isResolvingStream,
            isPlayerBuffering = if (!willPlay) false else it.isPlayerBuffering,
            isFindingVideoClip = if (!willPlay) false else it.isFindingVideoClip
        )
    }
    audioEngine.forceRefreshMediaSessionState(playingOverride = willPlay)
    if (current != null && state.samplesFeed == null) {
        syncTopMediaPill(current, willPlay, force = true)
        val isLiked = state.likedTracks.any { it.id == current.id }
        val dur = state.durationMs.coerceAtLeast(current.durationMs)
        val permille = if (dur > 0L) ((state.positionMs * 1000L) / dur).toInt() else 0
        lastWidgetTrackId = current.id
        lastWidgetPlaying = willPlay
        lastWidgetPushMs = System.currentTimeMillis()
        pushWidgetAsync(current.title, current.artist, current.artworkUrl, willPlay, isLiked, permille)
    }
    if (!isApplyingRemoteJam && state.samplesFeed == null && state.jamState.active && (state.jamState.isHost || state.jamState.guestsCanControlQueue)) {
        publishJamState(if (willPlay) "PLAY" else "PAUSE", playingOverride = willPlay)
    }
}

fun AppViewModel.togglePlayPause() {
    val st = _uiState.value
    if (st.currentTrack == null) {
        handleWidgetCommand(SonifyWidget.ACTION_PLAY_PAUSE, isColdStart = false)
        return
    }
    if (st.isResolvingStream && !audioEngine.isPlaybackDesired()) {
        setPlayingExplicit(true)
        return
    }
    val brokenOrIdle = audioEngine.hasFatalPlaybackErrorOrIdle()
    val resolvingLive = st.isResolvingStream && (activeResolveTrackJob?.isActive == true || activeErrorRetryJob?.isActive == true)
    val currentlyActive = !brokenOrIdle && (audioEngine.isActuallyPlaying() || audioEngine.isPlaybackDesired() || resolvingLive || st.isFindingVideoClip)
    setPlayingExplicit(!currentlyActive)
}

fun AppViewModel.seekTo(ms: Long) {
    val st = _uiState.value
    val dur = st.durationMs
    val clamped = if (dur > 2_000L) ms.coerceIn(0L, dur - 600L) else ms.coerceAtLeast(0L)
    uiSeekOriginPosMs = st.positionMs
    pendingUiSeekMs = clamped
    uiSeekLockUntilMs = System.currentTimeMillis() + 900L
    resetPositionStabilizer(st.currentTrack?.id.orEmpty(), clamped)
    if (st.currentTrack?.isPodcastOrAudiobook == true && st.samplesFeed == null) {
        savePodcastProgress(st.currentTrack.id, clamped, forceDisk = true)
    }
    _uiState.update { it.copy(positionMs = clamped) }
    audioEngine.seekTo(clamped)
    val state = _uiState.value
    if (!isApplyingRemoteJam && state.samplesFeed == null && state.jamState.active && (state.jamState.isHost || state.jamState.guestsCanControlQueue)) {
        publishJamState("SEEK", posOverride = clamped)
    }
}

fun AppViewModel.skipNext(announceDjIfEnabled: Boolean = false) {
    val state = _uiState.value
    if (state.queue.isEmpty()) return

    val activePl = activePlaylistContext
    val isLockedToPlaylist = activePl != null && !state.smartShuffleEnabled

    // Ensure no stray smart-injected tracks remain when Smart Shuffle is OFF inside a playlist
    val effectiveQueue = if (isLockedToPlaylist && activePl != null) {
        val plTrackIds = activePl.tracks.map { it.id }.toSet()
        val onlyPl = state.queue.filter { !it.isSmartInjected && (plTrackIds.isEmpty() || it.id in plTrackIds) }
        if (onlyPl.isNotEmpty()) onlyPl else state.queue
    } else state.queue

    val curIdxInEffective = effectiveQueue.indexOfFirst { it.id == state.currentTrack?.id }
        .takeIf { it >= 0 } ?: state.currentIndex.coerceIn(0, effectiveQueue.lastIndex)

    val nextIdx = when {
        state.shuffleEnabled && effectiveQueue.size > 1 -> {
            var candidateIdx = ShuffleDeckManager.nextShuffledIndex(
                queue = effectiveQueue,
                currentIndex = curIdxInEffective,
                repeatAll = state.repeatMode == RepeatMode.ALL
            )
            if (candidateIdx in effectiveQueue.indices &&
                ArtistCooldownStore.isInCooldown(getApplication(), effectiveQueue[candidateIdx].artist)
            ) {
                val cooledPool = effectiveQueue.indices.filter { i ->
                    i != curIdxInEffective && !ArtistCooldownStore.isInCooldown(getApplication(), effectiveQueue[i].artist)
                }
                if (cooledPool.isNotEmpty()) {
                    candidateIdx = cooledPool.random()
                }
            }
            candidateIdx
        }
        curIdxInEffective + 1 < effectiveQueue.size -> curIdxInEffective + 1
        state.repeatMode == RepeatMode.ALL -> 0
        else -> -1
    }

    if (nextIdx in effectiveQueue.indices) {
        val nextTrack = effectiveQueue[nextIdx]
        playTrack(
            track = nextTrack,
            list = effectiveQueue,
            keepDjActive = state.isAiDjActive,
            sourcePlaylist = activePl
        )
        if (announceDjIfEnabled && state.isAiDjActive && state.settings.djBetweenTracksVoice) {
            val isEn = state.strings.isEn
            val line = if (isEn) "Up next, ${nextTrack.title} by ${nextTrack.artist}."
            else "השיר הבא בסט: ${nextTrack.title} של ${nextTrack.artist}."
            audioEngine.speakDjAnnouncement(line, isEn, forceAllow = true)
        }
    } else if (isLockedToPlaylist && activePl != null) {
        // Strictly stay inside the defined playlist — NEVER abandon it for unrelated Autoplay tracks!
        val s = state.strings
        setPlayingExplicit(false)
        _uiState.update {
            it.copy(
                statusMessage = s.t(
                    "הגעת לסוף הפלייליסט \"${activePl.name}\" (הפעל חזרה או Smart Shuffle להמשך)",
                    "Reached the end of \"${activePl.name}\" (enable Repeat or Smart Shuffle to continue)"
                )
            )
        }
    } else if (state.settings.autoplayEnabled && !state.settings.offlineMode) {
        val current = state.currentTrack ?: return
        _uiState.update { it.copy(statusMessage = it.strings.t("Autoplay • טוען שיר דומה...", "Autoplay • Loading similar track...")) }
        viewModelScope.launch {
            val related = repo.searchTracks(current.artist, _uiState.value.settings, maxResults = 15)
                .filterNot { cand -> _uiState.value.queue.any { it.id == cand.id } || isTrackHiddenOrSnoozed(cand.id) || isAutoSkippedByVersionShield(cand) }
                .take(8)
            if (related.isNotEmpty()) playTrack(related.first(), _uiState.value.queue + related, keepDjActive = state.isAiDjActive)
        }
    }
}

fun AppViewModel.skipPrevious() {
    val state = _uiState.value
    if (state.positionMs > 3000L) { seekTo(0L); return }
    if (state.queue.isEmpty()) return
    val activePl = activePlaylistContext
    val prevIdx = if (state.shuffleEnabled) {
        ShuffleDeckManager.previousHistoryIndex(state.queue, state.currentTrack?.id)
            .takeIf { it >= 0 }
            ?: (state.currentIndex - 1).coerceAtLeast(0)
    } else if (state.currentIndex > 0) {
        state.currentIndex - 1
    } else if (state.repeatMode == RepeatMode.ALL && state.queue.size > 1) {
        state.queue.lastIndex
    } else {
        0
    }
    playTrack(
        track = state.queue[prevIdx],
        list = state.queue,
        keepDjActive = state.isAiDjActive,
        sourcePlaylist = activePl
    )
}

internal fun AppViewModel.handleTrackEnded() {
    val state = _uiState.value
    if (state.samplesFeed != null) {
        val trk = state.currentTrack ?: return
        val hookMs = activeSampleHookStartMs.takeIf { it > 0L } ?: computeSampleHookStartMs(trk)
        val dur = state.durationMs.coerceAtLeast(trk.durationMs)
        val safeLoopMs = if (dur > 20_000L && hookMs < dur - 12_000L) hookMs else 0L
        lastSampleLoopTriggerMs = System.currentTimeMillis()
        resetPositionStabilizer(trk.id, safeLoopMs)
        audioEngine.seekTo(safeLoopMs)
        audioEngine.setPlaying(true) { playSampleTrack(trk) }
        return
    }
    PersonalTasteAiEngine.finalizeCurrentSession(getApplication(), naturalEnd = true)
    val finished = state.currentTrack
    if (finished != null) {
        ListenLaterInboxStore.onTrackFinishedPlaying(getApplication(), finished.id)
        if (finished.isPodcastOrAudiobook) {
            val updated = state.podcastProgressMap.toMutableMap().apply { remove(finished.id) }
            prefs.edit().putString("podcast_progress_map", AppStatePersistence.encodePodcastProgress(updated)).apply()
            _uiState.update { it.copy(podcastProgressMap = updated) }
        } else {
            LongTrackResumeStore.clearEntry(getApplication(), finished.id)
        }
    }
    if (SmartSleepByTracksManager.onTrackEndedShouldStop()) {
        setPlayingExplicit(false)
        _uiState.update { it.copy(statusMessage = it.strings.t("טיימר שינה לפי שירים הסתיים • ההשמעה נעצרה", "Track-count sleep timer finished • Paused")) }
        return
    }
    val finiteLoopProgress = TrackRepeatCounterManager.consumeRepeatIfArmed(finished?.id)
    if (finiteLoopProgress != null && finished != null) {
        val (loopNum, totalLoops) = finiteLoopProgress
        val restartMs = TrackTrimStore.getTrim(finished.id)?.startMs ?: 0L
        lastOutroTrimSkipKey = ""
        PersonalTasteAiEngine.onTrackSessionStarted(
            context = getApplication(),
            track = finished,
            durationMs = state.durationMs.coerceAtLeast(finished.durationMs),
            excludedFromTaste = activePlaylistContext?.excludeFromTaste == true,
            isPrivateSession = state.settings.privateSession,
            isSamplePreview = false
        )
        seekTo(restartMs)
        setPlayingExplicit(true)
        _uiState.update {
            it.copy(
                statusMessage = it.strings.t(
                    "חזרה ספורה ($loopNum/$totalLoops) • ${finished.title}",
                    "Finite Repeat ($loopNum/$totalLoops) • ${finished.title}"
                )
            )
        }
        return
    }
    if (state.repeatMode == RepeatMode.ONE) {
        if (finished != null) {
            PersonalTasteAiEngine.onTrackSessionStarted(
                context = getApplication(),
                track = finished,
                durationMs = state.durationMs.coerceAtLeast(finished.durationMs),
                excludedFromTaste = activePlaylistContext?.excludeFromTaste == true,
                isPrivateSession = state.settings.privateSession,
                isSamplePreview = false
            )
        }
        seekTo(0L)
        setPlayingExplicit(true)
    } else {
        skipNext(announceDjIfEnabled = true)
    }
}

fun AppViewModel.cycleShuffleMode() {
    val state = _uiState.value
    val s = state.strings
    when {
        !state.shuffleEnabled -> {
            ShuffleDeckManager.resetCycleKeepCurrent(state.currentTrack?.id, state.queue)
            _uiState.update {
                it.copy(
                    shuffleEnabled = true,
                    smartShuffleEnabled = false,
                    statusMessage = s.t("ערבוב הופעל (ללא חזרה על שירים שכבר נשמעו)", "Shuffle ON (no repeats)")
                )
            }
        }
        !state.smartShuffleEnabled && !state.settings.offlineMode -> {
            _uiState.update { it.copy(shuffleEnabled = true, smartShuffleEnabled = true, statusMessage = s.t("Smart Shuffle הופעל", "Smart Shuffle ON")) }
            injectSmartShuffleTracks()
        }
        else -> {
            // Strip any smart-injected tracks from the queue when Smart Shuffle turns OFF so playlist stays 100% pure
            val cleanedQueue = state.queue.filterNot { it.isSmartInjected && it.id != state.currentTrack?.id }
            val newIdx = cleanedQueue.indexOfFirst { it.id == state.currentTrack?.id }.coerceAtLeast(0)
            _uiState.update {
                it.copy(
                    shuffleEnabled = false,
                    smartShuffleEnabled = false,
                    queue = if (cleanedQueue.isNotEmpty()) cleanedQueue else it.queue,
                    currentIndex = if (cleanedQueue.isNotEmpty()) newIdx else it.currentIndex,
                    statusMessage = s.t("ערבוב כובה (חזר לסדר הפלייליסט המקורי)", "Shuffle OFF (original playlist order)")
                )
            }
        }
    }
}

private fun AppViewModel.injectSmartShuffleTracks() {
    val st = _uiState.value
    val current = st.currentTrack ?: return
    viewModelScope.launch {
        val fromCommunity = st.communityTasteTracks
            .filterNot { cand -> _uiState.value.queue.any { it.id == cand.id } || isTrackHiddenOrSnoozed(cand.id) || isAutoSkippedByVersionShield(cand) }
            .shuffled()
            .take(3)
        val fromSearch = repo.searchTracks(current.artist, _uiState.value.settings, maxResults = 10)
            .filterNot { cand -> _uiState.value.queue.any { it.id == cand.id } || fromCommunity.any { it.id == cand.id } || isTrackHiddenOrSnoozed(cand.id) || isAutoSkippedByVersionShield(cand) }
            .take(3)
        val similar = (fromCommunity + fromSearch).distinctBy { it.id }.take(5).map { it.copy(isSmartInjected = true) }
        if (similar.isNotEmpty()) _uiState.update { it.copy(queue = it.queue + similar) }
    }
}

fun AppViewModel.cycleRepeatMode() {
    _uiState.update {
        val s = it.strings
        val next = when (it.repeatMode) { RepeatMode.OFF -> RepeatMode.ALL; RepeatMode.ALL -> RepeatMode.ONE; RepeatMode.ONE -> RepeatMode.OFF }
        val msg = when (next) {
            RepeatMode.OFF -> s.t("חזרה כובתה", "Repeat OFF")
            RepeatMode.ALL -> s.t("חזור על הכל", "Repeat All")
            RepeatMode.ONE -> s.t("חזור על שיר אחד", "Repeat One")
        }
        it.copy(repeatMode = next, statusMessage = msg)
    }
}

fun AppViewModel.moveQueueItem(from: Int, to: Int) {
    val list = _uiState.value.queue.toMutableList()
    if (from !in list.indices || to !in list.indices || from == to) return
    list.add(to, list.removeAt(from))
    _uiState.update { it.copy(queue = list, currentIndex = list.indexOfFirst { t -> t.id == it.currentTrack?.id }) }
}

fun AppViewModel.removeFromQueue(index: Int) {
    val list = _uiState.value.queue.toMutableList()
    if (index !in list.indices || index == _uiState.value.currentIndex) return
    list.removeAt(index)
    val newIdx = if (index < _uiState.value.currentIndex) _uiState.value.currentIndex - 1 else _uiState.value.currentIndex
    _uiState.update { it.copy(queue = list, currentIndex = newIdx) }
}

fun AppViewModel.addToQueue(track: Track) {
    _uiState.update { it.copy(queue = it.queue + track, statusMessage = it.strings.t("נוסף לתור ההשמעה", "Added to queue")) }
}

fun AppViewModel.playNextInQueue(track: Track) {
    val st = _uiState.value
    if (st.queue.isEmpty() || st.currentIndex !in st.queue.indices) {
        playTrack(track, listOf(track))
        return
    }
    val mutable = st.queue.toMutableList()
    val insertPos = (st.currentIndex + 1).coerceIn(0, mutable.size)
    mutable.add(insertPos, track)
    _uiState.update {
        it.copy(
            queue = mutable,
            statusMessage = it.strings.t("יתנגן הבא: ${track.title}", "Playing next: ${track.title}")
        )
    }
}

fun AppViewModel.forceReloadCurrentStreamAtPosition(silent: Boolean = false) {
    val st = _uiState.value
    val track = st.currentTrack ?: return
    val pos = st.positionMs.coerceAtLeast(0L)
    val isEduDirect = SonifyEducationalHub.isDirectEducationalTrack(track) || SonifyWorkoutHub.isDirectWorkoutTrack(track) || SonifyComedyHub.isDirectComedyTrack(track)
    val eduStuckOnRss = isEduDirect && (!st.isPlaying || st.isPlayerBuffering) &&
        !(st.resolvedStreams?.codecLabel.orEmpty().contains("YouTube", ignoreCase = true))
    val targetAttempt = if (eduStuckOnRss) 1 else 0
    if (SonifyEducationalHub.isDirectEducationalTrack(track)) SonifyEducationalHub.clearCachedStreamForTrack(track.id)
    if (SonifyWorkoutHub.isDirectWorkoutTrack(track)) SonifyWorkoutHub.clearCachedStreamForTrack(track.id)
    if (SonifyComedyHub.isDirectComedyTrack(track)) SonifyComedyHub.clearCachedStreamForTrack(track.id)
    resolvedStreamCache.remove(track.id)
                    PlaybackDiskManager.invalidateResolvedStream(getApplication(), track.id)
    resolvedVideoCache.remove(track.id)
    st.activeVideoClipId?.let { resolvedVideoCache.remove(it) }
    InnerTubeTurboStreamEngine.markStreamSlowAndEvict(track.id, st.resolvedStreams?.codecLabel)
    retryAttemptForCurrent = targetAttempt
    hadNetworkPlaybackFailure = false
    if (!silent) {
        SonifyStabilityEventLog.record("RELOAD", "Manual fresh reload for ${track.title}")
        val msg = if (eduStuckOnRss) {
            st.strings.t("מחליף למקור גיבוי YouTube לפרק...", "Switching episode to YouTube audio fallback...")
        } else {
            st.strings.t("מרענן זרם שמע מחדש...", "Reloading fresh stream...")
        }
        _uiState.update { it.copy(isResolvingStream = true, statusMessage = msg) }
    } else {
        _uiState.update { it.copy(isResolvingStream = true) }
    }
    resolveAndStartTrack(
        track = track,
        attempt = targetAttempt,
        forceVideo = st.isVideoMode,
        startAtMs = pos,
        autoPlay = true,
        videoIdOverride = if (st.isVideoMode) (st.activeVideoClipId ?: track.id) else null
    )
}

internal fun AppViewModel.handleFinalUnplayableTrack(track: Track, code: String) {
    val st = _uiState.value
    val stab = SonifyStabilityStore.ensureLoaded(getApplication())
    SonifyStabilityEventLog.record("ERROR", "${track.title} failed ($code)")
    if (stab.autoSkipUnplayableOnError && st.queue.size > 1 && consecutiveAutoSkipCount < 3) {
        consecutiveAutoSkipCount++
        SonifyStabilityEventLog.record("AUTO_SKIP", "Skipped unplayable track ${track.title} (#$consecutiveAutoSkipCount)", countsAsHeal = true)
        _uiState.update {
            it.copy(
                isResolvingStream = false,
                isPlayerBuffering = false,
                statusMessage = it.strings.t("שיר לא זמין ($code) • מדלג אוטומטית לבא", "Track unavailable ($code) • Auto-skipping")
            )
        }
        skipNext()
    } else {
        activeResolveWantsAutoPlay = false
        _uiState.update { it.copy(isPlaying = false, isResolvingStream = false, isPlayerBuffering = false, statusMessage = "Error ($code)") }
        if (st.samplesFeed == null) {
            val isLiked = st.likedTracks.any { it.id == track.id }
            val dur = st.durationMs.coerceAtLeast(track.durationMs)
            val permille = if (dur > 0L) ((st.positionMs * 1000L) / dur).toInt() else 0
            lastWidgetTrackId = track.id
            lastWidgetPlaying = false
            lastWidgetPushMs = System.currentTimeMillis()
            pushWidgetAsync(track.title, track.artist, track.artworkUrl, false, isLiked, permille)
        }
    }
}

// ---------- Multi-Provider AI Lyrics Translation & Manual Retry ----------
fun AppViewModel.toggleTranslateLyrics(forceTargetLang: LyricsLanguage? = null) {
    val st = _uiState.value
    val s = st.strings
    val track = st.currentTrack ?: return
    if (st.lyrics.isEmpty()) return

    val targetLang = forceTargetLang ?: st.settings.lyricsTargetLanguage
    if (forceTargetLang != null && forceTargetLang != st.settings.lyricsTargetLanguage) {
        updateSettings(st.settings.copy(lyricsTargetLanguage = forceTargetLang))
    }

    if (st.showTranslatedLyrics && forceTargetLang == null) {
        _uiState.update { it.copy(showTranslatedLyrics = false, lyricsTranslateError = null) }
        return
    }

    val cacheKey = "${track.id}_${targetLang.name}"
    translatedLyricsCache[cacheKey]?.let { cached ->
        _uiState.update { it.copy(lyrics = cached, showTranslatedLyrics = true, isTranslatingLyrics = false, lyricsTranslateError = null) }
        return
    }

    if (st.settings.offlineMode) {
        val msg = s.t("תרגום מילים דורש חיבור לאינטרנט", "Lyrics translation requires internet")
        _uiState.update { it.copy(lyricsTranslateError = msg, statusMessage = msg) }
        return
    }

    if (!repo.aiClient.hasValidConfig(st.settings)) {
        val msg = s.t("חסר מפתח API — הזן אותו בהגדרות ← בינה מלאכותית", "Missing API Key — add it in Settings -> AI")
        _uiState.update { it.copy(lyricsTranslateError = msg, statusMessage = msg) }
        return
    }

    if (st.isTranslatingLyrics) return
    _uiState.update { it.copy(isTranslatingLyrics = true, lyricsTranslateError = null) }

    viewModelScope.launch {
        val (translated, err) = repo.translateLyrics(st.lyrics, targetLang, st.settings)
        if (_uiState.value.currentTrack?.id != track.id) return@launch
        if (translated != null) {
            translatedLyricsCache[cacheKey] = translated
            _uiState.update { it.copy(lyrics = translated, showTranslatedLyrics = true, isTranslatingLyrics = false, lyricsTranslateError = null) }
        } else {
            val finalErr = err ?: s.t("תרגום המילים נכשל — נסה שוב", "Lyrics translation failed — try again")
            _uiState.update { it.copy(isTranslatingLyrics = false, lyricsTranslateError = finalErr, statusMessage = finalErr) }
        }
    }
}

fun AppViewModel.retryLyrics(customQuery: String? = null) {
    val track = _uiState.value.currentTrack ?: return
    ActiveLyricsSourceStore.clearExclusions(track.id)
    _uiState.update { it.copy(isLoadingLyrics = true, showTranslatedLyrics = false, lyricsTranslateError = null) }
    lyricsJob?.cancel()
    lyricsJob = viewModelScope.launch {
        val liveDur = _uiState.value.durationMs.takeIf { it > 15_000L } ?: track.durationMs
        val lyricTrack = if (liveDur > 15_000L && liveDur != track.durationMs) track.copy(durationMs = liveDur) else track
        val lyrics = if (lyricTrack.isPodcastOrAudiobook && customQuery.isNullOrBlank()) {
            repo.fetchPodcastTranscript(lyricTrack, offlineOnly = _uiState.value.settings.offlineMode)
        } else {
            repo.fetchSyncedLyrics(lyricTrack, customQuery, offlineOnly = _uiState.value.settings.offlineMode, settings = _uiState.value.settings, forceRefresh = true)
        }
        if (_uiState.value.currentTrack?.id == track.id) {
            lastLyricsTrackId = track.id
            lastLyricsDurationUsedMs = liveDur
            _uiState.update { it.copy(lyrics = lyrics, isLoadingLyrics = false) }
        }
    }
}

fun AppViewModel.reloadLyricsAfterProviderChange() {
    repo.clearLyricsCache()
    val st = _uiState.value
    val cur = st.currentTrack ?: return
    if (cur.isPodcastOrAudiobook || st.settings.offlineMode || st.samplesFeed != null) return
    retryLyrics()
}

fun AppViewModel.tryNextLyricsProvider() {
    val st = _uiState.value
    val track = st.currentTrack ?: return
    if (track.isPodcastOrAudiobook || st.settings.offlineMode) return
    val enabledCount = LyricsProviderPrefsStore.ensureLoaded(getApplication()).orderedEnabled().size
    val excluded = ActiveLyricsSourceStore.excludeCurrentAndGetSet(track.id, enabledCount)
    val s = st.strings
    _uiState.update {
        it.copy(
            isLoadingLyrics = true,
            showTranslatedLyrics = false,
            lyricsTranslateError = null,
            statusMessage = s.t("מחפש מילים מספק אחר...", "Switching to next lyrics provider...")
        )
    }
    lyricsJob?.cancel()
    lyricsJob = viewModelScope.launch {
        val liveDur = _uiState.value.durationMs.takeIf { it > 15_000L } ?: track.durationMs
        val lyricTrack = if (liveDur > 15_000L && liveDur != track.durationMs) track.copy(durationMs = liveDur) else track
        var lyrics = repo.fetchSyncedLyrics(
            track = lyricTrack,
            offlineOnly = false,
            settings = _uiState.value.settings,
            forceRefresh = true,
            excludedProviders = excluded
        )
        if (lyrics.isEmpty() && excluded.isNotEmpty()) {
            ActiveLyricsSourceStore.clearExclusions(track.id)
            lyrics = repo.fetchSyncedLyrics(
                track = lyricTrack,
                offlineOnly = false,
                settings = _uiState.value.settings,
                forceRefresh = true
            )
        }
        if (_uiState.value.currentTrack?.id == track.id) {
            lastLyricsTrackId = track.id
            lastLyricsDurationUsedMs = liveDur
            val won = ActiveLyricsSourceStore.activeProviderFor(track.id)?.displayName
            _uiState.update {
                it.copy(
                    lyrics = lyrics,
                    isLoadingLyrics = false,
                    statusMessage = if (won != null) s.t("נטענו מילים מ-$won", "Loaded lyrics from $won") else it.statusMessage
                )
            }
        }
    }
}

/**
 * Silently upgrades or recovers synced lyrics WHILE THE SONG IS ALREADY PLAYING:
 * - Triggered automatically when ExoPlayer's real decoded duration arrives after initial fetch
 *   (or differs by >=2.5s), OR when initial fetch returned empty during a brief network blip.
 * - Keeps currently visible lyrics on screen (zero loading flicker) and hot-swaps in place;
 *   PlayerScreens immediately snaps the active line to the song's live playback position!
 */
internal fun AppViewModel.resyncLyricsMidPlayback(track: Track, realDurationMs: Long) {
    val st = _uiState.value
    if (st.currentTrack?.id != track.id || track.isPodcastOrAudiobook) return
    val settings = st.settings
    lyricsJob?.cancel()
    lyricsJob = viewModelScope.launch {
        val lyricTrack = if (realDurationMs > 15_000L) track.copy(durationMs = realDurationMs) else track
        val fresh = runCatching {
            repo.fetchSyncedLyrics(
                track = lyricTrack,
                offlineOnly = settings.offlineMode,
                settings = settings,
                forceRefresh = true
            )
        }.getOrDefault(emptyList())
        if (_uiState.value.currentTrack?.id != track.id) return@launch
        lastLyricsTrackId = track.id
        lastLyricsDurationUsedMs = realDurationMs
        if (fresh.isNotEmpty()) {
            _uiState.update { it.copy(lyrics = fresh, isLoadingLyrics = false, showTranslatedLyrics = false) }
            if (!settings.offlineMode && settings.autoTranslateLyrics && repo.aiClient.hasValidConfig(settings)) {
                toggleTranslateLyrics()
            }
        }
    }
}

// ---------- Sleep Timer ----------
fun AppViewModel.setSleepTimer(minutes: Int) {
    SmartSleepByTracksManager.clear()
    audioEngine.startSleepTimer(minutes) { left -> _uiState.update { it.copy(sleepMinutesLeft = left, sleepEndOfTrack = false) } }
    val s = _uiState.value.strings
    _uiState.update {
        it.copy(
            sleepEndOfTrack = false,
            statusMessage = if (minutes > 0) s.t("טיימר שינה ל-$minutes דקות", "Sleep timer: $minutes min")
            else s.t("טיימר השינה בוטל", "Sleep timer off")
        )
    }
}

fun AppViewModel.setSleepEndOfTrack() {
    SmartSleepByTracksManager.clear()
    audioEngine.setSleepEndOfTrack(true)
    _uiState.update { it.copy(sleepMinutesLeft = null, sleepEndOfTrack = true, statusMessage = it.strings.t("ייעצר בסיום השיר הנוכחי", "Stops at end of track")) }
}

fun AppViewModel.setSleepAfterSongs(songCount: Int) {
    audioEngine.startSleepTimer(0) {}
    audioEngine.setSleepEndOfTrack(false)
    SmartSleepByTracksManager.setTrackCount(songCount.takeIf { it > 0 })
    _uiState.update {
        it.copy(
            sleepMinutesLeft = null,
            sleepEndOfTrack = false,
            statusMessage = if (songCount > 0) it.strings.t("ייעצר אחרי $songCount שירים", "Stops after $songCount songs")
            else it.strings.t("טיימר השינה בוטל", "Sleep timer off")
        )
    }
}
