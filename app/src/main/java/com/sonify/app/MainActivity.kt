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
import androidx.compose.foundation.background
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
                            lightweightNavAnim = turboPolicy.isLowEndActive || smartUx.performanceMode != PerformanceMotionMode.FULL_60FPS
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

@Composable
private fun SpotifyBottomNavBar(
    state: UiState,
    vm: AppViewModel,
    lightweightNavAnim: Boolean = false
) {
    val str = state.strings
    val isTopLevel = state.openedPlaylist == null &&
        state.openedArtist == null &&
        state.openedCategoryHub == null &&
        state.openedLiveEvent == null

    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically
    ) {
        NavItemBox(
            label = str.home,
            selected = isTopLevel && state.selectedTab == MainTab.HOME,
            animStyle = BottomNavAnimStyle.HOME_BOUNCE,
            lightweight = lightweightNavAnim,
            onClick = { vm.selectTab(MainTab.HOME) }
        ) { sel, tint -> SpotifyNavHomeIcon(sel, tint, size = 23.dp) }

        NavItemBox(
            label = str.search,
            selected = isTopLevel && state.selectedTab == MainTab.SEARCH,
            animStyle = BottomNavAnimStyle.SEARCH_TILT,
            lightweight = lightweightNavAnim,
            onClick = { vm.selectTab(MainTab.SEARCH) }
        ) { sel, tint -> SpotifyNavSearchIcon(sel, tint, size = 23.dp) }

        NavItemBox(
            label = str.yourLibrary,
            selected = isTopLevel && state.selectedTab == MainTab.LIBRARY,
            animStyle = BottomNavAnimStyle.LIBRARY_SWAY,
            lightweight = lightweightNavAnim,
            onClick = { vm.selectTab(MainTab.LIBRARY) }
        ) { sel, tint -> SpotifyNavLibraryIcon(sel, tint, size = 23.dp) }

        if (state.settings.showCreateNavButton) {
            NavItemBox(
                label = str.create,
                selected = state.showCreateSheet,
                animStyle = BottomNavAnimStyle.CREATE_SPIN,
                lightweight = lightweightNavAnim,
                onClick = { vm.setShowCreateSheet(true) }
            ) { _, tint -> SpotifyNavCreateIcon(tint, size = 23.dp) }
        }
    }
}

@Composable
private fun NavItemBox(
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
        label = "nav_tint"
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
            label,
            color = tint,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
