@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Matrix as AndroidMatrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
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
    NAVAL_TORPEDO("sfx_naval_torpedo"),
    NAVAL_SATELLITE("sfx_naval_satellite"),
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
                val wavDir = File(appCtx.filesDir, "sonify_arcade_wavs_v8").apply { mkdirs() }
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
            ArcadeSoundId.NAVAL_TORPEDO -> {
                // Underwater pneumatic tube launch + churning propeller bubble rush!
                val n = (SR * 920) / 1000
                val buf = FloatArray(n)
                var lp1 = 0.0; var lp2 = 0.0; var hp = 0.0; var ph = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val w = nextNoise()
                    lp1 += 0.09 * (w - lp1); lp2 += 0.09 * (lp1 - lp2)
                    hp += 0.020 * (lp2 - hp)
                    val bubbleRush = (lp2 - hp) * (0.75 + 0.25 * sin(u * 48.0))
                    ph += 2.0 * PI * (120.0 + 95.0 * exp(-u * 8.0)) * dt
                    val tube = sin(ph) * exp(-u * 7.5) * 0.65
                    val env = min(1.0, u / 0.04) * (1.0 - u).pow(0.75)
                    buf[i] = ((tube + bubbleRush * 3.2) * env).toFloat()
                }
                applyWarmReverb(buf, 0.42f, 40, 96, 185)
                masterToPcm16(buf, 0.72f)
            }
            ArcadeSoundId.NAVAL_SATELLITE -> {
                // Futuristic orbital laser sweep harmonic lock-on chime!
                val n = (SR * 1050) / 1000
                val buf = FloatArray(n)
                var ph1 = 0.0; var ph2 = 0.0
                for (i in 0 until n) {
                    val u = i.toDouble() / n.toDouble()
                    val f1 = 360.0 + 680.0 * sin(u * PI * 0.65)
                    ph1 += 2.0 * PI * f1 * dt
                    ph2 += 2.0 * PI * (f1 * 1.502) * dt
                    val pulse = 0.68 + 0.32 * sin(u * 38.0)
                    val env = min(1.0, u / 0.05) * (1.0 - u).pow(0.85)
                    buf[i] = ((0.65 * sin(ph1) + 0.35 * sin(ph2)) * pulse * env).toFloat()
                }
                applyWarmReverb(buf, 0.56f, 68, 150, 280)
                masterToPcm16(buf, 0.74f)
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
            title = state.strings.t("הטבעת ספינות HD • 12 זירות ים ו-5,000 קרבות", "Naval Warfare HD • 12 Ocean Theaters"),
            subtitle = state.strings.t("איים, מגדלור, שחפים ולווייתנים, מוקשים ימיים, ארגזי אספקה, טורפדו, מטוסים ולוויין!", "Islands, lighthouse, wildlife, sea mines, supply crates, torpedoes, jets & satellite!"),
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

private class PacSim60Fps {
    var elapsedSec: Float = 0f
    var pacX: Float = 7f
    var pacY: Float = 13f
    var pacDirX: Int = 1
    var pacDirY: Int = 0
    var desiredDirX: Int = 1
    var desiredDirY: Int = 0
    var smoothPacAngle: Float = 0f
    var frightenedTimer: Float = 0f
    var ghostEatCombo: Int = 0
    var pearlComboTimer: Float = 0f
    var dashEnergy: Float = 1.0f
    var dashActiveSec: Float = 0f
    var speedPadBoostSec: Float = 0f
    var bossRelicRespawnSec: Float = 0f
    var bonusGemActive: Boolean = false
    var bonusGemCollected: Boolean = false
    var bossRelicActive: Boolean = false
    var chompAlt: Boolean = false
    var shakeMag: Float = 0f
    var shakeX: Float = 0f
    var shakeY: Float = 0f
    var zoomPunch: Float = 0f
}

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
    var pearlCombo by remember { mutableIntStateOf(0) }
    var dashPercentUi by remember { mutableIntStateOf(100) }
    var unlockToastText by remember { mutableStateOf<String?>(null) }

    // Non-Compose 60fps simulation holder (eliminates 60Hz full-dialog recompositions!)
    val sim = remember { PacSim60Fps() }
    var frameTick by remember { mutableLongStateOf(0L) }
    var maze by remember { mutableStateOf(PacMazeGenerator.generate(stage)) }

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
        sim.pacX = 7f; sim.pacY = 13f
        sim.pacDirX = 1; sim.pacDirY = 0
        sim.desiredDirX = 1; sim.desiredDirY = 0
        sim.smoothPacAngle = 0f
        sim.frightenedTimer = 0f; sim.ghostEatCombo = 0
        sim.dashActiveSec = 0f; sim.speedPadBoostSec = 0f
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
        sim.bonusGemActive = false; sim.bonusGemCollected = false
        pearlCombo = 0; sim.pearlComboTimer = 0f
        if (resetScoreAndLives) { score = 0; lives = 3; sim.dashEnergy = 1.0f }
        else sim.dashEnergy = (sim.dashEnergy + 0.45f).coerceAtMost(1.0f)
        dashPercentUi = (sim.dashEnergy * 100f).roundToInt()

        sparks.clear(); ripples.clear(); floatingScores.clear()
        if (isBossStage(stage)) {
            val boss = bossForStage(stage)
            activeBoss = boss
            sim.bossRelicActive = true
            sim.bossRelicRespawnSec = 0f
            unlockToastText = if (isEn) "BOSS STAGE: ${boss.bossType.title(true).uppercase()}!" else "קרב בוס: ${boss.bossType.title(false)}!"
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_BOSS_ROAR, volume = 0.85f)
        } else {
            activeBoss = null
            sim.bossRelicActive = false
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
        if (status != "PLAYING" || sim.dashEnergy < 1.0f || sim.dashActiveSec > 0f) return
        sim.dashEnergy = 0f
        dashPercentUi = 0
        sim.dashActiveSec = 0.58f
        sim.zoomPunch = 0.035f
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.82f, rate = 1.25f)
        spawnPacSparks(sim.pacX, sim.pacY, Color(0xFF38E8FF), 18)
        addFloatingScore(sim.pacX, sim.pacY, if (isEn) "SONIC DASH!" else "טורבו!", Color(0xFF38E8FF))
    }

    fun isWalkable(col: Int, row: Int, allowGhostGate: Boolean): Boolean {
        if (row !in 0 until PacMazeGenerator.ROWS) return false
        val wc = (col + PacMazeGenerator.COLS) % PacMazeGenerator.COLS
        if (!allowGhostGate && row == 6 && wc == 7) return false
        return !maze.walls[row][wc]
    }

    fun steer(dx: Int, dy: Int) {
        sim.desiredDirX = dx; sim.desiredDirY = dy
        if (dx == -sim.pacDirX && dy == -sim.pacDirY) { sim.pacDirX = dx; sim.pacDirY = dy }
    }

    fun damagePacMan() {
        if (sim.dashActiveSec > 0f) return // Invulnerable during Phase Dash!
        lives--
        pearlCombo = 0; sim.pearlComboTimer = 0f
        sim.shakeMag = 16f; sim.zoomPunch = 0.04f
        spawnPacSparks(sim.pacX, sim.pacY, Color(0xFFFF3D71), 30)
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DEATH, volume = 0.90f)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        scope.launch { shakeX.snapTo(-14f); shakeX.animateTo(14f, tween(45)); shakeX.animateTo(0f, spring(0.5f, 450f)) }
        if (lives <= 0) status = "GAME_OVER" else resetPositionsOnly()
    }

    LaunchedEffect(status, stage) {
        if (status != "PLAYING") return@LaunchedEffect
        var lastNs = 0L
        while (status == "PLAYING") {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                lastNs = nowNs
                sim.elapsedSec += dt
                val targetAngle = when { sim.pacDirX > 0 -> 0f; sim.pacDirX < 0 -> 180f; sim.pacDirY > 0 -> 90f; else -> 270f }
                var angDiff = (targetAngle - sim.smoothPacAngle) % 360f
                if (angDiff > 180f) angDiff -= 360f
                if (angDiff < -180f) angDiff += 360f
                sim.smoothPacAngle += angDiff * (dt * 22f).coerceAtMost(1f)
                if (sim.shakeMag > 0.1f) {
                    sim.shakeMag *= exp(-dt * 12f)
                    sim.shakeX = sin(sim.elapsedSec * 58f) * sim.shakeMag
                    sim.shakeY = cos(sim.elapsedSec * 49f) * sim.shakeMag * 0.65f
                } else { sim.shakeMag = 0f; sim.shakeX = 0f; sim.shakeY = 0f }
                if (sim.zoomPunch > 0.001f) sim.zoomPunch *= exp(-dt * 10f) else sim.zoomPunch = 0f

                if (sim.frightenedTimer > 0f) {
                    sim.frightenedTimer = (sim.frightenedTimer - dt).coerceAtLeast(0f)
                    if (sim.frightenedTimer <= 0f) sim.ghostEatCombo = 0
                }
                if (sim.pearlComboTimer > 0f) {
                    sim.pearlComboTimer = (sim.pearlComboTimer - dt).coerceAtLeast(0f)
                    if (sim.pearlComboTimer <= 0f) pearlCombo = 0
                }
                if (sim.dashActiveSec > 0f) {
                    sim.dashActiveSec = (sim.dashActiveSec - dt).coerceAtLeast(0f)
                    dashTrails.add(Triple(sim.pacX, sim.pacY, 1f))
                } else {
                    sim.dashEnergy = (sim.dashEnergy + dt * 0.065f).coerceAtMost(1.0f)
                }
                if (sim.speedPadBoostSec > 0f) sim.speedPadBoostSec = (sim.speedPadBoostSec - dt).coerceAtLeast(0f)

                // Boss Relic respawn on Boss Stages
                if (activeBoss != null && !sim.bossRelicActive) {
                    sim.bossRelicRespawnSec -= dt
                    if (sim.bossRelicRespawnSec <= 0f) {
                        sim.bossRelicActive = true
                        spawnPacSparks(7f, 10f, Color(0xFFFFD54F), 16)
                    }
                }

                // Check Frost Warden Chill & Ice Trap Slow
                val chilledByWarden = sim.frightenedTimer <= 0f && sim.dashActiveSec <= 0f && ghosts.any { g ->
                    g.ghostType == PacGhostType.FROST_WARDEN && g.eatenRespawnSec <= 0f && hypot(g.x - sim.pacX, g.y - sim.pacY) < 2.30f
                }
                val chilledByIceTrap = sim.dashActiveSec <= 0f && hazards.any { hz ->
                    hz.kind == 1 && hz.fuseSec <= 0f && hypot(hz.col - sim.pacX, hz.row - sim.pacY) < 0.85f
                }

                // Storm Magnet Electromagnetic Pull!
                if (sim.frightenedTimer <= 0f && sim.dashActiveSec <= 0f) {
                    for (g in ghosts) {
                        if (g.ghostType == PacGhostType.STORM_MAGNET && g.eatenRespawnSec <= 0f && g.releaseDelaySec <= 0f) {
                            val d = hypot(g.x - sim.pacX, g.y - sim.pacY)
                            if (d in 0.75f..3.2f) {
                                val pullX = ((g.x - sim.pacX) / d) * 1.35f * dt
                                val pullY = ((g.y - sim.pacY) / d) * 1.35f * dt
                                if (isWalkable((sim.pacX + pullX).roundToInt(), sim.pacY.roundToInt(), false)) sim.pacX += pullX
                                if (isWalkable(sim.pacX.roundToInt(), (sim.pacY + pullY).roundToInt(), false)) sim.pacY += pullY
                            }
                        }
                    }
                }

                val stageFactor = min(1f, (stage - 1) / 45f)
                val speedBoostMult = when {
                    sim.dashActiveSec > 0f -> 1.95f
                    sim.speedPadBoostSec > 0f -> 1.48f
                    chilledByWarden || chilledByIceTrap -> 0.72f
                    else -> 1.0f
                }
                val pacSpeed = (5.4f + stageFactor * 1.5f) * speedBoostMult
                val ghostBaseSpeed = 3.7f + stageFactor * 2.0f

                val cx = sim.pacX.roundToInt(); val cy = sim.pacY.roundToInt()
                val nearCenter = abs(sim.pacX - cx) < 0.16f && abs(sim.pacY - cy) < 0.16f
                if (nearCenter) {
                    if ((sim.desiredDirX != 0 || sim.desiredDirY != 0) && isWalkable(cx + sim.desiredDirX, cy + sim.desiredDirY, allowGhostGate = false)) {
                        if (sim.desiredDirX != sim.pacDirX || sim.desiredDirY != sim.pacDirY) { sim.pacX = cx.toFloat(); sim.pacY = cy.toFloat() }
                        sim.pacDirX = sim.desiredDirX; sim.pacDirY = sim.desiredDirY
                    }
                    if (!isWalkable(cx + sim.pacDirX, cy + sim.pacDirY, allowGhostGate = false)) { sim.pacX = cx.toFloat(); sim.pacY = cy.toFloat() }
                }
                if (isWalkable(cx + sim.pacDirX, cy + sim.pacDirY, allowGhostGate = false) || !nearCenter) {
                    sim.pacX += sim.pacDirX * pacSpeed * dt; sim.pacY += sim.pacDirY * pacSpeed * dt
                    if (sim.pacX < -0.45f) sim.pacX = PacMazeGenerator.COLS - 0.55f
                    if (sim.pacX > PacMazeGenerator.COLS - 0.55f) sim.pacX = -0.45f
                    if (sim.pacDirX != 0) sim.pacY += (cy - sim.pacY) * (dt * 18f).coerceAtMost(1f)
                    if (sim.pacDirY != 0) sim.pacX += (cx - sim.pacX) * (dt * 18f).coerceAtMost(1f)
                }

                val eatC = (sim.pacX.roundToInt() + PacMazeGenerator.COLS) % PacMazeGenerator.COLS
                val eatR = sim.pacY.roundToInt().coerceIn(0, PacMazeGenerator.ROWS - 1)

                // Speed Boost Pad trigger
                val padDir = maze.boostPads[eatR][eatC]
                if (padDir > 0 && sim.speedPadBoostSec <= 0.1f) {
                    sim.speedPadBoostSec = 1.15f
                    when (padDir) {
                        1 -> { sim.pacDirX = 1; sim.pacDirY = 0; sim.desiredDirX = 1; sim.desiredDirY = 0 }
                        2 -> { sim.pacDirX = -1; sim.pacDirY = 0; sim.desiredDirX = -1; sim.desiredDirY = 0 }
                        3 -> { sim.pacDirX = 0; sim.pacDirY = -1; sim.desiredDirX = 0; sim.desiredDirY = -1 }
                        4 -> { sim.pacDirX = 0; sim.pacDirY = 1; sim.desiredDirX = 0; sim.desiredDirY = 1 }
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
                    sim.pearlComboTimer = 1.55f
                    sim.dashEnergy = (sim.dashEnergy + 0.032f).coerceAtMost(1.0f)

                    if (pVal == 2) {
                        score += 50 * pearlCombo
                        sim.frightenedTimer = (7.2f - stageFactor * 2.5f).coerceAtLeast(4.0f)
                        sim.ghostEatCombo = 0
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_POWER, volume = 0.85f)
                        spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFF38E8FF), 22)
                        addFloatingScore(eatC.toFloat(), eatR.toFloat(), if (isEn) "POWER!" else "כוח על!", Color(0xFF38E8FF))
                    } else {
                        val pts = 10 * max(1, pearlCombo / 2)
                        score += pts
                        sim.chompAlt = !sim.chompAlt
                        val pitchRate = (0.95f + pearlCombo * 0.035f).coerceAtMost(1.30f)
                        ArcadeOfflineSoundBank.play(ctx, if (sim.chompAlt) ArcadeSoundId.PAC_WAKA_1 else ArcadeSoundId.PAC_WAKA_2, volume = 0.50f, rate = pitchRate)
                        spawnPacSparks(eatC.toFloat(), eatR.toFloat(), Color(0xFFFFD54F), 3)
                    }
                    if (!sim.bonusGemCollected && pelletsLeft <= maze.totalPellets / 2) sim.bonusGemActive = true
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
                if (sim.bonusGemActive && !sim.bonusGemCollected && hypot(sim.pacX - 7f, sim.pacY - 10f) < 0.68f) {
                    sim.bonusGemCollected = true; sim.bonusGemActive = false
                    val gPts = 300 + stage * 8
                    score += gPts
                    sim.dashEnergy = 1.0f
                    if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_EAT_GHOST, volume = 0.85f, rate = 1.15f)
                    spawnPacSparks(7f, 10f, Color(0xFFFF52B5), 24)
                    addFloatingScore(7f, 10f, "+$gPts", Color(0xFFFF52B5))
                }

                // Collect Boss Breaker Relic (Supercharges Pac-Man to strike the Boss!)
                if (activeBoss != null && sim.bossRelicActive && hypot(sim.pacX - 7f, sim.pacY - 10f) < 0.72f) {
                    sim.bossRelicActive = false
                    sim.bossRelicRespawnSec = 6.5f
                    sim.frightenedTimer = 6.8f
                    sim.dashEnergy = 1.0f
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
                        val bSpeed = (ghostBaseSpeed * (if (sim.frightenedTimer > 0f) 0.72f else 0.88f))
                        val bcx = boss.x.roundToInt(); val bcy = boss.y.roundToInt()
                        if (abs(boss.x - bcx) < 0.14f && abs(boss.y - bcy) < 0.14f) {
                            val bDirs = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
                            val valid = bDirs.filter { (dx, dy) -> !(dx == -boss.dirX && dy == -boss.dirY) && isWalkable(bcx + dx, bcy + dy, allowGhostGate = false) }
                            val choices = valid.ifEmpty { bDirs.filter { (dx, dy) -> isWalkable(bcx + dx, bcy + dy, allowGhostGate = false) } }
                            if (choices.isNotEmpty()) {
                                val chosen = if (sim.frightenedTimer > 0f) {
                                    choices.maxByOrNull { (dx, dy) -> hypot((bcx + dx - sim.pacX).toDouble(), (bcy + dy - sim.pacY).toDouble()) } ?: choices.first()
                                } else {
                                    choices.minByOrNull { (dx, dy) -> hypot((bcx + dx - sim.pacX).toDouble(), (bcy + dy - sim.pacY).toDouble()) } ?: choices.first()
                                }
                                if (chosen.first != boss.dirX || chosen.second != boss.dirY) { boss.x = bcx.toFloat(); boss.y = bcy.toFloat() }
                                boss.dirX = chosen.first; boss.dirY = chosen.second
                            }
                        }
                        boss.x += boss.dirX * bSpeed * dt; boss.y += boss.dirY * bSpeed * dt
                        if (boss.x < 1f) { boss.x = 1f; boss.dirX = 1 }
                        if (boss.x > PacMazeGenerator.COLS - 2f) { boss.x = PacMazeGenerator.COLS - 2f; boss.dirX = -1 }

                        // Boss Signature Attack Trigger!
                        if (sim.frightenedTimer <= 0f) {
                            boss.attackCooldownSec -= dt
                            if (boss.attackCooldownSec <= 0f) {
                                boss.attackCooldownSec = 4.6f
                                when (boss.bossType) {
                                    PacBossType.CRIMSON_OVERLORD -> {
                                        // Fires plasma bolt toward Pac-Man's direction
                                        val ang = atan2((sim.pacY - boss.y).toDouble(), (sim.pacX - boss.x).toDouble())
                                        bolts.add(PacProjectileBolt(boss.x, boss.y, (cos(ang) * 5.2).toFloat(), (sin(ang) * 5.2).toFloat(), Color(0xFFFF1744)))
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_DASH, volume = 0.65f, rate = 0.85f)
                                    }
                                    PacBossType.GLACIAL_LEVIATHAN -> {
                                        // Freezes 3 tiles around Pac-Man's path with ice crystal traps
                                        for (k in -1..1) {
                                            val hc = (sim.pacX.roundToInt() + sim.pacDirX * (2 + k)).coerceIn(1, PacMazeGenerator.COLS - 2)
                                            val hr = (sim.pacY.roundToInt() + sim.pacDirY * (2 + k)).coerceIn(1, PacMazeGenerator.ROWS - 2)
                                            if (!maze.walls[hr][hc]) hazards.add(PacFloorHazard(hc, hr, kind = 1, fuseSec = 0.7f, activeSec = 4.5f))
                                        }
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_POWER, volume = 0.55f, rate = 0.75f)
                                    }
                                    PacBossType.MAGMA_COLOSSUS -> {
                                        // Drops 3 telegraphed meteor lava craters
                                        repeat(3) {
                                            val mc = Random.nextInt(2, PacMazeGenerator.COLS - 2)
                                            val mr = Random.nextInt(2, PacMazeGenerator.ROWS - 2)
                                            if (!maze.walls[mr][mc] && hypot(mc - sim.pacX, mr - sim.pacY) > 1.5f) {
                                                hazards.add(PacFloorHazard(mc, mr, kind = 0, fuseSec = 1.25f, activeSec = 2.6f))
                                            }
                                        }
                                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_BOSS_ROAR, volume = 0.55f, rate = 1.15f)
                                    }
                                    PacBossType.PHANTOM_KING -> {
                                        // Teleports to opposite side of arena with shockwave
                                        spawnPacSparks(boss.x, boss.y, Color(0xFFE040FB), 18)
                                        boss.x = (PacMazeGenerator.COLS - 1 - boss.x.roundToInt()).coerceIn(2, PacMazeGenerator.COLS - 3).toFloat()
                                        boss.y = if (sim.pacY > 8f) 3f else 13f
                                        spawnPacSparks(boss.x, boss.y, Color(0xFFE040FB), 18)
                                        decoys.add(PacDecoyClone(7f, 5f, 1, 0, Color(0xFFE040FB), 4.0f))
                                    }
                                }
                            }
                        }
                    }

                    // Check Pac-Man vs Boss Collision!
                    if (hypot(boss.x - sim.pacX, boss.y - sim.pacY) < 0.88f) {
                        if (sim.frightenedTimer > 0f) {
                            boss.hp--
                            boss.stunSec = 2.4f
                            boss.x = 7f; boss.y = 4f
                            sim.frightenedTimer = 0f
                            val hitPts = 500 + stage * 20
                            score += hitPts
                            if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                            spawnPacSparks(boss.x, boss.y, Color(0xFFFFD54F), 36)
                            addFloatingScore(sim.pacX, sim.pacY, "-1 HP! +$hitPts", Color(0xFFFFD54F))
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
                                sim.bossRelicActive = true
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

                    if (sim.frightenedTimer <= 0f) {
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
                        sim.frightenedTimer > 0f -> 0.60f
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
                            val chosen = if (sim.frightenedTimer > 0f) {
                                choices.maxByOrNull { (dx, dy) -> hypot((gcx + dx - sim.pacX).toDouble(), (gcy + dy - sim.pacY).toDouble()) } ?: choices.first()
                            } else if (Random.nextFloat() < chaseChance) {
                                val (tx, ty) = when (g.ghostType) {
                                    PacGhostType.AMBUSHER -> (sim.pacX + sim.pacDirX * 3.5f) to (sim.pacY + sim.pacDirY * 3.5f)
                                    PacGhostType.FLANKER -> (sim.pacX - sim.pacDirY * 2.5f) to (sim.pacY + sim.pacDirX * 2.5f)
                                    else -> sim.pacX to sim.pacY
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

                    if (hypot(g.x - sim.pacX, g.y - sim.pacY) < 0.62f) {
                        if (sim.frightenedTimer > 0f) {
                            sim.ghostEatCombo++
                            val pts = 200 * (1 shl (sim.ghostEatCombo - 1).coerceAtMost(3))
                            score += pts
                            sim.dashEnergy = (sim.dashEnergy + 0.25f).coerceAtMost(1.0f)
                            if (score > bestScore) bestScore = ArcadeProgressStore.updateBestScore(ctx, "pacman", score)
                            spawnPacSparks(g.x, g.y, Color(0xFF38E8FF), 26)
                            addFloatingScore(g.x, g.y, "+$pts", Color(0xFF38E8FF))
                            g.eatenRespawnSec = 3.2f
                            g.x = 7f; g.y = 7.5f
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_EAT_GHOST, volume = 0.90f)
                        } else if (sim.dashActiveSec <= 0f) {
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
                        if (hz.kind == 0 && sim.dashActiveSec <= 0f && hypot(hz.col - sim.pacX, hz.row - sim.pacY) < 0.65f) {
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
                    } else if (sim.dashActiveSec <= 0f && hypot(b.x - sim.pacX, b.y - sim.pacY) < 0.52f) {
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
                val newDashPct = (sim.dashEnergy * 100f).roundToInt().coerceIn(0, 100)
                if (newDashPct != dashPercentUi) dashPercentUi = newDashPct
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
                        withTransform({
                            val z = 1f + sim.zoomPunch
                            if (z > 1.0005f) scale(z, z, Offset(size.width * 0.5f, size.height * 0.5f))
                            if (sim.shakeX != 0f || sim.shakeY != 0f) translate(sim.shakeX, sim.shakeY)
                        }) {
                        val cell = min(size.width / PacMazeGenerator.COLS, size.height / PacMazeGenerator.ROWS)
                        val ox = (size.width - cell * PacMazeGenerator.COLS) * 0.5f
                        val oy = (size.height - cell * PacMazeGenerator.ROWS) * 0.5f
                        val ppx = ox + (sim.pacX + 0.5f) * cell
                        val ppy = oy + (sim.pacY + 0.5f) * cell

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
                        val portalPulse = 0.75f + 0.25f * sin(sim.elapsedSec * 6f)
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
                        val baseAngle = sim.smoothPacAngle
                        drawArc(
                            brush = Brush.radialGradient(listOf((if (sim.dashActiveSec > 0f) Color(0xFF38E8FF) else Color(0xFFFFE082)).copy(alpha = 0.25f), Color.Transparent), Offset(ppx, ppy), cell * 3.8f),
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
                            val conduitPulse = 0.36f + 0.36f * sin(sim.elapsedSec * 3.8f - (r + c) * 0.45f)
                            val conduitCol = biome.wallPiping.copy(alpha = conduitPulse); val cw = 2.dp.toPx()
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
                        val orbPulse = 0.84f + 0.22f * sin(sim.elapsedSec * 7.2f)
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

                        if (sim.bonusGemActive && !sim.bonusGemCollected) {
                            val gx = ox + 7.5f * cell; val gy = oy + 10.5f * cell + sin(sim.elapsedSec * 5.5f) * 2.5f; val gr = cell * 0.38f
                            drawCircle(Color(0xFFFF52B5).copy(alpha = 0.32f), gr * 1.8f, Offset(gx, gy))
                            val gem = Path().apply { moveTo(gx, gy - gr); lineTo(gx + gr, gy); lineTo(gx, gy + gr); lineTo(gx - gr, gy); close() }
                            drawPath(gem, Brush.linearGradient(listOf(Color(0xFFFFD1E8), Color(0xFFE91E63), Color(0xFF6A0036)), Offset(gx - gr, gy - gr), Offset(gx + gr, gy + gr)))
                            drawPath(gem, Color.White.copy(alpha = 0.9f), style = Stroke(1.4.dp.toPx()))
                        }

                        if (activeBoss != null && sim.bossRelicActive) {
                            val rx = ox + 7.5f * cell; val ry = oy + 10.5f * cell + sin(sim.elapsedSec * 6.5f) * 3f; val rr = cell * 0.42f * orbPulse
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
                        val mouthDeg = 6f + 33f * abs(sin(sim.elapsedSec * 14f))
                        drawOval(Color.Black.copy(alpha = 0.50f), Offset(ppx - pacR * 0.85f, ppy + pacR * 0.55f), Size(pacR * 1.7f, pacR * 0.55f))
                        if (sim.dashActiveSec > 0f) {
                            drawCircle(Color(0xFF38E8FF).copy(alpha = 0.42f), pacR * 1.45f, Offset(ppx, ppy))
                        }
                        drawArc(
                            brush = Brush.radialGradient(0f to Color(0xFFFFF9C4), 0.42f to (if (sim.dashActiveSec > 0f) Color(0xFF38E8FF) else Color(0xFFFFCA28)), 0.82f to Color(0xFFEF6C00), 1f to Color(0xFF8C3B00), center = Offset(ppx - pacR * 0.30f, ppy - pacR * 0.32f), radius = pacR * 1.35f),
                            startAngle = baseAngle + mouthDeg, sweepAngle = 360f - mouthDeg * 2f, useCenter = true,
                            topLeft = Offset(ppx - pacR, ppy - pacR), size = Size(pacR * 2f, pacR * 2f)
                        )
                        val eyeAngleRad = ((baseAngle - 52f) * PI / 180.0)
                        val eyeX = ppx + (cos(eyeAngleRad) * pacR * 0.44f).toFloat(); val eyeY = ppy + (sin(eyeAngleRad) * pacR * 0.44f).toFloat()
                        drawCircle(Color(0xFF1A1205), pacR * 0.14f, Offset(eyeX, eyeY))
                        drawCircle(Color.White.copy(alpha = 0.85f), pacR * 0.05f, Offset(eyeX - pacR * 0.04f, eyeY - pacR * 0.04f))

                        // 6. Helper lambda to render any 3D Ghost Archetype (plus Mirage Decoys!)
                        fun draw3DGhostSprite(gx: Float, gy: Float, gr: Float, gType: PacGhostType, dirX: Int, dirY: Int, idSeed: Int, alphaMult: Float, activeAbility: Boolean) {
                            val isFright = sim.frightenedTimer > 0f
                            val flashWhite = isFright && sim.frightenedTimer < 2.0f && (sin(sim.elapsedSec * 22f) > 0f)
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
                                val wave = sin(sim.elapsedSec * 12f + idSeed) * gr * 0.14f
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
                            val isStealth = (sim.frightenedTimer <= 0f && g.ghostType == PacGhostType.PHANTOM && g.abilityActiveSec > 0f)
                            val gHover = sin(sim.elapsedSec * 6.2f + g.id * 1.4f) * cell * 0.07f
                            draw3DGhostSprite(ox + (g.x + 0.5f) * cell, oy + (g.y + 0.5f) * cell + gHover, cell * 0.44f, g.ghostType, g.dirX, g.dirY, g.id, if (isStealth) 0.22f else 1.0f, g.abilityActiveSec > 0f)
                        }

                        // 7. Render COLOSSAL 3D TEMPLE BOSS (When Active!)
                        activeBoss?.let { b ->
                            val bx = ox + (b.x + 0.5f) * cell; val by = oy + (b.y + 0.5f) * cell + sin(sim.elapsedSec * 4.5f) * cell * 0.09f
                            val br = cell * 0.74f
                            val vuln = sim.frightenedTimer > 0f
                            val bCore = if (vuln) Color(0xFF1E88E5) else b.bossType.primaryColor
                            val bAcc = if (vuln) Color(0xFF80D8FF) else b.bossType.accentColor

                            drawCircle(Brush.radialGradient(listOf(bCore.copy(alpha = 0.36f), Color.Transparent), Offset(bx, by), br * 1.75f), br * 1.75f, Offset(bx, by))
                            val bp = Path().apply {
                                moveTo(bx - br, by + br * 0.85f); lineTo(bx - br, by - br * 0.15f)
                                quadraticTo(bx - br, by - br, bx, by - br); quadraticTo(bx + br, by - br, bx + br, by - br * 0.15f)
                                lineTo(bx + br, by + br * 0.85f)
                                val wv = sin(sim.elapsedSec * 10f) * br * 0.14f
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
                        } // end Pac-Man 60fps withTransform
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
                        val dashReady = dashPercentUi >= 99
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
                                    text = if (dashReady) (if (isEn) "DASH" else "טורבו") else "${dashPercentUi}%",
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
// GAME 2: LIVING MARITIME WORLD NAVAL BATTLESHIP HD V2 — 5,000 CAMPAIGNS!
// - 56 Photorealistic Nano Banana Pro 3 HD Models & Animations (assets/naval_hd/):
//     * 5 Intact Warships + 5 Dedicated Battle-Damaged Sunk Ship Wrecks
//     * 4-Frame Animated Jumping Dolphins + 6-Frame Animated Flapping Seagulls
//     * 6-Frame Volumetric Naval Oil Fire & Smoke Crossfading at 60 FPS
//     * 5 Distinct Projectiles (Cruise Missile, Salvo Rocket, Enemy Missile,
//       Underwater Torpedo, Aerial Bomb) + Twin Stealth Fighter Jets
//     * 6 Marine Wildlife Models (2-Frame Whale, 2-Frame Manta, Shark, Turtle)
//     * Patrol Helicopter (Body + 60 FPS Spinning Rotor), Rescue Lifeboat,
//       Charred Wreckage Debris, Corner Buoys, Sonar Beacon, Orbital Satellite
//     * 5 Biome-Specific Islands (Tropical, Arctic Iceberg, Volcano, Atoll, Cliff)
//       + Photorealistic Water Splash Miss Rings
// - Fair, Strategic & Challenging Enemy Naval AI (Zero Cheating!):
//     * Probability-Density Heatmap Hunt Mode + Axis-Lock Target Tracking
//     * Max 1 Bonus Follow-Up Shot per turn (prevents infinite stunlock!)
//     * Telegraphed Enemy Dual/Triple Artillery Barrages on Stages 2+
//     * Semi-Cloaked Risk-Reward Sea Mines + Expiring Supply Crates (+Repair!)
// - Permanently Fixed Non-Overlapping Bottom 5-Weapon Tactical Arsenal Dock!
// =====================================================================

private enum class WarshipClass { CARRIER, BATTLESHIP, DESTROYER, SUBMARINE, CORVETTE }

private enum class NavalCameraAngle(val tilt: Float, val labelHe: String, val labelEn: String) {
    TACTICAL_TOP(0.0f, "מבט על", "Top View"),
    COMBAT_25D(0.18f, "מבט 2.5D", "2.5D View");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): NavalCameraAngle = entries[(ordinal + 1) % entries.size]
}

private enum class NavalSeaAtmosphere(
    val labelHe: String,
    val labelEn: String,
    val skyTop: Color,
    val skyBot: Color,
    val oceanOverlay: Color,
    val oceanOverlayAlpha: Float,
    val glintColor: Color,
    val waveAmp: Float
) {
    DAYLIGHT("יום שמשי", "Daylight", Color(0xFF041C2E), Color(0xFF02111D), Color(0xFF0A4D73), 0.14f, Color(0xFFE0F2FE), 1.0f),
    SUNSET("שקיעה", "Sunset", Color(0xFF261120), Color(0xFF0B0A16), Color(0xFF8C3E4A), 0.28f, Color(0xFFFDBA74), 1.1f),
    STORM("סערה", "Storm", Color(0xFF0A141E), Color(0xFF040910), Color(0xFF0A1B27), 0.34f, Color(0xFF94A3B8), 1.6f),
    NIGHT_OPS("לילה", "Night Ops", Color(0xFF020714), Color(0xFF01040B), Color(0xFF031022), 0.48f, Color(0xFF38BDF8), 0.9f);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): NavalSeaAtmosphere = entries[(ordinal + 1) % entries.size]

    companion object {
        fun forStage(stage: Int): NavalSeaAtmosphere = entries[((stage - 1).coerceAtLeast(0) / 3) % entries.size]
    }
}

private enum class IslandStyle { TROPICAL, ATOLL, ICEBERG, VOLCANO, CLIFF }

private data class NavalTheaterBiome(
    val nameHe: String,
    val nameEn: String,
    val waterTint: Color,
    val islandShore: Color,
    val islandCore: Color,
    val islandStyle: IslandStyle = IslandStyle.TROPICAL,
    val isArcticIce: Boolean = false,
    val isVolcanic: Boolean = false,
    val isBioluminescent: Boolean = false
) {
    fun title(isEn: Boolean) = if (isEn) nameEn else nameHe
}

private val NAVAL_THEATERS = listOf(
    NavalTheaterBiome("הים התיכון", "Mediterranean", Color(0xFF0B5884), Color(0xFFE6C88C), Color(0xFF2D6A4F), IslandStyle.TROPICAL),
    NavalTheaterBiome("ארכיפלג האלמוגים", "Coral Atoll", Color(0xFF086E7D), Color(0xFFF4DFB0), Color(0xFF388E3C), IslandStyle.ATOLL),
    NavalTheaterBiome("הים הארקטי", "Arctic Icefields", Color(0xFF103F5C), Color(0xFFD6F1FF), Color(0xFFF0F9FF), IslandStyle.ICEBERG, isArcticIce = true),
    NavalTheaterBiome("מצר הסערה", "North Atlantic", Color(0xFF0C2E46), Color(0xFF64748B), Color(0xFF334155), IslandStyle.CLIFF),
    NavalTheaterBiome("ים סוף הזהוב", "Red Sea Sunset", Color(0xFF5A2E44), Color(0xFFD9A679), Color(0xFF8C4A32), IslandStyle.TROPICAL),
    NavalTheaterBiome("שונית הגעש", "Magma Archipelago", Color(0xFF2B1C24), Color(0xFF475569), Color(0xFF1E293B), IslandStyle.VOLCANO, isVolcanic = true),
    NavalTheaterBiome("מצולת הזוהר", "Bioluminescent Sea", Color(0xFF04243D), Color(0xFF1E3A5F), Color(0xFF0F2540), IslandStyle.CLIFF, isBioluminescent = true),
    NavalTheaterBiome("פיורד האמרלד", "Emerald Fjord", Color(0xFF0B4D4B), Color(0xFF78909C), Color(0xFF265344), IslandStyle.CLIFF),
    NavalTheaterBiome("אוקיינוס השקט", "Pacific Rim", Color(0xFF074973), Color(0xFFEAD4A2), Color(0xFF2F7D4E), IslandStyle.ATOLL),
    NavalTheaterBiome("קרחוני הצפון", "Glacier Passage", Color(0xFF0D4463), Color(0xFFCCF0FF), Color(0xFFE8F7FF), IslandStyle.ICEBERG, isArcticIce = true),
    NavalTheaterBiome("מפרץ השקיעה", "Crimson Bay", Color(0xFF4A253A), Color(0xFFD6A074), Color(0xFF6D4C41), IslandStyle.TROPICAL),
    NavalTheaterBiome("תעלת התהום", "Abyssal Trench", Color(0xFF051C33), Color(0xFF334155), Color(0xFF1E293B), IslandStyle.CLIFF, isBioluminescent = true)
)

private fun theaterForStage(stage: Int): NavalTheaterBiome =
    NAVAL_THEATERS[((stage - 1).coerceAtLeast(0) / 2) % NAVAL_THEATERS.size]

private fun admiralRankLabel(stage: Int, isEn: Boolean): String = when {
    stage < 3 -> if (isEn) "Ensign" else "סגן ימי"
    stage < 7 -> if (isEn) "Lieutenant" else "סרן ימי"
    stage < 15 -> if (isEn) "Commander" else "מפקד שייטת"
    stage < 30 -> if (isEn) "Captain" else "קברניט"
    stage < 60 -> if (isEn) "Rear Admiral" else "תת-אדמירל"
    stage < 120 -> if (isEn) "Vice Admiral" else "סגן אדמירל"
    else -> if (isEn) "Fleet Admiral" else "אדמירל הצי"
}

/**
 * Full 56-Asset Studio Naval HD Model & Animation Atlas (Loaded ONCE on IO thread).
 * Loads every Nano Banana Pro 3 PNG/JPG from assets/naval_hd/ with safe procedural fallbacks.
 */
private object NavalTextureAtlas {
    @Volatile var ready: Boolean = false
        private set

    lateinit var oceanDeepBmp: Bitmap
    lateinit var oceanSheenBmp: Bitmap
    lateinit var smokeCloudSprite: Bitmap
    lateinit var splashPlumeSprite: Bitmap
    lateinit var fireFrames: Array<Bitmap>
    lateinit var oceanDeepShader: BitmapShader
    lateinit var oceanSheenShader: BitmapShader

    // Full Nano Banana Pro 3 HD Sprite Collection (assets/naval_hd/)
    var fighterJetSprite: Bitmap? = null
    var seaMineSprite: Bitmap? = null
    var supplyCrateSprite: Bitmap? = null
    var explosionSprite: Bitmap? = null
    var explosionFrames: List<Bitmap> = emptyList()
    var splashFrames: List<Bitmap> = emptyList()
    var missRingSprite: Bitmap? = null
    var islandTropicalSprite: Bitmap? = null
    var islandAtollSprite: Bitmap? = null
    var islandIcebergSprite: Bitmap? = null
    var islandVolcanoSprite: Bitmap? = null
    var islandCliffSprite: Bitmap? = null

    var projCruiseMissile: Bitmap? = null
    var projSalvoRocket: Bitmap? = null
    var projEnemyMissile: Bitmap? = null
    var projTorpedo: Bitmap? = null
    var projAerialBomb: Bitmap? = null

    var heliBodySprite: Bitmap? = null
    var heliRotorSprite: Bitmap? = null
    var lifeboatSprite: Bitmap? = null
    var buoySprite: Bitmap? = null
    var sonarBuoySprite: Bitmap? = null
    var debrisSprite: Bitmap? = null
    var satelliteSprite: Bitmap? = null

    var dolphinFrames: List<Bitmap> = emptyList()
    var seagullFrames: List<Bitmap> = emptyList()
    var whaleFrames: List<Bitmap> = emptyList()
    var mantaFrames: List<Bitmap> = emptyList()
    var sharkFrames: List<Bitmap> = emptyList()
    var turtleFrames: List<Bitmap> = emptyList()

    var usingHdOceanTex: Boolean = false

    private val shipBitmaps = HashMap<WarshipClass, Bitmap>()
    private val sunkShipBitmaps = HashMap<WarshipClass, Bitmap>()

    fun shipBitmap(cls: WarshipClass, sunk: Boolean = false): Bitmap? {
        if (!ready) return null
        return if (sunk) (sunkShipBitmaps[cls] ?: shipBitmaps[cls]) else shipBitmaps[cls]
    }

    fun hasDedicatedSunkModel(cls: WarshipClass): Boolean = ready && sunkShipBitmaps.containsKey(cls)

    fun islandFor(style: IslandStyle): Bitmap? = when (style) {
        IslandStyle.TROPICAL -> islandTropicalSprite
        IslandStyle.ATOLL -> islandAtollSprite ?: islandTropicalSprite
        IslandStyle.ICEBERG -> islandIcebergSprite
        IslandStyle.VOLCANO -> islandVolcanoSprite ?: islandTropicalSprite
        IslandStyle.CLIFF -> islandCliffSprite ?: islandTropicalSprite
    }

    private fun loadAssetBitmap(context: Context, assetPath: String, maxDim: Int): Bitmap? = runCatching {
        val raw = context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) } ?: return null
        val largest = max(raw.width, raw.height)
        if (largest <= maxDim) return raw
        val scale = maxDim.toFloat() / largest.toFloat()
        val dstW = max(1, (raw.width * scale).toInt())
        val dstH = max(1, (raw.height * scale).toInt())
        Bitmap.createScaledBitmap(raw, dstW, dstH, true).also {
            if (it !== raw) raw.recycle()
        }
    }.getOrNull()

    private fun packArgb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a.coerceIn(0, 255)) shl 24) or ((r.coerceIn(0, 255)) shl 16) or ((g.coerceIn(0, 255)) shl 8) or b.coerceIn(0, 255)

    private fun hash2(x: Int, y: Int): Float {
        var h = x * 374761393 + y * 668265263
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0x7FFF) / 32767f
    }

    private fun tileNoise(x: Float, y: Float, period: Int): Float {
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

    private fun fbmTile(fx: Float, fy: Float): Float {
        return tileNoise(fx * 4f, fy * 4f, 4) * 0.45f +
            tileNoise(fx * 8f, fy * 8f, 8) * 0.28f +
            tileNoise(fx * 16f, fy * 16f, 16) * 0.17f +
            tileNoise(fx * 32f, fy * 32f, 32) * 0.10f
    }

    fun ensureBuilt(context: Context) {
        if (ready) return
        synchronized(this) {
            if (ready) return
            val hdOcean = loadAssetBitmap(context, "naval_hd/tex_ocean_deep.jpg", 512)
            usingHdOceanTex = (hdOcean != null)
            oceanDeepBmp = hdOcean ?: buildOrganicOceanTexture(256)
            oceanSheenBmp = buildOceanSheenTexture(256)
            smokeCloudSprite = buildSoftSmokeSprite(96)
            splashPlumeSprite = loadAssetBitmap(context, "naval_hd/vfx_water_splash.png", 256) ?: buildFrothySplashSprite(96)

            // 8-Frame Seamless Looping Organic Fire (fallback to 3-frame procedural fire)
            val hdFires = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_fire_$i.png", 144) }
            fireFrames = if (hdFires.size >= 3) hdFires.toTypedArray() else Array(3) { idx -> buildOrganicFireFrame(96, idx * 4.7f) }

            fighterJetSprite = loadAssetBitmap(context, "naval_hd/vfx_fighter_jet.png", 220)
            seaMineSprite = loadAssetBitmap(context, "naval_hd/obj_sea_mine.png", 140)
            supplyCrateSprite = loadAssetBitmap(context, "naval_hd/obj_supply_crate.png", 140)
            explosionSprite = loadAssetBitmap(context, "naval_hd/vfx_explosion.png", 220)
            explosionFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_exp_$i.png", 160) }
            splashFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/vfx_splash_$i.png", 160) }
            missRingSprite = loadAssetBitmap(context, "naval_hd/vfx_miss_ring.png", 128)

            islandTropicalSprite = loadAssetBitmap(context, "naval_hd/obj_island.png", 200)
            islandAtollSprite = loadAssetBitmap(context, "naval_hd/obj_island_atoll.png", 200)
            islandIcebergSprite = loadAssetBitmap(context, "naval_hd/obj_iceberg.png", 200)
            islandVolcanoSprite = loadAssetBitmap(context, "naval_hd/obj_island_volcano.png", 200)
            islandCliffSprite = loadAssetBitmap(context, "naval_hd/obj_island_cliff.png", 200)

            projCruiseMissile = loadAssetBitmap(context, "naval_hd/proj_cruise_missile.png", 140)
            projSalvoRocket = loadAssetBitmap(context, "naval_hd/proj_salvo_rocket.png", 140)
            projEnemyMissile = loadAssetBitmap(context, "naval_hd/proj_enemy_missile.png", 140)
            projTorpedo = loadAssetBitmap(context, "naval_hd/proj_torpedo.png", 140)
            projAerialBomb = loadAssetBitmap(context, "naval_hd/proj_aerial_bomb.png", 112)

            heliBodySprite = loadAssetBitmap(context, "naval_hd/obj_heli_body.png", 140)
            heliRotorSprite = loadAssetBitmap(context, "naval_hd/obj_heli_rotor.png", 140)
            lifeboatSprite = loadAssetBitmap(context, "naval_hd/obj_lifeboat.png", 96)
            buoySprite = loadAssetBitmap(context, "naval_hd/obj_buoy.png", 88)
            sonarBuoySprite = loadAssetBitmap(context, "naval_hd/obj_sonar_buoy.png", 112)
            debrisSprite = loadAssetBitmap(context, "naval_hd/obj_debris.png", 120)
            satelliteSprite = loadAssetBitmap(context, "naval_hd/obj_satellite.png", 160)

            dolphinFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/anim_dolphin_$i.png", 160) }
            seagullFrames = (0 until 8).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/anim_seagull_$i.png", 128) }
            whaleFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_whale_$i.png", 160) }
            mantaFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_manta_$i.png", 144) }
            sharkFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_shark_$i.png", 144) }
                .ifEmpty { listOfNotNull(loadAssetBitmap(context, "naval_hd/wildlife_shark.png", 144)) }
            turtleFrames = (0 until 4).mapNotNull { i -> loadAssetBitmap(context, "naval_hd/wildlife_turtle_$i.png", 120) }
                .ifEmpty { listOfNotNull(loadAssetBitmap(context, "naval_hd/wildlife_turtle.png", 120)) }

            oceanDeepShader = BitmapShader(oceanDeepBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
            oceanSheenShader = BitmapShader(oceanSheenBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)

            val shipAssetMap = mapOf(
                WarshipClass.CARRIER to Triple("naval_hd/ship_carrier.png", "naval_hd/ship_carrier_sunk.png", 640),
                WarshipClass.BATTLESHIP to Triple("naval_hd/ship_battleship.png", "naval_hd/ship_battleship_sunk.png", 580),
                WarshipClass.DESTROYER to Triple("naval_hd/ship_destroyer.png", "naval_hd/ship_destroyer_sunk.png", 460),
                WarshipClass.SUBMARINE to Triple("naval_hd/ship_submarine.png", "naval_hd/ship_submarine_sunk.png", 460),
                WarshipClass.CORVETTE to Triple("naval_hd/ship_corvette.png", "naval_hd/ship_corvette_sunk.png", 350)
            )
            for (cls in WarshipClass.entries) {
                val (intactPath, sunkPath, maxW) = shipAssetMap.getValue(cls)
                shipBitmaps[cls] = loadAssetBitmap(context, intactPath, maxW) ?: buildStudioWarshipSprite(cls)
                loadAssetBitmap(context, sunkPath, maxW)?.let { sunkShipBitmaps[cls] = it }
            }
            ready = true
        }
    }

    private fun buildOrganicOceanTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val heights = FloatArray(sz * sz)
        for (y in 0 until sz) {
            val fy = y.toFloat() / sz
            for (x in 0 until sz) {
                val fx = x.toFloat() / sz
                val warpX = fx + (tileNoise(fx * 4f, fy * 4f, 4) - 0.5f) * 0.16f
                val warpY = fy + (tileNoise(fx * 4f + 1.7f, fy * 4f + 2.3f, 4) - 0.5f) * 0.16f
                heights[y * sz + x] = fbmTile(warpX, warpY)
            }
        }
        val lx = -0.50f; val ly = -0.60f; val lz = 0.62f
        for (y in 0 until sz) {
            val yU = (y - 1 + sz) % sz; val yD = (y + 1) % sz
            for (x in 0 until sz) {
                val xL = (x - 1 + sz) % sz; val xR = (x + 1) % sz
                val dx = (heights[y * sz + xR] - heights[y * sz + xL]) * 6.5f
                val dy = (heights[yD * sz + x] - heights[yU * sz + x]) * 6.5f
                val invLen = 1f / kotlin.math.sqrt(dx * dx + dy * dy + 1f)
                val nx = -dx * invLen; val ny = -dy * invLen; val nz = invLen
                val diff = (nx * lx + ny * ly + nz * lz).coerceIn(0f, 1f)
                val spec = diff.pow(14f)
                val hVal = heights[y * sz + x]
                val r = (6f + diff * 20f + hVal * 14f + spec * 145f).roundToInt()
                val g = (30f + diff * 50f + hVal * 30f + spec * 180f).roundToInt()
                val b = (56f + diff * 72f + hVal * 42f + spec * 200f).roundToInt()
                px[y * sz + x] = packArgb(255, r, g, b)
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildOceanSheenTexture(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        for (y in 0 until sz) {
            val fy = y.toFloat() / sz
            for (x in 0 until sz) {
                val fx = x.toFloat() / sz
                val n1 = tileNoise(fx * 6f, fy * 12f, 12)
                val n2 = tileNoise(fx * 12f + 0.5f, fy * 6f + 0.3f, 12)
                val v = ((n1 * n2 - 0.30f) * 2.6f).coerceIn(0f, 1f)
                val alpha = (v.pow(2.4f) * 82f).roundToInt().coerceIn(0, 100)
                px[y * sz + x] = packArgb(alpha, 195, 238, 255)
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildOrganicFireFrame(sz: Int, phaseOff: Float): Bitmap {
        val px = IntArray(sz * sz)
        val half = sz * 0.5f
        for (y in 0 until sz) {
            val ny = (y - sz * 0.64f) / (sz * 0.56f)
            for (x in 0 until sz) {
                val nx = (x - half) / (sz * 0.38f)
                val riseFactor = (-ny).coerceIn(0f, 1.2f)
                val taperX = nx / (1.05f - riseFactor * 0.42f).coerceAtLeast(0.28f)
                val turb = tileNoise(x * 0.12f + phaseOff, y * 0.14f + phaseOff * 1.3f, 16) * 0.52f +
                    tileNoise(x * 0.24f - phaseOff, y * 0.24f, 24) * 0.26f
                val dist = hypot(taperX, ny * 0.92f) - turb * 0.58f
                if (dist >= 0.88f) { px[y * sz + x] = 0; continue }
                val heat = (1f - (dist.coerceAtLeast(0f) / 0.88f)).coerceIn(0f, 1f)
                val alpha = (heat.pow(1.1f) * 255f).roundToInt().coerceIn(0, 255)
                val (r, g, b) = when {
                    heat > 0.72f -> Triple(255, 248, (180 + (heat - 0.72f) * 260f).roundToInt())
                    heat > 0.42f -> Triple(255, (125 + (heat - 0.42f) / 0.30f * 120f).roundToInt(), (18 + (heat - 0.42f) / 0.30f * 130f).roundToInt())
                    else -> Triple((210 + heat / 0.42f * 45f).roundToInt(), (28 + heat / 0.42f * 95f).roundToInt(), 6)
                }
                px[y * sz + x] = packArgb(alpha, r, g, b)
            }
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildSoftSmokeSprite(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val half = sz * 0.5f
        for (y in 0 until sz) for (x in 0 until sz) {
            val dx = (x - half) / half; val dy = (y - half) / half
            val dist = hypot(dx, dy)
            val puff = tileNoise(x * 0.10f, y * 0.10f, 12) * 0.36f + tileNoise(x * 0.22f, y * 0.22f, 24) * 0.16f
            val d = (dist - puff * 0.42f).coerceAtLeast(0f)
            if (d >= 0.95f) { px[y * sz + x] = 0; continue }
            val density = (1f - d / 0.95f).pow(1.65f)
            val shade = (36f + ((-dx * 0.4f - dy * 0.6f + 0.5f).coerceIn(0f, 1f)) * 50f).roundToInt()
            px[y * sz + x] = packArgb((density * 180f).roundToInt(), shade, shade + 4, shade + 10)
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildFrothySplashSprite(sz: Int): Bitmap {
        val px = IntArray(sz * sz)
        val half = sz * 0.5f
        for (y in 0 until sz) for (x in 0 until sz) {
            val dx = (x - half) / half; val dy = (y - half) / half
            val dist = hypot(dx * 1.12f, dy)
            val spray = tileNoise(x * 0.16f, y * 0.16f, 16) * 0.40f + hash2(x / 2, y / 2) * 0.20f
            val d = (dist - spray * 0.48f).coerceAtLeast(0f)
            if (d >= 0.95f) { px[y * sz + x] = 0; continue }
            val dens = (1f - d / 0.95f).pow(1.45f)
            val froth = (spray * 55f).roundToInt()
            px[y * sz + x] = packArgb((dens * 235f).roundToInt(), 212 + froth, 240 + froth / 2, 255)
        }
        return Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888).apply { setPixels(px, 0, sz, 0, 0, sz, sz) }
    }

    private fun buildStudioWarshipSprite(cls: WarshipClass): Bitmap {
        val bw = when (cls) {
            WarshipClass.CARRIER -> 560
            WarshipClass.BATTLESHIP -> 500
            WarshipClass.DESTROYER -> 420
            WarshipClass.SUBMARINE -> 400
            WarshipClass.CORVETTE -> 300
        }
        val bh = 164
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val cv = AndroidCanvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokeP = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        val w = bw.toFloat(); val h = bh.toFloat(); val cy = h * 0.50f
        val padX = 16f; val left = padX; val right = w - padX; val len = right - left
        val halfBeam = if (cls == WarshipClass.CARRIER) h * 0.39f else h * 0.30f

        fun makeHullPath(inset: Float = 0f, offX: Float = 0f, offY: Float = 0f): AndroidPath {
            val l = left + inset + offX; val r = right - inset + offX
            val hb = (halfBeam - inset).coerceAtLeast(6f)
            val ln = (r - l).coerceAtLeast(10f)
            val y0 = cy + offY
            return AndroidPath().apply {
                when (cls) {
                    WarshipClass.CARRIER -> {
                        moveTo(l, y0 - hb * 0.62f); lineTo(l + ln * 0.14f, y0 - hb * 0.96f); lineTo(r - ln * 0.08f, y0 - hb * 0.90f)
                        lineTo(r, y0 - hb * 0.56f); lineTo(r, y0 + hb * 0.56f); lineTo(r - ln * 0.08f, y0 + hb * 0.92f)
                        lineTo(l + ln * 0.18f, y0 + hb); lineTo(l, y0 + hb * 0.62f); close()
                    }
                    WarshipClass.SUBMARINE -> {
                        moveTo(l, y0)
                        cubicTo(l + ln * 0.04f, y0 - hb * 0.92f, l + ln * 0.26f, y0 - hb, l + ln * 0.45f, y0 - hb * 0.95f)
                        lineTo(r - ln * 0.22f, y0 - hb * 0.68f); quadTo(r - ln * 0.03f, y0 - hb * 0.36f, r, y0)
                        quadTo(r - ln * 0.03f, y0 + hb * 0.36f, r - ln * 0.22f, y0 + hb * 0.68f)
                        lineTo(l + ln * 0.45f, y0 + hb * 0.95f)
                        cubicTo(l + ln * 0.26f, y0 + hb, l + ln * 0.04f, y0 + hb * 0.92f, l, y0); close()
                    }
                    else -> {
                        moveTo(l, y0)
                        cubicTo(l + ln * 0.09f, y0 - hb * 0.72f, l + ln * 0.24f, y0 - hb, l + ln * 0.42f, y0 - hb)
                        lineTo(r - ln * 0.10f, y0 - hb * 0.88f); quadTo(r, y0 - hb * 0.66f, r, y0 - hb * 0.35f)
                        lineTo(r, y0 + hb * 0.35f); quadTo(r, y0 + hb * 0.66f, r - ln * 0.10f, y0 + hb * 0.88f)
                        lineTo(l + ln * 0.42f, y0 + hb)
                        cubicTo(l + ln * 0.24f, y0 + hb, l + ln * 0.09f, y0 + hb * 0.72f, l, y0); close()
                    }
                }
            }
        }
        p.shader = null; p.color = 0x82000A14.toInt()
        cv.drawPath(makeHullPath(inset = -3f, offX = 6f, offY = 10f), p)
        val outerHull = makeHullPath(0f)
        p.shader = LinearGradient(0f, cy - halfBeam, 0f, cy + halfBeam, intArrayOf(0xFFF1F5F9.toInt(), 0xFFCBD5E1.toInt(), 0xFF64748B.toInt(), 0xFF334155.toInt()), floatArrayOf(0f, 0.32f, 0.72f, 1f), Shader.TileMode.CLAMP)
        cv.drawPath(outerHull, p)
        strokeP.color = 0x99FFFFFF.toInt(); strokeP.strokeWidth = 2.0f
        cv.drawPath(outerHull, strokeP)
        return bmp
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

private data class GridSeaFeature(
    val col: Int,
    val row: Int,
    val kind: Int, // 0 = Semi-Cloaked Sea Mine (3x3 blast + enemy counter-ping!), 1 = Supply Drop Crate (+weapon or +hull repair!)
    var triggered: Boolean = false,
    var revealedBySonar: Boolean = false,
    var turnsLeft: Int = 8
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

private class UnderwaterTorpedo(
    val col: Int,
    var currentGy: Float,
    val stopRow: Int,
    val hitTarget: Boolean
)

private class FighterJetSquadron3D(
    val rowIndex: Int,
    val pendingCols: MutableList<Int>,
    var progress: Float = 0f
)

private class SatelliteSweepBeam(
    var progress: Float = 0f,
    var revealedDone: Boolean = false
)

private class WaterGeyser3D(
    val gx: Float,
    val gy: Float,
    var progress: Float = 0f,
    val maxHeightZ: Float = 1.45f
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
    var life: Float = 1f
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

private class AmbientSeaBird(
    var xNorm: Float,
    var yNorm: Float,
    var headingRad: Float,
    var speed: Float,
    var turnRate: Float,
    var targetTurnRate: Float,
    var turnTimerSec: Float,
    var wingPhase: Float,
    var flapBurstSec: Float, // > 0 = active wingbeats; <= 0 = graceful thermal glide!
    var glideTimerSec: Float,
    var altitude: Float, // 0.78..1.25 — drives scale & shadow offset
    val scale: Float
)

private class AmbientJumpingDolphin(
    var xNorm: Float,
    var yNorm: Float,
    var baseYNorm: Float,
    var dirX: Float,
    var vx: Float,
    var vy: Float,
    var jumpTimer: Float, // < -0.35 = waiting; -0.35..0 = submerged approach; 0..1 = ballistic leap!
    var cooldownSec: Float,
    var exitSplashed: Boolean = false,
    var entrySplashed: Boolean = false,
    val scale: Float
)

private class AmbientSurfaceSplash(
    val xNorm: Float,
    val yNorm: Float,
    val sizeDp: Float,
    var progress: Float = 0f,
    val speed: Float = 1.05f,
    val rotDeg: Float = 0f
)

private class AmbientMarineCreature(
    var xNorm: Float,
    var yNorm: Float,
    var headingRad: Float,
    var speed: Float,
    var baseSpeed: Float,
    var turnRate: Float,
    var targetTurnRate: Float,
    var steerTimerSec: Float,
    var depth: Float, // 0.15 = near surface (clearer), 0.85 = deep water (fainter)
    var targetDepth: Float,
    var swimAnimPhase: Float,
    val species: Int, // 0=Whale, 1=Manta Ray, 2=Shark, 3=Sea Turtle
    val scale: Float,
    val phase: Float
)

private class AmbientWhitecap(
    var xNorm: Float,
    var yNorm: Float,
    var life: Float,
    val maxLife: Float,
    val widthDp: Float,
    val driftSpeed: Float
)

private class AmbientCloud(
    var xNorm: Float,
    var yNorm: Float,
    val speedX: Float,
    val speedY: Float,
    val radiusFrac: Float
)

private class HeliPatrolState(
    var xNorm: Float = 0.84f,
    var yNorm: Float = 0.24f,
    var headingRad: Float = 2.2f,
    var speed: Float = 0.095f,
    var wpIndex: Int = 0,
    var loiterSec: Float = 0f,
    var downwashAccum: Float = 0f,
    var altitude: Float = 1.0f
)

private class FractalLightningBolt(
    val segments: List<Pair<Offset, Offset>>,
    val widths: List<Float>,
    var life: Float = 1.0f
)

private class NavalWakeRing(
    val gx: Float,
    val gy: Float,
    var progress: Float = 0f,
    val maxRadCells: Float = 0.62f
)

private class NavalCellLockAnim(
    val c: Int,
    val r: Int,
    val color: Color,
    var progress: Float = 0f
)

private class NavalSim60Fps(initialTilt: Float) {
    var timeSec: Float = 0f
    var smoothTilt: Float = initialTilt
    var radarSweepDeg: Float = 0f
    var wakeSpawnAccum: Float = 0f
    var blastLightFlash: Float = 0f
    var blastLightGx: Float = 3.5f
    var blastLightGy: Float = 3.5f
    var enemyTracerFlash: Float = 0f
    var lightningFlash: Float = 0f
    var nextLightningSec: Float = 3.8f
    var activeLightning: FractalLightningBolt? = null
    var satelliteSweep: SatelliteSweepBeam? = null
    var camShakeMag: Float = 0f
    var camShakeX: Float = 0f
    var camShakeY: Float = 0f
    var camZoomPunch: Float = 0f
    var cannonRecoilSec: Float = 0f
}

/**
 * Aspect-Perfect Symmetrical Naval Projection — centered cleanly inside the dedicated Ocean Canvas
 * (now that the Bottom Tactical Dock sits in its own non-overlapping Column slot below!).
 */
private object Battleship3DProjection {
    fun gridSpan(boardW: Float, boardH: Float): Float =
        min(boardW * 0.88f, boardH * 0.80f).coerceAtLeast(100f)

    fun project(
        gx: Float,
        gy: Float,
        gz: Float,
        n: Int,
        boardW: Float,
        boardH: Float,
        tilt: Float
    ): Offset {
        val nf = n.coerceAtLeast(1).toFloat()
        val u = (gx / nf) - 0.5f
        val v = (gy / nf) - 0.5f
        val span = gridSpan(boardW, boardH)
        val persp = (1.0f + v * tilt).coerceAtLeast(0.55f)
        val cx = boardW * 0.50f
        val cy = boardH * 0.50f
        val sx = cx + u * span * persp
        val sy = cy + v * span * (1.0f - tilt * 0.22f) - gz * (span * 0.16f) * persp
        return Offset(sx, sy)
    }

    fun unprojectToGrid(
        sx: Float,
        sy: Float,
        n: Int,
        boardW: Float,
        boardH: Float,
        tilt: Float
    ): Pair<Float, Float> {
        val span = gridSpan(boardW, boardH)
        val cx = boardW * 0.50f
        val cy = boardH * 0.50f
        val v = (sy - cy) / (span * (1.0f - tilt * 0.22f)).coerceAtLeast(1f)
        val persp = (1.0f + v * tilt).coerceAtLeast(0.55f)
        val u = (sx - cx) / (span * persp).coerceAtLeast(1f)
        val nf = n.toFloat()
        return ((u + 0.5f) * nf) to ((v + 0.5f) * nf)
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

    fun placeSeaFeatures(stage: Int, gridSize: Int, enemyShips: List<NavalShip>): List<GridSeaFeature> {
        val rng = Random(stage.toLong() * 7919L + 4099L)
        val occupied = Array(gridSize) { BooleanArray(gridSize) }
        for (s in enemyShips) for ((c, r) in s.cells) occupied[r][c] = true

        val free = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until gridSize) for (c in 0 until gridSize) if (!occupied[r][c]) free.add(c to r)
        free.shuffle(rng)

        val out = mutableListOf<GridSeaFeature>()
        val mineCount = (2 + (stage % 2)).coerceAtMost(free.size)
        val crateCount = 1.coerceAtMost((free.size - mineCount).coerceAtLeast(0))
        var idx = 0
        repeat(mineCount) {
            val (c, r) = free[idx++]
            out.add(GridSeaFeature(c, r, kind = 0, revealedBySonar = false, turnsLeft = 99))
        }
        repeat(crateCount) {
            val (c, r) = free[idx++]
            out.add(GridSeaFeature(c, r, kind = 1, revealedBySonar = true, turnsLeft = 7))
        }
        return out
    }

    /**
     * 100% FAIR STRATEGIC NAVAL AI (ZERO CHEATING!):
     * Never inspects hidden playerShips positions! Uses ONLY:
     * 1. Known `playerHits` board (0=unknown, 1=miss, 2=hit)
     * 2. Known set of already-sunk ship cells vs remaining unsunk ship lengths
     * Priority 1 (Axis-Lock Target Mode): Finishes damaged ships along their exact horizontal/vertical axis!
     * Priority 2 (Probability-Density Hunt Mode): Computes how many legal placements of remaining unsunk
     * ships overlap each unknown square and strikes high-probability open water (with fair stage-scaled skill).
     */
    fun pickFairStrategicEnemyShots(
        gridSize: Int,
        playerHits: Array<IntArray>,
        sunkShipCells: Set<Pair<Int, Int>>,
        remainingShipLengths: List<Int>,
        stage: Int,
        shotCount: Int
    ): List<Pair<Int, Int>> {
        val chosen = mutableListOf<Pair<Int, Int>>()
        val pickedSet = HashSet<Pair<Int, Int>>()

        fun isUnknown(c: Int, r: Int): Boolean =
            c in 0 until gridSize && r in 0 until gridSize && playerHits[r][c] == 0 && !pickedSet.contains(c to r)

        // Active unsunk hits on player board
        val activeHits = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until gridSize) for (c in 0 until gridSize) {
            if (playerHits[r][c] == 2 && !sunkShipCells.contains(c to r)) activeHits.add(c to r)
        }

        val optimalProb = (0.64f + min(0.32f, (stage - 1) * 0.035f)).coerceIn(0.64f, 0.96f)

        repeat(shotCount) {
            var nextTarget: Pair<Int, Int>? = null

            // 1. TARGET / AXIS-LOCK MODE
            if (activeHits.isNotEmpty() && Random.nextFloat() < optimalProb) {
                val axisTargets = mutableListOf<Pair<Int, Int>>()
                val orthoTargets = mutableListOf<Pair<Int, Int>>()

                for ((hc, hr) in activeHits) {
                    val hasHorizNeighbor = activeHits.any { (oc, or) -> or == hr && abs(oc - hc) == 1 }
                    val hasVertNeighbor = activeHits.any { (oc, or) -> oc == hc && abs(or - hr) == 1 }
                    if (hasHorizNeighbor) {
                        if (isUnknown(hc - 1, hr)) axisTargets.add((hc - 1) to hr)
                        if (isUnknown(hc + 1, hr)) axisTargets.add((hc + 1) to hr)
                    }
                    if (hasVertNeighbor) {
                        if (isUnknown(hc, hr - 1)) axisTargets.add(hc to (hr - 1))
                        if (isUnknown(hc, hr + 1)) axisTargets.add(hc to (hr + 1))
                    }
                    for ((dc, dr) in arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                        if (isUnknown(hc + dc, hr + dr)) orthoTargets.add((hc + dc) to (hr + dr))
                    }
                }
                val pool = if (axisTargets.isNotEmpty()) axisTargets else orthoTargets
                if (pool.isNotEmpty()) nextTarget = pool[Random.nextInt(pool.size)]
            }

            // 2. PROBABILITY-DENSITY HEATMAP HUNT MODE (100% Fair Deduction!)
            if (nextTarget == null) {
                val heat = Array(gridSize) { IntArray(gridSize) }
                val lengths = remainingShipLengths.ifEmpty { listOf(2) }
                for (len in lengths) {
                    // Horizontal placements
                    for (r in 0 until gridSize) for (c0 in 0..(gridSize - len)) {
                        var valid = true
                        for (k in 0 until len) {
                            val st = playerHits[r][c0 + k]
                            if (st == 1 || (st == 2 && sunkShipCells.contains((c0 + k) to r))) { valid = false; break }
                        }
                        if (valid) for (k in 0 until len) if (isUnknown(c0 + k, r)) heat[r][c0 + k]++
                    }
                    // Vertical placements
                    for (c in 0 until gridSize) for (r0 in 0..(gridSize - len)) {
                        var valid = true
                        for (k in 0 until len) {
                            val st = playerHits[r0 + k][c]
                            if (st == 1 || (st == 2 && sunkShipCells.contains(c to (r0 + k)))) { valid = false; break }
                        }
                        if (valid) for (k in 0 until len) if (isUnknown(c, r0 + k)) heat[r0 + k][c]++
                    }
                }

                val candidates = mutableListOf<Triple<Int, Int, Int>>()
                var maxScore = 0
                for (r in 0 until gridSize) for (c in 0 until gridSize) {
                    if (isUnknown(c, r)) {
                        val parityBoost = if ((c + r) % 2 == 0) 2 else 0
                        val sc = heat[r][c] + parityBoost
                        if (sc > maxScore) maxScore = sc
                        candidates.add(Triple(c, r, sc))
                    }
                }
                if (candidates.isNotEmpty()) {
                    val useSmart = (Random.nextFloat() < optimalProb)
                    val bestBand = if (useSmart) {
                        candidates.filter { it.third >= (maxScore * 0.85f).toInt() }.ifEmpty { candidates }
                    } else {
                        candidates
                    }
                    val pick = bestBand[Random.nextInt(bestBand.size)]
                    nextTarget = pick.first to pick.second
                }
            }

            if (nextTarget != null) {
                pickedSet.add(nextTarget)
                chosen.add(nextTarget)
            }
        }
        return chosen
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

private fun generateFractalLightning(w: Float, h: Float): FractalLightningBolt {
    val segs = mutableListOf<Pair<Offset, Offset>>()
    val widths = mutableListOf<Float>()
    var curX = w * (0.18f + Random.nextFloat() * 0.64f)
    var curY = 0f
    val steps = 8
    val endY = h * (0.42f + Random.nextFloat() * 0.25f)
    for (i in 1..steps) {
        val nxtX = (curX + (Random.nextFloat() - 0.5f) * w * 0.14f).coerceIn(w * 0.08f, w * 0.92f)
        val nxtY = endY * (i.toFloat() / steps)
        segs.add(Offset(curX, curY) to Offset(nxtX, nxtY))
        widths.add(3.6f - i * 0.24f)
        if (i in 2..6 && Random.nextFloat() < 0.68f) {
            var bx = nxtX; var by = nxtY
            val dir = if (Random.nextBoolean()) 1f else -1f
            repeat(3) { bStep ->
                val nbx = bx + dir * (14f + Random.nextFloat() * 28f)
                val nby = by + (18f + Random.nextFloat() * 34f)
                segs.add(Offset(bx, by) to Offset(nbx, nby))
                widths.add((1.9f - bStep * 0.45f).coerceAtLeast(0.7f))
                bx = nbx; by = nby
            }
        }
        curX = nxtX; curY = nxtY
    }
    return FractalLightningBolt(segs, widths, life = 1.0f)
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
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            NavalTextureAtlas.ensureBuilt(ctx.applicationContext)
        }
    }

    var stage by remember { mutableIntStateOf(ArcadeProgressStore.getStage(ctx, "battleship")) }
    var sfxOn by remember { mutableStateOf(ArcadeOfflineSoundBank.enabled) }
    var cameraAngle by remember { mutableStateOf(NavalCameraAngle.TACTICAL_TOP) }
    var atmosphere by remember { mutableStateOf(NavalSeaAtmosphere.forStage(stage)) }
    val theater = remember(stage) { theaterForStage(stage) }

    val sim = remember { NavalSim60Fps(cameraAngle.tilt) }
    var enemyAlertBanner by remember { mutableStateOf(false) }
    var myFleetUnderFire by remember { mutableStateOf(false) }

    var gridSize by remember { mutableIntStateOf(BattleshipGenerator.gridSizeForStage(stage)) }
    var enemyShips by remember { mutableStateOf<List<NavalShip>>(emptyList()) }
    var playerShips by remember { mutableStateOf<List<NavalShip>>(emptyList()) }
    var seaFeatures by remember { mutableStateOf<List<GridSeaFeature>>(emptyList()) }

    var enemyFog by remember { mutableStateOf(Array(9) { IntArray(9) }) }
    var playerHits by remember { mutableStateOf(Array(9) { IntArray(9) }) }
    var showPlayerBoard by remember { mutableStateOf(false) }

    // Balanced Hard-Earned 5-Weapon Tactical Arsenal
    var sonarCharges by remember { mutableIntStateOf(1) }
    var torpedoCharges by remember { mutableIntStateOf(1) }
    var salvoCharges by remember { mutableIntStateOf(0) }
    var airstrikeCharges by remember { mutableIntStateOf(0) }
    var satelliteCharges by remember { mutableIntStateOf(0) }
    var activeWeapon by remember { mutableStateOf("CANNON") } // CANNON, SONAR, TORPEDO, SALVO, JETS, SATELLITE

    var hitStreak by remember { mutableIntStateOf(0) }
    var turnHitsInRow by remember { mutableIntStateOf(0) } // Max 1 bonus shot per turn so enemy fights back!
    var enemyTurnCounter by remember { mutableIntStateOf(0) }
    var shotsFired by remember { mutableIntStateOf(0) }
    var totalHits by remember { mutableIntStateOf(0) }
    var battleScore by remember { mutableIntStateOf(0) }
    var playerTurn by remember { mutableStateOf(true) }
    var battleStatus by remember { mutableStateOf("PLAYING") }
    var bannerMsg by remember { mutableStateOf("") }
    var targetReticleCell by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var lastWeaponTapMs by remember { mutableLongStateOf(0L) }

    val enemySinkAnims = remember { HashMap<Int, Float>() }
    val playerSinkAnims = remember { HashMap<Int, Float>() }

    val missiles = remember { mutableListOf<IncomingMissile3D>() }
    val torpedoes = remember { mutableListOf<UnderwaterTorpedo>() }
    val jetSquadrons = remember { mutableListOf<FighterJetSquadron3D>() }
    val geysers = remember { mutableListOf<WaterGeyser3D>() }
    val explosions = remember { mutableListOf<ExplosionBurst3D>() }
    val smokePuffs = remember { mutableListOf<SmokePuff3D>() }
    val sonarPulses = remember { mutableListOf<SonarPulse3D>() }
    val callouts = remember { mutableListOf<CombatCallout3D>() }
    val sparks = remember { mutableListOf<ArcadeSpark>() }
    val ripples = remember { mutableListOf<ArcadeRipple>() }
    val wakeRings = remember { mutableListOf<NavalWakeRing>() }
    val cellLocks = remember { mutableListOf<NavalCellLockAnim>() }

    // Living Ambient Maritime Ecosystem Entities (Physics-Driven Natural Motion!)
    val rainDrops = remember { List(55) { StormRainDrop(Random.nextFloat(), Random.nextFloat(), 1.35f + Random.nextFloat() * 1.0f, 14f + Random.nextFloat() * 14f) } }
    val seaBirds = remember {
        List(4) { i ->
            AmbientSeaBird(
                xNorm = 0.15f + i * 0.24f,
                yNorm = 0.12f + i * 0.22f,
                headingRad = if (i % 2 == 0) (0.25f + i * 0.4f) else (2.85f - i * 0.3f),
                speed = 0.056f + (i % 2) * 0.016f,
                turnRate = (if (i % 2 == 0) 0.22f else -0.20f),
                targetTurnRate = (if (i % 2 == 0) 0.25f else -0.22f),
                turnTimerSec = 1.4f + i * 0.9f,
                wingPhase = i * 2.1f,
                flapBurstSec = 1.6f + (i % 2) * 0.8f,
                glideTimerSec = 0f,
                altitude = 0.88f + (i % 3) * 0.13f,
                scale = 0.88f + (i % 2) * 0.16f
            )
        }
    }
    val jumpingDolphins = remember {
        List(2) { i ->
            AmbientJumpingDolphin(
                xNorm = 0.25f + i * 0.46f,
                yNorm = if (i == 0) 0.16f else 0.84f,
                baseYNorm = if (i == 0) 0.16f else 0.84f,
                dirX = if (i % 2 == 0) 1f else -1f,
                vx = if (i % 2 == 0) 0.072f else -0.072f,
                vy = 0f,
                jumpTimer = -1f,
                cooldownSec = 1.8f + i * 3.4f,
                scale = 0.92f + i * 0.12f
            )
        }
    }
    val surfaceSplashes = remember { mutableListOf<AmbientSurfaceSplash>() }
    val marineLife = remember {
        List(4) { i ->
            val spd = when (i) { 0 -> 0.015f; 1 -> 0.022f; 2 -> 0.032f; else -> 0.017f }
            AmbientMarineCreature(
                xNorm = 0.22f + i * 0.19f,
                yNorm = when (i) { 0 -> 0.15f; 1 -> 0.85f; 2 -> 0.17f; else -> 0.83f },
                headingRad = if (i % 2 == 0) 0.15f else 3.05f,
                speed = spd,
                baseSpeed = spd,
                turnRate = 0f,
                targetTurnRate = if (i % 2 == 0) 0.14f else -0.14f,
                steerTimerSec = 2.0f + i * 1.1f,
                depth = 0.35f + (i % 2) * 0.25f,
                targetDepth = 0.25f + (i % 3) * 0.22f,
                swimAnimPhase = i * 1.3f,
                species = i, // 0=Whale, 1=Manta, 2=Shark, 3=Sea Turtle
                scale = 0.94f + (i % 2) * 0.14f,
                phase = i * 1.9f
            )
        }
    }
    val whitecaps = remember {
        List(14) { i ->
            AmbientWhitecap(
                xNorm = Random.nextFloat(),
                yNorm = Random.nextFloat(),
                life = Random.nextFloat() * 3.2f,
                maxLife = 2.6f + Random.nextFloat() * 2.2f,
                widthDp = 10f + Random.nextFloat() * 16f,
                driftSpeed = 0.014f + Random.nextFloat() * 0.014f
            )
        }
    }
    val clouds = remember { List(4) { i -> AmbientCloud(i * 0.28f, 0.12f + i * 0.21f, 0.011f + i * 0.003f, 0.004f + (i % 2) * 0.002f, 0.20f + (i % 2) * 0.08f) } }
    val heliState = remember { HeliPatrolState() }

    val shakeX = remember { Animatable(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    var boardW by remember { mutableFloatStateOf(1f) }
    var boardH by remember { mutableFloatStateOf(1f) }

    val chartPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) } }
    val calloutPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) } }
    val texPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val shipPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val sunkShipFilter = remember { PorterDuffColorFilter(0xFFB89898.toInt(), PorterDuff.Mode.MULTIPLY) }
    val spritePaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val oceanMatA = remember { AndroidMatrix() }
    val oceanMatB = remember { AndroidMatrix() }
    val spriteRect = remember { RectF() }

    fun isShipSunk(ship: NavalShip, board: Array<IntArray>): Boolean =
        ship.cells.all { (c, r) -> board[r][c] == 2 }

    fun spawnSeaFx3D(c: Int, r: Int, isHit: Boolean, isSink: Boolean) {
        val pt = Battleship3DProjection.project(c + 0.5f, r + 0.5f, if (isHit) 0.08f else 0.01f, gridSize, boardW, boardH, sim.smoothTilt)
        val px = pt.x; val py = pt.y
        val cellPx = Battleship3DProjection.gridSpan(boardW, boardH) / gridSize.toFloat()
        if (isHit) {
            sim.blastLightFlash = if (isSink) 1.0f else 0.72f
            sim.camShakeMag = max(sim.camShakeMag, if (isSink) 13f else 7.5f)
            sim.camZoomPunch = max(sim.camZoomPunch, if (isSink) 0.036f else 0.018f)
            sim.blastLightGx = c + 0.5f; sim.blastLightGy = r + 0.5f
            explosions.add(ExplosionBurst3D(c + 0.5f, r + 0.5f, 0.14f, scale = if (isSink) 1.55f else 1.05f, progress = 0f))

            val fireCnt = if (isSink) 36 else 20
            for (i in 0 until fireCnt) {
                val a = Random.nextDouble(0.0, 2.0 * PI)
                val sp = Random.nextFloat() * (if (isSink) 340f else 220f) + 55f
                val col = when (i % 3) { 0 -> Color(0xFFFFFDE7); 1 -> Color(0xFFFF9100); else -> Color(0xFFFF3D00) }
                sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat() - 95f, 1f, Random.nextFloat() * 3.8f + 1.6f, col))
            }
            for (i in 0 until (if (isSink) 9 else 5)) {
                smokePuffs.add(
                    SmokePuff3D(
                        x = px + (Random.nextFloat() - 0.5f) * cellPx * 0.48f,
                        y = py + (Random.nextFloat() - 0.5f) * cellPx * 0.25f,
                        vx = 12f + (Random.nextFloat() - 0.35f) * 30f,
                        vy = -(45f + Random.nextFloat() * 52f),
                        sizePx = cellPx * (0.50f + Random.nextFloat() * 0.34f),
                        rotationDeg = Random.nextFloat() * 360f,
                        rotSpeed = (Random.nextFloat() - 0.5f) * 44f,
                        life = 1f
                    )
                )
            }
            ripples.add(ArcadeRipple(px, py, 0f, cellPx * (if (isSink) 3.2f else 1.9f), Color(0xFFFF9100)))
        } else {
            geysers.add(WaterGeyser3D(c + 0.5f, r + 0.5f, progress = 0f, maxHeightZ = 1.40f))
            for (i in 0 until 15) {
                val a = Random.nextDouble(0.0, 2.0 * PI)
                val sp = Random.nextFloat() * 140f + 35f
                sparks.add(ArcadeSpark(px, py, (cos(a) * sp).toFloat(), (sin(a) * sp).toFloat() - 110f, 0.85f, Random.nextFloat() * 3.0f + 1.4f, Color(0xFFE0F2FE)))
            }
            ripples.add(ArcadeRipple(px, py, 0f, cellPx * 1.40f, Color(0xFFE0F2FE)))
            ripples.add(ArcadeRipple(px, py, 0.24f, cellPx * 1.95f, Color(0xFF7DD3FC)))
        }
        if (sparks.size > 220) sparks.subList(0, sparks.size - 220).clear()
        if (smokePuffs.size > 80) smokePuffs.subList(0, smokePuffs.size - 80).clear()
    }

    fun triggerShipSinkingSequence(ship: NavalShip, isEnemy: Boolean) {
        val map = if (isEnemy) enemySinkAnims else playerSinkAnims
        if (!map.containsKey(ship.id)) map[ship.id] = 0.01f
        scope.launch {
            for ((idx, cellPt) in ship.cells.withIndex()) {
                if (idx > 0) delay(165L)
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
        val eShips = BattleshipGenerator.placeFleet(stage, stage.toLong() * 31337L + 77L)
        enemyShips = eShips
        playerShips = BattleshipGenerator.placeFleet(stage, stage.toLong() * 9973L + 555L + fleetSeedOffset)
        seaFeatures = BattleshipGenerator.placeSeaFeatures(stage, n, eShips)
        enemyFog = Array(n) { IntArray(n) }
        playerHits = Array(n) { IntArray(n) }
        enemySinkAnims.clear(); playerSinkAnims.clear()
        missiles.clear(); torpedoes.clear(); jetSquadrons.clear(); sim.satelliteSweep = null
        geysers.clear(); explosions.clear(); smokePuffs.clear(); sonarPulses.clear(); callouts.clear(); sparks.clear(); ripples.clear(); wakeRings.clear(); cellLocks.clear(); surfaceSplashes.clear()
        enemyAlertBanner = false; myFleetUnderFire = false
        // Tighter, strategic starting gear as stages advance!
        sonarCharges = 1
        torpedoCharges = if (stage <= 4) 1 else 0
        salvoCharges = 0; airstrikeCharges = 0; satelliteCharges = 0
        activeWeapon = "CANNON"
        hitStreak = 0; turnHitsInRow = 0; enemyTurnCounter = 0; shotsFired = 0; totalHits = 0; battleScore = 0
        targetReticleCell = null; sim.blastLightFlash = 0f; sim.enemyTracerFlash = 0f
        playerTurn = true; showPlayerBoard = false; battleStatus = "PLAYING"
        bannerMsg = if (isEn) "${theaterForStage(stage).title(true)} • Enemy AI armed & hunting — strike smart!" else "${theaterForStage(stage).title(false)} • צי האויב חכם ומגיב במטחים — בהצלחה!"
    }

    LaunchedEffect(Unit) { initCampaign(stage) }

    fun resolveEnemyImpacts(targets: List<Pair<Int, Int>>) {
        val n = gridSize
        sim.enemyTracerFlash = 1.0f
        val nextBoard = Array(n) { r -> playerHits[r].clone() }
        var anyEnemyHit = false
        var sunkPlayerShip: NavalShip? = null
        var lastCoordStr = ""

        for ((tc, tr) in targets) {
            if (tc !in 0 until n || tr !in 0 until n) continue
            lastCoordStr = "${'A' + tc}${tr + 1}"
            val hitShip = playerShips.firstOrNull { s -> s.cells.any { it.first == tc && it.second == tr } }
            if (hitShip != null) {
                nextBoard[tr][tc] = 2
                anyEnemyHit = true
                val sunk = isShipSunk(hitShip, nextBoard)
                if (sunk) sunkPlayerShip = hitShip
                if (showPlayerBoard) {
                    spawnSeaFx3D(tc, tr, isHit = true, isSink = sunk)
                    callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (sunk) (if (isEn) "SUNK!" else "טובעה!") else (if (isEn) "HIT!" else "פגיעה!"), Color(0xFFFF5252)))
                }
                if (sunk) triggerShipSinkingSequence(hitShip, isEnemy = false)
            } else {
                if (nextBoard[tr][tc] == 0) nextBoard[tr][tc] = 1
                if (showPlayerBoard) spawnSeaFx3D(tc, tr, isHit = false, isSink = false)
            }
        }
        playerHits = nextBoard

        if (anyEnemyHit) {
            myFleetUnderFire = true
            ArcadeOfflineSoundBank.play(ctx, if (sunkPlayerShip != null) ArcadeSoundId.NAVAL_SINK else ArcadeSoundId.NAVAL_HIT, volume = 0.88f)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch { shakeX.snapTo(-12f); shakeX.animateTo(12f, tween(45)); shakeX.animateTo(0f, spring(0.5f, 460f)) }
            val pAlive = playerShips.count { !isShipSunk(it, nextBoard) }
            bannerMsg = when {
                sunkPlayerShip != null -> if (isEn) "ALERT! Enemy sunk your ${sunkPlayerShip.nameEn} ($lastCoordStr)! ($pAlive left)" else "אזהרה! האויב הטביע את ה${sunkPlayerShip.nameHe} ב-$lastCoordStr! ($pAlive נותרו)"
                targets.size > 1 -> if (isEn) "ENEMY BARRAGE HIT YOUR FLEET at $lastCoordStr!" else "מטח האויב פגע בצי שלך ב-$lastCoordStr!"
                else -> if (isEn) "Enemy hit your fleet at $lastCoordStr!" else "האויב פגע בספינה שלך ב-$lastCoordStr!"
            }
            if (playerShips.all { isShipSunk(it, nextBoard) }) battleStatus = "DEFEAT"
        } else {
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SPLASH, volume = 0.65f)
            bannerMsg = if (targets.size > 1) {
                if (isEn) "Enemy ${targets.size}-shell barrage missed! Your turn!" else "מטח האויב (${targets.size} פגזים) החטיא! תורך!"
            } else {
                if (isEn) "Enemy missed at $lastCoordStr! Your turn!" else "האויב החטיא ב-$lastCoordStr! תורך לירות!"
            }
        }
        turnHitsInRow = 0
        playerTurn = true
    }

    fun runEnemyCounterStrike(extraWarning: String? = null) {
        playerTurn = false
        scope.launch {
            delay(460L)
            if (battleStatus != "PLAYING") return@launch
            val n = gridSize
            enemyTurnCounter++

            // Fair Escalating Enemy Artillery Barrages (Dual shots every 2–3 turns on Stage 2+, Triple every 5th on Stage 10+!)
            val shotCount = when {
                stage >= 10 && enemyTurnCounter % 5 == 0 -> 3
                stage >= 7 && enemyTurnCounter % 2 == 0 -> 2
                stage >= 2 && enemyTurnCounter % 3 == 0 -> 2
                else -> 1
            }

            if (shotCount > 1) {
                bannerMsg = extraWarning ?: (if (isEn) "WARNING! Enemy launching $shotCount-shell barrage!" else "אזהרה! האויב משגר מטח של $shotCount טילים!")
                delay(280L)
            }

            val sunkCells = HashSet<Pair<Int, Int>>()
            val remainingLengths = mutableListOf<Int>()
            for (s in playerShips) {
                if (isShipSunk(s, playerHits)) sunkCells.addAll(s.cells) else remainingLengths.add(s.length)
            }

            val picks = BattleshipGenerator.pickFairStrategicEnemyShots(
                gridSize = n,
                playerHits = playerHits,
                sunkShipCells = sunkCells,
                remainingShipLengths = remainingLengths,
                stage = stage,
                shotCount = shotCount
            )
            if (picks.isEmpty()) { playerTurn = true; return@launch }

            if (showPlayerBoard) {
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_CANNON, volume = 0.72f)
                for ((idx, pt) in picks.withIndex()) {
                    missiles.add(IncomingMissile3D(n * (0.30f + idx * 0.22f), -1.0f, pt.first + 0.5f, pt.second + 0.5f, pt.first, pt.second, 1.85f, isEnemyShell = true, isSalvo = (picks.size > 1)))
                }
            } else {
                resolveEnemyImpacts(picks)
            }
        }
    }

    fun resolvePlayerMissileImpact(targets: List<Pair<Int, Int>>, fromSpecial: Boolean = false) {
        val n = gridSize
        val nextFog = Array(n) { row -> enemyFog[row].clone() }
        val expandedTargets = ArrayDeque<Pair<Int, Int>>()
        targets.forEach { expandedTargets.add(it) }
        val visited = HashSet<Pair<Int, Int>>()

        var anyHit = false
        var anyCrate = false
        var anyMine = false
        var repairedHull = false
        var sunkShip: NavalShip? = null

        // Tick expiring supply crates on enemy board
        for (f in seaFeatures) {
            if (!f.triggered && f.kind == 1) {
                f.turnsLeft--
                if (f.turnsLeft <= 0) f.triggered = true
            }
        }

        while (expandedTargets.isNotEmpty()) {
            val cellPt = expandedTargets.removeFirst()
            if (!visited.add(cellPt)) continue
            val (tc, tr) = cellPt
            if (tc !in 0 until n || tr !in 0 until n) continue

            val feat = seaFeatures.firstOrNull { !it.triggered && it.col == tc && it.row == tr }
            if (feat != null) {
                feat.triggered = true
                if (feat.kind == 0) {
                    // SEA MINE 3x3 CHAIN-REACTION DETONATION (High Risk-Reward: triggers enemy counter-ping!)
                    anyMine = true
                    spawnSeaFx3D(tc, tr, isHit = true, isSink = true)
                    callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "MINE BLAST!" else "פיצוץ מוקש!", Color(0xFFFF5286)))
                    for (dr in -1..1) for (dc in -1..1) {
                        val nc = tc + dc; val nr = tr + dr
                        if (nc in 0 until n && nr in 0 until n && (nc != tc || nr != tr)) expandedTargets.add(nc to nr)
                    }
                } else {
                    // SUPPLY DROP CRATE LOOT: Hull Repair if damaged OR bonus weapon!
                    anyCrate = true
                    battleScore += 300
                    val damagedCell = playerShips.filter { !isShipSunk(it, playerHits) }
                        .flatMap { it.cells }.firstOrNull { (pc, pr) -> playerHits[pr][pc] == 2 }
                    if (damagedCell != null && Random.nextFloat() < 0.50f) {
                        val nextP = Array(n) { r -> playerHits[r].clone() }
                        nextP[damagedCell.second][damagedCell.first] = 0
                        playerHits = nextP
                        repairedHull = true
                        callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 HULL REPAIR!" else "תיקון ספינה!", Color(0xFF2EE6A6)))
                    } else {
                        when (Random.nextInt(4)) {
                            0 -> { torpedoCharges = (torpedoCharges + 1).coerceAtMost(2); callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 TORPEDO!" else "+1 טורפדו!", Color(0xFF38BDF8))) }
                            1 -> { salvoCharges = (salvoCharges + 1).coerceAtMost(2); callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 SALVO!" else "+1 מטח!", Color(0xFFFF80AB))) }
                            2 -> { airstrikeCharges = (airstrikeCharges + 1).coerceAtMost(2); callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 JETS!" else "+1 מטוסים!", Color(0xFFFFD54F))) }
                            else -> { satelliteCharges = (satelliteCharges + 1).coerceAtMost(2); callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (isEn) "+1 SATELLITE!" else "+1 לוויין!", Color(0xFFC084FC))) }
                        }
                    }
                    ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.PAC_UNLOCK_CHIME, volume = 0.85f)
                }
            }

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
                callouts.add(CombatCallout3D(tc + 0.5f, tr + 0.5f, if (sunk) (if (isEn) "SUNK! +$pts" else "טובעה! +$pts") else "+$pts", if (sunk) Color(0xFFFFD54F) else Color(0xFFFF9100)))
            } else {
                if (nextFog[tr][tc] != 2) nextFog[tr][tc] = 1
                spawnSeaFx3D(tc, tr, isHit = false, isSink = false)
            }
        }
        enemyFog = nextFog

        if (enemyShips.all { isShipSunk(it, nextFog) }) {
            sunkShip?.let { triggerShipSinkingSequence(it, isEnemy = true) }
            val finalScore = max(battleScore, 300) + stage * 30
            ArcadeProgressStore.recordWin(ctx, "battleship", stage, finalScore)
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.VICTORY, volume = 0.90f)
            scope.launch {
                delay(1500L)
                battleStatus = "VICTORY"
            }
            return
        }

        if (anyHit || anyCrate || anyMine) {
            if (anyHit) {
                hitStreak++
                turnHitsInRow++
                sunkShip?.let { triggerShipSinkingSequence(it, isEnemy = true) }
                // Harder-earned tactical streak rewards!
                if (hitStreak == 4) {
                    salvoCharges = (salvoCharges + 1).coerceAtMost(2)
                    bannerMsg = if (isEn) "4-HIT STREAK! SALVO ARMED!" else "רצף 4 פגיעות! מטח טילים מוכן!"
                } else if (hitStreak == 5 || (sunkShip != null && sunkShip.length >= 4)) {
                    airstrikeCharges = (airstrikeCharges + 1).coerceAtMost(2)
                    bannerMsg = if (isEn) "CAPITAL SHIP SUNK — FIGHTER JETS READY!" else "תקיפת מטוסי קרב מוכנה לשיגור!"
                } else if (hitStreak >= 6 && hitStreak % 2 == 0) {
                    satelliteCharges = (satelliteCharges + 1).coerceAtMost(2)
                    bannerMsg = if (isEn) "6-HIT STREAK! ORBITAL SATELLITE ONLINE!" else "רצף 6! לוויין ריגול זמין!"
                } else if (sunkShip != null) {
                    torpedoCharges = (torpedoCharges + 1).coerceAtMost(2)
                    bannerMsg = if (isEn) "SUNK ${sunkShip.nameEn.uppercase()}! (+1 Torpedo)" else "הטבעת ${sunkShip.nameHe}! (+1 טורפדו)"
                } else if (hitStreak % 3 == 0) {
                    sonarCharges = (sonarCharges + 1).coerceAtMost(2)
                }
            }
            if (anyHit || anyMine) {
                ArcadeOfflineSoundBank.play(ctx, if (sunkShip != null || anyMine) ArcadeSoundId.NAVAL_SINK else ArcadeSoundId.NAVAL_HIT, volume = 0.92f)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch { shakeX.snapTo(-14f); shakeX.animateTo(14f, tween(45)); shakeX.animateTo(0f, spring(0.5f, 460f)) }
            }

            // FAIR TURN PACING:
            // - Detonating a Sea Mine reveals your firing signature -> immediate enemy return fire!
            // - Special weapons (Torpedo/Salvo/Jets) end your turn so the enemy gets a fair response!
            // - Standard direct hit grants MAX 1 bonus shot per turn; after 2 hits in one turn, enemy fires back!
            if (anyMine) {
                val warn = if (isEn) "MINE DETONATED 3×3! Enemy locked onto shockwave!" else "מוקש התפוצץ 3×3! האויב זיהה את ההדף ומשיב אש!"
                bannerMsg = warn
                runEnemyCounterStrike(extraWarning = warn)
            } else if (fromSpecial) {
                if (anyCrate) bannerMsg = if (repairedHull) (if (isEn) "CRATE: Hull Repaired! Enemy returning fire..." else "ארגז אספקה: תוקנה ספינה! האויב משיב אש...") else (if (isEn) "SUPPLY CRATE CAPTURED! Enemy returning fire..." else "אספת ארגז אספקה! האויב משיב אש...")
                runEnemyCounterStrike()
            } else if (anyHit && turnHitsInRow < 2) {
                if (sunkShip == null && hitStreak < 4) {
                    bannerMsg = if (isEn) "DIRECT HIT! 1 Bonus shot (Streak ×$hitStreak)!" else "פגיעה ישירה! יריית בונוס אחת (רצף ×$hitStreak)!"
                }
            } else {
                // Used bonus shot (2 hits in row) or crate-only -> fair enemy counter-strike!
                if (anyCrate && !anyHit) {
                    bannerMsg = if (repairedHull) (if (isEn) "HULL REPAIRED! Enemy returning fire..." else "ספינה תוקנה! האויב משיב אש...") else (if (isEn) "SUPPLY CRATE CAPTURED! Enemy returning fire..." else "אספת ארגז אספקה! האויב משיב אש...")
                } else if (anyHit) {
                    bannerMsg = if (isEn) "Double Hit! Enemy returning fire..." else "פגיעה כפולה! האויב משיב אש..."
                }
                runEnemyCounterStrike()
            }
        } else {
            hitStreak = 0
            turnHitsInRow = 0
            ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SPLASH, volume = 0.80f)
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            bannerMsg = if (isEn) "Splash! Enemy returning fire..." else "החטאה במים! האויב משיב אש..."
            runEnemyCounterStrike()
        }
    }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                lastNs = nowNs
                sim.timeSec += dt
                sim.radarSweepDeg = (sim.radarSweepDeg + dt * 52f) % 360f

                sim.smoothTilt += (cameraAngle.tilt - sim.smoothTilt) * (dt * 9.0f).coerceAtMost(1f)
                if (sim.blastLightFlash > 0f) sim.blastLightFlash = (sim.blastLightFlash - dt * 2.4f).coerceAtLeast(0f)
                if (sim.enemyTracerFlash > 0f) sim.enemyTracerFlash = (sim.enemyTracerFlash - dt * 1.8f).coerceAtLeast(0f)
                val alertNow = sim.enemyTracerFlash > 0.18f
                if (alertNow != enemyAlertBanner) enemyAlertBanner = alertNow
                if (sim.cannonRecoilSec > 0f) sim.cannonRecoilSec = (sim.cannonRecoilSec - dt).coerceAtLeast(0f)

                if (sim.camShakeMag > 0.1f) {
                    sim.camShakeMag *= exp(-dt * 11.5f)
                    sim.camShakeX = sin(sim.timeSec * 62f) * sim.camShakeMag
                    sim.camShakeY = cos(sim.timeSec * 53f) * sim.camShakeMag * 0.72f
                } else { sim.camShakeMag = 0f; sim.camShakeX = 0f; sim.camShakeY = 0f }
                if (sim.camZoomPunch > 0.0008f) sim.camZoomPunch *= exp(-dt * 9.0f) else sim.camZoomPunch = 0f

                // Expanding ship wake rings
                sim.wakeSpawnAccum += dt
                if (sim.wakeSpawnAccum >= 0.36f) {
                    sim.wakeSpawnAccum = 0f
                    val visibleShips = if (showPlayerBoard) playerShips else enemyShips.filter { isShipSunk(it, enemyFog) }
                    for (sh in visibleShips) {
                        val isSunkSh = isShipSunk(sh, if (showPlayerBoard) playerHits else enemyFog)
                        if (!isSunkSh) {
                            val stern = sh.cells.last()
                            wakeRings.add(NavalWakeRing(stern.first + 0.5f, stern.second + 0.5f, 0f, 0.78f))
                        }
                    }
                    if (wakeRings.size > 28) wakeRings.subList(0, wakeRings.size - 28).clear()
                }
                val wkIt = wakeRings.iterator(); while (wkIt.hasNext()) { val wk = wkIt.next(); wk.progress += dt * 0.75f; if (wk.progress >= 1f) wkIt.remove() }
                val clIt = cellLocks.iterator(); while (clIt.hasNext()) { val cl = clIt.next(); cl.progress += dt * 2.4f; if (cl.progress >= 1f) clIt.remove() }

                for (key in enemySinkAnims.keys.toList()) {
                    val cur = enemySinkAnims[key] ?: 0f
                    if (cur < 1f) enemySinkAnims[key] = (cur + dt * 0.36f).coerceAtMost(1f)
                }
                for (key in playerSinkAnims.keys.toList()) {
                    val cur = playerSinkAnims[key] ?: 0f
                    if (cur < 1f) playerSinkAnims[key] = (cur + dt * 0.36f).coerceAtMost(1f)
                }

                // 1) REALISTIC COASTAL SEAGULLS: Lazy curving thermal arcs + flap-burst then wide-wing glide!
                for (b in seaBirds) {
                    b.turnTimerSec -= dt
                    if (b.turnTimerSec <= 0f) {
                        b.turnTimerSec = 1.8f + Random.nextFloat() * 2.8f
                        b.targetTurnRate = (Random.nextFloat() - 0.5f) * 0.95f
                    }
                    // Gentle boundary steer back over the sea theater so they soar naturally without jarring teleports
                    if (b.xNorm < 0.08f || b.xNorm > 0.92f || b.yNorm < 0.07f || b.yNorm > 0.93f) {
                        val toCenter = atan2((0.50f - b.yNorm).toDouble(), (0.50f - b.xNorm).toDouble()).toFloat()
                        var diff = (toCenter - b.headingRad) % (2f * PI.toFloat())
                        if (diff > PI.toFloat()) diff -= 2f * PI.toFloat()
                        if (diff < -PI.toFloat()) diff += 2f * PI.toFloat()
                        b.targetTurnRate = diff.coerceIn(-1.1f, 1.1f)
                    }
                    b.turnRate += (b.targetTurnRate - b.turnRate) * (dt * 2.2f).coerceAtMost(1f)
                    b.headingRad += b.turnRate * dt

                    // Alternate between 3-4 wingbeats and serene wide-wing thermal gliding
                    if (b.flapBurstSec > 0f) {
                        b.flapBurstSec -= dt
                        b.wingPhase = (b.wingPhase + dt * 11.2f) % 8f
                        b.speed += (0.076f - b.speed) * (dt * 2.5f).coerceAtMost(1f)
                        b.altitude = (b.altitude + dt * 0.06f).coerceAtMost(1.22f)
                        if (b.flapBurstSec <= 0f) b.glideTimerSec = 1.8f + Random.nextFloat() * 2.6f
                    } else {
                        b.glideTimerSec -= dt
                        // Ease wings smoothly to frame 0 (wide outstretched glide!)
                        val distToZero = if (b.wingPhase > 4f) (8f - b.wingPhase) else -b.wingPhase
                        b.wingPhase = (b.wingPhase + distToZero * (dt * 7.5f).coerceAtMost(1f) + 8f) % 8f
                        b.speed += (0.052f - b.speed) * (dt * 1.4f).coerceAtMost(1f)
                        b.altitude = (b.altitude - dt * 0.035f).coerceAtLeast(0.80f)
                        if (b.glideTimerSec <= 0f) b.flapBurstSec = 1.2f + Random.nextFloat() * 1.4f
                    }
                    b.xNorm += cos(b.headingRad) * b.speed * dt
                    b.yNorm += sin(b.headingRad) * b.speed * 0.62f * dt
                }

                // 2) REALISTIC JUMPING DOLPHINS: Submerged approach -> fixed exit splash -> ballistic leap -> fixed plunge splash!
                for (dp in jumpingDolphins) {
                    if (dp.jumpTimer < -0.35f) {
                        dp.cooldownSec -= dt
                        if (dp.cooldownSec <= 0f) {
                            dp.jumpTimer = -0.35f
                            dp.exitSplashed = false
                            dp.entrySplashed = false
                            dp.dirX = if (Random.nextBoolean()) 1f else -1f
                            dp.xNorm = if (dp.dirX > 0f) (0.20f + Random.nextFloat() * 0.42f) else (0.38f + Random.nextFloat() * 0.42f)
                            dp.baseYNorm = if (Random.nextBoolean()) (0.11f + Random.nextFloat() * 0.08f) else (0.81f + Random.nextFloat() * 0.08f)
                            dp.yNorm = dp.baseYNorm
                            dp.vx = dp.dirX * (0.074f + Random.nextFloat() * 0.022f)
                            dp.vy = (Random.nextFloat() - 0.5f) * 0.012f
                        }
                    } else if (dp.jumpTimer < 0f) {
                        // Submerged dark shadow gliding quickly just before breaking the surface
                        dp.jumpTimer += dt * 0.75f
                        dp.xNorm += dp.vx * dt * 0.85f
                        dp.baseYNorm += dp.vy * dt
                        dp.yNorm = dp.baseYNorm
                        if (dp.jumpTimer >= 0f && !dp.exitSplashed) {
                            dp.exitSplashed = true
                            surfaceSplashes.add(AmbientSurfaceSplash(dp.xNorm, dp.baseYNorm, sizeDp = 44f * dp.scale, progress = 0f, speed = 1.15f, rotDeg = Random.nextFloat() * 360f))
                        }
                    } else {
                        // Active ballistic breach! Slight natural hang-time near apex (0.35..0.65)
                        val apexHang = 1f - 0.24f * sin(dp.jumpTimer * PI).toFloat()
                        dp.jumpTimer += dt * 0.62f * apexHang
                        dp.xNorm += dp.vx * dt
                        dp.baseYNorm += dp.vy * dt
                        dp.yNorm = dp.baseYNorm
                        if (dp.jumpTimer >= 0.82f && !dp.entrySplashed) {
                            dp.entrySplashed = true
                            surfaceSplashes.add(AmbientSurfaceSplash(dp.xNorm + dp.dirX * 0.018f, dp.baseYNorm, sizeDp = 50f * dp.scale, progress = 0f, speed = 1.05f, rotDeg = Random.nextFloat() * 360f))
                        }
                        if (dp.jumpTimer >= 1f) {
                            dp.jumpTimer = -1f
                            dp.cooldownSec = 3.2f + Random.nextFloat() * 4.5f
                        }
                    }
                }
                val ssIt = surfaceSplashes.iterator()
                while (ssIt.hasNext()) {
                    val ss = ssIt.next()
                    ss.progress += dt * ss.speed
                    if (ss.progress >= 1f) ssIt.remove()
                }
                if (surfaceSplashes.size > 16) surfaceSplashes.subList(0, surfaceSplashes.size - 16).clear()

                // 3) REALISTIC UNDERWATER MARINE WILDLIFE: Curving wander, island avoidance & natural depth diving/surfacing!
                val islandCenters = arrayOf(0.08f to 0.07f, 0.91f to 0.08f, 0.11f to 0.92f, 0.89f to 0.91f)
                for (m in marineLife) {
                    m.steerTimerSec -= dt
                    if (m.steerTimerSec <= 0f) {
                        m.steerTimerSec = 2.4f + Random.nextFloat() * 3.2f
                        val maxTurn = when (m.species) { 0 -> 0.24f; 1 -> 0.42f; 2 -> 0.56f; else -> 0.36f }
                        m.targetTurnRate = (Random.nextFloat() - 0.5f) * maxTurn * 2f
                        m.targetDepth = 0.18f + Random.nextFloat() * 0.62f
                    }
                    // Soft steering away from edges & all 4 corner islands (never clips through solid rock!)
                    var avoidX = 0f; var avoidY = 0f
                    if (m.xNorm < 0.10f) avoidX += (0.10f - m.xNorm) * 4f
                    if (m.xNorm > 0.90f) avoidX -= (m.xNorm - 0.90f) * 4f
                    if (m.yNorm < 0.09f) avoidY += (0.09f - m.yNorm) * 4f
                    if (m.yNorm > 0.91f) avoidY -= (m.yNorm - 0.91f) * 4f
                    for ((ix, iy) in islandCenters) {
                        val dx = m.xNorm - ix; val dy = m.yNorm - iy
                        val dist = hypot(dx, dy)
                        if (dist < 0.17f && dist > 0.001f) {
                            val push = (0.17f - dist) / 0.17f
                            avoidX += (dx / dist) * push * 2.4f
                            avoidY += (dy / dist) * push * 2.4f
                        }
                    }
                    if (avoidX != 0f || avoidY != 0f) {
                        val wantH = atan2(avoidY.toDouble(), avoidX.toDouble()).toFloat()
                        var diff = (wantH - m.headingRad) % (2f * PI.toFloat())
                        if (diff > PI.toFloat()) diff -= 2f * PI.toFloat()
                        if (diff < -PI.toFloat()) diff += 2f * PI.toFloat()
                        m.targetTurnRate = diff.coerceIn(-0.95f, 0.95f)
                    }
                    m.turnRate += (m.targetTurnRate - m.turnRate) * (dt * 1.8f).coerceAtMost(1f)
                    m.headingRad += m.turnRate * dt
                    m.depth += (m.targetDepth - m.depth) * (dt * 0.45f).coerceAtMost(1f)

                    // Species-authentic propulsion surge (turtle row-and-coast, shark tail bursts, whale steady cruise)
                    val surge = when (m.species) {
                        3 -> 0.65f + 0.55f * max(0f, sin(m.swimAnimPhase * PI.toFloat() * 0.5f))
                        2 -> 0.85f + 0.30f * sin(sim.timeSec * 1.1f + m.phase)
                        else -> 0.92f + 0.12f * sin(sim.timeSec * 0.8f + m.phase)
                    }
                    m.speed = m.baseSpeed * surge
                    val animRate = when (m.species) { 0 -> 2.1f; 1 -> 2.8f; 2 -> 4.6f * surge; else -> 3.0f }
                    m.swimAnimPhase = (m.swimAnimPhase + dt * animRate) % 4f
                    m.xNorm = (m.xNorm + cos(m.headingRad) * m.speed * dt).coerceIn(0.03f, 0.97f)
                    m.yNorm = (m.yNorm + sin(m.headingRad) * m.speed * 0.60f * dt).coerceIn(0.03f, 0.97f)
                }

                // 4) REALISTIC PATROLLING HELICOPTER: Organic waypoint flight, smooth banking & brief recon loiters!
                val heliWaypoints = arrayOf(
                    0.82f to 0.18f, 0.22f to 0.16f, 0.14f to 0.50f,
                    0.24f to 0.84f, 0.78f to 0.83f, 0.88f to 0.50f
                )
                val (wpX, wpY) = heliWaypoints[heliState.wpIndex % heliWaypoints.size]
                val hDx = wpX - heliState.xNorm; val hDy = wpY - heliState.yNorm
                val hDist = hypot(hDx, hDy)
                if (heliState.loiterSec > 0f) {
                    heliState.loiterSec -= dt
                    heliState.speed += (0.012f - heliState.speed) * (dt * 2.5f).coerceAtMost(1f)
                    heliState.headingRad += 0.35f * dt
                    heliState.altitude += (0.86f - heliState.altitude) * (dt * 1.5f).coerceAtMost(1f)
                } else {
                    if (hDist < 0.06f) {
                        heliState.wpIndex = (heliState.wpIndex + 1) % heliWaypoints.size
                        if (heliState.wpIndex % 3 == 0) heliState.loiterSec = 1.6f
                    }
                    val desiredH = atan2((hDy * 1.45f).toDouble(), hDx.toDouble()).toFloat()
                    var hDiff = (desiredH - heliState.headingRad) % (2f * PI.toFloat())
                    if (hDiff > PI.toFloat()) hDiff -= 2f * PI.toFloat()
                    if (hDiff < -PI.toFloat()) hDiff += 2f * PI.toFloat()
                    heliState.headingRad += hDiff.coerceIn(-1.45f, 1.45f) * dt
                    val targetSpd = if (abs(hDiff) > 0.65f) 0.055f else 0.105f
                    heliState.speed += (targetSpd - heliState.speed) * (dt * 2.2f).coerceAtMost(1f)
                    heliState.altitude += (1.06f - heliState.altitude) * (dt * 1.2f).coerceAtMost(1f)
                }
                heliState.xNorm = (heliState.xNorm + cos(heliState.headingRad) * heliState.speed * dt).coerceIn(0.05f, 0.95f)
                heliState.yNorm = (heliState.yNorm + sin(heliState.headingRad) * heliState.speed * 0.62f * dt).coerceIn(0.05f, 0.95f)
                heliState.downwashAccum += dt
                if (heliState.downwashAccum >= (if (heliState.loiterSec > 0f) 0.42f else 0.72f)) {
                    heliState.downwashAccum = 0f
                    surfaceSplashes.add(AmbientSurfaceSplash(heliState.xNorm, heliState.yNorm, sizeDp = 28f, progress = 0.45f, speed = 0.85f, rotDeg = Random.nextFloat() * 360f))
                }

                // 5) WIND-DRIVEN OCEAN WHITECAPS & PARALLAX CLOUD SHADOWS
                for (wc in whitecaps) {
                    wc.life += dt
                    wc.xNorm += wc.driftSpeed * atmosphere.waveAmp * dt
                    wc.yNorm += wc.driftSpeed * 0.62f * atmosphere.waveAmp * dt
                    if (wc.life >= wc.maxLife || wc.xNorm > 1.05f || wc.yNorm > 1.05f) {
                        wc.life = 0f
                        wc.xNorm = Random.nextFloat()
                        wc.yNorm = Random.nextFloat()
                    }
                }
                for (cl in clouds) {
                    cl.xNorm += cl.speedX * dt
                    cl.yNorm += cl.speedY * dt
                    if (cl.xNorm > 1.32f) cl.xNorm = -0.32f
                    if (cl.yNorm > 1.25f) cl.yNorm = -0.25f
                }

                // 6) VOLCANIC ISLAND CALDERA RISING SMOKE WISPS (only on volcanic biomes!)
                if (theater.isVolcanic && Random.nextFloat() < 0.22f && boardW > 50f) {
                    val vSpot = when (Random.nextInt(4)) {
                        0 -> (boardW * 0.08f) to (boardH * 0.07f)
                        1 -> (boardW * 0.91f) to (boardH * 0.08f)
                        2 -> (boardW * 0.11f) to (boardH * 0.92f)
                        else -> (boardW * 0.89f) to (boardH * 0.91f)
                    }
                    smokePuffs.add(
                        SmokePuff3D(
                            x = vSpot.first + (Random.nextFloat() - 0.5f) * 10f,
                            y = vSpot.second + (Random.nextFloat() - 0.5f) * 10f,
                            vx = 18f + Random.nextFloat() * 14f,
                            vy = -(16f + Random.nextFloat() * 14f),
                            sizePx = 18f + Random.nextFloat() * 16f,
                            rotationDeg = Random.nextFloat() * 360f,
                            rotSpeed = (Random.nextFloat() - 0.5f) * 28f,
                            life = 0.78f
                        )
                    )
                }

                // Storm rain & branching fractal lightning
                if (atmosphere == NavalSeaAtmosphere.STORM) {
                    for (rd in rainDrops) {
                        rd.yNorm += rd.speed * dt; rd.xNorm -= rd.speed * 0.26f * dt
                        if (rd.yNorm > 1.05f) { rd.yNorm = -0.05f; rd.xNorm = Random.nextFloat() * 1.25f }
                    }
                    if (sim.lightningFlash > 0f) sim.lightningFlash = (sim.lightningFlash - dt * 3.4f).coerceAtLeast(0f)
                    sim.activeLightning?.let { bolt ->
                        bolt.life -= dt * 3.6f
                        if (bolt.life <= 0f) sim.activeLightning = null
                    }
                    sim.nextLightningSec -= dt
                    if (sim.nextLightningSec <= 0f) {
                        sim.lightningFlash = 1.0f
                        sim.activeLightning = generateFractalLightning(boardW.coerceAtLeast(300f), boardH.coerceAtLeast(300f))
                        sim.nextLightningSec = 4.2f + Random.nextFloat() * 5.2f
                        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_THUNDER, volume = 0.45f)
                    }
                } else {
                    sim.lightningFlash = 0f; sim.activeLightning = null
                }

                // Rising smoke & embers from burning ship cells
                val activeGrid = if (showPlayerBoard) playerHits else enemyFog
                val cellPx = Battleship3DProjection.gridSpan(boardW, boardH) / gridSize.toFloat()
                if (Random.nextFloat() < 0.42f) {
                    for (r in 0 until gridSize) for (c in 0 until gridSize) {
                        if (activeGrid[r][c] == 2 && Random.nextFloat() < 0.16f) {
                            val spPt = Battleship3DProjection.project(c + 0.5f, r + 0.5f, 0.12f, gridSize, boardW, boardH, sim.smoothTilt)
                            smokePuffs.add(
                                SmokePuff3D(
                                    x = spPt.x + (Random.nextFloat() - 0.5f) * 8f,
                                    y = spPt.y - cellPx * 0.20f,
                                    vx = 14f + (Random.nextFloat() - 0.3f) * 18f,
                                    vy = -(36f + Random.nextFloat() * 32f),
                                    sizePx = cellPx * (0.36f + Random.nextFloat() * 0.24f),
                                    rotationDeg = Random.nextFloat() * 360f,
                                    rotSpeed = (Random.nextFloat() - 0.5f) * 35f,
                                    life = 0.90f
                                )
                            )
                            if (Random.nextFloat() < 0.35f) {
                                sparks.add(ArcadeSpark(spPt.x, spPt.y - 6f, (Random.nextFloat() - 0.3f) * 32f, -(65f + Random.nextFloat() * 50f), 0.7f, 2.2f, Color(0xFFFFD54F)))
                            }
                        }
                    }
                }

                // Update Cruise Missiles & Enemy Barrage Shells
                val mIt = missiles.iterator()
                val playerLanded = mutableListOf<Pair<Int, Int>>()
                val playerWasSalvo = missiles.any { !it.isEnemyShell && it.isSalvo }
                val enemyLanded = mutableListOf<Pair<Int, Int>>()
                while (mIt.hasNext()) {
                    val m = mIt.next()
                    m.progress += dt * 3.8f
                    val p = m.progress.coerceIn(0f, 1f)
                    if (Random.nextFloat() < 0.85f) {
                        val mgx = m.startGx + (m.targetGx - m.startGx) * p
                        val mgy = m.startGy + (m.targetGy - m.startGy) * p
                        val mgz = 4f * m.peakZ * p * (1f - p)
                        val pt = Battleship3DProjection.project(mgx, mgy, mgz, gridSize, boardW, boardH, sim.smoothTilt)
                        smokePuffs.add(SmokePuff3D(pt.x, pt.y, (Random.nextFloat() - 0.5f) * 14f, -14f, 14f, Random.nextFloat() * 360f, 22f, life = 0.52f))
                    }
                    if (m.progress >= 1f) {
                        if (m.isEnemyShell) enemyLanded.add(m.targetC to m.targetR)
                        else playerLanded.add(m.targetC to m.targetR)
                        mIt.remove()
                    }
                }
                if (playerLanded.isNotEmpty()) resolvePlayerMissileImpact(playerLanded, fromSpecial = playerWasSalvo)
                if (enemyLanded.isNotEmpty()) resolveEnemyImpacts(enemyLanded)

                // Update Underwater Torpedoes
                val tIt = torpedoes.iterator()
                while (tIt.hasNext()) {
                    val tp = tIt.next()
                    tp.currentGy -= dt * 7.8f
                    val pt = Battleship3DProjection.project(tp.col + 0.5f, tp.currentGy, 0.01f, gridSize, boardW, boardH, sim.smoothTilt)
                    if (Random.nextFloat() < 0.80f) {
                        sparks.add(ArcadeSpark(pt.x + (Random.nextFloat() - 0.5f) * 8f, pt.y, (Random.nextFloat() - 0.5f) * 18f, 20f, 0.55f, 3.2f, Color(0xFFE0F2FE)))
                    }
                    if (tp.currentGy <= tp.stopRow + 0.5f) {
                        tIt.remove()
                        if (tp.hitTarget) {
                            resolvePlayerMissileImpact(listOf(tp.col to tp.stopRow), fromSpecial = true)
                        } else {
                            val colMisses = (0 until gridSize).filter { r -> enemyFog[r][tp.col] == 0 }.map { r -> tp.col to r }
                            if (colMisses.isNotEmpty()) resolvePlayerMissileImpact(colMisses, fromSpecial = true)
                        }
                    }
                }

                // Update Twin Fighter Jets Airstrike
                val jetIt = jetSquadrons.iterator()
                while (jetIt.hasNext()) {
                    val sq = jetIt.next()
                    sq.progress += dt * 1.35f
                    val jetGx = -1.5f + sq.progress * (gridSize + 3.0f)
                    val dropIter = sq.pendingCols.iterator()
                    while (dropIter.hasNext()) {
                        val colToHit = dropIter.next()
                        if (jetGx >= colToHit + 0.5f) {
                            dropIter.remove()
                            val isLastBomb = sq.pendingCols.isEmpty()
                            resolvePlayerMissileImpact(listOf(colToHit to sq.rowIndex), fromSpecial = isLastBomb)
                        }
                    }
                    if (sq.progress >= 1.15f) jetIt.remove()
                }

                // Update Orbital Satellite Scan Beam
                sim.satelliteSweep?.let { sat ->
                    sat.progress += dt * 1.05f
                    if (!sat.revealedDone && sat.progress >= 0.55f) {
                        sat.revealedDone = true
                        val hiddenShipCells = enemyShips.flatMap { it.cells }.filter { (c, r) -> enemyFog[r][c] == 0 }.shuffled().take(2)
                        if (hiddenShipCells.isNotEmpty()) {
                            val nextFog = Array(gridSize) { r -> enemyFog[r].clone() }
                            for ((hc, hr) in hiddenShipCells) {
                                nextFog[hr][hc] = 3
                                callouts.add(CombatCallout3D(hc + 0.5f, hr + 0.5f, if (isEn) "LOCKED!" else "זוהה!", Color(0xFF38BDF8)))
                            }
                            enemyFog = nextFog
                            bannerMsg = if (isEn) "Satellite locked onto ${hiddenShipCells.size} enemy hull targets!" else "הלוויין ננעל על ${hiddenShipCells.size} מטרות אויב!"
                        }
                    }
                    if (sat.progress >= 1.15f) sim.satelliteSweep = null
                }

                val exIt = explosions.iterator(); while (exIt.hasNext()) { val e = exIt.next(); e.progress += dt * 1.48f; if (e.progress >= 1f) exIt.remove() }
                val smIt = smokePuffs.iterator()
                while (smIt.hasNext()) {
                    val sm = smIt.next()
                    sm.x += sm.vx * dt; sm.y += sm.vy * dt
                    sm.sizePx += dt * 24f; sm.rotationDeg += sm.rotSpeed * dt; sm.life -= dt * 0.80f
                    if (sm.life <= 0f) smIt.remove()
                }
                val gIt = geysers.iterator(); while (gIt.hasNext()) { val g = gIt.next(); g.progress += dt * 1.32f; if (g.progress >= 1f) gIt.remove() }
                val soIt = sonarPulses.iterator(); while (soIt.hasNext()) { val so = soIt.next(); so.progress += dt * 1.4f; if (so.progress >= 1f) soIt.remove() }
                val cIt = callouts.iterator(); while (cIt.hasNext()) { val co = cIt.next(); co.progress += dt * 1.15f; if (co.progress >= 1f) cIt.remove() }
                val sIt = sparks.iterator()
                while (sIt.hasNext()) {
                    val p = sIt.next()
                    p.x += p.vx * dt; p.y += p.vy * dt; p.vy += 290f * dt; p.life -= dt * 2.0f
                    if (p.life <= 0f) sIt.remove()
                }
                val rIt = ripples.iterator(); while (rIt.hasNext()) { val r = rIt.next(); r.progress += dt * 2.0f; if (r.progress >= 1f) rIt.remove() }
                frameTick = nowNs
            }
        }
    }

    fun launchSatelliteScan() {
        val now = System.currentTimeMillis()
        if (now - lastWeaponTapMs < 180L) return
        lastWeaponTapMs = now
        if (battleStatus != "PLAYING" || satelliteCharges <= 0 || sim.satelliteSweep != null) return
        satelliteCharges--
        activeWeapon = "CANNON"
        showPlayerBoard = false
        sim.satelliteSweep = SatelliteSweepBeam(progress = 0f)
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SATELLITE, volume = 0.90f)
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        bannerMsg = if (isEn) "ORBITAL SATELLITE SCANNING OCEAN..." else "לוויין צבאי סורק את האוקיינוס..."
    }

    fun toggleWeapon(key: String, promptHe: String, promptEn: String) {
        val now = System.currentTimeMillis()
        if (now - lastWeaponTapMs < 180L) return
        lastWeaponTapMs = now
        val newActive = if (activeWeapon == key) "CANNON" else key
        activeWeapon = newActive
        showPlayerBoard = false
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        bannerMsg = if (newActive == "CANNON") {
            if (isEn) "Standard Naval Cannon ready." else "תותח ימי רגיל מוכן לירי."
        } else {
            if (isEn) promptEn else promptHe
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

        if (battleStatus != "PLAYING" || !playerTurn || missiles.isNotEmpty() || torpedoes.isNotEmpty() || jetSquadrons.isNotEmpty()) return
        targetReticleCell = c to r
        val lockCol = when (activeWeapon) {
            "TORPEDO" -> Color(0xFF38BDF8)
            "JETS" -> Color(0xFFFFAB40)
            "SALVO" -> Color(0xFFFF5286)
            "SONAR" -> Color(0xFF2EE6A6)
            else -> Color(0xFF7DD3FC)
        }
        cellLocks.add(NavalCellLockAnim(c, r, lockCol, 0f))
        sim.cannonRecoilSec = 0.24f

        when (activeWeapon) {
            "SONAR" -> if (sonarCharges > 0) {
                sonarCharges--; activeWeapon = "CANNON"
                sonarPulses.add(SonarPulse3D(c + 0.5f, r + 0.5f, 0f))
                val nextFog = Array(n) { row -> enemyFog[row].clone() }
                var detectedCount = 0
                for (dr in -1..1) for (dc in -1..1) {
                    val nc = c + dc; val nr = r + dr
                    if (nc in 0 until n && nr in 0 until n) {
                        seaFeatures.firstOrNull { !it.triggered && it.col == nc && it.row == nr }?.let { it.revealedBySonar = true }
                        if (nextFog[nr][nc] == 0) {
                            val hasShip = enemyShips.any { s -> s.cells.any { it.first == nc && it.second == nr } }
                            if (hasShip) { nextFog[nr][nc] = 3; detectedCount++ } else nextFog[nr][nc] = 1
                        }
                    }
                }
                enemyFog = nextFog
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_SONAR, volume = 0.90f)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                bannerMsg = if (isEn) "Sonar scan: $detectedCount hull contacts & mines revealed!" else "סונאר פעיל: זוהו $detectedCount מטרות ונחשפו מוקשים!"
                return
            }
            "TORPEDO" -> if (torpedoCharges > 0) {
                torpedoCharges--; activeWeapon = "CANNON"; shotsFired++
                var hitRow = -1
                for (row in (n - 1) downTo 0) {
                    val hasUnhitShip = enemyFog[row][c] != 2 && enemyShips.any { s -> s.cells.any { it.first == c && it.second == row } }
                    if (hasUnhitShip) { hitRow = row; break }
                }
                torpedoes.add(UnderwaterTorpedo(col = c, currentGy = n.toFloat(), stopRow = if (hitRow >= 0) hitRow else 0, hitTarget = (hitRow >= 0)))
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_TORPEDO, volume = 0.88f)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                bannerMsg = if (isEn) "TORPEDO AWAY IN COLUMN ${'A' + c}!" else "טורפדו שוגר בטור ${'A' + c}!"
                return
            }
            "JETS" -> if (airstrikeCharges > 0) {
                val rowUnknowns = (0 until n).filter { col -> enemyFog[r][col] == 0 || enemyFog[r][col] == 3 }.take(4).toMutableList()
                if (rowUnknowns.isEmpty()) return
                airstrikeCharges--; activeWeapon = "CANNON"; shotsFired++
                jetSquadrons.add(FighterJetSquadron3D(rowIndex = r, pendingCols = rowUnknowns, progress = 0f))
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_JET_FLYBY, volume = 0.92f)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                bannerMsg = if (isEn) "FIGHTER JETS INBOUND ON ROW ${r + 1}!" else "מטוסי קרב תוקפים את שורה ${r + 1}!"
                return
            }
            "SALVO" -> if (salvoCharges > 0) {
                val targets = listOf(c to r, (c - 1) to r, (c + 1) to r, c to (r - 1), c to (r + 1))
                    .filter { (tc, tr) -> tc in 0 until n && tr in 0 until n && (enemyFog[tr][tc] == 0 || enemyFog[tr][tc] == 3) }
                if (targets.isEmpty()) return
                salvoCharges--; activeWeapon = "CANNON"; shotsFired++
                ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_CANNON, volume = 0.78f)
                for ((idx, pt) in targets.withIndex()) {
                    missiles.add(IncomingMissile3D(n * (0.22f + idx * 0.14f), n + 1.1f, pt.first + 0.5f, pt.second + 0.5f, pt.first, pt.second, 2.2f, isEnemyShell = false, isSalvo = true))
                }
                return
            }
        }

        if (enemyFog[r][c] == 1 || enemyFog[r][c] == 2) return
        shotsFired++
        ArcadeOfflineSoundBank.play(ctx, ArcadeSoundId.NAVAL_CANNON, volume = 0.72f)
        missiles.add(IncomingMissile3D(n * 0.50f, n + 1.1f, c + 0.5f, r + 0.5f, c, r, 1.75f, isEnemyShell = false, isSalvo = false))
    }

    val accuracyPct = if (shotsFired > 0) ((totalHits.toFloat() / shotsFired.toFloat()) * 100f).roundToInt().coerceIn(0, 100) else 100

    // Full-screen Dialog with explicit safe-drawing & bottom clearance so all 5 weapon buttons stay 100% above the gesture bar!
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(atmosphere.skyTop, atmosphere.skyBot)))
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(bottom = 36.dp)
                .graphicsLayer { translationX = shakeX.value }
        ) {
            // 1. TOP COMMAND HUD BAR
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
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

            // Enemy Sea vs My Fleet Tabs (with Red Alert pulse on My Fleet when hit!)
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val enemyAlive = enemyShips.count { !isShipSunk(it, enemyFog) }
                val playerAlive = playerShips.count { !isShipSunk(it, playerHits) }
                Box(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(if (!showPlayerBoard) Color(0xFF2EE6A6) else Color.White.copy(alpha = 0.08f)).clickable { showPlayerBoard = false }.padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) { Text(if (isEn) "ENEMY SEA ($enemyAlive left)" else "ים האויב ($enemyAlive נותרו)", color = if (!showPlayerBoard) Color(0xFF041016) else Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            when {
                                showPlayerBoard -> Color(0xFF38C6FF)
                                myFleetUnderFire -> Color(0x55FF1744)
                                else -> Color.White.copy(alpha = 0.08f)
                            }
                        )
                        .border(if (myFleetUnderFire && !showPlayerBoard) 1.2.dp else 0.dp, if (myFleetUnderFire && !showPlayerBoard) Color(0xFFFF5252) else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { showPlayerBoard = true; myFleetUnderFire = false }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) { Text(if (isEn) "MY FLEET ($playerAlive intact)" else "הצי שלי ($playerAlive שלמות)", color = if (showPlayerBoard) Color(0xFF041016) else Color.White, fontWeight = FontWeight.Black, fontSize = 12.sp) }
            }

            // Admiral Rank + Telemetry + Fleet Hull Pills
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.Star, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(13.dp))
                    Text("${admiralRankLabel(stage, isEn)} • $battleScore • ${accuracyPct}%${if (hitStreak >= 2) " • ×$hitStreak" else ""}", color = Color(0xFFFFE082), fontSize = 10.sp, fontWeight = FontWeight.Black)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    enemyShips.forEach { ship ->
                        val sunk = isShipSunk(ship, enemyFog)
                        Box(modifier = Modifier.clip(RoundedCornerShape(50)).background(if (sunk) Color(0x66FF1744) else Color.White.copy(alpha = 0.09f)).border(1.dp, if (sunk) Color(0xFFFF5252) else Color(0xFF2EE6A6).copy(alpha = 0.40f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                            Text("${ship.length}", color = if (sunk) Color(0xFFFF8A80) else Color(0xFF2EE6A6), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }

            Text(text = bannerMsg, color = if (enemyAlertBanner) Color(0xFFFF8A80) else Color(0xFF9BF6FF), fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 1.dp))

            // 2. DEDICATED OCEAN BATTLEFIELD FRAME (ZERO OVERLAP WITH BOTTOM BUTTONS!)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(18.dp))
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boardW = it.width.toFloat().coerceAtLeast(1f); boardH = it.height.toFloat().coerceAtLeast(1f) }
                            .pointerInput(gridSize, showPlayerBoard, activeWeapon, playerTurn, battleStatus, cameraAngle) {
                                detectTapGestures { offset ->
                                    val (gx, gy) = Battleship3DProjection.unprojectToGrid(offset.x, offset.y, gridSize, boardW, boardH, sim.smoothTilt)
                                    val c = gx.toInt(); val r = gy.toInt()
                                    if (gx >= 0f && gy >= 0f && c in 0 until gridSize && r in 0 until gridSize) handleSeaTap(c, r)
                                }
                            }
                    ) {
                        @Suppress("UNUSED_VARIABLE") val tick = frameTick
                        val n = gridSize
                        val w = size.width; val h = size.height
                        val tilt = sim.smoothTilt
                        val radarCol = if (showPlayerBoard) Color(0xFF40C4FF) else Color(0xFF2EE6A6)
                        val nc = drawContext.canvas.nativeCanvas
                        val span = Battleship3DProjection.gridSpan(w, h)
                        val cellPx = span / n.toFloat()

                        fun p3(gx: Float, gy: Float, gz: Float = 0f): Offset =
                            Battleship3DProjection.project(gx, gy, gz, n, w, h, tilt)

                        withTransform({
                            val zoom = 1f + sim.camZoomPunch
                            if (zoom > 1.0005f) scale(zoom, zoom, Offset(w * 0.5f, h * 0.50f))
                            if (sim.camShakeX != 0f || sim.camShakeY != 0f) translate(sim.camShakeX, sim.camShakeY)
                        }) {
                        // 1. FULL-BLEED 60 FPS GERSTNER MULTI-DIRECTIONAL LIVING OCEAN + WHITECAPS!
                        if (NavalTextureAtlas.ready) {
                            val texPeriod = NavalTextureAtlas.oceanDeepBmp.width.toFloat().coerceAtLeast(128f)
                            val swellX = 1f + 0.018f * sin(sim.timeSec * 0.85f) * atmosphere.waveAmp
                            val swellY = 1f + 0.016f * cos(sim.timeSec * 0.72f) * atmosphere.waveAmp
                            val baseScale = if (NavalTextureAtlas.usingHdOceanTex) 0.92f else 1.65f
                            oceanMatA.reset()
                            oceanMatA.setScale(baseScale * swellX, baseScale * swellY)
                            oceanMatA.postTranslate(
                                (sim.timeSec * 14.5f + sin(sim.timeSec * 0.55f) * 8f) % texPeriod,
                                (sim.timeSec * 9.2f + cos(sim.timeSec * 0.48f) * 5f) % texPeriod
                            )
                            NavalTextureAtlas.oceanDeepShader.setLocalMatrix(oceanMatA)
                            texPaint.shader = NavalTextureAtlas.oceanDeepShader; texPaint.alpha = 255
                            nc.drawRect(-24f, -24f, w + 24f, h + 24f, texPaint)

                            // Secondary cross-wind caustic sheen drifting at realistic angle
                            oceanMatB.reset()
                            oceanMatB.setScale(1.42f, 1.36f)
                            oceanMatB.postRotate(18f)
                            oceanMatB.postTranslate(
                                (-sim.timeSec * 10.5f + sin(sim.timeSec * 0.9f) * 5f) % 256f,
                                (sim.timeSec * 15.5f) % 256f
                            )
                            NavalTextureAtlas.oceanSheenShader.setLocalMatrix(oceanMatB)
                            texPaint.shader = NavalTextureAtlas.oceanSheenShader
                            val causticPulse = 0.80f + 0.20f * sin(sim.timeSec * 1.4f)
                            texPaint.alpha = ((if (atmosphere == NavalSeaAtmosphere.NIGHT_OPS) 48f else 98f) * causticPulse).roundToInt()
                            nc.drawRect(0f, 0f, w, h, texPaint)
                            texPaint.shader = null; texPaint.alpha = 255
                        } else {
                            drawRect(Brush.verticalGradient(listOf(Color(0xFF0A3D5C), Color(0xFF03192B))))
                        }

                        drawRect(theater.waterTint.copy(alpha = 0.20f))
                        drawRect(atmosphere.oceanOverlay.copy(alpha = atmosphere.oceanOverlayAlpha))
                        drawRect(
                            Brush.radialGradient(
                                0f to Color.Transparent, 0.72f to Color.Transparent, 1f to Color(0xAA010812),
                                center = Offset(w * 0.5f, h * 0.50f), radius = max(w, h) * 0.72f
                            )
                        )

                        // Organic wind-driven sea whitecaps forming & dissolving along the ocean swell
                        for (wc in whitecaps) {
                            val u = (wc.life / wc.maxLife).coerceIn(0f, 1f)
                            val wAlpha = sin(u * PI).toFloat() * (if (atmosphere == NavalSeaAtmosphere.STORM) 0.34f else 0.18f)
                            if (wAlpha > 0.02f) {
                                val wx = wc.xNorm * w; val wy = wc.yNorm * h
                                val ww = wc.widthDp.dp.toPx() * (0.65f + 0.45f * sin(u * PI).toFloat())
                                drawLine(
                                    atmosphere.glintColor.copy(alpha = wAlpha),
                                    Offset(wx - ww * 0.5f, wy - ww * 0.12f),
                                    Offset(wx + ww * 0.5f, wy + ww * 0.14f),
                                    (1.5f * atmosphere.waveAmp).dp.toPx(),
                                    StrokeCap.Round
                                )
                            }
                        }

                        if (theater.isBioluminescent) {
                            for (bio in 0..18) {
                                val bx = ((bio * 0.19f + sin(sim.timeSec * 0.4f + bio) * 0.04f) % 1f) * w
                                val by = ((bio * 0.27f + sim.timeSec * 0.015f) % 1f) * h
                                val ba = 0.20f + 0.30f * sin(sim.timeSec * 3.2f + bio * 1.3f)
                                drawCircle(Color(0xFF00E5FF).copy(alpha = ba), 2.8.dp.toPx(), Offset(bx, by))
                            }
                        }

                        // Helper: 60 FPS Smooth Bilinear Crossfade Renderer for Uniform-Canvas Sprite Sequences
                        fun drawCrossfadedAnim(frames: List<Bitmap>, phase: Float, loop: Boolean, rect: RectF, baseAlpha: Int) {
                            val sz = frames.size
                            if (sz == 0) return
                            if (sz == 1) {
                                spritePaint.alpha = baseAlpha.coerceIn(0, 255)
                                nc.drawBitmap(frames[0], null, rect, spritePaint)
                                return
                            }
                            val clamped = if (loop) ((phase % sz) + sz) % sz else phase.coerceIn(0f, (sz - 1).toFloat())
                            val idxA = kotlin.math.floor(clamped).toInt().coerceIn(0, sz - 1)
                            val idxB = if (loop) (idxA + 1) % sz else (idxA + 1).coerceAtMost(sz - 1)
                            val blend = (clamped - kotlin.math.floor(clamped)).coerceIn(0f, 1f)
                            val aA = ((1f - blend) * baseAlpha).roundToInt().coerceIn(0, 255)
                            val aB = (blend * baseAlpha).roundToInt().coerceIn(0, 255)
                            if (aA > 2) {
                                spritePaint.alpha = aA
                                nc.drawBitmap(frames[idxA], null, rect, spritePaint)
                            }
                            if (aB > 2 && idxB != idxA) {
                                spritePaint.alpha = aB
                                nc.drawBitmap(frames[idxB], null, rect, spritePaint)
                            }
                        }

                        // 2. REALISTIC UNDERWATER MARINE WILDLIFE (Curving Paths + Depth Diving/Surfacing + Subtle Wake!)
                        for (ml in marineLife) {
                            val mx = ml.xNorm * w; val my = ml.yNorm * h
                            val angDeg = (ml.headingRad * 180.0 / PI).toFloat()
                            val frames = if (NavalTextureAtlas.ready) {
                                when (ml.species) {
                                    0 -> NavalTextureAtlas.whaleFrames
                                    1 -> NavalTextureAtlas.mantaFrames
                                    2 -> NavalTextureAtlas.sharkFrames
                                    else -> NavalTextureAtlas.turtleFrames
                                }
                            } else emptyList()
                            if (frames.isNotEmpty()) {
                                val depthScale = 1.08f - ml.depth * 0.22f
                                val depthAlpha = (162f - ml.depth * 96f).roundToInt().coerceIn(58, 165)
                                val boxSz = (when (ml.species) { 0 -> 78.dp.toPx(); 1 -> 58.dp.toPx(); 2 -> 58.dp.toPx(); else -> 42.dp.toPx() }) * ml.scale * depthScale
                                // Faint surface disturbance wake when swimming close to the ocean surface
                                if (ml.depth < 0.42f) {
                                    val surfFactor = (0.42f - ml.depth) / 0.42f
                                    val tailX = mx - cos(ml.headingRad) * boxSz * 0.42f
                                    val tailY = my - sin(ml.headingRad) * boxSz * 0.42f
                                    drawCircle(Color(0xFFBAE6FD).copy(alpha = 0.16f * surfFactor), boxSz * 0.26f, Offset(tailX, tailY), style = Stroke(1.1.dp.toPx()))
                                }
                                nc.save()
                                nc.rotate(angDeg, mx, my)
                                spriteRect.set(mx - boxSz * 0.5f, my - boxSz * 0.5f, mx + boxSz * 0.5f, my + boxSz * 0.5f)
                                drawCrossfadedAnim(frames, ml.swimAnimPhase, loop = true, rect = spriteRect, baseAlpha = depthAlpha)
                                nc.restore()
                            }
                        }

                        // 2A. STATIONARY ORGANIC SURFACE SPLASHES (Fixed at exact Dolphin Exit/Entry & Heli Downwash points!)
                        val ambSplashFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.splashFrames else emptyList()
                        for (ss in surfaceSplashes) {
                            val p = ss.progress.coerceIn(0f, 0.999f)
                            val sx = ss.xNorm * w; val sy = ss.yNorm * h
                            val rad = ss.sizeDp.dp.toPx() * (0.55f + 0.55f * p)
                            if (ambSplashFrames.isNotEmpty()) {
                                nc.save()
                                nc.rotate(ss.rotDeg, sx, sy)
                                spriteRect.set(sx - rad, sy - rad, sx + rad, sy + rad)
                                drawCrossfadedAnim(ambSplashFrames, p * (ambSplashFrames.size - 1), loop = false, rect = spriteRect, baseAlpha = ((1f - p * p) * 195f).roundToInt().coerceIn(0, 220))
                                nc.restore()
                            } else {
                                drawCircle(Color(0xFFBAE6FD).copy(alpha = (1f - p) * 0.35f), rad * 0.7f, Offset(sx, sy), style = Stroke(1.3.dp.toPx()))
                            }
                        }

                        // 2B. REALISTIC BALLISTIC JUMPING DOLPHINS (Submerged Approach + Parabolic Gravity Arc — ZERO fake sliding ovals!)
                        val dFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.dolphinFrames else emptyList()
                        if (dFrames.isNotEmpty()) {
                            for (dp in jumpingDolphins) {
                                if (dp.jumpTimer < -0.35f) continue
                                val dx = dp.xNorm * w
                                val dBox = 64.dp.toPx() * dp.scale
                                if (dp.jumpTimer < 0f) {
                                    // Submerged approach shadow just beneath the surface
                                    val appr = ((dp.jumpTimer + 0.35f) / 0.35f).coerceIn(0f, 1f)
                                    val dy = dp.baseYNorm * h
                                    nc.save()
                                    nc.translate(dx, dy)
                                    if (dp.dirX < 0f) nc.scale(-1f, 1f)
                                    spriteRect.set(-dBox * 0.42f, -dBox * 0.42f, dBox * 0.42f, dBox * 0.42f)
                                    spritePaint.alpha = (appr * 78f).roundToInt().coerceIn(0, 90)
                                    nc.drawBitmap(dFrames[0], null, spriteRect, spritePaint)
                                    nc.restore()
                                } else {
                                    val p = dp.jumpTimer.coerceIn(0f, 0.999f)
                                    // True parabolic gravity arc: 4 * p * (1 - p)
                                    val arc01 = 4f * p * (1f - p)
                                    val arcLift = arc01 * 22.dp.toPx()
                                    val dy = dp.baseYNorm * h - arcLift
                                    val pitchDeg = (0.46f - p) * 18f * dp.dirX
                                    val airScale = 1.0f + arc01 * 0.14f
                                    // Soft water-surface cast shadow beneath airborne dolphin (stays on water plane!)
                                    drawOval(
                                        Color(0x30010A16).copy(alpha = 0.28f * arc01),
                                        Offset(dx - dBox * 0.30f + 6.dp.toPx(), dp.baseYNorm * h - dBox * 0.10f + 6.dp.toPx()),
                                        Size(dBox * 0.60f, dBox * 0.22f)
                                    )
                                    nc.save()
                                    nc.translate(dx, dy)
                                    nc.rotate(pitchDeg)
                                    nc.scale(if (dp.dirX < 0f) -airScale else airScale, airScale)
                                    val alphaNow = (sin(p * PI).toFloat().pow(0.32f) * 252f).roundToInt().coerceIn(40, 255)
                                    spriteRect.set(-dBox * 0.5f, -dBox * 0.5f, dBox * 0.5f, dBox * 0.5f)
                                    drawCrossfadedAnim(dFrames, p * (dFrames.size - 1), loop = false, rect = spriteRect, baseAlpha = alphaNow)
                                    nc.restore()
                                }
                            }
                        }

                        // 3. BIOME-SPECIFIC HD ISLANDS + REALISTIC STAGGERED BREAKING SURF & VOLCANIC MAGMA GLOW!
                        val islandSpots = listOf(
                            Triple(w * 0.08f, h * 0.07f, 24.dp.toPx()),
                            Triple(w * 0.91f, h * 0.08f, 26.dp.toPx()),
                            Triple(w * 0.11f, h * 0.92f, 22.dp.toPx()),
                            Triple(w * 0.89f, h * 0.91f, 26.dp.toPx())
                        )
                        val islBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.islandFor(theater.islandStyle) else null
                        for ((idx, spot) in islandSpots.withIndex()) {
                            val (ix, iy, ir) = spot
                            // Two staggered breaking surf waves washing gently outward and dissolving into foam
                            for (waveIdx in 0..1) {
                                val wPhase = ((sim.timeSec * 0.36f + idx * 0.27f + waveIdx * 0.5f) % 1f)
                                val wAlpha = sin(wPhase * PI).toFloat() * (1f - wPhase * 0.4f) * 0.26f
                                drawCircle(
                                    Color(0xFFE0F2FE).copy(alpha = wAlpha),
                                    ir * (1.02f + wPhase * 0.42f),
                                    Offset(ix, iy),
                                    style = Stroke((2.2f * (1f - wPhase * 0.5f)).dp.toPx())
                                )
                            }
                            // Subtle ocean-swell bob only for floating Arctic icebergs!
                            val iceBobX = if (theater.isArcticIce) cos(sim.timeSec * 0.9f + idx) * 1.6.dp.toPx() else 0f
                            val iceBobY = if (theater.isArcticIce) sin(sim.timeSec * 1.1f + idx) * 1.6.dp.toPx() else 0f
                            val iceRot = if (theater.isArcticIce) sin(sim.timeSec * 0.55f + idx) * 2.2f else 0f
                            if (islBmp != null) {
                                val rad = ir * 1.48f
                                spritePaint.alpha = 248
                                spriteRect.set(ix + iceBobX - rad, iy + iceBobY - rad, ix + iceBobX + rad, iy + iceBobY + rad)
                                nc.save()
                                nc.rotate(idx * 90f + iceRot, ix + iceBobX, iy + iceBobY)
                                nc.drawBitmap(islBmp, null, spriteRect, spritePaint)
                                nc.restore()
                            } else {
                                drawCircle(theater.islandShore.copy(alpha = 0.88f), ir, Offset(ix + iceBobX, iy + iceBobY))
                                drawCircle(theater.islandCore, ir * 0.72f, Offset(ix + iceBobX - 2f, iy + iceBobY - 2f))
                            }
                            if (theater.isVolcanic) {
                                // Realistic breathing volcanic caldera magma glow!
                                val magmaPulse = 0.55f + 0.45f * sin(sim.timeSec * 2.6f + idx * 1.7f)
                                drawCircle(
                                    Brush.radialGradient(
                                        listOf(Color(0xFFFF6D00).copy(alpha = 0.36f * magmaPulse), Color(0xFFFF3D00).copy(alpha = 0.14f * magmaPulse), Color.Transparent),
                                        Offset(ix, iy), ir * 0.95f
                                    ),
                                    ir * 0.95f,
                                    Offset(ix, iy)
                                )
                            } else if (idx == 1 && !theater.isArcticIce) {
                                val beamDeg = (sim.timeSec * 38f) % 360f
                                rotate(degrees = beamDeg, pivot = Offset(ix, iy)) {
                                    val lhBeam = Path().apply { moveTo(ix, iy); lineTo(ix + 115.dp.toPx(), iy - 22.dp.toPx()); lineTo(ix + 115.dp.toPx(), iy + 22.dp.toPx()); close() }
                                    drawPath(lhBeam, Brush.horizontalGradient(listOf(Color(0x48FEF08A), Color.Transparent), ix, ix + 115.dp.toPx()))
                                }
                                drawCircle(Color(0xFFEF4444), 3.6.dp.toPx(), Offset(ix, iy))
                                drawCircle(Color.White, 1.8.dp.toPx(), Offset(ix, iy))
                            }
                        }

                        if (sim.blastLightFlash > 0.02f) {
                            val bCenter = p3(sim.blastLightGx, sim.blastLightGy, 0.01f)
                            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFD54F).copy(alpha = 0.54f * sim.blastLightFlash), Color(0xFFFF5722).copy(alpha = 0.26f * sim.blastLightFlash), Color.Transparent), bCenter, cellPx * 3.0f), cellPx * 3.0f, bCenter)
                        }

                        // 4. Clean Tactical Grid + 60 FPS Radar Sweep + HD Corner Navigation Buoys!
                        val nf = n.toFloat()
                        val cNW = p3(0f, 0f, 0f); val cNE = p3(nf, 0f, 0f)
                        val cSE = p3(nf, nf, 0f); val cSW = p3(0f, nf, 0f)
                        val gridPath = Path().apply { moveTo(cNW.x, cNW.y); lineTo(cNE.x, cNE.y); lineTo(cSE.x, cSE.y); lineTo(cSW.x, cSW.y); close() }
                        drawPath(gridPath, Color(0x16020C18))

                        chartPaint.textSize = (cellPx * 0.27f).coerceIn(13f, 21f)
                        chartPaint.color = atmosphere.glintColor.copy(alpha = 0.80f).toArgb()
                        for (i in 0..n) {
                            val fi = i.toFloat()
                            drawLine(Color.White.copy(alpha = 0.14f), p3(fi, 0f, 0f), p3(fi, nf, 0f), 1.dp.toPx())
                            drawLine(Color.White.copy(alpha = 0.14f), p3(0f, fi, 0f), p3(nf, fi, 0f), 1.dp.toPx())
                            if (i < n) {
                                val colLbl = p3(fi + 0.5f, -0.25f, 0f); val rowLbl = p3(-0.28f, fi + 0.58f, 0f)
                                nc.drawText(('A' + i).toString(), colLbl.x, colLbl.y, chartPaint)
                                nc.drawText((i + 1).toString(), rowLbl.x, rowLbl.y, chartPaint)
                            }
                        }
                        drawPath(gridPath, radarCol.copy(alpha = 0.52f), style = Stroke(1.6.dp.toPx()))

                        if (!showPlayerBoard && battleStatus == "PLAYING") {
                            val gridCenter = p3(nf * 0.5f, nf * 0.5f, 0f)
                            val radarRad = span * 0.52f
                            drawArc(
                                brush = Brush.radialGradient(listOf(Color(0x282EE6A6), Color(0x0A2EE6A6), Color.Transparent), gridCenter, radarRad),
                                startAngle = sim.radarSweepDeg - 42f,
                                sweepAngle = 42f,
                                useCenter = true,
                                topLeft = Offset(gridCenter.x - radarRad, gridCenter.y - radarRad),
                                size = Size(radarRad * 2f, radarRad * 2f)
                            )
                            val sweepRad = (sim.radarSweepDeg * PI / 180.0).toFloat()
                            drawLine(Color(0x552EE6A6), gridCenter, Offset(gridCenter.x + cos(sweepRad) * radarRad, gridCenter.y + sin(sweepRad) * radarRad), 1.4.dp.toPx(), StrokeCap.Round)
                        }

                        for (wk in wakeRings) {
                            val wp = wk.progress.coerceIn(0f, 1f)
                            val wpt = p3(wk.gx, wk.gy, 0f)
                            val wr = cellPx * (0.18f + wp * wk.maxRadCells)
                            drawOval(Color(0xFFE0F2FE).copy(alpha = (1f - wp) * 0.36f), Offset(wpt.x - wr, wpt.y - wr * (1f - tilt * 0.45f)), Size(wr * 2f, wr * 2f * (1f - tilt * 0.45f)), style = Stroke(1.4.dp.toPx()))
                        }
                        for (cl in cellLocks) {
                            val cp = cl.progress.coerceIn(0f, 1f)
                            val lpt = p3(cl.c + 0.5f, cl.r + 0.5f, 0f)
                            val lr = cellPx * (0.68f - cp * 0.34f)
                            drawCircle(cl.color.copy(alpha = (1f - cp) * 0.85f), lr, lpt, style = Stroke(2.dp.toPx()))
                        }

                        // Photorealistic HD Corner Navigation Buoys with coherent Gerstner wave bob, tilt & staggered ripples!
                        val buoyBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.buoySprite else null
                        val buoyCorners = listOf(cNW, cNE, cSE, cSW)
                        for ((bIdx, corner) in buoyCorners.withIndex()) {
                            val bPhase = sim.timeSec * 2.1f + bIdx * 1.45f
                            val bOffX = cos(bPhase) * 1.4.dp.toPx() * atmosphere.waveAmp
                            val bOffY = sin(bPhase * 1.15f) * 1.6.dp.toPx() * atmosphere.waveAmp
                            val bTilt = sin(bPhase + 0.8f) * 9f * atmosphere.waveAmp
                            val bx = corner.x + bOffX; val by = corner.y + bOffY
                            val buoyBlink = 0.35f + 0.65f * max(0f, sin(sim.timeSec * 3.8f + bIdx * 0.9f))
                            val buoyRipple = ((sim.timeSec * 0.68f + bIdx * 0.25f) % 1f)
                            drawCircle(radarCol.copy(alpha = (1f - buoyRipple) * 0.36f), (5f + buoyRipple * 12f).dp.toPx(), Offset(bx, by), style = Stroke(1.1.dp.toPx()))
                            if (buoyBmp != null) {
                                val br = 8.5.dp.toPx()
                                nc.save()
                                nc.rotate(bTilt, bx, by)
                                spritePaint.alpha = 248
                                spriteRect.set(bx - br, by - br, bx + br, by + br)
                                nc.drawBitmap(buoyBmp, null, spriteRect, spritePaint)
                                nc.restore()
                                drawCircle(radarCol.copy(alpha = buoyBlink * 0.72f), 2.5.dp.toPx(), Offset(bx, by))
                            } else {
                                drawCircle(Color(0xFF1E293B), 4.5.dp.toPx(), Offset(bx, by))
                                drawCircle(radarCol.copy(alpha = buoyBlink), 2.6.dp.toPx(), Offset(bx, by))
                            }
                        }

                        // 5. Interactive On-Grid Semi-Cloaked Sea Mines & Supply Drop Crates (Orbital Swell Bob + Gentle Rotation!)
                        if (!showPlayerBoard) {
                            val mineBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.seaMineSprite else null
                            val crateBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.supplyCrateSprite else null
                            for (feat in seaFeatures) {
                                if (feat.triggered || enemyFog[feat.row][feat.col] == 1 || enemyFog[feat.row][feat.col] == 2) continue
                                val fpt = p3(feat.col + 0.5f, feat.row + 0.5f, 0f)
                                val wPh = sim.timeSec * 2.2f + feat.col * 0.9f + feat.row * 1.1f
                                val bobX = cos(wPh) * 1.6.dp.toPx() * atmosphere.waveAmp
                                val bobY = sin(wPh * 1.12f) * 2.0.dp.toPx() * atmosphere.waveAmp
                                val swayDeg = sin(wPh * 0.85f) * 8.5f * atmosphere.waveAmp
                                val fx = fpt.x + bobX; val fy = fpt.y + bobY
                                if (feat.kind == 0) {
                                    // Semi-cloaked underwater mine (faint glint unless scanned by Sonar!)
                                    val mineAlpha = if (feat.revealedBySonar) 248 else (70 + (sin(sim.timeSec * 2.8f + feat.col) * 24f).roundToInt()).coerceIn(46, 102)
                                    val mR = cellPx * 0.28f
                                    if (mineBmp != null) {
                                        nc.save()
                                        nc.rotate(swayDeg + feat.col * 25f, fx, fy)
                                        spritePaint.alpha = mineAlpha
                                        spriteRect.set(fx - mR, fy - mR, fx + mR, fy + mR)
                                        nc.drawBitmap(mineBmp, null, spriteRect, spritePaint)
                                        nc.restore()
                                        if (feat.revealedBySonar) {
                                            drawCircle(Color(0xFFFF1744).copy(alpha = 0.45f + 0.55f * sin(sim.timeSec * 7f + feat.col)), mR * 0.22f, Offset(fx, fy))
                                        }
                                    }
                                } else {
                                    val cw = cellPx * 0.46f
                                    val crateRipple = (sim.timeSec * 0.55f + feat.col * 0.3f) % 1f
                                    drawCircle(Color(0xFFE0F2FE).copy(alpha = (1f - crateRipple) * 0.30f), cw * (0.45f + crateRipple * 0.45f), Offset(fx, fy), style = Stroke(1.dp.toPx()))
                                    drawCircle(Color(0x2EFFD54F), cw * 0.72f, Offset(fx, fy))
                                    if (crateBmp != null) {
                                        val ch = cw * (crateBmp.height.toFloat() / crateBmp.width.toFloat().coerceAtLeast(1f))
                                        nc.save()
                                        nc.rotate(swayDeg * 1.2f + feat.row * 18f, fx, fy)
                                        spritePaint.alpha = 252
                                        spriteRect.set(fx - cw * 0.5f, fy - ch * 0.5f, fx + cw * 0.5f, fy + ch * 0.5f)
                                        nc.drawBitmap(crateBmp, null, spriteRect, spritePaint)
                                        nc.restore()
                                    }
                                }
                            }
                        }

                        // 6. Sonar Wave Domes
                        for (so in sonarPulses) {
                            val p = so.progress.coerceIn(0f, 1f)
                            val sc = p3(so.centerGx, so.centerGy, 0.01f)
                            val sEdge = p3(so.centerGx + 0.3f + p * 2.1f, so.centerGy, 0.01f)
                            val rx = abs(sEdge.x - sc.x).coerceAtLeast(8f); val ry = rx * (1f - tilt * 0.45f)
                            drawOval(Color(0xFF2EE6A6).copy(alpha = (1f - p) * 0.24f), Offset(sc.x - rx, sc.y - ry), Size(rx * 2f, ry * 2f))
                            drawOval(Color(0xFF6EE7B7).copy(alpha = (1f - p) * 0.85f), Offset(sc.x - rx, sc.y - ry), Size(rx * 2f, ry * 2f), style = Stroke(2.4.dp.toPx()))
                        }

                        // 7. INTACT & DEDICATED BATTLE-DAMAGED SUNK WARSHIP MODELS + HD LIFEBOAT & WRECKAGE DEBRIS!
                        val sinkMap = if (showPlayerBoard) playerSinkAnims else enemySinkAnims
                        val shipsToDraw = if (showPlayerBoard) playerShips else enemyShips.filter { isShipSunk(it, enemyFog) || battleStatus != "PLAYING" }
                        val lbBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.lifeboatSprite else null
                        val debBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.debrisSprite else null

                        for (ship in shipsToDraw) {
                            val sunk = isShipSunk(ship, if (showPlayerBoard) playerHits else enemyFog)
                            val sp = if (sunk) (sinkMap[ship.id] ?: 1f).coerceIn(0f, 1f) else 0f

                            val minC = ship.cells.minOf { it.first }.toFloat()
                            val minR = ship.cells.minOf { it.second }.toFloat()
                            val shipCxG = minC + (if (ship.horizontal) ship.length * 0.5f else 0.5f)
                            val shipCyG = minR + (if (ship.horizontal) 0.5f else ship.length * 0.5f)

                            val centerPt = p3(shipCxG, shipCyG, if (sunk) -0.04f * sp else 0f)
                            val rightPt = p3(shipCxG + 1f, shipCyG, 0f)
                            val localCell = abs(rightPt.x - centerPt.x).coerceAtLeast(cellPx * 0.65f)
                            val bob = if (sunk) 0f else sin(sim.timeSec * 2.6f + ship.id * 1.4f) * 1.6.dp.toPx()

                            val drawLen = localCell * ship.length * 0.96f * (1f - sp * 0.04f)
                            val drawWid = localCell * (if (ship.shipClass == WarshipClass.CARRIER) 1.06f else 0.98f) * (1f - sp * 0.06f)
                            val baseAngle = if (ship.horizontal) 0f else 90f
                            val waveRollDeg = if (sunk) (sin(sp * PI).toFloat() * 7f) else (sin(sim.timeSec * 2.1f + ship.id * 1.9f) * 1.45f * atmosphere.waveAmp)

                            // Animated Kelvin V-Wake OR Oil Slick + Photorealistic Rescue Lifeboat + Charred Wreckage Debris!
                            rotate(degrees = baseAngle + waveRollDeg, pivot = Offset(centerPt.x, centerPt.y + bob)) {
                                val xL = centerPt.x - drawLen * 0.5f; val xR = centerPt.x + drawLen * 0.5f; val cyS = centerPt.y + bob
                                if (!sunk) {
                                    val wp = 1f + 0.10f * sin(sim.timeSec * 4.2f + ship.id)
                                    drawOval(Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.44f), Color(0xFFBAE6FD).copy(alpha = 0.18f), Color.Transparent), xR - drawLen * 0.05f, xR + localCell * 0.64f), Offset(xR - drawLen * 0.05f, cyS - drawWid * 0.20f * wp), Size(localCell * 0.68f, drawWid * 0.40f * wp))
                                    drawLine(Color.White.copy(alpha = 0.36f), Offset(xL - 3f, cyS), Offset(xR + localCell * 0.20f, cyS - drawWid * 0.54f * wp), 1.4.dp.toPx(), StrokeCap.Round)
                                    drawLine(Color.White.copy(alpha = 0.36f), Offset(xL - 3f, cyS), Offset(xR + localCell * 0.20f, cyS + drawWid * 0.54f * wp), 1.4.dp.toPx(), StrokeCap.Round)
                                } else {
                                    drawOval(Brush.radialGradient(listOf(Color(0x551E1B4B), Color(0x280F766E), Color.Transparent), Offset(centerPt.x, cyS), drawLen * 0.58f), Offset(centerPt.x - drawLen * 0.58f, cyS - drawWid * 0.72f), Size(drawLen * 1.16f, drawWid * 1.44f))
                                    if (sp < 0.96f) {
                                        val boilA = (1f - sp) * 0.65f
                                        drawOval(Color.White.copy(alpha = boilA), Offset(xL - 6f, cyS - drawWid * 0.46f), Size(drawLen + 12f, drawWid * 0.92f), style = Stroke(2.4.dp.toPx()))
                                    }
                                    val drift = sp * 14.dp.toPx()
                                    val lbPhase = sim.timeSec * 1.9f + ship.id * 2.3f
                                    val lbBobX = cos(lbPhase) * 2.2.dp.toPx() * atmosphere.waveAmp
                                    val lbBobY = sin(lbPhase * 1.18f) * 2.0.dp.toPx() * atmosphere.waveAmp
                                    val lbYaw = sin(lbPhase * 0.72f) * 11f * atmosphere.waveAmp
                                    if (lbBmp != null) {
                                        val lbCx = centerPt.x + lbBobX
                                        val lbCy = cyS + drawWid * 0.46f + drift + lbBobY
                                        val lbW = 18.dp.toPx(); val lbH = lbW * (lbBmp.height.toFloat() / lbBmp.width.toFloat().coerceAtLeast(1f))
                                        val lbRip = (sim.timeSec * 0.52f + ship.id * 0.31f) % 1f
                                        drawOval(Color(0xFFE0F2FE).copy(alpha = (1f - lbRip) * 0.28f), Offset(lbCx - lbW * (0.45f + lbRip * 0.4f), lbCy - lbH * (0.5f + lbRip * 0.4f)), Size(lbW * (0.9f + lbRip * 0.8f), lbH * (1.0f + lbRip * 0.8f)), style = Stroke(0.9.dp.toPx()))
                                        nc.save()
                                        nc.rotate(lbYaw, lbCx, lbCy)
                                        spritePaint.alpha = 242
                                        spriteRect.set(lbCx - lbW * 0.5f, lbCy - lbH * 0.5f, lbCx + lbW * 0.5f, lbCy + lbH * 0.5f)
                                        nc.drawBitmap(lbBmp, null, spriteRect, spritePaint)
                                        nc.restore()
                                    }
                                    if (debBmp != null) {
                                        val debCx = centerPt.x + 12f - lbBobX * 0.85f
                                        val debCy = cyS - drawWid * 0.52f - drift * 0.6f - lbBobY * 0.85f
                                        val dSz = 22.dp.toPx()
                                        nc.save()
                                        nc.rotate(-lbYaw * 1.3f + ship.id * 37f, debCx, debCy)
                                        spritePaint.alpha = 225
                                        spriteRect.set(debCx - dSz * 0.5f, debCy - dSz * 0.5f, debCx + dSz * 0.5f, debCy + dSz * 0.5f)
                                        nc.drawBitmap(debBmp, null, spriteRect, spritePaint)
                                        nc.restore()
                                    }
                                }
                            }

                            // Dedicated Intact OR Battle-Damaged Sunk Warship Sprite!
                            val bmp = NavalTextureAtlas.shipBitmap(ship.shipClass, sunk = sunk)
                            if (bmp != null) {
                                val naturalWid = drawLen * (bmp.height.toFloat() / bmp.width.toFloat().coerceAtLeast(1f))
                                val finalWid = naturalWid.coerceIn(localCell * 0.58f, localCell * 1.18f)
                                nc.save()
                                nc.rotate(baseAngle + waveRollDeg, centerPt.x, centerPt.y + bob)
                                // Only apply multiply tint if falling back to intact sprite; dedicated sunk models stay crystal-clear!
                                shipPaint.colorFilter = if (sunk && !NavalTextureAtlas.hasDedicatedSunkModel(ship.shipClass)) sunkShipFilter else null
                                shipPaint.alpha = if (sunk) (248 - (sp * 22f).roundToInt()).coerceIn(220, 248) else 255
                                spriteRect.set(centerPt.x - drawLen * 0.50f, centerPt.y + bob - finalWid * 0.50f, centerPt.x + drawLen * 0.50f, centerPt.y + bob + finalWid * 0.50f)
                                nc.drawBitmap(bmp, null, spriteRect, shipPaint)
                                shipPaint.colorFilter = null; shipPaint.alpha = 255
                                nc.restore()
                            }

                            if (!sunk) {
                                rotate(degrees = baseAngle, pivot = Offset(centerPt.x, centerPt.y + bob)) {
                                    val xL = centerPt.x - drawLen * 0.5f; val xR = centerPt.x + drawLen * 0.5f; val cyS = centerPt.y + bob
                                    if (ship.shipClass == WarshipClass.CARRIER) {
                                        val radC = Offset(xL + drawLen * 0.64f, cyS + drawWid * 0.22f)
                                        rotate(degrees = (sim.timeSec * 160f) % 360f, pivot = radC) {
                                            drawLine(Color.White, Offset(radC.x - 6.dp.toPx(), radC.y), Offset(radC.x + 6.dp.toPx(), radC.y), 1.8.dp.toPx(), StrokeCap.Round)
                                        }
                                    } else if (ship.shipClass == WarshipClass.DESTROYER) {
                                        val heloC = Offset(xR - drawLen * 0.16f, cyS)
                                        drawCircle(Color(0xFF1E293B), 3.2.dp.toPx(), heloC)
                                        rotate(degrees = (sim.timeSec * 420f) % 360f, pivot = heloC) {
                                            drawLine(Color.White.copy(alpha = 0.85f), Offset(heloC.x - localCell * 0.22f, heloC.y), Offset(heloC.x + localCell * 0.22f, heloC.y), 1.5.dp.toPx(), StrokeCap.Round)
                                        }
                                    }
                                    if (atmosphere == NavalSeaAtmosphere.NIGHT_OPS) {
                                        val sw = sin(sim.timeSec * 1.6f + ship.id * 2f) * localCell * 0.7f
                                        val beam = Path().apply { moveTo(xL + drawLen * 0.35f, cyS); lineTo(xL - localCell * 1.4f, cyS + sw - localCell * 0.5f); lineTo(xL - localCell * 1.4f, cyS + sw + localCell * 0.5f); close() }
                                        drawPath(beam, Brush.radialGradient(listOf(Color(0x66FEF08A), Color.Transparent), Offset(xL + drawLen * 0.35f, cyS), localCell * 2.1f))
                                    }
                                    val navA = if (atmosphere == NavalSeaAtmosphere.NIGHT_OPS) 0.95f else (0.50f + 0.40f * sin(sim.timeSec * 5f + ship.id))
                                    drawCircle(Color(0xFFFF1744).copy(alpha = navA), 2.dp.toPx(), Offset(xL + drawLen * 0.38f, cyS - drawWid * 0.32f))
                                    drawCircle(Color(0xFF00E676).copy(alpha = navA), 2.dp.toPx(), Offset(xL + drawLen * 0.38f, cyS + drawWid * 0.32f))
                                }
                            }
                        }

                        // 8. 6-FRAME VOLUMETRIC FIRE & SMOKE (`vfx_fire_0..5`) + HD MISS RING (`vfx_miss_ring`) + HD SONAR BEACON (`obj_sonar_buoy`)!
                        val activeGrid = if (showPlayerBoard) playerHits else enemyFog
                        val missBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.missRingSprite else null
                        val sonarBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.sonarBuoySprite else null
                        for (r in 0 until n) for (c in 0 until n) {
                            val st = activeGrid[r][c]
                            if (st == 0) continue
                            val cpt = p3(c + 0.5f, r + 0.5f, 0f)
                            when (st) {
                                1 -> {
                                    // Organic rotating ocean foam patch (unique angle + gentle wave drift per cell!)
                                    val mPhase = sim.timeSec * 1.8f + c * 1.9f + r * 2.7f
                                    val mOffX = cos(mPhase) * 1.1.dp.toPx() * atmosphere.waveAmp
                                    val mOffY = sin(mPhase * 0.9f) * 1.1.dp.toPx() * atmosphere.waveAmp
                                    val pulseR = cellPx * (0.33f + 0.032f * sin(mPhase * 1.3f))
                                    val mRot = ((c * 73 + r * 137) % 360) + sin(sim.timeSec * 0.7f + c + r) * 14f
                                    if (missBmp != null) {
                                        nc.save()
                                        nc.rotate(mRot, cpt.x + mOffX, cpt.y + mOffY)
                                        spritePaint.alpha = (132 + (sin(mPhase) * 18f).roundToInt()).coerceIn(108, 155)
                                        spriteRect.set(cpt.x + mOffX - pulseR, cpt.y + mOffY - pulseR, cpt.x + mOffX + pulseR, cpt.y + mOffY + pulseR)
                                        nc.drawBitmap(missBmp, null, spriteRect, spritePaint)
                                        nc.restore()
                                    } else {
                                        drawCircle(Color(0x22BAE6FD), pulseR * 0.7f, Offset(cpt.x + mOffX, cpt.y + mOffY))
                                        drawCircle(Color(0x55E0F2FE), pulseR * 0.7f, Offset(cpt.x + mOffX, cpt.y + mOffY), style = Stroke(1.1.dp.toPx()))
                                    }
                                }
                                2 -> {
                                    // 8-Frame Seamless Looping Organic Flame (60 FPS Crossfaded — Always Bright & Alive!)
                                    val seed = c * 13 + r * 7
                                    val fScale = 0.92f + 0.12f * sin(sim.timeSec * 9.5f + seed)
                                    val sway = sin(sim.timeSec * 6.2f + seed) * cellPx * 0.04f
                                    drawCircle(Brush.radialGradient(listOf(Color(0x82FF6D00), Color(0x30FF1744), Color.Transparent), cpt, cellPx * 0.62f * fScale), cellPx * 0.62f * fScale, cpt)
                                    if (NavalTextureAtlas.ready && NavalTextureAtlas.fireFrames.isNotEmpty()) {
                                        val fRad = cellPx * 0.48f * fScale
                                        nc.save()
                                        nc.rotate(((seed * 47f) + sin(sim.timeSec * 2.5f + seed) * 14f) % 360f, cpt.x + sway, cpt.y)
                                        spriteRect.set(cpt.x + sway - fRad, cpt.y - fRad, cpt.x + sway + fRad, cpt.y + fRad)
                                        drawCrossfadedAnim(NavalTextureAtlas.fireFrames.toList(), sim.timeSec * 12.5f + seed, loop = true, rect = spriteRect, baseAlpha = 248)
                                        nc.restore()
                                    }
                                }
                                3 -> {
                                    val bp = 0.72f + 0.28f * sin(sim.timeSec * 7f)
                                    if (sonarBmp != null) {
                                        val sr = cellPx * 0.40f * bp
                                        spritePaint.alpha = 240
                                        spriteRect.set(cpt.x - sr, cpt.y - sr, cpt.x + sr, cpt.y + sr)
                                        nc.drawBitmap(sonarBmp, null, spriteRect, spritePaint)
                                    } else {
                                        drawCircle(Color(0xFFFACC15).copy(alpha = 0.28f * bp), cellPx * 0.40f, cpt)
                                        drawCircle(Color(0xFFFACC15), cellPx * 0.22f, cpt, style = Stroke(2.dp.toPx()))
                                    }
                                }
                            }
                        }

                        // 9. 8-Frame Sequential Ocean Water Splash & 8-Frame Impact Detonation (60 FPS Crossfaded!)
                        val spFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.splashFrames else emptyList()
                        for (g in geysers) {
                            val p = g.progress.coerceIn(0f, 0.999f)
                            val basePt = p3(g.gx, g.gy, 0.01f)
                            if (spFrames.isNotEmpty()) {
                                val spRad = cellPx * (0.68f + 0.34f * p)
                                spriteRect.set(basePt.x - spRad, basePt.y - spRad, basePt.x + spRad, basePt.y + spRad)
                                drawCrossfadedAnim(spFrames, p * (spFrames.size - 1), loop = false, rect = spriteRect, baseAlpha = ((1f - p * p * 0.55f) * 255f).roundToInt().coerceIn(0, 255))
                            } else if (NavalTextureAtlas.ready) {
                                val baseW = cellPx * (0.45f + 0.36f * p)
                                spritePaint.alpha = ((1f - p * p) * 235f).roundToInt().coerceIn(0, 255)
                                spriteRect.set(basePt.x - baseW, basePt.y - baseW * 0.65f, basePt.x + baseW, basePt.y + baseW * 0.45f)
                                nc.drawBitmap(NavalTextureAtlas.splashPlumeSprite, null, spriteRect, spritePaint)
                            }
                        }
                        val expFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.explosionFrames else emptyList()
                        val expBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.explosionSprite else null
                        for (ex in explosions) {
                            val p = ex.progress.coerceIn(0f, 0.999f)
                            val ePt = p3(ex.gx, ex.gy, ex.gz + p * 0.14f)
                            if (expFrames.isNotEmpty()) {
                                val eRad = cellPx * ex.scale * (0.85f + 0.42f * sin(p * PI * 0.72f).toFloat())
                                val a = ((1f - p * p * 0.45f) * 255f).roundToInt().coerceIn(0, 255)
                                spriteRect.set(ePt.x - eRad, ePt.y - eRad, ePt.x + eRad, ePt.y + eRad)
                                drawCrossfadedAnim(expFrames, p * (expFrames.size - 1), loop = false, rect = spriteRect, baseAlpha = a)
                            } else if (expBmp != null) {
                                val eRad = cellPx * ex.scale * (0.42f + 1.05f * sin(p * PI * 0.65f).toFloat())
                                val a = (1f - p * p).coerceIn(0f, 1f)
                                spritePaint.alpha = (a * 255f).roundToInt().coerceIn(0, 255)
                                spriteRect.set(ePt.x - eRad, ePt.y - eRad, ePt.x + eRad, ePt.y + eRad)
                                nc.drawBitmap(expBmp, null, spriteRect, spritePaint)
                            } else {
                                val eRad = cellPx * ex.scale * (0.42f + 1.05f * sin(p * PI * 0.65f).toFloat())
                                val a = (1f - p * p).coerceIn(0f, 1f)
                                drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = a), Color(0xFFFFEA00).copy(alpha = a * 0.9f), Color(0xFFFF5722).copy(alpha = a * 0.65f), Color.Transparent), ePt, eRad), eRad, ePt)
                            }
                        }

                        // 10. Spinning Tactical Target Lock-On Crosshair
                        targetReticleCell?.let { (tc, tr) ->
                            if (!showPlayerBoard && battleStatus == "PLAYING") {
                                val rPt = p3(tc + 0.5f, tr + 0.5f, 0f)
                                val retCol = when (activeWeapon) {
                                    "TORPEDO" -> Color(0xFF38BDF8)
                                    "JETS" -> Color(0xFFFFAB40)
                                    "SALVO" -> Color(0xFFFF5286)
                                    "SONAR" -> Color(0xFF2EE6A6)
                                    else -> Color(0xFF7DD3FC)
                                }
                                val retR = cellPx * (0.42f + 0.05f * sin(sim.timeSec * 8f))
                                rotate(degrees = (sim.timeSec * 65f) % 360f, pivot = rPt) {
                                    drawCircle(retCol.copy(alpha = 0.65f), retR, rPt, style = Stroke(1.6.dp.toPx()))
                                    for (k in 0..3) {
                                        val a = (k * PI / 2.0).toFloat()
                                        drawLine(retCol, Offset(rPt.x + cos(a) * retR * 0.65f, rPt.y + sin(a) * retR * 0.65f), Offset(rPt.x + cos(a) * retR * 1.18f, rPt.y + sin(a) * retR * 1.18f), 1.8.dp.toPx(), StrokeCap.Round)
                                    }
                                }
                            }
                        }

                        // 11. Underwater Torpedoes (HD `proj_torpedo.png` Model!)
                        val torpBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.projTorpedo else null
                        for (tp in torpedoes) {
                            val tPt = p3(tp.col + 0.5f, tp.currentGy, 0.01f)
                            val tailPt = p3(tp.col + 0.5f, (tp.currentGy + 1.6f).coerceAtMost(n.toFloat()), 0.01f)
                            drawLine(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.85f), Color(0xFF7DD3FC).copy(alpha = 0.35f), Color.Transparent), tPt.y, tailPt.y), tPt, tailPt, 6.dp.toPx(), StrokeCap.Round)
                            if (torpBmp != null) {
                                val tLen = cellPx * 0.72f
                                val tWid = tLen * (torpBmp.height.toFloat() / torpBmp.width.toFloat().coerceAtLeast(1f))
                                nc.save()
                                nc.rotate(-90f, tPt.x, tPt.y)
                                spritePaint.alpha = 255
                                spriteRect.set(tPt.x - tLen * 0.5f, tPt.y - tWid * 0.5f, tPt.x + tLen * 0.5f, tPt.y + tWid * 0.5f)
                                nc.drawBitmap(torpBmp, null, spriteRect, spritePaint)
                                nc.restore()
                            } else {
                                drawRoundRect(Color(0xFFE2E8F0), Offset(tPt.x - 3.dp.toPx(), tPt.y - 8.dp.toPx()), Size(6.dp.toPx(), 16.dp.toPx()), CornerRadius(4f, 4f))
                            }
                        }

                        // 12. Parabolic Cruise Missiles, Salvo Rockets & Enemy Missiles (HD Projectile Models!)
                        for (m in missiles) {
                            val p = m.progress.coerceIn(0f, 1f)
                            val mgx = m.startGx + (m.targetGx - m.startGx) * p
                            val mgy = m.startGy + (m.targetGy - m.startGy) * p
                            val mgz = 4f * m.peakZ * p * (1f - p)
                            val groundPt = p3(mgx, mgy, 0f); val airPt = p3(mgx, mgy, mgz)
                            drawCircle(Color.Black.copy(alpha = 0.34f), 4.5.dp.toPx(), groundPt)
                            val nextP = (p + 0.03f).coerceAtMost(1f)
                            val nextAir = p3(m.startGx + (m.targetGx - m.startGx) * nextP, m.startGy + (m.targetGy - m.startGy) * nextP, 4f * m.peakZ * nextP * (1f - nextP))
                            val angDeg = (atan2((nextAir.y - airPt.y).toDouble(), (nextAir.x - airPt.x).toDouble()) * 180.0 / PI).toFloat()

                            val mBmp = if (NavalTextureAtlas.ready) {
                                when {
                                    m.isEnemyShell -> NavalTextureAtlas.projEnemyMissile
                                    m.isSalvo -> NavalTextureAtlas.projSalvoRocket
                                    else -> NavalTextureAtlas.projCruiseMissile
                                }
                            } else null

                            if (mBmp != null) {
                                val mLen = cellPx * (if (m.isSalvo) 0.90f else 0.84f)
                                val mWid = mLen * (mBmp.height.toFloat() / mBmp.width.toFloat().coerceAtLeast(1f))
                                nc.save()
                                nc.rotate(angDeg, airPt.x, airPt.y)
                                spritePaint.alpha = 255
                                spriteRect.set(airPt.x - mLen * 0.65f, airPt.y - mWid * 0.5f, airPt.x + mLen * 0.35f, airPt.y + mWid * 0.5f)
                                nc.drawBitmap(mBmp, null, spriteRect, spritePaint)
                                nc.restore()
                            } else {
                                rotate(degrees = angDeg, pivot = airPt) {
                                    drawOval(Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFFFF6E40), Color(0xFFFEF08A)), airPt.x - 36.dp.toPx(), airPt.x), Offset(airPt.x - 36.dp.toPx(), airPt.y - 3.5.dp.toPx()), Size(36.dp.toPx(), 7.dp.toPx()))
                                    drawRoundRect(Color(0xFFF8FAFC), Offset(airPt.x - 8.dp.toPx(), airPt.y - 2.5.dp.toPx()), Size(16.dp.toPx(), 5.dp.toPx()), CornerRadius(3f, 3f))
                                }
                            }
                        }

                        // 13. Twin Fighter Jets Airstrike (`vfx_fighter_jet.png` + `proj_aerial_bomb.png`) + Orbital Satellite (`obj_satellite.png`)!
                        val jetBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.fighterJetSprite else null
                        val bombBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.projAerialBomb else null
                        for (sq in jetSquadrons) {
                            val bombJetGx = -1.5f + sq.progress * (n + 3.0f)
                            if (bombBmp != null) {
                                for (colDrop in sq.pendingCols) {
                                    val distAhead = (colDrop + 0.5f) - bombJetGx
                                    if (distAhead in 0.0f..1.4f) {
                                        val bFrac = (1f - distAhead / 1.4f).coerceIn(0f, 1f)
                                        val bPt = p3(colDrop + 0.5f - (1f - bFrac) * 0.45f, sq.rowIndex + 0.5f, (1f - bFrac) * 1.0f)
                                        val bLen = cellPx * 0.46f
                                        val bWid = bLen * (bombBmp.height.toFloat() / bombBmp.width.toFloat().coerceAtLeast(1f))
                                        nc.save()
                                        nc.rotate(45f, bPt.x, bPt.y)
                                        spritePaint.alpha = 250
                                        spriteRect.set(bPt.x - bLen * 0.5f, bPt.y - bWid * 0.5f, bPt.x + bLen * 0.5f, bPt.y + bWid * 0.5f)
                                        nc.drawBitmap(bombBmp, null, spriteRect, spritePaint)
                                        nc.restore()
                                    }
                                }
                            }
                            val jetGx = -1.5f + sq.progress * (n + 3.0f)
                            for (wingOffset in floatArrayOf(-0.36f, 0.36f)) {
                                val jgy = sq.rowIndex + 0.5f + wingOffset
                                val jShadow = p3(jetGx, jgy, 0f); val jAir = p3(jetGx, jgy, 1.1f)
                                val sh = Path().apply { moveTo(jShadow.x + 16.dp.toPx(), jShadow.y); lineTo(jShadow.x - 12.dp.toPx(), jShadow.y - 14.dp.toPx()); lineTo(jShadow.x - 6.dp.toPx(), jShadow.y); lineTo(jShadow.x - 12.dp.toPx(), jShadow.y + 14.dp.toPx()); close() }
                                drawPath(sh, Color.Black.copy(alpha = 0.34f))
                                drawLine(Color.White.copy(alpha = 0.34f), Offset(jAir.x - 14.dp.toPx(), jAir.y - 16.dp.toPx()), Offset(jAir.x - 62.dp.toPx(), jAir.y - 16.dp.toPx()), 1.4.dp.toPx(), StrokeCap.Round)
                                drawLine(Color.White.copy(alpha = 0.34f), Offset(jAir.x - 14.dp.toPx(), jAir.y + 16.dp.toPx()), Offset(jAir.x - 62.dp.toPx(), jAir.y + 16.dp.toPx()), 1.4.dp.toPx(), StrokeCap.Round)
                                if (jetBmp != null) {
                                    val jw = cellPx * 1.18f
                                    val jh = jw * (jetBmp.height.toFloat() / jetBmp.width.toFloat().coerceAtLeast(1f))
                                    spritePaint.alpha = 255
                                    spriteRect.set(jAir.x - jw * 0.55f, jAir.y - jh * 0.50f, jAir.x + jw * 0.45f, jAir.y + jh * 0.50f)
                                    nc.drawBitmap(jetBmp, null, spriteRect, spritePaint)
                                }
                            }
                        }

                        sim.satelliteSweep?.let { sat ->
                            val spProg = sat.progress.coerceIn(0f, 1f)
                            val scanY = cNW.y + (cSW.y - cNW.y) * spProg
                            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x5538BDF8), Color(0xCC7DD3FC), Color.Transparent), scanY - 24.dp.toPx(), scanY + 24.dp.toPx()), Offset(cNW.x, scanY - 24.dp.toPx()), Size(cNE.x - cNW.x, 48.dp.toPx()))
                            drawLine(Color.White, Offset(cNW.x, scanY), Offset(cNE.x, scanY), 2.2.dp.toPx())
                            val satBmp = if (NavalTextureAtlas.ready) NavalTextureAtlas.satelliteSprite else null
                            if (satBmp != null) {
                                val sw = 76.dp.toPx()
                                val sh = sw * (satBmp.height.toFloat() / satBmp.width.toFloat().coerceAtLeast(1f))
                                val sx = w * 0.5f + sin(spProg * PI).toFloat() * 18.dp.toPx()
                                spritePaint.alpha = 248
                                spriteRect.set(sx - sw * 0.5f, scanY - sh * 0.5f, sx + sw * 0.5f, scanY + sh * 0.5f)
                                nc.drawBitmap(satBmp, null, spriteRect, spritePaint)
                            }
                        }

                        // 14. Soft Rising Smoke Clouds, Shockwaves & Gravity Sparks
                        for (rp in ripples) { val p = rp.progress.coerceIn(0f, 1f); drawCircle(rp.color.copy(alpha = (1f - p) * 0.72f), rp.maxRadius * p, Offset(rp.x, rp.y), style = Stroke(2.2.dp.toPx() * (1f - p))) }
                        if (NavalTextureAtlas.ready) {
                            for (sm in smokePuffs) {
                                val lf = sm.life.coerceIn(0f, 1f); val halfS = sm.sizePx * 0.5f
                                spritePaint.alpha = (lf * 140f).roundToInt().coerceIn(0, 255)
                                nc.save(); nc.rotate(sm.rotationDeg, sm.x, sm.y)
                                spriteRect.set(sm.x - halfS, sm.y - halfS, sm.x + halfS, sm.y + halfS)
                                nc.drawBitmap(NavalTextureAtlas.smokeCloudSprite, null, spriteRect, spritePaint)
                                nc.restore()
                            }
                        }
                        for (sp in sparks) { val lf = sp.life.coerceIn(0f, 1f); drawCircle(sp.color.copy(alpha = lf), sp.radius * (0.3f + 0.7f * lf), Offset(sp.x, sp.y)) }

                        // 15. Overhead Living World: Soft Clouds, HD Patrolling Seahawk Helicopter & 6-Frame Animated Seagulls!
                        for (cl in clouds) {
                            val cx = cl.xNorm * w; val cy = cl.yNorm * h; val cr = w * cl.radiusFrac
                            drawOval(Brush.radialGradient(listOf(Color(0x16010812), Color.Transparent), Offset(cx, cy), cr), Offset(cx - cr, cy - cr * 0.55f), Size(cr * 2f, cr * 1.1f))
                        }

                        // Patrolling Recon Seahawk Helicopter (Organic Waypoint Flight + Altitude Shadow + Aviation Strobes!)
                        val hX = heliState.xNorm * w
                        val hY = heliState.yNorm * h
                        val heliHeadRad = heliState.headingRad.toDouble()
                        val heliHeadDeg = (heliHeadRad * 180.0 / PI).toFloat()
                        val hBody = if (NavalTextureAtlas.ready) NavalTextureAtlas.heliBodySprite else null
                        val hRotor = if (NavalTextureAtlas.ready) NavalTextureAtlas.heliRotorSprite else null
                        val hw = 38.dp.toPx() * heliState.altitude
                        val shOffX = 14.dp.toPx() * heliState.altitude
                        val shOffY = 18.dp.toPx() * heliState.altitude
                        // Realistic directional fuselage & rotor cast shadow on ocean surface
                        rotate(degrees = heliHeadDeg, pivot = Offset(hX + shOffX, hY + shOffY)) {
                            drawOval(Color(0x2C010812), Offset(hX + shOffX - hw * 0.44f, hY + shOffY - hw * 0.14f), Size(hw * 0.88f, hw * 0.28f))
                            drawCircle(Color(0x16010812), hw * 0.44f, Offset(hX + shOffX + hw * 0.10f, hY + shOffY))
                        }
                        if (hBody != null) {
                            val hh = hw * (hBody.height.toFloat() / hBody.width.toFloat().coerceAtLeast(1f))
                            nc.save()
                            nc.rotate(heliHeadDeg, hX, hY)
                            spritePaint.alpha = 252
                            spriteRect.set(hX - hw * 0.5f, hY - hh * 0.5f, hX + hw * 0.5f, hY + hh * 0.5f)
                            nc.drawBitmap(hBody, null, spriteRect, spritePaint)
                            nc.restore()
                        }
                        if (hRotor != null) {
                            val hubX = hX + (cos(heliHeadRad) * hw * 0.12).toFloat()
                            val hubY = hY + (sin(heliHeadRad) * hw * 0.12).toFloat()
                            val rr = 19.5.dp.toPx() * heliState.altitude
                            nc.save()
                            nc.rotate((sim.timeSec * 920f) % 360f, hubX, hubY)
                            spritePaint.alpha = 205
                            spriteRect.set(hubX - rr, hubY - rr, hubX + rr, hubY + rr)
                            nc.drawBitmap(hRotor, null, spriteRect, spritePaint)
                            nc.restore()
                        }
                        // Realistic aviation tail strobe & port/starboard wingtip lights
                        val strobeCycle = sim.timeSec % 1.4f
                        val strobeOn = (strobeCycle < 0.08f) || (strobeCycle in 0.16f..0.24f)
                        if (strobeOn) {
                            val tailX = hX - (cos(heliHeadRad) * hw * 0.44).toFloat()
                            val tailY = hY - (sin(heliHeadRad) * hw * 0.44).toFloat()
                            drawCircle(Color(0x88FFFFFF), 4.5.dp.toPx(), Offset(tailX, tailY))
                            drawCircle(Color.White, 1.8.dp.toPx(), Offset(tailX, tailY))
                        }
                        val navGlow = if (atmosphere == NavalSeaAtmosphere.NIGHT_OPS) 0.90f else 0.42f
                        val sideRad = heliHeadRad + PI * 0.5
                        drawCircle(Color(0xFFFF1744).copy(alpha = navGlow), 1.6.dp.toPx(), Offset(hX + (cos(sideRad) * hw * 0.16).toFloat(), hY + (sin(sideRad) * hw * 0.16).toFloat()))
                        drawCircle(Color(0xFF00E676).copy(alpha = navGlow), 1.6.dp.toPx(), Offset(hX - (cos(sideRad) * hw * 0.16).toFloat(), hY - (sin(sideRad) * hw * 0.16).toFloat()))

                        // 8-Frame Uniform-Canvas Coastal Seagulls (Realistic Flap-Burst + Banking Thermal Glides + Altitude Shadows!)
                        val gullFrames = if (NavalTextureAtlas.ready) NavalTextureAtlas.seagullFrames else emptyList()
                        for (bird in seaBirds) {
                            val bx = bird.xNorm * w; val by = bird.yNorm * h
                            val bAngle = (bird.headingRad * 180.0 / PI).toFloat()
                            if (gullFrames.isNotEmpty()) {
                                val gBox = 36.dp.toPx() * bird.scale * bird.altitude
                                val bankSquash = (1f - (abs(bird.turnRate) * 0.24f).coerceAtMost(0.22f))
                                val shX = bx + 12.dp.toPx() * bird.altitude
                                val shY = by + 17.dp.toPx() * bird.altitude
                                // Soft ocean shadow scaled & offset accurately by bird altitude
                                rotate(degrees = bAngle, pivot = Offset(shX, shY)) {
                                    drawOval(Color(0x20010812), Offset(shX - gBox * 0.22f, shY - gBox * 0.34f * bankSquash), Size(gBox * 0.44f, gBox * 0.68f * bankSquash))
                                }
                                nc.save()
                                nc.translate(bx, by)
                                nc.rotate(bAngle)
                                nc.scale(1f, bankSquash)
                                spriteRect.set(-gBox * 0.5f, -gBox * 0.5f, gBox * 0.5f, gBox * 0.5f)
                                drawCrossfadedAnim(gullFrames, bird.wingPhase, loop = true, rect = spriteRect, baseAlpha = 248)
                                nc.restore()
                            }
                        }

                        // 16. Floating Combat Callouts
                        calloutPaint.textSize = 15.sp.toPx()
                        for (co in callouts) {
                            val p = co.progress.coerceIn(0f, 1f)
                            val pt = p3(co.gx, co.gy, 0.25f + p * 0.70f)
                            calloutPaint.color = co.color.copy(alpha = (1f - p).coerceIn(0f, 1f)).toArgb()
                            nc.drawText(co.text, pt.x, pt.y, calloutPaint)
                        }

                        // 17. Storm Rain & Branching Fractal Lightning Bolts
                        if (atmosphere == NavalSeaAtmosphere.STORM) {
                            for (rd in rainDrops) {
                                val rx = rd.xNorm * w; val ry = rd.yNorm * h
                                drawLine(Color(0xFFCBD5E1).copy(alpha = 0.28f), Offset(rx, ry), Offset(rx - rd.lenPx * 0.30f, ry + rd.lenPx), 1.dp.toPx(), StrokeCap.Round)
                            }
                            if (sim.lightningFlash > 0.06f) {
                                drawRect(Color(0xFFE0F2FE).copy(alpha = sim.lightningFlash * 0.22f))
                            }
                            sim.activeLightning?.let { bolt ->
                                val lf = bolt.life.coerceIn(0f, 1f)
                                for (i in bolt.segments.indices) {
                                    val (s0, s1) = bolt.segments[i]
                                    val bw = bolt.widths[i]
                                    drawLine(Color(0xFF38BDF8).copy(alpha = lf * 0.55f), s0, s1, (bw * 2.8f).dp.toPx(), StrokeCap.Round)
                                    drawLine(Color.White.copy(alpha = lf), s0, s1, bw.dp.toPx(), StrokeCap.Round)
                                }
                            }
                        }

                        if (sim.enemyTracerFlash > 0.05f) {
                            drawRect(Brush.verticalGradient(listOf(Color(0x55FF1744).copy(alpha = sim.enemyTracerFlash * 0.38f), Color.Transparent), 0f, h * 0.24f), Offset.Zero, Size(w, h * 0.24f))
                        }
                        } // end 60fps withTransform
                    }
                }

                if (battleStatus != "PLAYING") {
                    Card(modifier = Modifier.align(Alignment.Center).fillMaxWidth(0.84f).border(1.5.dp, Color(0xFF2EE6A6), RoundedCornerShape(24.dp)), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xEE071724))) {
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

            // 3. DEDICATED NON-OVERLAPPING BOTTOM 5-WEAPON TACTICAL ARSENAL DOCK (100% VISIBLE & UNCLIPPED!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xEE051422))
                    .border(1.dp, Color(0xFF38C6FF).copy(alpha = 0.40f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                @Composable
                fun WeaponChip(
                    key: String,
                    label: String,
                    count: Int,
                    accent: Color,
                    icon: androidx.compose.ui.graphics.vector.ImageVector,
                    onClick: () -> Unit
                ) {
                    val armed = (activeWeapon == key)
                    val ready = count > 0 && battleStatus == "PLAYING" && playerTurn
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(
                                when {
                                    armed -> accent
                                    ready -> accent.copy(alpha = 0.20f)
                                    else -> Color.White.copy(alpha = 0.05f)
                                }
                            )
                            .border(
                                width = if (armed) 1.8.dp else 1.dp,
                                color = when {
                                    armed -> Color.White
                                    ready -> accent.copy(alpha = 0.65f)
                                    else -> Color.White.copy(alpha = 0.12f)
                                },
                                shape = RoundedCornerShape(13.dp)
                            )
                            .clickable(enabled = ready) { onClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(icon, null, tint = if (armed) Color(0xFF041016) else if (ready) accent else Color.White.copy(alpha = 0.28f), modifier = Modifier.size(18.dp))
                            Text(
                                text = "$label($count)",
                                color = if (armed) Color(0xFF041016) else if (ready) Color.White else Color.White.copy(alpha = 0.34f),
                                fontSize = 9.8.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1
                            )
                        }
                    }
                }

                WeaponChip("SONAR", if (isEn) "Sonar" else "סונאר", sonarCharges, Color(0xFF2EE6A6), Icons.Rounded.MyLocation) {
                    toggleWeapon("SONAR", "סונאר חמוש — בחר משבצת לסריקת 3×3!", "Sonar armed — tap grid to scan 3×3!")
                }
                WeaponChip("TORPEDO", if (isEn) "Torp" else "טורפדו", torpedoCharges, Color(0xFF38BDF8), Icons.Rounded.Send) {
                    toggleWeapon("TORPEDO", "טורפדו חמוש — בחר טור לשיגור תת-ימי!", "Torpedo armed — tap column to launch!")
                }
                WeaponChip("SALVO", if (isEn) "Salvo" else "מטח", salvoCharges, Color(0xFFFF5286), Icons.Rounded.Bolt) {
                    toggleWeapon("SALVO", "מטח 5 טילים חמוש — בחר מוקד תקיפה!", "5-Missile Salvo armed — tap target center!")
                }
                WeaponChip("JETS", if (isEn) "Jets" else "מטוסים", airstrikeCharges, Color(0xFFFFAB40), Icons.Rounded.AutoAwesome) {
                    toggleWeapon("JETS", "מטוסי קרב חמושים — בחר שורה להפצצה!", "Fighter Jets armed — tap row to bomb!")
                }
                WeaponChip("SATELLITE", if (isEn) "Sat" else "לוויין", satelliteCharges, Color(0xFFC084FC), Icons.Rounded.Public) {
                    launchSatelliteScan()
                }
                if (shotsFired == 0) {
                    Box(
                        modifier = Modifier
                            .size(46.dp, 52.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Color(0xFF38C6FF).copy(alpha = 0.20f))
                            .border(1.dp, Color(0xFF38C6FF).copy(alpha = 0.60f), RoundedCornerShape(13.dp))
                            .clickable { initCampaign(stage, fleetSeedOffset = System.nanoTime()) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Shuffle, null, tint = Color(0xFF7CE8FF), modifier = Modifier.size(19.dp))
                    }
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
    var elapsedWholeSec by remember { mutableIntStateOf(0) }
    var gameStatus by remember { mutableStateOf("PLAYING") }
    var boardVersion by remember { mutableIntStateOf(0) }

    // Non-Compose 60fps animation holder (0 recompositions during continuous 60fps draw!)
    val animSecHolder = remember { FloatArray(2) } // [0]=animSec, [1]=elapsedFloat
    val revealAnim = remember { Array(13) { FloatArray(10) { 1f } } }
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
        minesGenerated = false; flagMode = false; hintsLeft = 1; animSecHolder[1] = 0f; elapsedWholeSec = 0; gameStatus = "PLAYING"
        for (r in 0 until 13) for (c in 0 until 10) revealAnim[r][c] = 1f
        sparks.clear(); ripples.clear(); boardVersion++
    }

    LaunchedEffect(Unit) { startStage(stage) }

    LaunchedEffect(gameStatus, minesGenerated) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) { lastNs = nowNs; return@withFrameNanos }
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.033f)
                lastNs = nowNs
                animSecHolder[0] += dt
                if (gameStatus == "PLAYING" && minesGenerated) {
                    animSecHolder[1] += dt
                    val whole = animSecHolder[1].toInt()
                    if (whole != elapsedWholeSec) elapsedWholeSec = whole
                }
                for (r in 0 until spec.rows) for (c in 0 until spec.cols) {
                    if (revealAnim[r][c] < 1f) revealAnim[r][c] = (revealAnim[r][c] + dt * 4.4f).coerceAtMost(1f)
                }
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
            val score = max(300, 1500 - elapsedWholeSec * 6 + stage * 20)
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
        revealed[startR][startC] = true; revealAnim[startR][startC] = 0f
        var opened = 0
        while (q.isNotEmpty()) {
            val (cx, cy) = q.removeFirst()
            opened++
            if (adjCounts[cy][cx] == 0) {
                for (dr in -1..1) for (dc in -1..1) {
                    val nx = cx + dc; val ny = cy + dr
                    if (nx in 0 until spec.cols && ny in 0 until spec.rows && !revealed[ny][nx] && !flagged[ny][nx] && !mines[ny][nx]) {
                        revealed[ny][nx] = true; revealAnim[ny][nx] = (-0.06f * hypot((nx - startC).toFloat(), (ny - startR).toFloat())).coerceAtLeast(-0.45f); q.add(nx to ny)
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
                Text("${elapsedWholeSec}s • ${spec.cols}×${spec.rows}", color = Color(0xFFBBD6FA), fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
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
                            val animSec = animSecHolder[0]
                            if (isRev || (gameStatus == "LOST" && isMine)) {
                                val rProg = revealAnim[r][c].coerceIn(0f, 1f)
                                val popScale = 0.62f + 0.38f * rProg + sin(rProg * PI).toFloat() * 0.08f
                                val ds = s * popScale
                                val dx = x + (s - ds) * 0.5f; val dy = y + (s - ds) * 0.5f
                                drawRoundRect(if (isMine) Color(0xFF3D0C18) else Color(0xFF0B1124), Offset(dx, dy), Size(ds, ds), rad)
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
                                    val flutter = sin(animSec * 7.5f + c + r) * s * 0.05f
                                    val flagP = Path().apply { moveTo(cx - s * 0.10f, cy - s * 0.24f); lineTo(cx + s * 0.24f, cy - s * 0.10f + flutter); lineTo(cx - s * 0.10f, cy + s * 0.04f); close() }
                                    drawPath(flagP, Color(0xFFFFD54F))
                                }
                            }
                        }
                        // 60 FPS Sweeping Quantum Scanner Beam across grid
                        val scanFrac = (animSecHolder[0] * 0.32f) % 1f
                        val scanY = oy + scanFrac * (cell * spec.rows)
                        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, biome.wallHighlight.copy(alpha = 0.42f), Color.Transparent), ox, ox + cell * spec.cols), Offset(ox, scanY), Offset(ox + cell * spec.cols, scanY), 2.2.dp.toPx())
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
                        val col = when (cap.kind) { 0 -> Color(0xFF38C6FF); 1 -> Color(0xFF2EE6A6); else -> Color(0xFFFF6E40) }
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
