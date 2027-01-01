package com.sonify.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

internal data class SampleReturnSnapshot(
    val track: Track,
    val queue: List<Track>,
    val positionMs: Long,
    val durationMs: Long,
    val wasPlaying: Boolean,
    val wasVideoMode: Boolean,
    val wasAiDjActive: Boolean,
    val activeDjStyleLabel: String,
    val lyrics: List<LyricLine> = emptyList(),
    val showTranslatedLyrics: Boolean = false,
    val nowPlayingExtras: NowPlayingExtras? = null,
    val resolvedStreams: ResolvedStreams? = null,
    val activeVideoClipId: String? = null
)

const val REDOWNLOAD_OFFLINE_PLAYLIST_ID = "redownload_all_offline_quality"

/**
 * Shared process-level AppViewModel holder used by both MainActivity and
 * SonifyWidgetPlaybackService so pressing Play/Next/Prev on the Home-Screen Widget
 * when the app is completely closed wakes the exact same AppViewModel headlessly.
 */
internal object OmniBeatProcessAppHolder {
    val vmStore: ViewModelStore by lazy { ViewModelStore() }
    @Volatile private var initialized: Boolean = false
    @Volatile var pendingColdStartWidgetAction: String? = null

    fun isInitialized(): Boolean = initialized

    fun getOrCreateViewModel(application: Application): AppViewModel {
        val vm = ViewModelProvider(
            vmStore,
            ViewModelProvider.AndroidViewModelFactory.getInstance(application)
        )[AppViewModel::class.java]
        initialized = true
        return vm
    }
}

/**
 * Persistent store for marking Podcast & Audiobook episodes as Played / Unplayed.
 */
object PlayedEpisodesStore {
    private const val PREF_NAME = "sonify_played_episodes_v1"
    private const val KEY_IDS = "played_ids"

    private val _playedIds = MutableStateFlow<Set<String>>(emptySet())
    val playedIds: StateFlow<Set<String>> = _playedIds.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): Set<String> {
        if (loaded) return _playedIds.value
        synchronized(this) {
            if (loaded) return _playedIds.value
            val saved = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getStringSet(KEY_IDS, emptySet())
                ?.toSet()
                .orEmpty()
            _playedIds.value = saved
            loaded = true
            return saved
        }
    }

    fun isPlayed(trackId: String): Boolean = trackId in _playedIds.value

    fun markPlayed(context: Context, trackId: String) {
        if (trackId.isBlank()) return
        val cur = ensureLoaded(context)
        if (trackId in cur) return
        val next = cur + trackId
        _playedIds.value = next
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_IDS, next)
            .apply()
    }

    fun markAllPlayed(context: Context, trackIds: Collection<String>): Int {
        val clean = trackIds.filter { it.isNotBlank() }.toSet()
        if (clean.isEmpty()) return 0
        val cur = ensureLoaded(context)
        val added = clean - cur
        if (added.isEmpty()) return 0
        val next = cur + added
        _playedIds.value = next
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_IDS, next)
            .apply()
        return added.size
    }

    fun toggle(context: Context, trackId: String): Boolean {
        if (trackId.isBlank()) return false
        val cur = ensureLoaded(context)
        val nowPlayed = trackId !in cur
        val next = if (nowPlayed) cur + trackId else cur - trackId
        _playedIds.value = next
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_IDS, next)
            .apply()
        return nowPlayed
    }
}

/**
 * Persistent store for Saved / Bookmarked Albums inside the user's Library.
 */
object SavedAlbumsStore {
    private const val PREF_NAME = "sonify_saved_albums_v1"
    private const val KEY_ALBUMS = "saved_albums_json"

    private val _albums = MutableStateFlow<List<Playlist>>(emptyList())
    val albums: StateFlow<List<Playlist>> = _albums.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): List<Playlist> {
        if (loaded) return _albums.value
        synchronized(this) {
            if (loaded) return _albums.value
            val raw = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ALBUMS, "[]") ?: "[]"
            val parsed = runCatching { AppStatePersistence.decodePlaylists(raw) }.getOrDefault(emptyList())
            _albums.value = parsed
            loaded = true
            return parsed
        }
    }

    private fun albumKey(id: String, name: String, creator: String): String {
        val cleanName = name.trim().lowercase()
        val cleanCreator = creator.trim().lowercase()
        return if (cleanName.isNotBlank()) "${cleanName}__${cleanCreator}" else id.trim().lowercase()
    }

    fun isSaved(album: Playlist): Boolean {
        val key = albumKey(album.id, album.name, album.creator)
        return _albums.value.any {
            it.id == album.id || albumKey(it.id, it.name, it.creator) == key
        }
    }

    fun toggleSave(context: Context, album: Playlist): Boolean {
        val cur = ensureLoaded(context)
        val key = albumKey(album.id, album.name, album.creator)
        val existingIdx = cur.indexOfFirst {
            it.id == album.id || albumKey(it.id, it.name, it.creator) == key
        }
        val savedNow: Boolean
        val updated = if (existingIdx >= 0) {
            savedNow = false
            cur.filterIndexed { i, _ -> i != existingIdx }
        } else {
            savedNow = true
            val normalized = album.copy(
                isRemote = true,
                aiStyleTag = "ALBUM",
                coverUrl = album.coverUrl.ifBlank { album.tracks.firstOrNull()?.artworkUrl.orEmpty() }
            )
            (listOf(normalized) + cur).take(80)
        }
        _albums.value = updated
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ALBUMS, AppStatePersistence.encodePlaylists(updated))
            .apply()
        return savedNow
    }
}

data class UiState(
    val selectedTab: MainTab = MainTab.HOME,
    val showSettings: Boolean = false,
    val settingsSection: SettingsSection = SettingsSection.ROOT,
    val showNowPlaying: Boolean = false,
    val showCreateSheet: Boolean = false,
    val showDjStudioSheet: Boolean = false,
    val showDevicesSheet: Boolean = false,
    val showStatsSheet: Boolean = false,
    val showMessagesSheet: Boolean = false,
    val showHistorySheet: Boolean = false,
    val showImportSheet: Boolean = false,
    val showRecoverSheet: Boolean = false,
    val showCodeSheetFor: Pair<String, String>? = null,
    val showCodeSheetPlaylist: Playlist? = null,
    val isPreparingShareLink: Boolean = false,
    val qrMultiPartProgress: Pair<Int, Int>? = null,
    val editingCoverPlaylistId: String? = null,
    val isGeneratingCover: Boolean = false,
    val coverRefreshKey: Int = 0,
    val openedPlaylist: Playlist? = null,
    val openedArtist: ArtistPageState? = null,
    val openedArtistProfile: ArtistProfileDetails? = null,
    val openedCategoryHub: CategoryHubState? = null,
    val openedLiveEvent: LiveEventItem? = null,
    val realLiveEvents: List<LiveEventItem> = emptyList(),
    val isLoadingLiveEvents: Boolean = false,
    val liveEventsSelectedCity: String = "Tel Aviv",
    val savedLiveEventIds: Set<String> = emptySet(),
    val samplesFeed: SamplesFeedState? = null,
    val isSampleVideoReady: Boolean = false,
    val sampleFirstFrameRendered: Boolean = false,
    val isLoadingPlaylist: Boolean = false,
    val isExpandingPlaylist: Boolean = false,
    val trackForOptions: Track? = null,
    val homeFilter: HomeFilter = HomeFilter.ALL,
    val isLoadingHome: Boolean = false,
    val isLoadingMoreHome: Boolean = false,
    val isBuildingAiPlaylist: Boolean = false,
    val isTestingAiApi: Boolean = false,
    val aiTestResult: Pair<Boolean, String>? = null,
    val liveAiModels: List<String> = emptyList(),
    val isFetchingAiModels: Boolean = false,
    val aiModelsError: String? = null,
    val isAiDjActive: Boolean = false,
    val activeDjStyleLabel: String = "",
    val djVibeIndex: Int = 0,
    val searchMode: SearchMode = SearchMode.SONGS,
    val libraryFilter: LibraryFilter = LibraryFilter.ALL,
    val librarySort: LibrarySort = LibrarySort.RECENT,
    val librarySearchQuery: String = "",
    val libraryGridView: Boolean = false,
    val selectedFolderId: String? = null,
    val settings: AppSettings = AppSettings(),
    val storageRefreshKey: Int = 0,

    // AI Music Enhancement & Premium 30-Day Snooze
    val aiMusicEnhanceEnabled: Boolean = false,
    val aiMusicEnhanceMode: AiSoundEnhanceMode = AiSoundEnhanceMode.AUTO_GENRE,
    val aiMusicEnhanceStrength: Float = 0.65f,
    val activeAiSoundProfile: AiTrackSoundProfile? = null,
    val snoozedTracks: Map<String, Long> = emptyMap(),

    // Content, Recent Playlists, Persistent Podcast Progress & Community Taste Discovery
    val recentTracks: List<Track> = emptyList(),
    val artistPhotoUrls: Map<String, String> = emptyMap(),
    val recentPlaylists: List<RecentPlaylistEntry> = emptyList(),
    val podcastProgressMap: Map<String, Long> = emptyMap(),
    val communityTasteTracks: List<Track> = emptyList(),
    val communityTastePlaylists: List<RemotePlaylist> = emptyList(),
    val homeMixPlaylists: List<Playlist> = emptyList(),
    val readyYoutubePlaylists: List<RemotePlaylist> = emptyList(),
    val infiniteSections: List<HomeFeedSection> = emptyList(),
    val daylistPlaylist: Playlist? = null,
    val trendingSongs: List<Track> = emptyList(),
    val localAudioTracks: List<Track> = emptyList(),
    val searchQuery: String = "",
    val searchHistory: List<String> = emptyList(),
    val searchResults: List<Track> = emptyList(),
    val searchArtists: List<SearchArtistResult> = emptyList(),
    val searchPlaylists: List<RemotePlaylist> = emptyList(),
    val hasSearched: Boolean = false,
    val isSearching: Boolean = false,

    // Library, Playlist Smart Shuffle, Background Downloads, Podcast Comments & Live Cloudless Chat
    val likedTracks: List<Track> = emptyList(),
    val hiddenTrackIds: Set<String> = emptySet(),
    val followedArtists: Set<String> = emptySet(),
    val playlists: List<Playlist> = emptyList(),
    val smartShuffledPlaylistIds: Set<String> = emptySet(),
    val isLoadingSmartPlaylist: Boolean = false,
    val folders: List<PlaylistFolder> = emptyList(),
    val deletedPlaylists: List<DeletedPlaylistRecord> = emptyList(),
    val excludedArtistsFromTaste: Set<String> = emptySet(),
    val friends: List<FriendProfile> = emptyList(),
    val activeChatFriend: String = "כללי",
    val activeChatLiveConnected: Boolean = false,
    val chatTransportSummary: String = "",
    val chatOnlinePeersByRoom: Map<String, List<String>> = emptyMap(),
    val chatPeerActivityByRoom: Map<String, Pair<String, String>> = emptyMap(),
    val chatTypingPeerByRoom: Map<String, String> = emptyMap(),
    val unreadChatCounts: Map<String, Int> = emptyMap(),
    val chatDiagnostics: ChatTransportDiagnostics = ChatTransportDiagnostics(),
    val messages: List<ChatMessage> = emptyList(),
    val podcastComments: Map<String, List<PodcastComment>> = emptyMap(),
    val stats: ListeningStats = ListeningStats(),
    val offlineTrackIds: Set<String> = emptySet(),
    val downloadingIds: Set<String> = emptySet(),
    val downloadProgress: Map<String, Int> = emptyMap(),
    val activeBulkDownloadPlaylistId: String? = null,
    val bulkDownloadDone: Int = 0,
    val bulkDownloadTotal: Int = 0,
    val lastAppliedDownloadQuality: AudioQuality? = null,

    // Playback, Weak-Network Shield, Dynamic Video Aspect Ratio, Now Playing Extras & Lyrics
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val currentTrack: Track? = null,
    val nowPlayingExtras: NowPlayingExtras? = null,
    val isLoadingNowPlayingExtras: Boolean = false,
    val resolvedStreams: ResolvedStreams? = null,
    val activeVideoClipId: String? = null,
    val videoAspectRatio: Float = 16f / 9f,
    val isFindingVideoClip: Boolean = false,
    val isUsingWebEngine: Boolean = false,
    val isWeakNetworkActive: Boolean = false,
    val dynamicAccentColor: Long = 0xFF1F3B33,
    val isPlaying: Boolean = false,
    val isResolvingStream: Boolean = false,
    val isPlayerBuffering: Boolean = false,
    val isVideoMode: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val smartShuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val lyrics: List<LyricLine> = emptyList(),
    val isLoadingLyrics: Boolean = false,
    val showTranslatedLyrics: Boolean = false,
    val isTranslatingLyrics: Boolean = false,
    val lyricsTranslateError: String? = null,
    val lyricsFontScale: Float = 1.0f,
    val sleepMinutesLeft: Int? = null,
    val sleepEndOfTrack: Boolean = false,
    val jamState: JamState = JamState(),
    val statusMessage: String? = null
) {
    val isBusyLoading: Boolean get() = isResolvingStream || isPlayerBuffering
    val strings: AppStrings get() = AppStrings(settings.language == AppLanguage.ENGLISH)
}

class AppViewModel(application: Application) : AndroidViewModel(application) {

    internal val prefs = application.getSharedPreferences("sonify_prefs", Context.MODE_PRIVATE)
    val repo = StreamRepository(application)
    val audioEngine = AudioEngine(application)
    val jamSync = JamSyncManager()
    internal val chatSync = CloudlessChatSync()
    internal val stutterGuard = StreamStutterGuard()
    internal var networkReconnectMonitor: NetworkReconnectMonitor? = null
    @Volatile internal var hadNetworkPlaybackFailure: Boolean = false
    @Volatile internal var consecutiveAutoSkipCount: Int = 0
    @Volatile internal var userExplicitlyPausedAtMs: Long = 0L
    internal var taskSurvivalJob: Job? = null

    internal val videoStreamHttp = OkHttpClient.Builder()
        .cache(Cache(File(application.cacheDir, "video_meta_http_cache"), 5L * 1024L * 1024L))
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    internal val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    internal var retryAttemptForCurrent = 0
    internal var lastWidgetPushMs = 0L
    internal var lastWidgetTrackId = ""
    internal var lastWidgetPlaying = false
    internal var lastPillTrackId = ""
    internal var lastPillPlaying = false
    internal var lastPillLiked = false
    internal var lastStatsTickMs = 0L
    internal var lastPodProgressSaveMs = 0L
    internal var lastLongTrackResumeSaveMs = 0L
    internal var lastSessionSaveMs = 0L
    internal var continuousPlayStartMs = 0L
    internal var lastCompletedDlVersion = -1
    internal var wasBufferingPrevTick = false

    internal var searchJob: Job? = null
    internal var homeJob: Job? = null
    internal var infiniteHomeJob: Job? = null
    internal var categoryHubJob: Job? = null
    internal var liveEventsJob: Job? = null
    internal var deviceAcousticScanJob: Job? = null
    internal var prefetchJob: Job? = null
    internal var lyricsJob: Job? = null
    internal var extrasJob: Job? = null
    internal var aiEnhanceJob: Job? = null
    internal var samplesJob: Job? = null
    internal var samplePrefetchJob: Job? = null
    internal var samplePlayJob: Job? = null
    internal var sampleWatchdogJob: Job? = null
    internal var gentleFadeJob: Job? = null
    internal var gentleWakeJob: Job? = null
    internal var widgetPushJob: Job? = null
    internal var artworkExtractJob: Job? = null
    internal var lastDataUsageSampleMs = 0L
    internal var lastBedtimeCheckMs = 0L
    @Volatile internal var lastOutroTrimSkipKey: String = "" 
    internal var sampleReturnSnapshot: SampleReturnSnapshot? = null
    internal var activePlaylistContext: Playlist? = null
    internal var homeInfinitePage = 0
    internal val recentDjOpenerIds = ArrayDeque<String>()

    @Volatile internal var isApplyingRemoteJam = false
    @Volatile internal var ignoreLocalJamBroadcastUntilMs: Long = 0L
    @Volatile internal var pendingUiSeekMs: Long = -1L
    @Volatile internal var uiSeekOriginPosMs: Long = -1L
    @Volatile internal var uiSeekLockUntilMs: Long = 0L
    @Volatile internal var sampleUserPaused: Boolean = false
    @Volatile internal var activeSampleHookStartMs: Long = 0L
    @Volatile internal var lastSampleLoopTriggerMs: Long = 0L

    @Volatile internal var lastStableTrackId: String = ""
    @Volatile internal var lastStablePosMs: Long = 0L
    @Volatile internal var trackStartedWallMs: Long = 0L
    @Volatile internal var lastLyricsTrackId: String = ""
    @Volatile internal var lastLyricsDurationUsedMs: Long = 0L
    @Volatile internal var midSongLyricsResyncAttemptedForTrackId: String = ""
    @Volatile internal var midSongEmptyRetryAttemptedForTrackId: String = ""
    @Volatile internal var hasTrackPlaybackBegun: Boolean = false
    @Volatile internal var pendingJumpPosMs: Long = -1L
    @Volatile internal var pendingJumpConfirmCount: Int = 0

    internal val offlineCatalog = ConcurrentHashMap<String, Track>()
    internal val officialVideoCache = ConcurrentHashMap<String, String>()
    internal val resolvedStreamCache = ConcurrentHashMap<String, Pair<ResolvedStreams, Long>>()
    internal val resolvedVideoCache = ConcurrentHashMap<String, Pair<ResolvedStreams, Long>>()
    internal val webFallbackTrackIds = ConcurrentHashMap.newKeySet<String>()
    internal val translatedLyricsCache = ConcurrentHashMap<String, List<LyricLine>>()
    internal val nowPlayingExtrasCache = ConcurrentHashMap<String, NowPlayingExtras>()
    internal val categoryHubCache = ConcurrentHashMap<String, CategoryHubState>()
    internal val pendingArtistPhotoKeys = ConcurrentHashMap.newKeySet<String>()
    private val failedArtistPhotoKeys = ConcurrentHashMap<String, Long>()
    internal val liveEventsCache = ConcurrentHashMap<String, List<LiveEventItem>>()

    val browseCategories = listOf(
        BrowseCategory("מוזיקה", "Music", "להיטים מובילים", 0xFFE8115B, "תוכן וגילוי", "Content & Discovery"),
        BrowseCategory("פודקאסטים", "Podcasts", "פודקאסט ישראלי", 0xFF006450, "תוכן וגילוי", "Content & Discovery", SearchMode.PODCASTS),
        BrowseCategory("אירועים חיים", "Live Events", "live concert performance", 0xFF8D67AB, "תוכן וגילוי", "Content & Discovery"),
        BrowseCategory("ספרי אודיו", "Audiobooks", "ספר שמע מלא בעברית", 0xFF1E3264, "תוכן וגילוי", "Content & Discovery", SearchMode.AUDIOBOOKS),
        BrowseCategory("במיוחד בשבילכם", "Made For You", "top personalized hits", 0xFF7B5EA7, "תוכן וגילוי", "Content & Discovery"),
        BrowseCategory("מה חדש?", "What's New?", "new music friday 2026", 0xFF537A16, "תוכן וגילוי", "Content & Discovery"),
        BrowseCategory("ריליסים שצפויים בקרוב", "Upcoming Releases", "new music releases 2026", 0xFF1E5E4B, "תוכן וגילוי", "Content & Discovery"),
        BrowseCategory("מצעדים", "Charts", "top charts global hits", 0xFF8C67AC, "תוכן וגילוי", "Content & Discovery"),
        BrowseCategory("קומדיה", "Comedy", "פודקאסט קומדיה ישראלי", 0xFFA6268B, "תוכן וגילוי", "Content & Discovery", SearchMode.PODCASTS),
        BrowseCategory("ממים", "Memes", "memes soundboard", 0xFFFF5722, "תוכן וגילוי", "Content & Discovery"),
        BrowseCategory("דוקומנטרי", "Documentary", "פודקאסט ישראלי דוקומנטרי פשע אמיתי", 0xFF7D4B32, "תוכן וגילוי", "Content & Discovery", SearchMode.PODCASTS),
        BrowseCategory("לימודי", "Educational", "פודקאסט ישראלי מדע היסטוריה ידע", 0xFF3E7B8C, "תוכן וגילוי", "Content & Discovery", SearchMode.PODCASTS),
        BrowseCategory("מוזיקה ישראלית", "Israeli", "מוזיקה ישראלית חדשה", 0xFF0D73EC, "תוכן וגילוי", "Content & Discovery"),
        BrowseCategory("משחקים", "Games", "games", 0xFF6366F1, "תוכן וגילוי", "Content & Discovery"),

        BrowseCategory("פופ", "Pop", "pop hits", 0xFF477D95, "ז'אנרים", "Genres"),
        BrowseCategory("היפ-הופ", "Hip-Hop", "hip hop rap", 0xFF4B7F9E, "ז'אנרים", "Genres"),
        BrowseCategory("רוק", "Rock", "rock classics", 0xFF006450, "ז'אנרים", "Genres"),
        BrowseCategory("לטיני", "Latin", "latin reggaeton hits", 0xFF0D73EC, "ז'אנרים", "Genres"),
        BrowseCategory("דאנס / אלקטרוני", "Dance / Electronic", "electronic dance edm", 0xFF0D73EC, "ז'אנרים", "Genres"),
        BrowseCategory("R&B", "R&B", "r&b hits", 0xFFDC148C, "ז'אנרים", "Genres"),
        BrowseCategory("אינדי", "Indie", "indie alternative", 0xFF608108, "ז'אנרים", "Genres"),
        BrowseCategory("קאנטרי", "Country", "country hits", 0xFFD84000, "ז'אנרים", "Genres"),
        BrowseCategory("מטאל", "Metal", "heavy metal rock", 0xFF477D95, "ז'אנרים", "Genres"),
        BrowseCategory("ג'אז", "Jazz", "jazz classics", 0xFF477D95, "ז'אנרים", "Genres"),
        BrowseCategory("קלאסי", "Classical", "classical orchestra", 0xFF7D4B32, "ז'אנרים", "Genres"),
        BrowseCategory("פולק ואקוסטי", "Folk & Acoustic", "acoustic folk", 0xFFBC5900, "ז'אנרים", "Genres"),
        BrowseCategory("נשמה (Soul)", "Soul", "soul music classics", 0xFFDC148C, "ז'אנרים", "Genres"),
        BrowseCategory("בלוז", "Blues", "blues guitar", 0xFF1E3264, "ז'אנרים", "Genres"),
        BrowseCategory("רגאיי", "Reggae", "reggae bob marley", 0xFF006450, "ז'אנרים", "Genres"),
        BrowseCategory("K-Pop", "K-Pop", "kpop hits", 0xFFE8115B, "ז'אנרים", "Genres"),
        BrowseCategory("אפרוביטס", "Afrobeats", "afrobeats hits", 0xFFB02897, "ז'אנרים", "Genres"),

        BrowseCategory("מוזיקה לכושר", "Workout", "gym workout high energy", 0xFF6B162C, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("גיימינג", "Gaming", "gaming soundtrack phonk", 0xFFE8115B, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("אנימה", "Anime", "anime opening ost", 0xFFE91429, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("התמקדות ולימודים", "Focus", "focus study beats", 0xFF503750, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("שינה", "Sleep", "sleep ambient calm", 0xFF1E3264, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("צ'יל", "Chill", "chill vibes lofi", 0xFFD84000, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("מסיבה", "Party", "party club hits", 0xFFAF2896, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("נסיעה", "Commute", "driving road trip songs", 0xFF2D46B9, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("בישול ואוכל", "Cooking", "cooking dinner jazz pop", 0xFFBA5D07, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("בריאות ורוגע", "Wellness", "wellness meditation calm", 0xFF006450, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("אהבה ורומנטיקה", "Romance", "romantic love songs", 0xFF8C1932, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("ילדים ומשפחה", "Kids & Family", "kids family songs", 0xFF8D67AB, "מצב רוח ופעילות", "Mood & Activity"),
        BrowseCategory("טלוויזיה וסרטים", "TV & Movies", "movie soundtrack theme", 0xFFAF2896, "מצב רוח ופעילות", "Mood & Activity")
    )

    init {
        LowEndDeviceTurboBooster.initOnAppStart(getApplication())
        PlaybackDiskManager.warmUpIndexAsync(getApplication())
        InnerTubeTurboStreamEngine.warmUpConnectionsAsync()
        repo.refreshVerifiedBackupServersAsync()
        SonifyAudioLabStore.ensureLoaded(getApplication())
        SonifyStabilityStore.ensureLoaded(getApplication())
        PersonalTasteAiEngine.ensureLoaded(getApplication())
        DeviceAcousticScannerStore.ensureLoaded(getApplication())
        JewishHolidayCalendarEngine.resolveActiveHolidayNow(getApplication())
        JewishHolidayCalendarEngine.syncFromHebcalAsync(getApplication())
        SonifyAndroidAutoStore.ensureLoaded(getApplication())
        SpotifyPremiumExtrasStore.ensureLoaded(getApplication())
        SonifyPlusExperiencesStore.ensureLoaded(getApplication())
        SonifyUsabilityStore.ensureLoaded(getApplication())
        SonifyDailyToolsStore.ensureLoaded(getApplication())
        SonifyDailyGoalTracker.ensureLoaded(getApplication())
        PinnedQuickTracksStore.ensureLoaded(getApplication())
        SonifySmartExtrasStore.ensureLoaded(getApplication())
        PlayedEpisodesStore.ensureLoaded(getApplication())
        SavedAlbumsStore.ensureLoaded(getApplication())
        SonifyUnlimitedPlaylistRelay.attachAppContext(getApplication())
        ensureSocialClientId()
        SonifyCarRuntimeBridge.attach(this)
        WorkoutPlayerController.attachViewModel(this)
        ComedyClubController.attachViewModel(this)
        MemesHubController.attachViewModel(this)
        OfflineDownloadCoordinator.bindRepository(repo)
        loadSavedState()
        val initSt = _uiState.value
        if (!initSt.settings.offlineMode && VerifiedStreamingServersStore.ensureLoaded(getApplication()).youtubeStreamOnly) {
            val seedId = initSt.recentTracks.firstOrNull { it.source == StreamSource.YOUTUBE && it.id.length == 11 }?.id
                ?: initSt.likedTracks.firstOrNull { it.source == StreamSource.YOUTUBE && it.id.length == 11 }?.id
                ?: "jfKfPfyJRdk"
            audioEngine.webEngine.prewarmForInstantStream(seedId)
        }
        val startupTab = SonifyUsabilityStore.resolveStartupTab(getApplication())
        if (startupTab != MainTab.HOME) {
            _uiState.update { it.copy(selectedTab = startupTab) }
        }
        SonifyAppShortcuts.publishDynamicShortcuts(getApplication(), _uiState.value)
        SonifyAppNavigationRouter.consumePendingIfAny(this)
        AppAutoUpdaterEngine.startPeriodicChecks(getApplication(), this)
        SonifyNotificationsEngine.startPeriodicMonitoring(getApplication(), this)
        networkReconnectMonitor = NetworkReconnectMonitor(getApplication()) {
            viewModelScope.launch(Dispatchers.Main) {
                val stab = SonifyStabilityStore.ensureLoaded(getApplication())
                val stNow = _uiState.value
                if (stab.autoRecoverOnNetworkReturn &&
                    hadNetworkPlaybackFailure &&
                    !stNow.settings.offlineMode &&
                    stNow.currentTrack != null &&
                    stNow.currentTrack.source == StreamSource.YOUTUBE &&
                    stNow.samplesFeed == null &&
                    !stNow.isPlaying
                ) {
                    hadNetworkPlaybackFailure = false
                    SonifyStabilityEventLog.record("NET_RECOVER", "Auto-resumed ${stNow.currentTrack.title} after reconnect", countsAsHeal = true)
                    forceReloadCurrentStreamAtPosition(silent = false)
                }
            }
        }.also { it.start() }
        viewModelScope.launch(Dispatchers.IO) {
            val turbo = LowEndDeviceTurboBooster.ensureLoaded(getApplication())
            if (!turbo.skipStartupYtDlpPrewarm) {
                delay(15_000L)
                runCatching { repo.prewarmYtDlp() }
            }
        }

        viewModelScope.launch {
            OfflineDownloadCoordinator.state.collect { dl ->
                val versionChanged = dl.completedVersion != lastCompletedDlVersion
                if (versionChanged) lastCompletedDlVersion = dl.completedVersion
                val msg = dl.lastMessage
                if (msg != null) OfflineDownloadCoordinator.clearLastMessage()

                _uiState.update { cur ->
                    val newOffIds = if (versionChanged) repo.getOfflineTrackIds() else cur.offlineTrackIds
                    val refreshedOpen = if (versionChanged && cur.openedPlaylist?.id == "virtual_offline") {
                        cur.openedPlaylist.copy(tracks = collectAllOfflineTracks(cur.copy(offlineTrackIds = newOffIds)))
                    } else cur.openedPlaylist
                    cur.copy(
                        downloadingIds = dl.downloadingIds,
                        downloadProgress = dl.downloadProgress,
                        activeBulkDownloadPlaylistId = dl.activeBulkPlaylistId,
                        bulkDownloadDone = dl.bulkDone,
                        bulkDownloadTotal = dl.bulkTotal,
                        offlineTrackIds = newOffIds,
                        openedPlaylist = refreshedOpen,
                        storageRefreshKey = if (versionChanged) cur.storageRefreshKey + 1 else cur.storageRefreshKey,
                        statusMessage = msg ?: cur.statusMessage
                    )
                }
            }
        }

        HomeFeedCacheManager.ensureLoaded(getApplication())
        AmbientSoundscapeEngine.bindRepository(repo)
        AmbientSoundscapeEngine.ensureLoaded(getApplication())
        AmbientSoundscapeEngine.setOfflineMode(_uiState.value.settings.offlineMode)

        WidgetActionBridge.onPrev = { handleWidgetCommand(SonifyWidget.ACTION_PREV, isColdStart = false) }
        WidgetActionBridge.onPlayPause = { handleWidgetCommand(SonifyWidget.ACTION_PLAY_PAUSE, isColdStart = false) }
        WidgetActionBridge.onNext = { handleWidgetCommand(SonifyWidget.ACTION_NEXT, isColdStart = false) }
        WidgetActionBridge.onLike = { handleWidgetCommand(SonifyWidget.ACTION_LIKE, isColdStart = false) }

        audioEngine.onFirstVideoFrameRendered = { _uiState.update { it.copy(sampleFirstFrameRendered = true) } }
        audioEngine.onVideoSizeChanged = { width, height ->
            if (width > 0 && height > 0) {
                val ratio = (width.toFloat() / height.toFloat()).coerceIn(0.56f, 2.40f)
                if (abs(_uiState.value.videoAspectRatio - ratio) > 0.02f) {
                    _uiState.update { it.copy(videoAspectRatio = ratio) }
                }
            }
        }

        audioEngine.onMediaPlay = { setPlayingExplicit(true) }
        audioEngine.onMediaPause = { setPlayingExplicit(false) }
        audioEngine.onMediaPlayPause = { togglePlayPause() }
        audioEngine.onMediaNext = { skipNext() }
        audioEngine.onMediaPrevious = { skipPrevious() }
        audioEngine.onMediaSeekTo = { pos -> seekTo(pos) }
        audioEngine.onPlayingStateChanged = { playing ->
            if (playing) {
                consecutiveAutoSkipCount = 0
                hadNetworkPlaybackFailure = false
                val stCur = _uiState.value
                val labCur = SonifyAudioLabStore.ensureLoaded(getApplication())
                if (abs(labCur.pitchSemitones) >= 0.05f) {
                    SonifyPitchEngine.applyLivePitch(
                        audioEngine = audioEngine,
                        speed = stCur.settings.playbackSpeed,
                        pitchMultiplier = labCur.pitchMultiplier,
                        isWebEngine = stCur.isUsingWebEngine
                    )
                }
            }
            val st = _uiState.value
            val trk = st.currentTrack
            AmbientSoundscapeEngine.onMainMusicPlaybackChanged(playing)
            _uiState.update { it.copy(isPlaying = playing) }
            if (trk != null && st.samplesFeed == null) {
                if (!playing && trk.isPodcastOrAudiobook && st.positionMs > 0L) {
                    savePodcastProgress(trk.id, st.positionMs, forceDisk = true)
                }
                syncTopMediaPill(trk, playing, force = true)
                audioEngine.updateMediaSessionQueue(st.queue, st.strings.t("תור ההשמעה", "Up Next"))
                CompanionAppsBridge.emitExternalAppBroadcasts(getApplication(), trk, playing, st.positionMs, st.durationMs.coerceAtLeast(trk.durationMs))
                val isLiked = st.likedTracks.any { it.id == trk.id }
                val dur = st.durationMs.coerceAtLeast(trk.durationMs)
                val permille = if (dur > 0) ((st.positionMs * 1000L) / dur).toInt() else 0
                lastWidgetTrackId = trk.id
                lastWidgetPlaying = playing
                lastWidgetPushMs = System.currentTimeMillis()
                pushWidgetAsync(trk.title, trk.artist, trk.artworkUrl, playing, isLiked, permille)
                if (playing && !OmniBeatDynamicAppIcon.isAppCurrentlyInForeground()) {
                    SonifyWidgetPlaybackService.ensureKeepAliveStarted(getApplication(), trk.title, trk.artist)
                }
            }
        }

        MediaPillBridge.onPlay = { viewModelScope.launch { setPlayingExplicit(true) } }
        MediaPillBridge.onPause = {
            if (!SonifyWidgetPlaybackService.isWithinTaskRemovedProtectionWindow()) {
                viewModelScope.launch { setPlayingExplicit(false) }
            }
        }
        MediaPillBridge.onPlayPause = { viewModelScope.launch { togglePlayPause() } }
        MediaPillBridge.onNext = { viewModelScope.launch { skipNext() } }
        MediaPillBridge.onPrevious = { viewModelScope.launch { skipPrevious() } }
        MediaPillBridge.onToggleLike = { viewModelScope.launch { _uiState.value.currentTrack?.let { toggleLike(it) } } }
        MediaPillBridge.onBitmapReady = { bmp ->
            val stNow = _uiState.value
            val trk = stNow.currentTrack
            if (trk != null && stNow.samplesFeed == null && !bmp.isRecycled) {
                audioEngine.updateMediaSessionArtwork(trk, bmp)
                val app = getApplication<Application>()
                WidgetActionBridge.setArtworkBitmap(trk.artworkUrl, bmp, app, trackId = trk.id)
                val isLiked = stNow.likedTracks.any { it.id == trk.id }
                val activePlaying = stNow.isPlaying || audioEngine.isPlaybackDesired() || stNow.isResolvingStream
                pushWidgetAsync(trk.title, trk.artist, trk.artworkUrl, activePlaying, isLiked, 0)
            }
        }

        audioEngine.onProgressUpdate = { rawPos, dur, playing, buffering ->
            val prevState = _uiState.value
            val track = prevState.currentTrack
            val effectiveDur = if (dur > 0) dur else track?.durationMs ?: 0L
            val now = System.currentTimeMillis()

            // Auto-recover silently if a throttled stream genuinely stalls 3+ times — NEVER interrupt high-quality/Lossless
            // initial buffering during the first seconds or when buffer already has >= 1.5s ahead!
            if (buffering && !wasBufferingPrevTick && hasTrackPlaybackBegun && !prevState.isUsingWebEngine &&
                prevState.samplesFeed == null && track != null && track.source == StreamSource.YOUTUBE && !prevState.settings.offlineMode
            ) {
                val isHighQualityStream = prevState.resolvedStreams?.let { it.isVerifiedLosslessStream() || it.isVerified320KbpsStream() } == true
                val startupGraceMs = if (isHighQualityStream) 14_000L else 6_000L
                val pastGrace = (now - trackStartedWallMs) >= startupGraceMs
                if (pastGrace && audioEngine.getBufferedAheadMs() < 1_500L && stutterGuard.recordBufferStallAndShouldRecover(now)) {
                    handleStreamStutterRecovery()
                }
            }
            wasBufferingPrevTick = buffering

            val seekGuardedPos = if (pendingUiSeekMs >= 0L && now < uiSeekLockUntilMs) {
                val arrived = abs(rawPos - pendingUiSeekMs) <= 450L &&
                    (uiSeekOriginPosMs < 0L || abs(pendingUiSeekMs - uiSeekOriginPosMs) <= 450L || abs(rawPos - uiSeekOriginPosMs) > 250L)
                if (arrived) {
                    pendingUiSeekMs = -1L
                    uiSeekOriginPosMs = -1L
                    rawPos
                } else pendingUiSeekMs
            } else {
                pendingUiSeekMs = -1L
                uiSeekOriginPosMs = -1L
                rawPos
            }

            val pos = stabilizePlaybackPosition(
                trackId = track?.id.orEmpty(),
                candidatePosMs = seekGuardedPos,
                durationMs = effectiveDur,
                playing = playing,
                buffering = buffering,
                nowWallMs = now
            )

            // Inactivity Continuous-Playback Auto-Pause Guard (optional battery & data saver)
            val inactivityMin = SonifySmartExtrasStore.ensureLoaded(getApplication()).inactivityAutoPauseMinutes
            if (playing && !buffering && inactivityMin > 0 && prevState.samplesFeed == null) {
                if (continuousPlayStartMs == 0L) continuousPlayStartMs = now
                if ((now - continuousPlayStartMs) >= inactivityMin * 60_000L) {
                    continuousPlayStartMs = 0L
                    viewModelScope.launch { setPlayingExplicit(false) }
                    notifyStatus(prevState.strings.t("ההשמעה הושהתה אוטומטית אחרי $inactivityMin דק' לשמירת סוללה", "Auto-paused after ${inactivityMin}m to save battery"))
                }
            } else if (!playing) {
                continuousPlayStartMs = 0L
            }

            // Live Data Usage sampling (every 10s) + automatic Cellular Budget Data Saver guard
            if ((now - lastDataUsageSampleMs) >= 10_000L) {
                lastDataUsageSampleMs = now
                val onWifiNow = repo.isOnWifi()
                val crossedBudget = LiveDataUsageStore.sampleNow(getApplication(), onWifiNow)
                if (crossedBudget) {
                    val snap = LiveDataUsageStore.snapshot.value
                    if (snap.autoEnableDataSaverAtLimit && !prevState.settings.dataSaver) {
                        updateSettings(prevState.settings.copy(dataSaver = true))
                        notifyStatus(
                            prevState.strings.t(
                                "הגעת לתקרת הסלולר החודשית (${snap.monthlyCellularLimitMb}MB) • חיסכון נתונים הופעל אוטומטית",
                                "Monthly cellular budget reached (${snap.monthlyCellularLimitMb}MB) • Data Saver enabled automatically"
                            )
                        )
                    } else {
                        notifyStatus(
                            prevState.strings.t(
                                "התראת גלישה: הגעת לתקרת הסלולר החודשית (${snap.monthlyCellularLimitMb}MB)",
                                "Data alert: reached monthly cellular budget (${snap.monthlyCellularLimitMb}MB)"
                            )
                        )
                    }
                }
            }

            // Automatic In-Stream Ad & Sponsor Auto-Skip (blocks mid-roll/pre-roll sponsor ads in playlists)
            if (VerifiedStreamingServersStore.prefs.value.enableSponsorBlockAdShield && track != null && playing && !buffering && prevState.samplesFeed == null && hasTrackPlaybackBegun && track.source == StreamSource.YOUTUBE) {
                PlaylistAdSkipShield.checkAdSkipTargetMs(track.id, pos, effectiveDur)?.let { skipTargetMs ->
                    seekTo(skipTargetMs)
                    notifyStatus(
                        prevState.strings.t(
                            "דולגה פרסומת / חסות מובנית",
                            "Skipped embedded ad / sponsor"
                        )
                    )
                }
            }

            // Per-Track Custom Outro Auto-Trim: smoothly advance when reaching custom endMs
            if (track != null && playing && !buffering && prevState.samplesFeed == null && hasTrackPlaybackBegun) {
                val trimEnd = TrackTrimStore.getTrim(track.id)?.endMs ?: 0L
                if (trimEnd > 2_000L && pos >= trimEnd) {
                    val skipKey = "${track.id}_${prevState.currentIndex}"
                    if (lastOutroTrimSkipKey != skipKey) {
                        lastOutroTrimSkipKey = skipKey
                        handleTrackEnded()
                    }
                }
            }

            // Nightly Bedtime Auto-Stop check (every 15s while playing)
            if (playing && prevState.samplesFeed == null && (now - lastBedtimeCheckMs) >= 15_000L) {
                lastBedtimeCheckMs = now
                if (BedtimeFadeOutStore.shouldTriggerBedtimeNow(getApplication())) {
                    startGentleFadeOutNow()
                }
            }

            // Real active-listening taste tracking: credits play count & recentTracks ONLY after genuine listening (never on quick skips!)
            if (track != null && !track.isPodcastOrAudiobook && prevState.samplesFeed == null) {
                val justQualified = PersonalTasteAiEngine.onPlaybackTick(
                    context = getApplication(),
                    trackId = track.id,
                    durationMs = effectiveDur,
                    isPlaying = playing,
                    isBuffering = buffering,
                    nowWallMs = now
                )
                if (justQualified) {
                    commitQualifiedTrackListen(track)
                }
            }

            if (track != null && track.isPodcastOrAudiobook && prevState.samplesFeed == null && pos > 0L) {
                if (effectiveDur > 60_000L && pos >= (effectiveDur * 95L) / 100L) {
                    PlayedEpisodesStore.markPlayed(getApplication(), track.id)
                    if (SpotifyPremiumExtrasStore.ensureLoaded(getApplication()).autoClearFinishedPodcastProgress) {
                        clearPodcastProgressForTrack(track.id)
                    }
                } else if ((now - lastPodProgressSaveMs) >= 4_000L) {
                    lastPodProgressSaveMs = now
                    savePodcastProgress(track.id, pos, forceDisk = true)
                }
            } else if (track != null && !track.isPodcastOrAudiobook && prevState.samplesFeed == null && !prevState.settings.privateSession && pos > 12_000L && (now - lastLongTrackResumeSaveMs) >= 6_000L) {
                lastLongTrackResumeSaveMs = now
                LongTrackResumeStore.saveProgressIfEligible(getApplication(), track, pos, effectiveDur)
            }

            if (track != null && prevState.samplesFeed == null && !prevState.settings.privateSession &&
                prevState.queue.isNotEmpty() && prevState.currentIndex in prevState.queue.indices &&
                (now - lastSessionSaveMs) >= 5_000L
            ) {
                lastSessionSaveMs = now
                SessionRestoreStore.saveSession(
                    context = getApplication(),
                    queue = prevState.queue,
                    currentIndex = prevState.currentIndex,
                    positionMs = pos,
                    shuffleEnabled = prevState.shuffleEnabled,
                    repeatMode = prevState.repeatMode
                )
            }

            // Mid-song live lyrics catch-up & duration re-sync while the song is ALREADY playing!
            if (track != null && !track.isPodcastOrAudiobook && prevState.samplesFeed == null &&
                playing && !buffering && effectiveDur > 15_000L && !prevState.isLoadingLyrics
            ) {
                val durChangedEnough = track.id == lastLyricsTrackId &&
                    prevState.lyrics.isNotEmpty() &&
                    midSongLyricsResyncAttemptedForTrackId != track.id &&
                    (lastLyricsDurationUsedMs <= 0L || abs(effectiveDur - lastLyricsDurationUsedMs) >= 2_500L)
                if (durChangedEnough) {
                    midSongLyricsResyncAttemptedForTrackId = track.id
                    resyncLyricsMidPlayback(track, effectiveDur)
                } else if (prevState.lyrics.isEmpty() && !prevState.settings.offlineMode &&
                    track.source != StreamSource.LOCAL && pos >= 1_500L &&
                    midSongEmptyRetryAttemptedForTrackId != track.id
                ) {
                    midSongEmptyRetryAttemptedForTrackId = track.id
                    resyncLyricsMidPlayback(track, effectiveDur)
                }
            }

            AbLoopManager.clearIfTrackChanged(track?.id)
            if (prevState.samplesFeed == null && track != null && playing && !buffering) {
                AbLoopManager.checkShouldLoopBack(track.id, pos, now)?.let { loopStartA ->
                    resetPositionStabilizer(track.id, loopStartA)
                    audioEngine.seekTo(loopStartA)
                }
            }

            if (prevState.samplesFeed != null && track != null && playing && !buffering && !sampleUserPaused) {
                val loopEndMs = activeSampleHookStartMs + 22_000L
                if (pos >= loopEndMs && (now - lastSampleLoopTriggerMs) > 2_000L) {
                    lastSampleLoopTriggerMs = now
                    val safeLoopStart = if (effectiveDur > 20_000L && activeSampleHookStartMs < effectiveDur - 12_000L) {
                        activeSampleHookStartMs
                    } else 0L
                    resetPositionStabilizer(track.id, safeLoopStart)
                    audioEngine.seekTo(safeLoopStart)
                }
            }

            if (track != null && prevState.samplesFeed == null) {
                val isLiked = prevState.likedTracks.any { it.id == track.id }
                if (track.id != lastWidgetTrackId || playing != lastWidgetPlaying || now - lastWidgetPushMs >= 5000L) {
                    lastWidgetTrackId = track.id
                    lastWidgetPlaying = playing
                    lastWidgetPushMs = now
                    val permille = if (effectiveDur > 0) ((pos * 1000L) / effectiveDur).toInt() else 0
                    pushWidgetAsync(track.title, track.artist, track.artworkUrl, playing, isLiked, permille)
                }
                if (prevState.settings.enableTopMediaPill &&
                    (track.id != lastPillTrackId || playing != lastPillPlaying || isLiked != lastPillLiked)
                ) {
                    syncTopMediaPill(track, playing, force = false)
                }
            }

            _uiState.update { state ->
                val updatedStats = if (playing && !buffering && state.samplesFeed == null && !state.settings.privateSession && now - lastStatsTickMs >= 5000L) {
                    lastStatsTickMs = now
                    SpotifyPremiumExtrasStore.recordListeningTick(getApplication(), 5000L, isAudiobook = track?.isAudiobook == true)
                    when (SonifyDailyGoalTracker.recordListeningTick(getApplication(), 5000L)) {
                        DailyWellbeingMilestone.GOAL_REACHED -> {
                            val dPrefs = SonifyDailyToolsStore.ensureLoaded(getApplication())
                            notifyStatus(state.strings.t("כל הכבוד! השגת את יעד ההאזנה היומי (${dPrefs.dailyGoalMinutes} דק')!", "Goal reached! Daily listening goal (${dPrefs.dailyGoalMinutes}m) completed!"))
                        }
                        DailyWellbeingMilestone.LIMIT_REACHED -> {
                            val dPrefs = SonifyDailyToolsStore.ensureLoaded(getApplication())
                            if (dPrefs.wellbeingAutoPauseOnLimit) {
                                viewModelScope.launch { setPlayingExplicit(false) }
                            }
                            notifyStatus(state.strings.t("הגעת למגבלת ההאזנה היומית (${dPrefs.wellbeingLimitMinutes} דק')", "Daily listening limit (${dPrefs.wellbeingLimitMinutes}m) reached"))
                        }
                        null -> Unit
                    }
                    state.stats.copy(totalListeningMs = state.stats.totalListeningMs + 5000L).also { AppStatePersistence.saveStats(prefs, it) }
                } else state.stats

                state.copy(
                    positionMs = pos,
                    durationMs = effectiveDur,
                    isPlaying = playing,
                    isPlayerBuffering = buffering,
                    stats = updatedStats
                )
            }
        }
        audioEngine.onTrackEnded = { handleTrackEnded() }
        audioEngine.onSleepEndOfTrackTriggered = {
            AmbientSoundscapeEngine.onMainSleepTimerFinished()
            _uiState.update {
                it.copy(
                    sleepEndOfTrack = false,
                    isPlaying = false,
                    statusMessage = it.strings.t("טיימר השינה עצר את ההשמעה בסיום השיר", "Sleep timer stopped playback at end of track")
                )
            }
        }
        audioEngine.onPlaybackError = { code -> handlePlaybackError(code) }
        // Auto-load saved audio tuning whenever the user switches to a named Bluetooth device / speaker / DAC
        viewModelScope.launch {
            var lastOutputKey = ""
            var prevOutputType: DetectedAudioOutputType? = null
            audioEngine.adaptiveAudioState.collect { adaptive ->
                val key = "${adaptive.detectedType.name}|${adaptive.deviceName.trim()}"
                if (key == lastOutputKey) return@collect
                val previousType = prevOutputType
                prevOutputType = adaptive.detectedType
                lastOutputKey = key
                // Auto-Resume on Bluetooth / Wired Headphones / Car Audio connect (when user enabled it!)
                val labCfg = SonifyAudioLabStore.ensureLoaded(getApplication())
                val stabCfg = SonifyStabilityStore.ensureLoaded(getApplication())
                val switchedFromSpeakerToExternal = previousType == DetectedAudioOutputType.PHONE_SPEAKER &&
                    adaptive.detectedType != DetectedAudioOutputType.PHONE_SPEAKER
                val switchedFromExternalToSpeaker = previousType != null &&
                    previousType != DetectedAudioOutputType.PHONE_SPEAKER &&
                    adaptive.detectedType == DetectedAudioOutputType.PHONE_SPEAKER

                // Per-Device Volume Memory: save old output's volume & restore new output's volume
                if (previousType != null && stabCfg.perDeviceVolumeMemoryEnabled) {
                    SonifyStabilityStore.saveVolumeForOutput(getApplication(), previousType, audioEngine.getSystemVolumeFraction())
                    SonifyStabilityStore.loadVolumeForOutput(getApplication(), adaptive.detectedType)?.let { savedVol ->
                        audioEngine.setSystemVolumeFraction(savedVol)
                    }
                }

                val ultraCfg = SonifyPlusExperiencesStore.ensureLoaded(getApplication())
                if (adaptive.detectedType != DetectedAudioOutputType.PHONE_SPEAKER && ultraCfg.safeHearingLimiterEnabled) {
                    val didCapHeadphone = audioEngine.applySpeakerSafeVolumeCapIfNeeded(ultraCfg.safeHearingMaxVolumePct)
                    if (didCapHeadphone) {
                        val stSafe = _uiState.value
                        notifyStatus(stSafe.strings.t("הגנת שמיעה פעילה • ווליום אוזניות הוגבל ל-${ultraCfg.safeHearingMaxVolumePct}%", "Safe Hearing ON • Headphone volume capped at ${ultraCfg.safeHearingMaxVolumePct}%"))
                    }
                }
                if (switchedFromSpeakerToExternal && labCfg.autoResumeOnBluetoothConnect) {
                    val stNow = _uiState.value
                    if (stNow.currentTrack != null && !stNow.isPlaying && !stNow.isResolvingStream && stNow.samplesFeed == null) {
                        setPlayingExplicit(true)
                        SonifyStabilityEventLog.record("BT_CONNECT", "Auto-resumed on ${adaptive.deviceName}")
                        notifyStatus(stNow.strings.t("המשיך ניגון אוטומטית ב-${adaptive.deviceName}", "Auto-resumed on ${adaptive.deviceName}"))
                    }
                } else if (switchedFromExternalToSpeaker) {
                    val stNow = _uiState.value
                    var cappedMsg = ""
                    if (stabCfg.speakerSafeVolumeGuardEnabled) {
                        val didCap = audioEngine.applySpeakerSafeVolumeCapIfNeeded(stabCfg.speakerSafeMaxVolumePct)
                        if (didCap) {
                            SonifyStabilityEventLog.record("VOL_GUARD", "Capped phone speaker volume to ${stabCfg.speakerSafeMaxVolumePct}%", countsAsHeal = true)
                            cappedMsg = stNow.strings.t(" • ווליום הונמך ל-${stabCfg.speakerSafeMaxVolumePct}%", " • Volume capped at ${stabCfg.speakerSafeMaxVolumePct}%")
                        }
                    }
                    if (labCfg.pauseOnHeadsetDisconnectToSpeaker) {
                        if (stNow.isPlaying || audioEngine.isCurrentlyPlaying()) {
                            setPlayingExplicit(false)
                        }
                        if (stNow.currentTrack != null && stNow.samplesFeed == null) {
                            notifyStatus(stNow.strings.t("האוזניות התנתקו • ההשמעה הושהתה", "Headset disconnected • Paused") + cappedMsg)
                        }
                    } else if (stNow.currentTrack != null && stNow.samplesFeed == null) {
                        notifyStatus(stNow.strings.t("עבר לרמקול הטלפון", "Switched to phone speaker") + cappedMsg)
                    }
                }
                val saved = DeviceAudioTuningStore.loadForDevice(getApplication(), adaptive.detectedType, adaptive.deviceName)
                if (saved != null) {
                    val cur = _uiState.value.settings
                    if (cur.adaptiveAudioEnabled && (
                            abs(cur.adaptiveBassDepth - saved.bassDepth) > 0.01f ||
                            abs(cur.adaptiveClarity - saved.clarity) > 0.01f ||
                            abs(cur.adaptiveSpatialWidth - saved.spatialWidth) > 0.01f
                        )
                    ) {
                        updateSettings(
                            cur.copy(
                                adaptiveBassDepth = saved.bassDepth,
                                adaptiveClarity = saved.clarity,
                                adaptiveSpatialWidth = saved.spatialWidth
                            )
                        )
                    }
                }
                if (DeviceAcousticScannerStore.ensureLoaded(getApplication()).enabled) {
                    scanConnectedAudioDevice(forceOnline = false)
                }
            }
        }

        // Global + Screen-Off Shake-to-Skip detector (auto-arms ONLY when enabled AND music is playing!)
        viewModelScope.launch {
            combine(SonifyAudioLabStore.prefs, _uiState) { labPrefs, st ->
                Triple(
                    labPrefs.shakeToSkipEnabled && st.isPlaying && st.currentTrack != null && st.samplesFeed == null,
                    labPrefs.shakeSensitivity,
                    st.strings.isEn
                )
            }.collect { (shouldListen, sensitivity, isEn) ->
                BackgroundShakeDetector.sync(
                    context = getApplication(),
                    shouldListen = shouldListen,
                    sensitivity = sensitivity,
                    onShake = {
                        skipNext()
                        notifyStatus(
                            if (isEn) "Shake detected • Skipping next"
                            else "ניעור זוהה • עובר לשיר הבא"
                        )
                    }
                )
            }
        }

        // Global Flip-to-Pause detector (auto-arms ONLY when enabled AND music is actively playing!)
        viewModelScope.launch {
            combine(SonifyAudioLabStore.prefs, _uiState) { labPrefs, st ->
                (labPrefs.flipToPauseEnabled && st.isPlaying && st.currentTrack != null && st.samplesFeed == null) to st.strings.isEn
            }.collect { (shouldListen, isEn) ->
                BackgroundFlipToPauseDetector.sync(
                    context = getApplication(),
                    shouldListen = shouldListen,
                    onFlipToPause = {
                        if (_uiState.value.isPlaying || audioEngine.isCurrentlyPlaying()) {
                            setPlayingExplicit(false)
                            notifyStatus(
                                if (isEn) "Flipped face-down • Playback paused"
                                else "המסך הופך כלפי מטה • ההשמעה הושהתה"
                            )
                        }
                    }
                )
            }
        }

        // Smart Auto-Offline: automatically downloads newly liked songs on Wi-Fi when battery >= 20%
        viewModelScope.launch {
            var prevLikedIds: Set<String>? = null
            _uiState.collect { st ->
                val curIds = st.likedTracks.map { it.id }.toSet()
                val prev = prevLikedIds
                prevLikedIds = curIds
                if (prev != null && curIds.size > prev.size) {
                    val app = getApplication<Application>()
                    val ux = SonifySmartPrefsStore.ensureLoaded(app)
                    if (ux.smartAutoOfflineOnLike && SmartAutoOfflineEngine.isSafeForAutoOffline(app, repo, st.settings) && SmartChargingBatteryGate.isAllowedNow(app)) {
                        st.likedTracks.filter { it.id !in prev }.forEach { trk ->
                            if (trk.source != StreamSource.LOCAL && trk.id !in st.offlineTrackIds && trk.id !in st.downloadingIds) {
                                downloadOffline(trk)
                            }
                        }
                    }
                }
            }
        }

        // Blocked Artists Auto-Skip Shield ("Don't Play This Artist")
        NetworkUsageModeStore.ensureLoaded(getApplication())
        LiveDataUsageStore.ensureLoaded(getApplication())
        TrackTrimStore.ensureLoaded(getApplication())
        SonifyMomentPinsStore.ensureLoaded(getApplication())
        BedtimeFadeOutStore.ensureLoaded(getApplication())
        BlockedArtistsStore.ensureLoaded(getApplication())
        AutoDownloadPlaylistsStore.ensureLoaded(getApplication())
        VersionSkipShieldStore.ensureLoaded(getApplication())
        TrackSpeedMemoryStore.ensureLoaded(getApplication())
        SavedQueueSnapshotsStore.ensureLoaded(getApplication())
        GentleWakeStore.ensureLoaded(getApplication())
        PerTrackGainMemoryStore.ensureLoaded(getApplication())
        PersonalTrackTagsStore.ensureLoaded(getApplication())
        OfflineStorageCapStore.ensureLoaded(getApplication())
        CustomEqPresetsStore.ensureLoaded(getApplication())
        LongTrackResumeStore.ensureLoaded(getApplication())
        TrackDurationGuardStore.ensureLoaded(getApplication())
        ArtistCooldownStore.ensureLoaded(getApplication())
        ListenLaterInboxStore.ensureLoaded(getApplication())

        // Daily Gentle Music Wake-Up monitor (checks every 20s even while playback is paused!)
        viewModelScope.launch {
            while (true) {
                delay(20_000L)
                if (GentleWakeStore.shouldTriggerWakeNow(getApplication())) {
                    startGentleWakeNow(isTest = false)
                }
            }
        }
        viewModelScope.launch {
            var lastAutoSkippedKey = ""
            var consecutiveBlockedSkips = 0
            _uiState.collect { st ->
                val cur = st.currentTrack
                if (cur == null || !st.isPlaying) {
                    consecutiveBlockedSkips = 0
                    return@collect
                }
                if (BlockedArtistsStore.isTrackBlocked(cur)) {
                    val key = "${cur.id}_${st.currentIndex}"
                    if (key != lastAutoSkippedKey && consecutiveBlockedSkips < 6) {
                        lastAutoSkippedKey = key
                        consecutiveBlockedSkips++
                        val hasUnblockedAhead = st.queue.drop(st.currentIndex + 1).any { !BlockedArtistsStore.isTrackBlocked(it) }
                        if (hasUnblockedAhead) {
                            notifyStatus(st.strings.t("אמן חסום דולג אוטומטית: ${cur.artist}", "Skipped blocked artist: ${cur.artist}"))
                            skipNext()
                        } else {
                            setPlayingExplicit(false)
                            notifyStatus(st.strings.t("האמן ${cur.artist} חסום מניגון", "${cur.artist} is blocked from playing"))
                        }
                    }
                } else {
                    consecutiveBlockedSkips = 0
                }
            }
        }

        // Per-Playlist Automatic Offline Sync: whenever a track is added to an Auto-Download playlist, download it automatically!
        viewModelScope.launch {
            var prevTrackIdsByPlaylist: Map<String, Set<String>>? = null
            _uiState.collect { st ->
                val curMap = st.playlists.associate { pl -> pl.id to pl.tracks.map { it.id }.toSet() }
                val prevMap = prevTrackIdsByPlaylist
                prevTrackIdsByPlaylist = curMap
                if (prevMap == null || st.settings.offlineMode) return@collect
                val autoIds = AutoDownloadPlaylistsStore.ensureLoaded(getApplication())
                if (autoIds.isEmpty()) return@collect
                if (!st.settings.downloadUsingCellular && !repo.isOnWifi()) return@collect

                st.playlists.filter { it.id in autoIds }.forEach { pl ->
                    val oldIds = prevMap[pl.id] ?: return@forEach
                    val newlyAdded = pl.tracks.filter { trk ->
                        trk.id !in oldIds &&
                            trk.source != StreamSource.LOCAL &&
                            trk.id !in st.offlineTrackIds &&
                            trk.id !in st.downloadingIds
                    }
                    newlyAdded.forEach { trk -> downloadOffline(trk) }
                }
            }
        }

        // Periodic Wi-Fi New-Releases check for followed artists (respects notifyNewReleases + Wi-Fi + crash-safe)
        viewModelScope.launch {
            delay(9_000L)
            triggerNewReleasesCheckIfEligible(forceNow = false)
        }

        connectActiveChatFriendIfRoom()
        restoreLastPlaybackSessionIfEnabled()
        refreshHomeContent()
        scanLocalFilesSilently()
        pushWidgetQuickTiles()
    }

    private fun loadSavedState() {
        AiSoundLabStore.ensureLoaded(getApplication())
        SonifySmartPrefsStore.ensureLoaded(getApplication())
        val schemaVer = prefs.getInt("schema_version", 1)
        val settings = AppStatePersistence.loadSettings(prefs)
        val aiEnhanceOn = prefs.getBoolean("ai_music_enhance_enabled", false)
        val aiEnhanceMode = runCatching {
            AiSoundEnhanceMode.valueOf(prefs.getString("ai_music_enhance_mode", AiSoundEnhanceMode.AUTO_GENRE.name) ?: AiSoundEnhanceMode.AUTO_GENRE.name)
        }.getOrDefault(AiSoundEnhanceMode.AUTO_GENRE)
        val aiEnhanceStrength = prefs.getFloat("ai_music_enhance_strength", 0.65f).coerceIn(0.25f, 1.0f)
        val snoozed = SnoozeTrackHelper.decode(prefs.getString("snoozed_tracks", "{}") ?: "{}")

        var liked = AppStatePersistence.decodeTracks(prefs.getString("liked_tracks", "[]") ?: "[]").map { it.copy(artworkUrl = upgradeArtworkUrlGlobal(it.artworkUrl)) }
        var recent = AppStatePersistence.decodeTracks(prefs.getString("recent_tracks", "[]") ?: "[]").map { it.copy(artworkUrl = upgradeArtworkUrlGlobal(it.artworkUrl)) }
        val recentPls = AppStatePersistence.decodeRecentPlaylists(prefs.getString("recent_playlists", "[]") ?: "[]")
        val podProgress = AppStatePersistence.decodePodcastProgress(prefs.getString("podcast_progress_map", "{}") ?: "{}")
        val playlists = AppStatePersistence.decodePlaylists(prefs.getString("playlists", "[]") ?: "[]").map { pl ->
            pl.copy(coverUrl = upgradeArtworkUrlGlobal(pl.coverUrl), tracks = pl.tracks.map { it.copy(artworkUrl = upgradeArtworkUrlGlobal(it.artworkUrl)) })
        }
        AppStatePersistence.decodeTracks(prefs.getString("offline_tracks_catalog", "[]") ?: "[]").forEach { t ->
            offlineCatalog[t.id] = t.copy(artworkUrl = upgradeArtworkUrlGlobal(t.artworkUrl))
        }
        val deleted = AppStatePersistence.decodeDeletedPlaylists(prefs.getString("deleted_playlists", "[]") ?: "[]")
        val folders = AppStatePersistence.decodeFolders(prefs.getString("folders", "[]") ?: "[]")
        val hidden = prefs.getStringSet("hidden_tracks", emptySet()) ?: emptySet()
        val followedArtists = (prefs.getStringSet("followed_artists", emptySet()) ?: emptySet()).map { it.trim() }.filter { it.isNotBlank() }.toSet()
        val excluded = prefs.getStringSet("excluded_artists", emptySet()) ?: emptySet()
        val savedEvents = prefs.getStringSet("saved_live_events", emptySet()) ?: emptySet()
        val searchHist = AppStatePersistence.decodeStringList(prefs.getString("search_history", "[]") ?: "[]")
        val friends = AppStatePersistence.decodeFriends(prefs.getString("friends_v11", prefs.getString("friends_v7", "") ?: "") ?: "")
        val msgs = AppStatePersistence.decodeMessages(prefs.getString("messages", "[]") ?: "[]")
        val podComments = AppStatePersistence.decodePodcastComments(prefs.getString("podcast_comments", "{}") ?: "{}")
        val stats = AppStatePersistence.decodeStats(prefs.getString("stats", "{}") ?: "{}")

        if (schemaVer < 7) {
            recent = recent.filter { it.isPodcast || it.isAudiobook || it.durationMs <= 600_000L }
            liked = liked.filter { it.isPodcast || it.isAudiobook || it.durationMs <= 600_000L }
            prefs.edit()
                .putInt("schema_version", 7)
                .putString("recent_tracks", AppStatePersistence.encodeTracks(recent))
                .putString("liked_tracks", AppStatePersistence.encodeTracks(liked))
                .putString("playlists", AppStatePersistence.encodePlaylists(playlists))
                .apply()
        }

        val currentOffIds = repo.getOfflineTrackIds()
        val savedAppliedDlQual = prefs.getString("last_applied_download_quality", null)
            ?.let { raw -> runCatching { AudioQuality.valueOf(raw) }.getOrNull() }
            ?.let { settings.streamSource.clampQuality(it) }
            ?: settings.downloadQuality
        _uiState.update {
            it.copy(
                settings = settings,
                lastAppliedDownloadQuality = savedAppliedDlQual,
                aiMusicEnhanceEnabled = aiEnhanceOn,
                aiMusicEnhanceMode = aiEnhanceMode,
                aiMusicEnhanceStrength = aiEnhanceStrength,
                snoozedTracks = snoozed,
                likedTracks = liked, recentTracks = recent, recentPlaylists = recentPls,
                podcastProgressMap = podProgress,
                playlists = playlists, deletedPlaylists = deleted, folders = folders, hiddenTrackIds = hidden,
                followedArtists = followedArtists, excludedArtistsFromTaste = excluded, savedLiveEventIds = savedEvents,
                searchHistory = searchHist, friends = friends, messages = msgs,
                podcastComments = podComments, stats = stats,
                artistPhotoUrls = repo.getAllCachedArtistPhotos(),
                offlineTrackIds = currentOffIds
            )
        }
        applyEffectiveAudioSettings()
        checkPrivateSessionAutoExpiry()

        if (!settings.offlineMode && currentOffIds.isNotEmpty()) {
            backfillMissingOfflineMetadata(currentOffIds)
        }
    }

    // ---------- AI Music Enhancement Toggle & Live Mastering ----------
    fun setAiMusicEnhanceEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("ai_music_enhance_enabled", enabled).apply()
        val s = _uiState.value.strings
        _uiState.update {
            it.copy(
                aiMusicEnhanceEnabled = enabled,
                activeAiSoundProfile = if (enabled) it.activeAiSoundProfile else null,
                statusMessage = if (enabled) s.t("שיפור מוזיקה ב-AI הופעל (מאסטרינג חי + הגנת צרידות)", "AI Music Enhancement ON")
                else s.t("שיפור מוזיקה ב-AI כובה", "AI Music Enhancement OFF")
            )
        }
        val curTrack = _uiState.value.currentTrack
        if (enabled && curTrack != null) {
            refreshAiAudioProfileForTrack(curTrack)
        } else {
            applyEffectiveAudioSettings()
        }
    }

    fun setAiMusicEnhanceMode(mode: AiSoundEnhanceMode) {
        prefs.edit().putString("ai_music_enhance_mode", mode.name).apply()
        _uiState.update { it.copy(aiMusicEnhanceMode = mode) }
        val curTrack = _uiState.value.currentTrack
        if (_uiState.value.aiMusicEnhanceEnabled && curTrack != null) {
            refreshAiAudioProfileForTrack(curTrack)
        } else {
            applyEffectiveAudioSettings()
        }
    }

    fun setAiMusicEnhanceStrength(strength: Float) {
        val clamped = strength.coerceIn(0.25f, 1.0f)
        prefs.edit().putFloat("ai_music_enhance_strength", clamped).apply()
        _uiState.update { it.copy(aiMusicEnhanceStrength = clamped) }
        applyEffectiveAudioSettings()
    }

    internal fun applyEffectiveAudioSettings() {
        val ctx = getApplication<Application>()
        val lab = AiSoundLabStore.ensureLoaded(ctx)
        val st = _uiState.value
        val curTrack = st.currentTrack
        val learned = curTrack?.let { AiSoundLabStore.findLearnedForArtist(ctx, it.artist) }
        val effective = AiAudioEnhancerEngine.buildEffectiveAudioSettings(
            base = st.settings,
            aiEnabled = st.aiMusicEnhanceEnabled,
            strength = st.aiMusicEnhanceStrength,
            profile = st.activeAiSoundProfile,
            labSettings = lab,
            isPodcastOrBook = curTrack?.isPodcastOrAudiobook == true,
            learnedPref = learned
        )
        val baseCalibrated = DeviceAcousticScannerEngine.applyCalibrationToSettings(
            effective = effective,
            scannerState = DeviceAcousticScannerStore.state.value
        )
        val aaPrefs = SonifyAndroidAutoStore.ensureLoaded(ctx)
        val calibrated = if (aaPrefs.enabled && CompanionAppsBridge.isCarModeActive(ctx) &&
            aaPrefs.carAudioProfile != CarAudioAcousticProfile.BALANCED
        ) {
            val offsets = aaPrefs.carAudioProfile.eqOffsetsDb
            val mergedBands = List(10) { i ->
                ((if (baseCalibrated.eqEnabled) baseCalibrated.eqBands.getOrElse(i) { 0 } else 0) + offsets.getOrElse(i) { 0 })
                    .coerceIn(-12, 12)
            }
            baseCalibrated.copy(eqEnabled = true, eqBands = mergedBands)
        } else {
            baseCalibrated
        }
        val spExtras = SpotifyPremiumExtrasStore.ensureLoaded(ctx)
        val spUltra = SonifyPlusExperiencesStore.ensureLoaded(ctx)
        val isPodOrBook = curTrack?.isPodcastOrAudiobook == true
        val perShowSpeed = if (isPodOrBook && curTrack != null) {
            SonifyPlusExperiencesStore.getSpeedForShow(ctx, curTrack.artist)
        } else null
        val perTrackSpeed = TrackSpeedMemoryStore.getSpeedForTrack(ctx, curTrack?.id)
        val speedAdjusted = when {
            perTrackSpeed != null -> calibrated.copy(playbackSpeed = perTrackSpeed)
            isPodOrBook && perShowSpeed != null -> calibrated.copy(playbackSpeed = perShowSpeed)
            isPodOrBook && spExtras.autoSwitchPodcastSpeed -> calibrated.copy(playbackSpeed = spExtras.podcastCustomSpeed)
            else -> calibrated
        }
        val voiceBoosted = if (isPodOrBook && spUltra.podcastVoiceBoostEnabled) {
            val voiceCurve = listOf(-3, -3, -2, 0, 3, 5, 4, 2, 0, -1)
            val mergedVoice = List(10) { i ->
                ((if (speedAdjusted.eqEnabled) speedAdjusted.eqBands.getOrElse(i) { 0 } else 0) + voiceCurve[i])
                    .coerceIn(-12, 12)
            }
            speedAdjusted.copy(eqEnabled = true, eqBands = mergedVoice)
        } else {
            speedAdjusted
        }
        val nightCalibrated = if (SpotifyPremiumExtrasStore.isWindDownNightActiveNow(ctx)) {
            val nightRollOff = listOf(1, 1, 0, 0, 0, -1, -2, -3, -4, -4)
            val mergedNight = List(10) { i ->
                ((if (voiceBoosted.eqEnabled) voiceBoosted.eqBands.getOrElse(i) { 0 } else 0) + nightRollOff[i])
                    .coerceIn(-12, 12)
            }
            voiceBoosted.copy(eqEnabled = true, eqBands = mergedNight)
        } else {
            voiceBoosted
        }
        val trackGainDb = PerTrackGainMemoryStore.getGainDbForTrack(ctx, curTrack?.id)
        val finalCalibrated = if (trackGainDb != 0) {
            val gainShifted = List(10) { i ->
                ((if (nightCalibrated.eqEnabled) nightCalibrated.eqBands.getOrElse(i) { 0 } else 0) + trackGainDb)
                    .coerceIn(-12, 12)
            }
            nightCalibrated.copy(eqEnabled = true, eqBands = gainShifted)
        } else {
            nightCalibrated
        }
        audioEngine.applySettings(finalCalibrated)
        val audioLabNow = SonifyAudioLabStore.ensureLoaded(ctx)
        SonifyPitchEngine.applyLivePitch(
            audioEngine = audioEngine,
            speed = finalCalibrated.playbackSpeed,
            pitchMultiplier = audioLabNow.pitchMultiplier,
            isWebEngine = st.isUsingWebEngine
        )
    }

    fun setDeviceAcousticScannerEnabled(enabled: Boolean) {
        DeviceAcousticScannerStore.updatePrefs(getApplication()) { it.copy(enabled = enabled) }
        val s = _uiState.value.strings
        if (enabled) {
            notifyStatus(s.t("סורק אקוסטיקת המכשיר הופעל — סורק חומרה...", "Device Acoustic Scanner ON — scanning..."))
            scanConnectedAudioDevice(forceOnline = false)
        } else {
            deviceAcousticScanJob?.cancel()
            DeviceAcousticScannerStore.setScanning(false)
            applyEffectiveAudioSettings()
            notifyStatus(s.t("סורק אקוסטיקת המכשיר כובה", "Device Acoustic Scanner OFF"))
        }
    }

    fun updateDeviceAcousticScannerPrefs(transform: (DeviceAcousticScannerPrefs) -> DeviceAcousticScannerPrefs) {
        DeviceAcousticScannerStore.updatePrefs(getApplication(), transform)
        applyEffectiveAudioSettings()
    }

    fun scanConnectedAudioDevice(forceOnline: Boolean = false, manualModelOverride: String = "") {
        val ctx = getApplication<Application>()
        if (!DeviceAcousticScannerStore.ensureLoaded(ctx).enabled) return
        deviceAcousticScanJob?.cancel()
        deviceAcousticScanJob = viewModelScope.launch {
            val s = _uiState.value.strings
            DeviceAcousticScannerStore.setScanning(true, s.t("סורק התקן שמע...", "Scanning audio device..."))
            val profile = runCatching {
                DeviceAcousticScannerEngine.scanAndProfileCurrentDevice(
                    context = ctx,
                    settings = _uiState.value.settings,
                    aiClient = repo.aiClient,
                    forceOnlineRefresh = forceOnline,
                    manualModelOverride = manualModelOverride
                )
            }.getOrNull()
            if (profile != null) {
                DeviceAcousticScannerStore.setActiveProfile(profile)
                applyEffectiveAudioSettings()
                if (forceOnline) {
                    notifyStatus(
                        s.t(
                            "כויל עבור ${profile.matchedModelName} (${profile.source.label(false)})",
                            "Calibrated for ${profile.matchedModelName} (${profile.source.label(true)})"
                        )
                    )
                }
            } else {
                DeviceAcousticScannerStore.setScanning(false)
            }
        }
    }

    // ---------- Lifecycle & Real-Progress Stabilizer ----------
    internal fun clearPodcastProgressForTrack(trackId: String) {
        val cur = _uiState.value.podcastProgressMap
        if (trackId !in cur) return
        val updated = cur - trackId
        _uiState.update { it.copy(podcastProgressMap = updated) }
        prefs.edit().putString("podcast_progress_map", AppStatePersistence.encodePodcastProgress(updated)).apply()
    }

    internal fun checkPrivateSessionAutoExpiry() {
        val curSettings = _uiState.value.settings
        if (SpotifyPremiumExtrasStore.isPrivateSessionExpired(getApplication(), curSettings.privateSession)) {
            SpotifyPremiumExtrasStore.markPrivateSessionChanged(getApplication(), false)
            updateSettings(curSettings.copy(privateSession = false))
            notifyStatus(_uiState.value.strings.t("סשן פרטי כובה אוטומטית אחרי 6 שעות", "Private Session automatically ended after 6h"))
        }
    }

    internal fun savePodcastProgress(trackId: String, posMs: Long, forceDisk: Boolean = false) {
        if (trackId.isBlank() || posMs <= 0L) return
        val cur = _uiState.value.podcastProgressMap
        val updated = cur.toMutableMap().apply { put(trackId, posMs) }
        if (updated.size > 60) {
            val oldestKey = updated.keys.firstOrNull { it != trackId }
            if (oldestKey != null) updated.remove(oldestKey)
        }
        _uiState.update { it.copy(podcastProgressMap = updated) }
        if (forceDisk) {
            prefs.edit().putString("podcast_progress_map", AppStatePersistence.encodePodcastProgress(updated)).apply()
        }
    }

    internal fun resetPositionStabilizer(trackId: String, posMs: Long) {
        lastStableTrackId = trackId
        lastStablePosMs = posMs.coerceAtLeast(0L)
        trackStartedWallMs = System.currentTimeMillis()
        hasTrackPlaybackBegun = false
        pendingJumpPosMs = -1L
        pendingJumpConfirmCount = 0
        wasBufferingPrevTick = false
        stutterGuard.reset()
    }

    internal fun stabilizePlaybackPosition(
        trackId: String,
        candidatePosMs: Long,
        durationMs: Long,
        playing: Boolean,
        buffering: Boolean,
        nowWallMs: Long
    ): Long {
        val clampedCand = if (durationMs > 0L) candidatePosMs.coerceIn(0L, durationMs) else candidatePosMs.coerceAtLeast(0L)
        if (trackId.isBlank() || trackId != lastStableTrackId) {
            resetPositionStabilizer(trackId, clampedCand)
            return clampedCand
        }
        if (pendingUiSeekMs >= 0L && nowWallMs < uiSeekLockUntilMs) {
            lastStablePosMs = clampedCand
            pendingJumpPosMs = -1L
            pendingJumpConfirmCount = 0
            return clampedCand
        }
        if (!hasTrackPlaybackBegun) {
            if (playing && !buffering) {
                hasTrackPlaybackBegun = true
                lastStablePosMs = clampedCand
                pendingJumpPosMs = -1L
                pendingJumpConfirmCount = 0
                return clampedCand
            }
            return lastStablePosMs
        }
        if (!playing || buffering) {
            pendingJumpPosMs = -1L
            pendingJumpConfirmCount = 0
            return lastStablePosMs
        }
        if (clampedCand <= 1_500L && lastStablePosMs > 10_000L && _uiState.value.repeatMode == RepeatMode.ONE) {
            lastStablePosMs = clampedCand
            pendingJumpPosMs = -1L
            pendingJumpConfirmCount = 0
            return clampedCand
        }
        val delta = clampedCand - lastStablePosMs
        if (delta in 0L..2_800L) {
            lastStablePosMs = clampedCand
            pendingJumpPosMs = -1L
            pendingJumpConfirmCount = 0
            return clampedCand
        }
        if (delta in -450L..-1L) return lastStablePosMs

        if (pendingJumpPosMs >= 0L && abs(clampedCand - pendingJumpPosMs) <= 1_500L) {
            pendingJumpConfirmCount++
            if (pendingJumpConfirmCount >= 2) {
                lastStablePosMs = clampedCand
                pendingJumpPosMs = -1L
                pendingJumpConfirmCount = 0
                return clampedCand
            }
        } else {
            pendingJumpPosMs = clampedCand
            pendingJumpConfirmCount = 1
        }
        return lastStablePosMs
    }

    override fun onCleared() {
        val st = _uiState.value
        val cur = st.currentTrack
        if (cur != null && cur.isPodcastOrAudiobook && st.positionMs > 0L) {
            savePodcastProgress(cur.id, st.positionMs, forceDisk = true)
        } else if (cur != null && !cur.isPodcastOrAudiobook && st.samplesFeed == null && !st.settings.privateSession && st.positionMs > 12_000L) {
            LongTrackResumeStore.saveProgressIfEligible(getApplication(), cur, st.positionMs, st.durationMs)
        }
        if (cur != null && st.samplesFeed == null && !st.settings.privateSession && st.queue.isNotEmpty() && st.currentIndex in st.queue.indices) {
            SessionRestoreStore.saveSession(getApplication(), st.queue, st.currentIndex, st.positionMs, st.shuffleEnabled, st.repeatMode)
        }
        samplePlayJob?.cancel()
        samplePrefetchJob?.cancel()
        sampleWatchdogJob?.cancel()
        gentleFadeJob?.cancel()
        gentleWakeJob?.cancel()
        aiEnhanceJob?.cancel()
        deviceAcousticScanJob?.cancel()
        AppAutoUpdaterEngine.stopPeriodicChecks()
        SonifyNotificationsEngine.stopPeriodicMonitoring()
        networkReconnectMonitor?.stop()
        networkReconnectMonitor = null
        SmartSleepByTracksManager.clear()
        TrackRepeatCounterManager.clear()
        SonifyFocusPomodoroManager.stop()
        AmbientSoundscapeEngine.release()
        PersonalTasteAiEngine.finalizeCurrentSession(getApplication(), naturalEnd = false)
        BackgroundShakeDetector.stop(getApplication())
        BackgroundFlipToPauseDetector.stop(getApplication())
        AbLoopManager.clear()
        jamSync.disconnect(effectiveJamName(), sendLeave = true)
        chatSync.disconnect()
        SonifyCarRuntimeBridge.detach(this)
        audioEngine.releaseSession()
        super.onCleared()
    }

    fun savePlaybackStateForWidgetColdStart() {
        val st = _uiState.value
        val trk = st.currentTrack ?: return
        if (st.samplesFeed != null) return
        val app = getApplication<Application>()
        WidgetActionBridge.persistLastTrackSnapshot(app, trk)
        if (!st.settings.privateSession && st.queue.isNotEmpty() && st.currentIndex in st.queue.indices) {
            SessionRestoreStore.saveSession(
                context = app,
                queue = st.queue,
                currentIndex = st.currentIndex,
                positionMs = st.positionMs,
                shuffleEnabled = st.shuffleEnabled,
                repeatMode = st.repeatMode
            )
        }
    }

    fun ensurePlaybackSurvivesAppClose() {
        val st = _uiState.value
        val trk = st.currentTrack ?: return
        if (st.samplesFeed != null) return
        val shouldStayPlaying = st.isPlaying ||
            audioEngine.isCurrentlyPlaying() ||
            st.isResolvingStream ||
            audioEngine.isPlaybackDesired()
        if (!shouldStayPlaying) return

        val app = getApplication<Application>()
        val closedAtMs = SystemClock.elapsedRealtime()
        SonifyWidgetPlaybackService.markTaskRemovedProtectionWindow(2_200L)
        SonifyWidgetPlaybackService.ensureKeepAliveStarted(app, trk.title, trk.artist)
        if (st.settings.enableTopMediaPill) {
            syncTopMediaPill(trk, true, force = true)
        }

        val ytStreamOnlyClose = VerifiedStreamingServersStore.ensureLoaded(app).youtubeStreamOnly &&
            trk.source == StreamSource.YOUTUBE && !st.settings.offlineMode
        if (ytStreamOnlyClose && st.isUsingWebEngine && !st.isVideoMode) {
            // Keep BackgroundAudioWebView running seamlessly in YouTube Stream Only mode!
            audioEngine.webEngine.ensureBackgroundAlive(resumePlaybackIfPlaying = true)
        } else if (st.isVideoMode || st.isUsingWebEngine) {
            // Switch to headless ExoPlayer audio (or audio-only YouTube Stream if ytStreamOnlyClose)
            playTrack(
                track = trk,
                list = st.queue.ifEmpty { listOf(trk) },
                startAtMs = st.positionMs,
                autoPlay = true,
                forceAudioOnly = !ytStreamOnlyClose
            )
        }

        // Guard against any spurious pause/stop triggered by MediaPillService.onTaskRemoved() or Activity teardown
        taskSurvivalJob?.cancel()
        taskSurvivalJob = viewModelScope.launch {
            for (waitMs in longArrayOf(350L, 650L)) {
                delay(waitMs)
                if (userExplicitlyPausedAtMs >= closedAtMs) return@launch
                val curSt = _uiState.value
                val curTrk = curSt.currentTrack ?: return@launch
                if (curSt.samplesFeed != null) return@launch
                val isAlive = audioEngine.isActuallyPlaying() || curSt.isResolvingStream
                if (!isAlive) {
                    val ytOnlyLoop = VerifiedStreamingServersStore.ensureLoaded(app).youtubeStreamOnly &&
                        curTrk.source == StreamSource.YOUTUBE && !curSt.settings.offlineMode
                    if (ytOnlyLoop && curSt.isUsingWebEngine && !curSt.isVideoMode) {
                        audioEngine.webEngine.ensureBackgroundAlive(resumePlaybackIfPlaying = true)
                    } else if (curSt.isVideoMode || curSt.isUsingWebEngine) {
                        playTrack(
                            track = curTrk,
                            list = curSt.queue.ifEmpty { listOf(curTrk) },
                            startAtMs = curSt.positionMs,
                            autoPlay = true,
                            forceAudioOnly = !ytOnlyLoop
                        )
                    } else {
                        setPlayingExplicit(true)
                    }
                }
                if (curSt.settings.enableTopMediaPill) {
                    syncTopMediaPill(curTrk, true, force = true)
                }
            }
        }
    }

    fun onMainActivityDestroyed() {
        savePlaybackStateForWidgetColdStart()
        val st = _uiState.value
        val trk = st.currentTrack
        val wasPlaying = trk != null && st.samplesFeed == null &&
            (st.isPlaying || audioEngine.isCurrentlyPlaying() || st.isResolvingStream || audioEngine.isPlaybackDesired())
        if (wasPlaying) {
            ensurePlaybackSurvivesAppClose()
        }
    }

    fun onAppMovedToBackground() {
        val st = _uiState.value
        val trk = st.currentTrack
        if (trk != null && trk.isPodcastOrAudiobook && st.positionMs > 0L) {
            savePodcastProgress(trk.id, st.positionMs, forceDisk = true)
        } else if (trk != null && !trk.isPodcastOrAudiobook && st.samplesFeed == null && !st.settings.privateSession && st.positionMs > 12_000L) {
            LongTrackResumeStore.saveProgressIfEligible(getApplication(), trk, st.positionMs, st.durationMs)
        }
        savePlaybackStateForWidgetColdStart()
        chatSync.disconnect()
        _uiState.update { it.copy(activeChatLiveConnected = false) }
        AppAutoUpdaterEngine.setAppInForeground(false)
        audioEngine.onAppBackgrounded()
        val playingNow = st.isPlaying || audioEngine.isCurrentlyPlaying() || st.isResolvingStream || audioEngine.isPlaybackDesired()
        if (trk != null && st.samplesFeed == null) {
            if (st.settings.enableTopMediaPill) {
                syncTopMediaPill(trk, playingNow, force = true)
            }
            if (playingNow) {
                // Always anchor process with silent IMPORTANCE_MIN mediaPlayback FGS before Recents swipe!
                SonifyWidgetPlaybackService.ensureKeepAliveStarted(getApplication(), trk.title, trk.artist)
            }
        }
    }

    fun onAppReturnedToForeground() {
        val st = _uiState.value
        audioEngine.onAppForegrounded()
        AppAutoUpdaterEngine.onAppForegrounded(getApplication())
        SonifyNotificationsEngine.onAppForegrounded(getApplication(), this)
        checkPrivateSessionAutoExpiry()
        checkAutoRefreshHomeIfDue()
        connectActiveChatFriendIfRoom()
        val playing = audioEngine.isCurrentlyPlaying()
        _uiState.update { it.copy(isPlaying = playing) }
        val trk = st.currentTrack
        if (trk != null && st.samplesFeed == null && st.settings.enableTopMediaPill) {
            syncTopMediaPill(trk, playing, force = true)
            SonifyWidgetPlaybackService.stopKeepAliveIfForegrounded(getApplication())
        }
    }

    internal fun triggerNewReleasesCheckIfEligible(forceNow: Boolean = false) {
        // Unified strictly through SonifyNotificationsEngine (eliminates dual-engine duplicate alerts)
        val app = getApplication<Application>()
        val st = _uiState.value
        if (!st.settings.notifyNewReleases || st.settings.offlineMode) return
        if (forceNow) {
            SonifyNotificationsEngine.checkSelectedNotificationsNow(app, this, manualTrigger = false)
        } else {
            SonifyNotificationsEngine.onAppForegrounded(app, this)
        }
    }

    internal fun syncTopMediaPill(track: Track, playing: Boolean, bitmap: Bitmap? = null, force: Boolean = false) {
        val st = _uiState.value
        if (!st.settings.enableTopMediaPill || st.samplesFeed != null) return
        val liked = st.likedTracks.any { it.id == track.id }
        if (!force && bitmap == null && track.id == lastPillTrackId && playing == lastPillPlaying && liked == lastPillLiked) return
        lastPillTrackId = track.id
        lastPillPlaying = playing
        lastPillLiked = liked
        MediaPillBridge.sync(getApplication(), track, playing, liked, bitmap)
    }

    internal fun pushWidgetAsync(title: String, artist: String, artworkUrl: String, isPlaying: Boolean, isLiked: Boolean, permille: Int) {
        widgetPushJob?.cancel()
        widgetPushJob = viewModelScope.launch(Dispatchers.IO) {
            val activeTrk = _uiState.value.currentTrack
            if (activeTrk != null && (activeTrk.title != title || activeTrk.artworkUrl != artworkUrl)) return@launch
            WidgetActionBridge.updateWidget(
                context = getApplication(),
                title = title,
                artist = artist,
                artworkUrl = artworkUrl,
                isPlaying = isPlaying,
                isLiked = isLiked,
                permille = permille,
                trackId = activeTrk?.id.orEmpty()
            )
        }
    }

    private var lastWidgetTilesPushMs = 0L

    internal fun lightweightThumbUrl(rawUrl: String): String {
        var u = rawUrl.trim()
        if (u.isBlank()) return u
        if (u.contains("i.ytimg.com/vi/")) {
            u = u.replace("/maxresdefault.jpg", "/mqdefault.jpg")
                .replace("/sddefault.jpg", "/mqdefault.jpg")
                .replace("/hqdefault.jpg", "/mqdefault.jpg")
        }
        if (u.contains("lh3.googleusercontent.com")) {
            u = u.replace(Regex("=w\\d+-h\\d+[^&?\\s]*"), "=w256-h256-l85-rj")
                .replace(Regex("=s\\d+[^&?\\s]*"), "=s256-rj")
        }
        return u
    }

    internal fun pushWidgetQuickTiles() {
        val legacyNet = NetworkUsageModeStore.isLegacyEnabled(getApplication())
        val now = System.currentTimeMillis()
        val cooldownMs = if (legacyNet) 25_000L else 120_000L
        if ((now - lastWidgetTilesPushMs) < cooldownMs) return
        lastWidgetTilesPushMs = now
        viewModelScope.launch(Dispatchers.IO) {
            // Audio-First head start: never compete with initial audio buffering during track switches!
            delay(1_400L)
            val st = _uiState.value
            val tiles = buildList {
                st.playlists.take(2).forEach { pl ->
                    add(WidgetQuickTile("pl_${pl.id}", pl.name, pl.effectiveCoverUri, playlistId = pl.id))
                }
                st.recentTracks.take(4).forEach { trk ->
                    if (size < 4) add(WidgetQuickTile("tr_${trk.id}", trk.title, trk.artworkUrl, trackId = trk.id))
                }
            }.take(4)

            val app = getApplication<Application>()
            // Always load cached offline track covers locally (0 bytes network), even in Offline / Data Saver mode
            tiles.forEach { t ->
                val trkId = t.trackId
                if (!trkId.isNullOrBlank() && t.artworkUrl.isNotBlank()) {
                    OfflineArtworkStore.getLocalArtworkFile(app, trkId)?.let { f ->
                        runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
                            ?.takeIf { !it.isRecycled }
                            ?.let { bmp -> WidgetActionBridge.setTileBitmap(t.artworkUrl, bmp) }
                    }
                }
            }
            if (legacyNet || (!st.settings.offlineMode && !st.settings.dataSaver)) {
                tiles.forEach { t ->
                    if (t.artworkUrl.isNotBlank()) {
                        runCatching {
                            val imgUrl = if (legacyNet) upgradeArtworkUrlGlobal(t.artworkUrl) else lightweightThumbUrl(t.artworkUrl)
                            val req = ImageRequest.Builder(app)
                                .data(imgUrl)
                                .memoryCachePolicy(CachePolicy.ENABLED)
                                .diskCachePolicy(CachePolicy.ENABLED)
                                .allowHardware(false)
                                .size(128)
                                .build()
                            val bmp = ((app.imageLoader.execute(req) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                            if (bmp != null) WidgetActionBridge.setTileBitmap(t.artworkUrl, bmp)
                        }
                    }
                }
            }
            WidgetActionBridge.updateQuickTiles(app, tiles)
        }
    }

    internal fun extractDynamicColorAndWidgetArt(track: Track) {
        val app = getApplication<Application>()
        val turbo = LowEndDeviceTurboBooster.ensureLoaded(app)
        val localArtFile = OfflineArtworkStore.getLocalArtworkFile(app, track.id)
        if (localArtFile == null && track.artworkUrl.isBlank() && track.id.length != 11) return
        artworkExtractJob?.cancel()
        artworkExtractJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val localBmp = localArtFile?.let { f ->
                    runCatching { BitmapFactory.decodeFile(f.absolutePath) }.getOrNull()
                }
                val samplePx = turbo.paletteSampleSizePx.coerceIn(96, 192)
                val bmp = localBmp ?: run {
                    val legacyNet = NetworkUsageModeStore.isLegacyEnabled(app)
                    val primaryUrl = if (track.artworkUrl.isNotBlank()) {
                        if (legacyNet) {
                            if (turbo.preferLightYoutubeThumbs) track.artworkUrl.replace("/maxresdefault.jpg", "/hqdefault.jpg")
                            else upgradeArtworkUrlGlobal(track.artworkUrl)
                        } else {
                            lightweightThumbUrl(track.artworkUrl)
                        }
                    } else ""
                    val candidateUrls = buildList {
                        if (primaryUrl.isNotBlank()) add(primaryUrl)
                        if (track.artworkUrl.isNotBlank() && track.artworkUrl != primaryUrl) add(track.artworkUrl)
                        if (track.source == StreamSource.YOUTUBE && track.id.length == 11) {
                            add("https://i.ytimg.com/vi/${track.id}/hqdefault.jpg")
                            add("https://i.ytimg.com/vi/${track.id}/mqdefault.jpg")
                        }
                    }.distinct()
                    var loadedBmp: Bitmap? = null
                    for (candUrl in candidateUrls) {
                        if (_uiState.value.currentTrack?.id != track.id) return@launch
                        val request = ImageRequest.Builder(app)
                            .data(candUrl)
                            .memoryCachePolicy(CachePolicy.ENABLED)
                            .diskCachePolicy(CachePolicy.ENABLED)
                            .allowHardware(false)
                            .apply { if (turbo.useRgb565Bitmaps) bitmapConfig(Bitmap.Config.RGB_565) }
                            .size(samplePx)
                            .build()
                        val res = runCatching {
                            ((app.imageLoader.execute(request) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
                        }.getOrNull()
                        if (res != null && !res.isRecycled) {
                            loadedBmp = res
                            break
                        }
                    }
                    loadedBmp
                } ?: return@launch
                if (_uiState.value.samplesFeed == null && _uiState.value.currentTrack?.id == track.id) {
                    val st = _uiState.value
                    val activePlaying = st.isPlaying || audioEngine.isPlaybackDesired() || st.isResolvingStream
                    audioEngine.updateMediaSessionArtwork(track, bmp)
                    syncTopMediaPill(track, activePlaying, bmp, force = true)
                    WidgetActionBridge.setArtworkBitmap(track.artworkUrl, bmp, app, trackId = track.id)
                    val isLiked = st.likedTracks.any { it.id == track.id }
                    WidgetActionBridge.updateWidget(app, track.title, track.artist, track.artworkUrl, activePlaying, isLiked, 0, trackId = track.id)
                }

                val newAccentHex = if (turbo.skipPaletteUseFastAccent) {
                    LowEndDeviceTurboBooster.computeInstantAccentColor(track)
                } else {
                    val palette = Palette.from(bmp).maximumColorCount(if (turbo.isUltraLight) 8 else 16).generate()
                    val picked = palette.getDarkVibrantColor(palette.getDarkMutedColor(palette.getDominantColor(omniBeatGlassSafeColorInt(0xFF1F3B33.toInt()))))
                    0xFF000000L or (picked.toLong() and 0x00FFFFFFL)
                }
                _uiState.update { it.copy(dynamicAccentColor = newAccentHex) }

                val lab = AiSoundLabStore.ensureLoaded(app)
                val cur = _uiState.value
                if (lab.coverMoodVisionEnabled && cur.aiMusicEnhanceEnabled && cur.currentTrack?.id == track.id && cur.samplesFeed == null) {
                    val existing = cur.activeAiSoundProfile
                    val learned = AiSoundLabStore.findLearnedForArtist(app, track.artist)
                    val moodUpdated = if (existing != null && existing.poweredByCloudAi) {
                        val mood = CoverMoodAnalyzer.analyze(track, newAccentHex)
                        existing.copy(moodLabelHe = mood.moodTagHe, moodLabelEn = mood.moodTagEn)
                    } else {
                        AiAudioEnhancerEngine.buildInstantLocalProfile(
                            track = track,
                            mode = cur.aiMusicEnhanceMode,
                            dynamicAccentHex = newAccentHex,
                            labSettings = lab,
                            learnedPref = learned
                        )
                    }
                    withContext(Dispatchers.Main) {
                        if (_uiState.value.currentTrack?.id == track.id && _uiState.value.aiMusicEnhanceEnabled) {
                            _uiState.update { it.copy(activeAiSoundProfile = moodUpdated) }
                            applyEffectiveAudioSettings()
                        }
                    }
                }
            }
        }
    }

    // ---------- Navigation, Settings & Storage ----------
    fun handleAppNavigationIntent(intent: Intent?): Boolean =
        SonifyAppNavigationRouter.handleIntent(intent, this)

    fun openWidgetQuickTile(playlistId: String?, trackId: String?) =
        SonifyAppNavigationRouter.openWidgetQuickTile(this, playlistId, trackId)

    fun notifyStatus(message: String) {
        if (message.isNotBlank()) _uiState.update { it.copy(statusMessage = message) }
    }

    fun selectTab(tab: MainTab) {
        val cur = _uiState.value
        val alreadyAtTopOfTab = cur.selectedTab == tab &&
            !cur.showSettings &&
            cur.openedPlaylist == null &&
            cur.openedArtist == null &&
            cur.openedCategoryHub == null &&
            cur.openedLiveEvent == null
        if (alreadyAtTopOfTab) {
            TabScrollToTopBus.trigger(tab)
            return
        }
        SonifyUsabilityStore.saveLastTab(getApplication(), tab)
        _uiState.update {
            it.copy(
                selectedTab = tab,
                showSettings = false,
                settingsSection = SettingsSection.ROOT,
                openedPlaylist = null,
                openedArtist = null,
                openedArtistProfile = null,
                openedCategoryHub = null,
                openedLiveEvent = null
            )
        }
    }

    fun setShowSettings(show: Boolean) {
        if (show) {
            StreamedPodcastPlayerController.close()
            WorkoutPlayerController.close()
            ComedyClubController.closeAllOverlays()
            MemesHubController.closeHub()
        }
        _uiState.update {
            it.copy(showSettings = show, settingsSection = SettingsSection.ROOT, showNowPlaying = if (show) false else it.showNowPlaying)
        }
    }

    fun setSettingsSection(section: SettingsSection) = _uiState.update { it.copy(settingsSection = section) }
    fun openAiApiSettings() {
        StreamedPodcastPlayerController.close()
        WorkoutPlayerController.close()
        ComedyClubController.closeAllOverlays()
        MemesHubController.closeHub()
        _uiState.update { it.copy(showNowPlaying = false, showSettings = true, settingsSection = SettingsSection.AI_NOTIFICATIONS) }
    }
    fun setShowNowPlaying(show: Boolean) {
        val cur = _uiState.value.currentTrack
        if (show && cur != null && SonifyEducationalHub.isDirectEducationalTrack(cur)) {
            StreamedPodcastPlayerController.open()
            _uiState.update { it.copy(showNowPlaying = false) }
            return
        }
        if (show && cur != null && WorkoutPlayerController.shouldHandleNowPlaying(cur)) {
            WorkoutPlayerController.open()
            _uiState.update { it.copy(showNowPlaying = false) }
            return
        }
        if (show && cur != null && ComedyClubController.shouldHandleNowPlaying(cur)) {
            ComedyClubController.openPlayer()
            _uiState.update { it.copy(showNowPlaying = false) }
            return
        }
        if (!show) {
            StreamedPodcastPlayerController.close()
            WorkoutPlayerController.close()
            ComedyClubController.closeAllOverlays()
            MemesHubController.closeHub()
        }
        _uiState.update { it.copy(showNowPlaying = show) }
    }
    fun setShowCreateSheet(show: Boolean) = _uiState.update { it.copy(showCreateSheet = show) }
    fun setShowDjStudioSheet(show: Boolean) = _uiState.update { it.copy(showDjStudioSheet = show, showCreateSheet = if (show) false else it.showCreateSheet) }
    fun setShowDevicesSheet(show: Boolean) = _uiState.update { it.copy(showDevicesSheet = show) }
    fun setShowStatsSheet(show: Boolean) = _uiState.update { it.copy(showStatsSheet = show) }

    fun setShowMessagesSheet(show: Boolean) {
        _uiState.update { cur ->
            val nextUnread = if (show) cur.unreadChatCounts - cur.activeChatFriend else cur.unreadChatCounts
            cur.copy(showMessagesSheet = show, unreadChatCounts = nextUnread)
        }
        if (show) {
            connectActiveChatFriendIfRoom()
            announcePresenceInActiveRoom()
        }
    }

    fun setShowHistorySheet(show: Boolean) = _uiState.update { it.copy(showHistorySheet = show) }
    fun setShowImportSheet(show: Boolean) = _uiState.update { it.copy(showImportSheet = show) }
    fun setShowRecoverSheet(show: Boolean) = _uiState.update { it.copy(showRecoverSheet = show) }

    fun permanentlyDeleteFromRecovery(rec: DeletedPlaylistRecord) {
        val updated = _uiState.value.deletedPlaylists.filterNot { it == rec }
        prefs.edit().putString("deleted_playlists", AppStatePersistence.encodeDeletedPlaylists(updated)).apply()
        val s = _uiState.value.strings
        _uiState.update {
            it.copy(
                deletedPlaylists = updated,
                statusMessage = s.t(
                    "הפלייליסט \"${rec.playlist.name}\" נמחק לצמיתות מהשחזור",
                    "Permanently deleted \"${rec.playlist.name}\" from recovery"
                )
            )
        }
    }

    fun clearAllDeletedPlaylists() {
        if (_uiState.value.deletedPlaylists.isEmpty()) return
        prefs.edit().putString("deleted_playlists", "[]").apply()
        val s = _uiState.value.strings
        _uiState.update {
            it.copy(
                deletedPlaylists = emptyList(),
                showRecoverSheet = false,
                statusMessage = s.t(
                    "כל הפלייליסטים נמחקו לצמיתות מהשחזור",
                    "All deleted playlists permanently cleared"
                )
            )
        }
    }
    fun setShowCodeFor(item: Pair<String, String>?) = _uiState.update {
        if (item == null) {
            MultiPartQrAccumulator.clear()
            it.copy(showCodeSheetFor = null, showCodeSheetPlaylist = null, isPreparingShareLink = false, qrMultiPartProgress = null)
        } else {
            it.copy(showCodeSheetFor = item, showCodeSheetPlaylist = null, isPreparingShareLink = false)
        }
    }
    fun setEditingCoverPlaylist(id: String?) = _uiState.update { it.copy(editingCoverPlaylistId = id) }

    private fun restoreLastPlaybackSessionIfEnabled() {
        // When waking headlessly from a Home-Screen Widget click, handleWidgetCommand()
        // restores and starts playback immediately with autoPlay = true (avoids race with autoPlay = false).
        if (OmniBeatProcessAppHolder.pendingColdStartWidgetAction != null) return
        val app = getApplication<Application>()
        val ux = SonifySmartPrefsStore.ensureLoaded(app)
        if (!ux.sessionAutoRestore || _uiState.value.currentTrack != null) return
        val saved = SessionRestoreStore.loadSession(app) ?: return
        val targetTrack = saved.queue.getOrNull(saved.currentIndex) ?: return
        _uiState.update {
            it.copy(
                shuffleEnabled = saved.shuffleEnabled,
                repeatMode = saved.repeatMode
            )
        }
        playTrack(
            track = targetTrack,
            list = saved.queue,
            startAtMs = saved.positionMs,
            autoPlay = SonifyUsabilityStore.ensureLoaded(app).autoStartPlaybackOnAppLaunch
        )
    }

    private fun resolveWidgetColdStartQueue(st: UiState): Triple<List<Track>, Int, Long>? {
        val app = getApplication<Application>()
        val offlineOnly = st.settings.offlineMode
        val offIds = st.offlineTrackIds
        fun isPlayableNow(t: Track): Boolean {
            if (!offlineOnly) return true
            return t.source == StreamSource.LOCAL ||
                t.id in offIds ||
                repo.getOfflineFile(t.id).let { it.exists() && it.length() > 4096L }
        }

        // Load both the widget's synchronous snapshot AND SessionRestoreStore so we NEVER play
        // an older song than the one currently shown on the Home-Screen Widget!
        val saved = runCatching { SessionRestoreStore.loadSession(app) }.getOrNull()
        val widgetSnap = WidgetActionBridge.loadLastTrackSnapshot(app)

        if (widgetSnap != null && isPlayableNow(widgetSnap)) {
            if (saved != null && saved.queue.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        shuffleEnabled = saved.shuffleEnabled,
                        repeatMode = saved.repeatMode
                    )
                }
                val savedCur = saved.queue.getOrNull(saved.currentIndex)
                if (savedCur?.id == widgetSnap.id) {
                    return Triple(saved.queue, saved.currentIndex, saved.positionMs.coerceAtLeast(0L))
                }
                val idxInSaved = saved.queue.indexOfFirst { it.id == widgetSnap.id }
                if (idxInSaved >= 0) {
                    return Triple(saved.queue, idxInSaved, 0L)
                }
                val mergedQueue = listOf(widgetSnap) + saved.queue.filter { it.id != widgetSnap.id && isPlayableNow(it) }
                return Triple(mergedQueue, 0, 0L)
            }
            val restPool = (st.recentTracks + st.likedTracks + collectAllOfflineTracks(st))
                .distinctBy { it.id }
                .filter { it.id != widgetSnap.id && !isTrackHiddenOrSnoozed(it.id) && isPlayableNow(it) }
                .take(25)
            return Triple(listOf(widgetSnap) + restPool, 0, 0L)
        }

        // 2. Last saved playback session fallback (works even if sessionAutoRestore setting is OFF)
        if (saved != null && saved.queue.isNotEmpty()) {
            val savedTarget = saved.queue.getOrNull(saved.currentIndex)
            if (savedTarget != null && isPlayableNow(savedTarget)) {
                _uiState.update {
                    it.copy(
                        shuffleEnabled = saved.shuffleEnabled,
                        repeatMode = saved.repeatMode
                    )
                }
                return Triple(saved.queue, saved.currentIndex, saved.positionMs.coerceAtLeast(0L))
            }
            val playableSaved = saved.queue.filter(::isPlayableNow)
            if (playableSaved.isNotEmpty()) {
                return Triple(playableSaved, 0, 0L)
            }
        }

        // 3. Smart fallback chain: Recent -> Liked -> Offline -> First non-empty Playlist -> Local Audio
        val candidates = listOf(
            st.recentTracks,
            st.likedTracks,
            collectAllOfflineTracks(st),
            st.playlists.firstOrNull { it.tracks.isNotEmpty() }?.tracks.orEmpty(),
            st.localAudioTracks
        )
        for (pool in candidates) {
            val playable = pool.filter { !isTrackHiddenOrSnoozed(it.id) && isPlayableNow(it) }
            if (playable.isNotEmpty()) {
                return Triple(playable, 0, 0L)
            }
        }
        return null
    }

    /**
     * Unified handler for Home-Screen Widget Play/Pause, Next, Previous & Like actions.
     * Works seamlessly both when the app is alive AND on complete cold start when the app is closed.
     */
    fun handleWidgetCommand(action: String, isColdStart: Boolean = false) {
        val st = _uiState.value
        val cur = st.currentTrack
        val ytStreamOnlyCmd = VerifiedStreamingServersStore.ensureLoaded(getApplication()).youtubeStreamOnly &&
            !st.settings.offlineMode
        val headlessAudioOnly = !OmniBeatDynamicAppIcon.isAppCurrentlyInForeground() && !ytStreamOnlyCmd

        when (action) {
            SonifyWidget.ACTION_PLAY_PAUSE -> {
                if (cur == null) {
                    val restored = resolveWidgetColdStartQueue(st)
                    if (restored != null) {
                        val (q, idx, posMs) = restored
                        val target = q.getOrNull(idx) ?: q.first()
                        playTrack(
                            track = target,
                            list = q,
                            startAtMs = posMs,
                            autoPlay = true,
                            forceAudioOnly = headlessAudioOnly
                        )
                    } else {
                        // Last resort on cold start before local scan finishes: scan device audio synchronously on IO
                        viewModelScope.launch {
                            val found = withContext(Dispatchers.IO) { repo.searchLocalAudio("") }
                            if (found.isNotEmpty()) {
                                _uiState.update { it.copy(localAudioTracks = found) }
                                playTrack(found.first(), found, autoPlay = true, forceAudioOnly = headlessAudioOnly)
                            }
                        }
                    }
                    return
                }
                val playerDeadOrIdle = audioEngine.hasFatalPlaybackErrorOrIdle()
                val activelyResolvingNow = st.isResolvingStream &&
                    (activeResolveTrackJob?.isActive == true || activeErrorRetryJob?.isActive == true)
                if (isColdStart) {
                    if (!audioEngine.isActuallyPlaying()) {
                        if (headlessAudioOnly && (st.isVideoMode || (st.isUsingWebEngine && !ytStreamOnlyCmd))) {
                            playTrack(cur, st.queue.ifEmpty { listOf(cur) }, startAtMs = st.positionMs, autoPlay = true, forceAudioOnly = true)
                        } else if (playerDeadOrIdle || (st.isResolvingStream && !audioEngine.isPlaybackDesired())) {
                            resolvedStreamCache.remove(cur.id)
                            PlaybackDiskManager.invalidateResolvedStream(getApplication(), cur.id)
                            InnerTubeTurboStreamEngine.markStreamSlowAndEvict(cur.id, st.resolvedStreams?.codecLabel)
                            playTrack(cur, st.queue.ifEmpty { listOf(cur) }, startAtMs = st.positionMs, autoPlay = true, forceAudioOnly = headlessAudioOnly)
                        } else {
                            setPlayingExplicit(true)
                        }
                    }
                } else {
                    val currentlyActive = !playerDeadOrIdle && (
                        audioEngine.isActuallyPlaying() ||
                            audioEngine.isPlaybackDesired() ||
                            activelyResolvingNow ||
                            st.isFindingVideoClip
                        )
                    if (currentlyActive) {
                        setPlayingExplicit(false)
                    } else if (playerDeadOrIdle || (headlessAudioOnly && (st.isVideoMode || (st.isUsingWebEngine && !ytStreamOnlyCmd)))) {
                        resolvedStreamCache.remove(cur.id)
                        PlaybackDiskManager.invalidateResolvedStream(getApplication(), cur.id)
                        InnerTubeTurboStreamEngine.markStreamSlowAndEvict(cur.id, st.resolvedStreams?.codecLabel)
                        playTrack(cur, st.queue.ifEmpty { listOf(cur) }, startAtMs = st.positionMs, autoPlay = true, forceAudioOnly = headlessAudioOnly)
                    } else {
                        setPlayingExplicit(true)
                    }
                }
            }

            SonifyWidget.ACTION_NEXT -> {
                if (cur == null || st.queue.isEmpty()) {
                    val restored = resolveWidgetColdStartQueue(st) ?: return
                    val (q, idx, _) = restored
                    val nextIdx = if (q.size > 1) (idx + 1) % q.size else 0
                    playTrack(q[nextIdx], q, startAtMs = 0L, autoPlay = true, forceAudioOnly = headlessAudioOnly)
                } else if (st.queue.size <= 1) {
                    val fallbackPool = (listOf(cur) + st.recentTracks + st.likedTracks + collectAllOfflineTracks(st))
                        .distinctBy { it.id }
                        .filter { !st.settings.offlineMode || it.id in st.offlineTrackIds || it.source == StreamSource.LOCAL }
                    if (fallbackPool.size > 1) {
                        playTrack(fallbackPool[1], fallbackPool, startAtMs = 0L, autoPlay = true, forceAudioOnly = headlessAudioOnly)
                    } else {
                        skipNext()
                    }
                } else {
                    skipNext()
                }
            }

            SonifyWidget.ACTION_PREV -> {
                if (cur == null || st.queue.isEmpty()) {
                    val restored = resolveWidgetColdStartQueue(st) ?: return
                    val (q, idx, _) = restored
                    val prevIdx = if (q.size > 1) (idx - 1 + q.size) % q.size else 0
                    playTrack(q[prevIdx], q, startAtMs = 0L, autoPlay = true, forceAudioOnly = headlessAudioOnly)
                } else if (st.queue.size <= 1 && st.positionMs <= 3_000L) {
                    val fallbackPool = (listOf(cur) + st.recentTracks + st.likedTracks + collectAllOfflineTracks(st))
                        .distinctBy { it.id }
                        .filter { !st.settings.offlineMode || it.id in st.offlineTrackIds || it.source == StreamSource.LOCAL }
                    if (fallbackPool.size > 1) {
                        playTrack(fallbackPool.last(), fallbackPool, startAtMs = 0L, autoPlay = true, forceAudioOnly = headlessAudioOnly)
                    } else {
                        skipPrevious()
                    }
                } else {
                    skipPrevious()
                }
            }

            SonifyWidget.ACTION_LIKE -> {
                val target = cur ?: resolveWidgetColdStartQueue(st)?.let { (q, idx, _) -> q.getOrNull(idx) }
                if (target != null) {
                    toggleLike(target)
                }
            }
        }
    }

    fun reloadAllStateAfterBackupRestore() {
        val app = getApplication<Application>()
        SonifySmartPrefsStore.reloadFromDisk(app)
        loadSavedState()
        _uiState.update {
            it.copy(
                coverRefreshKey = it.coverRefreshKey + 1,
                storageRefreshKey = it.storageRefreshKey + 1
            )
        }
        refreshHomeContent(forceRefresh = true)
        pushWidgetQuickTiles()
    }

    fun toggleEpisodePlayed(track: Track) {
        val nowPlayed = PlayedEpisodesStore.toggle(getApplication(), track.id)
        if (nowPlayed) {
            clearPodcastProgressForTrack(track.id)
        }
        val s = _uiState.value.strings
        notifyStatus(
            if (nowPlayed) s.t("הפרק סומן כנשמע ✓", "Marked episode as played ✓")
            else s.t("הפרק סומן כלא נשמע", "Marked episode as unplayed")
        )
    }

    fun toggleSaveAlbum(album: Playlist) {
        val savedNow = SavedAlbumsStore.toggleSave(getApplication(), album)
        val s = _uiState.value.strings
        notifyStatus(
            if (savedNow) s.t("האלבום \"${album.name}\" נשמר בספרייה ✓", "Saved \"${album.name}\" to Library ✓")
            else s.t("האלבום \"${album.name}\" הוסר מהספרייה", "Removed \"${album.name}\" from Library")
        )
    }

    fun markAllPodcastEpisodesPlayed(tracks: List<Track>) {
        val ids = tracks.filter { it.isPodcastOrAudiobook }.map { it.id }
        val count = PlayedEpisodesStore.markAllPlayed(getApplication(), ids)
        ids.forEach { clearPodcastProgressForTrack(it) }
        val s = _uiState.value.strings
        notifyStatus(
            if (count > 0) s.t("$count פרקים סומנו כנשמעו ✓", "Marked $count episodes as played ✓")
            else s.t("כל הפרקים כבר מסומנים כנשמעו", "All episodes are already marked played")
        )
    }

    fun isTrackQueuedForSwipeRemove(trackId: String): Boolean {
        val st = _uiState.value
        val curIdx = st.currentIndex
        return st.queue.indices.any { i -> i != curIdx && st.queue[i].id == trackId }
    }

    fun addTrackToQueueAllowDuplicate(track: Track) {
        val beforeState = _uiState.value
        val s = beforeState.strings
        if (beforeState.queue.isEmpty() || beforeState.currentTrack == null) {
            addToQueue(track)
            return
        }
        val beforeCount = beforeState.queue.count { it.id == track.id }
        addToQueue(track)

        val afterState = _uiState.value
        val afterCount = afterState.queue.count { it.id == track.id }
        if (afterCount <= beforeCount) {
            // If addToQueue deduplicated the track, explicitly append a second copy so a quick swipe always queues again
            val updatedQueue = afterState.queue + track
            val newCount = beforeCount + 1
            _uiState.update { cur ->
                cur.copy(
                    queue = updatedQueue,
                    statusMessage = s.t(
                        "נוסף שוב לתור ההשמעה (×$newCount): ${track.title}",
                        "Added to queue again (×$newCount): ${track.title}"
                    )
                )
            }
            audioEngine.updateMediaSessionQueue(updatedQueue, s.t("תור ההשמעה", "Up Next"))
        } else if (beforeCount >= 1) {
            _uiState.update { cur ->
                cur.copy(
                    statusMessage = s.t(
                        "נוסף שוב לתור ההשמעה (×$afterCount): ${track.title}",
                        "Added to queue again (×$afterCount): ${track.title}"
                    )
                )
            }
        }
    }

    fun removeTrackFromQueueBySwipe(track: Track) {
        val st = _uiState.value
        val s = st.strings
        val curQueue = st.queue.toMutableList()
        if (curQueue.isEmpty()) return

        val curIdx = st.currentIndex
        // Prefer removing the latest upcoming occurrence first, then any non-playing occurrence
        val upcomingIdx = curQueue.indices.lastOrNull { i -> i > curIdx && curQueue[i].id == track.id }
        val otherIdx = curQueue.indices.lastOrNull { i -> i != curIdx && curQueue[i].id == track.id }
        val removeIdx = upcomingIdx ?: otherIdx ?: return

        curQueue.removeAt(removeIdx)
        val newCurrentIdx = when {
            curQueue.isEmpty() -> -1
            curIdx < 0 -> curIdx
            removeIdx < curIdx -> (curIdx - 1).coerceAtLeast(0)
            else -> curIdx.coerceAtMost(curQueue.lastIndex)
        }
        val remainingQueued = curQueue.indices.count { i -> i != newCurrentIdx && curQueue[i].id == track.id }
        val statusMsg = if (remainingQueued > 0) {
            s.t(
                "הוסר מופע אחד מתור ההשמעה (נשארו $remainingQueued): ${track.title}",
                "Removed one from queue ($remainingQueued left): ${track.title}"
            )
        } else {
            s.t(
                "הוסר מתור ההשמעה: ${track.title}",
                "Removed from queue: ${track.title}"
            )
        }
        _uiState.update { cur ->
            cur.copy(
                queue = curQueue,
                currentIndex = newCurrentIdx,
                statusMessage = statusMsg
            )
        }
        audioEngine.updateMediaSessionQueue(curQueue, s.t("תור ההשמעה", "Up Next"))
    }

    fun reverseUpcomingQueue() {
        val st = _uiState.value
        val s = st.strings
        if (st.queue.size <= 2 || st.currentIndex !in st.queue.indices) {
            notifyStatus(s.t("אין מספיק שירים הבאים בתור להיפוך", "Not enough upcoming tracks to reverse"))
            return
        }
        val prefix = st.queue.take(st.currentIndex + 1)
        val upcoming = st.queue.drop(st.currentIndex + 1)
        if (upcoming.size < 2) {
            notifyStatus(s.t("אין מספיק שירים הבאים בתור להיפוך", "Not enough upcoming tracks to reverse"))
            return
        }
        val newQueue = prefix + upcoming.reversed()
        _uiState.update {
            it.copy(
                queue = newQueue,
                statusMessage = s.t("סדר השירים הבאים בתור התהפך (${upcoming.size})", "Reversed ${upcoming.size} upcoming tracks")
            )
        }
        audioEngine.updateMediaSessionQueue(newQueue, s.t("תור ההשמעה", "Up Next"))
    }

    fun stopAndClearPlayback() {
        val st = _uiState.value
        val s = st.strings
        val cur = st.currentTrack
        if (cur != null && cur.isPodcastOrAudiobook && st.positionMs > 0L) {
            savePodcastProgress(cur.id, st.positionMs, forceDisk = true)
        }
        StreamedPodcastPlayerController.close()
        WorkoutPlayerController.clearSession()
        ComedyClubController.clearSession()
        audioEngine.stopImmediately()
        MediaPillBridge.stop(getApplication())
        SonifyWidgetPlaybackService.stopKeepAliveIfForegrounded(getApplication())
        val isLikedCleared = cur != null && st.likedTracks.any { it.id == cur.id }
        WidgetActionBridge.updateWidget(
            context = getApplication(),
            title = cur?.title ?: "OmniBeat",
            artist = cur?.artist ?: st.strings.t("לחץ להפעלה", "Tap to play"),
            artworkUrl = cur?.artworkUrl.orEmpty(),
            isPlaying = false,
            isLiked = isLikedCleared,
            permille = 0,
            trackId = cur?.id.orEmpty()
        )
        AbLoopManager.clear()
        SmartSleepByTracksManager.clear()
        TrackRepeatCounterManager.clear()
        _uiState.update {
            it.copy(
                queue = emptyList(),
                currentIndex = -1,
                currentTrack = null,
                isPlaying = false,
                isResolvingStream = false,
                isPlayerBuffering = false,
                isVideoMode = false,
                showNowPlaying = false,
                positionMs = 0L,
                durationMs = 0L,
                lyrics = emptyList(),
                nowPlayingExtras = null,
                sleepMinutesLeft = null,
                sleepEndOfTrack = false,
                statusMessage = s.t("ההשמעה הופסקה והנגן נסגר", "Playback stopped & player dismissed")
            )
        }
    }

    fun shuffleUpcomingQueue() {
        val st = _uiState.value
        val s = st.strings
        if (st.queue.size <= 2 || st.currentIndex !in st.queue.indices) {
            notifyStatus(s.t("אין מספיק שירים הבאים בתור לערבוב", "Not enough upcoming tracks to shuffle"))
            return
        }
        val prefix = st.queue.take(st.currentIndex + 1)
        val upcoming = st.queue.drop(st.currentIndex + 1)
        if (upcoming.size < 2) {
            notifyStatus(s.t("אין מספיק שירים הבאים בתור לערבוב", "Not enough upcoming tracks to shuffle"))
            return
        }
        val shuffledUpcoming = upcoming.shuffled()
        val newQueue = prefix + shuffledUpcoming
        _uiState.update {
            it.copy(
                queue = newQueue,
                statusMessage = s.t("השירים הבאים בתור עורבבו (${shuffledUpcoming.size})", "Shuffled ${shuffledUpcoming.size} upcoming tracks")
            )
        }
        audioEngine.updateMediaSessionQueue(newQueue, s.t("תור ההשמעה", "Up Next"))
    }

    fun spreadAndDedupeUpcomingQueue() {
        val st = _uiState.value
        val s = st.strings
        if (st.queue.size <= 2 || st.currentIndex !in st.queue.indices) {
            notifyStatus(s.t("יש צורך בלפחות 3 שירים בתור לארגון חכם", "Need at least 3 tracks in queue"))
            return
        }
        val prefix = st.queue.take(st.currentIndex + 1)
        val upcoming = st.queue.drop(st.currentIndex + 1)
        val res = SmartQueueSpreadHelper.dedupeAndSpreadUpcoming(upcoming, st.currentTrack?.artist)
        _uiState.update {
            it.copy(
                queue = prefix + res.organized,
                statusMessage = if (res.duplicatesRemoved > 0) {
                    s.t("התור פוזר לפי אמנים והוסרו ${res.duplicatesRemoved} כפילויות!", "Artists spread & ${res.duplicatesRemoved} duplicates removed!")
                } else {
                    s.t("התור פוזר חכם — אין רצף כפול של אותו אמן", "Queue spread — no consecutive same-artist clusters")
                }
            )
        }
    }

    fun applyEnergyFlowToQueue() {
        val st = _uiState.value
        val s = st.strings
        if (st.queue.size <= 2 || st.currentIndex !in st.queue.indices) {
            notifyStatus(s.t("יש צורך בלפחות 3 שירים בתור לסידור עקומת אנרגיה", "Need at least 3 tracks in queue for Energy Flow"))
            return
        }
        val prefix = st.queue.take(st.currentIndex + 1)
        val upcoming = st.queue.drop(st.currentIndex + 1)
        if (upcoming.size < 2) {
            notifyStatus(s.t("התור הבא קצר מדי לסידור אנרגיה", "Not enough upcoming tracks for Energy Flow"))
            return
        }
        val arranged = EnergyFlowOrganizer.arrangeEnergyFlow(upcoming, keepFirstTrackFixed = false)
        _uiState.update {
            it.copy(
                queue = prefix + arranged,
                statusMessage = s.t("התור סודר לפי עקומת אנרגיה (חימום ← שיא ← הרגעה)", "Queue arranged by Energy Flow (Warmup -> Peak -> Cooldown)")
            )
        }
    }

    fun replacePlaylistTracks(playlistId: String, updatedTracks: List<Track>, statusMsg: String) {
        val currentList = _uiState.value.playlists
        val updatedPlaylists = currentList.map { pl ->
            if (pl.id == playlistId) pl.copy(tracks = updatedTracks) else pl
        }
        prefs.edit().putString("playlists", AppStatePersistence.encodePlaylists(updatedPlaylists)).apply()
        _uiState.update { st ->
            val refreshedOpen = if (st.openedPlaylist?.id == playlistId) {
                st.openedPlaylist.copy(tracks = updatedTracks)
            } else st.openedPlaylist
            st.copy(
                playlists = updatedPlaylists,
                openedPlaylist = refreshedOpen,
                statusMessage = statusMsg
            )
        }
    }

    fun restoreTrackInPlaylist(playlistId: String, track: Track, index: Int) {
        val s = _uiState.value.strings
        val target = _uiState.value.playlists.firstOrNull { it.id == playlistId } ?: return
        if (target.tracks.any { it.id == track.id }) return
        val mutable = target.tracks.toMutableList()
        mutable.add(index.coerceIn(0, mutable.size), track)
        replacePlaylistTracks(
            playlistId = playlistId,
            updatedTracks = mutable,
            statusMsg = s.t("\"${track.title}\" הוחזר לפלייליסט", "Restored \"${track.title}\" to playlist")
        )
    }

    fun restoreQueueSnapshot(savedQueue: List<Track>, savedIndex: Int) {
        if (savedQueue.isEmpty()) return
        val s = _uiState.value.strings
        val safeIdx = savedIndex.coerceIn(0, savedQueue.lastIndex)
        _uiState.update { st ->
            st.copy(
                queue = savedQueue,
                currentIndex = safeIdx,
                statusMessage = s.t("התור שוחזר (${savedQueue.size} שירים)", "Queue restored (${savedQueue.size} tracks)")
            )
        }
        audioEngine.updateMediaSessionQueue(savedQueue, s.t("תור ההשמעה", "Up Next"))
    }

    fun openPlaylist(playlist: Playlist?) = _uiState.update {
        it.copy(
            openedPlaylist = playlist,
            openedArtist = null,
            openedArtistProfile = null,
            openedLiveEvent = if (playlist != null) null else it.openedLiveEvent,
            openedCategoryHub = if (playlist != null) null else it.openedCategoryHub,
            showSettings = false
        )
    }

    fun closeArtistPage() = _uiState.update { it.copy(openedArtist = null, openedArtistProfile = null) }
    fun openTrackOptions(track: Track?) = _uiState.update { it.copy(trackForOptions = track) }
    fun clearStatus() = _uiState.update { it.copy(statusMessage = null) }

    fun getArtistPortraitFromState(artistName: String, state: UiState): String {
        val normKey = repo.normalizeArtistPhotoKey(artistName)
        return state.artistPhotoUrls[normKey]
            ?: state.artistPhotoUrls[artistName.trim().lowercase()]
            ?: repo.getCachedArtistPhotoUrl(artistName)
    }

    fun prefetchArtistPhotos(artistNames: List<String>) {
        val stCur = _uiState.value
        val legacyNet = NetworkUsageModeStore.isLegacyEnabled(getApplication())
        if (stCur.settings.offlineMode || (!legacyNet && stCur.settings.dataSaver) || artistNames.isEmpty()) return
        val existing = stCur.artistPhotoUrls
        val nowMs = System.currentTimeMillis()
        val onWifi = repo.isOnWifi()
        val maxBatchTotal = when {
            legacyNet -> 12
            onWifi -> 8
            else -> 4
        }
        val toFetch = artistNames
            .map { it.trim() }
            .filter {
                it.length >= 2 &&
                    !it.equals("YouTube", true) &&
                    !it.equals("Various Artists", true) &&
                    !it.contains("unknown", true) &&
                    it != "אמן לא ידוע" &&
                    it != "אמן"
            }
            .distinctBy { repo.normalizeArtistPhotoKey(it) }
            .filter { name ->
                val k = repo.normalizeArtistPhotoKey(name)
                val recentlyFailed = !legacyNet && (failedArtistPhotoKeys[k] ?: 0L).let { it > 0L && (nowMs - it) < 12L * 3_600_000L }
                k.isNotBlank() && existing[k].isNullOrBlank() && !recentlyFailed && pendingArtistPhotoKeys.add(k)
            }
            .take(maxBatchTotal)
        if (toFetch.isEmpty()) return

        viewModelScope.launch(Dispatchers.IO) {
            val resolvedMap = mutableMapOf<String, String>()
            for (batch in toFetch.chunked(if (legacyNet || onWifi) 4 else 2)) {
                val results = coroutineScope {
                    batch.map { name ->
                        async {
                            val k = repo.normalizeArtistPhotoKey(name)
                            try {
                                val url = runCatching { repo.fetchArtistPhotoUrl(name) }.getOrDefault("")
                                Triple(k, name.trim().lowercase(), url)
                            } finally {
                                pendingArtistPhotoKeys.remove(k)
                            }
                        }
                    }.awaitAll()
                }
                results.forEach { (normK, rawK, url) ->
                    if (url.isNotBlank()) {
                        failedArtistPhotoKeys.remove(normK)
                        resolvedMap[normK] = url
                        if (rawK.isNotBlank() && rawK != normK) resolvedMap[rawK] = url
                    } else {
                        failedArtistPhotoKeys[normK] = System.currentTimeMillis()
                    }
                }
                if (resolvedMap.isNotEmpty()) {
                    val snap = HashMap(resolvedMap)
                    _uiState.update { cur ->
                        cur.copy(artistPhotoUrls = cur.artistPhotoUrls + snap)
                    }
                }
            }
        }
    }
    fun clearLyricsTranslateError() = _uiState.update { it.copy(lyricsTranslateError = null) }
    fun setLyricsFontScale(scale: Float) = _uiState.update { it.copy(lyricsFontScale = scale.coerceIn(0.8f, 1.5f)) }

    fun setHomeFilter(filter: HomeFilter) { _uiState.update { it.copy(homeFilter = filter) }; refreshHomeContent() }
    fun setSearchMode(mode: SearchMode, triggerSearch: Boolean = true) {
        _uiState.update { it.copy(searchMode = mode) }
        if (triggerSearch && _uiState.value.searchQuery.isNotBlank()) performSearch()
    }
    fun setLibraryFilter(filter: LibraryFilter) = _uiState.update { it.copy(libraryFilter = filter, selectedFolderId = null) }
    fun setLibrarySort(sort: LibrarySort) = _uiState.update { it.copy(librarySort = sort) }
    fun onLibrarySearchChange(q: String) = _uiState.update { it.copy(librarySearchQuery = q) }
    fun toggleLibraryGrid() = _uiState.update { it.copy(libraryGridView = !it.libraryGridView) }
    fun selectFolder(id: String?) = _uiState.update { it.copy(selectedFolderId = id) }

    fun updateSettings(rawNewSettings: AppSettings) {
        val src = rawNewSettings.streamSource
        val newSettings = rawNewSettings.copy(
            wifiQuality = src.clampQuality(rawNewSettings.wifiQuality),
            cellularQuality = src.clampQuality(rawNewSettings.cellularQuality),
            downloadQuality = src.clampQuality(rawNewSettings.downloadQuality),
            playbackDiskLimitMb = rawNewSettings.playbackDiskLimitMb.coerceIn(
                PlaybackDiskManager.MIN_LIMIT_MB,
                PlaybackDiskManager.MAX_LIMIT_MB
            )
        )
        val prev = _uiState.value.settings
        val qualityChanged = newSettings.wifiQuality != prev.wifiQuality ||
            newSettings.cellularQuality != prev.cellularQuality ||
            newSettings.dataSaver != prev.dataSaver
        if (qualityChanged) {
            resolvedStreamCache.clear()
            InnerTubeTurboStreamEngine.clearCache()
            PlaybackDiskManager.clearWarmStreamIndex(getApplication())
        }
        val sourceChanged = newSettings.streamSource != prev.streamSource ||
            newSettings.offlineMode != prev.offlineMode ||
            newSettings.language != prev.language ||
            newSettings.showYoutubePlaylistsHome != prev.showYoutubePlaylistsHome

        if (_uiState.value.isVideoMode && (
                newSettings.offlineMode ||
                (newSettings.audioOnlyPodcasts && _uiState.value.currentTrack?.isPodcastOrAudiobook == true)
            )
        ) {
            _uiState.update { it.copy(isVideoMode = false, isFindingVideoClip = false) }
        }

        val providerOrKeyChanged = newSettings.aiProvider != prev.aiProvider || newSettings.geminiApiKey != prev.geminiApiKey
        val coverPrefsChanged = newSettings.aiUniqueCovers != prev.aiUniqueCovers ||
            newSettings.aiGenerateCoversApi != prev.aiGenerateCoversApi ||
            newSettings.playlistCoverStyle != prev.playlistCoverStyle

        _uiState.update {
            it.copy(
                settings = newSettings,
                aiTestResult = if (providerOrKeyChanged || newSettings.aiModelId != prev.aiModelId) null else it.aiTestResult,
                liveAiModels = if (providerOrKeyChanged) emptyList() else it.liveAiModels,
                aiModelsError = if (providerOrKeyChanged) null else it.aiModelsError,
                coverRefreshKey = if (coverPrefsChanged) it.coverRefreshKey + 1 else it.coverRefreshKey,
                storageRefreshKey = if (newSettings.playbackDiskLimitMb != prev.playbackDiskLimitMb) it.storageRefreshKey + 1 else it.storageRefreshKey
            )
        }
        AmbientSoundscapeEngine.setOfflineMode(newSettings.offlineMode)
        applyEffectiveAudioSettings()
        if (!newSettings.enableTopMediaPill) {
            MediaPillBridge.stop(getApplication())
        } else if (newSettings.enableTopMediaPill && !prev.enableTopMediaPill) {
            _uiState.value.currentTrack?.let { trk -> syncTopMediaPill(trk, audioEngine.isCurrentlyPlaying(), force = true) }
        }

        if (newSettings.privateSession != prev.privateSession) {
            SpotifyPremiumExtrasStore.markPrivateSessionChanged(getApplication(), newSettings.privateSession)
        }
        if (newSettings.playbackSpeed != prev.playbackSpeed) {
            val activeTrk = _uiState.value.currentTrack
            if (activeTrk?.isPodcastOrAudiobook == true && SonifyPlusExperiencesStore.ensureLoaded(getApplication()).perShowPodcastSpeedEnabled) {
                SonifyPlusExperiencesStore.saveSpeedForShow(getApplication(), activeTrk.artist, newSettings.playbackSpeed)
            }
        }
        AppStatePersistence.saveSettings(prefs, newSettings)
        if (newSettings.language != prev.language || newSettings.offlineMode != prev.offlineMode) {
            SonifyAppShortcuts.publishDynamicShortcuts(getApplication(), _uiState.value)
        }
        SonifyNotificationsEngine.onSettingsChanged(getApplication(), this, prev, newSettings)
        if (sourceChanged) {
            categoryHubCache.clear()
            liveEventsCache.clear()
            val mustForceHome = newSettings.streamSource != prev.streamSource ||
                newSettings.showYoutubePlaylistsHome != prev.showYoutubePlaylistsHome
            refreshHomeContent(forceRefresh = mustForceHome)
        }
    }

    fun testAiApiConnection() {
        if (_uiState.value.isTestingAiApi) return
        _uiState.update { it.copy(isTestingAiApi = true, aiTestResult = null) }
        viewModelScope.launch {
            val res = repo.testAiConnection(_uiState.value.settings)
            _uiState.update { it.copy(isTestingAiApi = false, aiTestResult = res, statusMessage = res.second) }
        }
    }

    fun fetchLiveAiModels() {
        if (_uiState.value.isFetchingAiModels) return
        _uiState.update { it.copy(isFetchingAiModels = true, aiModelsError = null) }
        viewModelScope.launch {
            val (models, err) = repo.aiClient.fetchAvailableModels(_uiState.value.settings)
            val s = _uiState.value.strings
            _uiState.update {
                it.copy(
                    isFetchingAiModels = false,
                    liveAiModels = models,
                    aiModelsError = err,
                    statusMessage = if (models.isNotEmpty()) s.t("נטענו ${models.size} מודלים חיים מה-API!", "Loaded ${models.size} live models!") else err
                )
            }
        }
    }

    fun clearLyricsCache() {
        repo.clearLyricsCache()
        translatedLyricsCache.clear()
        _uiState.update { it.copy(statusMessage = it.strings.t("מטמון מילות השירים נוקה", "Lyrics cache cleared")) }
    }

    fun startGentleFadeOutNow() {
        val app = getApplication<Application>()
        val cfg = BedtimeFadeOutStore.ensureLoaded(app)
        val st = _uiState.value
        val s = st.strings
        if (!st.isPlaying) {
            notifyStatus(s.t("אין כרגע השמעה פעילה לעמעום", "No active playback to fade out"))
            return
        }
        gentleFadeJob?.cancel()
        val startVol = audioEngine.getSystemVolumeFraction().coerceIn(0.08f, 1f)
        val fadeSec = cfg.fadeDurationSec.coerceIn(10, 90)
        BedtimeFadeOutStore.beginFade(startVol, fadeSec)
        notifyStatus(s.t("עמעום שינה הדרגתי החל (${fadeSec} שניות)...", "Gentle sleep fade-out started (${fadeSec}s)..."))
        gentleFadeJob = viewModelScope.launch {
            val steps = (fadeSec * 2).coerceAtLeast(10)
            for (step in 1..steps) {
                delay(500L)
                if (!_uiState.value.isPlaying) {
                    BedtimeFadeOutStore.clearActiveFadeOnly()
                    return@launch
                }
                val frac = (1f - (step.toFloat() / steps.toFloat())).coerceIn(0f, 1f)
                audioEngine.setSystemVolumeFraction(startVol * frac)
            }
            BedtimeFadeOutStore.clearActiveFadeOnly()
            setPlayingExplicit(false)
            notifyStatus(s.t("ההשמעה נעצרה בעדינות (הווליום ישוחזר בלחיצה הבאה על Play)", "Playback gently paused (volume restores on next Play)"))
        }
    }

    fun setCurrentTrackTrimStart() {
        val st = _uiState.value
        val cur = st.currentTrack ?: return
        val s = st.strings
        val pos = st.positionMs.coerceAtLeast(0L)
        TrackTrimStore.upsertTrim(getApplication(), cur, startMs = pos)
        notifyStatus(s.t("תחילת השיר נקבעה ל-${formatSonifyTimestamp(pos)}", "Track intro trim set to ${formatSonifyTimestamp(pos)}"))
    }

    fun setCurrentTrackTrimEnd() {
        val st = _uiState.value
        val cur = st.currentTrack ?: return
        val s = st.strings
        val pos = st.positionMs.coerceAtLeast(0L)
        if (pos < 5_000L) {
            notifyStatus(s.t("התקדם לפחות ל-0:05 כדי לקבוע סיום מותאם", "Seek past 0:05 to set custom outro trim"))
            return
        }
        TrackTrimStore.upsertTrim(getApplication(), cur, endMs = pos)
        notifyStatus(s.t("סיום השיר נקבע ל-${formatSonifyTimestamp(pos)}", "Track outro trim set to ${formatSonifyTimestamp(pos)}"))
    }

    fun clearTrackTrim(trackId: String) {
        TrackTrimStore.removeTrim(getApplication(), trackId)
        notifyStatus(_uiState.value.strings.t("חיתוך הפתיח/סיום הוסר", "Track intro/outro trim cleared"))
    }

    fun saveCurrentMomentBookmark(label: String = "") {
        val st = _uiState.value
        val cur = st.currentTrack ?: return
        val s = st.strings
        SonifyMomentPinsStore.addPin(getApplication(), cur, st.positionMs, label)
        notifyStatus(s.t("סימנייה נשמרה ב-${formatSonifyTimestamp(st.positionMs)}", "Bookmark saved at ${formatSonifyTimestamp(st.positionMs)}"))
    }

    fun cleanAllPlaylistDuplicates() {
        val st = _uiState.value
        val s = st.strings
        val report = PlaylistHealthScanner.scanAll(st.playlists, st.offlineTrackIds, st.hiddenTrackIds)
        val dirtyMap = report.filter { it.totalRemovable > 0 }.associateBy { it.playlist.id }
        if (dirtyMap.isEmpty()) {
            notifyStatus(s.t("כל הפלייליסטים כבר נקיים מכפילויות", "All playlists are already clean"))
            return
        }
        val totalRemoved = dirtyMap.values.sumOf { it.totalRemovable }
        val updatedPlaylists = st.playlists.map { pl ->
            dirtyMap[pl.id]?.let { entry -> pl.copy(tracks = entry.cleanedTracks) } ?: pl
        }
        prefs.edit().putString("playlists", AppStatePersistence.encodePlaylists(updatedPlaylists)).apply()
        _uiState.update { cur ->
            val refreshedOpen = cur.openedPlaylist?.let { open ->
                dirtyMap[open.id]?.let { entry -> open.copy(tracks = entry.cleanedTracks) } ?: open
            }
            cur.copy(
                playlists = updatedPlaylists,
                openedPlaylist = refreshedOpen,
                statusMessage = s.t(
                    "נוקו $totalRemoved כפילויות/חסומים מ-${dirtyMap.size} פלייליסטים!",
                    "Cleaned $totalRemoved duplicates/blocked tracks across ${dirtyMap.size} playlists!"
                )
            )
        }
    }

    fun createPlaylistFromFreeTextTracks(customName: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val st = _uiState.value
        val s = st.strings
        val cleanName = customName.trim().ifBlank {
            s.t("פלייליסט מיובא (${tracks.size})", "Imported List (${tracks.size})")
        }
        val pl = Playlist(
            name = cleanName,
            creator = effectiveJamName(),
            description = s.t("יובא חכם מטקסט חופשי (${tracks.size} שירים)", "Imported from free text (${tracks.size} tracks)"),
            coverUrl = tracks.first().artworkUrl,
            tracks = tracks
        )
        savePlaylists(listOf(pl) + st.playlists)
        _uiState.update {
            it.copy(
                showSettings = false,
                openedPlaylist = pl,
                selectedTab = MainTab.LIBRARY,
                statusMessage = s.t("הפלייליסט \"$cleanName\" נוצר עם ${tracks.size} שירים!", "Created \"$cleanName\" with ${tracks.size} songs!")
            )
        }
    }

    fun setSpeedMemoryForCurrentTrack(speed: Float) {
        val st = _uiState.value
        val cur = st.currentTrack ?: return
        val s = st.strings
        TrackSpeedMemoryStore.setSpeedForTrack(getApplication(), cur, speed)
        applyEffectiveAudioSettings()
        val label = if (kotlin.math.abs(speed - 1.0f) < 0.02f) {
            s.t("מהירות השיר חזרה לרגיל (1.0x)", "Track speed reset to 1.0x")
        } else {
            val formatted = String.format(java.util.Locale.US, "%.2fx", speed).replace(".00", ".0")
            s.t("נשמרה מהירות $formatted עבור ${cur.title}", "Saved $formatted speed for ${cur.title}")
        }
        notifyStatus(label)
    }

    fun removeTrackSpeedMemory(trackId: String) {
        TrackSpeedMemoryStore.removeSpeedRule(getApplication(), trackId)
        applyEffectiveAudioSettings()
        notifyStatus(_uiState.value.strings.t("מהירות השיר הוסרה", "Saved track speed removed"))
    }

    fun clearAllTrackSpeedMemory() {
        TrackSpeedMemoryStore.clearAll(getApplication())
        applyEffectiveAudioSettings()
        notifyStatus(_uiState.value.strings.t("כל חוקי מהירות השירים נוקו", "All per-track speed rules cleared"))
    }

    fun saveCurrentQueueAsSnapshot(customName: String = "") {
        val st = _uiState.value
        val s = st.strings
        if (st.queue.isEmpty()) {
            notifyStatus(s.t("אין כרגע תור השמעה לשמירה", "No active queue to save"))
            return
        }
        val snap = SavedQueueSnapshotsStore.saveSnapshot(
            context = getApplication(),
            name = customName,
            tracks = st.queue,
            currentIndex = st.currentIndex,
            positionMs = st.positionMs
        )
        if (snap != null) {
            notifyStatus(s.t("התור \"${snap.name}\" נשמר (${snap.tracks.size} שירים)", "Saved queue \"${snap.name}\" (${snap.tracks.size} tracks)"))
        }
    }

    fun restoreSavedQueueSnapshot(snap: SavedQueueSnapshot) {
        if (snap.tracks.isEmpty()) return
        val s = _uiState.value.strings
        val safeIdx = snap.currentIndex.coerceIn(0, snap.tracks.lastIndex)
        val target = snap.tracks[safeIdx]
        _uiState.update { it.copy(showSettings = false) }
        playTrack(
            track = target,
            list = snap.tracks,
            startAtMs = snap.positionMs,
            autoPlay = true
        )
        notifyStatus(s.t("התור \"${snap.name}\" שוחזר (${formatSonifyTimestamp(snap.positionMs)})", "Resumed queue \"${snap.name}\" (${formatSonifyTimestamp(snap.positionMs)})"))
    }

    fun createSmartRulePlaylist(customName: String, description: String, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val st = _uiState.value
        val s = st.strings
        val cleanName = customName.trim().ifBlank { s.t("פלייליסט חכם", "Smart Playlist") }
        val pl = Playlist(
            name = cleanName,
            creator = effectiveJamName(),
            description = description,
            coverUrl = tracks.first().artworkUrl,
            tracks = tracks
        )
        savePlaylists(listOf(pl) + st.playlists)
        _uiState.update {
            it.copy(
                showSettings = false,
                openedPlaylist = pl,
                selectedTab = MainTab.LIBRARY,
                statusMessage = s.t("הפלייליסט \"$cleanName\" נוצר עם ${tracks.size} שירים!", "Created \"$cleanName\" with ${tracks.size} tracks!")
            )
        }
    }

    fun splitTracksIntoChunkPlaylists(baseName: String, tracks: List<Track>, chunkSize: Int) {
        if (tracks.isEmpty()) return
        val st = _uiState.value
        val s = st.strings
        val safeChunk = chunkSize.coerceIn(5, 200)
        val chunks = tracks.chunked(safeChunk)
        if (chunks.size < 2) {
            notifyStatus(s.t("אין מספיק שירים לפיצול לחלקים של $safeChunk", "Not enough tracks to split into parts of $safeChunk"))
            return
        }
        val cleanBase = baseName.trim().ifBlank { s.t("פלייליסט", "Playlist") }
        val created = chunks.mapIndexed { idx, part ->
            Playlist(
                name = "$cleanBase #${idx + 1}",
                creator = effectiveJamName(),
                description = s.t("חלק ${idx + 1} מתוך ${chunks.size} ($cleanBase • ${part.size} שירים)", "Part ${idx + 1}/${chunks.size} of $cleanBase (${part.size} tracks)"),
                coverUrl = part.first().artworkUrl,
                tracks = part
            )
        }
        savePlaylists(created + st.playlists)
        _uiState.update {
            it.copy(
                showSettings = false,
                openedPlaylist = created.first(),
                selectedTab = MainTab.LIBRARY,
                statusMessage = s.t("פוצל ל-${created.size} פלייליסטים חדשים!", "Split into ${created.size} new playlists!")
            )
        }
    }

    fun startGentleWakeNow(isTest: Boolean = false) {
        val app = getApplication<Application>()
        val cfg = GentleWakeStore.ensureLoaded(app)
        val st = _uiState.value
        val s = st.strings
        val pool: List<Track> = when (cfg.source) {
            GentleWakeSource.LIKED -> st.likedTracks
            GentleWakeSource.OFFLINE -> {
                val combined = (st.likedTracks + st.playlists.flatMap { it.tracks } + st.localAudioTracks)
                    .distinctBy { it.id }
                combined.filter { it.source == StreamSource.LOCAL || it.id in st.offlineTrackIds }
            }
            GentleWakeSource.PLAYLIST -> st.playlists.firstOrNull { it.id == cfg.playlistId }?.tracks ?: emptyList()
        }.ifEmpty {
            st.likedTracks.ifEmpty { st.playlists.firstOrNull { it.tracks.isNotEmpty() }?.tracks ?: st.recentTracks }
        }.filterNot { it.id in st.hiddenTrackIds || BlockedArtistsStore.isTrackBlocked(it) }

        if (pool.isEmpty()) {
            if (isTest) notifyStatus(s.t("אין שירים זמינים במקור שנבחר להשכמה", "No tracks available in selected wake source"))
            return
        }

        val queueToPlay = pool.shuffled()
        gentleFadeJob?.cancel()
        gentleWakeJob?.cancel()
        val targetFrac = (cfg.targetVolumePct / 100f).coerceIn(0.20f, 1.0f)
        val startFrac = (targetFrac * 0.16f).coerceIn(0.06f, 0.18f)
        val rampSec = cfg.rampSeconds.coerceIn(10, 90)
        audioEngine.setSystemVolumeFraction(startFrac)
        playTrack(queueToPlay.first(), queueToPlay, autoPlay = true)
        notifyStatus(
            if (isTest) s.t("בדיקת השכמת מוזיקה החלה (עלייה ל-${cfg.targetVolumePct}% ב-${rampSec} שנ׳)", "Gentle Wake test started (ramping to ${cfg.targetVolumePct}% over ${rampSec}s)")
            else s.t("בוקר טוב! השכמת מוזיקה עדינה הופעלה", "Good morning! Gentle Music Wake-Up active")
        )
        gentleWakeJob = viewModelScope.launch {
            val steps = (rampSec * 2).coerceAtLeast(10)
            for (step in 1..steps) {
                delay(500L)
                if (!_uiState.value.isPlaying) return@launch
                val t = step.toFloat() / steps.toFloat()
                val vol = (startFrac + (targetFrac - startFrac) * t).coerceIn(0.05f, 1.0f)
                audioEngine.setSystemVolumeFraction(vol)
            }
        }
    }

    fun setFiniteRepeatForCurrentTrack(totalLoops: Int) {
        val st = _uiState.value
        val cur = st.currentTrack ?: return
        val s = st.strings
        TrackRepeatCounterManager.armForTrack(cur, totalLoops)
        if (totalLoops <= 1) {
            notifyStatus(s.t("חזרה ספורה לשיר כובתה", "Finite track repeat OFF"))
        } else {
            notifyStatus(s.t("השיר יחזור ${totalLoops} פעמים וימשיך אוטומטית לשיר הבא", "Track will repeat ${totalLoops}× then continue automatically"))
        }
    }

    fun setGainDbForCurrentTrack(gainDb: Int) {
        val st = _uiState.value
        val cur = st.currentTrack ?: return
        val s = st.strings
        PerTrackGainMemoryStore.setGainDbForTrack(getApplication(), cur, gainDb)
        applyEffectiveAudioSettings()
        val msg = if (gainDb == 0) {
            s.t("עוצמת השיר אופסה לרגיל (0dB)", "Track volume gain reset to 0dB")
        } else {
            val sign = if (gainDb > 0) "+" else ""
            s.t("נשמר איזון ${sign}${gainDb}dB עבור ${cur.title}", "Saved ${sign}${gainDb}dB gain for ${cur.title}")
        }
        notifyStatus(msg)
    }

    fun removeTrackGainMemory(trackId: String) {
        PerTrackGainMemoryStore.removeGainRule(getApplication(), trackId)
        applyEffectiveAudioSettings()
        notifyStatus(_uiState.value.strings.t("איזון העוצמה לשיר הוסר", "Track gain offset removed"))
    }

    fun clearAllTrackGainMemory() {
        PerTrackGainMemoryStore.clearAll(getApplication())
        applyEffectiveAudioSettings()
        notifyStatus(_uiState.value.strings.t("כל חוקי איזון העוצמה נוקו", "All per-track gain rules cleared"))
    }

    fun playExactDurationTripQueue(tracks: List<Track>, targetMinutes: Int) {
        if (tracks.isEmpty()) return
        val s = _uiState.value.strings
        _uiState.update { it.copy(showSettings = false) }
        playTrack(tracks.first(), tracks, autoPlay = true)
        notifyStatus(s.t("סט $targetMinutes דקות החל (${tracks.size} שירים)", "Started $targetMinutes-min trip queue (${tracks.size} tracks)"))
    }

    fun toggleTrackMembershipInPlaylist(playlistId: String, track: Track) {
        val st = _uiState.value
        val s = st.strings
        val targetPl = st.playlists.firstOrNull { it.id == playlistId } ?: return
        val exists = targetPl.tracks.any { it.id == track.id }
        val updatedTracks = if (exists) {
            targetPl.tracks.filterNot { it.id == track.id }
        } else {
            targetPl.tracks + track
        }
        val msg = if (exists) {
            s.t("הוסר מתוך \"${targetPl.name}\"", "Removed from \"${targetPl.name}\"")
        } else {
            s.t("נוסף אל \"${targetPl.name}\"", "Added to \"${targetPl.name}\"")
        }
        replacePlaylistTracks(playlistId, updatedTracks, msg)
    }

    fun deleteSingleOfflineTrackById(trackId: String, title: String = "") {
        val s = _uiState.value.strings
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) {
                val f = repo.getOfflineFile(trackId)
                val ok = if (f.exists()) f.delete() else false
                offlineCatalog.remove(trackId)
                prefs.edit().putString("offline_tracks_catalog", AppStatePersistence.encodeTracks(offlineCatalog.values.toList())).apply()
                ok
            }
            refreshOfflineStorageState()
            if (deleted) {
                val lbl = title.ifBlank { trackId }
                notifyStatus(s.t("נמחקה הורדת אופליין: $lbl", "Deleted offline file: $lbl"))
            }
        }
    }

    fun pruneOfflineDownloadsToCap(capMb: Int) {
        val st = _uiState.value
        val s = st.strings
        val targetBytes = capMb.coerceIn(100, 16_384).toLong() * 1024L * 1024L
        val (totalBytes, ranked) = OfflineStorageCapStore.scanCleanupCandidates(st, this)
        if (totalBytes <= targetBytes || ranked.isEmpty()) {
            notifyStatus(s.t("אחסון האופליין כבר מתחת לתקרה", "Offline storage is already under cap"))
            return
        }
        viewModelScope.launch {
            var remainingBytes = totalBytes
            var deletedCount = 0
            var freedBytes = 0L
            withContext(Dispatchers.IO) {
                for (cand in ranked) {
                    if (remainingBytes <= targetBytes) break
                    if (cand.track.id == _uiState.value.currentTrack?.id) continue
                    val f = repo.getOfflineFile(cand.track.id)
                    if (f.exists() && f.delete()) {
                        remainingBytes -= cand.sizeBytes
                        freedBytes += cand.sizeBytes
                        deletedCount++
                        offlineCatalog.remove(cand.track.id)
                    }
                }
                if (deletedCount > 0) {
                    prefs.edit().putString("offline_tracks_catalog", AppStatePersistence.encodeTracks(offlineCatalog.values.toList())).apply()
                }
            }
            refreshOfflineStorageState()
            val freedMb = String.format(java.util.Locale.US, "%.1f", freedBytes / (1024f * 1024f))
            notifyStatus(
                if (deletedCount > 0) s.t("פונו $freedMb MB ($deletedCount שירים הכי פחות מושמעים נמחקו)", "Freed $freedMb MB ($deletedCount least-played downloads removed)")
                else s.t("לא נמצאו קבצים לפינוי כרגע", "No files eligible for cleanup right now")
            )
        }
    }

    fun toggleCurrentTrackInListenLater() {
        val st = _uiState.value
        val cur = st.currentTrack ?: return
        val s = st.strings
        val added = ListenLaterInboxStore.toggleTrack(getApplication(), cur)
        notifyStatus(
            if (added) s.t("נשמר ב-\"אשמע אחר כך\": ${cur.title}", "Saved to Listen Later: ${cur.title}")
            else s.t("הוסר מ-\"אשמע אחר כך\": ${cur.title}", "Removed from Listen Later: ${cur.title}")
        )
    }

    fun playListenLaterInbox() {
        val st = _uiState.value
        val s = st.strings
        val list = ListenLaterInboxStore.ensureLoaded(getApplication()).tracks
        if (list.isEmpty()) {
            notifyStatus(s.t("תיבת \"אשמע אחר כך\" ריקה", "Listen Later inbox is empty"))
            return
        }
        _uiState.update { it.copy(showSettings = false) }
        playTrack(list.first(), list, autoPlay = true)
        notifyStatus(s.t("מנגן את \"אשמע אחר כך\" (${list.size} שירים)", "Playing Listen Later (${list.size} tracks)"))
    }

    fun sortPlaylistPermanently(playlistId: String, strategy: PlaylistSortStrategy) {
        val st = _uiState.value
        val s = st.strings
        val target = st.playlists.firstOrNull { it.id == playlistId } ?: return
        if (target.tracks.size < 2) {
            notifyStatus(s.t("נדרשים לפחות 2 שירים למיון", "Need at least 2 tracks to sort"))
            return
        }
        val sorted = PlaylistSorterEngine.sortTracks(
            tracks = target.tracks,
            strategy = strategy,
            playCounts = st.stats.trackPlayCounts,
            offlineIds = st.offlineTrackIds
        )
        replacePlaylistTracks(
            playlistId = playlistId,
            updatedTracks = sorted,
            statusMsg = s.t(
                "הפלייליסט \"${target.name}\" מוין לפי: ${strategy.heLabel}",
                "Sorted \"${target.name}\" by: ${strategy.enLabel}"
            )
        )
    }

    fun setUseLegacyNetworkUsage(enabled: Boolean) {
        val app = getApplication<Application>()
        NetworkUsageModeStore.setLegacyEnabled(app, enabled)
        val s = _uiState.value.strings
        _uiState.update {
            it.copy(
                coverRefreshKey = it.coverRefreshKey + 1,
                statusMessage = if (enabled) {
                    s.t("שימוש ברשת הישן הופעל (טעינה מראש מלאה וכל הספקים)", "Legacy network usage ON (full preloading)")
                } else {
                    s.t("מצב חיסכון נתונים חכם הופעל (בלי פגיעה באיכות השמע)", "Smart data-saving mode ON (full audio quality kept)")
                }
            )
        }
    }

    fun resetSettingsToDefaults() {
        NetworkUsageModeStore.setLegacyEnabled(getApplication(), false)
        SonifySettingsResetter.resetAllSettingsToDefaults(getApplication(), this)
        _uiState.update {
            it.copy(
                statusMessage = it.strings.t(
                    "כל ההגדרות אופסו לברירת המחדל (פלייליסטים, הורדות ומפתח API נשמרו)",
                    "All settings reset to defaults (playlists, downloads & API key preserved)"
                )
            )
        }
    }

    fun getPlaybackDiskStats(): PlaybackDiskStats = PlaybackDiskManager.getDiskStats(getApplication())

    fun clearStreamingCachesOnly() {
        resolvedStreamCache.clear()
        resolvedVideoCache.clear()
        InnerTubeTurboStreamEngine.clearCache()
        PlaybackDiskManager.clearWarmStreamIndex(getApplication())
        repo.clearBackupServerCooldowns()
        _uiState.update {
            it.copy(
                statusMessage = it.strings.t(
                    "מטמון הזרמים והשהיות השרתים נוקו (ההורדות נשמרו)",
                    "Stream URL caches & server cooldowns cleared (downloads kept)"
                )
            )
        }
    }

    fun clearPlaybackDiskOnly() {
        PlaybackDiskManager.clearPlaybackDisk(getApplication())
        resolvedStreamCache.clear()
        resolvedVideoCache.clear()
        webFallbackTrackIds.clear()
        _uiState.update {
            it.copy(
                storageRefreshKey = it.storageRefreshKey + 1,
                statusMessage = it.strings.t("דיסק ההשמעה נוקה (הורדות האופליין נשמרו)", "Playback disk cleared (offline downloads kept)")
            )
        }
    }

    fun clearAppCache() {
        repo.clearCache()
        AiAudioEnhancerEngine.clearCache()
        resolvedStreamCache.clear()
        resolvedVideoCache.clear()
        webFallbackTrackIds.clear()
        categoryHubCache.clear()
        liveEventsCache.clear()
        _uiState.update {
            it.copy(
                storageRefreshKey = it.storageRefreshKey + 1,
                coverRefreshKey = it.coverRefreshKey + 1,
                statusMessage = it.strings.t("המטמון נוקה (ההורדות נשמרו)", "Cache cleared (downloads kept)")
            )
        }
    }

    fun refreshOfflineStorageState() {
        val freshOffIds = repo.getOfflineTrackIds()
        _uiState.update { st ->
            val refreshedOpen = if (st.openedPlaylist?.id == "virtual_offline") {
                st.openedPlaylist.copy(tracks = collectAllOfflineTracks(st.copy(offlineTrackIds = freshOffIds)))
            } else st.openedPlaylist
            st.copy(
                offlineTrackIds = freshOffIds,
                openedPlaylist = refreshedOpen,
                storageRefreshKey = st.storageRefreshKey + 1
            )
        }
    }

    fun removeAllDownloads() {
        cancelPlaylistDownload()
        repo.deleteAllOfflineTracks()
        offlineCatalog.clear()
        val curQuality = _uiState.value.settings.downloadQuality
        prefs.edit()
            .putString("offline_tracks_catalog", "[]")
            .putString("last_applied_download_quality", curQuality.name)
            .apply()
        val s = _uiState.value.strings
        _uiState.update { st ->
            val refreshedOpen = if (st.openedPlaylist?.id == "virtual_offline") st.openedPlaylist.copy(tracks = emptyList()) else st.openedPlaylist
            st.copy(
                offlineTrackIds = emptySet(),
                lastAppliedDownloadQuality = curQuality,
                openedPlaylist = refreshedOpen,
                storageRefreshKey = st.storageRefreshKey + 1,
                statusMessage = s.t("כל ההורדות נמחקו", "All downloads removed")
            )
        }
    }

    fun redownloadAllOfflineInCurrentQuality() {
        val st = _uiState.value
        val s = st.strings
        if (st.activeBulkDownloadPlaylistId == REDOWNLOAD_OFFLINE_PLAYLIST_ID) {
            cancelPlaylistDownload()
            return
        }
        if (st.settings.offlineMode) {
            notifyStatus(s.t("כבה מצב אופליין כדי למחוק ולהוריד מחדש את כל ההורדות", "Disable Offline Mode to re-download offline tracks"))
            return
        }
        if (!st.settings.downloadUsingCellular && !repo.isOnWifi()) {
            notifyStatus(s.t("התחבר ל-Wi-Fi או הפעל הורדה בסלולר כדי לעדכן את כל ההורדות", "Connect to Wi-Fi or enable cellular downloads to update all downloads"))
            return
        }

        val targetQuality = st.settings.downloadQuality
        val qualityLabel = targetQuality.shortLabel(s.isEn, st.settings.streamSource)
        val tracksToRedownload = collectAllOfflineTracks(st)
            .filter { it.source != StreamSource.LOCAL }
            .distinctBy { it.id }

        if (tracksToRedownload.isEmpty()) {
            prefs.edit().putString("last_applied_download_quality", targetQuality.name).apply()
            _uiState.update {
                it.copy(
                    lastAppliedDownloadQuality = targetQuality,
                    statusMessage = s.t("אין הורדות קיימות לעדכון • הורדות חדשות יירדו באיכות $qualityLabel", "No existing downloads to update • New downloads will use $qualityLabel")
                )
            }
            return
        }

        cancelPlaylistDownload()
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                repo.deleteAllOfflineTracks()
                resolvedStreamCache.clear()
                tracksToRedownload.forEach { offlineCatalog[it.id] = it }
                prefs.edit()
                    .putString("offline_tracks_catalog", AppStatePersistence.encodeTracks(offlineCatalog.values.toList()))
                    .putString("last_applied_download_quality", targetQuality.name)
                    .apply()
            }
            _uiState.update { cur ->
                val refreshedOpen = if (cur.openedPlaylist?.id == "virtual_offline") {
                    cur.openedPlaylist.copy(tracks = emptyList())
                } else cur.openedPlaylist
                cur.copy(
                    offlineTrackIds = emptySet(),
                    lastAppliedDownloadQuality = targetQuality,
                    openedPlaylist = refreshedOpen,
                    storageRefreshKey = cur.storageRefreshKey + 1,
                    statusMessage = s.t(
                        "מוחק ומוריד מחדש ${tracksToRedownload.size} הורדות באיכות $qualityLabel...",
                        "Deleting & re-downloading ${tracksToRedownload.size} tracks in $qualityLabel..."
                    )
                )
            }
            val rebuildPlaylist = Playlist(
                id = REDOWNLOAD_OFFLINE_PLAYLIST_ID,
                name = s.t("עדכון כל ההורדות ($qualityLabel)", "Update All Downloads ($qualityLabel)"),
                creator = "OmniBeat",
                tracks = tracksToRedownload,
                isRemote = false
            )
            downloadEntirePlaylist(rebuildPlaylist)
        }
    }

    fun clearRecentHistory() {
        prefs.edit().putString("recent_tracks", "[]").putString("recent_playlists", "[]").putString("podcast_progress_map", "{}").apply()
        HomeFeedCacheManager.clearAllCachedSnapshots(getApplication())
        _uiState.update { it.copy(recentTracks = emptyList(), recentPlaylists = emptyList(), podcastProgressMap = emptyMap(), statusMessage = it.strings.t("היסטוריית הניגון נוקתה", "Listening history cleared")) }
        refreshHomeContent(forceRefresh = true)
    }

    fun toggleHideTrack(track: Track) {
        val cur = _uiState.value.hiddenTrackIds
        val updated = if (track.id in cur) cur - track.id else cur + track.id
        prefs.edit().putStringSet("hidden_tracks", updated).apply()
        val s = _uiState.value.strings
        _uiState.update { it.copy(hiddenTrackIds = updated, trackForOptions = null, statusMessage = if (track.id in updated) s.t("השיר הוסתר — ידולג אוטומטית", "Song hidden — will always skip") else s.t("השיר הוחזר להשמעה", "Song unhidden")) }
    }

    fun clearAllHiddenTracks() {
        prefs.edit().putStringSet("hidden_tracks", emptySet()).apply()
        _uiState.update { it.copy(hiddenTrackIds = emptySet(), statusMessage = it.strings.t("כל השירים המוסתרים שוחזרו", "All hidden songs restored")) }
    }

    fun toggleExcludeArtistFromTaste(artist: String) {
        val cur = _uiState.value.excludedArtistsFromTaste
        val updated = if (artist in cur) cur - artist else cur + artist
        prefs.edit().putStringSet("excluded_artists", updated).apply()
        val s = _uiState.value.strings
        _uiState.update { it.copy(excludedArtistsFromTaste = updated, statusMessage = if (artist in updated) s.t("$artist הוחרג מפרופיל הטעם", "Excluded $artist from taste") else s.t("$artist הוחזר לפרופיל הטעם", "Restored $artist to taste")) }
    }

    fun toggleBlockArtist(artist: String) {
        val clean = artist.trim()
        if (clean.length < 2) return
        val app = getApplication<Application>()
        val nowBlocked = BlockedArtistsStore.toggle(app, clean)
        val s = _uiState.value.strings
        if (nowBlocked) {
            val curExcl = _uiState.value.excludedArtistsFromTaste
            val updatedExcl = curExcl + clean
            prefs.edit().putStringSet("excluded_artists", updatedExcl).apply()
            _uiState.update { st ->
                val curIdx = st.currentIndex.coerceIn(0, (st.queue.size - 1).coerceAtLeast(0))
                val prefix = if (st.queue.isNotEmpty()) st.queue.take(curIdx + 1) else emptyList()
                val upcomingCleaned = if (curIdx + 1 < st.queue.size) {
                    st.queue.drop(curIdx + 1).filterNot { BlockedArtistsStore.isTrackBlocked(it) }
                } else emptyList()
                st.copy(
                    excludedArtistsFromTaste = updatedExcl,
                    queue = prefix + upcomingCleaned,
                    trackForOptions = null,
                    statusMessage = s.t("$clean נחסם — לא ינוגן אוטומטית", "Blocked $clean — won't play automatically")
                )
            }
            val playingNow = _uiState.value.currentTrack
            if (playingNow != null && BlockedArtistsStore.isTrackBlocked(playingNow)) {
                val hasNext = _uiState.value.queue.drop(_uiState.value.currentIndex + 1).isNotEmpty()
                if (hasNext) skipNext() else setPlayingExplicit(false)
            }
        } else {
            notifyStatus(s.t("החסימה הוסרה מ-$clean", "Unblocked $clean"))
        }
    }

    fun clearAllBlockedArtists() {
        BlockedArtistsStore.clearAll(getApplication())
        notifyStatus(_uiState.value.strings.t("כל חסימות האמנים בוטלו", "All blocked artists unblocked"))
    }

    fun toggleAutoDownloadPlaylist(playlist: Playlist) {
        val app = getApplication<Application>()
        val nowOn = AutoDownloadPlaylistsStore.toggle(app, playlist.id)
        val st = _uiState.value
        val s = st.strings
        if (nowOn) {
            notifyStatus(s.t("סנכרון אופליין אוטומטי הופעל לפלייליסט \"${playlist.name}\"", "Auto-Download ON for \"${playlist.name}\""))
            if (!st.settings.offlineMode && (st.settings.downloadUsingCellular || repo.isOnWifi())) {
                val missingCount = playlist.tracks.count { it.source != StreamSource.LOCAL && it.id !in st.offlineTrackIds }
                if (missingCount > 0) {
                    downloadEntirePlaylist(playlist)
                }
            }
        } else {
            notifyStatus(s.t("סנכרון אופליין אוטומטי כובה לפלייליסט \"${playlist.name}\"", "Auto-Download OFF for \"${playlist.name}\""))
        }
    }

    fun cancelAllActiveDownloads() {
        cancelPlaylistDownload()
        val st = _uiState.value
        val activeSingleIds = st.downloadingIds.toList()
        if (activeSingleIds.isNotEmpty()) {
            val lookup = (st.queue + st.likedTracks + st.recentTracks + st.playlists.flatMap { it.tracks }).associateBy { it.id }
            activeSingleIds.forEach { id ->
                val trk = lookup[id] ?: Track(id = id, title = id, artist = "")
                downloadOffline(trk)
            }
        }
        notifyStatus(st.strings.t("כל ההורדות הפעילות בוטלו", "Active downloads cancelled"))
    }

    fun testSubsonicServer() {
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = it.strings.t("בודק חיבור לשרת...", "Testing server...")) }
            val (_, msg) = repo.testSubsonicConnection(_uiState.value.settings)
            _uiState.update { it.copy(statusMessage = msg) }
        }
    }

    internal fun scanLocalFilesSilently() {
        viewModelScope.launch(Dispatchers.IO) {
            val found = repo.searchLocalAudio("")
            _uiState.update { it.copy(localAudioTracks = found) }
        }
    }

    fun onLocalAudioFileDeleted(trackId: String, localUri: String?) {
        val st = _uiState.value
        val s = st.strings
        fun matchesTarget(t: Track): Boolean =
            t.id == trackId || (!localUri.isNullOrBlank() && t.localUri == localUri)

        val wasCurrent = st.currentTrack?.let { matchesTarget(it) } == true
        val newLocal = st.localAudioTracks.filterNot { matchesTarget(it) }
        val newRecent = st.recentTracks.filterNot { matchesTarget(it) }
        val newLiked = st.likedTracks.filterNot { matchesTarget(it) }
        val newQueue = st.queue.filterNot { matchesTarget(it) }

        if (wasCurrent) {
            audioEngine.stopImmediately()
        }

        prefs.edit()
            .putString("recent_tracks", AppStatePersistence.encodeTracks(newRecent))
            .putString("liked_tracks", AppStatePersistence.encodeTracks(newLiked))
            .apply()

        _uiState.update { cur ->
            val refreshedOpen = when (cur.openedPlaylist?.id) {
                "virtual_local" -> cur.openedPlaylist.copy(
                    tracks = newLocal,
                    description = "${newLocal.size} ${cur.strings.songs}"
                )
                "virtual_liked" -> cur.openedPlaylist.copy(tracks = newLiked)
                else -> cur.openedPlaylist?.copy(tracks = cur.openedPlaylist.tracks.filterNot { matchesTarget(it) })
            }
            cur.copy(
                localAudioTracks = newLocal,
                recentTracks = newRecent,
                likedTracks = newLiked,
                queue = newQueue,
                currentTrack = if (wasCurrent) null else cur.currentTrack,
                currentIndex = if (wasCurrent) -1 else newQueue.indexOfFirst { it.id == cur.currentTrack?.id }.coerceAtLeast(-1),
                isPlaying = if (wasCurrent) false else cur.isPlaying,
                showNowPlaying = if (wasCurrent) false else cur.showNowPlaying,
                openedPlaylist = refreshedOpen,
                statusMessage = s.t("הקובץ נמחק מהמכשיר", "Audio file deleted from device")
            )
        }
        scanLocalFilesSilently()
    }

    fun onLocalAudioFileRenamed(
        trackId: String,
        oldUri: String?,
        newUri: String?,
        newTitle: String,
        newArtist: String?
    ) {
        val s = _uiState.value.strings
        fun transformTrack(t: Track): Track {
            val match = t.id == trackId || (!oldUri.isNullOrBlank() && t.localUri == oldUri)
            if (!match) return t
            return t.copy(
                title = newTitle.ifBlank { t.title },
                artist = newArtist?.takeIf { it.isNotBlank() } ?: t.artist,
                localUri = newUri?.takeIf { it.isNotBlank() } ?: t.localUri
            )
        }

        _uiState.update { cur ->
            val updLocal = cur.localAudioTracks.map(::transformTrack)
            val updRecent = cur.recentTracks.map(::transformTrack)
            val updLiked = cur.likedTracks.map(::transformTrack)
            val updQueue = cur.queue.map(::transformTrack)
            val updCurrent = cur.currentTrack?.let(::transformTrack)
            val updOpen = cur.openedPlaylist?.let { open ->
                if (open.id == "virtual_local") open.copy(tracks = updLocal)
                else open.copy(tracks = open.tracks.map(::transformTrack))
            }
            cur.copy(
                localAudioTracks = updLocal,
                recentTracks = updRecent,
                likedTracks = updLiked,
                queue = updQueue,
                currentTrack = updCurrent,
                openedPlaylist = updOpen,
                statusMessage = s.t("שם הקובץ עודכן ל-\"$newTitle\"", "Renamed file to \"$newTitle\"")
            )
        }
        scanLocalFilesSilently()
    }

    fun scanLocalFiles() {
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) { repo.searchLocalAudio("") }
            val s = _uiState.value.strings
            _uiState.update {
                it.copy(
                    localAudioTracks = found,
                    statusMessage = if (found.isEmpty()) s.t("לא נמצאו קובצי אודיו במכשיר", "No local audio files found")
                    else s.t("נמצאו ${found.size} קובצי שמע — זמינים בפלייליסט קבצי המכשיר", "Found ${found.size} audio files in Device Audio playlist")
                )
            }
        }
    }

    // ---------- Android Auto / Google Assistant / Waze Voice Search Play ----------
    fun handlePlayFromSearchQuery(rawQuery: String) {
        val q = rawQuery.trim()
        val st = _uiState.value
        val s = st.strings
        if (q.isBlank()) {
            val fallback = st.recentTracks.ifEmpty { st.likedTracks }.ifEmpty { collectAllOfflineTracks(st) }
            if (fallback.isNotEmpty()) {
                playTrack(fallback.first(), fallback, autoPlay = true)
            }
            return
        }
        // Check if query matches one of the user's playlists by name first!
        val matchedPl = st.playlists.firstOrNull { it.name.contains(q, ignoreCase = true) && it.tracks.isNotEmpty() }
        if (matchedPl != null) {
            playTrack(matchedPl.tracks.first(), matchedPl.tracks, sourcePlaylist = matchedPl, autoPlay = true)
            notifyStatus(s.t("מנגן פלייליסט: ${matchedPl.name}", "Playing playlist: ${matchedPl.name}"))
            return
        }
        notifyStatus(s.t("מחפש ומנגן: $q...", "Searching & playing: $q..."))
        viewModelScope.launch {
            val cur = _uiState.value
            val aaPrefs = SonifyAndroidAutoStore.ensureLoaded(getApplication())
            val localPool = (cur.likedTracks + cur.recentTracks + collectAllOfflineTracks(cur) + cur.localAudioTracks).distinctBy { it.id }
            val results = if (cur.settings.offlineMode) {
                OfflineSmartSearchEngine.searchOfflineTracksSmart(q, localPool, cur.strings.isEn).results
            } else {
                val remote = runCatching { repo.searchTracks(q, cur.settings, maxResults = 20) }.getOrDefault(emptyList())
                if (remote.isNotEmpty()) remote
                else OfflineSmartSearchEngine.searchOfflineTracksSmart(q, localPool, cur.strings.isEn).results
            }
            val safe = SonifyCarRuntimeBridge.filterForCarSafety(results, cur, aaPrefs)
            if (safe.isNotEmpty()) {
                playTrack(safe.first(), safe, autoPlay = true)
            } else {
                notifyStatus(s.t("לא נמצאו תוצאות עבור \"$q\"", "No results found for \"$q\""))
            }
        }
    }
}

// OmniBeat — Every Sound. One Place.
