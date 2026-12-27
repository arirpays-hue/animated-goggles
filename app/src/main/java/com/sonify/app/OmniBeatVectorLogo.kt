package com.sonify.app

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient as AndroidLinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.Shader as AndroidShader
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun OmniBeatVectorLogo(
    size: Dp = 24.dp,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(id = R.drawable.ic_omnibeat_vector),
        contentDescription = "OmniBeat",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size)
    )
}

fun DrawScope.drawOmniBeatVectorMark() {
    drawOmniBeatVectorMark(
        cx = this.size.width / 2f,
        cy = this.size.height / 2f,
        radius = minOf(this.size.width, this.size.height) / 2f
    )
}

fun DrawScope.drawOmniBeatVectorMark(cx: Float, cy: Float, radius: Float) {
    val r = radius.coerceAtLeast(1f)
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(0xFFFF4D9E), Color(0xFF9B51E0), Color(0xFF2FA9F5), Color(0xFF56E2FF)),
            start = Offset(cx - r, cy - r),
            end = Offset(cx + r, cy + r)
        ),
        radius = r,
        center = Offset(cx, cy)
    )
    drawCircle(color = Color(0x52120C24), radius = r * 0.86f, center = Offset(cx, cy))
    listOf(0.82f, 0.68f, 0.54f).forEach { frac ->
        drawCircle(
            color = Color.White.copy(alpha = 0.34f),
            radius = r * frac,
            center = Offset(cx, cy),
            style = Stroke(width = (r * 0.025f).coerceAtLeast(0.8f))
        )
    }
    val tri = Path().apply {
        moveTo(cx - r * 0.24f, cy - r * 0.34f)
        lineTo(cx + r * 0.38f, cy)
        lineTo(cx - r * 0.24f, cy + r * 0.34f)
        close()
    }
    drawPath(
        path = tri,
        brush = Brush.linearGradient(
            colors = listOf(Color(0xEEFFE3F2), Color(0xDDE3C8FF), Color(0xEEB8EEFF)),
            start = Offset(cx - r * 0.25f, cy - r * 0.35f),
            end = Offset(cx + r * 0.38f, cy + r * 0.35f)
        )
    )
    drawPath(
        path = tri,
        color = Color.White.copy(alpha = 0.92f),
        style = Stroke(width = (r * 0.055f).coerceAtLeast(1.2f), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawCircle(
        color = Color.White.copy(alpha = 0.65f),
        radius = r - r * 0.03f,
        center = Offset(cx, cy),
        style = Stroke(width = (r * 0.05f).coerceAtLeast(1f))
    )
}

fun drawOmniBeatVectorMarkNative(canvas: AndroidCanvas, cx: Float, cy: Float, radius: Float) {
    val r = radius.coerceAtLeast(1f)
    val fill = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { style = AndroidPaint.Style.FILL }
    val stroke = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        style = AndroidPaint.Style.STROKE
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }
    fill.shader = AndroidLinearGradient(
        cx - r, cy - r, cx + r, cy + r,
        intArrayOf(0xFFFF4D9E.toInt(), 0xFF9B51E0.toInt(), 0xFF2FA9F5.toInt(), 0xFF56E2FF.toInt()),
        floatArrayOf(0f, 0.48f, 0.82f, 1f),
        AndroidShader.TileMode.CLAMP
    )
    canvas.drawCircle(cx, cy, r, fill)
    fill.shader = null
    fill.color = 0x52120C24
    canvas.drawCircle(cx, cy, r * 0.86f, fill)
    stroke.color = 0x58FFFFFF
    stroke.strokeWidth = (r * 0.025f).coerceAtLeast(0.8f)
    for (frac in floatArrayOf(0.82f, 0.68f, 0.54f)) {
        canvas.drawCircle(cx, cy, r * frac, stroke)
    }
    val tri = AndroidPath().apply {
        moveTo(cx - r * 0.24f, cy - r * 0.34f)
        lineTo(cx + r * 0.38f, cy)
        lineTo(cx - r * 0.24f, cy + r * 0.34f)
        close()
    }
    fill.shader = AndroidLinearGradient(
        cx - r * 0.25f, cy - r * 0.35f, cx + r * 0.38f, cy + r * 0.35f,
        intArrayOf(0xEEFFE3F2.toInt(), 0xDDE3C8FF.toInt(), 0xEEB8EEFF.toInt()),
        null,
        AndroidShader.TileMode.CLAMP
    )
    canvas.drawPath(tri, fill)
    fill.shader = null
    stroke.color = 0xEEFFFFFF.toInt()
    stroke.strokeWidth = (r * 0.055f).coerceAtLeast(1.2f)
    canvas.drawPath(tri, stroke)
    stroke.color = 0xA8FFFFFF.toInt()
    stroke.strokeWidth = (r * 0.05f).coerceAtLeast(1f)
    canvas.drawCircle(cx, cy, r - r * 0.03f, stroke)
}

enum class OmniBeatMonoMarkStyle {
    SOLID_INVERTED,
    GLASS_OUTLINE,
    RETRO_STAMP
}

private data class ResolvedAdaptiveMarkColors(
    val discStart: Int,
    val discEnd: Int,
    val innerCore: Int,
    val glyphStart: Int,
    val glyphEnd: Int,
    val glyphStroke: Int,
    val ringColor: Int,
    val rimColor: Int,
    val outerSealColor: Int,
    val haloColor: Int
)

private fun blendArgbMark(c1: Int, c2: Int, ratio: Float): Int {
    val t = ratio.coerceIn(0f, 1f)
    val inv = 1f - t
    return AndroidColor.rgb(
        (AndroidColor.red(c1) * inv + AndroidColor.red(c2) * t).toInt().coerceIn(0, 255),
        (AndroidColor.green(c1) * inv + AndroidColor.green(c2) * t).toInt().coerceIn(0, 255),
        (AndroidColor.blue(c1) * inv + AndroidColor.blue(c2) * t).toInt().coerceIn(0, 255)
    )
}

private fun withAlphaArgbMark(c: Int, alpha: Int): Int {
    return (alpha.coerceIn(0, 255) shl 24) or (c and 0x00FFFFFF)
}

private fun saturationOfArgb(c: Int): Float {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(c, hsv)
    return hsv[1]
}

private fun luminanceOfArgb(c: Int): Double {
    return (0.299 * AndroidColor.red(c) + 0.587 * AndroidColor.green(c) + 0.114 * AndroidColor.blue(c)) / 255.0
}

private fun liftVividArgb(c: Int): Int {
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(c, hsv)
    if (hsv[1] < 0.10f) return 0xFFFFFFFF.toInt()
    hsv[1] = hsv[1].coerceIn(0.46f, 0.90f)
    hsv[2] = hsv[2].coerceIn(0.82f, 1.0f)
    return AndroidColor.HSVToColor(255, hsv)
}

private fun resolveAdaptiveMarkColors(
    primaryColorArgb: Int?,
    secondaryColorArgb: Int?,
    accentColorArgb: Int?,
    isLightBackground: Boolean,
    style: OmniBeatMonoMarkStyle
): ResolvedAdaptiveMarkColors {
    val inkBlack = 0xFF101014.toInt()
    val inkWhite = 0xFFFFFFFF.toInt()

    // Pure monochrome fallback if no palette colors were supplied
    if (primaryColorArgb == null && secondaryColorArgb == null && accentColorArgb == null) {
        val disc = when (style) {
            OmniBeatMonoMarkStyle.GLASS_OUTLINE -> if (isLightBackground) 0xD2FFFFFF.toInt() else 0xB80E0E12.toInt()
            else -> if (isLightBackground) inkBlack else inkWhite
        }
        val fg = when (style) {
            OmniBeatMonoMarkStyle.GLASS_OUTLINE -> if (isLightBackground) inkBlack else inkWhite
            else -> if (isLightBackground) inkWhite else inkBlack
        }
        val ringAlpha = when (style) {
            OmniBeatMonoMarkStyle.RETRO_STAMP -> 148
            OmniBeatMonoMarkStyle.GLASS_OUTLINE -> 115
            OmniBeatMonoMarkStyle.SOLID_INVERTED -> if (isLightBackground) 118 else 96
        }
        val rimAlpha = when (style) {
            OmniBeatMonoMarkStyle.GLASS_OUTLINE -> 232
            OmniBeatMonoMarkStyle.RETRO_STAMP -> 215
            OmniBeatMonoMarkStyle.SOLID_INVERTED -> if (isLightBackground) 110 else 68
        }
        return ResolvedAdaptiveMarkColors(
            discStart = disc,
            discEnd = disc,
            innerCore = if (style == OmniBeatMonoMarkStyle.GLASS_OUTLINE) {
                if (isLightBackground) 0x12000000 else 0x38000000
            } else 0,
            glyphStart = fg,
            glyphEnd = fg,
            glyphStroke = fg,
            ringColor = withAlphaArgbMark(fg, ringAlpha),
            rimColor = withAlphaArgbMark(fg, rimAlpha),
            outerSealColor = withAlphaArgbMark(if (isLightBackground) inkBlack else inkWhite, 204),
            haloColor = if (isLightBackground) 0x1EFFFFFF else 0x42000000
        )
    }

    val pCol = primaryColorArgb ?: accentColorArgb ?: secondaryColorArgb ?: inkWhite
    val sCol = secondaryColorArgb ?: pCol
    val aCol = accentColorArgb ?: pCol

    // Pick the dominant chromatic hue from the cover/page palette (handling neutral white/black accents gracefully)
    val aSat = saturationOfArgb(aCol)
    val pSat = saturationOfArgb(pCol)
    val sSat = saturationOfArgb(sCol)
    val chromaSource = when {
        aSat >= 0.16f && aSat >= pSat * 0.85f -> aCol
        pSat >= 0.14f -> pCol
        sSat >= 0.14f -> sCol
        else -> pCol
    }
    val hasColor = maxOf(aSat, pSat, sSat) >= 0.12f

    val vivid = if (hasColor) liftVividArgb(chromaSource) else inkWhite
    val lightTint = if (hasColor) blendArgbMark(vivid, inkWhite, 0.56f) else inkWhite
    val deepSeed = when {
        luminanceOfArgb(sCol) < 0.42 -> sCol
        luminanceOfArgb(pCol) < 0.42 -> pCol
        else -> chromaSource
    }
    val deepTint = if (hasColor) blendArgbMark(deepSeed, inkBlack, 0.58f) else inkBlack

    return when (style) {
        OmniBeatMonoMarkStyle.SOLID_INVERTED -> {
            if (isLightBackground) {
                // Dark rich color-matched disc on light page/cover
                val dStart = if (hasColor) blendArgbMark(chromaSource, inkBlack, 0.46f) else 0xFF1A1B22.toInt()
                val dEnd = deepTint
                val fgBright = if (hasColor) blendArgbMark(vivid, inkWhite, 0.62f) else inkWhite
                ResolvedAdaptiveMarkColors(
                    discStart = dStart,
                    discEnd = dEnd,
                    innerCore = 0,
                    glyphStart = inkWhite,
                    glyphEnd = fgBright,
                    glyphStroke = fgBright,
                    ringColor = withAlphaArgbMark(fgBright, 132),
                    rimColor = withAlphaArgbMark(if (hasColor) vivid else inkWhite, 165),
                    outerSealColor = withAlphaArgbMark(dStart, 210),
                    haloColor = 0x26FFFFFF
                )
            } else {
                // Luminous color-matched disc on dark page/cover
                val dStart = if (hasColor) blendArgbMark(vivid, inkWhite, 0.30f) else inkWhite
                val dEnd = if (hasColor) blendArgbMark(lightTint, vivid, 0.35f) else 0xFFE5E8F0.toInt()
                ResolvedAdaptiveMarkColors(
                    discStart = dStart,
                    discEnd = dEnd,
                    innerCore = 0,
                    glyphStart = deepTint,
                    glyphEnd = blendArgbMark(deepTint, inkBlack, 0.35f),
                    glyphStroke = deepTint,
                    ringColor = withAlphaArgbMark(deepTint, 108),
                    rimColor = withAlphaArgbMark(inkWhite, 175),
                    outerSealColor = withAlphaArgbMark(dStart, 210),
                    haloColor = withAlphaArgbMark(deepTint, 92)
                )
            }
        }

        OmniBeatMonoMarkStyle.GLASS_OUTLINE -> {
            if (isLightBackground) {
                val dStart = withAlphaArgbMark(blendArgbMark(lightTint, inkWhite, 0.62f), 228)
                val dEnd = withAlphaArgbMark(blendArgbMark(chromaSource, inkWhite, 0.78f), 214)
                val fgDark = deepTint
                ResolvedAdaptiveMarkColors(
                    discStart = dStart,
                    discEnd = dEnd,
                    innerCore = withAlphaArgbMark(fgDark, 20),
                    glyphStart = fgDark,
                    glyphEnd = blendArgbMark(fgDark, chromaSource, 0.28f),
                    glyphStroke = fgDark,
                    ringColor = withAlphaArgbMark(fgDark, 128),
                    rimColor = withAlphaArgbMark(fgDark, 224),
                    outerSealColor = withAlphaArgbMark(fgDark, 210),
                    haloColor = 0x24FFFFFF
                )
            } else {
                // Signature translucent color-tinted glass orb matching lyrics card / cover theme!
                val dStart = withAlphaArgbMark(blendArgbMark(pCol, 0xFF0C0E16.toInt(), 0.50f), 214)
                val dEnd = withAlphaArgbMark(blendArgbMark(sCol, 0xFF070910.toInt(), 0.66f), 232)
                val fgTop = if (hasColor) blendArgbMark(vivid, inkWhite, 0.56f) else inkWhite
                val fgBot = if (hasColor) vivid else 0xFFE6EBF5.toInt()
                ResolvedAdaptiveMarkColors(
                    discStart = dStart,
                    discEnd = dEnd,
                    innerCore = withAlphaArgbMark(deepTint, 96),
                    glyphStart = fgTop,
                    glyphEnd = fgBot,
                    glyphStroke = fgTop,
                    ringColor = withAlphaArgbMark(fgBot, 146),
                    rimColor = withAlphaArgbMark(fgBot, 236),
                    outerSealColor = withAlphaArgbMark(fgBot, 215),
                    haloColor = withAlphaArgbMark(deepTint, 96)
                )
            }
        }

        OmniBeatMonoMarkStyle.RETRO_STAMP -> {
            val disc = if (isLightBackground) deepTint else lightTint
            val fg = if (isLightBackground) lightTint else deepTint
            ResolvedAdaptiveMarkColors(
                discStart = disc,
                discEnd = disc,
                innerCore = 0,
                glyphStart = fg,
                glyphEnd = fg,
                glyphStroke = fg,
                ringColor = withAlphaArgbMark(fg, 152),
                rimColor = withAlphaArgbMark(fg, 212),
                outerSealColor = withAlphaArgbMark(disc, 212),
                haloColor = 0
            )
        }
    }
}

/**
 * Adaptive Vector OmniBeat Mark for Compose DrawScope.
 * Automatically matches the lyrics page or cover color palette while guaranteeing high contrast.
 * When no colors are passed, falls back cleanly to crisp monochrome black-and-white.
 */
fun DrawScope.drawOmniBeatVectorMarkMonochrome(
    cx: Float = this.size.width / 2f,
    cy: Float = this.size.height / 2f,
    radius: Float = minOf(this.size.width, this.size.height) / 2f,
    isLightBackground: Boolean = false,
    style: OmniBeatMonoMarkStyle = OmniBeatMonoMarkStyle.SOLID_INVERTED,
    primaryColor: Color? = null,
    secondaryColor: Color? = null,
    accentColor: Color? = null
) {
    val r = radius.coerceAtLeast(1f)
    val palette = resolveAdaptiveMarkColors(
        primaryColorArgb = primaryColor?.toArgb(),
        secondaryColorArgb = secondaryColor?.toArgb(),
        accentColorArgb = accentColor?.toArgb(),
        isLightBackground = isLightBackground,
        style = style
    )

    if (style == OmniBeatMonoMarkStyle.RETRO_STAMP) {
        drawCircle(
            color = Color(palette.outerSealColor),
            radius = r * 1.10f,
            center = Offset(cx, cy),
            style = Stroke(width = (r * 0.06f).coerceAtLeast(1.1f))
        )
    }

    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(Color(palette.discStart), Color(palette.discEnd)),
            start = Offset(cx - r, cy - r),
            end = Offset(cx + r, cy + r)
        ),
        radius = r,
        center = Offset(cx, cy)
    )

    if (palette.innerCore != 0) {
        drawCircle(
            color = Color(palette.innerCore),
            radius = r * 0.86f,
            center = Offset(cx, cy)
        )
    }

    val ringStroke = (r * if (style == OmniBeatMonoMarkStyle.RETRO_STAMP) 0.042f else 0.032f).coerceAtLeast(0.8f)
    listOf(0.82f, 0.68f, 0.54f).forEach { frac ->
        drawCircle(
            color = Color(palette.ringColor),
            radius = r * frac,
            center = Offset(cx, cy),
            style = Stroke(width = ringStroke)
        )
    }

    val tri = Path().apply {
        moveTo(cx - r * 0.24f, cy - r * 0.34f)
        lineTo(cx + r * 0.38f, cy)
        lineTo(cx - r * 0.24f, cy + r * 0.34f)
        close()
    }
    drawPath(
        path = tri,
        brush = Brush.linearGradient(
            colors = listOf(Color(palette.glyphStart), Color(palette.glyphEnd)),
            start = Offset(cx - r * 0.25f, cy - r * 0.35f),
            end = Offset(cx + r * 0.38f, cy + r * 0.35f)
        )
    )
    drawPath(
        path = tri,
        color = Color(palette.glyphStroke),
        style = Stroke(width = (r * 0.06f).coerceAtLeast(1.1f), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    drawCircle(
        color = Color(palette.rimColor),
        radius = r - r * 0.035f,
        center = Offset(cx, cy),
        style = Stroke(width = (r * if (style == OmniBeatMonoMarkStyle.GLASS_OUTLINE) 0.07f else 0.055f).coerceAtLeast(1f))
    )
}

/**
 * Adaptive Color Vector OmniBeat Emblem for high-res Android Canvas rendering (Cover Studio Pro & Lyrics Export).
 * Adapts disc, rings, Play triangle & rim colors to the cover/lyrics palette while preserving crisp contrast.
 * When no colors are supplied, renders in pure monochrome black-and-white.
 */
fun drawOmniBeatVectorMarkMonochromeNative(
    canvas: AndroidCanvas,
    cx: Float,
    cy: Float,
    radius: Float,
    isLightBackground: Boolean = false,
    style: OmniBeatMonoMarkStyle = OmniBeatMonoMarkStyle.SOLID_INVERTED,
    primaryColorArgb: Int? = null,
    secondaryColorArgb: Int? = null,
    accentColorArgb: Int? = null
) {
    val r = radius.coerceAtLeast(1f)
    val palette = resolveAdaptiveMarkColors(
        primaryColorArgb = primaryColorArgb,
        secondaryColorArgb = secondaryColorArgb,
        accentColorArgb = accentColorArgb,
        isLightBackground = isLightBackground,
        style = style
    )

    val fill = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        this.style = AndroidPaint.Style.FILL
    }
    val stroke = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        this.style = AndroidPaint.Style.STROKE
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }

    // Subtle contrast halo or retro double-seal outer ring
    if (style != OmniBeatMonoMarkStyle.RETRO_STAMP) {
        if (palette.haloColor != 0) {
            fill.color = palette.haloColor
            canvas.drawCircle(cx, cy + r * 0.05f, r * 1.07f, fill)
        }
    } else {
        stroke.color = palette.outerSealColor
        stroke.strokeWidth = (r * 0.06f).coerceAtLeast(1.2f)
        canvas.drawCircle(cx, cy, r * 1.12f, stroke)
    }

    // Main color-adapted vector disc
    if (palette.discStart != palette.discEnd) {
        fill.shader = AndroidLinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(palette.discStart, palette.discEnd),
            null,
            AndroidShader.TileMode.CLAMP
        )
    } else {
        fill.shader = null
        fill.color = palette.discStart
    }
    canvas.drawCircle(cx, cy, r, fill)
    fill.shader = null

    // Subtle recessed inner core ring for glass depth
    if (palette.innerCore != 0) {
        fill.color = palette.innerCore
        canvas.drawCircle(cx, cy, r * 0.86f, fill)
    }

    // 3 signature concentric etched soundwave rings (0.82, 0.68, 0.54)
    stroke.color = palette.ringColor
    stroke.strokeWidth = (r * if (style == OmniBeatMonoMarkStyle.RETRO_STAMP) 0.044f else 0.034f).coerceAtLeast(0.9f)
    for (frac in floatArrayOf(0.82f, 0.68f, 0.54f)) {
        canvas.drawCircle(cx, cy, r * frac, stroke)
    }

    // Exact OmniBeat sculpted Play triangle
    val tri = AndroidPath().apply {
        moveTo(cx - r * 0.24f, cy - r * 0.34f)
        lineTo(cx + r * 0.38f, cy)
        lineTo(cx - r * 0.24f, cy + r * 0.34f)
        close()
    }
    if (palette.glyphStart != palette.glyphEnd) {
        fill.shader = AndroidLinearGradient(
            cx - r * 0.25f, cy - r * 0.35f, cx + r * 0.38f, cy + r * 0.35f,
            intArrayOf(palette.glyphStart, palette.glyphEnd),
            null,
            AndroidShader.TileMode.CLAMP
        )
    } else {
        fill.shader = null
        fill.color = palette.glyphStart
    }
    canvas.drawPath(tri, fill)
    fill.shader = null
    stroke.color = palette.glyphStroke
    stroke.strokeWidth = (r * 0.062f).coerceAtLeast(1.1f)
    canvas.drawPath(tri, stroke)

    // Crisp outer rim
    stroke.color = palette.rimColor
    stroke.strokeWidth = (r * if (style == OmniBeatMonoMarkStyle.GLASS_OUTLINE) 0.072f else 0.056f).coerceAtLeast(1.0f)
    canvas.drawCircle(cx, cy, r - r * 0.035f, stroke)
}
