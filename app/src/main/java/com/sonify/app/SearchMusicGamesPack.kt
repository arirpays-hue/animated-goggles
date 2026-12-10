@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.net.Uri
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// =====================================================================
// MAGIC TILES PRO — REAL-TIME 4-LAYER SONG QUALITY & MASTERING ENGINE
// (APPEARS ONLY ON 2 EXACT SEARCH QUERIES: "תווי השיר" OR "magic tiles")
//
// Each of the 4 lanes unlocks & sculpts a REAL audio layer of the
// currently playing song itself — zero artificial beeps or fake notes:
//   Lane 0: BASS & KICK       (Sub-Bass EQ + Hardware BassBoost)
//   Lane 1: VOCALS & BODY     (Midrange Presence EQ + Vocal Warmth)
//   Lane 2: CLARITY & AIR     (High-Freq HD Treble Shelf)
//   Lane 3: 3D SPATIAL MASTER (3D Virtualizer + Studio Loudness Punch)
// =====================================================================

fun isMusicGamesSearchQuery(rawQuery: String): Boolean {
    val q = rawQuery.trim().lowercase().replace(Regex("\\s+"), " ")
    return q == "תווי השיר" || q == "magic tiles"
}

private enum class SongAudioLayer(
    val laneIndex: Int,
    val shortHe: String,
    val shortEn: String,
    val fullHe: String,
    val fullEn: String,
    val color: Color
) {
    BASS(0, "באס", "BASS", "שכבת באס ועומק", "Sub-Bass & Kick", Color(0xFFFF5286)),
    VOCALS(1, "שירה", "VOCAL", "שכבת שירה ומרכז", "Vocals & Mid Body", Color(0xFF38C6FF)),
    CLARITY(2, "בהירות", "AIR HD", "שכבת בהירות ופרטים", "HD Clarity & Air", Color(0xFF2EE6A6)),
    SPATIAL(3, "3D", "3D STAGE", "שכבת סראונד ומאסטרינג", "3D Spatial Master", Color(0xFFC084FC));

    fun shortLabel(isEn: Boolean) = if (isEn) shortEn else shortHe
    fun fullLabel(isEn: Boolean) = if (isEn) fullEn else fullHe

    companion object {
        fun forLane(lane: Int): SongAudioLayer = entries[lane.coerceIn(0, 3)]
    }
}

private enum class DspSculptDepth(
    val labelHe: String,
    val labelEn: String,
    val depthScale: Float
) {
    DRAMATIC("עוצמתי", "Deep", 1.00f),
    BALANCED("מאוזן", "Balanced", 0.76f),
    SUBTLE("עדין", "Subtle", 0.50f);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): DspSculptDepth = entries[(ordinal + 1) % entries.size]
}

private enum class TilesSpeedMode(
    val labelHe: String,
    val labelEn: String,
    val approachWindowMs: Float,
    val minOnsetGapMs: Long
) {
    NORMAL("רגיל", "Normal", 1560f, 265L),
    FAST("מהיר", "Fast", 1220f, 190L),
    INSANE("מטורף", "Insane", 950f, 138L);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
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
 * A REAL onset extracted from the song's decoded PCM audio, tagged with its dominant frequency layer!
 */
private data class RealAudioLayerOnset(
    val timeMs: Long,
    val durationMs: Long,
    val strength: Float,
    val dominantLane: Int,   // 0=Bass, 1=Vocals/Mid, 2=Clarity/Air, 3=Full-Spectrum 3D Drop
    val isHeavyPeak: Boolean
)

private data class RealAudioAnalysisSnapshot(
    val trackId: String,
    val onsets: List<RealAudioLayerOnset>,
    val energyTimeline: FloatArray, // 50 Hz (every 20ms) real loudness envelope
    val timelineStartMs: Long,
    val decodedUpToMs: Long,
    val isComplete: Boolean
)

private class SyncedBeatTile(
    val id: Long,
    val lane: Int,            // 0..3 -> directly controls SongAudioLayer.forLane(lane)
    val hitTimeMs: Long,      // Exact song millisecond when tile crosses laser line
    val durationMs: Long,     // > 0 for LONG_HOLD tiles
    val kind: TileKind,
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

// =====================================================================
// 1. REAL-TIME 4-LAYER SONG MASTERING & STEM-EQ DSP ENGINE
//    Attaches directly to ExoPlayer's audioSessionId and sculpts the
//    ACTUAL playing song in real time:
//      - Unhit / cold state: muffled Lo-Fi radio (no bass, no treble, narrow)
//      - Tap Lane 0 (BASS):    unlocks Sub-Bass EQ + Hardware BassBoost
//      - Tap Lane 1 (VOCALS):  unlocks Midrange Presence EQ + Vocal Warmth
//      - Tap Lane 2 (CLARITY): unlocks High-Definition Treble & Air Shelf
//      - Tap Lane 3 (3D):      unlocks 3D Virtualizer + Studio Loudness Punch
// =====================================================================

private class LiveSongLayerDspEngine {
    private var attachedSessionId: Int = 0
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null

    private var minEqMb: Short = -1500
    private var maxEqMb: Short = 1500
    private var bandCount: Int = 0
    private var bandLayerMap: IntArray = IntArray(0) // Maps each EQ band -> 0 (Bass), 1 (Vocals), 2 (Clarity)
    private var lastAppliedNs: Long = 0L

    private fun extractAudioSessionId(playerObj: Any): Int {
        return runCatching {
            val m = playerObj.javaClass.getMethod("getAudioSessionId")
            (m.invoke(playerObj) as? Int) ?: 0
        }.getOrDefault(0)
    }

    fun ensureAttached(playerObj: Any): Boolean {
        val sid = extractAudioSessionId(playerObj)
        if (sid <= 0) return false
        if (sid == attachedSessionId && equalizer != null) return true

        release()
        attachedSessionId = sid

        runCatching {
            val eq = Equalizer(1, sid)
            val range = eq.bandLevelRange
            minEqMb = range.getOrNull(0) ?: -1500
            maxEqMb = range.getOrNull(1) ?: 1500
            bandCount = eq.numberOfBands.toInt().coerceAtLeast(0)
            bandLayerMap = IntArray(bandCount) { b ->
                val hz = eq.getCenterFreq(b.toShort()) / 1000
                when {
                    hz <= 300 -> 0       // Bass & Sub-Bass
                    hz <= 2200 -> 1      // Vocals & Mid-Body
                    else -> 2            // Clarity, Details & Air
                }
            }
            eq.enabled = true
            equalizer = eq
        }

        runCatching {
            val bb = BassBoost(1, sid)
            bb.enabled = true
            bassBoost = bb
        }

        runCatching {
            val virt = Virtualizer(1, sid)
            virt.enabled = true
            virtualizer = virt
        }

        runCatching {
            val le = LoudnessEnhancer(sid)
            le.enabled = true
            loudnessEnhancer = le
        }

        return equalizer != null || bassBoost != null || loudnessEnhancer != null
    }

    /**
     * Applies live 4-layer audio quality sculpting directly onto the playing song!
     * [layers]: 4 floats in 0f..1f (0=Bass, 1=Vocals, 2=Clarity/Air, 3=3D Spatial Master)
     * [hitPunch]: brief 0f..1f transient energy swell on every tap
     * [depth]: 0.5f..1.0f user-selected sculpt intensity
     */
    fun applyLayers(
        playerObj: Any,
        layers: FloatArray,
        hitPunch: Float,
        depth: Float,
        forceImmediate: Boolean = false
    ) {
        val nowNs = System.nanoTime()
        if (!forceImmediate && (nowNs - lastAppliedNs) < 42_000_000L) return
        lastAppliedNs = nowNs

        ensureAttached(playerObj)

        val bass = layers.getOrElse(0) { 0f }.coerceIn(0f, 1f)
        val vocal = layers.getOrElse(1) { 0f }.coerceIn(0f, 1f)
        val air = layers.getOrElse(2) { 0f }.coerceIn(0f, 1f)
        val spatial = layers.getOrElse(3) { 0f }.coerceIn(0f, 1f)
        val punch = hitPunch.coerceIn(0f, 1f)
        val d = depth.coerceIn(0.35f, 1.0f)

        // 1. Hardware Equalizer — sculpts Bass, Vocals & HD Air from muffled Lo-Fi to Studio Master!
        equalizer?.let { eq ->
            runCatching {
                if (!eq.enabled) eq.enabled = true
                for (b in 0 until bandCount) {
                    val targetMb: Float = when (bandLayerMap[b]) {
                        0 -> {
                            // Lane 0 (Bass): -11.5 dB muffled -> +4.8 dB deep punchy bass
                            val cut = -1150f * d
                            val boost = (480f + 140f * spatial + 120f * punch) * d
                            cut + (boost - cut) * bass
                        }
                        1 -> {
                            // Lane 1 (Vocals/Mid): -4.2 dB recessed -> +3.6 dB crystal front vocals
                            val cut = -420f * d
                            val boost = (360f + 110f * punch) * d
                            cut + (boost - cut) * vocal
                        }
                        else -> {
                            // Lane 2 (Clarity/Air): -13.8 dB underwater/radio -> +5.2 dB HD sparkle
                            val cut = -1380f * d
                            val boost = (520f + 160f * spatial + 140f * punch) * d
                            cut + (boost - cut) * air
                        }
                    }
                    val clamped = targetMb.roundToInt().coerceIn(minEqMb.toInt(), maxEqMb.toInt()).toShort()
                    eq.setBandLevel(b.toShort(), clamped)
                }
            }
        }

        // 2. Hardware BassBoost — unlocks warm sub-bass punch as Lane 0 fills!
        bassBoost?.let { bb ->
            runCatching {
                val strength = ((bass * 840f + punch * 140f * bass) * d).roundToInt().coerceIn(0, 1000).toShort()
                bb.setStrength(strength)
            }
        }

        // 3. Hardware 3D Virtualizer — opens stereo stage into 3D surround as Lane 3 fills!
        virtualizer?.let { virt ->
            runCatching {
                val strength = ((spatial * 900f + punch * 90f * spatial) * d).roundToInt().coerceIn(0, 1000).toShort()
                virt.setStrength(strength)
            }
        }

        // 4. Studio Mastering Loudness Enhancer — subtle concert polish when all layers shine!
        loudnessEnhancer?.let { le ->
            runCatching {
                val avgAll = (bass + vocal + air + spatial) * 0.25f
                val targetGainMb = ((avgAll * 320f + spatial * 180f + punch * 110f) * d).roundToInt().coerceIn(0, 560)
                le.setTargetGain(targetGainMb)
            }
        }
    }

    /**
     * Smooth real-song volume envelope linked to unlocked audio layers so every tap swells the song
     * dynamically (even on devices/headphones where system AudioEffects are subtle).
     */
    fun computeDynamicSongVolume(layers: FloatArray, hitPunch: Float, depth: Float): Float {
        val avg = ((layers.getOrElse(0) { 0f } + layers.getOrElse(1) { 0f } + layers.getOrElse(2) { 0f } + layers.getOrElse(3) { 0f }) * 0.25f).coerceIn(0f, 1f)
        val floorVol = (1f - 0.38f * depth.coerceIn(0.35f, 1f)).coerceIn(0.58f, 0.85f)
        return (floorVol + (1f - floorVol) * avg + hitPunch.coerceIn(0f, 1f) * 0.06f).coerceIn(0.55f, 1f)
    }

    fun release() {
        runCatching { equalizer?.enabled = false; equalizer?.release() }
        runCatching { bassBoost?.enabled = false; bassBoost?.release() }
        runCatching { virtualizer?.enabled = false; virtualizer?.release() }
        runCatching { loudnessEnhancer?.enabled = false; loudnessEnhancer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudnessEnhancer = null
        attachedSessionId = 0
        bandCount = 0
    }
}

// =====================================================================
// 2. ULTRA-FAST REAL PCM 4-BAND SPECTRAL ONSET ANALYZER
//    Decodes the ACTUAL song audio into Bass / Vocals / Air / 3D onsets
//    so every falling tile matches the real layer happening in the song!
// =====================================================================

private object RealAudioWaveAnalyzer {
    private val completedCache = ConcurrentHashMap<String, RealAudioAnalysisSnapshot>()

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

            // Ultra-fast 1-pole IIR crossover filters separating Bass (<240Hz), Vocals (240..2400Hz), Air (>2400Hz)
            val alphaLow = (1.0 - exp(-2.0 * PI * 240.0 / sampleRate.toDouble())).toFloat()
            val alphaMid = (1.0 - exp(-2.0 * PI * 2400.0 / sampleRate.toDouble())).toFloat()
            val hopSamples = max(128, sampleRate / 50) // 20ms frame resolution (50 Hz)

            val frameTimesMs = ArrayList<Long>(8000)
            val frameRms = ArrayList<Float>(8000)
            val frameFlux = ArrayList<Float>(8000)
            val frameBassFlux = ArrayList<Float>(8000)
            val frameMidFlux = ArrayList<Float>(8000)
            val frameHighFlux = ArrayList<Float>(8000)

            var lpLow = 0f
            var lpMid = 0f
            var sumTotSq = 0f
            var sumBassSq = 0f
            var sumMidSq = 0f
            var sumHighSq = 0f
            var sampleCount = 0

            var prevBass = 0f
            var prevMid = 0f
            var prevHigh = 0f
            var currentPcmTimeMs = max(0L, extractor.sampleTime / 1000L)
            var firstFrameTimeMs = -1L

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastEmitFrameCount = 0
            val maxAnalyzeEndMs = startFromMs + 300_000L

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

                var globalMaxRms = 0.05f
                for (i in 0 until n) if (frameRms[i] > globalMaxRms) globalMaxRms = frameRms[i]

                val detected = ArrayList<RealAudioLayerOnset>(n / 10)
                var lastOnsetMs = -1000L

                for (i in 4 until (n - 3)) {
                    val f = frameFlux[i]
                    if (f < 0.007f) continue
                    if (f < frameFlux[i - 1] || f < frameFlux[i + 1] || f < frameFlux[i - 2] || f < frameFlux[i + 2]) continue

                    val wStart = max(0, i - 10)
                    val wEnd = min(n - 1, i + 10)
                    var localSum = 0f
                    for (k in wStart..wEnd) localSum += frameFlux[k]
                    val localMean = localSum / (wEnd - wStart + 1).toFloat()

                    val rmsNorm = (frameRms[i] / globalMaxRms).coerceIn(0f, 1f)
                    if (f < localMean * 1.26f + 0.005f || rmsNorm < 0.13f) continue

                    val tMs = frameTimesMs[i]
                    if (tMs - lastOnsetMs < 115L) continue
                    lastOnsetMs = tMs

                    // Identify which REAL audio frequency layer drove this onset!
                    val bScore = frameBassFlux[i] * 1.05f
                    val mScore = frameMidFlux[i] * 1.12f
                    val hScore = frameHighFlux[i] * 1.35f
                    val strength = ((f / (localMean + 0.02f)) * 0.34f + rmsNorm * 0.58f).coerceIn(0f, 1f)
                    val isHeavyPeak = rmsNorm >= 0.78f && strength >= 0.74f

                    val dominantLane = when {
                        // Full-spectrum chorus drop / wide peak -> Lane 3 (3D Spatial Master!)
                        isHeavyPeak && bScore > 0.01f && mScore > 0.01f -> 3
                        hScore >= bScore && hScore >= mScore -> 2 // Lane 2 (Clarity & Air)
                        bScore >= mScore -> 0                     // Lane 0 (Bass & Kick)
                        else -> 1                                 // Lane 1 (Vocals & Mid Body)
                    }

                    // Measure real sustained hold duration after onset
                    val peakRms = max(frameRms[i], frameRms[min(n - 1, i + 1)])
                    var holdFrames = 0
                    for (k in (i + 2) until min(n, i + 65)) {
                        if (frameRms[k] >= peakRms * 0.58f && frameFlux[k] < f * 0.85f) {
                            holdFrames++
                        } else break
                    }
                    val sustainMs = if (holdFrames >= 19) (holdFrames * 20L).coerceIn(380L, 1450L) else 0L

                    detected.add(
                        RealAudioLayerOnset(
                            timeMs = tMs,
                            durationMs = sustainMs,
                            strength = strength,
                            dominantLane = dominantLane,
                            isHeavyPeak = isHeavyPeak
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
                                if (ptsUs / 1000L > maxAnalyzeEndMs) inputDone = true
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

                            lpLow += alphaLow * (mono - lpLow)
                            lpMid += alphaMid * (mono - lpMid)
                            val bBass = lpLow
                            val bMid = lpMid - lpLow
                            val bHigh = mono - lpMid

                            sumTotSq += mono * mono
                            sumBassSq += bBass * bBass
                            sumMidSq += bMid * bMid
                            sumHighSq += bHigh * bHigh
                            sampleCount++

                            if (sampleCount >= hopSamples) {
                                val invN = 1.0 / sampleCount.toDouble()
                                val rms = sqrt(sumTotSq * invN).toFloat()
                                val rmsBass = sqrt(sumBassSq * invN).toFloat()
                                val rmsMid = sqrt(sumMidSq * invN).toFloat()
                                val rmsHigh = sqrt(sumHighSq * invN).toFloat()

                                val dBass = max(0f, rmsBass - prevBass)
                                val dMid = max(0f, rmsMid - prevMid)
                                val dHigh = max(0f, rmsHigh - prevHigh)
                                val flux = dBass + dMid + dHigh

                                prevBass = prevBass * 0.55f + rmsBass * 0.45f
                                prevMid = prevMid * 0.55f + rmsMid * 0.45f
                                prevHigh = prevHigh * 0.55f + rmsHigh * 0.45f

                                if (firstFrameTimeMs < 0L) firstFrameTimeMs = currentPcmTimeMs
                                frameTimesMs.add(currentPcmTimeMs)
                                frameRms.add(rms)
                                frameFlux.add(flux)
                                frameBassFlux.add(dBass)
                                frameMidFlux.add(dMid)
                                frameHighFlux.add(dHigh)

                                currentPcmTimeMs += 20L
                                sumTotSq = 0f
                                sumBassSq = 0f
                                sumMidSq = 0f
                                sumHighSq = 0f
                                sampleCount = 0
                            }
                        }

                        val nextEmitThreshold = if (lastEmitFrameCount == 0) 250 else lastEmitFrameCount + 600
                        if (frameTimesMs.size >= nextEmitThreshold) {
                            lastEmitFrameCount = frameTimesMs.size
                            onSnapshot(extractOnsetsFromFrames(isFinal = false))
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
            // Gracefully fall back to BPM+Lyrics rhythmic timing
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    fun buildTilesFromRealAudio(
        snapshot: RealAudioAnalysisSnapshot,
        startFromMs: Long,
        speedMode: TilesSpeedMode,
        idSeedStart: Long
    ): List<SyncedBeatTile> {
        val raw = snapshot.onsets.filter { it.timeMs >= startFromMs }
        if (raw.isEmpty()) return emptyList()

        val out = ArrayList<SyncedBeatTile>(raw.size)
        var nextId = idSeedStart
        var lastHitMs = -1000L
        var lastLane = -1
        var sameLaneStreak = 0

        for (ev in raw) {
            val neededStrength = when (speedMode) {
                TilesSpeedMode.NORMAL -> 0.40f
                TilesSpeedMode.FAST -> 0.27f
                TilesSpeedMode.INSANE -> 0.17f
            }
            if (ev.timeMs - lastHitMs < speedMode.minOnsetGapMs) continue
            if (ev.strength < neededStrength && !ev.isHeavyPeak && ev.durationMs < 380L) continue

            var lane = ev.dominantLane.coerceIn(0, 3)
            // Keep gameplay fun & balanced across all 4 audio layers without stalling on one lane
            if (lane == lastLane) {
                sameLaneStreak++
                if (sameLaneStreak >= 2 || (ev.timeMs - lastHitMs) < 330L) {
                    lane = (lane + 1 + (ev.timeMs % 2L).toInt()) % 4
                    sameLaneStreak = 0
                }
            } else {
                sameLaneStreak = 0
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
            out.add(
                SyncedBeatTile(
                    id = nextId++,
                    lane = lane,
                    hitTimeMs = ev.timeMs,
                    durationMs = if (kind == TileKind.LONG_HOLD) ev.durationMs else 0L,
                    kind = kind
                )
            )
            lastHitMs = ev.timeMs
            lastLane = lane
        }
        return out
    }
}

// =====================================================================
// 3. FALLBACK STUDIO BPM + SYNCED LYRICS ENGINE (WHILE PCM DECODES)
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
            syncLabelHe = "${estBpm.roundToInt()} BPM • מסנכרן שכבות אודיו...",
            syncLabelEn = "${estBpm.roundToInt()} BPM • Syncing Audio Layers..."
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
            syncLabelHe = "${finalBpm.roundToInt()} BPM • שכבות אודיו חיות",
            syncLabelEn = "${finalBpm.roundToInt()} BPM • Live Audio Layers"
        )
        profileCache[track.id] = res
        res
    }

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
        // Cycle naturally through Bass(0) -> Vocals(1) -> Air(2) -> 3D(3) so all 4 layers get sculpted!
        val pattern = intArrayOf(0, 1, 2, 1, 0, 2, 3, 1)
        var t = max(startFromMs, 500L)
        var beatIdx = 0
        while (t < safeDuration - 500L) {
            val lane = pattern[beatIdx % pattern.size]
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
                    kind = kind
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
                    text = str.t("Magic Tiles • שכבות סאונד חיות", "Magic Tiles • Live Song Layers"),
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
                                brush = Brush.linearGradient(listOf(Color(0xFFFF5286), Color(0xFF38C6FF), Color(0xFF2EE6A6), Color(0xFFC084FC))),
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
                                Triple(0, 0.56f, SongAudioLayer.BASS.color),
                                Triple(1, 0.08f, SongAudioLayer.VOCALS.color),
                                Triple(2, 0.34f, SongAudioLayer.CLARITY.color),
                                Triple(3, 0.20f, SongAudioLayer.SPATIAL.color)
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
                            text = str.t("אריחי קסם • שכבות סאונד", "Magic Tiles • Audio Layers"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Black,
                            fontSize = 16.5.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (likedCount > 0) {
                                str.t(
                                    "כל לחיצה פותחת באס, שירה, בהירות ו-3D ישירות ב-$likedCount השירים שאהבת!",
                                    "Every tap unlocks real Bass, Vocals, HD Air & 3D in your $likedCount Liked Songs!"
                                )
                            } else {
                                str.t(
                                    "כל לחיצה פותחת באס, שירה, בהירות HD ו-3D ישירות בתוך השיר המתנגן!",
                                    "Every tap unlocks real Bass, Vocals, HD Clarity & 3D inside the real song!"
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
// 5. FULL-SCREEN MAGIC TILES STAGE — 4 REAL AUDIO LAYERS SCULPTING THE SONG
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

    // Real-time 4-layer hardware AudioEffect DSP engine attached directly to ExoPlayer!
    val dspEngine = remember { LiveSongLayerDspEngine() }
    var dspDepth by remember { mutableStateOf(DspSculptDepth.DRAMATIC) }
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

    // 4 Live Real-Time Audio Layer Charge Levels (0f = Lo-Fi filtered, 1f = Full Studio Master!)
    val layerLevels = remember { FloatArray(4) { 0.12f } }
    var hitPunchImpulse by remember { mutableFloatStateOf(0f) }
    var avgLayerQualityPct by remember { mutableIntStateOf(12) }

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

    val qualityTierLabel = when {
        avgLayerQualityPct >= 86 -> str.t("3D MASTER HD • $avgLayerQualityPct%", "3D MASTER HD • $avgLayerQualityPct%")
        avgLayerQualityPct >= 62 -> str.t("סטודיו HI-FI • $avgLayerQualityPct%", "HI-FI STUDIO • $avgLayerQualityPct%")
        avgLayerQualityPct >= 34 -> str.t("סטריאו נקי • $avgLayerQualityPct%", "CLEAN STEREO • $avgLayerQualityPct%")
        else -> str.t("LO-FI גולמי • $avgLayerQualityPct%", "RAW LO-FI • $avgLayerQualityPct%")
    }
    val qualityTierColor = when {
        avgLayerQualityPct >= 86 -> Color(0xFFFFD54F)
        avgLayerQualityPct >= 62 -> Color(0xFF2EE6A6)
        avgLayerQualityPct >= 34 -> Color(0xFF38C6FF)
        else -> Color(0xFFFF8A80)
    }

    fun restoreNormalAppAudio() {
        sourWarpJob?.cancel()
        sourWarpJob = null
        dspEngine.release()
        val userPitch = SonifyAudioLabStore.ensureLoaded(context).pitchMultiplier
        val userSpeed = latestState.settings.playbackSpeed
        SonifyPitchEngine.applyLivePitch(
            audioEngine = vm.audioEngine,
            speed = userSpeed,
            pitchMultiplier = userPitch,
            isWebEngine = latestState.isUsingWebEngine
        )
        runCatching { vm.audioEngine.player.volume = 1f }
        runCatching { vm.audioEngine.applySettings(latestState.settings) }
        runCatching { vm.audioEngine.applyAudioLabNow() }
    }

    fun pushCurrentDspToSong(forceImmediate: Boolean = false) {
        if (phase != TilesGamePhase.PLAYING) return
        dspEngine.applyLayers(
            playerObj = vm.audioEngine.player,
            layers = layerLevels,
            hitPunch = hitPunchImpulse,
            depth = dspDepth.depthScale,
            forceImmediate = forceImmediate
        )
        val vol = dspEngine.computeDynamicSongVolume(layerLevels, hitPunchImpulse, dspDepth.depthScale)
        runCatching { vm.audioEngine.player.volume = vol }
        avgLayerQualityPct = (((layerLevels[0] + layerLevels[1] + layerLevels[2] + layerLevels[3]) * 25f).roundToInt()).coerceIn(0, 100)
    }

    DisposableEffect(Unit) {
        onDispose {
            restoreNormalAppAudio()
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
            tiles.addAll(newTiles)
        } else {
            val cutoffMs = (visualSongPosMs + speedMode.approachWindowMs + 220f).toLong()
            tiles.removeAll { it.hitTimeMs >= cutoffMs && !it.isHit && !it.isHolding }
            tiles.addAll(newTiles.filter { it.hitTimeMs >= cutoffMs })
            tiles.sortBy { it.hitTimeMs }
        }
    }

    val currentMediaUri = remember(activeTrack?.id, state.isPlaying, state.isBusyLoading) {
        if (!state.isUsingWebEngine) {
            runCatching { vm.audioEngine.player.currentMediaItem?.localConfiguration?.uri }.getOrNull()
        } else null
    }

    LaunchedEffect(activeTrack?.id, currentMediaUri, speedMode) {
        val trk = activeTrack ?: return@LaunchedEffect
        val isNewTrack = chartTrackId != trk.id
        if (isNewTrack) {
            chartTrackId = trk.id
            realAudioSnapshot = null
            hasRealAudioLock = false
        }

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

        launch {
            val liveProf = FallbackSongRhythmEngine.fetchLiveRhythmProfile(trk, state.lyrics, vm.videoStreamHttp)
            if (activeTrack?.id == trk.id) rhythmProfile = liveProf
        }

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

    fun restoreCleanPitchOnly() {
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
    }

    fun ensureLikedMusicPlaying() {
        restoreCleanPitchOnly()
        val pool = latestPool
        if (pool.isEmpty()) return
        val cur = latestState.currentTrack
        val inPool = cur != null && pool.any { it.id == cur.id }
        if (inPool) {
            if (!latestState.isPlaying) {
                vm.togglePlayPause()
            }
        } else {
            vm.playTrack(pool.first(), pool, autoPlay = true)
        }
        musicWaitingForTap = false
        pushCurrentDspToSong(forceImmediate = true)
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

    /**
     * On mistake:
     * 1) Immediately collapses all 4 audio quality layers back to muffled Lo-Fi radio!
     * 2) Warps the REAL playing song off-key (sour pitch detune) via SonifyPitchEngine!
     */
    fun triggerLayerCollapseAndSourWarp(lane: Int, labelHe: String, labelEn: String) {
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
        hitPunchImpulse = 0f

        // Collapse song layers back to thin muffled Lo-Fi immediately so player HEARS the drop in quality!
        for (i in 0..3) {
            layerLevels[i] = (layerLevels[i] * 0.22f).coerceAtMost(0.14f)
        }
        pushCurrentDspToSong(forceImmediate = true)

        triggerShake()
        pushJudgement(
            if (isEn) "$labelEn ♯♭" else "$labelHe ♯♭",
            if (isEn) "LAYERS LOST • LO-FI" else "השכבות נפלו • זיוף",
            Color(0xFFFF4D6D)
        )

        val basePitch = SonifyAudioLabStore.ensureLoaded(context).pitchMultiplier
        val baseSpeed = latestState.settings.playbackSpeed
        val goFlat = isFatal || Random.nextBoolean()
        val sourFactor = if (goFlat) 0.885f else 1.112f

        sourWarpJob?.cancel()
        if (isFatal) {
            phase = TilesGamePhase.GAME_OVER
            musicWaitingForTap = false
            bestScore = MagicTilesHighScoreStore.updateBest(context, score)
            sourWarpJob = scope.launch {
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.90f, basePitch * 0.87f, latestState.isUsingWebEngine)
                delay(145L)
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.78f, basePitch * 0.74f, latestState.isUsingWebEngine)
                delay(160L)
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.66f, basePitch * 0.62f, latestState.isUsingWebEngine)
                delay(150L)
                pauseLikedMusicNow()
                restoreNormalAppAudio()
            }
        } else {
            musicWaitingForTap = !endlessPracticeMode
            sourWarpJob = scope.launch {
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.93f, basePitch * sourFactor, latestState.isUsingWebEngine)
                delay(185L)
                val wobbleFactor = if (goFlat) 0.935f else 1.06f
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
        restoreNormalAppAudio()
        tiles.clear()
        particles.clear()
        shockwaves.clear()
        activePointerToTileId.clear()
        activePointerToLane.clear()
        for (i in 0..3) {
            laneFlash[i] = 0f
            laneErrorFlash[i] = 0f
            laneKeyPress[i] = 0f
            layerLevels[i] = 0.12f
        }
        avgLayerQualityPct = 12
        hitPunchImpulse = 0f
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
        restoreCleanPitchOnly()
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

        // Begin in raw muffled Lo-Fi so the player immediately hears every tile opening up the song!
        for (i in 0..3) layerLevels[i] = 0.10f
        layerLevels[startLane.coerceIn(0, 3)] = 0.55f
        hitPunchImpulse = 0.65f

        phase = TilesGamePhase.PLAYING
        ensureLikedMusicPlaying()
        val curTrack = activeTrack
        val startPosMs = if (curTrack != null && latestState.currentTrack?.id == curTrack.id) {
            readRealSongPositionMs()
        } else 0L
        visualSongPosMs = startPosMs.toFloat()

        val snap = realAudioSnapshot
        if (snap != null && snap.trackId == curTrack?.id && snap.onsets.size >= 4) {
            val realTiles = RealAudioWaveAnalyzer.buildTilesFromRealAudio(
                snapshot = snap,
                startFromMs = startPosMs + 650L,
                speedMode = speedMode,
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

        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val laneW = boardWidthPx / 4f
        val startLayer = SongAudioLayer.forLane(startLane)
        laneFlash[startLayer.laneIndex] = 1f
        laneKeyPress[startLayer.laneIndex] = 1f
        spawnHitParticles(
            cx = (startLayer.laneIndex + 0.5f) * laneW,
            cy = boardHeightPx * hitLineNorm,
            color = startLayer.color,
            count = 24
        )
        pushJudgement(
            if (isEn) "LAYERS ACTIVE!" else "שכבות סאונד פעילות!",
            startLayer.fullLabel(isEn),
            startLayer.color
        )
    }

    // 60 FPS Song-Timeline-Locked Physics, Layer Sculpting & Starfield Loop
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

                // Gentle organic layer breathing so hitting tiles visibly & audibly keeps the mix rich!
                val comboFloor = when {
                    combo >= 25 -> 0.62f
                    combo >= 12 -> 0.44f
                    combo >= 5 -> 0.28f
                    else -> 0.10f
                }
                val decayRate = if (feverLevel >= 2) 0.045f else 0.085f
                for (i in 0..3) {
                    val isHoldingThisLane = tiles.any { it.isHolding && it.lane == i }
                    if (isHoldingThisLane) {
                        layerLevels[i] = (layerLevels[i] + dt * 0.65f).coerceAtMost(1f)
                    } else if (layerLevels[i] > comboFloor) {
                        layerLevels[i] = (layerLevels[i] - dt * decayRate).coerceAtLeast(comboFloor)
                    }
                }
                if (hitPunchImpulse > 0f) {
                    hitPunchImpulse = (hitPunchImpulse - dt * 3.8f).coerceAtLeast(0f)
                }

                // Continuously push live 4-layer DSP parameters to the real playing song (~24Hz throttled)
                if (audioPlayingNow) {
                    pushCurrentDspToSong(forceImmediate = false)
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
                    if (activeLine != currentLyricBanner) currentLyricBanner = activeLine
                }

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
                        hitPunchImpulse = max(hitPunchImpulse, 0.35f)
                        if (Random.nextFloat() < 0.55f) {
                            val lw = boardWidthPx / 4f
                            spawnHitParticles(
                                cx = (t.lane + 0.5f) * lw,
                                cy = boardHeightPx * hitLineNorm,
                                color = SongAudioLayer.forLane(t.lane).color,
                                count = 2
                            )
                        }
                        if (t.holdProgress >= 0.95f) {
                            t.isHolding = false
                            t.isHit = true
                            layerLevels[t.lane] = 1f
                            hitPunchImpulse = 1f
                            pushCurrentDspToSong(forceImmediate = true)
                            val holdBonus = 36 * (1 + feverLevel)
                            score += holdBonus
                            popScoreBadge()
                            val lyr = SongAudioLayer.forLane(t.lane)
                            pushJudgement(
                                if (isEn) "${lyr.shortEn} 100%!" else "${lyr.shortHe} 100%!",
                                "+$holdBonus",
                                lyr.color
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
                    triggerLayerCollapseAndSourWarp(mt.lane, "פספוס!", "MISS!")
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
            triggerLayerCollapseAndSourWarp(lane, "לחיצה שגויה!", "WRONG LANE!")
            return
        }

        // HIT! Boost this lane's REAL audio layer & studio quality directly on the playing song!
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        laneFlash[lane] = 1f

        val timingErrMs = abs(candidate.hitTimeMs - songMsNow)
        val isGolden = candidate.kind == TileKind.GOLDEN
        val isLongHold = candidate.kind == TileKind.LONG_HOLD && candidate.durationMs >= 300L
        val hitLayer = SongAudioLayer.forLane(lane)

        if (isGolden) {
            // Golden Chorus Surge -> blasts ALL 4 audio layers toward 100% 3D Master!
            for (i in 0..3) {
                layerLevels[i] = (layerLevels[i] + 0.45f).coerceAtMost(1f)
            }
            hitPunchImpulse = 1f
        } else {
            val boostAmt = if (timingErrMs <= 155L) 0.52f else 0.36f
            layerLevels[lane] = (layerLevels[lane] + boostAmt).coerceAtMost(1f)
            // Also give neighboring layers a small cohesive mix lift so the whole song blooms!
            for (i in 0..3) {
                if (i != lane) layerLevels[i] = (layerLevels[i] + 0.08f).coerceAtMost(1f)
            }
            hitPunchImpulse = if (timingErrMs <= 155L) 0.90f else 0.60f
        }

        ensureLikedMusicPlaying()
        pushCurrentDspToSong(forceImmediate = true)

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

        val layerBadge = "+${hitLayer.shortLabel(isEn)}"
        val burstColor: Color
        val pts: Int
        when {
            restoredHeart -> {
                perfectCount++
                pts = 50 * feverMult
                burstColor = Color(0xFFFF4D6D)
                pushJudgement(if (isEn) "HEART RESTORED! +❤" else "לב שוחזר! +❤", "$layerBadge • +$pts", burstColor)
            }
            isGolden -> {
                perfectCount++
                pts = 65 * feverMult * goldMult
                burstColor = Color(0xFFFFD54F)
                pushJudgement(if (isEn) "ALL LAYERS BOOST!" else "בוסט לכל השכבות!", "HD MASTER • +$pts", burstColor)
            }
            timingErrMs <= 150L -> {
                perfectCount++
                pts = 40 * feverMult
                burstColor = hitLayer.color
                pushJudgement(if (isEn) "PERFECT!" else "מושלם!", "$layerBadge • +$pts", burstColor)
            }
            timingErrMs <= 265L -> {
                greatCount++
                pts = 24 * feverMult
                burstColor = hitLayer.color
                pushJudgement(if (isEn) "GREAT!" else "מעולה!", "$layerBadge • +$pts", burstColor)
            }
            else -> {
                greatCount++
                pts = 14 * feverMult
                burstColor = Color(0xFFC084FC)
                pushJudgement(if (isEn) "GOOD" else "טוב", "$layerBadge • +$pts", burstColor)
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
            restoreNormalAppAudio()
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
            // FULL-SCREEN 60 FPS GPU STAGE + 4-LAYER LIVE PIANO DECK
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
                val avgLayers = ((layerLevels[0] + layerLevels[1] + layerLevels[2] + layerLevels[3]) * 0.25f).coerceIn(0f, 1f)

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

                // Stage vibrancy visibly grows from dim monochrome Lo-Fi into blazing Aurora HD as layers charge!
                val stageVitality = (0.30f + 0.70f * avgLayers).coerceIn(0.30f, 1f)
                val feverTint = when {
                    sourGlitch > 0.25f -> Color(0xFFFF2A5F)
                    feverLevel >= 2 -> Color(0xFFFF4FD8)
                    feverLevel == 1 -> Color(0xFF38C6FF)
                    else -> lerp(Color(0xFF38C6FF), albumGlow, 0.42f)
                }
                val secondaryTint = when {
                    sourGlitch > 0.25f -> Color(0xFFFF6B00)
                    feverLevel >= 2 -> Color(0xFFFFD54F)
                    feverLevel == 1 -> Color(0xFFC084FC)
                    else -> Color(0xFF7B52FF)
                }

                // 1. Living Aurora Backdrop (blooms brighter as you unlock audio layers!)
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to lerp(Color(0xFF070A16), feverTint, (0.12f + 0.16f * realAudioPulse) * stageVitality),
                        0.44f to Color(0xFF060914),
                        0.80f to lerp(Color(0xFF0B1228), secondaryTint, (0.11f + 0.12f * realAudioPulse) * stageVitality),
                        1f to Color(0xFF03050C)
                    )
                )

                val orb1X = w * (0.26f + 0.18f * sin(tSec * 0.65f))
                val orb1Y = h * (0.24f + 0.06f * cos(tSec * 0.52f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to feverTint.copy(alpha = ((0.18f + 0.20f * realAudioPulse + 0.08f * feverLevel) * stageVitality).coerceAtMost(0.50f)),
                        1f to Color.Transparent,
                        center = Offset(orb1X, orb1Y),
                        radius = w * (0.72f + 0.12f * realAudioPulse)
                    ),
                    radius = w * (0.72f + 0.12f * realAudioPulse),
                    center = Offset(orb1X, orb1Y)
                )
                val orb2X = w * (0.76f - 0.18f * cos(tSec * 0.58f))
                val orb2Y = h * (0.62f + 0.05f * sin(tSec * 0.78f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to secondaryTint.copy(alpha = ((0.15f + 0.16f * realAudioPulse + 0.07f * feverLevel) * stageVitality).coerceAtMost(0.44f)),
                        1f to Color.Transparent,
                        center = Offset(orb2X, orb2Y),
                        radius = w * 0.72f
                    ),
                    radius = w * 0.72f,
                    center = Offset(orb2X, orb2Y)
                )

                // 2. Hyperspace Starfield
                val trailLenPx = (2f + feverLevel * 9f + realAudioPulse * 5f).dp.toPx()
                for (st in warpStars) {
                    val sx = st.xNorm * w
                    val sy = st.yNorm * hitY
                    val starCol = when (st.tintIdx) {
                        0 -> Color.White
                        1 -> feverTint
                        else -> secondaryTint
                    }.copy(alpha = (0.20f + 0.62f * st.depth) * stageVitality)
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

                // 3. 4-Band Color-Coded Real Audio Waveform Equalizer Horizon!
                val barCount = 28
                val barW = w / barCount
                for (b in 0 until barCount) {
                    val bandLane = (b * 4 / barCount).coerceIn(0, 3)
                    val bandLayerCol = SongAudioLayer.forLane(bandLane).color
                    val bandCharge = (0.22f + 0.78f * layerLevels[bandLane])
                    val glitchJitter = if (sourGlitch > 0.05f) (sin(b * 3.7f + tSec * 44f) * 0.48f * sourGlitch) else 0f
                    val barEnergy = if (snap != null && snap.energyTimeline.isNotEmpty()) {
                        val centerIdx = ((songMsNow.toLong() - snap.timelineStartMs) / 20L).toInt()
                        val offsetIdx = (centerIdx + (b - barCount / 2)).coerceIn(0, snap.energyTimeline.lastIndex)
                        (snap.energyTimeline[offsetIdx] * 3.4f * bandCharge + glitchJitter).coerceIn(0.06f, 1.25f)
                    } else {
                        ((0.20f + 0.52f * realAudioPulse + 0.28f * abs(sin(tSec * 4.0f + b * 0.50f))) * bandCharge + glitchJitter).coerceIn(0.06f, 1.25f)
                    }
                    val barH = (12.dp.toPx() + 72.dp.toPx() * barEnergy) * (if (phase == TilesGamePhase.PLAYING && !musicWaitingForTap) 1f else 0.18f)
                    val bx = b * barW + barW * 0.22f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to bandLayerCol.copy(alpha = 0.34f + 0.26f * layerLevels[bandLane]),
                            1f to Color.Transparent,
                            startY = hitY - barH,
                            endY = hitY
                        ),
                        topLeft = Offset(bx, hitY - barH),
                        size = Size(barW * 0.56f, barH),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                // 4. 4-Lane Liquid Glass Rails + Per-Layer Ambient Column Glow
                for (lane in 0..3) {
                    val lx = lane * laneW
                    val lCol = SongAudioLayer.forLane(lane).color
                    val flash = max(laneFlash[lane], laneKeyPress[lane] * 0.55f)
                    val err = laneErrorFlash[lane]
                    val layerGlow = layerLevels[lane] * 0.14f
                    if (layerGlow > 0.02f && err <= 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.65f to lCol.copy(alpha = layerGlow),
                                1f to lCol.copy(alpha = layerGlow * 1.4f)
                            ),
                            topLeft = Offset(lx, 0f),
                            size = Size(laneW, h)
                        )
                    }
                    if (flash > 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.35f to lCol.copy(alpha = 0.24f * flash),
                                0.78f to Color.White.copy(alpha = 0.38f * flash),
                                1f to lCol.copy(alpha = 0.28f * flash)
                            ),
                            topLeft = Offset(lx, 0f),
                            size = Size(laneW, h)
                        )
                    }
                    if (err > 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.45f to Color(0xFFFF1744).copy(alpha = 0.46f * err),
                                1f to Color(0xFFFF5252).copy(alpha = 0.64f * err)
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

                // 5. Render Falling Layer-Colored 3D Liquid-Glass Tiles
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
                    val laneLayerColor = SongAudioLayer.forLane(t.lane).color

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
                            primaryCol = lerp(Color(0xFF101C3B), laneLayerColor, 0.52f)
                            bottomCol = Color(0xFF070E24)
                            rimCol = laneLayerColor
                        }
                        else -> {
                            primaryCol = lerp(Color(0xFF0F1830), laneLayerColor, 0.30f)
                            bottomCol = Color(0xFF050914)
                            rimCol = laneLayerColor
                        }
                    }

                    drawRoundRect(
                        color = rimCol.copy(alpha = (if (t.isHolding || t.kind == TileKind.GOLDEN) 0.46f else 0.24f) * alpha),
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
                                    0.45f to laneLayerColor,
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
                            color = laneLayerColor.copy(alpha = 0.80f * alpha),
                            radius = (15.5f + 3f * realAudioPulse).dp.toPx(),
                            center = Offset(centerX, headY),
                            style = Stroke(width = 2.dp.toPx())
                        )
                    } else {
                        // Mini equalizer / layer wave glyph inside each tile!
                        val cx = tx + tw / 2f
                        val cy = ty + th * 0.56f
                        val glyphCol = (if (t.kind == TileKind.GOLDEN) Color.White else rimCol).copy(alpha = 0.82f * alpha)
                        val barHeights = floatArrayOf(8f, 16f, 11f, 18f, 9f)
                        val spacing = 5.2.dp.toPx()
                        val startX = cx - spacing * 2f
                        for (k in barHeights.indices) {
                            val bh = barHeights[k].dp.toPx() * (0.75f + 0.30f * realAudioPulse)
                            val bx = startX + k * spacing
                            drawLine(
                                color = glyphCol,
                                start = Offset(bx, cy - bh * 0.5f),
                                end = Offset(bx, cy + bh * 0.5f),
                                strokeWidth = 2.3.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.88f * alpha),
                            0.5f to rimCol.copy(alpha = 0.84f * alpha),
                            1f to rimCol.copy(alpha = 0.44f * alpha),
                            startY = ty,
                            endY = ty + th
                        ),
                        topLeft = Offset(tx, ty),
                        size = Size(tw, th),
                        cornerRadius = tileCorner,
                        style = Stroke(width = (if (t.isHolding || t.kind == TileKind.GOLDEN) 2.3f else 1.5f).dp.toPx())
                    )
                }

                // 6. Interactive 3D 4-Layer Mastering Deck Below the Hit-Line (with LIVE Layer VU Fills!)
                val deckTop = hitY + 2.dp.toPx()
                val deckH = (h - deckTop).coerceAtLeast(44f)
                val keyPadX = 3.dp.toPx()
                for (lane in 0..3) {
                    val lCol = SongAudioLayer.forLane(lane).color
                    val press = laneKeyPress[lane].coerceIn(0f, 1f)
                    val charge = layerLevels[lane].coerceIn(0f, 1f)
                    val kx = lane * laneW + keyPadX
                    val kw = (laneW - keyPadX * 2f).coerceAtLeast(10f)
                    val pressShift = press * 6.dp.toPx()
                    val kTop = deckTop + pressShift
                    val kH = (deckH - pressShift).coerceAtLeast(24f)
                    val keyGlow = lerp(Color(0xFF10182E), lCol, (charge * 0.35f + press * 0.55f).coerceIn(0f, 0.90f))

                    // Glass key body
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to keyGlow.copy(alpha = 0.68f + 0.24f * press),
                            0.48f to Color(0xFF0A0F1E).copy(alpha = 0.88f),
                            1f to Color(0xFF040710).copy(alpha = 0.96f),
                            startY = kTop,
                            endY = kTop + kH
                        ),
                        topLeft = Offset(kx, kTop),
                        size = Size(kw, kH),
                        cornerRadius = CornerRadius(13.dp.toPx(), 13.dp.toPx())
                    )

                    // Live glowing vertical audio-layer charge bar rising from bottom of key!
                    val fillH = (kH * charge * 0.72f).coerceAtLeast(4.dp.toPx())
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to lCol.copy(alpha = 0.42f + 0.25f * press),
                            1f to lCol.copy(alpha = 0.08f),
                            startY = kTop + kH - fillH,
                            endY = kTop + kH
                        ),
                        topLeft = Offset(kx + 2.dp.toPx(), kTop + kH - fillH),
                        size = Size((kw - 4.dp.toPx()).coerceAtLeast(4f), fillH),
                        cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                    )

                    // Specular top bevel of key
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.30f + 0.45f * press),
                            0.35f to lCol.copy(alpha = 0.22f + 0.40f * charge),
                            1f to Color.Transparent,
                            startY = kTop,
                            endY = kTop + kH
                        ),
                        topLeft = Offset(kx, kTop),
                        size = Size(kw, kH),
                        cornerRadius = CornerRadius(13.dp.toPx(), 13.dp.toPx()),
                        style = Stroke(width = (1.1f + 1.2f * press).dp.toPx())
                    )
                }

                // 7. Luminous Crystal Laser Hit-Line pulsing on real audio energy!
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.5f to feverTint.copy(alpha = 0.30f + 0.30f * realAudioPulse),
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
                            SongAudioLayer.BASS.color,
                            SongAudioLayer.VOCALS.color,
                            Color.White.copy(alpha = 0.96f),
                            SongAudioLayer.CLARITY.color,
                            SongAudioLayer.SPATIAL.color
                        )
                    ),
                    start = Offset(0f, hitY),
                    end = Offset(w, hitY),
                    strokeWidth = (2.4f + 1.2f * realAudioPulse).dp.toPx()
                )
                for (lane in 0..3) {
                    val cx = (lane + 0.5f) * laneW
                    val lCol = SongAudioLayer.forLane(lane).color
                    val nodeR = (5.2f + 5.0f * laneFlash[lane] + 1.8f * realAudioPulse).dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = 0.74f + 0.26f * laneFlash[lane]),
                        radius = nodeR,
                        center = Offset(cx, hitY)
                    )
                    drawCircle(
                        color = lCol.copy(alpha = 0.65f),
                        radius = nodeR * 1.95f,
                        center = Offset(cx, hitY),
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                }

                // 8. Expanding Neon Shockwaves & Spark Particles
                for (sw in shockwaves) {
                    val p = sw.progress.coerceIn(0f, 1f)
                    val radius = 14.dp.toPx() + 68.dp.toPx() * p
                    drawCircle(
                        color = sw.color.copy(alpha = (1f - p) * 0.84f),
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

                // 9. Fever Side Aura + Sour Chromatic Glitch Scanlines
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
                            1f to Color(0xFFFF1744).copy(alpha = 0.44f * sourGlitch),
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
            // NON-INTERACTIVE BOTTOM LAYER LABELS ON THE 4 PIANO KEYS
            // =========================================================
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                @Suppress("UNUSED_VARIABLE")
                val redrawTick = frameTick
                SongAudioLayer.entries.forEach { layer ->
                    val pct = (layerLevels[layer.laneIndex] * 100f).roundToInt().coerceIn(0, 100)
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = layer.shortLabel(isEn),
                            color = if (pct >= 60) Color.White else layer.color.copy(alpha = 0.85f),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1
                        )
                        Text(
                            text = "$pct%",
                            color = layer.color,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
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
                            restoreNormalAppAudio()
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
                                    str.t("מסונכרן ל-4 שכבות האודיו של השיר", "4-Band Real Audio Synced")
                                } else {
                                    rhythmProfile?.syncLabel(isEn) ?: nowPlayingTrack.artist
                                }
                                Text(
                                    text = syncSub,
                                    color = if (hasRealAudioLock) Color(0xFF2EE6A6) else Color(0xFF7CE8FF),
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = {
                                    restoreCleanPitchOnly()
                                    vm.skipNext()
                                    if (phase == TilesGamePhase.PLAYING) ensureLikedMusicPlaying()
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
                                        restoreCleanPitchOnly()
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
                        // Live DSP Layer Sculpt Depth Toggle (Deep -> Balanced -> Subtle)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.50f))
                                .border(1.dp, Color(0xFF38C6FF).copy(alpha = 0.55f), RoundedCornerShape(50))
                                .clickable {
                                    dspDepth = dspDepth.next()
                                    if (phase == TilesGamePhase.PLAYING) {
                                        pushCurrentDspToSong(forceImmediate = true)
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Rounded.Tune, "Layer Depth", tint = Color(0xFF38C6FF), modifier = Modifier.size(15.dp))
                            Text(dspDepth.label(isEn), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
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
                                    Brush.horizontalGradient(
                                        listOf(
                                            SongAudioLayer.BASS.color,
                                            SongAudioLayer.VOCALS.color,
                                            SongAudioLayer.CLARITY.color,
                                            SongAudioLayer.SPATIAL.color
                                        )
                                    )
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
                            fontSize = 34.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.graphicsLayer {
                                scaleX = scorePopScale.value
                                scaleY = scorePopScale.value
                            }
                        )
                        // Live Real-Time Song Quality Tier Pill (LO-FI -> STEREO -> HI-FI -> 3D MASTER!)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.56f))
                                .border(1.dp, qualityTierColor.copy(alpha = 0.65f), RoundedCornerShape(50))
                                .padding(horizontal = 9.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Rounded.GraphicEq, null, tint = qualityTierColor, modifier = Modifier.size(12.dp))
                            Text(
                                text = qualityTierLabel,
                                color = qualityTierColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Black
                            )
                            if (combo >= 2) {
                                Text(
                                    text = "• ×$combo",
                                    color = Color.White,
                                    fontSize = 10.sp,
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
                        CircularProgressIndicator(color = Color(0xFF38C6FF), strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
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
                            text = str.t("האיכות נפלה! לחץ על האריח הבא לשחרר את הסאונד", "Quality dropped! Tap the next tile to restore layers"),
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // Floating Judgement Popup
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
                        text = str.t("אריחי קסם • שכבות סאונד", "Magic Tiles • Audio Layers"),
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (usingLikedPlaylist) {
                            str.t(
                                "כל לחיצה מוסיפה שכבת סאונד ואיכות אמיתית (באס, שירה, בהירות ו-3D) ל-${likedPool.size} השירים שאהבת!",
                                "Every tap adds real Bass, Vocals, HD Air & 3D quality directly to your ${likedPool.size} Liked Songs!"
                            )
                        } else {
                            str.t(
                                "כל לחיצה מוסיפה באס, שירה, בהירות HD ו-3D ישירות לשיר עצמו!",
                                "Every tap adds real Bass, Vocals, HD Clarity & 3D directly to the song!"
                            )
                        },
                        color = Color(0xFFBBD6FA),
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(12.dp))

                    // 4 Layer Legend Badges
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SongAudioLayer.entries.forEach { layer ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(layer.color.copy(alpha = 0.16f))
                                    .border(1.dp, layer.color.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = layer.shortLabel(isEn),
                                    color = layer.color,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Black,
                                    maxLines = 1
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
                                        .border(1.dp, if (sel) Color(0xFF38C6FF) else Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
                                        .clickable {
                                            vm.playTrack(trk, likedPool, autoPlay = false)
                                        }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Rounded.MusicNote, null, tint = if (sel) Color(0xFF38C6FF) else SpotifySubtle, modifier = Modifier.size(13.dp))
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
                                    listOf(Color(0xFF38C6FF), Color(0xFF5D6BFF), Color(0xFFC084FC))
                                )
                            )
                            .border(2.5.dp, Color.White.copy(alpha = 0.92f), RoundedCornerShape(22.dp))
                            .clickable { startFromTap(1) },
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.GraphicEq, null, tint = Color(0xFF050914), modifier = Modifier.size(38.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = str.t("התחל", "START"),
                                color = Color(0xFF050914),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black
                            )
                            Text(
                                text = str.t("לחץ לפתוח סאונד", "TAP TO SCULPT"),
                                color = Color(0xFF050914).copy(alpha = 0.78f),
                                fontSize = 9.5.sp,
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
                        .border(1.dp, Color(0xFF38C6FF).copy(alpha = 0.60f), RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xEE0D1326))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(str.t("המשחק מושהה", "Game Paused"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DspSculptDepth.entries.forEach { d ->
                                FilterChip(
                                    selected = dspDepth == d,
                                    onClick = { dspDepth = d },
                                    label = { Text(d.label(isEn), fontSize = 11.5.sp) }
                                )
                            }
                        }
                        Button(
                            onClick = {
                                phase = TilesGamePhase.PLAYING
                                if (!musicWaitingForTap) ensureLikedMusicPlaying()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38C6FF), contentColor = Color(0xFF050812)),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth().height(46.dp)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("המשך משחק", "Resume"), fontWeight = FontWeight.Black)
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
                            Brush.linearGradient(listOf(SongAudioLayer.BASS.color, SongAudioLayer.VOCALS.color, SongAudioLayer.CLARITY.color, SongAudioLayer.SPATIAL.color)),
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
                            color = Color(0xFF38C6FF),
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
                                Text("$perfectCount", color = Color(0xFF38C6FF), fontSize = 18.sp, fontWeight = FontWeight.Black)
                                Text(str.t("מושלם", "Perfect"), color = SpotifySubtle, fontSize = 11.sp)
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        Button(
                            onClick = { resetAndPrepareReady() },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38C6FF), contentColor = Color(0xFF050812)),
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
