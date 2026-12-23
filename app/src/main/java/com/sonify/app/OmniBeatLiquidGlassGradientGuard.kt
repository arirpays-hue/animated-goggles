package com.sonify.app

import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape

/**
 * Reactive guard synced from MainActivity: whenever Liquid Glass mode
 * is active, any green color across the app automatically renders as
 * OmniBeat's Blue -> Violet -> Pink gradient, while Classic mode stays untouched.
 */
object OmniBeatGlassGuardState {
    var isLiquidGlassActive by mutableStateOf(false)
}

val OmniBeatGradBlue = Color(0xFF2FA9F5)
val OmniBeatGradViolet = Color(0xFF8B5CF6)
val OmniBeatGradPink = Color(0xFFFF4D9E)

fun omniBeatBluePinkBrush(alpha: Float = 1f): Brush = Brush.linearGradient(
    colors = listOf(
        OmniBeatGradBlue.copy(alpha = alpha),
        OmniBeatGradViolet.copy(alpha = alpha),
        OmniBeatGradPink.copy(alpha = alpha)
    )
)

fun omniBeatGlassSafeColor(original: Color): Color {
    if (!OmniBeatGlassGuardState.isLiquidGlassActive) return original
    val a = original.alpha
    val lum = 0.299f * original.red + 0.587f * original.green + 0.114f * original.blue
    return when {
        lum < 0.22f -> Color(0xFF16132E).copy(alpha = a)
        lum < 0.45f -> OmniBeatGradViolet.copy(alpha = a)
        else -> OmniBeatGradBlue.copy(alpha = a)
    }
}

fun omniBeatGlassGradientStop(original: Color, isEnd: Boolean = false): Color {
    if (!OmniBeatGlassGuardState.isLiquidGlassActive) return original
    val target = if (isEnd) OmniBeatGradPink else OmniBeatGradBlue
    return target.copy(alpha = original.alpha)
}

fun Modifier.omniBeatGlassSafeBackground(
    original: Color,
    shape: Shape = RectangleShape
): Modifier = if (OmniBeatGlassGuardState.isLiquidGlassActive) {
    this.background(omniBeatBluePinkBrush(original.alpha), shape)
} else {
    this.background(original, shape)
}
