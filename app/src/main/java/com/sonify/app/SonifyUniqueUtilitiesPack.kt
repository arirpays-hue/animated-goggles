@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// 1. REALISTIC 3D COIN TOSS ("עץ או פלי") — SEARCH FIRST RESULT + FULL-SCREEN STAGE
// =====================================================================

enum class CoinFace { HEADS, TAILS }

fun isCoinTossSearchQuery(rawQuery: String): Boolean {
    val q = rawQuery.trim().lowercase().replace(Regex("\\s+"), " ")
    if (q.length < 3) return false
    return q == "עץ או פלי" ||
        q == "עץ/פלי" ||
        q == "עץ פלי" ||
        q == "עץ ופלי" ||
        q == "הטלת מטבע" ||
        q == "הטל מטבע" ||
        q == "מטבע" ||
        q.contains("עץ או פלי") ||
        q.contains("הטלת מטבע") ||
        q == "heads or tails" ||
        q == "flip a coin" ||
        q == "coin flip" ||
        q == "coin toss" ||
        q == "toss a coin" ||
        q.contains("heads or tails") ||
        q.contains("coin flip")
}

fun isRouletteSearchQuery(rawQuery: String): Boolean {
    val q = rawQuery.trim().lowercase().replace(Regex("\\s+"), " ")
    if (q.length < 4) return false
    return q == "גלגל מזל" ||
        q == "גלגל המזל" ||
        q == "רולטה" ||
        q == "תפתיע אותי" ||
        q == "הגרלת שיר" ||
        q == "spin wheel" ||
        q == "spin the wheel" ||
        q == "surprise me" ||
        q == "music roulette"
}

/**
 * Realistic 3D Metallic Flipping Coin:
 * - Parabolic launch arc + scale-to-camera peak + damped landing micro-bounce
 * - Multi-spin perspective rotationX with genuine 3D metallic edge thickness at 90°/270°
 * - Embossed olive tree (עץ / HEADS) and classic heraldic crown/harp (פלי / TAILS)
 * - Dynamic ground shadow + landing metallic gleam & sparkle burst
 */
@Composable
fun Realistic3DFlipCoin(
    coinSize: Dp,
    currentFace: CoinFace,
    isFlipping: Boolean,
    flipTriggerNonce: Int,
    targetFace: CoinFace,
    isEn: Boolean,
    onFlipFinished: (CoinFace) -> Unit,
    onTapCoin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val latestOnFinished by rememberUpdatedState(onFlipFinished)

    val rotationXAnim = remember { Animatable(if (currentFace == CoinFace.HEADS) 0f else 180f) }
    val arcProgressAnim = remember { Animatable(0f) }
    val wobbleZAnim = remember { Animatable(0f) }
    val landGlowAnim = remember { Animatable(0f) }

    LaunchedEffect(flipTriggerNonce) {
        if (flipTriggerNonce <= 0) return@LaunchedEffect
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val startDeg = ((rotationXAnim.value % 360f) + 360f) % 360f
        rotationXAnim.snapTo(startDeg)

        val extraHalfTurns = listOf(8, 10, 12).random()
        val endMod = if (targetFace == CoinFace.HEADS) 0f else 180f
        val baseFull = (extraHalfTurns / 2) * 360f
        val finalDeg = baseFull + endMod + if (startDeg > endMod) 360f else 0f
        val spinDurationMs = Random.nextInt(1180, 1460)
        val wobbleDir = if (Random.nextBoolean()) 1f else -1f

        val spinJob = launch {
            rotationXAnim.animateTo(
                targetValue = finalDeg,
                animationSpec = tween(
                    durationMillis = spinDurationMs,
                    easing = CubicBezierEasing(0.18f, 0.88f, 0.30f, 1.0f)
                )
            )
        }
        val arcJob = launch {
            arcProgressAnim.snapTo(0f)
            // Rise to apex (parabolic feel)
            arcProgressAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = (spinDurationMs * 0.44f).toInt(),
                    easing = CubicBezierEasing(0.16f, 0.84f, 0.44f, 1.0f)
                )
            )
            // Fall back to surface with gravity acceleration
            arcProgressAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(
                    durationMillis = (spinDurationMs * 0.46f).toInt(),
                    easing = CubicBezierEasing(0.55f, 0.06f, 0.88f, 0.40f)
                )
            )
            // Realistic tiny metallic micro-bounce on impact
            arcProgressAnim.animateTo(
                targetValue = 0.11f,
                animationSpec = tween(durationMillis = 75, easing = FastOutSlowInEasing)
            )
            arcProgressAnim.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.55f, stiffness = 520f)
            )
        }
        val wobbleJob = launch {
            wobbleZAnim.animateTo(wobbleDir * 14f, tween((spinDurationMs * 0.32f).toInt()))
            wobbleZAnim.animateTo(-wobbleDir * 9f, tween((spinDurationMs * 0.36f).toInt()))
            wobbleZAnim.animateTo(0f, spring(dampingRatio = 0.60f, stiffness = 360f))
        }

        spinJob.join()
        arcJob.join()
        wobbleJob.join()

        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        landGlowAnim.snapTo(1f)
        launch {
            landGlowAnim.animateTo(0f, tween(520, easing = FastOutSlowInEasing))
        }
        latestOnFinished(targetFace)
    }

    val rawDeg = rotationXAnim.value
    val normDeg = ((rawDeg % 360f) + 360f) % 360f
    val showingHeads = normDeg < 90f || normDeg >= 270f
    val cosTilt = abs(cos(normDeg * PI / 180.0)).toFloat()
    val sinTilt = abs(sin(normDeg * PI / 180.0)).toFloat()
    val arc = arcProgressAnim.value.coerceIn(0f, 1f)
    val landGlow = landGlowAnim.value.coerceIn(0f, 1f)

    val jumpPx = with(density) { (coinSize * 0.58f).toPx() } * arc
    val airScale = 1f + 0.24f * arc
    val shadowScale = (1f - 0.36f * arc).coerceIn(0.50f, 1f)
    val shadowAlpha = (0.52f - 0.30f * arc).coerceIn(0.14f, 0.55f)
    val edgeThicknessPx = with(density) { (coinSize * 0.085f).toPx() } * sinTilt

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(width = coinSize * 1.38f, height = coinSize * 1.48f)
                .clickable(enabled = !isFlipping, onClick = onTapCoin),
            contentAlignment = Alignment.BottomCenter
        ) {
            // Dynamic floor shadow + landing golden spark burst
            Canvas(
                modifier = Modifier
                    .padding(bottom = 8.dp)
                    .size(width = coinSize * 1.16f, height = coinSize * 0.28f)
            ) {
                val sw = size.width * shadowScale
                val sh = size.height * shadowScale
                drawOval(
                    brush = Brush.radialGradient(
                        0f to Color.Black.copy(alpha = shadowAlpha),
                        0.68f to Color.Black.copy(alpha = shadowAlpha * 0.42f),
                        1f to Color.Transparent,
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = sw * 0.52f
                    ),
                    topLeft = Offset((size.width - sw) / 2f, (size.height - sh) / 2f),
                    size = Size(sw, sh)
                )
                if (landGlow > 0.02f) {
                    val ringR = size.width * (0.28f + (1f - landGlow) * 0.36f)
                    drawOval(
                        color = Color(0xFFFFDF70).copy(alpha = landGlow * 0.65f),
                        topLeft = Offset(size.width / 2f - ringR, size.height / 2f - ringR * 0.24f),
                        size = Size(ringR * 2f, ringR * 0.48f),
                        style = Stroke(width = (2.4.dp.toPx() * landGlow).coerceAtLeast(0.8.dp.toPx()))
                    )
                }
            }

            // Sparkle rays around the coin on landing
            if (landGlow > 0.03f) {
                Canvas(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp)
                        .size(coinSize * 1.32f)
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val rStart = size.minDimension * (0.38f + (1f - landGlow) * 0.08f)
                    val rEnd = size.minDimension * (0.45f + (1f - landGlow) * 0.14f)
                    for (k in 0 until 12) {
                        val a = (k * 30.0) * PI / 180.0
                        val sx = cx + (cos(a) * rStart).toFloat()
                        val sy = cy + (sin(a) * rStart).toFloat()
                        val ex = cx + (cos(a) * rEnd).toFloat()
                        val ey = cy + (sin(a) * rEnd).toFloat()
                        drawLine(
                            color = Color(0xFFFFE57F).copy(alpha = landGlow * 0.85f),
                            start = Offset(sx, sy),
                            end = Offset(ex, ey),
                            strokeWidth = 2.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            // 3D Coin Body (Thickness Edge + Front/Back Engraved Metallic Face)
            Box(
                modifier = Modifier
                    .padding(bottom = 22.dp)
                    .size(coinSize)
                    .graphicsLayer {
                        translationY = -jumpPx
                        scaleX = airScale
                        scaleY = airScale
                        rotationZ = wobbleZAnim.value
                    },
                contentAlignment = Alignment.Center
            ) {
                // Metallic rim thickness slab visible when coin turns edge-on (~90° / 270°)
                if (sinTilt > 0.08f) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val rx = size.width * 0.495f
                        val ry = (size.height * 0.495f * cosTilt).coerceAtLeast(edgeThicknessPx * 0.42f)
                        val offsetSign = if (normDeg in 0f..180f) 1f else -1f
                        val rimHeight = (ry * 2f + edgeThicknessPx).coerceAtLeast(edgeThicknessPx)
                        drawOval(
                            brush = Brush.horizontalGradient(
                                0f to Color(0xFF7D5810),
                                0.25f to Color(0xFFD9A436),
                                0.50f to Color(0xFFFFEB99),
                                0.78f to Color(0xFFC08A22),
                                1f to Color(0xFF6B480A)
                            ),
                            topLeft = Offset(cx - rx, cy - rimHeight / 2f + offsetSign * edgeThicknessPx * 0.22f),
                            size = Size(rx * 2f, rimHeight)
                        )
                    }
                }

                // True 3D perspective rotating coin disk
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            rotationX = normDeg
                            cameraDistance = 16f * density.density
                        },
                    contentAlignment = Alignment.Center
                ) {
                    // Counter-rotate back face by 180° around X so "פלי" is ALWAYS right-side-up!
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                if (!showingHeads) rotationX = 180f
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        CoinFaceCanvas(
                            isHeads = showingHeads,
                            isEn = isEn,
                            glintBias = (sin(normDeg * PI / 180.0).toFloat() * 0.35f) + landGlow * 0.45f,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CoinFaceCanvas(
    isHeads: Boolean,
    isEn: Boolean,
    glintBias: Float,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(w, h) * 0.49f

            // Outer milled metallic coin bezel
            val outerColors = if (isHeads) {
                listOf(Color(0xFFFFF1A8), Color(0xFFE8B43C), Color(0xFFB57A16), Color(0xFF8C5B0B))
            } else {
                listOf(Color(0xFFF4F7FB), Color(0xFFC5D2E3), Color(0xFF8697AD), Color(0xFF56657A))
            }
            drawCircle(
                brush = Brush.linearGradient(
                    colors = outerColors,
                    start = Offset(w * 0.14f, h * 0.10f),
                    end = Offset(w * 0.88f, h * 0.92f)
                ),
                radius = r,
                center = Offset(cx, cy)
            )

            // 44 milled edge notches around the circumference
            val notchR1 = r * 0.91f
            val notchR2 = r * 0.975f
            val notchColor = if (isHeads) Color(0xFF6E4606).copy(alpha = 0.52f) else Color(0xFF3E4C5E).copy(alpha = 0.52f)
            for (i in 0 until 44) {
                val deg = i * (360f / 44f)
                rotate(deg, pivot = Offset(cx, cy)) {
                    drawLine(
                        color = notchColor,
                        start = Offset(cx, cy - notchR1),
                        end = Offset(cx, cy - notchR2),
                        strokeWidth = (r * 0.022f).coerceAtLeast(1.1f),
                        cap = StrokeCap.Round
                    )
                }
            }

            // Inner recessed medallion face
            val innerR = r * 0.86f
            val faceBrush = if (isHeads) {
                Brush.radialGradient(
                    0f to Color(0xFFFFF4BC),
                    0.55f to Color(0xFFE7B138),
                    0.92f to Color(0xFFC4881E),
                    1f to Color(0xFF8F5D0C),
                    center = Offset(cx - r * 0.18f, cy - r * 0.22f),
                    radius = innerR * 1.35f
                )
            } else {
                Brush.radialGradient(
                    0f to Color(0xFFFFFFFF),
                    0.55f to Color(0xFFC8D6E6),
                    0.92f to Color(0xFF94A6BC),
                    1f to Color(0xFF5E6E82),
                    center = Offset(cx - r * 0.18f, cy - r * 0.22f),
                    radius = innerR * 1.35f
                )
            }
            drawCircle(brush = faceBrush, radius = innerR, center = Offset(cx, cy))

            // Recessed inner ring border
            drawCircle(
                color = if (isHeads) Color(0xFF7B4F08).copy(alpha = 0.55f) else Color(0xFF425266).copy(alpha = 0.55f),
                radius = innerR,
                center = Offset(cx, cy),
                style = Stroke(width = (r * 0.032f).coerceAtLeast(1.5f))
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.42f),
                radius = innerR * 0.94f,
                center = Offset(cx, cy),
                style = Stroke(width = (r * 0.016f).coerceAtLeast(1f))
            )

            // Embossed Coin Emblem (Olive Tree for עץ / Royal Crown + Note for פלי)
            val embossDark = if (isHeads) Color(0xFF6B4204) else Color(0xFF2B394B)
            val embossLight = if (isHeads) Color(0xFFFFF6C7) else Color(0xFFF6FAFF)
            val emY = cy - r * 0.16f

            if (isHeads) {
                // Classic Embossed Olive Tree ("עץ")
                val trunkPath = Path().apply {
                    moveTo(cx - r * 0.06f, emY + r * 0.34f)
                    quadraticTo(cx - r * 0.03f, emY + r * 0.12f, cx - r * 0.04f, emY - r * 0.04f)
                    lineTo(cx + r * 0.04f, emY - r * 0.04f)
                    quadraticTo(cx + r * 0.03f, emY + r * 0.12f, cx + r * 0.06f, emY + r * 0.34f)
                    close()
                }
                drawPath(trunkPath, color = embossDark.copy(alpha = 0.85f))

                // Tree canopy puffs (embossed highlight + core)
                val puffs = listOf(
                    Triple(cx, emY - r * 0.24f, r * 0.17f),
                    Triple(cx - r * 0.17f, emY - r * 0.11f, r * 0.145f),
                    Triple(cx + r * 0.17f, emY - r * 0.11f, r * 0.145f),
                    Triple(cx - r * 0.10f, emY - r * 0.23f, r * 0.125f),
                    Triple(cx + r * 0.10f, emY - r * 0.23f, r * 0.125f),
                    Triple(cx, emY - r * 0.08f, r * 0.15f)
                )
                puffs.forEach { (px, py, pr) ->
                    drawCircle(color = embossLight.copy(alpha = 0.55f), radius = pr, center = Offset(px - 1.5f, py - 1.5f))
                }
                puffs.forEach { (px, py, pr) ->
                    drawCircle(color = embossDark.copy(alpha = 0.80f), radius = pr * 0.90f, center = Offset(px, py))
                }
                // Ground hill arc
                drawLine(
                    color = embossDark.copy(alpha = 0.78f),
                    start = Offset(cx - r * 0.24f, emY + r * 0.34f),
                    end = Offset(cx + r * 0.24f, emY + r * 0.34f),
                    strokeWidth = (r * 0.045f).coerceAtLeast(2f),
                    cap = StrokeCap.Round
                )
            } else {
                // Classic Embossed Crown / Emblem ("פלי")
                val crown = Path().apply {
                    moveTo(cx - r * 0.28f, emY + r * 0.22f)
                    lineTo(cx - r * 0.32f, emY - r * 0.14f)
                    lineTo(cx - r * 0.13f, emY + r * 0.02f)
                    lineTo(cx, emY - r * 0.26f)
                    lineTo(cx + r * 0.13f, emY + r * 0.02f)
                    lineTo(cx + r * 0.32f, emY - r * 0.14f)
                    lineTo(cx + r * 0.28f, emY + r * 0.22f)
                    close()
                }
                drawPath(crown, color = embossLight.copy(alpha = 0.58f), style = Stroke(width = (r * 0.055f).coerceAtLeast(2.2f), join = StrokeJoin.Round))
                drawPath(crown, color = embossDark.copy(alpha = 0.82f))
                // Crown jewels on tips
                listOf(
                    Offset(cx - r * 0.32f, emY - r * 0.18f),
                    Offset(cx, emY - r * 0.30f),
                    Offset(cx + r * 0.32f, emY - r * 0.18f)
                ).forEach { pt ->
                    drawCircle(color = embossDark.copy(alpha = 0.85f), radius = r * 0.048f, center = pt)
                    drawCircle(color = embossLight.copy(alpha = 0.80f), radius = r * 0.024f, center = Offset(pt.x - 1f, pt.y - 1f))
                }
                // Crown base band
                drawLine(
                    color = embossDark.copy(alpha = 0.84f),
                    start = Offset(cx - r * 0.28f, emY + r * 0.30f),
                    end = Offset(cx + r * 0.28f, emY + r * 0.30f),
                    strokeWidth = (r * 0.055f).coerceAtLeast(2.2f),
                    cap = StrokeCap.Round
                )
            }

            // Diagonal Metallic Specular Gleam Sweep
            val sheenShift = glintBias.coerceIn(-0.6f, 0.9f)
            drawCircle(
                brush = Brush.linearGradient(
                    0f to Color.Transparent,
                    (0.32f + sheenShift * 0.18f).coerceIn(0.15f, 0.55f) to Color.White.copy(alpha = (0.34f + abs(glintBias) * 0.22f).coerceAtMost(0.58f)),
                    (0.58f + sheenShift * 0.18f).coerceIn(0.42f, 0.88f) to Color.Transparent,
                    start = Offset(cx - r, cy - r),
                    end = Offset(cx + r, cy + r)
                ),
                radius = innerR,
                center = Offset(cx, cy)
            )
        }

        // Embossed Face Text at bottom arc of coin
        Text(
            text = if (isHeads) {
                if (isEn) "HEADS" else "עץ"
            } else {
                if (isEn) "TAILS" else "פלי"
            },
            color = if (isHeads) Color(0xFF5A3500) else Color(0xFF223041),
            fontSize = if (isEn) 13.sp else 18.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 0.8.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp)
        )
    }
}

@Composable
fun CoinTossSearchCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val str = state.strings
    val isEn = str.isEn
    val lg = LocalLiquidGlass.current

    var currentFace by remember { mutableStateOf(CoinFace.HEADS) }
    var targetFace by remember { mutableStateOf(CoinFace.HEADS) }
    var isFlipping by remember { mutableStateOf(false) }
    var flipNonce by remember { mutableIntStateOf(0) }
    var headsCount by remember { mutableIntStateOf(0) }
    var tailsCount by remember { mutableIntStateOf(0) }
    var hasFlippedOnce by remember { mutableStateOf(false) }
    var showFullStage by remember { mutableStateOf(false) }

    fun launchFlip() {
        if (isFlipping) return
        val next = if (Random.nextBoolean()) CoinFace.HEADS else CoinFace.TAILS
        targetFace = next
        isFlipping = true
        flipNonce++
    }

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.AutoAwesome, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(16.dp))
                Text(
                    text = str.t("גורל עץ או פלי", "Heads or Tails Coin Flip"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.5.sp
                )
            }
            TextButton(
                onClick = { showFullStage = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Icon(Icons.Rounded.OpenInFull, null, tint = lgAccent(), modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(str.t("מסך מלא", "Full Screen"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 22.dp, tintColor = Color(0xFFFFD54F), tintStrength = 0.18f, activeGlow = true)
                    else Modifier
                ),
            shape = RoundedCornerShape(if (lg.isActive) 22.dp else 18.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF171A21))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.radialGradient(
                            0f to Color(0xFFFFC93C).copy(alpha = 0.16f),
                            0.72f to Color.Transparent,
                            center = Offset(480f, 180f),
                            radius = 520f
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Realistic3DFlipCoin(
                        coinSize = 116.dp,
                        currentFace = currentFace,
                        isFlipping = isFlipping,
                        flipTriggerNonce = flipNonce,
                        targetFace = targetFace,
                        isEn = isEn,
                        onFlipFinished = { landed ->
                            currentFace = landed
                            isFlipping = false
                            hasFlippedOnce = true
                            if (landed == CoinFace.HEADS) headsCount++ else tailsCount++
                        },
                        onTapCoin = { launchFlip() }
                    )

                    val statusLabel = when {
                        isFlipping -> str.t("המטבע באוויר...", "Flipping in mid-air...")
                        !hasFlippedOnce -> str.t("לחץ על המטבע להטלה אקראית", "Tap the coin to flip!")
                        currentFace == CoinFace.HEADS -> str.t("יצא: עץ!", "Result: HEADS!")
                        else -> str.t("יצא: פלי!", "Result: TAILS!")
                    }
                    Text(
                        text = statusLabel,
                        color = when {
                            isFlipping -> Color(0xFFFFE082)
                            !hasFlippedOnce -> SpotifySubtle
                            currentFace == CoinFace.HEADS -> Color(0xFFFFD54F)
                            else -> Color(0xFFD6E4F5)
                        },
                        fontSize = if (hasFlippedOnce && !isFlipping) 20.sp else 13.5.sp,
                        fontWeight = FontWeight.Black
                    )

                    if (headsCount + tailsCount > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = str.t("עץ: $headsCount  •  פלי: $tailsCount", "Heads: $headsCount  •  Tails: $tailsCount"),
                            color = SpotifySubtle,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { launchFlip() },
                            enabled = !isFlipping,
                            colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1.25f).height(42.dp)
                        ) {
                            Icon(Icons.Rounded.Cached, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (isFlipping) str.t("מסתובב...", "Flipping...") else str.t("הטל מטבע", "Flip Coin"),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.5.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { showFullStage = true },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color(0xFFFFD54F).copy(alpha = 0.55f)),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = str.t("הכרע בין 2 שירים", "Decide 2 Songs"),
                                color = SpotifyWhite,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFullStage) {
        FullScreenCoinTossDialog(
            state = state,
            vm = vm,
            initialHeads = headsCount,
            initialTails = tailsCount,
            onDismiss = { showFullStage = false }
        )
    }
}

@Composable
fun FullScreenCoinTossDialog(
    state: UiState,
    vm: AppViewModel,
    initialHeads: Int = 0,
    initialTails: Int = 0,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    var currentFace by remember { mutableStateOf(CoinFace.HEADS) }
    var targetFace by remember { mutableStateOf(CoinFace.HEADS) }
    var isFlipping by remember { mutableStateOf(false) }
    var flipNonce by remember { mutableIntStateOf(0) }
    var headsCount by remember { mutableIntStateOf(initialHeads) }
    var tailsCount by remember { mutableIntStateOf(initialTails) }
    var history by remember { mutableStateOf<List<CoinFace>>(emptyList()) }
    var duelMode by remember { mutableStateOf(false) }
    var optionHeadsText by remember { mutableStateOf(state.playlists.getOrNull(0)?.name ?: str.t("אפשרות א׳ (עץ)", "Option A (Heads)")) }
    var optionTailsText by remember { mutableStateOf(state.playlists.getOrNull(1)?.name ?: str.t("אפשרות ב׳ (פלי)", "Option B (Tails)")) }

    val matchingHeadsPlaylist = remember(optionHeadsText, state.playlists) {
        state.playlists.firstOrNull { it.name.equals(optionHeadsText.trim(), ignoreCase = true) && it.tracks.isNotEmpty() }
    }
    val matchingTailsPlaylist = remember(optionTailsText, state.playlists) {
        state.playlists.firstOrNull { it.name.equals(optionTailsText.trim(), ignoreCase = true) && it.tracks.isNotEmpty() }
    }

    fun launchFlip() {
        if (isFlipping) return
        targetFace = if (Random.nextBoolean()) CoinFace.HEADS else CoinFace.TAILS
        isFlipping = true
        flipNonce++
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF141824), Color(0xFF0A0D14), Color(0xFF05070B))
                    )
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = str.t("עץ או פלי", "Heads or Tails"),
                            color = Color(0xFFFFD54F),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = str.t("לחץ על המטבע להטלה תלת-ממדית אקראית", "Tap the coin for a realistic 3D toss"),
                            color = SpotifySubtle,
                            fontSize = 12.sp
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))
                    ) {
                        Icon(Icons.Rounded.Close, "Close", tint = SpotifyWhite)
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !duelMode,
                        onClick = { duelMode = false },
                        label = { Text(str.t("עץ / פלי קלאסי", "Classic Heads / Tails"), fontSize = 12.sp) }
                    )
                    FilterChip(
                        selected = duelMode,
                        onClick = { duelMode = true },
                        label = { Text(str.t("הכרעה בין 2 אפשרויות", "Decide Between 2 Choices"), fontSize = 12.sp) }
                    )
                }

                if (duelMode) {
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = optionHeadsText,
                            onValueChange = { optionHeadsText = it },
                            label = { Text(str.t("עץ (זהב)", "Heads (Gold)"), fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = optionTailsText,
                            onValueChange = { optionTailsText = it },
                            label = { Text(str.t("פלי (כסף)", "Tails (Silver)"), fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (state.playlists.size >= 2) {
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = {
                                val two = state.playlists.filter { it.tracks.isNotEmpty() }.shuffled().take(2)
                                if (two.size == 2) {
                                    optionHeadsText = two[0].name
                                    optionTailsText = two[1].name
                                }
                            }
                        ) {
                            Icon(Icons.Rounded.Shuffle, null, tint = lgAccent(), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("בחר 2 פלייליסטים אקראיים מהספרייה", "Pick 2 Random Playlists from Library"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Realistic3DFlipCoin(
                    coinSize = 178.dp,
                    currentFace = currentFace,
                    isFlipping = isFlipping,
                    flipTriggerNonce = flipNonce,
                    targetFace = targetFace,
                    isEn = isEn,
                    onFlipFinished = { landed ->
                        currentFace = landed
                        isFlipping = false
                        if (landed == CoinFace.HEADS) headsCount++ else tailsCount++
                        history = (listOf(landed) + history).take(10)
                    },
                    onTapCoin = { launchFlip() }
                )

                Spacer(Modifier.height(8.dp))

                val winnerTitle = when {
                    isFlipping -> str.t("באוויר...", "In the air...")
                    history.isEmpty() -> str.t("מוכן להטלה!", "Ready to flip!")
                    duelMode -> {
                        val picked = if (currentFace == CoinFace.HEADS) optionHeadsText.ifBlank { str.t("עץ", "Heads") }
                        else optionTailsText.ifBlank { str.t("פלי", "Tails") }
                        str.t("הזוכה: $picked", "Winner: $picked")
                    }
                    currentFace == CoinFace.HEADS -> str.t("עץ!", "HEADS!")
                    else -> str.t("פלי!", "TAILS!")
                }
                Text(
                    text = winnerTitle,
                    color = if (currentFace == CoinFace.HEADS) Color(0xFFFFD54F) else Color(0xFFD6E4F5),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center
                )

                val winningPlaylist = if (duelMode && !isFlipping && history.isNotEmpty()) {
                    if (currentFace == CoinFace.HEADS) matchingHeadsPlaylist else matchingTailsPlaylist
                } else null

                if (winningPlaylist != null) {
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            vm.playTrack(winningPlaylist.tracks.first(), winningPlaylist.tracks, sourcePlaylist = winningPlaylist)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("נגן את \"${winningPlaylist.name}\" עכשיו!", "Play \"${winningPlaylist.name}\" Now!"), fontWeight = FontWeight.ExtraBold)
                    }
                }

                Spacer(Modifier.height(16.dp))

                Button(
                    onClick = { launchFlip() },
                    enabled = !isFlipping,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color(0xFF1A1200)),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth(0.75f).height(50.dp)
                ) {
                    Icon(Icons.Rounded.Cached, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isFlipping) str.t("מסתובב...", "Flipping...") else str.t("הטל מטבע!", "Flip Coin!"),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Black
                    )
                }

                Spacer(Modifier.height(18.dp))

                // Scoreboard & Recent Toss History
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                        Text(str.t("עץ", "HEADS"), color = Color(0xFFFFD54F), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        Text("$headsCount", color = SpotifyWhite, fontSize = 22.sp, fontWeight = FontWeight.Black)
                    }
                    Box(Modifier.width(1.dp).height(34.dp).background(Color.White.copy(alpha = 0.14f)))
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                        Text(str.t("פלי", "TAILS"), color = Color(0xFFD6E4F5), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        Text("$tailsCount", color = SpotifyWhite, fontSize = 22.sp, fontWeight = FontWeight.Black)
                    }
                    if (headsCount + tailsCount > 0) {
                        TextButton(onClick = { headsCount = 0; tailsCount = 0; history = emptyList() }) {
                            Text(str.t("אפס", "Reset"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (history.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(history.size) { idx ->
                            val f = history[idx]
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (f == CoinFace.HEADS) Color(0xFF4A3810) else Color(0xFF283344))
                                    .border(1.dp, if (f == CoinFace.HEADS) Color(0xFFFFD54F) else Color(0xFF9EB4CC), RoundedCornerShape(50))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (f == CoinFace.HEADS) str.t("עץ", "H") else str.t("פלי", "T"),
                                    color = SpotifyWhite,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// 2. MUSICAL SURPRISE ROULETTE WHEEL ("גלגל מזל מוזיקלי" — מה לשמוע עכשיו?)
// =====================================================================

private data class RouletteEntry(
    val title: String,
    val subtitle: String,
    val playlist: Playlist? = null,
    val track: Track? = null
)

@Composable
fun SurpriseRouletteSearchCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val str = state.strings
    val lg = LocalLiquidGlass.current
    var showSheet by remember { mutableStateOf(false) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintColor = lgAccent(), tintStrength = 0.20f, activeGlow = true) else Modifier)
            .clickable { showSheet = true },
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(52.dp).clip(CircleShape).background(lgAccent().copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Casino, null, tint = lgAccent(), modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(str.t("גלגל מזל מוזיקלי — תפתיע אותי!", "Musical Spin Wheel — Surprise Me!"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                Text(str.t("סובב את הגלגל וגלה מה מתנגן עכשיו מהספרייה שלך", "Spin the wheel to pick a playlist or song from your library"), color = SpotifySubtle, fontSize = 12.sp)
            }
            Icon(Icons.Rounded.PlayArrow, null, tint = lgAccent(), modifier = Modifier.size(26.dp))
        }
    }

    if (showSheet) {
        SurpriseRouletteSheet(state = state, vm = vm, onDismiss = { showSheet = false })
    }
}

@Composable
fun SurpriseRouletteSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableIntStateOf(0) } // 0=Playlists, 1=Liked Songs, 2=Recent
    var wheelAngle by remember { mutableFloatStateOf(0f) }
    val wheelAnim = remember { Animatable(0f) }
    var isSpinning by remember { mutableStateOf(false) }
    var winner by remember { mutableStateOf<RouletteEntry?>(null) }

    val entries = remember(mode, state.playlists, state.likedTracks, state.recentTracks, state.trendingSongs) {
        when (mode) {
            0 -> {
                val pls = state.playlists.filter { it.tracks.isNotEmpty() }.take(8)
                if (pls.size >= 2) pls.map { RouletteEntry(it.name, "${it.tracks.size} ${str.songs}", playlist = it) }
                else state.likedTracks.take(8).map { RouletteEntry(it.title, it.artist, track = it) }
            }
            1 -> state.likedTracks.shuffled().take(8).map { RouletteEntry(it.title, it.artist, track = it) }
            else -> (state.recentTracks + state.trendingSongs).distinctBy { it.id }.take(8).map { RouletteEntry(it.title, it.artist, track = it) }
        }
    }

    val sliceColors = remember {
        listOf(
            Color(0xFF1DB954), Color(0xFF2D7FF9), Color(0xFFE8115B), Color(0xFFFF9800),
            Color(0xFF8E24AA), Color(0xFF00ACC1), Color(0xFFD84315), Color(0xFF43A047)
        )
    }

    fun spinWheel() {
        if (isSpinning || entries.size < 2) return
        isSpinning = true
        winner = null
        val chosenIdx = Random.nextInt(entries.size)
        val sliceDeg = 360f / entries.size.toFloat()
        // Pointer is at TOP (270 deg in Canvas coordinates). Align slice center to 270 deg!
        val chosenCenterDeg = chosenIdx * sliceDeg + sliceDeg / 2f
        val curMod = ((wheelAnim.value % 360f) + 360f) % 360f
        val neededMod = ((270f - chosenCenterDeg) % 360f + 360f) % 360f
        val deltaToTarget = ((neededMod - curMod) + 360f) % 360f
        val spins = Random.nextInt(5, 8) * 360f
        val targetAngle = wheelAnim.value + spins + deltaToTarget

        scope.launch {
            var lastTickSlice = -1
            wheelAnim.animateTo(
                targetValue = targetAngle,
                animationSpec = tween(durationMillis = 3200, easing = CubicBezierEasing(0.10f, 0.88f, 0.18f, 1.0f))
            ) {
                wheelAngle = value
                val curSlice = ((((270f - value) % 360f) + 360f) % 360f / sliceDeg).toInt()
                if (curSlice != lastTickSlice) {
                    lastTickSlice = curSlice
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
            wheelAngle = wheelAnim.value
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            winner = entries[chosenIdx]
            isSpinning = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(str.t("גלגל מזל מוזיקלי", "Musical Surprise Wheel"), fontSize = 20.sp, fontWeight = FontWeight.Black)
            Text(str.t("לא יודע מה לשמוע? סובב את הגלגל!", "Can't decide what to play? Spin the wheel!"), color = SpotifySubtle, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = mode == 0, onClick = { if (!isSpinning) { mode = 0; winner = null } }, label = { Text(str.t("פלייליסטים", "Playlists"), fontSize = 11.5.sp) })
                FilterChip(selected = mode == 1, onClick = { if (!isSpinning) { mode = 1; winner = null } }, label = { Text(str.t("אהובים", "Liked"), fontSize = 11.5.sp) })
                FilterChip(selected = mode == 2, onClick = { if (!isSpinning) { mode = 2; winner = null } }, label = { Text(str.t("אחרונים", "Recent"), fontSize = 11.5.sp) })
            }

            Spacer(Modifier.height(14.dp))

            if (entries.size < 2) {
                Text(str.t("הוסף לפחות 2 שירים או פלייליסטים כדי לסובב את הגלגל", "Add at least 2 songs or playlists to spin"), color = SpotifySubtle, modifier = Modifier.padding(vertical = 32.dp))
            } else {
                Box(modifier = Modifier.size(230.dp), contentAlignment = Alignment.Center) {
                    Canvas(
                        modifier = Modifier
                            .size(210.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !isSpinning) { spinWheel() }
                    ) {
                        val n = entries.size
                        val sweep = 360f / n.toFloat()
                        val r = size.minDimension / 2f
                        for (i in 0 until n) {
                            val startAngle = wheelAngle + i * sweep
                            drawArc(
                                color = sliceColors[i % sliceColors.size],
                                startAngle = startAngle,
                                sweepAngle = sweep,
                                useCenter = true,
                                topLeft = Offset.Zero,
                                size = size
                            )
                            drawArc(
                                color = Color.Black.copy(alpha = 0.25f),
                                startAngle = startAngle,
                                sweepAngle = sweep,
                                useCenter = true,
                                topLeft = Offset.Zero,
                                size = size,
                                style = Stroke(width = 1.6.dp.toPx())
                            )
                        }
                        drawCircle(
                            color = Color.White.copy(alpha = 0.35f),
                            radius = r - 1.dp.toPx(),
                            style = Stroke(width = 2.5.dp.toPx())
                        )
                    }

                    // Center Spin Hub
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF10151F))
                            .border(2.dp, lgAccent(), CircleShape)
                            .clickable(enabled = !isSpinning) { spinWheel() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isSpinning) "..." else str.t("סובב", "SPIN"),
                            color = lgAccent(),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Black
                        )
                    }

                    // Top Pointer Triangle
                    Canvas(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .size(24.dp)
                    ) {
                        val tri = Path().apply {
                            moveTo(size.width / 2f, size.height)
                            lineTo(0f, 0f)
                            lineTo(size.width, 0f)
                            close()
                        }
                        drawPath(tri, color = Color(0xFFFFD54F))
                    }
                }

                Spacer(Modifier.height(12.dp))

                AnimatedVisibility(
                    visible = winner != null,
                    enter = scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)) + fadeIn(),
                    exit = scaleOut() + fadeOut()
                ) {
                    winner?.let { w ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = lgCardBg()),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.EmojiEvents, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(28.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(w.title, color = lgAccent(), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(w.subtitle, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Button(
                                    onClick = {
                                        if (w.playlist != null) {
                                            vm.playTrack(w.playlist.tracks.first(), w.playlist.tracks, sourcePlaylist = w.playlist)
                                        } else if (w.track != null) {
                                            val pool = entries.mapNotNull { it.track }.ifEmpty { listOf(w.track) }
                                            vm.playTrack(w.track, pool)
                                        }
                                        onDismiss()
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                ) {
                                    Text(str.t("נגן!", "Play!"), fontWeight = FontWeight.Black)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { spinWheel() },
                    enabled = !isSpinning,
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.Rounded.Casino, null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (isSpinning) str.t("מסתובב...", "Spinning...") else str.t("סובב את הגלגל!", "Spin the Wheel!"),
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }
    }
}

// =====================================================================
// 3. EXACT-DURATION COMMUTE / WORKOUT PLAYLIST BUILDER (לפי דקות מדויקות!)
// =====================================================================

private fun buildExactDurationTracklist(
    pool: List<Track>,
    targetMinutes: Int
): List<Track> {
    if (pool.isEmpty()) return emptyList()
    val targetMs = targetMinutes * 60_000L
    val shuffled = pool.distinctBy { it.id }.shuffled()
    val result = mutableListOf<Track>()
    var accMs = 0L
    val remaining = shuffled.toMutableList()

    while (remaining.isNotEmpty() && accMs < targetMs - 45_000L) {
        val leftMs = targetMs - accMs
        val pickIdx = if (leftMs <= 360_000L) {
            // Near target: pick the song whose duration lands closest to the exact minute!
            remaining.indices.minByOrNull { idx ->
                val d = remaining[idx].durationMs.takeIf { it > 30_000L } ?: 205_000L
                abs(leftMs - d)
            } ?: 0
        } else 0
        val chosen = remaining.removeAt(pickIdx)
        val dur = chosen.durationMs.takeIf { it > 30_000L } ?: 205_000L
        if (result.isNotEmpty() && (accMs + dur) > targetMs + 110_000L && leftMs < 150_000L) {
            break
        }
        result.add(chosen)
        accMs += dur
    }
    return result
}

@Composable
fun CommutePlaylistBuilderSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    var targetMin by remember { mutableIntStateOf(25) }
    var sourceMode by remember { mutableIntStateOf(0) } // 0=All Library, 1=Liked, 2=Offline Only
    var refreshSeed by remember { mutableIntStateOf(0) }

    val candidatePool = remember(sourceMode, state.likedTracks, state.recentTracks, state.playlists, state.offlineTrackIds, state.localAudioTracks) {
        val all = (state.likedTracks + state.playlists.flatMap { it.tracks } + state.recentTracks + state.localAudioTracks)
            .distinctBy { it.id }
            .filterNot { it.isPodcastOrAudiobook }
        when (sourceMode) {
            1 -> state.likedTracks.filterNot { it.isPodcastOrAudiobook }
            2 -> all.filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
            else -> all
        }
    }

    val generatedTracks = remember(candidatePool, targetMin, refreshSeed) {
        buildExactDurationTracklist(candidatePool, targetMin)
    }
    val totalMs = remember(generatedTracks) {
        generatedTracks.sumOf { it.durationMs.takeIf { d -> d > 30_000L } ?: 205_000L }
    }
    val totalMin = (totalMs / 60_000L).toInt()
    val totalSecRem = ((totalMs % 60_000L) / 1000L).toInt()

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Timer, null, tint = lgAccent(), modifier = Modifier.size(24.dp))
                Column {
                    Text(str.t("בונה פלייליסט לפי זמן מדויק", "Exact-Duration Playlist Builder"), fontSize = 18.5.sp, fontWeight = FontWeight.ExtraBold)
                    Text(str.t("מותאם בדיוק לאורך הנסיעה, ההליכה או האימון שלך", "Matches your exact commute, walk or workout length"), color = SpotifySubtle, fontSize = 12.sp)
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(str.t("משך זמן מבוקש:", "Target Duration:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(str.t("$targetMin דקות", "$targetMin min"), color = lgAccent(), fontWeight = FontWeight.Black, fontSize = 18.sp)
            }

            Slider(
                value = targetMin.toFloat(),
                onValueChange = { targetMin = it.roundToInt().coerceIn(5, 120) },
                valueRange = 5f..120f,
                colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent())
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(listOf(10, 15, 20, 25, 30, 40, 45, 60, 90)) { m ->
                    FilterChip(
                        selected = targetMin == m,
                        onClick = { targetMin = m },
                        label = { Text("${m}m", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                FilterChip(selected = sourceMode == 0, onClick = { sourceMode = 0 }, label = { Text(str.t("כל הספרייה", "All Library"), fontSize = 11.5.sp) })
                FilterChip(selected = sourceMode == 1, onClick = { sourceMode = 1 }, label = { Text(str.t("אהובים", "Liked"), fontSize = 11.5.sp) })
                FilterChip(selected = sourceMode == 2, onClick = { sourceMode = 2 }, label = { Text(str.t("אופליין בלבד", "Offline Only"), fontSize = 11.5.sp) })
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = lgCardBg()),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(
                                str.t(
                                    "${generatedTracks.size} שירים • ${totalMin}:%02d דק׳".format(totalSecRem),
                                    "${generatedTracks.size} songs • ${totalMin}:%02d min".format(totalSecRem)
                                ),
                                color = lgAccent(),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp
                            )
                            Text(
                                str.t("תצוגה מקדימה של הרשימה שנבנתה:", "Generated tracklist preview:"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        IconButton(onClick = { refreshSeed++ }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Refresh, "Reshuffle", tint = lgAccent())
                        }
                    }
                    if (generatedTracks.isEmpty()) {
                        Text(str.t("אין מספיק שירים במקור שבחרת — בחר 'כל הספרייה'", "Not enough tracks in this source — try 'All Library'"), color = SpotifySubtle, fontSize = 12.sp)
                    } else {
                        generatedTracks.take(5).forEach { t ->
                            Text("• ${t.title} — ${t.artist}", color = SpotifyWhite, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (generatedTracks.size > 5) {
                            Text(str.t("+ עוד ${generatedTracks.size - 5} שירים...", "+ ${generatedTracks.size - 5} more songs..."), color = SpotifySubtle, fontSize = 11.5.sp)
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (generatedTracks.isNotEmpty()) {
                            vm.playTrack(generatedTracks.first(), generatedTracks)
                            onDismiss()
                        }
                    },
                    enabled = generatedTracks.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1.1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("נגן עכשיו", "Play Now"), fontWeight = FontWeight.ExtraBold)
                }
                OutlinedButton(
                    onClick = {
                        if (generatedTracks.isNotEmpty()) {
                            val title = str.t("סט מדויק • $targetMin דקות", "Exact Set • ${targetMin}m")
                            vm.createPlaylist(
                                title,
                                initialTracks = generatedTracks,
                                isCollaborative = false,
                                description = str.t("נבנה אוטומטית למשך $targetMin דקות", "Auto-built for $targetMin minutes"),
                                isPublic = true,
                                coverBgHex = 0xFF1DB954L,
                                coverMode = "AUTO",
                                folderId = null
                            )
                            onDismiss()
                        }
                    },
                    enabled = generatedTracks.isNotEmpty(),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.65f)),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.PlaylistAdd, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("שמור כפלייליסט", "Save Playlist"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }
    }
}

// =====================================================================
// 4. SMART LIBRARY DUPLICATE & EMPTY PLAYLIST CLEANER ("מנקה ספרייה חכם")
// =====================================================================

private fun smartTrackDedupeKey(track: Track): String {
    val normTitle = track.title.lowercase()
        .replace(Regex("\\([^)]*(official|audio|video|lyrics|hd|4k|remaster)[^)]*\\)"), "")
        .replace(Regex("\\[[^\\]]*\\]"), "")
        .replace(Regex("[^\\p{L}\\p{N}]"), "")
    val normArtist = track.artist.lowercase()
        .replace(" - topic", "")
        .replace("vevo", "")
        .replace(Regex("[^\\p{L}\\p{N}]"), "")
    return if (normTitle.length >= 3) "$normTitle|$normArtist" else track.id
}

private fun dedupeTracksSmart(tracks: List<Track>): Pair<List<Track>, Int> {
    val seenIds = HashSet<String>(tracks.size)
    val seenKeys = HashSet<String>(tracks.size)
    val cleaned = ArrayList<Track>(tracks.size)
    var removed = 0
    for (t in tracks) {
        val k = smartTrackDedupeKey(t)
        if (!seenIds.add(t.id) || !seenKeys.add(k)) {
            removed++
        } else {
            cleaned.add(t)
        }
    }
    return cleaned to removed
}

@Composable
fun SmartLibraryCleanerSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings

    val likedDupesCount = remember(state.likedTracks) {
        dedupeTracksSmart(state.likedTracks).second
    }
    val playlistsWithDupes = remember(state.playlists) {
        state.playlists.mapNotNull { pl ->
            val (clean, removed) = dedupeTracksSmart(pl.tracks)
            if (removed > 0) Triple(pl, clean, removed) else null
        }
    }
    val emptyPlaylists = remember(state.playlists) {
        state.playlists.filter { it.tracks.isEmpty() }
    }
    val totalIssues = likedDupesCount + playlistsWithDupes.sumOf { it.third } + emptyPlaylists.size

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.CleaningServices, null, tint = lgAccent(), modifier = Modifier.size(23.dp))
                Column {
                    Text(str.t("מנקה כפילויות חכם לספרייה", "Smart Library Cleaner"), fontSize = 18.5.sp, fontWeight = FontWeight.ExtraBold)
                    Text(str.t("מזהה כפילויות גם כשמזהי השיר שונים + פלייליסטים ריקים", "Finds smart Title+Artist duplicates & empty playlists"), color = SpotifySubtle, fontSize = 12.sp)
                }
            }

            if (totalIssues == 0) {
                Card(colors = CardDefaults.cardColors(containerColor = lgCardBg()), shape = RoundedCornerShape(16.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Verified, null, tint = lgAccent(), modifier = Modifier.size(38.dp))
                        Text(str.t("הספרייה שלך נקייה ומסודרת!", "Your Library is Sparkly Clean!"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                        Text(str.t("לא נמצאו כפילויות או פלייליסטים ריקים.", "No duplicate tracks or empty playlists found."), color = SpotifySubtle, fontSize = 12.5.sp)
                    }
                }
            } else {
                Button(
                    onClick = {
                        if (likedDupesCount > 0) vm.removeDuplicatesFromLikedSongs()
                        playlistsWithDupes.forEach { (pl, clean, removed) ->
                            vm.replacePlaylistTracks(pl.id, clean, str.t("נוקו $removed כפילויות מ-${pl.name}", "Cleaned $removed dupes from ${pl.name}"))
                        }
                        vm.notifyStatus(str.t("הספרייה נוקתה! הוסרו ${likedDupesCount + playlistsWithDupes.sumOf { it.third }} כפילויות", "Cleaned ${likedDupesCount + playlistsWithDupes.sumOf { it.third }} duplicate songs!"))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    Icon(Icons.Rounded.AutoFixHigh, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("נקה את כל הכפילויות בלחיצה (${likedDupesCount + playlistsWithDupes.sumOf { it.third }})", "Clean All Duplicates (${likedDupesCount + playlistsWithDupes.sumOf { it.third }})"), fontWeight = FontWeight.ExtraBold)
                }

                if (likedDupesCount > 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(lgCardBg()).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(str.likedSongs, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(str.t("נמצאו $likedDupesCount שירים כפולים", "$likedDupesCount duplicate songs found"), color = Color(0xFFFFB74D), fontSize = 12.sp)
                        }
                        TextButton(onClick = { vm.removeDuplicatesFromLikedSongs() }) {
                            Text(str.t("נקה", "Clean"), color = lgAccent(), fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                playlistsWithDupes.forEach { (pl, clean, removed) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(lgCardBg()).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(pl.name, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(str.t("$removed כפילויות מתוך ${pl.tracks.size} שירים", "$removed duplicates out of ${pl.tracks.size} tracks"), color = Color(0xFFFFB74D), fontSize = 12.sp)
                        }
                        TextButton(onClick = {
                            vm.replacePlaylistTracks(pl.id, clean, str.t("נוקו $removed כפילויות מ-\"${pl.name}\"", "Cleaned $removed dupes from \"${pl.name}\""))
                        }) {
                            Text(str.t("נקה", "Clean"), color = lgAccent(), fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                if (emptyPlaylists.isNotEmpty()) {
                    Text(str.t("פלייליסטים ריקים (${emptyPlaylists.size}):", "Empty Playlists (${emptyPlaylists.size}):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    emptyPlaylists.forEach { pl ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(lgCardBg()).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(pl.name, color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = { vm.deletePlaylist(pl.id) }) {
                                Text(str.t("מחק", "Delete"), color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// 5. MUSIC COUNTDOWN ALARM / POWER-NAP FADE-IN STARTER (טיימר הפעלה עם שיר!)
// =====================================================================

data class MusicCountdownAlarmState(
    val active: Boolean = false,
    val triggerAtMs: Long = 0L,
    val totalSeconds: Int = 0,
    val remainingSeconds: Int = 0,
    val targetLabel: String = "",
    val targetTracks: List<Track> = emptyList(),
    val targetPlaylist: Playlist? = null,
    val fadeInEnabled: Boolean = true
)

object MusicCountdownAlarmManager {
    private val _state = MutableStateFlow(MusicCountdownAlarmState())
    val state: StateFlow<MusicCountdownAlarmState> = _state.asStateFlow()

    fun start(
        minutes: Int,
        label: String,
        tracks: List<Track>,
        playlist: Playlist? = null,
        fadeInEnabled: Boolean = true
    ) {
        val totalSec = (minutes.coerceIn(1, 180)) * 60
        _state.value = MusicCountdownAlarmState(
            active = true,
            triggerAtMs = System.currentTimeMillis() + totalSec * 1000L,
            totalSeconds = totalSec,
            remainingSeconds = totalSec,
            targetLabel = label,
            targetTracks = tracks,
            targetPlaylist = playlist,
            fadeInEnabled = fadeInEnabled
        )
    }

    fun updateRemaining(sec: Int) {
        _state.value = _state.value.copy(remainingSeconds = sec.coerceAtLeast(0))
    }

    fun cancel() {
        _state.value = MusicCountdownAlarmState()
    }
}

@Composable
fun MusicCountdownFloatingPill(
    vm: AppViewModel,
    isEn: Boolean,
    modifier: Modifier = Modifier
) {
    val alarm by MusicCountdownAlarmManager.state.collectAsState()
    val lg = LocalLiquidGlass.current

    LaunchedEffect(alarm.active, alarm.triggerAtMs) {
        if (!alarm.active) return@LaunchedEffect
        while (true) {
            val cur = MusicCountdownAlarmManager.state.value
            if (!cur.active) break
            val leftMs = cur.triggerAtMs - System.currentTimeMillis()
            if (leftMs <= 0L) {
                val tracksToPlay = cur.targetTracks
                val plToPlay = cur.targetPlaylist
                val doFadeIn = cur.fadeInEnabled
                val lbl = cur.targetLabel
                MusicCountdownAlarmManager.cancel()
                if (tracksToPlay.isNotEmpty()) {
                    if (doFadeIn) {
                        runCatching { vm.audioEngine.player.volume = 0.14f }
                    }
                    vm.playTrack(tracksToPlay.first(), tracksToPlay, sourcePlaylist = plToPlay, autoPlay = true)
                    vm.notifyStatus(
                        if (isEn) "Timer finished! Playing: $lbl"
                        else "הטיימר הסתיים! מפעיל: $lbl"
                    )
                    if (doFadeIn) {
                        launch {
                            for (step in 1..16) {
                                delay(380L)
                                val vol = (0.14f + 0.86f * (step / 16f)).coerceIn(0.14f, 1f)
                                runCatching { vm.audioEngine.player.volume = vol }
                            }
                        }
                    }
                }
                break
            }
            MusicCountdownAlarmManager.updateRemaining(((leftMs + 999L) / 1000L).toInt())
            delay(500L)
        }
    }

    AnimatedVisibility(
        visible = alarm.active,
        enter = slideInVertically { -it } + fadeIn(),
        exit = slideOutVertically { -it } + fadeOut(),
        modifier = modifier
    ) {
        val m = alarm.remainingSeconds / 60
        val s = alarm.remainingSeconds % 60
        Row(
            modifier = Modifier
                .then(
                    if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 50.dp, tintColor = Color(0xFFFFB74D), tintStrength = 0.30f, activeGlow = true)
                    else Modifier.clip(RoundedCornerShape(50)).background(Color(0xEE1E232D))
                )
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.Alarm, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(16.dp))
            Text(
                text = "%02d:%02d • %s".format(m, s, alarm.targetLabel.take(18)),
                color = SpotifyWhite,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                Icons.Rounded.Close,
                contentDescription = "Cancel",
                tint = Color(0xFFFF8A80),
                modifier = Modifier
                    .size(16.dp)
                    .clickable {
                        MusicCountdownAlarmManager.cancel()
                        vm.notifyStatus(if (isEn) "Music start timer cancelled" else "טיימר ההפעלה בוטל")
                    }
            )
        }
    }
}

@Composable
fun MusicCountdownAlarmSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val alarm by MusicCountdownAlarmManager.state.collectAsState()
    var minutes by remember { mutableIntStateOf(15) }
    var fadeIn by remember { mutableStateOf(true) }
    var selectedIdx by remember { mutableIntStateOf(0) }

    val targetOptions = remember(state.currentTrack, state.likedTracks, state.playlists) {
        buildList {
            state.currentTrack?.let { trk ->
                add(Triple(str.t("השיר הנוכחי: ${trk.title}", "Current: ${trk.title}"), listOf(trk), null as Playlist?))
            }
            if (state.likedTracks.isNotEmpty()) {
                add(Triple(str.likedSongs, state.likedTracks, null as Playlist?))
            }
            state.playlists.filter { it.tracks.isNotEmpty() }.take(8).forEach { pl ->
                add(Triple(pl.name, pl.tracks, pl))
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AlarmOn, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(24.dp))
                Column {
                    Text(str.t("טיימר הפעלה עם מוזיקה", "Music Start Timer (Power Nap)"), fontSize = 18.5.sp, fontWeight = FontWeight.ExtraBold)
                    Text(str.t("יפעיל אוטומטית את המוזיקה שלך בסיום הספירה לאחור עם Fade-In", "Starts your music automatically with gentle Fade-In when time ends"), color = SpotifySubtle, fontSize = 12.sp)
                }
            }

            if (alarm.active) {
                Card(colors = CardDefaults.cardColors(containerColor = lgHighlightTint()), shape = RoundedCornerShape(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(str.t("טיימר פעיל כעת", "Timer Running"), color = Color(0xFFFFD54F), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                            Text(
                                "%02d:%02d • %s".format(alarm.remainingSeconds / 60, alarm.remainingSeconds % 60, alarm.targetLabel),
                                color = SpotifyWhite,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        TextButton(onClick = { MusicCountdownAlarmManager.cancel() }) {
                            Text(str.cancel, color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(str.t("הפעל בעוד:", "Start music in:"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(str.t("$minutes דקות", "$minutes min"), color = lgAccent(), fontWeight = FontWeight.Black, fontSize = 18.sp)
            }

            Slider(
                value = minutes.toFloat(),
                onValueChange = { minutes = it.roundToInt().coerceIn(1, 120) },
                valueRange = 1f..120f,
                colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent())
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(listOf(5, 10, 15, 20, 30, 45, 60)) { m ->
                    FilterChip(
                        selected = minutes == m,
                        onClick = { minutes = m },
                        label = { Text("${m}m", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                    )
                }
            }

            if (targetOptions.isNotEmpty()) {
                Text(str.t("מה לנגן כשהזמן מסתיים?", "What should play when timer finishes?"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(targetOptions.size) { idx ->
                        val (lbl, _, _) = targetOptions[idx]
                        FilterChip(
                            selected = selectedIdx == idx,
                            onClick = { selectedIdx = idx },
                            label = { Text(lbl.take(22), fontSize = 11.5.sp, maxLines = 1) }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(str.t("עליית ווליום הדרגתית (Fade-In)", "Gentle Volume Fade-In"), color = SpotifyWhite, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(str.t("מתחיל חלש ועולה בעדינות במשך 6 שניות", "Starts softly and rises smoothly over 6 seconds"), color = SpotifySubtle, fontSize = 11.5.sp)
                }
                Switch(
                    checked = fadeIn,
                    onCheckedChange = { fadeIn = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
                )
            }

            Button(
                onClick = {
                    val chosen = targetOptions.getOrNull(selectedIdx)
                    if (chosen != null) {
                        MusicCountdownAlarmManager.start(
                            minutes = minutes,
                            label = chosen.first,
                            tracks = chosen.second,
                            playlist = chosen.third,
                            fadeInEnabled = fadeIn
                        )
                        vm.notifyStatus(str.t("טיימר הפעלה הוגדר ל-$minutes דקות (${chosen.first})", "Music start timer set for ${minutes}m (${chosen.first})"))
                        onDismiss()
                    } else {
                        vm.notifyStatus(str.t("הוסף שיר או פלייליסט קודם", "Add a song or playlist first"))
                    }
                },
                enabled = targetOptions.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth().height(46.dp)
            ) {
                Icon(Icons.Rounded.AlarmOn, null, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("הפעל טיימר ל-$minutes דקות", "Start ${minutes}m Music Timer"), fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}
