package com.sonify.app

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)
private val sampleSwitchToken = java.util.concurrent.atomic.AtomicLong(0L)

/**
 * Home Feed, Infinite AI Feed, Search, Artist Pages, Category Hubs,
 * Real Live Events, Vertical Song Samples Feed & Deep Links manager.
 */

// ---------- Recent Playlists with Progress Tracking (For Home Top Grid) ----------
internal fun AppViewModel.recordRecentPlaylistProgress(playlist: Playlist, track: Track) {
    if (_uiState.value.settings.privateSession) return
    if (playlist.tracks.isEmpty()) return

    val curList = _uiState.value.recentPlaylists
    val existing = curList.firstOrNull { it.playlistId == playlist.id }
    val trackIdx = playlist.tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
    val mergedListened = ((existing?.listenedTrackIds.orEmpty()) + track.id).distinct().takeLast(playlist.tracks.size.coerceAtLeast(1))

    val entry = RecentPlaylistEntry(
        playlistId = playlist.id,
        name = playlist.name,
        creator = playlist.creator,
        coverUrl = playlist.effectiveCoverUri.ifBlank { track.artworkUrl },
        isRemote = playlist.isRemote,
        totalTracks = playlist.tracks.size,
        listenedTrackIds = mergedListened,
        lastTrackIndex = trackIdx,
        lastPlayedAt = System.currentTimeMillis()
    )
    val updated = (listOf(entry) + curList.filterNot { it.playlistId == playlist.id }).take(10)
    _uiState.update { it.copy(recentPlaylists = updated) }
    viewModelScope.launch(Dispatchers.IO) {
        runCatching {
            prefs.edit().putString("recent_playlists", AppStatePersistence.encodeRecentPlaylists(updated)).apply()
        }
    }
}

fun AppViewModel.openRecentPlaylistEntry(entry: RecentPlaylistEntry) {
    val st = _uiState.value
    when (entry.playlistId) {
        "virtual_liked" -> { openLikedSongsPlaylist(); return }
        "virtual_offline" -> { openOfflineDownloadsPlaylist(); return }
        "virtual_local" -> { openLocalFilesPlaylist(); return }
    }
    st.playlists.firstOrNull { it.id == entry.playlistId }?.let { openPlaylist(it); return }
    val dynamicPool = st.homeMixPlaylists + listOfNotNull(st.daylistPlaylist) + st.infiniteSections.flatMap { it.playlists }
    dynamicPool.firstOrNull { it.id == entry.playlistId }?.let { openPlaylist(it); return }

    if (entry.isRemote) {
        openRemotePlaylist(RemotePlaylist(entry.playlistId, entry.name, entry.creator, entry.coverUrl))
    }
}

// ---------- Verified Real Live Events & Concert Detail Screen ----------
fun AppViewModel.loadRealLiveEvents(city: String, forceRefresh: Boolean = false) {
    val cleanCity = city.trim().ifBlank { "Tel Aviv" }
    val st = _uiState.value
    if (st.settings.offlineMode) {
        _uiState.update { it.copy(liveEventsSelectedCity = cleanCity, realLiveEvents = emptyList(), isLoadingLiveEvents = false) }
        return
    }

    if (!forceRefresh) {
        liveEventsCache[cleanCity]?.let { cached ->
            _uiState.update { it.copy(liveEventsSelectedCity = cleanCity, realLiveEvents = cached, isLoadingLiveEvents = false) }
            return
        }
    }

    _uiState.update { it.copy(liveEventsSelectedCity = cleanCity, isLoadingLiveEvents = true) }
    liveEventsJob?.cancel()
    liveEventsJob = viewModelScope.launch {
        val cur = _uiState.value
        val favArtists = PersonalTasteAiEngine.computeRankedTasteArtists(
            context = getApplication(),
            likedTracks = cur.likedTracks,
            recentTracks = cur.recentTracks,
            followedArtists = cur.followedArtists,
            stats = cur.stats,
            excludedArtists = cur.excludedArtistsFromTaste
        ).map { repo.lyricsEngine.cleanArtist(it.name) }
            .filter { it.length >= 2 }
            .distinct()
            .take(10)

        val verified = runCatching { repo.fetchRealLiveEvents(cleanCity, favArtists) }.getOrDefault(emptyList())
        if (verified.isNotEmpty()) {
            liveEventsCache[cleanCity] = verified
        }
        _uiState.update { latest ->
            if (latest.liveEventsSelectedCity == cleanCity) {
                latest.copy(realLiveEvents = verified, isLoadingLiveEvents = false)
            } else latest
        }
    }
}

fun AppViewModel.openLiveEventDetail(event: LiveEventItem) {
    _uiState.update { it.copy(showSettings = false, openedLiveEvent = event) }
}

fun AppViewModel.closeLiveEventDetail() {
    _uiState.update { it.copy(openedLiveEvent = null) }
}

fun AppViewModel.toggleSavedLiveEvent(eventId: String) {
    val cur = _uiState.value.savedLiveEventIds
    val updated = if (eventId in cur) cur - eventId else cur + eventId
    prefs.edit().putStringSet("saved_live_events", updated).apply()
    val s = _uiState.value.strings
    _uiState.update {
        it.copy(
            savedLiveEventIds = updated,
            statusMessage = if (eventId in updated) s.t("האירוע נשמר ברשימה שלך", "Event saved")
            else s.t("האירוע הוסר מהשמורים", "Event removed from saved")
        )
    }
}

// ---------- Dedicated Spotify-Style Category Hub Management ----------
fun AppViewModel.openCategoryHub(category: BrowseCategory) {
    if (SonifyComedyHub.isComedyCategory(category)) {
        _uiState.update {
            it.copy(
                showSettings = false,
                openedPlaylist = null,
                openedArtist = null,
                openedArtistProfile = null,
                openedLiveEvent = null,
                openedCategoryHub = null
            )
        }
        ComedyClubController.openHub()
        return
    }
    if (SonifyMemesHub.isMemesCategory(category)) {
        _uiState.update {
            it.copy(
                showSettings = false,
                openedPlaylist = null,
                openedArtist = null,
                openedArtistProfile = null,
                openedLiveEvent = null,
                openedCategoryHub = null
            )
        }
        MemesHubController.openHub()
        return
    }
    val spec = CategoryHubBlueprints.specFor(category)
    val isSelfManagedHub = spec.layout == CategoryHubLayout.MADE_FOR_YOU ||
        spec.layout == CategoryHubLayout.PODCASTS_HUB ||
        spec.layout == CategoryHubLayout.UPCOMING_RELEASES
    val cacheKey = "${category.titleEn}_-1"
    val cached = categoryHubCache[cacheKey]

    _uiState.update {
        it.copy(
            showSettings = false,
            openedPlaylist = null,
            openedArtist = null,
            openedArtistProfile = null,
            openedLiveEvent = null,
            openedCategoryHub = cached ?: CategoryHubState(
                category = category,
                layout = if (SonifyEducationalHub.isEducationalCategory(category)) CategoryHubLayout.GRID_SHOWS else spec.layout,
                subFilters = when {
                    SonifyEducationalHub.isEducationalCategory(category) -> SonifyEducationalHub.buildEducationalSubFilters(category)
                    SonifyWorkoutHub.isWorkoutCategory(category) -> SonifyWorkoutHub.buildWorkoutSubFilters(category)
                    else -> spec.subFilters
                },
                selectedSubFilterIndex = -1,
                isLoading = !isSelfManagedHub
            )
        )
    }

    if (isSelfManagedHub) return

    if (spec.layout == CategoryHubLayout.LIVE_EVENTS) {
        loadRealLiveEvents(_uiState.value.liveEventsSelectedCity)
    }
    if (cached != null) return

    categoryHubJob?.cancel()
    categoryHubJob = viewModelScope.launch {
        val loaded = repo.loadCategoryHubContent(category, -1, _uiState.value.settings)
        categoryHubCache[cacheKey] = loaded
        _uiState.update { cur ->
            if (cur.openedCategoryHub?.category?.titleEn == category.titleEn) cur.copy(openedCategoryHub = loaded)
            else cur
        }
    }
}

fun AppViewModel.selectCategorySubFilter(subFilterIndex: Int) {
    val activeHub = _uiState.value.openedCategoryHub ?: return
    val category = activeHub.category
    val cacheKey = "${category.titleEn}_$subFilterIndex"
    val cached = categoryHubCache[cacheKey]
    if (cached != null) {
        _uiState.update { it.copy(openedCategoryHub = cached) }
        return
    }
    _uiState.update {
        it.copy(openedCategoryHub = activeHub.copy(selectedSubFilterIndex = subFilterIndex, isLoading = true))
    }
    categoryHubJob?.cancel()
    categoryHubJob = viewModelScope.launch {
        val loaded = repo.loadCategoryHubContent(category, subFilterIndex, _uiState.value.settings)
        categoryHubCache[cacheKey] = loaded
        _uiState.update { cur ->
            if (cur.openedCategoryHub?.category?.titleEn == category.titleEn) cur.copy(openedCategoryHub = loaded)
            else cur
        }
    }
}

fun AppViewModel.closeCategoryHub() {
    categoryHubJob?.cancel()
    _uiState.update { it.copy(openedCategoryHub = null, openedLiveEvent = null) }
}

// ---------- Home Feed, Daylist & Infinite AI Feed ----------
private fun computeDaylistMeta(
    isEn: Boolean,
    filter: HomeFilter,
    topArtistHint: String? = null,
    preferHebrew: Boolean = false
): Pair<String, String> {
    if (filter == HomeFilter.AUDIOBOOKS) return (if (isEn) "Audiobook Pick of the Hour" else "ספר האודיו לשעה זו") to (if (isEn) "classic literature full audiobook" else "ספר שמע מלא בעברית")
    if (filter == HomeFilter.PODCASTS) return (if (isEn) "Podcast Episodes For You" else "פרקי פודקאסט נבחרים להיום") to (if (isEn) "top trending podcast episodes" else "פודקאסט ישראלי סיפורים")
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val seed = topArtistHint?.takeIf { it.isNotBlank() }
    return when (hour) {
        in 5..11 -> (if (isEn) "Daylist • Morning Energy" else "Daylist • אנרגיית בוקר") to when {
            seed != null -> "$seed morning upbeat hits"
            preferHebrew -> "בוקר ישראלי להיטים שמחים"
            else -> "upbeat pop morning"
        }
        in 12..16 -> (if (isEn) "Daylist • Afternoon Flow" else "Daylist • קצב צהריים") to when {
            seed != null -> "$seed hits mix"
            preferHebrew -> "להיטים ישראליים 2026"
            else -> "top hits 2026"
        }
        in 17..21 -> (if (isEn) "Daylist • Evening & Workout" else "Daylist • אווירת ערב ואימון") to when {
            seed != null -> "$seed energy workout"
            preferHebrew -> "אימון ישראלי להיטים קצביים"
            else -> "workout energy hip hop"
        }
        else -> (if (isEn) "Daylist • Late Night Chill" else "Daylist • צ'יל לילי מאוחר") to when {
            seed != null -> "$seed chill night"
            preferHebrew -> "לילה ישראלי שקט רגוע"
            else -> "late night chill r&b"
        }
    }
}

internal fun AppViewModel.filterByTaste(tracks: List<Track>): List<Track> {
    val st = _uiState.value
    val excl = st.excludedArtistsFromTaste
    val appCtx = getApplication<Application>()
    val likedIds = st.likedTracks.map { it.id }.toSet()
    val skippedIds = PersonalTasteAiEngine.getFrequentlySkippedTrackIds(appCtx, likedIds)
    val demotedArtists = PersonalTasteAiEngine.getDemotedArtistsToAvoid(appCtx, st.followedArtists)
    val excludedSingleTracks = SonifyPlusExperiencesStore.ensureLoaded(appCtx).excludedTrackIds
    return tracks.filterNot { trk ->
        isTrackHiddenOrSnoozed(trk.id) ||
            trk.id in skippedIds ||
            trk.id in excludedSingleTracks ||
            excl.any { a -> trk.artist.contains(a, true) } ||
            demotedArtists.any { da -> trk.artist.contains(da, true) }
    }
}

private fun AppViewModel.buildOfflineBackupPlaylist(): Playlist? {
    val state = _uiState.value
    val offlineTracks = collectAllOfflineTracks(state)
    if (offlineTracks.isEmpty()) return null
    return Playlist("offline_backup", if (state.strings.isEn) "Offline Backup" else "Offline Backup • גיבוי אוטומטי", "OmniBeat", "", offlineTracks.first().artworkUrl, customCoverBgHex = 0xFF007A5E, tracks = offlineTracks, isRemote = true, aiStyleTag = "OFFLINE")
}

private fun AppViewModel.buildOnRepeatPlaylist(artistPhotoUrl: String = ""): Playlist? {
    val state = _uiState.value
    val ctx = getApplication<Application>()
    val likedIds = state.likedTracks.map { it.id }.toSet()
    val pool = (state.recentTracks + state.likedTracks).distinctBy { it.id }
        .filterNot { it.isPodcastOrAudiobook || PersonalTasteAiEngine.isTrackRepeatedlySkipped(ctx, it.id, likedIds) }
        .let { list -> if (state.settings.offlineMode) list.filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL } else list }
    // Only include tracks with real repeat affinity (never 1-time casual plays or quick-skips!)
    val sorted = pool
        .map { t -> t to PersonalTasteAiEngine.computeTrackAffinityScore(ctx, t, likedIds, state.stats.trackPlayCounts[t.id] ?: 0) }
        .filter { (_, sc) -> sc >= 7.5f }
        .sortedByDescending { it.second }
        .map { it.first }
        .take(25)
    if (sorted.size < 2) return null
    return Playlist("on_repeat", if (state.strings.isEn) "On Repeat" else "On Repeat • חרשת עליהם", "OmniBeat", "", sorted.first().artworkUrl, customCoverBgHex = 0xFFE8115B, artistCoverUrl = artistPhotoUrl, tracks = sorted, isRemote = true, aiStyleTag = "REPEAT")
}

private fun AppViewModel.buildRepeatRewindPlaylist(artistPhotoUrl: String = ""): Playlist? {
    val state = _uiState.value
    val pool = state.likedTracks.reversed().take(25)
    if (pool.size < 3) return null
    return Playlist("repeat_rewind", if (state.strings.isEn) "Repeat Rewind" else "Repeat Rewind • נוסטלגיה", "OmniBeat", "", pool.first().artworkUrl, customCoverBgHex = 0xFF2D46B9, artistCoverUrl = artistPhotoUrl, tracks = pool, isRemote = true, aiStyleTag = "REWIND")
}

private fun AppViewModel.buildOfflineBackupAndSpecialMixes() {
    val st = _uiState.value
    val playableOffline = (collectAllOfflineTracks(st) + st.localAudioTracks).distinctBy { it.id }
    _uiState.update {
        it.copy(
            isLoadingHome = false,
            communityTasteTracks = emptyList(),
            communityTastePlaylists = emptyList(),
            homeMixPlaylists = listOfNotNull(buildOfflineBackupPlaylist(), buildOnRepeatPlaylist()),
            readyYoutubePlaylists = emptyList(),
            infiniteSections = emptyList(),
            daylistPlaylist = null,
            trendingSongs = playableOffline.take(20)
        )
    }
}


// ---------- Persistent Home Screen Cache & Configurable Auto-Refresh (Saves AI Credits!) ----------
enum class HomeFeedRefreshInterval(
    val hours: Int,
    val labelHe: String,
    val labelEn: String
) {
    HOURS_1(1, "כל שעה", "Every 1h"),
    HOURS_3(3, "כל 3 שעות", "Every 3h"),
    HOURS_6(6, "כל 6 שעות", "Every 6h"),
    HOURS_12(12, "כל 12 שעות (מומלץ)", "Every 12h (Best)"),
    HOURS_24(24, "פעם ביום (24 שע׳)", "Once a day (24h)"),
    HOURS_72(72, "כל 3 ימים", "Every 3 days"),
    WEEKLY(168, "פעם בשבוע", "Once a week"),
    MANUAL_ONLY(-1, "ידני בלבד", "Manual only");

    val intervalMs: Long
        get() = if (hours <= 0) Long.MAX_VALUE else hours.toLong() * 3_600_000L

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class HomeFeedCachePrefs(
    val cacheEnabled: Boolean = true,
    val refreshInterval: HomeFeedRefreshInterval = HomeFeedRefreshInterval.HOURS_12,
    val saveInfiniteSections: Boolean = true
)

data class HomeFeedCacheUiState(
    val prefs: HomeFeedCachePrefs = HomeFeedCachePrefs(),
    val lastSavedAtMs: Long = 0L,
    val loadedFromCache: Boolean = false,
    val cachedFilesCount: Int = 0,
    val cacheSizeKb: Int = 0
)

data class HomeFeedSnapshot(
    val savedAtMs: Long,
    val filterName: String,
    val languageName: String,
    val showYoutubePlaylistsHome: Boolean,
    val communityTasteTracks: List<Track>,
    val communityTastePlaylists: List<RemotePlaylist>,
    val homeMixPlaylists: List<Playlist>,
    val readyYoutubePlaylists: List<RemotePlaylist>,
    val infiniteSections: List<HomeFeedSection>,
    val daylistPlaylist: Playlist?,
    val trendingSongs: List<Track>,
    val homeInfinitePage: Int
)

object HomeFeedCacheManager {
    private const val PREF_NAME = "sonify_home_cache_prefs_v1"
    private const val CACHE_DIR = "sonify_home_cache"
    private const val MAX_SAVED_INFINITE_SECTIONS = 12

    private val _state = MutableStateFlow(HomeFeedCacheUiState())
    val state: StateFlow<HomeFeedCacheUiState> = _state.asStateFlow()

    @Volatile private var loaded = false

    private fun cacheDir(context: Context): File =
        File(context.applicationContext.filesDir, CACHE_DIR).apply { if (!exists()) mkdirs() }

    private fun snapshotFile(context: Context, filter: HomeFilter, language: AppLanguage): File =
        File(cacheDir(context), "home_${filter.name.lowercase()}_${language.name.lowercase()}.json")

    fun ensureLoaded(context: Context): HomeFeedCachePrefs {
        val appCtx = context.applicationContext
        if (loaded) return _state.value.prefs
        synchronized(this) {
            if (loaded) return _state.value.prefs
            val p = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val interval = runCatching {
                HomeFeedRefreshInterval.valueOf(
                    p.getString("refresh_interval", HomeFeedRefreshInterval.HOURS_12.name)
                        ?: HomeFeedRefreshInterval.HOURS_12.name
                )
            }.getOrDefault(HomeFeedRefreshInterval.HOURS_12)
            val prefs = HomeFeedCachePrefs(
                cacheEnabled = p.getBoolean("cache_enabled", true),
                refreshInterval = interval,
                saveInfiniteSections = p.getBoolean("save_infinite_sections", true)
            )
            val (cnt, kb) = computeDiskStats(appCtx)
            val lastAny = p.getLong("last_saved_any_ms", 0L)
            _state.update {
                it.copy(
                    prefs = prefs,
                    lastSavedAtMs = lastAny,
                    cachedFilesCount = cnt,
                    cacheSizeKb = kb
                )
            }
            loaded = true
            return prefs
        }
    }

    fun updatePrefs(context: Context, transform: (HomeFeedCachePrefs) -> HomeFeedCachePrefs): HomeFeedCachePrefs {
        val appCtx = context.applicationContext
        val next = transform(ensureLoaded(appCtx))
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("cache_enabled", next.cacheEnabled)
            .putString("refresh_interval", next.refreshInterval.name)
            .putBoolean("save_infinite_sections", next.saveInfiniteSections)
            .apply()
        _state.update { it.copy(prefs = next) }
        return next
    }

    fun resetPrefsToDefaults(context: Context) {
        val appCtx = context.applicationContext
        val def = HomeFeedCachePrefs()
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("cache_enabled", def.cacheEnabled)
            .putString("refresh_interval", def.refreshInterval.name)
            .putBoolean("save_infinite_sections", def.saveInfiniteSections)
            .apply()
        loaded = true
        _state.update { it.copy(prefs = def) }
    }

    private fun computeDiskStats(context: Context): Pair<Int, Int> {
        val files = cacheDir(context).listFiles()?.filter { it.isFile && it.name.endsWith(".json") }.orEmpty()
        val totalKb = (files.sumOf { it.length() } / 1024L).toInt()
        return files.size to totalKb
    }

    fun clearAllCachedSnapshots(context: Context) {
        val appCtx = context.applicationContext
        runCatching {
            cacheDir(appCtx).listFiles()?.forEach { runCatching { it.delete() } }
        }
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putLong("last_saved_any_ms", 0L)
            .apply()
        _state.update {
            it.copy(
                lastSavedAtMs = 0L,
                loadedFromCache = false,
                cachedFilesCount = 0,
                cacheSizeKb = 0
            )
        }
    }

    fun isSnapshotFresh(savedAtMs: Long, prefs: HomeFeedCachePrefs, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (savedAtMs <= 0L) return false
        if (prefs.refreshInterval == HomeFeedRefreshInterval.MANUAL_ONLY) return true
        val ageMs = (nowMs - savedAtMs).coerceAtLeast(0L)
        return ageMs < prefs.refreshInterval.intervalMs
    }

    fun isRefreshDueFor(context: Context, filter: HomeFilter, settings: AppSettings): Boolean {
        if (settings.offlineMode) return false
        val prefs = ensureLoaded(context)
        if (!prefs.cacheEnabled) return false
        if (prefs.refreshInterval == HomeFeedRefreshInterval.MANUAL_ONLY) return false
        val file = snapshotFile(context, filter, settings.language)
        if (!file.exists()) return true
        val savedAt = readSavedTimestampOnly(file)
        return !isSnapshotFresh(savedAt, prefs)
    }

    private fun readSavedTimestampOnly(file: File): Long {
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            val m = Regex("\"savedAtMs\"\\s*:\\s*(\\d+)").find(raw)
            m?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        }.getOrDefault(0L)
    }

    fun loadValidSnapshot(
        context: Context,
        filter: HomeFilter,
        settings: AppSettings
    ): HomeFeedSnapshot? {
        val appCtx = context.applicationContext
        val prefs = ensureLoaded(appCtx)
        if (!prefs.cacheEnabled) return null
        val file = snapshotFile(appCtx, filter, settings.language)
        if (!file.exists() || file.length() < 20L) return null

        val snap = runCatching { decodeSnapshot(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        if (snap.showYoutubePlaylistsHome != settings.showYoutubePlaylistsHome) return null
        val hasContent = snap.homeMixPlaylists.isNotEmpty() ||
            snap.trendingSongs.isNotEmpty() ||
            snap.communityTasteTracks.isNotEmpty() ||
            snap.daylistPlaylist != null
        if (!hasContent) return null
        if (!isSnapshotFresh(snap.savedAtMs, prefs)) return null

        val (cnt, kb) = computeDiskStats(appCtx)
        _state.update {
            it.copy(
                lastSavedAtMs = snap.savedAtMs,
                loadedFromCache = true,
                cachedFilesCount = cnt,
                cacheSizeKb = kb
            )
        }
        return snap
    }

    fun saveSnapshot(
        context: Context,
        filter: HomeFilter,
        settings: AppSettings,
        communityTasteTracks: List<Track>,
        communityTastePlaylists: List<RemotePlaylist>,
        homeMixPlaylists: List<Playlist>,
        readyYoutubePlaylists: List<RemotePlaylist>,
        infiniteSections: List<HomeFeedSection>,
        daylistPlaylist: Playlist?,
        trendingSongs: List<Track>,
        homeInfinitePage: Int,
        preserveTimestampMs: Long? = null
    ) {
        val appCtx = context.applicationContext
        val prefs = ensureLoaded(appCtx)
        if (!prefs.cacheEnabled) return
        val hasContent = homeMixPlaylists.isNotEmpty() ||
            trendingSongs.isNotEmpty() ||
            communityTasteTracks.isNotEmpty() ||
            daylistPlaylist != null
        if (!hasContent) return

        val savedAt = preserveTimestampMs?.takeIf { it > 0L } ?: System.currentTimeMillis()
        val sectionsToStore = if (prefs.saveInfiniteSections) {
            infiniteSections.take(MAX_SAVED_INFINITE_SECTIONS)
        } else {
            emptyList()
        }
        val snap = HomeFeedSnapshot(
            savedAtMs = savedAt,
            filterName = filter.name,
            languageName = settings.language.name,
            showYoutubePlaylistsHome = settings.showYoutubePlaylistsHome,
            communityTasteTracks = communityTasteTracks,
            communityTastePlaylists = communityTastePlaylists,
            homeMixPlaylists = homeMixPlaylists,
            readyYoutubePlaylists = readyYoutubePlaylists,
            infiniteSections = sectionsToStore,
            daylistPlaylist = daylistPlaylist,
            trendingSongs = trendingSongs,
            homeInfinitePage = if (prefs.saveInfiniteSections) homeInfinitePage else 0
        )

        runCatching {
            val dst = snapshotFile(appCtx, filter, settings.language)
            val tmp = File(dst.parentFile, "${dst.name}.tmp")
            tmp.writeText(encodeSnapshot(snap), Charsets.UTF_8)
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
            appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
                .putLong("last_saved_any_ms", savedAt)
                .apply()
            val (cnt, kb) = computeDiskStats(appCtx)
            _state.update {
                it.copy(
                    lastSavedAtMs = savedAt,
                    loadedFromCache = false,
                    cachedFilesCount = cnt,
                    cacheSizeKb = kb
                )
            }
        }
    }

    fun formatRelativeLastUpdated(savedAtMs: Long, isEn: Boolean): String {
        if (savedAtMs <= 0L) return if (isEn) "Not cached yet" else "עדיין לא נשמר"
        val elapsedMin = ((System.currentTimeMillis() - savedAtMs).coerceAtLeast(0L) / 60_000L).toInt()
        return when {
            elapsedMin < 1 -> if (isEn) "Just now" else "ממש עכשיו"
            elapsedMin < 60 -> if (isEn) "${elapsedMin}m ago" else "לפני $elapsedMin דק׳"
            elapsedMin < 24 * 60 -> {
                val hrs = elapsedMin / 60
                if (isEn) "${hrs}h ago" else "לפני $hrs שע׳"
            }
            else -> {
                val days = elapsedMin / (24 * 60)
                if (isEn) "${days}d ago" else "לפני $days ימים"
            }
        }
    }

    fun formatNextRefreshRemaining(savedAtMs: Long, prefs: HomeFeedCachePrefs, isEn: Boolean): String {
        if (!prefs.cacheEnabled) return if (isEn) "Every launch (cache off)" else "בכל הפעלה (מטמון כבוי)"
        if (prefs.refreshInterval == HomeFeedRefreshInterval.MANUAL_ONLY) {
            return if (isEn) "Manual only (0 auto AI calls)" else "ידני בלבד (0 קריאות אוטומטיות)"
        }
        if (savedAtMs <= 0L) return if (isEn) "On next Home load" else "בטעינה הבאה"
        val remMs = (savedAtMs + prefs.refreshInterval.intervalMs) - System.currentTimeMillis()
        if (remMs <= 0L) return if (isEn) "Due now" else "מוכן לרענון כעת"
        val remMin = (remMs / 60_000L).toInt().coerceAtLeast(1)
        return when {
            remMin < 60 -> if (isEn) "in ${remMin}m" else "בעוד $remMin דק׳"
            remMin < 24 * 60 -> {
                val hrs = (remMin + 30) / 60
                if (isEn) "in ~${hrs}h" else "בעוד כ-$hrs שע׳"
            }
            else -> {
                val days = (remMin + 720) / (24 * 60)
                if (isEn) "in ~${days}d" else "בעוד כ-$days ימים"
            }
        }
    }

    private fun encodeRemotePlaylists(list: List<RemotePlaylist>): JSONArray {
        val arr = JSONArray()
        list.forEach { rp ->
            arr.put(
                JSONObject().apply {
                    put("id", rp.id)
                    put("title", rp.title)
                    put("subtitle", rp.subtitle)
                    put("artworkUrl", rp.artworkUrl)
                }
            )
        }
        return arr
    }

    private fun decodeRemotePlaylists(arr: JSONArray?): List<RemotePlaylist> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isNotBlank()) {
                    add(
                        RemotePlaylist(
                            id = id,
                            title = o.optString("title"),
                            subtitle = o.optString("subtitle"),
                            artworkUrl = o.optString("artworkUrl")
                        )
                    )
                }
            }
        }
    }

    private fun encodeSections(list: List<HomeFeedSection>): JSONArray {
        val arr = JSONArray()
        list.forEach { sec ->
            arr.put(
                JSONObject().apply {
                    put("id", sec.id)
                    put("title", sec.title)
                    put("subtitle", sec.subtitle)
                    put("playlists", AppStatePersistence.encodePlaylists(sec.playlists))
                    put("tracks", AppStatePersistence.encodeTracks(sec.tracks))
                    put("remotePlaylists", encodeRemotePlaylists(sec.remotePlaylists))
                }
            )
        }
        return arr
    }

    private fun decodeSections(arr: JSONArray?): List<HomeFeedSection> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isNotBlank()) {
                    add(
                        HomeFeedSection(
                            id = id,
                            title = o.optString("title"),
                            subtitle = o.optString("subtitle"),
                            playlists = AppStatePersistence.decodePlaylists(o.optString("playlists", "[]")),
                            tracks = AppStatePersistence.decodeTracks(o.optString("tracks", "[]")),
                            remotePlaylists = decodeRemotePlaylists(o.optJSONArray("remotePlaylists"))
                        )
                    )
                }
            }
        }
    }

    private fun encodeSnapshot(snap: HomeFeedSnapshot): String {
        return JSONObject().apply {
            put("savedAtMs", snap.savedAtMs)
            put("filterName", snap.filterName)
            put("languageName", snap.languageName)
            put("showYoutubePlaylistsHome", snap.showYoutubePlaylistsHome)
            put("communityTasteTracks", AppStatePersistence.encodeTracks(snap.communityTasteTracks))
            put("communityTastePlaylists", encodeRemotePlaylists(snap.communityTastePlaylists))
            put("homeMixPlaylists", AppStatePersistence.encodePlaylists(snap.homeMixPlaylists))
            put("readyYoutubePlaylists", encodeRemotePlaylists(snap.readyYoutubePlaylists))
            put("infiniteSections", encodeSections(snap.infiniteSections))
            put("daylistPlaylist", snap.daylistPlaylist?.let { AppStatePersistence.encodePlaylists(listOf(it)) } ?: "")
            put("trendingSongs", AppStatePersistence.encodeTracks(snap.trendingSongs))
            put("homeInfinitePage", snap.homeInfinitePage)
        }.toString()
    }

    private fun decodeSnapshot(raw: String): HomeFeedSnapshot? {
        val o = JSONObject(raw)
        val savedAt = o.optLong("savedAtMs", 0L)
        if (savedAt <= 0L) return null
        val dayRaw = o.optString("daylistPlaylist", "")
        val dayPl = if (dayRaw.isNotBlank()) AppStatePersistence.decodePlaylists(dayRaw).firstOrNull() else null
        return HomeFeedSnapshot(
            savedAtMs = savedAt,
            filterName = o.optString("filterName"),
            languageName = o.optString("languageName"),
            showYoutubePlaylistsHome = o.optBoolean("showYoutubePlaylistsHome", true),
            communityTasteTracks = AppStatePersistence.decodeTracks(o.optString("communityTasteTracks", "[]")),
            communityTastePlaylists = decodeRemotePlaylists(o.optJSONArray("communityTastePlaylists")),
            homeMixPlaylists = AppStatePersistence.decodePlaylists(o.optString("homeMixPlaylists", "[]")),
            readyYoutubePlaylists = decodeRemotePlaylists(o.optJSONArray("readyYoutubePlaylists")),
            infiniteSections = decodeSections(o.optJSONArray("infiniteSections")),
            daylistPlaylist = dayPl,
            trendingSongs = AppStatePersistence.decodeTracks(o.optString("trendingSongs", "[]")),
            homeInfinitePage = o.optInt("homeInfinitePage", 0).coerceAtLeast(0)
        )
    }
}

fun AppViewModel.checkAutoRefreshHomeIfDue() {
    val st = _uiState.value
    if (st.settings.offlineMode || st.isLoadingHome) return
    val appCtx = getApplication<Application>()
    if (HomeFeedCacheManager.isRefreshDueFor(appCtx, st.homeFilter, st.settings)) {
        refreshHomeContent(forceRefresh = true)
    }
}

fun AppViewModel.refreshHomeContent(forceRefresh: Boolean = false) {
    homeJob?.cancel()
    infiniteHomeJob?.cancel()
    homeInfinitePage = 0
    homeJob = viewModelScope.launch {
        val appCtx = getApplication<Application>()
        val s = _uiState.value.settings
        val isEn = s.language == AppLanguage.ENGLISH
        if (s.offlineMode) {
            buildOfflineBackupAndSpecialMixes()
            return@launch
        }
        val filter = _uiState.value.homeFilter
        val cacheCfg = HomeFeedCacheManager.ensureLoaded(appCtx)

        // Instant 0ms Disk Cache Restore (Zero AI / Network calls until user's configured interval expires!)
        if (!forceRefresh && cacheCfg.cacheEnabled) {
            val cached = withContext(Dispatchers.IO) {
                HomeFeedCacheManager.loadValidSnapshot(appCtx, filter, s)
            }
            if (cached != null) {
                val dynamicLocalIds = setOf("offline_backup", "on_repeat", "repeat_rewind")
                val lockedWeeklyDiscover = if (filter != HomeFilter.PODCASTS && filter != HomeFilter.AUDIOBOOKS) {
                    withContext(Dispatchers.IO) { DiscoverWeeklySchedulerStore.loadValidWeeklyPlaylist(appCtx, isEn) }
                } else null
                val nonLocalMixes = cached.homeMixPlaylists
                    .filterNot { it.id in dynamicLocalIds || (lockedWeeklyDiscover != null && it.id == "home_discover") }
                val refreshedMixes = if (filter != HomeFilter.PODCASTS && filter != HomeFilter.AUDIOBOOKS) {
                    val photoHint1 = nonLocalMixes.firstOrNull { it.artistCoverUrl.isNotBlank() }?.artistCoverUrl.orEmpty()
                    val photoHint2 = nonLocalMixes.getOrNull(1)?.artistCoverUrl.orEmpty().ifBlank { photoHint1 }
                    buildList {
                        buildOfflineBackupPlaylist()?.let { add(it) }
                        buildOnRepeatPlaylist(photoHint1)?.let { add(it) }
                        buildRepeatRewindPlaylist(photoHint2)?.let { add(it) }
                        if (lockedWeeklyDiscover != null) {
                            val filteredWeekly = filterByTaste(lockedWeeklyDiscover.tracks).ifEmpty { lockedWeeklyDiscover.tracks }
                            add(lockedWeeklyDiscover.copy(tracks = filteredWeekly))
                        }
                        addAll(nonLocalMixes)
                    }
                } else {
                    cached.homeMixPlaylists
                }
                val restoredSections = if (cacheCfg.saveInfiniteSections) cached.infiniteSections else emptyList()
                homeInfinitePage = if (cacheCfg.saveInfiniteSections) cached.homeInfinitePage else 0

                _uiState.update { state ->
                    state.copy(
                        isLoadingHome = false,
                        isLoadingMoreHome = false,
                        communityTasteTracks = filterByTaste(cached.communityTasteTracks),
                        communityTastePlaylists = cached.communityTastePlaylists,
                        homeMixPlaylists = refreshedMixes,
                        readyYoutubePlaylists = cached.readyYoutubePlaylists,
                        infiniteSections = restoredSections,
                        daylistPlaylist = cached.daylistPlaylist,
                        trendingSongs = filterByTaste(cached.trendingSongs)
                    )
                }
                return@launch
            }
        }

        _uiState.update { it.copy(isLoadingHome = true, infiniteSections = emptyList(), isLoadingMoreHome = false) }
        val isPod = filter == HomeFilter.PODCASTS
        val isBook = filter == HomeFilter.AUDIOBOOKS
        val stNow = _uiState.value
        val tasteSeeds = PersonalTasteAiEngine.computeRankedTasteArtists(
            context = getApplication(),
            likedTracks = stNow.likedTracks,
            recentTracks = stNow.recentTracks,
            followedArtists = stNow.followedArtists,
            stats = stNow.stats,
            excludedArtists = stNow.excludedArtistsFromTaste
        ).map { it.name }

        val seed1 = tasteSeeds.getOrNull(0)
        val seed2 = tasteSeeds.getOrNull(1)
        val seed3 = tasteSeeds.getOrNull(2)
        val seed4 = tasteSeeds.getOrNull(3)
        val preferHeb = repo.computeUserHebrewRatio(stNow.likedTracks, stNow.recentTracks) >= 0.48f
        val (dayTitle, dayQuery) = computeDaylistMeta(isEn, filter, topArtistHint = seed1, preferHebrew = preferHeb)

        val (q1, q2, q3, q4, q5) = when (filter) {
            HomeFilter.AUDIOBOOKS -> if (isEn) {
                Quint("best self help audiobook", "sci fi fantasy audiobook", "history biography audiobook", "mystery thriller audiobook", "philosophy audiobook")
            } else {
                Quint("ספר שמע מלא בעברית התפתחות אישית", "ספר שמע מלא בעברית פנטזיה מדע בדיוני", "ספר שמע מלא בעברית היסטוריה ביוגרפיה", "ספר שמע מלא בעברית מתח סיפורת", "ספר מוקלט מלא בעברית פילוסופיה קלאסיקה")
            }
            HomeFilter.PODCASTS -> if (isEn) {
                Quint("top trending podcast", "science technology podcast", "history stories podcast", "tech business podcast", "comedy talk podcast")
            } else {
                Quint("פודקאסט ישראלי מומלץ", "פודקאסט ישראלי מדע וטכנולוגיה", "פודקאסט ישראלי עושים היסטוריה", "פודקאסט ישראלי עסקים יזמות כלכלה", "פודקאסט ישראלי קומדיה סטנדאפ שיחות")
            }
            else -> Quint(
                seed1?.let { "$it mix" } ?: "להיטים ישראליים",
                seed2?.let { "$it mix" } ?: "The Weeknd Dua Lipa pop",
                seed3?.let { "$it mix" } ?: "hip hop rap hits",
                seed4?.let { "$it similar songs" } ?: seed1?.let { "$it $seed2" } ?: if (preferHeb) "להיטים ישראליים חדשים" else "new discovery hits",
                when {
                    seed1 != null && preferHeb -> "$seed1 חדש 2025 2026"
                    seed1 != null -> "$seed1 new release 2025 2026"
                    preferHeb -> "להיטים ישראליים חדשים 2026"
                    else -> "new music releases 2026"
                }
            )
        }

        val hiddenAll = stNow.hiddenTrackIds + stNow.snoozedTracks.keys
        val d1 = async {
            if (!isPod && !isBook && seed1 != null) {
                val sId = stNow.likedTracks.firstOrNull { it.artist.contains(seed1, true) && it.id.length == 11 }?.id
                runCatching { repo.fetchArtistRadioMixTracks(seed1, sId, s, stNow.excludedArtistsFromTaste, hiddenAll, maxResults = 24) }.getOrDefault(emptyList())
            } else runCatching { repo.searchTracks(q1, s, isPod, isBook, maxResults = 25) }.getOrDefault(emptyList())
        }
        val d2 = async {
            if (!isPod && !isBook && seed2 != null) {
                val sId = stNow.likedTracks.firstOrNull { it.artist.contains(seed2, true) && it.id.length == 11 }?.id
                runCatching { repo.fetchArtistRadioMixTracks(seed2, sId, s, stNow.excludedArtistsFromTaste, hiddenAll, maxResults = 24) }.getOrDefault(emptyList())
            } else runCatching { repo.searchTracks(q2, s, isPod, isBook, maxResults = 25) }.getOrDefault(emptyList())
        }
        val d3 = async {
            if (!isPod && !isBook && seed3 != null) {
                val sId = stNow.likedTracks.firstOrNull { it.artist.contains(seed3, true) && it.id.length == 11 }?.id
                runCatching { repo.fetchArtistRadioMixTracks(seed3, sId, s, stNow.excludedArtistsFromTaste, hiddenAll, maxResults = 24) }.getOrDefault(emptyList())
            } else runCatching { repo.searchTracks(q3, s, isPod, isBook, maxResults = 25) }.getOrDefault(emptyList())
        }
        val d4 = async { runCatching { repo.searchTracks(q4, s, isPod, isBook, maxResults = 25) }.getOrDefault(emptyList()) }
        val d5 = async { runCatching { repo.searchTracks(q5, s, isPod, isBook, maxResults = 25) }.getOrDefault(emptyList()) }
        val dDay = async { runCatching { repo.searchTracks(dayQuery, s, isPod, isBook, maxResults = 25) }.getOrDefault(emptyList()) }

        val dCommunity = async {
            if (!isPod && !isBook) {
                runCatching {
                    repo.fetchCommunityTasteRecommendations(
                        likedTracks = stNow.likedTracks,
                        recentTracks = stNow.recentTracks,
                        followedArtists = stNow.followedArtists,
                        stats = stNow.stats,
                        excludedArtists = stNow.excludedArtistsFromTaste,
                        hiddenTrackIds = stNow.hiddenTrackIds + stNow.snoozedTracks.keys,
                        settings = s,
                        maxResults = 24
                    )
                }.getOrDefault(emptyList())
            } else emptyList()
        }

        val dCommunityPlaylists = async {
            if (!isPod && !isBook) {
                runCatching {
                    repo.fetchCommunityTastePlaylists(
                        likedTracks = stNow.likedTracks,
                        recentTracks = stNow.recentTracks,
                        followedArtists = stNow.followedArtists,
                        stats = stNow.stats,
                        excludedArtists = stNow.excludedArtistsFromTaste,
                        settings = s,
                        maxResults = 14
                    )
                }.getOrDefault(emptyList())
            } else emptyList()
        }

        val p1Job = async { if (!isPod && !isBook && seed1 != null) runCatching { repo.fetchArtistPhotoUrl(seed1) }.getOrDefault("") else "" }
        val p2Job = async { if (!isPod && !isBook && seed2 != null) runCatching { repo.fetchArtistPhotoUrl(seed2) }.getOrDefault("") else "" }
        val p3Job = async { if (!isPod && !isBook && seed3 != null) runCatching { repo.fetchArtistPhotoUrl(seed3) }.getOrDefault("") else "" }

        val dYtPls = async {
            if (!isPod && !isBook && s.showYoutubePlaylistsHome) {
                val ytQs = buildList {
                    if (seed1 != null) add("$seed1 mix playlist")
                    if (seed2 != null) add("$seed2 similar playlist")
                    if (seed1 != null && seed2 != null) add("$seed1 $seed2 playlist")
                    add("top hits 2026 playlist")
                }
                runCatching { repo.fetchReadyYoutubePlaylists(ytQs, maxTotal = 12) }.getOrDefault(emptyList())
            } else emptyList()
        }

        fun enforcePodLang(raw: List<Track>): List<Track> {
            val base = filterByTaste(raw)
            if ((!isPod && !isBook) || isEn) return base
            val heOnly = base.filter { t -> t.title.any { it in '\u0590'..'\u05FF' } || t.artist.any { it in '\u0590'..'\u05FF' } }
            return if (heOnly.isNotEmpty()) heOnly else base
        }

        val list1 = enforcePodLang(d1.await())
        val list2 = enforcePodLang(d2.await())
        val list3 = enforcePodLang(d3.await())
        val list4 = enforcePodLang(d4.await())
        val list5 = enforcePodLang(d5.await())
        val dayT = enforcePodLang(dDay.await())
        val communityTaste = filterByTaste(dCommunity.await())
        val communityPlaylists = dCommunityPlaylists.await()
        val ytPls = dYtPls.await()

        val photo1 = p1Job.await()
        val photo2 = p2Job.await()
        val photo3 = p3Job.await()

        // True 7-Day Discover Weekly Lock: only regenerates once every 7 full days!
        val existingLockedWeekly = if (!isPod && !isBook) {
            withContext(Dispatchers.IO) { DiscoverWeeklySchedulerStore.loadValidWeeklyPlaylist(appCtx, isEn) }
        } else null

        val weeklyDiscoverPlaylist: Playlist? = if (!isPod && !isBook) {
            if (existingLockedWeekly != null) {
                val filteredWeekly = filterByTaste(existingLockedWeekly.tracks).ifEmpty { existingLockedWeekly.tracks }
                existingLockedWeekly.copy(tracks = filteredWeekly)
            } else {
                val freshDiscoverTracks = repo.interleaveTracksByArtist(
                    (communityTaste + list4).distinctBy { it.id },
                    maxPerArtist = 2,
                    topWindowSinglePerArtist = 8
                ).take(25)
                if (freshDiscoverTracks.isNotEmpty()) {
                    val nowMs = System.currentTimeMillis()
                    val countdown = DiscoverWeeklySchedulerStore.formatNextWeeklyRefresh(nowMs, isEn, nowMs)
                    val newlyBuilt = Playlist(
                        id = "home_discover",
                        name = "Discover Weekly",
                        creator = if (communityTaste.isNotEmpty()) "OmniBeat Community AI" else "OmniBeat",
                        description = if (isEn) "Your weekly mix • $countdown" else "המיקס השבועי שלך • $countdown",
                        coverUrl = freshDiscoverTracks.first().artworkUrl,
                        artistCoverUrl = photo1,
                        tracks = freshDiscoverTracks,
                        isRemote = true,
                        aiSeedPrompt = q4,
                        aiStyleTag = "DISCOVER"
                    )
                    withContext(Dispatchers.IO) {
                        DiscoverWeeklySchedulerStore.saveWeeklyPlaylist(appCtx, newlyBuilt, generatedAtMs = nowMs)
                    }
                    newlyBuilt
                } else null
            }
        } else null

        val mixes = when (filter) {
            HomeFilter.AUDIOBOOKS -> buildList {
                if (list1.isNotEmpty()) add(Playlist("book_1", if (isEn) "Self-Improvement Audiobooks" else "התפתחות אישית ומיינדסט", "Audiobooks", "", list1.first().artworkUrl, tracks = list1, isRemote = true, aiStyleTag = "AUDIOBOOK"))
                if (list2.isNotEmpty()) add(Playlist("book_2", if (isEn) "Sci-Fi & Fantasy" else "מדע בדיוני ופנטזיה", "Audiobooks", "", list2.first().artworkUrl, tracks = list2, isRemote = true, aiStyleTag = "AUDIOBOOK"))
                if (list3.isNotEmpty()) add(Playlist("book_3", if (isEn) "History & Biographies" else "היסטוריה וביוגרפיות", "Audiobooks", "", list3.first().artworkUrl, tracks = list3, isRemote = true, aiStyleTag = "AUDIOBOOK"))
                if (list4.isNotEmpty()) add(Playlist("book_4", if (isEn) "Mystery & Thriller" else "מתח ומסתורין", "Audiobooks", "", list4.first().artworkUrl, tracks = list4, isRemote = true, aiStyleTag = "AUDIOBOOK"))
                if (list5.isNotEmpty()) add(Playlist("book_5", if (isEn) "Philosophy & Classics" else "פילוסופיה וקלאסיקות", "Audiobooks", "", list5.first().artworkUrl, tracks = list5, isRemote = true, aiStyleTag = "AUDIOBOOK"))
            }
            HomeFilter.PODCASTS -> buildList {
                if (list1.isNotEmpty()) add(Playlist("pod_1", if (isEn) "Top Podcasts" else "פודקאסטים מובילים בישראל", "Podcasts", "", list1.first().artworkUrl, tracks = list1, isRemote = true, aiStyleTag = "PODCAST"))
                if (list2.isNotEmpty()) add(Playlist("pod_2", if (isEn) "Science & Tech" else "מדע, הייטק וטכנולוגיה", "Podcasts", "", list2.first().artworkUrl, tracks = list2, isRemote = true, aiStyleTag = "PODCAST"))
                if (list3.isNotEmpty()) add(Playlist("pod_3", if (isEn) "History & Stories" else "היסטוריה וסיפורים", "Podcasts", "", list3.first().artworkUrl, tracks = list3, isRemote = true, aiStyleTag = "PODCAST"))
                if (list4.isNotEmpty()) add(Playlist("pod_4", if (isEn) "Business & Ideas" else "עסקים ויזמות", "Podcasts", "", list4.first().artworkUrl, tracks = list4, isRemote = true, aiStyleTag = "PODCAST"))
                if (list5.isNotEmpty()) add(Playlist("pod_5", if (isEn) "Comedy & Talks" else "קומדיה ושיחות", "Podcasts", "", list5.first().artworkUrl, tracks = list5, isRemote = true, aiStyleTag = "PODCAST"))
            }
            else -> buildList {
                buildOfflineBackupPlaylist()?.let { add(it) }
                buildOnRepeatPlaylist(photo1)?.let { add(it) }
                buildRepeatRewindPlaylist(photo2)?.let { add(it) }
                weeklyDiscoverPlaylist?.let { add(it) }
                val mix1Title = seed1?.let { "Daily Mix 1 • $it" } ?: if (isEn) "Daily Mix 1 • Israeli" else "Daily Mix 1 • ישראלי"
                val mix2Title = seed2?.let { "Daily Mix 2 • $it" } ?: if (isEn) "Daily Mix 2 • Global Pop" else "Daily Mix 2 • פופ עולמי"
                val mix3Title = seed3?.let { "Daily Mix 3 • $it" } ?: if (isEn) "Daily Mix 3 • Hip-Hop" else "Daily Mix 3 • היפ-הופ"
                if (list1.isNotEmpty()) add(Playlist("home_daily_1", mix1Title, "OmniBeat", "", list1.first().artworkUrl, artistCoverUrl = photo1, tracks = list1, isRemote = true, aiSeedPrompt = q1, aiStyleTag = "DAILY 1"))
                if (list2.isNotEmpty()) add(Playlist("home_daily_2", mix2Title, "OmniBeat", "", list2.first().artworkUrl, artistCoverUrl = photo2, tracks = list2, isRemote = true, aiSeedPrompt = q2, aiStyleTag = "DAILY 2"))
                if (list3.isNotEmpty()) add(Playlist("home_daily_3", mix3Title, "OmniBeat", "", list3.first().artworkUrl, artistCoverUrl = photo3, tracks = list3, isRemote = true, aiSeedPrompt = q3, aiStyleTag = "DAILY 3"))
                if (list5.isNotEmpty()) add(Playlist("home_radar", "Release Radar", "OmniBeat", "", list5.first().artworkUrl, artistCoverUrl = photo2, tracks = list5, isRemote = true, aiSeedPrompt = q5, aiStyleTag = "NEW"))
            }
        }

        val dayTag = when (filter) {
            HomeFilter.AUDIOBOOKS -> "AUDIOBOOK"
            HomeFilter.PODCASTS -> "PODCAST"
            else -> "DAYLIST"
        }
        val dayPlaylist = if (dayT.isNotEmpty()) Playlist("home_daylist_${filter.name}", dayTitle, "OmniBeat", "", dayT.first().artworkUrl, artistCoverUrl = photo1, tracks = dayT, isRemote = true, aiSeedPrompt = dayQuery, aiStyleTag = dayTag) else null

        val finalTrending = repo.interleaveTracksByArtist((communityTaste.take(10) + list1.take(8) + list2.take(8)).distinctBy { it.id }, maxPerArtist = 2, topWindowSinglePerArtist = 8).take(20)
        _uiState.update { state ->
            state.copy(
                isLoadingHome = false,
                communityTasteTracks = communityTaste,
                communityTastePlaylists = communityPlaylists,
                homeMixPlaylists = mixes,
                readyYoutubePlaylists = ytPls,
                daylistPlaylist = dayPlaylist,
                trendingSongs = finalTrending
            )
        }

        if (cacheCfg.cacheEnabled) {
            viewModelScope.launch(Dispatchers.IO) {
                HomeFeedCacheManager.saveSnapshot(
                    context = appCtx,
                    filter = filter,
                    settings = s,
                    communityTasteTracks = communityTaste,
                    communityTastePlaylists = communityPlaylists,
                    homeMixPlaylists = mixes,
                    readyYoutubePlaylists = ytPls,
                    infiniteSections = emptyList(),
                    daylistPlaylist = dayPlaylist,
                    trendingSongs = finalTrending,
                    homeInfinitePage = 0
                )
            }
        }

        // Note: Real new-release notifications for followed artists are handled exclusively by
        // SonifyNotificationsEngine & NewReleasesAutoChecker (no duplicate/fake YouTube search alerts here).
        if (isPod && s.notifyPodcasts && list1.isNotEmpty()) {
            val nowMs = System.currentTimeMillis()
            val lastPodNotifMs = prefs.getLong("last_podcast_rec_notif_ms", 0L)
            if ((nowMs - lastPodNotifMs) >= 6L * 3_600_000L) {
                val notifiedEpIds = (prefs.getStringSet("notified_podcast_ep_ids", emptySet()) ?: emptySet()).toSet()
                val playedEpIds = PlayedEpisodesStore.playedIds.value
                val ep = list1.firstOrNull { cand ->
                    cand.id !in notifiedEpIds &&
                        cand.id !in playedEpIds &&
                        cand.id !in stNow.hiddenTrackIds &&
                        cand.id !in stNow.snoozedTracks
                }
                if (ep != null) {
                    val nextNotified = HashSet((notifiedEpIds + ep.id).toList().takeLast(60))
                    prefs.edit()
                        .putLong("last_podcast_rec_notif_ms", nowMs)
                        .putStringSet("notified_podcast_ep_ids", nextNotified)
                        .apply()
                    SonifyNotificationHelper.postUpdateIfAllowed(
                        context = getApplication(),
                        title = if (isEn) "New Podcast Episode" else "פרק פודקאסט מומלץ",
                        body = "${ep.title} • ${ep.artist}",
                        deepLinkUri = SonifyShareLinks.trackUrl(ep),
                        notificationId = 22002
                    )
                }
            }
        }
    }
}

fun AppViewModel.loadMoreHomeContent() {
    val st = _uiState.value
    if (!st.settings.infiniteAiHome || st.settings.offlineMode || st.isLoadingHome || st.isLoadingMoreHome) return
    if (st.infiniteSections.size >= 40) return

    infiniteHomeJob = viewModelScope.launch {
        _uiState.update { it.copy(isLoadingMoreHome = true) }
        val page = homeInfinitePage++
        val existingTitles = (st.homeMixPlaylists.map { it.name } + st.infiniteSections.flatMap { sec -> sec.playlists.map { it.name } + sec.title }).toSet()
        val newSection = repo.buildSmartAiHomeBatch(
            pageIndex = page,
            likedTracks = st.likedTracks,
            recentTracks = st.recentTracks,
            followedArtists = st.followedArtists,
            stats = st.stats,
            excludedArtists = st.excludedArtistsFromTaste,
            homeFilter = st.homeFilter,
            existingTitles = existingTitles,
            settings = st.settings
        )
        val validSection = newSection?.takeIf {
            it.playlists.isNotEmpty() || it.remotePlaylists.isNotEmpty() || it.tracks.isNotEmpty()
        }
        _uiState.update { cur ->
            cur.copy(
                isLoadingMoreHome = false,
                infiniteSections = if (validSection != null) cur.infiniteSections + validSection else cur.infiniteSections
            )
        }
        if (validSection != null) {
            val appCtx = getApplication<Application>()
            val cfg = HomeFeedCacheManager.ensureLoaded(appCtx)
            if (cfg.cacheEnabled && cfg.saveInfiniteSections) {
                val snapState = _uiState.value
                val savedTs = HomeFeedCacheManager.state.value.lastSavedAtMs.takeIf { it > 0L }
                val pageSnap = homeInfinitePage
                viewModelScope.launch(Dispatchers.IO) {
                    HomeFeedCacheManager.saveSnapshot(
                        context = appCtx,
                        filter = snapState.homeFilter,
                        settings = snapState.settings,
                        communityTasteTracks = snapState.communityTasteTracks,
                        communityTastePlaylists = snapState.communityTastePlaylists,
                        homeMixPlaylists = snapState.homeMixPlaylists,
                        readyYoutubePlaylists = snapState.readyYoutubePlaylists,
                        infiniteSections = snapState.infiniteSections,
                        daylistPlaylist = snapState.daylistPlaylist,
                        trendingSongs = snapState.trendingSongs,
                        homeInfinitePage = pageSnap,
                        preserveTimestampMs = savedTs
                    )
                }
            }
        }
    }
}

// ---------- Spotify-Grade Full Artist Page & Album Opener ----------
fun AppViewModel.openArtistPage(artistName: String, artworkUrl: String = "", browseId: String = "") {
    val cleanName = artistName.trim()
    if (cleanName.isBlank() || cleanName.contains("unknown", true) || cleanName == "אמן לא ידוע" || cleanName == "אמן") return
    _uiState.update {
        it.copy(
            showNowPlaying = false,
            openedPlaylist = null,
            openedCategoryHub = null,
            openedLiveEvent = null,
            openedArtist = ArtistPageState(cleanName, artworkUrl, emptyList(), isLoading = true),
            openedArtistProfile = null
        )
    }
    viewModelScope.launch {
        val profile = repo.fetchFullArtistProfile(cleanName, _uiState.value.settings, browseId)
        val resolvedAvatar = profile.avatarUrl.ifBlank { profile.bannerUrl }
        _uiState.update { st ->
            val cur = st.openedArtist ?: return@update st
            val updatedPhotos = if (resolvedAvatar.isNotBlank()) {
                val k1 = repo.normalizeArtistPhotoKey(cleanName)
                val k2 = repo.normalizeArtistPhotoKey(profile.artistName)
                st.artistPhotoUrls + mapOf(k1 to resolvedAvatar, k2 to resolvedAvatar, cleanName.lowercase() to resolvedAvatar)
            } else st.artistPhotoUrls
            st.copy(
                openedArtist = cur.copy(
                    artistName = profile.artistName,
                    artworkUrl = profile.bannerUrl.ifBlank { cur.artworkUrl },
                    tracks = profile.topTracks,
                    isLoading = false
                ),
                openedArtistProfile = profile,
                artistPhotoUrls = updatedPhotos
            )
        }
    }
}

fun AppViewModel.openArtistRelease(release: ArtistRelease, artistName: String) {
    _uiState.update {
        it.copy(
            isLoadingPlaylist = true,
            openedArtist = null,
            openedArtistProfile = null,
            openedCategoryHub = null,
            openedLiveEvent = null,
            openedPlaylist = Playlist(
                id = release.id,
                name = release.title,
                creator = artistName,
                description = release.subtitle,
                coverUrl = release.artworkUrl,
                isRemote = true
            )
        )
    }
    viewModelScope.launch {
        var tracks = repo.fetchPlaylistTracks(
            playlistId = release.id,
            maxTracks = 60,
            fallbackCoverUrl = release.artworkUrl,
            fallbackArtist = artistName
        )
        if (tracks.isEmpty() && !_uiState.value.settings.offlineMode) {
            tracks = repo.fetchAlbumTracksByTitleAndArtist(
                albumTitle = release.title,
                artistName = artistName,
                settings = _uiState.value.settings,
                fallbackCoverUrl = release.artworkUrl
            )
        }
        _uiState.update { state ->
            val cur = state.openedPlaylist
            if (cur != null && cur.id == release.id) state.copy(isLoadingPlaylist = false, openedPlaylist = cur.copy(tracks = tracks))
            else state.copy(isLoadingPlaylist = false)
        }
    }
}

fun AppViewModel.openWhatsNewAlbum(item: WhatsNewItem, autoPlayFirst: Boolean = false) {
    val albumPlId = "MPRE_wn_${item.id}"
    val placeholder = Playlist(
        id = albumPlId,
        name = item.title,
        creator = item.artist,
        description = listOf(item.genreHint, item.releaseDateIso, item.sourceLabel).filter { it.isNotBlank() }.joinToString(" • "),
        coverUrl = item.artworkUrl,
        isRemote = true,
        aiStyleTag = "ALBUM"
    )
    _uiState.update {
        it.copy(
            isLoadingPlaylist = true,
            openedArtist = null,
            openedArtistProfile = null,
            openedCategoryHub = null,
            openedLiveEvent = null,
            openedPlaylist = placeholder
        )
    }
    viewModelScope.launch {
        var tracks = runCatching {
            WhatsNewMultiSourceFetcher.fetchFullAlbumTracks(item, repo, _uiState.value.settings)
        }.getOrDefault(emptyList())
        if (tracks.isEmpty() && !_uiState.value.settings.offlineMode) {
            tracks = repo.fetchAlbumTracksByTitleAndArtist(
                albumTitle = item.title,
                artistName = item.artist,
                settings = _uiState.value.settings,
                fallbackCoverUrl = item.artworkUrl
            )
        }
        var loadedPlaylist: Playlist? = null
        _uiState.update { state ->
            val cur = state.openedPlaylist
            if (cur != null && cur.id == albumPlId) {
                val resolvedCover = cur.coverUrl.ifBlank { tracks.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl.orEmpty() }
                val updated = cur.copy(coverUrl = resolvedCover, tracks = tracks)
                loadedPlaylist = updated
                state.copy(isLoadingPlaylist = false, openedPlaylist = updated)
            } else {
                state.copy(isLoadingPlaylist = false)
            }
        }
        if (autoPlayFirst && tracks.isNotEmpty()) {
            playTrack(tracks.first(), tracks, sourcePlaylist = loadedPlaylist ?: placeholder.copy(tracks = tracks))
        }
    }
}

fun AppViewModel.toggleFollowArtist(artistName: String) {
    val cleanName = artistName.trim()
    if (cleanName.isBlank() || cleanName.contains("unknown", true) || cleanName == "אמן לא ידוע") return
    val cur = _uiState.value.followedArtists
    val existingMatch = cur.firstOrNull { it.equals(cleanName, ignoreCase = true) }
    val isNowFollowing = existingMatch == null
    val updated = if (existingMatch != null) {
        cur.filterNot { it.equals(cleanName, ignoreCase = true) }.toSet()
    } else {
        cur + cleanName
    }
    prefs.edit().putStringSet("followed_artists", HashSet(updated)).apply()
    val s = _uiState.value.strings
    _uiState.update {
        it.copy(
            followedArtists = updated,
            statusMessage = if (isNowFollowing) s.t("עוקב אחרי $cleanName", "Following $cleanName")
            else s.t("הפסקת לעקוב אחרי $cleanName", "Unfollowed $cleanName")
        )
    }
    if (isNowFollowing) {
        triggerNewReleasesCheckIfEligible(forceNow = false)
    }
}

// ---------- Search (Includes Artists + Offline Local Search) ----------
fun AppViewModel.onSearchQueryChange(query: String) {
    _uiState.update { it.copy(searchQuery = query, hasSearched = false) }
}

fun AppViewModel.removeSearchHistoryItem(q: String) {
    val updated = _uiState.value.searchHistory.filterNot { it == q }
    prefs.edit().putString("search_history", AppStatePersistence.encodeStringList(updated)).apply()
    _uiState.update { it.copy(searchHistory = updated) }
}

// Clears all recent search history entries
fun AppViewModel.clearSearchHistory() {
    prefs.edit().putString("search_history", "[]").apply()
    _uiState.update {
        it.copy(
            searchHistory = emptyList(),
            statusMessage = it.strings.t("היסטוריית החיפוש נוקתה", "Search history cleared")
        )
    }
}

fun AppViewModel.performSearch(query: String = _uiState.value.searchQuery, modeOverride: SearchMode? = null) {
    val clean = query.trim()
    if (clean.isBlank()) return
    val activeMode = modeOverride ?: _uiState.value.searchMode
    val updatedHist = (listOf(clean) + _uiState.value.searchHistory.filterNot { it.equals(clean, true) }).take(10)
    prefs.edit().putString("search_history", AppStatePersistence.encodeStringList(updatedHist)).apply()
    _uiState.update { it.copy(searchQuery = clean, searchMode = activeMode, searchHistory = updatedHist, isSearching = true, hasSearched = true) }

    searchJob?.cancel()
    searchJob = viewModelScope.launch {
        val st = _uiState.value
        if (st.settings.offlineMode) {
            val allPlayable = (collectAllOfflineTracks(st) + st.localAudioTracks).distinctBy { it.id }
            val smart = OfflineSmartSearchEngine.searchOfflineTracksSmart(
                query = clean,
                tracks = allPlayable,
                isEn = st.strings.isEn
            )
            val offlinePool = smart.results
            val artists = offlinePool.map { it.artist }.distinct().take(6).map { a ->
                SearchArtistResult(a, "", offlinePool.firstOrNull { it.artist == a }?.artworkUrl ?: "", st.strings.t("אופליין", "Offline"))
            }
            _uiState.update { it.copy(searchResults = offlinePool, searchArtists = artists, searchPlaylists = emptyList(), isSearching = false) }
            return@launch
        }

        when (activeMode) {
            SearchMode.PLAYLISTS -> {
                val pls = repo.searchPlaylists(clean)
                _uiState.update { it.copy(searchPlaylists = pls, searchArtists = emptyList(), isSearching = false) }
            }
            SearchMode.PODCASTS -> {
                val res = repo.searchTracks(clean, st.settings, podcastsOnly = true)
                _uiState.update { it.copy(searchResults = res, searchArtists = emptyList(), isSearching = false) }
            }
            SearchMode.AUDIOBOOKS -> {
                val res = repo.searchTracks(clean, st.settings, audiobooksOnly = true)
                _uiState.update { it.copy(searchResults = res, searchArtists = emptyList(), isSearching = false) }
            }
            SearchMode.SONGS -> {
                val (songs, artists, pls) = coroutineScope {
                    val sJob = async { repo.searchTracks(clean, st.settings) }
                    val aJob = async { runCatching { repo.searchArtists(clean, maxResults = 6) }.getOrDefault(emptyList()) }
                    val pJob = async { runCatching { repo.searchPlaylists(clean).take(8) }.getOrDefault(emptyList()) }
                    Triple(sJob.await(), aJob.await(), pJob.await())
                }
                _uiState.update { it.copy(searchResults = songs, searchArtists = artists, searchPlaylists = pls, isSearching = false) }
            }
        }
    }
}

// ---------- Vertical Song Samples Feed (Verified Video Clips + Clean Full-Screen WebView Fallback) ----------
internal fun computeSampleHookStartMs(track: Track): Long {
    SongPeakMomentEngine.getCachedPeak(track.id)?.let { return it.startMs }
    return SongPeakMomentEngine.computeSmartChorusFallback(track).startMs
}

private fun AppViewModel.shouldUseSampleVideoNow(settings: AppSettings): Boolean {
    val mode = SampleSpeedStore.ensureLoaded(getApplication())
    return mode == SampleLoadMode.FAST_AUDIO_AND_WIFI_VIDEO &&
        !settings.dataSaver &&
        !settings.offlineMode &&
        repo.isOnWifi() &&
        !repo.isWeakNetwork()
}

private fun AppViewModel.prefetchSampleStreams(tracks: List<Track>, startIndex: Int) {
    val st = _uiState.value
    if (st.settings.offlineMode || tracks.isEmpty()) return

    // Always pre-warm fast lightweight audio streams + artwork for the next 3 samples immediately!
    val curIdx = (startIndex - 1).coerceAtLeast(0)
    SampleSpeedBoostEngine.prewarmUpcomingSamples(
        context = getApplication(),
        tracks = tracks,
        currentIndex = curIdx,
        repo = repo,
        audioEngine = audioEngine,
        existingCache = resolvedStreamCache
    )

    // Only pre-resolve video clips in background if user explicitly enabled Wi-Fi Video mode on Wi-Fi
    val wantVideo = shouldUseSampleVideoNow(st.settings)
    if (!wantVideo) return

    val targets = tracks.drop(startIndex.coerceAtLeast(0)).take(2)
    if (targets.isEmpty()) return

    samplePrefetchJob?.cancel()
    samplePrefetchJob = viewModelScope.launch(Dispatchers.IO) {
        coroutineScope {
            targets.map { cand ->
                async {
                    if (cand.source != StreamSource.YOUTUBE) return@async
                    val cachedVid = resolvedVideoCache[cand.id]
                        ?.takeIf { (System.currentTimeMillis() - it.second) < 25L * 60_000L && it.first.hasVideoClip }
                        ?.first
                    if (cachedVid != null) return@async
                    // Skip slow multi-API video lookup during prewarm; resolve directly on the track ID for speed
                    val fastVid = runCatching { repo.resolveFastSampleVideoStreams(cand.id) }.getOrNull()
                    if (fastVid != null && fastVid.hasVideoClip) {
                        resolvedVideoCache[cand.id] = fastVid to System.currentTimeMillis()
                    }
                }
            }.awaitAll()
        }
    }
}

private fun AppViewModel.startSamplePlaybackWatchdog(track: Track, hookStartMs: Long) {
    sampleWatchdogJob?.cancel()
    sampleWatchdogJob = viewModelScope.launch {
        var stalledChecks = 0
        delay(1_800L)
        while (isActive) {
            val st = _uiState.value
            if (st.samplesFeed == null || st.currentTrack?.id != track.id) break
            if (sampleUserPaused) {
                stalledChecks = 0
                delay(900L)
                continue
            }
            if (st.isResolvingStream || st.isPlayerBuffering) {
                delay(800L)
                continue
            }
            val actuallyPlaying = audioEngine.isCurrentlyPlaying()
            if (!actuallyPlaying) {
                stalledChecks++
                if (stalledChecks == 1) {
                    audioEngine.setPlaying(true)
                    _uiState.update { it.copy(isPlaying = true) }
                } else if (stalledChecks >= 2) {
                    stalledChecks = 0
                    val dur = st.durationMs.coerceAtLeast(track.durationMs)
                    val safePos = if (dur > 25_000L && hookStartMs < dur - 15_000L) hookStartMs else 0L
                    if (!st.isUsingWebEngine && track.source == StreamSource.YOUTUBE && !st.settings.offlineMode) {
                        val useVideo = shouldUseSampleVideoNow(st.settings)
                        val vidId = track.id
                        activateWebFallback(
                            track = track,
                            startAtMs = safePos,
                            autoPlay = true,
                            videoIdOverride = vidId,
                            forSampleVideo = useVideo
                        )
                    } else {
                        audioEngine.seekTo(safePos)
                        audioEngine.setPlaying(true)
                        _uiState.update { it.copy(isPlaying = true) }
                    }
                }
            } else {
                stalledChecks = 0
            }
            delay(1_200L)
        }
    }
}


// =====================================================================
// SPOTIFY-STYLE 2D SAMPLES CAROUSEL (Horizontal Styles x Vertical Tracks)
// + Clickable Hashtag Style Resolver + Thin-Result Auto-Enrichment
// =====================================================================
data class SampleStyleChannel(
    val id: String,
    val tagLabel: String,
    val subtitle: String,
    val query: String,
    val fallbackQuery: String = "",
    val accentHex: Long = 0xFF1F3B33L,
    val tracks: List<Track> = emptyList(),
    val isLoading: Boolean = false,
    val lastTrackIndex: Int = 0
)

data class SampleStylesCarouselState(
    val channels: List<SampleStyleChannel> = emptyList(),
    val activeChannelIndex: Int = 0,
    val sessionId: Long = 0L
)

object SampleStylesCarouselManager {
    private val _state = MutableStateFlow(SampleStylesCarouselState())
    val state: StateFlow<SampleStylesCarouselState> = _state.asStateFlow()

    private val sessionSeq = java.util.concurrent.atomic.AtomicLong(0L)

    fun startSession(channels: List<SampleStyleChannel>, activeIndex: Int) {
        if (channels.isEmpty()) return
        val safeIdx = activeIndex.coerceIn(0, channels.lastIndex)
        _state.value = SampleStylesCarouselState(
            channels = channels,
            activeChannelIndex = safeIdx,
            sessionId = sessionSeq.incrementAndGet()
        )
    }

    fun setActiveIndex(index: Int) {
        _state.update { cur ->
            if (cur.channels.isEmpty()) cur
            else cur.copy(activeChannelIndex = index.coerceIn(0, cur.channels.lastIndex))
        }
    }

    fun saveChannelTrackIndex(channelId: String, trackIndex: Int) {
        _state.update { cur ->
            val idx = cur.channels.indexOfFirst { it.id == channelId }
            if (idx < 0) return@update cur
            val ch = cur.channels[idx]
            val safeIdx = trackIndex.coerceAtLeast(0)
            if (ch.lastTrackIndex == safeIdx) return@update cur
            val updated = cur.channels.toMutableList()
            updated[idx] = ch.copy(lastTrackIndex = safeIdx)
            cur.copy(channels = updated)
        }
    }

    fun updateChannelTracks(channelId: String, tracks: List<Track>, isLoading: Boolean) {
        _state.update { cur ->
            val idx = cur.channels.indexOfFirst { it.id == channelId }
            if (idx < 0) return@update cur
            val updated = cur.channels.toMutableList()
            val ch = updated[idx]
            val clampedTrackIdx = if (tracks.isEmpty()) 0 else ch.lastTrackIndex.coerceIn(0, tracks.lastIndex)
            updated[idx] = ch.copy(
                tracks = tracks,
                isLoading = isLoading,
                lastTrackIndex = clampedTrackIdx
            )
            cur.copy(channels = updated)
        }
    }

    /**
     * Focuses an existing channel matching `channel.id` or normalized `tagLabel`,
     * or inserts the new hashtag style right after the current channel and focuses it.
     * Returns Pair(targetIndex, resolvedChannel).
     */
    fun upsertAndFocusChannel(newChannel: SampleStyleChannel): Pair<Int, SampleStyleChannel> {
        val cur = _state.value
        val normTag = normalizeTagKey(newChannel.tagLabel)
        val existingIdx = cur.channels.indexOfFirst {
            it.id == newChannel.id || normalizeTagKey(it.tagLabel) == normTag
        }
        if (existingIdx >= 0) {
            val existing = cur.channels[existingIdx]
            _state.value = cur.copy(activeChannelIndex = existingIdx)
            return existingIdx to existing
        }
        val list = cur.channels.toMutableList()
        val insertIdx = if (list.isEmpty()) 0 else (cur.activeChannelIndex + 1).coerceIn(0, list.size)
        list.add(insertIdx, newChannel)
        _state.value = cur.copy(
            channels = list,
            activeChannelIndex = insertIdx
        )
        return insertIdx to newChannel
    }

    private val cachedTracksByQuery = ConcurrentHashMap<String, Pair<List<Track>, Long>>()

    fun getCachedTracksForQuery(query: String): List<Track>? {
        val key = query.trim().lowercase()
        val localHit = cachedTracksByQuery[key]
        if (localHit != null && (System.currentTimeMillis() - localHit.second) < UnexploredSearchDiscoveryEngine.REFRESH_INTERVAL_MS && localHit.first.isNotEmpty()) {
            return localHit.first
        }
        return UnexploredSearchDiscoveryEngine.getCachedTracksForQuery(query)
    }

    fun cacheTracksForQuery(query: String, tracks: List<Track>) {
        if (query.isBlank() || tracks.isEmpty()) return
        cachedTracksByQuery[query.trim().lowercase()] = tracks to System.currentTimeMillis()
    }

    fun clear() {
        _state.value = SampleStylesCarouselState(sessionId = sessionSeq.incrementAndGet())
    }

    fun normalizeTagKey(tag: String): String =
        tag.trim().removePrefix("#").trim().lowercase()
}

object SampleHashtagStyleResolver {

    private data class TagPreset(
        val keys: List<String>,
        val labelHe: String,
        val labelEn: String,
        val primaryQuery: String,
        val fallbackQuery: String,
        val accentHex: Long
    )

    private val presets: List<TagPreset> = listOf(
        TagPreset(listOf("ישראלי", "israeli", "מוזיקה ישראלית"), "#ישראלי", "#israeli", "מוזיקה ישראלית להיטים חדשים עומר אדם אושר כהן אודיה", "שירים ישראליים להיטים", 0xFF0D73ECL),
        TagPreset(listOf("להיטים", "hits", "trending", "מומלץ", "פופולרי"), "#להיטים", "#trending", "top hits 2026 official audio pop", "להיטים הכי מושמעים", 0xFFE8115BL),
        TagPreset(listOf("וייב", "vibes", "vibe", "אווירה"), "#וייב", "#vibes", "chill aesthetic vibes pop r&b songs", "chill vibes music", 0xFF503750L),
        TagPreset(listOf("צ'יל", "ציל", "chill", "רגוע", "שקט"), "#צ'יל", "#chill", "chill lofi indie pop soft vibes", "chill music relax songs", 0xFFD84000L),
        TagPreset(listOf("פופ נוסטלגי", "נוסטלגיה", "nostalgia", "throwback"), "#פופ נוסטלגי", "#nostalgia", "2010s nostalgic pop hits OneRepublic Rixton Maroon 5 Katy Perry", "nostalgic pop throwback hits", 0xFF3E4A89L),
        TagPreset(listOf("פופ שמח", "שמח", "happy", "feelgood"), "#פופ שמח", "#happy", "happy upbeat feel good pop hits Bruno Mars Dua Lipa", "feel good upbeat pop songs", 0xFF1DB954L),
        TagPreset(listOf("פופ", "pop"), "#פופ", "#pop", "pop hits The Weeknd Dua Lipa Ariana Grande Harry Styles", "top pop songs", 0xFF477D95L),
        TagPreset(listOf("רגש", "עצוב", "sad", "heartache", "heartbroken", "melancholy"), "#רגש", "#sad", "emotional sad ballads Lewis Capaldi Billie Eilish Isak Danielson Adele", "sad emotional songs", 0xFF4A4E69L),
        TagPreset(listOf("slow", "איטי", "בלדות", "ballads"), "#בלדות", "#slow", "slow emotional acoustic ballads piano vocals", "slow chill ballads", 0xFF5C5552L),
        TagPreset(listOf("לילה", "late-night", "latenight", "night"), "#לילה", "#late-night", "late night drive vibes The Weeknd Frank Ocean Chase Atlantic", "late night chill music", 0xFF1E3264L),
        TagPreset(listOf("אנרגיה", "energy", "hype", "אימון", "workout", "עוצמה"), "#אנרגיה", "#workout", "high energy workout gym hype songs phonk rap", "workout gym music hits", 0xFF6B162CL),
        TagPreset(listOf("גילוי", "discover", "indiepop", "אינדי פופ"), "#גילוי", "#discover", "indie pop alternative discovery songs", "fresh indie pop hits", 0xFF006450L),
        TagPreset(listOf("אקוסטי", "acoustic", "גיטרה"), "#אקוסטי", "#acoustic", "acoustic guitar unplugged vocal songs", "acoustic covers hits", 0xFFBC5900L),
        TagPreset(listOf("רוק", "rock"), "#רוק", "#rock", "rock hits Arctic Monkeys Coldplay Queen Linkin Park", "best rock songs", 0xFF8E2424L),
        TagPreset(listOf("היפ הופ", "ראפ", "hiphop", "hip-hop", "rap"), "#היפ הופ", "#hiphop", "hip hop rap hits Kendrick Lamar Travis Scott Drake", "top rap hip hop songs", 0xFF4527A0L),
        TagPreset(listOf("אלקטרוני", "דאנס", "electronic", "dance", "edm"), "#אלקטרוני", "#electronic", "electronic dance edm hits Fred again Calvin Harris Disclosure", "dance electronic hits", 0xFF00838FL),
        TagPreset(listOf("רומנטי", "אהבה", "romance", "love"), "#אהבה", "#romance", "romantic love songs Ed Sheeran Bruno Mars Adele", "best love songs", 0xFF8C1932L)
    )

    fun resolve(rawTag: String, isEn: Boolean): SampleStyleChannel {
        val clean = rawTag.trim().removePrefix("#").trim()
        val low = clean.lowercase()
        val displayHash = if (clean.isBlank()) (if (isEn) "#discover" else "#גילוי") else "#$clean"

        // 1. Check UnexploredSearchDiscoveryEngine curated 24-genre catalog first
        val catalogHit = UnexploredSearchDiscoveryEngine.genreCatalog.firstOrNull { g ->
            g.hashtagHe.removePrefix("#").equals(clean, ignoreCase = true) ||
                g.hashtagEn.removePrefix("#").equals(clean, ignoreCase = true) ||
                g.titleHe.equals(clean, ignoreCase = true) ||
                g.titleEn.equals(clean, ignoreCase = true) ||
                g.id.equals(low.replace(" ", "_"), ignoreCase = true)
        }
        if (catalogHit != null) {
            val tagLbl = catalogHit.hashtag(isEn)
            val fallbackQ = if (catalogHit.hashtagHe.any { it in '\u0590'..'\u05FF' } && !isEn) {
                "${catalogHit.hashtagHe.removePrefix("#")} שירים"
            } else {
                "${catalogHit.titleEn} songs hits"
            }
            return SampleStyleChannel(
                id = "genre_${catalogHit.id}",
                tagLabel = tagLbl,
                subtitle = catalogHit.displayTitle(isEn),
                query = catalogHit.searchQuery,
                fallbackQuery = fallbackQ,
                accentHex = catalogHit.accentHex
            )
        }

        // 2. Check rich mood / vibe / sub-genre hashtag dictionary
        val presetHit = presets.firstOrNull { p ->
            p.keys.any { it.equals(low, ignoreCase = true) }
        }
        if (presetHit != null) {
            val preserveEnglishIfUserTappedEn = clean.isNotBlank() && clean.none { it in '\u0590'..'\u05FF' }
            val chosenLabel = when {
                isEn -> presetHit.labelEn
                preserveEnglishIfUserTappedEn -> displayHash
                else -> presetHit.labelHe
            }
            return SampleStyleChannel(
                id = "tag_${presetHit.keys.first().replace(" ", "_")}",
                tagLabel = chosenLabel,
                subtitle = if (isEn) "Style Samples" else "דגימות בסגנון",
                query = presetHit.primaryQuery,
                fallbackQuery = presetHit.fallbackQuery,
                accentHex = presetHit.accentHex
            )
        }

        // 3. Universal fallback for ANY dynamic hashtag
        val isHebrewTag = clean.any { it in '\u0590'..'\u05FF' }
        val q1 = if (isHebrewTag) "$clean שירים להיטים" else "$clean music hits"
        val q2 = if (isHebrewTag) "$clean מוזיקה" else "$clean songs"
        return SampleStyleChannel(
            id = "tag_${low.replace(Regex("[^a-z0-9\\u0590-\\u05FF]+"), "_")}",
            tagLabel = displayHash,
            subtitle = if (isEn) "Style Discovery" else "גילוי סגנון",
            query = q1,
            fallbackQuery = q2,
            accentHex = 0xFF1F3B33L
        )
    }

    fun fallbackQueryForCard(card: UnexploredSampleCard): String {
        val cleanHe = card.hashtagHe.removePrefix("#").trim()
        val cleanEn = card.titleEn.trim()
        return if (card.query.any { it in '\u0590'..'\u05FF' }) {
            "$cleanHe שירים להיטים"
        } else {
            "$cleanEn top songs"
        }
    }

    fun buildRichHashtagsForTrack(track: Track, currentStyleTag: String, isEn: Boolean): List<String> {
        val l = "${track.title} ${track.artist} ${track.album}".lowercase()
        val curNorm = SampleStylesCarouselManager.normalizeTagKey(currentStyleTag)
        val isHebrewTrack = track.title.any { it in '\u0590'..'\u05FF' } || track.artist.any { it in '\u0590'..'\u05FF' }

        val candidates = mutableListOf<String>()
        when {
            l.contains("sad") || l.contains("goodbye") || l.contains("broken") || l.contains("cry") || l.contains("heart") || l.contains("lonely") || l.contains("דמעות") || l.contains("שבור") -> {
                if (isEn) candidates.addAll(listOf("sad", "heartbroken", "melancholy", "slow"))
                else candidates.addAll(listOf("רגש", "בלדות", "לילה", "sad"))
            }
            l.contains("workout") || l.contains("gym") || l.contains("phonk") || l.contains("enemy") || l.contains("power") || l.contains("trap") -> {
                if (isEn) candidates.addAll(listOf("workout", "energy", "hiphop", "rock"))
                else candidates.addAll(listOf("אנרגיה", "היפ הופ", "רוק", "להיטים"))
            }
            l.contains("rock") || l.contains("רוק") || l.contains("משינה") || l.contains("היהודים") || l.contains("ברי סחרוף") || l.contains("דודי לוי") || l.contains("אביב גפן") -> {
                if (isEn) candidates.addAll(listOf("rock", "israelirock", "nostalgia", "acoustic"))
                else candidates.addAll(listOf("רוק ישראלי", "רוק", "זמר עברי", "אקוסטי"))
            }
            l.contains("אייל גולן") || l.contains("עומר אדם") || l.contains("אושר כהן") || l.contains("פאר טסי") || l.contains("עדן חסון") || l.contains("מזרח") -> {
                if (isEn) candidates.addAll(listOf("mizrahi", "israeli", "happy", "love"))
                else candidates.addAll(listOf("מזרחית", "ישראלי", "להיטים", "אהבה"))
            }
            l.contains("טונה") || l.contains("רביד") || l.contains("ראפ") || l.contains("hip") || l.contains("rap") -> {
                if (isEn) candidates.addAll(listOf("hiphop", "israelihiphop", "vibes", "energy"))
                else candidates.addAll(listOf("היפ הופ ישראלי", "היפ הופ", "וייב", "ישראלי"))
            }
            l.contains("jazz") || l.contains("blues") || l.contains("piano") || l.contains("classical") -> {
                if (isEn) candidates.addAll(listOf("jazz", "chill", "late-night", "acoustic"))
                else candidates.addAll(listOf("ג'אז", "צ'יל", "לילה", "אקוסטי"))
            }
            l.contains("house") || l.contains("trance") || l.contains("edm") || l.contains("remix") || l.contains("club") -> {
                if (isEn) candidates.addAll(listOf("deephouse", "electronic", "trance", "energy"))
                else candidates.addAll(listOf("דיפ האוס", "אלקטרוני", "טראנס", "אנרגיה"))
            }
            isHebrewTrack -> {
                candidates.addAll(listOf("ישראלי", "להיטים", "וייב", "פופ נוסטלגי"))
            }
            else -> {
                if (isEn) candidates.addAll(listOf("pop", "nostalgia", "vibes", "discover"))
                else candidates.addAll(listOf("פופ", "פופ נוסטלגי", "וייב", "להיטים"))
            }
        }

        // Put styles that differ from the active header first so every chip opens a fresh style!
        val distinct = candidates.distinctBy { SampleStylesCarouselManager.normalizeTagKey(it) }
        val nonActive = distinct.filterNot { SampleStylesCarouselManager.normalizeTagKey(it) == curNorm }
        val ordered = if (nonActive.size >= 3) nonActive else (nonActive + distinct).distinctBy { SampleStylesCarouselManager.normalizeTagKey(it) }
        return ordered.take(3)
    }
}

private var samplesAdjacentPrefetchJob: Job? = null

private fun AppViewModel.captureSampleReturnSnapshotIfNeeded() {
    if (sampleReturnSnapshot != null) return
    val st = _uiState.value
    st.currentTrack?.let { cur ->
        sampleReturnSnapshot = SampleReturnSnapshot(
            track = cur,
            queue = st.queue.ifEmpty { listOf(cur) },
            positionMs = st.positionMs,
            durationMs = st.durationMs.coerceAtLeast(cur.durationMs),
            wasPlaying = st.isPlaying,
            wasVideoMode = st.isVideoMode,
            wasAiDjActive = st.isAiDjActive,
            activeDjStyleLabel = st.activeDjStyleLabel,
            lyrics = st.lyrics,
            showTranslatedLyrics = st.showTranslatedLyrics,
            nowPlayingExtras = st.nowPlayingExtras,
            resolvedStreams = st.resolvedStreams,
            activeVideoClipId = st.activeVideoClipId
        )
    }
}

/**
 * Fetches rich samples (10..18 tracks) for any style channel, automatically enriching thin
 * results (such as 2-track artist-bundle searches like `#רוק ישראלי`) via fallbackQuery!
 */
private suspend fun AppViewModel.fetchEnrichedSamplesForChannel(channel: SampleStyleChannel): List<Track> {
    val settings = _uiState.value.settings
    val cached = SampleStylesCarouselManager.getCachedTracksForQuery(channel.query).orEmpty()
    if (cached.size >= 8) return cached

    val primary = runCatching { repo.fetchSamplesForQuery(channel.query, settings) }.getOrDefault(emptyList())
    val combined = (cached + primary).distinctBy { it.id }.toMutableList()

    if (combined.size < 8) {
        val fb = channel.fallbackQuery.ifBlank {
            val clean = channel.tagLabel.removePrefix("#").trim()
            if (clean.any { it in '\u0590'..'\u05FF' }) "$clean שירים" else "$clean hits"
        }
        if (fb.isNotBlank() && !fb.equals(channel.query, ignoreCase = true)) {
            val extra = runCatching { repo.fetchSamplesForQuery(fb, settings) }.getOrDefault(emptyList())
            extra.forEach { t ->
                if (combined.none { it.id == t.id }) combined.add(t)
            }
        }
    }

    val finalTracks = combined.take(18)
    if (finalTracks.isNotEmpty()) {
        SampleStylesCarouselManager.cacheTracksForQuery(channel.query, finalTracks)
    }
    return finalTracks
}

private fun AppViewModel.loadChannelTracksAndSync(channel: SampleStyleChannel, isForeground: Boolean) {
    if (isForeground) {
        samplesJob?.cancel()
        samplesJob = viewModelScope.launch {
            val found = fetchEnrichedSamplesForChannel(channel)
            SampleStylesCarouselManager.updateChannelTracks(channel.id, found, isLoading = false)
            val carouselNow = SampleStylesCarouselManager.state.value
            val activeCh = carouselNow.channels.getOrNull(carouselNow.activeChannelIndex)
            if (activeCh?.id == channel.id) {
                _uiState.update { cur ->
                    val active = cur.samplesFeed ?: return@update cur
                    cur.copy(samplesFeed = active.copy(tracks = found, isLoading = false))
                }
                if (found.size > 1) {
                    SampleSpeedBoostEngine.prewarmUpcomingSamples(
                        context = getApplication(),
                        tracks = found,
                        currentIndex = activeCh.lastTrackIndex.coerceIn(0, found.lastIndex),
                        repo = repo,
                        audioEngine = audioEngine,
                        existingCache = resolvedStreamCache
                    )
                }
            }
        }
    }
}

private fun AppViewModel.preloadAdjacentStyleChannels(activeIndex: Int) {
    val channels = SampleStylesCarouselManager.state.value.channels
    if (channels.size <= 1) return
    val neighbors = listOf(activeIndex + 1, activeIndex - 1)
        .filter { it in channels.indices }
        .map { channels[it] }
        .filter { it.tracks.size < 6 && !it.isLoading }
    if (neighbors.isEmpty()) return

    samplesAdjacentPrefetchJob?.cancel()
    samplesAdjacentPrefetchJob = viewModelScope.launch(Dispatchers.IO) {
        delay(650L) // Never compete with the active sample's first-audio buffer!
        for (nb in neighbors) {
            if (_uiState.value.samplesFeed == null) break
            val found = fetchEnrichedSamplesForChannel(nb)
            if (found.isNotEmpty()) {
                SampleStylesCarouselManager.updateChannelTracks(nb.id, found, isLoading = false)
            }
        }
    }
}

private fun AppViewModel.buildCompanionGenreChannels(
    excludeNormalizedTags: Set<String>,
    isEn: Boolean,
    limit: Int
): List<SampleStyleChannel> {
    val existingCards = UnexploredSearchDiscoveryEngine.state.value.cards
    val out = mutableListOf<SampleStyleChannel>()
    val seen = excludeNormalizedTags.toMutableSet()

    existingCards.forEach { card ->
        if (out.size >= limit) return@forEach
        val lbl = card.hashtag(isEn)
        val key = SampleStylesCarouselManager.normalizeTagKey(lbl)
        if (seen.add(key)) {
            val cached = SampleStylesCarouselManager.getCachedTracksForQuery(card.query).orEmpty()
            out.add(
                SampleStyleChannel(
                    id = "genre_${card.genreId}",
                    tagLabel = lbl,
                    subtitle = card.displayTitle(isEn),
                    query = card.query,
                    fallbackQuery = SampleHashtagStyleResolver.fallbackQueryForCard(card),
                    accentHex = card.accentHex,
                    tracks = cached,
                    isLoading = cached.isEmpty()
                )
            )
        }
    }

    UnexploredSearchDiscoveryEngine.genreCatalog.forEach { g ->
        if (out.size >= limit) return@forEach
        val lbl = g.hashtag(isEn)
        val key = SampleStylesCarouselManager.normalizeTagKey(lbl)
        if (seen.add(key)) {
            val cached = SampleStylesCarouselManager.getCachedTracksForQuery(g.searchQuery).orEmpty()
            val fb = if (g.searchQuery.any { it in '\u0590'..'\u05FF' }) "${g.hashtagHe.removePrefix("#")} שירים" else "${g.titleEn} top songs"
            out.add(
                SampleStyleChannel(
                    id = "genre_${g.id}",
                    tagLabel = lbl,
                    subtitle = g.displayTitle(isEn),
                    query = g.searchQuery,
                    fallbackQuery = fb,
                    accentHex = g.accentHex,
                    tracks = cached,
                    isLoading = cached.isEmpty()
                )
            )
        }
    }
    return out
}

/**
 * Opens Spotify-style 2D Song Samples directly from the Search Screen's
 * "רוצים לגלות משהו חדש?" shelf, with ALL styles immediately swipeable sideways!
 */
fun AppViewModel.openSamplesFeedForGenreCards(cards: List<UnexploredSampleCard>, startIndex: Int) {
    val st = _uiState.value
    val s = st.strings
    val isEn = s.isEn
    if (st.settings.offlineMode) {
        _uiState.update { it.copy(statusMessage = s.t("דגימות שירים דורשות חיבור לאינטרנט", "Song samples require internet")) }
        return
    }
    if (cards.isEmpty()) return

    captureSampleReturnSnapshotIfNeeded()
    val safeStart = startIndex.coerceIn(0, cards.lastIndex)
    val baseChannels = cards.map { card ->
        val cached = SampleStylesCarouselManager.getCachedTracksForQuery(card.query).orEmpty()
        SampleStyleChannel(
            id = "genre_${card.genreId}",
            tagLabel = card.hashtag(isEn),
            subtitle = card.displayTitle(isEn),
            query = card.query,
            fallbackQuery = SampleHashtagStyleResolver.fallbackQueryForCard(card),
            accentHex = card.accentHex,
            tracks = cached,
            isLoading = cached.isEmpty()
        )
    }
    val seenTags = baseChannels.map { SampleStylesCarouselManager.normalizeTagKey(it.tagLabel) }.toSet()
    val extraChannels = buildCompanionGenreChannels(seenTags, isEn, limit = 4)
    val allChannels = baseChannels + extraChannels
    val activeCh = allChannels[safeStart]

    SampleStylesCarouselManager.startSession(allChannels, safeStart)
    sampleUserPaused = false
    val needsEnrich = activeCh.tracks.size < 8

    _uiState.update {
        it.copy(
            isSampleVideoReady = false,
            sampleFirstFrameRendered = false,
            samplesFeed = SamplesFeedState(
                title = activeCh.tagLabel,
                subtitle = activeCh.subtitle,
                sourceArtist = activeCh.tagLabel,
                tracks = activeCh.tracks,
                isLoading = activeCh.tracks.isEmpty(),
                isMuted = false
            )
        )
    }
    SampleSpeedBoostEngine.warmUpConnections()
    if (activeCh.tracks.size > 1) {
        SampleSpeedBoostEngine.prewarmUpcomingSamples(
            context = getApplication(),
            tracks = activeCh.tracks,
            currentIndex = 0,
            repo = repo,
            audioEngine = audioEngine,
            existingCache = resolvedStreamCache
        )
    }
    if (needsEnrich) {
        loadChannelTracksAndSync(activeCh, isForeground = true)
    }
    preloadAdjacentStyleChannels(safeStart)
}

/**
 * Called when the user taps ANY `#hashtag` inside Song Samples!
 * Immediately switches/adds that hashtag style into the horizontal carousel & fetches matching samples.
 */
fun AppViewModel.openSamplesFeedForHashtag(rawTag: String) {
    val st = _uiState.value
    val s = st.strings
    val isEn = s.isEn
    if (st.settings.offlineMode) {
        _uiState.update { it.copy(statusMessage = s.t("דגימות שירים דורשות חיבור לאינטרנט", "Song samples require internet")) }
        return
    }
    val resolved = SampleHashtagStyleResolver.resolve(rawTag, isEn)
    val cached = SampleStylesCarouselManager.getCachedTracksForQuery(resolved.query).orEmpty()
    val prepared = resolved.copy(tracks = cached, isLoading = cached.isEmpty())

    if (st.samplesFeed == null || SampleStylesCarouselManager.state.value.channels.isEmpty()) {
        captureSampleReturnSnapshotIfNeeded()
        val seen = setOf(SampleStylesCarouselManager.normalizeTagKey(prepared.tagLabel))
        val companions = buildCompanionGenreChannels(seen, isEn, limit = 7)
        SampleStylesCarouselManager.startSession(listOf(prepared) + companions, 0)
        sampleUserPaused = false
        _uiState.update {
            it.copy(
                isSampleVideoReady = false,
                sampleFirstFrameRendered = false,
                samplesFeed = SamplesFeedState(
                    title = prepared.tagLabel,
                    subtitle = prepared.subtitle,
                    sourceArtist = prepared.tagLabel,
                    tracks = prepared.tracks,
                    isLoading = prepared.tracks.isEmpty(),
                    isMuted = false
                )
            )
        }
        SampleSpeedBoostEngine.warmUpConnections()
        if (prepared.tracks.size < 8) {
            loadChannelTracksAndSync(prepared, isForeground = true)
        }
        preloadAdjacentStyleChannels(0)
        return
    }

    // Already inside Samples screen: upsert/focus the clicked hashtag style smoothly!
    val (targetIdx, activeCh) = SampleStylesCarouselManager.upsertAndFocusChannel(prepared)
    val mutedNow = st.samplesFeed.isMuted
    sampleUserPaused = false
    _uiState.update { cur ->
        cur.copy(
            isSampleVideoReady = false,
            sampleFirstFrameRendered = false,
            samplesFeed = SamplesFeedState(
                title = activeCh.tagLabel,
                subtitle = activeCh.subtitle,
                sourceArtist = activeCh.tagLabel,
                tracks = activeCh.tracks,
                isLoading = activeCh.tracks.isEmpty(),
                isMuted = mutedNow
            )
        )
    }
    if (activeCh.tracks.size < 8) {
        loadChannelTracksAndSync(activeCh, isForeground = true)
    }
    preloadAdjacentStyleChannels(targetIdx)
}

/**
 * Called when the user swipes sideways between styles in the 2D Samples screen!
 */
fun AppViewModel.switchSamplesStylePage(newChannelIndex: Int) {
    val curCarousel = SampleStylesCarouselManager.state.value
    if (newChannelIndex !in curCarousel.channels.indices) return
    val ch = curCarousel.channels[newChannelIndex]
    val st = _uiState.value
    val feed = st.samplesFeed ?: return

    SampleStylesCarouselManager.setActiveIndex(newChannelIndex)
    sampleUserPaused = false

    val needsLoad = ch.tracks.size < 8
    if (ch.tracks.isEmpty()) {
        SampleStylesCarouselManager.updateChannelTracks(ch.id, emptyList(), isLoading = true)
    }

    _uiState.update {
        it.copy(
            isSampleVideoReady = false,
            sampleFirstFrameRendered = false,
            samplesFeed = feed.copy(
                title = ch.tagLabel,
                subtitle = ch.subtitle,
                sourceArtist = ch.tagLabel,
                tracks = ch.tracks,
                isLoading = ch.tracks.isEmpty()
            )
        )
    }

    if (ch.tracks.size > 1) {
        SampleSpeedBoostEngine.prewarmUpcomingSamples(
            context = getApplication(),
            tracks = ch.tracks,
            currentIndex = ch.lastTrackIndex.coerceIn(0, ch.tracks.lastIndex),
            repo = repo,
            audioEngine = audioEngine,
            existingCache = resolvedStreamCache
        )
    }
    if (needsLoad) {
        loadChannelTracksAndSync(ch, isForeground = true)
    }
    preloadAdjacentStyleChannels(newChannelIndex)
}

fun AppViewModel.openSamplesFeedForTag(tagLabel: String, query: String) {
    val st = _uiState.value
    val s = st.strings
    val isEn = s.isEn
    if (st.settings.offlineMode) {
        _uiState.update { it.copy(statusMessage = s.t("דגימות שירים דורשות חיבור לאינטרנט", "Song samples require internet")) }
        return
    }
    captureSampleReturnSnapshotIfNeeded()
    val resolvedMeta = SampleHashtagStyleResolver.resolve(tagLabel, isEn)
    val preloaded = SampleStylesCarouselManager.getCachedTracksForQuery(query).orEmpty()
    val mainCh = resolvedMeta.copy(
        tagLabel = tagLabel,
        subtitle = s.t("גילוי מהיר", "Quick Discovery"),
        query = query.ifBlank { resolvedMeta.query },
        tracks = preloaded,
        isLoading = preloaded.isEmpty()
    )
    val seen = setOf(SampleStylesCarouselManager.normalizeTagKey(tagLabel))
    val companions = buildCompanionGenreChannels(seen, isEn, limit = 7)
    SampleStylesCarouselManager.startSession(listOf(mainCh) + companions, 0)

    sampleUserPaused = false
    _uiState.update {
        it.copy(
            isSampleVideoReady = false,
            sampleFirstFrameRendered = false,
            samplesFeed = SamplesFeedState(
                title = mainCh.tagLabel,
                subtitle = mainCh.subtitle,
                sourceArtist = mainCh.tagLabel,
                tracks = preloaded,
                isLoading = preloaded.isEmpty(),
                isMuted = false
            )
        )
    }
    SampleSpeedBoostEngine.warmUpConnections()
    if (preloaded.size > 1) {
        SampleSpeedBoostEngine.prewarmUpcomingSamples(
            context = getApplication(),
            tracks = preloaded,
            currentIndex = 0,
            repo = repo,
            audioEngine = audioEngine,
            existingCache = resolvedStreamCache
        )
    }
    if (preloaded.size < 8) {
        loadChannelTracksAndSync(mainCh, isForeground = true)
    }
    preloadAdjacentStyleChannels(0)
}

fun AppViewModel.openSamplesFeed(mode: String, seedTrack: Track) {
    val st = _uiState.value
    val s = st.strings
    if (st.settings.offlineMode) {
        _uiState.update { it.copy(statusMessage = s.t("דגימות שירים דורשות חיבור לאינטרנט", "Song samples require internet")) }
        return
    }

    if (sampleReturnSnapshot == null) {
        st.currentTrack?.let { cur ->
            sampleReturnSnapshot = SampleReturnSnapshot(
                track = cur,
                queue = st.queue.ifEmpty { listOf(cur) },
                positionMs = st.positionMs,
                durationMs = st.durationMs.coerceAtLeast(cur.durationMs),
                wasPlaying = st.isPlaying,
                wasVideoMode = st.isVideoMode,
                wasAiDjActive = st.isAiDjActive,
                activeDjStyleLabel = st.activeDjStyleLabel,
                lyrics = st.lyrics,
                showTranslatedLyrics = st.showTranslatedLyrics,
                nowPlayingExtras = st.nowPlayingExtras,
                resolvedStreams = st.resolvedStreams,
                activeVideoClipId = st.activeVideoClipId
            )
        }
    }

    val title = when (mode) {
        "ARTIST_SONGS" -> seedTrack.artist
        "SIMILAR_ARTIST" -> s.t("דומה ל-${seedTrack.artist}", "Similar to ${seedTrack.artist}")
        else -> s.t("דומה ל-${seedTrack.title}", "Similar to ${seedTrack.title}")
    }
    val subtitle = when (mode) {
        "ARTIST_SONGS" -> s.t("שירים של ${seedTrack.artist}", "Songs by ${seedTrack.artist}")
        "SIMILAR_ARTIST" -> s.t("אמנים דומים", "Similar artists")
        else -> s.t("שירים דומים", "Similar songs")
    }

    sampleUserPaused = false
    _uiState.update {
        it.copy(
            isSampleVideoReady = false,
            sampleFirstFrameRendered = false,
            samplesFeed = SamplesFeedState(
                title = title,
                subtitle = subtitle,
                sourceArtist = seedTrack.artist,
                tracks = emptyList(),
                isLoading = true,
                isMuted = false
            )
        )
    }

    val seedChannelId = "seed_${mode}_${seedTrack.id}"
    val isEn = s.isEn
    val seedCh = SampleStyleChannel(
        id = seedChannelId,
        tagLabel = title,
        subtitle = subtitle,
        query = "${seedTrack.title} ${seedTrack.artist}",
        tracks = emptyList(),
        isLoading = true
    )
    val seedTags = SampleHashtagStyleResolver.buildRichHashtagsForTrack(seedTrack, title, isEn)
        .map { tag -> SampleHashtagStyleResolver.resolve(tag, isEn) }
    val seenSeed = (listOf(title) + seedTags.map { it.tagLabel }).map { SampleStylesCarouselManager.normalizeTagKey(it) }.toSet()
    val extraSeed = buildCompanionGenreChannels(seenSeed, isEn, limit = 4)
    SampleStylesCarouselManager.startSession(listOf(seedCh) + seedTags + extraSeed, 0)

    SampleSpeedBoostEngine.warmUpConnections()
    samplesJob?.cancel()
    samplesJob = viewModelScope.launch {
        val found = repo.fetchSamplesForCard(mode, seedTrack, _uiState.value.settings)
        SampleStylesCarouselManager.updateChannelTracks(seedChannelId, found, isLoading = false)
        val curCarousel = SampleStylesCarouselManager.state.value
        if (curCarousel.channels.getOrNull(curCarousel.activeChannelIndex)?.id == seedChannelId) {
            _uiState.update { cur ->
                val active = cur.samplesFeed ?: return@update cur
                cur.copy(samplesFeed = active.copy(tracks = found, isLoading = false))
            }
        }
        if (found.size > 1) {
            SampleSpeedBoostEngine.prewarmUpcomingSamples(
                context = getApplication(),
                tracks = found,
                currentIndex = 0,
                repo = repo,
                audioEngine = audioEngine,
                existingCache = resolvedStreamCache
            )
        }
        preloadAdjacentStyleChannels(0)
    }
}

private fun AppViewModel.refineSamplePeakInBackgroundIfNeeded(
    track: Track,
    token: Long,
    currentStartMs: Long,
    isPreviewCdn: Boolean
) {
    if (isPreviewCdn || track.source != StreamSource.YOUTUBE || track.id.length != 11) return
    val appCtx = getApplication<Application>()
    if (!SampleSpeedStore.ensureSettingsLoaded(appCtx).preferSongPeakMoments) return
    val existing = SongPeakMomentEngine.getCachedPeak(track.id)
    if (existing != null && existing.confidence >= 0.75f) return

    viewModelScope.launch {
        val realPeak = runCatching {
            SongPeakMomentEngine.detectPeakMoment(track, isBackground = false, timeoutMs = 1_800L)
        }.getOrNull() ?: return@launch

        if (sampleSwitchToken.get() != token) return@launch
        val cur = _uiState.value
        if (cur.samplesFeed == null || cur.currentTrack?.id != track.id || sampleUserPaused) return@launch
        if (realPeak.confidence < 0.75f) return@launch

        SongPeakMomentEngine.publishActivePeak(realPeak)

        val elapsedInSample = (cur.positionMs - currentStartMs).coerceAtLeast(0L)
        if (kotlin.math.abs(realPeak.startMs - currentStartMs) >= 7_000L && elapsedInSample < 5_000L) {
            activeSampleHookStartMs = realPeak.startMs
            resetPositionStabilizer(track.id, realPeak.startMs)
            pendingUiSeekMs = realPeak.startMs
            uiSeekLockUntilMs = System.currentTimeMillis() + 1_200L
            audioEngine.seekTo(realPeak.startMs)
            _uiState.update {
                it.copy(
                    positionMs = realPeak.startMs,
                    durationMs = maxOf(it.durationMs, realPeak.knownDurationMs)
                )
            }
        }
    }
}

fun AppViewModel.playSampleTrack(track: Track) {
    val myToken = sampleSwitchToken.incrementAndGet()
    val st = _uiState.value
    val feed = st.samplesFeed
    val muted = feed?.isMuted == true
    val appCtx = getApplication<Application>()
    sampleUserPaused = false

    // Cancel ANY previous sample job & watchdog; use zero-teardown pause for ExoPlayer (saves 150-350ms per swipe!)
    samplePlayJob?.cancel()
    sampleWatchdogJob?.cancel()
    if (audioEngine.webEngine.isActive()) {
        audioEngine.stopImmediately()
    } else {
        audioEngine.pauseForTrackSwitch()
    }
    audioEngine.setMuted(muted)

    val fullTrackHookStartMs = computeSampleHookStartMs(track)
    lastSampleLoopTriggerMs = 0L

    val curIdx = feed?.tracks?.indexOfFirst { it.id == track.id } ?: -1
    if (feed != null && feed.tracks.isNotEmpty() && curIdx >= 0) {
        if (curIdx + 1 < feed.tracks.size) {
            prefetchSampleStreams(feed.tracks, curIdx + 1)
        } else {
            SampleSpeedBoostEngine.prewarmUpcomingSamples(
                context = appCtx,
                tracks = feed.tracks,
                currentIndex = curIdx,
                repo = repo,
                audioEngine = audioEngine,
                existingCache = resolvedStreamCache
            )
        }
    }

    val wantVideo = shouldUseSampleVideoNow(st.settings) && track.source == StreamSource.YOUTUBE
    val cachedVid = if (wantVideo) {
        resolvedVideoCache[track.id]
            ?.takeIf { (System.currentTimeMillis() - it.second) < 25L * 60_000L && it.first.hasVideoClip }
            ?.first
    } else null

    // 1. Instant 0ms hit if Wi-Fi Video is enabled AND already cached (using real detected peak!)
    if (cachedVid != null) {
        val cachedPeak = SongPeakMomentEngine.getCachedPeak(track.id)
            ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
        val vidStartMs = cachedPeak.startMs
        SongPeakMomentEngine.publishActivePeak(cachedPeak)
        activeSampleHookStartMs = vidStartMs
        resetPositionStabilizer(track.id, vidStartMs)
        pendingUiSeekMs = vidStartMs
        uiSeekLockUntilMs = System.currentTimeMillis() + 1_800L
        audioEngine.playResolved(cachedVid, track, videoMode = true, startPositionMs = vidStartMs, autoPlay = true)
        _uiState.update {
            it.copy(
                queue = listOf(track),
                currentIndex = 0,
                currentTrack = track,
                resolvedStreams = cachedVid,
                activeVideoClipId = track.id,
                isUsingWebEngine = false,
                isVideoMode = true,
                isSampleVideoReady = true,
                sampleFirstFrameRendered = false,
                isResolvingStream = false,
                isPlayerBuffering = true,
                positionMs = vidStartMs,
                durationMs = maxOf(track.durationMs, cachedPeak.knownDurationMs)
            )
        }
        extractDynamicColorAndWidgetArt(track)
        startSamplePlaybackWatchdog(track, vidStartMs)
        return
    }

    // 2. Instant 0ms hit: BOTH Peak Moment AND Audio Stream are already pre-warmed!
    val instantBundle = SampleSpeedBoostEngine.getCachedInstantSampleBundle(appCtx, track, resolvedStreamCache)
    if (instantBundle != null) {
        val startPos = instantBundle.startPositionMs
        val isPreview = SampleSpeedBoostEngine.isPreviewCdnStream(instantBundle.streams)
        SongPeakMomentEngine.publishActivePeak(instantBundle.peakMoment)
        activeSampleHookStartMs = startPos
        resetPositionStabilizer(track.id, startPos)
        pendingUiSeekMs = startPos
        uiSeekLockUntilMs = System.currentTimeMillis() + 1_400L
        audioEngine.playResolved(instantBundle.streams, track, videoMode = false, startPositionMs = startPos, autoPlay = true)
        _uiState.update {
            it.copy(
                queue = listOf(track),
                currentIndex = 0,
                currentTrack = track,
                resolvedStreams = instantBundle.streams,
                activeVideoClipId = null,
                isUsingWebEngine = false,
                isVideoMode = false,
                isSampleVideoReady = false,
                sampleFirstFrameRendered = false,
                isResolvingStream = false,
                isPlayerBuffering = !instantBundle.streams.isOffline,
                positionMs = startPos,
                durationMs = if (isPreview) 30_000L else maxOf(track.durationMs, instantBundle.peakMoment.knownDurationMs)
            )
        }
        extractDynamicColorAndWidgetArt(track)
        startSamplePlaybackWatchdog(track, startPos)
        refineSamplePeakInBackgroundIfNeeded(track, myToken, startPos, isPreview)
        return
    }

    // 3. Cold sample: Races Peak Moment Detection (YouTube Most Replayed Heatmap + Chorus)
    //    IN PARALLEL with lightweight fast audio (~350-500ms total!)
    SongPeakMomentEngine.publishActivePeak(SongPeakMomentEngine.getCachedPeak(track.id))
    activeSampleHookStartMs = fullTrackHookStartMs
    samplePlayJob = viewModelScope.launch {
        _uiState.update {
            it.copy(
                queue = listOf(track),
                currentIndex = 0,
                currentTrack = track,
                resolvedStreams = null,
                activeVideoClipId = null,
                isUsingWebEngine = false,
                isResolvingStream = true,
                isPlayerBuffering = true,
                isVideoMode = false,
                isSampleVideoReady = false,
                sampleFirstFrameRendered = false,
                positionMs = fullTrackHookStartMs,
                durationMs = track.durationMs
            )
        }
        extractDynamicColorAndWidgetArt(track)

        val bundle = SampleSpeedBoostEngine.resolveInstantSampleWithPeak(appCtx, track, repo, resolvedStreamCache)
            ?: resolveFastWithCache(track, _uiState.value.settings, attempt = 0)?.let { fallbackStream ->
                val peak = SongPeakMomentEngine.getCachedPeak(track.id)
                    ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
                SamplePlayBundle(fallbackStream, peak, peak.startMs)
            }

        // Guard against stale swipes!
        if (sampleSwitchToken.get() != myToken || _uiState.value.samplesFeed == null || _uiState.value.currentTrack?.id != track.id) {
            return@launch
        }

        if (bundle != null) {
            val isPreview = SampleSpeedBoostEngine.isPreviewCdnStream(bundle.streams)
            val startPos = bundle.startPositionMs
            SongPeakMomentEngine.publishActivePeak(bundle.peakMoment)
            activeSampleHookStartMs = startPos
            if (!bundle.streams.isOffline && !isPreview) {
                resolvedStreamCache[track.id] = bundle.streams to System.currentTimeMillis()
            }
            resetPositionStabilizer(track.id, startPos)
            pendingUiSeekMs = startPos
            uiSeekLockUntilMs = System.currentTimeMillis() + 1_400L
            audioEngine.playResolved(bundle.streams, track, videoMode = false, startPositionMs = startPos, autoPlay = true)
            _uiState.update {
                it.copy(
                    resolvedStreams = bundle.streams,
                    activeVideoClipId = null,
                    isUsingWebEngine = false,
                    isVideoMode = false,
                    isSampleVideoReady = false,
                    sampleFirstFrameRendered = false,
                    isResolvingStream = false,
                    positionMs = startPos,
                    durationMs = if (isPreview) 30_000L else maxOf(track.durationMs, bundle.peakMoment.knownDurationMs)
                )
            }
            startSamplePlaybackWatchdog(track, startPos)
            refineSamplePeakInBackgroundIfNeeded(track, myToken, startPos, isPreview)
        } else if (track.source == StreamSource.YOUTUBE && !_uiState.value.settings.offlineMode && _uiState.value.settings.ytEngineMode != YouTubeEngineMode.EXOPLAYER_ONLY) {
            val peak = SongPeakMomentEngine.getCachedPeak(track.id)
                ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
            SongPeakMomentEngine.publishActivePeak(peak)
            activeSampleHookStartMs = peak.startMs
            resetPositionStabilizer(track.id, peak.startMs)
            pendingUiSeekMs = peak.startMs
            uiSeekLockUntilMs = System.currentTimeMillis() + 1_600L
            activateWebFallback(
                track = track,
                startAtMs = peak.startMs,
                autoPlay = true,
                videoIdOverride = track.id,
                forSampleVideo = wantVideo
            )
            startSamplePlaybackWatchdog(track, peak.startMs)
        } else {
            _uiState.update { it.copy(isResolvingStream = false, isPlayerBuffering = false) }
        }
    }
}

fun AppViewModel.playFullTrackFromSample(track: Track, list: List<Track>) {
    sampleSwitchToken.incrementAndGet()
    samplesJob?.cancel()
    samplePlayJob?.cancel()
    samplePrefetchJob?.cancel()
    sampleWatchdogJob?.cancel()
    samplesAdjacentPrefetchJob?.cancel()
    SampleStylesCarouselManager.clear()
    SampleSpeedBoostEngine.cancelPrewarm()
    SongPeakMomentEngine.publishActivePeak(null)
    sampleUserPaused = false
    sampleReturnSnapshot = null
    audioEngine.setMuted(false)
    audioEngine.webEngine.setVideoObjectFitCover(false)
    _uiState.update { it.copy(samplesFeed = null, isSampleVideoReady = false, sampleFirstFrameRendered = false) }
    playTrack(track, list, startAtMs = 0L)
    setShowNowPlaying(true)
}

fun AppViewModel.toggleSamplesMute() {
    val cur = _uiState.value.samplesFeed ?: return
    val newMuted = !cur.isMuted
    audioEngine.setMuted(newMuted)
    _uiState.update { it.copy(samplesFeed = cur.copy(isMuted = newMuted)) }
}

fun AppViewModel.closeSamplesFeed() {
    sampleSwitchToken.incrementAndGet()
    samplesJob?.cancel()
    samplePlayJob?.cancel()
    samplePrefetchJob?.cancel()
    sampleWatchdogJob?.cancel()
    samplesAdjacentPrefetchJob?.cancel()
    SampleStylesCarouselManager.clear()
    SampleSpeedBoostEngine.cancelPrewarm()
    SongPeakMomentEngine.publishActivePeak(null)
    sampleUserPaused = false
    audioEngine.setMuted(false)
    audioEngine.webEngine.setVideoObjectFitCover(false)
    audioEngine.stopImmediately()

    val snap = sampleReturnSnapshot
    sampleReturnSnapshot = null
    _uiState.update {
        it.copy(
            samplesFeed = null,
            isSampleVideoReady = false,
            sampleFirstFrameRendered = false,
            isPlaying = false
        )
    }

    if (snap != null) {
        if (snap.wasPlaying) {
            playTrack(
                track = snap.track,
                list = snap.queue,
                openVideoImmediately = snap.wasVideoMode,
                startAtMs = snap.positionMs,
                keepDjActive = snap.wasAiDjActive,
                isSamplePreview = false,
                autoPlay = true,
                restoredLyrics = snap.lyrics,
                restoredShowTranslated = snap.showTranslatedLyrics,
                restoredExtras = snap.nowPlayingExtras
            )
            if (snap.wasAiDjActive) {
                _uiState.update { it.copy(isAiDjActive = true, activeDjStyleLabel = snap.activeDjStyleLabel) }
            }
        } else {
            val idx = snap.queue.indexOfFirst { it.id == snap.track.id }.coerceAtLeast(0)
            resetPositionStabilizer(snap.track.id, snap.positionMs)
            audioEngine.updateMediaSessionMetadata(snap.track)
            audioEngine.forceRefreshMediaSessionState(playingOverride = false)
            _uiState.update {
                it.copy(
                    queue = snap.queue,
                    currentIndex = idx,
                    currentTrack = snap.track,
                    positionMs = snap.positionMs,
                    durationMs = snap.durationMs,
                    isPlaying = false,
                    isResolvingStream = false,
                    isPlayerBuffering = false,
                    isVideoMode = false,
                    isUsingWebEngine = false,
                    resolvedStreams = snap.resolvedStreams,
                    activeVideoClipId = snap.activeVideoClipId,
                    lyrics = snap.lyrics,
                    isLoadingLyrics = false,
                    showTranslatedLyrics = snap.showTranslatedLyrics,
                    nowPlayingExtras = snap.nowPlayingExtras,
                    isLoadingNowPlayingExtras = false,
                    isAiDjActive = snap.wasAiDjActive,
                    activeDjStyleLabel = snap.activeDjStyleLabel
                )
            }
            refreshAiAudioProfileForTrack(snap.track)
            syncTopMediaPill(snap.track, false, force = true)
        }
    }
}

// ---------- Direct App Deep Links (`sonify://`), YouTube Links & QR Code Handler ----------
fun AppViewModel.handleIncomingDeepLink(rawUriOrText: String) {
    val extracted = SonifyShareLinks.extractFirstLinkFromSharedText(rawUriOrText)
    if (extracted.isBlank()) return
    openSonifyCodeOrLink(extracted)
}

fun AppViewModel.openSonifyCodeOrLink(raw: String) {
    val s = _uiState.value.strings
    val trimmed = SonifyShareLinks.extractFirstLinkFromSharedText(raw).trim()
    if (trimmed.isBlank()) return

    if (trimmed.equals("sonify://liked", true)) {
        setShowCodeFor(null)
        openLikedSongsPlaylist()
        return
    }
    if (trimmed.equals("sonify://home", true)) {
        setShowCodeFor(null)
        selectTab(MainTab.HOME)
        return
    }

    val catMatch = Regex("sonify://category/([^?&#\\s]+)", RegexOption.IGNORE_CASE).find(trimmed)
    if (catMatch != null) {
        val decodedName = Uri.decode(catMatch.groupValues[1])
        val cat = browseCategories.firstOrNull {
            it.title.equals(decodedName, true) || it.titleEn.equals(decodedName, true)
        }
        setShowCodeFor(null)
        if (cat != null) {
            selectTab(MainTab.SEARCH)
            openCategoryHub(cat)
            return
        }
    }

    val chatMatch = Regex("(?:sonify\\.link/chat/|sonify://chat/|sonify:chat:)([A-Za-z0-9\\-_]{4,12})", RegexOption.IGNORE_CASE).find(trimmed)
    if (chatMatch != null) {
        val roomCode = chatMatch.groupValues[1].uppercase().replace(Regex("[^A-Z0-9]"), "")
        val friendName = SonifyShareLinks.extractQueryParam(trimmed, "name")
            ?.takeUnless { it == "אתה" || it == "You" }
            ?: s.t("חדר $roomCode", "Room $roomCode")
        setShowCodeFor(null)
        joinLiveChatRoom(roomCode, friendName)
        setShowMessagesSheet(true)
        return
    }

    if (trimmed.contains("sonify:blend:", true) || trimmed.contains("sonify://blend/", true) || trimmed.contains("/blend/", true)) {
        setShowCodeFor(null)
        createBlendFromFriendCode(trimmed)
        return
    }

    // 1. Offline Multi-Part QR Frame (`sonify://plpart/<bundleId>/<idx>/<total>/<chunk>`)
    val multiPartFrame = SonifyShareLinks.parseMultiPartQrFrame(trimmed)
    if (multiPartFrame != null) {
        val outcome = MultiPartQrAccumulator.ingestFrame(multiPartFrame)
        if (outcome.completedToken != null) {
            setShowCodeFor(null)
            importDecodedSharedPlaylistToken(outcome.completedToken)
        } else {
            _uiState.update {
                it.copy(
                    qrMultiPartProgress = outcome.scannedCount to outcome.totalParts,
                    statusMessage = s.t(
                        "נסרק חלק ${outcome.scannedCount} מתוך ${outcome.totalParts} — סרוק את הברקוד הבא!",
                        "Scanned part ${outcome.scannedCount}/${outcome.totalParts} — scan next QR!"
                    )
                )
            }
        }
        return
    }

    // 2. Unlimited Encrypted Mesh Playlist Bundle (`sonify://plbundle/<shareId>?c=...&t=...&n=...`)
    val bundlePtr = SonifyShareLinks.parsePlaylistBundleUrl(trimmed)
    if (bundlePtr != null) {
        setShowCodeFor(null)
        val countHint = if (bundlePtr.totalTracks > 0) " (${bundlePtr.totalTracks} ${s.songs})" else ""
        _uiState.update {
            it.copy(
                isBuildingAiPlaylist = true,
                statusMessage = s.t(
                    "טוען פלייליסט משותף \"${bundlePtr.name}\"$countHint...",
                    "Loading shared playlist \"${bundlePtr.name}\"$countHint..."
                )
            )
        }
        SonifyUnlimitedPlaylistRelay.fetchUnlimitedPlaylist(
            scope = viewModelScope,
            pointer = bundlePtr,
            serverBaseUrl = _uiState.value.settings.jamSyncServerUrl,
            onProgress = { done, total ->
                _uiState.update {
                    it.copy(
                        statusMessage = s.t(
                            "מוריד פלייליסט \"${bundlePtr.name}\" ($done/$total חלקים)...",
                            "Fetching \"${bundlePtr.name}\" ($done/$total chunks)..."
                        )
                    )
                }
            },
            onComplete = { token ->
                if (token == null) {
                    _uiState.update {
                        it.copy(
                            isBuildingAiPlaylist = false,
                            statusMessage = s.t(
                                "לא הצלחנו למשוך את הפלייליסט — בקש מהחבר לשתף שוב או לסרוק QR אופליין",
                                "Could not fetch shared playlist — ask friend to re-share or use Offline QR"
                            )
                        )
                    }
                } else {
                    importDecodedSharedPlaylistToken(token)
                }
            }
        )
        return
    }

    // 3. Inline Compressed or Legacy Shared Playlist (`sonify://plshare/...`)
    val sharedPl = BlendTasteCodec.decodeSharedPlaylist(trimmed)
    if (sharedPl != null) {
        setShowCodeFor(null)
        importDecodedSharedPlaylistToken(sharedPl)
        return
    }
    if (trimmed.contains("sonify://plshare/", true) || trimmed.contains("sonify:plshare:", true)) {
        setShowCodeFor(null)
        notifyStatus(s.t("קישור הפלייליסט ריק או פגום", "Shared playlist link is empty or invalid"))
        return
    }

    val jamMatch = Regex("(?:sonify\\.link/jam/|sonify://jam/|sonify:jam:)([A-Za-z0-9\\-_]{4,12})", RegexOption.IGNORE_CASE).find(trimmed)
    if (jamMatch != null) {
        val code = jamMatch.groupValues[1].uppercase().replace(Regex("[^A-Z0-9]"), "")
        val vid = SonifyShareLinks.extractQueryParam(trimmed, "v")?.takeIf { it.length == 11 }
        val sec = SonifyShareLinks.parseTimeSeconds(SonifyShareLinks.extractQueryParam(trimmed, "t"))
        setShowCodeFor(null)
        joinJamByCode(code, initialVideoId = vid, initialStartSec = sec)
        return
    }

    val ytPlaylistMatch = Regex("(?:youtube\\.com|music\\.youtube\\.com)/playlist\\?.*list=([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE).find(trimmed)
    if (ytPlaylistMatch != null) {
        val plId = ytPlaylistMatch.groupValues[1]
        setShowCodeFor(null)
        openRemotePlaylist(RemotePlaylist(plId, s.t("פלייליסט משותף", "Shared Playlist"), "YouTube Music", ""))
        return
    }

    val trackMatch = Regex("(?:sonify\\.link/track/|sonify://track/|sonify:track:|youtu\\.be/|watch\\?v=|youtube\\.com/shorts/|youtube\\.com/live/)([A-Za-z0-9_-]{11})", RegexOption.IGNORE_CASE).find(trimmed)
    if (trackMatch != null) {
        val vid = trackMatch.groupValues[1]
        val sec = SonifyShareLinks.parseTimeSeconds(
            SonifyShareLinks.extractQueryParam(trimmed, "t") ?: SonifyShareLinks.extractQueryParam(trimmed, "start")
        )
        setShowCodeFor(null)
        _uiState.update { it.copy(statusMessage = s.t("טוען שיר משותף...", "Opening shared track...")) }
        viewModelScope.launch {
            val realTrack = repo.fetchTrackMetadataById(vid)
            playTrack(realTrack, listOf(realTrack), startAtMs = sec * 1000L)
            setShowNowPlaying(true)
        }
        return
    }

    val plMatch = Regex("(?:sonify\\.link/playlist/|sonify://playlist/|sonify:playlist:)([^?&#\\s]+)", RegexOption.IGNORE_CASE).find(trimmed)
    if (plMatch != null) {
        val plId = plMatch.groupValues[1].trim()
        val localPl = _uiState.value.playlists.firstOrNull { it.id == plId || it.id.startsWith(plId) }
        setShowCodeFor(null)
        when {
            plId == "virtual_liked" -> openLikedSongsPlaylist()
            localPl != null -> openPlaylist(localPl)
            SonifyShareLinks.isRealRemotePlaylistId(plId) -> openRemotePlaylist(RemotePlaylist(plId, s.t("פלייליסט משותף", "Shared Playlist"), "OmniBeat", ""))
            else -> notifyStatus(s.t("הפלייליסט לא נמצא — בקש מהחבר לשתף שוב", "Playlist not found — ask your friend to re-share"))
        }
        return
    }

    if (trimmed.contains("open.spotify.com/", true)) {
        setShowCodeFor(null)
        importPlaylist("", trimmed)
        return
    }

    when (val parsed = SonifyLinkCodec.parse(trimmed)) {
        is ParsedSonifyLink.JamLink -> {
            setShowCodeFor(null)
            joinJamByCode(parsed.code, initialVideoId = parsed.trackId, initialStartSec = parsed.startSec)
        }
        is ParsedSonifyLink.TrackLink -> {
            setShowCodeFor(null)
            _uiState.update { it.copy(statusMessage = s.t("טוען פרטי שיר...", "Loading track info...")) }
            viewModelScope.launch {
                val realTrack = repo.fetchTrackMetadataById(parsed.videoId)
                playTrack(realTrack, listOf(realTrack), startAtMs = parsed.startSec * 1000L)
                setShowNowPlaying(true)
            }
        }
        is ParsedSonifyLink.PlaylistLink -> {
            val localPl = _uiState.value.playlists.firstOrNull { it.id.startsWith(parsed.playlistId) }
            setShowCodeFor(null)
            if (localPl != null) openPlaylist(localPl)
            else openRemotePlaylist(RemotePlaylist(parsed.playlistId, s.t("פלייליסט משותף", "Shared Playlist"), "OmniBeat", ""))
        }
        is ParsedSonifyLink.SearchQuery -> {
            if (parsed.query.isNotBlank()) {
                setShowCodeFor(null)
                selectTab(MainTab.SEARCH)
                performSearch(parsed.query)
            }
        }
    }
}

private fun AppViewModel.importDecodedSharedPlaylistToken(sharedPl: SharedPlaylistToken) {
    val s = _uiState.value.strings
    val existing = _uiState.value.playlists.firstOrNull { pl ->
        pl.name.equals(sharedPl.name, ignoreCase = true) &&
            pl.tracks.size == sharedPl.trackIds.size &&
            pl.tracks.map { it.id }.toSet() == sharedPl.trackIds.toSet()
    }
    if (existing != null) {
        _uiState.update {
            it.copy(
                isBuildingAiPlaylist = false,
                openedPlaylist = existing,
                selectedTab = MainTab.LIBRARY,
                statusMessage = s.t("נפתח הפלייליסט \"${existing.name}\"", "Opened \"${existing.name}\"")
            )
        }
        return
    }

    // Fast path: when full trackStubs (title + artist + duration) are embedded, import ANY number of songs in <50ms with 0 HTTP calls!
    val hasRichStubs = sharedPl.trackStubs.isNotEmpty() &&
        sharedPl.trackStubs.count { it.title.isNotBlank() } >= (sharedPl.trackStubs.size / 2).coerceAtLeast(1)

    if (hasRichStubs) {
        val tracks = sharedPl.trackStubs.map { it.toTrack() }
        val pl = Playlist(
            name = sharedPl.name,
            creator = "${s.t("משותף מ-", "Shared by ")}${sharedPl.creator}",
            coverUrl = tracks.firstOrNull()?.artworkUrl ?: "",
            tracks = tracks,
            isCollaborative = true,
            collaborators = listOf(effectiveJamName(), sharedPl.creator)
        )
        savePlaylists(listOf(pl) + _uiState.value.playlists)
        _uiState.update {
            it.copy(
                isBuildingAiPlaylist = false,
                openedPlaylist = pl,
                selectedTab = MainTab.LIBRARY,
                statusMessage = s.t("הפלייליסט \"${pl.name}\" נשמר (${tracks.size} שירים)!", "Saved shared playlist (${tracks.size} tracks)!")
            )
        }
        return
    }

    // Legacy ID-only token fallback: resolve metadata in safe batches of 8
    if (_uiState.value.settings.offlineMode) {
        _uiState.update {
            it.copy(
                isBuildingAiPlaylist = false,
                statusMessage = s.t("ייבוא קישור ישן דורש חיבור לאינטרנט", "Importing legacy link requires internet")
            )
        }
        return
    }

    _uiState.update {
        it.copy(
            isBuildingAiPlaylist = true,
            statusMessage = s.t("מייבא פלייליסט משותף \"${sharedPl.name}\" (${sharedPl.trackIds.size} שירים)...", "Importing \"${sharedPl.name}\" (${sharedPl.trackIds.size} songs)...")
        )
    }
    viewModelScope.launch {
        val tracks = mutableListOf<Track>()
        for (batch in sharedPl.trackIds.chunked(8)) {
            val resolvedBatch = coroutineScope {
                batch.map { id -> async(Dispatchers.IO) { runCatching { repo.fetchTrackMetadataById(id) }.getOrNull() } }.awaitAll()
            }.filterNotNull()
            tracks.addAll(resolvedBatch)
        }
        if (tracks.isEmpty()) {
            _uiState.update { it.copy(isBuildingAiPlaylist = false, statusMessage = s.t("לא הצלחנו לטעון את השירים בפלייליסט המשותף", "Could not load tracks for shared playlist")) }
            return@launch
        }
        val pl = Playlist(
            name = sharedPl.name,
            creator = "${s.t("משותף מ-", "Shared by ")}${sharedPl.creator}",
            coverUrl = tracks.firstOrNull()?.artworkUrl ?: "",
            tracks = tracks,
            isCollaborative = true,
            collaborators = listOf(effectiveJamName(), sharedPl.creator)
        )
        savePlaylists(listOf(pl) + _uiState.value.playlists)
        _uiState.update {
            it.copy(
                isBuildingAiPlaylist = false,
                openedPlaylist = pl,
                selectedTab = MainTab.LIBRARY,
                statusMessage = s.t("הפלייליסט \"${pl.name}\" נשמר (${tracks.size} שירים)!", "Saved shared playlist (${tracks.size} tracks)!")
            )
        }
    }
}

// OmniBeat — Every Sound. One Place.
