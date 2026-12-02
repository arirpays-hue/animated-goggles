@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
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
import kotlin.math.pow
import kotlin.math.sqrt

enum class ShakeSensitivity(val code: String, val thresholdG: Float, val labelHe: String, val labelEn: String) {
    LOW("LOW", 2.95f, "חזק (מניעת לחיצות שווא)", "Firm"),
    MEDIUM("MEDIUM", 2.35f, "בינוני (מומלץ)", "Medium"),
    HIGH("HIGH", 1.85f, "רגיש (קל)", "Light");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe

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
 * - Hardware Accelerometer Shake-to-Skip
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
                pitchSemitones = ((it.pitchSemitones * 2f).toInt() / 2f).coerceIn(-6f, 6f),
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
 * Battery-safe Hardware Accelerometer Shake-to-Skip listener:
 * - Only registers SensorManager while `enabled == true` and Composable is mounted.
 * - Enforces a strict 1,800ms cooldown so a single shake skips exactly 1 track.
 */
@Composable
fun ShakeToSkipEffect(
    enabled: Boolean,
    sensitivity: ShakeSensitivity,
    onShakeDetected: () -> Unit
) {
    val context = LocalContext.current
    val latestOnShake by rememberUpdatedState(onShakeDetected)
    val latestThreshold by rememberUpdatedState(sensitivity.thresholdG)

    DisposableEffect(enabled, context) {
        if (!enabled) {
            return@DisposableEffect onDispose {}
        }
        val sm = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || accel == null) {
            return@DisposableEffect onDispose {}
        }
        var lastTriggerMs = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val vals = event?.values ?: return
                if (vals.size < 3) return
                val gx = vals[0] / SensorManager.GRAVITY_EARTH
                val gy = vals[1] / SensorManager.GRAVITY_EARTH
                val gz = vals[2] / SensorManager.GRAVITY_EARTH
                val gForce = sqrt((gx * gx + gy * gy + gz * gz).toDouble()).toFloat()
                if (gForce >= latestThreshold) {
                    val now = System.currentTimeMillis()
                    if (now - lastTriggerMs >= 1_800L) {
                        lastTriggerMs = now
                        latestOnShake()
                    }
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        runCatching {
            sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose {
            runCatching { sm.unregisterListener(listener) }
        }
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
                    SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = preset.pitchSemitones) }
                    vm.updateSettings(state.settings.copy(playbackSpeed = preset.speed))
                    vm.audioEngine.applyAudioLabNow()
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
                            SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = 0f) }
                            vm.audioEngine.applyAudioLabNow()
                        }
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
    Slider(
        value = lab.pitchSemitones,
        onValueChange = { v ->
            val snapped = ((v * 2f).toInt() / 2f).coerceIn(-6f, 6f)
            SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = snapped) }
            vm.audioEngine.applyAudioLabNow()
        },
        valueRange = -6f..6f,
        colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SpotifyCard)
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
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
        )
    }
}

/**
 * Settings Card: Audio Lab (Pitch, Skip Silence, Smooth Pause Fade) & Smart Playback Automation
 * (Double-Tap Cover Seek, Shake-to-Skip, Bluetooth Auto-Resume, SponsorBlock Non-Music Skip, Podcast Intro Skip).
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
    LaunchedEffect(Unit) { SonifyAudioLabStore.ensureLoaded(context) }

    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(34.dp).clip(CircleShape).background(SpotifyGreen.copy(alpha = 0.16f)),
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
                        str.t("דילוג שקט • Pitch/Nightcore • ניעור לדילוג • Bluetooth • SponsorBlock", "Skip Silence • Pitch/Nightcore • Shake-to-Skip • Bluetooth • SponsorBlock"),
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
                            SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = preset.pitchSemitones) }
                            vm.updateSettings(state.settings.copy(playbackSpeed = preset.speed))
                            vm.audioEngine.applyAudioLabNow()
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
                    val snapped = ((v * 2f).toInt() / 2f).coerceIn(-6f, 6f)
                    SonifyAudioLabStore.update(context) { it.copy(pitchSemitones = snapped) }
                    vm.audioEngine.applyAudioLabNow()
                },
                valueRange = -6f..6f,
                colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
            )

            Card(
                colors = CardDefaults.cardColors(containerColor = SpotifyCard),
                shape = RoundedCornerShape(12.dp)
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
                                        .clip(RoundedCornerShape(50))
                                        .background(if (sel) SpotifyGreen else SpotifyDarkSurface)
                                        .clickable { SonifyAudioLabStore.update(context) { it.copy(customSeekJumpSec = sec) } }
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("${sec}s", color = if (sel) Color.Black else SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    AudioLabSwitchRow(
                        title = str.t("ניעור הטלפון למעבר לשיר הבא (Shake-to-Skip)", "Shake Phone to Skip Track"),
                        subtitle = str.t("שימושי באימון או הליכה בלי להסתכל במסך (עם הגנת המתנה 1.8s)", "Great for workouts/walking hands-free (1.8s anti-accidental cooldown)"),
                        checked = lab.shakeToSkipEnabled
                    ) { v -> SonifyAudioLabStore.update(context) { it.copy(shakeToSkipEnabled = v) } }

                    if (lab.shakeToSkipEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(str.t("רגישות:", "Sensitivity:"), color = SpotifySubtle, fontSize = 11.5.sp)
                            ShakeSensitivity.entries.forEach { sens ->
                                val sel = lab.shakeSensitivity == sens
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (sel) SpotifyGreen else SpotifyDarkSurface)
                                        .clickable { SonifyAudioLabStore.update(context) { it.copy(shakeSensitivity = sens) } }
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(sens.label(isEn).substringBefore(" "), color = if (sel) Color.Black else SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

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
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
        )
    }
}
