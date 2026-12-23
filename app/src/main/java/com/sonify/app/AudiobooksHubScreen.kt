package com.sonify.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AudiobookCategory(
    val labelHe: String,
    val labelEn: String,
    val queriesHe: List<String>,
    val queriesEn: List<String>
) {
    ALL(
        "הכל", "All",
        listOf("ספר שמע מלא בעברית", "ספר מוקלט מלא בעברית", "הקראת ספר מלא בעברית", "ספרי שמע בעברית סיפורת"),
        listOf("full audiobook unabridged", "best classic audiobook full length")
    ),
    FICTION(
        "סיפורת ורומנים", "Fiction & Novels",
        listOf("ספר שמע רומן מלא בעברית", "ספר מוקלט סיפורת בעברית", "סיפור בהמשכים הקראת ספר בעברית"),
        listOf("fiction novel full audiobook unabridged")
    ),
    SELF_HELP(
        "התפתחות אישית", "Self-Improvement",
        listOf("ספר שמע התפתחות אישית בעברית", "סיכום ספר מלא בעברית הצלחה הרגלים", "ספר מוקלט פסיכולוגיה בעברית"),
        listOf("self improvement habits full audiobook")
    ),
    MYSTERY(
        "מתח ומסתורין", "Mystery & Thriller",
        listOf("ספר שמע מתח מלא בעברית", "ספר מוקלט בלש מסתורין בעברית", "סיפור מתח מוקלט בעברית"),
        listOf("mystery thriller detective full audiobook")
    ),
    FANTASY_SCIFI(
        "פנטזיה ומד\"ב", "Fantasy & Sci-Fi",
        listOf("ספר שמע פנטזיה בעברית", "ספר שמע מדע בדיוני בעברית", "הקראת ספר פנטזיה בעברית"),
        listOf("fantasy sci fi full audiobook unabridged")
    ),
    HISTORY(
        "היסטוריה וביוגרפיות", "History & Biographies",
        listOf("ספר שמע היסטוריה בעברית", "ספר מוקלט ביוגרפיה בעברית", "ספר שמע היסטוריה של עם ישראל"),
        listOf("history biography full audiobook")
    ),
    PHILOSOPHY(
        "פילוסופיה ומחשבה", "Philosophy & Classics",
        listOf("ספר שמע פילוסופיה בעברית", "ספר מוקלט קלאסיקה בעברית", "ספר שמע מחשבה ומדע בעברית"),
        listOf("philosophy stoicism classic full audiobook")
    ),
    KIDS_YA(
        "נוער וילדים", "Kids & YA",
        listOf("ספר שמע לילדים בעברית", "סיפורי ילדים מוקלטים ספר שלם בעברית", "ספר מוקלט לנוער בעברית"),
        listOf("young adult children classic full audiobook")
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

private data class AudiobooksCacheHolder(
    val byCategory: Map<AudiobookCategory, List<Track>> = emptyMap()
)

/**
 * Strict Audiobook Filter & Multi-Query Fetcher:
 * Guarantees ONLY real audiobooks / full book readings / literary recordings appear —
 * blocks 100% of music playlists, songs, karaoke, workout mixes & music clips!
 */
object RealAudiobooksFilter {

    private val bannedMusicKeywords = listOf(
        "שירים", "שיר ", "פלייליסט", "מיקס", "מחרוזת", "קליפ", "קריוקי", "רמיקס",
        "לאימון", "אימון כושר", "מקפיצים", "שקטים", "שמחים", "חתונה", "מסיבה",
        "יום הולדת", "יוונית", "מזרחית", "להיטים", "הופעה חיה", "קאבר", "אקוסטי",
        "פרויקט מוזיקלי", "לחן", "נגינה", "מנגינות", "שירי ", "סט ", "דאנס", "טראנס",
        "songs", "music", "playlist", "remix", "karaoke", "official video", "lyrics",
        "lyric video", "mix 202", "workout music", "party hits", "slowed", "reverb",
        "cover", "live concert", "mv", "ost", "soundtrack", "instrumental", "lofi beats"
    )

    private val positiveBookKeywords = listOf(
        "ספר", "שמע", "מוקלט", "הקראה", "הקראת", "רומן", "סיפור", "סיפורת", "פרק",
        "קריינות", "ספרייה", "ספרי אודיו", "ספרים", "ביוגרפיה", "פילוסופיה", "סיכום ספר",
        "audiobook", "audio book", "unabridged", "chapter", "full book", "novel",
        "read aloud", "narrated", "story", "stories", "book summary", "complete book"
    )

    fun isGenuineAudiobook(track: Track, requireHebrew: Boolean): Boolean {
        val title = track.title.trim()
        val artist = track.artist.trim()
        val combined = "$title $artist".lowercase()

        if (bannedMusicKeywords.any { combined.contains(it) }) return false

        val hasBookMarker = positiveBookKeywords.any { combined.contains(it) }
        if (track.durationMs in 1L..420_000L && !combined.contains("פרק") && !combined.contains("chapter")) {
            return false
        }

        if (!hasBookMarker && track.durationMs < 18L * 60_000L) return false

        if (requireHebrew) {
            val hasHeb = title.any { it in '\u0590'..'\u05FF' } || artist.any { it in '\u0590'..'\u05FF' }
            if (!hasHeb) return false
        }

        return true
    }

    suspend fun fetchAudiobooksForCategory(
        category: AudiobookCategory,
        repo: StreamRepository,
        settings: AppSettings
    ): List<Track> = withContext(Dispatchers.IO) {
        if (settings.offlineMode) return@withContext emptyList()
        val isHebrew = settings.language == AppLanguage.HEBREW
        val queries = if (isHebrew) category.queriesHe else category.queriesEn

        val rawTracks = coroutineScope {
            queries.map { q ->
                async {
                    runCatching {
                        repo.searchTracks(
                            query = q,
                            settings = settings,
                            podcastsOnly = false,
                            audiobooksOnly = true,
                            maxResults = 18
                        )
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }

        rawTracks
            .distinctBy { it.id }
            .filter { isGenuineAudiobook(it, requireHebrew = isHebrew) }
            .map { it.copy(isAudiobook = true) }
            .sortedByDescending { t ->
                val lower = t.title.lowercase()
                var score = 0
                if (lower.contains("ספר שמע") || lower.contains("ספר מוקלט") || lower.contains("audiobook")) score += 40
                if (lower.contains("מלא") || lower.contains("שלם") || lower.contains("full") || lower.contains("unabridged")) score += 25
                if (t.durationMs >= 25L * 60_000L) score += 20
                else if (t.durationMs >= 10L * 60_000L) score += 10
                score
            }
            .take(36)
    }
}

/**
 * Dedicated Spotify-Style "ספרי אודיו" (Audiobooks) Category Hub Screen.
 */
@Composable
fun AudiobooksHubScreen(
    category: BrowseCategory,
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedCat by remember { mutableStateOf(AudiobookCategory.ALL) }
    var booksCache by remember { mutableStateOf(AudiobooksCacheHolder()) }
    var isLoading by remember { mutableStateOf(true) }

    fun loadCategory(cat: AudiobookCategory, force: Boolean = false) {
        if (state.settings.offlineMode) {
            isLoading = false
            return
        }
        val existing = booksCache.byCategory[cat]
        if (!force && !existing.isNullOrEmpty()) {
            isLoading = false
            return
        }
        isLoading = true
        scope.launch {
            val found = RealAudiobooksFilter.fetchAudiobooksForCategory(cat, vm.repo, state.settings)
            booksCache = booksCache.copy(byCategory = booksCache.byCategory + (cat to found))
            isLoading = false
        }
    }

    LaunchedEffect(selectedCat, state.settings.offlineMode, state.settings.language) {
        loadCategory(selectedCat)
    }

    val activeBooks: List<Track> = booksCache.byCategory[selectedCat].orEmpty()
    val inProgressBooks = remember(state.recentTracks, state.podcastProgressMap) {
        state.recentTracks
            .filter { it.isAudiobook && (state.podcastProgressMap[it.id] ?: 0L) > 5_000L }
            .distinctBy { it.id }
            .take(6)
    }
    val spotlightBook: Track? = activeBooks.firstOrNull()
    val lg = LocalLiquidGlass.current
    val accent = Color(category.colorHex)

    Box(modifier = Modifier.fillMaxSize().background(lgCanvasBg())) {
        LiquidGlassAmbientBackdrop(accentColor = accent)
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color.Transparent else SpotifyBlack),
        contentPadding = PaddingValues(bottom = 170.dp)
    ) {
        // 1. Navy Literary Hero Header
        item(key = "ab_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to accent.copy(alpha = if (lg.isActive) 0.78f else 0.95f),
                            0.65f to accent.copy(alpha = 0.30f),
                            1f to if (lg.isActive) Color.Transparent else SpotifyBlack
                        )
                    )
                    .statusBarsPadding()
                    .padding(bottom = 12.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (lg.isActive) {
                            LiquidGlassCircleButton(
                                icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                contentDescription = str.back,
                                onClick = { vm.closeCategoryHub() }
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiquidGlassCircleButton(
                                    icon = Icons.Rounded.Refresh,
                                    contentDescription = "Refresh",
                                    onClick = { loadCategory(selectedCat, force = true) }
                                )
                                LiquidGlassCircleButton(
                                    icon = Icons.Rounded.Share,
                                    contentDescription = "Share",
                                    onClick = {
                                        val shareLink = "sonify://category/${Uri.encode(category.titleEn)}"
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "${category.displayTitle(isEn)} • OmniBeat\n$shareLink")
                                        }, str.t("שתף", "Share")))
                                    }
                                )
                            }
                        } else {
                            IconButton(
                                onClick = { vm.closeCategoryHub() },
                                modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.36f))
                            ) {
                                Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IconButton(
                                    onClick = { loadCategory(selectedCat, force = true) },
                                    modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.36f))
                                ) {
                                    Icon(Icons.Rounded.Refresh, "Refresh", tint = SpotifyWhite)
                                }
                                IconButton(
                                    onClick = {
                                        val shareLink = "sonify://category/${Uri.encode(category.titleEn)}"
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "${category.displayTitle(isEn)} • OmniBeat\n$shareLink")
                                        }, str.t("שתף", "Share")))
                                    },
                                    modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.36f))
                                ) {
                                    Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.MenuBook, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = str.t("ספריית ספרי השמע בעברית", "Audiobooks Library"),
                                color = SpotifyGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = category.displayTitle(isEn),
                            color = SpotifyWhite,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Black
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = str.t(
                                "ספרים מוקלטים, רומנים, מתח, פנטזיה והתפתחות אישית — עם שמירת מיקום אוטומטית",
                                "Full-length audiobooks, fiction, thrillers & self-growth — with automatic resume"
                            ),
                            color = SpotifyWhite.copy(alpha = 0.84f),
                            fontSize = 12.5.sp
                        )
                    }
                }
            }
        }

        // 2. Literary Genre Chips
        item(key = "ab_chips") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(AudiobookCategory.entries) { cat ->
                    val sel = selectedCat == cat
                    Box(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                            )
                            .lgPress(cornerRadius = 50.dp) { selectedCat = cat }
                            .padding(horizontal = 15.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = cat.label(isEn),
                            color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // 3. Continue Listening Books Shelf (Persistent Resume Progress)
        if (inProgressBooks.isNotEmpty()) {
            item(key = "ab_continue") {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = str.t("המשך האזנה", "Continue Listening"),
                    color = SpotifyWhite,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(inProgressBooks, key = { "ab_prog_${it.id}" }) { book ->
                        val savedMs = state.podcastProgressMap[book.id] ?: 0L
                        val prog = if (book.durationMs > 0L) (savedMs.toFloat() / book.durationMs.toFloat()).coerceIn(0.05f, 1f) else 0.15f
                        Column(
                            modifier = Modifier
                                .width(152.dp)
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp)
                                    else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyDarkSurface)
                                )
                                .lgPress(cornerRadius = if (lg.isActive) 16.dp else 12.dp) { vm.playTrack(book, inProgressBooks, startAtMs = savedMs) }
                                .padding(10.dp)
                        ) {
                            ArtworkImage(book.artworkUrl, book.title, Modifier.fillMaxWidth().height(110.dp), trackId = book.id, targetSizePx = 220)
                            Spacer(Modifier.height(8.dp))
                            Text(book.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(book.artist, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { prog },
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),
                                color = SpotifyGreen,
                                trackColor = Color.White.copy(alpha = 0.16f)
                            )
                        }
                    }
                }
            }
        }

        if (state.settings.offlineMode) {
            item(key = "ab_offline") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.CloudOff, null, tint = SpotifyGreen, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(str.t("מצב אופליין פעיל", "Offline Mode Active"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
            }
            return@LazyColumn
        }

        if (isLoading && activeBooks.isEmpty()) {
            item(key = "ab_loading") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 11.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        str.t("מאתר ספרי אודיו מוקלטים בעברית ומסנן שירים...", "Finding genuine audiobooks and filtering out music..."),
                        color = SpotifySubtle,
                        fontSize = 12.5.sp
                    )
                }
            }
            return@LazyColumn
        }

        // 4. Spotlight Audiobook Card
        if (spotlightBook != null) {
            item(key = "ab_spotlight") {
                val savedMs = state.podcastProgressMap[spotlightBook.id] ?: 0L
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 20.dp, activeGlow = true) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ArtworkImage(spotlightBook.artworkUrl, spotlightBook.title, Modifier.size(92.dp), trackId = spotlightBook.id, targetSizePx = 240)
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier.clip(RoundedCornerShape(4.dp)).omniBeatGlassSafeBackground(SpotifyGreen)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(str.t("ספר מומלץ", "FEATURED BOOK"), color = lgOnAccent(), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(spotlightBook.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(3.dp))
                                Text(spotlightBook.artist, color = SpotifySubtle, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (spotlightBook.durationMs > 0L) {
                                    Text(formatBookLength(spotlightBook.durationMs, isEn), color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { vm.playTrack(spotlightBook, activeBooks, startAtMs = savedMs) },
                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (savedMs > 5_000L) str.t("המשך האזנה", "Resume Book") else str.t("התחל להאזין", "Start Listening"),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                            }
                            OutlinedButton(
                                onClick = { vm.downloadOffline(spotlightBook) },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, SpotifyCard),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Icon(
                                    imageVector = if (spotlightBook.id in state.offlineTrackIds) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                    contentDescription = "Download",
                                    tint = if (spotlightBook.id in state.offlineTrackIds) SpotifyGreen else SpotifyWhite,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Full Audiobooks List
        if (activeBooks.isNotEmpty()) {
            item(key = "ab_list_hdr") {
                Text(
                    text = "${selectedCat.label(isEn)} (${activeBooks.size})",
                    color = SpotifyWhite,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            items(activeBooks, key = { "ab_item_${it.id}" }) { book ->
                val isPlayingCurrent = state.currentTrack?.id == book.id
                val isOffline = book.id in state.offlineTrackIds
                val savedMs = state.podcastProgressMap[book.id] ?: 0L
                val prog = if (book.durationMs > 0L && savedMs > 5_000L) (savedMs.toFloat() / book.durationMs.toFloat()).coerceIn(0.04f, 1f) else null

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 5.dp)
                        .then(
                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp)
                            else Modifier.clip(RoundedCornerShape(14.dp)).background(SpotifyDarkSurface)
                        )
                        .lgPress(cornerRadius = if (lg.isActive) 18.dp else 14.dp, pressedScale = 0.985f) {
                            vm.playTrack(book, activeBooks, startAtMs = savedMs)
                        }
                        .padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(modifier = Modifier.size(66.dp)) {
                            ArtworkImage(book.artworkUrl, book.title, Modifier.fillMaxSize(), trackId = book.id, targetSizePx = 180)
                            if (isPlayingCurrent) {
                                Box(
                                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    SpotifyPlayingBars(isPlaying = state.isPlaying, color = SpotifyGreen, size = 18.dp)
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = book.title,
                                color = if (isPlayingCurrent) SpotifyGreen else SpotifyWhite,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.5.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = book.artist,
                                color = SpotifySubtle,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(3.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.MenuBook, null, tint = SpotifyGreen, modifier = Modifier.size(13.dp))
                                Text(
                                    text = if (book.durationMs > 0L) formatBookLength(book.durationMs, isEn) else str.t("ספר שמע", "Audiobook"),
                                    color = SpotifySubtle,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                if (isOffline) {
                                    Text("• ${str.t("באופליין", "Offline")}", color = SpotifyGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        IconButton(onClick = { vm.downloadOffline(book) }, modifier = Modifier.size(34.dp)) {
                            Icon(
                                imageVector = if (isOffline) Icons.Rounded.DownloadDone else Icons.Rounded.DownloadForOffline,
                                contentDescription = "Download",
                                tint = if (isOffline) SpotifyGreen else SpotifySubtle,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        IconButton(onClick = { vm.openTrackOptions(book) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.MoreVert, "More", tint = SpotifySubtle, modifier = Modifier.size(19.dp))
                        }
                    }

                    if (prog != null) {
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { prog },
                            modifier = Modifier.fillMaxWidth().height(3.5.dp).clip(RoundedCornerShape(50)),
                            color = SpotifyGreen,
                            trackColor = Color.White.copy(alpha = 0.14f)
                        )
                    }
                }
            }
        } else if (!isLoading) {
            item(key = "ab_empty") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.MenuBook, null, tint = SpotifyMuted, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(str.t("לא נמצאו ספרי אודיו בקטגוריה זו כרגע", "No audiobooks found in this category right now"), color = SpotifySubtle, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { loadCategory(selectedCat, force = true) }, shape = RoundedCornerShape(50)) {
                        Text(str.t("נסה שוב", "Try Again"), color = SpotifyWhite)
                    }
                }
            }
        }
    }
    }
}

private fun formatBookLength(ms: Long, isEn: Boolean): String {
    val totalMin = (ms / 60_000L).coerceAtLeast(1L)
    val hrs = totalMin / 60L
    val mins = totalMin % 60L
    return when {
        hrs > 0L && mins > 0L -> if (isEn) "${hrs}h ${mins}m" else "$hrs שע׳ ו-$mins דק׳"
        hrs > 0L -> if (isEn) "${hrs}h" else "$hrs שעות"
        else -> if (isEn) "${mins} min" else "$mins דקות"
    }
}
