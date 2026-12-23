@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode as ComposeRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
import java.lang.ref.WeakReference
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt

// =========================================================================
// WORKOUT NOW PLAYING CONTROLLER & GLOBAL HOST BRIDGE
// =========================================================================
object WorkoutPlayerController {
    private val _isOpen = MutableStateFlow(false)
    val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    private val _isActiveWorkoutSession = MutableStateFlow(false)
    val isActiveWorkoutSession: StateFlow<Boolean> = _isActiveWorkoutSession.asStateFlow()

    private val _activeHostTag = MutableStateFlow<String?>(null)
    val sessionTrackIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    @Volatile private var vmRef: WeakReference<AppViewModel>? = null
    @Volatile private var bypassStandardOnceTrackId: String? = null
    private val autoHostSeq = AtomicInteger(0)

    fun nextAutoHostTag(): String = "wrk_auto_${autoHostSeq.incrementAndGet()}"

    fun attachViewModel(vm: AppViewModel) {
        vmRef = WeakReference(vm)
    }

    fun getAttachedViewModel(): AppViewModel? = vmRef?.get()

    fun activateSession(trackIds: Collection<String>) {
        trackIds.forEach { id -> if (id.isNotBlank()) sessionTrackIds.add(id) }
        _isActiveWorkoutSession.value = true
    }

    fun clearSession() {
        _isActiveWorkoutSession.value = false
        sessionTrackIds.clear()
        bypassStandardOnceTrackId = null
        _isOpen.value = false
    }

    fun open() {
        bypassStandardOnceTrackId = null
        _isOpen.value = true
    }

    fun close() {
        _isOpen.value = false
    }

    fun shouldHandleNowPlaying(track: Track): Boolean {
        if (bypassStandardOnceTrackId == track.id) {
            bypassStandardOnceTrackId = null
            return false
        }
        return _isActiveWorkoutSession.value &&
            (track.id in sessionTrackIds || SonifyWorkoutHub.isWorkoutTrack(track.id))
    }

    fun openStandardPlayerOnce(vm: AppViewModel) {
        val curId = vm.uiState.value.currentTrack?.id
        bypassStandardOnceTrackId = curId
        _isOpen.value = false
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
// PERSISTENT WORKOUT ENGINE (STOPWATCH + INTERVAL/REST TIMER + REPS + BASS EQ)
// Runs on a SupervisorJob scope so timers keep working seamlessly even when minimized!
// =========================================================================
enum class WorkoutIntervalMode { HIIT, REST_ONLY }

data class WorkoutLiveEngineState(
    val sessionRunning: Boolean = false,
    val sessionElapsedSec: Int = 0,
    val intervalMode: WorkoutIntervalMode = WorkoutIntervalMode.HIIT,
    val workSec: Int = 45,
    val restSec: Int = 15,
    val totalRounds: Int = 6,
    val currentRound: Int = 1,
    val isWorkPhase: Boolean = true,
    val secondsLeft: Int = 45,
    val timerRunning: Boolean = false,
    val timerFinished: Boolean = false,
    val autoDuckOnRest: Boolean = true,
    val voiceCoachOn: Boolean = true,
    val skipTrackOnWork: Boolean = false,
    val gymBassBoostOn: Boolean = false,
    val keepScreenAwake: Boolean = true,
    val sessionReps: Int = 0,
    val completedSets: Int = 0,
    val todayReps: Int = 0,
    val bestDayReps: Int = 0
)

object WorkoutSessionEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var intervalJob: Job? = null
    private var stopwatchJob: Job? = null

    private val _state = MutableStateFlow(WorkoutLiveEngineState())
    val state: StateFlow<WorkoutLiveEngineState> = _state.asStateFlow()

    @Volatile private var prefsLoaded = false
    @Volatile private var savedWorkVolume: Float = 0.65f
    @Volatile private var isVolumeDucked: Boolean = false
    @Volatile private var prevEqEnabled: Boolean = false
    @Volatile private var prevEqBands: List<Int> = List(10) { 0 }

    private val gymBassEqBands = listOf(6, 5, 4, 2, 0, 1, 2, 3, 4, 3)

    private fun todayDateKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun ensureLoaded(context: Context) {
        if (prefsLoaded) return
        val sp = context.applicationContext.getSharedPreferences("sonify_workout_coach_v1", Context.MODE_PRIVATE)
        val today = todayDateKey()
        val savedDate = sp.getString("reps_date", "")
        val todayCount = if (savedDate == today) sp.getInt("reps_today", 0) else 0
        val bestCount = sp.getInt("reps_best", 0)
        _state.update { it.copy(todayReps = todayCount, bestDayReps = bestCount) }
        prefsLoaded = true
    }

    fun toggleKeepAwake() {
        _state.update { it.copy(keepScreenAwake = !it.keepScreenAwake) }
    }

    fun toggleStopwatch() {
        val next = !_state.value.sessionRunning
        _state.update { it.copy(sessionRunning = next) }
        if (next) startStopwatchLoop() else stopwatchJob?.cancel()
    }

    fun resetStopwatch() {
        stopwatchJob?.cancel()
        _state.update { it.copy(sessionRunning = false, sessionElapsedSec = 0) }
    }

    private fun startStopwatchLoop() {
        if (stopwatchJob?.isActive == true) return
        stopwatchJob = scope.launch {
            while (isActive && _state.value.sessionRunning) {
                delay(1_000L)
                if (_state.value.sessionRunning) {
                    _state.update { it.copy(sessionElapsedSec = it.sessionElapsedSec + 1) }
                }
            }
        }
    }

    fun toggleGymBassBoost(vm: AppViewModel, isEn: Boolean) {
        val turningOn = !_state.value.gymBassBoostOn
        val curSettings = vm.uiState.value.settings
        if (turningOn) {
            prevEqEnabled = curSettings.eqEnabled
            prevEqBands = curSettings.eqBands
            vm.updateSettings(curSettings.copy(eqEnabled = true, eqBands = gymBassEqBands))
            _state.update { it.copy(gymBassBoostOn = true) }
            vm.notifyStatus(if (isEn) "Gym Bass Boost ON" else "בוסט באס לאימון הופעל")
        } else {
            vm.updateSettings(curSettings.copy(eqEnabled = prevEqEnabled, eqBands = prevEqBands))
            _state.update { it.copy(gymBassBoostOn = false) }
            vm.notifyStatus(if (isEn) "Gym Bass Boost OFF" else "בוסט באס לאימון כובה")
        }
    }

    fun addReps(context: Context, delta: Int) {
        ensureLoaded(context)
        val cur = _state.value
        val nextSession = (cur.sessionReps + delta).coerceAtLeast(0)
        val nextToday = (cur.todayReps + delta).coerceAtLeast(0)
        val nextBest = maxOf(cur.bestDayReps, nextToday)
        _state.update {
            it.copy(
                sessionReps = nextSession,
                todayReps = nextToday,
                bestDayReps = nextBest
            )
        }
        if (!cur.sessionRunning && delta > 0) {
            _state.update { it.copy(sessionRunning = true) }
            startStopwatchLoop()
        }
        val sp = context.applicationContext.getSharedPreferences("sonify_workout_coach_v1", Context.MODE_PRIVATE)
        sp.edit()
            .putString("reps_date", todayDateKey())
            .putInt("reps_today", nextToday)
            .putInt("reps_best", nextBest)
            .apply()
    }

    fun resetSessionReps() {
        _state.update { it.copy(sessionReps = 0) }
    }

    fun completeSetAndStartRest(vm: AppViewModel, restSeconds: Int, isEn: Boolean) {
        _state.update {
            it.copy(
                completedSets = it.completedSets + 1,
                sessionRunning = true
            )
        }
        startStopwatchLoop()
        startQuickRestTimer(vm, restSeconds, isEn)
    }

    fun applyIntervalPreset(workSec: Int, restSec: Int, rounds: Int, vm: AppViewModel) {
        intervalJob?.cancel()
        restoreVolumeIfDucked(vm)
        _state.update {
            it.copy(
                intervalMode = WorkoutIntervalMode.HIIT,
                workSec = workSec,
                restSec = restSec,
                totalRounds = rounds,
                currentRound = 1,
                isWorkPhase = true,
                secondsLeft = workSec,
                timerRunning = false,
                timerFinished = false
            )
        }
    }

    fun adjustWorkSec(delta: Int) {
        _state.update {
            if (it.timerRunning) it else {
                val nw = (it.workSec + delta).coerceIn(10, 180)
                it.copy(workSec = nw, secondsLeft = if (it.isWorkPhase && it.intervalMode == WorkoutIntervalMode.HIIT) nw else it.secondsLeft)
            }
        }
    }

    fun adjustRestSec(delta: Int) {
        _state.update {
            if (it.timerRunning) it else {
                val nr = (it.restSec + delta).coerceIn(5, 180)
                it.copy(restSec = nr, secondsLeft = if (!it.isWorkPhase || it.intervalMode == WorkoutIntervalMode.REST_ONLY) nr else it.secondsLeft)
            }
        }
    }

    fun adjustRounds(delta: Int) {
        _state.update {
            if (it.timerRunning) it else it.copy(totalRounds = (it.totalRounds + delta).coerceIn(1, 20))
        }
    }

    fun setAutoDuck(enabled: Boolean, vm: AppViewModel) {
        _state.update { it.copy(autoDuckOnRest = enabled) }
        if (!enabled) restoreVolumeIfDucked(vm)
    }

    fun setVoiceCoach(enabled: Boolean) {
        _state.update { it.copy(voiceCoachOn = enabled) }
    }

    fun setSkipTrackOnWork(enabled: Boolean) {
        _state.update { it.copy(skipTrackOnWork = enabled) }
    }

    fun startQuickRestTimer(vm: AppViewModel, restSeconds: Int, isEn: Boolean) {
        intervalJob?.cancel()
        val safeSec = restSeconds.coerceIn(10, 300)
        _state.update {
            it.copy(
                intervalMode = WorkoutIntervalMode.REST_ONLY,
                restSec = safeSec,
                isWorkPhase = false,
                secondsLeft = safeSec,
                timerRunning = true,
                timerFinished = false,
                sessionRunning = true
            )
        }
        startStopwatchLoop()
        if (_state.value.autoDuckOnRest) duckVolumeForRest(vm)
        playBeep(high = false)
        if (_state.value.voiceCoachOn) {
            vm.audioEngine.speakDjAnnouncement(
                if (isEn) "Rest for $safeSec seconds." else "מנוחה ל-$safeSec שניות.",
                isEn,
                forceAllow = true
            )
        }
        launchIntervalTickLoop(vm, isEn)
    }

    fun toggleIntervalTimer(vm: AppViewModel, isEn: Boolean) {
        val cur = _state.value
        if (cur.timerRunning) {
            intervalJob?.cancel()
            restoreVolumeIfDucked(vm)
            _state.update { it.copy(timerRunning = false) }
            return
        }

        if (cur.timerFinished) {
            _state.update {
                it.copy(
                    intervalMode = WorkoutIntervalMode.HIIT,
                    currentRound = 1,
                    isWorkPhase = true,
                    secondsLeft = it.workSec,
                    timerFinished = false
                )
            }
        }

        savedWorkVolume = vm.audioEngine.getSystemVolumeFraction().coerceAtLeast(0.40f)
        if (!vm.uiState.value.isPlaying && vm.uiState.value.currentTrack != null) {
            vm.setPlayingExplicit(true)
        }
        _state.update { it.copy(timerRunning = true, sessionRunning = true) }
        startStopwatchLoop()
        if (!_state.value.isWorkPhase && _state.value.autoDuckOnRest) {
            duckVolumeForRest(vm)
        }
        playBeep(high = true)
        launchIntervalTickLoop(vm, isEn)
    }

    fun resetIntervalTimer(vm: AppViewModel) {
        intervalJob?.cancel()
        restoreVolumeIfDucked(vm)
        _state.update {
            it.copy(
                intervalMode = WorkoutIntervalMode.HIIT,
                currentRound = 1,
                isWorkPhase = true,
                secondsLeft = it.workSec,
                timerRunning = false,
                timerFinished = false
            )
        }
    }

    private fun duckVolumeForRest(vm: AppViewModel) {
        if (!isVolumeDucked) {
            savedWorkVolume = vm.audioEngine.getSystemVolumeFraction().coerceAtLeast(0.35f)
            isVolumeDucked = true
        }
        vm.audioEngine.setSystemVolumeFraction((savedWorkVolume * 0.42f).coerceIn(0.14f, 0.72f))
    }

    private fun restoreVolumeIfDucked(vm: AppViewModel) {
        if (isVolumeDucked) {
            isVolumeDucked = false
            vm.audioEngine.setSystemVolumeFraction(savedWorkVolume)
        }
    }

    private fun playBeep(high: Boolean) {
        runCatching {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 85)
            tg.startTone(if (high) ToneGenerator.TONE_PROP_BEEP2 else ToneGenerator.TONE_PROP_BEEP, 170)
        }
    }

    private fun launchIntervalTickLoop(vm: AppViewModel, isEn: Boolean) {
        intervalJob?.cancel()
        intervalJob = scope.launch {
            while (isActive && _state.value.timerRunning) {
                delay(1_000L)
                val cur = _state.value
                if (!cur.timerRunning) break

                if (cur.secondsLeft > 1) {
                    val nextSec = cur.secondsLeft - 1
                    _state.update { it.copy(secondsLeft = nextSec) }
                    if (nextSec in 1..3) playBeep(high = false)
                } else {
                    // Phase complete
                    if (cur.intervalMode == WorkoutIntervalMode.REST_ONLY) {
                        restoreVolumeIfDucked(vm)
                        playBeep(high = true)
                        _state.update {
                            it.copy(
                                timerRunning = false,
                                timerFinished = true,
                                isWorkPhase = true,
                                secondsLeft = 0
                            )
                        }
                        if (cur.voiceCoachOn) {
                            vm.audioEngine.speakDjAnnouncement(
                                if (isEn) "Rest complete! Next set, go!" else "המנוחה הסתיימה! יוצאים לסט הבא!",
                                isEn,
                                forceAllow = true
                            )
                        }
                        break
                    } else if (cur.isWorkPhase) {
                        if (cur.currentRound >= cur.totalRounds) {
                            restoreVolumeIfDucked(vm)
                            playBeep(high = true)
                            _state.update {
                                it.copy(
                                    timerRunning = false,
                                    timerFinished = true,
                                    secondsLeft = 0
                                )
                            }
                            if (cur.voiceCoachOn) {
                                vm.audioEngine.speakDjAnnouncement(
                                    if (isEn) "Workout complete! Great job!" else "האימון הושלם! כל הכבוד!",
                                    isEn,
                                    forceAllow = true
                                )
                            }
                            break
                        } else {
                            if (cur.autoDuckOnRest) duckVolumeForRest(vm)
                            playBeep(high = false)
                            _state.update {
                                it.copy(
                                    isWorkPhase = false,
                                    secondsLeft = cur.restSec
                                )
                            }
                            if (cur.voiceCoachOn) {
                                vm.audioEngine.speakDjAnnouncement(
                                    if (isEn) "Rest for ${cur.restSec} seconds." else "מנוחה ל-${cur.restSec} שניות.",
                                    isEn,
                                    forceAllow = true
                                )
                            }
                        }
                    } else {
                        val nextRound = cur.currentRound + 1
                        restoreVolumeIfDucked(vm)
                        playBeep(high = true)
                        if (cur.skipTrackOnWork && vm.uiState.value.queue.size > 1) {
                            vm.skipNext()
                        }
                        _state.update {
                            it.copy(
                                currentRound = nextRound,
                                isWorkPhase = true,
                                secondsLeft = cur.workSec
                            )
                        }
                        if (cur.voiceCoachOn) {
                            vm.audioEngine.speakDjAnnouncement(
                                if (isEn) "Round $nextRound, go!" else "סבב $nextRound, יוצאים לעבודה!",
                                isEn,
                                forceAllow = true
                            )
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// HOSTS (SCREEN HOST + AUTOMATIC GLOBAL FALLBACK HOST FOR CATEGORY HUB)
// =========================================================================
@Composable
fun WorkoutPlayerHost(
    vm: AppViewModel,
    state: UiState,
    hostTag: String
) {
    val isOpen by WorkoutPlayerController.isOpen.collectAsState()
    val track = state.currentTrack
    val shouldShow = isOpen && track != null

    DisposableEffect(hostTag, shouldShow) {
        if (shouldShow) WorkoutPlayerController.claimHost(hostTag)
        onDispose { WorkoutPlayerController.releaseHost(hostTag) }
    }

    if (shouldShow && WorkoutPlayerController.claimHost(hostTag) && track != null) {
        Dialog(
            onDismissRequest = { WorkoutPlayerController.close() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            WorkoutNowPlayingScreen(
                vm = vm,
                state = state,
                track = track,
                onDismiss = { WorkoutPlayerController.close() }
            )
        }
    }
}

@Composable
fun WorkoutPlayerGlobalAutoHost() {
    val isOpen by WorkoutPlayerController.isOpen.collectAsState()
    if (!isOpen) return
    val vm = remember { WorkoutPlayerController.getAttachedViewModel() } ?: return
    val tag = remember { WorkoutPlayerController.nextAutoHostTag() }
    val state by vm.uiState.collectAsState()
    val track = state.currentTrack ?: return

    DisposableEffect(tag, isOpen) {
        WorkoutPlayerController.claimHost(tag)
        onDispose { WorkoutPlayerController.releaseHost(tag) }
    }

    if (WorkoutPlayerController.claimHost(tag)) {
        Dialog(
            onDismissRequest = { WorkoutPlayerController.close() },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            WorkoutNowPlayingScreen(
                vm = vm,
                state = state,
                track = track,
                onDismiss = { WorkoutPlayerController.close() }
            )
        }
    }
}

// =========================================================================
// SPECIAL ATHLETIC WORKOUT NOW PLAYING SCREEN
// =========================================================================
@Composable
fun WorkoutNowPlayingScreen(
    vm: AppViewModel,
    state: UiState,
    track: Track,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val isEn = state.strings.isEn
    val eng by WorkoutSessionEngine.state.collectAsState()

    LaunchedEffect(Unit) {
        WorkoutSessionEngine.ensureLoaded(context)
    }

    // Keep screen awake cleanly while inside Workout Now Playing
    DisposableEffect(view, eng.keepScreenAwake) {
        val prev = view.keepScreenOn
        view.keepScreenOn = eng.keepScreenAwake
        onDispose { view.keepScreenOn = prev }
    }

    val workoutMeta = remember(track.id) { SonifyWorkoutHub.getTrackMeta(track.id) }
    var tapTimestamps by remember(track.id) { mutableStateOf<List<Long>>(emptyList()) }
    val tappedBpm = remember(tapTimestamps) {
        if (tapTimestamps.size < 2) 0
        else {
            val diffs = tapTimestamps.zipWithNext { a, b -> b - a }.filter { it in 220L..1_800L }
            if (diffs.isEmpty()) 0 else (60_000.0 / diffs.average()).roundToInt().coerceIn(60, 220)
        }
    }
    val effectiveBpm = tappedBpm.takeIf { it > 0 } ?: workoutMeta?.bpm?.takeIf { it > 0 } ?: 138
    val tempoScaledBpm = (effectiveBpm * state.settings.playbackSpeed).roundToInt()

    var activeDeckTab by remember { mutableIntStateOf(0) } // 0 = Intervals, 1 = Reps & Sets, 2 = Workout Queue
    var volFrac by remember { mutableFloatStateOf(vm.audioEngine.getSystemVolumeFraction().coerceIn(0f, 1f)) }

    // Smooth seek bar state
    val durMs = state.durationMs.coerceAtLeast(track.durationMs).coerceAtLeast(1L)
    var draggingSlider by remember(track.id) { mutableStateOf(false) }
    var sliderDragMs by remember(track.id) { mutableFloatStateOf(state.positionMs.toFloat()) }
    val displayPosMs = if (draggingSlider) sliderDragMs.toLong() else state.positionMs.coerceIn(0L, durMs)

    val isLiked = state.likedTracks.any { it.id == track.id }
    val isOffline = track.id in state.offlineTrackIds || track.source == StreamSource.LOCAL
    val isDownloading = track.id in state.downloadingIds
    val downloadPct = state.downloadProgress[track.id]

    // Energetic athletic color palette (vibrant flame orange + crimson + dark obsidian gradient)
    val accentColor = when {
        eng.timerRunning && !eng.isWorkPhase -> Color(0xFF38BDF8) // Cool Ice Blue during Rest
        eng.gymBassBoostOn -> Color(0xFFEF4444) // Crimson Red when Gym Bass Boost ON
        else -> Color(0xFFF97316) // Energetic Athletic Orange
    }
    val secondaryColor = when {
        eng.timerRunning && !eng.isWorkPhase -> Color(0xFF0EA5E9)
        else -> Color(0xFFDC2626)
    }

    val pulseDurationMs = (60_000 / tempoScaledBpm.coerceIn(75, 190)).coerceIn(320, 780)
    val beatScale by rememberInfiniteTransition(label = "wrk_beat").animateFloat(
        initialValue = 0.985f,
        targetValue = 1.022f,
        animationSpec = infiniteRepeatable(tween(pulseDurationMs, easing = FastOutSlowInEasing), ComposeRepeatMode.Reverse),
        label = "wrk_art_scale"
    )

    val bgBrush = remember(accentColor) {
        Brush.verticalGradient(
            listOf(
                accentColor.copy(alpha = 0.34f),
                Color(0xFF141118),
                Color(0xFF08090C)
            )
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF08090C)) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. TOP ATHLETIC HEADER BAR
            item(key = "wrk_top_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.10f))
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(26.dp))
                    }

                    // Live Session Stopwatch + Workout Mode Pill
                    Surface(
                        color = Color.White.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { WorkoutSessionEngine.toggleStopwatch() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (eng.sessionRunning) Icons.Rounded.Timer else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isEn) "WORKOUT" else "מצב כושר",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.8.sp
                            )
                            Text(
                                text = formatWorkoutStopwatch(eng.sessionElapsedSec),
                                color = accentColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            color = Color.White.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable { WorkoutPlayerController.openStandardPlayerOnce(vm) }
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
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f))
                        ) {
                            Icon(Icons.Rounded.MoreVert, null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            // 2. HERO TRACK CARD + LIVE BPM TAPPER + QUICK STATUS CHIPS
            item(key = "wrk_hero_card") {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(26.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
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
                                    .size(94.dp)
                                    .scale(if (state.isPlaying && !state.isBusyLoading) beatScale else 1f)
                                    .clip(RoundedCornerShape(20.dp))
                                    .border(2.dp, accentColor.copy(alpha = 0.72f), RoundedCornerShape(20.dp))
                            ) {
                                ArtworkImage(
                                    url = track.artworkUrl,
                                    contentDescription = track.title,
                                    trackId = track.id,
                                    targetSizePx = 320,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // Source + Zone badge
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(accentColor.copy(alpha = 0.22f))
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = workoutMeta?.sourceBadge ?: if (isEn) "Workout Audio" else "אודיו לכושר",
                                            color = accentColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Text(
                                    text = track.title,
                                    color = Color.White,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 22.sp
                                )
                                Text(
                                    text = track.artist,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Live Interactive Telemetry Chips: Tap-BPM, Keep-Awake, Like, Download, Devices
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Interactive Tap-BPM Chip
                            item(key = "chip_bpm") {
                                Surface(
                                    color = accentColor.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.65f)),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            val now = System.currentTimeMillis()
                                            val last = tapTimestamps.lastOrNull()
                                            tapTimestamps = if (last != null && now - last > 2_200L) listOf(now)
                                            else (tapTimestamps + now).takeLast(8)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.GraphicEq, null, tint = accentColor, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = if (tappedBpm > 0) "$tempoScaledBpm BPM (Tap)" else "$tempoScaledBpm BPM",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            }

                            // Like button
                            item(key = "chip_like") {
                                Surface(
                                    color = if (isLiked) omniBeatGlassSafeColor(Color(0xFF1DB954)).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.09f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { vm.toggleLike(track) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                            contentDescription = null,
                                            tint = if (isLiked) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = if (isLiked) (if (isEn) "Liked" else "אהוב") else (if (isEn) "Like" else "אהבתי"),
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Offline Download button
                            item(key = "chip_dl") {
                                Surface(
                                    color = if (isOffline) omniBeatGlassSafeColor(Color(0xFF10B981)).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.09f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            if (track.source != StreamSource.LOCAL) vm.downloadOffline(track)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (isDownloading) {
                                            CircularProgressIndicator(color = accentColor, strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
                                        } else {
                                            Icon(
                                                imageVector = if (isOffline) Icons.Rounded.DownloadDone else Icons.Rounded.DownloadForOffline,
                                                contentDescription = null,
                                                tint = if (isOffline) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color.White,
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

                            // Keep Screen Awake toggle
                            item(key = "chip_awake") {
                                Surface(
                                    color = if (eng.keepScreenAwake) Color(0xFFFACC15).copy(alpha = 0.22f) else Color.White.copy(alpha = 0.09f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { WorkoutSessionEngine.toggleKeepAwake() }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Bolt,
                                            null,
                                            tint = if (eng.keepScreenAwake) Color(0xFFFACC15) else Color.White.copy(alpha = 0.7f),
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Text(
                                            text = if (isEn) {
                                                if (eng.keepScreenAwake) "Awake ON" else "Awake OFF"
                                            } else {
                                                if (eng.keepScreenAwake) "מסך דולק" else "מסך כבה"
                                            },
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Bluetooth / Output Devices button
                            item(key = "chip_dev") {
                                Surface(
                                    color = Color.White.copy(alpha = 0.09f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            onDismiss()
                                            vm.setShowDevicesSheet(true)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.BluetoothAudio, null, tint = Color(0xFF38BDF8), modifier = Modifier.size(15.dp))
                                        Text(
                                            text = if (isEn) "Output" else "אוזניות",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }

                            // Reload Stream button (instant fix if network hiccups at gym)
                            item(key = "chip_reload") {
                                Surface(
                                    color = Color.White.copy(alpha = 0.09f),
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable { vm.forceReloadCurrentStreamAtPosition(silent = false) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(15.dp))
                                        Text(
                                            text = if (isEn) "Refresh Stream" else "רענן זרם",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. SCRUBBER + GIANT SWEAT-PROOF TRANSPORT CONTROLS
            item(key = "wrk_transport") {
                Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(26.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Progress Slider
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
                                    activeTrackColor = accentColor,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.16f)
                                )
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(formatWorkoutMs(displayPosMs), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                if (state.isBusyLoading) {
                                    Text(
                                        text = if (isEn) "Loading audio..." else "טוען שמע...",
                                        color = accentColor,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Text(formatWorkoutMs(durMs), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // Primary Giant Transport Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { vm.cycleShuffleMode() },
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(if (state.shuffleEnabled) accentColor.copy(alpha = 0.22f) else Color.Transparent)
                            ) {
                                Icon(
                                    Icons.Rounded.Shuffle,
                                    null,
                                    tint = if (state.shuffleEnabled) accentColor else Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            IconButton(
                                onClick = { vm.skipPrevious() },
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.10f))
                            ) {
                                Icon(Icons.Rounded.SkipPrevious, null, tint = Color.White, modifier = Modifier.size(34.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .size(76.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(accentColor, secondaryColor)))
                                    .clickable { vm.togglePlayPause() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (state.isBusyLoading) {
                                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
                                } else {
                                    Icon(
                                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(42.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { vm.skipNext() },
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.10f))
                            ) {
                                Icon(Icons.Rounded.SkipNext, null, tint = Color.White, modifier = Modifier.size(34.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(if (state.repeatMode != RepeatMode.OFF) accentColor.copy(alpha = 0.22f) else Color.Transparent)
                                    .clickable { vm.cycleRepeatMode() },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Rounded.Sync,
                                        null,
                                        tint = if (state.repeatMode != RepeatMode.OFF) accentColor else Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier.size(21.dp)
                                    )
                                    if (state.repeatMode == RepeatMode.ONE) {
                                        Text("1", color = accentColor, fontSize = 9.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                        }

                        // Secondary Athletic Quick Strip: -10s, +30s, Gym Bass EQ, Quick Rest 60s
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WorkoutActionPill(
                                icon = Icons.Rounded.Replay10,
                                label = "-10s",
                                active = false,
                                accent = accentColor,
                                modifier = Modifier.weight(1f),
                                onClick = { vm.skipByDelta(-10_000L) }
                            )
                            WorkoutActionPill(
                                icon = Icons.Rounded.Forward30,
                                label = "+30s",
                                active = false,
                                accent = accentColor,
                                modifier = Modifier.weight(1f),
                                onClick = { vm.skipByDelta(30_000L) }
                            )
                            WorkoutActionPill(
                                icon = Icons.Rounded.GraphicEq,
                                label = if (isEn) "Gym Bass" else "באס כושר",
                                active = eng.gymBassBoostOn,
                                accent = Color(0xFFEF4444),
                                modifier = Modifier.weight(1.25f),
                                onClick = { WorkoutSessionEngine.toggleGymBassBoost(vm, isEn) }
                            )
                            WorkoutActionPill(
                                icon = Icons.Rounded.Timer,
                                label = if (isEn) "Rest 60s" else "מנוחה 60ש'",
                                active = eng.timerRunning && !eng.isWorkPhase,
                                accent = Color(0xFF38BDF8),
                                modifier = Modifier.weight(1.25f),
                                onClick = { WorkoutSessionEngine.startQuickRestTimer(vm, 60, isEn) }
                            )
                        }

                        // Tempo Speed Selector + Live Volume Slider
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isEn) "Tempo Boost" else "מהירות וקצב אימון",
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${String.format(Locale.US, "%.2f", state.settings.playbackSpeed)}x",
                                    color = accentColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(0.95f, 1.0f, 1.08f, 1.15f, 1.22f).forEach { spd ->
                                    val selected = abs(state.settings.playbackSpeed - spd) < 0.025f
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) accentColor else Color.White.copy(alpha = 0.09f))
                                            .clickable {
                                                vm.updateSettings(state.settings.copy(playbackSpeed = spd))
                                                vm.notifyStatus(
                                                    if (isEn) "Workout tempo: ${spd}x" else "קצב האימון הוגדר ל-${spd}x"
                                                )
                                            }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (spd == 1.0f) "1.0x" else "${spd}x",
                                            color = if (selected) Color.Black else Color.White,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                    }
                                }
                            }

                            // Volume Bar
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.Speaker, null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                                Slider(
                                    value = volFrac,
                                    onValueChange = {
                                        volFrac = it
                                        vm.audioEngine.setSystemVolumeFraction(it)
                                    },
                                    valueRange = 0f..1f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = omniBeatGlassSafeColor(Color(0xFF4ADE80)),
                                        inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                Text("${(volFrac * 100).roundToInt()}%", color = Color.White.copy(alpha = 0.78f), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // 4. INTERACTIVE 3-TAB ATHLETIC DECK SWITCHER
            item(key = "wrk_deck_tabs") {
                val tabs = listOf(
                    Triple(0, Icons.Rounded.Timer, if (isEn) "Intervals" else "אינטרוולים"),
                    Triple(1, Icons.Rounded.Bolt, if (isEn) "Reps & Sets" else "חזרות וסטים"),
                    Triple(2, Icons.Rounded.QueueMusic, if (isEn) "Queue (${state.queue.size})" else "תור (${state.queue.size})")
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
                        val sel = activeDeckTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) accentColor else Color.Transparent)
                                .clickable { activeDeckTab = idx }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(icon, null, tint = if (sel) Color.Black else Color.White, modifier = Modifier.size(16.dp))
                                Text(
                                    text = label,
                                    color = if (sel) Color.Black else Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // 5. DECK CONTENT
            when (activeDeckTab) {
                0 -> {
                    item(key = "wrk_deck_intervals") {
                        WorkoutIntervalsDeckCard(vm = vm, eng = eng, accentColor = accentColor, isEn = isEn)
                    }
                }
                1 -> {
                    item(key = "wrk_deck_reps") {
                        WorkoutRepsDeckCard(vm = vm, eng = eng, accentColor = accentColor, isEn = isEn)
                    }
                }
                else -> {
                    item(key = "wrk_queue_hdr") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isEn) "Workout Queue" else "תור שירי האימון",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                            OutlinedButton(
                                onClick = { vm.applyEnergyFlowToQueue() },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = accentColor, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (isEn) "Energy Flow" else "סדר לפי אנרגיה", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    itemsIndexed(state.queue, key = { idx, t -> "wrkq_${idx}_${t.id}" }) { idx, qTrack ->
                        val isCur = qTrack.id == track.id && idx == state.currentIndex
                        Surface(
                            color = if (isCur) accentColor.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                            shape = RoundedCornerShape(14.dp),
                            border = if (isCur) BorderStroke(1.dp, accentColor) else null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    vm.playTrack(qTrack, state.queue, autoPlay = true)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ArtworkImage(qTrack.artworkUrl, qTrack.title, Modifier.size(44.dp), trackId = qTrack.id, targetSizePx = 128)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = qTrack.title,
                                        color = if (isCur) accentColor else Color.White,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val qBpm = SonifyWorkoutHub.getTrackMeta(qTrack.id)?.bpm ?: 0
                                    val sub = if (qBpm > 0) "${qTrack.artist} • $qBpm BPM" else qTrack.artist
                                    Text(sub, color = Color.White.copy(alpha = 0.68f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (!isCur) {
                                    IconButton(onClick = { vm.removeFromQueue(idx) }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.DeleteOutline, null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    Icon(Icons.Rounded.GraphicEq, null, tint = accentColor, modifier = Modifier.size(20.dp))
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
private fun WorkoutActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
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
            Icon(icon, null, tint = if (active) Color.Black else Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                color = if (active) Color.Black else Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WorkoutIntervalsDeckCard(
    vm: AppViewModel,
    eng: WorkoutLiveEngineState,
    accentColor: Color,
    isEn: Boolean
) {
    val totalPhase = (if (eng.isWorkPhase) eng.workSec else eng.restSec).coerceAtLeast(1)
    val rawProg = (eng.secondsLeft.toFloat() / totalPhase.toFloat()).coerceIn(0f, 1f)
    val animProg by animateFloatAsState(targetValue = rawProg, label = "wrk_ring")
    val phaseCol = when {
        eng.timerFinished -> omniBeatGlassSafeColor(Color(0xFF4ADE80))
        eng.isWorkPhase -> Color(0xFFF97316)
        else -> Color(0xFF38BDF8)
    }

    Surface(
        color = Color.White.copy(alpha = 0.06f),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Quick Presets Row
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    PresetChip("Tabata 20/10", eng.workSec == 20 && eng.restSec == 10 && eng.intervalMode == WorkoutIntervalMode.HIIT, accentColor) {
                        WorkoutSessionEngine.applyIntervalPreset(20, 10, 8, vm)
                    }
                }
                item {
                    PresetChip("HIIT 45/15", eng.workSec == 45 && eng.restSec == 15 && eng.intervalMode == WorkoutIntervalMode.HIIT, accentColor) {
                        WorkoutSessionEngine.applyIntervalPreset(45, 15, 6, vm)
                    }
                }
                item {
                    PresetChip(if (isEn) "Strength 60/45" else "כוח 60/45", eng.workSec == 60 && eng.restSec == 45 && eng.intervalMode == WorkoutIntervalMode.HIIT, accentColor) {
                        WorkoutSessionEngine.applyIntervalPreset(60, 45, 5, vm)
                    }
                }
                item {
                    PresetChip(if (isEn) "Rest 90s" else "מנוחה 90ש'", eng.intervalMode == WorkoutIntervalMode.REST_ONLY && eng.restSec == 90, Color(0xFF38BDF8)) {
                        WorkoutSessionEngine.startQuickRestTimer(vm, 90, isEn)
                    }
                }
                item {
                    PresetChip(if (isEn) "Rest 120s" else "מנוחה 120ש'", eng.intervalMode == WorkoutIntervalMode.REST_ONLY && eng.restSec == 120, Color(0xFF38BDF8)) {
                        WorkoutSessionEngine.startQuickRestTimer(vm, 120, isEn)
                    }
                }
            }

            // Ring + Start/Pause Controls Side by Side
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(126.dp)) {
                    CircularProgressIndicator(
                        progress = { 1f },
                        color = Color.White.copy(alpha = 0.10f),
                        strokeWidth = 9.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                    CircularProgressIndicator(
                        progress = { if (eng.timerFinished) 1f else animProg },
                        color = phaseCol,
                        strokeWidth = 9.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = when {
                                eng.timerFinished -> if (isEn) "DONE" else "הסתיים"
                                eng.intervalMode == WorkoutIntervalMode.REST_ONLY -> if (isEn) "REST" else "מנוחה"
                                eng.isWorkPhase -> if (isEn) "WORK" else "עבודה"
                                else -> if (isEn) "REST" else "מנוחה"
                            },
                            color = phaseCol,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = "%02d:%02d".format(eng.secondsLeft / 60, eng.secondsLeft % 60),
                            color = Color.White,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Black
                        )
                        if (eng.intervalMode == WorkoutIntervalMode.HIIT) {
                            Text(
                                text = "${eng.currentRound}/${eng.totalRounds}",
                                color = Color.White.copy(alpha = 0.65f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { WorkoutSessionEngine.toggleIntervalTimer(vm, isEn) },
                            colors = ButtonDefaults.buttonColors(containerColor = phaseCol, contentColor = Color.Black),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Icon(if (eng.timerRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (eng.timerRunning) (if (isEn) "Pause" else "השהה") else (if (isEn) "Start" else "הפעל"),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.5.sp
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { WorkoutSessionEngine.resetIntervalTimer(vm) },
                            modifier = Modifier.size(44.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, null, tint = Color.White)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniStepper(if (isEn) "Work" else "עבודה", "${eng.workSec}s", { WorkoutSessionEngine.adjustWorkSec(-5) }, { WorkoutSessionEngine.adjustWorkSec(5) })
                        MiniStepper(if (isEn) "Rest" else "מנוחה", "${eng.restSec}s", { WorkoutSessionEngine.adjustRestSec(-5) }, { WorkoutSessionEngine.adjustRestSec(5) })
                        MiniStepper(if (isEn) "Sets" else "סבבים", "${eng.totalRounds}", { WorkoutSessionEngine.adjustRounds(-1) }, { WorkoutSessionEngine.adjustRounds(1) })
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Functional Automation Toggles
            WorkoutDeckSwitch(
                label = if (isEn) "Auto-Duck Volume on Rest" else "הנמכת מוזיקה אוטומטית במנוחה",
                checked = eng.autoDuckOnRest,
                onChange = { WorkoutSessionEngine.setAutoDuck(it, vm) }
            )
            WorkoutDeckSwitch(
                label = if (isEn) "Voice Coach & Countdown Beeps" else "קריינות מאמן קולי וצפצופי ספירה",
                checked = eng.voiceCoachOn,
                onChange = { WorkoutSessionEngine.setVoiceCoach(it) }
            )
            WorkoutDeckSwitch(
                label = if (isEn) "Next Song Every Work Round" else "דלג לשיר הבא בכל סבב עבודה",
                checked = eng.skipTrackOnWork,
                onChange = { WorkoutSessionEngine.setSkipTrackOnWork(it) }
            )
        }
    }
}

@Composable
private fun WorkoutRepsDeckCard(
    vm: AppViewModel,
    eng: WorkoutLiveEngineState,
    accentColor: Color,
    isEn: Boolean
) {
    val context = LocalContext.current
    val estKcal = ((eng.sessionElapsedSec / 60f) * 8.5f + eng.sessionReps * 0.35f).roundToInt()

    Surface(
        color = Color.White.copy(alpha = 0.06f),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Stats Row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkoutStatTile(if (isEn) "Sets" else "סטים", "${eng.completedSets}", accentColor, Modifier.weight(1f))
                WorkoutStatTile(if (isEn) "Today Reps" else "חזרות היום", "${eng.todayReps}", omniBeatGlassSafeColor(Color(0xFF4ADE80)), Modifier.weight(1f))
                WorkoutStatTile(if (isEn) "Best Day" else "שיא יומי", "${eng.bestDayReps}", Color(0xFF38BDF8), Modifier.weight(1f))
                WorkoutStatTile("kcal", "$estKcal", Color(0xFFFACC15), Modifier.weight(1f))
            }

            // Huge Tactile Rep Counter Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = accentColor.copy(alpha = 0.24f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.5.dp, accentColor),
                    modifier = Modifier
                        .weight(1.5f)
                        .height(74.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { WorkoutSessionEngine.addReps(context, 1) }
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text("${eng.sessionReps}", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Black)
                        Text(if (isEn) "Tap +1 Rep" else "הקש +1 חזרה", color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
                listOf(5, 10, 25, 50).forEach { inc ->
                    Surface(
                        color = Color.White.copy(alpha = 0.10f),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(74.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { WorkoutSessionEngine.addReps(context, inc) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("+$inc", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            // Complete Set + Auto Rest Action + Reset Set
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { WorkoutSessionEngine.completeSetAndStartRest(vm, eng.restSec.coerceAtLeast(30), isEn) },
                    colors = ButtonDefaults.buttonColors(containerColor = omniBeatGlassSafeColor(Color(0xFF4ADE80)), contentColor = Color.Black),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isEn) "Finish Set + Rest (${eng.restSec.coerceAtLeast(30)}s)"
                        else "סיים סט + מנוחה (${eng.restSec.coerceAtLeast(30)}ש')",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.5.sp
                    )
                }
                if (eng.sessionReps > 0 || eng.sessionElapsedSec > 0) {
                    OutlinedButton(
                        onClick = {
                            WorkoutSessionEngine.resetSessionReps()
                            WorkoutSessionEngine.resetStopwatch()
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                        modifier = Modifier.height(46.dp)
                    ) {
                        Text(if (isEn) "Reset" else "אפס", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun PresetChip(label: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Surface(
        color = if (selected) accent else Color.White.copy(alpha = 0.10f),
        shape = RoundedCornerShape(50),
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (selected) Color.Black else Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun MiniStepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Color.White.copy(alpha = 0.62f), fontSize = 10.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(
                modifier = Modifier.size(24.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onMinus),
                contentAlignment = Alignment.Center
            ) { Text("-", color = Color.White, fontWeight = FontWeight.Black, fontSize = 14.sp) }
            Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
            Box(
                modifier = Modifier.size(24.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onPlus),
                contentAlignment = Alignment.Center
            ) { Text("+", color = Color.White, fontWeight = FontWeight.Black, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun WorkoutDeckSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = omniBeatGlassSafeColor(Color(0xFF4ADE80)))
        )
    }
}

@Composable
private fun WorkoutStatTile(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        color = Color.White.copy(alpha = 0.07f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = accent, fontSize = 17.sp, fontWeight = FontWeight.Black)
            Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp, maxLines = 1)
        }
    }
}

private fun formatWorkoutStopwatch(totalSec: Int): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private fun formatWorkoutMs(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(sec / 60L, sec % 60L)
}
