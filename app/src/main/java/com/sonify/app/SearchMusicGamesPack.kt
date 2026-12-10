@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

// =====================================================================
// MAGIC TILES PRO — REAL PCM WAVEFORM + YIN PITCH-LOCKED SYNTH ENGINE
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
    val minOnsetGapMs: Long,
    val fluxThresholdMult: Float
) {
    NORMAL("רגיל", "Normal", 1560f, 270L, 1.52f),
    FAST("מהיר", "Fast", 1220f, 195L, 1.35f),
    INSANE("מטורף", "Insane", 950f, 140L, 1.20f);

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
    BALANCED("מאוזן", "Balanced", 0.78f),
    LEAD("מוביל", "Lead", 1.15f),
    SUBTLE("עדין", "Subtle", 0.45f),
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
    val syncLabelHe: String,
    val syncLabelEn: String
) {
    fun syncLabel(isEn: Boolean): String = if (isEn) syncLabelEn else syncLabelHe
}

/**
 * A single REAL musical onset extracted directly from the song's decoded PCM audio!
 */
private data class RealAudioOnsetEvent(
    val timeMs: Long,
    val durationMs: Long,       // > 0 if energy remains sustained (LONG_HOLD)
    val strength: Float,        // 0..1 relative onset peak loudness
    val pitchHz: Double,        // 0.0 if purely percussive, else EXACT YIN-detected f0 quantized to semitone!
    val midiNote: Int,          // -1 if percussive, else true MIDI note (42..84)
    val pitchConfidence: Float, // 0..1 YIN periodicity confidence
    val isHeavyPeak: Boolean    // True on loud chorus/bass drops -> GOLDEN tile
)

private data class RealAudioAnalysisSnapshot(
    val trackId: String,
    val onsets: List<RealAudioOnsetEvent>,
    val energyTimeline: FloatArray, // 50 Hz (every 20 ms) normalized real song energy for live equalizer!
    val timelineStartMs: Long,
    val decodedUpToMs: Long,
    val isComplete: Boolean
)

private class SyncedBeatTile(
    val id: Long,
    val lane: Int,                // 0..3 mapped directly from real pitch height!
    val hitTimeMs: Long,          // Exact millisecond of the real onset in the song
    val durationMs: Long,         // Exact sustain duration for LONG_HOLD tiles
    val kind: TileKind,
    val melodyFreqHz: Double,     // EXACT real frequency from the song (0.0 if percussive/unpitched!)
    val pitchConfidence: Float,   // >= 0.42f -> play real pitch-matched synth; < 0.42f -> tactile percussion only!
    val noteLabel: String = "",   // e.g. "לה" / "A4" on confirmed melodic hits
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
    var depth: Float,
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

private fun midiToHzGlobal(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

private fun hzToNearestMidi(freqHz: Double): Int {
    if (freqHz <= 40.0) return -1
    val raw = 69.0 + 12.0 * (ln(freqHz / 440.0) / ln(2.0))
    return raw.roundToInt().coerceIn(36, 92)
}

private fun formatMidiLabel(midi: Int, isEn: Boolean): String {
    if (midi < 0) return ""
    val enNames = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    val heNames = arrayOf("דו", "דו♯", "רה", "רה♯", "מי", "פה", "פה♯", "סול", "סול♯", "לה", "לה♯", "סי")
    val pc = ((midi % 12) + 12) % 12
    val oct = (midi / 12) - 1
    return if (isEn) "${enNames[pc]}$oct" else heNames[pc]
}

// =====================================================================
// 1. ZERO-LATENCY STREAMING POLYPHONIC SYNTHESIZER
//    - Plays ONLY REAL EXTRACTED PITCHES (zero random out-of-key notes!)
//    - Plays crisp non-pitched tactile percussion on drums/unpitched hits
//    - Fires unmistakable sour off-key detune ("זיוף") on mistakes!
// =====================================================================

private class MagicTilesPolySynthEngine {
    companion object {
        private const val SAMPLE_RATE = 24000
        private const val MAX_VOICES = 18
        private const val CHUNK_FRAMES = 256
        private const val REVERB_LEN = 5400
    }

    private class SynthVoice {
        @Volatile var active = false
        var tagId: Long = 0L
        var instrument = TilesSynthInstrument.GRAND_PIANO
        var isSour = false
        var isCrash = false
        var isTactileClick = false
        var sustained = false
        var released = false

        var freqHz = 440.0
        var gain = 0.20f
        var phase1 = 0.0
        var phase2 = 0.0
        var phase3 = 0.0
        var phaseSub = 0.0
        var ageSec = 0.0
        var releaseAgeSec = 0.0
        var releaseStartEnv = 0.0
        var maxDurationSec = 0.50
        var noiseSeed = 1234567
    }

    private val voices = Array(MAX_VOICES) { SynthVoice() }
    private val voiceLock = Any()
    private val running = AtomicBoolean(false)
    private var audioThread: Thread? = null
    private var reverbBuf = FloatArray(REVERB_LEN)
    private var reverbIdx = 0

    @Volatile var currentInstrument: TilesSynthInstrument = TilesSynthInstrument.GRAND_PIANO
    @Volatile var masterGainScale: Float = SynthMixLevel.BALANCED.gainScale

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
                                if (v.isTactileClick) {
                                    // Ultra-clean pitch-neutral rhythmic snap (blends with ANY song & key!)
                                    val p = (v.ageSec / v.maxDurationSec).coerceIn(0.0, 1.0)
                                    env = min(1.0, p / 0.05) * (1.0 - p).pow(2.4)
                                    if (p >= 1.0) {
                                        v.active = false
                                        continue
                                    }
                                    v.noiseSeed = v.noiseSeed * 1664525 + 1013904223
                                    val n = ((v.noiseSeed ushr 16) and 0xFFFF) / 32768.0 - 1.0
                                    val bodyF = 180.0 * (1.0 - 0.55 * p)
                                    v.phase1 += twoPi * bodyF * dt
                                    val clickSample = 0.55 * sin(v.phase1) + 0.45 * n * exp(-v.ageSec * 85.0)
                                    mix += clickSample * env * v.gain
                                    continue
                                } else if (v.isSour) {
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
                                        val holdBody = 0.70 + 0.30 * exp(-v.ageSec * 2.4)
                                        env = att * holdBody
                                        if (v.ageSec > 3.2) {
                                            v.released = true
                                            v.releaseStartEnv = env
                                            v.releaseAgeSec = 0.0
                                        }
                                    } else {
                                        v.releaseAgeSec += dt
                                        val rp = (v.releaseAgeSec / 0.22).coerceIn(0.0, 1.0)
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
                                        TilesSynthInstrument.GRAND_PIANO -> 1.80
                                        TilesSynthInstrument.LOFI_KEYS -> 1.55
                                        TilesSynthInstrument.NEON_LEAD -> 1.40
                                    }
                                    env = att * (1.0 - p).pow(decPower)
                                    if (p >= 1.0) {
                                        v.active = false
                                        continue
                                    }
                                }

                                val sampleVal: Double = if (v.isSour) {
                                    val p = (v.ageSec / v.maxDurationSec).coerceIn(0.0, 1.0)
                                    val sag = if (v.isCrash) (1.0 - 0.30 * p * p) else (1.0 - 0.13 * p + 0.02 * sin(twoPi * 15.0 * p))
                                    val f1 = v.freqHz * 1.082 * sag
                                    val f2 = v.freqHz * 1.142 * sag
                                    val f3 = v.freqHz * 1.442 * sag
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
                                    val vibrato = if (v.sustained && v.ageSec > 0.14) {
                                        1.0 + 0.0048 * sin(twoPi * 5.4 * v.ageSec)
                                    } else 1.0
                                    val f = v.freqHz * vibrato
                                    when (v.instrument) {
                                        TilesSynthInstrument.GRAND_PIANO -> {
                                            v.phase1 += twoPi * f * dt
                                            v.phase2 += twoPi * (f * 2.001) * dt
                                            v.phase3 += twoPi * (f * 3.003) * dt
                                            val brightDecay = exp(-v.ageSec * 6.0)
                                            var hammer = 0.0
                                            if (v.ageSec < 0.012) {
                                                v.noiseSeed = v.noiseSeed * 1664525 + 1013904223
                                                val n = ((v.noiseSeed ushr 16) and 0xFFFF) / 32768.0 - 1.0
                                                hammer = n * (1.0 - v.ageSec / 0.012) * 0.22
                                            }
                                            0.64 * sin(v.phase1) +
                                                0.24 * sin(v.phase2) * (0.42 + 0.58 * brightDecay) +
                                                0.10 * sin(v.phase3) * brightDecay +
                                                hammer
                                        }
                                        TilesSynthInstrument.NEON_LEAD -> {
                                            v.phase1 += twoPi * (f * 0.9965) * dt
                                            v.phase2 += twoPi * (f * 1.0035) * dt
                                            v.phase3 += twoPi * (f * 2.0) * dt
                                            val s1 = sin(v.phase1) + 0.42 * sin(v.phase1 * 2.0) + 0.18 * sin(v.phase1 * 3.0)
                                            val s2 = sin(v.phase2) + 0.42 * sin(v.phase2 * 2.0) + 0.18 * sin(v.phase2 * 3.0)
                                            val sweep = 0.45 + 0.55 * exp(-v.ageSec * 4.5)
                                            0.36 * (s1 + s2) * sweep + 0.20 * sin(v.phase3) * sweep
                                        }
                                        TilesSynthInstrument.CRYSTAL_HARP -> {
                                            v.phase1 += twoPi * f * dt
                                            v.phase2 += twoPi * (f * 2.0) * dt
                                            v.phase3 += twoPi * (f * 4.0) * dt
                                            val sparkle = exp(-v.ageSec * 8.0)
                                            0.68 * sin(v.phase1) +
                                                0.22 * sin(v.phase2) * (0.35 + 0.65 * sparkle) +
                                                0.10 * sin(v.phase3) * sparkle
                                        }
                                        TilesSynthInstrument.LOFI_KEYS -> {
                                            v.phase1 += twoPi * f * dt
                                            v.phase2 += twoPi * (f * 2.0) * dt
                                            v.phase3 += twoPi * (f * 7.0) * dt
                                            val tine = exp(-v.ageSec * 18.0)
                                            val trem = 0.88 + 0.12 * sin(twoPi * 5.0 * v.ageSec)
                                            (0.76 * sin(v.phase1) + 0.16 * sin(v.phase2) + 0.14 * sin(v.phase3) * tine) * trem
                                        }
                                    }
                                }

                                mix += sampleVal * env * v.gain
                            }
                        }

                        val delayed = reverbBuf[reverbIdx].toDouble()
                        val wet = mix + delayed * 0.24
                        reverbBuf[reverbIdx] = (mix * 0.40 + delayed * 0.34).toFloat().coerceIn(-1.2f, 1.2f)
                        reverbIdx = (reverbIdx + 1) % REVERB_LEN

                        val limited = tanh(wet * 0.90)
                        pcmChunk[s] = (limited * 0.86 * Short.MAX_VALUE).roundToInt()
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
        for (v in voices) {
            if (!v.active) return v
        }
        return voices.maxByOrNull { it.ageSec } ?: voices[0]
    }

    /**
     * Plays an authentic note locked to the REAL extracted pitch of the song,
     * OR a crisp pitch-neutral rhythmic snap when the hit is purely percussive / unpitched!
     */
    fun playRealMatchedHit(
        realPitchHz: Double,
        pitchConfidence: Float,
        isGolden: Boolean = false,
        sustainTagId: Long = 0L
    ) {
        val scale = masterGainScale
        if (scale <= 0.01f) return

        // If no confident real pitch was extracted (drum hit or un-analyzed stream), play ONLY a crisp
        // non-pitched tactile percussion accent so it NEVER clashes with the real song's melody!
        if (realPitchHz <= 80.0 || pitchConfidence < 0.42f) {
            synchronized(voiceLock) {
                val clk = allocateVoice()
                clk.active = true
                clk.tagId = 0L
                clk.isSour = false
                clk.isCrash = false
                clk.isTactileClick = true
                clk.sustained = false
                clk.released = false
                clk.gain = (if (isGolden) 0.24f else 0.17f) * scale
                clk.phase1 = 0.0
                clk.ageSec = 0.0
                clk.maxDurationSec = if (isGolden) 0.075 else 0.055
                clk.noiseSeed = (System.nanoTime() and 0x7FFFFFFFL).toInt()
            }
            return
        }

        val inst = currentInstrument
        // Blend smoothly by pitch confidence so stronger vocal/melody notes ring clearer
        val confWeight = ((pitchConfidence - 0.35f) / 0.65f).coerceIn(0.45f, 1.0f)
        val baseGain = (if (isGolden) 0.25f else 0.19f) * scale * confWeight
        val dur = if (isGolden) 0.72 else 0.46

        synchronized(voiceLock) {
            val main = allocateVoice()
            main.active = true
            main.tagId = sustainTagId
            main.instrument = inst
            main.isSour = false
            main.isCrash = false
            main.isTactileClick = false
            main.sustained = sustainTagId != 0L
            main.released = false
            main.freqHz = realPitchHz.coerceIn(110.0, 1320.0)
            main.gain = baseGain
            main.phase1 = 0.0
            main.phase2 = 0.0
            main.phase3 = 0.0
            main.phaseSub = 0.0
            main.ageSec = 0.0
            main.releaseAgeSec = 0.0
            main.maxDurationSec = dur
            main.noiseSeed = (System.nanoTime() and 0x7FFFFFFFL).toInt()

            // Golden hits add a pure octave shimmer (always 100% consonant with ANY chord!)
            if (isGolden) {
                val oct = allocateVoice()
                oct.active = true
                oct.tagId = 0L
                oct.instrument = TilesSynthInstrument.CRYSTAL_HARP
                oct.isSour = false
                oct.isCrash = false
                oct.isTactileClick = false
                oct.sustained = false
                oct.released = false
                oct.freqHz = (realPitchHz * 2.0).coerceAtMost(2093.0)
                oct.gain = baseGain * 0.32f
                oct.phase1 = 0.0
                oct.phase2 = 0.0
                oct.phase3 = 0.0
                oct.phaseSub = 0.0
                oct.ageSec = 0.0
                oct.maxDurationSec = 0.52
            }
        }
    }

    fun playInstrumentPreview(inst: TilesSynthInstrument) {
        currentInstrument = inst
        playRealMatchedHit(realPitchHz = 440.0, pitchConfidence = 0.95f, isGolden = true)
    }

    fun releaseHeldNote(tagId: Long) {
        if (tagId == 0L) return
        synchronized(voiceLock) {
            for (v in voices) {
                if (v.active && v.sustained && v.tagId == tagId && !v.released) {
                    v.released = true
                    v.releaseAgeSec = 0.0
                    v.releaseStartEnv = 0.72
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
                    v.releaseStartEnv = 0.60
                }
            }
        }
    }

    fun triggerSourClunker(refFreqHz: Double, isGameOverCrash: Boolean) {
        synchronized(voiceLock) {
            for (v in voices) {
                if (v.active && v.sustained && !v.isSour) {
                    v.released = true
                    v.releaseAgeSec = 0.0
                    v.releaseStartEnv = 0.25
                }
            }
            val sour = allocateVoice()
            sour.active = true
            sour.tagId = 0L
            sour.isSour = true
            sour.isCrash = isGameOverCrash
            sour.isTactileClick = false
            sour.sustained = false
            sour.released = false
            sour.freqHz = (if (refFreqHz > 90.0) refFreqHz else 293.66).coerceIn(170.0, 520.0)
            sour.gain = if (isGameOverCrash) 0.54f else 0.42f
            sour.phase1 = 0.0
            sour.phase2 = 0.0
            sour.phase3 = 0.0
            sour.phaseSub = 0.0
            sour.ageSec = 0.0
            sour.maxDurationSec = if (isGameOverCrash) 0.56 else 0.34
        }
    }
}

// =====================================================================
// 2. REAL PCM AUDIO WAVEFORM & YIN PITCH ANALYZER (MediaExtractor + MediaCodec)
//    Decodes the ACTUAL playing audio into exact onset times, sustain durations,
//    real YIN fundamental pitches (Hz/MIDI), and real 50Hz energy envelope!
// =====================================================================

private object RealAudioWaveAnalyzer {
    private val completedCache = ConcurrentHashMap<String, RealAudioAnalysisSnapshot>()

    fun getCached(trackId: String): RealAudioAnalysisSnapshot? = completedCache[trackId]

    private fun findLocalOfflineAudioFile(context: Context, trackId: String): File? {
        if (trackId.isBlank()) return null
        val dirs = listOf(context.filesDir, context.cacheDir)
        for (root in dirs) {
            val found = runCatching {
                root.walkTopDown().maxDepth(3).firstOrNull { f ->
                    f.isFile &&
                        f.length() > 32_768L &&
                        f.name.startsWith(trackId) &&
                        (f.name.endsWith(".m4a", true) ||
                            f.name.endsWith(".mp3", true) ||
                            f.name.endsWith(".opus", true) ||
                            f.name.endsWith(".webm", true) ||
                            f.name.endsWith(".ogg", true) ||
                            f.name.endsWith(".aac", true) ||
                            f.name.endsWith(".wav", true))
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    /**
     * Fast YIN autocorrelation pitch detector with parabolic sub-sample interpolation.
     * Returns Pair(quantizedFreqHz, confidence 0..1) directly from the real song PCM!
     */
    private fun detectYinPitchHz(samples: FloatArray, sampleRate: Int): Pair<Double, Float> {
        val dsLen = samples.size / 2
        if (dsLen < 256) return 0.0 to 0f
        val ds = FloatArray(dsLen) { samples[it * 2] }
        val fs = sampleRate / 2.0
        val lagMin = max(4, (fs / 880.0).toInt())
        val lagMax = min(dsLen / 2 - 1, (fs / 98.0).toInt())
        if (lagMax <= lagMin + 2) return 0.0 to 0f
        val window = dsLen / 2

        // Check signal energy first so silent gaps never invent bogus pitch
        var energy = 0.0
        for (i in 0 until window) energy += ds[i] * ds[i]
        if (energy / window < 0.00025) return 0.0 to 0f

        val diff = DoubleArray(lagMax + 1)
        for (tau in 1..lagMax) {
            var sum = 0.0
            for (j in 0 until window) {
                val d = ds[j] - ds[j + tau]
                sum += d * d
            }
            diff[tau] = sum
        }

        val cmnd = DoubleArray(lagMax + 1) { 1.0 }
        var running = 0.0
        for (tau in 1..lagMax) {
            running += diff[tau]
            cmnd[tau] = if (running > 1e-9) (diff[tau] * tau / running) else 1.0
        }

        var bestTau = -1
        var bestVal = 1.0
        var tau = lagMin
        while (tau < lagMax) {
            if (cmnd[tau] < 0.36) {
                while (tau + 1 < lagMax && cmnd[tau + 1] < cmnd[tau]) tau++
                bestTau = tau
                bestVal = cmnd[tau]
                break
            }
            tau++
        }
        if (bestTau < 0) {
            for (k in lagMin until lagMax) {
                if (cmnd[k] < bestVal) {
                    bestVal = cmnd[k]
                    bestTau = k
                }
            }
        }
        if (bestTau <= 0 || bestVal > 0.56) return 0.0 to 0f

        var refined = bestTau.toDouble()
        if (bestTau in 2 until lagMax) {
            val s0 = cmnd[bestTau - 1]
            val s1 = cmnd[bestTau]
            val s2 = cmnd[bestTau + 1]
            val denom = 2.0 * (2.0 * s1 - s2 - s0)
            if (abs(denom) > 1e-9) {
                refined += (s2 - s0) / denom
            }
        }
        val rawFreq = fs / refined
        if (rawFreq !in 95.0..920.0) return 0.0 to 0f
        val midi = hzToNearestMidi(rawFreq)
        val quantizedHz = midiToHzGlobal(midi)
        val conf = (1.0 - bestVal).toFloat().coerceIn(0f, 1f)
        return quantizedHz to conf
    }

    /**
     * Progressively decodes the ACTUAL audio stream/file from [startFromMs] onward,
     * invoking [onSnapshot] every ~6 seconds of audio analyzed so tiles lock onto the real song
     * within a fraction of a second!
     */
    suspend fun analyzeAudioProgressively(
        context: Context,
        track: Track,
        activePlayerUri: Uri?,
        startFromMs: Long,
        onSnapshot: (RealAudioAnalysisSnapshot) -> Unit
    ) = withContext(Dispatchers.IO) {
        completedCache[track.id]?.let { cached ->
            if (cached.timelineStartMs <= startFromMs + 1000L && cached.onsets.size >= 12) {
                onSnapshot(cached)
                return@withContext
            }
        }

        // Resolve best local or streaming URI for MediaExtractor
        val offlineFile = findLocalOfflineAudioFile(context, track.id)
        val resolvedUri: Uri? = when {
            offlineFile != null -> Uri.fromFile(offlineFile)
            !track.localUri.isNullOrBlank() -> runCatching { Uri.parse(track.localUri) }.getOrNull()
            activePlayerUri != null -> activePlayerUri
            else -> null
        }
        if (resolvedUri == null) return@withContext

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val scheme = resolvedUri.scheme.orEmpty().lowercase()
            if (scheme == "http" || scheme == "https") {
                val headers = mapOf(
                    "User-Agent" to "com.google.android.youtube/19.29.37 (Linux; U; Android 14)",
                    "Accept" to "*/*"
                )
                extractor.setDataSource(resolvedUri.toString(), headers)
            } else {
                extractor.setDataSource(context, resolvedUri, null)
            }

            var audioTrackIdx = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || audioFormat == null) return@withContext

            extractor.selectTrack(audioTrackIdx)
            val seekUs = (startFromMs - 400L).coerceAtLeast(0L) * 1000L
            if (seekUs > 0L) {
                extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext
            val sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 96000)
            } else 44100
            val channels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else 2

            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(audioFormat, null, null, 0)
                start()
            }

            val hopSamples = max(128, sampleRate / 50) // 20ms frame resolution (50 Hz)
            val pitchWindowSize = min(2048, max(1024, (sampleRate * 0.036).toInt()))

            // Frame feature buffers (each entry = 20ms of REAL decoded song!)
            val frameTimesMs = ArrayList<Long>(8000)
            val frameRms = ArrayList<Float>(8000)
            val frameFlux = ArrayList<Float>(8000)
            val framePitchHz = ArrayList<Double>(8000)
            val framePitchConf = ArrayList<Float>(8000)

            val monoAccum = FloatArray(hopSamples)
            var monoCount = 0
            val pitchRing = FloatArray(pitchWindowSize)
            var pitchRingPos = 0
            var prevSample = 0f
            var prevRms = 0f
            var prevHf = 0f
            var currentPcmTimeMs = max(0L, extractor.sampleTime / 1000L)
            var firstFrameTimeMs = -1L

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastEmitFrameCount = 0
            val maxAnalyzeEndMs = startFromMs + 300_000L // Up to 5 minutes of real audio

            fun extractOnsetsFromFrames(isFinal: Boolean): RealAudioAnalysisSnapshot {
                val n = frameTimesMs.size
                val energyArr = FloatArray(n) { frameRms[it] }
                if (n < 16) {
                    return RealAudioAnalysisSnapshot(
                        trackId = track.id,
                        onsets = emptyList(),
                        energyTimeline = energyArr,
                        timelineStartMs = if (firstFrameTimeMs >= 0L) firstFrameTimeMs else startFromMs,
                        decodedUpToMs = frameTimesMs.lastOrNull() ?: startFromMs,
                        isComplete = isFinal
                    )
                }

                // Compute global peak RMS for loudness normalization
                var globalMaxRms = 0.05f
                for (i in 0 until n) if (frameRms[i] > globalMaxRms) globalMaxRms = frameRms[i]

                val detected = ArrayList<RealAudioOnsetEvent>(n / 10)
                var lastOnsetMs = -1000L

                // Local adaptive peak picking (110ms minimum resolution so fast/insane modes can slice cleanly)
                for (i in 4 until (n - 3)) {
                    val f = frameFlux[i]
                    if (f < 0.008f) continue
                    // Must be a strict local maximum in a 5-frame window
                    if (f < frameFlux[i - 1] || f < frameFlux[i + 1] || f < frameFlux[i - 2] || f < frameFlux[i + 2]) continue

                    // Adaptive local mean over surrounding ~400ms (20 frames)
                    val wStart = max(0, i - 10)
                    val wEnd = min(n - 1, i + 10)
                    var localSum = 0f
                    for (k in wStart..wEnd) localSum += frameFlux[k]
                    val localMean = localSum / (wEnd - wStart + 1).toFloat()

                    val rmsNorm = (frameRms[i] / globalMaxRms).coerceIn(0f, 1f)
                    if (f < localMean * 1.28f + 0.006f || rmsNorm < 0.14f) continue

                    val tMs = frameTimesMs[i]
                    if (tMs - lastOnsetMs < 115L) continue
                    lastOnsetMs = tMs

                    // Pick the strongest pitch confidence in [i..i+2] (skipping initial 20ms drum transient)
                    var bestPitch = 0.0
                    var bestConf = 0f
                    for (k in i..min(n - 1, i + 2)) {
                        if (framePitchConf[k] > bestConf) {
                            bestConf = framePitchConf[k]
                            bestPitch = framePitchHz[k]
                        }
                    }

                    // Measure real sustain duration after onset!
                    val peakRms = max(frameRms[i], frameRms[min(n - 1, i + 1)])
                    var holdFrames = 0
                    for (k in (i + 2) until min(n, i + 65)) {
                        if (frameRms[k] >= peakRms * 0.58f && frameFlux[k] < f * 0.85f) {
                            holdFrames++
                        } else {
                            break
                        }
                    }
                    val sustainMs = if (holdFrames >= 19) (holdFrames * 20L).coerceIn(380L, 1450L) else 0L
                    val strength = ((f / (localMean + 0.02f)) * 0.35f + rmsNorm * 0.55f).coerceIn(0f, 1f)
                    val midi = if (bestPitch > 80.0 && bestConf >= 0.42f) hzToNearestMidi(bestPitch) else -1

                    detected.add(
                        RealAudioOnsetEvent(
                            timeMs = tMs,
                            durationMs = sustainMs,
                            strength = strength,
                            pitchHz = if (midi >= 0) bestPitch else 0.0,
                            midiNote = midi,
                            pitchConfidence = bestConf,
                            isHeavyPeak = rmsNorm >= 0.78f && strength >= 0.76f
                        )
                    )
                }

                return RealAudioAnalysisSnapshot(
                    trackId = track.id,
                    onsets = detected,
                    energyTimeline = energyArr,
                    timelineStartMs = if (firstFrameTimeMs >= 0L) firstFrameTimeMs else startFromMs,
                    decodedUpToMs = frameTimesMs.lastOrNull() ?: startFromMs,
                    isComplete = isFinal
                )
            }

            while (!outputDone && currentCoroutineContext().isActive) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val ptsUs = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                                extractor.advance()
                                if (ptsUs / 1000L > maxAnalyzeEndMs) {
                                    inputDone = true
                                }
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        val totalShorts = shortBuf.remaining()
                        val frameStartPtsMs = info.presentationTimeUs / 1000L
                        if (frameTimesMs.isEmpty()) currentPcmTimeMs = frameStartPtsMs

                        var sIdx = 0
                        while (sIdx + channels <= totalShorts) {
                            var mono = 0f
                            for (ch in 0 until channels) {
                                mono += shortBuf.get(sIdx + ch).toFloat() / 32768f
                            }
                            mono /= channels.toFloat()
                            sIdx += channels

                            monoAccum[monoCount++] = mono
                            pitchRing[pitchRingPos] = mono
                            pitchRingPos = (pitchRingPos + 1) % pitchWindowSize

                            if (monoCount >= hopSamples) {
                                // Compute 20ms frame RMS + high-frequency attack energy
                                var sumSq = 0f
                                var sumHf = 0f
                                for (k in 0 until hopSamples) {
                                    val x = monoAccum[k]
                                    sumSq += x * x
                                    sumHf += abs(x - prevSample)
                                    prevSample = x
                                }
                                val rms = sqrt((sumSq / hopSamples).toDouble()).toFloat()
                                val hf = sumHf / hopSamples
                                val dRms = max(0f, rms - prevRms)
                                val dHf = max(0f, hf - prevHf)
                                val flux = dRms + 0.65f * dHf
                                prevRms = prevRms * 0.55f + rms * 0.45f
                                prevHf = prevHf * 0.55f + hf * 0.45f

                                // Run fast YIN pitch only on frames with meaningful onset or loudness!
                                var pHz = 0.0
                                var pConf = 0f
                                if (rms > 0.045f && (flux > 0.008f || frameTimesMs.size % 3 == 0)) {
                                    val orderedWin = FloatArray(pitchWindowSize)
                                    val tailLen = pitchWindowSize - pitchRingPos
                                    System.arraycopy(pitchRing, pitchRingPos, orderedWin, 0, tailLen)
                                    if (pitchRingPos > 0) {
                                        System.arraycopy(pitchRing, 0, orderedWin, tailLen, pitchRingPos)
                                    }
                                    val (hz, cf) = detectYinPitchHz(orderedWin, sampleRate)
                                    pHz = hz
                                    pConf = cf
                                }

                                if (firstFrameTimeMs < 0L) firstFrameTimeMs = currentPcmTimeMs
                                frameTimesMs.add(currentPcmTimeMs)
                                frameRms.add(rms)
                                frameFlux.add(flux)
                                framePitchHz.add(pHz)
                                framePitchConf.add(pConf)

                                currentPcmTimeMs += 20L
                                monoCount = 0
                            }
                        }

                        // Progressive emission: first chunk after ~6s decoded (300 frames), then every ~12s (600 frames)!
                        val nextEmitThreshold = if (lastEmitFrameCount == 0) 300 else lastEmitFrameCount + 600
                        if (frameTimesMs.size >= nextEmitThreshold) {
                            lastEmitFrameCount = frameTimesMs.size
                            val snap = extractOnsetsFromFrames(isFinal = false)
                            onSnapshot(snap)
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || currentPcmTimeMs > maxAnalyzeEndMs) {
                        outputDone = true
                    }
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    outputDone = true
                }
            }

            if (frameTimesMs.size >= 25 && currentCoroutineContext().isActive) {
                val finalSnap = extractOnsetsFromFrames(isFinal = true)
                if (startFromMs <= 2000L && finalSnap.onsets.size >= 12) {
                    completedCache[track.id] = finalSnap
                }
                onSnapshot(finalSnap)
            }
        } catch (_: Throwable) {
            // Gracefully fall back to BPM+Lyrics engine without crashing or playing fake notes
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Converts REAL audio onsets into playable 4-lane Magic Tiles where:
     * - Lane 0..3 mirrors the ACTUAL rising/falling pitch contour of the song!
     * - Each melodic tile carries its REAL extracted pitch Hz & note name!
     * - Long sustained energy segments become REAL LONG_HOLD tiles!
     */
    fun buildTilesFromRealAudio(
        snapshot: RealAudioAnalysisSnapshot,
        startFromMs: Long,
        speedMode: TilesSpeedMode,
        isEn: Boolean,
        idSeedStart: Long
    ): List<SyncedBeatTile> {
        val raw = snapshot.onsets.filter { it.timeMs >= startFromMs }
        if (raw.isEmpty()) return emptyList()

        // Find real pitch bounds of this song for natural 4-lane melodic mapping
        val pitchedMidis = raw.mapNotNull { it.midiNote.takeIf { m -> m >= 0 } }.sorted()
        val lowMidi = if (pitchedMidis.size >= 6) pitchedMidis[(pitchedMidis.size * 0.12).toInt()] else 52
        val highMidi = if (pitchedMidis.size >= 6) pitchedMidis[(pitchedMidis.size * 0.88).toInt()].coerceAtLeast(lowMidi + 6) else 72

        val out = ArrayList<SyncedBeatTile>(raw.size)
        var nextId = idSeedStart
        var lastHitMs = -1000L
        var lastLane = 1

        for (ev in raw) {
            // Filter density cleanly by chosen speed mode
            val minGap = speedMode.minOnsetGapMs
            val neededStrength = when (speedMode) {
                TilesSpeedMode.NORMAL -> 0.42f
                TilesSpeedMode.FAST -> 0.28f
                TilesSpeedMode.INSANE -> 0.18f
            }
            if (ev.timeMs - lastHitMs < minGap) continue
            if (ev.strength < neededStrength && !ev.isHeavyPeak && ev.durationMs < 380L) continue

            // Map REAL song pitch height -> Lane 0 (low) .. Lane 3 (high)!
            var lane = if (ev.midiNote >= 0) {
                val frac = ((ev.midiNote - lowMidi).toFloat() / (highMidi - lowMidi).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                (frac * 3.99f).toInt().coerceIn(0, 3)
            } else {
                // Percussive beat: alternate ergonomically between adjacent lanes
                val step = if (ev.isHeavyPeak) 0 else (lastLane + if (ev.timeMs % 2L == 0L) 1 else 3) % 4
                step
            }

            // Avoid impossible rapid double-taps in the same lane if < 320ms apart
            if (lane == lastLane && ev.timeMs - lastHitMs < 320L) {
                lane = (lane + if (lane < 3) 1 else -1).coerceIn(0, 3)
            }

            val lastSameLane = out.lastOrNull { it.lane == lane }
            if (lastSameLane != null && ev.timeMs < lastSameLane.hitTimeMs + max(200L, lastSameLane.durationMs + 120L)) {
                val alt = (0..3).firstOrNull { cand ->
                    val prev = out.lastOrNull { it.lane == cand }
                    prev == null || ev.timeMs >= prev.hitTimeMs + max(200L, prev.durationMs + 120L)
                } ?: continue
                lane = alt
            }

            val kind = when {
                ev.durationMs >= 380L -> TileKind.LONG_HOLD
                ev.isHeavyPeak -> TileKind.GOLDEN
                else -> TileKind.NORMAL
            }
            val noteLbl = if (ev.midiNote >= 0 && ev.pitchConfidence >= 0.48f) formatMidiLabel(ev.midiNote, isEn) else ""

            out.add(
                SyncedBeatTile(
                    id = nextId++,
                    lane = lane,
                    hitTimeMs = ev.timeMs,
                    durationMs = if (kind == TileKind.LONG_HOLD) ev.durationMs else 0L,
                    kind = kind,
                    melodyFreqHz = ev.pitchHz,
                    pitchConfidence = ev.pitchConfidence,
                    noteLabel = noteLbl
                )
            )
            lastHitMs = ev.timeMs
            lastLane = lane
        }
        return out
    }
}

// =====================================================================
// 3. FALLBACK STUDIO BPM + SYNCED LYRICS ENGINE (ZERO FAKE MELODY NOTES!)
// =====================================================================

private object FallbackSongRhythmEngine {
    private val profileCache = ConcurrentHashMap<String, SongRhythmProfile>()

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
                out.add((min * 60_000L + sec * 1000L + ms) to text)
            }
        }
        return out.sortedBy { it.first }
    }

    private fun markChorusLines(rawLines: List<Pair<Long, String>>): List<SongVocalLine> {
        if (rawLines.isEmpty()) return emptyList()
        val normCounts = HashMap<String, Int>()
        for ((_, txt) in rawLines) {
            val norm = txt.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
            if (norm.length >= 6) normCounts[norm] = (normCounts[norm] ?: 0) + 1
        }
        return rawLines.map { (ts, txt) ->
            val norm = txt.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
            SongVocalLine(timeMs = ts, text = txt, isChorusHook = (normCounts[norm] ?: 0) >= 2)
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
                var bpm = (4f * 60_000f) / diffs[diffs.size / 2].toFloat()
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
            else -> 114f
        }
    }

    fun buildImmediateProfile(track: Track, existingLyrics: List<LyricLine>): SongRhythmProfile {
        profileCache[track.id]?.let { cached ->
            if (cached.vocalLines.isNotEmpty() || existingLyrics.isEmpty()) return cached
        }
        val vocalLines = markChorusLines(
            existingLyrics.filter { it.timeMs >= 0L && it.text.isNotBlank() }.map { it.timeMs to it.text.trim() }
        )
        val estBpm = inferFallbackBpm(track, vocalLines)
        return SongRhythmProfile(
            trackId = track.id,
            bpm = estBpm,
            hasStudioBpm = false,
            vocalLines = vocalLines,
            syncLabelHe = "מנתח גל קול ותווים אמיתיים...",
            syncLabelEn = "Analyzing real song audio & pitch..."
        )
    }

    suspend fun fetchLiveRhythmProfile(
        track: Track,
        existingLyrics: List<LyricLine>,
        httpClient: OkHttpClient
    ): SongRhythmProfile = withContext(Dispatchers.IO) {
        val cTitle = cleanTitle(track.title)
        val cArtist = cleanArtist(track.artist)

        var studioBpm: Float? = null
        runCatching {
            val q = URLEncoder.encode("$cArtist $cTitle".trim(), "UTF-8")
            val req = Request.Builder()
                .url("https://api.deezer.com/search/track?q=$q&limit=3")
                .header("User-Agent", "Sonify/12.2 (Android)")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val data = JSONObject(resp.body?.string() ?: "{}").optJSONArray("data")
                    val id = data?.optJSONObject(0)?.optLong("id", 0L) ?: 0L
                    if (id > 0L) {
                        val dReq = Request.Builder()
                            .url("https://api.deezer.com/track/$id")
                            .header("User-Agent", "Sonify/12.2 (Android)")
                            .build()
                        httpClient.newCall(dReq).execute().use { dResp ->
                            if (dResp.isSuccessful) {
                                val rawBpm = JSONObject(dResp.body?.string() ?: "{}").optDouble("bpm", 0.0).toFloat()
                                if (rawBpm in 58f..210f) studioBpm = rawBpm
                            }
                        }
                    }
                }
            }
        }

        var rawVocals = existingLyrics.filter { it.timeMs >= 0L && it.text.isNotBlank() }.map { it.timeMs to it.text.trim() }
        if (rawVocals.size < 4) {
            runCatching {
                val encA = URLEncoder.encode(cArtist, "UTF-8")
                val encT = URLEncoder.encode(cTitle, "UTF-8")
                val req = Request.Builder()
                    .url("https://lrclib.net/api/get?artist_name=$encA&track_name=$encT")
                    .header("User-Agent", "Sonify/12.2 (Android)")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val parsed = parseLrcTimestamps(JSONObject(resp.body?.string() ?: "{}").optString("syncedLyrics").orEmpty())
                        if (parsed.size >= 4) rawVocals = parsed
                    }
                }
            }
        }

        val vocalLines = markChorusLines(rawVocals)
        val finalBpm = (studioBpm ?: inferFallbackBpm(track, vocalLines)).coerceIn(66f, 188f)
        val res = SongRhythmProfile(
            trackId = track.id,
            bpm = finalBpm,
            hasStudioBpm = studioBpm != null,
            vocalLines = vocalLines,
            syncLabelHe = "${finalBpm.roundToInt()} BPM • קצב ומילות השיר",
            syncLabelEn = "${finalBpm.roundToInt()} BPM • Song Beat & Vocals"
        )
        profileCache[track.id] = res
        res
    }

    /**
     * Generates clean rhythmic fallback tiles (with pitchConfidence = 0f so they NEVER play a fake
     * random-key melody over the real song — only crisp tactile percussion + Beatstar song gating!).
     */
    fun generateRhythmicFallbackTiles(
        profile: SongRhythmProfile,
        startFromMs: Long,
        totalDurationMs: Long,
        speedMode: TilesSpeedMode,
        idSeedStart: Long
    ): List<SyncedBeatTile> {
        val safeDuration = max(totalDurationMs, startFromMs + 180_000L).coerceAtMost(900_000L)
        val beatMs = (60_000.0 / profile.bpm.coerceIn(66f, 188f)).toLong().coerceIn(320L, 900L)
        val stepMs = when (speedMode) {
            TilesSpeedMode.NORMAL -> beatMs
            TilesSpeedMode.FAST -> (beatMs * 0.75).toLong().coerceAtLeast(240L)
            TilesSpeedMode.INSANE -> (beatMs / 2L).coerceAtLeast(180L)
        }
        val out = mutableListOf<SyncedBeatTile>()
        var nextId = idSeedStart
        val rng = Random(profile.trackId.hashCode().toLong())
        var prevLane = 1
        var t = max(startFromMs, 500L)
        var beatIdx = 0
        while (t < safeDuration - 500L) {
            val lane = (0..3).filter { it != prevLane }.random(rng)
            prevLane = lane
            val isHold = (beatIdx % 8 == 7)
            val holdDur = if (isHold) (beatMs * 1.25).toLong().coerceIn(380L, 1100L) else 0L
            val kind = when {
                isHold -> TileKind.LONG_HOLD
                beatIdx % 8 == 0 -> TileKind.GOLDEN
                else -> TileKind.NORMAL
            }
            out.add(
                SyncedBeatTile(
                    id = nextId++,
                    lane = lane,
                    hitTimeMs = t,
                    durationMs = holdDur,
                    kind = kind,
                    melodyFreqHz = 0.0,
                    pitchConfidence = 0f // ZERO fake melody! Pure rhythmic snap + real song gating!
                )
            )
            t += if (isHold) holdDur + (beatMs / 2L) else stepMs
            beatIdx++
        }
        return out
    }
}

// =====================================================================
// 4. SEARCH HERO CARD FOR MAGIC TILES PRO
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
                    text = str.t("Magic Tiles Pro • גל קול ותווים אמיתיים", "Magic Tiles Pro • Real Audio Pitch"),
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
                            val previewTiles = listOf(
                                Triple(0, 0.56f, Color(0xFF38C6FF)),
                                Triple(2, 0.22f, Color(0xFFC084FC)),
                                Triple(1, 0.04f, Color(0xFFFF52B5)),
                                Triple(3, 0.44f, Color(0xFF2EE6A6))
                            )
                            previewTiles.forEach { (lane, yFrac, col) ->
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
                                    "מפיק תווים אמיתיים מגל הקול של $likedCount השירים שאהבת + זיוף חי בפספוס!",
                                    "Extracts real pitches & beats directly from your $likedCount Liked Songs!"
                                )
                            } else {
                                str.t(
                                    "מפיק תווים וקצב אמיתי ישירות מגל הקול של השיר + זיוף חי בפספוס!",
                                    "Extracts real pitches & beats directly from the playing audio!"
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
// 5. FULL-SCREEN MAGIC TILES PRO STAGE (REAL PCM AUDIO SYNC + PITCH LOCK)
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

    val synthEngine = remember { MagicTilesPolySynthEngine() }
    var instrument by remember { mutableStateOf(TilesSynthInstrument.GRAND_PIANO) }
    var synthMix by remember { mutableStateOf(SynthMixLevel.BALANCED) }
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
    var realAudioSnapshot by remember { mutableStateOf<RealAudioAnalysisSnapshot?>(null) }
    var hasRealAudioLock by remember { mutableStateOf(false) }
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
    val laneKeyPress = remember { FloatArray(4) }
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

    DisposableEffect(Unit) {
        synthEngine.start()
        onDispose {
            synthEngine.stop()
            restoreCleanSongPitch()
        }
    }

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

    fun applyTilesUpgrade(newTiles: List<SyncedBeatTile>, replaceAll: Boolean) {
        if (replaceAll) {
            tiles.clear()
            activePointerToTileId.clear()
            synthEngine.releaseAllHeld()
            tiles.addAll(newTiles)
        } else {
            // Upgrade ONLY future tiles that haven't entered the screen yet — zero visual jumping!
            val cutoffMs = (visualSongPosMs + speedMode.approachWindowMs + 220f).toLong()
            tiles.removeAll { it.hitTimeMs >= cutoffMs && !it.isHit && !it.isHolding }
            tiles.addAll(newTiles.filter { it.hitTimeMs >= cutoffMs })
            tiles.sortBy { it.hitTimeMs }
        }
    }

    // 1. Real PCM Audio Wave Analyzer: decodes ACTUAL song audio whenever activeTrack or its stream URI becomes ready!
    val currentMediaUri = remember(activeTrack?.id, state.isPlaying, state.isBusyLoading) {
        if (!state.isUsingWebEngine) {
            runCatching { vm.audioEngine.player.currentMediaItem?.localConfiguration?.uri }.getOrNull()
        } else null
    }

    LaunchedEffect(activeTrack?.id, currentMediaUri, speedMode, isEn) {
        val trk = activeTrack ?: return@LaunchedEffect
        val isNewTrack = chartTrackId != trk.id
        if (isNewTrack) {
            chartTrackId = trk.id
            realAudioSnapshot = null
            hasRealAudioLock = false
        }

        // Fast fallback profile (BPM + lyrics, ZERO fake notes!)
        val immediateProf = FallbackSongRhythmEngine.buildImmediateProfile(trk, state.lyrics)
        rhythmProfile = immediateProf
        if (isNewTrack && phase == TilesGamePhase.PLAYING) {
            val curMs = readRealSongPositionMs()
            visualSongPosMs = curMs.toFloat()
            val fb = FallbackSongRhythmEngine.generateRhythmicFallbackTiles(
                profile = immediateProf,
                startFromMs = curMs + 650L,
                totalDurationMs = max(state.durationMs, trk.durationMs),
                speedMode = speedMode,
                idSeedStart = nextTileId
            )
            nextTileId += fb.size + 10L
            applyTilesUpgrade(fb, replaceAll = true)
        }

        // Launch live Deezer BPM + LRCLIB lyrics in parallel for lyric banner & beat glow
        launch {
            val liveProf = FallbackSongRhythmEngine.fetchLiveRhythmProfile(trk, state.lyrics, vm.videoStreamHttp)
            if (activeTrack?.id == trk.id) {
                rhythmProfile = liveProf
            }
        }

        // Decode REAL PCM waveform + YIN pitch directly from the actual playing track!
        val startDecodeMs = if (phase == TilesGamePhase.PLAYING) readRealSongPositionMs() else 0L
        RealAudioWaveAnalyzer.analyzeAudioProgressively(
            context = context,
            track = trk,
            activePlayerUri = currentMediaUri,
            startFromMs = startDecodeMs
        ) { snap ->
            if (activeTrack?.id != trk.id) return@analyzeAudioProgressively
            scope.launch(Dispatchers.Main) {
                realAudioSnapshot = snap
                if (snap.onsets.size >= 4) {
                    hasRealAudioLock = true
                    val fromMs = if (phase == TilesGamePhase.PLAYING) {
                        (visualSongPosMs + speedMode.approachWindowMs + 220f).toLong()
                    } else 450L
                    val realTiles = RealAudioWaveAnalyzer.buildTilesFromRealAudio(
                        snapshot = snap,
                        startFromMs = fromMs,
                        speedMode = speedMode,
                        isEn = isEn,
                        idSeedStart = nextTileId
                    )
                    nextTileId += realTiles.size + 10L
                    if (phase == TilesGamePhase.PLAYING) {
                        applyTilesUpgrade(realTiles, replaceAll = false)
                    }
                }
            }
        }
    }

    fun ensureLikedMusicPlaying() {
        restoreCleanSongPitch()
        val pool = latestPool
        if (pool.isEmpty()) return
        val cur = latestState.currentTrack
        val inPool = cur != null && pool.any { it.id == cur.id }
        // Keep real song loud & clear (only subtle 8% tuck if synth is in LEAD mode)
        val songVol = if (synthMix == SynthMixLevel.LEAD) 0.92f else 1f
        runCatching { vm.audioEngine.player.volume = songVol }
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
        if (particles.size > 180) particles.subList(0, particles.size - 180).clear()
        if (shockwaves.size > 28) shockwaves.subList(0, shockwaves.size - 28).clear()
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

        // 1. Instant 0ms sour clunker bent off-key from the REAL measured pitch of the song!
        synthEngine.triggerSourClunker(refFreqHz, isGameOverCrash = isFatal)

        // 2. Real-time off-key pitch warp directly on the playing song via SonifyPitchEngine!
        val basePitch = SonifyAudioLabStore.ensureLoaded(context).pitchMultiplier
        val baseSpeed = latestState.settings.playbackSpeed
        val goFlat = isFatal || Random.nextBoolean()
        val sourFactor = if (goFlat) 0.892f else 1.106f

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

        // Use REAL decoded audio tiles immediately if already analyzed; else rhythmic non-clashing tiles until PCM locks!
        val snap = realAudioSnapshot
        if (snap != null && snap.trackId == curTrack?.id && snap.onsets.size >= 4) {
            val realTiles = RealAudioWaveAnalyzer.buildTilesFromRealAudio(
                snapshot = snap,
                startFromMs = startPosMs + 650L,
                speedMode = speedMode,
                isEn = isEn,
                idSeedStart = nextTileId
            )
            nextTileId += realTiles.size + 10L
            applyTilesUpgrade(realTiles, replaceAll = true)
        } else if (curTrack != null) {
            val prof = rhythmProfile ?: FallbackSongRhythmEngine.buildImmediateProfile(curTrack, latestState.lyrics)
            val fb = FallbackSongRhythmEngine.generateRhythmicFallbackTiles(
                profile = prof,
                startFromMs = startPosMs + 650L,
                totalDurationMs = max(latestState.durationMs, curTrack.durationMs),
                speedMode = speedMode,
                idSeedStart = nextTileId
            )
            nextTileId += fb.size + 10L
            applyTilesUpgrade(fb, replaceAll = true)
        }

        phase = TilesGamePhase.PLAYING
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        synthEngine.playRealMatchedHit(realPitchHz = 0.0, pitchConfidence = 0f, isGolden = true)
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
            if (hasRealAudioLock) str.t("תווים אמיתיים פעילים", "Real Pitch Locked") else instrument.label(isEn),
            instrument.accentColor
        )
    }

    // 60 FPS Song-Timeline-Locked Physics, Starfield & Real-Energy Visualizer Loop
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

                // Extend fallback rhythmic tiles ONLY if real audio hasn't decoded past songMsNow + 5s
                val lastTileMs = tiles.maxOfOrNull { it.hitTimeMs } ?: 0L
                val curProf = rhythmProfile
                if (curProf != null && lastTileMs < songMsNow + 5000L && audioPlayingNow) {
                    val fb = FallbackSongRhythmEngine.generateRhythmicFallbackTiles(
                        profile = curProf,
                        startFromMs = max(songMsNow + 1100L, lastTileMs + 320L),
                        totalDurationMs = songMsNow + 45_000L,
                        speedMode = speedMode,
                        idSeedStart = nextTileId
                    )
                    nextTileId += fb.size + 10L
                    tiles.addAll(fb)
                }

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
                        if (t.hitFade <= 0.01f) tileIter.remove()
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

                val pIter = particles.iterator()
                while (pIter.hasNext()) {
                    val p = pIter.next()
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.vy += 700f * dt
                    p.life -= dt * 2.3f
                    if (p.life <= 0f) pIter.remove()
                }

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
            val refFreq = tiles.firstOrNull { !it.isHit && it.melodyFreqHz > 80.0 && it.hitTimeMs >= songMsNow - 300L }?.melodyFreqHz ?: 293.66
            injectSourMistakeIntoSong(lane, refFreq, "זיוף! תו שגוי", "SOUR NOTE!")
            return
        }

        // Hit! Restore clean song groove & play ONLY the real extracted pitch of the song (or crisp percussion)!
        ensureLikedMusicPlaying()
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        laneFlash[lane] = 1f

        val timingErrMs = abs(candidate.hitTimeMs - songMsNow)
        val isGolden = candidate.kind == TileKind.GOLDEN
        val isLongHold = candidate.kind == TileKind.LONG_HOLD && candidate.durationMs >= 300L

        synthEngine.playRealMatchedHit(
            realPitchHz = candidate.melodyFreqHz,
            pitchConfidence = candidate.pitchConfidence,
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

        val restoredHeart = !endlessPracticeMode && combo > 0 && combo % 25 == 0 && lives < 3
        if (restoredHeart) lives = (lives + 1).coerceAtMost(3)

        val noteTag = if (candidate.noteLabel.isNotBlank()) " • ${candidate.noteLabel}" else ""
        val burstColor: Color
        val pts: Int
        when {
            restoredHeart -> {
                perfectCount++
                pts = 50 * feverMult
                burstColor = Color(0xFFFF4D6D)
                pushJudgement(if (isEn) "HEART RESTORED! +❤" else "לב שוחזר! +❤", "+$pts$noteTag", burstColor)
            }
            isGolden -> {
                perfectCount++
                pts = 65 * feverMult * goldMult
                burstColor = Color(0xFFFFD54F)
                pushJudgement(if (isEn) "GOLDEN!" else "זהב!", "+$pts$noteTag", burstColor)
            }
            timingErrMs <= 145L -> {
                perfectCount++
                pts = 40 * feverMult
                burstColor = instrument.accentColor
                pushJudgement(if (isEn) "PERFECT!" else "מושלם!", "+$pts$noteTag", burstColor)
            }
            timingErrMs <= 265L -> {
                greatCount++
                pts = 24 * feverMult
                burstColor = Color(0xFF2EE6A6)
                pushJudgement(if (isEn) "GREAT!" else "מעולה!", "+$pts$noteTag", burstColor)
            }
            else -> {
                greatCount++
                pts = 14 * feverMult
                burstColor = Color(0xFFC084FC)
                pushJudgement(if (isEn) "GOOD" else "טוב", "+$pts$noteTag", burstColor)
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

    val latestHandleDown by rememberUpdatedState<(Long, Int) -> Unit> { pid, ln -> handleLaneTapDown(pid, ln) }
    val latestHandleRelease by rememberUpdatedState<(Long) -> Unit> { pid -> handlePointerRelease(pid) }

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
            // FULL-SCREEN 60 FPS GPU STAGE DRIVEN BY REAL AUDIO ENERGY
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

                // Read REAL audio energy directly from decoded PCM timeline if available!
                val snap = realAudioSnapshot
                val realAudioPulse: Float = if (snap != null && snap.energyTimeline.isNotEmpty() && phase == TilesGamePhase.PLAYING && !musicWaitingForTap) {
                    val idx = ((songMsNow.toLong() - snap.timelineStartMs) / 20L).toInt()
                    if (idx in snap.energyTimeline.indices) {
                        (snap.energyTimeline[idx] * 3.2f).coerceIn(0f, 1f)
                    } else 0.25f
                } else {
                    val bpmNow = rhythmProfile?.bpm ?: 116f
                    val beatPhase = ((songMsNow / (60_000f / bpmNow)) % 1f).coerceIn(0f, 1f)
                    (1f - beatPhase).pow(2.4f)
                }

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

                // 1. Deep Cosmic Aurora pulsing directly to real audio energy!
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to lerp(Color(0xFF090E24), feverTint, 0.14f + 0.14f * realAudioPulse),
                        0.44f to Color(0xFF070A18),
                        0.80f to lerp(Color(0xFF0C142D), secondaryTint, 0.13f + 0.10f * realAudioPulse),
                        1f to Color(0xFF03050C)
                    )
                )

                val orb1X = w * (0.26f + 0.18f * sin(tSec * 0.65f))
                val orb1Y = h * (0.24f + 0.06f * cos(tSec * 0.52f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to feverTint.copy(alpha = (0.20f + 0.18f * realAudioPulse + 0.08f * feverLevel).coerceAtMost(0.48f)),
                        1f to Color.Transparent,
                        center = Offset(orb1X, orb1Y),
                        radius = w * (0.74f + 0.10f * realAudioPulse)
                    ),
                    radius = w * (0.74f + 0.10f * realAudioPulse),
                    center = Offset(orb1X, orb1Y)
                )
                val orb2X = w * (0.76f - 0.18f * cos(tSec * 0.58f))
                val orb2Y = h * (0.62f + 0.05f * sin(tSec * 0.78f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to secondaryTint.copy(alpha = (0.16f + 0.15f * realAudioPulse + 0.07f * feverLevel).coerceAtMost(0.44f)),
                        1f to Color.Transparent,
                        center = Offset(orb2X, orb2Y),
                        radius = w * 0.72f
                    ),
                    radius = w * 0.72f,
                    center = Offset(orb2X, orb2Y)
                )

                // 2. Parallax Hyperspace Starfield
                val trailLenPx = (2f + feverLevel * 9f + realAudioPulse * 5f).dp.toPx()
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

                // 3. Real-Audio Waveform Equalizer Horizon Behind Hit-Line
                val barCount = 28
                val barW = w / barCount
                for (b in 0 until barCount) {
                    val glitchJitter = if (sourGlitch > 0.05f) (sin(b * 3.7f + tSec * 44f) * 0.48f * sourGlitch) else 0f
                    val barEnergy = if (snap != null && snap.energyTimeline.isNotEmpty()) {
                        val centerIdx = ((songMsNow.toLong() - snap.timelineStartMs) / 20L).toInt()
                        val offsetIdx = (centerIdx + (b - barCount / 2)).coerceIn(0, snap.energyTimeline.lastIndex)
                        (snap.energyTimeline[offsetIdx] * 3.4f + glitchJitter).coerceIn(0.08f, 1.25f)
                    } else {
                        (0.22f + 0.52f * realAudioPulse + 0.28f * abs(sin(tSec * 4.0f + b * 0.50f)) + glitchJitter).coerceIn(0.08f, 1.25f)
                    }
                    val barH = (14.dp.toPx() + 68.dp.toPx() * barEnergy) * (if (phase == TilesGamePhase.PLAYING && !musicWaitingForTap) 1f else 0.20f)
                    val bx = b * barW + barW * 0.22f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to feverTint.copy(alpha = 0.30f + 0.18f * realAudioPulse),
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

                // 5. Render Falling 3D Liquid-Glass Piano Tiles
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

                    drawRoundRect(
                        color = rimCol.copy(alpha = (if (t.isHolding || t.kind == TileKind.GOLDEN) 0.44f else 0.22f) * alpha),
                        topLeft = Offset(tx - 2.5.dp.toPx(), ty - 2.5.dp.toPx()),
                        size = Size(tw + 5.dp.toPx(), th + 5.dp.toPx()),
                        cornerRadius = CornerRadius(17.dp.toPx(), 17.dp.toPx())
                    )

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
                            radius = (15.5f + 3f * realAudioPulse).dp.toPx(),
                            center = Offset(centerX, headY),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    } else {
                        val cx = tx + tw / 2f
                        val cy = ty + th * 0.56f
                        val noteCol = (if (t.kind == TileKind.GOLDEN) Color.White else rimCol).copy(alpha = 0.78f * alpha)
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
                    val indW = kw * (0.36f + 0.22f * press)
                    drawRoundRect(
                        color = (if (press > 0.1f) Color.White else feverTint).copy(alpha = 0.30f + 0.65f * press),
                        topLeft = Offset(kx + (kw - indW) / 2f, kTop + 14.dp.toPx()),
                        size = Size(indW, 3.5.dp.toPx()),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                // 7. Luminous Crystal Laser Hit-Line pulsing on real audio energy!
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.5f to feverTint.copy(alpha = 0.32f + 0.28f * realAudioPulse),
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
                    strokeWidth = (2.4f + 1.2f * realAudioPulse).dp.toPx()
                )
                for (lane in 0..3) {
                    val cx = (lane + 0.5f) * laneW
                    val nodeR = (5.4f + 5.0f * laneFlash[lane] + 2.0f * realAudioPulse).dp.toPx()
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
                    val edgeAlpha = (0.14f + 0.12f * realAudioPulse) * feverLevel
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
            // FLOATING TOP HUD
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
                            .border(
                                1.dp,
                                if (hasRealAudioLock) Color(0xFF2EE6A6).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.18f),
                                RoundedCornerShape(50)
                            )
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
                                val syncSub = if (hasRealAudioLock) {
                                    str.t("מסונכרן לגל הקול והתווים האמיתיים", "Real Audio Wave & Pitch Locked")
                                } else {
                                    rhythmProfile?.syncLabel(isEn) ?: nowPlayingTrack.artist
                                }
                                Text(
                                    text = syncSub,
                                    color = if (hasRealAudioLock) Color(0xFF2EE6A6) else instrument.accentColor,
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
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.50f))
                                .border(1.dp, instrument.accentColor.copy(alpha = 0.55f), RoundedCornerShape(50))
                                .clickable {
                                    synthMix = synthMix.next()
                                    if (phase == TilesGamePhase.PLAYING && !musicWaitingForTap) {
                                        val vol = if (synthMix == SynthMixLevel.LEAD) 0.92f else 1f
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

                // Live Song Progress Bar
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

            // Floating Judgement Popup (shows REAL extracted note name on hit!)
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
            // READY OVERLAY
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
                                "האפליקציה מפענחת את גל הקול והתווים האמיתיים של ${likedPool.size} השירים שאהבת!",
                                "Decodes the real audio waveform & exact pitches of your ${likedPool.size} Liked Songs!"
                            )
                        } else {
                            str.t(
                                "האפליקציה מפענחת בזמן אמת את גל הקול והתווים האמיתיים של השיר!",
                                "Decodes the real audio waveform & exact pitches of your music!"
                            )
                        },
                        color = Color(0xFFBBD6FA),
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(14.dp))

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
                                        synthEngine.playInstrumentPreview(inst)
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
            // PAUSED OVERLAY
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
                                        synthEngine.playInstrumentPreview(inst)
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
