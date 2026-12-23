@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas as NativeCanvas
import android.graphics.ColorFilter as NativeColorFilter
import android.graphics.LinearGradient as NativeLinearGradient
import android.graphics.Paint as NativePaint
import android.graphics.Path as NativePath
import android.graphics.PixelFormat
import android.graphics.RadialGradient as NativeRadialGradient
import android.graphics.RectF as NativeRectF
import android.graphics.Shader as NativeShader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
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
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// OmniBeat 3D Liquid-Glass Palette (Pink -> Violet -> Cyan-Blue)
private val OmniGlassPink = Color(0xFFFF4D9E)
private val OmniGlassMagenta = Color(0xFFE03A9A)
private val OmniGlassViolet = Color(0xFF7E57E2)
private val OmniGlassBlue = Color(0xFF2FA9F5)
private val OmniGlassCyan = Color(0xFF56E2FF)
private val OmniGlassDarkCore = Color(0xFF151026)
private val OmniSplashCanvasBg = Color(0xFF101211)
private val OmniShadowTint = Color(0x70060412)
private val OmniGlassHighlight = Color(0xF5FFFFFF)

/**
 * Drop-in OmniBeat Launch Logo that automatically renders the active Jewish holiday icon
 * in the signature 3D Liquid-Glass Pink-to-Blue orb aesthetic (including exact Hanukkah
 * candle count 1..8 from right to left + Shamash with glowing animated flames!),
 * or the signature round 3D liquid-glass OmniBeat logo on regular days.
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

    if (resolvedInfo.holiday == JewishHolidayType.REGULAR) {
        Image(
            painter = painterResource(id = R.drawable.splash_logo_round),
            contentDescription = "OmniBeat",
            contentScale = ContentScale.Fit,
            modifier = modifier.size(size)
        )
        return
    }

    val flamePulse = if (animateFlames && (resolvedInfo.holiday == JewishHolidayType.HANUKKAH || resolvedInfo.holiday == JewishHolidayType.LAG_BAOMER)) {
        val infinite = rememberInfiniteTransition(label = "holiday_flame_pulse")
        infinite.animateFloat(
            initialValue = 0.96f,
            targetValue = 1.07f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 820, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "flame_scale"
        ).value
    } else 1f

    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val fullR = minOf(w, h) / 2f
        val orbR = fullR * 0.87f
        val cx = w / 2f
        val cy = h / 2f

        // 1. 3D Liquid-Glass OmniBeat Orb Base (Pink top-left -> Violet -> Cyan-Blue bottom-right)
        drawOmniBeatLiquidGlassOrb(cx, cy, orbR, fullR)

        // 2. Sculpted 3D Liquid-Glass Holiday Symbol inside the orb
        when (resolvedInfo.holiday) {
            JewishHolidayType.REGULAR -> drawOmniGlassPlayTriangle(cx, cy, orbR)
            JewishHolidayType.HANUKKAH -> drawHanukkahChanukiahGlass(cx, cy, orbR, resolvedInfo.hanukkahCandles.coerceIn(1, 8), flamePulse)
            JewishHolidayType.ROSH_HASHANAH -> drawRoshHashanahShofarGlass(cx, cy, orbR)
            JewishHolidayType.YOM_KIPPUR -> drawYomKippurTabletsGlass(cx, cy, orbR)
            JewishHolidayType.SUKKOT -> drawSukkotFourSpeciesGlass(cx, cy, orbR)
            JewishHolidayType.SIMCHAT_TORAH -> drawSimchatTorahScrollGlass(cx, cy, orbR)
            JewishHolidayType.TU_BISHVAT -> drawTuBishvatTreeGlass(cx, cy, orbR)
            JewishHolidayType.PURIM -> drawPurimMaskGlass(cx, cy, orbR)
            JewishHolidayType.PESACH -> drawPesachGobletAndMatzahGlass(cx, cy, orbR)
            JewishHolidayType.YOM_HAATZMAUT -> drawYomHaAtzmautStarOfDavidGlass(cx, cy, orbR)
            JewishHolidayType.LAG_BAOMER -> drawLagBaOmerBonfireGlass(cx, cy, orbR, flamePulse)
            JewishHolidayType.SHAVUOT -> drawShavuotTabletsAndWheatGlass(cx, cy, orbR)
            JewishHolidayType.TU_BAV -> drawTuBavMusicalHeartGlass(cx, cy, orbR)
        }

        // 3. Final glossy glass dome reflection & crisp Fresnel rim over the orb
        drawOmniBeatGlassSpecularOverlay(cx, cy, orbR)
    }
}

/**
 * Full-Screen Splash Overlay matching OmniBeat's obsidian #101211 opening screen:
 * - Centered round 3D liquid-glass logo (or today's surprise 3D liquid-glass holiday logo!)
 * - 3D liquid-glass slogan ("Every Sound. One Place.") anchored cleanly at the bottom of the screen.
 */
@Composable
fun SonifyHolidaySplashOverlay(
    modifier: Modifier = Modifier,
    logoSize: Dp = 216.dp,
    holidayOverride: ActiveHolidayInfo? = null,
    isEn: Boolean = false,
    showGreetingText: Boolean = true,
    onDismissClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val info = holidayOverride ?: remember(context) {
        JewishHolidayCalendarEngine.resolveActiveHolidayNow(context)
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(OmniSplashCanvasBg)
            .then(if (onDismissClick != null) Modifier.clickable(onClick = onDismissClick) else Modifier)
    ) {
        SonifyDynamicBrandLogo(
            size = logoSize,
            holidayOverride = info,
            animateFlames = true,
            modifier = Modifier.align(Alignment.Center)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 32.dp)
                .padding(bottom = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showGreetingText && info.holiday != JewishHolidayType.REGULAR) {
                val greet = info.subtitle(isEn).ifBlank { info.holiday.greeting(isEn) }
                if (greet.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        OmniGlassPink.copy(alpha = 0.22f),
                                        OmniGlassViolet.copy(alpha = 0.24f),
                                        OmniGlassBlue.copy(alpha = 0.22f)
                                    )
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = greet,
                            color = Color.White.copy(alpha = 0.94f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Image(
                painter = painterResource(id = R.drawable.splash_slogan),
                contentDescription = "Every Sound. One Place.",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(0.78f)
            )
        }
    }
}

// =====================================================================
// 3D LIQUID-GLASS ORB & SCULPTED GLASS PRIMITIVES (COMPOSE)
// =====================================================================

private fun DrawScope.drawOmniBeatLiquidGlassOrb(cx: Float, cy: Float, r: Float, fullR: Float) {
    // Dual-sided ambient neon aura (pink top-left, cyan-blue bottom-right)
    drawCircle(
        brush = Brush.radialGradient(
            0f to OmniGlassPink.copy(alpha = 0.34f),
            0.55f to OmniGlassMagenta.copy(alpha = 0.14f),
            1f to Color.Transparent,
            center = Offset(cx - r * 0.28f, cy - r * 0.28f),
            radius = fullR * 0.96f
        ),
        radius = fullR,
        center = Offset(cx, cy)
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to OmniGlassCyan.copy(alpha = 0.34f),
            0.55f to OmniGlassBlue.copy(alpha = 0.14f),
            1f to Color.Transparent,
            center = Offset(cx + r * 0.30f, cy + r * 0.30f),
            radius = fullR * 0.96f
        ),
        radius = fullR,
        center = Offset(cx, cy)
    )

    // Deep translucent glass base sphere
    drawCircle(
        brush = Brush.linearGradient(
            0f to Color(0xFF2A1436),
            0.5f to OmniGlassDarkCore,
            1f to Color(0xFF0E213C),
            start = Offset(cx - r, cy - r),
            end = Offset(cx + r, cy + r)
        ),
        radius = r,
        center = Offset(cx, cy)
    )

    // Internal vibrant pink-to-blue liquid-glass light pools
    drawCircle(
        brush = Brush.radialGradient(
            0f to OmniGlassPink.copy(alpha = 0.78f),
            0.48f to OmniGlassMagenta.copy(alpha = 0.36f),
            1f to Color.Transparent,
            center = Offset(cx - r * 0.44f, cy - r * 0.40f),
            radius = r * 1.05f
        ),
        radius = r,
        center = Offset(cx, cy)
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to OmniGlassCyan.copy(alpha = 0.76f),
            0.46f to OmniGlassBlue.copy(alpha = 0.34f),
            1f to Color.Transparent,
            center = Offset(cx + r * 0.46f, cy + r * 0.44f),
            radius = r * 1.05f
        ),
        radius = r,
        center = Offset(cx, cy)
    )
    drawCircle(
        brush = Brush.radialGradient(
            0f to OmniGlassViolet.copy(alpha = 0.42f),
            0.7f to Color.Transparent,
            center = Offset(cx, cy),
            radius = r * 0.95f
        ),
        radius = r,
        center = Offset(cx, cy)
    )

    // Signature concentric etched glass soundwave rings inside the orb
    val ringBrush = Brush.linearGradient(
        colors = listOf(
            Color(0x66FFC4E3),
            Color(0x36FFFFFF),
            Color(0x669CEBFF)
        ),
        start = Offset(cx - r, cy - r),
        end = Offset(cx + r, cy + r)
    )
    listOf(0.87f, 0.76f, 0.65f, 0.54f).forEachIndexed { idx, frac ->
        drawCircle(
            brush = ringBrush,
            radius = r * frac,
            center = Offset(cx, cy),
            style = Stroke(width = r * (0.017f - idx * 0.002f))
        )
    }
}

private fun DrawScope.drawOmniBeatGlassSpecularOverlay(cx: Float, cy: Float, r: Float) {
    // Upper glossy curved glass reflection dome
    val domeRect = Rect(cx - r * 0.78f, cy - r * 0.90f, cx + r * 0.78f, cy - r * 0.06f)
    drawOval(
        brush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.28f),
            0.55f to Color.White.copy(alpha = 0.07f),
            1f to Color.Transparent,
            startY = domeRect.top,
            endY = domeRect.bottom
        ),
        topLeft = Offset(domeRect.left, domeRect.top),
        size = Size(domeRect.width, domeRect.height)
    )

    // Bright top-left wet-glass specular glint
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.72f),
            0.42f to Color(0x88FFD6EC),
            1f to Color.Transparent,
            center = Offset(cx - r * 0.56f, cy - r * 0.56f),
            radius = r * 0.28f
        ),
        radius = r * 0.28f,
        center = Offset(cx - r * 0.56f, cy - r * 0.56f)
    )

    // Outer 3D liquid-glass bevel rim (pink -> white -> violet -> cyan)
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(
                Color(0xF0FFD0EA),
                OmniGlassPink.copy(alpha = 0.85f),
                OmniGlassViolet.copy(alpha = 0.62f),
                OmniGlassCyan.copy(alpha = 0.92f),
                Color(0xE8D8F7FF)
            ),
            start = Offset(cx - r, cy - r),
            end = Offset(cx + r, cy + r)
        ),
        radius = r - r * 0.018f,
        center = Offset(cx, cy),
        style = Stroke(width = r * 0.036f)
    )

    // Crisp inner glass Fresnel hairline
    drawCircle(
        brush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.65f),
                Color.Transparent,
                Color.White.copy(alpha = 0.45f)
            ),
            start = Offset(cx - r, cy - r),
            end = Offset(cx + r, cy + r)
        ),
        radius = r - r * 0.055f,
        center = Offset(cx, cy),
        style = Stroke(width = r * 0.012f)
    )
}

private fun glassFillBrush(cx: Float, cy: Float, r: Float): Brush = Brush.linearGradient(
    colors = listOf(
        Color(0xCCFFE0F1),
        Color(0xB8E4C7FF),
        Color(0xCCBCEEFF)
    ),
    start = Offset(cx - r * 0.65f, cy - r * 0.65f),
    end = Offset(cx + r * 0.65f, cy + r * 0.65f)
)

private fun glassRimBrush(cx: Float, cy: Float, r: Float): Brush = Brush.linearGradient(
    colors = listOf(
        OmniGlassHighlight,
        Color(0xE6FFD1EC),
        Color(0xD8D7B8FF),
        Color(0xF5B5ECFF)
    ),
    start = Offset(cx - r * 0.65f, cy - r * 0.65f),
    end = Offset(cx + r * 0.65f, cy + r * 0.65f)
)

/**
 * Renders any filled holiday vector path as sculpted 3D translucent liquid glass
 * (drop shadow + frosted pink-to-blue glass fill + bright bevel outline + top-left specular sheen).
 */
private fun DrawScope.drawGlassFilledPath(path: Path, cx: Float, cy: Float, r: Float, rimFrac: Float = 0.034f) {
    val shadowOff = r * 0.032f
    withTransform({ translate(left = shadowOff, top = shadowOff * 1.25f) }) {
        drawPath(path, color = OmniShadowTint)
    }
    drawPath(path, brush = glassFillBrush(cx, cy, r))
    drawPath(
        path = path,
        brush = glassRimBrush(cx, cy, r),
        style = Stroke(width = r * rimFrac, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

/**
 * Renders any stroked holiday path (Chanukiah branches, Star of David, stalks, sound waves)
 * as a 3D translucent glass tube with shadow, frosted core, and specular highlight line.
 */
private fun DrawScope.drawGlassStrokePath(path: Path, cx: Float, cy: Float, r: Float, strokeWidth: Float) {
    val shadowOff = r * 0.026f
    withTransform({ translate(left = shadowOff, top = shadowOff * 1.2f) }) {
        drawPath(
            path = path,
            color = OmniShadowTint,
            style = Stroke(width = strokeWidth * 1.15f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
    drawPath(
        path = path,
        brush = glassFillBrush(cx, cy, r),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = path,
        brush = glassRimBrush(cx, cy, r),
        style = Stroke(width = strokeWidth * 0.36f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

private fun DrawScope.drawGlassLine(start: Offset, end: Offset, cx: Float, cy: Float, r: Float, strokeWidth: Float) {
    val p = Path().apply {
        moveTo(start.x, start.y)
        lineTo(end.x, end.y)
    }
    drawGlassStrokePath(p, cx, cy, r, strokeWidth)
}

private fun DrawScope.drawGlassCircle(center: Offset, radius: Float, cx: Float, cy: Float, r: Float) {
    val shadowOff = r * 0.028f
    drawCircle(OmniShadowTint, radius = radius, center = Offset(center.x + shadowOff, center.y + shadowOff * 1.2f))
    drawCircle(brush = glassFillBrush(cx, cy, r), radius = radius, center = center)
    drawCircle(brush = glassRimBrush(cx, cy, r), radius = radius, center = center, style = Stroke(width = r * 0.028f))
}

private fun DrawScope.drawGlassOval(topLeft: Offset, size: Size, cx: Float, cy: Float, r: Float) {
    val shadowOff = r * 0.028f
    drawOval(OmniShadowTint, topLeft = Offset(topLeft.x + shadowOff, topLeft.y + shadowOff * 1.2f), size = size)
    drawOval(brush = glassFillBrush(cx, cy, r), topLeft = topLeft, size = size)
    drawOval(brush = glassRimBrush(cx, cy, r), topLeft = topLeft, size = size, style = Stroke(width = r * 0.028f))
}

private fun DrawScope.drawGlassInnerCarvingLine(start: Offset, end: Offset, strokeWidth: Float) {
    drawLine(
        color = Color(0x70140E26),
        start = start,
        end = end,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round
    )
    drawLine(
        color = Color(0x88FFFFFF),
        start = Offset(start.x, start.y - strokeWidth * 0.25f),
        end = Offset(end.x, end.y - strokeWidth * 0.25f),
        strokeWidth = strokeWidth * 0.32f,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawGlassGlowingFlame(tipBaseX: Float, tipBaseY: Float, width: Float, height: Float) {
    val halfW = width / 2f
    val topY = tipBaseY - height
    val midY = tipBaseY - height * 0.45f

    // Warm radiant flame aura
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color(0x99FFD56B),
            0.48f to Color(0x55FF6FB5),
            1f to Color.Transparent,
            center = Offset(tipBaseX, midY),
            radius = height * 0.95f
        ),
        radius = height * 0.95f,
        center = Offset(tipBaseX, midY)
    )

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
    drawPath(
        path = outer,
        brush = Brush.verticalGradient(
            0f to Color(0xFFFFF6CC),
            0.42f to Color(0xFFFFBE55),
            0.85f to Color(0xFFFF5BA8),
            1f to Color(0xCC9C6CFF),
            startY = topY,
            endY = tipBaseY
        )
    )
    drawPath(
        path = outer,
        color = Color.White.copy(alpha = 0.85f),
        style = Stroke(width = width * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    // Bright incandescent inner core
    val inH = height * 0.52f
    val inHw = halfW * 0.48f
    val inner = Path().apply {
        moveTo(tipBaseX, tipBaseY - inH)
        cubicTo(tipBaseX + inHw, tipBaseY - inH * 0.35f, tipBaseX + inHw, tipBaseY - height * 0.04f, tipBaseX, tipBaseY - height * 0.04f)
        cubicTo(tipBaseX - inHw, tipBaseY - height * 0.04f, tipBaseX - inHw, tipBaseY - inH * 0.35f, tipBaseX, tipBaseY - inH)
        close()
    }
    drawPath(inner, color = Color(0xFFFFFCEB))
}

// =====================================================================
// 12 JEWISH HOLIDAY SYMBOLS IN 3D LIQUID-GLASS OMNIBEAT DESIGN
// =====================================================================

private fun DrawScope.drawOmniGlassPlayTriangle(cx: Float, cy: Float, r: Float) {
    val p = Path().apply {
        moveTo(cx - 0.24f * r, cy - 0.34f * r)
        lineTo(cx + 0.34f * r, cy)
        lineTo(cx - 0.24f * r, cy + 0.34f * r)
        close()
    }
    drawGlassStrokePath(p, cx, cy, r, strokeWidth = 0.095f * r)
}

/**
 * Hanukkah: 3D Liquid-Glass Chanukiah with 4 concentric U-branches, elevated Shamash stem,
 * sculpted pedestal base, and glowing animated flames lighting RIGHT -> LEFT (1..8) + Shamash.
 */
private fun DrawScope.drawHanukkahChanukiahGlass(
    cx: Float,
    cy: Float,
    r: Float,
    candlesLit: Int,
    flamePulse: Float
) {
    val strokeW = 0.072f * r
    val arcCenterY = cy - 0.140f * r
    val branchTopY = cy - 0.265f * r
    val shamashTopY = cy - 0.365f * r
    val baseTopY = cy + 0.640f * r
    val baseBotY = cy + 0.715f * r

    val branchRadii = listOf(
        0.155f * r,
        0.310f * r,
        0.465f * r,
        0.620f * r
    )

    // 1. Four concentric 3D glass U-branches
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
        drawGlassStrokePath(uPath, cx, cy, r, strokeW)
    }

    // 2. Central elevated Shamash stem
    drawGlassLine(Offset(cx, shamashTopY), Offset(cx, baseTopY + 0.02f * r), cx, cy, r, strokeW)

    // 3. Sculpted glass pedestal base
    val basePath = Path().apply {
        moveTo(cx - 0.250f * r, baseBotY)
        quadraticBezierTo(cx - 0.232f * r, baseTopY, cx - 0.180f * r, baseTopY)
        lineTo(cx + 0.180f * r, baseTopY)
        quadraticBezierTo(cx + 0.232f * r, baseTopY, cx + 0.250f * r, baseBotY)
        close()
    }
    drawGlassFilledPath(basePath, cx, cy, r, rimFrac = 0.028f)

    // 4. Shamash Flame (ALWAYS lit during Hanukkah)
    drawGlassGlowingFlame(
        tipBaseX = cx,
        tipBaseY = cy - 0.445f * r,
        width = 0.132f * r * flamePulse,
        height = 0.195f * r * flamePulse
    )

    // 5. Candles 1..8 light strictly RIGHT -> LEFT (1st candle on far right!)
    val candleOrderX = listOf(
        cx + branchRadii[3],
        cx + branchRadii[2],
        cx + branchRadii[1],
        cx + branchRadii[0],
        cx - branchRadii[0],
        cx - branchRadii[1],
        cx - branchRadii[2],
        cx - branchRadii[3]
    )
    val count = candlesLit.coerceIn(1, 8)
    for (i in 0 until count) {
        drawGlassGlowingFlame(
            tipBaseX = candleOrderX[i],
            tipBaseY = cy - 0.340f * r,
            width = 0.125f * r * flamePulse,
            height = 0.186f * r * flamePulse
        )
    }
}

/**
 * Rosh Hashanah: 3D Liquid-Glass Shofar + 3 curved sound waves
 */
private fun DrawScope.drawRoshHashanahShofarGlass(cx: Float, cy: Float, r: Float) {
    val shofar = Path().apply {
        moveTo(cx - 0.56f * r, cy + 0.28f * r)
        cubicTo(
            cx - 0.30f * r, cy + 0.26f * r,
            cx - 0.04f * r, cy + 0.16f * r,
            cx + 0.14f * r, cy - 0.28f * r
        )
        lineTo(cx + 0.36f * r, cy - 0.08f * r)
        cubicTo(
            cx + 0.14f * r, cy + 0.30f * r,
            cx - 0.20f * r, cy + 0.42f * r,
            cx - 0.54f * r, cy + 0.37f * r
        )
        close()
    }
    drawGlassFilledPath(shofar, cx, cy, r)

    val wcx = cx + 0.20f * r
    val wcy = cy - 0.18f * r
    listOf(0.18f * r, 0.31f * r, 0.44f * r).forEachIndexed { idx, wr ->
        val arcPath = Path().apply {
            arcTo(Rect(wcx - wr, wcy - wr, wcx + wr, wcy + wr), -68f, 78f, true)
        }
        drawGlassStrokePath(arcPath, cx, cy, r, (0.062f - idx * 0.008f) * r)
    }
}

/**
 * Yom Kippur: 3D Liquid-Glass Tablets of the Law (לוחות הברית)
 */
private fun DrawScope.drawYomKippurTabletsGlass(cx: Float, cy: Float, r: Float) {
    val tabletW = 0.39f * r
    val tabletH = 0.80f * r
    val gap = 0.06f * r
    val topY = cy - 0.41f * r

    fun drawSingleTablet(leftX: Float) {
        val archR = tabletW / 2f
        val p = Path().apply {
            moveTo(leftX, topY + tabletH)
            lineTo(leftX, topY + archR)
            arcTo(Rect(leftX, topY, leftX + tabletW, topY + tabletW), 180f, 180f, false)
            lineTo(leftX + tabletW, topY + tabletH)
            close()
        }
        drawGlassFilledPath(p, cx, cy, r)

        for (row in 0 until 5) {
            val ly = topY + archR + 0.06f * r + row * 0.115f * r
            drawGlassInnerCarvingLine(
                Offset(leftX + 0.09f * r, ly),
                Offset(leftX + tabletW - 0.09f * r, ly),
                0.042f * r
            )
        }
    }

    drawSingleTablet(cx - gap / 2f - tabletW)
    drawSingleTablet(cx + gap / 2f)
}

/**
 * Sukkot: 3D Liquid-Glass Lulav & Etrog
 */
private fun DrawScope.drawSukkotFourSpeciesGlass(cx: Float, cy: Float, r: Float) {
    val lulavX = cx - 0.14f * r
    drawGlassLine(Offset(lulavX, cy - 0.54f * r), Offset(lulavX, cy + 0.52f * r), cx, cy, r, 0.075f * r)
    val frondYs = listOf(-0.30f, -0.13f, 0.04f, 0.21f)
    frondYs.forEachIndexed { idx, fy ->
        val yPos = cy + fy * r
        val span = (0.22f + idx * 0.032f) * r
        val rise = 0.17f * r
        drawGlassLine(Offset(lulavX, yPos), Offset(lulavX - span, yPos - rise), cx, cy, r, 0.056f * r)
        drawGlassLine(Offset(lulavX, yPos), Offset(lulavX + span, yPos - rise), cx, cy, r, 0.056f * r)
    }

    val ex = cx + 0.33f * r
    val ey = cy + 0.22f * r
    drawGlassOval(Offset(ex - 0.18f * r, ey - 0.24f * r), Size(0.36f * r, 0.48f * r), cx, cy, r)
    drawGlassCircle(Offset(ex, ey - 0.26f * r), 0.044f * r, cx, cy, r)
}

/**
 * Simchat Torah: 3D Liquid-Glass Open Torah Scroll
 */
private fun DrawScope.drawSimchatTorahScrollGlass(cx: Float, cy: Float, r: Float) {
    val leftRodX = cx - 0.42f * r
    val rightRodX = cx + 0.42f * r
    val scrollTop = cy - 0.34f * r
    val scrollBot = cy + 0.34f * r

    val body = Path().apply {
        addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                leftRodX, scrollTop, rightRodX, scrollBot,
                CornerRadius(0.06f * r, 0.06f * r)
            )
        )
    }
    drawGlassFilledPath(body, cx, cy, r)
    for (row in 0 until 4) {
        val ly = scrollTop + 0.15f * r + row * 0.13f * r
        drawGlassInnerCarvingLine(Offset(cx - 0.24f * r, ly), Offset(cx + 0.24f * r, ly), 0.040f * r)
    }

    listOf(leftRodX, rightRodX).forEach { rx ->
        drawGlassLine(Offset(rx, cy - 0.54f * r), Offset(rx, cy + 0.54f * r), cx, cy, r, 0.095f * r)
        drawGlassCircle(Offset(rx, cy - 0.54f * r), 0.075f * r, cx, cy, r)
        drawGlassCircle(Offset(rx, cy + 0.54f * r), 0.075f * r, cx, cy, r)
    }
}

/**
 * Tu BiShvat: 3D Liquid-Glass Blossoming Almond Tree
 */
private fun DrawScope.drawTuBishvatTreeGlass(cx: Float, cy: Float, r: Float) {
    drawGlassLine(Offset(cx - 0.32f * r, cy + 0.54f * r), Offset(cx + 0.32f * r, cy + 0.54f * r), cx, cy, r, 0.065f * r)
    drawGlassLine(Offset(cx, cy + 0.52f * r), Offset(cx, cy - 0.04f * r), cx, cy, r, 0.105f * r)
    drawGlassCircle(Offset(cx - 0.23f * r, cy - 0.08f * r), 0.22f * r, cx, cy, r)
    drawGlassCircle(Offset(cx + 0.23f * r, cy - 0.08f * r), 0.22f * r, cx, cy, r)
    drawGlassCircle(Offset(cx, cy - 0.26f * r), 0.25f * r, cx, cy, r)
    drawGlassInnerCarvingLine(Offset(cx, cy + 0.14f * r), Offset(cx - 0.13f * r, cy - 0.04f * r), 0.038f * r)
    drawGlassInnerCarvingLine(Offset(cx, cy + 0.14f * r), Offset(cx + 0.13f * r, cy - 0.04f * r), 0.038f * r)
}

/**
 * Purim: 3D Liquid-Glass Carnival Mask + Crown
 */
private fun DrawScope.drawPurimMaskGlass(cx: Float, cy: Float, r: Float) {
    val mask = Path().apply {
        moveTo(cx, cy - 0.15f * r)
        cubicTo(cx + 0.21f * r, cy - 0.30f * r, cx + 0.52f * r, cy - 0.34f * r, cx + 0.63f * r, cy - 0.17f * r)
        cubicTo(cx + 0.59f * r, cy + 0.17f * r, cx + 0.32f * r, cy + 0.30f * r, cx + 0.13f * r, cy + 0.19f * r)
        quadraticBezierTo(cx, cy + 0.09f * r, cx - 0.13f * r, cy + 0.19f * r)
        cubicTo(cx - 0.32f * r, cy + 0.30f * r, cx - 0.59f * r, cy + 0.17f * r, cx - 0.63f * r, cy - 0.17f * r)
        cubicTo(cx - 0.52f * r, cy - 0.34f * r, cx - 0.21f * r, cy - 0.30f * r, cx, cy - 0.15f * r)
        close()
    }
    drawGlassFilledPath(mask, cx, cy, r)

    fun drawEyeCutout(ex: Float, ey: Float) {
        val eye = Path().apply {
            moveTo(ex - 0.14f * r, ey)
            quadraticBezierTo(ex, ey - 0.10f * r, ex + 0.14f * r, ey)
            quadraticBezierTo(ex, ey + 0.10f * r, ex - 0.14f * r, ey)
            close()
        }
        drawPath(eye, color = Color(0xBB140D28))
        drawPath(eye, brush = glassRimBrush(cx, cy, r), style = Stroke(width = 0.022f * r))
    }
    drawEyeCutout(cx - 0.26f * r, cy - 0.02f * r)
    drawEyeCutout(cx + 0.26f * r, cy - 0.02f * r)

    val crown = Path().apply {
        moveTo(cx - 0.17f * r, cy - 0.30f * r)
        lineTo(cx - 0.09f * r, cy - 0.48f * r)
        lineTo(cx, cy - 0.36f * r)
        lineTo(cx + 0.09f * r, cy - 0.48f * r)
        lineTo(cx + 0.17f * r, cy - 0.30f * r)
        close()
    }
    drawGlassFilledPath(crown, cx, cy, r, rimFrac = 0.026f)
}

/**
 * Pesach: 3D Liquid-Glass Kiddush Wine Goblet & Square Matzah
 */
private fun DrawScope.drawPesachGobletAndMatzahGlass(cx: Float, cy: Float, r: Float) {
    val gx = cx - 0.21f * r
    val cup = Path().apply {
        moveTo(gx - 0.23f * r, cy - 0.42f * r)
        lineTo(gx + 0.23f * r, cy - 0.42f * r)
        lineTo(gx + 0.19f * r, cy - 0.05f * r)
        cubicTo(gx + 0.15f * r, cy + 0.12f * r, gx - 0.15f * r, cy + 0.12f * r, gx - 0.19f * r, cy - 0.05f * r)
        close()
    }
    drawGlassFilledPath(cup, cx, cy, r)
    drawGlassInnerCarvingLine(Offset(gx - 0.14f * r, cy - 0.28f * r), Offset(gx + 0.14f * r, cy - 0.28f * r), 0.036f * r)
    drawGlassLine(Offset(gx, cy + 0.09f * r), Offset(gx, cy + 0.46f * r), cx, cy, r, 0.075f * r)
    drawGlassLine(Offset(gx - 0.19f * r, cy + 0.48f * r), Offset(gx + 0.19f * r, cy + 0.48f * r), cx, cy, r, 0.075f * r)

    val mx = cx + 0.28f * r
    val my = cy + 0.15f * r
    val mHalf = 0.26f * r
    val matzah = Path().apply {
        addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                mx - mHalf, my - mHalf, mx + mHalf, my + mHalf,
                CornerRadius(0.06f * r, 0.06f * r)
            )
        )
    }
    drawGlassFilledPath(matzah, cx, cy, r)
    for (row in -1..1) {
        for (col in -1..1) {
            drawCircle(
                color = Color(0x88140D28),
                radius = 0.028f * r,
                center = Offset(mx + col * 0.13f * r, my + row * 0.13f * r)
            )
        }
    }
}

/**
 * Yom HaAtzmaut: 3D Liquid-Glass Star of David (מגן דוד) framed by glowing flag stripes
 */
private fun DrawScope.drawYomHaAtzmautStarOfDavidGlass(cx: Float, cy: Float, r: Float) {
    drawGlassLine(Offset(cx - 0.50f * r, cy - 0.50f * r), Offset(cx + 0.50f * r, cy - 0.50f * r), cx, cy, r, 0.072f * r)
    drawGlassLine(Offset(cx - 0.50f * r, cy + 0.50f * r), Offset(cx + 0.50f * r, cy + 0.50f * r), cx, cy, r, 0.072f * r)

    val starR = 0.37f * r
    for (baseDeg in listOf(-90.0, 90.0)) {
        val tri = Path().apply {
            for (i in 0 until 3) {
                val angle = (baseDeg + i * 120.0) * PI / 180.0
                val px = cx + (starR * cos(angle)).toFloat()
                val py = cy + (starR * sin(angle)).toFloat()
                if (i == 0) moveTo(px, py) else lineTo(px, py)
            }
            close()
        }
        drawGlassStrokePath(tri, cx, cy, r, 0.066f * r)
    }
}

/**
 * Lag BaOmer: 3D Liquid-Glass Bonfire with crossed glass logs & glowing animated flame
 */
private fun DrawScope.drawLagBaOmerBonfireGlass(cx: Float, cy: Float, r: Float, flamePulse: Float) {
    val logY = cy + 0.42f * r
    drawGlassLine(Offset(cx - 0.42f * r, logY + 0.08f * r), Offset(cx + 0.42f * r, logY - 0.08f * r), cx, cy, r, 0.085f * r)
    drawGlassLine(Offset(cx - 0.42f * r, logY - 0.08f * r), Offset(cx + 0.42f * r, logY + 0.08f * r), cx, cy, r, 0.085f * r)

    drawGlassGlowingFlame(
        tipBaseX = cx,
        tipBaseY = cy + 0.28f * r,
        width = 0.58f * r * flamePulse,
        height = 0.80f * r * flamePulse
    )
}

/**
 * Shavuot: 3D Liquid-Glass Twin Wheat Stalks framing Two Tablets
 */
private fun DrawScope.drawShavuotTabletsAndWheatGlass(cx: Float, cy: Float, r: Float) {
    val tW = 0.24f * r
    val tH = 0.52f * r
    val gap = 0.04f * r
    val topY = cy - 0.26f * r
    listOf(cx - gap / 2f - tW, cx + gap / 2f).forEach { lx ->
        val arch = tW / 2f
        val p = Path().apply {
            moveTo(lx, topY + tH)
            lineTo(lx, topY + arch)
            arcTo(Rect(lx, topY, lx + tW, topY + tW), 180f, 180f, false)
            lineTo(lx + tW, topY + tH)
            close()
        }
        drawGlassFilledPath(p, cx, cy, r, rimFrac = 0.026f)
        for (i in 0 until 3) {
            val ly = topY + arch + 0.06f * r + i * 0.105f * r
            drawGlassInnerCarvingLine(Offset(lx + 0.05f * r, ly), Offset(lx + tW - 0.05f * r, ly), 0.032f * r)
        }
    }

    for (dir in listOf(-1f, 1f)) {
        val stalk = Path().apply {
            moveTo(cx + dir * 0.17f * r, cy + 0.48f * r)
            quadraticBezierTo(cx + dir * 0.53f * r, cy + 0.15f * r, cx + dir * 0.46f * r, cy - 0.40f * r)
        }
        drawGlassStrokePath(stalk, cx, cy, r, 0.048f * r)
        for (k in 0 until 4) {
            val t = k / 3f
            val gx = cx + dir * (0.46f + (1f - t) * 0.05f) * r
            val gy = cy - 0.34f * r + k * 0.16f * r
            drawGlassOval(Offset(gx - 0.07f * r, gy - 0.042f * r), Size(0.14f * r, 0.084f * r), cx, cy, r)
        }
    }
}

/**
 * Tu B'Av: 3D Liquid-Glass Musical Heart with etched soundwaves
 */
private fun DrawScope.drawTuBavMusicalHeartGlass(cx: Float, cy: Float, r: Float) {
    val heart = Path().apply {
        moveTo(cx, cy + 0.50f * r)
        cubicTo(cx - 0.64f * r, cy + 0.13f * r, cx - 0.60f * r, cy - 0.42f * r, cx - 0.22f * r, cy - 0.42f * r)
        cubicTo(cx - 0.07f * r, cy - 0.42f * r, cx, cy - 0.28f * r, cx, cy - 0.20f * r)
        cubicTo(cx, cy - 0.28f * r, cx + 0.07f * r, cy - 0.42f * r, cx + 0.22f * r, cy - 0.42f * r)
        cubicTo(cx + 0.60f * r, cy - 0.42f * r, cx + 0.64f * r, cy + 0.13f * r, cx, cy + 0.50f * r)
        close()
    }
    drawGlassFilledPath(heart, cx, cy, r)

    val w1 = Path().apply {
        moveTo(cx - 0.26f * r, cy - 0.05f * r)
        quadraticBezierTo(cx, cy - 0.17f * r, cx + 0.26f * r, cy - 0.02f * r)
    }
    val w2 = Path().apply {
        moveTo(cx - 0.19f * r, cy + 0.11f * r)
        quadraticBezierTo(cx, cy + 0.02f * r, cx + 0.19f * r, cy + 0.14f * r)
    }
    drawPath(w1, color = Color(0x70140E26), style = Stroke(width = 0.058f * r, cap = StrokeCap.Round))
    drawPath(w1, color = Color.White.copy(alpha = 0.72f), style = Stroke(width = 0.022f * r, cap = StrokeCap.Round))
    drawPath(w2, color = Color(0x70140E26), style = Stroke(width = 0.048f * r, cap = StrokeCap.Round))
    drawPath(w2, color = Color.White.copy(alpha = 0.72f), style = Stroke(width = 0.020f * r, cap = StrokeCap.Round))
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
    val activeAccent = if (lg.isActive) lgAccent() else OmniGlassPink
    val onActiveAccent = if (lg.isActive) lgOnAccent() else Color.White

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
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        OmniGlassPink.copy(alpha = 0.25f),
                                        OmniGlassViolet.copy(alpha = 0.25f),
                                        OmniGlassBlue.copy(alpha = 0.25f)
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFFFFA8D6),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = str.t("סמלי חגים יהודיים בפתיחה", "Jewish Holiday Splash Logos"),
                            color = SpotifyWhite,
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
                    "בכל חג יהודי ובכל ערב בחנוכה (נר נוסף בכל יום) סמל הזכוכית התלת-ממדי של OmniBeat מתחלף אוטומטית כהפתעה.",
                    "On every Jewish holiday and each night of Hanukkah (adding a candle daily), OmniBeat's 3D liquid-glass launch icon transforms automatically as a surprise."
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
                    border = BorderStroke(
                        1.dp,
                        Brush.horizontalGradient(listOf(OmniGlassPink, OmniGlassViolet, OmniGlassBlue))
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (isSyncing) {
                        CircularProgressIndicator(color = OmniGlassCyan, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("מסנכרן תאריכי חגים...", "Syncing holiday dates..."), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Rounded.CalendarMonth, null, tint = OmniGlassCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("סנכרן לוח חגים עכשיו", "Sync Holiday Calendar Now"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// =====================================================================
// INSTANT FRAME-0 NATIVE WINDOW SPLASH DRAWABLE (3D Liquid-Glass OmniBeat)
// =====================================================================
class SonifyInstantSplashDrawable(
    private val context: Context,
    private val info: ActiveHolidayInfo,
    private val logoSizeDp: Float = 216f
) : Drawable() {

    var flamePulse: Float = 1f
        set(value) {
            field = value
            invalidateSelf()
        }

    private val density = context.resources.displayMetrics.density
    private val bgColorInt = 0xFF101211.toInt()
    private val pinkInt = 0xFFFF4D9E.toInt()
    private val violetInt = 0xFF7E57E2.toInt()
    private val cyanInt = 0xFF56E2FF.toInt()
    private val blueInt = 0xFF2FA9F5.toInt()

    private val regularLogoDrawable: Drawable? by lazy {
        runCatching { ContextCompat.getDrawable(context, R.drawable.splash_logo_round) }.getOrNull()
    }
    private val sloganDrawable: Drawable? by lazy {
        runCatching { ContextCompat.getDrawable(context, R.drawable.splash_slogan) }.getOrNull()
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
        canvas.drawColor(bgColorInt)
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return

        val diameter = logoSizeDp * density
        val r = diameter / 2f
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()

        if (info.holiday == JewishHolidayType.REGULAR && regularLogoDrawable != null) {
            regularLogoDrawable?.setBounds(
                (cx - r).toInt(),
                (cy - r).toInt(),
                (cx + r).toInt(),
                (cy + r).toInt()
            )
            regularLogoDrawable?.draw(canvas)
        } else {
            val orbR = r * 0.87f
            drawNativeGlassOrb(canvas, cx, cy, orbR, r)
            when (info.holiday) {
                JewishHolidayType.REGULAR -> drawNativePlayTriangle(canvas, cx, cy, orbR)
                JewishHolidayType.HANUKKAH -> drawNativeChanukiahGlass(canvas, cx, cy, orbR, info.hanukkahCandles.coerceIn(1, 8))
                JewishHolidayType.ROSH_HASHANAH -> drawNativeShofarGlass(canvas, cx, cy, orbR)
                JewishHolidayType.YOM_KIPPUR -> drawNativeTabletsGlass(canvas, cx, cy, orbR)
                JewishHolidayType.SUKKOT -> drawNativeFourSpeciesGlass(canvas, cx, cy, orbR)
                JewishHolidayType.SIMCHAT_TORAH -> drawNativeTorahScrollGlass(canvas, cx, cy, orbR)
                JewishHolidayType.TU_BISHVAT -> drawNativeTreeGlass(canvas, cx, cy, orbR)
                JewishHolidayType.PURIM -> drawNativePurimMaskGlass(canvas, cx, cy, orbR)
                JewishHolidayType.PESACH -> drawNativePesachGlass(canvas, cx, cy, orbR)
                JewishHolidayType.YOM_HAATZMAUT -> drawNativeStarOfDavidGlass(canvas, cx, cy, orbR)
                JewishHolidayType.LAG_BAOMER -> drawNativeBonfireGlass(canvas, cx, cy, orbR)
                JewishHolidayType.SHAVUOT -> drawNativeShavuotGlass(canvas, cx, cy, orbR)
                JewishHolidayType.TU_BAV -> drawNativeTuBavGlass(canvas, cx, cy, orbR)
            }
            drawNativeGlassOrbRim(canvas, cx, cy, orbR)
        }

        // Bottom-anchored 3D liquid-glass slogan ("Every Sound. One Place.")
        sloganDrawable?.let { sd ->
            val maxW = (b.width() * 0.72f).coerceAtMost(290f * density)
            val aspect = if (sd.intrinsicWidth > 0 && sd.intrinsicHeight > 0) {
                sd.intrinsicHeight.toFloat() / sd.intrinsicWidth.toFloat()
            } else 0.18f
            val sh = maxW * aspect
            val bottomMargin = 54f * density
            val left = (cx - maxW / 2f).toInt()
            val bottom = (b.bottom - bottomMargin).toInt()
            sd.setBounds(left, (bottom - sh).toInt(), (left + maxW).toInt(), bottom)
            sd.draw(canvas)
        }
    }

    private fun drawNativeGlassOrb(canvas: NativeCanvas, cx: Float, cy: Float, r: Float, fullR: Float) {
        fillPaint.shader = NativeRadialGradient(
            cx - r * 0.28f, cy - r * 0.28f, fullR,
            intArrayOf(0x55FF4D9E, 0x22E03A9A, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f), NativeShader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, fullR, fillPaint)

        fillPaint.shader = NativeRadialGradient(
            cx + r * 0.30f, cy + r * 0.30f, fullR,
            intArrayOf(0x5556E2FF, 0x222FA9F5, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f), NativeShader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, fullR, fillPaint)

        fillPaint.shader = NativeLinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(0xFF2B1438.toInt(), 0xFF151026.toInt(), 0xFF0E223E.toInt()),
            floatArrayOf(0f, 0.5f, 1f), NativeShader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, fillPaint)

        fillPaint.shader = NativeRadialGradient(
            cx - r * 0.44f, cy - r * 0.40f, r * 1.05f,
            intArrayOf(0xC6FF4D9E.toInt(), 0x5CE03A9A, 0x00000000),
            floatArrayOf(0f, 0.48f, 1f), NativeShader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, fillPaint)

        fillPaint.shader = NativeRadialGradient(
            cx + r * 0.46f, cy + r * 0.44f, r * 1.05f,
            intArrayOf(0xC256E2FF.toInt(), 0x582FA9F5, 0x00000000),
            floatArrayOf(0f, 0.46f, 1f), NativeShader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, fillPaint)
        fillPaint.shader = null

        strokePaint.shader = NativeLinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(0x66FFC4E3, 0x36FFFFFF, 0x669CEBFF),
            null, NativeShader.TileMode.CLAMP
        )
        floatArrayOf(0.87f, 0.76f, 0.65f, 0.54f).forEachIndexed { idx, frac ->
            strokePaint.strokeWidth = r * (0.017f - idx * 0.002f)
            canvas.drawCircle(cx, cy, r * frac, strokePaint)
        }
        strokePaint.shader = null
    }

    private fun drawNativeGlassOrbRim(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val dome = NativeRectF(cx - r * 0.78f, cy - r * 0.90f, cx + r * 0.78f, cy - r * 0.06f)
        fillPaint.shader = NativeLinearGradient(
            0f, dome.top, 0f, dome.bottom,
            intArrayOf(0x48FFFFFF, 0x12FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.55f, 1f), NativeShader.TileMode.CLAMP
        )
        canvas.drawOval(dome, fillPaint)
        fillPaint.shader = null

        strokePaint.shader = NativeLinearGradient(
            cx - r, cy - r, cx + r, cy + r,
            intArrayOf(0xF0FFD0EA.toInt(), pinkInt, violetInt, cyanInt, 0xE8D8F7FF.toInt()),
            null, NativeShader.TileMode.CLAMP
        )
        strokePaint.strokeWidth = r * 0.036f
        canvas.drawCircle(cx, cy, r - r * 0.018f, strokePaint)
        strokePaint.shader = null
    }

    private fun setupGlassFill(cx: Float, cy: Float, r: Float) {
        fillPaint.shader = NativeLinearGradient(
            cx - r * 0.65f, cy - r * 0.65f, cx + r * 0.65f, cy + r * 0.65f,
            intArrayOf(0xCCFFE0F1.toInt(), 0xB8E4C7FF.toInt(), 0xCCBCEEFF.toInt()),
            null, NativeShader.TileMode.CLAMP
        )
    }

    private fun setupGlassRim(cx: Float, cy: Float, r: Float, width: Float) {
        strokePaint.shader = NativeLinearGradient(
            cx - r * 0.65f, cy - r * 0.65f, cx + r * 0.65f, cy + r * 0.65f,
            intArrayOf(0xF5FFFFFF.toInt(), 0xE6FFD1EC.toInt(), 0xF5B5ECFF.toInt()),
            null, NativeShader.TileMode.CLAMP
        )
        strokePaint.strokeWidth = width
    }

    private fun drawNativeGlassPathFill(canvas: NativeCanvas, p: NativePath, cx: Float, cy: Float, r: Float) {
        canvas.save()
        canvas.translate(r * 0.030f, r * 0.036f)
        fillPaint.shader = null
        fillPaint.color = 0x70060412
        canvas.drawPath(p, fillPaint)
        canvas.restore()

        setupGlassFill(cx, cy, r)
        canvas.drawPath(p, fillPaint)
        fillPaint.shader = null

        setupGlassRim(cx, cy, r, r * 0.032f)
        canvas.drawPath(p, strokePaint)
        strokePaint.shader = null
    }

    private fun drawNativeGlassPathStroke(canvas: NativeCanvas, p: NativePath, cx: Float, cy: Float, r: Float, w: Float) {
        canvas.save()
        canvas.translate(r * 0.025f, r * 0.030f)
        strokePaint.shader = null
        strokePaint.color = 0x70060412
        strokePaint.strokeWidth = w * 1.15f
        canvas.drawPath(p, strokePaint)
        canvas.restore()

        setupGlassRim(cx, cy, r, w)
        canvas.drawPath(p, strokePaint)
        strokePaint.shader = null
        strokePaint.color = 0xD8FFFFFF.toInt()
        strokePaint.strokeWidth = w * 0.34f
        canvas.drawPath(p, strokePaint)
    }

    private fun drawNativePlayTriangle(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val p = NativePath().apply {
            moveTo(cx - 0.24f * r, cy - 0.34f * r)
            lineTo(cx + 0.34f * r, cy)
            lineTo(cx - 0.24f * r, cy + 0.34f * r)
            close()
        }
        drawNativeGlassPathStroke(canvas, p, cx, cy, r, 0.095f * r)
    }

    private fun drawNativeFlameGlass(canvas: NativeCanvas, fx: Float, baseY: Float, width: Float, height: Float) {
        val hw = width / 2f
        val topY = baseY - height
        fillPaint.shader = NativeRadialGradient(
            fx, baseY - height * 0.45f, height * 0.95f,
            intArrayOf(0x99FFD56B.toInt(), 0x55FF6FB5, 0x00000000),
            floatArrayOf(0f, 0.5f, 1f), NativeShader.TileMode.CLAMP
        )
        canvas.drawCircle(fx, baseY - height * 0.45f, height * 0.95f, fillPaint)

        val outer = NativePath().apply {
            moveTo(fx, topY)
            cubicTo(fx + hw * 1.12f, baseY - height * 0.44f, fx + hw * 1.15f, baseY - height * 0.02f, fx, baseY)
            cubicTo(fx - hw * 1.15f, baseY - height * 0.02f, fx - hw * 1.12f, baseY - height * 0.44f, fx, topY)
            close()
        }
        fillPaint.shader = NativeLinearGradient(
            0f, topY, 0f, baseY,
            intArrayOf(0xFFFFF6CC.toInt(), 0xFFFFBE55.toInt(), 0xFFFF5BA8.toInt()),
            floatArrayOf(0f, 0.45f, 1f), NativeShader.TileMode.CLAMP
        )
        canvas.drawPath(outer, fillPaint)
        fillPaint.shader = null

        strokePaint.shader = null
        strokePaint.color = 0xD8FFFFFF.toInt()
        strokePaint.strokeWidth = width * 0.11f
        canvas.drawPath(outer, strokePaint)
    }

    private fun drawNativeChanukiahGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float, candlesLit: Int) {
        val sw = 0.072f * r
        val arcCenterY = cy - 0.140f * r
        val branchTopY = cy - 0.265f * r
        val shamashTopY = cy - 0.365f * r
        val baseTopY = cy + 0.640f * r
        val baseBotY = cy + 0.715f * r
        val branchRadii = floatArrayOf(0.155f * r, 0.310f * r, 0.465f * r, 0.620f * r)

        for (br in branchRadii) {
            val uPath = NativePath().apply {
                moveTo(cx - br, branchTopY)
                lineTo(cx - br, arcCenterY)
                arcTo(NativeRectF(cx - br, arcCenterY - br, cx + br, arcCenterY + br), 180f, -180f, false)
                lineTo(cx + br, branchTopY)
            }
            drawNativeGlassPathStroke(canvas, uPath, cx, cy, r, sw)
        }
        val stem = NativePath().apply { moveTo(cx, shamashTopY); lineTo(cx, baseTopY + 0.02f * r) }
        drawNativeGlassPathStroke(canvas, stem, cx, cy, r, sw)

        val basePath = NativePath().apply {
            moveTo(cx - 0.250f * r, baseBotY)
            quadTo(cx - 0.232f * r, baseTopY, cx - 0.180f * r, baseTopY)
            lineTo(cx + 0.180f * r, baseTopY)
            quadTo(cx + 0.232f * r, baseTopY, cx + 0.250f * r, baseBotY)
            close()
        }
        drawNativeGlassPathFill(canvas, basePath, cx, cy, r)

        drawNativeFlameGlass(canvas, cx, cy - 0.445f * r, 0.132f * r * flamePulse, 0.195f * r * flamePulse)
        val candleOrderX = floatArrayOf(
            cx + branchRadii[3], cx + branchRadii[2], cx + branchRadii[1], cx + branchRadii[0],
            cx - branchRadii[0], cx - branchRadii[1], cx - branchRadii[2], cx - branchRadii[3]
        )
        for (i in 0 until candlesLit.coerceIn(1, 8)) {
            drawNativeFlameGlass(canvas, candleOrderX[i], cy - 0.340f * r, 0.125f * r * flamePulse, 0.186f * r * flamePulse)
        }
    }

    private fun drawNativeShofarGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val p = NativePath().apply {
            moveTo(cx - 0.56f * r, cy + 0.28f * r)
            cubicTo(cx - 0.30f * r, cy + 0.26f * r, cx - 0.04f * r, cy + 0.16f * r, cx + 0.14f * r, cy - 0.28f * r)
            lineTo(cx + 0.36f * r, cy - 0.08f * r)
            cubicTo(cx + 0.14f * r, cy + 0.30f * r, cx - 0.20f * r, cy + 0.42f * r, cx - 0.54f * r, cy + 0.37f * r)
            close()
        }
        drawNativeGlassPathFill(canvas, p, cx, cy, r)
        val wcx = cx + 0.20f * r; val wcy = cy - 0.18f * r
        floatArrayOf(0.18f * r, 0.31f * r, 0.44f * r).forEachIndexed { idx, wr ->
            val ap = NativePath().apply { arcTo(NativeRectF(wcx - wr, wcy - wr, wcx + wr, wcy + wr), -68f, 78f, true) }
            drawNativeGlassPathStroke(canvas, ap, cx, cy, r, (0.062f - idx * 0.008f) * r)
        }
    }

    private fun drawNativeTabletsGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val tw = 0.39f * r; val th = 0.80f * r; val gap = 0.06f * r; val topY = cy - 0.41f * r
        floatArrayOf(cx - gap / 2f - tw, cx + gap / 2f).forEach { lx ->
            val archR = tw / 2f
            val p = NativePath().apply {
                moveTo(lx, topY + th); lineTo(lx, topY + archR)
                arcTo(NativeRectF(lx, topY, lx + tw, topY + tw), 180f, 180f, false)
                lineTo(lx + tw, topY + th); close()
            }
            drawNativeGlassPathFill(canvas, p, cx, cy, r)
        }
    }

    private fun drawNativeFourSpeciesGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val lx = cx - 0.14f * r
        val stem = NativePath().apply { moveTo(lx, cy - 0.54f * r); lineTo(lx, cy + 0.52f * r) }
        drawNativeGlassPathStroke(canvas, stem, cx, cy, r, 0.075f * r)
        floatArrayOf(-0.30f, -0.13f, 0.04f, 0.21f).forEachIndexed { idx, fy ->
            val yp = cy + fy * r; val sp = (0.22f + idx * 0.032f) * r; val rise = 0.17f * r
            val fp = NativePath().apply { moveTo(lx - sp, yp - rise); lineTo(lx, yp); lineTo(lx + sp, yp - rise) }
            drawNativeGlassPathStroke(canvas, fp, cx, cy, r, 0.056f * r)
        }
        val ex = cx + 0.33f * r; val ey = cy + 0.22f * r
        val ep = NativePath().apply { addOval(NativeRectF(ex - 0.18f * r, ey - 0.24f * r, ex + 0.18f * r, ey + 0.24f * r), NativePath.Direction.CW) }
        drawNativeGlassPathFill(canvas, ep, cx, cy, r)
    }

    private fun drawNativeTorahScrollGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val lx = cx - 0.42f * r; val rx = cx + 0.42f * r; val st = cy - 0.34f * r; val sb = cy + 0.34f * r
        val body = NativePath().apply { addRoundRect(NativeRectF(lx, st, rx, sb), 0.06f * r, 0.06f * r, NativePath.Direction.CW) }
        drawNativeGlassPathFill(canvas, body, cx, cy, r)
        floatArrayOf(lx, rx).forEach { x ->
            val rod = NativePath().apply { moveTo(x, cy - 0.54f * r); lineTo(x, cy + 0.54f * r) }
            drawNativeGlassPathStroke(canvas, rod, cx, cy, r, 0.095f * r)
        }
    }

    private fun drawNativeTreeGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val tr = NativePath().apply { moveTo(cx, cy + 0.52f * r); lineTo(cx, cy - 0.04f * r) }
        drawNativeGlassPathStroke(canvas, tr, cx, cy, r, 0.105f * r)
        val canopy = NativePath().apply {
            addCircle(cx - 0.23f * r, cy - 0.08f * r, 0.22f * r, NativePath.Direction.CW)
            addCircle(cx + 0.23f * r, cy - 0.08f * r, 0.22f * r, NativePath.Direction.CW)
            addCircle(cx, cy - 0.26f * r, 0.25f * r, NativePath.Direction.CW)
        }
        drawNativeGlassPathFill(canvas, canopy, cx, cy, r)
    }

    private fun drawNativePurimMaskGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val m = NativePath().apply {
            moveTo(cx, cy - 0.15f * r)
            cubicTo(cx + 0.21f * r, cy - 0.30f * r, cx + 0.52f * r, cy - 0.34f * r, cx + 0.63f * r, cy - 0.17f * r)
            cubicTo(cx + 0.59f * r, cy + 0.17f * r, cx + 0.32f * r, cy + 0.30f * r, cx + 0.13f * r, cy + 0.19f * r)
            quadTo(cx, cy + 0.09f * r, cx - 0.13f * r, cy + 0.19f * r)
            cubicTo(cx - 0.32f * r, cy + 0.30f * r, cx - 0.59f * r, cy + 0.17f * r, cx - 0.63f * r, cy - 0.17f * r)
            cubicTo(cx - 0.52f * r, cy - 0.34f * r, cx - 0.21f * r, cy - 0.30f * r, cx, cy - 0.15f * r)
            close()
        }
        drawNativeGlassPathFill(canvas, m, cx, cy, r)
    }

    private fun drawNativePesachGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val gx = cx - 0.21f * r
        val cup = NativePath().apply {
            moveTo(gx - 0.23f * r, cy - 0.42f * r); lineTo(gx + 0.23f * r, cy - 0.42f * r)
            lineTo(gx + 0.19f * r, cy - 0.05f * r)
            cubicTo(gx + 0.15f * r, cy + 0.12f * r, gx - 0.15f * r, cy + 0.12f * r, gx - 0.19f * r, cy - 0.05f * r)
            close()
        }
        drawNativeGlassPathFill(canvas, cup, cx, cy, r)
        val stem = NativePath().apply { moveTo(gx, cy + 0.09f * r); lineTo(gx, cy + 0.46f * r) }
        drawNativeGlassPathStroke(canvas, stem, cx, cy, r, 0.075f * r)
        val mx = cx + 0.28f * r; val my = cy + 0.15f * r; val mh = 0.26f * r
        val matzah = NativePath().apply { addRoundRect(NativeRectF(mx - mh, my - mh, mx + mh, my + mh), 0.06f * r, 0.06f * r, NativePath.Direction.CW) }
        drawNativeGlassPathFill(canvas, matzah, cx, cy, r)
    }

    private fun drawNativeStarOfDavidGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val topLine = NativePath().apply { moveTo(cx - 0.50f * r, cy - 0.50f * r); lineTo(cx + 0.50f * r, cy - 0.50f * r) }
        val botLine = NativePath().apply { moveTo(cx - 0.50f * r, cy + 0.50f * r); lineTo(cx + 0.50f * r, cy + 0.50f * r) }
        drawNativeGlassPathStroke(canvas, topLine, cx, cy, r, 0.072f * r)
        drawNativeGlassPathStroke(canvas, botLine, cx, cy, r, 0.072f * r)
        val sr = 0.37f * r
        for (baseDeg in floatArrayOf(-90f, 90f)) {
            val tri = NativePath().apply {
                for (i in 0 until 3) {
                    val a = (baseDeg + i * 120.0) * PI / 180.0
                    val px = cx + (sr * cos(a)).toFloat(); val py = cy + (sr * sin(a)).toFloat()
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            drawNativeGlassPathStroke(canvas, tri, cx, cy, r, 0.066f * r)
        }
    }

    private fun drawNativeBonfireGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val ly = cy + 0.42f * r
        val l1 = NativePath().apply { moveTo(cx - 0.42f * r, ly + 0.08f * r); lineTo(cx + 0.42f * r, ly - 0.08f * r) }
        val l2 = NativePath().apply { moveTo(cx - 0.42f * r, ly - 0.08f * r); lineTo(cx + 0.42f * r, ly + 0.08f * r) }
        drawNativeGlassPathStroke(canvas, l1, cx, cy, r, 0.085f * r)
        drawNativeGlassPathStroke(canvas, l2, cx, cy, r, 0.085f * r)
        drawNativeFlameGlass(canvas, cx, cy + 0.28f * r, 0.58f * r * flamePulse, 0.80f * r * flamePulse)
    }

    private fun drawNativeShavuotGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val tw = 0.24f * r; val th = 0.52f * r; val gap = 0.04f * r; val topY = cy - 0.26f * r
        floatArrayOf(cx - gap / 2f - tw, cx + gap / 2f).forEach { lx ->
            val arch = tw / 2f
            val p = NativePath().apply {
                moveTo(lx, topY + th); lineTo(lx, topY + arch)
                arcTo(NativeRectF(lx, topY, lx + tw, topY + tw), 180f, 180f, false)
                lineTo(lx + tw, topY + th); close()
            }
            drawNativeGlassPathFill(canvas, p, cx, cy, r)
        }
        for (dir in floatArrayOf(-1f, 1f)) {
            val stalk = NativePath().apply {
                moveTo(cx + dir * 0.17f * r, cy + 0.48f * r)
                quadTo(cx + dir * 0.53f * r, cy + 0.15f * r, cx + dir * 0.46f * r, cy - 0.40f * r)
            }
            drawNativeGlassPathStroke(canvas, stalk, cx, cy, r, 0.048f * r)
        }
    }

    private fun drawNativeTuBavGlass(canvas: NativeCanvas, cx: Float, cy: Float, r: Float) {
        val heart = NativePath().apply {
            moveTo(cx, cy + 0.50f * r)
            cubicTo(cx - 0.64f * r, cy + 0.13f * r, cx - 0.60f * r, cy - 0.42f * r, cx - 0.22f * r, cy - 0.42f * r)
            cubicTo(cx - 0.07f * r, cy - 0.42f * r, cx, cy - 0.28f * r, cx, cy - 0.20f * r)
            cubicTo(cx, cy - 0.28f * r, cx + 0.07f * r, cy - 0.42f * r, cx + 0.22f * r, cy - 0.42f * r)
            cubicTo(cx + 0.60f * r, cy - 0.42f * r, cx + 0.64f * r, cy + 0.13f * r, cx, cy + 0.50f * r)
            close()
        }
        drawNativeGlassPathFill(canvas, heart, cx, cy, r)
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
 * Pure Native Android Splash View (3D Liquid-Glass OmniBeat & Holiday Logos).
 */
class SonifyNativeSplashView(
    context: Context,
    private val info: ActiveHolidayInfo,
    logoSizeDp: Float = 216f,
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
            flameAnimator = ValueAnimator.ofFloat(0.96f, 1.07f).apply {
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
