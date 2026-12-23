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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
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
// 2. מודלים: 16 Beat FX, 6 Color FX, 4-Band Stems, 8 Pad Modes, Macros, SFX Store
// =========================================================================

enum class DjDeckId { A, B }

enum class DjFxType(val labelHe: String, val labelEn: String) {
    NONE("כבוי", "OFF"),
    ECHO("הד (Echo)", "ECHO"),
    HPF_ECHO("אקו גבוה", "HPF ECHO"),
    LPF_ECHO("אקו נמוך", "LPF ECHO"),
    PITCH_ECHO("אקו עולה", "SHIMMER"),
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
    RING_MOD("רינג מוד", "RING MOD"),
    VINYL_WARM("ויניל חם", "VINYL"),
    CHORUS("קורוס סטריאו", "CHORUS"),
    OVERDRIVE("אוברדרייב", "DRIVE"),
    NOISE_GATE("גייט טראנס", "TRANCE"),
    LOW_CUT_SWEEP("סוויפ בנייה", "HPF RISE")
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
    SCRATCH("סקראץ'", "Scratch"),
    SLICER("סלייסר", "Slicer"),
    PITCH_PLAY("פיץ' פליי", "Pitch Play"),
    TONE_FX("FX רגעי", "Instant FX"),
    SAVED_LOOPS("לופים שמורים", "Saved Loops"),
    SAMPLER("סאמפלר", "Sampler")
}

enum class DjVinylScratchMode(val shortLabel: String, val labelHe: String, val labelEn: String) {
    FULL("SCR", "שריטה מלאה (אחורה+קדימה)", "Full Vinyl Scratch (Fwd+Back)"),
    BACKWARD_ONLY("SCR◄", "שריטה באחורה בלבד", "Backward Scratch Only"),
    OFF("MUTE", "כבוי (חיפוש שקט)", "Off (Silent Cue)")
}

enum class DjAutoScratchPattern(val labelHe: String, val labelEn: String, val colorHex: Long) {
    BABY("בייבי סקראץ'", "BABY SCRATCH", 0xFF00E5FF),
    CHIRP("צ'ירפ חד", "CHIRP CUT", 0xFFFF2E93),
    TRANSFORM("טרנספורמר", "TRANSFORM", 0xFFFFB020),
    FLARE("פלייר כפול", "2-CLICK FLARE", 0xFF8B5CF6),
    REVERSE_DRAG("גרירה אחורה", "HEAVY DRAG", 0xFFFF3B30),
    TEAR("טיר כפול", "TEAR SCRATCH", 0xFF22C55E),
    UZI("עוזי מהיר", "UZI STUTTER", 0xFF3B82F6),
    BACKSPIN("בק-ספין", "SPIN BACK", 0xFFF97316)
}

enum class DjPortraitLayout(val labelHe: String, val labelEn: String) {
    FOCUS_SINGLE("פוקוס נוח (A/B)", "Focus Deck (A/B)"),
    STACKED_VERTICAL("פיצול מאונך (A מעל B)", "Stacked (A over B)"),
    DUAL_COMPACT("2 עמודות (רחב)", "Dual Columns")
}

enum class DjVinylBrakeSpeed(val durationMs: Long, val labelHe: String, val labelEn: String) {
    FAST(240L, "מהיר (0.2s)", "Fast (0.2s)"),
    CLUB(680L, "מועדון (0.7s)", "Club (0.7s)"),
    SLOW(1700L, "פטיפון איטי (1.7s)", "Slow (1.7s)")
}

enum class DjWaveformZoom(val mult: Int, val label: String) {
    OVERVIEW_1X(1, "1x"),
    ZOOM_2X(2, "2x"),
    ZOOM_4X(4, "4x")
}

data class DjSavedLoop(
    val startMs: Long,
    val endMs: Long,
    val beats: Float,
    val autoArm: Boolean = false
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
    val musicalKeyLabel: String = "Am",
    val firstBeatOffsetMs: Long = 0L,
    val autoCueMs: Long = 0L,
    val rmsLoudness: Float = 0.22f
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
    val musicalKeyLabel: String = "Am",
    val beatGridOffsetMs: Long = 0L,
    val currentBar: Int = 1,
    val currentBeatInBar: Int = 1,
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
    val scratchVelocity: Float = 0f,
    val isScratchAudioActive: Boolean = false,
    val activeScratchPattern: DjAutoScratchPattern? = null,
    val isCuePreviewHolding: Boolean = false,
    val isSlipReverseHolding: Boolean = false,
    val isBuildUpRunning: Boolean = false,
    // EQ, AutoGain & Color FX
    val trimGain: Float = 1.0f,
    val autoGainMultiplier: Float = 1.0f,
    val eqHigh: Float = 0f,
    val eqMid: Float = 0f,
    val eqLow: Float = 0f,
    val killHigh: Boolean = false,
    val killMid: Boolean = false,
    val killLow: Boolean = false,
    val isolatorEqMode: Boolean = true,
    val colorFxType: DjColorFxType = DjColorFxType.FILTER,
    val filterValue: Float = 0f,
    val filterResonance: Float = 1.4f,
    // 4-Band Real-Time Stems
    val stemMode: DjStemMode = DjStemMode.FULL,
    val stemVocals: Float = 1.0f,
    val stemDrums: Float = 1.0f,
    val stemBass: Float = 1.0f,
    val stemMelody: Float = 1.0f,
    val muteVocals: Boolean = false,
    val muteDrums: Boolean = false,
    val muteBass: Boolean = false,
    val muteMelody: Boolean = false,
    // 20 Studio Beat FX + Dual FX2 Chain + 3-Band FX Frequency Isolator
    val fxType: DjFxType = DjFxType.NONE,
    val fxEnabled: Boolean = false,
    val fxFreeze: Boolean = false,
    val fxWetDry: Float = 0.45f,
    val fxParamX: Float = 0.50f,
    val fxParamY: Float = 0.50f,
    val fxBeatDivision: Float = 0.5f,
    val fxBandLow: Boolean = true,
    val fxBandMid: Boolean = true,
    val fxBandHigh: Boolean = true,
    val fx2Type: DjFxType = DjFxType.NONE,
    val fx2Enabled: Boolean = false,
    val fx2WetDry: Float = 0.35f,
    val reversePlayActive: Boolean = false,
    val remainingBars: Int = 0,
    // Transport, Cue, Hot Cues, Loops, Slicer, Pitch Play
    val mainCueMs: Long = 0L,
    val hotCuesMs: List<Long?> = List(8) { null },
    val hotCueLabels: List<String> = List(8) { "" },
    val activePitchCueSlot: Int = 0,
    val savedLoops: List<DjSavedLoop?> = List(8) { null },
    val loopActive: Boolean = false,
    val loopStartMs: Long = 0L,
    val loopEndMs: Long = 0L,
    val loopBeats: Float = 4f,
    val lastLoopStartMs: Long = 0L,
    val lastLoopEndMs: Long = 0L,
    val activeRollBeats: Float? = null,
    val activeSliceIndex: Int = 0,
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
    val clubSubBoost: Float = 0f,       // 0.0..1.0 (+0..+8dB sub punch)
    val masterClarity: Float = 0f,      // 0.0..1.0 harmonic top-end exciter
    val clubCompressorEnabled: Boolean = false,
    val talkoverDuckActive: Boolean = false, // -12dB smooth MC/announcement ducking
    val stereoWidth: Float = 1.0f,      // 0.0 (Mono) .. 1.0 (Normal) .. 1.6 (Wide)
    val monoOutputEnabled: Boolean = false,
    val masterLimiterEnabled: Boolean = true,
    val spectrumBars: List<Float> = List(16) { 0f },
    val autoGainEnabled: Boolean = true,
    val autoCueSkipSilence: Boolean = true,
    val vinylBrakeSpeed: DjVinylBrakeSpeed = DjVinylBrakeSpeed.CLUB,
    val vinylScratchMode: DjVinylScratchMode = DjVinylScratchMode.FULL,
    val vinylNeedleTexture: Float = 0.55f, // 0.0..1.0 authentic stylus grit & groove zip
    val motorStartTorque: Boolean = true,
    val jogSensitivity: Float = 1.0f,   // 0.5..2.0
    val waveformZoom: DjWaveformZoom = DjWaveformZoom.OVERVIEW_1X,
    val metronomeEnabled: Boolean = false,
    val splitCueHeadphones: Boolean = false,
    val headphoneCueMix: Float = 0.50f,
    val samplerVolume: Float = 0.85f,
    val samplerBankB: Boolean = false,
    val autoMixEnabled: Boolean = false,
    val isRecording: Boolean = false,
    val recordingElapsedSec: Int = 0,
    val lastRecordedFileName: String? = null,
    val masterPeakL: Float = 0f,
    val masterPeakR: Float = 0f,
    val sessionHistory: List<String> = emptyList(),
    val customPadNames: Map<Int, String> = emptyMap(),
    val statusBanner: String? = null
)

// =========================================================================
// 2B. תאימות הרמונית ו-Key Sync (Camelot Wheel — 12 מפתחות מאז'ור + 12 מינור)
// =========================================================================

object CamelotHarmony {
    // Pitch class 0=C, 1=C#, 2=D, 3=D#, 4=E, 5=F, 6=F#, 7=G, 8=G#, 9=A, 10=A#, 11=B
    private val MAJOR_CAMELOT = arrayOf("8B", "3B", "10B", "5B", "12B", "7B", "2B", "9B", "4B", "11B", "6B", "1B")
    private val MINOR_CAMELOT = arrayOf("5A", "12A", "7A", "2A", "9A", "4A", "11A", "6A", "1A", "8A", "3A", "10A")
    private val NOTE_NAMES = arrayOf("C", "C#", "D", "Eb", "E", "F", "F#", "G", "Ab", "A", "Bb", "B")

    fun camelotAndLabelFor(pitchClass: Int, isMajor: Boolean): Pair<String, String> {
        val pc = ((pitchClass % 12) + 12) % 12
        val cam = if (isMajor) MAJOR_CAMELOT[pc] else MINOR_CAMELOT[pc]
        val lbl = if (isMajor) NOTE_NAMES[pc] else "${NOTE_NAMES[pc]}m"
        return cam to lbl
    }

    fun areCompatible(keyA: String, keyB: String): Boolean {
        val a = parse(keyA) ?: return false
        val b = parse(keyB) ?: return false
        if (a.first == b.first) return true
        if (a.second == b.second) {
            val diff = abs(a.first - b.first)
            if (diff == 1 || diff == 11) return true
        }
        return false
    }

    /**
     * מחשב את הזזת חצאי-הטון המינימלית (-6..+6) כדי לנעול הרמונית את sourceKey ל-targetKey!
     */
    fun shortestSemitoneShiftToMatch(sourceCamelot: String, targetCamelot: String): Int {
        val srcPc = camelotToPitchClass(sourceCamelot) ?: return 0
        val dstPc = camelotToPitchClass(targetCamelot) ?: return 0
        var diff = (dstPc - srcPc) % 12
        if (diff > 6) diff -= 12
        if (diff < -6) diff += 12
        return diff.coerceIn(-4, 4)
    }

    private fun camelotToPitchClass(cam: String): Int? {
        val t = cam.trim().uppercase()
        val mIdx = MAJOR_CAMELOT.indexOf(t)
        if (mIdx >= 0) return mIdx
        val nIdx = MINOR_CAMELOT.indexOf(t)
        if (nIdx >= 0) return nIdx
        return null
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
// 2C. חנות אפקטים מקצועית אמיתית אונליין (Freesound.org + Mixkit Studio + Archive.org)
//     כולל חיפוש בעברית ואנגלית, האזנה מקדימה, הורדה קבועה לאופליין ושיוך לכל פד!
// =========================================================================

enum class SfxSourceSite(val labelHe: String, val labelEn: String) {
    ALL("כל האתרים (4)", "All Sites (4)"),
    MIXKIT("Mixkit Studio", "Mixkit Studio"),
    FREESOUND("Freesound.org", "Freesound.org"),
    ARCHIVE("Archive.org", "Archive.org"),
    WIKIMEDIA("Wikimedia Studio", "Wikimedia Audio"),
    DOWNLOADED("ההורדות שלי", "My Downloaded")
}

data class OnlineSfxResult(
    val id: String,
    val title: String,
    val previewUrl: String,
    val sourceSite: SfxSourceSite,
    val category: String = "DJ SFX",
    val durationSec: Float = 0f,
    val author: String = "",
    val localFilePath: String? = null
)

data class OnlineSfxStoreState(
    val query: String = "",
    val selectedSource: SfxSourceSite = SfxSourceSite.ALL,
    val isSearching: Boolean = false,
    val results: List<OnlineSfxResult> = emptyList(),
    val downloadedSfx: List<OnlineSfxResult> = emptyList(),
    val downloadingIds: Set<String> = emptySet(),
    val previewingId: String? = null,
    val lastError: String? = null
)

class ProDjOnlineSfxManager(
    private val context: Context,
    private val scope: CoroutineScope,
    private val sampler: ProDjSamplerEngine,
    private val onBanner: (String) -> Unit
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val sfxDir = File(context.filesDir, "sonify_dj_sfx_v1").apply { mkdirs() }
    private val metaFile = File(sfxDir, "sfx_library.json")
    private val prefs = context.applicationContext.getSharedPreferences("sonify_dj_sfx_prefs_v1", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(OnlineSfxStoreState())
    val state: StateFlow<OnlineSfxStoreState> = _state.asStateFlow()

    private var previewPlayer: ExoPlayer? = null
    private var searchJob: Job? = null

    private val hebrewToEnglishDjMap = mapOf(
        "צופר" to "airhorn",
        "צפירה" to "airhorn",
        "סירנה" to "siren",
        "לייזר" to "laser zap",
        "סקראץ" to "vinyl scratch",
        "סקרץ" to "vinyl scratch",
        "דרופ" to "bass drop",
        "רייזר" to "riser sweep",
        "עלייה" to "riser",
        "פיצוץ" to "explosion impact",
        "בום" to "boom sub impact",
        "קהל" to "crowd cheer",
        "מחיאות" to "applause",
        "כפיים" to "clap",
        "קלאפ" to "clap",
        "קיק" to "808 kick drum",
        "תוף" to "drum hit",
        "תופים" to "drum loop",
        "סנר" to "snare drum",
        "הייהאט" to "hihat",
        "מצילה" to "cymbal crash",
        "משרוקית" to "whistle",
        "רעם" to "thunder",
        "צחוק" to "laugh",
        "ווקאל" to "dj vocal",
        "שירה" to "vocal chop",
        "ריוויינד" to "rewind vinyl",
        "קאובל" to "cowbell",
        "בס" to "808 bass",
        "אקדח" to "gunshot",
        "זכוכית" to "glass shatter",
        "רוח" to "whoosh sweep",
        "מסיבה" to "party horn",
        "טראפ" to "trap 808",
        "האוס" to "house stab",
        "טכנו" to "techno synth",
        "קיק טכנו" to "techno kick",
        "סנר טראפ" to "trap snare",
        "הייהאט פתוח" to "open hihat",
        "הייהאט סגור" to "closed hihat",
        "בונגו" to "bongo drum",
        "קונגה" to "conga drum",
        "שייקר" to "shaker percussion",
        "רימשוט" to "rimshot snare",
        "מקצב" to "drum beat",
        "אקורד" to "synth chord stab",
        "סינתי" to "synth lead",
        "טום" to "tom drum"
    )

    init {
        loadDownloadedLibrary()
        restoreCustomPadAssignments()
    }

    fun getFreesoundApiKey(): String = prefs.getString("freesound_token", "").orEmpty()
    fun setFreesoundApiKey(token: String) {
        prefs.edit().putString("freesound_token", token.trim()).apply()
    }

    private fun translateQueryForProSites(raw: String): String {
        var q = raw.trim()
        for ((he, en) in hebrewToEnglishDjMap) {
            if (q.contains(he)) {
                q = q.replace(he, en)
            }
        }
        // Strip remaining Hebrew punctuation/chars if translated
        val asciiPart = q.replace(Regex("[^A-Za-z0-9\\s\\-_]"), " ").replace(Regex("\\s+"), " ").trim()
        return asciiPart.ifBlank { "dj sound effect" }
    }

    fun setSourceFilter(src: SfxSourceSite) {
        _state.update { it.copy(selectedSource = src) }
        if (src != SfxSourceSite.DOWNLOADED && _state.value.query.isNotBlank()) {
            searchOnline(_state.value.query)
        }
    }

    fun searchOnline(rawQuery: String) {
        val clean = rawQuery.trim().ifBlank { "dj airhorn" }
        _state.update { it.copy(query = clean, isSearching = true, lastError = null) }
        searchJob?.cancel()
        searchJob = scope.launch(Dispatchers.IO) {
            val engQuery = translateQueryForProSites(clean)
            val filter = _state.value.selectedSource
            val allResults = mutableListOf<OnlineSfxResult>()

            coroutineScope {
                val mixkitJob: Deferred<List<OnlineSfxResult>>? =
                    if (filter == SfxSourceSite.ALL || filter == SfxSourceSite.MIXKIT) {
                        async { runCatching { searchMixkitStudio(engQuery) }.getOrDefault(emptyList()) }
                    } else null
                val freesoundJob: Deferred<List<OnlineSfxResult>>? =
                    if (filter == SfxSourceSite.ALL || filter == SfxSourceSite.FREESOUND) {
                        async { runCatching { searchFreesoundPro(engQuery) }.getOrDefault(emptyList()) }
                    } else null
                val archiveJob: Deferred<List<OnlineSfxResult>>? =
                    if (filter == SfxSourceSite.ALL || filter == SfxSourceSite.ARCHIVE) {
                        async { runCatching { searchArchiveOrgSfx(engQuery) }.getOrDefault(emptyList()) }
                    } else null
                val wikiJob: Deferred<List<OnlineSfxResult>>? =
                    if (filter == SfxSourceSite.ALL || filter == SfxSourceSite.WIKIMEDIA) {
                        async { runCatching { searchWikimediaProAudio(engQuery) }.getOrDefault(emptyList()) }
                    } else null

                mixkitJob?.await()?.let { allResults.addAll(it) }
                freesoundJob?.await()?.let { allResults.addAll(it) }
                archiveJob?.await()?.let { allResults.addAll(it) }
                wikiJob?.await()?.let { allResults.addAll(it) }
            }

            // Deduplicate by URL and mark already-downloaded items
            val downloadedById = _state.value.downloadedSfx.associateBy { it.id }
            val merged = allResults
                .distinctBy { it.previewUrl }
                .map { item ->
                    val dl = downloadedById[item.id]
                    if (dl != null) item.copy(localFilePath = dl.localFilePath) else item
                }
                .take(40)

            _state.update {
                it.copy(
                    isSearching = false,
                    results = merged,
                    lastError = if (merged.isEmpty()) "לא נמצאו אפקטים ל-\"$clean\" (נסה מילה באנגלית כמו airhorn, riser, drop, scratch)" else null
                )
            }
        }
    }

    /**
     * 1. Mixkit Studio Sound Effects (Envato — https://mixkit.co/free-sound-effects/)
     */
    private fun searchMixkitStudio(engQuery: String): List<OnlineSfxResult> {
        val slug = engQuery.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        val urlsToTry = listOf(
            "https://mixkit.co/free-sound-effects/discover/$slug/",
            "https://mixkit.co/free-sound-effects/$slug/"
        )
        val out = mutableListOf<OnlineSfxResult>()
        val urlRegex = Regex("""https://assets\.mixkit\.co/active_storage/sfx/(\d+)/(\d+)-preview\.mp3""")
        val cardRegex = Regex(
            """data-audio-player-preview-url-value="(https://assets\.mixkit\.co/[^"]+\.mp3)".{0,900}?item-grid-card__title[^>]*>\s*([^<]+?)\s*<""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )

        for (pageUrl in urlsToTry) {
            val req = Request.Builder()
                .url(pageUrl)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                .header("Accept", "text/html,application/xhtml+xml")
                .build()
            val html = runCatching {
                http.newCall(req).execute().use { resp -> if (resp.isSuccessful) resp.body?.string().orEmpty() else "" }
            }.getOrDefault("")
            if (html.length < 500) continue

            // First try rich title + preview URL match
            for (m in cardRegex.findAll(html)) {
                val mp3 = m.groupValues[1].trim()
                val title = m.groupValues[2].trim().replace("&amp;", "&").replace("&#39;", "'")
                val idNum = urlRegex.find(mp3)?.groupValues?.getOrNull(1) ?: mp3.hashCode().toString()
                out.add(
                    OnlineSfxResult(
                        id = "mixkit_$idNum",
                        title = title.ifBlank { "Mixkit SFX #$idNum" },
                        previewUrl = mp3,
                        sourceSite = SfxSourceSite.MIXKIT,
                        category = engQuery.uppercase(),
                        author = "Mixkit Studio"
                    )
                )
                if (out.size >= 14) break
            }
            // Fallback raw MP3 extraction if HTML template shifted
            if (out.isEmpty()) {
                for (m in urlRegex.findAll(html)) {
                    val mp3 = m.value
                    val idNum = m.groupValues[1]
                    out.add(
                        OnlineSfxResult(
                            id = "mixkit_$idNum",
                            title = "${engQuery.replaceFirstChar { it.uppercase() }} FX #$idNum",
                            previewUrl = mp3,
                            sourceSite = SfxSourceSite.MIXKIT,
                            category = engQuery.uppercase(),
                            author = "Mixkit Studio"
                        )
                    )
                    if (out.size >= 12) break
                }
            }
            if (out.isNotEmpty()) break
        }
        return out
    }

    /**
     * 2. Freesound.org (World's #1 Pro SFX Community — supports BOTH official APIv2 token & public search!)
     */
    private fun searchFreesoundPro(engQuery: String): List<OnlineSfxResult> {
        val enc = URLEncoder.encode(engQuery, "UTF-8")
        val apiToken = getFreesoundApiKey()
        if (apiToken.isNotBlank()) {
            val apiUrl = "https://freesound.org/apiv2/search/text/?query=$enc&fields=id,name,previews,duration,username&page_size=15"
            val req = Request.Builder().url(apiUrl).header("Authorization", "Token $apiToken").build()
            val body = runCatching {
                http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
            }.getOrDefault("")
            if (body.startsWith("{")) {
                val arr = JSONObject(body).optJSONArray("results")
                if (arr != null && arr.length() > 0) {
                    val list = mutableListOf<OnlineSfxResult>()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val prev = o.optJSONObject("previews")
                        val mp3 = prev?.optString("preview-hq-mp3", "").orEmpty()
                            .ifBlank { prev?.optString("preview-lq-mp3", "").orEmpty() }
                        if (mp3.startsWith("http")) {
                            list.add(
                                OnlineSfxResult(
                                    id = "fs_${o.optInt("id")}",
                                    title = o.optString("name", "Freesound FX"),
                                    previewUrl = mp3,
                                    sourceSite = SfxSourceSite.FREESOUND,
                                    durationSec = o.optDouble("duration", 0.0).toFloat(),
                                    author = o.optString("username", "Freesound")
                                )
                            )
                        }
                    }
                    if (list.isNotEmpty()) return list
                }
            }
        }

        // Public zero-token Freesound.org search parser
        val searchUrl = "https://freesound.org/search/?q=$enc&f=duration:%5B0.1+TO+18%5D"
        val req = Request.Builder()
            .url(searchUrl)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
            .build()
        val html = runCatching {
            http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
        }.getOrDefault("")
        if (html.length < 400) return emptyList()

        val results = mutableListOf<OnlineSfxResult>()
        val playerRegex = Regex(
            """data-mp3="(https://cdn\.freesound\.org/previews/[^"]+\.mp3)"[^>]*?(?:data-title="([^"]+)")?""",
            RegexOption.IGNORE_CASE
        )
        for (m in playerRegex.findAll(html)) {
            val mp3 = m.groupValues[1].trim()
            val rawTitle = m.groupValues[2].trim().replace("&amp;", "&").replace("&#x27;", "'")
            val idMatch = Regex("/(\\d+)_\\d+-[hl]q\\.mp3").find(mp3)?.groupValues?.getOrNull(1) ?: mp3.hashCode().toString()
            results.add(
                OnlineSfxResult(
                    id = "fs_$idMatch",
                    title = rawTitle.ifBlank { "${engQuery.replaceFirstChar { it.uppercase() }} #$idMatch" },
                    previewUrl = mp3,
                    sourceSite = SfxSourceSite.FREESOUND,
                    category = engQuery.uppercase(),
                    author = "Freesound.org"
                )
            )
            if (results.size >= 14) break
        }
        if (results.isEmpty()) {
            val rawCdnRegex = Regex("""https://cdn\.freesound\.org/previews/\d+/(\d+)_\d+-(?:hq|lq)\.mp3""")
            for (m in rawCdnRegex.findAll(html)) {
                val mp3 = m.value
                val idNum = m.groupValues[1]
                results.add(
                    OnlineSfxResult(
                        id = "fs_$idNum",
                        title = "${engQuery.replaceFirstChar { it.uppercase() }} FX #$idNum",
                        previewUrl = mp3,
                        sourceSite = SfxSourceSite.FREESOUND,
                        category = engQuery.uppercase(),
                        author = "Freesound.org"
                    )
                )
                if (results.size >= 12) break
            }
        }
        return results
    }

    /**
     * 3. Internet Archive Official Public JSON Audio SFX API (Zero API Key — 100% Reliable Fallback!)
     */
    private fun searchArchiveOrgSfx(engQuery: String): List<OnlineSfxResult> {
        val q = URLEncoder.encode("($engQuery) AND mediatype:(audio) AND (sound OR effect OR sfx OR dj OR sample OR loop)", "UTF-8")
        val url = "https://archive.org/advancedsearch.php?q=$q&fl[]=identifier&fl[]=title&fl[]=creator&rows=8&output=json"
        val req = Request.Builder().url(url).header("User-Agent", "SonifyProDJ/3.0").build()
        val body = runCatching {
            http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
        }.getOrDefault("")
        if (!body.startsWith("{")) return emptyList()

        val docs = JSONObject(body).optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()
        val results = mutableListOf<OnlineSfxResult>()
        for (i in 0 until min(docs.length(), 6)) {
            val doc = docs.getJSONObject(i)
            val ident = doc.optString("identifier", "").trim()
            val title = doc.optString("title", ident).trim()
            val creator = doc.optString("creator", "Archive.org").trim()
            if (ident.isBlank()) continue

            // Fetch item files JSON to grab a real playable MP3/OGG/WAV
            val metaReq = Request.Builder().url("https://archive.org/metadata/$ident/files").header("User-Agent", "SonifyProDJ/3.0").build()
            val metaTxt = runCatching {
                http.newCall(metaReq).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
            }.getOrDefault("")
            if (!metaTxt.startsWith("{")) continue
            val files = JSONObject(metaTxt).optJSONArray("result") ?: continue
            var pickedName: String? = null
            var pickedDur = 0f
            for (fIdx in 0 until files.length()) {
                val fObj = files.getJSONObject(fIdx)
                val fname = fObj.optString("name", "")
                val fl = fname.lowercase()
                val sz = fObj.optString("size", "0").toLongOrNull() ?: 0L
                if ((fl.endsWith(".mp3") || fl.endsWith(".ogg") || fl.endsWith(".wav")) && sz in 4_000L..6_000_000L) {
                    pickedName = fname
                    pickedDur = fObj.optString("length", "0").toFloatOrNull() ?: 0f
                    if (fl.endsWith(".mp3")) break
                }
            }
            if (pickedName != null) {
                val encFile = URLEncoder.encode(pickedName, "UTF-8").replace("+", "%20")
                results.add(
                    OnlineSfxResult(
                        id = "arch_${ident.hashCode()}_${pickedName.hashCode()}",
                        title = title.take(46),
                        previewUrl = "https://archive.org/download/$ident/$encFile",
                        sourceSite = SfxSourceSite.ARCHIVE,
                        durationSec = pickedDur,
                        author = creator.take(26)
                    )
                )
            }
        }
        return results
    }

    /**
     * 4. Wikimedia Commons Official Public JSON Audio API (Zero API Key — Real Studio Percussion & Drum Hits!)
     */
    private fun searchWikimediaProAudio(engQuery: String): List<OnlineSfxResult> {
        val q = URLEncoder.encode("$engQuery filetype:audio", "UTF-8")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$q&gsrlimit=12&prop=imageinfo&iiprop=url|size|mime|duration&format=json"
        val req = Request.Builder().url(url).header("User-Agent", "SonifyProDJ/5.0 (Android Audio App)").build()
        val body = runCatching {
            http.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string().orEmpty() else "" }
        }.getOrDefault("")
        if (!body.startsWith("{")) return emptyList()

        val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return emptyList()
        val results = mutableListOf<OnlineSfxResult>()
        val keys = pages.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val page = pages.optJSONObject(k) ?: continue
            val rawTitle = page.optString("title", "").removePrefix("File:").substringBeforeLast(".")
            val infoArr = page.optJSONArray("imageinfo") ?: continue
            if (infoArr.length() == 0) continue
            val info = infoArr.getJSONObject(0)
            val fileUrl = info.optString("url", "")
            val mime = info.optString("mime", "").lowercase()
            val size = info.optLong("size", 0L)
            val dur = info.optDouble("duration", 0.0).toFloat()
            val lowerUrl = fileUrl.lowercase()
            val supportedExt = lowerUrl.endsWith(".ogg") || lowerUrl.endsWith(".wav") || lowerUrl.endsWith(".mp3") || lowerUrl.endsWith(".oga") || mime.contains("audio")
            if (fileUrl.startsWith("http") && supportedExt && size in 2_000L..4_500_000L && (dur == 0f || dur <= 18f)) {
                results.add(
                    OnlineSfxResult(
                        id = "wiki_${page.optLong("pageid", fileUrl.hashCode().toLong())}",
                        title = rawTitle.replace("_", " ").take(44).ifBlank { "Studio Sample" },
                        previewUrl = fileUrl,
                        sourceSite = SfxSourceSite.WIKIMEDIA,
                        category = engQuery.uppercase(),
                        durationSec = dur,
                        author = "Wikimedia Audio"
                    )
                )
            }
        }
        return results
    }

    /**
     * הורדה ישירה מאתר אפקטים/מקצבים ושיוך אוטומטי לשכבה שנבחרה ביוצר המקצבים (Drum Machine Lane)!
     */
    fun downloadAndAssignToDrumLane(
        item: OnlineSfxResult,
        laneIndex: Int,
        drumSequencer: ProDjDrumSequencer
    ) {
        if (!item.localFilePath.isNullOrBlank() && File(item.localFilePath).exists()) {
            drumSequencer.assignCustomSoundToLane(laneIndex, File(item.localFilePath), item.title)
            onBanner("צליל \"${item.title}\" נטען לשכבה #${laneIndex + 1} ביוצר המקצבים!")
            return
        }
        if (item.id in _state.value.downloadingIds) return
        _state.update { it.copy(downloadingIds = it.downloadingIds + item.id) }
        scope.launch(Dispatchers.IO) {
            val savedPath = runCatching {
                val lower = item.previewUrl.lowercase()
                val ext = when {
                    lower.contains(".wav") -> "wav"
                    lower.contains(".ogg") || lower.contains(".oga") -> "ogg"
                    else -> "mp3"
                }
                val safeId = item.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
                val dest = File(sfxDir, "$safeId.$ext")
                val req = Request.Builder()
                    .url(item.previewUrl)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val b = resp.body ?: error("Empty")
                    FileOutputStream(dest).use { out -> b.byteStream().copyTo(out) }
                }
                if (dest.length() < 1024L) { dest.delete(); error("קובץ ריק") }
                dest.absolutePath
            }.getOrNull()

            if (savedPath != null) {
                val updated = item.copy(localFilePath = savedPath)
                _state.update { cur ->
                    val nextDl = (listOf(updated) + cur.downloadedSfx.filterNot { it.id == item.id })
                    val nextRes = cur.results.map { if (it.id == item.id) updated else it }
                    cur.copy(downloadedSfx = nextDl, results = nextRes, downloadingIds = cur.downloadingIds - item.id)
                }
                persistDownloadedLibrary()
                drumSequencer.assignCustomSoundToLane(laneIndex, File(savedPath), item.title)
                onBanner("הורד ושויך לשכבה #${laneIndex + 1}: ${item.title}")
            } else {
                _state.update { it.copy(downloadingIds = it.downloadingIds - item.id) }
                onBanner("שגיאה בהורדת הצליל — נסה תוצאה אחרת")
            }
        }
    }

    fun importLocalDrumLaneUri(uri: Uri, displayName: String, laneIndex: Int, drumSequencer: ProDjDrumSequencer) {
        scope.launch(Dispatchers.IO) {
            val saved = runCatching {
                val cleanTitle = displayName.substringBeforeLast(".").ifBlank { "Drum Sample" }
                val ext = displayName.substringAfterLast(".", "mp3").lowercase().take(4)
                val id = "local_drum_${System.currentTimeMillis()}"
                val dest = File(sfxDir, "$id.$ext")
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(dest).use { out -> inp.copyTo(out) }
                } ?: return@runCatching null
                OnlineSfxResult(id, cleanTitle, dest.absolutePath, SfxSourceSite.DOWNLOADED, "DRUM", 0f, "המכשיר שלי", dest.absolutePath)
            }.getOrNull()
            if (saved != null && saved.localFilePath != null) {
                _state.update { it.copy(downloadedSfx = listOf(saved) + it.downloadedSfx) }
                persistDownloadedLibrary()
                drumSequencer.assignCustomSoundToLane(laneIndex, File(saved.localFilePath), saved.title)
                onBanner("צליל מקומי נטען לשכבה #${laneIndex + 1}: ${saved.title}")
            }
        }
    }

    fun togglePreview(item: OnlineSfxResult) {
        if (_state.value.previewingId == item.id) {
            stopPreview()
            return
        }
        stopPreview()
        val uri = if (!item.localFilePath.isNullOrBlank() && File(item.localFilePath).exists()) {
            Uri.fromFile(File(item.localFilePath))
        } else {
            Uri.parse(item.previewUrl)
        }
        val p = ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                false
            )
            .build()
        previewPlayer = p
        _state.update { it.copy(previewingId = item.id) }
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) stopPreview()
            }
        })
        p.setMediaItem(MediaItem.fromUri(uri))
        p.prepare()
        p.play()
    }

    fun stopPreview() {
        runCatching { previewPlayer?.stop(); previewPlayer?.release() }
        previewPlayer = null
        _state.update { it.copy(previewingId = null) }
    }

    fun downloadSfx(item: OnlineSfxResult) {
        if (item.id in _state.value.downloadingIds) return
        _state.update { it.copy(downloadingIds = it.downloadingIds + item.id) }
        scope.launch(Dispatchers.IO) {
            val savedPath = runCatching {
                val ext = when {
                    item.previewUrl.lowercase().contains(".wav") -> "wav"
                    item.previewUrl.lowercase().contains(".ogg") -> "ogg"
                    else -> "mp3"
                }
                val safeId = item.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
                val dest = File(sfxDir, "$safeId.$ext")
                val req = Request.Builder()
                    .url(item.previewUrl)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body ?: error("Empty body")
                    FileOutputStream(dest).use { out -> body.byteStream().copyTo(out) }
                }
                if (dest.length() < 1024L) {
                    dest.delete()
                    error("קובץ ריק")
                }
                dest.absolutePath
            }.getOrNull()

            if (savedPath != null) {
                val updatedItem = item.copy(localFilePath = savedPath)
                _state.update { cur ->
                    val nextDl = (listOf(updatedItem) + cur.downloadedSfx.filterNot { it.id == item.id })
                    val nextRes = cur.results.map { if (it.id == item.id) updatedItem else it }
                    cur.copy(downloadedSfx = nextDl, results = nextRes, downloadingIds = cur.downloadingIds - item.id)
                }
                persistDownloadedLibrary()
                onBanner("האפקט \"${item.title}\" הורד! לחץ 'שייך לפד' כדי לשים אותו בסאמפלר")
            } else {
                _state.update { it.copy(downloadingIds = it.downloadingIds - item.id) }
                onBanner("שגיאה בהורדת האפקט — נסה אפקט אחר")
            }
        }
    }

    fun importLocalSfxUri(uri: Uri, displayName: String) {
        scope.launch(Dispatchers.IO) {
            val saved = runCatching {
                val cleanTitle = displayName.substringBeforeLast(".").ifBlank { "Custom SFX" }
                val ext = displayName.substringAfterLast(".", "mp3").lowercase().take(4)
                val id = "local_sfx_${System.currentTimeMillis()}"
                val dest = File(sfxDir, "$id.$ext")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { out -> input.copyTo(out) }
                } ?: return@runCatching null
                OnlineSfxResult(
                    id = id,
                    title = cleanTitle,
                    previewUrl = dest.absolutePath,
                    sourceSite = SfxSourceSite.DOWNLOADED,
                    category = "LOCAL",
                    author = "המכשיר שלי",
                    localFilePath = dest.absolutePath
                )
            }.getOrNull()
            if (saved != null) {
                _state.update { it.copy(downloadedSfx = listOf(saved) + it.downloadedSfx) }
                persistDownloadedLibrary()
                onBanner("יובא אפקט מקומי: ${saved.title}")
            }
        }
    }

    fun deleteDownloadedSfx(item: OnlineSfxResult) {
        item.localFilePath?.let { runCatching { File(it).delete() } }
        _state.update { cur ->
            cur.copy(
                downloadedSfx = cur.downloadedSfx.filterNot { it.id == item.id },
                results = cur.results.map { if (it.id == item.id) it.copy(localFilePath = null) else it }
            )
        }
        persistDownloadedLibrary()
    }

    fun assignSfxToSamplerPad(padOrdinal: Int, item: OnlineSfxResult): Boolean {
        val path = item.localFilePath ?: return false
        val f = File(path)
        if (!f.exists()) return false
        val pad = DjSamplerPad.entries.getOrNull(padOrdinal) ?: return false
        sampler.assignCustomFileToPad(pad, f, item.title)
        prefs.edit()
            .putString("pad_path_$padOrdinal", f.absolutePath)
            .putString("pad_name_$padOrdinal", item.title)
            .apply()
        onBanner("האפקט \"${item.title}\" שויך לפד #${padOrdinal + 1} בסאמפלר!")
        return true
    }

    fun resetSamplerPadToDefault(padOrdinal: Int) {
        val pad = DjSamplerPad.entries.getOrNull(padOrdinal) ?: return
        sampler.clearCustomPad(pad)
        prefs.edit().remove("pad_path_$padOrdinal").remove("pad_name_$padOrdinal").apply()
        onBanner("פד #${padOrdinal + 1} אופס לצליל המובנה")
    }

    fun currentCustomPadNames(): Map<Int, String> {
        val map = mutableMapOf<Int, String>()
        for (i in DjSamplerPad.entries.indices) {
            val p = prefs.getString("pad_path_$i", null)
            val n = prefs.getString("pad_name_$i", null)
            if (!p.isNullOrBlank() && File(p).exists() && !n.isNullOrBlank()) {
                map[i] = n
            }
        }
        return map
    }

    private fun restoreCustomPadAssignments() {
        for (pad in DjSamplerPad.entries) {
            val path = prefs.getString("pad_path_${pad.ordinal}", null) ?: continue
            val name = prefs.getString("pad_name_${pad.ordinal}", pad.titleEn) ?: pad.titleEn
            val f = File(path)
            if (f.exists()) sampler.assignCustomFileToPad(pad, f, name)
        }
    }

    private fun loadDownloadedLibrary() {
        if (!metaFile.exists()) return
        val list = runCatching {
            val arr = JSONArray(metaFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = o.optString("localFilePath", "")
                    if (path.isNotBlank() && File(path).exists()) {
                        add(
                            OnlineSfxResult(
                                id = o.optString("id"),
                                title = o.optString("title"),
                                previewUrl = o.optString("previewUrl"),
                                sourceSite = runCatching { SfxSourceSite.valueOf(o.optString("sourceSite")) }.getOrDefault(SfxSourceSite.DOWNLOADED),
                                category = o.optString("category", "SFX"),
                                durationSec = o.optDouble("durationSec", 0.0).toFloat(),
                                author = o.optString("author", ""),
                                localFilePath = path
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
        _state.update { it.copy(downloadedSfx = list) }
    }

    private fun persistDownloadedLibrary() {
        runCatching {
            val arr = JSONArray()
            _state.value.downloadedSfx.forEach { it ->
                arr.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("previewUrl", it.previewUrl)
                        .put("sourceSite", it.sourceSite.name)
                        .put("category", it.category)
                        .put("durationSec", it.durationSec.toDouble())
                        .put("author", it.author)
                        .put("localFilePath", it.localFilePath ?: "")
                )
            }
            metaFile.writeText(arr.toString())
        }
    }

    fun release() {
        searchJob?.cancel()
        stopPreview()
    }
}


// =========================================================================
// 2D. מנוע שריטת ויניל אמיתית בזמן אמת (ProDjVinylScratchEngine)
//     מקליט בזמן אמת 10 שניות אחרונות מהשיר + מפענח חלון מקומי בעצירה,
//     ומנגן את האודיו האמיתי של השיר אחורה/קדימה ב-AudioTrack Low-Latency
//     עם אינרציה של פטיפון Technics וחיכוך מחט ויניל אותנטי!
// =========================================================================

class ProDjVinylScratchEngine(
    private val context: Context,
    private val deckId: DjDeckId,
    private val scope: CoroutineScope,
    private val recorderSink: ProDjMasterRecorder
) {
    private val ringCapacity = 44100 * 10 // 10 seconds @ 44.1kHz (~1.7MB)
    private val ringBuf = FloatArray(ringCapacity)
    @Volatile private var ringWritePos: Long = 0L
    @Volatile private var ringSampleRate: Int = 44100
    @Volatile private var validSamplesCount: Int = 0

    // Optional decoded window around paused/seeked track position (6 seconds)
    @Volatile private var windowBuf: FloatArray? = null
    @Volatile private var windowStartMs: Long = -1L
    @Volatile private var windowSampleRate: Int = 44100

    // Active scratch session state
    @Volatile var isScratching: Boolean = false
        private set
    @Volatile var targetVelocity: Float = 0f
    @Volatile var currentVelocity: Float = 0f
        private set
    @Volatile var outputGain: Float = 0.90f
    @Volatile var faderCutGate: Boolean = false
    @Volatile var needleTexture: Float = 0.55f
    @Volatile var scratchMode: DjVinylScratchMode = DjVinylScratchMode.FULL

    @Volatile private var useWindowSource: Boolean = false
    @Volatile private var readPosFloat: Double = 0.0
    @Volatile private var anchorTrackPosMs: Long = 0L
    @Volatile private var anchorReadPosFloat: Double = 0.0
    @Volatile private var lastImpulseWallMs: Long = 0L

    private var streamJob: Job? = null
    private var decodeWindowJob: Job? = null
    private var rngState: Int = 0x51A7C3 + deckId.ordinal * 997
    private var bpState1: Float = 0f
    private var bpState2: Float = 0f
    private var satLp: Float = 0f

    /**
     * נקרא אוטומטית מתוך ProDjDeckDspProcessor בזמן ניגון השיר — 0 הקצאות זיכרון!
     */
    fun pushLiveMonoSamples(samples: FloatArray, count: Int, sr: Int) {
        if (count <= 0) return
        ringSampleRate = sr.coerceIn(8000, 96000)
        var w = ringWritePos
        for (i in 0 until count) {
            ringBuf[(w % ringCapacity).toInt()] = samples[i]
            w++
        }
        ringWritePos = w
        val curValid = validSamplesCount + count
        validSamplesCount = if (curValid > ringCapacity) ringCapacity else curValid
    }

    fun clearOnTrackLoad() {
        stopScratch()
        decodeWindowJob?.cancel()
        ringWritePos = 0L
        validSamplesCount = 0
        windowBuf = null
        windowStartMs = -1L
    }

    /**
     * מפענח חלון של 6 שניות מסביב למיקום הנוכחי (4 שניות אחורה + 2 שניות קדימה)
     * כדי שאפשר יהיה לעשות סקראץ' אמיתי גם כששיר עצור או אחרי קפיצה ל-Hot Cue!
     */
    fun primeWindowAround(uri: Uri, centerPosMs: Long) {
        decodeWindowJob?.cancel()
        decodeWindowJob = scope.launch(Dispatchers.IO) {
            val startMs = (centerPosMs - 4000L).coerceAtLeast(0L)
            val endMs = centerPosMs + 2200L
            val decoded = decodeWindowPcm(uri, startMs, endMs)
            if (decoded != null && decoded.first.size > 4000) {
                windowBuf = decoded.first
                windowStartMs = startMs
                windowSampleRate = decoded.second
            }
        }
    }

    fun startScratch(trackPosMs: Long, mode: DjVinylScratchMode, initialGain: Float, texture: Float) {
        scratchMode = mode
        outputGain = initialGain.coerceIn(0f, 1.35f)
        needleTexture = texture.coerceIn(0f, 1f)
        if (mode == DjVinylScratchMode.OFF) return

        anchorTrackPosMs = trackPosMs.coerceAtLeast(0L)
        lastImpulseWallMs = System.currentTimeMillis()
        targetVelocity = 0f
        currentVelocity = 0f
        faderCutGate = false

        // Prefer live ring buffer if we have fresh played audio; otherwise use pre-decoded track window!
        val wBuf = windowBuf
        val winCovers = wBuf != null && windowStartMs >= 0L &&
            trackPosMs in (windowStartMs + 150L)..(windowStartMs + ((wBuf.size.toLong() * 1000L) / windowSampleRate.coerceAtLeast(8000)) - 150L)

        if (validSamplesCount >= ringSampleRate / 2 && !winCovers) {
            useWindowSource = false
            val headIdx = (ringWritePos - 128L).coerceAtLeast(0L)
            readPosFloat = headIdx.toDouble()
            anchorReadPosFloat = readPosFloat
        } else if (winCovers && wBuf != null) {
            useWindowSource = true
            val offsetSamples = ((trackPosMs - windowStartMs).toDouble() / 1000.0) * windowSampleRate.toDouble()
            readPosFloat = offsetSamples.coerceIn(0.0, (wBuf.size - 2).toDouble())
            anchorReadPosFloat = readPosFloat
        } else {
            useWindowSource = false
            val headIdx = (ringWritePos - 128L).coerceAtLeast(0L)
            readPosFloat = headIdx.toDouble()
            anchorReadPosFloat = readPosFloat
        }

        if (isScratching) return
        isScratching = true
        launchScratchAudioLoop()
    }

    /**
     * מקבל תזוזת פלטה במעלות (שלילי = אחורה, חיובי = קדימה) וממיר למהירות ויניל מדויקת!
     */
    fun applyPlatterDelta(angleDeltaDeg: Float, sensitivity: Float) {
        if (!isScratching || scratchMode == DjVinylScratchMode.OFF) return
        val now = System.currentTimeMillis()
        val dtSec = ((now - lastImpulseWallMs).coerceIn(8L, 85L)).toFloat() / 1000f
        lastImpulseWallMs = now

        // Standard Technics 33.3 RPM = 200 deg/sec == 1.0x audio speed
        val rawVel = (angleDeltaDeg / (dtSec * 185f)) * sensitivity.coerceIn(0.5f, 2.0f)
        val clamped = rawVel.coerceIn(-6.5f, 6.5f)
        targetVelocity = if (scratchMode == DjVinylScratchMode.BACKWARD_ONLY && clamped > 0f) {
            0f
        } else {
            clamped
        }
    }

    /**
     * משמש ל-Backspin, Slip Reverse ו-8 פדי Auto-Scratch לשליטה מדויקת במהירות ו-Fader Cut!
     */
    fun setDirectVelocity(velocity: Float, cutMuted: Boolean = false) {
        if (!isScratching) return
        lastImpulseWallMs = System.currentTimeMillis()
        targetVelocity = velocity.coerceIn(-7.0f, 7.0f)
        faderCutGate = cutMuted
    }

    fun estimatedTrackPositionMs(durationMs: Long): Long {
        val sr = (if (useWindowSource) windowSampleRate else ringSampleRate).coerceAtLeast(8000).toDouble()
        val deltaSamples = readPosFloat - anchorReadPosFloat
        val deltaMs = ((deltaSamples / sr) * 1000.0).toLong()
        return (anchorTrackPosMs + deltaMs).coerceIn(0L, durationMs.coerceAtLeast(1L))
    }

    fun stopScratch() {
        isScratching = false
        targetVelocity = 0f
        currentVelocity = 0f
        faderCutGate = false
        streamJob?.cancel()
        streamJob = null
    }

    private fun nextNoise(): Float {
        var x = rngState
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        rngState = x
        return (x.toFloat() / Int.MAX_VALUE.toFloat()).coerceIn(-1f, 1f)
    }

    private fun launchScratchAudioLoop() {
        streamJob?.cancel()
        streamJob = scope.launch(Dispatchers.IO) {
            val outSr = 44100
            val chunkFrames = 512 // ~11.6ms ultra-responsive latency!
            val minBuf = AudioTrack.getMinBufferSize(
                outSr,
                AndroidAudioFormat.CHANNEL_OUT_STEREO,
                AndroidAudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(chunkFrames * 4)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AndroidAudioAttributes.Builder()
                            .setUsage(AndroidAudioAttributes.USAGE_MEDIA)
                            .setContentType(AndroidAudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AndroidAudioFormat.Builder()
                            .setEncoding(AndroidAudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(outSr)
                            .setChannelMask(AndroidAudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build()
            }.getOrNull() ?: return@launch

            val pcmOut = ShortArray(chunkFrames * 2)
            try {
                track.play()
                var smoothGate = 1f
                while (isActive && isScratching) {
                    val now = System.currentTimeMillis()
                    if (now - lastImpulseWallMs > 55L) {
                        // Finger stopped moving on platter -> smooth vinyl friction stop!
                        targetVelocity *= 0.72f
                        if (abs(targetVelocity) < 0.04f) targetVelocity = 0f
                    }

                    val srcSr = (if (useWindowSource) windowSampleRate else ringSampleRate).coerceIn(8000, 96000)
                    val srRatio = srcSr.toDouble() / outSr.toDouble()
                    val wBuf = if (useWindowSource) windowBuf else null
                    val hasRing = validSamplesCount > 512
                    val maxRingEnd = (ringWritePos - 2L).coerceAtLeast(0L)
                    val minRingStart = (ringWritePos - validSamplesCount.toLong() + 2L).coerceAtLeast(0L)

                    val gain = outputGain.coerceIn(0f, 1.35f)
                    val tex = needleTexture.coerceIn(0f, 1f)
                    val gateTarget = if (faderCutGate) 0f else 1f
                    var pos = readPosFloat
                    var vel = currentVelocity
                    val tVel = targetVelocity

                    var outIdx = 0
                    for (i in 0 until chunkFrames) {
                        // Smooth vinyl inertia + click-free fader gate
                        vel += (tVel - vel) * 0.018f
                        smoothGate += (gateTarget - smoothGate) * 0.045f

                        val absVel = abs(vel)
                        val modeAllowed = when (scratchMode) {
                            DjVinylScratchMode.OFF -> false
                            DjVinylScratchMode.BACKWARD_ONLY -> vel < -0.02f
                            DjVinylScratchMode.FULL -> absVel > 0.02f
                        }

                        var sample = 0f
                        if (modeAllowed && absVel > 0.015f) {
                            // Advance cursor (NEGATIVE vel reads real song BACKWARDS!)
                            pos += vel.toDouble() * srRatio

                            var rawTrack = 0f
                            if (wBuf != null && wBuf.size > 4) {
                                // Wrap gently inside 6-second decoded window if user scratches continuously
                                val maxPos = (wBuf.size - 2).toDouble()
                                if (pos < 0.0) pos += maxPos
                                else if (pos >= maxPos) pos -= maxPos
                                val i0 = pos.toInt().coerceIn(0, wBuf.size - 2)
                                val frac = (pos - i0).toFloat()
                                rawTrack = wBuf[i0] * (1f - frac) + wBuf[i0 + 1] * frac
                            } else if (hasRing && maxRingEnd > minRingStart + 64L) {
                                val span = (maxRingEnd - minRingStart).toDouble()
                                if (pos < minRingStart.toDouble()) pos = maxRingEnd.toDouble() - ((minRingStart.toDouble() - pos) % span)
                                else if (pos > maxRingEnd.toDouble()) pos = minRingStart.toDouble() + ((pos - minRingStart.toDouble()) % span)
                                val idx0 = pos.toLong()
                                val frac = (pos - idx0).toFloat()
                                val s0 = ringBuf[(idx0 % ringCapacity).toInt()]
                                val s1 = ringBuf[((idx0 + 1L) % ringCapacity).toInt()]
                                rawTrack = s0 * (1f - frac) + s1 * frac
                            }

                            // Velocity loudness ramp (silent at stop, punchy when dragging)
                            val velEnv = (absVel / 0.35f).coerceIn(0f, 1.15f)

                            // Authentic Technics Cartridge Stylus Resonance & Vinyl Groove Zip!
                            // Pitch of stylus friction tracks finger speed just like real wax!
                            val stylusFreq = (750f + absVel * 1150f).coerceIn(600f, 5200f)
                            val fCoeff = (2f * PI.toFloat() * stylusFreq / outSr).coerceIn(0.05f, 0.72f)
                            val qDamp = 0.72f
                            val excitation = nextNoise() * (0.14f + 0.10f * min(absVel, 4f)) + rawTrack * 0.40f
                            bpState1 += fCoeff * (excitation - bpState1 - qDamp * bpState2)
                            bpState2 += fCoeff * bpState1
                            val vinylBite = bpState1 * tex * (if (vel < 0f) 0.58f else 0.40f)

                            // Slight warm vinyl analog saturation + crisp top presence
                            val combined = rawTrack * 1.18f + vinylBite
                            satLp += 0.35f * (combined - satLp)
                            val shaped = tanh(((combined * 0.78f + (combined - satLp) * 0.55f) * 1.25f).toDouble()).toFloat()
                            sample = shaped * velEnv * gain * smoothGate
                        } else {
                            bpState1 *= 0.92f
                            bpState2 *= 0.92f
                        }

                        val sh = (sample.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                        pcmOut[outIdx++] = sh
                        pcmOut[outIdx++] = sh
                    }

                    readPosFloat = pos
                    currentVelocity = vel
                    track.write(pcmOut, 0, pcmOut.size)

                    if (recorderSink.isRecording && abs(vel) > 0.03f) {
                        recorderSink.pushDeckFrames(deckId, pcmOut, pcmOut.size, outSr)
                    }
                }
            } finally {
                runCatching { track.pause(); track.flush(); track.stop(); track.release() }
            }
        }
    }

    private fun decodeWindowPcm(uri: Uri, startMs: Long, endMs: Long): Pair<FloatArray, Int>? {
        return runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                var trackIdx = -1; var fmt: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                        trackIdx = i; fmt = f; break
                    }
                }
                if (trackIdx < 0 || fmt == null) return@runCatching null
                extractor.selectTrack(trackIdx)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 48000)
                val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                val maxSamples = ((endMs - startMs).coerceIn(1500L, 7000L) * sr / 1000L).toInt()
                val outList = FloatArray(maxSamples)
                var outPos = 0

                extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                val codec = MediaCodec.createDecoderByType(mime)
                try {
                    codec.configure(fmt, null, null, 0)
                    codec.start()
                    val info = MediaCodec.BufferInfo()
                    var sawIn = false; var sawOut = false; var iter = 0
                    while (!sawOut && outPos < maxSamples && iter < 650) {
                        iter++
                        if (!sawIn) {
                            val inIdx = codec.dequeueInputBuffer(5_000L)
                            if (inIdx >= 0) {
                                val buf = codec.getInputBuffer(inIdx)
                                val sz = if (buf != null) extractor.readSampleData(buf, 0) else -1
                                if (sz < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); sawIn = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0); extractor.advance()
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                        if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0 && info.presentationTimeUs >= startMs * 1000L - 50_000L) {
                                outBuf.position(info.offset); outBuf.limit(info.offset + info.size)
                                val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val n = sb.remaining(); var p = 0
                                while (p < n && outPos < maxSamples) {
                                    val s = if (ch == 2 && p + 1 < n) {
                                        (sb.get(p).toFloat() + sb.get(p + 1).toFloat()) / 65536f
                                    } else {
                                        sb.get(p).toFloat() / 32768f
                                    }
                                    outList[outPos++] = s
                                    p += ch
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOut = true
                        } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && sawIn) break
                    }
                } finally {
                    runCatching { codec.stop(); codec.release() }
                }
                if (outPos < 2000) null else outList.copyOf(outPos) to sr
            } finally {
                runCatching { extractor.release() }
            }
        }.getOrNull()
    }
}

// =========================================================================
// 3. ליבת DSP סטריאו מקצועית בזמן אמת לכל דק (16-bit Stereo PCM, Zero-Alloc)
//    4-Band Stems + 3-Band EQ + 6 Color FX + 16 Beat FX + Freeze + Sub-Boost +
//    Stereo Width + Auto-Gain + Transition FX + Master EQ + Limiter + Split-Cue + WAV Rec
// =========================================================================

@OptIn(UnstableApi::class)
class ProDjDeckDspProcessor(
    private val deckId: DjDeckId,
    private val recorderSink: ProDjMasterRecorder,
    private val scratchSink: ProDjVinylScratchEngine? = null
) : BaseAudioProcessor() {

    @Volatile var trimGain: Float = 1.0f
    @Volatile var autoGainMult: Float = 1.0f
    @Volatile var finalMixGain: Float = 0.90f
    @Volatile var cuePflGain: Float = 0f
    @Volatile var headphoneCueMix: Float = 0.50f
    @Volatile var splitCueMode: Boolean = false
    @Volatile var monoMasterMode: Boolean = false
    @Volatile var stereoWidth: Float = 1.0f
    @Volatile var clubSubBoost: Float = 0f
    @Volatile var masterClarity: Float = 0f
    @Volatile var clubCompressorEnabled: Boolean = false
    @Volatile var talkoverDuck: Boolean = false
    @Volatile var limiterEnabled: Boolean = true

    @Volatile var eqHigh: Float = 0f
    @Volatile var eqMid: Float = 0f
    @Volatile var eqLow: Float = 0f
    @Volatile var killHigh: Boolean = false
    @Volatile var killMid: Boolean = false
    @Volatile var killLow: Boolean = false
    @Volatile var isolatorMode: Boolean = true

    @Volatile var transFilterOffset: Float = 0f
    @Volatile var transBassCut: Float = 0f
    @Volatile var transEchoSend: Float = 0f

    @Volatile var masterEqHigh: Float = 0f
    @Volatile var masterEqMid: Float = 0f
    @Volatile var masterEqLow: Float = 0f

    @Volatile var colorFxType: DjColorFxType = DjColorFxType.FILTER
    @Volatile var filterValue: Float = 0f
    @Volatile var filterResonance: Float = 1.4f

    @Volatile var stemVocals: Float = 1.0f
    @Volatile var stemDrums: Float = 1.0f
    @Volatile var stemBass: Float = 1.0f
    @Volatile var stemMelody: Float = 1.0f

    @Volatile var fxType: DjFxType = DjFxType.NONE
    @Volatile var fxEnabled: Boolean = false
    @Volatile var fxFreeze: Boolean = false
    @Volatile var fxWetDry: Float = 0.45f
    @Volatile var fxParamX: Float = 0.50f
    @Volatile var fxParamY: Float = 0.50f
    @Volatile var fxBeatDivision: Float = 0.5f
    @Volatile var fxBandLow: Boolean = true
    @Volatile var fxBandMid: Boolean = true
    @Volatile var fxBandHigh: Boolean = true
    @Volatile var fx2Type: DjFxType = DjFxType.NONE
    @Volatile var fx2Enabled: Boolean = false
    @Volatile var fx2WetDry: Float = 0.35f
    @Volatile var deckBpm: Float = 124.0f
    @Volatile var momentaryTransformCut: Boolean = false
    @Volatile var looperFeedSink: ((ShortArray, Int, Int) -> Unit)? = null

    @Volatile var peakL: Float = 0f
    @Volatile var peakR: Float = 0f
    @Volatile var bandLowEnergy: Float = 0f
    @Volatile var bandMidEnergy: Float = 0f
    @Volatile var bandHighEnergy: Float = 0f

    private var sampleRate = 44100
    private var channels = 2

    private val lowBiquadL = BiquadFilter(); private val lowBiquadR = BiquadFilter()
    private val midBiquadL = BiquadFilter(); private val midBiquadR = BiquadFilter()
    private val highBiquadL = BiquadFilter(); private val highBiquadR = BiquadFilter()
    private val colorFilterL = BiquadFilter(); private val colorFilterR = BiquadFilter()
    private val autoWahL = BiquadFilter(); private val autoWahR = BiquadFilter()
    private val echoColorL = BiquadFilter(); private val echoColorR = BiquadFilter()

    private var stBassL = 0f; private var stBassR = 0f
    private var stHighLpL = 0f; private var stHighLpR = 0f
    private var stVocLp = 0f; private var stVocHp = 0f
    private var subLpL = 0f; private var subLpR = 0f
    private var fxIsoLpL = 0f; private var fxIsoLpR = 0f
    private var fxIsoHpL = 0f; private var fxIsoHpR = 0f
    private var clarityLpL = 0f; private var clarityLpR = 0f
    private var compEnv = 0.1f
    private var duckGainSmooth = 1.0f
    private var chorusPhase = 0.0
    private var sweepPhase = 0.0
    private var fx2DelayIdx = 0
    private val fx2DelaySize = 32768
    private val fx2DelayL = FloatArray(fx2DelaySize)
    private val fx2DelayR = FloatArray(fx2DelaySize)
    private var meterLp = 0f; private var meterHp = 0f

    private val delaySize = 96000
    private val delayBufL = FloatArray(delaySize)
    private val delayBufR = FloatArray(delaySize)
    private var delayWriteIdx = 0

    private val colorDelaySize = 32768
    private val colorDelayL = FloatArray(colorDelaySize)
    private val colorDelayR = FloatArray(colorDelaySize)
    private var colorDelayIdx = 0

    private val combDelays = intArrayOf(1557, 1617, 1491, 1422)
    private val combBufsL = Array(4) { FloatArray(combDelays[it]) }
    private val combBufsR = Array(4) { FloatArray(combDelays[it] + 23) }
    private val combIdxL = IntArray(4); private val combIdxR = IntArray(4)
    private val combDampL = FloatArray(4); private val combDampR = FloatArray(4)
    private val apL = FloatArray(4); private val apR = FloatArray(4)

    private var lfoPhase = 0.0
    private var colorLfoPhase = 0.0
    private var gaterPhase = 0.0
    private var spiralReadPhase = 0.0
    private var ringPhase = 0.0
    private var crushCounter = 0; private var crushHoldL = 0f; private var crushHoldR = 0f
    private var colorCrushCnt = 0; private var colorCrushL = 0f; private var colorCrushR = 0f
    private var rngState = 0x12345678
    private var wahUpdateCounter = 0

    private var lastEqLow = Float.NaN; private var lastEqMid = Float.NaN; private var lastEqHigh = Float.NaN
    private var lastKillsMask = -1; private var lastIsoMode = true
    private var lastFilterVal = Float.NaN; private var lastFilterQ = Float.NaN
    private var lastEchoMode = DjFxType.NONE

    private var recScratch = ShortArray(4096)
    private var vinylCaptureScratch = FloatArray(2048)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        sampleRate = inputAudioFormat.sampleRate.coerceIn(8000, 96000)
        channels = inputAudioFormat.channelCount.coerceIn(1, 2)
        resetFilterStates()
        return inputAudioFormat
    }

    override fun onFlush() { resetFilterStates(); peakL = 0f; peakR = 0f }
    override fun onReset() { resetFilterStates(); peakL = 0f; peakR = 0f }

    private fun resetFilterStates() {
        lowBiquadL.reset(); lowBiquadR.reset()
        midBiquadL.reset(); midBiquadR.reset()
        highBiquadL.reset(); highBiquadR.reset()
        colorFilterL.reset(); colorFilterR.reset()
        autoWahL.reset(); autoWahR.reset()
        echoColorL.reset(); echoColorR.reset()
        delayBufL.fill(0f); delayBufR.fill(0f); delayWriteIdx = 0
        colorDelayL.fill(0f); colorDelayR.fill(0f); colorDelayIdx = 0
        for (i in 0 until 4) {
            combBufsL[i].fill(0f); combBufsR[i].fill(0f)
            combIdxL[i] = 0; combIdxR[i] = 0
            combDampL[i] = 0f; combDampR[i] = 0f
            apL[i] = 0f; apR[i] = 0f
        }
        stBassL = 0f; stBassR = 0f; stHighLpL = 0f; stHighLpR = 0f
        stVocLp = 0f; stVocHp = 0f; subLpL = 0f; subLpR = 0f; fxIsoLpL = 0f; fxIsoLpR = 0f; fxIsoHpL = 0f; fxIsoHpR = 0f; clarityLpL = 0f; clarityLpR = 0f; fx2DelayL.fill(0f); fx2DelayR.fill(0f); fx2DelayIdx = 0
        meterLp = 0f; meterHp = 0f
        lastEqLow = Float.NaN; lastFilterVal = Float.NaN; lastEchoMode = DjFxType.NONE
    }

    private fun nextNoise(): Float {
        var x = rngState
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        rngState = x
        return (x.toFloat() / Int.MAX_VALUE.toFloat()).coerceIn(-1f, 1f)
    }

    private fun updateFilterCoefficientsIfNeeded(effFilter: Float, activeFx: DjFxType) {
        val kLow = killLow; val kMid = killMid; val kHigh = killHigh; val iso = isolatorMode
        val curLow = (eqLow + masterEqLow * 0.65f - transBassCut).coerceIn(-1.2f, 1.2f)
        val curMid = (eqMid + masterEqMid * 0.65f).coerceIn(-1.2f, 1.2f)
        val curHigh = (eqHigh + masterEqHigh * 0.65f).coerceIn(-1.2f, 1.2f)
        val kMask = (if (kLow) 1 else 0) or (if (kMid) 2 else 0) or (if (kHigh) 4 else 0)

        if (curLow != lastEqLow || curMid != lastEqMid || curHigh != lastEqHigh || kMask != lastKillsMask || iso != lastIsoMode) {
            val minCutDb = if (iso) -42f else -24f
            val lowDb = if (kLow) -48f else if (curLow >= 0f) curLow * 10f else curLow * (-minCutDb)
            val midDb = if (kMid) -48f else if (curMid >= 0f) curMid * 10f else curMid * (-minCutDb)
            val highDb = if (kHigh) -48f else if (curHigh >= 0f) curHigh * 10f else curHigh * (-minCutDb)

            lowBiquadL.setLowShelf(sampleRate.toFloat(), 240f, lowDb); lowBiquadR.copyCoeffsFrom(lowBiquadL)
            midBiquadL.setPeaking(sampleRate.toFloat(), 1050f, 0.90f, midDb); midBiquadR.copyCoeffsFrom(midBiquadL)
            highBiquadL.setHighShelf(sampleRate.toFloat(), 4200f, highDb); highBiquadR.copyCoeffsFrom(highBiquadL)

            lastEqLow = curLow; lastEqMid = curMid; lastEqHigh = curHigh
            lastKillsMask = kMask; lastIsoMode = iso
        }

        val curQ = filterResonance.coerceIn(0.707f, 4.5f)
        if (effFilter != lastFilterVal || curQ != lastFilterQ) {
            if (effFilter < -0.02f) {
                val norm = ((-effFilter) - 0.02f) / 0.98f
                val cutoff = (18000.0 * (140.0 / 18000.0).pow(norm.toDouble())).toFloat().coerceIn(120f, sampleRate * 0.44f)
                colorFilterL.setLowPass(sampleRate.toFloat(), cutoff, curQ); colorFilterR.copyCoeffsFrom(colorFilterL)
            } else if (effFilter > 0.02f) {
                val norm = (effFilter - 0.02f) / 0.98f
                val cutoff = (35.0 * (6800.0 / 35.0).pow(norm.toDouble())).toFloat().coerceIn(30f, sampleRate * 0.42f)
                colorFilterL.setHighPass(sampleRate.toFloat(), cutoff, curQ); colorFilterR.copyCoeffsFrom(colorFilterL)
            }
            lastFilterVal = effFilter; lastFilterQ = curQ
        }

        if (activeFx != lastEchoMode) {
            if (activeFx == DjFxType.HPF_ECHO) {
                echoColorL.setHighPass(sampleRate.toFloat(), 950f, 1.1f); echoColorR.copyCoeffsFrom(echoColorL)
            } else if (activeFx == DjFxType.LPF_ECHO) {
                echoColorL.setLowPass(sampleRate.toFloat(), 1450f, 1.1f); echoColorR.copyCoeffsFrom(echoColorL)
            }
            lastEchoMode = activeFx
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val tEcho = transEchoSend.coerceIn(0f, 0.95f)
        val activeFx = when {
            fxEnabled && fxType != DjFxType.NONE -> fxType
            tEcho > 0.04f -> DjFxType.ECHO
            else -> DjFxType.NONE
        }
        val effColorVal = (filterValue + transFilterOffset).coerceIn(-1f, 1f)
        updateFilterCoefficientsIfNeeded(effColorVal, activeFx)

        val outBuf = replaceOutputBuffer(remaining)
        val frameCount = remaining / (2 * channels)
        if (frameCount <= 0) {
            inputBuffer.position(inputBuffer.limit()); outBuf.flip(); return
        }

        val sr = sampleRate.toFloat()
        val trim = (trimGain * autoGainMult).coerceIn(0f, 2.5f)
        val mixGain = finalMixGain.coerceIn(0f, 1.4f)
        val pflGain = cuePflGain.coerceIn(0f, 1.2f)
        val splitCue = splitCueMode
        val monoOut = monoMasterMode
        val width = if (monoOut) 0f else stereoWidth.coerceIn(0f, 1.65f)
        val subBoost = clubSubBoost.coerceIn(0f, 1f)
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

        val freezeOn = fxFreeze
        val wet = if (fxEnabled) fxWetDry.coerceIn(0f, 1f) else tEcho
        val dry = if (freezeOn) 0.15f else (1f - wet * 0.62f)
        val px = fxParamX.coerceIn(0f, 1f); val py = fxParamY.coerceIn(0f, 1f)
        val bpmNow = deckBpm.coerceIn(55f, 210f)
        val beatSec = 60.0 / bpmNow.toDouble()
        val cutNow = momentaryTransformCut

        val lpAlphaBass = (2f * PI.toFloat() * 220f / sr).coerceIn(0.001f, 0.5f)
        val lpAlphaSub = (2f * PI.toFloat() * 115f / sr).coerceIn(0.001f, 0.4f)
        val hpAlphaHigh = (2f * PI.toFloat() * 2800f / sr).coerceIn(0.01f, 0.8f)
        val vocLowAlpha = (2f * PI.toFloat() * 320f / sr).coerceIn(0.002f, 0.5f)
        val vocHighAlpha = (2f * PI.toFloat() * 3300f / sr).coerceIn(0.02f, 0.85f)

        val echoDelaySamples = ((beatSec * fxBeatDivision.toDouble() * (0.5 + px.toDouble())) * sr).toInt().coerceIn(800, delaySize - 2)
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
        val spiralPitchRatio = if (activeFx == DjFxType.PITCH_ECHO) (1.25 + px * 0.5) else (1.0 + (0.04 + px * 0.22))
        val ringFreqHz = 60.0 + px * 1400.0

        val recordingNow = recorderSink.isRecording
        val neededRecShorts = frameCount * 2
        if (recordingNow && recScratch.size < neededRecShorts) recScratch = ShortArray(neededRecShorts)
        if (scratchSink != null && vinylCaptureScratch.size < frameCount) vinylCaptureScratch = FloatArray(frameCount)
        var recPos = 0
        var capPos = 0

        var maxL = 0f; var maxR = 0f
        var sumLow = 0f; var sumMid = 0f; var sumHigh = 0f

        for (i in 0 until frameCount) {
            var sL = inputBuffer.short.toFloat() / 32768f
            var sR = if (channels == 2) inputBuffer.short.toFloat() / 32768f else sL

            sL *= trim; sR *= trim
            if (scratchSink != null) vinylCaptureScratch[capPos++] = (sL + sR) * 0.5f

            // 4-Band Continuous Stems
            if (stemsActive) {
                stBassL += lpAlphaBass * (sL - stBassL); stBassR += lpAlphaBass * (sR - stBassR)
                val bassL = stBassL; val bassR = stBassR
                stHighLpL += hpAlphaHigh * (sL - stHighLpL); stHighLpR += hpAlphaHigh * (sR - stHighLpR)
                val highL = sL - stHighLpL; val highR = sR - stHighLpR
                val midBandL = stHighLpL - bassL; val midBandR = stHighLpR - bassR
                val centerMid = (midBandL + midBandR) * 0.5f
                val sideMid = (midBandL - midBandR) * 0.5f
                stVocLp += vocHighAlpha * (centerMid - stVocLp)
                stVocHp += vocLowAlpha * (stVocLp - stVocHp)
                val vocalCore = stVocLp - stVocHp
                val drumPunchL = highL * 0.85f + bassL * 0.35f
                val drumPunchR = highR * 0.85f + bassR * 0.35f
                val melodyL = (midBandL - vocalCore * 0.82f) + sideMid * 0.45f
                val melodyR = (midBandR - vocalCore * 0.82f) - sideMid * 0.45f
                sL = bassL * sBas + vocalCore * sVoc + drumPunchL * sDrm + melodyL * sMel
                sR = bassR * sBas + vocalCore * sVoc + drumPunchR * sDrm + melodyR * sMel
            }

            // 3-Band EQ + Master EQ
            if (eqActive) {
                sL = highBiquadL.process(midBiquadL.process(lowBiquadL.process(sL)))
                sR = highBiquadR.process(midBiquadR.process(lowBiquadR.process(sR)))
            }

            // Club Sub-Bass Harmonic Boost
            if (subBoost > 0.02f) {
                subLpL += lpAlphaSub * (sL - subLpL)
                subLpR += lpAlphaSub * (sR - subLpR)
                sL += tanh((subLpL * 1.45).toDouble()).toFloat() * subBoost * 0.65f
                sR += tanh((subLpR * 1.45).toDouble()).toFloat() * subBoost * 0.65f
            }

            // 6 Sound Color FX
            if (colorActive) {
                when (cFxType) {
                    DjColorFxType.FILTER -> { sL = colorFilterL.process(sL); sR = colorFilterR.process(sR) }
                    DjColorFxType.DUB_ECHO -> {
                        sL = colorFilterL.process(sL); sR = colorFilterR.process(sR)
                        var rIdx = colorDelayIdx - colorDubDelay; if (rIdx < 0) rIdx += colorDelaySize
                        val dL = colorDelayL[rIdx]; val dR = colorDelayR[rIdx]
                        val fb = (0.30f + colorAmt * 0.48f).coerceAtMost(0.82f)
                        colorDelayL[colorDelayIdx] = (sL + dR * fb).coerceIn(-1.5f, 1.5f)
                        colorDelayR[colorDelayIdx] = (sR + dL * fb).coerceIn(-1.5f, 1.5f)
                        colorDelayIdx = (colorDelayIdx + 1) % colorDelaySize
                        sL += dL * colorAmt * 0.65f; sR += dR * colorAmt * 0.65f
                    }
                    DjColorFxType.NOISE -> {
                        val filtN = colorFilterL.process(nextNoise() * colorAmt * 0.38f)
                        sL = sL * (1f - colorAmt * 0.35f) + filtN; sR = sR * (1f - colorAmt * 0.35f) + filtN
                    }
                    DjColorFxType.CRUSH -> {
                        val stepC = 1 + (colorAmt * 18f).toInt()
                        val lvls = (28f - colorAmt * 23f).coerceAtLeast(4f)
                        if (colorCrushCnt <= 0) {
                            colorCrushL = (sL * lvls).roundToInt() / lvls; colorCrushR = (sR * lvls).roundToInt() / lvls; colorCrushCnt = stepC
                        } else colorCrushCnt--
                        sL = colorFilterL.process(sL * (1f - colorAmt * 0.85f) + colorCrushL * colorAmt * 0.85f)
                        sR = colorFilterR.process(sR * (1f - colorAmt * 0.85f) + colorCrushR * colorAmt * 0.85f)
                    }
                    DjColorFxType.SPACE -> {
                        sL = colorFilterL.process(sL); sR = colorFilterR.process(sR)
                        var r1 = colorDelayIdx - 2311; if (r1 < 0) r1 += colorDelaySize
                        var r2 = colorDelayIdx - 4729; if (r2 < 0) r2 += colorDelaySize
                        val spL = (colorDelayL[r1] + colorDelayR[r2]) * 0.5f
                        val spR = (colorDelayR[r1] + colorDelayL[r2]) * 0.5f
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
                        var rIdx = colorDelayIdx - mod; if (rIdx < 0) rIdx += colorDelaySize
                        val jL = colorDelayL[rIdx]; val jR = colorDelayR[rIdx]
                        colorDelayL[colorDelayIdx] = (sL + jL * 0.58f).coerceIn(-1.4f, 1.4f)
                        colorDelayR[colorDelayIdx] = (sR + jR * 0.58f).coerceIn(-1.4f, 1.4f)
                        colorDelayIdx = (colorDelayIdx + 1) % colorDelaySize
                        sL = sL * (1f - colorAmt * 0.4f) + jL * colorAmt * 0.78f
                        sR = sR * (1f - colorAmt * 0.4f) + jR * colorAmt * 0.78f
                    }
                }
            }

            // 16 Studio Beat FX
            when (activeFx) {
                DjFxType.NONE -> Unit
                DjFxType.ECHO, DjFxType.HPF_ECHO, DjFxType.LPF_ECHO -> {
                    var readIdx = delayWriteIdx - echoDelaySamples; if (readIdx < 0) readIdx += delaySize
                    var dL = delayBufL[readIdx]; var dR = delayBufR[readIdx]
                    if (activeFx == DjFxType.HPF_ECHO || activeFx == DjFxType.LPF_ECHO) {
                        dL = echoColorL.process(dL); dR = echoColorR.process(dR)
                    }
                    val inMult = if (freezeOn) 0f else 1f
                    delayBufL[delayWriteIdx] = (sL * inMult + dR * echoFeedback).coerceIn(-1.5f, 1.5f)
                    delayBufR[delayWriteIdx] = (sR * inMult + dL * echoFeedback).coerceIn(-1.5f, 1.5f)
                    delayWriteIdx = (delayWriteIdx + 1) % delaySize
                    sL = sL * dry + dL * wet; sR = sR * dry + dR * wet
                }
                DjFxType.TAPE_DELAY -> {
                    lfoPhase += (2.0 * PI * 1.8) / sr; if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val flutter = (sin(lfoPhase) * 28.0).toInt()
                    var readIdx = delayWriteIdx - (echoDelaySamples + flutter).coerceIn(400, delaySize - 2)
                    if (readIdx < 0) readIdx += delaySize
                    val dL = tanh((delayBufL[readIdx] * 1.25).toDouble()).toFloat()
                    val dR = tanh((delayBufR[readIdx] * 1.25).toDouble()).toFloat()
                    val inMult = if (freezeOn) 0f else 1f
                    delayBufL[delayWriteIdx] = (sL * inMult + dL * echoFeedback * 0.94f).coerceIn(-1.5f, 1.5f)
                    delayBufR[delayWriteIdx] = (sR * inMult + dR * echoFeedback * 0.94f).coerceIn(-1.5f, 1.5f)
                    delayWriteIdx = (delayWriteIdx + 1) % delaySize
                    sL = sL * dry + dL * wet; sR = sR * dry + dR * wet
                }
                DjFxType.FLANGER -> {
                    lfoPhase += (2.0 * PI * flangerRateHz) / sr; if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val mod = (0.5 + 0.5 * sin(lfoPhase)) * flangerDepthSamples + 10.0
                    var rIdx = delayWriteIdx - mod.toInt(); if (rIdx < 0) rIdx += delaySize
                    val dL = delayBufL[rIdx]; val dR = delayBufR[rIdx]
                    delayBufL[delayWriteIdx] = (sL + dL * 0.56f).coerceIn(-1.5f, 1.5f)
                    delayBufR[delayWriteIdx] = (sR + dR * 0.56f).coerceIn(-1.5f, 1.5f)
                    delayWriteIdx = (delayWriteIdx + 1) % delaySize
                    sL = sL * (1f - wet * 0.45f) + dL * wet * 0.78f
                    sR = sR * (1f - wet * 0.45f) + dR * wet * 0.78f
                }
                DjFxType.PHASER -> {
                    lfoPhase += (2.0 * PI * phaserRateHz) / sr; if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val sweep = (0.12 + 0.72 * (0.5 + 0.5 * sin(lfoPhase))).toFloat()
                    var pL = sL; var pR = sR
                    for (st in 0 until 4) {
                        val nL = -sweep * pL + apL[st]; apL[st] = pL + sweep * nL; pL = nL
                        val nR = -sweep * pR + apR[st]; apR[st] = pR + sweep * nR; pR = nR
                    }
                    sL = sL * (1f - wet * 0.40f) + pL * wet * (0.65f + py * 0.35f)
                    sR = sR * (1f - wet * 0.40f) + pR * wet * (0.65f + py * 0.35f)
                }
                DjFxType.REVERB -> {
                    var revL = 0f; var revR = 0f; val inMult = if (freezeOn) 0f else 1f
                    for (c in 0 until 4) {
                        val bL = combBufsL[c]; val iL = combIdxL[c]; val oL = bL[iL]
                        combDampL[c] = oL * (1f - reverbDamp) + combDampL[c] * reverbDamp
                        bL[iL] = (sL * inMult + combDampL[c] * reverbFb).coerceIn(-1.5f, 1.5f)
                        combIdxL[c] = (iL + 1) % bL.size; revL += oL

                        val bR = combBufsR[c]; val iR = combIdxR[c]; val oR = bR[iR]
                        combDampR[c] = oR * (1f - reverbDamp) + combDampR[c] * reverbDamp
                        bR[iR] = (sR * inMult + combDampR[c] * reverbFb).coerceIn(-1.5f, 1.5f)
                        combIdxR[c] = (iR + 1) % bR.size; revR += oR
                    }
                    sL = sL * dry + revL * 0.27f * wet; sR = sR * dry + revR * 0.27f * wet
                }
                DjFxType.BITCRUSH -> {
                    if (crushCounter <= 0) {
                        crushHoldL = (sL * crushLevels).roundToInt() / crushLevels
                        crushHoldR = (sR * crushLevels).roundToInt() / crushLevels
                        crushCounter = crushStep
                    } else crushCounter--
                    sL = sL * (1f - wet) + crushHoldL * wet; sR = sR * (1f - wet) + crushHoldR * wet
                }
                DjFxType.GATER -> {
                    gaterPhase += gateFreqHz / sr; if (gaterPhase >= 1.0) gaterPhase -= 1.0
                    val gateOpen = if (gaterPhase < gateDuty) 1f else (1f - wet * 0.96f)
                    sL *= gateOpen; sR *= gateOpen
                }
                DjFxType.SPIRAL, DjFxType.PITCH_ECHO -> {
                    spiralReadPhase += spiralPitchRatio
                    if (spiralReadPhase >= echoDelaySamples) spiralReadPhase -= echoDelaySamples
                    var rIdx = delayWriteIdx - spiralReadPhase.toInt(); if (rIdx < 0) rIdx += delaySize
                    val dL = delayBufL[rIdx]; val dR = delayBufR[rIdx]
                    val inMult = if (freezeOn) 0f else 1f
                    delayBufL[delayWriteIdx] = (sL * inMult + dR * echoFeedback).coerceIn(-1.5f, 1.5f)
                    delayBufR[delayWriteIdx] = (sR * inMult + dL * echoFeedback).coerceIn(-1.5f, 1.5f)
                    delayWriteIdx = (delayWriteIdx + 1) % delaySize
                    sL = sL * dry + dL * wet; sR = sR * dry + dR * wet
                }
                DjFxType.AUTOPAN -> {
                    lfoPhase += (2.0 * PI * panFreqHz) / sr; if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val pan = (0.5 + 0.5 * sin(lfoPhase)).toFloat()
                    sL *= 1f - wet * (1f - pan) * (0.5f + py * 0.5f)
                    sR *= 1f - wet * pan * (0.5f + py * 0.5f)
                }
                DjFxType.TREMOLO -> {
                    lfoPhase += (2.0 * PI * tremFreqHz) / sr; if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    val mod = 1f - wet * (0.4f + py * 0.55f) * (0.5f + 0.5f * sin(lfoPhase).toFloat())
                    sL *= mod; sR *= mod
                }
                DjFxType.ROLL_FILTER -> {
                    lfoPhase += (2.0 * PI * wahFreqHz) / sr; if (lfoPhase > 2.0 * PI) lfoPhase -= 2.0 * PI
                    if (wahUpdateCounter <= 0) {
                        val sweep = 0.5 + 0.5 * sin(lfoPhase)
                        val f = (240.0 * (4600.0 / 240.0).pow(sweep)).toFloat().coerceIn(200f, sr * 0.4f)
                        autoWahL.setPeaking(sr, f, 2.2f + py * 2.5f, 11f * wet); autoWahR.copyCoeffsFrom(autoWahL)
                        wahUpdateCounter = 64
                    } else wahUpdateCounter--
                    sL = autoWahL.process(sL); sR = autoWahR.process(sR)
                }
                DjFxType.RING_MOD -> {
                    ringPhase += (2.0 * PI * ringFreqHz) / sr; if (ringPhase > 2.0 * PI) ringPhase -= 2.0 * PI
                    val carrier = sin(ringPhase).toFloat()
                    sL = sL * (1f - wet) + (sL * carrier) * wet * (1f + py * 0.4f)
                    sR = sR * (1f - wet) + (sR * carrier) * wet * (1f + py * 0.4f)
                }
                DjFxType.VINYL_WARM -> {
                    val drive = 1.0f + wet * (1.2f + py * 1.4f)
                    val crackle = if (abs(nextNoise()) > 0.9965f) nextNoise() * 0.14f * wet else 0f
                    sL = tanh((sL * drive).toDouble()).toFloat() + crackle
                    sR = tanh((sR * drive).toDouble()).toFloat() + crackle
                }
                DjFxType.CHORUS -> {
                    chorusPhase += (2.0 * PI * (0.4 + px * 2.6)) / sr
                    if (chorusPhase > 2.0 * PI) chorusPhase -= 2.0 * PI
                    val modL = (180.0 + (0.5 + 0.5 * sin(chorusPhase)) * (120.0 + py * 240.0)).toInt()
                    val modR = (180.0 + (0.5 + 0.5 * cos(chorusPhase)) * (120.0 + py * 240.0)).toInt()
                    var rL = delayWriteIdx - modL; if (rL < 0) rL += delaySize
                    var rR = delayWriteIdx - modR; if (rR < 0) rR += delaySize
                    val cL = delayBufL[rL]; val cR = delayBufR[rR]
                    delayBufL[delayWriteIdx] = sL; delayBufR[delayWriteIdx] = sR
                    delayWriteIdx = (delayWriteIdx + 1) % delaySize
                    sL = sL * (1f - wet * 0.42f) + cL * wet * 0.78f
                    sR = sR * (1f - wet * 0.42f) + cR * wet * 0.78f
                }
                DjFxType.OVERDRIVE -> {
                    val drive = 1.0f + wet * (2.6f + py * 5.2f)
                    val asym = 0.08f * px
                    sL = sL * (1f - wet * 0.5f) + (tanh(((sL + asym) * drive).toDouble()).toFloat() - asym * 0.5f) * (wet * 0.75f + 0.25f)
                    sR = sR * (1f - wet * 0.5f) + (tanh(((sR + asym) * drive).toDouble()).toFloat() - asym * 0.5f) * (wet * 0.75f + 0.25f)
                }
                DjFxType.NOISE_GATE -> {
                    gaterPhase += ((bpmNow / 60.0) * (4.0 + floor(px * 4.0) * 2.0)) / sr
                    if (gaterPhase >= 1.0) gaterPhase -= 1.0
                    val stepOpen = if (gaterPhase < (0.28 + py * 0.35)) 1f else (1f - wet * 0.98f)
                    sL *= stepOpen; sR *= stepOpen
                }
                DjFxType.LOW_CUT_SWEEP -> {
                    sweepPhase += ((bpmNow / 60.0) / (4.0 + px * 12.0)) / sr
                    if (sweepPhase >= 1.0) sweepPhase -= 1.0
                    val alphaSw = (0.04f + sweepPhase.toFloat() * sweepPhase.toFloat() * 0.58f).coerceIn(0.02f, 0.75f)
                    fxIsoLpL += alphaSw * (sL - fxIsoLpL)
                    fxIsoLpR += alphaSw * (sR - fxIsoLpR)
                    sL = sL * (1f - wet) + (sL - fxIsoLpL) * wet * (1f + py * 0.35f)
                    sR = sR * (1f - wet) + (sR - fxIsoLpR) * wet * (1f + py * 0.35f)
                }
            }

            // 3-Band FX Frequency Isolator Blend (keep bypassed bands crisp & dry!)
            if (activeFx != DjFxType.NONE && (!fxBandLow || !fxBandMid || !fxBandHigh)) {
                val origL = vinylCaptureScratch[(capPos - 1).coerceAtLeast(0)]
                fxIsoLpL += lpAlphaBass * (sL - fxIsoLpL)
                fxIsoLpR += lpAlphaBass * (sR - fxIsoLpR)
                fxIsoHpL += hpAlphaHigh * (sL - fxIsoHpL)
                fxIsoHpR += hpAlphaHigh * (sR - fxIsoHpR)
                val fxL = (if (fxBandLow) fxIsoLpL else origL * 0.45f) +
                    (if (fxBandMid) (fxIsoHpL - fxIsoLpL) else origL * 0.35f) +
                    (if (fxBandHigh) (sL - fxIsoHpL) else origL * 0.20f)
                val fxR = (if (fxBandLow) fxIsoLpR else origL * 0.45f) +
                    (if (fxBandMid) (fxIsoHpR - fxIsoLpR) else origL * 0.35f) +
                    (if (fxBandHigh) (sR - fxIsoHpR) else origL * 0.20f)
                sL = fxL; sR = fxR
            }

            // Secondary Chained Beat FX Slot (FX2 — run 2 FX simultaneously!)
            if (fx2Enabled && fx2Type != DjFxType.NONE) {
                val w2 = fx2WetDry.coerceIn(0f, 1f)
                when (fx2Type) {
                    DjFxType.ECHO, DjFxType.HPF_ECHO, DjFxType.LPF_ECHO, DjFxType.TAPE_DELAY, DjFxType.SPIRAL, DjFxType.PITCH_ECHO -> {
                        val d2 = ((beatSec * 0.5) * sr).toInt().coerceIn(800, fx2DelaySize - 2)
                        var r2 = fx2DelayIdx - d2; if (r2 < 0) r2 += fx2DelaySize
                        val eL = fx2DelayL[r2]; val eR = fx2DelayR[r2]
                        fx2DelayL[fx2DelayIdx] = (sL + eR * 0.55f).coerceIn(-1.4f, 1.4f)
                        fx2DelayR[fx2DelayIdx] = (sR + eL * 0.55f).coerceIn(-1.4f, 1.4f)
                        fx2DelayIdx = (fx2DelayIdx + 1) % fx2DelaySize
                        sL = sL * (1f - w2 * 0.45f) + eL * w2
                        sR = sR * (1f - w2 * 0.45f) + eR * w2
                    }
                    DjFxType.REVERB -> {
                        var r1 = fx2DelayIdx - 1789; if (r1 < 0) r1 += fx2DelaySize
                        var r2 = fx2DelayIdx - 3499; if (r2 < 0) r2 += fx2DelaySize
                        val rvL = (fx2DelayL[r1] + fx2DelayR[r2]) * 0.5f
                        val rvR = (fx2DelayR[r1] + fx2DelayL[r2]) * 0.5f
                        fx2DelayL[fx2DelayIdx] = (sL + rvL * 0.64f).coerceIn(-1.4f, 1.4f)
                        fx2DelayR[fx2DelayIdx] = (sR + rvR * 0.64f).coerceIn(-1.4f, 1.4f)
                        fx2DelayIdx = (fx2DelayIdx + 1) % fx2DelaySize
                        sL = sL * (1f - w2 * 0.35f) + rvL * w2 * 0.8f
                        sR = sR * (1f - w2 * 0.35f) + rvR * w2 * 0.8f
                    }
                    DjFxType.OVERDRIVE, DjFxType.VINYL_WARM -> {
                        val d = 1f + w2 * 3.0f
                        sL = tanh((sL * d).toDouble()).toFloat(); sR = tanh((sR * d).toDouble()).toFloat()
                    }
                    DjFxType.GATER, DjFxType.NOISE_GATE -> {
                        gaterPhase += ((bpmNow / 60.0) * 4.0) / sr; if (gaterPhase >= 1.0) gaterPhase -= 1.0
                        val g2 = if (gaterPhase < 0.45) 1f else (1f - w2 * 0.92f)
                        sL *= g2; sR *= g2
                    }
                    else -> {
                        // Subtle stereo shimmer/chorus fallback for any other FX2 choice
                        var r2 = fx2DelayIdx - 420; if (r2 < 0) r2 += fx2DelaySize
                        val cL = fx2DelayL[r2]; val cR = fx2DelayR[r2]
                        fx2DelayL[fx2DelayIdx] = sL; fx2DelayR[fx2DelayIdx] = sR
                        fx2DelayIdx = (fx2DelayIdx + 1) % fx2DelaySize
                        sL = sL * (1f - w2 * 0.3f) + cR * w2 * 0.65f
                        sR = sR * (1f - w2 * 0.3f) + cL * w2 * 0.65f
                    }
                }
            }

            // Master Clarity Exciter (Harmonic High-End Air Sparkle)
            val clr = masterClarity.coerceIn(0f, 1f)
            if (clr > 0.02f) {
                clarityLpL += hpAlphaHigh * (sL - clarityLpL)
                clarityLpR += hpAlphaHigh * (sR - clarityLpR)
                val hiL = sL - clarityLpL; val hiR = sR - clarityLpR
                sL += tanh((hiL * 2.2).toDouble()).toFloat() * clr * 0.38f
                sR += tanh((hiR * 2.2).toDouble()).toFloat() * clr * 0.38f
            }

            // Punchy Club Bus Compressor
            if (clubCompressorEnabled) {
                val lvl = max(abs(sL), abs(sR))
                compEnv += (if (lvl > compEnv) 0.015f else 0.0008f) * (lvl - compEnv)
                val compGain = if (compEnv > 0.45f) (0.45f + (compEnv - 0.45f) * 0.35f) / compEnv else 1.08f
                sL *= compGain; sR *= compGain
            }

            // Smooth MC Talkover Ducking (-12dB)
            val duckTarget = if (talkoverDuck) 0.25f else 1.0f
            duckGainSmooth += (duckTarget - duckGainSmooth) * 0.0025f
            if (duckGainSmooth < 0.998f) { sL *= duckGainSmooth; sR *= duckGainSmooth }

            if (cutNow) { sL = 0f; sR = 0f }

            // Metering
            val monoNow = (sL + sR) * 0.5f
            meterLp += lpAlphaBass * (monoNow - meterLp)
            meterHp += hpAlphaHigh * (monoNow - meterHp)
            sumLow += abs(meterLp); sumHigh += abs(monoNow - meterHp); sumMid += abs(meterHp - meterLp)

            // Master Mix + Mid-Side Stereo Width + Limiter
            var masterL = sL * mixGain
            var masterR = sR * mixGain
            if (abs(width - 1f) > 0.02f) {
                val midS = (masterL + masterR) * 0.5f
                val sideS = (masterL - masterR) * 0.5f * width
                masterL = midS + sideS
                masterR = midS - sideS
            }
            if (limOn) { masterL = softLimit(masterL); masterR = softLimit(masterR) }

            val aL = abs(masterL); val aR = abs(masterR)
            if (aL > maxL) maxL = aL; if (aR > maxR) maxR = aR

            val needMixShorts = recordingNow || looperFeedSink != null
            if (needMixShorts) {
                if (recScratch.size < frameCount * 2) recScratch = ShortArray(frameCount * 2)
                recScratch[recPos++] = (masterL.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                recScratch[recPos++] = (masterR.coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }

            val outL: Float; val outR: Float
            if (splitCue) {
                val cueBlend = headphoneCueMix.coerceIn(0f, 1f)
                val cueMono = ((sL + sR) * 0.5f) * pflGain * (1f - cueBlend * 0.65f)
                val masterMono = (masterL + masterR) * 0.5f
                outL = if (limOn) softLimit(cueMono + masterMono * cueBlend * 0.45f) else (cueMono + masterMono * cueBlend * 0.45f)
                outR = if (limOn) softLimit(masterMono) else masterMono
            } else {
                outL = masterL; outR = masterR
            }

            outBuf.putShort((outL.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
            if (channels == 2) outBuf.putShort((outR.coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        }

        peakL = max(maxL, peakL * 0.84f).coerceIn(0f, 1.2f)
        peakR = max(maxR, peakR * 0.84f).coerceIn(0f, 1.2f)
        val invN = 1f / frameCount.toFloat()
        bandLowEnergy = ((sumLow * invN) * 3.8f).coerceIn(0f, 1f)
        bandMidEnergy = ((sumMid * invN) * 3.8f).coerceIn(0f, 1f)
        bandHighEnergy = ((sumHigh * invN) * 4.5f).coerceIn(0f, 1f)

        if (scratchSink != null && capPos > 0) scratchSink.pushLiveMonoSamples(vinylCaptureScratch, capPos, sampleRate)
        if (recPos > 0) {
            if (recordingNow) recorderSink.pushDeckFrames(deckId, recScratch, recPos, sampleRate)
            looperFeedSink?.invoke(recScratch, recPos, sampleRate)
        }
        outBuf.flip()
    }

    private fun softLimit(x: Float): Float =
        if (abs(x) <= 0.88f) x else (tanh(x.toDouble() * 1.12) / tanh(1.12)).toFloat()

    private class BiquadFilter {
        var b0 = 1f; var b1 = 0f; var b2 = 0f; var a1 = 0f; var a2 = 0f
        private var z1 = 0f; private var z2 = 0f
        fun reset() { z1 = 0f; z2 = 0f }
        fun copyCoeffsFrom(o: BiquadFilter) { b0 = o.b0; b1 = o.b1; b2 = o.b2; a1 = o.a1; a2 = o.a2 }
        fun process(x: Float): Float {
            val y = b0 * x + z1; z1 = b1 * x - a1 * y + z2; z2 = b2 * x - a2 * y
            return if (y.isFinite()) y else 0f
        }
        fun setLowPass(sr: Float, freq: Float, q: Float) {
            val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0); val a = s / (2.0 * q); val a0 = 1.0 + a
            b0 = (((1.0 - c) / 2.0) / a0).toFloat(); b1 = ((1.0 - c) / a0).toFloat(); b2 = b0
            a1 = ((-2.0 * c) / a0).toFloat(); a2 = ((1.0 - a) / a0).toFloat()
        }
        fun setHighPass(sr: Float, freq: Float, q: Float) {
            val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0); val a = s / (2.0 * q); val a0 = 1.0 + a
            b0 = (((1.0 + c) / 2.0) / a0).toFloat(); b1 = (-(1.0 + c) / a0).toFloat(); b2 = b0
            a1 = ((-2.0 * c) / a0).toFloat(); a2 = ((1.0 - a) / a0).toFloat()
        }
        fun setPeaking(sr: Float, freq: Float, q: Float, gainDb: Float) {
            val g = 10.0.pow(gainDb / 40.0); val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0)
            val a = s / (2.0 * q); val a0 = 1.0 + a / g
            b0 = ((1.0 + a * g) / a0).toFloat(); b1 = ((-2.0 * c) / a0).toFloat(); b2 = ((1.0 - a * g) / a0).toFloat()
            a1 = ((-2.0 * c) / a0).toFloat(); a2 = ((1.0 - a / g) / a0).toFloat()
        }
        fun setLowShelf(sr: Float, freq: Float, gainDb: Float) {
            val g = 10.0.pow(gainDb / 40.0); val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0)
            val a = s / 2.0 * sqrt(2.0); val t = 2.0 * sqrt(g) * a; val a0 = (g + 1.0) + (g - 1.0) * c + t
            b0 = ((g * ((g + 1.0) - (g - 1.0) * c + t)) / a0).toFloat()
            b1 = ((2.0 * g * ((g - 1.0) - (g + 1.0) * c)) / a0).toFloat()
            b2 = ((g * ((g + 1.0) - (g - 1.0) * c - t)) / a0).toFloat()
            a1 = ((-2.0 * ((g - 1.0) + (g + 1.0) * c)) / a0).toFloat()
            a2 = (((g + 1.0) + (g - 1.0) * c - t) / a0).toFloat()
        }
        fun setHighShelf(sr: Float, freq: Float, gainDb: Float) {
            val g = 10.0.pow(gainDb / 40.0); val w0 = 2.0 * PI * (freq / sr); val c = cos(w0); val s = sin(w0)
            val a = s / 2.0 * sqrt(2.0); val t = 2.0 * sqrt(g) * a; val a0 = (g + 1.0) - (g - 1.0) * c + t
            b0 = ((g * ((g + 1.0) + (g - 1.0) * c + t)) / a0).toFloat()
            b1 = ((-2.0 * g * ((g - 1.0) + (g + 1.0) * c)) / a0).toFloat()
            b2 = ((g * ((g + 1.0) + (g - 1.0) * c - t)) / a0).toFloat()
            a1 = ((2.0 * ((g - 1.0) - (g + 1.0) * c)) / a0).toFloat()
            a2 = (((g + 1.0) - (g - 1.0) * c - t) / a0).toFloat()
        }
    }
}

// =========================================================================
// 4. מקליט מיקס לייב אמיתי ל-WAV סטריאו
// =========================================================================

class ProDjMasterRecorder(private val context: Context) {
    @Volatile var isRecording: Boolean = false
        private set

    private val ringCap = 131072
    private val ringA = ShortArray(ringCap); private val ringB = ShortArray(ringCap)
    private var rHeadA = 0; private var rTailA = 0; private var rHeadB = 0; private var rTailB = 0
    private val lockA = Any(); private val lockB = Any()
    private var recJob: Job? = null; private var tempFile: File? = null; private var outStream: FileOutputStream? = null
    private var dataBytesWritten = 0L; private var startTimeMs = 0L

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
                    ring[head] = stereoShorts[i]; head = (head + 1) % ringCap
                    if (head == tail) tail = (tail + 2) % ringCap
                }
            } else {
                val framesIn = count / 2
                val framesOut = ((framesIn.toLong() * 44100L) / srcSampleRate.coerceAtLeast(8000)).toInt().coerceAtLeast(1)
                val step = framesIn.toDouble() / framesOut.toDouble()
                for (o in 0 until framesOut) {
                    val sIdx = (o * step).toInt().coerceIn(0, framesIn - 1) * 2
                    ring[head] = stereoShorts[sIdx]; head = (head + 1) % ringCap; if (head == tail) tail = (tail + 2) % ringCap
                    ring[head] = stereoShorts[sIdx + 1]; head = (head + 1) % ringCap; if (head == tail) tail = (tail + 2) % ringCap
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
        tempFile = file; outStream = fos; dataBytesWritten = 0L; startTimeMs = System.currentTimeMillis(); isRecording = true

        recJob = scope.launch(Dispatchers.IO) {
            val chunkShorts = 2048
            val bufA = ShortArray(chunkShorts); val bufB = ShortArray(chunkShorts)
            val mixBytes = ByteArray(chunkShorts * 2)
            while (isActive && isRecording) {
                val nA = drain(DjDeckId.A, bufA, chunkShorts); val nB = drain(DjDeckId.B, bufB, chunkShorts)
                val n = max(nA, nB)
                if (n > 0) {
                    var bPos = 0
                    for (i in 0 until n) {
                        val a = if (i < nA) bufA[i].toFloat() / 32768f else 0f
                        val b = if (i < nB) bufB[i].toFloat() / 32768f else 0f
                        val s = (tanh((a + b).toDouble()).toFloat().coerceIn(-1f, 1f) * 32767f).toInt()
                        mixBytes[bPos++] = (s and 0xFF).toByte(); mixBytes[bPos++] = ((s ushr 8) and 0xFF).toByte()
                    }
                    runCatching { outStream?.write(mixBytes, 0, n * 2); dataBytesWritten += (n * 2) }
                } else delay(20L)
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
            while (tail != head && read < maxCount) { target[read++] = ring[tail]; tail = (tail + 1) % ringCap }
            if (deckId == DjDeckId.A) rTailA = tail else rTailB = tail
            return read
        }
    }

    suspend fun stopAndSave(): String? = withContext(Dispatchers.IO) {
        if (!isRecording) return@withContext null
        isRecording = false; recJob?.cancel(); recJob = null
        runCatching { outStream?.flush(); outStream?.close() }; outStream = null
        val f = tempFile ?: return@withContext null; tempFile = null
        if (!f.exists() || dataBytesWritten < 4096L) { f.delete(); return@withContext null }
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
                    put(MediaStore.Audio.Media.IS_MUSIC, 1); put(MediaStore.Audio.Media.IS_PENDING, 1)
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
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII)); putInt((36L + dataSize).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII)); put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16); putShort(1); putShort(channels.toShort()); putInt(sampleRate)
            putInt(byteRate); putShort(blockAlign.toShort()); putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII)); putInt(dataSize.toInt())
        }.array()
    }
}

// =========================================================================
// 5. מנוע סאמפלר DJ מקצועי (16 פדים + טעינת קבצי MP3/WAV מותאמים מאתר האפקטים!)
// =========================================================================

enum class DjSamplerPad(val titleHe: String, val titleEn: String, val colorHex: Long, val bank: Int) {
    AIR_HORN("צופר מועדון", "AIR HORN", 0xFFFF3B30, 0),
    LASER_ZAP("לייזר", "LASER ZAP", 0xFF00E5FF, 0),
    SUB_DROP("סאב דרופ", "808 DROP", 0xFF8B5CF6, 0),
    RISER("רייזר", "RISER", 0xFFF59E0B, 0),
    CRASH("מצילה", "CRASH", 0xFF10B981, 0),
    KICK_808("קיק 808", "KICK 808", 0xFFEC4899, 0),
    CLAP("קלאפ", "CLAP", 0xFF3B82F6, 0),
    SCRATCH("סקראץ'", "SCRATCH", 0xFFEAB308, 0),
    HIHAT_CLOSED("הייהאט", "HI-HAT", 0xFF14B8A6, 1),
    SNARE_SNAP("סנר חד", "SNARE", 0xFFF97316, 1),
    SIREN_CLUB("סירנה", "SIREN", 0xFFEF4444, 1),
    REWIND_ZIP("ריוויינד", "REWIND", 0xFFA855F7, 1),
    COWBELL_PHONK("קאובל פונק", "COWBELL", 0xFFFACC15, 1),
    TOM_PERC("טום", "TOM", 0xFF06B6D4, 1),
    CHORD_STAB("אקורד האוס", "HOUSE STAB", 0xFF22C55E, 1),
    IMPACT_BOOM("בום קולנועי", "IMPACT", 0xFFEC4899, 1)
}

class ProDjSamplerEngine(private val context: Context, private val scope: CoroutineScope) {

    @Volatile var volume: Float = 0.85f
    private val synthCache = mutableMapOf<DjSamplerPad, ShortArray>()
    private val customFiles = mutableMapOf<DjSamplerPad, Pair<File, String>>()
    private val customPcmCache = mutableMapOf<DjSamplerPad, Pair<ShortArray, Int>>() // pcm + sampleRate
    private val sr = 44100

    fun assignCustomFileToPad(pad: DjSamplerPad, file: File, label: String) {
        synchronized(customFiles) {
            customFiles[pad] = file to label
            customPcmCache.remove(pad)
        }
        // Pre-decode in background for 0ms instant trigger!
        scope.launch(Dispatchers.IO) {
            decodeAudioFileToMonoPcm(file)?.let { decoded ->
                synchronized(customFiles) { customPcmCache[pad] = decoded }
            }
        }
    }

    fun clearCustomPad(pad: DjSamplerPad) {
        synchronized(customFiles) {
            customFiles.remove(pad)
            customPcmCache.remove(pad)
        }
    }

    fun triggerMetronomeTick(accentedBeat1: Boolean) {
        scope.launch(Dispatchers.IO) {
            val n = (sr * 0.045).toInt()
            val f = if (accentedBeat1) 1420.0 else 920.0
            val pcm = ShortArray(n) { i ->
                val t = i.toDouble() / sr
                (sin(2.0 * PI * f * t) * exp(-t * 95.0) * 0.78 * 32767.0).toInt().toShort()
            }
            playPcmOneShot(pcm, sr, (volume * 0.8f).coerceIn(0.1f, 1.0f))
        }
    }

    fun triggerPad(pad: DjSamplerPad, gainScale: Float = 1.0f, semitoneShift: Int = 0) {
        scope.launch(Dispatchers.IO) {
            val customPair = synchronized(customFiles) { customFiles[pad] }
            if (customPair != null && customPair.first.exists()) {
                val cached = synchronized(customFiles) { customPcmCache[pad] }
                    ?: decodeAudioFileToMonoPcm(customPair.first)?.also { dec ->
                        synchronized(customFiles) { customPcmCache[pad] = dec }
                    }
                if (cached != null && cached.first.isNotEmpty()) {
                    playPcmOneShot(cached.first, cached.second, (volume * gainScale).coerceIn(0.05f, 1.0f), semitoneShift)
                    return@launch
                }
            }
            val pcm = synchronized(synthCache) {
                synthCache.getOrPut(pad) { synthesizePad(pad) }
            }
            playPcmOneShot(pcm, sr, (volume * gainScale).coerceIn(0.05f, 1.0f), semitoneShift)
        }
    }

    fun playRawPcmHit(pcm: ShortArray, sampleRateHz: Int, gain: Float, semitoneShift: Int = 0) {
        scope.launch(Dispatchers.IO) {
            playPcmOneShot(pcm, sampleRateHz, (volume * gain).coerceIn(0.05f, 1.0f), semitoneShift)
        }
    }

    fun decodeAudioFileToMonoPcm(file: File): Pair<ShortArray, Int>? {
        return runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                var trackIdx = -1; var fmt: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                        trackIdx = i; fmt = f; break
                    }
                }
                if (trackIdx < 0 || fmt == null) return@runCatching null
                extractor.selectTrack(trackIdx)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                val outSr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 48000)
                val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                val maxSamples = outSr * 9 // up to 9 seconds instant zero-latency PCM pad!
                val collected = ArrayList<Short>(outSr * 2)

                val codec = MediaCodec.createDecoderByType(mime)
                try {
                    codec.configure(fmt, null, null, 0)
                    codec.start()
                    val info = MediaCodec.BufferInfo()
                    var sawIn = false; var sawOut = false
                    while (!sawOut && collected.size < maxSamples) {
                        if (!sawIn) {
                            val inIdx = codec.dequeueInputBuffer(8_000L)
                            if (inIdx >= 0) {
                                val buf = codec.getInputBuffer(inIdx)
                                val sz = if (buf != null) extractor.readSampleData(buf, 0) else -1
                                if (sz < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); sawIn = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0); extractor.advance()
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 8_000L)
                        if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset); outBuf.limit(info.offset + info.size)
                                val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val n = sb.remaining()
                                var p = 0
                                while (p < n && collected.size < maxSamples) {
                                    val s = if (ch == 2 && p + 1 < n) {
                                        ((sb.get(p).toInt() + sb.get(p + 1).toInt()) / 2).toShort()
                                    } else sb.get(p)
                                    collected.add(s)
                                    p += ch
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOut = true
                        } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && sawIn) break
                    }
                } finally {
                    runCatching { codec.stop(); codec.release() }
                }
                if (collected.size < 200) null else collected.toShortArray() to outSr
            } finally {
                runCatching { extractor.release() }
            }
        }.getOrNull()
    }

    private fun playPcmOneShot(pcm: ShortArray, sampleRateHz: Int, gain: Float, semitoneShift: Int = 0) {
        runCatching {
            val pitchRatio = if (semitoneShift == 0) 1.0 else 2.0.pow(semitoneShift.coerceIn(-12, 12) / 12.0)
            val effectiveSr = (sampleRateHz * pitchRatio).toInt().coerceIn(8000, 96000)
            val byteLen = pcm.size * 2
            val minBuf = AudioTrack.getMinBufferSize(effectiveSr, AndroidAudioFormat.CHANNEL_OUT_MONO, AndroidAudioFormat.ENCODING_PCM_16BIT)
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
                        .setSampleRate(effectiveSr)
                        .setChannelMask(AndroidAudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(max(byteLen, minBuf))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(pcm, 0, pcm.size)
            track.setVolume(gain)
            track.play()
            Thread.sleep((pcm.size * 1000L / effectiveSr) + 90L)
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
                    val t = i.toDouble() / sr; ph += 2.0 * PI * (2600.0 * exp(-t * 9.5) + 110.0) / sr
                    (tanh(sin(ph) * 1.8) * exp(-t * 5.2) * 0.85 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.SUB_DROP -> {
                val n = (sr * 1.25).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; ph += 2.0 * PI * (128.0 * exp(-t * 3.1) + 33.0) / sr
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
                    val t = i.toDouble() / sr; val w = rng.nextDouble() * 2.0 - 1.0; val hp = w - prev * 0.72; prev = w
                    val ring = sin(2.0 * PI * 3240.0 * t) * 0.25 + sin(2.0 * PI * 5420.0 * t) * 0.20
                    ((hp * 0.75 + ring) * exp(-t * 3.3) * 0.78 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.KICK_808 -> {
                val n = (sr * 0.32).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; ph += 2.0 * PI * (165.0 * exp(-t * 30.0) + 48.0) / sr
                    val click = if (t < 0.007) (rng.nextDouble() * 2.0 - 1.0) * (1.0 - t / 0.007) * 0.45 else 0.0
                    (tanh((sin(ph) + click) * 1.75) * exp(-t * 8.5) * 0.95 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.CLAP -> {
                val n = (sr * 0.26).toInt(); var bp = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr
                    val burst = when {
                        t < 0.011 -> 1.0; t in 0.015..0.026 -> 0.92; t in 0.030..0.042 -> 0.84
                        else -> exp(-(t - 0.042).coerceAtLeast(0.0) * 18.0) * 0.78
                    }
                    val noise = rng.nextDouble() * 2.0 - 1.0; bp = bp * 0.65 + noise * 0.35
                    ((noise - bp * 0.5) * burst * 0.88 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.SCRATCH -> {
                val n = (sr * 0.45).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; ph += 2.0 * PI * (420.0 + abs(sin(2.0 * PI * 4.5 * t)) * 1350.0) / sr
                    val env = min(1.0, t / 0.01) * (1.0 - (t / 0.45).pow(2.0))
                    val gritty = sin(ph) + 0.45 * sin(2.0 * ph) + 0.25 * sin(3.0 * ph)
                    (tanh(gritty * 1.1) * env * 0.82 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.HIHAT_CLOSED -> {
                val n = (sr * 0.11).toInt(); var prev = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; val w = rng.nextDouble() * 2.0 - 1.0; val hp = w - prev * 0.85; prev = w
                    (hp * exp(-t * 42.0) * 0.72 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.SNARE_SNAP -> {
                val n = (sr * 0.22).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; ph += 2.0 * PI * (210.0 * exp(-t * 18.0) + 150.0) / sr
                    val tone = sin(ph) * exp(-t * 22.0) * 0.65
                    val noise = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 15.0) * 0.75
                    (tanh((tone + noise) * 1.4) * 0.88 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.SIREN_CLUB -> {
                val n = (sr * 1.10).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; ph += 2.0 * PI * (680.0 + 420.0 * sin(2.0 * PI * 3.2 * t)) / sr
                    val env = min(1.0, t / 0.02) * if (t > 0.90) max(0.0, (1.10 - t) / 0.20) else 1.0
                    (tanh(sin(ph) * 1.45) * env * 0.78 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.REWIND_ZIP -> {
                val n = (sr * 0.55).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; ph += 2.0 * PI * (190.0 + (t / 0.55).pow(2.2) * 3200.0) / sr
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
                    val t = i.toDouble() / sr; ph += 2.0 * PI * (240.0 * exp(-t * 14.0) + 92.0) / sr
                    (tanh(sin(ph) * 1.35) * exp(-t * 11.0) * 0.88 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.CHORD_STAB -> {
                val n = (sr * 0.55).toInt(); val freqs = doubleArrayOf(261.63, 311.13, 392.00, 466.16, 587.33)
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; var sum = 0.0
                    for (f in freqs) sum += sin(2.0 * PI * f * t) + 0.3 * sin(4.0 * PI * f * t)
                    (tanh(sum * 0.32) * min(1.0, t / 0.008) * exp(-t * 5.8) * 0.88 * 32767.0).toInt().toShort()
                }
            }
            DjSamplerPad.IMPACT_BOOM -> {
                val n = (sr * 1.40).toInt(); var ph = 0.0
                ShortArray(n) { i ->
                    val t = i.toDouble() / sr; ph += 2.0 * PI * (95.0 * exp(-t * 3.5) + 32.0) / sr
                    val rumble = sin(ph) * exp(-t * 1.6)
                    val blast = (rng.nextDouble() * 2.0 - 1.0) * exp(-t * 4.5) * 0.55
                    (tanh((rumble + blast) * 1.5) * 0.94 * 32767.0).toInt().toShort()
                }
            }
        }
    }
}

// =========================================================================
// 5B. יוצר מקצבים מקצועי 6 שכבות x 16 צעדים (עם צלילים אונליין לכל שכבה + Pitch + Swing + 4 בנקים!)
// =========================================================================

enum class DjDrumPreset(val labelHe: String, val labelEn: String) {
    HOUSE("האוס 4/4", "House 4/4"),
    HIPHOP("היפ-הופ", "Hip-Hop"),
    TECH("טכנו/טק", "Tech Groove"),
    REGGAETON("רגאטון", "Reggaeton"),
    DNB("דראם אנד בייס", "DnB"),
    TRAP("טראפ 808", "Trap 808"),
    AFROBEAT("אפרוביט", "Afrobeat"),
    DRILL("דריל", "UK Drill"),
    PSYTRANCE("פסיטראנס", "Psytrance"),
    CLEAR("נקה", "Clear")
}

data class DjDrumLaneInfo(
    val index: Int,
    val defaultNameHe: String,
    val defaultNameEn: String,
    val colorHex: Long,
    val defaultPad: DjSamplerPad,
    val suggestedQueries: List<Pair<String, String>> // (Hebrew label, Pro English Search)
)

val DJ_DRUM_LANES: List<DjDrumLaneInfo> = listOf(
    DjDrumLaneInfo(
        0, "קיק 808", "KICK", 0xFFFF3B30, DjSamplerPad.KICK_808,
        listOf("הכל לשכבה" to "", "TR-808" to "808", "TR-909" to "909", "MPC60" to "mpc", "LinnDrum" to "linn", "SP-12" to "sp12", "DMX" to "dmx", "Club Kick" to "clubkick", "Hard Kick" to "hardkick")
    ),
    DjDrumLaneInfo(
        1, "סנר / קלאפ", "SNARE", 0xFF3B82F6, DjSamplerPad.CLAP,
        listOf("הכל לשכבה" to "", "TR-808" to "808", "TR-909" to "909", "קלאפ" to "clap", "MPC60" to "mpc", "LinnDrum" to "linn", "SP-12" to "sp12", "רימשוט" to "rim")
    ),
    DjDrumLaneInfo(
        2, "הייהאט סגור", "HI-HAT", 0xFF14B8A6, DjSamplerPad.HIHAT_CLOSED,
        listOf("הכל לשכבה" to "", "TR-808" to "808", "TR-909" to "909", "Linn Hats" to "linn", "MPC60" to "mpc", "SP-12" to "sp12", "שייקר" to "shaker")
    ),
    DjDrumLaneInfo(
        3, "מצילה / פתוח", "OPEN HAT", 0xFF22C55E, DjSamplerPad.CRASH,
        listOf("הכל לשכבה" to "", "TR-909" to "909", "TR-808" to "808", "קראש" to "crash", "רייד" to "ride", "SP-12" to "sp12", "LinnDrum" to "linn")
    ),
    DjDrumLaneInfo(
        4, "כלי הקשה", "PERC", 0xFFFACC15, DjSamplerPad.COWBELL_PHONK,
        listOf("הכל לשכבה" to "", "קאובל" to "cowbell", "טום 808" to "808", "טבלה" to "tabla", "בונגו/יד" to "hand", "טמבורין" to "tambourine", "SP-12" to "sp12")
    ),
    DjDrumLaneInfo(
        5, "בס / אקורד", "BASS/STAB", 0xFFA855F7, DjSamplerPad.CHORD_STAB,
        listOf("הכל לשכבה" to "", "אקורד האוס" to "stab", "מוג בס" to "moog", "ג'אנגל בס" to "jungbass", "בס עמוק" to "bass", "רייב" to "rave", "טכנו" to "techno", "האוס" to "house", "פלאק" to "pluck")
    )
)

data class DjDrumSequencerState(
    val isPlaying: Boolean = false,
    val currentStep: Int = -1,
    val volume: Float = 0.85f,
    val swingPercent: Float = 0f,           // 0f..0.40f authentic MPC groove swing!
    val speedMult: Float = 1.0f,            // 0.5x, 1.0x, 2.0x
    val liveRecordArmed: Boolean = false,
    val activePatternSlot: Int = 0,         // 0=A, 1=B, 2=C, 3=D
    // 6 lanes x 16 steps: 0=Off, 1=Normal(80%), 2=Accent(120%)
    val grid: List<List<Int>> = defaultHouseGrid6(),
    val mutedLanes: List<Boolean> = List(6) { false },
    val soloLanes: List<Boolean> = List(6) { false },
    val laneVolumes: List<Float> = List(6) { 0.90f },
    val lanePitches: List<Int> = List(6) { 0 }, // -12..+12 semitones!
    val customLaneSoundNames: Map<Int, String> = emptyMap(),
    val activePreset: DjDrumPreset = DjDrumPreset.HOUSE
)

private fun defaultHouseGrid6(): List<List<Int>> = listOf(
    List(16) { if (it % 4 == 0) 2 else 0 },                                  // Kick 4-on-floor
    List(16) { if (it == 4 || it == 12) 2 else 0 },                          // Clap on 2 & 4
    List(16) { if (it % 2 == 1) 1 else 0 },                                  // Offbeat Closed Hat
    List(16) { if (it == 2 || it == 10) 1 else 0 },                          // Open Hat accent
    List(16) { if (it == 7 || it == 14) 1 else 0 },                          // Perc groove
    List(16) { if (it == 0 || it == 6 || it == 11) 1 else 0 }                // House Stab
)

class ProDjDrumSequencer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val sampler: ProDjSamplerEngine,
    private val bpmProvider: () -> Float
) {
    private val prefs = context.applicationContext.getSharedPreferences("sonify_dj_drum_lanes_v1", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(DjDrumSequencerState())
    val state: StateFlow<DjDrumSequencerState> = _state.asStateFlow()

    private val patternBanks: Array<List<List<Int>>> = Array(4) { idx ->
        if (idx == 0) defaultHouseGrid6() else List(6) { List(16) { 0 } }
    }
    private val customLaneFiles = mutableMapOf<Int, Pair<File, String>>()
    private val customLanePcmCache = mutableMapOf<Int, Pair<ShortArray, Int>>()
    private var seqJob: Job? = null

    init {
        restoreSavedLaneSounds()
    }

    fun assignCustomSoundToLane(laneIndex: Int, file: File, displayName: String) {
        if (laneIndex !in 0..5 || !file.exists()) return
        synchronized(customLaneFiles) {
            customLaneFiles[laneIndex] = file to displayName
            customLanePcmCache.remove(laneIndex)
        }
        prefs.edit()
            .putString("lane_path_$laneIndex", file.absolutePath)
            .putString("lane_name_$laneIndex", displayName)
            .apply()
        _state.update { cur -> cur.copy(customLaneSoundNames = cur.customLaneSoundNames + (laneIndex to displayName)) }
        scope.launch(Dispatchers.IO) {
            sampler.decodeAudioFileToMonoPcm(file)?.let { dec ->
                synchronized(customLaneFiles) { customLanePcmCache[laneIndex] = dec }
                // Audition the freshly downloaded drum sound immediately!
                sampler.playRawPcmHit(dec.first, dec.second, _state.value.laneVolumes[laneIndex], _state.value.lanePitches[laneIndex])
            }
        }
    }

    fun resetLaneToDefaultSound(laneIndex: Int) {
        if (laneIndex !in 0..5) return
        synchronized(customLaneFiles) {
            customLaneFiles.remove(laneIndex)
            customLanePcmCache.remove(laneIndex)
        }
        prefs.edit().remove("lane_path_$laneIndex").remove("lane_name_$laneIndex").apply()
        _state.update { cur -> cur.copy(customLaneSoundNames = cur.customLaneSoundNames - laneIndex) }
    }

    private fun restoreSavedLaneSounds() {
        val loadedNames = mutableMapOf<Int, String>()
        for (lane in 0 until 6) {
            val path = prefs.getString("lane_path_$lane", null) ?: continue
            val name = prefs.getString("lane_name_$lane", null) ?: continue
            val f = File(path)
            if (f.exists()) {
                synchronized(customLaneFiles) { customLaneFiles[lane] = f to name }
                loadedNames[lane] = name
                scope.launch(Dispatchers.IO) {
                    sampler.decodeAudioFileToMonoPcm(f)?.let { dec ->
                        synchronized(customLaneFiles) { customLanePcmCache[lane] = dec }
                    }
                }
            }
        }
        if (loadedNames.isNotEmpty()) {
            _state.update { it.copy(customLaneSoundNames = loadedNames) }
        }
    }

    fun triggerLaneHit(lane: Int, velocityLevel: Int = 2, recordIfArmed: Boolean = false) {
        if (lane !in 0..5) return
        val cur = _state.value
        val velMult = if (velocityLevel >= 2) 1.15f else 0.78f
        val gain = (cur.volume * cur.laneVolumes[lane] * velMult).coerceIn(0.05f, 1.0f)
        val pitch = cur.lanePitches[lane]

        if (recordIfArmed && cur.liveRecordArmed && cur.isPlaying && cur.currentStep in 0..15) {
            setStepValue(lane, cur.currentStep, 2)
        }

        val customPair = synchronized(customLaneFiles) { customLaneFiles[lane] }
        if (customPair != null && customPair.first.exists()) {
            val cached = synchronized(customLaneFiles) { customLanePcmCache[lane] }
            if (cached != null) {
                sampler.playRawPcmHit(cached.first, cached.second, gain, pitch)
                return
            } else {
                scope.launch(Dispatchers.IO) {
                    sampler.decodeAudioFileToMonoPcm(customPair.first)?.let { dec ->
                        synchronized(customLaneFiles) { customLanePcmCache[lane] = dec }
                        sampler.playRawPcmHit(dec.first, dec.second, gain, pitch)
                    }
                }
                return
            }
        }
        sampler.triggerPad(DJ_DRUM_LANES[lane].defaultPad, gainScale = gain, semitoneShift = pitch)
    }

    fun togglePlay() { if (_state.value.isPlaying) stop() else start() }

    fun start() {
        if (_state.value.isPlaying) return
        _state.update { it.copy(isPlaying = true, currentStep = 0) }
        seqJob = scope.launch(Dispatchers.Default) {
            var step = 0
            while (isActive && _state.value.isPlaying) {
                val cur = _state.value
                _state.update { it.copy(currentStep = step) }
                val anySolo = cur.soloLanes.any { it }
                for (lane in 0 until 6) {
                    val laneAudible = if (anySolo) cur.soloLanes[lane] else !cur.mutedLanes[lane]
                    val stepVal = cur.grid[lane][step]
                    if (laneAudible && stepVal > 0) {
                        triggerLaneHit(lane, stepVal, recordIfArmed = false)
                    }
                }
                val bpm = (bpmProvider() * cur.speedMult).coerceIn(45f, 260f)
                val baseStepMs = (60_000.0 / bpm / 4.0)
                val swingShift = if (step % 2 == 0) (1.0 + cur.swingPercent) else (1.0 - cur.swingPercent)
                delay((baseStepMs * swingShift).toLong().coerceIn(40L, 420L))
                step = (step + 1) % 16
            }
        }
    }

    fun stop() { seqJob?.cancel(); seqJob = null; _state.update { it.copy(isPlaying = false, currentStep = -1) } }

    fun toggleStep(lane: Int, step: Int) {
        if (lane !in 0..5 || step !in 0..15) return
        val curVal = _state.value.grid[lane][step]
        val nextVal = when (curVal) { 0 -> 1; 1 -> 2; else -> 0 } // Off -> Normal -> Accent -> Off!
        setStepValue(lane, step, nextVal)
    }

    private fun setStepValue(lane: Int, step: Int, value: Int) {
        _state.update { cur ->
            val nextGrid = cur.grid.mapIndexed { l, row -> if (l != lane) row else row.mapIndexed { s, v -> if (s == step) value else v } }
            patternBanks[cur.activePatternSlot] = nextGrid
            cur.copy(grid = nextGrid)
        }
    }

    fun toggleLaneMute(lane: Int) {
        if (lane !in 0..5) return
        _state.update { cur -> cur.copy(mutedLanes = cur.mutedLanes.mapIndexed { idx, m -> if (idx == lane) !m else m }) }
    }

    fun toggleLaneSolo(lane: Int) {
        if (lane !in 0..5) return
        _state.update { cur -> cur.copy(soloLanes = cur.soloLanes.mapIndexed { idx, s -> if (idx == lane) !s else s }) }
    }

    fun setLaneVolume(lane: Int, v: Float) {
        if (lane !in 0..5) return
        val c = v.coerceIn(0f, 1f)
        _state.update { cur -> cur.copy(laneVolumes = cur.laneVolumes.mapIndexed { idx, old -> if (idx == lane) c else old }) }
    }

    fun setLanePitch(lane: Int, semitones: Int) {
        if (lane !in 0..5) return
        val c = semitones.coerceIn(-12, 12)
        _state.update { cur -> cur.copy(lanePitches = cur.lanePitches.mapIndexed { idx, old -> if (idx == lane) c else old }) }
    }

    fun shiftLanePattern(lane: Int, delta: Int) {
        if (lane !in 0..5) return
        _state.update { cur ->
            val nextGrid = cur.grid.mapIndexed { l, row ->
                if (l != lane) row else List(16) { i -> row[((i - delta) % 16 + 16) % 16] }
            }
            patternBanks[cur.activePatternSlot] = nextGrid
            cur.copy(grid = nextGrid)
        }
    }

    fun selectPatternBank(slot: Int) {
        if (slot !in 0..3) return
        _state.update { cur ->
            patternBanks[cur.activePatternSlot] = cur.grid
            cur.copy(activePatternSlot = slot, grid = patternBanks[slot])
        }
    }

    fun copyPatternToNextBank() {
        val cur = _state.value
        val nextSlot = (cur.activePatternSlot + 1) % 4
        patternBanks[nextSlot] = cur.grid.map { it.toList() }
        selectPatternBank(nextSlot)
    }

    fun setVolume(v: Float) { _state.update { it.copy(volume = v.coerceIn(0.05f, 1.0f)) } }
    fun setSwing(v: Float) { _state.update { it.copy(swingPercent = v.coerceIn(0f, 0.38f)) } }
    fun cycleSpeedMult() {
        _state.update { cur ->
            val next = when { cur.speedMult < 0.75f -> 1.0f; cur.speedMult < 1.5f -> 2.0f; else -> 0.5f }
            cur.copy(speedMult = next)
        }
    }
    fun toggleLiveRecord() { _state.update { it.copy(liveRecordArmed = !it.liveRecordArmed) } }

    fun randomizeGroove() {
        val rng = java.util.Random(System.nanoTime())
        val g = listOf(
            List(16) { i -> when { i == 0 -> 2; i % 4 == 0 && rng.nextFloat() < 0.75f -> 2; rng.nextFloat() < 0.16f -> 1; else -> 0 } },
            List(16) { i -> when { i == 4 || i == 12 -> 2; rng.nextFloat() < 0.12f -> 1; else -> 0 } },
            List(16) { i -> when { i % 2 == 0 && rng.nextFloat() < 0.8f -> 1; rng.nextFloat() < 0.35f -> 1; else -> 0 } },
            List(16) { i -> if ((i % 4 == 2) && rng.nextFloat() < 0.55f) 1 else 0 },
            List(16) { if (rng.nextFloat() < 0.24f) (if (rng.nextBoolean()) 2 else 1) else 0 },
            List(16) { i -> if (i == 0 || rng.nextFloat() < 0.20f) 1 else 0 }
        )
        patternBanks[_state.value.activePatternSlot] = g
        _state.update { it.copy(grid = g) }
    }

    fun applyPreset(preset: DjDrumPreset) {
        val g = when (preset) {
            DjDrumPreset.HOUSE -> defaultHouseGrid6()
            DjDrumPreset.HIPHOP -> listOf(
                List(16) { if (it in setOf(0, 7, 10)) 2 else 0 },
                List(16) { if (it in setOf(4, 12)) 2 else 0 },
                List(16) { if (it % 2 == 0) 1 else 0 },
                List(16) { if (it == 14) 1 else 0 },
                List(16) { if (it in setOf(3, 15)) 1 else 0 },
                List(16) { if (it in setOf(0, 10)) 2 else 0 }
            )
            DjDrumPreset.TECH -> listOf(
                List(16) { if (it % 4 == 0) 2 else 0 },
                List(16) { if (it in setOf(4, 12)) 2 else 0 },
                List(16) { if (it in setOf(2, 6, 10, 14, 15)) 1 else 0 },
                List(16) { if (it in setOf(2, 10)) 2 else 0 },
                List(16) { if (it in setOf(3, 9, 11, 13)) 1 else 0 },
                List(16) { if (it in setOf(3, 6, 14)) 1 else 0 }
            )
            DjDrumPreset.REGGAETON -> listOf(
                List(16) { if (it % 4 == 0) 2 else 0 },
                List(16) { if (it in setOf(3, 6, 11, 14)) 2 else 0 },
                List(16) { if (it % 2 == 0) 1 else 0 },
                List(16) { if (it == 0) 1 else 0 },
                List(16) { if (it in setOf(6, 14)) 2 else 0 },
                List(16) { if (it in setOf(0, 8)) 1 else 0 }
            )
            DjDrumPreset.DNB -> listOf(
                List(16) { if (it in setOf(0, 10)) 2 else 0 },
                List(16) { if (it in setOf(4, 12)) 2 else 0 },
                List(16) { if (it % 2 == 0 || it == 15) 1 else 0 },
                List(16) { if (it == 6) 1 else 0 },
                List(16) { if (it in setOf(7, 9, 14)) 1 else 0 },
                List(16) { if (it in setOf(0, 10)) 2 else 0 }
            )
            DjDrumPreset.TRAP -> listOf(
                List(16) { if (it in setOf(0, 6, 10)) 2 else 0 },
                List(16) { if (it == 8) 2 else 0 },
                List(16) { if (it in setOf(0, 2, 4, 6, 7, 8, 10, 12, 13, 14, 15)) 1 else 0 },
                List(16) { if (it == 4) 1 else 0 },
                List(16) { if (it in setOf(3, 11)) 1 else 0 },
                List(16) { if (it in setOf(0, 6, 10)) 2 else 0 }
            )
            DjDrumPreset.AFROBEAT -> listOf(
                List(16) { if (it in setOf(0, 6, 8, 14)) 2 else 0 },
                List(16) { if (it in setOf(3, 11)) 2 else 0 },
                List(16) { if (it % 2 == 0) 1 else 0 },
                List(16) { if (it == 12) 1 else 0 },
                List(16) { if (it in setOf(2, 5, 10, 13)) 2 else 0 },
                List(16) { if (it in setOf(0, 8)) 1 else 0 }
            )
            DjDrumPreset.DRILL -> listOf(
                List(16) { if (it in setOf(0, 10, 13)) 2 else 0 },
                List(16) { if (it in setOf(6, 12)) 2 else 0 },
                List(16) { if (it in setOf(0, 3, 6, 8, 11, 14)) 1 else 0 },
                List(16) { if (it == 4) 1 else 0 },
                List(16) { if (it == 15) 2 else 0 },
                List(16) { if (it in setOf(0, 10, 14)) 2 else 0 }
            )
            DjDrumPreset.PSYTRANCE -> listOf(
                List(16) { if (it % 4 == 0) 2 else 0 },
                List(16) { if (it in setOf(4, 12)) 1 else 0 },
                List(16) { if (it % 4 == 2) 2 else 0 },
                List(16) { if (it == 0) 1 else 0 },
                List(16) { if (it in setOf(7, 15)) 1 else 0 },
                List(16) { if (it % 4 != 0) 2 else 0 } // Classic rolling K-B-B-B psy bassline!
            )
            DjDrumPreset.CLEAR -> List(6) { List(16) { 0 } }
        }
        patternBanks[_state.value.activePatternSlot] = g
        _state.update { it.copy(grid = g, activePreset = preset) }
    }
}


// =========================================================================
// 5B-2. ספריית צלילי מקצבים ומכונות תופים אמיתיות אונליין (ייעודית ליוצר המקצבים!)
//       מקורות נפרדים לחלוטין מחנות האפקטים:
//       1) Tidal Drum Machines (70+ מכונות תופים קלאסיות: TR-808, TR-909, LinnDrum, MPC60, DMX...)
//       2) TidalCycles Dirt-Samples (218 חבילות סאונד אולפן: 808, ClubKick, Bass, Moog, House Stab...)
//       3) E-mu SP-12 / SP-1200 (דגימות 12-Bit Hip-Hop & Boom Bap מקוריות)
//       4) VCSL Studio Percussion (כלי הקשה ומצילות אקוסטיים מוקלטים באולפן)
// =========================================================================

enum class DrumSampleSource(val labelHe: String, val labelEn: String) {
    ALL("כל ספריות התופים (4)", "All Drum Repos (4)"),
    DRUM_MACHINES("מכונות תופים (808/909/MPC)", "Drum Machines"),
    DIRT_SAMPLES("Dirt-Samples Studio", "Dirt-Samples"),
    EMU_SP12("E-mu SP-12 (Hip-Hop)", "E-mu SP-12"),
    VCSL_STUDIO("VCSL אקוסטי והקשה", "VCSL Studio"),
    DOWNLOADED("הצלילים שהורדתי", "My Downloaded")
}

data class ProDrumSampleItem(
    val id: String,
    val title: String,
    val bankLabel: String,      // e.g. "Roland TR-808", "Akai MPC60", "Dirt-Samples (moog)"
    val roleTag: String,        // e.g. "KICK", "SNARE", "CLAP", "HI-HAT", "OPEN HAT", "COWBELL", "BASS"
    val laneHint: Int,          // 0..5 matching DJ_DRUM_LANES
    val downloadUrl: String,
    val source: DrumSampleSource,
    val localFilePath: String? = null
)

data class DrumSampleBrowserState(
    val activeLaneIndex: Int = 0,
    val query: String = "",
    val selectedSource: DrumSampleSource = DrumSampleSource.ALL,
    val isLoadingCatalog: Boolean = false,
    val catalogCount: Int = 0,
    val results: List<ProDrumSampleItem> = emptyList(),
    val downloadedSamples: List<ProDrumSampleItem> = emptyList(),
    val downloadingIds: Set<String> = emptySet(),
    val loadingKitName: String? = null,
    val previewingId: String? = null,
    val lastError: String? = null
)

data class HardwareDrumKitPreset(
    val id: String,
    val displayName: String,
    val bankPrefix: String,
    val styleHe: String,
    val styleEn: String
)

val HARDWARE_DRUM_KITS: List<HardwareDrumKitPreset> = listOf(
    HardwareDrumKitPreset("tr808", "Roland TR-808", "RolandTR808", "טראפ / היפ-הופ", "Trap / Hip-Hop"),
    HardwareDrumKitPreset("tr909", "Roland TR-909", "RolandTR909", "האוס / טכנו", "House / Techno"),
    HardwareDrumKitPreset("mpc60", "Akai MPC60", "AkaiMPC60", "בום באפ / קלאסי", "Boom Bap"),
    HardwareDrumKitPreset("linn", "LinnDrum", "LinnDrum", "פופ / 80s פאנק", "80s Pop / Funk"),
    HardwareDrumKitPreset("dmx", "Oberheim DMX", "OberheimDMX", "אולד סקול / אלקטרו", "Old School"),
    HardwareDrumKitPreset("sp12", "E-mu SP-12", "EmuSP12", "היפ-הופ 12-Bit", "12-Bit Hip-Hop"),
    HardwareDrumKitPreset("tr707", "Roland TR-707", "RolandTR707", "דיסקו / האוס", "House / Electro"),
    HardwareDrumKitPreset("rx5", "Yamaha RX5", "YamahaRX5", "פאנצ'י אולפני", "Studio Punch")
)

class ProDjDrumSampleBrowser(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onBanner: (String) -> Unit
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val drumDir = File(context.filesDir, "sonify_dj_drum_samples_v1").apply { mkdirs() }
    private val metaFile = File(drumDir, "drum_library.json")

    private val _state = MutableStateFlow(DrumSampleBrowserState())
    val state: StateFlow<DrumSampleBrowserState> = _state.asStateFlow()

    @Volatile private var cachedCatalog: List<ProDrumSampleItem> = emptyList()
    private var catalogLoadJob: Job? = null
    private var previewPlayer: ExoPlayer? = null

    private val hebrewDrumQueryMap = mapOf(
        "קיק" to "kick",
        "בס דראם" to "bd",
        "סנר" to "snare",
        "קלאפ" to "clap",
        "כפיים" to "clap",
        "רימשוט" to "rim",
        "הייהאט" to "hh",
        "היהאט" to "hh",
        "מצילה" to "crash",
        "קראש" to "crash",
        "רייד" to "ride",
        "פתוח" to "open",
        "סגור" to "closed",
        "שייקר" to "shaker",
        "קאובל" to "cowbell",
        "טום" to "tom",
        "טמבורין" to "tambourine",
        "בונגו" to "bongo",
        "קונגה" to "conga",
        "טבלה" to "tabla",
        "הקשה" to "perc",
        "אקורד" to "stab",
        "האוס" to "house",
        "טכנו" to "techno",
        "רייב" to "rave",
        "בס" to "bass",
        "מוג" to "moog",
        "פלאק" to "pluck",
        "ג'אנגל" to "jungbass",
        "אקוסטי" to "vcsl"
    )

    init {
        loadDownloadedLibrary()
    }

    fun openForLane(laneIndex: Int) {
        _state.update { it.copy(activeLaneIndex = laneIndex, query = "", lastError = null) }
        ensureCatalogAndFilter()
    }

    fun setSourceFilter(src: DrumSampleSource) {
        _state.update { it.copy(selectedSource = src) }
        if (src == DrumSampleSource.DOWNLOADED) {
            applyCurrentFilter()
        } else {
            ensureCatalogAndFilter()
        }
    }

    fun search(rawQuery: String) {
        _state.update { it.copy(query = rawQuery) }
        ensureCatalogAndFilter()
    }

    fun refreshCatalogOnline() {
        cachedCatalog = emptyList()
        ensureCatalogAndFilter()
    }

    private fun ensureCatalogAndFilter() {
        if (cachedCatalog.isNotEmpty()) {
            applyCurrentFilter()
            return
        }
        if (catalogLoadJob?.isActive == true) return
        _state.update { it.copy(isLoadingCatalog = true, lastError = null) }
        catalogLoadJob = scope.launch(Dispatchers.IO) {
            val loaded = mutableListOf<ProDrumSampleItem>()
            coroutineScope {
                val j1 = async { runCatching { fetchStrudelManifest(
                    manifestUrl = "https://raw.githubusercontent.com/felixroos/dough-samples/main/tidal-drum-machines.json",
                    fallbackBase = "https://raw.githubusercontent.com/ritchse/tidal-drum-machines/main/machines/",
                    source = DrumSampleSource.DRUM_MACHINES
                ) }.getOrDefault(emptyList()) }
                val j2 = async { runCatching { fetchStrudelManifest(
                    manifestUrl = "https://raw.githubusercontent.com/tidalcycles/Dirt-Samples/master/strudel.json",
                    fallbackBase = "https://raw.githubusercontent.com/tidalcycles/Dirt-Samples/master/",
                    source = DrumSampleSource.DIRT_SAMPLES
                ) }.getOrDefault(emptyList()) }
                val j3 = async { runCatching { fetchStrudelManifest(
                    manifestUrl = "https://raw.githubusercontent.com/felixroos/dough-samples/main/EmuSP12.json",
                    fallbackBase = "https://raw.githubusercontent.com/felixroos/dough-samples/main/",
                    source = DrumSampleSource.EMU_SP12
                ) }.getOrDefault(emptyList()) }
                val j4 = async { runCatching { fetchStrudelManifest(
                    manifestUrl = "https://raw.githubusercontent.com/felixroos/dough-samples/main/vcsl.json",
                    fallbackBase = "https://raw.githubusercontent.com/felixroos/dough-samples/main/",
                    source = DrumSampleSource.VCSL_STUDIO
                ) }.getOrDefault(emptyList()) }

                loaded.addAll(j1.await())
                loaded.addAll(j2.await())
                loaded.addAll(j3.await())
                loaded.addAll(j4.await())
            }

            cachedCatalog = loaded.distinctBy { it.downloadUrl }
            _state.update {
                it.copy(
                    isLoadingCatalog = false,
                    catalogCount = cachedCatalog.size,
                    lastError = if (cachedCatalog.isEmpty()) "לא ניתן להתחבר לספריות מכונות התופים — בדוק חיבור אינטרנט ולחץ רענן" else null
                )
            }
            applyCurrentFilter()
        }
    }

    private fun applyCurrentFilter() {
        val cur = _state.value
        val dlMap = cur.downloadedSamples.associateBy { it.id }

        if (cur.selectedSource == DrumSampleSource.DOWNLOADED) {
            val qNorm = translateDrumQuery(cur.query)
            val filteredDl = cur.downloadedSamples.filter { item ->
                qNorm.isBlank() || matchesQuery(item, qNorm)
            }
            _state.update { it.copy(results = filteredDl) }
            return
        }

        val qNorm = translateDrumQuery(cur.query)
        val lane = cur.activeLaneIndex
        val srcFilter = cur.selectedSource

        val matching = cachedCatalog
            .asSequence()
            .filter { item -> srcFilter == DrumSampleSource.ALL || item.source == srcFilter }
            .filter { item ->
                if (qNorm.isBlank()) {
                    // No search query: show crisp dedicated samples for THIS exact drum layer!
                    item.laneHint == lane
                } else {
                    // Search query: match across query terms, boosting current lane!
                    matchesQuery(item, qNorm)
                }
            }
            .sortedWith(
                compareByDescending<ProDrumSampleItem> { it.laneHint == lane }
                    .thenByDescending { isIconicMachine(it.bankLabel) }
                    .thenBy { it.source.ordinal }
                    .thenBy { it.title }
            )
            .take(80)
            .map { item ->
                val dl = dlMap[item.id]
                if (dl != null) item.copy(localFilePath = dl.localFilePath) else item
            }
            .toList()

        _state.update {
            it.copy(
                results = matching,
                lastError = if (matching.isEmpty() && cachedCatalog.isNotEmpty()) "לא נמצאו צלילי מקצב ל-\"${cur.query}\" — נסה למשל 808, 909, mpc, linn, bass, stab" else it.lastError
            )
        }
    }

    private fun isIconicMachine(bank: String): Int {
        val b = bank.lowercase()
        return when {
            "tr808" in b || "tr-808" in b || "808" in b -> 5
            "tr909" in b || "tr-909" in b || "909" in b -> 5
            "mpc" in b || "linn" in b || "sp12" in b || "dmx" in b -> 4
            "roland" in b || "korg" in b || "yamaha" in b || "moog" in b || "house" in b || "club" in b -> 3
            else -> 1
        }
    }

    private fun translateDrumQuery(raw: String): String {
        var q = raw.trim().lowercase()
        if (q.isBlank()) return ""
        for ((he, en) in hebrewDrumQueryMap) {
            if (q.contains(he)) q = q.replace(he, en)
        }
        return q.replace(Regex("[^a-z0-9\\s\\-_]"), " ").replace(Regex("\\s+"), " ").trim()
    }

    private fun matchesQuery(item: ProDrumSampleItem, qNorm: String): Boolean {
        val tokens = qNorm.split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return true
        val hay = "${item.title} ${item.bankLabel} ${item.roleTag} ${item.downloadUrl}".lowercase()
        return tokens.all { tok ->
            when (tok) {
                "kick" -> "kick" in hay || "bd" in hay
                "snare" -> "snare" in hay || "sd" in hay || "sn" in hay
                "clap" -> "clap" in hay || "cp" in hay
                "hihat", "hat" -> "hat" in hay || "hh" in hay || "hc" in hay
                "open" -> "open" in hay || "oh" in hay
                "closed" -> "closed" in hay || "hh" in hay || "hc" in hay
                "crash" -> "crash" in hay || "cr" in hay || "cym" in hay
                "ride" -> "ride" in hay || "rd" in hay
                "cowbell" -> "cowbell" in hay || "cb" in hay
                "tom" -> "tom" in hay || "ht" in hay || "mt" in hay || "lt" in hay
                "sp12" -> "sp12" in hay || "sp-12" in hay
                else -> tok in hay
            }
        }
    }

    private fun fetchStrudelManifest(
        manifestUrl: String,
        fallbackBase: String,
        source: DrumSampleSource
    ): List<ProDrumSampleItem> {
        val req = Request.Builder()
            .url(manifestUrl)
            .header("User-Agent", "SonifyProDJ/5.1 (Android BeatMaker)")
            .build()
        val body = http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return emptyList()
            r.body?.string().orEmpty()
        }
        if (!body.trimStart().startsWith("{")) return emptyList()

        val root = JSONObject(body)
        val rawBase = root.optString("_base", fallbackBase).ifBlank { fallbackBase }
        val base = if (rawBase.endsWith("/")) rawBase else "$rawBase/"

        val items = mutableListOf<ProDrumSampleItem>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key == "_base" || key.startsWith("_")) continue
            val value = root.opt(key) ?: continue

            val paths = mutableListOf<Pair<String, String>>() // (path, optionalNoteSuffix)
            when (value) {
                is String -> paths.add(value to "")
                is JSONArray -> {
                    val limit = min(value.length(), if (source == DrumSampleSource.VCSL_STUDIO) 4 else 8)
                    for (i in 0 until limit) {
                        val s = value.optString(i, "")
                        if (s.isNotBlank()) paths.add(s to "")
                    }
                }
                is JSONObject -> {
                    val subKeys = value.keys()
                    var taken = 0
                    while (subKeys.hasNext() && taken < 5) {
                        val noteK = subKeys.next()
                        val subVal = value.opt(noteK)
                        when (subVal) {
                            is String -> { paths.add(subVal to noteK.uppercase()); taken++ }
                            is JSONArray -> {
                                val first = subVal.optString(0, "")
                                if (first.isNotBlank()) { paths.add(first to noteK.uppercase()); taken++ }
                            }
                        }
                    }
                }
            }

            if (paths.isEmpty()) continue
            val (laneHint, roleTag, bankNice) = classifySampleKey(key, source)
            if (laneHint < 0) continue // Skip non-beat-maker speech/long ambient entries

            paths.forEachIndexed { idx, (relPath, noteSuffix) ->
                val lowerPath = relPath.lowercase()
                if (!(lowerPath.endsWith(".wav") || lowerPath.endsWith(".mp3") || lowerPath.endsWith(".ogg") || lowerPath.endsWith(".flac"))) {
                    return@forEachIndexed
                }
                val fullUrl = joinSampleUrl(base, relPath)
                val fileNice = relPath.substringAfterLast("/").substringBeforeLast(".")
                    .replace("%20", " ")
                    .replace("_", " ")
                    .replace("-", " ")
                    .trim()
                val title = buildString {
                    append(bankNice)
                    if (noteSuffix.isNotBlank()) append(" [$noteSuffix]")
                    if (fileNice.isNotBlank() && !fileNice.equals(key, ignoreCase = true)) {
                        append(" • ")
                        append(fileNice.take(26))
                    } else if (paths.size > 1) {
                        append(" #${idx + 1}")
                    }
                }
                items.add(
                    ProDrumSampleItem(
                        id = "dm_${source.ordinal}_${key}_${idx}_${relPath.hashCode()}",
                        title = title.take(52),
                        bankLabel = bankNice,
                        roleTag = roleTag,
                        laneHint = laneHint,
                        downloadUrl = fullUrl,
                        source = source
                    )
                )
            }
        }
        return items
    }

    private fun joinSampleUrl(base: String, relPath: String): String {
        if (relPath.startsWith("http://") || relPath.startsWith("https://")) {
            return relPath.replace(" ", "%20").replace("#", "%23")
        }
        val cleanRel = relPath.trimStart('/')
        val encodedRel = cleanRel.split("/").joinToString("/") { seg ->
            seg.replace(" ", "%20").replace("#", "%23").replace("?", "%3F")
        }
        return base + encodedRel
    }

    /**
     * מסווג אוטומטית כל דגימה מתוך מכונות התופים / Dirt-Samples / SP-12 / VCSL לאחת מ-6 השכבות!
     * מחזיר Triple(laneIndex 0..5 או -1 אם לא רלוונטי, roleTag, bankDisplayName)
     */
    private fun classifySampleKey(key: String, source: DrumSampleSource): Triple<Int, String, String> {
        val k = key.trim()
        val kl = k.lowercase()

        // Standard Strudel Drum Machine key pattern: e.g. "RolandTR808_bd", "AkaiMPC60_sd", "EmuSP12_hh"
        if (k.contains("_")) {
            val bankRaw = k.substringBeforeLast("_")
            val suffix = k.substringAfterLast("_").lowercase()
            val bankPretty = formatMachineName(bankRaw)
            val mapped: Pair<Int, String>? = when (suffix) {
                "bd" -> 0 to "KICK"
                "sd" -> 1 to "SNARE"
                "cp" -> 1 to "CLAP"
                "rim" -> 1 to "RIMSHOT"
                "hh" -> 2 to "HI-HAT"
                "sh" -> 2 to "SHAKER"
                "oh" -> 3 to "OPEN HAT"
                "cr" -> 3 to "CRASH"
                "rd" -> 3 to "RIDE"
                "cb" -> 4 to "COWBELL"
                "tb" -> 4 to "TAMBOURINE"
                "ht" -> 4 to "HI TOM"
                "mt" -> 4 to "MID TOM"
                "lt" -> 4 to "LOW TOM"
                "perc", "misc" -> 4 to "PERC"
                else -> null
            }
            if (mapped != null) return Triple(mapped.first, mapped.second, bankPretty)
        }

        // Dirt-Samples & EmuSP12 & VCSL curated beat-maker keys
        return when {
            kl in setOf("bd", "808bd", "clubkick", "hardkick", "gabba", "hardcore", "kick", "bassdrum") || "kick" in kl || "bassdrum" in kl ->
                Triple(0, "KICK", formatBankName(k, source))
            kl in setOf("sd", "808sd", "sn", "snare", "cp", "clap", "realclaps", "rim", "electro1", "snaredrum") || "snare" in kl || "clap" in kl ->
                Triple(1, if ("clap" in kl || kl == "cp") "CLAP" else "SNARE", formatBankName(k, source))
            kl in setOf("hh", "hh27", "808hc", "linnhats", "hihat", "shaker", "maracas", "cabasa") || "hihat" in kl || "shaker" in kl ->
                Triple(2, "HI-HAT", formatBankName(k, source))
            kl in setOf("oh", "808oh", "808cy", "cr", "crash", "ride", "cymbal", "metal", "china", "splash", "gong") || "cymbal" in kl || "crash" in kl || "ride" in kl ->
                Triple(3, "CYMBAL", formatBankName(k, source))
            kl in setOf("808lc", "808mc", "808ht", "cb", "cowbell", "perc", "tabla", "tabla2", "bongo", "conga", "hand", "tom", "dr", "dr2", "dr55", "dr_few", "gretsch", "jazz", "east", "wood", "woodblock", "claves", "tambourine", "timbale", "agogo", "guiro", "can", "tink", "tok", "popkick") || "tom" in kl || "bongo" in kl || "conga" in kl || "woodblock" in kl || "tambourine" in kl || "cowbell" in kl || "perc" in kl || "timpani" in kl ->
                Triple(4, "PERC", formatBankName(k, source))
            kl in setOf("bass", "bass0", "bass1", "bass2", "bass3", "jvbass", "jungbass", "moog", "stab", "house", "rave", "techno", "hoover", "pluck", "arpy", "casio", "fm", "future", "industrial", "808", "subroc3d", "ul", "wobble", "reese", "acid", "piano", "kalimba", "marimba", "vibraphone", "glockenspiel", "xylophone", "harp", "synth", "lead", "pad", "chord", "gtr") || "bass" in kl || "moog" in kl || "stab" in kl || "synth" in kl || "marimba" in kl || "kalimba" in kl || "piano" in kl ->
                Triple(5, "BASS/STAB", formatBankName(k, source))
            else -> Triple(-1, "", "")
        }
    }

    private fun formatMachineName(raw: String): String {
        return raw
            .replace("RolandTR", "Roland TR-")
            .replace("RolandCR", "Roland CR-")
            .replace("RolandMC", "Roland MC-")
            .replace("RolandR", "Roland R")
            .replace("AkaiMPC", "Akai MPC")
            .replace("AkaiLinn", "Akai Linn")
            .replace("OberheimDMX", "Oberheim DMX")
            .replace("LinnDrum", "LinnDrum")
            .replace("EmuSP12", "E-mu SP-12")
            .replace("EmuDrumulator", "E-mu Drumulator")
            .replace("KorgMinipops", "Korg Minipops")
            .replace("YamahaRX", "Yamaha RX")
            .replace("BossDR", "Boss DR-")
            .replace("CasioRZ", "Casio RZ-")
            .replace("AlesisHR", "Alesis HR-")
            .replace("AlesisSR", "Alesis SR-")
            .replace("_", " ")
            .trim()
    }

    private fun formatBankName(key: String, source: DrumSampleSource): String {
        val clean = key.replace("_", " ").replaceFirstChar { it.uppercase() }
        return when (source) {
            DrumSampleSource.EMU_SP12 -> "E-mu SP-12 ($clean)"
            DrumSampleSource.VCSL_STUDIO -> "VCSL ($clean)"
            DrumSampleSource.DIRT_SAMPLES -> "Dirt ($clean)"
            else -> formatMachineName(key)
        }
    }

    fun togglePreview(item: ProDrumSampleItem) {
        if (_state.value.previewingId == item.id) {
            stopPreview()
            return
        }
        stopPreview()
        val uri = if (!item.localFilePath.isNullOrBlank() && File(item.localFilePath).exists()) {
            Uri.fromFile(File(item.localFilePath))
        } else {
            Uri.parse(item.downloadUrl)
        }
        val p = ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                false
            )
            .build()
        previewPlayer = p
        _state.update { it.copy(previewingId = item.id) }
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) stopPreview()
            }
        })
        p.setMediaItem(MediaItem.fromUri(uri))
        p.prepare()
        p.play()
    }

    fun stopPreview() {
        runCatching { previewPlayer?.stop(); previewPlayer?.release() }
        previewPlayer = null
        _state.update { it.copy(previewingId = null) }
    }

    fun downloadAndAssignToLane(
        item: ProDrumSampleItem,
        laneIndex: Int,
        drumSequencer: ProDjDrumSequencer
    ) {
        if (!item.localFilePath.isNullOrBlank() && File(item.localFilePath).exists()) {
            drumSequencer.assignCustomSoundToLane(laneIndex, File(item.localFilePath), item.title)
            onBanner("צליל מקצב \"${item.title}\" נטען לשכבה #${laneIndex + 1}!")
            return
        }
        if (item.id in _state.value.downloadingIds) return
        _state.update { it.copy(downloadingIds = it.downloadingIds + item.id) }
        scope.launch(Dispatchers.IO) {
            val savedPath = downloadSampleFileBlocking(item)
            if (savedPath != null) {
                val updated = item.copy(localFilePath = savedPath)
                _state.update { cur ->
                    val nextDl = listOf(updated) + cur.downloadedSamples.filterNot { it.id == item.id }
                    val nextRes = cur.results.map { if (it.id == item.id) updated else it }
                    cur.copy(downloadedSamples = nextDl, results = nextRes, downloadingIds = cur.downloadingIds - item.id)
                }
                persistDownloadedLibrary()
                drumSequencer.assignCustomSoundToLane(laneIndex, File(savedPath), item.title)
                onBanner("הורד לשכבה #${laneIndex + 1}: ${item.title}")
            } else {
                _state.update { it.copy(downloadingIds = it.downloadingIds - item.id) }
                onBanner("שגיאה בהורדת הדגימה — נסה דגימה אחרת")
            }
        }
    }

    /**
     * טוען קיט מלא של מכונת תופים אמיתית (TR-808 / TR-909 / MPC60 / LinnDrum / DMX / SP-12) לכל 6 השכבות בלחיצה אחת!
     */
    fun loadFullHardwareKit(kit: HardwareDrumKitPreset, drumSequencer: ProDjDrumSequencer) {
        if (_state.value.loadingKitName != null) return
        _state.update { it.copy(loadingKitName = kit.displayName) }
        scope.launch(Dispatchers.IO) {
            if (cachedCatalog.isEmpty()) {
                val loaded = mutableListOf<ProDrumSampleItem>()
                coroutineScope {
                    val j1 = async { runCatching { fetchStrudelManifest("https://raw.githubusercontent.com/felixroos/dough-samples/main/tidal-drum-machines.json", "https://raw.githubusercontent.com/ritchse/tidal-drum-machines/main/machines/", DrumSampleSource.DRUM_MACHINES) }.getOrDefault(emptyList()) }
                    val j2 = async { runCatching { fetchStrudelManifest("https://raw.githubusercontent.com/tidalcycles/Dirt-Samples/master/strudel.json", "https://raw.githubusercontent.com/tidalcycles/Dirt-Samples/master/", DrumSampleSource.DIRT_SAMPLES) }.getOrDefault(emptyList()) }
                    val j3 = async { runCatching { fetchStrudelManifest("https://raw.githubusercontent.com/felixroos/dough-samples/main/EmuSP12.json", "https://raw.githubusercontent.com/felixroos/dough-samples/main/", DrumSampleSource.EMU_SP12) }.getOrDefault(emptyList()) }
                    loaded.addAll(j1.await()); loaded.addAll(j2.await()); loaded.addAll(j3.await())
                }
                cachedCatalog = loaded.distinctBy { it.downloadUrl }
            }

            val prefixLower = kit.bankPrefix.lowercase()
            val prettyLower = kit.displayName.lowercase()
            val machineSamples = cachedCatalog.filter { s ->
                val hay = "${s.bankLabel} ${s.id} ${s.downloadUrl}".lowercase()
                prefixLower in hay || prettyLower in hay
            }

            // Pick best representative sample for each of the 6 layers (0..5)
            val picks = mutableListOf<Pair<Int, ProDrumSampleItem>>()
            for (lane in 0..4) {
                val chosen = machineSamples.firstOrNull { it.laneHint == lane }
                if (chosen != null) picks.add(lane to chosen)
            }
            // For layer 5 (Bass / Stab), pick matching bass/stab from Dirt-Samples matching kit genre!
            val bassKeyword = when (kit.id) {
                "tr808", "sp12", "mpc60" -> "808"
                "tr909", "tr707" -> "stab"
                else -> "moog"
            }
            val lane5Pick = cachedCatalog.firstOrNull { it.laneHint == 5 && bassKeyword in "${it.bankLabel} ${it.title}".lowercase() }
                ?: cachedCatalog.firstOrNull { it.laneHint == 5 }
            if (lane5Pick != null) picks.add(5 to lane5Pick)

            var assignedCount = 0
            val newlyDownloaded = mutableListOf<ProDrumSampleItem>()
            coroutineScope {
                val jobs = picks.map { (laneIdx, item) ->
                    async {
                        val existing = _state.value.downloadedSamples.firstOrNull { it.id == item.id && !it.localFilePath.isNullOrBlank() && File(it.localFilePath).exists() }
                        val path = existing?.localFilePath ?: downloadSampleFileBlocking(item)
                        if (path != null) Triple(laneIdx, item.copy(localFilePath = path), path) else null
                    }
                }
                jobs.forEach { d ->
                    val res = d.await() ?: return@forEach
                    drumSequencer.assignCustomSoundToLane(res.first, File(res.third), res.second.title)
                    newlyDownloaded.add(res.second)
                    assignedCount++
                }
            }

            if (newlyDownloaded.isNotEmpty()) {
                _state.update { cur ->
                    val newIds = newlyDownloaded.map { it.id }.toSet()
                    val mergedDl = newlyDownloaded + cur.downloadedSamples.filterNot { it.id in newIds }
                    cur.copy(downloadedSamples = mergedDl, catalogCount = cachedCatalog.size, loadingKitName = null)
                }
                persistDownloadedLibrary()
                onBanner("קיט מלא ${kit.displayName} נטען ($assignedCount שכבות מוכנות לניגון)!")
            } else {
                _state.update { it.copy(loadingKitName = null) }
                onBanner("לא הצלחנו לטעון את קיט ${kit.displayName} — בדוק חיבור רשת")
            }
        }
    }

    fun importLocalDrumSample(uri: Uri, displayName: String, laneIndex: Int, drumSequencer: ProDjDrumSequencer) {
        scope.launch(Dispatchers.IO) {
            val saved = runCatching {
                val cleanTitle = displayName.substringBeforeLast(".").ifBlank { "Drum Sample" }
                val ext = displayName.substringAfterLast(".", "wav").lowercase().take(4)
                val id = "local_dm_${System.currentTimeMillis()}"
                val dest = File(drumDir, "$id.$ext")
                context.contentResolver.openInputStream(uri)?.use { inp ->
                    FileOutputStream(dest).use { out -> inp.copyTo(out) }
                } ?: return@runCatching null
                ProDrumSampleItem(
                    id = id,
                    title = cleanTitle,
                    bankLabel = "קובץ מקומי",
                    roleTag = DJ_DRUM_LANES.getOrNull(laneIndex)?.defaultNameEn ?: "DRUM",
                    laneHint = laneIndex,
                    downloadUrl = dest.absolutePath,
                    source = DrumSampleSource.DOWNLOADED,
                    localFilePath = dest.absolutePath
                )
            }.getOrNull()
            if (saved != null && saved.localFilePath != null) {
                _state.update { it.copy(downloadedSamples = listOf(saved) + it.downloadedSamples) }
                persistDownloadedLibrary()
                drumSequencer.assignCustomSoundToLane(laneIndex, File(saved.localFilePath), saved.title)
                onBanner("דגימה מקומית נטענה לשכבה #${laneIndex + 1}: ${saved.title}")
            }
        }
    }

    fun deleteDownloadedSample(item: ProDrumSampleItem) {
        item.localFilePath?.let { runCatching { File(it).delete() } }
        _state.update { cur ->
            cur.copy(
                downloadedSamples = cur.downloadedSamples.filterNot { it.id == item.id },
                results = cur.results.map { if (it.id == item.id) it.copy(localFilePath = null) else it }
            )
        }
        persistDownloadedLibrary()
    }

    private fun downloadSampleFileBlocking(item: ProDrumSampleItem): String? {
        return runCatching {
            val lower = item.downloadUrl.lowercase()
            val ext = when {
                lower.contains(".mp3") -> "mp3"
                lower.contains(".ogg") -> "ogg"
                lower.contains(".flac") -> "flac"
                else -> "wav"
            }
            val safeId = item.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
            val dest = File(drumDir, "$safeId.$ext")
            val req = Request.Builder()
                .url(item.downloadUrl)
                .header("User-Agent", "SonifyProDJ/5.1 (Android BeatMaker)")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val b = resp.body ?: error("Empty body")
                FileOutputStream(dest).use { out -> b.byteStream().copyTo(out) }
            }
            if (dest.length() < 512L) { dest.delete(); error("קובץ ריק") }
            dest.absolutePath
        }.getOrNull()
    }

    private fun loadDownloadedLibrary() {
        if (!metaFile.exists()) return
        val list = runCatching {
            val arr = JSONArray(metaFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = o.optString("localFilePath", "")
                    if (path.isNotBlank() && File(path).exists()) {
                        add(
                            ProDrumSampleItem(
                                id = o.optString("id"),
                                title = o.optString("title"),
                                bankLabel = o.optString("bankLabel", "Drum Kit"),
                                roleTag = o.optString("roleTag", "DRUM"),
                                laneHint = o.optInt("laneHint", 0),
                                downloadUrl = o.optString("downloadUrl"),
                                source = runCatching { DrumSampleSource.valueOf(o.optString("source")) }.getOrDefault(DrumSampleSource.DOWNLOADED),
                                localFilePath = path
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
        _state.update { it.copy(downloadedSamples = list) }
    }

    private fun persistDownloadedLibrary() {
        runCatching {
            val arr = JSONArray()
            _state.value.downloadedSamples.forEach { it ->
                arr.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("bankLabel", it.bankLabel)
                        .put("roleTag", it.roleTag)
                        .put("laneHint", it.laneHint)
                        .put("downloadUrl", it.downloadUrl)
                        .put("source", it.source.name)
                        .put("localFilePath", it.localFilePath ?: "")
                )
            }
            metaFile.writeText(arr.toString())
        }
    }

    fun release() {
        catalogLoadJob?.cancel()
        stopPreview()
    }
}

// =========================================================================
// 5C. מקליט לופים חי 4-Slot מסונכרן BPM (ProDjLiveLooperEngine — Live Master Looper!)
// =========================================================================

data class DjLiveLoopSlotState(
    val slotIndex: Int,
    val hasAudio: Boolean = false,
    val isRecording: Boolean = false,
    val isPlaying: Boolean = false,
    val isReverse: Boolean = false,
    val bars: Int = 2,
    val volume: Float = 0.85f
)

class ProDjLiveLooperEngine(
    private val scope: CoroutineScope,
    private val bpmProvider: () -> Float
) {
    private val _slots = MutableStateFlow(List(4) { DjLiveLoopSlotState(slotIndex = it) })
    val slots: StateFlow<List<DjLiveLoopSlotState>> = _slots.asStateFlow()

    private val slotBuffers = arrayOfNulls<ShortArray>(4)
    private val slotJobs = arrayOfNulls<Job>(4)

    @Volatile private var recordingSlotIdx: Int = -1
    private var recAccum = ShortArray(44100 * 12 * 2)
    private var recWritePos = 0
    private var recTargetShorts = 0
    private val recLock = Any()

    fun feedMasterStereo(shorts: ShortArray, count: Int, srcSr: Int) {
        val activeSlot = recordingSlotIdx
        if (activeSlot !in 0..3 || count <= 0) return
        synchronized(recLock) {
            if (recordingSlotIdx != activeSlot) return
            val step = srcSr.toDouble() / 44100.0
            val framesIn = count / 2
            val framesOut = (framesIn / step).toInt().coerceAtLeast(1)
            for (o in 0 until framesOut) {
                if (recWritePos + 2 > recTargetShorts) {
                    finishRecordingSlotLocked(activeSlot)
                    return
                }
                val sIdx = (o * step).toInt().coerceIn(0, framesIn - 1) * 2
                recAccum[recWritePos++] = shorts[sIdx]
                recAccum[recWritePos++] = shorts[sIdx + 1]
            }
        }
    }

    fun toggleRecordSlot(slotIdx: Int, bars: Int = 2) {
        if (slotIdx !in 0..3) return
        synchronized(recLock) {
            if (recordingSlotIdx == slotIdx) {
                finishRecordingSlotLocked(slotIdx)
                return
            }
        }
        stopSlotPlayback(slotIdx)
        val bpm = bpmProvider().coerceIn(60f, 200f)
        val durSec = ((60.0 / bpm) * 4.0 * bars.coerceIn(1, 4)).coerceIn(1.0, 11.5)
        val neededShorts = ((durSec * 44100.0).toInt() * 2).coerceAtMost(recAccum.size)
        synchronized(recLock) {
            recWritePos = 0
            recTargetShorts = neededShorts
            recordingSlotIdx = slotIdx
        }
        _slots.update { list -> list.map { if (it.slotIndex == slotIdx) it.copy(isRecording = true, isPlaying = false, bars = bars) else it } }
    }

    private fun finishRecordingSlotLocked(slotIdx: Int) {
        recordingSlotIdx = -1
        val captured = if (recWritePos > 2048) recAccum.copyOf(recWritePos) else null
        slotBuffers[slotIdx] = captured
        _slots.update { list ->
            list.map { if (it.slotIndex == slotIdx) it.copy(isRecording = false, hasAudio = captured != null, isPlaying = captured != null) else it }
        }
        if (captured != null) startSlotPlayback(slotIdx)
    }

    fun togglePlaySlot(slotIdx: Int) {
        if (slotIdx !in 0..3) return
        val cur = _slots.value[slotIdx]
        if (!cur.hasAudio) { toggleRecordSlot(slotIdx, cur.bars); return }
        if (cur.isPlaying) stopSlotPlayback(slotIdx) else startSlotPlayback(slotIdx)
    }

    fun toggleReverseSlot(slotIdx: Int) {
        if (slotIdx !in 0..3) return
        _slots.update { list -> list.map { if (it.slotIndex == slotIdx) it.copy(isReverse = !it.isReverse) else it } }
    }

    fun setSlotVolume(slotIdx: Int, v: Float) {
        if (slotIdx !in 0..3) return
        _slots.update { list -> list.map { if (it.slotIndex == slotIdx) it.copy(volume = v.coerceIn(0f, 1f)) else it } }
    }

    fun clearSlot(slotIdx: Int) {
        if (slotIdx !in 0..3) return
        if (recordingSlotIdx == slotIdx) recordingSlotIdx = -1
        stopSlotPlayback(slotIdx)
        slotBuffers[slotIdx] = null
        _slots.update { list -> list.map { if (it.slotIndex == slotIdx) it.copy(hasAudio = false, isRecording = false, isPlaying = false) else it } }
    }

    private fun startSlotPlayback(slotIdx: Int) {
        val buf = slotBuffers[slotIdx] ?: return
        slotJobs[slotIdx]?.cancel()
        _slots.update { list -> list.map { if (it.slotIndex == slotIdx) it.copy(isPlaying = true) else it } }
        slotJobs[slotIdx] = scope.launch(Dispatchers.IO) {
            val sr = 44100
            val minBuf = AudioTrack.getMinBufferSize(sr, AndroidAudioFormat.CHANNEL_OUT_STEREO, AndroidAudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(4096)
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(AndroidAudioAttributes.Builder().setUsage(AndroidAudioAttributes.USAGE_MEDIA).setContentType(AndroidAudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AndroidAudioFormat.Builder().setEncoding(AndroidAudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(AndroidAudioFormat.CHANNEL_OUT_STEREO).build())
                    .setBufferSizeInBytes(minBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull() ?: return@launch

            val chunk = ShortArray(2048)
            var cursor = 0
            val totalFrames = buf.size / 2
            try {
                track.play()
                while (isActive && _slots.value[slotIdx].isPlaying) {
                    val st = _slots.value[slotIdx]
                    val gain = st.volume
                    val rev = st.isReverse
                    for (f in 0 until 1024) {
                        val idx = (if (rev) (totalFrames - 1 - cursor) else cursor).coerceIn(0, totalFrames - 1) * 2
                        chunk[f * 2] = (buf[idx] * gain).toInt().coerceIn(-32768, 32767).toShort()
                        chunk[f * 2 + 1] = (buf[idx + 1] * gain).toInt().coerceIn(-32768, 32767).toShort()
                        cursor = (cursor + 1) % totalFrames
                    }
                    track.write(chunk, 0, chunk.size)
                }
            } finally {
                runCatching { track.stop(); track.release() }
            }
        }
    }

    private fun stopSlotPlayback(slotIdx: Int) {
        slotJobs[slotIdx]?.cancel(); slotJobs[slotIdx] = null
        _slots.update { list -> list.map { if (it.slotIndex == slotIdx) it.copy(isPlaying = false) else it } }
    }

    fun release() {
        recordingSlotIdx = -1
        for (i in 0..3) stopSlotPlayback(i)
    }
}

// =========================================================================
// 6. מנתח אודיו אמיתי (RGB Waveform + Onset BPM + Chromagram Key + RMS Auto-Gain + Auto-Cue)
// =========================================================================

object ProDjTrackAnalyzer {

    // Krumhansl-Schmuckler perceptual tonal profiles (C..B)
    private val MAJOR_PROFILE = doubleArrayOf(6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88)
    private val MINOR_PROFILE = doubleArrayOf(6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17)

    suspend fun analyzeTrack(context: Context, uri: Uri, trackId: String, durationHintMs: Long): DjRgbWaveformData =
        withContext(Dispatchers.IO) {
            val bins = 240
            val lowBins = FloatArray(bins)
            val midBins = FloatArray(bins)
            val highBins = FloatArray(bins)
            val binCounts = IntArray(bins)

            var detectedBpm = 124f
            var firstBeatOffsetMs = 0L
            var autoCueMs = 0L
            var rmsLoudness = 0.22f
            var detectedCamelot = "8A"
            var detectedMusicalKey = "Am"

            val decodedOk = runCatching {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(context, uri, null)
                    var audioTrackIdx = -1; var format: MediaFormat? = null
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                            audioTrackIdx = i; format = fmt; break
                        }
                    }
                    if (audioTrackIdx < 0 || format == null) return@runCatching false

                    extractor.selectTrack(audioTrackIdx)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    val sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 96000)
                    val ch = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                    val durUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else durationHintMs * 1000L
                    val safeDurUs = durUs.coerceAtLeast(1_000_000L)

                    val codec = MediaCodec.createDecoderByType(mime)
                    try {
                        codec.configure(format, null, null, 0)
                        codec.start()
                        val info = MediaCodec.BufferInfo()
                        val lpA = (2f * PI.toFloat() * 240f / sr).coerceIn(0.002f, 0.5f)
                        val hpA = (2f * PI.toFloat() * 2800f / sr).coerceIn(0.02f, 0.8f)

                        // --- PASS 1: Continuous ~9s window for BPM Autocorrelation + RMS Auto-Gain + 12-Tone Chromagram Key ---
                        val bpmWinStartUs = (safeDurUs * 0.28).toLong().coerceAtMost((safeDurUs - 9_000_000L).coerceAtLeast(0L))
                        val bpmWinEndUs = (bpmWinStartUs + 9_500_000L).coerceAtMost(safeDurUs)
                        extractor.seekTo(bpmWinStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        var sawIn1 = false; var sawOut1 = false
                        var lp1 = 0f; var prevE = 0f
                        val envFlux = mutableListOf<Float>()
                        val envTimesMs = mutableListOf<Long>()
                        val samplesPerEnvFrame = max(256, (sr * 0.023f).toInt())
                        var accLow = 0f; var accCnt = 0
                        var totalSqSum = 0.0; var totalSampleCnt = 0L
                        var curPtsUs = bpmWinStartUs; var iter1 = 0

                        // Chroma window buffer (collect ~32,768 decimated samples for pitch-class Goertzel DFT)
                        val chromaBuf = FloatArray(16384)
                        var chromaPos = 0
                        val chromaDecim = max(1, sr / 5512) // ~5.5kHz effective rate covers C2..B6 cleanly!
                        var decimCounter = 0

                        while (!sawOut1 && iter1 < 900 && curPtsUs < bpmWinEndUs) {
                            iter1++
                            if (!sawIn1) {
                                val inIdx = codec.dequeueInputBuffer(6_000L)
                                if (inIdx >= 0) {
                                    val inBuf = codec.getInputBuffer(inIdx)
                                    val sz = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                    if (sz < 0) {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); sawIn1 = true
                                    } else {
                                        codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0); extractor.advance()
                                    }
                                }
                            }
                            val outIdx = codec.dequeueOutputBuffer(info, 6_000L)
                            if (outIdx >= 0) {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null && info.size > 0) {
                                    curPtsUs = info.presentationTimeUs
                                    outBuf.position(info.offset); outBuf.limit(info.offset + info.size)
                                    val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    val nS = sb.remaining(); var p = 0
                                    while (p < nS) {
                                        val s = sb.get(p).toFloat() / 32768f
                                        totalSqSum += (s * s).toDouble(); totalSampleCnt++
                                        if (chromaPos < chromaBuf.size) {
                                            if (decimCounter <= 0) {
                                                chromaBuf[chromaPos++] = s
                                                decimCounter = chromaDecim
                                            } else decimCounter--
                                        }
                                        lp1 += lpA * (s - lp1)
                                        accLow += lp1 * lp1; accCnt++
                                        if (accCnt >= samplesPerEnvFrame) {
                                            val rms = sqrt((accLow / accCnt).toDouble()).toFloat()
                                            val flux = max(0f, rms - prevE); prevE = rms
                                            envFlux.add(flux); envTimesMs.add(curPtsUs / 1000L)
                                            accLow = 0f; accCnt = 0
                                        }
                                        p += ch
                                    }
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOut1 = true
                            }
                        }

                        if (totalSampleCnt > 1000L) {
                            rmsLoudness = sqrt(totalSqSum / totalSampleCnt.toDouble()).toFloat().coerceIn(0.05f, 0.70f)
                        }
                        if (envFlux.size >= 120) {
                            val (estBpm, beatOff) = autocorrelateBpm(envFlux, envTimesMs, sr.toDouble() / samplesPerEnvFrame.toDouble())
                            detectedBpm = estBpm; firstBeatOffsetMs = beatOff
                        }
                        if (chromaPos >= 4096) {
                            val effSr = sr.toDouble() / chromaDecim.toDouble()
                            val (cam, lbl) = detectKeyFromChromagram(chromaBuf, chromaPos, effSr)
                            detectedCamelot = cam; detectedMusicalKey = lbl
                        }

                        // --- PASS 2: Distributed RGB Waveform + Auto-Cue (Skip Leading Silence!) ---
                        codec.flush()
                        extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        var sawIn2 = false; var sawOut2 = false
                        var lp = 0f; var hp = 0f
                        val stepUs = max(1_000_000L, safeDurUs / 56L)
                        var targetSeekUs = 0L; var chunksHere = 0; var frames2 = 0
                        var foundAutoCue = false

                        while (!sawOut2 && frames2 < 175) {
                            if (!sawIn2) {
                                val inIdx = codec.dequeueInputBuffer(6_000L)
                                if (inIdx >= 0) {
                                    val inBuf = codec.getInputBuffer(inIdx)
                                    val sz = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                    if (sz < 0) {
                                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM); sawIn2 = true
                                    } else {
                                        codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0); extractor.advance()
                                    }
                                }
                            }
                            val outIdx = codec.dequeueOutputBuffer(info, 6_000L)
                            if (outIdx >= 0) {
                                val outBuf = codec.getOutputBuffer(outIdx)
                                if (outBuf != null && info.size > 0) {
                                    outBuf.position(info.offset); outBuf.limit(info.offset + info.size)
                                    val sb = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    val nS = sb.remaining(); val dec = max(1, ch * 4)
                                    var sL = 0f; var sM = 0f; var sH = 0f; var cnt = 0; var p = 0
                                    while (p < nS) {
                                        val s = sb.get(p).toFloat() / 32768f
                                        lp += lpA * (s - lp); hp += hpA * (s - hp)
                                        sL += abs(lp); sH += abs(s - hp); sM += abs(hp - lp)
                                        cnt++; p += dec
                                    }
                                    if (cnt > 0) {
                                        val lAvg = sL / cnt; val mAvg = sM / cnt; val hAvg = sH / cnt
                                        if (!foundAutoCue && (lAvg + mAvg + hAvg) > 0.035f) {
                                            autoCueMs = (info.presentationTimeUs / 1000L).coerceIn(0L, 12_000L)
                                            foundAutoCue = true
                                        }
                                        val binIdx = ((info.presentationTimeUs.toDouble() / safeDurUs.toDouble()) * bins).toInt().coerceIn(0, bins - 1)
                                        lowBins[binIdx] += lAvg; midBins[binIdx] += mAvg; highBins[binIdx] += hAvg
                                        binCounts[binIdx]++; frames2++; chunksHere++
                                    }
                                }
                                codec.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOut2 = true
                                else if (chunksHere >= 3 && !sawIn2) {
                                    chunksHere = 0; targetSeekUs += stepUs
                                    if (targetSeekUs >= safeDurUs) { sawIn2 = true; sawOut2 = true }
                                    else { extractor.seekTo(targetSeekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC); codec.flush() }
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
                        var l = i - 1; while (l >= 0 && binCounts[l] == 0) l--
                        var r = i + 1; while (r < bins && binCounts[r] == 0) r++
                        when {
                            l >= 0 && r < bins -> {
                                val t = (i - l).toFloat() / (r - l).toFloat()
                                lowBins[i] = lowBins[l] * (1f - t) + lowBins[r] * t
                                midBins[i] = midBins[l] * (1f - t) + midBins[r] * t
                                highBins[i] = highBins[l] * (1f - t) + highBins[r] * t
                            }
                            l >= 0 -> { lowBins[i] = lowBins[l]; midBins[i] = midBins[l]; highBins[i] = highBins[l] }
                            r < bins -> { lowBins[i] = lowBins[r]; midBins[i] = midBins[r]; highBins[i] = highBins[r] }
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
                    val sec = if (i < 18 || i > bins - 20) 0.42f else if (i in 70..110 || i in 150..195) 0.92f else 0.72f
                    lowBins[i] = (sec * (0.45f + rng.nextFloat() * 0.55f)).coerceIn(0.08f, 1f)
                    midBins[i] = (sec * (0.35f + rng.nextFloat() * 0.55f)).coerceIn(0.08f, 1f)
                    highBins[i] = (sec * (0.25f + rng.nextFloat() * 0.55f)).coerceIn(0.08f, 1f)
                }
                detectedBpm = (116 + (abs(trackId.hashCode()) % 20)).toFloat()
                val (c, l) = CamelotHarmony.camelotAndLabelFor(abs(trackId.hashCode()) % 12, (trackId.hashCode() and 1) == 0)
                detectedCamelot = c; detectedMusicalKey = l
            }

            DjRgbWaveformData(
                lowBins = lowBins, midBins = midBins, highBins = highBins,
                estimatedBpm = detectedBpm, camelotKey = detectedCamelot, musicalKeyLabel = detectedMusicalKey,
                firstBeatOffsetMs = firstBeatOffsetMs, autoCueMs = autoCueMs, rmsLoudness = rmsLoudness
            )
        }

    /**
     * Real 12-Semitone Pitch-Class Chromagram via Goertzel Bank across octaves 3..5 + Krumhansl-Schmuckler Key Match!
     */
    private fun detectKeyFromChromagram(samples: FloatArray, len: Int, sr: Double): Pair<String, String> {
        val chroma = DoubleArray(12)
        val n = min(len, 12288)
        // Evaluate pitch classes C..B across octaves 3, 4, 5 (130.8Hz .. 987.8Hz)
        for (pc in 0 until 12) {
            var pcEnergy = 0.0
            for (oct in 3..5) {
                val midi = (oct + 1) * 12 + pc
                val freq = 440.0 * 2.0.pow((midi - 69) / 12.0)
                if (freq >= sr * 0.45) continue
                val w = 2.0 * PI * freq / sr
                val coeff = 2.0 * cos(w)
                var q1 = 0.0; var q2 = 0.0
                for (i in 0 until n) {
                    val q0 = coeff * q1 - q2 + samples[i]
                    q2 = q1; q1 = q0
                }
                val power = q1 * q1 + q2 * q2 - q1 * q2 * coeff
                pcEnergy += sqrt(max(0.0, power))
            }
            chroma[pc] = pcEnergy
        }

        val cMean = chroma.sum() / 12.0
        var bestPc = 9; var bestMajor = false; var bestCorr = -1e9
        for (root in 0 until 12) {
            var corrMaj = 0.0; var corrMin = 0.0
            for (k in 0 until 12) {
                val v = chroma[(root + k) % 12] - cMean
                corrMaj += v * MAJOR_PROFILE[k]
                corrMin += v * MINOR_PROFILE[k]
            }
            if (corrMaj > bestCorr) { bestCorr = corrMaj; bestPc = root; bestMajor = true }
            if (corrMin > bestCorr) { bestCorr = corrMin; bestPc = root; bestMajor = false }
        }
        return CamelotHarmony.camelotAndLabelFor(bestPc, bestMajor)
    }

    private fun autocorrelateBpm(flux: List<Float>, timesMs: List<Long>, envRateHz: Double): Pair<Float, Long> {
        val n = flux.size
        val mean = flux.sum() / n.toFloat()
        val centered = FloatArray(n) { max(0f, flux[it] - mean * 0.85f) }
        val minLag = (envRateHz * 60.0 / 168.0).toInt().coerceAtLeast(8)
        val maxLag = (envRateHz * 60.0 / 74.0).toInt().coerceAtMost(n / 2 - 1)
        if (maxLag <= minLag) return 124f to 0L

        var bestLag = minLag; var bestScore = -1.0
        for (lag in minLag..maxLag) {
            var corr = 0.0; val count = n - lag
            for (i in 0 until count) corr += centered[i] * centered[i + lag]
            val lag2 = lag * 2
            if (lag2 < n - 4) {
                var corr2 = 0.0
                for (i in 0 until (n - lag2)) corr2 += centered[i] * centered[i + lag2]
                corr += corr2 * 0.45
            }
            val bpm = (60.0 * envRateHz) / lag.toDouble()
            val prior = exp(-0.5 * ((bpm - 120.0) / 34.0).pow(2.0))
            val score = (corr / count.toDouble()) * (0.72 + 0.28 * prior)
            if (score > bestScore) { bestScore = score; bestLag = lag }
        }

        var bpm = ((60.0 * envRateHz) / bestLag.toDouble()).toFloat()
        while (bpm < 78f) bpm *= 2f
        while (bpm > 165f) bpm *= 0.5f
        val quantized = (bpm * 2f).roundToInt() / 2f

        var peakIdx = 0; var peakVal = -1f
        for (i in 0 until min(n, bestLag * 2)) {
            if (centered[i] > peakVal) { peakVal = centered[i]; peakIdx = i }
        }
        val beatMs = (60_000f / quantized.coerceIn(60f, 200f)).toLong().coerceAtLeast(250L)
        return quantized to (timesMs.getOrElse(peakIdx) { 0L } % beatMs)
    }
}

// =========================================================================
// 7. בקר דק עצמאי מלא (ExoPlayer + DSP + Auto-Cue + Auto-Gain + Macros + Loop Move)
// =========================================================================

@OptIn(UnstableApi::class)
class ProDjDeckController(
    private val context: Context,
    val deckId: DjDeckId,
    private val scope: CoroutineScope,
    recorder: ProDjMasterRecorder,
    private val sampler: ProDjSamplerEngine,
    private val mixerProvider: () -> DjMixerUiState,
    private val onTrackLoadedForHistory: (DjCrateItem) -> Unit,
    private val onStateChanged: () -> Unit
) {
    val scratchEngine = ProDjVinylScratchEngine(context, deckId, scope, recorder)
    val dsp = ProDjDeckDspProcessor(deckId, recorder, scratchEngine)

    private val _state = MutableStateFlow(DjDeckUiState(deckId = deckId, isMasterDeck = (deckId == DjDeckId.A)))
    val state: StateFlow<DjDeckUiState> = _state.asStateFlow()

    private val player: ExoPlayer
    private var brakeJob: Job? = null
    private var buildUpJob: Job? = null
    private var slipRevJob: Job? = null
    private var scratchPatternJob: Job? = null
    private var motorSpinUpJob: Job? = null
    private var tapTimes = mutableListOf<Long>()
    private var lastTickMs = System.currentTimeMillis()
    private var rollPrePositionMs = 0L; private var rollStartWallMs = 0L
    private var preScratchWasPlaying = false
    private var latchedPlayDuringCueHold = false
    private var lastAutoArmedLoopIdx = -1

    private val cuePrefs = context.applicationContext.getSharedPreferences("sonify_pro_dj_cues_v3", Context.MODE_PRIVATE)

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
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                false
            )
            .build()

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }; onStateChanged()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    val dur = player.duration.coerceAtLeast(0L)
                    if (dur > 0L) _state.update { it.copy(durationMs = dur) }
                } else if (playbackState == Player.STATE_ENDED) {
                    _state.update { it.copy(isPlaying = false) }; onStateChanged()
                }
            }
        })
    }

    fun loadTrack(item: DjCrateItem, autoPlay: Boolean = false, seekToInitialMs: Long = 0L) {
        brakeJob?.cancel(); buildUpJob?.cancel(); slipRevJob?.cancel(); scratchPatternJob?.cancel(); motorSpinUpJob?.cancel()
        scratchEngine.clearOnTrackLoad()
        lastAutoArmedLoopIdx = -1
        val savedCues = loadHotCuesForTrack(item.id)
        val savedLoops = loadSavedLoopsForTrack(item.id)
        _state.update {
            it.copy(
                track = item, isLoaded = true, isAnalyzing = true, isPlaying = false,
                positionMs = seekToInitialMs, durationMs = item.durationMs.coerceAtLeast(0L),
                mainCueMs = seekToInitialMs, hotCuesMs = savedCues, savedLoops = savedLoops,
                loopActive = false, activeRollBeats = null, pitchPercent = 0f, semitoneShift = 0,
                isSyncActive = false, isBuildUpRunning = false, waveform = null, autoGainMultiplier = 1.0f
            )
        }
        dsp.autoGainMult = 1.0f
        applyPlaybackSpeed()

        player.stop()
        player.setMediaItem(MediaItem.fromUri(item.uri))
        player.prepare()
        if (seekToInitialMs > 0L) player.seekTo(seekToInitialMs)
        if (autoPlay) player.play() else player.pause()
        onTrackLoadedForHistory(item)

        scope.launch {
            val wf = ProDjTrackAnalyzer.analyzeTrack(context, item.uri, item.id, item.durationMs)
            val mx = mixerProvider()
            // Normalize towards club target RMS (~0.24) safely clamped to 0.70..1.45
            val agMult = if (mx.autoGainEnabled) (0.24f / wf.rmsLoudness.coerceIn(0.07f, 0.55f)).coerceIn(0.70f, 1.45f) else 1.0f
            dsp.autoGainMult = agMult
            dsp.deckBpm = wf.estimatedBpm

            val useAutoCue = mx.autoCueSkipSilence && seekToInitialMs == 0L && wf.autoCueMs in 120L..12_000L && !player.isPlaying
            if (useAutoCue) player.seekTo(wf.autoCueMs)
            scratchEngine.primeWindowAround(item.uri, if (useAutoCue) wf.autoCueMs else seekToInitialMs)

            _state.update { cur ->
                if (cur.track?.id == item.id) {
                    cur.copy(
                        isAnalyzing = false, waveform = wf, baseBpm = wf.estimatedBpm,
                        effectiveBpm = wf.estimatedBpm * (1f + cur.pitchPercent),
                        camelotKey = wf.camelotKey, musicalKeyLabel = wf.musicalKeyLabel,
                        beatGridOffsetMs = wf.firstBeatOffsetMs,
                        autoGainMultiplier = agMult,
                        mainCueMs = if (useAutoCue) wf.autoCueMs else cur.mainCueMs,
                        positionMs = if (useAutoCue) wf.autoCueMs else cur.positionMs
                    )
                } else cur
            }
            onStateChanged()
        }
    }

    fun refreshAutoGain(enabled: Boolean) {
        val wf = _state.value.waveform
        val mult = if (enabled && wf != null) (0.24f / wf.rmsLoudness.coerceIn(0.07f, 0.55f)).coerceIn(0.70f, 1.45f) else 1.0f
        dsp.autoGainMult = mult
        _state.update { it.copy(autoGainMultiplier = mult) }
    }

    fun loadCloneFrom(source: DjDeckUiState) {
        val trk = source.track ?: return
        brakeJob?.cancel(); buildUpJob?.cancel()
        _state.update {
            it.copy(
                track = trk, isLoaded = true, isAnalyzing = false, isPlaying = source.isPlaying,
                positionMs = source.positionMs, durationMs = source.durationMs,
                baseBpm = source.baseBpm, effectiveBpm = source.effectiveBpm,
                camelotKey = source.camelotKey, musicalKeyLabel = source.musicalKeyLabel,
                beatGridOffsetMs = source.beatGridOffsetMs, pitchPercent = source.pitchPercent,
                pitchRange = source.pitchRange, keyLockEnabled = source.keyLockEnabled,
                semitoneShift = source.semitoneShift, mainCueMs = source.mainCueMs,
                hotCuesMs = source.hotCuesMs, savedLoops = source.savedLoops,
                waveform = source.waveform, autoGainMultiplier = source.autoGainMultiplier,
                loopActive = false, activeRollBeats = null
            )
        }
        dsp.deckBpm = source.effectiveBpm; dsp.autoGainMult = source.autoGainMultiplier
        applyPlaybackSpeed()
        player.stop(); player.setMediaItem(MediaItem.fromUri(trk.uri)); player.prepare()
        player.seekTo(source.positionMs.coerceAtLeast(0L))
        if (source.isPlaying) player.play() else player.pause()
        onStateChanged()
    }

    fun togglePlayPause() {
        if (!_state.value.isLoaded) return
        brakeJob?.cancel()
        if (_state.value.isCuePreviewHolding) {
            latchedPlayDuringCueHold = true
            _state.update { it.copy(isCuePreviewHolding = false, isPlaying = true) }
            return
        }
        if (player.isPlaying) player.pause()
        else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0L)
            applyPlaybackSpeed(); player.play()
        }
    }

    fun play() { if (!_state.value.isLoaded) return; brakeJob?.cancel(); applyPlaybackSpeed(); player.play() }
    fun pause() { brakeJob?.cancel(); player.pause() }

    fun onCueButtonDown() {
        val cur = _state.value; if (!cur.isLoaded) return
        brakeJob?.cancel(); latchedPlayDuringCueHold = false
        if (player.isPlaying) {
            player.pause(); player.seekTo(cur.mainCueMs)
            _state.update { it.copy(positionMs = cur.mainCueMs, isPlaying = false, isCuePreviewHolding = false) }
            return
        }
        val pos = player.currentPosition.coerceAtLeast(0L)
        if (abs(pos - cur.mainCueMs) > 150L) {
            _state.update { it.copy(mainCueMs = quantizeMsIfEnabled(pos), isCuePreviewHolding = false) }
        } else {
            player.seekTo(cur.mainCueMs); applyPlaybackSpeed(); player.play()
            _state.update { it.copy(isCuePreviewHolding = true) }
        }
    }

    fun onCueButtonUp() {
        val cur = _state.value; if (!cur.isCuePreviewHolding) return
        if (latchedPlayDuringCueHold) {
            latchedPlayDuringCueHold = false; _state.update { it.copy(isCuePreviewHolding = false) }; return
        }
        player.pause(); player.seekTo(cur.mainCueMs)
        _state.update { it.copy(positionMs = cur.mainCueMs, isPlaying = false, isCuePreviewHolding = false) }
    }

    fun seekToMs(ms: Long) {
        if (!_state.value.isLoaded) return
        val dur = _state.value.durationMs.coerceAtLeast(player.duration.coerceAtLeast(1L))
        val clamped = ms.coerceIn(0L, dur)
        player.seekTo(clamped); _state.update { it.copy(positionMs = clamped) }
        if (!scratchEngine.isScratching) {
            _state.value.track?.uri?.let { scratchEngine.primeWindowAround(it, clamped) }
        }
    }

    fun seekToFraction(fraction: Float) {
        val dur = _state.value.durationMs.coerceAtLeast(player.duration.coerceAtLeast(0L))
        if (dur > 0L) seekToMs((fraction.coerceIn(0f, 1f) * dur).toLong())
    }

    fun toggleQuantize() { _state.update { it.copy(quantizeEnabled = !it.quantizeEnabled) } }

    private fun quantizeMsIfEnabled(rawMs: Long): Long {
        val cur = _state.value; if (!cur.quantizeEnabled) return rawMs
        val beatMs = beatDurationMs(); if (beatMs <= 120L) return rawMs
        val rel = rawMs - cur.beatGridOffsetMs
        return (((rel.toDouble() / beatMs.toDouble()).roundToInt() * beatMs) + cur.beatGridOffsetMs).coerceIn(0L, cur.durationMs.coerceAtLeast(rawMs))
    }

    // --- Hot Cues, Pitch Play, Slicer, Saved Loops & Active Loop Auto-Arm ---
    fun triggerHotCue(slot: Int) {
        if (!_state.value.isLoaded || slot !in 0..7) return
        val existing = _state.value.hotCuesMs[slot]
        if (existing == null) {
            val pos = quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L))
            val updated = _state.value.hotCuesMs.toMutableList().apply { this[slot] = pos }
            _state.update { it.copy(hotCuesMs = updated, activePitchCueSlot = slot) }
            _state.value.track?.id?.let { saveHotCuesForTrack(it, updated) }
        } else {
            player.seekTo(existing); if (!player.isPlaying) { applyPlaybackSpeed(); player.play() }
            _state.update { it.copy(positionMs = existing, activePitchCueSlot = slot) }
        }
    }

    fun clearHotCue(slot: Int) {
        if (slot !in 0..7) return
        val updated = _state.value.hotCuesMs.toMutableList().apply { this[slot] = null }
        _state.update { it.copy(hotCuesMs = updated) }
        _state.value.track?.id?.let { saveHotCuesForTrack(it, updated) }
    }

    fun triggerPitchPlayPad(semitoneOffset: Int) {
        val cur = _state.value; if (!cur.isLoaded) return
        val cuePos = cur.hotCuesMs.getOrNull(cur.activePitchCueSlot) ?: cur.hotCuesMs.firstOrNull { it != null } ?: cur.mainCueMs
        setSemitoneShift(semitoneOffset); player.seekTo(cuePos); if (!player.isPlaying) player.play()
        _state.update { it.copy(positionMs = cuePos) }
    }

    fun triggerSlicePad(sliceIdx: Int) {
        val cur = _state.value; if (!cur.isLoaded || sliceIdx !in 0..7) return
        val beatMs = beatDurationMs(); val phraseMs = beatMs * 8L
        val pos = player.currentPosition.coerceAtLeast(0L)
        val phraseStart = (((pos - cur.beatGridOffsetMs).coerceAtLeast(0L)) / phraseMs) * phraseMs + cur.beatGridOffsetMs
        seekToMs((phraseStart + sliceIdx * beatMs).coerceIn(0L, cur.durationMs.coerceAtLeast(1L)))
        if (!player.isPlaying) play()
    }

    fun triggerSavedLoop(slot: Int) {
        val cur = _state.value; if (!cur.isLoaded || slot !in 0..7) return
        val existing = cur.savedLoops[slot]
        if (existing == null) {
            val start = if (cur.loopActive) cur.loopStartMs else quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L))
            val beats = if (cur.loopActive) cur.loopBeats else 4f
            val end = if (cur.loopActive) cur.loopEndMs else (start + (beatDurationMs() * beats).toLong()).coerceAtMost(cur.durationMs.coerceAtLeast(start + 200L))
            val saved = DjSavedLoop(start, end, beats, autoArm = false)
            val updated = cur.savedLoops.toMutableList().apply { this[slot] = saved }
            _state.update { it.copy(savedLoops = updated, loopActive = true, loopStartMs = start, loopEndMs = end, loopBeats = beats) }
            cur.track?.id?.let { saveSavedLoopsForTrack(it, updated) }
        } else {
            _state.update { it.copy(loopActive = true, loopStartMs = existing.startMs, loopEndMs = existing.endMs, loopBeats = existing.beats, lastLoopStartMs = existing.startMs, lastLoopEndMs = existing.endMs) }
            seekToMs(existing.startMs); if (!player.isPlaying) play()
        }
    }

    fun toggleSavedLoopAutoArm(slot: Int) {
        val cur = _state.value; if (slot !in 0..7) return
        val existing = cur.savedLoops[slot] ?: return
        val updated = cur.savedLoops.toMutableList().apply { this[slot] = existing.copy(autoArm = !existing.autoArm) }
        _state.update { it.copy(savedLoops = updated) }
        cur.track?.id?.let { saveSavedLoopsForTrack(it, updated) }
    }

    fun clearSavedLoop(slot: Int) {
        if (slot !in 0..7) return
        val updated = _state.value.savedLoops.toMutableList().apply { this[slot] = null }
        _state.update { it.copy(savedLoops = updated) }
        _state.value.track?.id?.let { saveSavedLoopsForTrack(it, updated) }
    }

    // --- 1-Tap Pro Club Macros: 4-Bar Build-Up, Drop Cut, Echo Out Stop, Slip Reverse ---
    fun triggerFourBarBuildUpMacro() {
        val cur = _state.value; if (!cur.isLoaded || cur.isBuildUpRunning) return
        buildUpJob?.cancel()
        val origFilter = cur.filterValue; val origFx = cur.fxType; val origWet = cur.fxWetDry
        _state.update { it.copy(isBuildUpRunning = true) }
        buildUpJob = scope.launch {
            if (!player.isPlaying) play()
            val beatMs = beatDurationMs().coerceIn(280L, 750L)
            val totalMs = beatMs * 8L // 2-Bar punchy club build-up
            val steps = 32
            val stepDelay = totalMs / steps
            setFxType(DjFxType.REVERB)
            sampler.triggerPad(DjSamplerPad.RISER, 0.75f)
            for (i in 1..steps) {
                val t = i.toFloat() / steps.toFloat()
                setFilter(0.08f + t * 0.78f)
                setFxWetDry(0.15f + t * 0.72f)
                if (i == steps - 6 || i == steps - 4 || i == steps - 2) {
                    sampler.triggerPad(DjSamplerPad.SNARE_SNAP, 0.85f)
                }
                delay(stepDelay)
            }
            // DROP ON BEAT 1!
            setFilter(origFilter); setFxType(origFx); setFxWetDry(origWet)
            sampler.triggerPad(DjSamplerPad.SUB_DROP, 0.95f)
            _state.update { it.copy(isBuildUpRunning = false) }
        }
    }

    fun triggerDropCutMacro() {
        if (!_state.value.isLoaded) return
        scope.launch {
            dsp.momentaryTransformCut = true
            delay(beatDurationMs().coerceIn(220L, 650L))
            dsp.momentaryTransformCut = false
            sampler.triggerPad(DjSamplerPad.IMPACT_BOOM, 0.92f)
        }
    }

    fun triggerEchoOutStop() {
        if (!_state.value.isLoaded) return
        scope.launch {
            setFxType(DjFxType.HPF_ECHO); setFxBeatDivision(0.5f); setFxWetDry(0.85f); setFxFreeze(true)
            delay(beatDurationMs() * 2L)
            pause()
            delay(beatDurationMs() * 2L)
            setFxFreeze(false); setFxType(DjFxType.NONE)
        }
    }

    fun onSlipReverseHold(active: Boolean) {
        if (!_state.value.isLoaded) return
        if (active) {
            slipRevJob?.cancel(); brakeJob?.cancel(); scratchPatternJob?.cancel()
            val wasPlaying = player.isPlaying
            val startPos = player.currentPosition.coerceAtLeast(0L)
            val wallStart = System.currentTimeMillis()
            val mx = mixerProvider()
            if (wasPlaying) player.pause()
            scratchEngine.startScratch(startPos, DjVinylScratchMode.FULL, dsp.finalMixGain.coerceAtLeast(0.45f), mx.vinylNeedleTexture)
            scratchEngine.setDirectVelocity(-1.05f, cutMuted = false)
            _state.update { it.copy(isSlipReverseHolding = true, isScratchAudioActive = true, scratchVelocity = -1.05f, slipGhostPositionMs = startPos) }
            slipRevJob = scope.launch {
                while (isActive && _state.value.isSlipReverseHolding) {
                    val estPos = scratchEngine.estimatedTrackPositionMs(_state.value.durationMs)
                    _state.update { it.copy(positionMs = estPos, jogAngleDeg = (it.jogAngleDeg - 14f) % 360f) }
                    delay(30L)
                }
                scratchEngine.stopScratch()
                val elapsed = ((System.currentTimeMillis() - wallStart) * (1f + _state.value.pitchPercent)).toLong()
                val resumePos = (startPos + elapsed).coerceIn(0L, _state.value.durationMs.coerceAtLeast(1L))
                player.seekTo(resumePos)
                _state.update { it.copy(positionMs = resumePos, isScratchAudioActive = false, scratchVelocity = 0f) }
                if (wasPlaying) { applyPlaybackSpeed(); player.play() }
            }
        } else {
            _state.update { it.copy(isSlipReverseHolding = false) }
        }
    }

    fun triggerInstantToneFx(padIdx: Int, active: Boolean) {
        if (!_state.value.isLoaded) return
        when (padIdx) {
            0 -> if (active) { setFxType(DjFxType.ECHO); setFxWetDry(0.82f); setFxFreeze(true) } else { setFxFreeze(false); setFxType(DjFxType.NONE) }
            1 -> if (active) triggerVinylBrake()
            2 -> if (active) triggerBackspin()
            3 -> if (active) { setFxType(DjFxType.REVERB); setFxWetDry(0.85f); setFilter(0.62f) } else { setFxType(DjFxType.NONE); setFilter(0f) }
            4 -> dsp.momentaryTransformCut = active
            5 -> if (active) startLoopRoll(0.125f) else stopLoopRoll()
            6 -> if (active) { setFxType(DjFxType.FLANGER); setFxWetDry(0.88f); setFxXY(0.75f, 0.85f) } else { setFxType(DjFxType.NONE) }
            7 -> if (active) { setFxType(DjFxType.PITCH_ECHO); setFxWetDry(0.82f); setFxXY(0.65f, 0.78f) } else { setFxType(DjFxType.NONE) }
        }
    }

    private fun saveHotCuesForTrack(trackId: String, cues: List<Long?>) {
        val arr = JSONArray(); cues.forEach { arr.put(it ?: -1L) }
        cuePrefs.edit().putString("hc_$trackId", arr.toString()).apply()
    }

    private fun loadHotCuesForTrack(trackId: String): List<Long?> {
        val raw = cuePrefs.getString("hc_$trackId", null) ?: return List(8) { null }
        return runCatching {
            val arr = JSONArray(raw); List(8) { idx -> arr.optLong(idx, -1L).takeIf { it >= 0L } }
        }.getOrElse { List(8) { null } }
    }

    private fun saveSavedLoopsForTrack(trackId: String, loops: List<DjSavedLoop?>) {
        val arr = JSONArray()
        loops.forEach { lp ->
            if (lp == null) arr.put(JSONObject.NULL)
            else arr.put(JSONObject().put("s", lp.startMs).put("e", lp.endMs).put("b", lp.beats.toDouble()).put("a", lp.autoArm))
        }
        cuePrefs.edit().putString("sl_$trackId", arr.toString()).apply()
    }

    private fun loadSavedLoopsForTrack(trackId: String): List<DjSavedLoop?> {
        val raw = cuePrefs.getString("sl_$trackId", null) ?: return List(8) { null }
        return runCatching {
            val arr = JSONArray(raw)
            List(8) { idx ->
                val o = arr.optJSONObject(idx) ?: return@List null
                DjSavedLoop(o.optLong("s"), o.optLong("e"), o.optDouble("b", 4.0).toFloat(), o.optBoolean("a", false))
            }
        }.getOrElse { List(8) { null } }
    }

    // --- Loops, Loop Move, Reloop, Beat Jump & Loop Roll ---
    fun beatDurationMs(): Long = (60_000f / _state.value.effectiveBpm.coerceIn(55f, 220f)).toLong().coerceAtLeast(180L)

    fun toggleAutoLoop(beats: Float) {
        if (!_state.value.isLoaded) return
        val cur = _state.value
        if (cur.loopActive && cur.loopBeats == beats) { exitLoop(); return }
        val start = quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L))
        val lenMs = (beatDurationMs() * beats).toLong().coerceAtLeast(60L)
        val end = (start + lenMs).coerceAtMost(cur.durationMs.coerceAtLeast(start + lenMs))
        _state.update { it.copy(loopActive = true, loopStartMs = start, loopEndMs = end, lastLoopStartMs = start, lastLoopEndMs = end, loopBeats = beats, slipGhostPositionMs = start) }
    }

    fun moveLoop(direction: Int) {
        val cur = _state.value; if (!cur.loopActive) return
        val len = (cur.loopEndMs - cur.loopStartMs).coerceAtLeast(60L)
        val dur = cur.durationMs.coerceAtLeast(cur.loopEndMs)
        val newStart = (cur.loopStartMs + direction * len).coerceIn(0L, (dur - len).coerceAtLeast(0L))
        val newEnd = (newStart + len).coerceAtMost(dur)
        _state.update { it.copy(loopStartMs = newStart, loopEndMs = newEnd, lastLoopStartMs = newStart, lastLoopEndMs = newEnd) }
        seekToMs(newStart)
    }

    fun reloopLast() {
        val cur = _state.value; if (cur.lastLoopEndMs <= cur.lastLoopStartMs + 60L) return
        _state.update { it.copy(loopActive = true, loopStartMs = cur.lastLoopStartMs, loopEndMs = cur.lastLoopEndMs) }
        seekToMs(cur.lastLoopStartMs)
    }

    fun setLoopIn() { _state.update { it.copy(loopStartMs = quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L)), loopActive = false) } }

    fun setLoopOut() {
        val pos = quantizeMsIfEnabled(player.currentPosition.coerceAtLeast(0L))
        val start = _state.value.loopStartMs
        if (pos > start + 60L) _state.update { it.copy(loopEndMs = pos, lastLoopStartMs = start, lastLoopEndMs = pos, loopActive = true, slipGhostPositionMs = pos) }
    }

    fun halveLoop() {
        val cur = _state.value; if (!cur.loopActive) return
        val len = ((cur.loopEndMs - cur.loopStartMs) / 2L).coerceAtLeast(45L)
        _state.update { it.copy(loopEndMs = cur.loopStartMs + len, lastLoopEndMs = cur.loopStartMs + len, loopBeats = (cur.loopBeats * 0.5f).coerceAtLeast(0.03125f)) }
    }

    fun doubleLoop() {
        val cur = _state.value; if (!cur.loopActive) return
        val len = ((cur.loopEndMs - cur.loopStartMs) * 2L).coerceAtMost(64_000L)
        val newEnd = (cur.loopStartMs + len).coerceAtMost(cur.durationMs.coerceAtLeast(cur.loopStartMs + len))
        _state.update { it.copy(loopEndMs = newEnd, lastLoopEndMs = newEnd, loopBeats = (cur.loopBeats * 2f).coerceAtMost(32f)) }
    }

    fun exitLoop() {
        val cur = _state.value; if (!cur.loopActive) return
        _state.update { it.copy(loopActive = false) }
        if (cur.slipMode && cur.slipGhostPositionMs > 0L) seekToMs(cur.slipGhostPositionMs)
    }

    fun beatJump(beats: Float) { if (_state.value.isLoaded) seekToMs(player.currentPosition + (beatDurationMs() * beats).toLong()) }

    fun startLoopRoll(beats: Float) {
        if (!_state.value.isLoaded) return
        val nowPos = player.currentPosition.coerceAtLeast(0L)
        rollPrePositionMs = nowPos; rollStartWallMs = System.currentTimeMillis()
        _state.update { it.copy(activeRollBeats = beats, loopActive = true, loopStartMs = nowPos, loopEndMs = nowPos + (beatDurationMs() * beats).toLong().coerceAtLeast(45L), loopBeats = beats) }
    }

    fun stopLoopRoll() {
        val cur = _state.value; if (cur.activeRollBeats == null) return
        val elapsed = ((System.currentTimeMillis() - rollStartWallMs) * (1f + cur.pitchPercent)).toLong()
        _state.update { it.copy(activeRollBeats = null, loopActive = false) }
        seekToMs((rollPrePositionMs + elapsed).coerceIn(0L, cur.durationMs.coerceAtLeast(1L)))
    }

    // --- Pitch, Tempo, Key Lock, Key Sync, Tap BPM & Sync ---
    fun setPitchPercent(percent: Float) {
        val maxP = _state.value.pitchRange.maxPercent
        val clamped = percent.coerceIn(-maxP, maxP)
        _state.update {
            val eff = it.baseBpm * (1f + clamped); dsp.deckBpm = eff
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

    fun toggleKeyLock() { _state.update { it.copy(keyLockEnabled = !it.keyLockEnabled) }; applyPlaybackSpeed() }
    fun setSemitoneShift(semitones: Int) { _state.update { it.copy(semitoneShift = semitones.coerceIn(-12, 12)) }; applyPlaybackSpeed() }

    fun setPitchBend(delta: Float) {
        if (!_state.value.isLoaded) return
        val speed = (1f + _state.value.pitchPercent + delta).coerceIn(0.25f, 2.5f)
        player.playbackParameters = PlaybackParameters(speed, computePitchParam(speed))
    }

    fun releasePitchBend() { applyPlaybackSpeed() }

    fun tapBpm() {
        val now = System.currentTimeMillis()
        if (tapTimes.isNotEmpty() && now - tapTimes.last() > 2200L) tapTimes.clear()
        tapTimes.add(now); if (tapTimes.size > 6) tapTimes.removeAt(0)
        if (tapTimes.size >= 2) {
            var sum = 0L; for (i in 1 until tapTimes.size) sum += (tapTimes[i] - tapTimes[i - 1])
            val avgMs = sum.toFloat() / (tapTimes.size - 1)
            if (avgMs > 250f) {
                val rounded = ((60_000f / avgMs).coerceIn(60f, 200f) * 2f).roundToInt() / 2f
                _state.update {
                    dsp.deckBpm = rounded
                    it.copy(baseBpm = rounded / (1f + it.pitchPercent).coerceAtLeast(0.2f), effectiveBpm = rounded)
                }
            }
        }
    }

    fun scaleBpm(factor: Float) {
        _state.update {
            val newBase = (it.baseBpm * factor).coerceIn(55f, 220f)
            val newEff = newBase * (1f + it.pitchPercent); dsp.deckBpm = newEff
            it.copy(baseBpm = newBase, effectiveBpm = newEff)
        }
    }

    fun nudgeBeatGrid(deltaMs: Long) { _state.update { it.copy(beatGridOffsetMs = it.beatGridOffsetMs + deltaMs) } }
    fun setBeatGridDownbeatHere() { _state.update { it.copy(beatGridOffsetMs = player.currentPosition.coerceAtLeast(0L) % beatDurationMs()) } }

    fun syncToBpmAndPhase(targetBpm: Float, targetBeatPhaseFraction: Float) {
        val cur = _state.value; if (!cur.isLoaded || cur.baseBpm <= 10f) return
        val neededPitch = ((targetBpm / cur.baseBpm) - 1f).coerceIn(-0.80f, 0.80f)
        val neededRange = when {
            abs(neededPitch) <= 0.08f -> DjPitchRange.PCT_8
            abs(neededPitch) <= 0.16f -> DjPitchRange.PCT_16
            abs(neededPitch) <= 0.50f -> DjPitchRange.PCT_50
            else -> DjPitchRange.WIDE
        }
        val eff = cur.baseBpm * (1f + neededPitch); dsp.deckBpm = eff
        _state.update { it.copy(pitchRange = neededRange, pitchPercent = neededPitch, effectiveBpm = eff, isSyncActive = true) }
        applyPlaybackSpeed()

        val beatMs = (60_000f / eff.coerceIn(55f, 220f)).toLong().coerceAtLeast(200L)
        val pos = player.currentPosition.coerceAtLeast(0L)
        val curPhase = ((pos - cur.beatGridOffsetMs) % beatMs).toFloat() / beatMs.toFloat()
        var diff = targetBeatPhaseFraction - curPhase
        if (diff > 0.5f) diff -= 1f; if (diff < -0.5f) diff += 1f
        val shiftMs = (diff * beatMs).toLong()
        if (abs(shiftMs) in 12L..(beatMs / 2L)) seekToMs(pos + shiftMs)
    }

    fun currentBeatPhaseFraction(): Float {
        val beatMs = beatDurationMs().toFloat()
        return (((player.currentPosition - _state.value.beatGridOffsetMs).coerceAtLeast(0L) % beatMs.toLong()).toFloat() / beatMs).coerceIn(0f, 1f)
    }

    private fun computePitchParam(speed: Float): Float {
        val semiFactor = 2.0.pow(_state.value.semitoneShift / 12.0).toFloat()
        return if (_state.value.keyLockEnabled) semiFactor.coerceIn(0.5f, 2.0f) else (speed * semiFactor).coerceIn(0.35f, 2.2f)
    }

    private fun applyPlaybackSpeed() {
        val speed = (1f + _state.value.pitchPercent).coerceIn(0.20f, 2.20f)
        player.playbackParameters = PlaybackParameters(speed, computePitchParam(speed))
    }

    // --- Jog Wheel REAL Vinyl Scratch / Nudge / Variable-Torque Vinyl Brake / Backspin ---
    fun onJogTouchStart() {
        if (!_state.value.isLoaded) return
        brakeJob?.cancel(); scratchPatternJob?.cancel(); motorSpinUpJob?.cancel()
        preScratchWasPlaying = player.isPlaying
        val posNow = player.currentPosition.coerceAtLeast(0L)
        val mx = mixerProvider()
        val scratchActive = _state.value.vinylMode && mx.vinylScratchMode != DjVinylScratchMode.OFF
        _state.update {
            it.copy(
                isTouchingJog = true,
                slipGhostPositionMs = posNow,
                isScratchAudioActive = scratchActive,
                scratchVelocity = 0f
            )
        }
        if (_state.value.vinylMode) {
            if (player.isPlaying) player.pause()
            if (scratchActive) {
                scratchEngine.startScratch(
                    trackPosMs = posNow,
                    mode = mx.vinylScratchMode,
                    initialGain = dsp.finalMixGain.coerceAtLeast(0.50f),
                    texture = mx.vinylNeedleTexture
                )
            }
        }
    }

    fun onJogRotateDelta(angleDeltaDeg: Float) {
        if (!_state.value.isLoaded) return
        val mx = mixerProvider()
        val sens = mx.jogSensitivity.coerceIn(0.5f, 2.0f)
        _state.update { it.copy(jogAngleDeg = (it.jogAngleDeg + angleDeltaDeg) % 360f) }
        if (_state.value.vinylMode) {
            if (scratchEngine.isScratching) {
                scratchEngine.outputGain = dsp.finalMixGain.coerceAtLeast(0.50f)
                scratchEngine.faderCutGate = dsp.momentaryTransformCut
                scratchEngine.applyPlatterDelta(angleDeltaDeg, sens)
                val estPos = scratchEngine.estimatedTrackPositionMs(_state.value.durationMs)
                _state.update { it.copy(positionMs = estPos, scratchVelocity = scratchEngine.targetVelocity) }
            } else {
                seekToMs(player.currentPosition + (angleDeltaDeg * 5.0f * sens).toLong())
            }
        } else {
            setPitchBend((angleDeltaDeg * 0.015f * sens).coerceIn(-0.18f, 0.18f))
        }
    }

    fun onJogTouchEnd() {
        val cur = _state.value
        val mx = mixerProvider()
        val finalPosMs = if (scratchEngine.isScratching) {
            val est = scratchEngine.estimatedTrackPositionMs(cur.durationMs)
            scratchEngine.stopScratch()
            est
        } else cur.positionMs

        _state.update {
            it.copy(
                isTouchingJog = false,
                isScratchAudioActive = false,
                scratchVelocity = 0f,
                positionMs = finalPosMs
            )
        }
        if (cur.vinylMode) {
            val resumeTarget = if (cur.slipMode && preScratchWasPlaying && cur.slipGhostPositionMs > 0L) {
                cur.slipGhostPositionMs
            } else finalPosMs
            player.seekTo(resumeTarget.coerceIn(0L, cur.durationMs.coerceAtLeast(1L)))
            cur.track?.uri?.let { scratchEngine.primeWindowAround(it, resumeTarget) }
            if (preScratchWasPlaying) {
                if (mx.motorStartTorque) {
                    // Authentic Technics direct-drive motor spin-up catch!
                    motorSpinUpJob?.cancel()
                    motorSpinUpJob = scope.launch {
                        val targetSp = (1f + _state.value.pitchPercent).coerceIn(0.25f, 2.2f)
                        player.playbackParameters = PlaybackParameters((targetSp * 0.55f).coerceAtLeast(0.25f), computePitchParam(targetSp * 0.55f))
                        player.play()
                        for (st in 1..5) {
                            delay(28L)
                            val frac = 0.55f + (st / 5f) * 0.45f
                            val sp = (targetSp * frac).coerceIn(0.25f, 2.2f)
                            player.playbackParameters = PlaybackParameters(sp, computePitchParam(sp))
                        }
                        applyPlaybackSpeed()
                    }
                } else {
                    applyPlaybackSpeed()
                    player.play()
                }
            }
        } else {
            releasePitchBend()
        }
    }

    /**
     * ביצוע 8 תבניות סקראץ' מקצועיות אמיתיות על אודיו השיר (Baby / Chirp / Transform / Flare / Drag / Tear / Uzi / Backspin)!
     */
    fun triggerAutoScratchPattern(pattern: DjAutoScratchPattern) {
        if (!_state.value.isLoaded) return
        if (pattern == DjAutoScratchPattern.BACKSPIN) {
            triggerBackspin()
            return
        }
        scratchPatternJob?.cancel(); brakeJob?.cancel(); motorSpinUpJob?.cancel()
        val wasPlaying = player.isPlaying
        val startPos = player.currentPosition.coerceAtLeast(0L)
        val wallStart = System.currentTimeMillis()
        val mx = mixerProvider()
        val beatMs = beatDurationMs().coerceIn(280L, 700L)

        scratchPatternJob = scope.launch {
            if (wasPlaying) player.pause()
            scratchEngine.startScratch(startPos, DjVinylScratchMode.FULL, dsp.finalMixGain.coerceAtLeast(0.65f), mx.vinylNeedleTexture)
            _state.update { it.copy(isScratchAudioActive = true, activeScratchPattern = pattern, slipGhostPositionMs = startPos) }

            // Each step: Triple(velocity, durationMs, faderMuted)
            val steps: List<Triple<Float, Long, Boolean>> = when (pattern) {
                DjAutoScratchPattern.BABY -> listOf(
                    Triple(2.1f, beatMs / 4, false), Triple(-2.3f, beatMs / 4, false),
                    Triple(2.4f, beatMs / 4, false), Triple(-2.5f, beatMs / 4, false),
                    Triple(2.6f, beatMs / 3, false), Triple(-3.0f, beatMs / 3, false)
                )
                DjAutoScratchPattern.CHIRP -> listOf(
                    Triple(3.2f, 95L, false), Triple(3.2f, 45L, true),
                    Triple(-3.4f, 95L, false), Triple(-3.4f, 45L, true),
                    Triple(3.5f, 90L, false), Triple(3.5f, 40L, true),
                    Triple(-3.6f, 110L, false)
                )
                DjAutoScratchPattern.TRANSFORM -> listOf(
                    Triple(-1.6f, 65L, false), Triple(-1.6f, 55L, true),
                    Triple(-1.6f, 65L, false), Triple(-1.6f, 55L, true),
                    Triple(1.8f, 65L, false), Triple(1.8f, 55L, true),
                    Triple(1.8f, 70L, false), Triple(-2.4f, 110L, false)
                )
                DjAutoScratchPattern.FLARE -> listOf(
                    Triple(2.4f, 75L, false), Triple(2.4f, 35L, true), Triple(2.4f, 75L, false),
                    Triple(-2.6f, 75L, false), Triple(-2.6f, 35L, true), Triple(-2.6f, 80L, false),
                    Triple(2.8f, 90L, false), Triple(-3.0f, 110L, false)
                )
                DjAutoScratchPattern.REVERSE_DRAG -> listOf(
                    Triple(-0.65f, 220L, false), Triple(-1.15f, 260L, false), Triple(-1.85f, 240L, false), Triple(-0.45f, 140L, false)
                )
                DjAutoScratchPattern.TEAR -> listOf(
                    Triple(2.4f, 140L, false), Triple(-1.8f, 95L, false), Triple(0f, 55L, false),
                    Triple(-2.4f, 120L, false), Triple(2.6f, 130L, false), Triple(-2.0f, 100L, false)
                )
                DjAutoScratchPattern.UZI -> List(10) { idx ->
                    Triple(if (idx % 2 == 0) 3.4f else -3.6f, 52L, false)
                }
                DjAutoScratchPattern.BACKSPIN -> emptyList()
            }

            for ((vel, durStep, cut) in steps) {
                scratchEngine.setDirectVelocity(vel, cutMuted = cut)
                val subSteps = (durStep / 22L).toInt().coerceAtLeast(1)
                val subWait = durStep / subSteps
                for (s in 0 until subSteps) {
                    val estPos = scratchEngine.estimatedTrackPositionMs(_state.value.durationMs)
                    _state.update {
                        it.copy(
                            positionMs = estPos,
                            scratchVelocity = vel,
                            jogAngleDeg = (it.jogAngleDeg + vel * 9.5f) % 360f
                        )
                    }
                    delay(subWait)
                }
            }

            val finalPos = scratchEngine.estimatedTrackPositionMs(_state.value.durationMs)
            scratchEngine.stopScratch()
            val targetPos = if (_state.value.slipMode && wasPlaying) {
                (startPos + ((System.currentTimeMillis() - wallStart) * (1f + _state.value.pitchPercent)).toLong())
                    .coerceIn(0L, _state.value.durationMs.coerceAtLeast(1L))
            } else finalPos
            player.seekTo(targetPos)
            _state.update { it.copy(positionMs = targetPos, isScratchAudioActive = false, scratchVelocity = 0f, activeScratchPattern = null) }
            if (wasPlaying) { applyPlaybackSpeed(); player.play() }
        }
    }

    fun triggerVinylBrake() {
        if (!_state.value.isLoaded || !player.isPlaying) return
        brakeJob?.cancel()
        val totalMs = mixerProvider().vinylBrakeSpeed.durationMs
        brakeJob = scope.launch {
            val startSpeed = (1f + _state.value.pitchPercent).coerceIn(0.4f, 2.0f)
            val steps = 16; val stepDelay = (totalMs / steps).coerceAtLeast(14L)
            for (i in 1..steps) {
                val frac = 1f - (i.toFloat() / steps.toFloat())
                val sp = (startSpeed * frac * frac).coerceAtLeast(0.12f)
                player.playbackParameters = PlaybackParameters(sp, sp)
                _state.update { it.copy(jogAngleDeg = (it.jogAngleDeg + sp * 9f) % 360f) }
                delay(stepDelay)
            }
            player.pause(); applyPlaybackSpeed()
        }
    }

    fun triggerBackspin() {
        if (!_state.value.isLoaded) return
        brakeJob?.cancel(); scratchPatternJob?.cancel(); motorSpinUpJob?.cancel()
        val wasPlaying = player.isPlaying
        val startPos = player.currentPosition.coerceAtLeast(0L)
        val mx = mixerProvider()
        brakeJob = scope.launch {
            if (wasPlaying) player.pause()
            scratchEngine.startScratch(startPos, DjVinylScratchMode.FULL, dsp.finalMixGain.coerceAtLeast(0.75f), mx.vinylNeedleTexture)
            _state.update { it.copy(isScratchAudioActive = true, activeScratchPattern = DjAutoScratchPattern.BACKSPIN) }
            val steps = 22
            for (i in 0 until steps) {
                val frac = 1f - (i.toFloat() / steps.toFloat())
                val vel = -(0.55f + 5.2f * frac * frac)
                scratchEngine.setDirectVelocity(vel, cutMuted = false)
                val estPos = scratchEngine.estimatedTrackPositionMs(_state.value.durationMs)
                _state.update {
                    it.copy(
                        positionMs = estPos,
                        scratchVelocity = vel,
                        jogAngleDeg = (it.jogAngleDeg + vel * 16f) % 360f
                    )
                }
                delay(28L)
            }
            val endPos = scratchEngine.estimatedTrackPositionMs(_state.value.durationMs)
            scratchEngine.stopScratch()
            player.seekTo(endPos)
            _state.update { it.copy(positionMs = endPos, isScratchAudioActive = false, scratchVelocity = 0f, activeScratchPattern = null) }
            if (wasPlaying) { applyPlaybackSpeed(); player.play() }
        }
    }

    // --- EQ, Color FX, 4-Band Stems, Beat FX & Freeze ---
    fun setTrimGain(v: Float) { val c = v.coerceIn(0f, 1.8f); dsp.trimGain = c; _state.update { it.copy(trimGain = c) } }

    fun setEq(low: Float? = null, mid: Float? = null, high: Float? = null) {
        _state.update { cur ->
            val l = (low ?: cur.eqLow).coerceIn(-1f, 1f); val m = (mid ?: cur.eqMid).coerceIn(-1f, 1f); val h = (high ?: cur.eqHigh).coerceIn(-1f, 1f)
            dsp.eqLow = l; dsp.eqMid = m; dsp.eqHigh = h
            cur.copy(eqLow = l, eqMid = m, eqHigh = h)
        }
    }

    fun resetEqAndFilter() {
        dsp.eqLow = 0f; dsp.eqMid = 0f; dsp.eqHigh = 0f
        dsp.killLow = false; dsp.killMid = false; dsp.killHigh = false; dsp.filterValue = 0f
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

    fun toggleIsolatorEq() { val n = !_state.value.isolatorEqMode; dsp.isolatorMode = n; _state.update { it.copy(isolatorEqMode = n) } }
    fun setColorFxType(type: DjColorFxType) { dsp.colorFxType = type; _state.update { it.copy(colorFxType = type) } }
    fun setFilter(v: Float) { val c = v.coerceIn(-1f, 1f); dsp.filterValue = c; _state.update { it.copy(filterValue = c) } }
    fun setFilterResonance(q: Float) { val c = q.coerceIn(0.707f, 4.5f); dsp.filterResonance = c; _state.update { it.copy(filterResonance = c) } }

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
            pushStemsToDsp(next); next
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
            pushStemsToDsp(next); next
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
            pushStemsToDsp(next); next
        }
    }

    fun setFxType(type: DjFxType) {
        dsp.fxType = type; val en = type != DjFxType.NONE; dsp.fxEnabled = en
        if (!en) dsp.fxFreeze = false
        _state.update { it.copy(fxType = type, fxEnabled = en, fxFreeze = if (!en) false else it.fxFreeze) }
    }

    fun toggleFxEnabled() {
        val cur = _state.value; val next = !cur.fxEnabled
        val fx = if (next && cur.fxType == DjFxType.NONE) DjFxType.ECHO else cur.fxType
        dsp.fxType = fx; dsp.fxEnabled = next; if (!next) dsp.fxFreeze = false
        _state.update { it.copy(fxType = fx, fxEnabled = next, fxFreeze = if (!next) false else it.fxFreeze) }
    }

    fun setFxFreeze(on: Boolean) {
        val cur = _state.value
        if (on && !cur.fxEnabled) {
            val fx = if (cur.fxType == DjFxType.NONE) DjFxType.ECHO else cur.fxType
            dsp.fxType = fx; dsp.fxEnabled = true; _state.update { it.copy(fxType = fx, fxEnabled = true) }
        }
        dsp.fxFreeze = on; _state.update { it.copy(fxFreeze = on) }
    }

    fun setFxWetDry(v: Float) { val c = v.coerceIn(0f, 1f); dsp.fxWetDry = c; _state.update { it.copy(fxWetDry = c) } }
    fun setFxXY(x: Float, y: Float) { val cx = x.coerceIn(0f, 1f); val cy = y.coerceIn(0f, 1f); dsp.fxParamX = cx; dsp.fxParamY = cy; _state.update { it.copy(fxParamX = cx, fxParamY = cy) } }
    fun setFxBeatDivision(div: Float) { dsp.fxBeatDivision = div; _state.update { it.copy(fxBeatDivision = div) } }

    fun toggleFxBand(band: Int) {
        _state.update { cur ->
            when (band) {
                0 -> { val n = !cur.fxBandLow; dsp.fxBandLow = n; cur.copy(fxBandLow = n) }
                1 -> { val n = !cur.fxBandMid; dsp.fxBandMid = n; cur.copy(fxBandMid = n) }
                else -> { val n = !cur.fxBandHigh; dsp.fxBandHigh = n; cur.copy(fxBandHigh = n) }
            }
        }
    }

    fun setFx2Type(type: DjFxType) {
        dsp.fx2Type = type; val en = type != DjFxType.NONE; dsp.fx2Enabled = en
        _state.update { it.copy(fx2Type = type, fx2Enabled = en) }
    }

    fun toggleFx2Enabled() {
        val cur = _state.value; val next = !cur.fx2Enabled
        val fx = if (next && cur.fx2Type == DjFxType.NONE) DjFxType.REVERB else cur.fx2Type
        dsp.fx2Type = fx; dsp.fx2Enabled = next
        _state.update { it.copy(fx2Type = fx, fx2Enabled = next) }
    }

    fun setFx2WetDry(v: Float) { val c = v.coerceIn(0f, 1f); dsp.fx2WetDry = c; _state.update { it.copy(fx2WetDry = c) } }

    fun cycleHotCueLabel(slot: Int) {
        if (slot !in 0..7) return
        val presets = listOf("", "INTRO", "DROP", "VOCAL", "BREAK", "BUILD", "OUTRO")
        val curLbl = _state.value.hotCueLabels[slot]
        val nextLbl = presets[(presets.indexOf(curLbl) + 1) % presets.size]
        val updated = _state.value.hotCueLabels.toMutableList().apply { this[slot] = nextLbl }
        _state.update { it.copy(hotCueLabels = updated) }
    }

    fun toggleReversePlay() {
        val cur = _state.value; if (!cur.isLoaded) return
        if (cur.reversePlayActive) {
            scratchEngine.stopScratch()
            val pos = cur.positionMs
            player.seekTo(pos)
            _state.update { it.copy(reversePlayActive = false, isScratchAudioActive = false, scratchVelocity = 0f) }
            applyPlaybackSpeed(); player.play()
        } else {
            val pos = player.currentPosition.coerceAtLeast(0L)
            val mx = mixerProvider()
            player.pause()
            scratchEngine.startScratch(pos, DjVinylScratchMode.FULL, dsp.finalMixGain.coerceAtLeast(0.65f), mx.vinylNeedleTexture * 0.4f)
            scratchEngine.setDirectVelocity(-1.0f, cutMuted = false)
            _state.update { it.copy(reversePlayActive = true, isScratchAudioActive = true, scratchVelocity = -1.0f) }
        }
    }
    fun setChannelVolume(v: Float) { _state.update { it.copy(channelVolume = v.coerceIn(0f, 1f)) }; onStateChanged() }
    fun toggleCueMonitor() { _state.update { it.copy(cueMonitorEnabled = !it.cueMonitorEnabled) }; onStateChanged() }
    fun toggleVinylMode() { _state.update { it.copy(vinylMode = !it.vinylMode) } }
    fun toggleSlipMode() { _state.update { it.copy(slipMode = !it.slipMode, slipGhostPositionMs = player.currentPosition) } }
    fun setPadMode(mode: DjPadMode) { _state.update { it.copy(padMode = mode) } }
    fun setMasterFlag(isMaster: Boolean) { _state.update { it.copy(isMasterDeck = isMaster) } }

    fun tickUiAndLoop() {
        val now = System.currentTimeMillis()
        val dtMs = (now - lastTickMs).coerceIn(1L, 250L); lastTickMs = now
        val cur = _state.value; if (!cur.isLoaded) return
        val dur = player.duration.takeIf { it > 0L } ?: cur.durationMs
        val pos = if (scratchEngine.isScratching) {
            scratchEngine.estimatedTrackPositionMs(dur)
        } else {
            player.currentPosition.coerceAtLeast(0L)
        }

        // Active Loop Enforcement
        if (cur.loopActive && cur.loopEndMs > cur.loopStartMs + 40L && pos >= cur.loopEndMs) {
            player.seekTo(cur.loopStartMs)
        } else if (!cur.loopActive && player.isPlaying) {
            // Auto-Arm Saved Loop trigger!
            cur.savedLoops.forEachIndexed { idx, lp ->
                if (lp != null && lp.autoArm && idx != lastAutoArmedLoopIdx && pos in lp.startMs..(lp.startMs + 260L)) {
                    lastAutoArmedLoopIdx = idx
                    _state.update { it.copy(loopActive = true, loopStartMs = lp.startMs, loopEndMs = lp.endMs, loopBeats = lp.beats) }
                }
            }
        }

        val playing = player.isPlaying
        val speed = (1f + cur.pitchPercent).coerceIn(0.2f, 2.2f)
        val nextAngle = if (playing && !cur.isTouchingJog && !cur.isSlipReverseHolding && cur.activeScratchPattern == null) (cur.jogAngleDeg + (dtMs * 0.20f * speed)) % 360f else cur.jogAngleDeg
        val nextSlipGhost = if (cur.slipMode && (cur.loopActive || cur.isTouchingJog || cur.isSlipReverseHolding)) {
            (cur.slipGhostPositionMs + (dtMs * speed).toLong()).coerceAtMost(dur.coerceAtLeast(1L))
        } else pos

        val beatMs = beatDurationMs().coerceAtLeast(180L)
        val totalBeats = ((pos - cur.beatGridOffsetMs).coerceAtLeast(0L) / beatMs).toInt()
        val bar = (totalBeats / 4) + 1; val beatInBar = (totalBeats % 4) + 1; val sliceIdx = totalBeats % 8
        val remBars = (((dur - pos).coerceAtLeast(0L)) / (beatMs * 4L)).toInt()
        val revAngle = if (cur.reversePlayActive) (cur.jogAngleDeg - (dtMs * 0.20f * speed)) % 360f else nextAngle

        _state.update {
            it.copy(
                positionMs = pos, durationMs = dur, isPlaying = playing || cur.reversePlayActive, jogAngleDeg = revAngle,
                slipGhostPositionMs = nextSlipGhost, currentBar = bar, currentBeatInBar = beatInBar,
                remainingBars = remBars, activeSliceIndex = sliceIdx, vuPeakL = dsp.peakL, vuPeakR = dsp.peakR,
                lowEnergy = dsp.bandLowEnergy, midEnergy = dsp.bandMidEnergy, highEnergy = dsp.bandHighEnergy,
                scratchVelocity = if (scratchEngine.isScratching) scratchEngine.currentVelocity else 0f
            )
        }
    }

    fun release() {
        brakeJob?.cancel(); buildUpJob?.cancel(); slipRevJob?.cancel(); scratchPatternJob?.cancel(); motorSpinUpJob?.cancel()
        scratchEngine.stopScratch()
        runCatching { player.stop(); player.release() }
    }
}

// =========================================================================
// 8. בקר הקונסולה המרכזי (Dual Decks + SFX Store + Metronome + Key Sync + Bass Swap)
// =========================================================================

class ProDjConsoleController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val recorder = ProDjMasterRecorder(context)
    val sampler = ProDjSamplerEngine(context, scope)

    private val _mixer = MutableStateFlow(DjMixerUiState())
    val mixer: StateFlow<DjMixerUiState> = _mixer.asStateFlow()

    val sfxStore: ProDjOnlineSfxManager = ProDjOnlineSfxManager(context, scope, sampler) { msg ->
        _mixer.update { it.copy(statusBanner = msg) }
        refreshCustomPadNames()
    }

    val deckA = ProDjDeckController(context, DjDeckId.A, scope, recorder, sampler, { _mixer.value }, { logHistory(it) }) { syncMixerGains() }
    val deckB = ProDjDeckController(context, DjDeckId.B, scope, recorder, sampler, { _mixer.value }, { logHistory(it) }) { syncMixerGains() }

    val drumSequencer = ProDjDrumSequencer(context, scope, sampler) {
        val a = deckA.state.value; val b = deckB.state.value
        if (a.isMasterDeck) a.effectiveBpm else b.effectiveBpm
    }

    val drumSampleBrowser = ProDjDrumSampleBrowser(context, scope) { msg ->
        _mixer.update { it.copy(statusBanner = msg) }
    }

    val liveLooper = ProDjLiveLooperEngine(scope) {
        val a = deckA.state.value; val b = deckB.state.value
        if (a.isMasterDeck) a.effectiveBpm else b.effectiveBpm
    }

    private val _crate = MutableStateFlow<List<DjCrateItem>>(emptyList())
    val crate: StateFlow<List<DjCrateItem>> = _crate.asStateFlow()
    private val _isLoadingCrate = MutableStateFlow(false)
    val isLoadingCrate: StateFlow<Boolean> = _isLoadingCrate.asStateFlow()

    private var autoFadeJob: Job? = null
    private var tickJob: Job? = null
    private var metronomeJob: Job? = null
    private var autoMixIndex = 0; private var autoMixTransitioning = false
    private var lastCrossfaderEdge: Int = 0

    init {
        _mixer.update { it.copy(customPadNames = sfxStore.currentCustomPadNames()) }
        deckA.dsp.looperFeedSink = { s, c, sr -> liveLooper.feedMasterStereo(s, c, sr) }
        deckB.dsp.looperFeedSink = { s, c, sr -> liveLooper.feedMasterStereo(s, c, sr) }
        syncMixerGains()
        tickJob = scope.launch {
            var specTick = 0
            while (isActive) {
                specTick++
                deckA.tickUiAndLoop(); deckB.tickUiAndLoop()
                val a = deckA.state.value; val b = deckB.state.value
                val lowE = max(a.lowEnergy, b.lowEnergy)
                val midE = max(a.midEnergy, b.midEnergy)
                val hiE = max(a.highEnergy, b.highEnergy)
                val spec = List(16) { idx ->
                    val bandBase = when {
                        idx < 5 -> lowE * (0.85f + 0.15f * sin(specTick * 0.4 + idx).toFloat())
                        idx < 11 -> midE * (0.82f + 0.18f * cos(specTick * 0.5 + idx * 0.7).toFloat())
                        else -> hiE * (0.78f + 0.22f * sin(specTick * 0.7 + idx * 1.1).toFloat())
                    }
                    bandBase.coerceIn(0.03f, 1f)
                }
                _mixer.update {
                    it.copy(
                        masterPeakL = max(a.vuPeakL, b.vuPeakL).coerceIn(0f, 1.15f),
                        masterPeakR = max(a.vuPeakR, b.vuPeakR).coerceIn(0f, 1.15f),
                        spectrumBars = spec,
                        recordingElapsedSec = recorder.elapsedSeconds()
                    )
                }
                checkAutoMixStep()
                delay(33L)
            }
        }
    }

    private fun logHistory(item: DjCrateItem) {
        val entry = "${item.title} — ${item.artist}"
        _mixer.update { cur -> cur.copy(sessionHistory = (listOf(entry) + cur.sessionHistory.filterNot { it == entry }).take(25)) }
    }

    fun setCrossfader(value: Float) {
        autoFadeJob?.cancel()
        val clamped = value.coerceIn(-1f, 1f)
        if (_mixer.value.faderStartEnabled) {
            if (lastCrossfaderEdge == -1 && clamped > -0.92f && deckB.state.value.isLoaded && !deckB.state.value.isPlaying) deckB.play()
            else if (lastCrossfaderEdge == 1 && clamped < 0.92f && deckA.state.value.isLoaded && !deckA.state.value.isPlaying) deckA.play()
        }
        lastCrossfaderEdge = when { clamped <= -0.95f -> -1; clamped >= 0.95f -> 1; else -> 0 }
        _mixer.update { it.copy(crossfader = clamped) }; syncMixerGains()
    }

    fun cycleCrossfaderCurve() {
        val all = DjCrossfaderCurve.entries
        _mixer.update { it.copy(crossfaderCurve = all[(all.indexOf(it.crossfaderCurve) + 1) % all.size]) }; syncMixerGains()
    }

    fun cycleTransitionFx() {
        val all = DjTransitionFx.entries
        val next = all[(all.indexOf(_mixer.value.transitionFx) + 1) % all.size]
        _mixer.update { it.copy(transitionFx = next, statusBanner = "אפקט מעבר Crossfader: ${next.labelHe}") }; syncMixerGains()
    }

    fun cycleWaveformZoom() {
        val all = DjWaveformZoom.entries
        _mixer.update { it.copy(waveformZoom = all[(all.indexOf(it.waveformZoom) + 1) % all.size]) }
    }

    fun cycleVinylBrakeSpeed() {
        val all = DjVinylBrakeSpeed.entries
        _mixer.update { it.copy(vinylBrakeSpeed = all[(all.indexOf(it.vinylBrakeSpeed) + 1) % all.size]) }
    }

    fun setJogSensitivity(v: Float) { _mixer.update { it.copy(jogSensitivity = v.coerceIn(0.5f, 2.0f)) } }

    fun cycleVinylScratchMode() {
        val all = DjVinylScratchMode.entries
        val next = all[(all.indexOf(_mixer.value.vinylScratchMode) + 1) % all.size]
        deckA.scratchEngine.scratchMode = next
        deckB.scratchEngine.scratchMode = next
        _mixer.update { it.copy(vinylScratchMode = next, statusBanner = "מצב שריטת ויניל: ${next.labelHe}") }
    }

    fun setVinylNeedleTexture(v: Float) {
        val c = v.coerceIn(0f, 1f)
        deckA.scratchEngine.needleTexture = c
        deckB.scratchEngine.needleTexture = c
        _mixer.update { it.copy(vinylNeedleTexture = c) }
    }

    fun toggleMotorStartTorque() {
        _mixer.update { it.copy(motorStartTorque = !it.motorStartTorque) }
    }
    fun toggleCrossfaderReverse() { _mixer.update { it.copy(crossfaderReverse = !it.crossfaderReverse) }; syncMixerGains() }
    fun toggleFaderStart() { _mixer.update { it.copy(faderStartEnabled = !it.faderStartEnabled) } }
    fun toggleAutoCueSkipSilence() { _mixer.update { it.copy(autoCueSkipSilence = !it.autoCueSkipSilence) } }

    fun toggleAutoGain() {
        val next = !_mixer.value.autoGainEnabled
        _mixer.update { it.copy(autoGainEnabled = next, statusBanner = if (next) "Auto-Gain הופעל (איזון עוצמה אוטומטי)" else "Auto-Gain כובה") }
        deckA.refreshAutoGain(next); deckB.refreshAutoGain(next)
    }

    fun toggleMetronome() {
        val next = !_mixer.value.metronomeEnabled
        _mixer.update { it.copy(metronomeEnabled = next) }
        metronomeJob?.cancel()
        if (next) {
            metronomeJob = scope.launch(Dispatchers.Default) {
                var beat = 0
                while (isActive && _mixer.value.metronomeEnabled) {
                    sampler.triggerMetronomeTick(accentedBeat1 = (beat % 4 == 0))
                    val bpm = (if (deckA.state.value.isMasterDeck) deckA.state.value.effectiveBpm else deckB.state.value.effectiveBpm).coerceIn(60f, 200f)
                    delay((60_000.0 / bpm).toLong().coerceIn(250L, 1000L))
                    beat++
                }
            }
        }
    }

    fun cycleAutoFadeDuration() {
        _mixer.update { it.copy(autoFadeDurationSec = when (it.autoFadeDurationSec.roundToInt()) { 2 -> 4f; 4 -> 8f; 8 -> 12f; else -> 2f }) }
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
                _mixer.update { it.copy(crossfader = startVal + (targetVal - startVal) * ease) }
                syncMixerGains(); delay(25L)
            }
            _mixer.update { it.copy(crossfader = targetVal) }; syncMixerGains()
            if (_mixer.value.transitionFx == DjTransitionFx.BRAKE_OUT && outDeck.state.value.isPlaying) outDeck.triggerVinylBrake()
            autoMixTransitioning = false
        }
    }

    // --- Instant Pro Club Actions: Instant Double, Swap, Bass Swap, Key Sync, Stem Mashup ---
    fun instantDouble(fromDeck: DjDeckId) {
        if (fromDeck == DjDeckId.A && deckA.state.value.isLoaded) {
            deckB.loadCloneFrom(deckA.state.value); _mixer.update { it.copy(statusBanner = "Instant Double: דק A שוכפל לדק B!") }
        } else if (fromDeck == DjDeckId.B && deckB.state.value.isLoaded) {
            deckA.loadCloneFrom(deckB.state.value); _mixer.update { it.copy(statusBanner = "Instant Double: דק B שוכפל לדק A!") }
        }
    }

    fun swapDecks() {
        val a = deckA.state.value; val b = deckB.state.value
        if (!a.isLoaded && !b.isLoaded) return
        if (b.isLoaded) deckA.loadCloneFrom(b)
        if (a.isLoaded) deckB.loadCloneFrom(a)
        _mixer.update { it.copy(statusBanner = "דקים הוחלפו (A ⇄ B)") }
    }

    fun instantBassSwap() {
        val lowA = deckA.state.value.eqLow; val lowB = deckB.state.value.eqLow
        if (abs(lowA - lowB) < 0.25f) {
            // If both are centered, cut outgoing deck's bass and restore incoming deck's bass!
            if (_mixer.value.crossfader <= 0f) { deckA.setEq(low = -0.92f); deckB.setEq(low = 0f) }
            else { deckB.setEq(low = -0.92f); deckA.setEq(low = 0f) }
        } else {
            deckA.setEq(low = lowB); deckB.setEq(low = lowA)
        }
        _mixer.update { it.copy(statusBanner = "בוצעה החלפת בס מיידית (Bass Swap)!") }
    }

    fun keySyncDeck(deckId: DjDeckId) {
        val a = deckA.state.value; val b = deckB.state.value
        if (!a.isLoaded || !b.isLoaded) return
        if (deckId == DjDeckId.A) {
            val shift = CamelotHarmony.shortestSemitoneShiftToMatch(a.camelotKey, b.camelotKey)
            deckA.setSemitoneShift(shift)
            _mixer.update { it.copy(statusBanner = "Key Sync: דק A הותאם הרמונית לדק B (${if (shift >= 0) "+$shift" else "$shift"}st)") }
        } else {
            val shift = CamelotHarmony.shortestSemitoneShiftToMatch(b.camelotKey, a.camelotKey)
            deckB.setSemitoneShift(shift)
            _mixer.update { it.copy(statusBanner = "Key Sync: דק B הותאם הרמונית לדק A (${if (shift >= 0) "+$shift" else "$shift"}st)") }
        }
    }

    fun applyStemMashupAOverB() {
        deckA.setStemMode(DjStemMode.VOCALS); deckB.setStemMode(DjStemMode.INSTRUMENTAL); setCrossfader(0f)
        _mixer.update { it.copy(statusBanner = "מאש-אפ Stems: שירה A + אינסטרומנטלי B!") }
    }

    fun applyStemMashupBOverA() {
        deckB.setStemMode(DjStemMode.VOCALS); deckA.setStemMode(DjStemMode.INSTRUMENTAL); setCrossfader(0f)
        _mixer.update { it.copy(statusBanner = "מאש-אפ Stems: שירה B + אינסטרומנטלי A!") }
    }

    fun setMasterVolume(v: Float) { _mixer.update { it.copy(masterVolume = v.coerceIn(0f, 1.2f)) }; syncMixerGains() }

    fun setMasterEq(low: Float? = null, mid: Float? = null, high: Float? = null) {
        _mixer.update { cur ->
            val l = (low ?: cur.masterEqLow).coerceIn(-1f, 1f); val m = (mid ?: cur.masterEqMid).coerceIn(-1f, 1f); val h = (high ?: cur.masterEqHigh).coerceIn(-1f, 1f)
            deckA.dsp.masterEqLow = l; deckA.dsp.masterEqMid = m; deckA.dsp.masterEqHigh = h
            deckB.dsp.masterEqLow = l; deckB.dsp.masterEqMid = m; deckB.dsp.masterEqHigh = h
            cur.copy(masterEqLow = l, masterEqMid = m, masterEqHigh = h)
        }
    }

    fun setClubSubBoost(v: Float) {
        val c = v.coerceIn(0f, 1f); deckA.dsp.clubSubBoost = c; deckB.dsp.clubSubBoost = c
        _mixer.update { it.copy(clubSubBoost = c) }
    }

    fun setMasterClarity(v: Float) {
        val c = v.coerceIn(0f, 1f); deckA.dsp.masterClarity = c; deckB.dsp.masterClarity = c
        _mixer.update { it.copy(masterClarity = c) }
    }

    fun toggleClubCompressor() {
        val next = !_mixer.value.clubCompressorEnabled
        deckA.dsp.clubCompressorEnabled = next; deckB.dsp.clubCompressorEnabled = next
        _mixer.update { it.copy(clubCompressorEnabled = next) }
    }

    fun toggleTalkoverDuck() {
        val next = !_mixer.value.talkoverDuckActive
        deckA.dsp.talkoverDuck = next; deckB.dsp.talkoverDuck = next
        _mixer.update { it.copy(talkoverDuckActive = next, statusBanner = if (next) "Talkover פעיל (-12dB למיקרופון/דיבור)" else "Talkover כובה") }
    }

    fun syncAllBpmPhaseAndKey(deckId: DjDeckId) {
        syncDeck(deckId)
        keySyncDeck(deckId)
    }

    fun panicResetMixer() {
        deckA.resetEqAndFilter(); deckB.resetEqAndFilter()
        deckA.setFxFreeze(false); deckB.setFxFreeze(false)
        deckA.setFxType(DjFxType.NONE); deckB.setFxType(DjFxType.NONE)
        deckA.setFx2Type(DjFxType.NONE); deckB.setFx2Type(DjFxType.NONE)
        deckA.setStemMode(DjStemMode.FULL); deckB.setStemMode(DjStemMode.FULL)
        deckA.exitLoop(); deckB.exitLoop()
        deckA.dsp.talkoverDuck = false; deckB.dsp.talkoverDuck = false
        _mixer.update { it.copy(talkoverDuckActive = false, statusBanner = "אופסו כל ה-EQ, פילטרים, Stems ו-FX!") }
    }

    fun buildSetlistExportText(): String {
        val hist = _mixer.value.sessionHistory
        if (hist.isEmpty()) return "OmniBeat Pro DJ Setlist (empty)"
        return buildString {
            appendLine("🎧 OmniBeat Pro DJ Setlist:")
            hist.forEachIndexed { idx, line -> appendLine("${idx + 1}. $line") }
        }
    }

    fun setStereoWidth(v: Float) {
        val c = v.coerceIn(0f, 1.6f); deckA.dsp.stereoWidth = c; deckB.dsp.stereoWidth = c
        _mixer.update { it.copy(stereoWidth = c) }
    }

    fun toggleMonoOutput() {
        val next = !_mixer.value.monoOutputEnabled; deckA.dsp.monoMasterMode = next; deckB.dsp.monoMasterMode = next
        _mixer.update { it.copy(monoOutputEnabled = next) }
    }

    fun toggleMasterLimiter() {
        val next = !_mixer.value.masterLimiterEnabled; deckA.dsp.limiterEnabled = next; deckB.dsp.limiterEnabled = next
        _mixer.update { it.copy(masterLimiterEnabled = next) }
    }

    fun toggleSplitCue() { _mixer.update { it.copy(splitCueHeadphones = !it.splitCueHeadphones) }; syncMixerGains() }
    fun setHeadphoneCueMix(v: Float) { val c = v.coerceIn(0f, 1f); deckA.dsp.headphoneCueMix = c; deckB.dsp.headphoneCueMix = c; _mixer.update { it.copy(headphoneCueMix = c) } }
    fun setSamplerVolume(v: Float) { val c = v.coerceIn(0f, 1f); sampler.volume = c; _mixer.update { it.copy(samplerVolume = c) } }
    fun toggleSamplerBank() { _mixer.update { it.copy(samplerBankB = !it.samplerBankB) } }
    fun refreshCustomPadNames() { _mixer.update { it.copy(customPadNames = sfxStore.currentCustomPadNames()) } }

    fun setMasterDeck(deckId: DjDeckId) { deckA.setMasterFlag(deckId == DjDeckId.A); deckB.setMasterFlag(deckId == DjDeckId.B) }

    fun syncDeck(deckId: DjDeckId) {
        if (deckId == DjDeckId.A && deckB.state.value.isLoaded) {
            setMasterDeck(DjDeckId.B); deckA.syncToBpmAndPhase(deckB.state.value.effectiveBpm, deckB.currentBeatPhaseFraction())
        } else if (deckId == DjDeckId.B && deckA.state.value.isLoaded) {
            setMasterDeck(DjDeckId.A); deckB.syncToBpmAndPhase(deckA.state.value.effectiveBpm, deckA.currentBeatPhaseFraction())
        }
    }

    fun toggleAutoMix() {
        val next = !_mixer.value.autoMixEnabled
        _mixer.update { it.copy(autoMixEnabled = next, statusBanner = if (next) "AutoMix AI הופעל — מעברים אוטומטיים עם סנכרון BPM" else "AutoMix כובה") }
        if (next) {
            val list = _crate.value
            if (list.isNotEmpty() && !deckA.state.value.isLoaded) {
                deckA.loadTrack(list[0], autoPlay = true); autoMixIndex = 1 % list.size
                if (list.size > 1 && !deckB.state.value.isLoaded) deckB.loadTrack(list[autoMixIndex], autoPlay = false)
                setCrossfader(-1f)
            }
        }
    }

    private fun checkAutoMixStep() {
        if (!_mixer.value.autoMixEnabled || autoMixTransitioning) return
        val list = _crate.value; if (list.size < 2) return
        val a = deckA.state.value; val b = deckB.state.value
        val fadeWindowMs = (_mixer.value.autoFadeDurationSec * 1000f).toLong() + 4_500L

        if (_mixer.value.crossfader <= 0f && a.isPlaying && a.durationMs > 20_000L && (a.durationMs - a.positionMs) <= fadeWindowMs) {
            autoMixTransitioning = true
            if (!b.isLoaded || b.track?.id == a.track?.id) { autoMixIndex = (autoMixIndex + 1) % list.size; deckB.loadTrack(list[autoMixIndex], autoPlay = true) }
            else { deckB.syncToBpmAndPhase(a.effectiveBpm, deckA.currentBeatPhaseFraction()); deckB.play() }
            triggerAutoFadeTo(DjDeckId.B)
        } else if (_mixer.value.crossfader > 0f && b.isPlaying && b.durationMs > 20_000L && (b.durationMs - b.positionMs) <= fadeWindowMs) {
            autoMixTransitioning = true
            if (!a.isLoaded || a.track?.id == b.track?.id) { autoMixIndex = (autoMixIndex + 1) % list.size; deckA.loadTrack(list[autoMixIndex], autoPlay = true) }
            else { deckA.syncToBpmAndPhase(b.effectiveBpm, deckB.currentBeatPhaseFraction()); deckA.play() }
            triggerAutoFadeTo(DjDeckId.A)
        }
    }

    fun toggleRecording() {
        if (recorder.isRecording) {
            scope.launch {
                val saved = recorder.stopAndSave()
                _mixer.update {
                    it.copy(
                        isRecording = false, recordingElapsedSec = 0, lastRecordedFileName = saved,
                        statusBanner = if (saved != null) "המיקס נשמר בהצלחה: $saved" else "ההקלטה הופסקה (קצרה מדי)"
                    )
                }
            }
        } else {
            val ok = recorder.start(scope)
            _mixer.update { it.copy(isRecording = ok, recordingElapsedSec = 0, statusBanner = if (ok) "מקליט מיקס חי (WAV 44.1kHz Stereo)..." else "שגיאה בהתחלת ההקלטה") }
        }
    }

    fun clearStatusBanner() { _mixer.update { it.copy(statusBanner = null) } }

    private fun syncMixerGains() {
        val m = _mixer.value
        val rawX = if (m.crossfaderReverse) -m.crossfader else m.crossfader
        val norm = ((rawX + 1f) * 0.5f).coerceIn(0f, 1f)
        val (xfA, xfB) = when (m.crossfaderCurve) {
            DjCrossfaderCurve.SMOOTH -> cos(norm * PI * 0.5).toFloat() to sin(norm * PI * 0.5).toFloat()
            DjCrossfaderCurve.LINEAR -> (1f - norm) to norm
            DjCrossfaderCurve.SHARP_CUT -> (if (norm < 0.88f) 1f else ((1f - norm) / 0.12f).coerceIn(0f, 1f)) to (if (norm > 0.12f) 1f else (norm / 0.12f).coerceIn(0f, 1f))
            DjCrossfaderCurve.DIP -> ((1f - norm * 1.35f)).coerceIn(0f, 1f) to ((norm - 0.26f) / 0.74f).coerceIn(0f, 1f)
        }

        val midProximity = 1f - abs(norm * 2f - 1f)
        when (m.transitionFx) {
            DjTransitionFx.NONE, DjTransitionFx.BRAKE_OUT -> {
                deckA.dsp.transFilterOffset = 0f; deckB.dsp.transFilterOffset = 0f
                deckA.dsp.transBassCut = 0f; deckB.dsp.transBassCut = 0f
                deckA.dsp.transEchoSend = 0f; deckB.dsp.transEchoSend = 0f
            }
            DjTransitionFx.FILTER_FADE -> {
                deckA.dsp.transFilterOffset = norm * 0.72f; deckB.dsp.transFilterOffset = -((1f - norm) * 0.72f)
                deckA.dsp.transBassCut = 0f; deckB.dsp.transBassCut = 0f; deckA.dsp.transEchoSend = 0f; deckB.dsp.transEchoSend = 0f
            }
            DjTransitionFx.ECHO_OUT -> {
                deckA.dsp.transEchoSend = if (norm > 0.15f) midProximity * 0.72f else 0f
                deckB.dsp.transEchoSend = if (norm < 0.85f) midProximity * 0.72f else 0f
                deckA.dsp.transFilterOffset = 0f; deckB.dsp.transFilterOffset = 0f; deckA.dsp.transBassCut = 0f; deckB.dsp.transBassCut = 0f
            }
            DjTransitionFx.BASS_SWAP -> {
                deckA.dsp.transBassCut = if (norm > 0.45f) ((norm - 0.45f) * 2.1f).coerceIn(0f, 1f) else 0f
                deckB.dsp.transBassCut = if (norm < 0.55f) ((0.55f - norm) * 2.1f).coerceIn(0f, 1f) else 0f
                deckA.dsp.transFilterOffset = 0f; deckB.dsp.transFilterOffset = 0f; deckA.dsp.transEchoSend = 0f; deckB.dsp.transEchoSend = 0f
            }
        }

        val stA = deckA.state.value; val stB = deckB.state.value
        val gainA = (stA.channelVolume * xfA * m.masterVolume).coerceIn(0f, 1.35f)
        val gainB = (stB.channelVolume * xfB * m.masterVolume).coerceIn(0f, 1.35f)
        deckA.dsp.finalMixGain = gainA
        deckB.dsp.finalMixGain = gainB
        deckA.scratchEngine.outputGain = gainA
        deckB.scratchEngine.outputGain = gainB
        deckA.dsp.splitCueMode = m.splitCueHeadphones; deckB.dsp.splitCueMode = m.splitCueHeadphones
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
                    items[id] = DjCrateItem(id, off.displayTitle, off.artist.ifBlank { "OmniBeat Offline" }, Uri.fromFile(off.file), off.artworkUrl, 0L, "הורדות", off.file.absolutePath)
                }

                val proj = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID)
                val sel = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 20000"
                runCatching {
                    context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, sel, null, "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { cursor ->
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
                            val artist = cursor.getString(artistIdx)?.trim()?.takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty()
                            val dur = cursor.getLong(durIdx).coerceAtLeast(0L)
                            val albId = cursor.getLong(albIdx)
                            val key = "local_$rowId"
                            if (!items.containsKey(key)) {
                                items[key] = DjCrateItem(
                                    key, title, artist.ifBlank { "מקומי" },
                                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, rowId),
                                    ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albId).toString(),
                                    dur, "מכשיר"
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
                    combined.firstOrNull { it.id != preferred.id }?.let { deckB.loadTrack(it, autoPlay = false) }
                }
            }
        }
    }

    fun loadExternalAudioUri(deckId: DjDeckId, uri: Uri, displayName: String) {
        val item = DjCrateItem("ext_${uri.toString().hashCode()}", displayName.substringBeforeLast(".").ifBlank { "Track" }, "קובץ חיצוני", uri, sourceLabel = "קובץ")
        if (deckId == DjDeckId.A) deckA.loadTrack(item, autoPlay = false) else deckB.loadTrack(item, autoPlay = false)
    }

    fun release() {
        drumSequencer.stop()
        drumSampleBrowser.release()
        liveLooper.release()
        sfxStore.release()
        metronomeJob?.cancel()
        tickJob?.cancel()
        autoFadeJob?.cancel()
        if (recorder.isRecording) CoroutineScope(Dispatchers.IO).launch { recorder.stopAndSave() }
        deckA.release(); deckB.release()
        scope.cancel()
    }
}
