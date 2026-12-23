@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as ComposeRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicInteger

// =========================================================================
// 1. MEMES HUB CONTROLLER & GLOBAL HOSTS
// =========================================================================
object MemesHubController {
    private val _isHubOpen = MutableStateFlow(false)
    val isHubOpen: StateFlow<Boolean> = _isHubOpen.asStateFlow()

    private val _activeHostTag = MutableStateFlow<String?>(null)
    @Volatile private var vmRef: WeakReference<AppViewModel>? = null
    private val autoHostSeq = AtomicInteger(0)

    fun nextAutoHostTag(): String = "memes_auto_${autoHostSeq.incrementAndGet()}"

    fun attachViewModel(vm: AppViewModel) {
        vmRef = WeakReference(vm)
    }

    fun getAttachedViewModel(): AppViewModel? = vmRef?.get()

    fun openHub() {
        _isHubOpen.value = true
    }

    fun closeHub() {
        MemesAudioAndDownloadManager.stopPlayback()
        _isHubOpen.value = false
    }

    internal fun claimHost(tag: String): Boolean {
        val cur = _activeHostTag.value
        if (cur == null || cur == tag) {
            _activeHostTag.value = tag
            return true
        }
        return false
    }

    internal fun releaseHost(tag: String) {
        if (_activeHostTag.value == tag) _activeHostTag.value = null
    }
}

@Composable
fun MemesHubHost(
    vm: AppViewModel,
    state: UiState,
    hostTag: String
) {
    val isOpen by MemesHubController.isHubOpen.collectAsState()

    DisposableEffect(hostTag, isOpen) {
        if (isOpen) MemesHubController.claimHost(hostTag)
        onDispose { MemesHubController.releaseHost(hostTag) }
    }

    if (isOpen && MemesHubController.claimHost(hostTag)) {
        Dialog(
            onDismissRequest = { MemesHubController.closeHub() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            MemesSoundboardScreen(
                vm = vm,
                state = state,
                onDismiss = { MemesHubController.closeHub() }
            )
        }
    }
}

@Composable
fun MemesHubGlobalAutoHost() {
    val isOpen by MemesHubController.isHubOpen.collectAsState()
    if (!isOpen) return
    val vm = remember { MemesHubController.getAttachedViewModel() } ?: return
    val tag = remember { MemesHubController.nextAutoHostTag() }
    val state by vm.uiState.collectAsState()

    DisposableEffect(tag, isOpen) {
        MemesHubController.claimHost(tag)
        onDispose { MemesHubController.releaseHost(tag) }
    }

    if (MemesHubController.claimHost(tag)) {
        Dialog(
            onDismissRequest = { MemesHubController.closeHub() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            MemesSoundboardScreen(
                vm = vm,
                state = state,
                onDismiss = { MemesHubController.closeHub() }
            )
        }
    }
}

// =========================================================================
// 2. DEDICATED MEMES SOUNDBOARD SCREEN (NEON ARCADE DESIGN)
// Tapping any meme plays/stops INLINE — NEVER opens the music player!
// =========================================================================
@Composable
fun MemesSoundboardScreen(
    vm: AppViewModel,
    state: UiState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val isEn = state.strings.isEn

    val favorites by MemesFavoritesStore.favorites.collectAsState()
    val playingMemeId by MemesAudioAndDownloadManager.playingMemeId.collectAsState()
    val loadingMemeId by MemesAudioAndDownloadManager.loadingMemeId.collectAsState()
    val downloadingIds by MemesAudioAndDownloadManager.downloadingIds.collectAsState()
    val downloadedIds by MemesAudioAndDownloadManager.downloadedIds.collectAsState()

    var selectedFilter by remember { mutableStateOf(MemeFilterTab.TOP_MEMES) }
    var showFavoritesOnly by remember { mutableStateOf(false) }
    var isGridView by remember { mutableStateOf(true) }

    var feedItems by remember { mutableStateOf<List<MemeSoundItem>>(emptyList()) }
    var feedPage by remember { mutableIntStateOf(1) }
    var isLoadingFeed by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }

    var searchQuery by remember { mutableStateOf("") }
    var activeSearchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<MemeSoundItem>>(emptyList()) }
    var searchPage by remember { mutableIntStateOf(1) }
    var isSearching by remember { mutableStateOf(false) }
    var isLoadingMoreSearch by remember { mutableStateOf(false) }

    var inScreenToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        MemesFavoritesStore.ensureLoaded(context)
        MemesAudioAndDownloadManager.ensureDownloadsLoaded(context)
    }

    DisposableEffect(Unit) {
        onDispose {
            MemesAudioAndDownloadManager.stopPlayback()
        }
    }

    LaunchedEffect(inScreenToast) {
        if (inScreenToast != null) {
            delay(2_600L)
            inScreenToast = null
        }
    }

    fun showToast(msg: String) {
        inScreenToast = msg
    }

    fun loadFeedPage(filter: MemeFilterTab, page: Int, forceRefresh: Boolean = false) {
        scope.launch {
            if (page == 1) isLoadingFeed = true else isLoadingMore = true
            val fetched = SonifyMemesHub.fetchMemesFeed(
                filter = filter,
                page = page,
                offlineMode = state.settings.offlineMode,
                forceRefresh = forceRefresh
            )
            if (selectedFilter == filter) {
                feedItems = if (page == 1) fetched else (feedItems + fetched).distinctBy { it.audioUrl }
                feedPage = page
            }
            if (page == 1) isLoadingFeed = false else isLoadingMore = false
        }
    }

    LaunchedEffect(selectedFilter, state.settings.offlineMode) {
        loadFeedPage(selectedFilter, page = 1, forceRefresh = false)
    }

    fun executeMemeSearch(rawQ: String, page: Int = 1) {
        val clean = rawQ.trim()
        searchQuery = clean
        if (clean.isBlank()) {
            activeSearchQuery = ""
            searchResults = emptyList()
            searchPage = 1
            isSearching = false
            return
        }
        focusManager.clearFocus()
        showFavoritesOnly = false
        activeSearchQuery = clean
        scope.launch {
            if (page == 1) isSearching = true else isLoadingMoreSearch = true
            val res = SonifyMemesHub.searchMemes(clean, page = page, offlineMode = state.settings.offlineMode)
            if (activeSearchQuery == clean) {
                searchResults = if (page == 1) res else (searchResults + res).distinctBy { it.audioUrl }
                searchPage = page
            }
            if (page == 1) isSearching = false else isLoadingMoreSearch = false
        }
    }

    val neonCyan = Color(0xFF00D2FF)
    val neonPink = Color(0xFFFF4D6D)
    val neonAmber = Color(0xFFFFB703)
    val neonGreen = omniBeatGlassSafeColor(Color(0xFF10B981))

    val bgBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color(0xFF1C1038),
                Color(0xFF100A24),
                Color(0xFF070610)
            )
        )
    }

    val displayedItems: List<MemeSoundItem> = remember(
        showFavoritesOnly, favorites, activeSearchQuery, searchQuery, searchResults, feedItems
    ) {
        when {
            showFavoritesOnly -> {
                val q = searchQuery.trim()
                if (q.isBlank()) favorites
                else favorites.filter { it.title.contains(q, ignoreCase = true) || it.sourceName.contains(q, ignoreCase = true) }
            }
            activeSearchQuery.isNotBlank() -> searchResults
            else -> feedItems
        }
    }

    val activePlayingItem: MemeSoundItem? = remember(playingMemeId, displayedItems, favorites, feedItems, searchResults) {
        val pid = playingMemeId ?: return@remember null
        displayedItems.firstOrNull { it.id == pid }
            ?: favorites.firstOrNull { it.id == pid }
            ?: feedItems.firstOrNull { it.id == pid }
            ?: searchResults.firstOrNull { it.id == pid }
    }

    val pulseScale by rememberInfiniteTransition(label = "meme_pulse").animateFloat(
        initialValue = 0.94f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), ComposeRepeatMode.Reverse),
        label = "meme_orb_pulse"
    )

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF070610)) {
        Box(modifier = Modifier.fillMaxSize().background(bgBrush)) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(bottom = 110.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. TOP BAR (BACK + BADGE + FAVORITES TOGGLE + REFRESH)
                item(key = "memes_top_bar") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.11f))
                                    .clickable { onDismiss() },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                    null,
                                    tint = Color.White,
                                    modifier = Modifier.size(21.dp)
                                )
                            }

                            Surface(
                                color = neonPink.copy(alpha = 0.20f),
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, neonCyan.copy(alpha = 0.72f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Rounded.Bolt, null, tint = neonAmber, modifier = Modifier.size(15.dp))
                                    Text(
                                        text = if (isEn) "MEME SOUNDBOARD" else "לוח הממים • לייב",
                                        color = Color.White,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.5.sp,
                                        maxLines = 1
                                    )
                                }
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Grid / List toggle
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.11f))
                                        .clickable { isGridView = !isGridView },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (isGridView) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                                        null,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                // Refresh live memes
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.11f))
                                        .clickable {
                                            SonifyMemesHub.clearCache()
                                            if (activeSearchQuery.isNotBlank()) {
                                                executeMemeSearch(activeSearchQuery, page = 1)
                                            } else {
                                                loadFeedPage(selectedFilter, page = 1, forceRefresh = true)
                                            }
                                            showToast(if (isEn) "Refreshing live memes..." else "מרענן ממים חיים...")
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                        }

                        // 2. NEON ARCADE HERO CARD (RANDOM MEME + FAVORITES BUTTON + STOP BUTTON)
                        Surface(
                            color = Color.White.copy(alpha = 0.05f),
                            shape = RoundedCornerShape(24.dp),
                            border = BorderStroke(1.2.dp, Brush.linearGradient(listOf(neonCyan, neonPink, neonAmber))),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                neonPink.copy(alpha = 0.24f),
                                                neonCyan.copy(alpha = 0.14f),
                                                Color(0xFF140D2E)
                                            )
                                        )
                                    )
                                    .padding(16.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = if (isEn) "Memes Soundboard" else "ממים • סאונדבורד מיידי",
                                        color = Color.White,
                                        fontSize = 25.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                    Text(
                                        text = if (isEn) {
                                            "MyInstants • Voicemod Tuna — Tap any meme to play instantly, favorite or download MP3"
                                        } else {
                                            "MyInstants • Voicemod Tuna — לחץ על כל מם להשמעה מיידית על המסך, שמור באהובים או הורד למכשיר"
                                        },
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        // Dedicated Favorites Button right on screen!
                                        Button(
                                            onClick = {
                                                showFavoritesOnly = !showFavoritesOnly
                                                if (showFavoritesOnly) {
                                                    activeSearchQuery = ""
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (showFavoritesOnly) neonPink else Color.White.copy(alpha = 0.14f),
                                                contentColor = Color.White
                                            ),
                                            border = BorderStroke(1.dp, neonPink.copy(alpha = 0.85f)),
                                            shape = RoundedCornerShape(50),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                            modifier = Modifier.height(42.dp)
                                        ) {
                                            Icon(
                                                if (showFavoritesOnly) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                null,
                                                tint = if (showFavoritesOnly) Color.White else neonPink,
                                                modifier = Modifier.size(17.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = if (isEn) "Favorites (${favorites.size})" else "אהובים (${favorites.size})",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 12.5.sp,
                                                maxLines = 1
                                            )
                                        }

                                        // Random Surprise Meme Button
                                        Button(
                                            onClick = {
                                                val pool = displayedItems.ifEmpty { feedItems }
                                                if (pool.isNotEmpty()) {
                                                    val picked = pool.random()
                                                    MemesAudioAndDownloadManager.togglePlayOrStop(context, picked) { err ->
                                                        showToast(err)
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = neonAmber, contentColor = Color.Black),
                                            shape = RoundedCornerShape(50),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                                            modifier = Modifier.height(42.dp)
                                        ) {
                                            Icon(Icons.Rounded.Casino, null, modifier = Modifier.size(17.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                text = if (isEn) "Random!" else "מם אקראי!",
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 12.5.sp,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. LIVE INLINE PLAYING INDICATOR BAR (WITH INSTANT STOP BUTTON — NO FULL PLAYER!)
                if (activePlayingItem != null) {
                    item(key = "memes_now_playing_strip") {
                        val accentCol = Color(activePlayingItem.accentColorHex)
                        Surface(
                            color = accentCol.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.2.dp, accentCol),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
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
                                            .size(32.dp)
                                            .scale(pulseScale)
                                            .clip(CircleShape)
                                            .background(accentCol),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Rounded.GraphicEq, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isEn) "Playing now" else "מתנגן עכשיו",
                                            color = accentCol,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                        Text(
                                            text = activePlayingItem.title,
                                            color = Color.White,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Button(
                                    onClick = { MemesAudioAndDownloadManager.stopPlayback() },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Icon(Icons.Rounded.Pause, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isEn) "Stop" else "עצור", fontSize = 12.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                    }
                }

                // 4. BUILT-IN MEMES SEARCH BAR + QUICK CHIPS
                item(key = "memes_search_bar") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = Color.White.copy(alpha = 0.09f),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (activeSearchQuery.isNotBlank() || searchQuery.isNotBlank()) neonCyan.copy(alpha = 0.85f)
                                    else Color.White.copy(alpha = 0.16f)
                                ),
                                modifier = Modifier.weight(1f).height(46.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Rounded.Search, null, tint = neonCyan, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                        if (searchQuery.isEmpty()) {
                                            Text(
                                                text = if (showFavoritesOnly) {
                                                    if (isEn) "Filter favorite memes..." else "סנן בתוך הממים האהובים..."
                                                } else {
                                                    if (isEn) "Search memes (Vine Boom, Bruh, Rizz...)" else "חפש מם (Vine Boom, Bruh, צחוק, GTA...)"
                                                },
                                                color = Color.White.copy(alpha = 0.55f),
                                                fontSize = 13.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        BasicTextField(
                                            value = searchQuery,
                                            onValueChange = { next ->
                                                searchQuery = next
                                                if (next.isBlank()) {
                                                    activeSearchQuery = ""
                                                    searchResults = emptyList()
                                                    isSearching = false
                                                }
                                            },
                                            singleLine = true,
                                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                            cursorBrush = SolidColor(neonCyan),
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                            keyboardActions = KeyboardActions(onSearch = {
                                                if (!showFavoritesOnly) executeMemeSearch(searchQuery) else focusManager.clearFocus()
                                            }),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                    if (searchQuery.isNotEmpty() || activeSearchQuery.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(Color.White.copy(alpha = 0.15f))
                                                .clickable { executeMemeSearch("") },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                            }

                            if (!showFavoritesOnly) {
                                Box(
                                    modifier = Modifier
                                        .height(46.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(if (searchQuery.isNotBlank()) neonCyan else Color.White.copy(alpha = 0.12f))
                                        .clickable(enabled = searchQuery.isNotBlank()) { executeMemeSearch(searchQuery) }
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (isEn) "Search" else "חפש",
                                        color = if (searchQuery.isNotBlank()) Color.Black else Color.White.copy(alpha = 0.6f),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }

                        if (!showFavoritesOnly) {
                            val chips = if (isEn) SonifyMemesHub.quickSearchChipsEn else SonifyMemesHub.quickSearchChipsHe
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                items(chips, key = { "mq_$it" }) { chip ->
                                    val isCur = activeSearchQuery.equals(chip, ignoreCase = true)
                                    Surface(
                                        color = if (isCur) neonCyan.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.07f),
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, if (isCur) neonCyan else Color.White.copy(alpha = 0.12f)),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .clickable { executeMemeSearch(chip) }
                                    ) {
                                        Text(
                                            text = chip,
                                            color = Color.White.copy(alpha = 0.92f),
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 5. FILTER TABS (TOP MEMES, TRENDING, NEWEST, ISRAEL, REACTIONS, GAMING, VIRAL)
                if (activeSearchQuery.isBlank()) {
                    item(key = "memes_filter_tabs") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(MemeFilterTab.entries, key = { "mf_${it.key}" }) { tab ->
                                val sel = !showFavoritesOnly && selectedFilter == tab
                                Surface(
                                    color = if (sel) neonAmber else Color.White.copy(alpha = 0.09f),
                                    shape = RoundedCornerShape(50),
                                    border = if (sel) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.13f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            showFavoritesOnly = false
                                            selectedFilter = tab
                                        }
                                ) {
                                    Text(
                                        text = if (isEn) tab.labelEn else tab.labelHe,
                                        color = if (sel) Color.Black else Color.White,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    item(key = "memes_search_banner") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isEn) "Search: \"$activeSearchQuery\" (${searchResults.size})" else "תוצאות עבור \"$activeSearchQuery\" (${searchResults.size})",
                                color = Color.White,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (isEn) "Clear" else "חזרה לכל הממים",
                                color = neonCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(neonCyan.copy(alpha = 0.16f))
                                    .clickable { executeMemeSearch("") }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // FAVORITES SECTION HEADER
                if (showFavoritesOnly) {
                    item(key = "memes_fav_hdr") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Favorite, null, tint = neonPink, modifier = Modifier.size(18.dp))
                                Text(
                                    text = if (isEn) "Your Favorite Memes (${displayedItems.size})" else "הממים האהובים שלך (${displayedItems.size})",
                                    color = Color.White,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Text(
                                text = if (isEn) "Show All" else "לכל הממים",
                                color = neonAmber,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(neonAmber.copy(alpha = 0.16f))
                                    .clickable { showFavoritesOnly = false }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // 6. MAIN MEMES CONTENT (LOADING / EMPTY / 2-COLUMN SOUNDBOARD GRID OR LIST)
                val busy = (activeSearchQuery.isNotBlank() && isSearching) ||
                    (!showFavoritesOnly && activeSearchQuery.isBlank() && isLoadingFeed && displayedItems.isEmpty())

                if (busy) {
                    item(key = "memes_loading") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 44.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = neonCyan)
                            Text(
                                text = if (isEn) "Loading fresh memes from MyInstants & Tuna..." else "מזרים ממים מ-MyInstants ו-Voicemod Tuna...",
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 12.5.sp
                            )
                        }
                    }
                } else if (displayedItems.isEmpty()) {
                    item(key = "memes_empty") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                if (showFavoritesOnly) Icons.Rounded.FavoriteBorder else Icons.Rounded.Search,
                                null,
                                tint = Color.White.copy(alpha = 0.45f),
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = when {
                                    showFavoritesOnly -> if (isEn) "No favorite memes yet" else "עדיין לא סימנת ממים באהובים"
                                    state.settings.offlineMode -> if (isEn) "Offline Mode is ON" else "מצב אופליין פעיל"
                                    else -> if (isEn) "No memes found" else "לא נמצאו ממים תואמים"
                                },
                                color = Color.White,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = when {
                                    showFavoritesOnly -> if (isEn) "Tap the heart icon on any meme to save it here!" else "לחץ על כפתור הלב בכל מם כדי לשמור אותו כאן לגישה מהירה!"
                                    else -> if (isEn) "Try another search keyword or switch filters." else "נסה מילת חיפוש אחרת או החלף סינון למעלה."
                                },
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.5.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else if (isGridView) {
                    val rows = displayedItems.chunked(2)
                    items(rows, key = { pair -> "mrow_${pair.first().id}_${pair.size}" }) { pair ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            pair.forEach { meme ->
                                val isFav = favorites.any { it.id == meme.id || it.audioUrl.equals(meme.audioUrl, ignoreCase = true) }
                                MemeSoundGridCard(
                                    meme = meme,
                                    isPlaying = playingMemeId == meme.id,
                                    isLoading = loadingMemeId == meme.id,
                                    isFavorite = isFav,
                                    isDownloading = meme.id in downloadingIds,
                                    isDownloaded = meme.id in downloadedIds,
                                    pulseScale = pulseScale,
                                    isEn = isEn,
                                    modifier = Modifier.weight(1f),
                                    onPlayStop = {
                                        MemesAudioAndDownloadManager.togglePlayOrStop(context, meme) { err ->
                                            showToast(err)
                                        }
                                    },
                                    onToggleFavorite = {
                                        val added = MemesFavoritesStore.toggleFavorite(context, meme)
                                        showToast(
                                            if (added) (if (isEn) "Added to Favorite Memes" else "נוסף לממים האהובים ♥")
                                            else (if (isEn) "Removed from Favorites" else "הוסר מהממים האהובים")
                                        )
                                    },
                                    onDownload = {
                                        MemesAudioAndDownloadManager.toggleDownloadOrDelete(context, meme, isEn) { _, msg ->
                                            showToast(msg)
                                        }
                                    }
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    items(displayedItems, key = { "mlist_${it.id}" }) { meme ->
                        val isFav = favorites.any { it.id == meme.id || it.audioUrl.equals(meme.audioUrl, ignoreCase = true) }
                        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                            MemeSoundListRow(
                                meme = meme,
                                isPlaying = playingMemeId == meme.id,
                                isLoading = loadingMemeId == meme.id,
                                isFavorite = isFav,
                                isDownloading = meme.id in downloadingIds,
                                isDownloaded = meme.id in downloadedIds,
                                pulseScale = pulseScale,
                                isEn = isEn,
                                onPlayStop = {
                                    MemesAudioAndDownloadManager.togglePlayOrStop(context, meme) { err ->
                                        showToast(err)
                                    }
                                },
                                onToggleFavorite = {
                                    val added = MemesFavoritesStore.toggleFavorite(context, meme)
                                    showToast(
                                        if (added) (if (isEn) "Added to Favorite Memes" else "נוסף לממים האהובים ♥")
                                        else (if (isEn) "Removed from Favorites" else "הוסר מהממים האהובים")
                                    )
                                },
                                onDownload = {
                                    MemesAudioAndDownloadManager.toggleDownloadOrDelete(context, meme, isEn) { _, msg ->
                                        showToast(msg)
                                    }
                                }
                            )
                        }
                    }
                }

                // 7. LOAD MORE PAGINATION BUTTON
                if (!showFavoritesOnly && displayedItems.isNotEmpty() && !state.settings.offlineMode) {
                    item(key = "memes_load_more") {
                        val loadingNext = if (activeSearchQuery.isNotBlank()) isLoadingMoreSearch else isLoadingMore
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (activeSearchQuery.isNotBlank()) {
                                        executeMemeSearch(activeSearchQuery, page = searchPage + 1)
                                    } else {
                                        loadFeedPage(selectedFilter, page = feedPage + 1, forceRefresh = false)
                                    }
                                },
                                enabled = !loadingNext,
                                border = BorderStroke(1.dp, neonCyan.copy(alpha = 0.65f)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.height(44.dp)
                            ) {
                                if (loadingNext) {
                                    CircularProgressIndicator(color = neonCyan, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (isEn) "Loading more..." else "טוען עוד ממים...", color = Color.White, fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(Icons.Rounded.Add, null, tint = neonCyan, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isEn) "Load More Memes" else "טען עוד ממים", color = Color.White, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }
            }

            // IN-SCREEN FLOATING TOAST (SAFELY LIFTED ABOVE NAV BAR — NEVER CLIPS!)
            AnimatedVisibility(
                visible = inScreenToast != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 18.dp, end = 18.dp, bottom = 56.dp)
            ) {
                val toastText = inScreenToast.orEmpty()
                val isDeleteToast = toastText.contains("נמחק") || toastText.contains("הוסר") || toastText.contains("Deleted", ignoreCase = true) || toastText.contains("Removed", ignoreCase = true)
                val toastBorder = if (isDeleteToast) neonPink else neonGreen
                Surface(
                    color = Color(0xFF1A1432),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.2.dp, toastBorder.copy(alpha = 0.88f)),
                    shadowElevation = 12.dp,
                    modifier = Modifier.widthIn(max = 360.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (isDeleteToast) Icons.Rounded.DeleteOutline else Icons.Rounded.CheckCircle,
                            null,
                            tint = toastBorder,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = toastText,
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MemeSoundGridCard(
    meme: MemeSoundItem,
    isPlaying: Boolean,
    isLoading: Boolean,
    isFavorite: Boolean,
    isDownloading: Boolean,
    isDownloaded: Boolean,
    pulseScale: Float,
    isEn: Boolean,
    modifier: Modifier = Modifier,
    onPlayStop: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit
) {
    val accent = Color(meme.accentColorHex)
    val pinkHeart = Color(0xFFFF4D6D)
    val greenSaved = omniBeatGlassSafeColor(Color(0xFF10B981))

    Surface(
        color = if (isPlaying) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.065f),
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(
            width = if (isPlaying) 1.8.dp else 1.dp,
            color = if (isPlaying) accent else accent.copy(alpha = 0.35f)
        ),
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable { onPlayStop() }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top: Glowing Soundboard Button Orb + Source pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .scale(if (isPlaying) pulseScale else 1f)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    accent.copy(alpha = 0.95f),
                                    accent.copy(alpha = 0.55f)
                                )
                            )
                        )
                        .border(2.dp, Color.White.copy(alpha = if (isPlaying) 0.9f else 0.32f), CircleShape)
                        .clickable { onPlayStop() },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isLoading -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.2.dp, modifier = Modifier.size(20.dp))
                        isPlaying -> Icon(Icons.Rounded.Pause, null, tint = Color.White, modifier = Modifier.size(24.dp))
                        else -> Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(26.dp))
                    }
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.40f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (isPlaying) (if (isEn) "LIVE" else "מנגן") else meme.sourceName.substringBefore(" "),
                        color = if (isPlaying) accent else Color.White.copy(alpha = 0.65f),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1
                    )
                }
            }

            // Middle: Meme Name (always clean & readable!)
            Text(
                text = meme.title,
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 2,
                minLines = 2,
                lineHeight = 17.sp,
                overflow = TextOverflow.Ellipsis
            )

            // Bottom Action Bar: Play/Stop + Download to Device + Heart Favorite
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Play / Stop pill
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isPlaying) accent else Color.White.copy(alpha = 0.12f))
                        .clickable { onPlayStop() }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(
                            if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            null,
                            tint = if (isPlaying) Color.Black else Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isPlaying) (if (isEn) "Stop" else "עצור") else (if (isEn) "Play" else "נגן"),
                            color = if (isPlaying) Color.Black else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    // Download to Device Button
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (isDownloaded) greenSaved.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f))
                            .clickable(enabled = !isDownloading) { onDownload() },
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            isDownloading -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                            isDownloaded -> Icon(Icons.Rounded.DownloadDone, null, tint = greenSaved, modifier = Modifier.size(17.dp))
                            else -> Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(17.dp))
                        }
                    }

                    // Favorite Heart Button
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(if (isFavorite) pinkHeart.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f))
                            .clickable { onToggleFavorite() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            null,
                            tint = if (isFavorite) pinkHeart else Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MemeSoundListRow(
    meme: MemeSoundItem,
    isPlaying: Boolean,
    isLoading: Boolean,
    isFavorite: Boolean,
    isDownloading: Boolean,
    isDownloaded: Boolean,
    pulseScale: Float,
    isEn: Boolean,
    onPlayStop: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDownload: () -> Unit
) {
    val accent = Color(meme.accentColorHex)
    val pinkHeart = Color(0xFFFF4D6D)
    val greenSaved = omniBeatGlassSafeColor(Color(0xFF10B981))

    Surface(
        color = if (isPlaying) accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.065f),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = if (isPlaying) 1.5.dp else 1.dp,
            color = if (isPlaying) accent else accent.copy(alpha = 0.30f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable { onPlayStop() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Play / Stop Button Orb
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .scale(if (isPlaying) pulseScale else 1f)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.88f))
                    .border(1.8.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                    .clickable { onPlayStop() },
                contentAlignment = Alignment.Center
            ) {
                when {
                    isLoading -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.2.dp, modifier = Modifier.size(20.dp))
                    isPlaying -> Icon(Icons.Rounded.Pause, null, tint = Color.White, modifier = Modifier.size(24.dp))
                    else -> Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }

            // Title + Source
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = meme.title,
                    color = if (isPlaying) accent else Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (isPlaying) (if (isEn) "${meme.sourceName} • Playing" else "${meme.sourceName} • מתנגן עכשיו") else meme.sourceName,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Download Button
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (isDownloaded) greenSaved.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f))
                    .clickable(enabled = !isDownloading) { onDownload() },
                contentAlignment = Alignment.Center
            ) {
                when {
                    isDownloading -> CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    isDownloaded -> Icon(Icons.Rounded.DownloadDone, null, tint = greenSaved, modifier = Modifier.size(19.dp))
                    else -> Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(19.dp))
                }
            }

            // Favorite Heart Button
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(if (isFavorite) pinkHeart.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f))
                    .clickable { onToggleFavorite() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    null,
                    tint = if (isFavorite) pinkHeart else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

// OmniBeat — Every Sound. One Place.
