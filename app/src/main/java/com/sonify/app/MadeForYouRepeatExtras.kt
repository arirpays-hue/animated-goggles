package com.sonify.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val RepeatNavyBg = Color(0xFF282E80)
private val RepeatNavyDark = Color(0xFF1E2366)
private val RepeatPinkAccent = Color(0xFFF22E97)
private val BlendMintLight = omniBeatGlassSafeColor(Color(0xFF9DD5A3))
private val BlendMintDeep = omniBeatGlassSafeColor(Color(0xFF66BA72))

/**
 * Builds the Spotify-style "חוזר חלילה" (On Repeat) playlist from most-played & recent tracks.
 */
fun buildSpotifyOnRepeatPlaylist(state: UiState): Playlist {
    val isEn = state.strings.isEn
    val pool = (state.recentTracks + state.likedTracks + state.trendingSongs)
        .filter { !it.isPodcastOrAudiobook }
        .distinctBy { it.id }
        .let { list ->
            if (state.settings.offlineMode) list.filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
            else list
        }
    val ranked = pool
        .sortedWith(
            compareByDescending<Track> { state.stats.trackPlayCounts[it.id] ?: 0 }
                .thenByDescending { t -> state.recentTracks.indexOfFirst { it.id == t.id }.let { if (it >= 0) 100 - it else 0 } }
        )
        .take(30)

    return Playlist(
        id = "on_repeat",
        name = if (isEn) "On Repeat" else "חוזר חלילה",
        creator = "OmniBeat • Made For You",
        description = if (isEn) "Songs you love right now" else "שירים שאהובים עליכם עכשיו",
        coverUrl = ranked.firstOrNull()?.artworkUrl.orEmpty(),
        customCoverBgHex = 0xFF282E80,
        tracks = ranked,
        isRemote = true,
        aiStyleTag = "REPEAT"
    )
}

/**
 * Builds the Spotify-style "בשידור חוזר" (Repeat Rewind) playlist from older favorites & throwbacks.
 */
fun buildSpotifyRepeatRewindPlaylist(state: UiState): Playlist {
    val isEn = state.strings.isEn
    val recentTopIds = state.recentTracks.take(8).map { it.id }.toSet()
    val olderLiked = state.likedTracks
        .filter { !it.isPodcastOrAudiobook }
        .reversed()
        .filterNot { it.id in recentTopIds }
    val olderRecent = state.recentTracks
        .filter { !it.isPodcastOrAudiobook }
        .drop(8)
        .reversed()
    val fallbackPool = (state.likedTracks.reversed() + state.recentTracks.reversed() + state.playlists.flatMap { it.tracks })
        .filter { !it.isPodcastOrAudiobook }

    val combined = (olderLiked + olderRecent + fallbackPool)
        .distinctBy { it.id }
        .let { list ->
            if (state.settings.offlineMode) list.filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
            else list
        }
        .take(30)

    return Playlist(
        id = "repeat_rewind",
        name = if (isEn) "Repeat Rewind" else "בשידור חוזר",
        creator = "OmniBeat • Made For You",
        description = if (isEn) "Your past favorites" else "מועדפים מהעבר",
        coverUrl = combined.firstOrNull()?.artworkUrl.orEmpty(),
        customCoverBgHex = 0xFF282E80,
        tracks = combined,
        isRemote = true,
        aiStyleTag = "REWIND"
    )
}

/**
 * Spotify-exact "תפור עליכם" (Uniquely Yours) + "במיוחד בשבילנו" (Made For Us) shelves
 * designed to drop directly into the top of MadeForYouScreen.
 */
@Composable
fun MadeForYouUniquelyYoursSection(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val str = state.strings
    val isEn = str.isEn
    val lg = LocalLiquidGlass.current
    val cardCorner = if (lg.isActive) 14.dp else 8.dp
    val onRepeatPl = remember(state.recentTracks, state.likedTracks, state.stats.trackPlayCounts, state.settings.offlineMode, isEn) {
        buildSpotifyOnRepeatPlaylist(state)
    }
    val rewindPl = remember(state.recentTracks, state.likedTracks, state.playlists, state.settings.offlineMode, isEn) {
        buildSpotifyRepeatRewindPlaylist(state)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Section 1: "תפור עליכם" (Uniquely Yours)
        Text(
            text = str.t("תפור עליכם", "Uniquely Yours"),
            color = SpotifyWhite,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        )
        Spacer(Modifier.height(6.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Card 1: "חוזר חלילה" (On Repeat)
            item(key = "mfy_on_repeat") {
                Column(
                    modifier = Modifier
                        .width(154.dp)
                        .lgPress(cornerRadius = cardCorner, pressedScale = 0.96f) {
                            vm.openPlaylist(onRepeatPl)
                        }
                ) {
                    OnRepeatSpotifyArtwork(
                        title = onRepeatPl.name,
                        modifier = Modifier.size(154.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = str.t("שירים שאהובים עליכם עכשיו", "Songs you love right now"),
                        color = SpotifySubtle,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Card 2: "בשידור חוזר" (Repeat Rewind)
            item(key = "mfy_repeat_rewind") {
                Column(
                    modifier = Modifier
                        .width(154.dp)
                        .lgPress(cornerRadius = cardCorner, pressedScale = 0.96f) {
                            vm.openPlaylist(rewindPl)
                        }
                ) {
                    RepeatRewindSpotifyArtwork(
                        title = rewindPl.name,
                        modifier = Modifier.size(154.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = str.t("מועדפים מהעבר", "Your past favorites"),
                        color = SpotifySubtle,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))

        // Section 2: "במיוחד בשבילנו" (Made For Us) — Blend Card
        Text(
            text = str.t("במיוחד בשבילנו", "Made For Us"),
            color = SpotifyWhite,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        Spacer(Modifier.height(8.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "mfy_create_blend") {
                Column(
                    modifier = Modifier
                        .width(154.dp)
                        .lgPress(cornerRadius = cardCorner, pressedScale = 0.96f) {
                            vm.setShowCreateSheet(true)
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .size(154.dp)
                            .clip(RoundedCornerShape(cardCorner))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(BlendMintLight, BlendMintDeep)
                                )
                            )
                            .then(if (lg.isActive) Modifier.liquidGlassTopBevel(cardCorner) else Modifier),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Create Blend",
                            tint = Color.White,
                            modifier = Modifier.size(56.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = str.t("יצירת Blend", "Create a Blend"),
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = str.t("פלייליסט בשבילך ובשביל חבר", "A playlist for you and a friend"),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Also list any existing user Blend playlists right beside Create Blend
            val userBlends = state.playlists.filter { it.isBlend }
            items(userBlends.size, key = { idx -> "mfy_blend_${userBlends[idx].id}" }) { idx ->
                val blendPl = userBlends[idx]
                Column(
                    modifier = Modifier
                        .width(154.dp)
                        .lgPress(cornerRadius = cardCorner, pressedScale = 0.96f) { vm.openPlaylist(blendPl) }
                ) {
                    EnhancedPlaylistCoverArt(
                        playlist = blendPl,
                        useAiCovers = state.settings.aiUniqueCovers,
                        modifier = Modifier.size(154.dp),
                        coverRefreshKey = state.coverRefreshKey,
                        settings = state.settings
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = blendPl.name,
                        color = SpotifyWhite,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = blendPl.description.ifBlank { "${blendPl.blendMatchPercent}%" },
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

/**
 * Custom vector artwork for "חוזר חלילה" (On Repeat):
 * Deep royal navy square + bold hot-pink overlapping double loop + corner badge + bottom label.
 */
@Composable
fun OnRepeatSpotifyArtwork(
    title: String,
    modifier: Modifier = Modifier
) {
    val lg = LocalLiquidGlass.current
    val corner = if (lg.isActive) 14.dp else 8.dp
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    colors = listOf(RepeatNavyBg, RepeatNavyDark)
                )
            )
            .then(if (lg.isActive) Modifier.liquidGlassTopBevel(corner) else Modifier)
    ) {
        // Small crisp brand badge in top-end corner
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.GraphicEq, null, tint = RepeatNavyDark, modifier = Modifier.size(11.dp))
        }

        // Bold pink double-ring infinity ribbon
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 18.dp, bottom = 36.dp, start = 18.dp, end = 18.dp)
        ) {
            val strokeW = size.minDimension * 0.19f
            val r = size.minDimension * 0.27f
            val centerY = size.height * 0.50f
            val leftCenter = Offset(size.width * 0.34f, centerY - r * 0.24f)
            val rightCenter = Offset(size.width * 0.66f, centerY + r * 0.22f)

            drawCircle(
                color = RepeatPinkAccent,
                radius = r,
                center = leftCenter,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
            // Subtle shadow gap where the second loop crosses over
            drawArc(
                color = RepeatNavyBg,
                startAngle = 155f,
                sweepAngle = 55f,
                useCenter = false,
                topLeft = Offset(rightCenter.x - r, rightCenter.y - r),
                size = Size(r * 2f, r * 2f),
                style = Stroke(width = strokeW * 1.38f, cap = StrokeCap.Butt)
            )
            drawCircle(
                color = RepeatPinkAccent,
                radius = r,
                center = rightCenter,
                style = Stroke(width = strokeW, cap = StrokeCap.Round)
            )
        }

        Text(
            text = title,
            color = Color.White,
            fontWeight = FontWeight.Black,
            fontSize = 14.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}

/**
 * Custom vector artwork for "בשידור חוזר" (Repeat Rewind):
 * Deep royal navy square + bold hot-pink interlocking reverse arrows + corner badge + bottom label.
 */
@Composable
fun RepeatRewindSpotifyArtwork(
    title: String,
    modifier: Modifier = Modifier
) {
    val lg = LocalLiquidGlass.current
    val corner = if (lg.isActive) 14.dp else 8.dp
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(corner))
            .background(
                Brush.linearGradient(
                    colors = listOf(RepeatNavyBg, RepeatNavyDark)
                )
            )
            .then(if (lg.isActive) Modifier.liquidGlassTopBevel(corner) else Modifier)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(16.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.GraphicEq, null, tint = RepeatNavyDark, modifier = Modifier.size(11.dp))
        }

        // Bold pink interlocking rewind arrows
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 20.dp, bottom = 38.dp, start = 16.dp, end = 16.dp)
        ) {
            val w = size.width
            val h = size.height
            val strokeW = size.minDimension * 0.165f
            val stroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            val cornerR = h * 0.24f

            // Top-right curved arrow sweeping left
            val topPath = Path().apply {
                moveTo(w * 0.62f, h * 0.22f)
                lineTo(w * 0.28f, h * 0.22f)
                arcTo(
                    rect = Rect(w * 0.10f, h * 0.22f, w * 0.10f + cornerR * 2f, h * 0.22f + cornerR * 2f),
                    startAngleDegrees = 270f,
                    sweepAngleDegrees = -180f,
                    forceMoveTo = false
                )
                lineTo(w * 0.44f, h * 0.22f + cornerR * 2f)
            }
            drawPath(topPath, color = RepeatPinkAccent, style = stroke)

            // Arrowhead on top-left pointing left
            val topHead = Path().apply {
                moveTo(w * 0.56f, h * 0.08f)
                lineTo(w * 0.36f, h * 0.22f)
                lineTo(w * 0.56f, h * 0.36f)
            }
            drawPath(topHead, color = RepeatPinkAccent, style = stroke)

            // Bottom-left curved arrow sweeping right & down
            val bottomPath = Path().apply {
                moveTo(w * 0.38f, h * 0.78f)
                lineTo(w * 0.72f, h * 0.78f)
                arcTo(
                    rect = Rect(w * 0.90f - cornerR * 2f, h * 0.78f - cornerR * 2f, w * 0.90f, h * 0.78f),
                    startAngleDegrees = 90f,
                    sweepAngleDegrees = -180f,
                    forceMoveTo = false
                )
                lineTo(w * 0.56f, h * 0.78f - cornerR * 2f)
            }
            drawPath(bottomPath, color = RepeatPinkAccent, style = stroke)

            // Arrowhead on bottom-right pointing left-down
            val bottomHead = Path().apply {
                moveTo(w * 0.60f, h * 0.64f)
                lineTo(w * 0.42f, h * 0.78f)
                lineTo(w * 0.60f, h * 0.92f)
            }
            drawPath(bottomHead, color = RepeatPinkAccent, style = stroke)
        }

        Text(
            text = title,
            color = Color.White,
            fontWeight = FontWeight.Black,
            fontSize = 14.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        )
    }
}
