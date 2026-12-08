package com.sonify.app

import android.Manifest 
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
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
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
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
import kotlin.math.sin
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

                    SonifyRootApp(state = state, vm = vm, showLaunchSplash = false)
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
fun SonifyRootApp(state: UiState, vm: AppViewModel, showLaunchSplash: Boolean = false) {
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
    val turboPolicy by LowEndDeviceTurboBooster.policy.collectAsState()
    val smartUx by SonifySmartPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        SonifyUsabilityStore.ensureLoaded(rootContext)
        LowEndDeviceTurboBooster.ensureLoaded(rootContext)
        SonifySmartPrefsStore.ensureLoaded(rootContext)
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

    CompositionLocalProvider(LocalLayoutDirection provides appLayoutDir) {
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

                // Bottom Navigation Bar (solid readable backdrop; slides down smoothly as Mini Player expands)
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
                            .background(
                                Brush.verticalGradient(
                                    0f to SpotifyBlack.copy(alpha = 0.88f),
                                    0.22f to SpotifyBlack.copy(alpha = 0.97f),
                                    1f to SpotifyBlack
                                )
                            )
                            .navigationBarsPadding()
                    ) {
                        SpotifyBottomNavBar(
                            state = state,
                            vm = vm,
                            navBarStyle = usabilityPrefs.bottomNavBarStyle,
                            lightweightNavAnim = turboPolicy.isLowEndActive || smartUx.performanceMode != PerformanceMotionMode.FULL_60FPS,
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

                    val topCornerDp = if (p >= 0.996f) 0.dp
                    else (10f * (1f - p) + 14f * kotlin.math.sin(p * Math.PI).toFloat()).coerceAtLeast(0f).dp
                    val bottomCornerDp = if (bottomEase >= 0.996f) 0.dp
                    else (10f * (1f - bottomEase)).coerceAtLeast(0f).dp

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
                            Box(
                                modifier = Modifier
                                    .absoluteOffset { IntOffset(curX.roundToInt(), curY.roundToInt()) }
                                    .size(width = curWDp, height = curHDp)
                                    .then(if (topCornerDp > 0.2.dp || bottomCornerDp > 0.2.dp) Modifier.clip(cardShape) else Modifier)
                                    .background(
                                        if (p <= 0.005f) Brush.verticalGradient(listOf(miniBgColor, miniBgColor))
                                        else Brush.verticalGradient(
                                            listOf(
                                                androidx.compose.ui.graphics.lerp(miniBgColor, fullTopColor, p),
                                                androidx.compose.ui.graphics.lerp(miniBgColor, fullMidColor, p),
                                                androidx.compose.ui.graphics.lerp(miniBgColor, fullEndColor, p)
                                            )
                                        )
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

@Composable
private fun SpotifyBottomNavBar(
    state: UiState,
    vm: AppViewModel,
    navBarStyle: BottomNavBarStyle = BottomNavBarStyle.LIQUID_GLASS,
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
    val navScope = rememberCoroutineScope()

    var dockWidthPx by remember { mutableFloatStateOf(0f) }
    var dockHeightPx by remember { mutableFloatStateOf(0f) }
    var dockRootX by remember { mutableFloatStateOf(0f) }
    val itemCenterXs = remember { mutableStateMapOf<Int, Float>() }

    // Apple Liquid Glass live physics + angle-aware distortion & sparkle state
    var isSlidingGlass by remember { mutableStateOf(false) }
    var hoveredIdx by remember { mutableIntStateOf(-1) }
    var prevSelectedIndex by remember { mutableIntStateOf(selectedIndex) }
    var sameTabPulseTick by remember { mutableIntStateOf(0) }
    var hasInitializedLens by remember { mutableStateOf(false) }
    var touchNormX by remember { mutableFloatStateOf(0.5f) }
    var touchNormY by remember { mutableFloatStateOf(0.5f) }

    val lensCenterXAnim = remember { Animatable(0f) }
    val lensLiftAnim = remember { Animatable(0f) }      // 0f = resting frosted pill, 1f = lifted liquid crystal droplet
    val lensStretchXAnim = remember { Animatable(1f) }  // Velocity-driven horizontal liquid elongation
    val lensSquashYAnim = remember { Animatable(1f) }   // Volume-preserving vertical compression
    val lensDirAnim = remember { Animatable(0f) }       // -1f..+1f directional prismatic refraction & angle shimmer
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

    // Smooth Liquid Glass glide on tap between tabs (with mid-flight liquid stretch, optical lift & angle gleam)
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
        touchNormX = (targetX / dockWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        touchNormY = 0.35f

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

            val peakStretch = (1.14f + distFrac * 0.26f + spanSteps * 0.03f).coerceAtMost(1.38f)
            val peakSquash = (1f / (1f + (peakStretch - 1f) * 0.46f)).coerceIn(0.85f, 1f)

            launch {
                lensDirAnim.animateTo(moveDir, tween(95))
                delay(160L)
                lensDirAnim.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 320f))
            }
            launch {
                lensLiftAnim.animateTo(0.88f, tween(110))
                delay(80L)
                lensLiftAnim.animateTo(0f, spring(dampingRatio = 0.66f, stiffness = 320f))
            }
            launch {
                lensStretchXAnim.animateTo(peakStretch, tween(110))
                lensStretchXAnim.animateTo(1f, spring(dampingRatio = 0.50f, stiffness = 340f))
            }
            launch {
                lensSquashYAnim.animateTo(peakSquash, tween(110))
                lensSquashYAnim.animateTo(1f, spring(dampingRatio = 0.50f, stiffness = 340f))
            }
            lensCenterXAnim.animateTo(
                targetValue = targetX,
                animationSpec = spring(dampingRatio = 0.68f, stiffness = 340f)
            )
        }
    }

    // Tactile liquid pulse when tapping the already-active tab
    LaunchedEffect(sameTabPulseTick) {
        if (sameTabPulseTick == 0 || isSlidingGlass || lightweightNavAnim) return@LaunchedEffect
        settleJob?.cancel()
        settleJob = navScope.launch {
            launch {
                lensLiftAnim.animateTo(0.62f, tween(85))
                lensLiftAnim.animateTo(0f, spring(dampingRatio = 0.62f, stiffness = 340f))
            }
            launch {
                lensStretchXAnim.animateTo(1.12f, tween(80))
                lensStretchXAnim.animateTo(1f, spring(dampingRatio = 0.46f, stiffness = 380f))
            }
            lensSquashYAnim.animateTo(0.92f, tween(80))
            lensSquashYAnim.animateTo(1f, spring(dampingRatio = 0.46f, stiffness = 380f))
        }
    }

    // Floating Apple Liquid Glass Dock Container with Angle-Reactive Surface Sheen
    val angleShiftFrac = (touchNormX - 0.5f) * 2f // -1f..+1f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(50))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF2B2C32).copy(alpha = 0.78f),
                        Color(0xFF17171B).copy(alpha = 0.86f),
                        Color(0xFF111114).copy(alpha = 0.90f)
                    ),
                    start = Offset(
                        x = dockWidthPx.coerceAtLeast(1f) * (0.5f - angleShiftFrac * 0.42f),
                        y = 0f
                    ),
                    end = Offset(
                        x = dockWidthPx.coerceAtLeast(1f) * (0.5f + angleShiftFrac * 0.42f),
                        y = dockHeightPx.coerceAtLeast(1f)
                    )
                )
            )
            .border(
                width = 0.85.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.28f),
                        Color.White.copy(alpha = 0.06f),
                        Color(0xFF8CEBFF).copy(alpha = 0.14f)
                    ),
                    start = Offset(
                        x = dockWidthPx.coerceAtLeast(1f) * (0.25f + (touchNormX - 0.5f) * 0.5f),
                        y = 0f
                    ),
                    end = Offset(
                        x = dockWidthPx.coerceAtLeast(1f) * (0.75f + (touchNormX - 0.5f) * 0.5f),
                        y = dockHeightPx.coerceAtLeast(1f)
                    )
                ),
                shape = RoundedCornerShape(50)
            )
            .onGloballyPositioned { coords ->
                dockRootX = coords.positionInRoot().x
                dockWidthPx = coords.size.width.toFloat().coerceAtLeast(1f)
                dockHeightPx = coords.size.height.toFloat().coerceAtLeast(1f)
            }
            .pointerInput(navSpecs.size, lightweightNavAnim, isRtl) {
                val slop = (viewConfiguration.touchSlop * 0.55f).coerceAtLeast(9f)
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val startX = down.position.x.coerceIn(0f, dockWidthPx.coerceAtLeast(1f))
                    val startY = down.position.y
                    touchNormX = (startX / dockWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                    touchNormY = (startY / dockHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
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
                                val count = specs.size
                                val releaseX = change.position.x.coerceIn(0f, dockWidthPx.coerceAtLeast(1f))
                                touchNormX = (releaseX / dockWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                touchNormY = (change.position.y / dockHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                                val projectedX = (releaseX + smoothedVelX * 0.045f).coerceIn(0f, dockWidthPx.coerceAtLeast(1f))
                                val targetIdx = nearestIndexForX(projectedX, count)
                                val targetCenter = centerXFor(targetIdx, count)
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
                                                dampingRatio = if (lightweightNavAnim) 0.85f else 0.58f,
                                                stiffness = 380f
                                            )
                                        )
                                    }
                                    launch {
                                        lensStretchXAnim.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(dampingRatio = 0.48f, stiffness = 360f)
                                        )
                                    }
                                    launch {
                                        lensSquashYAnim.animateTo(
                                            targetValue = 1f,
                                            animationSpec = spring(dampingRatio = 0.48f, stiffness = 360f)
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
                                        animationSpec = spring(dampingRatio = 0.66f, stiffness = 340f)
                                    )
                                }
                            }
                            break
                        }

                        val curX = change.position.x.coerceIn(0f, dockWidthPx.coerceAtLeast(1f))
                        val curY = change.position.y
                        touchNormX = (curX / dockWidthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        touchNormY = (curY / dockHeightPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val dxFromStart = curX - startX
                        val dyFromStart = curY - startY

                        if (!activeSlide) {
                            if (abs(dxFromStart) > slop && abs(dxFromStart) >= abs(dyFromStart) * 0.80f) {
                                activeSlide = true
                                change.consume()
                                settleJob?.cancel()
                                isSlidingGlass = true
                                val specs = latestNavSpecs
                                val count = specs.size
                                val halfPill = (dockWidthPx / count.coerceAtLeast(1).toFloat()) * 0.46f
                                val clampedX = curX.coerceIn(halfPill, (dockWidthPx - halfPill).coerceAtLeast(halfPill))
                                lastHover = nearestIndexForX(clampedX, count)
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
                                            animationSpec = spring(dampingRatio = 0.65f, stiffness = 460f)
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
                            val count = specs.size
                            val halfPill = (dockWidthPx / count.coerceAtLeast(1).toFloat()) * 0.46f
                            val minX = halfPill
                            val maxX = (dockWidthPx - halfPill).coerceAtLeast(halfPill)
                            val targetLensX = when {
                                curX < minX -> minX - (minX - curX) * 0.18f
                                curX > maxX -> maxX + (curX - maxX) * 0.18f
                                else -> curX
                            }

                            val newHover = nearestIndexForX(curX, count)
                            if (newHover != lastHover) {
                                lastHover = newHover
                                hoveredIdx = newHover
                                if (latestHapticEnabled) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }

                            val velNorm = (abs(smoothedVelX) / 2100f).coerceIn(0f, 1f)
                            val targetStretchX = 1f + velNorm * 0.30f
                            val targetSquashY = 1f / (1f + velNorm * 0.15f)
                            val targetDir = (smoothedVelX / 1100f).coerceIn(-1f, 1f)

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
        val count = navSpecs.size.coerceAtLeast(1)
        val visAlpha = lensVisibleAnim.value.coerceIn(0f, 1f)
        val liveCenterX = if (hasInitializedLens || isSlidingGlass) lensCenterXAnim.value
        else if (selectedIndex in navSpecs.indices) centerXFor(selectedIndex, count)
        else -1000f
        val lift = lensLiftAnim.value.coerceIn(0f, 1.25f)
        val stretchX = lensStretchXAnim.value.coerceIn(0.85f, 1.44f)
        val squashY = lensSquashYAnim.value.coerceIn(0.78f, 1.22f)
        val moveDir = lensDirAnim.value.coerceIn(-1f, 1f)

        // LAYER 1 (Behind Icons): Curved Liquid Bulge Distortion, Internal Caustic Waves & Prismatic Dispersion
        if (visAlpha > 0.01f && dockWidthPx > 1f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val h = size.height
                val slotW = size.width / count.toFloat()
                val baseW = (slotW - 8.dp.toPx()).coerceIn(60.dp.toPx(), 108.dp.toPx())
                val baseH = (h - 8.dp.toPx()).coerceAtLeast(38.dp.toPx())

                val pillW = (baseW * (1f + 0.11f * lift) * stretchX).coerceAtMost(size.width - 4.dp.toPx())
                val pillH = (baseH * (1f + 0.09f * lift) * squashY).coerceAtMost(h - 2.dp.toPx())
                val cx = liveCenterX.coerceIn(pillW / 2f + 2.dp.toPx(), (size.width - pillW / 2f - 2.dp.toPx()).coerceAtLeast(pillW / 2f))
                val cy = h / 2f
                val topLeft = Offset(cx - pillW / 2f, cy - pillH / 2f)
                val pillSize = Size(pillW, pillH)
                val corner = CornerRadius(pillH / 2f, pillH / 2f)

                // Angle-dependent light vector from touch position & directional tilt
                val angleFactor = (moveDir * 0.7f + (touchNormX - 0.5f) * 1.1f).coerceIn(-1f, 1f)
                val tiltAngleRad = angleFactor * 0.52f + (touchNormY - 0.5f) * 0.25f
                val lightDx = sin(tiltAngleRad) * pillW * 0.36f
                val lightDy = -cos(tiltAngleRad) * pillH * 0.32f

                // Soft under-droplet lift shadow
                if (!lightweightNavAnim && lift > 0.02f) {
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.36f * lift * visAlpha),
                        topLeft = Offset(topLeft.x - moveDir * 2.dp.toPx() * lift, topLeft.y + 3.5.dp.toPx() * lift),
                        size = pillSize,
                        cornerRadius = corner
                    )
                }

                // Translucent liquid crystal body with angle-steered radial light pocket
                val topFillAlpha = (0.15f + 0.15f * lift) * visAlpha
                val midFillAlpha = (0.07f + 0.06f * lift) * visAlpha
                val botFillAlpha = (0.12f + 0.09f * lift) * visAlpha
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = topFillAlpha),
                        0.48f to Color.White.copy(alpha = midFillAlpha),
                        1f to Color.White.copy(alpha = botFillAlpha),
                        startY = topLeft.y,
                        endY = topLeft.y + pillH
                    ),
                    topLeft = topLeft,
                    size = pillSize,
                    cornerRadius = corner
                )

                if (!lightweightNavAnim) {
                    // Convex lens inner focal pocket that shifts with angle & swipe direction
                    val focalCenter = Offset(
                        x = (cx + lightDx * 0.55f).coerceIn(topLeft.x + 8.dp.toPx(), topLeft.x + pillW - 8.dp.toPx()),
                        y = (cy + lightDy * 0.35f).coerceIn(topLeft.y + 6.dp.toPx(), topLeft.y + pillH - 6.dp.toPx())
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (0.12f + 0.14f * lift) * visAlpha),
                                Color(0xFF9DF2FF).copy(alpha = (0.04f + 0.06f * abs(angleFactor)) * visAlpha),
                                Color.Transparent
                            ),
                            center = focalCenter,
                            radius = pillW * 0.52f
                        ),
                        radius = pillW * 0.52f,
                        center = focalCenter
                    )

                    // Curved liquid distortion wave across the inner glass thickness
                    val warpAmp = (1.4.dp.toPx() + 2.4.dp.toPx() * lift + 1.8.dp.toPx() * abs(moveDir)) * visAlpha
                    if (warpAmp > 0.25f) {
                        val wavePath = Path().apply {
                            val steps = 16
                            for (sIdx in 0..steps) {
                                val t = sIdx.toFloat() / steps.toFloat()
                                val wx = topLeft.x + 8.dp.toPx() + (pillW - 16.dp.toPx()) * t
                                val wy = cy + sin((t - 0.5f) * PI * 2.0 + angleFactor * 1.4).toFloat() * warpAmp
                                if (sIdx == 0) moveTo(wx, wy) else lineTo(wx, wy)
                            }
                        }
                        drawPath(
                            path = wavePath,
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xFFC8A2FF).copy(alpha = 0.16f * visAlpha),
                                    Color.White.copy(alpha = (0.18f + 0.16f * lift) * visAlpha),
                                    Color(0xFF7CE8FF).copy(alpha = 0.20f * visAlpha)
                                ),
                                startX = topLeft.x,
                                endX = topLeft.x + pillW
                            ),
                            style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }

                // Chromatic Prismatic Edge Refraction (angle-weighted cyan & violet dispersion)
                if (!lightweightNavAnim && (lift > 0.03f || abs(angleFactor) > 0.08f)) {
                    val prismStrength = ((0.38f * lift) + (0.20f * abs(angleFactor))).coerceIn(0f, 0.48f) * visAlpha
                    val dispShift = (1.1.dp.toPx() + 1.4.dp.toPx() * abs(angleFactor))
                    val sign = if (abs(angleFactor) > 0.04f) (if (angleFactor >= 0f) 1f else -1f) else 1f
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = if (sign >= 0f) listOf(Color.Transparent, Color(0xFF7CE8FF).copy(alpha = prismStrength))
                            else listOf(Color(0xFF7CE8FF).copy(alpha = prismStrength), Color.Transparent),
                            startX = topLeft.x,
                            endX = topLeft.x + pillW
                        ),
                        topLeft = Offset(topLeft.x + sign * dispShift, topLeft.y),
                        size = pillSize,
                        cornerRadius = corner,
                        style = Stroke(width = 1.3.dp.toPx())
                    )
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = if (sign >= 0f) listOf(Color(0xFFC8A2FF).copy(alpha = prismStrength * 0.88f), Color.Transparent)
                            else listOf(Color.Transparent, Color(0xFFC8A2FF).copy(alpha = prismStrength * 0.88f)),
                            startX = topLeft.x,
                            endX = topLeft.x + pillW
                        ),
                        topLeft = Offset(topLeft.x - sign * dispShift, topLeft.y),
                        size = pillSize,
                        cornerRadius = corner,
                        style = Stroke(width = 1.15.dp.toPx())
                    )
                }
            }
        }

        // LAYER 2: 4 Navigation Icons with Convex Bulge Warping & Angle-Aware Micro-Deflection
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

        // LAYER 3 (Over Icons, Non-Interactive): Angle-Responsive Meniscus Sheen & Specular Sparkle Glints
        if (visAlpha > 0.01f && dockWidthPx > 1f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val h = size.height
                val slotW = size.width / count.toFloat()
                val baseW = (slotW - 8.dp.toPx()).coerceIn(60.dp.toPx(), 108.dp.toPx())
                val baseH = (h - 8.dp.toPx()).coerceAtLeast(38.dp.toPx())

                val pillW = (baseW * (1f + 0.11f * lift) * stretchX).coerceAtMost(size.width - 4.dp.toPx())
                val pillH = (baseH * (1f + 0.09f * lift) * squashY).coerceAtMost(h - 2.dp.toPx())
                val cx = liveCenterX.coerceIn(pillW / 2f + 2.dp.toPx(), (size.width - pillW / 2f - 2.dp.toPx()).coerceAtLeast(pillW / 2f))
                val cy = h / 2f
                val topLeft = Offset(cx - pillW / 2f, cy - pillH / 2f)
                val pillSize = Size(pillW, pillH)
                val corner = CornerRadius(pillH / 2f, pillH / 2f)

                val angleFactor = (moveDir * 0.7f + (touchNormX - 0.5f) * 1.1f).coerceIn(-1f, 1f)
                val glintShiftX = angleFactor * pillW * 0.22f
                val glintCenterX = (cx + glintShiftX).coerceIn(topLeft.x + 10.dp.toPx(), topLeft.x + pillW - 10.dp.toPx())

                // Reflective liquid glass rim
                val topRimAlpha = (0.28f + 0.40f * lift) * visAlpha
                val midRimAlpha = (0.07f + 0.11f * lift) * visAlpha
                val botRimAlpha = (0.15f + 0.25f * lift) * visAlpha
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = topRimAlpha),
                        0.45f to Color.White.copy(alpha = midRimAlpha),
                        1f to Color.White.copy(alpha = botRimAlpha),
                        startY = topLeft.y,
                        endY = topLeft.y + pillH
                    ),
                    topLeft = topLeft,
                    size = pillSize,
                    cornerRadius = corner,
                    style = Stroke(width = (1.0f + 0.45f * lift).dp.toPx())
                )

                if (!lightweightNavAnim) {
                    // Angle-steered top meniscus highlight
                    val glintHalfW = pillW * 0.34f
                    val topY = topLeft.y + 1.6.dp.toPx()
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = (0.32f + 0.46f * lift) * visAlpha),
                                Color.Transparent
                            ),
                            startX = glintCenterX - glintHalfW,
                            endX = glintCenterX + glintHalfW
                        ),
                        start = Offset(glintCenterX - glintHalfW, topY),
                        end = Offset(glintCenterX + glintHalfW, topY),
                        strokeWidth = (1.35f + 0.85f * lift).dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // Diagonal liquid specular streak sweeping across the glass dome by angle
                    val streakStart = Offset(
                        x = (glintCenterX - pillW * 0.14f).coerceIn(topLeft.x + 6.dp.toPx(), topLeft.x + pillW - 6.dp.toPx()),
                        y = topLeft.y + 3.dp.toPx()
                    )
                    val streakEnd = Offset(
                        x = (glintCenterX + pillW * 0.14f + angleFactor * 5.dp.toPx()).coerceIn(topLeft.x + 6.dp.toPx(), topLeft.x + pillW - 6.dp.toPx()),
                        y = topLeft.y + pillH - 3.dp.toPx()
                    )
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = (0.14f + 0.24f * lift) * visAlpha),
                                Color.White.copy(alpha = (0.04f + 0.08f * lift) * visAlpha),
                                Color.Transparent
                            ),
                            start = streakStart,
                            end = streakEnd
                        ),
                        start = streakStart,
                        end = streakEnd,
                        strokeWidth = (2.2f + 1.4f * lift).dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    // Crisp 4-point angle-reactive sparkle glints on the glass surface
                    val sparkleIntensity = ((0.22f + 0.65f * lift + 0.35f * abs(angleFactor)).coerceIn(0f, 1f)) * visAlpha
                    if (sparkleIntensity > 0.04f) {
                        val s1X: Float = (glintCenterX - angleFactor * pillW * 0.10f)
                            .coerceIn(topLeft.x + 8.dp.toPx(), topLeft.x + pillW - 8.dp.toPx())
                        val s1Y: Float = topLeft.y + pillH * (0.24f + (touchNormY - 0.5f) * 0.12f)
                        val s1Pos = Offset(s1X, s1Y)
                        val r1: Float = (2.8.dp.toPx() + 2.4.dp.toPx() * lift) * (0.65f + 0.35f * abs(cos(angleFactor * 2.2f)))
                        drawLine(
                            color = Color.White.copy(alpha = sparkleIntensity * 0.92f),
                            start = Offset(s1Pos.x - r1, s1Pos.y),
                            end = Offset(s1Pos.x + r1, s1Pos.y),
                            strokeWidth = 1.25.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = Color.White.copy(alpha = sparkleIntensity * 0.92f),
                            start = Offset(s1Pos.x, s1Pos.y - r1),
                            end = Offset(s1Pos.x, s1Pos.y + r1),
                            strokeWidth = 1.25.dp.toPx(),
                            cap = StrokeCap.Round
                        )

                        val s2X: Float = (cx - glintShiftX * 0.75f)
                            .coerceIn(topLeft.x + 10.dp.toPx(), topLeft.x + pillW - 10.dp.toPx())
                        val s2Y: Float = topLeft.y + pillH * 0.72f
                        val s2Pos = Offset(s2X, s2Y)
                        val r2: Float = (1.8.dp.toPx() + 1.5.dp.toPx() * lift) * abs(sin(angleFactor * 2.6f + 0.7f))
                        if (r2 > 0.5f) {
                            drawCircle(
                                color = Color(0xFFD8FBFF).copy(alpha = sparkleIntensity * 0.85f),
                                radius = r2,
                                center = s2Pos
                            )
                        }
                    }

                    // Lower refracted caustic reflection when lifted
                    if (lift > 0.05f) {
                        val botCenterX = cx - glintShiftX * 0.65f
                        val botHalfW = pillW * 0.26f
                        val botY = topLeft.y + pillH - 1.6.dp.toPx()
                        drawLine(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = 0.28f * lift * visAlpha),
                                    Color.Transparent
                                ),
                                startX = botCenterX - botHalfW,
                                endX = botCenterX + botHalfW
                            ),
                            start = Offset(botCenterX - botHalfW, botY),
                            end = Offset(botCenterX + botHalfW, botY),
                            strokeWidth = 1.2.dp.toPx(),
                            cap = StrokeCap.Round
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

    // Non-linear convex glass bulge warp + angle-driven refraction deflection
    val clampedLift = lensLift.coerceIn(0f, 1.25f)
    val bulgeFactor = (lensProximity * lensProximity * (3f - 2f * lensProximity)).coerceIn(0f, 1f)
    val targetScaleX = if (lightweight) {
        if (isUnderLens) 1.04f else 1f
    } else {
        1f + (0.045f + 0.16f * clampedLift) * bulgeFactor
    }
    val targetScaleY = if (lightweight) {
        if (isUnderLens) 1.04f else 1f
    } else {
        1f + (0.03f + 0.11f * clampedLift) * bulgeFactor - (0.03f * abs(moveDir) * bulgeFactor)
    }
    val targetRefractX = if (lightweight) 0f else {
        (-signedLensOffset * 3.8f * bulgeFactor + moveDir * 2.2f * bulgeFactor)
    }
    val targetWarpTilt = if (lightweight) 0f else {
        (-signedLensOffset * 6.5f * bulgeFactor + moveDir * 4.5f * bulgeFactor)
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
                    val lblSc = 1f + (0.02f + 0.05f * lensLift.coerceIn(0f, 1f)) * lensProximity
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
