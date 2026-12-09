@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.app.Activity
import android.content.Context
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.PresetReverb
import android.view.WindowManager
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// =====================================================================
// 1. STUDIO REVERB & HARDWARE LOUDNESS BOOST SETTINGS + SAFE DSP ENGINE
// =====================================================================

enum class StudioReverbMode(
    val labelHe: String,
    val labelEn: String,
    val androidPreset: Short
) {
    OFF("כבוי", "Off", PresetReverb.PRESET_NONE),
    SMALL_ROOM("חדר אינטימי", "Small Room", PresetReverb.PRESET_SMALLROOM),
    MEDIUM_HALL("אולם הופעות", "Concert Hall", PresetReverb.PRESET_MEDIUMHALL),
    LARGE_HALL("אולם גדול", "Large Hall", PresetReverb.PRESET_LARGEHALL),
    PLATE("אולפן (Plate)", "Studio Plate", PresetReverb.PRESET_PLATE);

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class SonifyDailyToolsPrefs(
    val loudnessBoostPct: Int = 0, // 0..100% -> 0..900 mB (+9.0 dB max safe boost)
    val reverbMode: StudioReverbMode = StudioReverbMode.OFF,
    val standbyUse24hClock: Boolean = true,
    val standbyShowSeconds: Boolean = false,
    val standbyDimAlpha: Float = 0.20f, // 0f..0.70f
    val standbyAntiBurnIn: Boolean = true,
    val dailyGoalMinutes: Int = 60,
    val wellbeingLimitEnabled: Boolean = false,
    val wellbeingLimitMinutes: Int = 120,
    val wellbeingAutoPauseOnLimit: Boolean = false
)

object SonifyDailyToolsStore {
    private const val PREF_NAME = "sonify_daily_tools_prefs"
    private val _prefs = MutableStateFlow(SonifyDailyToolsPrefs())
    val prefs: StateFlow<SonifyDailyToolsPrefs> = _prefs.asStateFlow()
    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): SonifyDailyToolsPrefs {
        if (loaded) return _prefs.value
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val rev = runCatching {
            StudioReverbMode.valueOf(sp.getString("reverb_mode", StudioReverbMode.OFF.name) ?: StudioReverbMode.OFF.name)
        }.getOrDefault(StudioReverbMode.OFF)
        val p = SonifyDailyToolsPrefs(
            loudnessBoostPct = sp.getInt("loudness_boost_pct", 0).coerceIn(0, 100),
            reverbMode = rev,
            standbyUse24hClock = sp.getBoolean("standby_24h", true),
            standbyShowSeconds = sp.getBoolean("standby_sec", false),
            standbyDimAlpha = sp.getFloat("standby_dim", 0.20f).coerceIn(0f, 0.70f),
            standbyAntiBurnIn = sp.getBoolean("standby_burnin", true),
            dailyGoalMinutes = sp.getInt("daily_goal_min", 60).coerceIn(15, 240),
            wellbeingLimitEnabled = sp.getBoolean("wellbeing_limit_on", false),
            wellbeingLimitMinutes = sp.getInt("wellbeing_limit_min", 120).coerceIn(30, 360),
            wellbeingAutoPauseOnLimit = sp.getBoolean("wellbeing_auto_pause", false)
        )
        _prefs.value = p
        loaded = true
        return p
    }

    fun update(context: Context, transform: (SonifyDailyToolsPrefs) -> SonifyDailyToolsPrefs): SonifyDailyToolsPrefs {
        val cur = ensureLoaded(context)
        val raw = transform(cur)
        val next = raw.copy(
            loudnessBoostPct = raw.loudnessBoostPct.coerceIn(0, 100),
            standbyDimAlpha = raw.standbyDimAlpha.coerceIn(0f, 0.70f),
            dailyGoalMinutes = raw.dailyGoalMinutes.coerceIn(15, 240),
            wellbeingLimitMinutes = raw.wellbeingLimitMinutes.coerceIn(30, 360)
        )
        _prefs.value = next
        loaded = true
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt("loudness_boost_pct", next.loudnessBoostPct)
            .putString("reverb_mode", next.reverbMode.name)
            .putBoolean("standby_24h", next.standbyUse24hClock)
            .putBoolean("standby_sec", next.standbyShowSeconds)
            .putFloat("standby_dim", next.standbyDimAlpha)
            .putBoolean("standby_burnin", next.standbyAntiBurnIn)
            .putInt("daily_goal_min", next.dailyGoalMinutes)
            .putBoolean("wellbeing_limit_on", next.wellbeingLimitEnabled)
            .putInt("wellbeing_limit_min", next.wellbeingLimitMinutes)
            .putBoolean("wellbeing_auto_pause", next.wellbeingAutoPauseOnLimit)
            .apply()
        SonifyHardwareDspExtraEngine.applyCurrentPrefs(context)
        return next
    }

    fun resetToDefaults(context: Context) {
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        _prefs.value = SonifyDailyToolsPrefs()
        loaded = true
        SonifyHardwareDspExtraEngine.applyCurrentPrefs(context)
    }

    fun reloadFromDisk(context: Context) {
        loaded = false
        ensureLoaded(context)
        SonifyHardwareDspExtraEngine.applyCurrentPrefs(context)
    }
}

/**
 * Hardware LoudnessEnhancer (+0..9.0 dB safe gain) & PresetReverb layered cleanly onto ExoPlayer's audioSessionId.
 * Fully fault-tolerant across all Android ROMs — never throws if a vendor ROM omits an AudioEffect.
 */
object SonifyHardwareDspExtraEngine {
    private var attachedSessionId: Int = 0
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var presetReverb: PresetReverb? = null

    @Synchronized
    fun attachToSession(context: Context, sessionId: Int) {
        if (sessionId <= 0) return
        if (sessionId != attachedSessionId) {
            release()
            attachedSessionId = sessionId
        }
        applyCurrentPrefs(context)
    }

    @Synchronized
    fun applyCurrentPrefs(context: Context) {
        val sid = attachedSessionId
        if (sid <= 0) return
        val cfg = SonifyDailyToolsStore.ensureLoaded(context)

        // 1. Hardware Loudness Enhancer (0..100% -> 0..900 mB = +9.0 dB)
        if (cfg.loudnessBoostPct > 0) {
            runCatching {
                val le = loudnessEnhancer ?: LoudnessEnhancer(sid).also { loudnessEnhancer = it }
                val gainMb = (cfg.loudnessBoostPct * 9).coerceIn(0, 900)
                le.setTargetGain(gainMb)
                le.enabled = true
            }
        } else {
            runCatching { loudnessEnhancer?.enabled = false }
        }

        // 2. Studio Space Reverb
        if (cfg.reverbMode != StudioReverbMode.OFF) {
            runCatching {
                val rv = presetReverb ?: PresetReverb(0, sid).also { presetReverb = it }
                rv.preset = cfg.reverbMode.androidPreset
                rv.enabled = true
            }
        } else {
            runCatching { presetReverb?.enabled = false }
        }
    }

    @Synchronized
    fun release() {
        runCatching { loudnessEnhancer?.enabled = false; loudnessEnhancer?.release() }
        loudnessEnhancer = null
        runCatching { presetReverb?.enabled = false; presetReverb?.release() }
        presetReverb = null
        attachedSessionId = 0
    }
}

// =====================================================================
// 2. DAILY LISTENING GOAL, 7-DAY STREAK & DIGITAL WELLBEING TRACKER
// =====================================================================

data class DailyListeningDay(
    val dateKey: String,
    val shortDayLabel: String,
    val minutes: Int,
    val isToday: Boolean
)

data class DailyListeningSnapshot(
    val todayMinutes: Int = 0,
    val streakDays: Int = 0,
    val last7Days: List<DailyListeningDay> = emptyList(),
    val weekTotalMinutes: Int = 0
)

enum class DailyWellbeingMilestone { GOAL_REACHED, LIMIT_REACHED }

object SonifyDailyGoalTracker {
    private const val PREF_NAME = "sonify_daily_listening_stats"
    private val _snapshot = MutableStateFlow(DailyListeningSnapshot())
    val snapshot: StateFlow<DailyListeningSnapshot> = _snapshot.asStateFlow()
    @Volatile private var loaded = false

    private val dayMap = LinkedHashMap<String, Long>()
    private var notifiedGoalDate: String = ""
    private var notifiedLimitDate: String = ""

    private fun todayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    @Synchronized
    fun ensureLoaded(context: Context): DailyListeningSnapshot {
        if (loaded) return _snapshot.value
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString("days_json", "{}") ?: "{}"
        dayMap.clear()
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optLong(k, 0L)
                if (v > 0L) dayMap[k] = v
            }
        }
        notifiedGoalDate = sp.getString("notified_goal_date", "") ?: ""
        notifiedLimitDate = sp.getString("notified_limit_date", "") ?: ""
        loaded = true
        return rebuildSnapshot()
    }

    @Synchronized
    fun recordListeningTick(context: Context, deltaMs: Long): DailyWellbeingMilestone? {
        if (deltaMs <= 0L) return null
        ensureLoaded(context)
        val today = todayKey()
        val prevMs = dayMap[today] ?: 0L
        val nextMs = prevMs + deltaMs
        dayMap[today] = nextMs
        pruneOldDays()
        persist(context)
        val snap = rebuildSnapshot()

        val prefs = SonifyDailyToolsStore.ensureLoaded(context)
        if (prefs.wellbeingLimitEnabled && snap.todayMinutes >= prefs.wellbeingLimitMinutes && notifiedLimitDate != today) {
            notifiedLimitDate = today
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString("notified_limit_date", today).apply()
            return DailyWellbeingMilestone.LIMIT_REACHED
        }
        if (snap.todayMinutes >= prefs.dailyGoalMinutes && notifiedGoalDate != today) {
            notifiedGoalDate = today
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString("notified_goal_date", today).apply()
            return DailyWellbeingMilestone.GOAL_REACHED
        }
        return null
    }

    private fun pruneOldDays() {
        if (dayMap.size <= 35) return
        val sortedKeys = dayMap.keys.sorted()
        val dropCount = sortedKeys.size - 35
        for (i in 0 until dropCount) dayMap.remove(sortedKeys[i])
    }

    private fun persist(context: Context) {
        val obj = JSONObject()
        dayMap.forEach { (k, v) -> obj.put(k, v) }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("days_json", obj.toString()).apply()
    }

    private fun rebuildSnapshot(): DailyListeningSnapshot {
        val fmtKey = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val fmtShort = SimpleDateFormat("EE", Locale.getDefault())
        val cal = Calendar.getInstance()
        val todayStr = fmtKey.format(cal.time)
        val todayMin = ((dayMap[todayStr] ?: 0L) / 60_000L).toInt()

        val days7 = mutableListOf<DailyListeningDay>()
        for (offset in 6 downTo 0) {
            val c = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -offset) }
            val k = fmtKey.format(c.time)
            val mins = ((dayMap[k] ?: 0L) / 60_000L).toInt()
            val lbl = fmtShort.format(c.time).take(3)
            days7.add(DailyListeningDay(dateKey = k, shortDayLabel = lbl, minutes = mins, isToday = offset == 0))
        }

        // Compute consecutive days streak (counts today or yesterday if user hasn't listened yet today)
        var streak = 0
        val checkCal = Calendar.getInstance()
        if ((dayMap[fmtKey.format(checkCal.time)] ?: 0L) < 60_000L) {
            checkCal.add(Calendar.DAY_OF_YEAR, -1)
        }
        for (i in 0 until 35) {
            val k = fmtKey.format(checkCal.time)
            if ((dayMap[k] ?: 0L) >= 60_000L) {
                streak++
                checkCal.add(Calendar.DAY_OF_YEAR, -1)
            } else break
        }

        val snap = DailyListeningSnapshot(
            todayMinutes = todayMin,
            streakDays = streak,
            last7Days = days7,
            weekTotalMinutes = days7.sumOf { it.minutes }
        )
        _snapshot.value = snap
        return snap
    }
}

// =====================================================================
// 3. PINNED QUICK-LAUNCH FAVORITE TRACKS (UP TO 8 TRACKS)
// =====================================================================

object PinnedQuickTracksStore {
    private const val PREF_NAME = "sonify_pinned_tracks_data"
    private const val MAX_PINNED = 8
    private val _pinned = MutableStateFlow<List<Track>>(emptyList())
    val pinned: StateFlow<List<Track>> = _pinned.asStateFlow()
    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): List<Track> {
        if (loaded) return _pinned.value
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString("tracks_json", "[]") ?: "[]"
        val list = AppStatePersistence.decodeTracks(raw).take(MAX_PINNED)
        _pinned.value = list
        loaded = true
        return list
    }

    fun isPinned(context: Context, trackId: String): Boolean {
        return ensureLoaded(context).any { it.id == trackId }
    }

    fun togglePin(context: Context, track: Track): Boolean {
        val cur = ensureLoaded(context)
        val exists = cur.any { it.id == track.id }
        val next = if (exists) {
            cur.filterNot { it.id == track.id }
        } else {
            (listOf(track) + cur).distinctBy { it.id }.take(MAX_PINNED)
        }
        _pinned.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("tracks_json", AppStatePersistence.encodeTracks(next)).apply()
        return !exists
    }

    fun removePin(context: Context, trackId: String) {
        val next = ensureLoaded(context).filterNot { it.id == trackId }
        _pinned.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("tracks_json", AppStatePersistence.encodeTracks(next)).apply()
    }
}

// =====================================================================
// 4. OVERLAY BRIDGE (Standby Clock, Daily Goal Sheet, Tap Tempo BPM)
// =====================================================================

object SonifyDailyOverlaysBridge {
    private val _showStandbyClock = MutableStateFlow(false)
    val showStandbyClock: StateFlow<Boolean> = _showStandbyClock.asStateFlow()

    private val _showDailyGoal = MutableStateFlow(false)
    val showDailyGoal: StateFlow<Boolean> = _showDailyGoal.asStateFlow()

    private val _showTapTempo = MutableStateFlow(false)
    val showTapTempo: StateFlow<Boolean> = _showTapTempo.asStateFlow()

    fun openStandbyClock() {
        SonifyQuickOverlaysBridge.closeQuickHub()
        _showStandbyClock.value = true
    }

    fun closeStandbyClock() { _showStandbyClock.value = false }

    fun openDailyGoal() {
        SonifyQuickOverlaysBridge.closeQuickHub()
        _showDailyGoal.value = true
    }

    fun closeDailyGoal() { _showDailyGoal.value = false }

    fun openTapTempo() {
        SonifyQuickOverlaysBridge.closeQuickHub()
        _showTapTempo.value = true
    }

    fun closeTapTempo() { _showTapTempo.value = false }
}

// =====================================================================
// 5. FULL-SCREEN AMOLED STANDBY / BEDSIDE DESK CLOCK MODE
// =====================================================================

@Composable
fun StandbyDeskClockDialog(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val str = state.strings
    val isEn = str.isEn
    val prefs by SonifyDailyToolsStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifyDailyToolsStore.ensureLoaded(context) }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var burnInShiftIdx by remember { mutableIntStateOf(0) }
    var showDimSlider by remember { mutableStateOf(false) }

    // Keep screen awake while in Standby Desk Clock mode
    DisposableEffect(Unit) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(prefs.standbyShowSeconds) {
        var tickCount = 0
        while (isActive) {
            nowMs = System.currentTimeMillis()
            tickCount++
            if (tickCount % 60 == 0) burnInShiftIdx = (burnInShiftIdx + 1) % 5
            delay(if (prefs.standbyShowSeconds) 1_000L else 15_000L)
        }
    }

    val clockStr = remember(nowMs, prefs.standbyUse24hClock, prefs.standbyShowSeconds) {
        val pattern = when {
            prefs.standbyUse24hClock && prefs.standbyShowSeconds -> "HH:mm:ss"
            prefs.standbyUse24hClock -> "HH:mm"
            prefs.standbyShowSeconds -> "h:mm:ss a"
            else -> "h:mm a"
        }
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date(nowMs))
    }
    val dateStr = remember(nowMs / 60_000L) {
        SimpleDateFormat("EEEE, d MMM", Locale.getDefault()).format(Date(nowMs))
    }

    val driftX = if (prefs.standbyAntiBurnIn) listOf(0, 6, -6, 4, -4)[burnInShiftIdx].dp else 0.dp
    val driftY = if (prefs.standbyAntiBurnIn) listOf(0, 4, -4, -6, 6)[burnInShiftIdx].dp else 0.dp
    val lg = LocalLiquidGlass.current
    val onAccent = lgOnAccent()
    val track = state.currentTrack
    val progress = if (state.durationMs > 0L) (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Minimal Controls
            Row(
                modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color(0xFF141414))
                        .clickable { showDimSlider = !showDimSlider }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Rounded.Brightness6, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                    Text(str.t("עמעום", "Dim"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                if (state.sleepMinutesLeft != null) {
                    Row(
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(lgHighlightTint()).padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.Bedtime, null, tint = SpotifyGreen, modifier = Modifier.size(14.dp))
                        Text("${state.sleepMinutesLeft}m", color = SpotifyGreen, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF141414))
                ) {
                    Icon(Icons.Rounded.Close, "Exit Standby", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
                }
            }

            // Center Clock + Active Track Controls (with gentle AMOLED Anti-Burn-In drift)
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .offset(x = driftX, y = driftY)
                    .padding(horizontal = 26.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = clockStr,
                    color = SpotifyWhite,
                    fontSize = if (prefs.standbyShowSeconds) 58.sp else 74.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.SansSerif,
                    letterSpacing = (-2).sp,
                    maxLines = 1
                )
                Text(
                    text = dateStr,
                    color = SpotifyGreen.copy(alpha = 0.85f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )

                Spacer(Modifier.height(34.dp))

                if (track != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintColor = Color(0xFF0A111F), tintStrength = 0.45f)
                                else Modifier.clip(RoundedCornerShape(18.dp)).background(Color(0xFF101211))
                            )
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtworkImage(track.artworkUrl, track.title, Modifier.size(64.dp), trackId = track.id, targetSizePx = 180)
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(track.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(2.dp))
                            Text(track.artist, color = SpotifySubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(8.dp))
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(50)),
                                    color = SpotifyGreen,
                                    trackColor = Color.White.copy(alpha = 0.14f)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(26.dp))

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(26.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { vm.skipPrevious() },
                                modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0xFF141414))
                            ) { Icon(Icons.Rounded.SkipPrevious, "Previous", tint = SpotifyWhite, modifier = Modifier.size(30.dp)) }

                            LiquidGlassPlayOrb(
                                icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pause",
                                onClick = { vm.togglePlayPause() },
                                size = 70.dp,
                                iconSize = 38.dp
                            )

                            IconButton(
                                onClick = { vm.skipNext() },
                                modifier = Modifier.size(52.dp).clip(CircleShape).background(Color(0xFF141414))
                            ) { Icon(Icons.Rounded.SkipNext, "Next", tint = SpotifyWhite, modifier = Modifier.size(30.dp)) }
                        }
                    }
                } else {
                    Text(
                        str.t("אין שיר מתנגן כרגע", "No song currently playing"),
                        color = SpotifySubtle,
                        fontSize = 14.sp
                    )
                }

                Spacer(Modifier.height(20.dp))

                // Quick 15/30m Sleep Timer Pill inside Standby Mode
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 60).forEach { mins ->
                        val active = state.sleepMinutesLeft == mins
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (active) SpotifyGreen else Color(0xFF141414))
                                .clickable { vm.setSleepTimer(if (active) 0 else mins) }
                                .padding(horizontal = 13.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "${mins}m 🌙",
                                color = if (active) onAccent else SpotifySubtle,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Optional Brightness Dim Controls at Bottom
            if (showDimSlider) {
                Card(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(18.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else Color(0xFF151816))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(str.t("עמעום מסך ללילה", "Night Screen Dimmer"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            Text("${(prefs.standbyDimAlpha * 100).roundToInt()}%", color = SpotifyGreen, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                        Slider(
                            value = prefs.standbyDimAlpha,
                            onValueChange = { nv -> SonifyDailyToolsStore.update(context) { it.copy(standbyDimAlpha = nv) } },
                            valueRange = 0f..0.70f,
                            colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                        )
                    }
                }
            }

            // Night Dim Overlay (non-blocking visual dim layer)
            if (prefs.standbyDimAlpha > 0.01f && !showDimSlider) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(Color.Black.copy(alpha = prefs.standbyDimAlpha))
                )
            }
        }
    }
}

// =====================================================================
// 6. DAILY LISTENING GOAL, 7-DAY BAR CHART & DIGITAL WELLBEING SHEET
// =====================================================================

@Composable
fun DailyGoalAndStreakSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val prefs by SonifyDailyToolsStore.prefs.collectAsState()
    val snap by SonifyDailyGoalTracker.snapshot.collectAsState()

    LaunchedEffect(Unit) {
        SonifyDailyToolsStore.ensureLoaded(context)
        SonifyDailyGoalTracker.ensureLoaded(context)
    }

    val goalFrac = (snap.todayMinutes.toFloat() / prefs.dailyGoalMinutes.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val maxDayMin = (snap.last7Days.maxOfOrNull { it.minutes } ?: 1).coerceAtLeast(prefs.dailyGoalMinutes).coerceAtLeast(15)

    val lg = LocalLiquidGlass.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(str.t("יעד האזנה יומי ורצף", "Daily Listening Goal & Streak"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Text(str.t("מעקב יומי חכם + איזון זמן האזנה", "Daily tracker + Digital Wellbeing cap"), color = SpotifySubtle, fontSize = 12.sp)
                }
                Box(
                    modifier = Modifier
                        .then(if (lg.isActive) Modifier.liquidGlassPill(selected = true) else Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF1A3A2E)))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("🔥 ${snap.streakDays} ${str.t("ימים", "days")}", color = SpotifyGreen, fontWeight = FontWeight.Black, fontSize = 13.sp)
                }
            }

            // Today's Progress Card
            Card(
                modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                        Column {
                            Text(str.t("האזנת היום", "Today's Listening"), color = SpotifySubtle, fontSize = 12.sp)
                            Text(
                                "${snap.todayMinutes} / ${prefs.dailyGoalMinutes} ${str.t("דקות", "min")}",
                                color = SpotifyWhite,
                                fontSize = 24.sp,
                                fontWeight = FontWeight.Black
                            )
                        }
                        Text(
                            "${(goalFrac * 100).roundToInt()}%",
                            color = SpotifyGreen,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    LinearProgressIndicator(
                        progress = { goalFrac },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                        color = SpotifyGreen,
                        trackColor = Color.White.copy(alpha = 0.14f)
                    )
                    Text(
                        str.t("סה\"כ ב-7 הימים האחרונים: ${snap.weekTotalMinutes} דקות", "Last 7 days total: ${snap.weekTotalMinutes} minutes"),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp
                    )
                }
            }

            // 7-Day Bar Chart
            if (snap.last7Days.isNotEmpty()) {
                Card(
                modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp)
            ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(str.t("7 הימים האחרונים", "Last 7 Days"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().height(110.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            snap.last7Days.forEach { d ->
                                val barFrac = (d.minutes.toFloat() / maxDayMin.toFloat()).coerceIn(0.06f, 1f)
                                Column(
                                    modifier = Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Bottom
                                ) {
                                    Text(if (d.minutes > 0) "${d.minutes}" else "", color = SpotifySubtle, fontSize = 9.5.sp)
                                    Spacer(Modifier.height(3.dp))
                                    Box(
                                        modifier = Modifier
                                            .width(18.dp)
                                            .height((72 * barFrac).dp)
                                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                            .background(if (d.isToday) SpotifyGreen else SpotifyGreen.copy(alpha = 0.45f))
                                    )
                                    Spacer(Modifier.height(5.dp))
                                    Text(
                                        d.shortDayLabel,
                                        color = if (d.isToday) SpotifyWhite else SpotifySubtle,
                                        fontSize = 10.5.sp,
                                        fontWeight = if (d.isToday) FontWeight.ExtraBold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Daily Goal Selector Chips
            Text(str.t("יעד דקות יומי:", "Daily Goal (minutes):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf(30, 45, 60, 90, 120, 180)) { mins ->
                    FilterChip(
                        selected = prefs.dailyGoalMinutes == mins,
                        onClick = {
                            SonifyDailyToolsStore.update(context) { it.copy(dailyGoalMinutes = mins) }
                            vm.notifyStatus(str.t("יעד ההאזנה עודכן ל-$mins דקות ביום", "Daily goal set to $mins min"))
                        },
                        label = { Text("$mins ${str.t("דק'", "m")}", fontSize = 12.sp) }
                    )
                }
            }

            // Digital Wellbeing Limit
            Card(
                modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DailySwitchRow(
                        title = str.t("מגבלת האזנה יומית (רווחה דיגיטלית)", "Daily Listening Limit (Wellbeing)"),
                        subtitle = str.t("מתריע כשעוברים את כמות הדקות היומית", "Notifies when you reach your daily listening cap"),
                        checked = prefs.wellbeingLimitEnabled,
                        onCheckedChange = { v -> SonifyDailyToolsStore.update(context) { it.copy(wellbeingLimitEnabled = v) } }
                    )
                    if (prefs.wellbeingLimitEnabled) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(60, 90, 120, 180, 240)) { lim ->
                                FilterChip(
                                    selected = prefs.wellbeingLimitMinutes == lim,
                                    onClick = { SonifyDailyToolsStore.update(context) { it.copy(wellbeingLimitMinutes = lim) } },
                                    label = { Text("$lim ${str.t("דק'", "m")}", fontSize = 11.5.sp) }
                                )
                            }
                        }
                        DailySwitchRow(
                            title = str.t("השהה אוטומטית בהגעה למגבלה", "Auto-Pause When Limit Reached"),
                            subtitle = str.t("עוצר את המוזיקה פעם אחת ביום בהגעה למכסה", "Automatically pauses once when daily cap is hit"),
                            checked = prefs.wellbeingAutoPauseOnLimit,
                            onCheckedChange = { v -> SonifyDailyToolsStore.update(context) { it.copy(wellbeingAutoPauseOnLimit = v) } }
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}

// =====================================================================
// 7. INTERACTIVE TAP TEMPO BPM ANALYZER SHEET
// =====================================================================

@Composable
fun TapTempoBpmSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    var tapTimes by remember { mutableStateOf<List<Long>>(emptyList()) }
    var pulseTick by remember { mutableIntStateOf(0) }

    val bpm = remember(tapTimes) {
        if (tapTimes.size < 2) null
        else {
            val diffs = tapTimes.zipWithNext { a, b -> (b - a).coerceIn(180L, 2_200L) }
            val avg = diffs.average()
            if (avg > 0.0) (60_000.0 / avg).roundToInt().coerceIn(40, 240) else null
        }
    }

    val vibeLabel = remember(bpm, isEn) {
        when {
            bpm == null -> str.t("הקש על העיגול בקצב השיר", "Tap the circle along with the beat")
            bpm < 80 -> str.t("איטי / צ'יל / לימודים", "Slow • Chill / Ambient")
            bpm < 105 -> str.t("גרוב / R&B / היפ-הופ", "Groove • R&B / Hip-Hop")
            bpm < 126 -> str.t("פופ / דאנס / הליכה מהירה", "Upbeat • Pop / Dance")
            bpm < 148 -> str.t("אימון / ריצה / אלקטרוני", "Workout • Running / EDM")
            else -> str.t("ספרינט / אנרגיה מקסימלית!", "Sprint • Max High-Energy!")
        }
    }

    val padScale by animateFloatAsState(
        targetValue = if (pulseTick % 2 == 1) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "bpm_pad_scale"
    )

    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = lgSheetBg(), contentColor = SpotifyWhite) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(str.t("מחשבון קצב (Tap Tempo BPM)", "Tap Tempo BPM Analyzer"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
            state.currentTrack?.let { cur ->
                Text("${cur.title} • ${cur.artist}", color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            Box(
                modifier = Modifier
                    .size(168.dp)
                    .graphicsLayer { scaleX = padScale; scaleY = padScale }
                    .then(
                        if (lg.isActive) Modifier.liquidGlassSurface(
                            cornerRadius = 90.dp,
                            tintColor = if (bpm != null) accent else Color(0xFF142036),
                            tintStrength = if (bpm != null) 0.44f else 0.24f,
                            activeGlow = bpm != null
                        ) else Modifier.clip(CircleShape).background(if (bpm != null) Color(0xFF1A3A2E) else SpotifyCard)
                    )
                    .clickable {
                        val now = System.currentTimeMillis()
                        val last = tapTimes.lastOrNull()
                        tapTimes = if (last != null && (now - last) > 2_500L) listOf(now)
                        else (tapTimes + now).takeLast(10)
                        pulseTick++
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = bpm?.toString() ?: "TAP",
                        color = SpotifyGreen,
                        fontSize = if (bpm != null) 46.sp else 32.sp,
                        fontWeight = FontWeight.Black
                    )
                    Text(
                        text = if (bpm != null) "BPM" else str.t("הקש בקצב", "Tap beat"),
                        color = SpotifyWhite.copy(alpha = 0.8f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(vibeLabel, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { tapTimes = emptyList() },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) { Text(str.t("אפס מדידה", "Reset"), color = SpotifyWhite, fontSize = 12.sp) }

                Button(
                    onClick = {
                        val b = bpm ?: 120
                        onDismiss()
                        vm.selectTab(MainTab.SEARCH)
                        vm.performSearch("$b bpm workout music")
                    },
                    enabled = bpm != null && !state.settings.offlineMode,
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1.3f)
                ) {
                    Icon(Icons.Rounded.Search, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("מצא שירים בקצב הזה", "Find Songs at BPM"), fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(18.dp))
        }
    }
}

// =====================================================================
// 8. PINNED QUICK-LAUNCH TRACKS STRIP (For Quick Command Hub)
// =====================================================================

@Composable
fun PinnedQuickTracksStrip(
    state: UiState,
    vm: AppViewModel,
    onTrackPlayed: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val pinned by PinnedQuickTracksStore.pinned.collectAsState()
    LaunchedEffect(Unit) { PinnedQuickTracksStore.ensureLoaded(context) }

    if (pinned.isEmpty()) return
    val lg = LocalLiquidGlass.current

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            str.t("שירים מוצמדים לגישה מהירה (${pinned.size}):", "Pinned Quick-Launch Tracks (${pinned.size}):"),
            color = SpotifySubtle,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(pinned, key = { "pin_${it.id}" }) { trk ->
                Row(
                    modifier = Modifier
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 12.dp) else Modifier.clip(RoundedCornerShape(10.dp)).background(SpotifyCard))
                        .clickable {
                            onTrackPlayed()
                            vm.playTrack(trk, pinned)
                        }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(30.dp), trackId = trk.id, targetSizePx = 96)
                    Spacer(Modifier.width(7.dp))
                    Column(modifier = Modifier.widthIn(max = 115.dp)) {
                        Text(trk.title, color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(trk.artist, color = SpotifySubtle, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        Icons.Rounded.Close,
                        "Unpin",
                        tint = SpotifyMuted,
                        modifier = Modifier.size(14.dp).clickable { PinnedQuickTracksStore.removePin(context, trk.id) }
                    )
                }
            }
        }
    }
}

// =====================================================================
// 9. SETTINGS CARDS (Hardware Boost + Reverb & Daily Power Tools)
// =====================================================================

@Composable
fun HardwareBoostAndReverbSettingsCard(state: UiState, vm: AppViewModel) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val prefs by SonifyDailyToolsStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifyDailyToolsStore.ensureLoaded(context) }

    val lg = LocalLiquidGlass.current
    val dbBoost = (prefs.loudnessBoostPct * 0.09f)

    Card(
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.VolumeUp, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                    Column {
                        Text(str.t("מאיץ עוצמה חומרתי ואקוסטיקת חלל", "Hardware Loudness Boost & Studio Reverb"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                        Text(str.t("מגבר נקי לשירים שקטים והקלטות + אפקט אולם אולפן", "Clean gain boost for quiet tracks & studio room acoustics"), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                }
                if (prefs.loudnessBoostPct > 0 || prefs.reverbMode != StudioReverbMode.OFF) {
                    Text(
                        str.t("אפס", "Reset"),
                        color = SpotifyGreen,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            SonifyDailyToolsStore.update(context) { it.copy(loudnessBoostPct = 0, reverbMode = StudioReverbMode.OFF) }
                            vm.notifyStatus(str.t("הגברה ואקוסטיקה אופסו", "Loudness boost & reverb reset"))
                        }
                    )
                }
            }

            // Loudness Boost Slider
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(str.t("מאיץ עוצמה נקי (Loudness Boost)", "Clean Loudness Boost"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (prefs.loudnessBoostPct == 0) str.t("כבוי", "Off")
                    else "+${String.format(Locale.US, "%.1f", dbBoost)} dB (${prefs.loudnessBoostPct}%)",
                    color = if (prefs.loudnessBoostPct > 0) SpotifyGreen else SpotifySubtle,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Slider(
                    value = prefs.loudnessBoostPct.toFloat(),
                    onValueChange = { nv ->
                        SonifyDailyToolsStore.update(context) { it.copy(loudnessBoostPct = nv.roundToInt()) }
                    },
                    valueRange = 0f..100f,
                    colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen, inactiveTrackColor = SpotifyCard)
                )
            }

            // Studio Reverb Preset Selector
            Text(str.t("אקוסטיקת חלל (Studio Reverb):", "Studio Space Reverb:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(StudioReverbMode.entries) { mode ->
                    FilterChip(
                        selected = prefs.reverbMode == mode,
                        onClick = {
                            SonifyDailyToolsStore.update(context) { it.copy(reverbMode = mode) }
                            vm.notifyStatus(str.t("אקוסטיקה: ${mode.labelHe}", "Reverb: ${mode.labelEn}"))
                        },
                        label = { Text(mode.label(isEn), fontSize = 11.5.sp) }
                    )
                }
            }
        }
    }
}

@Composable
fun DailyPowerToolsSettingsCard(state: UiState, vm: AppViewModel) {
    val context = LocalContext.current
    val str = state.strings
    val prefs by SonifyDailyToolsStore.prefs.collectAsState()
    val goalSnap by SonifyDailyGoalTracker.snapshot.collectAsState()
    val pinned by PinnedQuickTracksStore.pinned.collectAsState()

    LaunchedEffect(Unit) {
        SonifyDailyToolsStore.ensureLoaded(context)
        SonifyDailyGoalTracker.ensureLoaded(context)
        PinnedQuickTracksStore.ensureLoaded(context)
    }

    val lg = LocalLiquidGlass.current
    Card(
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AccessTime, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                Column {
                    Text(str.t("שעון שולחן AMOLED, יעד יומי וכלים שימושיים", "AMOLED Desk Clock, Daily Goal & Handy Tools"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                    Text(
                        str.t("היום: ${goalSnap.todayMinutes}/${prefs.dailyGoalMinutes} דק' • רצף ${goalSnap.streakDays} ימים • ${pinned.size} שירים מוצמדים", "Today: ${goalSnap.todayMinutes}/${prefs.dailyGoalMinutes}m • ${goalSnap.streakDays}d streak • ${pinned.size} pinned"),
                        color = SpotifyGreen,
                        fontSize = 11.5.sp
                    )
                }
            }

            // 1-Tap Launchers for New Tools
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { SonifyDailyOverlaysBridge.openStandbyClock() },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.AccessTime, null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.t("שעון שולחן", "Desk Clock"), fontWeight = FontWeight.ExtraBold, fontSize = 11.5.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { SonifyDailyOverlaysBridge.openDailyGoal() },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.TrendingUp, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(str.t("יעד ורצף", "Goal"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 11.5.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { SonifyDailyOverlaysBridge.openTapTempo() },
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(0.85f)
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("BPM", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 11.5.sp)
                }
            }

            HorizontalDivider(color = SpotifyCard)

            // Standby Desk Clock Preferences
            DailySwitchRow(
                title = str.t("שעון 24 שעות במצב שולחן", "24-Hour Clock in Desk Mode"),
                subtitle = str.t("הצג 23:45 במקום 11:45 PM", "Show 23:45 instead of 11:45 PM"),
                checked = prefs.standbyUse24hClock,
                onCheckedChange = { v -> SonifyDailyToolsStore.update(context) { it.copy(standbyUse24hClock = v) } }
            )
            DailySwitchRow(
                title = str.t("הצג שניות בשעון השולחן", "Show Seconds on Desk Clock"),
                subtitle = str.t("עדכון חי של השניות על המסך", "Live ticking seconds display"),
                checked = prefs.standbyShowSeconds,
                onCheckedChange = { v -> SonifyDailyToolsStore.update(context) { it.copy(standbyShowSeconds = v) } }
            )
            DailySwitchRow(
                title = str.t("הגנת צריבת מסך AMOLED (Anti-Burn-In)", "AMOLED Anti-Burn-In Pixel Drift"),
                subtitle = str.t("מזיז את השעון בעדינות כל דקה למניעת צריבה", "Gently shifts clock pixels every minute"),
                checked = prefs.standbyAntiBurnIn,
                onCheckedChange = { v -> SonifyDailyToolsStore.update(context) { it.copy(standbyAntiBurnIn = v) } }
            )

            // Pinned Tracks Preview inside Settings
            if (pinned.isNotEmpty()) {
                HorizontalDivider(color = SpotifyCard)
                PinnedQuickTracksStrip(state = state, vm = vm, onTrackPlayed = { vm.setShowSettings(false) })
            }
        }
    }
}

@Composable
private fun DailySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = SpotifySubtle, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
