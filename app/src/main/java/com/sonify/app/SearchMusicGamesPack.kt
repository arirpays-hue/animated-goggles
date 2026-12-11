@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.audiofx.AudioEffect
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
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
// MAGIC TILES PRO — LIVE SONG CONDUCTOR + CINEMATIC LONG-PRESS ENGINE
// (APPEARS ONLY ON 2 EXACT SEARCH QUERIES: "תווי השיר" OR "magic tiles")
//
// Core "You Are Playing The Song" Mechanic:
//   - Between taps, the real song breathes down into a softer filtered bed;
//     EVERY tap snaps the song wide open to 100% HD Studio Master volume + EQ!
//   - Holding a LONG-PRESS tile actively sustains & swells the song's Bass,
//     Vocals, HD Air & 3D Stage under your thumb with helical plasma arcs,
//     clamped liquid-energy consumption, concentric ripples & live ticking points;
//     lifting early immediately ducks & muffles the song!
//   - Missing a tile triggers real off-key pitch detune ("זיוף") + layer drop!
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
    val depthScale: Float,
    val minGateVolume: Float
) {
    CONDUCTOR("ניצוח חי", "Live Drive", 1.00f, 0.34f),
    DRAMATIC("עוצמתי", "Deep", 0.90f, 0.48f),
    BALANCED("מאוזן", "Balanced", 0.68f, 0.64f);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun next(): DspSculptDepth = entries[(ordinal + 1) % entries.size]
}

private enum class TilesSpeedMode(
    val labelHe: String,
    val labelEn: String,
    val approachWindowMs: Float,
    val minOnsetGapMs: Long
) {
    NORMAL("רגיל", "Normal", 1540f, 275L),
    FAST("מהיר", "Fast", 1200f, 195L),
    INSANE("מטורף", "Insane", 940f, 142L);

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

private data class RealAudioLayerOnset(
    val timeMs: Long,
    val durationMs: Long,
    val strength: Float,
    val dominantLane: Int,
    val isHeavyPeak: Boolean
)

private data class RealAudioAnalysisSnapshot(
    val trackId: String,
    val onsets: List<RealAudioLayerOnset>,
    val energyTimeline: FloatArray,
    val timelineStartMs: Long,
    val decodedUpToMs: Long,
    val isComplete: Boolean
)

private class SyncedBeatTile(
    val id: Long,
    val lane: Int,
    val hitTimeMs: Long,
    val durationMs: Long,
    val kind: TileKind,
    var isHit: Boolean = false,
    var isHolding: Boolean = false,
    var holdProgress: Float = 0f,
    var holdAccumulatedPts: Int = 0,
    var lastTickStage: Int = 0,
    var lastPulseSec: Float = 0f,
    var missed: Boolean = false
)

/**
 * Clean stationary burst effect spawned at the exact hit coordinates (zero sliding ghost tiles!).
 */
private class HitTileBurst(
    val lane: Int,
    val topPx: Float,
    val heightPx: Float,
    val color: Color,
    val isGolden: Boolean,
    val isEarlyBreak: Boolean = false,
    var progress: Float = 0f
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
    val maxRadiusDp: Float,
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
// 1. PITCHLESS TACTILE DRUM-GROOVE PULSE + SOUR MISTAKE GLITCH
//    - Good hits can optionally add a subtle pitchless studio sub-punch
//      that never clashes with any song key!
//    - Misses fire an unmistakable sour detune clunker!
// =====================================================================

private object LiveTactileAudioFx {
    private const val SAMPLE_RATE = 22050

    fun playSubtleTapTransient(lane: Int, isHoldStart: Boolean, isHoldComplete: Boolean) {
        val durationMs = when {
            isHoldComplete -> 115
            isHoldStart -> 75
            else -> 48
        }
        val gain = when {
            isHoldComplete -> 0.16
            isHoldStart -> 0.12
            else -> 0.09
        }
        val count = (SAMPLE_RATE * durationMs) / 1000
        if (count <= 32) return
        val pcm = ShortArray(count)
        val dt = 1.0 / SAMPLE_RATE.toDouble()
        // Pitchless percussive envelope: warm sub-thump for Bass, clean air-tick for Clarity, etc.
        val startHz = when (lane) {
            0 -> 135.0
            1 -> 190.0
            2 -> 280.0
            else -> 220.0
        }
        var phase = 0.0
        var seed = (System.nanoTime() and 0x7FFFFFFFL).toInt()
        for (i in 0 until count) {
            val u = i.toDouble() / count.toDouble()
            val f = startHz * (1.0 - 0.62 * u)
            phase += 2.0 * PI * f * dt
            seed = seed * 1664525 + 1013904223
            val noise = ((seed ushr 16) and 0xFFFF) / 32768.0 - 1.0
            val env = min(1.0, u / 0.04) * (1.0 - u).pow(if (isHoldComplete) 1.8 else 2.6)
            val body = when (lane) {
                0 -> 0.85 * sin(phase) + 0.15 * noise * exp(-u * 14.0)
                2 -> 0.35 * sin(phase) + 0.65 * noise * exp(-u * 10.0)
                else -> 0.65 * sin(phase) + 0.35 * noise * exp(-u * 12.0)
            }
            pcm[i] = (body * env * gain * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        playPcm(pcm, durationMs)
    }

    fun playMissDetuneGlitch(isFatalCrash: Boolean) {
        val durationMs = if (isFatalCrash) 420 else 250
        val gain = if (isFatalCrash) 0.34 else 0.26
        val count = (SAMPLE_RATE * durationMs) / 1000
        if (count <= 32) return
        val pcm = ShortArray(count)
        val dt = 1.0 / SAMPLE_RATE.toDouble()
        val f1 = 277.18
        val f2 = 295.0
        val f3 = 394.0
        var p1 = 0.0
        var p2 = 0.0
        var p3 = 0.0
        for (i in 0 until count) {
            val u = i.toDouble() / count.toDouble()
            val sag = if (isFatalCrash) (1.0 - 0.32 * u * u) else (1.0 - 0.14 * u)
            p1 += 2.0 * PI * f1 * sag * dt
            p2 += 2.0 * PI * f2 * sag * dt
            p3 += 2.0 * PI * f3 * sag * dt
            val env = min(1.0, u / 0.03) * (1.0 - u).pow(1.45)
            val s = (0.42 * sin(p1) + 0.36 * sin(p2) + 0.22 * sin(p3)) * env
            pcm[i] = (s * gain * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
        playPcm(pcm, durationMs)
    }

    private fun playPcm(pcm: ShortArray, durationMs: Int) {
        Thread {
            runCatching {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val trk = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(max(minBuf, pcm.size * 2))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                trk.write(pcm, 0, pcm.size)
                trk.play()
                Thread.sleep((durationMs + 40).toLong())
                trk.stop()
                trk.release()
            }
        }.start()
    }
}

// =====================================================================
// 2. LIVE SONG CONDUCTOR & 4-LAYER MASTERING DSP ENGINE
//    Combines:
//    - Instant Tap/Hold "Active Song Gate" (tap snaps song wide open;
//      holding swells stereo + clarity; releasing early or idling ducks
//      the song back to a soft muffled accompaniment bed!)
//    - High-priority (1000) hardware EQ + BassBoost + Virtualizer +
//      LoudnessEnhancer attached directly to ExoPlayer's audioSessionId
// =====================================================================

private class LiveSongLayerDspEngine {
    private var attachedSessionId: Int = 0
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private val suspendedHostEffects = mutableListOf<AudioEffect>()

    private var minEqMb: Short = -1500
    private var maxEqMb: Short = 1500
    private var bandCount: Int = 0
    private var bandLayerMap: IntArray = IntArray(0)
    private var lastAppliedNs: Long = 0L

    private fun extractAudioSessionId(playerObj: Any): Int {
        return runCatching {
            val m = playerObj.javaClass.getMethod("getAudioSessionId")
            (m.invoke(playerObj) as? Int) ?: 0
        }.getOrDefault(0)
    }

    private fun suspendHostAudioEffects(audioEngineObj: Any) {
        if (suspendedHostEffects.isNotEmpty()) return
        runCatching {
            var cls: Class<*>? = audioEngineObj.javaClass
            while (cls != null && cls != Any::class.java) {
                for (f in cls.declaredFields) {
                    if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                    f.isAccessible = true
                    val v = runCatching { f.get(audioEngineObj) }.getOrNull() ?: continue
                    if (v is AudioEffect) {
                        runCatching {
                            if (v.enabled) {
                                v.enabled = false
                                suspendedHostEffects.add(v)
                            }
                        }
                    }
                }
                cls = cls.superclass
            }
        }
    }

    fun ensureAttached(audioEngineObj: Any, playerObj: Any): Boolean {
        val sid = extractAudioSessionId(playerObj)
        if (sid <= 0) return false
        if (sid == attachedSessionId && equalizer != null) return true

        releaseInternalEffectsOnly()
        suspendHostAudioEffects(audioEngineObj)
        attachedSessionId = sid

        runCatching {
            val eq = Equalizer(1000, sid)
            val range = eq.bandLevelRange
            minEqMb = range.getOrNull(0) ?: -1500
            maxEqMb = range.getOrNull(1) ?: 1500
            bandCount = eq.numberOfBands.toInt().coerceAtLeast(0)
            bandLayerMap = IntArray(bandCount) { b ->
                val hz = eq.getCenterFreq(b.toShort()) / 1000
                when {
                    hz <= 300 -> 0       // Bass & Kick
                    hz <= 2100 -> 1      // Vocals & Mid Body
                    else -> 2            // HD Clarity & Air
                }
            }
            eq.enabled = true
            equalizer = eq
        }

        runCatching {
            val bb = BassBoost(1000, sid)
            bb.enabled = true
            bassBoost = bb
        }

        runCatching {
            val virt = Virtualizer(1000, sid)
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
     * Applies live song conducting:
     * - [driveGate]: 0f..1f live finger-driven energy gate (snaps to 1f on tap/hold, breathes down between taps)
     * - [holdSwell]: 0f..1f continuous overdrive bloom while holding a LONG_HOLD tile!
     * - [layers]: 4 per-lane layer charges (0=Bass, 1=Vocals, 2=Air, 3=3D)
     */
    fun applyConductorDsp(
        audioEngineObj: Any,
        playerObj: Any,
        layers: FloatArray,
        driveGate: Float,
        holdSwell: Float,
        hitPunch: Float,
        depthMode: DspSculptDepth,
        forceImmediate: Boolean = false
    ) {
        val nowNs = System.nanoTime()
        if (!forceImmediate && (nowNs - lastAppliedNs) < 32_000_000L) return
        lastAppliedNs = nowNs

        ensureAttached(audioEngineObj, playerObj)

        val d = depthMode.depthScale
        val gate = driveGate.coerceIn(0f, 1f)
        val swell = holdSwell.coerceIn(0f, 1f)
        val punch = hitPunch.coerceIn(0f, 1f)

        // Blend per-lane charge with live finger gate so EVERY tap & hold physically opens the filter!
        val bass = (layers.getOrElse(0) { 0f } * 0.62f + gate * 0.38f + swell * 0.16f).coerceIn(0f, 1f)
        val vocal = (layers.getOrElse(1) { 0f } * 0.58f + gate * 0.42f + swell * 0.12f).coerceIn(0f, 1f)
        val air = (layers.getOrElse(2) { 0f } * 0.56f + gate * 0.44f + swell * 0.20f).coerceIn(0f, 1f)
        val spatial = (layers.getOrElse(3) { 0f } * 0.60f + gate * 0.28f + swell * 0.35f).coerceIn(0f, 1f)

        equalizer?.let { eq ->
            runCatching {
                if (!eq.enabled) eq.enabled = true
                for (b in 0 until bandCount) {
                    val targetMb: Float = when (bandLayerMap[b]) {
                        0 -> {
                            val cut = -1480f * d
                            val boost = (620f + 160f * swell + 180f * punch) * d
                            cut + (boost - cut) * bass
                        }
                        1 -> {
                            val cut = -620f * d
                            val boost = (440f + 130f * swell + 150f * punch) * d
                            cut + (boost - cut) * vocal
                        }
                        else -> {
                            val cut = -1500f * d
                            val boost = (640f + 220f * swell + 180f * punch) * d
                            cut + (boost - cut) * air
                        }
                    }
                    val clamped = targetMb.roundToInt().coerceIn(minEqMb.toInt(), maxEqMb.toInt()).toShort()
                    eq.setBandLevel(b.toShort(), clamped)
                }
            }
        }

        bassBoost?.let { bb ->
            runCatching {
                val strength = ((bass * 840f + swell * 160f + punch * 140f) * d).roundToInt().coerceIn(0, 1000).toShort()
                bb.setStrength(strength)
            }
        }

        virtualizer?.let { virt ->
            runCatching {
                val strength = ((spatial * 900f + swell * 140f) * d).roundToInt().coerceIn(0, 1000).toShort()
                virt.setStrength(strength)
            }
        }

        loudnessEnhancer?.let { le ->
            runCatching {
                val targetGainMb = ((gate * 280f + spatial * 200f + swell * 240f + punch * 140f) * d).roundToInt().coerceIn(0, 680)
                le.setTargetGain(targetGainMb)
            }
        }
    }

    /**
     * Live Beatstar-Style Volume Conducting:
     * - Idle/between beats -> song settles down to [depthMode.minGateVolume] (e.g. 0.34 in Live Drive)
     * - On tap or while holding -> song IMMEDIATELY opens to 0.92..1.00!
     * Makes EVERY tap & long-hold unmistakably feel like your fingers are driving the music!
     */
    fun computeDynamicSongVolume(
        layers: FloatArray,
        driveGate: Float,
        holdSwell: Float,
        hitPunch: Float,
        depthMode: DspSculptDepth
    ): Float {
        val avgLayer = ((layers.getOrElse(0) { 0f } + layers.getOrElse(1) { 0f } + layers.getOrElse(2) { 0f } + layers.getOrElse(3) { 0f }) * 0.25f).coerceIn(0f, 1f)
        val floor = depthMode.minGateVolume
        val openFactor = (driveGate * 0.72f + avgLayer * 0.28f + holdSwell * 0.14f + hitPunch * 0.10f).coerceIn(0f, 1f)
        return (floor + (1f - floor) * openFactor).coerceIn(floor, 1f)
    }

    private fun releaseInternalEffectsOnly() {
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

    fun release() {
        releaseInternalEffectsOnly()
        for (eff in suspendedHostEffects) {
            runCatching { eff.enabled = true }
        }
        suspendedHostEffects.clear()
    }
}

// =====================================================================
// 3. REAL PCM 4-BAND SPECTRAL ONSET ANALYZER (WITH RICH LONG-HOLD DETECTION!)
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

            val alphaLow = (1.0 - exp(-2.0 * PI * 240.0 / sampleRate.toDouble())).toFloat()
            val alphaMid = (1.0 - exp(-2.0 * PI * 2400.0 / sampleRate.toDouble())).toFloat()
            val hopSamples = max(128, sampleRate / 50)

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
                    if (tMs - lastOnsetMs < 120L) continue
                    lastOnsetMs = tMs

                    val bScore = frameBassFlux[i] * 1.05f
                    val mScore = frameMidFlux[i] * 1.12f
                    val hScore = frameHighFlux[i] * 1.35f
                    val strength = ((f / (localMean + 0.02f)) * 0.34f + rmsNorm * 0.58f).coerceIn(0f, 1f)
                    val isHeavyPeak = rmsNorm >= 0.78f && strength >= 0.75f

                    val dominantLane = when {
                        isHeavyPeak && bScore > 0.01f && mScore > 0.01f -> 3
                        hScore >= bScore && hScore >= mScore -> 2
                        bScore >= mScore -> 0
                        else -> 1
                    }

                    // Detect musical sustained energy for expressive LONG_HOLD tiles!
                    val peakRms = max(frameRms[i], frameRms[min(n - 1, i + 1)])
                    var holdFrames = 0
                    for (k in (i + 2) until min(n, i + 72)) {
                        if (frameRms[k] >= peakRms * 0.52f && frameFlux[k] < f * 0.92f) {
                            holdFrames++
                        } else break
                    }
                    val sustainMs = if (holdFrames >= 14) (holdFrames * 24L).coerceIn(480L, 1450L) else 0L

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
            // Gracefully fall back to Synced-Vocals + Studio-BPM beatmap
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
        var tilesSinceLastHold = 0

        for (i in raw.indices) {
            val ev = raw[i]
            val neededStrength = when (speedMode) {
                TilesSpeedMode.NORMAL -> 0.40f
                TilesSpeedMode.FAST -> 0.27f
                TilesSpeedMode.INSANE -> 0.17f
            }
            if (ev.timeMs - lastHitMs < speedMode.minOnsetGapMs) continue
            if (ev.strength < neededStrength && !ev.isHeavyPeak && ev.durationMs < 460L) continue

            var lane = ev.dominantLane.coerceIn(0, 3)
            if (lane == lastLane) {
                sameLaneStreak++
                if (sameLaneStreak >= 2 || (ev.timeMs - lastHitMs) < 350L) {
                    lane = (lane + 1 + (ev.timeMs % 2L).toInt()) % 4
                    sameLaneStreak = 0
                }
            } else {
                sameLaneStreak = 0
            }

            val lastSameLane = out.lastOrNull { it.lane == lane }
            if (lastSameLane != null && ev.timeMs < lastSameLane.hitTimeMs + max(220L, lastSameLane.durationMs + 140L)) {
                val alt = (0..3).firstOrNull { cand ->
                    val prev = out.lastOrNull { it.lane == cand }
                    prev == null || ev.timeMs >= prev.hitTimeMs + max(220L, prev.durationMs + 140L)
                } ?: continue
                lane = alt
            }

            // Compute gap to next strong event so sustained gaps naturally become LONG_HOLD tiles!
            val nextGapMs = (raw.getOrNull(i + 1)?.timeMs ?: (ev.timeMs + 950L)) - ev.timeMs
            val makeHold = ev.durationMs >= 460L || (tilesSinceLastHold >= 3 && nextGapMs >= 640L)
            val holdDur = when {
                ev.durationMs >= 460L -> ev.durationMs.coerceAtMost(min(1350L, max(500L, nextGapMs - 140L)))
                makeHold -> (nextGapMs - 180L).coerceIn(520L, 1250L)
                else -> 0L
            }

            val kind = when {
                makeHold && holdDur >= 480L -> TileKind.LONG_HOLD
                ev.isHeavyPeak -> TileKind.GOLDEN
                else -> TileKind.NORMAL
            }
            if (kind == TileKind.LONG_HOLD) tilesSinceLastHold = 0 else tilesSinceLastHold++

            out.add(
                SyncedBeatTile(
                    id = nextId++,
                    lane = lane,
                    hitTimeMs = ev.timeMs,
                    durationMs = if (kind == TileKind.LONG_HOLD) holdDur else 0L,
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
// 4. VOCAL-PHRASE + STUDIO-BPM BEATMAP ENGINE (FOR STREAMING SONGS!)
//    Uses REAL synced vocal line timestamps + Deezer Studio BPM so
//    tiles land on vocal entrances & sustain LONG_HOLD tiles on phrase tails!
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
            syncLabelHe = if (vocalLines.isNotEmpty()) "${estBpm.roundToInt()} BPM • מסונכרן למילים" else "${estBpm.roundToInt()} BPM • מסנכרן שכבות...",
            syncLabelEn = if (vocalLines.isNotEmpty()) "${estBpm.roundToInt()} BPM • Lyrics Synced" else "${estBpm.roundToInt()} BPM • Syncing Layers..."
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
        val (heLbl, enLbl) = when {
            studioBpm != null && vocalLines.isNotEmpty() ->
                "${finalBpm.roundToInt()} BPM • קצב אולפן + שירה" to "${finalBpm.roundToInt()} BPM • Studio BPM + Vocals"
            studioBpm != null ->
                "${finalBpm.roundToInt()} BPM • קצב אולפן אמיתי" to "${finalBpm.roundToInt()} BPM • Studio BPM"
            vocalLines.isNotEmpty() ->
                "${finalBpm.roundToInt()} BPM • מסונכרן לשירה" to "${finalBpm.roundToInt()} BPM • Vocal Synced"
            else ->
                "${finalBpm.roundToInt()} BPM • שכבות אודיו חיות" to "${finalBpm.roundToInt()} BPM • Live Audio Layers"
        }
        val res = SongRhythmProfile(
            trackId = track.id,
            bpm = finalBpm,
            hasStudioBpm = studioBpm != null,
            vocalLines = vocalLines,
            syncLabelHe = heLbl,
            syncLabelEn = enLbl
        )
        profileCache[track.id] = res
        res
    }

    /**
     * Generates a musical beatmap aligned to REAL vocal entrances + phrase sustain tails + Studio BPM,
     * with ~32% expressive LONG_HOLD tiles so long-press animations shine throughout every song!
     */
    fun generateMusicalVocalBeatmap(
        profile: SongRhythmProfile,
        startFromMs: Long,
        totalDurationMs: Long,
        speedMode: TilesSpeedMode,
        idSeedStart: Long
    ): List<SyncedBeatTile> {
        val safeDuration = max(totalDurationMs, startFromMs + 180_000L).coerceAtMost(900_000L)
        val beatMs = (60_000.0 / profile.bpm.coerceIn(66f, 188f)).toLong().coerceIn(320L, 900L)
        val halfBeatMs = (beatMs / 2L).coerceAtLeast(180L)
        val baseStepMs = when (speedMode) {
            TilesSpeedMode.NORMAL -> beatMs
            TilesSpeedMode.FAST -> (beatMs * 0.75).toLong().coerceAtLeast(240L)
            TilesSpeedMode.INSANE -> halfBeatMs
        }

        val out = mutableListOf<SyncedBeatTile>()
        var nextId = idSeedStart
        val rng = Random(profile.trackId.hashCode().toLong() * 37L)
        var prevLane = 1

        fun pickLane(preferred: Int = -1): Int {
            val l = if (preferred in 0..3 && preferred != prevLane) preferred
            else (0..3).filter { it != prevLane }.random(rng)
            prevLane = l
            return l
        }

        fun addTile(hitMs: Long, lane: Int, durMs: Long, kind: TileKind) {
            if (hitMs < startFromMs || hitMs > safeDuration - 500L) return
            val lastSame = out.lastOrNull { it.lane == lane }
            if (lastSame != null && hitMs < lastSame.hitTimeMs + max(230L, lastSame.durationMs + 140L)) return
            val lastAny = out.lastOrNull()
            if (lastAny != null && abs(hitMs - lastAny.hitTimeMs) < 130L) return
            out.add(SyncedBeatTile(nextId++, lane, hitMs, durMs, kind))
        }

        fun fillInstrumental(fromMs: Long, toMs: Long, highEnergy: Boolean) {
            if (toMs - fromMs < beatMs) return
            var t = fromMs
            var idx = 0
            while (t < toMs - 260L) {
                val isHold = (idx % 4 == 3) && (toMs - t) >= (beatMs + 340L)
                val holdDur = if (isHold) (beatMs * 1.45).toLong().coerceIn(540L, 1250L) else 0L
                val prefLane = when {
                    idx % 4 == 0 -> 0 // Bass downbeat!
                    isHold -> if (highEnergy) 3 else 2 // Long hold on 3D or Air!
                    else -> -1
                }
                val lane = pickLane(prefLane)
                val kind = when {
                    isHold -> TileKind.LONG_HOLD
                    highEnergy && idx % 6 == 0 -> TileKind.GOLDEN
                    else -> TileKind.NORMAL
                }
                addTile(t, lane, holdDur, kind)
                t += if (isHold) holdDur + halfBeatMs else baseStepMs
                idx++
            }
        }

        val vocals = profile.vocalLines
        if (vocals.size >= 4) {
            val firstMs = vocals.first().timeMs
            if (firstMs > startFromMs + beatMs) {
                fillInstrumental(max(startFromMs, 500L), firstMs - 160L, highEnergy = false)
            }
            for (i in vocals.indices) {
                val line = vocals[i]
                val nextMs = vocals.getOrNull(i + 1)?.timeMs ?: (line.timeMs + beatMs * 4L)
                val spanMs = (nextMs - line.timeMs).coerceIn(beatMs, beatMs * 16L)
                val words = line.text.split(Regex("\\s+")).filter { it.isNotBlank() }
                val noteCount = words.size.coerceIn(2, if (speedMode == TilesSpeedMode.NORMAL) 5 else 7)
                val vocalPartMs = min(spanMs - 240L, max(beatMs * 2L, noteCount * baseStepMs))
                val step = (vocalPartMs / noteCount.coerceAtLeast(1)).coerceAtLeast(240L)

                for (k in 0 until noteCount) {
                    val noteMs = line.timeMs + k * step
                    val isStart = (k == 0)
                    val isEnd = (k == noteCount - 1)
                    val gapAfter = nextMs - noteMs
                    val isLongTail = isEnd && gapAfter >= 660L
                    val holdDur = if (isLongTail) (gapAfter - 220L).coerceIn(540L, 1380L) else 0L
                    val prefLane = when {
                        isStart && line.isChorusHook -> 3 // Chorus hook opens 3D stage!
                        isStart -> 1                      // Vocal entrance on Vocal lane!
                        isLongTail -> if (line.isChorusHook) 3 else 2
                        k % 2 == 1 -> 0                   // Bass groove!
                        else -> 2
                    }
                    val lane = pickLane(prefLane)
                    val kind = when {
                        isLongTail -> TileKind.LONG_HOLD
                        isStart && line.isChorusHook -> TileKind.GOLDEN
                        else -> TileKind.NORMAL
                    }
                    addTile(noteMs, lane, holdDur, kind)
                }

                val afterVocal = line.timeMs + vocalPartMs + halfBeatMs
                if (nextMs - afterVocal >= beatMs * 2L) {
                    fillInstrumental(afterVocal, nextMs - 200L, highEnergy = line.isChorusHook)
                }
            }
            val lastEnd = vocals.last().timeMs + beatMs * 3L
            if (safeDuration - lastEnd > beatMs * 2L) {
                fillInstrumental(lastEnd, safeDuration, highEnergy = true)
            }
        } else {
            // Musical 4-beat grooves with frequent expressive LONG_HOLD tiles (~30% of tiles!)
            var t = max(startFromMs, 500L)
            var beatIdx = 0
            while (t < safeDuration - 500L) {
                val barBeat = beatIdx % 4
                val isHold = (barBeat == 3) || (beatIdx % 7 == 5)
                val holdDur = if (isHold) (beatMs * 1.45).toLong().coerceIn(540L, 1280L) else 0L
                val prefLane = when {
                    barBeat == 0 -> 0 // Bass
                    barBeat == 1 -> 1 // Vocals
                    isHold -> if ((beatIdx / 4) % 2 == 0) 2 else 3 // Hold on Air or 3D!
                    else -> -1
                }
                val lane = pickLane(prefLane)
                val kind = when {
                    isHold -> TileKind.LONG_HOLD
                    beatIdx % 10 == 0 -> TileKind.GOLDEN
                    else -> TileKind.NORMAL
                }
                addTile(t, lane, holdDur, kind)
                t += if (isHold) holdDur + halfBeatMs else baseStepMs
                beatIdx++
            }
        }
        return out.sortedBy { it.hitTimeMs }
    }
}

// =====================================================================
// 5. SEARCH HERO CARD FOR MAGIC TILES PRO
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
                    text = str.t("Magic Tiles • ניצוח ושכבות סאונד", "Magic Tiles • Live Song Conductor"),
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
                            text = str.t("אריחי קסם • ניצוח חי בשיר", "Magic Tiles • Live Conductor"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Black,
                            fontSize = 16.5.sp
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = if (likedCount > 0) {
                                str.t(
                                    "לחיצות והחזקות ארוכות מניעות ופותחות באס, שירה ו-3D ב-$likedCount השירים שאהבת!",
                                    "Taps & long-holds actively drive Bass, Vocals & 3D across your $likedCount Liked Songs!"
                                )
                            } else {
                                str.t(
                                    "לחיצות והחזקות ארוכות מניעות ופותחות את שכבות הסאונד של השיר בזמן אמת!",
                                    "Taps & long-holds actively conduct and sculpt the real song in real time!"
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
// 6. FULL-SCREEN MAGIC TILES CONDUCTOR STAGE + CINEMATIC LONG-PRESS FX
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

    val navBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
    val statusTopPx = WindowInsets.statusBars.getTop(density).toFloat()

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

    val dspEngine = remember { LiveSongLayerDspEngine() }
    var dspDepth by remember { mutableStateOf(DspSculptDepth.CONDUCTOR) }
    var tactilePulseEnabled by remember { mutableStateOf(true) }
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
    var sourWarpingNow by remember { mutableStateOf(false) }
    var missGraceUntilSec by remember { mutableFloatStateOf(0f) }

    var rhythmProfile by remember { mutableStateOf<SongRhythmProfile?>(null) }
    var realAudioSnapshot by remember { mutableStateOf<RealAudioAnalysisSnapshot?>(null) }
    var hasRealAudioLock by remember { mutableStateOf(false) }
    var currentLyricBanner by remember { mutableStateOf("") }
    var sourGlitchIntensity by remember { mutableFloatStateOf(0f) }

    // Live Song Conductor Envelopes (makes EVERY tap & long-hold physically open/swell the song!)
    val targetLayerLevels = remember { FloatArray(4) { 0.08f } }
    val smoothLayerLevels = remember { FloatArray(4) { 0.08f } }
    var playDriveGate by remember { mutableFloatStateOf(0.15f) }      // 0..1 live finger gate
    var activeHoldSwell by remember { mutableFloatStateOf(0f) }       // 0..1 blooms while holding long tile!
    var hitPunchImpulse by remember { mutableFloatStateOf(0f) }
    var avgLayerQualityPct by remember { mutableIntStateOf(8) }
    var activeHoldLaneForHud by remember { mutableIntStateOf(-1) }
    var activeHoldProgressForHud by remember { mutableFloatStateOf(0f) }

    // 60 FPS Mutable Game World State
    val tiles = remember { mutableListOf<SyncedBeatTile>() }
    val hitBursts = remember { mutableListOf<HitTileBurst>() }
    val particles = remember { mutableListOf<TileSparkParticle>() }
    val shockwaves = remember { mutableListOf<TileShockwaveRing>() }
    val warpStars = remember {
        Array(60) { idx ->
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

    val hitLineNorm = 0.81f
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
        activeHoldLaneForHud >= 0 -> {
            val hl = SongAudioLayer.forLane(activeHoldLaneForHud)
            val pct = (activeHoldProgressForHud * 100f).roundToInt().coerceIn(0, 100)
            if (isEn) "HOLDING ${hl.shortEn} • $pct%" else "מחזיק ${hl.shortHe} • $pct%"
        }
        avgLayerQualityPct >= 86 -> str.t("3D MASTER HD • $avgLayerQualityPct%", "3D MASTER HD • $avgLayerQualityPct%")
        avgLayerQualityPct >= 60 -> str.t("סטודיו HI-FI • $avgLayerQualityPct%", "HI-FI STUDIO • $avgLayerQualityPct%")
        avgLayerQualityPct >= 32 -> str.t("סטריאו נקי • $avgLayerQualityPct%", "CLEAN STEREO • $avgLayerQualityPct%")
        else -> str.t("LO-FI גולמי • $avgLayerQualityPct%", "RAW LO-FI • $avgLayerQualityPct%")
    }
    val qualityTierColor = when {
        activeHoldLaneForHud >= 0 -> SongAudioLayer.forLane(activeHoldLaneForHud).color
        avgLayerQualityPct >= 86 -> Color(0xFFFFD54F)
        avgLayerQualityPct >= 60 -> Color(0xFF2EE6A6)
        avgLayerQualityPct >= 32 -> Color(0xFF38C6FF)
        else -> Color(0xFFFF8A80)
    }

    fun restoreNormalAppAudio() {
        sourWarpJob?.cancel()
        sourWarpJob = null
        sourWarpingNow = false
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
        dspEngine.applyConductorDsp(
            audioEngineObj = vm.audioEngine,
            playerObj = vm.audioEngine.player,
            layers = targetLayerLevels,
            driveGate = playDriveGate,
            holdSwell = activeHoldSwell,
            hitPunch = hitPunchImpulse,
            depthMode = dspDepth,
            forceImmediate = forceImmediate
        )
        val vol = dspEngine.computeDynamicSongVolume(
            layers = targetLayerLevels,
            driveGate = playDriveGate,
            holdSwell = activeHoldSwell,
            hitPunch = hitPunchImpulse,
            depthMode = dspDepth
        )
        runCatching { vm.audioEngine.player.volume = vol }
        val weightedPct = (((targetLayerLevels[0] + targetLayerLevels[1] + targetLayerLevels[2] + targetLayerLevels[3]) * 0.25f) * 0.65f + playDriveGate * 0.35f) * 100f
        avgLayerQualityPct = weightedPct.roundToInt().coerceIn(0, 100)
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
            hitBursts.clear()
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

    LaunchedEffect(activeTrack?.id, currentMediaUri, speedMode, state.lyrics.size) {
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
            val fb = FallbackSongRhythmEngine.generateMusicalVocalBeatmap(
                profile = immediateProf,
                startFromMs = curMs + 700L,
                totalDurationMs = max(state.durationMs, trk.durationMs),
                speedMode = speedMode,
                idSeedStart = nextTileId
            )
            nextTileId += fb.size + 10L
            applyTilesUpgrade(fb, replaceAll = true)
        }

        launch {
            val liveProf = FallbackSongRhythmEngine.fetchLiveRhythmProfile(trk, state.lyrics, vm.videoStreamHttp)
            if (activeTrack?.id == trk.id) {
                rhythmProfile = liveProf
                if (!hasRealAudioLock && phase == TilesGamePhase.PLAYING) {
                    val upgraded = FallbackSongRhythmEngine.generateMusicalVocalBeatmap(
                        profile = liveProf,
                        startFromMs = (visualSongPosMs + speedMode.approachWindowMs + 240f).toLong(),
                        totalDurationMs = max(state.durationMs, trk.durationMs),
                        speedMode = speedMode,
                        idSeedStart = nextTileId
                    )
                    nextTileId += upgraded.size + 10L
                    applyTilesUpgrade(upgraded, replaceAll = false)
                }
            }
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
        sourWarpingNow = false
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

    fun spawnHitParticles(cx: Float, cy: Float, color: Color, count: Int, ringMaxDp: Float = 66f, emitRing: Boolean = true) {
        for (i in 0 until count) {
            val angle = Random.nextDouble(0.0, 2.0 * PI)
            val spd = Random.nextFloat() * 480f + 130f
            particles.add(
                TileSparkParticle(
                    x = cx,
                    y = cy,
                    vx = (cos(angle) * spd).toFloat(),
                    vy = (sin(angle) * spd - 190f).toFloat(),
                    life = 1f,
                    radius = Random.nextFloat() * 4.6f + 2.2f,
                    color = if (i % 3 == 0) Color.White else color
                )
            )
        }
        if (emitRing) {
            shockwaves.add(TileShockwaveRing(x = cx, y = cy, progress = 0f, maxRadiusDp = ringMaxDp, color = color))
        }
        if (particles.size > 200) particles.subList(0, particles.size - 200).clear()
        if (shockwaves.size > 32) shockwaves.subList(0, shockwaves.size - 32).clear()
    }

    fun spawnHoldFountainSparks(cx: Float, cy: Float, color: Color, count: Int) {
        for (i in 0 until count) {
            // Upward & outward fiery fountain directly from your held finger at the laser line!
            val vx = (Random.nextFloat() - 0.5f) * 340f
            val vy = -(Random.nextFloat() * 420f + 160f)
            particles.add(
                TileSparkParticle(
                    x = cx + (Random.nextFloat() - 0.5f) * 28f,
                    y = cy,
                    vx = vx,
                    vy = vy,
                    life = 0.95f,
                    radius = Random.nextFloat() * 4.2f + 2.0f,
                    color = if (i % 2 == 0) Color.White else color
                )
            )
        }
        if (particles.size > 200) particles.subList(0, particles.size - 200).clear()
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
            screenShakeX.snapTo(-15f)
            screenShakeX.animateTo(14f, tween(48))
            screenShakeX.animateTo(-9f, tween(48))
            screenShakeX.animateTo(0f, spring(dampingRatio = 0.52f, stiffness = 480f))
        }
    }

    fun popScoreBadge() {
        scope.launch {
            scorePopScale.snapTo(1.16f)
            scorePopScale.animateTo(1f, spring(dampingRatio = 0.52f, stiffness = 520f))
        }
    }

    fun triggerLayerCollapseAndSourWarp(lane: Int, labelHe: String, labelEn: String) {
        if (phase != TilesGamePhase.PLAYING) return
        if (elapsedSec < missGraceUntilSec) return
        missGraceUntilSec = elapsedSec + 1.15f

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
        playDriveGate = 0f
        activeHoldSwell = 0f
        activeHoldLaneForHud = -1

        for (i in 0..3) targetLayerLevels[i] = 0.05f
        pushCurrentDspToSong(forceImmediate = true)

        val songMsNow = visualSongPosMs.toLong()
        tiles.removeAll { it.missed || (!it.isHit && it.hitTimeMs < songMsNow - 80L) }

        triggerShake()
        pushJudgement(
            if (isEn) "$labelEn ♯♭" else "$labelHe ♯♭",
            if (isEn) "LO-FI DROP • OFF-KEY" else "נפילת איכות • זיוף",
            Color(0xFFFF4D6D)
        )

        LiveTactileAudioFx.playMissDetuneGlitch(isFatalCrash = isFatal)

        val basePitch = SonifyAudioLabStore.ensureLoaded(context).pitchMultiplier
        val baseSpeed = latestState.settings.playbackSpeed
        val goFlat = isFatal || Random.nextBoolean()
        val sourFactor = if (goFlat) 0.88f else 1.12f

        sourWarpJob?.cancel()
        if (isFatal) {
            phase = TilesGamePhase.GAME_OVER
            musicWaitingForTap = false
            sourWarpingNow = false
            bestScore = MagicTilesHighScoreStore.updateBest(context, score)
            sourWarpJob = scope.launch {
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.90f, basePitch * 0.87f, latestState.isUsingWebEngine)
                delay(130L)
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.78f, basePitch * 0.74f, latestState.isUsingWebEngine)
                delay(145L)
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.66f, basePitch * 0.62f, latestState.isUsingWebEngine)
                delay(130L)
                pauseLikedMusicNow()
                restoreNormalAppAudio()
            }
        } else {
            sourWarpingNow = true
            musicWaitingForTap = !endlessPracticeMode
            sourWarpJob = scope.launch {
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.93f, basePitch * sourFactor, latestState.isUsingWebEngine)
                delay(150L)
                val wobbleFactor = if (goFlat) 0.935f else 1.06f
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed * 0.97f, basePitch * wobbleFactor, latestState.isUsingWebEngine)
                delay(130L)
                SonifyPitchEngine.applyLivePitch(vm.audioEngine, baseSpeed, basePitch, latestState.isUsingWebEngine)
                sourWarpingNow = false
                if (!endlessPracticeMode && musicWaitingForTap && phase == TilesGamePhase.PLAYING) {
                    pauseLikedMusicNow()
                }
            }
        }
    }

    fun resetAndPrepareReady() {
        restoreNormalAppAudio()
        tiles.clear()
        hitBursts.clear()
        particles.clear()
        shockwaves.clear()
        activePointerToTileId.clear()
        activePointerToLane.clear()
        for (i in 0..3) {
            laneFlash[i] = 0f
            laneErrorFlash[i] = 0f
            laneKeyPress[i] = 0f
            targetLayerLevels[i] = 0.08f
            smoothLayerLevels[i] = 0.08f
        }
        playDriveGate = 0.15f
        activeHoldSwell = 0f
        activeHoldLaneForHud = -1
        activeHoldProgressForHud = 0f
        avgLayerQualityPct = 8
        hitPunchImpulse = 0f
        score = 0
        combo = 0
        maxCombo = 0
        lives = 3
        perfectCount = 0
        greatCount = 0
        missCount = 0
        elapsedSec = 0f
        missGraceUntilSec = 0f
        sourGlitchIntensity = 0f
        judgementPopup = null
        currentLyricBanner = ""
        musicWaitingForTap = false
        sourWarpingNow = false
        phase = TilesGamePhase.READY
        pauseLikedMusicNow()
    }

    fun startFromTap(startLane: Int) {
        restoreCleanPitchOnly()
        tiles.clear()
        hitBursts.clear()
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
        missGraceUntilSec = 0f
        sourGlitchIntensity = 0f
        musicWaitingForTap = false
        sourWarpingNow = false
        activeHoldSwell = 0f
        activeHoldLaneForHud = -1

        for (i in 0..3) {
            targetLayerLevels[i] = 0.06f
            smoothLayerLevels[i] = 0.06f
        }
        val safeStartLane = startLane.coerceIn(0, 3)
        targetLayerLevels[safeStartLane] = 0.36f
        playDriveGate = 0.88f
        hitPunchImpulse = 0.70f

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
                startFromMs = startPosMs + 750L,
                speedMode = speedMode,
                idSeedStart = nextTileId
            )
            nextTileId += realTiles.size + 10L
            applyTilesUpgrade(realTiles, replaceAll = true)
        } else if (curTrack != null) {
            val prof = rhythmProfile ?: FallbackSongRhythmEngine.buildImmediateProfile(curTrack, latestState.lyrics)
            val fb = FallbackSongRhythmEngine.generateMusicalVocalBeatmap(
                profile = prof,
                startFromMs = startPosMs + 750L,
                totalDurationMs = max(latestState.durationMs, curTrack.durationMs),
                speedMode = speedMode,
                idSeedStart = nextTileId
            )
            nextTileId += fb.size + 10L
            applyTilesUpgrade(fb, replaceAll = true)
        }

        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (tactilePulseEnabled) LiveTactileAudioFx.playSubtleTapTransient(safeStartLane, isHoldStart = false, isHoldComplete = false)
        val laneW = boardWidthPx / 4f
        val startLayer = SongAudioLayer.forLane(safeStartLane)
        laneFlash[safeStartLane] = 1f
        laneKeyPress[safeStartLane] = 1f
        spawnHitParticles(
            cx = (safeStartLane + 0.5f) * laneW,
            cy = boardHeightPx * hitLineNorm,
            color = startLayer.color,
            count = 22
        )
        pushJudgement(
            if (isEn) "CONDUCT THE SONG!" else "אתה מנצח על השיר!",
            startLayer.fullLabel(isEn),
            startLayer.color
        )
    }

    // 60 FPS Live Song Conductor Loop + Clamped Long-Press Animation Engine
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
                val timelineActive = latestState.isPlaying && !latestState.isBusyLoading && !musicWaitingForTap && !sourWarpingNow
                val realPosMs = readRealSongPositionMs()

                if (timelineActive) {
                    visualSongPosMs += dt * 1000f * curPlaybackSpeed
                    if (realPosMs > 0L) {
                        val drift = realPosMs.toFloat() - visualSongPosMs
                        if (abs(drift) > 420f) {
                            visualSongPosMs = realPosMs.toFloat()
                        } else {
                            visualSongPosMs += drift * (dt * 9.5f).coerceIn(0f, 0.45f)
                        }
                    }
                } else if (!musicWaitingForTap && !sourWarpingNow && !latestState.isBusyLoading && latestPool.isEmpty()) {
                    visualSongPosMs += dt * 1000f
                }

                // Live finger-driven song gate breathing!
                val anyHoldingNow = tiles.any { it.isHolding && !it.isHit }
                val bpmNow = rhythmProfile?.bpm ?: 114f
                val beatSec = (60f / bpmNow).coerceIn(0.32f, 0.90f)
                if (anyHoldingNow) {
                    // Holding a long-press tile locks the song wide open & swells its 3D/HD overdrive!
                    playDriveGate = (playDriveGate + dt * 5.0f).coerceAtMost(1f)
                    activeHoldSwell = (activeHoldSwell + dt * 1.45f).coerceAtMost(1f)
                } else {
                    activeHoldSwell = (activeHoldSwell - dt * 3.2f).coerceAtLeast(0f)
                    // Smooth natural breath down between beats so EVERY tap snaps the song open again!
                    val gateDecayPerSec = (0.72f / beatSec).coerceIn(0.85f, 1.85f)
                    if (timelineActive) {
                        playDriveGate = (playDriveGate - dt * gateDecayPerSec).coerceAtLeast(0.08f)
                    }
                }

                val decayRate = if (feverLevel >= 2) 0.055f else 0.090f
                for (i in 0..3) {
                    val isHoldingThisLane = tiles.any { it.isHolding && it.lane == i }
                    if (isHoldingThisLane) {
                        targetLayerLevels[i] = (targetLayerLevels[i] + dt * 0.72f).coerceAtMost(1f)
                    } else if (timelineActive && targetLayerLevels[i] > 0.06f) {
                        targetLayerLevels[i] = (targetLayerLevels[i] - dt * decayRate).coerceAtLeast(0.06f)
                    }
                    smoothLayerLevels[i] += (targetLayerLevels[i] - smoothLayerLevels[i]) * (dt * 11f).coerceIn(0f, 1f)
                }
                if (hitPunchImpulse > 0f) {
                    hitPunchImpulse = (hitPunchImpulse - dt * 4.4f).coerceAtLeast(0f)
                }

                if (timelineActive) {
                    pushCurrentDspToSong(forceImmediate = false)
                }

                val starVelBase = if (timelineActive) (0.18f + feverLevel * 0.24f + activeHoldSwell * 0.22f) else 0.03f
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
                if (curProf != null && lastTileMs < songMsNow + 5000L && timelineActive) {
                    val fb = FallbackSongRhythmEngine.generateMusicalVocalBeatmap(
                        profile = curProf,
                        startFromMs = max(songMsNow + 1100L, lastTileMs + 320L),
                        totalDurationMs = songMsNow + 45_000L,
                        speedMode = speedMode,
                        idSeedStart = nextTileId
                    )
                    nextTileId += fb.size + 10L
                    tiles.addAll(fb)
                }

                // Update tiles + rich continuous LONG_HOLD animations!
                var missedTileThisFrame: SyncedBeatTile? = null
                var hudHoldLane = -1
                var hudHoldProg = 0f
                val laneW = boardWidthPx / 4f
                val hitPxY = boardHeightPx * hitLineNorm

                val tileIter = tiles.iterator()
                while (tileIter.hasNext()) {
                    val t = tileIter.next()
                    val msUntilHit = t.hitTimeMs - songMsNow

                    if (t.isHolding && !t.isHit) {
                        val heldMs = (songMsNow - t.hitTimeMs).coerceAtLeast(0L)
                        val prog = (heldMs.toFloat() / t.durationMs.coerceAtLeast(320L).toFloat()).coerceIn(0.05f, 1f)
                        t.holdProgress = prog
                        hudHoldLane = t.lane
                        hudHoldProg = prog
                        laneKeyPress[t.lane] = 1f
                        laneFlash[t.lane] = max(laneFlash[t.lane], 0.55f + 0.35f * sin(elapsedSec * 14f))
                        hitPunchImpulse = max(hitPunchImpulse, 0.45f)

                        val lyr = SongAudioLayer.forLane(t.lane)
                        val anchorX = (t.lane + 0.5f) * laneW

                        // Continuous upward spark fountain while holding!
                        if (Random.nextFloat() < 0.72f) {
                            spawnHoldFountainSparks(anchorX, hitPxY, lyr.color, count = 2)
                        }
                        // Concentric pulsing shockwave ripple every ~135ms!
                        if (elapsedSec - t.lastPulseSec >= 0.135f) {
                            t.lastPulseSec = elapsedSec
                            shockwaves.add(
                                TileShockwaveRing(
                                    x = anchorX,
                                    y = hitPxY,
                                    progress = 0f,
                                    maxRadiusDp = 56f + prog * 36f,
                                    color = lyr.color
                                )
                            )
                        }
                        // Live ticking score & subtle rhythmic haptic every 20% of hold!
                        val curStage = (prog * 5f).toInt()
                        if (curStage > t.lastTickStage && curStage < 5) {
                            t.lastTickStage = curStage
                            val tickPts = 12 * (1 + feverLevel)
                            t.holdAccumulatedPts += tickPts
                            score += tickPts
                            if (score > bestScore) bestScore = MagicTilesHighScoreStore.updateBest(context, score)
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            popScoreBadge()
                        }

                        // Completed full hold -> MEGA FINISH EXPLOSION!
                        if (prog >= 0.90f) {
                            t.isHolding = false
                            t.isHit = true
                            targetLayerLevels[t.lane] = 1f
                            playDriveGate = 1f
                            hitPunchImpulse = 1f
                            pushCurrentDspToSong(forceImmediate = true)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (tactilePulseEnabled) {
                                LiveTactileAudioFx.playSubtleTapTransient(t.lane, isHoldStart = false, isHoldComplete = true)
                            }

                            val finishBonus = 55 * (1 + feverLevel)
                            score += finishBonus
                            if (score > bestScore) bestScore = MagicTilesHighScoreStore.updateBest(context, score)
                            perfectCount++
                            popScoreBadge()

                            // Double shockwave + 34-spark burst at the hit line!
                            spawnHitParticles(anchorX, hitPxY, lyr.color, count = 34, ringMaxDp = 96f, emitRing = true)
                            shockwaves.add(TileShockwaveRing(anchorX, hitPxY, 0.18f, 118f, Color.White))
                            hitBursts.add(
                                HitTileBurst(
                                    lane = t.lane,
                                    topPx = hitPxY - with(density) { 70.dp.toPx() },
                                    heightPx = with(density) { 74.dp.toPx() },
                                    color = lyr.color,
                                    isGolden = true
                                )
                            )
                            pushJudgement(
                                if (isEn) "MAX HOLD ★" else "החזקה מושלמת ★",
                                "${lyr.shortLabel(isEn)} 100% • +${t.holdAccumulatedPts + finishBonus}",
                                lyr.color
                            )
                            tileIter.remove()
                            continue
                        }
                    }

                    if (t.isHit) {
                        tileIter.remove()
                    } else if (timelineActive && !t.missed && msUntilHit < -(approachMs * 0.20f).toLong().coerceAtLeast(250L)) {
                        t.missed = true
                        if (missedTileThisFrame == null) missedTileThisFrame = t
                    } else if (msUntilHit < -(approachMs * 0.45f).toLong()) {
                        tileIter.remove()
                    }
                }

                activeHoldLaneForHud = hudHoldLane
                activeHoldProgressForHud = hudHoldProg

                missedTileThisFrame?.let { mt ->
                    triggerLayerCollapseAndSourWarp(mt.lane, "פספוס!", "MISS!")
                }

                val bIter = hitBursts.iterator()
                while (bIter.hasNext()) {
                    val b = bIter.next()
                    b.progress += dt * 5.8f
                    if (b.progress >= 1f) bIter.remove()
                }

                for (i in 0..3) {
                    if (laneFlash[i] > 0f) laneFlash[i] = (laneFlash[i] - dt * 4.8f).coerceAtLeast(0f)
                    if (laneErrorFlash[i] > 0f) laneErrorFlash[i] = (laneErrorFlash[i] - dt * 2.6f).coerceAtLeast(0f)
                    val stillHeld = activePointerToLane.values.any { it == i }
                    if (!stillHeld && laneKeyPress[i] > 0f) {
                        laneKeyPress[i] = (laneKeyPress[i] - dt * 10f).coerceAtLeast(0f)
                    }
                }
                if (sourGlitchIntensity > 0f) {
                    sourGlitchIntensity = (sourGlitchIntensity - dt * 2.4f).coerceAtLeast(0f)
                }

                val pIter = particles.iterator()
                while (pIter.hasNext()) {
                    val p = pIter.next()
                    p.x += p.vx * dt
                    p.y += p.vy * dt
                    p.vy += 760f * dt
                    p.life -= dt * 2.4f
                    if (p.life <= 0f) pIter.remove()
                }

                val swIter = shockwaves.iterator()
                while (swIter.hasNext()) {
                    val sw = swIter.next()
                    sw.progress += dt * 3.4f
                    if (sw.progress >= 1f) swIter.remove()
                }

                frameTick = nowNs
            }
        }
    }

    fun handleLaneTapDown(pointerId: Long, lane: Int, tapYPx: Float) {
        if (phase == TilesGamePhase.READY) {
            startFromTap(lane)
            return
        }
        if (phase != TilesGamePhase.PLAYING) return

        activePointerToLane[pointerId] = lane
        laneKeyPress[lane] = 1f

        val songMsNow = visualSongPosMs.toLong()
        val approachMs = speedMode.approachWindowMs
        val h = boardHeightPx.coerceAtLeast(1f)
        val tapYNorm = (tapYPx / h).coerceIn(0f, 1f)
        val padNorm = 0.06f

        fun tileNormBounds(t: SyncedBeatTile): Pair<Float, Float> {
            val bottomNorm = hitLineNorm - ((t.hitTimeMs - songMsNow).toFloat() / approachMs)
            val heightNorm = if (t.kind == TileKind.LONG_HOLD && t.durationMs > 0L) {
                (t.durationMs.toFloat() / approachMs).coerceIn(0.26f, 0.56f)
            } else 0.19f
            return (bottomNorm - heightNorm) to bottomNorm
        }

        val laneTiles = tiles.filter { !it.isHit && !it.missed && it.lane == lane }

        var wasDirectTileTap = false
        var candidate = laneTiles.firstOrNull { t ->
            val (topN, botN) = tileNormBounds(t)
            botN >= 0.22f && topN <= 0.98f && tapYNorm in (topN - padNorm)..(botN + padNorm)
        }
        if (candidate != null) {
            wasDirectTileTap = true
        } else {
            val maxLookaheadMs = if (musicWaitingForTap) (approachMs * 0.78f).toLong() else (approachMs * 0.46f).toLong()
            candidate = laneTiles
                .filter { t ->
                    val dtMs = t.hitTimeMs - songMsNow
                    dtMs <= maxLookaheadMs && dtMs >= -(approachMs * 0.25f).toLong()
                }
                .minByOrNull { it.hitTimeMs }
        }

        if (candidate == null) {
            if (musicWaitingForTap) {
                laneErrorFlash[lane] = 0.7f
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                return
            }
            triggerLayerCollapseAndSourWarp(lane, "לחיצה שגויה!", "WRONG LANE!")
            return
        }

        // HIT! Snap the Live Song Conductor Gate wide open + boost this lane's audio layer!
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        laneFlash[lane] = 1f
        playDriveGate = 1f

        val (tileTopN, tileBotN) = tileNormBounds(candidate)
        val timingErrMs = abs(candidate.hitTimeMs - songMsNow)
        val isGolden = candidate.kind == TileKind.GOLDEN
        val isLongHold = candidate.kind == TileKind.LONG_HOLD && candidate.durationMs >= 320L
        val hitLayer = SongAudioLayer.forLane(lane)

        if (tactilePulseEnabled) {
            LiveTactileAudioFx.playSubtleTapTransient(lane, isHoldStart = isLongHold, isHoldComplete = false)
        }

        if (isGolden) {
            for (i in 0..3) targetLayerLevels[i] = (targetLayerLevels[i] + 0.30f).coerceAtMost(1f)
            hitPunchImpulse = 1f
        } else {
            val isAccurate = timingErrMs <= 190L || (wasDirectTileTap && tileBotN >= 0.42f)
            val boostAmt = if (isAccurate) 0.30f else 0.20f
            targetLayerLevels[lane] = (targetLayerLevels[lane] + boostAmt).coerceAtMost(1f)
            hitPunchImpulse = if (isAccurate) 0.95f else 0.62f
        }

        ensureLikedMusicPlaying()
        pushCurrentDspToSong(forceImmediate = true)

        val feverMult = 1 + feverLevel
        val goldMult = if (isGolden) 2 else 1

        if (isLongHold) {
            candidate.isHolding = true
            candidate.holdProgress = 0.08f
            candidate.lastPulseSec = elapsedSec
            activePointerToTileId[pointerId] = candidate.id
            activeHoldLaneForHud = lane
            activeHoldProgressForHud = 0.08f
        } else {
            hitBursts.add(
                HitTileBurst(
                    lane = lane,
                    topPx = tileTopN.coerceIn(0.18f, 0.85f) * h,
                    heightPx = ((tileBotN - tileTopN).coerceAtLeast(0.14f)) * h,
                    color = if (isGolden) Color(0xFFFFD54F) else hitLayer.color,
                    isGolden = isGolden
                )
            )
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
            isLongHold -> {
                pts = 20 * feverMult
                burstColor = hitLayer.color
                pushJudgement(if (isEn) "HOLD IT!" else "החזק!", hitLayer.fullLabel(isEn), burstColor)
            }
            isGolden -> {
                perfectCount++
                pts = 65 * feverMult * goldMult
                burstColor = Color(0xFFFFD54F)
                pushJudgement(if (isEn) "ALL LAYERS BOOST!" else "בוסט לכל השכבות!", "HD MASTER • +$pts", burstColor)
            }
            timingErrMs <= 190L || (wasDirectTileTap && tileBotN >= 0.45f) -> {
                perfectCount++
                pts = 40 * feverMult
                burstColor = hitLayer.color
                pushJudgement(if (isEn) "PERFECT!" else "מושלם!", "$layerBadge • +$pts", burstColor)
            }
            timingErrMs <= 320L || wasDirectTileTap -> {
                greatCount++
                pts = 24 * feverMult
                burstColor = hitLayer.color
                pushJudgement(if (isEn) "GREAT!" else "מעולה!", "$layerBadge • +$pts", burstColor)
            }
            else -> {
                greatCount++
                pts = 15 * feverMult
                burstColor = Color(0xFFC084FC)
                pushJudgement(if (isEn) "GOOD" else "טוב", "$layerBadge • +$pts", burstColor)
            }
        }

        score += pts
        if (score > bestScore) bestScore = MagicTilesHighScoreStore.updateBest(context, score)
        popScoreBadge()

        val laneW = boardWidthPx / 4f
        val hitPxY = if (isLongHold) h * hitLineNorm else ((tileTopN + tileBotN) * 0.5f).coerceIn(0.24f, hitLineNorm) * h
        spawnHitParticles(
            cx = (lane + 0.5f) * laneW,
            cy = hitPxY,
            color = burstColor,
            count = if (isGolden || isLongHold || feverLevel > 0 || restoredHeart) 26 else 16
        )
    }

    fun handlePointerRelease(pointerId: Long) {
        activePointerToLane.remove(pointerId)
        val heldId = activePointerToTileId.remove(pointerId) ?: return
        val tile = tiles.firstOrNull { it.id == heldId } ?: return
        if (tile.isHolding && !tile.isHit) {
            tile.isHolding = false
            tile.isHit = true
            val lyr = SongAudioLayer.forLane(tile.lane)
            val laneW = boardWidthPx / 4f
            val hitPxY = boardHeightPx * hitLineNorm
            if (tile.holdProgress >= 0.72f) {
                // Close enough to full hold -> clean finish burst!
                val bonus = (40 * tile.holdProgress).roundToInt() * (1 + feverLevel)
                score += bonus
                if (score > bestScore) bestScore = MagicTilesHighScoreStore.updateBest(context, score)
                perfectCount++
                spawnHitParticles((tile.lane + 0.5f) * laneW, hitPxY, lyr.color, count = 24, ringMaxDp = 84f)
                pushJudgement(if (isEn) "GREAT HOLD!" else "החזקה מעולה!", "+$bonus", lyr.color)
            } else {
                // Released early -> IMMEDIATE tactile audio duck & amber shatter so player feels the cut!
                playDriveGate = (playDriveGate * 0.35f).coerceAtMost(0.28f)
                activeHoldSwell = 0f
                targetLayerLevels[tile.lane] = (targetLayerLevels[tile.lane] * 0.55f).coerceAtLeast(0.10f)
                pushCurrentDspToSong(forceImmediate = true)
                hitBursts.add(
                    HitTileBurst(
                        lane = tile.lane,
                        topPx = hitPxY - with(density) { 56.dp.toPx() },
                        heightPx = with(density) { 56.dp.toPx() },
                        color = Color(0xFFFF9800),
                        isGolden = false,
                        isEarlyBreak = true
                    )
                )
                pushJudgement(
                    if (isEn) "EARLY RELEASE" else "שוחרר מוקדם",
                    if (isEn) "Hold longer to swell song" else "החזק עד הסוף לעוצמה מלאה",
                    Color(0xFFFFB74D)
                )
            }
        }
    }

    val latestHandleDown by rememberUpdatedState<(Long, Int, Float) -> Unit> { pid, ln, ty -> handleLaneTapDown(pid, ln, ty) }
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
            // FULL-SCREEN 60 FPS GPU STAGE + CINEMATIC LONG-PRESS ENGINE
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
                                                latestHandleDown(change.id.value, lane, change.position.y)
                                                change.consume()
                                            }
                                        }
                                        PointerEventType.Move -> {
                                            // Keep long-hold pointer alive smoothly even if thumb jitters!
                                            if (change.pressed && activePointerToTileId.containsKey(change.id.value)) {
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
                val hudFadeTopY = statusTopPx + 146.dp.toPx()
                val hudFadeEndY = hudFadeTopY + 78.dp.toPx()
                val safeKeyBottomY = (h - navBottomPx - 8.dp.toPx()).coerceAtLeast(hitY + 64.dp.toPx())
                val tSec = elapsedSec
                val songMsNow = visualSongPosMs
                val approachMs = speedMode.approachWindowMs
                val sourGlitch = sourGlitchIntensity.coerceIn(0f, 1f)
                val avgLayers = ((smoothLayerLevels[0] + smoothLayerLevels[1] + smoothLayerLevels[2] + smoothLayerLevels[3]) * 0.25f).coerceIn(0f, 1f)
                val holdSwellNow = activeHoldSwell.coerceIn(0f, 1f)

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

                // Stage vibrancy breathes directly with live playDriveGate + activeHoldSwell!
                val stageVitality = (0.24f + 0.46f * avgLayers + 0.30f * playDriveGate + 0.14f * holdSwellNow).coerceIn(0.24f, 1f)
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

                // 1. Living Aurora Backdrop
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to lerp(Color(0xFF060914), feverTint, (0.10f + 0.18f * realAudioPulse) * stageVitality),
                        0.45f to Color(0xFF050812),
                        0.82f to lerp(Color(0xFF0A1126), secondaryTint, (0.10f + 0.14f * realAudioPulse) * stageVitality),
                        1f to Color(0xFF03050B)
                    )
                )

                val orb1X = w * (0.26f + 0.18f * sin(tSec * 0.65f))
                val orb1Y = h * (0.34f + 0.06f * cos(tSec * 0.52f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to feverTint.copy(alpha = ((0.18f + 0.18f * realAudioPulse + 0.10f * holdSwellNow) * stageVitality).coerceAtMost(0.52f)),
                        1f to Color.Transparent,
                        center = Offset(orb1X, orb1Y),
                        radius = w * (0.72f + 0.12f * realAudioPulse)
                    ),
                    radius = w * (0.72f + 0.12f * realAudioPulse),
                    center = Offset(orb1X, orb1Y)
                )
                val orb2X = w * (0.76f - 0.18f * cos(tSec * 0.58f))
                val orb2Y = h * (0.64f + 0.05f * sin(tSec * 0.78f))
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to secondaryTint.copy(alpha = ((0.15f + 0.15f * realAudioPulse + 0.10f * holdSwellNow) * stageVitality).coerceAtMost(0.46f)),
                        1f to Color.Transparent,
                        center = Offset(orb2X, orb2Y),
                        radius = w * 0.70f
                    ),
                    radius = w * 0.70f,
                    center = Offset(orb2X, orb2Y)
                )

                // 2. Parallax Starfield (stretches into warp streaks during Fever OR Long-Hold!)
                val trailLenPx = (2f + feverLevel * 9f + holdSwellNow * 14f + realAudioPulse * 5f).dp.toPx()
                for (st in warpStars) {
                    val sx = st.xNorm * w
                    val sy = st.yNorm * hitY
                    if (sy < hudFadeTopY * 0.7f) continue
                    val starCol = when (st.tintIdx) {
                        0 -> Color.White
                        1 -> feverTint
                        else -> secondaryTint
                    }.copy(alpha = (0.18f + 0.62f * st.depth) * stageVitality)
                    if (feverLevel > 0 || holdSwellNow > 0.25f) {
                        drawLine(
                            color = starCol,
                            start = Offset(sx, sy),
                            end = Offset(sx, (sy - trailLenPx * st.depth).coerceAtLeast(0f)),
                            strokeWidth = (1.1f + 1.3f * st.depth).dp.toPx(),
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

                // 3. 4-Band Real Audio Equalizer Horizon
                val barCount = 28
                val barW = w / barCount
                for (b in 0 until barCount) {
                    val bandLane = (b * 4 / barCount).coerceIn(0, 3)
                    val bandLayerCol = SongAudioLayer.forLane(bandLane).color
                    val bandCharge = (0.18f + 0.62f * smoothLayerLevels[bandLane] + 0.25f * playDriveGate)
                    val glitchJitter = if (sourGlitch > 0.05f) (sin(b * 3.7f + tSec * 44f) * 0.48f * sourGlitch) else 0f
                    val barEnergy = if (snap != null && snap.energyTimeline.isNotEmpty()) {
                        val centerIdx = ((songMsNow.toLong() - snap.timelineStartMs) / 20L).toInt()
                        val offsetIdx = (centerIdx + (b - barCount / 2)).coerceIn(0, snap.energyTimeline.lastIndex)
                        (snap.energyTimeline[offsetIdx] * 3.4f * bandCharge + glitchJitter).coerceIn(0.06f, 1.30f)
                    } else {
                        ((0.18f + 0.52f * realAudioPulse + 0.28f * abs(sin(tSec * 4.0f + b * 0.50f))) * bandCharge + glitchJitter).coerceIn(0.06f, 1.30f)
                    }
                    val barH = (10.dp.toPx() + 68.dp.toPx() * barEnergy) * (if (phase == TilesGamePhase.PLAYING && !musicWaitingForTap) 1f else 0.16f)
                    val bx = b * barW + barW * 0.22f
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to bandLayerCol.copy(alpha = 0.30f + 0.30f * smoothLayerLevels[bandLane]),
                            1f to Color.Transparent,
                            startY = hitY - barH,
                            endY = hitY
                        ),
                        topLeft = Offset(bx, hitY - barH),
                        size = Size(barW * 0.56f, barH),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }

                // 4. 4-Lane Liquid Glass Rails + Volumetric Holding Aurora Pillars
                for (lane in 0..3) {
                    val lx = lane * laneW
                    val lCol = SongAudioLayer.forLane(lane).color
                    val isLaneHolding = tiles.any { it.isHolding && !it.isHit && it.lane == lane }
                    val flash = max(laneFlash[lane], laneKeyPress[lane] * 0.50f)
                    val err = laneErrorFlash[lane]
                    val layerGlow = smoothLayerLevels[lane] * 0.13f + (if (isLaneHolding) 0.18f else 0f)
                    if (layerGlow > 0.015f && err <= 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.50f to lCol.copy(alpha = layerGlow),
                                1f to lCol.copy(alpha = layerGlow * 1.45f),
                                startY = hudFadeTopY,
                                endY = hitY
                            ),
                            topLeft = Offset(lx, hudFadeTopY),
                            size = Size(laneW, (hitY - hudFadeTopY).coerceAtLeast(10f))
                        )
                    }
                    if (flash > 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.32f to lCol.copy(alpha = 0.28f * flash),
                                0.90f to Color.White.copy(alpha = 0.38f * flash),
                                1f to lCol.copy(alpha = 0.24f * flash),
                                startY = hudFadeTopY,
                                endY = hitY
                            ),
                            topLeft = Offset(lx, hudFadeTopY),
                            size = Size(laneW, (hitY - hudFadeTopY).coerceAtLeast(10f))
                        )
                    }
                    if (err > 0.01f) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.45f to Color(0xFFFF1744).copy(alpha = 0.44f * err),
                                1f to Color(0xFFFF5252).copy(alpha = 0.62f * err),
                                startY = hudFadeTopY,
                                endY = h
                            ),
                            topLeft = Offset(lx, hudFadeTopY),
                            size = Size(laneW, (h - hudFadeTopY).coerceAtLeast(10f))
                        )
                    }
                    if (lane > 0) {
                        drawLine(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.20f to Color.White.copy(alpha = 0.14f),
                                0.85f to feverTint.copy(alpha = 0.28f),
                                1f to Color.Transparent,
                                startY = hudFadeTopY,
                                endY = hitY
                            ),
                            start = Offset(lx, hudFadeTopY),
                            end = Offset(lx, hitY),
                            strokeWidth = 1.2.dp.toPx()
                        )
                    }
                }

                // 5. Render Falling Active Tiles + CLAMPED MELTING LONG-PRESS ANIMATIONS!
                val nextResumeTileId = if (musicWaitingForTap) {
                    tiles.filter { !it.isHit && !it.missed }.minByOrNull { it.hitTimeMs }?.id ?: -1L
                } else -1L

                val tilePadX = 6.dp.toPx()
                val tileCorner = CornerRadius(16.dp.toPx(), 16.dp.toPx())
                for (t in tiles) {
                    if (t.isHit) continue
                    val msUntilHit = t.hitTimeMs - songMsNow
                    if (msUntilHit > approachMs * 1.05f) continue

                    val bottomNorm = hitLineNorm - (msUntilHit / approachMs)
                    val heightNorm = if (t.kind == TileKind.LONG_HOLD && t.durationMs > 0L) {
                        (t.durationMs.toFloat() / approachMs).coerceIn(0.26f, 0.56f)
                    } else 0.19f
                    val topNorm = bottomNorm - heightNorm

                    val rawTy = topNorm * h
                    val rawBotY = bottomNorm * h

                    // KEY LONG-PRESS PHYSICS: While holding, clamp bottom edge right at hitY so the tile
                    // visibly MELTS & CONSUMES into the glowing plasma anchor at your finger!
                    val ty = rawTy
                    val botY = if (t.isHolding) min(rawBotY, hitY + 4.dp.toPx()) else rawBotY
                    val th = (botY - ty).coerceAtLeast(if (t.isHolding) 26.dp.toPx() else 30f)

                    if (botY < hudFadeTopY || ty > hitY + 95.dp.toPx()) continue
                    val entryAlpha = ((botY - hudFadeTopY) / (hudFadeEndY - hudFadeTopY).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    if (entryAlpha <= 0.02f) continue

                    val tx = t.lane * laneW + tilePadX
                    val tw = (laneW - tilePadX * 2f).coerceAtLeast(14f)
                    val laneLayerColor = SongAudioLayer.forLane(t.lane).color
                    val isResumeTarget = (t.id == nextResumeTileId)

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
                            primaryCol = if (t.isHolding) {
                                lerp(laneLayerColor, Color.White, 0.25f + 0.15f * sin(tSec * 18f))
                            } else {
                                lerp(Color(0xFF101C3B), laneLayerColor, 0.56f)
                            }
                            bottomCol = if (t.isHolding) lerp(Color(0xFF0A1432), laneLayerColor, 0.42f) else Color(0xFF070E24)
                            rimCol = if (t.isHolding) Color.White else laneLayerColor
                        }
                        else -> {
                            primaryCol = lerp(Color(0xFF0F1830), laneLayerColor, 0.34f)
                            bottomCol = Color(0xFF050914)
                            rimCol = laneLayerColor
                        }
                    }

                    if (isResumeTarget) {
                        val pulseHalo = (0.55f + 0.45f * sin(tSec * 9f))
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.44f * pulseHalo),
                            topLeft = Offset(tx - 5.dp.toPx(), ty - 5.dp.toPx()),
                            size = Size(tw + 10.dp.toPx(), th + 10.dp.toPx()),
                            cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx())
                        )
                    }

                    // Outer neon halo (intensifies & breathes dramatically while holding!)
                    val haloExpand = if (t.isHolding) (4.5f + 3.5f * sin(tSec * 16f)).dp.toPx() else 2.dp.toPx()
                    drawRoundRect(
                        color = laneLayerColor.copy(alpha = (if (t.isHolding) 0.56f else if (t.kind == TileKind.GOLDEN) 0.44f else 0.22f) * entryAlpha),
                        topLeft = Offset(tx - haloExpand, ty - haloExpand),
                        size = Size(tw + haloExpand * 2f, th + haloExpand * 2f),
                        cornerRadius = CornerRadius(19.dp.toPx(), 19.dp.toPx())
                    )

                    // 3D glossy liquid-glass tile body
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to primaryCol.copy(alpha = 0.96f * entryAlpha),
                            0.55f to lerp(primaryCol, bottomCol, 0.55f).copy(alpha = 0.96f * entryAlpha),
                            1f to bottomCol.copy(alpha = 0.98f * entryAlpha),
                            startY = ty,
                            endY = ty + th
                        ),
                        topLeft = Offset(tx, ty),
                        size = Size(tw, th),
                        cornerRadius = tileCorner
                    )

                    // Upper glass specular bevel
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.34f * entryAlpha),
                            0.40f to Color.White.copy(alpha = 0.04f * entryAlpha),
                            1f to Color.Transparent,
                            startY = ty,
                            endY = ty + th * 0.42f
                        ),
                        topLeft = Offset(tx + 2.dp.toPx(), ty + 2.dp.toPx()),
                        size = Size((tw - 4.dp.toPx()).coerceAtLeast(4f), (th * 0.40f).coerceAtLeast(8f)),
                        cornerRadius = CornerRadius(13.dp.toPx(), 13.dp.toPx())
                    )

                    if (t.kind == TileKind.LONG_HOLD) {
                        val centerX = tx + tw / 2f
                        val tailTopY = (ty + 16.dp.toPx()).coerceAtMost(botY - 12.dp.toPx())
                        val anchorY = (botY - 16.dp.toPx()).coerceAtLeast(tailTopY + 4.dp.toPx())
                        val beamSpan = (anchorY - tailTopY).coerceAtLeast(1f)

                        // Top glowing tail end-cap node
                        drawCircle(
                            color = laneLayerColor.copy(alpha = 0.85f * entryAlpha),
                            radius = 6.dp.toPx(),
                            center = Offset(centerX, tailTopY)
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.90f * entryAlpha),
                            radius = 3.dp.toPx(),
                            center = Offset(centerX, tailTopY)
                        )

                        if (t.isHolding) {
                            // ====================================================
                            // SPECTACULAR ACTIVE LONG-PRESS PLASMA & LIGHTNING FX!
                            // ====================================================
                            // 1) Radiant core beam
                            drawLine(
                                brush = Brush.verticalGradient(
                                    0f to laneLayerColor,
                                    0.45f to Color.White,
                                    1f to laneLayerColor,
                                    startY = tailTopY,
                                    endY = anchorY
                                ),
                                start = Offset(centerX, tailTopY),
                                end = Offset(centerX, anchorY),
                                strokeWidth = (10.dp.toPx() + 3.dp.toPx() * sin(tSec * 22f)),
                                cap = StrokeCap.Round
                            )

                            // 2) Twin intertwined helical sine-wave plasma ribbons streaming down!
                            val segs = 22
                            val amp = (tw * 0.30f).coerceIn(8f, 24f)
                            val wave1 = Path()
                            val wave2 = Path()
                            for (s in 0..segs) {
                                val frac = s.toFloat() / segs.toFloat()
                                val py = tailTopY + beamSpan * frac
                                val taper = sin(frac * PI).toFloat()
                                val angle = frac * 11f - tSec * 20f
                                val ox = sin(angle) * amp * taper
                                if (s == 0) {
                                    wave1.moveTo(centerX + ox, py)
                                    wave2.moveTo(centerX - ox, py)
                                } else {
                                    wave1.lineTo(centerX + ox, py)
                                    wave2.lineTo(centerX - ox, py)
                                }
                            }
                            drawPath(wave1, color = Color.White.copy(alpha = 0.92f), style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round))
                            drawPath(wave2, color = laneLayerColor.copy(alpha = 0.95f), style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round))

                            // 3) Jagged electric lightning bolt crackling inside the hold tile!
                            val bolt = Path()
                            val boltSegs = 9
                            for (s in 0..boltSegs) {
                                val frac = s.toFloat() / boltSegs.toFloat()
                                val py = tailTopY + beamSpan * frac
                                val jitter = if (s == 0 || s == boltSegs) 0f else sin(s * 17.3f + tSec * 48f) * (tw * 0.24f)
                                if (s == 0) bolt.moveTo(centerX, py) else bolt.lineTo(centerX + jitter, py)
                            }
                            drawPath(bolt, color = Color(0xFFFFFFCC).copy(alpha = 0.85f), style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))

                            // 4) Downward streaming energy chevrons feeding into your finger!
                            for (c in 0 until 4) {
                                val phaseF = ((tSec * 2.6f + c * 0.25f) % 1f)
                                val cy = tailTopY + beamSpan * phaseF
                                val chSize = 8.dp.toPx()
                                val cAlpha = (1f - abs(phaseF - 0.5f) * 2f).coerceIn(0.15f, 1f)
                                drawLine(Color.White.copy(alpha = cAlpha), Offset(centerX - chSize, cy - chSize * 0.6f), Offset(centerX, cy + chSize * 0.5f), 2.4.dp.toPx(), StrokeCap.Round)
                                drawLine(Color.White.copy(alpha = cAlpha), Offset(centerX + chSize, cy - chSize * 0.6f), Offset(centerX, cy + chSize * 0.5f), 2.4.dp.toPx(), StrokeCap.Round)
                            }

                            // 5) Glowing Radial Hold-Charge Ring locked right at the hit-line (hitY)!
                            val ringR = (24.dp.toPx() + 4.dp.toPx() * sin(tSec * 16f))
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0f to Color.White.copy(alpha = 0.95f),
                                    0.45f to laneLayerColor.copy(alpha = 0.72f),
                                    1f to Color.Transparent,
                                    center = Offset(centerX, hitY),
                                    radius = ringR * 1.45f
                                ),
                                radius = ringR * 1.45f,
                                center = Offset(centerX, hitY)
                            )
                            drawArc(
                                color = Color.White,
                                startAngle = -90f,
                                sweepAngle = (360f * t.holdProgress.coerceIn(0.05f, 1f)),
                                useCenter = false,
                                topLeft = Offset(centerX - ringR, hitY - ringR),
                                size = Size(ringR * 2f, ringR * 2f),
                                style = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round)
                            )
                        } else {
                            // Unpressed Long-Hold tile: sleek glowing spine + pulsing downward chevrons + touch orb!
                            drawLine(
                                brush = Brush.verticalGradient(
                                    0f to laneLayerColor.copy(alpha = 0.55f * entryAlpha),
                                    1f to Color.White.copy(alpha = 0.88f * entryAlpha),
                                    startY = tailTopY,
                                    endY = anchorY
                                ),
                                start = Offset(centerX, tailTopY),
                                end = Offset(centerX, anchorY),
                                strokeWidth = 5.5.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            // Gentle pulsing chevrons signaling "HOLD"
                            for (c in 0 until 2) {
                                val phaseF = ((tSec * 1.4f + c * 0.5f) % 1f)
                                val cy = tailTopY + beamSpan * phaseF
                                val chSize = 6.5.dp.toPx()
                                drawLine(Color.White.copy(alpha = 0.55f * entryAlpha), Offset(centerX - chSize, cy - 4.dp.toPx()), Offset(centerX, cy + 3.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                                drawLine(Color.White.copy(alpha = 0.55f * entryAlpha), Offset(centerX + chSize, cy - 4.dp.toPx()), Offset(centerX, cy + 3.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
                            }
                            drawCircle(
                                color = Color.White.copy(alpha = 0.94f * entryAlpha),
                                radius = 9.5.dp.toPx(),
                                center = Offset(centerX, anchorY)
                            )
                            drawCircle(
                                color = laneLayerColor.copy(alpha = 0.82f * entryAlpha),
                                radius = (15.dp.toPx() + 3.dp.toPx() * sin(tSec * 8f)),
                                center = Offset(centerX, anchorY),
                                style = Stroke(width = 2.2.dp.toPx())
                            )
                        }
                    } else {
                        // Crisp 5-bar waveform icon centered inside normal/golden tile
                        val cx = tx + tw / 2f
                        val cy = ty + th * 0.56f
                        val glyphCol = (if (t.kind == TileKind.GOLDEN) Color.White else rimCol).copy(alpha = 0.86f * entryAlpha)
                        val barHeights = floatArrayOf(8f, 16f, 11f, 18f, 9f)
                        val spacing = 5.0.dp.toPx()
                        val startX = cx - spacing * 2f
                        for (k in barHeights.indices) {
                            val bh = barHeights[k].dp.toPx() * (0.78f + 0.28f * realAudioPulse)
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

                    // Crisp glowing rim
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.90f * entryAlpha),
                            0.5f to rimCol.copy(alpha = 0.88f * entryAlpha),
                            1f to rimCol.copy(alpha = 0.48f * entryAlpha),
                            startY = ty,
                            endY = ty + th
                        ),
                        topLeft = Offset(tx, ty),
                        size = Size(tw, th),
                        cornerRadius = tileCorner,
                        style = Stroke(width = (if (isResumeTarget || t.isHolding || t.kind == TileKind.GOLDEN) 2.5f else 1.5f).dp.toPx())
                    )
                }

                // 6. Stationary Crisp Hit-Tile Shatter & Expand Flash Bursts
                for (b in hitBursts) {
                    val p = b.progress.coerceIn(0f, 1f)
                    val inv = (1f - p)
                    val expandPx = p * (if (b.isEarlyBreak) 8.dp.toPx() else 16.dp.toPx())
                    val bx = b.lane * laneW + tilePadX - expandPx * 0.5f
                    val bw = (laneW - tilePadX * 2f + expandPx).coerceAtLeast(10f)
                    val by = b.topPx - expandPx * 0.5f
                    val bh = b.heightPx + expandPx
                    drawRoundRect(
                        color = (if (b.isEarlyBreak) Color(0xFFFF9800) else Color.White).copy(alpha = inv * inv * 0.72f),
                        topLeft = Offset(bx, by),
                        size = Size(bw, bh),
                        cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx())
                    )
                    drawRoundRect(
                        color = b.color.copy(alpha = inv * 0.92f),
                        topLeft = Offset(bx, by),
                        size = Size(bw, bh),
                        cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                        style = Stroke(width = (3.5.dp.toPx() * inv).coerceAtLeast(1f))
                    )
                }

                // 7. Smooth Dark Top-HUD Vignette Curtain
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color(0xF5040712),
                        0.72f to Color(0xCC040712),
                        1f to Color.Transparent,
                        startY = 0f,
                        endY = hudFadeEndY
                    ),
                    topLeft = Offset.Zero,
                    size = Size(w, hudFadeEndY)
                )

                // 8. Sleek 3D 4-Layer Mastering Piano Deck (Above Android Gesture Bar!)
                val deckTop = hitY + 4.dp.toPx()
                val deckH = (safeKeyBottomY - deckTop).coerceAtLeast(62.dp.toPx())
                val keyPadX = 4.dp.toPx()
                for (lane in 0..3) {
                    val lCol = SongAudioLayer.forLane(lane).color
                    val isHoldingKey = tiles.any { it.isHolding && !it.isHit && it.lane == lane }
                    val press = if (isHoldingKey) 1f else laneKeyPress[lane].coerceIn(0f, 1f)
                    val charge = smoothLayerLevels[lane].coerceIn(0f, 1f)
                    val kx = lane * laneW + keyPadX
                    val kw = (laneW - keyPadX * 2f).coerceAtLeast(12f)
                    val pressShift = press * 5.dp.toPx()
                    val kTop = deckTop + pressShift
                    val kH = (deckH - pressShift).coerceAtLeast(44.dp.toPx())
                    val keyTint = lerp(Color(0xFF10182E), lCol, (charge * 0.34f + press * 0.62f).coerceIn(0f, 0.94f))

                    if (isHoldingKey) {
                        val pulseGlow = 0.35f + 0.25f * sin(tSec * 16f)
                        drawRoundRect(
                            color = lCol.copy(alpha = pulseGlow),
                            topLeft = Offset(kx - 3.dp.toPx(), kTop - 3.dp.toPx()),
                            size = Size(kw + 6.dp.toPx(), kH + 6.dp.toPx()),
                            cornerRadius = CornerRadius(17.dp.toPx(), 17.dp.toPx())
                        )
                    }

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to keyTint.copy(alpha = 0.74f + 0.22f * press),
                            0.55f to Color(0xFF0A0F1E).copy(alpha = 0.90f),
                            1f to Color(0xFF050812).copy(alpha = 0.96f),
                            startY = kTop,
                            endY = kTop + kH
                        ),
                        topLeft = Offset(kx, kTop),
                        size = Size(kw, kH),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx())
                    )

                    val barPad = 8.dp.toPx()
                    val barMaxW = (kw - barPad * 2f).coerceAtLeast(8f)
                    val barY = kTop + 9.dp.toPx()
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.14f),
                        topLeft = Offset(kx + barPad, barY),
                        size = Size(barMaxW, 4.5.dp.toPx()),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(lCol.copy(alpha = 0.78f), Color.White.copy(alpha = 0.94f)),
                            startX = kx + barPad,
                            endX = kx + barPad + barMaxW
                        ),
                        topLeft = Offset(kx + barPad, barY),
                        size = Size((barMaxW * charge).coerceAtLeast(4.dp.toPx()), 4.5.dp.toPx()),
                        cornerRadius = CornerRadius(4f, 4f)
                    )

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = 0.34f + 0.50f * press),
                            0.40f to lCol.copy(alpha = 0.30f + 0.44f * charge),
                            1f to Color.Transparent,
                            startY = kTop,
                            endY = kTop + kH
                        ),
                        topLeft = Offset(kx, kTop),
                        size = Size(kw, kH),
                        cornerRadius = CornerRadius(14.dp.toPx(), 14.dp.toPx()),
                        style = Stroke(width = (1.1f + 1.4f * press).dp.toPx())
                    )
                }

                // 9. Luminous 4-Color Laser Hit-Line
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.5f to feverTint.copy(alpha = 0.28f + 0.28f * realAudioPulse + 0.16f * holdSwellNow),
                        1f to Color.Transparent,
                        startY = hitY - 14.dp.toPx(),
                        endY = hitY + 14.dp.toPx()
                    ),
                    topLeft = Offset(0f, hitY - 14.dp.toPx()),
                    size = Size(w, 28.dp.toPx())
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
                    strokeWidth = (2.2f + 1.2f * realAudioPulse + 0.8f * holdSwellNow).dp.toPx()
                )
                for (lane in 0..3) {
                    val cx = (lane + 0.5f) * laneW
                    val lCol = SongAudioLayer.forLane(lane).color
                    val nodeR = (4.8f + 4.8f * laneFlash[lane] + 1.6f * realAudioPulse).dp.toPx()
                    drawCircle(
                        color = Color.White.copy(alpha = 0.78f + 0.22f * laneFlash[lane]),
                        radius = nodeR,
                        center = Offset(cx, hitY)
                    )
                    drawCircle(
                        color = lCol.copy(alpha = 0.68f),
                        radius = nodeR * 1.9f,
                        center = Offset(cx, hitY),
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                }

                // 10. Shockwaves & Spark Particles
                for (sw in shockwaves) {
                    val p = sw.progress.coerceIn(0f, 1f)
                    val radius = 14.dp.toPx() + sw.maxRadiusDp.dp.toPx() * p
                    drawCircle(
                        color = sw.color.copy(alpha = (1f - p) * 0.84f),
                        radius = radius,
                        center = Offset(sw.x, sw.y),
                        style = Stroke(width = (3.4.dp.toPx() * (1f - p * 0.7f)).coerceAtLeast(0.8f))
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

                // 11. Fever / Hold Side Aura + Sour Chromatic Glitch Scanlines
                if ((feverLevel > 0 || holdSwellNow > 0.2f) && sourGlitch < 0.1f) {
                    val edgeAlpha = ((0.12f + 0.10f * realAudioPulse) * max(feverLevel.toFloat(), holdSwellNow * 1.6f)).coerceAtMost(0.38f)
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
                        val gy = h * ((0.22f + g * 0.15f + sin(tSec * 30f + g) * 0.03f).coerceIn(0.10f, 0.90f))
                        drawRect(
                            color = (if (g % 2 == 0) Color(0xFFFF1744) else Color(0xFF00E5FF)).copy(alpha = 0.24f * sourGlitch),
                            topLeft = Offset(0f, gy),
                            size = Size(w, 2.5.dp.toPx())
                        )
                    }
                }
            }

            // =========================================================
            // LTR-LOCKED BOTTOM LAYER LABELS (100% ALIGNED WITH LANES 0..3)
            // =========================================================
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    @Suppress("UNUSED_VARIABLE")
                    val redrawTick = frameTick
                    SongAudioLayer.entries.forEach { layer ->
                        val pct = (smoothLayerLevels[layer.laneIndex] * 100f).roundToInt().coerceIn(0, 100)
                        val isHeld = activeHoldLaneForHud == layer.laneIndex
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = if (isHeld) (if (isEn) "HOLD!" else "מחזיק!") else layer.shortLabel(isEn),
                                color = if (isHeld || pct >= 65) Color.White else layer.color,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1
                            )
                            Text(
                                text = "$pct%",
                                color = layer.color.copy(alpha = 0.94f),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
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
                        modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.52f))
                    ) {
                        Icon(Icons.Rounded.Close, "Close", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
                    }

                    val nowPlayingTrack = activeTrack
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.56f))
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
                                modifier = Modifier.size(36.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.52f))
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
                                .background(Color.Black.copy(alpha = 0.54f))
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
                            Icon(Icons.Rounded.Tune, "Conductor Depth", tint = Color(0xFF38C6FF), modifier = Modifier.size(15.dp))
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

                // Score, Live Quality/Hold Pill & Lives Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.48f))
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
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.graphicsLayer {
                                scaleX = scorePopScale.value
                                scaleY = scorePopScale.value
                            }
                        )
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color.Black.copy(alpha = 0.62f))
                                .border(1.dp, qualityTierColor.copy(alpha = 0.72f), RoundedCornerShape(50))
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
                            .background(Color.Black.copy(alpha = 0.48f))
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
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(top = 5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.44f))
                            .padding(horizontal = 12.dp, vertical = 3.dp)
                    )
                }

                if (phase == TilesGamePhase.PLAYING && state.isBusyLoading) {
                    Row(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.56f))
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
                            .padding(top = 6.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color(0xDD5C1222))
                            .border(1.dp, Color(0xFFFF6B6B), RoundedCornerShape(50))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.MusicOff, null, tint = Color(0xFFFFD54F), modifier = Modifier.size(15.dp))
                        Text(
                            text = str.t("השיר נעצר! הקש על האריח המואר כדי להמשיך", "Song paused! Tap the glowing tile to resume"),
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // Floating Judgement Popup
            val activePopup = judgementPopup
            if (activePopup != null && (elapsedSec - activePopup.createdAtSec) < 0.56f && phase == TilesGamePhase.PLAYING) {
                val age = ((elapsedSec - activePopup.createdAtSec) / 0.56f).coerceIn(0f, 1f)
                val popY = with(density) { (-38.dp * age).toPx() }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(top = 90.dp)
                        .graphicsLayer {
                            translationY = popY
                            val s = 1.20f - 0.20f * age
                            scaleX = s
                            scaleY = s
                            alpha = (1f - age).coerceIn(0f, 1f)
                        }
                ) {
                    Text(
                        text = activePopup.text,
                        color = activePopup.color,
                        fontSize = 24.sp,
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
                        text = str.t("אריחי קסם • ניצוח חי בשיר", "Magic Tiles • Live Conductor"),
                        color = Color.White,
                        fontSize = 25.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (usingLikedPlaylist) {
                            str.t(
                                "כל לחיצה פותחת את השיר ל-100% HD והחזקה ארוכה מנפחת את הסאונד ב-${likedPool.size} השירים שאהבת!",
                                "Every tap opens the song to 100% HD and long-holds swell Bass, Vocals & 3D across your ${likedPool.size} Liked Songs!"
                            )
                        } else {
                            str.t(
                                "כל לחיצה פותחת את השיר ל-100% HD והחזקה ארוכה מנפחת את כל שכבות הסאונד!",
                                "Every tap opens the real song to 100% HD and long-holds swell all audio layers!"
                            )
                        },
                        color = Color(0xFFBBD6FA),
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(12.dp))

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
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

                    Spacer(Modifier.height(24.dp))

                    Box(
                        modifier = Modifier
                            .width(126.dp)
                            .height(158.dp)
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
                                text = str.t("לחץ לנגן את השיר", "TAP TO CONDUCT"),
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
                        .fillMaxWidth(0.84f)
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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(str.t("פעימת קצב עדינה בלחיצה", "Subtle Tactile Beat Pulse"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Switch(checked = tactilePulseEnabled, onCheckedChange = { tactilePulseEnabled = it })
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
