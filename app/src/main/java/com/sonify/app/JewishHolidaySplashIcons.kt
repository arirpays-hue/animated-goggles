@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas as NativeCanvas
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.graphics.ColorFilter as NativeColorFilter
import android.graphics.Paint as NativePaint
import android.graphics.Path as NativePath
import android.graphics.PixelFormat
import android.graphics.RectF as NativeRectF
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val HolidayBrandGreen: Color get() = LiquidGlassGlobalPalette.accent
private val HolidayCutoutBlack: Color get() = LiquidGlassGlobalPalette.canvasBg

/**
 * Drop-in Sonify Launch Logo that automatically renders the active Jewish holiday icon
 * (including exact Hanukkah candle count 1..8 from right to left + Shamash!)
 * or the exact classic 3-wave green logo on regular days.
 */
@Composable
fun SonifyDynamicBrandLogo(
    modifier: Modifier = Modifier,
    size: Dp = 152.dp,
    holidayOverride: ActiveHolidayInfo? = null,
    animateFlames: Boolean = true
) {
    val context = LocalContext.current
    val resolvedInfo = holidayOverride ?: remember(context) {
        JewishHolidayCalendarEngine.resolveActiveHolidayNow(context)
    }

    val flamePulse = if (animateFlames && (resolvedInfo.holiday == JewishHolidayType.HANUKKAH || resolvedInfo.holiday == JewishHolidayType.LAG_BAOMER)) {
        val infinite = rememberInfiniteTransition(label = "holiday_flame_pulse")
        infinite.animateFloat(
            initialValue = 1.00f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "flame_scale"
        ).value
    } else 1f

    val lg = LocalLiquidGlass.current
    val brandAccent = if (lg.isActive) lg.resolvedAccent else ClassicSpotifyGreen
    val brandSecondary = if (lg.isActive) lg.resolvedSecondary else ClassicSpotifyGreen

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val r = minOf(w, h) / 2f
        val cx = w / 2f
        val cy = h / 2f

        // Base Signature Circle (#1DB954 in Classic, matching Liquid Glass accent in Liquid Glass mode)
        drawCircle(
            color = brandAccent,
            radius = r,
            center = Offset(cx, cy)
        )
        if (lg.isActive) {
            drawCircle(
                brush = Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.28f),
                    0.46f to Color.Transparent,
                    1f to brandSecondary.copy(alpha = 0.28f)
                ),
                radius = r,
                center = Offset(cx, cy)
            )
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.72f),
                        Color.White.copy(alpha = 0.14f),
                        brandSecondary.copy(alpha = 0.45f)
                    ),
                    start = Offset(cx - r * 0.7f, cy - r * 0.85f),
                    end = Offset(cx + r * 0.7f, cy + r * 0.85f)
                ),
                radius = r - 1.2.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 1.6.dp.toPx())
            )
        }

        when (resolvedInfo.holiday) {
            JewishHolidayType.REGULAR -> drawClassicSonifyWaves(w, h)
            JewishHolidayType.HANUKKAH -> drawHanukkahChanukiah(cx, cy, r, resolvedInfo.hanukkahCandles.coerceIn(1, 8), flamePulse)
            JewishHolidayType.ROSH_HASHANAH -> drawRoshHashanahShofar(cx, cy, r)
            JewishHolidayType.YOM_KIPPUR -> drawYomKippurTablets(cx, cy, r)
            JewishHolidayType.SUKKOT -> drawSukkotFourSpecies(cx, cy, r)
            JewishHolidayType.SIMCHAT_TORAH -> drawSimchatTorahScroll(cx, cy, r)
            JewishHolidayType.TU_BISHVAT -> drawTuBishvatTree(cx, cy, r)
            JewishHolidayType.PURIM -> drawPurimMask(cx, cy, r)
            JewishHolidayType.PESACH -> drawPesachGobletAndMatzah(cx, cy, r)
            JewishHolidayType.YOM_HAATZMAUT -> drawYomHaAtzmautStarOfDavid(cx, cy, r)
            JewishHolidayType.LAG_BAOMER -> drawLagBaOmerBonfire(cx, cy, r, flamePulse)
            JewishHolidayType.SHAVUOT -> drawShavuotTabletsAndWheat(cx, cy, r)
            JewishHolidayType.TU_BAV -> drawTuBavMusicalHeart(cx, cy, r)
        }
    }
}

/**
 * Full-Screen Splash Overlay matching the app's dark #121212 opening screen,
 * automatically displaying today's surprise holiday icon & Hanukkah candle count on frame 1!
 */
@Composable
fun SonifyHolidaySplashOverlay(
    modifier: Modifier = Modifier,
    logoSize: Dp = 152.dp,
    holidayOverride: ActiveHolidayInfo? = null,
    isEn: Boolean = false,
    showGreetingText: Boolean = true,
    onDismissClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val info = holidayOverride ?: remember(context) {
        JewishHolidayCalendarEngine.resolveActiveHolidayNow(context)
    }
    val lg = LocalLiquidGlass.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (lg.isActive) lg.canvasBottomColor else ClassicSpotifyBlack)
            .then(if (onDismissClick != null) Modifier.clickable(onClick = onDismissClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (lg.isActive) {
            LiquidGlassAmbientBackdrop()
        }
        SonifyDynamicBrandLogo(
            size = logoSize,
            holidayOverride = info,
            animateFlames = true
        )
    }
}

// =====================================================================
// VECTOR ICON DRAWINGS (Minimalist Bold Black Cutout on #1DB954 Green)
// =====================================================================

private fun DrawScope.drawClassicSonifyWaves(w: Float, h: Float) {
    fun drawWave(
        x0: Float, y0: Float,
        c1x: Float, c1y: Float,
        c2x: Float, c2y: Float,
        x3: Float, y3: Float,
        strokeFrac: Float
    ) {
        val path = Path().apply {
            moveTo(w * x0, h * y0)
            cubicTo(w * c1x, h * c1y, w * c2x, h * c2y, w * x3, h * y3)
        }
        drawPath(
            path = path,
            color = HolidayCutoutBlack,
            style = Stroke(width = w * strokeFrac, cap = StrokeCap.Round)
        )
    }

    // Exact 3 slightly tilted curved sound-wave arcs matching the signature launch screen mark
    drawWave(0.225f, 0.388f, 0.420f, 0.330f, 0.635f, 0.348f, 0.790f, 0.442f, 0.082f)
    drawWave(0.262f, 0.544f, 0.432f, 0.494f, 0.618f, 0.510f, 0.746f, 0.590f, 0.068f)
    drawWave(0.298f, 0.690f, 0.442f, 0.650f, 0.595f, 0.662f, 0.702f, 0.728f, 0.055f)
}

/**
 * Exact Chanukiah Vector (pixel-matched to user reference):
 * - 4 concentric U-branches with tall straight vertical candle arms (`y = -0.305r` to `-0.18r`)
 *   spaced at exact multiples of `r / 6` with uniform `0.085r` bold stroke
 * - Elevated central Shamash stem (`-0.405r` down to `+0.745r`) + sleek trapezoid pedestal base
 * - Iconic bold open-bottom teardrop flames lighting strictly RIGHT -> LEFT (1..8) + Shamash always lit
 */
private fun DrawScope.drawHanukkahChanukiah(
    cx: Float,
    cy: Float,
    r: Float,
    candlesLit: Int,
    flamePulse: Float
) {
    val strokeW = 0.085f * r
    val arcCenterY = cy - 0.180f * r
    val branchTopY = cy - 0.305f * r
    val shamashTopY = cy - 0.405f * r
    val baseTopY = cy + 0.732f * r
    val baseBotY = cy + 0.808f * r

    val branchRadii = listOf(
        0.1667f * r,
        0.3333f * r,
        0.5000f * r,
        0.6667f * r
    )

    // 1. Four concentric U-branches with tall straight vertical arms + smooth 180° semicircles
    val branchStroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
    branchRadii.forEach { br ->
        val uPath = Path().apply {
            moveTo(cx - br, branchTopY)
            lineTo(cx - br, arcCenterY)
            arcTo(
                rect = Rect(cx - br, arcCenterY - br, cx + br, arcCenterY + br),
                startAngleDegrees = 180f,
                sweepAngleDegrees = -180f,
                forceMoveTo = false
            )
            lineTo(cx + br, branchTopY)
        }
        drawPath(uPath, HolidayCutoutBlack, style = branchStroke)
    }

    // 2. Central Shamash stem (rises cleanly above the 8 side branches)
    drawLine(
        color = HolidayCutoutBlack,
        start = Offset(cx, shamashTopY),
        end = Offset(cx, baseTopY + 0.02f * r),
        strokeWidth = strokeW,
        cap = StrokeCap.Round
    )

    // 3. Sleek trapezoid pedestal base with softly rounded shoulders
    val basePath = Path().apply {
        moveTo(cx - 0.258f * r, baseBotY)
        quadraticBezierTo(cx - 0.242f * r, baseTopY, cx - 0.190f * r, baseTopY)
        lineTo(cx + 0.190f * r, baseTopY)
        quadraticBezierTo(cx + 0.242f * r, baseTopY, cx + 0.258f * r, baseBotY)
        close()
    }
    drawPath(basePath, HolidayCutoutBlack)

    // 4. Shamash Flame (ALWAYS lit during Hanukkah)
    drawTeardropFlame(
        tipBaseX = cx,
        tipBaseY = cy - 0.495f * r,
        width = 0.142f * r * flamePulse,
        height = 0.200f * r * flamePulse
    )

    // 5. Candles 1..8 light up strictly RIGHT -> LEFT (1st candle on far right!)
    val candleOrderX = listOf(
        cx + branchRadii[3], // Candle 1 (rightmost)
        cx + branchRadii[2], // Candle 2
        cx + branchRadii[1], // Candle 3
        cx + branchRadii[0], // Candle 4
        cx - branchRadii[0], // Candle 5
        cx - branchRadii[1], // Candle 6
        cx - branchRadii[2], // Candle 7
        cx - branchRadii[3]  // Candle 8 (leftmost)
    )
    val count = candlesLit.coerceIn(1, 8)
    for (i in 0 until count) {
        drawTeardropFlame(
            tipBaseX = candleOrderX[i],
            tipBaseY = cy - 0.390f * r,
            width = 0.136f * r * flamePulse,
            height = 0.195f * r * flamePulse
        )
    }
}

private fun DrawScope.drawTeardropFlame(tipBaseX: Float, tipBaseY: Float, width: Float, height: Float) {
    val halfW = width / 2f
    val topY = tipBaseY - height
    val outer = Path().apply {
        moveTo(tipBaseX, topY)
        cubicTo(
            tipBaseX + halfW * 1.12f, tipBaseY - height * 0.44f,
            tipBaseX + halfW * 1.15f, tipBaseY - height * 0.02f,
            tipBaseX, tipBaseY
        )
        cubicTo(
            tipBaseX - halfW * 1.15f, tipBaseY - height * 0.02f,
            tipBaseX - halfW * 1.12f, tipBaseY - height * 0.44f,
            tipBaseX, topY
        )
        close()
    }
    drawPath(outer, HolidayCutoutBlack)

    // Iconic open-bottom arch green cutout matching the exact bold flame silhouette
    val innerH = height * 0.50f
    val innerHalfW = halfW * 0.48f
    val cutBotY = tipBaseY + height * 0.08f
    val cutTopY = tipBaseY - innerH
    val inner = Path().apply {
        moveTo(tipBaseX, cutTopY)
        cubicTo(
            tipBaseX + innerHalfW * 1.05f, tipBaseY - innerH * 0.45f,
            tipBaseX + innerHalfW * 1.05f, cutBotY,
            tipBaseX, cutBotY
        )
        cubicTo(
            tipBaseX - innerHalfW * 1.05f, cutBotY,
            tipBaseX - innerHalfW * 1.05f, tipBaseY - innerH * 0.45f,
            tipBaseX, cutTopY
        )
        close()
    }
    drawPath(inner, HolidayBrandGreen)
}

/**
 * Rosh Hashanah: Sleek curved Shofar + 3 Sonify-inspired sound waves
 */
private fun DrawScope.drawRoshHashanahShofar(cx: Float, cy: Float, r: Float) {
    val shofar = Path().apply {
        moveTo(cx - 0.58f * r, cy + 0.30f * r)
        cubicTo(
            cx - 0.32f * r, cy + 0.28f * r,
            cx - 0.05f * r, cy + 0.18f * r,
            cx + 0.14f * r, cy - 0.28f * r
        )
        lineTo(cx + 0.36f * r, cy - 0.08f * r)
        cubicTo(
            cx + 0.14f * r, cy + 0.32f * r,
            cx - 0.22f * r, cy + 0.44f * r,
            cx - 0.56f * r, cy + 0.39f * r
        )
        close()
    }
    drawPath(shofar, HolidayCutoutBlack)

    val waveCenter = Offset(cx + 0.22f * r, cy - 0.20f * r)
    listOf(0.18f * r, 0.32f * r, 0.46f * r).forEachIndexed { idx, wr ->
        drawArc(
            color = HolidayCutoutBlack,
            startAngle = -68f,
            sweepAngle = 78f,
            useCenter = false,
            topLeft = Offset(waveCenter.x - wr, waveCenter.y - wr),
            size = Size(wr * 2f, wr * 2f),
            style = Stroke(width = (0.068f - idx * 0.008f) * r, cap = StrokeCap.Round)
        )
    }
}

/**
 * Yom Kippur: Minimalist Two Tablets of the Law (לוחות הברית)
 */
private fun DrawScope.drawYomKippurTablets(cx: Float, cy: Float, r: Float) {
    val tabletW = 0.42f * r
    val tabletH = 0.86f * r
    val gap = 0.05f * r
    val topY = cy - 0.44f * r

    fun drawSingleTablet(leftX: Float) {
        val archR = tabletW / 2f
        val p = Path().apply {
            moveTo(leftX, topY + tabletH)
            lineTo(leftX, topY + archR)
            arcTo(
                rect = Rect(leftX, topY, leftX + tabletW, topY + tabletW),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 180f,
                forceMoveTo = false
            )
            lineTo(leftX + tabletW, topY + tabletH)
            close()
        }
        drawPath(p, HolidayCutoutBlack)

        for (row in 0 until 5) {
            val ly = topY + archR + 0.06f * r + row * 0.125f * r
            drawLine(
                color = HolidayBrandGreen,
                start = Offset(leftX + 0.09f * r, ly),
                end = Offset(leftX + tabletW - 0.09f * r, ly),
                strokeWidth = 0.048f * r,
                cap = StrokeCap.Round
            )
        }
    }

    drawSingleTablet(cx - gap / 2f - tabletW)
    drawSingleTablet(cx + gap / 2f)
}

/**
 * Sukkot: Lulav (palm frond) & Etrog (citron)
 */
private fun DrawScope.drawSukkotFourSpecies(cx: Float, cy: Float, r: Float) {
    val lulavX = cx - 0.14f * r
    drawLine(
        color = HolidayCutoutBlack,
        start = Offset(lulavX, cy - 0.56f * r),
        end = Offset(lulavX, cy + 0.54f * r),
        strokeWidth = 0.085f * r,
        cap = StrokeCap.Round
    )
    val frondYs = listOf(-0.32f, -0.14f, 0.04f, 0.22f)
    frondYs.forEachIndexed { idx, fy ->
        val yPos = cy + fy * r
        val span = (0.24f + idx * 0.035f) * r
        val rise = 0.18f * r
        drawLine(HolidayCutoutBlack, Offset(lulavX, yPos), Offset(lulavX - span, yPos - rise), 0.065f * r, StrokeCap.Round)
        drawLine(HolidayCutoutBlack, Offset(lulavX, yPos), Offset(lulavX + span, yPos - rise), 0.065f * r, StrokeCap.Round)
    }
    val ex = cx + 0.34f * r
    val ey = cy + 0.24f * r
    drawOval(
        color = HolidayCutoutBlack,
        topLeft = Offset(ex - 0.19f * r, ey - 0.25f * r),
        size = Size(0.38f * r, 0.50f * r)
    )
    drawCircle(color = HolidayCutoutBlack, radius = 0.048f * r, center = Offset(ex, ey - 0.27f * r))
    drawArc(
        color = HolidayBrandGreen,
        startAngle = 210f,
        sweepAngle = 70f,
        useCenter = false,
        topLeft = Offset(ex - 0.11f * r, ey - 0.16f * r),
        size = Size(0.22f * r, 0.30f * r),
        style = Stroke(width = 0.04f * r, cap = StrokeCap.Round)
    )
}

/**
 * Simchat Torah: Open Torah Scroll (ספר תורה פתוח) with twin wooden rollers
 */
private fun DrawScope.drawSimchatTorahScroll(cx: Float, cy: Float, r: Float) {
    val leftRodX = cx - 0.44f * r
    val rightRodX = cx + 0.44f * r
    val scrollTop = cy - 0.36f * r
    val scrollBot = cy + 0.36f * r

    drawRoundRect(
        color = HolidayCutoutBlack,
        topLeft = Offset(leftRodX, scrollTop),
        size = Size(rightRodX - leftRodX, scrollBot - scrollTop),
        cornerRadius = CornerRadius(0.06f * r, 0.06f * r)
    )
    for (row in 0 until 4) {
        val ly = scrollTop + 0.16f * r + row * 0.14f * r
        drawLine(HolidayBrandGreen, Offset(cx - 0.26f * r, ly), Offset(cx + 0.26f * r, ly), 0.045f * r, StrokeCap.Round)
    }

    listOf(leftRodX, rightRodX).forEach { rx ->
        drawLine(HolidayCutoutBlack, Offset(rx, cy - 0.56f * r), Offset(rx, cy + 0.56f * r), 0.11f * r, StrokeCap.Round)
        drawCircle(HolidayCutoutBlack, 0.085f * r, Offset(rx, cy - 0.55f * r))
        drawCircle(HolidayCutoutBlack, 0.085f * r, Offset(rx, cy + 0.55f * r))
    }
}

/**
 * Tu BiShvat: Blossoming Almond Tree (עץ שקדייה)
 */
private fun DrawScope.drawTuBishvatTree(cx: Float, cy: Float, r: Float) {
    drawLine(HolidayCutoutBlack, Offset(cx - 0.34f * r, cy + 0.56f * r), Offset(cx + 0.34f * r, cy + 0.56f * r), 0.075f * r, StrokeCap.Round)
    drawLine(HolidayCutoutBlack, Offset(cx, cy + 0.54f * r), Offset(cx, cy - 0.06f * r), 0.12f * r, StrokeCap.Round)
    drawCircle(HolidayCutoutBlack, 0.27f * r, Offset(cx, cy - 0.26f * r))
    drawCircle(HolidayCutoutBlack, 0.23f * r, Offset(cx - 0.24f * r, cy - 0.08f * r))
    drawCircle(HolidayCutoutBlack, 0.23f * r, Offset(cx + 0.24f * r, cy - 0.08f * r))
    drawLine(HolidayBrandGreen, Offset(cx, cy + 0.14f * r), Offset(cx - 0.14f * r, cy - 0.05f * r), 0.045f * r, StrokeCap.Round)
    drawLine(HolidayBrandGreen, Offset(cx, cy + 0.14f * r), Offset(cx + 0.14f * r, cy - 0.05f * r), 0.045f * r, StrokeCap.Round)
    drawCircle(HolidayBrandGreen, 0.045f * r, Offset(cx, cy - 0.28f * r))
    drawCircle(HolidayBrandGreen, 0.04f * r, Offset(cx - 0.24f * r, cy - 0.12f * r))
    drawCircle(HolidayBrandGreen, 0.04f * r, Offset(cx + 0.24f * r, cy - 0.12f * r))
}

/**
 * Purim: Festive Carnival Mask (מסכת פורים)
 */
private fun DrawScope.drawPurimMask(cx: Float, cy: Float, r: Float) {
    val mask = Path().apply {
        moveTo(cx, cy - 0.16f * r)
        cubicTo(cx + 0.22f * r, cy - 0.32f * r, cx + 0.54f * r, cy - 0.36f * r, cx + 0.66f * r, cy - 0.18f * r)
        cubicTo(cx + 0.62f * r, cy + 0.18f * r, cx + 0.34f * r, cy + 0.32f * r, cx + 0.14f * r, cy + 0.20f * r)
        quadraticBezierTo(cx, cy + 0.10f * r, cx - 0.14f * r, cy + 0.20f * r)
        cubicTo(cx - 0.34f * r, cy + 0.32f * r, cx - 0.62f * r, cy + 0.18f * r, cx - 0.66f * r, cy - 0.18f * r)
        cubicTo(cx - 0.54f * r, cy - 0.36f * r, cx - 0.22f * r, cy - 0.32f * r, cx, cy - 0.16f * r)
        close()
    }
    drawPath(mask, HolidayCutoutBlack)

    fun drawEye(ex: Float, ey: Float) {
        val eye = Path().apply {
            moveTo(ex - 0.15f * r, ey)
            quadraticBezierTo(ex, ey - 0.11f * r, ex + 0.15f * r, ey)
            quadraticBezierTo(ex, ey + 0.11f * r, ex - 0.15f * r, ey)
            close()
        }
        drawPath(eye, HolidayBrandGreen)
    }
    drawEye(cx - 0.28f * r, cy - 0.02f * r)
    drawEye(cx + 0.28f * r, cy - 0.02f * r)

    val crown = Path().apply {
        moveTo(cx - 0.18f * r, cy - 0.32f * r)
        lineTo(cx - 0.10f * r, cy - 0.50f * r)
        lineTo(cx, cy - 0.38f * r)
        lineTo(cx + 0.10f * r, cy - 0.50f * r)
        lineTo(cx + 0.18f * r, cy - 0.32f * r)
        close()
    }
    drawPath(crown, HolidayCutoutBlack)
}

/**
 * Pesach: Kiddush Wine Goblet & Square Matzah (גביע קידוש ומצה)
 */
private fun DrawScope.drawPesachGobletAndMatzah(cx: Float, cy: Float, r: Float) {
    val gx = cx - 0.22f * r
    val cup = Path().apply {
        moveTo(gx - 0.24f * r, cy - 0.44f * r)
        lineTo(gx + 0.24f * r, cy - 0.44f * r)
        lineTo(gx + 0.20f * r, cy - 0.06f * r)
        cubicTo(gx + 0.16f * r, cy + 0.12f * r, gx - 0.16f * r, cy + 0.12f * r, gx - 0.20f * r, cy - 0.06f * r)
        close()
    }
    drawPath(cup, HolidayCutoutBlack)
    drawLine(HolidayBrandGreen, Offset(gx - 0.15f * r, cy - 0.30f * r), Offset(gx + 0.15f * r, cy - 0.30f * r), 0.042f * r, StrokeCap.Round)
    drawLine(HolidayCutoutBlack, Offset(gx, cy + 0.08f * r), Offset(gx, cy + 0.48f * r), 0.085f * r, StrokeCap.Round)
    drawLine(HolidayCutoutBlack, Offset(gx - 0.20f * r, cy + 0.50f * r), Offset(gx + 0.20f * r, cy + 0.50f * r), 0.085f * r, StrokeCap.Round)

    val mx = cx + 0.30f * r
    val my = cy + 0.16f * r
    val mHalf = 0.28f * r
    drawRoundRect(
        color = HolidayCutoutBlack,
        topLeft = Offset(mx - mHalf, my - mHalf),
        size = Size(mHalf * 2f, mHalf * 2f),
        cornerRadius = CornerRadius(0.06f * r, 0.06f * r)
    )
    for (row in -1..1) {
        for (col in -1..1) {
            drawCircle(
                color = HolidayBrandGreen,
                radius = 0.032f * r,
                center = Offset(mx + col * 0.14f * r, my + row * 0.14f * r)
            )
        }
    }
}

/**
 * Yom HaAtzmaut: Crisp Star of David (מגן דוד) framed by two horizontal flag stripes
 */
private fun DrawScope.drawYomHaAtzmautStarOfDavid(cx: Float, cy: Float, r: Float) {
    drawLine(HolidayCutoutBlack, Offset(cx - 0.54f * r, cy - 0.52f * r), Offset(cx + 0.54f * r, cy - 0.52f * r), 0.082f * r, StrokeCap.Round)
    drawLine(HolidayCutoutBlack, Offset(cx - 0.54f * r, cy + 0.52f * r), Offset(cx + 0.54f * r, cy + 0.52f * r), 0.082f * r, StrokeCap.Round)

    val starR = 0.39f * r
    val upTri = Path().apply {
        for (i in 0 until 3) {
            val angle = (-90.0 + i * 120.0) * PI / 180.0
            val px = cx + (starR * cos(angle)).toFloat()
            val py = cy + (starR * sin(angle)).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    val downTri = Path().apply {
        for (i in 0 until 3) {
            val angle = (90.0 + i * 120.0) * PI / 180.0
            val px = cx + (starR * cos(angle)).toFloat()
            val py = cy + (starR * sin(angle)).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    val starStroke = Stroke(width = 0.072f * r, join = StrokeJoin.Round, cap = StrokeCap.Round)
    drawPath(upTri, HolidayCutoutBlack, style = starStroke)
    drawPath(downTri, HolidayCutoutBlack, style = starStroke)
}

/**
 * Lag BaOmer: Bonfire (מדורת ל״ג בעומר) with crossed logs & animated flame
 */
private fun DrawScope.drawLagBaOmerBonfire(cx: Float, cy: Float, r: Float, flamePulse: Float) {
    val logY = cy + 0.44f * r
    drawLine(HolidayCutoutBlack, Offset(cx - 0.44f * r, logY + 0.08f * r), Offset(cx + 0.44f * r, logY - 0.08f * r), 0.095f * r, StrokeCap.Round)
    drawLine(HolidayCutoutBlack, Offset(cx - 0.44f * r, logY - 0.08f * r), Offset(cx + 0.44f * r, logY + 0.08f * r), 0.095f * r, StrokeCap.Round)

    val fBaseY = cy + 0.30f * r
    val fH = 0.84f * r * flamePulse
    val fW = 0.62f * r * flamePulse
    val outer = Path().apply {
        moveTo(cx, fBaseY - fH)
        cubicTo(cx + fW * 0.62f, fBaseY - fH * 0.56f, cx + fW * 0.64f, fBaseY, cx, fBaseY)
        cubicTo(cx - fW * 0.64f, fBaseY, cx - fW * 0.62f, fBaseY - fH * 0.56f, cx, fBaseY - fH)
        close()
    }
    drawPath(outer, HolidayCutoutBlack)

    val inH = fH * 0.48f
    val inW = fW * 0.42f
    val inBaseY = fBaseY - 0.08f * r
    val inner = Path().apply {
        moveTo(cx, inBaseY - inH)
        cubicTo(cx + inW * 0.60f, inBaseY - inH * 0.45f, cx + inW * 0.55f, inBaseY, cx, inBaseY)
        cubicTo(cx - inW * 0.55f, inBaseY, cx - inW * 0.60f, inBaseY - inH * 0.45f, cx, inBaseY - inH)
        close()
    }
    drawPath(inner, HolidayBrandGreen)
}

/**
 * Shavuot: Twin Wheat Stalks framing Two Tablets (שיבולי חיטה ולוחות הברית)
 */
private fun DrawScope.drawShavuotTabletsAndWheat(cx: Float, cy: Float, r: Float) {
    val tW = 0.25f * r
    val tH = 0.54f * r
    val gap = 0.04f * r
    val topY = cy - 0.28f * r
    listOf(cx - gap / 2f - tW, cx + gap / 2f).forEach { lx ->
        val arch = tW / 2f
        val p = Path().apply {
            moveTo(lx, topY + tH)
            lineTo(lx, topY + arch)
            arcTo(Rect(lx, topY, lx + tW, topY + tW), 180f, 180f, false)
            lineTo(lx + tW, topY + tH)
            close()
        }
        drawPath(p, HolidayCutoutBlack)
        for (i in 0 until 3) {
            val ly = topY + arch + 0.06f * r + i * 0.11f * r
            drawLine(HolidayBrandGreen, Offset(lx + 0.05f * r, ly), Offset(lx + tW - 0.05f * r, ly), 0.036f * r, StrokeCap.Round)
        }
    }

    for (dir in listOf(-1f, 1f)) {
        val stalk = Path().apply {
            moveTo(cx + dir * 0.18f * r, cy + 0.50f * r)
            quadraticBezierTo(cx + dir * 0.56f * r, cy + 0.16f * r, cx + dir * 0.48f * r, cy - 0.42f * r)
        }
        drawPath(stalk, HolidayCutoutBlack, style = Stroke(width = 0.055f * r, cap = StrokeCap.Round))
        for (k in 0 until 4) {
            val t = k / 3f
            val gx = cx + dir * (0.48f + (1f - t) * 0.05f) * r
            val gy = cy - 0.36f * r + k * 0.17f * r
            drawOval(
                color = HolidayCutoutBlack,
                topLeft = Offset(gx - 0.075f * r, gy - 0.045f * r),
                size = Size(0.15f * r, 0.09f * r)
            )
        }
    }
}

/**
 * Tu B'Av: Musical Heart with Sonify Soundwaves (לב מוזיקלי)
 */
private fun DrawScope.drawTuBavMusicalHeart(cx: Float, cy: Float, r: Float) {
    val heart = Path().apply {
        moveTo(cx, cy + 0.52f * r)
        cubicTo(cx - 0.68f * r, cy + 0.14f * r, cx - 0.64f * r, cy - 0.44f * r, cx - 0.24f * r, cy - 0.44f * r)
        cubicTo(cx - 0.08f * r, cy - 0.44f * r, cx, cy - 0.30f * r, cx, cy - 0.22f * r)
        cubicTo(cx, cy - 0.30f * r, cx + 0.08f * r, cy - 0.44f * r, cx + 0.24f * r, cy - 0.44f * r)
        cubicTo(cx + 0.64f * r, cy - 0.44f * r, cx + 0.68f * r, cy + 0.14f * r, cx, cy + 0.52f * r)
        close()
    }
    drawPath(heart, HolidayCutoutBlack)

    val w1 = Path().apply {
        moveTo(cx - 0.28f * r, cy - 0.06f * r)
        quadraticBezierTo(cx, cy - 0.18f * r, cx + 0.28f * r, cy - 0.03f * r)
    }
    val w2 = Path().apply {
        moveTo(cx - 0.20f * r, cy + 0.12f * r)
        quadraticBezierTo(cx, cy + 0.02f * r, cx + 0.20f * r, cy + 0.15f * r)
    }
    drawPath(w1, HolidayBrandGreen, style = Stroke(width = 0.065f * r, cap = StrokeCap.Round))
    drawPath(w2, HolidayBrandGreen, style = Stroke(width = 0.055f * r, cap = StrokeCap.Round))
}

// =====================================================================
// SPOILER-FREE SETTINGS CARD: Surprise Holiday Splash Controls & Live Hebrew Date Sync
// =====================================================================
@Composable
fun JewishHolidaySplashSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val scope = rememberCoroutineScope()

    val prefs by JewishHolidayCalendarEngine.prefs.collectAsState()
    val activeInfo by JewishHolidayCalendarEngine.activeInfo.collectAsState()
    var isSyncing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        JewishHolidayCalendarEngine.resolveActiveHolidayNow(context)
        JewishHolidayCalendarEngine.syncFromHebcalAsync(context)
    }

    val lg = LocalLiquidGlass.current
    val activeAccent = lgAccent()
    val onActiveAccent = lgOnAccent()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 14.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(SpotifyGreen.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = SpotifyGreen,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = str.t("סמלי חגים יהודיים בפתיחה", "Jewish Holiday Splash Logos"),
                            color = SpotifyGreen,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp
                        )
                        Text(
                            text = activeInfo.hebrewDateLabel.ifBlank { str.t("לוח עברי חי", "Live Hebrew Calendar") },
                            color = SpotifySubtle,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Switch(
                    checked = prefs.enabled,
                    onCheckedChange = { enabled ->
                        JewishHolidayCalendarEngine.updatePrefs(context) { it.copy(enabled = enabled) }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = onActiveAccent, checkedTrackColor = activeAccent)
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = str.t(
                    "בכל חג יהודי ובכל ערב בחנוכה (נר נוסף בכל יום) סמל הפתיחה מתחלף אוטומטית כהפתעה.",
                    "On every Jewish holiday and each night of Hanukkah (adding a candle daily), the launch icon transforms automatically as a surprise."
                ),
                color = SpotifySubtle,
                fontSize = 11.5.sp,
                lineHeight = 16.sp
            )

            if (prefs.enabled) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        if (!isSyncing) {
                            isSyncing = true
                            scope.launch {
                                val ok = JewishHolidayCalendarEngine.syncFromHebcalNow(context, force = true)
                                isSyncing = false
                                val nowInfo = JewishHolidayCalendarEngine.resolveActiveHolidayNow(context)
                                vm.notifyStatus(
                                    if (ok) str.t("לוח החגים סונכרן (${nowInfo.hebrewDateLabel})", "Holiday calendar synced (${nowInfo.hebrewDateLabel})")
                                    else str.t("משתמש בלוח עברי מקומי מדויק (${nowInfo.hebrewDateLabel})", "Using exact offline Hebrew calendar (${nowInfo.hebrewDateLabel})")
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("מסנכרן תאריכי חגים...", "Syncing holiday dates..."), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Rounded.CalendarMonth, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("סנכרן לוח חגים עכשיו", "Sync Holiday Calendar Now"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}


// =====================================================================
// INSTANT FRAME-0 NATIVE WINDOW SPLASH DRAWABLE (Zero Cold-Start Delay!)
// Draws the EXACT same 152.dp centered logo natively on MainActivity's Window
// BEFORE Jetpack Compose & AppViewModel even finish initializing!
// =====================================================================
class SonifyInstantSplashDrawable(
    context: Context,
    private val info: ActiveHolidayInfo,
    private val logoSizeDp: Float = 152f
) : Drawable() {

    var flamePulse: Float = 1f
        set(value) {
            field = value
            invalidateSelf()
        }

    private val density = context.resources.displayMetrics.density
    private val lgPrefs = runCatching { LiquidGlassDesignStore.ensureLoaded(context) }.getOrNull()
    private val isLiquidGlass = lgPrefs?.designMode == AppDesignMode.LIQUID_GLASS
    private val greenColor: Int = if (isLiquidGlass) {
        when (lgPrefs?.colorTheme) {
            LiquidGlassColorTheme.CRYSTAL_AQUA -> 0xFF38C6FF.toInt()
            LiquidGlassColorTheme.PLATINUM_FROST -> 0xFFBBD9F8.toInt()
            LiquidGlassColorTheme.EMERALD_GLASS -> 0xFF2EE6A6.toInt()
            LiquidGlassColorTheme.DYNAMIC_ALBUM -> 0xFF7B9CFF.toInt()
            else -> 0xFF38C6FF.toInt()
        }
    } else {
        0xFF1DB954.toInt()
    }
    private val darkColor: Int = if (isLiquidGlass) {
        when (lgPrefs?.colorTheme) {
            LiquidGlassColorTheme.CRYSTAL_AQUA -> 0xFF040710.toInt()
            LiquidGlassColorTheme.PLATINUM_FROST -> 0xFF06080E.toInt()
            LiquidGlassColorTheme.EMERALD_GLASS -> 0xFF030A09.toInt()
            LiquidGlassColorTheme.DYNAMIC_ALBUM -> 0xFF04070F.toInt()
            else -> 0xFF040710.toInt()
        }
    } else {
        0xFF121212.toInt()
    }

    private val fillPaint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
        style = NativePaint.Style.FILL
    }
    private val strokePaint = NativePaint(NativePaint.ANTI_ALIAS_FLAG).apply {
        style = NativePaint.Style.STROKE
        strokeCap = NativePaint.Cap.ROUND
        strokeJoin = NativePaint.Join.ROUND
    }

    override fun draw(canvas: NativeCanvas) {
        canvas.drawColor(darkColor)
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return

        val diameter = logoSizeDp * density
        val r = diameter / 2f
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()

        // Signature brand circle (#1DB954 in Classic, matching Liquid Glass accent in Liquid Glass mode)
        fillPaint.color = greenColor
        canvas.drawCircle(cx, cy, r, fillPaint)
        if (isLiquidGlass) {
            strokePaint.color = 0x88FFFFFF.toInt()
            strokePaint.strokeWidth = 1.6f * density
            canvas.drawCircle(cx, cy, r - 1.2f * density, strokePaint)
        }

        when (info.holiday) {
            JewishHolidayType.REGULAR -> drawNativeWaves(canvas, cx - r, cy - r, diameter)
            JewishHolidayType.HANUKKAH -> drawNativeChanukiah(canvas, cx, cy, r, info.hanukkahCandles.coerceIn(1, 8))
            JewishHolidayType.ROSH_HASHANAH -> drawNativeShofar(canvas, cx, cy, r)
            JewishHolidayType.YOM_KIPPUR -> drawNativeTablets(canvas, cx, cy, r)
            JewishHolidayType.SUKKOT -> drawNativeFourSpecies(canvas, cx, cy, r)
            JewishHolidayType.SIMCHAT_TORAH -> drawNativeTorahScroll(canvas, cx, cy, r)
            JewishHolidayType.TU_BISHVAT -> drawNativeTree(canvas, cx, cy, r)
            JewishHolidayType.PURIM -> drawNativePurimMask(canvas, cx, cy, r)
            JewishHolidayType.PESACH -> drawNativePesach(canvas, cx, cy, r)
            JewishHolidayType.YOM_HAATZMAUT -> drawNativeStarOfDavid(canvas, cx, cy, r)
            JewishHolidayType.LAG_BAOMER -> drawNativeBonfire(canvas, cx, cy, r)
            JewishHolidayType.SHAVUOT -> drawNativeShavuot(canvas, cx, cy, r)
            JewishHolidayType.TU_BAV -> drawNativeTuBav(canvas, cx, cy, r)
        }
    }

    private fun drawNativeWaves(canvas: NativeCanvas, left: Float, top: Float, size: Float) {
        strokePaint.color = darkColor
        fun wave(x0: Float, y0: Float, c1x: Float, c1y: Float, c2x: Float, c2y: Float, x3: Float, y3: Float, sf: Float) {
            strokePaint.strokeWidth = size * sf
            val p = NativePath().apply {
                moveTo(left + size * x0, top + size * y0)
                cubicTo(left + size * c1x, top + size * c1y, left + size * c2x, top + size * c2y, left + size * x3, top + size * y3)
            }
            canvas.drawPath(p, strokePaint)
        }
        wave(0.225f, 0.388f, 0.420f, 0.330f, 0.635f, 0.348f, 0.790f, 0.442f, 0.082f)
        wave(0.262f, 0.544f, 0.432f, 0.494f, 0.618f, 0.510f, 0.746f, 0.590f, 0.068f)
        wave(0.298f, 0.690f, 0.442f, 0.650f, 0.595f, 0.662f, 0.702f, 0.728f, 0.055f)
    }

    private fun drawNativeChanukiah(canvas: NativeCanvas, cx: Float, cy: Float, r: Float, candlesLit: Int) {
        val strokeW = 0.085f * r
        val arcCenterY = cy - 0.180f * r
        val branchTopY = cy - 0.305f * r
        val shamashTopY = cy - 0.405f * r
        val baseTopY = cy + 0.732f * r
        val baseBotY = cy + 0.808f * r
        val branchRadii = floatArrayOf(0.1667f * r, 0.3333f * r, 0.5000f * r, 0.6667f * r)

        strokePaint.color = darkColor
        strokePaint.strokeWidth = strokeW
        for (br in branchRadii) {
            val uPath = NativePath().apply {
                moveTo(cx - br, branchTopY)
                lineTo(cx - br, arcCenterY)
                arcTo(NativeRectF(cx - br, arcCenterY - br, cx + br, arcCenterY + br), 180f, -180f, false)
                lineTo(cx + br, branchTopY)
            }
            canvas.drawPath(uPath, strokePaint)
        }

        canvas.drawLine(cx, shamashTopY, cx, baseTopY + 0.02f * r, strokePaint)

        fillPaint.color = darkColor
        val basePath = NativePath().apply {
            moveTo(cx - 0.258f * r, baseBotY)
            quadTo(cx - 0.242f * r, baseTopY, cx - 0.190f * r, baseTopY)
            lineTo(cx + 0.190f * r, baseTopY)
            quadTo(cx + 0.242f * r, baseTopY, cx + 0.258f * r, baseBotY)
            close()
        }
        canvas.drawPath(basePath, fillPaint)

        drawNativeFlame(canvas, cx, cy - 0.495f * r, 0.142f * r * flamePulse, 0.200f * r * flamePulse)

        val candleOrderX = floatArrayOf(
            cx + branchRadii[3], cx + branchRadii[2], cx + branchRadii[1], cx + branchRadii[0],
            cx - branchRadii[0], cx - branchRadii[1], cx - branchRadii[2], cx - branchRadii[3]
        )
        val count = candlesLit.coerceIn(1, 8)
        for (i in 0 until count) {
            drawNativeFlame(canvas, candleOrderX[i], cy - 0.390f * r, 0.136f * r * flamePulse, 0.195f * r * flamePulse)
        }
    }

    private fun drawNativeFlame(canvas: NativeCanvas, fx: Float, baseY: Float, width: Float, height: Float) {
        val hw = width / 2f
        val topY = baseY - height
        fillPaint.color = darkColor
        val outer = NativePath().apply {
            moveTo(fx, topY)
            cubicTo(fx + hw * 1.12f, baseY - height * 0.44f, fx + hw * 1.15f, baseY - height * 0.02f, fx, baseY)
            cubicTo(fx - hw * 1.15f, baseY - height * 0.02f, fx - hw * 1.12f, baseY - height * 0.44f, fx, topY)
            close()
        }
        canvas.drawPath(outer, fillPaint)

        val inH = height * 0.50f
        val inHw = hw * 0.48f
        val cutBot = baseY + height * 0.08f
        val cutTop = baseY - inH
        fillPaint.color = greenColor
        val inner = NativePath().apply {
            moveTo(fx, cutTop)
            cubicTo(fx + inHw * 1.05f, baseY - inH * 0.45f, fx + inHw * 1.05f, cutBot, fx, cutBot)
            cubicTo(fx - inHw * 1.05f, cutBot, fx - inHw * 1.05f, baseY - inH * 0.45f, fx, cutTop)
            close()
        }
        canvas.drawPath(inner, fillPaint)
    }

    private fun drawNativeShofar(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        fillPaint.color = darkColor
        val p = NativePath().apply {
            moveTo(cx - 0.58f * r, cy + 0.30f * r)
            cubicTo(cx - 0.32f * r, cy + 0.28f * r, cx - 0.05f * r, cy + 0.18f * r, cx + 0.14f * r, cy - 0.28f * r)
            lineTo(cx + 0.36f * r, cy - 0.08f * r)
            cubicTo(cx + 0.14f * r, cy + 0.32f * r, cx - 0.22f * r, cy + 0.44f * r, cx - 0.56f * r, cy + 0.39f * r)
            close()
        }
        canvas.drawPath(p, fillPaint)
        strokePaint.color = darkColor
        val wcx = cx + 0.22f * r; val wcy = cy - 0.20f * r
        floatArrayOf(0.18f * r, 0.32f * r, 0.46f * r).forEachIndexed { idx, wr ->
            strokePaint.strokeWidth = (0.068f - idx * 0.008f) * r
            canvas.drawArc(NativeRectF(wcx - wr, wcy - wr, wcx + wr, wcy + wr), -68f, 78f, false, strokePaint)
        }
    }

    private fun drawNativeTablets(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val tw = 0.42f * r; val th = 0.86f * r; val gap = 0.05f * r; val topY = cy - 0.44f * r
        floatArrayOf(cx - gap / 2f - tw, cx + gap / 2f).forEach { lx ->
            val archR = tw / 2f
            fillPaint.color = darkColor
            val p = NativePath().apply {
                moveTo(lx, topY + th); lineTo(lx, topY + archR)
                arcTo(NativeRectF(lx, topY, lx + tw, topY + tw), 180f, 180f, false)
                lineTo(lx + tw, topY + th); close()
            }
            canvas.drawPath(p, fillPaint)
            strokePaint.color = greenColor; strokePaint.strokeWidth = 0.048f * r
            for (row in 0 until 5) {
                val ly = topY + archR + 0.06f * r + row * 0.125f * r
                canvas.drawLine(lx + 0.09f * r, ly, lx + tw - 0.09f * r, ly, strokePaint)
            }
        }
    }

    private fun drawNativeFourSpecies(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val lx = cx - 0.14f * r
        strokePaint.color = darkColor; strokePaint.strokeWidth = 0.085f * r
        canvas.drawLine(lx, cy - 0.56f * r, lx, cy + 0.54f * r, strokePaint)
        strokePaint.strokeWidth = 0.065f * r
        floatArrayOf(-0.32f, -0.14f, 0.04f, 0.22f).forEachIndexed { idx, fy ->
            val yp = cy + fy * r; val sp = (0.24f + idx * 0.035f) * r; val rise = 0.18f * r
            canvas.drawLine(lx, yp, lx - sp, yp - rise, strokePaint)
            canvas.drawLine(lx, yp, lx + sp, yp - rise, strokePaint)
        }
        val ex = cx + 0.34f * r; val ey = cy + 0.24f * r
        fillPaint.color = darkColor
        canvas.drawOval(NativeRectF(ex - 0.19f * r, ey - 0.25f * r, ex + 0.19f * r, ey + 0.25f * r), fillPaint)
        canvas.drawCircle(ex, ey - 0.27f * r, 0.048f * r, fillPaint)
        strokePaint.color = greenColor; strokePaint.strokeWidth = 0.04f * r
        canvas.drawArc(NativeRectF(ex - 0.11f * r, ey - 0.16f * r, ex + 0.11f * r, ey + 0.14f * r), 210f, 70f, false, strokePaint)
    }

    private fun drawNativeTorahScroll(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val lx = cx - 0.44f * r; val rx = cx + 0.44f * r; val st = cy - 0.36f * r; val sb = cy + 0.36f * r
        fillPaint.color = darkColor
        canvas.drawRoundRect(NativeRectF(lx, st, rx, sb), 0.06f * r, 0.06f * r, fillPaint)
        strokePaint.color = greenColor; strokePaint.strokeWidth = 0.045f * r
        for (row in 0 until 4) {
            val ly = st + 0.16f * r + row * 0.14f * r
            canvas.drawLine(cx - 0.26f * r, ly, cx + 0.26f * r, ly, strokePaint)
        }
        strokePaint.color = darkColor; strokePaint.strokeWidth = 0.11f * r
        floatArrayOf(lx, rx).forEach { x ->
            canvas.drawLine(x, cy - 0.56f * r, x, cy + 0.56f * r, strokePaint)
            canvas.drawCircle(x, cy - 0.55f * r, 0.085f * r, fillPaint)
            canvas.drawCircle(x, cy + 0.55f * r, 0.085f * r, fillPaint)
        }
    }

    private fun drawNativeTree(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        strokePaint.color = darkColor; strokePaint.strokeWidth = 0.075f * r
        canvas.drawLine(cx - 0.34f * r, cy + 0.56f * r, cx + 0.34f * r, cy + 0.56f * r, strokePaint)
        strokePaint.strokeWidth = 0.12f * r
        canvas.drawLine(cx, cy + 0.54f * r, cx, cy - 0.06f * r, strokePaint)
        fillPaint.color = darkColor
        canvas.drawCircle(cx, cy - 0.26f * r, 0.27f * r, fillPaint)
        canvas.drawCircle(cx - 0.24f * r, cy - 0.08f * r, 0.23f * r, fillPaint)
        canvas.drawCircle(cx + 0.24f * r, cy - 0.08f * r, 0.23f * r, fillPaint)
        strokePaint.color = greenColor; strokePaint.strokeWidth = 0.045f * r
        canvas.drawLine(cx, cy + 0.14f * r, cx - 0.14f * r, cy - 0.05f * r, strokePaint)
        canvas.drawLine(cx, cy + 0.14f * r, cx + 0.14f * r, cy - 0.05f * r, strokePaint)
        fillPaint.color = greenColor
        canvas.drawCircle(cx, cy - 0.28f * r, 0.045f * r, fillPaint)
        canvas.drawCircle(cx - 0.24f * r, cy - 0.12f * r, 0.04f * r, fillPaint)
        canvas.drawCircle(cx + 0.24f * r, cy - 0.12f * r, 0.04f * r, fillPaint)
    }

    private fun drawNativePurimMask(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        fillPaint.color = darkColor
        val m = NativePath().apply {
            moveTo(cx, cy - 0.16f * r)
            cubicTo(cx + 0.22f * r, cy - 0.32f * r, cx + 0.54f * r, cy - 0.36f * r, cx + 0.66f * r, cy - 0.18f * r)
            cubicTo(cx + 0.62f * r, cy + 0.18f * r, cx + 0.34f * r, cy + 0.32f * r, cx + 0.14f * r, cy + 0.20f * r)
            quadTo(cx, cy + 0.10f * r, cx - 0.14f * r, cy + 0.20f * r)
            cubicTo(cx - 0.34f * r, cy + 0.32f * r, cx - 0.62f * r, cy + 0.18f * r, cx - 0.66f * r, cy - 0.18f * r)
            cubicTo(cx - 0.54f * r, cy - 0.36f * r, cx - 0.22f * r, cy - 0.32f * r, cx, cy - 0.16f * r)
            close()
        }
        canvas.drawPath(m, fillPaint)
        fillPaint.color = greenColor
        floatArrayOf(cx - 0.28f * r, cx + 0.28f * r).forEach { ex ->
            val ey = cy - 0.02f * r
            val eye = NativePath().apply {
                moveTo(ex - 0.15f * r, ey); quadTo(ex, ey - 0.11f * r, ex + 0.15f * r, ey)
                quadTo(ex, ey + 0.11f * r, ex - 0.15f * r, ey); close()
            }
            canvas.drawPath(eye, fillPaint)
        }
        fillPaint.color = darkColor
        val crown = NativePath().apply {
            moveTo(cx - 0.18f * r, cy - 0.32f * r); lineTo(cx - 0.10f * r, cy - 0.50f * r)
            lineTo(cx, cy - 0.38f * r); lineTo(cx + 0.10f * r, cy - 0.50f * r)
            lineTo(cx + 0.18f * r, cy - 0.32f * r); close()
        }
        canvas.drawPath(crown, fillPaint)
    }

    private fun drawNativePesach(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val gx = cx - 0.22f * r
        fillPaint.color = darkColor
        val cup = NativePath().apply {
            moveTo(gx - 0.24f * r, cy - 0.44f * r); lineTo(gx + 0.24f * r, cy - 0.44f * r)
            lineTo(gx + 0.20f * r, cy - 0.06f * r)
            cubicTo(gx + 0.16f * r, cy + 0.12f * r, gx - 0.16f * r, cy + 0.12f * r, gx - 0.20f * r, cy - 0.06f * r)
            close()
        }
        canvas.drawPath(cup, fillPaint)
        strokePaint.color = greenColor; strokePaint.strokeWidth = 0.042f * r
        canvas.drawLine(gx - 0.15f * r, cy - 0.30f * r, gx + 0.15f * r, cy - 0.30f * r, strokePaint)
        strokePaint.color = darkColor; strokePaint.strokeWidth = 0.085f * r
        canvas.drawLine(gx, cy + 0.08f * r, gx, cy + 0.48f * r, strokePaint)
        canvas.drawLine(gx - 0.20f * r, cy + 0.50f * r, gx + 0.20f * r, cy + 0.50f * r, strokePaint)

        val mx = cx + 0.30f * r; val my = cy + 0.16f * r; val mh = 0.28f * r
        canvas.drawRoundRect(NativeRectF(mx - mh, my - mh, mx + mh, my + mh), 0.06f * r, 0.06f * r, fillPaint)
        fillPaint.color = greenColor
        for (row in -1..1) for (col in -1..1) {
            canvas.drawCircle(mx + col * 0.14f * r, my + row * 0.14f * r, 0.032f * r, fillPaint)
        }
    }

    private fun drawNativeStarOfDavid(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        strokePaint.color = darkColor; strokePaint.strokeWidth = 0.082f * r
        canvas.drawLine(cx - 0.54f * r, cy - 0.52f * r, cx + 0.54f * r, cy - 0.52f * r, strokePaint)
        canvas.drawLine(cx - 0.54f * r, cy + 0.52f * r, cx + 0.54f * r, cy + 0.52f * r, strokePaint)
        val sr = 0.39f * r
        strokePaint.strokeWidth = 0.072f * r
        for (baseDeg in floatArrayOf(-90f, 90f)) {
            val tri = NativePath().apply {
                for (i in 0 until 3) {
                    val a = (baseDeg + i * 120.0) * PI / 180.0
                    val px = cx + (sr * cos(a)).toFloat(); val py = cy + (sr * sin(a)).toFloat()
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            canvas.drawPath(tri, strokePaint)
        }
    }

    private fun drawNativeBonfire(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val ly = cy + 0.44f * r
        strokePaint.color = darkColor; strokePaint.strokeWidth = 0.095f * r
        canvas.drawLine(cx - 0.44f * r, ly + 0.08f * r, cx + 0.44f * r, ly - 0.08f * r, strokePaint)
        canvas.drawLine(cx - 0.44f * r, ly - 0.08f * r, cx + 0.44f * r, ly + 0.08f * r, strokePaint)
        val fby = cy + 0.30f * r; val fh = 0.84f * r * flamePulse; val fw = 0.62f * r * flamePulse
        fillPaint.color = darkColor
        val outer = NativePath().apply {
            moveTo(cx, fby - fh)
            cubicTo(cx + fw * 0.62f, fby - fh * 0.56f, cx + fw * 0.64f, fby, cx, fby)
            cubicTo(cx - fw * 0.64f, fby, cx - fw * 0.62f, fby - fh * 0.56f, cx, fby - fh)
            close()
        }
        canvas.drawPath(outer, fillPaint)
        val inh = fh * 0.48f; val inw = fw * 0.42f; val inby = fby - 0.08f * r
        fillPaint.color = greenColor
        val inner = NativePath().apply {
            moveTo(cx, inby - inh)
            cubicTo(cx + inw * 0.60f, inby - inh * 0.45f, cx + inw * 0.55f, inby, cx, inby)
            cubicTo(cx - inw * 0.55f, inby, cx - inw * 0.60f, inby - inh * 0.45f, cx, inby - inh)
            close()
        }
        canvas.drawPath(inner, fillPaint)
    }

    private fun drawNativeShavuot(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val tw = 0.25f * r; val th = 0.54f * r; val gap = 0.04f * r; val topY = cy - 0.28f * r
        floatArrayOf(cx - gap / 2f - tw, cx + gap / 2f).forEach { lx ->
            val arch = tw / 2f
            fillPaint.color = darkColor
            val p = NativePath().apply {
                moveTo(lx, topY + th); lineTo(lx, topY + arch)
                arcTo(NativeRectF(lx, topY, lx + tw, topY + tw), 180f, 180f, false)
                lineTo(lx + tw, topY + th); close()
            }
            canvas.drawPath(p, fillPaint)
            strokePaint.color = greenColor; strokePaint.strokeWidth = 0.036f * r
            for (i in 0 until 3) {
                val ly = topY + arch + 0.06f * r + i * 0.11f * r
                canvas.drawLine(lx + 0.05f * r, ly, lx + tw - 0.05f * r, ly, strokePaint)
            }
        }
        strokePaint.color = darkColor; strokePaint.strokeWidth = 0.055f * r
        fillPaint.color = darkColor
        for (dir in floatArrayOf(-1f, 1f)) {
            val stalk = NativePath().apply {
                moveTo(cx + dir * 0.18f * r, cy + 0.50f * r)
                quadTo(cx + dir * 0.56f * r, cy + 0.16f * r, cx + dir * 0.48f * r, cy - 0.42f * r)
            }
            canvas.drawPath(stalk, strokePaint)
            for (k in 0 until 4) {
                val t = k / 3f
                val gx = cx + dir * (0.48f + (1f - t) * 0.05f) * r
                val gy = cy - 0.36f * r + k * 0.17f * r
                canvas.drawOval(NativeRectF(gx - 0.075f * r, gy - 0.045f * r, gx + 0.075f * r, gy + 0.045f * r), fillPaint)
            }
        }
    }

    private fun drawNativeTuBav(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        fillPaint.color = darkColor
        val heart = NativePath().apply {
            moveTo(cx, cy + 0.52f * r)
            cubicTo(cx - 0.68f * r, cy + 0.14f * r, cx - 0.64f * r, cy - 0.44f * r, cx - 0.24f * r, cy - 0.44f * r)
            cubicTo(cx - 0.08f * r, cy - 0.44f * r, cx, cy - 0.30f * r, cx, cy - 0.22f * r)
            cubicTo(cx, cy - 0.30f * r, cx + 0.08f * r, cy - 0.44f * r, cx + 0.24f * r, cy - 0.44f * r)
            cubicTo(cx + 0.64f * r, cy - 0.44f * r, cx + 0.68f * r, cy + 0.14f * r, cx, cy + 0.52f * r)
            close()
        }
        canvas.drawPath(heart, fillPaint)
        strokePaint.color = greenColor; strokePaint.strokeWidth = 0.065f * r
        val w1 = NativePath().apply { moveTo(cx - 0.28f * r, cy - 0.06f * r); quadTo(cx, cy - 0.18f * r, cx + 0.28f * r, cy - 0.03f * r) }
        canvas.drawPath(w1, strokePaint)
        strokePaint.strokeWidth = 0.055f * r
        val w2 = NativePath().apply { moveTo(cx - 0.20f * r, cy + 0.12f * r); quadTo(cx, cy + 0.02f * r, cx + 0.20f * r, cy + 0.15f * r) }
        canvas.drawPath(w2, strokePaint)
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        strokePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: NativeColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}


/**
 * Pure Native Android Splash View (Zero Jetpack Compose / Zero Recomposer / Zero ViewModel Overhead!):
 * Draws the exact centered 152.dp dynamic holiday or classic logo on Frame 1 in < 1ms so Android 12+
 * immediately dismisses its StartingWindow instead of holding a black screen while Compose initializes.
 */
class SonifyNativeSplashView(
    context: Context,
    private val info: ActiveHolidayInfo,
    logoSizeDp: Float = 152f,
    private val onFirstFramePainted: () -> Unit
) : View(context) {

    private val splashDrawable = SonifyInstantSplashDrawable(context, info, logoSizeDp)
    private var notifiedFirstFrame = false
    private var flameAnimator: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        splashDrawable.setBounds(0, 0, w, h)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (info.holiday == JewishHolidayType.HANUKKAH || info.holiday == JewishHolidayType.LAG_BAOMER) {
            flameAnimator?.cancel()
            flameAnimator = ValueAnimator.ofFloat(0.96f, 1.05f).apply {
                duration = 820L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { anim ->
                    splashDrawable.flamePulse = (anim.animatedValue as? Float) ?: 1f
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        flameAnimator?.cancel()
        flameAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: NativeCanvas) {
        if (splashDrawable.bounds.width() != width || splashDrawable.bounds.height() != height) {
            splashDrawable.setBounds(0, 0, width, height)
        }
        splashDrawable.draw(canvas)
        if (!notifiedFirstFrame) {
            notifiedFirstFrame = true
            post { onFirstFramePainted() }
        }
    }
}
