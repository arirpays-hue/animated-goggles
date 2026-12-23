@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.app.ActivityManager
import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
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

// =====================================================================
// 1. USABILITY PREFERENCES & PERSISTENT STORE
// =====================================================================

enum class StartupTabChoice(val labelHe: String, val labelEn: String) {
    HOME("בית", "Home"),
    SEARCH("חיפוש", "Search"),
    LIBRARY("הספרייה שלך", "Library"),
    REMEMBER_LAST("לשונית אחרונה", "Last Tab");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class ResumeRewindScope(val labelHe: String, val labelEn: String) {
    OFF("כבוי", "Off"),
    PODCASTS_ONLY("פודקאסטים וספרים", "Podcasts & Books"),
    ALL_AUDIO("כל השמע", "All Audio");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class QuickProfileMode(val labelHe: String, val labelEn: String, val icon: ImageVector) {
    FOCUS_STUDY("לימודים ופוקוס", "Focus & Study", Icons.Rounded.Timer),
    COMMUTE_CELLULAR("נסיעה וסלולר", "Commute & Cellular", Icons.Rounded.DirectionsCar),
    BEDTIME_NIGHT("שינה ולילה", "Bedtime & Night", Icons.Rounded.Bedtime),
    AUDIOPHILE_WIFI("איכות Wi-Fi", "Audiophile Wi-Fi", Icons.Rounded.HighQuality);

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

enum class BottomNavBarStyle(val labelHe: String, val labelEn: String) {
    LIQUID_GLASS("זכוכית נוזלית", "Liquid Glass"),
    CLASSIC("סגנון רגיל (קלאסי)", "Classic (Regular)");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class SonifyUsabilityPrefs(
    val volumeLongPressSkipEnabled: Boolean = true,
    val doubleBackToExitEnabled: Boolean = true,
    val startupTabChoice: StartupTabChoice = StartupTabChoice.HOME,
    val lastVisitedTab: MainTab = MainTab.HOME,
    val resumeRewindScope: ResumeRewindScope = ResumeRewindScope.PODCASTS_ONLY,
    val resumeRewindSeconds: Int = 5,
    val amoledPureBlackNowPlaying: Boolean = false,
    val keepScreenAwakeNowPlaying: Boolean = false,
    val swipeUpMiniPlayerToExpand: Boolean = true,
    val hapticControlsEnabled: Boolean = true,
    val autoStartPlaybackOnAppLaunch: Boolean = false,
    val nightLyricsDimAlpha: Float = 0f,
    val miniPlayerMorphAnimationEnabled: Boolean = true,
    val bottomNavBarStyle: BottomNavBarStyle = BottomNavBarStyle.LIQUID_GLASS
)

object SonifyUsabilityStore {
    private const val PREF_NAME = "sonify_usability_power_prefs"

    private val _prefs = MutableStateFlow(SonifyUsabilityPrefs())
    val prefs: StateFlow<SonifyUsabilityPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): SonifyUsabilityPrefs {
        if (loaded) return _prefs.value
        synchronized(this) {
            if (loaded) return _prefs.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val loadedPrefs = SonifyUsabilityPrefs(
                volumeLongPressSkipEnabled = p.getBoolean("vol_long_skip", true),
                doubleBackToExitEnabled = p.getBoolean("double_back_exit", true),
                startupTabChoice = runCatching {
                    StartupTabChoice.valueOf(p.getString("startup_tab", StartupTabChoice.HOME.name) ?: StartupTabChoice.HOME.name)
                }.getOrDefault(StartupTabChoice.HOME),
                lastVisitedTab = runCatching {
                    MainTab.valueOf(p.getString("last_tab", MainTab.HOME.name) ?: MainTab.HOME.name)
                }.getOrDefault(MainTab.HOME),
                resumeRewindScope = runCatching {
                    ResumeRewindScope.valueOf(p.getString("rewind_scope", ResumeRewindScope.PODCASTS_ONLY.name) ?: ResumeRewindScope.PODCASTS_ONLY.name)
                }.getOrDefault(ResumeRewindScope.PODCASTS_ONLY),
                resumeRewindSeconds = p.getInt("rewind_sec", 5).coerceIn(2, 15),
                amoledPureBlackNowPlaying = p.getBoolean("amoled_black_np", false),
                keepScreenAwakeNowPlaying = p.getBoolean("keep_awake_np", false),
                swipeUpMiniPlayerToExpand = p.getBoolean("swipe_up_mini", true),
                hapticControlsEnabled = p.getBoolean("haptic_controls", true),
                autoStartPlaybackOnAppLaunch = p.getBoolean("auto_start_launch", false),
                nightLyricsDimAlpha = p.getFloat("night_dim_alpha", 0f).coerceIn(0f, 0.45f),
                miniPlayerMorphAnimationEnabled = p.getBoolean("mini_player_morph_anim", true),
                bottomNavBarStyle = runCatching {
                    BottomNavBarStyle.valueOf(p.getString("bottom_nav_bar_style", BottomNavBarStyle.LIQUID_GLASS.name) ?: BottomNavBarStyle.LIQUID_GLASS.name)
                }.getOrDefault(BottomNavBarStyle.LIQUID_GLASS)
            )
            _prefs.value = loadedPrefs
            loaded = true
            return loadedPrefs
        }
    }

    fun update(context: Context, transform: (SonifyUsabilityPrefs) -> SonifyUsabilityPrefs): SonifyUsabilityPrefs {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("vol_long_skip", next.volumeLongPressSkipEnabled)
            .putBoolean("double_back_exit", next.doubleBackToExitEnabled)
            .putString("startup_tab", next.startupTabChoice.name)
            .putString("last_tab", next.lastVisitedTab.name)
            .putString("rewind_scope", next.resumeRewindScope.name)
            .putInt("rewind_sec", next.resumeRewindSeconds.coerceIn(2, 15))
            .putBoolean("amoled_black_np", next.amoledPureBlackNowPlaying)
            .putBoolean("keep_awake_np", next.keepScreenAwakeNowPlaying)
            .putBoolean("swipe_up_mini", next.swipeUpMiniPlayerToExpand)
            .putBoolean("haptic_controls", next.hapticControlsEnabled)
            .putBoolean("auto_start_launch", next.autoStartPlaybackOnAppLaunch)
            .putFloat("night_dim_alpha", next.nightLyricsDimAlpha.coerceIn(0f, 0.45f))
            .putBoolean("mini_player_morph_anim", next.miniPlayerMorphAnimationEnabled)
            .putString("bottom_nav_bar_style", next.bottomNavBarStyle.name)
            .apply()
        return next
    }

    fun saveLastTab(context: Context, tab: MainTab) {
        val cur = ensureLoaded(context)
        if (cur.lastVisitedTab == tab) return
        _prefs.value = cur.copy(lastVisitedTab = tab)
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("last_tab", tab.name).apply()
    }

    fun resolveStartupTab(context: Context): MainTab {
        val cfg = ensureLoaded(context)
        return when (cfg.startupTabChoice) {
            StartupTabChoice.HOME -> MainTab.HOME
            StartupTabChoice.SEARCH -> MainTab.SEARCH
            StartupTabChoice.LIBRARY -> MainTab.LIBRARY
            StartupTabChoice.REMEMBER_LAST -> cfg.lastVisitedTab
        }
    }

    fun computeResumeRewindMs(context: Context, isPodcastOrBook: Boolean): Long {
        val cfg = ensureLoaded(context)
        val applies = when (cfg.resumeRewindScope) {
            ResumeRewindScope.OFF -> false
            ResumeRewindScope.PODCASTS_ONLY -> isPodcastOrBook
            ResumeRewindScope.ALL_AUDIO -> true
        }
        return if (applies) cfg.resumeRewindSeconds.coerceIn(2, 15) * 1000L else 0L
    }

    fun resetToDefaults(context: Context) {
        val def = SonifyUsabilityPrefs()
        _prefs.value = def
        loaded = true
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }

    fun reloadFromDisk(context: Context) {
        loaded = false
        ensureLoaded(context)
    }
}

data class MiniPlayerAnimStatus(
    val effectiveEnabled: Boolean,
    val isAutoDisabled: Boolean = false,
    val reasonHe: String? = null,
    val reasonEn: String? = null
) {
    fun reason(isEn: Boolean): String = (if (isEn) reasonEn else reasonHe).orEmpty()
}

/**
 * Automatically protects weak/low-RAM/power-saving devices from frame drops during
 * the continuous Mini-Player -> Now Playing Container Transform morph animation.
 */
object SonifyMiniPlayerAnimGuard {
    @Volatile private var cachedHwWeak: Boolean? = null
    @Volatile private var cachedRamGb: Float = 0f
    @Volatile private var cachedCores: Int = 0

    fun isHardwareWeakForMorph(context: Context): Boolean {
        cachedHwWeak?.let { return it }
        val appCtx = context.applicationContext
        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }
        val totalBytes = memInfo.totalMem
        val totalGb = if (totalBytes > 0L) totalBytes.toFloat() / (1024f * 1024f * 1024f) else 6f
        val cores = Runtime.getRuntime().availableProcessors()
        val isLowRam = am?.isLowRamDevice == true
        val weak = isLowRam || (totalBytes > 0L && totalGb < 3.4f) || cores <= 4
        cachedRamGb = totalGb
        cachedCores = cores
        cachedHwWeak = weak
        return weak
    }

    fun evaluate(
        context: Context,
        usabilityPrefs: SonifyUsabilityPrefs,
        isLowEndTurboActive: Boolean,
        performanceMode: PerformanceMotionMode
    ): MiniPlayerAnimStatus {
        if (!usabilityPrefs.miniPlayerMorphAnimationEnabled) {
            return MiniPlayerAnimStatus(effectiveEnabled = false, isAutoDisabled = false)
        }
        val appCtx = context.applicationContext
        val hwWeak = isHardwareWeakForMorph(appCtx)
        val pm = appCtx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val powerSave = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)
        val sysAnimScale = runCatching {
            Settings.Global.getFloat(appCtx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)

        return when {
            sysAnimScale == 0f -> MiniPlayerAnimStatus(
                effectiveEnabled = false,
                isAutoDisabled = true,
                reasonHe = "אנימציות המערכת כבויות בהגדרות אנדרואיד",
                reasonEn = "System animations are disabled in Android settings"
            )
            isLowEndTurboActive -> MiniPlayerAnimStatus(
                effectiveEnabled = false,
                isAutoDisabled = true,
                reasonHe = "בוטל אוטומטית כי מצב טורבו למכשירים חלשים פעיל",
                reasonEn = "Auto-disabled while Low-End Device Turbo is active"
            )
            performanceMode != PerformanceMotionMode.FULL_60FPS -> MiniPlayerAnimStatus(
                effectiveEnabled = false,
                isAutoDisabled = true,
                reasonHe = "בוטל אוטומטית בפרופיל ביצועים קל / חסכוני",
                reasonEn = "Auto-disabled in Lightweight / Battery motion profile"
            )
            hwWeak -> {
                val ramPart = if (cachedRamGb > 0f) String.format(java.util.Locale.US, "%.1fGB RAM", cachedRamGb) else ""
                val hwSpec = listOf(ramPart, "${cachedCores} Cores").filter { it.isNotBlank() }.joinToString(" • ")
                MiniPlayerAnimStatus(
                    effectiveEnabled = false,
                    isAutoDisabled = true,
                    reasonHe = "בוטל אוטומטית — מכשיר חלש מדי לאנימציה ($hwSpec)",
                    reasonEn = "Auto-disabled — device hardware too weak ($hwSpec)"
                )
            }
            powerSave -> MiniPlayerAnimStatus(
                effectiveEnabled = false,
                isAutoDisabled = true,
                reasonHe = "בוטל אוטומטית במצב חיסכון בסוללה",
                reasonEn = "Auto-disabled while Battery Saver is active"
            )
            else -> MiniPlayerAnimStatus(effectiveEnabled = true, isAutoDisabled = false)
        }
    }
}

// =====================================================================
// 2. OVERLAY LAUNCH BRIDGE (Opens Quick Hub & Focus Timer from Anywhere)
// =====================================================================

object SonifyQuickOverlaysBridge {
    private val _showQuickHub = MutableStateFlow(false)
    val showQuickHub: StateFlow<Boolean> = _showQuickHub.asStateFlow()

    private val _showFocusTimer = MutableStateFlow(false)
    val showFocusTimer: StateFlow<Boolean> = _showFocusTimer.asStateFlow()

    fun openQuickHub() { _showQuickHub.value = true }
    fun closeQuickHub() { _showQuickHub.value = false }

    fun openFocusTimer() {
        _showQuickHub.value = false
        _showFocusTimer.value = true
    }
    fun closeFocusTimer() { _showFocusTimer.value = false }
}

// =====================================================================
// 3. BUILT-IN POMODORO FOCUS / STUDY TIMER ENGINE
// =====================================================================

data class FocusPomodoroState(
    val active: Boolean = false,
    val isPaused: Boolean = false,
    val isBreakPhase: Boolean = false,
    val remainingSec: Int = 0,
    val focusMinutes: Int = 25,
    val breakMinutes: Int = 5,
    val completedCycles: Int = 0,
    val pauseMusicOnBreak: Boolean = true,
    val resumeMusicOnFocus: Boolean = true
) {
    fun formattedClock(): String {
        val sec = remainingSec.coerceAtLeast(0)
        return "%02d:%02d".format(sec / 60, sec % 60)
    }
}

object SonifyFocusPomodoroManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tickJob: Job? = null

    private val _state = MutableStateFlow(FocusPomodoroState())
    val state: StateFlow<FocusPomodoroState> = _state.asStateFlow()

    fun start(
        focusMin: Int,
        breakMin: Int,
        pauseMusicOnBreak: Boolean,
        resumeMusicOnFocus: Boolean,
        vm: AppViewModel
    ) {
        val safeFocus = focusMin.coerceIn(1, 180)
        val safeBreak = breakMin.coerceIn(1, 60)
        tickJob?.cancel()
        _state.value = FocusPomodoroState(
            active = true,
            isPaused = false,
            isBreakPhase = false,
            remainingSec = safeFocus * 60,
            focusMinutes = safeFocus,
            breakMinutes = safeBreak,
            completedCycles = 0,
            pauseMusicOnBreak = pauseMusicOnBreak,
            resumeMusicOnFocus = resumeMusicOnFocus
        )
        val str = vm.uiState.value.strings
        vm.notifyStatus(str.t("טיימר פוקוס הופעל ($safeFocus דק׳ לימוד / $safeBreak דק׳ הפסקה)", "Focus timer started (${safeFocus}m focus / ${safeBreak}m break)"))
        launchLoop(vm)
    }

    fun togglePause() {
        val cur = _state.value
        if (!cur.active) return
        _state.update { it.copy(isPaused = !it.isPaused) }
    }

    fun extendMinutes(extraMin: Int) {
        val cur = _state.value
        if (!cur.active) return
        _state.update { it.copy(remainingSec = (it.remainingSec + extraMin * 60).coerceAtLeast(60)) }
    }

    fun skipPhase(vm: AppViewModel) {
        val cur = _state.value
        if (!cur.active) return
        transitionPhase(vm)
    }

    fun stop() {
        tickJob?.cancel()
        tickJob = null
        _state.update { it.copy(active = false, isPaused = false, isBreakPhase = false, remainingSec = 0) }
    }

    private fun launchLoop(vm: AppViewModel) {
        tickJob?.cancel()
        tickJob = scope.launch {
            while (isActive && _state.value.active) {
                delay(1_000L)
                val cur = _state.value
                if (!cur.active) break
                if (cur.isPaused) continue
                if (cur.remainingSec > 1) {
                    _state.update { it.copy(remainingSec = it.remainingSec - 1) }
                } else {
                    transitionPhase(vm)
                }
            }
        }
    }

    private fun transitionPhase(vm: AppViewModel) {
        val cur = _state.value
        val str = vm.uiState.value.strings
        if (!cur.isBreakPhase) {
            _state.update {
                it.copy(
                    isBreakPhase = true,
                    remainingSec = it.breakMinutes * 60,
                    completedCycles = it.completedCycles + 1
                )
            }
            if (cur.pauseMusicOnBreak && vm.uiState.value.isPlaying) {
                vm.setPlayingExplicit(false)
            }
            vm.notifyStatus(str.t("סבב פוקוס הושלם! הפסקה של ${cur.breakMinutes} דק׳", "Focus session done! ${cur.breakMinutes}m break"))
        } else {
            _state.update {
                it.copy(
                    isBreakPhase = false,
                    remainingSec = it.focusMinutes * 60
                )
            }
            if (cur.resumeMusicOnFocus && vm.uiState.value.currentTrack != null && !vm.uiState.value.isPlaying) {
                vm.setPlayingExplicit(true)
            }
            vm.notifyStatus(str.t("ההפסקה הסתיימה — מתחילים סבב פוקוס (${cur.focusMinutes} דק׳)", "Break over — starting ${cur.focusMinutes}m focus"))
        }
    }
}

// =====================================================================
// 4. 1-TAP SMART USAGE PROFILES APPLIER
// =====================================================================

fun applyQuickUsageProfile(context: Context, mode: QuickProfileMode, vm: AppViewModel) {
    val curSettings = vm.uiState.value.settings
    val str = vm.uiState.value.strings
    when (mode) {
        QuickProfileMode.FOCUS_STUDY -> {
            SonifyUsabilityStore.update(context) {
                it.copy(keepScreenAwakeNowPlaying = true, doubleBackToExitEnabled = true)
            }
            SonifyFocusPomodoroManager.start(
                focusMin = 25,
                breakMin = 5,
                pauseMusicOnBreak = true,
                resumeMusicOnFocus = true,
                vm = vm
            )
            vm.notifyStatus(str.t("פרופיל לימודים הופעל • טיימר 25/5 + מסך דולק", "Study Profile ON • 25/5 Pomodoro + Keep Awake"))
        }

        QuickProfileMode.COMMUTE_CELLULAR -> {
            SonifyUsabilityStore.update(context) {
                it.copy(volumeLongPressSkipEnabled = true, resumeRewindScope = ResumeRewindScope.ALL_AUDIO)
            }
            vm.updateSettings(
                curSettings.copy(
                    dataSaver = true,
                    audioBufferProfile = AudioBufferProfile.HIGH_STABILITY,
                    keepWakeLockAudio = true,
                    autoVideoOnWifi = false
                )
            )
            vm.notifyStatus(str.t("פרופיל נסיעה הופעל • חיסכון בנתונים + Buffer 60s + דילוג בווליום", "Commute Profile ON • Data Saver + 60s Buffer + Vol Skip"))
        }

        QuickProfileMode.BEDTIME_NIGHT -> {
            SonifyUsabilityStore.update(context) {
                it.copy(amoledPureBlackNowPlaying = true, nightLyricsDimAlpha = 0.25f)
            }
            vm.setSleepTimer(30)
            vm.notifyStatus(str.t("פרופיל שינה הופעל • AMOLED שחור + עמעום לילה + טיימר 30 דק׳", "Bedtime Profile ON • AMOLED Black + Dimmer + 30m Sleep"))
        }

        QuickProfileMode.AUDIOPHILE_WIFI -> {
            SonifyUsabilityStore.update(context) {
                it.copy(amoledPureBlackNowPlaying = false, nightLyricsDimAlpha = 0f)
            }
            vm.updateSettings(
                curSettings.copy(
                    dataSaver = false,
                    wifiQuality = curSettings.streamSource.clampQuality(AudioQuality.VERY_HIGH),
                    adaptiveAudioEnabled = true,
                    gaplessPlayback = true,
                    normalizeVolume = true
                )
            )
            vm.notifyStatus(str.t("פרופיל איכות Wi-Fi הופעל • איכות מקסימלית + התאמת סאונד", "Audiophile Wi-Fi Profile ON • Max Quality + Adaptive Sound"))
        }
    }
}

// =====================================================================
// 5. FLOATING FOCUS TIMER PILL (Top of App When Active)
// =====================================================================

@Composable
fun FocusPomodoroFloatingPill(
    vm: AppViewModel,
    isEn: Boolean,
    modifier: Modifier = Modifier
) {
    val focus by SonifyFocusPomodoroManager.state.collectAsState()
    AnimatedVisibility(
        visible = focus.active,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(if (focus.isBreakPhase) Color(0xEE1E3264) else lgHighlightTint())
                .clickable { SonifyQuickOverlaysBridge.openFocusTimer() }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(
                imageVector = if (focus.isBreakPhase) Icons.Rounded.Spa else Icons.Rounded.Timer,
                contentDescription = null,
                tint = lgAccent(),
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = buildString {
                    append(if (focus.isBreakPhase) (if (isEn) "Break" else "הפסקה") else (if (isEn) "Focus" else "פוקוס"))
                    append(" • ")
                    append(focus.formattedClock())
                },
                color = SpotifyWhite,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Icon(
                imageVector = if (focus.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                contentDescription = "Pause/Resume",
                tint = lgAccent(),
                modifier = Modifier.size(16.dp).clickable { SonifyFocusPomodoroManager.togglePause() }
            )
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Stop",
                tint = SpotifySubtle,
                modifier = Modifier.size(15.dp).clickable {
                    SonifyFocusPomodoroManager.stop()
                    vm.notifyStatus(if (isEn) "Focus timer stopped" else "טיימר הפוקוס נעצר")
                }
            )
        }
    }
}

// =====================================================================
// 6. QUICK COMMAND HUB SHEET (Long-Press MiniPlayer or Settings)
// =====================================================================

@Composable
fun QuickCommandHubSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val usability by SonifyUsabilityStore.prefs.collectAsState()
    val lgDesignPrefs by LiquidGlassDesignStore.prefs.collectAsState()
    val focus by SonifyFocusPomodoroManager.state.collectAsState()
    LaunchedEffect(Unit) {
        SonifyUsabilityStore.ensureLoaded(context)
        LiquidGlassDesignStore.ensureLoaded(context)
    }

    val lgRuntime = LocalLiquidGlass.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = liquidGlassSheetContainerColor(lgRuntime),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Bolt, null, tint = lgAccent(), modifier = Modifier.size(22.dp))
                    Text(str.t("מרכז פקודות מהיר", "Quick Command Hub"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                }
                Text(
                    str.t("לחיצה ארוכה על הנגן", "Long-press mini-player"),
                    color = SpotifySubtle,
                    fontSize = 11.sp
                )
            }

            // 1. 1-Tap Sleep Timer Row
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = state.sleepMinutesLeft?.let { str.t("טיימר שינה פעיל: נותרו $it דק׳", "Sleep Timer Active: ${it}m left") }
                        ?: if (state.sleepEndOfTrack) str.t("טיימר שינה: בסיום השיר", "Sleep Timer: End of track")
                        else str.t("טיימר שינה מהיר:", "Quick Sleep Timer:"),
                    color = lgAccent(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(listOf(15, 30, 45, 60)) { min ->
                        FilterChip(
                            selected = state.sleepMinutesLeft == min,
                            onClick = { vm.setSleepTimer(min); onDismiss() },
                            label = { Text("${min}m", fontSize = 12.sp) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.sleepEndOfTrack,
                            onClick = { vm.setSleepEndOfTrack(); onDismiss() },
                            label = { Text(str.t("סיום שיר", "End of Song"), fontSize = 12.sp) }
                        )
                    }
                    if (state.sleepMinutesLeft != null || state.sleepEndOfTrack) {
                        item {
                            FilterChip(
                                selected = false,
                                onClick = { vm.setSleepTimer(0) },
                                label = { Text(str.t("בטל", "Off"), color = Color(0xFFFF8A80), fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }

            // 2. Quick Toggles Grid
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    QuickHubTile(
                        icon = Icons.Rounded.CloudOff,
                        label = str.t("מצב אופליין", "Offline Mode"),
                        active = state.settings.offlineMode,
                        modifier = Modifier.weight(1f)
                    ) {
                        vm.updateSettings(state.settings.copy(offlineMode = !state.settings.offlineMode))
                    }
                    QuickHubTile(
                        icon = Icons.Rounded.Timer,
                        label = if (focus.active) focus.formattedClock() else str.t("טיימר פוקוס", "Focus Timer"),
                        active = focus.active,
                        modifier = Modifier.weight(1f)
                    ) {
                        SonifyQuickOverlaysBridge.openFocusTimer()
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    QuickHubTile(
                        icon = Icons.Rounded.DarkMode,
                        label = str.t("AMOLED שחור", "AMOLED Black"),
                        active = usability.amoledPureBlackNowPlaying,
                        modifier = Modifier.weight(1f)
                    ) {
                        SonifyUsabilityStore.update(context) { it.copy(amoledPureBlackNowPlaying = !it.amoledPureBlackNowPlaying) }
                    }
                    QuickHubTile(
                        icon = Icons.Rounded.LightMode,
                        label = str.t("מסך דולק בנגן", "Keep Awake"),
                        active = usability.keepScreenAwakeNowPlaying,
                        modifier = Modifier.weight(1f)
                    ) {
                        SonifyUsabilityStore.update(context) { it.copy(keepScreenAwakeNowPlaying = !it.keepScreenAwakeNowPlaying) }
                    }
                }
                val isLiquidModeOn = lgDesignPrefs.designMode == AppDesignMode.LIQUID_GLASS
                QuickHubTile(
                    icon = Icons.Rounded.AutoAwesome,
                    label = if (isLiquidModeOn) str.t("מצב זכוכית נוזלית: פעיל", "Liquid Glass Mode: ON") else str.t("הפעל מצב זכוכית נוזלית", "Enable Liquid Glass Mode"),
                    active = isLiquidModeOn,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val nextMode = if (isLiquidModeOn) AppDesignMode.CLASSIC else AppDesignMode.LIQUID_GLASS
                    LiquidGlassDesignStore.update(context) { it.copy(designMode = nextMode) }
                    if (nextMode == AppDesignMode.LIQUID_GLASS) {
                        SonifyUsabilityStore.update(context) { it.copy(bottomNavBarStyle = BottomNavBarStyle.LIQUID_GLASS) }
                    }
                    vm.notifyStatus(
                        if (nextMode == AppDesignMode.LIQUID_GLASS) str.t("מצב זכוכית נוזלית הופעל", "Liquid Glass Mode ON")
                        else str.t("עבר למצב הרגיל", "Switched to Classic Mode")
                    )
                }
            }

            // 2.5 Pinned Quick-Launch Tracks & Quick Folders
            PinnedQuickTracksStrip(state = state, vm = vm, onTrackPlayed = onDismiss)
            QuickHubFoldersStrip(state = state, vm = vm, onFolderOpened = onDismiss)

            // 2.6 Handy Daily Tools (AMOLED Desk Clock, Daily Goal & Streak, Tap Tempo BPM)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                QuickHubTile(Icons.Rounded.AccessTime, str.t("שעון שולחן", "Desk Clock"), false, Modifier.weight(1f)) {
                    SonifyDailyOverlaysBridge.openStandbyClock()
                }
                QuickHubTile(Icons.Rounded.TrendingUp, str.t("יעד ורצף", "Daily Goal"), false, Modifier.weight(1f)) {
                    SonifyDailyOverlaysBridge.openDailyGoal()
                }
                QuickHubTile(Icons.Rounded.GraphicEq, "BPM", false, Modifier.weight(0.75f)) {
                    SonifyDailyOverlaysBridge.openTapTempo()
                }
            }

            // 3. 1-Tap Profiles
            Text(str.t("פרופילי שימוש בלחיצה אחת:", "1-Tap Smart Profiles:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(QuickProfileMode.entries) { mode ->
                    AssistChip(
                        onClick = { applyQuickUsageProfile(context, mode, vm); onDismiss() },
                        leadingIcon = { Icon(mode.icon, null, tint = lgAccent(), modifier = Modifier.size(16.dp)) },
                        label = { Text(mode.label(isEn), fontSize = 12.sp) }
                    )
                }
            }

            // 4. Instant Jump Shortcuts
            Text(str.t("קפיצה מהירה:", "Quick Jump:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                QuickHubTile(Icons.Rounded.Favorite, str.t("אהובים", "Liked"), false, Modifier.weight(1f)) {
                    onDismiss(); vm.openLikedSongsPlaylist()
                }
                QuickHubTile(Icons.Rounded.DownloadDone, str.t("אופליין", "Offline"), false, Modifier.weight(1f)) {
                    onDismiss(); vm.openOfflineDownloadsPlaylist()
                }
                QuickHubTile(Icons.Rounded.ChatBubbleOutline, str.t("צ'אט חי", "Chat"), false, Modifier.weight(1f)) {
                    onDismiss(); vm.setShowMessagesSheet(true)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                QuickHubTile(Icons.Rounded.Equalizer, str.t("אקולייזר", "EQ"), state.settings.eqEnabled, Modifier.weight(1f)) {
                    onDismiss(); vm.setShowSettings(true); vm.setSettingsSection(SettingsSection.EQUALIZER)
                }
                QuickHubTile(Icons.Rounded.Devices, str.t("מכשירים / Jam", "Devices"), state.jamState.active, Modifier.weight(1f)) {
                    onDismiss(); vm.setShowDevicesSheet(true)
                }
                QuickHubTile(Icons.Rounded.Speed, "${String.format(java.util.Locale.US, "%.2fx", state.settings.playbackSpeed)}", kotlin.math.abs(state.settings.playbackSpeed - 1f) > 0.01f, Modifier.weight(1f)) {
                    SonifyExtraOverlaysBridge.openFineSpeedTuner()
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun QuickHubTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val lg = LocalLiquidGlass.current
    val tileAccent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    Row(
        modifier = modifier
            .then(
                if (lg.isActive) {
                    Modifier
                        .liquidGlassCard(
                            cornerRadius = 15.dp,
                            tintColor = if (active) tileAccent else Color.White,
                            tintStrength = if (active) 0.34f else 0.06f,
                            activeGlow = active
                        )
                        .liquidGlassClickable(cornerRadius = 15.dp, onClick = onClick)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) lgHighlightTint() else lgCardBg())
                        .clickable(onClick = onClick)
                }
            )
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = if (active) tileAccent else SpotifyWhite, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = if (active) tileAccent else SpotifyWhite,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// =====================================================================
// 7. POMODORO FOCUS TIMER SHEET
// =====================================================================

@Composable
fun FocusPomodoroSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val focus by SonifyFocusPomodoroManager.state.collectAsState()
    var focusMin by remember { mutableIntStateOf(focus.focusMinutes) }
    var breakMin by remember { mutableIntStateOf(focus.breakMinutes) }
    var pauseOnBreak by remember { mutableStateOf(focus.pauseMusicOnBreak) }
    var resumeOnFocus by remember { mutableStateOf(focus.resumeMusicOnFocus) }

    val lgRuntime = LocalLiquidGlass.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = liquidGlassSheetContainerColor(lgRuntime),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(str.t("טיימר פוקוס ולימודים (Pomodoro)", "Pomodoro Focus & Study Timer"), fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)

            if (focus.active) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = if (focus.isBreakPhase) Color(0xFF1E3264) else lgHighlightTint()),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            if (focus.isBreakPhase) str.t("זמן הפסקה", "Break Time") else str.t("זמן פוקוס", "Focus Session"),
                            color = lgAccent(),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(focus.formattedClock(), color = SpotifyWhite, fontSize = 44.sp, fontWeight = FontWeight.Black)
                        Text(
                            str.t("סבבים שהושלמו: ${focus.completedCycles}", "Completed cycles: ${focus.completedCycles}"),
                            color = SpotifySubtle,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                onClick = { SonifyFocusPomodoroManager.togglePause() },
                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (focus.isPaused) str.t("המשך", "Resume") else str.t("השהה", "Pause"), fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = { SonifyFocusPomodoroManager.extendMinutes(5) },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(0.8f)
                            ) { Text("+5m", color = SpotifyWhite, fontWeight = FontWeight.Bold) }
                            OutlinedButton(
                                onClick = { SonifyFocusPomodoroManager.skipPhase(vm) },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(0.9f)
                            ) { Text(str.t("דלג שלב", "Skip"), color = SpotifyWhite, fontSize = 12.sp) }
                        }
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { SonifyFocusPomodoroManager.stop() }) {
                            Text(str.t("עצור טיימר", "Stop Timer"), color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                Text(
                    str.t("בחר תבנית עבודה/לימוד — המוזיקה תיעצר ותתחדש אוטומטית בין פוקוס להפסקה.", "Pick a focus preset — music auto-pauses for breaks and resumes on focus."),
                    color = SpotifySubtle,
                    fontSize = 12.sp
                )
                val presets = listOf(15 to 3, 25 to 5, 45 to 10, 60 to 10)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    presets.forEach { (f, b) ->
                        val sel = focusMin == f && breakMin == b
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (sel) lgAccent() else lgCardBg())
                                .clickable { focusMin = f; breakMin = b }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("$f/$b", color = if (sel) Color.Black else SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(str.t("השהה מוזיקה אוטומטית בהפסקה", "Auto-pause music on break"), color = SpotifyWhite, fontSize = 13.5.sp)
                    Switch(checked = pauseOnBreak, onCheckedChange = { pauseOnBreak = it }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(str.t("המשך מוזיקה אוטומטית בסבב פוקוס", "Auto-resume music on focus"), color = SpotifyWhite, fontSize = 13.5.sp)
                    Switch(checked = resumeOnFocus, onCheckedChange = { resumeOnFocus = it }, colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent()))
                }
                Button(
                    onClick = {
                        SonifyFocusPomodoroManager.start(focusMin, breakMin, pauseOnBreak, resumeOnFocus, vm)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("התחל פוקוס ($focusMin דק׳)", "Start Focus (${focusMin}m)"), fontWeight = FontWeight.ExtraBold)
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

// =====================================================================
// 8. DEDICATED SETTINGS CARD (Wired into Features & UI Sections)
// =====================================================================

@Composable
fun UsabilityAndQuickToolsSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val prefs by SonifyUsabilityStore.prefs.collectAsState()
    val turboPolicy by LowEndDeviceTurboBooster.policy.collectAsState()
    val smartUx by SonifySmartPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        SonifyUsabilityStore.ensureLoaded(context)
        LowEndDeviceTurboBooster.ensureLoaded(context)
        SonifySmartPrefsStore.ensureLoaded(context)
    }
    val miniAnimStatus = remember(prefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
        SonifyMiniPlayerAnimGuard.evaluate(context, prefs, turboPolicy.isLowEndActive, smartUx.performanceMode)
    }

    val lg = LocalLiquidGlass.current
    val uiAccent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    Card(
        modifier = Modifier.fillMaxWidth().then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Bolt, null, tint = uiAccent, modifier = Modifier.size(20.dp))
                    Text(
                        str.t("נוחות שימוש, קיצורים וטיימר פוקוס", "Usability, Controls & Focus Tools"),
                        color = uiAccent,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                }
            }

            // 1-Tap Smart Profiles Strip
            Text(str.t("פרופילי שימוש בלחיצה אחת:", "1-Tap Usage Profiles:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(QuickProfileMode.entries) { mode ->
                    AssistChip(
                        onClick = { applyQuickUsageProfile(context, mode, vm) },
                        leadingIcon = { Icon(mode.icon, null, tint = lgAccent(), modifier = Modifier.size(16.dp)) },
                        label = { Text(mode.label(isEn), fontSize = 12.sp) }
                    )
                }
            }

            HorizontalDivider(color = lgCardBg())

            // Startup Tab Choice
            Text(str.t("מסך פתיחה בהפעלת האפליקציה:", "Startup Screen on App Launch:"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(StartupTabChoice.entries) { choice ->
                    FilterChip(
                        selected = prefs.startupTabChoice == choice,
                        onClick = { SonifyUsabilityStore.update(context) { it.copy(startupTabChoice = choice) } },
                        label = { Text(choice.label(isEn), fontSize = 11.5.sp) }
                    )
                }
            }

            // Smart Resume Rewind
            Text(str.t("החזרה אוטומטית אחורה אחרי השהיה (>10 שניות):", "Auto-Rewind After Pause (>10s):"), color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(ResumeRewindScope.entries) { scopeOpt ->
                    FilterChip(
                        selected = prefs.resumeRewindScope == scopeOpt,
                        onClick = { SonifyUsabilityStore.update(context) { it.copy(resumeRewindScope = scopeOpt) } },
                        label = { Text(scopeOpt.label(isEn), fontSize = 11.5.sp) }
                    )
                }
            }
            if (prefs.resumeRewindScope != ResumeRewindScope.OFF) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(3, 5, 10).forEach { sec ->
                        FilterChip(
                            selected = prefs.resumeRewindSeconds == sec,
                            onClick = { SonifyUsabilityStore.update(context) { it.copy(resumeRewindSeconds = sec) } },
                            label = { Text("-${sec}s", fontSize = 11.5.sp) }
                        )
                    }
                }
            }

            HorizontalDivider(color = lgCardBg())

            // Bottom Navigation Bar Style Selector (Liquid Glass vs Regular/Classic)
            Text(
                str.t("סגנון הסרגל התחתון (ארבעת הסמלים):", "Bottom Navigation Bar Style:"),
                color = SpotifyWhite,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                if (prefs.bottomNavBarStyle == BottomNavBarStyle.LIQUID_GLASS) {
                    str.t("עדשת זכוכית נוזלית אינטראקטיבית עם החלקה והגדלה אופטית", "Interactive refractive Liquid Glass lens with smooth slide & magnification")
                } else {
                    str.t("סרגל תחתון נקי ורגיל ללא בועת זכוכית נוזלית", "Clean regular bottom bar without Liquid Glass lens")
                },
                color = SpotifySubtle,
                fontSize = 11.sp
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(BottomNavBarStyle.entries) { styleOpt ->
                    FilterChip(
                        selected = prefs.bottomNavBarStyle == styleOpt,
                        onClick = {
                            SonifyUsabilityStore.update(context) { it.copy(bottomNavBarStyle = styleOpt) }
                            vm.notifyStatus(
                                if (styleOpt == BottomNavBarStyle.LIQUID_GLASS) {
                                    str.t("סגנון זכוכית נוזלית הופעל", "Liquid Glass style enabled")
                                } else {
                                    str.t("עבר לסגנון הסרגל הרגיל", "Switched to Regular style")
                                }
                            )
                        },
                        leadingIcon = {
                            Icon(
                                if (styleOpt == BottomNavBarStyle.LIQUID_GLASS) Icons.Rounded.AutoAwesome else Icons.Rounded.ViewAgenda,
                                null,
                                tint = if (prefs.bottomNavBarStyle == styleOpt) lgAccent() else SpotifySubtle,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text(styleOpt.label(isEn), fontSize = 12.sp) }
                    )
                }
            }

            if (prefs.bottomNavBarStyle == BottomNavBarStyle.LIQUID_GLASS) {
                var showDockSlidersInline by remember { mutableStateOf(false) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(lgCardBg())
                        .clickable { showDockSlidersInline = !showDockSlidersInline }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Tune, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                str.t("מחוונים והתאמה מלאה לסרגל התחתון", "Bottom Bar Optical Sliders & Tuning"),
                                color = SpotifyWhite,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t("טשטוש, שבירת אור, השתקפות, עובי, צל, פינות וגמישות", "Blur, refraction, reflections, thickness, shadow, corners & bounce"),
                                color = SpotifySubtle,
                                fontSize = 10.5.sp
                            )
                        }
                    }
                    Icon(
                        imageVector = if (showDockSlidersInline) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = lgAccent()
                    )
                }
                AnimatedVisibility(visible = showDockSlidersInline) {
                    BottomNavLiquidGlassSlidersCard(
                        state = state,
                        vm = vm,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }

            HorizontalDivider(color = lgCardBg())

            // Core Usability Toggles
            UsabilitySwitchRow(
                title = str.t("אנימציית הגדלת המיני-נגן", "Mini-Player Expand Morph Animation"),
                subtitle = when {
                    miniAnimStatus.isAutoDisabled -> miniAnimStatus.reason(isEn)
                    !prefs.miniPlayerMorphAnimationEnabled -> str.t("כבוי • מעבר מיידי ללא אנימציה בין המיני-נגן למסך השיר", "Off • Instant zero-latency transition to Now Playing")
                    else -> str.t("מורפינג חלק מהמיני-נגן למסך המוזיקה (מתבטל אוטומטית במכשיר חלש)", "Smooth morph from mini-player to full player (auto-off on weak devices)")
                },
                checked = prefs.miniPlayerMorphAnimationEnabled && !miniAnimStatus.isAutoDisabled,
                enabled = !miniAnimStatus.isAutoDisabled,
                subtitleColor = if (miniAnimStatus.isAutoDisabled) Color(0xFFFFC107) else SpotifySubtle
            ) { on -> SonifyUsabilityStore.update(context) { it.copy(miniPlayerMorphAnimationEnabled = on) } }

            UsabilitySwitchRow(
                title = str.t("דילוג שירים בלחיצה ארוכה על כפתורי הווליום", "Long-Press Volume Keys to Skip Tracks"),
                subtitle = str.t("לחיצה קצרה משנה ווליום • לחיצה ארוכה מדלגת הבא/הקודם", "Short press changes volume • Long press skips next/prev"),
                checked = prefs.volumeLongPressSkipEnabled
            ) { on -> SonifyUsabilityStore.update(context) { it.copy(volumeLongPressSkipEnabled = on) } }

            UsabilitySwitchRow(
                title = str.t("לחיצה כפולה על 'חזור' ליציאה מהאפליקציה", "Double-Back to Exit Protection"),
                subtitle = str.t("מונע סגירה בטעות של OmniBeat ממסך הבית", "Prevents accidentally closing OmniBeat from Home"),
                checked = prefs.doubleBackToExitEnabled
            ) { on -> SonifyUsabilityStore.update(context) { it.copy(doubleBackToExitEnabled = on) } }

            UsabilitySwitchRow(
                title = str.t("מסך נגן שחור מוחלט (AMOLED Pure Black)", "Pure Black AMOLED Now Playing"),
                subtitle = str.t("חוסך סוללה במסכי OLED ונעים יותר לעיניים בלילה", "Saves OLED battery & gentler at night"),
                checked = prefs.amoledPureBlackNowPlaying
            ) { on -> SonifyUsabilityStore.update(context) { it.copy(amoledPureBlackNowPlaying = on) } }

            UsabilitySwitchRow(
                title = str.t("השאר מסך דולק במסך השיר והמילים", "Keep Screen Awake on Now Playing"),
                subtitle = str.t("שימושי לקריאת מילים, קריוקי או כשהטלפון על מעמד", "Great for lyrics, karaoke or desk stands"),
                checked = prefs.keepScreenAwakeNowPlaying
            ) { on -> SonifyUsabilityStore.update(context) { it.copy(keepScreenAwakeNowPlaying = on) } }

            UsabilitySwitchRow(
                title = str.t("המשך ניגון אוטומטי בפתיחת האפליקציה", "Auto-Play Last Track on App Launch"),
                subtitle = str.t("מתחיל לנגן מיד כששחזור הסשן טוען את השיר האחרון", "Automatically plays when session restore loads"),
                checked = prefs.autoStartPlaybackOnAppLaunch
            ) { on -> SonifyUsabilityStore.update(context) { it.copy(autoStartPlaybackOnAppLaunch = on) } }

            // Night Eye-Comfort Dimmer Slider
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(str.t("עמעום לילה למסך הנגן", "Night Screen Dimmer (Now Playing)"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("${(prefs.nightLyricsDimAlpha * 100).toInt()}%", color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = prefs.nightLyricsDimAlpha,
                onValueChange = { v -> SonifyUsabilityStore.update(context) { it.copy(nightLyricsDimAlpha = v) } },
                valueRange = 0f..0.45f,
                colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent())
            )

            // Action Buttons for Quick Hub & Pomodoro Timer
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { SonifyQuickOverlaysBridge.openQuickHub() },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.7f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Bolt, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("פקודות מהירות", "Quick Hub"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { SonifyQuickOverlaysBridge.openFocusTimer() },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Timer, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("טיימר פוקוס", "Focus Timer"), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

@Composable
private fun UsabilitySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    subtitleColor: Color = SpotifySubtle,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                title,
                color = if (enabled) SpotifyWhite else SpotifyWhite.copy(alpha = 0.65f),
                fontSize = 13.8.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (subtitle.isNotBlank()) Text(subtitle, color = subtitleColor, fontSize = 11.sp)
        }
        val lgSw = LocalLiquidGlass.current
        val swAccent = if (lgSw.isActive) lgSw.resolvedAccent else lgAccent()
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = if (lgSw.isActive) lgSw.onResolvedAccent else Color.Black, checkedTrackColor = swAccent)
        )
    }
}
