package com.sonify.app

import android.graphics.Canvas as AndroidCanvas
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

fun DrawScope.drawOmniBeatVectorMarkMonochrome(
    cx: Float = this.size.width / 2f,
    cy: Float = this.size.height / 2f,
    radius: Float = minOf(this.size.width, this.size.height) / 2f,
    isLightBackground: Boolean = false,
    style: OmniBeatMonoMarkStyle = OmniBeatMonoMarkStyle.SOLID_INVERTED
) {
    val r = radius.coerceAtLeast(1f)
    val inkBlack = Color(0xFF101014)
    val inkWhite = Color.White
    val outerDiscColor: Color
    val fgColor: Color
    val ringAlpha: Float
    when (style) {
        OmniBeatMonoMarkStyle.SOLID_INVERTED -> {
            outerDiscColor = if (isLightBackground) inkBlack else inkWhite
            fgColor = if (isLightBackground) inkWhite else inkBlack
            ringAlpha = if (isLightBackground) 0.44f else 0.34f
        }
        OmniBeatMonoMarkStyle.GLASS_OUTLINE -> {
            outerDiscColor = if (isLightBackground) inkWhite.copy(alpha = 0.80f) else inkBlack.copy(alpha = 0.72f)
            fgColor = if (isLightBackground) inkBlack else inkWhite
            ringAlpha = 0.42f
        }
        OmniBeatMonoMarkStyle.RETRO_STAMP -> {
            outerDiscColor = if (isLightBackground) inkBlack else inkWhite
            fgColor = if (isLightBackground) inkWhite else inkBlack
            ringAlpha = 0.56f
        }
    }

    drawCircle(color = outerDiscColor, radius = r, center = Offset(cx, cy))
    val ringStroke = (r * if (style == OmniBeatMonoMarkStyle.RETRO_STAMP) 0.042f else 0.032f).coerceAtLeast(0.8f)
    listOf(0.82f, 0.68f, 0.54f).forEach { frac ->
        drawCircle(
            color = fgColor.copy(alpha = ringAlpha),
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
    drawPath(path = tri, color = fgColor)
    drawPath(
        path = tri,
        color = fgColor,
        style = Stroke(width = (r * 0.06f).coerceAtLeast(1.1f), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    val rimColor = when (style) {
        OmniBeatMonoMarkStyle.GLASS_OUTLINE -> fgColor.copy(alpha = 0.90f)
        OmniBeatMonoMarkStyle.RETRO_STAMP -> fgColor.copy(alpha = 0.82f)
        OmniBeatMonoMarkStyle.SOLID_INVERTED -> fgColor.copy(alpha = 0.22f)
    }
    drawCircle(
        color = rimColor,
        radius = r - r * 0.035f,
        center = Offset(cx, cy),
        style = Stroke(width = (r * if (style == OmniBeatMonoMarkStyle.GLASS_OUTLINE) 0.07f else 0.055f).coerceAtLeast(1f))
    )
}

/**
 * Pure Black-and-White Vector OmniBeat Emblem for high-res Android Canvas rendering (e.g. Cover Studio Pro).
 * Adapts polarity & finish cleanly to both the cover style and local background brightness.
 */
fun drawOmniBeatVectorMarkMonochromeNative(
    canvas: AndroidCanvas,
    cx: Float,
    cy: Float,
    radius: Float,
    isLightBackground: Boolean = false,
    style: OmniBeatMonoMarkStyle = OmniBeatMonoMarkStyle.SOLID_INVERTED
) {
    val r = radius.coerceAtLeast(1f)
    val inkBlack = 0xFF101014.toInt()
    val inkWhite = 0xFFFFFFFF.toInt()

    val discColor: Int
    val fgColor: Int
    val ringAlpha: Int
    val rimAlpha: Int
    when (style) {
        OmniBeatMonoMarkStyle.SOLID_INVERTED -> {
            discColor = if (isLightBackground) inkBlack else inkWhite
            fgColor = if (isLightBackground) inkWhite else inkBlack
            ringAlpha = if (isLightBackground) 118 else 96
            rimAlpha = if (isLightBackground) 110 else 68
        }
        OmniBeatMonoMarkStyle.GLASS_OUTLINE -> {
            discColor = if (isLightBackground) 0xD2FFFFFF.toInt() else 0xB80E0E12.toInt()
            fgColor = if (isLightBackground) inkBlack else inkWhite
            ringAlpha = 115
            rimAlpha = 232
        }
        OmniBeatMonoMarkStyle.RETRO_STAMP -> {
            discColor = if (isLightBackground) inkBlack else inkWhite
            fgColor = if (isLightBackground) inkWhite else inkBlack
            ringAlpha = 148
            rimAlpha = 215
        }
    }

    val fill = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        this.style = AndroidPaint.Style.FILL
    }
    val stroke = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        this.style = AndroidPaint.Style.STROKE
        strokeCap = AndroidPaint.Cap.ROUND
        strokeJoin = AndroidPaint.Join.ROUND
    }

    // Subtle soft contrast halo behind emblem so it stays legible over complex photographic textures
    if (style != OmniBeatMonoMarkStyle.RETRO_STAMP) {
        fill.color = if (isLightBackground) 0x1EFFFFFF else 0x42000000
        canvas.drawCircle(cx, cy + r * 0.05f, r * 1.07f, fill)
    } else {
        // Retro double-seal outer ring
        stroke.color = (if (isLightBackground) inkBlack else inkWhite) and 0x00FFFFFF or (0xCC shl 24)
        stroke.strokeWidth = (r * 0.06f).coerceAtLeast(1.2f)
        canvas.drawCircle(cx, cy, r * 1.12f, stroke)
    }

    // Main B&W vector disc
    fill.color = discColor
    canvas.drawCircle(cx, cy, r, fill)

    // Subtle recessed inner core ring matching the main OmniBeat vector logo proportions
    if (style == OmniBeatMonoMarkStyle.GLASS_OUTLINE) {
        fill.color = if (isLightBackground) 0x12000000 else 0x38000000
        canvas.drawCircle(cx, cy, r * 0.86f, fill)
    }

    // 3 signature concentric etched soundwave rings (0.82, 0.68, 0.54)
    stroke.color = (fgColor and 0x00FFFFFF) or (ringAlpha shl 24)
    stroke.strokeWidth = (r * if (style == OmniBeatMonoMarkStyle.RETRO_STAMP) 0.044f else 0.034f).coerceAtLeast(0.9f)
    for (frac in floatArrayOf(0.82f, 0.68f, 0.54f)) {
        canvas.drawCircle(cx, cy, r * frac, stroke)
    }

    // Exact OmniBeat sculpted Play triangle (rounded stroke join for clean vector corners)
    val tri = AndroidPath().apply {
        moveTo(cx - r * 0.24f, cy - r * 0.34f)
        lineTo(cx + r * 0.38f, cy)
        lineTo(cx - r * 0.24f, cy + r * 0.34f)
        close()
    }
    fill.color = fgColor
    canvas.drawPath(tri, fill)
    stroke.color = fgColor
    stroke.strokeWidth = (r * 0.062f).coerceAtLeast(1.1f)
    canvas.drawPath(tri, stroke)

    // Crisp outer rim
    stroke.color = (fgColor and 0x00FFFFFF) or (rimAlpha shl 24)
    stroke.strokeWidth = (r * if (style == OmniBeatMonoMarkStyle.GLASS_OUTLINE) 0.072f else 0.056f).coerceAtLeast(1.0f)
    canvas.drawCircle(cx, cy, r - r * 0.035f, stroke)
}
