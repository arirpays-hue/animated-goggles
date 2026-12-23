@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

enum class SpotifyMixCoverStyle {
    LOWER_BAR_MIX,      // Mood / Genre / Artist Mix (artist photo + bottom pastel bar + side strip)
    NICHE_GEOMETRIC,    // Your Niche Mixes (bold diagonal geometric shapes + deep color base)
    DAILY_MIX,          // Daily Mix 01 / 02 / 03 (photo + neon Daily Mix & big number badges)
    DISCOVER_WEEKLY,    // Discover Weekly (colorful mosaic blocks + stacked bold white type)
    RELEASE_RADAR,      // Release Radar (photo + angled blue Release / Radar ribbons)
    DECADE_MIX          // Decade Mix (moody artist portrait + bold bottom bar)
}

data class MadeForYouMixCard(
    val id: String,
    val title: String,
    val subtitle: String,
    val searchQuery: String,
    val coverStyle: SpotifyMixCoverStyle,
    val accentHex: Long,
    val secondaryHex: Long = 0xFF1DB954,
    val badgeNumber: String = "",
    val artworkUrl: String = "",
    val presetTracks: List<Track> = emptyList()
)

data class MadeForYouShelf(
    val id: String,
    val title: String,
    val cards: List<MadeForYouMixCard>
)

/**
 * Pixel-accurate Spotify-style Mix Cover Art renderer usable across Made For You, Home & Library.
 */
@Composable
fun SpotifyMixCoverArt(
    title: String,
    artworkUrl: String,
    style: SpotifyMixCoverStyle,
    accentColor: Color,
    secondaryColor: Color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
    badgeNumber: String = "01",
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 8.dp
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val lg = LocalLiquidGlass.current
    val effectiveCorner = if (lg.isActive) maxOf(cornerRadius, 14.dp) else cornerRadius

    Box(
        modifier = modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(effectiveCorner))
            .background(Color(0xFF1A1A1A))
            .then(if (lg.isActive) Modifier.liquidGlassTopBevel(effectiveCorner) else Modifier)
    ) {
        when (style) {
            SpotifyMixCoverStyle.LOWER_BAR_MIX, SpotifyMixCoverStyle.DECADE_MIX -> {
                ArtworkImage(artworkUrl, title, Modifier.fillMaxSize(), targetSizePx = 260)
                // Top vignette for clean icon readability + bottom depth
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.35f),
                            0.35f to Color.Transparent,
                            0.72f to Color.Black.copy(alpha = 0.18f),
                            1f to Color.Black.copy(alpha = 0.65f)
                        )
                    )
                )

                // Small Sonify emblem at top-left (in LTR coordinates, matching Spotify)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    SonifyCornerEmblem(
                        tint = accentColor,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    )
                }

                // Bottom Spotify Mix bar: [Side vertical strip] [gap] [Main solid color label bar]
                Column(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isRtl) {
                            Box(
                                modifier = Modifier
                                    .width(7.dp)
                                    .height(26.dp)
                                    .background(accentColor)
                            )
                            Spacer(Modifier.width(5.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .background(accentColor)
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = title,
                                    color = Color(0xFF111111),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                        } else {
                            Box(
                                modifier = Modifier
                                    .width(7.dp)
                                    .height(26.dp)
                                    .background(accentColor)
                            )
                            Spacer(Modifier.width(5.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(26.dp)
                                    .background(accentColor)
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = title,
                                    color = Color(0xFF111111),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                        }
                    }
                    // Thin bottom color trim line
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(accentColor)
                    )
                }
            }

            SpotifyMixCoverStyle.NICHE_GEOMETRIC -> {
                Box(modifier = Modifier.fillMaxSize().background(accentColor))
                // Bold diagonal geometric pattern in upper-right just like Spotify Niche Mixes
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    rotate(degrees = 45f, pivot = Offset(w * 0.78f, h * 0.22f)) {
                        val strokeW = w * 0.095f
                        drawRect(
                            color = secondaryColor,
                            topLeft = Offset(w * 0.42f, -h * 0.14f),
                            size = Size(w * 0.34f, w * 0.34f),
                            style = Stroke(width = strokeW)
                        )
                        drawRect(
                            color = secondaryColor,
                            topLeft = Offset(w * 0.86f, -h * 0.08f),
                            size = Size(w * 0.28f, w * 0.28f),
                            style = Stroke(width = strokeW)
                        )
                        drawRect(
                            color = secondaryColor,
                            topLeft = Offset(w * 0.56f, h * 0.28f),
                            size = Size(w * 0.30f, w * 0.30f),
                            style = Stroke(width = strokeW)
                        )
                        drawLine(
                            color = secondaryColor,
                            start = Offset(w * 0.18f, -h * 0.12f),
                            end = Offset(w * 0.38f, h * 0.08f),
                            strokeWidth = strokeW * 0.72f
                        )
                        drawLine(
                            color = secondaryColor,
                            start = Offset(w * 0.26f, h * 0.02f),
                            end = Offset(w * 0.46f, h * 0.22f),
                            strokeWidth = strokeW * 0.72f
                        )
                    }
                }

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    SonifyCornerEmblem(
                        tint = Color.White,
                        modifier = Modifier.align(Alignment.TopStart).padding(9.dp)
                    )
                    Column(modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(5.dp)
                                    .height(22.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(secondaryColor)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = title,
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 2,
                                lineHeight = 16.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(secondaryColor)
                        )
                    }
                }
            }

            SpotifyMixCoverStyle.DAILY_MIX -> {
                ArtworkImage(artworkUrl, title, Modifier.fillMaxSize(), targetSizePx = 260)
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.25f),
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.72f)
                        )
                    )
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    SonifyCornerEmblem(
                        tint = accentColor,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    )
                    Column(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Box(
                                modifier = Modifier
                                    .background(accentColor)
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Daily Mix",
                                    color = Color.Black,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .background(accentColor)
                                    .padding(horizontal = 7.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    text = badgeNumber.ifBlank { "01" },
                                    color = Color.Black,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = (-0.5).sp
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(accentColor)
                        )
                    }
                }
            }

            SpotifyMixCoverStyle.DISCOVER_WEEKLY -> {
                Box(modifier = Modifier.fillMaxSize().background(Color(0xFF1A102B)))
                // Vibrant Discover Weekly mosaic blocks
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    drawRect(Color(0xFF8B3DFF), topLeft = Offset(0f, 0f), size = Size(w * 0.45f, h * 0.50f))
                    drawRect(Color(0xFFFF3B6B), topLeft = Offset(w * 0.45f, 0f), size = Size(w * 0.55f, h * 0.38f))
                    drawRect(Color(0xFFFF6A3D), topLeft = Offset(w * 0.52f, h * 0.34f), size = Size(w * 0.48f, h * 0.36f))
                    drawRect(Color(0xFFE91E63), topLeft = Offset(0f, h * 0.48f), size = Size(w * 0.42f, h * 0.52f))
                    drawRect(Color(0xFF5C24FF), topLeft = Offset(w * 0.38f, h * 0.66f), size = Size(w * 0.62f, h * 0.34f))
                    // Diagonal dark overlay bands for contrast
                    val band = Path().apply {
                        moveTo(0f, h * 0.18f)
                        lineTo(w, h * 0.28f)
                        lineTo(w, h * 0.82f)
                        lineTo(0f, h * 0.72f)
                        close()
                    }
                    drawPath(band, color = Color(0xCC120B1F))
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    SonifyCornerEmblem(
                        tint = Color.White,
                        modifier = Modifier.align(Alignment.TopStart).padding(9.dp)
                    )
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "DISCOVER",
                            color = Color.White,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-1.0).sp,
                            maxLines = 1
                        )
                        Text(
                            text = "WEEKLY",
                            color = Color.White,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-0.8).sp,
                            maxLines = 1
                        )
                    }
                }
            }

            SpotifyMixCoverStyle.RELEASE_RADAR -> {
                ArtworkImage(artworkUrl, title, Modifier.fillMaxSize(), targetSizePx = 260)
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.25f),
                            0.55f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.75f)
                        )
                    )
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    SonifyCornerEmblem(
                        tint = Color.White,
                        modifier = Modifier.align(Alignment.TopStart).padding(9.dp)
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .background(Color(0xFF1942D8))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Release",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontStyle = FontStyle.Italic
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .align(Alignment.End)
                                .background(Color(0xFF1942D8))
                                .padding(horizontal = 9.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Radar",
                                color = Color.White,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                letterSpacing = (-0.5).sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SonifyCornerEmblem(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(16.dp)) {
        val r = size.minDimension / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f
        drawCircle(color = tint, radius = r)
        val stroke = 1.6.dp.toPx()
        // Crisp 3 sound waves inside circle (Spotify/Sonify emblem style)
        val waveColor = Color(0xFF121212)
        for (i in 0..2) {
            val yOff = (i - 1) * (r * 0.34f)
            val halfW = r * (0.56f - i * 0.08f)
            val p = Path().apply {
                moveTo(cx - halfW, cy + yOff + 0.8.dp.toPx())
                quadraticTo(cx, cy + yOff - 1.5.dp.toPx(), cx + halfW, cy + yOff + 0.8.dp.toPx())
            }
            drawPath(p, color = waveColor, style = Stroke(width = stroke, cap = StrokeCap.Round))
        }
    }
}

// =====================================================================
// SPOTIFY-EXACT "MADE FOR YOU" / "במיוחד בשבילכם" PERSONAL TASTE SCREEN
// =====================================================================
@Composable
fun MadeForYouHubView(
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Extract user's top favorite artists dynamically from likes, follows, stats & history
    val topUserArtists = remember(state.followedArtists, state.stats.artistPlayCounts, state.likedTracks, state.recentTracks) {
        val raw = (
            state.followedArtists.toList() +
                state.stats.artistPlayCounts.entries.sortedByDescending { it.value }.map { it.key } +
                state.likedTracks.map { it.artist } +
                state.recentTracks.map { it.artist }
            )
            .map { vm.repo.lyricsEngine.cleanArtist(it) }
            .filter { it.length >= 2 && !it.equals("YouTube", true) && !it.equals("אמן", true) }
            .distinct()
        if (raw.size >= 4) raw.take(10)
        else (raw + listOf("The Weeknd", "Imagine Dragons", "Alan Walker", "Billie Eilish", "Avicii", "עידן רייכל")).distinct().take(10)
    }

    val initialArtistPhotos: Map<String, String> = emptyMap()
    var artistPhotos by remember { mutableStateOf(initialArtistPhotos) }
    var openingMixId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(topUserArtists) {
        if (state.settings.offlineMode) return@LaunchedEffect
        val fetched = coroutineScope {
            topUserArtists.take(8).map { artist ->
                async {
                    val existing = state.likedTracks.firstOrNull { it.artist.contains(artist, true) }?.artworkUrl
                        ?: state.recentTracks.firstOrNull { it.artist.contains(artist, true) }?.artworkUrl
                    val photo = runCatching { vm.repo.fetchArtistPhotoUrl(artist) }.getOrDefault("")
                    artist to (photo.ifBlank { existing.orEmpty() })
                }
            }.awaitAll().toMap()
        }
        artistPhotos = fetched
    }

    fun photoFor(index: Int): String {
        val artist = topUserArtists.getOrNull(index % topUserArtists.size).orEmpty()
        return artistPhotos[artist]?.takeIf { it.isNotBlank() }
            ?: state.likedTracks.getOrNull(index)?.artworkUrl
            ?: state.recentTracks.getOrNull(index)?.artworkUrl
            ?: state.trendingSongs.getOrNull(index)?.artworkUrl
            ?: ""
    }

    fun artistsListLine(startIdx: Int): String {
        val picked = (0..2).mapNotNull { offset ->
            topUserArtists.getOrNull((startIdx + offset) % topUserArtists.size)
        }.distinct()
        return if (isEn) "${picked.joinToString(", ")} and more" else "${picked.joinToString(", ")} ועוד"
    }

    val discoverPl = state.homeMixPlaylists.firstOrNull { it.id == "home_discover" }
    val radarPl = state.homeMixPlaylists.firstOrNull { it.id == "home_radar" }
    val daily1Pl = state.homeMixPlaylists.firstOrNull { it.id == "home_daily_1" }
    val daily2Pl = state.homeMixPlaylists.firstOrNull { it.id == "home_daily_2" }
    val daily3Pl = state.homeMixPlaylists.firstOrNull { it.id == "home_daily_3" }

    val shelves = remember(topUserArtists, artistPhotos, state.homeMixPlaylists, isEn) {
        listOf(
            // 1. מיקסים לפי מצב הרוח (Mood Mixes)
            MadeForYouShelf(
                id = "mfy_mood",
                title = str.t("מיקסים לפי מצב הרוח", "Mood Mixes"),
                cards = listOf(
                    MadeForYouMixCard(
                        id = "mood_nostalgia",
                        title = str.t("מיקס נוסטלגיה", "Nostalgia Mix"),
                        subtitle = artistsListLine(0),
                        searchQuery = "${topUserArtists.getOrElse(0) { "Avicii" }} nostalgia throwback classic hits",
                        coverStyle = SpotifyMixCoverStyle.LOWER_BAR_MIX,
                        accentHex = 0xFFE5B887,
                        artworkUrl = photoFor(0)
                    ),
                    MadeForYouMixCard(
                        id = "mood_sad",
                        title = str.t("מיקס עצוב", "Sad Mix"),
                        subtitle = artistsListLine(1),
                        searchQuery = "${topUserArtists.getOrElse(1) { "Billie Eilish" }} emotional sad ballads",
                        coverStyle = SpotifyMixCoverStyle.LOWER_BAR_MIX,
                        accentHex = 0xFF9DB5D8,
                        artworkUrl = photoFor(1)
                    ),
                    MadeForYouMixCard(
                        id = "mood_chill",
                        title = str.t("מיקס רגוע", "Chill Mix"),
                        subtitle = artistsListLine(2),
                        searchQuery = "${topUserArtists.getOrElse(2) { "The Weeknd" }} chill acoustic calm",
                        coverStyle = SpotifyMixCoverStyle.LOWER_BAR_MIX,
                        accentHex = 0xFFEF6C57,
                        artworkUrl = photoFor(2)
                    ),
                    MadeForYouMixCard(
                        id = "mood_energy",
                        title = str.t("מיקס אנרגיה", "Upbeat Mix"),
                        subtitle = artistsListLine(3),
                        searchQuery = "${topUserArtists.getOrElse(3) { "Imagine Dragons" }} upbeat workout energy",
                        coverStyle = SpotifyMixCoverStyle.LOWER_BAR_MIX,
                        accentHex = 0xFFF2D04E,
                        artworkUrl = photoFor(3)
                    )
                )
            ),

            // 2. Your Niche Mixes (Bold Geometric Covers!)
            MadeForYouShelf(
                id = "mfy_niche",
                title = "Your Niche Mixes",
                cards = listOf(
                    MadeForYouMixCard(
                        id = "niche_soft_indie",
                        title = "Soft Indie Mix",
                        subtitle = str.t("מוזיקת Soft Indie בשבילכם • גם אינדי, אקוסטי ועוד", "Soft Indie music for you. Also try indie, soul..."),
                        searchQuery = "soft indie acoustic chill hits",
                        coverStyle = SpotifyMixCoverStyle.NICHE_GEOMETRIC,
                        accentHex = 0xFF3A4915,
                        secondaryHex = 0xFF779424
                    ),
                    MadeForYouMixCard(
                        id = "niche_2000s_pop",
                        title = "2000s Pop Mix",
                        subtitle = str.t("פופ משנות ה-2000 בשבילכם • גם פופ, דאנס ועוד", "2000s Pop music for you. Also try pop, dance..."),
                        searchQuery = "2000s pop classic hits",
                        coverStyle = SpotifyMixCoverStyle.NICHE_GEOMETRIC,
                        accentHex = 0xFF56124B,
                        secondaryHex = 0xFFC51B9E
                    ),
                    MadeForYouMixCard(
                        id = "niche_night_drive",
                        title = "Night Drive Mix",
                        subtitle = str.t("מוזיקה לנסיעת לילה • סינת'ווייב, אלקטרוני ועוד", "Night drive vibes for you. Synthwave, R&B..."),
                        searchQuery = "night drive synthwave electronic chill",
                        coverStyle = SpotifyMixCoverStyle.NICHE_GEOMETRIC,
                        accentHex = 0xFF5B250B,
                        secondaryHex = 0xFFD9641E
                    ),
                    MadeForYouMixCard(
                        id = "niche_israeli_chill",
                        title = str.t("ישראלי רגוע", "Israeli Chill Mix"),
                        subtitle = str.t("ישראלי שקט ואקוסטי שנבחר במיוחד בשבילכם", "Israeli acoustic & chill curated for you"),
                        searchQuery = "מוזיקה ישראלית שקטה אקוסטית",
                        coverStyle = SpotifyMixCoverStyle.NICHE_GEOMETRIC,
                        accentHex = 0xFF103E4F,
                        secondaryHex = 0xFF28A3C7
                    )
                )
            ),

            // 3. המיקסים היומיים שלכם (Daily Mix 01 / 02 / 03 / 04)
            MadeForYouShelf(
                id = "mfy_daily",
                title = str.t("המיקסים היומיים שלכם", "Your Daily Mixes"),
                cards = listOf(
                    MadeForYouMixCard(
                        id = "mfy_daily_1",
                        title = "Daily Mix 1",
                        subtitle = artistsListLine(0),
                        searchQuery = "${topUserArtists.getOrElse(0) { "The Weeknd" }} top hits",
                        coverStyle = SpotifyMixCoverStyle.DAILY_MIX,
                        accentHex = 0xFF28E0D4,
                        badgeNumber = "01",
                        artworkUrl = daily1Pl?.artistCoverUrl?.ifBlank { photoFor(0) } ?: photoFor(0),
                        presetTracks = daily1Pl?.tracks.orEmpty()
                    ),
                    MadeForYouMixCard(
                        id = "mfy_daily_2",
                        title = "Daily Mix 2",
                        subtitle = artistsListLine(2),
                        searchQuery = "${topUserArtists.getOrElse(2) { "Imagine Dragons" }} similar hits",
                        coverStyle = SpotifyMixCoverStyle.DAILY_MIX,
                        accentHex = 0xFFF4E434,
                        badgeNumber = "02",
                        artworkUrl = daily2Pl?.artistCoverUrl?.ifBlank { photoFor(2) } ?: photoFor(2),
                        presetTracks = daily2Pl?.tracks.orEmpty()
                    ),
                    MadeForYouMixCard(
                        id = "mfy_daily_3",
                        title = "Daily Mix 3",
                        subtitle = artistsListLine(4),
                        searchQuery = "${topUserArtists.getOrElse(4) { "Avicii" }} best hits",
                        coverStyle = SpotifyMixCoverStyle.DAILY_MIX,
                        accentHex = 0xFFFF5252,
                        badgeNumber = "03",
                        artworkUrl = daily3Pl?.artistCoverUrl?.ifBlank { photoFor(4) } ?: photoFor(4),
                        presetTracks = daily3Pl?.tracks.orEmpty()
                    ),
                    MadeForYouMixCard(
                        id = "mfy_daily_4",
                        title = "Daily Mix 4",
                        subtitle = artistsListLine(1),
                        searchQuery = "${topUserArtists.getOrElse(1) { "Alan Walker" }} electronic pop hits",
                        coverStyle = SpotifyMixCoverStyle.DAILY_MIX,
                        accentHex = 0xFFFF66B2,
                        badgeNumber = "04",
                        artworkUrl = photoFor(1)
                    )
                )
            ),

            // 4. גלו מוזיקה חדשה (Discover Weekly + Release Radar)
            MadeForYouShelf(
                id = "mfy_discover",
                title = str.t("גלו מוזיקה חדשה", "Discover New Music"),
                cards = listOf(
                    MadeForYouMixCard(
                        id = "mfy_release_radar",
                        title = "Release Radar",
                        subtitle = str.t("כל המוזיקה החדשה של האמנים שאתם עוקבים אחריהם...", "Catch all the latest music from artists you follow..."),
                        searchQuery = "new music releases 2026",
                        coverStyle = SpotifyMixCoverStyle.RELEASE_RADAR,
                        accentHex = 0xFF1942D8,
                        artworkUrl = radarPl?.artistCoverUrl?.ifBlank { photoFor(1) } ?: photoFor(1),
                        presetTracks = radarPl?.tracks.orEmpty()
                    ),
                    MadeForYouMixCard(
                        id = "mfy_discover_weekly",
                        title = "Discover Weekly",
                        subtitle = str.t("קיצור הדרך שלכם לאוצרות חבויים, לטראקים פחות מוכרים...", "Your weekly mixtape of fresh music & hidden gems..."),
                        searchQuery = "${topUserArtists.firstOrNull() ?: "indie"} discovery similar tracks",
                        coverStyle = SpotifyMixCoverStyle.DISCOVER_WEEKLY,
                        accentHex = 0xFF8B3DFF,
                        artworkUrl = discoverPl?.coverUrl.orEmpty(),
                        presetTracks = discoverPl?.tracks.orEmpty()
                    )
                )
            ),

            // 5. מיקסים של ז'אנרים לטעמכם
            MadeForYouShelf(
                id = "mfy_genres",
                title = str.t("מיקסים של ז'אנרים לטעמכם", "Your Genre Mixes"),
                cards = listOf(
                    MadeForYouMixCard(
                        id = "genre_pop",
                        title = str.t("מיקס פופ", "Pop Mix"),
                        subtitle = artistsListLine(0),
                        searchQuery = "top pop hits 2025 2026",
                        coverStyle = SpotifyMixCoverStyle.LOWER_BAR_MIX,
                        accentHex = 0xFFE6C8F4,
                        artworkUrl = photoFor(0)
                    ),
                    MadeForYouMixCard(
                        id = "genre_soft_pop",
                        title = str.t("מיקס של פופ רך", "Soft Pop Mix"),
                        subtitle = artistsListLine(1),
                        searchQuery = "soft pop acoustic hits",
                        coverStyle = SpotifyMixCoverStyle.LOWER_BAR_MIX,
                        accentHex = 0xFFED5542,
                        artworkUrl = photoFor(1)
                    ),
                    MadeForYouMixCard(
                        id = "genre_rock",
                        title = str.t("מיקס רוק", "Rock Mix"),
                        subtitle = artistsListLine(2),
                        searchQuery = "modern rock alternative classics",
                        coverStyle = SpotifyMixCoverStyle.LOWER_BAR_MIX,
                        accentHex = 0xFFC5B4E3,
                        artworkUrl = photoFor(2)
                    ),
                    MadeForYouMixCard(
                        id = "genre_hiphop",
                        title = str.t("מיקס היפ-הופ", "Hip-Hop Mix"),
                        subtitle = artistsListLine(3),
                        searchQuery = "hip hop rap hits",
                        coverStyle = SpotifyMixCoverStyle.LOWER_BAR_MIX,
                        accentHex = 0xFFE6E64C,
                        artworkUrl = photoFor(3)
                    )
                )
            ),

            // 6. מיקסים של אמנים לטעמכם (Artist Mixes)
            MadeForYouShelf(
                id = "mfy_artists",
                title = str.t("מיקסים של אמנים לטעמכם", "Artist Mixes For You"),
                cards = topUserArtists.take(6).mapIndexed { idx, artist ->
                    val colors = listOf(0xFFEBD9D3, 0xFFE8CEF2, 0xFFB8E2DC, 0xFFF3D19C, 0xFFC6D8F2, 0xFFF4B9C8)
                    MadeForYouMixCard(
                        id = "art_mix_$idx",
                        title = if (isEn) "$artist Mix" else "מיקס $artist",
                        subtitle = artistsListLine(idx + 1),
                        searchQuery = "$artist similar artists radio hits",
                        coverStyle = SpotifyMixCoverStyle.LOWER_BAR_MIX,
                        accentHex = colors[idx % colors.size],
                        artworkUrl = photoFor(idx)
                    )
                }
            ),

            // 7. מיקסים של עשורים לטעמכם (Decade Mixes)
            MadeForYouShelf(
                id = "mfy_decades",
                title = str.t("מיקסים של עשורים לטעמכם", "Decade Mixes For You"),
                cards = listOf(
                    MadeForYouMixCard(
                        id = "dec_2010s",
                        title = str.t("מיקס 2010-2019", "2010s Mix"),
                        subtitle = artistsListLine(0),
                        searchQuery = "best 2010s pop rock hits",
                        coverStyle = SpotifyMixCoverStyle.DECADE_MIX,
                        accentHex = 0xFF9FB89E,
                        artworkUrl = photoFor(0)
                    ),
                    MadeForYouMixCard(
                        id = "dec_21c",
                        title = str.t("מיקס של המאה ה-21", "2000s & 2020s Mix"),
                        subtitle = artistsListLine(2),
                        searchQuery = "biggest hits 2000s 2010s 2020s",
                        coverStyle = SpotifyMixCoverStyle.DECADE_MIX,
                        accentHex = 0xFFC2C944,
                        artworkUrl = photoFor(2)
                    ),
                    MadeForYouMixCard(
                        id = "dec_2000s",
                        title = str.t("מיקס שנות ה-2000", "2000s Mix"),
                        subtitle = artistsListLine(3),
                        searchQuery = "2000s hits nostalgia",
                        coverStyle = SpotifyMixCoverStyle.DECADE_MIX,
                        accentHex = 0xFF8FB4E8,
                        artworkUrl = photoFor(3)
                    ),
                    MadeForYouMixCard(
                        id = "dec_90s",
                        title = str.t("מיקס שנות ה-90", "90s Mix"),
                        subtitle = artistsListLine(4),
                        searchQuery = "90s classic hits rock pop",
                        coverStyle = SpotifyMixCoverStyle.DECADE_MIX,
                        accentHex = 0xFFE39E7D,
                        artworkUrl = photoFor(4)
                    )
                )
            )
        )
    }

    fun openMixCard(card: MadeForYouMixCard) {
        if (card.presetTracks.isNotEmpty()) {
            vm.openPlaylist(
                Playlist(
                    id = card.id,
                    name = card.title,
                    creator = "OmniBeat • Made For You",
                    description = card.subtitle,
                    coverUrl = card.artworkUrl.ifBlank { card.presetTracks.first().artworkUrl },
                    customCoverBgHex = card.accentHex,
                    artistCoverUrl = card.artworkUrl,
                    tracks = card.presetTracks,
                    isRemote = true,
                    aiSeedPrompt = card.searchQuery,
                    aiStyleTag = card.coverStyle.name
                )
            )
            return
        }
        if (state.settings.offlineMode) {
            vm.notifyStatus(str.t("מצב אופליין פעיל — פתיחת מיקס דורשת אינטרנט", "Offline Mode ON — opening mix requires internet"))
            return
        }
        openingMixId = card.id
        scope.launch {
            val found = runCatching { vm.repo.searchTracks(card.searchQuery, state.settings, maxResults = 25) }
                .getOrDefault(emptyList())
            openingMixId = null
            if (found.isEmpty()) {
                vm.notifyStatus(str.t("לא נמצאו שירים למיקס זה כרגע", "No tracks found for this mix right now"))
                return@launch
            }
            vm.openPlaylist(
                Playlist(
                    id = card.id,
                    name = card.title,
                    creator = "OmniBeat • Made For You",
                    description = card.subtitle,
                    coverUrl = card.artworkUrl.ifBlank { found.first().artworkUrl },
                    customCoverBgHex = card.accentHex,
                    artistCoverUrl = card.artworkUrl,
                    tracks = found,
                    isRemote = true,
                    aiSeedPrompt = card.searchQuery,
                    aiStyleTag = card.coverStyle.name
                )
            )
        }
    }

    val lg = LocalLiquidGlass.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(lgCanvasBg())
    ) {
        LiquidGlassAmbientBackdrop()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(if (lg.isActive) Color.Transparent else SpotifyBlack)
    ) {
        // Spotify-style Top Bar: Back arrow, Centered "במיוחד בשבילכם", Share button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (lg.isActive) Color.Transparent else SpotifyBlack)
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (lg.isActive) {
                LiquidGlassCircleButton(
                    icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                    contentDescription = str.back,
                    onClick = { vm.closeCategoryHub() }
                )
            } else {
                IconButton(onClick = { vm.closeCategoryHub() }) {
                    Icon(
                        if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                        contentDescription = str.back,
                        tint = SpotifyWhite
                    )
                }
            }
            Text(
                text = str.t("במיוחד בשבילכם", "Made For You"),
                color = SpotifyWhite,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1
            )
            if (lg.isActive) {
                LiquidGlassCircleButton(
                    icon = Icons.Rounded.Share,
                    contentDescription = "Share",
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "OmniBeat • ${str.t("במיוחד בשבילכם", "Made For You")}")
                        }
                        runCatching { context.startActivity(Intent.createChooser(shareIntent, str.t("שתף", "Share"))) }
                    }
                )
            } else {
                IconButton(
                    onClick = {
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "OmniBeat • ${str.t("במיוחד בשבילכם", "Made For You")}")
                        }
                        runCatching { context.startActivity(Intent.createChooser(shareIntent, str.t("שתף", "Share"))) }
                    }
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = "Share", tint = SpotifyWhite)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 180.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Spotify-Exact "תפור עליכם" (חוזר חלילה + בשידור חוזר) + "במיוחד בשבילנו" (יצירת Blend)
            item(key = "mfy_uniquely_yours_and_blend") {
                MadeForYouUniquelyYoursSection(state = state, vm = vm)
            }

            items(shelves, key = { it.id }) { shelf ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = shelf.title,
                        color = SpotifyWhite,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(shelf.cards, key = { it.id }) { card ->
                            val isOpening = openingMixId == card.id
                            Column(
                                modifier = Modifier
                                    .width(156.dp)
                                    .lgPress(cornerRadius = if (lg.isActive) 14.dp else 8.dp) { openMixCard(card) }
                            ) {
                                Box(modifier = Modifier.size(156.dp)) {
                                    SpotifyMixCoverArt(
                                        title = card.title,
                                        artworkUrl = card.artworkUrl,
                                        style = card.coverStyle,
                                        accentColor = Color(0xFF000000L or (card.accentHex and 0x00FFFFFFL)),
                                        secondaryColor = Color(0xFF000000L or (card.secondaryHex and 0x00FFFFFFL)),
                                        badgeNumber = card.badgeNumber,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (isOpening) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.Black.copy(alpha = 0.55f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 9.dp)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = card.subtitle,
                                    color = SpotifySubtle,
                                    fontSize = 12.5.sp,
                                    lineHeight = 16.sp,
                                    maxLines = 2,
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
}
