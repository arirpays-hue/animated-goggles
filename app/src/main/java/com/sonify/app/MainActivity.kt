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
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.ComposeView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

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
    val lgRuntimeState = remember { LiquidGlassRuntimeState() }
    SideEffect {
        lgRuntimeState.isActive = isFullLiquidGlassMode
        lgRuntimeState.isLightweight = isWeakForGlass
        lgRuntimeState.accentColor = Color(state.dynamicAccentColor)
        lgRuntimeState.colorTheme = lgDesignPrefs.colorTheme
        lgRuntimeState.refractionIntensity = lgDesignPrefs.refractionIntensity
        lgRuntimeState.specularGlossIntensity = lgDesignPrefs.specularGlossIntensity
        lgRuntimeState.opticalGlintIntensity = lgDesignPrefs.opticalGlintIntensity
        lgRuntimeState.glassTransparency = lgDesignPrefs.glassTransparency
        lgRuntimeState.ambientAuraEnabled = lgDesignPrefs.ambientAuraBackdropEnabled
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

                // Live 60Hz Hardware Tilt / Gravity Sensor (drives angle-reactive refraction, rim light & gloss across ALL glass UI!)
                val tiltSensorNeeded = appInForeground &&
                    !lightweightNav &&
                    lgDesignPrefs.tiltReactivityEnabled &&
                    (isFullLiquidGlassMode || (isLiquidGlassNav && showBottomChrome) || state.showSettings)
                LiquidGlassTiltSensorEffect(
                    enabled = tiltSensorNeeded,
                    glassState = liquidGlassState,
                    runtimeState = lgRuntimeState
                )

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
                                        val effectiveMiniAlpha = if (isFullLiquidGlassMode && hasTrack && showMorphingPlayerHost) {
                                            liquidGlassState.miniAlpha.coerceIn(0f, 1f)
                                        } else 0f
                                        liquidGlassShader.setFloatUniform(
                                            "miniRect",
                                            liquidGlassState.miniLeftPx,
                                            liquidGlassState.miniTopPx,
                                            liquidGlassState.miniRightPx,
                                            liquidGlassState.miniBottomPx
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "miniParams",
                                            effectiveMiniAlpha,
                                            liquidGlassState.miniCornerPx,
                                            liquidGlassState.miniTintR,
                                            liquidGlassState.miniTintG
                                        )
                                        liquidGlassShader.setFloatUniform(
                                            "miniExtra",
                                            liquidGlassState.miniTintB,
                                            lgDesignPrefs.glassTransparency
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
                            hapticEnabled = usabilityPrefs.hapticControlsEnabled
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

                    val baseMiniCorner = if (isFullLiquidGlassMode) 20f else 10f
                    val topCornerDp = if (p >= 0.996f) 0.dp
                    else (baseMiniCorner * (1f - p) + 14f * kotlin.math.sin(p * Math.PI).toFloat()).coerceAtLeast(0f).dp
                    val bottomCornerDp = if (bottomEase >= 0.996f) 0.dp
                    else (baseMiniCorner * (1f - bottomEase)).coerceAtLeast(0f).dp

                    val rootWDp = with(rootDensity) { rootWidthPx.toDp() }
                    val rootHDp = with(rootDensity) { rootHeightPx.toDp() }
                    val curWDp = with(rootDensity) { curW.toDp() }
                    val curHDp = with(rootDensity) { curH.toDp() }

                    // Feed live Mini-Player capsule rect directly to the GPU AGSL frosted blur + refraction shader!
                    SideEffect {
                        val mFade = (1f - (p / 0.22f)).coerceIn(0f, 1f)
                        liquidGlassState.miniLeftPx = curX
                        liquidGlassState.miniTopPx = curY
                        liquidGlassState.miniRightPx = curX + curW
                        liquidGlassState.miniBottomPx = curY + curH
                        liquidGlassState.miniCornerPx = with(rootDensity) { topCornerDp.coerceAtLeast(bottomCornerDp).toPx() }
                        liquidGlassState.miniAlpha = if (isFullLiquidGlassMode && !state.showSettings && state.samplesFeed == null) mFade else 0f
                        liquidGlassState.miniTintR = miniBgColor.red
                        liquidGlassState.miniTintG = miniBgColor.green
                        liquidGlassState.miniTintB = miniBgColor.blue
                    }

                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            // Morphing Card Container (exact Mini Player -> Full Screen)
                            val cardShape = RoundedCornerShape(
                                topStart = topCornerDp,
                                topEnd = topCornerDp,
                                bottomStart = bottomCornerDp,
                                bottomEnd = bottomCornerDp
                            )
                            val useLiveGpuMiniGlass = isFullLiquidGlassMode && isAgslGlassActive && p < 0.20f
                            Box(
                                modifier = Modifier
                                    .absoluteOffset { IntOffset(curX.roundToInt(), curY.roundToInt()) }
                                    .size(width = curWDp, height = curHDp)
                                    .then(if (topCornerDp > 0.2.dp || bottomCornerDp > 0.2.dp) Modifier.clip(cardShape) else Modifier)
                                    .then(
                                        when {
                                            useLiveGpuMiniGlass -> {
                                                // Real 25-tap GPU blur + refraction renders cleanly behind this capsule!
                                                // Only draw a subtle dark-frost transition veil as user drags upward.
                                                val dragVeilAlpha = ((p / 0.20f) * 0.72f).coerceIn(0f, 0.72f)
                                                Modifier.background(Color(0xFF0A0D14).copy(alpha = dragVeilAlpha))
                                            }
                                            isFullLiquidGlassMode -> {
                                                // High-legibility opaque-frosted glass fallback (API < 33 or mid-morph): zero text clashes!
                                                Modifier.background(
                                                    Brush.verticalGradient(
                                                        listOf(
                                                            androidx.compose.ui.graphics.lerp(
                                                                androidx.compose.ui.graphics.lerp(Color(0xFF161B26), miniBgColor, 0.34f).copy(alpha = 0.90f),
                                                                fullTopColor,
                                                                p
                                                            ),
                                                            androidx.compose.ui.graphics.lerp(Color(0xFF0D1018).copy(alpha = 0.94f), fullMidColor, p),
                                                            androidx.compose.ui.graphics.lerp(Color(0xFF080A10).copy(alpha = 0.96f), fullEndColor, p)
                                                        )
                                                    )
                                                )
                                            }
                                            else -> {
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
                        colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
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
    var miniLeftPx by mutableFloatStateOf(0f)
    var miniTopPx by mutableFloatStateOf(0f)
    var miniRightPx by mutableFloatStateOf(0f)
    var miniBottomPx by mutableFloatStateOf(0f)
    var miniCornerPx by mutableFloatStateOf(48f)
    var miniAlpha by mutableFloatStateOf(0f)
    var miniTintR by mutableFloatStateOf(0.10f)
    var miniTintG by mutableFloatStateOf(0.12f)
    var miniTintB by mutableFloatStateOf(0.18f)
    var lensCenterXPx by mutableFloatStateOf(-1000f)
    var lensCenterYPx by mutableFloatStateOf(-1000f)
    var lensHalfWPx by mutableFloatStateOf(0f)
    var lensHalfHPx by mutableFloatStateOf(0f)
    var lensLift by mutableFloatStateOf(0f)
    var lensVisible by mutableFloatStateOf(0f)
    var moveDir by mutableFloatStateOf(0f)
    var tiltX by mutableFloatStateOf(0f) // Physical left/right roll (-1..+1)
    var tiltY by mutableFloatStateOf(0f) // Physical forward/back pitch (-1..+1)
}

private const val LIQUID_GLASS_AGSL_SHADER = """
uniform shader content;
uniform float2 resolution;
uniform float4 dockRect;
uniform float4 lensRect;
uniform float4 params;
uniform float4 extra;
uniform float4 miniRect;
uniform float4 miniParams;
uniform float2 miniExtra;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r, r);
    return min(max(q.x, q.y), 0.0) + length(max(q, float2(0.0, 0.0))) - r;
}

float2 calcNormal(float2 p, float2 b, float r) {
    float eps = 1.6;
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

// True 25-tap Dual-Ring Gaussian Frosted Glass Blur (40px blur diameter — completely dissolves background text!)
float4 sampleFrostedGlass(float2 uv, float r1, float r2) {
    if (r2 < 0.6) {
        return sampleClamped(uv);
    }
    float4 c = sampleClamped(uv) * 0.10;
    // Inner ring: 8 taps at radius r1
    float d1 = r1 * 0.7071;
    c += sampleClamped(uv + float2( r1, 0.0)) * 0.055;
    c += sampleClamped(uv + float2(-r1, 0.0)) * 0.055;
    c += sampleClamped(uv + float2(0.0,  r1)) * 0.055;
    c += sampleClamped(uv + float2(0.0, -r1)) * 0.055;
    c += sampleClamped(uv + float2( d1,  d1)) * 0.055;
    c += sampleClamped(uv + float2(-d1,  d1)) * 0.055;
    c += sampleClamped(uv + float2( d1, -d1)) * 0.055;
    c += sampleClamped(uv + float2(-d1, -d1)) * 0.055;
    // Outer ring: 16 taps at radius r2 (rotated by 11.25 deg to eliminate any grid/text ghosting!)
    float a1 = r2 * 0.9808; float b1 = r2 * 0.1951;
    float a2 = r2 * 0.8315; float b2 = r2 * 0.5556;
    c += sampleClamped(uv + float2( a1,  b1)) * 0.02875;
    c += sampleClamped(uv + float2(-a1,  b1)) * 0.02875;
    c += sampleClamped(uv + float2( a1, -b1)) * 0.02875;
    c += sampleClamped(uv + float2(-a1, -b1)) * 0.02875;
    c += sampleClamped(uv + float2( b1,  a1)) * 0.02875;
    c += sampleClamped(uv + float2(-b1,  a1)) * 0.02875;
    c += sampleClamped(uv + float2( b1, -a1)) * 0.02875;
    c += sampleClamped(uv + float2(-b1, -a1)) * 0.02875;
    c += sampleClamped(uv + float2( a2,  b2)) * 0.02875;
    c += sampleClamped(uv + float2(-a2,  b2)) * 0.02875;
    c += sampleClamped(uv + float2( a2, -b2)) * 0.02875;
    c += sampleClamped(uv + float2(-a2, -b2)) * 0.02875;
    c += sampleClamped(uv + float2( b2,  a2)) * 0.02875;
    c += sampleClamped(uv + float2(-b2,  a2)) * 0.02875;
    c += sampleClamped(uv + float2( b2, -a2)) * 0.02875;
    c += sampleClamped(uv + float2(-b2, -a2)) * 0.02875;
    return c;
}

float4 sampleFastSoft(float2 uv, float radius) {
    if (radius < 0.5) return sampleClamped(uv);
    float4 c = sampleClamped(uv) * 0.28;
    c += sampleClamped(uv + float2( radius,  0.0)) * 0.12;
    c += sampleClamped(uv + float2(-radius,  0.0)) * 0.12;
    c += sampleClamped(uv + float2( 0.0,  radius)) * 0.12;
    c += sampleClamped(uv + float2( 0.0, -radius)) * 0.12;
    float d = radius * 0.7071;
    c += sampleClamped(uv + float2( d,  d)) * 0.06;
    c += sampleClamped(uv + float2(-d,  d)) * 0.06;
    c += sampleClamped(uv + float2( d, -d)) * 0.06;
    c += sampleClamped(uv + float2(-d, -d)) * 0.06;
    return c;
}

half4 main(float2 fragCoord) {
    float dockAlpha = params.w;
    float miniAlpha = miniParams.x;

    bool validDock = (dockAlpha > 0.01 && dockRect.z > dockRect.x + 2.0 && dockRect.w > dockRect.y + 2.0);
    bool validMini = (miniAlpha > 0.01 && miniRect.z > miniRect.x + 2.0 && miniRect.w > miniRect.y + 2.0);
    if (!validDock && !validMini) {
        return content.eval(fragCoord);
    }

    float2 dockCenter = 0.5 * (dockRect.xy + dockRect.zw);
    float2 dockHalf = max(0.5 * (dockRect.zw - dockRect.xy), float2(1.0, 1.0));
    float dockR = min(extra.y, min(dockHalf.x, dockHalf.y));
    float2 pDock = fragCoord - dockCenter;
    float dDock = validDock ? sdRoundBox(pDock, dockHalf, dockR) : 1000.0;

    float2 miniCenter = 0.5 * (miniRect.xy + miniRect.zw);
    float2 miniHalf = max(0.5 * (miniRect.zw - miniRect.xy), float2(1.0, 1.0));
    float miniR = min(miniParams.y, min(miniHalf.x, miniHalf.y));
    float2 pMini = fragCoord - miniCenter;
    float dMini = validMini ? sdRoundBox(pMini, miniHalf, miniR) : 1000.0;

    bool hasLens = (validDock && lensRect.z > 2.0 && lensRect.w > 2.0);
    float2 lensCenter = lensRect.xy;
    float2 lensHalf = max(lensRect.zw, float2(1.0, 1.0));
    float lensR = min(lensHalf.x, lensHalf.y);
    float2 pLens = fragCoord - lensCenter;
    float dLens = hasLens ? sdRoundBox(pLens, lensHalf, lensR) : 1000.0;

    // Fast path for 85%+ of screen pixels: 1 texture lookup, 100% razor sharp!
    if (dDock > 2.5 && dLens > 2.5 && dMini > 2.5) {
        return content.eval(fragCoord);
    }

    float4 orig = float4(content.eval(fragCoord));
    float lift = params.x;
    float tiltX = params.y;
    float tiltY = params.z;
    float moveDir = extra.x;
    float refrScale = clamp(extra.z, 0.25, 1.45);
    float glossScale = clamp(extra.w, 0.20, 1.45);
    float clarity = clamp(miniExtra.y, 0.25, 0.85);

    // 3D physical light direction from device tilt + gesture momentum
    float3 L = normalize(float3(tiltX * 1.45 + moveDir * 0.42, tiltY * 1.45 - 0.58, 0.90));
    float3 V = float3(0.0, 0.0, 1.0);
    float3 H = normalize(L + V);
    float3 Lopp = normalize(float3(-L.x, -L.y, 0.72));
    float3 Hopp = normalize(Lopp + V);

    float4 outCol = orig;

    // 1. FLOATING MINI-PLAYER CAPSULE: True 40px Silky Frosted Blur + Edge Meniscus Refraction
    if (validMini && dMini <= 2.0) {
        float miniMask = 1.0 - smoothstep(-1.2, 1.2, dMini);
        float mBevelW = min(miniHalf.y * 0.55, 24.0);
        float mDepth = clamp((-dMini) / max(mBevelW, 1.0), 0.0, 1.0);
        float mCurve = pow(max(1.0 - mDepth, 0.0001), 2.1);
        float2 nMini = calcNormal(pMini, miniHalf, miniR);

        float2 miniUV = fragCoord - nMini * (mCurve * 20.0 * refrScale);
        float4 frostedMini = sampleFrostedGlass(miniUV, 9.0, 20.5);
        float3 miniRGB = frostedMini.rgb;

        // Subtle chromatic edge split only at curved bevel
        if (mCurve > 0.15) {
            float mDisp = mCurve * 2.4 * refrScale;
            miniRGB.r = mix(miniRGB.r, sampleFastSoft(miniUV + nMini * mDisp, 7.0).r, 0.65);
            miniRGB.b = mix(miniRGB.b, sampleFastSoft(miniUV - nMini * mDisp, 7.0).b, 0.65);
        }

        // Rich vibrant frosted watercolor tint + high-contrast smoked crystal veil for 100% readable song titles!
        float mLuma = dot(miniRGB, float3(0.299, 0.587, 0.114));
        miniRGB = mix(float3(mLuma), miniRGB, 1.28);
        float3 songTint = float3(miniParams.z, miniParams.w, miniExtra.x);
        float3 darkCrystal = mix(float3(0.075, 0.088, 0.118), songTint * 0.42, 0.38);
        float frostOpacity = clamp(0.66 - clarity * 0.22, 0.46, 0.66);
        miniRGB = mix(miniRGB, darkCrystal, frostOpacity);

        // Single clean 3D Blinn-Phong curved glass specular edge
        float3 n3Mini = normalize(float3(nMini * (mCurve * 0.90), sqrt(max(0.08, 1.0 - mCurve * mCurve * 0.82))));
        float mNdh = max(dot(n3Mini, H), 0.0001);
        float mNdhOpp = max(dot(n3Mini, Hopp), 0.0001);
        float mRim = exp(-abs(dMini) * 0.55);
        miniRGB += float3(1.0, 1.0, 1.0) * (mRim * (0.09 + 0.22 * pow(mNdh, 6.0) + 0.48 * pow(mNdh, 32.0)) * glossScale);
        miniRGB += float3(0.76, 0.92, 1.0) * (mRim * 0.18 * pow(mNdhOpp, 14.0) * glossScale);

        outCol = mix(outCol, float4(clamp(miniRGB, 0.0, 1.0), orig.a), miniMask * miniAlpha);
    }

    // 2. FLOATING BOTTOM NAVIGATION DOCK: True 40px Silky Frosted Blur + Optical Meniscus Refraction
    if (validDock && dDock <= 2.0) {
        float dockMask = 1.0 - smoothstep(-1.2, 1.2, dDock);
        float bevelW = min(dockHalf.y * 0.58, 26.0);
        float edgeDepth = clamp((-dDock) / max(bevelW, 1.0), 0.0, 1.0);
        float edgeCurve = pow(max(1.0 - edgeDepth, 0.0001), 2.1);
        float2 nDock = calcNormal(pDock, dockHalf, dockR);

        float2 dockUV = fragCoord - nDock * (edgeCurve * 24.0 * refrScale) - (pDock * 0.03 * refrScale * (1.0 - edgeCurve));
        float4 frostedDock = sampleFrostedGlass(dockUV, 9.5, 22.0);
        float3 glassRGB = frostedDock.rgb;

        if (edgeCurve > 0.15) {
            float dispDock = edgeCurve * (2.6 + 1.6 * abs(tiltX)) * refrScale;
            glassRGB.r = mix(glassRGB.r, sampleFastSoft(dockUV + nDock * dispDock, 7.5).r, 0.65);
            glassRGB.b = mix(glassRGB.b, sampleFastSoft(dockUV - nDock * dispDock, 7.5).b, 0.65);
        }

        // Silky dark smoked crystal so background text dissolves completely while colors glow softly!
        float luma = dot(glassRGB, float3(0.299, 0.587, 0.114));
        glassRGB = mix(float3(luma), glassRGB, 1.32);
        float dockFrost = clamp(0.68 - clarity * 0.22, 0.48, 0.68);
        glassRGB = mix(glassRGB, float3(0.068, 0.078, 0.102), dockFrost);

        float3 n3Dock = normalize(float3(nDock * (edgeCurve * 0.92), sqrt(max(0.08, 1.0 - edgeCurve * edgeCurve * 0.85))));
        float ndh = max(dot(n3Dock, H), 0.0001);
        float ndhOpp = max(dot(n3Dock, Hopp), 0.0001);
        float rimBand = exp(-abs(dDock) * 0.52);

        float tightGleam = pow(ndh, 34.0);
        float softSheen = pow(ndh, 6.0);
        float oppBounce = pow(ndhOpp, 14.0);
        float3 subtlePrism = mix(float3(0.76, 0.95, 1.0), float3(0.88, 0.82, 1.0), clamp(0.5 + 0.5 * tiltX, 0.0, 1.0));

        glassRGB += float3(1.0, 1.0, 1.0) * (rimBand * (0.09 + 0.24 * softSheen + 0.50 * tightGleam) * glossScale);
        glassRGB += subtlePrism * (rimBand * 0.22 * oppBounce * glossScale);

        outCol = mix(outCol, float4(clamp(glassRGB, 0.0, 1.0), orig.a), dockMask * dockAlpha);
    }

    // 3. ACTIVE LIQUID GLASS DROPLET LENS (Convex Magnification + Clear Crystal Dome + Specular Sheen!)
    if (hasLens && dLens <= 2.0) {
        float lensMask = 1.0 - smoothstep(-1.2, 1.2, dLens);
        float lBevelW = min(lensHalf.y * 0.78, 28.0);
        float lDepth = clamp((-dLens) / max(lBevelW, 1.0), 0.0, 1.0);
        float lCurve = pow(max(1.0 - lDepth, 0.0001), 1.70);
        float2 nLens = calcNormal(pLens, lensHalf, lensR);

        float magFactor = 0.18 + 0.16 * lift;
        float2 domeUV = lensCenter + pLens * (1.0 - magFactor * lDepth);
        float2 refractUV = domeUV - nLens * (lCurve * (24.0 + 24.0 * lift) * refrScale);

        // Droplet clears into a brighter crystal lens when lifted/sliding, staying silky frosted at rest!
        float rInner = mix(6.0, 1.5, clamp(lift, 0.0, 1.0));
        float rOuter = mix(13.0, 3.2, clamp(lift, 0.0, 1.0));
        float4 baseLens = sampleFrostedGlass(refractUV, rInner, rOuter);
        float3 lensRGB = baseLens.rgb;

        float disp = (2.4 + 5.2 * lift + 2.0 * abs(tiltX)) * (0.30 + 0.70 * lCurve) * refrScale;
        lensRGB.r = mix(lensRGB.r, sampleFastSoft(refractUV + nLens * disp, rInner).r, 0.70);
        lensRGB.b = mix(lensRGB.b, sampleFastSoft(refractUV - nLens * disp, rInner).b, 0.70);

        // Luminous lifted crystal pill inside the dock so the active tab is IMMEDIATELY visible & tactile!
        float lumaL = dot(lensRGB, float3(0.299, 0.587, 0.114));
        lensRGB = mix(float3(lumaL), lensRGB, 1.38);
        lensRGB = mix(lensRGB, float3(0.22, 0.26, 0.34), max(0.24, 0.38 - 0.12 * lift));

        float2 domeTilt = (pLens / max(lensHalf, float2(1.0, 1.0))) * 0.28;
        float2 xyNorm = nLens * (lCurve * 0.94) + domeTilt * (1.0 - lCurve);
        float zNorm = sqrt(max(0.06, 1.0 - clamp(dot(xyNorm, xyNorm), 0.0, 0.94)));
        float3 n3Lens = normalize(float3(xyNorm, zNorm));

        float lRim = exp(-abs(dLens) * 0.48);
        float ndhL = max(dot(n3Lens, H), 0.0001);
        float ndhLOpp = max(dot(n3Lens, Hopp), 0.0001);

        float razorGlint = pow(ndhL, 38.0);
        float broadGlow = pow(ndhL, 6.0);
        float internalBounce = pow(ndhLOpp, 14.0);

        float2 causticPos = -L.xy * (lensHalf * 0.42);
        float causticPool = exp(-length((pLens - causticPos) / max(lensHalf, float2(1.0, 1.0))) * 2.1);

        lensRGB += float3(1.0, 1.0, 1.0) * (lRim * (0.16 + 0.30 * broadGlow + 0.68 * razorGlint) * (0.90 + 0.28 * lift) * glossScale);
        lensRGB += float3(0.76, 0.95, 1.0) * (lRim * 0.24 * broadGlow * (0.75 + 0.35 * lift));
        lensRGB += float3(0.88, 0.80, 1.0) * (lRim * 0.30 * internalBounce * (0.75 + 0.35 * lift));
        lensRGB += float3(0.95, 0.98, 1.0) * (causticPool * (0.10 + 0.12 * lift) + 0.05);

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
    DisposableEffect(context, enabled) {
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

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val vals = event.values
                if (vals.size < 3) return
                val gx = vals[0]
                val gz = vals[2]
                if (baseZ.isNaN()) {
                    baseZ = gz
                } else {
                    // Ultra-slow posture adaptation so any natural holding angle stays responsive
                    baseZ = baseZ * 0.996f + gz * 0.004f
                }
                // High sensitivity so a natural 15-25 degree wrist tilt sweeps specular light across the glass!
                val rawX = (gx / 3.4f).coerceIn(-1f, 1f)
                val rawY = ((gz - baseZ) / 3.0f).coerceIn(-1f, 1f)
                smoothX += (rawX - smoothX) * 0.22f
                smoothY += (rawY - smoothY) * 0.22f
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
    hapticEnabled: Boolean = true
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
                        listOf(
                            Color(0xFF1D222D).copy(alpha = 0.88f),
                            Color(0xFF11141C).copy(alpha = 0.94f)
                        )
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

        // LAYER 3 (Over Icons, Non-Interactive): Pure Curved-Bevel Optical Specular Rim (Zero artificial stars!)
        if (dockWidthPx > 1f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val tx = (glassState?.tiltX ?: 0f).coerceIn(-1f, 1f)
                val ty = (glassState?.tiltY ?: 0f).coerceIn(-1f, 1f)
                val combinedAngleX = (tx * 0.88f + moveDir * 0.42f).coerceIn(-1f, 1f)
                val combinedAngleY = ty.coerceIn(-1f, 1f)

                // Normalize 2D tilt light direction so specular hotspots hug the exact curved perimeter smoothly
                val rawLx = combinedAngleX * 1.15f
                val rawLy = combinedAngleY * 0.90f - 0.58f
                val lNorm = kotlin.math.sqrt((rawLx * rawLx + rawLy * rawLy).toDouble()).toFloat().coerceAtLeast(0.001f)
                val lDirX = rawLx / lNorm
                val lDirY = rawLy / lNorm

                // A. Outer Floating Dock Glass Bevel: Continuous Curved Perimeter Sheen
                val dockCorner = CornerRadius(h / 2f, h / 2f)
                val dockInset = 0.55.dp.toPx()
                val dockTopLeft = Offset(dockInset, dockInset)
                val dockStrokeSize = Size((w - dockInset * 2f).coerceAtLeast(1f), (h - dockInset * 2f).coerceAtLeast(1f))

                // Subtle 360° frosted glass edge (softened when AGSL shader already draws pixel-accurate rim)
                val dockBaseAlpha = if (hasAgslBackdrop) 0.24f else 0.46f
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = dockBaseAlpha),
                            Color.White.copy(alpha = dockBaseAlpha * 0.22f),
                            Color(0xFFC8EFFF).copy(alpha = dockBaseAlpha * 0.42f)
                        ),
                        start = Offset(w * (0.5f + lDirX * 0.48f), h * (0.5f + lDirY * 0.55f)),
                        end = Offset(w * (0.5f - lDirX * 0.48f), h * (0.5f - lDirY * 0.55f))
                    ),
                    topLeft = dockTopLeft,
                    size = dockStrokeSize,
                    cornerRadius = dockCorner,
                    style = Stroke(width = 0.9.dp.toPx())
                )

                // Curved Optical Specular Glint wrapping smoothly around the dock's rounded bevel with tilt
                if (!lightweightNavAnim) {
                    val dockHotX = (w * 0.5f + lDirX * (w * 0.46f)).coerceIn(0f, w)
                    val dockHotY = (h * 0.5f + lDirY * (h * 0.52f)).coerceIn(0f, h)
                    val dockHotRadius = (w * 0.26f).coerceIn(58.dp.toPx(), 135.dp.toPx())
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = 0.62f),
                            0.35f to Color(0xFFE4F8FF).copy(alpha = 0.24f),
                            1f to Color.Transparent,
                            center = Offset(dockHotX, dockHotY),
                            radius = dockHotRadius
                        ),
                        topLeft = dockTopLeft,
                        size = dockStrokeSize,
                        cornerRadius = dockCorner,
                        style = Stroke(width = 1.25.dp.toPx())
                    )
                }

                // B. Active Liquid Glass Droplet: Seamless Curved Meniscus & Opposite Internal Bounce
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

                    // 1. Delicate base crystal rim around the curved droplet
                    val rimBaseScale = if (hasAgslBackdrop) 0.58f else 0.90f
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (0.48f + 0.32f * lift) * rimBaseScale * visAlpha),
                                Color.White.copy(alpha = (0.08f + 0.08f * lift) * rimBaseScale * visAlpha),
                                Color(0xFFD8F3FF).copy(alpha = (0.24f + 0.24f * lift) * rimBaseScale * visAlpha)
                            ),
                            start = Offset(cx + lDirX * pillW * 0.52f, cy + lDirY * pillH * 0.55f),
                            end = Offset(cx - lDirX * pillW * 0.52f, cy - lDirY * pillH * 0.55f)
                        ),
                        topLeft = topLeft,
                        size = pillSize,
                        cornerRadius = corner,
                        style = Stroke(width = (1.0f + 0.35f * lift).dp.toPx())
                    )

                    if (!lightweightNavAnim) {
                        // 2. Primary Razor-Clean Optical Specular Arc hugging the exact curved droplet perimeter!
                        val hotX = cx + lDirX * (pillW * 0.48f)
                        val hotY = cy + lDirY * (pillH * 0.50f)
                        val primaryRadius = (pillW * 0.44f).coerceAtLeast(24.dp.toPx())
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                0f to Color.White.copy(alpha = (0.82f + 0.16f * lift).coerceAtMost(0.98f) * visAlpha),
                                0.32f to Color(0xFFE8FAFF).copy(alpha = (0.36f + 0.22f * lift) * visAlpha),
                                0.72f to Color(0xFFAEEFFF).copy(alpha = (0.08f + 0.10f * lift) * visAlpha),
                                1f to Color.Transparent,
                                center = Offset(hotX, hotY),
                                radius = primaryRadius
                            ),
                            topLeft = topLeft,
                            size = pillSize,
                            cornerRadius = corner,
                            style = Stroke(width = (1.35f + 0.55f * lift).dp.toPx())
                        )

                        // 3. Soft Internal Caustic Bounce Reflection on the Exact Opposite Curved Bevel
                        val oppX = cx - lDirX * (pillW * 0.48f)
                        val oppY = cy - lDirY * (pillH * 0.50f)
                        val oppRadius = (pillW * 0.40f).coerceAtLeast(20.dp.toPx())
                        drawRoundRect(
                            brush = Brush.radialGradient(
                                0f to Color(0xFFE6DCFF).copy(alpha = (0.34f + 0.30f * lift) * visAlpha),
                                0.45f to Color(0xFFB4F2FF).copy(alpha = (0.14f + 0.16f * lift) * visAlpha),
                                1f to Color.Transparent,
                                center = Offset(oppX, oppY),
                                radius = oppRadius
                            ),
                            topLeft = topLeft,
                            size = pillSize,
                            cornerRadius = corner,
                            style = Stroke(width = (1.15f + 0.40f * lift).dp.toPx())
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
    isCreateAction: Boolean,
    lightweight: Boolean,
    navBarRootX: Float,
    onCenterXMeasured: (Float) -> Unit,
    onClick: () -> Unit,
    icon: @Composable (Boolean, Color) -> Unit
) {
    val targetTint = when {
        isUnderLens && isCreateAction && lensLift > 0.15f -> SpotifyGreen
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
