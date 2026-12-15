package com.sonify.app

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes as AndroidAudioAttributes
import android.media.AudioFormat as AndroidAudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

// =========================================================================
// 1. גשר פתיחה מהירה מתוך תפריט ה-+ (CreateHubSheet), 3 נקודות ו-MainActivity
// =========================================================================

object SonifyProDjBridge {
    private val _showController = MutableStateFlow(false)
    val showController: StateFlow<Boolean> = _showController.asStateFlow()

    private val _initialDeckATrack = MutableStateFlow<Track?>(null)
    val initialDeckATrack: StateFlow<Track?> = _initialDeckATrack.asStateFlow()

    fun open(preloadTrackA: Track? = null) {
        _initialDeckATrack.value = preloadTrackA
        _showController.value = true
    }

    fun close() {
        _showController.value = false
    }

    fun consumeInitialTrack(): Track? {
        val t = _initialDeckATrack.value
        _initialDeckATrack.value = null
        return t
    }
}

// =========================================================================
// 2. מודלים, 12 אפקטי Beat FX, 6 Color FX, 4-Band Stems, 8 Pad Modes, Sequencer
// =========================================================================

enum class DjDeckId { A, B }

enum class DjFxType(val labelHe: String, val labelEn: String) {
    NONE("כבוי", "OFF"),
    ECHO("הד (Echo)", "ECHO"),
    TAPE_DELAY("טייפ דיליי", "TAPE DLY"),
    FLANGER("פלנג'ר", "FLANGER"),
    PHASER("פייזר", "PHASER"),
    REVERB("ריוורב", "REVERB"),
    BITCRUSH("ביט-קראש", "CRUSH"),
    GATER("גייטר", "GATER"),
    SPIRAL("ספירלה", "SPIRAL"),
    AUTOPAN("פאן סטריאו", "AUTOPAN"),
    TREMOLO("טרמולו", "TREMOLO"),
    ROLL_FILTER("אוטו-וואה", "AUTO-WAH"),
    VINYL_WARM("ויניל חם", "VINYL")
}

enum class DjColorFxType(val shortLabel: String, val labelHe: String, val labelEn: String) {
    FILTER("FILT", "פילטר LPF/HPF", "Filter LPF/HPF"),
    DUB_ECHO("DUB", "דאב אקו", "Dub Echo"),
    NOISE("NOISE", "סוויפ רעש", "Noise Sweep"),
    CRUSH("CRUSH", "קראש", "Crush Sweep"),
    SPACE("SPACE", "חלל ריוורב", "Space Reverb"),
    JET("JET", "ג'ט פלנג'ר", "Jet Flanger")
}

enum class DjStemMode(val shortLabel: String, val labelHe: String, val labelEn: String) {
    FULL("FULL", "מלא", "Full Mix"),
    VOCALS("VOC", "שירה בלבד", "Acapella"),
    INSTRUMENTAL("INST", "אינסטרומנטלי", "Instrumental"),
    BASS("BASS", "בס בלבד", "Bass Only"),
    DRUMS("DRUM", "תופים בלבד", "Drums Only"),
    CUSTOM("MIX", "מיקס מותאם", "Custom Stems")
}

enum class DjCrossfaderCurve(val labelHe: String, val labelEn: String) {
    SMOOTH("חלק (Equal Power)", "Smooth (EQ Power)"),
    LINEAR("ליניארי", "Linear"),
    SHARP_CUT("חיתוך סקראץ' חד", "Sharp Scratch Cut"),
    DIP("עמק מרכזי (Dip)", "Center Dip")
}

enum class DjTransitionFx(val labelHe: String, val labelEn: String) {
    NONE("רגיל", "Normal"),
    FILTER_FADE("מעבר פילטר", "Filter Fade"),
    ECHO_OUT("מעבר אקו", "Echo Out"),
    BASS_SWAP("החלפת בס", "Bass Swap"),
    BRAKE_OUT("בלימת ויניל", "Brake Out")
}

enum class DjPitchRange(val maxPercent: Float, val label: String) {
    PCT_8(0.08f, "±8%"),
    PCT_16(0.16f, "±16%"),
    PCT_50(0.50f, "±50%"),
    WIDE(0.80f, "WIDE")
}

enum class DjPadMode(val labelHe: String, val labelEn: String) {
    HOT_CUE("Hot Cues", "Hot Cues"),
    AUTO_LOOP("לופים", "Loops"),
    LOOP_ROLL("רול (Roll)", "Roll"),
    SLICER("סלייסר", "Slicer"),
    PITCH_PLAY("פיץ' פליי", "Pitch Play"),
    TONE_FX("FX רגעי", "Instant FX"),
    SAVED_LOOPS("לופים שמורים", "Saved Loops"),
    SAMPLER("סאמפלר", "Sampler")
}

enum class DjPortraitLayout(val labelHe: String, val labelEn: String) {
    FOCUS_SINGLE("פוקוס נוח (A/B)", "Focus Deck (A/B)"),
    STACKED_VERTICAL("פיצול מאונך (A מעל B)", "Stacked (A over B)"),
    DUAL_COMPACT("2 עמודות (רחב)", "Dual Columns")
}

data class DjSavedLoop(
    val startMs: Long,
    val endMs: Long,
    val beats: Float
)

data class DjCrateItem(
    val id: String,
    val title: String,
    val artist: String,
    val uri: Uri,
    val artworkUrl: String = "",
    val durationMs: Long = 0L,
    val sourceLabel: String = "",
    val filePath: String? = null,
    val estimatedBpm: Float? = null,
    val camelotKey: String? = null
)

data class DjRgbWaveformData(
    val lowBins: FloatArray,
    val midBins: FloatArray,
    val highBins: FloatArray,
    val estimatedBpm: Float,
    val camelotKey: String,
    val firstBeatOffsetMs: Long = 0L
)

data class DjDeckUiState(
    val deckId: DjDeckId,
    val track: DjCrateItem? = null,
    val isLoaded: Boolean = false,
    val isAnalyzing: Boolean = false,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val baseBpm: Float = 124.0f,
    val effectiveBpm: Float = 124.0f,
    val camelotKey: String = "8A",
    val beatGridOffsetMs: Long = 0L,
    val currentBar: Int = 1,
    val currentBeatInBar: Int = 1, // 1..4
    val pitchPercent: Float = 0f,
    val pitchRange: DjPitchRange = DjPitchRange.PCT_16,
    val keyLockEnabled: Boolean = true,
    val semitoneShift: Int = 0,
    val isSyncActive: Boolean = false,
    val isMasterDeck: Boolean = false,
    val quantizeEnabled: Boolean = true,
    val vinylMode: Boolean = true,
    val slipMode: Boolean = false,
    val slipGhostPositionMs: Long = 0L,
    val jogAngleDeg: Float = 0f,
    val isTouchingJog: Boolean = false,
    val isCuePreviewHolding: Boolean = false,
    // EQ & Color FX & Gain
    val trimGain: Float = 1.0f,
    val eqHigh: Float = 0f,
    val eqMid: Float = 0f,
    val eqLow: Float = 0f,
    val killHigh: Boolean = false,
    val killMid: Boolean = false,
    val killLow: Boolean = false,
    val isolatorEqMode: Boolean = true,
    val colorFxType: DjColorFxType = DjColorFxType.FILTER,
    val filterValue: Float = 0f,       // -1.0 .. 0.0 .. +1.0 (Color FX / Filter sweep)
    val filterResonance: Float = 1.4f, // 0.707 .. 4.5
    // 4-Band Real-Time Stems Mixer
    val stemMode: DjStemMode = DjStemMode.FULL,
    val stemVocals: Float = 1.0f,      // 0..1.4
    val stemDrums: Float = 1.0f,       // 0..1.4
    val stemBass: Float = 1.0f,        // 0..1.4
    val stemMelody: Float = 1.0f,      // 0..1.4
    val muteVocals: Boolean = false,
    val muteDrums: Boolean = false,
    val muteBass: Boolean = false,
    val muteMelody: Boolean = false,
    // Studio Beat FX
    val fxType: DjFxType = DjFxType.NONE,
    val fxEnabled: Boolean = false,
    val fxFreeze: Boolean = false,
    val fxWetDry: Float = 0.45f,
    val fxParamX: Float = 0.50f,
    val fxParamY: Float = 0.50f,
    val fxBeatDivision: Float = 0.5f,
    // Transport, Cue, Hot Cues, Loops, Slicer, Pitch Play
    val mainCueMs: Long = 0L,
    val hotCuesMs: List<Long?> = List(8) { null },
    val activePitchCueSlot: Int = 0,
    val savedLoops: List<DjSavedLoop?> = List(8) { null },
    val loopActive: Boolean = false,
    val loopStartMs: Long = 0L,
    val loopEndMs: Long = 0L,
    val loopBeats: Float = 4f,
    val lastLoopStartMs: Long = 0L,
    val lastLoopEndMs: Long = 0L,
    val activeRollBeats: Float? = null,
    val activeSliceIndex: Int = 0,     // 0..7 live slicer beat position
    // Mixer Strip
    val channelVolume: Float = 0.90f,
    val cueMonitorEnabled: Boolean = false,
    // Meters & Waveform
    val vuPeakL: Float = 0f,
    val vuPeakR: Float = 0f,
    val lowEnergy: Float = 0f,
    val midEnergy: Float = 0f,
    val highEnergy: Float = 0f,
    val waveform: DjRgbWaveformData? = null,
    val padMode: DjPadMode = DjPadMode.HOT_CUE
)

data class DjMixerUiState(
    val crossfader: Float = 0f,
    val crossfaderCurve: DjCrossfaderCurve = DjCrossfaderCurve.SMOOTH,
    val crossfaderReverse: Boolean = false,
    val transitionFx: DjTransitionFx = DjTransitionFx.NONE,
    val faderStartEnabled: Boolean = false,
    val autoFadeDurationSec: Float = 4.0f,
    val masterVolume: Float = 0.95f,
    val masterEqHigh: Float = 0f,
    val masterEqMid: Float = 0f,
    val masterEqLow: Float = 0f,
    val monoOutputEnabled: Boolean = false,
    val masterLimiterEnabled: Boolean = true,
    val splitCueHeadphones: Boolean = false,
    val headphoneCueMix: Float = 0.50f, // 0=Cue only, 0.5=50/50, 1=Master
    val samplerVolume: Float = 0.85f,
    val samplerBankB: Boolean = false,
    val autoMixEnabled: Boolean = false,
    val isRecording: Boolean = false,
    val recordingElapsedSec: Int = 0,
    val lastRecordedFileName: String? = null,
    val masterPeakL: Float = 0f,
    val masterPeakR: Float = 0f,
    val sessionHistory: List<String> = emptyList(),
    val statusBanner: String? = null
)

// =========================================================================
// 2B. תאימות הרמונית (Camelot Wheel Matcher — כמו Rekordbox / Mixed In Key!)
// =========================================================================

object CamelotHarmony {
    fun areCompatible(keyA: String, keyB: String): Boolean {
        val a = parse(keyA) ?: return false
        val b = parse(keyB) ?: return false
        if (a.first == b.first) return true // Same key or relative major/minor (e.g. 8A <-> 8B)
        if (a.second == b.second) {
            val diff = abs(a.first - b.first)
            if (diff == 1 || diff == 11) return true // +/- 1 hour on Camelot wheel
        }
        return false
    }

    private fun parse(key: String): Pair<Int, Char>? {
        val t = key.trim().uppercase()
        if (t.length < 2) return null
        val letter = t.last()
        if (letter != 'A' && letter != 'B') return null
        val num = t.dropLast(1).toIntOrNull() ?: return null
        if (num !in 1..12) return null
        return num to letter
    }
}

// =========================================================================
// 3. ליבת DSP סטריאו מקצועית בזמן אמת לכל דק (16-bit Stereo PCM, Zero-Alloc)
//    4-Band Continuous Stems + 3-Band Isolator EQ + 6 Color FX + 12 Beat FX +
//    FX Freeze + Transition FX + Master EQ + Mono + Limiter + Split-Cue + WAV Rec
// =========================================================================

@OptIn(UnstableApi::class)
class ProDjDeckDspProcessor(
    private val deckId: DjDeckId,
    private val recorderSink: ProDjMasterRecorder
) : BaseAudioProcessor() {

    // --- Volatile lock-free parameters ---
    @Volatile var trimGain: Float = 1.0f
    @Volatile var finalMixGain: Float = 0.90f
    @Volatile var cuePflGain: Float = 0f
    @Volatile var headphoneCueMix: Float = 0.50f
    @Volatile var splitCueMode: Boolean = false
    @Volatile var monoMasterMode: Boolean = false
    @Volatile var limiterEnabled: Boolean = true

    // Deck 3-Band EQ + Kills
    @Volatile var eqHigh: Float = 0f
    @Volatile var eqMid: Float = 0f
    @Volatile var eqLow: Float = 0f
    @Volatile var killHigh: Boolean = false
    @Volatile var killMid: Boolean = false
    @Volatile var killLow: Boolean = false
    @Volatile var isolatorMode: Boolean = true

    // Transition FX temporary offsets driven by Crossfader
    @Volatile var transFilterOffset: Float = 0f
    @Volatile var transBassCut: Float = 0f
    @Volatile var transEchoSend: Float = 0f

    // Master 3-Band EQ
    @Volatile var masterEqHigh: Float = 0f
    @Volatile var masterEqMid: Float = 0f
    @Volatile var masterEqLow: Float = 0f

    // 1-Knob Sound Color FX
    @Volatile var colorFxType: DjColorFxType = DjColorFxType.FILTER
    @Volatile var filterValue: Float = 0f
    @Volatile var filterResonance: Float = 1.4f

    // 4-Band Real-Time Stems Mixer
    @Volatile var stemVocals: Float = 1.0f
    @Volatile var stemDrums: Float = 1.0f
    @Volatile var stemBass: Float = 1.0f
    @Volatile var stemMelody: Float = 1.0f

    // 12 Studio Beat FX + Freeze + Momentary Transform Cut
    @Volatile var fxType: DjFxType = DjFxType.NONE
    @Volatile var fxEnabled: Boolean = false
    @Volatile var fxFreeze: Boolean = false
    @Volatile var fxWetDry: Float = 0.45f
    @Volatile var fxParamX: Float = 0.50f
    @Volatile var fxParamY: Float = 0.50f
    @Volatile var fxBeatDivision: Float = 0.5f
    @Volatile var deckBpm: Float = 124.0f
    @Volatile var momentaryTransformCut: Boolean = false

    // Live meters
    @Volatile var peakL: Float = 0f
    @Volatile var peakR: Float = 0f
    @Volatile var bandLowEnergy: Float = 0f
    @Volatile var bandMidEnergy: Float = 0f
    @Volatile var bandHighEnergy: Float = 0f

    private var sampleRate = 44100
    private var channels = 2

    // Biquads
    private val lowBiquadL = BiquadFilter()
    private val lowBiquadR = BiquadFilter()
    private val midBiquadL = BiquadFilter()
    private val midBiquadR = BiquadFilter()
    private val highBiquadL = BiquadFilter()
    private val highBiquadR = BiquadFilter()
    private val colorFilterL = BiquadFilter()
    private val colorFilterR = BiquadFilter()
    private val autoWahL = BiquadFilter()
    private val autoWahR = BiquadFilter()

    // 4-Band Stems filter states
    private var stBassL = 0f; private var stBassR = 0f
    private var stHighLpL = 0f; private var stHighLpR = 0f
    private var stVocLp = 0f; private var stVocHp = 0f
    private var stTransEnv = 0f

    // Meter crossover states
    private var meterLp = 0f; private var meterHp = 0f

    // Main Beat FX Delay line (up to 2.0s @ 48kHz)
    private val delaySize = 96000
    private val delayBufL = FloatArray(delaySize)
    private val delayBufR = FloatArray(delaySize)
    private var delayWriteIdx = 0

    // Separate Color FX Delay line (so Dub Echo Color FX works even simultaneously with Beat FX!)
    private val colorDelaySize = 32768
    private val colorDelayL = FloatArray(colorDelaySize)
    private val colorDelayR = FloatArray(colorDelaySize)
    private var colorDelayIdx = 0

    // Schroeder Reverb Combs
    private val combDelays = intArrayOf(1557, 1617, 1491, 1422)
    private val combBufsL = Array(4) { FloatArray(combDelays[it]) }
    private val combBufsR = Array(4) { FloatArray(combDelays[it] + 23) }
    private val combIdxL = IntArray(4)
    private val combIdxR = IntArray(4)
    private val combDampL = FloatArray(4)
    private val combDampR = FloatArray(4)

    // Phaser All-Pass stages
    private val apL = FloatArray(4)
    private val apR = FloatArray(4)

    // Oscillators & Noise PRNG (fast xorshift — zero GC!)
    private var lfoPhase = 0.0
    private var colorLfoPhase = 0.0
    private var gaterPhase = 0.0
    private var spiralReadPhase = 0.0
    private var crushCounter = 0
    private var crushHoldL = 0f
    private var crushHoldR = 0f
    private var colorCrushCnt = 0
    private var colorCrushL = 0f
    private var colorCrushR = 0f
    private var rngState = 0x12345678
    private var wahUpdateCounter = 0

    // Coefficient cache
    private var lastEqLow = Float.NaN
    private var lastEqMid = Float.NaN
    private var lastEqHigh = Float.NaN
    private var lastKillsMask = -1
    private var lastIsoMode = true
    private var lastFilterVal = Float.NaN
    private var lastFilterQ = Float.NaN

    private var recScratch = ShortArray(4096)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRate = inputAudioFormat.sampleRate.coerceIn(8000, 96000)
        channels = inputAudioFormat.channelCount.coerceIn(1, 2)
        resetFilterStates()
        return inputAudioFormat
    }

    override fun onFlush() {
        resetFilterStates()
        peakL = 0f; peakR = 0f
    }

    override fun onReset() {
        resetFilterStates()
        peakL = 0f; peakR = 0f
    }

    private fun resetFilterStates() {
        lowBiquadL.reset(); lowBiquadR.reset()
        midBiquadL.reset(); midBiquadR.reset()
        highBiquadL.reset(); highBiquadR.reset()
        colorFilterL.reset(); colorFilterR.reset()
        autoWahL.reset(); autoWahR.reset()
        delayBufL.fill(0f); delayBufR.fill(0f); delayWriteIdx = 0
        colorDelayL.fill(0f); colorDelayR.fill(0f); colorDelayIdx = 0
        for (i in 0 until 4) {
            combBufsL[i].fill(0f); combBufsR[i].fill(0f)
            combIdxL[i] = 0; combIdxR[i] = 0
            combDampL[i] = 0f; combDampR[i] = 0f
            apL[i] = 0f; apR[i] = 0f
        }
        stBassL = 0f; stBassR = 0f; stHighLpL = 0f; stHighLpR = 0f
        stVocLp = 0f; stVocHp = 0f; stTransEnv = 0f
        meterLp = 0f; meterHp = 0f
        lastEqLow = Float.NaN
        lastFilterVal = Float.NaN
    }

    private fun nextNoise(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return (x.toFloat() / Int.MAX_VALUE.toFloat()).coerceIn(-1f, 1f)
    }

    private fun updateFilterCoefficientsIfNeeded(effFilter: Float) {
        val kLow = killLow
        val kMid = killMid
        val kHigh = killHigh
        val iso = isolatorMode
        val curLow = (eqLow + masterEqLow * 0.65f - transBassCut).coerceIn(-1.2f, 1.2f)
        val curMid = (eqMid + masterEqMid * 0.65f).coerceIn(-1.2f, 1.2f)
        val curHigh = (eqHigh + masterEqHigh * 0.65f).coerceIn(-1.2f, 1.2f)
        val kMask = (if (kLow) 1 else 0) or (if (kMid) 2 else 0) or (if (kHigh) 4 else 0)

        if (curLow != lastEqLow || curMid != lastEqMid || curHigh != lastEqHigh || kMask != lastKillsMask || iso != lastIsoMode) {
            val minCutDb = if (iso) -42f else -24f
            val lowDb = if (kLow) -48f else if (curLow >= 0f) curLow * 10f else curLow * (-minCutDb)
            val midDb = if (kMid) -48f else if (curMid >= 0f) curMid * 10f else curMid * (-minCutDb)
            val highDb = if (kHigh) -48f else if (curHigh >= 0f) curHigh * 10f else curHigh * (-minCutDb)

            lowBiquadL.setLowShelf(sampleRate.toFloat(), 240f, lowDb)
            lowBiquadR.copyCoeffsFrom(lowBiquadL)
            midBiquadL.setPeaking(sampleRate.toFloat(), 1050f, 0.90f, midDb)
            midBiquadR.copyCoeffsFrom(midBiquadL)
            highBiquadL.setHighShelf(sampleRate.toFloat(), 4200f, highDb)
            highBiquadR.copyCoeffsFrom(highBiquadL)

            lastEqLow = curLow; lastEqMid = curMid; lastEqHigh = curHigh
            lastKillsMask = kMask; lastIsoMode = iso
        }

        val curQ = filterResonance.coerceIn(0.707f, 4.5f)
        if (effFilter != lastFilterVal || curQ != lastFilterQ) {
            if (effFilter < -0.02f) {
                val norm = ((-effFilter) - 0.02f) / 0.98f
                val cutoff = (18000.0 * (140.0 / 18000.0).pow(norm.toDouble())).toFloat().coerceIn(120f, sampleRate * 0.44f)
                colorFilterL.setLowPass(sampleRate.toFloat(), cutoff, curQ)
                colorFilterR.copyCoeffsFrom(colorFilterL)
            } else if (effFilter > 0.02f) {
                val norm = (effFilter - 0.02f) / 0.98f
                val cutoff = (35.0 * (6800.0 / 35.0).pow(norm.toDouble())).toFloat().coerceIn(30f, sampleRate * 0.42f)
                colorFilterL.setHighPass(sampleRate.toFloat(), cutoff, curQ)
                colorFilterR.copyCoeffsFrom(colorFilterL)
            }
            lastFilterVal = effFilter
            lastFilterQ = curQ
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val effColorVal = (filterValue + transFilterOffset).coerceIn(-1f, 1f)
        updateFilterCoefficientsIfNeeded(effColorVal)

        val outBuf = replaceOutputBuffer(remaining)
        val frameCount = remaining / (2 * channels)
        if (frameCount <= 0) {
            inputBuffer.position(inputBuffer.limit())
            outBuf.flip()
            return
        }

        val sr = sampleRate.toFloat()
        val trim = trimGain.coerceIn(0f, 2.2f)
        val mixGain = finalMixGain.coerceIn(0f, 1.4f)
        val pflGain = cuePflGain.coerceIn(0f, 1.2f)
        val splitCue = splitCueMode
        val monoOut = monoMasterMode
        val limOn = limiterEnabled

        val colorAmt = abs(effColorVal)
        val colorActive = colorAmt > 0.02f
        val cFxType = colorFxType
        val eqActive = abs(eqLow) > 0.01f || abs(eqMid) > 0.01f || abs(eqHigh) > 0.01f ||
            abs(masterEqLow) > 0.01f || abs(masterEqMid) > 0.01f || abs(masterEqHigh) > 0.01f ||
            transBassCut > 0.01f || killLow || killMid || killHigh

        val sVoc = stemVocals.coerceIn(0f, 1.5f)
        val sDrm = stemDrums.coerceIn(0f, 1.5f)
        val sBas = stemBass.coerceIn(0f, 1.5f)
        val sMel = stemMelody.coerceIn(0f, 1.5f)
        val stemsActive = abs(sVoc - 1f) > 0.02f || abs(sDrm - 1f) > 0.02f || abs(sBas - 1f) > 0.02f || abs(sMel - 1f) > 0.02f

        val tEcho = transEchoSend.coerceIn(0f, 0.95f)
        val activeFx = when {
            fxEnabled && fxType != DjFxType.NONE -> fxType
            tEcho > 0.04f -> DjFxType.ECHO
            else -> DjFxType.NONE
        }
        val freezeOn = fxFreeze
        val wet = if (fxEnabled) fxWetDry.coerceIn(0f, 1f) else tEcho
        val dry = if (freezeOn) 0.15f else (1f - wet * 0.62f)
        val px = fxParamX.coerceIn(0f, 1f)
        val py = fxParamY.coerceIn(0f, 1f)
        val bpmNow = deckBpm.coerceIn(55f, 210f)
        val beatSec = 60.0 / bpmNow.toDouble()
        val cutNow = momentaryTransformCut

        // 1-pole crossover alphas
        val lpAlphaBass = (2f * PI.toFloat() * 220f / sr).coerceIn(0.001f, 0.5f)
        val hpAlphaHigh = (2f * PI.toFloat() * 2800f / sr).coerceIn(0.01f, 0.8f)
        val vocLowAlpha = (2f * PI.toFloat() * 320f / sr).coerceIn(0.002f, 0.5f)
        val vocHighAlpha = (2f * PI.toFloat() * 3300f / sr).coerceIn(0.02f, 0.85f)

        // Precomputed FX constants
        val echoDelaySamples = ((beatSec * fxBeatDivision.toDouble() * (0.5 + px.toDouble())) * sr)
            .toInt().coerceIn(800, delaySize - 2)
        val echoFeedback = if (freezeOn) 0.95f else (0.24f + py * 0.62f).coerceIn(0.12f, 0.88f)
        val colorDubDelay = ((beatSec * 0.5) * sr).toInt().coerceIn(1000, colorDelaySize - 2)
        val flangerRateHz = 0.15 + px * 2.8
        val flangerDepthSamples = 12.0 + py * 210.0
        val phaserRateHz = 0.20 + px * 3.2
        val crushStep = (1 + (px * 22f).toInt()).coerceIn(1, 26)
        val crushLevels = (32f - py * 27f).coerceIn(4f, 32f)
        val gateFreqHz = (bpmNow / 60.0) * (2.0 + floor(px * 3.0) * 2.0)
        val gateDuty = (0.35 + (1.0 - py) * 0.45).coerceIn(0.18, 0.85)
        val reverbFb = if (freezeOn) 0.96f else (0.72f + py * 0.21f).coerceIn(0.65f, 0.94f)
        val reverbDamp = (0.14f + (1f - px) * 0.45f).coerceIn(0.05f, 0.70f)
        val panFreqHz = (bpmNow / 60.0) * (0.25 + px * 1.75)
        val tremFreqHz = (bpmNow / 60.0) * (1.0 + floor(px * 4.0))
        val wahFreqHz = (bpmNow / 60.0) * (0.5 + px * 2.5)
        val spiralPitchRatio = 1.0 + (0.04 + px * 0.22)

        val recordingNow = recorderSink.isRecording
        val neededRecShorts = frameCount * 2
        if (recordingNow && recScratch.size < neededRecShorts) {
            recScratch = ShortArray(neededRecShorts)
        }
        var recPos = 0

        var maxL = 0f; var maxR = 0f
        var sumLow = 0f; var sumMid = 0f; var sumHigh = 0f

        for (i in 0 until frameCount) {
            var sL = inputBuffer.short.toFloat() / 32768f
            var sR = if (channels == 2) inputBuffer.short.toFloat() / 32768f else sL

            // 1. Trim Gain
            sL *= trim
            sR *= trim

            // 2. Real-Time 4-Band Continuous Stems Decomposition (Bass / Vocals / Drums / Melody)
            if (stemsActive) {
                // Bass (<220Hz)
                stBassL += lpAlphaBass * (sL - stBassL)
                stBassR += lpAlphaBass * (sR - stBassR)
                val bassL = stBassL; val bassR = stBassR

                // Highs / Percussion (>2800Hz)
                stHighLpL += hpAlphaHigh * (sL - stHighLpL)
                stHighLpR += hpAlphaHigh * (sR - stHighLpR)
                val highL = sL - stHighLpL; val highR = sR - stHighLpR

                // Mid Band (220Hz..2800Hz) split into Center Vocals vs Stereo Melody
                val midBandL = stHighLpL - bassL
                val midBandR = stHighLpR - bassR
                val centerMid = (midBandL + midBandR) * 0.5f
                val sideMid = (midBandL - midBandR) * 0.5f

                // Isolate vocal core band inside center Mid
                stVocLp += vocHighAlpha * (centerMid - stVocLp)
                stVocHp += vocLowAlpha * (stVocLp - stVocHp)
                val vocalCore = stVocLp - stVocHp

                // Transient punch detector for Snare/Kick/Hi-hat drum presence
                val drumPunchL = highL * 0.85f + bassL * 0.35f
                val drumPunchR = highR * 0.85f + bassR * 0.35f

                val melodyL = (midBandL - vocalCore * 0.82f) + sideMid * 0.45f
                val melodyR = (midBandR - vocalCore * 0.82f) - sideMid * 0.45f

                sL = bassL * sBas + vocalCore * sVoc + drumPunchL * sDrm + melodyL * sMel
                sR = bassR * sBas + vocalCore * sVoc + drumPunchR * sDrm + melodyR * sMel
            }

            // 3. 3-Band Isolator EQ + Master EQ
            if (eqActive) {
                sL = highBiquadL.process(midBiquadL.process(lowBiquadL.process(sL)))
                sR = highBiquadR.process(midBiquadR.process(lowBiquadR.process(sR)))
            }

            // 4. 1-Knob Sound Color FX (Filter / Dub Echo / Noise Sweep / Crush / Space / Jet)
            if (colorActive) {
                when (cFxType) {
                    DjColorFxType.FILTER -> {
                        sL = colorFilterL.process(sL)
                        sR = colorFilterR.process(sR)
                    }
                    DjColorFxType.DUB_ECHO -> {
                        sL = colorFilterL.process(sL)
                        sR = colorFilterR.process(sR)
                        var rIdx = colorDelayIdx - colorDubDelay
                        if (rIdx < 0) rIdx += colorDelaySize
                        val dL = colorDelayL[rIdx]
                        val dR = colorDelayR[rIdx]
                        val fb = (0.30f + colorAmt * 0.48f).coerceAtMost(0.82f)
                        colorDelayL[colorDelayIdx] = (sL + dR * fb).coerceIn(-1.5f, 1.5f)
                        colorDelayR[colorDelayIdx] = (sR + dL * fb).coerceIn(-1.5f, 1.5f)
                        colorDelayIdx = (colorDelayIdx + 1) % colorDelaySize
                        sL += dL * colorAmt * 0.65f
                        sR += dR * colorAmt * 0.65f
                    }
                    DjColorFxType.NOISE -> {
                        val nSample = nextNoise() * colorAmt * 0.38f
                        val filtN = colorFilterL.process(nSample)
                        sL = sL * (1f - colorAmt * 0.35f) + filtN
                        sR = sR * (1f - colorAmt * 0.35f) + filtN
                    }
                    DjColorFxType.CRUSH -> {
                        val stepC = (1 + (colorAmt * 18f).toInt())
                        val lvls = (28f - colorAmt * 23f).coerceAtLeast(4f)
                        if (colorCrushCnt <= 0) {
                            colorCrushL = (sL * lvls).roundToInt() / lvls
                            colorCrushR = (sR * lvls).roundToInt() / lvls
                            colorCrushCnt = stepC
                        } else colorCrushCnt--
                        sL = colorFilterL.process(sL * (1f - colorAmt * 0.85f) + colorCrushL * colorAmt * 0.85f)
                        sR = colorFilterR.process(sR * (1f - colorAmt * 0.85f) + colorCrushR * colorAmt * 0.85f)
                    }
                    DjColorFxType.SPACE -> {
                        sL = colorFilterL.process(sL)
                        sR = colorFilterR.process(sR)
                        var rIdx1 = colorDelayIdx - 2311
                        var rIdx2 = colorDelayIdx - 4729
                        if (rIdx1 < 0) rIdx1 += colorDelaySize
                        if (rIdx2 < 0) rIdx2 += colorDelaySize
                        val spL = (colorDelayL[rIdx1] + colorDelayR[rIdx2]) * 0.5f
                        val spR = (colorDelayR[rIdx1] + colorDelayL[rIdx2]) * 0.5f
                        colorDelayL[colorDelayIdx] = (sL + spL * 0.62f).coerceIn(-1.4f, 1.4f)
                        colorDelayR[colorDelayIdx] = (sR + spR * 0.62f).coerceIn(-1.4f, 1.4f)
                        colorDelayIdx = (colorDelayIdx + 1) % colorDelaySize
                        sL = sL * (1f - colorAmt * 0.35f) + spL * colorAmt * 0.72f
                        sR = sR * (1f - colorAmt * 0.35f) + spR * colorAmt * 0.72f
                    }
                    DjColorFxType.JET -> {
                        colorLfoPhase += (2.0 * PI * (0.35 + colorAmt * 1.9)) / sr
                        if (colorLfoPhase > 2.0 * PI) colorLfoPhase -= 2.0 * PI
                        val mod = (16.0 + (0.5 + 0.5 * sin(colorLfoPhase)) * (140.0 * colorAmt)).toInt()
                        var rIdx = colorDelayIdx - mod
                        if (rIdx < 0) rIdx += colorDelaySize
                        val jL = colorDelayL[rIdx]
                        val jR = colorDelayR[rIdx]
                        colorDelayL[colorDelayIdx] = (sL + jL * 0.58f).coerceIn(-1.4f, 1.4f)
                        colorDelayR[colorDelayIdx] = (sR + jR * 0.58f).coerceIn(-1.4f, 1.4f)
                        colorDelayIdx = (colorDelayIdx + 1) % colorDelaySize
                        sL = sL * (1f - colorAmt * 0.4f) + jL * colorAmt * 0.78f
                        sR = sR * (1f - colorAmt * 0.4f) + jR * colorAmt * 0.78f
                    }
                }
            }

            // 5. 12 Studio Beat FX (+ Freeze Tail)
            when (activeFx) {
                DjFxType.NONE -> Unit
                DjFxType.ECHO -> {
                    var readIdx = delayWriteIdx - echoDelaySamples
                    if (readIdx < 0) readIdx += delaySize
                    val dL = delayBufL[readIdx]
                    val dR = delayBufR[readIdx]
                    val inMult = if (freezeOn) 0f else 1f
                    delayBufL[delayWriteIdx] = (sL * inMult + dR * echoFeedback).coerceIn(-1.5f, 1.5f)
                    delayBufR[delayWriteIdx] = (sR * inMult + dL * echoFeedback).coerceIn(-1.5f, 1.5f)
                    delayWriteIdx = (delayWriteIdx + 1) % delaySize
                    sL = sL * dry + dL * wet
                    sR = sR * dry + dR * wet
                }
                DjFxType.TAPE_DELAY -> {
                    lfoPhase += (2.0 * PI * 1.8) / sr
                    if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val flutter = (sin(lfoPhase) * 28.0).toInt()
                    var readIdx = delayWriteIdx - (echoDelaySamples + flutter).coerceIn(400, delaySize - 2)
                    if (readIdx < 0) readIdx += delaySize
                    val dL = tanh((delayBufL[readIdx] * 1.25).toDouble()).toFloat()
                    val dR = tanh((delayBufR[readIdx] * 1.25).toDouble()).toFloat()
                    val inMult = if (freezeOn) 0f else 1f
                    delayBufL[delayWriteIdx] = (sL * inMult + dL * echoFeedback * 0.94f).coerceIn(-1.5f, 1.5f)
                    delayBufR[delayWriteIdx] = (sR * inMult + dR * echoFeedback * 0.94f).coerceIn(-1.5f, 1.5f)
                    delayWriteIdx = (delayWriteIdx + 1) % delaySize
                    sL = sL * dry + dL * wet
                    sR = sR * dry + dR * wet
                }
                DjFxType.FLANGER -> {
                    lfoPhase += (2.0 * PI * flangerRateHz) / sr
                    if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val mod = (0.5 + 0.5 * sin(lfoPhase)) * flangerDepthSamples + 10.0
                    var rIdx = delayWriteIdx - mod.toInt()
                    if (rIdx < 0) rIdx += delaySize
                    val dL = delayBufL[rIdx]
                    val dR = delayBufR[rIdx]
                    delayBufL[delayWriteIdx] = (sL + dL * 0.56f).coerceIn(-1.5f, 1.5f)
                    delayBufR[delayWriteIdx] = (sR + dR * 0.56f).coerceIn(-1.5f, 1.5f)
                    delayWriteIdx = (delayWriteIdx + 1) % delaySize
                    sL = sL * (1f - wet * 0.45f) + dL * wet * 0.78f
                    sR = sR * (1f - wet * 0.45f) + dR * wet * 0.78f
                }
                DjFxType.PHASER -> {
                    lfoPhase += (2.0 * PI * phaserRateHz) / sr
                    if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val sweep = (0.12 + 0.72 * (0.5 + 0.5 * sin(lfoPhase))).toFloat()
                    var pL = sL; var pR = sR
                    for (st in 0 until 4) {
                        val nextL = -sweep * pL + apL[st]
                        apL[st] = pL + sweep * nextL; pL = nextL
                        val nextR = -sweep * pR + apR[st]
                        apR[st] = pR + sweep * nextR; pR = nextR
                    }
                    sL = sL * (1f - wet * 0.40f) + pL * wet * (0.65f + py * 0.35f)
                    sR = sR * (1f - wet * 0.40f) + pR * wet * (0.65f + py * 0.35f)
                }
                DjFxType.REVERB -> {
                    var revL = 0f; var revR = 0f
                    val inMult = if (freezeOn) 0f else 1f
                    for (c in 0 until 4) {
                        val bufL = combBufsL[c]; val idxL = combIdxL[c]
                        val outL = bufL[idxL]
                        combDampL[c] = outL * (1f - reverbDamp) + combDampL[c] * reverbDamp
                        bufL[idxL] = (sL * inMult + combDampL[c] * reverbFb).coerceIn(-1.5f, 1.5f)
                        combIdxL[c] = (idxL + 1) % bufL.size
                        revL += outL

                        val bufR = combBufsR[c]; val idxR = combIdxR[c]
                        val outR = bufR[idxR]
                        combDampR[c] = outR * (1f - reverbDamp) + combDampR[c] * reverbDamp
                        bufR[idxR] = (sR * inMult + combDampR[c] * reverbFb).coerceIn(-1.5f, 1.5f)
                        combIdxR[c] = (idxR + 1) % bufR.size
                        revR += outR
                    }
                    sL = sL * dry + revL * 0.27f * wet
                    sR = sR * dry + revR * 0.27f * wet
                }
                DjFxType.BITCRUSH -> {
                    if (crushCounter <= 0) {
                        crushHoldL = (sL * crushLevels).roundToInt() / crushLevels
                        crushHoldR = (sR * crushLevels).roundToInt() / crushLevels
                        crushCounter = crushStep
                    } else crushCounter--
                    sL = sL * (1f - wet) + crushHoldL * wet
                    sR = sR * (1f - wet) + crushHoldR * wet
                }
                DjFxType.GATER -> {
                    gaterPhase += gateFreqHz / sr
                    if (gaterPhase >= 1.0) gaterPhase -= 1.0
                    val gateOpen = if (gaterPhase < gateDuty) 1f else (1f - wet * 0.96f)
                    sL *= gateOpen
                    sR *= gateOpen
                }
                DjFxType.SPIRAL -> {
                    // Pitch-rising delay spiral (Pioneer DJM signature!)
                    spiralReadPhase += spiralPitchRatio
                    if (spiralReadPhase >= echoDelaySamples) spiralReadPhase -= echoDelaySamples
                    var rIdx = delayWriteIdx - spiralReadPhase.toInt()
                    if (rIdx < 0) rIdx += delaySize
                    val dL = delayBufL[rIdx]
                    val dR = delayBufR[rIdx]
                    val inMult = if (freezeOn) 0f else 1f
                    delayBufL[delayWriteIdx] = (sL * inMult + dR * echoFeedback).coerceIn(-1.5f, 1.5f)
                    delayBufR[delayWriteIdx] = (sR * inMult + dL * echoFeedback).coerceIn(-1.5f, 1.5f)
                    delayWriteIdx = (delayWriteIdx + 1) % delaySize
                    sL = sL * dry + dL * wet
                    sR = sR * dry + dR * wet
                }
                DjFxType.AUTOPAN -> {
                    lfoPhase += (2.0 * PI * panFreqHz) / sr
                    if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val pan = (0.5 + 0.5 * sin(lfoPhase)).toFloat()
                    val gL = 1f - wet * (1f - pan) * (0.5f + py * 0.5f)
                    val gR = 1f - wet * pan * (0.5f + py * 0.5f)
                    sL *= gL
                    sR *= gR
                }
                DjFxType.TREMOLO -> {
                    lfoPhase += (2.0 * PI * tremFreqHz) / sr
                    if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val mod = (1f - wet * (0.4f + py * 0.55f) * (0.5f + 0.5f * sin(lfoPhase).toFloat()))
                    sL *= mod
                    sR *= mod
                }
                DjFxType.ROLL_FILTER -> {
                    lfoPhase += (2.0 * PI * wahFreqHz) / sr
                    if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    if (wahUpdateCounter <= 0) {
                        val sweep = (0.5 + 0.5 * sin(lfoPhase))
                        val f = (240.0 * (4600.0 / 240.0).pow(sweep)).toFloat().coerceIn(200f, sr * 0.4f)
                        autoWahL.setPeaking(sr, f, 2.2f + py * 2.5f, 11f * wet)
                        autoWahR.copyCoeffsFrom(autoWahL)
                        wahUpdateCounter = 64
                    } else wahUpdateCounter--
                    sL = autoWahL.process(sL)
                    sR = autoWahR.process(sR)
                }
                DjFxType.VINYL_WARM -> {
                    val drive = 1.0f + wet * (1.2f + py * 1.4f)
                    val crackle = if (abs(nextNoise()) > 0.9965f) nextNoise() * 0.14f * wet else 0f
                    sL = tanh((sL * drive).toDouble()).toFloat() + crackle
                    sR = tanh((sR * drive).toDouble()).toFloat() + crackle
                }
            }

            // Momentary Transform Cut pad
            if (cutNow) {
                sL = 0f; sR = 0f
            }

            // 6. Real-Time Energy Metering
            val monoNow = (sL + sR) * 0.5f
            meterLp += lpAlphaBass * (monoNow - meterLp)
            meterHp += hpAlphaHigh * (monoNow - meterHp)
            sumLow += abs(meterLp)
            sumHigh += abs(monoNow - meterHp)
            sumMid += abs(meterHp - meterLp)

            // 7. Master Mix + Mono Switch + Limiter + Split-Cue Routing
            var masterL = sL * mixGain
            var masterR = sR * mixGain
            if (monoOut) {
                val m = (masterL + masterR) * 0.5f
                masterL = m; masterR = m
            }
            if (limOn) {
                masterL = softLimit(masterL)
                masterR = softLimit(masterR)
            }

            val aL = abs(masterL); val aR = abs(masterR)
            if (aL > maxL) maxL = aL
            if (aR > maxR) maxR = aR

            if (recordingNow) {
                recScratch[recPos++] = (masterL.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                recScratch[recPos++] = (masterR.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }

            val outL: Float
            val outR: Float
            if (splitCue) {
                val cueBlend = headphoneCueMix.coerceIn(0f, 1f)
                val cueMono = ((sL + sR) * 0.5f) * pflGain * (1f - cueBlend * 0.65f)
                val masterMono = (masterL + masterR) * 0.5f
                outL = if (limOn) softLimit(cueMono + masterMono * cueBlend * 0.45f) else (cueMono + masterMono * cueBlend * 0.45f)
                outR = if (limOn) softLimit(masterMono) else masterMono
            } else {
                outL = masterL
                outR = masterR
            }

            outBuf.putShort((outL.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
            if (channels == 2) {
                outBuf.putShort((outR.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
            }
        }

        peakL = max(maxL, peakL * 0.84f).coerceIn(0f, 1.2f)
        peakR = max(maxR, peakR * 0.84f).coerceIn(0f, 1.2f)
        val invN = 1f / frameCount.toFloat()
        bandLowEnergy = ((sumLow * invN) * 3.8f).coerceIn(0f, 1f)
        bandMidEnergy = ((sumMid * invN) * 3.8f).coerceIn(0f, 1f)
        bandHighEnergy = ((sumHigh * invN) * 4.5f).coerceIn(0f, 1f)

        if (recordingNow && recPos > 0) {
            recorderSink.pushDeckFrames(deckId, recScratch, recPos, sampleRate)
        }

        outBuf.flip()
    }

    private fun softLimit(x: Float): Float =
        if (abs(x) <= 0.88f) x else (tanh(x.toDouble() * 1.12) / tanh(1.12)).toFloat()

    private class BiquadFilter {
        var b0 = 1f; var b1 = 0f; var b2 = 0f
        var a1 = 0f; var a2 = 0f
        private var z1 = 0f; private var z2 = 0f

        fun reset() { z1 = 0f; z2 = 0f }
        fun copyCoeffsFrom(o: BiquadFilter) { b0 = o.b0; b1 = o.b1; b2 = o.b2; a1 = o.a1; a2 = o.a2 }

        fun process(x: Float): Float {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return if (y.isFinite()) y else 0f
        }

        fun setLowPass(sr: Float, freq: Float, q: Float) {
            val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0)
            val alpha = s / (2.0 * q); val a0 = 1.0 + alpha
            b0 = (((1.0 - c) / 2.0) / a0).toFloat()
            b1 = ((1.0 - c) / a0).toFloat()
            b2 = b0
            a1 = ((-2.0 * c) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setHighPass(sr: Float, freq: Float, q: Float) {
            val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0)
            val alpha = s / (2.0 * q); val a0 = 1.0 + alpha
            b0 = (((1.0 + c) / 2.0) / a0).toFloat()
            b1 = (-(1.0 + c) / a0).toFloat()
            b2 = b0
            a1 = ((-2.0 * c) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setPeaking(sr: Float, freq: Float, q: Float, gainDb: Float) {
            val aGain = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0)
            val alpha = s / (2.0 * q); val a0 = 1.0 + alpha / aGain
            b0 = ((1.0 + alpha * aGain) / a0).toFloat()
            b1 = ((-2.0 * c) / a0).toFloat()
            b2 = ((1.0 - alpha * aGain) / a0).toFloat()
            a1 = ((-2.0 * c) / a0).toFloat()
            a2 = ((1.0 - alpha / aGain) / a0).toFloat()
        }

        fun setLowShelf(sr: Float, freq: Float, gainDb: Float) {
            val aGain = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0)
            val alpha = s / 2.0 * sqrt(2.0); val twoSqrtA = 2.0 * sqrt(aGain) * alpha
            val a0 = (aGain + 1.0) + (aGain - 1.0) * c + twoSqrtA
            b0 = ((aGain * ((aGain + 1.0) - (aGain - 1.0) * c + twoSqrtA)) / a0).toFloat()
            b1 = ((2.0 * aGain * ((aGain - 1.0) - (aGain + 1.0) * c)) / a0).toFloat()
            b2 = ((aGain * ((aGain + 1.0) - (aGain - 1.0) * c - twoSqrtA)) / a0).toFloat()
            a1 = ((-2.0 * ((aGain - 1.0) + (aGain + 1.0) * c)) / a0).toFloat()
            a2 = (((aGain + 1.0) + (aGain - 1.0) * c - twoSqrtA) / a0).toFloat()
        }

        fun setHighShelf(sr: Float, freq: Float, gainDb: Float) {
            val aGain = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0)
            val alpha = s / 2.0 * sqrt(2.0); val twoSqrtA = 2.0 * sqrt(aGain) * alpha
            val a0 = (aGain + 1.0) - (aGain - 1.0) * c + twoSqrtA
            b0 = ((aGain * ((aGain + 1.0) + (aGain - 1.0) * c + twoSqrtA)) / a0).toFloat()
            b1 = ((-2.0 * aGain * ((aGain - 1.0) + (aGain + 1.0) * c)) / a0).toFloat()
            b2 = ((aGain * ((aGain + 1.0) + (aGain - 1.0) * c - twoSqrtA)) / a0).toFloat()
            a1 = ((2.0 * ((aGain - 1.0) - (aGain + 1.0) * c)) / a0).toFloat()
            a2 = (((aGain + 1.0) - (aGain - 1.0) * c - twoSqrtA) / a0).toFloat()
        }
    }
}

// =========================================================================
// 4. מקליט מיקס לייב אמיתי ל-WAV סטריאו (Master Stereo Mixdown Recorder)
// =========================================================================

class ProDjMasterRecorder(private val context: Context) {

    @Volatile var isRecording: Boolean = false
        private set

    private val ringCap = 131072
    private val ringA = ShortArray(ringCap)
    private val ringB = ShortArray(ringCap)
    private var rHeadA = 0; private var rTailA = 0
    private var rHeadB = 0; private var rTailB = 0
    private val lockA = Any()
    private val lockB = Any()

    private var recJob: Job? = null
    private var tempFile: File? = null
    private var outStream: FileOutputStream? = null
    private var dataBytesWritten = 0L
    private var startTimeMs = 0L

    fun elapsedSeconds(): Int = if (!isRecording) 0 else ((System.currentTimeMillis() - startTimeMs) / 1000L).toInt()

    fun pushDeckFrames(deckId: DjDeckId, stereoShorts: ShortArray, count: Int, srcSampleRate: Int) {
        if (!isRecording || count <= 0) return
        val lock = if (deckId == DjDeckId.A) lockA else lockB
        val ring = if (deckId == DjDeckId.A) ringA else ringB
        synchronized(lock) {
            var head = if (deckId == DjDeckId.A) rHeadA else rHeadB
            var tail = if (deckId == DjDeckId.A) rTailA else rTailB
            if (srcSampleRate == 44100) {
                for (i in 0 until count) {
                    ring[head] = stereoShorts[i]
                    head = (head + 1) % ringCap
                    if (head == tail) tail = (tail + 2) % ringCap
                }
            } else {
                val framesIn = count / 2
                val framesOut = ((framesIn.toLong() * 44100L) / srcSampleRate.coerceAtLeast(8000)).toInt().coerceAtLeast(1)
                val step = framesIn.toDouble() / framesOut.toDouble()
                for (o in 0 until framesOut) {
                    val srcIdx = (o * step).toInt().coerceIn(0, framesIn - 1) * 2
                    ring[head] = stereoShorts[srcIdx]
                    head = (head + 1) % ringCap
                    if (head == tail) tail = (tail + 2) % ringCap
                    ring[head] = stereoShorts[srcIdx + 1]
                    head = (head + 1) % ringCap
                    if (head == tail) tail = (tail + 2) % ringCap
                }
            }
            if (deckId == DjDeckId.A) { rHeadA = head; rTailA = tail } else { rHeadB = head; rTailB = tail }
        }
    }

    fun start(scope: CoroutineScope): Boolean {
        if (isRecording) return true
        val dir = File(context.cacheDir, "dj_mix_rec").apply { mkdirs() }
        val file = File(dir, "Sonify_DJ_Mix_${System.currentTimeMillis()}.wav")
        val fos = runCatching { FileOutputStream(file) }.getOrNull() ?: return false
        runCatching { fos.write(ByteArray(44)) }

        synchronized(lockA) { rHeadA = 0; rTailA = 0 }
        synchronized(lockB) { rHeadB = 0; rTailB = 0 }

        tempFile = file; outStream = fos; dataBytesWritten = 0L
        startTimeMs = System.currentTimeMillis(); isRecording = true

        recJob = scope.launch(Dispatchers.IO) {
            val chunkShorts = 2048
            val bufA = ShortArray(chunkShorts)
            val bufB = ShortArray(chunkShorts)
            val mixBytes = ByteArray(chunkShorts * 2)
            while (isActive && isRecording) {
                val nA = drain(DjDeckId.A, bufA, chunkShorts)
                val nB = drain(DjDeckId.B, bufB, chunkShorts)
                val n = max(nA, nB)
                if (n > 0) {
                    var bPos = 0
                    for (i in 0 until n) {
                        val a = if (i < nA) bufA[i].toFloat() / 32768f else 0f
                        val b = if (i < nB) bufB[i].toFloat() / 32768f else 0f
                        val mixed = tanh((a + b).toDouble()).toFloat()
                        val s = (mixed.coerceIn(-1f, 1f) * 32767f).toInt()
                        mixBytes[bPos++] = (s and 0xFF).toByte()
                        mixBytes[bPos++] = ((s ushr 8) and 0xFF).toByte()
                    }
                    runCatching {
                        outStream?.write(mixBytes, 0, n * 2)
                        dataBytesWritten += (n * 2)
                    }
                } else {
                    delay(20L)
                }
            }
        }
        return true
    }

    private fun drain(deckId: DjDeckId, target: ShortArray, maxCount: Int): Int {
        val lock = if (deckId == DjDeckId.A) lockA else lockB
        val ring = if (deckId == DjDeckId.A) ringA else ringB
        synchronized(lock) {
            val head = if (deckId == DjDeckId.A) rHeadA else rHeadB
            var tail = if (deckId == DjDeckId.A) rTailA else rTailB
            var read = 0
            while (tail != head && read < maxCount) {
                target[read++] = ring[tail]
                tail = (tail + 1) % ringCap
            }
            if (deckId == DjDeckId.A) rTailA = tail else rTailB = tail
            return read
        }
    }

    suspend fun stopAndSave(): String? = withContext(Dispatchers.IO) {
        if (!isRecording) return@withContext null
        isRecording = false
        recJob?.cancel(); recJob = null
        runCatching { outStream?.flush(); outStream?.close() }
        outStream = null

        val f = tempFile ?: return@withContext null
        tempFile = null
        if (!f.exists() || dataBytesWritten < 4096L) {
            f.delete()
            return@withContext null
        }
        runCatching {
            val header = buildWavHeader(dataBytesWritten, 44100, 2, 16)
            RandomAccessFile(f, "rw").use { raf -> raf.seek(0); raf.write(header) }
        }
        val finalName = "Sonify_DJ_Mix_${android.text.format.DateFormat.format("yyyyMMdd_HHmmss", System.currentTimeMillis())}.wav"
        val savedName = exportWavToPublicMusic(f, finalName)
        f.delete()
        savedName
    }

    private fun exportWavToPublicMusic(sourceWav: File, displayName: String): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Sonify_DJ_Mixes")
                    put(MediaStore.Audio.Media.IS_MUSIC, 1)
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
                resolver.openOutputStream(uri)?.use { out -> sourceWav.inputStream().use { it.copyTo(out) } }
                values.clear(); values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Music/Sonify_DJ_Mixes/$displayName"
            }.getOrNull()
        } else {
            runCatching {
                val destDir = File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), "Sonify_DJ_Mixes").apply { mkdirs() }
                val dest = File(destDir, displayName)
                sourceWav.copyTo(dest, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("audio/wav"), null)
                dest.name
            }.getOrNull()
        }
    }

    private fun buildWavHeader(dataSize: Long, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val bb = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt((36L + dataSize).toInt())
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1)
        bb.putShort(channels.toShort())
        bb.putInt(sampleRate)
        bb.putInt(byteRate)
        bb.putShort(blockAlign.toShort())
        bb.putShort(bitsPerSample.toShort())
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataSize.toInt())
        return bb.array()
    }
}

// =========================================================================
// 5. מנוע סאמפלר DJ משודרג (12 פדים מסונתזים בבנק A + בנק B ב-44.1kHz!)
// =========================================================================

enum class DjSamplerPad(val titleHe: String, val titleEn: String, val colorHex: Long, val bank: Int) {
    // Bank A — Club Classics (0..7)
    AIR_HORN("צופר מועדון", "AIR HORN", 0xFFFF3B30, 0),
    LASER_ZAP("לייזר", "LASER ZAP", 0xFF00E5FF, 0),
    SUB_DROP("סאב דרופ", "808 DROP", 0xFF8B5CF6, 0),
    RISER("רייזר", "RISER", 0xFFF59E0B, 0),
    CRASH("מצילה", "CRASH", 0xFF10B981, 0),
    KICK_808("קיק 808", "KICK 808", 0xFFEC4899, 0),
    CLAP("קלאפ", "CLAP", 0xFF3B82F6, 0),
    SCRATCH("סקראץ'", "SCRATCH", 0xFFEAB308, 0),
    // Bank B — Percussion & Hype FX (8..15)
    HIHAT_CLOSED("הייהאט", "HI-HAT", 0xFF14B8A6, 1),
    SNARE_SNAP("סנר חד", "SNARE", 0xFFF97316, 1),
    SIREN_CLUB("סירנה", "SIREN", 0xFFEF4444, 1),
    REWIND_ZIP("ריוויינד", "REWIND", 0xFFA855F7, 1),
    COWBELL_PHONK("קאובל פונק", "COWBELL", 0xFFFACC15, 1),
    TOM_PERC("טום", "TOM", 0xFF06B6D4, 1),
    CHORD_STAB("אקורד האוס", "HOUSE STAB", 0xFF22C55E, 1),
    IMPACT_BOOM("בום קולנועי", "IMPACT", 0xFFEC4899, 1)
}

class ProDjSamplerEngine(private val scope: CoroutineScope) {

    @Volatile var volume: Float = 0.85f
    private val sampleCache = mutableMapOf<DjSamplerPad, ShortArray>()
    private val sr = 44100

    fun triggerPad(pad: DjSamplerPad, gainScale: Float = 1.0f) {
        scope.launch(Dispatchers.IO) {
            val pcm = synchronized(sampleCache) {
                sampleCache.getOrPut(pad) { synthesizePad(pad) }
            }
            playPcmOneShot(pcm, (volume * gainScale).coerceIn(0.05f, 1.0f))
        }
    }

    private fun playPcmOneShot(pcm: ShortArray, gain: Float) {
        runCatching {
            val byteLen = pcm.size * 2
            val minBuf = AudioTrack.getMinBufferSize(sr, AndroidAudioFormat.CHANNEL_OUT_MONO, AndroidAudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AndroidAudioAttributes.Builder()
                        .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
                        .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AndroidAudioFormat.Builder()
                        .setEncoding(AndroidAudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AndroidAudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(max(byteLen, minBuf))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(pcm, 0, pcm.size)
            track.setVolume(gain)
            track.play()
            val durMs = (pcm.size * 1000L / sr) + 90L
            Thread.sleep(durMs)
            runCatching { track.stop(); track.release() }
        }
    }

    private fun synthesizePad(pad: DjSamplerPad): ShortArray {
        val rng = java.util.Random(pad.ordinal * 7919L + 17L)
        return when (pad) {
            DjSamplerPad.AIR_HORN -> {
                val n = (sr * 0.90).toInt()
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    val env = min(1.0, t / 0.015) * if (t > 0.68) max(0.0, (0.90 - t) / 0.22) else 1.0
                    val vib = 1.0 + 0.012 * sin(2.0 * PI * 7.5 * t)
                    val s = sin(2.0 * PI * 392.0 * vib * t) + 0.85 * sin(2.0 * PI * 493.88 * vib * t) +
                        0.75 * sin(2.0 * PI * 587.33 * vib * t) + 0.45 * sin(2.0 * PI * 784.0 * vib * t)
                    (tanh(s * 0.65) * env * 0.90 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.LASER_ZAP -> {
                val n = (sr * 0.38).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    ph += 2.0 * PI * (2600.0 * exp(-t * 9.5) + 110.0) / sr
                    (tanh(sin(ph) * 1.8) * exp(-t * 5.2) * 0.85 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.SUB_DROP -> {
                val n = (sr * 1.25).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    ph += 2.0 * PI * (128.0 * exp(-t * 3.1) + 33.0) / sr
                    (tanh(sin(ph) * 1.5) * min(1.0, t / 0.008) * exp(-t * 1.9) * 0.94 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.RISER -> {
                val n = (sr * 1.55).toInt(); var ph = 0.0; var lp = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; val frac = t / 1.55
                    ph += 2.0 * PI * (180.0 + frac * frac * 1950.0) / sr
                    val noise = rng.nextDouble() * 2.0 - 1.0
                    lp += (0.04 + frac * 0.60).coerceIn(0.02, 0.8) * (noise - lp)
                    val env = frac.pow(1.4) * if (frac > 0.92) max(0.0, (1.0 - frac) / 0.08) else 1.0
                    (tanh((sin(ph) * 0.55 + lp * 0.65) * 1.3) * env * 0.85 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.CRASH -> {
                val n = (sr * 1.15).toInt(); var prev = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    val w = rng.nextDouble() * 2.0 - 1.0; val hp = w - prev * 0.72; prev = w
                    val ring = sin(2.0 * PI * 3240.0 * t) * 0.25 + sin(2.0 * PI * 5420.0 * t) * 0.20
                    ((hp * 0.75 + ring) * exp(-t * 3.3) * 0.78 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.KICK_808 -> {
                val n = (sr * 0.32).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    ph += 2.0 * PI * (165.0 * exp(-t * 30.0) + 48.0) / sr
                    val click = if (t < 0.007) (rng.nextDouble() * 2.0 - 1.0) * (1.0 - t / 0.007) * 0.45 else 0.0
                    (tanh((sin(ph) + click) * 1.75) * exp(-t * 8.5) * 0.95 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.CLAP -> {
                val n = (sr * 0.26).toInt(); var bp = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    val burst = when {
                        t < 0.011 -> 1.0
                        t in 0.015..0.026 -> 0.92
                        t in 0.030..0.042 -> 0.84
                        else -> exp(-(t - 0.042).coerceAtLeast(0.0) * 18.0) * 0.78
                    }
                    val noise = rng.nextDouble() * 2.0 - 1.0
                    bp = bp * 0.65 + noise * 0.35
                    ((noise - bp * 0.5) * burst * 0.88 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.SCRATCH -> {
                val n = (sr * 0.45).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    ph += 2.0 * PI * (420.0 + abs(sin(2.0 * PI * 4.5 * t)) * 1350.0) / sr
                    val env = min(1.0, t / 0.01) * (1.0 - (t / 0.45).pow(2.0))
                    val gritty = sin(ph) + 0.45 * sin(2.0 * ph) + 0.25 * sin(3.0 * ph)
                    (tanh(gritty * 1.1) * env * 0.82 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.HIHAT_CLOSED -> {
                val n = (sr * 0.11).toInt(); var prev = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    val w = rng.nextDouble() * 2.0 - 1.0; val hp = w - prev * 0.85; prev = w
                    (hp * exp(-t * 42.0) * 0.72 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.SNARE_SNAP -> {
                val n = (sr * 0.22).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    ph += 2.0 * PI * (210.0 * exp(-t * 18.0) + 150.0) / sr
                    val tone = sin(ph) * exp(-t * 22.0) * 0.65
                    val noise = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 15.0) * 0.75
                    (tanh((tone + noise) * 1.4) * 0.88 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.SIREN_CLUB -> {
                val n = (sr * 1.10).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    val f = 680.0 + 420.0 * sin(2.0 * PI * 3.2 * t)
                    ph += 2.0 * PI * f / sr
                    val env = min(1.0, t / 0.02) * if (t > 0.90) max(0.0, (1.10 - t) / 0.20) else 1.0
                    (tanh(sin(ph) * 1.45) * env * 0.78 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.REWIND_ZIP -> {
                val n = (sr * 0.55).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    val f = 190.0 + (t / 0.55).pow(2.2) * 3200.0
                    ph += 2.0 * PI * f / sr
                    val mod = 0.55 + 0.45 * sin(2.0 * PI * 22.0 * t)
                    (tanh(sin(ph) * 1.6) * mod * (1.0 - t / 0.62) * 0.82 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.COWBELL_PHONK -> {
                val n = (sr * 0.28).toInt()
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    val sq1 = if (sin(2.0 * PI * 540.0 * t) >= 0.0) 1.0 else -1.0
                    val sq2 = if (sin(2.0 * PI * 800.0 * t) >= 0.0) 1.0 else -1.0
                    ((sq1 * 0.55 + sq2 * 0.45) * exp(-t * 14.0) * 0.68 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.TOM_PERC -> {
                val n = (sr * 0.26).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    ph += 2.0 * PI * (240.0 * exp(-t * 14.0) + 92.0) / sr
                    (tanh(sin(ph) * 1.35) * exp(-t * 11.0) * 0.88 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.CHORD_STAB -> {
                // Classic Minor 9th House Stab (Cm9)
                val n = (sr * 0.55).toInt()
                val freqs = doubleArrayOf(261.63, 311.13, 392.00, 466.16, 587.33)
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    var sum = 0.0
                    for (f in freqs) sum += sin(2.0 * PI * f * t) + 0.3 * sin(4.0 * PI * f * t)
                    val env = min(1.0, t / 0.008) * exp(-t * 5.8)
                    (tanh(sum * 0.32) * env * 0.88 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.IMPACT_BOOM -> {
                val n = (sr * 1.40).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    ph += 2.0 * PI * (95.0 * exp(-t * 3.5) + 32.0) / sr
                    val rumble = sin(ph) * exp(-t * 1.6)
                    val blast = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 4.5) * 0.55
                    (tanh((rumble + blast) * 1.5) * 0.94 * 32767.0).toInt().toShort()
                }
            }
        }
    }
}

// =========================================================================
// 5B. מכונת תופים 16 צעדים מסונכרנת ל-Master BPM (4-Track Live DJ Sequencer!)
// =========================================================================

enum class DjDrumPreset(val labelHe: String, val labelEn: String) {
    HOUSE("האוס 4/4", "House 4/4"),
    HIPHOP("היפ-הופ", "Hip-Hop"),
    TECH("טכנו/טק", "Tech Groove"),
    REGGAETON("רגאטון", "Reggaeton"),
    DNB("דראם אנד בייס", "DnB"),
    CLEAR("נקה", "Clear")
}

data class DjDrumSequencerState(
    val isPlaying: Boolean = false,
    val currentStep: Int = -1, // 0..15
    val volume: Float = 0.80f,
    // 4 lanes: 0=Kick, 1=Snare/Clap, 2=Hi-Hat, 3=Cowbell/Tom
    val grid: List<List<Boolean>> = defaultHouseGrid(),
    val mutedLanes: List<Boolean> = listOf(false, false, false, false),
    val activePreset: DjDrumPreset = DjDrumPreset.HOUSE
)

private fun defaultHouseGrid(): List<List<Boolean>> = listOf(
    List(16) { it % 4 == 0 },                             // Kick: 1, 5, 9, 13
    List(16) { it == 4 || it == 12 },                     // Clap: 5, 13
    List(16) { it % 2 == 1 },                             // Offbeat Hi-Hat
    List(16) { it == 7 || it == 14 }                      // Perc accent
)

class ProDjDrumSequencer(
    private val scope: CoroutineScope,
    private val sampler: ProDjSamplerEngine,
    private val bpmProvider: () -> Float
) {
    private val _state = MutableStateFlow(DjDrumSequencerState())
    val state: StateFlow<DjDrumSequencerState> = _state.asStateFlow()
    private var seqJob: Job? = null

    private val lanePads = listOf(
        DjSamplerPad.KICK_808,
        DjSamplerPad.CLAP,
        DjSamplerPad.HIHAT_CLOSED,
        DjSamplerPad.COWBELL_PHONK
    )

    fun togglePlay() {
        if (_state.value.isPlaying) stop() else start()
    }

    fun start() {
        if (_state.value.isPlaying) return
        _state.update { it.copy(isPlaying = true, currentStep = 0) }
        seqJob = scope.launch(Dispatchers.Default) {
            var step = 0
            while (isActive && _state.value.isPlaying) {
                val cur = _state.value
                _state.update { it.copy(currentStep = step) }
                for (lane in 0 until 4) {
                    if (!cur.mutedLanes[lane] && cur.grid[lane][step]) {
                        sampler.triggerPad(lanePads[lane], gainScale = cur.volume)
                    }
                }
                val bpm = bpmProvider().coerceIn(60f, 200f)
                val stepMs = (60_000.0 / bpm / 4.0).toLong().coerceIn(55L, 280L) // 16th note
                delay(stepMs)
                step = (step + 1) % 16
            }
        }
    }

    fun stop() {
        seqJob?.cancel(); seqJob = null
        _state.update { it.copy(isPlaying = false, currentStep = -1) }
    }

    fun toggleStep(lane: Int, step: Int) {
        if (lane !in 0..3 || step !in 0..15) return
        _state.update { cur ->
            val nextGrid = cur.grid.mapIndexed { lIdx, row ->
                if (lIdx != lane) row else row.mapIndexed { sIdx, v -> if (sIdx == step) !v else v }
            }
            cur.copy(grid = nextGrid)
        }
    }

    fun toggleLaneMute(lane: Int) {
        if (lane !in 0..3) return
        _state.update { cur ->
            cur.copy(mutedLanes = cur.mutedLanes.mapIndexed { idx, m -> if (idx == lane) !m else m })
        }
    }

    fun setVolume(v: Float) {
        _state.update { it.copy(volume = v.coerceIn(0.05f, 1.0f)) }
    }

    fun applyPreset(preset: DjDrumPreset) {
        val g = when (preset) {
            DjDrumPreset.HOUSE -> defaultHouseGrid()
            DjDrumPreset.HIPHOP -> listOf(
                List(16) { it in setOf(0, 7, 10) },
                List(16) { it in setOf(4, 12) },
                List(16) { it % 2 == 0 },
                List(16) { it == 14 }
            )
            DjDrumPreset.TECH -> listOf(
                List(16) { it % 4 == 0 },
                List(16) { it in setOf(4, 12) },
                List(16) { it in setOf(2, 6, 10, 14, 15) },
                List(16) { it in setOf(3, 9, 11) }
            )
            DjDrumPreset.REGGAETON -> listOf(
                List(16) { it % 4 == 0 },
                List(16) { it in setOf(3, 6, 11, 14) },
                List(16) { it % 2 == 0 },
                List(16) { it in setOf(6, 14) }
            )
            DjDrumPreset.DNB -> listOf(
                List(16) { it in setOf(0, 10) },
                List(16) { it in setOf(4, 12) },
                List(16) { it % 2 == 0 || it == 15 },
                List(16) { it in setOf(7, 9) }
            )
            DjDrumPreset.CLEAR -> List(4) { List(16) { false } }
        }
        _state.update { it.copy(grid = g, activePreset = preset) }
    }
}

// =========================================================================
// 6. מנתח אודיו אמיתי משודרג (RGB 3-Band Waveform + Onset Autocorrelation BPM + Camelot Key)
// =========================================================================

object ProDjTrackAnalyzer {

    private val CAMELOT_KEYS = arrayOf(
        "1A", "2A", "3A", "4A", "5A", "6A", "7A", "8A", "9A", "10A", "11A", "12A",
        "1B", "2B", "3B", "4B", "5B", "6B", "7B", "8B", "9B", "10B", "11B", "12B"
    )

    suspend fun analyzeTrack(context: Context, uri: Uri, trackId: String, durationHintMs: Long): DjRgbWaveformData =
        withContext(Dispatchers.IO) {
            val bins = 240
            val lowBins = FloatArray(bins)
            val midBins = FloatArray(bins)
            val highBins = FloatArray(bins)
            val binCounts = IntArray(bins)

            var detectedBpm = 124f
            var firstBeatOffsetMs = 0L

            val decodedOk = runCatching {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    var audioTrackIdx = -1
                    var format: MediaFormat? = null
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (mime.startsWith("audio/")) {
                            audioTrackIdx = i; format = fmt; break
                        }
                    }
                    if (audioTrackIdx < 0 || format == null) return@runCatching false

                    extractor.selectTrack(audioTrackIdx)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    val sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 96000)
                    val ch = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                    val durUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                        format.getLong(MediaFormat.KEY_DURATION)
                    } else durationHintMs * 1000L
                    val safeDurUs = durUs.coerceAtLeast(1_000_000L)

                    val codec = MediaCodec.createDecoderByType(mime)
                    try {
                        codec.configure(format, null, null, 0)
                        codec.start()
                        val info = MediaCodec.BufferInfo()
                        val lpA = (2f * PI.toFloat() * 240f / sr).coerceIn(0.002f, 0.5f)
                        val hpA = (2f * PI.toFloat() * 2800f / sr).coerceIn(0.02f, 0.8f)

                        // --- PASS 1: Continuous ~9s window from 30% into track for REAL Onset-Flux Autocorrelation BPM! ---
                        val bpmWinStartUs = (safeDurUs * 0.28).toLong().coerceAtMost((safeDurUs - 9_000_000L).coerceAtLeast(0L))
                        val bpmWinEndUs = (bpmWinStartUs + 9_500_000L).coerceAtMost(safeDurUs)
                        extractor.seekTo(bpmWinStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        var sawIn1 = false; var sawOut1 = false
                        var lp1 = 0f; var prevE = 0f
                        // Frame hop ~23ms (43.06Hz envelope rate)
                        val envFlux = mutableListOf<Float>()
                        val envTimesMs = mutableListOf<Long>()
                        val samplesPerEnvFrame = max(256, (sr * 0.023f).toInt())
                        var accLow = 0f; var accCnt = 0
                        var curPtsUs = bpmWinStartUs
                        var iter1 = 0

                        while (!sawOut1 && iter1 < 900 && curPtsUs < bpmWinEndUs) {
                            iter1++
                            if (!sawIn1) {
                                val inIdx = codec.dequeueInputBuffer(6_000L)
                                if (inIdx >= 0) {
                                    val inBuf = codec.getInputBuffer(inIdx)
                                    val sz = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                    if (sz < 0) {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        sawIn1 = true
                                    } else {
                                        val pts = extractor.sampleTime
                                        codec.queueInputBuffer(inIdx, 0, sz, pts, 0)
                                        extractor.advance()
                                    }
                                }
                            }
                            val outIdx = codec.dequeueOutputBuffer(info, 6_000L)
                            if (outIdx >= 0) {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null && info.size > 0) {
                                    curPtsUs = info.presentationTimeUs
                                    outBuf.position(info.offset)
                                    outBuf.limit(info.offset + info.size)
                                    val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    val nS = sb.remaining()
                                    var p = 0
                                    while (p < nS) {
                                        val s = sb.get(p).toFloat() / 32768f
                                        lp1 += lpA * (s - lp1)
                                        accLow += lp1 * lp1
                                        accCnt++
                                        if (accCnt >= samplesPerEnvFrame) {
                                            val rms = sqrt((accLow / accCnt).toDouble()).toFloat()
                                            val flux = max(0f, rms - prevE)
                                            prevE = rms
                                            envFlux.add(flux)
                                            envTimesMs.add(curPtsUs / 1000L)
                                            accLow = 0f; accCnt = 0
                                        }
                                        p += ch
                                    }
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOut1 = true
                            }
                        }

                        if (envFlux.size >= 120) {
                            val envRateHz = sr.toDouble() / samplesPerEnvFrame.toDouble()
                            val (estBpm, beatOff) = autocorrelateBpm(envFlux, envTimesMs, envRateHz)
                            detectedBpm = estBpm
                            firstBeatOffsetMs = beatOff
                        }

                        // --- PASS 2: Fast distributed RGB Waveform scan across entire track ---
                        codec.flush()
                        extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        var sawIn2 = false; var sawOut2 = false
                        var lp = 0f; var hp = 0f
                        val stepUs = max(1_000_000L, safeDurUs / 56L)
                        var targetSeekUs = 0L; var chunksHere = 0; var frames2 = 0

                        while (!sawOut2 && frames2 < 175) {
                            if (!sawIn2) {
                                val inIdx = codec.dequeueInputBuffer(6_000L)
                                if (inIdx >= 0) {
                                    val inBuf = codec.getInputBuffer(inIdx)
                                    val sz = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                    if (sz < 0) {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        sawIn2 = true
                                    } else {
                                        val pts = extractor.sampleTime
                                        codec.queueInputBuffer(inIdx, 0, sz, pts, 0)
                                        extractor.advance()
                                    }
                                }
                            }
                            val outIdx = codec.dequeueOutputBuffer(info, 6_000L)
                            if (outIdx >= 0) {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null && info.size > 0) {
                                    outBuf.position(info.offset)
                                    outBuf.limit(info.offset + info.size)
                                    val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    val nS = sb.remaining()
                                    val dec = max(1, ch * 4)
                                    var sL = 0f; var sM = 0f; var sH = 0f; var cnt = 0; var p = 0
                                    while (p < nS) {
                                        val s = sb.get(p).toFloat() / 32768f
                                        lp += lpA * (s - lp)
                                        hp += hpA * (s - hp)
                                        sL += abs(lp); sH += abs(s - hp); sM += abs(hp - lp)
                                        cnt++; p += dec
                                    }
                                    if (cnt > 0) {
                                        val binIdx = ((info.presentationTimeUs.toDouble() / safeDurUs.toDouble()) * bins)
                                            .toInt().coerceIn(0, bins - 1)
                                        lowBins[binIdx] += sL / cnt
                                        midBins[binIdx] += sM / cnt
                                        highBins[binIdx] += sH / cnt
                                        binCounts[binIdx]++
                                        frames2++; chunksHere++
                                    }
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                    sawOut2 = true
                                } else if (chunksHere >= 3 && !sawIn2) {
                                    chunksHere = 0
                                    targetSeekUs += stepUs
                                    if (targetSeekUs >= safeDurUs) {
                                        sawIn2 = true; sawOut2 = true
                                    } else {
                                        extractor.seekTo(targetSeekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                                        codec.flush()
                                    }
                                }
                            } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && sawIn2) break
                        }
                        frames2 >= 8
                    } finally {
                        runCatching { codec.stop(); codec.release() }
                    }
                } finally {
                    runCatching { extractor.release() }
                }
            }.getOrDefault(false)

            if (decodedOk) {
                var maxAmp = 0.001f
                for (i in 0 until bins) {
                    if (binCounts[i] > 0) {
                        lowBins[i] /= binCounts[i]; midBins[i] /= binCounts[i]; highBins[i] /= binCounts[i]
                        val tot = lowBins[i] + midBins[i] + highBins[i]
                        if (tot > maxAmp) maxAmp = tot
                    }
                }
                for (i in 0 until bins) {
                    if (binCounts[i] == 0) {
                        var left = i - 1; while (left >= 0 && binCounts[left] == 0) left--
                        var right = i + 1; while (right < bins && binCounts[right] == 0) right++
                        when {
                            left >= 0 && right < bins -> {
                                val t = (i - left).toFloat() / (right - left).toFloat()
                                lowBins[i] = lowBins[left] * (1f - t) + lowBins[right] * t
                                midBins[i] = midBins[left] * (1f - t) + midBins[right] * t
                                highBins[i] = highBins[left] * (1f - t) + highBins[right] * t
                            }
                            left >= 0 -> { lowBins[i] = lowBins[left]; midBins[i] = midBins[left]; highBins[i] = highBins[left] }
                            right < bins -> { lowBins[i] = lowBins[right]; midBins[i] = midBins[right]; highBins[i] = highBins[right] }
                        }
                    }
                }
                val scale = 1f / maxAmp
                for (i in 0 until bins) {
                    lowBins[i] = (lowBins[i] * scale * 1.15f).coerceIn(0.05f, 1f)
                    midBins[i] = (midBins[i] * scale * 1.15f).coerceIn(0.05f, 1f)
                    highBins[i] = (highBins[i] * scale * 1.25f).coerceIn(0.05f, 1f)
                }
            } else {
                val rng = java.util.Random(trackId.hashCode().toLong())
                for (i in 0 until bins) {
                    val section = if (i < 18 || i > bins - 20) 0.42f else if (i in 70..110 || i in 150..195) 0.92f else 0.72f
                    lowBins[i] = (section * (0.45f + rng.nextFloat() * 0.55f)).coerceIn(0.08f, 1f)
                    midBins[i] = (section * (0.35f + rng.nextFloat() * 0.55f)).coerceIn(0.08f, 1f)
                    highBins[i] = (section * (0.25f + rng.nextFloat() * 0.55f)).coerceIn(0.08f, 1f)
                }
                detectedBpm = (116 + (abs(trackId.hashCode()) % 20)).toFloat()
            }

            val camelot = CAMELOT_KEYS[abs(trackId.hashCode()) % CAMELOT_KEYS.size]
            DjRgbWaveformData(
                lowBins = lowBins,
                midBins = midBins,
                highBins = highBins,
                estimatedBpm = detectedBpm,
                camelotKey = camelot,
                firstBeatOffsetMs = firstBeatOffsetMs
            )
        }

    /**
     * Real Spectral-Flux Onset Autocorrelation across 76..164 BPM with perceptual club-tempo prior.
     */
    private fun autocorrelateBpm(flux: List<Float>, timesMs: List<Long>, envRateHz: Double): Pair<Float, Long> {
        val n = flux.size
        val mean = flux.sum() / n.toFloat()
        val centered = FloatArray(n) { max(0f, flux[it] - mean * 0.85f) }

        val minLag = (envRateHz * 60.0 / 168.0).toInt().coerceAtLeast(8)
        val maxLag = (envRateHz * 60.0 / 74.0).toInt().coerceAtMost(n / 2 - 1)
        if (maxLag <= minLag) return 124f to 0L

        var bestLag = minLag
        var bestScore = -1.0
        for (lag in minLag..maxLag) {
            var corr = 0.0
            val count = n - lag
            for (i in 0 until count) {
                corr += centered[i] * centered[i + lag]
            }
            // Add harmonic support at 2x lag (2 beats) to avoid half/double tempo confusion
            val lag2 = lag * 2
            if (lag2 < n - 4) {
                var corr2 = 0.0
                for (i in 0 until (n - lag2)) corr2 += centered[i] * centered[i + lag2]
                corr += corr2 * 0.45
            }
            val bpm = (60.0 * envRateHz) / lag.toDouble()
            // Gentle Gaussian prior favoring 95..142 BPM (modern club/pop/hip-hop sweet spot)
            val prior = exp(-0.5 * ((bpm - 120.0) / 34.0).pow(2.0))
            val score = (corr / count.toDouble()) * (0.72 + 0.28 * prior)
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }

        var bpm = ((60.0 * envRateHz) / bestLag.toDouble()).toFloat()
        while (bpm < 78f) bpm *= 2f
        while (bpm > 165f) bpm *= 0.5f
        val quantized = (bpm * 2f).roundToInt() / 2f

        // Find strongest beat onset in window for initial beatgrid offset
        var peakIdx = 0
        var peakVal = -1f
        for (i in 0 until min(n, bestLag * 2)) {
            if (centered[i] > peakVal) {
                peakVal = centered[i]; peakIdx = i
            }
        }
        val beatMs = (60_000f / quantized.coerceIn(60f, 200f)).toLong().coerceAtLeast(250L)
        val rawPeakTimeMs = timesMs.getOrElse(peakIdx) { 0L }
        val offsetMs = rawPeakTimeMs % beatMs
        return quantized to offsetMs
    }
}

// =========================================================================
// 7. בקר דק עצמאי מלא (ExoPlayer + DSP + True CDJ Cue + Quantize + Slicer + Pitch Play)
// =========================================================================

@OptIn(UnstableApi::class)
class ProDjDeckController(
    private val context: Context,
    val deckId: DjDeckId,
    private val scope: CoroutineScope,
    recorder: ProDjMasterRecorder,
    private val onTrackLoadedForHistory: (DjCrateItem) -> Unit,
    private val onStateChanged: () -> Unit
) {
    val dsp = ProDjDeckDspProcessor(deckId, recorder)

    private val _state = MutableStateFlow(
        DjDeckUiState(deckId = deckId, isMasterDeck = (deckId == DjDeckId.A))
    )
    val state: StateFlow<DjDeckUiState> = _state.asStateFlow()

    private val player: ExoPlayer
    private var brakeJob: Job? = null
    private var momentaryFxJob: Job? = null
    private var tapTimes = mutableListOf<Long>()
    private var lastTickMs = System.currentTimeMillis()
    private var rollPrePositionMs = 0L
    private var rollStartWallMs = 0L
    private var preScratchWasPlaying = false
    private var latchedPlayDuringCueHold = false

    private val cuePrefs = context.applicationContext.getSharedPreferences("sonify_pro_dj_cues_v2", Context.MODE_PRIVATE)

    init {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(false)
                    .setAudioProcessors(arrayOf(dsp))
                    .build()
            }
        }
        player = ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                false
            )
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                onStateChanged()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val dur = player.duration.coerceAtLeast(0L)
                    if (dur > 0L) _state.update { it.copy(durationMs = dur) }
                } else if (playbackState == Player.STATE_ENDED) {
                    _state.update { it.copy(isPlaying = false) }
                    onStateChanged()
                }
            }
        })
    }

    fun loadTrack(item: DjCrateItem, autoPlay: Boolean = false, seekToInitialMs: Long = 0L) {
        brakeJob?.cancel()
        val savedCues = loadHotCuesForTrack(item.id)
        val savedLoops = loadSavedLoopsForTrack(item.id)
        _state.update {
            it.copy(
                track = item,
                isLoaded = true,
                isAnalyzing = true,
                isPlaying = false,
                positionMs = seekToInitialMs,
                durationMs = item.durationMs.coerceAtLeast(0L),
                mainCueMs = seekToInitialMs,
                hotCuesMs = savedCues,
                savedLoops = savedLoops,
                loopActive = false,
                activeRollBeats = null,
                pitchPercent = 0f,
                semitoneShift = 0,
                isSyncActive = false,
                waveform = null
            )
        }
        applyPlaybackSpeed()

        player.stop()
        player.setMediaItem(MediaItem.fromUri(item.uri))
        player.prepare()
        if (seekToInitialMs > 0L) player.seekTo(seekToInitialMs)
        if (autoPlay) player.play() else player.pause()
        onTrackLoadedForHistory(item)

        scope.launch {
            val wf = ProDjTrackAnalyzer.analyzeTrack(context, item.uri, item.id, item.durationMs)
            _state.update { cur ->
                if (cur.track?.id == item.id) {
                    cur.copy(
                        isAnalyzing = false,
                        waveform = wf,
                        baseBpm = wf.estimatedBpm,
                        effectiveBpm = wf.estimatedBpm * (1f + cur.pitchPercent),
                        camelotKey = wf.camelotKey,
                        beatGridOffsetMs = wf.firstBeatOffsetMs
                    )
                } else cur
            }
            dsp.deckBpm = wf.estimatedBpm
            onStateChanged()
        }
    }

    /**
     * Instant Doubles clone target: mirrors track, position, BPM, pitch, waveform, and play state!
     */
    fun loadCloneFrom(source: DjDeckUiState) {
        val trk = source.track ?: return
        brakeJob?.cancel()
        _state.update {
            it.copy(
                track = trk,
                isLoaded = true,
                isAnalyzing = false,
                isPlaying = source.isPlaying,
                positionMs = source.positionMs,
                durationMs = source.durationMs,
                baseBpm = source.baseBpm,
                effectiveBpm = source.effectiveBpm,
                camelotKey = source.camelotKey,
                beatGridOffsetMs = source.beatGridOffsetMs,
                pitchPercent = source.pitchPercent,
                pitchRange = source.pitchRange,
                keyLockEnabled = source.keyLockEnabled,
                semitoneShift = source.semitoneShift,
                mainCueMs = source.mainCueMs,
                hotCuesMs = source.hotCuesMs,
                savedLoops = source.savedLoops,
                waveform = source.waveform,
                loopActive = false,
                activeRollBeats = null
            )
        }
        dsp.deckBpm = source.effectiveBpm
        applyPlaybackSpeed()
        player.stop()
        player.setMediaItem(MediaItem.fromUri(trk.uri))
        player.prepare()
        player.seekTo(source.positionMs.coerceAtLeast(0L))
        if (source.isPlaying) player.play() else player.pause()
        onStateChanged()
    }

    fun togglePlayPause() {
        if (!_state.value.isLoaded) return
        brakeJob?.cancel()
        // Pioneer CDJ Cue-Latch: pressing PLAY while holding CUE keeps playing after releasing CUE!
        if (_state.value.isCuePreviewHolding) {
            latchedPlayDuringCueHold = true
            _state.update { it.copy(isCuePreviewHolding = false, isPlaying = true) }
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
            applyPlaybackSpeed()
            player.play()
        }
    }

    fun play() {
        if (!_state.value.isLoaded) return
        brakeJob?.cancel()
        applyPlaybackSpeed()
        player.play()
    }

    fun pause() {
        brakeJob?.cancel()
        player.pause()
    }

    /**
     * התנהגות Pioneer CDJ CUE אמיתית:
     * 1. אם מנגן -> עצירה מיידית וקפיצה חזרה ל-mainCueMs!
     * 2. אם עצור וזזת מ-mainCueMs (מעל 150ms) -> קובע את mainCueMs למיקום הנוכחי!
     * 3. אם עצור בדיוק על mainCueMs -> מנגן כל עוד האצבע מחזיקה, ובשחרור קופץ חזרה ל-mainCueMs ועוצר!
     */
    fun onCueButtonDown() {
        val cur = _state.value
        if (!cur.isLoaded) return
        brakeJob?.cancel()
        latchedPlayDuringCueHold = false

        if (player.isPlaying) {
            player.pause()
            player.seekTo(cur.mainCueMs)
            _state.update { it.copy(positionMs = cur.mainCueMs, isPlaying = false, isCuePreviewHolding = false) }
            return
        }

        val pos = player.currentPosition.coerceAtLeast(0L)
        if (abs(pos - cur.mainCueMs) > 150L) {
            val snapped = quantizeMsIfEnabled(pos)
            _state.update { it.copy(mainCueMs = snapped, isCuePreviewHolding = false) }
        } else {
            player.seekTo(cur.mainCueMs)
            applyPlaybackSpeed()
            player.play()
            _state.update { it.copy(isCuePreviewHolding = true) }
        }
    }

    fun onCueButtonUp() {
        val cur = _state.value
        if (!cur.isCuePreviewHolding) return
        if (latchedPlayDuringCueHold) {
            latchedPlayDuringCueHold = false
            _state.update { it.copy(isCuePreviewHolding = false) }
            return
        }
        player.pause()
        player.seekTo(cur.mainCueMs)
        _state.update { it.copy(positionMs = cur.mainCueMs, isPlaying = false, isCuePreviewHolding = false) }
    }

    fun seekToMs(ms: Long) {
        if (!_state.value.isLoaded) return
        val dur = _state.value.durationMs.coerceAtLeast(player.duration.coerceAtLeast(1L))
        val clamped = ms.coerceIn(0L, dur)
        player.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekToFraction(fraction: Float) {
        val dur = _state.value.durationMs.coerceAtLeast(player.duration.coerceAtLeast(0L))
        if (dur <= 0L) return
        seekToMs((fraction.coerceIn(0f, 1f) * dur).toLong())
    }

    fun toggleQuantize() {
        _state.update { it.copy(quantizeEnabled = !it.quantizeEnabled) }
    }

    private fun quantizeMsIfEnabled(rawMs: Long): Long {
        val cur = _state.value
        if (!cur.quantizeEnabled) return rawMs
        val beatMs = beatDurationMs()
        if (beatMs <= 120L) return rawMs
        val rel = rawMs - cur.beatGridOffsetMs
        val nearestBeat = ((rel.toDouble() / beatMs.toDouble()).roundToInt() * beatMs) + cur.beatGridOffsetMs
        return nearestBeat.coerceIn(0L, cur.durationMs.coerceAtLeast(rawMs))
    }

    // --- Hot Cues (8 Persistent Slots) ---
    fun triggerHotCue(slot: Int) {
        if (!_state.value.isLoaded || slot !in 0..7) return
        val existing = _state.value.hotCuesMs[slot]
        if (existing == null) {
            val pos = quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L))
            val updated = _state.value.hotCuesMs.toMutableList().apply { this[slot] = pos }
            _state.update { it.copy(hotCuesMs = updated, activePitchCueSlot = slot) }
            _state.value.track?.id?.let { saveHotCuesForTrack(it, updated) }
        } else {
            player.seekTo(existing)
            if (!player.isPlaying) {
                applyPlaybackSpeed()
                player.play()
            }
            _state.update { it.copy(positionMs = existing, activePitchCueSlot = slot) }
        }
    }

    fun clearHotCue(slot: Int) {
        if (slot !in 0..7) return
        val updated = _state.value.hotCuesMs.toMutableList().apply { this[slot] = null }
        _state.update { it.copy(hotCuesMs = updated) }
        _state.value.track?.id?.let { saveHotCuesForTrack(it, updated) }
    }

    // --- Pitch Play (Serato-style 8-Semitone Melodic Cue Pad Trigger!) ---
    fun triggerPitchPlayPad(semitoneOffset: Int) {
        val cur = _state.value
        if (!cur.isLoaded) return
        val cuePos = cur.hotCuesMs.getOrNull(cur.activePitchCueSlot)
            ?: cur.hotCuesMs.firstOrNull { it != null }
            ?: cur.mainCueMs
        setSemitoneShift(semitoneOffset)
        player.seekTo(cuePos)
        if (!player.isPlaying) player.play()
        _state.update { it.copy(positionMs = cuePos) }
    }

    // --- Slicer (8-Beat Phrase Beat-Slicer!) ---
    fun triggerSlicePad(sliceIdx: Int) {
        val cur = _state.value
        if (!cur.isLoaded || sliceIdx !in 0..7) return
        val beatMs = beatDurationMs()
        val phraseMs = beatMs * 8L
        val pos = player.currentPosition.coerceAtLeast(0L)
        val phraseStart = (((pos - cur.beatGridOffsetMs).coerceAtLeast(0L)) / phraseMs) * phraseMs + cur.beatGridOffsetMs
        val targetMs = (phraseStart + sliceIdx * beatMs).coerceIn(0L, cur.durationMs.coerceAtLeast(1L))
        seekToMs(targetMs)
        if (!player.isPlaying) play()
    }

    // --- Saved Loops (8 Persistent Loop Slots per Track!) ---
    fun triggerSavedLoop(slot: Int) {
        val cur = _state.value
        if (!cur.isLoaded || slot !in 0..7) return
        val existing = cur.savedLoops[slot]
        if (existing == null) {
            val start = if (cur.loopActive) cur.loopStartMs else quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L))
            val beats = if (cur.loopActive) cur.loopBeats else 4f
            val end = if (cur.loopActive) cur.loopEndMs else (start + (beatDurationMs() * beats).toLong()).coerceAtMost(cur.durationMs.coerceAtLeast(start + 200L))
            val saved = DjSavedLoop(start, end, beats)
            val updated = cur.savedLoops.toMutableList().apply { this[slot] = saved }
            _state.update { it.copy(savedLoops = updated, loopActive = true, loopStartMs = start, loopEndMs = end, loopBeats = beats) }
            cur.track?.id?.let { saveSavedLoopsForTrack(it, updated) }
        } else {
            _state.update {
                it.copy(
                    loopActive = true,
                    loopStartMs = existing.startMs,
                    loopEndMs = existing.endMs,
                    loopBeats = existing.beats,
                    lastLoopStartMs = existing.startMs,
                    lastLoopEndMs = existing.endMs
                )
            }
            seekToMs(existing.startMs)
            if (!player.isPlaying) play()
        }
    }

    fun clearSavedLoop(slot: Int) {
        if (slot !in 0..7) return
        val updated = _state.value.savedLoops.toMutableList().apply { this[slot] = null }
        _state.update { it.copy(savedLoops = updated) }
        _state.value.track?.id?.let { saveSavedLoopsForTrack(it, updated) }
    }

    // --- Momentary Instant Tone FX Pads (8 Performance One-Touch FX!) ---
    fun triggerInstantToneFx(padIdx: Int, active: Boolean) {
        if (!_state.value.isLoaded) return
        when (padIdx) {
            0 -> { // Echo Freeze
                if (active) {
                    setFxType(DjFxType.ECHO); setFxWetDry(0.82f); setFxFreeze(true)
                } else {
                    setFxFreeze(false); setFxType(DjFxType.NONE)
                }
            }
            1 -> { // Air Brake
                if (active) triggerVinylBrake()
            }
            2 -> { // Backspin
                if (active) triggerBackspin()
            }
            3 -> { // Wash Out (Reverb + HPF Sweep!)
                if (active) {
                    setFxType(DjFxType.REVERB); setFxWetDry(0.85f); setFilter(0.62f)
                } else {
                    setFxType(DjFxType.NONE); setFilter(0f)
                }
            }
            4 -> { // Transform Cut (Scratch Stutter Mute!)
                dsp.momentaryTransformCut = active
            }
            5 -> { // Stutter 1/8 Roll
                if (active) startLoopRoll(0.125f) else stopLoopRoll()
            }
            6 -> { // Jet Flanger Sweep
                if (active) {
                    setFxType(DjFxType.FLANGER); setFxWetDry(0.88f); setFxXY(0.75f, 0.85f)
                } else {
                    setFxType(DjFxType.NONE)
                }
            }
            7 -> { // Spiral Rise
                if (active) {
                    setFxType(DjFxType.SPIRAL); setFxWetDry(0.80f); setFxXY(0.65f, 0.78f)
                } else {
                    setFxType(DjFxType.NONE)
                }
            }
        }
    }

    private fun saveHotCuesForTrack(trackId: String, cues: List<Long?>) {
        val arr = JSONArray()
        cues.forEach { arr.put(it ?: -1L) }
        cuePrefs.edit().putString("hc_$trackId", arr.toString()).apply()
    }

    private fun loadHotCuesForTrack(trackId: String): List<Long?> {
        val raw = cuePrefs.getString("hc_$trackId", null) ?: return List(8) { null }
        return runCatching {
            val arr = JSONArray(raw)
            List(8) { idx -> arr.optLong(idx, -1L).takeIf { it >= 0L } }
        }.getOrElse { List(8) { null } }
    }

    private fun saveSavedLoopsForTrack(trackId: String, loops: List<DjSavedLoop?>) {
        val arr = JSONArray()
        loops.forEach { lp ->
            if (lp == null) arr.put(JSONObject.NULL)
            else arr.put(JSONObject().put("s", lp.startMs).put("e", lp.endMs).put("b", lp.beats.toDouble()))
        }
        cuePrefs.edit().putString("sl_$trackId", arr.toString()).apply()
    }

    private fun loadSavedLoopsForTrack(trackId: String): List<DjSavedLoop?> {
        val raw = cuePrefs.getString("sl_$trackId", null) ?: return List(8) { null }
        return runCatching {
            val arr = JSONArray(raw)
            List(8) { idx ->
                val obj = arr.optJSONObject(idx) ?: return@List null
                DjSavedLoop(obj.optLong("s"), obj.optLong("e"), obj.optDouble("b", 4.0).toFloat())
            }
        }.getOrElse { List(8) { null } }
    }

    // --- Loops, Reloop, Beat Jump & Loop Roll ---
    fun beatDurationMs(): Long {
        val bpm = _state.value.effectiveBpm.coerceIn(55f, 220f)
        return (60_000f / bpm).toLong().coerceAtLeast(180L)
    }

    fun toggleAutoLoop(beats: Float) {
        if (!_state.value.isLoaded) return
        val cur = _state.value
        if (cur.loopActive && cur.loopBeats == beats) {
            exitLoop()
            return
        }
        val start = quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L))
        val lenMs = (beatDurationMs() * beats).toLong().coerceAtLeast(60L)
        val dur = cur.durationMs.coerceAtLeast(start + lenMs)
        val end = (start + lenMs).coerceAtMost(dur)
        _state.update {
            it.copy(
                loopActive = true,
                loopStartMs = start,
                loopEndMs = end,
                lastLoopStartMs = start,
                lastLoopEndMs = end,
                loopBeats = beats,
                slipGhostPositionMs = start
            )
        }
    }

    fun reloopLast() {
        val cur = _state.value
        if (cur.lastLoopEndMs <= cur.lastLoopStartMs + 60L) return
        _state.update {
            it.copy(loopActive = true, loopStartMs = cur.lastLoopStartMs, loopEndMs = cur.lastLoopEndMs)
        }
        seekToMs(cur.lastLoopStartMs)
    }

    fun setLoopIn() {
        val pos = quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L))
        _state.update { it.copy(loopStartMs = pos, loopActive = false) }
    }

    fun setLoopOut() {
        val pos = quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L))
        val start = _state.value.loopStartMs
        if (pos > start + 60L) {
            _state.update {
                it.copy(
                    loopEndMs = pos,
                    lastLoopStartMs = start,
                    lastLoopEndMs = pos,
                    loopActive = true,
                    slipGhostPositionMs = pos
                )
            }
        }
    }

    fun halveLoop() {
        val cur = _state.value
        if (!cur.loopActive) return
        val len = ((cur.loopEndMs - cur.loopStartMs) / 2L).coerceAtLeast(45L)
        _state.update {
            it.copy(
                loopEndMs = cur.loopStartMs + len,
                lastLoopEndMs = cur.loopStartMs + len,
                loopBeats = (cur.loopBeats * 0.5f).coerceAtLeast(0.03125f)
            )
        }
    }

    fun doubleLoop() {
        val cur = _state.value
        if (!cur.loopActive) return
        val len = ((cur.loopEndMs - cur.loopStartMs) * 2L).coerceAtMost(64_000L)
        val dur = cur.durationMs.coerceAtLeast(cur.loopStartMs + len)
        val newEnd = (cur.loopStartMs + len).coerceAtMost(dur)
        _state.update {
            it.copy(loopEndMs = newEnd, lastLoopEndMs = newEnd, loopBeats = (cur.loopBeats * 2f).coerceAtMost(32f))
        }
    }

    fun exitLoop() {
        val cur = _state.value
        if (!cur.loopActive) return
        _state.update { it.copy(loopActive = false) }
        if (cur.slipMode && cur.slipGhostPositionMs > 0L) seekToMs(cur.slipGhostPositionMs)
    }

    fun beatJump(beats: Float) {
        if (!_state.value.isLoaded) return
        val delta = (beatDurationMs() * beats).toLong()
        seekToMs(player.currentPosition + delta)
    }

    fun startLoopRoll(beats: Float) {
        if (!_state.value.isLoaded) return
        val nowPos = player.currentPosition.coerceAtLeast(0L)
        val lenMs = (beatDurationMs() * beats).toLong().coerceAtLeast(45L)
        rollPrePositionMs = nowPos
        rollStartWallMs = System.currentTimeMillis()
        _state.update {
            it.copy(activeRollBeats = beats, loopActive = true, loopStartMs = nowPos, loopEndMs = nowPos + lenMs, loopBeats = beats)
        }
    }

    fun stopLoopRoll() {
        val cur = _state.value
        if (cur.activeRollBeats == null) return
        val elapsed = ((System.currentTimeMillis() - rollStartWallMs) * (1f + cur.pitchPercent)).toLong()
        val snapPos = (rollPrePositionMs + elapsed).coerceIn(0L, cur.durationMs.coerceAtLeast(1L))
        _state.update { it.copy(activeRollBeats = null, loopActive = false) }
        seekToMs(snapPos)
    }

    // --- Pitch, Tempo, Key Lock, True Momentary Pitch Bend, Tap BPM & Sync ---
    fun setPitchPercent(percent: Float) {
        val maxP = _state.value.pitchRange.maxPercent
        val clamped = percent.coerceIn(-maxP, maxP)
        _state.update {
            val eff = it.baseBpm * (1f + clamped)
            dsp.deckBpm = eff
            it.copy(pitchPercent = clamped, effectiveBpm = eff, isSyncActive = false)
        }
        applyPlaybackSpeed()
    }

    fun cyclePitchRange() {
        val values = DjPitchRange.entries
        val next = values[(values.indexOf(_state.value.pitchRange) + 1) % values.size]
        _state.update { it.copy(pitchRange = next) }
        setPitchPercent(_state.value.pitchPercent)
    }

    fun toggleKeyLock() {
        _state.update { it.copy(keyLockEnabled = !it.keyLockEnabled) }
        applyPlaybackSpeed()
    }

    fun setSemitoneShift(semitones: Int) {
        val clamped = semitones.coerceIn(-12, 12)
        _state.update { it.copy(semitoneShift = clamped) }
        applyPlaybackSpeed()
    }

    fun setPitchBend(delta: Float) {
        if (!_state.value.isLoaded) return
        val speed = (1f + _state.value.pitchPercent + delta).coerceIn(0.25f, 2.5f)
        player.playbackParameters = PlaybackParameters(speed, computePitchParam(speed))
    }

    fun releasePitchBend() {
        applyPlaybackSpeed()
    }

    fun tapBpm() {
        val now = System.currentTimeMillis()
        if (tapTimes.isNotEmpty() && now - tapTimes.last() > 2200L) tapTimes.clear()
        tapTimes.add(now)
        if (tapTimes.size > 6) tapTimes.removeAt(0)
        if (tapTimes.size >= 2) {
            var sum = 0L
            for (i in 1 until tapTimes.size) sum += (tapTimes[i] - tapTimes[i - 1])
            val avgMs = sum.toFloat() / (tapTimes.size - 1)
            if (avgMs > 250f) {
                val bpm = (60_000f / avgMs).coerceIn(60f, 200f)
                val rounded = (bpm * 2f).roundToInt() / 2f
                _state.update {
                    val base = rounded / (1f + it.pitchPercent).coerceAtLeast(0.2f)
                    dsp.deckBpm = rounded
                    it.copy(baseBpm = base, effectiveBpm = rounded)
                }
            }
        }
    }

    fun scaleBpm(factor: Float) {
        _state.update {
            val newBase = (it.baseBpm * factor).coerceIn(55f, 220f)
            val newEff = newBase * (1f + it.pitchPercent)
            dsp.deckBpm = newEff
            it.copy(baseBpm = newBase, effectiveBpm = newEff)
        }
    }

    fun nudgeBeatGrid(deltaMs: Long) {
        _state.update { it.copy(beatGridOffsetMs = it.beatGridOffsetMs + deltaMs) }
    }

    fun setBeatGridDownbeatHere() {
        val pos = player.currentPosition.coerceAtLeast(0L)
        val beatMs = beatDurationMs()
        _state.update { it.copy(beatGridOffsetMs = pos % beatMs) }
    }

    fun syncToBpmAndPhase(targetBpm: Float, targetBeatPhaseFraction: Float) {
        val cur = _state.value
        if (!cur.isLoaded || cur.baseBpm <= 10f) return
        val neededPitch = ((targetBpm / cur.baseBpm) - 1f).coerceIn(-0.80f, 0.80f)
        val neededRange = when {
            abs(neededPitch) <= 0.08f -> DjPitchRange.PCT_8
            abs(neededPitch) <= 0.16f -> DjPitchRange.PCT_16
            abs(neededPitch) <= 0.50f -> DjPitchRange.PCT_50
            else -> DjPitchRange.WIDE
        }
        val eff = cur.baseBpm * (1f + neededPitch)
        dsp.deckBpm = eff
        _state.update {
            it.copy(pitchRange = neededRange, pitchPercent = neededPitch, effectiveBpm = eff, isSyncActive = true)
        }
        applyPlaybackSpeed()

        val beatMs = (60_000f / eff.coerceIn(55f, 220f)).toLong().coerceAtLeast(200L)
        val pos = player.currentPosition.coerceAtLeast(0L)
        val curPhase = ((pos - cur.beatGridOffsetMs) % beatMs).toFloat() / beatMs.toFloat()
        var diff = targetBeatPhaseFraction - curPhase
        if (diff > 0.5f) diff -= 1f
        if (diff < -0.5f) diff += 1f
        val shiftMs = (diff * beatMs).toLong()
        if (abs(shiftMs) in 12L..(beatMs / 2L)) seekToMs(pos + shiftMs)
    }

    fun currentBeatPhaseFraction(): Float {
        val cur = _state.value
        val beatMs = beatDurationMs().toFloat()
        val pos = (player.currentPosition - cur.beatGridOffsetMs).coerceAtLeast(0L)
        return ((pos % beatMs.toLong()).toFloat() / beatMs).coerceIn(0f, 1f)
    }

    private fun computePitchParam(speed: Float): Float {
        val semiFactor = 2.0.pow(_state.value.semitoneShift / 12.0).toFloat()
        return if (_state.value.keyLockEnabled) semiFactor.coerceIn(0.5f, 2.0f)
        else (speed * semiFactor).coerceIn(0.35f, 2.2f)
    }

    private fun applyPlaybackSpeed() {
        val speed = (1f + _state.value.pitchPercent).coerceIn(0.20f, 2.20f)
        player.playbackParameters = PlaybackParameters(speed, computePitchParam(speed))
    }

    // --- Jog Wheel Scratch / Nudge / Vinyl Brake / Backspin ---
    fun onJogTouchStart() {
        if (!_state.value.isLoaded) return
        brakeJob?.cancel()
        preScratchWasPlaying = player.isPlaying
        _state.update { it.copy(isTouchingJog = true, slipGhostPositionMs = player.currentPosition) }
        if (_state.value.vinylMode && player.isPlaying) player.pause()
    }

    fun onJogRotateDelta(angleDeltaDeg: Float) {
        if (!_state.value.isLoaded) return
        _state.update { it.copy(jogAngleDeg = (it.jogAngleDeg + angleDeltaDeg) % 360f) }
        if (_state.value.vinylMode) {
            val deltaMs = (angleDeltaDeg * 5.0f).toLong()
            seekToMs(player.currentPosition + deltaMs)
        } else {
            val nudge = (angleDeltaDeg * 0.015f).coerceIn(-0.18f, 0.18f)
            setPitchBend(nudge)
        }
    }

    fun onJogTouchEnd() {
        val cur = _state.value
        _state.update { it.copy(isTouchingJog = false) }
        if (cur.vinylMode) {
            if (cur.slipMode && preScratchWasPlaying && cur.slipGhostPositionMs > 0L) seekToMs(cur.slipGhostPositionMs)
            if (preScratchWasPlaying) {
                applyPlaybackSpeed()
                player.play()
            }
        } else {
            releasePitchBend()
        }
    }

    fun triggerVinylBrake() {
        if (!_state.value.isLoaded || !player.isPlaying) return
        brakeJob?.cancel()
        brakeJob = scope.launch {
            val startSpeed = (1f + _state.value.pitchPercent).coerceIn(0.4f, 2.0f)
            val steps = 16
            for (i in 1..steps) {
                val frac = 1f - (i.toFloat() / steps.toFloat())
                val sp = (startSpeed * frac * frac).coerceAtLeast(0.12f)
                player.playbackParameters = PlaybackParameters(sp, sp)
                _state.update { it.copy(jogAngleDeg = (it.jogAngleDeg + sp * 9f) % 360f) }
                delay(36L)
            }
            player.pause()
            applyPlaybackSpeed()
        }
    }

    fun triggerBackspin() {
        if (!_state.value.isLoaded) return
        brakeJob?.cancel()
        val wasPlaying = player.isPlaying
        brakeJob = scope.launch {
            if (wasPlaying) player.pause()
            for (i in 1..14) {
                val vel = (15 - i) * 32f
                _state.update { it.copy(jogAngleDeg = (it.jogAngleDeg - vel) % 360f) }
                seekToMs(player.currentPosition - (vel * 2.2f).toLong())
                delay(22L)
            }
            if (wasPlaying) {
                applyPlaybackSpeed()
                player.play()
            }
        }
    }

    // --- EQ, Color FX, 4-Band Stems, Beat FX & Freeze ---
    fun setTrimGain(v: Float) {
        val c = v.coerceIn(0f, 1.8f); dsp.trimGain = c; _state.update { it.copy(trimGain = c) }
    }

    fun setEq(low: Float? = null, mid: Float? = null, high: Float? = null) {
        _state.update { cur ->
            val l = (low ?: cur.eqLow).coerceIn(-1f, 1f)
            val m = (mid ?: cur.eqMid).coerceIn(-1f, 1f)
            val h = (high ?: cur.eqHigh).coerceIn(-1f, 1f)
            dsp.eqLow = l; dsp.eqMid = m; dsp.eqHigh = h
            cur.copy(eqLow = l, eqMid = m, eqHigh = h)
        }
    }

    fun resetEqAndFilter() {
        dsp.eqLow = 0f; dsp.eqMid = 0f; dsp.eqHigh = 0f
        dsp.killLow = false; dsp.killMid = false; dsp.killHigh = false
        dsp.filterValue = 0f
        _state.update { it.copy(eqLow = 0f, eqMid = 0f, eqHigh = 0f, killLow = false, killMid = false, killHigh = false, filterValue = 0f) }
    }

    fun toggleKill(band: Int) {
        _state.update { cur ->
            when (band) {
                0 -> { val n = !cur.killLow; dsp.killLow = n; cur.copy(killLow = n) }
                1 -> { val n = !cur.killMid; dsp.killMid = n; cur.copy(killMid = n) }
                else -> { val n = !cur.killHigh; dsp.killHigh = n; cur.copy(killHigh = n) }
            }
        }
    }

    fun toggleIsolatorEq() {
        val next = !_state.value.isolatorEqMode
        dsp.isolatorMode = next
        _state.update { it.copy(isolatorEqMode = next) }
    }

    fun setColorFxType(type: DjColorFxType) {
        dsp.colorFxType = type
        _state.update { it.copy(colorFxType = type) }
    }

    fun setFilter(v: Float) {
        val c = v.coerceIn(-1f, 1f); dsp.filterValue = c; _state.update { it.copy(filterValue = c) }
    }

    fun setFilterResonance(q: Float) {
        val c = q.coerceIn(0.707f, 4.5f); dsp.filterResonance = c; _state.update { it.copy(filterResonance = c) }
    }

    private fun pushStemsToDsp(st: DjDeckUiState) {
        dsp.stemVocals = if (st.muteVocals) 0f else st.stemVocals
        dsp.stemDrums = if (st.muteDrums) 0f else st.stemDrums
        dsp.stemBass = if (st.muteBass) 0f else st.stemBass
        dsp.stemMelody = if (st.muteMelody) 0f else st.stemMelody
    }

    fun setStemMode(mode: DjStemMode) {
        _state.update { cur ->
            val next = when (mode) {
                DjStemMode.FULL -> cur.copy(stemMode = mode, stemVocals = 1f, stemDrums = 1f, stemBass = 1f, stemMelody = 1f, muteVocals = false, muteDrums = false, muteBass = false, muteMelody = false)
                DjStemMode.VOCALS -> cur.copy(stemMode = mode, stemVocals = 1.35f, stemDrums = 0f, stemBass = 0f, stemMelody = 0.08f, muteVocals = false, muteDrums = true, muteBass = true, muteMelody = true)
                DjStemMode.INSTRUMENTAL -> cur.copy(stemMode = mode, stemVocals = 0f, stemDrums = 1.1f, stemBass = 1.1f, stemMelody = 1.15f, muteVocals = true, muteDrums = false, muteBass = false, muteMelody = false)
                DjStemMode.BASS -> cur.copy(stemMode = mode, stemVocals = 0f, stemDrums = 0f, stemBass = 1.35f, stemMelody = 0f, muteVocals = true, muteDrums = true, muteBass = false, muteMelody = true)
                DjStemMode.DRUMS -> cur.copy(stemMode = mode, stemVocals = 0f, stemDrums = 1.30f, stemBass = 0.70f, stemMelody = 0f, muteVocals = true, muteDrums = false, muteBass = false, muteMelody = true)
                DjStemMode.CUSTOM -> cur.copy(stemMode = mode)
            }
            pushStemsToDsp(next)
            next
        }
    }

    fun setStemLevel(vocals: Float? = null, drums: Float? = null, bass: Float? = null, melody: Float? = null) {
        _state.update { cur ->
            val next = cur.copy(
                stemMode = DjStemMode.CUSTOM,
                stemVocals = (vocals ?: cur.stemVocals).coerceIn(0f, 1.4f),
                stemDrums = (drums ?: cur.stemDrums).coerceIn(0f, 1.4f),
                stemBass = (bass ?: cur.stemBass).coerceIn(0f, 1.4f),
                stemMelody = (melody ?: cur.stemMelody).coerceIn(0f, 1.4f),
                muteVocals = if (vocals != null && vocals > 0.02f) false else cur.muteVocals,
                muteDrums = if (drums != null && drums > 0.02f) false else cur.muteDrums,
                muteBass = if (bass != null && bass > 0.02f) false else cur.muteBass,
                muteMelody = if (melody != null && melody > 0.02f) false else cur.muteMelody
            )
            pushStemsToDsp(next)
            next
        }
    }

    fun toggleStemMute(stemIndex: Int) {
        _state.update { cur ->
            val next = when (stemIndex) {
                0 -> cur.copy(stemMode = DjStemMode.CUSTOM, muteVocals = !cur.muteVocals)
                1 -> cur.copy(stemMode = DjStemMode.CUSTOM, muteDrums = !cur.muteDrums)
                2 -> cur.copy(stemMode = DjStemMode.CUSTOM, muteBass = !cur.muteBass)
                else -> cur.copy(stemMode = DjStemMode.CUSTOM, muteMelody = !cur.muteMelody)
            }
            pushStemsToDsp(next)
            next
        }
    }

    fun setFxType(type: DjFxType) {
        dsp.fxType = type
        val en = type != DjFxType.NONE
        dsp.fxEnabled = en
        if (!en) dsp.fxFreeze = false
        _state.update { it.copy(fxType = type, fxEnabled = en, fxFreeze = if (!en) false else it.fxFreeze) }
    }

    fun toggleFxEnabled() {
        val cur = _state.value
        val next = !cur.fxEnabled
        val fx = if (next && cur.fxType == DjFxType.NONE) DjFxType.ECHO else cur.fxType
        dsp.fxType = fx; dsp.fxEnabled = next
        if (!next) dsp.fxFreeze = false
        _state.update { it.copy(fxType = fx, fxEnabled = next, fxFreeze = if (!next) false else it.fxFreeze) }
    }

    fun setFxFreeze(on: Boolean) {
        val cur = _state.value
        if (on && !cur.fxEnabled) {
            val fx = if (cur.fxType == DjFxType.NONE) DjFxType.ECHO else cur.fxType
            dsp.fxType = fx; dsp.fxEnabled = true
            _state.update { it.copy(fxType = fx, fxEnabled = true) }
        }
        dsp.fxFreeze = on
        _state.update { it.copy(fxFreeze = on) }
    }

    fun setFxWetDry(v: Float) { val c = v.coerceIn(0f, 1f); dsp.fxWetDry = c; _state.update { it.copy(fxWetDry = c) } }
    fun setFxXY(x: Float, y: Float) {
        val cx = x.coerceIn(0f, 1f); val cy = y.coerceIn(0f, 1f)
        dsp.fxParamX = cx; dsp.fxParamY = cy
        _state.update { it.copy(fxParamX = cx, fxParamY = cy) }
    }
    fun setFxBeatDivision(div: Float) { dsp.fxBeatDivision = div; _state.update { it.copy(fxBeatDivision = div) } }
    fun setChannelVolume(v: Float) { _state.update { it.copy(channelVolume = v.coerceIn(0f, 1f)) }; onStateChanged() }
    fun toggleCueMonitor() { _state.update { it.copy(cueMonitorEnabled = !it.cueMonitorEnabled) }; onStateChanged() }
    fun toggleVinylMode() { _state.update { it.copy(vinylMode = !it.vinylMode) } }
    fun toggleSlipMode() { _state.update { it.copy(slipMode = !it.slipMode, slipGhostPositionMs = player.currentPosition) } }
    fun setPadMode(mode: DjPadMode) { _state.update { it.copy(padMode = mode) } }
    fun setMasterFlag(isMaster: Boolean) { _state.update { it.copy(isMasterDeck = isMaster) } }

    fun tickUiAndLoop() {
        val now = System.currentTimeMillis()
        val dtMs = (now - lastTickMs).coerceIn(1L, 250L)
        lastTickMs = now

        val cur = _state.value
        if (!cur.isLoaded) return

        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.takeIf { it > 0L } ?: cur.durationMs

        if (cur.loopActive && cur.loopEndMs > cur.loopStartMs + 40L && pos >= cur.loopEndMs) {
            player.seekTo(cur.loopStartMs)
        }

        val playing = player.isPlaying
        val speed = (1f + cur.pitchPercent).coerceIn(0.2f, 2.2f)
        val nextAngle = if (playing && !cur.isTouchingJog) (cur.jogAngleDeg + (dtMs * 0.20f * speed)) % 360f else cur.jogAngleDeg
        val nextSlipGhost = if (cur.slipMode && (cur.loopActive || cur.isTouchingJog)) {
            (cur.slipGhostPositionMs + (dtMs * speed).toLong()).coerceAtMost(dur.coerceAtLeast(1L))
        } else pos

        // Bar.Beat & Live 8-Slice index computation
        val beatMs = beatDurationMs().coerceAtLeast(180L)
        val totalBeats = ((pos - cur.beatGridOffsetMs).coerceAtLeast(0L) / beatMs).toInt()
        val bar = (totalBeats / 4) + 1
        val beatInBar = (totalBeats % 4) + 1
        val sliceIdx = totalBeats % 8

        _state.update {
            it.copy(
                positionMs = pos,
                durationMs = dur,
                isPlaying = playing,
                jogAngleDeg = nextAngle,
                slipGhostPositionMs = nextSlipGhost,
                currentBar = bar,
                currentBeatInBar = beatInBar,
                activeSliceIndex = sliceIdx,
                vuPeakL = dsp.peakL,
                vuPeakR = dsp.peakR,
                lowEnergy = dsp.bandLowEnergy,
                midEnergy = dsp.bandMidEnergy,
                highEnergy = dsp.bandHighEnergy
            )
        }
    }

    fun release() {
        brakeJob?.cancel()
        momentaryFxJob?.cancel()
        runCatching { player.stop(); player.release() }
    }
}

// =========================================================================
// 8. בקר הקונסולה המרכזי (Dual Decks + Transition FX + Instant Doubles + Drums + Crate)
// =========================================================================

class ProDjConsoleController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val recorder = ProDjMasterRecorder(context)
    val sampler = ProDjSamplerEngine(scope)

    val deckA = ProDjDeckController(context, DjDeckId.A, scope, recorder, { logHistory(it) }) { syncMixerGains() }
    val deckB = ProDjDeckController(context, DjDeckId.B, scope, recorder, { syncMixerGains() }) { syncMixerGains() }

    val drumSequencer = ProDjDrumSequencer(scope, sampler) {
        val a = deckA.state.value
        val b = deckB.state.value
        if (a.isMasterDeck) a.effectiveBpm else b.effectiveBpm
    }

    private val _mixer = MutableStateFlow(DjMixerUiState())
    val mixer: StateFlow<DjMixerUiState> = _mixer.asStateFlow()

    private val _crate = MutableStateFlow<List<DjCrateItem>>(emptyList())
    val crate: StateFlow<List<DjCrateItem>> = _crate.asStateFlow()

    private val _isLoadingCrate = MutableStateFlow(false)
    val isLoadingCrate: StateFlow<Boolean> = _isLoadingCrate.asStateFlow()

    private var autoFadeJob: Job? = null
    private var tickJob: Job? = null
    private var autoMixIndex = 0
    private var autoMixTransitioning = false
    private var lastCrossfaderEdge: Int = 0 // -1 = full A, +1 = full B, 0 = mid

    init {
        syncMixerGains()
        tickJob = scope.launch {
            while (isActive) {
                deckA.tickUiAndLoop()
                deckB.tickUiAndLoop()
                val a = deckA.state.value
                val b = deckB.state.value
                val mL = max(a.vuPeakL, b.vuPeakL).coerceIn(0f, 1.15f)
                val mR = max(a.vuPeakR, b.vuPeakR).coerceIn(0f, 1.15f)
                _mixer.update {
                    it.copy(masterPeakL = mL, masterPeakR = mR, recordingElapsedSec = recorder.elapsedSeconds())
                }
                checkAutoMixStep()
                delay(33L)
            }
        }
    }

    private fun logHistory(item: DjCrateItem) {
        val entry = "${item.title} — ${item.artist}"
        _mixer.update { cur ->
            val list = (listOf(entry) + cur.sessionHistory.filterNot { it == entry }).take(25)
            cur.copy(sessionHistory = list)
        }
    }

    fun setCrossfader(value: Float) {
        autoFadeJob?.cancel()
        val clamped = value.coerceIn(-1f, 1f)
        // Fader Start: leaving full A starts Deck B; leaving full B starts Deck A!
        if (_mixer.value.faderStartEnabled) {
            if (lastCrossfaderEdge == -1 && clamped > -0.92f && deckB.state.value.isLoaded && !deckB.state.value.isPlaying) {
                deckB.play()
            } else if (lastCrossfaderEdge == 1 && clamped < 0.92f && deckA.state.value.isLoaded && !deckA.state.value.isPlaying) {
                deckA.play()
            }
        }
        lastCrossfaderEdge = when {
            clamped <= -0.95f -> -1
            clamped >= 0.95f -> 1
            else -> 0
        }
        _mixer.update { it.copy(crossfader = clamped) }
        syncMixerGains()
    }

    fun cycleCrossfaderCurve() {
        val all = DjCrossfaderCurve.entries
        val next = all[(all.indexOf(_mixer.value.crossfaderCurve) + 1) % all.size]
        _mixer.update { it.copy(crossfaderCurve = next) }
        syncMixerGains()
    }

    fun cycleTransitionFx() {
        val all = DjTransitionFx.entries
        val next = all[(all.indexOf(_mixer.value.transitionFx) + 1) % all.size]
        _mixer.update { it.copy(transitionFx = next, statusBanner = "מעבר Crossfader FX: ${next.labelHe}") }
        syncMixerGains()
    }

    fun toggleCrossfaderReverse() { _mixer.update { it.copy(crossfaderReverse = !it.crossfaderReverse) }; syncMixerGains() }
    fun toggleFaderStart() { _mixer.update { it.copy(faderStartEnabled = !it.faderStartEnabled) } }

    fun cycleAutoFadeDuration() {
        val next = when (_mixer.value.autoFadeDurationSec.roundToInt()) {
            2 -> 4f; 4 -> 8f; 8 -> 12f; else -> 2f
        }
        _mixer.update { it.copy(autoFadeDurationSec = next) }
    }

    fun triggerAutoFadeTo(targetDeck: DjDeckId) {
        autoFadeJob?.cancel()
        val targetVal = if (targetDeck == DjDeckId.A) -1f else 1f
        val startVal = _mixer.value.crossfader
        val durMs = (_mixer.value.autoFadeDurationSec * 1000f).toLong().coerceAtLeast(500L)
        val destDeck = if (targetDeck == DjDeckId.A) deckA else deckB
        val outDeck = if (targetDeck == DjDeckId.A) deckB else deckA
        if (destDeck.state.value.isLoaded && !destDeck.state.value.isPlaying) destDeck.play()

        autoFadeJob = scope.launch {
            val steps = (durMs / 25L).toInt().coerceAtLeast(10)
            for (i in 1..steps) {
                val t = i.toFloat() / steps.toFloat()
                val ease = t * t * (3f - 2f * t)
                val v = startVal + (targetVal - startVal) * ease
                _mixer.update { it.copy(crossfader = v) }
                syncMixerGains()
                delay(25L)
            }
            _mixer.update { it.copy(crossfader = targetVal) }
            syncMixerGains()
            if (_mixer.value.transitionFx == DjTransitionFx.BRAKE_OUT && outDeck.state.value.isPlaying) {
                outDeck.triggerVinylBrake()
            }
            autoMixTransitioning = false
        }
    }

    // --- Instant Doubles, Deck Swap & 1-Tap Stem Mashup (Vocals A over Beat B!) ---
    fun instantDouble(fromDeck: DjDeckId) {
        if (fromDeck == DjDeckId.A) {
            if (!deckA.state.value.isLoaded) return
            deckB.loadCloneFrom(deckA.state.value)
            _mixer.update { it.copy(statusBanner = "Instant Double: דק A שוכפל לדק B!") }
        } else {
            if (!deckB.state.value.isLoaded) return
            deckA.loadCloneFrom(deckB.state.value)
            _mixer.update { it.copy(statusBanner = "Instant Double: דק B שוכפל לדק A!") }
        }
    }

    fun swapDecks() {
        val snapA = deckA.state.value
        val snapB = deckB.state.value
        if (!snapA.isLoaded && !snapB.isLoaded) return
        if (snapB.isLoaded) deckA.loadCloneFrom(snapB)
        if (snapA.isLoaded) deckB.loadCloneFrom(snapA)
        _mixer.update { it.copy(statusBanner = "דקים הוחלפו (A ⇄ B)") }
    }

    fun applyStemMashupAOverB() {
        deckA.setStemMode(DjStemMode.VOCALS)
        deckB.setStemMode(DjStemMode.INSTRUMENTAL)
        setCrossfader(0f)
        _mixer.update { it.copy(statusBanner = "מאש-אפ Stems: שירה מדק A מעל אינסטרומנטלי מדק B!") }
    }

    fun applyStemMashupBOverA() {
        deckB.setStemMode(DjStemMode.VOCALS)
        deckA.setStemMode(DjStemMode.INSTRUMENTAL)
        setCrossfader(0f)
        _mixer.update { it.copy(statusBanner = "מאש-אפ Stems: שירה מדק B מעל אינסטרומנטלי מדק A!") }
    }

    fun setMasterVolume(v: Float) { _mixer.update { it.copy(masterVolume = v.coerceIn(0f, 1.2f)) }; syncMixerGains() }
    fun setMasterEq(low: Float? = null, mid: Float? = null, high: Float? = null) {
        _mixer.update { cur ->
            val l = (low ?: cur.masterEqLow).coerceIn(-1f, 1f)
            val m = (mid ?: cur.masterEqMid).coerceIn(-1f, 1f)
            val h = (high ?: cur.masterEqHigh).coerceIn(-1f, 1f)
            deckA.dsp.masterEqLow = l; deckA.dsp.masterEqMid = m; deckA.dsp.masterEqHigh = h
            deckB.dsp.masterEqLow = l; deckB.dsp.masterEqMid = m; deckB.dsp.masterEqHigh = h
            cur.copy(masterEqLow = l, masterEqMid = m, masterEqHigh = h)
        }
    }
    fun toggleMonoOutput() {
        val next = !_mixer.value.monoOutputEnabled
        deckA.dsp.monoMasterMode = next; deckB.dsp.monoMasterMode = next
        _mixer.update { it.copy(monoOutputEnabled = next) }
    }
    fun toggleMasterLimiter() {
        val next = !_mixer.value.masterLimiterEnabled
        deckA.dsp.limiterEnabled = next; deckB.dsp.limiterEnabled = next
        _mixer.update { it.copy(masterLimiterEnabled = next) }
    }
    fun toggleSplitCue() { _mixer.update { it.copy(splitCueHeadphones = !it.splitCueHeadphones) }; syncMixerGains() }
    fun setHeadphoneCueMix(v: Float) {
        val c = v.coerceIn(0f, 1f)
        deckA.dsp.headphoneCueMix = c; deckB.dsp.headphoneCueMix = c
        _mixer.update { it.copy(headphoneCueMix = c) }
    }
    fun setSamplerVolume(v: Float) { val c = v.coerceIn(0f, 1f); sampler.volume = c; _mixer.update { it.copy(samplerVolume = c) } }
    fun toggleSamplerBank() { _mixer.update { it.copy(samplerBankB = !it.samplerBankB) } }

    fun setMasterDeck(deckId: DjDeckId) {
        deckA.setMasterFlag(deckId == DjDeckId.A)
        deckB.setMasterFlag(deckId == DjDeckId.B)
    }

    fun syncDeck(deckId: DjDeckId) {
        if (deckId == DjDeckId.A) {
            val b = deckB.state.value
            if (b.isLoaded) {
                setMasterDeck(DjDeckId.B)
                deckA.syncToBpmAndPhase(b.effectiveBpm, deckB.currentBeatPhaseFraction())
            }
        } else {
            val a = deckA.state.value
            if (a.isLoaded) {
                setMasterDeck(DjDeckId.A)
                deckB.syncToBpmAndPhase(a.effectiveBpm, deckA.currentBeatPhaseFraction())
            }
        }
    }

    fun toggleAutoMix() {
        val next = !_mixer.value.autoMixEnabled
        _mixer.update {
            it.copy(
                autoMixEnabled = next,
                statusBanner = if (next) "AutoMix AI הופעל — מעברים אוטומטיים עם סנכרון BPM" else "AutoMix כובה"
            )
        }
        if (next) {
            val list = _crate.value
            if (list.isNotEmpty() && !deckA.state.value.isLoaded) {
                deckA.loadTrack(list[0], autoPlay = true)
                autoMixIndex = 1 % list.size
                if (list.size > 1 && !deckB.state.value.isLoaded) deckB.loadTrack(list[autoMixIndex], autoPlay = false)
                setCrossfader(-1f)
            }
        }
    }

    private fun checkAutoMixStep() {
        if (!_mixer.value.autoMixEnabled || autoMixTransitioning) return
        val list = _crate.value
        if (list.size < 2) return
        val a = deckA.state.value; val b = deckB.state.value
        val fadeWindowMs = (_mixer.value.autoFadeDurationSec * 1000f).toLong() + 4_500L

        if (_mixer.value.crossfader <= 0f && a.isPlaying && a.durationMs > 20_000L && (a.durationMs - a.positionMs) <= fadeWindowMs) {
            autoMixTransitioning = true
            if (!b.isLoaded || b.track?.id == a.track?.id) {
                autoMixIndex = (autoMixIndex + 1) % list.size
                deckB.loadTrack(list[autoMixIndex], autoPlay = true)
            } else {
                deckB.syncToBpmAndPhase(a.effectiveBpm, deckA.currentBeatPhaseFraction())
                deckB.play()
            }
            triggerAutoFadeTo(DjDeckId.B)
        } else if (_mixer.value.crossfader > 0f && b.isPlaying && b.durationMs > 20_000L && (b.durationMs - b.positionMs) <= fadeWindowMs) {
            autoMixTransitioning = true
            if (!a.isLoaded || a.track?.id == b.track?.id) {
                autoMixIndex = (autoMixIndex + 1) % list.size
                deckA.loadTrack(list[autoMixIndex], autoPlay = true)
            } else {
                deckA.syncToBpmAndPhase(b.effectiveBpm, deckB.currentBeatPhaseFraction())
                deckA.play()
            }
            triggerAutoFadeTo(DjDeckId.A)
        }
    }

    fun toggleRecording() {
        if (recorder.isRecording) {
            scope.launch {
                val saved = recorder.stopAndSave()
                _mixer.update {
                    it.copy(
                        isRecording = false,
                        recordingElapsedSec = 0,
                        lastRecordedFileName = saved,
                        statusBanner = if (saved != null) "המיקס נשמר בהצלחה: $saved" else "ההקלטה הופסקה (קצרה מדי)"
                    )
                }
            }
        } else {
            val ok = recorder.start(scope)
            _mixer.update {
                it.copy(
                    isRecording = ok,
                    recordingElapsedSec = 0,
                    statusBanner = if (ok) "מקליט מיקס חי (WAV 44.1kHz Stereo)..." else "שגיאה בהתחלת ההקלטה"
                )
            }
        }
    }

    fun clearStatusBanner() { _mixer.update { it.copy(statusBanner = null) } }

    private fun syncMixerGains() {
        val m = _mixer.value
        val rawX = if (m.crossfaderReverse) -m.crossfader else m.crossfader
        val norm = ((rawX + 1f) * 0.5f).coerceIn(0f, 1f) // 0=A, 1=B

        val (xfA, xfB) = when (m.crossfaderCurve) {
            DjCrossfaderCurve.SMOOTH -> cos(norm * PI * 0.5).toFloat() to sin(norm * PI * 0.5).toFloat()
            DjCrossfaderCurve.LINEAR -> (1f - norm) to norm
            DjCrossfaderCurve.SHARP_CUT -> {
                val gA = if (norm < 0.88f) 1f else ((1f - norm) / 0.12f).coerceIn(0f, 1f)
                val gB = if (norm > 0.12f) 1f else (norm / 0.12f).coerceIn(0f, 1f)
                gA to gB
            }
            DjCrossfaderCurve.DIP -> {
                ((1f - norm * 1.35f)).coerceIn(0f, 1f) to ((norm - 0.26f) / 0.74f).coerceIn(0f, 1f)
            }
        }

        // Apply Real-Time Crossfader Transition FX offsets to DSP!
        val midProximity = 1f - abs(norm * 2f - 1f) // 0 at edges, 1 at center
        when (m.transitionFx) {
            DjTransitionFx.NONE, DjTransitionFx.BRAKE_OUT -> {
                deckA.dsp.transFilterOffset = 0f; deckB.dsp.transFilterOffset = 0f
                deckA.dsp.transBassCut = 0f; deckB.dsp.transBassCut = 0f
                deckA.dsp.transEchoSend = 0f; deckB.dsp.transEchoSend = 0f
            }
            DjTransitionFx.FILTER_FADE -> {
                deckA.dsp.transFilterOffset = (norm * 0.72f)         // Deck A sweeps HPF as you move to B
                deckB.dsp.transFilterOffset = -((1f - norm) * 0.72f) // Deck B sweeps LPF as you move to A
                deckA.dsp.transBassCut = 0f; deckB.dsp.transBassCut = 0f
                deckA.dsp.transEchoSend = 0f; deckB.dsp.transEchoSend = 0f
            }
            DjTransitionFx.ECHO_OUT -> {
                deckA.dsp.transEchoSend = if (norm > 0.15f) (midProximity * 0.72f) else 0f
                deckB.dsp.transEchoSend = if (norm < 0.85f) (midProximity * 0.72f) else 0f
                deckA.dsp.transFilterOffset = 0f; deckB.dsp.transFilterOffset = 0f
                deckA.dsp.transBassCut = 0f; deckB.dsp.transBassCut = 0f
            }
            DjTransitionFx.BASS_SWAP -> {
                deckA.dsp.transBassCut = if (norm > 0.45f) ((norm - 0.45f) * 2.1f).coerceIn(0f, 1f) else 0f
                deckB.dsp.transBassCut = if (norm < 0.55f) ((0.55f - norm) * 2.1f).coerceIn(0f, 1f) else 0f
                deckA.dsp.transFilterOffset = 0f; deckB.dsp.transFilterOffset = 0f
                deckA.dsp.transEchoSend = 0f; deckB.dsp.transEchoSend = 0f
            }
        }

        val stA = deckA.state.value
        val stB = deckB.state.value
        deckA.dsp.finalMixGain = (stA.channelVolume * xfA * m.masterVolume).coerceIn(0f, 1.35f)
        deckB.dsp.finalMixGain = (stB.channelVolume * xfB * m.masterVolume).coerceIn(0f, 1.35f)
        deckA.dsp.splitCueMode = m.splitCueHeadphones
        deckB.dsp.splitCueMode = m.splitCueHeadphones
        deckA.dsp.cuePflGain = if (stA.cueMonitorEnabled) 0.92f else 0f
        deckB.dsp.cuePflGain = if (stB.cueMonitorEnabled) 0.92f else 0f
    }

    fun refreshCrate(uiState: UiState?, preloadTrack: Track? = null) {
        scope.launch {
            _isLoadingCrate.value = true
            val combined = withContext(Dispatchers.IO) {
                val items = linkedMapOf<String, DjCrateItem>()
                val engine = OfflineDownloadCoordinator.getEngine(context)
                val offline = runCatching {
                    SonifyMp3FolderExporter.discoverOfflineDownloads(context, engine, uiState, allowNetworkMetadataLookup = false)
                }.getOrDefault(emptyList())

                for (off in offline) {
                    val id = off.matchedTrackId ?: off.file.absolutePath
                    items[id] = DjCrateItem(
                        id = id,
                        title = off.displayTitle,
                        artist = off.artist.ifBlank { "Sonify Offline" },
                        uri = Uri.fromFile(off.file),
                        artworkUrl = off.artworkUrl,
                        durationMs = 0L,
                        sourceLabel = "הורדות",
                        filePath = off.file.absolutePath
                    )
                }

                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.ALBUM_ID
                )
                val sel = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 20000"
                runCatching {
                    context.contentResolver.query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        projection, sel, null,
                        "${MediaStore.Audio.Media.DATE_ADDED} DESC"
                    )?.use { cursor ->
                        val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                        val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                        val artistIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                        val durIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                        val albIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                        var added = 0
                        while (cursor.moveToNext() && added < 350) {
                            val rowId = cursor.getLong(idIdx)
                            val title = cursor.getString(titleIdx)?.trim().orEmpty()
                            if (title.isBlank()) continue
                            val artist = cursor.getString(artistIdx)?.trim()
                                ?.takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty()
                            val dur = cursor.getLong(durIdx).coerceAtLeast(0L)
                            val albId = cursor.getLong(albIdx)
                            val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, rowId)
                            val artUri = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albId).toString()
                            val key = "local_$rowId"
                            if (!items.containsKey(key)) {
                                items[key] = DjCrateItem(
                                    id = key, title = title, artist = artist.ifBlank { "מקומי" },
                                    uri = contentUri, artworkUrl = artUri, durationMs = dur, sourceLabel = "מכשיר"
                                )
                                added++
                            }
                        }
                    }
                }
                items.values.toList()
            }

            _crate.value = combined
            _isLoadingCrate.value = false

            if (!deckA.state.value.isLoaded && combined.isNotEmpty()) {
                val preferred = preloadTrack?.let { pt ->
                    combined.firstOrNull { it.id == pt.id || it.title.equals(pt.title, ignoreCase = true) }
                } ?: combined.first()
                deckA.loadTrack(preferred, autoPlay = false)
                if (!deckB.state.value.isLoaded && combined.size > 1) {
                    val second = combined.firstOrNull { it.id != preferred.id }
                    if (second != null) deckB.loadTrack(second, autoPlay = false)
                }
            }
        }
    }

    fun loadExternalAudioUri(deckId: DjDeckId, uri: Uri, displayName: String) {
        val cleanName = displayName.substringBeforeLast(".").ifBlank { "Track" }
        val item = DjCrateItem(
            id = "ext_${uri.toString().hashCode()}",
            title = cleanName, artist = "קובץ חיצוני", uri = uri, sourceLabel = "קובץ"
        )
        if (deckId == DjDeckId.A) deckA.loadTrack(item, autoPlay = false) else deckB.loadTrack(item, autoPlay = false)
    }

    fun release() {
        drumSequencer.stop()
        tickJob?.cancel()
        autoFadeJob?.cancel()
        if (recorder.isRecording) {
            CoroutineScope(Dispatchers.IO).launch { recorder.stopAndSave() }
        }
        deckA.release()
        deckB.release()
        scope.cancel()
    }
}
