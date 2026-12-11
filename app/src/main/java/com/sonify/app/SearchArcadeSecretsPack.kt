@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

// =====================================================================
// SONIFY SECRET ARCADE & EASTER EGGS PACK (5,000 STRICT PROGRESSION STAGES!)
//
// - Strictly locked progression: NO stage-skipping buttons; you advance
//   to stage N+1 ONLY by beating stage N!
// - Photorealistic Naval Battleship with incoming cruise missiles,
//   detailed warships, water caustics, propeller wakes, fire & smoke!
// - Architectural 3D Pac-Man with 6 evolving ghost archetypes unlocking
//   as stages climb (Hunter, Ambusher, Flanker, Turbo Sprinter,
//   Stealth Phantom, and Frost Warden)!
// - 100% Offline SoundPool + Studio WAV Acoustic Sound Bank!
// =====================================================================

const val ARCADE_MAX_STAGES = 5000

enum class SearchSecretTarget {
    MAGIC_TILES,
    PACMAN,
    BATTLESHIP,
    MINESWEEPER,
    BRICK_BREAKER,
    SECRET_MATRIX,
    SECRET_GRAVITY
}

fun resolveSearchSecretTarget(rawQuery: String): SearchSecretTarget? {
    val q = rawQuery.trim().lowercase().replace(Regex("\\s+"), " ")
    if (q.isEmpty()) return null
    return when (q) {
        "תווי השיר", "magic tiles" -> SearchSecretTarget.MAGIC_TILES
        "פקמן", "פאקמן", "pacman", "pac-man", "pac man" -> SearchSecretTarget.PACMAN
        "הטבעת ספינות", "ספינות", "צוללות", "battleship", "battle ship" -> SearchSecretTarget.BATTLESHIP
        "שולה מוקשים", "מוקשים", "minesweeper", "mine sweeper" -> SearchSecretTarget.MINESWEEPER
        "שובר לבנים", "ארקנויד", "לבנים", "arkanoid", "brick breaker", "breakout" -> SearchSecretTarget.BRICK_BREAKER
        "מטריקס", "matrix", "קוד סודי" -> SearchSecretTarget.SECRET_MATRIX
        "כוח משיכה", "אפס כבידה", "גלגול", "עשה גלגול", "do a barrel roll", "barrel roll", "gravity" -> SearchSecretTarget.SECRET_GRAVITY
        else -> null
    }
}

// =====================================================================
// PERSISTENT STRICT STAGE PROGRESSION & HIGH SCORE STORE
// =====================================================================

private object ArcadeProgressStore {
    private const val PREF = "sonify_arcade_secrets_v1"

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun getStage(ctx: Context, gameKey: String): Int =
        prefs(ctx).getInt("${gameKey}_stage", 1).coerceIn(1, ARCADE_MAX_STAGES)

    fun getBestScore(ctx: Context, gameKey: String): Int =
        prefs(ctx).getInt("${gameKey}_best", 0)

    fun recordWin(ctx: Context, gameKey: String, clearedStage: Int, score: Int) {
        val p = prefs(ctx)
        val nextStage = (clearedStage + 1).coerceAtMost(ARCADE_MAX_STAGES)
        val prevStage = p.getInt("${gameKey}_stage", 1)
        val prevBest = p.getInt("${gameKey}_best", 0)
        val prevWins = p.getInt("${gameKey}_wins", 0)
        p.edit()
            .putInt("${gameKey}_stage", max(prevStage, nextStage))
            .putInt("${gameKey}_best", max(prevBest, score))
            .putInt("${gameKey}_wins", prevWins + 1)
            .apply()
    }

    fun updateBestScore(ctx: Context, gameKey: String, score: Int): Int {
        val p = prefs(ctx)
        val prev = p.getInt("${gameKey}_best", 0)
        if (score > prev) {
            p.edit().putInt("${gameKey}_best", score).apply()
            return score
        }
        return prev
    }
}

// =====================================================================
// OFFLINE REAL ACOUSTIC SOUND BANK (SoundPool + 16-bit Studio WAV Cache!)
// =====================================================================

private enum class ArcadeSoundId(val rawName: String) {
    PAC_WAKA_1("sfx_pac_waka1"),
    PAC_WAKA_2("sfx_pac_waka2"),
    PAC_POWER("sfx_pac_power"),
    PAC_EAT_GHOST("sfx_pac_eat_ghost"),
    PAC_DEATH("sfx_pac_death"),
    PAC_DASH("sfx_pac_dash"),
    PAC_BOSS_ROAR("sfx_pac_boss_roar"),
    PAC_HAZARD_BLAST("sfx_pac_hazard_blast"),
    PAC_UNLOCK_CHIME("sfx_pac_unlock_chime"),
    NAVAL_CANNON("sfx_naval_cannon"),
    NAVAL_HIT("sfx_naval_hit"),
    NAVAL_SINK("sfx_naval_sink"),
    NAVAL_SPLASH("sfx_naval_splash"),
    NAVAL_SONAR("sfx_naval_sonar"),
    NAVAL_JET_FLYBY("sfx_naval_jet"),
    NAVAL_THUNDER("sfx_naval_thunder"),
    MINE_CLICK("sfx_mine_click"),
    MINE_FLAG("sfx_mine_flag"),
    BRICK_HIT("sfx_brick_hit"),
    VICTORY("sfx_victory_fanfare")
}

private object ArcadeOfflineSoundBank {
    private const val SR = 44100
    @Volatile var enabled: Boolean = true
    @Volatile private var initialized = false
    private var soundPool: SoundPool? = null
    private val loadedIds = ConcurrentHashMap<ArcadeSoundId, Int>()

    fun warmUp(context: Context) {
        if (initialized && soundPool != null) return
        val appCtx = context.applicationContext
        val pool = soundPool ?: SoundPool.Builder()
            .setMaxStreams(8)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .build()
            .also { soundPool = it }

        initialized = true
        Thread {
            runCatching {
                val wavDir = File(appCtx.filesDir, "sonify_arcade_wavs_v7").apply { mkdirs() }
                for (sid in ArcadeSoundId.entries) {
                    if (loadedIds.containsKey(sid)) continue
                    val resId = appCtx.resources.getIdentifier(sid.rawName, "raw", appCtx.packageName)
                    if (resId != 0) {
                        val spId = pool.load(appCtx, resId, 1)
                        if (spId > 0) loadedIds[sid] = spId
                        continue
                    }
                    val wavFile = File(wavDir, "${sid.rawName}.wav")
                    if (!wavFile.exists() || wavFile.length() < 128L) {
                        val pcm = buildStudioAcousticPcm(sid)
                        writeWavFile(wavFile, pcm, SR)
                    }
                    val spId = pool.load(wavFile.absolutePath, 1)
                    if (spId > 0) loadedIds[sid] = spId
                }
            }
        }.start()
    }

    fun play(context: Context, id: ArcadeSoundId, volume: Float = 0.85f, rate: Float = 1.0f) {
        if (!enabled) return
        if (!initialized) warmUp(context)
        val pool = soundPool ?: return
        val spId = loadedIds[id] ?: return
        val vol = volume.coerceIn(0.05f, 1.0f)
        pool.play(spId, vol, vol, 1, 0, rate.coerceIn(0.65f, 1.45f))
    }

    private fun writeWavFile(file: File, pcm: ShortArray, sampleRate: Int) {
        val dataSize = pcm.size * 2
        val byteRate = sampleRate * 2
        val header = ByteArray(44)
        fun putStr(off: Int, s: String) { for (i in s.indices) header[off + i] = s[i].code.toByte() }
        fun putIntLE(off: Int, v: Int) {
            header[off] = (v and 0xFF).toByte()
            header[off + 1] = ((v ushr 8) and 0xFF).toByte()
            header[off + 2] = ((v ushr 16) and 0xFF).toByte()
            header[off + 3] = ((v ushr 24) and 0xFF).toByte()
        }
        fun putShortLE(off: Int, v: Int) {
            header[off] = (v and 0xFF).toByte()
            header[off + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        putStr(0, "RIFF")
        putIntLE(4, 36 + dataSize)
        putStr(8, "WAVE")
        putStr(12, "fmt ")
        putIntLE(16, 16)
        putShortLE(20, 1)
        putShortLE(22, 1)
        putIntLE(24, sampleRate)
        putIntLE(28, byteRate)
        putShortLE(32, 2)
        putShortLE(34, 16)
        putStr(36, "data")
        putIntLE(40, dataSize)

        val rawBytes = ByteArray(dataSize)
        for (i in pcm.indices) {
            val v = pcm[i].toInt()
            rawBytes[i * 2] = (v and 0xFF).toByte()
            rawBytes[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        FileOutputStream(file).use { fos ->
            fos.write(header)
            fos.write(rawBytes)
        }
    }

    private fun applyWarmReverb(buf: FloatArray, wet: Float, tap1Ms: Int = 34, tap2Ms: Int = 78, tap3Ms: Int = 148) {
        val d1 = (SR * tap1Ms) / 1000
        val d2 = (SR * tap2Ms) / 1000
        val d3 = (SR * tap3Ms) / 1000
        val copy = buf.clone()
        var damp = 0f
        for (i in buf.indices) {
            var r = 0f
            if (i >= d1) r += copy[i - d1] * 0.44f
            if (i >= d2) r += copy[i - d2] * 0.28f
            if (i >= d3) r += copy[i - d3] * 0.16f
            damp += 0.24f * (r - damp)
            buf[i] = buf[i] + damp * wet
        }
    }

    // Soft tanh tape-saturation + clean peak normalization (GUARANTEED 0 clipping, 0 harsh static!)
    private fun masterToPcm16(buf: FloatArray, targetPeak: Float = 0.78f): ShortArray {
        val shaped = FloatArray(buf.size)
        var peak = 1e-5f
        for (i in buf.indices) {
            val s = tanh(buf[i].toDouble() * 1.15).toFloat()
            shaped[i] = s
            val a = abs(s)
            if (a > peak) peak = a
        }
        val gain = (targetPeak / peak).coerceAtMost(6.0f)
        val out = ShortArray(buf.size)
        // Smooth 3ms fade-out tail to eliminate any end click
        val fadeLen = min(140, buf.size / 6)
        for (i in buf.indices) {
            val tail = if (i >= buf.size - fadeLen) ((buf.size - 1 - i).toFloat() / fadeLen.coerceAtLeast(1)) else 1f
            out[i] = ((shaped[i] * gain * tail).coerceIn(-0.96f, 0.96f) * 32000f).roundToInt().toShort()
        }
        return out
    }

    private fun buildStudioAcousticPcm(id: ArcadeSoundId): ShortArray {
        val dt = 1.0 / SR.toDouble()
        var rngState = id.ordinal * 2654435761L.toInt() + 4242
        fun nextNoise(): Double {
            rngState = rngState * 1664525 + 1013904223
            return ((rngState ushr 16) and 0xFFFF) / 32768.0 - 1.0
        }

        return when (id) {
            ArcadeSoundId.PAC_WAKA_1, ArcadeSoundId.PAC_WAKA_2 -> {
                val n = (SR * 115) / 1000
                val buf = FloatArray(n)
                val rising = (id == ArcadeSoundId.PAC_WAKA_1)
                var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val f = if (rising) (240.0 + 340.0 * sin(u * PI * 0.85)) else (560.0 - 310.0 * u.pow(0.8))
                    ph += 2.0 * PI * f * dt
                    val wave = 0.74 * sin(ph) + 0.18 * sin(2.0 * ph) + 0.08 * sin(3.0 * ph)
                    val env = min(1.0, u / 0.08) * (1.0 - u).pow(0.95)
                    buf[i] = (wave * env).toFloat()
                }
                masterToPcm16(buf, 0.56f)
            }
            ArcadeSoundId.PAC_POWER -> {
                val n = (SR * 460) / 1000
                val buf = FloatArray(n)
                var ph1 = 0.0; var ph2 = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val f1 = 280.0 + 560.0 * u.pow(0.75) + 34.0 * sin(u * 26.0)
                    ph1 += 2.0 * PI * f1 * dt; ph2 += 2.0 * PI * (f1 * 1.5) * dt
                    buf[i] = ((0.65 * sin(ph1) + 0.35 * sin(ph2)) * min(1.0, u / 0.05) * (1.0 - u).pow(1.1)).toFloat()
                }
                applyWarmReverb(buf, 0.35f)
                masterToPcm16(buf, 0.68f)
            }
            ArcadeSoundId.PAC_EAT_GHOST -> {
                val n = (SR * 340) / 1000
                val buf = FloatArray(n)
                var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    ph += 2.0 * PI * (220.0 * (2.0.pow(u * 2.4)) + 80.0 * sin(u * 40.0)) * dt
                    buf[i] = ((0.75 * sin(ph) + 0.25 * sin(2.0 * ph)) * min(1.0, u / 0.04) * (1.0 - u).pow(1.2)).toFloat()
                }
                applyWarmReverb(buf, 0.28f)
                masterToPcm16(buf, 0.68f)
            }
            ArcadeSoundId.PAC_DASH -> {
                val n = (SR * 220) / 1000
                val buf = FloatArray(n)
                var lp1 = 0.0; var lp2 = 0.0; var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val a = 0.04 + 0.14 * sin(u * PI)
                    lp1 += a * (nextNoise() - lp1); lp2 += a * (lp1 - lp2)
                    ph += 2.0 * PI * (190.0 + 420.0 * u) * dt
                    buf[i] = ((lp2 * 2.4 + 0.35 * sin(ph)) * sin(u * PI)).toFloat()
                }
                masterToPcm16(buf, 0.54f)
            }
            ArcadeSoundId.PAC_DEATH -> {
                val n = (SR * 740) / 1000
                val buf = FloatArray(n)
                var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val f = max(75.0, 680.0 * (1.0 - u * 0.84) + 42.0 * sin(u * 36.0) * (1.0 - u * 0.5))
                    ph += 2.0 * PI * f * dt
                    buf[i] = ((0.72 * sin(ph) + 0.20 * sin(2.0 * ph) + 0.08 * sin(3.0 * ph)) * min(1.0, u / 0.03) * (1.0 - u).pow(0.9)).toFloat()
                }
                applyWarmReverb(buf, 0.25f)
                masterToPcm16(buf, 0.68f)
            }
            ArcadeSoundId.PAC_BOSS_ROAR -> {
                val n = (SR * 920) / 1000
                val buf = FloatArray(n)
                var ph1 = 0.0; var ph2 = 0.0; var lp = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val growl = 64.0 + 38.0 * sin(u * PI * 1.4) - 22.0 * u
                    ph1 += 2.0 * PI * growl * dt
                    ph2 += 2.0 * PI * (growl * 1.498) * dt
                    lp += 0.045 * (nextNoise() - lp)
                    val brass = 0.55 * sin(ph1) + 0.30 * sin(ph2) + 0.15 * sin(3.0 * ph1)
                    val env = min(1.0, u / 0.08) * (1.0 - u).pow(1.05)
                    buf[i] = ((brass + lp * 2.1) * env).toFloat()
                }
                applyWarmReverb(buf, 0.48f, 45, 110, 210)
                masterToPcm16(buf, 0.78f)
            }
            ArcadeSoundId.PAC_HAZARD_BLAST -> {
                val n = (SR * 420) / 1000
                val buf = FloatArray(n)
                var lp1 = 0.0; var lp2 = 0.0; var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val a = 0.02 + 0.09 * exp(-u * 7.0)
                    lp1 += a * (nextNoise() - lp1); lp2 += a * (lp1 - lp2)
                    ph += 2.0 * PI * (48.0 + 110.0 * exp(-u * 8.0)) * dt
                    buf[i] = ((sin(ph) * exp(-u * 6.0) * 0.85 + lp2 * 3.8 * (1.0 - u).pow(1.5)) * min(1.0, u / 0.015)).toFloat()
                }
                applyWarmReverb(buf, 0.32f)
                masterToPcm16(buf, 0.72f)
            }
            ArcadeSoundId.PAC_UNLOCK_CHIME -> {
                val n = (SR * 760) / 1000
                val buf = FloatArray(n)
                val chord = doubleArrayOf(587.33, 739.99, 880.00, 1174.66, 1479.98)
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble(); val t = i * dt
                    var sum = 0.0
                    for (k in chord.indices) {
                        val st = k * 0.075
                        if (u >= st) {
                            val lu = ((u - st) / (1.0 - st)).coerceIn(0.0, 1.0)
                            val env = min(1.0, lu / 0.03) * exp(-lu * 3.4)
                            sum += (0.76 * sin(2.0 * PI * chord[k] * t) + 0.24 * sin(4.0 * PI * chord[k] * t)) * env * 0.25
                        }
                    }
                    buf[i] = sum.toFloat()
                }
                applyWarmReverb(buf, 0.45f, 40, 95, 180)
                masterToPcm16(buf, 0.74f)
            }
            ArcadeSoundId.NAVAL_CANNON -> {
                // Warm deep naval breech-thump + smooth pneumatic missile whoosh (ZERO harsh static!)
                val n = (SR * 480) / 1000
                val buf = FloatArray(n)
                var lp1 = 0.0; var lp2 = 0.0; var lp3 = 0.0; var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val a = 0.015 + 0.075 * exp(-u * 8.0)
                    lp1 += a * (nextNoise() - lp1); lp2 += a * (lp1 - lp2); lp3 += a * (lp2 - lp3)
                    ph += 2.0 * PI * (38.0 + 95.0 * exp(-u * 9.0)) * dt
                    val thump = sin(ph) * min(1.0, u / 0.012) * exp(-u * 7.2) * 0.92
                    val whoosh = lp3 * 4.2 * min(1.0, u / 0.04) * exp(-u * 4.6)
                    buf[i] = (thump + whoosh).toFloat()
                }
                applyWarmReverb(buf, 0.36f, 38, 92, 175)
                masterToPcm16(buf, 0.72f)
            }
            ArcadeSoundId.NAVAL_HIT -> {
                // Deep cinematic naval explosion: 3-stage warm sub-rumble + chest-punch boom!
                val n = (SR * 960) / 1000
                val buf = FloatArray(n)
                var lp1 = 0.0; var lp2 = 0.0; var lp3 = 0.0; var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val a = 0.010 + 0.052 * exp(-u * 5.2)
                    lp1 += a * (nextNoise() - lp1); lp2 += a * (lp1 - lp2); lp3 += a * (lp2 - lp3)
                    ph += 2.0 * PI * (26.0 + 82.0 * exp(-u * 6.5)) * dt
                    val subBoom = sin(ph) * min(1.0, u / 0.01) * exp(-u * 4.4) * 0.96
                    val fireRumble = lp3 * 5.6 * min(1.0, u / 0.025) * (1.0 - u).pow(1.6)
                    buf[i] = (subBoom + fireRumble).toFloat()
                }
                applyWarmReverb(buf, 0.44f, 44, 106, 205)
                masterToPcm16(buf, 0.80f)
            }
            ArcadeSoundId.NAVAL_SINK -> {
                // Massive two-stage magazine detonation + deep steel hull groan + underwater bubble wash!
                val n = (SR * 1450) / 1000
                val buf = FloatArray(n)
                var lp1 = 0.0; var lp2 = 0.0; var lp3 = 0.0
                var ph1 = 0.0; var ph2 = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val a = 0.008 + 0.044 * exp(-u * 3.8)
                    lp1 += a * (nextNoise() - lp1); lp2 += a * (lp1 - lp2); lp3 += a * (lp2 - lp3)
                    val e1 = exp(-u * 3.6)
                    val e2 = if (u > 0.24) min(1.0, (u - 0.24) / 0.02) * exp(-(u - 0.24) * 4.2) else 0.0
                    ph1 += 2.0 * PI * (24.0 + 68.0 * exp(-u * 3.5)) * dt
                    ph2 += 2.0 * PI * (142.0 - 74.0 * u) * dt
                    val groan = sin(ph2) * (if (u in 0.18..0.82) sin((u - 0.18) / 0.64 * PI) * 0.18 else 0.0)
                    buf[i] = (sin(ph1) * (e1 * 0.85 + e2 * 0.72) + groan + lp3 * 5.2 * (e1 * 0.55 + e2 * 0.65)).toFloat()
                }
                applyWarmReverb(buf, 0.52f, 52, 126, 245)
                masterToPcm16(buf, 0.82f)
            }
            ArcadeSoundId.NAVAL_SPLASH -> {
                // Clean liquid ocean plunge: cavity bloop + soft bandpass sea spray + musical water droplets!
                val n = (SR * 740) / 1000
                val buf = FloatArray(n)
                var lp1 = 0.0; var lp2 = 0.0; var hp = 0.0; var ph = 0.0
                val dropStart = IntArray(14) { (n * (0.06 + 0.56 * abs(nextNoise()))).toInt().coerceIn(0, n - 700) }
                val dropFreq = DoubleArray(14) { 420.0 + 920.0 * abs(nextNoise()) }
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val w = nextNoise()
                    lp1 += 0.11 * (w - lp1); lp2 += 0.11 * (lp1 - lp2)
                    hp += 0.022 * (lp2 - hp)
                    val liquidBand = lp2 - hp
                    ph += 2.0 * PI * (88.0 + 135.0 * exp(-u * 13.0)) * dt
                    val cavity = sin(ph) * min(1.0, u / 0.02) * exp(-u * 10.5) * 0.58
                    val spray = liquidBand * 2.6 * min(1.0, u / 0.08) * (1.0 - u).pow(1.95)
                    buf[i] = (cavity + spray).toFloat()
                }
                for (d in dropStart.indices) {
                    val st = dropStart[d]; val f0 = dropFreq[d]; var dp = 0.0
                    val dLen = min(680, n - st)
                    for (k in 0 until dLen) {
                        val lu = k.toDouble() / dLen.toDouble()
                        dp += 2.0 * PI * (f0 * (1.0 + 0.55 * lu)) * dt
                        buf[st + k] += (sin(dp) * min(1.0, lu / 0.15) * exp(-lu * 5.5) * 0.14).toFloat()
                    }
                }
                applyWarmReverb(buf, 0.34f, 34, 82, 160)
                masterToPcm16(buf, 0.66f)
            }
            ArcadeSoundId.NAVAL_SONAR -> {
                val n = (SR * 1100) / 1000
                val buf = FloatArray(n)
                val f0 = 1318.5
                for (i in 0 until n) {
                    val t = i * dt; val u = i.toDouble() / n.toDouble()
                    val ping = (sin(2.0 * PI * f0 * t) * exp(-t * 4.8) + 0.12 * sin(2.0 * PI * (f0 * 2.002) * t) * exp(-t * 13.0)) * min(1.0, u / 0.008)
                    buf[i] = ping.toFloat()
                }
                applyWarmReverb(buf, 0.60f, 175, 350, 540)
                masterToPcm16(buf, 0.70f)
            }
            ArcadeSoundId.NAVAL_JET_FLYBY -> {
                val n = (SR * 1350) / 1000
                val buf = FloatArray(n)
                var lp1 = 0.0; var lp2 = 0.0; var lp3 = 0.0; var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val doppler = 1.40 - 0.80 * u
                    val a = 0.020 + 0.090 * sin(u * PI).pow(1.6)
                    lp1 += a * (nextNoise() - lp1); lp2 += a * (lp1 - lp2); lp3 += a * (lp2 - lp3)
                    ph += 2.0 * PI * (480.0 * doppler) * dt
                    val env = sin(u * PI).pow(0.95)
                    buf[i] = ((lp3 * 4.5 + 0.14 * sin(ph)) * env).toFloat()
                }
                applyWarmReverb(buf, 0.42f, 55, 130, 250)
                masterToPcm16(buf, 0.72f)
            }
            ArcadeSoundId.NAVAL_THUNDER -> {
                val n = (SR * 1600) / 1000
                val buf = FloatArray(n)
                var lp1 = 0.0; var lp2 = 0.0; var lp3 = 0.0; var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val a = 0.007 + 0.025 * exp(-u * 3.5)
                    lp1 += a * (nextNoise() - lp1); lp2 += a * (lp1 - lp2); lp3 += a * (lp2 - lp3)
                    ph += 2.0 * PI * (24.0 + 36.0 * exp(-u * 2.0)) * dt
                    val roll = 0.45 + 0.55 * sin(u * PI * 3.0).pow(2.0)
                    buf[i] = (sin(ph) * exp(-u * 2.5) * 0.42 + lp3 * 6.5 * roll * (1.0 - u).pow(1.15)).toFloat()
                }
                applyWarmReverb(buf, 0.55f, 80, 185, 340)
                masterToPcm16(buf, 0.68f)
            }
            ArcadeSoundId.MINE_CLICK -> {
                val n = (SR * 95) / 1000
                val buf = FloatArray(n)
                var lp = 0.0; var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    lp += 0.18 * (nextNoise() - lp)
                    ph += 2.0 * PI * (860.0 - 380.0 * u) * dt
                    buf[i] = (lp * exp(-u * 34.0) * 0.45 + sin(ph) * exp(-u * 14.0) * 0.55).toFloat()
                }
                masterToPcm16(buf, 0.62f)
            }
            ArcadeSoundId.MINE_FLAG -> {
                val n = (SR * 135) / 1000
                val buf = FloatArray(n)
                var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    ph += 2.0 * PI * (480.0 + 360.0 * u) * dt
                    buf[i] = ((0.74 * sin(ph) + 0.26 * sin(2.0 * ph)) * min(1.0, u / 0.05) * exp(-u * 8.0)).toFloat()
                }
                masterToPcm16(buf, 0.64f)
            }
            ArcadeSoundId.BRICK_HIT -> {
                val n = (SR * 130) / 1000
                val buf = FloatArray(n)
                var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    ph += 2.0 * PI * (700.0 + 420.0 * u) * dt
                    buf[i] = ((0.68 * sin(ph) + 0.32 * sin(2.5 * ph)) * min(1.0, u / 0.03) * exp(-u * 9.5)).toFloat()
                }
                applyWarmReverb(buf, 0.24f)
                masterToPcm16(buf, 0.62f)
            }
            ArcadeSoundId.VICTORY -> {
                val n = (SR * 980) / 1000
                val buf = FloatArray(n)
                val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.50, 1318.51)
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble(); val t = i * dt
                    var sum = 0.0
                    for (k in notes.indices) {
                        val sU = k * 0.095
                        if (u >= sU) {
                            val lu = ((u - sU) / (1.0 - sU)).coerceIn(0.0, 1.0)
                            val env = min(1.0, lu / 0.04) * exp(-lu * 3.0)
                            sum += (0.72 * sin(2.0 * PI * notes[k] * t) + 0.20 * sin(2.0 * PI * notes[k] * 2.0 * t) + 0.08 * sin(2.0 * PI * notes[k] * 3.0 * t)) * env * 0.24
                        }
                    }
                    buf[i] = sum.toFloat()
                }
                applyWarmReverb(buf, 0.46f, 48, 118, 215)
                masterToPcm16(buf, 0.76f)
            }
        }
    }
}

private data class ArcadeBiomePalette(
    val nameHe: String,
    val nameEn: String,
    val bgTop: Color,
    val bgBottom: Color,
    val wallBody: Color,
    val wallHighlight: Color,
    val wallShadow: Color,
    val wallPiping: Color
) {
    fun name(isEn: Boolean) = if (isEn) nameEn else nameHe
}

private val ARCADE_BIOMES = listOf(
    ArcadeBiomePalette("מקדש ספיר", "Sapphire Temple", Color(0xFF0A1224), Color(0xFF040710), Color(0xFF1A3C6E), Color(0xFF5FA8FF), Color(0xFF0B1C3A), Color(0xFF38E8FF)),
    ArcadeBiomePalette("בזלת מגמה", "Obsidian Magma", Color(0xFF1E0B0E), Color(0xFF090406), Color(0xFF6B222C), Color(0xFFFF8A65), Color(0xFF2D0A10), Color(0xFFFF6E40)),
    ArcadeBiomePalette("אבן אמרלד", "Emerald Sanctum", Color(0xFF071A15), Color(0xFF030B08), Color(0xFF165645), Color(0xFF69F0AE), Color(0xFF08261E), Color(0xFF2EE6A6)),
    ArcadeBiomePalette("ארמון זהב", "Gilded Citadel", Color(0xFF1D1508), Color(0xFF0A0703), Color(0xFF6E5019), Color(0xFFFFE082), Color(0xFF2E1F07), Color(0xFFFFD54F)),
    ArcadeBiomePalette("קריסטל אמטיסט", "Amethyst Keep", Color(0xFF150A24), Color(0xFF07030F), Color(0xFF4B2378), Color(0xFFD1A4FF), Color(0xFF1F0C38), Color(0xFFC084FC)),
    ArcadeBiomePalette("קרחון ארקטי", "Arctic Glacier", Color(0xFF071926), Color(0xFF030A12), Color(0xFF1A5870), Color(0xFF84FFFF), Color(0xFF0B2736), Color(0xFF40C4FF)),
    ArcadeBiomePalette("ארגמן מלכותי", "Royal Crimson", Color(0xFF210716), Color(0xFF0A0207), Color(0xFF701B46), Color(0xFFFF80AB), Color(0xFF30091E), Color(0xFFFF52B5)),
    ArcadeBiomePalette("אבן נחושת", "Bronze Foundry", Color(0xFF1F1209), Color(0xFF0B0603), Color(0xFF6B3E20), Color(0xFFFFCC80), Color(0xFF2E180B), Color(0xFFFFAB40)),
    ArcadeBiomePalette("מצולת ים", "Abyssal Steel", Color(0xFF051524), Color(0xFF020810), Color(0xFF1E4466), Color(0xFF80D8FF), Color(0xFF0A1E33), Color(0xFF00E5FF)),
    ArcadeBiomePalette("פלדה ופלטינה", "Titanium Core", Color(0xFF101521), Color(0xFF05070D), Color(0xFF37475A), Color(0xFFCFD8DC), Color(0xFF17202B), Color(0xFF69F0AE))
)

private fun biomeForStage(stage: Int): ArcadeBiomePalette =
    ARCADE_BIOMES[((stage - 1).coerceAtLeast(0) / 3) % ARCADE_BIOMES.size]

private class ArcadeSpark(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    var radius: Float,
    val color: Color,
    val isSmoke: Boolean = false
)

private class ArcadeRipple(
    val x: Float,
    val y: Float,
    var progress: Float,
    val maxRadius: Float,
    val color: Color
)

/**
 * Strictly locked progression pill — displays earned stage only (zero skipping allowed!).
 */
@Composable
private fun LockedStagePill(
    stage: Int,
    accent: Color,
    isEn: Boolean
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color.Black.copy(alpha = 0.56f))
            .border(1.dp, accent.copy(alpha = 0.52f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(Icons.Rounded.EmojiEvents, null, tint = accent, modifier = Modifier.size(14.dp))
        Text(
            text = if (isEn) "STAGE $stage / $ARCADE_MAX_STAGES" else "שלב $stage / $ARCADE_MAX_STAGES",
            color = accent,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Black
        )
    }
}

// =====================================================================
// MASTER SEARCH ROUTER CARD FOR INDIVIDUAL HIDDEN GAMES & SECRETS
// =====================================================================

@Composable
fun SearchArcadeSecretHostCard(
    target: SearchSecretTarget,
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { ArcadeOfflineSoundBank.warmUp(ctx) }
    var activeLaunch by remember(target, state.searchQuery) { mutableStateOf<SearchSecretTarget?>(null) }

    when (target) {
        SearchSecretTarget.PACMAN -> ArcadeHeroLaunchCard(
            title = state.strings.t("פקמן 3D: היכל הרוחות והבוסים • 5,000", "Pac-Man 3D: Ghosts & Bosses • 5,000"),
            subtitle = state.strings.t("10 סוגי רוחות רפאים נפתחות, קרבות בוס כל 5 שלבים, טורבו פאזה וקומבו!", "10 unlockable ghost classes, epic Bosses every 5 stages, Phase Dash & combos!"),
            badgeText = state.strings.t("שלב ${ArcadeProgressStore.getStage(ctx, "pacman")} / 5,000", "Stage ${ArcadeProgressStore.getStage(ctx, "pacman")} / 5,000"),
            accent = Color(0xFFFFD54F),
            secondary = Color(0xFF38C6FF),
            previewKind = SearchSecretTarget.PACMAN,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.PACMAN }
        )
        SearchSecretTarget.BATTLESHIP -> ArcadeHeroLaunchCard(
            title = state.strings.t("הטבעת ספינות • קרב ימי ריאליסטי", "Realistic Naval Battleship • 5,000"),
            subtitle = state.strings.t("אוקיינוס חי, טילים מעופפים, נושאות מטוסים וצוללות ריאליסטיות, פיצוצי אש ועשן!", "Living ocean swells, incoming missiles, detailed warships, fire & smoke plumes!"),
            badgeText = state.strings.t("קרב ${ArcadeProgressStore.getStage(ctx, "battleship")} / 5,000", "Battle ${ArcadeProgressStore.getStage(ctx, "battleship")} / 5,000"),
            accent = Color(0xFF2EE6A6),
            secondary = Color(0xFF00B8D4),
            previewKind = SearchSecretTarget.BATTLESHIP,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.BATTLESHIP }
        )
        SearchSecretTarget.MINESWEEPER -> ArcadeHeroLaunchCard(
            title = state.strings.t("שולה מוקשים קוונטי • 5,000 שלבים", "Quantum Minesweeper • 5,000 Grids"),
            subtitle = state.strings.t("לוח זכוכית תלת-ממדי, פתיחה בטוחה תמיד, סורק לייזר ופיצוצי שרשרת!", "3D obsidian-glass grids, guaranteed safe first tap, quantum scanner & chord blasts!"),
            badgeText = state.strings.t("לוח ${ArcadeProgressStore.getStage(ctx, "minesweeper")} / 5,000", "Grid ${ArcadeProgressStore.getStage(ctx, "minesweeper")} / 5,000"),
            accent = Color(0xFFFF5286),
            secondary = Color(0xFFC084FC),
            previewKind = SearchSecretTarget.MINESWEEPER,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.MINESWEEPER }
        )
        SearchSecretTarget.BRICK_BREAKER -> ArcadeHeroLaunchCard(
            title = state.strings.t("שובר לבנים ניאון • 5,000 קונסטלציות", "Neon Brick Breaker • 5,000 Stages"),
            subtitle = state.strings.t("כדורי אש, ריבוי כדורים, לבנים מתפוצצות ומבנים גאומטריים עוצרי נשימה!", "Fireballs, multi-ball frenzy, explosive plasma bricks & 5,000 formations!"),
            badgeText = state.strings.t("שלב ${ArcadeProgressStore.getStage(ctx, "brick")} / 5,000", "Stage ${ArcadeProgressStore.getStage(ctx, "brick")} / 5,000"),
            accent = Color(0xFFC084FC),
            secondary = Color(0xFF38C6FF),
            previewKind = SearchSecretTarget.BRICK_BREAKER,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.BRICK_BREAKER }
        )
        SearchSecretTarget.SECRET_MATRIX -> ArcadeHeroLaunchCard(
            title = state.strings.t("סוד המטריקס • גשם קוד אינטראקטיבי", "Matrix Secret • Interactive Code Rain"),
            subtitle = state.strings.t("גילית קוד סודי! גע במסך כדי לעקם ולפוצץ גלי קוד ירוקים בזמן אמת.", "Secret unlocked! Touch & drag to bend and shatter live digital code rain."),
            badgeText = state.strings.t("סוד נסתר ★", "SECRET ★"),
            accent = Color(0xFF00E676),
            secondary = Color(0xFF00B8D4),
            previewKind = SearchSecretTarget.SECRET_MATRIX,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.SECRET_MATRIX }
        )
        SearchSecretTarget.SECRET_GRAVITY -> BarrelRollSecretCard(
            isEn = state.strings.isEn,
            modifier = modifier,
            onOpenZeroG = { activeLaunch = SearchSecretTarget.SECRET_GRAVITY }
        )
        SearchSecretTarget.MAGIC_TILES -> Unit
    }

    when (activeLaunch) {
        SearchSecretTarget.MAGIC_TILES -> MagicTilesLikedSongsDialog(state = state, vm = vm, onDismiss = { activeLaunch = null })
        SearchSecretTarget.PACMAN -> NeonPacmanGameDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
        SearchSecretTarget.BATTLESHIP -> NavalBattleshipGameDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
        SearchSecretTarget.MINESWEEPER -> QuantumMinesweeperGameDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
        SearchSecretTarget.BRICK_BREAKER -> NeonBrickBreakerGameDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
        SearchSecretTarget.SECRET_MATRIX -> MatrixDigitalRainSecretDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
        SearchSecretTarget.SECRET_GRAVITY -> ZeroGravitySecretPlaygroundDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
        else -> Unit
    }
}

@Composable
private fun ArcadeHeroLaunchCard(
    title: String,
    subtitle: String,
    badgeText: String,
    accent: Color,
    secondary: Color,
    previewKind: SearchSecretTarget,
    isEn: Boolean,
    modifier: Modifier = Modifier,
    onPlay: () -> Unit
) {
    val lg = LocalLiquidGlass.current
    val pulse by rememberInfiniteTransition(label = "arc_card_p").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2200), AnimRepeatMode.Reverse),
        label = "arc_f"
    )

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.SportsEsports, null, tint = accent, modifier = Modifier.size(18.dp))
                Text(if (isEn) "Hidden Arcade Secret" else "משחק סודי בחיפוש", color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 14.5.sp)
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = 0.18f))
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(badgeText, color = accent, fontSize = 10.5.sp, fontWeight = FontWeight.Black)
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 24.dp, tintColor = accent, tintStrength = 0.24f, activeGlow = true)
                    else Modifier
                )
                .clickable { onPlay() },
            shape = RoundedCornerShape(if (lg.isActive) 24.dp else 20.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF0C1224))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                lerp(Color(0xFF0E1834), accent.copy(alpha = 0.30f), 0.25f + 0.18f * pulse),
                                Color(0xFF0D0B22),
                                lerp(Color(0xFF0B1C2E), secondary.copy(alpha = 0.32f), 0.22f + 0.18f * pulse)
                            )
                        )
                    )
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF070B18))
                            .border(1.5.dp, Brush.linearGradient(listOf(accent, secondary)), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize().padding(7.dp)) {
                            val w = size.width; val h = size.height
                            when (previewKind) {
                                SearchSecretTarget.PACMAN -> {
                                    val mouth = 26f + 16f * pulse
                                    drawArc(
                                        brush = Brush.radialGradient(listOf(Color(0xFFFFF59D), Color(0xFFFFB300), Color(0xFFE65100)), Offset(w * 0.28f, h * 0.36f), w * 0.45f),
                                        startAngle = mouth, sweepAngle = 360f - mouth * 2f, useCenter = true,
                                        topLeft = Offset(w * 0.06f, h * 0.18f), size = Size(w * 0.56f, h * 0.64f)
                                    )
                                    drawCircle(Color(0xFF070B18), radius = 2.6.dp.toPx(), center = Offset(w * 0.36f, h * 0.34f))
                                    drawCircle(Color(0xFFFFE082), radius = 3.dp.toPx(), center = Offset(w * 0.72f, h * 0.50f))
                                    drawCircle(Color(0xFF38E8FF), radius = 4.5.dp.toPx(), center = Offset(w * 0.89f, h * 0.50f))
                                }
                                SearchSecretTarget.BATTLESHIP -> {
                                    drawRect(Brush.verticalGradient(listOf(Color(0xFF08324C), Color(0xFF031524))))
                                    val hull = Path().apply {
                                        moveTo(w * 0.10f, h * 0.50f); lineTo(w * 0.28f, h * 0.32f); lineTo(w * 0.88f, h * 0.34f)
                                        lineTo(w * 0.92f, h * 0.50f); lineTo(w * 0.88f, h * 0.66f); lineTo(w * 0.28f, h * 0.68f); close()
                                    }
                                    drawPath(hull, Brush.verticalGradient(listOf(Color(0xFF90A4AE), Color(0xFF37474F))))
                                    drawRect(Color(0xFFCFD8DC), Offset(w * 0.46f, h * 0.40f), Size(w * 0.22f, h * 0.20f))
                                    drawLine(Color.White.copy(alpha = 0.7f), Offset(w * 0.22f, h * 0.50f), Offset(w * 0.36f, h * 0.50f), 2.dp.toPx(), StrokeCap.Round)
                                }
                                SearchSecretTarget.MINESWEEPER -> {
                                    val c = Offset(w / 2f, h / 2f)
                                    for (k in 0 until 8) {
                                        val a = (k * PI / 4.0).toFloat()
                                        drawLine(Color(0xFFFF5286), Offset(c.x + cos(a) * w * 0.18f, c.y + sin(a) * h * 0.18f), Offset(c.x + cos(a) * w * 0.46f, c.y + sin(a) * h * 0.46f), 2.4.dp.toPx(), StrokeCap.Round)
                                    }
                                    drawCircle(Color(0xFFFF5286), w * 0.28f, c)
                                    drawCircle(Color.White.copy(alpha = 0.85f), w * 0.09f, Offset(c.x - w * 0.08f, c.y - h * 0.08f))
                                }
                                SearchSecretTarget.BRICK_BREAKER -> {
                                    val colors = listOf(Color(0xFFFF5286), Color(0xFFFFD54F), Color(0xFF2EE6A6))
                                    for (r in 0..2) for (c in 0..2) {
                                        drawRoundRect(colors[r], Offset(c * (w / 3f) + 2f, r * (h * 0.18f) + 2f), Size(w / 3f - 4f, h * 0.14f), CornerRadius(3f, 3f))
                                    }
                                    drawCircle(Color.White, 3.5.dp.toPx(), Offset(w * (0.35f + 0.30f * pulse), h * 0.68f))
                                    drawRoundRect(Color(0xFF38C6FF), Offset(w * 0.22f, h * 0.84f), Size(w * 0.56f, h * 0.12f), CornerRadius(6f, 6f))
                                }
                                else -> {
                                    for (col in 0..4) {
                                        val x = (col + 0.5f) * (w / 5f)
                                        val yStart = ((pulse + col * 0.23f) % 1f) * h * 0.4f
                                        drawLine(Brush.verticalGradient(listOf(Color.Transparent, Color(0xFF00E676), Color.White)), Offset(x, yStart), Offset(x, (yStart + h * 0.58f).coerceAtMost(h)), 2.5.dp.toPx(), StrokeCap.Round)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(title, color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 15.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(3.dp))
                        Text(subtitle, color = Color(0xFFC4DAFA), fontSize = 11.8.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Brush.linearGradient(listOf(accent, secondary)))
                            .padding(horizontal = 13.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF050812), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(if (isEn) "Play" else "שחק", color = Color(0xFF050812), fontWeight = FontWeight.Black, fontSize = 12.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BarrelRollSecretCard(
    isEn: Boolean,
    modifier: Modifier = Modifier,
    onOpenZeroG: () -> Unit
) {
    val spinDeg = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        spinDeg.snapTo(0f)
        spinDeg.animateTo(360f, tween(durationMillis = 950))
    }

    Box(modifier = modifier.fillMaxWidth().graphicsLayer { rotationZ = spinDeg.value }) {
        ArcadeHeroLaunchCard(
            title = if (isEn) "360° Barrel Roll & Zero-Gravity Lab!" else "גלגול 360° • מעבדת אפס כבידה!",
            subtitle = if (isEn) "Secret triggered! Tap to enter the Zero-G Physics Playground or spin again!" else "הפעלת סוד נסתר! היכנס למגרש כוח המשיכה או לחץ להסתובב שוב.",
            badgeText = if (isEn) "360° SECRET ★" else "סוד 360° ★",
            accent = Color(0xFF38C6FF),
            secondary = Color(0xFFFF52B5),
            previewKind = SearchSecretTarget.BRICK_BREAKER,
            isEn = isEn,
            onPlay = {
                scope.launch {
                    spinDeg.snapTo(0f)
                    spinDeg.animateTo(360f, tween(650))
                    onOpenZeroG()
                }
            }
        )
    }
}

// =====================================================================
// GAME 1: ARCHITECTURAL 3D PAC-MAN — 10 UNLOCKABLE GHOSTS & EPIC BOSSES!
// - 10 Distinct Evolving Ghost Classes unlocking across stages:
//     1. Hunter (Stage 1)       6. Frost Warden (Stage 8)
//     2. Ambusher (Stage 1)     7. Magma Bomber (Stage 12 — Lava Mines!)
//     3. Flanker (Stage 1)      8. Storm Magnet (Stage 16 — Gravity Pull!)
//     4. Sprinter (Stage 3)     9. Shadow Mirage (Stage 20 — Hologram Clones!)
//     5. Phantom (Stage 5)     10. Chrono Warden (Stage 25 — Time Warp!)
// - 4 Colossal Multi-HP Temple Bosses every 5 stages (Crimson Overlord,
//   Glacial Leviathan, Magma Colossus, Abyssal Phantom King) with
//   telegraphed special attacks, Boss Breaker Relics & Health Bar!
// - Active Phase Dash (invulnerable sonic burst), Streak Combo ×8,
//   Speed Boost Pads, Warp Portals & Interactive Ghost Bestiary Drawer!
// =====================================================================

private enum class PacGhostType(
    val nameHe: String,
    val nameEn: String,
    val powerHe: String,
    val powerEn: String,
    val color: Color,
    val unlockStage: Int
) {
    HUNTER("צייד", "Hunter", "מרדף ישיר מהיר", "Relentless direct pursuit", Color(0xFFE53935), 1),
    AMBUSHER("אורב", "Ambusher", "חוסם 3.5 משבצות קדימה", "Cuts corners 3.5 tiles ahead", Color(0xFFEC407A), 1),
    FLANKER("אגפן", "Flanker", "איגוף טקטי מהצד", "Flanking side pincer movement", Color(0xFF00ACC1), 1),
    SPRINTER("ספרינטר", "Sprinter", "טורבו ברק ×1.75 כל כמה שניות", "Triggers ×1.75 lightning dash", Color(0xFFFF9800), 3),
    PHANTOM("פאנטום", "Phantom", "התגנבות שקופה למחצה", "Phases into 22% stealth cloak", Color(0xFFAB47BC), 5),
    FROST_WARDEN("שומר כפור", "Warden", "הילת כפור שמאטה סביבו", "Chilling 2.3-tile frost slow aura", Color(0xFF26A69A), 8),
    MAGMA_BOMBER("מפציץ מגמה", "Magma", "מטיל מוקשי לבה בצמתים", "Drops timed lava mines at junctions", Color(0xFFFF5722), 12),
    STORM_MAGNET("מגנט סערה", "Magnet", "שדה משיכה חשמלי", "Pulls Pac-Man with arc tethers", Color(0xFF2979FF), 16),
    SHADOW_MIRAGE("משכפל צל", "Mirage", "יוצר כפיל הולוגרמה מטעה", "Spawns holographic decoy clone", Color(0xFF00E676), 20),
    CHRONO_WARDEN("אדון הזמן", "Chrono", "גל עיוות זמן שמאיץ רוחות", "Temporal pulse boosting ghost squad", Color(0xFFE040FB), 25);

    fun label(isEn: Boolean) = if (isEn) nameEn else nameHe
    fun power(isEn: Boolean) = if (isEn) powerEn else powerHe
}

private enum class PacBossType(
    val nameHe: String,
    val nameEn: String,
    val subtitleHe: String,
    val subtitleEn: String,
    val primaryColor: Color,
    val accentColor: Color
) {
    CRIMSON_OVERLORD(
        "הקיסר הארגמני", "Crimson Overlord",
        "יורה מטחי פלזמה לאורך המסדרונות", "Fires corridor plasma bolts",
        Color(0xFFD50000), Color(0xFFFFD54F)
    ),
    GLACIAL_LEVIATHAN(
        "לווייתן הכפור", "Glacial Leviathan",
        "מקפיא משבצות רצפה בגבישי קרח", "Freezes floor tiles with ice novas",
        Color(0xFF00B8D4), Color(0xFF84FFFF)
    ),
    MAGMA_COLOSSUS(
        "טיטאן המגמה", "Magma Colossus",
        "ממטיר מטאורים בוערים על המקדש", "Summons 3-tile meteor fire strikes",
        Color(0xFFFF3D00), Color(0xFFFFAB40)
    ),
    PHANTOM_KING(
        "מלך הצללים", "Abyssal King",
        "משתגר בשערים ומשגר גלי הדף", "Teleports & unleashes shadow waves",
        Color(0xFFAA00FF), Color(0xFFEA80FC)
    );

    fun title(isEn: Boolean) = if (isEn) nameEn else nameHe
    fun subtitle(isEn: Boolean) = if (isEn) subtitleEn else subtitleHe
}

private class PacBossEntity(
    val bossType: PacBossType,
    var x: Float,
    var y: Float,
    var dirX: Int,
    var dirY: Int,
    var hp: Int,
    val maxHp: Int,
    var stunSec: Float = 0f,
    var attackCooldownSec: Float = 4.2f,
    var telegraphSec: Float = 0f,
    var telegraphTargetX: Float = 7f,
    var telegraphTargetY: Float = 13f
)

private class PacFloorHazard(
    val col: Int,
    val row: Int,
    val kind: Int, // 0 = Lava Mine (Magma Bomber / Colossus), 1 = Ice Crystal Trap (Glacial Leviathan)
    var fuseSec: Float,
    var activeSec: Float
)

private class PacDecoyClone(
    var x: Float,
    var y: Float,
    var dirX: Int,
    var dirY: Int,
    val color: Color,
    var lifeSec: Float
)

private class PacProjectileBolt(
    var x: Float,
    var y: Float,
    val vx: Float,
    val vy: Float,
    val color: Color,
    var lifeSec: Float = 2.6f
)

private class PacFloatingScore(
    val x: Float,
    val y: Float,
    val text: String,
    val color: Color,
    var progress: Float = 0f
)

private object PacMazeGenerator {
    const val COLS = 15
    const val ROWS = 17

    data class PacMazeData(
        val walls: Array<BooleanArray>,
        val pellets: Array<IntArray>,
        val boostPads: Array<IntArray>, // 0=none, 1=Right, 2=Left, 3=Up, 4=Down
        val totalPellets: Int
    )

    fun generate(stage: Int): PacMazeData {
        val rng = Random(stage.toLong() * 104729L + 31337L)
        val walls = Array(ROWS) { BooleanArray(COLS) }

        for (r in 0 until ROWS) { walls[r][0] = true; walls[r][COLS - 1] = true }
        for (c in 0 until COLS) { walls[0][c] = true; walls[ROWS - 1][c] = true }
        walls[8][0] = false; walls[8][COLS - 1] = false
        walls[8][1] = false; walls[8][COLS - 2] = false

        val archetype = (stage - 1).coerceAtLeast(0) % 8
        val candidateBlocks = arrayOf(
            2 to 2, 2 to 3, 2 to 5, 2 to 6,
            3 to 2, 3 to 3, 3 to 5, 3 to 6,
            4 to 2, 4 to 3, 4 to 5, 4 to 6,
            6 to 2, 6 to 3,
            7 to 2, 7 to 3,
            9 to 2, 9 to 3,
            11 to 2, 11 to 3, 11 to 5, 11 to 6,
            12 to 2, 12 to 3, 12 to 5, 12 to 6,
            14 to 2, 14 to 3, 14 to 5, 14 to 6
        )

        for ((r, c) in candidateBlocks) {
            val keepOpen = when (archetype) {
                0 -> (r == 4 || r == 12) && (c == 3 || c == 5)
                1 -> (r == 3 && (c == 2 || c == 6)) || (r == 11 && c == 5)
                2 -> (r == 2 || r == 14) && c == 3
                3 -> c == 3 && (r == 3 || r == 7 || r == 12)
                4 -> (r == 4 || r == 11) && c == 2
                5 -> c == 5 && (r == 2 || r == 12)
                6 -> (r == 3 || r == 14) && c == 6
                else -> (r == 6 || r == 9) && c == 3
            }
            if (keepOpen) continue
            val prob = if (r % 2 == 0 && (c == 2 || c == 3 || c == 5 || c == 6)) 0.62 else 0.42
            if (rng.nextDouble() < prob) {
                walls[r][c] = true
                walls[r][COLS - 1 - c] = true
            }
        }

        for (r in intArrayOf(2, 3, 4, 11, 12, 14)) {
            if (rng.nextDouble() < 0.52) walls[r][7] = true
        }
        for (c in intArrayOf(0, 1, 2, 3, 4, 10, 11, 12, 13, 14)) walls[8][c] = false

        for (r in 5..10) for (c in 4..10) walls[r][c] = false
        for (r in 6..9) for (c in 5..9) walls[r][c] = (r == 6 || r == 9 || c == 5 || c == 9)
        walls[6][7] = false

        for (c in 1 until COLS - 1) { walls[1][c] = false; walls[ROWS - 2][c] = false }
        for (r in 1 until ROWS - 1) { walls[r][1] = false; walls[r][COLS - 2] = false }
        for (c in 4..10) walls[13][c] = false

        val dirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        fun bfsFromSpawn(): Array<BooleanArray> {
            val vis = Array(ROWS) { BooleanArray(COLS) }
            val q = ArrayDeque<Pair<Int, Int>>()
            vis[13][7] = true
            q.add(7 to 13)
            while (q.isNotEmpty()) {
                val (cx, cy) = q.removeFirst()
                for ((dx, dy) in dirs) {
                    val nx = (cx + dx + COLS) % COLS
                    val ny = cy + dy
                    if (ny in 0 until ROWS && !walls[ny][nx] && !vis[ny][nx]) {
                        vis[ny][nx] = true
                        q.add(nx to ny)
                    }
                }
            }
            return vis
        }

        repeat(40) {
            val vis = bfsFromSpawn()
            var bridgeC = -1; var bridgeR = -1
            outer@ for (r in 1 until ROWS - 1) for (c in 1 until COLS - 1) {
                if (walls[r][c] && !(r in 6..9 && c in 5..9)) {
                    var hasVis = false; var hasUnvis = false
                    for ((dx, dy) in dirs) {
                        val nx = c + dx; val ny = r + dy
                        if (ny in 0 until ROWS && nx in 0 until COLS && !walls[ny][nx]) {
                            if (vis[ny][nx]) hasVis = true else hasUnvis = true
                        }
                    }
                    if (hasVis && hasUnvis) { bridgeC = c; bridgeR = r; break@outer }
                }
            }
            if (bridgeC >= 0) {
                walls[bridgeR][bridgeC] = false
                walls[bridgeR][COLS - 1 - bridgeC] = false
            } else {
                var filled = false
                for (r in 1 until ROWS - 1) for (c in 1 until COLS - 1) {
                    if (!walls[r][c] && !vis[r][c] && !(r in 6..9 && c in 5..9)) {
                        walls[r][c] = true; walls[r][COLS - 1 - c] = true; filled = true
                    }
                }
                if (!filled) return@repeat
            }
        }

        repeat(40) {
            var fixedAny = false
            for (r in 1 until ROWS - 1) for (c in 1 until COLS - 1) {
                if (walls[r][c] || (r in 6..9 && c in 5..9)) continue
                var deg = 0
                val wallNbrs = ArrayList<Pair<Int, Int>>(4)
                for ((dx, dy) in dirs) {
                    val nx = (c + dx + COLS) % COLS
                    val ny = r + dy
                    if (ny in 0 until ROWS) {
                        if (!walls[ny][nx]) deg++
                        else if (nx in 1 until COLS - 1 && ny in 1 until ROWS - 1 && !(ny in 6..9 && nx in 5..9)) wallNbrs.add(nx to ny)
                    }
                }
                if (deg <= 1 && wallNbrs.isNotEmpty()) {
                    var best = wallNbrs[0]
                    for ((wx, wy) in wallNbrs) {
                        var openAdj = 0
                        for ((dx, dy) in dirs) {
                            val ax = wx + dx; val ay = wy + dy
                            if (ay in 0 until ROWS && ax in 0 until COLS && !walls[ay][ax]) openAdj++
                        }
                        if (openAdj >= 2) { best = wx to wy; break }
                    }
                    walls[best.second][best.first] = false
                    walls[best.second][COLS - 1 - best.first] = false
                    fixedAny = true
                }
            }
            if (!fixedAny) return@repeat
        }

        val finalVis = bfsFromSpawn()
        val pellets = Array(ROWS) { IntArray(COLS) }
        val boostPads = Array(ROWS) { IntArray(COLS) }
        var total = 0
        for (r in 1 until ROWS - 1) for (c in 1 until COLS - 1) {
            if (!walls[r][c] && finalVis[r][c]) {
                val inHouse = r in 6..9 && c in 5..9
                val isSpawn = (r == 13 && c == 7)
                if (!inHouse && !isSpawn) {
                    val isCornerOrb = (r == 1 || r == ROWS - 2) && (c == 1 || c == COLS - 2)
                    pellets[r][c] = if (isCornerOrb) 2 else 1
                    total++
                }
            }
        }

        // Add symmetrical Golden Speed-Boost Pads on Stages 4+!
        if (stage >= 4) {
            if (!walls[1][4] && !walls[1][5]) boostPads[1][4] = 1
            if (!walls[1][10] && !walls[1][9]) boostPads[1][10] = 2
            if (!walls[ROWS - 2][4] && !walls[ROWS - 2][5]) boostPads[ROWS - 2][4] = 1
            if (!walls[ROWS - 2][10] && !walls[ROWS - 2][9]) boostPads[ROWS - 2][10] = 2
        }

        return PacMazeData(walls, pellets, boostPads, total)
    }
}

private class PacGhost(
    val id: Int,
    val ghostType: PacGhostType,
    var x: Float,
    var y: Float,
    var dirX: Int,
    var dirY: Int,
    var releaseDelaySec: Float,
    var eatenRespawnSec: Float = 0f,
    var abilityCooldownSec: Float = 3.5f,
    var abilityActiveSec: Float = 0f
)

@Composable
fun NeonPacmanGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { ArcadeOfflineSoundBank.warmUp(ctx) }

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "pacman")) }
    var bestScore by remember { mutableIntStateOf(ArcadeProgressStore.getBestScore(ctx, "pacman")) }
    var sfxOn by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }
    var showBestiary by remember { mutableStateOf(false) }

    var score by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var status by remember { mutableStateOf("PLAYING") }
    var pelletsLeft by remember { mutableIntStateOf(1) }
    var frightenedTimer by remember { mutableFloatStateOf(0f) }
    var ghostEatCombo by remember { mutableIntStateOf(0) }

    // Streak Combo & Phase Dash Energy
    var pearlCombo by remember { mutableIntStateOf(0) }
    var pearlComboTimer by remember { mutableFloatStateOf(0f) }
    var dashEnergy by remember { mutableFloatStateOf(1.0f) } // 0f..1f
    var dashActiveSec by remember { mutableFloatStateOf(0f) }
    var speedPadBoostSec by remember { mutableFloatStateOf(0f) }
    var unlockToastText by remember { mutableStateOf<String?>(null) }

    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var chompAlt by remember { mutableStateOf(false) }

    var maze by remember { mutableStateOf(PacMazeGenerator.generate(stage)) }
    var pacX by remember { mutableFloatStateOf(7f) }
    var pacY by remember { mutableFloatStateOf(13f) }
    var pacDirX by remember { mutableIntStateOf(1) }
    var pacDirY by remember { mutableIntStateOf(0) }
    var desiredDirX by remember { mutableIntStateOf(1) }
    var desiredDirY by remember { mutableIntStateOf(0) }

    var bonusGemActive by remember { mutableStateOf(false) }
    var bonusGemCollected by remember { mutableStateOf(false) }
    var bossRelicActive by remember { mutableStateOf(false) }
    var bossRelicRespawnSec by remember { mutableFloatStateOf(0f) }

    var activeBoss by remember { mutableStateOf<PacBossEntity?>(null) }
    val ghosts = remember { mutableListOf<PacGhost>() }
    val hazards = remember { mutableListOf<PacFloorHazard>() }
    val decoys = remember { mutableListOf<PacDecoyClone>() }
    val bolts = remember { mutableListOf<PacProjectileBolt>() }
    val floatingScores = remember { mutableListOf<PacFloatingScore>() }
    val dashTrails = remember { mutableListOf<Triple<Float, Float, Float>>() } // x, y, life
    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }

    val shakeX = remember { Animatable(0f) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    val biome = remember(stage) { biomeForStage(stage) }
    val scorePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) } }

    fun spawnPacSparks(gx: Float, gy: Float, color: Color, count: Int) {
        val cell = min(boardW / PacMazeGenerator.COLS, boardH / PacMazeGenerator.ROWS)
        val ox = (boardW - cell * PacMazeGenerator.COLS) * 0.5f
        val oy = (boardH - cell * PacMazeGenerator.ROWS) * 0.5f
        val px = ox + (gx + 0.5f) * cell
        val py = oy + (gy + 0.5f) * cell
        for (i in 0 until count) {
            val a = Random.nextDouble(0.0, 2.0 * PI)
            val sp = Random.nextFloat() * 260f + 70f
            sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(), 1f, Random.nextFloat() * 3.6f + 1.8f, if (i % 3 == 0) Color.White else color))
        }
        ripples.add(ArcadeRipple(px, py, 0f, cell * 2.2f, color))
        if (sparks.size > 160) sparks.subList(0, sparks.size - 160).clear()
    }

    fun addFloatingScore(gx: Float, gy: Float, label: String, color: Color) {
        floatingScores.add(PacFloatingScore(gx, gy, label, color, 0f))
        if (floatingScores.size > 18) floatingScores.removeAt(0)
    }

    fun ghostRosterForStage(lvl: Int): List<PacGhostType> {
        val unlocked = PacGhostType.entries.filter { it.unlockStage <= lvl }
        if (lvl < 3) return listOf(PacGhostType.HUNTER, PacGhostType.AMBUSHER, PacGhostType.FLANKER)
        val newest = unlocked.last()
        val pool = unlocked.dropLast(1).shuffled(Random(lvl * 991L))
        return (listOf(newest) + pool.take(3)).distinct()
    }

    fun isBossStage(lvl: Int): Boolean = (lvl % 5 == 0)

    fun bossForStage(lvl: Int): PacBossEntity {
        val bosses = PacBossType.entries
        val bType = bosses[((lvl / 5 - 1).coerceAtLeast(0)) % bosses.size]
        val maxHp = (3 + (lvl / 10)).coerceIn(3, 6)
        return PacBossEntity(
            bossType = bType,
            x = 7f,
            y = 4f,
            dirX = 1,
            dirY = 0,
            hp = maxHp,
            maxHp = maxHp,
            attackCooldownSec = 3.6f
        )
    }

    fun resetPositionsOnly() {
        pacX = 7f; pacY = 13f
        pacDirX = 1; pacDirY = 0
        desiredDirX = 1; desiredDirY = 0
        frightenedTimer = 0f; ghostEatCombo = 0
        dashActiveSec = 0f; speedPadBoostSec = 0f
        hazards.clear(); decoys.clear(); bolts.clear(); dashTrails.clear()
        ghosts.clear()
        val roster = ghostRosterForStage(stage)
        for (i in roster.indices) {
            ghosts.add(
                PacGhost(
                    id = i,
                    ghostType = roster[i],
                    x = (6 + (i % 3)).toFloat(),
                    y = if (i == 0) 5f else 7.5f,
                    dirX = if (i % 2 == 0) 1 else -1,
                    dirY = 0,
                    releaseDelaySec = i * 1.35f,
                    abilityCooldownSec = 2.4f + i * 1.0f
                )
            )
        }
        activeBoss?.let { b ->
            b.x = 7f; b.y = 4f; b.stunSec = 1.2f; b.telegraphSec = 0f
        }
    }

    fun loadStage(newStage: Int, resetScoreAndLives: Boolean) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        val generated = PacMazeGenerator.generate(stage)
        maze = generated
        pelletsLeft = generated.totalPellets
        bonusGemActive = false; bonusGemCollected = false
        pearlCombo = 0; pearlComboTimer = 0f
        if (resetScoreAndLives) { score = 0; lives = 3; dashEnergy = 1.0f }
        else dashEnergy = (dashEnergy + 0.45f).coerceAtMost(1.0f)

        sparks.clear(); ripples.clear(); floatingScores.clear()
        if (isBossStage(stage)) {
            val boss = bossForStage(stage)
            activeBoss = boss
            bossRelicActive = true
            bossRelicRespawnSec = 0f
            unlockToastText = if (isEn) "BOSS STAGE: ${boss.bossType.title(true).uppercase()}!" else "קרב בוס: ${boss.bossType.title(false)}!"
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_BOSS_ROAR, volume = 0.85f)
        } else {
            activeBoss = null
            bossRelicActive = false
            val newlyUnlocked = PacGhostType.entries.firstOrNull { it.unlockStage == stage }
            if (newlyUnlocked != null) {
                unlockToastText = if (isEn) "NEW GHOST UNLOCKED: ${newlyUnlocked.label(true).uppercase()}!" else "רוח רפאים חדשה נפתחה: ${newlyUnlocked.label(false)}!"
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_UNLOCK_CHIME, volume = 0.85f)
            } else {
                unlockToastText = null
            }
        }
        resetPositionsOnly()
        status = "PLAYING"
    }

    LaunchedEffect(Unit) { loadStage(stage, resetScoreAndLives = true) }

    fun triggerPhaseDash() {
        if (status != "PLAYING" || dashEnergy < 1.0f || dashActiveSec > 0f) return
        dashEnergy = 0f
        dashActiveSec = 0.58f
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.82f, rate = 1.25f)
        spawnPacSparks(pacX, pacY, Color(0xFF38E8FF), 18)
        addFloatingScore(pacX, pacY, if (isEn) "SONIC DASH!" else "טורבו!", Color(0xFF38E8FF))
    }

    fun isWalkable(col: Int, row: Int, allowGhostGate: Boolean): Boolean {
        if (row !in 0 until PacMazeGenerator.ROWS) return false
        val wc = (col + PacMazeGenerator.COLS) % PacMazeGenerator.COLS
        if (!allowGhostGate && row == 6 && wc == 7) return false
        return !maze.walls[row][wc]
    }

    fun steer(dx: Int, dy: Int) {
        desiredDirX = dx; desiredDirY = dy
        if (dx == -pacDirX && dy == -pacDirY) { pacDirX = dx; pacDirY = dy }
    }

    fun damagePacMan() {
        if (dashActiveSec > 0f) return // Invulnerable during Phase Dash!
        lives--
        pearlCombo = 0; pearlComboTimer = 0f
        spawnPacSparks(pacX, pacY, Color(0xFFFF3D71), 30)
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DEATH, volume = 0.90f)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch { shakeX.snapTo(-15f); shakeX.animateTo(15f, tween(45)); shakeX.animateTo(0f, spring(0.5f, 450f)) }
        if (lives <= 0) status = "GAME_OVER" else resetPositionsOnly()
    }

    LaunchedEffect(status, stage) {
        if (status != "PLAYING") return@LaunchedEffect
        var lastNs = 0L
        while (status == "PLAYING") {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.045f)
                lastNs = nowNs
                elapsedSec += dt

                if (frightenedTimer > 0f) {
                    frightenedTimer = (frightenedTimer - dt).coerceAtLeast(0f)
                    if (frightenedTimer <= 0f) ghostEatCombo = 0
                }
                if (pearlComboTimer > 0f) {
                    pearlComboTimer = (pearlComboTimer - dt).coerceAtLeast(0f)
                    if (pearlComboTimer <= 0f) pearlCombo = 0
                }
                if (dashActiveSec > 0f) {
                    dashActiveSec = (dashActiveSec - dt).coerceAtLeast(0f)
                    dashTrails.add(Triple(pacX, pacY, 1f))
                } else {
                    dashEnergy = (dashEnergy + dt * 0.065f).coerceAtMost(1.0f)
                }
                if (speedPadBoostSec > 0f) speedPadBoostSec = (speedPadBoostSec - dt).coerceAtLeast(0f)

                // Boss Relic respawn on Boss Stages
                if (activeBoss != null && !bossRelicActive) {
                    bossRelicRespawnSec -= dt
                    if (bossRelicRespawnSec <= 0f) {
                        bossRelicActive = true
                        spawnPacSparks(7f, 10f, Color(0xFFFFD54F), 16)
                    }
                }

                // Check Frost Warden Chill & Ice Trap Slow
                val chilledByWarden = frightenedTimer <= 0f && dashActiveSec <= 0f && ghosts.any { g ->
                    g.ghostType == PacGhostType.FROST_WARDEN && g.eatenRespawnSec <= 0f && hypot(g.x - pacX, g.y - pacY) < 2.30f
                }
                val chilledByIceTrap = dashActiveSec <= 0f && hazards.any { hz ->
                    hz.kind == 1 && hz.fuseSec <= 0f && hypot(hz.col - pacX, hz.row - pacY) < 0.85f
                }

                // Storm Magnet Electromagnetic Pull!
                if (frightenedTimer <= 0f && dashActiveSec <= 0f) {
                    for (g in ghosts) {
                        if (g.ghostType == PacGhostType.STORM_MAGNET && g.eatenRespawnSec <= 0f && g.releaseDelaySec <= 0f) {
                            val d = hypot(g.x - pacX, g.y - pacY)
                            if (d in 0.75f..3.2f) {
                                val pullX = ((g.x - pacX) / d) * 1.35f * dt
                                val pullY = ((g.y - pacY) / d) * 1.35f * dt
                                if (isWalkable((pacX + pullX).roundToInt(), pacY.roundToInt(), false)) pacX += pullX
                                if (isWalkable(pacX.roundToInt(), (pacY + pullY).roundToInt(), false)) pacY += pullY
                            }
                        }
                    }
                }

                val stageFactor = min(1f, (stage - 1) / 45f)
                val speedBoostMult = when {
                    dashActiveSec > 0f -> 1.95f
                    speedPadBoostSec > 0f -> 1.48f
                    chilledByWarden || chilledByIceTrap -> 0.72f
                    else -> 1.0f
                }
                val pacSpeed = (5.4f + stageFactor * 1.5f) * speedBoostMult
                val ghostBaseSpeed = 3.7f + stageFactor * 2.0f

                val cx = pacX.roundToInt(); val cy = pacY.roundToInt()
                val nearCenter = abs(pacX - cx) < 0.16f && abs(pacY - cy) < 0.16f
                if (nearCenter) {
                    if ((desiredDirX != 0 || desiredDirY != 0) && isWalkable(cx + desiredDirX, cy + desiredDirY, allowGhostGate = false)) {
                        if (desiredDirX != pacDirX || desiredDirY != pacDirY) { pacX = cx.toFloat(); pacY = cy.toFloat() }
                        pacDirX = desiredDirX; pacDirY = desiredDirY
                    }
                    if (!isWalkable(cx + pacDirX, cy + pacDirY, allowGhostGate = false)) { pacX = cx.toFloat(); pacY = cy.toFloat() }
                }
                if (isWalkable(cx + pacDirX, cy + pacDirY, allowGhostGate = false) || !nearCenter) {
                    pacX += pacDirX * pacSpeed * dt; pacY += pacDirY * pacSpeed * dt
                    if (pacX < -0.45f) pacX = PacMazeGenerator.COLS - 0.55f
                    if (pacX > PacMazeGenerator.COLS - 0.55f) pacX = -0.45f
                    if (pacDirX != 0) pacY += (cy - pacY) * (dt * 18f).coerceAtMost(1f)
                    if (pacDirY != 0) pacX += (cx - pacX) * (dt * 18f).coerceAtMost(1f)
                }

                val eatC = (pacX.roundToInt() + PacMazeGenerator.COLS) % PacMazeGenerator.COLS
                val eatR = pacY.roundToInt().coerceIn(0, PacMazeGenerator.ROWS - 1)

                // Speed Boost Pad trigger
                val padDir = maze.boostPads[eatR][eatC]
                if (padDir > 0 && speedPadBoostSec <= 0.1f) {
                    speedPadBoostSec = 1.15f
                    when (padDir) {
                        1 -> { pacDirX = 1; pacDirY = 0; desiredDirX = 1; desiredDirY = 0 }
                        2 -> { pacDirX = -1; pacDirY = 0; desiredDirX = -1; desiredDirY = 0 }
                        3 -> { pacDirX = 0; pacDirY = -1; desiredDirX = 0; desiredDirY = -1 }
                        4 -> { pacDirX = 0; pacDirY = 1; desiredDirX = 0; desiredDirY = 1 }
                    }
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.50f, rate = 1.35f)
                    spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFFFFD54F), 10)
                }

                // Eat Pearls & Power Crystals
                val pVal = maze.pellets[eatR][eatC]
                if (pVal > 0) {
                    maze.pellets[eatR][eatC] = 0
                    pelletsLeft = (pelletsLeft - 1).coerceAtLeast(0)
                    pearlCombo = (pearlCombo + 1).coerceAtMost(8)
                    pearlComboTimer = 1.55f
                    dashEnergy = (dashEnergy + 0.032f).coerceAtMost(1.0f)

                    if (pVal == 2) {
                        score += 50 * pearlCombo
                        frightenedTimer = (7.2f - stageFactor * 2.5f).coerceAtLeast(4.0f)
                        ghostEatCombo = 0
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_POWER, volume = 0.85f)
                        spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFF38E8FF), 22)
                        addFloatingScore(eatC.toFloat(), eatR.toFloat(), if (isEn) "POWER!" else "כוח על!", Color(0xFF38E8FF))
                    } else {
                        val pts = 10 * max(1, pearlCombo / 2)
                        score += pts
                        chompAlt = !chompAlt
                        val pitchRate = (0.95f + pearlCombo * 0.035f).coerceAtMost(1.30f)
                        ArcadeOfflineSoundBank.play(ctx, if (chompAlt) ArcadeSoundId.PAC_WAKA_1 else ArcadeSoundId.PAC_WAKA_2, volume = 0.50f, rate = pitchRate)
                        spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFFFFD54F), 3)
                    }
                    if (!bonusGemCollected && pelletsLeft <= maze.totalPellets / 2) bonusGemActive = true
                    if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)

                    // On non-boss stages, clearing all pearls clears the stage!
                    if (pelletsLeft <= 0 && activeBoss == null) {
                        status = "STAGE_CLEAR"
                        ArcadeProgressStore.recordWin(ctx, "pacman", stage, score)
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.VICTORY, volume = 0.90f)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }

                // Collect Royal Bonus Gem
                if (bonusGemActive && !bonusGemCollected && hypot(pacX - 7f, pacY - 10f) < 0.68f) {
                    bonusGemCollected = true; bonusGemActive = false
                    val gPts = 300 + stage * 8
                    score += gPts
                    dashEnergy = 1.0f
                    if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_EAT_GHOST, volume = 0.85f, rate = 1.15f)
                    spawnPacSparks(7f, 10f, Color(0xFFFF52B5), 24)
                    addFloatingScore(7f, 10f, "+$gPts", Color(0xFFFF52B5))
                }

                // Collect Boss Breaker Relic (Supercharges Pac-Man to strike the Boss!)
                if (activeBoss != null && bossRelicActive && hypot(pacX - 7f, pacY - 10f) < 0.72f) {
                    bossRelicActive = false
                    bossRelicRespawnSec = 6.5f
                    frightenedTimer = 6.8f
                    dashEnergy = 1.0f
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_POWER, volume = 0.90f, rate = 1.12f)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    spawnPacSparks(7f, 10f, Color(0xFFFFD54F), 28)
                    addFloatingScore(7f, 10f, if (isEn) "SMASH BOSS!" else "הכה בבוס!", Color(0xFFFFD54F))
                }

                // Update Boss Entity AI, Telegraph Attacks & Collision!
                val boss = activeBoss
                if (boss != null && status == "PLAYING") {
                    if (boss.stunSec > 0f) {
                        boss.stunSec = (boss.stunSec - dt).coerceAtLeast(0f)
                    } else {
                        val bSpeed = (ghostBaseSpeed * (if (frightenedTimer > 0f) 0.72f else 0.88f))
                        val bcx = boss.x.roundToInt(); val bcy = boss.y.roundToInt()
                        if (abs(boss.x - bcx) < 0.14f && abs(boss.y - bcy) < 0.14f) {
                            val bDirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
                            val valid = bDirs.filter { (dx, dy) -> !(dx == -boss.dirX && dy == -boss.dirY) && isWalkable(bcx + dx, bcy + dy, allowGhostGate = false) }
                            val choices = valid.ifEmpty { bDirs.filter { (dx, dy) -> isWalkable(bcx + dx, bcy + dy, allowGhostGate = false) } }
                            if (choices.isNotEmpty()) {
                                val chosen = if (frightenedTimer > 0f) {
                                    choices.maxByOrNull { (dx, dy) -> hypot((bcx + dx - pacX).toDouble(), (bcy + dy - pacY).toDouble()) } ?: choices.first()
                                } else {
                                    choices.minByOrNull { (dx, dy) -> hypot((bcx + dx - pacX).toDouble(), (bcy + dy - pacY).toDouble()) } ?: choices.first()
                                }
                                if (chosen.first != boss.dirX || chosen.second != boss.dirY) { boss.x = bcx.toFloat(); boss.y = bcy.toFloat() }
                                boss.dirX = chosen.first; boss.dirY = chosen.second
                            }
                        }
                        boss.x += boss.dirX * bSpeed * dt; boss.y += boss.dirY * bSpeed * dt
                        if (boss.x < 1f) { boss.x = 1f; boss.dirX = 1 }
                        if (boss.x > PacMazeGenerator.COLS - 2f) { boss.x = PacMazeGenerator.COLS - 2f; boss.dirX = -1 }

                        // Boss Signature Attack Trigger!
                        if (frightenedTimer <= 0f) {
                            boss.attackCooldownSec -= dt
                            if (boss.attackCooldownSec <= 0f) {
                                boss.attackCooldownSec = 4.6f
                                when (boss.bossType) {
                                    PacBossType.CRIMSON_OVERLORD -> {
                                        // Fires plasma bolt toward Pac-Man's direction
                                        val ang = atan2((pacY - boss.y).toDouble(), (pacX - boss.x).toDouble())
                                        bolts.add(PacProjectileBolt(boss.x, boss.y, (cos(ang) * 5.2).toFloat(), (sin(ang) * 5.2).toFloat(), Color(0xFFFF1744)))
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.65f, rate = 0.85f)
                                    }
                                    PacBossType.GLACIAL_LEVIATHAN -> {
                                        // Freezes 3 tiles around Pac-Man's path with ice crystal traps
                                        for (k in -1..1) {
                                            val hc = (pacX.roundToInt() + pacDirX * (2 + k)).coerceIn(1, PacMazeGenerator.COLS - 2)
                                            val hr = (pacY.roundToInt() + pacDirY * (2 + k)).coerceIn(1, PacMazeGenerator.ROWS - 2)
                                            if (!maze.walls[hr][hc]) hazards.add(PacFloorHazard(hc, hr, kind = 1, fuseSec = 0.7f, activeSec = 4.5f))
                                        }
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_POWER, volume = 0.55f, rate = 0.75f)
                                    }
                                    PacBossType.MAGMA_COLOSSUS -> {
                                        // Drops 3 telegraphed meteor lava craters
                                        repeat(3) {
                                            val mc = Random.nextInt(2, PacMazeGenerator.COLS - 2)
                                            val mr = Random.nextInt(2, PacMazeGenerator.ROWS - 2)
                                            if (!maze.walls[mr][mc] && hypot(mc - pacX, mr - pacY) > 1.5f) {
                                                hazards.add(PacFloorHazard(mc, mr, kind = 0, fuseSec = 1.25f, activeSec = 2.6f))
                                            }
                                        }
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_BOSS_ROAR, volume = 0.55f, rate = 1.15f)
                                    }
                                    PacBossType.PHANTOM_KING -> {
                                        // Teleports to opposite side of arena with shockwave
                                        spawnPacSparks(boss.x, boss.y, Color(0xFFE040FB), 18)
                                        boss.x = (PacMazeGenerator.COLS - 1 - boss.x.roundToInt()).coerceIn(2, PacMazeGenerator.COLS - 3).toFloat()
                                        boss.y = if (pacY > 8f) 3f else 13f
                                        spawnPacSparks(boss.x, boss.y, Color(0xFFE040FB), 18)
                                        decoys.add(PacDecoyClone(7f, 5f, 1, 0, Color(0xFFE040FB), 4.0f))
                                    }
                                }
                            }
                        }
                    }

                    // Check Pac-Man vs Boss Collision!
                    if (hypot(boss.x - pacX, boss.y - pacY) < 0.88f) {
                        if (frightenedTimer > 0f) {
                            boss.hp--
                            boss.stunSec = 2.4f
                            boss.x = 7f; boss.y = 4f
                            frightenedTimer = 0f
                            val hitPts = 500 + stage * 20
                            score += hitPts
                            if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                            spawnPacSparks(boss.x, boss.y, Color(0xFFFFD54F), 36)
                            addFloatingScore(pacX, pacY, "-1 HP! +$hitPts", Color(0xFFFFD54F))
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_BOSS_ROAR, volume = 0.92f, rate = 1.25f)
                            scope.launch { shakeX.snapTo(-18f); shakeX.animateTo(18f, tween(45)); shakeX.animateTo(0f, spring(0.45f, 440f)) }

                            if (boss.hp <= 0) {
                                val bossBonus = 1500 + stage * 40
                                score += bossBonus
                                if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                                activeBoss = null
                                status = "STAGE_CLEAR"
                                ArcadeProgressStore.recordWin(ctx, "pacman", stage, score)
                                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.VICTORY, volume = 0.95f)
                            } else {
                                bossRelicActive = true
                            }
                        } else if (boss.stunSec <= 0f) {
                            damagePacMan()
                        }
                    }
                }

                // Chrono Warden temporal speedup aura check
                val chronoBoostActive = ghosts.any { it.ghostType == PacGhostType.CHRONO_WARDEN && it.abilityActiveSec > 0f && it.eatenRespawnSec <= 0f }

                // Update 10 Ghost Classes & Their Signature Powers!
                val allDirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
                for (g in ghosts) {
                    if (g.releaseDelaySec > 0f) { g.releaseDelaySec = (g.releaseDelaySec - dt).coerceAtLeast(0f); continue }
                    if (g.eatenRespawnSec > 0f) {
                        g.eatenRespawnSec = (g.eatenRespawnSec - dt).coerceAtLeast(0f)
                        if (g.eatenRespawnSec <= 0f) { g.x = 7f; g.y = 5f }
                        continue
                    }
                    if (g.y in 6.0f..8.8f && g.x in 5.2f..8.8f) {
                        g.x += (7f - g.x) * (dt * 6f).coerceAtMost(1f)
                        g.y -= 3.2f * dt
                        if (g.y <= 5.1f) { g.y = 5f; g.x = 7f; g.dirX = if (g.id % 2 == 0) 1 else -1; g.dirY = 0 }
                        continue
                    }

                    if (frightenedTimer <= 0f) {
                        if (g.abilityActiveSec > 0f) {
                            g.abilityActiveSec = (g.abilityActiveSec - dt).coerceAtLeast(0f)
                        } else {
                            g.abilityCooldownSec -= dt
                            if (g.abilityCooldownSec <= 0f) {
                                when (g.ghostType) {
                                    PacGhostType.SPRINTER -> {
                                        g.abilityActiveSec = 1.5f; g.abilityCooldownSec = 4.5f
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.42f)
                                        spawnPacSparks(g.x, g.y, Color(0xFFFFB74D), 8)
                                    }
                                    PacGhostType.PHANTOM -> {
                                        g.abilityActiveSec = 2.2f; g.abilityCooldownSec = 5.0f
                                        spawnPacSparks(g.x, g.y, Color(0xFFCE93D8), 8)
                                    }
                                    PacGhostType.MAGMA_BOMBER -> {
                                        g.abilityCooldownSec = 5.4f
                                        val hc = g.x.roundToInt().coerceIn(1, PacMazeGenerator.COLS - 2)
                                        val hr = g.y.roundToInt().coerceIn(1, PacMazeGenerator.ROWS - 2)
                                        if (!maze.walls[hr][hc] && hazards.size < 6) {
                                            hazards.add(PacFloorHazard(hc, hr, kind = 0, fuseSec = 1.1f, activeSec = 3.2f))
                                        }
                                    }
                                    PacGhostType.SHADOW_MIRAGE -> {
                                        g.abilityCooldownSec = 6.2f
                                        if (decoys.size < 3) {
                                            decoys.add(PacDecoyClone(g.x, g.y, -g.dirX, -g.dirY, g.ghostType.color, 4.5f))
                                            spawnPacSparks(g.x, g.y, Color(0xFF00E676), 10)
                                        }
                                    }
                                    PacGhostType.CHRONO_WARDEN -> {
                                        g.abilityActiveSec = 2.0f; g.abilityCooldownSec = 6.0f
                                        spawnPacSparks(g.x, g.y, Color(0xFFE040FB), 14)
                                    }
                                    else -> { g.abilityCooldownSec = 99f }
                                }
                            }
                        }
                    } else {
                        g.abilityActiveSec = 0f
                    }

                    val speedMult = when {
                        frightenedTimer > 0f -> 0.60f
                        g.ghostType == PacGhostType.SPRINTER && g.abilityActiveSec > 0f -> 1.75f
                        g.ghostType == PacGhostType.PHANTOM && g.abilityActiveSec > 0f -> 1.25f
                        g.ghostType == PacGhostType.FROST_WARDEN -> 0.92f
                        chronoBoostActive -> 1.24f
                        else -> 0.95f + g.id * 0.03f
                    }
                    val gSpeed = ghostBaseSpeed * speedMult

                    val gcx = g.x.roundToInt(); val gcy = g.y.roundToInt()
                    val gCenter = abs(g.x - gcx) < 0.14f && abs(g.y - gcy) < 0.14f
                    if (gCenter) {
                        val valid = allDirs.filter { (dx, dy) -> !(dx == -g.dirX && dy == -g.dirY) && isWalkable(gcx + dx, gcy + dy, allowGhostGate = false) }
                        val choices = valid.ifEmpty { allDirs.filter { (dx, dy) -> isWalkable(gcx + dx, gcy + dy, allowGhostGate = false) } }
                        if (choices.isNotEmpty()) {
                            val chaseChance = (0.56f + stageFactor * 0.34f).coerceAtMost(0.92f)
                            val chosen = if (frightenedTimer > 0f) {
                                choices.maxByOrNull { (dx, dy) -> hypot((gcx + dx - pacX).toDouble(), (gcy + dy - pacY).toDouble()) } ?: choices.first()
                            } else if (Random.nextFloat() < chaseChance) {
                                val (tx, ty) = when (g.ghostType) {
                                    PacGhostType.AMBUSHER -> (pacX + pacDirX * 3.5f) to (pacY + pacDirY * 3.5f)
                                    PacGhostType.FLANKER -> (pacX - pacDirY * 2.5f) to (pacY + pacDirX * 2.5f)
                                    else -> pacX to pacY
                                }
                                choices.minByOrNull { (dx, dy) -> hypot((gcx + dx - tx).toDouble(), (gcy + dy - ty).toDouble()) } ?: choices.first()
                            } else {
                                choices[Random.nextInt(choices.size)]
                            }
                            if (chosen.first != g.dirX || chosen.second != g.dirY) { g.x = gcx.toFloat(); g.y = gcy.toFloat() }
                            g.dirX = chosen.first; g.dirY = chosen.second
                        }
                    }
                    g.x += g.dirX * gSpeed * dt; g.y += g.dirY * gSpeed * dt
                    if (g.x < -0.45f) g.x = PacMazeGenerator.COLS - 0.55f
                    if (g.x > PacMazeGenerator.COLS - 0.55f) g.x = -0.45f

                    if (hypot(g.x - pacX, g.y - pacY) < 0.62f) {
                        if (frightenedTimer > 0f) {
                            ghostEatCombo++
                            val pts = 200 * (1 shl (ghostEatCombo - 1).coerceAtMost(3))
                            score += pts
                            dashEnergy = (dashEnergy + 0.25f).coerceAtMost(1.0f)
                            if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                            spawnPacSparks(g.x, g.y, Color(0xFF38E8FF), 26)
                            addFloatingScore(g.x, g.y, "+$pts", Color(0xFF38E8FF))
                            g.eatenRespawnSec = 3.2f
                            g.x = 7f; g.y = 7.5f
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_EAT_GHOST, volume = 0.90f)
                        } else if (dashActiveSec <= 0f) {
                            damagePacMan()
                            break
                        }
                    }
                }

                // Update Floor Hazards (Lava Mines & Ice Crystals)
                val hzIt = hazards.iterator()
                while (hzIt.hasNext()) {
                    val hz = hzIt.next()
                    if (hz.fuseSec > 0f) {
                        hz.fuseSec = (hz.fuseSec - dt).coerceAtLeast(0f)
                    } else {
                        hz.activeSec -= dt
                        if (hz.kind == 0 && dashActiveSec <= 0f && hypot(hz.col - pacX, hz.row - pacY) < 0.65f) {
                            hzIt.remove()
                            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_HAZARD_BLAST, volume = 0.85f)
                            damagePacMan()
                            break
                        }
                        if (hz.activeSec <= 0f) hzIt.remove()
                    }
                }

                // Update Shadow Mirage Decoy Clones
                val dcIt = decoys.iterator()
                while (dcIt.hasNext()) {
                    val dc = dcIt.next()
                    dc.lifeSec -= dt
                    val dcx = dc.x.roundToInt(); val dcy = dc.y.roundToInt()
                    if (!isWalkable(dcx + dc.dirX, dcy + dc.dirY, false)) {
                        dc.dirX = -dc.dirX; dc.dirY = -dc.dirY
                    }
                    dc.x += dc.dirX * ghostBaseSpeed * 0.9f * dt
                    dc.y += dc.dirY * ghostBaseSpeed * 0.9f * dt
                    if (dc.lifeSec <= 0f) dcIt.remove()
                }

                // Update Boss Plasma Bolts
                val blIt = bolts.iterator()
                while (blIt.hasNext()) {
                    val b = blIt.next()
                    b.x += b.vx * dt; b.y += b.vy * dt; b.lifeSec -= dt
                    if (b.x < 0.5f || b.x > PacMazeGenerator.COLS - 1.5f || b.y < 0.5f || b.y > PacMazeGenerator.ROWS - 1.5f || b.lifeSec <= 0f) {
                        blIt.remove()
                    } else if (dashActiveSec <= 0f && hypot(b.x - pacX, b.y - pacY) < 0.52f) {
                        blIt.remove()
                        damagePacMan()
                        break
                    }
                }

                val dtIt = dashTrails.iterator()
                while (dtIt.hasNext()) {
                    val tr = dtIt.next()
                    val nl = tr.third - dt * 3.8f
                    if (nl <= 0f) dtIt.remove() else dashTrails[dashTrails.indexOf(tr)] = Triple(tr.first, tr.second, nl)
                }

                val fsIt = floatingScores.iterator(); while (fsIt.hasNext()) { val fs = fsIt.next(); fs.progress += dt * 1.15f; if (fs.progress >= 1f) fsIt.remove() }
                val sIt = sparks.iterator(); while (sIt.hasNext()) { val p = sIt.next(); p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt * 2.4f; if (p.life <= 0f) sIt.remove() }
                val rIt = ripples.iterator(); while (rIt.hasNext()) { val r = rIt.next(); r.progress += dt * 3.2f; if (r.progress >= 1f) rIt.remove() }
                frameTick = nowNs
            }
        }
    }

    val activeRoster = remember(stage) { ghostRosterForStage(stage) }
    val unlockedCount = remember(stage) { PacGhostType.entries.count { it.unlockStage <= stage } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(biome.bgTop, biome.bgBottom)))
                .statusBarsPadding()
                .navigationBarsPadding()
                .graphicsLayer { translationX = shakeX.value }
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Bar: Close + Locked Stage Pill + Bestiary Roster Button + Sound
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))) {
                        Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                    LockedStagePill(stage = stage, accent = Color(0xFFFFD54F), isEn = isEn)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFFC084FC).copy(alpha = 0.22f))
                                .border(1.dp, Color(0xFFC084FC).copy(alpha = 0.60f), RoundedCornerShape(50))
                                .clickable { showBestiary = true }
                                .padding(horizontal = 9.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = if (isEn) "Ghosts $unlockedCount/10" else "רוחות $unlockedCount/10",
                                color = Color(0xFFE9D5FF),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        IconButton(onClick = { sfxOn = !sfxOn; ArcadeOfflineSoundBank.enabled = sfxOn }, modifier = Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))) {
                            Icon(if (sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (sfxOn) Color(0xFFFFD54F) else SpotifySubtle, modifier = Modifier.size(17.dp))
                        }
                    }
                }

                // Boss Health Bar OR Score + Combo + Active Ghosts Strip
                val curBoss = activeBoss
                if (curBoss != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 2.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(curBoss.bossType.primaryColor.copy(alpha = 0.18f))
                            .border(1.dp, curBoss.bossType.accentColor.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 5.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("BOSS: ${curBoss.bossType.title(isEn)}", color = curBoss.bossType.accentColor, fontSize = 12.sp, fontWeight = FontWeight.Black)
                            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                repeat(3) { i -> Icon(if (i < lives) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken, null, tint = if (i < lives) Color(0xFFFF4D6D) else Color.White.copy(alpha = 0.22f), modifier = Modifier.size(15.dp)) }
                            }
                        }
                        Spacer(Modifier.height(3.dp))
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(modifier = Modifier.weight(1f).height(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f))) {
                                val hpFrac = (curBoss.hp.toFloat() / curBoss.maxHp.toFloat()).coerceIn(0f, 1f)
                                Box(modifier = Modifier.fillMaxWidth(hpFrac).fillMaxHeight().background(Brush.horizontalGradient(listOf(curBoss.bossType.primaryColor, curBoss.bossType.accentColor))))
                            }
                            Text("${curBoss.hp}/${curBoss.maxHp} HP", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("$score", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black)
                                if (pearlCombo >= 2) {
                                    Box(modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFF9800).copy(alpha = 0.25f)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                        Text("×$pearlCombo", color = Color(0xFFFFD54F), fontSize = 10.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                            Text("${biome.name(isEn)} • ${if (isEn) "Left" else "נותרו"}: $pelletsLeft", color = biome.wallHighlight, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            activeRoster.forEach { gt ->
                                Row(
                                    modifier = Modifier.clip(RoundedCornerShape(50)).background(gt.color.copy(alpha = 0.18f)).border(1.dp, gt.color.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(gt.color))
                                    Text(gt.label(isEn), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            repeat(3) { i ->
                                Icon(if (i < lives) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken, null, tint = if (i < lives) Color(0xFFFF4D6D) else Color.White.copy(alpha = 0.22f), modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }

                // Unlock / Boss Toast Banner
                unlockToastText?.let { toast ->
                    Text(
                        text = toast,
                        color = Color(0xFFFFE082),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 1.dp)
                    )
                }

                // Architectural 3D Temple Labyrinth Canvas
                Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp)) {
                    var dragAccumX by remember { mutableFloatStateOf(0f) }
                    var dragAccumY by remember { mutableFloatStateOf(0f) }
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                            .pointerInput(Unit) {
                                detectTapGestures(onDoubleTap = { triggerPhaseDash() })
                            }
                            .pointerInput(Unit) {
                                detectDragGestures(
                                    onDragStart = { dragAccumX = 0f; dragAccumY = 0f },
                                    onDrag = { _, dragAmount ->
                                        dragAccumX += dragAmount.x; dragAccumY += dragAmount.y
                                        if (hypot(dragAccumX, dragAccumY) > 20f) {
                                            if (abs(dragAccumX) > abs(dragAccumY)) steer(if (dragAccumX > 0f) 1 else -1, 0)
                                            else steer(0, if (dragAccumY > 0f) 1 else -1)
                                            dragAccumX = 0f; dragAccumY = 0f
                                        }
                                    }
                                )
                            }
                    ) {
                        @Suppress("UNUSED_VARIABLE") val tick = frameTick
                        val cell = min(size.width / PacMazeGenerator.COLS, size.height / PacMazeGenerator.ROWS)
                        val ox = (size.width - cell * PacMazeGenerator.COLS) * 0.5f
                        val oy = (size.height - cell * PacMazeGenerator.ROWS) * 0.5f
                        val ppx = ox + (pacX + 0.5f) * cell
                        val ppy = oy + (pacY + 0.5f) * cell

                        // 1. Carved Stone Temple Floor with Diagonal Checkered Marble Tiles
                        drawRoundRect(
                            brush = Brush.verticalGradient(listOf(Color(0xFF0A0F1D), Color(0xFF050812))),
                            topLeft = Offset(ox, oy),
                            size = Size(cell * PacMazeGenerator.COLS, cell * PacMazeGenerator.ROWS),
                            cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                        )
                        for (r in 1 until PacMazeGenerator.ROWS - 1) for (c in 1 until PacMazeGenerator.COLS - 1) {
                            if (!maze.walls[r][c] && (r + c) % 2 == 0) {
                                drawRect(Color.White.copy(alpha = 0.022f), Offset(ox + c * cell, oy + r * cell), Size(cell, cell))
                            }
                        }

                        // Warp Tunnel Swirling Portals (Row 8 Left & Right!)
                        val portalPulse = 0.75f + 0.25f * sin(elapsedSec * 6f)
                        for (pxPortal in floatArrayOf(ox + 0.5f * cell, ox + (PacMazeGenerator.COLS - 0.5f) * cell)) {
                            val pyPortal = oy + 8.5f * cell
                            drawCircle(Brush.radialGradient(listOf(Color(0xFF38E8FF).copy(alpha = 0.55f * portalPulse), Color.Transparent), Offset(pxPortal, pyPortal), cell * 0.65f), cell * 0.65f, Offset(pxPortal, pyPortal))
                            drawCircle(Color(0xFF38E8FF), cell * 0.34f * portalPulse, Offset(pxPortal, pyPortal), style = Stroke(2.dp.toPx()))
                        }

                        // Golden Speed Boost Pads
                        for (r in 1 until PacMazeGenerator.ROWS - 1) for (c in 1 until PacMazeGenerator.COLS - 1) {
                            val pDir = maze.boostPads[r][c]
                            if (pDir == 0) continue
                            val bx = ox + (c + 0.5f) * cell; val by = oy + (r + 0.5f) * cell
                            val rot = when (pDir) { 1 -> 0f; 2 -> 180f; 3 -> 270f; else -> 90f }
                            rotate(degrees = rot, pivot = Offset(bx, by)) {
                                val chev = Path().apply {
                                    moveTo(bx - cell * 0.22f, by - cell * 0.22f); lineTo(bx + cell * 0.22f, by); lineTo(bx - cell * 0.22f, by + cell * 0.22f)
                                }
                                drawPath(chev, Color(0xFFFFD54F).copy(alpha = 0.85f), style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round))
                            }
                        }

                        // Dynamic Directional Spotlight Cone in front of Pac-Man
                        val baseAngle = when { pacDirX > 0 -> 0f; pacDirX < 0 -> 180f; pacDirY > 0 -> 90f; else -> 270f }
                        drawArc(
                            brush = Brush.radialGradient(listOf((if (dashActiveSec > 0f) Color(0xFF38E8FF) else Color(0xFFFFE082)).copy(alpha = 0.25f), Color.Transparent), Offset(ppx, ppy), cell * 3.8f),
                            startAngle = baseAngle - 34f, sweepAngle = 68f, useCenter = true,
                            topLeft = Offset(ppx - cell * 3.8f, ppy - cell * 3.8f), size = Size(cell * 7.6f, cell * 7.6f)
                        )

                        fun isWallAt(r: Int, c: Int): Boolean =
                            r in 0 until PacMazeGenerator.ROWS && c in 0 until PacMazeGenerator.COLS && maze.walls[r][c]

                        // 2. Sculpted 3D Architectural Temple Walls
                        for (r in 0 until PacMazeGenerator.ROWS) for (c in 0 until PacMazeGenerator.COLS) {
                            if (!maze.walls[r][c]) continue
                            drawRect(Color.Black.copy(alpha = 0.60f), Offset(ox + c * cell + cell * 0.14f, oy + r * cell + cell * 0.18f), Size(cell + 0.5f, cell + 0.5f))
                        }
                        val inset = cell * 0.11f
                        for (r in 0 until PacMazeGenerator.ROWS) for (c in 0 until PacMazeGenerator.COLS) {
                            if (!maze.walls[r][c]) continue
                            val nUp = isWallAt(r - 1, c); val nDown = isWallAt(r + 1, c)
                            val nLeft = isWallAt(r, c - 1); val nRight = isWallAt(r, c + 1)
                            val leftX = ox + c * cell + (if (nLeft) 0f else inset)
                            val rightX = ox + (c + 1) * cell - (if (nRight) 0f else inset)
                            val topY = oy + r * cell + (if (nUp) 0f else inset)
                            val botY = oy + (r + 1) * cell - (if (nDown) 0f else inset)
                            val rw = (rightX - leftX).coerceAtLeast(2f); val rh = (botY - topY).coerceAtLeast(2f)

                            drawRect(Brush.linearGradient(listOf(lerp(biome.wallBody, biome.wallHighlight, 0.30f), biome.wallBody, biome.wallShadow), Offset(leftX, topY), Offset(rightX, botY)), Offset(leftX, topY), Size(rw, rh))
                            val midX = ox + (c + 0.5f) * cell; val midY = oy + (r + 0.5f) * cell
                            val conduitCol = biome.wallPiping.copy(alpha = 0.52f); val cw = 2.dp.toPx()
                            if (nUp) drawLine(conduitCol, Offset(midX, midY), Offset(midX, oy + r * cell), cw)
                            if (nDown) drawLine(conduitCol, Offset(midX, midY), Offset(midX, oy + (r + 1) * cell), cw)
                            if (nLeft) drawLine(conduitCol, Offset(midX, midY), Offset(ox + c * cell, midY), cw)
                            if (nRight) drawLine(conduitCol, Offset(midX, midY), Offset(ox + (c + 1) * cell, midY), cw)
                            if (!nUp && !nDown && !nLeft && !nRight) drawCircle(biome.wallHighlight, cell * 0.14f, Offset(midX, midY))

                            val bevelW = (cell * 0.11f).coerceAtLeast(1.8f)
                            if (!nUp) drawLine(biome.wallHighlight.copy(alpha = 0.88f), Offset(leftX, topY + bevelW * 0.5f), Offset(rightX, topY + bevelW * 0.5f), bevelW)
                            if (!nLeft) drawLine(biome.wallHighlight.copy(alpha = 0.68f), Offset(leftX + bevelW * 0.5f, topY), Offset(leftX + bevelW * 0.5f, botY), bevelW)
                            if (!nDown) drawLine(biome.wallShadow.copy(alpha = 0.95f), Offset(leftX, botY - bevelW * 0.5f), Offset(rightX, botY - bevelW * 0.5f), bevelW)
                            if (!nRight) drawLine(biome.wallShadow.copy(alpha = 0.90f), Offset(rightX - bevelW * 0.5f, topY), Offset(rightX - bevelW * 0.5f, botY), bevelW)
                        }

                        drawLine(Color(0xFFFF52B5).copy(alpha = 0.94f), Offset(ox + 7f * cell + 2f, oy + 6.5f * cell), Offset(ox + 8f * cell - 2f, oy + 6.5f * cell), 3.2.dp.toPx(), StrokeCap.Round)

                        // 3. Floor Hazards (Lava Mines & Ice Traps)
                        for (hz in hazards) {
                            val hx = ox + (hz.col + 0.5f) * cell; val hy = oy + (hz.row + 0.5f) * cell
                            val col = if (hz.kind == 0) Color(0xFFFF5722) else Color(0xFF00E5FF)
                            if (hz.fuseSec > 0f) {
                                drawCircle(col.copy(alpha = 0.30f), cell * 0.44f, Offset(hx, hy))
                                drawCircle(col, cell * 0.44f, Offset(hx, hy), style = Stroke(1.5.dp.toPx()))
                            } else {
                                drawCircle(Brush.radialGradient(listOf(Color.White, col, Color.Transparent), Offset(hx, hy), cell * 0.48f), cell * 0.48f, Offset(hx, hy))
                            }
                        }

                        // 4. Pearls, Power Crystals, Bonus Gem & Boss Breaker Relic
                        val orbPulse = 0.84f + 0.22f * sin(elapsedSec * 7.2f)
                        for (r in 0 until PacMazeGenerator.ROWS) for (c in 0 until PacMazeGenerator.COLS) {
                            val pv = maze.pellets[r][c]
                            if (pv == 0) continue
                            val px = ox + (c + 0.5f) * cell; val py = oy + (r + 0.5f) * cell
                            if (pv == 1) {
                                val pr = cell * 0.145f
                                drawCircle(Color.Black.copy(alpha = 0.45f), pr, Offset(px + 1.2f, py + 1.6f))
                                drawCircle(Brush.radialGradient(listOf(Color(0xFFFFFDE7), Color(0xFFFFCA28), Color(0xFFB26A00)), Offset(px - pr * 0.35f, py - pr * 0.35f), pr * 1.4f), pr, Offset(px, py))
                            } else {
                                val cr = cell * 0.34f * orbPulse
                                drawCircle(Brush.radialGradient(listOf(Color(0xFF38E8FF).copy(alpha = 0.45f), Color.Transparent), Offset(px, py), cell * 0.85f * orbPulse), cell * 0.85f * orbPulse, Offset(px, py))
                                val crystal = Path().apply { moveTo(px, py - cr); lineTo(px + cr * 0.85f, py); lineTo(px, py + cr); lineTo(px - cr * 0.85f, py); close() }
                                drawPath(crystal, Brush.linearGradient(listOf(Color.White, Color(0xFF40C4FF), Color(0xFF006064)), Offset(px - cr, py - cr), Offset(px + cr, py + cr)))
                                drawPath(crystal, Color.White.copy(alpha = 0.90f), style = Stroke(1.3.dp.toPx()))
                            }
                        }

                        if (bonusGemActive && !bonusGemCollected) {
                            val gx = ox + 7.5f * cell; val gy = oy + 10.5f * cell + sin(elapsedSec * 5.5f) * 2.5f; val gr = cell * 0.38f
                            drawCircle(Color(0xFFFF52B5).copy(alpha = 0.32f), gr * 1.8f, Offset(gx, gy))
                            val gem = Path().apply { moveTo(gx, gy - gr); lineTo(gx + gr, gy); lineTo(gx, gy + gr); lineTo(gx - gr, gy); close() }
                            drawPath(gem, Brush.linearGradient(listOf(Color(0xFFFFD1E8), Color(0xFFE91E63), Color(0xFF6A0036)), Offset(gx - gr, gy - gr), Offset(gx + gr, gy + gr)))
                            drawPath(gem, Color.White.copy(alpha = 0.9f), style = Stroke(1.4.dp.toPx()))
                        }

                        if (activeBoss != null && bossRelicActive) {
                            val rx = ox + 7.5f * cell; val ry = oy + 10.5f * cell + sin(elapsedSec * 6.5f) * 3f; val rr = cell * 0.42f * orbPulse
                            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFD54F).copy(alpha = 0.55f), Color.Transparent), Offset(rx, ry), rr * 2.1f), rr * 2.1f, Offset(rx, ry))
                            val star = Path().apply { moveTo(rx, ry - rr); lineTo(rx + rr * 0.85f, ry); lineTo(rx, ry + rr); lineTo(rx - rr * 0.85f, ry); close() }
                            drawPath(star, Brush.radialGradient(listOf(Color.White, Color(0xFFFFD54F), Color(0xFFFF6F00)), Offset(rx, ry), rr))
                            drawPath(star, Color.White, style = Stroke(1.6.dp.toPx()))
                        }

                        // 5. Phase Dash Afterimages + 3D Glossy Pac-Man
                        val pacR = cell * 0.45f
                        for ((tx, ty, tl) in dashTrails) {
                            drawCircle(Color(0xFF38E8FF).copy(alpha = tl.coerceIn(0f, 1f) * 0.38f), pacR * 0.92f, Offset(ox + (tx + 0.5f) * cell, oy + (ty + 0.5f) * cell))
                        }
                        val mouthDeg = 6f + 33f * abs(sin(elapsedSec * 14f))
                        drawOval(Color.Black.copy(alpha = 0.50f), Offset(ppx - pacR * 0.85f, ppy + pacR * 0.55f), Size(pacR * 1.7f, pacR * 0.55f))
                        if (dashActiveSec > 0f) {
                            drawCircle(Color(0xFF38E8FF).copy(alpha = 0.42f), pacR * 1.45f, Offset(ppx, ppy))
                        }
                        drawArc(
                            brush = Brush.radialGradient(0f to Color(0xFFFFF9C4), 0.42f to (if (dashActiveSec > 0f) Color(0xFF38E8FF) else Color(0xFFFFCA28)), 0.82f to Color(0xFFEF6C00), 1f to Color(0xFF8C3B00), center = Offset(ppx - pacR * 0.30f, ppy - pacR * 0.32f), radius = pacR * 1.35f),
                            startAngle = baseAngle + mouthDeg, sweepAngle = 360f - mouthDeg * 2f, useCenter = true,
                            topLeft = Offset(ppx - pacR, ppy - pacR), size = Size(pacR * 2f, pacR * 2f)
                        )
                        val eyeAngleRad = ((baseAngle - 52f) * PI / 180.0)
                        val eyeX = ppx + (cos(eyeAngleRad) * pacR * 0.44f).toFloat(); val eyeY = ppy + (sin(eyeAngleRad) * pacR * 0.44f).toFloat()
                        drawCircle(Color(0xFF1A1205), pacR * 0.14f, Offset(eyeX, eyeY))
                        drawCircle(Color.White.copy(alpha = 0.85f), pacR * 0.05f, Offset(eyeX - pacR * 0.04f, eyeY - pacR * 0.04f))

                        // 6. Helper lambda to render any 3D Ghost Archetype (plus Mirage Decoys!)
                        fun draw3DGhostSprite(gx: Float, gy: Float, gr: Float, gType: PacGhostType, dirX: Int, dirY: Int, idSeed: Int, alphaMult: Float, activeAbility: Boolean) {
                            val isFright = frightenedTimer > 0f
                            val flashWhite = isFright && frightenedTimer < 2.0f && (sin(elapsedSec * 22f) > 0f)
                            val coreCol = when { flashWhite -> Color(0xFFE3F2FD); isFright -> Color(0xFF1E88E5); else -> gType.color }
                            val darkCol = lerp(coreCol, Color(0xFF060812), 0.52f)
                            val hiCol = lerp(coreCol, Color.White, 0.58f)

                            if (!isFright && gType == PacGhostType.FROST_WARDEN) {
                                val frostR = cell * 2.25f
                                drawCircle(Brush.radialGradient(listOf(Color(0xFF80CBC4).copy(alpha = 0.18f), Color.Transparent), Offset(gx, gy), frostR), frostR, Offset(gx, gy))
                                drawCircle(Color(0xFF80CBC4).copy(alpha = 0.36f), frostR, Offset(gx, gy), style = Stroke(1.2.dp.toPx()))
                            }
                            if (!isFright && gType == PacGhostType.STORM_MAGNET) {
                                val distToPac = hypot(gx - ppx, gy - ppy)
                                if (distToPac < cell * 3.3f) {
                                    drawLine(Color(0xFF82B1FF).copy(alpha = 0.55f), Offset(gx, gy), Offset(ppx, ppy), 1.6.dp.toPx(), StrokeCap.Round)
                                }
                            }
                            if (!isFright && gType == PacGhostType.SPRINTER && activeAbility) {
                                for (st in -1..1) {
                                    drawLine(Color(0xFFFFE082).copy(alpha = 0.80f), Offset(gx - dirX * gr * 0.8f + dirY * st * gr * 0.4f, gy - dirY * gr * 0.8f + dirX * st * gr * 0.4f), Offset(gx - dirX * gr * 2.1f + dirY * st * gr * 0.4f, gy - dirY * gr * 2.1f + dirX * st * gr * 0.4f), 2.dp.toPx(), StrokeCap.Round)
                                }
                            }

                            drawOval(Color.Black.copy(alpha = 0.42f * alphaMult), Offset(gx - gr * 0.75f, gy + gr * 0.68f), Size(gr * 1.5f, gr * 0.45f))
                            drawCircle(coreCol.copy(alpha = 0.22f * alphaMult), gr * 1.42f, Offset(gx, gy))

                            val gp = Path().apply {
                                moveTo(gx - gr, gy + gr * 0.82f); lineTo(gx - gr, gy - gr * 0.12f)
                                quadraticTo(gx - gr, gy - gr, gx, gy - gr); quadraticTo(gx + gr, gy - gr, gx + gr, gy - gr * 0.12f)
                                lineTo(gx + gr, gy + gr * 0.82f)
                                val wave = sin(elapsedSec * 12f + idSeed) * gr * 0.14f
                                lineTo(gx + gr * 0.52f, gy + gr * 0.54f + wave); lineTo(gx, gy + gr * 0.86f - wave); lineTo(gx - gr * 0.52f, gy + gr * 0.54f + wave); close()
                            }
                            drawPath(gp, Brush.radialGradient(listOf(hiCol.copy(alpha = alphaMult), coreCol.copy(alpha = alphaMult), darkCol.copy(alpha = alphaMult)), Offset(gx - gr * 0.30f, gy - gr * 0.42f), gr * 1.55f))

                            if (!isFright) {
                                when (gType) {
                                    PacGhostType.SPRINTER -> {
                                        val finL = Path().apply { moveTo(gx - gr * 0.9f, gy - gr * 0.2f); lineTo(gx - gr * 1.35f, gy - gr * 0.65f); lineTo(gx - gr * 0.7f, gy - gr * 0.55f); close() }
                                        val finR = Path().apply { moveTo(gx + gr * 0.9f, gy - gr * 0.2f); lineTo(gx + gr * 1.35f, gy - gr * 0.65f); lineTo(gx + gr * 0.7f, gy - gr * 0.55f); close() }
                                        drawPath(finL, Color(0xFFFFD54F)); drawPath(finR, Color(0xFFFFD54F))
                                    }
                                    PacGhostType.PHANTOM -> {
                                        val hornL = Path().apply { moveTo(gx - gr * 0.55f, gy - gr * 0.82f); lineTo(gx - gr * 0.72f, gy - gr * 1.30f); lineTo(gx - gr * 0.22f, gy - gr * 0.92f); close() }
                                        val hornR = Path().apply { moveTo(gx + gr * 0.55f, gy - gr * 0.82f); lineTo(gx + gr * 0.72f, gy - gr * 1.30f); lineTo(gx + gr * 0.22f, gy - gr * 0.92f); close() }
                                        drawPath(hornL, Color(0xFFE1BEE7).copy(alpha = alphaMult)); drawPath(hornR, Color(0xFFE1BEE7).copy(alpha = alphaMult))
                                    }
                                    PacGhostType.FROST_WARDEN -> {
                                        val crown = Path().apply { moveTo(gx - gr * 0.55f, gy - gr * 0.85f); lineTo(gx - gr * 0.45f, gy - gr * 1.28f); lineTo(gx - gr * 0.18f, gy - gr * 0.98f); lineTo(gx, gy - gr * 1.38f); lineTo(gx + gr * 0.18f, gy - gr * 0.98f); lineTo(gx + gr * 0.45f, gy - gr * 1.28f); lineTo(gx + gr * 0.55f, gy - gr * 0.85f); close() }
                                        drawPath(crown, Color(0xFF80CBC4))
                                    }
                                    PacGhostType.MAGMA_BOMBER -> {
                                        drawCircle(Color(0xFFFFD54F), gr * 0.24f, Offset(gx, gy - gr * 0.92f))
                                    }
                                    PacGhostType.CHRONO_WARDEN -> {
                                        drawCircle(Color(0xFFFFD54F), gr * 1.12f, Offset(gx, gy), style = Stroke(1.5.dp.toPx()))
                                    }
                                    else -> Unit
                                }
                            }

                            val eyeOx = dirX * gr * 0.11f; val eyeOy = dirY * gr * 0.11f
                            for (side in floatArrayOf(-0.30f, 0.30f)) {
                                val ex = gx + gr * side; val ey = gy - gr * 0.18f
                                drawCircle(Color(0xFFCFD8DC).copy(alpha = max(0.45f, alphaMult)), gr * 0.23f, Offset(ex, ey))
                                drawCircle(Color.White.copy(alpha = max(0.55f, alphaMult)), gr * 0.20f, Offset(ex - 0.8f, ey - 0.8f))
                                drawCircle(if (isFright) Color(0xFFFF1744) else Color(0xFF0D1B3E), gr * 0.11f, Offset(ex + eyeOx, ey + eyeOy))
                            }
                        }

                        for (dc in decoys) {
                            draw3DGhostSprite(ox + (dc.x + 0.5f) * cell, oy + (dc.y + 0.5f) * cell, cell * 0.42f, PacGhostType.SHADOW_MIRAGE, dc.dirX, dc.dirY, 99, 0.42f, false)
                        }
                        for (g in ghosts) {
                            if (g.eatenRespawnSec > 0f) continue
                            val isStealth = (frightenedTimer <= 0f && g.ghostType == PacGhostType.PHANTOM && g.abilityActiveSec > 0f)
                            draw3DGhostSprite(ox + (g.x + 0.5f) * cell, oy + (g.y + 0.5f) * cell, cell * 0.44f, g.ghostType, g.dirX, g.dirY, g.id, if (isStealth) 0.22f else 1.0f, g.abilityActiveSec > 0f)
                        }

                        // 7. Render COLOSSAL 3D TEMPLE BOSS (When Active!)
                        activeBoss?.let { b ->
                            val bx = ox + (b.x + 0.5f) * cell; val by = oy + (b.y + 0.5f) * cell
                            val br = cell * 0.74f
                            val vuln = frightenedTimer > 0f
                            val bCore = if (vuln) Color(0xFF1E88E5) else b.bossType.primaryColor
                            val bAcc = if (vuln) Color(0xFF80D8FF) else b.bossType.accentColor

                            drawCircle(Brush.radialGradient(listOf(bCore.copy(alpha = 0.36f), Color.Transparent), Offset(bx, by), br * 1.75f), br * 1.75f, Offset(bx, by))
                            val bp = Path().apply {
                                moveTo(bx - br, by + br * 0.85f); lineTo(bx - br, by - br * 0.15f)
                                quadraticTo(bx - br, by - br, bx, by - br); quadraticTo(bx + br, by - br, bx + br, by - br * 0.15f)
                                lineTo(bx + br, by + br * 0.85f)
                                val wv = sin(elapsedSec * 10f) * br * 0.14f
                                lineTo(bx + br * 0.5f, by + br * 0.55f + wv); lineTo(bx, by + br * 0.88f - wv); lineTo(bx - br * 0.5f, by + br * 0.55f + wv); close()
                            }
                            drawPath(bp, Brush.radialGradient(listOf(lerp(bCore, Color.White, 0.45f), bCore, Color(0xFF0A0410)), Offset(bx - br * 0.3f, by - br * 0.4f), br * 1.6f))
                            drawPath(bp, bAcc, style = Stroke(2.2.dp.toPx()))

                            // Royal 3-Horn Boss Crown
                            val crown = Path().apply {
                                moveTo(bx - br * 0.75f, by - br * 0.72f); lineTo(bx - br * 0.90f, by - br * 1.38f); lineTo(bx - br * 0.30f, by - br * 0.92f)
                                lineTo(bx, by - br * 1.52f); lineTo(bx + br * 0.30f, by - br * 0.92f); lineTo(bx + br * 0.90f, by - br * 1.38f); lineTo(bx + br * 0.75f, by - br * 0.72f); close()
                            }
                            drawPath(crown, bAcc)

                            // Glowing Boss Visor Eyes
                            for (side in floatArrayOf(-0.32f, 0.32f)) {
                                drawCircle(Color.White, br * 0.22f, Offset(bx + br * side, by - br * 0.18f))
                                drawCircle(if (vuln) Color(0xFFFF1744) else bAcc, br * 0.12f, Offset(bx + br * side + b.dirX * 3f, by - br * 0.18f + b.dirY * 3f))
                            }
                        }

                        // 8. Boss Plasma Bolts, Ripples, Sparks & Floating Scores!
                        for (bolt in bolts) {
                            val bpx = ox + (bolt.x + 0.5f) * cell; val bpy = oy + (bolt.y + 0.5f) * cell
                            drawCircle(bolt.color.copy(alpha = 0.42f), cell * 0.34f, Offset(bpx, bpy))
                            drawCircle(Color.White, cell * 0.16f, Offset(bpx, bpy))
                        }
                        for (r in ripples) { val p = r.progress.coerceIn(0f, 1f); drawCircle(r.color.copy(alpha = (1f - p) * 0.75f), r.maxRadius * p, Offset(r.x, r.y), style = Stroke(2.2.dp.toPx() * (1f - p))) }
                        for (s in sparks) drawCircle(s.color.copy(alpha = s.life.coerceIn(0f, 1f)), s.radius * s.life.coerceIn(0.2f, 1f), Offset(s.x, s.y))

                        scorePaint.textSize = (cell * 0.46f).coerceIn(18f, 34f)
                        for (fs in floatingScores) {
                            val p = fs.progress.coerceIn(0f, 1f)
                            val fx = ox + (fs.x + 0.5f) * cell
                            val fy = oy + (fs.y + 0.2f - p * 1.1f) * cell
                            scorePaint.color = fs.color.copy(alpha = (1f - p).coerceIn(0f, 1f)).toArgb()
                            drawContext.canvas.nativeCanvas.drawText(fs.text, fx, fy, scorePaint)
                        }
                    }

                    if (status != "PLAYING") {
                        Card(modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.84f).border(1.5.dp, biome.wallHighlight, RoundedCornerShape(24.dp)), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xEE0A0F22))) {
                            Column(modifier = Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(if (status == "STAGE_CLEAR") Icons.Rounded.EmojiEvents else Icons.Rounded.WarningAmber, null, tint = if (status == "STAGE_CLEAR") Color(0xFFFFD54F) else Color(0xFFFF4D6D), modifier = Modifier.size(44.dp))
                                Text(if (status == "STAGE_CLEAR") (if (isEn) "STAGE $stage CLEARED!" else "שלב $stage הושלם!") else (if (isEn) "GAME OVER" else "המשחק נגמר!"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                                Text("${if (isEn) "Score" else "ניקוד"}: $score", color = Color(0xFFFFD54F), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                Button(
                                    onClick = {
                                        if (status == "STAGE_CLEAR") loadStage((stage + 1).coerceAtMost(ARCADE_MAX_STAGES), resetScoreAndLives = false)
                                        else loadStage(stage, resetScoreAndLives = true)
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFD54F), contentColor = Color(0xFF060914)),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.fillMaxWidth().height(46.dp)
                                ) { Text(if (status == "STAGE_CLEAR") (if (isEn) "Next Stage (${stage + 1})" else "לשלב הבא (${stage + 1})") else (if (isEn) "Play Again" else "שחק שוב"), fontWeight = FontWeight.Black) }
                            }
                        }
                    }
                }

                // Bottom Control Bar: 4 Directional Buttons + Active Phase Dash Button!
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val btnMod = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.11f))
                            .border(1.2.dp, biome.wallHighlight.copy(alpha = 0.55f), CircleShape)

                        Box(modifier = btnMod.clickable { steer(-1, 0); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ChevronLeft, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Box(modifier = btnMod.clickable { steer(0, -1); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.KeyboardArrowUp, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }

                        // Center Phase Dash Tactical Button
                        val dashReady = dashEnergy >= 0.99f
                        Box(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (dashReady) Brush.horizontalGradient(listOf(Color(0xFF38E8FF), Color(0xFFFFD54F))) else Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.10f), Color.White.copy(alpha = 0.10f))))
                                .border(1.2.dp, if (dashReady) Color.White else Color.White.copy(alpha = 0.25f), RoundedCornerShape(50))
                                .clickable(enabled = dashReady) { triggerPhaseDash() }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.Bolt, null, tint = if (dashReady) Color(0xFF041016) else Color(0xFF38E8FF), modifier = Modifier.size(18.dp))
                                Text(
                                    text = if (dashReady) (if (isEn) "DASH" else "טורבו") else "${(dashEnergy * 100).roundToInt()}%",
                                    color = if (dashReady) Color(0xFF041016) else Color.White,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }

                        Box(modifier = btnMod.clickable { steer(0, 1); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ExpandMore, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Box(modifier = btnMod.clickable { steer(1, 0); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.ChevronRight, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }

            // Interactive Ghost Bestiary & Boss Progression Modal Overlay
            if (showBestiary) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.82f))
                        .clickable { showBestiary = false }
                        .padding(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, Color(0xFFC084FC), RoundedCornerShape(24.dp))
                            .clickable(enabled = false) {},
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1024))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(if (isEn) "GHOST ROSTER & BOSSES ($unlockedCount/10)" else "ספר הרוחות והבוסים ($unlockedCount/10)", color = Color(0xFFFFD54F), fontSize = 16.sp, fontWeight = FontWeight.Black)
                                IconButton(onClick = { showBestiary = false }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.Close, null, tint = Color.White)
                                }
                            }
                            Text(
                                text = if (isEn) "A colossal Temple Boss appears every 5 stages (5, 10, 15, 20...)!" else "בוס ענק מופיע בכל שלב 5 (שלבים 5, 10, 15, 20...)!",
                                color = Color(0xFF38E8FF),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            PacGhostType.entries.forEach { gt ->
                                val isUnlocked = gt.unlockStage <= stage
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isUnlocked) gt.color.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.04f))
                                        .border(1.dp, if (isUnlocked) gt.color.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                        Box(Modifier.size(11.dp).clip(CircleShape).background(if (isUnlocked) gt.color else Color.Gray))
                                        Column {
                                            Text(
                                                text = if (isUnlocked) gt.label(isEn) else (if (isEn) "??? (Stage ${gt.unlockStage})" else "??? (נפתח בשלב ${gt.unlockStage})"),
                                                color = if (isUnlocked) Color.White else SpotifySubtle,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                            Text(
                                                text = if (isUnlocked) gt.power(isEn) else (if (isEn) "Reach Stage ${gt.unlockStage} to unlock" else "הגע לשלב ${gt.unlockStage} כדי לפתוח"),
                                                color = Color(0xFFBBD6FA),
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (isUnlocked) (if (isEn) "UNLOCKED" else "פתוח") else "LVL ${gt.unlockStage}",
                                        color = if (isUnlocked) Color(0xFF2EE6A6) else Color(0xFFFFD54F),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// GAME 2: REALISTIC PIXEL-TEXTURED 3D NAVAL WARFARE — 5,000 CAMPAIGNS!
// - Real Procedural Pixel Bitmap Textures & BitmapShaders (NavalTextureAtlas):
//     * Seamless 192x192 Normal-Mapped Gerstner Deep Ocean Swell Texture
//     * Seamless 192x192 Counter-Scrolling Sunlit Foam & Caustics Layer
//     * Seamless 128x128 Weathered Riveted Naval Steel Armor Texture
//     * Seamless 128x128 Golden Teak Wood Deck Planking Texture
//     * Seamless 128x128 Non-Skid Carrier Flight-Deck Asphalt Texture
//     * Organic 96x96 Volumetric Smoke Cloud, Plasma Fireball & Frothy
//       Water Splash Plume Sprites (ZERO flat cartoon circles or sticks!)
// - Full 60 FPS Cinematic Animations:
//     * 3.0s Multi-Phase Ship Sinking (chain hull explosions -> dramatic
//       bow-up pitch & roll -> submersion vortex -> rising bubbles -> wreck!)
//     * Dynamic Ocean Blast Illumination Flash on explosions
//     * Animated 3-Stage Frothy Water Plumes & Gravity-Arcing Sea Spray
//     * Rotating 3D Turrets Tracking Targets, Spinning Radars & Helo Rotors
//     * Twin F-18 Fighter Jet Airstrike with Contrails & Carpet Bombing
//     * 4 Live Atmospheres (Daylight, Sunset, Storm Lightning, Night Ops)
// =====================================================================

private enum class WarshipClass { CARRIER, BATTLESHIP, DESTROYER, SUBMARINE, CORVETTE }

private enum class NavalCameraAngle(val tilt: Float, val yawDeg: Float, val labelHe: String, val labelEn: String) {
    ISOMETRIC_3D(0.36f, 16f, "3D זווית", "3D Iso"),
    COMBAT_3D(0.36f, 0f, "3D קרב", "3D Front"),
    TACTICAL_25D(0.22f, -14f, "2.5D צד", "2.5D Side"),
    TOP_RADAR(0.02f, 0f, "מבט על", "Top View");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): NavalCameraAngle = entries[(ordinal + 1) % entries.size]
}

private enum class NavalSeaAtmosphere(
    val labelHe: String,
    val labelEn: String,
    val skyTop: Color,
    val skyMid: Color,
    val skyBot: Color,
    val seaTint: Color,
    val seaDeep: Color,
    val glintColor: Color,
    val sunRimColor: Color,
    val waveAmp: Float
) {
    DAYLIGHT(
        "יום שמשי", "Daylight",
        Color(0xFF041A2B), Color(0xFF03111E), Color(0xFF041724),
        Color(0xFF0D5C87), Color(0xFF021626),
        Color(0xFFE0F2FE), Color(0xFFF8FAFC), 1.0f
    ),
    SUNSET(
        "שקיעה", "Sunset",
        Color(0xFF281020), Color(0xFF170B1C), Color(0xFF0D0816),
        Color(0xFF6B3A4E), Color(0xFF0A1426),
        Color(0xFFFDBA74), Color(0xFFFFEDD5), 1.15f
    ),
    STORM(
        "סערה", "Storm",
        Color(0xFF0B131E), Color(0xFF070C14), Color(0xFF050A12),
        Color(0xFF1C3648), Color(0xFF040C14),
        Color(0xFF94A3B8), Color(0xFFCBD5E1), 1.80f
    ),
    NIGHT_OPS(
        "לילה", "Night Ops",
        Color(0xFF020612), Color(0xFF01040C), Color(0xFF020714),
        Color(0xFF062038), Color(0xFF010812),
        Color(0xFF38BDF8), Color(0xFF7DD3FC), 0.90f
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): NavalSeaAtmosphere = entries[(ordinal + 1) % entries.size]

    companion object {
        fun forStage(stage: Int): NavalSeaAtmosphere = entries[((stage - 1).coerceAtLeast(0) / 2) % entries.size]
    }
}

/**
 * High-Detail Procedural Pixel Texture & Volumetric Sprite Atlas (generated ONCE and cached!).
 * Gives every ocean wave, warship hull, teak deck, carrier asphalt, fireball, smoke cloud,
 * and ocean water splash genuine pixel-level photorealistic texture!
 */
private object NavalTextureAtlas {
    @Volatile var ready: Boolean = false
        private set

    lateinit var oceanDeepBmp: Bitmap
    lateinit var oceanCausticBmp: Bitmap
    lateinit var steelHullBmp: Bitmap
    lateinit var teakDeckBmp: Bitmap
    lateinit var asphaltDeckBmp: Bitmap
    lateinit var fireballSprite: Bitmap
    lateinit var smokeCloudSprite: Bitmap
    lateinit var splashPlumeSprite: Bitmap

    lateinit var oceanDeepShader: BitmapShader
    lateinit var oceanCausticShader: BitmapShader
    lateinit var steelShader: BitmapShader
    lateinit var teakShader: BitmapShader
    lateinit var asphaltShader: BitmapShader

    private fun packArgb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a.coerceIn(0, 255)) shl 24) or ((r.coerceIn(0, 255)) shl 16) or ((g.coerceIn(0, 255)) shl 8) or b.coerceIn(0, 255)

    private fun hash2(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0x7FFF) / 32767f
    }

    private fun valueNoise(x: Float, y: Float, period: Int): Float {
        val ix = kotlin.math.floor(x).toInt()
        val iy = kotlin.math.floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val sx = fx * fx * (3f - 2f * fx); val sy = fy * fy * (3f - 2f * fy)
        val x0 = ((ix % period) + period) % period; val x1 = (x0 + 1) % period
        val y0 = ((iy % period) + period) % period; val y1 = (y0 + 1) % period
        val n00 = hash2(x0, y0); val n10 = hash2(x1, y0)
        val n01 = hash2(x0, y1); val n11 = hash2(x1, y1)
        val nx0 = n00 + (n10 - n00) * sx
        val nx1 = n01 + (n11 - n01) * sx
        return nx0 + (nx1 - nx0) * sy
    }

    fun ensureBuilt() {
        if (ready) return
        synchronized(this) {
            if (ready) return
            oceanDeepBmp = buildOceanDeepTexture(192)
            oceanCausticBmp = buildOceanCausticTexture(192)
            steelHullBmp = buildWeatheredSteelTexture(128)
            teakDeckBmp = buildTeakPlankTexture(128)
            asphaltDeckBmp = buildCarrierAsphaltTexture(128)
            fireballSprite = buildVolumetricFireballSprite(96)
            smokeCloudSprite = buildVolumetricSmokeSprite(96)
            splashPlumeSprite = buildFrothySplashSprite(96)

            oceanDeepShader = BitmapShader(oceanDeepBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            oceanCausticShader = BitmapShader(oceanCausticBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            steelShader = BitmapShader(steelHullBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            teakShader = BitmapShader(teakDeckBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            asphaltShader = BitmapShader(asphaltDeckBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            ready = true
        }
    }

    // Seamless periodic multi-octave Gerstner normal-mapped deep ocean waves!
    private fun buildOceanDeepTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val heights = FloatArray(sz * sz)
        val twoPi = (2.0 * PI).toFloat()
        for (y in 0 until sz) {
            val fy = y.toFloat() / sz
            for (x in 0 until sz) {
                val fx = x.toFloat() / sz
                // 5 periodic Gerstner swells + fine capillary ripples
                val w1 = sin(twoPi * (fx * 2f + fy * 1f)) * 0.36f
                val w2 = sin(twoPi * (fx * 3f - fy * 2f) + 1.1f) * 0.24f
                val w3 = sin(twoPi * (-fx * 1f + fy * 4f) + 2.3f) * 0.18f
                val w4 = sin(twoPi * (fx * 5f + fy * 5f) + 0.7f) * 0.11f
                val n = valueNoise(fx * 12f, fy * 12f, 12) * 0.28f + valueNoise(fx * 24f, fy * 24f, 24) * 0.14f
                heights[y * sz + x] = w1 + w2 + w3 + w4 + n
            }
        }
        // Compute realistic surface normal & directional sun lighting + Phong ocean sparkle!
        val lx = -0.45f; val ly = -0.55f; val lz = 0.70f
        for (y in 0 until sz) {
            val yU = (y - 1 + sz) % sz; val yD = (y + 1) % sz
            for (x in 0 until sz) {
                val xL = (x - 1 + sz) % sz; val xR = (x + 1) % sz
                val dx = (heights[y * sz + xR] - heights[y * sz + xL]) * 2.8f
                val dy = (heights[yD * sz + x] - heights[yU * sz + x]) * 2.8f
                val invLen = 1f / kotlin.math.sqrt(dx * dx + dy * dy + 1f)
                val nx = -dx * invLen; val ny = -dy * invLen; val nz = invLen
                val diff = (nx * lx + ny * ly + nz * lz).coerceIn(0f, 1f)
                val spec = diff.pow(16f)
                val crest = ((heights[y * sz + x] + 0.5f) * 0.45f).coerceIn(0f, 1f)

                val r = (8f + diff * 28f + crest * 16f + spec * 175f).roundToInt()
                val g = (38f + diff * 68f + crest * 34f + spec * 200f).roundToInt()
                val b = (68f + diff * 92f + crest * 40f + spec * 215f).roundToInt()
                px[y * sz + x] = packArgb(255, r, g, b)
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    // Translucent counter-scrolling sunlit wave-crest foam & shimmering caustics!
    private fun buildOceanCausticTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val twoPi = (2.0 * PI).toFloat()
        for (y in 0 until sz) {
            val fy = y.toFloat() / sz
            for (x in 0 until sz) {
                val fx = x.toFloat() / sz
                val ridge1 = abs(sin(twoPi * (fx * 3f + fy * 2f) + valueNoise(fx * 8f, fy * 8f, 8) * 2.4f))
                val ridge2 = abs(sin(twoPi * (fx * 2f - fy * 4f) + valueNoise(fx * 10f, fy * 10f, 10) * 2.2f))
                val caustic = ((1f - ridge1).pow(4.5f) + (1f - ridge2).pow(5.0f)).coerceIn(0f, 1f)
                val foamSpot = valueNoise(fx * 18f, fy * 18f, 18)
                val alpha = ((caustic * 105f) + if (caustic > 0.55f && foamSpot > 0.62f) 65f else 0f).roundToInt().coerceIn(0, 175)
                px[y * sz + x] = packArgb(alpha, 198, 238, 255)
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    // Weathered riveted naval battleship steel plates with brushed metallic grain!
    private fun buildWeatheredSteelTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        for (y in 0 until sz) for (x in 0 until sz) {
            val grain = valueNoise(x * 0.35f, y * 0.08f, 32) * 22f + hash2(x, y) * 10f
            val weather = valueNoise(x * 0.09f, y * 0.09f, 12) * 26f
            val plateY = y % 32
            val plateX = (x + (y / 32) * 24) % 48
            val isSeam = (plateY == 0 || plateX == 0)
            val isHighlight = (plateY == 1 || plateX == 1)
            val isRivet = ((plateY == 4 || plateY == 28) && (plateX % 8 == 4))
            var base = 132f + grain + weather - 24f
            if (isSeam) base -= 48f
            else if (isHighlight) base += 24f
            else if (isRivet) base -= 28f
            val r = (base * 0.90f).roundToInt()
            val g = (base * 0.96f).roundToInt()
            val b = (base * 1.04f).roundToInt()
            px[y * sz + x] = packArgb(255, r, g, b)
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    // Golden-brown Battleship teak wood deck planks with wood grain & black caulking!
    private fun buildTeakPlankTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        for (y in 0 until sz) {
            val plankIdx = y / 10
            val plankLocalY = y % 10
            val plankTone = (hash2(plankIdx, 7) - 0.5f) * 28f
            for (x in 0 until sz) {
                val buttX = (x + plankIdx * 37) % 64
                val isCaulk = (plankLocalY == 0 || buttX == 0)
                val woodGrain = sin(x * 0.14f + valueNoise(x * 0.10f, y * 0.45f, 16) * 4.5f) * 10f
                if (isCaulk) {
                    px[y * sz + x] = packArgb(255, 58, 39, 22)
                } else {
                    val r = (198f + plankTone + woodGrain).roundToInt()
                    val g = (154f + plankTone * 0.85f + woodGrain * 0.8f).roundToInt()
                    val b = (102f + plankTone * 0.65f + woodGrain * 0.6f).roundToInt()
                    px[y * sz + x] = packArgb(255, r, g, b)
                }
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    // Non-skid aircraft carrier flight deck speckled dark asphalt!
    private fun buildCarrierAsphaltTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        for (y in 0 until sz) for (x in 0 until sz) {
            val speckle = hash2(x, y) * 34f
            val patch = valueNoise(x * 0.08f, y * 0.08f, 10) * 24f
            val tireSkid = if (y in 44..84) (valueNoise(x * 0.04f, y * 0.30f, 16) * -18f) else 0f
            val v = (52f + speckle + patch + tireSkid).roundToInt()
            px[y * sz + x] = packArgb(255, v, v + 4, v + 9)
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    // Organic turbulent multi-lobe volumetric explosion fireball sprite!
    private fun buildVolumetricFireballSprite(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val half = sz * 0.5f
        for (y in 0 until sz) for (x in 0 until sz) {
            val dx = (x - half) / half; val dy = (y - half) / half
            val dist = hypot(dx, dy)
            val turb = valueNoise(x * 0.14f, y * 0.14f, 16) * 0.34f + valueNoise(x * 0.28f, y * 0.28f, 24) * 0.16f
            val d = (dist - turb * 0.55f).coerceAtLeast(0f)
            if (d >= 0.96f) { px[y * sz + x] = 0; continue }
            val heat = (1f - d / 0.96f).coerceIn(0f, 1f)
            val alpha = (heat.pow(1.25f) * 255f).roundToInt()
            val (r, g, b) = when {
                heat > 0.72f -> Triple(255, (235 + (heat - 0.72f) * 70f).roundToInt(), (165 + (heat - 0.72f) * 300f).roundToInt())
                heat > 0.42f -> Triple(255, (110 + (heat - 0.42f) / 0.30f * 125f).roundToInt(), (20 + (heat - 0.42f) / 0.30f * 120f).roundToInt())
                else -> Triple((150 + heat / 0.42f * 105f).roundToInt(), (25 + heat / 0.42f * 80f).roundToInt(), 10)
            }
            px[y * sz + x] = packArgb(alpha, r, g, b)
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    // Soft-feathered billowy 3D dark battle-smoke cloud sprite!
    private fun buildVolumetricSmokeSprite(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val half = sz * 0.5f
        for (y in 0 until sz) for (x in 0 until sz) {
            val dx = (x - half) / half; val dy = (y - half) / half
            val dist = hypot(dx, dy)
            val puff = valueNoise(x * 0.11f, y * 0.11f, 12) * 0.38f + valueNoise(x * 0.24f, y * 0.24f, 24) * 0.18f
            val d = (dist - puff * 0.45f).coerceAtLeast(0f)
            if (d >= 0.95f) { px[y * sz + x] = 0; continue }
            val density = (1f - d / 0.95f).pow(1.55f)
            val sunLit = ((-dx * 0.45f - dy * 0.65f + 0.55f).coerceIn(0f, 1f)) * 42f
            val shade = (26f + sunLit + puff * 28f).roundToInt()
            px[y * sz + x] = packArgb((density * 215f).roundToInt(), shade, shade + 4, shade + 10)
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    // Frothy organic water-droplet splash plume sprite (replaces neon cylinder!)
    private fun buildFrothySplashSprite(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val half = sz * 0.5f
        for (y in 0 until sz) for (x in 0 until sz) {
            val dx = (x - half) / half; val dy = (y - half) / half
            val dist = hypot(dx * 1.15f, dy)
            val spray = valueNoise(x * 0.18f, y * 0.18f, 16) * 0.42f + hash2(x / 2, y / 2) * 0.22f
            val d = (dist - spray * 0.50f).coerceAtLeast(0f)
            if (d >= 0.95f) { px[y * sz + x] = 0; continue }
            val dens = (1f - d / 0.95f).pow(1.45f)
            val froth = (spray * 60f).roundToInt()
            px[y * sz + x] = packArgb((dens * 235f).roundToInt(), 205 + froth, 236 + froth / 2, 255)
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }
}

private data class NavalShip(
    val id: Int,
    val shipClass: WarshipClass,
    val nameHe: String,
    val nameEn: String,
    val length: Int,
    val cells: List<Pair<Int, Int>>,
    val horizontal: Boolean
)

private class IncomingMissile3D(
    val startGx: Float,
    val startGy: Float,
    val targetGx: Float,
    val targetGy: Float,
    val targetC: Int,
    val targetR: Int,
    val peakZ: Float,
    val isEnemyShell: Boolean,
    val isSalvo: Boolean,
    var progress: Float = 0f
)

private class FighterJetSquadron3D(
    val rowIndex: Int,
    val pendingCols: MutableList<Int>,
    var progress: Float = 0f
)

private class WaterGeyser3D(
    val gx: Float,
    val gy: Float,
    var progress: Float = 0f,
    val maxHeightZ: Float = 1.65f
)

private class ExplosionBurst3D(
    val gx: Float,
    val gy: Float,
    val gz: Float,
    val scale: Float,
    var progress: Float = 0f
)

private class SmokePuff3D(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var sizePx: Float,
    var rotationDeg: Float,
    val rotSpeed: Float,
    var life: Float = 1f,
    val isFireGlow: Boolean = false
)

private class SonarPulse3D(
    val centerGx: Float,
    val centerGy: Float,
    var progress: Float = 0f
)

private class CombatCallout3D(
    val gx: Float,
    val gy: Float,
    val text: String,
    val color: Color,
    var progress: Float = 0f
)

private class StormRainDrop(
    var xNorm: Float,
    var yNorm: Float,
    val speed: Float,
    val lenPx: Float
)

private object Battleship3DProjection {
    fun project(
        gx: Float,
        gy: Float,
        gz: Float,
        n: Int,
        boardW: Float,
        boardH: Float,
        tilt: Float,
        yawRad: Float
    ): Offset {
        val nf = n.coerceAtLeast(1).toFloat()
        val u0 = (gx / nf) - 0.5f
        val v0 = (gy / nf) - 0.5f
        val cY = cos(yawRad); val sY = sin(yawRad)
        val u = u0 * cY - v0 * sY
        val v = u0 * sY + v0 * cY

        val persp = (1.0f + v * tilt).coerceAtLeast(0.35f)
        val cx = boardW * 0.50f
        val cy = boardH * (0.54f + tilt * 0.08f)
        val yawShrink = 1.0f - 0.16f * abs(sin(2.0f * yawRad))
        val scaleX = boardW * (0.86f - tilt * 0.14f) * yawShrink
        val scaleY = boardH * (0.76f - tilt * 0.28f) * yawShrink

        val sx = cx + u * scaleX * persp
        val sy = cy + v * scaleY * (1.0f - 0.10f * v) - gz * (boardH * (0.045f + tilt * 0.125f)) * persp
        return Offset(sx, sy)
    }

    fun unprojectToGrid(
        sx: Float,
        sy: Float,
        n: Int,
        boardW: Float,
        boardH: Float,
        tilt: Float,
        yawRad: Float
    ): Pair<Float, Float> {
        val cx = boardW * 0.50f
        val cy = boardH * (0.54f + tilt * 0.08f)
        val yawShrink = 1.0f - 0.16f * abs(sin(2.0f * yawRad))
        val scaleX = (boardW * (0.86f - tilt * 0.14f) * yawShrink).coerceAtLeast(1f)
        val scaleY = (boardH * (0.76f - tilt * 0.28f) * yawShrink).coerceAtLeast(1f)

        val yNorm = (sy - cy) / scaleY
        var v = yNorm
        repeat(6) {
            val f = v - 0.10f * v * v - yNorm
            val df = (1.0f - 0.20f * v).coerceAtLeast(0.20f)
            v -= f / df
        }
        val persp = (1.0f + v * tilt).coerceAtLeast(0.35f)
        val u = (sx - cx) / (scaleX * persp)

        val cY = cos(-yawRad); val sY = sin(-yawRad)
        val u0 = u * cY - v * sY
        val v0 = u * sY + v * cY
        val nf = n.toFloat()
        return ((u0 + 0.5f) * nf) to ((v0 + 0.5f) * nf)
    }
}

private object BattleshipGenerator {
    fun gridSizeForStage(stage: Int): Int = when {
        stage <= 4 -> 7
        stage <= 14 -> 8
        else -> 9
    }

    private data class Spec(val cls: WarshipClass, val he: String, val en: String, val len: Int)

    private fun fleetSpecForStage(stage: Int): List<Spec> = when {
        stage <= 4 -> listOf(
            Spec(WarshipClass.DESTROYER, "משחתת", "Destroyer", 4),
            Spec(WarshipClass.SUBMARINE, "צוללת", "Submarine", 3),
            Spec(WarshipClass.CORVETTE, "ספינת טילים", "Corvette", 2),
            Spec(WarshipClass.CORVETTE, "ספינת סיור", "Patrol Boat", 2)
        )
        stage <= 14 -> listOf(
            Spec(WarshipClass.CARRIER, "נושאת מטוסים", "Carrier", 4),
            Spec(WarshipClass.DESTROYER, "משחתת", "Destroyer", 3),
            Spec(WarshipClass.SUBMARINE, "צוללת", "Submarine", 3),
            Spec(WarshipClass.CORVETTE, "ספינת טילים", "Corvette", 2),
            Spec(WarshipClass.CORVETTE, "ספינת סיור", "Patrol Boat", 2)
        )
        else -> listOf(
            Spec(WarshipClass.CARRIER, "נושאת מטוסים", "Carrier", 5),
            Spec(WarshipClass.BATTLESHIP, "אוניית קרב", "Battleship", 4),
            Spec(WarshipClass.DESTROYER, "משחתת", "Destroyer", 3),
            Spec(WarshipClass.SUBMARINE, "צוללת", "Submarine", 3),
            Spec(WarshipClass.CORVETTE, "ספינת טילים", "Corvette", 2)
        )
    }

    fun placeFleet(stage: Int, seed: Long): List<NavalShip> {
        val gridSize = gridSizeForStage(stage)
        val specs = fleetSpecForStage(stage)
        val rng = Random(seed)

        for (restart in 0 until 20) {
            val occupied = Array(gridSize) { BooleanArray(gridSize) }
            val ships = mutableListOf<NavalShip>()
            var allPlaced = true

            for ((idx, spec) in specs.withIndex()) {
                var placed = false
                for (attempt in 0 until 180) {
                    val horiz = rng.nextBoolean()
                    val c0 = rng.nextInt(if (horiz) gridSize - spec.len + 1 else gridSize)
                    val r0 = rng.nextInt(if (horiz) gridSize else gridSize - spec.len + 1)
                    val cells = List(spec.len) { k -> if (horiz) (c0 + k) to r0 else c0 to (r0 + k) }
                    var ok = true
                    for ((c, r) in cells) {
                        for (dr in -1..1) for (dc in -1..1) {
                            val nr = r + dr; val nc = c + dc
                            if (nr in 0 until gridSize && nc in 0 until gridSize && occupied[nr][nc]) { ok = false; break }
                        }
                        if (!ok) break
                    }
                    if (ok) {
                        for ((c, r) in cells) occupied[r][c] = true
                        ships.add(NavalShip(idx, spec.cls, spec.he, spec.en, spec.len, cells, horiz))
                        placed = true
                        break
                    }
                }
                if (!placed) { allPlaced = false; break }
            }
            if (allPlaced) return ships
        }
        val fallback = mutableListOf<NavalShip>()
        specs.forEachIndexed { idx, spec ->
            val r = (idx * 2).coerceAtMost(gridSize - 1)
            fallback.add(NavalShip(idx, spec.cls, spec.he, spec.en, spec.len, List(spec.len) { k -> k to r }, true))
        }
        return fallback
    }

    fun tryRotateShip(ships: List<NavalShip>, shipId: Int, gridSize: Int): List<NavalShip>? {
        val target = ships.firstOrNull { it.id == shipId } ?: return null
        val others = ships.filter { it.id != shipId }
        val occupied = Array(gridSize) { BooleanArray(gridSize) }
        for (s in others) for ((c, r) in s.cells) occupied[r][c] = true

        val newHoriz = !target.horizontal
        val anchorC = target.cells.first().first
        val anchorR = target.cells.first().second
        val offsets = listOf(0 to 0, -1 to 0, 0 to -1, 1 to 0, 0 to 1, -2 to 0, 0 to -2)
        for ((oc, or) in offsets) {
            val c0 = (anchorC + oc).coerceIn(0, if (newHoriz) gridSize - target.length else gridSize - 1)
            val r0 = (anchorR + or).coerceIn(0, if (newHoriz) gridSize - 1 else gridSize - target.length)
            val newCells = List(target.length) { k -> if (newHoriz) (c0 + k) to r0 else c0 to (r0 + k) }
            var ok = true
            for ((c, r) in newCells) {
                for (dr in -1..1) for (dc in -1..1) {
                    val nr = r + dr; val nc = c + dc
                    if (nr in 0 until gridSize && nc in 0 until gridSize && occupied[nr][nc]) { ok = false; break }
                }
                if (!ok) break
            }
            if (ok) return ships.map { if (it.id == shipId) it.copy(cells = newCells, horizontal = newHoriz) else it }
        }
        return null
    }
}

private fun DrawScope.drawTextured3DPrism(
    polyGrid: List<Pair<Float, Float>>,
    z0: Float,
    z1: Float,
    n: Int,
    tilt: Float,
    yawRad: Float,
    topShader: BitmapShader?,
    topFallbackColor: Color,
    sunWallColor: Color,
    shadeWallColor: Color,
    rimColor: Color,
    charredDarkenAlpha: Float = 0f,
    rimWidthPx: Float = 1.4f,
    texPaint: Paint
) {
    if (polyGrid.size < 3) return
    val w = size.width; val h = size.height
    val botPts = polyGrid.map { (gx, gy) -> Battleship3DProjection.project(gx, gy, z0, n, w, h, tilt, yawRad) }
    val topPts = polyGrid.map { (gx, gy) -> Battleship3DProjection.project(gx, gy, z1, n, w, h, tilt, yawRad) }

    val count = polyGrid.size
    for (i in 0 until count) {
        val j = (i + 1) % count
        val b0 = botPts[i]; val b1 = botPts[j]; val t1 = topPts[j]; val t0 = topPts[i]
        val cross = (b1.x - b0.x) * (t0.y - b0.y) - (b1.y - b0.y) * (t0.x - b0.x)
        if (cross > 0.1f) {
            val wallPath = Path().apply { moveTo(b0.x, b0.y); lineTo(b1.x, b1.y); lineTo(t1.x, t1.y); lineTo(t0.x, t0.y); close() }
            val wallCol = if ((b1.x - b0.x) >= 0f) shadeWallColor else sunWallColor
            drawPath(wallPath, wallCol)
            drawPath(wallPath, Color.Black.copy(alpha = 0.30f), style = Stroke(width = 0.9f))
        }
    }

    // Draw REAL Pixel-Textured Top Deck Cap using Android BitmapShader!
    val nativePath = AndroidPath().apply {
        moveTo(topPts[0].x, topPts[0].y)
        for (i in 1 until count) lineTo(topPts[i].x, topPts[i].y)
        close()
    }
    if (topShader != null) {
        texPaint.shader = topShader
        texPaint.alpha = 255
        drawContext.canvas.nativeCanvas.drawPath(nativePath, texPaint)
        texPaint.shader = null
    } else {
        texPaint.color = topFallbackColor.toArgb()
        texPaint.alpha = 255
        drawContext.canvas.nativeCanvas.drawPath(nativePath, texPaint)
    }

    // Optional charred burn overlay when sinking/sunk + directional rim specular!
    val composeTop = Path().apply {
        moveTo(topPts[0].x, topPts[0].y)
        for (i in 1 until count) lineTo(topPts[i].x, topPts[i].y)
        close()
    }
    if (charredDarkenAlpha > 0.01f) {
        drawPath(composeTop, Color(0xFF1A0D0D).copy(alpha = charredDarkenAlpha.coerceIn(0f, 0.78f)))
    }
    drawPath(composeTop, rimColor, style = Stroke(width = rimWidthPx))
}

private fun DrawScope.draw3DTexturedWarship(
    ship: NavalShip,
    n: Int,
    tilt: Float,
    yawRad: Float,
    sunk: Boolean,
    sinkAnimProgress: Float, // 0f = floating, 0f..1f = dramatic animated sinking!
    atmosphere: NavalSeaAtmosphere,
    lightningFlash: Float,
    timeSec: Float,
    texPaint: Paint
) {
    val w = size.width; val h = size.height
    val minC = ship.cells.minOf { it.first }.toFloat()
    val minR = ship.cells.minOf { it.second }.toFloat()
    val cx = minC + (if (ship.horizontal) ship.length * 0.5f else 0.5f)
    val cy = minR + (if (ship.horizontal) 0.5f else ship.length * 0.5f)
    val halfL = ship.length * 0.46f
    val halfW = if (ship.shipClass == WarshipClass.CARRIER) 0.40f else 0.32f

    // Dramatic 3D Sinking Physics: bow pitches skyward as stern floods, rolls sideways, then submerges!
    val sp = if (sunk) sinkAnimProgress.coerceIn(0f, 1f) else 0f
    val sinkZOffset = -0.15f * sp
    val bobZ = if (sunk) sin(timeSec * 3.5f) * 0.010f * (1f - sp) else sin(timeSec * 2.8f + ship.id * 1.3f) * 0.015f * atmosphere.waveAmp
    val pitchBias = if (sunk) (sin(sp * PI).toFloat() * 0.14f + sp * 0.06f) else sin(timeSec * 2.1f + ship.id) * 0.009f * atmosphere.waveAmp
    val rollSquash = 1.0f - (if (sunk) sp * 0.18f else 0f)

    fun shipPt(u: Float, v: Float): Pair<Float, Float> {
        val rv = v * rollSquash
        return if (ship.horizontal) (cx + u) to (cy + rv) else (cx - rv) to (cy + u)
    }

    fun shipZ(u: Float, baseZ: Float): Float {
        val pitchFactor = (-u / halfL.coerceAtLeast(0.5f)) * pitchBias
        return (baseZ + sinkZOffset + bobZ + pitchFactor).coerceAtLeast(-0.14f)
    }

    fun projShip(u: Float, v: Float, z: Float): Offset {
        val (gx, gy) = shipPt(u, v)
        return Battleship3DProjection.project(gx, gy, shipZ(u, z), n, w, h, tilt, yawRad)
    }

    // 1. Kelvin V-Wake & Churning Propeller Wash OR Animated Sinking Foam Vortex & Oil Sheen!
    if (!sunk) {
        val wakePulse = 1.0f + 0.14f * sin(timeSec * 4.5f + ship.id)
        val bowTip = projShip(-halfL - 0.14f, 0f, 0.005f)
        val portWake = projShip(halfL + 0.28f, -halfW * 1.52f * wakePulse, 0.005f)
        val stbdWake = projShip(halfL + 0.28f, halfW * 1.52f * wakePulse, 0.005f)
        val sternCenter = projShip(halfL, 0f, 0.005f)
        val sternTrailEnd = projShip(halfL + 0.68f, 0f, 0.005f)

        val vWake = Path().apply {
            moveTo(bowTip.x, bowTip.y); lineTo(portWake.x, portWake.y); lineTo(sternCenter.x, sternCenter.y); lineTo(stbdWake.x, stbdWake.y); close()
        }
        drawPath(vWake, Color(0xFFE0F2FE).copy(alpha = 0.22f))
        drawLine(Color.White.copy(alpha = 0.40f), bowTip, portWake, 1.5.dp.toPx(), StrokeCap.Round)
        drawLine(Color.White.copy(alpha = 0.40f), bowTip, stbdWake, 1.5.dp.toPx(), StrokeCap.Round)
        drawLine(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.54f), Color.Transparent), sternCenter, sternTrailEnd), sternCenter, sternTrailEnd, (size.width / n) * 0.24f, StrokeCap.Round)

        // Night Ops Sweeping 3D Deck Searchlight Cone!
        if (atmosphere == NavalSeaAtmosphere.NIGHT_OPS) {
            val slOrigin = projShip(-halfL * 0.2f, 0f, 0.24f)
            val swAngle = sin(timeSec * 1.5f + ship.id * 2.1f) * 0.9f
            val slFar1 = projShip(-halfL - 1.4f, swAngle - 0.55f, 0.01f)
            val slFar2 = projShip(-halfL - 1.4f, swAngle + 0.55f, 0.01f)
            val beam = Path().apply { moveTo(slOrigin.x, slOrigin.y); lineTo(slFar1.x, slFar1.y); lineTo(slFar2.x, slFar2.y); close() }
            drawPath(beam, Brush.radialGradient(listOf(Color(0x88FEF08A), Color(0x22BAE6FD), Color.Transparent), slOrigin, (size.width / n) * 2.4f))
        }
    } else {
        val slickCenter = projShip(0f, 0f, 0.004f)
        val slickRx = (size.width / n) * ship.length * (0.42f + sp * 0.14f)
        val slickRy = slickRx * (1.0f - tilt * 0.55f) * 0.65f
        // Active churning white foam vortex while ship is sinking!
        if (sp < 0.95f) {
            val boilAlpha = (1f - sp) * 0.62f
            drawOval(Color(0xFFE0F2FE).copy(alpha = boilAlpha), Offset(slickCenter.x - slickRx * 0.85f, slickCenter.y - slickRy * 0.85f), Size(slickRx * 1.7f, slickRy * 1.7f), style = Stroke(3.2.dp.toPx()))
            for (bub in 0..7) {
                val a = (bub * PI / 4.0 + timeSec * 2.4).toFloat()
                val bx = slickCenter.x + cos(a) * slickRx * (0.35f + 0.4f * sp)
                val by = slickCenter.y + sin(a) * slickRy * (0.35f + 0.4f * sp)
                drawCircle(Color.White.copy(alpha = boilAlpha), 3.dp.toPx(), Offset(bx, by))
            }
        }
        drawOval(Brush.radialGradient(listOf(Color(0x661E1B4B), Color(0x380F766E), Color.Transparent), slickCenter, slickRx), Offset(slickCenter.x - slickRx, slickCenter.y - slickRy), Size(slickRx * 2f, slickRy * 2f))
        // Drifting wreckage planks & orange lifeboat
        for (dIdx in 0..3) {
            val du = (dIdx - 1.5f) * halfL * 0.42f + sin(timeSec * 1.4f + dIdx) * 0.09f
            val dv = (if (dIdx % 2 == 0) 1f else -1f) * (halfW + 0.12f + sp * 0.08f)
            val dp1 = projShip(du - 0.07f, dv, 0.01f); val dp2 = projShip(du + 0.07f, dv + 0.03f, 0.01f)
            drawLine(if (dIdx == 0) Color(0xFFFF6D00) else Color(0xFF94A3B8), dp1, dp2, if (dIdx == 0) 3.2.dp.toPx() else 2.dp.toPx(), StrokeCap.Round)
        }
    }

    // 2. Hull Silhouette & Underwater Shadow
    val hullPolyLocal: List<Pair<Float, Float>> = when (ship.shipClass) {
        WarshipClass.CARRIER -> listOf(
            -halfL to -halfW * 0.65f, -halfL * 0.72f to -halfW * 0.96f, halfL * 0.85f to -halfW * 0.92f,
            halfL to -halfW * 0.62f, halfL to halfW * 0.62f, halfL * 0.85f to halfW * 0.92f,
            -halfL * 0.68f to halfW * 0.98f, -halfL to halfW * 0.65f
        )
        WarshipClass.SUBMARINE -> listOf(
            -halfL to 0f, -halfL * 0.72f to -halfW * 0.78f, -halfL * 0.15f to -halfW * 0.88f,
            halfL * 0.55f to -halfW * 0.62f, halfL to 0f, halfL * 0.55f to halfW * 0.62f,
            -halfL * 0.15f to halfW * 0.88f, -halfL * 0.72f to halfW * 0.78f
        )
        else -> listOf(
            -halfL to 0f, -halfL * 0.65f to -halfW * 0.82f, -halfL * 0.15f to -halfW * 0.96f,
            halfL * 0.86f to -halfW * 0.88f, halfL to -halfW * 0.55f, halfL to halfW * 0.55f,
            halfL * 0.86f to halfW * 0.88f, -halfL * 0.15f to halfW * 0.96f, -halfL * 0.65f to halfW * 0.82f
        )
    }
    val hullPolyGrid = hullPolyLocal.map { (u, v) -> shipPt(u, v) }

    val shadowPts = hullPolyLocal.map { (u, v) -> projShip(u + 0.08f, v + 0.12f, 0.0f) }
    val shadowPath = Path().apply { moveTo(shadowPts[0].x, shadowPts[0].y); for (i in 1 until shadowPts.size) lineTo(shadowPts[i].x, shadowPts[i].y); close() }
    drawPath(shadowPath, Color.Black.copy(alpha = 0.56f))

    // 3. Lower Red-Oxide Anti-Fouling Waterline Hull Tier (realistic dark maritime burgundy, not neon!)
    val waterlineTopZ = shipZ(0f, 0.055f)
    if (waterlineTopZ > 0.005f) {
        drawTextured3DPrism(
            hullPolyGrid, 0.0f, waterlineTopZ, n, tilt, yawRad,
            topShader = null, topFallbackColor = Color(0xFF5A1818),
            sunWallColor = Color(0xFF7A2222), shadeWallColor = Color(0xFF451212),
            rimColor = Color(0xFF992B2B).copy(alpha = 0.40f), charredDarkenAlpha = sp * 0.6f, rimWidthPx = 1f, texPaint = texPaint
        )
    }

    // 4. Main Armored Steel / Teak / Carrier Asphalt 3D Hull Extrusion with REAL BitmapShader!
    val deckZ = when (ship.shipClass) {
        WarshipClass.CARRIER -> 0.25f
        WarshipClass.BATTLESHIP -> 0.22f
        WarshipClass.DESTROYER -> 0.20f
        WarshipClass.SUBMARINE -> 0.17f
        WarshipClass.CORVETTE -> 0.18f
    }
    val deckTopZ = shipZ(0f, deckZ)
    val rimLight = if (sunk) Color(0xFFFF5252).copy(alpha = 0.45f + 0.30f * (1f - sp))
    else lerp(atmosphere.sunRimColor, Color.White, lightningFlash.coerceIn(0f, 1f)).copy(alpha = 0.82f)

    val deckShader = if (NavalTextureAtlas.ready) {
        when (ship.shipClass) {
            WarshipClass.CARRIER -> NavalTextureAtlas.asphaltShader
            WarshipClass.BATTLESHIP -> NavalTextureAtlas.teakShader
            else -> NavalTextureAtlas.steelShader
        }
    } else null

    val charredAlpha = if (sunk) (0.28f + sp * 0.42f) else 0f
    drawTextured3DPrism(
        hullPolyGrid, waterlineTopZ.coerceAtLeast(0f), deckTopZ, n, tilt, yawRad,
        topShader = deckShader,
        topFallbackColor = Color(0xFF64748B),
        sunWallColor = if (sunk) Color(0xFF332224) else lerp(Color(0xFF8B9BA8), atmosphere.sunRimColor, 0.22f + lightningFlash * 0.4f),
        shadeWallColor = if (sunk) Color(0xFF1C1214) else Color(0xFF3A4956),
        rimColor = rimLight,
        charredDarkenAlpha = charredAlpha,
        rimWidthPx = 1.4.dp.toPx(),
        texPaint = texPaint
    )

    val steelSh = if (NavalTextureAtlas.ready) NavalTextureAtlas.steelShader else null

    // 5. Class-Specific 3D Superstructures & Animated Naval Equipment!
    when (ship.shipClass) {
        WarshipClass.CARRIER -> {
            drawLine(Color(0xFFFACC15).copy(alpha = 0.86f), projShip(-halfL * 0.84f, -halfW * 0.68f, deckZ + 0.003f), projShip(halfL * 0.86f, -halfW * 0.42f, deckZ + 0.003f), 1.5.dp.toPx())
            drawLine(Color(0xFFFACC15).copy(alpha = 0.86f), projShip(-halfL * 0.78f, halfW * 0.34f, deckZ + 0.003f), projShip(halfL * 0.88f, halfW * 0.58f, deckZ + 0.003f), 1.5.dp.toPx())
            for (d in 0..6) {
                val f0 = d / 7f; val f1 = (d + 0.48f) / 7f
                drawLine(Color.White.copy(alpha = 0.88f), projShip(-halfL * 0.76f + halfL * 1.56f * f0, -halfW * 0.16f + halfW * 0.24f * f0, deckZ + 0.004f), projShip(-halfL * 0.76f + halfL * 1.56f * f1, -halfW * 0.16f + halfW * 0.24f * f1, deckZ + 0.004f), 1.8.dp.toPx())
            }
            for (aw in 0..3) {
                val au = halfL * (0.36f + aw * 0.12f)
                drawLine(Color(0xFFCBD5E1), projShip(au, -halfW * 0.45f, deckZ + 0.004f), projShip(au, halfW * 0.48f, deckZ + 0.004f), 1.2.dp.toPx())
            }
            val islandBase = listOf(shipPt(halfL * 0.04f, halfW * 0.48f), shipPt(halfL * 0.38f, halfW * 0.48f), shipPt(halfL * 0.38f, halfW * 0.86f), shipPt(halfL * 0.04f, halfW * 0.86f))
            drawTextured3DPrism(islandBase, deckTopZ, shipZ(halfL * 0.2f, deckZ + 0.22f), n, tilt, yawRad, steelSh, Color(0xFF94A3B8), Color(0xFF94A3B8), Color(0xFF334155), Color.White.copy(alpha = 0.80f), charredAlpha, 1.2.dp.toPx(), texPaint)
            val bridgeTop = listOf(shipPt(halfL * 0.10f, halfW * 0.54f), shipPt(halfL * 0.30f, halfW * 0.54f), shipPt(halfL * 0.30f, halfW * 0.80f), shipPt(halfL * 0.10f, halfW * 0.80f))
            drawTextured3DPrism(bridgeTop, shipZ(halfL * 0.2f, deckZ + 0.22f), shipZ(halfL * 0.2f, deckZ + 0.35f), n, tilt, yawRad, steelSh, Color(0xFFCBD5E1), Color(0xFFE2E8F0), Color(0xFF475569), Color(0xFF38BDF8), charredAlpha, 1.dp.toPx(), texPaint)
            val radarCenter = projShip(halfL * 0.20f, halfW * 0.67f, deckZ + 0.39f)
            rotate(degrees = (timeSec * 150f) % 360f, pivot = radarCenter) {
                drawLine(Color.White, Offset(radarCenter.x - 7.dp.toPx(), radarCenter.y), Offset(radarCenter.x + 7.dp.toPx(), radarCenter.y), 2.dp.toPx(), StrokeCap.Round)
            }
            if (!sunk) {
                for (win in 0..2) drawCircle(Color(0xFFFEF08A), 1.8.dp.toPx(), projShip(halfL * (0.12f + win * 0.07f), halfW * 0.52f, deckZ + 0.28f))
            }
            for (j in 0..2) {
                val ju = -halfL * (0.58f - j * 0.24f); val jv = -halfW * 0.50f
                val nose = projShip(ju - 0.14f, jv, deckZ + 0.03f); val wingL = projShip(ju + 0.08f, jv - 0.13f, deckZ + 0.025f)
                val tail = projShip(ju + 0.05f, jv, deckZ + 0.04f); val wingR = projShip(ju + 0.08f, jv + 0.13f, deckZ + 0.025f)
                val jetPath = Path().apply { moveTo(nose.x, nose.y); lineTo(wingL.x, wingL.y); lineTo(tail.x, tail.y); lineTo(wingR.x, wingR.y); close() }
                drawPath(jetPath, if (sunk) Color(0xFF475569) else Color(0xFFF8FAFC))
                drawPath(jetPath, Color(0xFF0F172A), style = Stroke(0.9f))
                drawCircle(Color(0xFF38BDF8), 1.8.dp.toPx(), projShip(ju - 0.05f, jv, deckZ + 0.045f))
            }
        }
        WarshipClass.BATTLESHIP -> {
            val cit1 = listOf(shipPt(-halfL * 0.24f, -halfW * 0.56f), shipPt(halfL * 0.34f, -halfW * 0.56f), shipPt(halfL * 0.34f, halfW * 0.56f), shipPt(-halfL * 0.24f, halfW * 0.56f))
            drawTextured3DPrism(cit1, deckTopZ, shipZ(0f, deckZ + 0.16f), n, tilt, yawRad, steelSh, Color(0xFF94A3B8), Color(0xFF94A3B8), Color(0xFF334155), Color.White.copy(alpha = 0.75f), charredAlpha, 1.1.dp.toPx(), texPaint)
            val cit2 = listOf(shipPt(-halfL * 0.12f, -halfW * 0.34f), shipPt(halfL * 0.14f, -halfW * 0.34f), shipPt(halfL * 0.14f, halfW * 0.34f), shipPt(-halfL * 0.12f, halfW * 0.34f))
            drawTextured3DPrism(cit2, shipZ(0f, deckZ + 0.16f), shipZ(0f, deckZ + 0.31f), n, tilt, yawRad, steelSh, Color(0xFFCBD5E1), Color(0xFFE2E8F0), Color(0xFF475569), Color(0xFF38BDF8), charredAlpha, 1.dp.toPx(), texPaint)
            if (!sunk) {
                for (win in -1..1) drawCircle(Color(0xFFFEF08A), 1.7.dp.toPx(), projShip(-halfL * 0.12f, win * halfW * 0.14f, deckZ + 0.25f))
            }
            val turretConfigs = listOf(Triple(-halfL * 0.56f, 0.08f, -1f), Triple(-halfL * 0.36f, 0.14f, -1f), Triple(halfL * 0.58f, 0.08f, 1f))
            val turretSweep = if (sunk) 0f else sin(timeSec * 0.9f + ship.id) * 0.10f
            for ((tu, tBaseZ, dir) in turretConfigs) {
                val tPoly = listOf(shipPt(tu - 0.12f, -halfW * 0.34f), shipPt(tu + 0.12f, -halfW * 0.34f), shipPt(tu + 0.12f, halfW * 0.34f), shipPt(tu - 0.12f, halfW * 0.34f))
                drawTextured3DPrism(tPoly, shipZ(tu, deckZ + tBaseZ - 0.08f), shipZ(tu, deckZ + tBaseZ + 0.08f), n, tilt, yawRad, steelSh, Color(0xFFCBD5E1), Color(0xFFCBD5E1), Color(0xFF334155), Color.White, charredAlpha, 1.dp.toPx(), texPaint)
                for (bOff in floatArrayOf(-halfW * 0.13f, halfW * 0.13f)) {
                    val bStart = projShip(tu + dir * 0.10f, bOff, deckZ + tBaseZ + 0.04f)
                    val bEnd = projShip(tu + dir * 0.35f, bOff + turretSweep, deckZ + tBaseZ + 0.07f)
                    drawLine(Color(0xFF1E293B), Offset(bStart.x, bStart.y + 3f), Offset(bEnd.x, bEnd.y + 3f), 2.2.dp.toPx(), StrokeCap.Round)
                    drawLine(Color(0xFFF1F5F9), bStart, bEnd, 2.0.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        WarshipClass.DESTROYER -> {
            val gunPoly = listOf(shipPt(-halfL * 0.56f, -halfW * 0.28f), shipPt(-halfL * 0.38f, -halfW * 0.28f), shipPt(-halfL * 0.38f, halfW * 0.28f), shipPt(-halfL * 0.56f, halfW * 0.28f))
            drawTextured3DPrism(gunPoly, deckTopZ, shipZ(-halfL * 0.47f, deckZ + 0.09f), n, tilt, yawRad, steelSh, Color(0xFFCBD5E1), Color(0xFFCBD5E1), Color(0xFF334155), Color.White, charredAlpha, 1.dp.toPx(), texPaint)
            val gunSweep = if (sunk) 0f else sin(timeSec * 1.1f + ship.id) * 0.09f
            drawLine(Color.White, projShip(-halfL * 0.55f, 0f, deckZ + 0.05f), projShip(-halfL * 0.78f, gunSweep, deckZ + 0.07f), 2.dp.toPx(), StrokeCap.Round)

            val bridgePoly = listOf(shipPt(-halfL * 0.24f, -halfW * 0.52f), shipPt(halfL * 0.24f, -halfW * 0.52f), shipPt(halfL * 0.24f, halfW * 0.52f), shipPt(-halfL * 0.24f, halfW * 0.52f))
            drawTextured3DPrism(bridgePoly, deckTopZ, shipZ(0f, deckZ + 0.20f), n, tilt, yawRad, steelSh, Color(0xFFCBD5E1), Color(0xFFCBD5E1), Color(0xFF334155), Color(0xFF38BDF8), charredAlpha, 1.2.dp.toPx(), texPaint)
            if (!sunk) {
                drawCircle(Color(0xFFFEF08A), 1.7.dp.toPx(), projShip(-halfL * 0.24f, -halfW * 0.16f, deckZ + 0.15f))
                drawCircle(Color(0xFFFEF08A), 1.7.dp.toPx(), projShip(-halfL * 0.24f, halfW * 0.16f, deckZ + 0.15f))
            }
            val heliC = projShip(halfL * 0.62f, 0f, deckZ + 0.004f)
            val heliRx = (size.width / n) * 0.22f; val heliRy = heliRx * (1.0f - tilt * 0.5f)
            drawOval(Color(0xFFFACC15).copy(alpha = 0.86f), Offset(heliC.x - heliRx, heliC.y - heliRy), Size(heliRx * 2f, heliRy * 2f), style = Stroke(1.5.dp.toPx()))
            if (!sunk) {
                val rotorC = projShip(halfL * 0.62f, 0f, deckZ + 0.07f)
                drawCircle(Color(0xFF334155), 4.dp.toPx(), projShip(halfL * 0.62f, 0f, deckZ + 0.04f))
                rotate(degrees = (timeSec * 380f) % 360f, pivot = rotorC) {
                    drawLine(Color.White.copy(alpha = 0.78f), Offset(rotorC.x - heliRx * 1.15f, rotorC.y), Offset(rotorC.x + heliRx * 1.15f, rotorC.y), 1.4.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        WarshipClass.SUBMARINE -> {
            val spinePoly = listOf(shipPt(-halfL * 0.82f, 0f), shipPt(-halfL * 0.45f, -halfW * 0.46f), shipPt(halfL * 0.42f, -halfW * 0.36f), shipPt(halfL * 0.78f, 0f), shipPt(halfL * 0.42f, halfW * 0.36f), shipPt(-halfL * 0.45f, halfW * 0.46f))
            drawTextured3DPrism(spinePoly, deckTopZ, shipZ(0f, deckZ + 0.07f), n, tilt, yawRad, steelSh, Color(0xFF334155), Color(0xFF475569), Color(0xFF0F172A), Color(0xFF94A3B8).copy(alpha = 0.65f), charredAlpha + 0.35f, 1.dp.toPx(), texPaint)
            val sailPoly = listOf(shipPt(-halfL * 0.24f, -halfW * 0.22f), shipPt(halfL * 0.08f, -halfW * 0.22f), shipPt(halfL * 0.08f, halfW * 0.22f), shipPt(-halfL * 0.24f, halfW * 0.22f))
            drawTextured3DPrism(sailPoly, shipZ(-halfL * 0.08f, deckZ + 0.06f), shipZ(-halfL * 0.08f, deckZ + 0.25f), n, tilt, yawRad, steelSh, Color(0xFF475569), Color(0xFF64748B), Color(0xFF0F172A), Color(0xFF38BDF8), charredAlpha + 0.25f, 1.2.dp.toPx(), texPaint)
            drawLine(Color(0xFF94A3B8), projShip(-halfL * 0.08f, -halfW * 0.68f, deckZ + 0.16f), projShip(-halfL * 0.08f, halfW * 0.68f, deckZ + 0.16f), 2.6.dp.toPx(), StrokeCap.Round)
            drawLine(Color(0xFFE2E8F0), projShip(-halfL * 0.12f, 0f, deckZ + 0.25f), projShip(-halfL * 0.12f, 0f, deckZ + 0.35f), 1.8.dp.toPx(), StrokeCap.Round)
            drawCircle(Color(0xFF38BDF8), 2.dp.toPx(), projShip(-halfL * 0.12f, 0f, deckZ + 0.35f))
        }
        WarshipClass.CORVETTE -> {
            val cabinPoly = listOf(shipPt(-halfL * 0.26f, -halfW * 0.48f), shipPt(halfL * 0.16f, -halfW * 0.48f), shipPt(halfL * 0.16f, halfW * 0.48f), shipPt(-halfL * 0.26f, halfW * 0.48f))
            drawTextured3DPrism(cabinPoly, deckTopZ, shipZ(0f, deckZ + 0.16f), n, tilt, yawRad, steelSh, Color(0xFFCBD5E1), Color(0xFFCBD5E1), Color(0xFF334155), Color.White, charredAlpha, 1.1.dp.toPx(), texPaint)
            val domeC = projShip(-halfL * 0.06f, 0f, deckZ + 0.20f)
            drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFF94A3B8)), Offset(domeC.x - 2f, domeC.y - 2f), 6.dp.toPx()), 4.5.dp.toPx(), domeC)
            for (mv in floatArrayOf(-halfW * 0.32f, -halfW * 0.12f, halfW * 0.12f, halfW * 0.32f)) {
                drawLine(Color(0xFFF59E0B), projShip(halfL * 0.24f, mv, deckZ + 0.03f), projShip(halfL * 0.66f, mv, deckZ + 0.09f), 2.2.dp.toPx(), StrokeCap.Round)
            }
        }
    }

    // 6. Blinking Port (Red) & Starboard (Green) Maritime Navigation Lights
    if (!sunk) {
        val navAlpha = if (atmosphere == NavalSeaAtmosphere.NIGHT_OPS) 0.95f else (0.55f + 0.35f * sin(timeSec * 5f + ship.id))
        drawCircle(Color(0xFFFF1744).copy(alpha = navAlpha), 2.4.dp.toPx(), projShip(-halfL * 0.28f, -halfW * 0.82f, deckZ + 0.04f))
        drawCircle(Color(0xFF00E676).copy(alpha = navAlpha), 2.4.dp.toPx(), projShip(-halfL * 0.28f, halfW * 0.82f, deckZ + 0.04f))
    }
}

@Composable
fun NavalBattleshipGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        ArcadeOfflineSoundBank.warmUp(ctx)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            NavalTextureAtlas.ensureBuilt()
        }
    }

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "battleship")) }
    var sfxOn by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }
    var cameraAngle by remember { mutableStateOf(NavalCameraAngle.ISOMETRIC_3D) }
    var atmosphere by remember { mutableStateOf(NavalSeaAtmosphere.forStage(stage)) }

    var smoothTilt by remember { mutableFloatStateOf(cameraAngle.tilt) }
    var smoothYawRad by remember { mutableFloatStateOf((cameraAngle.yawDeg * PI / 180.0).toFloat()) }

    var gridSize by remember { mutableIntStateOf(BattleshipGenerator.gridSizeForStage(stage)) }
    var enemyShips by remember { mutableStateOf<List<NavalShip>>(emptyList()) }
    var playerShips by remember { mutableStateOf<List<NavalShip>>(emptyList()) }

    var enemyFog by remember { mutableStateOf(Array(9) { IntArray(9) }) }
    var playerHits by remember { mutableStateOf(Array(9) { IntArray(9) }) }
    var showPlayerBoard by remember { mutableStateOf(false) }

    var sonarCharges by remember { mutableIntStateOf(1) }
    var sonarArmed by remember { mutableStateOf(false) }
    var salvoCharges by remember { mutableIntStateOf(0) }
    var salvoArmed by remember { mutableStateOf(false) }
    var airstrikeCharges by remember { mutableIntStateOf(0) }
    var airstrikeArmed by remember { mutableStateOf(false) }

    var hitStreak by remember { mutableIntStateOf(0) }
    var shotsFired by remember { mutableIntStateOf(0) }
    var totalHits by remember { mutableIntStateOf(0) }
    var battleScore by remember { mutableIntStateOf(0) }
    var playerTurn by remember { mutableStateOf(true) }
    var battleStatus by remember { mutableStateOf("PLAYING") }
    var bannerMsg by remember { mutableStateOf("") }
    var targetReticleCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    // Dynamic Cinematic Visual States!
    var lightningFlash by remember { mutableFloatStateOf(0f) }
    var nextLightningSec by remember { mutableFloatStateOf(4.5f) }
    var blastLightFlash by remember { mutableFloatStateOf(0f) }
    var blastLightGx by remember { mutableFloatStateOf(3.5f) }
    var blastLightGy by remember { mutableFloatStateOf(3.5f) }

    // Per-ship smooth sinking animation progress (0f -> 1f over 3.0 seconds!)
    val enemySinkAnims = remember { HashMap<Int, Float>() }
    val playerSinkAnims = remember { HashMap<Int, Float>() }

    val aiTargetQueue = remember { ArrayDeque<Pair<Int, Int>>() }
    val missiles = remember { mutableListOf<IncomingMissile3D>() }
    val jetSquadrons = remember { mutableListOf<FighterJetSquadron3D>() }
    val geysers = remember { mutableListOf<WaterGeyser3D>() }
    val explosions = remember { mutableListOf<ExplosionBurst3D>() }
    val smokePuffs = remember { mutableListOf<SmokePuff3D>() }
    val sonarPulses = remember { mutableListOf<SonarPulse3D>() }
    val callouts = remember { mutableListOf<CombatCallout3D>() }
    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    val rainDrops = remember { List(55) { StormRainDrop(Random.nextFloat(), Random.nextFloat(), 1.4f + Random.nextFloat() * 1.1f, 14f + Random.nextFloat() * 16f) } }

    val shakeX = remember { Animatable(0f) }
    var radarTimeSec by remember { mutableFloatStateOf(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    val chartPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) } }
    val calloutPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) } }
    val texPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val spritePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val oceanMatA = remember { AndroidMatrix() }
    val oceanMatB = remember { AndroidMatrix() }
    val spriteRect = remember { RectF() }

    fun spawnSeaFx3D(c: Int, r: Int, isHit: Boolean, isSink: Boolean) {
        val pt = Battleship3DProjection.project(c + 0.5f, r + 0.5f, if (isHit) 0.14f else 0.02f, gridSize, boardW, boardH, smoothTilt, smoothYawRad)
        val px = pt.x; val py = pt.y
        val cellPx = (boardW / gridSize.toFloat()) * 0.84f
        if (isHit) {
            blastLightFlash = if (isSink) 1.0f else 0.72f
            blastLightGx = c + 0.5f; blastLightGy = r + 0.5f
            explosions.add(ExplosionBurst3D(c + 0.5f, r + 0.5f, 0.22f, scale = if (isSink) 1.55f else 1.05f, progress = 0f))

            // Flying glowing steel shrapnel sparks
            val fireCnt = if (isSink) 34 else 18
            for (i in 0 until fireCnt) {
                val a = Random.nextDouble(0.0, 2.0 * PI)
                val sp = Random.nextFloat() * (if (isSink) 360f else 230f) + 60f
                val col = when (i % 3) { 0 -> Color(0xFFFFF9C4); 1 -> Color(0xFFFF6E40); else -> Color(0xFFEF4444) }
                sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat() - 95f, 1f, Random.nextFloat() * 4.4f + 1.8f, col))
            }
            // Volumetric billowing dark smoke clouds using real noise-cloud sprites!
            for (i in 0 until (if (isSink) 12 else 6)) {
                smokePuffs.add(
                    SmokePuff3D(
                        x = px + (Random.nextFloat() - 0.5f) * cellPx * 0.55f,
                        y = py + (Random.nextFloat() - 0.5f) * cellPx * 0.25f,
                        vx = (Random.nextFloat() - 0.35f) * 34f,
                        vy = -(48f + Random.nextFloat() * 58f),
                        sizePx = cellPx * (0.55f + Random.nextFloat() * 0.45f),
                        rotationDeg = Random.nextFloat() * 360f,
                        rotSpeed = (Random.nextFloat() - 0.5f) * 48f,
                        life = 1f,
                        isFireGlow = (i < 2)
                    )
                )
            }
            ripples.add(ArcadeRipple(px, py, 0f, cellPx * (if (isSink) 3.4f else 2.0f), Color(0xFFFF6E40)))
        } else {
            geysers.add(WaterGeyser3D(c + 0.5f, r + 0.5f, progress = 0f, maxHeightZ = 1.65f))
            for (i in 0 until 16) {
                val a = Random.nextDouble(0.0, 2.0 * PI)
                val sp = Random.nextFloat() * 145f + 40f
                sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat() - 125f, 0.85f, Random.nextFloat() * 3.4f + 1.5f, Color(0xFFE0F2FE)))
            }
            ripples.add(ArcadeRipple(px, py, 0f, cellPx * 1.50f, Color(0xFFE0F2FE)))
            ripples.add(ArcadeRipple(px, py, 0.24f, cellPx * 2.15f, Color(0xFF7DD3FC)))
        }
        if (sparks.size > 220) sparks.subList(0, sparks.size - 220).clear()
        if (smokePuffs.size > 90) smokePuffs.subList(0, smokePuffs.size - 90).clear()
    }

    fun triggerShipSinkingSequence(ship: NavalShip, isEnemy: Boolean) {
        val map = if (isEnemy) enemySinkAnims else playerSinkAnims
        if (!map.containsKey(ship.id)) map[ship.id] = 0.01f
        // Staggered hull-breach chain explosions along the entire length of the sinking ship!
        scope.launch {
            for ((idx, cellPt) in ship.cells.withIndex()) {
                if (idx > 0) delay(175L)
                if ((isEnemy && !showPlayerBoard) || (!isEnemy && showPlayerBoard)) {
                    spawnSeaFx3D(cellPt.first, cellPt.second, isHit = true, isSink = true)
                }
            }
        }
    }

    fun initCampaign(newStage: Int, fleetSeedOffset: Long = 0L) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        atmosphere = NavalSeaAtmosphere.forStage(stage)
        val n = BattleshipGenerator.gridSizeForStage(stage)
        gridSize = n
        enemyShips = BattleshipGenerator.placeFleet(stage, stage.toLong() * 31337L + 77L)
        playerShips = BattleshipGenerator.placeFleet(stage, stage.toLong() * 9973L + 555L + fleetSeedOffset)
        enemyFog = Array(n) { IntArray(n) }
        playerHits = Array(n) { IntArray(n) }
        enemySinkAnims.clear(); playerSinkAnims.clear()
        aiTargetQueue.clear(); missiles.clear(); jetSquadrons.clear(); geysers.clear(); explosions.clear(); smokePuffs.clear(); sonarPulses.clear(); callouts.clear(); sparks.clear(); ripples.clear()
        sonarCharges = 1; sonarArmed = false
        salvoCharges = 0; salvoArmed = false
        airstrikeCharges = 0; airstrikeArmed = false
        hitStreak = 0; shotsFired = 0; totalHits = 0; battleScore = 0
        targetReticleCell = null; blastLightFlash = 0f
        playerTurn = true; showPlayerBoard = false; battleStatus = "PLAYING"
        bannerMsg = if (isEn) "Tap 3D ocean to fire • Switch to My Fleet to rotate ships!" else "הקש על הים לשיגור • ב״הצי שלי״ אפשר לסובב ספינות לפני הקרב!"
    }

    LaunchedEffect(Unit) { initCampaign(stage) }

    fun isShipSunk(ship: NavalShip, board: Array<IntArray>): Boolean =
        ship.cells.all { (c, r) -> board[r][c] == 2 }

    fun resolveEnemyImpact(tc: Int, tr: Int) {
        val n = gridSize
        val hitShip = playerShips.firstOrNull { s -> s.cells.any { it.first == tc && it.second == tr } }
        val nextBoard = Array(n) { r -> playerHits[r].clone() }
        if (hitShip != null) {
            nextBoard[tr][tc] = 2
            playerHits = nextBoard
            val sunk = isShipSunk(hitShip, nextBoard)
            if (showPlayerBoard) {
                spawnSeaFx3D(tc, tr, isHit = true, isSink = sunk)
                callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (sunk) (if (isEn) "SUNK!" else "טובעה!") else (if (isEn) "HIT!" else "פגיעה!"), Color(0xFFFF5252)))
            }
            if (sunk) triggerShipSinkingSequence(hitShip, isEnemy = false)
            ArcadeOfflineSoundBank.play(ctx, if (sunk) ArcadeSoundId.NAVAL_SINK else ArcadeSoundId.NAVAL_HIT, volume = 0.85f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            for ((dc, dr) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) aiTargetQueue.addFirst((tc + dc) to (tr + dr))
            bannerMsg = if (sunk) (if (isEn) "Enemy sunk your ${hitShip.nameEn}!" else "האויב הטביע את ה${hitShip.nameHe} שלך!")
            else (if (isEn) "Enemy hit your fleet!" else "האויב פגע בספינה שלך!")
            if (playerShips.all { isShipSunk(it, nextBoard) }) battleStatus = "DEFEAT"
        } else {
            nextBoard[tr][tc] = 1
            playerHits = nextBoard
            if (showPlayerBoard) spawnSeaFx3D(tc, tr, isHit = false, isSink = false)
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SPLASH, volume = 0.65f)
        }
        playerTurn = true
    }

    fun runEnemyCounterStrike() {
        scope.launch {
            delay(420L)
            if (battleStatus != "PLAYING") return@launch
            val n = gridSize
            var pick: Pair<Int, Int>? = null
            while (aiTargetQueue.isNotEmpty() && pick == null) {
                val cand = aiTargetQueue.removeFirst()
                if (cand.first in 0 until n && cand.second in 0 until n && playerHits[cand.second][cand.first] == 0) pick = cand
            }
            if (pick == null) {
                val unknowns = mutableListOf<Pair<Int, Int>>()
                for (r in 0 until n) for (c in 0 until n) if (playerHits[r][c] == 0) unknowns.add(c to r)
                val parity = if (stage >= 5) unknowns.filter { (c, r) -> (c + r) % 2 == 0 } else unknowns
                val pool = parity.ifEmpty { unknowns }
                if (pool.isNotEmpty()) pick = pool[Random.nextInt(pool.size)]
            }
            if (pick == null) { playerTurn = true; return@launch }

            val (tc, tr) = pick
            if (showPlayerBoard) {
                missiles.add(IncomingMissile3D(n * 0.5f, -1.2f, tc + 0.5f, tr + 0.5f, tc, tr, 2.2f, isEnemyShell = true, isSalvo = false))
            } else {
                resolveEnemyImpact(tc, tr)
            }
        }
    }

    fun resolvePlayerMissileImpact(targets: List<Pair<Int, Int>>, fromAirstrike: Boolean = false) {
        val n = gridSize
        val nextFog = Array(n) { row -> enemyFog[row].clone() }
        var anyHit = false
        var sunkShip: NavalShip? = null
        for ((tc, tr) in targets) {
            if (tc !in 0 until n || tr !in 0 until n) continue
            val hitShip = enemyShips.firstOrNull { s -> s.cells.any { it.first == tc && it.second == tr } }
            if (hitShip != null) {
                if (nextFog[tr][tc] != 2) totalHits++
                nextFog[tr][tc] = 2
                anyHit = true
                val sunk = isShipSunk(hitShip, nextFog)
                if (sunk) sunkShip = hitShip
                spawnSeaFx3D(tc, tr, isHit = true, isSink = sunk)
                val pts = (if (sunk) 250 else 100) * (1 + min(hitStreak, 3))
                battleScore += pts
                callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (sunk) (if (isEn) "SUNK! +$pts" else "טובעה! +$pts") else "+$pts", if (sunk) Color(0xFFFFD54F) else Color(0xFFFF6E40)))
            } else {
                nextFog[tr][tc] = 1
                spawnSeaFx3D(tc, tr, isHit = false, isSink = false)
            }
        }
        enemyFog = nextFog

        if (anyHit) {
            hitStreak++
            sunkShip?.let { triggerShipSinkingSequence(it, isEnemy = true) }
            if (hitStreak == 3) {
                salvoCharges++
                bannerMsg = if (isEn) "3-HIT STREAK! SALVO READY!" else "רצף 3 פגיעות! מטח טילים מוכן!"
            } else if (hitStreak == 4 || (sunkShip != null && sunkShip.length >= 3)) {
                airstrikeCharges = (airstrikeCharges + 1).coerceAtMost(2)
                bannerMsg = if (isEn) "FIGHTER JET AIRSTRIKE READY!" else "תקיפת מטוסי קרב מוכנה לשיגור!"
            } else if (hitStreak % 2 == 0) {
                sonarCharges = (sonarCharges + 1).coerceAtMost(3)
            }
            ArcadeOfflineSoundBank.play(ctx, if (sunkShip != null) ArcadeSoundId.NAVAL_SINK else ArcadeSoundId.NAVAL_HIT, volume = 0.92f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch { shakeX.snapTo(-15f); shakeX.animateTo(15f, tween(45)); shakeX.animateTo(0f, spring(0.5f, 460f)) }
            if (sunkShip != null && airstrikeCharges == 0) {
                bannerMsg = if (isEn) "DIRECT HIT! SUNK ${sunkShip.nameEn.uppercase()}!" else "בול פגיעה! הטבעת ${sunkShip.nameHe}!"
            } else if (hitStreak < 3 && sunkShip == null && !fromAirstrike) {
                bannerMsg = if (isEn) "DIRECT HIT! Streak ×$hitStreak — Fire again!" else "פגיעה ישירה! רצף ×$hitStreak — תור נוסף שלך!"
            }
            if (enemyShips.all { isShipSunk(it, nextFog) }) {
                val finalScore = max(battleScore, 300) + stage * 30
                ArcadeProgressStore.recordWin(ctx, "battleship", stage, finalScore)
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.VICTORY, volume = 0.90f)
                // Let the final ship's dramatic sinking animation play for 1.6s before showing victory card!
                scope.launch {
                    delay(1600L)
                    battleStatus = "VICTORY"
                }
            }
        } else if (!fromAirstrike) {
            hitStreak = 0
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SPLASH, volume = 0.80f)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            bannerMsg = if (isEn) "Splash! Enemy returning fire..." else "החטאה במים! האויב משיב אש..."
            playerTurn = false
            runEnemyCounterStrike()
        }
    }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs
                radarTimeSec += dt

                // Smooth 3D camera orbit interpolation
                val targetTilt = cameraAngle.tilt
                val targetYawRad = (cameraAngle.yawDeg * PI / 180.0).toFloat()
                smoothTilt += (targetTilt - smoothTilt) * (dt * 7.5f).coerceAtMost(1f)
                smoothYawRad += (targetYawRad - smoothYawRad) * (dt * 7.5f).coerceAtMost(1f)

                if (blastLightFlash > 0f) blastLightFlash = (blastLightFlash - dt * 2.6f).coerceAtLeast(0f)

                // Advance active 3-second sinking animations!
                for (key in enemySinkAnims.keys.toList()) {
                    val cur = enemySinkAnims[key] ?: 0f
                    if (cur < 1f) enemySinkAnims[key] = (cur + dt * 0.34f).coerceAtMost(1f)
                }
                for (key in playerSinkAnims.keys.toList()) {
                    val cur = playerSinkAnims[key] ?: 0f
                    if (cur < 1f) playerSinkAnims[key] = (cur + dt * 0.34f).coerceAtMost(1f)
                }

                // Storm rain & lightning
                if (atmosphere == NavalSeaAtmosphere.STORM) {
                    for (rd in rainDrops) {
                        rd.yNorm += rd.speed * dt; rd.xNorm -= rd.speed * 0.28f * dt
                        if (rd.yNorm > 1.05f) { rd.yNorm = -0.05f; rd.xNorm = Random.nextFloat() * 1.25f }
                    }
                    if (lightningFlash > 0f) lightningFlash = (lightningFlash - dt * 3.8f).coerceAtLeast(0f)
                    nextLightningSec -= dt
                    if (nextLightningSec <= 0f) {
                        lightningFlash = 1.0f
                        nextLightningSec = 4.2f + Random.nextFloat() * 5.5f
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_THUNDER, volume = 0.45f)
                    }
                } else {
                    lightningFlash = 0f
                }

                // Continuous volumetric dark smoke rising from burning hull cells!
                val activeGrid = if (showPlayerBoard) playerHits else enemyFog
                val cellPx = (boardW / gridSize.toFloat()) * 0.80f
                if (Random.nextFloat() < 0.45f) {
                    for (r in 0 until gridSize) for (c in 0 until gridSize) {
                        if (activeGrid[r][c] == 2 && Random.nextFloat() < 0.16f) {
                            val spPt = Battleship3DProjection.project(c + 0.5f, r + 0.5f, 0.25f, gridSize, boardW, boardH, smoothTilt, smoothYawRad)
                            smokePuffs.add(
                                SmokePuff3D(
                                    x = spPt.x + (Random.nextFloat() - 0.5f) * 8f,
                                    y = spPt.y,
                                    vx = 12f + (Random.nextFloat() - 0.3f) * 18f, // Subtle ocean wind drift!
                                    vy = -(36f + Random.nextFloat() * 34f),
                                    sizePx = cellPx * (0.42f + Random.nextFloat() * 0.28f),
                                    rotationDeg = Random.nextFloat() * 360f,
                                    rotSpeed = (Random.nextFloat() - 0.5f) * 38f,
                                    life = 1f,
                                    isFireGlow = false
                                )
                            )
                        }
                    }
                }

                // Update 3D parabolic cruise missiles
                val mIt = missiles.iterator()
                val playerLanded = mutableListOf<Pair<Int, Int>>()
                val enemyLanded = mutableListOf<Pair<Int, Int>>()
                while (mIt.hasNext()) {
                    val m = mIt.next()
                    m.progress += dt * 3.8f
                    val p = m.progress.coerceIn(0f, 1f)
                    if (Random.nextFloat() < 0.90f) {
                        val mgx = m.startGx + (m.targetGx - m.startGx) * p
                        val mgy = m.startGy + (m.targetGy - m.startGy) * p
                        val mgz = 4f * m.peakZ * p * (1f - p)
                        val pt = Battleship3DProjection.project(mgx, mgy, mgz, gridSize, boardW, boardH, smoothTilt, smoothYawRad)
                        smokePuffs.add(SmokePuff3D(pt.x, pt.y, (Random.nextFloat() - 0.5f) * 18f, -18f, 18f, Random.nextFloat() * 360f, 25f, life = 0.65f))
                    }
                    if (m.progress >= 1f) {
                        if (m.isEnemyShell) enemyLanded.add(m.targetC to m.targetR)
                        else playerLanded.add(m.targetC to m.targetR)
                        mIt.remove()
                    }
                }
                if (playerLanded.isNotEmpty()) resolvePlayerMissileImpact(playerLanded, fromAirstrike = false)
                for ((ec, er) in enemyLanded) resolveEnemyImpact(ec, er)

                // Update Twin F-18 Fighter Jets Airstrike
                val jetIt = jetSquadrons.iterator()
                while (jetIt.hasNext()) {
                    val sq = jetIt.next()
                    sq.progress += dt * 1.30f
                    val jetGx = -1.6f + sq.progress * (gridSize + 3.2f)
                    val dropIter = sq.pendingCols.iterator()
                    while (dropIter.hasNext()) {
                        val colToHit = dropIter.next()
                        if (jetGx >= colToHit + 0.5f) {
                            dropIter.remove()
                            resolvePlayerMissileImpact(listOf(colToHit to sq.rowIndex), fromAirstrike = true)
                        }
                    }
                    if (sq.progress >= 1.15f) jetIt.remove()
                }

                // Update volumetric explosion bursts, smoke clouds, geysers, sparks & ripples!
                val exIt = explosions.iterator(); while (exIt.hasNext()) { val e = exIt.next(); e.progress += dt * 2.1f; if (e.progress >= 1f) exIt.remove() }
                val smIt = smokePuffs.iterator()
                while (smIt.hasNext()) {
                    val sm = smIt.next()
                    sm.x += sm.vx * dt; sm.y += sm.vy * dt
                    sm.sizePx += dt * 26f
                    sm.rotationDeg += sm.rotSpeed * dt
                    sm.life -= dt * 0.72f
                    if (sm.life <= 0f) smIt.remove()
                }
                val gIt = geysers.iterator(); while (gIt.hasNext()) { val g = gIt.next(); g.progress += dt * 1.75f; if (g.progress >= 1f) gIt.remove() }
                val soIt = sonarPulses.iterator(); while (soIt.hasNext()) { val so = soIt.next(); so.progress += dt * 1.4f; if (so.progress >= 1f) soIt.remove() }
                val cIt = callouts.iterator(); while (cIt.hasNext()) { val co = cIt.next(); co.progress += dt * 1.15f; if (co.progress >= 1f) cIt.remove() }
                val sIt = sparks.iterator()
                while (sIt.hasNext()) {
                    val p = sIt.next()
                    p.x += p.vx * dt; p.y += p.vy * dt
                    p.vy += 320f * dt // Real gravity arc on shrapnel & water droplets!
                    p.life -= dt * 1.9f
                    if (p.life <= 0f) sIt.remove()
                }
                val rIt = ripples.iterator(); while (rIt.hasNext()) { val r = rIt.next(); r.progress += dt * 1.9f; if (r.progress >= 1f) rIt.remove() }
                frameTick = nowNs
            }
        }
    }

    fun handleSeaTap(c: Int, r: Int) {
        val n = gridSize
        if (c !in 0 until n || r !in 0 until n) return

        if (showPlayerBoard) {
            if (shotsFired == 0 && battleStatus == "PLAYING") {
                val tappedShip = playerShips.firstOrNull { s -> s.cells.any { it.first == c && it.second == r } }
                if (tappedShip != null) {
                    val rotated = BattleshipGenerator.tryRotateShip(playerShips, tappedShip.id, n)
                    if (rotated != null) {
                        playerShips = rotated
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, volume = 0.65f)
                        bannerMsg = if (isEn) "Rotated ${tappedShip.nameEn}!" else "סובבת את ה${tappedShip.nameHe}!"
                    }
                }
            }
            return
        }

        if (battleStatus != "PLAYING" || !playerTurn || missiles.isNotEmpty() || jetSquadrons.isNotEmpty()) return
        targetReticleCell = c to r

        if (sonarArmed && sonarCharges > 0) {
            sonarArmed = false; sonarCharges--
            sonarPulses.add(SonarPulse3D(c + 0.5f, r + 0.5f, 0f))
            val nextFog = Array(n) { row -> enemyFog[row].clone() }
            var detectedCount = 0
            for (dr in -1..1) for (dc in -1..1) {
                val nc = c + dc; val nr = r + dr
                if (nc in 0 until n && nr in 0 until n && nextFog[nr][nc] == 0) {
                    val hasShip = enemyShips.any { s -> s.cells.any { it.first == nc && it.second == nr } }
                    if (hasShip) { nextFog[nr][nc] = 3; detectedCount++ } else nextFog[nr][nc] = 1
                }
            }
            enemyFog = nextFog
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SONAR, volume = 0.90f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            bannerMsg = if (isEn) "3D Sonar scan: $detectedCount hull contacts!" else "סונאר תלת-ממדי: זוהו $detectedCount חתימות ספינה!"
            return
        }

        if (airstrikeArmed && airstrikeCharges > 0) {
            val rowUnknowns = (0 until n).filter { col -> enemyFog[r][col] == 0 || enemyFog[r][col] == 3 }.take(5).toMutableList()
            if (rowUnknowns.isEmpty()) return
            airstrikeArmed = false; airstrikeCharges--
            shotsFired++
            jetSquadrons.add(FighterJetSquadron3D(rowIndex = r, pendingCols = rowUnknowns, progress = 0f))
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_JET_FLYBY, volume = 0.92f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            bannerMsg = if (isEn) "FIGHTER JETS INBOUND ON ROW ${r + 1}!" else "מטוסי קרב תוקפים את שורה ${r + 1}!"
            return
        }

        val isSalvo = salvoArmed && salvoCharges > 0
        val targets = if (isSalvo) {
            salvoArmed = false; salvoCharges--
            listOf(c to r, (c - 1) to r, (c + 1) to r, c to (r - 1), c to (r + 1))
                .filter { (tc, tr) -> tc in 0 until n && tr in 0 until n && (enemyFog[tr][tc] == 0 || enemyFog[tr][tc] == 3) }
        } else {
            if (enemyFog[r][c] == 1 || enemyFog[r][c] == 2) return
            listOf(c to r)
        }
        if (targets.isEmpty()) return

        shotsFired++
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_CANNON, volume = 0.72f)
        for ((idx, pt) in targets.withIndex()) {
            val startGx = n * (0.28f + idx * 0.11f)
            missiles.add(IncomingMissile3D(startGx, n + 1.4f, pt.first + 0.5f, pt.second + 0.5f, pt.first, pt.second, if (isSalvo) 2.65f else 2.25f, isEnemyShell = false, isSalvo = isSalvo))
        }
    }

    val accuracyPct = if (shotsFired > 0) ((totalHits.toFloat() / shotsFired.toFloat()) * 100f).roundToInt().coerceIn(0, 100) else 100

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(atmosphere.skyTop, atmosphere.skyMid, atmosphere.skyBot)))
                .statusBarsPadding()
                .navigationBarsPadding()
                .graphicsLayer { translationX = shakeX.value }
        ) {
            // Top Bar (Locked Stage + Weather + 3D Orbit Camera + Audio)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) {
                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(18.dp))
                }
                LockedStagePill(stage = stage, accent = Color(0xFF2EE6A6), isEn = isEn)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFFFFB74D).copy(alpha = 0.18f)).border(1.dp, Color(0xFFFFB74D).copy(alpha = 0.50f), RoundedCornerShape(50)).clickable { atmosphere = atmosphere.next(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }.padding(horizontal = 8.dp, vertical = 5.dp)
                    ) { Text(atmosphere.label(isEn), color = Color(0xFFFFE082), fontSize = 10.sp, fontWeight = FontWeight.Black) }
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF38C6FF).copy(alpha = 0.20f)).border(1.dp, Color(0xFF38C6FF).copy(alpha = 0.55f), RoundedCornerShape(50)).clickable { cameraAngle = cameraAngle.next(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }.padding(horizontal = 8.dp, vertical = 5.dp)
                    ) { Text(cameraAngle.label(isEn), color = Color(0xFF7CE8FF), fontSize = 10.sp, fontWeight = FontWeight.Black) }
                    IconButton(onClick = { sfxOn = !sfxOn; ArcadeOfflineSoundBank.enabled = sfxOn }, modifier = Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) {
                        Icon(if (sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (sfxOn) Color(0xFF2EE6A6) else SpotifySubtle, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // Enemy Sea vs My 3D Fleet Tabs
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val enemyAlive = enemyShips.count { !isShipSunk(it, enemyFog) }
                val playerAlive = playerShips.count { !isShipSunk(it, playerHits) }
                Box(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (!showPlayerBoard) Color(0xFF2EE6A6) else Color.White.copy(alpha = 0.08f)).clickable { showPlayerBoard = false }.padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) { Text(if (isEn) "ENEMY SEA ($enemyAlive left)" else "ים האויב ($enemyAlive נותרו)", color = if (!showPlayerBoard) Color(0xFF041016) else Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp) }
                Box(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (showPlayerBoard) Color(0xFF38C6FF) else Color.White.copy(alpha = 0.08f)).clickable { showPlayerBoard = true }.padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) { Text(if (isEn) "MY 3D FLEET ($playerAlive intact)" else "הצי שלי 3D ($playerAlive שלמות)", color = if (showPlayerBoard) Color(0xFF041016) else Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp) }
            }

            // Live Score, Accuracy % & Fleet Strip
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${if (isEn) "Pts" else "ניקוד"}: $battleScore • ${accuracyPct}%${if (hitStreak >= 2) " • ×$hitStreak" else ""}", color = Color(0xFFFFE082), fontSize = 10.5.sp, fontWeight = FontWeight.Black)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    enemyShips.forEach { ship ->
                        val sunk = isShipSunk(ship, enemyFog)
                        Box(modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sunk) Color(0x66FF1744) else Color.White.copy(alpha = 0.09f)).border(1.dp, if (sunk) Color(0xFFFF5252) else Color(0xFF2EE6A6).copy(alpha = 0.40f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                            Text("${ship.length}", color = if (sunk) Color(0xFFFF8A80) else Color(0xFF2EE6A6), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }

            Text(text = bannerMsg, color = Color(0xFF9BF6FF), fontSize = 11.2.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp))

            // PHOTOREALISTIC PIXEL-TEXTURED 3D OCEAN & NAVAL WARFARE CANVAS
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                            .pointerInput(gridSize, showPlayerBoard, sonarArmed, salvoArmed, airstrikeArmed, playerTurn, battleStatus, cameraAngle) {
                                detectTapGestures { offset ->
                                    val (gx, gy) = Battleship3DProjection.unprojectToGrid(offset.x, offset.y, gridSize, boardW, boardH, smoothTilt, smoothYawRad)
                                    val c = gx.toInt(); val r = gy.toInt()
                                    if (gx >= 0f && gy >= 0f && c in 0 until gridSize && r in 0 until gridSize) handleSeaTap(c, r)
                                }
                            }
                    ) {
                        @Suppress("UNUSED_VARIABLE") val tick = frameTick
                        val n = gridSize
                        val w = size.width; val h = size.height
                        val tilt = smoothTilt; val yaw = smoothYawRad
                        val radarCol = if (showPlayerBoard) Color(0xFF40C4FF) else Color(0xFF2EE6A6)
                        val nc = drawContext.canvas.nativeCanvas

                        fun p3(gx: Float, gy: Float, gz: Float = 0f): Offset =
                            Battleship3DProjection.project(gx, gy, gz, n, w, h, tilt, yaw)

                        val nf = n.toFloat()
                        val cNW = p3(0f, 0f, 0f); val cNE = p3(nf, 0f, 0f)
                        val cSE = p3(nf, nf, 0f); val cSW = p3(0f, nf, 0f)
                        val abyssDepth = -0.34f * (tilt / 0.36f).coerceIn(0.15f, 1.0f)
                        val bNW = p3(0f, 0f, abyssDepth); val bNE = p3(nf, 0f, abyssDepth)
                        val bSE = p3(nf, nf, abyssDepth); val bSW = p3(0f, nf, abyssDepth)

                        // 1. 3D Underwater Ocean Cross-Section Walls
                        if (tilt > 0.05f) {
                            val frontWall = Path().apply { moveTo(cSW.x, cSW.y); lineTo(cSE.x, cSE.y); lineTo(bSE.x, bSE.y); lineTo(bSW.x, bSW.y); close() }
                            drawPath(frontWall, Brush.verticalGradient(listOf(atmosphere.seaTint, atmosphere.seaDeep, Color(0xFF010810)), startY = min(cSW.y, cSE.y), endY = max(bSW.y, bSE.y)))
                            drawPath(frontWall, atmosphere.glintColor.copy(alpha = 0.35f), style = Stroke(1.3.dp.toPx()))
                            if (yaw >= -0.02f) {
                                val rightWall = Path().apply { moveTo(cSE.x, cSE.y); lineTo(cNE.x, cNE.y); lineTo(bNE.x, bNE.y); lineTo(bSE.x, bSE.y); close() }
                                drawPath(rightWall, Brush.verticalGradient(listOf(atmosphere.seaTint.copy(alpha = 0.80f), Color(0xFF010A14)), startY = cNE.y, endY = bSE.y))
                                drawPath(rightWall, atmosphere.glintColor.copy(alpha = 0.25f), style = Stroke(1.dp.toPx()))
                            }
                            if (yaw <= 0.02f) {
                                val leftWall = Path().apply { moveTo(cNW.x, cNW.y); lineTo(cSW.x, cSW.y); lineTo(bSW.x, bSW.y); lineTo(bNW.x, bNW.y); close() }
                                drawPath(leftWall, Brush.verticalGradient(listOf(atmosphere.seaTint.copy(alpha = 0.80f), Color(0xFF010A14)), startY = cNW.y, endY = bSW.y))
                                drawPath(leftWall, atmosphere.glintColor.copy(alpha = 0.25f), style = Stroke(1.dp.toPx()))
                            }
                            for (ray in 1..6) {
                                val frac = ray / 7f
                                val topR = Offset(cSW.x + (cSE.x - cSW.x) * frac, cSW.y + (cSE.y - cSW.y) * frac)
                                val botR = Offset(bSW.x + (bSE.x - bSW.x) * frac + sin(radarTimeSec * 2f + ray) * 8f, bSW.y + (bSE.y - bSW.y) * frac)
                                drawLine(Brush.verticalGradient(listOf(atmosphere.glintColor.copy(alpha = 0.28f), Color.Transparent), topR.y, botR.y), topR, botR, 3.dp.toPx(), StrokeCap.Round)
                            }
                        }

                        // 2. REAL DUAL-LAYER SCROLLING PIXEL-TEXTURED 3D OCEAN SURFACE!
                        val seaNativePath = AndroidPath().apply { moveTo(cNW.x, cNW.y); lineTo(cNE.x, cNE.y); lineTo(cSE.x, cSE.y); lineTo(cSW.x, cSW.y); close() }
                        val seaSurface = Path().apply { moveTo(cNW.x, cNW.y); lineTo(cNE.x, cNE.y); lineTo(cSE.x, cSE.y); lineTo(cSW.x, cSW.y); close() }
                        if (NavalTextureAtlas.ready) {
                            // Layer A: Scrolling normal-mapped deep ocean swells
                            oceanMatA.reset()
                            oceanMatA.setScale(1.45f, 1.15f)
                            oceanMatA.postTranslate((radarTimeSec * 22f) % 192f, (radarTimeSec * 14f) % 192f)
                            NavalTextureAtlas.oceanDeepShader.setLocalMatrix(oceanMatA)
                            texPaint.shader = NavalTextureAtlas.oceanDeepShader
                            texPaint.alpha = 255
                            nc.drawPath(seaNativePath, texPaint)

                            // Layer B: Counter-scrolling sunlit wave-crest caustics & foam!
                            oceanMatB.reset()
                            oceanMatB.setScale(1.25f, 0.95f)
                            oceanMatB.postTranslate((-radarTimeSec * 18f) % 192f, (radarTimeSec * 24f) % 192f)
                            NavalTextureAtlas.oceanCausticShader.setLocalMatrix(oceanMatB)
                            texPaint.shader = NavalTextureAtlas.oceanCausticShader
                            texPaint.alpha = if (atmosphere == NavalSeaAtmosphere.NIGHT_OPS) 95 else 175
                            nc.drawPath(seaNativePath, texPaint)
                            texPaint.shader = null
                            texPaint.alpha = 255
                        }

                        // Atmospheric depth tinting (Daylight / Golden Sunset / Storm / Night Ops)
                        val seaCenter = p3(nf * 0.5f, nf * 0.5f, 0f)
                        drawPath(
                            seaSurface,
                            Brush.radialGradient(
                                0f to atmosphere.seaTint.copy(alpha = if (atmosphere == NavalSeaAtmosphere.DAYLIGHT) 0.24f else 0.42f),
                                0.65f to atmosphere.seaDeep.copy(alpha = if (atmosphere == NavalSeaAtmosphere.NIGHT_OPS) 0.66f else 0.42f),
                                1f to atmosphere.seaDeep.copy(alpha = 0.72f),
                                center = seaCenter,
                                radius = w * 0.70f
                            )
                        )

                        // Dynamic Fiery Ocean Reflection Flash when an explosion detonates!
                        if (blastLightFlash > 0.02f) {
                            val bCenter = p3(blastLightGx, blastLightGy, 0.02f)
                            val bRad = (w / n) * 2.6f
                            drawCircle(
                                Brush.radialGradient(listOf(Color(0xFFFFD54F).copy(alpha = 0.48f * blastLightFlash), Color(0xFFFF5722).copy(alpha = 0.22f * blastLightFlash), Color.Transparent), bCenter, bRad),
                                bRad, bCenter
                            )
                        }

                        // Golden Sunset / Daylight Sun-Path Glints
                        if (atmosphere == NavalSeaAtmosphere.SUNSET || atmosphere == NavalSeaAtmosphere.DAYLIGHT) {
                            for (sr in 0..9) {
                                val fy = (sr + 0.5f) / 10f
                                val sp = p3(nf * (0.50f + sin(radarTimeSec * 2.3f + sr) * 0.05f), nf * fy, 0.005f)
                                val sw = (20f + (1f - fy) * 44f).dp.toPx()
                                drawOval(atmosphere.glintColor.copy(alpha = if (atmosphere == NavalSeaAtmosphere.SUNSET) 0.18f else 0.10f), Offset(sp.x - sw * 0.5f, sp.y - 2.dp.toPx()), Size(sw, 4.dp.toPx()))
                            }
                        }

                        // 3. Subtle Nautical Chart Grid Lines & Coordinates
                        chartPaint.textSize = (w / n * 0.20f).coerceIn(12f, 21f)
                        chartPaint.color = atmosphere.glintColor.copy(alpha = 0.72f).toArgb()
                        for (i in 0..n) {
                            val fi = i.toFloat()
                            drawLine(atmosphere.glintColor.copy(alpha = 0.16f), p3(fi, 0f, 0f), p3(fi, nf, 0f), 1.dp.toPx())
                            drawLine(atmosphere.glintColor.copy(alpha = 0.16f), p3(0f, fi, 0f), p3(nf, fi, 0f), 1.dp.toPx())
                            if (i < n) {
                                val colLbl = p3(fi + 0.5f, -0.24f, 0f); val rowLbl = p3(-0.28f, fi + 0.58f, 0f)
                                nc.drawText(('A' + i).toString(), colLbl.x, colLbl.y, chartPaint)
                                nc.drawText((i + 1).toString(), rowLbl.x, rowLbl.y, chartPaint)
                            }
                        }

                        // 4. 3D Volumetric Sonar Wave Domes
                        for (so in sonarPulses) {
                            val p = so.progress.coerceIn(0f, 1f)
                            val sc = p3(so.centerGx, so.centerGy, 0.02f)
                            val sEdge = p3(so.centerGx + 0.3f + p * 2.1f, so.centerGy, 0.02f)
                            val rx = abs(sEdge.x - sc.x).coerceAtLeast(8f); val ry = rx * (1f - tilt * 0.52f)
                            drawOval(Color(0xFF2EE6A6).copy(alpha = (1f - p) * 0.26f), Offset(sc.x - rx, sc.y - ry), Size(rx * 2f, ry * 2f))
                            drawOval(Color(0xFF6EE7B7).copy(alpha = (1f - p) * 0.88f), Offset(sc.x - rx, sc.y - ry), Size(rx * 2f, ry * 2f), style = Stroke(2.5.dp.toPx()))
                        }

                        // 5. PIXEL-TEXTURED 3D WARSHIPS (Depth-Sorted Back-to-Front with Live Sinking Animation!)
                        val sinkMap = if (showPlayerBoard) playerSinkAnims else enemySinkAnims
                        val shipsToDraw = (if (showPlayerBoard) playerShips else enemyShips.filter { isShipSunk(it, enemyFog) || battleStatus != "PLAYING" })
                            .sortedBy { sh ->
                                val avgC = sh.cells.map { it.first + 0.5f }.average().toFloat()
                                val avgR = sh.cells.map { it.second + 0.5f }.average().toFloat()
                                p3(avgC, avgR, 0f).y
                            }
                        for (ship in shipsToDraw) {
                            val sunk = isShipSunk(ship, if (showPlayerBoard) playerHits else enemyFog)
                            val sinkProg = if (sunk) (sinkMap[ship.id] ?: 1f) else 0f
                            draw3DTexturedWarship(ship, n, tilt, yaw, sunk, sinkProg, atmosphere, lightningFlash, radarTimeSec, texPaint)
                        }

                        // 6. Realistic Floating Sea-Foam Buoys (Misses), Volumetric Hull Fires (Hits) & Sonar Contacts
                        val activeGrid = if (showPlayerBoard) playerHits else enemyFog
                        for (r in 0 until n) for (c in 0 until n) {
                            val st = activeGrid[r][c]
                            if (st == 0) continue
                            val cellZ = if (st == 2) 0.16f else 0.01f
                            val cpt = p3(c + 0.5f, r + 0.5f, cellZ)
                            val edgePt = p3(c + 0.90f, r + 0.5f, cellZ)
                            val rx = abs(edgePt.x - cpt.x).coerceAtLeast(6f); val ry = rx * (1f - tilt * 0.52f)
                            when (st) {
                                1 -> {
                                    // Subtle realistic breaking sea-foam patch + gently bobbing floating buoy!
                                    val bob = sin(radarTimeSec * 3.2f + c * 1.7f + r) * 2.dp.toPx()
                                    if (NavalTextureAtlas.ready) {
                                        spritePaint.alpha = 115
                                        spriteRect.set(cpt.x - rx * 0.78f, cpt.y - ry * 0.78f, cpt.x + rx * 0.78f, cpt.y + ry * 0.78f)
                                        nc.drawBitmap(NavalTextureAtlas.splashPlumeSprite, null, spriteRect, spritePaint)
                                    }
                                    drawOval(Color(0xFFBAE6FD).copy(alpha = 0.36f), Offset(cpt.x - rx * 0.55f, cpt.y - ry * 0.55f), Size(rx * 1.1f, ry * 1.1f), style = Stroke(1.2.dp.toPx()))
                                    drawCircle(Color(0xFF0284C7), 3.dp.toPx(), Offset(cpt.x, cpt.y + bob))
                                    drawCircle(Color.White, 1.5.dp.toPx(), Offset(cpt.x, cpt.y + bob - 1f))
                                }
                                2 -> {
                                    // Realistic Scorched Blast Crater + Animated Organic Fireball Sprite!
                                    val fl = 0.84f + 0.22f * sin(radarTimeSec * 14f + c * 2.1f + r)
                                    val sway = sin(radarTimeSec * 8f + c + r) * rx * 0.14f
                                    drawOval(Color(0xFF0A0404).copy(alpha = 0.85f), Offset(cpt.x - rx * 0.65f, cpt.y - ry * 0.65f), Size(rx * 1.3f, ry * 1.3f))
                                    if (NavalTextureAtlas.ready) {
                                        val fR = rx * 0.92f * fl
                                        spritePaint.alpha = 235
                                        spriteRect.set(cpt.x + sway - fR, cpt.y - fR * 1.35f, cpt.x + sway + fR, cpt.y + fR * 0.45f)
                                        nc.drawBitmap(NavalTextureAtlas.fireballSprite, null, spriteRect, spritePaint)
                                    }
                                }
                                3 -> {
                                    val bp = 0.65f + 0.35f * sin(radarTimeSec * 8f)
                                    drawOval(Color(0xFFFACC15).copy(alpha = 0.30f * bp), Offset(cpt.x - rx * 0.85f, cpt.y - ry * 0.85f), Size(rx * 1.7f, ry * 1.7f))
                                    drawOval(Color(0xFFFACC15), Offset(cpt.x - rx * 0.45f, cpt.y - ry * 0.45f), Size(rx * 0.9f, ry * 0.9f), style = Stroke(2.dp.toPx()))
                                    val beaconTop = p3(c + 0.5f, r + 0.5f, 0.28f)
                                    drawLine(Color(0xFFFACC15).copy(alpha = 0.78f), cpt, beaconTop, 1.8.dp.toPx(), StrokeCap.Round)
                                    drawCircle(Color.White, 3.dp.toPx(), beaconTop)
                                }
                            }
                        }

                        // 7. REALISTIC MULTI-STAGE FROTHY WATER SPLASH PLUMES (Uses Organic Spray Sprite!)
                        for (g in geysers) {
                            val p = g.progress.coerceIn(0f, 1f)
                            val rise = sin(p * PI).toFloat()
                            val basePt = p3(g.gx, g.gy, 0.01f)
                            val midPt = p3(g.gx, g.gy, g.maxHeightZ * rise * 0.52f)
                            val tipPt = p3(g.gx, g.gy, g.maxHeightZ * rise)
                            if (NavalTextureAtlas.ready) {
                                val baseW = (w / n) * (0.48f + 0.38f * p)
                                val alphaI = ((1f - p * p) * 240f).roundToInt().coerceIn(0, 255)
                                spritePaint.alpha = alphaI
                                // Base frothy boil
                                spriteRect.set(basePt.x - baseW, basePt.y - baseW * 0.65f, basePt.x + baseW, basePt.y + baseW * 0.45f)
                                nc.drawBitmap(NavalTextureAtlas.splashPlumeSprite, null, spriteRect, spritePaint)
                                // Rising middle column spray
                                val midW = baseW * 0.72f
                                spriteRect.set(midPt.x - midW, midPt.y - midW * 1.1f, midPt.x + midW, midPt.y + midW * 0.8f)
                                nc.drawBitmap(NavalTextureAtlas.splashPlumeSprite, null, spriteRect, spritePaint)
                                // Feathered misty crown crest
                                val tipW = baseW * (0.45f + p * 0.40f)
                                spriteRect.set(tipPt.x - tipW, tipPt.y - tipW, tipPt.x + tipW, tipPt.y + tipW)
                                nc.drawBitmap(NavalTextureAtlas.splashPlumeSprite, null, spriteRect, spritePaint)
                            }
                        }

                        // 8. Volumetric Impact Explosion Fireballs!
                        for (ex in explosions) {
                            val p = ex.progress.coerceIn(0f, 1f)
                            val ePt = p3(ex.gx, ex.gy, ex.gz + p * 0.25f)
                            val eRad = (w / n) * ex.scale * (0.38f + 1.10f * sin(p * PI * 0.7f).toFloat())
                            if (NavalTextureAtlas.ready) {
                                spritePaint.alpha = ((1f - p * p) * 255f).roundToInt().coerceIn(0, 255)
                                spriteRect.set(ePt.x - eRad, ePt.y - eRad, ePt.x + eRad, ePt.y + eRad)
                                nc.drawBitmap(NavalTextureAtlas.fireballSprite, null, spriteRect, spritePaint)
                            }
                        }

                        // 9. Target Reticle
                        targetReticleCell?.let { (tc, tr) ->
                            if (!showPlayerBoard && battleStatus == "PLAYING") {
                                val r0 = p3(tc + 0.08f, tr + 0.08f, 0.015f); val r1 = p3(tc + 0.92f, tr + 0.08f, 0.015f)
                                val r2 = p3(tc + 0.92f, tr + 0.92f, 0.015f); val r3 = p3(tc + 0.08f, tr + 0.92f, 0.015f)
                                val retPath = Path().apply { moveTo(r0.x, r0.y); lineTo(r1.x, r1.y); lineTo(r2.x, r2.y); lineTo(r3.x, r3.y); close() }
                                drawPath(retPath, (if (airstrikeArmed) Color(0xFFFFAB40) else Color(0xFF38BDF8)).copy(alpha = 0.72f), style = Stroke(1.8.dp.toPx()))
                            }
                        }

                        // 10. 3D Parabolic Cruise Missiles & Enemy Shells
                        for (m in missiles) {
                            val p = m.progress.coerceIn(0f, 1f)
                            val mgx = m.startGx + (m.targetGx - m.startGx) * p
                            val mgy = m.startGy + (m.targetGy - m.startGy) * p
                            val mgz = 4f * m.peakZ * p * (1f - p)
                            val groundPt = p3(mgx, mgy, 0.01f); val airPt = p3(mgx, mgy, mgz)
                            drawCircle(Color.Black.copy(alpha = 0.42f * (1f - mgz * 0.20f)), 5.dp.toPx(), groundPt)
                            val nextP = (p + 0.03f).coerceAtMost(1f)
                            val nextAir = p3(m.startGx + (m.targetGx - m.startGx) * nextP, m.startGy + (m.targetGy - m.startGy) * nextP, 4f * m.peakZ * nextP * (1f - nextP))
                            val angDeg = (atan2((nextAir.y - airPt.y).toDouble(), (nextAir.x - airPt.x).toDouble()) * 180.0 / PI).toFloat()
                            rotate(degrees = angDeg, pivot = airPt) {
                                drawOval(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFFFF6E40), Color(0xFFFEF08A)), airPt.x - 36.dp.toPx(), airPt.x), Offset(airPt.x - 36.dp.toPx(), airPt.y - 4.dp.toPx()), Size(36.dp.toPx(), 8.dp.toPx()))
                                drawRoundRect(Color(0xFFF8FAFC), Offset(airPt.x - 9.dp.toPx(), airPt.y - 2.5.dp.toPx()), Size(18.dp.toPx(), 5.dp.toPx()), CornerRadius(3f, 3f))
                                drawCircle(if (m.isEnemyShell) Color(0xFFFF1744) else Color(0xFF38BDF8), 2.8.dp.toPx(), Offset(airPt.x + 8.dp.toPx(), airPt.y))
                            }
                        }

                        // 11. Twin 3D Fighter Jets Airstrike
                        for (sq in jetSquadrons) {
                            val jetGx = -1.6f + sq.progress * (n + 3.2f)
                            for (wingOffset in floatArrayOf(-0.38f, 0.38f)) {
                                val jgy = sq.rowIndex + 0.5f + wingOffset
                                val jShadow = p3(jetGx, jgy, 0.02f); val jAir = p3(jetGx, jgy, 1.35f)
                                val jAhead = p3(jetGx + 0.5f, jgy, 1.35f)
                                val ang = (atan2((jAhead.y - jAir.y).toDouble(), (jAhead.x - jAir.x).toDouble()) * 180.0 / PI).toFloat()
                                rotate(degrees = ang, pivot = jShadow) {
                                    val sh = Path().apply { moveTo(jShadow.x + 14.dp.toPx(), jShadow.y); lineTo(jShadow.x - 10.dp.toPx(), jShadow.y - 12.dp.toPx()); lineTo(jShadow.x - 5.dp.toPx(), jShadow.y); lineTo(jShadow.x - 10.dp.toPx(), jShadow.y + 12.dp.toPx()); close() }
                                    drawPath(sh, Color.Black.copy(alpha = 0.36f))
                                }
                                rotate(degrees = ang, pivot = jAir) {
                                    // Wingtip contrails
                                    drawLine(Color.White.copy(alpha = 0.32f), Offset(jAir.x - 11.dp.toPx(), jAir.y - 15.dp.toPx()), Offset(jAir.x - 54.dp.toPx(), jAir.y - 15.dp.toPx()), 1.4.dp.toPx(), StrokeCap.Round)
                                    drawLine(Color.White.copy(alpha = 0.32f), Offset(jAir.x - 11.dp.toPx(), jAir.y + 15.dp.toPx()), Offset(jAir.x - 54.dp.toPx(), jAir.y + 15.dp.toPx()), 1.4.dp.toPx(), StrokeCap.Round)
                                    drawOval(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFF38BDF8), Color(0xFFFEF08A)), jAir.x - 36.dp.toPx(), jAir.x - 6.dp.toPx()), Offset(jAir.x - 36.dp.toPx(), jAir.y - 4.dp.toPx()), Size(30.dp.toPx(), 8.dp.toPx()))
                                    val jetP = Path().apply { moveTo(jAir.x + 18.dp.toPx(), jAir.y); lineTo(jAir.x - 11.dp.toPx(), jAir.y - 15.dp.toPx()); lineTo(jAir.x - 6.dp.toPx(), jAir.y); lineTo(jAir.x - 11.dp.toPx(), jAir.y + 15.dp.toPx()); close() }
                                    drawPath(jetP, Brush.verticalGradient(listOf(Color(0xFFF8FAFC), Color(0xFF94A3B8)), jAir.y - 15.dp.toPx(), jAir.y + 15.dp.toPx()))
                                    drawPath(jetP, Color(0xFF1E293B), style = Stroke(1.2.dp.toPx()))
                                    drawCircle(Color(0xFF38BDF8), 3.dp.toPx(), Offset(jAir.x + 4.dp.toPx(), jAir.y))
                                }
                            }
                        }

                        drawPath(seaSurface, radarCol.copy(alpha = 0.68f), style = Stroke(2.dp.toPx()))

                        // 12. Volumetric Rotating Dark Smoke Clouds, Shockwaves & Gravity Sparks!
                        for (rp in ripples) { val p = rp.progress.coerceIn(0f, 1f); drawCircle(rp.color.copy(alpha = (1f - p) * 0.78f), rp.maxRadius * p, Offset(rp.x, rp.y), style = Stroke(2.4.dp.toPx() * (1f - p))) }
                        if (NavalTextureAtlas.ready) {
                            for (sm in smokePuffs) {
                                val lf = sm.life.coerceIn(0f, 1f)
                                val halfS = sm.sizePx * 0.5f
                                spritePaint.alpha = (lf * (if (sm.isFireGlow) 205f else 175f)).roundToInt().coerceIn(0, 255)
                                nc.save()
                                nc.rotate(sm.rotationDeg, sm.x, sm.y)
                                spriteRect.set(sm.x - halfS, sm.y - halfS, sm.x + halfS, sm.y + halfS)
                                nc.drawBitmap(if (sm.isFireGlow) NavalTextureAtlas.fireballSprite else NavalTextureAtlas.smokeCloudSprite, null, spriteRect, spritePaint)
                                nc.restore()
                            }
                        }
                        for (sp in sparks) {
                            val lf = sp.life.coerceIn(0f, 1f)
                            drawCircle(sp.color.copy(alpha = lf), sp.radius * (0.3f + 0.7f * lf), Offset(sp.x, sp.y))
                        }

                        // 13. Floating 3D Combat Callouts
                        calloutPaint.textSize = 15.sp.toPx()
                        for (co in callouts) {
                            val p = co.progress.coerceIn(0f, 1f)
                            val pt = p3(co.gx, co.gy, 0.35f + p * 0.85f)
                            calloutPaint.color = co.color.copy(alpha = (1f - p).coerceIn(0f, 1f)).toArgb()
                            nc.drawText(co.text, pt.x, pt.y, calloutPaint)
                        }

                        // 14. Storm Rain & Lightning
                        if (atmosphere == NavalSeaAtmosphere.STORM) {
                            for (rd in rainDrops) {
                                val rx = rd.xNorm * w; val ry = rd.yNorm * h
                                drawLine(Color(0xFFCBD5E1).copy(alpha = 0.32f), Offset(rx, ry), Offset(rx - rd.lenPx * 0.32f, ry + rd.lenPx), 1.1.dp.toPx(), StrokeCap.Round)
                            }
                            if (lightningFlash > 0.08f) {
                                drawRect(Color(0xFFE0F2FE).copy(alpha = lightningFlash * 0.24f))
                                if (lightningFlash > 0.55f) {
                                    val bolt = Path().apply { moveTo(w * 0.74f, 0f); lineTo(w * 0.66f, h * 0.16f); lineTo(w * 0.72f, h * 0.24f); lineTo(w * 0.61f, h * 0.42f) }
                                    drawPath(bolt, Color.White.copy(alpha = lightningFlash), style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round))
                                }
                            }
                        }
                    }
                }

                if (battleStatus != "PLAYING") {
                    Card(modifier = Modifier.fillMaxWidth(0.84f).border(1.5.dp, Color(0xFF2EE6A6), RoundedCornerShape(24.dp)), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xEE071724))) {
                        Column(modifier = Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(if (battleStatus == "VICTORY") Icons.Rounded.EmojiEvents else Icons.Rounded.WarningAmber, null, tint = if (battleStatus == "VICTORY") Color(0xFFFFD54F) else Color(0xFFFF5252), modifier = Modifier.size(44.dp))
                            Text(if (battleStatus == "VICTORY") (if (isEn) "FLEET DESTROYED!" else "ניצחון ימי מוחץ!") else (if (isEn) "FLEET LOST!" else "הצי שלך טובע!"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                            Text(if (isEn) "Score: $battleScore • Accuracy $accuracyPct%" else "ניקוד: $battleScore • דיוק $accuracyPct%", color = Color(0xFF2EE6A6), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Button(
                                onClick = { if (battleStatus == "VICTORY") initCampaign((stage + 1).coerceAtMost(ARCADE_MAX_STAGES)) else initCampaign(stage, fleetSeedOffset = System.nanoTime()) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2EE6A6), contentColor = Color(0xFF041016)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) { Text(if (battleStatus == "VICTORY") (if (isEn) "Next Campaign (${stage + 1})" else "לקרב הבא (${stage + 1})") else (if (isEn) "Retry Battle" else "נסה שוב"), fontWeight = FontWeight.Black) }
                        }
                    }
                }
            }

            // Bottom Tactical Weapons Deck (Sonar, Salvo, Fighter Jets, Shuffle Fleet)
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = { if (sonarCharges > 0) { sonarArmed = !sonarArmed; salvoArmed = false; airstrikeArmed = false; showPlayerBoard = false } },
                    enabled = sonarCharges > 0 && battleStatus == "PLAYING",
                    colors = ButtonDefaults.buttonColors(containerColor = if (sonarArmed) Color(0xFFFFD54F) else Color(0xFF0F2D3A), contentColor = if (sonarArmed) Color(0xFF041016) else Color(0xFF2EE6A6)),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) { Icon(Icons.Rounded.MyLocation, null, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(3.dp)); Text(if (isEn) "Sonar($sonarCharges)" else "סונאר($sonarCharges)", fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1) }

                Button(
                    onClick = { if (salvoCharges > 0) { salvoArmed = !salvoArmed; sonarArmed = false; airstrikeArmed = false; showPlayerBoard = false } },
                    enabled = salvoCharges > 0 && battleStatus == "PLAYING",
                    colors = ButtonDefaults.buttonColors(containerColor = if (salvoArmed) Color(0xFFFF5252) else Color(0xFF2A1424), contentColor = if (salvoArmed) Color.White else Color(0xFFFF80AB)),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) { Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(2.dp)); Text(if (isEn) "Salvo($salvoCharges)" else "מטח($salvoCharges)", fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1) }

                Button(
                    onClick = { if (airstrikeCharges > 0) { airstrikeArmed = !airstrikeArmed; sonarArmed = false; salvoArmed = false; showPlayerBoard = false } },
                    enabled = airstrikeCharges > 0 && battleStatus == "PLAYING",
                    colors = ButtonDefaults.buttonColors(containerColor = if (airstrikeArmed) Color(0xFFFFAB40) else Color(0xFF2B2010), contentColor = if (airstrikeArmed) Color(0xFF041016) else Color(0xFFFFD54F)),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) { Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(15.dp)); Spacer(Modifier.width(2.dp)); Text(if (isEn) "Jets($airstrikeCharges)" else "מטוסים($airstrikeCharges)", fontSize = 11.sp, fontWeight = FontWeight.Black, maxLines = 1) }

                if (shotsFired == 0) {
                    OutlinedButton(
                        onClick = { initCampaign(stage, fleetSeedOffset = System.nanoTime()) },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Color(0xFF38C6FF).copy(alpha = 0.55f)),
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.height(44.dp)
                    ) { Icon(Icons.Rounded.Shuffle, null, tint = Color(0xFF38C6FF), modifier = Modifier.size(17.dp)) }
                }
            }
        }
    }
}

// =====================================================================
// GAME 3: QUANTUM MINESWEEPER — 5,000 BALANCED CRYSTAL GRIDS!
// =====================================================================

private data class MineStageSpec(val cols: Int, val rows: Int, val mines: Int)

private object QuantumMinesSpec {
    fun forStage(stage: Int): MineStageSpec = when {
        stage <= 4 -> MineStageSpec(7, 9, 8 + stage)
        stage <= 15 -> MineStageSpec(8, 10, 12 + (stage % 5))
        stage <= 60 -> MineStageSpec(9, 12, 16 + (stage % 7))
        else -> MineStageSpec(10, 13, 21 + (stage % 8))
    }
}

@Composable
fun QuantumMinesweeperGameDialog(
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { ArcadeOfflineSoundBank.warmUp(ctx) }

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "minesweeper")) }
    var sfxOn by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }

    var spec by remember { mutableStateOf(QuantumMinesSpec.forStage(stage)) }
    var mines by remember { mutableStateOf(Array(13) { BooleanArray(10) }) }
    var adjCounts by remember { mutableStateOf(Array(13) { IntArray(10) }) }
    var revealed by remember { mutableStateOf(Array(13) { BooleanArray(10) }) }
    var flagged by remember { mutableStateOf(Array(13) { BooleanArray(10) }) }
    var minesGenerated by remember { mutableStateOf(false) }

    var flagMode by remember { mutableStateOf(false) }
    var hintsLeft by remember { mutableIntStateOf(1) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var gameStatus by remember { mutableStateOf("PLAYING") }
    var boardVersion by remember { mutableIntStateOf(0) }

    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    val shakeX = remember { Animatable(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    val biome = remember(stage) { biomeForStage(stage + 4) }

    fun spawnMineSparks(c: Int, r: Int, color: Color, count: Int) {
        val cell = min(boardW / spec.cols, boardH / spec.rows)
        val ox = (boardW - cell * spec.cols) * 0.5f; val oy = (boardH - cell * spec.rows) * 0.5f
        val px = ox + (c + 0.5f) * cell; val py = oy + (r + 0.5f) * cell
        for (i in 0 until count) {
            val a = Random.nextDouble(0.0, 2.0 * PI); val sp = Random.nextFloat() * 280f + 70f
            sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat(), 1f, Random.nextFloat() * 4f + 1.8f, if (i % 3 == 0) Color.White else color))
        }
        ripples.add(ArcadeRipple(px, py, 0f, cell * 2.4f, color))
        if (sparks.size > 160) sparks.subList(0, sparks.size - 160).clear()
    }

    fun startStage(newStage: Int) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        val sp = QuantumMinesSpec.forStage(stage)
        spec = sp
        mines = Array(sp.rows) { BooleanArray(sp.cols) }
        adjCounts = Array(sp.rows) { IntArray(sp.cols) }
        revealed = Array(sp.rows) { BooleanArray(sp.cols) }
        flagged = Array(sp.rows) { BooleanArray(sp.cols) }
        minesGenerated = false; flagMode = false; hintsLeft = 1; elapsedSec = 0f; gameStatus = "PLAYING"
        sparks.clear(); ripples.clear(); boardVersion++
    }

    LaunchedEffect(Unit) { startStage(stage) }

    LaunchedEffect(gameStatus, minesGenerated) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = nowNs
                if (gameStatus == "PLAYING" && minesGenerated) elapsedSec += dt
                val sIt = sparks.iterator(); while (sIt.hasNext()) { val p = sIt.next(); p.x += p.vx * dt; p.y += p.vy * dt; p.life -= dt * 2.3f; if (p.life <= 0f) sIt.remove() }
                val rIt = ripples.iterator(); while (rIt.hasNext()) { val r = rIt.next(); r.progress += dt * 2.8f; if (r.progress >= 1f) rIt.remove() }
                frameTick = nowNs
            }
        }
    }

    fun placeMinesSafely(safeC: Int, safeR: Int) {
        val rng = Random(stage.toLong() * 54121L + safeR * 97L + safeC * 31L)
        val mGrid = Array(spec.rows) { BooleanArray(spec.cols) }
        val candidates = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until spec.rows) for (c in 0 until spec.cols) if (abs(c - safeC) > 1 || abs(r - safeR) > 1) candidates.add(c to r)
        candidates.shuffle(rng)
        val count = min(spec.mines, candidates.size)
        for (i in 0 until count) { val (mc, mr) = candidates[i]; mGrid[mr][mc] = true }
        val adj = Array(spec.rows) { IntArray(spec.cols) }
        for (r in 0 until spec.rows) for (c in 0 until spec.cols) {
            var sum = 0
            for (dr in -1..1) for (dc in -1..1) {
                val nr = r + dr; val nc = c + dc
                if (nr in 0 until spec.rows && nc in 0 until spec.cols && mGrid[nr][nc]) sum++
            }
            adj[r][c] = sum
        }
        mines = mGrid; adjCounts = adj; minesGenerated = true
    }

    fun checkVictory() {
        var safeUnrevealed = 0
        for (r in 0 until spec.rows) for (c in 0 until spec.cols) if (!mines[r][c] && !revealed[r][c]) safeUnrevealed++
        if (safeUnrevealed == 0) {
            gameStatus = "WON"
            val score = max(300, 1500 - elapsedSec.roundToInt() * 6 + stage * 20)
            ArcadeProgressStore.recordWin(ctx, "minesweeper", stage, score)
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.VICTORY, volume = 0.90f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            spawnMineSparks(spec.cols / 2, spec.rows / 2, Color(0xFF2EE6A6), 36)
        }
    }

    fun revealCell(startC: Int, startR: Int) {
        if (gameStatus != "PLAYING") return
        if (startC !in 0 until spec.cols || startR !in 0 until spec.rows) return
        if (flagged[startR][startC]) return
        if (!minesGenerated) placeMinesSafely(startC, startR)

        if (revealed[startR][startC]) {
            val needed = adjCounts[startR][startC]
            if (needed > 0) {
                var adjFlagged = 0
                for (dr in -1..1) for (dc in -1..1) {
                    val nr = startR + dr; val nc = startC + dc
                    if (nr in 0 until spec.rows && nc in 0 until spec.cols && flagged[nr][nc]) adjFlagged++
                }
                if (adjFlagged == needed) {
                    for (dr in -1..1) for (dc in -1..1) {
                        val nr = startR + dr; val nc = startC + dc
                        if (nr in 0 until spec.rows && nc in 0 until spec.cols && !revealed[nr][nc] && !flagged[nr][nc]) revealCell(nc, nr)
                    }
                }
            }
            return
        }

        if (mines[startR][startC]) {
            revealed[startR][startC] = true
            gameStatus = "LOST"
            boardVersion++
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SINK, volume = 0.92f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            spawnMineSparks(startC, startR, Color(0xFFFF1744), 38)
            scope.launch { shakeX.snapTo(-16f); shakeX.animateTo(16f, tween(45)); shakeX.animateTo(0f, spring(0.45f, 440f)) }
            return
        }

        val q = ArrayDeque<Pair<Int, Int>>()
        q.add(startC to startR)
        revealed[startR][startC] = true
        var opened = 0
        while (q.isNotEmpty()) {
            val (cx, cy) = q.removeFirst()
            opened++
            if (adjCounts[cy][cx] == 0) {
                for (dr in -1..1) for (dc in -1..1) {
                    val nx = cx + dc; val ny = cy + dr
                    if (nx in 0 until spec.cols && ny in 0 until spec.rows && !revealed[ny][nx] && !flagged[ny][nx] && !mines[ny][nx]) {
                        revealed[ny][nx] = true; q.add(nx to ny)
                    }
                }
            }
        }
        boardVersion++
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, volume = 0.72f, rate = (1.0f + min(opened, 10) * 0.03f))
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        spawnMineSparks(startC, startR, biome.wallHighlight, min(20, 6 + opened))
        checkVictory()
    }

    fun toggleFlag(c: Int, r: Int) {
        if (gameStatus != "PLAYING") return
        if (c !in 0 until spec.cols || r !in 0 until spec.rows) return
        if (revealed[r][c]) return
        flagged[r][c] = !flagged[r][c]
        boardVersion++
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_FLAG, volume = 0.75f, rate = if (flagged[r][c]) 1.05f else 0.85f)
    }

    val flagsPlaced = remember(boardVersion) {
        var cnt = 0
        for (r in 0 until spec.rows) for (c in 0 until spec.cols) if (flagged[r][c]) cnt++
        cnt
    }

    val numPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) } }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(biome.bgTop, Color(0xFF040611))))
                .statusBarsPadding()
                .navigationBarsPadding()
                .graphicsLayer { translationX = shakeX.value }
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) { Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(19.dp)) }
                LockedStagePill(stage = stage, accent = Color(0xFFFF5286), isEn = isEn)
                IconButton(onClick = { sfxOn = !sfxOn; ArcadeOfflineSoundBank.enabled = sfxOn }, modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.50f))) { Icon(if (sfxOn) Icons.Rounded.VolumeUp else Icons.Rounded.DoNotDisturbOn, null, tint = if (sfxOn) Color(0xFFFF5286) else SpotifySubtle, modifier = Modifier.size(18.dp)) }
            }

            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.WarningAmber, null, tint = Color(0xFFFF5286), modifier = Modifier.size(16.dp))
                    Text("${(spec.mines - flagsPlaced).coerceAtLeast(0)}", color = Color.White, fontWeight = FontWeight.Black, fontSize = 15.sp)
                }
                Text("${elapsedSec.roundToInt()}s • ${spec.cols}×${spec.rows}", color = Color(0xFFBBD6FA), fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (hintsLeft > 0) Color(0xFF2EE6A6).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f))
                        .border(1.dp, if (hintsLeft > 0) Color(0xFF2EE6A6) else Color.White.copy(alpha = 0.14f), RoundedCornerShape(50))
                        .clickable(enabled = hintsLeft > 0 && gameStatus == "PLAYING") {
                            if (!minesGenerated) revealCell(spec.cols / 2, spec.rows / 2)
                            else {
                                var found: Pair<Int, Int>? = null
                                for (r in 0 until spec.rows) for (c in 0 until spec.cols) if (!mines[r][c] && !revealed[r][c]) { found = c to r; break }
                                if (found != null) { hintsLeft--; revealCell(found.first, found.second) }
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) { Text(if (isEn) "Scan ($hintsLeft)" else "סורק ($hintsLeft)", color = if (hintsLeft > 0) Color(0xFF2EE6A6) else SpotifySubtle, fontSize = 11.sp, fontWeight = FontWeight.Black) }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                            .pointerInput(spec, flagMode, gameStatus) {
                                detectTapGestures(
                                    onTap = { off ->
                                        val cell = min(boardW / spec.cols, boardH / spec.rows)
                                        val ox = (boardW - cell * spec.cols) * 0.5f; val oy = (boardH - cell * spec.rows) * 0.5f
                                        val c = ((off.x - ox) / cell).toInt(); val r = ((off.y - oy) / cell).toInt()
                                        if (flagMode) toggleFlag(c, r) else revealCell(c, r)
                                    },
                                    onLongPress = { off ->
                                        val cell = min(boardW / spec.cols, boardH / spec.rows)
                                        val ox = (boardW - cell * spec.cols) * 0.5f; val oy = (boardH - cell * spec.rows) * 0.5f
                                        toggleFlag(((off.x - ox) / cell).toInt(), ((off.y - oy) / cell).toInt())
                                    }
                                )
                            }
                    ) {
                        @Suppress("UNUSED_VARIABLE") val tick = frameTick
                        @Suppress("UNUSED_VARIABLE") val ver = boardVersion
                        val cell = min(size.width / spec.cols, size.height / spec.rows)
                        val ox = (size.width - cell * spec.cols) * 0.5f; val oy = (size.height - cell * spec.rows) * 0.5f
                        val pad = (cell * 0.06f).coerceAtLeast(1.5f)
                        val rad = CornerRadius(cell * 0.18f, cell * 0.18f)

                        numPaint.textSize = cell * 0.54f
                        val numColors = intArrayOf(0, Color(0xFF38E8FF).toArgb(), Color(0xFF2EE6A6).toArgb(), Color(0xFFFF5286).toArgb(), Color(0xFFC084FC).toArgb(), Color(0xFFFFD54F).toArgb(), Color(0xFF00E5FF).toArgb(), Color(0xFFFF80AB).toArgb(), Color.White.toArgb())

                        for (r in 0 until spec.rows) for (c in 0 until spec.cols) {
                            val x = ox + c * cell + pad; val y = oy + r * cell + pad
                            val s = (cell - pad * 2f).coerceAtLeast(4f)
                            val isRev = revealed[r][c]; val isFlag = flagged[r][c]; val isMine = mines[r][c]
                            if (isRev || (gameStatus == "LOST" && isMine)) {
                                drawRoundRect(if (isMine) Color(0xFF3D0C18) else Color(0xFF0B1124), Offset(x, y), Size(s, s), rad)
                                drawRoundRect(if (isMine) Color(0xFFFF5286).copy(alpha = 0.7f) else Color.White.copy(alpha = 0.08f), Offset(x, y), Size(s, s), rad, style = Stroke(1.dp.toPx()))
                                if (isMine) {
                                    val cx = x + s * 0.5f; val cy = y + s * 0.5f
                                    for (k in 0 until 8) {
                                        val a = (k * PI / 4.0).toFloat()
                                        drawLine(Color(0xFFFF5286), Offset(cx + cos(a) * s * 0.14f, cy + sin(a) * s * 0.14f), Offset(cx + cos(a) * s * 0.36f, cy + sin(a) * s * 0.36f), 2.dp.toPx(), StrokeCap.Round)
                                    }
                                    drawCircle(Color(0xFFFF1744), s * 0.22f, Offset(cx, cy))
                                    drawCircle(Color.White, s * 0.07f, Offset(cx - s * 0.06f, cy - s * 0.06f))
                                } else {
                                    val cnt = adjCounts[r][c]
                                    if (cnt > 0) {
                                        numPaint.color = numColors[cnt.coerceIn(1, 8)]
                                        drawContext.canvas.nativeCanvas.drawText(cnt.toString(), x + s * 0.5f, y + s * 0.69f, numPaint)
                                    }
                                }
                            } else {
                                drawRoundRect(Brush.verticalGradient(listOf(lerp(Color(0xFF1D2948), biome.wallBody, 0.45f), Color(0xFF0E162B)), startY = y, endY = y + s), Offset(x, y), Size(s, s), rad)
                                drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(x + 1.5f, y + 1.5f), Size((s - 3f).coerceAtLeast(2f), s * 0.30f), CornerRadius(cell * 0.14f, cell * 0.14f))
                                drawRoundRect(if (isFlag) Color(0xFFFFD54F) else biome.wallHighlight.copy(alpha = 0.35f), Offset(x, y), Size(s, s), rad, style = Stroke(1.2.dp.toPx()))
                                if (isFlag) {
                                    val cx = x + s * 0.5f; val cy = y + s * 0.5f
                                    drawLine(Color.White, Offset(cx - s * 0.12f, cy + s * 0.24f), Offset(cx - s * 0.12f, cy - s * 0.24f), 2.dp.toPx(), StrokeCap.Round)
                                    val flagP = Path().apply { moveTo(cx - s * 0.10f, cy - s * 0.24f); lineTo(cx + s * 0.24f, cy - s * 0.10f); lineTo(cx - s * 0.10f, cy + s * 0.04f); close() }
                                    drawPath(flagP, Color(0xFFFFD54F))
                                }
                            }
                        }
                        for (rp in ripples) { val p = rp.progress.coerceIn(0f, 1f); drawCircle(rp.color.copy(alpha = (1f - p) * 0.78f), rp.maxRadius * p, Offset(rp.x, rp.y), style = Stroke(2.4.dp.toPx() * (1f - p))) }
                        for (sp in sparks) drawCircle(sp.color.copy(alpha = sp.life.coerceIn(0f, 1f)), sp.radius * sp.life.coerceIn(0.2f, 1f), Offset(sp.x, sp.y))
                    }
                }

                if (gameStatus != "PLAYING") {
                    Card(modifier = Modifier.fillMaxWidth(0.84f).border(1.5.dp, if (gameStatus == "WON") Color(0xFF2EE6A6) else Color(0xFFFF5286), RoundedCornerShape(24.dp)), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xEE0B1024))) {
                        Column(modifier = Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(if (gameStatus == "WON") Icons.Rounded.EmojiEvents else Icons.Rounded.WarningAmber, null, tint = if (gameStatus == "WON") Color(0xFFFFD54F) else Color(0xFFFF5286), modifier = Modifier.size(44.dp))
                            Text(if (gameStatus == "WON") (if (isEn) "GRID #$stage CLEARED!" else "לוח #$stage פוצח בהצלחה!") else (if (isEn) "PLASMA MINE DETONATED!" else "מוקש פלזמה התפוצץ!"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                            Button(
                                onClick = { if (gameStatus == "WON") startStage((stage + 1).coerceAtMost(ARCADE_MAX_STAGES)) else startStage(stage) },
                                colors = ButtonDefaults.buttonColors(containerColor = if (gameStatus == "WON") Color(0xFF2EE6A6) else Color(0xFFFF5286), contentColor = Color(0xFF050812)),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) { Text(if (gameStatus == "WON") (if (isEn) "Next Grid (${stage + 1})" else "לשלב הבא (${stage + 1})") else (if (isEn) "Try Again" else "נסה שוב"), fontWeight = FontWeight.Black) }
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { flagMode = false },
                    colors = ButtonDefaults.buttonColors(containerColor = if (!flagMode) Color(0xFF38C6FF) else Color.White.copy(alpha = 0.08f), contentColor = if (!flagMode) Color(0xFF050812) else Color.White),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) { Icon(Icons.Rounded.GridView, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (isEn) "Reveal" else "חשוף משבצת", fontWeight = FontWeight.Black) }
                Button(
                    onClick = { flagMode = true },
                    colors = ButtonDefaults.buttonColors(containerColor = if (flagMode) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.08f), contentColor = if (flagMode) Color(0xFF050812) else Color.White),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) { Icon(Icons.Rounded.PushPin, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(if (isEn) "Place Flag" else "סמן דגל", fontWeight = FontWeight.Black) }
            }
        }
    }
}

// =====================================================================
// GAME 4: NEON BRICK BREAKER — 5,000 PROCEDURAL CONSTELLATIONS!
// =====================================================================

private class NeonBrick(val col: Int, val row: Int, var hp: Int, val maxHp: Int, val color: Color, val isExplosive: Boolean = false)
private class NeonBall(var x: Float, var y: Float, var vx: Float, var vy: Float, var fireballSec: Float = 0f)
private class PowerCapsule(var x: Float, var y: Float, val kind: Int)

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
    var paddleXNorm by remember { mutableFloatStateOf(0.5f) }
    var paddleWidthNorm by remember { mutableFloatStateOf(0.24f) }
    var wideTimerSec by remember { mutableFloatStateOf(0f) }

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
        val rowColors = listOf(Color(0xFFFF5286), Color(0xFFFF9E44), Color(0xFFFFD54F), Color(0xFF2EE6A6), Color(0xFF38C6FF), Color(0xFFC084FC), Color(0xFFFF52B5), Color(0xFF00E5FF))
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
        balls.add(NeonBall(x = paddleXNorm, y = 0.80f, vx = speed * 0.55f, vy = -speed))
    }

    fun loadStage(newStage: Int, resetAll: Boolean) {
        stage = newStage.coerceIn(1, ARCADE_MAX_STAGES)
        if (resetAll) { score = 0; lives = 3 }
        paddleXNorm = 0.5f; paddleWidthNorm = 0.24f; wideTimerSec = 0f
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
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.035f)
                lastNs = nowNs

                if (wideTimerSec > 0f) {
                    wideTimerSec = (wideTimerSec - dt).coerceAtLeast(0f)
                    paddleWidthNorm = if (wideTimerSec > 0f) 0.36f else 0.24f
                }

                val topMargin = 0.08f; val brickZoneH = 0.38f
                val bwNorm = 1f / brickCols.toFloat(); val bhNorm = brickZoneH / brickRows.toFloat()
                val paddleY = 0.86f

                val bIt = balls.iterator()
                while (bIt.hasNext()) {
                    val b = bIt.next()
                    if (b.fireballSec > 0f) b.fireballSec = (b.fireballSec - dt).coerceAtLeast(0f)
                    b.x += b.vx * dt; b.y += b.vy * dt

                    if (b.x < 0.02f) { b.x = 0.02f; b.vx = abs(b.vx); ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, 0.45f, 0.85f) }
                    if (b.x > 0.98f) { b.x = 0.98f; b.vx = -abs(b.vx); ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, 0.45f, 0.85f) }
                    if (b.y < 0.02f) { b.y = 0.02f; b.vy = abs(b.vy); ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, 0.45f, 0.95f) }

                    val halfP = paddleWidthNorm * 0.5f
                    if (b.vy > 0f && b.y in (paddleY - 0.025f)..(paddleY + 0.025f) && abs(b.x - paddleXNorm) <= halfP + 0.025f) {
                        val rel = ((b.x - paddleXNorm) / halfP).coerceIn(-1f, 1f)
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
                            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.MINE_CLICK, 0.65f, 0.75f)
                        }
                    }
                    if (b.y > 1.03f) bIt.remove()
                }

                val cIt = capsules.iterator()
                while (cIt.hasNext()) {
                    val cap = cIt.next(); cap.y += 0.30f * dt
                    if (cap.y in (paddleY - 0.03f)..(paddleY + 0.03f) && abs(cap.x - paddleXNorm) <= paddleWidthNorm * 0.55f) {
                        when (cap.kind) {
                            0 -> {
                                val ref = balls.firstOrNull()
                                if (ref != null && balls.size < 5) {
                                    balls.add(NeonBall(ref.x, ref.y, -ref.vx * 1.05f, -abs(ref.vy)))
                                    balls.add(NeonBall(ref.x, ref.y, ref.vx * 0.7f, -abs(ref.vy) * 1.05f))
                                }
                            }
                            1 -> { wideTimerSec = 10f }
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
                                paddleXNorm = (change.position.x / boardW.coerceAtLeast(1f)).coerceIn(paddleWidthNorm * 0.5f, 1f - paddleWidthNorm * 0.5f)
                            }
                        }
                ) {
                    @Suppress("UNUSED_VARIABLE") val tick = frameTick
                    val w = size.width; val h = size.height; val topM = h * 0.08f
                    val bw = w / brickCols.toFloat(); val bh = (h * 0.38f) / brickRows.toFloat()

                    for (br in bricks) {
                        val bx = br.col * bw + 3.dp.toPx(); val by = topM + br.row * bh + 3.dp.toPx()
                        val sw = (bw - 6.dp.toPx()).coerceAtLeast(4f); val sh = (bh - 6.dp.toPx()).coerceAtLeast(4f)
                        drawRoundRect(Brush.verticalGradient(listOf(br.color, br.color.copy(alpha = 0.52f)), startY = by, endY = by + sh), Offset(bx, by), Size(sw, sh), CornerRadius(6.dp.toPx(), 6.dp.toPx()))
                        if (br.hp > 1 || br.isExplosive) drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(bx, by), Size(sw, sh), CornerRadius(6.dp.toPx(), 6.dp.toPx()), style = Stroke(1.8.dp.toPx()))
                    }
                    for (cap in capsules) {
                        val col = when (cap.kind) { 0 -> Color(0xFF38C6FF); 1 -> Color(0xFF2EE6A6); else -> Color(0xFFFF6E40) }
                        drawRoundRect(col, Offset(cap.x * w - 16.dp.toPx(), cap.y * h - 8.dp.toPx()), Size(32.dp.toPx(), 16.dp.toPx()), CornerRadius(10.dp.toPx(), 10.dp.toPx()))
                        drawCircle(Color.White, 3.dp.toPx(), Offset(cap.x * w, cap.y * h))
                    }
                    val pw = paddleWidthNorm * w; val px = paddleXNorm * w - pw * 0.5f; val py = h * 0.86f
                    drawRoundRect(Color(0xFF38C6FF).copy(alpha = 0.32f), Offset(px - 4.dp.toPx(), py - 4.dp.toPx()), Size(pw + 8.dp.toPx(), 22.dp.toPx()), CornerRadius(14.dp.toPx(), 14.dp.toPx()))
                    drawRoundRect(Brush.horizontalGradient(listOf(Color(0xFF38C6FF), Color.White, Color(0xFFC084FC))), Offset(px, py), Size(pw, 14.dp.toPx()), CornerRadius(10.dp.toPx(), 10.dp.toPx()))
                    for (b in balls) {
                        val bx = b.x * w; val by = b.y * h; val isFire = b.fireballSec > 0f
                        drawCircle((if (isFire) Color(0xFFFF6E40) else Color(0xFF38E8FF)).copy(alpha = 0.40f), 14.dp.toPx(), Offset(bx, by))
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
                        onDrag = { change, _ -> touchPos = change.position; if (Random.nextFloat() < 0.25f) ripples.add(ArcadeRipple(change.position.x, change.position.y, 0f, 180f, Color(0xFF00E676))) },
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
                        glyphPaint.color = when { trail == 0 -> Color.White.toArgb(); highlightCyan -> Color(0xFF00E5FF).copy(alpha = fade / 255f).toArgb(); else -> Color(0xFF00E676).copy(alpha = fade / 255f).toArgb() }
                        val chIdx = ((c * 13 + trail * 7 + (elapsedSec * 9f).toInt()) % glyphs.length + glyphs.length) % glyphs.length
                        drawContext.canvas.nativeCanvas.drawText(glyphs[chIdx].toString(), drawX, gy, glyphPaint)
                    }
                }
                for (r in ripples) { val p = r.progress.coerceIn(0f, 1f); drawCircle(r.color.copy(alpha = (1f - p) * 0.65f), r.maxRadius * p, Offset(r.x, r.y), style = Stroke(2.2.dp.toPx() * (1f - p))) }
            }

            Row(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.60f))) { Icon(Icons.Rounded.Close, null, tint = Color(0xFF00E676)) }
                Box(modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.65f)).border(1.dp, Color(0xFF00E676), RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Text(if (isEn) "MATRIX SECRET • DRAG TO BEND CODE" else "סוד המטריקס • גרור את האצבע על הקוד", color = Color(0xFF00E676), fontSize = 11.5.sp, fontWeight = FontWeight.Black)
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
        val palette = listOf(Color(0xFF38C6FF), Color(0xFFFF52B5), Color(0xFF2EE6A6), Color(0xFFFFD54F), Color(0xFFC084FC), Color(0xFFFF6E40))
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
