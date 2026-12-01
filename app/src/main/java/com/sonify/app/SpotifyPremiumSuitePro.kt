@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Image
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

// =====================================================================
// FEATURE 1: A-B LOOP & SONG PRACTICE STUDIO
// =====================================================================
data class AbLoopState(
    val trackId: String = "",
    val pointAMs: Long? = null,
    val pointBMs: Long? = null,
    val enabled: Boolean = false
) {
    val isReady: Boolean
        get() = enabled && pointAMs != null && pointBMs != null && pointBMs > pointAMs + 800L
}

object AbLoopManager {
    private val _state = MutableStateFlow(AbLoopState())
    val state: StateFlow<AbLoopState> = _state.asStateFlow()

    @Volatile private var lastLoopJumpMs = 0L

    fun setPointA(trackId: String, posMs: Long) {
        val cur = _state.value
        val sameTrack = cur.trackId == trackId
        val existingB = if (sameTrack) cur.pointBMs else null
        val validB = existingB?.takeIf { it > posMs + 1_000L }
        _state.value = AbLoopState(
            trackId = trackId,
            pointAMs = posMs.coerceAtLeast(0L),
            pointBMs = validB,
            enabled = validB != null
        )
    }

    fun setPointB(trackId: String, posMs: Long) {
        val cur = _state.value
        val startA = if (cur.trackId == trackId && cur.pointAMs != null && cur.pointAMs < posMs - 1_000L) {
            cur.pointAMs
        } else {
            (posMs - 10_000L).coerceAtLeast(0L)
        }
        _state.value = AbLoopState(
            trackId = trackId,
            pointAMs = startA,
            pointBMs = posMs.coerceAtLeast(startA + 1_500L),
            enabled = true
        )
    }

    fun toggleEnabled() {
        val cur = _state.value
        if (cur.pointAMs != null && cur.pointBMs != null && cur.pointBMs > cur.pointAMs + 800L) {
            _state.value = cur.copy(enabled = !cur.enabled)
        }
    }

    fun clear() {
        _state.value = AbLoopState()
    }

    fun clearIfTrackChanged(currentTrackId: String?) {
        val cur = _state.value
        if (cur.trackId.isNotBlank() && cur.trackId != currentTrackId) {
            _state.value = AbLoopState()
        }
    }

    /**
     * Called inside AppViewModel's progress ticker. Returns the target loop-start ms if a loop jump should trigger.
     */
    fun checkShouldLoopBack(trackId: String, positionMs: Long, nowMs: Long): Long? {
        val cur = _state.value
        if (!cur.isReady || cur.trackId != trackId) return null
        val a = cur.pointAMs ?: return null
        val b = cur.pointBMs ?: return null
        if (positionMs >= b && (nowMs - lastLoopJumpMs) > 650L) {
            lastLoopJumpMs = nowMs
            return a
        }
        return null
    }
}

@Composable
fun AbLoopStudioSheet(
    track: Track,
    positionMs: Long,
    durationMs: Long,
    playbackSpeed: Float,
    str: AppStrings,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val loop by AbLoopManager.state.collectAsState()
    val activeForTrack = loop.trackId == track.id
    val pointA = if (activeForTrack) loop.pointAMs else null
    val pointB = if (activeForTrack) loop.pointBMs else null
    val isLooping = activeForTrack && loop.isReady

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.RepeatOn, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(str.t("סטודיו לופ A-B ותרגול שיר", "A-B Loop & Practice Studio"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
                if (activeForTrack && (pointA != null || pointB != null)) {
                    TextButton(onClick = { AbLoopManager.clear() }) {
                        Text(str.t("נקה", "Clear"), color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                    }
                }
            }
            Text(
                "${track.title} • ${fmtSuiteTime(positionMs)} / ${fmtSuiteTime(durationMs.coerceAtLeast(track.durationMs))}",
                color = SpotifySubtle,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(14.dp))

            // Visual A-B Range Card
            Card(colors = CardDefaults.cardColors(containerColor = SpotifyCard), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(str.t("נקודת התחלה (A)", "Start Point (A)"), color = SpotifySubtle, fontSize = 11.sp)
                            Text(pointA?.let { fmtSuiteTime(it) } ?: "--:--", color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(str.t("נקודת סיום (B)", "End Point (B)"), color = SpotifySubtle, fontSize = 11.sp)
                            Text(pointB?.let { fmtSuiteTime(it) } ?: "--:--", color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                AbLoopManager.setPointA(track.id, positionMs)
                                vm.notifyStatus(str.t("נקודה A נקבעה ב-${fmtSuiteTime(positionMs)}", "Point A set at ${fmtSuiteTime(positionMs)}"))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyDarkSurface, contentColor = SpotifyWhite),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) { Text(str.t("קבע A עכשיו", "Set A Now"), fontWeight = FontWeight.Bold, fontSize = 12.5.sp) }

                        Button(
                            onClick = {
                                AbLoopManager.setPointB(track.id, positionMs)
                                vm.notifyStatus(str.t("לופ A-B הופעל!", "A-B Loop Active!"))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) { Text(str.t("קבע B והפעל", "Set B & Loop"), fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp) }
                    }

                    if (pointA != null && pointB != null) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { vm.seekTo(pointA) },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) { Text(str.t("קפוץ ל-A", "Jump to A"), color = SpotifyWhite, fontSize = 12.sp) }

                            OutlinedButton(
                                onClick = { AbLoopManager.toggleEnabled() },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, if (isLooping) SpotifyGreen else SpotifySubtle),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    if (isLooping) str.t("השהה לופ", "Pause Loop") else str.t("הפעל לופ", "Resume Loop"),
                                    color = if (isLooping) SpotifyGreen else SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(str.t("מהירות תרגול / חזרה:", "Practice Speed:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(0.5f, 0.75f, 0.85f, 1.0f, 1.15f, 1.25f, 1.5f)) { spd ->
                    FilterChip(
                        selected = playbackSpeed == spd,
                        onClick = { vm.updateSettings(vm.uiState.value.settings.copy(playbackSpeed = spd)) },
                        label = { Text("${spd}x", fontSize = 12.sp) }
                    )
                }
            }
        }
    }
}

// =====================================================================
// FEATURE 2: ZERO-INTERNET PROCEDURAL AMBIENT & SLEEP SOUNDSCAPES
// =====================================================================
enum class AmbientSoundscapeType(
    val labelHe: String,
    val labelEn: String,
    val descHe: String,
    val descEn: String,
    val icon: ImageVector
) {
    OFF("כבוי", "Off", "ללא צליל רקע", "No ambient layer", Icons.Rounded.VolumeOff),
    SOFT_RAIN("גשם רגוע", "Soft Rain", "טיפות גשם רכות לשינה וריכוז", "Gentle rain for focus & sleep", Icons.Rounded.WaterDrop),
    PINK_NOISE("רעש ורוד (פוקוס)", "Pink Noise (Focus)", "ממסך רעשי רקע בלימודים", "Balanced masking for study", Icons.Rounded.GraphicEq),
    DEEP_BROWN("רעש חום עמוק (שינה)", "Deep Brown Noise", "תדרים נמוכים מרגיעים לשינה", "Warm deep rumble for sleep", Icons.Rounded.NightsStay),
    OCEAN_WAVES("גלי ים איטיים", "Ocean Waves", "גלים מתנפצים בקצב נשימה רגוע", "Slow breathing surf waves", Icons.Rounded.Waves);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

data class AmbientSoundscapeState(
    val activeType: AmbientSoundscapeType = AmbientSoundscapeType.OFF,
    val volume: Float = 0.35f
)

/**
 * Pure real-time PCM procedural ambient sound generator using Android AudioTrack.
 * Works 100% OFFLINE with zero audio files required and mixes cleanly alongside music!
 */
object AmbientSoundscapeEngine {
    private val _state = MutableStateFlow(AmbientSoundscapeState())
    val state: StateFlow<AmbientSoundscapeState> = _state.asStateFlow()

    @Volatile private var workerThread: Thread? = null
    @Volatile private var running = false
    @Volatile private var currentVolume = 0.35f

    fun setVolume(vol: Float) {
        val clamped = vol.coerceIn(0.05f, 1.0f)
        currentVolume = clamped
        _state.value = _state.value.copy(volume = clamped)
    }

    fun selectSoundscape(type: AmbientSoundscapeType) {
        if (type == AmbientSoundscapeType.OFF) {
            stop()
            return
        }
        if (_state.value.activeType == type && running) return
        stop()
        _state.value = _state.value.copy(activeType = type)
        running = true
        workerThread = Thread({
            runSynthesizer(type)
        }, "SonifyAmbientSynth").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        runCatching { workerThread?.interrupt() }
        workerThread = null
        _state.value = _state.value.copy(activeType = AmbientSoundscapeType.OFF)
    }

    private fun runSynthesizer(type: AmbientSoundscapeType) {
        val sampleRate = 22050
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: run {
            running = false
            return
        }

        val buf = ShortArray(2048)
        val rng = Random(System.nanoTime())
        // Pink noise Voss-McCartney state + brown integrator
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        var brown = 0.0
        var lpState = 0.0
        var phase = 0.0

        try {
            track.play()
            while (running && !Thread.currentThread().isInterrupted) {
                val gain = currentVolume * 0.42
                for (i in buf.indices) {
                    val white = rng.nextDouble() * 2.0 - 1.0
                    val sample = when (type) {
                        AmbientSoundscapeType.PINK_NOISE -> {
                            b0 = 0.99886 * b0 + white * 0.0555179
                            b1 = 0.99332 * b1 + white * 0.0750759
                            b2 = 0.96900 * b2 + white * 0.1538520
                            b3 = 0.86650 * b3 + white * 0.3104856
                            b4 = 0.55000 * b4 + white * 0.5329522
                            b5 = -0.7616 * b5 - white * 0.0168980
                            val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.14
                            b6 = white * 0.115926
                            pink
                        }
                        AmbientSoundscapeType.DEEP_BROWN -> {
                            brown = (brown + 0.028 * white) / 1.028
                            brown * 3.1
                        }
                        AmbientSoundscapeType.SOFT_RAIN -> {
                            b0 = 0.995 * b0 + white * 0.08
                            lpState = lpState * 0.72 + white * 0.28
                            val drop = if (rng.nextInt(1800) == 0) (rng.nextDouble() * 0.65) else 0.0
                            (b0 * 0.65 + lpState * 0.38 + drop)
                        }
                        AmbientSoundscapeType.OCEAN_WAVES -> {
                            phase += (2.0 * PI) / (sampleRate * 8.5)
                            val waveEnv = 0.35 + 0.65 * (0.5 + 0.5 * sin(phase))
                            brown = (brown + 0.04 * white) / 1.04
                            lpState = lpState * 0.86 + white * 0.14
                            (brown * 2.2 + lpState * 0.55) * waveEnv
                        }
                        AmbientSoundscapeType.OFF -> 0.0
                    }
                    val scaled = (sample * gain * 32767.0).toInt().coerceIn(-32000, 32000)
                    buf[i] = scaled.toShort()
                }
                track.write(buf, 0, buf.size)
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}

@Composable
fun AmbientSoundscapesSheet(
    str: AppStrings,
    onDismiss: () -> Unit
) {
    val isEn = str.isEn
    val ambient by AmbientSoundscapeEngine.state.collectAsState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Spa, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("צלילי רקע לשינה וריכוז (אופליין)", "Sleep & Focus Soundscapes (Offline)"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                str.t("מתנגן ישירות על המכשיר ללא אינטרנט — אפשר לשלב ברקע תוך כדי מוזיקה או לבד לשינה.", "Synthesized locally with zero internet — layer gently behind music or play standalone."),
                color = SpotifySubtle,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(12.dp))

            AmbientSoundscapeType.entries.forEach { item ->
                val sel = ambient.activeType == item
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) Color(0xFF1A3A2E) else SpotifyCard)
                        .clickable { AmbientSoundscapeEngine.selectSoundscape(item) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(item.icon, null, tint = if (sel) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.label(isEn), color = if (sel) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                        Text(item.desc(isEn), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                    if (sel && item != AmbientSoundscapeType.OFF) {
                        SpotifyPlayingBars(isPlaying = true, color = SpotifyGreen, size = 15.dp)
                    }
                }
            }

            if (ambient.activeType != AmbientSoundscapeType.OFF) {
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("עוצמת צליל הרקע", "Ambient Layer Volume"), color = SpotifySubtle, fontSize = 12.sp)
                    Text("${(ambient.volume * 100).toInt()}%", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(
                        value = ambient.volume,
                        onValueChange = { AmbientSoundscapeEngine.setVolume(it) },
                        valueRange = 0.05f..1.0f,
                        colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                    )
                }
            }
        }
    }
}

// =====================================================================
// FEATURE 3: LISTENING STREAK, GOALS & SHAREABLE RECEIPT CARD (RECEIPTIFY)
// =====================================================================
object ListeningStreakStore {
    private const val PREF_NAME = "sonify_listening_streak_v1"

    data class StreakStats(val streakDays: Int, val dailyGoalMinutes: Int)

    fun recordTodayAndRead(context: Context): StreakStats {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val lastDay = prefs.getString("last_day", "") ?: ""
        var streak = prefs.getInt("streak_days", 0)
        val goal = prefs.getInt("daily_goal_min", 30)

        if (lastDay != today) {
            val yesterday = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() - 86_400_000L))
            streak = if (lastDay == yesterday) (streak + 1) else 1
            prefs.edit().putString("last_day", today).putInt("streak_days", streak).apply()
        }
        return StreakStats(streak.coerceAtLeast(1), goal)
    }

    fun setDailyGoal(context: Context, minutes: Int) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putInt("daily_goal_min", minutes.coerceIn(10, 240)).apply()
    }
}

@Composable
fun ListeningStreakAndReceiptSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()
    var streakInfo by remember { mutableStateOf(ListeningStreakStore.recordTodayAndRead(context)) }
    var isSharingReceipt by remember { mutableStateOf(false) }
    var isSavingGallery by remember { mutableStateOf(false) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    val totalMin = (state.stats.totalListeningMs / 60_000L).toInt()
    val topTracks = remember(state.stats.trackPlayCounts, state.likedTracks, state.recentTracks) {
        val pool = (state.recentTracks + state.likedTracks).distinctBy { it.id }
        pool.sortedByDescending { state.stats.trackPlayCounts[it.id] ?: 0 }.take(8)
    }
    val topArtists = remember(state.stats.artistPlayCounts) {
        state.stats.artistPlayCounts.entries.sortedByDescending { it.value }.take(5)
    }

    LaunchedEffect(topTracks, totalMin, streakInfo.streakDays, isEn) {
        previewBitmap = renderReceiptBitmap(
            tracks = topTracks,
            counts = state.stats.trackPlayCounts,
            topArtists = topArtists.map { it.key to it.value },
            totalMin = totalMin,
            streakDays = streakInfo.streakDays,
            isEn = isEn
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.ReceiptLong, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("קבלת האזנות ורצף יומי (Receipt)", "Listening Receipt & Daily Streak"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }

            Spacer(Modifier.height(14.dp))

            // Streak & Goal Cards
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = SpotifyCard), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Icon(Icons.Rounded.LocalFireDepartment, null, tint = Color(0xFFFF8A3D), modifier = Modifier.size(24.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("${streakInfo.streakDays} ${str.t("ימים", "days")}", color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 20.sp)
                        Text(str.t("רצף האזנה פעיל", "Active Streak"), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                }
                Card(modifier = Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = SpotifyCard), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(14.dp)) {
                        Icon(Icons.Rounded.WorkspacePremium, null, tint = SpotifyGreen, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.height(6.dp))
                        Text("${totalMin} ${str.t("דק׳", "min")}", color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 20.sp)
                        Text(str.t("סה\"כ זמן האזנה", "Total Listening"), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(str.t("יעד האזנה יומי:", "Daily Listening Goal:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(listOf(15, 30, 45, 60, 90, 120)) { mins ->
                    FilterChip(
                        selected = streakInfo.dailyGoalMinutes == mins,
                        onClick = {
                            ListeningStreakStore.setDailyGoal(context, mins)
                            streakInfo = streakInfo.copy(dailyGoalMinutes = mins)
                        },
                        label = { Text("$mins ${str.t("דק׳", "m")}", fontSize = 11.5.sp) }
                    )
                }
            }

            if (topArtists.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text(str.t("תגי מעריץ מובילים:", "Top Fan Badges:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                topArtists.forEach { (artist, plays) ->
                    val tier = when {
                        plays >= 30 -> "💎 Diamond"
                        plays >= 15 -> "🥇 Gold"
                        plays >= 7 -> "🥈 Silver"
                        else -> "🥉 Rising Fan"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                            .clip(RoundedCornerShape(10.dp)).background(SpotifyCard)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(artist, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("$tier • $plays", color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Live Visual Receipt Preview
            previewBitmap?.let { bmp ->
                Spacer(Modifier.height(14.dp))
                Text(str.t("תצוגה מקדימה של קבלת ההאזנות:", "Receipt Preview:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFF4F1E8)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Receipt Preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(6.dp)
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        if (isSharingReceipt) return@Button
                        isSharingReceipt = true
                        scope.launch {
                            val bmp = previewBitmap ?: renderReceiptBitmap(
                                tracks = topTracks,
                                counts = state.stats.trackPlayCounts,
                                topArtists = topArtists.map { it.key to it.value },
                                totalMin = totalMin,
                                streakDays = streakInfo.streakDays,
                                isEn = isEn
                            )
                            val uri = if (bmp != null) saveReceiptToShareableUri(context, bmp) else null
                            isSharingReceipt = false
                            if (uri != null) {
                                val launched = runCatching {
                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_TEXT, "Sonify Listening Receipt • $totalMin min • ${streakInfo.streakDays}d streak")
                                        clipData = ClipData.newRawUri("Sonify Receipt", uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(shareIntent, str.t("שתף קבלת האזנות", "Share Receipt")))
                                    true
                                }.getOrDefault(false)
                                if (!launched) {
                                    shareReceiptTextFallback(context, topTracks, state.stats.trackPlayCounts, totalMin, streakInfo.streakDays, str)
                                }
                            } else {
                                shareReceiptTextFallback(context, topTracks, state.stats.trackPlayCounts, totalMin, streakInfo.streakDays, str)
                            }
                        }
                    },
                    enabled = !isSharingReceipt,
                    colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1.2f).height(46.dp)
                ) {
                    if (isSharingReceipt) {
                        CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(Icons.Rounded.Share, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("שתף תמונה (PNG)", "Share PNG"), fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                    }
                }

                OutlinedButton(
                    onClick = {
                        if (isSavingGallery) return@OutlinedButton
                        isSavingGallery = true
                        scope.launch {
                            val bmp = previewBitmap ?: renderReceiptBitmap(
                                tracks = topTracks,
                                counts = state.stats.trackPlayCounts,
                                topArtists = topArtists.map { it.key to it.value },
                                totalMin = totalMin,
                                streakDays = streakInfo.streakDays,
                                isEn = isEn
                            )
                            val uri = if (bmp != null) saveReceiptToShareableUri(context, bmp) else null
                            isSavingGallery = false
                            vm.notifyStatus(
                                if (uri != null) str.t("תמונת הקבלה נשמרה בגלריה (Pictures/Sonify)!", "Receipt saved to Gallery (Pictures/Sonify)!")
                                else str.t("לא ניתן לשמור תמונה כרגע", "Could not save receipt image")
                            )
                        }
                    },
                    enabled = !isSavingGallery,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                    modifier = Modifier.weight(0.85f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.Download, null, tint = SpotifyGreen, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("שמור בגלריה", "Save"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                }
            }
        }
    }
}

private fun shareReceiptTextFallback(
    context: Context,
    tracks: List<Track>,
    counts: Map<String, Int>,
    totalMin: Int,
    streakDays: Int,
    str: AppStrings
) {
    val lines = buildString {
        appendLine("🧾 SONIFY RECEIPT")
        appendLine("──────────────────")
        tracks.take(8).forEachIndexed { idx, t ->
            appendLine("${idx + 1}. ${t.title} - ${t.artist} (${(counts[t.id] ?: 1).coerceAtLeast(1)}x)")
        }
        appendLine("──────────────────")
        appendLine("Total: $totalMin min • Streak: $streakDays days")
    }
    runCatching {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, lines)
        }
        context.startActivity(Intent.createChooser(intent, str.t("שתף קבלת האזנות", "Share Receipt")))
    }
}

/**
 * Saves the Receipt PNG directly into MediaStore (`Pictures/Sonify`) so sharing works on ALL Android 10–16
 * devices with ZERO FileProvider XML configuration and ZERO storage permissions!
 */
private suspend fun saveReceiptToShareableUri(context: Context, bitmap: Bitmap): Uri? = withContext(Dispatchers.IO) {
    val filename = "Sonify_Receipt_${System.currentTimeMillis()}.png"

    // Tier 1: MediaStore.Images.Media (Universal Android 10+ shareable content:// URI, no FileProvider needed!)
    val mediaStoreUri = runCatching {
        val resolver = context.applicationContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Sonify")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
        resolver.openOutputStream(uri)?.use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 96, out)) {
                resolver.delete(uri, null, null)
                return@runCatching null
            }
        } ?: run {
            resolver.delete(uri, null, null)
            return@runCatching null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val doneVals = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, doneVals, null, null)
        }
        uri
    }.getOrNull()

    if (mediaStoreUri != null) return@withContext mediaStoreUri

    // Tier 2: FileProvider fallback if declared under common authorities
    val cacheFile = runCatching {
        val f = File(context.cacheDir, "sonify_receipt.png")
        FileOutputStream(f).use { bitmap.compress(Bitmap.CompressFormat.PNG, 96, it) }
        f
    }.getOrNull() ?: return@withContext null

    for (auth in listOf("${context.packageName}.fileprovider", "${context.packageName}.provider")) {
        val fpUri = runCatching { FileProvider.getUriForFile(context, auth, cacheFile) }.getOrNull()
        if (fpUri != null) return@withContext fpUri
    }
    null
}

private suspend fun renderReceiptBitmap(
    tracks: List<Track>,
    counts: Map<String, Int>,
    topArtists: List<Pair<String, Int>>,
    totalMin: Int,
    streakDays: Int,
    isEn: Boolean
): Bitmap? = withContext(Dispatchers.Default) {
    runCatching {
        val w = 860
        val h = 1180
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(AndroidColor.rgb(245, 242, 233))

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(18, 18, 20)
            textSize = 56f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(82, 82, 88)
            textSize = 24f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val rowLeft = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(22, 22, 26)
            textSize = 26f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val artPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(92, 92, 100)
            textSize = 21f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        val rowRight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(22, 22, 26)
            textSize = 25f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(130, 130, 138)
            strokeWidth = 2.5f
        }
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.rgb(29, 185, 84)
        }

        // Top green ribbon accent
        c.drawRect(0f, 0f, w.toFloat(), 14f, accentPaint)
        c.drawText("SONIFY RECEIPT", w / 2f, 96f, titlePaint)
        val dateStr = SimpleDateFormat("MMM dd, yyyy", Locale.US).format(Date()).uppercase()
        c.drawText("ORDER #2026  •  $dateStr", w / 2f, 138f, subPaint)
        c.drawLine(54f, 172f, w - 54f, 172f, dashPaint)

        var y = 224f
        if (tracks.isNotEmpty()) {
            tracks.take(8).forEachIndexed { idx, t ->
                val plays = (counts[t.id] ?: 1).coerceAtLeast(1)
                c.drawText("${idx + 1}. ${t.title.take(30)}", 56f, y, rowLeft)
                c.drawText("${plays}x", w - 56f, y, rowRight)
                y += 30f
                c.drawText("    ${t.artist.take(36)}", 56f, y, artPaint)
                y += 54f
            }
        } else {
            topArtists.take(8).forEachIndexed { idx, (art, plays) ->
                c.drawText("${idx + 1}. ${art.take(30)}", 56f, y, rowLeft)
                c.drawText("${plays}x", w - 56f, y, rowRight)
                y += 66f
            }
        }

        val summaryY = maxOf(y + 12f, 900f)
        c.drawLine(54f, summaryY, w - 54f, summaryY, dashPaint)
        c.drawText(if (isEn) "TOTAL MINUTES:" else "TOTAL LISTENING:", 56f, summaryY + 54f, rowLeft)
        c.drawText("$totalMin MIN", w - 56f, summaryY + 54f, rowRight)
        c.drawText("DAILY STREAK:", 56f, summaryY + 98f, rowLeft)
        c.drawText("$streakDays DAYS", w - 56f, summaryY + 98f, rowRight)

        // Decorative crisp receipt barcode at bottom
        val barTop = summaryY + 132f
        val barBot = barTop + 56f
        val rng = Random(totalMin * 31 + streakDays)
        var bx = 180f
        val barPaint = Paint().apply { color = AndroidColor.rgb(24, 24, 28) }
        while (bx < w - 180f) {
            val bw = if (rng.nextBoolean()) 6f else 3f
            if (rng.nextInt(10) > 2) c.drawRect(bx, barTop, bx + bw, barBot, barPaint)
            bx += bw + 4f
        }
        c.drawText("THANK YOU FOR LISTENING ON SONIFY!", w / 2f, h - 42f, subPaint)

        bmp
    }.getOrNull()
}

// =====================================================================
// FEATURE 4: PLAYLIST DUPLICATE CLEANER & SMART PERMANENT SORTER
// =====================================================================
@Composable
fun PlaylistSmartToolsSheet(
    playlist: Playlist,
    str: AppStrings,
    onApplyUpdatedTracks: (List<Track>, String) -> Unit,
    onDismiss: () -> Unit
) {
    val dupCount = remember(playlist.tracks) {
        playlist.tracks.size - playlist.tracks.distinctBy { it.id }.size
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SpotifyDarkSurface,
        contentColor = SpotifyWhite
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoFixHigh, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text(str.t("כלי ארגון חכמים לפלייליסט", "Smart Playlist Organizer"), fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text("${playlist.name} • ${playlist.tracks.size} ${str.songs}", color = SpotifySubtle, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))

            PlaylistToolActionRow(
                icon = Icons.Rounded.FilterNone,
                title = str.t("נקה שירים כפולים ($dupCount נמצאו)", "Remove Duplicates ($dupCount found)"),
                subtitle = str.t("משאיר עותק אחד נקי מכל שיר בפלייליסט", "Keeps one clean copy of every track")
            ) {
                val cleaned = playlist.tracks.distinctBy { it.id }
                onApplyUpdatedTracks(cleaned, str.t("הוסרו $dupCount כפילויות", "Removed $dupCount duplicates"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.Person,
                title = str.t("פזר אמנים (ללא 2 שירים ברצף מאותו אמן)", "Spread Artists Evenly"),
                subtitle = str.t("מסדר את הפלייליסט כך שאותו אמן לא חוזר פעמיים ברצף", "Avoids back-to-back songs by the same artist")
            ) {
                val grouped = playlist.tracks.groupBy { it.artist.lowercase().trim() }
                    .values.map { it.toMutableList() }.sortedByDescending { it.size }
                val spread = mutableListOf<Track>()
                while (grouped.any { it.isNotEmpty() }) {
                    grouped.forEach { bucket -> if (bucket.isNotEmpty()) spread.add(bucket.removeAt(0)) }
                }
                onApplyUpdatedTracks(spread, str.t("האמנים פוזרו בצורה מאוזנת", "Artists spread evenly"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.SortByAlpha,
                title = str.t("מיין לפי שם אמן (א–ת / A–Z)", "Sort by Artist (A–Z)"),
                subtitle = str.t("מקבץ שירים של כל אמן יחד", "Groups tracks alphabetically by artist")
            ) {
                onApplyUpdatedTracks(playlist.tracks.sortedBy { it.artist.lowercase() }, str.t("מוין לפי אמן", "Sorted by artist"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.Timer,
                title = str.t("מיין לפי אורך (קצר לארוך)", "Sort by Duration (Shortest First)"),
                subtitle = str.t("שם שירים קצרים וקליטים בראש הרשימה", "Places shorter tracks at the top")
            ) {
                onApplyUpdatedTracks(playlist.tracks.sortedBy { if (it.durationMs > 0L) it.durationMs else Long.MAX_VALUE }, str.t("מוין לפי אורך שיר", "Sorted by duration"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.Bolt,
                title = str.t("סדר לפי עקומת אנרגיה (חימום ← שיא ← הרגעה)", "Energy Flow Curve (Warmup → Peak → Cooldown)"),
                subtitle = str.t("מושלם לאימונים ונסיעות — בונה קצב הדרגתי עד לשיא ומרגיע בסיום", "Perfect for workouts & drives — ramps up to peak energy and cools down")
            ) {
                val flow = EnergyFlowOrganizer.arrangeEnergyFlow(playlist.tracks, keepFirstTrackFixed = false)
                onApplyUpdatedTracks(flow, str.t("הפלייליסט סודר לפי עקומת אנרגיה!", "Playlist arranged by Energy Flow!"))
                onDismiss()
            }

            PlaylistToolActionRow(
                icon = Icons.Rounded.SwapVert,
                title = str.t("הפוך סדר רשימה (החדש ביותר ראשון)", "Reverse Order (Newest First)"),
                subtitle = str.t("מעלה את השירים שהוספת אחרונים לראש הפלייליסט", "Brings most recently added tracks to the top")
            ) {
                onApplyUpdatedTracks(playlist.tracks.reversed(), str.t("סדר הפלייליסט נהפך", "Playlist order reversed"))
                onDismiss()
            }
        }
    }
}

@Composable
private fun PlaylistToolActionRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(SpotifyCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(subtitle, color = SpotifySubtle, fontSize = 11.5.sp)
        }
    }
}

private fun fmtSuiteTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
}
