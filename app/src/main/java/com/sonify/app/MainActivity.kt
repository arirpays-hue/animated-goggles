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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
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
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
    private val showLaunchSplashState = mutableStateOf(true)
    private val appInForegroundState = mutableStateOf(true)
    private var activeVm: AppViewModel? = null
    private var startupPermsRequested = false
    private var composeMounted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val launchStartMs = System.currentTimeMillis()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashView -> splashView.remove() }
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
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

        // Regular weekday logo displays at 0ms from themes.xml (@drawable/ic_splash_logo);
        // on Jewish holidays we smoothly crossfade from the regular logo into the surprise holiday logo!
        val launchHoliday = JewishHolidayCalendarEngine.resolveActiveHolidayNow(this)
        val isHolidayLaunch = launchHoliday.holiday != JewishHolidayType.REGULAR
        if (showLaunchSplashState.value) {
            val baseInfo = if (isHolidayLaunch) ActiveHolidayInfo(holiday = JewishHolidayType.REGULAR) else launchHoliday
            window.setBackgroundDrawable(SonifyInstantSplashDrawable(this, baseInfo, logoSizeDp = 152f))
        } else {
            window.setBackgroundDrawable(ColorDrawable(AndroidColor.parseColor("#121212")))
        }
        val rootContainer = FrameLayout(this).apply {
            setBackgroundColor(AndroidColor.parseColor("#121212"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        var nativeSplashView: SonifyNativeSplashView? = null

        fun dismissNativeSplashSmoothly() {
            val sv = nativeSplashView ?: return
            nativeSplashView = null
            showLaunchSplashState.value = false
            sv.animate()
                .alpha(0f)
                .scaleX(1.05f)
                .scaleY(1.05f)
                .setDuration(240L)
                .withEndAction {
                    rootContainer.removeView(sv)
                    window.setBackgroundDrawable(ColorDrawable(AndroidColor.parseColor("#121212")))
                }
                .start()
        }

        fun mountComposeAppBehindSplash() {
            if (composeMounted || isFinishing || isDestroyed) return
            composeMounted = true

            val composeView = ComposeView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setContent {
                    val vm: AppViewModel = viewModel()
                    activeVm = vm
                    val state by vm.uiState.collectAsState()
                    val incomingLink by pendingDeepLinkState
                    val incomingNavIntent by pendingNavIntentState
                    val incomingVoiceQuery by pendingVoiceSearchState

                    LaunchedEffect(incomingVoiceQuery) {
                        val vq = incomingVoiceQuery ?: return@LaunchedEffect
                        pendingVoiceSearchState.value = null
                        vm.handlePlayFromSearchQuery(vq)
                    }

                    LaunchedEffect(Unit) {
                        if (showLaunchSplashState.value) {
                            // Wait until Home screen has composed its first frame underneath the native splash
                            withFrameNanos { }
                            val minSplashMs = if (isHolidayLaunch) 1050L else 240L
                            val remainingMs = (minSplashMs - (System.currentTimeMillis() - launchStartMs)).coerceAtLeast(0L)
                            if (remainingMs > 0L) delay(remainingMs)
                            dismissNativeSplashSmoothly()
                        }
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
                    SonifyRootApp(state = state, vm = vm, showLaunchSplash = false, appInForeground = appInForeground)
                }
            }
            // Insert ComposeView at index 0 (strictly BEHIND nativeSplashView) for zero flicker!
            rootContainer.addView(composeView, 0)
        }

        if (showLaunchSplashState.value) {
            val sv = SonifyNativeSplashView(
                context = this,
                info = launchHoliday,
                logoSizeDp = 152f,
                onFirstFramePainted = {
                    rootContainer.postOnAnimation {
                        rootContainer.postDelayed({ mountComposeAppBehindSplash() }, 32L)
                    }
                }
            ).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                if (isHolidayLaunch) {
                    alpha = 0f
                }
            }
            nativeSplashView = sv
            rootContainer.addView(sv)
            setContentView(rootContainer)
            if (isHolidayLaunch) {
                sv.animate()
                    .alpha(1f)
                    .setDuration(320L)
                    .start()
            }
            rootContainer.postDelayed({ mountComposeAppBehindSplash() }, 280L)
        } else {
            setContentView(rootContainer)
            mountComposeAppBehindSplash()
        }
    }

    override fun onResume() {
        super.onResume()
        appInForegroundState.value = true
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
        }
        super.onStop()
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
    appInForeground: Boolean = true
) {
    val str = state.strings
    val isEn = str.isEn
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusMessage) {
        val msg = state.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        vm.clearStatus()
    }

    BackHandler(
        enabled = state.samplesFeed != null ||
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
    }
    val miniAnimStatus = remember(usabilityPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode) {
        SonifyMiniPlayerAnimGuard.evaluate(rootContext, usabilityPrefs, turboPolicy.isLowEndActive, smartUx.performanceMode)
    }
    val miniMorphEnabled = miniAnimStatus.effectiveEnabled
    var lastBackPressMs by remember { mutableLongStateOf(0L) }
    val atRootHome = state.samplesFeed == null &&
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
            vm.notifyStatus(str.t("לחץ שוב על 'חזור' כדי לצאת מ-Sonify", "Press Back again to exit Sonify"))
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

                // Hardware Tilt / Gravity Sensor:
                // - Standard devices: active ONLY for the Liquid Glass bottom nav bar when visible.
                // - Supported high-performance processors: also drives all Liquid Glass elements across the screen!
                val bottomBarTiltLive = isLiquidGlassNav && showBottomChrome && lgDesignPrefs.tiltReactivityEnabled
                val tiltSensorNeeded = appInForeground &&
                    !lightweightNav &&
                    (bottomBarTiltLive || allElementsTiltLive)
                LiquidGlassTiltSensorEffect(
                    enabled = tiltSensorNeeded,
                    glassState = liquidGlassState,
                    runtimeState = if (allElementsTiltLive) lgRuntimeState else null
                )

                // Zero-recomposition gentle optical shimmer phase for live glass reflections & rim sparkles
                val dockShimmerLive = appInForeground && isLiquidGlassNav && showBottomChrome && !lightweightNav
                LaunchedEffect(dockShimmerLive) {
                    if (!dockShimmerLive) {
                        liquidGlassState.shimmerPhase = 0f
                        return@LaunchedEffect
                    }
                    var startNs = 0L
                    while (true) {
                        withFrameNanos { frameNs ->
                            if (startNs == 0L) startNs = frameNs
                            val elapsedSec = (frameNs - startNs) / 1_000_000_000f
                            liquidGlassState.shimmerPhase = (elapsedSec / 7.2f) % 1f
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
                                        liquidGlassShader.setFloatUniform(
                                            "params",
                                            liquidGlassState.lensLift,
                                            liquidGlassState.tiltX,
                                            liquidGlassState.tiltY,
                                            dockAlpha
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "extra",
                                            liquidGlassState.moveDir,
                                            liquidGlassState.dockCornerPx,
                                            lgDesignPrefs.refractionIntensity,
                                            lgDesignPrefs.specularGlossIntensity
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "optical",
                                            lgDesignPrefs.opticalGlintIntensity,
                                            lgDesignPrefs.glassTransparency,
                                            liquidGlassState.shimmerPhase,
                                            if (isFullLiquidGlassMode) 1f else 0f
                                        )
                                        val dockAccent = lgRuntimeState.resolvedAccent
                                        liquidGlassShader.setFloatUniform(
                                            "accentRgb",
                                            dockAccent.red,
                                            dockAccent.green,
                                            dockAccent.blue,
                                            0.55f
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
                            glintIntensity = lgDesignPrefs.opticalGlintIntensity,
                            glossIntensity = lgDesignPrefs.specularGlossIntensity,
                            glassTransparency = lgDesignPrefs.glassTransparency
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

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 132.dp)
                )

                // Dynamic Holiday & Classic Launch Splash Overlay (surprise icons on Jewish holidays & Hanukkah 1..8 candles!)
                AnimatedVisibility(
                    visible = showLaunchSplash,
                    enter = fadeIn(animationSpec = tween(durationMillis = 1)),
                    exit = fadeOut(animationSpec = tween(durationMillis = 360))
                ) {
                    val splashContext = LocalContext.current
                    val activeHoliday = remember(splashContext) {
                        JewishHolidayCalendarEngine.resolveActiveHolidayNow(splashContext)
                    }
                    val logoScale by animateFloatAsState(
                        targetValue = if (showLaunchSplash) 1f else 1.05f,
                        animationSpec = tween(durationMillis = 360),
                        label = "launch_logo_scale"
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(SpotifyBlack)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        SonifyDynamicBrandLogo(
                            size = 152.dp,
                            holidayOverride = activeHoliday,
                            animateFlames = true,
                            modifier = Modifier.graphicsLayer {
                                scaleX = logoScale
                                scaleY = logoScale
                            }
                        )
                    }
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
uniform float4 accentRgb;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
}

float2 calcNormal(float2 p, float2 b, float r) {
    float eps = 1.5;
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

float4 sampleSoft(float2 uv, float radius) {
    if (radius < 0.45) {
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

// Virtual studio skybox reflection so curved glass reflects a real horizon + overhead softbox
float3 sampleStudioEnv(float3 reflDir, float3 prismTint, float phaseRad) {
    float sky = smoothstep(-0.18, 0.78, -reflDir.y);
    float softbox = exp(-pow((reflDir.y + 0.62) * 3.4, 2.0)) * (0.65 + 0.35 * cos(reflDir.x * 2.6 - phaseRad));
    float sideFill = exp(-pow((reflDir.x - 0.55) * 2.8, 2.0)) * smoothstep(-0.3, 0.5, -reflDir.y);
    float3 col = mix(float3(0.04, 0.06, 0.10), float3(0.76, 0.88, 1.0), sky * 0.45);
    col += float3(1.0, 1.0, 1.0) * (softbox * 0.62);
    col += prismTint * (sideFill * 0.34);
    return col;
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
    float lensR = min(lensHalf.x, lensHalf.y);
    float2 pLens = fragCoord - lensCenter;
    float dLens = hasLens ? sdRoundBox(pLens, lensHalf, lensR) : 1000.0;

    if (dDock > 16.0 && dLens > 6.0) {
        return content.eval(fragCoord);
    }

    float4 orig = float4(content.eval(fragCoord));
    float lift = params.x;
    float tiltX = params.y;
    float tiltY = params.z;
    float moveDir = extra.x;
    float refrScale = clamp(extra.z, 0.25, 1.45);
    float glossScale = clamp(extra.w, 0.20, 1.45);
    float glintScale = clamp(optical.x, 0.10, 1.50);
    float transparency = clamp(optical.y, 0.25, 1.00);
    float phaseRad = optical.z * 6.2831853;
    float3 themeAccent = clamp(accentRgb.rgb, float3(0.0), float3(1.0));

    // Gently breathing ambient light + physical gravity tilt + swipe momentum
    float driftX = sin(phaseRad) * 0.24;
    float driftY = cos(phaseRad * 0.5) * 0.10;
    float3 L = normalize(float3(tiltX * 1.65 + moveDir * 0.55 + driftX, tiltY * 1.45 - 0.62 + driftY, 0.86));
    float3 V = float3(0.0, 0.0, 1.0);
    float3 H = normalize(L + V);
    float3 Lopp = normalize(float3(-L.x * 0.92, -L.y * 0.85, 0.72));
    float3 Hopp = normalize(Lopp + V);

    float4 outCol = orig;

    // 0. Floating Glass Elevation Contact Shadow + Subtle Transmitted Caustic Glow Below Dock
    if (dDock > 0.0 && dDock < 16.0) {
        float shadowDist = sdRoundBox(pDock - float2(tiltX * 3.5, 4.5), dockHalf * float2(0.985, 0.96), dockR);
        float shadowAmt = exp(-max(shadowDist, 0.0) * 0.24) * 0.44 * dockAlpha;
        float lowerBias = smoothstep(-dockHalf.y * 0.35, dockHalf.y * 0.85, pDock.y);
        float3 shadowed = outCol.rgb * (1.0 - shadowAmt * (0.45 + 0.55 * lowerBias));
        // Subtle transmitted light caustic right beneath the lower glass lip
        float causticLeak = exp(-max(dDock, 0.0) * 0.42) * lowerBias * 0.08 * glossScale * dockAlpha;
        shadowed += mix(float3(0.75, 0.92, 1.0), themeAccent, 0.42) * causticLeak;
        outCol = float4(clamp(shadowed, 0.0, 1.0), orig.a);
    }

    float dockMask = 1.0 - smoothstep(-1.1, 1.1, dDock);
    float lensMask = hasLens ? (1.0 - smoothstep(-1.1, 1.1, dLens)) : 0.0;

    if (dockMask > 0.001) {
        // 1. Curved Floating Sapphire-Glass Dock: Real Edge Refraction, Fresnel & Studio Reflections
        float bevelW = min(dockHalf.y * 0.64, 30.0);
        float edgeDepth = clamp((-dDock) / max(bevelW, 1.0), 0.0, 1.0);
        float edgeCurve = pow(max(1.0 - edgeDepth, 0.0001), 2.05);
        float2 nDock = calcNormal(pDock, dockHalf, dockR);

        float2 dockUV = fragCoord
            - nDock * (edgeCurve * 30.0 * refrScale)
            - (pDock * 0.038 * refrScale * (1.0 - edgeCurve));
        float dispDock = edgeCurve * (3.6 + 2.6 * abs(tiltX) + 1.4 * abs(moveDir)) * refrScale;

        float blurDock = mix(4.6, 2.8, transparency);
        float4 baseDock = sampleSoft(dockUV, blurDock);
        float rDock = sampleSoft(dockUV + nDock * dispDock, blurDock * 0.72).r;
        float bDock = sampleSoft(dockUV - nDock * dispDock, blurDock * 0.72).b;
        float3 glassRGB = float3(rDock, baseDock.g, bDock);

        // Optical vibrancy & crystal clarity (controlled cleanly by transparency pref)
        float luma = dot(glassRGB, float3(0.299, 0.587, 0.114));
        glassRGB = mix(float3(luma), glassRGB, 1.34);
        float3 glassTint = mix(float3(0.055, 0.075, 0.115), themeAccent * 0.16, 0.24);
        float tintMix = clamp(0.18 + (1.0 - transparency) * 0.34, 0.15, 0.45);
        glassRGB = mix(glassRGB, glassTint, tintMix);

        // True curved 3D glass normal (gentle dome across center + steep bevel at perimeter)
        float2 dockDomeTilt = (pDock / max(dockHalf, float2(1.0, 1.0))) * float2(0.10, 0.24);
        float2 dXy = nDock * (edgeCurve * 0.94) + dockDomeTilt * (1.0 - edgeCurve);
        float dZ = sqrt(max(0.06, 1.0 - clamp(dot(dXy, dXy), 0.0, 0.94)));
        float3 n3Dock = normalize(float3(dXy, dZ));

        // Schlick Fresnel + Virtual Studio Reflection
        float fresnel = pow(max(1.0 - n3Dock.z, 0.0001), 3.1);
        float3 reflDock = normalize(2.0 * n3Dock.z * n3Dock - V);
        float3 prismA = mix(float3(0.68, 0.96, 1.0), themeAccent, 0.32);
        float3 prismB = float3(0.92, 0.80, 1.0);
        float3 studioEnv = sampleStudioEnv(reflDock, mix(prismA, prismB, clamp(0.5 + 0.5 * tiltX, 0.0, 1.0)), phaseRad);

        // Top curved meniscus reflection ribbon across the upper glass dome
        float normY = pDock.y / max(dockHalf.y, 1.0);
        float topSheen = smoothstep(0.12, -0.92, normY) * (1.0 - edgeCurve * 0.55);
        float sweepWave = exp(-pow(((pDock.x / max(dockHalf.x, 1.0)) - (tiltX * 0.72 + driftX * 1.4 + moveDir * 0.45)) * 2.1, 2.0));

        float ndh = max(dot(n3Dock, H), 0.0001);
        float ndhOpp = max(dot(n3Dock, Hopp), 0.0001);
        float outerRim = exp(-abs(dDock) * 0.52);
        float innerWall = exp(-abs(dDock + 4.8) * 0.85) * 0.42;

        float diamondGleam = pow(ndh, 48.0);
        float crispSpec = pow(ndh, 16.0);
        float softSheen = pow(ndh, 5.5);
        float oppBounce = pow(ndhOpp, 14.0);

        // Layer physically-grounded reflections onto crystal body
        glassRGB += studioEnv * ((0.14 + 0.42 * fresnel) * glossScale);
        glassRGB += float3(1.0, 1.0, 1.0) * (topSheen * (0.065 + 0.11 * sweepWave) * glossScale);
        glassRGB += float3(1.0, 1.0, 1.0) * (outerRim * (0.14 + 0.28 * crispSpec + 0.72 * diamondGleam * glintScale) * glossScale);
        glassRGB += prismA * (outerRim * 0.30 * softSheen * glossScale);
        glassRGB += prismB * ((outerRim * 0.32 + innerWall * 0.24) * oppBounce * glossScale);
        glassRGB += float3(0.88, 0.96, 1.0) * (innerWall * (0.12 + 0.22 * crispSpec) * glossScale);

        outCol = mix(outCol, float4(clamp(glassRGB, 0.0, 1.0), orig.a), dockMask * dockAlpha);
    }

    if (lensMask > 0.001) {
        // 2. Active Liquid Glass Droplet: High-Index Convex Crystal Lens + Wet Meniscus + Caustics
        float lBevelW = min(lensHalf.y * 0.82, 32.0);
        float lDepth = clamp((-dLens) / max(lBevelW, 1.0), 0.0, 1.0);
        float lCurve = pow(max(1.0 - lDepth, 0.0001), 1.65);
        float2 nLens = calcNormal(pLens, lensHalf, lensR);

        float magFactor = 0.20 + 0.18 * lift;
        float2 domeUV = lensCenter + pLens * (1.0 - magFactor * lDepth);
        float2 refractUV = domeUV - nLens * (lCurve * (28.0 + 28.0 * lift) * refrScale);

        float disp = (3.4 + 6.4 * lift + 2.8 * abs(tiltX)) * (0.30 + 0.70 * lCurve) * refrScale;
        float blurR = max(0.0, 1.35 - 1.25 * lift);
        float rCh = sampleSoft(refractUV + nLens * disp, blurR).r;
        float gCh = sampleSoft(refractUV, blurR).g;
        float bCh = sampleSoft(refractUV - nLens * disp, blurR).b;
        float3 lensRGB = float3(rCh, gCh, bCh);

        // Crystal-clear droplet interior (much less milky grey at rest!)
        float lumaL = dot(lensRGB, float3(0.299, 0.587, 0.114));
        lensRGB = mix(float3(lumaL), lensRGB, 1.44);
        float3 dropletTint = mix(float3(0.14, 0.19, 0.28), themeAccent * 0.34, 0.28);
        lensRGB = mix(lensRGB, dropletTint, max(0.05, 0.13 - 0.07 * lift));

        // 3D Spherical Meniscus Dome Normal
        float2 domeTilt = (pLens / max(lensHalf, float2(1.0, 1.0))) * float2(0.32, 0.42);
        float2 xyNorm = nLens * (lCurve * 0.94) + domeTilt * (1.0 - lCurve);
        float zNorm = sqrt(max(0.05, 1.0 - clamp(dot(xyNorm, xyNorm), 0.0, 0.95)));
        float3 n3Lens = normalize(float3(xyNorm, zNorm));

        float lFresnel = pow(max(1.0 - n3Lens.z, 0.0001), 2.8);
        float3 reflLens = normalize(2.0 * n3Lens.z * n3Lens - V);
        float3 iceHighlight = mix(float3(0.72, 0.97, 1.0), themeAccent, 0.28);
        float3 pearlBounce = float3(0.95, 0.82, 1.0);
        float3 lensEnv = sampleStudioEnv(reflLens, iceHighlight, phaseRad + 0.6);

        float lRim = exp(-abs(dLens) * 0.48);
        float lInnerRim = exp(-abs(dLens + 4.2) * 0.90) * 0.45;
        float ndhL = max(dot(n3Lens, H), 0.0001);
        float ndhLOpp = max(dot(n3Lens, Hopp), 0.0001);

        float razorGlint = pow(ndhL, 54.0);
        float crispArc = pow(ndhL, 16.0);
        float broadGlow = pow(ndhL, 5.5);
        float internalBounce = pow(ndhLOpp, 12.0);

        // Focused internal caustic pool opposite the light direction
        float2 causticPos = -L.xy * (lensHalf * 0.44);
        float causticPool = exp(-length((pLens - causticPos) / max(lensHalf, float2(1.0, 1.0))) * 2.1);

        // Wet curved overhead meniscus reflection inside the upper half of the droplet
        float lensNormY = pLens.y / max(lensHalf.y, 1.0);
        float wetMeniscus = smoothstep(-0.08, -0.82, lensNormY) * smoothstep(1.0, 0.25, abs(pLens.x / max(lensHalf.x, 1.0)));

        lensRGB += lensEnv * ((0.16 + 0.46 * lFresnel) * (0.88 + 0.26 * lift) * glossScale);
        lensRGB += float3(1.0, 1.0, 1.0) * (wetMeniscus * (0.14 + 0.09 * lift) * glossScale);
        lensRGB += float3(1.0, 1.0, 1.0) * (lRim * (0.18 + 0.36 * crispArc + 0.95 * razorGlint * glintScale) * (0.94 + 0.30 * lift) * glossScale);
        lensRGB += iceHighlight * ((lRim * 0.36 + lInnerRim * 0.22) * broadGlow * (0.85 + 0.40 * lift));
        lensRGB += pearlBounce * ((lRim * 0.42 + lInnerRim * 0.26) * internalBounce * (0.85 + 0.40 * lift));
        lensRGB += mix(float3(0.95, 0.99, 1.0), themeAccent, 0.24) * (causticPool * (0.14 + 0.14 * lift) * glossScale);

        outCol = mix(outCol, float4(clamp(lensRGB, 0.0, 1.0), orig.a), lensMask * dockAlpha);
    }

    return half4(outCol);
}"""

@Composable
private fun LiquidGlassTiltSensorEffect(
    enabled: Boolean,
    glassState: LiquidGlassDockState,
    runtimeState: LiquidGlassRuntimeState? = null
) {
    val context = LocalContext.current
    DisposableEffect(context, enabled, runtimeState != null) {
        if (!enabled) {
            glassState.tiltX = 0f
            glassState.tiltY = 0f
            runtimeState?.tiltX = 0f
            runtimeState?.tiltY = 0f
            return@DisposableEffect onDispose {}
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || sensor == null) {
            return@DisposableEffect onDispose {}
        }

        var smoothX = glassState.tiltX
        var smoothY = glassState.tiltY
        var baseZ = Float.NaN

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
                val ax = vals[0]
                val ay = vals[1]
                val gz = vals[2]
                // Remap gravity X axis to match actual screen orientation (Portrait / Landscape / Reverse)
                val orientedX = when (currentDisplayRotation()) {
                    Surface.ROTATION_90 -> -ay
                    Surface.ROTATION_180 -> -ax
                    Surface.ROTATION_270 -> ay
                    else -> ax
                }
                if (baseZ.isNaN()) {
                    baseZ = gz
                } else {
                    // Ultra-slow posture adaptation so any natural holding angle stays responsive
                    baseZ = baseZ * 0.996f + gz * 0.004f
                }
                val rawX = (orientedX / 2.5f).coerceIn(-1f, 1f)
                val rawY = ((gz - baseZ) / 2.1f).coerceIn(-1f, 1f)
                smoothX += (rawX - smoothX) * 0.26f
                smoothY += (rawY - smoothY) * 0.26f
                if (abs(smoothX - glassState.tiltX) > 0.003f || abs(smoothY - glassState.tiltY) > 0.003f) {
                    glassState.tiltX = smoothX
                    glassState.tiltY = smoothY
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
    glintIntensity: Float = 0.85f,
    glossIntensity: Float = 0.90f,
    glassTransparency: Float = 0.72f
) {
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

            val peakStretch = (1.16f + distFrac * 0.26f + spanSteps * 0.03f).coerceAtMost(1.42f)
            val peakSquash = (1f / (1f + (peakStretch - 1f) * 0.45f)).coerceIn(0.84f, 1f)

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
            glassState.dockCornerPx = dockHeightPx / 2f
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
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(50))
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
                            val targetStretchX = 1f + velNorm * 0.32f
                            val targetSquashY = 1f / (1f + velNorm * 0.15f)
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
                val tx = glassState?.tiltX ?: 0f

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

        // LAYER 3 (Over Icons, Non-Interactive): Multi-Layer Glass Thickness, Curved Meniscus Reflections & Optical Crystal Sparkles
        if (dockWidthPx > 1f) {
            val lgTheme = LocalLiquidGlass.current
            val prismAccent = if (lgTheme.isActive) lgTheme.resolvedAccent else Color(0xFF7CE8FF)
            val prismSecondary = if (lgTheme.isActive) lgTheme.resolvedSecondary else Color(0xFFC8A2FF)
            val effGloss = glossIntensity.coerceIn(0.25f, 1.45f)
            val effGlint = glintIntensity.coerceIn(0.15f, 1.50f)

            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val tx = (glassState?.tiltX ?: 0f).coerceIn(-1f, 1f)
                val ty = (glassState?.tiltY ?: 0f).coerceIn(-1f, 1f)
                val phase = (glassState?.shimmerPhase ?: 0f)
                val phaseRad = phase * 2f * PI.toFloat()
                val ambientDriftX = if (lightweightNavAnim) 0f else sin(phaseRad) * 0.28f
                val ambientBreath = if (lightweightNavAnim) 1f else (0.76f + 0.24f * cos(phaseRad * 2f))

                val combinedAngleX = (tx * 0.92f + moveDir * 0.48f + ambientDriftX).coerceIn(-1f, 1f)
                val combinedAngleY = (ty * 0.85f).coerceIn(-1f, 1f)

                // Normalize 2D light direction so specular arcs & crystal sparkles hug the exact curved perimeter
                val rawLx = combinedAngleX * 1.25f
                val rawLy = combinedAngleY * 0.85f - 0.62f
                val lNorm = kotlin.math.sqrt((rawLx * rawLx + rawLy * rawLy).toDouble()).toFloat().coerceAtLeast(0.001f)
                val lDirX = rawLx / lNorm
                val lDirY = rawLy / lNorm

                // ------------------------------------------------------------------
                // A. OUTER FLOATING DOCK: Double-Wall Sapphire Glass Bevel & Shimmer
                // ------------------------------------------------------------------
                val dockCorner = CornerRadius(h / 2f, h / 2f)
                val dockInset = 0.6.dp.toPx()
                val dockTopLeft = Offset(dockInset, dockInset)
                val dockStrokeSize = Size((w - dockInset * 2f).coerceAtLeast(1f), (h - dockInset * 2f).coerceAtLeast(1f))

                // A1. Subtle Top Curved Sky-Reflection Sheen gliding across the upper dome of the dock
                if (!lightweightNavAnim) {
                    val sheenCenterX = (w * (0.5f + combinedAngleX * 0.36f)).coerceIn(w * 0.14f, w * 0.86f)
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = (0.14f * effGloss).coerceAtMost(0.22f)),
                            0.55f to prismAccent.copy(alpha = (0.05f * effGloss).coerceAtMost(0.10f)),
                            1f to Color.Transparent,
                            center = Offset(sheenCenterX, h * 0.04f),
                            radius = (w * 0.36f).coerceAtLeast(90.dp.toPx())
                        ),
                        topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                        size = Size((w - 2.dp.toPx()).coerceAtLeast(1f), (h * 0.54f).coerceAtLeast(1f)),
                        cornerRadius = CornerRadius(h / 2f, h / 2f)
                    )
                }

                // A2. Outer High-Index Specular Glass Edge (360° Fresnel Rim)
                val dockBaseAlpha = (if (hasAgslBackdrop) 0.34f else 0.56f) * effGloss
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = (dockBaseAlpha * 1.15f).coerceAtMost(0.82f)),
                            prismAccent.copy(alpha = (dockBaseAlpha * 0.35f).coerceAtMost(0.32f)),
                            Color.White.copy(alpha = (dockBaseAlpha * 0.16f).coerceAtMost(0.20f)),
                            prismSecondary.copy(alpha = (dockBaseAlpha * 0.48f).coerceAtMost(0.42f))
                        ),
                        start = Offset(w * (0.5f + lDirX * 0.50f), h * (0.5f + lDirY * 0.58f)),
                        end = Offset(w * (0.5f - lDirX * 0.50f), h * (0.5f - lDirY * 0.58f))
                    ),
                    topLeft = dockTopLeft,
                    size = dockStrokeSize,
                    cornerRadius = dockCorner,
                    style = Stroke(width = 1.05.dp.toPx())
                )

                // A3. Recessed Inner Glass-Wall Thickness Rim (gives unmistakable 3D thick-glass depth!)
                val innerInset = 2.6.dp.toPx()
                val innerSize = Size((w - innerInset * 2f).coerceAtLeast(1f), (h - innerInset * 2f).coerceAtLeast(1f))
                val innerCorner = CornerRadius((h / 2f - innerInset).coerceAtLeast(1f), (h / 2f - innerInset).coerceAtLeast(1f))
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = (0.20f * effGloss).coerceAtMost(0.30f)),
                        0.45f to Color.Transparent,
                        1f to prismAccent.copy(alpha = (0.14f * effGloss).coerceAtMost(0.22f)),
                        startY = innerInset,
                        endY = h - innerInset
                    ),
                    topLeft = Offset(innerInset, innerInset),
                    size = innerSize,
                    cornerRadius = innerCorner,
                    style = Stroke(width = 0.65.dp.toPx())
                )

                // A4. Traveling Curved Specular Arc + Pinpoint Crystal Sparkle on Outer Dock Rim
                if (!lightweightNavAnim) {
                    val dockHotX = (w * 0.5f + lDirX * (w * 0.42f)).coerceIn(h * 0.5f, (w - h * 0.5f).coerceAtLeast(h * 0.5f))
                    val dockHotY = if (lDirY <= 0f) dockInset else (h - dockInset)
                    val dockHotRadius = (w * 0.28f).coerceIn(66.dp.toPx(), 150.dp.toPx())
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = (0.86f * effGloss).coerceAtMost(0.98f)),
                            0.28f to Color(0xFFE4F8FF).copy(alpha = (0.42f * effGloss).coerceAtMost(0.62f)),
                            0.68f to prismAccent.copy(alpha = (0.14f * effGloss).coerceAtMost(0.24f)),
                            1f to Color.Transparent,
                            center = Offset(dockHotX, dockHotY),
                            radius = dockHotRadius
                        ),
                        topLeft = dockTopLeft,
                        size = dockStrokeSize,
                        cornerRadius = dockCorner,
                        style = Stroke(width = 1.45.dp.toPx())
                    )

                    // Opposite subtle chromatic rim reflection on bottom edge of dock
                    val dockOppX = (w - dockHotX).coerceIn(h * 0.5f, (w - h * 0.5f).coerceAtLeast(h * 0.5f))
                    val dockOppY = h - dockHotY
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to prismSecondary.copy(alpha = (0.42f * effGloss).coerceAtMost(0.58f)),
                            0.45f to prismAccent.copy(alpha = (0.16f * effGloss).coerceAtMost(0.26f)),
                            1f to Color.Transparent,
                            center = Offset(dockOppX, dockOppY),
                            radius = (w * 0.24f).coerceIn(54.dp.toPx(), 125.dp.toPx())
                        ),
                        topLeft = dockTopLeft,
                        size = dockStrokeSize,
                        cornerRadius = dockCorner,
                        style = Stroke(width = 1.2.dp.toPx())
                    )

                    // Subtle razor-fine diamond sparkle gliding along the outer dock top bevel
                    val motionBoost = (abs(tx) * 0.35f + abs(moveDir) * 0.45f).coerceIn(0f, 0.55f)
                    val dockSparkleAlpha = ((0.50f + motionBoost) * ambientBreath * effGlint).coerceIn(0f, 0.96f)
                    if (dockSparkleAlpha > 0.08f) {
                        drawOpticalCrystalSparkle(
                            center = Offset(dockHotX, dockHotY),
                            armLengthPx = (10.5.dp.toPx() + 4.dp.toPx() * motionBoost),
                            intensity = dockSparkleAlpha,
                            tint = Color(0xFFE6FAFF),
                            tiltAngleRad = combinedAngleX * 0.22f
                        )
                    }
                }

                // ------------------------------------------------------------------
                // B. ACTIVE LIQUID GLASS DROPLET: Wet Meniscus, Prismatic Rim & Glints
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
                    val corner = CornerRadius(pillH / 2f, pillH / 2f)

                    // B1. Curved Wet Top Meniscus Dome Reflection (gives genuine glossy 3D water-drop volume!)
                    val meniscusInset = 2.dp.toPx()
                    val meniscusW = (pillW - meniscusInset * 2f).coerceAtLeast(1f)
                    val meniscusH = (pillH * 0.46f).coerceAtLeast(1f)
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            0f to Color.White.copy(alpha = (0.28f + 0.14f * lift) * effGloss * visAlpha),
                            0.55f to Color.White.copy(alpha = (0.08f + 0.06f * lift) * effGloss * visAlpha),
                            1f to Color.Transparent,
                            startY = topLeft.y + meniscusInset,
                            endY = topLeft.y + meniscusInset + meniscusH
                        ),
                        topLeft = Offset(topLeft.x + meniscusInset, topLeft.y + meniscusInset),
                        size = Size(meniscusW, meniscusH),
                        cornerRadius = CornerRadius(meniscusH / 2f, meniscusH / 2f)
                    )

                    // B2. Delicate 360° Prismatic Crystal Rim around the curved droplet
                    val rimBaseScale = (if (hasAgslBackdrop) 0.72f else 0.96f) * effGloss
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = ((0.64f + 0.28f * lift) * rimBaseScale).coerceAtMost(0.96f) * visAlpha),
                                prismAccent.copy(alpha = ((0.26f + 0.18f * lift) * rimBaseScale).coerceAtMost(0.55f) * visAlpha),
                                Color.White.copy(alpha = ((0.10f + 0.08f * lift) * rimBaseScale).coerceAtMost(0.24f) * visAlpha),
                                prismSecondary.copy(alpha = ((0.36f + 0.24f * lift) * rimBaseScale).coerceAtMost(0.66f) * visAlpha)
                            ),
                            start = Offset(cx + lDirX * pillW * 0.52f, cy + lDirY * pillH * 0.55f),
                            end = Offset(cx - lDirX * pillW * 0.52f, cy - lDirY * pillH * 0.55f)
                        ),
                        topLeft = topLeft,
                        size = pillSize,
                        cornerRadius = corner,
                        style = Stroke(width = (1.15f + 0.40f * lift).dp.toPx())
                    )

                    // B3. Inner Droplet Bevel Wall (subtle depth ring inside the convex droplet)
                    val pInner = 2.2.dp.toPx()
                    if (pillW > pInner * 4f && pillH > pInner * 4f) {
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                0f to Color.White.copy(alpha = (0.24f + 0.12f * lift) * effGloss * visAlpha),
                                0.5f to Color.Transparent,
                                1f to prismAccent.copy(alpha = (0.20f + 0.14f * lift) * effGloss * visAlpha),
                                startY = topLeft.y + pInner,
                                endY = topLeft.y + pillH - pInner
                            ),
                            topLeft = Offset(topLeft.x + pInner, topLeft.y + pInner),
                            size = Size(pillW - pInner * 2f, pillH - pInner * 2f),
                            cornerRadius = CornerRadius((pillH / 2f - pInner).coerceAtLeast(1f), (pillH / 2f - pInner).coerceAtLeast(1f)),
                            style = Stroke(width = 0.65.dp.toPx())
                        )
                    }

                    if (!lightweightNavAnim) {
                        // B4. Primary Razor-Sharp Specular Arc hugging the droplet's top curved perimeter
                        val hotOffsetX = (lDirX * (pillW * 0.34f)).coerceIn(-pillW * 0.36f, pillW * 0.36f)
                        val hotX = cx + hotOffsetX
                        val hotY = topLeft.y + 0.5.dp.toPx()
                        val primaryRadius = (pillW * 0.50f).coerceAtLeast(28.dp.toPx())
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                0f to Color.White.copy(alpha = ((0.92f + 0.08f * lift) * effGloss).coerceAtMost(1.0f) * visAlpha),
                                0.30f to Color(0xFFE8FAFF).copy(alpha = ((0.48f + 0.24f * lift) * effGloss).coerceAtMost(0.78f) * visAlpha),
                                0.68f to prismAccent.copy(alpha = ((0.16f + 0.14f * lift) * effGloss).coerceAtMost(0.36f) * visAlpha),
                                1f to Color.Transparent,
                                center = Offset(hotX, hotY),
                                radius = primaryRadius
                            ),
                            topLeft = topLeft,
                            size = pillSize,
                            cornerRadius = corner,
                            style = Stroke(width = (1.55f + 0.60f * lift).dp.toPx())
                        )

                        // B5. Opposite Chromatic Caustic Bounce Reflection on Lower Curved Bevel
                        val oppX = cx - hotOffsetX
                        val oppY = topLeft.y + pillH - 0.5.dp.toPx()
                        val oppRadius = (pillW * 0.46f).coerceAtLeast(24.dp.toPx())
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                0f to prismSecondary.copy(alpha = ((0.52f + 0.30f * lift) * effGloss).coerceAtMost(0.85f) * visAlpha),
                                0.42f to prismAccent.copy(alpha = ((0.22f + 0.18f * lift) * effGloss).coerceAtMost(0.45f) * visAlpha),
                                1f to Color.Transparent,
                                center = Offset(oppX, oppY),
                                radius = oppRadius
                            ),
                            topLeft = topLeft,
                            size = pillSize,
                            cornerRadius = corner,
                            style = Stroke(width = (1.30f + 0.45f * lift).dp.toPx())
                        )

                        // B6. Optical Crystal Micro-Sparkles ("נצנוץ") on the droplet's specular peaks
                        val sparkleBoost = (0.72f + 0.36f * lift + 0.28f * abs(tx) + 0.30f * abs(moveDir))
                        val primarySparkleAlpha = (sparkleBoost * (0.80f + 0.20f * sin(phaseRad * 2f + 0.7f)) * effGlint * visAlpha).coerceIn(0f, 1f)
                        if (primarySparkleAlpha > 0.08f) {
                            drawOpticalCrystalSparkle(
                                center = Offset(hotX, hotY),
                                armLengthPx = (12.dp.toPx() + 6.dp.toPx() * lift),
                                intensity = primarySparkleAlpha,
                                tint = Color.White,
                                tiltAngleRad = combinedAngleX * 0.28f
                            )
                        }
                        val secondarySparkleAlpha = ((0.38f + 0.34f * lift + 0.22f * abs(tx)) * (0.72f + 0.28f * cos(phaseRad * 2f)) * effGlint * visAlpha).coerceIn(0f, 0.85f)
                        if (secondarySparkleAlpha > 0.08f) {
                            drawOpticalCrystalSparkle(
                                center = Offset(oppX, oppY),
                                armLengthPx = (8.5.dp.toPx() + 4.dp.toPx() * lift),
                                intensity = secondarySparkleAlpha,
                                tint = prismAccent,
                                tiltAngleRad = -combinedAngleX * 0.24f
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Draws a physically-inspired anamorphic crystal rim sparkle (pinpoint specular core + soft
 * radial halo + ultra-fine tapered horizontal/vertical diffraction spikes) — looks like real
 * polished glass catching overhead light without artificial cartoon stars.
 */
private fun DrawScope.drawOpticalCrystalSparkle(
    center: Offset,
    armLengthPx: Float,
    intensity: Float,
    tint: Color,
    tiltAngleRad: Float = 0f
) {
    val alpha = intensity.coerceIn(0f, 1f)
    if (alpha <= 0.02f || armLengthPx <= 1f) return

    // 1. Soft optical bloom halo
    val haloRadius = armLengthPx * 0.85f
    drawCircle(
        brush = Brush.radialGradient(
            0f to Color.White.copy(alpha = (0.72f * alpha).coerceAtMost(0.95f)),
            0.35f to tint.copy(alpha = (0.34f * alpha).coerceAtMost(0.55f)),
            1f to Color.Transparent,
            center = center,
            radius = haloRadius
        ),
        radius = haloRadius,
        center = center
    )

    // 2. Primary anamorphic horizontal & vertical diffraction glints (tapered specular lines)
    val cosA = cos(tiltAngleRad)
    val sinA = sin(tiltAngleRad)
    val hLen = armLengthPx * 1.18f
    val vLen = armLengthPx * 0.68f
    val hStart = Offset(center.x - cosA * hLen, center.y - sinA * hLen)
    val hEnd = Offset(center.x + cosA * hLen, center.y + sinA * hLen)
    val vStart = Offset(center.x + sinA * vLen, center.y - cosA * vLen)
    val vEnd = Offset(center.x - sinA * vLen, center.y + cosA * vLen)

    drawLine(
        brush = Brush.linearGradient(
            0f to Color.Transparent,
            0.36f to tint.copy(alpha = 0.45f * alpha),
            0.50f to Color.White.copy(alpha = 0.96f * alpha),
            0.64f to tint.copy(alpha = 0.45f * alpha),
            1f to Color.Transparent,
            start = hStart,
            end = hEnd
        ),
        start = hStart,
        end = hEnd,
        strokeWidth = 1.25.dp.toPx(),
        cap = StrokeCap.Round
    )

    drawLine(
        brush = Brush.linearGradient(
            0f to Color.Transparent,
            0.35f to tint.copy(alpha = 0.35f * alpha),
            0.50f to Color.White.copy(alpha = 0.88f * alpha),
            0.65f to tint.copy(alpha = 0.35f * alpha),
            1f to Color.Transparent,
            start = vStart,
            end = vEnd
        ),
        start = vStart,
        end = vEnd,
        strokeWidth = 1.05.dp.toPx(),
        cap = StrokeCap.Round
    )

    // 3. Crisp pinpoint diamond center
    drawCircle(
        color = Color.White.copy(alpha = (0.98f * alpha).coerceAtMost(1f)),
        radius = 1.65.dp.toPx(),
        center = center
    )
}

@Composable
private fun NavItemBox(
    label: String,
    isUnderLens: Boolean,
    lensProximity: Float,
    lensLift: Float,
    signedLensOffset: Float,
    moveDir: Float,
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
    val targetScaleX = if (lightweight) {
        if (isUnderLens) 1.04f else 1f
    } else {
        1f + (0.05f + 0.18f * clampedLift) * bulgeFactor
    }
    val targetScaleY = if (lightweight) {
        if (isUnderLens) 1.04f else 1f
    } else {
        1f + (0.035f + 0.13f * clampedLift) * bulgeFactor - (0.03f * abs(moveDir) * bulgeFactor)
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
