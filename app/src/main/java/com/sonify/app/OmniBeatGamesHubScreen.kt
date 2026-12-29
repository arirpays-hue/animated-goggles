@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.Message
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream

private enum class GamesHubTab(val labelHe: String, val labelEn: String) {
    ALL("הכל", "All"),
    CLOUD("מהאתר", "Cloud"),
    OFFLINE("אופליין", "Offline"),
    BUILT_IN("3D מובנים", "Built-in"),
    LIKED("אהובים", "Favorites");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

@Composable
private fun GameCoverImage(
    coverUrl: String,
    accentColor: Color,
    title: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var bmp by remember(coverUrl) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(coverUrl) {
        if (coverUrl.isNotBlank()) {
            bmp = OmniBeatGamesRepository.loadCoverBitmap(context, coverUrl)
        }
    }
    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(accentColor.copy(alpha = 0.42f), Color(0xFF141B2E), Color(0xFF0C101C))
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bmp
        if (loaded != null && !loaded.isRecycled) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                Icons.Rounded.SportsEsports,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.34f),
                modifier = Modifier.size(36.dp)
            )
        }
    }
}

// =====================================================================
// 1. OMNIBEAT GAMES HUB SCREEN (Cloud Streaming + Offline Downloads + Built-in 3D)
// =====================================================================
@Composable
fun OmniBeatGamesHubScreen(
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
        OmniBeatGamesStore.ensureLoaded(context)
    }

    val sources by OmniBeatGamesStore.sources.collectAsState()
    val activeSourceId by OmniBeatGamesStore.activeSourceId.collectAsState()
    val cloudGames by OmniBeatGamesStore.cloudGames.collectAsState()
    val offlineGames by OmniBeatGamesStore.offlineGames.collectAsState()
    val likedIds by OmniBeatGamesStore.likedGameIds.collectAsState()
    val bestScores by OmniBeatGamesStore.bestScores.collectAsState()
    val activeDownloads by OmniBeatGameDownloadManager.activeDownloads.collectAsState()
    val downloadNotice by OmniBeatGameDownloadManager.lastNotice.collectAsState()

    val activeSource = remember(sources, activeSourceId) {
        sources.firstOrNull { it.id == activeSourceId } ?: sources.firstOrNull()
    }

    var activeTab by remember { mutableStateOf(GamesHubTab.ALL) }
    var selectedCategory by remember { mutableStateOf("הכל") }
    var showSearchBar by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isLoadingCloud by remember { mutableStateOf(false) }
    var cloudError by remember { mutableStateOf<String?>(null) }
    var showSourcesDialog by remember { mutableStateOf(false) }
    var selectedPreviewGame by remember { mutableStateOf<CloudGameItem?>(null) }
    var pendingDeleteRecord by remember { mutableStateOf<OfflineGameRecord?>(null) }
    var transientBanner by remember { mutableStateOf<String?>(null) }

    // Active Launch States
    var activeWebGame by remember { mutableStateOf<Pair<CloudGameItem, OfflineGameRecord?>?>(null) }
    var activeNativeTarget by remember { mutableStateOf<SearchSecretTarget?>(null) }

    LaunchedEffect(activeWebGame == null) {
        if (activeWebGame == null) {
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
        OmniBeatGameDownloadManager.clearNotice()
    }
    LaunchedEffect(transientBanner) {
        if (transientBanner != null) {
            delay(3_200L)
            transientBanner = null
        }
    }

    fun refreshCloudCatalog(src: GameSourceSite?) {
        if (src == null) return
        scope.launch {
            isLoadingCloud = true
            cloudError = null
            val res = OmniBeatGamesRepository.fetchCatalog(context, src)
            isLoadingCloud = false
            res.onFailure { err ->
                cloudError = if (isEn) {
                    "Could not reach ${src.name} (${err.message}). Showing offline & built-in games."
                } else {
                    "לא הצלחנו להתחבר אל ${src.name}. משחקים שהורדת לאופליין והמשחקים המובנים זמינים כרגיל."
                }
            }
        }
    }

    LaunchedEffect(activeSource?.id, activeSource?.catalogUrl) {
        refreshCloudCatalog(activeSource)
    }

    fun launchGame(game: CloudGameItem, forceOnline: Boolean = false) {
        selectedPreviewGame = null
        if (game.isBuiltInNative && game.nativeTarget != null) {
            activeNativeTarget = game.nativeTarget
            return
        }
        val offlineRec = if (forceOnline) null else OmniBeatGamesStore.getOfflineRecord(game.id)
        if (offlineRec == null && game.playUrl.isBlank()) {
            transientBanner = if (isEn) "No stream URL available for this game" else "אין קישור הזרמה זמין למשחק זה"
            return
        }
        onPauseMusicIfPlaying()
        activeWebGame = game to offlineRec
    }

    BackHandler(enabled = activeWebGame != null || selectedPreviewGame != null || activeTab != GamesHubTab.ALL) {
        when {
            activeWebGame != null -> {
                activeWebGame = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
            selectedPreviewGame != null -> selectedPreviewGame = null
            activeTab != GamesHubTab.ALL -> activeTab = GamesHubTab.ALL
        }
    }

    // 1. Fullscreen Cloud / Offline Web Game Player
    val playingWeb = activeWebGame
    if (playingWeb != null) {
        OmniBeatWebGamePlayer(
            game = playingWeb.first,
            offlineRecord = playingWeb.second,
            isEn = isEn,
            onClose = {
                activeWebGame = null
                OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(hostActivity)
            }
        )
        return
    }

    // Merge all games: Cloud games + any offline games whose source isn't currently loaded + built-in 3D games
    val combinedGames = remember(cloudGames, offlineGames) {
        val cloudIds = cloudGames.map { it.id }.toSet()
        val extraOffline = offlineGames.map { it.game }.filterNot { it.id in cloudIds }
        cloudGames + extraOffline + OmniBeatGamesStore.builtInNativeGames
    }

    val categories = remember(combinedGames) {
        listOf("הכל") + combinedGames.map { it.category }.filter { it.isNotBlank() }.distinct()
    }

    val filteredGames = remember(combinedGames, activeTab, selectedCategory, searchQuery, offlineGames, likedIds) {
        val offlineIds = offlineGames.map { it.game.id }.toSet()
        val q = searchQuery.trim().lowercase()
        combinedGames.filter { g ->
            val tabOk = when (activeTab) {
                GamesHubTab.ALL -> true
                GamesHubTab.CLOUD -> !g.isBuiltInNative
                GamesHubTab.OFFLINE -> g.id in offlineIds
                GamesHubTab.BUILT_IN -> g.isBuiltInNative
                GamesHubTab.LIKED -> g.id in likedIds
            }
            val catOk = selectedCategory == "הכל" || g.category == selectedCategory
            val qOk = q.isBlank() ||
                g.title.lowercase().contains(q) ||
                g.titleEn.lowercase().contains(q) ||
                g.description.lowercase().contains(q) ||
                g.category.lowercase().contains(q)
            tabOk && catOk && qOk
        }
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
                        if (activeTab != GamesHubTab.ALL) activeTab = GamesHubTab.ALL else onBack()
                    }) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "Back", tint = SpotifyWhite)
                    }
                    Column {
                        Text(
                            text = if (isEn) "Games" else "משחקים",
                            color = SpotifyWhite,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                        Text(
                            text = activeSource?.name ?: (if (isEn) "Connect your Games Site" else "חבר את אתר המשחקים שלך"),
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
                        if (!showSearchBar) searchQuery = ""
                    }) {
                        Icon(
                            if (showSearchBar) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = "Search",
                            tint = if (showSearchBar) accent else SpotifyWhite
                        )
                    }
                    if (activeSource != null) {
                        IconButton(onClick = { refreshCloudCatalog(activeSource) }, enabled = !isLoadingCloud) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = SpotifyWhite)
                        }
                    }
                    IconButton(onClick = { showSourcesDialog = true }) {
                        Icon(Icons.Rounded.Dns, contentDescription = "Games Website", tint = accent)
                    }
                }
            }

            // Section Tabs
            val tabs = remember { GamesHubTab.values().toList() }
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(tabs, key = { it.name }) { tab ->
                    val sel = activeTab == tab
                    val count = when (tab) {
                        GamesHubTab.OFFLINE -> offlineGames.size + activeDownloads.size
                        GamesHubTab.CLOUD -> cloudGames.size
                        GamesHubTab.LIKED -> likedIds.size
                        else -> 0
                    }
                    val icon = when (tab) {
                        GamesHubTab.ALL -> Icons.Rounded.SportsEsports
                        GamesHubTab.CLOUD -> Icons.Rounded.Cloud
                        GamesHubTab.OFFLINE -> Icons.Rounded.DownloadDone
                        GamesHubTab.BUILT_IN -> Icons.Rounded.AutoAwesome
                        GamesHubTab.LIKED -> Icons.Rounded.Favorite
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.background(if (sel) accent else SpotifyCard)
                            )
                            .clickable { activeTab = tab }
                            .padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            icon,
                            null,
                            tint = when {
                                sel && !lg.isActive -> onAccent
                                tab == GamesHubTab.LIKED && likedIds.isNotEmpty() -> Color(0xFFFF4D9E)
                                sel -> accent
                                else -> SpotifySubtle
                            },
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (count > 0) "${tab.label(isEn)} ($count)" else tab.label(isEn),
                            color = if (sel && !lg.isActive) onAccent else SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.SemiBold
                        )
                    }
                }
            }

            // Search Bar
            AnimatedVisibility(visible = showSearchBar) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(if (isEn) "Search games..." else "חפש משחק לפי שם או ז'אנר...", fontSize = 13.5.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = accent, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, null, tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            // Category Pills
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(categories, key = { "gcat_$it" }) { cat ->
                    val sel = selectedCategory == cat
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.background(if (sel) accent else SpotifyCard)
                            )
                            .clickable { selectedCategory = cat }
                            .padding(horizontal = 13.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = if (cat == "הכל" && isEn) "All" else cat,
                            color = if (sel && !lg.isActive) onAccent else SpotifyWhite,
                            fontSize = 12.sp,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Medium
                        )
                    }
                }
            }

            // Main Feed
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 115.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Connect Website Banner if no cloud site added yet
                if (activeSource == null) {
                    item(key = "connect_site_banner") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp, tintColor = accent, tintStrength = 0.24f)
                                    else Modifier
                                        .background(Brush.linearGradient(listOf(Color(0xFF171E36), Color(0xFF111829))))
                                        .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                                )
                                .clickable { showSourcesDialog = true }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Cloud, null, tint = accent, modifier = Modifier.size(22.dp))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    text = if (isEn) "Connect Your Games Website" else "חבר את אתר המשחקים שלך",
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.5.sp
                                )
                                Text(
                                    text = if (isEn) "Paste your GitHub Pages URL to stream new games or download them offline"
                                    else "הדבק את כתובת האתר כדי להזרים משחקים חדשים שהעלית או להוריד אותם לאופליין",
                                    color = SpotifySubtle,
                                    fontSize = 11.5.sp,
                                    lineHeight = 15.5.sp
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(accent)
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = if (isEn) "Connect" else "חבר",
                                    color = onAccent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }

                // Active Offline Downloads Progress Cards
                if (activeDownloads.isNotEmpty()) {
                    items(activeDownloads.values.toList(), key = { "gdl_${it.gameId}" }) { prog ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(SpotifyCard)
                                .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(prog.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        if (prog.progressPct >= 0) "${prog.statusLabel} (${prog.progressPct}%)" else prog.statusLabel,
                                        color = accent,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                IconButton(onClick = { OmniBeatGameDownloadManager.cancelDownload(prog.gameId) }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.Close, "Cancel", tint = Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                                }
                            }
                            if (prog.progressPct >= 0) {
                                LinearProgressIndicator(
                                    progress = { (prog.progressPct / 100f).coerceIn(0f, 1f) },
                                    color = accent,
                                    trackColor = Color.White.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
                                )
                            } else {
                                LinearProgressIndicator(
                                    color = accent,
                                    trackColor = Color.White.copy(alpha = 0.14f),
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
                                )
                            }
                        }
                    }
                }

                if (isLoadingCloud) {
                    item(key = "cloud_loading") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Text(
                                if (isEn) "Syncing games from website..." else "מסנכרן משחקים מהאתר...",
                                color = SpotifySubtle,
                                fontSize = 12.sp
                            )
                        }
                    }
                } else if (cloudError != null) {
                    item(key = "cloud_err") {
                        Text(
                            text = cloudError.orEmpty(),
                            color = Color(0xFFFFB74D),
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }

                if (filteredGames.isEmpty()) {
                    item(key = "games_empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(36.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Rounded.SportsEsports, null, tint = SpotifySubtle, modifier = Modifier.size(46.dp))
                            Text(
                                text = when (activeTab) {
                                    GamesHubTab.OFFLINE -> if (isEn) "No downloaded offline games yet." else "עדיין לא הורדת משחקים לאופליין."
                                    GamesHubTab.CLOUD -> if (isEn) "Connect your games website to see uploaded games." else "חבר את אתר המשחקים שלך או העלה משחק חדש בפאנל הניהול."
                                    GamesHubTab.LIKED -> if (isEn) "No favorite games yet." else "עדיין לא סימנת משחקים אהובים."
                                    else -> if (isEn) "No matching games found." else "לא נמצאו משחקים תואמים."
                                },
                                color = SpotifySubtle,
                                fontSize = 13.5.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    val rows = filteredGames.chunked(2)
                    itemsIndexed(rows, key = { idx, pair -> "grow_${idx}_${pair.first().id}" }) { _, pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            pair.forEach { game ->
                                val offRec = offlineGames.firstOrNull { it.game.id == game.id }
                                val isLiked = game.id in likedIds
                                val bestScore = bestScores[game.id] ?: 0
                                val isDownloading = activeDownloads.containsKey(game.id)
                                val hasUpdate = offRec != null && !game.isBuiltInNative && offRec.installedVersion != game.version
                                GameCatalogCard(
                                    game = game,
                                    isLiked = isLiked,
                                    isOfflineInstalled = offRec != null,
                                    hasUpdate = hasUpdate,
                                    isDownloading = isDownloading,
                                    bestScore = bestScore,
                                    isEn = isEn,
                                    onToggleLike = { OmniBeatGamesStore.toggleLike(context, game.id) },
                                    onClick = { selectedPreviewGame = game },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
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

    // Game Detail Bottom Sheet (Play Streaming vs Play Offline vs Download/Update/Delete)
    selectedPreviewGame?.let { game ->
        val offRec = offlineGames.firstOrNull { it.game.id == game.id }
        val dlProg = activeDownloads[game.id]
        val isLiked = game.id in likedIds
        val bestScore = bestScores[game.id] ?: 0
        val hasUpdate = offRec != null && !game.isBuiltInNative && offRec.installedVersion != game.version

        ModalBottomSheet(
            onDismissRequest = { selectedPreviewGame = null },
            containerColor = lgSheetBg(),
            contentColor = SpotifyWhite
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
                    GameCoverImage(
                        coverUrl = game.coverUrl,
                        accentColor = Color(game.accentHex),
                        title = game.displayTitle(isEn),
                        modifier = Modifier
                            .width(126.dp)
                            .height(88.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = game.displayTitle(isEn),
                            color = SpotifyWhite,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(accent.copy(alpha = 0.2f))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(game.category, color = accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                            }
                            Text("v${game.version}", color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            val sz = offRec?.sizeLabel ?: game.sizeLabel
                            if (sz.isNotBlank()) {
                                Text("• $sz", color = SpotifySubtle, fontSize = 11.5.sp)
                            }
                        }
                        if (bestScore > 0) {
                            Text(
                                text = if (isEn) "Best Score: $bestScore" else "שיא אישי: $bestScore",
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                if (game.displayDesc(isEn).isNotBlank()) {
                    Text(
                        text = game.displayDesc(isEn),
                        color = SpotifySubtle,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )
                }

                // Action Buttons Row
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = { launchGame(game, forceOnline = false) },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(21.dp))
                        Spacer(Modifier.width(4.dp))
                        val playLbl = when {
                            game.isBuiltInNative -> if (isEn) "Play 3D" else "שחק עכשיו"
                            offRec != null -> if (isEn) "Play Offline" else "שחק אופליין"
                            else -> if (isEn) "Stream & Play" else "שחק בהזרמה"
                        }
                        Text(playLbl, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }

                    if (!game.isBuiltInNative) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(if (offRec != null) accent.copy(alpha = 0.22f) else SpotifyCard)
                                .clickable {
                                    when {
                                        dlProg != null -> OmniBeatGameDownloadManager.cancelDownload(game.id)
                                        hasUpdate -> OmniBeatGameDownloadManager.startOfflineDownload(context, game, isEn)
                                        offRec != null -> pendingDeleteRecord = offRec
                                        else -> OmniBeatGameDownloadManager.startOfflineDownload(context, game, isEn)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            when {
                                dlProg != null -> CircularProgressIndicator(color = accent, strokeWidth = 2.2.dp, modifier = Modifier.size(22.dp))
                                hasUpdate -> Icon(Icons.Rounded.Refresh, "Update", tint = accent, modifier = Modifier.size(22.dp))
                                offRec != null -> Icon(Icons.Rounded.DownloadDone, "Delete offline", tint = accent, modifier = Modifier.size(22.dp))
                                else -> Icon(Icons.Rounded.Download, "Download offline", tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                            }
                        }
                    }

                    IconButton(
                        onClick = { OmniBeatGamesStore.toggleLike(context, game.id) },
                        modifier = Modifier.size(46.dp).clip(CircleShape).background(SpotifyCard)
                    ) {
                        Icon(
                            if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            "Favorite",
                            tint = if (isLiked) Color(0xFFFF4D9E) else SpotifyWhite
                        )
                    }
                }

                // Secondary controls for cloud games (Offline status / Update / Stream Online)
                if (!game.isBuiltInNative) {
                    if (offRec != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (hasUpdate) {
                                    if (isEn) "Update available (v${offRec.installedVersion} → v${game.version})"
                                    else "זמין עדכון חדש (v${offRec.installedVersion} ← v${game.version})"
                                } else {
                                    if (isEn) "Saved offline (${offRec.sizeLabel})" else "שמור לאופליין במכשיר (${offRec.sizeLabel})"
                                },
                                color = accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (hasUpdate) {
                                    TextButton(onClick = { OmniBeatGameDownloadManager.startOfflineDownload(context, game, isEn) }) {
                                        Text(if (isEn) "Update" else "עדכן", color = accent, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                                if (game.playUrl.isNotBlank()) {
                                    TextButton(onClick = { launchGame(game, forceOnline = true) }) {
                                        Text(if (isEn) "Stream" else "הזרם אונליין", color = SpotifySubtle, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    } else if (dlProg == null) {
                        OutlinedButton(
                            onClick = { OmniBeatGameDownloadManager.startOfflineDownload(context, game, isEn) },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Download, null, tint = accent, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isEn) "Download for Offline Play" else "הורד למכשיר למשחק אופליין",
                                color = SpotifyWhite,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }

    // Delete Offline Game Confirmation
    pendingDeleteRecord?.let { rec ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRecord = null },
            containerColor = lgSheetBg(),
            title = {
                Text(
                    if (isEn) "Delete Offline Game?" else "מחיקת משחק מהמכשיר",
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold
                )
            },
            text = {
                Text(
                    if (isEn) "Remove offline files for \"${rec.game.displayTitle(true)}\" (${rec.sizeLabel})? You can still stream it online anytime."
                    else "למחוק את הקבצים המקומיים של \"${rec.game.title}\" (${rec.sizeLabel})? תמיד תוכל להזרים אותו שוב מהאתר.",
                    color = SpotifySubtle,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        OmniBeatGamesStore.deleteOfflineGame(context, rec.game.id)
                        pendingDeleteRecord = null
                        transientBanner = if (isEn) "Offline game deleted" else "המשחק נמחק מהאחסון המקומי"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935), contentColor = Color.White),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(if (isEn) "Delete" else "מחק", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRecord = null }) {
                    Text(if (isEn) "Cancel" else "ביטול", color = SpotifySubtle)
                }
            }
        )
    }

    // Website Sources Manager Dialog
    if (showSourcesDialog) {
        GamesSourcesManagerDialog(
            sources = sources,
            activeSourceId = activeSourceId,
            isEn = isEn,
            onDismiss = { showSourcesDialog = false },
            onSelect = { id ->
                OmniBeatGamesStore.selectSource(context, id)
                showSourcesDialog = false
            },
            onAdd = { name, url ->
                val added = OmniBeatGamesStore.addOrUpdateSource(context, name, url)
                if (added != null) {
                    transientBanner = if (isEn) "Connected to ${added.name}" else "חובר לאתר ${added.name}"
                    true
                } else false
            },
            onRemove = { id -> OmniBeatGamesStore.removeSource(context, id) }
        )
    }

    // Launch Built-In Native 3D / Arcade Game Dialogs directly from the Games Hub
    when (activeNativeTarget) {
        SearchSecretTarget.CHESS -> Chess3DGameDialog(isEn = isEn, onDismiss = { activeNativeTarget = null })
        SearchSecretTarget.CHECKERS -> Checkers3DGameDialog(isEn = isEn, onDismiss = { activeNativeTarget = null })
        SearchSecretTarget.BACKGAMMON -> Backgammon3DGameDialog(isEn = isEn, onDismiss = { activeNativeTarget = null })
        SearchSecretTarget.CONNECT4 -> Connect43DGameDialog(isEn = isEn, onDismiss = { activeNativeTarget = null })
        SearchSecretTarget.PACMAN -> NeonPacmanGameDialog(isEn = isEn, onDismiss = { activeNativeTarget = null })
        SearchSecretTarget.BATTLESHIP -> NavalBattleshipGameDialog(isEn = isEn, onDismiss = { activeNativeTarget = null })
        SearchSecretTarget.MINESWEEPER -> QuantumMinesweeperGameDialog(isEn = isEn, onDismiss = { activeNativeTarget = null })
        SearchSecretTarget.BRICK_BREAKER -> NeonBrickBreakerGameDialog(isEn = isEn, onDismiss = { activeNativeTarget = null })
        else -> Unit
    }
}

@Composable
private fun GameCatalogCard(
    game: CloudGameItem,
    isLiked: Boolean,
    isOfflineInstalled: Boolean,
    hasUpdate: Boolean,
    isDownloading: Boolean,
    bestScore: Int,
    isEn: Boolean,
    onToggleLike: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = lgAccent()
    val onAccent = lgOnAccent()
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
                .aspectRatio(1.42f)
        ) {
            GameCoverImage(
                coverUrl = game.coverUrl,
                accentColor = Color(game.accentHex),
                title = game.displayTitle(isEn),
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        when {
                            game.isBuiltInNative -> accent.copy(alpha = 0.90f)
                            hasUpdate -> Color(0xFFFFB74D)
                            isOfflineInstalled -> accent.copy(alpha = 0.90f)
                            else -> Color.Black.copy(alpha = 0.70f)
                        }
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = when {
                        game.isBuiltInNative -> "3D"
                        hasUpdate -> if (isEn) "UPDATE" else "עדכון"
                        isOfflineInstalled -> if (isEn) "OFFLINE" else "אופליין"
                        else -> if (isEn) "STREAM" else "הזרמה"
                    },
                    color = if (game.isBuiltInNative || isOfflineInstalled || hasUpdate) onAccent else Color.White,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Black
                )
            }

            if (isDownloading) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(7.dp)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = accent, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable(onClick = onToggleLike),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    "Favorite",
                    tint = if (isLiked) Color(0xFFFF4D9E) else Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = game.displayTitle(isEn),
                color = SpotifyWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sub = buildString {
                append(game.category)
                if (bestScore > 0) append(" • ★ $bestScore")
                else if (game.sizeLabel.isNotBlank()) append(" • ${game.sizeLabel}")
            }
            Text(sub, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun GamesSourcesManagerDialog(
    sources: List<GameSourceSite>,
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
                if (isEn) "Games Cloud Website" else "מקורות אתר המשחקים",
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (sources.isNotEmpty()) {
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
                                Text(src.catalogUrl, color = SpotifySubtle, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                }
                Text(
                    if (isEn) "Paste your GitHub Pages website URL (or catalog.json):"
                    else "הדבק את כתובת האתר שלך ב-GitHub Pages (או catalog.json):",
                    color = SpotifyWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    placeholder = { Text(if (isEn) "Site name (optional)" else "שם השרת (אופציונלי)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it; errMsg = null },
                    placeholder = { Text("https://username.github.io/omnibeat-games") },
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
                        errMsg = if (isEn) "Please enter a valid https:// URL" else "נא להזין כתובת https:// תקינה"
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    if (urlInput.isBlank()) (if (isEn) "Close" else "סגור") else (if (isEn) "Connect" else "חבר והפעל"),
                    fontWeight = FontWeight.Bold
                )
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
// 2. FULLSCREEN HARDWARE-ACCELERATED WEB GAME PLAYER (STREAMING & OFFLINE)
// =====================================================================
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun OmniBeatWebGamePlayer(
    game: CloudGameItem,
    offlineRecord: OfflineGameRecord?,
    isEn: Boolean,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val accent = lgAccent()

    var orientationPref by remember(game.id) { mutableStateOf(game.orientation) }
    var isLoading by remember(game.id) { mutableStateOf(true) }
    var hudExpanded by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val launchUrl = remember(game.id, offlineRecord?.localDirPath) {
        if (offlineRecord != null) OmniBeatGameDownloadManager.buildOfflineLaunchUrl(offlineRecord)
        else game.playUrl
    }

    fun exitCleanly() {
        OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(activity)
        onClose()
    }

    LaunchedEffect(activity, orientationPref) {
        val act = activity ?: return@LaunchedEffect
        act.requestedOrientation = when (orientationPref) {
            GameOrientationPref.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            GameOrientationPref.AUTO -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            GameOrientationPref.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    DisposableEffect(activity) {
        OmniBeatCinemaOrientationGuard.onPlayerEntered()
        val win = activity?.window
        win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            win?.insetsController?.let { ic ->
                ic.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ic.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        onDispose {
            runCatching {
                webViewRef?.apply {
                    loadUrl("about:blank")
                    stopLoading()
                    destroy()
                }
                webViewRef = null
            }
            OmniBeatCinemaOrientationGuard.forceRestoreAppPortrait(activity)
        }
    }

    BackHandler {
        exitCleanly()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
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
                        allowFileAccess = false
                        allowContentAccess = false
                        setSupportMultipleWindows(true)
                        javaScriptCanOpenWindowsAutomatically = false
                        cacheMode = if (offlineRecord != null) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                    }
                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun saveBestScore(score: Int) {
                            OmniBeatGamesStore.recordBestScore(ctx, game.id, score)
                        }

                        @JavascriptInterface
                        fun vibrate(durationMs: Long) {
                            runCatching {
                                val ms = durationMs.coerceIn(5L, 250L)
                                @Suppress("DEPRECATION")
                                val vib = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return@runCatching
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    vib.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
                                } else {
                                    @Suppress("DEPRECATION")
                                    vib.vibrate(ms)
                                }
                            }
                        }

                        @JavascriptInterface
                        fun closeGame() {
                            post { exitCleanly() }
                        }
                    }, "OmniBeatGameBridge")

                    webChromeClient = object : WebChromeClient() {
                        override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean = false
                        override fun onPermissionRequest(request: PermissionRequest?) {
                            runCatching { request?.deny() }
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString().orEmpty()
                            if (u.startsWith("https://${OmniBeatGameDownloadManager.OFFLINE_VIRTUAL_HOST}/", true)) {
                                return false
                            }
                            if (offlineRecord != null) return true
                            return !OmniBeatSecurityGuard.isSafePublicHttpUrl(u)
                        }

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val u = request?.url?.toString().orEmpty()
                            if (offlineRecord != null) {
                                OmniBeatGameDownloadManager.interceptOfflineRequest(offlineRecord, u)?.let { return it }
                                // Keep offline games 100% offline & ad-free
                                if (!u.startsWith("data:", true) && !u.startsWith("blob:", true)) {
                                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                                }
                            }
                            return super.shouldInterceptRequest(view, request)
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            isLoading = true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            isLoading = false
                        }
                    }

                    tag = "$launchUrl#$reloadNonce"
                    loadUrl(launchUrl)
                    webViewRef = this
                }
            },
            update = { wv ->
                val key = "$launchUrl#$reloadNonce"
                if (wv.tag != key) {
                    wv.tag = key
                    isLoading = true
                    wv.loadUrl(launchUrl)
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE6070A12)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = accent, strokeWidth = 3.dp)
                    Text(
                        text = game.displayTitle(isEn),
                        color = Color.White,
                        fontWeight = FontWeight.Black,
                        fontSize = 17.sp
                    )
                    Text(
                        text = if (offlineRecord != null) {
                            if (isEn) "Launching offline..." else "מפעיל באופליין..."
                        } else {
                            if (isEn) "Streaming from website..." else "מזרים משחק מהאתר..."
                        },
                        color = accent,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Minimalist collapsible corner controls pill (never blocks touch gameplay)
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(10.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.56f))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                .padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(onClick = { exitCleanly() }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.ArrowBack, "Exit", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            if (hudExpanded) {
                IconButton(onClick = { reloadNonce++ }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Refresh, "Reload", tint = accent, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = {
                        orientationPref = when (orientationPref) {
                            GameOrientationPref.PORTRAIT -> GameOrientationPref.LANDSCAPE
                            GameOrientationPref.LANDSCAPE -> GameOrientationPref.AUTO
                            GameOrientationPref.AUTO -> GameOrientationPref.PORTRAIT
                        }
                    },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(Icons.Rounded.ScreenRotation, "Rotate", tint = Color.White, modifier = Modifier.size(17.dp))
                }
            }
            IconButton(onClick = { hudExpanded = !hudExpanded }, modifier = Modifier.size(30.dp)) {
                Icon(
                    if (hudExpanded) Icons.Rounded.Close else Icons.Rounded.Tune,
                    "Menu",
                    tint = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

// =====================================================================
// 3. SELF-CONTAINED FULLSCREEN HOST (Opens directly from Search -> Games!)
// =====================================================================
@Composable
fun OmniBeatGamesHubHost(
    vm: AppViewModel,
    state: UiState,
    hostTag: String = "search"
) {
    val showGamesHub by OmniBeatGamesBridge.showGamesHub.collectAsState()
    if (!showGamesHub) return

    Dialog(
        onDismissRequest = { OmniBeatGamesBridge.close() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        OmniBeatGamesHubScreen(
            isEn = state.strings.isEn,
            onBack = { OmniBeatGamesBridge.close() },
            onPauseMusicIfPlaying = {
                if (state.isPlaying) {
                    runCatching { vm.stopAndClearPlayback() }
                }
            }
        )
    }
}
