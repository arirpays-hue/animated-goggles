package com.sonify.app

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes as PlatformAudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

// =========================================================================
// PERSISTENT TIMESTAMP BOOKMARKS & NOTES STORE
// =========================================================================
data class SonifyTimestampNote(
    val id: String,
    val trackId: String,
    val trackTitle: String,
    val trackArtist: String,
    val artworkUrl: String,
    val localUri: String,
    val durationMs: Long,
    val isPodcast: Boolean,
    val positionMs: Long,
    val noteText: String,
    val tag: String,
    val createdAtMs: Long
)

object SonifyTimestampNotesStore {
    private const val PREF_NAME = "sonify_timestamp_notes_v1"
    private const val KEY_NOTES = "notes_json"

    private val _notes = MutableStateFlow<List<SonifyTimestampNote>>(emptyList())
    val notes: StateFlow<List<SonifyTimestampNote>> = _notes.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val raw = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_NOTES, "[]") ?: "[]"
            _notes.value = decodeNotes(raw)
            loaded = true
        }
    }

    fun addNote(
        context: Context,
        track: Track,
        positionMs: Long,
        noteText: String,
        tag: String
    ): SonifyTimestampNote {
        ensureLoaded(context)
        val entry = SonifyTimestampNote(
            id = "tn_${System.currentTimeMillis()}_${(100..999).random()}",
            trackId = track.id,
            trackTitle = track.title,
            trackArtist = track.artist,
            artworkUrl = track.artworkUrl,
            localUri = track.localUri.orEmpty(),
            durationMs = track.durationMs,
            isPodcast = track.isPodcast || track.isAudiobook,
            positionMs = positionMs.coerceAtLeast(0L),
            noteText = noteText.trim(),
            tag = tag.trim(),
            createdAtMs = System.currentTimeMillis()
        )
        val updated = (listOf(entry) + _notes.value).take(300)
        _notes.value = updated
        persist(context, updated)
        return entry
    }

    fun deleteNote(context: Context, noteId: String) {
        ensureLoaded(context)
        val updated = _notes.value.filterNot { it.id == noteId }
        _notes.value = updated
        persist(context, updated)
    }

    private fun persist(context: Context, list: List<SonifyTimestampNote>) {
        val arr = JSONArray()
        list.forEach { n ->
            arr.put(
                JSONObject().apply {
                    put("id", n.id)
                    put("trackId", n.trackId)
                    put("trackTitle", n.trackTitle)
                    put("trackArtist", n.trackArtist)
                    put("artworkUrl", n.artworkUrl)
                    put("localUri", n.localUri)
                    put("durationMs", n.durationMs)
                    put("isPodcast", n.isPodcast)
                    put("positionMs", n.positionMs)
                    put("noteText", n.noteText)
                    put("tag", n.tag)
                    put("createdAtMs", n.createdAtMs)
                }
            )
        }
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NOTES, arr.toString())
            .apply()
    }

    private fun decodeNotes(raw: String): List<SonifyTimestampNote> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                val trackId = o.optString("trackId")
                if (id.isBlank() || trackId.isBlank()) continue
                add(
                    SonifyTimestampNote(
                        id = id,
                        trackId = trackId,
                        trackTitle = o.optString("trackTitle", "Track"),
                        trackArtist = o.optString("trackArtist", ""),
                        artworkUrl = o.optString("artworkUrl", ""),
                        localUri = o.optString("localUri", ""),
                        durationMs = o.optLong("durationMs", 0L),
                        isPodcast = o.optBoolean("isPodcast", false),
                        positionMs = o.optLong("positionMs", 0L),
                        noteText = o.optString("noteText", ""),
                        tag = o.optString("tag", ""),
                        createdAtMs = o.optLong("createdAtMs", 0L)
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

// =========================================================================
// OFFLINE HARDWARE AUDIO TEST ENGINE (L/R STEREO, SUB-BASS, 165Hz WATER EJECT)
// =========================================================================
enum class HardwareTestMode {
    IDLE,
    LEFT_EAR,
    RIGHT_EAR,
    STEREO_CENTER,
    MANUAL_HZ,
    BASS_SWEEP,
    WATER_EJECT
}

data class HardwareTestState(
    val mode: HardwareTestMode = HardwareTestMode.IDLE,
    val currentHz: Float = 165f,
    val waterSecondsLeft: Int = 0
)

object AudioHardwareTestEngine {
    private const val SAMPLE_RATE = 44_100
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    private val _state = MutableStateFlow(HardwareTestState())
    val state: StateFlow<HardwareTestState> = _state.asStateFlow()

    fun setManualFrequency(hz: Float) {
        val clamped = hz.coerceIn(25f, 14_000f)
        _state.update { it.copy(currentHz = clamped) }
    }

    fun stop() {
        job?.cancel()
        job = null
        _state.update { it.copy(mode = HardwareTestMode.IDLE, waterSecondsLeft = 0) }
    }

    fun startMode(mode: HardwareTestMode, startHz: Float = _state.value.currentHz) {
        stop()
        if (mode == HardwareTestMode.IDLE) return
        val initialHz = when (mode) {
            HardwareTestMode.LEFT_EAR -> 440f
            HardwareTestMode.RIGHT_EAR -> 554.37f
            HardwareTestMode.STEREO_CENTER -> 523.25f
            HardwareTestMode.BASS_SWEEP -> 30f
            HardwareTestMode.WATER_EJECT -> 165f
            else -> startHz.coerceIn(25f, 14_000f)
        }
        _state.value = HardwareTestState(
            mode = mode,
            currentHz = initialHz,
            waterSecondsLeft = if (mode == HardwareTestMode.WATER_EJECT) 15 else 0
        )

        job = scope.launch {
            var track: AudioTrack? = null
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(4096)

                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        PlatformAudioAttributes.Builder()
                            .setUsage(PlatformAudioAttributes.USAGE_MEDIA)
                            .setContentType(PlatformAudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(SAMPLE_RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()

                val frames = 1024
                val pcm = ShortArray(frames * 2)
                var phase = 0.0
                var envPhase = 0.0
                var sweepHz = 30.0
                val startWallMs = System.currentTimeMillis()
                var lastUiUpdateMs = 0L

                while (isActive && _state.value.mode == mode) {
                    val nowMs = System.currentTimeMillis()
                    if (mode == HardwareTestMode.WATER_EJECT) {
                        val elapsedSec = ((nowMs - startWallMs) / 1000L).toInt()
                        val left = (15 - elapsedSec).coerceAtLeast(0)
                        if (left != _state.value.waterSecondsLeft) {
                            _state.update { it.copy(waterSecondsLeft = left) }
                        }
                        if (left <= 0) break
                    }

                    val targetHz = when (mode) {
                        HardwareTestMode.BASS_SWEEP -> {
                            sweepHz += 0.55
                            if (sweepHz > 220.0) sweepHz = 30.0
                            if (nowMs - lastUiUpdateMs > 120L) {
                                lastUiUpdateMs = nowMs
                                _state.update { it.copy(currentHz = sweepHz.toFloat()) }
                            }
                            sweepHz
                        }
                        HardwareTestMode.WATER_EJECT -> 165.0
                        else -> _state.value.currentHz.toDouble()
                    }

                    val step = 2.0 * PI * targetHz / SAMPLE_RATE
                    val pulseStep = 2.0 * PI * 3.2 / SAMPLE_RATE

                    for (i in 0 until frames) {
                        phase += step
                        if (phase > 2.0 * PI) phase -= 2.0 * PI
                        envPhase += pulseStep
                        if (envPhase > 2.0 * PI) envPhase -= 2.0 * PI

                        val sample = when (mode) {
                            HardwareTestMode.WATER_EJECT -> {
                                // Strong calibrated 165Hz acoustic pulse for speaker grille water/dust ejection
                                val pulse = 0.65 + 0.35 * sin(envPhase)
                                sin(phase) * 0.88 * pulse
                            }
                            HardwareTestMode.LEFT_EAR, HardwareTestMode.RIGHT_EAR, HardwareTestMode.STEREO_CENTER -> {
                                // Pleasant gentle chime envelope so L/R ear check is comfortable
                                val chimeEnv = 0.35 + 0.65 * (0.5 + 0.5 * sin(envPhase))
                                (sin(phase) * 0.45 + sin(phase * 2.0) * 0.10) * chimeEnv
                            }
                            else -> sin(phase) * 0.42
                        }

                        val s16 = (sample.coerceIn(-0.95, 0.95) * 32767.0).toInt().toShort()
                        when (mode) {
                            HardwareTestMode.LEFT_EAR -> {
                                pcm[i * 2] = s16
                                pcm[i * 2 + 1] = 0
                            }
                            HardwareTestMode.RIGHT_EAR -> {
                                pcm[i * 2] = 0
                                pcm[i * 2 + 1] = s16
                            }
                            else -> {
                                pcm[i * 2] = s16
                                pcm[i * 2 + 1] = s16
                            }
                        }
                    }
                    track.write(pcm, 0, pcm.size)
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { track?.pause() }
                runCatching { track?.flush() }
                runCatching { track?.release() }
                if (_state.value.mode == mode) {
                    _state.update { it.copy(mode = HardwareTestMode.IDLE, waterSecondsLeft = 0) }
                }
            }
        }
    }
}

// =========================================================================
// TOOL 6: BIG-BUTTON CAR & COMMUTE DRIVE MODE (KEEP-AWAKE HIGH CONTRAST)
// =========================================================================
@Composable
fun DriveModeBigScreenPanel(
    vm: AppViewModel,
    state: UiState,
    isEn: Boolean
) {
    val view = LocalView.current
    DisposableEffect(view) {
        val prev = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = prev }
    }

    var liveClock by remember { mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())) }
    LaunchedEffect(Unit) {
        while (true) {
            liveClock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            delay(10_000L)
        }
    }

    val cur = state.currentTrack
    val isLiked = cur != null && state.likedTracks.any { it.id == cur.id }
    val totalMs = state.durationMs.coerceAtLeast(cur?.durationMs ?: 0L).coerceAtLeast(1L)
    val progress = (state.positionMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    var volFrac by remember { mutableFloatStateOf(vm.audioEngine.getSystemVolumeFraction()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // High-Contrast Clock & Output Status Strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = omniBeatGlassSafeColor(Color(0xFF1DB954)).copy(alpha = 0.20f),
                    shape = RoundedCornerShape(50)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.DirectionsCar, null, tint = omniBeatGlassSafeColor(Color(0xFF4ADE80)), modifier = Modifier.size(18.dp))
                        Text(
                            text = if (isEn) "Screen Awake • Drive HUD" else "מסך דולק • מצב נהיגה",
                            color = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Text(liveClock, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
            }
        }

        // Giant Now Playing Card
        item {
            Surface(
                color = Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(26.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (cur != null) {
                            ArtworkImage(
                                url = cur.artworkUrl,
                                contentDescription = cur.title,
                                trackId = cur.id,
                                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(16.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.1f)),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.MusicNote, null, tint = Color.White, modifier = Modifier.size(36.dp)) }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cur?.title ?: if (isEn) "Nothing playing" else "אין ניגון פעיל",
                                color = Color.White,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = cur?.artist ?: if (isEn) "Pick a playlist below" else "בחר פלייליסט מהיר למטה",
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    LinearProgressIndicator(
                        progress = { progress },
                        color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                        trackColor = Color.White.copy(alpha = 0.16f),
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50))
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatUtilityClock(state.positionMs), color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(formatUtilityClock(totalMs), color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Giant Accessible Transport Buttons (Prev | Giant Play/Pause | Next)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color.White.copy(alpha = 0.11f),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f).height(96.dp).clip(RoundedCornerShape(24.dp)).clickable { vm.skipPrevious() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(48.dp))
                    }
                }
                Surface(
                    color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.weight(1.35f).height(106.dp).clip(RoundedCornerShape(28.dp)).clickable { vm.togglePlayPause() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color.Black,
                            modifier = Modifier.size(58.dp)
                        )
                    }
                }
                Surface(
                    color = Color.White.copy(alpha = 0.11f),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f).height(96.dp).clip(RoundedCornerShape(24.dp)).clickable { vm.skipNext() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(48.dp))
                    }
                }
            }
        }

        // Secondary Big Buttons (-15s | Like | +30s | Vol- | Vol+)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DriveQuickActionTile(
                    icon = Icons.Rounded.Replay10,
                    label = "-15s",
                    modifier = Modifier.weight(1f)
                ) { vm.seekTo((state.positionMs - 15_000L).coerceAtLeast(0L)) }

                DriveQuickActionTile(
                    icon = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    label = if (isEn) "Like" else "אהבתי",
                    tint = if (isLiked) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White,
                    modifier = Modifier.weight(1f)
                ) { cur?.let { vm.toggleLike(it) } }

                DriveQuickActionTile(
                    icon = Icons.Rounded.Forward30,
                    label = "+30s",
                    modifier = Modifier.weight(1f)
                ) { vm.seekTo((state.positionMs + 30_000L).coerceAtMost(totalMs)) }
            }
        }

        // Big Volume Bar
        item {
            Surface(
                color = Color.White.copy(alpha = 0.07f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Speaker, null, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(22.dp))
                    Slider(
                        value = volFrac,
                        onValueChange = {
                            volFrac = it
                            vm.audioEngine.setSystemVolumeFraction(it)
                        },
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = omniBeatGlassSafeColor(Color(0xFF1DB954))),
                        modifier = Modifier.weight(1f)
                    )
                    Text("${(volFrac * 100).roundToInt()}%", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }

        // Big 1-Tap Quick Launch Playlists (Liked + User Playlists)
        item {
            Text(
                text = if (isEn) "1-Tap Drive Launch" else "הפעלה מהירה בנגיעה",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.likedTracks.isNotEmpty()) {
                    item {
                        DriveQuickPlaylistCard(
                            title = if (isEn) "Liked Songs" else "השירים שאהבת",
                            subtitle = "${state.likedTracks.size}",
                            gradStart = 0xFF6D28D9,
                            gradEnd = 0xFF3B0764
                        ) {
                            val list = state.likedTracks.shuffled()
                            vm.playTrack(list.first(), list)
                        }
                    }
                }
                items(state.playlists.filter { it.tracks.isNotEmpty() }.take(8), key = { "drv_pl_${it.id}" }) { pl ->
                    DriveQuickPlaylistCard(
                        title = pl.name,
                        subtitle = "${pl.tracks.size}",
                        gradStart = 0xFF0F766E,
                        gradEnd = 0xFF111827
                    ) {
                        val list = pl.tracks.shuffled()
                        vm.playTrack(list.first(), list, sourcePlaylist = pl)
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

@Composable
private fun DriveQuickActionTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = Color.White,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = Color.White.copy(alpha = 0.09f),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.height(68.dp).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(26.dp))
            Spacer(Modifier.height(2.dp))
            Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun DriveQuickPlaylistCard(
    title: String,
    subtitle: String,
    gradStart: Long,
    gradEnd: Long,
    onClick: () -> Unit
) {
    Surface(
        color = Color.Transparent,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .width(156.dp)
            .height(78.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(Color(gradStart), Color(gradEnd))))
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// =========================================================================
// TOOL 7: STUDY POMODORO + AUTO MUSIC / SOUNDSCAPE SWITCHER
// =========================================================================
@Composable
fun StudyPomodoroMusicPanel(
    vm: AppViewModel,
    state: UiState,
    isEn: Boolean
) {
    val context = LocalContext.current
    val pomoPrefs = remember { context.applicationContext.getSharedPreferences("sonify_pomodoro_v1", Context.MODE_PRIVATE) }
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

    var focusMin by remember { mutableIntStateOf(25) }
    var breakMin by remember { mutableIntStateOf(5) }
    var isFocusPhase by remember { mutableStateOf(true) }
    var secondsLeft by remember { mutableIntStateOf(25 * 60) }
    var isRunning by remember { mutableStateOf(false) }
    var completedSessionsToday by remember {
        val d = pomoPrefs.getString("pomo_date", "")
        mutableIntStateOf(if (d == todayKey) pomoPrefs.getInt("pomo_sessions", 0) else 0)
    }
    var focusedMinutesToday by remember {
        val d = pomoPrefs.getString("pomo_date", "")
        mutableIntStateOf(if (d == todayKey) pomoPrefs.getInt("pomo_minutes", 0) else 0)
    }

    var autoFocusBrownNoise by remember { mutableStateOf(true) }
    var pauseMusicOnBreak by remember { mutableStateOf(false) }
    var voiceAlerts by remember { mutableStateOf(true) }
    var selectedFocusPlId by remember { mutableStateOf<String?>(null) }

    fun playPomoChime() {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 80)
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 260)
        }
    }

    LaunchedEffect(isRunning, isFocusPhase) {
        if (!isRunning) return@LaunchedEffect
        while (isRunning) {
            delay(1_000L)
            if (!isRunning) break
            if (secondsLeft > 1) {
                secondsLeft--
            } else {
                playPomoChime()
                if (isFocusPhase) {
                    completedSessionsToday++
                    focusedMinutesToday += focusMin
                    pomoPrefs.edit()
                        .putString("pomo_date", todayKey)
                        .putInt("pomo_sessions", completedSessionsToday)
                        .putInt("pomo_minutes", focusedMinutesToday)
                        .apply()

                    isFocusPhase = false
                    secondsLeft = breakMin * 60
                    if (autoFocusBrownNoise) ProceduralSoundscapeEngine.stop()
                    if (pauseMusicOnBreak) vm.setPlayingExplicit(false)
                    if (voiceAlerts) {
                        vm.audioEngine.speakDjAnnouncement(
                            if (isEn) "Focus block complete! Take a $breakMin minute break."
                            else "בלוק הלימוד הסתיים! קח הפסקה של $breakMin דקות.",
                            isEn,
                            forceAllow = true
                        )
                    }
                } else {
                    isFocusPhase = true
                    secondsLeft = focusMin * 60
                    if (autoFocusBrownNoise) ProceduralSoundscapeEngine.applyPreset("STUDY")
                    if (pauseMusicOnBreak && state.currentTrack != null) vm.setPlayingExplicit(true)
                    if (voiceAlerts) {
                        vm.audioEngine.speakDjAnnouncement(
                            if (isEn) "Break is over. Back to focus!"
                            else "ההפסקה נגמרה, חוזרים לריכוז!",
                            isEn,
                            forceAllow = true
                        )
                    }
                }
            }
        }
    }

    val totalSec = (if (isFocusPhase) focusMin else breakMin).coerceAtLeast(1) * 60
    val frac = (secondsLeft.toFloat() / totalSec.toFloat()).coerceIn(0f, 1f)
    val animFrac by animateFloatAsState(targetValue = frac, label = "pomo_ring")
    val ringColor = if (isFocusPhase) Color(0xFF38BDF8) else omniBeatGlassSafeColor(Color(0xFF4ADE80))

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Daily Study Progress Banner
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(color = Color.White.copy(alpha = 0.07f), shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$completedSessionsToday", color = Color(0xFF38BDF8), fontSize = 22.sp, fontWeight = FontWeight.Black)
                        Text(if (isEn) "Sessions Today" else "סשנים היום", color = Color.White.copy(alpha = 0.68f), fontSize = 11.5.sp)
                    }
                }
                Surface(color = Color.White.copy(alpha = 0.07f), shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("${focusedMinutesToday}m", color = omniBeatGlassSafeColor(Color(0xFF4ADE80)), fontSize = 22.sp, fontWeight = FontWeight.Black)
                        Text(if (isEn) "Focused Time" else "דקות ריכוז היום", color = Color.White.copy(alpha = 0.68f), fontSize = 11.5.sp)
                    }
                }
            }
        }

        // Preset Modes
        item {
            val presets = listOf(
                Triple(25, 5, if (isEn) "Classic 25/5" else "קלאסי 25/5"),
                Triple(45, 10, if (isEn) "Exam Prep 45/10" else "בגרות / מבחן 45/10"),
                Triple(50, 10, if (isEn) "Deep Work 50/10" else "עומק 50/10"),
                Triple(15, 3, if (isEn) "Quick 15/3" else "מהיר 15/3")
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(presets) { (f, b, lbl) ->
                    val sel = focusMin == f && breakMin == b
                    Surface(
                        color = if (sel) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.09f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                            isRunning = false
                            focusMin = f
                            breakMin = b
                            isFocusPhase = true
                            secondsLeft = f * 60
                        }
                    ) {
                        Text(lbl, color = if (sel) Color.Black else Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
            }
        }

        // Main Pomodoro Ring
        item {
            Surface(
                color = Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(196.dp)) {
                        CircularProgressIndicator(progress = { 1f }, color = Color.White.copy(alpha = 0.10f), strokeWidth = 12.dp, modifier = Modifier.fillMaxSize())
                        CircularProgressIndicator(progress = { animFrac }, color = ringColor, strokeWidth = 12.dp, modifier = Modifier.fillMaxSize())
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (isFocusPhase) (if (isEn) "FOCUS" else "לימוד וריכוז") else (if (isEn) "BREAK" else "הפסקה"),
                                color = ringColor,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.1.sp
                            )
                            Text(
                                text = "%02d:%02d".format(secondsLeft / 60, secondsLeft % 60),
                                color = Color.White,
                                fontSize = 42.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val next = !isRunning
                                isRunning = next
                                if (next && isFocusPhase) {
                                    if (autoFocusBrownNoise) ProceduralSoundscapeEngine.applyPreset("STUDY")
                                    selectedFocusPlId?.let { pid ->
                                        state.playlists.firstOrNull { it.id == pid && it.tracks.isNotEmpty() }?.let { pl ->
                                            vm.playTrack(pl.tracks.first(), pl.tracks, sourcePlaylist = pl)
                                        }
                                    }
                                } else if (!next && autoFocusBrownNoise) {
                                    ProceduralSoundscapeEngine.stop()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ringColor, contentColor = Color.Black),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(if (isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (isRunning) (if (isEn) "Pause" else "השהה") else (if (isEn) "Start Study" else "התחל לימוד"), fontWeight = FontWeight.ExtraBold)
                        }
                        FilledTonalIconButton(
                            onClick = {
                                isRunning = false
                                isFocusPhase = !isFocusPhase
                                secondsLeft = (if (isFocusPhase) focusMin else breakMin) * 60
                            },
                            modifier = Modifier.size(48.dp)
                        ) { Icon(Icons.Rounded.SkipNext, null, tint = Color.White) }
                        FilledTonalIconButton(
                            onClick = {
                                isRunning = false
                                isFocusPhase = true
                                secondsLeft = focusMin * 60
                                if (autoFocusBrownNoise) ProceduralSoundscapeEngine.stop()
                            },
                            modifier = Modifier.size(48.dp)
                        ) { Icon(Icons.Rounded.Refresh, null, tint = Color.White) }
                    }
                }
            }
        }

        // Optional Focus Playlist Picker
        if (state.playlists.any { it.tracks.isNotEmpty() }) {
            item {
                Text(
                    text = if (isEn) "Auto-Play Focus Playlist (Optional):" else "פלייליסט לניגון אוטומטי בתחילת לימוד (אופציונלי):",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedFocusPlId == null,
                            onClick = { selectedFocusPlId = null },
                            label = { Text(if (isEn) "Keep Current" else "השאר נוכחי", fontSize = 12.sp) }
                        )
                    }
                    items(state.playlists.filter { it.tracks.isNotEmpty() }.take(10), key = { "pomo_pl_${it.id}" }) { pl ->
                        FilterChip(
                            selected = selectedFocusPlId == pl.id,
                            onClick = { selectedFocusPlId = pl.id },
                            label = { Text(pl.name.take(18), fontSize = 12.sp) }
                        )
                    }
                }
            }
        }

        // Pomodoro Audio Automation Toggles
        item {
            Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    UtilityToggleRow(
                        title = if (isEn) "Auto Brown Noise + 40Hz Binaural" else "הפעל אוטומטית רעש חום + 40Hz בריכוז",
                        subtitle = if (isEn) "Turns on during focus blocks, stops on break" else "מופעל בבלוק לימוד ונכבה בהפסקה",
                        checked = autoFocusBrownNoise,
                        onCheckedChange = { autoFocusBrownNoise = it }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    UtilityToggleRow(
                        title = if (isEn) "Pause Music on Break" else "השהה מוזיקה בהפסקה",
                        subtitle = if (isEn) "Gives your ears a quiet break between blocks" else "מנקה את הראש בשקט בזמן הפסקה",
                        checked = pauseMusicOnBreak,
                        onCheckedChange = { pauseMusicOnBreak = it }
                    )
                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                    UtilityToggleRow(
                        title = if (isEn) "Voice Transition Alerts" else "התראות קוליות בסיום בלוק",
                        subtitle = if (isEn) "Announces break & focus start out loud" else "מודיע בקול מתי לצאת להפסקה ומתי לחזור",
                        checked = voiceAlerts,
                        onCheckedChange = { voiceAlerts = it }
                    )
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// =========================================================================
// TOOL 8: TIMESTAMP BOOKMARKS & STUDY NOTES (SONGS + PODCASTS)
// =========================================================================
@Composable
fun TimestampNotesBookmarksPanel(
    vm: AppViewModel,
    state: UiState,
    isEn: Boolean
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(Unit) { SonifyTimestampNotesStore.ensureLoaded(context) }
    val allNotes by SonifyTimestampNotesStore.notes.collectAsState()

    val quickTags = remember(isEn) {
        if (isEn) listOf("Highlight", "Study Note", "Chorus", "Quote", "Drop")
        else listOf("רגע חשוב", "סיכום לימוד", "פזמון", "ציטוט", "דרופ")
    }

    var noteInput by remember { mutableStateOf("") }
    var selectedTag by remember { mutableStateOf(quickTags.first()) }
    var filterTag by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val displayedNotes = remember(allNotes, filterTag, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        allNotes.filter { n ->
            val tagOk = filterTag == null || n.tag == filterTag
            val qOk = q.isBlank() ||
                n.noteText.lowercase(Locale.ROOT).contains(q) ||
                n.trackTitle.lowercase(Locale.ROOT).contains(q) ||
                n.trackArtist.lowercase(Locale.ROOT).contains(q)
            tagOk && qOk
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Quick Capture Card for Currently Playing Track / Podcast
        item {
            val cur = state.currentTrack
            Surface(
                color = Color.White.copy(alpha = 0.07f),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = cur?.title ?: if (isEn) "Play any song or podcast to bookmark" else "נגן שיר או פודקאסט כדי לשמור רגע",
                                color = Color.White,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (cur != null) {
                                Text(cur.artist, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Surface(color = omniBeatGlassSafeColor(Color(0xFF1DB954)).copy(alpha = 0.22f), shape = RoundedCornerShape(50)) {
                            Text(
                                text = formatUtilityClock(state.positionMs),
                                color = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                                fontWeight = FontWeight.Black,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(quickTags) { t ->
                            FilterChip(
                                selected = selectedTag == t,
                                onClick = { selectedTag = t },
                                label = { Text(t, fontSize = 11.5.sp) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = noteInput,
                        onValueChange = { if (it.length <= 200) noteInput = it },
                        placeholder = { Text(if (isEn) "Optional note about this moment..." else "הערה קצרה על הרגע הזה (אופציונלי)...", fontSize = 12.5.sp) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF38BDF8),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.18f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            if (cur != null) {
                                SonifyTimestampNotesStore.addNote(
                                    context = context,
                                    track = cur,
                                    positionMs = state.positionMs,
                                    noteText = noteInput.ifBlank { selectedTag },
                                    tag = selectedTag
                                )
                                noteInput = ""
                                vm.notifyStatus(
                                    if (isEn) "Saved bookmark at ${formatUtilityClock(state.positionMs)}"
                                    else "הרגע נשמר ב-${formatUtilityClock(state.positionMs)} ✓"
                                )
                            }
                        },
                        enabled = cur != null,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8), contentColor = Color.Black),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Rounded.BookmarkAdded, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isEn) "Save Current Moment (${formatUtilityClock(state.positionMs)})"
                            else "שמור רגע נוכחי (${formatUtilityClock(state.positionMs)})",
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }

        // Search & Filter Saved Notes + Export
        if (allNotes.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(if (isEn) "Search saved moments..." else "חפש בהערות...", fontSize = 12.5.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalIconButton(
                        onClick = {
                            val exportBody = displayedNotes.joinToString("\n\n") { n ->
                                "[${formatUtilityClock(n.positionMs)}] ${n.trackTitle} — ${n.trackArtist}\n#${n.tag}: ${n.noteText}"
                            }
                            clipboard.setText(AnnotatedString(exportBody))
                            vm.notifyStatus(if (isEn) "Copied ${displayedNotes.size} notes!" else "הועתקו ${displayedNotes.size} סימניות ללוח!")
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, exportBody)
                                        },
                                        if (isEn) "Share Notes" else "שתף הערות"
                                    )
                                )
                            }
                        }
                    ) { Icon(Icons.Rounded.Share, null, tint = Color.White) }
                }
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = filterTag == null,
                            onClick = { filterTag = null },
                            label = { Text(if (isEn) "All (${allNotes.size})" else "הכל (${allNotes.size})", fontSize = 11.5.sp) }
                        )
                    }
                    items(quickTags) { t ->
                        val cnt = allNotes.count { it.tag == t }
                        if (cnt > 0) {
                            FilterChip(
                                selected = filterTag == t,
                                onClick = { filterTag = if (filterTag == t) null else t },
                                label = { Text("$t ($cnt)", fontSize = 11.5.sp) }
                            )
                        }
                    }
                }
            }

            items(displayedNotes, key = { it.id }) { note ->
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            val trk = Track(
                                id = note.trackId,
                                title = note.trackTitle,
                                artist = note.trackArtist,
                                artworkUrl = note.artworkUrl,
                                durationMs = note.durationMs,
                                source = if (note.trackId.startsWith("local_")) StreamSource.LOCAL else StreamSource.YOUTUBE,
                                localUri = note.localUri.takeIf { it.isNotBlank() },
                                isPodcast = note.isPodcast
                            )
                            if (SonifyEducationalHub.isDirectEducationalTrack(trk)) {
                                SonifyEducationalHub.registerDirectStreamIfMissing(trk)
                            }
                            if (state.currentTrack?.id == trk.id) {
                                vm.seekTo(note.positionMs)
                                vm.setPlayingExplicit(true)
                            } else {
                                vm.playTrack(trk, listOf(trk), startAtMs = note.positionMs, autoPlay = true)
                            }
                            vm.notifyStatus(
                                if (isEn) "Jumped to ${formatUtilityClock(note.positionMs)}"
                                else "קפצת ל-${formatUtilityClock(note.positionMs)}"
                            )
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ArtworkImage(note.artworkUrl, note.trackTitle, Modifier.size(50.dp), trackId = note.trackId, targetSizePx = 140)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = formatUtilityClock(note.positionMs),
                                    color = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Black
                                )
                                if (note.tag.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Color(0xFF38BDF8).copy(alpha = 0.22f))
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(note.tag, color = Color(0xFF7DD3FC), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(note.noteText, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${note.trackTitle} • ${note.trackArtist}", color = Color.White.copy(alpha = 0.62f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { SonifyTimestampNotesStore.deleteNote(context, note.id) }) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFF8A80), modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        } else {
            item {
                Text(
                    text = if (isEn) "No saved moments yet — tap Save Current Moment while listening!"
                    else "אין עדיין סימניות שמורות — לחץ למעלה בזמן שיר או פודקאסט כדי לשמור נקודה מדויקת!",
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(20.dp)
                )
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// =========================================================================
// TOOL 9: HEADPHONE, BASS & SPEAKER WATER-EJECT AUDIO LAB
// =========================================================================
@Composable
fun AudioHardwareTestLabPanel(isEn: Boolean) {
    val st by AudioHardwareTestEngine.state.collectAsState()
    var sliderHz by remember { mutableFloatStateOf(165f) }

    DisposableEffect(Unit) {
        onDispose { AudioHardwareTestEngine.stop() }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Stereo L / Center / R Earbud Check
        item {
            Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isEn) "Stereo Earbuds / Headphones Check" else "בדיקת אוזניות שמאל / ימין / סטריאו",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                    Text(
                        text = if (isEn) "Tap Left, Both, or Right to verify channel balance & wiring."
                        else "לחץ כדי לבדוק איזון ועוצמה באוזן שמאל, ימין או שתי האוזניים.",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 12.sp
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val stereoBtns = listOf(
                            Triple(HardwareTestMode.LEFT_EAR, if (isEn) "Left (L)" else "שמאל (L)", Color(0xFF38BDF8)),
                            Triple(HardwareTestMode.STEREO_CENTER, if (isEn) "Both (L+R)" else "סטריאו", omniBeatGlassSafeColor(Color(0xFF4ADE80))),
                            Triple(HardwareTestMode.RIGHT_EAR, if (isEn) "Right (R)" else "ימין (R)", Color(0xFFF472B6))
                        )
                        stereoBtns.forEach { (m, lbl, col) ->
                            val active = st.mode == m
                            Surface(
                                color = if (active) col else Color.White.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f).height(52.dp).clip(RoundedCornerShape(14.dp)).clickable {
                                    if (active) AudioHardwareTestEngine.stop() else AudioHardwareTestEngine.startMode(m)
                                }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(lbl, color = if (active) Color.Black else Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Speaker Water Eject & Dust Cleaner (165Hz Acoustic Pulse)
        item {
            val waterActive = st.mode == HardwareTestMode.WATER_EJECT
            Surface(
                color = if (waterActive) Color(0xFF0284C7).copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f),
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, if (waterActive) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.09f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isEn) "Speaker Water & Dust Eject (165Hz)" else "ניקוי רמקול והוצאת מים (165Hz)",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = if (isEn) "15-second acoustic vibration pulse to clear speaker grille"
                                else "פולס אקוסטי מכויל ל-15 שניות להוצאת מים ואבק מרמקול הטלפון",
                                color = Color.White.copy(alpha = 0.68f),
                                fontSize = 12.sp
                            )
                        }
                        if (waterActive) {
                            Text("${st.waterSecondsLeft}s", color = Color(0xFF38BDF8), fontSize = 22.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    Button(
                        onClick = {
                            if (waterActive) AudioHardwareTestEngine.stop()
                            else AudioHardwareTestEngine.startMode(HardwareTestMode.WATER_EJECT)
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (waterActive) Color(0xFFEF4444) else Color(0xFF38BDF8),
                            contentColor = if (waterActive) Color.White else Color.Black
                        ),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(if (waterActive) Icons.Rounded.Pause else Icons.Rounded.Speaker, null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (waterActive) (if (isEn) "Stop Pulse" else "עצור ניקוי")
                            else (if (isEn) "Start 15s Water Eject" else "הפעל פולס ניקוי (15 שניות)"),
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }

        // 3. Sub-Bass Sweep & Manual Frequency Generator
        item {
            val sweepActive = st.mode == HardwareTestMode.BASS_SWEEP
            val manualActive = st.mode == HardwareTestMode.MANUAL_HZ
            Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = if (isEn) "Sub-Bass & Frequency Generator" else "בדיקת באס ומחולל תדרים",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "${(if (sweepActive) st.currentHz else sliderHz).roundToInt()} Hz",
                            color = Color(0xFFF59E0B),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black
                        )
                    }
                    Slider(
                        value = sliderHz,
                        onValueChange = {
                            sliderHz = it
                            AudioHardwareTestEngine.setManualFrequency(it)
                        },
                        valueRange = 30f..4000f,
                        colors = SliderDefaults.colors(thumbColor = Color(0xFFF59E0B), activeTrackColor = Color(0xFFF59E0B))
                    )
                    // Quick Bass / Vocal Hz Presets
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(40f to "40Hz Sub", 60f to "60Hz Bass", 100f to "100Hz Punch", 440f to "440Hz A4", 1000f to "1kHz Mid")) { (hz, lbl) ->
                            FilterChip(
                                selected = abs(sliderHz - hz) < 5f,
                                onClick = {
                                    sliderHz = hz
                                    AudioHardwareTestEngine.setManualFrequency(hz)
                                },
                                label = { Text(lbl, fontSize = 11.5.sp) }
                            )
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (manualActive) AudioHardwareTestEngine.stop()
                                else AudioHardwareTestEngine.startMode(HardwareTestMode.MANUAL_HZ, sliderHz)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (manualActive) Color(0xFFEF4444) else Color(0xFFF59E0B),
                                contentColor = if (manualActive) Color.White else Color.Black
                            ),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (manualActive) (if (isEn) "Stop Tone" else "עצור צליל") else (if (isEn) "Play Tone" else "נגן תדר"), fontWeight = FontWeight.ExtraBold)
                        }
                        OutlinedButton(
                            onClick = {
                                if (sweepActive) AudioHardwareTestEngine.stop()
                                else AudioHardwareTestEngine.startMode(HardwareTestMode.BASS_SWEEP)
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, if (sweepActive) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(
                                text = if (sweepActive) (if (isEn) "Stop Sweep" else "עצור סריקה") else (if (isEn) "Bass Sweep" else "סריקת באס"),
                                color = if (sweepActive) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(20.dp)) }
    }
}

// =========================================================================
// TOOL 10: LIBRARY SMART ANALYZER, STORAGE CLEANER & 1-TAP INSTANT QUEUES
// =========================================================================
@Composable
fun LibrarySmartAnalyzerPanel(
    vm: AppViewModel,
    state: UiState,
    isEn: Boolean
) {
    val allLibraryTracks = remember(state.likedTracks, state.playlists, state.recentTracks, state.localAudioTracks) {
        (state.likedTracks + state.playlists.flatMap { it.tracks } + state.recentTracks + state.localAudioTracks)
            .filterNot { it.isPodcastOrAudiobook }
            .distinctBy { it.id }
    }

    val offlinePlayable = remember(allLibraryTracks, state.offlineTrackIds) {
        allLibraryTracks.filter { it.id in state.offlineTrackIds || it.source == StreamSource.LOCAL }
    }

    val topArtists = remember(allLibraryTracks, state.stats.trackPlayCounts) {
        allLibraryTracks
            .filter { it.artist.isNotBlank() && it.artist != "אמן לא ידוע" && !it.artist.contains("unknown", true) }
            .groupBy { it.artist }
            .map { (artist, trks) ->
                val plays = trks.sumOf { (state.stats.trackPlayCounts[it.id] ?: 0) }
                Triple(artist, trks.size, plays)
            }
            .sortedByDescending { it.third * 3 + it.second }
            .take(5)
    }

    val largestOfflineDownloads = remember(allLibraryTracks, state.offlineTrackIds, state.storageRefreshKey) {
        allLibraryTracks
            .filter { it.id in state.offlineTrackIds && it.source != StreamSource.LOCAL }
            .map { it to vm.repo.getOfflineFileSizeMb(it.id) }
            .filter { it.second > 0.1f }
            .sortedByDescending { it.second }
            .take(8)
    }

    val listeningHours = remember(state.stats.totalListeningMs) {
        String.format(Locale.US, "%.1f", state.stats.totalListeningMs / 3_600_000f)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Overview Stats Grid
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AnalyzerStatBox("${allLibraryTracks.size}", if (isEn) "Unique Songs" else "שירים בספרייה", omniBeatGlassSafeColor(Color(0xFF4ADE80)), Modifier.weight(1f))
                AnalyzerStatBox("${state.playlists.size}", if (isEn) "Playlists" else "פלייליסטים", Color(0xFF38BDF8), Modifier.weight(1f))
                AnalyzerStatBox("${listeningHours}h", if (isEn) "Listened" else "שעות האזנה", Color(0xFFF59E0B), Modifier.weight(1f))
            }
        }

        // 1-Tap Smart Instant Queues (Works 100% Offline Too!)
        item {
            Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (isEn) "1-Tap Smart Instant Queues" else "מיקסים חכמים מיידיים מהספרייה שלך",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold
                    )

                    SmartQueueLaunchRow(
                        icon = Icons.Rounded.AutoAwesome,
                        title = if (isEn) "Forgotten Gems (Least Played)" else "יהלומים ששכחת (הכי פחות מושמעים)",
                        subtitle = if (isEn) "Rediscover songs sitting quietly in your library" else "שירים ששמרת ולא שמעת כבר הרבה זמן",
                        accent = Color(0xFFA78BFA)
                    ) {
                        val pool = if (state.settings.offlineMode) offlinePlayable else allLibraryTracks
                        val picks = pool.sortedBy { state.stats.trackPlayCounts[it.id] ?: 0 }.take(35).shuffled().take(25)
                        if (picks.isNotEmpty()) {
                            vm.playTrack(picks.first(), picks)
                            vm.notifyStatus(if (isEn) "Playing ${picks.size} Forgotten Gems!" else "מנגן ${picks.size} שירים ששכחת מהם!")
                        }
                    }

                    SmartQueueLaunchRow(
                        icon = Icons.Rounded.Bolt,
                        title = if (isEn) "Short Punchy Sprint (< 3:15)" else "ספרינט להיטים קצרים (מתחת ל-3:15)",
                        subtitle = if (isEn) "Fast-paced queue with zero long intros" else "רצף קצבי ומהיר של שירים קצרים בלבד",
                        accent = Color(0xFFF97316)
                    ) {
                        val pool = if (state.settings.offlineMode) offlinePlayable else allLibraryTracks
                        val picks = pool.filter { it.durationMs in 45_000L..195_000L }.shuffled().take(25)
                        if (picks.isNotEmpty()) {
                            vm.playTrack(picks.first(), picks)
                            vm.notifyStatus(if (isEn) "Playing ${picks.size} short hits!" else "מנגן ${picks.size} שירים קצרים!")
                        } else {
                            vm.notifyStatus(if (isEn) "Not enough short tracks found" else "לא נמצאו מספיק שירים קצרים בספרייה")
                        }
                    }

                    SmartQueueLaunchRow(
                        icon = Icons.Rounded.DownloadDone,
                        title = if (isEn) "Zero-Buffer Offline Roadtrip (${offlinePlayable.size})" else "מיקס אופליין ללא תקיעות (${offlinePlayable.size})",
                        subtitle = if (isEn) "100% downloaded & local tracks shuffled" else "רק שירים שהורדו למכשיר — עובד גם בלי קליטה",
                        accent = omniBeatGlassSafeColor(Color(0xFF4ADE80))
                    ) {
                        val picks = offlinePlayable.shuffled().take(40)
                        if (picks.isNotEmpty()) {
                            vm.playTrack(picks.first(), picks)
                            vm.notifyStatus(if (isEn) "Offline mix started (${picks.size} tracks)" else "מיקס אופליין הופעל (${picks.size} שירים)")
                        } else {
                            vm.notifyStatus(if (isEn) "No offline tracks yet" else "עדיין אין שירים שהורדו לאופליין")
                        }
                    }
                }
            }
        }

        // Top Artists Breakdown
        if (topArtists.isNotEmpty()) {
            item {
                val maxVal = topArtists.maxOf { (it.third * 3 + it.second).coerceAtLeast(1) }
                Surface(color = Color.White.copy(alpha = 0.06f), shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (isEn) "Your Top Library Artists" else "האמנים הדומיננטיים בספרייה שלך",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        topArtists.forEach { (artist, songCount, plays) ->
                            val frac = ((plays * 3 + songCount).toFloat() / maxVal.toFloat()).coerceIn(0.12f, 1f)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(artist, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(
                                        text = if (isEn) "$songCount songs • $plays plays" else "$songCount שירים • $plays השמעות",
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 11.5.sp
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { frac },
                                    color = omniBeatGlassSafeColor(Color(0xFF1DB954)),
                                    trackColor = Color.White.copy(alpha = 0.12f),
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
                                )
                            }
                        }
                    }
                }
            }
        }

        // Largest Offline Files Quick Space Cleaner
        if (largestOfflineDownloads.isNotEmpty()) {
            item {
                val totalMb = String.format(Locale.US, "%.1f", vm.repo.getOfflineSizeMb())
                Text(
                    text = if (isEn) "Largest Offline Files (Total $totalMb MB)" else "ההורדות הכבדות ביותר (סה\"כ $totalMb MB)",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            items(largestOfflineDownloads, key = { "big_off_${it.first.id}" }) { (trk, sizeMb) ->
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(44.dp), trackId = trk.id, targetSizePx = 120)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(trk.title, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${trk.artist} • ${String.format(Locale.US, "%.1f", sizeMb)} MB", color = Color(0xFFF59E0B), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                        IconButton(onClick = { vm.deleteSingleOfflineTrackById(trk.id, trk.title) }) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFFF8A80))
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun AnalyzerStatBox(value: String, label: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(color = Color.White.copy(alpha = 0.07f), shape = RoundedCornerShape(16.dp), modifier = modifier) {
        Column(modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = accent, fontSize = 20.sp, fontWeight = FontWeight.Black)
            Text(label, color = Color.White.copy(alpha = 0.68f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SmartQueueLaunchRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        color = Color.White.copy(alpha = 0.06f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) { Icon(icon, null, tint = accent, modifier = Modifier.size(22.dp)) }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp)
            }
            Icon(Icons.Rounded.PlayArrow, null, tint = accent)
        }
    }
}

@Composable
private fun UtilityToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color.White.copy(alpha = 0.62f), fontSize = 11.5.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = omniBeatGlassSafeColor(Color(0xFF4ADE80)))
        )
    }
}

private fun formatUtilityClock(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0L) "%d:%02d:%02d".format(hrs, mins, secs) else "%d:%02d".format(mins, secs)
}
