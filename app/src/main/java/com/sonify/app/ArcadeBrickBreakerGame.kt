@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// GAME 4: NEON BRICK BREAKER — 5,000 PROCEDURAL CONSTELLATIONS!
// =====================================================================

private class NeonBrick(val col: Int, val row: Int, var hp: Int, val maxHp: Int, val color: Color, val isExplosive: Boolean = false, var hitFlash: Float = 0f)
private class NeonBall(var x: Float, var y: Float, var vx: Float, var vy: Float, var fireballSec: Float = 0f) {
    val trailX = FloatArray(10)
    val trailY = FloatArray(10)
    var trailLen: Int = 0
}
private class PowerCapsule(var x: Float, var y: Float, val kind: Int)
private class BrickSim60Fps {
    var animSec: Float = 0f
    var paddleXNorm: Float = 0.5f
    var paddleWidthNorm: Float = 0.24f
    var wideTimerSec: Float = 0f
}

@Composable
fun NeonBrickBreakerGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { ArcadeOfflineSoundBank.warmUp(ctx) }

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "brick")) }
    var bestScore by remember { mutableIntStateOf(ArcadeProgressStore.getBestScore(ctx, "brick")) }
    var sfxOn by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }

    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var status by remember { mutableStateOf("PLAYING") }
    val bSim = remember { BrickSim60Fps() }

    val bricks = remember { mutableListOf<NeonBrick>() }
    val balls = remember { mutableListOf<NeonBall>() }
    val capsules = remember { mutableListOf<PowerCapsule>() }
    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    val shakeX = remember { Animatable(0f) }

    var frameTick by remember { mutableLongStateOf(0L) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    val biome = remember(stage) { biomeForStage(stage + 2) }
    val brickCols = 8; val brickRows = 8

    fun generateConstellation(lvl: Int) {
        bricks.clear(); capsules.clear()
        val rng = Random(lvl.toLong() * 4421L + 909L)
        val pattern = lvl % 6
        val rowColors = listOf(Color(0xFFFF5286), Color(0xFFFF9E44), Color(0xFFFFD54F), omniBeatGlassSafeColor(Color(0xFF2EE6A6)), Color(0xFF38C6FF), Color(0xFFC084FC), Color(0xFFFF52B5), Color(0xFF00E5FF))
        for (r in 0 until brickRows) for (c in 0 until brickCols) {
            val dc = abs(c - 3.5f); val dr = abs(r - 3.5f)
            val include = when (pattern) {
                0 -> (dc + dr) <= 4.6f
                1 -> r <= (7 - dc * 1.4f).toInt()
                2 -> (c + r) % 2 == 0 || r < 2
                3 -> dc >= 1.2f || r in 2..5
                4 -> abs(dc * dc + dr * dr - 9f) <= 5.5f
                else -> rng.nextFloat() < 0.72f
            }
            if (include) {
                val armored = (lvl >= 3 && r < 2 && rng.nextFloat() < 0.35f)
                val hp = if (armored) (if (lvl >= 15) 3 else 2) else 1
                val explosive = (rng.nextFloat() < 0.08f)
                bricks.add(NeonBrick(c, r, hp, hp, if (explosive) Color(0xFFFFEA00) else rowColors[(r + lvl) % rowColors.size], explosive))
            }
        }
        if (bricks.size < 12) {
            for (c in 0 until brickCols) for (r in 1..2) bricks.add(NeonBrick(c, r, 1, 1, rowColors[r]))
        }
    }

    fun launchFreshBall() {
        balls.clear()
        val speed = 0.72f + min(0.32f, (stage - 1) * 0.01f)
        balls.add(NeonBall(x = bSim.paddleXNorm, y = 0.80f, vx = speed * 0.55f, vy = -speed))
    }

    fun loadStage(newStage: Int, resetAll: Boolean) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        if (resetAll) { score = 0; lives = 3 }
        bSim.paddleXNorm = 0.5f; bSim.paddleWidthNorm = 0.24f; bSim.wideTimerSec = 0f
        sparks.clear(); ripples.clear()
        generateConstellation(stage); launchFreshBall(); status = "PLAYING"
    }

    LaunchedEffect(Unit) { loadStage(stage, resetAll = true) }

    LaunchedEffect(status, stage) {
        if (status != "PLAYING") return@LaunchedEffect
        var lastNs = 0L
        while (status == "PLAYING") {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                lastNs = nowNs
                bSim.animSec += dt
                for (br in bricks) if (br.hitFlash > 0f) br.hitFlash = (br.hitFlash - dt * 5f).coerceAtLeast(0f)

                if (bSim.wideTimerSec > 0f) {
                    bSim.wideTimerSec = (bSim.wideTimerSec - dt).coerceAtLeast(0f)
                    bSim.paddleWidthNorm = if (bSim.wideTimerSec > 0f) 0.36f else 0.24f
                }

                val topMargin = 0.08f; val brickZoneH = 0.38f
                val bwNorm = 1f / brickCols.toFloat(); val bhNorm = brickZoneH / brickRows.toFloat()
                val paddleY = 0.86f

                val bIt = balls.iterator()
                while (bIt.hasNext()) {
                    val b = bIt.next()
                    if (b.fireballSec > 0f) b.fireballSec = (b.fireballSec - dt).coerceAtLeast(0f)
                    for (ti in min(b.trailLen, 9) downTo 1) { b.trailX[ti] = b.trailX[ti - 1]; b.trailY[ti] = b.trailY[ti - 1] }
                    b.trailX[0] = b.x; b.trailY[0] = b.y; if (b.trailLen < 10) b.trailLen++
                    b.x += b.vx * dt; b.y += b.vy * dt

                    if (b.x < 0.02f) { b.x = 0.02f; b.vx = abs(b.vx); ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, 0.45f, 0.85f) }
                    if (b.x > 0.98f) { b.x = 0.98f; b.vx = -abs(b.vx); ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, 0.45f, 0.85f) }
                    if (b.y < 0.02f) { b.y = 0.02f; b.vy = abs(b.vy); ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, 0.45f, 0.95f) }

                    val halfP = bSim.paddleWidthNorm * 0.5f
                    if (b.vy > 0f && b.y in (paddleY - 0.025f)..(paddleY + 0.025f) && abs(b.x - bSim.paddleXNorm) <= halfP + 0.025f) {
                        val rel = ((b.x - bSim.paddleXNorm) / halfP).coerceIn(-1f, 1f)
                        val spd = hypot(b.vx, b.vy).coerceIn(0.68f, 1.22f)
                        val angle = rel * 1.15f
                        b.vx = sin(angle) * spd; b.vy = -cos(angle) * spd; b.y = paddleY - 0.026f
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_FLAG, 0.60f, 1.0f)
                    }

                    val hitBricks = mutableListOf<NeonBrick>()
                    for (br in bricks) {
                        val bx0 = br.col * bwNorm; val by0 = topMargin + br.row * bhNorm
                        if (b.x in (bx0 - 0.015f)..(bx0 + bwNorm + 0.015f) && b.y in (by0 - 0.015f)..(by0 + bhNorm + 0.015f)) {
                            hitBricks.add(br)
                            if (b.fireballSec <= 0f) {
                                val dx = abs(b.x - (bx0 + bwNorm * 0.5f)) / bwNorm
                                val dy = abs(b.y - (by0 + bhNorm * 0.5f)) / bhNorm
                                if (dx > dy) b.vx = -b.vx else b.vy = -b.vy
                            }
                            break
                        }
                    }

                    for (br in hitBricks) {
                        br.hp = if (b.fireballSec > 0f) 0 else br.hp - 1
                        val px = (br.col + 0.5f) * bwNorm * boardW
                        val py = (topMargin + (br.row + 0.5f) * bhNorm) * boardH
                        if (br.hp <= 0) {
                            bricks.remove(br)
                            score += 25 * br.maxHp
                            if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "brick", score)
                            for (i in 0 until 12) {
                                val a = Random.nextDouble(0.0, 2.0 * PI); val sp = Random.nextFloat() * 260f + 70f
                                sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(), 1f, Random.nextFloat() * 4f + 1.8f, br.color))
                            }
                            ripples.add(ArcadeRipple(px, py, 0f, 52f, br.color))
                            if (br.isExplosive) {
                                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_HIT, 0.78f)
                                val splash = bricks.filter { abs(it.col - br.col) <= 1 && abs(it.row - br.row) <= 1 }
                                bricks.removeAll(splash); score += splash.size * 30
                                scope.launch { shakeX.snapTo(-10f); shakeX.animateTo(10f, tween(40)); shakeX.animateTo(0f, spring(0.5f, 460f)) }
                            } else {
                                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.BRICK_HIT, 0.70f, rate = 0.85f + (7 - br.row) * 0.06f)
                            }
                            if (Random.nextFloat() < 0.22f && capsules.size < 4) {
                                capsules.add(PowerCapsule((br.col + 0.5f) * bwNorm, topMargin + (br.row + 0.5f) * bhNorm, Random.nextInt(3)))
                            }
                        } else {
                            br.hitFlash = 1.0f; ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, 0.65f, 0.75f)
                        }
                    }
                    if (b.y > 1.03f) bIt.remove()
                }

                val cIt = capsules.iterator()
                while (cIt.hasNext()) {
                    val cap = cIt.next(); cap.y += 0.30f * dt
                    if (cap.y in (paddleY - 0.03f)..(paddleY + 0.03f) && abs(cap.x - bSim.paddleXNorm) <= bSim.paddleWidthNorm * 0.55f) {
                        when (cap.kind) {
                            0 -> {
                                val ref = balls.firstOrNull()
                                if (ref != null && balls.size < 5) {
                                    balls.add(NeonBall(ref.x, ref.y, -ref.vx * 1.05f, -abs(ref.vy)))
                                    balls.add(NeonBall(ref.x, ref.y, ref.vx * 0.7f, -abs(ref.vy) * 1.05f))
                                }
                            }
                            1 -> { bSim.wideTimerSec = 10f }
                            2 -> { balls.forEach { it.fireballSec = 7f } }
                        }
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_POWER, 0.78f)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        cIt.remove()
                    } else if (cap.y > 1.05f) cIt.remove()
                }

                if (bricks.isEmpty()) {
                    status = "CLEAR"
                    ArcadeProgressStore.recordWin(ctx, "brick", stage, score)
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.VICTORY, 0.90f)
                } else if (balls.isEmpty()) {
                    lives--
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DEATH, 0.75f)
                    if (lives <= 0) status = "OVER" else launchFreshBall()
                }

                val sIt = sparks.iterator(); while (sIt.hasNext()) { val p = sIt.next(); p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt * 2.4f; if (p.life <= 0f) sIt.remove() }
                val rIt = ripples.iterator(); while (rIt.hasNext()) { val r = rIt.next(); r.progress += dt * 3.0f; if (r.progress >= 1f) rIt.remove() }
                frameTick = nowNs
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(biome.bgTop, Color(0xFF040610))))
                .statusBarsPadding()
                .navigationBarsPadding()
                .graphicsLayer { translationX = shakeX.value }
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(19.dp)) }
                LockedStagePill(stage = stage, accent = Color(0xFFC084FC), isEn = isEn)
                IconButton(onClick = { sfxOn = !sfxOn; ArcadeOfflineSoundBank.enabled = sfxOn }, modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) { Icon(if (sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (sfxOn) Color(0xFFC084FC) else SpotifySubtle, modifier = Modifier.size(18.dp)) }
            }

            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("$score  •  ${if (isEn) "Best" else "שיא"}: $bestScore", color = Color.White, fontWeight = FontWeight.Black, fontSize = 16.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { repeat(3) { i -> Icon(if (i < lives) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken, null, tint = if (i < lives) Color(0xFFFF4D6D) else Color.White.copy(alpha = 0.22f), modifier = Modifier.size(19.dp)) } }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                bSim.paddleXNorm = (change.position.x / boardW.coerceAtLeast(1f)).coerceIn(bSim.paddleWidthNorm * 0.5f, 1f - bSim.paddleWidthNorm * 0.5f)
                            }
                        }
                ) {
                    @Suppress("UNUSED_VARIABLE") val tick = frameTick
                    val w = size.width; val h = size.height; val topM = h * 0.08f
                    val bw = w / brickCols.toFloat(); val bh = (h * 0.38f) / brickRows.toFloat()

                    // 60 FPS Drifting Cosmic Starfield Backdrop
                    for (st in 0..24) {
                        val sx = ((st * 0.173f + sin(bSim.animSec * 0.25f + st) * 0.02f) % 1f) * w
                        val sy = ((st * 0.291f + bSim.animSec * (0.018f + (st % 3) * 0.012f)) % 1f) * h
                        val sa = 0.22f + 0.35f * sin(bSim.animSec * 3.5f + st)
                        drawCircle(Color.White.copy(alpha = sa), (1.2f + (st % 3) * 0.6f).dp.toPx(), Offset(sx, sy))
                    }
                    for (br in bricks) {
                        val bx = br.col * bw + 3.dp.toPx(); val by = topM + br.row * bh + 3.dp.toPx()
                        val sw = (bw - 6.dp.toPx()).coerceAtLeast(4f); val sh = (bh - 6.dp.toPx()).coerceAtLeast(4f)
                        val bColTop = if (br.hitFlash > 0f) lerp(br.color, Color.White, br.hitFlash) else br.color
                        drawRoundRect(Brush.verticalGradient(listOf(bColTop, br.color.copy(alpha = 0.52f)), startY = by, endY = by + sh), Offset(bx, by), Size(sw, sh), CornerRadius(6.dp.toPx(), 6.dp.toPx()))
                        if (br.hp > 1 || br.isExplosive) drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(bx, by), Size(sw, sh), CornerRadius(6.dp.toPx(), 6.dp.toPx()), style = Stroke(1.8.dp.toPx()))
                    }
                    for (cap in capsules) {
                        val col = when (cap.kind) { 0 -> Color(0xFF38C6FF); 1 -> omniBeatGlassSafeColor(Color(0xFF2EE6A6)); else -> Color(0xFFFF6E40) }
                        drawRoundRect(col, Offset(cap.x * w - 16.dp.toPx(), cap.y * h - 8.dp.toPx()), Size(32.dp.toPx(), 16.dp.toPx()), CornerRadius(10.dp.toPx(), 10.dp.toPx()))
                        drawCircle(Color.White, 3.dp.toPx(), Offset(cap.x * w, cap.y * h))
                    }
                    val pw = bSim.paddleWidthNorm * w; val px = bSim.paddleXNorm * w - pw * 0.5f; val py = h * 0.86f
                    drawRoundRect(Color(0xFF38C6FF).copy(alpha = 0.32f), Offset(px - 4.dp.toPx(), py - 4.dp.toPx()), Size(pw + 8.dp.toPx(), 22.dp.toPx()), CornerRadius(14.dp.toPx(), 14.dp.toPx()))
                    drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF38C6FF), Color.White, Color(0xFFC084FC))), Offset(px, py), Size(pw, 14.dp.toPx()), CornerRadius(10.dp.toPx(), 10.dp.toPx()))
                    for (b in balls) {
                        val bx = b.x * w; val by = b.y * h; val isFire = b.fireballSec > 0f
                        val glowCol = if (isFire) Color(0xFFFF6E40) else Color(0xFF38E8FF)
                        for (ti in 0 until b.trailLen) {
                            val frac = 1f - (ti.toFloat() / 10f)
                            drawCircle(glowCol.copy(alpha = frac * 0.42f), (6.5f * frac).dp.toPx(), Offset(b.trailX[ti] * w, b.trailY[ti] * h))
                        }
                        drawCircle(glowCol.copy(alpha = 0.45f), 14.dp.toPx(), Offset(bx, by))
                        drawCircle(if (isFire) Color(0xFFFFEA00) else Color.White, 7.dp.toPx(), Offset(bx, by))
                    }
                    for (rp in ripples) { val p = rp.progress.coerceIn(0f, 1f); drawCircle(rp.color.copy(alpha = (1f - p) * 0.75f), rp.maxRadius * p, Offset(rp.x, rp.y), style = Stroke(2.dp.toPx() * (1f - p))) }
                    for (sp in sparks) drawCircle(sp.color.copy(alpha = sp.life.coerceIn(0f, 1f)), sp.radius * sp.life.coerceIn(0.2f, 1f), Offset(sp.x, sp.y))
                }

                if (status != "PLAYING") {
                    Card(modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.84f).border(1.5.dp, Color(0xFFC084FC), RoundedCornerShape(24.dp)), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xEE0D1024))) {
                        Column(modifier = Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(if (status == "CLEAR") (if (isEn) "STAGE $stage SHATTERED!" else "שלב $stage נופץ בהצלחה!") else (if (isEn) "GAME OVER" else "המשחק נגמר!"), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Black)
                            Text("${if (isEn) "Score" else "ניקוד"}: $score", color = Color(0xFFC084FC), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                            Button(
                                onClick = { if (status == "CLEAR") loadStage((stage + 1).coerceAtMost(ARCADE_MAX_STAGES), resetAll = false) else loadStage(stage, resetAll = true) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC084FC), contentColor = Color(0xFF060814)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) { Text(if (status == "CLEAR") (if (isEn) "Next Stage (${stage + 1})" else "לשלב הבא (${stage + 1})") else (if (isEn) "Play Again" else "שחק שוב"), fontWeight = FontWeight.Black) }
                        }
                    }
                }
            }
        }
    }
}
