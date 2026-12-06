@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val HolidayBrandGreen = Color(0xFF1DB954)
private val HolidayCutoutBlack = Color(0xFF121212)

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
            initialValue = 0.94f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "flame_scale"
        ).value
    } else 1f

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val r = minOf(w, h) / 2f
        val cx = w / 2f
        val cy = h / 2f

        // Base Signature Green Circle (#1DB954)
        drawCircle(
            color = HolidayBrandGreen,
            radius = r,
            center = Offset(cx, cy)
        )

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
    val prefs = remember(context) { JewishHolidayCalendarEngine.ensurePrefsLoaded(context) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(HolidayCutoutBlack)
            .then(if (onDismissClick != null) Modifier.clickable(onClick = onDismissClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            SonifyDynamicBrandLogo(
                size = logoSize,
                holidayOverride = info,
                animateFlames = true
            )
            val sub = info.subtitle(isEn)
            if (showGreetingText && prefs.showHolidayGreetingOnSplash && info.holiday != JewishHolidayType.REGULAR && sub.isNotBlank()) {
                Spacer(Modifier.height(22.dp))
                Text(
                    text = sub,
                    color = SpotifyWhite.copy(alpha = 0.88f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            }
        }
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
 * Exact Chanukiah Vector:
 * - Elevated central Shamash stem + rounded pedestal base
 * - 4 concentric semicircular U-branches on left & right (8 branches + 1 Shamash)
 * - Flames light up from RIGHT to LEFT as `candlesLit` grows from 1 to 8 (+ Shamash always lit!)
 */
private fun DrawScope.drawHanukkahChanukiah(
    cx: Float,
    cy: Float,
    r: Float,
    candlesLit: Int,
    flamePulse: Float
) {
    val strokeW = 0.078f * r
    val arcCenterY = cy - 0.16f * r
    val shamashTopY = cy - 0.28f * r
    val baseY = cy + 0.58f * r

    val branchRadii = listOf(0.165f * r, 0.315f * r, 0.465f * r, 0.615f * r)

    // 1. Four concentric U-shaped branches
    branchRadii.forEach { br ->
        drawArc(
            color = HolidayCutoutBlack,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(cx - br, arcCenterY - br),
            size = Size(br * 2f, br * 2f),
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
    }

    // 2. Central Shamash stem (rises above the 8 side branches)
    drawLine(
        color = HolidayCutoutBlack,
        start = Offset(cx, shamashTopY),
        end = Offset(cx, baseY),
        strokeWidth = strokeW * 1.15f,
        cap = StrokeCap.Round
    )

    // 3. Rounded pedestal base
    val basePath = Path().apply {
        moveTo(cx - 0.25f * r, baseY + 0.04f * r)
        lineTo(cx + 0.25f * r, baseY + 0.04f * r)
        lineTo(cx + 0.21f * r, baseY - 0.05f * r)
        lineTo(cx - 0.21f * r, baseY - 0.05f * r)
        close()
    }
    drawPath(basePath, HolidayCutoutBlack)
    drawRoundRect(
        color = HolidayCutoutBlack,
        topLeft = Offset(cx - 0.25f * r, baseY - 0.03f * r),
        size = Size(0.50f * r, 0.095f * r),
        cornerRadius = CornerRadius(0.045f * r, 0.045f * r)
    )

    // 4. Shamash Flame (ALWAYS lit during Hanukkah)
    drawTeardropFlame(
        tipBaseX = cx,
        tipBaseY = shamashTopY - 0.06f * r,
        width = 0.125f * r * flamePulse,
        height = 0.19f * r * flamePulse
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
            tipBaseY = arcCenterY - 0.06f * r,
            width = 0.11f * r * flamePulse,
            height = 0.165f * r * flamePulse
        )
    }
}

private fun DrawScope.drawTeardropFlame(tipBaseX: Float, tipBaseY: Float, width: Float, height: Float) {
    val halfW = width / 2f
    val topY = tipBaseY - height
    val outer = Path().apply {
        moveTo(tipBaseX, topY)
        cubicTo(
            tipBaseX + halfW * 1.15f, tipBaseY - height * 0.42f,
            tipBaseX + halfW * 1.08f, tipBaseY,
            tipBaseX, tipBaseY
        )
        cubicTo(
            tipBaseX - halfW * 1.08f, tipBaseY,
            tipBaseX - halfW * 1.15f, tipBaseY - height * 0.42f,
            tipBaseX, topY
        )
        close()
    }
    drawPath(outer, HolidayCutoutBlack)

    val innerH = height * 0.46f
    val innerHalfW = halfW * 0.42f
    val innerBaseY = tipBaseY - height * 0.14f
    val innerTopY = innerBaseY - innerH
    val inner = Path().apply {
        moveTo(tipBaseX, innerTopY)
        cubicTo(
            tipBaseX + innerHalfW * 1.1f, innerBaseY - innerH * 0.35f,
            tipBaseX + innerHalfW, innerBaseY,
            tipBaseX, innerBaseY
        )
        cubicTo(
            tipBaseX - innerHalfW, innerBaseY,
            tipBaseX - innerHalfW * 1.1f, innerBaseY - innerH * 0.35f,
            tipBaseX, innerTopY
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
    val isEn = str.isEn
    val scope = rememberCoroutineScope()

    val prefs by JewishHolidayCalendarEngine.prefs.collectAsState()
    val activeInfo by JewishHolidayCalendarEngine.activeInfo.collectAsState()
    var isSyncing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        JewishHolidayCalendarEngine.resolveActiveHolidayNow(context)
        JewishHolidayCalendarEngine.syncFromHebcalAsync(context)
    }

    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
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
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(SpotifyCard)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            str.t("הצג ברכת חג ומספר נר בפתיחה", "Show Holiday Greeting & Candle Count"),
                            color = SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            str.t("מופיע בעדינות מתחת לסמל רק ביום החג", "Appears subtly under the logo only on holiday days"),
                            color = SpotifySubtle,
                            fontSize = 11.sp
                        )
                    }
                    Switch(
                        checked = prefs.showHolidayGreetingOnSplash,
                        onCheckedChange = { show ->
                            JewishHolidayCalendarEngine.updatePrefs(context) { it.copy(showHolidayGreetingOnSplash = show) }
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                    )
                }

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
