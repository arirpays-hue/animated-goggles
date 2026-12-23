@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.webkit.WebView
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

/**
 * 4 Widely-Separated Shake Intensities measured on net linear acceleration (gravity removed):
 * - HIGH   (Light):      0.72g × 1 flick  -> effortless quick wrist flick
 * - MEDIUM (Balanced):   1.55g × 2 shakes -> deliberate back-and-forth shake
 * - LOW    (Firm):       2.65g × 2 shakes -> strong energetic shake (prevents accidental skips)
 * - HARD   (Very Hard):  3.85g × 3 shakes -> vigorous triple shake (safe for running / pocket)
 */
enum class ShakeSensitivity(
    val code: String,
    val linearThresholdG: Float,
    val requiredPeaks: Int,
    val peakWindowMs: Long,
    val minPeakSpacingMs: Long,
    val cooldownMs: Long,
    val shortHe: String,
    val shortEn: String,
    val descHe: String,
    val descEn: String
) {
    HIGH(
        code = "HIGH",
        linearThresholdG = 0.72f,
        requiredPeaks = 1,
        peakWindowMs = 450L,
        minPeakSpacingMs = 70L,
        cooldownMs = 1_250L,
        shortHe = "עדין",
        shortEn = "Light",
        descHe = "ניעור קליל ביד אחת (0.72g • תנועה 1)",
        descEn = "Quick light wrist flick (0.72g • 1 flick)"
    ),
    MEDIUM(
        code = "MEDIUM",
        linearThresholdG = 1.55f,
        requiredPeaks = 2,
        peakWindowMs = 560L,
        minPeakSpacingMs = 85L,
        cooldownMs = 1_650L,
        shortHe = "בינוני",
        shortEn = "Medium",
        descHe = "ניעור ברור הלוך-חזור (1.55g • 2 תנועות)",
        descEn = "Deliberate back-and-forth shake (1.55g • 2 shakes)"
    ),
    LOW(
        code = "LOW",
        linearThresholdG = 2.65f,
        requiredPeaks = 2,
        peakWindowMs = 520L,
        minPeakSpacingMs = 90L,
        cooldownMs = 1_900L,
        shortHe = "חזק",
        shortEn = "Firm",
        descHe = "ניעור נמרץ וחזק למניעת הפעלות שווא (2.65g • 2 תנועות)",
        descEn = "Firm deliberate shake, anti-accidental (2.65g • 2 shakes)"
    ),
    HARD(
        code = "HARD",
        linearThresholdG = 3.85f,
        requiredPeaks = 3,
        peakWindowMs = 700L,
        minPeakSpacingMs = 80L,
        cooldownMs = 2_150L,
        shortHe = "חזק מאוד",
        shortEn = "Extreme",
        descHe = "ניעור עוצמתי במיוחד לריצה ובכיס (3.85g • 3 תנועות)",
        descEn = "Vigorous shake for running & pocket (3.85g • 3 shakes)"
    );

    val thresholdG: Float get() = 1.0f + linearThresholdG

    fun shortLabel(isEn: Boolean): String = if (isEn) shortEn else shortHe
    fun label(isEn: Boolean): String = if (isEn) "$shortEn ($descEn)" else "$shortHe ($descHe)"
    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe

    companion object {
        fun fromCode(raw: String?): ShakeSensitivity =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) } ?: MEDIUM
    }
}

enum class AudioLabVibePreset(
    val labelHe: String,
    val labelEn: String,
    val speed: Float,
    val pitchSemitones: Float
) {
    ORIGINAL("רגיל (מקורי)", "Original", 1.0f, 0f),
    SLOWED_DEEP("Slowed & Deep", "Slowed & Deep", 0.85f, -2.0f),
    NIGHTCORE("Nightcore", "Nightcore", 1.20f, 2.5f),
    GYM_TURBO("אנרגיית אימון", "Gym Boost", 1.10f, 0.5f),
    PODCAST_FAST("פודקאסט חד", "Crisp Podcast", 1.35f, 0f);

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class SonifyAudioLabPrefs(
    val skipSilenceEnabled: Boolean = false,
    val pitchSemitones: Float = 0f,
    val smoothPauseFadeEnabled: Boolean = true,
    val doubleTapCoverSeekEnabled: Boolean = true,
    val customSeekJumpSec: Int = 10,
    val shakeToSkipEnabled: Boolean = false,
    val shakeSensitivity: ShakeSensitivity = ShakeSensitivity.MEDIUM,
    val flipToPauseEnabled: Boolean = false,
    val autoResumeOnBluetoothConnect: Boolean = false,
    val pauseOnHeadsetDisconnectToSpeaker: Boolean = true,
    val sponsorBlockAutoSkipEnabled: Boolean = false,
    val podcastAutoSkipIntroSec: Int = 0
) {
    val pitchMultiplier: Float
        get() = 2.0.pow(pitchSemitones.coerceIn(-6f, 6f).toDouble() / 12.0).toFloat().coerceIn(0.5f, 2.0f)

    val pitchLabel: String
        get() = if (kotlin.math.abs(pitchSemitones) < 0.05f) "0 st"
        else String.format(Locale.US, "%+.1f st", pitchSemitones)
}

data class SponsorBlockIntroRange(
    val startMs: Long,
    val endMs: Long
)

/**
 * Persistent store for Sonify Audio Lab & Smart Playback Automation:
 * - Real ExoPlayer Skip Silence + Live Semitone Pitch Shifter
 * - Smooth Pause/Resume Micro-Fade
 * - Double-Tap Album Cover Seek (±5/10/15/30s)
 * - Global + Screen-Off Hardware Accelerometer Shake-to-Skip
 * - Auto-Resume on Bluetooth / Headphones Connect
 * - SponsorBlock Auto-Skip Non-Music Intros on YouTube + Podcast Auto-Skip Intro
 */
object SonifyAudioLabStore {
    private const val PREF_NAME = "sonify_audio_lab_extras_v1"

    private val _prefs = MutableStateFlow(SonifyAudioLabPrefs())
    val prefs: StateFlow<SonifyAudioLabPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    private val sponsorHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(1500, TimeUnit.MILLISECONDS)
            .readTimeout(1800, TimeUnit.MILLISECONDS)
            .callTimeout(2200, TimeUnit.MILLISECONDS)
            .build()
    }
    private val sponsorCache = ConcurrentHashMap<String, SponsorBlockIntroRange>()
    private val sponsorNoneMarker = SponsorBlockIntroRange(-1L, -1L)

    fun ensureLoaded(context: Context): SonifyAudioLabPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val loadedCfg = SonifyAudioLabPrefs(
                skipSilenceEnabled = p.getBoolean("skip_silence", false),
                pitchSemitones = p.getFloat("pitch_semi", 0f).coerceIn(-6f, 6f),
                smoothPauseFadeEnabled = p.getBoolean("smooth_pause_fade", true),
                doubleTapCoverSeekEnabled = p.getBoolean("dtap_cover_seek", true),
                customSeekJumpSec = p.getInt("seek_jump_sec", 10).let { if (it in listOf(5, 10, 15, 30)) it else 10 },
                shakeToSkipEnabled = p.getBoolean("shake_skip", false),
                shakeSensitivity = ShakeSensitivity.fromCode(p.getString("shake_sens", ShakeSensitivity.MEDIUM.code)),
                flipToPauseEnabled = p.getBoolean("flip_to_pause", false),
                autoResumeOnBluetoothConnect = p.getBoolean("bt_auto_resume", false),
                pauseOnHeadsetDisconnectToSpeaker = p.getBoolean("pause_on_bt_disconnect", true),
                sponsorBlockAutoSkipEnabled = p.getBoolean("sb_auto_skip", false),
                podcastAutoSkipIntroSec = p.getInt("pod_intro_skip", 0).let { if (it in listOf(0, 10, 15, 30, 45)) it else 0 }
            )
            _prefs.value = loadedCfg
            loaded = true
            return loadedCfg
        }
    }

    fun current(): SonifyAudioLabPrefs = _prefs.value

    fun update(context: Context, transform: (SonifyAudioLabPrefs) -> SonifyAudioLabPrefs): SonifyAudioLabPrefs {
        val next = transform(ensureLoaded(context)).let {
            it.copy(
                pitchSemitones = (round(it.pitchSemitones * 2f) / 2f).coerceIn(-6f, 6f),
                customSeekJumpSec = it.customSeekJumpSec.coerceIn(5, 30),
                podcastAutoSkipIntroSec = it.podcastAutoSkipIntroSec.coerceIn(0, 60)
            )
        }
        _prefs.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("skip_silence", next.skipSilenceEnabled)
            .putFloat("pitch_semi", next.pitchSemitones)
            .putBoolean("smooth_pause_fade", next.smoothPauseFadeEnabled)
            .putBoolean("dtap_cover_seek", next.doubleTapCoverSeekEnabled)
            .putInt("seek_jump_sec", next.customSeekJumpSec)
            .putBoolean("shake_skip", next.shakeToSkipEnabled)
            .putString("shake_sens", next.shakeSensitivity.code)
            .putBoolean("flip_to_pause", next.flipToPauseEnabled)
            .putBoolean("bt_auto_resume", next.autoResumeOnBluetoothConnect)
            .putBoolean("pause_on_bt_disconnect", next.pauseOnHeadsetDisconnectToSpeaker)
            .putBoolean("sb_auto_skip", next.sponsorBlockAutoSkipEnabled)
            .putInt("pod_intro_skip", next.podcastAutoSkipIntroSec)
            .apply()
        return next
    }

    /**
     * Fetches verified SponsorBlock `music_offtopic` leading non-music intro segment for a YouTube videoId.
     * Returns null if no verified non-music intro (>= 4.0s) exists.
     */
    suspend fun fetchLeadingNonMusicIntro(videoId: String): SponsorBlockIntroRange? = withContext(Dispatchers.IO) {
        if (videoId.length != 11) return@withContext null
        sponsorCache[videoId]?.let { cached ->
            return@withContext if (cached.endMs > 0L) cached else null
        }
        val found = runCatching {
            val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&categories=%5B%22music_offtopic%22%5D"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "SonifyAndroid/12")
                .header("Accept", "application/json")
                .build()
            sponsorHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val arr = JSONArray(resp.body?.string() ?: return@use null)
                var bestEndMs = 0L
                var bestStartMs = 0L
                for (i in 0 until arr.length()) {
                    val seg = arr.optJSONObject(i)?.optJSONArray("segment") ?: continue
                    if (seg.length() < 2) continue
                    val sSec = seg.optDouble(0, -1.0)
                    val eSec = seg.optDouble(1, -1.0)
                    if (sSec in 0.0..2.5 && eSec in 4.0..55.0 && (eSec - sSec) >= 3.8) {
                        val endMs = (eSec * 1000.0).toLong()
                        if (endMs > bestEndMs) {
                            bestStartMs = (sSec * 1000.0).toLong()
                            bestEndMs = endMs
                        }
                    }
                }
                if (bestEndMs >= 4_000L) SponsorBlockIntroRange(bestStartMs, bestEndMs) else null
            }
        }.getOrNull()
        sponsorCache[videoId] = found ?: sponsorNoneMarker
        found
    }
}

/**
 * Global + Background + Screen-Off Hardware Accelerometer Shake-to-Skip Engine:
 * 1. Runs on a dedicated background HandlerThread (NEVER stops when switching tabs, minimizing app, or turning screen OFF!).
 * 2. Uses a high-pass gravity filter (`alpha = 0.80f`) to isolate pure linear shake G-force regardless of phone angle.
 * 3. Counts distinct shake peaks within `peakWindowMs` so each of the 4 sensitivity tiers feels dramatically different.
 * 4. Re-registers with `maxReportLatencyUs = 0` on `ACTION_SCREEN_OFF` + holds a lightweight `PARTIAL_WAKE_LOCK`
 *    ONLY while music is actively playing & shake-to-skip is ON (fixes Xiaomi HyperOS / Android screen-off sensor pause!).
 */
object BackgroundShakeDetector {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    private var appContext: Context? = null
    private var sensorManager: SensorManager? = null
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var isRegistered: Boolean = false

    @Volatile private var activeSensitivity: ShakeSensitivity = ShakeSensitivity.MEDIUM
    @Volatile private var onShakeCallback: (() -> Unit)? = null

    // Gravity isolation + multi-peak shake detection state (accessed on sensorThread)
    private var gravityInitialized = false
    private var gravX = 0f
    private var gravY = 0f
    private var gravZ = 0f
    private var peakCount = 0
    private var firstPeakMs = 0L
    private var lastPeakMs = 0L
    private var lastTriggerMs = 0L
    private var lastMeterEmitMs = 0L

    private val _livePeakLinearG = MutableStateFlow(0f)
    val livePeakLinearG: StateFlow<Float> = _livePeakLinearG.asStateFlow()

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val vals = event?.values ?: return
            if (vals.size < 3) return

            val x = vals[0]
            val y = vals[1]
            val z = vals[2]

            if (!gravityInitialized) {
                gravX = x
                gravY = y
                gravZ = z
                gravityInitialized = true
                return
            }

            // High-pass filter cleanly removes 1g gravity regardless of portrait/landscape/pocket tilt
            val alpha = 0.80f
            gravX = alpha * gravX + (1f - alpha) * x
            gravY = alpha * gravY + (1f - alpha) * y
            gravZ = alpha * gravZ + (1f - alpha) * z

            val linX = (x - gravX) / SensorManager.GRAVITY_EARTH
            val linY = (y - gravY) / SensorManager.GRAVITY_EARTH
            val linZ = (z - gravZ) / SensorManager.GRAVITY_EARTH
            val linearG = sqrt((linX * linX + linY * linY + linZ * linZ).toDouble()).toFloat()

            val now = System.currentTimeMillis()
            if (linearG > _livePeakLinearG.value || (now - lastMeterEmitMs) >= 180L) {
                lastMeterEmitMs = now
                _livePeakLinearG.value = if (linearG >= 0.15f) linearG else 0f
            }

            val sens = activeSensitivity
            if (now - lastTriggerMs < sens.cooldownMs) return

            if (linearG >= sens.linearThresholdG) {
                if (peakCount == 0 || (now - firstPeakMs) > sens.peakWindowMs) {
                    peakCount = 1
                    firstPeakMs = now
                    lastPeakMs = now
                } else if ((now - lastPeakMs) >= sens.minPeakSpacingMs) {
                    peakCount++
                    lastPeakMs = now
                }

                if (peakCount >= sens.requiredPeaks) {
                    peakCount = 0
                    firstPeakMs = 0L
                    lastPeakMs = 0L
                    lastTriggerMs = now
                    val cb = onShakeCallback
                    if (cb != null) {
                        mainHandler.post { cb() }
                    }
                }
            } else if (peakCount > 0 && (now - firstPeakMs) > sens.peakWindowMs) {
                peakCount = 0
                firstPeakMs = 0L
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun sync(
        context: Context,
        shouldListen: Boolean,
        sensitivity: ShakeSensitivity,
        onShake: () -> Unit
    ) {
        synchronized(lock) {
            appContext = context.applicationContext
            activeSensitivity = sensitivity
            onShakeCallback = onShake
            if (shouldListen) {
                startLocked(context.applicationContext)
            } else {
                stopLocked()
            }
        }
    }

    fun stop(context: Context? = null) {
        synchronized(lock) {
            if (context != null) appContext = context.applicationContext
            onShakeCallback = null
            stopLocked()
        }
    }

    private fun startLocked(ctx: Context) {
        if (isRegistered) {
            ensureWakeLockHeldLocked(ctx)
            return
        }
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorManager = sm

        val thread = HandlerThread("SonifyBgShakeThread").apply { start() }
        val handler = Handler(thread.looper)
        sensorThread = thread
        sensorHandler = handler

        gravityInitialized = false
        peakCount = 0
        firstPeakMs = 0L
        lastPeakMs = 0L

        registerAccelerometerLocked(sm, accel, handler)
        ensureWakeLockHeldLocked(ctx)
        registerScreenStateReceiverLocked(ctx)
        isRegistered = true
    }

    private fun registerAccelerometerLocked(sm: SensorManager, accel: Sensor, handler: Handler) {
        runCatching {
            // maxReportLatencyUs = 0 disables hardware FIFO batching so shakes fire immediately even with screen OFF!
            sm.registerListener(sensorListener, accel, SensorManager.SENSOR_DELAY_GAME, 0, handler)
        }.onFailure {
            runCatching {
                sm.registerListener(sensorListener, accel, SensorManager.SENSOR_DELAY_GAME)
            }
        }
    }

    private fun ensureWakeLockHeldLocked(ctx: Context) {
        runCatching {
            if (wakeLock == null) {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sonify:BgShakeWakeLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(180L * 60L * 1000L)
            }
        }
    }

    private fun registerScreenStateReceiverLocked(ctx: Context) {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val act = intent?.action ?: return
                if (act == Intent.ACTION_SCREEN_OFF || act == Intent.ACTION_SCREEN_ON) {
                    // Re-arm sensor listener right after screen off (critical for Xiaomi HyperOS & Samsung Doze!)
                    mainHandler.postDelayed({
                        synchronized(lock) {
                            if (!isRegistered) return@synchronized
                            val sm = sensorManager ?: return@synchronized
                            val handler = sensorHandler ?: return@synchronized
                            val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return@synchronized
                            runCatching { sm.unregisterListener(sensorListener) }
                            gravityInitialized = false
                            peakCount = 0
                            registerAccelerometerLocked(sm, accel, handler)
                            appContext?.let { ensureWakeLockHeldLocked(it) }
                        }
                    }, 180L)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                ctx.registerReceiver(receiver, filter)
            }
            screenReceiver = receiver
        }
    }

    private fun stopLocked() {
        if (isRegistered) {
            runCatching { sensorManager?.unregisterListener(sensorListener) }
            isRegistered = false
        }
        screenReceiver?.let { r ->
            runCatching { appContext?.unregisterReceiver(r) }
        }
        screenReceiver = null
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        sensorHandler?.removeCallbacksAndMessages(null)
        sensorHandler = null
        runCatching { sensorThread?.quitSafely() }
        sensorThread = null
        gravityInitialized = false
        peakCount = 0
        _livePeakLinearG.value = 0f
    }
}

/**
 * Battery-safe Flip-to-Pause Hardware Gravity Detector (works foreground, background & screen-off):
 * - Arms ONLY while `flipToPauseEnabled == true` AND music is actively playing (auto-stops on pause).
 * - Requires observing the phone NOT face-down first (prevents immediate pause if user starts playback
 *   from Bluetooth while the phone is already resting face-down).
 * - Triggers pause only after the phone is held flat face-down (Z <= -8.2 m/s^2) steadily for 380ms,
 *   ignoring brief bumps or pocket movements.
 */
object BackgroundFlipToPauseDetector {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val lock = Any()

    private var appContext: Context? = null
    private var sensorManager: SensorManager? = null
    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null
    private var screenReceiver: BroadcastReceiver? = null
    private var isRegistered: Boolean = false

    @Volatile private var onFlipPauseCallback: (() -> Unit)? = null

    private var gravityInit = false
    private var gravX = 0f
    private var gravY = 0f
    private var gravZ = 0f
    private var notFaceDownSinceMs = 0L
    private var armedAfterNotFaceDown = false
    private var faceDownSinceMs = 0L
    private var lastTriggerMs = 0L

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val vals = event?.values ?: return
            if (vals.size < 3) return

            val x = vals[0]
            val y = vals[1]
            val z = vals[2]
            if (!gravityInit) {
                gravX = x
                gravY = y
                gravZ = z
                gravityInit = true
                return
            }

            // Smooth low-pass filter to isolate steady gravity orientation
            val alpha = 0.72f
            gravX = alpha * gravX + (1f - alpha) * x
            gravY = alpha * gravY + (1f - alpha) * y
            gravZ = alpha * gravZ + (1f - alpha) * z

            val now = System.currentTimeMillis()
            if (now - lastTriggerMs < 2_000L) return

            val isFaceDownFlat = gravZ <= -8.15f && abs(gravX) <= 3.7f && abs(gravY) <= 3.7f
            val isClearlyNotFaceDown = gravZ >= -5.5f

            if (!armedAfterNotFaceDown) {
                if (isClearlyNotFaceDown) {
                    if (notFaceDownSinceMs == 0L) notFaceDownSinceMs = now
                    if (now - notFaceDownSinceMs >= 250L) {
                        armedAfterNotFaceDown = true
                    }
                } else {
                    notFaceDownSinceMs = 0L
                }
                return
            }

            if (isFaceDownFlat) {
                if (faceDownSinceMs == 0L) faceDownSinceMs = now
                if (now - faceDownSinceMs >= 380L) {
                    lastTriggerMs = now
                    armedAfterNotFaceDown = false
                    notFaceDownSinceMs = 0L
                    faceDownSinceMs = 0L
                    val cb = onFlipPauseCallback
                    if (cb != null) {
                        mainHandler.post { cb() }
                    }
                }
            } else {
                faceDownSinceMs = 0L
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun sync(
        context: Context,
        shouldListen: Boolean,
        onFlipToPause: () -> Unit
    ) {
        synchronized(lock) {
            appContext = context.applicationContext
            onFlipPauseCallback = onFlipToPause
            if (shouldListen) {
                startLocked(context.applicationContext)
            } else {
                stopLocked()
            }
        }
    }

    fun stop(context: Context? = null) {
        synchronized(lock) {
            if (context != null) appContext = context.applicationContext
            onFlipPauseCallback = null
            stopLocked()
        }
    }

    private fun startLocked(ctx: Context) {
        if (isRegistered) return
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorManager = sm

        val thread = HandlerThread("SonifyBgFlipThread").apply { start() }
        val handler = Handler(thread.looper)
        sensorThread = thread
        sensorHandler = handler

        gravityInit = false
        notFaceDownSinceMs = 0L
        armedAfterNotFaceDown = false
        faceDownSinceMs = 0L

        registerAccelLocked(sm, accel, handler)
        registerScreenReceiverLocked(ctx)
        isRegistered = true
    }

    private fun registerAccelLocked(sm: SensorManager, accel: Sensor, handler: Handler) {
        runCatching {
            sm.registerListener(sensorListener, accel, SensorManager.SENSOR_DELAY_NORMAL, 0, handler)
        }.onFailure {
            runCatching {
                sm.registerListener(sensorListener, accel, SensorManager.SENSOR_DELAY_NORMAL)
            }
        }
    }

    private fun registerScreenReceiverLocked(ctx: Context) {
        if (screenReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                val act = intent?.action ?: return
                if (act == Intent.ACTION_SCREEN_OFF || act == Intent.ACTION_SCREEN_ON) {
                    mainHandler.postDelayed({
                        synchronized(lock) {
                            if (!isRegistered) return@synchronized
                            val sm = sensorManager ?: return@synchronized
                            val handler = sensorHandler ?: return@synchronized
                            val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return@synchronized
                            runCatching { sm.unregisterListener(sensorListener) }
                            registerAccelLocked(sm, accel, handler)
                        }
                    }, 180L)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                ctx.registerReceiver(receiver, filter)
            }
            screenReceiver = receiver
        }
    }

    private fun stopLocked() {
        if (isRegistered) {
            runCatching { sensorManager?.unregisterListener(sensorListener) }
            isRegistered = false
        }
        screenReceiver?.let { r ->
            runCatching { appContext?.unregisterReceiver(r) }
        }
        screenReceiver = null
        sensorHandler?.removeCallbacksAndMessages(null)
        sensorHandler = null
        runCatching { sensorThread?.quitSafely() }
        sensorThread = null
        gravityInit = false
        notFaceDownSinceMs = 0L
        armedAfterNotFaceDown = false
        faceDownSinceMs = 0L
    }
}

/**
 * Backwards-compatible stub: Shake-to-Skip now runs globally (foreground, background & screen OFF)
 * via `BackgroundShakeDetector` in `AppViewModel`, preventing double-skips when NowPlaying is open.
 */
@Composable
fun ShakeToSkipEffect(
    enabled: Boolean,
    sensitivity: ShakeSensitivity,
    onShakeDetected: () -> Unit
) {
    // Handled globally by BackgroundShakeDetector so it stays active across all tabs & screen-off.
}

/**
 * Guarantees real-time pitch shifting across ExoPlayer/Media3 (and WebView fallback):
 * 1. Always dispatches onto Main looper so ExoPlayer never throws wrong-thread exceptions.
 * 2. Disables Audio Offload when pitch != 1.0 so SonicAudioProcessor actively shifts pitch
 *    instead of hardware offload silently bypassing PlaybackParameters.pitch.
 * 3. Applies PlaybackParameters(speed, pitchMultiplier) directly to every active ExoPlayer/Player
 *    field inside AudioEngine (in addition to audioEngine.applyAudioLabNow()).
 */
object SonifyPitchEngine {
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var cachedAudioEngineClass: Class<*>? = null
    @Volatile private var cachedFields: List<java.lang.reflect.Field> = emptyList()

    fun applyLivePitch(
        audioEngine: AudioEngine,
        speed: Float,
        pitchMultiplier: Float,
        isWebEngine: Boolean = false
    ) {
        val safeSpeed = speed.coerceIn(0.25f, 4.0f)
        val safePitch = pitchMultiplier.coerceIn(0.5f, 2.0f)
        val task = Runnable {
            runCatching { audioEngine.applyAudioLabNow() }
            applyToInternalPlayers(audioEngine, safeSpeed, safePitch, isWebEngine)
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run()
        } else {
            mainHandler.post(task)
        }
    }

    private fun getInspectableFields(cls: Class<*>): List<java.lang.reflect.Field> {
        if (cachedAudioEngineClass === cls && cachedFields.isNotEmpty()) return cachedFields
        val list = mutableListOf<java.lang.reflect.Field>()
        var c: Class<*>? = cls
        while (c != null && c != Any::class.java) {
            runCatching {
                for (f in c.declaredFields) {
                    if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                    f.isAccessible = true
                    list.add(f)
                }
            }
            c = c.superclass
        }
        cachedAudioEngineClass = cls
        cachedFields = list
        return list
    }

    private fun applyToInternalPlayers(
        audioEngine: AudioEngine,
        speed: Float,
        pitch: Float,
        isWebEngine: Boolean
    ) {
        val fields = getInspectableFields(audioEngine.javaClass)
        val needsPitchProcessing = abs(pitch - 1.0f) >= 0.01f

        for (f in fields) {
            val value = runCatching { f.get(audioEngine) }.getOrNull() ?: continue
            if (tryApplyToExoPlayerObject(value, speed, pitch, needsPitchProcessing)) {
                continue
            }
            if (isWebEngine) {
                if (value is WebView) {
                    applyPitchToWebView(value, speed, pitch)
                } else if (f.name.contains("web", ignoreCase = true)) {
                    findWebViewInside(value)?.let { wv -> applyPitchToWebView(wv, speed, pitch) }
                }
            }
        }
    }

    private fun tryApplyToExoPlayerObject(
        target: Any,
        speed: Float,
        pitch: Float,
        needsPitchProcessing: Boolean
    ): Boolean {
        val cls = target.javaClass
        val setMethod = cls.methods.firstOrNull { m ->
            m.name == "setPlaybackParameters" &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0].simpleName == "PlaybackParameters"
        } ?: return false

        val paramsClass = setMethod.parameterTypes[0]

        // Disable audio offload when pitch shifting is active so SonicAudioProcessor is never bypassed
        if (needsPitchProcessing) {
            disableAudioOffloadIfSupported(target)
        }

        // Construct PlaybackParameters(speed, pitch) on the exact runtime class (Media3 or ExoPlayer2)
        val newParams = runCatching {
            val ctor = paramsClass.getConstructor(
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType
            )
            ctor.newInstance(speed, pitch)
        }.getOrNull() ?: return false

        runCatching { setMethod.invoke(target, newParams) }
        return true
    }

    private fun disableAudioOffloadIfSupported(playerObj: Any) {
        runCatching {
            val cls = playerObj.javaClass
            val getTsp = cls.methods.firstOrNull { it.name == "getTrackSelectionParameters" && it.parameterTypes.isEmpty() } ?: return
            val setTsp = cls.methods.firstOrNull { it.name == "setTrackSelectionParameters" && it.parameterTypes.size == 1 } ?: return
            val currentTsp = getTsp.invoke(playerObj) ?: return
            val buildUpon = currentTsp.javaClass.methods.firstOrNull { it.name == "buildUpon" && it.parameterTypes.isEmpty() } ?: return
            val builder = buildUpon.invoke(currentTsp) ?: return
            val setOffload = builder.javaClass.methods.firstOrNull {
                it.name == "setAudioOffloadPreferences" && it.parameterTypes.size == 1
            } ?: return
            val offloadPrefClass = setOffload.parameterTypes[0]
            val defaultField = offloadPrefClass.fields.firstOrNull { it.name == "DEFAULT" } ?: return
            val defaultOffload = defaultField.get(null) ?: return
            setOffload.invoke(builder, defaultOffload)
            val buildMethod = builder.javaClass.methods.firstOrNull { it.name == "build" && it.parameterTypes.isEmpty() } ?: return
            val updatedTsp = buildMethod.invoke(builder) ?: return
            setTsp.invoke(playerObj, updatedTsp)
        }
    }

    private fun findWebViewInside(wrapper: Any): WebView? {
        var c: Class<*>? = wrapper.javaClass
        while (c != null && c != Any::class.java) {
            runCatching {
                for (f in c.declaredFields) {
                    if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                    f.isAccessible = true
                    val v = f.get(wrapper)
                    if (v is WebView) return v
                }
            }
            c = c.superclass
        }
        return null
    }

    private fun applyPitchToWebView(webView: WebView, speed: Float, pitch: Float) {
        val usePitch = abs(pitch - 1.0f) >= 0.01f
        val effectiveRate = (if (usePitch) speed * pitch else speed).coerceIn(0.25f, 4.0f)
        val preserveFlag = if (usePitch) "false" else "true"
        val js = """
            (function(){
              var els = document.querySelectorAll('video,audio');
              for (var i = 0; i < els.length; i++) {
                try {
                  els[i].preservesPitch = $preserveFlag;
                  els[i].mozPreservesPitch = $preserveFlag;
                  els[i].webkitPreservesPitch = $preserveFlag;
                  els[i].playbackRate = $effectiveRate;
                } catch(e){}
              }
            })();
        """.trimIndent()
        runCatching { webView.evaluateJavascript(js, null) }
    }
}

/**
 * Compact Live Audio Lab Controls (Pitch Shifter + Skip Silence + Slowed/Nightcore Presets)
 * embedded directly inside the NowPlaying Speed Bottom Sheet!
 */
@Composable
fun AudioLabQuickControlsSection(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val lab by SonifyAudioLabStore.prefs.collectAsState()
    val lg = LocalLiquidGlass.current
    LaunchedEffect(Unit) { SonifyAudioLabStore.ensureLoaded(context) }

    HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 12.dp))

    Text(
        str.t("מצבי שמע מהירים (Slowed / Nightcore / Pitch)", "Quick Audio Modes (Slowed / Nightcore / Pitch)"),
        color = SpotifyGreen,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.ExtraBold
    )
    Spacer(Modifier.height(8.dp))

    LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        items(AudioLabVibePreset.entries) { preset ->
            val sel = kotlin.math.abs(state.settings.playbackSpeed - preset.speed) < 0.03f &&
                kotlin.math.abs(lab.pitchSemitones - preset.pitchSemitones) < 0.25f
            FilterChip(
                selected = sel,
                onClick = {
                    val updated = SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = preset.pitchSemitones) }
                    vm.updateSettings(state.settings.copy(playbackSpeed = preset.speed))
                    SonifyPitchEngine.applyLivePitch(vm.audioEngine, preset.speed, updated.pitchMultiplier, state.isUsingWebEngine)
                    vm.notifyStatus(str.t("מצב שמע: ${preset.labelHe}", "Audio Vibe: ${preset.labelEn}"))
                },
                label = { Text(preset.label(isEn), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
            )
        }
    }

    Spacer(Modifier.height(10.dp))

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(str.t("שינוי גובה צליל (Pitch / סולם):", "Pitch Shift (Semitones):"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(lab.pitchLabel, color = SpotifyGreen, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
            if (kotlin.math.abs(lab.pitchSemitones) >= 0.1f) {
                Text(
                    str.t("אפס", "Reset"),
                    color = SpotifySubtle,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(SpotifyCard)
                        .clickable {
                            val updated = SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = 0f) }
                            SonifyPitchEngine.applyLivePitch(vm.audioEngine, state.settings.playbackSpeed, updated.pitchMultiplier, state.isUsingWebEngine)
                        }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
    Slider(
        value = lab.pitchSemitones,
        onValueChange = { v ->
            val snapped = (round(v * 2f) / 2f).coerceIn(-6f, 6f)
            val updated = SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = snapped) }
            SonifyPitchEngine.applyLivePitch(vm.audioEngine, state.settings.playbackSpeed, updated.pitchMultiplier, state.isUsingWebEngine)
        },
        onValueChangeFinished = {
            val cur = SonifyAudioLabStore.current()
            SonifyPitchEngine.applyLivePitch(vm.audioEngine, state.settings.playbackSpeed, cur.pitchMultiplier, state.isUsingWebEngine)
        },
        valueRange = -6f..6f,
        colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp, tintStrength = 0.14f)
                else Modifier.clip(RoundedCornerShape(10.dp)).background(SpotifyCard)
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(str.t("דילוג אוטומטי על שקט (Skip Silence)", "Auto Skip Silence"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
            Text(str.t("מדלג על הפסקות שקטות בפודקאסטים, ספרי שמע ושירים", "Skips dead air in podcasts, audiobooks & tracks"), color = SpotifySubtle, fontSize = 11.sp)
        }
        Switch(
            checked = lab.skipSilenceEnabled,
            onCheckedChange = { v ->
                SonifyAudioLabStore.update(context) { it.copy(skipSilenceEnabled = v) }
                vm.audioEngine.applyAudioLabNow()
            },
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}

/**
 * Settings Card: Audio Lab (Pitch, Skip Silence, Smooth Pause Fade) & Smart Playback Automation
 * (Double-Tap Cover Seek, Background/Screen-Off Shake-to-Skip, Bluetooth Auto-Resume, SponsorBlock, Podcast Intro Skip).
 */
@Composable
fun AudioLabAndAutomationSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val lab by SonifyAudioLabStore.prefs.collectAsState()
    val liveShakeG by BackgroundShakeDetector.livePeakLinearG.collectAsState()
    val lg = LocalLiquidGlass.current
    LaunchedEffect(Unit) { SonifyAudioLabStore.ensureLoaded(context) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(34.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = SpotifyGreen, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("מעבדת ניגון, Pitch ואוטומציות חכמות", "Audio Lab, Pitch & Smart Playback Automation"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        str.t("דילוג שקט • Pitch/Nightcore • ניעור גם במסך כבוי • Bluetooth", "Skip Silence • Pitch/Nightcore • Screen-Off Shake • Bluetooth"),
                        color = SpotifySubtle,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Vibe Presets + Pitch Slider
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(AudioLabVibePreset.entries) { preset ->
                    val sel = kotlin.math.abs(state.settings.playbackSpeed - preset.speed) < 0.03f &&
                        kotlin.math.abs(lab.pitchSemitones - preset.pitchSemitones) < 0.25f
                    FilterChip(
                        selected = sel,
                        onClick = {
                            val updated = SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = preset.pitchSemitones) }
                            vm.updateSettings(state.settings.copy(playbackSpeed = preset.speed))
                            SonifyPitchEngine.applyLivePitch(vm.audioEngine, preset.speed, updated.pitchMultiplier, state.isUsingWebEngine)
                            vm.notifyStatus(str.t("פרופיל שמע: ${preset.labelHe}", "Audio mode: ${preset.labelEn}"))
                        },
                        label = { Text(preset.label(isEn), fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(str.t("גובה צליל (Pitch / סולם):", "Pitch Shifter (Semitones):"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(lab.pitchLabel, color = SpotifyGreen, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold)
            }
            Slider(
                value = lab.pitchSemitones,
                onValueChange = { v ->
                    val snapped = (round(v * 2f) / 2f).coerceIn(-6f, 6f)
                    val updated = SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = snapped) }
                    SonifyPitchEngine.applyLivePitch(vm.audioEngine, state.settings.playbackSpeed, updated.pitchMultiplier, state.isUsingWebEngine)
                },
                onValueChangeFinished = {
                    val cur = SonifyAudioLabStore.current()
                    SonifyPitchEngine.applyLivePitch(vm.audioEngine, state.settings.playbackSpeed, cur.pitchMultiplier, state.isUsingWebEngine)
                },
                valueRange = -6f..6f,
                colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
            )

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp, tintStrength = 0.14f) else Modifier),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    AudioLabSwitchRow(
                        title = str.t("דילוג אוטומטי על שקט (Skip Silence)", "Auto Skip Silence"),
                        subtitle = str.t("חותך הפסקות שקטות בפודקאסטים, ספרי שמע ושירים", "Skips quiet pauses in podcasts, audiobooks & tracks"),
                        checked = lab.skipSilenceEnabled
                    ) { v ->
                        SonifyAudioLabStore.update(context) { it.copy(skipSilenceEnabled = v) }
                        vm.audioEngine.applyAudioLabNow()
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    AudioLabSwitchRow(
                        title = str.t("עמעום רך בעצירה ובהמשך ניגון (Micro-Fade)", "Smooth Pause / Resume Micro-Fade"),
                        subtitle = str.t("מונע קליק חד באוזניות בעת לחיצה על Pause / Play", "Prevents sharp audio pop when pausing or resuming"),
                        checked = lab.smoothPauseFadeEnabled
                    ) { v -> SonifyAudioLabStore.update(context) { it.copy(smoothPauseFadeEnabled = v) } }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    AudioLabSwitchRow(
                        title = str.t("המשך ניגון אוטומטי בחיבור אוזניות / Bluetooth", "Auto-Resume on Bluetooth / Headset Connect"),
                        subtitle = str.t("מחדש את השיר אוטומטית כשמתחברות אוזניות או דיבורית רכב", "Automatically resumes playback when headphones or car audio connect"),
                        checked = lab.autoResumeOnBluetoothConnect
                    ) { v -> SonifyAudioLabStore.update(context) { it.copy(autoResumeOnBluetoothConnect = v) } }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    AudioLabSwitchRow(
                        title = str.t("השהה אוטומטית בניתוק אוזניות לרמקול", "Auto-Pause When Switching to Speaker"),
                        subtitle = str.t("עוצר את ההשמעה מיד כשהאוזניות מתנתקות כדי למנוע השמעה פתאומית ברמקול", "Pauses automatically when disconnecting headphones so audio doesn't blast on speaker"),
                        checked = lab.pauseOnHeadsetDisconnectToSpeaker
                    ) { v ->
                        SonifyAudioLabStore.update(context) { it.copy(pauseOnHeadsetDisconnectToSpeaker = v) }
                        vm.audioEngine.applyAudioLabNow()
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    AudioLabSwitchRow(
                        title = str.t("לחיצה כפולה בצדדי העטיפה לדילוג מהיר", "Double-Tap Cover Edges to Seek"),
                        subtitle = str.t("לחיצה כפולה משמאל/ימין על תמונת השיר מדלגת ±${lab.customSeekJumpSec} שניות", "Double-tap left/right on song artwork to skip ±${lab.customSeekJumpSec}s"),
                        checked = lab.doubleTapCoverSeekEnabled
                    ) { v -> SonifyAudioLabStore.update(context) { it.copy(doubleTapCoverSeekEnabled = v) } }

                    if (lab.doubleTapCoverSeekEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(str.t("קפיצה:", "Step:"), color = SpotifySubtle, fontSize = 11.5.sp)
                            listOf(5, 10, 15, 30).forEach { sec ->
                                val sel = lab.customSeekJumpSec == sec
                                Box(
                                    modifier = Modifier
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                            else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyDarkSurface)
                                        )
                                        .clickable { SonifyAudioLabStore.update(context) { it.copy(customSeekJumpSec = sec) } }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("${sec}s", color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    AudioLabSwitchRow(
                        title = str.t("ניעור הטלפון למעבר לשיר הבא (פועל גם במסך כבוי)", "Shake Phone to Skip Track (Works Screen-Off)"),
                        subtitle = str.t("פועל ברקע וגם כשהמסך כבוי בזמן שמוזיקה מתנגנת — נכבה אוטומטית בעצירה לחיסכון בסוללה", "Active in background & when screen is OFF during playback — auto-sleeps on pause"),
                        checked = lab.shakeToSkipEnabled
                    ) { v -> SonifyAudioLabStore.update(context) { it.copy(shakeToSkipEnabled = v) } }

                    if (lab.shakeToSkipEnabled) {
                        Spacer(Modifier.height(4.dp))
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(ShakeSensitivity.entries) { sens ->
                                val sel = lab.shakeSensitivity == sens
                                Box(
                                    modifier = Modifier
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                            else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyDarkSurface)
                                        )
                                        .clickable { SonifyAudioLabStore.update(context) { it.copy(shakeSensitivity = sens) } }
                                        .padding(horizontal = 11.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = sens.shortLabel(isEn),
                                        color = if (sel) (if (lg.isActive) Color.White else lgOnAccent()) else SpotifyWhite,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = lab.shakeSensitivity.desc(isEn),
                            color = SpotifyGreen,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (state.isPlaying) {
                            val thresh = lab.shakeSensitivity.linearThresholdG
                            val progress = (liveShakeG / thresh).coerceIn(0f, 1f)
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(50)),
                                    color = if (progress >= 0.95f) Color(0xFFFFD54F) else SpotifyGreen,
                                    trackColor = SpotifyDarkSurface
                                )
                                Text(
                                    text = "${String.format(Locale.US, "%.1f", liveShakeG)} / ${String.format(Locale.US, "%.2f", thresh)}g",
                                    color = SpotifySubtle,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        } else {
                            Spacer(Modifier.height(6.dp))
                        }
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    AudioLabSwitchRow(
                        title = str.t("עצירה אוטומטית בהפיכת המסך כלפי מטה (Flip-to-Pause)", "Flip Screen Down to Pause (Flip-to-Pause)"),
                        subtitle = str.t("הנחת הטלפון עם המסך כלפי מטה עוצרת את הניגון מיד • פעיל רק בזמן השמעה ונכבה אוטומטית בעצירה", "Placing the phone face-down pauses playback immediately • active only while playing"),
                        checked = lab.flipToPauseEnabled
                    ) { v -> SonifyAudioLabStore.update(context) { it.copy(flipToPauseEnabled = v) } }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    AudioLabSwitchRow(
                        title = str.t("דלג אוטומטית על פתיח לא-מוזיקלי (SponsorBlock)", "Auto-Skip Non-Music Intros (SponsorBlock)"),
                        subtitle = str.t("מדלג אוטומטית על דיבורים ופתיחים קולנועיים לפני תחילת השיר ביוטיוב", "Automatically jumps past verified talking intros on YouTube music videos"),
                        checked = lab.sponsorBlockAutoSkipEnabled
                    ) { v -> SonifyAudioLabStore.update(context) { it.copy(sponsorBlockAutoSkipEnabled = v) } }
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                str.t("דילוג אוטומטי על פתיח פודקאסטים (בשניות):", "Auto-Skip Podcast Intros (seconds):"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(0, 10, 15, 30, 45)) { sec ->
                    FilterChip(
                        selected = lab.podcastAutoSkipIntroSec == sec,
                        onClick = { SonifyAudioLabStore.update(context) { it.copy(podcastAutoSkipIntroSec = sec) } },
                        label = { Text(if (sec == 0) str.t("כבוי", "Off") else "+${sec}s", fontSize = 12.sp) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioLabSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = SpotifySubtle, fontSize = 11.sp, lineHeight = 14.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
