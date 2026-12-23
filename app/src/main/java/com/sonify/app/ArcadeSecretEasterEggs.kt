@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.graphics.Paint
import android.graphics.Typeface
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random

// =====================================================================
// SECRET EASTER EGG 1: INTERACTIVE MATRIX DIGITAL RAIN ("מטריקס" / "matrix")
// =====================================================================

@Composable
fun MatrixDigitalRainSecretDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val glyphs = "אבגדהוזחטיכלמנסעפצקרשת01アイウエオカキクケコ"
    val colCount = 24
    val dropY = remember { FloatArray(colCount) { Random.nextFloat() * 1.4f - 0.4f } }
    val dropSpeed = remember { FloatArray(colCount) { 0.25f + Random.nextFloat() * 0.45f } }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    var touchPos by remember { mutableStateOf<Offset?>(null) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }

    val glyphPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.MONOSPACE } }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs
                elapsedSec += dt
                for (i in 0 until colCount) {
                    dropY[i] += dropSpeed[i] * dt
                    if (dropY[i] > 1.35f) { dropY[i] = -0.25f; dropSpeed[i] = 0.24f + Random.nextFloat() * 0.48f }
                }
                val rIt = ripples.iterator(); while (rIt.hasNext()) { val r = rIt.next(); r.progress += dt * 1.8f; if (r.progress >= 1f) rIt.remove() }
                frameTick = nowNs
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(Color(0xFF010804))) {
            Canvas(
                modifier = Modifier.fillMaxSize().pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { off -> touchPos = off; ripples.add(ArcadeRipple(off.x, off.y, 0f, 260f, Color(0xFF00E5FF))); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onDrag = { change, _ -> touchPos = change.position; if (Random.nextFloat() < 0.25f) ripples.add(ArcadeRipple(change.position.x, change.position.y, 0f, 180f, omniBeatGlassSafeColor(Color(0xFF00E676)))) },
                        onDragEnd = { touchPos = null }
                    )
                }
            ) {
                @Suppress("UNUSED_VARIABLE") val tick = frameTick
                val w = size.width; val h = size.height; val colW = w / colCount.toFloat()
                glyphPaint.textSize = (colW * 0.86f).coerceIn(22f, 44f)
                for (c in 0 until colCount) {
                    val baseX = (c + 0.5f) * colW; val headY = dropY[c] * h
                    for (trail in 0 until 14) {
                        val gy = headY - trail * (glyphPaint.textSize * 1.08f)
                        if (gy < -40f || gy > h + 40f) continue
                        var drawX = baseX; val tp = touchPos; var highlightCyan = false
                        if (tp != null) {
                            val dist = hypot(baseX - tp.x, gy - tp.y)
                            if (dist < 170f) { val push = (1f - dist / 170f) * 48f; drawX += if (baseX >= tp.x) push else -push; highlightCyan = true }
                        }
                        val fade = ((1f - trail / 14f) * 255f).roundToInt().coerceIn(20, 255)
                        glyphPaint.color = when { trail == 0 -> Color.White.toArgb(); highlightCyan -> Color(0xFF00E5FF).copy(alpha = fade / 255f).toArgb(); else -> omniBeatGlassSafeColor(Color(0xFF00E676)).copy(alpha = fade / 255f).toArgb() }
                        val chIdx = ((c * 13 + trail * 7 + (elapsedSec * 9f).toInt()) % glyphs.length + glyphs.length) % glyphs.length
                        drawContext.canvas.nativeCanvas.drawText(glyphs[chIdx].toString(), drawX, gy, glyphPaint)
                    }
                }
                for (r in ripples) { val p = r.progress.coerceIn(0f, 1f); drawCircle(r.color.copy(alpha = (1f - p) * 0.65f), r.maxRadius * p, Offset(r.x, r.y), style = Stroke(2.2.dp.toPx() * (1f - p))) }
            }

            Row(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.60f))) { Icon(Icons.Rounded.Close, null, tint = omniBeatGlassSafeColor(Color(0xFF00E676))) }
                Box(modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f)).border(1.dp, omniBeatGlassSafeColor(Color(0xFF00E676)), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Text(if (isEn) "MATRIX SECRET • DRAG TO BEND CODE" else "סוד המטריקס • גרור את האצבע על הקוד", color = omniBeatGlassSafeColor(Color(0xFF00E676)), fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.size(38.dp))
            }
        }
    }
}

// =====================================================================
// SECRET EASTER EGG 2: ZERO-GRAVITY PHYSICS PLAYGROUND ("כוח משיכה" / "עשה גלגול")
// =====================================================================

private class ZeroGOrb(var x: Float, var y: Float, var vx: Float, var vy: Float, val radius: Float, val color: Color)

@Composable
fun ZeroGravitySecretPlaygroundDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var zeroGMode by remember { mutableStateOf(true) }
    var attractor by remember { mutableStateOf<Offset?>(null) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }
    var frameTick by remember { mutableLongStateOf(0L) }

    val orbs = remember {
        val palette = listOf(Color(0xFF38C6FF), Color(0xFFFF52B5), omniBeatGlassSafeColor(Color(0xFF2EE6A6)), Color(0xFFFFD54F), Color(0xFFC084FC), Color(0xFFFF6E40))
        List(26) { i -> ZeroGOrb(120f + Random.nextFloat() * 700f, 200f + Random.nextFloat() * 1100f, (Random.nextFloat() - 0.5f) * 320f, (Random.nextFloat() - 0.5f) * 320f, 22f + Random.nextFloat() * 34f, palette[i % palette.size]) }
    }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.04f)
                lastNs = nowNs
                val w = boardW.coerceAtLeast(100f); val h = boardH.coerceAtLeast(100f); val att = attractor

                for (o in orbs) {
                    if (!zeroGMode) o.vy += 1250f * dt
                    if (att != null) {
                        val dx = att.x - o.x; val dy = att.y - o.y
                        val dist = hypot(dx, dy).coerceAtLeast(40f)
                        val pull = 1900f / (dist * 0.015f + 1f)
                        o.vx += (dx / dist) * pull * dt; o.vy += (dy / dist) * pull * dt
                    }
                    o.vx *= 0.996f; o.vy *= 0.996f
                    o.x += o.vx * dt; o.y += o.vy * dt
                    if (o.x < o.radius) { o.x = o.radius; o.vx = abs(o.vx) * 0.88f }
                    if (o.x > w - o.radius) { o.x = w - o.radius; o.vx = -abs(o.vx) * 0.88f }
                    if (o.y < o.radius) { o.y = o.radius; o.vy = abs(o.vy) * 0.88f }
                    if (o.y > h - o.radius) { o.y = h - o.radius; o.vy = -abs(o.vy) * 0.88f }
                }
                for (i in orbs.indices) for (j in i + 1 until orbs.size) {
                    val a = orbs[i]; val b = orbs[j]
                    val dx = b.x - a.x; val dy = b.y - a.y
                    val dist = hypot(dx, dy); val minD = a.radius + b.radius
                    if (dist > 0.01f && dist < minD) {
                        val nx = dx / dist; val ny = dy / dist; val overlap = (minD - dist) * 0.5f
                        a.x -= nx * overlap; a.y -= ny * overlap; b.x += nx * overlap; b.y += ny * overlap
                        val impact = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny
                        if (impact > 0f) { a.vx -= impact * nx * 0.92f; a.vy -= impact * ny * 0.92f; b.vx += impact * nx * 0.92f; b.vy += impact * ny * 0.92f }
                    }
                }
                frameTick = nowNs
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF070B1E), Color(0xFF03050F))))) {
            Canvas(
                modifier = Modifier.fillMaxSize().onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }.pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { off -> attractor = off; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                        onDrag = { change, _ -> attractor = change.position },
                        onDragEnd = { attractor = null }
                    )
                }
            ) {
                @Suppress("UNUSED_VARIABLE") val tick = frameTick
                attractor?.let { att ->
                    drawCircle(Brush.radialGradient(listOf(Color(0xFF38C6FF).copy(alpha = 0.45f), Color.Transparent), att, 150.dp.toPx()), 150.dp.toPx(), att)
                }
                for (o in orbs) {
                    drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.90f), o.color, o.color.copy(alpha = 0.35f)), Offset(o.x - o.radius * 0.3f, o.y - o.radius * 0.3f), o.radius * 1.15f), o.radius, Offset(o.x, o.y))
                    drawCircle(Color.White.copy(alpha = 0.65f), o.radius, Offset(o.x, o.y), style = Stroke(1.4.dp.toPx()))
                }
            }

            Row(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))) { Icon(Icons.Rounded.Close, null, tint = Color.White) }
                Button(
                    onClick = { zeroGMode = !zeroGMode; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                    colors = ButtonDefaults.buttonColors(containerColor = if (zeroGMode) Color(0xFF38C6FF) else Color(0xFFFF52B5), contentColor = Color(0xFF050812)),
                    shape = RoundedCornerShape(50)
                ) { Text(if (zeroGMode) (if (isEn) "Zero-G ON • Hold to Pull" else "אפס כבידה • החזק למשוך") else (if (isEn) "Earth Gravity ON" else "כבידה פעילה"), fontWeight = FontWeight.Black, fontSize = 12.sp) }
                Spacer(Modifier.size(38.dp))
            }
        }
    }
}
