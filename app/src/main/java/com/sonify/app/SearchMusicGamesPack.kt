@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

// =====================================================================
// MAGIC TILES PRO — REAL-TIME STREAMING POLYPHONIC SYNTH + SONG BEATMAP
// (APPEARS ONLY ON 2 EXACT SEARCH QUERIES: "תווי השיר" OR "magic tiles")
// =====================================================================

fun isMusicGamesSearchQuery(rawQuery: String): Boolean {
    val q = rawQuery.trim().lowercase().replace(Regex("\\s+"), " ")
    return q == "תווי השיר" || q == "magic tiles"
}

private enum class TilesSpeedMode(
    val labelHe: String,
    val labelEn: String,
    val approachWindowMs: Float,
    val densityFactor: Float
) {
    NORMAL("רגיל", "Normal", 1580f, 1.00f),
    FAST("מהיר", "Fast", 1220f, 1.28f),
    INSANE("מטורף", "Insane", 940f, 1.58f);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

private enum class TilesSynthInstrument(
    val labelHe: String,
    val labelEn: String,
    val accentColor: Color
) {
    GRAND_PIANO("פסנתר כנף", "Grand Piano", Color(0xFF38C6FF)),
    NEON_LEAD("סינת׳ ניאון", "Neon Synth", Color(0xFFFF52B5)),
    CRYSTAL_HARP("נבל קריסטל", "Crystal Harp", Color(0xFF2EE6A6)),
    LOFI_KEYS("קלידי Lo-Fi", "Lo-Fi Keys", Color(0xFFFFD54F));

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

private enum class SynthMixLevel(
    val labelHe: String,
    val labelEn: String,
    val gainScale: Float
) {
    LEAD("מוביל", "Lead", 1.38f),
    BALANCED("מאוזן", "Balanced", 0.92f),
    SUBTLE("עדין", "Subtle", 0.52f),
    OFF("מושתק", "Muted", 0f);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): SynthMixLevel = entries[(ordinal + 1) % entries.size]
}

private enum class TilesGamePhase { READY, PLAYING, PAUSED, GAME_OVER }

private enum class TileKind { NORMAL, LONG_HOLD, GOLDEN }

private data class SongVocalLine(
    val timeMs: Long,
    val text: String,
    val isChorusHook: Boolean
)

private data class SongRhythmProfile(
    val trackId: String,
    val bpm: Float,
    val hasStudioBpm: Boolean,
    val vocalLines: List<SongVocalLine>,
    val rootMidi: Int,
    val isMinorScale: Boolean,
    val progressionIndex: Int,
    val syncLabelHe: String,
    val syncLabelEn: String
) {
    fun syncLabel(isEn: Boolean): String = if (isEn) syncLabelEn else syncLabelHe
}

private class SyncedBeatTile(
    val id: Long,
    val lane: Int,              // 0..3
    val hitTimeMs: Long,        // Exact song millisecond when tile hits laser line
    val durationMs: Long,       // > 0 for LONG_HOLD tiles
    val kind: TileKind,
    val melodyFreqHz: Double,   // Expressive melody pitch following song's chord progression
    val harmonyFreqHz: Double,  // Optional chord companion pitch (> 0 on downbeats/hooks)
    val lyricSnippet: String = "",
    var isHit: Boolean = false,
    var isHolding: Boolean = false,
    var holdProgress: Float = 0f,
    var hitFade: Float = 1f,
    var missed: Boolean = false
)

private class TileSparkParticle(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    var life: Float,
    var radius: Float,
    val color: Color
)

private class TileShockwaveRing(
    val x: Float,
    val y: Float,
    var progress: Float,
    val color: Color
)

private class WarpStar(
    var xNorm: Float,
    var yNorm: Float,
    var depth: Float, // 0.3..1.0 (closer = faster + brighter)
    val tintIdx: Int
)

private data class TileJudgementPopup(
    val id: Long,
    val text: String,
    val subText: String,
    val color: Color,
    val createdAtSec: Float
)

private object MagicTilesHighScoreStore {
    private const val PREF_NAME = "sonify_magic_tiles_v1"
    private const val KEY_BEST = "best_score"

    fun getBest(context: Context): Int {
        return context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_BEST, 0)
    }

    fun updateBest(context: Context, score: Int): Int {
        val prev = getBest(context)
        if (score > prev) {
            context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_BEST, score)
                .apply()
            return score
        }
        return prev
    }
}

// =====================================================================
// 1. ZERO-LATENCY STREAMING POLYPHONIC SYNTHESIZER WITH REVERB & SUSTAIN
//    Feels like genuinely playing a live concert instrument over the song!
// =====================================================================

private class MagicTilesPolySynthEngine {
    companion object {
        private const val SAMPLE_RATE = 24000
        private const val MAX_VOICES = 18
        private const val CHUNK_FRAMES = 256 // ~10.6 ms ultra-low latency per mix chunk!
        private const val REVERB_LEN = 5800  // ~240 ms lush concert-hall feedback delay
    }

    private class SynthVoice {
        @Volatile var active = false
        var tagId: Long = 0L
        var instrument = TilesSynthInstrument.GRAND_PIANO
        var isSour = false
        var isCrash = false
        var sustained = false
        var released = false

        var freqHz = 440.0
        var gain = 0.25f
        var phase1 = 0.0
        var phase2 = 0.0
        var phase3 = 0.0
        var phaseSub = 0.0
        var ageSec = 0.0
        var releaseAgeSec = 0.0
        var releaseStartEnv = 0.0
        var maxDurationSec = 0.65
        var noiseSeed = 1234567
    }

    private val voices = Array(MAX_VOICES) { SynthVoice() }
    private val voiceLock = Any()
    private val running = AtomicBoolean(false)
    private var audioThread: Thread? = null
    private var reverbBuf = FloatArray(REVERB_LEN)
    private var reverbIdx = 0

    @Volatile var currentInstrument: TilesSynthInstrument = TilesSynthInstrument.GRAND_PIANO
    @Volatile var masterGainScale: Float = SynthMixLevel.LEAD.gainScale

    fun start() {
        if (!running.compareAndSet(false, true)) return
        reverbBuf = FloatArray(REVERB_LEN)
        reverbIdx = 0

        audioThread = Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
            val minBuf = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(CHUNK_FRAMES * 4)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(max(minBuf, CHUNK_FRAMES * 4))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull()

            if (track == null) {
                running.set(false)
                return@Thread
            }

            val pcmChunk = ShortArray(CHUNK_FRAMES)
            val dt = 1.0 / SAMPLE_RATE.toDouble()
            val twoPi = 2.0 * PI

            runCatching {
                track.play()
                while (running.get()) {
                    for (s in 0 until CHUNK_FRAMES) {
                        var mix = 0.0
                        synchronized(voiceLock) {
                            for (v in voices) {
                                if (!v.active) continue
                                v.ageSec += dt

                                val env: Double
                                if (v.isSour) {
                                    val p = (v.ageSec / v.maxDurationSec).coerceIn(0.0, 1.0)
                                    val att = min(1.0, p / 0.02)
                                    val dec = (1.0 - p).pow(if (v.isCrash) 1.2 else 1.45)
                                    env = att * dec
                                    if (p >= 1.0) {
                                        v.active = false
                                        continue
                                    }
                                } else if (v.sustained) {
                                    val attTime = when (v.instrument) {
                                        TilesSynthInstrument.NEON_LEAD -> 0.018
                                        TilesSynthInstrument.LOFI_KEYS -> 0.014
                                        else -> 0.008
                                    }
                                    if (!v.released) {
                                        val att = min(1.0, v.ageSec / attTime)
                                        // Gentle natural hold decay + soft swell
                                        val holdBody = 0.72 + 0.28 * kotlin.math.exp(-v.ageSec * 2.2)
                                        env = att * holdBody
                                        if (v.ageSec > 3.2) {
                                            v.released = true
                                            v.releaseStartEnv = env
                                            v.releaseAgeSec = 0.0
                                        }
                                    } else {
                                        v.releaseAgeSec += dt
                                        val relDur = 0.24
                                        val rp = (v.releaseAgeSec / relDur).coerceIn(0.0, 1.0)
                                        env = v.releaseStartEnv * (1.0 - rp) * (1.0 - rp)
                                        if (rp >= 1.0) {
                                            v.active = false
                                            continue
                                        }
                                    }
                                } else {
                                    val p = (v.ageSec / v.maxDurationSec).coerceIn(0.0, 1.0)
                                    val att = min(1.0, v.ageSec / 0.006)
                                    val decPower = when (v.instrument) {
                                        TilesSynthInstrument.CRYSTAL_HARP -> 2.1
                                        TilesSynthInstrument.GRAND_PIANO -> 1.75
                                        TilesSynthInstrument.LOFI_KEYS -> 1.55
                                        TilesSynthInstrument.NEON_LEAD -> 1.35
                                    }
                                    env = att * (1.0 - p).pow(decPower)
                                    if (p >= 1.0) {
                                        v.active = false
                                        continue
                                    }
                                }

                                val sampleVal: Double = if (v.isSour) {
                                    // Expressive off-key sour detune cluster + pitch sag droop!
                                    val p = (v.ageSec / v.maxDurationSec).coerceIn(0.0, 1.0)
                                    val sag = if (v.isCrash) (1.0 - 0.30 * p * p) else (1.0 - 0.12 * p + 0.018 * sin(twoPi * 15.0 * p))
                                    val f1 = v.freqHz * 1.079 * sag
                                    val f2 = v.freqHz * 1.138 * sag
                                    val f3 = v.freqHz * 1.438 * sag
                                    val fSub = v.freqHz * 0.525 * sag
                                    v.phase1 += twoPi * f1 * dt
                                    v.phase2 += twoPi * f2 * dt
                                    v.phase3 += twoPi * f3 * dt
                                    v.phaseSub += twoPi * fSub * dt
                                    val rawSour = 0.36 * sin(v.phase1) +
                                        0.32 * sin(v.phase2) +
                                        0.20 * sin(v.phase3) +
                                        0.16 * sin(v.phase1 * 2.0) * (1.0 - 0.5 * p) +
                                        0.18 * sin(v.phaseSub)
                                    tanh(rawSour * 1.55)
                                } else {
                                    // Expressive instrument synthesis!
                                    val vibrato = if (v.sustained && v.ageSec > 0.12) {
                                        1.0 + 0.0055 * sin(twoPi * 5.6 * v.ageSec)
                                    } else 1.0
                                    val f = v.freqHz * vibrato
                                    when (v.instrument) {
                                        TilesSynthInstrument.GRAND_PIANO -> {
                                            v.phase1 += twoPi * f * dt
                                            v.phase2 += twoPi * (f * 2.0012) * dt // authentic slight piano string stretch!
                                            v.phase3 += twoPi * (f * 3.0035) * dt
                                            v.phaseSub += twoPi * (f * 0.5) * dt
                                            val brightDecay = kotlin.math.exp(-v.ageSec * 5.5)
                                            // Crisp felt-hammer strike transient during first 14ms
                                            var hammer = 0.0
                                            if (v.ageSec < 0.014) {
                                                v.noiseSeed = v.noiseSeed * 1664525 + 1013904223
                                                val n = ((v.noiseSeed ushr 16) and 0xFFFF) / 32768.0 - 1.0
                                                hammer = n * (1.0 - v.ageSec / 0.014) * 0.24
                                            }
                                            0.60 * sin(v.phase1) +
                                                0.24 * sin(v.phase2) * (0.45 + 0.55 * brightDecay) +
                                                0.11 * sin(v.phase3) * brightDecay +
                                                0.09 * sin(v.phaseSub) * 0.65 +
                                                hammer
                                        }
                                        TilesSynthInstrument.NEON_LEAD -> {
                                            // Lush detuned unison synth lead (two slightly detuned warm saws + sub)
                                            v.phase1 += twoPi * (f * 0.996) * dt
                                            v.phase2 += twoPi * (f * 1.004) * dt
                                            v.phase3 += twoPi * (f * 2.0) * dt
                                            val saw1 = sin(v.phase1) + 0.45 * sin(v.phase1 * 2.0) + 0.22 * sin(v.phase1 * 3.0)
                                            val saw2 = sin(v.phase2) + 0.45 * sin(v.phase2 * 2.0) + 0.22 * sin(v.phase2 * 3.0)
                                            val sweep = 0.45 + 0.55 * kotlin.math.exp(-v.ageSec * 4.2)
                                            0.36 * (saw1 + saw2) * sweep + 0.22 * sin(v.phase3) * sweep
                                        }
                                        TilesSynthInstrument.CRYSTAL_HARP -> {
                                            // Bell-crystal harp with glittering upper harmonic
                                            v.phase1 += twoPi * f * dt
                                            v.phase2 += twoPi * (f * 2.0) * dt
                                            v.phase3 += twoPi * (f * 4.0) * dt
                                            val sparkle = kotlin.math.exp(-v.ageSec * 7.5)
                                            0.66 * sin(v.phase1) +
                                                0.24 * sin(v.phase2) * (0.35 + 0.65 * sparkle) +
                                                0.12 * sin(v.phase3) * sparkle
                                        }
                                        TilesSynthInstrument.LOFI_KEYS -> {
                                            // Silky Rhodes electric piano with gentle stereo-style tremolo
                                            v.phase1 += twoPi * f * dt
                                            v.phase2 += twoPi * (f * 2.0) * dt
                                            v.phase3 += twoPi * (f * 7.0) * dt // Rhodes tine bell ping
                                            val tine = kotlin.math.exp(-v.ageSec * 18.0)
                                            val trem = 0.86 + 0.14 * sin(twoPi * 5.2 * v.ageSec)
                                            (0.74 * sin(v.phase1) + 0.18 * sin(v.phase2) + 0.16 * sin(v.phase3) * tine) * trem
                                        }
                                    }
                                }

                                mix += sampleVal * env * v.gain
                            }
                        }

                        // Lush concert-hall feedback reverb tail
                        val delayed = reverbBuf[reverbIdx].toDouble()
                        val wet = mix + delayed * 0.26
                        reverbBuf[reverbIdx] = (mix * 0.44 + delayed * 0.36).toFloat().coerceIn(-1.2f, 1.2f)
                        reverbIdx = (reverbIdx + 1) % REVERB_LEN

                        // Warm analog soft-clipping limiter so chords never clip harshly!
                        val limited = tanh(wet * 0.92)
                        pcmChunk[s] = (limited * 0.88 * Short.MAX_VALUE).roundToInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                            .toShort()
                    }
                    track.write(pcmChunk, 0, CHUNK_FRAMES)
                }
            }

            runCatching {
                track.pause()
                track.flush()
                track.stop()
                track.release()
            }
        }, "SonifyMagicTilesSynth").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        synchronized(voiceLock) {
            for (v in voices) v.active = false
        }
        audioThread = null
    }

    private fun allocateVoice(): SynthVoice {
        // Reuse free voice, or steal the oldest released/active voice
        for (v in voices) {
            if (!v.active) return v
        }
        return voices.maxByOrNull { it.ageSec } ?: voices[0]
    }

    fun playNote(
        freqHz: Double,
        harmonyFreqHz: Double = 0.0,
        isGolden: Boolean = false,
        sustainTagId: Long = 0L
    ) {
        val scale = masterGainScale
        if (scale <= 0.01f) return
        val inst = currentInstrument
        val baseGain = (if (isGolden) 0.30f else 0.23f) * scale
        val dur = if (isGolden) 0.85 else 0.56

        synchronized(voiceLock) {
            val main = allocateVoice()
            main.active = true
            main.tagId = sustainTagId
            main.instrument = inst
            main.isSour = false
            main.isCrash = false
            main.sustained = sustainTagId != 0L
            main.released = false
            main.freqHz = freqHz.coerceIn(110.0, 1760.0)
            main.gain = baseGain
            main.phase1 = 0.0
            main.phase2 = 0.0
            main.phase3 = 0.0
            main.phaseSub = 0.0
            main.ageSec = 0.0
            main.releaseAgeSec = 0.0
            main.maxDurationSec = dur
            main.noiseSeed = (System.nanoTime() and 0x7FFFFFFFL).toInt()

            if (harmonyFreqHz > 60.0) {
                val harm = allocateVoice()
                harm.active = true
                harm.tagId = sustainTagId
                harm.instrument = inst
                harm.isSour = false
                harm.isCrash = false
                harm.sustained = sustainTagId != 0L
                harm.released = false
                harm.freqHz = harmonyFreqHz.coerceIn(80.0, 1400.0)
                harm.gain = baseGain * (if (isGolden) 0.62f else 0.45f)
                harm.phase1 = 0.0
                harm.phase2 = 0.0
                harm.phase3 = 0.0
                harm.phaseSub = 0.0
                harm.ageSec = 0.0
                harm.releaseAgeSec = 0.0
                harm.maxDurationSec = dur * 1.1
                harm.noiseSeed = (System.nanoTime().toInt() xor 0x5A5A5A)
            }

            // Golden chorus tiles add a sparkling upper octave bell voice!
            if (isGolden) {
                val shimmer = allocateVoice()
                shimmer.active = true
                shimmer.tagId = 0L
                shimmer.instrument = TilesSynthInstrument.CRYSTAL_HARP
                shimmer.isSour = false
                shimmer.isCrash = false
                shimmer.sustained = false
                shimmer.released = false
                shimmer.freqHz = (freqHz * 2.0).coerceAtMost(2093.0)
                shimmer.gain = baseGain * 0.34f
                shimmer.phase1 = 0.0
                shimmer.phase2 = 0.0
                shimmer.phase3 = 0.0
                shimmer.phaseSub = 0.0
                shimmer.ageSec = 0.0
                shimmer.maxDurationSec = 0.62
            }
        }
    }

    fun releaseHeldNote(tagId: Long) {
        if (tagId == 0L) return
        synchronized(voiceLock) {
            for (v in voices) {
                if (v.active && v.sustained && v.tagId == tagId && !v.released) {
                    v.released = true
                    v.releaseAgeSec = 0.0
                    v.releaseStartEnv = 0.78
                }
            }
        }
    }

    fun releaseAllHeld() {
        synchronized(voiceLock) {
            for (v in voices) {
                if (v.active && v.sustained && !v.released) {
                    v.released = true
                    v.releaseAgeSec = 0.0
                    v.releaseStartEnv = 0.65
                }
            }
        }
    }

    fun triggerSourClunker(refFreqHz: Double, isGameOverCrash: Boolean) {
        synchronized(voiceLock) {
            // Immediately cut any cleanly sustaining notes so the sour clunker dominates!
            for (v in voices) {
                if (v.active && v.sustained && !v.isSour) {
                    v.released = true
                    v.releaseAgeSec = 0.0
                    v.releaseStartEnv = 0.3
                }
            }
            val sour = allocateVoice()
            sour.active = true
            sour.tagId = 0L
            sour.isSour = true
            sour.isCrash = isGameOverCrash
            sour.sustained = false
            sour.released = false
            sour.freqHz = refFreqHz.coerceIn(185.0, 520.0)
            sour.gain = if (isGameOverCrash) 0.56f else 0.44f
            sour.phase1 = 0.0
            sour.phase2 = 0.0
            sour.phase3 = 0.0
            sour.phaseSub = 0.0
            sour.ageSec = 0.0
            sour.maxDurationSec = if (isGameOverCrash) 0.56 else 0.35
        }
    }
}

// =====================================================================
// 2. REAL SONG RHYTHM, CHORD PROGRESSION & VOCAL SYNC ENGINE
// =====================================================================

private object RealSongBeatmapEngine {
    private val profileCache = ConcurrentHashMap<String, SongRhythmProfile>()

    private fun midiToHz(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun cleanTitle(raw: String): String = raw
        .replace(Regex("(?i)\\((official|video|audio|lyrics|hd|4k|live|remix|feat[^)]*|ft[^)]*)[^)]*\\)"), "")
        .replace(Regex("(?i)\\[[^\\]]*\\]"), "")
        .trim()

    private fun cleanArtist(raw: String): String = raw
        .replace(" - Topic", "", ignoreCase = true)
        .replace("VEVO", "", ignoreCase = true)
        .trim()

    private fun parseLrcTimestamps(lrc: String): List<Pair<Long, String>> {
        if (lrc.isBlank()) return emptyList()
        val rx = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?\\]")
        val out = mutableListOf<Pair<Long, String>>()
        for (rawLine in lrc.lines()) {
            val matches = rx.findAll(rawLine).toList()
            if (matches.isEmpty()) continue
            val text = rawLine.replace(rx, "").trim()
            if (text.isBlank()) continue
            for (m in matches) {
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracStr = m.groupValues[3]
                val ms = when (fracStr.length) {
                    1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fracStr.toLongOrNull() ?: 0L
                    else -> 0L
                }
                val totalMs = min * 60_000L + sec * 1000L + ms
                out.add(totalMs to text)
            }
        }
        return out.sortedBy { it.first }
    }

    private fun markChorusLines(rawLines: List<Pair<Long, String>>): List<SongVocalLine> {
        if (rawLines.isEmpty()) return emptyList()
        val normCounts = HashMap<String, Int>()
        for ((_, txt) in rawLines) {
            val norm = txt.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
            if (norm.length >= 6) {
                normCounts[norm] = (normCounts[norm] ?: 0) + 1
            }
        }
        return rawLines.map { (ts, txt) ->
            val norm = txt.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
            val isHook = (normCounts[norm] ?: 0) >= 2
            SongVocalLine(timeMs = ts, text = txt, isChorusHook = isHook)
        }
    }

    private fun inferFallbackBpm(track: Track, vocalLines: List<SongVocalLine>): Float {
        if (vocalLines.size >= 6) {
            val diffs = mutableListOf<Long>()
            for (i in 1 until vocalLines.size) {
                val d = vocalLines[i].timeMs - vocalLines[i - 1].timeMs
                if (d in 1200L..6500L) diffs.add(d)
            }
            if (diffs.size >= 4) {
                diffs.sort()
                val medianBarMs = diffs[diffs.size / 2].toFloat()
                var bpm = (4f * 60_000f) / medianBarMs
                while (bpm < 78f) bpm *= 2f
                while (bpm > 158f) bpm /= 2f
                return bpm.coerceIn(76f, 158f)
            }
        }
        val low = "${track.title} ${track.artist}".lowercase()
        return when {
            low.contains("remix") || low.contains("club") || low.contains("dance") || low.contains("phonk") -> 128f
            low.contains("acoustic") || low.contains("ballad") || low.contains("piano") || low.contains("slow") -> 84f
            low.contains("rap") || low.contains("hip hop") || low.contains("trap") -> 96f
            else -> {
                val h = abs("${track.title}|${track.artist}".hashCode())
                92f + (h % 44).toFloat()
            }
        }
    }

    fun buildImmediateProfile(track: Track, existingLyrics: List<LyricLine>): SongRhythmProfile {
        profileCache[track.id]?.let { cached ->
            if (cached.vocalLines.isNotEmpty() || existingLyrics.isEmpty()) return cached
        }
        val rawLyricPairs = existingLyrics
            .filter { it.timeMs >= 0L && it.text.isNotBlank() }
            .map { it.timeMs to it.text.trim() }
        val vocalLines = markChorusLines(rawLyricPairs)
        val estBpm = inferFallbackBpm(track, vocalLines)
        val seedHash = abs("${track.title.lowercase()}|${track.artist.lowercase()}".hashCode())
        val rootMidi = 57 + (seedHash % 12) // A3..G#4 warm melodic range
        val isMinor = (seedHash % 3) != 0
        return SongRhythmProfile(
            trackId = track.id,
            bpm = estBpm,
            hasStudioBpm = false,
            vocalLines = vocalLines,
            rootMidi = rootMidi,
            isMinorScale = isMinor,
            progressionIndex = seedHash % 4,
            syncLabelHe = if (vocalLines.isNotEmpty()) "${estBpm.roundToInt()} BPM • מסונכרן למילים" else "${estBpm.roundToInt()} BPM • מנתח קצב...",
            syncLabelEn = if (vocalLines.isNotEmpty()) "${estBpm.roundToInt()} BPM • Lyrics Synced" else "${estBpm.roundToInt()} BPM • Syncing..."
        )
    }

    suspend fun fetchLiveRhythmProfile(
        track: Track,
        existingLyrics: List<LyricLine>,
        httpClient: OkHttpClient
    ): SongRhythmProfile = withContext(Dispatchers.IO) {
        val cached = profileCache[track.id]
        if (cached != null && cached.hasStudioBpm && (cached.vocalLines.isNotEmpty() || existingLyrics.isEmpty())) {
            return@withContext cached
        }

        val cTitle = cleanTitle(track.title)
        val cArtist = cleanArtist(track.artist)

        var studioBpm: Float? = null
        runCatching {
            val q = URLEncoder.encode("$cArtist $cTitle".trim(), "UTF-8")
            val searchUrl = "https://api.deezer.com/search/track?q=$q&limit=3"
            val req = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "Sonify/12.2 (Android)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val data = JSONObject(resp.body?.string() ?: "{}").optJSONArray("data")
                    if (data != null && data.length() > 0) {
                        val trackId = data.optJSONObject(0)?.optLong("id", 0L) ?: 0L
                        if (trackId > 0L) {
                            val detailReq = Request.Builder()
                                .url("https://api.deezer.com/track/$trackId")
                                .header("User-Agent", "Sonify/12.2 (Android)")
                                .build()
                            httpClient.newCall(detailReq).execute().use { dResp ->
                                if (dResp.isSuccessful) {
                                    val detailObj = JSONObject(dResp.body?.string() ?: "{}")
                                    val rawBpm = detailObj.optDouble("bpm", 0.0).toFloat()
                                    if (rawBpm in 58f..210f) {
                                        studioBpm = rawBpm
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        var rawVocals = existingLyrics
            .filter { it.timeMs >= 0L && it.text.isNotBlank() }
            .map { it.timeMs to it.text.trim() }

        if (rawVocals.size < 4) {
            runCatching {
                val encA = URLEncoder.encode(cArtist, "UTF-8")
                val encT = URLEncoder.encode(cTitle, "UTF-8")
                val lrcUrl = "https://lrclib.net/api/get?artist_name=$encA&track_name=$encT"
                val req = Request.Builder()
                    .url(lrcUrl)
                    .header("User-Agent", "Sonify/12.2 (Android)")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val obj = JSONObject(resp.body?.string() ?: "{}")
                        val synced = obj.optString("syncedLyrics").orEmpty()
                        val parsed = parseLrcTimestamps(synced)
                        if (parsed.size >= 4) rawVocals = parsed
                    }
                }
            }
        }

        val vocalLines = markChorusLines(rawVocals)
        val finalBpm = (studioBpm ?: inferFallbackBpm(track, vocalLines)).coerceIn(66f, 188f)
        val hasRealBpm = studioBpm != null
        val seedHash = abs("${cTitle.lowercase()}|${cArtist.lowercase()}".hashCode())
        val rootMidi = 57 + (seedHash % 12)
        val isMinor = (seedHash % 3) != 0

        val (lblHe, lblEn) = when {
            hasRealBpm && vocalLines.isNotEmpty() ->
                "${finalBpm.roundToInt()} BPM • מסונכרן לקצב ומילות השיר" to "${finalBpm.roundToInt()} BPM • Studio BPM + Lyrics"
            hasRealBpm ->
                "${finalBpm.roundToInt()} BPM • קצב אולפן אמיתי" to "${finalBpm.roundToInt()} BPM • Real Studio BPM"
            vocalLines.isNotEmpty() ->
                "${finalBpm.roundToInt()} BPM • מסונכרן למילות השיר" to "${finalBpm.roundToInt()} BPM • Synced to Vocals"
            else ->
                "${finalBpm.roundToInt()} BPM • קצב מותאם לשיר" to "${finalBpm.roundToInt()} BPM • Song Beat Grid"
        }

        val result = SongRhythmProfile(
            trackId = track.id,
            bpm = finalBpm,
            hasStudioBpm = hasRealBpm,
            vocalLines = vocalLines,
            rootMidi = rootMidi,
            isMinorScale = isMinor,
            progressionIndex = seedHash % 4,
            syncLabelHe = lblHe,
            syncLabelEn = lblEn
        )
        profileCache[track.id] = result
        result
    }

    /**
     * Generates a complete song-locked beatmap with true 4-bar harmonic chord progressions!
     * Tapping across lanes 0..3 plays rising/falling chord arpeggios & melodies that match the
     * song's phrase energy, downbeats, and chorus hooks!
     */
    fun generateSyncedTiles(
        profile: SongRhythmProfile,
        startFromMs: Long,
        totalDurationMs: Long,
        speedMode: TilesSpeedMode,
        idSeedStart: Long
    ): List<SyncedBeatTile> {
        val safeDuration = max(totalDurationMs, startFromMs + 240_000L).coerceAtMost(900_000L)
        val beatMs = (60_000.0 / profile.bpm.coerceIn(66f, 188f)).toLong().coerceIn(320L, 900L)
        val halfBeatMs = (beatMs / 2L).coerceAtLeast(170L)

        // Real iconic pop/rock 4-bar chord progressions (scale degrees 0..6)
        val scale = if (profile.isMinorScale) {
            intArrayOf(0, 2, 3, 5, 7, 8, 10)
        } else {
            intArrayOf(0, 2, 4, 5, 7, 9, 11)
        }
        val progressions = if (profile.isMinorScale) {
            arrayOf(
                intArrayOf(0, 5, 2, 6), // i - VI - III - VII (epic modern pop)
                intArrayOf(0, 3, 6, 2), // i - iv - VII - III
                intArrayOf(0, 5, 3, 4), // i - VI - iv - v
                intArrayOf(0, 6, 5, 6)  // i - VII - VI - VII (driving anthem)
            )
        } else {
            arrayOf(
                intArrayOf(0, 4, 5, 3), // I - V - vi - IV (classic pop)
                intArrayOf(5, 3, 0, 4), // vi - IV - I - V (emotional anthem)
                intArrayOf(0, 3, 5, 4), // I - IV - vi - V
                intArrayOf(0, 5, 3, 4)  // I - vi - IV - V
            )
        }
        val prog = progressions[profile.progressionIndex % progressions.size]

        fun scaleMidi(degree: Int): Int {
            val oct = degree / 7
            val rem = ((degree % 7) + 7) % 7
            return profile.rootMidi + oct * 12 + scale[rem]
        }

        // Returns Pair(melodyFreqHz, harmonyFreqHz) for a musical chord voicing in the current bar!
        fun chordNotePair(lane: Int, barIndex: Int, isDownbeatOrHook: Boolean): Pair<Double, Double> {
            val chordDeg = prog[((barIndex % 4) + 4) % 4]
            // Lane 0 = root/lower chord tone, Lane 1 = 3rd, Lane 2 = 5th, Lane 3 = octave/9th melodic peak!
            val melodyDeg = when (lane) {
                0 -> chordDeg
                1 -> chordDeg + 2
                2 -> chordDeg + 4
                else -> chordDeg + if (isDownbeatOrHook) 7 else 5
            }
            val melMidi = scaleMidi(melodyDeg) + if (isDownbeatOrHook && lane >= 2) 12 else 0
            val melHz = midiToHz(melMidi.coerceIn(55, 86))
            val harmHz = if (isDownbeatOrHook) {
                // Rich accompanying bass/chord root one octave below the melody
                midiToHz((scaleMidi(chordDeg) - 12).coerceIn(43, 64))
            } else 0.0
            return melHz to harmHz
        }

        val out = mutableListOf<SyncedBeatTile>()
        var nextId = idSeedStart
        val rng = Random(profile.trackId.hashCode().toLong() * 31L + (profile.bpm * 10f).toLong())
        var prevLane = rng.nextInt(0, 4)

        fun pickMusicalLane(contourBias: Int): Int {
            val candidates = (0..3).filter { it != prevLane }
            val step = when {
                contourBias > 0 && prevLane < 3 -> prevLane + 1
                contourBias < 0 && prevLane > 0 -> prevLane - 1
                else -> {
                    val adj = candidates.filter { abs(it - prevLane) == 1 }
                    if (adj.isNotEmpty() && rng.nextFloat() < 0.74f) adj.random(rng) else candidates.random(rng)
                }
            }
            prevLane = step.coerceIn(0, 3)
            return prevLane
        }

        fun addTile(
            hitTimeMs: Long,
            lane: Int,
            durationMs: Long,
            kind: TileKind,
            barIdx: Int,
            isDownbeatOrHook: Boolean,
            lyricSnippet: String = ""
        ) {
            if (hitTimeMs < startFromMs || hitTimeMs > safeDuration - 500L) return
            val lastSameLane = out.lastOrNull { it.lane == lane }
            if (lastSameLane != null && hitTimeMs < lastSameLane.hitTimeMs + max(210L, lastSameLane.durationMs + 135L)) {
                return
            }
            val (melHz, harmHz) = chordNotePair(lane, barIdx, isDownbeatOrHook || kind == TileKind.GOLDEN)
            out.add(
                SyncedBeatTile(
                    id = nextId++,
                    lane = lane,
                    hitTimeMs = hitTimeMs,
                    durationMs = durationMs,
                    kind = kind,
                    melodyFreqHz = melHz,
                    harmonyFreqHz = harmHz,
                    lyricSnippet = lyricSnippet
                )
            )
        }

        fun fillInstrumentalBeats(fromMs: Long, toMs: Long, highEnergy: Boolean) {
            if (toMs - fromMs < beatMs) return
            val stepMs = when {
                speedMode == TilesSpeedMode.INSANE -> halfBeatMs
                speedMode == TilesSpeedMode.FAST && highEnergy -> halfBeatMs
                else -> beatMs
            }
            var t = ((fromMs + stepMs - 1) / stepMs) * stepMs
            if (t < fromMs + 160L) t += stepMs
            var beatIdx = 0
            while (t < toMs - 240L) {
                val barIdx = (t / (beatMs * 4L)).toInt()
                val onDownbeat = (beatIdx % 4 == 0)
                val contour = when (beatIdx % 4) {
                    0 -> -1
                    1, 2 -> 1
                    else -> 0
                }
                val lane = pickMusicalLane(contour)
                val isHold = !onDownbeat && (beatIdx % 4 == 3) && (toMs - t) > beatMs + 280L && rng.nextFloat() < 0.38f
                val holdDur = if (isHold) (beatMs * 1.2).toLong().coerceIn(360L, 1150L) else 0L
                val kind = when {
                    isHold -> TileKind.LONG_HOLD
                    onDownbeat && highEnergy && rng.nextFloat() < 0.28f -> TileKind.GOLDEN
                    else -> TileKind.NORMAL
                }
                addTile(t, lane, holdDur, kind, barIdx, onDownbeat || highEnergy)
                t += if (isHold) holdDur + halfBeatMs else stepMs
                beatIdx++
            }
        }

        val vocals = profile.vocalLines
        if (vocals.size >= 4) {
            val firstVocalMs = vocals.first().timeMs
            if (firstVocalMs > startFromMs + beatMs) {
                fillInstrumentalBeats(max(startFromMs, 450L), firstVocalMs - 180L, highEnergy = false)
            }

            for (i in vocals.indices) {
                val line = vocals[i]
                val nextLineMs = vocals.getOrNull(i + 1)?.timeMs ?: (line.timeMs + beatMs * 4L)
                val lineSpanMs = (nextLineMs - line.timeMs).coerceIn(beatMs, beatMs * 16L)
                val words = line.text.split(Regex("\\s+")).filter { it.isNotBlank() }
                val barIdx = (line.timeMs / (beatMs * 4L)).toInt()

                val maxNotesBySpan = (lineSpanMs / (if (speedMode == TilesSpeedMode.NORMAL) (beatMs * 0.78).toLong() else halfBeatMs)).toInt().coerceAtLeast(1)
                val desiredNotes = ((words.size.coerceIn(1, 8) * speedMode.densityFactor).roundToInt())
                    .coerceIn(1, min(maxNotesBySpan, 8))

                val vocalPortionMs = min(lineSpanMs - 220L, max(beatMs, desiredNotes * beatMs))
                val stepMs = (vocalPortionMs / desiredNotes.coerceAtLeast(1)).coerceAtLeast(if (speedMode == TilesSpeedMode.NORMAL) 245L else 185L)

                for (k in 0 until desiredNotes) {
                    val noteTime = line.timeMs + k * stepMs
                    val isPhraseStart = (k == 0)
                    val isPhraseEnd = (k == desiredNotes - 1)
                    val gapAfterEnd = nextLineMs - noteTime
                    val isSustainedEnd = isPhraseEnd && gapAfterEnd >= (beatMs * 1.45).toLong() && rng.nextFloat() < 0.64f
                    val contour = when {
                        isPhraseStart && line.isChorusHook -> 1
                        k % 2 == 1 -> 1
                        else -> -1
                    }
                    val lane = pickMusicalLane(contour)
                    val holdDur = if (isSustainedEnd) {
                        min(gapAfterEnd - 240L, (beatMs * 1.85).toLong()).coerceIn(380L, 1400L)
                    } else 0L
                    val kind = when {
                        isSustainedEnd -> TileKind.LONG_HOLD
                        isPhraseStart && line.isChorusHook -> TileKind.GOLDEN
                        else -> TileKind.NORMAL
                    }
                    val wordHint = if (isPhraseStart) line.text else ""
                    addTile(noteTime, lane, holdDur, kind, barIdx, isPhraseStart || line.isChorusHook, lyricSnippet = wordHint)

                    if (isPhraseStart && line.isChorusHook && !isSustainedEnd &&
                        (speedMode != TilesSpeedMode.NORMAL || i % 3 == 0)
                    ) {
                        addTile(noteTime, (lane + 2) % 4, 0L, TileKind.NORMAL, barIdx, true)
                    }
                }

                val vocalEndMs = line.timeMs + vocalPortionMs
                if (nextLineMs - vocalEndMs >= beatMs * 2L) {
                    fillInstrumentalBeats(vocalEndMs + halfBeatMs, nextLineMs - 200L, highEnergy = line.isChorusHook)
                }
            }

            val lastVocalEnd = vocals.last().timeMs + beatMs * 3L
            if (safeDuration - lastVocalEnd > beatMs * 2L) {
                fillInstrumentalBeats(lastVocalEnd, safeDuration, highEnergy = true)
            }
        } else {
            var t = max(startFromMs, 500L)
            var beatIdx = 0
            while (t < safeDuration - 500L) {
                val barIdx = beatIdx / 4
                val inChorus = (barIdx % 12) in 4..9
                val onDownbeat = (beatIdx % 4 == 0)
                val stepMs = when {
                    speedMode == TilesSpeedMode.INSANE -> halfBeatMs
                    speedMode == TilesSpeedMode.FAST && inChorus -> halfBeatMs
                    inChorus && beatIdx % 4 == 2 -> halfBeatMs
                    else -> beatMs
                }
                val contour = when (beatIdx % 4) {
                    0 -> -1
                    1, 2 -> 1
                    else -> 0
                }
                val lane = pickMusicalLane(contour)
                val isHold = (beatIdx % 8 == 7) && rng.nextFloat() < 0.58f
                val holdDur = if (isHold) (beatMs * 1.4).toLong().coerceIn(380L, 1200L) else 0L
                val kind = when {
                    isHold -> TileKind.LONG_HOLD
                    inChorus && beatIdx % 8 == 0 -> TileKind.GOLDEN
                    else -> TileKind.NORMAL
                }
                addTile(t, lane, holdDur, kind, barIdx, onDownbeat || inChorus)
                if (inChorus && beatIdx % 8 == 0 && !isHold && speedMode != TilesSpeedMode.NORMAL) {
                    addTile(t, (lane + 2) % 4, 0L, TileKind.NORMAL, barIdx, true)
                }
                t += if (isHold) holdDur + halfBeatMs else stepMs
                beatIdx++
            }
        }

        return out.sortedBy { it.hitTimeMs }
    }
}

// =====================================================================
// 3. SEARCH HERO CARD FOR MAGIC TILES PRO
// =====================================================================

@Composable
fun SearchGamesDiscoveryCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val str = state.strings
    val lg = LocalLiquidGlass.current
    val context = LocalContext.current
    val bestScore = remember(state.searchQuery) { MagicTilesHighScoreStore.getBest(context) }
    var showMagicTiles by remember { mutableStateOf(false) }

    val likedCount = remember(state.likedTracks) {
        state.likedTracks.count { !it.isPodcastOrAudiobook }
    }

    val auraAnim by rememberInfiniteTransition(label = "mt_card_aura").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2400), AnimRepeatMode.Reverse),
        label = "mt_card_f"
    )

    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.SportsEsports, null, tint = Color(0xFF38C6FF), modifier = Modifier.size(18.dp))
                Text(
                    text = str.t("Magic Tiles Pro • נגן את השירים שאהבת", "Magic Tiles Pro • Play Your Liked Songs"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Black,
                    fontSize = 15.5.sp
                )
            }
            if (bestScore > 0) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFFFFD54F).copy(alpha = 0.18f))
                        .padding(horizontal = 9.dp, vertical = 3.dp)
                ) {
                    Text(
                        str.t("שיא: $bestScore", "Best: $bestScore"),
                        color = Color(0xFFFFD54F),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 24.dp, tintColor = Color(0xFF38C6FF), tintStrength = 0.24f, activeGlow = true)
                    else Modifier
                )
                .clickable { showMagicTiles = true },
            shape = RoundedCornerShape(if (lg.isActive) 24.dp else 20.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF0C1224))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                lerp(Color(0xFF101D3E), Color(0xFF21134D), auraAnim),
                                Color(0xFF120C2B),
                                lerp(Color(0xFF0A2438), Color(0xFF2C1347), auraAnim)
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
                            .background(Color(0xFF090D1A))
                            .border(
                                width = 1.5.dp,
                                brush = Brush.linearGradient(listOf(Color(0xFF38C6FF), Color(0xFFFF52B5))),
                                shape = RoundedCornerShape(16.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize().padding(5.dp)) {
                            val lw = size.width / 4f
                            for (i in 1..3) {
                                drawLine(
                                    color = Color.White.copy(alpha = 0.16f),
                                    start = Offset(lw * i, 0f),
                                    end = Offset(lw * i, size.height),
                                    strokeWidth = 1f
                                )
                            }
                            val tiles = listOf(
                                Triple(0, 0.56f, Color(0xFF38C6FF)),
                                Triple(2, 0.22f, Color(0xFFC084FC)),
                                Triple(1, 0.04f, Color(0xFFFF52B5)),
                                Triple(3, 0.44f, Color(0xFF2EE6A6))
                            )
                            tiles.forEach { (lane, yFrac, col) ->
                                drawRoundRect(
                                    brush = Brush.verticalGradient(listOf(col, col.copy(alpha = 0.55f))),
                                    topLeft = Offset(lane * lw + 1.5f, size.height * yFrac),
                                    size = Size(lw - 3f, size.height * 0.36f),
                                    cornerRadius = CornerRadius(4f, 4f)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = str.t("אריחי קסם • Magic Tiles Pro", "Magic Tiles Pro"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Black,
                            fontSize = 17.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (likedCount > 0) {
                                str.t(
                                    "סינתיסייזר חי ב-4 כלים + אריחים מסונכרנים ל-$likedCount השירים שאהבת וזיוף חי בפספוס!",
                                    "Live 4-instrument synth + beatmap synced to your $likedCount Liked Songs!"
                                )
                            } else {
                                str.t(
                                    "סינתיסייזר חי ב-4 כלים + אריחים מסונכרנים לקצב השיר וזיוף חי בפספוס!",
                                    "Live 4-instrument synth + song-synced tiles with live sour detune!"
                                )
                            },
                            color = Color(0xFFC4DAFA),
                            fontSize = 12.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Brush.linearGradient(listOf(Color(0xFF38C6FF), Color(0xFFC084FC))))
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF050812), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text(str.t("שחק", "Play"), color = Color(0xFF050812), fontWeight = FontWeight.Black, fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }
    }

    if (showMagicTiles) {
        MagicTilesLikedSongsDialog(
            state = state,
            vm = vm,
            onDismiss = { showMagicTiles = false }
        )
    }
}

// =====================================================================
// 4. FULL-SCREEN MAGIC TILES PRO STAGE (60 FPS + LIVE CONCERT SYNTH)
// =====================================================================

@Composable
fun MagicTilesLikedSongsDialog(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val likedPool = remember(state.likedTracks, state.recentTracks, state.trendingSongs) {
        val liked = state.likedTracks.filterNot { it.isPodcastOrAudiobook }
        if (liked.isNotEmpty()) liked
        else (state.recentTracks + state.trendingSongs).filterNot { it.isPodcastOrAudiobook }.distinctBy { it.id }
    }
    val usingLikedPlaylist = remember(state.likedTracks) {
        state.likedTracks.any { !it.isPodcastOrAudiobook }
    }
    val activeTrack = state.currentTrack?.takeIf { trk -> likedPool.any { it.id == trk.id } }
        ?: likedPool.firstOrNull()
        ?: state.currentTrack

    val latestState by rememberUpdatedState(state)
    val latestPool by rememberUpdatedState(likedPool)

    // Persistent zero-latency streaming synthesizer instance
    val synthEngine = remember { MagicTilesPolySynthEngine() }
    var instrument by remember { mutableStateOf(TilesSynthInstrument.GRAND_PIANO) }
    var synthMix by remember { mutableStateOf(SynthMixLevel.LEAD) }
    var endlessPracticeMode by remember { mutableStateOf(false) }

    var phase by remember { mutableStateOf(TilesGamePhase.READY) }
    var speedMode by remember { mutableStateOf(TilesSpeedMode.NORMAL) }

    var score by remember { mutableIntStateOf(0) }
    var bestScore by remember { mutableIntStateOf(MagicTilesHighScoreStore.getBest(context)) }
    var combo by remember { mutableIntStateOf(0) }
    var maxCombo by remember { mutableIntStateOf(0) }
    var lives by remember { mutableIntStateOf(3) }
    var perfectCount by remember { mutableIntStateOf(0) }
    var greatCount by remember { mutableIntStateOf(0) }
    var missCount by remember { mutableIntStateOf(0) }
    var musicWaitingForTap by remember { mutableStateOf(false) }

    var rhythmProfile by remember { mutableStateOf<SongRhythmProfile?>(null) }
    var currentLyricBanner by remember { mutableStateOf("") }
    var sourGlitchIntensity by remember { mutableFloatStateOf(0f) }

    // 60 FPS Mutable Game World State
    val tiles = remember { mutableListOf<SyncedBeatTile>() }
    val particles = remember { mutableListOf<TileSparkParticle>() }
    val shockwaves = remember { mutableListOf<TileShockwaveRing>() }
    val warpStars = remember {
        Array(64) { idx ->
            WarpStar(
                xNorm = Random.nextFloat(),
                yNorm = Random.nextFloat(),
                depth = 0.28f + Random.nextFloat() * 0.72f,
                tintIdx = idx % 3
            )
        }
    }
    val laneFlash = remember { FloatArray(4) }
    val laneErrorFlash = remember { FloatArray(4) }
    val laneKeyPress = remember { FloatArray(4) } // Smooth 3D depression of bottom piano keys!
    val activePointerToTileId = remember { HashMap<Long, Long>() }
    val activePointerToLane = remember { HashMap<Long, Int>() }

    var nextTileId by remember { mutableLongStateOf(1L) }
    var elapsedSec by remember { mutableFloatStateOf(0f) }
    var visualSongPosMs by remember { mutableFloatStateOf(0f) }
    var chartTrackId by remember { mutableStateOf("") }
    var frameTick by remember { mutableLongStateOf(0L) }
    var boardWidthPx by remember { mutableFloatStateOf(1f) }
    var boardHeightPx by remember { mutableFloatStateOf(1f) }
    var judgementPopup by remember { mutableStateOf<TileJudgementPopup?>(null) }
    var sourWarpJob by remember { mutableStateOf<Job?>(null) }

    val screenShakeX = remember { Animatable(0f) }
    val scorePopScale = remember { Animatable(1f) }

    val hitLineNorm = 0.78f
    val albumGlow = Color(state.dynamicAccentColor)

    SideEffect {
        synthEngine.currentInstrument = instrument
        synthEngine.masterGainScale = synthMix.gainScale
    }

    val starCount = remember(score) {
        when {
            score >= 1600 -> 3
            score >= 700 -> 2
            score >= 220 -> 1
            else -> 0
        }
    }
    val crownCount = remember(score) {
        when {
            score >= 4800 -> 3
            score >= 3400 -> 2
            score >= 2400 -> 1
            else -> 0
        }
    }
    val feverLevel = when {
        combo >= 30 -> 2
        combo >= 15 -> 1
        else -> 0
    }

    fun restoreCleanSongPitch() {
        sourWarpJob?.cancel()
        sourWarpJob = null
        val userPitch = SonifyAudioLabStore.ensureLoaded(context).pitchMultiplier
        val userSpeed = latestState.settings.playbackSpeed
        SonifyPitchEngine.applyLivePitch(
            audioEngine = vm.audioEngine,
            speed = userSpeed,
            pitchMultiplier = userPitch,
            isWebEngine = latestState.isUsingWebEngine
        )
        runCatching { vm.audioEngine.player.volume = 1f }
    }

    // Start live streaming synthesizer on enter, release cleanly & restore pitch on exit
    DisposableEffect(Unit) {
        synthEngine.start()
        onDispose {
            synthEngine.stop()
            restoreCleanSongPitch()
        }
    }

    // Pause music initially when entering READY phase so tapping START launches the song!
    LaunchedEffect(Unit) {
        if (latestState.isPlaying) {
            vm.togglePlayPause()
        }
    }

    fun readRealSongPositionMs(): Long {
        return if (!latestState.isUsingWebEngine) {
            runCatching { vm.audioEngine.player.currentPosition.coerceAtLeast(0L) }.getOrDefault(latestState.positionMs)
        } else {
            latestState.positionMs.coerceAtLeast(0L)
        }
    }

    fun rebuildFutureTilesForProfile(profile: SongRhythmProfile, fromSongMs: Long, replaceAll: Boolean) {
        val totalDur = max(
            latestState.durationMs,
            activeTrack?.durationMs ?: 240_000L
        ).coerceAtLeast(180_000L)

        if (replaceAll) {
            tiles.clear()
            activePointerToTileId.clear()
            synthEngine.releaseAllHeld()
            val generated = RealSongBeatmapEngine.generateSyncedTiles(
                profile = profile,
                startFromMs = fromSongMs,
                totalDurationMs = totalDur,
                speedMode = speedMode,
                idSeedStart = nextTileId
            )
            tiles.addAll(generated)
            nextTileId += generated.size + 10L
        } else {
            val cutoffMs = (visualSongPosMs + speedMode.approachWindowMs + 280f).toLong()
            tiles.removeAll { it.hitTimeMs >= cutoffMs && !it.isHit && !it.isHolding }
            val generated = RealSongBeatmapEngine.generateSyncedTiles(
                profile = profile,
                startFromMs = cutoffMs,
                totalDurationMs = totalDur,
                speedMode = speedMode,
                idSeedStart = nextTileId
            )
            tiles.addAll(generated)
            nextTileId += generated.size + 10L
        }
    }

    LaunchedEffect(activeTrack?.id, state.lyrics.size, speedMode) {
        val trk = activeTrack ?: return@LaunchedEffect
        val immediate = RealSongBeatmapEngine.buildImmediateProfile(trk, state.lyrics)
        rhythmProfile = immediate
        val trackChanged = chartTrackId != trk.id
        if (trackChanged) {
            chartTrackId = trk.id
            if (phase == TilesGamePhase.PLAYING) {
                val curMs = readRealSongPositionMs()
                visualSongPosMs = curMs.toFloat()
                rebuildFutureTilesForProfile(immediate, curMs + 650L, replaceAll = true)
            }
        } else if (phase == TilesGamePhase.PLAYING) {
            rebuildFutureTilesForProfile(immediate, (visualSongPosMs + speedMode.approachWindowMs).toLong(), replaceAll = false)
        }

        val liveProfile = RealSongBeatmapEngine.fetchLiveRhythmProfile(
            track = trk,
            existingLyrics = state.lyrics,
            httpClient = vm.videoStreamHttp
        )
        if (activeTrack?.id == trk.id) {
            rhythmProfile = liveProfile
            if (phase == TilesGamePhase.PLAYING) {
                rebuildFutureTilesForProfile(liveProfile, (visualSongPosMs + speedMode.approachWindowMs).toLong(), replaceAll = false)
            }
        }
    }

    fun ensureLikedMusicPlaying() {
        restoreCleanSongPitch()
        val pool = latestPool
        if (pool.isEmpty()) return
        val cur = latestState.currentTrack
        val inPool = cur != null && pool.any { it.id == cur.id }
        // Keep backing song slightly sculpted (~0.84) when Lead synth is active so YOUR playing shines on top!
        val targetSongVol = if (synthMix == SynthMixLevel.LEAD) 0.86f else 1f
        runCatching { vm.audioEngine.player.volume = targetSongVol }
        if (inPool) {
            if (!latestState.isPlaying) {
                vm.togglePlayPause()
            }
        } else {
            vm.playTrack(pool.first(), pool, autoPlay = true)
        }
        musicWaitingForTap = false
    }

    fun pauseLikedMusicNow() {
        if (latestState.isPlaying) {
            vm.togglePlayPause()
        }
    }

    fun spawnHitParticles(cx: Float, cy: Float, color: Color, count: Int) {
        for (i in 0 until count) {
            val angle = Random.nextDouble(0.0, 2.0 * PI)
            val spd = Random.nextFloat() * 480f + 130f
            particles.add(
                TileSparkParticle(
                    x = cx,
                    y = cy,
                    vx = (cos(angle) * spd).toFloat(),
                    vy = (sin(angle) * spd - 160f).toFloat(),
                    life = 1f,
                    radius = Random.nextFloat() * 4.8f + 2.2f,
                    color = if (i % 3 == 0) Color.White else color
                )
            )
        }
        shockwaves.add(TileShockwaveRing(x = cx, y = cy, progress = 0f, color = color))
        if (particles.size > 180) {
            particles.subList(0, particles.size - 180).clear()
        }
        if (shockwaves.size > 28) {
            shockwaves.subList(0, shockwaves.size - 28).clear()
        }
    }

    fun pushJudgement(label: String, subLabel: String, color: Color) {
        judgementPopup = TileJudgementPopup(
            id = System.nanoTime(),
            text = label,
            subText = subLabel,
            color = color,
            createdAtSec = elapsedSec
        )
    }

    fun triggerShake() {
        scope.launch {
            screenShakeX.snapTo(-16f)
            screenShakeX.animateTo(15f, tween(50))
            screenShakeX.animateTo(-10f, tween(50))
            screenShakeX.animateTo(0f, spring(dampingRatio = 0.50f, stiffness = 480f))
        }
    }

    fun popScoreBadge() {
        scope.launch {
            scorePopScale.snapTo(1.18f)
            scorePopScale.animateTo(1f, spring(dampingRatio = 0.50f, stiffness = 500f))
        }
    }

    /**
     * Injects a real sour off-key detune ("זיוף") directly into BOTH the playing song & streaming synth!
     */
    fun injectSourMistakeIntoSong(lane: Int, refFreqHz: Double, labelHe: String, labelEn: String) {
        if (phase != TilesGamePhase.PLAYING) return
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (lane in 0..3) laneErrorFlash[lane] = 1f
        combo = 0
        missCount++
        if (!endlessPracticeMode) {
            lives = (lives - 1).coerceAtLeast(0)
        }
        val isFatal = !endlessPracticeMode && lives <= 0
        sourGlitchIntensity = 1f
        triggerShake()
        pushJudgement(
            if (isEn) "$labelEn ♯♭" else "$labelHe ♯♭",
            if (isEn) "OFF-KEY DETUNE" else "זיוף בשיר",
            Color(0xFFFF4D6D)
        )

        // 1. Instant 0ms sour clunker directly inside the streaming polyphonic synthesizer!
        synthEngine.triggerSourClunker(refFreqHz, isGameOverCrash = isFatal)

        // 2. Real-time pitch-bend warp directly on the playing Liked Song!
        val basePitch = SonifyAudioLabStore.ensureLoaded(context).pitchMultiplier
        val baseSpeed = latestState.settings.playbackSpeed
        val goFlat = isFatal || Random.nextBoolean()
        val sourFactor = if (goFlat) 0.896f else 1.102f

        sourWarpJob?.cancel()
        if (isFatal) {
            phase = TilesGamePhase.GAME_OVER
            musicWaitingForTap = false
            bestScore = MagicTilesHighScoreStore.updateBest(context, score)
            sourWarpJob = scope.launch {
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.92f, basePitch * 0.88f, latestState.isUsingWebEngine)
                delay(140L)
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.80f, basePitch * 0.75f, latestState.isUsingWebEngine)
                delay(160L)
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.68f, basePitch * 0.64f, latestState.isUsingWebEngine)
                delay(150L)
                pauseLikedMusicNow()
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed, basePitch, latestState.isUsingWebEngine)
            }
        } else {
            musicWaitingForTap = !endlessPracticeMode
            sourWarpJob = scope.launch {
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.94f, basePitch * sourFactor, latestState.isUsingWebEngine)
                delay(185L)
                val wobbleFactor = if (goFlat) 0.94f else 1.055f
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.97f, basePitch * wobbleFactor, latestState.isUsingWebEngine)
                delay(165L)
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed, basePitch, latestState.isUsingWebEngine)
                if (!endlessPracticeMode && musicWaitingForTap && phase == TilesGamePhase.PLAYING) {
                    pauseLikedMusicNow()
                }
            }
        }
    }

    fun resetAndPrepareReady() {
        restoreCleanSongPitch()
        synthEngine.releaseAllHeld()
        tiles.clear()
        particles.clear()
        shockwaves.clear()
        activePointerToTileId.clear()
        activePointerToLane.clear()
        for (i in 0..3) {
            laneFlash[i] = 0f
            laneErrorFlash[i] = 0f
            laneKeyPress[i] = 0f
        }
        score = 0
        combo = 0
        maxCombo = 0
        lives = 3
        perfectCount = 0
        greatCount = 0
        missCount = 0
        elapsedSec = 0f
        sourGlitchIntensity = 0f
        judgementPopup = null
        currentLyricBanner = ""
        musicWaitingForTap = false
        phase = TilesGamePhase.READY
        pauseLikedMusicNow()
    }

    fun startFromTap(startLane: Int) {
        restoreCleanSongPitch()
        synthEngine.releaseAllHeld()
        tiles.clear()
        particles.clear()
        shockwaves.clear()
        activePointerToTileId.clear()
        activePointerToLane.clear()
        score = 0
        combo = 0
        maxCombo = 0
        lives = 3
        perfectCount = 0
        greatCount = 0
        missCount = 0
        elapsedSec = 0f
        sourGlitchIntensity = 0f
        musicWaitingForTap = false

        ensureLikedMusicPlaying()
        val curTrack = activeTrack
        val startPosMs = if (curTrack != null && latestState.currentTrack?.id == curTrack.id) {
            readRealSongPositionMs()
        } else 0L
        visualSongPosMs = startPosMs.toFloat()

        val prof = rhythmProfile ?: curTrack?.let { RealSongBeatmapEngine.buildImmediateProfile(it, latestState.lyrics) }
        if (prof != null) {
            chartTrackId = prof.trackId
            rebuildFutureTilesForProfile(prof, startPosMs + 650L, replaceAll = true)
        }

        phase = TilesGamePhase.PLAYING
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        synthEngine.playNote(freqHz = 523.25, harmonyFreqHz = 261.63, isGolden = true)
        val laneW = boardWidthPx / 4f
        laneFlash[startLane.coerceIn(0, 3)] = 1f
        laneKeyPress[startLane.coerceIn(0, 3)] = 1f
        spawnHitParticles(
            cx = (startLane + 0.5f) * laneW,
            cy = boardHeightPx * hitLineNorm,
            color = instrument.accentColor,
            count = 24
        )
        pushJudgement(
            if (isEn) "PLAY!" else "מנגנים!",
            instrument.label(isEn),
            instrument.accentColor
        )
    }

    // 60 FPS Song-Timeline-Locked Physics, Starfield Warp & Particle Loop
    LaunchedEffect(phase, speedMode) {
        if (phase != TilesGamePhase.PLAYING) return@LaunchedEffect
        var lastFrameNs = 0L
        while (phase == TilesGamePhase.PLAYING) {
            withFrameNanos { nowNs ->
                if (lastFrameNs == 0L) {
                    lastFrameNs = nowNs
                    return@withFrameNanos
                }
                val dt = ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastFrameNs = nowNs
                elapsedSec += dt

                val curPlaybackSpeed = latestState.settings.playbackSpeed.coerceIn(0.5f, 2.0f)
                val audioPlayingNow = latestState.isPlaying && !latestState.isBusyLoading
                val realPosMs = readRealSongPositionMs()

                // Lock visualSongPosMs tightly to the REAL playing song!
                if (audioPlayingNow) {
                    visualSongPosMs += dt * 1000f * curPlaybackSpeed
                    if (realPosMs > 0L) {
                        val drift = realPosMs.toFloat() - visualSongPosMs
                        if (abs(drift) > 420f) {
                            visualSongPosMs = realPosMs.toFloat()
                        } else {
                            visualSongPosMs += drift * (dt * 9.5f).coerceIn(0f, 0.45f)
                        }
                    }
                } else if (!musicWaitingForTap && !latestState.isBusyLoading && latestPool.isEmpty()) {
                    visualSongPosMs += dt * 1000f
                }

                // Animate hyperspace starfield speed (rushes dramatically in FEVER / HYPER!)
                val starVelBase = if (audioPlayingNow) (0.20f + feverLevel * 0.24f) else 0.04f
                for (st in warpStars) {
                    st.yNorm += dt * starVelBase * st.depth
                    if (st.yNorm > 1.05f) {
                        st.yNorm = -0.05f
                        st.xNorm = Random.nextFloat()
                        st.depth = 0.28f + Random.nextFloat() * 0.72f
                    }
                }

                val songMsNow = visualSongPosMs.toLong()
                val approachMs = speedMode.approachWindowMs

                val vLines = rhythmProfile?.vocalLines.orEmpty()
                if (vLines.isNotEmpty()) {
                    val activeLine = vLines.lastOrNull { it.timeMs <= songMsNow + 180L }?.text.orEmpty()
                    if (activeLine != currentLyricBanner) {
                        currentLyricBanner = activeLine
                    }
                }

                val lastTileMs = tiles.maxOfOrNull { it.hitTimeMs } ?: 0L
                val curProf = rhythmProfile
                if (curProf != null && lastTileMs < songMsNow + 6000L && audioPlayingNow) {
                    rebuildFutureTilesForProfile(curProf, max(songMsNow + 1200L, lastTileMs + 350L), replaceAll = false)
                }

                // Update tiles against the REAL song timeline
                var missedTileThisFrame: SyncedBeatTile? = null
                val tileIter = tiles.iterator()
                while (tileIter.hasNext()) {
                    val t = tileIter.next()
                    val msUntilHit = t.hitTimeMs - songMsNow

                    if (t.isHolding && !t.isHit) {
                        val heldMs = (songMsNow - t.hitTimeMs).coerceAtLeast(0L)
                        t.holdProgress = (heldMs.toFloat() / t.durationMs.coerceAtLeast(240L).toFloat()).coerceIn(0.08f, 1f)
                        laneKeyPress[t.lane] = 1f
                        if (Random.nextFloat() < 0.55f) {
                            val lw = boardWidthPx / 4f
                            spawnHitParticles(
                                cx = (t.lane + 0.5f) * lw,
                                cy = boardHeightPx * hitLineNorm,
                                color = instrument.accentColor,
                                count = 2
                            )
                        }
                        if (t.holdProgress >= 0.95f) {
                            t.isHolding = false
                            t.isHit = true
                            synthEngine.releaseHeldNote(t.id)
                            val holdBonus = 36 * (1 + feverLevel)
                            score += holdBonus
                            popScoreBadge()
                            pushJudgement(
                                if (isEn) "HOLD PERFECT!" else "החזקה מושלמת!",
                                "+$holdBonus",
                                Color(0xFF2EE6A6)
                            )
                        }
                    }

                    if (t.isHit) {
                        t.hitFade = (t.hitFade - dt * 4.4f).coerceAtLeast(0f)
                        if (t.hitFade <= 0.01f) {
                            tileIter.remove()
                        }
                    } else if (!t.missed && msUntilHit < -(approachMs * 0.24f).toLong().coerceAtLeast(280L)) {
                        t.missed = true
                        if (missedTileThisFrame == null) missedTileThisFrame = t
                    } else if (msUntilHit < -(approachMs * 0.55f).toLong()) {
                        tileIter.remove()
                    }
                }

                missedTileThisFrame?.let { mt ->
                    injectSourMistakeIntoSong(mt.lane, mt.melodyFreqHz, "זיוף! פספוס", "SOUR MISS!")
                }

                // Smoothly decay flashes, piano key depressions & sour glitch vignette
                for (i in 0..3) {
                    if (laneFlash[i] > 0f) laneFlash[i] = (laneFlash[i] - dt * 4.4f).coerceAtLeast(0f)
                    if (laneErrorFlash[i] > 0f) laneErrorFlash[i] = (laneErrorFlash[i] - dt * 2.5f).coerceAtLeast(0f)
                    val stillHeld = activePointerToLane.values.any { it == i }
                    if (!stillHeld && laneKeyPress[i] > 0f) {
                        laneKeyPress[i] = (laneKeyPress[i] - dt * 8.5f).coerceAtLeast(0f)
                    }
                }
                if (sourGlitchIntensity > 0f) {
                    sourGlitchIntensity = (sourGlitchIntensity - dt * 2.3f).coerceAtLeast(0f)
                }

                // Update spark particles
                val pIter = particles.iterator()
                while (pIter.hasNext()) {
                    val p = pIter.next()
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.vy += 700f * dt
                    p.life -= dt * 2.3f
                    if (p.life <= 0f) pIter.remove()
                }

                // Update shockwaves
                val swIter = shockwaves.iterator()
                while (swIter.hasNext()) {
                    val sw = swIter.next()
                    sw.progress += dt * 3.3f
                    if (sw.progress >= 1f) swIter.remove()
                }

                frameTick = nowNs
            }
        }
    }

    fun handleLaneTapDown(pointerId: Long, lane: Int) {
        if (phase == TilesGamePhase.READY) {
            startFromTap(lane)
            return
        }
        if (phase != TilesGamePhase.PLAYING) return

        activePointerToLane[pointerId] = lane
        laneKeyPress[lane] = 1f

        val songMsNow = visualSongPosMs.toLong()
        val approachMs = speedMode.approachWindowMs

        val candidate = tiles
            .filter {
                !it.isHit && !it.missed && it.lane == lane &&
                    (it.hitTimeMs - songMsNow) <= (approachMs * 0.72f).toLong() &&
                    (it.hitTimeMs - songMsNow) >= -(approachMs * 0.28f).toLong()
            }
            .minByOrNull { abs(it.hitTimeMs - songMsNow) }

        if (candidate == null) {
            val refFreq = tiles.firstOrNull { !it.isHit && it.hitTimeMs >= songMsNow }?.melodyFreqHz ?: 330.0
            injectSourMistakeIntoSong(lane, refFreq, "זיוף! תו שגוי", "SOUR NOTE!")
            return
        }

        // Hit! Restore clean song groove & fire the expressive in-key live synthesizer voice!
        ensureLikedMusicPlaying()
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        laneFlash[lane] = 1f

        val timingErrMs = abs(candidate.hitTimeMs - songMsNow)
        val isGolden = candidate.kind == TileKind.GOLDEN
        val isLongHold = candidate.kind == TileKind.LONG_HOLD && candidate.durationMs >= 300L

        synthEngine.playNote(
            freqHz = candidate.melodyFreqHz,
            harmonyFreqHz = candidate.harmonyFreqHz,
            isGolden = isGolden,
            sustainTagId = if (isLongHold) candidate.id else 0L
        )

        val feverMult = 1 + feverLevel
        val goldMult = if (isGolden) 2 else 1

        if (isLongHold) {
            candidate.isHolding = true
            candidate.holdProgress = 0.14f
            activePointerToTileId[pointerId] = candidate.id
        } else {
            candidate.isHit = true
        }

        combo++
        if (combo > maxCombo) maxCombo = combo

        // Heart Recovery Reward every 25x Combo!
        val restoredHeart = !endlessPracticeMode && combo > 0 && combo % 25 == 0 && lives < 3
        if (restoredHeart) {
            lives = (lives + 1).coerceAtMost(3)
        }

        val burstColor: Color
        val pts: Int
        when {
            restoredHeart -> {
                perfectCount++
                pts = 50 * feverMult
                burstColor = Color(0xFFFF4D6D)
                pushJudgement(
                    if (isEn) "HEART RESTORED! +❤" else "לב שוחזר! +❤",
                    "+$pts",
                    burstColor
                )
            }
            isGolden -> {
                perfectCount++
                pts = 65 * feverMult * goldMult
                burstColor = Color(0xFFFFD54F)
                pushJudgement(
                    if (isEn) "GOLDEN CHORD!" else "אקורד זהב!",
                    "+$pts",
                    burstColor
                )
            }
            timingErrMs <= 145L -> {
                perfectCount++
                pts = 40 * feverMult
                burstColor = instrument.accentColor
                pushJudgement(
                    if (isEn) "PERFECT!" else "מושלם!",
                    "+$pts",
                    burstColor
                )
            }
            timingErrMs <= 265L -> {
                greatCount++
                pts = 24 * feverMult
                burstColor = Color(0xFF2EE6A6)
                pushJudgement(
                    if (isEn) "GREAT!" else "מעולה!",
                    "+$pts",
                    burstColor
                )
            }
            else -> {
                greatCount++
                pts = 14 * feverMult
                burstColor = Color(0xFFC084FC)
                pushJudgement(
                    if (isEn) "GOOD" else "טוב",
                    "+$pts",
                    burstColor
                )
            }
        }

        score += pts
        if (score > bestScore) {
            bestScore = MagicTilesHighScoreStore.updateBest(context, score)
        }
        popScoreBadge()

        val laneW = boardWidthPx / 4f
        val tileBottomNorm = hitLineNorm - ((candidate.hitTimeMs - songMsNow).toFloat() / approachMs)
        val hitPxY = (tileBottomNorm.coerceIn(0.20f, 0.90f) - 0.04f) * boardHeightPx
        spawnHitParticles(
            cx = (lane + 0.5f) * laneW,
            cy = hitPxY,
            color = burstColor,
            count = if (isGolden || feverLevel > 0 || restoredHeart) 26 else 16
        )
    }

    fun handlePointerRelease(pointerId: Long) {
        activePointerToLane.remove(pointerId)
        val heldId = activePointerToTileId.remove(pointerId) ?: return
        synthEngine.releaseHeldNote(heldId)
        val tile = tiles.firstOrNull { it.id == heldId } ?: return
        if (tile.isHolding && !tile.isHit) {
            tile.isHolding = false
            tile.isHit = true
            if (tile.holdProgress >= 0.40f) {
                score += (26 * tile.holdProgress).roundToInt() * (1 + feverLevel)
            }
        }
    }

    val latestHandleDown by rememberUpdatedState<(Long, Int) -> Unit> { pid, ln ->
        handleLaneTapDown(pid, ln)
    }
    val latestHandleRelease by rememberUpdatedState<(Long) -> Unit> { pid ->
        handlePointerRelease(pid)
    }

    val startPulse by rememberInfiniteTransition(label = "mt_start_pulse").animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(950), AnimRepeatMode.Reverse),
        label = "mt_sp"
    )

    Dialog(
        onDismissRequest = {
            restoreCleanSongPitch()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF03050F))
                .graphicsLayer { translationX = screenShakeX.value }
        ) {
            // =========================================================
            // FULL-SCREEN 60 FPS GPU STAGE + HYPERSPACE + 3D PIANO DECK
            // =========================================================
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged {
                        boardWidthPx = it.width.toFloat().coerceAtLeast(1f)
                        boardHeightPx = it.height.toFloat().coerceAtLeast(1f)
                    }
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                for (change in event.changes) {
                                    when (event.type) {
                                        PointerEventType.Press -> {
                                            if (change.pressed && !change.previousPressed) {
                                                val w = boardWidthPx.coerceAtLeast(1f)
                                                val lane = ((change.position.x / w) * 4f).toInt().coerceIn(0, 3)
                                                latestHandleDown(change.id.value, lane)
                                                change.consume()
                                            }
                                        }
                                        PointerEventType.Release -> {
                                            if (!change.pressed && change.previousPressed) {
                                                latestHandleRelease(change.id.value)
                                                change.consume()
                                            }
                                        }
                                        else -> Unit
                                    }
                                }
                            }
                        }
                    }
            ) {
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick
                val w = size.width
                val h = size.height
                val laneW = w / 4f
                val hitY = h * hitLineNorm
                val tSec = elapsedSec
                val songMsNow = visualSongPosMs
                val approachMs = speedMode.approachWindowMs
                val sourGlitch = sourGlitchIntensity.coerceIn(0f, 1f)
                val bpmNow = rhythmProfile?.bpm ?: 116f
                val beatPhase = ((songMsNow / (60_000f / bpmNow)) % 1f).coerceIn(0f, 1f)
                val beatPulse = (1f - beatPhase).pow(2.4f)

                val feverTint = when {
                    sourGlitch > 0.25f -> Color(0xFFFF2A5F)
                    feverLevel >= 2 -> Color(0xFFFF4FD8)
                    feverLevel == 1 -> Color(0xFF38C6FF)
                    else -> lerp(instrument.accentColor, albumGlow, 0.45f)
                }
                val secondaryTint = when {
                    sourGlitch > 0.25f -> Color(0xFFFF6B00)
                    feverLevel >= 2 -> Color(0xFFFFD54F)
                    feverLevel == 1 -> Color(0xFFC084FC)
                    else -> Color(0xFF7B52FF)
                }

                // 1. Deep Cosmic Aurora Backdrop pulsing on real BPM beats
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to lerp(Color(0xFF090E24), feverTint, 0.16f + 0.10f * beatPulse),
                        0.44f to Color(0xFF070A18),
                        0.80f to lerp(Color(0xFF0C142D), secondaryTint, 0.15f + 0.08f * beatPulse),
                        1f to Color(0xFF03050C)
                    )
                )

                // Drifting beat-reactive nebula clouds
                val orb1X = w * (0.26f + 0.18f * sin(tSec * 0.65f))
                val orb1Y = h * (0.24f + 0.06f * cos(tSec * 0.52f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to feverTint.copy(alpha = (0.22f + 0.14f * beatPulse + 0.08f * feverLevel).coerceAtMost(0.46f)),
                        1f to Color.Transparent,
                        center = Offset(orb1X, orb1Y),
                        radius = w * (0.76f + 0.08f * beatPulse)
                    ),
                    radius = w * (0.76f + 0.08f * beatPulse),
                    center = Offset(orb1X, orb1Y)
                )
                val orb2X = w * (0.76f - 0.18f * cos(tSec * 0.58f))
                val orb2Y = h * (0.62f + 0.05f * sin(tSec * 0.78f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to secondaryTint.copy(alpha = (0.18f + 0.12f * beatPulse + 0.07f * feverLevel).coerceAtMost(0.42f)),
                        1f to Color.Transparent,
                        center = Offset(orb2X, orb2Y),
                        radius = w * 0.72f
                    ),
                    radius = w * 0.72f,
                    center = Offset(orb2X, orb2Y)
                )

                // 2. Parallax Hyperspace Starfield (trails stretch in FEVER / HYPER!)
                val trailLenPx = (2f + feverLevel * 9f + beatPulse * 4f).dp.toPx()
                for (st in warpStars) {
                    val sx = st.xNorm * w
                    val sy = st.yNorm * hitY
                    val starCol = when (st.tintIdx) {
                        0 -> Color.White
                        1 -> feverTint
                        else -> secondaryTint
                    }.copy(alpha = (0.25f + 0.58f * st.depth))
                    if (feverLevel > 0) {
                        drawLine(
                            color = starCol,
                            start = Offset(sx, sy),
                            end = Offset(sx, (sy - trailLenPx * st.depth).coerceAtLeast(0f)),
                            strokeWidth = (1.1f + 1.2f * st.depth).dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    } else {
                        drawCircle(
                            color = starCol,
                            radius = (1.0f + 1.4f * st.depth).dp.toPx(),
                            center = Offset(sx, sy)
                        )
                    }
                }

                // 3. Real-BPM Spectrum Equalizer Horizon Behind Hit-Line
                val barCount = 28
                val barW = w / barCount
                for (b in 0 until barCount) {
                    val glitchJitter = if (sourGlitch > 0.05f) (sin(b * 3.7f + tSec * 44f) * 0.48f * sourGlitch) else 0f
                    val wave = (0.22f + 0.52f * beatPulse + 0.28f * abs(sin(tSec * 4.0f + b * 0.50f)) + glitchJitter).coerceIn(0.08f, 1.25f)
                    val barH = (16.dp.toPx() + 64.dp.toPx() * wave) * (if (phase == TilesGamePhase.PLAYING && !musicWaitingForTap) 1f else 0.22f)
                    val bx = b * barW + barW * 0.22f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to feverTint.copy(alpha = 0.30f + 0.16f * beatPulse),
                            1f to Color.Transparent,
                            startY = hitY - barH,
                            endY = hitY
                        ),
                        topLeft = Offset(bx, hitY - barH),
                        size = Size(barW * 0.56f, barH),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                // 4. 4-Lane Liquid Glass Rails + Volumetric Tap Light Pillars
                for (lane in 0..3) {
                    val lx = lane * laneW
                    val flash = max(laneFlash[lane], laneKeyPress[lane] * 0.55f)
                    val err = laneErrorFlash[lane]
                    if (flash > 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.38f to feverTint.copy(alpha = 0.20f * flash),
                                0.78f to Color.White.copy(alpha = 0.36f * flash),
                                1f to feverTint.copy(alpha = 0.24f * flash)
                            ),
                            topLeft = Offset(lx, 0f),
                            size = Size(laneW, h)
                        )
                    }
                    if (err > 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.45f to Color(0xFFFF1744).copy(alpha = 0.45f * err),
                                1f to Color(0xFFFF5252).copy(alpha = 0.62f * err)
                            ),
                            topLeft = Offset(lx, 0f),
                            size = Size(laneW, h)
                        )
                    }
                    if (lane > 0) {
                        drawLine(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.22f to Color.White.copy(alpha = if (feverLevel > 0) 0.28f else 0.14f),
                                0.78f to feverTint.copy(alpha = if (feverLevel > 0) 0.50f else 0.28f),
                                1f to Color.White.copy(alpha = 0.12f)
                            ),
                            start = Offset(lx, 0f),
                            end = Offset(lx, h),
                            strokeWidth = 1.2.dp.toPx()
                        )
                    }
                }

                // 5. Render Falling 3D Liquid-Glass Piano Tiles with Sweeping Prismatic Shimmer
                val tilePadX = 5.dp.toPx()
                val tileCorner = CornerRadius(15.dp.toPx(), 15.dp.toPx())
                for (t in tiles) {
                    val msUntilHit = t.hitTimeMs - songMsNow
                    if (msUntilHit > approachMs * 1.15f) continue
                    val alpha = if (t.isHit) t.hitFade.coerceIn(0f, 1f) else 1f
                    if (alpha <= 0.01f) continue

                    val bottomNorm = hitLineNorm - (msUntilHit / approachMs)
                    val heightNorm = if (t.kind == TileKind.LONG_HOLD && t.durationMs > 0L) {
                        (t.durationMs.toFloat() / approachMs).coerceIn(0.24f, 0.58f)
                    } else {
                        0.20f
                    }
                    val topNorm = bottomNorm - heightNorm
                    if (topNorm > 1.15f || bottomNorm < -0.15f) continue

                    val tx = t.lane * laneW + tilePadX
                    val tw = (laneW - tilePadX * 2f).coerceAtLeast(12f)
                    val ty = topNorm * h
                    val th = (heightNorm * h).coerceAtLeast(28f)

                    val primaryCol: Color
                    val bottomCol: Color
                    val rimCol: Color
                    when {
                        t.missed -> {
                            primaryCol = Color(0xFF9B1C2E)
                            bottomCol = Color(0xFF4A0D18)
                            rimCol = Color(0xFFFF6B6B)
                        }
                        t.kind == TileKind.GOLDEN -> {
                            primaryCol = Color(0xFFFFEE7A)
                            bottomCol = Color(0xFFC47A06)
                            rimCol = Color(0xFFFFFBE0)
                        }
                        t.kind == TileKind.LONG_HOLD -> {
                            primaryCol = if (feverLevel >= 2) Color(0xFFFF52B5) else Color(0xFF1A7BFF)
                            bottomCol = Color(0xFF0A1B4A)
                            rimCol = Color(0xFF8BE9FF)
                        }
                        else -> {
                            primaryCol = if (feverLevel >= 2) Color(0xFF2D165E) else Color(0xFF132042)
                            bottomCol = Color(0xFF050A17)
                            rimCol = if (feverLevel >= 1) feverTint else instrument.accentColor
                        }
                    }

                    // Outer neon halo
                    drawRoundRect(
                        color = rimCol.copy(alpha = (if (t.isHolding || t.kind == TileKind.GOLDEN) 0.44f else 0.22f) * alpha),
                        topLeft = Offset(tx - 2.5.dp.toPx(), ty - 2.5.dp.toPx()),
                        size = Size(tw + 5.dp.toPx(), th + 5.dp.toPx()),
                        cornerRadius = CornerRadius(17.dp.toPx(), 17.dp.toPx())
                    )

                    // Glossy 3D tile body
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to primaryCol.copy(alpha = 0.96f * alpha),
                            0.55f to lerp(primaryCol, bottomCol, 0.55f).copy(alpha = 0.96f * alpha),
                            1f to bottomCol.copy(alpha = 0.98f * alpha),
                            startY = ty,
                            endY = ty + th
                        ),
                        topLeft = Offset(tx, ty),
                        size = Size(tw, th),
                        cornerRadius = tileCorner
                    )

                    // Sweeping diagonal liquid-glass sheen across tile
                    val sheenY = ty + th * (((tSec * 1.1f + t.lane * 0.23f) % 1.4f) - 0.2f)
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            0f to Color.Transparent,
                            0.45f to Color.White.copy(alpha = 0.20f * alpha),
                            0.55f to Color.White.copy(alpha = 0.26f * alpha),
                            1f to Color.Transparent,
                            start = Offset(tx, sheenY - 22.dp.toPx()),
                            end = Offset(tx + tw, sheenY + 22.dp.toPx())
                        ),
                        topLeft = Offset(tx + 1.5.dp.toPx(), ty + 1.5.dp.toPx()),
                        size = Size((tw - 3.dp.toPx()).coerceAtLeast(4f), (th - 3.dp.toPx()).coerceAtLeast(8f)),
                        cornerRadius = CornerRadius(13.dp.toPx(), 13.dp.toPx())
                    )

                    // Upper frosted glass highlight cap
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.36f * alpha),
                            0.40f to Color.White.copy(alpha = 0.05f * alpha),
                            1f to Color.Transparent,
                            startY = ty,
                            endY = ty + th * 0.42f
                        ),
                        topLeft = Offset(tx + 2.dp.toPx(), ty + 2.dp.toPx()),
                        size = Size((tw - 4.dp.toPx()).coerceAtLeast(4f), (th * 0.40f).coerceAtLeast(8f)),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                    )

                    if (t.kind == TileKind.LONG_HOLD) {
                        val centerX = tx + tw / 2f
                        val headY = ty + th - 26.dp.toPx()
                        val tailY = ty + 18.dp.toPx()
                        drawLine(
                            color = Color.White.copy(alpha = 0.26f * alpha),
                            start = Offset(centerX, headY),
                            end = Offset(centerX, tailY),
                            strokeWidth = 5.5.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        if (t.holdProgress > 0.02f) {
                            val fillEndY = headY - (headY - tailY) * t.holdProgress.coerceIn(0f, 1f)
                            drawLine(
                                brush = Brush.verticalGradient(
                                    0f to Color.White,
                                    0.45f to instrument.accentColor,
                                    1f to Color(0xFF2EE6A6),
                                    startY = fillEndY,
                                    endY = headY
                                ),
                                start = Offset(centerX, headY),
                                end = Offset(centerX, fillEndY),
                                strokeWidth = 9.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                        drawCircle(
                            color = Color.White.copy(alpha = 0.94f * alpha),
                            radius = 9.5.dp.toPx(),
                            center = Offset(centerX, headY)
                        )
                        drawCircle(
                            color = instrument.accentColor.copy(alpha = 0.78f * alpha),
                            radius = (15.5f + 3f * beatPulse).dp.toPx(),
                            center = Offset(centerX, headY),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    } else {
                        // Crisp glowing musical note emblem / diamond inside tile
                        val cx = tx + tw / 2f
                        val cy = ty + th * 0.56f
                        val noteCol = (if (t.kind == TileKind.GOLDEN) Color.White else rimCol).copy(alpha = 0.75f * alpha)
                        // Mini stylized eighth-note glyph drawn cleanly on Canvas
                        drawCircle(color = noteCol, radius = 4.6.dp.toPx(), center = Offset(cx - 3.dp.toPx(), cy + 5.dp.toPx()))
                        drawLine(
                            color = noteCol,
                            start = Offset(cx + 1.dp.toPx(), cy + 4.dp.toPx()),
                            end = Offset(cx + 1.dp.toPx(), cy - 10.dp.toPx()),
                            strokeWidth = 2.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        val flag = Path().apply {
                            moveTo(cx + 1.dp.toPx(), cy - 10.dp.toPx())
                            quadraticTo(cx + 9.dp.toPx(), cy - 7.dp.toPx(), cx + 7.dp.toPx(), cy - 1.dp.toPx())
                        }
                        drawPath(flag, color = noteCol, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
                    }

                    // Razor neon liquid-glass rim
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.88f * alpha),
                            0.5f to rimCol.copy(alpha = 0.82f * alpha),
                            1f to rimCol.copy(alpha = 0.42f * alpha),
                            startY = ty,
                            endY = ty + th
                        ),
                        topLeft = Offset(tx, ty),
                        size = Size(tw, th),
                        cornerRadius = tileCorner,
                        style = Stroke(width = (if (t.isHolding || t.kind == TileKind.GOLDEN) 2.3f else 1.5f).dp.toPx())
                    )
                }

                // 6. Interactive 3D Liquid-Glass Piano Key Deck Below the Hit-Line!
                val deckTop = hitY + 2.dp.toPx()
                val deckH = (h - deckTop).coerceAtLeast(40f)
                val keyPadX = 3.dp.toPx()
                for (lane in 0..3) {
                    val press = laneKeyPress[lane].coerceIn(0f, 1f)
                    val kx = lane * laneW + keyPadX
                    val kw = (laneW - keyPadX * 2f).coerceAtLeast(10f)
                    val pressShift = press * 6.dp.toPx()
                    val kTop = deckTop + pressShift
                    val kH = (deckH - pressShift).coerceAtLeast(24f)
                    val keyGlow = lerp(Color(0xFF141D36), feverTint, press * 0.72f)

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to keyGlow.copy(alpha = 0.64f + 0.28f * press),
                            0.45f to Color(0xFF0A0F1E).copy(alpha = 0.86f),
                            1f to Color(0xFF040710).copy(alpha = 0.96f),
                            startY = kTop,
                            endY = kTop + kH
                        ),
                        topLeft = Offset(kx, kTop),
                        size = Size(kw, kH),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx())
                    )
                    // Specular top bevel of each piano key
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.28f + 0.45f * press),
                            0.35f to feverTint.copy(alpha = 0.14f + 0.35f * press),
                            1f to Color.Transparent,
                            startY = kTop,
                            endY = kTop + kH
                        ),
                        topLeft = Offset(kx, kTop),
                        size = Size(kw, kH),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                        style = Stroke(width = (1.1f + 1.2f * press).dp.toPx())
                    )
                    // Subtle glowing indicator bar inside each piano key
                    val indW = kw * (0.36f + 0.22f * press)
                    drawRoundRect(
                        color = (if (press > 0.1f) Color.White else feverTint).copy(alpha = 0.30f + 0.65f * press),
                        topLeft = Offset(kx + (kw - indW) / 2f, kTop + 14.dp.toPx()),
                        size = Size(indW, 3.5.dp.toPx()),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                // 7. Luminous Crystal Laser Hit-Line (pulses on every real BPM beat!)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.5f to feverTint.copy(alpha = 0.34f + 0.24f * beatPulse),
                        1f to Color.Transparent,
                        startY = hitY - 16.dp.toPx(),
                        endY = hitY + 16.dp.toPx()
                    ),
                    topLeft = Offset(0f, hitY - 16.dp.toPx()),
                    size = Size(w, 32.dp.toPx())
                )
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(
                            feverTint.copy(alpha = 0.52f),
                            Color.White.copy(alpha = 0.96f),
                            secondaryTint.copy(alpha = 0.96f),
                            Color.White.copy(alpha = 0.96f),
                            feverTint.copy(alpha = 0.52f)
                        )
                    ),
                    start = Offset(0f, hitY),
                    end = Offset(w, hitY),
                    strokeWidth = (2.4f + 1.1f * beatPulse).dp.toPx()
                )
                for (lane in 0..3) {
                    val cx = (lane + 0.5f) * laneW
                    val nodeR = (5.4f + 5.0f * laneFlash[lane] + 1.8f * beatPulse).dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = 0.74f + 0.26f * laneFlash[lane]),
                        radius = nodeR,
                        center = Offset(cx, hitY)
                    )
                    drawCircle(
                        color = feverTint.copy(alpha = 0.58f),
                        radius = nodeR * 1.95f,
                        center = Offset(cx, hitY),
                        style = Stroke(width = 1.3.dp.toPx())
                    )
                }

                // 8. Expanding Neon Shockwaves & Explosive Spark Particles
                for (sw in shockwaves) {
                    val p = sw.progress.coerceIn(0f, 1f)
                    val radius = 14.dp.toPx() + 68.dp.toPx() * p
                    drawCircle(
                        color = sw.color.copy(alpha = (1f - p) * 0.82f),
                        radius = radius,
                        center = Offset(sw.x, sw.y),
                        style = Stroke(width = (3.2.dp.toPx() * (1f - p * 0.7f)).coerceAtLeast(0.8f))
                    )
                }
                for (pt in particles) {
                    val lf = pt.life.coerceIn(0f, 1f)
                    drawCircle(
                        color = pt.color.copy(alpha = lf),
                        radius = pt.radius * (0.45f + 0.55f * lf),
                        center = Offset(pt.x, pt.y)
                    )
                }

                // 9. Fever Side-Edge Aura Glow + Sour Chromatic Glitch Scanlines
                if (feverLevel > 0 && sourGlitch < 0.1f) {
                    val edgeAlpha = (0.14f + 0.12f * beatPulse) * feverLevel
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to feverTint.copy(alpha = edgeAlpha),
                            0.14f to Color.Transparent,
                            0.86f to Color.Transparent,
                            1f to secondaryTint.copy(alpha = edgeAlpha)
                        )
                    )
                }
                if (sourGlitch > 0.02f) {
                    drawRect(
                        brush = Brush.radialGradient(
                            0.42f to Color.Transparent,
                            1f to Color(0xFFFF1744).copy(alpha = 0.42f * sourGlitch),
                            center = Offset(w / 2f, h / 2f),
                            radius = max(w, h) * 0.72f
                        )
                    )
                    // Horizontal chromatic glitch tear bars on sour miss
                    for (g in 0 until 5) {
                        val gy = h * ((0.18f + g * 0.17f + sin(tSec * 30f + g) * 0.03f).coerceIn(0.05f, 0.92f))
                        drawRect(
                            color = (if (g % 2 == 0) Color(0xFFFF1744) else Color(0xFF00E5FF)).copy(alpha = 0.24f * sourGlitch),
                            topLeft = Offset(0f, gy),
                            size = Size(w, 2.5.dp.toPx())
                        )
                    }
                }
            }

            // =========================================================
            // FLOATING TOP HUD: SONG PILL, INSTRUMENT, PROGRESS, SCORE & LIVES
            // =========================================================
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = {
                            restoreCleanSongPitch()
                            onDismiss()
                        },
                        modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))
                    ) {
                        Icon(Icons.Rounded.Close, "Close", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
                    }

                    val nowPlayingTrack = activeTrack
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.52f))
                            .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (nowPlayingTrack != null) {
                            ArtworkImage(
                                url = nowPlayingTrack.artworkUrl,
                                contentDescription = nowPlayingTrack.title,
                                modifier = Modifier.size(30.dp).clip(CircleShape),
                                trackId = nowPlayingTrack.id,
                                targetSizePx = 100
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = nowPlayingTrack.title,
                                    color = SpotifyWhite,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val syncSub = rhythmProfile?.syncLabel(isEn) ?: nowPlayingTrack.artist
                                Text(
                                    text = syncSub,
                                    color = instrument.accentColor,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    restoreCleanSongPitch()
                                    vm.skipNext()
                                    if (phase == TilesGamePhase.PLAYING) {
                                        ensureLikedMusicPlaying()
                                    }
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Rounded.SkipNext, str.t("שיר הבא", "Next Song"), tint = SpotifyWhite, modifier = Modifier.size(18.dp))
                            }
                        } else {
                            Text(
                                text = str.t("אין שירים ברשימת האהובים", "No Liked Songs yet"),
                                color = SpotifySubtle,
                                fontSize = 11.5.sp,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (phase == TilesGamePhase.PLAYING || phase == TilesGamePhase.PAUSED) {
                            IconButton(
                                onClick = {
                                    if (phase == TilesGamePhase.PLAYING) {
                                        phase = TilesGamePhase.PAUSED
                                        synthEngine.releaseAllHeld()
                                        restoreCleanSongPitch()
                                        pauseLikedMusicNow()
                                    } else {
                                        phase = TilesGamePhase.PLAYING
                                        if (!musicWaitingForTap) ensureLikedMusicPlaying()
                                    }
                                },
                                modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.48f))
                            ) {
                                Icon(
                                    imageVector = if (phase == TilesGamePhase.PAUSED) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                    contentDescription = "Pause",
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                        // Quick Synth Mix Level Cycle Pill (Lead -> Balanced -> Subtle -> Muted)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.50f))
                                .border(1.dp, instrument.accentColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .clickable {
                                    synthMix = synthMix.next()
                                    if (phase == TilesGamePhase.PLAYING && !musicWaitingForTap) {
                                        val vol = if (synthMix == SynthMixLevel.LEAD) 0.86f else 1f
                                        runCatching { vm.audioEngine.player.volume = vol }
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = if (synthMix == SynthMixLevel.OFF) Icons.Rounded.VolumeOff else Icons.Rounded.GraphicEq,
                                contentDescription = "Synth Mix",
                                tint = if (synthMix == SynthMixLevel.OFF) SpotifyMuted else instrument.accentColor,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = synthMix.label(isEn),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Live Song Progress & Milestone Bar
                val totalDurMs = max(state.durationMs, activeTrack?.durationMs ?: 180_000L).coerceAtLeast(1L)
                val songProgress = (visualSongPosMs / totalDurMs.toFloat()).coerceIn(0f, 1f)
                if (phase == TilesGamePhase.PLAYING || phase == TilesGamePhase.PAUSED) {
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = 0.14f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(songProgress.coerceAtLeast(0.02f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(50))
                                .background(
                                    Brush.horizontalGradient(listOf(instrument.accentColor, Color(0xFFC084FC), Color(0xFFFFD54F)))
                                )
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Score, Stars/Crowns & Lives Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.44f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        repeat(3) { idx ->
                            val earnedStar = idx < starCount
                            val earnedCrown = idx < crownCount
                            Icon(
                                imageVector = if (earnedCrown) Icons.Rounded.EmojiEvents else if (earnedStar) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = null,
                                tint = when {
                                    earnedCrown -> Color(0xFFFF52B5)
                                    earnedStar -> Color(0xFFFFD54F)
                                    else -> Color.White.copy(alpha = 0.30f)
                                },
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "$score",
                            color = Color.White,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.graphicsLayer {
                                scaleX = scorePopScale.value
                                scaleY = scorePopScale.value
                            }
                        )
                        if (combo >= 2) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        when (feverLevel) {
                                            2 -> Brush.horizontalGradient(listOf(Color(0xFFFF52B5), Color(0xFFFFD54F)))
                                            1 -> Brush.horizontalGradient(listOf(Color(0xFF38C6FF), Color(0xFFC084FC)))
                                            else -> Brush.horizontalGradient(listOf(Color(0xFF2EE6A6), instrument.accentColor))
                                        }
                                    )
                                    .padding(horizontal = 10.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                if (feverLevel > 0) {
                                    Icon(Icons.Rounded.LocalFireDepartment, null, tint = Color(0xFF070B14), modifier = Modifier.size(13.dp))
                                }
                                Text(
                                    text = if (feverLevel == 2) "HYPER ×$combo" else if (feverLevel == 1) "FEVER ×$combo" else "COMBO ×$combo",
                                    color = Color(0xFF070B14),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Black
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.44f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (endlessPracticeMode) {
                            Icon(Icons.Rounded.Shield, null, tint = Color(0xFF2EE6A6), modifier = Modifier.size(16.dp))
                            Text(str.t("חופשי", "FREE"), color = Color(0xFF2EE6A6), fontSize = 11.sp, fontWeight = FontWeight.Black)
                        } else {
                            repeat(3) { idx ->
                                val alive = idx < lives
                                val hScale by animateFloatAsState(
                                    targetValue = if (alive) 1f else 0.72f,
                                    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
                                    label = "mt_heart_$idx"
                                )
                                Icon(
                                    imageVector = if (alive) Icons.Rounded.Favorite else Icons.Rounded.HeartBroken,
                                    contentDescription = null,
                                    tint = if (alive) Color(0xFFFF4D6D) else Color.White.copy(alpha = 0.25f),
                                    modifier = Modifier
                                        .size(18.dp)
                                        .graphicsLayer { scaleX = hScale; scaleY = hScale }
                                )
                            }
                        }
                    }
                }

                // Live Synced Lyric Phrase Pill
                if (phase == TilesGamePhase.PLAYING && currentLyricBanner.isNotBlank() && !musicWaitingForTap) {
                    Text(
                        text = currentLyricBanner,
                        color = Color.White.copy(alpha = 0.84f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.38f))
                            .padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }

                if (phase == TilesGamePhase.PLAYING && state.isBusyLoading) {
                    Row(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.52f))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CircularProgressIndicator(color = instrument.accentColor, strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
                        Text(str.t("מסנכרן ומטעין את השיר...", "Syncing & loading song..."), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }

                AnimatedVisibility(
                    visible = phase == TilesGamePhase.PLAYING && musicWaitingForTap,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut()
                ) {
                    Row(
                        modifier = Modifier
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xCC5C1222))
                            .border(1.dp, Color(0xFFFF6B6B), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.MusicOff, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(15.dp))
                        Text(
                            text = str.t("זיוף! לחץ על האריח הבא כדי לחזור לשיר", "Sour note! Tap the next tile to resume"),
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // Floating Judgement Popup ("מושלם! +40", "אקורד זהב!", "זיוף! ♯♭")
            val activePopup = judgementPopup
            if (activePopup != null && (elapsedSec - activePopup.createdAtSec) < 0.62f && phase == TilesGamePhase.PLAYING) {
                val age = ((elapsedSec - activePopup.createdAtSec) / 0.62f).coerceIn(0f, 1f)
                val popY = with(density) { (-44.dp * age).toPx() }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(top = 115.dp)
                        .graphicsLayer {
                            translationY = popY
                            val s = 1.22f - 0.22f * age
                            scaleX = s
                            scaleY = s
                            alpha = (1f - age).coerceIn(0f, 1f)
                        }
                ) {
                    Text(
                        text = activePopup.text,
                        color = activePopup.color,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.Black
                    )
                    if (activePopup.subText.isNotBlank()) {
                        Text(
                            text = activePopup.subText,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // =========================================================
            // READY OVERLAY: INSTRUMENT PICKER + LIKED SONG PICKER + SPEED + START
            // =========================================================
            if (phase == TilesGamePhase.READY) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = str.t("אריחי קסם • Magic Tiles Pro", "Magic Tiles Pro"),
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (usingLikedPlaylist) {
                            str.t(
                                "בחר כלי נגינה ושיר מהאהובים — הסינתיסייזר מנגן איתך חי!",
                                "Pick your lead instrument & Liked Song — play live with the music!"
                            )
                        } else {
                            str.t(
                                "בחר כלי נגינה — הסינתיסייזר מנגן איתך חי ומזייף בפספוס!",
                                "Pick your lead instrument — live synth harmony & sour detune on miss!"
                            )
                        },
                        color = Color(0xFFBBD6FA),
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(14.dp))

                    // 4 Expressive Lead Instrument Chips (tapping plays a live preview chord!)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        items(TilesSynthInstrument.entries.size) { idx ->
                            val inst = TilesSynthInstrument.entries[idx]
                            val sel = instrument == inst
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) inst.accentColor else Color.White.copy(alpha = 0.09f))
                                    .border(1.dp, if (sel) Color.White else inst.accentColor.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    .clickable {
                                        instrument = inst
                                        synthEngine.currentInstrument = inst
                                        synthEngine.playNote(523.25, 329.63, isGolden = true)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.GraphicEq,
                                    null,
                                    tint = if (sel) Color(0xFF050812) else inst.accentColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = inst.label(isEn),
                                    color = if (sel) Color(0xFF050812) else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }

                    // Liked Songs Quick Picker (pick any Liked Song to play right now!)
                    if (likedPool.size >= 2) {
                        Spacer(Modifier.height(10.dp))
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp)
                        ) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.White.copy(alpha = 0.12f))
                                        .clickable {
                                            val shuf = likedPool.shuffled()
                                            vm.playTrack(shuf.first(), shuf, autoPlay = false)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Rounded.Shuffle, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(14.dp))
                                    Text(str.t("אקראי", "Shuffle"), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            items(min(likedPool.size, 10)) { idx ->
                                val trk = likedPool[idx]
                                val sel = activeTrack?.id == trk.id
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (sel) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.42f))
                                        .border(1.dp, if (sel) instrument.accentColor else Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                                        .clickable {
                                            vm.playTrack(trk, likedPool, autoPlay = false)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Rounded.MusicNote, null, tint = if (sel) instrument.accentColor else SpotifySubtle, modifier = Modifier.size(13.dp))
                                    Text(
                                        text = trk.title.take(18),
                                        color = Color.White,
                                        fontSize = 11.5.sp,
                                        fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Speed Mode + Endless Practice Mode Row
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        TilesSpeedMode.entries.forEach { mode ->
                            val sel = speedMode == mode
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (sel) Color(0xFF38C6FF) else Color.White.copy(alpha = 0.10f))
                                    .border(1.dp, if (sel) Color.White else Color.White.copy(alpha = 0.22f), RoundedCornerShape(50))
                                    .clickable { speedMode = mode }
                                    .padding(horizontal = 11.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Rounded.Speed, null, tint = if (sel) Color(0xFF050812) else Color(0xFF38C6FF), modifier = Modifier.size(14.dp))
                                Text(mode.label(isEn), color = if (sel) Color(0xFF050812) else Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                            }
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (endlessPracticeMode) Color(0xFF2EE6A6) else Color.White.copy(alpha = 0.10f))
                                .border(1.dp, if (endlessPracticeMode) Color.White else Color(0xFF2EE6A6).copy(alpha = 0.45f), RoundedCornerShape(50))
                                .clickable { endlessPracticeMode = !endlessPracticeMode }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Rounded.Shield, null, tint = if (endlessPracticeMode) Color(0xFF050812) else Color(0xFF2EE6A6), modifier = Modifier.size(14.dp))
                            Text(
                                text = if (endlessPracticeMode) str.t("חופשי", "Free") else str.t("3 חיים", "3 Lives"),
                                color = if (endlessPracticeMode) Color(0xFF050812) else Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    Spacer(Modifier.height(26.dp))

                    // Signature Glowing "START / התחל" Tile
                    Box(
                        modifier = Modifier
                            .width(126.dp)
                            .height(162.dp)
                            .graphicsLayer { scaleX = startPulse; scaleY = startPulse }
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.verticalGradient(
                                    listOf(instrument.accentColor, Color(0xFF5D6BFF), Color(0xFFC084FC))
                                )
                            )
                            .border(2.5.dp, Color.White.copy(alpha = 0.92f), RoundedCornerShape(22.dp))
                            .clickable { startFromTap(1) },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.MusicNote, null, tint = Color(0xFF050914), modifier = Modifier.size(38.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = str.t("התחל", "START"),
                                color = Color(0xFF050914),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = str.t("לחץ לנגן", "TAP TO PLAY"),
                                color = Color(0xFF050914).copy(alpha = 0.78f),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }
            }

            // =========================================================
            // PAUSED OVERLAY (ALLOWS SWITCHING INSTRUMENT MID-SONG!)
            // =========================================================
            AnimatedVisibility(
                visible = phase == TilesGamePhase.PAUSED,
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .border(1.dp, instrument.accentColor.copy(alpha = 0.60f), RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xEE0D1326))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(str.t("המשחק מושהה", "Game Paused"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(TilesSynthInstrument.entries.size) { idx ->
                                val inst = TilesSynthInstrument.entries[idx]
                                val sel = instrument == inst
                                FilterChip(
                                    selected = sel,
                                    onClick = {
                                        instrument = inst
                                        synthEngine.currentInstrument = inst
                                        synthEngine.playNote(523.25, 329.63)
                                    },
                                    label = { Text(inst.label(isEn), fontSize = 11.5.sp) }
                                )
                            }
                        }
                        Button(
                            onClick = {
                                phase = TilesGamePhase.PLAYING
                                if (!musicWaitingForTap) ensureLikedMusicPlaying()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = instrument.accentColor, contentColor = Color(0xFF050812)),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("המשך לנגן", "Resume Playing"), fontWeight = FontWeight.Black)
                        }
                        OutlinedButton(
                            onClick = { resetAndPrepareReady() },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth().height(42.dp)
                        ) {
                            Text(str.t("התחל מחדש", "Restart"), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // =========================================================
            // GAME OVER GLASS RESULTS CARD
            // =========================================================
            AnimatedVisibility(
                visible = phase == TilesGamePhase.GAME_OVER,
                enter = fadeIn(tween(240)) + scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy)),
                exit = fadeOut() + scaleOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                val totalAttempts = (perfectCount + greatCount + missCount).coerceAtLeast(1)
                val accuracyPct = (((perfectCount + greatCount).toFloat() / totalAttempts.toFloat()) * 100f).roundToInt()
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .border(
                            1.5.dp,
                            Brush.linearGradient(listOf(instrument.accentColor, Color(0xFFFF52B5), Color(0xFFFFD54F))),
                            RoundedCornerShape(26.dp)
                        ),
                    shape = RoundedCornerShape(26.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xEE0D1326))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            repeat(3) { idx ->
                                val lit = idx < starCount
                                Icon(
                                    imageVector = if (lit) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                    contentDescription = null,
                                    tint = if (lit) Color(0xFFFFD54F) else Color.White.copy(alpha = 0.28f),
                                    modifier = Modifier.size(if (idx == 1) 42.dp else 32.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = str.t("סוף הסיבוב!", "Song Paused — Game Over"),
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "$score",
                            color = instrument.accentColor,
                            fontSize = 44.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = str.t("שיא אישי: $bestScore", "All-Time Best: $bestScore"),
                            color = Color(0xFFFFD54F),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold
                        )

                        Spacer(Modifier.height(14.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .padding(vertical = 12.dp, horizontal = 10.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$maxCombo", color = Color(0xFFC084FC), fontSize = 18.sp, fontWeight = FontWeight.Black)
                                Text(str.t("רצף שיא", "Max Combo"), color = SpotifySubtle, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$accuracyPct%", color = Color(0xFF2EE6A6), fontSize = 18.sp, fontWeight = FontWeight.Black)
                                Text(str.t("דיוק", "Accuracy"), color = SpotifySubtle, fontSize = 11.sp)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("$perfectCount", color = instrument.accentColor, fontSize = 18.sp, fontWeight = FontWeight.Black)
                                Text(str.t("מושלם", "Perfect"), color = SpotifySubtle, fontSize = 11.sp)
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        Button(
                            onClick = { resetAndPrepareReady() },
                            colors = ButtonDefaults.buttonColors(containerColor = instrument.accentColor, contentColor = Color(0xFF050812)),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("שחק שוב!", "Play Again!"), fontWeight = FontWeight.Black, fontSize = 15.sp)
                        }

                        Spacer(Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = {
                                vm.skipNext()
                                resetAndPrepareReady()
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(19.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("עבור לשיר הבא מהאהובים", "Switch to Next Liked Song"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
