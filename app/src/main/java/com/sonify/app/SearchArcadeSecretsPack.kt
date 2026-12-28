@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh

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
    CHESS,
    CHECKERS,
    CONNECT4,
    BACKGAMMON,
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
        "שחמט", "שח", "שחמט 3d", "שחמט תלת מימד", "שחמט תלת-מימד", "chess", "3d chess", "chess 3d" -> SearchSecretTarget.CHESS
        "דמקה", "דמקה 3d", "דמקה תלת מימד", "דמקה תלת-מימד", "checkers", "3d checkers", "checkers 3d", "draughts" -> SearchSecretTarget.CHECKERS
        "4 בשורה", "ארבע בשורה", "ארבעה בשורה", "4 בשורה 3d", "ארבע בשורה 3d", "connect 4", "connect4", "connect four", "four in a row", "4 in a row" -> SearchSecretTarget.CONNECT4
        "שש בש", "שש-בש", "ששבש", "שש בש 3d", "שש-בש 3d", "שש בש תלת מימד", "שש-בש תלת מימד", "שש בש תלת-מימד", "backgammon", "3d backgammon", "backgammon 3d", "shesh besh", "sheshbesh" -> SearchSecretTarget.BACKGAMMON
        "מטריקס", "matrix", "קוד סודי" -> SearchSecretTarget.SECRET_MATRIX
        "כוח משיכה", "אפס כבידה", "גלגול", "עשה גלגול", "do a barrel roll", "barrel roll", "gravity" -> SearchSecretTarget.SECRET_GRAVITY
        else -> null
    }
}

// =====================================================================
// PERSISTENT STRICT STAGE PROGRESSION & HIGH SCORE STORE
// =====================================================================

internal object ArcadeProgressStore {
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

internal enum class ArcadeSoundId(val rawName: String) {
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

internal object ArcadeOfflineSoundBank {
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

internal data class ArcadeBiomePalette(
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
    ArcadeBiomePalette("אבן אמרלד", "Emerald Sanctum", omniBeatGlassSafeColor(Color(0xFF071A15)), Color(0xFF030B08), omniBeatGlassSafeColor(Color(0xFF165645)), omniBeatGlassSafeColor(Color(0xFF69F0AE)), omniBeatGlassSafeColor(Color(0xFF08261E)), omniBeatGlassSafeColor(Color(0xFF2EE6A6))),
    ArcadeBiomePalette("ארמון זהב", "Gilded Citadel", Color(0xFF1D1508), Color(0xFF0A0703), Color(0xFF6E5019), Color(0xFFFFE082), Color(0xFF2E1F07), Color(0xFFFFD54F)),
    ArcadeBiomePalette("קריסטל אמטיסט", "Amethyst Keep", Color(0xFF150A24), Color(0xFF07030F), Color(0xFF4B2378), Color(0xFFD1A4FF), Color(0xFF1F0C38), Color(0xFFC084FC)),
    ArcadeBiomePalette("קרחון ארקטי", "Arctic Glacier", Color(0xFF071926), Color(0xFF030A12), Color(0xFF1A5870), Color(0xFF84FFFF), Color(0xFF0B2736), Color(0xFF40C4FF)),
    ArcadeBiomePalette("ארגמן מלכותי", "Royal Crimson", Color(0xFF210716), Color(0xFF0A0207), Color(0xFF701B46), Color(0xFFFF80AB), Color(0xFF30091E), Color(0xFFFF52B5)),
    ArcadeBiomePalette("אבן נחושת", "Bronze Foundry", Color(0xFF1F1209), Color(0xFF0B0603), Color(0xFF6B3E20), Color(0xFFFFCC80), Color(0xFF2E180B), Color(0xFFFFAB40)),
    ArcadeBiomePalette("מצולת ים", "Abyssal Steel", Color(0xFF051524), Color(0xFF020810), Color(0xFF1E4466), Color(0xFF80D8FF), Color(0xFF0A1E33), Color(0xFF00E5FF)),
    ArcadeBiomePalette("פלדה ופלטינה", "Titanium Core", Color(0xFF101521), Color(0xFF05070D), Color(0xFF37475A), Color(0xFFCFD8DC), Color(0xFF17202B), omniBeatGlassSafeColor(Color(0xFF69F0AE)))
)

internal fun biomeForStage(stage: Int): ArcadeBiomePalette =
    ARCADE_BIOMES[((stage - 1).coerceAtLeast(0) / 3) % ARCADE_BIOMES.size]

internal class ArcadeSpark(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    var radius: Float,
    val color: Color,
    val isSmoke: Boolean = false
)

internal class ArcadeRipple(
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
internal fun LockedStagePill(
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
            accent = omniBeatGlassSafeColor(Color(0xFF2EE6A6)),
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
        SearchSecretTarget.CHESS -> ArcadeHeroLaunchCard(
            title = state.strings.t("שחמט תלת-ממד 3D", "3D Royal Chess"),
            subtitle = state.strings.t("כלי שיש תלת-ממדיים, לוח פרספקטיבה אמיתי, בינה מלאכותית או 2 שחקנים!", "Sculpted 3D marble pieces, tabletop perspective board, smart AI & 2-Player!"),
            badgeText = state.strings.t("שחמט 3D", "3D CHESS"),
            accent = Color(0xFFE5BE72),
            secondary = Color(0xFF8B5CF6),
            previewKind = SearchSecretTarget.CHESS,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.CHESS }
        )
        SearchSecretTarget.CHECKERS -> ArcadeHeroLaunchCard(
            title = state.strings.t("דמקה תלת-ממד 3D", "3D Royal Checkers"),
            subtitle = state.strings.t("כלי שיש תלת-ממדיים עם הכתרת מלכה, לוח פרספקטיבה אמיתי, בינה מלאכותית או 2 שחקנים!", "Sculpted 3D marble checkers with crowned kings, tabletop perspective board, smart AI & 2-Player!"),
            badgeText = state.strings.t("דמקה 3D", "3D CHECKERS"),
            accent = Color(0xFFE5BE72),
            secondary = Color(0xFFD97706),
            previewKind = SearchSecretTarget.CHECKERS,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.CHECKERS }
        )
        SearchSecretTarget.CONNECT4 -> ArcadeHeroLaunchCard(
            title = state.strings.t("4 בשורה תלת-ממד 3D", "3D Connect Four"),
            subtitle = state.strings.t("לוח כחול תלת-ממדי עם דיסקיות אדומות וצהובות שנופלות פנימה בפיזיקה אמיתית, בינה מלאכותית או 2 שחקנים!", "3D royal-blue board with glossy red & yellow discs, gravity bounce physics, smart AI & 2-Player!"),
            badgeText = state.strings.t("4 בשורה 3D", "3D CONNECT 4"),
            accent = Color(0xFF3B82F6),
            secondary = Color(0xFFFFD54F),
            previewKind = SearchSecretTarget.CONNECT4,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.CONNECT4 }
        )
        SearchSecretTarget.BACKGAMMON -> ArcadeHeroLaunchCard(
            title = state.strings.t("שש-בש תלת-ממד 3D", "3D Royal Backgammon"),
            subtitle = state.strings.t("לוח עץ וזהב תלת-ממדי עם אנימציית זריקת קוביות בספרייטים, כלי שיש, חוקי מארס, בינה מלאכותית או 2 שחקנים!", "3D walnut & marble backgammon with tumbling 3D sprite dice physics, Mars rules, smart AI & 2-Player!"),
            badgeText = state.strings.t("שש-בש 3D", "3D BACKGAMMON"),
            accent = Color(0xFFE5BE72),
            secondary = Color(0xFFB45309),
            previewKind = SearchSecretTarget.BACKGAMMON,
            isEn = state.strings.isEn,
            modifier = modifier,
            onPlay = { activeLaunch = SearchSecretTarget.BACKGAMMON }
        )
        SearchSecretTarget.SECRET_MATRIX -> ArcadeHeroLaunchCard(
            title = state.strings.t("סוד המטריקס • גשם קוד אינטראקטיבי", "Matrix Secret • Interactive Code Rain"),
            subtitle = state.strings.t("גילית קוד סודי! גע במסך כדי לעקם ולפוצץ גלי קוד ירוקים בזמן אמת.", "Secret unlocked! Touch & drag to bend and shatter live digital code rain."),
            badgeText = state.strings.t("סוד נסתר ★", "SECRET ★"),
            accent = omniBeatGlassSafeColor(Color(0xFF00E676)),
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
        SearchSecretTarget.CHESS -> Chess3DGameDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
        SearchSecretTarget.CHECKERS -> Checkers3DGameDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
        SearchSecretTarget.CONNECT4 -> Connect43DGameDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
        SearchSecretTarget.BACKGAMMON -> Backgammon3DGameDialog(isEn = state.strings.isEn, onDismiss = { activeLaunch = null })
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
                    val ctxCard = LocalContext.current
                    var chessPreviewSprite by remember(previewKind) { mutableStateOf<ChessSpriteSlice?>(null) }
                    var checkersPreviewSprite by remember(previewKind) { mutableStateOf<CheckersSpriteSlice?>(null) }
                    var connect4PreviewAtlas by remember(previewKind) { mutableStateOf<Connect43DSpriteAtlas?>(null) }
                    var backgammonPreviewAtlas by remember(previewKind) { mutableStateOf<Backgammon3DSpriteAtlas?>(null) }
                    LaunchedEffect(previewKind) {
                        if (previewKind == SearchSecretTarget.CHESS) {
                            val atlas = withContext(Dispatchers.IO) { Chess3DSpriteAtlas.load(ctxCard) }
                            chessPreviewSprite = atlas.get(ChessPieceType.KNIGHT, isWhite = true)
                                ?: atlas.get(ChessPieceType.KING, isWhite = true)
                        } else if (previewKind == SearchSecretTarget.CHECKERS) {
                            val atlas = withContext(Dispatchers.IO) { Checkers3DSpriteAtlas.load(ctxCard) }
                            checkersPreviewSprite = atlas.get(CheckersPieceType.KING, isWhite = true)
                                ?: atlas.get(CheckersPieceType.MAN, isWhite = true)
                        } else if (previewKind == SearchSecretTarget.CONNECT4) {
                            connect4PreviewAtlas = withContext(Dispatchers.IO) { Connect43DSpriteAtlas.load(ctxCard) }
                        } else if (previewKind == SearchSecretTarget.BACKGAMMON) {
                            backgammonPreviewAtlas = withContext(Dispatchers.IO) { Backgammon3DSpriteAtlas.load(ctxCard) }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                when (previewKind) {
                                    SearchSecretTarget.CHESS, SearchSecretTarget.CHECKERS, SearchSecretTarget.BACKGAMMON -> Color(0xFF1A1410)
                                    SearchSecretTarget.CONNECT4 -> Color(0xFF0E2A6E)
                                    else -> Color(0xFF070B18)
                                }
                            )
                            .border(1.5.dp, Brush.linearGradient(listOf(accent, secondary)), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val cSprite = chessPreviewSprite
                        val ckSprite = checkersPreviewSprite
                        val c4Atlas = connect4PreviewAtlas
                        val bgAtlas = backgammonPreviewAtlas
                        if (previewKind == SearchSecretTarget.CHESS && cSprite != null) {
                            Image(
                                bitmap = cSprite.bitmap,
                                contentDescription = "3D Chess",
                                modifier = Modifier.fillMaxSize().padding(5.dp),
                                contentScale = ContentScale.Fit
                            )
                        } else if (previewKind == SearchSecretTarget.CHECKERS && ckSprite != null) {
                            Image(
                                bitmap = ckSprite.bitmap,
                                contentDescription = "3D Checkers",
                                modifier = Modifier.fillMaxSize().padding(5.dp),
                                contentScale = ContentScale.Fit
                            )
                        } else if (previewKind == SearchSecretTarget.CONNECT4 && c4Atlas != null && c4Atlas.hasDiscSprites) {
                            Box(modifier = Modifier.fillMaxSize().padding(6.dp)) {
                                c4Atlas.yellowDisc?.let {
                                    Image(
                                        bitmap = it.bitmap,
                                        contentDescription = "Yellow Disc",
                                        modifier = Modifier.size(34.dp).align(Alignment.TopEnd),
                                        contentScale = ContentScale.Fit
                                    )
                                }
                                c4Atlas.redDisc?.let {
                                    Image(
                                        bitmap = it.bitmap,
                                        contentDescription = "Red Disc",
                                        modifier = Modifier.size(36.dp).align(Alignment.BottomStart),
                                        contentScale = ContentScale.Fit
                                    )
                                }
                            }
                        } else if (previewKind == SearchSecretTarget.BACKGAMMON && bgAtlas != null && bgAtlas.hasDiceSprites) {
                            Box(modifier = Modifier.fillMaxSize().padding(5.dp)) {
                                Image(
                                    bitmap = bgAtlas.diceFaces[5].bitmap,
                                    contentDescription = "Die 6",
                                    modifier = Modifier.size(32.dp).align(Alignment.TopEnd),
                                    contentScale = ContentScale.Fit
                                )
                                Image(
                                    bitmap = bgAtlas.diceFaces[4].bitmap,
                                    contentDescription = "Die 5",
                                    modifier = Modifier.size(34.dp).align(Alignment.BottomStart),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        } else Canvas(modifier = Modifier.fillMaxSize().padding(7.dp)) {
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
                                    val colors = listOf(Color(0xFFFF5286), Color(0xFFFFD54F), omniBeatGlassSafeColor(Color(0xFF2EE6A6)))
                                    for (r in 0..2) for (c in 0..2) {
                                        drawRoundRect(colors[r], Offset(c * (w / 3f) + 2f, r * (h * 0.18f) + 2f), Size(w / 3f - 4f, h * 0.14f), CornerRadius(3f, 3f))
                                    }
                                    drawCircle(Color.White, 3.5.dp.toPx(), Offset(w * (0.35f + 0.30f * pulse), h * 0.68f))
                                    drawRoundRect(Color(0xFF38C6FF), Offset(w * 0.22f, h * 0.84f), Size(w * 0.56f, h * 0.12f), CornerRadius(6f, 6f))
                                }
                                SearchSecretTarget.CHESS -> {
                                    val sq = w / 4f
                                    for (r in 0..3) for (c in 0..3) {
                                        val light = (r + c) % 2 == 0
                                        drawRect(if (light) Color(0xFFE7D3B1) else Color(0xFF6B442A), Offset(c * sq, r * sq), Size(sq, sq))
                                    }
                                    drawCircle(Color(0xFF1A140E).copy(alpha = 0.55f), w * 0.26f, Offset(w * 0.52f, h * 0.68f))
                                    drawCircle(
                                        Brush.radialGradient(listOf(Color(0xFFFFF8E7), Color(0xFFD9B263)), Offset(w * 0.44f, h * 0.38f), w * 0.34f),
                                        w * 0.24f,
                                        Offset(w * 0.50f, h * 0.46f)
                                    )
                                }
                                SearchSecretTarget.CHECKERS -> {
                                    val sq = w / 4f
                                    for (r in 0..3) for (c in 0..3) {
                                        val light = (r + c) % 2 == 0
                                        drawRect(if (light) Color(0xFFE7D3B1) else Color(0xFF6B442A), Offset(c * sq, r * sq), Size(sq, sq))
                                    }
                                    drawOval(Color(0xFFD4AF37), Offset(w * 0.16f, h * 0.34f), Size(w * 0.68f, h * 0.44f))
                                    drawOval(
                                        Brush.radialGradient(listOf(Color(0xFFFFFDF8), Color(0xFFD8CCB4)), Offset(w * 0.44f, h * 0.44f), w * 0.38f),
                                        Offset(w * 0.18f, h * 0.26f),
                                        Size(w * 0.64f, h * 0.38f)
                                    )
                                }
                                SearchSecretTarget.CONNECT4 -> {
                                    drawRoundRect(
                                        Brush.verticalGradient(listOf(Color(0xFF2B6EF2), Color(0xFF103794))),
                                        Offset.Zero,
                                        Size(w, h),
                                        CornerRadius(8f, 8f)
                                    )
                                    val r = w * 0.18f
                                    drawCircle(Color(0xFFFF4242), r, Offset(w * 0.30f, h * 0.70f))
                                    drawCircle(Color(0xFFFFD54F), r, Offset(w * 0.70f, h * 0.70f))
                                    drawCircle(Color(0xFFFFD54F), r, Offset(w * 0.30f, h * 0.30f))
                                    drawCircle(Color(0xFFFF4242), r, Offset(w * 0.70f, h * 0.30f))
                                }
                                SearchSecretTarget.BACKGAMMON -> {
                                    drawRoundRect(
                                        Brush.verticalGradient(listOf(Color(0xFF5C341A), Color(0xFF2B1609))),
                                        Offset.Zero,
                                        Size(w, h),
                                        CornerRadius(8f, 8f)
                                    )
                                    drawRoundRect(Color(0xFFF6EFE0), Offset(w * 0.12f, h * 0.42f), Size(w * 0.38f, h * 0.38f), CornerRadius(5f, 5f))
                                    drawRoundRect(Color(0xFFF6EFE0), Offset(w * 0.50f, h * 0.16f), Size(w * 0.38f, h * 0.38f), CornerRadius(5f, 5f))
                                    drawCircle(Color(0xFFB71C1C), w * 0.06f, Offset(w * 0.31f, h * 0.61f))
                                    drawCircle(Color(0xFF181A22), w * 0.05f, Offset(w * 0.61f, h * 0.27f))
                                    drawCircle(Color(0xFF181A22), w * 0.05f, Offset(w * 0.77f, h * 0.43f))
                                }
                                else -> {
                                    for (col in 0..4) {
                                        val x = (col + 0.5f) * (w / 5f)
                                        val yStart = ((pulse + col * 0.23f) % 1f) * h * 0.4f
                                        drawLine(Brush.verticalGradient(listOf(Color.Transparent, omniBeatGlassGradientStop(Color(0xFF00E676), isEnd = false), Color.White)), Offset(x, yStart), Offset(x, (yStart + h * 0.58f).coerceAtMost(h)), 2.5.dp.toPx(), StrokeCap.Round)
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
