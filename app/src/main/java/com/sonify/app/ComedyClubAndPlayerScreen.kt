@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as ComposeRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

// =========================================================================
// 1. CONTROLLERS (COMEDY CLUB HUB + COMEDY NOW PLAYING SCREEN)
// =========================================================================
object ComedyClubController {
    private val _isHubOpen = MutableStateFlow(false)
    val isHubOpen: StateFlow<Boolean> = _isHubOpen.asStateFlow()

    private val _isPlayerOpen = MutableStateFlow(false)
    val isPlayerOpen: StateFlow<Boolean> = _isPlayerOpen.asStateFlow()

    private val _isActiveComedySession = MutableStateFlow(false)
    val isActiveComedySession: StateFlow<Boolean> = _isActiveComedySession.asStateFlow()

    private val _activeHostTag = MutableStateFlow<String?>(null)
    val sessionTrackIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile private var vmRef: WeakReference<AppViewModel>? = null
    @Volatile private var bypassStandardOnceTrackId: String? = null
    private val autoHostSeq = AtomicInteger(0)

    fun nextAutoHostTag(): String = "cmd_auto_${autoHostSeq.incrementAndGet()}"

    fun attachViewModel(vm: AppViewModel) {
        vmRef = WeakReference(vm)
    }

    fun getAttachedViewModel(): AppViewModel? = vmRef?.get()

    fun openHub() {
        _isHubOpen.value = true
    }

    fun closeHub() {
        _isHubOpen.value = false
    }

    fun activateComedySession(trackIds: Collection<String>) {
        trackIds.forEach { id -> if (id.isNotBlank()) sessionTrackIds.add(id) }
        _isActiveComedySession.value = true
    }

    fun clearSession() {
        _isActiveComedySession.value = false
        sessionTrackIds.clear()
        bypassStandardOnceTrackId = null
        _isPlayerOpen.value = false
    }

    fun openPlayer() {
        bypassStandardOnceTrackId = null
        _isPlayerOpen.value = true
    }

    fun closePlayer() {
        _isPlayerOpen.value = false
    }

    fun closeAllOverlays() {
        _isHubOpen.value = false
        _isPlayerOpen.value = false
    }

    fun shouldHandleNowPlaying(track: Track): Boolean {
        if (bypassStandardOnceTrackId == track.id) {
            bypassStandardOnceTrackId = null
            return false
        }
        return _isActiveComedySession.value &&
            (track.id in sessionTrackIds || SonifyComedyHub.isComedyTrack(track.id))
    }

    fun openStandardPlayerOnce(vm: AppViewModel) {
        val curId = vm.uiState.value.currentTrack?.id
        bypassStandardOnceTrackId = curId
        _isPlayerOpen.value = false
        _isHubOpen.value = false
        vm.setShowNowPlaying(true)
    }

    internal fun claimHost(tag: String): Boolean {
        val cur = _activeHostTag.value
        if (cur == null || cur == tag) {
            _activeHostTag.value = tag
            return true
        }
        return false
    }

    internal fun releaseHost(tag: String) {
        if (_activeHostTag.value == tag) _activeHostTag.value = null
    }
}

// =========================================================================
// 2. REAL PCM COMEDY CLUB SOUNDBOARD ENGINE (100% REAL WORKING AUDIO!)
// Synthesizes crisp comedy SFX directly into Android AudioTrack (0 external files needed!)
// =========================================================================
enum class ComedySfxType(val labelHe: String, val labelEn: String, val badgeHe: String, val accentHex: Long) {
    BADUM_TSS("בא-דאם-טס!", "Ba-Dum-Tss!", "תופים", 0xFFF59E0BL),
    APPLAUSE("מחיאות כפיים", "Applause", "קהל", 0xFF10B981L),
    LAUGH("צחוק קהל", "Audience Laugh", "צחוק", 0xFFEC4899L),
    CRICKETS("צרצרים...", "Crickets...", "יבש", 0xFF38BDF8L),
    SAD_TROMBONE("טרומבון פספוס", "Sad Trombone", "ווא-ווא", 0xFFA855F7L),
    CLUB_HORN("צופר במה!", "Club Airhorn", "הייפ", 0xFFEF4444L)
}

object ComedyClubSoundboardEngine {
    private val sfxScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val SAMPLE_RATE = 22050

    fun playSfx(type: ComedySfxType) {
        sfxScope.launch {
            runCatching {
                val pcm = when (type) {
                    ComedySfxType.BADUM_TSS -> synthBaDumTss()
                    ComedySfxType.APPLAUSE -> synthApplause()
                    ComedySfxType.LAUGH -> synthAudienceLaugh()
                    ComedySfxType.CRICKETS -> synthCrickets()
                    ComedySfxType.SAD_TROMBONE -> synthSadTrombone()
                    ComedySfxType.CLUB_HORN -> synthClubHorn()
                }
                playPcm(pcm)
            }
        }
    }

    private fun playPcm(samples: ShortArray) {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(samples.size * 2)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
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
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(maxOf(minBuf, samples.size * 2))
            .build()
        try {
            track.write(samples, 0, samples.size)
            track.play()
            val durMs = ((samples.size * 1000L) / SAMPLE_RATE) + 80L
            Thread.sleep(durMs)
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private fun synthBaDumTss(): ShortArray {
        val total = (SAMPLE_RATE * 1.15).toInt()
        val out = ShortArray(total)
        val rnd = Random(42)
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            var v = 0.0
            // Hit 1: Tom "Ba" at 0.00s
            if (t in 0.0..0.18) {
                val dt = t
                val f = 145.0 * exp(-dt * 5.0) + 62.0
                v += sin(2.0 * PI * f * dt) * exp(-dt * 18.0) * 0.85
            }
            // Hit 2: Snare "Dum" at 0.20s
            if (t in 0.20..0.44) {
                val dt = t - 0.20
                val tone = sin(2.0 * PI * (185.0 * exp(-dt * 6.0) + 85.0) * dt) * exp(-dt * 16.0)
                val noise = (rnd.nextDouble() * 2.0 - 1.0) * exp(-dt * 22.0) * 0.55
                v += (tone * 0.65 + noise) * 0.90
            }
            // Hit 3: Crash Cymbal "Tss!" at 0.42s
            if (t >= 0.42) {
                val dt = t - 0.42
                val n = (rnd.nextDouble() * 2.0 - 1.0)
                val shimmer = sin(2.0 * PI * 3200.0 * dt) * 0.25 + sin(2.0 * PI * 4750.0 * dt) * 0.25
                v += (n * 0.7 + shimmer) * exp(-dt * 4.5) * 0.72
            }
            out[i] = (v.coerceIn(-1.0, 1.0) * 28000.0).toInt().toShort()
        }
        return out
    }

    private fun synthApplause(): ShortArray {
        val total = (SAMPLE_RATE * 1.65).toInt()
        val out = ShortArray(total)
        val rnd = Random(7)
        var prev = 0.0
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val env = when {
                t < 0.25 -> t / 0.25
                t < 1.15 -> 1.0
                else -> ((1.65 - t) / 0.50).coerceAtLeast(0.0)
            }
            val clapPulse = 0.55 + 0.45 * abs(sin(2.0 * PI * 9.5 * t) * sin(2.0 * PI * 14.3 * t + 0.7))
            val white = rnd.nextDouble() * 2.0 - 1.0
            val hp = white - prev * 0.62
            prev = white
            val v = hp * env * clapPulse * 0.62
            out[i] = (v.coerceIn(-1.0, 1.0) * 26000.0).toInt().toShort()
        }
        return out
    }

    private fun synthAudienceLaugh(): ShortArray {
        val total = (SAMPLE_RATE * 1.50).toInt()
        val out = ShortArray(total)
        val rnd = Random(99)
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val burst = (0.5 + 0.5 * sin(2.0 * PI * 5.2 * t - PI / 2.0)).let { it * it }
            val env = (1.0 - (t / 1.50)).coerceIn(0.0, 1.0) * (t / 0.12).coerceAtMost(1.0)
            val pitch = 260.0 + 55.0 * sin(2.0 * PI * 5.2 * t)
            val formant = sin(2.0 * PI * pitch * t) * 0.45 +
                sin(2.0 * PI * (pitch * 2.01) * t) * 0.30 +
                sin(2.0 * PI * (pitch * 3.03) * t) * 0.15
            val breath = (rnd.nextDouble() * 2.0 - 1.0) * 0.28
            val v = (formant + breath) * burst * env * 0.72
            out[i] = (v.coerceIn(-1.0, 1.0) * 27000.0).toInt().toShort()
        }
        return out
    }

    private fun synthCrickets(): ShortArray {
        val total = (SAMPLE_RATE * 1.60).toInt()
        val out = ShortArray(total)
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val cycle = t % 0.55
            val active = cycle < 0.24
            val pulse = if (active) (0.5 + 0.5 * sin(2.0 * PI * 28.0 * cycle)) else 0.0
            val carrier = sin(2.0 * PI * 4250.0 * t) * 0.65 + sin(2.0 * PI * 4320.0 * t) * 0.35
            val v = carrier * pulse * 0.55
            out[i] = (v.coerceIn(-1.0, 1.0) * 25000.0).toInt().toShort()
        }
        return out
    }

    private fun synthSadTrombone(): ShortArray {
        val total = (SAMPLE_RATE * 1.85).toInt()
        val out = ShortArray(total)
        val notes = listOf(
            Triple(0.00, 0.38, 293.66), // D4
            Triple(0.40, 0.78, 277.18), // C#4
            Triple(0.80, 1.18, 261.63), // C4
            Triple(1.20, 1.82, 246.94)  // B3 with slide down
        )
        var phase = 0.0
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val active = notes.firstOrNull { t >= it.first && t <= it.second }
            val v = if (active != null) {
                val dt = t - active.first
                val dur = active.second - active.first
                val isLast = active.first > 1.1
                val freq = if (isLast) active.third * (1.0 - 0.09 * (dt / dur)) + 3.5 * sin(2.0 * PI * 6.0 * dt)
                else active.third
                phase += 2.0 * PI * freq / SAMPLE_RATE
                val env = (dt / 0.04).coerceAtMost(1.0) * ((dur - dt) / 0.07).coerceIn(0.0, 1.0)
                val brass = sin(phase) * 0.55 + sin(phase * 2.0) * 0.28 + sin(phase * 3.0) * 0.14
                brass * env * 0.80
            } else 0.0
            out[i] = (v.coerceIn(-1.0, 1.0) * 28000.0).toInt().toShort()
        }
        return out
    }

    private fun synthClubHorn(): ShortArray {
        val total = (SAMPLE_RATE * 0.95).toInt()
        val out = ShortArray(total)
        val bursts = listOf(0.00 to 0.14, 0.18 to 0.32, 0.36 to 0.90)
        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val b = bursts.firstOrNull { t >= it.first && t <= it.second }
            val v = if (b != null) {
                val dt = t - b.first
                val dur = b.second - b.first
                val env = (dt / 0.015).coerceAtMost(1.0) * ((dur - dt) / 0.04).coerceIn(0.0, 1.0)
                val h = sin(2.0 * PI * 440.0 * t) * 0.40 +
                    sin(2.0 * PI * 554.37 * t) * 0.30 +
                    sin(2.0 * PI * 659.25 * t) * 0.20 +
                    sin(2.0 * PI * 880.0 * t) * 0.15
                h * env * 0.82
            } else 0.0
            out[i] = (v.coerceIn(-1.0, 1.0) * 27000.0).toInt().toShort()
        }
        return out
    }
}

// =========================================================================
// 3. PERSISTENT LAUGH COUNTER + PUNCHLINE BOOKMARKS + VOICE CLARITY EQ STATE
// =========================================================================
data class ComedyPunchlineBookmark(
    val id: String,
    val trackId: String,
    val trackTitle: String,
    val comedian: String,
    val positionMs: Long,
    val note: String,
    val savedAtMs: Long
)

data class ComedySessionUiState(
    val totalLaughs: Int = 0,
    val trackLaughs: Map<String, Int> = emptyMap(),
    val bookmarks: List<ComedyPunchlineBookmark> = emptyList(),
    val voiceClarityOn: Boolean = false
)

object ComedySessionStore {
    private const val PREF_NAME = "sonify_comedy_club_v1"

    private val _state = MutableStateFlow(ComedySessionUiState())
    val state: StateFlow<ComedySessionUiState> = _state.asStateFlow()

    @Volatile private var loaded = false
    @Volatile private var prevEqEnabled: Boolean = false
    @Volatile private var prevEqBands: List<Int> = List(10) { 0 }

    // Dedicated stand-up microphone vocal clarity EQ: cuts low room rumble, boosts 1kHz–4kHz speech presence!
    private val standupVoiceEqBands = listOf(-4, -3, -1, 1, 3, 5, 5, 3, 1, -1)

    fun ensureLoaded(context: Context) {
        if (loaded) return
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val total = sp.getInt("total_laughs", 0)
        val rawPins = sp.getString("punchline_bookmarks", "[]") ?: "[]"
        val pins = runCatching {
            val arr = JSONArray(rawPins)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ComedyPunchlineBookmark(
                            id = o.optString("id"),
                            trackId = o.optString("trackId"),
                            trackTitle = o.optString("trackTitle"),
                            comedian = o.optString("comedian"),
                            positionMs = o.optLong("positionMs", 0L),
                            note = o.optString("note"),
                            savedAtMs = o.optLong("savedAtMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
        _state.update { it.copy(totalLaughs = total, bookmarks = pins) }
        loaded = true
    }

    fun recordLaughAndBookmark(context: Context, track: Track, posMs: Long, customNote: String = "") {
        ensureLoaded(context)
        val cur = _state.value
        val nextTotal = cur.totalLaughs + 1
        val nextTrackMap = cur.trackLaughs.toMutableMap().apply {
            this[track.id] = (this[track.id] ?: 0) + 1
        }
        val pin = ComedyPunchlineBookmark(
            id = "pl_${System.currentTimeMillis()}_${track.id.take(6)}",
            trackId = track.id,
            trackTitle = track.title,
            comedian = track.artist,
            positionMs = posMs.coerceAtLeast(0L),
            note = customNote.trim(),
            savedAtMs = System.currentTimeMillis()
        )
        // Avoid spamming bookmarks within 4s of the previous one unless a custom note was entered
        val duplicateNear = customNote.isBlank() && cur.bookmarks.any {
            it.trackId == track.id && abs(it.positionMs - posMs) < 4_000L
        }
        val nextPins = if (duplicateNear) cur.bookmarks else (listOf(pin) + cur.bookmarks).take(60)
        _state.update {
            it.copy(
                totalLaughs = nextTotal,
                trackLaughs = nextTrackMap,
                bookmarks = nextPins
            )
        }
        persist(context, nextTotal, nextPins)
    }

    fun deleteBookmark(context: Context, bookmarkId: String) {
        ensureLoaded(context)
        val nextPins = _state.value.bookmarks.filterNot { it.id == bookmarkId }
        _state.update { it.copy(bookmarks = nextPins) }
        persist(context, _state.value.totalLaughs, nextPins)
    }

    fun toggleVoiceClarityEq(vm: AppViewModel, isEn: Boolean) {
        val turningOn = !_state.value.voiceClarityOn
        val curSettings = vm.uiState.value.settings
        if (turningOn) {
            prevEqEnabled = curSettings.eqEnabled
            prevEqBands = curSettings.eqBands
            vm.updateSettings(curSettings.copy(eqEnabled = true, eqBands = standupVoiceEqBands))
            _state.update { it.copy(voiceClarityOn = true) }
            vm.notifyStatus(if (isEn) "Stand-Up Voice Clarity ON" else "שיפור קול סטנדאפ הופעל")
        } else {
            vm.updateSettings(curSettings.copy(eqEnabled = prevEqEnabled, eqBands = prevEqBands))
            _state.update { it.copy(voiceClarityOn = false) }
            vm.notifyStatus(if (isEn) "Stand-Up Voice Clarity OFF" else "שיפור קול סטנדאפ כובה")
        }
    }

    private fun persist(context: Context, total: Int, pins: List<ComedyPunchlineBookmark>) {
        val arr = JSONArray()
        pins.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("trackId", p.trackId)
                    put("trackTitle", p.trackTitle)
                    put("comedian", p.comedian)
                    put("positionMs", p.positionMs)
                    put("note", p.note)
                    put("savedAtMs", p.savedAtMs)
                }
            )
        }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt("total_laughs", total)
            .putString("punchline_bookmarks", arr.toString())
            .apply()
    }
}

// =========================================================================
// 4. GLOBAL HOSTS FOR COMEDY CLUB HUB + COMEDY PLAYER
// =========================================================================
@Composable
fun ComedyClubHost(
    vm: AppViewModel,
    state: UiState,
    hostTag: String
) {
    val isHubOpen by ComedyClubController.isHubOpen.collectAsState()
    val isPlayerOpen by ComedyClubController.isPlayerOpen.collectAsState()
    val track = state.currentTrack
    val needHost = isHubOpen || (isPlayerOpen && track != null)

    DisposableEffect(hostTag, needHost) {
        if (needHost) ComedyClubController.claimHost(hostTag)
        onDispose { ComedyClubController.releaseHost(hostTag) }
    }

    if (needHost && ComedyClubController.claimHost(hostTag)) {
        if (isHubOpen) {
            Dialog(
                onDismissRequest = { ComedyClubController.closeHub() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                ComedyClubHubScreen(
                    vm = vm,
                    state = state,
                    onDismiss = { ComedyClubController.closeHub() }
                )
            }
        }
        if (isPlayerOpen && track != null) {
            Dialog(
                onDismissRequest = { ComedyClubController.closePlayer() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                ComedyNowPlayingScreen(
                    vm = vm,
                    state = state,
                    track = track,
                    onDismiss = { ComedyClubController.closePlayer() }
                )
            }
        }
    }
}

@Composable
fun ComedyClubGlobalAutoHost() {
    val isHubOpen by ComedyClubController.isHubOpen.collectAsState()
    val isPlayerOpen by ComedyClubController.isPlayerOpen.collectAsState()
    if (!isHubOpen && !isPlayerOpen) return
    val vm = remember { ComedyClubController.getAttachedViewModel() } ?: return
    val tag = remember { ComedyClubController.nextAutoHostTag() }
    val state by vm.uiState.collectAsState()
    val track = state.currentTrack

    DisposableEffect(tag, isHubOpen, isPlayerOpen) {
        ComedyClubController.claimHost(tag)
        onDispose { ComedyClubController.releaseHost(tag) }
    }

    if (ComedyClubController.claimHost(tag)) {
        if (isHubOpen) {
            Dialog(
                onDismissRequest = { ComedyClubController.closeHub() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                ComedyClubHubScreen(
                    vm = vm,
                    state = state,
                    onDismiss = { ComedyClubController.closeHub() }
                )
            }
        }
        if (isPlayerOpen && track != null) {
            Dialog(
                onDismissRequest = { ComedyClubController.closePlayer() },
                properties = DialogProperties(
                    usePlatformDefaultWidth = false,
                    decorFitsSystemWindows = false
                )
            ) {
                ComedyNowPlayingScreen(
                    vm = vm,
                    state = state,
                    track = track,
                    onDismiss = { ComedyClubController.closePlayer() }
                )
            }
        }
    }
}

// =========================================================================
// 5. SPECIALLY DESIGNED COMEDY CLUB HUB SCREEN (NEON STAGE + MULTI-SOURCE)
// =========================================================================
@Composable
fun ComedyClubHubScreen(
    vm: AppViewModel,
    state: UiState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isEn = state.strings.isEn
    val scope = rememberCoroutineScope()

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var hubData by remember { mutableStateOf<ComedyHubData?>(null) }
    var isLoadingHub by remember { mutableStateOf(true) }
    var jokeIndex by remember { mutableIntStateOf(0) }
    var revealPunchline by remember { mutableStateOf(false) }

    // In-hub Show / Comedian Detail View state
    var openedShowTitle by remember { mutableStateOf<String?>(null) }
    var openedShowSubtitle by remember { mutableStateOf("") }
    var openedShowCover by remember { mutableStateOf("") }
    var openedShowId by remember { mutableStateOf("") }
    var openedShowTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isLoadingShowTracks by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTabIndex, state.settings.offlineMode, isEn) {
        isLoadingHub = true
        val effectiveIdx = if (selectedTabIndex == 0) -1 else selectedTabIndex
        hubData = SonifyComedyHub.loadComedyClubHub(
            subFilterIndex = effectiveIdx,
            settings = state.settings,
            repo = vm.repo,
            forceRefresh = false
        )
        isLoadingHub = false
    }

    fun openComedyShow(playlistId: String, title: String, subtitle: String, coverUrl: String) {
        openedShowId = playlistId
        openedShowTitle = title
        openedShowSubtitle = subtitle
        openedShowCover = coverUrl
        openedShowTracks = emptyList()
        isLoadingShowTracks = true
        scope.launch {
            val loaded = runCatching {
                vm.repo.fetchPlaylistTracks(
                    playlistId = playlistId,
                    maxTracks = 24,
                    fallbackCoverUrl = coverUrl,
                    fallbackArtist = title
                )
            }.getOrDefault(emptyList())
            if (openedShowId == playlistId) {
                openedShowTracks = loaded
                isLoadingShowTracks = false
            }
        }
    }

    fun playComedyTrackAndOpenStage(track: Track, list: List<Track>, showName: String? = null) {
        val cleanList = list.ifEmpty { listOf(track) }
        cleanList.forEach { t ->
            if (!SonifyComedyHub.isComedyTrack(t.id)) {
                SonifyComedyHub.registerComedyTrack(t, sourceBadge = showName ?: if (isEn) "Comedy Club" else "מועדון קומדיה")
            }
        }
        ComedyClubController.activateComedySession(cleanList.map { it.id })
        vm.playTrack(track, cleanList, autoPlay = true)
        ComedyClubController.openPlayer()
    }

    val stageGold = Color(0xFFF59E0B)
    val stageMagenta = Color(0xFFEC4899)
    val stageBg = remember {
        Brush.verticalGradient(
            listOf(
                Color(0xFF2B0E2A),
                Color(0xFF160B1E),
                Color(0xFF0A070F)
            )
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0A070F)) {
        Box(modifier = Modifier.fillMaxSize().background(stageBg)) {
            if (openedShowTitle != null) {
                // IN-HUB DEDICATED COMEDY SHOW / COMEDIAN SET SCREEN
                LazyColumn(
                    modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
                    contentPadding = PaddingValues(bottom = 110.dp)
                ) {
                    item(key = "show_top_bar") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            IconButton(
                                onClick = { openedShowTitle = null },
                                modifier = Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                            ) {
                                Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, null, tint = Color.White)
                            }
                            Text(
                                text = if (isEn) "COMEDY SHOW" else "מופע קומדיה",
                                color = stageGold,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.sp
                            )
                            Spacer(Modifier.size(40.dp))
                        }
                    }

                    item(key = "show_hero") {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(182.dp)
                                    .clip(RoundedCornerShape(22.dp))
                                    .border(2.dp, stageGold.copy(alpha = 0.7f), RoundedCornerShape(22.dp))
                            ) {
                                ArtworkImage(openedShowCover, openedShowTitle, Modifier.fillMaxSize(), targetSizePx = 360)
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = openedShowTitle.orEmpty(),
                                color = Color.White,
                                fontSize = 21.sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                            if (openedShowSubtitle.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(openedShowSubtitle, color = Color.White.copy(alpha = 0.70f), fontSize = 12.5.sp, textAlign = TextAlign.Center)
                            }
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = {
                                        openedShowTracks.firstOrNull()?.let { first ->
                                            playComedyTrackAndOpenStage(first, openedShowTracks, openedShowTitle)
                                        }
                                    },
                                    enabled = openedShowTracks.isNotEmpty(),
                                    colors = ButtonDefaults.buttonColors(containerColor = stageGold, contentColor = Color.Black),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.height(46.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(22.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (isEn) "Play Set" else "נגן מופע", fontWeight = FontWeight.ExtraBold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (openedShowTracks.isNotEmpty()) {
                                            val sh = openedShowTracks.shuffled()
                                            playComedyTrackAndOpenStage(sh.first(), sh, openedShowTitle)
                                        }
                                    },
                                    enabled = openedShowTracks.isNotEmpty(),
                                    border = BorderStroke(1.dp, stageMagenta.copy(alpha = 0.75f)),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.height(46.dp)
                                ) {
                                    Icon(Icons.Rounded.Shuffle, null, tint = stageMagenta, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (isEn) "Shuffle" else "ערבב", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }

                    if (isLoadingShowTracks) {
                        item(key = "show_loading") {
                            Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = stageGold)
                            }
                        }
                    } else if (openedShowTracks.isEmpty()) {
                        item(key = "show_empty") {
                            Text(
                                text = if (isEn) "No episodes or clips found for this show right now." else "לא נמצאו קטעים או פרקים זמינים כרגע.",
                                color = Color.White.copy(alpha = 0.65f),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(24.dp)
                            )
                        }
                    } else {
                        itemsIndexed(openedShowTracks, key = { idx, t -> "csh_${idx}_${t.id}" }) { idx, trk ->
                            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                                TrackRowItem(
                                    track = trk,
                                    isOffline = trk.id in state.offlineTrackIds,
                                    isDownloading = trk.id in state.downloadingIds,
                                    downloadPct = state.downloadProgress[trk.id],
                                    isPlayingCurrent = state.currentTrack?.id == trk.id,
                                    isAudioPlaying = state.isPlaying,
                                    indexNumber = idx + 1,
                                    onClick = { playComedyTrackAndOpenStage(trk, openedShowTracks, openedShowTitle) },
                                    onDownloadClick = { vm.downloadOffline(trk) },
                                    onMoreClick = { vm.openTrackOptions(trk) },
                                    isLiked = state.likedTracks.any { it.id == trk.id },
                                    onLikeClick = { vm.toggleLike(trk) }
                                )
                            }
                        }
                    }
                }
            } else {
                // MAIN COMEDY CLUB STAGE HUB SCREEN
                val data = hubData
                LazyColumn(
                    modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
                    contentPadding = PaddingValues(bottom = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. NEON STAGE TOP BAR + HERO MARQUEE
                    item(key = "cmd_hero_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                IconButton(
                                    onClick = onDismiss,
                                    modifier = Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.11f))
                                ) {
                                    Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, null, tint = Color.White)
                                }

                                Surface(
                                    color = stageMagenta.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, stageGold.copy(alpha = 0.7f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Rounded.Mic, null, tint = stageGold, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = if (isEn) "SONIFY COMEDY CLUB" else "מועדון הקומדיה • לייב",
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Black,
                                            letterSpacing = 0.7.sp
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    IconButton(
                                        onClick = {
                                            SonifyComedyHub.clearHubCache()
                                            scope.launch {
                                                isLoadingHub = true
                                                val eff = if (selectedTabIndex == 0) -1 else selectedTabIndex
                                                hubData = SonifyComedyHub.loadComedyClubHub(eff, state.settings, vm.repo, forceRefresh = true)
                                                isLoadingHub = false
                                            }
                                        },
                                        modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                                    ) {
                                        Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                    }
                                    IconButton(
                                        onClick = {
                                            val shareUrl = "sonify://category/Comedy"
                                            runCatching {
                                                context.startActivity(
                                                    Intent.createChooser(
                                                        Intent(Intent.ACTION_SEND).apply {
                                                            type = "text/plain"
                                                            putExtra(Intent.EXTRA_TEXT, "Sonify Comedy Club: $shareUrl")
                                                        },
                                                        if (isEn) "Share Comedy Club" else "שתף מועדון קומדיה"
                                                    )
                                                )
                                            }
                                        },
                                        modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                                    ) {
                                        Icon(Icons.Rounded.Share, null, tint = Color.White, modifier = Modifier.size(19.dp))
                                    }
                                }
                            }

                            // Stage Marquee Hero Card with Surprise Comedy Roulette button!
                            Surface(
                                color = Color.White.copy(alpha = 0.06f),
                                shape = RoundedCornerShape(24.dp),
                                border = BorderStroke(1.2.dp, Brush.linearGradient(listOf(stageGold, stageMagenta))),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            Brush.linearGradient(
                                                listOf(
                                                    stageMagenta.copy(alpha = 0.28f),
                                                    stageGold.copy(alpha = 0.16f),
                                                    Color(0xFF170B22)
                                                )
                                            )
                                        )
                                        .padding(18.dp)
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = if (isEn) "Comedy & Stand-Up Stage" else "קומדיה וסטנדאפ",
                                            color = Color.White,
                                            fontSize = 27.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                        Text(
                                            text = if (isEn) {
                                                "Apple Comedy RSS • Comedy Central • Dry Bar • Israeli Stand-Up & Archive Classics"
                                            } else {
                                                "סטנדאפ ישראלי • Apple Comedy RSS • Comedy Central • Dry Bar • מערכונים וקלאסיקות"
                                            },
                                            color = Color.White.copy(alpha = 0.78f),
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    val clips = data?.featuredClips.orEmpty()
                                                    if (clips.isNotEmpty()) {
                                                        val sh = clips.shuffled()
                                                        playComedyTrackAndOpenStage(sh.first(), sh)
                                                    } else {
                                                        vm.notifyStatus(if (isEn) "Loading comedy stage..." else "טוען קטעי קומדיה...")
                                                    }
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = stageGold, contentColor = Color.Black),
                                                shape = RoundedCornerShape(50),
                                                modifier = Modifier.height(42.dp)
                                            ) {
                                                Icon(Icons.Rounded.Casino, null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    text = if (isEn) "Surprise Laugh!" else "הפתע אותי בקטע מצחיק!",
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 12.5.sp
                                                )
                                            }
                                            if (state.currentTrack != null && ComedyClubController.isActiveComedySession.value) {
                                                OutlinedButton(
                                                    onClick = { ComedyClubController.openPlayer() },
                                                    border = BorderStroke(1.dp, stageGold),
                                                    shape = RoundedCornerShape(50),
                                                    modifier = Modifier.height(42.dp)
                                                ) {
                                                    Icon(Icons.Rounded.GraphicEq, null, tint = stageGold, modifier = Modifier.size(17.dp))
                                                    Spacer(Modifier.width(5.dp))
                                                    Text(if (isEn) "Stage Player" else "לנגן הבמה", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 2. SUB-CATEGORY FILTER PILLS
                    item(key = "cmd_sub_tabs") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(SonifyComedyHub.subTabs) { idx, tab ->
                                val sel = selectedTabIndex == idx
                                Surface(
                                    color = if (sel) stageGold else Color.White.copy(alpha = 0.09f),
                                    shape = RoundedCornerShape(50),
                                    border = if (sel) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { selectedTabIndex = idx }
                                ) {
                                    Text(
                                        text = if (isEn) tab.labelEn else tab.labelHe,
                                        color = if (sel) Color.Black else Color.White,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 3. INTERACTIVE STAGE JOKE CARD ("בדיחת הבמה")
                    item(key = "cmd_joke_card") {
                        val joke = SonifyComedyHub.stageJokes[jokeIndex % SonifyComedyHub.stageJokes.size]
                        Surface(
                            color = Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(20.dp),
                            border = BorderStroke(1.dp, stageMagenta.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .animateContentSize()
                                .clickable { revealPunchline = !revealPunchline }
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Rounded.AutoAwesome, null, tint = stageGold, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = if (isEn) "Stage Joke" else "בדיחת הבמה",
                                            color = stageGold,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = if (revealPunchline) (if (isEn) "Hide" else "הסתר") else (if (isEn) "Reveal Punchline" else "גלה פאנץ'!"),
                                            color = stageMagenta,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(stageMagenta.copy(alpha = 0.16f))
                                                .clickable {
                                                    revealPunchline = !revealPunchline
                                                    if (revealPunchline) ComedyClubSoundboardEngine.playSfx(ComedySfxType.BADUM_TSS)
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                        Text(
                                            text = if (isEn) "Next" else "עוד בדיחה",
                                            color = Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(Color.White.copy(alpha = 0.12f))
                                                .clickable {
                                                    jokeIndex = (jokeIndex + 1) % SonifyComedyHub.stageJokes.size
                                                    revealPunchline = false
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = if (isEn) joke.setupEn else joke.setupHe,
                                    color = Color.White,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 19.sp
                                )
                                if (revealPunchline) {
                                    Text(
                                        text = if (isEn) joke.punchlineEn else joke.punchlineHe,
                                        color = stageGold,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        lineHeight = 19.sp
                                    )
                                }
                            }
                        }
                    }

                    // 4. FEATURED COMEDIANS SPOTLIGHT CAROUSEL
                    val spotlights = data?.spotlights.orEmpty()
                    if (spotlights.isNotEmpty()) {
                        item(key = "cmd_comedians_row") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (isEn) "Headliners on Stage" else "סטנדאפיסטים וכוכבים על הבמה",
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(spotlights, key = { "com_${it.id}" }) { com ->
                                        val comName = if (isEn) com.nameEn else com.nameHe
                                        val comTag = if (isEn) com.tagEn else com.tagHe
                                        Column(
                                            modifier = Modifier
                                                .width(88.dp)
                                                .clickable {
                                                    val plId = SonifyComedyHub.getComedianPlaylistId(com)
                                                    openComedyShow(plId, comName, comTag, com.avatarUrl)
                                                },
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(78.dp)
                                                    .clip(CircleShape)
                                                    .border(2.dp, Color(com.accentHex), CircleShape)
                                            ) {
                                                ArtistPortraitCircle(
                                                    artistName = comName,
                                                    portraitUrl = com.avatarUrl,
                                                    size = 78.dp,
                                                    targetSizePx = 180
                                                )
                                            }
                                            Spacer(Modifier.height(5.dp))
                                            Text(comName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(comTag, color = Color(com.accentHex), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (isLoadingHub && data == null) {
                        item(key = "cmd_hub_loading") {
                            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(color = stageGold)
                            }
                        }
                    }

                    // 5. ISRAELI STAND-UP & SKETCHES SHELF
                    val ilShows = data?.israeliStandupShows.orEmpty()
                    if (ilShows.isNotEmpty()) {
                        item(key = "cmd_shelf_il") {
                            ComedyShowShelf(
                                title = if (isEn) "Israeli Stand-Up & Satire Sets" else "סטנדאפ ומערכונים ישראליים נבחרים",
                                shows = ilShows,
                                accent = stageGold,
                                onOpenShow = { card -> openComedyShow(card.playlistId, card.title, card.subtitle, card.artworkUrl) }
                            )
                        }
                    }

                    // 6. APPLE COMEDY PODCASTS (DIRECT RSS MP3)
                    val rssPods = data?.comedyPodcastsRss.orEmpty()
                    if (rssPods.isNotEmpty()) {
                        item(key = "cmd_shelf_rss") {
                            ComedyShowShelf(
                                title = if (isEn) "Top Comedy Podcasts (Direct RSS)" else "פודקאסטים מצחיקים מובילים • Apple Comedy (RSS)",
                                shows = rssPods,
                                accent = stageMagenta,
                                onOpenShow = { card -> openComedyShow(card.playlistId, card.title, card.subtitle, card.artworkUrl) }
                            )
                        }
                    }

                    // 7. GLOBAL COMEDY CLUBS (COMEDY CENTRAL / DRY BAR / LAUGH FACTORY)
                    val globalClubs = data?.globalClubShows.orEmpty()
                    if (globalClubs.isNotEmpty()) {
                        item(key = "cmd_shelf_global") {
                            ComedyShowShelf(
                                title = if (isEn) "Famous Comedy Clubs (Comedy Central / Dry Bar)" else "מועדוני קומדיה עולמיים (Comedy Central / Dry Bar)",
                                shows = globalClubs,
                                accent = Color(0xFF38BDF8),
                                onOpenShow = { card -> openComedyShow(card.playlistId, card.title, card.subtitle, card.artworkUrl) }
                            )
                        }
                    }

                    // 8. ARCHIVE.ORG CLASSIC COMEDY RADIO
                    val classics = data?.archiveClassics.orEmpty()
                    if (classics.isNotEmpty()) {
                        item(key = "cmd_shelf_archive") {
                            ComedyShowShelf(
                                title = if (isEn) "Classic Comedy & Radio Archives (Archive.org)" else "קלאסיקות קומדיה ורדיו (Archive.org)",
                                shows = classics,
                                accent = Color(0xFF4ADE80),
                                onOpenShow = { card -> openComedyShow(card.playlistId, card.title, card.subtitle, card.artworkUrl) }
                            )
                        }
                    }

                    // 9. FEATURED PLAY-NOW COMEDY CLIPS
                    val clips = data?.featuredClips.orEmpty()
                    if (clips.isNotEmpty()) {
                        item(key = "cmd_clips_hdr") {
                            Text(
                                text = if (isEn) "Hot Stand-Up Clips • Tap to Laugh" else "קטעי סטנדאפ וקומדיה חמים • לחץ להפעלה",
                                color = Color.White,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                        itemsIndexed(clips, key = { idx, t -> "cmdclip_${idx}_${t.id}" }) { _, trk ->
                            Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                                TrackRowItem(
                                    track = trk,
                                    isOffline = trk.id in state.offlineTrackIds,
                                    isDownloading = trk.id in state.downloadingIds,
                                    downloadPct = state.downloadProgress[trk.id],
                                    isPlayingCurrent = state.currentTrack?.id == trk.id,
                                    isAudioPlaying = state.isPlaying,
                                    onClick = { playComedyTrackAndOpenStage(trk, clips) },
                                    onDownloadClick = { vm.downloadOffline(trk) },
                                    onMoreClick = { vm.openTrackOptions(trk) },
                                    isLiked = state.likedTracks.any { it.id == trk.id },
                                    onLikeClick = { vm.toggleLike(trk) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ComedyShowShelf(
    title: String,
    shows: List<ComedyShowCard>,
    accent: Color,
    onOpenShow: (ComedyShowCard) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 17.5.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(shows, key = { "cshow_${it.playlistId}" }) { card ->
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                    modifier = Modifier
                        .width(158.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onOpenShow(card) }
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Box(modifier = Modifier.size(142.dp).clip(RoundedCornerShape(13.dp))) {
                            ArtworkImage(card.artworkUrl, card.title, Modifier.fillMaxSize(), targetSizePx = 260)
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(Color.Black.copy(alpha = 0.72f))
                                    .border(0.8.dp, accent.copy(alpha = 0.75f), RoundedCornerShape(50))
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(card.sourceTag, color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Text(card.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
                        Spacer(Modifier.height(2.dp))
                        Text(card.subtitle, color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

// =========================================================================
// 6. SPECIAL COMEDY STAGE NOW PLAYING SCREEN (ALL SYSTEMS WORKING!)
// =========================================================================
@Composable
fun ComedyNowPlayingScreen(
    vm: AppViewModel,
    state: UiState,
    track: Track,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isEn = state.strings.isEn
    val session by ComedySessionStore.state.collectAsState()

    LaunchedEffect(Unit) {
        ComedySessionStore.ensureLoaded(context)
    }

    val comedyMeta = remember(track.id) { SonifyComedyHub.getTrackMeta(track.id) }
    val isDirectAudioOnly = SonifyComedyHub.isDirectComedyTrack(track)
    val canWatchVideo = !isDirectAudioOnly && track.source == StreamSource.YOUTUBE && !state.settings.offlineMode

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Soundboard & Laughs, 1 = Punchlines, 2 = Lineup Queue
    var customPunchlineNote by remember { mutableStateOf("") }
    var lastPlayedSfx by remember { mutableStateOf<ComedySfxType?>(null) }

    val durMs = state.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    var draggingSlider by remember(track.id) { mutableStateOf(false) }
    var sliderDragMs by remember(track.id) { mutableFloatStateOf(state.positionMs.toFloat()) }
    val displayPosMs = if (draggingSlider) sliderDragMs.toLong() else state.positionMs.coerceIn(0L, durMs)

    val isLiked = state.likedTracks.any { it.id == track.id }
    val isOffline = track.id in state.offlineTrackIds || track.source == StreamSource.LOCAL
    val isDownloading = track.id in state.downloadingIds
    val downloadPct = state.downloadProgress[track.id]
    val trackLaughCount = session.trackLaughs[track.id] ?: 0

    val stageGold = Color(0xFFF59E0B)
    val stageMagenta = Color(0xFFEC4899)
    val glowScale by rememberInfiniteTransition(label = "cmd_glow").animateFloat(
        initialValue = 0.988f,
        targetValue = 1.018f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), ComposeRepeatMode.Reverse),
        label = "cmd_art_scale"
    )

    val bgBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color(0xFF341033),
                Color(0xFF190B21),
                Color(0xFF0A070F)
            )
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF0A070F)) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. TOP COMEDY STAGE HEADER
            item(key = "cmd_np_top") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.11f))
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(26.dp))
                    }

                    Surface(
                        color = stageMagenta.copy(alpha = 0.20f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, stageGold.copy(alpha = 0.65f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.Mic, null, tint = stageGold, modifier = Modifier.size(15.dp))
                            Text(
                                text = comedyMeta?.sourceBadge ?: if (isEn) "COMEDY STAGE" else "במת הקומדיה",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            color = Color.White.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { ComedyClubController.openStandardPlayerOnce(vm) }
                        ) {
                            Text(
                                text = if (isEn) "Standard" else "נגן רגיל",
                                color = Color.White.copy(alpha = 0.90f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                        IconButton(
                            onClick = { vm.openTrackOptions(track) },
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                        ) {
                            Icon(Icons.Rounded.MoreVert, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            // 2. SPOTLIGHT STAGE ARTWORK + QUICK ACTION CHIPS
            item(key = "cmd_np_hero") {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(26.dp),
                    border = BorderStroke(1.dp, stageGold.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(96.dp)
                                    .scale(if (state.isPlaying && !state.isBusyLoading) glowScale else 1f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .border(2.dp, Brush.linearGradient(listOf(stageGold, stageMagenta)), RoundedCornerShape(20.dp))
                            ) {
                                ArtworkImage(
                                    url = track.artworkUrl,
                                    contentDescription = track.title,
                                    trackId = track.id,
                                    targetSizePx = 320,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(stageGold.copy(alpha = 0.22f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = if (isEn) (comedyMeta?.comedyStyleEn ?: "Stand-Up") else (comedyMeta?.comedyStyleHe ?: "סטנדאפ"),
                                        color = stageGold,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black
                                    )
                                }
                                Text(
                                    text = track.title,
                                    color = Color.White,
                                    fontSize = 17.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 22.sp
                                )
                                Text(
                                    text = track.artist,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Action Chips Row
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Laugh Reaction + Instant Punchline Pin!
                            item(key = "cchip_laugh") {
                                Surface(
                                    color = stageMagenta.copy(alpha = 0.26f),
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, stageMagenta),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            ComedySessionStore.recordLaughAndBookmark(context, track, state.positionMs)
                                            ComedyClubSoundboardEngine.playSfx(ComedySfxType.LAUGH)
                                            vm.notifyStatus(
                                                if (isEn) "Punchline bookmarked at ${formatComedyMs(state.positionMs)}!"
                                                else "רגע קורע נשמר ב-${formatComedyMs(state.positionMs)}!"
                                            )
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.BookmarkAdded, null, tint = stageGold, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = if (isEn) "Funny! ($trackLaughCount)" else "קרע אותי! ($trackLaughCount)",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            }

                            // Watch Stand-Up Video toggle (switches to Standard player in Video Mode seamlessly!)
                            if (canWatchVideo) {
                                item(key = "cchip_vid") {
                                    Surface(
                                        color = if (state.isVideoMode) stageGold.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.10f),
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .clickable {
                                                if (!state.isVideoMode) vm.toggleVideoClipMode()
                                                ComedyClubController.openStandardPlayerOnce(vm)
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(Icons.Rounded.OndemandVideo, null, tint = stageGold, modifier = Modifier.size(15.dp))
                                            Text(
                                                text = if (isEn) "Watch Clip" else "צפה בקליפ",
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }

                            // Like
                            item(key = "cchip_like") {
                                Surface(
                                    color = if (isLiked) Color(0xFF1DB954).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { vm.toggleLike(track) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            null,
                                            tint = if (isLiked) Color(0xFF4ADE80) else Color.White,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(if (isLiked) (if (isEn) "Liked" else "אהוב") else (if (isEn) "Like" else "אהבתי"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            // Download Offline
                            item(key = "cchip_dl") {
                                Surface(
                                    color = if (isOffline) Color(0xFF10B981).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                        if (track.source != StreamSource.LOCAL) vm.downloadOffline(track)
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (isDownloading) {
                                            CircularProgressIndicator(color = stageGold, strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
                                        } else {
                                            Icon(
                                                if (isOffline) Icons.Rounded.DownloadDone else Icons.Rounded.DownloadForOffline,
                                                null,
                                                tint = if (isOffline) Color(0xFF4ADE80) else Color.White,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        Text(
                                            text = when {
                                                isDownloading -> "${downloadPct ?: 0}%"
                                                isOffline -> if (isEn) "Offline" else "באופליין"
                                                else -> if (isEn) "Download" else "הורד"
                                            },
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Sleep Timer Quick Cycle (great for falling asleep to comedy podcasts!)
                            item(key = "cchip_sleep") {
                                val sleepActive = state.sleepMinutesLeft != null || state.sleepEndOfTrack
                                Surface(
                                    color = if (sleepActive) Color(0xFF38BDF8).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                        when {
                                            state.sleepEndOfTrack -> vm.setSleepTimer(0)
                                            state.sleepMinutesLeft == null -> vm.setSleepTimer(15)
                                            state.sleepMinutesLeft == 15 -> vm.setSleepTimer(30)
                                            state.sleepMinutesLeft == 30 -> vm.setSleepEndOfTrack()
                                            else -> vm.setSleepTimer(0)
                                        }
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.Timer, null, tint = if (sleepActive) Color(0xFF38BDF8) else Color.White, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = when {
                                                state.sleepEndOfTrack -> if (isEn) "End of Clip" else "בסוף הקטע"
                                                state.sleepMinutesLeft != null -> "${state.sleepMinutesLeft}m"
                                                else -> if (isEn) "Sleep" else "טיימר"
                                            },
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Share Current Funny Timestamp
                            item(key = "cchip_share") {
                                Surface(
                                    color = Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                                        val link = SonifyShareLinks.trackUrl(track, state.positionMs)
                                        val txt = if (isEn) {
                                            "Listen to this hilarious moment in ${track.title} (${formatComedyMs(state.positionMs)}):\n$link"
                                        } else {
                                            "שמע את הקטע הקורע הזה ב-\"${track.title}\" (${formatComedyMs(state.positionMs)}):\n$link"
                                        }
                                        runCatching {
                                            context.startActivity(
                                                Intent.createChooser(
                                                    Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, txt)
                                                    },
                                                    if (isEn) "Share Funny Moment" else "שתף קטע מצחיק"
                                                )
                                            )
                                        }
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.Share, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                        Text(if (isEn) "Share Joke" else "שתף רגע", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. SCRUBBER + THEATER TRANSPORT + VOICE CLARITY & SPEED
            item(key = "cmd_np_controls") {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column {
                            Slider(
                                value = displayPosMs.toFloat().coerceIn(0f, durMs.toFloat()),
                                onValueChange = {
                                    draggingSlider = true
                                    sliderDragMs = it
                                },
                                onValueChangeFinished = {
                                    draggingSlider = false
                                    vm.seekTo(sliderDragMs.toLong())
                                },
                                valueRange = 0f..durMs.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = stageGold,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                )
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(formatComedyMs(displayPosMs), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                if (state.isBusyLoading) {
                                    Text(if (isEn) "Loading show..." else "טוען מופע...", color = stageGold, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                                Text(formatComedyMs(durMs), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // Main Transport Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { vm.cycleShuffleMode() },
                                modifier = Modifier.size(44.dp).clip(CircleShape).background(if (state.shuffleEnabled) stageGold.copy(alpha = 0.22f) else Color.Transparent)
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, tint = if (state.shuffleEnabled) stageGold else Color.White.copy(alpha = 0.65f), modifier = Modifier.size(22.dp))
                            }

                            IconButton(
                                onClick = { vm.skipPrevious() },
                                modifier = Modifier.size(54.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(32.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .size(74.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(stageGold, stageMagenta)))
                                    .clickable { vm.togglePlayPause() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (state.isBusyLoading) {
                                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
                                } else {
                                    Icon(
                                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        null,
                                        tint = Color.White,
                                        modifier = Modifier.size(40.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { vm.skipNext() },
                                modifier = Modifier.size(54.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.10f))
                            ) {
                                Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(32.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(if (state.repeatMode != RepeatMode.OFF) stageGold.copy(alpha = 0.22f) else Color.Transparent)
                                    .clickable { vm.cycleRepeatMode() },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.Rounded.Sync, null, tint = if (state.repeatMode != RepeatMode.OFF) stageGold else Color.White.copy(alpha = 0.65f), modifier = Modifier.size(21.dp))
                                    if (state.repeatMode == RepeatMode.ONE) {
                                        Text("1", color = stageGold, fontSize = 9.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                        }

                        // Comedy Quick Strip: Missed Joke (-10s), Skip Intro (+30s), Voice Clarity EQ, Refresh Stream
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ComedyControlPill(
                                icon = Icons.Rounded.Replay10,
                                label = if (isEn) "-10s Joke" else "-10ש' בדיחה",
                                active = false,
                                accent = stageGold,
                                modifier = Modifier.weight(1.1f),
                                onClick = { vm.skipByDelta(-10_000L) }
                            )
                            ComedyControlPill(
                                icon = Icons.Rounded.Forward30,
                                label = "+30s",
                                active = false,
                                accent = stageGold,
                                modifier = Modifier.weight(0.85f),
                                onClick = { vm.skipByDelta(30_000L) }
                            )
                            ComedyControlPill(
                                icon = Icons.Rounded.Mic,
                                label = if (isEn) "Clear Voice" else "קול ברור",
                                active = session.voiceClarityOn,
                                accent = stageGold,
                                modifier = Modifier.weight(1.15f),
                                onClick = { ComedySessionStore.toggleVoiceClarityEq(vm, isEn) }
                            )
                            ComedyControlPill(
                                icon = Icons.Rounded.Refresh,
                                label = if (isEn) "Reload" else "רענן",
                                active = false,
                                accent = stageMagenta,
                                modifier = Modifier.weight(0.85f),
                                onClick = { vm.forceReloadCurrentStreamAtPosition(silent = false) }
                            )
                        }

                        // Comedy Podcast / Stand-Up Playback Speed Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isEn) "Speed:" else "מהירות:",
                                color = Color.White.copy(alpha = 0.68f),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            listOf(0.85f, 1.0f, 1.15f, 1.25f, 1.5f).forEach { spd ->
                                val sel = abs(state.settings.playbackSpeed - spd) < 0.03f
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (sel) stageGold else Color.White.copy(alpha = 0.09f))
                                        .clickable {
                                            vm.updateSettings(state.settings.copy(playbackSpeed = spd))
                                            vm.notifyStatus(if (isEn) "Playback speed: ${spd}x" else "מהירות השמעה: ${spd}x")
                                        }
                                        .padding(vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "${spd}x",
                                        color = if (sel) Color.Black else Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. 3-TAB COMEDY DECK SWITCHER
            item(key = "cmd_np_tabs") {
                val trackBookmarksCount = session.bookmarks.count { it.trackId == track.id }
                val tabs = listOf(
                    Triple(0, Icons.Rounded.GraphicEq, if (isEn) "Soundboard" else "סאונדבורד קהל"),
                    Triple(1, Icons.Rounded.BookmarkAdded, if (isEn) "Funny ($trackBookmarksCount)" else "רגעים ($trackBookmarksCount)"),
                    Triple(2, Icons.Rounded.QueueMusic, if (isEn) "Lineup (${state.queue.size})" else "מופע (${state.queue.size})")
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    tabs.forEach { (idx, icon, label) ->
                        val sel = activeTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) stageGold else Color.Transparent)
                                .clickable { activeTab = idx }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(icon, null, tint = if (sel) Color.Black else Color.White, modifier = Modifier.size(15.dp))
                                Text(label, color = if (sel) Color.Black else Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 5. DECK CONTENT
            when (activeTab) {
                0 -> {
                    item(key = "cmd_deck_sfx") {
                        Surface(
                            color = Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = if (isEn) "Live Comedy Club Soundboard" else "סאונדבורד קהל חי (אודיו אמיתי)",
                                            color = Color.White,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        Text(
                                            text = if (isEn) "Total laughs logged: ${session.totalLaughs}" else "סה״כ צחוקים שנשמרו: ${session.totalLaughs}",
                                            color = stageGold,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            ComedySessionStore.recordLaughAndBookmark(context, track, state.positionMs)
                                            ComedyClubSoundboardEngine.playSfx(ComedySfxType.APPLAUSE)
                                            vm.notifyStatus(if (isEn) "Saved laugh at ${formatComedyMs(state.positionMs)}!" else "נשמר רגע מצחיק ב-${formatComedyMs(state.positionMs)}!")
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = stageMagenta, contentColor = Color.White),
                                        shape = RoundedCornerShape(50),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.height(36.dp)
                                    ) {
                                        Text(if (isEn) "+1 Laugh" else "+1 קרע אותי", fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                }

                                // 2x3 Grid of Real Synthesized Comedy SFX Buttons
                                ComedySfxType.entries.chunked(2).forEach { pair ->
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        pair.forEach { sfx ->
                                            val col = Color(sfx.accentHex)
                                            val isLast = lastPlayedSfx == sfx
                                            Surface(
                                                color = col.copy(alpha = if (isLast) 0.30f else 0.16f),
                                                shape = RoundedCornerShape(16.dp),
                                                border = BorderStroke(1.dp, col.copy(alpha = if (isLast) 0.95f else 0.55f)),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(58.dp)
                                                    .clip(RoundedCornerShape(16.dp))
                                                    .clickable {
                                                        lastPlayedSfx = sfx
                                                        ComedyClubSoundboardEngine.playSfx(sfx)
                                                    }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = if (isEn) sfx.labelEn else sfx.labelHe,
                                                            color = Color.White,
                                                            fontSize = 12.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(sfx.badgeHe, color = col, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                    Icon(Icons.Rounded.PlayArrow, null, tint = col, modifier = Modifier.size(20.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                1 -> {
                    item(key = "cmd_deck_pin_input") {
                        Surface(
                            color = Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (isEn) "Save Punchline at ${formatComedyMs(state.positionMs)}" else "שמור פאנץ' ב-${formatComedyMs(state.positionMs)}",
                                    color = stageGold,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = customPunchlineNote,
                                        onValueChange = { customPunchlineNote = it },
                                        placeholder = { Text(if (isEn) "e.g. Best crowd joke..." else "למשל: בדיחה על הטיסה...", fontSize = 12.sp) },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Button(
                                        onClick = {
                                            ComedySessionStore.recordLaughAndBookmark(context, track, state.positionMs, customPunchlineNote)
                                            customPunchlineNote = ""
                                            vm.notifyStatus(if (isEn) "Punchline saved!" else "הפאנץ' נשמר!")
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = stageGold, contentColor = Color.Black),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.height(52.dp)
                                    ) {
                                        Icon(Icons.Rounded.BookmarkAdd, null, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }

                    val trackPins = session.bookmarks.filter { it.trackId == track.id }
                    val shownPins = trackPins.ifEmpty { session.bookmarks.take(10) }
                    if (shownPins.isEmpty()) {
                        item(key = "cmd_pins_empty") {
                            Text(
                                text = if (isEn) "Tap 'Funny!' whenever a joke hits — we'll save the exact second so you can replay or share it!" else "לחץ על 'קרע אותי!' בכל רגע מצחיק — נשמור את השנייה המדויקת כדי שתוכל לחזור אליה או לשתף!",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 12.5.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(18.dp)
                            )
                        }
                    } else {
                        items(shownPins, key = { it.id }) { pin ->
                            val isThisTrack = pin.trackId == track.id
                            Surface(
                                color = Color.White.copy(alpha = 0.06f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        if (isThisTrack) {
                                            vm.seekTo(pin.positionMs)
                                            if (!state.isPlaying) vm.setPlayingExplicit(true)
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(stageGold.copy(alpha = 0.22f))
                                            .padding(horizontal = 9.dp, vertical = 6.dp)
                                    ) {
                                        Text(formatComedyMs(pin.positionMs), color = stageGold, fontSize = 12.sp, fontWeight = FontWeight.Black)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pin.note.ifBlank { if (isEn) "Hilarious Punchline" else "רגע קורע מצחוק" },
                                            color = Color.White,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text("${pin.comedian} • ${pin.trackTitle}", color = Color.White.copy(alpha = 0.62f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    IconButton(
                                        onClick = { ComedySessionStore.deleteBookmark(context, pin.id) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    item(key = "cmd_q_hdr") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(if (isEn) "Comedy Show Lineup" else "ליינאפ המופע", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                            OutlinedButton(
                                onClick = { vm.shuffleUpcomingQueue() },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, stageGold.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, tint = stageGold, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (isEn) "Shuffle Lineup" else "ערבב מופע", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    itemsIndexed(state.queue, key = { idx, t -> "cmdq_${idx}_${t.id}" }) { idx, qTrack ->
                        val isCur = qTrack.id == track.id && idx == state.currentIndex
                        Surface(
                            color = if (isCur) stageGold.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(14.dp),
                            border = if (isCur) BorderStroke(1.dp, stageGold) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { vm.playTrack(qTrack, state.queue, autoPlay = true) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ArtworkImage(qTrack.artworkUrl, qTrack.title, Modifier.size(44.dp), trackId = qTrack.id, targetSizePx = 128)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(qTrack.title, color = if (isCur) stageGold else Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(qTrack.artist, color = Color.White.copy(alpha = 0.68f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (!isCur) {
                                    IconButton(onClick = { vm.removeFromQueue(idx) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    Icon(Icons.Rounded.Mic, null, tint = stageGold, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(22.dp)) }
        }
    }
}

@Composable
private fun ComedyControlPill(
    icon: ImageVector,
    label: String,
    active: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        color = if (active) accent else Color.White.copy(alpha = 0.10f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, tint = if (active) Color.Black else Color.White, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, color = if (active) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun formatComedyMs(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(sec / 60L, sec % 60L)
}
