@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class SeriesHubSection(val labelHe: String, val labelEn: String) {
    DISCOVER("הצעות", "Discover"),
    LIKED("אהובות", "Liked"),
    DOWNLOADS("הורדות", "Downloads"),
    WATCHLIST("שמורות", "Saved");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

// =====================================================================
// 1. OMNIBEAT SERIES HUB SCREEN
//    Navigation: Series Hub -> Full Series Detail Page (with Season Posters)
//                -> Full Season Episodes Page -> Hardened Cinema / Offline Player
// =====================================================================
@Composable
fun OmniBeatSeriesHubScreen(
    isEn: Boolean = false,
    onBack: () -> Unit,
    onPauseMusicIfPlaying: () -> Unit = {}
) {
    val context = LocalContext.current
    val hostActivity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()

    LaunchedEffect(Unit) {
        OmniBeatSeriesStore.ensureLoaded(context)
        OmniBeatMoviesStore.ensureLoaded(context)
    }

    val sources by OmniBeatSeriesStore.sources.collectAsState()
    val activeSourceId by OmniBeatSeriesStore.activeSourceId.collectAsState()
    val likedSeries by OmniBeatSeriesStore.likedSeries.collectAsState()
    val watchlist by OmniBeatSeriesStore.watchlist.collectAsState()
    val rawContinueWatching by OmniBeatSeriesStore.continueWatching.collectAsState()
    val continueWatching = remember(rawContinueWatching) {
        rawContinueWatching.filterNot { OmniBeatSeriesStore.isMovieOnlyItem(it.series) }
    }
    val allDownloaded by OmniBeatMoviesStore.downloadedMovies.collectAsState()
    val downloadedEpisodes = remember(allDownloaded) {
        allDownloaded.filter { OmniBeatMoviesStore.isSeriesOrEpisodeItem(it.movie) }
    }
    val activeDownloads by OmniBeatMovieDownloadManager.activeDownloads.collectAsState()
    val downloadNotice by OmniBeatMovieDownloadManager.lastNotice.collectAsState()

    val activeSource = remember(sources, activeSourceId) {
        sources.firstOrNull { it.id == activeSourceId } ?: OmniBeatSeriesStore.defaultSources.first()
    }

    var activeSection by remember { mutableStateOf(SeriesHubSection.DISCOVER) }
    var selectedGenre by remember { mutableStateOf(OmniBeatSeriesGenres.first()) }
    var catalogSeries by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var isLoadingCatalog by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }

    val displayPrefs by OmniBeatMoviesStore.displayPrefs.collectAsState()
    var showSourcesDialog by remember { mutableStateOf(false) }
    var showDirectLinkDialog by remember { mutableStateOf(false) }
    var showSeriesSettingsSheet by remember { mutableStateOf(false) }
    var catalogFilter by remember { mutableStateOf(CatalogFilterState()) }

    var showAiRecommender by remember { mutableStateOf(false) }
    var aiSelectedMood by remember { mutableStateOf<MovieMoodPreset?>(null) }
    var aiMessages by remember { mutableStateOf<List<AiMovieChatMessage>>(emptyList()) }
    var aiIsThinking by remember { mutableStateOf(false) }

    // Dedicated Full-Page Navigation Stack: Hub -> Series Detail -> Season Episodes -> Player
    var openedSeries by remember { mutableStateOf<MovieItem?>(null) }
    var openedSeriesDetail by remember { mutableStateOf<SeriesDetailData?>(null) }
    var isLoadingSeriesDetail by remember { mutableStateOf(false) }
    var openedSeasonNumber by remember { mutableStateOf<Int?>(null) }

    var isResolvingEpisode by remember { mutableStateOf(false) }
    var downloadOptionTarget by remember { mutableStateOf<MovieDetailData?>(null) }
    var pendingDeleteDownload by remember { mutableStateOf<DownloadedMovieRecord?>(null) }
    var transientBanner by remember { mutableStateOf<String?>(null) }

    var activePlayerData by remember { mutableStateOf<MovieDetailData?>(null) }
    var activePlayerSeriesSeasons by remember { mutableStateOf<List<SeriesSeason>>(emptyList()) }
    var activePlayerServerIdx by remember { mutableIntStateOf(0) }
    var activePlayerResumeSec by remember { mutableLongStateOf(0L) }
    var activeOfflineRecord by remember { mutableStateOf<DownloadedMovieRecord?>(null) }
    var activeOfflineResumeSec by remember { mutableLongStateOf(0L) }

    // Ensure portrait layout & system bars are always restored whenever no series player is active
    LaunchedEffect(activePlayerData == null, activeOfflineRecord == null) {
        if (activePlayerData == null && activeOfflineRecord == null) {
            OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
        }
    }

    LaunchedEffect(downloadNotice) {
        val msg = downloadNotice ?: return@LaunchedEffect
        transientBanner = msg
        OmniBeatMovieDownloadManager.clearNotice()
    }
    LaunchedEffect(transientBanner) {
        if (transientBanner != null) {
            delay(3_200L)
            transientBanner = null
        }
    }

    fun loadInitialCatalog(source: MovieSourceSite, genre: MovieGenreOption) {
        scope.launch {
            isLoadingCatalog = true
            loadError = null
            currentPage = 1
            val list = OmniBeatSeriesRepository.fetchCatalog(source, genre, page = 1)
            catalogSeries = list
            isLoadingCatalog = false
            if (list.isEmpty()) {
                loadError = if (isEn) {
                    "Could not load series from this source. Check connection or switch source."
                } else {
                    "לא הצלחנו לטעון סדרות מהמקור. בדוק חיבור או נסה רענון / החלפת מקור."
                }
            }
        }
    }

    LaunchedEffect(activeSource.id, selectedGenre.key) {
        if (activeSection == SeriesHubSection.DISCOVER) {
            loadInitialCatalog(activeSource, selectedGenre)
        }
    }

    fun openSeriesPage(series: MovieItem) {
        openedSeries = series.copy(isSeries = true)
        openedSeriesDetail = null
        openedSeasonNumber = null
        isLoadingSeriesDetail = true
        scope.launch {
            val detail = OmniBeatSeriesRepository.fetchSeriesDetails(series, activeSource)
            if (openedSeries?.pageUrl == series.pageUrl) {
                openedSeriesDetail = detail
                isLoadingSeriesDetail = false
            }
        }
    }

    fun playEpisode(detail: SeriesDetailData, season: SeriesSeason, episode: SeriesEpisode, resumeSec: Long = 0L) {
        val epId = "${detail.series.id}_s${season.seasonNumber}e${episode.episodeNumber}"
        val offlineMatch = downloadedEpisodes.firstOrNull {
            it.movie.id == epId || (episode.pageUrl.isNotBlank() && it.movie.pageUrl == episode.pageUrl)
        }
        if (offlineMatch != null) {
            onPauseMusicIfPlaying()
            activeOfflineResumeSec = resumeSec
            activeOfflineRecord = offlineMatch
            return
        }

        isResolvingEpisode = true
        scope.launch {
            val playbackDetail = OmniBeatSeriesRepository.fetchEpisodePlaybackDetail(
                seriesDetail = detail,
                season = season,
                episode = episode,
                source = activeSource
            )
            isResolvingEpisode = false
            OmniBeatSeriesStore.saveEpisodeProgress(
                context = context,
                series = detail.series,
                seasonNumber = season.seasonNumber,
                episodeNumber = episode.episodeNumber,
                episodeTitle = episode.title,
                episodePageUrl = episode.pageUrl,
                positionSec = resumeSec,
                durationSec = 0L
            )
            onPauseMusicIfPlaying()
            activePlayerSeriesSeasons = detail.seasons
            activePlayerServerIdx = 0
            activePlayerResumeSec = resumeSec
            activePlayerData = playbackDetail
        }
    }

    fun prepareEpisodeDownload(detail: SeriesDetailData, season: SeriesSeason, episode: SeriesEpisode) {
        val epId = "${detail.series.id}_s${season.seasonNumber}e${episode.episodeNumber}"
        val existingDl = downloadedEpisodes.firstOrNull { it.movie.id == epId }
        if (existingDl != null) {
            pendingDeleteDownload = existingDl
            return
        }
        if (activeDownloads.containsKey(epId)) {
            OmniBeatMovieDownloadManager.cancelDownload(epId)
            return
        }
        isResolvingEpisode = true
        scope.launch {
            val playbackDetail = OmniBeatSeriesRepository.fetchEpisodePlaybackDetail(
                seriesDetail = detail,
                season = season,
                episode = episode,
                source = activeSource
            )
            isResolvingEpisode = false
            downloadOptionTarget = playbackDetail
        }
    }

    fun runSearch() {
        val q = searchQuery.trim()
        if (q.isBlank()) return
        scope.launch {
            activeSection = SeriesHubSection.DISCOVER
            isSearching = true
            hasSearched = true
            searchResults = OmniBeatSeriesRepository.searchSeries(activeSource, q)
            isSearching = false
        }
    }

    fun askAiForSeries(mood: MovieMoodPreset?, promptText: String) {
        if (aiIsThinking) return
        val trimmed = promptText.trim()
        val activeMood = mood ?: aiSelectedMood
        if (trimmed.isBlank() && activeMood == null) return
        val displayUserText = when {
            trimmed.isNotBlank() -> trimmed
            activeMood != null -> activeMood.prompt(isEn)
            else -> ""
        }
        val historySnapshot = aiMessages
        aiMessages = historySnapshot + AiMovieChatMessage(
            id = "usr_tv_${System.currentTimeMillis()}",
            isUser = true,
            text = displayUserText,
            moodKey = activeMood?.key.orEmpty()
        )
        aiIsThinking = true
        scope.launch {
            val reply = OmniBeatAiSeriesEngine.recommendSeries(
                source = activeSource,
                mood = activeMood,
                userMessage = trimmed,
                history = historySnapshot,
                catalogSeries = catalogSeries,
                likedSeries = likedSeries,
                watchlist = watchlist,
                isEn = isEn
            )
            aiMessages = aiMessages + reply
            aiIsThinking = false
        }
    }

    BackHandler(
        enabled = activeOfflineRecord != null ||
            activePlayerData != null ||
            showAiRecommender ||
            openedSeasonNumber != null ||
            openedSeries != null ||
            activeSection != SeriesHubSection.DISCOVER
    ) {
        when {
            activeOfflineRecord != null -> {
                activeOfflineRecord = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
            activePlayerData != null -> {
                activePlayerData = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
            showAiRecommender -> showAiRecommender = false
            openedSeasonNumber != null -> openedSeasonNumber = null
            openedSeries != null -> {
                openedSeries = null
                openedSeriesDetail = null
            }
            activeSection != SeriesHubSection.DISCOVER -> activeSection = SeriesHubSection.DISCOVER
        }
    }

    // 1. Offline Episode Player
    val playingOffline = activeOfflineRecord
    if (playingOffline != null) {
        OmniBeatOfflineMoviePlayer(
            record = playingOffline,
            initialResumeSec = activeOfflineResumeSec,
            isEn = isEn,
            onPauseMusicIfPlaying = onPauseMusicIfPlaying,
            onClose = {
                activeOfflineRecord = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
        )
        return
    }

    // 2. Online Hardened Cinema Episode Player (reuses exact proven movies streaming engine!)
    val playingEp = activePlayerData
    if (playingEp != null) {
        OmniBeatMovieCinemaPlayer(
            detail = playingEp,
            source = activeSource,
            initialServerIndex = activePlayerServerIdx,
            initialResumeSec = activePlayerResumeSec,
            isEn = isEn,
            seriesSeasons = activePlayerSeriesSeasons,
            onEpisodeChanged = { newSeason, _ ->
                if (openedSeasonNumber != null) {
                    openedSeasonNumber = newSeason
                }
            },
            onPauseMusicIfPlaying = onPauseMusicIfPlaying,
            onClose = {
                activePlayerData = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
        )
        return
    }

    // 3. Full-Screen Season Episodes Page (when a season is tapped!)
    val currentSeries = openedSeries
    val currentDetail = openedSeriesDetail
    val currentSeasonNum = openedSeasonNumber
    if (currentSeries != null && currentDetail != null && currentSeasonNum != null) {
        val activeSeason = currentDetail.seasons.firstOrNull { it.seasonNumber == currentSeasonNum }
            ?: currentDetail.seasons.firstOrNull()
        if (activeSeason != null) {
            val seriesCwEntry = continueWatching.firstOrNull {
                it.series.id == currentDetail.series.id || it.series.pageUrl == currentDetail.series.pageUrl
            }
            SeasonEpisodesFullScreen(
                detail = currentDetail,
                season = activeSeason,
                referer = activeSource.baseUrl,
                continueEntry = seriesCwEntry,
                downloadedEpisodes = downloadedEpisodes,
                activeDownloads = activeDownloads,
                isResolvingEpisode = isResolvingEpisode,
                isEn = isEn,
                onSelectSeason = { nextNum -> openedSeasonNumber = nextNum },
                onPlayEpisode = { ep -> playEpisode(currentDetail, activeSeason, ep, resumeSec = 0L) },
                onDownloadEpisode = { ep -> prepareEpisodeDownload(currentDetail, activeSeason, ep) },
                onBack = { openedSeasonNumber = null }
            )
            // Keep dialogs mounted on top of Episodes screen too
            SeriesSharedDialogsOverlay(
                downloadOptionTarget = downloadOptionTarget,
                pendingDeleteDownload = pendingDeleteDownload,
                isEn = isEn,
                onDismissDownloadOption = { downloadOptionTarget = null },
                onStartDownload = { target, withSubs, embedSingleFile ->
                    downloadOptionTarget = null
                    OmniBeatMovieDownloadManager.startMovieDownload(
                        context = context,
                        detail = target,
                        source = activeSource,
                        serverIndex = 0,
                        includeSubtitles = withSubs,
                        embedSubtitlesInSingleFile = embedSingleFile,
                        preferredSubtitleTrack = OmniBeatDetectedStreamCache.getOnScreenSubtitleTrack(target.movie.pageUrl),
                        isEn = isEn
                    )
                },
                onDismissDelete = { pendingDeleteDownload = null },
                onConfirmDelete = { rec ->
                    OmniBeatMoviesStore.deleteDownloadedMovie(context, rec.movie)
                    pendingDeleteDownload = null
                    transientBanner = if (isEn) "Deleted from device" else "הפרק נמחק מהמכשיר"
                }
            )
            return
        }
    }

    // 4. Full-Screen Series Detail Page (Info + Organized Seasons with Posters!)
    if (currentSeries != null) {
        val cwEntry = continueWatching.firstOrNull {
            it.series.id == currentSeries.id || it.series.pageUrl == currentSeries.pageUrl
        }
        SeriesDetailFullScreen(
            series = currentDetail?.series ?: currentSeries,
            detail = currentDetail,
            isLoading = isLoadingSeriesDetail,
            isResolvingEpisode = isResolvingEpisode,
            referer = activeSource.baseUrl,
            isBuiltInSource = activeSource.isBuiltIn,
            isLiked = likedSeries.any { it.pageUrl == currentSeries.pageUrl },
            isSaved = watchlist.any { it.pageUrl == currentSeries.pageUrl },
            continueEntry = cwEntry,
            isEn = isEn,
            onBack = {
                openedSeries = null
                openedSeriesDetail = null
            },
            onToggleLike = { OmniBeatSeriesStore.toggleLikedSeries(context, currentDetail?.series ?: currentSeries) },
            onToggleSave = { OmniBeatSeriesStore.toggleWatchlist(context, currentDetail?.series ?: currentSeries) },
            onOpenSeason = { season -> openedSeasonNumber = season.seasonNumber },
            onQuickContinueOrStart = {
                val det = currentDetail ?: return@SeriesDetailFullScreen
                val targetSeason = cwEntry?.let { cw -> det.seasons.firstOrNull { it.seasonNumber == cw.seasonNumber } }
                    ?: det.seasons.firstOrNull()
                    ?: return@SeriesDetailFullScreen
                val targetEp = cwEntry?.let { cw -> targetSeason.episodes.firstOrNull { it.episodeNumber == cw.episodeNumber } }
                    ?: targetSeason.episodes.firstOrNull()
                    ?: return@SeriesDetailFullScreen
                playEpisode(det, targetSeason, targetEp, resumeSec = cwEntry?.positionSec ?: 0L)
            },
            onSelectRelated = { rel -> openSeriesPage(rel) }
        )
        SeriesSharedDialogsOverlay(
            downloadOptionTarget = downloadOptionTarget,
            pendingDeleteDownload = pendingDeleteDownload,
            isEn = isEn,
            onDismissDownloadOption = { downloadOptionTarget = null },
            onStartDownload = { target, withSubs, embedSingleFile ->
                downloadOptionTarget = null
                OmniBeatMovieDownloadManager.startMovieDownload(
                    context = context,
                    detail = target,
                    source = activeSource,
                    serverIndex = 0,
                    includeSubtitles = withSubs,
                    embedSubtitlesInSingleFile = embedSingleFile,
                    preferredSubtitleTrack = OmniBeatDetectedStreamCache.getOnScreenSubtitleTrack(target.movie.pageUrl),
                    isEn = isEn
                )
            },
            onDismissDelete = { pendingDeleteDownload = null },
            onConfirmDelete = { rec ->
                OmniBeatMoviesStore.deleteDownloadedMovie(context, rec.movie)
                pendingDeleteDownload = null
            }
        )
        return
    }

    // 5. Main Series Hub Browse Screen
    val rawDisplayedSeries = when {
        activeSection == SeriesHubSection.LIKED -> likedSeries
        activeSection == SeriesHubSection.WATCHLIST -> watchlist
        showSearchBar && hasSearched -> searchResults
        else -> catalogSeries
    }
    val displayedSeries = remember(rawDisplayedSeries, catalogFilter) {
        OmniBeatCatalogFilterEngine.applyFiltersAndSort(rawDisplayedSeries, catalogFilter)
    }
    val heroSeries = remember(displayedSeries, activeSection, hasSearched, catalogFilter) {
        if (activeSection == SeriesHubSection.DISCOVER && !hasSearched && !catalogFilter.hasActiveFilters) {
            displayedSeries.firstOrNull()
        } else null
    }
    val gridSeries = remember(displayedSeries, heroSeries) {
        if (heroSeries != null && displayedSeries.size > 1) displayedSeries.drop(1) else displayedSeries
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = {
                        if (activeSection != SeriesHubSection.DISCOVER) activeSection = SeriesHubSection.DISCOVER else onBack()
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = SpotifyWhite)
                    }
                    Column {
                        Text(
                            text = when (activeSection) {
                                SeriesHubSection.DISCOVER -> if (isEn) "TV Series" else "סדרות"
                                SeriesHubSection.LIKED -> if (isEn) "Liked Series" else "סדרות אהובות"
                                SeriesHubSection.DOWNLOADS -> if (isEn) "Downloaded Episodes" else "פרקים שהורדו"
                                SeriesHubSection.WATCHLIST -> if (isEn) "Saved Series" else "הרשימה שלי"
                            },
                            color = SpotifyWhite,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                        Text(
                            text = if (activeSource.isBuiltIn) {
                                if (isEn) "Built-in Series Server (HE)" else "שרת סדרות מובנה (עברית)"
                            } else activeSource.name,
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(accent.copy(alpha = 0.28f), Color(0xFF8B5CF6).copy(alpha = 0.28f))
                                )
                            )
                            .border(1.dp, accent.copy(alpha = 0.72f), RoundedCornerShape(50))
                            .clickable { showAiRecommender = true }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, "AI", tint = accent, modifier = Modifier.size(15.dp))
                        Text("AI", color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                    }
                    IconButton(onClick = {
                        showSearchBar = !showSearchBar
                        if (!showSearchBar) {
                            searchQuery = ""
                            hasSearched = false
                            searchResults = emptyList()
                        }
                    }) {
                        Icon(
                            if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = if (showSearchBar) accent else SpotifyWhite
                        )
                    }
                    IconButton(onClick = { showDirectLinkDialog = true }) {
                        Icon(Icons.Rounded.Link, contentDescription = "Stream Link", tint = accent)
                    }
                    IconButton(onClick = { showSourcesDialog = true }) {
                        Icon(Icons.Rounded.Dns, contentDescription = "Sources", tint = SpotifyWhite)
                    }
                    Box {
                        IconButton(onClick = { showSeriesSettingsSheet = true }) {
                            Icon(
                                Icons.Rounded.Tune,
                                contentDescription = if (isEn) "Series Settings" else "הגדרות סרטים וסדרות",
                                tint = if (displayPrefs.movieDataSaverEnabled) Color(0xFF2ED573) else SpotifyWhite
                            )
                        }
                        if (displayPrefs.movieDataSaverEnabled) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 10.dp, end = 10.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF2ED573))
                            )
                        }
                    }
                }
            }

            // 4-Section Switcher Bar
            val sectionTabs = remember { SeriesHubSection.values().toList() }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(sectionTabs, key = { it.name }) { sec ->
                    val sel = activeSection == sec
                    val badgeCount = when (sec) {
                        SeriesHubSection.LIKED -> likedSeries.size
                        SeriesHubSection.DOWNLOADS -> downloadedEpisodes.size + activeDownloads.size
                        SeriesHubSection.WATCHLIST -> watchlist.size
                        SeriesHubSection.DISCOVER -> 0
                    }
                    val icon = when (sec) {
                        SeriesHubSection.DISCOVER -> Icons.Rounded.Explore
                        SeriesHubSection.LIKED -> Icons.Rounded.Favorite
                        SeriesHubSection.DOWNLOADS -> Icons.Rounded.DownloadDone
                        SeriesHubSection.WATCHLIST -> Icons.Rounded.Bookmark
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.background(if (sel) accent else SpotifyCard)
                            )
                            .clickable {
                                activeSection = sec
                                if (sec != SeriesHubSection.DISCOVER) hasSearched = false
                            }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            icon,
                            null,
                            tint = when {
                                sel && !lg.isActive -> onAccent
                                sec == SeriesHubSection.LIKED && likedSeries.isNotEmpty() -> Color(0xFFFF4D9E)
                                sel -> accent
                                else -> SpotifySubtle
                            },
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (badgeCount > 0) "${sec.label(isEn)} ($badgeCount)" else sec.label(isEn),
                            color = if (sel && !lg.isActive) onAccent else SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
            }

            // Expandable Search Bar
            AnimatedVisibility(visible = showSearchBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                if (isEn) "Search TV series by title..." else "חפש סדרה לפי שם...",
                                fontSize = 13.5.sp
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = accent, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchQuery = ""
                                    hasSearched = false
                                    searchResults = emptyList()
                                }) {
                                    Icon(Icons.Rounded.Close, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { runSearch() },
                        enabled = searchQuery.isNotBlank() && !isSearching,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)
                    ) {
                        Text(if (isEn) "Go" else "חפש", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Genre Filter Chips
            if (activeSection == SeriesHubSection.DISCOVER && !hasSearched) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(OmniBeatSeriesGenres, key = { it.key }) { g ->
                        val selected = selectedGenre.key == g.key
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = selected)
                                    else Modifier.background(if (selected) accent else SpotifyCard)
                                )
                                .clickable { selectedGenre = g }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = g.label(isEn),
                                color = if (selected && !lg.isActive) onAccent else SpotifyWhite,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            if (activeSection != SeriesHubSection.DOWNLOADS) {
                OmniBeatCatalogFilterBar(
                    filter = catalogFilter,
                    isEn = isEn,
                    onFilterChange = { catalogFilter = it }
                )
            }

            // Main Feed
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 115.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (activeDownloads.isNotEmpty()) {
                    items(activeDownloads.values.toList(), key = { "tv_actdl_${it.movieId}" }) { prog ->
                        ActiveMovieDownloadCard(
                            progress = prog,
                            isEn = isEn,
                            onCancel = { OmniBeatMovieDownloadManager.cancelDownload(prog.movieId) }
                        )
                    }
                }

                if (activeSection == SeriesHubSection.DOWNLOADS) {
                    if (downloadedEpisodes.isEmpty() && activeDownloads.isEmpty()) {
                        item(key = "tv_dl_empty") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.DownloadForOffline, null, tint = SpotifySubtle, modifier = Modifier.size(46.dp))
                                Text(
                                    if (isEn) "No downloaded episodes yet." else "עדיין לא הורדת פרקים למכשיר.",
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    if (isEn) "Open any series, pick a season, and tap Download next to any episode."
                                    else "פתח כל סדרה, בחר עונה ולחץ על סמל ההורדה ליד כל פרק לצפייה אופליין.",
                                    color = SpotifySubtle,
                                    fontSize = 12.5.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else if (downloadedEpisodes.isNotEmpty()) {
                        item(key = "tv_dl_hdr") {
                            val totalMb = downloadedEpisodes.sumOf { it.sizeBytes } / (1024.0 * 1024.0)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (isEn) "Downloaded Episodes (${downloadedEpisodes.size})" else "פרקים במכשיר (${downloadedEpisodes.size})",
                                    color = SpotifyWhite,
                                    fontSize = 16.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text("%.1f MB".format(totalMb), color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        items(downloadedEpisodes, key = { "tv_dlrec_${it.movie.id}" }) { rec ->
                            DownloadedMovieRowCard(
                                record = rec,
                                referer = activeSource.baseUrl,
                                isLiked = likedSeries.any { it.pageUrl == rec.movie.pageUrl },
                                isEn = isEn,
                                onPlayOffline = {
                                    onPauseMusicIfPlaying()
                                    activeOfflineResumeSec = 0L
                                    activeOfflineRecord = rec
                                },
                                onToggleLike = { OmniBeatSeriesStore.toggleLikedSeries(context, rec.movie) },
                                onDownloadIconDeleteClick = { pendingDeleteDownload = rec }
                            )
                        }
                    }
                } else {
                    if (activeSection == SeriesHubSection.DISCOVER && !hasSearched) {
                        item(key = "ai_series_mood_entry") {
                            AiSeriesMoodEntryCard(
                                isEn = isEn,
                                onOpenAiChat = { showAiRecommender = true },
                                onQuickMoodSelect = { mood ->
                                    aiSelectedMood = mood
                                    showAiRecommender = true
                                    askAiForSeries(mood, "")
                                }
                            )
                        }
                    }

                    if (heroSeries != null && !isLoadingCatalog) {
                        item(key = "tv_hero_${heroSeries.id}") {
                            SeriesHeroCard(
                                series = heroSeries,
                                referer = activeSource.baseUrl,
                                isLiked = likedSeries.any { it.pageUrl == heroSeries.pageUrl },
                                isSaved = watchlist.any { it.pageUrl == heroSeries.pageUrl },
                                isEn = isEn,
                                onOpenClick = { openSeriesPage(heroSeries) },
                                onToggleLike = { OmniBeatSeriesStore.toggleLikedSeries(context, heroSeries) },
                                onToggleSave = { OmniBeatSeriesStore.toggleWatchlist(context, heroSeries) }
                            )
                        }
                    }

                    if (activeSection == SeriesHubSection.DISCOVER && !hasSearched && continueWatching.isNotEmpty()) {
                        item(key = "tv_cw_section") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (isEn) "Continue Watching" else "המשך צפייה בסדרות",
                                    color = SpotifyWhite,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(continueWatching, key = { "tvcw_${it.series.id}" }) { entry ->
                                        ContinueWatchingSeriesCard(
                                            entry = entry,
                                            referer = activeSource.baseUrl,
                                            isEn = isEn,
                                            onClick = { openSeriesPage(entry.series) },
                                            onRemove = { OmniBeatSeriesStore.removeContinueEntry(context, entry.series.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if ((isLoadingCatalog && activeSection == SeriesHubSection.DISCOVER) || isSearching) {
                        item(key = "tv_loading") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = accent, strokeWidth = 3.dp)
                                Text(
                                    text = if (isSearching) {
                                        if (isEn) "Searching TV series..." else "מחפש סדרות..."
                                    } else {
                                        if (isEn) "Loading TV series catalog..." else "טוען סדרות..."
                                    },
                                    color = SpotifySubtle,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    } else if (loadError != null && displayedSeries.isEmpty() && activeSection == SeriesHubSection.DISCOVER) {
                        item(key = "tv_error") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(Icons.Rounded.WifiOff, null, tint = SpotifySubtle, modifier = Modifier.size(40.dp))
                                Text(loadError.orEmpty(), color = SpotifySubtle, fontSize = 13.sp, textAlign = TextAlign.Center)
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = { loadInitialCatalog(activeSource, selectedGenre) },
                                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (isEn) "Retry" else "נסה שוב", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(onClick = { showSourcesDialog = true }, shape = RoundedCornerShape(50)) {
                                        Text(if (isEn) "Sources" else "החלף מקור", color = SpotifyWhite)
                                    }
                                }
                            }
                        }
                    } else if (displayedSeries.isEmpty()) {
                        item(key = "tv_empty") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    when (activeSection) {
                                        SeriesHubSection.LIKED -> Icons.Rounded.FavoriteBorder
                                        SeriesHubSection.WATCHLIST -> Icons.Rounded.BookmarkBorder
                                        else -> Icons.Rounded.LiveTv
                                    },
                                    null,
                                    tint = SpotifySubtle,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = when (activeSection) {
                                        SeriesHubSection.LIKED -> if (isEn) "No liked series yet." else "עדיין לא סימנת סדרות אהובות."
                                        SeriesHubSection.WATCHLIST -> if (isEn) "Your series watchlist is empty." else "עדיין לא שמרת סדרות לרשימה."
                                        else -> if (isEn) "No matching series found." else "לא נמצאו סדרות תואמות."
                                    },
                                    color = SpotifySubtle,
                                    fontSize = 13.5.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        item(key = "tv_grid_hdr") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        activeSection == SeriesHubSection.LIKED -> if (isEn) "Liked Series (${gridSeries.size})" else "סדרות אהובות (${gridSeries.size})"
                                        activeSection == SeriesHubSection.WATCHLIST -> if (isEn) "Saved Series (${gridSeries.size})" else "סדרות שמורות (${gridSeries.size})"
                                        hasSearched -> if (isEn) "Search Results (${gridSeries.size})" else "תוצאות חיפוש (${gridSeries.size})"
                                        selectedGenre.key == "all" -> if (isEn) "Recommended & Trending" else "סדרות מומלצות וחדשות"
                                        else -> selectedGenre.label(isEn)
                                    },
                                    color = SpotifyWhite,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                if (activeSection == SeriesHubSection.DISCOVER && !hasSearched) {
                                    IconButton(
                                        onClick = { loadInitialCatalog(activeSource, selectedGenre) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, "Refresh", tint = accent, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }

                        val rows = gridSeries.chunked(2)
                        itemsIndexed(rows, key = { idx, pair -> "tvrow_${idx}_${pair.first().id}" }) { _, pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { series ->
                                    val isLiked = likedSeries.any { it.pageUrl == series.pageUrl }
                                    SeriesGridCard(
                                        series = series,
                                        referer = activeSource.baseUrl,
                                        isLiked = isLiked,
                                        onToggleLike = { OmniBeatSeriesStore.toggleLikedSeries(context, series) },
                                        onClick = { openSeriesPage(series) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }

                        if (activeSection == SeriesHubSection.DISCOVER && !hasSearched) {
                            item(key = "tv_load_more") {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!isLoadingMore) {
                                                scope.launch {
                                                    isLoadingMore = true
                                                    val nextPage = currentPage + 1
                                                    val more = OmniBeatSeriesRepository.fetchCatalog(activeSource, selectedGenre, page = nextPage)
                                                    if (more.isNotEmpty()) {
                                                        currentPage = nextPage
                                                        catalogSeries = (catalogSeries + more).distinctBy { it.pageUrl.trimEnd('/').lowercase() }
                                                    }
                                                    isLoadingMore = false
                                                }
                                            }
                                        },
                                        enabled = !isLoadingMore,
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        if (isLoadingMore) {
                                            CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(8.dp))
                                        }
                                        Text(
                                            text = if (isLoadingMore) {
                                                if (isEn) "Loading more..." else "טוען סדרות נוספות..."
                                            } else {
                                                if (isEn) "Load More Series" else "טען עוד סדרות"
                                            },
                                            color = SpotifyWhite,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = transientBanner != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 22.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEE181B26))
                    .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 11.dp)
            ) {
                Text(
                    text = transientBanner.orEmpty(),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        }
    }

    if (showSourcesDialog) {
        SeriesSourcesManagerDialog(
            sources = sources,
            activeSourceId = activeSourceId,
            isEn = isEn,
            onDismiss = { showSourcesDialog = false },
            onSelect = { id ->
                OmniBeatSeriesStore.selectSource(context, id)
                showSourcesDialog = false
            },
            onAdd = { name, url -> OmniBeatSeriesStore.addCustomSource(context, name, url) != null },
            onRemove = { id -> OmniBeatSeriesStore.removeCustomSource(context, id) }
        )
    }

    if (showDirectLinkDialog) {
        DirectLinkStreamDialog(
            isEn = isEn,
            onDismiss = { showDirectLinkDialog = false },
            onLaunchLink = { rawUrl, customTitle ->
                showDirectLinkDialog = false
                val cleanUrl = rawUrl.trim()
                val detected = OmniBeatAdaptiveStreamRouter.classifyOrigin(cleanUrl)
                val finalTitle = customTitle.trim().ifBlank { if (isEn) "Direct Episode Stream" else "הזרמת פרק ישירה" }
                val item = MovieItem(
                    id = "tv_custom_${cleanUrl.hashCode()}",
                    title = finalTitle,
                    pageUrl = cleanUrl,
                    quality = "HD",
                    sourceId = "custom_tv_link",
                    isSeries = true
                )
                val srv = MovieServerOption(
                    id = "tv_csrv_${cleanUrl.hashCode()}",
                    label = "${detected.label(isEn)} (${OmniBeatAdaptiveStreamRouter.previewStrategyLabel(detected, isEn)})",
                    quality = "HD",
                    langLabel = detected.shortTag,
                    embedUrl = if (detected != MovieStreamOrigin.DIRECT_VIDEO) cleanUrl else "",
                    directStreamUrl = if (detected == MovieStreamOrigin.DIRECT_VIDEO) cleanUrl else "",
                    isHeadlessPageExtractor = false
                )
                onPauseMusicIfPlaying()
                activePlayerServerIdx = 0
                activePlayerResumeSec = 0L
                activePlayerData = MovieDetailData(movie = item, servers = listOf(srv), seasonNumber = 1, episodeNumber = 1)
            }
        )
    }

    if (showAiRecommender) {
        OmniBeatAiSeriesRecommenderOverlay(
            messages = aiMessages,
            selectedMood = aiSelectedMood,
            isThinking = aiIsThinking,
            referer = activeSource.baseUrl,
            isEn = isEn,
            onSelectMood = { m -> aiSelectedMood = if (aiSelectedMood?.key == m.key) null else m },
            onQuickMoodAsk = { m ->
                aiSelectedMood = m
                askAiForSeries(m, "")
            },
            onSendPrompt = { txt -> askAiForSeries(aiSelectedMood, txt) },
            onResetChat = {
                aiMessages = emptyList()
                aiSelectedMood = null
            },
            onSelectSeries = { picked ->
                showAiRecommender = false
                openSeriesPage(picked)
            },
            onSearchTitle = { qTitle ->
                showAiRecommender = false
                showSearchBar = true
                searchQuery = qTitle
                runSearch()
            },
            onClose = { showAiRecommender = false }
        )
    }

    SeriesSharedDialogsOverlay(
        downloadOptionTarget = downloadOptionTarget,
        pendingDeleteDownload = pendingDeleteDownload,
        isEn = isEn,
        onDismissDownloadOption = { downloadOptionTarget = null },
        onStartDownload = { target, withSubs, embedSingleFile ->
            downloadOptionTarget = null
            OmniBeatMovieDownloadManager.startMovieDownload(
                context = context,
                detail = target,
                source = activeSource,
                serverIndex = 0,
                includeSubtitles = withSubs,
                embedSubtitlesInSingleFile = embedSingleFile,
                preferredSubtitleTrack = OmniBeatDetectedStreamCache.getOnScreenSubtitleTrack(target.movie.pageUrl),
                isEn = isEn
            )
        },
        onDismissDelete = { pendingDeleteDownload = null },
        onConfirmDelete = { rec ->
            OmniBeatMoviesStore.deleteDownloadedMovie(context, rec.movie)
            pendingDeleteDownload = null
            transientBanner = if (isEn) "Deleted from device" else "הפרק נמחק מהמכשיר"
        }
    )

    if (showSeriesSettingsSheet) {
        MoviesHubSettingsSheet(
            displayPrefs = displayPrefs,
            isEn = isEn,
            onApplyPreset = { preset -> OmniBeatMoviesStore.applyLightingPreset(context, preset) },
            onUpdateDisplayPrefs = { transform -> OmniBeatMoviesStore.updateDisplayPrefs(context, transform) },
            onDismiss = { showSeriesSettingsSheet = false }
        )
    }
}

@Composable
private fun SeriesSharedDialogsOverlay(
    downloadOptionTarget: MovieDetailData?,
    pendingDeleteDownload: DownloadedMovieRecord?,
    isEn: Boolean,
    onDismissDownloadOption: () -> Unit,
    onStartDownload: (MovieDetailData, Boolean, Boolean) -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: (DownloadedMovieRecord) -> Unit
) {
    downloadOptionTarget?.let { target ->
        val cachedScreenSub = OmniBeatDetectedStreamCache.getOnScreenSubtitleTrack(target.movie.pageUrl)
        MovieDownloadOptionsDialog(
            movieTitle = target.movie.title,
            isEn = isEn,
            onScreenSubtitleLabel = cachedScreenSub?.label.orEmpty(),
            onDismiss = onDismissDownloadOption,
            onDownloadEmbeddedSingleFile = { onStartDownload(target, true, true) },
            onDownloadWithSubtitles = { onStartDownload(target, true, false) },
            onDownloadVideoOnly = { onStartDownload(target, false, false) }
        )
    }

    pendingDeleteDownload?.let { rec ->
        AlertDialog(
            onDismissRequest = onDismissDelete,
            containerColor = lgSheetBg(),
            title = {
                Text(
                    if (isEn) "Delete Downloaded Episode?" else "מחיקת פרק שהורד",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Text(
                    if (isEn) "Delete \"${rec.movie.title}\" (${rec.sizeMbLabel}) from your device?"
                    else "למחוק את \"${rec.movie.title}\" (${rec.sizeMbLabel}) מהמכשיר?",
                    color = SpotifySubtle,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = { onConfirmDelete(rec) },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(if (isEn) "Delete" else "מחק", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDelete) {
                    Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
                }
            }
        )
    }

}

// =====================================================================
// 2. FULL-SCREEN SERIES DETAIL PAGE (Info + Organized Seasons Grid with Posters)
// =====================================================================
@Composable
private fun SeriesDetailFullScreen(
    series: MovieItem,
    detail: SeriesDetailData?,
    isLoading: Boolean,
    isResolvingEpisode: Boolean,
    referer: String,
    isBuiltInSource: Boolean,
    isLiked: Boolean,
    isSaved: Boolean,
    continueEntry: SeriesContinueEntry?,
    isEn: Boolean,
    onBack: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleSave: () -> Unit,
    onOpenSeason: (SeriesSeason) -> Unit,
    onQuickContinueOrStart: () -> Unit,
    onSelectRelated: (MovieItem) -> Unit
) {
    val context = LocalContext.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val lg = LocalLiquidGlass.current

    val seasons = detail?.seasons.orEmpty()
    val totalEpisodes = remember(seasons) { seasons.sumOf { it.episodes.size } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 86.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Backdrop Header
            item(key = "sd_hero") {
                Box(modifier = Modifier.fillMaxWidth().height(320.dp)) {
                    MoviePosterImage(
                        url = series.backdropUrl.ifBlank { series.posterUrl },
                        referer = referer,
                        contentDescription = series.title,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.45f),
                                    0.45f to Color.Black.copy(alpha = 0.58f),
                                    1f to SpotifyBlack
                                )
                            )
                    )

                    // Top Navigation Row
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                        ) {
                            Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                onClick = onToggleLike,
                                modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                            ) {
                                Icon(
                                    if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    "Like",
                                    tint = if (isLiked) Color(0xFFFF4D9E) else Color.White
                                )
                            }
                            IconButton(
                                onClick = onToggleSave,
                                modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                            ) {
                                Icon(
                                    if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    "Save",
                                    tint = if (isSaved) accent else Color.White
                                )
                            }
                            IconButton(
                                onClick = {
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        val payload = if (isBuiltInSource && DooPlayMoviesRepository.isSourceWebsiteUrl(series.pageUrl, referer)) {
                                            "${series.title} • OmniBeat"
                                        } else {
                                            "${series.title}\n${series.pageUrl}"
                                        }
                                        putExtra(Intent.EXTRA_TEXT, payload)
                                    }, series.title))
                                },
                                modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                            ) {
                                Icon(Icons.Rounded.Share, "Share", tint = Color.White)
                            }
                        }
                    }

                    // Poster + Metadata Row pinned at bottom of hero
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        MoviePosterImage(
                            url = series.posterUrl,
                            referer = referer,
                            contentDescription = series.title,
                            modifier = Modifier
                                .width(104.dp)
                                .height(152.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(14.dp))
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = series.title,
                                color = Color.White,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val orig = detail?.originalTitle.orEmpty().ifBlank { series.originalTitle }
                            if (orig.isNotBlank() && !orig.equals(series.title, true)) {
                                Text(orig, color = Color.White.copy(alpha = 0.68f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (series.year.isNotBlank()) {
                                    Text(series.year, color = SpotifySubtle, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                                if (series.rating.isNotBlank()) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(14.dp))
                                        Text(series.rating, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (seasons.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(accent.copy(alpha = 0.22f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = if (isEn) "${seasons.size} Seasons" else "${seasons.size} עונות",
                                            color = accent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            }
                            val genres = detail?.genres?.ifEmpty { series.genres }.orEmpty()
                            if (genres.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(genres) { g ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(SpotifyCard)
                                                .padding(horizontal = 8.dp, vertical = 3.dp)
                                        ) {
                                            Text(g, color = SpotifySubtle, fontSize = 10.5.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Primary Watch / Continue CTA + Optional Google Sign-In Banner
            item(key = "sd_actions") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onQuickContinueOrStart,
                        enabled = !isLoading && !isResolvingEpisode && seasons.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        if (isResolvingEpisode) {
                            CircularProgressIndicator(color = onAccent, strokeWidth = 2.2.dp, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(if (isEn) "Loading Episode..." else "טוען פרק...", fontWeight = FontWeight.ExtraBold)
                        } else {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(6.dp))
                            val btnText = if (continueEntry != null) {
                                if (isEn) "Continue S${continueEntry.seasonNumber} E${continueEntry.episodeNumber}"
                                else "המשך צפייה (עונה ${continueEntry.seasonNumber} • פרק ${continueEntry.episodeNumber})"
                            } else {
                                if (isEn) "Watch Season 1 • Ep 1" else "התחל צפייה (עונה 1 • פרק 1)"
                            }
                            Text(btnText, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        }
                    }

                }
            }

            // Synopsis
            val syn = detail?.synopsis.orEmpty().ifBlank { series.synopsis }
            if (syn.isNotBlank()) {
                item(key = "sd_syn") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(if (isEn) "Overview" else "תקציר הסדרה", color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                        Text(syn, color = SpotifySubtle, fontSize = 13.sp, lineHeight = 19.5.sp)
                    }
                }
            }

            // Seasons Section Header
            item(key = "sd_seasons_hdr") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isEn) "Seasons (${seasons.size})" else "עונות (${seasons.size})",
                        color = SpotifyWhite,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black
                    )
                    if (totalEpisodes > 0) {
                        Text(
                            text = if (isEn) "$totalEpisodes Episodes" else "$totalEpisodes פרקים בסה״כ",
                            color = accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Seasons Grid with Dedicated Posters!
            if (isLoading) {
                item(key = "sd_loading_seasons") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(28.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(color = accent, strokeWidth = 2.8.dp, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            if (isEn) "Loading seasons & posters..." else "טוען עונות, פוסטרים ופרקים...",
                            color = SpotifySubtle,
                            fontSize = 13.sp
                        )
                    }
                }
            } else {
                val seasonRows = seasons.chunked(2)
                itemsIndexed(seasonRows, key = { idx, pair -> "srow_${idx}_${pair.first().seasonNumber}" }) { _, pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { season ->
                            SeasonPosterCard(
                                season = season,
                                fallbackPoster = series.posterUrl,
                                referer = referer,
                                isEn = isEn,
                                onClick = { onOpenSeason(season) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }

            // Related Series
            val related = detail?.relatedSeries.orEmpty()
            if (related.isNotEmpty()) {
                item(key = "sd_related") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (isEn) "More Like This" else "סדרות דומות",
                            color = SpotifyWhite,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(related, key = { "rel_tv_${it.id}" }) { rel ->
                                Column(
                                    modifier = Modifier
                                        .width(108.dp)
                                        .clickable { onSelectRelated(rel) }
                                ) {
                                    MoviePosterImage(
                                        url = rel.posterUrl,
                                        referer = referer,
                                        contentDescription = rel.title,
                                        modifier = Modifier.fillMaxWidth().height(152.dp).clip(RoundedCornerShape(12.dp))
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(rel.title, color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeasonPosterCard(
    season: SeriesSeason,
    fallbackPoster: String,
    referer: String,
    isEn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp)
                else Modifier
                    .background(SpotifyCard)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            )
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.70f)
        ) {
            MoviePosterImage(
                url = season.posterUrl.ifBlank { fallbackPoster },
                referer = referer,
                contentDescription = season.title,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.82f)
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.92f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (isEn) "S${season.seasonNumber}" else "עונה ${season.seasonNumber}",
                    color = lgOnAccent(),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Black
                )
            }
            if (season.episodes.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (isEn) "${season.episodes.size} eps" else "${season.episodes.size} פרקים",
                        color = Color.White,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Text(
                text = if (isEn) "Season ${season.seasonNumber}" else "עונה ${season.seasonNumber}",
                color = SpotifyWhite,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subLine = listOf(
                season.year,
                if (season.episodes.isNotEmpty()) {
                    if (isEn) "${season.episodes.size} Episodes" else "${season.episodes.size} פרקים"
                } else ""
            ).filter { it.isNotBlank() }.joinToString(" • ")
            if (subLine.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(subLine, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

// =====================================================================
// 3. FULL-SCREEN SEASON EPISODES PAGE (All Episodes + Quick Season Tabs)
// =====================================================================
@Composable
private fun SeasonEpisodesFullScreen(
    detail: SeriesDetailData,
    season: SeriesSeason,
    referer: String,
    continueEntry: SeriesContinueEntry? = null,
    downloadedEpisodes: List<DownloadedMovieRecord>,
    activeDownloads: Map<String, MovieDownloadProgress>,
    isResolvingEpisode: Boolean,
    isEn: Boolean,
    onSelectSeason: (Int) -> Unit,
    onPlayEpisode: (SeriesEpisode) -> Unit,
    onDownloadEpisode: (SeriesEpisode) -> Unit,
    onBack: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val lg = LocalLiquidGlass.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
            .statusBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, "Back", tint = SpotifyWhite)
                    }
                    Column {
                        Text(
                            text = detail.series.title,
                            color = SpotifyWhite,
                            fontSize = 17.5.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isEn) "Season ${season.seasonNumber} • ${season.episodes.size} Episodes"
                            else "עונה ${season.seasonNumber} • ${season.episodes.size} פרקים",
                            color = accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                if (isResolvingEpisode) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.4.dp, modifier = Modifier.padding(end = 12.dp).size(20.dp))
                }
            }

            // Quick Season Switcher Pills
            if (detail.seasons.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(detail.seasons, key = { "sp_${it.seasonNumber}" }) { s ->
                        val sel = s.seasonNumber == season.seasonNumber
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                    else Modifier.background(if (sel) accent else SpotifyCard)
                                )
                                .clickable { onSelectSeason(s.seasonNumber) }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = if (isEn) "Season ${s.seasonNumber}" else "עונה ${s.seasonNumber}",
                                color = if (sel && !lg.isActive) onAccent else SpotifyWhite,
                                fontSize = 12.sp,
                                fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 10.dp, bottom = 90.dp),
                verticalArrangement = Arrangement.spacedBy(11.dp)
            ) {
                // Season Header Banner Card
                item(key = "ep_season_banner_${season.seasonNumber}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF161924))
                            .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MoviePosterImage(
                            url = season.posterUrl.ifBlank { detail.series.posterUrl },
                            referer = referer,
                            contentDescription = season.title,
                            modifier = Modifier.width(64.dp).height(92.dp).clip(RoundedCornerShape(10.dp))
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (isEn) "Season ${season.seasonNumber}" else "עונה ${season.seasonNumber}",
                                color = SpotifyWhite,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = listOf(
                                    if (isEn) "${season.episodes.size} Episodes" else "${season.episodes.size} פרקים",
                                    season.year
                                ).filter { it.isNotBlank() }.joinToString(" • "),
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isEn) "Tap any episode to stream or download" else "לחץ על כל פרק לצפייה מיידית או הורדה למכשיר",
                                color = SpotifySubtle,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }

                // All Episodes List
                items(season.episodes, key = { it.id }) { ep ->
                    val epId = "${detail.series.id}_s${season.seasonNumber}e${ep.episodeNumber}"
                    val dlRec = downloadedEpisodes.firstOrNull {
                        it.movie.id == epId || (ep.pageUrl.isNotBlank() && it.movie.pageUrl == ep.pageUrl)
                    }
                    val dlProg = activeDownloads[epId]
                    val isLastWatched = continueEntry != null &&
                        continueEntry.seasonNumber == season.seasonNumber &&
                        continueEntry.episodeNumber == ep.episodeNumber
                    EpisodeRowCard(
                        episode = ep,
                        fallbackImage = season.posterUrl.ifBlank { detail.series.backdropUrl.ifBlank { detail.series.posterUrl } },
                        referer = referer,
                        isLastWatched = isLastWatched,
                        isDownloaded = dlRec != null,
                        downloadProgress = dlProg,
                        isEn = isEn,
                        onPlay = { onPlayEpisode(ep) },
                        onDownload = { onDownloadEpisode(ep) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeRowCard(
    episode: SeriesEpisode,
    fallbackImage: String,
    referer: String,
    isLastWatched: Boolean = false,
    isDownloaded: Boolean,
    downloadProgress: MovieDownloadProgress?,
    isEn: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp)
                else Modifier
                    .background(if (isLastWatched) accent.copy(alpha = 0.14f) else SpotifyCard)
                    .border(
                        if (isLastWatched) 1.5.dp else 1.dp,
                        if (isLastWatched) accent.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.06f),
                        RoundedCornerShape(16.dp)
                    )
            )
            .clickable(onClick = onPlay)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Episode Thumbnail (16:10 landscape still)
        Box(
            modifier = Modifier
                .width(114.dp)
                .height(72.dp)
                .clip(RoundedCornerShape(11.dp))
        ) {
            MoviePosterImage(
                url = episode.stillUrl.ifBlank { fallbackImage },
                referer = referer,
                contentDescription = episode.title,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.66f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(5.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.74f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (isEn) "E${episode.episodeNumber}" else "פרק ${episode.episodeNumber}",
                    color = accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (isLastWatched) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.24f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (isEn) "Last Watched" else "הפרק האחרון שהוצג",
                        color = accent,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
            val cleanTitle = episode.title.ifBlank { if (isEn) "Episode ${episode.episodeNumber}" else "פרק ${episode.episodeNumber}" }
            Text(
                text = cleanTitle,
                color = SpotifyWhite,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 17.sp
            )
            val metaLine = listOf(episode.airDate, episode.runtimeLabel).filter { it.isNotBlank() }.joinToString(" • ")
            if (metaLine.isNotBlank()) {
                Text(metaLine, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1)
            }
            if (episode.overview.isNotBlank()) {
                Text(
                    text = episode.overview,
                    color = SpotifySubtle.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 14.5.sp
                )
            }
        }

        // Download / Downloaded / Progress Button
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (isDownloaded || downloadProgress != null) accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onDownload),
            contentAlignment = Alignment.Center
        ) {
            when {
                downloadProgress != null -> {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.2.dp, modifier = Modifier.size(18.dp))
                }
                isDownloaded -> {
                    Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = accent, modifier = Modifier.size(19.dp))
                }
                else -> {
                    Icon(Icons.Rounded.Download, "Download", tint = SpotifyWhite, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}

// =====================================================================
// 4. SERIES CARDS, SOURCES DIALOG & AI SERIES CONCIERGE UI
// =====================================================================

@Composable
private fun SeriesHeroCard(
    series: MovieItem,
    referer: String,
    isLiked: Boolean,
    isSaved: Boolean,
    isEn: Boolean,
    onOpenClick: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleSave: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .height(230.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onOpenClick)
    ) {
        MoviePosterImage(
            url = series.backdropUrl.ifBlank { series.posterUrl },
            referer = referer,
            contentDescription = series.title,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.12f),
                        0.45f to Color.Black.copy(alpha = 0.45f),
                        1f to Color.Black.copy(alpha = 0.92f)
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(if (isEn) "SERIES" else "סדרה", color = onAccent, fontSize = 10.sp, fontWeight = FontWeight.Black)
                }
                if (series.year.isNotBlank()) {
                    Text(series.year, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (series.rating.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(14.dp))
                        Text(series.rating, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(
                text = series.title,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onOpenClick,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    modifier = Modifier.height(38.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isEn) "Seasons & Episodes" else "עונות ופרקים", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                ) {
                    Icon(
                        if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        "Like",
                        tint = if (isLiked) Color(0xFFFF4D9E) else Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onToggleSave,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                ) {
                    Icon(
                        if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        "Save",
                        tint = if (isSaved) accent else Color.White,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingSeriesCard(
    entry: SeriesContinueEntry,
    referer: String,
    isEn: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .width(164.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.background(SpotifyCard))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(94.dp)) {
            MoviePosterImage(
                url = entry.series.backdropUrl.ifBlank { entry.series.posterUrl },
                referer = referer,
                contentDescription = entry.series.title,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(5.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(13.dp))
            }
            LinearProgressIndicator(
                progress = { entry.progressFraction.coerceAtLeast(0.08f) },
                color = accent,
                trackColor = Color.White.copy(alpha = 0.25f),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)
            )
        }
        Column(modifier = Modifier.padding(9.dp)) {
            Text(entry.series.title, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = if (isEn) "S${entry.seasonNumber} • E${entry.episodeNumber}" else "עונה ${entry.seasonNumber} • פרק ${entry.episodeNumber}",
                color = accent,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SeriesGridCard(
    series: MovieItem,
    referer: String,
    isLiked: Boolean,
    onToggleLike: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.background(SpotifyCard))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(0.69f)) {
            MoviePosterImage(
                url = series.posterUrl,
                referer = referer,
                contentDescription = series.title,
                modifier = Modifier.fillMaxSize()
            )
            if (series.rating.isNotBlank()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(12.dp))
                    Text(series.rating, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(accent.copy(alpha = 0.88f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text("HD", color = lgOnAccent(), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(onClick = onToggleLike),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    "Like",
                    tint = if (isLiked) Color(0xFFFF4D9E) else Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = series.title,
                color = SpotifyWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.5.sp
            )
            if (series.year.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(series.year, color = SpotifySubtle, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun SeriesSourcesManagerDialog(
    sources: List<MovieSourceSite>,
    activeSourceId: String,
    isEn: Boolean,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
    onAdd: (String, String) -> Boolean,
    onRemove: (String) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    var nameInput by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = {
            Text(
                if (isEn) "TV Series Sources" else "מקורות הזרמת סדרות",
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                sources.forEach { src ->
                    val sel = src.id == activeSourceId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) accent.copy(alpha = 0.18f) else SpotifyCard)
                            .border(1.dp, if (sel) accent else Color.Transparent, RoundedCornerShape(12.dp))
                            .clickable { onSelect(src.id) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (src.isBuiltIn) {
                                    if (isEn) "Built-in Series Server (HE)" else "שרת סדרות מובנה (עברית)"
                                } else src.name,
                                color = SpotifyWhite,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp
                            )
                            Text(
                                text = if (src.isBuiltIn) {
                                    if (isEn) "Default built-in streaming source" else "מקור ברירת מחדל מובנה"
                                } else src.baseUrl,
                                color = SpotifySubtle,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!src.isBuiltIn) {
                            IconButton(onClick = { onRemove(src.id) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, "Remove", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                            }
                        } else if (sel) {
                            Icon(Icons.Rounded.Check, null, tint = accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                HorizontalDivider(color = SpotifyCard)
                Text(
                    if (isEn) "Add Custom Series Source:" else "הוסף מקור סדרות נוסף:",
                    color = SpotifyWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    placeholder = { Text(if (isEn) "Source name (optional)" else "שם המקור (אופציונלי)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it; errMsg = null },
                    placeholder = { Text("https://...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errMsg != null) {
                    Text(errMsg.orEmpty(), color = Color(0xFFFF8A80), fontSize = 11.5.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (urlInput.isBlank()) onDismiss()
                    else if (onAdd(nameInput, urlInput)) onDismiss()
                    else errMsg = if (isEn) "Invalid URL" else "כתובת אתר לא תקינה"
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(50)
            ) {
                Text(if (urlInput.isBlank()) (if (isEn) "Close" else "סגור") else (if (isEn) "Add & Switch" else "הוסף והפעל"), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
            }
        }
    )
}

@Composable
private fun AiSeriesMoodEntryCard(
    isEn: Boolean,
    onOpenAiChat: () -> Unit,
    onQuickMoodSelect: (MovieMoodPreset) -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(18.dp))
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp, tintColor = accent, tintStrength = 0.24f)
                else Modifier
                    .background(Brush.linearGradient(listOf(Color(0xFF1A1530), Color(0xFF111B2E), Color(0xFF171326))))
                    .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
            )
            .clickable(onClick = onOpenAiChat)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(accent, Color(0xFF8B5CF6)))),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Column {
                    Text(
                        text = if (isEn) "AI Series Picks by Mood" else "הצעות סדרות מה-AI לפי מצב רוח",
                        color = SpotifyWhite,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isEn) "Pick a mood or write to AI freely" else "בחר מצב רוח או כתוב ל-AI איזו סדרה בא לך להתחיל",
                        color = SpotifySubtle,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.20f))
                    .border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(if (isEn) "Ask AI" else "כתוב ל-AI", color = accent, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(OmniBeatSeriesMoods.take(6), key = { "qs_mood_${it.key}" }) { mood ->
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.08f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .clickable { onQuickMoodSelect(mood) }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(iconForMovieMood(mood.key), null, tint = accent, modifier = Modifier.size(14.dp))
                    Text(mood.label(isEn), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun OmniBeatAiSeriesRecommenderOverlay(
    messages: List<AiMovieChatMessage>,
    selectedMood: MovieMoodPreset?,
    isThinking: Boolean,
    referer: String,
    isEn: Boolean,
    onSelectMood: (MovieMoodPreset) -> Unit,
    onQuickMoodAsk: (MovieMoodPreset) -> Unit,
    onSendPrompt: (String) -> Unit,
    onResetChat: () -> Unit,
    onSelectSeries: (MovieItem) -> Unit,
    onSearchTitle: (String) -> Unit,
    onClose: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val lg = LocalLiquidGlass.current
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, isThinking) {
        val total = messages.size + (if (isThinking) 1 else 0)
        if (total > 0) runCatching { listState.animateScrollToItem(total - 1) }
    }

    val examples = remember(isEn) {
        if (isEn) {
            listOf(
                "Addictive sci-fi or cyberpunk series like Arcane",
                "Smart thriller series with twists every episode",
                "Short, genuinely funny sitcom to unwind",
                "Top prestige crime drama like Breaking Bad"
            )
        } else {
            listOf(
                "סדרת מדע בדיוני או סייברפאנק ממכרת כמו ארקיין",
                "סדרת מתח חכמה עם טוויסטים בכל פרק",
                "קומדיה קלילה ומצחיקה עם פרקים קצרים",
                "דרמת פשע ברמה הכי גבוהה כמו שובר שורות"
            )
        }
    }

    fun submitInput() {
        val txt = inputText.trim()
        if (txt.isBlank() && selectedMood == null) return
        if (isThinking) return
        inputText = ""
        onSendPrompt(txt)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF171326), SpotifyBlack)))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onClose) { Icon(Icons.Rounded.ArrowBack, "Back", tint = SpotifyWhite) }
                    Box(
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(Brush.linearGradient(listOf(accent, Color(0xFF8B5CF6)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(if (isEn) "AI Series Concierge" else "הצעות סדרות AI", color = SpotifyWhite, fontSize = 17.sp, fontWeight = FontWeight.Black)
                        Text(if (isEn) "Pick a mood or chat freely" else "בחר מצב רוח או כתוב בחופשיות מה בא לך", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (messages.isNotEmpty()) {
                    IconButton(onClick = onResetChat, enabled = !isThinking) {
                        Icon(Icons.Rounded.Refresh, "Reset", tint = SpotifySubtle)
                    }
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(OmniBeatSeriesMoods, key = { "aitv_m_${it.key}" }) { mood ->
                    val isSel = selectedMood?.key == mood.key
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = isSel)
                                else Modifier
                                    .background(if (isSel) accent else SpotifyCard)
                                    .border(1.dp, if (isSel) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                            )
                            .clickable(enabled = !isThinking) {
                                if (inputText.isNotBlank()) onSelectMood(mood) else onQuickMoodAsk(mood)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(iconForMovieMood(mood.key), null, tint = if (isSel && !lg.isActive) onAccent else accent, modifier = Modifier.size(15.dp))
                        Text(mood.label(isEn), color = if (isSel && !lg.isActive) onAccent else SpotifyWhite, fontSize = 12.sp, fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold)
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            if (messages.isEmpty() && !isThinking) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(if (isEn) "Try asking the AI:" else "רעיונות שאפשר לכתוב ל-AI:", color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    examples.forEach { sample ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(SpotifyCard)
                                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                                .clickable { onSendPrompt(sample) }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(sample, color = SpotifyWhite, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 10.dp))
                            Icon(Icons.Rounded.Send, null, tint = accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        if (msg.isUser) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 290.dp)
                                        .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp))
                                        .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.90f), Color(0xFF7C4DFF).copy(alpha = 0.88f))))
                                        .padding(horizontal = 14.dp, vertical = 10.dp)
                                ) {
                                    Text(msg.text, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color(0xFF171A26))
                                        .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                                        .padding(13.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, null, tint = accent, modifier = Modifier.size(17.dp))
                                    Text(msg.text, color = SpotifyWhite, fontSize = 13.5.sp, lineHeight = 19.sp, modifier = Modifier.weight(1f))
                                }
                                msg.picks.forEach { pick ->
                                    val show = pick.movie
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(SpotifyCard)
                                            .border(1.dp, if (show != null) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                                            .clickable { if (show != null) onSelectSeries(show) else onSearchTitle(pick.searchQuery.ifBlank { pick.title }) }
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        if (show != null) {
                                            MoviePosterImage(
                                                url = show.posterUrl,
                                                referer = referer,
                                                contentDescription = show.title,
                                                modifier = Modifier.width(62.dp).height(88.dp).clip(RoundedCornerShape(10.dp))
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier.width(62.dp).height(88.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF1B1F30)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(Icons.Rounded.LiveTv, null, tint = accent.copy(alpha = 0.7f), modifier = Modifier.size(26.dp))
                                            }
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                if (pick.matchScore >= 70) {
                                                    Box(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(Color(0xFF163022))
                                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            "${pick.matchScore}%",
                                                            color = Color(0xFF4ADE80),
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.ExtraBold
                                                        )
                                                    }
                                                }
                                                if (pick.vibeTag.isNotBlank()) {
                                                    Text(pick.vibeTag, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            Text(pick.title, color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            if (pick.reason.isNotBlank()) {
                                                Text(pick.reason, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(if (show != null) accent else Color.White.copy(alpha = 0.12f))
                                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = if (show != null) (if (isEn) "Open" else "פתח") else (if (isEn) "Search" else "חפש"),
                                                color = if (show != null) onAccent else SpotifyWhite,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isThinking) {
                        item(key = "tv_ai_thinking") {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF171A26))
                                    .border(1.dp, accent.copy(alpha = 0.38f), RoundedCornerShape(16.dp))
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = accent, strokeWidth = 2.2.dp, modifier = Modifier.size(18.dp))
                                Text(if (isEn) "AI is picking series for you..." else "ה-AI בוחר סדרות שמתאימות בדיוק למצב הרוח שלך...", color = accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (messages.isNotEmpty() && !isThinking) {
                val quickRefinements = remember(isEn) {
                    if (isEn) {
                        listOf(
                            "More like these" to "Give me 5 more different series like these",
                            "2022+ Only" to "Only recent series from 2022 or newer",
                            "Top Rated" to "Only top-rated prestige series (IMDb 8.0+)",
                            "No Horror" to "Recommend great series without horror"
                        )
                    } else {
                        listOf(
                            "עוד סדרות" to "תן לי עוד 5 סדרות אחרות בסגנון הזה",
                            "חדשות (2022+)" to "רק סדרות חדשות מ-2022 ומעלה",
                            "דירוג גבוה" to "רק סדרות עם דירוג גבוה במיוחד",
                            "בלי אימה" to "תמליץ על סדרות מעולות בלי אימה"
                        )
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    items(quickRefinements, key = { it.first }) { (lbl, prompt) ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accent.copy(alpha = 0.14f))
                                .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(50))
                                .clickable { onSendPrompt(prompt) }
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Text(lbl, color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF11131B))
                    .border(1.dp, Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = { Text(if (isEn) "Write to AI what series you want..." else "כתוב ל-AI איזו סדרה בא לך לראות...", fontSize = 13.sp) },
                    maxLines = 3,
                    shape = RoundedCornerShape(22.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submitInput() }),
                    modifier = Modifier.weight(1f)
                )
                val canSend = !isThinking && (inputText.isNotBlank() || selectedMood != null)
                Box(
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(if (canSend) accent else SpotifyCard).clickable(enabled = canSend) { submitInput() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Send, "Send", tint = if (canSend) onAccent else SpotifySubtle, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
