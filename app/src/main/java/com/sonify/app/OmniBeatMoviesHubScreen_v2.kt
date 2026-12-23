@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun formatCinemaTime(sec: Long): String {
    val s = sec.coerceAtLeast(0L)
    val h = s / 3600L
    val m = (s % 3600L) / 60L
    val rem = s % 60L
    return if (h > 0L) "%d:%02d:%02d".format(h, m, rem) else "%02d:%02d".format(m, rem)
}

@Composable
private fun MoviePosterImage(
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
// 1. OMNIBEAT MOVIES HUB SCREEN (Dedicated "סרטים" Category Experience)
// =====================================================================
@Composable
fun OmniBeatMoviesHubScreen(
    isEn: Boolean = false,
    onBack: () -> Unit,
    onPauseMusicIfPlaying: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val secondary = lgSecondary()
    val onAccent = lgOnAccent()

    LaunchedEffect(Unit) {
        OmniBeatMoviesStore.ensureLoaded(context)
    }

    val sources by OmniBeatMoviesStore.sources.collectAsState()
    val activeSourceId by OmniBeatMoviesStore.activeSourceId.collectAsState()
    val watchlist by OmniBeatMoviesStore.watchlist.collectAsState()
    val continueWatching by OmniBeatMoviesStore.continueWatching.collectAsState()
    val activeSource = remember(sources, activeSourceId) {
        sources.firstOrNull { it.id == activeSourceId } ?: OmniBeatMoviesStore.defaultSources.first()
    }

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

    var showWatchlistOnly by remember { mutableStateOf(false) }
    var showSourcesDialog by remember { mutableStateOf(false) }

    // Selected movie detail sheet & full-screen Cinema Player state
    var previewMovie by remember { mutableStateOf<MovieItem?>(null) }
    var previewDetail by remember { mutableStateOf<MovieDetailData?>(null) }
    var isLoadingDetail by remember { mutableStateOf(false) }

    var activePlayerData by remember { mutableStateOf<MovieDetailData?>(null) }
    var activePlayerServerIdx by remember { mutableIntStateOf(0) }
    var activePlayerResumeSec by remember { mutableLongStateOf(0L) }

    fun loadInitialCatalog(source: MovieSourceSite, genre: MovieGenreOption) {
        scope.launch {
            isLoadingCatalog = true
            loadError = null
            currentPage = 1
            val list = DooPlayMoviesRepository.fetchCatalog(source, genre, page = 1)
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
        if (!showWatchlistOnly) {
            loadInitialCatalog(activeSource, selectedGenre)
        }
    }

    fun openMovieDetails(movie: MovieItem) {
        previewMovie = movie
        previewDetail = null
        isLoadingDetail = true
        scope.launch {
            val detail = DooPlayMoviesRepository.fetchMovieDetails(movie, activeSource)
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

    fun runSearch() {
        val q = searchQuery.trim()
        if (q.isBlank()) return
        scope.launch {
            isSearching = true
            hasSearched = true
            searchResults = DooPlayMoviesRepository.searchMovies(activeSource, q)
            isSearching = false
        }
    }

    BackHandler(enabled = activePlayerData != null || previewMovie != null || showWatchlistOnly) {
        when {
            activePlayerData != null -> activePlayerData = null
            previewMovie != null -> previewMovie = null
            showWatchlistOnly -> showWatchlistOnly = false
        }
    }

    // Full-screen Advanced Cinema Player overlay
    val playingDetail = activePlayerData
    if (playingDetail != null) {
        OmniBeatMovieCinemaPlayer(
            detail = playingDetail,
            source = activeSource,
            initialServerIndex = activePlayerServerIdx,
            initialResumeSec = activePlayerResumeSec,
            isEn = isEn,
            onClose = { activePlayerData = null }
        )
        return
    }

    val displayedMovies = when {
        showWatchlistOnly -> watchlist
        showSearchBar && hasSearched -> searchResults
        else -> catalogMovies
    }
    val heroMovie = remember(catalogMovies, showWatchlistOnly, hasSearched) {
        if (!showWatchlistOnly && !hasSearched) catalogMovies.firstOrNull() else null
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
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = {
                        if (showWatchlistOnly) showWatchlistOnly = false else onBack()
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = SpotifyWhite)
                    }
                    Column {
                        Text(
                            text = if (showWatchlistOnly) {
                                if (isEn) "My Watchlist" else "הרשימה שלי"
                            } else {
                                if (isEn) "Movies" else "סרטים"
                            },
                            color = SpotifyWhite,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                        Text(
                            text = activeSource.name,
                            color = accent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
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
                    IconButton(onClick = { showWatchlistOnly = !showWatchlistOnly }) {
                        Icon(
                            if (showWatchlistOnly) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = "Watchlist",
                            tint = if (showWatchlistOnly || watchlist.isNotEmpty()) accent else SpotifyWhite
                        )
                    }
                    IconButton(onClick = { showSourcesDialog = true }) {
                        Icon(Icons.Rounded.Dns, contentDescription = "Sources", tint = SpotifyWhite)
                    }
                }
            }

            // Expandable Movie Search Bar
            AnimatedVisibility(visible = showSearchBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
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

            // Genre Filter Chips
            if (!showWatchlistOnly && !hasSearched) {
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
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = g.label(isEn),
                                color = if (selected && !lg.isActive) onAccent else SpotifyWhite,
                                fontSize = 12.5.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium
                            )
                        }
                    }
                }
            }

            // Main Scrollable Content
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Hero Featured Spotlight Card
                if (heroMovie != null && !isLoadingCatalog) {
                    item(key = "hero_${heroMovie.id}") {
                        MovieHeroCard(
                            movie = heroMovie,
                            referer = activeSource.baseUrl,
                            isSaved = watchlist.any { it.pageUrl == heroMovie.pageUrl },
                            isEn = isEn,
                            onWatchClick = { openMovieDetails(heroMovie) },
                            onToggleSave = { OmniBeatMoviesStore.toggleWatchlist(context, heroMovie) }
                        )
                    }
                }

                // 2. Continue Watching Rail
                if (!showWatchlistOnly && !hasSearched && continueWatching.isNotEmpty()) {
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
                                            scope.launch {
                                                val detail = DooPlayMoviesRepository.fetchMovieDetails(entry.movie, activeSource)
                                                launchCinemaPlayer(detail, entry.serverIndex, entry.positionSec)
                                            }
                                        },
                                        onRemove = { OmniBeatMoviesStore.removeContinueEntry(context, entry.movie.id) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Loading / Error / Empty States
                if (isLoadingCatalog || isSearching) {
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
                } else if (loadError != null && displayedMovies.isEmpty()) {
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
                            Icon(Icons.Rounded.Movie, null, tint = SpotifySubtle, modifier = Modifier.size(42.dp))
                            Text(
                                text = if (showWatchlistOnly) {
                                    if (isEn) "Your watchlist is empty." else "עדיין לא שמרת סרטים לרשימה."
                                } else {
                                    if (isEn) "No matching movies found." else "לא נמצאו סרטים תואמים."
                                },
                                color = SpotifySubtle,
                                fontSize = 13.5.sp
                            )
                        }
                    }
                } else {
                    // Section Title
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
                                    showWatchlistOnly -> if (isEn) "Saved Movies (${gridMovies.size})" else "סרטים שמורים (${gridMovies.size})"
                                    hasSearched -> if (isEn) "Search Results (${gridMovies.size})" else "תוצאות חיפוש (${gridMovies.size})"
                                    selectedGenre.key == "all" -> if (isEn) "Recommended & New" else "הצעות וחדש בקולנוע"
                                    else -> selectedGenre.label(isEn)
                                },
                                color = SpotifyWhite,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            if (!showWatchlistOnly && !hasSearched) {
                                IconButton(
                                    onClick = { loadInitialCatalog(activeSource, selectedGenre) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Rounded.Refresh, "Refresh", tint = accent, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    // 2-Column Responsive Poster Grid
                    val rows = gridMovies.chunked(2)
                    itemsIndexed(rows, key = { idx, pair -> "row_${idx}_${pair.first().id}" }) { _, pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            pair.forEach { movie ->
                                MovieGridCard(
                                    movie = movie,
                                    referer = activeSource.baseUrl,
                                    onClick = { openMovieDetails(movie) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    // Pagination ("Load More")
                    if (!showWatchlistOnly && !hasSearched) {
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

    // Movie Details Pre-Play Bottom Sheet
    val selectedPreview = previewMovie
    if (selectedPreview != null) {
        MovieDetailBottomSheet(
            movie = previewDetail?.movie ?: selectedPreview,
            detail = previewDetail,
            isLoading = isLoadingDetail,
            referer = activeSource.baseUrl,
            isSaved = watchlist.any { it.pageUrl == selectedPreview.pageUrl },
            isEn = isEn,
            onDismiss = { previewMovie = null },
            onToggleSave = { OmniBeatMoviesStore.toggleWatchlist(context, previewDetail?.movie ?: selectedPreview) },
            onSelectRelated = { rel -> openMovieDetails(rel) },
            onPlayServer = { serverIdx ->
                val readyDetail = previewDetail ?: MovieDetailData(
                    movie = selectedPreview,
                    servers = listOf(
                        MovieServerOption("direct", "נגן המקור", selectedPreview.quality, "עברית", embedUrl = selectedPreview.pageUrl)
                    )
                )
                val savedPos = continueWatching.firstOrNull { it.movie.pageUrl == selectedPreview.pageUrl }?.positionSec ?: 0L
                launchCinemaPlayer(readyDetail, serverIndex = serverIdx, resumeSec = savedPos)
            }
        )
    }

    // Streaming Sources Manager Dialog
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
}

@Composable
private fun MovieHeroCard(
    movie: MovieItem,
    referer: String,
    isSaved: Boolean,
    isEn: Boolean,
    onWatchClick: () -> Unit,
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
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
                OutlinedButton(
                    onClick = onToggleSave,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    modifier = Modifier.height(38.dp)
                ) {
                    Icon(
                        if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        null,
                        tint = if (isSaved) accent else Color.White,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (isSaved) (if (isEn) "Saved" else "שמור") else (if (isEn) "My List" else "לרשימה"),
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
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
    isSaved: Boolean,
    isEn: Boolean,
    onDismiss: () -> Unit,
    onToggleSave: () -> Unit,
    onSelectRelated: (MovieItem) -> Unit,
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

            // Primary Action Row
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = { onPlayServer(selectedServerIdx) },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEn) "Stream Movie" else "נגן סרט", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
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
                            putExtra(Intent.EXTRA_TEXT, "${movie.title}\n${movie.pageUrl}")
                        }, movie.title))
                    },
                    modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyCard)
                ) {
                    Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite)
                }
            }

            // Server Picker
            if (isLoading) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text(if (isEn) "Finding streaming servers & subtitles..." else "מאתר שרתי הזרמה וכתוביות...", color = SpotifySubtle, fontSize = 12.5.sp)
                }
            } else if (detail != null && detail.servers.isNotEmpty()) {
                Text(if (isEn) "Streaming Servers" else "שרתי הזרמה זמינים", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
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

            // Synopsis
            val syn = detail?.synopsis?.ifBlank { movie.synopsis }.orEmpty()
            if (syn.isNotBlank()) {
                Text(if (isEn) "Overview" else "תקציר", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(syn, color = SpotifySubtle, fontSize = 13.sp, lineHeight = 19.sp)
            }

            // Related Movies Rail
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
                            Text(src.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Text(src.baseUrl, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    if (isEn) "Add Custom DooPlay / Streaming Site:" else "הוסף אתר DooPlay / הזרמה נוסף:",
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
// 2. ADVANCED CINEMA STREAMING PLAYER (Ad-Shield + Live Source Subtitles + Gestures + Pro Tools)
// =====================================================================

private enum class CinemaAspectMode(val labelHe: String, val labelEn: String, val cssFit: String, val scale: Float) {
    FIT("התאמה", "Fit", "contain", 1.0f),
    FILL("מילוי מסך", "Fill", "cover", 1.0f),
    STRETCH("מתיחה", "Stretch", "fill", 1.0f),
    ZOOM("זום 115%", "Zoom 115%", "cover", 1.15f);
    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

private val AD_HOST_KEYWORDS = listOf(
    "doubleclick.net", "googlesyndication", "adservice.google", "popads", "popcash",
    "propellerads", "exoclick", "juicyads", "adsterra", "hilltopads", "onclickperformance",
    "trafficjunky", "mgid.com", "taboola.com", "outbrain.com", "revcontent", "adnxs.com",
    "bet365", "1xbet", "criteo.com", "pubmatic.com", "rubiconproject", "histats.com",
    "mc.yandex.ru", "syndication.realsrv", "tsyndicate.com", "a-ads.com", "acscdn.com"
)

private fun isBlockedAdUrl(url: String): Boolean {
    val low = url.lowercase()
    return AD_HOST_KEYWORDS.any { low.contains(it) }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun OmniBeatMovieCinemaPlayer(
    detail: MovieDetailData,
    source: MovieSourceSite,
    initialServerIndex: Int = 0,
    initialResumeSec: Long = 0L,
    isEn: Boolean = false,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val accent = lgAccent()
    val onAccent = lgOnAccent()

    val subStyle by OmniBeatMoviesStore.subtitleStyle.collectAsState()

    var serverIdx by remember { mutableIntStateOf(initialServerIndex.coerceIn(0, (detail.servers.size - 1).coerceAtLeast(0))) }
    var activeEmbedUrl by remember { mutableStateOf("") }
    var isResolvingServer by remember { mutableStateOf(true) }
    var isPageLoading by remember { mutableStateOf(true) }

    // Playback state synced live from HTML5 <video> via JS Cinema Bridge
    var isPlaying by remember { mutableStateOf(true) }
    var currentPosSec by remember { mutableLongStateOf(initialResumeSec) }
    var durationSec by remember { mutableLongStateOf(0L) }
    var hasNativeVideoTag by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var aspectMode by remember { mutableStateOf(CinemaAspectMode.FIT) }
    var isLandscape by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var interactiveSourceMode by remember { mutableStateOf(false) }
    var nightFilterEnabled by remember { mutableStateOf(false) }

    // Sleep timer
    var sleepRemainingMin by remember { mutableIntStateOf(0) }

    // Subtitles state (Source intercepted .vtt/.srt + Live DOM TextTrack cue + Local file)
    var subtitleTracks by remember { mutableStateOf(detail.detectedSubtitles) }
    var activeSubIndex by remember { mutableIntStateOf(if (detail.detectedSubtitles.isNotEmpty()) 0 else -1) }
    var liveDomSubCue by remember { mutableStateOf("") }

    // HUD Overlays & Sheets
    var showSubtitlesSheet by remember { mutableStateOf(false) }
    var showServersSheet by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var gestureHudLabel by remember { mutableStateOf<String?>(null) }
    var gestureHudIcon by remember { mutableStateOf<ImageVector>(Icons.Rounded.VolumeUp) }
    var seekFeedbackText by remember { mutableStateOf<String?>(null) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    // Local subtitle file picker (.srt / .vtt)
    val localSubPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val raw = runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
                val cues = MovieSubtitleParser.parse(raw)
                if (cues.isNotEmpty()) {
                    val track = MovieSubtitleTrack(
                        id = "local_${System.currentTimeMillis()}",
                        label = if (isEn) "Local Subtitles (${cues.size})" else "כתוביות מהמכשיר (${cues.size})",
                        language = "local",
                        cues = cues,
                        isFromSource = false
                    )
                    withContext(Dispatchers.Main) {
                        subtitleTracks = subtitleTracks + track
                        activeSubIndex = subtitleTracks.lastIndex
                        OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(enabled = true) }
                    }
                }
            }
        }
    }

    // Apply orientation, keep-screen-on & immersive fullscreen mode; restore cleanly on exit
    DisposableEffect(activity, isLandscape) {
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activity?.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity?.window?.insetsController?.let { ic ->
                ic.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = prevOrientation
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity?.window?.insetsController?.show(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            }
            if (currentPosSec > 5L) {
                OmniBeatMoviesStore.saveWatchProgress(context, detail.movie, currentPosSec, durationSec, serverIdx)
            }
        }
    }

    // Resolve current server URL whenever serverIdx changes
    LaunchedEffect(serverIdx) {
        isResolvingServer = true
        isPageLoading = true
        val srv = detail.servers.getOrNull(serverIdx)
        activeEmbedUrl = if (srv != null) {
            DooPlayMoviesRepository.resolveServerOptionUrl(source, srv, detail.movie.pageUrl)
        } else {
            detail.movie.pageUrl
        }
        isResolvingServer = false
    }

    // Load cues for any selected URL-based subtitle track automatically
    LaunchedEffect(activeSubIndex, subtitleTracks.size) {
        val trk = subtitleTracks.getOrNull(activeSubIndex) ?: return@LaunchedEffect
        if (trk.cues.isEmpty() && trk.url.isNotBlank()) {
            val loaded = DooPlayMoviesRepository.fetchSubtitleTrack(trk.url, trk.label, referer = activeEmbedUrl.ifBlank { detail.movie.pageUrl })
            if (loaded != null) {
                subtitleTracks = subtitleTracks.toMutableList().also { list ->
                    if (activeSubIndex in list.indices) list[activeSubIndex] = loaded
                }
            }
        }
    }

    // Auto-hide HUD controls after 4.5s while playing
    LaunchedEffect(controlsVisible, isPlaying, isLocked, interactiveSourceMode) {
        if (controlsVisible && isPlaying && !isLocked && !interactiveSourceMode) {
            delay(4_500L)
            controlsVisible = false
        }
    }

    // Sleep timer countdown
    LaunchedEffect(sleepRemainingMin) {
        if (sleepRemainingMin > 0) {
            delay(60_000L)
            val next = sleepRemainingMin - 1
            sleepRemainingMin = next
            if (next == 0) {
                webViewRef?.evaluateJavascript("window.__omniVideoCtrl && window.__omniVideoCtrl.pause();", null)
                isPlaying = false
            }
        }
    }

    // Clear temporary gesture / seek badges
    LaunchedEffect(gestureHudLabel) {
        if (gestureHudLabel != null) {
            delay(1_100L)
            gestureHudLabel = null
        }
    }
    LaunchedEffect(seekFeedbackText) {
        if (seekFeedbackText != null) {
            delay(900L)
            seekFeedbackText = null
        }
    }

    fun execJs(js: String) {
        webViewRef?.post { webViewRef?.evaluateJavascript(js, null) }
    }

    fun togglePlayPause() {
        execJs("window.__omniVideoCtrl && window.__omniVideoCtrl.toggle();")
        isPlaying = !isPlaying
        if (!isPlaying && currentPosSec > 5L) {
            OmniBeatMoviesStore.saveWatchProgress(context, detail.movie, currentPosSec, durationSec, serverIdx)
        }
    }

    fun seekBy(deltaSec: Long) {
        execJs("window.__omniVideoCtrl && window.__omniVideoCtrl.seekBy($deltaSec);")
        currentPosSec = (currentPosSec + deltaSec).coerceAtLeast(0L)
        seekFeedbackText = if (deltaSec > 0) "+${deltaSec}s" else "${deltaSec}s"
    }

    fun seekTo(targetSec: Long) {
        execJs("window.__omniVideoCtrl && window.__omniVideoCtrl.seekTo($targetSec);")
        currentPosSec = targetSec.coerceAtLeast(0L)
    }

    fun applySpeed(speed: Float) {
        playbackSpeed = speed
        execJs("window.__omniVideoCtrl && window.__omniVideoCtrl.setSpeed($speed);")
    }

    fun applyAspect(mode: CinemaAspectMode) {
        aspectMode = mode
        execJs("window.__omniVideoCtrl && window.__omniVideoCtrl.setFit('${mode.cssFit}');")
    }

    fun ingestSniffedSubtitleUrl(url: String) {
        val clean = url.trim()
        if (clean.isBlank()) return
        scope.launch {
            if (subtitleTracks.any { it.url.equals(clean, true) }) return@launch
            val loaded = DooPlayMoviesRepository.fetchSubtitleTrack(
                url = clean,
                label = if (clean.contains("he", true) || clean.contains("heb", true)) "עברית (מהמקור)" else "כתוביות מהמקור #${subtitleTracks.size + 1}",
                referer = activeEmbedUrl.ifBlank { detail.movie.pageUrl }
            )
            if (loaded != null) {
                subtitleTracks = subtitleTracks + loaded
                if (activeSubIndex < 0) activeSubIndex = subtitleTracks.lastIndex
            }
        }
    }

    // Active subtitle text rendered in our native Compose overlay
    val parsedSubText = remember(subtitleTracks, activeSubIndex, currentPosSec, subStyle.syncOffsetMs) {
        val trk = subtitleTracks.getOrNull(activeSubIndex)
        if (trk != null && trk.cues.isNotEmpty()) {
            MovieSubtitleParser.activeCueAt(trk.cues, currentPosSec * 1000L, subStyle.syncOffsetMs)
        } else ""
    }
    val displayedSubtitle = if (subStyle.enabled) {
        parsedSubText.ifBlank { liveDomSubCue }
    } else ""

    val jsCinemaBridgeScript = remember(initialResumeSec) {
        """
        (function() {
            if (window.__omniCinemaInstalled) return;
            window.__omniCinemaInstalled = true;
            var resumed = false;
            function findVideo() {
                var vids = document.querySelectorAll('video');
                var best = null;
                for (var i = 0; i < vids.length; i++) {
                    if (!best || (vids[i].videoWidth || 0) >= (best.videoWidth || 0)) best = vids[i];
                }
                return best;
            }
            window.__omniVideoCtrl = {
                toggle: function() {
                    var v = findVideo();
                    if (!v) return;
                    if (v.paused) { v.play().catch(function(){}); } else { v.pause(); }
                },
                pause: function() { var v = findVideo(); if (v) v.pause(); },
                seekBy: function(d) {
                    var v = findVideo();
                    if (!v) return;
                    v.currentTime = Math.max(0, (v.currentTime || 0) + d);
                },
                seekTo: function(s) {
                    var v = findVideo();
                    if (!v) return;
                    v.currentTime = Math.max(0, s);
                },
                setSpeed: function(sp) {
                    var v = findVideo();
                    if (v) v.playbackRate = sp;
                },
                setFit: function(fit) {
                    var v = findVideo();
                    if (v) { v.style.objectFit = fit; v.style.width = '100%'; v.style.height = '100%'; }
                }
            };
            // Hide intrusive floating ad banners inside embeds
            function cleanOverlays() {
                var tracks = document.querySelectorAll('track[src]');
                for (var t = 0; t < tracks.length; t++) {
                    var src = tracks[t].src || tracks[t].getAttribute('src');
                    if (src && window.OmniCinemaBridge) {
                        window.OmniCinemaBridge.onSubtitleUrl(src);
                    }
                }
            }
            setInterval(function() {
                cleanOverlays();
                var v = findVideo();
                if (!v || !window.OmniCinemaBridge) return;
                if (!resumed && $initialResumeSec > 10 && v.duration > 30 && v.currentTime < 5) {
                    resumed = true;
                    v.currentTime = $initialResumeSec;
                }
                var cueTxt = '';
                try {
                    if (v.textTracks && v.textTracks.length > 0) {
                        for (var i = 0; i < v.textTracks.length; i++) {
                            var tt = v.textTracks[i];
                            if (tt.mode === 'disabled') tt.mode = 'hidden';
                            if (tt.activeCues && tt.activeCues.length > 0) {
                                var parts = [];
                                for (var c = 0; c < tt.activeCues.length; c++) {
                                    if (tt.activeCues[c].text) parts.push(tt.activeCues[c].text);
                                }
                                cueTxt = parts.join('\n');
                                if (cueTxt) break;
                            }
                        }
                    }
                } catch(e) {}
                window.OmniCinemaBridge.onVideoState(
                    !v.paused,
                    Math.floor(v.currentTime || 0),
                    Math.floor(isFinite(v.duration) ? v.duration : 0),
                    cueTxt
                );
            }, 450);
        })();
        """.trimIndent()
    }

    BackHandler {
        if (isLocked) {
            controlsVisible = true
        } else {
            onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Ad-Shielded Cinema WebView Layer
        if (activeEmbedUrl.isNotBlank()) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            mediaPlaybackRequiresUserGesture = false
                            useWideViewPort = true
                            loadWithOverviewMode = true
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            userAgentString = DooPlayMoviesRepository.MOBILE_UA
                            setSupportMultipleWindows(false)
                            javaScriptCanOpenWindowsAutomatically = false
                        }
                        addJavascriptInterface(object {
                            @JavascriptInterface
                            fun onVideoState(playing: Boolean, posSec: Long, durSec: Long, cueText: String) {
                                post {
                                    hasNativeVideoTag = true
                                    isPlaying = playing
                                    currentPosSec = posSec
                                    if (durSec > 0L) durationSec = durSec
                                    liveDomSubCue = cueText.replace(Regex("<[^>]+>"), "").trim()
                                }
                            }

                            @JavascriptInterface
                            fun onSubtitleUrl(url: String) {
                                post { ingestSniffedSubtitleUrl(url) }
                            }
                        }, "OmniCinemaBridge")

                        webChromeClient = object : WebChromeClient() {}
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val u = request?.url?.toString().orEmpty()
                                if (u.isBlank()) return false
                                // Block popups & ad redirects completely!
                                if (isBlockedAdUrl(u)) return true
                                val targetHost = runCatching { Uri.parse(u).host.orEmpty() }.getOrDefault("")
                                val baseHost = runCatching { Uri.parse(activeEmbedUrl).host.orEmpty() }.getOrDefault("")
                                val srcHost = runCatching { Uri.parse(source.baseUrl).host.orEmpty() }.getOrDefault("")
                                // Block unrelated popup navigations unless same host or known embed
                                if (request?.isForMainFrame == true && targetHost.isNotBlank() &&
                                    !targetHost.endsWith(baseHost, true) &&
                                    !targetHost.endsWith(srcHost, true) &&
                                    !u.contains("embed", true) && !u.contains("player", true)
                                ) {
                                    return true
                                }
                                return false
                            }

                            override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                                val u = request?.url?.toString().orEmpty()
                                if (u.isBlank()) return null
                                if (isBlockedAdUrl(u)) {
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                                // Sniff .vtt / .srt subtitle streams live from the source!
                                val low = u.lowercase()
                                if (low.contains(".vtt") || low.contains(".srt")) {
                                    view?.post { ingestSniffedSubtitleUrl(u) }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isPageLoading = false
                                view?.evaluateJavascript(jsCinemaBridgeScript, null)
                            }
                        }
                        loadUrl(activeEmbedUrl, mapOf("Referer" to detail.movie.pageUrl))
                        webViewRef = this
                    }
                },
                update = { wv ->
                    if (wv.tag != activeEmbedUrl) {
                        wv.tag = activeEmbedUrl
                        wv.loadUrl(activeEmbedUrl, mapOf("Referer" to detail.movie.pageUrl))
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = aspectMode.scale
                        scaleY = aspectMode.scale
                    }
            )
        }

        // Clean up WebView on leave
        DisposableEffect(Unit) {
            onDispose {
                webViewRef?.apply {
                    loadUrl("about:blank")
                    stopLoading()
                    destroy()
                }
                webViewRef = null
            }
        }

        // 2. Optional Night Eye-Comfort Warm Filter
        if (nightFilterEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x28FF8A2B))
            )
        }

        // 3. Cinema Touch Gesture Layer (disabled in Interactive Source Mode so taps go directly to the embed!)
        if (!interactiveSourceMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                if (!isLocked) {
                                    if (offset.x < size.width / 2f) seekBy(-10L) else seekBy(10L)
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked) {
                        detectVerticalDragGestures { change, dragAmount ->
                            if (isLocked) return@detectVerticalDragGestures
                            val isLeftHalf = change.position.x < size.width / 2f
                            if (isLeftHalf) {
                                // Brightness gesture
                                activity?.window?.let { win ->
                                    val lp = win.attributes
                                    val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                    val next = (cur - (dragAmount / 650f)).coerceIn(0.05f, 1.0f)
                                    lp.screenBrightness = next
                                    win.attributes = lp
                                    gestureHudIcon = Icons.Rounded.Brightness6
                                    gestureHudLabel = "${(next * 100).toInt()}%"
                                }
                            } else {
                                // Volume gesture
                                val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                if (am != null) {
                                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                    val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val step = if (dragAmount < -18f) 1 else if (dragAmount > 18f) -1 else 0
                                    if (step != 0) {
                                        val nextVol = (curVol + step).coerceIn(0, maxVol)
                                        am.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0)
                                        gestureHudIcon = Icons.Rounded.VolumeUp
                                        gestureHudLabel = "${(nextVol * 100 / maxVol)}%"
                                    }
                                }
                            }
                        }
                    }
            )
        }

        // 4. Native Customizable Subtitle Overlay (Streamed from Source / Local SRT & VTT!)
        if (displayedSubtitle.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp)
                    .padding(bottom = (if (controlsVisible) subStyle.bottomPaddingDp + 64f else subStyle.bottomPaddingDp).dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = subStyle.bgAlpha))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = displayedSubtitle,
                    color = Color(subStyle.textColorArgb),
                    fontSize = subStyle.fontSizeSp.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    lineHeight = (subStyle.fontSizeSp * 1.28f).sp
                )
            }
        }

        // 5. Loading Spinner
        if (isResolvingServer || isPageLoading) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.5.dp, modifier = Modifier.size(20.dp))
                    Text(
                        if (isEn) "Connecting to stream..." else "מתחבר לזרם הסרט...",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // 6. Brightness / Volume / Double-Tap Seek Feedback Pills
        gestureHudLabel?.let { lbl ->
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.74f))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(gestureHudIcon, null, tint = accent, modifier = Modifier.size(22.dp))
                Text(lbl, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        seekFeedbackText?.let { txt ->
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 64.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(txt, color = accent, fontSize = 14.sp, fontWeight = FontWeight.Black)
            }
        }

        // 7. Floating Exit-Interactive-Mode Pill (when user tapped into source iframe)
        if (interactiveSourceMode) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .border(1.dp, accent, RoundedCornerShape(50))
                        .clickable { interactiveSourceMode = false; controlsVisible = true }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        Icon(Icons.Rounded.Tune, null, tint = accent, modifier = Modifier.size(16.dp))
                        Text(if (isEn) "Cinema HUD" else "כלי נגן", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.78f))
                        .clickable(onClick = onClose),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Close, "Close", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }

        // 8. Full Cinema HUD Overlay (Top Bar + Center Transport + Bottom Seek & Advanced Tools Bar)
        AnimatedVisibility(
            visible = controlsVisible && !interactiveSourceMode,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.42f))
            ) {
                if (isLocked) {
                    // Screen Lock Button Only
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 24.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .border(1.dp, accent, RoundedCornerShape(50))
                            .clickable { isLocked = false }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Lock, null, tint = accent, modifier = Modifier.size(20.dp))
                            Text(if (isEn) "Unlock Screen" else "שחרר נעילה", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                } else {
                    // Top HUD Bar
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            IconButton(onClick = onClose) {
                                Icon(Icons.Rounded.ArrowBack, "Back", tint = Color.White)
                            }
                            Column {
                                Text(
                                    detail.movie.title,
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val srvLbl = detail.servers.getOrNull(serverIdx)?.label.orEmpty()
                                Text(
                                    listOf(srvLbl, if (sleepRemainingMin > 0) "⏱ ${sleepRemainingMin}m" else "")
                                        .filter { it.isNotBlank() }
                                        .joinToString(" • "),
                                    color = accent,
                                    fontSize = 11.5.sp,
                                    maxLines = 1
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            // Switch to direct iframe interaction (useful if embed needs a manual tap on source Play)
                            OutlinedButton(
                                onClick = { interactiveSourceMode = true; controlsVisible = false },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(32.dp)
                            ) {
                                Icon(Icons.Rounded.TouchApp, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isEn) "Source Touch" else "מגע במקור", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { showServersSheet = true }) {
                                Icon(Icons.Rounded.Dns, "Servers", tint = Color.White)
                            }
                            IconButton(onClick = { isLandscape = !isLandscape }) {
                                Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White)
                            }
                        }
                    }

                    // Center Transport Controls (-10s | Play/Pause | +10s)
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(34.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { seekBy(-10L) },
                            modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))
                        ) {
                            Icon(Icons.Rounded.Replay10, "-10s", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        IconButton(
                            onClick = { togglePlayPause() },
                            modifier = Modifier.size(66.dp).clip(CircleShape).background(accent)
                        ) {
                            Icon(
                                if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                "Play/Pause",
                                tint = onAccent,
                                modifier = Modifier.size(38.dp)
                            )
                        }
                        IconButton(
                            onClick = { seekBy(10L) },
                            modifier = Modifier.size(52.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))
                        ) {
                            Icon(Icons.Rounded.Forward10, "+10s", tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }

                    // Bottom Seek Bar + Pro Cinema Tools Strip
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hasNativeVideoTag && durationSec > 0L) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(formatCinemaTime(currentPosSec), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                Slider(
                                    value = currentPosSec.coerceIn(0L, durationSec).toFloat(),
                                    onValueChange = { seekTo(it.toLong()) },
                                    valueRange = 0f..durationSec.toFloat(),
                                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                                    modifier = Modifier.weight(1f)
                                )
                                Text(formatCinemaTime(durationSec), color = Color.White.copy(alpha = 0.8f), fontSize = 11.5.sp)
                            }
                        }

                        // Advanced Cinema Tools Bar
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.Subtitles,
                                    label = if (isEn) "Subtitles (${subtitleTracks.size})" else "כתוביות (${subtitleTracks.size})",
                                    active = subStyle.enabled && (subtitleTracks.isNotEmpty() || liveDomSubCue.isNotBlank()),
                                    onClick = { showSubtitlesSheet = true }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.Speed,
                                    label = "${playbackSpeed}x",
                                    active = playbackSpeed != 1.0f,
                                    onClick = {
                                        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                        val next = speeds[(speeds.indexOf(playbackSpeed) + 1) % speeds.size]
                                        applySpeed(next)
                                    }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.AspectRatio,
                                    label = aspectMode.label(isEn),
                                    active = aspectMode != CinemaAspectMode.FIT,
                                    onClick = {
                                        val modes = CinemaAspectMode.values()
                                        applyAspect(modes[(aspectMode.ordinal + 1) % modes.size])
                                    }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.LockOpen,
                                    label = if (isEn) "Lock" else "נעילה",
                                    active = false,
                                    onClick = { isLocked = true }
                                )
                            }
                            item {
                                CinemaToolChip(
                                    icon = Icons.Rounded.Tune,
                                    label = if (isEn) "Pro Tools" else "כלים מתקדמים",
                                    active = nightFilterEnabled || sleepRemainingMin > 0,
                                    onClick = { showToolsSheet = true }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Subtitles Streaming & Customization Sheet
    if (showSubtitlesSheet) {
        var customSubUrl by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showSubtitlesSheet = false },
            containerColor = lgSheetBg(),
            contentColor = SpotifyWhite
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (isEn) "Source Subtitles & Sync" else "הזרמת כתוביות מהמקור וסנכרון", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Switch(
                        checked = subStyle.enabled,
                        onCheckedChange = { en -> OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(enabled = en) } }
                    )
                }

                // Detected source subtitle tracks
                Text(
                    if (subtitleTracks.isEmpty()) {
                        if (isEn) "Listening for .vtt/.srt streams from source (embedded subtitles play automatically)."
                        else "מאזין אוטומטית לזרמי כתוביות (.vtt / .srt) מהמקור (כתוביות מובנות בווידאו מוצגות ישירות)."
                    } else {
                        if (isEn) "Available Subtitle Tracks:" else "רצועות כתוביות זמינות:"
                    },
                    color = SpotifySubtle,
                    fontSize = 12.5.sp
                )

                subtitleTracks.forEachIndexed { idx, trk ->
                    val sel = activeSubIndex == idx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) accent.copy(alpha = 0.2f) else SpotifyCard)
                            .clickable {
                                activeSubIndex = idx
                                OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(enabled = true) }
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "${trk.label} (${trk.cues.size})",
                            color = SpotifyWhite,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 13.sp
                        )
                        if (sel) Icon(Icons.Rounded.Check, null, tint = accent, modifier = Modifier.size(18.dp))
                    }
                }

                // Load local .srt / .vtt or URL
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { localSubPicker.launch(arrayOf("*/*")) },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.UploadFile, null, tint = accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isEn) "Load SRT/VTT" else "טען קובץ SRT/VTT", color = SpotifyWhite, fontSize = 12.sp)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = customSubUrl,
                        onValueChange = { customSubUrl = it },
                        placeholder = { Text(if (isEn) "Paste .vtt / .srt URL..." else "הדבק קישור לכתוביות (.vtt / .srt)...") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (customSubUrl.isNotBlank()) {
                                ingestSniffedSubtitleUrl(customSubUrl)
                                customSubUrl = ""
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text(if (isEn) "Load" else "טען", fontWeight = FontWeight.Bold) }
                }

                HorizontalDivider(color = SpotifyCard)

                // Subtitle Timing Sync Offset
                val offsetSec = subStyle.syncOffsetMs / 1000f
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (isEn) "Timing Sync" else "סנכרון תזמון כתוביות", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                    Text("${if (offsetSec >= 0) "+" else ""}%.2fs".format(offsetSec), color = accent, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(syncOffsetMs = (it.syncOffsetMs - 250L).coerceAtLeast(-15_000L)) } },
                        modifier = Modifier.weight(1f)
                    ) { Text("-0.25s", color = SpotifyWhite) }
                    OutlinedButton(
                        onClick = { OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(syncOffsetMs = 0L) } },
                        modifier = Modifier.weight(0.8f)
                    ) { Text(if (isEn) "Reset" else "איפוס", color = SpotifySubtle) }
                    OutlinedButton(
                        onClick = { OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(syncOffsetMs = (it.syncOffsetMs + 250L).coerceAtMost(15_000L)) } },
                        modifier = Modifier.weight(1f)
                    ) { Text("+0.25s", color = SpotifyWhite) }
                }

                // Font Size & Color
                Text("${if (isEn) "Text Size" else "גודל כתוביות"}: ${subStyle.fontSizeSp.toInt()}sp", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Slider(
                    value = subStyle.fontSizeSp,
                    onValueChange = { sz -> OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(fontSizeSp = sz) } },
                    valueRange = 14f..30f,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                )

                val colorChoices = listOf(0xFFFFFFFFL, 0xFFFFEB3BL, 0xFF56E2FFL, 0xFFFF9ECBL)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Color:" else "צבע:", color = SpotifySubtle, fontSize = 13.sp)
                    colorChoices.forEach { argb ->
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(Color(argb))
                                .border(
                                    if (subStyle.textColorArgb == argb) 2.5.dp else 1.dp,
                                    if (subStyle.textColorArgb == argb) accent else Color.White.copy(alpha = 0.35f),
                                    CircleShape
                                )
                                .clickable { OmniBeatMoviesStore.updateSubtitleStyle(context) { it.copy(textColorArgb = argb) } }
                        )
                    }
                }
            }
        }
    }

    // Server Switcher Sheet
    if (showServersSheet) {
        ModalBottomSheet(
            onDismissRequest = { showServersSheet = false },
            containerColor = lgSheetBg(),
            contentColor = SpotifyWhite
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(if (isEn) "Switch Streaming Server" else "החלפת שרת הזרמה", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                detail.servers.forEachIndexed { idx, srv ->
                    val sel = idx == serverIdx
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (sel) accent.copy(alpha = 0.22f) else SpotifyCard)
                            .clickable {
                                serverIdx = idx
                                showServersSheet = false
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(srv.label, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text("${srv.quality} • ${srv.langLabel}", color = SpotifySubtle, fontSize = 11.5.sp)
                        }
                        if (sel) Icon(Icons.Rounded.Check, null, tint = accent)
                    }
                }
            }
        }
    }

    // Pro Tools Sheet (Sleep Timer, Night Mode, Reload Stream)
    if (showToolsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showToolsSheet = false },
            containerColor = lgSheetBg(),
            contentColor = SpotifyWhite
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 26.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(if (isEn) "Advanced Cinema Tools" else "כלים מתקדמים לנגן", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Bedtime, null, tint = accent)
                        Text(if (isEn) "Night Eye-Comfort Filter" else "מצב צפיית לילה (סינון אור כחול)", color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Switch(checked = nightFilterEnabled, onCheckedChange = { nightFilterEnabled = it })
                }

                Text(if (isEn) "Sleep Timer" else "טיימר כיבוי אוטומטי", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf(0, 15, 30, 45, 60, 90)) { mins ->
                        FilterChip(
                            selected = sleepRemainingMin == mins,
                            onClick = { sleepRemainingMin = mins },
                            label = {
                                Text(
                                    if (mins == 0) (if (isEn) "Off" else "כבוי") else "${mins}m",
                                    fontSize = 12.sp
                                )
                            }
                        )
                    }
                }

                OutlinedButton(
                    onClick = {
                        webViewRef?.reload()
                        showToolsSheet = false
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Refresh, null, tint = accent, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEn) "Reload Stream" else "רענן את השרת הנוכחי", color = SpotifyWhite, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun CinemaToolChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    val accent = lgAccent()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) accent.copy(alpha = 0.28f) else Color.Black.copy(alpha = 0.60f))
            .border(1.dp, if (active) accent else Color.White.copy(alpha = 0.24f), RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(icon, null, tint = if (active) accent else Color.White, modifier = Modifier.size(16.dp))
        Text(label, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
