@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

private enum class MoviesHubSection(val labelHe: String, val labelEn: String) {
    DISCOVER("הצעות", "Discover"),
    LIKED("אהובים", "Liked"),
    DOWNLOADS("הורדות", "Downloads"),
    WATCHLIST("שמורים", "Saved");
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

@Composable
internal fun MoviePosterImage(
    url: String,
    referer: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    var bmp by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isNotBlank()) {
            bmp = DooPlayMoviesRepository.loadPosterBitmap(url, referer = referer)
        }
    }
    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(Color(0xFF1F1630), Color(0xFF131B32), Color(0xFF1A1025))
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bmp
        if (loaded != null && !loaded.isRecycled) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Rounded.Movie,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.24f),
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

// =====================================================================
// 1. OMNIBEAT MOVIES HUB SCREEN (Discover + Liked + Downloads + Watchlist)
// =====================================================================
@Composable
fun OmniBeatMoviesHubScreen(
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
        OmniBeatMoviesStore.ensureLoaded(context)
    }

    val sources by OmniBeatMoviesStore.sources.collectAsState()
    val activeSourceId by OmniBeatMoviesStore.activeSourceId.collectAsState()
    val likedMovies by OmniBeatMoviesStore.likedMovies.collectAsState()
    val watchlist by OmniBeatMoviesStore.watchlist.collectAsState()
    val allDownloadedMovies by OmniBeatMoviesStore.downloadedMovies.collectAsState()
    val downloadedMovies = remember(allDownloadedMovies) {
        allDownloadedMovies.filterNot { OmniBeatMoviesStore.isSeriesOrEpisodeItem(it.movie) }
    }
    val rawContinueWatching by OmniBeatMoviesStore.continueWatching.collectAsState()
    val continueWatching = remember(rawContinueWatching) {
        rawContinueWatching.filterNot { OmniBeatMoviesStore.isSeriesOrEpisodeItem(it.movie) }
    }
    val activeDownloads by OmniBeatMovieDownloadManager.activeDownloads.collectAsState()
    val downloadNotice by OmniBeatMovieDownloadManager.lastNotice.collectAsState()

    val activeSource = remember(sources, activeSourceId) {
        sources.firstOrNull { it.id == activeSourceId } ?: OmniBeatMoviesStore.defaultSources.first()
    }

    var activeSection by remember { mutableStateOf(MoviesHubSection.DISCOVER) }
    var selectedGenre by remember { mutableStateOf(OmniBeatMovieGenres.first()) }
    var catalogMovies by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var currentPage by remember { mutableIntStateOf(1) }
    var isLoadingCatalog by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }

    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<MovieItem>>(emptyList()) }
    var isSearching by remember { mutableStateOf(false) }
    var hasSearched by remember { mutableStateOf(false) }
    var searchRequestSeq by remember { mutableIntStateOf(0) }
    val displayPrefs by OmniBeatMoviesStore.displayPrefs.collectAsState()
    var showSourcesDialog by remember { mutableStateOf(false) }
    var showDirectLinkDialog by remember { mutableStateOf(false) }
    var showMoviesSettingsSheet by remember { mutableStateOf(false) }
    var catalogFilter by remember { mutableStateOf(CatalogFilterState()) }
    var showAiRecommender by remember { mutableStateOf(false) }
    var aiSelectedMood by remember { mutableStateOf<MovieMoodPreset?>(null) }
    var aiMessages by remember { mutableStateOf<List<AiMovieChatMessage>>(emptyList()) }
    var aiIsThinking by remember { mutableStateOf(false) }

    var previewMovie by remember { mutableStateOf<MovieItem?>(null) }
    var previewDetail by remember { mutableStateOf<MovieDetailData?>(null) }
    var isLoadingDetail by remember { mutableStateOf(false) }

    var downloadOptionTarget by remember { mutableStateOf<Pair<MovieDetailData, Int>?>(null) }
    var pendingDeleteDownload by remember { mutableStateOf<DownloadedMovieRecord?>(null) }
    var transientBanner by remember { mutableStateOf<String?>(null) }

    var activePlayerData by remember { mutableStateOf<MovieDetailData?>(null) }
    var activePlayerServerIdx by remember { mutableIntStateOf(0) }
    var activePlayerResumeSec by remember { mutableLongStateOf(0L) }
    var activeOfflineRecord by remember { mutableStateOf<DownloadedMovieRecord?>(null) }
    var activeOfflineResumeSec by remember { mutableLongStateOf(0L) }

    // Ensure portrait layout & system bars are always restored whenever no movie player is active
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
            val list = runCatching { DooPlayMoviesRepository.fetchCatalog(source, genre, page = 1) }.getOrDefault(emptyList())
            catalogMovies = list
            isLoadingCatalog = false
            if (list.isEmpty()) {
                loadError = if (isEn) {
                    "Could not reach ${source.name}. Check your connection or switch source."
                } else {
                    "לא הצלחנו לטעון סרטים מ-${source.name}. בדוק חיבור או נסה רענון / החלפת מקור."
                }
            }
        }
    }

    LaunchedEffect(activeSource.id, selectedGenre.key) {
        if (activeSection == MoviesHubSection.DISCOVER) {
            loadInitialCatalog(activeSource, selectedGenre)
        }
    }

    fun openMovieDetails(movie: MovieItem) {
        previewMovie = movie
        previewDetail = null
        isLoadingDetail = true
        scope.launch {
            val detail = runCatching { DooPlayMoviesRepository.fetchMovieDetails(movie, activeSource) }
                .getOrElse { MovieDetailData(movie = movie) }
            if (previewMovie?.pageUrl == movie.pageUrl) {
                previewDetail = detail
                isLoadingDetail = false
            }
        }
    }

    fun launchCinemaPlayer(detail: MovieDetailData, serverIndex: Int = 0, resumeSec: Long = 0L) {
        onPauseMusicIfPlaying()
        previewMovie = null
        activePlayerServerIdx = serverIndex.coerceIn(0, (detail.servers.size - 1).coerceAtLeast(0))
        activePlayerResumeSec = resumeSec.coerceAtLeast(0L)
        activePlayerData = detail
    }

    fun launchOfflinePlayer(record: DownloadedMovieRecord) {
        onPauseMusicIfPlaying()
        previewMovie = null
        val savedPos = continueWatching.firstOrNull {
            it.movie.id == record.movie.id || it.movie.pageUrl == record.movie.pageUrl
        }?.positionSec ?: 0L
        activeOfflineResumeSec = savedPos
        activeOfflineRecord = record
    }

    fun runSearch() {
        val q = searchQuery.trim()
        if (q.isBlank()) {
            searchRequestSeq++
            hasSearched = false
            searchResults = emptyList()
            isSearching = false
            return
        }
        val reqId = ++searchRequestSeq
        val targetSource = activeSource
        activeSection = MoviesHubSection.DISCOVER
        isSearching = true
        hasSearched = true
        searchResults = emptyList()
        scope.launch {
            val found = runCatching { DooPlayMoviesRepository.searchMovies(targetSource, q) }.getOrDefault(emptyList())
            if (searchRequestSeq == reqId) {
                searchResults = found
                isSearching = false
            }
        }
    }

    fun askAiForMovies(mood: MovieMoodPreset?, promptText: String) {
        if (aiIsThinking) return
        val trimmed = promptText.trim()
        val activeMood = if (trimmed.isNotBlank()) {
            val validGenreKeys = OmniBeatMovieGenres.map { it.key }.toSet()
            val qIntent = OmniBeatAiQueryAnalyzer.analyze(trimmed, validGenreKeys)
            val isSpecificNewTopic = qIntent.specificTokens.isNotEmpty() ||
                qIntent.likeTitle.isNotBlank() ||
                (qIntent.wantedGenres.isNotEmpty() && mood != null && qIntent.wantedGenres.none { it in mood.genreKeys })
            if (isSpecificNewTopic) {
                aiSelectedMood = null
                null
            } else {
                mood ?: aiSelectedMood
            }
        } else {
            mood ?: aiSelectedMood
        }
        if (trimmed.isBlank() && activeMood == null) return
        val displayUserText = when {
            trimmed.isNotBlank() -> trimmed
            activeMood != null -> activeMood.prompt(isEn)
            else -> ""
        }
        val historySnapshot = aiMessages
        val userMsg = AiMovieChatMessage(
            id = "usr_${System.currentTimeMillis()}",
            isUser = true,
            text = displayUserText,
            moodKey = activeMood?.key.orEmpty()
        )
        aiMessages = historySnapshot + userMsg
        aiIsThinking = true
        scope.launch {
            val replyMsg = OmniBeatAiMovieEngine.recommendMovies(
                source = activeSource,
                mood = activeMood,
                userMessage = trimmed,
                history = historySnapshot,
                catalogMovies = catalogMovies,
                likedMovies = likedMovies,
                watchlist = watchlist,
                isEn = isEn
            )
            aiMessages = aiMessages + replyMsg
            aiIsThinking = false
        }
    }

    BackHandler(enabled = showAiRecommender || activeOfflineRecord != null || activePlayerData != null || previewMovie != null || activeSection != MoviesHubSection.DISCOVER) {
        when {
            showAiRecommender -> showAiRecommender = false
            activeOfflineRecord != null -> {
                activeOfflineRecord = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
            activePlayerData != null -> {
                activePlayerData = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
            previewMovie != null -> previewMovie = null
            activeSection != MoviesHubSection.DISCOVER -> activeSection = MoviesHubSection.DISCOVER
        }
    }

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

    val playingDetail = activePlayerData
    if (playingDetail != null) {
        OmniBeatMovieCinemaPlayer(
            detail = playingDetail,
            source = activeSource,
            initialServerIndex = activePlayerServerIdx,
            initialResumeSec = activePlayerResumeSec,
            isEn = isEn,
            onPauseMusicIfPlaying = onPauseMusicIfPlaying,
            onClose = {
                activePlayerData = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
        )
        return
    }

    val rawDisplayedMovies = when {
        activeSection == MoviesHubSection.LIKED -> likedMovies
        activeSection == MoviesHubSection.WATCHLIST -> watchlist
        showSearchBar && hasSearched -> searchResults
        else -> catalogMovies
    }
    val displayedMovies = remember(rawDisplayedMovies, catalogFilter) {
        OmniBeatCatalogFilterEngine.applyFiltersAndSort(rawDisplayedMovies, catalogFilter)
    }
    val heroMovie = remember(displayedMovies, activeSection, hasSearched, catalogFilter) {
        if (activeSection == MoviesHubSection.DISCOVER && !hasSearched && !catalogFilter.hasActiveFilters) {
            displayedMovies.firstOrNull()
        } else null
    }
    val gridMovies = remember(displayedMovies, heroMovie) {
        if (heroMovie != null && displayedMovies.size > 1) displayedMovies.drop(1) else displayedMovies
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
                        if (activeSection != MoviesHubSection.DISCOVER) activeSection = MoviesHubSection.DISCOVER else onBack()
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = SpotifyWhite)
                    }
                    Column {
                        Text(
                            text = when (activeSection) {
                                MoviesHubSection.DISCOVER -> if (isEn) "Movies" else "סרטים"
                                MoviesHubSection.LIKED -> if (isEn) "Liked Movies" else "סרטים אהובים"
                                MoviesHubSection.DOWNLOADS -> if (isEn) "Downloaded Movies" else "סרטים שהורדו"
                                MoviesHubSection.WATCHLIST -> if (isEn) "My Watchlist" else "הרשימה שלי"
                            },
                            color = SpotifyWhite,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                        Text(
                            text = if (activeSource.isBuiltIn) {
                                if (isEn) "Built-in Server (HE)" else "שרת מובנה (עברית)"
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
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = if (isEn) "AI Recommendations" else "הצעות AI",
                            tint = accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "AI",
                            color = SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Black
                        )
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
                        Icon(
                            Icons.Rounded.Link,
                            contentDescription = if (isEn) "Stream Link" else "הזרם קישור ישיר",
                            tint = accent
                        )
                    }
                    IconButton(onClick = { showSourcesDialog = true }) {
                        Icon(Icons.Rounded.Dns, contentDescription = "Sources", tint = SpotifyWhite)
                    }
                    Box {
                        IconButton(onClick = { showMoviesSettingsSheet = true }) {
                            Icon(
                                Icons.Rounded.Tune,
                                contentDescription = if (isEn) "Movies Settings" else "הגדרות סרטים",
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

            // 4-Section Switcher Bar (Discover | Liked | Downloads | Watchlist)
            val sectionTabs = remember { MoviesHubSection.values().toList() }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(sectionTabs, key = { it.name }) { sec ->
                    val sel = activeSection == sec
                    val badgeCount = when (sec) {
                        MoviesHubSection.LIKED -> likedMovies.size
                        MoviesHubSection.DOWNLOADS -> downloadedMovies.size + activeDownloads.size
                        MoviesHubSection.WATCHLIST -> watchlist.size
                        MoviesHubSection.DISCOVER -> 0
                    }
                    val icon = when (sec) {
                        MoviesHubSection.DISCOVER -> Icons.Rounded.Explore
                        MoviesHubSection.LIKED -> Icons.Rounded.Favorite
                        MoviesHubSection.DOWNLOADS -> Icons.Rounded.DownloadDone
                        MoviesHubSection.WATCHLIST -> Icons.Rounded.Bookmark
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
                                if (sec != MoviesHubSection.DISCOVER) {
                                    hasSearched = false
                                }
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
                                sec == MoviesHubSection.LIKED && likedMovies.isNotEmpty() -> Color(0xFFFF4D9E)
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

            // Expandable Movie Search Bar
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
                        onValueChange = { nextQ ->
                            searchQuery = nextQ
                            if (nextQ.isBlank()) {
                                searchRequestSeq++
                                hasSearched = false
                                searchResults = emptyList()
                                isSearching = false
                            }
                        },
                        placeholder = {
                            Text(
                                if (isEn) "Search movies by title..." else "חפש סרט לפי שם...",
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

            // Genre Filter Chips (Discover only)
            if (activeSection == MoviesHubSection.DISCOVER && !hasSearched) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(OmniBeatMovieGenres, key = { it.key }) { g ->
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

            if (activeSection != MoviesHubSection.DOWNLOADS) {
                OmniBeatCatalogFilterBar(
                    filter = catalogFilter,
                    isEn = isEn,
                    onFilterChange = { catalogFilter = it }
                )
            }

            // Main Scrollable Feed
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 115.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (activeDownloads.isNotEmpty()) {
                    items(activeDownloads.values.toList(), key = { "actdl_${it.movieId}" }) { prog ->
                        ActiveMovieDownloadCard(
                            progress = prog,
                            isEn = isEn,
                            onCancel = { OmniBeatMovieDownloadManager.cancelDownload(prog.movieId) }
                        )
                    }
                }

                // DOWNLOADED MOVIES DEDICATED TAB
                if (activeSection == MoviesHubSection.DOWNLOADS) {
                    if (downloadedMovies.isEmpty() && activeDownloads.isEmpty()) {
                        item(key = "dl_empty") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.DownloadForOffline, null, tint = SpotifySubtle, modifier = Modifier.size(46.dp))
                                Text(
                                    if (isEn) "No downloaded movies yet." else "עדיין לא הורדת סרטים למכשיר.",
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    if (isEn) "Open any movie and tap Download to save it with or without subtitles for offline viewing."
                                    else "פתח כל סרט ולחץ על הורדה כדי לשמור אותו למכשיר עם או בלי כתוביות לצפייה ללא אינטרנט.",
                                    color = SpotifySubtle,
                                    fontSize = 12.5.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else if (downloadedMovies.isNotEmpty()) {
                        item(key = "dl_hdr") {
                            val totalMb = downloadedMovies.sumOf { it.sizeBytes } / (1024.0 * 1024.0)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    if (isEn) "Downloaded on Device (${downloadedMovies.size})" else "הורדות במכשיר (${downloadedMovies.size})",
                                    color = SpotifyWhite,
                                    fontSize = 16.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    "%.1f MB".format(totalMb),
                                    color = accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        item(key = "dl_hint") {
                            Text(
                                text = if (isEn) "Tap a movie to watch offline • Tap the download icon to delete" else "לחץ על סרט לצפייה באופליין • לחץ על סמל ההורדה כדי למחוק",
                                color = SpotifySubtle,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        items(downloadedMovies, key = { "dlrec_${it.movie.id}" }) { rec ->
                            DownloadedMovieRowCard(
                                record = rec,
                                referer = activeSource.baseUrl,
                                isLiked = likedMovies.any { it.pageUrl == rec.movie.pageUrl },
                                isEn = isEn,
                                onPlayOffline = { launchOfflinePlayer(rec) },
                                onToggleLike = { OmniBeatMoviesStore.toggleLikedMovie(context, rec.movie) },
                                onDownloadIconDeleteClick = { pendingDeleteDownload = rec }
                            )
                        }
                    }
                } else {
                    if (activeSection == MoviesHubSection.DISCOVER && !hasSearched) {
                        item(key = "ai_mood_entry_banner") {
                            AiMovieMoodEntryCard(
                                isEn = isEn,
                                onOpenAiChat = { showAiRecommender = true },
                                onQuickMoodSelect = { chosenMood ->
                                    aiSelectedMood = chosenMood
                                    showAiRecommender = true
                                    askAiForMovies(chosenMood, "")
                                }
                            )
                        }
                    }

                    if (heroMovie != null && !isLoadingCatalog) {
                        item(key = "hero_${heroMovie.id}") {
                            MovieHeroCard(
                                movie = heroMovie,
                                referer = activeSource.baseUrl,
                                isLiked = likedMovies.any { it.pageUrl == heroMovie.pageUrl },
                                isSaved = watchlist.any { it.pageUrl == heroMovie.pageUrl },
                                isEn = isEn,
                                onWatchClick = { openMovieDetails(heroMovie) },
                                onToggleLike = { OmniBeatMoviesStore.toggleLikedMovie(context, heroMovie) },
                                onToggleSave = { OmniBeatMoviesStore.toggleWatchlist(context, heroMovie) }
                            )
                        }
                    }

                    if (activeSection == MoviesHubSection.DISCOVER && !hasSearched && continueWatching.isNotEmpty()) {
                        item(key = "continue_watching_section") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (isEn) "Continue Watching" else "המשך צפייה",
                                    color = SpotifyWhite,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(continueWatching, key = { "cw_${it.movie.id}" }) { entry ->
                                        ContinueWatchingMovieCard(
                                            entry = entry,
                                            referer = activeSource.baseUrl,
                                            onClick = {
                                                val localRec = OmniBeatMoviesStore.getDownloadedMovie(entry.movie)
                                                if (localRec != null) {
                                                    launchOfflinePlayer(localRec)
                                                } else {
                                                    scope.launch {
                                                        val detail = DooPlayMoviesRepository.fetchMovieDetails(entry.movie, activeSource)
                                                        launchCinemaPlayer(detail, entry.serverIndex, entry.positionSec)
                                                    }
                                                }
                                            },
                                            onRemove = { OmniBeatMoviesStore.removeContinueEntry(context, entry.movie.id) }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if ((isLoadingCatalog && activeSection == MoviesHubSection.DISCOVER) || isSearching) {
                        item(key = "loading_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(color = accent, strokeWidth = 3.dp)
                                Text(
                                    text = if (isSearching) {
                                        if (isEn) "Searching movies..." else "מחפש סרטים במקור..."
                                    } else {
                                        if (isEn) "Loading cinema catalog..." else "טוען הצעות סרטים..."
                                    },
                                    color = SpotifySubtle,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    } else if (loadError != null && displayedMovies.isEmpty() && activeSection == MoviesHubSection.DISCOVER) {
                        item(key = "error_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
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
                                    OutlinedButton(
                                        onClick = { showSourcesDialog = true },
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(if (isEn) "Sources" else "החלף מקור", color = SpotifyWhite)
                                    }
                                }
                            }
                        }
                    } else if (displayedMovies.isEmpty()) {
                        item(key = "empty_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    when (activeSection) {
                                        MoviesHubSection.LIKED -> Icons.Rounded.FavoriteBorder
                                        MoviesHubSection.WATCHLIST -> Icons.Rounded.BookmarkBorder
                                        else -> Icons.Rounded.Movie
                                    },
                                    null,
                                    tint = SpotifySubtle,
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = when (activeSection) {
                                        MoviesHubSection.LIKED -> if (isEn) "No liked movies yet. Tap the heart on any movie!" else "עדיין לא סימנת סרטים אהובים. לחץ על הלב בכל סרט!"
                                        MoviesHubSection.WATCHLIST -> if (isEn) "Your watchlist is empty." else "עדיין לא שמרת סרטים לרשימה."
                                        else -> if (isEn) "No matching movies found." else "לא נמצאו סרטים תואמים."
                                    },
                                    color = SpotifySubtle,
                                    fontSize = 13.5.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    } else {
                        item(key = "grid_title") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        activeSection == MoviesHubSection.LIKED -> if (isEn) "Liked Movies (${gridMovies.size})" else "סרטים אהובים (${gridMovies.size})"
                                        activeSection == MoviesHubSection.WATCHLIST -> if (isEn) "Saved Movies (${gridMovies.size})" else "סרטים שמורים (${gridMovies.size})"
                                        hasSearched -> if (isEn) "Search Results (${gridMovies.size})" else "תוצאות חיפוש (${gridMovies.size})"
                                        selectedGenre.key == "all" -> if (isEn) "Recommended & New" else "הצעות וחדש בקולנוע"
                                        else -> selectedGenre.label(isEn)
                                    },
                                    color = SpotifyWhite,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                if (activeSection == MoviesHubSection.DISCOVER && !hasSearched) {
                                    IconButton(
                                        onClick = { loadInitialCatalog(activeSource, selectedGenre) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, "Refresh", tint = accent, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }

                        val rows = gridMovies.chunked(2)
                        itemsIndexed(rows, key = { idx, pair -> "row_${idx}_${pair.first().id}" }) { _, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                pair.forEach { movie ->
                                    val isLiked = likedMovies.any { it.pageUrl == movie.pageUrl }
                                    val dlRec = downloadedMovies.firstOrNull { it.movie.pageUrl == movie.pageUrl }
                                    MovieGridCard(
                                        movie = movie,
                                        referer = activeSource.baseUrl,
                                        isLiked = isLiked,
                                        isDownloaded = dlRec != null,
                                        onToggleLike = { OmniBeatMoviesStore.toggleLikedMovie(context, movie) },
                                        onDownloadBadgeClick = { if (dlRec != null) pendingDeleteDownload = dlRec },
                                        onClick = { openMovieDetails(movie) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }

                        if (activeSection == MoviesHubSection.DISCOVER && !hasSearched) {
                            item(key = "load_more_btn") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            if (!isLoadingMore) {
                                                scope.launch {
                                                    isLoadingMore = true
                                                    val nextPage = currentPage + 1
                                                    val more = DooPlayMoviesRepository.fetchCatalog(activeSource, selectedGenre, page = nextPage)
                                                    if (more.isNotEmpty()) {
                                                        currentPage = nextPage
                                                        catalogMovies = (catalogMovies + more).distinctBy { it.pageUrl.trimEnd('/').lowercase() }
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
                                                if (isEn) "Loading more..." else "טוען סרטים נוספים..."
                                            } else {
                                                if (isEn) "Load More Movies" else "טען עוד סרטים"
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

    val selectedPreview = previewMovie
    if (selectedPreview != null) {
        val currentMovie = previewDetail?.movie ?: selectedPreview
        val dlRecord = downloadedMovies.firstOrNull { it.movie.pageUrl == selectedPreview.pageUrl }
        val activeDlProg = activeDownloads[selectedPreview.id]
        MovieDetailBottomSheet(
            movie = currentMovie,
            detail = previewDetail,
            isLoading = isLoadingDetail,
            referer = activeSource.baseUrl,
            isBuiltInSource = activeSource.isBuiltIn,
            isLiked = likedMovies.any { it.pageUrl == selectedPreview.pageUrl },
            isSaved = watchlist.any { it.pageUrl == selectedPreview.pageUrl },
            downloadedRecord = dlRecord,
            downloadProgress = activeDlProg,
            isEn = isEn,
            onDismiss = { previewMovie = null },
            onToggleLike = { OmniBeatMoviesStore.toggleLikedMovie(context, currentMovie) },
            onToggleSave = { OmniBeatMoviesStore.toggleWatchlist(context, currentMovie) },
            onSelectRelated = { rel -> openMovieDetails(rel) },
            onPlayOffline = { if (dlRecord != null) launchOfflinePlayer(dlRecord) },
            onDownloadClick = { srvIdx ->
                when {
                    dlRecord != null -> pendingDeleteDownload = dlRecord
                    activeDlProg != null -> OmniBeatMovieDownloadManager.cancelDownload(selectedPreview.id)
                    else -> {
                        val readyDetail = previewDetail ?: MovieDetailData(
                            movie = currentMovie,
                            servers = listOf(MovieServerOption("direct", "נגן המקור", currentMovie.quality, "עברית", embedUrl = currentMovie.pageUrl))
                        )
                        downloadOptionTarget = readyDetail to srvIdx
                    }
                }
            },
            onPlayServer = { serverIdx ->
                // If details are still loading, pass servers = emptyList() so Cinema Player resolves
                // all servers behind its dark Cinema splash screen instead of ever opening the webpage!
                val readyDetail = previewDetail ?: MovieDetailData(
                    movie = selectedPreview,
                    servers = emptyList()
                )
                val savedPos = continueWatching.firstOrNull { it.movie.pageUrl == selectedPreview.pageUrl }?.positionSec ?: 0L
                launchCinemaPlayer(readyDetail, serverIndex = serverIdx, resumeSec = savedPos)
            }
        )
    }

    downloadOptionTarget?.let { (targetDetail, srvIdx) ->
        val cachedScreenSub = OmniBeatDetectedStreamCache.getOnScreenSubtitleTrack(targetDetail.movie.pageUrl)
        MovieDownloadOptionsDialog(
            movieTitle = targetDetail.movie.title,
            isEn = isEn,
            onScreenSubtitleLabel = cachedScreenSub?.label.orEmpty(),
            onDismiss = { downloadOptionTarget = null },
            onDownloadEmbeddedSingleFile = {
                downloadOptionTarget = null
                OmniBeatMovieDownloadManager.startMovieDownload(
                    context = context,
                    detail = targetDetail,
                    source = activeSource,
                    serverIndex = srvIdx,
                    includeSubtitles = true,
                    embedSubtitlesInSingleFile = true,
                    preferredSubtitleTrack = cachedScreenSub,
                    isEn = isEn
                )
            },
            onDownloadWithSubtitles = {
                downloadOptionTarget = null
                OmniBeatMovieDownloadManager.startMovieDownload(
                    context = context,
                    detail = targetDetail,
                    source = activeSource,
                    serverIndex = srvIdx,
                    includeSubtitles = true,
                    embedSubtitlesInSingleFile = false,
                    preferredSubtitleTrack = cachedScreenSub,
                    isEn = isEn
                )
            },
            onDownloadVideoOnly = {
                downloadOptionTarget = null
                OmniBeatMovieDownloadManager.startMovieDownload(
                    context = context,
                    detail = targetDetail,
                    source = activeSource,
                    serverIndex = srvIdx,
                    includeSubtitles = false,
                    isEn = isEn
                )
            }
        )
    }

    pendingDeleteDownload?.let { rec ->
        AlertDialog(
            onDismissRequest = { pendingDeleteDownload = null },
            containerColor = lgSheetBg(),
            title = {
                Text(
                    if (isEn) "Delete Downloaded Movie?" else "מחיקת סרט שהורד",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                val subNote = if (rec.includesSubtitles) {
                    if (isEn) " and its subtitles" else " ואת קובץ הכתוביות שלו"
                } else ""
                Text(
                    if (isEn) "Delete \"${rec.movie.title}\"$subNote (${rec.sizeMbLabel}) from your device?"
                    else "למחוק את \"${rec.movie.title}\"$subNote (${rec.sizeMbLabel}) מהמכשיר?",
                    color = SpotifySubtle,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        OmniBeatMoviesStore.deleteDownloadedMovie(context, rec.movie)
                        pendingDeleteDownload = null
                        transientBanner = if (isEn) "Deleted from device" else "הסרט נמחק מהמכשיר"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(if (isEn) "Delete" else "מחק", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteDownload = null }) {
                    Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
                }
            }
        )
    }

    if (showSourcesDialog) {
        MovieSourcesManagerDialog(
            sources = sources,
            activeSourceId = activeSourceId,
            isEn = isEn,
            onDismiss = { showSourcesDialog = false },
            onSelect = { id ->
                OmniBeatMoviesStore.selectSource(context, id)
                showSourcesDialog = false
            },
            onAdd = { name, url ->
                OmniBeatMoviesStore.addCustomSource(context, name, url) != null
            },
            onRemove = { id ->
                OmniBeatMoviesStore.removeCustomSource(context, id)
            }
        )
    }

    if (showMoviesSettingsSheet) {
        MoviesHubSettingsSheet(
            displayPrefs = displayPrefs,
            isEn = isEn,
            onApplyPreset = { preset -> OmniBeatMoviesStore.applyLightingPreset(context, preset) },
            onUpdateDisplayPrefs = { transform -> OmniBeatMoviesStore.updateDisplayPrefs(context, transform) },
            onDismiss = { showMoviesSettingsSheet = false }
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
                val finalTitle = customTitle.trim().ifBlank {
                    when (detected) {
                        MovieStreamOrigin.GOOGLE_DRIVE -> if (isEn) "Google Drive Movie" else "סרט מ-Google Drive"
                        MovieStreamOrigin.CLOUD_STORAGE -> if (isEn) "Cloud Movie Stream" else "סרט מאחסון ענן"
                        MovieStreamOrigin.VIDEO_PLATFORM -> if (isEn) "Video Platform Stream" else "סרט מפלטפורמת וידאו"
                        MovieStreamOrigin.TELEGRAM -> if (isEn) "Telegram Stream" else "הזרמה מטלגרם"
                        MovieStreamOrigin.HLS_ADAPTIVE -> if (isEn) "HLS Stream" else "הזרמת HLS ישירה"
                        MovieStreamOrigin.DIRECT_VIDEO -> if (isEn) "Direct HD Video" else "וידאו ישיר HD"
                        MovieStreamOrigin.EMBED_PLAYER -> if (isEn) "Direct Embed Stream" else "נגן הזרמה ישיר"
                        else -> if (isEn) "Web Movie Stream" else "הזרמה מאתר"
                    }
                }
                val item = MovieItem(
                    id = "custom_link_${cleanUrl.hashCode()}",
                    title = finalTitle,
                    pageUrl = cleanUrl,
                    quality = "HD",
                    sourceId = "custom_direct_link"
                )
                val srv = MovieServerOption(
                    id = "custom_srv_${cleanUrl.hashCode()}",
                    label = "${detected.label(isEn)} (${OmniBeatAdaptiveStreamRouter.previewStrategyLabel(detected, isEn)})",
                    quality = "HD",
                    langLabel = detected.shortTag,
                    embedUrl = if (detected != MovieStreamOrigin.DIRECT_VIDEO) cleanUrl else "",
                    directStreamUrl = if (detected == MovieStreamOrigin.DIRECT_VIDEO) cleanUrl else "",
                    isHeadlessPageExtractor = false
                )
                launchCinemaPlayer(
                    detail = MovieDetailData(movie = item, servers = listOf(srv)),
                    serverIndex = 0,
                    resumeSec = 0L
                )
            }
        )
    }

    if (showAiRecommender) {
        OmniBeatAiMovieRecommenderOverlay(
            messages = aiMessages,
            selectedMood = aiSelectedMood,
            isThinking = aiIsThinking,
            referer = activeSource.baseUrl,
            isEn = isEn,
            onSelectMood = { m -> aiSelectedMood = if (aiSelectedMood?.key == m.key) null else m },
            onQuickMoodAsk = { m ->
                aiSelectedMood = m
                askAiForMovies(m, "")
            },
            onSendPrompt = { text -> askAiForMovies(aiSelectedMood, text) },
            onResetChat = {
                aiMessages = emptyList()
                aiSelectedMood = null
            },
            onSelectMovie = { pickedMovie ->
                showAiRecommender = false
                openMovieDetails(pickedMovie)
            },
            onSearchTitleInSource = { queryTitle ->
                showAiRecommender = false
                showSearchBar = true
                searchQuery = queryTitle
                runSearch()
            },
            onClose = { showAiRecommender = false }
        )
    }

}

@Composable
internal fun MovieDownloadOptionsDialog(
    movieTitle: String,
    isEn: Boolean,
    onScreenSubtitleLabel: String = "",
    onDismiss: () -> Unit,
    onDownloadEmbeddedSingleFile: (() -> Unit)? = null,
    onDownloadWithSubtitles: () -> Unit,
    onDownloadVideoOnly: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = {
            Text(
                if (isEn) "Download to Device" else "הורדת סרט למכשיר",
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    movieTitle,
                    color = accent,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (isEn) "Saved to Downloads/OmniBeat Movies and available offline inside OmniBeat."
                    else "יישמר בתיקיית ההורדות במכשיר (Downloads/OmniBeat Movies) וגם ברשימת ההורדות לצפייה אופליין.",
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
                if (onDownloadEmbeddedSingleFile != null) {
                    Button(
                        onClick = onDownloadEmbeddedSingleFile,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.ClosedCaption, null, modifier = Modifier.size(18.dp))
                                Text(
                                    if (isEn) "Single File (Burned-in Subtitles)" else "קובץ אחד (כתוביות צרובות בסרט)",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = if (onScreenSubtitleLabel.isNotBlank()) {
                                    if (isEn) "Burns on-screen: $onScreenSubtitleLabel" else "צורב מהמסך: $onScreenSubtitleLabel"
                                } else {
                                    if (isEn) "Burns subtitles onto video — works in any player" else "צורב את הכתוביות כחלק מהווידאו • עובד בכל נגן וגלריה"
                                },
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onDownloadWithSubtitles,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Rounded.Subtitles, null, tint = accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isEn) "Movie + Separate Subtitles (SRT)" else "סרט + קובץ כתוביות נפרד (SRT)",
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                    }
                } else {
                    Button(
                        onClick = onDownloadWithSubtitles,
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Subtitles, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (isEn) "Download Movie + Subtitles" else "הורד סרט כולל כתוביות",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp
                        )
                    }
                }
                OutlinedButton(
                    onClick = onDownloadVideoOnly,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, SpotifyWhite.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Icon(Icons.Rounded.Download, null, tint = SpotifyWhite, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isEn) "Download Movie Only" else "הורד סרט בלבד",
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
            }
        }
    )
}

@Composable
internal fun DirectLinkStreamDialog(
    isEn: Boolean,
    onDismiss: () -> Unit,
    onLaunchLink: (String, String) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    var linkInput by remember { mutableStateOf("") }
    var titleInput by remember { mutableStateOf("") }
    var errMsg by remember { mutableStateOf<String?>(null) }

    val trimmed = linkInput.trim()
    val detectedOrigin = remember(trimmed) {
        if (trimmed.length >= 6) OmniBeatAdaptiveStreamRouter.classifyOrigin(trimmed) else null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Bolt, null, tint = accent, modifier = Modifier.size(22.dp))
                Text(
                    if (isEn) "Smart Stream Any Link" else "הזרמה חכמה מכל קישור",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (isEn) "Paste any video link: Google Drive, Dropbox, OneDrive, Pixeldrain, GoFile, Archive, OK.ru, Vimeo, Telegram, MP4, HLS (.m3u8), or any site."
                    else "הדבק כמעט כל קישור וידאו: Google Drive, Dropbox, OneDrive, Pixeldrain, GoFile, Archive, OK.ru, Vimeo, טלגרם, MP4, HLS או כל אתר.",
                    color = SpotifySubtle,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
                OutlinedTextField(
                    value = linkInput,
                    onValueChange = { linkInput = it; errMsg = null },
                    placeholder = { Text("Drive / Dropbox / Pixeldrain / OK.ru / t.me / .m3u8 / .mp4") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    placeholder = { Text(if (isEn) "Movie title (optional)" else "שם הסרט (אופציונלי)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (detectedOrigin != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(accent.copy(alpha = 0.16f))
                            .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            when (detectedOrigin) {
                                MovieStreamOrigin.GOOGLE_DRIVE, MovieStreamOrigin.CLOUD_STORAGE -> Icons.Rounded.Cloud
                                MovieStreamOrigin.VIDEO_PLATFORM -> Icons.Rounded.SmartDisplay
                                MovieStreamOrigin.TELEGRAM -> Icons.Rounded.Send
                                MovieStreamOrigin.HLS_ADAPTIVE, MovieStreamOrigin.DIRECT_VIDEO -> Icons.Rounded.Bolt
                                MovieStreamOrigin.WEBSITE_PAGE -> Icons.Rounded.Language
                                else -> Icons.Rounded.PlayArrow
                            },
                            null,
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${if (isEn) "Detected" else "מקור שזוהה"}: ${detectedOrigin.label(isEn)}",
                                color = SpotifyWhite,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = OmniBeatAdaptiveStreamRouter.previewStrategyLabel(detectedOrigin, isEn),
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                if (errMsg != null) {
                    Text(errMsg.orEmpty(), color = Color(0xFFFF8A80), fontSize = 11.5.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val raw = linkInput.trim()
                    val normalized = when {
                        raw.startsWith("http://", true) || raw.startsWith("https://", true) || raw.startsWith("tg://", true) -> raw
                        raw.contains(".") && !raw.contains(" ") -> "https://$raw"
                        else -> ""
                    }
                    if (normalized.isNotBlank()) {
                        onLaunchLink(normalized, titleInput)
                    } else {
                        errMsg = if (isEn) "Enter a valid link (Google Drive, Telegram, MP4, HLS...)" else "הזן קישור תקין (Google Drive, טלגרם, MP4, HLS...)"
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (isEn) "Stream Now" else "הפעל הזרמה", fontWeight = FontWeight.ExtraBold)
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
internal fun ActiveMovieDownloadCard(
    progress: MovieDownloadProgress,
    isEn: Boolean,
    onCancel: () -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintColor = accent, tintStrength = 0.24f) else Modifier.background(SpotifyCard))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(progress.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val subTag = if (progress.includesSubtitles) (if (isEn) " • +Subtitles" else " • כולל כתוביות") else ""
                Text("${progress.statusLabel}$subTag", color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, "Cancel Download", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
            }
        }
        if (progress.progressPct >= 0) {
            LinearProgressIndicator(
                progress = { (progress.progressPct / 100f).coerceIn(0f, 1f) },
                color = accent,
                trackColor = Color.White.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
            )
        } else {
            LinearProgressIndicator(
                color = accent,
                trackColor = Color.White.copy(alpha = 0.16f),
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
            )
        }
    }
}

@Composable
internal fun DownloadedMovieRowCard(
    record: DownloadedMovieRecord,
    referer: String,
    isLiked: Boolean,
    isEn: Boolean,
    onPlayOffline: () -> Unit,
    onToggleLike: () -> Unit,
    onDownloadIconDeleteClick: () -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.background(SpotifyCard))
            .clickable(onClick = onPlayOffline)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(modifier = Modifier.width(66.dp).height(94.dp).clip(RoundedCornerShape(10.dp))) {
            MoviePosterImage(
                url = record.movie.posterUrl,
                referer = referer,
                contentDescription = record.movie.title,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                record.movie.title,
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (record.sizeMbLabel.isNotBlank()) {
                    Text(record.sizeMbLabel, color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
                if (record.movie.year.isNotBlank()) {
                    Text("• ${record.movie.year}", color = SpotifySubtle, fontSize = 11.5.sp)
                }
            }
            if (record.includesSubtitles) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.2f))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Subtitles, null, tint = accent, modifier = Modifier.size(12.dp))
                    Text(
                        when {
                            record.hasHardcodedSubtitles -> if (isEn) "Single File • Burned-in Subs" else "קובץ אחד • כתוביות צרובות"
                            record.hasEmbeddedSubtitles -> if (isEn) "Single File • Subtitle Track" else "קובץ אחד • רצועת כתוביות"
                            else -> if (isEn) "Includes Subtitles" else "כולל כתוביות"
                        },
                        color = accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(
                onClick = onDownloadIconDeleteClick,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.18f))
            ) {
                Icon(
                    Icons.Rounded.DownloadDone,
                    contentDescription = if (isEn) "Delete download" else "מחק הורדה",
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onToggleLike, modifier = Modifier.size(34.dp)) {
                Icon(
                    if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) Color(0xFFFF4D9E) else SpotifySubtle,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun MovieHeroCard(
    movie: MovieItem,
    referer: String,
    isLiked: Boolean,
    isSaved: Boolean,
    isEn: Boolean,
    onWatchClick: () -> Unit,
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
            .clickable(onClick = onWatchClick)
    ) {
        MoviePosterImage(
            url = movie.backdropUrl.ifBlank { movie.posterUrl },
            referer = referer,
            contentDescription = movie.title,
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
                    Text(movie.quality.ifBlank { "HD" }, color = onAccent, fontSize = 10.sp, fontWeight = FontWeight.Black)
                }
                if (movie.year.isNotBlank()) {
                    Text(movie.year, color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                if (movie.rating.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(14.dp))
                        Text(movie.rating, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(
                text = movie.title,
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = onWatchClick,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                    modifier = Modifier.height(38.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isEn) "Watch Now" else "צפה עכשיו", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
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
private fun ContinueWatchingMovieCard(
    entry: MovieContinueEntry,
    referer: String,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    val accent = lgAccent()
    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .width(156.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.background(SpotifyCard))
            .clickable(onClick = onClick)
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(92.dp)) {
            MoviePosterImage(
                url = entry.movie.backdropUrl.ifBlank { entry.movie.posterUrl },
                referer = referer,
                contentDescription = entry.movie.title,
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
                progress = { entry.progressFraction.coerceAtLeast(0.05f) },
                color = accent,
                trackColor = Color.White.copy(alpha = 0.25f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
            )
        }
        Column(modifier = Modifier.padding(9.dp)) {
            Text(entry.movie.title, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                formatCinemaTime(entry.positionSec),
                color = SpotifySubtle,
                fontSize = 11.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun MovieGridCard(
    movie: MovieItem,
    referer: String,
    isLiked: Boolean,
    isDownloaded: Boolean,
    onToggleLike: () -> Unit,
    onDownloadBadgeClick: () -> Unit,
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.69f)
        ) {
            MoviePosterImage(
                url = movie.posterUrl,
                referer = referer,
                contentDescription = movie.title,
                modifier = Modifier.fillMaxSize()
            )
            if (movie.rating.isNotBlank()) {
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
                    Text(movie.rating, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (movie.quality.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(7.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.88f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(movie.quality.take(8), color = lgOnAccent(), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                }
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
            if (isDownloaded) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.90f))
                        .clickable(onClick = onDownloadBadgeClick),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = lgOnAccent(), modifier = Modifier.size(15.dp))
                }
            }
        }
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = movie.title,
                color = SpotifyWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 16.5.sp
            )
            if (movie.year.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(movie.year, color = SpotifySubtle, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun MovieDetailBottomSheet(
    movie: MovieItem,
    detail: MovieDetailData?,
    isLoading: Boolean,
    referer: String,
    isBuiltInSource: Boolean = true,
    isLiked: Boolean,
    isSaved: Boolean,
    downloadedRecord: DownloadedMovieRecord?,
    downloadProgress: MovieDownloadProgress?,
    isEn: Boolean,
    onDismiss: () -> Unit,
    onToggleLike: () -> Unit,
    onToggleSave: () -> Unit,
    onSelectRelated: (MovieItem) -> Unit,
    onPlayOffline: () -> Unit,
    onDownloadClick: (Int) -> Unit,
    onPlayServer: (Int) -> Unit
) {
    val context = LocalContext.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    var selectedServerIdx by remember(movie.pageUrl) { mutableIntStateOf(0) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                MoviePosterImage(
                    url = movie.posterUrl,
                    referer = referer,
                    contentDescription = movie.title,
                    modifier = Modifier
                        .width(108.dp)
                        .height(156.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(movie.title, color = SpotifyWhite, fontSize = 18.5.sp, fontWeight = FontWeight.Black, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (movie.year.isNotBlank()) {
                            Text(movie.year, color = SpotifySubtle, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (movie.rating.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(14.dp))
                                Text(movie.rating, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        val dur = detail?.durationLabel?.ifBlank { movie.durationLabel }.orEmpty()
                        if (dur.isNotBlank()) {
                            Text(dur, color = SpotifySubtle, fontSize = 12.sp)
                        }
                    }
                    val genres = detail?.genres?.ifEmpty { movie.genres }.orEmpty()
                    if (genres.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(genres) { g ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(SpotifyCard)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(g, color = SpotifySubtle, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { if (downloadedRecord != null) onPlayOffline() else onPlayServer(selectedServerIdx) },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (downloadedRecord != null) (if (isEn) "Play Offline" else "נגן מאופליין")
                        else (if (isEn) "Stream" else "נגן סרט"),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp
                    )
                }
                IconButton(
                    onClick = onToggleLike,
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyCard)
                ) {
                    Icon(
                        if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        "Like",
                        tint = if (isLiked) Color(0xFFFF4D9E) else SpotifyWhite
                    )
                }
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(if (downloadedRecord != null) accent.copy(alpha = 0.22f) else SpotifyCard)
                        .clickable { onDownloadClick(selectedServerIdx) },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        downloadProgress != null -> {
                            CircularProgressIndicator(
                                color = accent,
                                strokeWidth = 2.2.dp,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        downloadedRecord != null -> {
                            Icon(Icons.Rounded.DownloadDone, "Delete download", tint = accent, modifier = Modifier.size(22.dp))
                        }
                        else -> {
                            Icon(Icons.Rounded.Download, "Download", tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                        }
                    }
                }
                IconButton(
                    onClick = onToggleSave,
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyCard)
                ) {
                    Icon(
                        if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        "Watchlist",
                        tint = if (isSaved) accent else SpotifyWhite
                    )
                }
                IconButton(
                    onClick = {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            val sharePayload = if (isBuiltInSource && DooPlayMoviesRepository.isSourceWebsiteUrl(movie.pageUrl, referer)) {
                                "${movie.title} • OmniBeat"
                            } else {
                                "${movie.title}\n${movie.pageUrl}"
                            }
                            putExtra(Intent.EXTRA_TEXT, sharePayload)
                        }, movie.title))
                    },
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyCard)
                ) {
                    Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite)
                }
            }

            if (downloadedRecord != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val subLabel = if (downloadedRecord.includesSubtitles) (if (isEn) " • Includes Subtitles" else " • כולל כתוביות") else ""
                    Text(
                        if (isEn) "Downloaded (${downloadedRecord.sizeMbLabel})$subLabel"
                        else "הורד למכשיר (${downloadedRecord.sizeMbLabel})$subLabel",
                        color = accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                    TextButton(onClick = { onPlayServer(selectedServerIdx) }) {
                        Text(if (isEn) "Stream Online" else "הזרם אונליין", color = SpotifySubtle, fontSize = 12.sp)
                    }
                }
            }

            if (isLoading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text(
                        if (isEn) "Filtering & verifying best servers..." else "מסנן שרתים לא תקינים ומאתר הזרמה מהירה...",
                        color = SpotifySubtle,
                        fontSize = 12.5.sp
                    )
                }
            } else if (detail != null && detail.servers.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (isEn) "Verified Servers (${detail.servers.size})" else "שרתים מאומתים (${detail.servers.size})",
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp
                    )
                    if (detail.filteredServersCount > 0) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF13241B))
                                .border(1.dp, Color(0xFF2ED573).copy(alpha = 0.45f), RoundedCornerShape(50))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, null, tint = Color(0xFF2ED573), modifier = Modifier.size(12.dp))
                            Text(
                                text = if (isEn) "Filtered ${detail.filteredServersCount} dead" else "סוננו ${detail.filteredServersCount} לא רלוונטיים",
                                color = Color(0xFF8BE9B2),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(detail.servers) { idx, srv ->
                        FilterChip(
                            selected = selectedServerIdx == idx,
                            onClick = { selectedServerIdx = idx },
                            leadingIcon = { Icon(Icons.Rounded.Dns, null, modifier = Modifier.size(15.dp)) },
                            label = { Text(srv.label, fontSize = 12.sp, maxLines = 1) }
                        )
                    }
                }
            }

            val syn = detail?.synopsis?.ifBlank { movie.synopsis }.orEmpty()
            if (syn.isNotBlank()) {
                Text(if (isEn) "Overview" else "תקציר", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(syn, color = SpotifySubtle, fontSize = 13.sp, lineHeight = 19.sp)
            }

            if (detail != null && detail.relatedMovies.isNotEmpty()) {
                Text(if (isEn) "More Like This" else "סרטים דומים", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(detail.relatedMovies, key = { "rel_${it.id}" }) { rel ->
                        Column(
                            modifier = Modifier
                                .width(104.dp)
                                .clickable { onSelectRelated(rel) }
                        ) {
                            MoviePosterImage(
                                url = rel.posterUrl,
                                referer = referer,
                                contentDescription = rel.title,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(148.dp)
                                    .clip(RoundedCornerShape(12.dp))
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

@Composable
private fun MovieSourcesManagerDialog(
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
                if (isEn) "Streaming Sources" else "מקורות הזרמת סרטים",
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
                                    if (isEn) "Built-in Server (HE)" else "שרת מובנה (עברית)"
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
                    if (isEn) "Add Custom Streaming Source:" else "הוסף מקור הזרמה נוסף:",
                    color = SpotifyWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    placeholder = { Text(if (isEn) "Site name (optional)" else "שם המקור (אופציונלי)") },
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
                    if (urlInput.isBlank()) {
                        onDismiss()
                    } else if (onAdd(nameInput, urlInput)) {
                        onDismiss()
                    } else {
                        errMsg = if (isEn) "Invalid URL" else "כתובת אתר לא תקינה"
                    }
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

// =====================================================================
// 2. IRONCLAD ZERO-WEBSITE CINEMA PLAYER (Detached Off-Tree Extractor + Hard Domain Firewall + Native VideoView)
// =====================================================================

// =====================================================================
// 4. SMART CATALOG FILTER & SORT BAR (Shared by Movies & Series Hubs)
// =====================================================================
@Composable
internal fun OmniBeatCatalogFilterBar(
    filter: CatalogFilterState,
    isEn: Boolean,
    onFilterChange: (CatalogFilterState) -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val lg = LocalLiquidGlass.current

    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 1. Sort Mode Cycle Chip
        item(key = "flt_sort") {
            val active = filter.sortMode != CatalogSortMode.DEFAULT
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .then(
                        if (lg.isActive) Modifier.liquidGlassPill(selected = active)
                        else Modifier
                            .background(if (active) accent.copy(alpha = 0.24f) else SpotifyCard)
                            .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                    )
                    .clickable {
                        val modes = CatalogSortMode.values()
                        val next = modes[(filter.sortMode.ordinal + 1) % modes.size]
                        onFilterChange(filter.copy(sortMode = next))
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Rounded.Sort, null, tint = if (active) accent else SpotifySubtle, modifier = Modifier.size(14.dp))
                Text(
                    text = "${if (isEn) "Sort" else "מיון"}: ${filter.sortMode.label(isEn)}",
                    color = SpotifyWhite,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }

        // 2. Min Rating 7+
        item(key = "flt_rating") {
            val active = filter.minRating >= 7.0
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (active) accent else SpotifyCard)
                    .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                    .clickable {
                        onFilterChange(filter.copy(minRating = if (active) 0.0 else 7.0))
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    Icons.Rounded.Star,
                    null,
                    tint = if (active) onAccent else Color(0xFFFFCA28),
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = "7.0+",
                    color = if (active) onAccent else SpotifyWhite,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }

        // 3. Recent Releases (2023+)
        item(key = "flt_year") {
            val active = filter.minYear >= 2023
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (active) accent else SpotifyCard)
                    .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                    .clickable {
                        onFilterChange(filter.copy(minYear = if (active) 0 else 2023))
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "2023+",
                    color = if (active) onAccent else SpotifyWhite,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }

        // 4. HD Only (Filter out CAM / TS)
        item(key = "flt_hd") {
            val active = filter.hdOnly
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (active) accent else SpotifyCard)
                    .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(50))
                    .clickable {
                        onFilterChange(filter.copy(hdOnly = !active))
                    }
                    .padding(horizontal = 11.dp, vertical = 6.dp)
            ) {
                Text(
                    text = if (isEn) "HD Only" else "HD בלבד",
                    color = if (active) onAccent else SpotifyWhite,
                    fontSize = 11.5.sp,
                    fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold
                )
            }
        }

        // 5. Reset Button (visible only when a filter is active)
        if (filter.hasActiveFilters) {
            item(key = "flt_reset") {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x33FF6E6E))
                        .border(1.dp, Color(0x88FF6E6E), RoundedCornerShape(50))
                        .clickable { onFilterChange(CatalogFilterState()) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(Icons.Rounded.Close, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(13.dp))
                    Text(
                        text = if (isEn) "Reset" else "איפוס",
                        color = Color(0xFFFF8A80),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}


// =====================================================================
// 5. AI MOVIE MOOD CONCIERGE (Quick Mood Entry Card + Full Chat Overlay)
// =====================================================================

internal fun iconForMovieMood(key: String): ImageVector = when (key) {
    "adrenaline" -> Icons.Rounded.LocalFireDepartment
    "laugh" -> Icons.Rounded.SentimentVerySatisfied
    "twist" -> Icons.Rounded.Psychology
    "dark_night" -> Icons.Rounded.NightsStay
    "scifi" -> Icons.Rounded.RocketLaunch
    "emotional" -> Icons.Rounded.Favorite
    "friends" -> Icons.Rounded.Groups
    else -> Icons.Rounded.Shuffle
}

@Composable
private fun AiMovieMoodEntryCard(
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
                if (lg.isActive) {
                    Modifier.liquidGlassCard(cornerRadius = 18.dp, tintColor = accent, tintStrength = 0.24f)
                } else {
                    Modifier
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF1A1530), Color(0xFF111B2E), Color(0xFF171326))
                            )
                        )
                        .border(1.dp, accent.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
                }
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(accent, Color(0xFF8B5CF6)))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                Column {
                    Text(
                        text = if (isEn) "AI Movie Picks by Mood" else "הצעות סרטים מה-AI לפי מצב רוח",
                        color = SpotifyWhite,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isEn) "Pick a vibe or chat freely with AI" else "בחר מצב רוח או כתוב ל-AI בדיוק מה בא לך לראות",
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
                Text(
                    text = if (isEn) "Ask AI" else "כתוב ל-AI",
                    color = accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            items(OmniBeatMovieMoods.take(6), key = { "qmood_${it.key}" }) { mood ->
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
                    Icon(
                        iconForMovieMood(mood.key),
                        null,
                        tint = accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = mood.label(isEn),
                        color = SpotifyWhite,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun OmniBeatAiMovieRecommenderOverlay(
    messages: List<AiMovieChatMessage>,
    selectedMood: MovieMoodPreset?,
    isThinking: Boolean,
    referer: String,
    isEn: Boolean,
    onSelectMood: (MovieMoodPreset) -> Unit,
    onQuickMoodAsk: (MovieMoodPreset) -> Unit,
    onSendPrompt: (String) -> Unit,
    onResetChat: () -> Unit,
    onSelectMovie: (MovieItem) -> Unit,
    onSearchTitleInSource: (String) -> Unit,
    onClose: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val lg = LocalLiquidGlass.current
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, isThinking) {
        val total = messages.size + (if (isThinking) 1 else 0)
        if (total > 0) {
            runCatching { listState.animateScrollToItem(total - 1) }
        }
    }

    val examplePrompts = remember(isEn) {
        if (isEn) {
            listOf(
                "Futuristic cyberpunk action like Blade Runner or Matrix",
                "Smart psychological thriller with an insane plot twist",
                "Light, genuinely funny movie to unwind tonight",
                "Fast-paced heist or crime movie with high ratings"
            )
        } else {
            listOf(
                "סרט אקשן עתידני בסגנון סייברפאנק או מטריקס",
                "מותחן פסיכולוגי חכם עם טוויסט מטורף בסוף",
                "קומדיה קלילה ומצחיקה באמת להירגע בערב",
                "סרט פשע או שוד קצבי עם דירוג גבוה"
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
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF171326), SpotifyBlack))
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Rounded.ArrowBack, "Back", tint = SpotifyWhite)
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(accent, Color(0xFF8B5CF6)))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            text = if (isEn) "AI Movie Concierge" else "הצעות סרטים AI",
                            color = SpotifyWhite,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                        Text(
                            text = if (isEn) "Choose a mood or write what you want" else "בחר מצב רוח או כתוב בחופשיות מה בא לך",
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (messages.isNotEmpty()) {
                    IconButton(onClick = onResetChat, enabled = !isThinking) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = if (isEn) "New Chat" else "שיחה חדשה",
                            tint = SpotifySubtle
                        )
                    }
                }
            }

            // Always-accessible Mood Selector Row
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(OmniBeatMovieMoods, key = { "aimood_${it.key}" }) { mood ->
                    val isSel = selectedMood?.key == mood.key
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = isSel)
                                else Modifier
                                    .background(if (isSel) accent else SpotifyCard)
                                    .border(
                                        1.dp,
                                        if (isSel) accent else Color.White.copy(alpha = 0.10f),
                                        RoundedCornerShape(50)
                                    )
                            )
                            .clickable(enabled = !isThinking) {
                                if (inputText.isNotBlank()) {
                                    onSelectMood(mood)
                                } else {
                                    onQuickMoodAsk(mood)
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            iconForMovieMood(mood.key),
                            null,
                            tint = if (isSel && !lg.isActive) onAccent else accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = mood.label(isEn),
                            color = if (isSel && !lg.isActive) onAccent else SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = if (isSel) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Main Chat / Suggestions Area
            if (messages.isEmpty() && !isThinking) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF1A1530), Color(0xFF121A2C))
                                )
                            )
                            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(20.dp))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = accent, modifier = Modifier.size(20.dp))
                            Text(
                                text = if (isEn) "What are you in the mood for?" else "על מה אתה חם היום?",
                                color = SpotifyWhite,
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Text(
                            text = if (isEn) {
                                "Tap any mood above for instant playable picks, or write to the AI in your own words — describe a vibe, genre, era, or a movie you loved."
                            } else {
                                "לחץ על מצב רוח למעלה להצעות מיידיות לצפייה, או כתוב ל-AI במילים שלך — תאר אווירה, סגנון, אורך, או סרט שאהבת ותקבל המלצות מותאמות."
                            },
                            color = SpotifySubtle,
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }

                    Text(
                        text = if (isEn) "Try asking the AI:" else "רעיונות שאפשר לכתוב ל-AI:",
                        color = SpotifyWhite,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )

                    examplePrompts.forEach { sample ->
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
                            Text(
                                text = sample,
                                color = SpotifyWhite,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f).padding(end = 10.dp)
                            )
                            Icon(Icons.Rounded.Send, null, tint = accent, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(messages, key = { it.id }) { msg ->
                        if (msg.isUser) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Column(
                                    modifier = Modifier
                                        .widthIn(max = 290.dp)
                                        .clip(
                                            RoundedCornerShape(
                                                topStart = 18.dp,
                                                topEnd = 18.dp,
                                                bottomStart = 18.dp,
                                                bottomEnd = 6.dp
                                            )
                                        )
                                        .background(
                                            Brush.linearGradient(
                                                listOf(accent.copy(alpha = 0.90f), Color(0xFF7C4DFF).copy(alpha = 0.88f))
                                            )
                                        )
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    val moodObj = OmniBeatMovieMoods.firstOrNull { it.key == msg.moodKey }
                                    if (moodObj != null) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(iconForMovieMood(moodObj.key), null, tint = Color.White.copy(alpha = 0.9f), modifier = Modifier.size(12.dp))
                                            Text(
                                                text = moodObj.label(isEn),
                                                color = Color.White.copy(alpha = 0.9f),
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                    Text(
                                        text = msg.text,
                                        color = Color.White,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = 18.5.sp
                                    )
                                }
                            }
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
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
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(accent.copy(alpha = 0.20f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, null, tint = accent, modifier = Modifier.size(15.dp))
                                    }
                                    Text(
                                        text = msg.text,
                                        color = SpotifyWhite,
                                        fontSize = 13.5.sp,
                                        lineHeight = 19.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }

                                if (msg.picks.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                        msg.picks.forEach { pick ->
                                            AiRecommendedMovieCard(
                                                pick = pick,
                                                referer = referer,
                                                isEn = isEn,
                                                onOpenMovie = { pick.movie?.let(onSelectMovie) },
                                                onSearchTitle = { onSearchTitleInSource(pick.searchQuery.ifBlank { pick.title }) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isThinking) {
                        item(key = "ai_thinking_indicator") {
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
                                Text(
                                    text = if (isEn) "AI is finding movies for your mood..." else "ה-AI בוחר סרטים שמתאימים בדיוק למצב הרוח שלך...",
                                    color = accent,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Quick AI Refinement Chips (shown once conversation starts)
            if (messages.isNotEmpty() && !isThinking) {
                val quickRefinements = remember(isEn) {
                    if (isEn) {
                        listOf(
                            "More like these" to "Give me 5 more different movies like these",
                            "2023+ Only" to "Only recent movies from 2023 or newer",
                            "Top Rated" to "Only top-rated masterpieces (IMDb 7.5+)",
                            "No Horror" to "Something great without horror"
                        )
                    } else {
                        listOf(
                            "עוד הצעות" to "תן לי עוד 5 סרטים אחרים בסגנון הזה",
                            "חדשים (2023+)" to "רק סרטים חדשים מ-2023 ומעלה",
                            "דירוג גבוה" to "רק סרטים עם דירוג גבוה במיוחד",
                            "בלי אימה" to "תמליץ על משהו מעולה בלי אימה"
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

            // Bottom Chat Composer Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF11131B))
                    .border(1.dp, Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                if (selectedMood != null) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(accent.copy(alpha = 0.16f))
                            .border(1.dp, accent.copy(alpha = 0.50f), RoundedCornerShape(50))
                            .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(iconForMovieMood(selectedMood.key), null, tint = accent, modifier = Modifier.size(13.dp))
                        Text(
                            text = "${if (isEn) "Mood" else "מצב רוח"}: ${selectedMood.label(isEn)}",
                            color = SpotifyWhite,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Clear mood",
                            tint = SpotifySubtle,
                            modifier = Modifier
                                .size(15.dp)
                                .clickable { onSelectMood(selectedMood) }
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                text = if (isEn) "Write to AI what you want to watch..." else "כתוב ל-AI מה בא לך לראות...",
                                fontSize = 13.sp
                            )
                        },
                        maxLines = 3,
                        shape = RoundedCornerShape(22.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submitInput() }),
                        modifier = Modifier.weight(1f)
                    )
                    val canSend = !isThinking && (inputText.isNotBlank() || selectedMood != null)
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(if (canSend) accent else SpotifyCard)
                            .clickable(enabled = canSend) { submitInput() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Send,
                            contentDescription = if (isEn) "Send" else "שלח",
                            tint = if (canSend) onAccent else SpotifySubtle,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiRecommendedMovieCard(
    pick: AiMoviePick,
    referer: String,
    isEn: Boolean,
    onOpenMovie: () -> Unit,
    onSearchTitle: () -> Unit
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
    val movie = pick.movie
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(SpotifyCard)
            .border(
                1.dp,
                if (movie != null) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.10f),
                RoundedCornerShape(16.dp)
            )
            .clickable { if (movie != null) onOpenMovie() else onSearchTitle() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (movie != null) {
            Box(modifier = Modifier.width(62.dp).height(88.dp).clip(RoundedCornerShape(10.dp))) {
                MoviePosterImage(
                    url = movie.posterUrl,
                    referer = referer,
                    contentDescription = movie.title,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.65f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .width(62.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF1B1F30)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Movie, null, tint = accent.copy(alpha = 0.7f), modifier = Modifier.size(26.dp))
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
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
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1
                        )
                    }
                }
                if (pick.vibeTag.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(accent.copy(alpha = 0.18f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(pick.vibeTag, color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
                if (movie != null && movie.rating.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFCA28), modifier = Modifier.size(12.dp))
                        Text(movie.rating, color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (movie != null && movie.year.isNotBlank()) {
                    Text(movie.year, color = SpotifySubtle, fontSize = 11.sp)
                }
            }
            Text(
                text = pick.title,
                color = SpotifyWhite,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (pick.reason.isNotBlank()) {
                Text(
                    text = pick.reason,
                    color = SpotifySubtle,
                    fontSize = 11.5.sp,
                    lineHeight = 15.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (movie != null) accent else Color.White.copy(alpha = 0.12f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (movie != null) (if (isEn) "Watch" else "צפה") else (if (isEn) "Search" else "חפש"),
                color = if (movie != null) onAccent else SpotifyWhite,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}
