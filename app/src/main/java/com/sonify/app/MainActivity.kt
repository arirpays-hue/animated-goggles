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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay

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
    LaunchedEffect(Unit) { SonifyUsabilityStore.ensureLoaded(rootContext) }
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

    CompositionLocalProvider(LocalLayoutDirection provides if (isEn) LayoutDirection.Ltr else LayoutDirection.Rtl) {
        SonifyTheme {
            Box(modifier = Modifier.fillMaxSize().background(SpotifyBlack)) {

                // Mount hidden WebView host ONLY when WebEngine is actually active AND no visible surface
                // (NowPlaying, FloatingMiniPlayer, or SongSamplesScreen) owns the WebView —
                // eliminates 60MB+ cold-start RAM waste AND prevents WebView reparenting fights!
                val otherSurfaceOwnsWebView = (state.samplesFeed != null) ||
                    (state.isVideoMode && !state.settings.offlineMode && (state.showNowPlaying || !state.showSettings))
                if (state.isUsingWebEngine && !otherSurfaceOwnsWebView) {
                    AndroidView(
                        factory = { ctx -> FrameLayout(ctx).also { vm.audioEngine.attachWebView(it) } },
                        update = { vm.audioEngine.attachWebView(it) },
                        modifier = Modifier.size(240.dp).alpha(0.005f)
                    )
                }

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

                if (!state.showSettings && !state.showNowPlaying && state.samplesFeed == null) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.35f to SpotifyBlack.copy(alpha = 0.92f),
                                    1f to SpotifyBlack
                                )
                            )
                            .navigationBarsPadding()
                    ) {
                        if (state.currentTrack != null) {
                            FloatingMiniPlayer(state = state, vm = vm)
                        }
                        SpotifyBottomNavBar(state = state, vm = vm)
                    }
                }

                AnimatedVisibility(
                    visible = state.showNowPlaying && state.currentTrack != null,
                    enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut()
                ) {
                    NowPlayingScreen(state = state, vm = vm)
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

@Composable
private fun SpotifyBottomNavBar(state: UiState, vm: AppViewModel) {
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
            onClick = { vm.selectTab(MainTab.HOME) }
        ) { sel, tint -> SpotifyNavHomeIcon(sel, tint, size = 23.dp) }

        NavItemBox(
            label = str.search,
            selected = isTopLevel && state.selectedTab == MainTab.SEARCH,
            onClick = { vm.selectTab(MainTab.SEARCH) }
        ) { sel, tint -> SpotifyNavSearchIcon(sel, tint, size = 23.dp) }

        NavItemBox(
            label = str.yourLibrary,
            selected = isTopLevel && state.selectedTab == MainTab.LIBRARY,
            onClick = { vm.selectTab(MainTab.LIBRARY) }
        ) { sel, tint -> SpotifyNavLibraryIcon(sel, tint, size = 23.dp) }

        if (state.settings.showCreateNavButton) {
            NavItemBox(
                label = str.create,
                selected = state.showCreateSheet,
                onClick = { vm.setShowCreateSheet(true) }
            ) { _, tint -> SpotifyNavCreateIcon(tint, size = 23.dp) }
        }
    }
}

@Composable
private fun NavItemBox(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Boolean, Color) -> Unit
) {
    val tint = if (selected) SpotifyWhite else SpotifySubtle
    Column(
        modifier = Modifier.spotifyPressClickable(pressedScale = 0.90f, onClick = onClick).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        icon(selected, tint)
        Spacer(Modifier.height(4.dp))
        Text(label, color = tint, fontSize = 10.5.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}
