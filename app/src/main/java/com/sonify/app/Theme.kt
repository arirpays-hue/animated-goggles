package com.sonify.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

// Dynamically synced with LiquidGlassGlobalPalette (100% Classic when Classic mode is active,
// 100% Aurora Liquid Glass across EVERY menu, card, dialog & feature pack when Liquid Glass is active!)
val SpotifyBlack: Color get() = LiquidGlassGlobalPalette.canvasBg
val SpotifyDarkSurface: Color get() = LiquidGlassGlobalPalette.darkSurface
val SpotifyCard: Color get() = LiquidGlassGlobalPalette.card
val SpotifyElevated: Color get() = if (LiquidGlassGlobalPalette.isActive) {
    lerp(Color(0xFF1B2A44), LiquidGlassGlobalPalette.accent, 0.10f)
} else {
    Color(0xFF333333)
}
val SpotifyGreen: Color get() = LiquidGlassGlobalPalette.accent
val SpotifyWhite = Color(0xFFFFFFFF)
val SpotifySubtle: Color get() = if (LiquidGlassGlobalPalette.isActive) Color(0xFFC0CEE3) else Color(0xFFB3B3B3)
val SpotifyMuted: Color get() = if (LiquidGlassGlobalPalette.isActive) Color(0xFF7B8CA8) else Color(0xFF727272)

private val ClassicSonifyColorScheme = darkColorScheme(
    primary = ClassicSpotifyGreen,
    onPrimary = Color.Black,
    secondary = ClassicSpotifyGreen,
    onSecondary = Color.Black,
    background = ClassicSpotifyBlack,
    onBackground = SpotifyWhite,
    surface = ClassicSpotifyDarkSurface,
    onSurface = SpotifyWhite,
    surfaceVariant = ClassicSpotifyCard,
    onSurfaceVariant = Color(0xFFB3B3B3),
    surfaceContainerLowest = Color(0xFF0E0E0E),
    surfaceContainerLow = ClassicSpotifyDarkSurface,
    surfaceContainer = Color(0xFF1E1E20),
    surfaceContainerHigh = ClassicSpotifyCard,
    surfaceContainerHighest = Color(0xFF2A2A2E),
    outline = Color(0xFFB5B5BC),
    outlineVariant = Color(0xFF424246),
    error = Color(0xFFFF6B6B),
    onError = Color.Black
)

@Composable
fun SonifyTheme(content: @Composable () -> Unit) {
    val isGlass = LiquidGlassGlobalPalette.isActive
    val accent = LiquidGlassGlobalPalette.accent
    val secondary = LiquidGlassGlobalPalette.secondary
    val onAccent = LiquidGlassGlobalPalette.onAccent
    val canvasBg = LiquidGlassGlobalPalette.canvasBg
    val darkSurf = LiquidGlassGlobalPalette.darkSurface
    val cardBg = LiquidGlassGlobalPalette.card

    val scheme = remember(isGlass, accent, secondary, onAccent, canvasBg, darkSurf, cardBg) {
        if (!isGlass) {
            ClassicSonifyColorScheme
        } else {
            darkColorScheme(
                primary = accent,
                onPrimary = onAccent,
                primaryContainer = lerp(accent, Color(0xFF0B1426), 0.72f),
                onPrimaryContainer = SpotifyWhite,
                secondary = secondary,
                onSecondary = SpotifyWhite,
                secondaryContainer = lerp(accent, Color(0xFF0E182D), 0.68f),
                onSecondaryContainer = SpotifyWhite,
                background = canvasBg,
                onBackground = SpotifyWhite,
                surface = darkSurf,
                onSurface = SpotifyWhite,
                surfaceVariant = cardBg,
                onSurfaceVariant = Color(0xFFC0CEE3),
                surfaceContainerLowest = Color(0xFF040710),
                surfaceContainerLow = Color(0xFF0B1324),
                surfaceContainer = Color(0xFF101A2E),
                surfaceContainerHigh = Color(0xFF162238),
                surfaceContainerHighest = Color(0xFF1D2C47),
                outline = Color.White.copy(alpha = 0.22f),
                outlineVariant = Color.White.copy(alpha = 0.10f),
                error = Color(0xFFFF6B6B),
                onError = Color.Black
            )
        }
    }

    MaterialTheme(
        colorScheme = scheme,
        content = content
    )
}
