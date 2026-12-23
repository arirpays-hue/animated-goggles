package com.sonify.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class CategoryBackdropMotif {
    CONCENTRIC_RINGS,
    DIAGONAL_RIBBONS,
    WAVE_BARS,
    STARBURST_RAYS,
    VINYL_GROOVES,
    PIXEL_GRID,
    ORBIT_ARCS,
    TRIANGLE_SHARDS,
    RADAR_PULSE,
    FLOATING_ORBS,
    SOUND_CURVE,
    DIAMOND_MESH,
    HALFTONE_ARC,
    HORIZON_LINES
}

data class CategoryVisualTheme(
    val gradientStart: Color,
    val gradientMid: Color,
    val gradientEnd: Color,
    val emblemTint: Color,
    val tileBackdrop: Color,
    val icon: ImageVector,
    val motif: CategoryBackdropMotif,
    val rotationDeg: Float = 16f
)

/**
 * Dedicated Per-Category Visual Design Registry:
 * Gives EVERY ONE of the 42+ categories (plus user-created AI categories) its own unique
 * color gradient, geometric backdrop motif, and crisp custom vector icon — zero duplicate cards!
 */
object CategoryDesignRegistry {

    val customIconChoices: List<Pair<String, ImageVector>> = listOf(
        "music" to Icons.Rounded.MusicNote,
        "sparkles" to Icons.Rounded.AutoAwesome,
        "bolt" to Icons.Rounded.Bolt,
        "headphones" to Icons.Rounded.Headphones,
        "flame" to Icons.Rounded.LocalFireDepartment,
        "night" to Icons.Rounded.NightsStay,
        "gym" to Icons.Rounded.FitnessCenter,
        "gaming" to Icons.Rounded.SportsEsports,
        "car" to Icons.Rounded.DirectionsCar,
        "heart" to Icons.Rounded.Favorite,
        "movie" to Icons.Rounded.Movie,
        "book" to Icons.Rounded.MenuBook,
        "mic" to Icons.Rounded.Podcasts,
        "globe" to Icons.Rounded.Public,
        "coffee" to Icons.Rounded.LocalCafe,
        "brain" to Icons.Rounded.Psychology,
        "star" to Icons.Rounded.Star,
        "rocket" to Icons.Rounded.RocketLaunch
    )

    fun iconForKey(key: String?): ImageVector =
        customIconChoices.firstOrNull { it.first.equals(key, true) }?.second ?: Icons.Rounded.AutoAwesome

    fun motifForIndex(index: Int): CategoryBackdropMotif {
        val all = CategoryBackdropMotif.entries
        return all[index.coerceAtLeast(0) % all.size]
    }

    fun themeFor(
        category: BrowseCategory,
        customIconKey: String? = null
    ): CategoryVisualTheme {
        val k = category.titleEn.lowercase().trim()
        val base = Color(0xFF000000L or (category.colorHex and 0x00FFFFFFL))

        if (!customIconKey.isNullOrBlank()) {
            val hash = (category.titleEn + category.title).hashCode().let { if (it < 0) -it else it }
            return CategoryVisualTheme(
                gradientStart = base,
                gradientMid = blendDark(base, 0.42f),
                gradientEnd = Color(0xFF101216),
                emblemTint = lighten(base, 0.58f),
                tileBackdrop = Color.Black.copy(alpha = 0.28f),
                icon = iconForKey(customIconKey),
                motif = motifForIndex(hash),
                rotationDeg = 12f + (hash % 14)
            )
        }

        return when {
            // --- Content & Discovery (12 unique designs) ---
            k == "music" -> CategoryVisualTheme(
                Color(0xFFE8115B), Color(0xFF8B0A3B), Color(0xFF210712),
                Color(0xFFFFB3CE), Color(0x44000000), Icons.Rounded.MusicNote,
                CategoryBackdropMotif.WAVE_BARS, 14f
            )
            k == "podcasts" -> CategoryVisualTheme(
                omniBeatGlassSafeColor(Color(0xFF007A5E)), omniBeatGlassSafeColor(Color(0xFF004A39)), omniBeatGlassSafeColor(Color(0xFF061B16)),
                omniBeatGlassSafeColor(Color(0xFF6FFFE0)), Color(0x44000000), Icons.Rounded.Podcasts,
                CategoryBackdropMotif.RADAR_PULSE, 18f
            )
            k.contains("live events") -> CategoryVisualTheme(
                Color(0xFF8D48C9), Color(0xFF4A1B7A), Color(0xFF150924),
                Color(0xFFE2B8FF), Color(0x44000000), Icons.Rounded.ConfirmationNumber,
                CategoryBackdropMotif.STARBURST_RAYS, 16f
            )
            k.contains("audiobooks") -> CategoryVisualTheme(
                Color(0xFF1E448A), Color(0xFF112654), Color(0xFF070F24),
                Color(0xFF9AC4FF), Color(0x44000000), Icons.Rounded.MenuBook,
                CategoryBackdropMotif.HORIZON_LINES, 12f
            )
            k.contains("made for you") -> CategoryVisualTheme(
                omniBeatGlassSafeColor(Color(0xFF1DB954)), Color(0xFF1E3264), Color(0xFF0E162B),
                omniBeatGlassSafeColor(Color(0xFFB5FFCF)), Color(0x44000000), Icons.Rounded.AutoAwesome,
                CategoryBackdropMotif.ORBIT_ARCS, 20f
            )
            k.contains("what's new") -> CategoryVisualTheme(
                omniBeatGlassSafeColor(Color(0xFF5D8F19)), omniBeatGlassSafeColor(Color(0xFF33520C)), omniBeatGlassSafeColor(Color(0xFF121E05)),
                omniBeatGlassSafeColor(Color(0xFFD6FF8C)), Color(0x44000000), Icons.Rounded.NewReleases,
                CategoryBackdropMotif.STARBURST_RAYS, 15f
            )
            k.contains("upcoming") -> CategoryVisualTheme(
                omniBeatGlassSafeColor(Color(0xFF0F7C6C)), Color(0xFF16434E), Color(0xFF091B21),
                omniBeatGlassSafeColor(Color(0xFF7CF7E4)), Color(0x44000000), Icons.Rounded.EventAvailable,
                CategoryBackdropMotif.DIAGONAL_RIBBONS, 14f
            )
            k.contains("charts") -> CategoryVisualTheme(
                Color(0xFF7F52C9), Color(0xFF43267C), Color(0xFF160B2B),
                Color(0xFFD5BDFF), Color(0x44000000), Icons.Rounded.Leaderboard,
                CategoryBackdropMotif.WAVE_BARS, 10f
            )
            k.contains("comedy") -> CategoryVisualTheme(
                Color(0xFFC22B9B), Color(0xFF6B1355), Color(0xFF21071B),
                Color(0xFFFFB0EB), Color(0x44000000), Icons.Rounded.TheaterComedy,
                CategoryBackdropMotif.FLOATING_ORBS, 18f
            )
            k.contains("documentary") -> CategoryVisualTheme(
                Color(0xFF8C5332), Color(0xFF4D2B18), Color(0xFF1A0E07),
                Color(0xFFFFCBA8), Color(0x44000000), Icons.Rounded.MovieFilter,
                CategoryBackdropMotif.HALFTONE_ARC, 13f
            )
            k.contains("educational") -> CategoryVisualTheme(
                Color(0xFF2B7D96), Color(0xFF164959), Color(0xFF081B21),
                Color(0xFF9EE8FF), Color(0x44000000), Icons.Rounded.School,
                CategoryBackdropMotif.DIAMOND_MESH, 15f
            )
            k.contains("israeli") -> CategoryVisualTheme(
                Color(0xFF0D73EC), Color(0xFF09408A), Color(0xFF041633),
                Color(0xFFB8DCFF), Color(0x44000000), Icons.Rounded.Star,
                CategoryBackdropMotif.DIAMOND_MESH, 18f
            )

            // --- Genres (17 completely distinct designs) ---
            k == "pop" -> CategoryVisualTheme(
                Color(0xFF2D9CDB), Color(0xFF1B5B87), Color(0xFF0B2233),
                Color(0xFFAEECFF), Color(0x44000000), Icons.Rounded.Headphones,
                CategoryBackdropMotif.FLOATING_ORBS, 16f
            )
            k.contains("hip-hop") -> CategoryVisualTheme(
                Color(0xFFD96B27), Color(0xFF7A360D), Color(0xFF241004),
                Color(0xFFFFCFA8), Color(0x44000000), Icons.Rounded.GraphicEq,
                CategoryBackdropMotif.DIAGONAL_RIBBONS, 20f
            )
            k == "rock" -> CategoryVisualTheme(
                omniBeatGlassSafeColor(Color(0xFF0F7A54)), omniBeatGlassSafeColor(Color(0xFF08422D)), omniBeatGlassSafeColor(Color(0xFF041911)),
                omniBeatGlassSafeColor(Color(0xFF80FFD0)), Color(0x44000000), Icons.Rounded.Bolt,
                CategoryBackdropMotif.TRIANGLE_SHARDS, 18f
            )
            k.contains("latin") -> CategoryVisualTheme(
                Color(0xFFE63946), Color(0xFF8C1B25), Color(0xFF26070A),
                Color(0xFFFFB5BC), Color(0x44000000), Icons.Rounded.LocalFireDepartment,
                CategoryBackdropMotif.SOUND_CURVE, 14f
            )
            k.contains("dance") || k.contains("electronic") -> CategoryVisualTheme(
                Color(0xFF1E5DF5), Color(0xFF3E1899), Color(0xFF0E0729),
                Color(0xFF8CF0FF), Color(0x44000000), Icons.Rounded.Equalizer,
                CategoryBackdropMotif.PIXEL_GRID, 12f
            )
            k == "r&b" -> CategoryVisualTheme(
                Color(0xFFDC148C), Color(0xFF700A49), Color(0xFF210416),
                Color(0xFFFFACE0), Color(0x44000000), Icons.Rounded.Nightlife,
                CategoryBackdropMotif.ORBIT_ARCS, 17f
            )
            k.contains("indie") -> CategoryVisualTheme(
                omniBeatGlassSafeColor(Color(0xFF6B9412)), omniBeatGlassSafeColor(Color(0xFF3B5407)), omniBeatGlassSafeColor(Color(0xFF141E02)),
                omniBeatGlassSafeColor(Color(0xFFDFFF8F)), Color(0x44000000), Icons.Rounded.Album,
                CategoryBackdropMotif.VINYL_GROOVES, 15f
            )
            k.contains("country") -> CategoryVisualTheme(
                Color(0xFFD84E0A), Color(0xFF7A2804), Color(0xFF240B02),
                Color(0xFFFFC599), Color(0x44000000), Icons.Rounded.Landscape,
                CategoryBackdropMotif.HORIZON_LINES, 14f
            )
            k.contains("metal") -> CategoryVisualTheme(
                Color(0xFF4A5866), Color(0xFF252D36), Color(0xFF0C0F12),
                Color(0xFFFF5E5E), Color(0x44000000), Icons.Rounded.Whatshot,
                CategoryBackdropMotif.TRIANGLE_SHARDS, 22f
            )
            k.contains("jazz") -> CategoryVisualTheme(
                Color(0xFF3A738C), Color(0xFF1E4052), Color(0xFF0A171F),
                Color(0xFFFFD885), Color(0x44000000), Icons.Rounded.QueueMusic,
                CategoryBackdropMotif.VINYL_GROOVES, 16f
            )
            k.contains("classical") -> CategoryVisualTheme(
                Color(0xFF8F5A38), Color(0xFF4D2F1C), Color(0xFF1C1009),
                Color(0xFFFFE0BA), Color(0x44000000), Icons.Rounded.Piano,
                CategoryBackdropMotif.CONCENTRIC_RINGS, 10f
            )
            k.contains("folk") || k.contains("acoustic") -> CategoryVisualTheme(
                Color(0xFFC26D19), Color(0xFF6E3B0A), Color(0xFF241303),
                Color(0xFFFFDEAE), Color(0x44000000), Icons.Rounded.Park,
                CategoryBackdropMotif.SOUND_CURVE, 13f
            )
            k.contains("soul") -> CategoryVisualTheme(
                Color(0xFFB81F6E), Color(0xFF63103C), Color(0xFF210514),
                Color(0xFFFFB5DA), Color(0x44000000), Icons.Rounded.RecordVoiceOver,
                CategoryBackdropMotif.RADAR_PULSE, 18f
            )
            k.contains("blues") -> CategoryVisualTheme(
                Color(0xFF1E3E8A), Color(0xFF10224F), Color(0xFF060D21),
                Color(0xFF9AC2FF), Color(0x44000000), Icons.Rounded.AudioFile,
                CategoryBackdropMotif.HALFTONE_ARC, 15f
            )
            k.contains("reggae") -> CategoryVisualTheme(
                omniBeatGlassSafeColor(Color(0xFF128046)), Color(0xFF7D6B09), Color(0xFF1A1503),
                Color(0xFFFFEB75), Color(0x44000000), Icons.Rounded.WbSunny,
                CategoryBackdropMotif.DIAGONAL_RIBBONS, 16f
            )
            k.contains("k-pop") -> CategoryVisualTheme(
                Color(0xFFFF2E7A), Color(0xFF87178F), Color(0xFF210626),
                Color(0xFFFFC7E5), Color(0x44000000), Icons.Rounded.Stars,
                CategoryBackdropMotif.STARBURST_RAYS, 19f
            )
            k.contains("afrobeats") -> CategoryVisualTheme(
                Color(0xFFB52D9C), Color(0xFF6B1838), Color(0xFF210711),
                Color(0xFFFFC46B), Color(0x44000000), Icons.Rounded.SurroundSound,
                CategoryBackdropMotif.CONCENTRIC_RINGS, 17f
            )

            // --- Mood & Activity (13 completely distinct designs) ---
            k.contains("workout") -> CategoryVisualTheme(
                Color(0xFF9E1B3B), Color(0xFF520C1F), Color(0xFF1C040B),
                Color(0xFFFF9DB4), Color(0x44000000), Icons.Rounded.FitnessCenter,
                CategoryBackdropMotif.DIAGONAL_RIBBONS, 20f
            )
            k.contains("gaming") -> CategoryVisualTheme(
                omniBeatGlassSafeColor(Color(0xFF6BA600)), omniBeatGlassSafeColor(Color(0xFF254708)), omniBeatGlassSafeColor(Color(0xFF0D1A04)),
                Color(0xFFD6FF47), Color(0x44000000), Icons.Rounded.SportsEsports,
                CategoryBackdropMotif.PIXEL_GRID, 15f
            )
            k.contains("anime") -> CategoryVisualTheme(
                Color(0xFFE91429), Color(0xFF7D0917), Color(0xFF210307),
                Color(0xFFFFB0B8), Color(0x44000000), Icons.Rounded.FlashOn,
                CategoryBackdropMotif.STARBURST_RAYS, 18f
            )
            k.contains("focus") -> CategoryVisualTheme(
                Color(0xFF5E3F73), Color(0xFF342142), Color(0xFF120B17),
                Color(0xFFDDB8FF), Color(0x44000000), Icons.Rounded.Psychology,
                CategoryBackdropMotif.CONCENTRIC_RINGS, 12f
            )
            k.contains("sleep") -> CategoryVisualTheme(
                Color(0xFF1A2F66), Color(0xFF0E1B3D), Color(0xFF060B1A),
                Color(0xFFA6C8FF), Color(0x44000000), Icons.Rounded.Bedtime,
                CategoryBackdropMotif.ORBIT_ARCS, 14f
            )
            k.contains("chill") -> CategoryVisualTheme(
                Color(0xFFD95B16), Color(0xFF7A3009), Color(0xFF240D03),
                Color(0xFFFFD0A6), Color(0x44000000), Icons.Rounded.LocalCafe,
                CategoryBackdropMotif.SOUND_CURVE, 15f
            )
            k.contains("party") -> CategoryVisualTheme(
                Color(0xFFAF2896), Color(0xFF5E1278), Color(0xFF1C0524),
                Color(0xFFFFA8F2), Color(0x44000000), Icons.Rounded.Celebration,
                CategoryBackdropMotif.FLOATING_ORBS, 19f
            )
            k.contains("commute") -> CategoryVisualTheme(
                Color(0xFF2D4CC7), Color(0xFF172973), Color(0xFF080F2E),
                Color(0xFFA8C0FF), Color(0x44000000), Icons.Rounded.DirectionsCar,
                CategoryBackdropMotif.HORIZON_LINES, 16f
            )
            k.contains("cooking") -> CategoryVisualTheme(
                Color(0xFFC4640A), Color(0xFF6E3504), Color(0xFF210F01),
                Color(0xFFFFDC9E), Color(0x44000000), Icons.Rounded.Restaurant,
                CategoryBackdropMotif.HALFTONE_ARC, 13f
            )
            k.contains("wellness") -> CategoryVisualTheme(
                omniBeatGlassSafeColor(Color(0xFF0F7A61)), omniBeatGlassSafeColor(Color(0xFF074234)), omniBeatGlassSafeColor(Color(0xFF031A14)),
                omniBeatGlassSafeColor(Color(0xFF94FFE3)), Color(0x44000000), Icons.Rounded.SelfImprovement,
                CategoryBackdropMotif.RADAR_PULSE, 11f
            )
            k.contains("romance") -> CategoryVisualTheme(
                Color(0xFFA81D3E), Color(0xFF5C0D20), Color(0xFF1F040B),
                Color(0xFFFFA8BD), Color(0x44000000), Icons.Rounded.Favorite,
                CategoryBackdropMotif.FLOATING_ORBS, 16f
            )
            k.contains("kids") || k.contains("family") -> CategoryVisualTheme(
                Color(0xFF7E57C2), Color(0xFF4527A0), Color(0xFF160B36),
                Color(0xFFFFE57F), Color(0x44000000), Icons.Rounded.FamilyRestroom,
                CategoryBackdropMotif.DIAMOND_MESH, 15f
            )
            k.contains("tv") || k.contains("movies") -> CategoryVisualTheme(
                Color(0xFF9C27B0), Color(0xFF4A148C), Color(0xFF18052E),
                Color(0xFFE1BEE7), Color(0x44000000), Icons.Rounded.Theaters,
                CategoryBackdropMotif.PIXEL_GRID, 14f
            )

            else -> {
                val hash = k.hashCode().let { if (it < 0) -it else it }
                CategoryVisualTheme(
                    gradientStart = base,
                    gradientMid = blendDark(base, 0.45f),
                    gradientEnd = Color(0xFF101216),
                    emblemTint = lighten(base, 0.56f),
                    tileBackdrop = Color(0x44000000),
                    icon = customIconChoices[hash % customIconChoices.size].second,
                    motif = motifForIndex(hash),
                    rotationDeg = 12f + (hash % 12)
                )
            }
        }
    }

    private fun blendDark(c: Color, factor: Float): Color = Color(
        red = (c.red * factor).coerceIn(0f, 1f),
        green = (c.green * factor).coerceIn(0f, 1f),
        blue = (c.blue * factor).coerceIn(0f, 1f),
        alpha = 1f
    )

    private fun lighten(c: Color, amount: Float): Color = Color(
        red = (c.red + (1f - c.red) * amount).coerceIn(0f, 1f),
        green = (c.green + (1f - c.green) * amount).coerceIn(0f, 1f),
        blue = (c.blue + (1f - c.blue) * amount).coerceIn(0f, 1f),
        alpha = 1f
    )
}

/**
 * Custom Spotify-inspired Browse Category Card with unique gradient, vector geometric backdrop,
 * and tilted glass emblem tile for EVERY single category.
 */
@Composable
fun DesignedCategoryCard(
    category: BrowseCategory,
    isEn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    customIconKey: String? = null,
    isCustomAiCategory: Boolean = false,
    onDeleteCustom: (() -> Unit)? = null
) {
    val lg = LocalLiquidGlass.current
    val theme = remember(category.titleEn, category.colorHex, customIconKey) {
        CategoryDesignRegistry.themeFor(category, customIconKey)
    }
    val cardCorner = if (lg.isActive) 16.dp else 12.dp

    Box(
        modifier = modifier
            .height(104.dp)
            .clip(RoundedCornerShape(cardCorner))
            .clipToBounds()
            .background(
                Brush.linearGradient(
                    0f to theme.gradientStart,
                    0.58f to theme.gradientMid,
                    1f to theme.gradientEnd
                )
            )
            .then(if (lg.isActive) Modifier.liquidGlassTopBevel(cardCorner) else Modifier)
            .lgPress(cornerRadius = cardCorner, pressedScale = 0.96f, onClick = onClick)
    ) {
        // Unique geometric background vector motif
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCategoryBackdropMotif(theme.motif, theme.emblemTint.copy(alpha = 0.14f))
        }

        // Tilted Frosted Vector Emblem Tile (Bottom-End, Spotify style)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 8.dp, y = 10.dp)
                .size(66.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                rotate(degrees = theme.rotationDeg) {
                    drawRoundRect(
                        color = theme.tileBackdrop,
                        topLeft = Offset(2f, 2f),
                        size = Size(size.width - 4f, size.height - 4f),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                    )
                    drawRoundRect(
                        color = theme.emblemTint.copy(alpha = 0.25f),
                        topLeft = Offset(2f, 2f),
                        size = Size(size.width - 4f, size.height - 4f),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }
            }
            Icon(
                imageVector = theme.icon,
                contentDescription = null,
                tint = theme.emblemTint,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(end = 6.dp, bottom = 6.dp)
                    .size(28.dp)
            )
        }

        // Category Title + optional AI badge for custom categories
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth(0.74f)
                .padding(horizontal = 12.dp, vertical = 11.dp)
        ) {
            Text(
                text = category.displayTitle(isEn),
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.sp,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (isCustomAiCategory) {
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = 0.38f))
                        .padding(horizontal = 6.dp, vertical = 1.5.dp)
                ) {
                    Text("AI HUB", color = SpotifyGreen, fontSize = 8.5.sp, fontWeight = FontWeight.Black)
                }
            }
        }

        if (isCustomAiCategory && onDeleteCustom != null) {
            IconButton(
                onClick = onDeleteCustom,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(2.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.34f))
            ) {
                Icon(Icons.Rounded.Close, "Delete", tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(14.dp))
            }
        }
    }
}

private fun DrawScope.drawCategoryBackdropMotif(motif: CategoryBackdropMotif, color: Color) {
    val w = size.width
    val h = size.height
    when (motif) {
        CategoryBackdropMotif.CONCENTRIC_RINGS -> {
            val c = Offset(w * 0.82f, h * 0.78f)
            for (r in listOf(0.28f, 0.48f, 0.68f, 0.88f)) {
                drawCircle(color, radius = h * r, center = c, style = Stroke(width = 2.dp.toPx()))
            }
        }
        CategoryBackdropMotif.DIAGONAL_RIBBONS -> {
            rotate(degrees = -26f, pivot = Offset(w * 0.5f, h * 0.5f)) {
                for (i in 0..3) {
                    val y = h * (0.12f + i * 0.28f)
                    drawRect(color, topLeft = Offset(-w * 0.2f, y), size = Size(w * 1.4f, 8.dp.toPx()))
                }
            }
        }
        CategoryBackdropMotif.WAVE_BARS -> {
            val heights = listOf(0.28f, 0.52f, 0.80f, 0.44f, 0.68f, 0.34f, 0.56f)
            val barW = 5.dp.toPx()
            val gap = 7.dp.toPx()
            val startX = w * 0.44f
            heights.forEachIndexed { idx, frac ->
                val bh = h * frac
                drawRoundRect(
                    color = color,
                    topLeft = Offset(startX + idx * (barW + gap), h - bh),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }
        CategoryBackdropMotif.STARBURST_RAYS -> {
            val c = Offset(w * 0.85f, h * 0.25f)
            for (i in 0 until 10) {
                val angle = (i * 36.0) * PI / 180.0
                val end = Offset(c.x + (cos(angle) * w * 0.75).toFloat(), c.y + (sin(angle) * w * 0.75).toFloat())
                drawLine(color, start = c, end = end, strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        CategoryBackdropMotif.VINYL_GROOVES -> {
            val c = Offset(w * 0.86f, h * 0.52f)
            drawCircle(color.copy(alpha = color.alpha * 1.4f), radius = h * 0.66f, center = c)
            for (r in listOf(0.55f, 0.42f, 0.30f)) {
                drawCircle(Color.Black.copy(alpha = 0.22f), radius = h * r, center = c, style = Stroke(width = 1.6.dp.toPx()))
            }
        }
        CategoryBackdropMotif.PIXEL_GRID -> {
            val step = 14.dp.toPx()
            var x = w * 0.45f
            while (x < w) {
                var y = 6.dp.toPx()
                while (y < h) {
                    drawRoundRect(color, topLeft = Offset(x, y), size = Size(6.dp.toPx(), 6.dp.toPx()), cornerRadius = CornerRadius(2f, 2f))
                    y += step
                }
                x += step
            }
        }
        CategoryBackdropMotif.ORBIT_ARCS -> {
            val c = Offset(w * 0.20f, h * 1.10f)
            for (r in listOf(0.70f, 1.02f, 1.34f)) {
                drawCircle(color, radius = h * r, center = c, style = Stroke(width = 2.4.dp.toPx()))
            }
        }
        CategoryBackdropMotif.TRIANGLE_SHARDS -> {
            val p1 = Path().apply {
                moveTo(w * 0.58f, 0f); lineTo(w, 0f); lineTo(w * 0.76f, h * 0.55f); close()
            }
            val p2 = Path().apply {
                moveTo(w * 0.42f, h); lineTo(w * 0.74f, h * 0.42f); lineTo(w * 0.96f, h); close()
            }
            drawPath(p1, color)
            drawPath(p2, color)
        }
        CategoryBackdropMotif.RADAR_PULSE -> {
            val c = Offset(w * 0.88f, h * 0.85f)
            for (i in 1..4) {
                drawArc(
                    color = color,
                    startAngle = 180f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(c.x - h * 0.28f * i, c.y - h * 0.28f * i),
                    size = Size(h * 0.56f * i, h * 0.56f * i),
                    style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
        CategoryBackdropMotif.FLOATING_ORBS -> {
            drawCircle(color, radius = h * 0.34f, center = Offset(w * 0.78f, h * 0.22f))
            drawCircle(color, radius = h * 0.22f, center = Offset(w * 0.54f, h * 0.76f))
            drawCircle(color, radius = h * 0.14f, center = Offset(w * 0.66f, h * 0.44f))
        }
        CategoryBackdropMotif.SOUND_CURVE -> {
            for (k in 0..2) {
                val yBase = h * (0.42f + k * 0.20f)
                val p = Path().apply {
                    moveTo(0f, yBase)
                    cubicTo(w * 0.32f, yBase - 18.dp.toPx(), w * 0.65f, yBase + 18.dp.toPx(), w, yBase - 6.dp.toPx())
                }
                drawPath(p, color, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        CategoryBackdropMotif.DIAMOND_MESH -> {
            rotate(degrees = 45f, pivot = Offset(w * 0.78f, h * 0.5f)) {
                for (i in -1..2) {
                    val off = i * 22.dp.toPx()
                    drawRect(color, topLeft = Offset(w * 0.55f + off, -h * 0.2f), size = Size(16.dp.toPx(), h * 1.4f), style = Stroke(1.6.dp.toPx()))
                }
            }
        }
        CategoryBackdropMotif.HALFTONE_ARC -> {
            for (row in 0..4) {
                for (col in 0..5) {
                    val r = (5 - row).coerceAtLeast(1) * 1.1.dp.toPx()
                    drawCircle(color, radius = r, center = Offset(w * 0.46f + col * 14.dp.toPx(), h * 0.18f + row * 18.dp.toPx()))
                }
            }
        }
        CategoryBackdropMotif.HORIZON_LINES -> {
            for (i in 0..5) {
                val y = h * (0.28f + i * 0.13f)
                drawLine(color, start = Offset(w * (0.35f + i * 0.04f), y), end = Offset(w, y), strokeWidth = 2.dp.toPx())
            }
        }
    }
}
