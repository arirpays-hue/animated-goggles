package com.sonify.app

import android.graphics.Color as AndroidColor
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
 * is active, ANY green color (Compose OR native Bitmap/Canvas/Receipt/Card)
 * transforms into OmniBeat's Blue -> Violet -> Pink gradient.
 * Classic mode remains 100% untouched.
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

private fun isArgbGreen(argb: Int): Boolean {
    val a = (argb ushr 24) and 0xFF
    if (a < 0x10) return false
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    if (g - r < 8) return false
    val hsv = FloatArray(3)
    AndroidColor.RGBToHSV(r, g, b, hsv)
    val hue = hsv[0]
    val sat = hsv[1]
    val v = hsv[2]
    return v >= 0.08f && sat >= 0.22f && hue in 75f..172f
}

private fun lerpChannel(c0: Int, c1: Int, t: Float): Int =
    (c0 + ((c1 - c0) * t)).toInt().coerceIn(0, 255)

private fun lerpRgb(rgb0: Int, rgb1: Int, t: Float, alpha: Int): Int {
    val ct = t.coerceIn(0f, 1f)
    val r = lerpChannel((rgb0 ushr 16) and 0xFF, (rgb1 ushr 16) and 0xFF, ct)
    val g = lerpChannel((rgb0 ushr 8) and 0xFF, (rgb1 ushr 8) and 0xFF, ct)
    val b = lerpChannel(rgb0 and 0xFF, rgb1 and 0xFF, ct)
    return (alpha shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * Smoothly maps green luminance into OmniBeat's Blue -> Violet -> Pink spectrum
 * so multi-stop green gradients (like Listening Cards) become rich Blue-Pink gradients!
 */
fun omniBeatGlassSafeColorInt(originalArgb: Int): Int {
    if (!OmniBeatGlassGuardState.isLiquidGlassActive) return originalArgb
    if (!isArgbGreen(originalArgb)) return originalArgb
    val a = (originalArgb ushr 24) and 0xFF
    val r = (originalArgb ushr 16) and 0xFF
    val g = (originalArgb ushr 8) and 0xFF
    val b = originalArgb and 0xFF
    val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    return when {
        lum < 0.24f -> lerpRgb(0x160C28, 0x3A164F, lum / 0.24f, a)   // Deep dark indigo-magenta
        lum < 0.48f -> lerpRgb(0x3A164F, 0xA838A8, (lum - 0.24f) / 0.24f, a) // Rich violet-pink
        lum < 0.68f -> lerpRgb(0x2FA9F5, 0xFF4D9E, (lum - 0.48f) / 0.20f, a) // Vivid blue -> pink
        else -> lerpRgb(0x56E2FF, 0xFF72B8, ((lum - 0.68f) / 0.32f), a)      // Bright cyan -> rose
    }
}

fun omniBeatGlassGradientStopInt(originalArgb: Int, isEnd: Boolean = false): Int {
    if (!OmniBeatGlassGuardState.isLiquidGlassActive) return originalArgb
    if (!isArgbGreen(originalArgb)) return originalArgb
    val a = (originalArgb ushr 24) and 0xFF
    val r = (originalArgb ushr 16) and 0xFF
    val g = (originalArgb ushr 8) and 0xFF
    val b = originalArgb and 0xFF
    val lum = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
    val rgb = if (!isEnd) {
        when {
  lum < 0.25f -> 0x102247
  lum < 0.48f -> 0x1D4E9E
  else -> 0x2FA9F5
        }
    } else {
        when {
  lum < 0.25f -> 0x2B0F33
  lum < 0.48f -> 0x8F246B
  else -> 0xFF4D9E
        }
    }
    return (a shl 24) or rgb
}

fun omniBeatGlassSafeParseColor(colorString: String): Int {
    val parsed = AndroidColor.parseColor(colorString)
    return omniBeatGlassSafeColorInt(parsed)
}

fun omniBeatGlassSafeColor(original: Color): Color {
    if (!OmniBeatGlassGuardState.isLiquidGlassActive) return original
    val a = (original.alpha * 255f).toInt().coerceIn(0, 255)
    val r = (original.red * 255f).toInt().coerceIn(0, 255)
    val g = (original.green * 255f).toInt().coerceIn(0, 255)
    val b = (original.blue * 255f).toInt().coerceIn(0, 255)
    val argb = (a shl 24) or (r shl 16) or (g shl 8) or b
    val mapped = omniBeatGlassSafeColorInt(argb)
    return if (mapped == argb) original else Color(mapped)
}

fun omniBeatGlassGradientStop(original: Color, isEnd: Boolean = false): Color {
    if (!OmniBeatGlassGuardState.isLiquidGlassActive) return original
    val a = (original.alpha * 255f).toInt().coerceIn(0, 255)
    val r = (original.red * 255f).toInt().coerceIn(0, 255)
    val g = (original.green * 255f).toInt().coerceIn(0, 255)
    val b = (original.blue * 255f).toInt().coerceIn(0, 255)
    val argb = (a shl 24) or (r shl 16) or (g shl 8) or b
    val mapped = omniBeatGlassGradientStopInt(argb, isEnd = isEnd)
    return if (mapped == argb) original else Color(mapped)
}

fun Modifier.omniBeatGlassSafeBackground(
    original: Color,
    shape: Shape = RectangleShape
): Modifier = if (OmniBeatGlassGuardState.isLiquidGlassActive) {
    this.background(omniBeatBluePinkBrush(original.alpha), shape)
} else {
    this.background(original, shape)
}
