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
