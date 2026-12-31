package com.sonify.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.drawable.ColorDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.Surface
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.ComposeView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin


/**
 * Lightweight invisible launcher trampoline so dynamic launcher icon aliases
 * (.LauncherPlayAlias / .LauncherPauseAlias) forward directly to MainActivity.
 * Because MainActivity runs under its own always-enabled component, swapping
 * launcher aliases NEVER kills MainActivity or interrupts playback.
 */
class OmniBeatLauncherEntryActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching { OmniBeatDynamicAppIcon.onAppForegroundChanged(this, inForeground = true) }
        val launchMain = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            intent?.extras?.let { putExtras(it) }
        }
        runCatching { startActivity(launchMain) }
        @Suppress("DEPRECATION")
        runCatching { overridePendingTransition(0, 0) }
        finish()
    }
}

class MainActivity : ComponentActivity() {

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val audioGranted = results[Manifest.permission.READ_MEDIA_AUDIO] == true ||
            results[Manifest.permission.READ_EXTERNAL_STORAGE] == true
        if (audioGranted) {
            activeVm?.scanLocalFilesSilently()
        }
        SonifyNotificationsEngine.refreshPermissionStatus(this)
    }
    private val pendingDeepLinkState = mutableStateOf<String?>(null)
    private val pendingNavIntentState = mutableStateOf<Intent?>(null)
    private val pendingVoiceSearchState = mutableStateOf<String?>(null)
    private val showLaunchSplashState = mutableStateOf(!OmniBeatProcessAppHolder.isInitialized())
    private val appInForegroundState = mutableStateOf(true)
    private var activeVm: AppViewModel? = null
    private var startupPermsRequested = false
    private var composeMounted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val launchStartMs = System.currentTimeMillis()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { splashScreen.setOnExitAnimationListener { splashView -> splashView.remove() } }
        }
        super.onCreate(savedInstanceState)
        ensureTaskVisibleInRecents()
        runCatching {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
            )
        }
        if (savedInstanceState != null) {
            showLaunchSplashState.value = false
            requestStartupPermissionsOnce()
        }
        if (intent?.action == "android.media.action.MEDIA_PLAY_FROM_SEARCH") {
            pendingVoiceSearchState.value = intent.getStringExtra(android.app.SearchManager.QUERY).orEmpty()
            showLaunchSplashState.value = false
        } else if (SonifyAppNavigationRouter.isNavigationIntent(intent)) {
            pendingNavIntentState.value = Intent(intent)
            showLaunchSplashState.value = false
        } else {
            extractDeepLink(intent)?.let { pendingDeepLinkState.value = it }
        }

        // OmniBeat 3D liquid-glass launch splash (round orb centered + slogan at bottom)
        if (showLaunchSplashState.value) {
            window.setBackgroundDrawableResource(R.drawable.splash_background)
        } else {
            window.setBackgroundDrawable(ColorDrawable(AndroidColor.parseColor("#121212")))
        }
        val rootContainer = FrameLayout(this).apply {
            setBackgroundColor(AndroidColor.parseColor("#101211"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        fun mountComposeApp() {
            if (composeMounted || isFinishing || isDestroyed) return
            composeMounted = true

            val composeView = ComposeView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setContent {
                    val vm: AppViewModel = remember {
                        OmniBeatProcessAppHolder.getOrCreateViewModel(application)
                    }
                    activeVm = vm
                    val state by vm.uiState.collectAsState()
                    val incomingLink by pendingDeepLinkState
                    val incomingNavIntent by pendingNavIntentState
                    val incomingVoiceQuery by pendingVoiceSearchState
                    val showSplash by showLaunchSplashState

                    LaunchedEffect(incomingVoiceQuery) {
                        val vq = incomingVoiceQuery ?: return@LaunchedEffect
                        pendingVoiceSearchState.value = null
                        vm.handlePlayFromSearchQuery(vq)
                    }

                    LaunchedEffect(Unit) {
                        requestStartupPermissionsOnce()
                    }

                    LaunchedEffect(incomingNavIntent) {
                        val navIntent = incomingNavIntent ?: return@LaunchedEffect
                        pendingNavIntentState.value = null
                        val handled = vm.handleAppNavigationIntent(navIntent)
                        if (!handled) {
                            extractDeepLink(navIntent)?.let { vm.handleIncomingDeepLink(it) }
                        }
                    }

                    LaunchedEffect(incomingLink) {
                        val link = incomingLink ?: return@LaunchedEffect
                        pendingDeepLinkState.value = null
                        vm.handleIncomingDeepLink(link)
                    }

                    val appInForeground by appInForegroundState
                    SonifyRootApp(
                        state = state,
                        vm = vm,
                        showLaunchSplash = showSplash,
                        appInForeground = appInForeground,
                        onSplashFinished = {
                            showLaunchSplashState.value = false
                            window.setBackgroundDrawable(ColorDrawable(AndroidColor.parseColor("#121212")))
                        }
                    )
                }
            }
            rootContainer.addView(composeView)
        }

        setContentView(rootContainer)
        mountComposeApp()
    }

    private fun ensureTaskVisibleInRecents() {
        runCatching {
            val am = getSystemService(android.app.ActivityManager::class.java)
            val myTaskId = this.taskId
            am?.appTasks?.forEach { task ->
                val info = runCatching { task.taskInfo }.getOrNull()
                val infoTaskId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info?.taskId ?: -1
                } else {
                    @Suppress("DEPRECATION")
                    info?.id ?: -1
                }
                if (infoTaskId == myTaskId) {
                    // Always keep MainActivity's OWN task visible in Recents and NEVER finish it!
                    runCatching { task.setExcludeFromRecents(false) }
                } else {
                    val baseClass = info?.baseIntent?.component?.className.orEmpty()
                    val isTrampolineTask = baseClass.endsWith("OmniBeatLauncherEntryActivity") ||
                        baseClass.contains("LauncherPlayAlias") ||
                        baseClass.contains("LauncherPauseAlias") ||
                        baseClass.contains("LauncherCinemaAlias")
                    if (isTrampolineTask) {
                        // Hide any leftover trampoline task from Recents without killing active transitions
                        runCatching { task.setExcludeFromRecents(true) }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ensureTaskVisibleInRecents()
        appInForegroundState.value = true
        OmniBeatDynamicAppIcon.onAppForegroundChanged(this, inForeground = true)
        activeVm?.onAppReturnedToForeground()
    }

    private var volumeLongPressHandled = false

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val vm = activeVm
        val usability = SonifyUsabilityStore.ensureLoaded(this)
        if (usability.volumeLongPressSkipEnabled &&
            vm != null &&
            vm.uiState.value.currentTrack != null &&
            (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
        ) {
            if (event.repeatCount == 0) {
                volumeLongPressHandled = false
                event.startTracking()
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        val vm = activeVm
        val usability = SonifyUsabilityStore.ensureLoaded(this)
        if (usability.volumeLongPressSkipEnabled && vm != null && vm.uiState.value.currentTrack != null) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    volumeLongPressHandled = true
                    vm.skipNext()
                    vm.notifyStatus(vm.uiState.value.strings.t("שיר הבא (כפתור ווליום)", "Next track (Volume Up)"))
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    volumeLongPressHandled = true
                    vm.skipPrevious()
                    vm.notifyStatus(vm.uiState.value.strings.t("שיר קודם (כפתור ווליום)", "Previous track (Volume Down)"))
                    return true
                }
            }
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            val vm = activeVm
            val usability = SonifyUsabilityStore.ensureLoaded(this)
            if (usability.volumeLongPressSkipEnabled && vm != null && vm.uiState.value.currentTrack != null) {
                if (!volumeLongPressHandled) {
                    val am = getSystemService(AudioManager::class.java)
                    val dir = if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                    am?.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
                }
                volumeLongPressHandled = false
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onStop() {
        appInForegroundState.value = false
        if (!isChangingConfigurations) {
            activeVm?.onAppMovedToBackground()
            val movieOrDownloadActive = OmniBeatMoviesBridge.showMoviesHub.value ||
                OmniBeatSeriesBridge.showSeriesHub.value ||
                OmniBeatMovieDownloadManager.hasActiveDownloads()
            if (!movieOrDownloadActive) {
                OmniBeatDynamicAppIcon.onAppForegroundChanged(this, inForeground = false)
            }
        }
        super.onStop()
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            activeVm?.onMainActivityDestroyed()
        }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == "android.media.action.MEDIA_PLAY_FROM_SEARCH") {
            val vq = intent.getStringExtra(android.app.SearchManager.QUERY).orEmpty()
            val vm = activeVm
            if (vm != null) vm.handlePlayFromSearchQuery(vq)
            else pendingVoiceSearchState.value = vq
        } else if (SonifyAppNavigationRouter.isNavigationIntent(intent)) {
            val vm = activeVm
            if (vm != null) {
                vm.handleAppNavigationIntent(intent)
            } else {
                pendingNavIntentState.value = Intent(intent)
            }
        } else {
            extractDeepLink(intent)?.let { pendingDeepLinkState.value = it }
        }
    }

    private fun extractDeepLink(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.dataString?.takeIf { it.isNotBlank() }
            Intent.ACTION_SEND -> {
                intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
                    ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf { it.isNotBlank() }
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()?.takeIf { it.isNotBlank() }
            }
            else -> null
        }
    }

    private fun requestStartupPermissionsOnce() {
        if (startupPermsRequested) return
        startupPermsRequested = true
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (perms.isNotEmpty()) permLauncher.launch(perms.toTypedArray())
    }
}

@Composable
fun SonifyRootApp(
    state: UiState,
    vm: AppViewModel,
    showLaunchSplash: Boolean = false,
    appInForeground: Boolean = true,
    onSplashFinished: () -> Unit = {}
) {
    val str = state.strings
    val isEn = str.isEn
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        vm.clearStatus()
    }

    val showProDj by SonifyProDjBridge.showController.collectAsState()
    val showMediaConverter by SonifyMediaConverterBridge.showConverter.collectAsState()
    val showMoviesHub by OmniBeatMoviesBridge.showMoviesHub.collectAsState()
    val showSeriesHub by OmniBeatSeriesBridge.showSeriesHub.collectAsState()
    val showDrivingMode by SonifyEssentialsBridge.showDrivingMode.collectAsState()
    val showEssentialsHub by SonifyEssentialsBridge.showHub.collectAsState()
    val singleTrackForExport by SonifyEssentialsBridge.singleTrackExport.collectAsState()

    BackHandler(
        enabled = showSeriesHub ||
            showMoviesHub ||
            showMediaConverter ||
            showProDj ||
            showDrivingMode ||
            singleTrackForExport != null ||
            showEssentialsHub ||
            state.samplesFeed != null ||
            state.showDjStudioSheet ||
            state.showNowPlaying ||
            state.showSettings ||
            state.openedLiveEvent != null ||
            state.openedArtist != null ||
            state.openedPlaylist != null ||
            state.openedCategoryHub != null ||
            state.selectedFolderId != null ||
            state.selectedTab != MainTab.HOME
    ) {
        when {
            showSeriesHub -> OmniBeatSeriesBridge.close()
            showMoviesHub -> OmniBeatMoviesBridge.close()
            showMediaConverter -> SonifyMediaConverterBridge.close()
            showProDj -> SonifyProDjBridge.close()
            showDrivingMode -> SonifyEssentialsBridge.closeDrivingMode()
            singleTrackForExport != null -> SonifyEssentialsBridge.closeSingleTrackExport()
            showEssentialsHub -> SonifyEssentialsBridge.closeHub()
            state.samplesFeed != null -> vm.closeSamplesFeed()
            state.showDjStudioSheet -> vm.setShowDjStudioSheet(false)
            state.showNowPlaying -> vm.setShowNowPlaying(false)
            state.showSettings -> {
                if (state.settingsSection != SettingsSection.ROOT) vm.setSettingsSection(SettingsSection.ROOT)
                else vm.setShowSettings(false)
            }
            state.openedLiveEvent != null -> vm.closeLiveEventDetail()
            state.openedArtist != null -> vm.closeArtistPage()
            state.openedPlaylist != null -> vm.openPlaylist(null)
            state.openedCategoryHub != null -> vm.closeCategoryHub()
            state.selectedFolderId != null -> vm.navigateFolderUp()
            state.selectedTab != MainTab.HOME -> vm.selectTab(MainTab.HOME)
        }
    }

    val rootContext = LocalContext.current
    val usabilityPrefs by SonifyUsabilityStore.prefs.collectAsState()
    val lgDesignPrefs by LiquidGlassDesignStore.prefs.collectAsState()
    val turboPolicy by LowEndDeviceTurboBooster.policy.collectAsState()
    val smartUx by SonifySmartPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        SonifyUsabilityStore.ensureLoaded(rootContext)
        LiquidGlassDesignStore.ensureLoaded(rootContext)
        LowEndDeviceTurboBooster.ensureLoaded(rootContext)
        SonifySmartPrefsStore.ensureLoaded(rootContext)
    }
    val isFullLiquidGlassMode = lgDesignPrefs.designMode == AppDesignMode.LIQUID_GLASS
    val isWeakForGlass = lgDesignPrefs.autoLightOnWeakDevice &&
        (turboPolicy.isLowEndActive || smartUx.performanceMode != PerformanceMotionMode.FULL_60FPS || SonifyMiniPlayerAnimGuard.isHardwareWeakForMorph(rootContext))
    val allElementsTiltStatus = remember(lgDesignPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
        LiquidGlassProcessorGuard.evaluateRuntime(rootContext, lgDesignPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode)
    }
    val allElementsTiltLive = isFullLiquidGlassMode && !isWeakForGlass && allElementsTiltStatus.effectiveActive
    val lgRuntimeState = remember { LiquidGlassRuntimeState() }
    SideEffect {
        lgRuntimeState.isActive = isFullLiquidGlassMode
        lgRuntimeState.isLightweight = isWeakForGlass
        lgRuntimeState.allElementsTiltActive = allElementsTiltLive
        if (!allElementsTiltLive) {
            lgRuntimeState.tiltX = 0f
            lgRuntimeState.tiltY = 0f
        }
        lgRuntimeState.accentColor = Color(state.dynamicAccentColor)
        lgRuntimeState.colorTheme = lgDesignPrefs.colorTheme
        lgRuntimeState.refractionIntensity = lgDesignPrefs.refractionIntensity
        lgRuntimeState.specularGlossIntensity = lgDesignPrefs.specularGlossIntensity
        lgRuntimeState.opticalGlintIntensity = lgDesignPrefs.opticalGlintIntensity
        lgRuntimeState.glassTransparency = lgDesignPrefs.glassTransparency
        lgRuntimeState.ambientAuraEnabled = lgDesignPrefs.ambientAuraBackdropEnabled
        LiquidGlassGlobalPalette.syncFrom(lgRuntimeState)
        OmniBeatGlassGuardState.isLiquidGlassActive = lgRuntimeState.isActive
    }
    val miniAnimStatus = remember(usabilityPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
        SonifyMiniPlayerAnimGuard.evaluate(rootContext, usabilityPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode)
    }
    val miniMorphEnabled = miniAnimStatus.effectiveEnabled
    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    val atRootHome = !showMoviesHub &&
        !showSeriesHub &&
        state.samplesFeed == null &&
        !state.showDjStudioSheet &&
        !state.showNowPlaying &&
        !state.showSettings &&
        state.openedLiveEvent == null &&
        state.openedArtist == null &&
        state.openedPlaylist == null &&
        state.openedCategoryHub == null &&
        state.selectedFolderId == null &&
        state.selectedTab == MainTab.HOME

    BackHandler(enabled = atRootHome && usabilityPrefs.doubleBackToExitEnabled) {
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs <= 2_000L) {
            (rootContext as? android.app.Activity)?.finish()
        } else {
            lastBackPressMs = now
            vm.notifyStatus(str.t("לחץ שוב על 'חזור' כדי לצאת מ-OmniBeat", "Press Back again to exit OmniBeat"))
        }
    }

    val sheetScope = rememberCoroutineScope()
    val rootDensity = LocalDensity.current
    val hasTrack = state.currentTrack != null
    val playerSheetProgress = remember { Animatable(if (state.showNowPlaying && hasTrack) 1f else 0f) }
    var isDraggingPlayerSheet by remember { mutableStateOf(false) }
    var dragTargetProgress by remember { mutableFloatStateOf(0f) }
    var instantSwipeAccum by remember { mutableFloatStateOf(0f) }
    var rootWidthPx by remember { mutableFloatStateOf(1f) }
    var rootHeightPx by remember { mutableFloatStateOf(1f) }
    var bottomNavHeightPx by remember { mutableFloatStateOf(0f) }
    var miniPlayerHeightPx by remember { mutableFloatStateOf(0f) }
    var miniThumbRelRect by remember { mutableStateOf<Rect?>(null) }
    var fullCoverRelRect by remember { mutableStateOf<Rect?>(null) }
    var isNowPlayingAtTop by remember { mutableStateOf(true) }

    LaunchedEffect(state.currentTrack?.isPodcastOrAudiobook, rootWidthPx, rootHeightPx) {
        fullCoverRelRect = null
    }

    val showNowPlayingOverlay by remember(hasTrack, state.showNowPlaying, miniMorphEnabled) {
        derivedStateOf {
            if (!miniMorphEnabled) hasTrack && state.showNowPlaying
            else hasTrack && (state.showNowPlaying || isDraggingPlayerSheet || playerSheetProgress.value > 0.002f)
        }
    }
    val showBottomChrome by remember(state.showSettings, state.samplesFeed == null, state.showNowPlaying, miniMorphEnabled) {
        derivedStateOf {
            if (!miniMorphEnabled) !state.showSettings && state.samplesFeed == null && !state.showNowPlaying
            else !state.showSettings && state.samplesFeed == null && (!state.showNowPlaying || isDraggingPlayerSheet || playerSheetProgress.value < 0.998f)
        }
    }
    val showMorphingPlayerHost by remember(hasTrack, state.showSettings, state.samplesFeed == null, state.showNowPlaying, miniMorphEnabled) {
        derivedStateOf {
            if (!miniMorphEnabled) hasTrack && state.samplesFeed == null && (!state.showSettings || state.showNowPlaying)
            else hasTrack && state.samplesFeed == null && (!state.showSettings || state.showNowPlaying || isDraggingPlayerSheet || playerSheetProgress.value > 0.002f)
        }
    }
    val suppressMiniVideo by remember(state.showNowPlaying, miniMorphEnabled) {
        derivedStateOf {
            if (!miniMorphEnabled) state.showNowPlaying
            else state.showNowPlaying || isDraggingPlayerSheet || playerSheetProgress.value > 0.005f
        }
    }

    LaunchedEffect(state.showNowPlaying, hasTrack, miniMorphEnabled) {
        val target = if (state.showNowPlaying && hasTrack) 1f else 0f
        if (!miniMorphEnabled) {
            isDraggingPlayerSheet = false
            instantSwipeAccum = 0f
            playerSheetProgress.snapTo(target)
        } else if (!isDraggingPlayerSheet) {
            if (kotlin.math.abs(playerSheetProgress.value - target) > 0.001f) {
                playerSheetProgress.animateTo(
                    targetValue = target,
                    animationSpec = spring(
                        dampingRatio = if (target == 1f) 0.90f else 0.94f,
                        stiffness = 340f
                    )
                )
            }
        }
    }

    fun currentTravelPx(): Float {
        val navFallback = with(rootDensity) { 74.dp.toPx() }
        val miniFallback = with(rootDensity) { 61.dp.toPx() }
        val navH = if (bottomNavHeightPx > 1f) bottomNavHeightPx else navFallback
        val miniH = if (miniPlayerHeightPx > 1f) miniPlayerHeightPx else miniFallback
        return (rootHeightPx - navH - miniH).coerceAtLeast(360f)
    }

    fun onPlayerDragStart() {
        if (!miniMorphEnabled) {
            instantSwipeAccum = 0f
            return
        }
        dragTargetProgress = playerSheetProgress.value
        isDraggingPlayerSheet = true
        sheetScope.launch { playerSheetProgress.stop() }
    }

    fun onPlayerDragDelta(deltaY: Float) {
        if (!miniMorphEnabled) {
            instantSwipeAccum += deltaY
            return
        }
        val travel = currentTravelPx()
        dragTargetProgress = (dragTargetProgress - (deltaY / travel)).coerceIn(0f, 1f)
        val snapVal = dragTargetProgress
        sheetScope.launch { playerSheetProgress.snapTo(snapVal) }
    }

    fun onPlayerDragEnd(velocityY: Float, startedExpanded: Boolean) {
        if (!miniMorphEnabled) {
            val shouldExpand = if (startedExpanded) {
                !(velocityY > 440f || instantSwipeAccum > 62f)
            } else {
                velocityY < -440f || instantSwipeAccum < -46f
            }
            instantSwipeAccum = 0f
            if (shouldExpand != state.showNowPlaying) {
                vm.setShowNowPlaying(shouldExpand)
            }
            return
        }
        val cur = dragTargetProgress
        val shouldExpand = if (startedExpanded) {
            !(velocityY > 440f || cur < 0.78f)
        } else {
            velocityY < -440f || cur > 0.16f
        }
        val target = if (shouldExpand) 1f else 0f
        val initProgressVel = (-velocityY / currentTravelPx()).coerceIn(-4.5f, 4.5f)
        isDraggingPlayerSheet = false
        if (shouldExpand != state.showNowPlaying) {
            vm.setShowNowPlaying(shouldExpand)
        }
        sheetScope.launch {
            playerSheetProgress.animateTo(
                targetValue = target,
                initialVelocity = initProgressVel,
                animationSpec = spring(
                    dampingRatio = if (shouldExpand) 0.90f else 0.94f,
                    stiffness = 340f
                )
            )
        }
    }

    fun onPlayerDragCancel(startedExpanded: Boolean) {
        if (!miniMorphEnabled) {
            instantSwipeAccum = 0f
            return
        }
        val target = if (startedExpanded) 1f else 0f
        isDraggingPlayerSheet = false
        sheetScope.launch {
            playerSheetProgress.animateTo(
                targetValue = target,
                animationSpec = spring(dampingRatio = 0.92f, stiffness = 360f)
            )
        }
    }

    val appLayoutDir = if (isEn) LayoutDirection.Ltr else LayoutDirection.Rtl
    val statusBarTopPx = WindowInsets.statusBars.getTop(rootDensity).toFloat()

    CompositionLocalProvider(
        LocalLayoutDirection provides appLayoutDir,
        LocalLiquidGlass provides lgRuntimeState
    ) {
        SonifyTheme {
            LiquidGlassMaterialThemeOverride(lg = lgRuntimeState) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(SpotifyBlack)
                    .onSizeChanged {
                        rootWidthPx = it.width.toFloat().coerceAtLeast(1f)
                        rootHeightPx = it.height.toFloat().coerceAtLeast(1f)
                    }
            ) {

                // Mount hidden WebView host ONLY when WebEngine is actually active AND no visible surface
                // (NowPlaying, FloatingMiniPlayer, or SongSamplesScreen) owns the WebView —
                // eliminates 60MB+ cold-start RAM waste AND prevents WebView reparenting fights!
                val otherSurfaceOwnsWebView = (state.samplesFeed != null) ||
                    (state.isVideoMode && !state.settings.offlineMode && (showNowPlayingOverlay || !state.showSettings))
                if (state.isUsingWebEngine && !otherSurfaceOwnsWebView) {
                    AndroidView(
                        factory = { ctx -> FrameLayout(ctx).also { vm.audioEngine.attachWebView(it) } },
                        update = { vm.audioEngine.attachWebView(it) },
                        modifier = Modifier.size(240.dp).alpha(0.005f)
                    )
                }

                val lightweightNav = isWeakForGlass || turboPolicy.isLowEndActive || smartUx.performanceMode != PerformanceMotionMode.FULL_60FPS
                val effectiveNavStyle = if (isFullLiquidGlassMode) BottomNavBarStyle.LIQUID_GLASS else usabilityPrefs.bottomNavBarStyle
                val isLiquidGlassNav = effectiveNavStyle == BottomNavBarStyle.LIQUID_GLASS
                val liquidGlassState = remember { LiquidGlassDockState() }
                val liquidGlassShader = remember {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        runCatching { RuntimeShader(LIQUID_GLASS_AGSL_SHADER) }.getOrNull()
                    } else null
                }
                val isAgslGlassActive = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    liquidGlassShader != null &&
                    isLiquidGlassNav &&
                    showBottomChrome &&
                    !lightweightNav

                // Hardware Orientation / Tilt Sensor:
                // - Bottom bar: active on devices with orientation/tilt hardware when the user enables it.
                // - Supported high-performance processors: also drives all Liquid Glass elements across the screen!
                val bottomBarOrientStatus = remember(lgDesignPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
                    LiquidGlassOrientationGuard.evaluateBottomBarRuntime(
                        context = rootContext,
                        prefs = lgDesignPrefs,
                        isLowEndTurboActive = turboPolicy.isLowEndActive,
                        performanceMode = smartUx.performanceMode
                    )
                }
                val bottomBarRefrTiltStatus = remember(lgDesignPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
                    LiquidGlassOrientationGuard.evaluateBottomBarRefractionTiltRuntime(
                        context = rootContext,
                        prefs = lgDesignPrefs,
                        isLowEndTurboActive = turboPolicy.isLowEndActive,
                        performanceMode = smartUx.performanceMode
                    )
                }
                val bottomBarReflTiltLive = isLiquidGlassNav && showBottomChrome && bottomBarOrientStatus.effectiveActive
                val bottomBarRefrTiltLive = isLiquidGlassNav && showBottomChrome && bottomBarRefrTiltStatus.effectiveActive
                val bottomBarSensorLive = bottomBarReflTiltLive || bottomBarRefrTiltLive
                LaunchedEffect(bottomBarSensorLive) {
                    if (!bottomBarSensorLive) {
                        liquidGlassState.tiltX = 0f
                        liquidGlassState.tiltY = 0f
                    }
                }
                val tiltSensorNeeded = appInForeground &&
                    !lightweightNav &&
                    (bottomBarSensorLive || allElementsTiltLive)
                LiquidGlassTiltSensorEffect(
                    enabled = tiltSensorNeeded,
                    glassState = if (bottomBarSensorLive) liquidGlassState else null,
                    runtimeState = if (allElementsTiltLive) lgRuntimeState else null,
                    sensitivity = lgDesignPrefs.dockTiltSensitivity
                )

                // Zero-recomposition gentle optical light-sweep phase (fully paused when shimmer speed = 0%)
                val dockShimmerSpeed = lgDesignPrefs.dockShimmerSpeed.coerceIn(0f, 1.60f)
                val dockShimmerLive = appInForeground &&
                    isLiquidGlassNav &&
                    showBottomChrome &&
                    !lightweightNav &&
                    dockShimmerSpeed > 0.01f
                LaunchedEffect(dockShimmerLive, dockShimmerSpeed) {
                    if (!dockShimmerLive) {
                        liquidGlassState.shimmerPhase = 0f
                        return@LaunchedEffect
                    }
                    val periodSec = (7.2f / dockShimmerSpeed.coerceAtLeast(0.10f))
                    var startNs = 0L
                    while (true) {
                        withFrameNanos { frameNs ->
                            if (startNs == 0L) startNs = frameNs
                            val elapsedSec = (frameNs - startNs) / 1_000_000_000f
                            liquidGlassState.shimmerPhase = (elapsedSec / periodSec) % 1f
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            if (miniMorphEnabled) {
                                val p = playerSheetProgress.value.coerceIn(0f, 1f)
                                if (p > 0.001f) {
                                    val sc = 1f - (0.05f * p)
                                    scaleX = sc
                                    scaleY = sc
                                }
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                isAgslGlassActive &&
                                liquidGlassShader != null &&
                                liquidGlassState.dockRightPx > liquidGlassState.dockLeftPx + 4f &&
                                liquidGlassState.dockBottomPx > liquidGlassState.dockTopPx + 4f
                            ) {
                                val p = playerSheetProgress.value.coerceIn(0f, 1f)
                                val navP = (p / 0.35f).coerceIn(0f, 1f)
                                val navEase = 1f - (1f - navP) * (1f - navP)
                                val navShiftY = bottomNavHeightPx * navEase
                                val dockAlpha = (1f - navEase).coerceIn(0f, 1f)
                                if (dockAlpha > 0.01f) {
                                    val lensVis = liquidGlassState.lensVisible.coerceIn(0f, 1f)
                                    val activeLensHalfW = if (lensVis > 0.02f) liquidGlassState.lensHalfWPx * (0.4f + 0.6f * lensVis) else 0f
                                    val activeLensHalfH = if (lensVis > 0.02f) liquidGlassState.lensHalfHPx * (0.4f + 0.6f * lensVis) else 0f
                                    renderEffect = runCatching {
                                        liquidGlassShader.setFloatUniform(
                                            "resolution",
                                            size.width.coerceAtLeast(1f),
                                            size.height.coerceAtLeast(1f)
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "dockRect",
                                            liquidGlassState.dockLeftPx,
                                            liquidGlassState.dockTopPx + navShiftY,
                                            liquidGlassState.dockRightPx,
                                            liquidGlassState.dockBottomPx + navShiftY
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "lensRect",
                                            liquidGlassState.lensCenterXPx,
                                            liquidGlassState.lensCenterYPx + navShiftY,
                                            activeLensHalfW,
                                            activeLensHalfH
                                        )
                                        val reflTiltX = if (bottomBarReflTiltLive) liquidGlassState.tiltX else 0f
                                        val reflTiltY = if (bottomBarReflTiltLive) liquidGlassState.tiltY else 0f
                                        val refrTiltX = if (bottomBarRefrTiltLive) liquidGlassState.tiltX else 0f
                                        val refrTiltY = if (bottomBarRefrTiltLive) liquidGlassState.tiltY else 0f
                                        liquidGlassShader.setFloatUniform(
                                            "params",
                                            liquidGlassState.lensLift,
                                            reflTiltX,
                                            reflTiltY,
                                            dockAlpha
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "refrTilt",
                                            refrTiltX,
                                            refrTiltY,
                                            if (bottomBarRefrTiltLive) 1f else 0f,
                                            0f
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "extra",
                                            liquidGlassState.moveDir,
                                            liquidGlassState.dockCornerPx,
                                            lgDesignPrefs.dockRefractionIntensity,
                                            lgDesignPrefs.dockReflectionIntensity
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "optical",
                                            lgDesignPrefs.dockRimBrightness,
                                            lgDesignPrefs.dockTransparency,
                                            liquidGlassState.shimmerPhase,
                                            lgDesignPrefs.dockBlurStrength
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "optics2",
                                            lgDesignPrefs.dockChromaticDispersion,
                                            lgDesignPrefs.dockLensMagnification,
                                            lgDesignPrefs.dockBevelThickness,
                                            lgDesignPrefs.dockElevationShadow
                                        )
                                        val dockAccent = lgRuntimeState.resolvedAccent
                                        liquidGlassShader.setFloatUniform(
                                            "accentRgb",
                                            dockAccent.red,
                                            dockAccent.green,
                                            dockAccent.blue,
                                            if (isFullLiquidGlassMode) 1f else 0f
                                        )
                                        AndroidRenderEffect
                                            .createRuntimeShaderEffect(liquidGlassShader, "content")
                                            .asComposeRenderEffect()
                                    }.getOrNull()
                                } else {
                                    renderEffect = null
                                }
                            } else {
                                renderEffect = null
                            }
                        }
                ) {
                    val routeKey = when {
                        state.showSettings -> "SETTINGS"
                        state.openedLiveEvent != null -> "EVENT_${state.openedLiveEvent.id}"
                        state.openedArtist != null -> "ARTIST_${state.openedArtist.artistName}"
                        state.openedPlaylist != null -> "PL_${state.openedPlaylist.id}"
                        state.openedCategoryHub != null -> "CAT_${state.openedCategoryHub.category.titleEn}"
                        else -> "TAB_${state.selectedTab.name}"
                    }
                    if (isFullLiquidGlassMode && !lightweightNav) {
                        AnimatedContent(
                            targetState = routeKey,
                            transitionSpec = {
                                (fadeIn(tween(220)) +
                                    scaleIn(initialScale = 0.972f, animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f)) +
                                    slideInVertically(animationSpec = tween(230)) { it / 32 })
                                    .togetherWith(fadeOut(tween(135)))
                            },
                            label = "lg_screen_transition"
                        ) { targetRoute ->
                            when {
                                targetRoute == "SETTINGS" || state.showSettings -> SettingsScreen(state, vm)
                                state.openedLiveEvent != null && targetRoute.startsWith("EVENT_") -> LiveEventDetailScreen(state.openedLiveEvent, state, vm)
                                state.openedArtist != null && targetRoute.startsWith("ARTIST_") -> ArtistPageScreen(state.openedArtist, state, vm)
                                state.openedPlaylist != null && targetRoute.startsWith("PL_") -> PlaylistDetailScreen(state.openedPlaylist, state, vm)
                                state.openedCategoryHub != null && targetRoute.startsWith("CAT_") -> CategoryHubScreen(state.openedCategoryHub, state, vm)
                                else -> when (state.selectedTab) {
                                    MainTab.HOME -> HomeScreen(state, vm)
                                    MainTab.SEARCH -> SearchScreen(state, vm)
                                    MainTab.LIBRARY -> LibraryScreen(state, vm)
                                }
                            }
                        }
                    } else {
                        when {
                            state.showSettings -> SettingsScreen(state, vm)
                            state.openedLiveEvent != null -> LiveEventDetailScreen(state.openedLiveEvent, state, vm)
                            state.openedArtist != null -> ArtistPageScreen(state.openedArtist, state, vm)
                            state.openedPlaylist != null -> PlaylistDetailScreen(state.openedPlaylist, state, vm)
                            state.openedCategoryHub != null -> CategoryHubScreen(state.openedCategoryHub, state, vm)
                            else -> when (state.selectedTab) {
                                MainTab.HOME -> HomeScreen(state, vm)
                                MainTab.SEARCH -> SearchScreen(state, vm)
                                MainTab.LIBRARY -> LibraryScreen(state, vm)
                            }
                        }
                    }
                }

                // Bottom Navigation Bar:
                // Transparent floating backdrop in Liquid Glass mode so scrolling content optically refracts through the glass!
                if (showBottomChrome) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .onSizeChanged { bottomNavHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                            .graphicsLayer {
                                val p = playerSheetProgress.value.coerceIn(0f, 1f)
                                val navP = (p / 0.35f).coerceIn(0f, 1f)
                                val navEase = 1f - (1f - navP) * (1f - navP)
                                translationY = size.height * navEase
                                alpha = (1f - navEase).coerceIn(0f, 1f)
                            }
                            .then(
                                if (isLiquidGlassNav) {
                                    Modifier.background(
                                        Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.65f to Color.Transparent,
                                            1f to SpotifyBlack.copy(alpha = 0.42f)
                                        )
                                    )
                                } else {
                                    Modifier.background(
                                        Brush.verticalGradient(
                                            0f to SpotifyBlack.copy(alpha = 0.88f),
                                            0.22f to SpotifyBlack.copy(alpha = 0.97f),
                                            1f to SpotifyBlack
                                        )
                                    )
                                }
                            )
                            .navigationBarsPadding()
                    ) {
                        SpotifyBottomNavBar(
                            state = state,
                            vm = vm,
                            navBarStyle = effectiveNavStyle,
                            glassState = liquidGlassState,
                            hasAgslBackdrop = isAgslGlassActive,
                            lightweightNavAnim = lightweightNav,
                            hapticEnabled = usabilityPrefs.hapticControlsEnabled,
                            dockPrefs = lgDesignPrefs,
                            enableTiltReflections = bottomBarReflTiltLive
                        )
                    }
                }

                // Background Dim Scrim during morph
                if (showNowPlayingOverlay) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                alpha = (playerSheetProgress.value * 0.72f).coerceIn(0f, 0.72f)
                            }
                            .background(Color.Black)
                    )
                }

                // UNIFIED MORPHING PLAYER CONTAINER:
                // Morphs directly FROM the exact FloatingMiniPlayer card (position, width, height, corners,
                // seamless gradient color & GPU-accelerated Hero Artwork) INTO full-screen NowPlayingScreen!
                if (showMorphingPlayerHost) {
                    val curTrack = state.currentTrack
                    val p = if (miniMorphEnabled) playerSheetProgress.value.coerceIn(0f, 1f)
                    else if (state.showNowPlaying) 1f else 0f
                    val isMorphingNow = miniMorphEnabled && p > 0.004f && p < 0.996f
                    val useHeroArtworkMorph = isMorphingNow &&
                        curTrack != null &&
                        !state.isVideoMode &&
                        isNowPlayingAtTop

                    val miniBgColor by animateColorAsState(
                        targetValue = Color(state.dynamicAccentColor),
                        animationSpec = tween(480),
                        label = "morph_mini_accent"
                    )
                    val isPodTrack = curTrack?.isPodcastOrAudiobook == true
                    val fullTopColor = when {
                        usabilityPrefs.amoledPureBlackNowPlaying -> Color.Black
                        isPodTrack -> Color(0xFF1A1412)
                        else -> miniBgColor
                    }
                    val fullMidColor = if (usabilityPrefs.amoledPureBlackNowPlaying) Color.Black else Color(0xFF121212)
                    val fullEndColor = if (usabilityPrefs.amoledPureBlackNowPlaying) Color.Black else SpotifyBlack

                    val miniMarginXPx = with(rootDensity) { 8.dp.toPx() }
                    val miniMarginBottomPx = with(rootDensity) { 4.dp.toPx() }
                    val navH = if (bottomNavHeightPx > 1f) bottomNavHeightPx else with(rootDensity) { 74.dp.toPx() }
                    val miniH = if (miniPlayerHeightPx > 1f) miniPlayerHeightPx else with(rootDensity) { 60.5.dp.toPx() }
                    val miniY = (rootHeightPx - navH - miniH - miniMarginBottomPx).coerceAtLeast(0f)
                    val miniBottom = (miniY + miniH).coerceAtMost(rootHeightPx)

                    // Smooth eased horizontal expansion & fast bottom-sealing synced with BottomNavBar (0..35%)
                    val horizEase = 1f - (1f - p) * (1f - p)
                    val bottomLinear = (p / 0.35f).coerceIn(0f, 1f)
                    val bottomEase = 1f - (1f - bottomLinear) * (1f - bottomLinear)

                    val curX = miniMarginXPx * (1f - horizEase)
                    val curY = miniY * (1f - p)
                    val curW = (rootWidthPx - curX * 2f).coerceAtLeast(1f)
                    val curBottom = miniBottom + (rootHeightPx - miniBottom) * bottomEase
                    val curH = (curBottom - curY).coerceAtLeast(miniH)

                    val baseMiniCorner = if (isFullLiquidGlassMode) 22f else 10f
                    val topCornerDp = if (p >= 0.996f) 0.dp
                    else (baseMiniCorner * (1f - p) + 14f * kotlin.math.sin(p * Math.PI).toFloat()).coerceAtLeast(0f).dp
                    val bottomCornerDp = if (bottomEase >= 0.996f) 0.dp
                    else (baseMiniCorner * (1f - bottomEase)).coerceAtLeast(0f).dp

                    val rootWDp = with(rootDensity) { rootWidthPx.toDp() }
                    val rootHDp = with(rootDensity) { rootHeightPx.toDp() }
                    val curWDp = with(rootDensity) { curW.toDp() }
                    val curHDp = with(rootDensity) { curH.toDp() }

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            // Morphing Card Container (exact Mini Player -> Full Screen)
                            val cardShape = RoundedCornerShape(
                                topStart = topCornerDp,
                                topEnd = topCornerDp,
                                bottomStart = bottomCornerDp,
                                bottomEnd = bottomCornerDp
                            )
                            val lgAcc = lgRuntimeState.resolvedAccent
                            val glassMiniTop = androidx.compose.ui.graphics.lerp(
                                androidx.compose.ui.graphics.lerp(Color(0xFF132038), lgAcc, 0.16f),
                                miniBgColor,
                                0.28f
                            ).copy(alpha = 0.95f)
                            val glassMiniBot = androidx.compose.ui.graphics.lerp(Color(0xFF091020), miniBgColor, 0.18f).copy(alpha = 0.97f)
                            Box(
                                modifier = Modifier
                                    .absoluteOffset { IntOffset(curX.roundToInt(), curY.roundToInt()) }
                                    .size(width = curWDp, height = curHDp)
                                    .then(if (topCornerDp > 0.2.dp || bottomCornerDp > 0.2.dp) Modifier.clip(cardShape) else Modifier)
                                    .then(
                                        if (isFullLiquidGlassMode) {
                                            Modifier
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(
                                                            androidx.compose.ui.graphics.lerp(glassMiniTop, fullTopColor, p),
                                                            androidx.compose.ui.graphics.lerp(glassMiniBot, fullMidColor, p),
                                                            androidx.compose.ui.graphics.lerp(glassMiniBot, fullEndColor, p)
                                                        )
                                                    )
                                                )
                                                .then(if (p < 0.30f) Modifier.liquidGlassTopBevel(topCornerDp.coerceAtLeast(18.dp)) else Modifier)
                                        } else {
                                            Modifier.background(
                                                if (p <= 0.005f) Brush.verticalGradient(listOf(miniBgColor, miniBgColor))
                                                else Brush.verticalGradient(
                                                    listOf(
                                                        androidx.compose.ui.graphics.lerp(miniBgColor, fullTopColor, p),
                                                        androidx.compose.ui.graphics.lerp(miniBgColor, fullMidColor, p),
                                                        androidx.compose.ui.graphics.lerp(miniBgColor, fullEndColor, p)
                                                    )
                                                )
                                            )
                                        }
                                    )
                            ) {
                                // LAYER A: Full NowPlayingScreen pinned cleanly at TopStart with transparent morph backdrop
                                if (showNowPlayingOverlay) {
                                    CompositionLocalProvider(LocalLayoutDirection provides appLayoutDir) {
                                        Box(
                                            modifier = Modifier
                                                .wrapContentSize(align = Alignment.TopStart, unbounded = true)
                                                .size(width = rootWDp, height = rootHDp)
                                                .graphicsLayer {
                                                    val contentAlpha = ((p - 0.16f) / 0.36f).coerceIn(0f, 1f)
                                                    alpha = contentAlpha
                                                    translationY = (1f - contentAlpha) * 14.dp.toPx()
                                                }
                                        ) {
                                            NowPlayingScreen(
                                                state = state,
                                                vm = vm,
                                                hideCoverForMorph = useHeroArtworkMorph,
                                                transparentBackgroundForMorph = isMorphingNow,
                                                onScrollAtTopChanged = { atTop -> isNowPlayingAtTop = atTop },
                                                onCoverBoundsMeasured = { relRect ->
                                                    if (relRect.width > 120f && relRect.height > 120f && relRect.top >= 0f && relRect.top < rootHeightPx * 0.55f) {
                                                        fullCoverRelRect = relRect
                                                    }
                                                },
                                                onCollapseDragStart = { onPlayerDragStart() },
                                                onCollapseDragDelta = { dy -> onPlayerDragDelta(dy) },
                                                onCollapseDragEnd = { vy -> onPlayerDragEnd(vy, startedExpanded = true) },
                                                onCollapseDragCancel = { onPlayerDragCancel(startedExpanded = true) }
                                            )
                                        }
                                    }
                                }

                                // LAYER B: FloatingMiniPlayer (stays mounted during drag-up so gesture stream never cancels!)
                                if (!state.showNowPlaying || isDraggingPlayerSheet || p < 0.35f) {
                                    CompositionLocalProvider(LocalLayoutDirection provides appLayoutDir) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopCenter)
                                                .fillMaxWidth()
                                                .onSizeChanged {
                                                    if (p <= 0.005f && !isDraggingPlayerSheet && it.height > 20) {
                                                        miniPlayerHeightPx = it.height.toFloat()
                                                    }
                                                }
                                                .graphicsLayer {
                                                    alpha = (1f - (p / 0.24f)).coerceIn(0f, 1f)
                                                }
                                        ) {
                                            FloatingMiniPlayer(
                                                state = state,
                                                vm = vm,
                                                suppressBackgroundVideo = suppressMiniVideo,
                                                fillContainerDirectly = true,
                                                hideThumbnailForMorph = useHeroArtworkMorph,
                                                onThumbnailBoundsMeasured = { relRect ->
                                                    if (relRect.width > 20f && relRect.height > 20f) {
                                                        miniThumbRelRect = relRect
                                                    }
                                                },
                                                onExpandDragStart = { onPlayerDragStart() },
                                                onExpandDragDelta = { dy -> onPlayerDragDelta(dy) },
                                                onExpandDragEnd = { vy -> onPlayerDragEnd(vy, startedExpanded = false) },
                                                onExpandDragCancel = { onPlayerDragCancel(startedExpanded = false) }
                                            )
                                        }
                                    }
                                }
                            }

                            // LAYER C: 100% GPU-Accelerated Shared Hero Album Artwork (ZERO layout passes per frame!)
                            if (useHeroArtworkMorph && curTrack != null) {
                                val thumbSizePx = with(rootDensity) { 42.dp.toPx() }
                                val thumbPadXPx = with(rootDensity) { 10.dp.toPx() }
                                val thumbPadYPx = with(rootDensity) { 8.dp.toPx() }
                                val startRect = miniThumbRelRect?.let { rel ->
                                    Rect(
                                        left = miniMarginXPx + rel.left,
                                        top = miniY + rel.top,
                                        right = miniMarginXPx + rel.right,
                                        bottom = miniY + rel.bottom
                                    )
                                } ?: run {
                                    val fallbackStartX = if (isEn) miniMarginXPx + thumbPadXPx else rootWidthPx - miniMarginXPx - thumbPadXPx - thumbSizePx
                                    val fallbackStartY = miniY + thumbPadYPx
                                    Rect(fallbackStartX, fallbackStartY, fallbackStartX + thumbSizePx, fallbackStartY + thumbSizePx)
                                }

                                val pad20Px = with(rootDensity) { 20.dp.toPx() }
                                val fallbackEndW = (rootWidthPx - pad20Px * 2f).coerceAtLeast(120f)
                                val fallbackEndH = if (curTrack.isPodcastOrAudiobook) fallbackEndW * 9f / 16f else fallbackEndW
                                val fallbackEndTop = statusBarTopPx + with(rootDensity) { 68.dp.toPx() }
                                val endRect = fullCoverRelRect ?: Rect(
                                    left = pad20Px,
                                    top = fallbackEndTop,
                                    right = pad20Px + fallbackEndW,
                                    bottom = fallbackEndTop + fallbackEndH
                                )

                                val endW = endRect.width.coerceAtLeast(1f)
                                val endH = endRect.height.coerceAtLeast(1f)
                                val startSx = (startRect.width / endW).coerceIn(0.05f, 1f)
                                val startSy = (startRect.height / endH).coerceIn(0.05f, 1f)
                                val curSx = startSx + (1f - startSx) * p
                                val curSy = startSy + (1f - startSy) * p
                                val artX = startRect.left + (endRect.left - startRect.left) * p
                                val artY = startRect.top + (endRect.top - startRect.top) * p
                                val visualCornerPx = with(rootDensity) { (8f + 4f * p).dp.toPx() }
                                val compensatedCornerPx = (visualCornerPx / minOf(curSx, curSy).coerceAtLeast(0.05f))
                                    .coerceAtMost(minOf(endW, endH) / 2f)
                                val flightElevationPx = with(rootDensity) { 18.dp.toPx() } * kotlin.math.sin(p * Math.PI).toFloat()

                                Box(
                                    modifier = Modifier
                                        .size(
                                            width = with(rootDensity) { endW.toDp() },
                                            height = with(rootDensity) { endH.toDp() }
                                        )
                                        .graphicsLayer {
                                            transformOrigin = TransformOrigin(0f, 0f)
                                            translationX = artX
                                            translationY = artY
                                            scaleX = curSx
                                            scaleY = curSy
                                            shadowElevation = flightElevationPx
                                            shape = RoundedCornerShape(compensatedCornerPx)
                                            clip = true
                                        }
                                ) {
                                    ArtworkImage(
                                        url = curTrack.artworkUrl,
                                        contentDescription = curTrack.title,
                                        modifier = Modifier.fillMaxSize(),
                                        trackId = curTrack.id,
                                        targetSizePx = 540
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = state.samplesFeed != null,
                    enter = slideInVertically(initialOffsetY = { it / 3 }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it / 3 }) + fadeOut()
                ) {
                    state.samplesFeed?.let { feed ->
                        SongSamplesScreen(feed = feed, state = state, vm = vm)
                    }
                }

                if (state.showDevicesSheet) DevicesBottomSheet(state, vm)
                if (state.showCreateSheet) CreateHubSheet(state, vm)
                if (state.showStatsSheet) StatsWrappedSheet(state, vm)
                if (state.showHistorySheet) ListeningHistorySheet(state, vm)
                if (state.showMessagesSheet) MessagesAndFriendsSheet(state, vm)
                if (state.showImportSheet) ImportPlaylistSheet(vm, str)
                if (state.showRecoverSheet) RecoverPlaylistsSheet(state, vm)
                state.trackForOptions?.let { trk -> TrackOptionsBottomSheet(trk, state, vm) }
                state.showCodeSheetFor?.let { (title, code) ->
                    VisualCodeSheet(title = title, codeData = code, vm = vm, str = str, onDismiss = { vm.setShowCodeFor(null) })
                }
                state.editingCoverPlaylistId?.let { plId ->
                    val pl = state.playlists.firstOrNull { it.id == plId } ?: state.openedPlaylist?.takeIf { it.id == plId }
                    if (pl != null) {
                        SpotifyCoverStudioSheet(
                            playlist = pl,
                            state = state,
                            vm = vm,
                            onDismiss = { vm.setEditingCoverPlaylist(null) }
                        )
                    }
                }

                AnimatedVisibility(
                    visible = state.showDjStudioSheet,
                    enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut()
                ) {
                    AiDjStudioOverlay(state = state, vm = vm)
                }

                if (state.isBuildingAiPlaylist || (state.isGeneratingCover && state.editingCoverPlaylistId == null)) {
                    Card(
                        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 12.dp),
                        shape = RoundedCornerShape(50),
                        colors = CardDefaults.cardColors(containerColor = lgSurfaceBg())
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = if (state.isBuildingAiPlaylist) {
                                    str.t("ה-AI בונה את הפלייליסט שלך...", "AI is building your playlist...")
                                } else {
                                    str.t("מעצב עטיפה לפלייליסט...", "Designing playlist cover...")
                                },
                                color = SpotifyWhite,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                FocusPomodoroFloatingPill(
                    vm = vm,
                    isEn = isEn,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 6.dp)
                )
                MusicCountdownFloatingPill(
                    vm = vm,
                    isEn = isEn,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 48.dp)
                )

                val showQuickHub by SonifyQuickOverlaysBridge.showQuickHub.collectAsState()
                val showFocusTimer by SonifyQuickOverlaysBridge.showFocusTimer.collectAsState()
                if (showQuickHub) {
                    QuickCommandHubSheet(state = state, vm = vm, onDismiss = { SonifyQuickOverlaysBridge.closeQuickHub() })
                }
                if (showFocusTimer) {
                    FocusPomodoroSheet(state = state, vm = vm, onDismiss = { SonifyQuickOverlaysBridge.closeFocusTimer() })
                }
                val showStandbyClock by SonifyDailyOverlaysBridge.showStandbyClock.collectAsState()
                val showDailyGoal by SonifyDailyOverlaysBridge.showDailyGoal.collectAsState()
                val showTapTempo by SonifyDailyOverlaysBridge.showTapTempo.collectAsState()
                if (showStandbyClock) {
                    StandbyDeskClockDialog(state = state, vm = vm, onDismiss = { SonifyDailyOverlaysBridge.closeStandbyClock() })
                }
                if (showDailyGoal) {
                    DailyGoalAndStreakSheet(state = state, vm = vm, onDismiss = { SonifyDailyOverlaysBridge.closeDailyGoal() })
                }
                if (showTapTempo) {
                    TapTempoBpmSheet(state = state, vm = vm, onDismiss = { SonifyDailyOverlaysBridge.closeTapTempo() })
                }
                val showFineSpeed by SonifyExtraOverlaysBridge.showFineSpeedTuner.collectAsState()
                if (showFineSpeed) {
                    FineSpeedTunerSheet(state = state, vm = vm, onDismiss = { SonifyExtraOverlaysBridge.closeFineSpeedTuner() })
                }
                ClipboardMusicLinkBanner(
                    state = state,
                    vm = vm,
                    modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 6.dp)
                )
                LowBatteryEcoGuardEffect(state = state, vm = vm)
                SonifyEssentialGuardsEffect(state = state, vm = vm, appInForeground = appInForeground)

                SonifySleepTimerFloatingPill(
                    isEn = isEn,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 86.dp)
                )

                val canShowMp3ToolsTab = !showNowPlayingOverlay &&
                    !showMoviesHub &&
                    !showSeriesHub &&
                    state.samplesFeed == null &&
                    !state.showDjStudioSheet &&
                    !showDrivingMode &&
                    !showProDj &&
                    (state.showSettings || (showBottomChrome && state.selectedTab == MainTab.LIBRARY))
                if (canShowMp3ToolsTab) {
                    SonifyEdgeDockedMp3Tab(
                        isSettingsScreen = state.showSettings,
                        isEn = isEn,
                        modifier = if (state.showSettings) {
                            Modifier
                                .align(Alignment.TopEnd)
                                .statusBarsPadding()
                                .padding(top = 10.dp, end = 14.dp)
                        } else {
                            Modifier.align(Alignment.TopEnd)
                        }
                    )
                }

                if (showEssentialsHub) {
                    SonifyEssentialsAndExportSheet(
                        state = state,
                        vm = vm,
                        onDismiss = { SonifyEssentialsBridge.closeHub() }
                    )
                }

                singleTrackForExport?.let { expTarget ->
                    SonifySingleTrackExportSheet(
                        target = expTarget,
                        state = state,
                        vm = vm,
                        onDismiss = { SonifyEssentialsBridge.closeSingleTrackExport() }
                    )
                }

                if (showDrivingMode) {
                    SonifyDrivingModeOverlay(
                        state = state,
                        vm = vm,
                        onDismiss = { SonifyEssentialsBridge.closeDrivingMode() }
                    )
                }

                if (showProDj) {
                    SonifyProDjControllerOverlay(
                        state = state,
                        vm = vm,
                        onDismiss = { SonifyProDjBridge.close() }
                    )
                }

                if (showMediaConverter) {
                    SonifyMediaConverterOverlay(
                        state = state,
                        vm = vm,
                        onDismiss = { SonifyMediaConverterBridge.close() }
                    )
                }

                if (showMoviesHub) {
                    OmniBeatMoviesHubScreen(
                        isEn = isEn,
                        onBack = { OmniBeatMoviesBridge.close() },
                        onPauseMusicIfPlaying = {
                            if (state.isPlaying) {
                                vm.setPlayingExplicit(false)
                            }
                        }
                    )
                }

                if (showSeriesHub) {
                    OmniBeatSeriesHubScreen(
                        isEn = isEn,
                        onBack = { OmniBeatSeriesBridge.close() },
                        onPauseMusicIfPlaying = {
                            if (state.isPlaying) {
                                vm.setPlayingExplicit(false)
                            }
                        }
                    )
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 132.dp)
                )

                // OmniBeat 3D Liquid-Glass Launch Splash Overlay (round logo centered + slogan at bottom)
                if (showLaunchSplash) {
                    OmniBeatSplashOverlay(onFinished = onSplashFinished)
                }
            }
            }
        }
    }
}

private enum class BottomNavAnimStyle {
    HOME_BOUNCE,
    SEARCH_TILT,
    LIBRARY_SWAY,
    CREATE_SPIN
}

private data class BottomNavSpec(
    val id: String,
    val label: String,
    val selected: Boolean,
    val animStyle: BottomNavAnimStyle,
    val isCreateAction: Boolean,
    val onSelect: () -> Unit,
    val icon: @Composable (Boolean, Color) -> Unit
)

private class LiquidGlassDockState {
    var dockLeftPx by mutableFloatStateOf(0f)
    var dockTopPx by mutableFloatStateOf(0f)
    var dockRightPx by mutableFloatStateOf(0f)
    var dockBottomPx by mutableFloatStateOf(0f)
    var dockCornerPx by mutableFloatStateOf(40f)
    var lensCenterXPx by mutableFloatStateOf(-1000f)
    var lensCenterYPx by mutableFloatStateOf(-1000f)
    var lensHalfWPx by mutableFloatStateOf(0f)
    var lensHalfHPx by mutableFloatStateOf(0f)
    var lensLift by mutableFloatStateOf(0f)
    var lensVisible by mutableFloatStateOf(0f)
    var moveDir by mutableFloatStateOf(0f)
    var tiltX by mutableFloatStateOf(0f) // Physical left/right roll (-1..+1)
    var tiltY by mutableFloatStateOf(0f) // Physical forward/back pitch (-1..+1)
    var shimmerPhase by mutableFloatStateOf(0f) // Continuous 0..1 gentle optical shimmer cycle
}

private const val LIQUID_GLASS_AGSL_SHADER = """
uniform shader content;
uniform float2 resolution;
uniform float4 dockRect;
uniform float4 lensRect;
uniform float4 params;
uniform float4 extra;
uniform float4 optical;
uniform float4 optics2;
uniform float4 accentRgb;
uniform float4 refrTilt;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
}

float2 calcNormal(float2 p, float2 b, float r) {
    float eps = 1.4;
    float dx = sdRoundBox(p + float2(eps, 0.0), b, r) - sdRoundBox(p - float2(eps, 0.0), b, r);
    float dy = sdRoundBox(p + float2(0.0, eps), b, r) - sdRoundBox(p - float2(0.0, eps), b, r);
    float2 g = float2(dx, dy);
    float len = length(g);
    return len > 0.0001 ? (g / len) : float2(0.0, -1.0);
}

float4 sampleClamped(float2 uv) {
    float2 safeUv = clamp(uv, float2(1.0, 1.0), max(resolution - float2(1.0, 1.0), float2(2.0, 2.0)));
    return float4(content.eval(safeUv));
}

// Smooth 2-ring 17-tap Gaussian optical blur (eliminates harsh double-vision ghosting over text!)
float4 sampleOpticalBlur(float2 uv, float radius) {
    if (radius < 0.40) {
        return sampleClamped(uv);
    }
    float4 c = sampleClamped(uv) * 0.16;
    float r1 = radius * 0.48;
    float d1 = r1 * 0.7071;
    c += sampleClamped(uv + float2( r1,  0.0)) * 0.065;
    c += sampleClamped(uv + float2(-r1,  0.0)) * 0.065;
    c += sampleClamped(uv + float2( 0.0,  r1)) * 0.065;
    c += sampleClamped(uv + float2( 0.0, -r1)) * 0.065;
    c += sampleClamped(uv + float2( d1,  d1)) * 0.065;
    c += sampleClamped(uv + float2(-d1,  d1)) * 0.065;
    c += sampleClamped(uv + float2( d1, -d1)) * 0.065;
    c += sampleClamped(uv + float2(-d1, -d1)) * 0.065;

    float d2 = radius * 0.7071;
    c += sampleClamped(uv + float2( radius,  0.0)) * 0.04;
    c += sampleClamped(uv + float2(-radius,  0.0)) * 0.04;
    c += sampleClamped(uv + float2( 0.0,  radius)) * 0.04;
    c += sampleClamped(uv + float2( 0.0, -radius)) * 0.04;
    c += sampleClamped(uv + float2( d2,  d2)) * 0.04;
    c += sampleClamped(uv + float2(-d2,  d2)) * 0.04;
    c += sampleClamped(uv + float2( d2, -d2)) * 0.04;
    c += sampleClamped(uv + float2(-d2, -d2)) * 0.04;
    return c;
}

// Lightweight 9-tap soft sample for crisp chromatic fringe channels
float4 sampleSoftFast(float2 uv, float radius) {
    if (radius < 0.40) {
        return sampleClamped(uv);
    }
    float4 c = sampleClamped(uv) * 0.24;
    c += sampleClamped(uv + float2( radius,  0.0)) * 0.11;
    c += sampleClamped(uv + float2(-radius,  0.0)) * 0.11;
    c += sampleClamped(uv + float2( 0.0,  radius)) * 0.11;
    c += sampleClamped(uv + float2( 0.0, -radius)) * 0.11;
    float d = radius * 0.7071;
    c += sampleClamped(uv + float2( d,  d)) * 0.08;
    c += sampleClamped(uv + float2(-d,  d)) * 0.08;
    c += sampleClamped(uv + float2( d, -d)) * 0.08;
    c += sampleClamped(uv + float2(-d, -d)) * 0.08;
    return c;
}

// Physically-inspired studio softbox + curved horizon reflection map
float3 sampleStudioEnv(float3 reflDir, float3 prismTint, float phaseRad) {
    float horizon = smoothstep(-0.22, 0.76, -reflDir.y);
    float primarySoftbox = exp(-pow((reflDir.y + 0.64) * 3.6, 2.0)) * (0.72 + 0.28 * cos(reflDir.x * 2.4 - phaseRad));
    float upperStrip = exp(-pow((reflDir.y + 0.32) * 5.2, 2.0)) * smoothstep(-0.6, 0.8, reflDir.x * cos(phaseRad) + 0.4);
    float lowerBounce = exp(-pow((reflDir.y - 0.56) * 3.4, 2.0));
    float3 env = mix(float3(0.03, 0.045, 0.075), float3(0.74, 0.87, 1.0), horizon * 0.42);
    env += float3(1.0, 1.0, 1.0) * (primarySoftbox * 0.62 + upperStrip * 0.24);
    env += prismTint * (lowerBounce * 0.34);
    return env;
}

half4 main(float2 fragCoord) {
    float dockAlpha = params.w;
    if (dockAlpha <= 0.01 || dockRect.z <= dockRect.x + 2.0 || dockRect.w <= dockRect.y + 2.0) {
        return content.eval(fragCoord);
    }

    float2 dockCenter = 0.5 * (dockRect.xy + dockRect.zw);
    float2 dockHalf = 0.5 * (dockRect.zw - dockRect.xy);
    float dockR = min(extra.y, min(dockHalf.x, dockHalf.y));
    float2 pDock = fragCoord - dockCenter;
    float dDock = sdRoundBox(pDock, dockHalf, dockR);

    bool hasLens = (lensRect.z > 2.0 && lensRect.w > 2.0);
    float2 lensCenter = lensRect.xy;
    float2 lensHalf = max(lensRect.zw, float2(1.0, 1.0));
    float lensR = min(dockR, min(lensHalf.x, lensHalf.y));
    float2 pLens = fragCoord - lensCenter;
    float dLens = hasLens ? sdRoundBox(pLens, lensHalf, lensR) : 1000.0;

    if (dDock > 22.0 && dLens > 8.0) {
        return content.eval(fragCoord);
    }

    float4 orig = float4(content.eval(fragCoord));
    float lift = params.x;
    float tiltX = params.y;
    float tiltY = params.z;
    float moveDir = extra.x;

    // Live 14-slider optical controls
    float refrScale = clamp(extra.z, 0.15, 1.70);
    float reflScale = clamp(extra.w, 0.0, 1.70);
    float rimScale = clamp(optical.x, 0.05, 1.70);
    float transparency = clamp(optical.y, 0.15, 0.98);
    float phaseRad = optical.z * 6.2831853;
    float blurStrength = clamp(optical.w, 0.0, 1.50);

    float chromaScale = clamp(optics2.x, 0.0, 1.70);
    float lensMagScale = clamp(optics2.y, 0.0, 1.60);
    float bevelScale = clamp(optics2.z, 0.40, 1.70);
    float shadowScale = clamp(optics2.w, 0.0, 1.60);
    float3 themeAccent = clamp(accentRgb.rgb, float3(0.0), float3(1.0));
    // Directional underlying-text distortion vector driven by device orientation (0 when disabled)
    float2 refrTiltVec = clamp(refrTilt.xy, float2(-1.0, -1.0), float2(1.0, 1.0)) * clamp(refrTilt.z, 0.0, 1.0);

    // Dynamic 3D light vector driven by physical wrist tilt + swipe velocity + smooth light sweep
    float driftX = sin(phaseRad) * 0.22;
    float driftY = cos(phaseRad * 0.5) * 0.08;
    float3 L = normalize(float3(tiltX * 1.55 + moveDir * 0.52 + driftX, tiltY * 1.35 - 0.64 + driftY, 0.88));
    float3 V = float3(0.0, 0.0, 1.0);
    float3 H = normalize(L + V);
    float3 Lopp = normalize(float3(-L.x * 0.90, -L.y * 0.84, 0.74));
    float3 Hopp = normalize(Lopp + V);

    float4 outCol = orig;

    // 0. Realistic Floating Glass Elevation Shadow + Transmitted Lower Caustic Glow
    if (dDock > 0.0 && dDock < 22.0 && shadowScale > 0.01) {
        float2 shadowOff = float2(-tiltX * 5.0, 5.5 - tiltY * 2.2);
        float shadowDist = sdRoundBox(pDock - shadowOff, dockHalf * float2(0.985, 0.95), dockR);
        float shadowAmt = exp(-max(shadowDist, 0.0) * 0.19) * 0.46 * shadowScale * dockAlpha;
        float lowerBias = smoothstep(-dockHalf.y * 0.25, dockHalf.y * 0.85, pDock.y);
        float3 shadowed = outCol.rgb * (1.0 - clamp(shadowAmt * (0.42 + 0.58 * lowerBias), 0.0, 0.68));
        // Delicate transmitted caustic light right under the bottom curved glass lip
        float causticLeak = exp(-max(dDock, 0.0) * 0.36) * lowerBias * 0.095 * shadowScale * reflScale * dockAlpha;
        shadowed += mix(float3(0.74, 0.92, 1.0), themeAccent, 0.40) * causticLeak;
        outCol = float4(clamp(shadowed, 0.0, 1.0), orig.a);
    }

    float dockMask = 1.0 - smoothstep(-1.0, 1.0, dDock);
    float lensMask = hasLens ? (1.0 - smoothstep(-1.0, 1.0, dLens)) : 0.0;

    if (dockMask > 0.001) {
        // 1. Thick Curved Optical Glass Dock: Snell Bevel Refraction + 17-Tap Creamy Blur + 3-Band Rim
        float bevelW = min(dockHalf.y * 0.68, 28.0 * bevelScale);
        float edgeDepth = clamp((-dDock) / max(bevelW, 1.0), 0.0, 1.0);
        // True quarter-circle spherical bevel curvature
        float sinT = clamp(1.0 - edgeDepth, 0.0, 1.0);
        float cosT = sqrt(max(0.05, 1.0 - sinT * sinT));
        float edgeCurve = sinT * sinT;
        float2 nDock = calcNormal(pDock, dockHalf, dockR);

        // Snell's-law radial edge refraction + device-orientation directional distortion of text underneath
        float2 tiltShiftDock = refrTiltVec * (14.5 * refrScale * bevelScale * (0.40 + 0.60 * (1.0 - edgeCurve)));
        float2 biasedNDock = nDock + refrTiltVec * (0.58 * edgeCurve);
        float2 tiltCenterP = pDock - refrTiltVec * (dockHalf * float2(0.42, 0.55));
        float2 dockUV = fragCoord
            - biasedNDock * (edgeCurve * 29.0 * refrScale * bevelScale)
            - (tiltCenterP * 0.036 * refrScale * (1.0 - edgeCurve))
            - tiltShiftDock;

        // Creamy 17-tap Gaussian blur inside body, crisper right on the curved refractive lip
        float centerBlur = (blurStrength * 9.5) * (1.0 - edgeCurve * 0.45);
        float4 baseDock = sampleOpticalBlur(dockUV, centerBlur);

        // Physical Cauchy RGB Chromatic Dispersion along the curved glass rim
        float2 dispDirDock = normalize(nDock + refrTiltVec * 0.45 + float2(0.0001, 0.0));
        float dispDock = edgeCurve * (3.2 + 2.4 * max(abs(tiltX), abs(refrTiltVec.x)) + 1.4 * abs(moveDir)) * refrScale * chromaScale;
        float3 glassRGB = baseDock.rgb;
        if (dispDock > 0.25) {
            float fringeBlur = max(0.0, centerBlur * 0.55);
            float rDock = sampleSoftFast(dockUV + dispDirDock * (dispDock * 0.85), fringeBlur).r;
            float bDock = sampleSoftFast(dockUV - dispDirDock * (dispDock * 1.22), fringeBlur).b;
            glassRGB = float3(rDock, baseDock.g, bDock);
        }

        // Optical vibrancy + Luminance-Adaptive Micro-Contrast (keeps white icons crisp over bright text!)
        float luma = dot(glassRGB, float3(0.299, 0.587, 0.114));
        glassRGB = mix(float3(luma), glassRGB, 1.26);
        float adaptiveDark = smoothstep(0.42, 0.90, luma) * 0.22;
        float3 glassTint = mix(float3(0.045, 0.062, 0.095), themeAccent * 0.14, 0.20);
        float tintMix = clamp(0.14 + (1.0 - transparency) * 0.44 + adaptiveDark, 0.12, 0.64);
        glassRGB = mix(glassRGB, glassTint, tintMix);

        // 3D Curved Surface Normal (gentle dome across interior + steep spherical bevel at edge)
        float2 dockDomeTilt = (pDock / max(dockHalf, float2(1.0, 1.0))) * float2(0.09, 0.26);
        float2 dXy = nDock * (sinT * 0.94) + dockDomeTilt * cosT;
        float dZ = sqrt(max(0.05, 1.0 - clamp(dot(dXy, dXy), 0.0, 0.95)));
        float3 n3Dock = normalize(float3(dXy, dZ));

        // Schlick Fresnel + Virtual Studio Reflection (seamless across full height — zero harsh horizontal seams!)
        float fresnel = 0.045 + 0.955 * pow(max(1.0 - n3Dock.z, 0.0001), 3.3);
        float3 reflDock = normalize(2.0 * n3Dock.z * n3Dock - V);
        float3 prismA = mix(float3(0.68, 0.95, 1.0), themeAccent, 0.28);
        float3 prismB = float3(0.92, 0.80, 1.0);
        float3 studioEnv = sampleStudioEnv(reflDock, mix(prismA, prismB, clamp(0.5 + 0.5 * tiltX, 0.0, 1.0)), phaseRad);

        // Signature 3-Band Thick-Glass Optical Edge: Outer Bright Lip -> Dark Internal Refraction Band -> Inner Caustic Wall
        float outerLip = exp(-abs(dDock) * (0.62 / bevelScale));
        float darkBandCenter = 3.2 * bevelScale;
        float darkBand = exp(-pow(((-dDock) - darkBandCenter) / max(1.6 * bevelScale, 0.6), 2.0));
        float innerWallCenter = 6.2 * bevelScale;
        float innerWall = exp(-pow(((-dDock) - innerWallCenter) / max(2.0 * bevelScale, 0.8), 2.0)) * 0.44;

        glassRGB *= (1.0 - darkBand * 0.16 * bevelScale);

        float ndh = max(dot(n3Dock, H), 0.0001);
        float ndhOpp = max(dot(n3Dock, Hopp), 0.0001);
        float tightSpec = pow(ndh, 46.0);
        float midSpec = pow(ndh, 14.0);
        float broadSheen = pow(ndh, 5.0);
        float oppBounce = pow(ndhOpp, 12.0);

        // Smooth continuous top-to-bottom dome reflection (zero hard halfway seam!)
        float domeGlow = smoothstep(0.65, -0.95, pDock.y / max(dockHalf.y, 1.0)) * (1.0 - edgeCurve * 0.65);
        float sweepX = exp(-pow(((pDock.x / max(dockHalf.x, 1.0)) - (tiltX * 0.72 + driftX * 1.5 + moveDir * 0.45)) * 1.9, 2.0));

        glassRGB += studioEnv * ((0.10 + 0.44 * fresnel) * reflScale);
        glassRGB += float3(1.0, 1.0, 1.0) * (domeGlow * (0.045 + 0.085 * sweepX) * reflScale);
        glassRGB += float3(1.0, 1.0, 1.0) * (outerLip * (0.14 + 0.28 * midSpec + 0.76 * tightSpec) * rimScale);
        glassRGB += prismA * (outerLip * (0.24 * broadSheen * (0.45 + 0.55 * chromaScale)) * rimScale);
        glassRGB += prismB * ((outerLip * 0.28 + innerWall * 0.30) * oppBounce * (0.40 + 0.60 * chromaScale) * rimScale);
        glassRGB += float3(0.90, 0.96, 1.0) * (innerWall * (0.12 + 0.24 * midSpec) * rimScale);

        outCol = mix(outCol, float4(clamp(glassRGB, 0.0, 1.0), orig.a), dockMask * dockAlpha);
    }

    if (lensMask > 0.001) {
        // 2. Active Liquid Droplet: High-Index Convex Magnifying Water-Drop Lens
        float lBevelW = min(lensHalf.y * 0.84, 30.0 * bevelScale);
        float lDepth = clamp((-dLens) / max(lBevelW, 1.0), 0.0, 1.0);
        float lSinT = clamp(1.0 - lDepth, 0.0, 1.0);
        float lCosT = sqrt(max(0.05, 1.0 - lSinT * lSinT));
        float lCurve = lSinT * lSinT;
        float2 nLens = calcNormal(pLens, lensHalf, lensR);

        // True convex optical magnification + 3D viewing-angle parallax refraction of text underneath!
        float magFactor = (0.12 + 0.22 * lift) * lensMagScale;
        float2 tiltLensOffset = refrTiltVec * (lensHalf * float2(0.32, 0.40) * (0.65 + 0.35 * lift));
        float2 domeUV = (lensCenter + tiltLensOffset) + (pLens - tiltLensOffset) * (1.0 - magFactor * lDepth);
        float2 biasedNLens = nLens + refrTiltVec * (0.52 * lCurve);
        float2 refractUV = domeUV
            - biasedNLens * (lCurve * (24.0 + 26.0 * lift) * refrScale * bevelScale)
            - refrTiltVec * (11.0 * refrScale * bevelScale * (0.35 + 0.65 * lDepth));

        // Droplet is optically clearer than the frosted dock behind it (like a pure crystal lens!)
        float dropletBlur = max(0.0, (blurStrength * 2.2) * (1.0 - 0.85 * lift));
        float4 baseLens = sampleSoftFast(refractUV, dropletBlur);

        float2 dispDirLens = normalize(nLens + refrTiltVec * 0.45 + float2(0.0001, 0.0));
        float disp = (2.8 + 5.8 * lift + 2.4 * max(abs(tiltX), abs(refrTiltVec.x))) * (0.25 + 0.75 * lCurve) * refrScale * chromaScale;
        float3 lensRGB = baseLens.rgb;
        if (disp > 0.25) {
            float rCh = sampleSoftFast(refractUV + dispDirLens * (disp * 0.85), dropletBlur * 0.6).r;
            float bCh = sampleSoftFast(refractUV - dispDirLens * (disp * 1.25), dropletBlur * 0.6).b;
            lensRGB = float3(rCh, baseLens.g, bCh);
        }

        // Crisp droplet clarity + luminance protection so active icon stays bright & sharp
        float lumaL = dot(lensRGB, float3(0.299, 0.587, 0.114));
        lensRGB = mix(float3(lumaL), lensRGB, 1.34);
        float adaptL = smoothstep(0.48, 0.92, lumaL) * 0.18;
        float3 dropletTint = mix(float3(0.11, 0.16, 0.24), themeAccent * 0.30, 0.24);
        lensRGB = mix(lensRGB, dropletTint, clamp(0.10 + (1.0 - transparency) * 0.16 + adaptL - 0.06 * lift, 0.05, 0.38));

        // 3D Spherical Meniscus Dome Normal (continuous across full droplet — zero horizontal cutoff!)
        float2 domeTilt = (pLens / max(lensHalf, float2(1.0, 1.0))) * float2(0.30, 0.44);
        float2 xyNorm = nLens * (lSinT * 0.94) + domeTilt * lCosT;
        float zNorm = sqrt(max(0.05, 1.0 - clamp(dot(xyNorm, xyNorm), 0.0, 0.95)));
        float3 n3Lens = normalize(float3(xyNorm, zNorm));

        float lFresnel = 0.05 + 0.95 * pow(max(1.0 - n3Lens.z, 0.0001), 2.9);
        float3 reflLens = normalize(2.0 * n3Lens.z * n3Lens - V);
        float3 iceHighlight = mix(float3(0.72, 0.96, 1.0), themeAccent, 0.24);
        float3 pearlBounce = float3(0.95, 0.82, 1.0);
        float3 lensEnv = sampleStudioEnv(reflLens, iceHighlight, phaseRad + 0.55);

        // 3-band droplet bevel: outer razor lip -> subtle dark thickness ring -> inner caustic wall
        float lOuterLip = exp(-abs(dLens) * (0.56 / bevelScale));
        float lDarkRing = exp(-pow(((-dLens) - 2.8 * bevelScale) / max(1.4 * bevelScale, 0.5), 2.0));
        float lInnerWall = exp(-pow(((-dLens) - 5.2 * bevelScale) / max(1.8 * bevelScale, 0.7), 2.0)) * 0.48;
        lensRGB *= (1.0 - lDarkRing * 0.14 * bevelScale);

        float ndhL = max(dot(n3Lens, H), 0.0001);
        float ndhLOpp = max(dot(n3Lens, Hopp), 0.0001);

        float razorGlint = pow(ndhL, 58.0);
        float crispArc = pow(ndhL, 16.0);
        float broadGlow = pow(ndhL, 5.2);
        float internalBounce = pow(ndhLOpp, 11.0);

        // Focused internal caustic light pool on opposite side of droplet
        float2 causticPos = -L.xy * (lensHalf * 0.44);
        float causticPool = exp(-length((pLens - causticPos) / max(lensHalf, float2(1.0, 1.0))) * 2.2);

        // Continuous upper dome soft reflection
        float smoothDome = smoothstep(0.55, -0.95, pLens.y / max(lensHalf.y, 1.0)) * (1.0 - lCurve * 0.55);

        lensRGB += lensEnv * ((0.14 + 0.48 * lFresnel) * (0.86 + 0.28 * lift) * reflScale);
        lensRGB += float3(1.0, 1.0, 1.0) * (smoothDome * (0.08 + 0.07 * lift) * reflScale);
        lensRGB += float3(1.0, 1.0, 1.0) * (lOuterLip * (0.16 + 0.34 * crispArc + 0.92 * razorGlint) * (0.92 + 0.28 * lift) * rimScale);
        lensRGB += iceHighlight * ((lOuterLip * 0.30 + lInnerWall * 0.24) * broadGlow * (0.45 + 0.55 * chromaScale) * rimScale);
        lensRGB += pearlBounce * ((lOuterLip * 0.36 + lInnerWall * 0.28) * internalBounce * (0.45 + 0.55 * chromaScale) * rimScale);
        lensRGB += mix(float3(0.95, 0.99, 1.0), themeAccent, 0.22) * (causticPool * (0.12 + 0.14 * lift) * reflScale);

        outCol = mix(outCol, float4(clamp(lensRGB, 0.0, 1.0), orig.a), lensMask * dockAlpha);
    }

    return half4(outCol);
}"""

@Composable
private fun LiquidGlassTiltSensorEffect(
    enabled: Boolean,
    glassState: LiquidGlassDockState? = null,
    runtimeState: LiquidGlassRuntimeState? = null,
    sensitivity: Float = 1.10f
) {
    val context = LocalContext.current
    val latestSensitivity by rememberUpdatedState(sensitivity.coerceIn(0.25f, 1.80f))
    DisposableEffect(context, enabled, glassState != null, runtimeState != null) {
        if (!enabled || (glassState == null && runtimeState == null)) {
            glassState?.tiltX = 0f
            glassState?.tiltY = 0f
            runtimeState?.tiltX = 0f
            runtimeState?.tiltY = 0f
            return@DisposableEffect onDispose {}
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || sensor == null) {
            return@DisposableEffect onDispose {}
        }

        val uses3DOrientation = sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR ||
            sensor.type == Sensor.TYPE_ROTATION_VECTOR
        val rotMatrix = FloatArray(9)
        val remappedMatrix = FloatArray(9)
        val refMatrix = FloatArray(9)
        var hasRefMatrix = false
        var lastDisplayRot = -1

        var smoothX = glassState?.tiltX ?: runtimeState?.tiltX ?: 0f
        var smoothY = glassState?.tiltY ?: runtimeState?.tiltY ?: 0f
        var baseZ = Float.NaN

        fun reorthonormalizeRef(m: FloatArray) {
            // Orthonormalize columns 0, 1, 2 of 3x3 row-major matrix via Gram-Schmidt so SO(3) never drifts
            var c2x = m[2]; var c2y = m[5]; var c2z = m[8]
            val l2 = kotlin.math.sqrt((c2x * c2x + c2y * c2y + c2z * c2z).toDouble()).toFloat().coerceAtLeast(1e-5f)
            c2x /= l2; c2y /= l2; c2z /= l2

            var c0x = m[0]; var c0y = m[3]; var c0z = m[6]
            val dot02 = c0x * c2x + c0y * c2y + c0z * c2z
            c0x -= dot02 * c2x; c0y -= dot02 * c2y; c0z -= dot02 * c2z
            val l0 = kotlin.math.sqrt((c0x * c0x + c0y * c0y + c0z * c0z).toDouble()).toFloat().coerceAtLeast(1e-5f)
            c0x /= l0; c0y /= l0; c0z /= l0

            // c1 = c2 x c0 (right-handed basis)
            val c1x = c2y * c0z - c2z * c0y
            val c1y = c2z * c0x - c2x * c0z
            val c1z = c2x * c0y - c2y * c0x

            m[0] = c0x; m[3] = c0y; m[6] = c0z
            m[1] = c1x; m[4] = c1y; m[7] = c1z
            m[2] = c2x; m[5] = c2y; m[8] = c2z
        }

        fun currentDisplayRotation(): Int {
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    context.display?.rotation ?: Surface.ROTATION_0
                } else {
                    @Suppress("DEPRECATION")
                    (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation ?: Surface.ROTATION_0
                }
            }.getOrDefault(Surface.ROTATION_0)
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val vals = event.values
                if (vals.size < 3) return
                val sens = latestSensitivity
                val rot = currentDisplayRotation()
                val rawX: Float
                val rawY: Float

                if (uses3DOrientation) {
                    SensorManager.getRotationMatrixFromVector(rotMatrix, vals)
                    val (axisX, axisY) = when (rot) {
                        Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
                        Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
                        Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
                        else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
                    }
                    SensorManager.remapCoordinateSystem(rotMatrix, axisX, axisY, remappedMatrix)
                    if (!hasRefMatrix || rot != lastDisplayRot) {
                        remappedMatrix.copyInto(refMatrix)
                        hasRefMatrix = true
                        lastDisplayRot = rot
                    }
                    // Gimbal-lock-free 3D viewing vector: resting screen normal (col 2 of refMatrix)
                    // projected into current screen coordinates (R_cur^T * V_world).
                    // Works identically at 0° flat, 45° desk, 90° upright, and 120° lying down with ZERO sign flips!
                    val vx = remappedMatrix[0] * refMatrix[2] + remappedMatrix[3] * refMatrix[5] + remappedMatrix[6] * refMatrix[8]
                    val vy = remappedMatrix[1] * refMatrix[2] + remappedMatrix[4] * refMatrix[5] + remappedMatrix[7] * refMatrix[8]
                    val vz = remappedMatrix[2] * refMatrix[2] + remappedMatrix[5] * refMatrix[5] + remappedMatrix[8] * refMatrix[8]
                    val angleX = atan2(vx.toDouble(), vz.coerceAtLeast(0.25f).toDouble()).toFloat()
                    val angleY = atan2((-vy).toDouble(), vz.coerceAtLeast(0.25f).toDouble()).toFloat()

                    // Consistent in-plane steering-wheel roll around screen normal (same sign as left/right twist!)
                    val dR00 = refMatrix[0] * remappedMatrix[0] + refMatrix[3] * remappedMatrix[3] + refMatrix[6] * remappedMatrix[6]
                    val dR11 = refMatrix[1] * remappedMatrix[1] + refMatrix[4] * remappedMatrix[4] + refMatrix[7] * remappedMatrix[7]
                    val dR10 = refMatrix[1] * remappedMatrix[0] + refMatrix[4] * remappedMatrix[3] + refMatrix[7] * remappedMatrix[6]
                    val dR01 = refMatrix[0] * remappedMatrix[1] + refMatrix[3] * remappedMatrix[4] + refMatrix[6] * remappedMatrix[7]
                    val steerZ = atan2((dR10 - dR01).toDouble(), (dR00 + dR11).coerceAtLeast(0.05f).toDouble()).toFloat()
                    val uprightFactor = abs(remappedMatrix[7]).coerceIn(0f, 1f)

                    // Gentle SO(3) resting-pose adaptation (~3.5s half-life) so changing posture re-centers smoothly
                    for (idx in 0 until 9) {
                        refMatrix[idx] += (remappedMatrix[idx] - refMatrix[idx]) * 0.0045f
                    }
                    reorthonormalizeRef(refMatrix)

                    rawX = ((angleX * 1.45f + steerZ * 0.55f * uprightFactor) * sens).coerceIn(-1f, 1f)
                    rawY = ((angleY * 1.45f) * sens).coerceIn(-1f, 1f)
                } else {
                    val ax = vals[0]
                    val ay = vals[1]
                    val gz = vals[2]
                    // Remap gravity X axis to match actual screen orientation (Portrait / Landscape / Reverse)
                    val orientedX = when (rot) {
                        Surface.ROTATION_90 -> -ay
                        Surface.ROTATION_180 -> -ax
                        Surface.ROTATION_270 -> ay
                        else -> ax
                    }
                    if (baseZ.isNaN()) {
                        baseZ = gz
                    } else {
                        baseZ = baseZ * 0.996f + gz * 0.004f
                    }
                    rawX = ((orientedX / 2.8f) * sens).coerceIn(-1f, 1f)
                    rawY = (((gz - baseZ) / 2.3f) * sens).coerceIn(-1f, 1f)
                }

                smoothX += (rawX - smoothX) * 0.26f
                smoothY += (rawY - smoothY) * 0.26f
                val prevX = glassState?.tiltX ?: runtimeState?.tiltX ?: 0f
                val prevY = glassState?.tiltY ?: runtimeState?.tiltY ?: 0f
                if (abs(smoothX - prevX) > 0.003f || abs(smoothY - prevY) > 0.003f) {
                    glassState?.tiltX = smoothX
                    glassState?.tiltY = smoothY
                    runtimeState?.tiltX = smoothX
                    runtimeState?.tiltY = smoothY
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        runCatching {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        onDispose {
            runCatching { sm.unregisterListener(listener) }
        }
    }
}

@Composable
private fun SpotifyBottomNavBar(
    state: UiState,
    vm: AppViewModel,
    navBarStyle: BottomNavBarStyle = BottomNavBarStyle.LIQUID_GLASS,
    glassState: LiquidGlassDockState? = null,
    hasAgslBackdrop: Boolean = false,
    lightweightNavAnim: Boolean = false,
    hapticEnabled: Boolean = true,
    dockPrefs: LiquidGlassDesignPrefs = LiquidGlassDesignPrefs(),
    enableTiltReflections: Boolean = true
) {
    val bounceScale = dockPrefs.dockLensPhysicsBounce.coerceIn(0.30f, 1.50f)
    val cornerRoundness = dockPrefs.dockCornerRoundness.coerceIn(0.45f, 1.00f)
    val sideMarginDp = dockPrefs.dockHorizontalMarginDp.coerceIn(4f, 28f).dp
    val lensMagScale = dockPrefs.dockLensMagnification.coerceIn(0f, 1.50f)
    val glassTransparency = dockPrefs.dockTransparency.coerceIn(0.20f, 0.95f)
    val reflIntensity = dockPrefs.dockReflectionIntensity.coerceIn(0f, 1.60f)
    val rimBrightness = dockPrefs.dockRimBrightness.coerceIn(0.10f, 1.60f)
    val bevelThick = dockPrefs.dockBevelThickness.coerceIn(0.45f, 1.60f)
    val chromaDisp = dockPrefs.dockChromaticDispersion.coerceIn(0f, 1.60f)
    val str = state.strings
    val isTopLevel = state.openedPlaylist == null &&
        state.openedArtist == null &&
        state.openedCategoryHub == null &&
        state.openedLiveEvent == null
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val navSpecs = buildList {
        add(
            BottomNavSpec(
                id = "home",
                label = str.home,
                selected = isTopLevel && state.selectedTab == MainTab.HOME,
                animStyle = BottomNavAnimStyle.HOME_BOUNCE,
                isCreateAction = false,
                onSelect = { vm.selectTab(MainTab.HOME) },
                icon = { sel, tint -> SpotifyNavHomeIcon(sel, tint, size = 23.dp) }
            )
        )
        add(
            BottomNavSpec(
                id = "search",
                label = str.search,
                selected = isTopLevel && state.selectedTab == MainTab.SEARCH,
                animStyle = BottomNavAnimStyle.SEARCH_TILT,
                isCreateAction = false,
                onSelect = { vm.selectTab(MainTab.SEARCH) },
                icon = { sel, tint -> SpotifyNavSearchIcon(sel, tint, size = 23.dp) }
            )
        )
        add(
            BottomNavSpec(
                id = "library",
                label = str.yourLibrary,
                selected = isTopLevel && state.selectedTab == MainTab.LIBRARY,
                animStyle = BottomNavAnimStyle.LIBRARY_SWAY,
                isCreateAction = false,
                onSelect = { vm.selectTab(MainTab.LIBRARY) },
                icon = { sel, tint -> SpotifyNavLibraryIcon(sel, tint, size = 23.dp) }
            )
        )
        if (state.settings.showCreateNavButton) {
            add(
                BottomNavSpec(
                    id = "create",
                    label = str.create,
                    selected = state.showCreateSheet,
                    animStyle = BottomNavAnimStyle.CREATE_SPIN,
                    isCreateAction = true,
                    onSelect = { vm.setShowCreateSheet(true) },
                    icon = { _, tint -> SpotifyNavCreateIcon(tint, size = 23.dp) }
                )
            )
        }
    }

    if (navBarStyle == BottomNavBarStyle.CLASSIC) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            navSpecs.forEach { spec ->
                ClassicNavItemBox(
                    label = spec.label,
                    selected = spec.selected,
                    animStyle = spec.animStyle,
                    lightweight = lightweightNavAnim,
                    onClick = spec.onSelect,
                    icon = spec.icon
                )
            }
        }
        return
    }

    val selectedIndex = navSpecs.indexOfFirst { it.selected }
    val latestNavSpecs by rememberUpdatedState(navSpecs)
    val latestHapticEnabled by rememberUpdatedState(hapticEnabled)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val navScope = rememberCoroutineScope()

    var dockWidthPx by remember { mutableFloatStateOf(0f) }
    var dockHeightPx by remember { mutableFloatStateOf(0f) }
    var dockRootX by remember { mutableFloatStateOf(0f) }
    var dockRootY by remember { mutableFloatStateOf(0f) }
    val itemCenterXs = remember { mutableStateMapOf<Int, Float>() }

    // Liquid Glass live physics state
    var isSlidingGlass by remember { mutableStateOf(false) }
    var hoveredIdx by remember { mutableIntStateOf(-1) }
    var prevSelectedIndex by remember { mutableIntStateOf(selectedIndex) }
    var sameTabPulseTick by remember { mutableIntStateOf(0) }
    var hasInitializedLens by remember { mutableStateOf(false) }

    val lensCenterXAnim = remember { Animatable(0f) }
    val lensLiftAnim = remember { Animatable(0f) }      // 0f = resting crystal pill, 1f = inflated droplet
    val lensStretchXAnim = remember { Animatable(1f) }  // Velocity-driven horizontal liquid elongation
    val lensSquashYAnim = remember { Animatable(1f) }   // Volume-preserving vertical compression
    val lensDirAnim = remember { Animatable(0f) }       // -1f..+1f directional momentum
    val lensVisibleAnim = remember { Animatable(if (selectedIndex >= 0) 1f else 0f) }

    var settleJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun centerXFor(index: Int, count: Int): Float {
        itemCenterXs[index]?.let { return it }
        if (count <= 0 || dockWidthPx <= 1f) return dockWidthPx * 0.5f
        val visualSlot = if (isRtl) (count - 1 - index) else index
        val slotW = dockWidthPx / count.toFloat()
        return slotW * (visualSlot + 0.5f)
    }

    fun nearestIndexForX(x: Float, count: Int): Int {
        if (count <= 0) return 0
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        for (i in 0 until count) {
            val d = abs(centerXFor(i, count) - x)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx
    }

    // Snap glass lens to initial selected tab once layout is measured
    LaunchedEffect(dockWidthPx, itemCenterXs.size, navSpecs.size, isRtl) {
        if (dockWidthPx > 1f && selectedIndex in navSpecs.indices && !isSlidingGlass) {
            val targetX = centerXFor(selectedIndex, navSpecs.size)
            if (!hasInitializedLens) {
                lensCenterXAnim.snapTo(targetX)
                lensVisibleAnim.snapTo(1f)
                hasInitializedLens = true
                prevSelectedIndex = selectedIndex
            }
        }
    }

    // Smooth Liquid Glass glide on tap between tabs (fluid lift + stretch + jelly settle)
    LaunchedEffect(selectedIndex, navSpecs.size) {
        if (isSlidingGlass) {
            prevSelectedIndex = selectedIndex
            return@LaunchedEffect
        }
        if (selectedIndex < 0) {
            lensVisibleAnim.animateTo(0f, tween(180))
            prevSelectedIndex = -1
            return@LaunchedEffect
        }
        if (dockWidthPx <= 1f) return@LaunchedEffect
        val targetX = centerXFor(selectedIndex, navSpecs.size)
        if (!hasInitializedLens) {
            lensCenterXAnim.snapTo(targetX)
            lensVisibleAnim.snapTo(1f)
            hasInitializedLens = true
            prevSelectedIndex = selectedIndex
            return@LaunchedEffect
        }

        val oldX = lensCenterXAnim.value
        val dx = targetX - oldX
        val distFrac = (abs(dx) / dockWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val moveDir = if (dx >= 0f) 1f else -1f
        val spanSteps = if (prevSelectedIndex >= 0) abs(selectedIndex - prevSelectedIndex) else 1
        prevSelectedIndex = selectedIndex

        settleJob?.cancel()
        settleJob = navScope.launch {
            launch { lensVisibleAnim.animateTo(1f, tween(140)) }
            if (lightweightNavAnim) {
                launch { lensCenterXAnim.animateTo(targetX, tween(150)) }
                launch { lensLiftAnim.animateTo(0f, tween(120)) }
                launch { lensStretchXAnim.animateTo(1f, tween(120)) }
                launch { lensSquashYAnim.animateTo(1f, tween(120)) }
                return@launch
            }

            val peakStretch = (1f + (0.16f + distFrac * 0.26f + spanSteps * 0.03f) * bounceScale).coerceAtMost(1.48f)
            val peakSquash = (1f / (1f + (peakStretch - 1f) * 0.45f)).coerceIn(0.80f, 1f)

            launch {
                lensDirAnim.animateTo(moveDir, tween(90))
                delay(160L)
                lensDirAnim.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 320f))
            }
            launch {
                lensLiftAnim.animateTo(0.95f, tween(105))
                delay(85L)
                lensLiftAnim.animateTo(0f, spring(dampingRatio = 0.64f, stiffness = 320f))
            }
            launch {
                lensStretchXAnim.animateTo(peakStretch, tween(105))
                lensStretchXAnim.animateTo(1f, spring(dampingRatio = 0.48f, stiffness = 340f))
            }
            launch {
                lensSquashYAnim.animateTo(peakSquash, tween(105))
                lensSquashYAnim.animateTo(1f, spring(dampingRatio = 0.48f, stiffness = 340f))
            }
            lensCenterXAnim.animateTo(
                targetValue = targetX,
                animationSpec = spring(dampingRatio = 0.66f, stiffness = 340f)
            )
        }
    }

    // Tactile liquid pulse when tapping the already-active tab
    LaunchedEffect(sameTabPulseTick) {
        if (sameTabPulseTick == 0 || isSlidingGlass || lightweightNavAnim) return@LaunchedEffect
        settleJob?.cancel()
        settleJob = navScope.launch {
            launch {
                lensLiftAnim.animateTo(0.68f, tween(85))
                lensLiftAnim.animateTo(0f, spring(dampingRatio = 0.60f, stiffness = 340f))
            }
            launch {
                lensStretchXAnim.animateTo(1.14f, tween(80))
                lensStretchXAnim.animateTo(1f, spring(dampingRatio = 0.44f, stiffness = 380f))
            }
            lensSquashYAnim.animateTo(0.91f, tween(80))
            lensSquashYAnim.animateTo(1f, spring(dampingRatio = 0.44f, stiffness = 380f))
        }
    }

    val count = navSpecs.size.coerceAtLeast(1)
    val visAlpha = lensVisibleAnim.value.coerceIn(0f, 1f)
    val liveCenterX = if (hasInitializedLens || isSlidingGlass) lensCenterXAnim.value
    else if (selectedIndex in navSpecs.indices) centerXFor(selectedIndex, count)
    else -1000f
    val lift = lensLiftAnim.value.coerceIn(0f, 1.25f)
    val stretchX = lensStretchXAnim.value.coerceIn(0.85f, 1.44f)
    val squashY = lensSquashYAnim.value.coerceIn(0.78f, 1.22f)
    val moveDir = lensDirAnim.value.coerceIn(-1f, 1f)

    // Publish exact root pixel geometry for the GPU AGSL background refraction shader (zero recomposition!)
    SideEffect {
        if (glassState != null && dockWidthPx > 1f && dockHeightPx > 1f) {
            val slotW = dockWidthPx / count.toFloat()
            val pad8Px = with(density) { 8.dp.toPx() }
            val pad4Px = with(density) { 4.dp.toPx() }
            val pad2Px = with(density) { 2.dp.toPx() }
            val minW = with(density) { 62.dp.toPx() }
            val maxW = with(density) { 110.dp.toPx() }
            val minH = with(density) { 38.dp.toPx() }
            val baseW = (slotW - pad8Px).coerceIn(minW, maxW)
            val baseH = (dockHeightPx - pad8Px).coerceAtLeast(minH)
            val pillW = (baseW * (1f + 0.12f * lift) * stretchX).coerceAtMost(dockWidthPx - pad4Px)
            val pillH = (baseH * (1f + 0.09f * lift) * squashY).coerceAtMost(dockHeightPx - pad2Px)
            val cxLocal = liveCenterX.coerceIn(
                pillW / 2f + pad2Px,
                (dockWidthPx - pillW / 2f - pad2Px).coerceAtLeast(pillW / 2f)
            )

            glassState.dockLeftPx = dockRootX
            glassState.dockTopPx = dockRootY
            glassState.dockRightPx = dockRootX + dockWidthPx
            glassState.dockBottomPx = dockRootY + dockHeightPx
            glassState.dockCornerPx = (dockHeightPx / 2f) * cornerRoundness
            glassState.lensCenterXPx = dockRootX + cxLocal
            glassState.lensCenterYPx = dockRootY + dockHeightPx / 2f
            glassState.lensHalfWPx = pillW / 2f
            glassState.lensHalfHPx = pillH / 2f
            glassState.lensLift = lift
            glassState.lensVisible = visAlpha
            glassState.moveDir = moveDir
        }
    }

    // Floating Liquid Glass Dock Container:
    // On API 33+ (hasAgslBackdrop = true), background is transparent so the REAL GPU-refracted pixels shine straight through!
    val clipPercent = (50f * cornerRoundness).roundToInt().coerceIn(22, 50)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = sideMarginDp, vertical = 4.dp)
            .clip(RoundedCornerShape(clipPercent))
            .then(
                if (hasAgslBackdrop) Modifier
                else Modifier.background(
                    Brush.verticalGradient(
                        0f to Color(0xFF344058).copy(alpha = (0.58f - glassTransparency * 0.22f).coerceIn(0.28f, 0.56f)),
                        0.42f to Color(0xFF182030).copy(alpha = (0.70f - glassTransparency * 0.20f).coerceIn(0.42f, 0.68f)),
                        1f to Color(0xFF0D121D).copy(alpha = (0.80f - glassTransparency * 0.16f).coerceIn(0.56f, 0.78f))
                    )
                )
            )
            .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                dockRootX = pos.x
                dockRootY = pos.y
                dockWidthPx = coords.size.width.toFloat().coerceAtLeast(1f)
                dockHeightPx = coords.size.height.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(navSpecs.size, lightweightNavAnim, isRtl) {
                val slop = (viewConfiguration.touchSlop * 0.55f).coerceAtLeast(9f)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val startX = down.position.x.coerceIn(0f, dockWidthPx.coerceAtLeast(1f))
                    val startY = down.position.y
                    var lastX = startX
                    var lastNs = System.nanoTime()
                    var smoothedVelX = 0f
                    var activeSlide = false
                    var lastHover = -1

                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break

                        if (!change.pressed) {
                            if (activeSlide) {
                                change.consume()
                                val specs = latestNavSpecs
                                val cnt = specs.size
                                val releaseX = change.position.x.coerceIn(0f, dockWidthPx.coerceAtLeast(1f))
                                val projectedX = (releaseX + smoothedVelX * 0.045f).coerceIn(0f, dockWidthPx.coerceAtLeast(1f))
                                val targetIdx = nearestIndexForX(projectedX, cnt)
                                val targetCenter = centerXFor(targetIdx, cnt)
                                val landedSpec = specs.getOrNull(targetIdx)

                                isSlidingGlass = false
                                hoveredIdx = -1
                                prevSelectedIndex = targetIdx

                                if (latestHapticEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                                landedSpec?.onSelect?.invoke()

                                val initVel = smoothedVelX.coerceIn(-2200f, 2200f)
                                settleJob?.cancel()
                                settleJob = navScope.launch {
                                    launch {
                                        lensCenterXAnim.animateTo(
                                            targetValue = targetCenter,
                                            initialVelocity = initVel * 0.35f,
                                            animationSpec = spring(
                                                dampingRatio = if (lightweightNavAnim) 0.85f else 0.56f,
                                                stiffness = 380f
                                            )
                                        )
                                    }
                                    launch {
                                        lensStretchXAnim.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(dampingRatio = 0.46f, stiffness = 360f)
                                        )
                                    }
                                    launch {
                                        lensSquashYAnim.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(dampingRatio = 0.46f, stiffness = 360f)
                                        )
                                    }
                                    launch {
                                        lensDirAnim.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.68f, stiffness = 320f)
                                        )
                                    }
                                    lensLiftAnim.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(dampingRatio = 0.64f, stiffness = 340f)
                                    )
                                }
                            }
                            break
                        }

                        val curX = change.position.x.coerceIn(0f, dockWidthPx.coerceAtLeast(1f))
                        val curY = change.position.y
                        val dxFromStart = curX - startX
                        val dyFromStart = curY - startY

                        if (!activeSlide) {
                            if (abs(dxFromStart) > slop && abs(dxFromStart) >= abs(dyFromStart) * 0.80f) {
                                activeSlide = true
                                change.consume()
                                settleJob?.cancel()
                                isSlidingGlass = true
                                val specs = latestNavSpecs
                                val cnt = specs.size
                                val halfPill = (dockWidthPx / cnt.coerceAtLeast(1).toFloat()) * 0.46f
                                val clampedX = curX.coerceIn(halfPill, (dockWidthPx - halfPill).coerceAtLeast(halfPill))
                                lastHover = nearestIndexForX(clampedX, cnt)
                                hoveredIdx = lastHover
                                lastX = curX
                                lastNs = System.nanoTime()
                                smoothedVelX = 0f

                                if (latestHapticEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                navScope.launch {
                                    lensVisibleAnim.snapTo(1f)
                                    launch { lensCenterXAnim.snapTo(clampedX) }
                                    launch {
                                        lensLiftAnim.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(dampingRatio = 0.62f, stiffness = 460f)
                                        )
                                    }
                                }
                            }
                        } else {
                            change.consume()
                            val stepDx = curX - lastX
                            val nowNs = System.nanoTime()
                            val dtSec = ((nowNs - lastNs) / 1_000_000_000f).coerceAtLeast(0.004f)
                            lastNs = nowNs
                            lastX = curX

                            val instVel = stepDx / dtSec
                            smoothedVelX = smoothedVelX * 0.62f + instVel * 0.38f

                            val specs = latestNavSpecs
                            val cnt = specs.size
                            val halfPill = (dockWidthPx / cnt.coerceAtLeast(1).toFloat()) * 0.46f
                            val minX = halfPill
                            val maxX = (dockWidthPx - halfPill).coerceAtLeast(halfPill)
                            val targetLensX = when {
                                curX < minX -> minX - (minX - curX) * 0.18f
                                curX > maxX -> maxX + (curX - maxX) * 0.18f
                                else -> curX
                            }

                            val newHover = nearestIndexForX(curX, cnt)
                            if (newHover != lastHover) {
                                lastHover = newHover
                                hoveredIdx = newHover
                                if (latestHapticEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }

                            val velNorm = (abs(smoothedVelX) / 2000f).coerceIn(0f, 1f)
                            val targetStretchX = (1f + velNorm * 0.32f * bounceScale).coerceAtMost(1.48f)
                            val targetSquashY = (1f / (1f + velNorm * 0.15f * bounceScale)).coerceIn(0.80f, 1f)
                            val targetDir = (smoothedVelX / 1050f).coerceIn(-1f, 1f)

                            navScope.launch {
                                lensCenterXAnim.snapTo(targetLensX)
                                if (!lightweightNavAnim) {
                                    lensStretchXAnim.snapTo(lensStretchXAnim.value * 0.55f + targetStretchX * 0.45f)
                                    lensSquashYAnim.snapTo(lensSquashYAnim.value * 0.55f + targetSquashY * 0.45f)
                                    lensDirAnim.snapTo(lensDirAnim.value * 0.60f + targetDir * 0.40f)
                                }
                            }
                        }
                    }
                }
            }
    ) {
        // LAYER 1 (Behind Icons): Fallback translucent crystal body ONLY when AGSL shader isn't active
        if (!hasAgslBackdrop && visAlpha > 0.01f && dockWidthPx > 1f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val h = size.height
                val slotW = size.width / count.toFloat()
                val baseW = (slotW - 8.dp.toPx()).coerceIn(62.dp.toPx(), 110.dp.toPx())
                val baseH = (h - 8.dp.toPx()).coerceAtLeast(38.dp.toPx())
                val pillW = (baseW * (1f + 0.12f * lift) * stretchX).coerceAtMost(size.width - 4.dp.toPx())
                val pillH = (baseH * (1f + 0.09f * lift) * squashY).coerceAtMost(h - 2.dp.toPx())
                val cx = liveCenterX.coerceIn(pillW / 2f + 2.dp.toPx(), (size.width - pillW / 2f - 2.dp.toPx()).coerceAtLeast(pillW / 2f))
                val cy = h / 2f
                val topLeft = Offset(cx - pillW / 2f, cy - pillH / 2f)
                val pillSize = Size(pillW, pillH)
                val corner = CornerRadius(pillH / 2f, pillH / 2f)
                val tx = if (enableTiltReflections) (glassState?.tiltX ?: 0f) else 0f

                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = (0.18f + 0.16f * lift) * visAlpha),
                        0.5f to Color.White.copy(alpha = (0.08f + 0.06f * lift) * visAlpha),
                        1f to Color.White.copy(alpha = (0.14f + 0.10f * lift) * visAlpha),
                        startY = topLeft.y,
                        endY = topLeft.y + pillH
                    ),
                    topLeft = topLeft,
                    size = pillSize,
                    cornerRadius = corner
                )
                if (!lightweightNavAnim) {
                    val prismAlpha = ((0.30f * lift) + (0.26f * abs(tx))).coerceIn(0.12f, 0.52f) * visAlpha
                    val sign = if (tx >= 0f) 1f else -1f
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = if (sign >= 0f) listOf(Color(0xFFC8A2FF).copy(alpha = prismAlpha), Color(0xFF7CE8FF).copy(alpha = prismAlpha))
                            else listOf(Color(0xFF7CE8FF).copy(alpha = prismAlpha), Color(0xFFC8A2FF).copy(alpha = prismAlpha)),
                            startX = topLeft.x,
                            endX = topLeft.x + pillW
                        ),
                        topLeft = topLeft,
                        size = pillSize,
                        cornerRadius = corner,
                        style = Stroke(width = 1.4.dp.toPx())
                    )
                }
            }
        }

        // LAYER 2: 4 Navigation Icons with Real Convex Optical Lens Magnification & Micro-Refraction
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            navSpecs.forEachIndexed { idx, spec ->
                val iconCenter = centerXFor(idx, count)
                val lensRadius = (dockWidthPx / count.toFloat()).coerceAtLeast(1f) * 0.82f
                val signedOffsetNorm = ((iconCenter - liveCenterX) / lensRadius.coerceAtLeast(1f)).coerceIn(-1.5f, 1.5f)
                val dist = abs(iconCenter - liveCenterX)
                val lensProximity = if (visAlpha > 0.02f && dist < lensRadius) {
                    ((1f + cos((dist / lensRadius) * PI).toFloat()) * 0.5f).coerceIn(0f, 1f) * visAlpha
                } else 0f
                val isUnderLens = if (isSlidingGlass) hoveredIdx == idx else spec.selected

                NavItemBox(
                    label = spec.label,
                    isUnderLens = isUnderLens,
                    lensProximity = lensProximity,
                    lensLift = lift,
                    signedLensOffset = signedOffsetNorm,
                    moveDir = moveDir,
                    lensMagScale = lensMagScale,
                    isCreateAction = spec.isCreateAction,
                    lightweight = lightweightNavAnim,
                    navBarRootX = dockRootX,
                    onCenterXMeasured = { cx -> itemCenterXs[idx] = cx },
                    onClick = {
                        if (spec.selected && !spec.isCreateAction) {
                            sameTabPulseTick++
                        }
                        spec.onSelect()
                    },
                    icon = spec.icon
                )
            }
        }

        // LAYER 3 (Over Icons, Non-Interactive): Pure Tangential Curved-Bevel Optical Specular & 3-Band Glass Rim
        // Zero artificial '+' cross stickers and zero flat horizontal cutoffs — strictly flush along the curved bevel!
        if (dockWidthPx > 1f) {
            val lgTheme = LocalLiquidGlass.current
            val prismAccent = if (lgTheme.isActive) lgTheme.resolvedAccent else Color(0xFF7CE8FF)
            val prismSecondary = if (lgTheme.isActive) lgTheme.resolvedSecondary else Color(0xFFC8A2FF)

            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val tx = if (enableTiltReflections) (glassState?.tiltX ?: 0f).coerceIn(-1f, 1f) else 0f
                val ty = if (enableTiltReflections) (glassState?.tiltY ?: 0f).coerceIn(-1f, 1f) else 0f
                val phase = (glassState?.shimmerPhase ?: 0f)
                val phaseRad = phase * 2f * PI.toFloat()
                val ambientDriftX = if (lightweightNavAnim) 0f else sin(phaseRad) * 0.24f

                val combinedAngleX = (tx * 0.92f + moveDir * 0.48f + ambientDriftX).coerceIn(-1f, 1f)
                val combinedAngleY = (ty * 0.85f).coerceIn(-1f, 1f)

                val rawLx = combinedAngleX * 1.25f
                val rawLy = combinedAngleY * 0.85f - 0.64f
                val lNorm = kotlin.math.sqrt((rawLx * rawLx + rawLy * rawLy).toDouble()).toFloat().coerceAtLeast(0.001f)
                val lDirX = rawLx / lNorm
                val lDirY = rawLy / lNorm

                // ------------------------------------------------------------------
                // A. OUTER FLOATING DOCK: Flush 3-Band Thick-Glass Curved Bevel
                // ------------------------------------------------------------------
                val dockCornerPx = (h / 2f) * cornerRoundness
                val dockCorner = CornerRadius(dockCornerPx, dockCornerPx)
                val outerStrokeW = (0.95f * bevelThick).coerceIn(0.65f, 1.85f).dp.toPx()
                val dockInset = outerStrokeW * 0.52f
                val dockTopLeft = Offset(dockInset, dockInset)
                val dockStrokeSize = Size((w - dockInset * 2f).coerceAtLeast(1f), (h - dockInset * 2f).coerceAtLeast(1f))

                // A1. Smooth Full-Height Environmental Specular Gradient (seamless — never cuts horizontally across icons!)
                if (!hasAgslBackdrop && !lightweightNavAnim && reflIntensity > 0.02f) {
                    val sheenCenterX = (w * (0.5f + combinedAngleX * 0.36f)).coerceIn(w * 0.14f, w * 0.86f)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = (0.14f * reflIntensity).coerceAtMost(0.24f)),
                            0.55f to prismAccent.copy(alpha = (0.045f * reflIntensity).coerceAtMost(0.10f)),
                            1f to Color.Transparent,
                            center = Offset(sheenCenterX, -h * 0.18f),
                            radius = (w * 0.42f).coerceAtLeast(110.dp.toPx())
                        ),
                        size = size,
                        cornerRadius = dockCorner
                    )
                }

                // A2. Outer High-Index Fresnel Rim (subtle when AGSL already renders pixel-accurate bevel)
                val dockBaseAlpha = (if (hasAgslBackdrop) 0.24f else 0.50f) * rimBrightness
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = (dockBaseAlpha * 1.18f).coerceAtMost(0.84f)),
                            prismAccent.copy(alpha = (dockBaseAlpha * (0.16f + 0.24f * chromaDisp)).coerceAtMost(0.36f)),
                            Color.White.copy(alpha = (dockBaseAlpha * 0.14f).coerceAtMost(0.20f)),
                            prismSecondary.copy(alpha = (dockBaseAlpha * (0.18f + 0.30f * chromaDisp)).coerceAtMost(0.42f))
                        ),
                        start = Offset(w * (0.5f + lDirX * 0.50f), h * (0.5f + lDirY * 0.58f)),
                        end = Offset(w * (0.5f - lDirX * 0.50f), h * (0.5f - lDirY * 0.58f))
                    ),
                    topLeft = dockTopLeft,
                    size = dockStrokeSize,
                    cornerRadius = dockCorner,
                    style = Stroke(width = outerStrokeW)
                )

                // A3. Recessed Inner Glass-Wall Thickness Rim (3-band glass depth signature)
                val innerInset = (2.4f * bevelThick).coerceIn(1.5f, 4.2f).dp.toPx()
                if (w > innerInset * 4f && h > innerInset * 4f) {
                    val innerSize = Size((w - innerInset * 2f).coerceAtLeast(1f), (h - innerInset * 2f).coerceAtLeast(1f))
                    val innerCorner = CornerRadius((dockCornerPx - innerInset).coerceAtLeast(1f), (dockCornerPx - innerInset).coerceAtLeast(1f))
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = (0.16f * rimBrightness).coerceAtMost(0.28f)),
                            0.42f to Color.Transparent,
                            1f to prismAccent.copy(alpha = (0.11f * rimBrightness * (0.4f + 0.6f * chromaDisp)).coerceAtMost(0.22f)),
                            startY = innerInset,
                            endY = h - innerInset
                        ),
                        topLeft = Offset(innerInset, innerInset),
                        size = innerSize,
                        cornerRadius = innerCorner,
                        style = Stroke(width = 0.6.dp.toPx())
                    )
                }

                // A4. Pure Tangential Curved Specular Ribbon hugging strictly along the outer rounded glass edge
                if (!lightweightNavAnim && rimBrightness > 0.05f) {
                    val dockHotX = (w * 0.5f + lDirX * (w * 0.42f)).coerceIn(dockCornerPx, (w - dockCornerPx).coerceAtLeast(dockCornerPx))
                    val dockHotY = if (lDirY <= 0f) dockInset else (h - dockInset)
                    val dockHotRadius = (w * 0.25f).coerceIn(62.dp.toPx(), 145.dp.toPx())
                    // Wide silky specular ribbon along the rim
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = (0.86f * rimBrightness).coerceAtMost(0.98f)),
                            0.24f to Color(0xFFEAF9FF).copy(alpha = (0.40f * rimBrightness).coerceAtMost(0.62f)),
                            0.62f to prismAccent.copy(alpha = (0.12f * rimBrightness * (0.35f + 0.65f * chromaDisp)).coerceAtMost(0.26f)),
                            1f to Color.Transparent,
                            center = Offset(dockHotX, dockHotY),
                            radius = dockHotRadius
                        ),
                        topLeft = dockTopLeft,
                        size = dockStrokeSize,
                        cornerRadius = dockCorner,
                        style = Stroke(width = (1.35f * bevelThick).coerceIn(0.95f, 2.3f).dp.toPx())
                    )
                    // Tight razor-hot tangential edge glint right INSIDE the rim (never sticks out of the dock!)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = (0.96f * rimBrightness).coerceAtMost(1f)),
                            0.45f to Color.White.copy(alpha = (0.32f * rimBrightness).coerceAtMost(0.55f)),
                            1f to Color.Transparent,
                            center = Offset(dockHotX, dockHotY),
                            radius = (26.dp.toPx() * bevelThick).coerceIn(16.dp.toPx(), 42.dp.toPx())
                        ),
                        topLeft = dockTopLeft,
                        size = dockStrokeSize,
                        cornerRadius = dockCorner,
                        style = Stroke(width = (1.65f * bevelThick).coerceIn(1.1f, 2.6f).dp.toPx())
                    )

                    // Opposite soft chromatic caustic reflection on lower bevel
                    val dockOppX = (w - dockHotX).coerceIn(dockCornerPx, (w - dockCornerPx).coerceAtLeast(dockCornerPx))
                    val dockOppY = h - dockHotY
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to prismSecondary.copy(alpha = (0.36f * rimBrightness * (0.4f + 0.6f * chromaDisp)).coerceAtMost(0.58f)),
                            0.48f to prismAccent.copy(alpha = (0.14f * rimBrightness * (0.4f + 0.6f * chromaDisp)).coerceAtMost(0.26f)),
                            1f to Color.Transparent,
                            center = Offset(dockOppX, dockOppY),
                            radius = (w * 0.22f).coerceIn(50.dp.toPx(), 120.dp.toPx())
                        ),
                        topLeft = dockTopLeft,
                        size = dockStrokeSize,
                        cornerRadius = dockCorner,
                        style = Stroke(width = (1.15f * bevelThick).coerceIn(0.8f, 2.0f).dp.toPx())
                    )
                }

                // ------------------------------------------------------------------
                // B. ACTIVE LIQUID GLASS DROPLET: Seamless Convex Edge & Caustic Arc
                // ------------------------------------------------------------------
                if (visAlpha > 0.01f) {
                    val slotW = w / count.toFloat()
                    val baseW = (slotW - 8.dp.toPx()).coerceIn(62.dp.toPx(), 110.dp.toPx())
                    val baseH = (h - 8.dp.toPx()).coerceAtLeast(38.dp.toPx())
                    val pillW = (baseW * (1f + 0.12f * lift) * stretchX).coerceAtMost(w - 4.dp.toPx())
                    val pillH = (baseH * (1f + 0.09f * lift) * squashY).coerceAtMost(h - 2.dp.toPx())
                    val cx = liveCenterX.coerceIn(pillW / 2f + 2.dp.toPx(), (w - pillW / 2f - 2.dp.toPx()).coerceAtLeast(pillW / 2f))
                    val cy = h / 2f
                    val topLeft = Offset(cx - pillW / 2f, cy - pillH / 2f)
                    val pillSize = Size(pillW, pillH)
                    val pillCornerPx = (pillH / 2f) * cornerRoundness
                    val corner = CornerRadius(pillCornerPx, pillCornerPx)

                    // B1. Seamless Full-Height Soft Upper Dome Reflection (ONLY when AGSL isn't active; zero horizontal seam!)
                    if (!hasAgslBackdrop && reflIntensity > 0.02f) {
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                0f to Color.White.copy(alpha = (0.20f + 0.10f * lift) * reflIntensity * visAlpha),
                                0.42f to Color.White.copy(alpha = (0.04f + 0.03f * lift) * reflIntensity * visAlpha),
                                1f to Color.Transparent,
                                startY = topLeft.y,
                                endY = topLeft.y + pillH
                            ),
                            topLeft = topLeft,
                            size = pillSize,
                            cornerRadius = corner
                        )
                    }

                    // B2. Delicate 360° Prismatic Crystal Rim around the curved droplet
                    val rimBaseScale = (if (hasAgslBackdrop) 0.56f else 0.92f) * rimBrightness
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = ((0.64f + 0.28f * lift) * rimBaseScale).coerceAtMost(0.96f) * visAlpha),
                                prismAccent.copy(alpha = ((0.20f + 0.18f * lift) * rimBaseScale * (0.4f + 0.6f * chromaDisp)).coerceAtMost(0.55f) * visAlpha),
                                Color.White.copy(alpha = ((0.08f + 0.08f * lift) * rimBaseScale).coerceAtMost(0.22f) * visAlpha),
                                prismSecondary.copy(alpha = ((0.30f + 0.24f * lift) * rimBaseScale * (0.4f + 0.6f * chromaDisp)).coerceAtMost(0.64f) * visAlpha)
                            ),
                            start = Offset(cx + lDirX * pillW * 0.52f, cy + lDirY * pillH * 0.55f),
                            end = Offset(cx - lDirX * pillW * 0.52f, cy - lDirY * pillH * 0.55f)
                        ),
                        topLeft = topLeft,
                        size = pillSize,
                        cornerRadius = corner,
                        style = Stroke(width = ((1.05f + 0.35f * lift) * bevelThick).coerceIn(0.8f, 2.2f).dp.toPx())
                    )

                    // B3. Inner Droplet Bevel Wall (subtle thick-lens depth ring)
                    val pInner = (2.2f * bevelThick).coerceIn(1.4f, 3.6f).dp.toPx()
                    if (pillW > pInner * 4f && pillH > pInner * 4f) {
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                0f to Color.White.copy(alpha = (0.18f + 0.10f * lift) * rimBrightness * visAlpha),
                                0.48f to Color.Transparent,
                                1f to prismAccent.copy(alpha = (0.16f + 0.12f * lift) * rimBrightness * (0.4f + 0.6f * chromaDisp) * visAlpha),
                                startY = topLeft.y + pInner,
                                endY = topLeft.y + pillH - pInner
                            ),
                            topLeft = Offset(topLeft.x + pInner, topLeft.y + pInner),
                            size = Size(pillW - pInner * 2f, pillH - pInner * 2f),
                            cornerRadius = CornerRadius((pillCornerPx - pInner).coerceAtLeast(1f), (pillCornerPx - pInner).coerceAtLeast(1f)),
                            style = Stroke(width = 0.6.dp.toPx())
                        )
                    }

                    if (!lightweightNavAnim && rimBrightness > 0.05f) {
                        // B4. Primary Razor-Sharp Curved Specular Ribbon hugging strictly along the droplet's top bevel
                        val hotOffsetX = (lDirX * (pillW * 0.34f)).coerceIn(-pillW * 0.36f, pillW * 0.36f)
                        val hotX = cx + hotOffsetX
                        val hotY = if (lDirY <= 0f) (topLeft.y + 0.5.dp.toPx()) else (topLeft.y + pillH - 0.5.dp.toPx())
                        val primaryRadius = (pillW * 0.48f).coerceAtLeast(26.dp.toPx())
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                0f to Color.White.copy(alpha = ((0.90f + 0.10f * lift) * rimBrightness).coerceAtMost(1.0f) * visAlpha),
                                0.28f to Color(0xFFEAF9FF).copy(alpha = ((0.44f + 0.24f * lift) * rimBrightness).coerceAtMost(0.76f) * visAlpha),
                                0.68f to prismAccent.copy(alpha = ((0.14f + 0.14f * lift) * rimBrightness * (0.35f + 0.65f * chromaDisp)).coerceAtMost(0.36f) * visAlpha),
                                1f to Color.Transparent,
                                center = Offset(hotX, hotY),
                                radius = primaryRadius
                            ),
                            topLeft = topLeft,
                            size = pillSize,
                            cornerRadius = corner,
                            style = Stroke(width = ((1.45f + 0.50f * lift) * bevelThick).coerceIn(1.0f, 2.6f).dp.toPx())
                        )

                        // Tight white-hot curved rim crest right along the droplet edge (liquid mercury look, no cross spikes!)
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                0f to Color.White.copy(alpha = ((0.98f * rimBrightness).coerceAtMost(1.0f)) * visAlpha),
                                0.50f to Color.White.copy(alpha = ((0.36f + 0.22f * lift) * rimBrightness).coerceAtMost(0.68f) * visAlpha),
                                1f to Color.Transparent,
                                center = Offset(hotX, hotY),
                                radius = (18.dp.toPx() + 8.dp.toPx() * lift)
                            ),
                            topLeft = topLeft,
                            size = pillSize,
                            cornerRadius = corner,
                            style = Stroke(width = ((1.75f + 0.55f * lift) * bevelThick).coerceIn(1.15f, 2.9f).dp.toPx())
                        )

                        // B5. Opposite Chromatic Caustic Bounce Reflection on Lower Curved Bevel
                        val oppX = cx - hotOffsetX
                        val oppY = topLeft.y + pillH - 0.5.dp.toPx()
                        val oppRadius = (pillW * 0.44f).coerceAtLeast(22.dp.toPx())
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                0f to prismSecondary.copy(alpha = ((0.48f + 0.28f * lift) * rimBrightness * (0.4f + 0.6f * chromaDisp)).coerceAtMost(0.84f) * visAlpha),
                                0.44f to prismAccent.copy(alpha = ((0.20f + 0.16f * lift) * rimBrightness * (0.4f + 0.6f * chromaDisp)).coerceAtMost(0.44f) * visAlpha),
                                1f to Color.Transparent,
                                center = Offset(oppX, oppY),
                                radius = oppRadius
                            ),
                            topLeft = topLeft,
                            size = pillSize,
                            cornerRadius = corner,
                            style = Stroke(width = ((1.25f + 0.42f * lift) * bevelThick).coerceIn(0.9f, 2.3f).dp.toPx())
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NavItemBox(
    label: String,
    isUnderLens: Boolean,
    lensProximity: Float,
    lensLift: Float,
    signedLensOffset: Float,
    moveDir: Float,
    lensMagScale: Float = 0.85f,
    isCreateAction: Boolean,
    lightweight: Boolean,
    navBarRootX: Float,
    onCenterXMeasured: (Float) -> Unit,
    onClick: () -> Unit,
    icon: @Composable (Boolean, Color) -> Unit
) {
    val targetTint = when {
        isUnderLens && isCreateAction && lensLift > 0.15f -> lgAccent()
        isUnderLens -> SpotifyWhite
        lensProximity > 0.35f -> androidx.compose.ui.graphics.lerp(SpotifySubtle, SpotifyWhite, lensProximity)
        else -> SpotifySubtle
    }
    val tint by animateColorAsState(
        targetValue = targetTint,
        animationSpec = tween(durationMillis = if (lightweight) 90 else 150),
        label = "liquid_nav_tint"
    )

    // Non-linear convex glass bulge warp + radial lens deflection
    val clampedLift = lensLift.coerceIn(0f, 1.25f)
    val bulgeFactor = (lensProximity * lensProximity * (3f - 2f * lensProximity)).coerceIn(0f, 1f)
    val magMult = lensMagScale.coerceIn(0f, 1.50f)
    val targetScaleX = if (lightweight) {
        if (isUnderLens) 1.04f else 1f
    } else {
        1f + (0.05f + 0.18f * clampedLift) * bulgeFactor * magMult
    }
    val targetScaleY = if (lightweight) {
        if (isUnderLens) 1.04f else 1f
    } else {
        1f + (0.035f + 0.13f * clampedLift) * bulgeFactor * magMult - (0.03f * abs(moveDir) * bulgeFactor)
    }
    val targetRefractX = if (lightweight) 0f else {
        (-signedLensOffset * 4.2f * bulgeFactor + moveDir * 2.4f * bulgeFactor)
    }
    val targetWarpTilt = if (lightweight) 0f else {
        (-signedLensOffset * 6.0f * bulgeFactor + moveDir * 4.2f * bulgeFactor)
    }

    val scaleXOpt by animateFloatAsState(
        targetValue = targetScaleX,
        animationSpec = spring(dampingRatio = 0.70f, stiffness = 540f),
        label = "liquid_warp_sx"
    )
    val scaleYOpt by animateFloatAsState(
        targetValue = targetScaleY,
        animationSpec = spring(dampingRatio = 0.70f, stiffness = 540f),
        label = "liquid_warp_sy"
    )
    val refractXDp by animateFloatAsState(
        targetValue = targetRefractX,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = 560f),
        label = "liquid_refract_x"
    )
    val warpTiltDeg by animateFloatAsState(
        targetValue = targetWarpTilt,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
        label = "liquid_warp_tilt"
    )

    Column(
        modifier = Modifier
            .onGloballyPositioned { coords ->
                val relCenter = (coords.positionInRoot().x - navBarRootX) + (coords.size.width / 2f)
                onCenterXMeasured(relCenter)
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .graphicsLayer {
                    scaleX = scaleXOpt
                    scaleY = scaleYOpt
                    translationX = refractXDp.dp.toPx()
                    rotationZ = warpTiltDeg
                },
            contentAlignment = Alignment.Center
        ) {
            icon(isUnderLens, tint)
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 10.5.sp,
            fontWeight = if (isUnderLens) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.graphicsLayer {
                if (!lightweight && lensProximity > 0.02f) {
                    val lblSc = 1f + (0.025f + 0.06f * lensLift.coerceIn(0f, 1f)) * lensProximity
                    scaleX = lblSc
                    scaleY = lblSc
                }
            }
        )
    }
}

@Composable
private fun ClassicNavItemBox(
    label: String,
    selected: Boolean,
    animStyle: BottomNavAnimStyle,
    lightweight: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Boolean, Color) -> Unit
) {
    val tint by animateColorAsState(
        targetValue = if (selected) SpotifyWhite else SpotifySubtle,
        animationSpec = tween(durationMillis = if (lightweight) 90 else 180),
        label = "classic_nav_tint"
    )
    val density = LocalDensity.current
    var clickBurst by remember { mutableIntStateOf(0) }
    val scaleXAnim = remember { Animatable(1f) }
    val scaleYAnim = remember { Animatable(1f) }
    val offsetYAnim = remember { Animatable(0f) }
    val rotationAnim = remember { Animatable(0f) }
    val glowAlphaAnim = remember { Animatable(0f) }

    LaunchedEffect(clickBurst) {
        if (clickBurst == 0) return@LaunchedEffect
        val liftPx = with(density) { 4.5.dp.toPx() }
        launch {
            glowAlphaAnim.snapTo(if (lightweight) 0.14f else 0.22f)
            glowAlphaAnim.animateTo(0f, animationSpec = tween(durationMillis = if (lightweight) 160 else 280))
        }
        when (animStyle) {
            BottomNavAnimStyle.HOME_BOUNCE -> {
                if (lightweight) {
                    scaleXAnim.snapTo(1.14f)
                    scaleYAnim.snapTo(1.14f)
                    launch { scaleXAnim.animateTo(1f, tween(150)) }
                    scaleYAnim.animateTo(1f, tween(150))
                } else {
                    launch { scaleXAnim.animateTo(1.12f, tween(55)) }
                    launch { scaleYAnim.animateTo(0.86f, tween(55)) }
                    offsetYAnim.animateTo(liftPx * 0.3f, tween(55))
                    launch { scaleXAnim.animateTo(1.16f, tween(95)) }
                    launch { scaleYAnim.animateTo(1.16f, tween(95)) }
                    offsetYAnim.animateTo(-liftPx, tween(95))
                    launch { scaleXAnim.animateTo(1f, spring(dampingRatio = 0.46f, stiffness = 520f)) }
                    launch { scaleYAnim.animateTo(1f, spring(dampingRatio = 0.46f, stiffness = 520f)) }
                    offsetYAnim.animateTo(0f, spring(dampingRatio = 0.50f, stiffness = 480f))
                }
            }
            BottomNavAnimStyle.SEARCH_TILT -> {
                if (lightweight) {
                    scaleXAnim.snapTo(1.14f)
                    scaleYAnim.snapTo(1.14f)
                    rotationAnim.snapTo(-14f)
                    launch { scaleXAnim.animateTo(1f, tween(160)) }
                    launch { scaleYAnim.animateTo(1f, tween(160)) }
                    rotationAnim.animateTo(0f, tween(160))
                } else {
                    launch { scaleXAnim.animateTo(1.20f, tween(85)) }
                    launch { scaleYAnim.animateTo(1.20f, tween(85)) }
                    rotationAnim.animateTo(-18f, tween(85))
                    rotationAnim.animateTo(10f, tween(95))
                    launch { scaleXAnim.animateTo(1f, spring(dampingRatio = 0.50f, stiffness = 500f)) }
                    launch { scaleYAnim.animateTo(1f, spring(dampingRatio = 0.50f, stiffness = 500f)) }
                    rotationAnim.animateTo(0f, spring(dampingRatio = 0.48f, stiffness = 460f))
                }
            }
            BottomNavAnimStyle.LIBRARY_SWAY -> {
                if (lightweight) {
                    scaleXAnim.snapTo(1.14f)
                    scaleYAnim.snapTo(1.10f)
                    rotationAnim.snapTo(10f)
                    launch { scaleXAnim.animateTo(1f, tween(160)) }
                    launch { scaleYAnim.animateTo(1f, tween(160)) }
                    rotationAnim.animateTo(0f, tween(160))
                } else {
                    launch { scaleXAnim.animateTo(1.18f, tween(85)) }
                    launch { scaleYAnim.animateTo(1.10f, tween(85)) }
                    launch { offsetYAnim.animateTo(-liftPx * 0.78f, tween(85)) }
                    rotationAnim.animateTo(11f, tween(85))
                    rotationAnim.animateTo(-5f, tween(90))
                    launch { scaleXAnim.animateTo(1f, spring(dampingRatio = 0.48f, stiffness = 500f)) }
                    launch { scaleYAnim.animateTo(1f, spring(dampingRatio = 0.48f, stiffness = 500f)) }
                    launch { offsetYAnim.animateTo(0f, spring(dampingRatio = 0.52f, stiffness = 480f)) }
                    rotationAnim.animateTo(0f, spring(dampingRatio = 0.46f, stiffness = 460f))
                }
            }
            BottomNavAnimStyle.CREATE_SPIN -> {
                rotationAnim.snapTo(0f)
                if (lightweight) {
                    scaleXAnim.snapTo(1.18f)
                    scaleYAnim.snapTo(1.18f)
                    launch { scaleXAnim.animateTo(1f, tween(170)) }
                    launch { scaleYAnim.animateTo(1f, tween(170)) }
                    rotationAnim.animateTo(90f, tween(180))
                    rotationAnim.snapTo(0f)
                } else {
                    launch { scaleXAnim.animateTo(1.24f, tween(90)) }
                    launch { scaleYAnim.animateTo(1.24f, tween(90)) }
                    launch {
                        rotationAnim.animateTo(90f, spring(dampingRatio = 0.62f, stiffness = 420f))
                        rotationAnim.snapTo(0f)
                    }
                    delay(85L)
                    launch { scaleXAnim.animateTo(1f, spring(dampingRatio = 0.46f, stiffness = 520f)) }
                    scaleYAnim.animateTo(1f, spring(dampingRatio = 0.46f, stiffness = 520f))
                }
            }
        }
    }

    val glowColor = if (animStyle == BottomNavAnimStyle.CREATE_SPIN) SpotifyGreen else SpotifyWhite
    Column(
        modifier = Modifier
            .spotifyPressClickable(pressedScale = 0.90f) {
                clickBurst++
                onClick()
            }
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier.size(28.dp),
            contentAlignment = Alignment.Center
        ) {
            if (glowAlphaAnim.value > 0.005f) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .graphicsLayer {
                            alpha = glowAlphaAnim.value
                            val gSc = 0.85f + (1f - glowAlphaAnim.value / 0.22f).coerceIn(0f, 1f) * 0.45f
                            scaleX = gSc
                            scaleY = gSc
                        }
                        .clip(CircleShape)
                        .background(glowColor)
                )
            }
            Box(
                modifier = Modifier.graphicsLayer {
                    scaleX = scaleXAnim.value
                    scaleY = scaleYAnim.value
                    translationY = offsetYAnim.value
                    rotationZ = rotationAnim.value
                }
            ) {
                icon(selected, tint)
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
