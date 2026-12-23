@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class PodcastCategoryTile(
    val id: String,
    val titleHe: String,
    val titleEn: String,
    val colorHex: Long,
    val hebrewQuery: String,
    val englishQuery: String
) {
    fun title(isEn: Boolean) = if (isEn) titleEn else titleHe
    fun query(isEn: Boolean) = if (isEn) englishQuery else hebrewQuery
}

object SpotifyPodcastCatalog {

    // Exact 9 primary tiles matching Spotify's Podcasts hub (Hebrew-first Israeli podcasts!)
    val primaryTiles = listOf(
        PodcastCategoryTile("pod_edu", "לימודי", "Educational", 0xFF477D95, "פודקאסט ישראלי עושים היסטוריה מדע", "educational science podcast"),
        PodcastCategoryTile("pod_docu", "דוקומנטרי", "Documentary", 0xFF4E314E, "פודקאסט ישראלי דוקומנטרי פשע אמיתי", "documentary true crime podcast"),
        PodcastCategoryTile("pod_comedy", "קומדיה", "Comedy", 0xFFA6229B, "פודקאסט ישראלי קומדיה סטנדאפ", "comedy podcast"),
        PodcastCategoryTile("pod_pop", "תרבות פופ", "Pop Culture", 0xFFD9178B, "פודקאסט ישראלי תרבות בידור", "pop culture podcast"),
        PodcastCategoryTile("pod_fitness", "כושר ותזונה", "Fitness & Nutrition", 0xFF1F825A, "פודקאסט כושר תזונה אימונים ישראל", "fitness nutrition podcast"),
        PodcastCategoryTile("pod_celebs", "סלבריטאים", "Celebrities", 0xFF6E6E6E, "פודקאסט ישראלי ראיון סלבריטאים", "celebrity interview podcast"),
        PodcastCategoryTile("pod_games", "משחקי וידאו", "Video Games", 0xFF0E74E8, "פודקאסט גיימינג משחקי וידאו עברית", "video games gaming podcast"),
        PodcastCategoryTile("pod_cinema", "קולנוע", "Cinema", 0xFF1C2C5B, "פודקאסט ישראלי קולנוע סרטים", "movies cinema podcast"),
        PodcastCategoryTile("pod_books", "ספרים", "Books", 0xFF4A3548, "פודקאסט ספרים ספרות עברית", "books literature podcast")
    )

}

fun Track.hasHebrewText(): Boolean =
    title.any { it in '\u0590'..'\u05FF' } || artist.any { it in '\u0590'..'\u05FF' }

// =====================================================================
// SPOTIFY-EXACT PODCASTS HUB SCREEN + "ALL CATEGORIES" + HEBREW FILTER
// =====================================================================
@Composable
fun PodcastsHubView(
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val lg = LocalLiquidGlass.current

    var showAllCategories by remember { mutableStateOf(false) }
    var selectedTopic by remember { mutableStateOf<PodcastCategoryTile?>(null) }
    val initEpisodes: List<Track> = emptyList()
    var topicEpisodes by remember { mutableStateOf(initEpisodes) }
    var isLoadingTopic by remember { mutableStateOf(false) }
    val initialTileArtworks: Map<String, String> = emptyMap()
    var tileArtworks by remember { mutableStateOf(initialTileArtworks) }
    var featuredHebrewPodcasts by remember { mutableStateOf(initEpisodes) }

    // Fetch real Israeli/Hebrew podcast thumbnails for ALL 9 primary grid cards (including ספרים, כושר ותזונה, משחקי וידאו!)
    LaunchedEffect(isEn, state.settings.offlineMode) {
        if (state.settings.offlineMode) return@LaunchedEffect
        val results = coroutineScope {
            val tileJobs = SpotifyPodcastCatalog.primaryTiles.map { tile ->
                async {
                    val found = runCatching {
                        vm.repo.searchTracks(tile.query(isEn), state.settings, podcastsOnly = true, maxResults = 8)
                    }.getOrDefault(emptyList())
                    val filtered = if (!isEn) found.filter { it.hasHebrewText() } else found
                    var art = filtered.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
                        ?: found.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
                        ?: ""
                    if (art.isBlank()) {
                        val fallbackQ = if (isEn) "${tile.titleEn} podcast" else "${tile.titleHe} פודקאסט"
                        val backup = runCatching {
                            vm.repo.searchTracks(fallbackQ, state.settings, podcastsOnly = true, maxResults = 5)
                        }.getOrDefault(emptyList())
                        art = backup.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl ?: ""
                    }
                    tile.id to art
                }
            }
            val topJob = async {
                val q = if (isEn) "top trending podcasts" else "פודקאסט ישראלי מומלץ פרק מלא"
                val found = runCatching {
                    vm.repo.searchTracks(q, state.settings, podcastsOnly = true, maxResults = 16)
                }.getOrDefault(emptyList())
                if (!isEn) found.filter { it.hasHebrewText() } else found
            }
            tileJobs.awaitAll().toMap() to topJob.await()
        }
        tileArtworks = results.first
        featuredHebrewPodcasts = results.second
    }

    // Load strictly Hebrew podcasts (when in Hebrew UI) for the chosen topic
    LaunchedEffect(selectedTopic?.id, isEn) {
        val topic = selectedTopic ?: return@LaunchedEffect
        if (state.settings.offlineMode) {
            topicEpisodes = emptyList()
            return@LaunchedEffect
        }
        isLoadingTopic = true
        val raw = runCatching {
            vm.repo.searchTracks(topic.query(isEn), state.settings, podcastsOnly = true, maxResults = 30)
        }.getOrDefault(emptyList())
        topicEpisodes = if (!isEn) {
            val strictHe = raw.filter { it.hasHebrewText() }
            if (strictHe.isNotEmpty()) strictHe else raw
        } else {
            raw
        }
        isLoadingTopic = false
    }

    // 1. Dedicated Selected Podcast Topic Screen (Strictly Hebrew Episodes in Hebrew Mode)
    val activeTopic = selectedTopic
    if (activeTopic != null) {
        val topicColor = Color(0xFF000000L or (activeTopic.colorHex and 0x00FFFFFFL))
        Box(modifier = Modifier.fillMaxSize().background(lgCanvasBg())) {
            LiquidGlassAmbientBackdrop(accentColor = topicColor)
        LazyColumn(
            modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color.Transparent else SpotifyBlack),
            contentPadding = PaddingValues(bottom = 175.dp)
        ) {
            item(key = "pod_topic_hdr") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    topicColor.copy(alpha = if (lg.isActive) 0.78f else 1f),
                                    if (lg.isActive) topicColor.copy(alpha = 0.22f) else Color(0xFF141414),
                                    if (lg.isActive) Color.Transparent else SpotifyBlack
                                )
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (lg.isActive) {
                                LiquidGlassCircleButton(
                                    icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                    contentDescription = str.back,
                                    onClick = { selectedTopic = null }
                                )
                                LiquidGlassCircleButton(
                                    icon = Icons.Rounded.Share,
                                    contentDescription = "Share",
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "OmniBeat Podcasts • ${activeTopic.title(isEn)}")
                                        }
                                        runCatching { context.startActivity(Intent.createChooser(intent, str.t("שתף", "Share"))) }
                                    }
                                )
                            } else {
                                IconButton(onClick = { selectedTopic = null }) {
                                    Icon(
                                        if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                        str.back,
                                        tint = SpotifyWhite
                                    )
                                }
                                IconButton(onClick = {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "OmniBeat Podcasts • ${activeTopic.title(isEn)}")
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(intent, str.t("שתף", "Share"))) }
                                }) {
                                    Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = activeTopic.title(isEn),
                            color = SpotifyWhite,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        Text(
                            text = str.t("פודקאסטים בעברית • ${activeTopic.titleHe}", "Podcasts • ${activeTopic.titleEn}"),
                            color = SpotifyWhite.copy(alpha = 0.78f),
                            fontSize = 12.5.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (isLoadingTopic) {
                item(key = "pod_topic_load") {
                    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 11.dp)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                str.t("טוען פודקאסטים בעברית ב${activeTopic.titleHe}...", "Loading ${activeTopic.titleEn} podcasts..."),
                                color = SpotifySubtle,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }
            } else if (topicEpisodes.isEmpty()) {
                item(key = "pod_topic_empty") {
                    Text(
                        text = str.t("לא נמצאו פרקים בעברית בקטגוריה זו כרגע.", "No episodes found in this category right now."),
                        color = SpotifySubtle,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(32.dp)
                    )
                }
            } else {
                items(topicEpisodes, key = { "ptep_${it.id}" }) { ep ->
                    Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                        TrackRowItem(
                            track = ep,
                            isOffline = ep.id in state.offlineTrackIds,
                            isDownloading = ep.id in state.downloadingIds,
                            downloadPct = state.downloadProgress[ep.id],
                            isPlayingCurrent = state.currentTrack?.id == ep.id,
                            isAudioPlaying = state.isPlaying,
                            onClick = { vm.playTrack(ep, topicEpisodes) },
                            onDownloadClick = { vm.downloadOffline(ep) },
                            onMoreClick = { vm.openTrackOptions(ep) }
                        )
                    }
                }
            }
        }
        }
        return
    }

    // 2. Spotify-Exact "כל הקטגוריות" (Complete 92-Category Podcast Directory with Live Search)
    if (showAllCategories) {
        var catFilterQuery by remember { mutableStateOf("") }
        val filteredGroups = remember(catFilterQuery) {
            val q = catFilterQuery.trim()
            if (q.isBlank()) PodcastAllCategoriesCatalog.groups
            else PodcastAllCategoriesCatalog.groups.mapNotNull { g ->
                val groupHit = g.titleHe.contains(q, true) || g.titleEn.contains(q, true)
                val matched = if (groupHit) g.items else g.items.filter {
                    it.titleHe.contains(q, true) || it.titleEn.contains(q, true) || it.queryHe.contains(q, true)
                }
                if (matched.isEmpty()) null else g.copy(items = matched)
            }
        }

        Box(modifier = Modifier.fillMaxSize().background(lgCanvasBg())) {
            LiquidGlassAmbientBackdrop(accentColor = omniBeatGlassSafeColor(Color(0xFF0D4D33)))
        Column(modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color.Transparent else SpotifyBlack)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (lg.isActive) {
                    LiquidGlassCircleButton(
                        icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                        contentDescription = str.back,
                        onClick = { showAllCategories = false }
                    )
                } else {
                    IconButton(onClick = { showAllCategories = false }) {
                        Icon(
                            if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                            str.back,
                            tint = SpotifyWhite
                        )
                    }
                }
                Text(
                    text = str.t("כל הקטגוריות", "All Categories"),
                    color = SpotifyWhite,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                if (lg.isActive) {
                    LiquidGlassCircleButton(
                        icon = Icons.Rounded.Share,
                        contentDescription = "Share",
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "OmniBeat • ${str.t("כל קטגוריות הפודקאסטים", "All Podcast Categories")} (${PodcastAllCategoriesCatalog.totalCount})")
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, str.t("שתף", "Share"))) }
                        }
                    )
                } else {
                    IconButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "OmniBeat • ${str.t("כל קטגוריות הפודקאסטים", "All Podcast Categories")} (${PodcastAllCategoriesCatalog.totalCount})")
                        }
                        runCatching { context.startActivity(Intent.createChooser(intent, str.t("שתף", "Share"))) }
                    }) {
                        Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp)
            ) {
                item(key = "all_cat_big_title") {
                    Text(
                        text = str.t("כל הקטגוריות", "All Categories"),
                        color = SpotifyWhite,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = str.t(
                            "${PodcastAllCategoriesCatalog.totalCount} קטגוריות פודקאסטים ב-${PodcastAllCategoriesCatalog.groups.size} תחומים",
                            "${PodcastAllCategoriesCatalog.totalCount} podcast categories across ${PodcastAllCategoriesCatalog.groups.size} topics"
                        ),
                        color = SpotifySubtle,
                        fontSize = 12.5.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = catFilterQuery,
                        onValueChange = { catFilterQuery = it },
                        placeholder = {
                            Text(
                                str.t("חפש קטגוריית פודקאסט (פשע, היסטוריה, כושר, AI, קומדיה...)", "Filter podcast category (crime, history, fitness, AI...)"),
                                fontSize = 13.sp
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = SpotifySubtle) },
                        trailingIcon = {
                            if (catFilterQuery.isNotBlank()) {
                                IconButton(onClick = { catFilterQuery = "" }) {
                                    Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                    )
                }

                filteredGroups.forEach { group ->
                    item(key = "grp_${group.id}") {
                        Text(
                            text = group.title(isEn),
                            color = SpotifyWhite,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                        )
                    }
                    items(group.items, key = { it.id }) { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedTopic = PodcastCategoryTile(
                                        id = entry.id,
                                        titleHe = entry.titleHe,
                                        titleEn = entry.titleEn,
                                        colorHex = entry.colorHex,
                                        hebrewQuery = entry.queryHe,
                                        englishQuery = entry.queryEn
                                    )
                                }
                                .padding(vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = entry.title(isEn),
                                color = SpotifyWhite.copy(alpha = 0.90f),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                                contentDescription = null,
                                tint = SpotifyMuted,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                    item(key = "div_${group.id}") {
                        HorizontalDivider(color = SpotifyCard.copy(alpha = 0.65f), modifier = Modifier.padding(vertical = 4.dp))
                    }
                }

                if (filteredGroups.isEmpty()) {
                    item(key = "all_cat_empty") {
                        Text(
                            text = str.t("לא נמצאה קטגוריה תואמת.", "No matching category found."),
                            color = SpotifySubtle,
                            fontSize = 13.5.sp,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }
                }

                item(key = "all_cat_bottom_pad") {
                    Spacer(Modifier.height(170.dp))
                }
            }
        }
        }
        return
    }

    // 3. Main Spotify-Exact Podcasts Hub (Dark Forest Green Gradient + 2-Column Category Grid + "כל הקטגוריות")
    val tileRows = remember { SpotifyPodcastCatalog.primaryTiles.chunked(2) }

    Box(modifier = Modifier.fillMaxSize().background(lgCanvasBg())) {
        LiquidGlassAmbientBackdrop(accentColor = omniBeatGlassSafeColor(Color(0xFF0D4D33)))
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color.Transparent else SpotifyBlack),
        contentPadding = PaddingValues(bottom = 180.dp)
    ) {
        item(key = "pod_main_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                omniBeatGlassSafeColor(Color(0xFF0D4D33)).copy(alpha = if (lg.isActive) 0.72f else 1f),
                                omniBeatGlassSafeColor(Color(0xFF0A241A)).copy(alpha = if (lg.isActive) 0.30f else 1f),
                                if (lg.isActive) Color.Transparent else SpotifyBlack
                            )
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (lg.isActive) {
                            LiquidGlassCircleButton(
                                icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                contentDescription = str.back,
                                onClick = { vm.closeCategoryHub() }
                            )
                            LiquidGlassCircleButton(
                                icon = Icons.Rounded.Share,
                                contentDescription = "Share",
                                onClick = {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "OmniBeat • ${str.t("פודקאסטים בעברית", "Podcasts")}")
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(intent, str.t("שתף", "Share"))) }
                                }
                            )
                        } else {
                            IconButton(onClick = { vm.closeCategoryHub() }) {
                                Icon(
                                    if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                    str.back,
                                    tint = SpotifyWhite
                                )
                            }
                            IconButton(onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "OmniBeat • ${str.t("פודקאסטים בעברית", "Podcasts")}")
                                }
                                runCatching { context.startActivity(Intent.createChooser(intent, str.t("שתף", "Share"))) }
                            }) {
                                Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite)
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = str.t("פודקאסטים", "Podcasts"),
                        color = SpotifyWhite,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = str.t("קטגוריות", "Categories"),
                        color = SpotifyWhite,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }

        // 2-Column Colorful Spotify Podcast Category Grid
        items(tileRows, key = { row -> row.joinToString("_") { it.id } }) { pair ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                pair.forEach { tile ->
                    PodcastCategoryGridTile(
                        tile = tile,
                        artworkUrl = tileArtworks[tile.id].orEmpty(),
                        isEn = isEn,
                        onClick = { selectedTopic = tile },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (pair.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        // Centered "כל הקטגוריות" Outlined Pill Button (Exact Spotify Placement)
        item(key = "pod_all_cats_btn") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp, bottom = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                if (lg.isActive) {
                    Box(
                        modifier = Modifier
                            .liquidGlassPill(selected = false)
                            .lgPress(cornerRadius = 50.dp) { showAllCategories = true }
                            .padding(horizontal = 24.dp, vertical = 11.dp)
                    ) {
                        Text(
                            text = str.t("כל הקטגוריות", "All Categories"),
                            color = SpotifyWhite,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = { showAllCategories = true },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyWhite.copy(alpha = 0.45f)),
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = str.t("כל הקטגוריות", "All Categories"),
                            color = SpotifyWhite,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }

        // Featured Israeli / Hebrew Episodes Shelf right below
        if (featuredHebrewPodcasts.isNotEmpty()) {
            item(key = "pod_hebrew_featured") {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = str.t("פרקים שאולי תאהבו", "Episodes you might like"),
                    color = SpotifyWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(featuredHebrewPodcasts.take(12), key = { "fhpod_${it.id}" }) { ep ->
                        Column(
                            modifier = Modifier
                                .width(152.dp)
                                .spotifyPressClickable { vm.playTrack(ep, featuredHebrewPodcasts) }
                        ) {
                            ArtworkImage(ep.artworkUrl, ep.title, Modifier.size(152.dp).clip(RoundedCornerShape(10.dp)))
                            Spacer(Modifier.height(7.dp))
                            Text(
                                text = ep.title,
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                lineHeight = 16.5.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = ep.artist,
                                color = SpotifySubtle,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun PodcastCategoryGridTile(
    tile: PodcastCategoryTile,
    artworkUrl: String,
    isEn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lg = LocalLiquidGlass.current
    val corner = if (lg.isActive) 14.dp else 8.dp
    Box(
        modifier = modifier
            .height(102.dp)
            .clip(RoundedCornerShape(corner))
            .clipToBounds()
            .background(Color(0xFF000000L or (tile.colorHex and 0x00FFFFFFL)))
            .then(if (lg.isActive) Modifier.liquidGlassTopBevel(corner) else Modifier)
            .lgPress(cornerRadius = corner, onClick = onClick)
            .padding(12.dp)
    ) {
        Text(
            text = tile.title(isEn),
            color = SpotifyWhite,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 2,
            lineHeight = 18.sp,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth(0.70f)
        )

        // Tilted Spotify-style square podcast artwork peeking from bottom-end corner
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 14.dp, y = 14.dp)
                .size(66.dp)
                .graphicsLayer { rotationZ = if (isEn) 22f else -22f }
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center
        ) {
            if (artworkUrl.isNotBlank()) {
                ArtworkImage(artworkUrl, tile.title(isEn), Modifier.fillMaxSize())
            } else {
                Icon(
                    Icons.Rounded.Podcasts,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.45f),
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}
