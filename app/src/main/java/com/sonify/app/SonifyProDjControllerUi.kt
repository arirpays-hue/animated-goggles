package com.sonify.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.provider.OpenableColumns
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// =========================================================================
// פלטת חומרה מקצועית (Pioneer DDJ-FLX10 / CDJ-3000 Obsidian + Neon Cyan/Magenta)
// =========================================================================

private val DjObsidian = Color(0xFF070A0F)
private val DjChassis = Color(0xFF10151F)
private val DjPanel = Color(0xFF161D2B)
private val DjBorder = Color(0xFF263248)
private val DeckACyan = Color(0xFF00E5FF)
private val DeckBMagenta = Color(0xFFFF2E93)
private val DjAmber = Color(0xFFFFB020)
private val DjGreen = omniBeatGlassSafeColor(Color(0xFF22C55E))
private val DjRed = Color(0xFFFF3B30)
private val DjViolet = Color(0xFF8B5CF6)

private val HotCuePalette = listOf(
    Color(0xFFFF3B30), Color(0xFFFF9500), Color(0xFFFFCC00), omniBeatGlassSafeColor(Color(0xFF34C759)),
    Color(0xFF00E5FF), Color(0xFF3B82F6), Color(0xFFA855F7), Color(0xFFFF2E93)
)

private enum class DjConsoleTab(val shortEn: String, val labelHe: String, val labelEn: String) {
    DECKS("DECKS", "פלטות", "DECKS"),
    MIXER_EQ("MIX", "מיקסר & EQ", "MIXER"),
    PADS("PADS", "פדים (9)", "PADS"),
    FX_XY("FX", "אפקטים (20)", "FX XY"),
    STEMS("STEMS", "Stems", "STEMS"),
    DRUMS("DRUMS", "יוצר מקצבים", "BEAT MAKER"),
    LOOPER("LOOP", "לופר חי", "LIVE LOOP"),
    SAMPLER("SAMP", "סאמפלר", "SAMPLER"),
    SFX_STORE("SFX+", "חנות אפקטים", "SFX STORE")
}

// =========================================================================
// 1. כפתור כניסה לתפריט ה-+ (CreateHubSheet)
// =========================================================================

@Composable
fun SonifyCreateHubProDjButton(
    isEn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = Color.Transparent
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(listOf(Color(0xFF0D2238), Color(0xFF1A1432), Color(0xFF30112A))),
                    shape = RoundedCornerShape(18.dp)
                )
                .border(
                    width = 1.dp,
                    brush = Brush.horizontalGradient(listOf(DeckACyan.copy(alpha = 0.7f), DeckBMagenta.copy(alpha = 0.7f))),
                    shape = RoundedCornerShape(18.dp)
                )
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Brush.sweepGradient(listOf(DeckACyan, DjViolet, DeckBMagenta, DeckACyan))),
                    contentAlignment = Alignment.Center
                ) {
                    Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(DjChassis), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Album, contentDescription = null, tint = DeckACyan, modifier = Modifier.size(24.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (isEn) "Pro DJ Controller" else "קונטרולר DJ מקצועי",
                            color = Color.White,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Surface(color = DeckACyan.copy(alpha = 0.22f), shape = RoundedCornerShape(6.dp)) {
                            Text("PRO v5", color = DeckACyan, fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                    Text(
                        text = if (isEn) "Real Vinyl Scratch • 20 Dual-Chain FX • 6-Layer Online Beat Maker • Live Looper • Stems • WAV REC"
                        else "שריטת ויניל • 20 אפקטים כפולים • יוצר מקצבים 6 שכבות אונליין • לופר חי • Stems • WAV REC",
                        color = Color(0xFFB4C0D4),
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.7f))
            }
        }
    }
}

// =========================================================================
// 2. מסך הקונטרולר המלא (True Immersive Landscape Club + 3-Layout Portrait!)
// =========================================================================

@Composable
fun SonifyProDjControllerOverlay(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? Activity
    val isEn = state.strings.isEn
    val config = LocalConfiguration.current
    val isLandscape = config.screenWidthDp > config.screenHeightDp

    val controller = remember { ProDjConsoleController(context) }
    val deckAState by controller.deckA.state.collectAsState()
    val deckBState by controller.deckB.state.collectAsState()
    val mixerState by controller.mixer.collectAsState()
    val drumState by controller.drumSequencer.state.collectAsState()
    val drumBrowserState by controller.drumSampleBrowser.state.collectAsState()
    val looperSlots by controller.liveLooper.slots.collectAsState()
    val sfxState by controller.sfxStore.state.collectAsState()
    val crateItems by controller.crate.collectAsState()
    val isLoadingCrate by controller.isLoadingCrate.collectAsState()

    var activeTab by remember { mutableStateOf(DjConsoleTab.DECKS) }
    var portraitLayout by remember { mutableStateOf(DjPortraitLayout.FOCUS_SINGLE) }
    var focusedDeckId by remember { mutableStateOf(DjDeckId.A) }
    var crateTargetDeck by remember { mutableStateOf<DjDeckId?>(null) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var landscapeLocked by remember { mutableStateOf(false) }
    var cueDeleteModeA by remember { mutableStateOf(false) }
    var cueDeleteModeB by remember { mutableStateOf(false) }
    var pendingExternalDeck by remember { mutableStateOf(DjDeckId.A) }
    var assignPadTargetSfx by remember { mutableStateOf<OnlineSfxResult?>(null) }
    var drumSoundPickerLaneIdx by remember { mutableStateOf<Int?>(null) }
    var pendingLocalDrumLane by remember { mutableStateOf(0) }

    val externalAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = queryUriDisplayName(context, uri) ?: "Audio Track"
            controller.loadExternalAudioUri(pendingExternalDeck, uri, name)
            crateTargetDeck = null
        }
    }

    val localSfxImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = queryUriDisplayName(context, uri) ?: "Custom SFX"
            controller.sfxStore.importLocalSfxUri(uri, name)
        }
    }

    val localDrumLaneImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = queryUriDisplayName(context, uri) ?: "Drum Sample"
            controller.drumSampleBrowser.importLocalDrumSample(uri, name, pendingLocalDrumLane, controller.drumSequencer)
            drumSoundPickerLaneIdx = null
        }
    }

    // Immersive full-screen system bar hiding in Landscape so 100% of screen height goes to DJ controls!
    DisposableEffect(isLandscape) {
        val win = activity?.window
        if (win != null) {
            val insetsCtrl = WindowCompat.getInsetsController(win, view)
            if (isLandscape) {
                insetsCtrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                insetsCtrl.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                insetsCtrl.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            activity?.window?.let { win2 ->
                WindowCompat.getInsetsController(win2, view).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(Unit) {
        dispatchMediaPause(context)
        val win = activity?.window
        win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prevOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        val preload = SonifyProDjBridge.consumeInitialTrack() ?: state.currentTrack
        controller.refreshCrate(uiState = state, preloadTrack = preload)

        onDispose {
            win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = prevOrientation
            controller.release()
        }
    }

    LaunchedEffect(mixerState.statusBanner) {
        val msg = mixerState.statusBanner ?: return@LaunchedEffect
        vm.notifyStatus(msg)
        controller.clearStatusBanner()
    }

    // Auto-populate SFX Store with popular DJ SFX on first visit
    LaunchedEffect(activeTab) {
        if (activeTab == DjConsoleTab.SFX_STORE && sfxState.results.isEmpty() && !sfxState.isSearching) {
            controller.sfxStore.searchOnline("dj airhorn")
        }
    }

    val rootInsetsMod = if (isLandscape) {
        Modifier.displayCutoutPadding()
    } else {
        Modifier.statusBarsPadding().navigationBarsPadding()
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(DjObsidian, DjChassis, DjObsidian)))
                .then(rootInsetsMod)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // --- שורה עליונה (מאוחדת ודקה ב-Landscape כדי לחסוך 45dp של גובה!) ---
                if (isLandscape) {
                    LandscapeUnifiedTopBar(
                        mixer = mixerState,
                        deckA = deckAState,
                        deckB = deckBState,
                        activeTab = activeTab,
                        drumsPlaying = drumState.isPlaying,
                        isLandscapeLocked = landscapeLocked,
                        crateCount = crateItems.size,
                        onSelectTab = { activeTab = it },
                        onToggleRecord = { controller.toggleRecording() },
                        onToggleAutoMix = { controller.toggleAutoMix() },
                        onOpenCrate = { crateTargetDeck = focusedDeckId },
                        onToggleOrientation = {
                            landscapeLocked = !landscapeLocked
                            activity?.requestedOrientation = if (landscapeLocked) {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                            }
                        },
                        onOpenSettings = { showSettingsDialog = true },
                        onExit = onDismiss
                    )
                } else {
                    ProDjTopCommandBar(
                        mixer = mixerState,
                        deckA = deckAState,
                        deckB = deckBState,
                        isLandscapeLocked = landscapeLocked,
                        portraitLayout = portraitLayout,
                        crateCount = crateItems.size,
                        isEn = isEn,
                        onToggleRecord = { controller.toggleRecording() },
                        onToggleAutoMix = { controller.toggleAutoMix() },
                        onCyclePortraitLayout = {
                            val all = DjPortraitLayout.entries
                            portraitLayout = all[(all.indexOf(portraitLayout) + 1) % all.size]
                            vm.notifyStatus(
                                if (isEn) "Portrait layout: ${portraitLayout.labelEn}"
                                else "תצוגת מסך מאונך: ${portraitLayout.labelHe}"
                            )
                        },
                        onOpenCrate = { crateTargetDeck = focusedDeckId },
                        onToggleOrientation = {
                            landscapeLocked = !landscapeLocked
                            activity?.requestedOrientation = if (landscapeLocked) {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                            }
                        },
                        onOpenSettings = { showSettingsDialog = true },
                        onExit = onDismiss
                    )
                }

                // --- גלי RGB כפולים מסונכרנים + זום (1x/2x/4x) + מד פאזה ---
                DualStackedRgbWaveforms(
                    deckA = deckAState,
                    deckB = deckBState,
                    zoom = mixerState.waveformZoom,
                    onCycleZoom = { controller.cycleWaveformZoom() },
                    onScrubA = { controller.deckA.seekToFraction(it) },
                    onScrubB = { controller.deckB.seekToFraction(it) },
                    onOpenCrateA = { crateTargetDeck = DjDeckId.A },
                    onOpenCrateB = { crateTargetDeck = DjDeckId.B },
                    compact = isLandscape
                )

                // --- סרגל לשוניות (מוצג כאן רק במאונך — ב-Landscape הוא כבר משולב בשורה העליונה!) ---
                if (!isLandscape) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0C1018))
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DjConsoleTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            val activeCol = when {
                                tab == DjConsoleTab.DRUMS && drumState.isPlaying -> DjGreen
                                tab == DjConsoleTab.SFX_STORE -> DjAmber
                                else -> DeckACyan
                            }
                            Surface(
                                onClick = { activeTab = tab },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) activeCol.copy(alpha = 0.22f) else DjPanel,
                                border = BorderStroke(1.dp, if (selected) activeCol else DjBorder)
                            ) {
                                Text(
                                    text = if (isEn) tab.labelEn else tab.labelHe,
                                    color = if (selected) activeCol else Color(0xFFAAB6C8),
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // --- אזור העבודה הראשי (100% מלא ב-Landscape, ללא שום דחיסה!) ---
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        DjConsoleTab.DECKS -> {
                            if (isLandscape) {
                                // TRUE ZERO-SCROLL PIONEER DDJ-FLX10 HARDWARE LANDSCAPE CONSOLE!
                                LandscapeProClubConsole(
                                    controller = controller,
                                    deckA = deckAState,
                                    deckB = deckBState,
                                    mixer = mixerState,
                                    isEn = isEn,
                                    onLoadDeck = { crateTargetDeck = it }
                                )
                            } else {
                                when (portraitLayout) {
                                    DjPortraitLayout.FOCUS_SINGLE -> {
                                        PortraitFocusDeckConsole(
                                            controller = controller,
                                            deckA = deckAState,
                                            deckB = deckBState,
                                            mixer = mixerState,
                                            focusedDeckId = focusedDeckId,
                                            onSelectFocusedDeck = { focusedDeckId = it },
                                            isEn = isEn,
                                            onLoadDeck = { crateTargetDeck = it }
                                        )
                                    }
                                    DjPortraitLayout.STACKED_VERTICAL -> {
                                        PortraitStackedDecksConsole(controller, deckAState, deckBState, isEn) { crateTargetDeck = it }
                                    }
                                    DjPortraitLayout.DUAL_COMPACT -> {
                                        PortraitDualColumnConsole(controller, deckAState, deckBState, isEn) { crateTargetDeck = it }
                                    }
                                }
                            }
                        }
                        DjConsoleTab.MIXER_EQ -> {
                            ProDjFullMixerAndEqPanel(controller, deckAState, deckBState, mixerState, isLandscape, isEn)
                        }
                        DjConsoleTab.PADS -> {
                            ProDjDualPadsAndLoopsPanel(
                                deckACtrl = controller.deckA,
                                deckBCtrl = controller.deckB,
                                deckA = deckAState,
                                deckB = deckBState,
                                focusedDeckId = focusedDeckId,
                                onSelectFocusedDeck = { focusedDeckId = it },
                                isPortrait = !isLandscape,
                                deleteModeA = cueDeleteModeA,
                                deleteModeB = cueDeleteModeB,
                                onToggleDeleteA = { cueDeleteModeA = !cueDeleteModeA },
                                onToggleDeleteB = { cueDeleteModeB = !cueDeleteModeB },
                                sampler = controller.sampler,
                                mixer = mixerState,
                                onToggleSamplerBank = { controller.toggleSamplerBank() },
                                isEn = isEn
                            )
                        }
                        DjConsoleTab.FX_XY -> {
                            ProDjDualFxAndXyPanel(controller.deckA, controller.deckB, deckAState, deckBState, isLandscape, isEn)
                        }
                        DjConsoleTab.STEMS -> {
                            ProDjDualStemsPanel(controller, deckAState, deckBState, isLandscape, isEn)
                        }
                        DjConsoleTab.DRUMS -> {
                            ProDjDrumMachinePanel(
                                sequencer = controller.drumSequencer,
                                drumState = drumState,
                                loadingKitName = drumBrowserState.loadingKitName,
                                masterBpm = if (deckAState.isMasterDeck) deckAState.effectiveBpm else deckBState.effectiveBpm,
                                isLandscape = isLandscape,
                                isEn = isEn,
                                onLoadHardwareKit = { kit ->
                                    controller.drumSampleBrowser.loadFullHardwareKit(kit, controller.drumSequencer)
                                },
                                onOpenLaneSoundPicker = { laneIdx ->
                                    drumSoundPickerLaneIdx = laneIdx
                                    controller.drumSampleBrowser.openForLane(laneIdx)
                                }
                            )
                        }
                        DjConsoleTab.LOOPER -> {
                            ProDjLiveLooperPanel(
                                looper = controller.liveLooper,
                                slots = looperSlots,
                                masterBpm = if (deckAState.isMasterDeck) deckAState.effectiveBpm else deckBState.effectiveBpm,
                                isLandscape = isLandscape,
                                isEn = isEn
                            )
                        }
                        DjConsoleTab.SAMPLER -> {
                            ProDjFullSamplerPanel(
                                sampler = controller.sampler,
                                mixer = mixerState,
                                onVolumeChanged = { controller.setSamplerVolume(it) },
                                onToggleBank = { controller.toggleSamplerBank() },
                                onOpenSfxStore = { activeTab = DjConsoleTab.SFX_STORE },
                                onResetPad = { padOrd ->
                                    controller.sfxStore.resetSamplerPadToDefault(padOrd)
                                    controller.refreshCustomPadNames()
                                },
                                isLandscape = isLandscape,
                                isEn = isEn
                            )
                        }
                        DjConsoleTab.SFX_STORE -> {
                            ProDjOnlineSfxStorePanel(
                                sfxManager = controller.sfxStore,
                                sfxState = sfxState,
                                isLandscape = isLandscape,
                                isEn = isEn,
                                onAssignToPadClick = { assignPadTargetSfx = it },
                                onImportLocalSfx = { localSfxImporter.launch(arrayOf("audio/*")) }
                            )
                        }
                    }
                }

                // --- פס תחתון קבוע ---
                // ב-Landscape בלשונית DECKS, ה-Crossfader כבר יושב בתוך עמודת המיקסר המרכזית (חוסך 65dp!)
                if (!isLandscape) {
                    ProDjBottomCrossfaderDock(
                        controller = controller,
                        mixer = mixerState,
                        deckA = deckAState,
                        deckB = deckBState,
                        showOtherDeckQuickTransport = (portraitLayout == DjPortraitLayout.FOCUS_SINGLE),
                        focusedDeckId = focusedDeckId,
                        isEn = isEn
                    )
                } else if (activeTab != DjConsoleTab.DECKS) {
                    LandscapeSlimCrossfaderBar(controller, mixerState, deckAState, deckBState, isEn)
                }
            }

            // --- חלון בחירת שירים (Track Crate Browser) ---
            crateTargetDeck?.let { initialDeck ->
                ProDjTrackCrateSheet(
                    initialDeck = initialDeck,
                    masterKey = if (deckAState.isMasterDeck) deckAState.camelotKey else deckBState.camelotKey,
                    items = crateItems,
                    isLoading = isLoadingCrate,
                    isEn = isEn,
                    onLoadA = { controller.deckA.loadTrack(it); crateTargetDeck = null },
                    onLoadB = { controller.deckB.loadTrack(it); crateTargetDeck = null },
                    onPickExternal = { target ->
                        pendingExternalDeck = target
                        externalAudioPicker.launch(arrayOf("audio/*"))
                    },
                    onRefresh = { controller.refreshCrate(state) },
                    onDismiss = { crateTargetDeck = null }
                )
            }

            // --- חלון חיפוש והורדת צלילי מקצבים ומכונות תופים אמיתיות (TR-808/909/MPC/Dirt/SP-12/VCSL) ---
            drumSoundPickerLaneIdx?.let { targetLane ->
                DrumLayerOnlineSoundSheet(
                    laneInfo = DJ_DRUM_LANES[targetLane],
                    currentCustomName = drumState.customLaneSoundNames[targetLane],
                    browser = controller.drumSampleBrowser,
                    browserState = drumBrowserState,
                    drumSequencer = controller.drumSequencer,
                    isEn = isEn,
                    onPickLocalFile = {
                        pendingLocalDrumLane = targetLane
                        localDrumLaneImporter.launch(arrayOf("audio/*"))
                    },
                    onDismiss = {
                        controller.drumSampleBrowser.stopPreview()
                        drumSoundPickerLaneIdx = null
                    }
                )
            }

            // --- דיאלוג שיוך אפקט שהורד מהרשת לכל אחד מ-16 פדי הסאמפלר! ---
            assignPadTargetSfx?.let { targetSfx ->
                AssignSfxToSamplerPadDialog(
                    sfxItem = targetSfx,
                    customPadNames = mixerState.customPadNames,
                    isEn = isEn,
                    onSelectPad = { padOrd ->
                        controller.sfxStore.assignSfxToSamplerPad(padOrd, targetSfx)
                        controller.refreshCustomPadNames()
                        assignPadTargetSfx = null
                    },
                    onDismiss = { assignPadTargetSfx = null }
                )
            }

            // --- דיאלוג הגדרות מתקדם + Freesound API Key + היסטוריית סט ---
            if (showSettingsDialog) {
                ProDjSettingsDialog(
                    controller = controller,
                    mixer = mixerState,
                    deckA = deckAState,
                    portraitLayout = portraitLayout,
                    onSelectPortraitLayout = { portraitLayout = it },
                    isEn = isEn,
                    onDismiss = { showSettingsDialog = false }
                )
            }
        }
    }
}

// =========================================================================
// 3. שורת פקודה עליונה — מאוחדת ב-Landscape (32dp) ורגילה ב-Portrait
// =========================================================================

@Composable
private fun LandscapeUnifiedTopBar(
    mixer: DjMixerUiState,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    activeTab: DjConsoleTab,
    drumsPlaying: Boolean,
    isLandscapeLocked: Boolean,
    crateCount: Int,
    onSelectTab: (DjConsoleTab) -> Unit,
    onToggleRecord: () -> Unit,
    onToggleAutoMix: () -> Unit,
    onOpenCrate: () -> Unit,
    onToggleOrientation: () -> Unit,
    onOpenSettings: () -> Unit,
    onExit: () -> Unit
) {
    val harmonicMatch = deckA.isLoaded && deckB.isLoaded && CamelotHarmony.areCompatible(deckA.camelotKey, deckB.camelotKey)
    val masterBpm = if (deckA.isMasterDeck) deckA.effectiveBpm else deckB.effectiveBpm

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(32.dp)
            .background(Color(0xFF0A0E16))
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(onClick = onExit, modifier = Modifier.size(26.dp)) {
            Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }

        Text("DJ", color = DeckACyan, fontSize = 10.5.sp, fontWeight = FontWeight.Black)
        Text(String.format("%.1f", masterBpm), color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
        if (harmonicMatch) {
            Text("KEY✓", color = DjGreen, fontSize = 8.5.sp, fontWeight = FontWeight.Black)
        }

        // Unified Inline Mode Tabs (Zero wasted second row!)
        Row(
            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DjConsoleTab.entries.forEach { tab ->
                val sel = activeTab == tab
                val col = when {
                    tab == DjConsoleTab.DRUMS && drumsPlaying -> DjGreen
                    tab == DjConsoleTab.SFX_STORE -> DjAmber
                    else -> DeckACyan
                }
                Surface(
                    onClick = { onSelectTab(tab) },
                    shape = RoundedCornerShape(6.dp),
                    color = if (sel) col.copy(alpha = 0.28f) else DjPanel,
                    border = BorderStroke(1.dp, if (sel) col else DjBorder)
                ) {
                    Text(
                        text = tab.shortEn,
                        color = if (sel) col else Color(0xFFAAB6C8),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }

        Surface(
            onClick = onToggleRecord,
            shape = RoundedCornerShape(6.dp),
            color = if (mixer.isRecording) DjRed.copy(alpha = 0.28f) else DjPanel,
            border = BorderStroke(1.dp, if (mixer.isRecording) DjRed else DjBorder)
        ) {
            Row(modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(if (mixer.isRecording) DjRed else Color(0xFF7A869A)))
                Text(
                    if (mixer.isRecording) String.format("%02d:%02d", mixer.recordingElapsedSec / 60, mixer.recordingElapsedSec % 60) else "REC",
                    color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace
                )
            }
        }
        SmallHardwareToggle("AI", mixer.autoMixEnabled, DjGreen, onToggleAutoMix)
        SmallHardwareToggle("🎵$crateCount", false, DeckACyan, onOpenCrate)
        IconButton(onClick = onToggleOrientation, modifier = Modifier.size(24.dp)) {
            Icon(Icons.Rounded.ScreenRotation, null, tint = if (isLandscapeLocked) DeckACyan else Color(0xFF94A3B8), modifier = Modifier.size(14.dp))
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(24.dp)) {
            Icon(Icons.Rounded.Tune, null, tint = Color(0xFF94A3B8), modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun ProDjTopCommandBar(
    mixer: DjMixerUiState,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isLandscapeLocked: Boolean,
    portraitLayout: DjPortraitLayout,
    crateCount: Int,
    isEn: Boolean,
    onToggleRecord: () -> Unit,
    onToggleAutoMix: () -> Unit,
    onCyclePortraitLayout: () -> Unit,
    onOpenCrate: () -> Unit,
    onToggleOrientation: () -> Unit,
    onOpenSettings: () -> Unit,
    onExit: () -> Unit
) {
    val harmonicMatch = deckA.isLoaded && deckB.isLoaded && CamelotHarmony.areCompatible(deckA.camelotKey, deckB.camelotKey)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0A0E16))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(onClick = onExit, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(19.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("PRO DJ", color = DeckACyan, fontSize = 11.5.sp, fontWeight = FontWeight.Black, letterSpacing = 0.6.sp)
                val masterBpm = if (deckA.isMasterDeck) deckA.effectiveBpm else deckB.effectiveBpm
                Text(String.format("%.1f", masterBpm), color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                if (harmonicMatch) {
                    Surface(color = DjGreen.copy(alpha = 0.22f), shape = RoundedCornerShape(4.dp)) {
                        Text("KEY✓", color = DjGreen, fontSize = 8.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                    }
                }
            }
        }

        Surface(
            onClick = onToggleRecord,
            shape = RoundedCornerShape(7.dp),
            color = if (mixer.isRecording) DjRed.copy(alpha = 0.28f) else DjPanel,
            border = BorderStroke(1.dp, if (mixer.isRecording) DjRed else DjBorder)
        ) {
            Row(modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (mixer.isRecording) DjRed else Color(0xFF7A869A)))
                Text(
                    if (mixer.isRecording) String.format("%02d:%02d", mixer.recordingElapsedSec / 60, mixer.recordingElapsedSec % 60) else "REC",
                    color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace
                )
            }
        }

        SmallHardwareToggle("AI", mixer.autoMixEnabled, DjGreen, onToggleAutoMix)

        val layoutIcon = when (portraitLayout) {
            DjPortraitLayout.FOCUS_SINGLE -> Icons.Rounded.CropPortrait
            DjPortraitLayout.STACKED_VERTICAL -> Icons.Rounded.ViewAgenda
            DjPortraitLayout.DUAL_COMPACT -> Icons.Rounded.ViewColumn
        }
        IconButton(onClick = onCyclePortraitLayout, modifier = Modifier.size(30.dp)) {
            Icon(layoutIcon, null, tint = DjAmber, modifier = Modifier.size(18.dp))
        }

        Surface(onClick = onOpenCrate, shape = RoundedCornerShape(7.dp), color = DjPanel, border = BorderStroke(1.dp, DjBorder)) {
            Row(modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Rounded.LibraryMusic, null, tint = DeckACyan, modifier = Modifier.size(13.dp))
                Text(if (crateCount > 0) "$crateCount" else if (isEn) "CRATE" else "שירים", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        IconButton(onClick = onToggleOrientation, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.ScreenRotation, null, tint = if (isLandscapeLocked) DeckACyan else Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.Tune, null, tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
        }
    }
}

// =========================================================================
// 4. גלי RGB כפולים מסונכרנים + זום נע (1x / 2x / 4x Beatgrid) + מד פאזה
// =========================================================================

@Composable
private fun DualStackedRgbWaveforms(
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    zoom: DjWaveformZoom,
    onCycleZoom: () -> Unit,
    onScrubA: (Float) -> Unit,
    onScrubB: (Float) -> Unit,
    onOpenCrateA: () -> Unit,
    onOpenCrateB: () -> Unit,
    compact: Boolean
) {
    val laneHeight = if (compact) 17.dp else 36.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF06090E))
            .padding(horizontal = 6.dp, vertical = if (compact) 1.5.dp else 3.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 1.5.dp else 2.5.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (compact) 1.5.dp else 2.dp)) {
                SingleDeckRgbWaveformLane(deckA, DeckACyan, laneHeight, zoom, compact, onScrubA, onOpenCrateA)

                val phaseDiff = remember(deckA.positionMs, deckB.positionMs, deckA.effectiveBpm, deckB.effectiveBpm) {
                    val beatA = (60_000f / deckA.effectiveBpm.coerceIn(55f, 220f)).coerceAtLeast(180f)
                    val beatB = (60_000f / deckB.effectiveBpm.coerceIn(55f, 220f)).coerceAtLeast(180f)
                    val pA = ((deckA.positionMs - deckA.beatGridOffsetMs) % beatA.toLong()).toFloat() / beatA
                    val pB = ((deckB.positionMs - deckB.beatGridOffsetMs) % beatB.toLong()).toFloat() / beatB
                    var d = pB - pA; if (d > 0.5f) d -= 1f; if (d < -0.5f) d += 1f
                    d.coerceIn(-0.5f, 0.5f)
                }
                Box(modifier = Modifier.fillMaxWidth().height(if (compact) 3.dp else 5.dp).clip(RoundedCornerShape(2.dp)).background(Color(0xFF141B26))) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val midX = size.width * 0.5f
                        drawLine(Color.White.copy(alpha = 0.35f), Offset(midX, 0f), Offset(midX, size.height), 2f)
                        val barX = midX + (phaseDiff * size.width * 0.45f)
                        drawRoundRect(
                            color = if (abs(phaseDiff) < 0.08f) DjGreen else DjAmber,
                            topLeft = Offset(min(midX, barX), 0f),
                            size = Size(abs(barX - midX).coerceAtLeast(5f), size.height),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                    }
                }

                SingleDeckRgbWaveformLane(deckB, DeckBMagenta, laneHeight, zoom, compact, onScrubB, onOpenCrateB)
            }

            // Zoom Pill (1x / 2x / 4x Moving Beatgrid!)
            Surface(
                onClick = onCycleZoom,
                shape = RoundedCornerShape(6.dp),
                color = if (zoom != DjWaveformZoom.OVERVIEW_1X) DjAmber.copy(alpha = 0.25f) else DjPanel,
                border = BorderStroke(1.dp, if (zoom != DjWaveformZoom.OVERVIEW_1X) DjAmber else DjBorder),
                modifier = Modifier.height(if (compact) 36.dp else 54.dp).width(28.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(zoom.label, color = if (zoom != DjWaveformZoom.OVERVIEW_1X) DjAmber else Color(0xFF94A3B8), fontSize = 9.sp, fontWeight = FontWeight.Black)
                }
            }
        }
    }
}

@Composable
private fun SingleDeckRgbWaveformLane(
    deck: DjDeckUiState,
    accent: Color,
    height: Dp,
    zoom: DjWaveformZoom,
    compact: Boolean,
    onScrub: (Float) -> Unit,
    onTapTitle: () -> Unit
) {
    val dur = deck.durationMs.coerceAtLeast(1L)
    val progress = (deck.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
    val wf = deck.waveform

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(if (compact) 5.dp else 7.dp))
            .background(Color(0xFF0C121C))
            .border(1.dp, accent.copy(alpha = if (deck.isPlaying) 0.55f else 0.22f), RoundedCornerShape(if (compact) 5.dp else 7.dp))
            .pointerInput(deck.track?.id, zoom) {
                detectTapGestures { offset ->
                    if (!deck.isLoaded) onTapTitle()
                    else {
                        val tapX = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        if (zoom == DjWaveformZoom.OVERVIEW_1X) {
                            onScrub(tapX)
                        } else {
                            val span = 1f / zoom.mult.toFloat()
                            val target = (progress + (tapX - 0.5f) * span).coerceIn(0f, 1f)
                            onScrub(target)
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height; val midY = h * 0.5f
            val isZoomed = zoom != DjWaveformZoom.OVERVIEW_1X
            val spanFrac = 1f / zoom.mult.toFloat()
            val winStart = if (isZoomed) progress - spanFrac * 0.5f else 0f

            fun fracToX(f: Float): Float = ((f - winStart) / spanFrac) * w

            if (deck.loopActive && deck.loopEndMs > deck.loopStartMs) {
                val lx1 = fracToX(deck.loopStartMs.toFloat() / dur.toFloat()).coerceIn(0f, w)
                val lx2 = fracToX(deck.loopEndMs.toFloat() / dur.toFloat()).coerceIn(0f, w)
                if (lx2 > lx1) drawRect(DjGreen.copy(alpha = 0.24f), Offset(lx1, 0f), Size(lx2 - lx1, h))
            }

            if (wf != null) {
                val bins = wf.lowBins.size
                val barW = ((w / (bins * spanFrac)).coerceAtLeast(1.2f))
                for (i in 0 until bins) {
                    val binFrac = i.toFloat() / bins.toFloat()
                    val x = fracToX(binFrac)
                    if (x < -barW || x > w + barW) continue
                    val lowH = wf.lowBins[i] * (h * 0.45f)
                    val midH = wf.midBins[i] * (h * 0.36f)
                    val hiH = wf.highBins[i] * (h * 0.25f)
                    val aM = if (binFrac <= progress) 0.40f else 0.95f
                    drawLine(Color(0xFFFF4D4D).copy(alpha = 0.85f * aM), Offset(x, midY - lowH), Offset(x, midY + lowH), barW * 0.85f)
                    drawLine(omniBeatGlassSafeColor(Color(0xFF00E5A0)).copy(alpha = 0.85f * aM), Offset(x, midY - midH), Offset(x, midY + midH), barW * 0.65f)
                    drawLine(Color(0xFF7DD3FC).copy(alpha = 0.90f * aM), Offset(x, midY - hiH), Offset(x, midY + hiH), barW * 0.40f)
                }
            }

            // Moving Beatgrid lines in Zoom mode!
            if (isZoomed && deck.isLoaded) {
                val beatMs = (60_000f / deck.effectiveBpm.coerceIn(55f, 220f)).toLong().coerceAtLeast(200L)
                val winStartMs = (winStart * dur).toLong().coerceAtLeast(0L)
                val winEndMs = ((winStart + spanFrac) * dur).toLong().coerceAtMost(dur)
                val firstBeatIdx = ((winStartMs - deck.beatGridOffsetMs).coerceAtLeast(0L) / beatMs).toInt()
                val lastBeatIdx = ((winEndMs - deck.beatGridOffsetMs).coerceAtLeast(0L) / beatMs).toInt()
                for (bIdx in firstBeatIdx..lastBeatIdx.coerceAtMost(firstBeatIdx + 64)) {
                    val bMs = deck.beatGridOffsetMs + bIdx * beatMs
                    val bx = fracToX(bMs.toFloat() / dur.toFloat())
                    if (bx in 0f..w) {
                        val isDownbeat = (bIdx % 4 == 0)
                        drawLine(
                            color = if (isDownbeat) DjRed.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.28f),
                            start = Offset(bx, 0f), end = Offset(bx, h),
                            strokeWidth = if (isDownbeat) 1.8f else 1.0f
                        )
                    }
                }
            }

            deck.hotCuesMs.forEachIndexed { idx, cueMs ->
                if (cueMs != null) {
                    val cx = fracToX(cueMs.toFloat() / dur.toFloat())
                    if (cx in 0f..w) drawLine(HotCuePalette[idx % HotCuePalette.size], Offset(cx, 0f), Offset(cx, h), 2.2f)
                }
            }
            val px = if (isZoomed) w * 0.5f else progress * w
            drawLine(Color.White, Offset(px, 0f), Offset(px, h), 2.5f)
        }

        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                Text(deck.deckId.name, color = accent, fontSize = if (compact) 8.5.sp else 10.sp, fontWeight = FontWeight.Black)
                Text(
                    text = deck.track?.title ?: "טען שיר לדק ${deck.deckId.name}...",
                    color = Color.White,
                    fontSize = if (compact) 8.5.sp else 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onTapTitle() }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (deck.isAnalyzing) {
                    Text("ANALYZING...", color = DjAmber, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                } else if (deck.isLoaded) {
                    Text("${deck.camelotKey}(${deck.musicalKeyLabel})", color = DjAmber, fontSize = if (compact) 8.sp else 9.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                    Text(String.format("%.1f", deck.effectiveBpm), color = accent, fontSize = if (compact) 8.5.sp else 9.5.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                    val remMs = (deck.durationMs - deck.positionMs).coerceAtLeast(0L)
                    Text("-${formatDjTime(remMs)}", color = if (remMs in 1L..20_000L && deck.isPlaying) DjRed else Color(0xFFCBD5E1), fontSize = if (compact) 8.5.sp else 9.5.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

// =========================================================================
// 5. מצב שוכב אמיתי מלא (TRUE ZERO-SCROLL LANDSCAPE PIONEER DDJ HARDWARE CONSOLE!)
//    100% נגיש ללא גלילה: Deck A (עם Vertical Tempo Fader) | Club Mixer + Crossfader | Deck B!
// =========================================================================

@Composable
private fun LandscapeProClubConsole(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    mixer: DjMixerUiState,
    isEn: Boolean,
    onLoadDeck: (DjDeckId) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 5.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // --- LEFT COLUMN: DECK A (Mirror = false: Pitch Fader on outer LEFT) ---
        LandscapeHardwareDeckPanel(
            controller = controller,
            ctrl = controller.deckA,
            deck = deckA,
            mixer = mixer,
            accent = DeckACyan,
            mirrorRight = false,
            onLoadClick = { onLoadDeck(DjDeckId.A) },
            modifier = Modifier.weight(1.24f).fillMaxHeight()
        )

        // --- CENTER COLUMN: FULL CLUB MIXER + VERTICAL VOLUME FADERS + CROSSFADER! ---
        Column(
            modifier = Modifier
                .weight(0.96f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(DjPanel)
                .border(1.dp, DjBorder, RoundedCornerShape(10.dp))
                .padding(horizontal = 5.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // EQ & Color FX Knobs Matrix (Fits cleanly without scrolling!)
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ProDjRotaryKnob("HI", deckA.eqHigh, if (deckA.killHigh) DjRed else DeckACyan, size = 30.dp, compact = true, onChange = { controller.deckA.setEq(high = it) }, onReset = { controller.deckA.setEq(high = 0f) })
                    SmallHardwareToggle("SWAP", false, DjAmber) { controller.instantBassSwap() }
                    ProDjRotaryKnob("HI", deckB.eqHigh, if (deckB.killHigh) DjRed else DeckBMagenta, size = 30.dp, compact = true, onChange = { controller.deckB.setEq(high = it) }, onReset = { controller.deckB.setEq(high = 0f) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ProDjRotaryKnob("MID", deckA.eqMid, if (deckA.killMid) DjRed else DeckACyan, size = 30.dp, compact = true, onChange = { controller.deckA.setEq(mid = it) }, onReset = { controller.deckA.setEq(mid = 0f) })
                    SmallHardwareToggle("A⇄B", false, Color.White) { controller.swapDecks() }
                    ProDjRotaryKnob("MID", deckB.eqMid, if (deckB.killMid) DjRed else DeckBMagenta, size = 30.dp, compact = true, onChange = { controller.deckB.setEq(mid = it) }, onReset = { controller.deckB.setEq(mid = 0f) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ProDjRotaryKnob("LOW", deckA.eqLow, if (deckA.killLow) DjRed else DeckACyan, size = 30.dp, compact = true, onChange = { controller.deckA.setEq(low = it) }, onReset = { controller.deckA.setEq(low = 0f) })
                    SmallHardwareToggle("🎧A", deckA.cueMonitorEnabled, DjAmber) { controller.deckA.toggleCueMonitor() }
                    SmallHardwareToggle("🎧B", deckB.cueMonitorEnabled, DjAmber) { controller.deckB.toggleCueMonitor() }
                    ProDjRotaryKnob("LOW", deckB.eqLow, if (deckB.killLow) DjRed else DeckBMagenta, size = 30.dp, compact = true, onChange = { controller.deckB.setEq(low = it) }, onReset = { controller.deckB.setEq(low = 0f) })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    ProDjRotaryKnob(deckA.colorFxType.shortLabel, deckA.filterValue, DjAmber, size = 32.dp, compact = true, onChange = { controller.deckA.setFilter(it) }, onReset = { controller.deckA.setFilter(0f) })
                    SmallHardwareToggle(
                        label = if (isEn) mixer.transitionFx.labelEn.take(7) else mixer.transitionFx.labelHe.take(7),
                        active = mixer.transitionFx != DjTransitionFx.NONE,
                        activeColor = DjAmber,
                        onClick = { controller.cycleTransitionFx() }
                    )
                    ProDjRotaryKnob(deckB.colorFxType.shortLabel, deckB.filterValue, DjAmber, size = 32.dp, compact = true, onChange = { controller.deckB.setFilter(it) }, onReset = { controller.deckB.setFilter(0f) })
                }
            }

            // Middle: Vertical Channel Faders A & B + Stereo LED VU Meter!
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProDjVerticalHardwareFader(
                    value = deckA.channelVolume,
                    valueRange = 0f..1f,
                    accent = DeckACyan,
                    bipolar = false,
                    onValueChange = { controller.deckA.setChannelVolume(it) },
                    onReset = { controller.deckA.setChannelVolume(0.90f) },
                    modifier = Modifier.width(34.dp).fillMaxHeight()
                )
                ProDjLedVuMeter(peakL = deckA.vuPeakL, peakR = deckB.vuPeakL, height = 74.dp)
                ProDjVerticalHardwareFader(
                    value = deckB.channelVolume,
                    valueRange = 0f..1f,
                    accent = DeckBMagenta,
                    bipolar = false,
                    onValueChange = { controller.deckB.setChannelVolume(it) },
                    onReset = { controller.deckB.setChannelVolume(0.90f) },
                    modifier = Modifier.width(34.dp).fillMaxHeight()
                )
            }

            // Bottom: Integrated Crossfader + Auto-Fade « A / B » right inside Center Mixer!
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(onClick = { controller.triggerAutoFadeTo(DjDeckId.A) }, shape = RoundedCornerShape(6.dp), color = DeckACyan.copy(alpha = 0.22f), border = BorderStroke(1.dp, DeckACyan)) {
                    Text("«A", color = DeckACyan, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp))
                }
                Slider(
                    value = mixer.crossfader,
                    onValueChange = { controller.setCrossfader(it) },
                    valueRange = -1f..1f,
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = DeckACyan.copy(alpha = 0.65f), inactiveTrackColor = DeckBMagenta.copy(alpha = 0.65f)),
                    modifier = Modifier.weight(1f).height(24.dp)
                )
                Surface(onClick = { controller.triggerAutoFadeTo(DjDeckId.B) }, shape = RoundedCornerShape(6.dp), color = DeckBMagenta.copy(alpha = 0.22f), border = BorderStroke(1.dp, DeckBMagenta)) {
                    Text("B»", color = DeckBMagenta, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp))
                }
            }
        }

        // --- RIGHT COLUMN: DECK B (Mirror = true: Pitch Fader on outer RIGHT) ---
        LandscapeHardwareDeckPanel(
            controller = controller,
            ctrl = controller.deckB,
            deck = deckB,
            mixer = mixer,
            accent = DeckBMagenta,
            mirrorRight = true,
            onLoadClick = { onLoadDeck(DjDeckId.B) },
            modifier = Modifier.weight(1.24f).fillMaxHeight()
        )
    }
}

@Composable
private fun LandscapeHardwareDeckPanel(
    controller: ProDjConsoleController,
    ctrl: ProDjDeckController,
    deck: DjDeckUiState,
    mixer: DjMixerUiState,
    accent: Color,
    mirrorRight: Boolean,
    onLoadClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(DjPanel)
            .border(1.dp, accent.copy(alpha = if (deck.isPlaying) 0.58f else 0.24f), RoundedCornerShape(10.dp))
            .padding(5.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Row 1: Top Mini Deck Toolbar (22dp)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallHardwareToggle("LOAD", false, accent, onLoadClick)
            SmallHardwareToggle("SYNC", deck.isSyncActive, accent) { controller.syncDeck(deck.deckId) }
            SmallHardwareToggle("KSYNC", false, DjAmber) { controller.keySyncDeck(deck.deckId) }
            SmallHardwareToggle("Q", deck.quantizeEnabled, DjGreen) { ctrl.toggleQuantize() }
            SmallHardwareToggle("SLIP", deck.slipMode, DjViolet) { ctrl.toggleSlipMode() }
            SmallHardwareToggle(if (deck.vinylMode) "VNL" else "CDJ", deck.vinylMode, accent) { ctrl.toggleVinylMode() }
            SmallHardwareToggle(mixer.vinylScratchMode.shortLabel, mixer.vinylScratchMode != DjVinylScratchMode.OFF, DjAmber) { controller.cycleVinylScratchMode() }
            SmallHardwareToggle("BRK", false, DjRed) { ctrl.triggerVinylBrake() }
            SmallHardwareToggle("ECHO", false, DeckACyan) { ctrl.triggerEchoOutStop() }
        }

        // Row 2: Main Platter + Vertical Pitch Fader + CDJ Transport (fills remaining height cleanly!)
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val pitchColumn: @Composable () -> Unit = {
                Column(
                    modifier = Modifier.width(34.dp).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = String.format("%+.1f", deck.pitchPercent * 100f),
                        color = accent,
                        fontSize = 8.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { ctrl.setPitchPercent(0f) }
                    )
                    ProDjVerticalHardwareFader(
                        value = deck.pitchPercent,
                        valueRange = -deck.pitchRange.maxPercent..deck.pitchRange.maxPercent,
                        accent = accent,
                        bipolar = true,
                        onValueChange = { ctrl.setPitchPercent(it) },
                        onReset = { ctrl.setPitchPercent(0f) },
                        modifier = Modifier.width(30.dp).weight(1f)
                    )
                    Text(
                        text = deck.pitchRange.label,
                        color = Color(0xFF94A3B8),
                        fontSize = 7.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { ctrl.cyclePitchRange() }
                    )
                }
            }

            val transportColumn: @Composable () -> Unit = {
                Column(
                    modifier = Modifier.width(58.dp).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        MomentaryHoldToggle("B-", Color.White, { ctrl.setPitchBend(-0.06f) }, { ctrl.releasePitchBend() })
                        MomentaryHoldToggle("B+", Color.White, { ctrl.setPitchBend(+0.06f) }, { ctrl.releasePitchBend() })
                    }
                    PioneerCueCircleButton(deck, size = 44.dp, onDown = { ctrl.onCueButtonDown() }, onUp = { ctrl.onCueButtonUp() })
                    PioneerPlayCircleButton(deck.isPlaying, size = 48.dp, onClick = { ctrl.togglePlayPause() })
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        SmallHardwareToggle("4B", deck.loopActive && deck.loopBeats == 4f, DjGreen) { ctrl.toggleAutoLoop(4f) }
                        SmallHardwareToggle("X", false, DjRed) { ctrl.exitLoop() }
                    }
                }
            }

            val jogBox: @Composable RowScope.() -> Unit = {
                BoxWithConstraints(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    contentAlignment = Alignment.Center
                ) {
                    val wheelSize = min(maxWidth.value, maxHeight.value).coerceIn(96f, 152f).dp
                    ProDjJogWheel(
                        deck = deck,
                        accent = accent,
                        diameter = wheelSize,
                        onTouchStart = { ctrl.onJogTouchStart() },
                        onRotateDelta = { ctrl.onJogRotateDelta(it) },
                        onTouchEnd = { ctrl.onJogTouchEnd() }
                    )
                }
            }

            if (!mirrorRight) {
                pitchColumn()
                jogBox()
                transportColumn()
            } else {
                transportColumn()
                jogBox()
                pitchColumn()
            }
        }

        // Row 3: 4 Hot Cue Pads + Club Build-Up & Slip Rev (26dp)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
            for (slot in 0..3) {
                val set = deck.hotCuesMs[slot] != null
                val col = HotCuePalette[slot]
                Surface(
                    onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); ctrl.triggerHotCue(slot) },
                    modifier = Modifier.weight(1f).height(26.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = if (set) col.copy(alpha = 0.28f) else Color(0xFF0E131D),
                    border = BorderStroke(1.dp, if (set) col else DjBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(if (set) "C${slot + 1}" else "+${slot + 1}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black)
                    }
                }
            }
            SmallHardwareToggle("BLD", deck.isBuildUpRunning, DjViolet) { ctrl.triggerFourBarBuildUpMacro() }
            MomentaryHoldToggle("REV", DjRed, { ctrl.onSlipReverseHold(true) }, { ctrl.onSlipReverseHold(false) })
        }
    }
}

@Composable
private fun LandscapeSlimCrossfaderBar(
    controller: ProDjConsoleController,
    mixer: DjMixerUiState,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .background(Color(0xFF0A0F18))
            .border(1.dp, DjBorder)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SmallHardwareToggle("${if (deckA.isPlaying) "⏸" else "▶"} A", deckA.isPlaying, DeckACyan) { controller.deckA.togglePlayPause() }
        Surface(onClick = { controller.triggerAutoFadeTo(DjDeckId.A) }, shape = RoundedCornerShape(6.dp), color = DeckACyan.copy(alpha = 0.22f), border = BorderStroke(1.dp, DeckACyan)) {
            Text("« A", color = DeckACyan, fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
        }
        Slider(
            value = mixer.crossfader,
            onValueChange = { controller.setCrossfader(it) },
            valueRange = -1f..1f,
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = DeckACyan.copy(alpha = 0.65f), inactiveTrackColor = DeckBMagenta.copy(alpha = 0.65f)),
            modifier = Modifier.weight(1f).height(24.dp)
        )
        Surface(onClick = { controller.triggerAutoFadeTo(DjDeckId.B) }, shape = RoundedCornerShape(6.dp), color = DeckBMagenta.copy(alpha = 0.22f), border = BorderStroke(1.dp, DeckBMagenta)) {
            Text("B »", color = DeckBMagenta, fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
        }
        SmallHardwareToggle("${if (deckB.isPlaying) "⏸" else "▶"} B", deckB.isPlaying, DeckBMagenta) { controller.deckB.togglePlayPause() }
    }
}

// =========================================================================
// 5A. תצוגת מסך מאונך #1 — FOCUS DECK (ברירת מחדל — פלטה נוחה + Macros + EQ ישיר!)
// =========================================================================

@Composable
private fun PortraitFocusDeckConsole(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    mixer: DjMixerUiState,
    focusedDeckId: DjDeckId,
    onSelectFocusedDeck: (DjDeckId) -> Unit,
    isEn: Boolean,
    onLoadDeck: (DjDeckId) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val ctrl = if (focusedDeckId == DjDeckId.A) controller.deckA else controller.deckB
    val deck = if (focusedDeckId == DjDeckId.A) deckA else deckB
    val accent = if (focusedDeckId == DjDeckId.A) DeckACyan else DeckBMagenta

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PortraitDeckSwitchPill(deckA, DeckACyan, focusedDeckId == DjDeckId.A, { onSelectFocusedDeck(DjDeckId.A) }, { controller.deckA.togglePlayPause() }, Modifier.weight(1f))
            PortraitDeckSwitchPill(deckB, DeckBMagenta, focusedDeckId == DjDeckId.B, { onSelectFocusedDeck(DjDeckId.B) }, { controller.deckB.togglePlayPause() }, Modifier.weight(1f))
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(DjPanel)
                .border(1.2.dp, accent.copy(alpha = if (deck.isPlaying) 0.60f else 0.25f), RoundedCornerShape(14.dp))
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Top Controls: LOAD | SYNC | KEY SYNC | Q | SLIP | KEY | A->B | SWAP
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallHardwareToggle(if (isEn) "LOAD" else "טען", false, accent) { onLoadDeck(deck.deckId) }
                SmallHardwareToggle("SYNC", deck.isSyncActive, accent) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); controller.syncDeck(deck.deckId) }
                SmallHardwareToggle("KEY SYNC", false, DjAmber) { controller.keySyncDeck(deck.deckId) }
                SmallHardwareToggle("Q", deck.quantizeEnabled, DjGreen) { ctrl.toggleQuantize() }
                SmallHardwareToggle(
                    label = if (isEn) mixer.vinylScratchMode.shortLabel else when (mixer.vinylScratchMode) {
                        DjVinylScratchMode.FULL -> "שריטה"
                        DjVinylScratchMode.BACKWARD_ONLY -> "שריטה◄"
                        DjVinylScratchMode.OFF -> "שקט"
                    },
                    active = mixer.vinylScratchMode != DjVinylScratchMode.OFF,
                    activeColor = DjAmber
                ) { controller.cycleVinylScratchMode() }
                SmallHardwareToggle("SLIP", deck.slipMode, DjViolet) { ctrl.toggleSlipMode() }
                SmallHardwareToggle("KEY", deck.keyLockEnabled, DjAmber) { ctrl.toggleKeyLock() }
                SmallHardwareToggle(if (deck.deckId == DjDeckId.A) "A→B" else "B→A", false, Color.White) { controller.instantDouble(deck.deckId) }
                SmallHardwareToggle("A⇄B", false, Color.White) { controller.swapDecks() }
            }

            // 4-Beat Counter LEDs + Bar.Beat Readout
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for (b in 1..4) {
                        val lit = deck.isLoaded && deck.currentBeatInBar == b
                        Box(Modifier.size(width = 20.dp, height = 6.dp).clip(RoundedCornerShape(3.dp)).background(when { lit && b == 1 -> DjRed; lit -> accent; else -> Color(0xFF1F2A3E) }))
                    }
                }
                Text(String.format("BAR %03d.%d • -%dB • %s", deck.currentBar, deck.currentBeatInBar, deck.remainingBars, formatDjTime(deck.positionMs)), color = if (deck.remainingBars in 1..8 && deck.isPlaying) DjRed else Color(0xFFCBD5E1), fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }

            // Jog Wheel + Left & Right Thumb Columns
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(62.dp)) {
                    SmallHardwareToggle(if (deck.vinylMode) "VINYL" else "CDJ", deck.vinylMode, accent) { ctrl.toggleVinylMode() }
                    SmallHardwareToggle("BRAKE", false, DjRed) { ctrl.triggerVinylBrake() }
                    SmallHardwareToggle("SPIN", false, DjAmber) { ctrl.triggerBackspin() }
                    SmallHardwareToggle("TAP", false, DjGreen) { ctrl.tapBpm() }
                }

                ProDjJogWheel(deck, accent, diameter = 166.dp, onTouchStart = { ctrl.onJogTouchStart() }, onRotateDelta = { ctrl.onJogRotateDelta(it) }, onTouchEnd = { ctrl.onJogTouchEnd() })

                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(62.dp)) {
                    MomentaryHoldToggle("BEND+", accent, { ctrl.setPitchBend(+0.06f) }, { ctrl.releasePitchBend() })
                    MomentaryHoldToggle("BEND-", accent, { ctrl.setPitchBend(-0.06f) }, { ctrl.releasePitchBend() })
                    MomentaryHoldToggle("REV", DjRed, { ctrl.onSlipReverseHold(true) }, { ctrl.onSlipReverseHold(false) })
                    SmallHardwareToggle("🎧 PFL", deck.cueMonitorEnabled, DjAmber) { ctrl.toggleCueMonitor() }
                }
            }

            // Big CDJ Transport + Quick Loop Cluster
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PioneerCueCircleButton(deck, size = 58.dp, onDown = { ctrl.onCueButtonDown() }, onUp = { ctrl.onCueButtonUp() })
                    PioneerPlayCircleButton(deck.isPlaying, size = 64.dp, onClick = { ctrl.togglePlayPause() })
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.width(134.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        QuickLoopMiniBtn("1B", deck.loopActive && deck.loopBeats == 1f, Modifier.weight(1f)) { ctrl.toggleAutoLoop(1f) }
                        QuickLoopMiniBtn("4B", deck.loopActive && deck.loopBeats == 4f, Modifier.weight(1f)) { ctrl.toggleAutoLoop(4f) }
                        QuickLoopMiniBtn("8B", deck.loopActive && deck.loopBeats == 8f, Modifier.weight(1f)) { ctrl.toggleAutoLoop(8f) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        QuickLoopMiniBtn("◄", false, Modifier.weight(1f)) { ctrl.moveLoop(-1) }
                        QuickLoopMiniBtn("►", false, Modifier.weight(1f)) { ctrl.moveLoop(+1) }
                        QuickLoopMiniBtn("EXIT", deck.loopActive, Modifier.weight(1f)) { ctrl.exitLoop() }
                    }
                }
            }

            // 1-Tap Club Performance Macros Row!
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                SmallHardwareToggle(if (isEn) "4-BAR BUILD" else "בניית דרופ", deck.isBuildUpRunning, DjViolet) { ctrl.triggerFourBarBuildUpMacro() }
                SmallHardwareToggle(if (isEn) "DROP CUT" else "דרופ קאט", false, DjRed) { ctrl.triggerDropCutMacro() }
                SmallHardwareToggle(if (isEn) "ECHO OUT" else "עצירת אקו", false, DeckACyan) { ctrl.triggerEchoOutStop() }
                SmallHardwareToggle(if (isEn) "BASS SWAP" else "החלפת בס", false, DjAmber) { controller.instantBassSwap() }
                SmallHardwareToggle("SYNC+", false, DjGreen) { controller.syncAllBpmPhaseAndKey(deck.deckId) }
                SmallHardwareToggle(if (isEn) "REV PLAY" else "ניגון הפוך", deck.reversePlayActive, DjRed) { ctrl.toggleReversePlay() }
                SmallHardwareToggle("GRID", false, Color.White) { ctrl.setBeatGridDownbeatHere() }
            }

            // Tempo Fader
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(String.format("TEMPO %+.1f%% (%.1f)", deck.pitchPercent * 100f, deck.effectiveBpm), color = accent, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { ctrl.setPitchPercent(0f) })
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        SmallHardwareToggle(deck.pitchRange.label, false, Color.White) { ctrl.cyclePitchRange() }
                        SmallHardwareToggle("♭", false, DjAmber) { ctrl.setSemitoneShift(deck.semitoneShift - 1) }
                        Text("${if (deck.semitoneShift > 0) "+" else ""}${deck.semitoneShift}st", color = DjAmber, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.clickable { ctrl.setSemitoneShift(0) })
                        SmallHardwareToggle("♯", false, DjAmber) { ctrl.setSemitoneShift(deck.semitoneShift + 1) }
                    }
                }
                Slider(value = deck.pitchPercent, onValueChange = { ctrl.setPitchPercent(it) }, valueRange = -deck.pitchRange.maxPercent..deck.pitchRange.maxPercent, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = DjBorder), modifier = Modifier.height(26.dp))
            }

            // Inline EQ & 1-Knob Color FX
            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF0E1420)).padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProDjRotaryKnob("LOW", deck.eqLow, if (deck.killLow) DjRed else accent, size = 44.dp, onChange = { ctrl.setEq(low = it) }, onReset = { ctrl.setEq(low = 0f) })
                ProDjRotaryKnob("MID", deck.eqMid, if (deck.killMid) DjRed else accent, size = 44.dp, onChange = { ctrl.setEq(mid = it) }, onReset = { ctrl.setEq(mid = 0f) })
                ProDjRotaryKnob("HIGH", deck.eqHigh, if (deck.killHigh) DjRed else accent, size = 44.dp, onChange = { ctrl.setEq(high = it) }, onReset = { ctrl.setEq(high = 0f) })
                ProDjRotaryKnob(deck.colorFxType.shortLabel, deck.filterValue, DjAmber, size = 46.dp, onChange = { ctrl.setFilter(it) }, onReset = { ctrl.setFilter(0f) })
                Column(verticalArrangement = Arrangement.spacedBy(3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    SmallHardwareToggle(deck.colorFxType.shortLabel, deck.colorFxType != DjColorFxType.FILTER, DjAmber) {
                        val all = DjColorFxType.entries; ctrl.setColorFxType(all[(all.indexOf(deck.colorFxType) + 1) % all.size])
                    }
                    SmallHardwareToggle("RST", false, Color.White) { ctrl.resetEqAndFilter() }
                }
            }

            // 4 Quick Hot Cues
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (slot in 0..3) {
                    val cueMs = deck.hotCuesMs[slot]; val col = HotCuePalette[slot]
                    Surface(
                        onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); ctrl.triggerHotCue(slot) },
                        modifier = Modifier.weight(1f).height(38.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = if (cueMs != null) col.copy(alpha = 0.28f) else Color(0xFF0E131D),
                        border = BorderStroke(1.2.dp, if (cueMs != null) col else DjBorder)
                    ) {
                        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (cueMs != null) "CUE ${slot + 1}" else "+ C${slot + 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                            if (cueMs != null) Text(formatDjTime(cueMs), color = col, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortraitDeckSwitchPill(
    deck: DjDeckUiState,
    accent: Color,
    selected: Boolean,
    onSelect: () -> Unit,
    onQuickPlay: () -> Unit,
    modifier: Modifier
) {
    Surface(
        onClick = onSelect,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(11.dp),
        color = if (selected) accent.copy(alpha = 0.20f) else DjPanel,
        border = BorderStroke(if (selected) 1.8.dp else 1.dp, if (selected) accent else DjBorder)
    ) {
        Row(modifier = Modifier.fillMaxSize().padding(horizontal = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(onClick = onQuickPlay, shape = CircleShape, color = if (deck.isPlaying) DjGreen.copy(alpha = 0.28f) else Color(0xFF0C121D), border = BorderStroke(1.2.dp, if (deck.isPlaying) DjGreen else accent.copy(alpha = 0.5f)), modifier = Modifier.size(28.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(if (deck.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = if (deck.isPlaying) DjGreen else Color.White, modifier = Modifier.size(17.dp)) }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("DECK ${deck.deckId.name} • ${String.format("%.1f", deck.effectiveBpm)}", color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                Text(deck.track?.title ?: "---", color = Color.White, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// =========================================================================
// 5B & 5C. פריסות מאונכות נוספות (Stacked Vertical + Dual Columns)
// =========================================================================

@Composable
private fun PortraitStackedDecksConsole(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean,
    onLoadDeck: (DjDeckId) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StackedHorizontalDeckCard(controller, controller.deckA, deckA, DeckACyan, isEn) { onLoadDeck(DjDeckId.A) }
        StackedHorizontalDeckCard(controller, controller.deckB, deckB, DeckBMagenta, isEn) { onLoadDeck(DjDeckId.B) }
    }
}

@Composable
private fun StackedHorizontalDeckCard(
    controller: ProDjConsoleController,
    ctrl: ProDjDeckController,
    deck: DjDeckUiState,
    accent: Color,
    isEn: Boolean,
    onLoadClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DjPanel).border(1.2.dp, accent.copy(alpha = if (deck.isPlaying) 0.55f else 0.24f), RoundedCornerShape(14.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("DECK ${deck.deckId.name}", color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                SmallHardwareToggle("LOAD", false, accent, onLoadClick)
                SmallHardwareToggle("SYNC", deck.isSyncActive, accent) { controller.syncDeck(deck.deckId) }
                SmallHardwareToggle("KSYNC", false, DjAmber) { controller.keySyncDeck(deck.deckId) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallHardwareToggle("BLD", deck.isBuildUpRunning, DjViolet) { ctrl.triggerFourBarBuildUpMacro() }
                SmallHardwareToggle("BRK", false, DjRed) { ctrl.triggerVinylBrake() }
                SmallHardwareToggle("🎧", deck.cueMonitorEnabled, DjAmber) { ctrl.toggleCueMonitor() }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ProDjJogWheel(deck, accent, diameter = 110.dp, onTouchStart = { ctrl.onJogTouchStart() }, onRotateDelta = { ctrl.onJogRotateDelta(it) }, onTouchEnd = { ctrl.onJogTouchEnd() })
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    PioneerCueCircleButton(deck, size = 48.dp, onDown = { ctrl.onCueButtonDown() }, onUp = { ctrl.onCueButtonUp() })
                    PioneerPlayCircleButton(deck.isPlaying, size = 52.dp, onClick = { ctrl.togglePlayPause() })
                    ProDjRotaryKnob(deck.colorFxType.shortLabel, deck.filterValue, DjAmber, size = 42.dp, onChange = { ctrl.setFilter(it) }, onReset = { ctrl.setFilter(0f) })
                }
                Slider(value = deck.pitchPercent, onValueChange = { ctrl.setPitchPercent(it) }, valueRange = -deck.pitchRange.maxPercent..deck.pitchRange.maxPercent, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = DjBorder), modifier = Modifier.height(24.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (slot in 0..3) {
                        val set = deck.hotCuesMs[slot] != null; val col = HotCuePalette[slot]
                        Surface(onClick = { ctrl.triggerHotCue(slot) }, modifier = Modifier.weight(1f).height(28.dp), shape = RoundedCornerShape(6.dp), color = if (set) col.copy(alpha = 0.28f) else Color(0xFF0E131D), border = BorderStroke(1.dp, if (set) col else DjBorder)) {
                            Box(contentAlignment = Alignment.Center) { Text(if (set) "C${slot + 1}" else "+${slot + 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PortraitDualColumnConsole(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean,
    onLoadDeck: (DjDeckId) -> Unit
) {
    Row(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ProDjCompactDeckColumn(controller, controller.deckA, deckA, DeckACyan, isEn, { onLoadDeck(DjDeckId.A) }, Modifier.weight(1f))
        ProDjCompactDeckColumn(controller, controller.deckB, deckB, DeckBMagenta, isEn, { onLoadDeck(DjDeckId.B) }, Modifier.weight(1f))
    }
}

@Composable
private fun ProDjCompactDeckColumn(
    controller: ProDjConsoleController,
    ctrl: ProDjDeckController,
    deck: DjDeckUiState,
    accent: Color,
    isEn: Boolean,
    onLoadClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).background(DjPanel).border(1.dp, accent.copy(alpha = if (deck.isPlaying) 0.50f else 0.22f), RoundedCornerShape(14.dp)).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallHardwareToggle("LOAD", false, accent, onLoadClick)
                SmallHardwareToggle("SYNC", deck.isSyncActive, accent) { controller.syncDeck(deck.deckId) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallHardwareToggle("Q", deck.quantizeEnabled, DjGreen) { ctrl.toggleQuantize() }
                SmallHardwareToggle("SLIP", deck.slipMode, DjViolet) { ctrl.toggleSlipMode() }
            }
        }
        ProDjJogWheel(deck, accent, diameter = 140.dp, onTouchStart = { ctrl.onJogTouchStart() }, onRotateDelta = { ctrl.onJogRotateDelta(it) }, onTouchEnd = { ctrl.onJogTouchEnd() })
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            SmallHardwareToggle(if (deck.vinylMode) "VNL" else "CDJ", deck.vinylMode, accent) { ctrl.toggleVinylMode() }
            SmallHardwareToggle("BRK", false, DjRed) { ctrl.triggerVinylBrake() }
            SmallHardwareToggle("BLD", deck.isBuildUpRunning, DjViolet) { ctrl.triggerFourBarBuildUpMacro() }
            SmallHardwareToggle("TAP", false, DjGreen) { ctrl.tapBpm() }
        }
        Slider(value = deck.pitchPercent, onValueChange = { ctrl.setPitchPercent(it) }, valueRange = -deck.pitchRange.maxPercent..deck.pitchRange.maxPercent, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = DjBorder), modifier = Modifier.height(24.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            PioneerCueCircleButton(deck, size = 48.dp, onDown = { ctrl.onCueButtonDown() }, onUp = { ctrl.onCueButtonUp() })
            PioneerPlayCircleButton(deck.isPlaying, size = 54.dp, onClick = { ctrl.togglePlayPause() })
        }
    }
}

// =========================================================================
// 6. פלטת Jog Wheel ממונעת + כפתורי CDJ CUE / PLAY + Vertical Hardware Fader
// =========================================================================

@Composable
private fun ProDjVerticalHardwareFader(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    bipolar: Boolean,
    onValueChange: (Float) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val minV = valueRange.start
    val maxV = valueRange.endInclusive
    val span = (maxV - minV).coerceAtLeast(0.001f)
    // Top = maxV (1.0), Bottom = minV (0.0)
    val normFromBottom = ((value - minV) / span).coerceIn(0f, 1f)
    var latestVal by remember(value) { mutableFloatStateOf(value) }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xFF0A0E15))
            .border(1.dp, DjBorder, RoundedCornerShape(6.dp))
            .pointerInput(minV, maxV) {
                detectTapGestures(onDoubleTap = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onReset()
                })
            }
            .pointerInput(minV, maxV) {
                detectVerticalDragGestures { change, dragAmount ->
                    change.consume()
                    val h = size.height.toFloat().coerceAtLeast(40f)
                    val prev = latestVal
                    val next = (prev - (dragAmount / h) * span).coerceIn(minV, maxV)
                    if (bipolar && ((prev < 0f && next >= 0f) || (prev > 0f && next <= 0f))) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    latestVal = next
                    onValueChange(next)
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(vertical = 6.dp)) {
            val cx = size.width * 0.5f
            // Scale tick marks
            for (t in 0..8) {
                val ty = size.height * (t / 8f)
                val isCenter = t == 4
                drawLine(
                    color = if (isCenter && bipolar) DjAmber.copy(alpha = 0.8f) else Color.White.copy(alpha = 0.16f),
                    start = Offset(2f, ty), end = Offset(size.width - 2f, ty),
                    strokeWidth = if (isCenter) 1.8f else 1f
                )
            }
            // Recessed center slot
            drawRoundRect(
                color = Color(0xFF05070B),
                topLeft = Offset(cx - 2.5.dp.toPx(), 0f),
                size = Size(5.dp.toPx(), size.height),
                cornerRadius = CornerRadius(3f, 3f)
            )
            // Illuminated fill bar
            val thumbY = size.height * (1f - normFromBottom)
            if (bipolar) {
                val midY = size.height * 0.5f
                drawRect(accent.copy(alpha = 0.65f), Offset(cx - 1.5.dp.toPx(), min(midY, thumbY)), Size(3.dp.toPx(), abs(thumbY - midY)))
            } else {
                drawRect(accent.copy(alpha = 0.65f), Offset(cx - 1.5.dp.toPx(), thumbY), Size(3.dp.toPx(), size.height - thumbY))
            }
            // Metallic DJ Fader Cap
            val capH = 14.dp.toPx()
            val capY = (thumbY - capH * 0.5f).coerceIn(0f, (size.height - capH).coerceAtLeast(0f))
            drawRoundRect(
                brush = Brush.verticalGradient(listOf(Color(0xFF475569), Color(0xFF1E293B), Color(0xFF334155)), startY = capY, endY = capY + capH),
                topLeft = Offset(2.dp.toPx(), capY),
                size = Size(size.width - 4.dp.toPx(), capH),
                cornerRadius = CornerRadius(4f, 4f)
            )
            drawLine(
                color = if (bipolar && abs(value) < 0.005f) DjAmber else Color.White,
                start = Offset(4.dp.toPx(), capY + capH * 0.5f),
                end = Offset(size.width - 4.dp.toPx(), capY + capH * 0.5f),
                strokeWidth = 2.dp.toPx()
            )
        }
    }
}

@Composable
private fun PioneerCueCircleButton(deck: DjDeckUiState, size: Dp, onDown: () -> Unit, onUp: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (deck.isCuePreviewHolding) DjAmber.copy(alpha = 0.34f) else Color(0xFF1D1A12))
            .border(2.2.dp, DjAmber, CircleShape)
            .pointerInput(deck.track?.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress); onDown()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                    }
                    onUp()
                }
            },
        contentAlignment = Alignment.Center
    ) { Text("CUE", color = if (deck.isCuePreviewHolding) Color.White else DjAmber, fontSize = if (size < 48.dp) 10.sp else 12.sp, fontWeight = FontWeight.Black) }
}

@Composable
private fun PioneerPlayCircleButton(isPlaying: Boolean, size: Dp, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val glow by animateColorAsState(if (isPlaying) DjGreen else Color(0xFF334155), label = "play_glow")
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (isPlaying) DjGreen.copy(alpha = 0.24f) else Color(0xFF111922))
            .border(2.5.dp, glow, CircleShape)
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onClick() },
        contentAlignment = Alignment.Center
    ) { Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = if (isPlaying) DjGreen else Color.White, modifier = Modifier.size(size * 0.52f)) }
}

@Composable
private fun ProDjJogWheel(
    deck: DjDeckUiState,
    accent: Color,
    diameter: Dp,
    onTouchStart: () -> Unit,
    onRotateDelta: (Float) -> Unit,
    onTouchEnd: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val scratchVel = deck.scratchVelocity
    val isScratchMoving = deck.isScratchAudioActive && abs(scratchVel) > 0.14f
    val isScratchBack = isScratchMoving && scratchVel < 0f

    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .pointerInput(deck.track?.id, deck.vinylMode) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width * 0.5f; val cy = size.height * 0.5f
                    var lastAngle = atan2(down.position.y - cy, down.position.x - cx)
                    var lastDirSign = 0
                    onTouchStart()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) { onTouchEnd(); break }
                        val curAngle = atan2(change.position.y - cy, change.position.x - cx)
                        var deltaRad = curAngle - lastAngle
                        if (deltaRad > PI) deltaRad -= (2.0 * PI).toFloat()
                        if (deltaRad < -PI) deltaRad += (2.0 * PI).toFloat()
                        lastAngle = curAngle
                        val deltaDeg = deltaRad * 180f / PI.toFloat()
                        if (abs(deltaDeg) > 0.15f) {
                            val curSign = if (deltaDeg < 0f) -1 else 1
                            if (lastDirSign != 0 && curSign != lastDirSign && abs(deltaDeg) > 1.2f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            lastDirSign = curSign
                            change.consume()
                            onRotateDelta(deltaDeg)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension * 0.5f
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFF283244), Color(0xFF141A24), Color(0xFF0A0D13)), center, r), r)
            val ringAlpha = when { deck.isTouchingJog || isScratchMoving -> 0.98f; deck.isPlaying -> 0.82f; else -> 0.30f }
            val ringCol = when {
                isScratchBack -> DjRed
                isScratchMoving -> DjAmber
                deck.isTouchingJog -> DjAmber
                else -> accent.copy(alpha = ringAlpha)
            }
            drawCircle(ringCol, r - 2.6.dp.toPx(), style = Stroke(2.6.dp.toPx()))

            // Dynamic Vinyl Scratch Velocity Arc around the outer rim!
            if (isScratchMoving) {
                val sweep = (scratchVel.coerceIn(-4.5f, 4.5f) / 4.5f) * 165f
                val arcInset = 6.dp.toPx()
                drawArc(
                    color = if (isScratchBack) DjRed else DjAmber,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(arcInset, arcInset),
                    size = Size(size.width - arcInset * 2f, size.height - arcInset * 2f),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            rotate(degrees = deck.jogAngleDeg, pivot = center) {
                drawCircle(Color(0xFF0A0D12), r * 0.86f)
                for (g in 4..9) drawCircle(Color.White.copy(alpha = if (g % 2 == 0) 0.07f else 0.03f), r * (0.38f + g * 0.048f), style = Stroke(1f))
                val dotR = r * 0.90f
                for (d in 0 until 24) {
                    val rad = (d * 15.0) * PI / 180.0
                    drawCircle(if (d % 6 == 0) ringCol else Color.White.copy(alpha = 0.25f), if (d % 6 == 0) 2.0f else 1.1f, Offset(center.x + cos(rad).toFloat() * dotR, center.y + sin(rad).toFloat() * dotR))
                }
                drawLine(ringCol.copy(alpha = 0.38f), center, Offset(center.x, center.y - r * 0.84f), 3.8.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White, Offset(center.x, center.y - r * 0.37f), Offset(center.x, center.y - r * 0.85f), 2.5.dp.toPx(), StrokeCap.Round)
            }
            drawCircle(DjChassis, r * 0.38f)
            drawCircle(ringCol.copy(alpha = 0.75f), r * 0.38f, style = Stroke(1.5.dp.toPx()))
        }

        Box(modifier = Modifier.size(diameter * 0.36f).clip(CircleShape).background(Color(0xFF0A0F18)), contentAlignment = Alignment.Center) {
            val artUrl = deck.track?.artworkUrl.orEmpty()
            if (artUrl.isNotBlank()) {
                ArtworkImage(artUrl, deck.track?.title ?: "", Modifier.fillMaxSize(), trackId = deck.track?.id ?: "", targetSizePx = 160)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (isScratchMoving) 0.62f else 0.44f)))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (isScratchMoving) {
                    Text(
                        text = if (isScratchBack) "◀◀ SCR" else "SCR ▶▶",
                        color = if (isScratchBack) DjRed else DjAmber,
                        fontSize = if (diameter < 120.dp) 8.5.sp else 10.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = String.format("%+.1fx", scratchVel),
                        color = Color.White,
                        fontSize = if (diameter < 120.dp) 7.5.sp else 8.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                } else {
                    Text(String.format("%.1f", deck.effectiveBpm), color = Color.White, fontSize = if (diameter < 120.dp) 9.5.sp else 11.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                    Text(deck.camelotKey, color = accent, fontSize = if (diameter < 120.dp) 7.5.sp else 8.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

// =========================================================================
// 7. מיקסר מלא + Master Studio EQ + Club Sub-Boost + Stereo Width + Metronome
// =========================================================================

@Composable
private fun ProDjFullMixerAndEqPanel(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    mixer: DjMixerUiState,
    isLandscape: Boolean,
    isEn: Boolean
) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Live 16-Band Master Real-Time Spectrum Analyzer + Talkover Duck + Panic Reset!
        Row(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF0A0F18)).border(1.dp, DjBorder, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Canvas(modifier = Modifier.weight(1f).height(34.dp)) {
                val bars = mixer.spectrumBars
                val n = bars.size.coerceAtLeast(1)
                val gap = 3.dp.toPx()
                val bw = ((size.width - gap * (n - 1)) / n.toFloat()).coerceAtLeast(2f)
                for (i in 0 until n) {
                    val h = (bars[i] * size.height).coerceIn(3f, size.height)
                    val col = when { i < 5 -> DjRed; i < 11 -> DeckACyan; else -> DjViolet }
                    drawRoundRect(
                        color = col.copy(alpha = 0.85f),
                        topLeft = Offset(i * (bw + gap), size.height - h),
                        size = Size(bw, h),
                        cornerRadius = CornerRadius(3f, 3f)
                    )
                }
            }
            SmallHardwareToggle(if (isEn) "DUCK -12" else "דיבור -12", mixer.talkoverDuckActive, DjAmber) { controller.toggleTalkoverDuck() }
            SmallHardwareToggle(if (isEn) "RESET" else "איפוס", false, DjRed) { controller.panicResetMixer() }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MixerChannelStripCard(controller.deckA, deckA, DeckACyan, isEn, Modifier.weight(1f))

            Column(
                modifier = Modifier.width(if (isLandscape) 110.dp else 76.dp).clip(RoundedCornerShape(14.dp)).background(DjPanel).border(1.dp, DjBorder, RoundedCornerShape(14.dp)).padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text("MASTER", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black)
                ProDjRotaryKnob("VOL", mixer.masterVolume / 1.2f, DjGreen, bipolar = false, size = 44.dp, onChange = { controller.setMasterVolume(it * 1.2f) }, onReset = { controller.setMasterVolume(0.95f) })
                ProDjLedVuMeter(mixer.masterPeakL, mixer.masterPeakR, height = 84.dp)
                SmallHardwareToggle("LIMIT", mixer.masterLimiterEnabled, DjGreen) { controller.toggleMasterLimiter() }
                SmallHardwareToggle("COMP", mixer.clubCompressorEnabled, DjViolet) { controller.toggleClubCompressor() }
                SmallHardwareToggle("AUTOG", mixer.autoGainEnabled, DeckACyan) { controller.toggleAutoGain() }
                SmallHardwareToggle("CLICK", mixer.metronomeEnabled, DjAmber) { controller.toggleMetronome() }
                SmallHardwareToggle("MONO", mixer.monoOutputEnabled, DjAmber) { controller.toggleMonoOutput() }
                SmallHardwareToggle("SPLIT", mixer.splitCueHeadphones, DjAmber) { controller.toggleSplitCue() }
            }

            MixerChannelStripCard(controller.deckB, deckB, DeckBMagenta, isEn, Modifier.weight(1f))
        }

        Card(colors = CardDefaults.cardColors(containerColor = DjPanel), shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, DjBorder), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (isEn) "MASTERING SUITE: 3-BAND EQ • SUB-BASS • CLARITY • STEREO WIDTH • CUE MIX" else "מאסטרינג אולפן: אקולייזר • סאב-בס • צלילות • רוחב סטריאו • אוזניות", color = Color(0xFF94A3B8), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ProDjRotaryKnob("M-LOW", mixer.masterEqLow, DjGreen, size = 42.dp, onChange = { controller.setMasterEq(low = it) }, onReset = { controller.setMasterEq(low = 0f) })
                    ProDjRotaryKnob("M-MID", mixer.masterEqMid, DjGreen, size = 42.dp, onChange = { controller.setMasterEq(mid = it) }, onReset = { controller.setMasterEq(mid = 0f) })
                    ProDjRotaryKnob("M-HI", mixer.masterEqHigh, DjGreen, size = 42.dp, onChange = { controller.setMasterEq(high = it) }, onReset = { controller.setMasterEq(high = 0f) })
                    ProDjRotaryKnob("SUB+", mixer.clubSubBoost, DjRed, bipolar = false, size = 42.dp, onChange = { controller.setClubSubBoost(it) }, onReset = { controller.setClubSubBoost(0f) })
                    ProDjRotaryKnob("CLAR", mixer.masterClarity, DjViolet, bipolar = false, size = 42.dp, onChange = { controller.setMasterClarity(it) }, onReset = { controller.setMasterClarity(0f) })
                    ProDjRotaryKnob("WIDE", mixer.stereoWidth / 1.6f, DeckACyan, bipolar = false, size = 42.dp, onChange = { controller.setStereoWidth(it * 1.6f) }, onReset = { controller.setStereoWidth(1.0f) })
                    ProDjRotaryKnob("🎧MIX", mixer.headphoneCueMix, DjAmber, bipolar = false, size = 42.dp, onChange = { controller.setHeadphoneCueMix(it) }, onReset = { controller.setHeadphoneCueMix(0.5f) })
                }
            }
        }
    }
}

@Composable
private fun MixerChannelStripCard(ctrl: ProDjDeckController, deck: DjDeckUiState, accent: Color, isEn: Boolean, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).background(DjPanel).border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("CH ${deck.deckId.name} (AG:${String.format("%.1f", deck.autoGainMultiplier)}x)", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Black)
            SmallHardwareToggle("🎧", deck.cueMonitorEnabled, DjAmber) { ctrl.toggleCueMonitor() }
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            DjColorFxType.entries.forEach { cfx -> SmallHardwareToggle(cfx.shortLabel, deck.colorFxType == cfx, DjAmber) { ctrl.setColorFxType(cfx) } }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ProDjRotaryKnob("TRIM", deck.trimGain / 1.8f, Color.White, bipolar = false, size = 40.dp, onChange = { ctrl.setTrimGain(it * 1.8f) }, onReset = { ctrl.setTrimGain(1.0f) })
            ProDjRotaryKnob(deck.colorFxType.shortLabel, deck.filterValue, DjAmber, size = 40.dp, onChange = { ctrl.setFilter(it) }, onReset = { ctrl.setFilter(0f) })
        }
        EqKnobWithKillRow("HIGH", deck.eqHigh, deck.killHigh, accent, { ctrl.setEq(high = it) }, { ctrl.setEq(high = 0f) }, { ctrl.toggleKill(2) })
        EqKnobWithKillRow("MID", deck.eqMid, deck.killMid, accent, { ctrl.setEq(mid = it) }, { ctrl.setEq(mid = 0f) }, { ctrl.toggleKill(1) })
        EqKnobWithKillRow("LOW", deck.eqLow, deck.killLow, accent, { ctrl.setEq(low = it) }, { ctrl.setEq(low = 0f) }, { ctrl.toggleKill(0) })
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Q", color = DjAmber, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            Slider(value = deck.filterResonance, onValueChange = { ctrl.setFilterResonance(it) }, valueRange = 0.707f..4.2f, colors = SliderDefaults.colors(thumbColor = DjAmber, activeTrackColor = DjAmber), modifier = Modifier.weight(1f).height(22.dp))
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (isEn) "VOL" else "עוצמה", color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            Slider(value = deck.channelVolume, onValueChange = { ctrl.setChannelVolume(it) }, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent), modifier = Modifier.weight(1f).height(24.dp))
        }
    }
}

@Composable
private fun EqKnobWithKillRow(label: String, value: Float, killed: Boolean, accent: Color, onChange: (Float) -> Unit, onReset: () -> Unit, onToggleKill: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
        ProDjRotaryKnob(label, value, if (killed) DjRed else accent, size = 40.dp, onChange = onChange, onReset = onReset)
        SmallHardwareToggle("KILL", killed, DjRed, onToggleKill)
    }
}

// =========================================================================
// 8. 8-Mode Performance Pads (Side-by-side in Landscape, Single-Deck Focus in Portrait!)
// =========================================================================

@Composable
private fun ProDjDualPadsAndLoopsPanel(
    deckACtrl: ProDjDeckController,
    deckBCtrl: ProDjDeckController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    focusedDeckId: DjDeckId,
    onSelectFocusedDeck: (DjDeckId) -> Unit,
    isPortrait: Boolean,
    deleteModeA: Boolean,
    deleteModeB: Boolean,
    onToggleDeleteA: () -> Unit,
    onToggleDeleteB: () -> Unit,
    sampler: ProDjSamplerEngine,
    mixer: DjMixerUiState,
    onToggleSamplerBank: () -> Unit,
    isEn: Boolean
) {
    if (isPortrait) {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallHardwareToggle("PADS DECK A", focusedDeckId == DjDeckId.A, DeckACyan) { onSelectFocusedDeck(DjDeckId.A) }
                SmallHardwareToggle("PADS DECK B", focusedDeckId == DjDeckId.B, DeckBMagenta) { onSelectFocusedDeck(DjDeckId.B) }
            }
            if (focusedDeckId == DjDeckId.A) {
                DeckPerformancePadsCard(deckACtrl, deckA, DeckACyan, deleteModeA, onToggleDeleteA, sampler, mixer, onToggleSamplerBank, isEn)
            } else {
                DeckPerformancePadsCard(deckBCtrl, deckB, DeckBMagenta, deleteModeB, onToggleDeleteB, sampler, mixer, onToggleSamplerBank, isEn)
            }
        }
    } else {
        // Landscape: Side-by-side Deck A Pads & Deck B Pads!
        Row(modifier = Modifier.fillMaxSize().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                DeckPerformancePadsCard(deckACtrl, deckA, DeckACyan, deleteModeA, onToggleDeleteA, sampler, mixer, onToggleSamplerBank, isEn)
            }
            Box(modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                DeckPerformancePadsCard(deckBCtrl, deckB, DeckBMagenta, deleteModeB, onToggleDeleteB, sampler, mixer, onToggleSamplerBank, isEn)
            }
        }
    }
}

@Composable
private fun DeckPerformancePadsCard(
    ctrl: ProDjDeckController,
    deck: DjDeckUiState,
    accent: Color,
    deleteMode: Boolean,
    onToggleDelete: () -> Unit,
    sampler: ProDjSamplerEngine,
    mixer: DjMixerUiState,
    onToggleSamplerBank: () -> Unit,
    isEn: Boolean
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DjPanel).border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("DECK ${deck.deckId.name} • ${if (isEn) deck.padMode.labelEn else deck.padMode.labelHe}", color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
            SmallHardwareToggle("Q", deck.quantizeEnabled, DjGreen) { ctrl.toggleQuantize() }
        }

        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DjPadMode.entries.forEach { mode -> SmallHardwareToggle(if (isEn) mode.labelEn else mode.labelHe, deck.padMode == mode, accent) { ctrl.setPadMode(mode) } }
        }

        when (deck.padMode) {
            DjPadMode.HOT_CUE -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (deleteMode) (if (isEn) "Tap pad to DELETE" else "לחץ למחיקה") else (if (isEn) "Set / Jump (Quantized)" else "קביעה / קפיצה מיידית"), color = if (deleteMode) DjRed else Color(0xFF94A3B8), fontSize = 10.5.sp)
                    SmallHardwareToggle(if (isEn) "DEL" else "מחק", deleteMode, DjRed, onToggleDelete)
                }
                for (row in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (col in 0..3) {
                            val idx = row * 4 + col; val cueMs = deck.hotCuesMs[idx]; val padCol = HotCuePalette[idx]
                            val cueLbl = deck.hotCueLabels.getOrNull(idx).orEmpty().ifBlank { "CUE ${idx + 1}" }
                            Box(
                                modifier = Modifier
                                    .weight(1f).height(52.dp).clip(RoundedCornerShape(9.dp))
                                    .background(if (cueMs != null) padCol.copy(alpha = 0.28f) else Color(0xFF0D121B))
                                    .border(1.4.dp, if (cueMs != null) padCol else DjBorder, RoundedCornerShape(9.dp))
                                    .pointerInput(idx, deleteMode) {
                                        detectTapGestures(
                                            onTap = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); if (deleteMode) ctrl.clearHotCue(idx) else ctrl.triggerHotCue(idx) },
                                            onLongPress = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); ctrl.cycleHotCueLabel(idx) }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(cueLbl, color = if (cueMs != null) Color.White else Color(0xFF64748B), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                    Text(if (cueMs != null) formatDjTime(cueMs) else "--:--", color = if (cueMs != null) padCol else Color(0xFF475569), fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.AUTO_LOOP -> {
                val loopSizes = listOf(0.0625f to "1/16", 0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1", 2f to "2", 4f to "4", 8f to "8")
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (c in 0..3) {
                            val (beats, lbl) = loopSizes[r * 4 + c]; val active = deck.loopActive && deck.loopBeats == beats
                            Surface(onClick = { ctrl.toggleAutoLoop(beats) }, modifier = Modifier.weight(1f).height(44.dp), shape = RoundedCornerShape(9.dp), color = if (active) DjGreen.copy(alpha = 0.30f) else Color(0xFF0D121B), border = BorderStroke(1.3.dp, if (active) DjGreen else DjBorder)) {
                                Box(contentAlignment = Alignment.Center) { Text("$lbl B", color = if (active) DjGreen else Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold) }
                            }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SmallHardwareToggle("IN", false, DjGreen) { ctrl.setLoopIn() }
                    SmallHardwareToggle("OUT", deck.loopActive, DjGreen) { ctrl.setLoopOut() }
                    SmallHardwareToggle("◄MV", false, DjAmber) { ctrl.moveLoop(-1) }
                    SmallHardwareToggle("MV►", false, DjAmber) { ctrl.moveLoop(+1) }
                    SmallHardwareToggle("÷2", false, DjAmber) { ctrl.halveLoop() }
                    SmallHardwareToggle("×2", false, DjAmber) { ctrl.doubleLoop() }
                    SmallHardwareToggle("EXIT", false, DjRed) { ctrl.exitLoop() }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SmallHardwareToggle("«32", false, accent) { ctrl.beatJump(-32f) }
                    SmallHardwareToggle("«16", false, accent) { ctrl.beatJump(-16f) }
                    SmallHardwareToggle("«8", false, accent) { ctrl.beatJump(-8f) }
                    SmallHardwareToggle("«4", false, accent) { ctrl.beatJump(-4f) }
                    SmallHardwareToggle("‹1", false, accent) { ctrl.beatJump(-1f) }
                    SmallHardwareToggle("1›", false, accent) { ctrl.beatJump(1f) }
                    SmallHardwareToggle("4»", false, accent) { ctrl.beatJump(4f) }
                    SmallHardwareToggle("16»", false, accent) { ctrl.beatJump(16f) }
                    SmallHardwareToggle("32»", false, accent) { ctrl.beatJump(32f) }
                    SmallHardwareToggle("REL", false, DjGreen) { ctrl.reloopLast() }
                }
            }

            DjPadMode.LOOP_ROLL -> {
                val rolls = listOf(0.03125f to "1/32", 0.0625f to "1/16", 0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1 B", 2f to "2 B", 4f to "4 B")
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (c in 0..3) {
                            val (b, lbl) = rolls[r * 4 + c]
                            MomentaryHoldPad(lbl, deck.activeRollBeats == b, DjViolet, Modifier.weight(1f), { ctrl.startLoopRoll(b) }, { ctrl.stopLoopRoll() })
                        }
                    }
                }
            }

            DjPadMode.SCRATCH -> {
                Text(
                    text = if (isEn) "8 Real Vinyl Scratch Routines performed live on the track!" else "8 תבניות סקראץ' אמיתיות המבוצעות לייב על אודיו השיר!",
                    color = Color(0xFF94A3B8), fontSize = 10.5.sp
                )
                val patterns = DjAutoScratchPattern.entries
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (c in 0..3) {
                            val pat = patterns[r * 4 + c]
                            val col = Color(pat.colorHex)
                            val running = deck.activeScratchPattern == pat
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    ctrl.triggerAutoScratchPattern(pat)
                                },
                                modifier = Modifier.weight(1f).height(52.dp),
                                shape = RoundedCornerShape(9.dp),
                                color = if (running) col.copy(alpha = 0.45f) else col.copy(alpha = 0.18f),
                                border = BorderStroke(if (running) 1.8.dp else 1.2.dp, if (running) Color.White else col)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                                    Text(
                                        text = if (isEn) pat.labelEn else pat.labelHe,
                                        color = Color.White,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Black,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2
                                    )
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.SLICER -> {
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (c in 0..3) {
                            val idx = r * 4 + c; val isNow = deck.isPlaying && deck.activeSliceIndex == idx
                            Surface(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); ctrl.triggerSlicePad(idx) }, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(9.dp), color = if (isNow) DjRed.copy(alpha = 0.55f) else Color(0xFF1A1018), border = BorderStroke(1.5.dp, if (isNow) Color.White else DjRed.copy(alpha = 0.65f))) {
                                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("SLICE ${idx + 1}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                    Text("BEAT ${idx + 1}", color = if (isNow) Color.White else DjAmber, fontSize = 8.5.sp)
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.PITCH_PLAY -> {
                val semis = listOf(-4, -2, -1, 0, +2, +4, +5, +7)
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (c in 0..3) {
                            val st = semis[r * 4 + c]; val isRoot = st == 0; val active = deck.semitoneShift == st
                            Surface(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); ctrl.triggerPitchPlayPad(st) }, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(9.dp), color = when { active -> accent.copy(alpha = 0.40f); isRoot -> Color.White.copy(alpha = 0.16f); else -> Color(0xFF0D121B) }, border = BorderStroke(1.4.dp, if (isRoot) Color.White else accent)) {
                                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(if (st > 0) "+$st st" else "$st st", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                                    if (isRoot) Text("ROOT", color = DjAmber, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.TONE_FX -> {
                val fxLabels = listOf("ECHO FRZ" to DeckACyan, "AIR BRK" to DjRed, "BACKSPIN" to DjAmber, "WASH OUT" to DjViolet, "CUT MUTE" to DjRed, "STUT 1/8" to DjGreen, "JET SWP" to DeckBMagenta, "SHIMMER" to DeckACyan)
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (c in 0..3) {
                            val idx = r * 4 + c; val (lbl, col) = fxLabels[idx]
                            MomentaryHoldPad(lbl, false, col, Modifier.weight(1f), { ctrl.triggerInstantToneFx(idx, true) }, { ctrl.triggerInstantToneFx(idx, false) })
                        }
                    }
                }
            }

            DjPadMode.SAVED_LOOPS -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (deleteMode) (if (isEn) "Tap to DELETE" else "לחץ למחיקה") else (if (isEn) "Tap=Load • Long=Auto-Arm" else "לחיצה=הפעל • ארוכה=דריכה אוטומטית"), color = if (deleteMode) DjRed else Color(0xFF94A3B8), fontSize = 10.sp)
                    SmallHardwareToggle(if (isEn) "DEL" else "מחק", deleteMode, DjRed, onToggleDelete)
                }
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (c in 0..3) {
                            val idx = r * 4 + c; val lp = deck.savedLoops[idx]
                            Box(
                                modifier = Modifier
                                    .weight(1f).height(50.dp).clip(RoundedCornerShape(9.dp))
                                    .background(when { lp?.autoArm == true -> DjAmber.copy(alpha = 0.28f); lp != null -> DjGreen.copy(alpha = 0.25f); else -> Color(0xFF0D121B) })
                                    .border(1.3.dp, when { lp?.autoArm == true -> DjAmber; lp != null -> DjGreen; else -> DjBorder }, RoundedCornerShape(9.dp))
                                    .pointerInput(idx, deleteMode, lp) {
                                        detectTapGestures(
                                            onTap = { if (deleteMode) ctrl.clearSavedLoop(idx) else ctrl.triggerSavedLoop(idx) },
                                            onLongPress = { if (lp != null) ctrl.toggleSavedLoopAutoArm(idx) }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(if (lp?.autoArm == true) "AUTO ${idx + 1}" else "LOOP ${idx + 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(if (lp != null) "${lp.beats}B • ${formatDjTime(lp.startMs)}" else "+ SAVE", color = if (lp?.autoArm == true) DjAmber else if (lp != null) DjGreen else Color(0xFF64748B), fontSize = 8.sp)
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.SAMPLER -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (mixer.samplerBankB) "BANK B (9–16)" else "BANK A (1–8)", color = DjAmber, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    SmallHardwareToggle(if (mixer.samplerBankB) "BANK B" else "BANK A", mixer.samplerBankB, DjAmber, onToggleSamplerBank)
                }
                val bankPads = DjSamplerPad.entries.filter { it.bank == (if (mixer.samplerBankB) 1 else 0) }
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (c in 0..3) {
                            val pad = bankPads[r * 4 + c]; val col = Color(pad.colorHex)
                            val customTitle = mixer.customPadNames[pad.ordinal]
                            Surface(onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); sampler.triggerPad(pad) }, modifier = Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(9.dp), color = col.copy(alpha = 0.22f), border = BorderStroke(1.3.dp, col)) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                                    Text(customTitle ?: (if (isEn) pad.titleEn else pad.titleHe), color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MomentaryHoldPad(label: String, active: Boolean, color: Color, modifier: Modifier, onPressStart: () -> Unit, onPressEnd: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val lit = active || pressed
    Box(
        modifier = modifier.height(50.dp).clip(RoundedCornerShape(9.dp)).background(if (lit) color.copy(alpha = 0.42f) else Color(0xFF0D121B)).border(1.4.dp, if (lit) Color.White else color.copy(alpha = 0.7f), RoundedCornerShape(9.dp))
            .pointerInput(label) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pressed = true; onPressStart()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                    }
                    pressed = false; onPressEnd()
                }
            },
        contentAlignment = Alignment.Center
    ) { Text(label, color = if (lit) Color.White else color, fontSize = 10.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.padding(3.dp)) }
}

// =========================================================================
// 9. פאנל 16 אפקטי Beat FX + FREEZE + XY Touchpad (2-Col in Landscape!)
// =========================================================================

@Composable
private fun ProDjDualFxAndXyPanel(
    deckACtrl: ProDjDeckController,
    deckBCtrl: ProDjDeckController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isLandscape: Boolean,
    isEn: Boolean
) {
    var selectedFxDeck by remember { mutableStateOf(DjDeckId.A) }
    val ctrl = if (selectedFxDeck == DjDeckId.A) deckACtrl else deckBCtrl
    val deck = if (selectedFxDeck == DjDeckId.A) deckA else deckB
    val accent = if (selectedFxDeck == DjDeckId.A) DeckACyan else DeckBMagenta

    val controlsContent: @Composable (Modifier) -> Unit = { mod ->
        Column(modifier = mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    SmallHardwareToggle("FX A", selectedFxDeck == DjDeckId.A, DeckACyan) { selectedFxDeck = DjDeckId.A }
                    SmallHardwareToggle("FX B", selectedFxDeck == DjDeckId.B, DeckBMagenta) { selectedFxDeck = DjDeckId.B }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    SmallHardwareToggle("FREEZE", deck.fxFreeze, DjAmber) { ctrl.setFxFreeze(!deck.fxFreeze) }
                    SmallHardwareToggle(if (deck.fxEnabled) "FX ON" else "FX OFF", deck.fxEnabled, DjGreen) { ctrl.toggleFxEnabled() }
                }
            }

            // 16 Studio Beat FX Wrap/Scroll Selector
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                DjFxType.entries.chunked(4).forEach { rowFx ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        rowFx.forEach { fx ->
                            val sel = deck.fxType == fx
                            Surface(onClick = { ctrl.setFxType(fx) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(8.dp), color = if (sel) accent.copy(alpha = 0.28f) else DjPanel, border = BorderStroke(1.dp, if (sel) accent else DjBorder)) {
                                Text(if (isEn) fx.labelEn else fx.labelHe, color = if (sel) Color.White else Color(0xFF94A3B8), fontSize = 9.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.padding(vertical = 6.dp, horizontal = 3.dp))
                            }
                        }
                        repeat(4 - rowFx.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Beat:" else "ביט:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1", 2f to "2").forEach { (div, lbl) ->
                        SmallHardwareToggle(lbl, deck.fxBeatDivision == div, accent) { ctrl.setFxBeatDivision(div) }
                    }
                }
            }

            // Pioneer DJM-V10 3-Band FX Frequency Isolator!
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "FX Band Iso:" else "תדרי FX:", color = Color(0xFF94A3B8), fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    SmallHardwareToggle("FX LOW", deck.fxBandLow, DjRed) { ctrl.toggleFxBand(0) }
                    SmallHardwareToggle("FX MID", deck.fxBandMid, DjGreen) { ctrl.toggleFxBand(1) }
                    SmallHardwareToggle("FX HI", deck.fxBandHigh, DeckACyan) { ctrl.toggleFxBand(2) }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("WET ${(deck.fxWetDry * 100).toInt()}%", color = accent, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                Slider(value = deck.fxWetDry, onValueChange = { ctrl.setFxWetDry(it) }, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent), modifier = Modifier.weight(1f).height(26.dp))
            }

            // Secondary Chained FX2 Slot (Run 2 FX Simultaneously!)
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF0E1420)).border(1.dp, if (deck.fx2Enabled) DjViolet else DjBorder, RoundedCornerShape(10.dp)).padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "FX2 CHAIN (2ND SLOT)" else "אפקט משני FX2 (שרשור כפול)", color = DjViolet, fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                    SmallHardwareToggle(if (deck.fx2Enabled) "FX2 ON" else "FX2 OFF", deck.fx2Enabled, DjViolet) { ctrl.toggleFx2Enabled() }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(DjFxType.NONE, DjFxType.REVERB, DjFxType.ECHO, DjFxType.HPF_ECHO, DjFxType.OVERDRIVE, DjFxType.GATER, DjFxType.CHORUS).forEach { fx2 ->
                        SmallHardwareToggle(if (isEn) fx2.labelEn else fx2.labelHe, deck.fx2Type == fx2, DjViolet) { ctrl.setFx2Type(fx2) }
                    }
                }
                if (deck.fx2Enabled) {
                    Slider(value = deck.fx2WetDry, onValueChange = { ctrl.setFx2WetDry(it) }, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = DjViolet, activeTrackColor = DjViolet), modifier = Modifier.fillMaxWidth().height(22.dp))
                }
            }
        }
    }

    val xyPadBox: @Composable (Modifier) -> Unit = { mod ->
        Box(
            modifier = mod
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF0A0F18))
                .border(1.5.dp, if (deck.fxEnabled) accent else DjBorder, RoundedCornerShape(14.dp))
                .pointerInput(selectedFxDeck) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!deck.fxEnabled && deck.fxType != DjFxType.NONE) ctrl.toggleFxEnabled()
                        ctrl.setFxXY(down.position.x / size.width, 1f - (down.position.y / size.height))
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            ch.consume()
                            ctrl.setFxXY(ch.position.x / size.width, 1f - (ch.position.y / size.height))
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val stepX = size.width / 6f; val stepY = size.height / 4f
                for (i in 1..5) drawLine(DjBorder.copy(alpha = 0.45f), Offset(i * stepX, 0f), Offset(i * stepX, size.height), 1f)
                for (j in 1..3) drawLine(DjBorder.copy(alpha = 0.45f), Offset(0f, j * stepY), Offset(size.width, j * stepY), 1f)
                val px = deck.fxParamX * size.width; val py = (1f - deck.fxParamY) * size.height
                drawLine(accent.copy(alpha = 0.55f), Offset(px, 0f), Offset(px, size.height), 1.6f)
                drawLine(accent.copy(alpha = 0.55f), Offset(0f, py), Offset(size.width, py), 1.6f)
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.55f), Color.Transparent), Offset(px, py), 40.dp.toPx()), 40.dp.toPx(), Offset(px, py))
                drawCircle(accent, 9.dp.toPx(), Offset(px, py)); drawCircle(Color.White, 3.5.dp.toPx(), Offset(px, py))
            }
            Text("XY PAD • ${if (isEn) deck.fxType.labelEn else deck.fxType.labelHe} (${(deck.fxParamX * 100).toInt()}%, ${(deck.fxParamY * 100).toInt()}%)", color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.TopStart).padding(8.dp))
        }
    }

    if (isLandscape) {
        Row(modifier = Modifier.fillMaxSize().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            controlsContent(Modifier.weight(1.1f).fillMaxHeight().verticalScroll(rememberScrollState()))
            xyPadBox(Modifier.weight(0.9f).fillMaxHeight())
        }
    } else {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            controlsContent(Modifier.fillMaxWidth())
            xyPadBox(Modifier.fillMaxWidth().height(175.dp))
        }
    }
}

// =========================================================================
// 10. פאנל 4-Band Stems + 1-Tap Mashups (Side-by-side in Landscape!)
// =========================================================================

@Composable
private fun ProDjDualStemsPanel(controller: ProDjConsoleController, deckA: DjDeckUiState, deckB: DjDeckUiState, isLandscape: Boolean, isEn: Boolean) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { controller.applyStemMashupAOverB() }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = DeckACyan.copy(alpha = 0.25f), contentColor = Color.White), border = BorderStroke(1.dp, DeckACyan), contentPadding = PaddingValues(vertical = 6.dp)) {
                Text(if (isEn) "Vocals A + Beat B" else "שירה A + קצב B", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
            Button(onClick = { controller.applyStemMashupBOverA() }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = DeckBMagenta.copy(alpha = 0.25f), contentColor = Color.White), border = BorderStroke(1.dp, DeckBMagenta), contentPadding = PaddingValues(vertical = 6.dp)) {
                Text(if (isEn) "Vocals B + Beat A" else "שירה B + קצב A", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        if (isLandscape) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { DeckFourBandStemCard(controller.deckA, deckA, DeckACyan, isEn) }
                Box(Modifier.weight(1f)) { DeckFourBandStemCard(controller.deckB, deckB, DeckBMagenta, isEn) }
            }
        } else {
            DeckFourBandStemCard(controller.deckA, deckA, DeckACyan, isEn)
            DeckFourBandStemCard(controller.deckB, deckB, DeckBMagenta, isEn)
        }
    }
}

@Composable
private fun DeckFourBandStemCard(ctrl: ProDjDeckController, deck: DjDeckUiState, accent: Color, isEn: Boolean) {
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DjPanel).border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("DECK ${deck.deckId.name} • ${deck.track?.title ?: "---"}", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            SmallHardwareToggle("FULL", deck.stemMode == DjStemMode.FULL, DjGreen) { ctrl.setStemMode(DjStemMode.FULL) }
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(DjStemMode.VOCALS, DjStemMode.INSTRUMENTAL, DjStemMode.BASS, DjStemMode.DRUMS).forEach { m -> SmallHardwareToggle(if (isEn) m.labelEn else m.labelHe, deck.stemMode == m, accent) { ctrl.setStemMode(m) } }
        }
        StemFaderRow(if (isEn) "VOCALS" else "שירה", deck.stemVocals, deck.muteVocals, DeckACyan, { ctrl.setStemLevel(vocals = it) }, { ctrl.toggleStemMute(0) })
        StemFaderRow(if (isEn) "DRUMS" else "תופים", deck.stemDrums, deck.muteDrums, DjAmber, { ctrl.setStemLevel(drums = it) }, { ctrl.toggleStemMute(1) })
        StemFaderRow(if (isEn) "BASS" else "בס", deck.stemBass, deck.muteBass, DjRed, { ctrl.setStemLevel(bass = it) }, { ctrl.toggleStemMute(2) })
        StemFaderRow(if (isEn) "MELODY" else "מנגינה", deck.stemMelody, deck.muteMelody, DjViolet, { ctrl.setStemLevel(melody = it) }, { ctrl.toggleStemMute(3) })
    }
}

@Composable
private fun StemFaderRow(label: String, value: Float, muted: Boolean, color: Color, onChange: (Float) -> Unit, onToggleMute: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(onClick = onToggleMute, shape = RoundedCornerShape(7.dp), color = if (muted) DjRed.copy(alpha = 0.28f) else color.copy(alpha = 0.20f), border = BorderStroke(1.dp, if (muted) DjRed else color), modifier = Modifier.width(64.dp)) {
            Text(if (muted) "MUTE" else label, color = if (muted) DjRed else Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 4.dp))
        }
        Slider(value = if (muted) 0f else value, onValueChange = onChange, valueRange = 0f..1.4f, colors = SliderDefaults.colors(thumbColor = if (muted) DjRed else color, activeTrackColor = if (muted) DjRed else color, inactiveTrackColor = DjBorder), modifier = Modifier.weight(1f).height(24.dp))
        Text("${((if (muted) 0f else value) * 100).toInt()}%", color = Color(0xFF94A3B8), fontSize = 9.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(32.dp))
    }
}

// =========================================================================
// 11. יוצר מקצבים מקצועי 6 שכבות x 16 צעדים + חיפוש והורדת צלילים מאתרים אמיתיים לכל שכבה!
// =========================================================================

@Composable
private fun ProDjDrumMachinePanel(
    sequencer: ProDjDrumSequencer,
    drumState: DjDrumSequencerState,
    loadingKitName: String?,
    masterBpm: Float,
    isLandscape: Boolean,
    isEn: Boolean,
    onLoadHardwareKit: (HardwareDrumKitPreset) -> Unit,
    onOpenLaneSoundPicker: (Int) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var expandedLaneIdx by remember { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Row 1: PLAY/STOP + LIVE REC + BPM + 4 Pattern Banks (A/B/C/D) + COPY + Speed + Randomize!
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = { sequencer.togglePlay() },
                colors = ButtonDefaults.buttonColors(containerColor = if (drumState.isPlaying) DjRed else DjGreen, contentColor = Color.Black),
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 4.dp)
            ) {
                Icon(if (drumState.isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(3.dp))
                Text(if (drumState.isPlaying) (if (isEn) "STOP" else "עצור") else (if (isEn) "PLAY" else "נגן"), fontWeight = FontWeight.Black, fontSize = 11.sp)
            }
            SmallHardwareToggle(if (isEn) "● REC" else "● הקלט", drumState.liveRecordArmed, DjRed) { sequencer.toggleLiveRecord() }
            Text(String.format("%.0f", masterBpm * drumState.speedMult), color = DeckACyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.ExtraBold)

            // 4 Pattern Banks A / B / C / D
            listOf("A", "B", "C", "D").forEachIndexed { idx, lbl ->
                SmallHardwareToggle(lbl, drumState.activePatternSlot == idx, DeckACyan) { sequencer.selectPatternBank(idx) }
            }
            SmallHardwareToggle(if (isEn) "CPY→" else "העתק→", false, Color.White) { sequencer.copyPatternToNextBank() }
            SmallHardwareToggle("${drumState.speedMult}x", drumState.speedMult != 1.0f, DjAmber) { sequencer.cycleSpeedMult() }
            SmallHardwareToggle(if (isEn) "🎲 RND" else "🎲 אקראי", false, DjViolet) { sequencer.randomizeGroove() }
        }

        // Row 2: 10 Genre Presets + Master Vol & Swing Sliders
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DjDrumPreset.entries.forEach { preset ->
                SmallHardwareToggle(if (isEn) preset.labelEn else preset.labelHe, drumState.activePreset == preset, DjAmber) {
                    sequencer.applyPreset(preset)
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (isEn) "VOL ${(drumState.volume * 100).toInt()}%" else "עוצמה ${(drumState.volume * 100).toInt()}%", color = DjAmber, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            Slider(value = drumState.volume, onValueChange = { sequencer.setVolume(it) }, valueRange = 0.05f..1f, colors = SliderDefaults.colors(thumbColor = DjAmber, activeTrackColor = DjAmber), modifier = Modifier.weight(1f).height(22.dp))
            Text("SWING ${(drumState.swingPercent * 100).toInt()}%", color = DeckACyan, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            Slider(value = drumState.swingPercent, onValueChange = { sequencer.setSwing(it) }, valueRange = 0f..0.38f, colors = SliderDefaults.colors(thumbColor = DeckACyan, activeTrackColor = DeckACyan), modifier = Modifier.weight(1f).height(22.dp))
        }

        // Row 3: 1-Tap Authentic Hardware Drum Machine Kits (Downloads & assigns all 6 layers from TR-808, TR-909, MPC60, LinnDrum, DMX, SP-12!)
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (loadingKitName != null) (if (isEn) "Loading $loadingKitName..." else "טוען $loadingKitName...")
                else (if (isEn) "KITS:" else "קיטים מלאים:"),
                color = if (loadingKitName != null) DjAmber else DjGreen,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Black
            )
            HARDWARE_DRUM_KITS.forEach { kit ->
                val isLoadingThis = loadingKitName == kit.displayName
                Surface(
                    onClick = { onLoadHardwareKit(kit) },
                    shape = RoundedCornerShape(7.dp),
                    color = if (isLoadingThis) DjAmber.copy(alpha = 0.30f) else Color(0xFF101B29),
                    border = BorderStroke(1.dp, if (isLoadingThis) DjAmber else DjGreen.copy(alpha = 0.55f))
                ) {
                    Text(
                        text = kit.displayName,
                        color = if (isLoadingThis) DjAmber else Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.5.dp)
                    )
                }
            }
        }

        // 6 Studio Drum Layers (Each with Online Pro Sound Search/Download, Audition Hit, Mute, Solo, Pitch, Volume & 16 Velocity Steps!)
        DJ_DRUM_LANES.forEach { laneInfo ->
            val lane = laneInfo.index
            val col = Color(laneInfo.colorHex)
            val muted = drumState.mutedLanes[lane]
            val soloed = drumState.soloLanes[lane]
            val customName = drumState.customLaneSoundNames[lane]
            val isExpanded = expandedLaneIdx == lane

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(DjPanel)
                    .border(1.dp, col.copy(alpha = if (muted) 0.16f else 0.50f), RoundedCornerShape(11.dp))
                    .padding(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Layer Header: Live Hit Audition Pad | Online Sound Search/Download Button | M / S / Tune Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // Tap to Audition / Finger-Drum Record this Layer!
                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            sequencer.triggerLaneHit(lane, velocityLevel = 2, recordIfArmed = true)
                        },
                        shape = RoundedCornerShape(7.dp),
                        color = col.copy(alpha = 0.28f),
                        border = BorderStroke(1.2.dp, col)
                    ) {
                        Text(
                            text = if (isEn) laneInfo.defaultNameEn else laneInfo.defaultNameHe,
                            color = Color.White,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Black,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        )
                    }

                    // Per-Layer Online Pro Sound Search & Download Button!
                    Surface(
                        onClick = { onOpenLaneSoundPicker(lane) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(7.dp),
                        color = if (customName != null) DjGreen.copy(alpha = 0.18f) else Color(0xFF0E1420),
                        border = BorderStroke(1.dp, if (customName != null) DjGreen else DjBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (customName != null) Icons.Rounded.CloudDone else Icons.Rounded.Search,
                                contentDescription = null,
                                tint = if (customName != null) DjGreen else DjAmber,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = customName ?: (if (isEn) "Browse Online Sound..." else "חפש והורד צליל לשכבה..."),
                                color = if (customName != null) Color.White else Color(0xFFAAB6C8),
                                fontSize = 9.5.sp,
                                fontWeight = if (customName != null) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    SmallHardwareToggle("M", muted, DjRed) { sequencer.toggleLaneMute(lane) }
                    SmallHardwareToggle("S", soloed, DjAmber) { sequencer.toggleLaneSolo(lane) }
                    SmallHardwareToggle(if (isExpanded) "▲" else "⚙", isExpanded, DeckACyan) {
                        expandedLaneIdx = if (isExpanded) null else lane
                    }
                }

                // Expandable Per-Layer Mixer: Volume, Pitch (-12..+12st), Pattern Shift (◄ / ►), Reset Sound
                if (isExpanded) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF0B101A)).padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text("V:${(drumState.laneVolumes[lane] * 100).toInt()}%", color = col, fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                        Slider(value = drumState.laneVolumes[lane], onValueChange = { sequencer.setLaneVolume(lane, it) }, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = col, activeTrackColor = col), modifier = Modifier.weight(1f).height(20.dp))
                        SmallHardwareToggle("♭", false, DjAmber) { sequencer.setLanePitch(lane, drumState.lanePitches[lane] - 1) }
                        Text("${if (drumState.lanePitches[lane] > 0) "+" else ""}${drumState.lanePitches[lane]}", color = DjAmber, fontSize = 9.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.clickable { sequencer.setLanePitch(lane, 0) })
                        SmallHardwareToggle("♯", false, DjAmber) { sequencer.setLanePitch(lane, drumState.lanePitches[lane] + 1) }
                        SmallHardwareToggle("◄", false, Color.White) { sequencer.shiftLanePattern(lane, -1) }
                        SmallHardwareToggle("►", false, Color.White) { sequencer.shiftLanePattern(lane, +1) }
                        if (customName != null) {
                            SmallHardwareToggle("RST", false, DjRed) { sequencer.resetLaneToDefaultSound(lane) }
                        }
                    }
                }

                // 16 Velocity-Sensitive Steps (Single row in Landscape, 2x8 rows in Portrait!)
                if (isLandscape) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (stepIdx in 0 until 16) {
                            DrumStepCell(drumState.grid[lane][stepIdx], drumState.isPlaying && drumState.currentStep == stepIdx, stepIdx, col, muted, Modifier.weight(1f)) {
                                sequencer.toggleStep(lane, stepIdx)
                            }
                        }
                    }
                } else {
                    for (half in 0..1) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.5.dp)) {
                            for (s in 0 until 8) {
                                val stepIdx = half * 8 + s
                                DrumStepCell(drumState.grid[lane][stepIdx], drumState.isPlaying && drumState.currentStep == stepIdx, stepIdx, col, muted, Modifier.weight(1f)) {
                                    sequencer.toggleStep(lane, stepIdx)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrumStepCell(
    level: Int, // 0=Off, 1=Normal, 2=Accent!
    isCursor: Boolean,
    stepIdx: Int,
    color: Color,
    muted: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val active = level > 0
    val isAccent = level >= 2
    val bg = when {
        isCursor && active -> Color.White
        isAccent -> color.copy(alpha = if (muted) 0.30f else 0.96f)
        active -> color.copy(alpha = if (muted) 0.20f else 0.56f)
        isCursor -> color.copy(alpha = 0.28f)
        stepIdx % 4 == 0 -> Color(0xFF1A2233)
        else -> Color(0xFF0E131D)
    }
    Box(
        modifier = modifier
            .height(26.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(bg)
            .border(
                width = if (isCursor || isAccent) 1.4.dp else 1.dp,
                color = if (isCursor) Color.White else if (isAccent) Color.White.copy(alpha = 0.85f) else if (active) color else DjBorder,
                shape = RoundedCornerShape(5.dp)
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (isAccent) "★" else "${stepIdx + 1}",
            color = if (isCursor && active) Color.Black else Color.White.copy(alpha = if (active) 0.95f else 0.55f),
            fontSize = 8.sp,
            fontWeight = FontWeight.Black
        )
    }
}

// =========================================================================
// 11B. חלון חיפוש והורדת צלילי מקצבים ומכונות תופים מקצועיות (TR-808, TR-909, MPC60, Dirt-Samples, SP-12, VCSL)
// =========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrumLayerOnlineSoundSheet(
    laneInfo: DjDrumLaneInfo,
    currentCustomName: String?,
    browser: ProDjDrumSampleBrowser,
    browserState: DrumSampleBrowserState,
    drumSequencer: ProDjDrumSequencer,
    isEn: Boolean,
    onPickLocalFile: () -> Unit,
    onDismiss: () -> Unit
) {
    val col = Color(laneInfo.colorHex)
    var queryInput by remember(laneInfo.index) { mutableStateOf("") }
    val displayList = browserState.results

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF10151F), contentColor = Color.White) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 600.dp).padding(horizontal = 14.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isEn) "Pro Drum Machines • ${laneInfo.defaultNameEn}" else "ספריית מכונות תופים • ${laneInfo.defaultNameHe}",
                        color = col, fontSize = 14.5.sp, fontWeight = FontWeight.Black
                    )
                    val countInfo = if (browserState.catalogCount > 0) " (${browserState.catalogCount} דגימות אולפן)" else ""
                    Text(
                        text = (if (isEn) "Loaded: " else "צליל נוכחי: ") + (currentCustomName ?: (if (isEn) "Built-in Synth" else "סינתיסייזר מובנה")) + countInfo,
                        color = Color(0xFF94A3B8), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (currentCustomName != null) {
                        SmallHardwareToggle(if (isEn) "RESET" else "איפוס", false, DjRed) {
                            drumSequencer.resetLaneToDefaultSound(laneInfo.index)
                        }
                    }
                    IconButton(onClick = { browser.refreshCatalogOnline() }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Refresh, null, tint = DeckACyan, modifier = Modifier.size(17.dp))
                    }
                    OutlinedButton(onClick = onPickLocalFile, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                        Icon(Icons.Rounded.AudioFile, null, tint = DeckACyan, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(if (isEn) "Local" else "מהמכשיר", fontSize = 11.sp)
                    }
                }
            }

            // Live Search Input across 6,000+ real drum machine one-shots
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = queryInput,
                    onValueChange = {
                        queryInput = it
                        browser.search(it)
                    },
                    placeholder = { Text(if (isEn) "Filter: 808, 909, mpc, linn, sp12, moog, stab..." else "סנן: 808, 909, mpc, linn, קאובל, מוג, אקורד...", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 12.5.sp)
                )
                Button(
                    onClick = { browser.search(queryInput) },
                    colors = ButtonDefaults.buttonColors(containerColor = col, contentColor = Color.Black),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp))
                }
            }

            // Curated Quick Filters tailored to THIS layer (e.g. TR-808, TR-909, MPC60, LinnDrum, SP-12, Moog, House Stab)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                laneInfo.suggestedQueries.forEach { (heLbl, enQ) ->
                    val activeChip = browserState.query.equals(enQ, ignoreCase = true)
                    Surface(
                        onClick = { queryInput = enQ; browser.search(enQ) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (activeChip) col.copy(alpha = 0.34f) else col.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, if (activeChip) Color.White else col.copy(alpha = 0.55f))
                    ) {
                        Text(if (isEn) enQ.ifBlank { "All" } else heLbl, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }

            // 4 Dedicated Drum Machine & Beat Sample Sources (completely separate from SFX Store!)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DrumSampleSource.entries.forEach { src ->
                    val suffix = if (src == DrumSampleSource.DOWNLOADED) " (${browserState.downloadedSamples.size})" else ""
                    SmallHardwareToggle(
                        label = (if (isEn) src.labelEn else src.labelHe) + suffix,
                        active = browserState.selectedSource == src,
                        activeColor = if (src == DrumSampleSource.DOWNLOADED) DjGreen else DeckACyan
                    ) {
                        browser.setSourceFilter(src)
                    }
                }
            }

            if (browserState.isLoadingCatalog) {
                Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CircularProgressIndicator(color = col)
                        Text(
                            text = if (isEn) "Loading Tidal Drum Machines, Dirt-Samples, E-mu SP-12 & VCSL..."
                            else "טוען ספריות מכונות תופים (TR-808/909, Dirt-Samples, SP-12, VCSL)...",
                            color = Color(0xFF94A3B8), fontSize = 11.sp, textAlign = TextAlign.Center
                        )
                    }
                }
            } else if (displayList.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(130.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = browserState.lastError ?: (if (browserState.selectedSource == DrumSampleSource.DOWNLOADED)
                            (if (isEn) "No downloaded drum samples yet — pick one from the drum machine repos!" else "עדיין לא הורדת צלילי מקצב — בחר מקור תופים למעלה והורד!")
                        else (if (isEn) "No matching drum one-shots — tap 'All' or clear filter." else "לא נמצאו דגימות תואמות — לחץ 'הכל לשכבה' או נקה את החיפוש.")),
                        color = Color(0xFF94A3B8), fontSize = 12.sp, textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(displayList, key = { it.id }) { item ->
                        val isPreviewing = browserState.previewingId == item.id
                        val isDownloading = item.id in browserState.downloadingIds
                        val isDownloaded = !item.localFilePath.isNullOrBlank()
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DjPanel).border(1.dp, if (isDownloaded) DjGreen.copy(alpha = 0.45f) else DjBorder, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                onClick = { browser.togglePreview(item) },
                                shape = CircleShape,
                                color = if (isPreviewing) DjAmber.copy(alpha = 0.30f) else Color(0xFF0E1420),
                                border = BorderStroke(1.2.dp, if (isPreviewing) DjAmber else col),
                                modifier = Modifier.size(34.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, tint = if (isPreviewing) DjAmber else col, modifier = Modifier.size(19.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(color = col.copy(alpha = 0.22f), shape = RoundedCornerShape(4.dp)) {
                                        Text(item.roleTag, color = col, fontSize = 8.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                                    }
                                    Text("${item.source.labelEn} • ${item.bankLabel}", color = Color(0xFF94A3B8), fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (isDownloading) {
                                CircularProgressIndicator(color = col, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                            } else {
                                Surface(
                                    onClick = { browser.downloadAndAssignToLane(item, laneInfo.index, drumSequencer) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (isDownloaded) DjGreen.copy(alpha = 0.25f) else col.copy(alpha = 0.24f),
                                    border = BorderStroke(1.dp, if (isDownloaded) DjGreen else col)
                                ) {
                                    Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Icon(if (isDownloaded) Icons.Rounded.Check else Icons.Rounded.Download, null, tint = if (isDownloaded) DjGreen else col, modifier = Modifier.size(14.dp))
                                        Text(
                                            text = if (isDownloaded) (if (isEn) "USE" else "בחר") else (if (isEn) "DL & SET" else "הורד לשכבה"),
                                            color = if (isDownloaded) DjGreen else Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                }
                                if (browserState.selectedSource == DrumSampleSource.DOWNLOADED) {
                                    IconButton(onClick = { browser.deleteDownloadedSample(item) }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Rounded.Delete, null, tint = DjRed, modifier = Modifier.size(15.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 11C. לופר חי 4-Slot מסונכרן BPM (ProDjLiveLooperPanel — Record Live Master Mix Loops!)
// =========================================================================

@Composable
private fun ProDjLiveLooperPanel(
    looper: ProDjLiveLooperEngine,
    slots: List<DjLiveLoopSlotState>,
    masterBpm: Float,
    isLandscape: Boolean,
    isEn: Boolean
) {
    var recBars by remember { mutableIntStateOf(2) }
    val slotColors = listOf(DeckACyan, DeckBMagenta, DjGreen, DjAmber)

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text(if (isEn) "LIVE 4-SLOT MASTER LOOPER" else "לופר מאסטר חי (4 ערוצים מסונכרנים)", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
                Text(if (isEn) "Capture live phrases from Decks A & B at ${String.format("%.1f", masterBpm)} BPM!" else "הקלט קטעים מהמיקס החי בזמן אמת ב-${String.format("%.1f", masterBpm)} BPM והשמע אותם בלולאה!", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(1, 2, 4).forEach { b ->
                    SmallHardwareToggle("${b} BAR", recBars == b, DjAmber) { recBars = b }
                }
            }
        }

        val rows = if (isLandscape) listOf(slots) else slots.chunked(2)
        rows.forEach { rowSlots ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                rowSlots.forEach { st ->
                    val col = slotColors[st.slotIndex]
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(DjPanel)
                            .border(1.5.dp, when { st.isRecording -> DjRed; st.isPlaying -> col; else -> DjBorder }, RoundedCornerShape(14.dp))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("LOOP ${st.slotIndex + 1} (${st.bars}B)", color = col, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                            if (st.hasAudio) {
                                SmallHardwareToggle("CLR", false, DjRed) { looper.clearSlot(st.slotIndex) }
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(
                                onClick = { looper.toggleRecordSlot(st.slotIndex, recBars) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = if (st.isRecording) DjRed else Color(0xFF1F2937), contentColor = Color.White),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) {
                                Text(if (st.isRecording) "● REC..." else "● REC", fontSize = 10.5.sp, fontWeight = FontWeight.Black)
                            }
                            Button(
                                onClick = { looper.togglePlaySlot(st.slotIndex) },
                                modifier = Modifier.weight(1f),
                                enabled = st.hasAudio,
                                colors = ButtonDefaults.buttonColors(containerColor = if (st.isPlaying) col else Color(0xFF1F2937), contentColor = if (st.isPlaying) Color.Black else Color.White),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(vertical = 8.dp)
                            ) {
                                Text(if (st.isPlaying) "⏸ STOP" else "▶ PLAY", fontSize = 10.5.sp, fontWeight = FontWeight.Black)
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            SmallHardwareToggle("REV", st.isReverse, DjViolet) { looper.toggleReverseSlot(st.slotIndex) }
                            Slider(value = st.volume, onValueChange = { looper.setSlotVolume(st.slotIndex, it) }, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = col, activeTrackColor = col), modifier = Modifier.weight(1f).height(24.dp))
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 12. פאנל סאמפלר DJ מלא (16 פדים ב-2 בנקים + תמיכה באפקטים מותאמים שהורדו!)
// =========================================================================

@Composable
private fun ProDjFullSamplerPanel(
    sampler: ProDjSamplerEngine,
    mixer: DjMixerUiState,
    onVolumeChanged: (Float) -> Unit,
    onToggleBank: () -> Unit,
    onOpenSfxStore: () -> Unit,
    onResetPad: (Int) -> Unit,
    isLandscape: Boolean,
    isEn: Boolean
) {
    val haptic = LocalHapticFeedback.current
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallHardwareToggle("BANK A", !mixer.samplerBankB, DeckACyan) { if (mixer.samplerBankB) onToggleBank() }
            SmallHardwareToggle("BANK B", mixer.samplerBankB, DeckBMagenta) { if (!mixer.samplerBankB) onToggleBank() }
            SmallHardwareToggle(if (isEn) "+ GET SFX" else "+ הורד אפקטים", true, DjAmber, onOpenSfxStore)
            Slider(value = mixer.samplerVolume, onValueChange = onVolumeChanged, valueRange = 0.05f..1f, colors = SliderDefaults.colors(thumbColor = DjAmber, activeTrackColor = DjAmber), modifier = Modifier.weight(1f).height(26.dp))
        }

        val pads = DjSamplerPad.entries.filter { it.bank == (if (mixer.samplerBankB) 1 else 0) }
        val padH = if (isLandscape) 66.dp else 86.dp
        for (r in 0..1) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                for (c in 0..3) {
                    val pad = pads[r * 4 + c]; val col = Color(pad.colorHex)
                    val customName = mixer.customPadNames[pad.ordinal]
                    Box(
                        modifier = Modifier
                            .weight(1f).height(padH).clip(RoundedCornerShape(12.dp))
                            .background(col.copy(alpha = if (customName != null) 0.30f else 0.18f))
                            .border(1.6.dp, if (customName != null) Color.White else col, RoundedCornerShape(12.dp))
                            .pointerInput(pad.ordinal, customName) {
                                detectTapGestures(
                                    onTap = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); sampler.triggerPad(pad) },
                                    onLongPress = { if (customName != null) onResetPad(pad.ordinal) }
                                )
                            }
                            .padding(6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(if (customName != null) Icons.Rounded.CloudDone else Icons.Rounded.GraphicEq, null, tint = col, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.height(3.dp))
                            Text(customName ?: (if (isEn) pad.titleEn else pad.titleHe), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (customName != null) Text(if (isEn) "Hold=Reset" else "ארוך=איפוס", color = DjAmber, fontSize = 7.5.sp)
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 12B. חנות אפקטים מקצועית אמיתית אונליין (Mixkit Studio + Freesound.org + Archive.org)
// =========================================================================

@Composable
private fun ProDjOnlineSfxStorePanel(
    sfxManager: ProDjOnlineSfxManager,
    sfxState: OnlineSfxStoreState,
    isLandscape: Boolean,
    isEn: Boolean,
    onAssignToPadClick: (OnlineSfxResult) -> Unit,
    onImportLocalSfx: () -> Unit
) {
    var searchInput by remember(sfxState.query) { mutableStateOf(sfxState.query) }
    val quickTags = listOf(
        ("צופר DJ" to "dj airhorn"), ("רייזר" to "riser sweep"), ("בס דרופ" to "bass drop"),
        ("סקראץ'" to "vinyl scratch"), ("סירנה" to "siren"), ("קהל" to "crowd cheer"),
        ("ווקאל" to "dj vocal"), ("בום" to "boom impact"), ("לייזר" to "laser"),
        ("לופ תופים" to "drum loop"), ("808 קיק" to "808 kick"), ("סוויפ" to "whoosh sweep")
    )

    val displayList = if (sfxState.selectedSource == SfxSourceSite.DOWNLOADED) sfxState.downloadedSfx else sfxState.results

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Search Bar + Search Button + Local Import
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = searchInput,
                onValueChange = { searchInput = it },
                placeholder = { Text(if (isEn) "Search pro SFX (airhorn, riser, drop...)" else "חפש אפקט (צופר, רייזר, דרופ, סירנה, scratch...)", fontSize = 11.5.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                textStyle = LocalTextStyle.current.copy(color = Color.White, fontSize = 12.5.sp)
            )
            Button(
                onClick = { sfxManager.searchOnline(searchInput) },
                colors = ButtonDefaults.buttonColors(containerColor = DjAmber, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(3.dp))
                Text(if (isEn) "Search" else "חפש", fontWeight = FontWeight.Black, fontSize = 12.sp)
            }
            OutlinedButton(
                onClick = onImportLocalSfx,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Rounded.AudioFile, null, tint = DeckACyan, modifier = Modifier.size(17.dp))
            }
        }

        // Source Sites Filter + Quick DJ Category Chips
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            SfxSourceSite.entries.forEach { src ->
                val countSuffix = if (src == SfxSourceSite.DOWNLOADED) " (${sfxState.downloadedSfx.size})" else ""
                SmallHardwareToggle(
                    label = (if (isEn) src.labelEn else src.labelHe) + countSuffix,
                    active = sfxState.selectedSource == src,
                    activeColor = if (src == SfxSourceSite.DOWNLOADED) DjGreen else DeckACyan,
                    onClick = { sfxManager.setSourceFilter(src) }
                )
            }
        }

        if (sfxState.selectedSource != SfxSourceSite.DOWNLOADED) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                quickTags.forEach { (heLbl, enQ) ->
                    Surface(
                        onClick = { searchInput = if (isEn) enQ else heLbl; sfxManager.searchOnline(enQ) },
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF131B2A),
                        border = BorderStroke(1.dp, DjBorder)
                    ) {
                        Text(if (isEn) enQ else heLbl, color = Color(0xFFCBD5E1), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                    }
                }
            }
        }

        // Results List
        if (sfxState.isSearching) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CircularProgressIndicator(color = DjAmber)
                    Text(if (isEn) "Searching Mixkit, Freesound.org & Archive.org..." else "מחפש אפקטים אמיתיים ב-Mixkit, Freesound.org ו-Archive.org...", color = Color(0xFF94A3B8), fontSize = 11.5.sp)
                }
            }
        } else if (displayList.isEmpty()) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    text = sfxState.lastError ?: (if (sfxState.selectedSource == SfxSourceSite.DOWNLOADED)
                        (if (isEn) "No downloaded SFX yet — search and tap Download!" else "עדיין לא הורדת אפקטים — חפש ולחץ על כפתור ההורדה!")
                    else (if (isEn) "Type a sound effect name to search pro SFX sites" else "הקלד שם אפקט (למשל: צופר, רייזר, דרופ, סקראץ') ולחץ חפש")),
                    color = Color(0xFF94A3B8), fontSize = 12.sp, textAlign = TextAlign.Center
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                items(displayList, key = { it.id }) { item ->
                    val isPreviewing = sfxState.previewingId == item.id
                    val isDownloading = item.id in sfxState.downloadingIds
                    val isDownloaded = !item.localFilePath.isNullOrBlank()

                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DjPanel).border(1.dp, if (isDownloaded) DjGreen.copy(alpha = 0.45f) else DjBorder, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Preview Play / Stop Button
                        Surface(
                            onClick = { sfxManager.togglePreview(item) },
                            shape = CircleShape,
                            color = if (isPreviewing) DjAmber.copy(alpha = 0.30f) else Color(0xFF0E1420),
                            border = BorderStroke(1.2.dp, if (isPreviewing) DjAmber else DeckACyan),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(if (isPreviewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, tint = if (isPreviewing) DjAmber else DeckACyan, modifier = Modifier.size(20.dp))
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val durStr = if (item.durationSec > 0.05f) String.format(" • %.1fs", item.durationSec) else ""
                            Text("${item.sourceSite.labelEn}$durStr • ${item.author}", color = Color(0xFF94A3B8), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        if (isDownloaded) {
                            Surface(
                                onClick = { onAssignToPadClick(item) },
                                shape = RoundedCornerShape(8.dp),
                                color = DjGreen.copy(alpha = 0.25f),
                                border = BorderStroke(1.dp, DjGreen)
                            ) {
                                Text(if (isEn) "SET PAD" else "שייך לפד", color = DjGreen, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                            }
                            if (sfxState.selectedSource == SfxSourceSite.DOWNLOADED) {
                                IconButton(onClick = { sfxManager.deleteDownloadedSfx(item) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Rounded.Delete, null, tint = DjRed, modifier = Modifier.size(16.dp))
                                }
                            }
                        } else if (isDownloading) {
                            CircularProgressIndicator(color = DjAmber, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                        } else {
                            Surface(
                                onClick = { sfxManager.downloadSfx(item) },
                                shape = RoundedCornerShape(8.dp),
                                color = DjAmber.copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, DjAmber)
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Icon(Icons.Rounded.Download, null, tint = DjAmber, modifier = Modifier.size(14.dp))
                                    Text(if (isEn) "DL" else "הורד", color = DjAmber, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssignSfxToSamplerPadDialog(
    sfxItem: OnlineSfxResult,
    customPadNames: Map<Int, String>,
    isEn: Boolean,
    onSelectPad: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141B26),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFCBD5E1),
        title = { Text(if (isEn) "Assign \"${sfxItem.title}\" to Pad" else "שייך \"${sfxItem.title}\" לפד סאמפלר", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (isEn) "Choose any of the 16 pads (Bank A: 1-8, Bank B: 9-16):" else "בחר כל אחד מ-16 הפדים (בנק A: 1-8, בנק B: 9-16):", fontSize = 11.5.sp, color = Color(0xFF94A3B8))
                DjSamplerPad.entries.chunked(4).forEach { rowPads ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        rowPads.forEach { pad ->
                            val curLabel = customPadNames[pad.ordinal] ?: (if (isEn) pad.titleEn else pad.titleHe)
                            Surface(
                                onClick = { onSelectPad(pad.ordinal) },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(8.dp),
                                color = Color(pad.colorHex).copy(alpha = 0.22f),
                                border = BorderStroke(1.dp, Color(pad.colorHex))
                            ) {
                                Column(modifier = Modifier.fillMaxSize().padding(3.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("#${pad.ordinal + 1}", color = Color(pad.colorHex), fontSize = 9.sp, fontWeight = FontWeight.Black)
                                    Text(curLabel, color = Color.White, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (isEn) "Cancel" else "ביטול", color = Color(0xFF94A3B8)) } }
    )
}

// =========================================================================
// 13. פס תחתון קבוע למאונך + רכיבי חומרה + ספרייה + הגדרות
// =========================================================================

@Composable
private fun ProDjBottomCrossfaderDock(
    controller: ProDjConsoleController,
    mixer: DjMixerUiState,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    showOtherDeckQuickTransport: Boolean,
    focusedDeckId: DjDeckId,
    isEn: Boolean
) {
    Column(
        modifier = Modifier.fillMaxWidth().background(Color(0xFF0A0F18)).border(1.dp, DjBorder).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(onClick = { controller.triggerAutoFadeTo(DjDeckId.A) }, shape = RoundedCornerShape(8.dp), color = DeckACyan.copy(alpha = 0.20f), border = BorderStroke(1.dp, DeckACyan)) {
                Text("« A", color = DeckACyan, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
            }
            Slider(value = mixer.crossfader, onValueChange = { controller.setCrossfader(it) }, valueRange = -1f..1f, colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = DeckACyan.copy(alpha = 0.65f), inactiveTrackColor = DeckBMagenta.copy(alpha = 0.65f)), modifier = Modifier.weight(1f).height(26.dp))
            Surface(onClick = { controller.triggerAutoFadeTo(DjDeckId.B) }, shape = RoundedCornerShape(8.dp), color = DeckBMagenta.copy(alpha = 0.20f), border = BorderStroke(1.dp, DeckBMagenta)) {
                Text("B »", color = DeckBMagenta, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("A", color = DeckACyan, fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                Box(Modifier.width(36.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF1B2333))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(deckA.vuPeakL.coerceIn(0f, 1f)).background(DeckACyan))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallHardwareToggle(if (isEn) mixer.transitionFx.labelEn else mixer.transitionFx.labelHe, mixer.transitionFx != DjTransitionFx.NONE, DjAmber) { controller.cycleTransitionFx() }
                if (showOtherDeckQuickTransport) {
                    val otherDeck = if (focusedDeckId == DjDeckId.A) deckB else deckA
                    val otherCtrl = if (focusedDeckId == DjDeckId.A) controller.deckB else controller.deckA
                    val otherCol = if (focusedDeckId == DjDeckId.A) DeckBMagenta else DeckACyan
                    SmallHardwareToggle("${if (otherDeck.isPlaying) "⏸" else "▶"} ${otherDeck.deckId.name}", otherDeck.isPlaying, otherCol) { otherCtrl.togglePlayPause() }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(36.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF1B2333))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(deckB.vuPeakL.coerceIn(0f, 1f)).background(DeckBMagenta))
                }
                Text("B", color = DeckBMagenta, fontSize = 9.5.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
private fun QuickLoopMiniBtn(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier.height(27.dp), shape = RoundedCornerShape(6.dp), color = if (active) DjGreen.copy(alpha = 0.28f) else Color(0xFF0E131D), border = BorderStroke(1.dp, if (active) DjGreen else DjBorder)) {
        Box(contentAlignment = Alignment.Center) { Text(label, color = if (active) DjGreen else Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold) }
    }
}

@Composable
private fun MomentaryHoldToggle(label: String, activeColor: Color, onDown: () -> Unit, onUp: () -> Unit) {
    var held by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (held) activeColor.copy(alpha = 0.35f) else Color(0xFF0E131D))
            .border(1.dp, if (held) activeColor else DjBorder, RoundedCornerShape(6.dp))
            .pointerInput(label) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    held = true; onDown()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                    }
                    held = false; onUp()
                }
            }
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) { Text(label, color = if (held) Color.White else Color(0xFF94A3B8), fontSize = 8.5.sp, fontWeight = FontWeight.ExtraBold) }
}

@Composable
private fun ProDjRotaryKnob(
    label: String,
    value: Float,
    accent: Color,
    bipolar: Boolean = true,
    size: Dp = 44.dp,
    compact: Boolean = false,
    onChange: (Float) -> Unit,
    onReset: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var latestVal by remember(value) { mutableFloatStateOf(value) }
    val minV = if (bipolar) -1f else 0f
    val maxV = 1f
    val norm = ((value - minV) / (maxV - minV)).coerceIn(0f, 1f)
    val startAngle = 135f; val sweepAngle = 270f
    val pointerAngleDeg = startAngle + norm * sweepAngle

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 2.dp)) {
        Box(
            modifier = Modifier
                .size(size)
                .pointerInput(bipolar) { detectTapGestures(onDoubleTap = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onReset() }) }
                .pointerInput(bipolar) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val prev = latestVal
                        val next = (prev - dragAmount / 135f * (maxV - minV)).coerceIn(minV, maxV)
                        if (bipolar && ((prev < 0f && next >= 0f) || (prev > 0f && next <= 0f))) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        latestVal = next; onChange(next)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = (if (compact) 2.5f else 3.2f).dp.toPx()
                val arcSize = Size(this.size.width - strokeW, this.size.height - strokeW)
                val tl = Offset(strokeW * 0.5f, strokeW * 0.5f)
                drawArc(Color(0xFF253045), startAngle, sweepAngle, false, tl, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))
                if (bipolar) drawArc(accent, 270f, value.coerceIn(-1f, 1f) * 135f, false, tl, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))
                else drawArc(accent, startAngle, norm * sweepAngle, false, tl, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))
                val capR = this.size.minDimension * 0.34f
                val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
                drawCircle(Brush.radialGradient(listOf(Color(0xFF334155), Color(0xFF0F172A)), center, capR), capR, center)
                val rad = pointerAngleDeg * PI / 180.0
                drawLine(
                    Color.White,
                    Offset(center.x + cos(rad).toFloat() * (capR * 0.25f), center.y + sin(rad).toFloat() * (capR * 0.25f)),
                    Offset(center.x + cos(rad).toFloat() * (capR * 0.90f), center.y + sin(rad).toFloat() * (capR * 0.90f)),
                    (if (compact) 1.8f else 2.2f).dp.toPx(),
                    StrokeCap.Round
                )
            }
        }
        Text(label, color = Color(0xFFAAB6C8), fontSize = if (compact) 7.5.sp else 8.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ProDjLedVuMeter(peakL: Float, peakR: Float, height: Dp) {
    val segments = 14
    Canvas(modifier = Modifier.width(24.dp).height(height).clip(RoundedCornerShape(4.dp)).background(Color(0xFF070A0F)).padding(2.5.dp)) {
        val segH = (size.height - (segments - 1) * 2f) / segments.toFloat()
        val colW = (size.width - 3f) * 0.5f
        for (i in 0 until segments) {
            val frac = (i + 1).toFloat() / segments.toFloat()
            val y = size.height - (i + 1) * segH - i * 2f
            val baseColor = when { frac > 0.85f -> DjRed; frac > 0.65f -> DjAmber; else -> DjGreen }
            drawRect(if (peakL >= frac * 0.92f) baseColor else baseColor.copy(alpha = 0.14f), Offset(0f, y), Size(colW, segH))
            drawRect(if (peakR >= frac * 0.92f) baseColor else baseColor.copy(alpha = 0.14f), Offset(colW + 3f, y), Size(colW, segH))
        }
    }
}

@Composable
private fun SmallHardwareToggle(label: String, active: Boolean, activeColor: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(6.dp), color = if (active) activeColor.copy(alpha = 0.26f) else Color(0xFF0E131D), border = BorderStroke(1.dp, if (active) activeColor else DjBorder)) {
        Text(label, color = if (active) Color.White else Color(0xFF94A3B8), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.5.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProDjTrackCrateSheet(
    initialDeck: DjDeckId,
    masterKey: String,
    items: List<DjCrateItem>,
    isLoading: Boolean,
    isEn: Boolean,
    onLoadA: (DjCrateItem) -> Unit,
    onLoadB: (DjCrateItem) -> Unit,
    onPickExternal: (DjDeckId) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") }
    val filtered = remember(items, query, filterMode) {
        items.filter { item ->
            val matchFilter = when (filterMode) { "OFFLINE" -> item.sourceLabel == "הורדות"; "LOCAL" -> item.sourceLabel == "מכשיר"; else -> true }
            matchFilter && (query.isBlank() || item.title.contains(query, true) || item.artist.contains(query, true))
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF10151F), contentColor = Color.White) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 14.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "DJ Track Crate (${filtered.size}) • Key $masterKey" else "ספריית שירים (${filtered.size}) • מפתח $masterKey", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onPickExternal(initialDeck) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Icon(Icons.Rounded.AudioFile, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); Text(if (isEn) "File" else "בחר קובץ", fontSize = 12.sp)
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.Refresh, null, tint = DeckACyan) }
                }
            }
            OutlinedTextField(value = query, onValueChange = { query = it }, placeholder = { Text(if (isEn) "Search songs or artists..." else "חפש שיר או אמן...", fontSize = 13.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = filterMode == "ALL", onClick = { filterMode = "ALL" }, label = { Text(if (isEn) "All" else "הכל") })
                FilterChip(selected = filterMode == "OFFLINE", onClick = { filterMode = "OFFLINE" }, label = { Text(if (isEn) "OmniBeat Offline" else "הורדות OmniBeat") })
                FilterChip(selected = filterMode == "LOCAL", onClick = { filterMode = "LOCAL" }, label = { Text(if (isEn) "Device Audio" else "קבצים במכשיר") })
            }
            if (isLoading) {
                Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DeckACyan) }
            } else if (filtered.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.Center) { Text(if (isEn) "No tracks found." else "לא נמצאו שירים.", color = Color(0xFF94A3B8), fontSize = 13.sp) }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(filtered, key = { it.id }) { item ->
                        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(DjPanel).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sub = buildString { append(item.artist); if (item.durationMs > 0L) append(" • ${formatDjTime(item.durationMs)}"); if (item.sourceLabel.isNotBlank()) append(" • ${item.sourceLabel}") }
                                Text(sub, color = Color(0xFF94A3B8), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Surface(onClick = { onLoadA(item) }, shape = RoundedCornerShape(7.dp), color = DeckACyan.copy(alpha = 0.22f), border = BorderStroke(1.dp, DeckACyan)) {
                                Text("DECK A", color = DeckACyan, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                            }
                            Surface(onClick = { onLoadB(item) }, shape = RoundedCornerShape(7.dp), color = DeckBMagenta.copy(alpha = 0.22f), border = BorderStroke(1.dp, DeckBMagenta)) {
                                Text("DECK B", color = DeckBMagenta, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProDjSettingsDialog(
    controller: ProDjConsoleController,
    mixer: DjMixerUiState,
    deckA: DjDeckUiState,
    portraitLayout: DjPortraitLayout,
    onSelectPortraitLayout: (DjPortraitLayout) -> Unit,
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    var freesoundToken by remember { mutableStateOf(controller.sfxStore.getFreesoundApiKey()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141B26),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFCBD5E1),
        title = { Text(if (isEn) "Pro DJ Hardware & SFX Settings" else "הגדרות קונסולת DJ וחנות אפקטים", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(if (isEn) "Portrait Screen Layout:" else "תצוגה במסך מאונך:", color = DeckACyan, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    DjPortraitLayout.entries.forEach { l -> SmallHardwareToggle(if (isEn) l.labelEn else l.labelHe, portraitLayout == l, DeckACyan) { onSelectPortraitLayout(l) } }
                }

                HorizontalDivider(color = DjBorder)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Crossfader Curve" else "עקומת Crossfader", fontSize = 12.sp)
                    SmallHardwareToggle(if (isEn) mixer.crossfaderCurve.labelEn else mixer.crossfaderCurve.labelHe, true, DeckACyan) { controller.cycleCrossfaderCurve() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Transition FX" else "אפקט מעבר Crossfader", fontSize = 12.sp)
                    SmallHardwareToggle(if (isEn) mixer.transitionFx.labelEn else mixer.transitionFx.labelHe, mixer.transitionFx != DjTransitionFx.NONE, DjAmber) { controller.cycleTransitionFx() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Vinyl Brake Torque" else "מהירות בלימת פטיפון (Brake)", fontSize = 12.sp)
                    SmallHardwareToggle(if (isEn) mixer.vinylBrakeSpeed.labelEn else mixer.vinylBrakeSpeed.labelHe, true, DjRed) { controller.cycleVinylBrakeSpeed() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Auto-Fade Time" else "משך מעבר Auto-Fade", fontSize = 12.sp)
                    SmallHardwareToggle("${mixer.autoFadeDurationSec.roundToInt()}s", true, DjAmber) { controller.cycleAutoFadeDuration() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Vinyl Scratch Audio" else "צליל שריטת ויניל בפלטה", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    SmallHardwareToggle(
                        label = if (isEn) mixer.vinylScratchMode.labelEn.take(18) else mixer.vinylScratchMode.labelHe.take(18),
                        active = mixer.vinylScratchMode != DjVinylScratchMode.OFF,
                        activeColor = DjAmber
                    ) { controller.cycleVinylScratchMode() }
                }
                Column {
                    Text(if (isEn) "Vinyl Needle Texture / Bite: ${(mixer.vinylNeedleTexture * 100).toInt()}%" else "עוצמת חיכוך מחט ויניל (שריטה): ${(mixer.vinylNeedleTexture * 100).toInt()}%", fontSize = 12.sp)
                    Slider(value = mixer.vinylNeedleTexture, onValueChange = { controller.setVinylNeedleTexture(it) }, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = DjAmber, activeTrackColor = DjAmber))
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Technics Motor Spin-Up Torque" else "האצת מנוע פטיפון בשחרור (Motor Torque)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.motorStartTorque, onCheckedChange = { controller.toggleMotorStartTorque() })
                }
                Column {
                    Text(if (isEn) "Jog Wheel Sensitivity: ${String.format("%.1fx", mixer.jogSensitivity)}" else "רגישות פלטת Jog: ${String.format("%.1fx", mixer.jogSensitivity)}", fontSize = 12.sp)
                    Slider(value = mixer.jogSensitivity, onValueChange = { controller.setJogSensitivity(it) }, valueRange = 0.5f..2.0f, colors = SliderDefaults.colors(thumbColor = DeckACyan, activeTrackColor = DeckACyan))
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Auto-Gain Loudness Normalize" else "Auto-Gain (איזון עוצמת שירים)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.autoGainEnabled, onCheckedChange = { controller.toggleAutoGain() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Auto-Cue (Skip Leading Silence)" else "Auto-Cue (דילוג אוטומטי על שקט בהתחלה)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.autoCueSkipSilence, onCheckedChange = { controller.toggleAutoCueSkipSilence() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Fader Start (Auto Play on Slide)" else "Fader Start (ניגון אוטומטי בהזזת פיידר)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.faderStartEnabled, onCheckedChange = { controller.toggleFaderStart() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Reverse Crossfader (Hamster)" else "היפוך Crossfader (סקראץ')", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.crossfaderReverse, onCheckedChange = { controller.toggleCrossfaderReverse() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Isolator EQ (-48dB Hard Kill)" else "Isolator EQ (חיתוך תדרים עמוק)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = deckA.isolatorEqMode, onCheckedChange = { controller.deckA.toggleIsolatorEq(); controller.deckB.toggleIsolatorEq() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Master Limiter (Anti-Clip)" else "לימיטר מאסטר (מונע עיוות)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.masterLimiterEnabled, onCheckedChange = { controller.toggleMasterLimiter() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Practice Metronome (BPM Click)" else "מטרונום מסונכרן BPM", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.metronomeEnabled, onCheckedChange = { controller.toggleMetronome() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Split-Cue Headphones (L=Cue)" else "פיצול אוזניות DJ (שמאל=Cue)", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.splitCueHeadphones, onCheckedChange = { controller.toggleSplitCue() })
                }

                HorizontalDivider(color = DjBorder)
                Text(if (isEn) "Optional Freesound.org API Token (works without it too):" else "מפתח API אופציונלי ל-Freesound.org (עובד גם בלי!):", fontSize = 11.sp, color = DjAmber)
                OutlinedTextField(
                    value = freesoundToken,
                    onValueChange = { freesoundToken = it; controller.sfxStore.setFreesoundApiKey(it) },
                    placeholder = { Text("Token...", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                mixer.lastRecordedFileName?.let { lastRec ->
                    Text((if (isEn) "Last mix saved: " else "המיקס האחרון נשמר ב: ") + lastRec, color = DjGreen, fontSize = 11.sp)
                }

                if (mixer.sessionHistory.isNotEmpty()) {
                    val shareCtx = LocalContext.current
                    HorizontalDivider(color = DjBorder)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (isEn) "Session History (${mixer.sessionHistory.size}):" else "היסטוריית השירים בסט (${mixer.sessionHistory.size}):", color = DjAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        SmallHardwareToggle(if (isEn) "SHARE" else "שתף סט", true, DeckACyan) {
                            val txt = controller.buildSetlistExportText()
                            runCatching {
                                shareCtx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, txt)
                                }, "Setlist"))
                            }
                        }
                    }
                    mixer.sessionHistory.take(8).forEachIndexed { idx, line ->
                        Text("${idx + 1}. $line", color = Color(0xFF94A3B8), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (isEn) "Done" else "סגור", color = DeckACyan, fontWeight = FontWeight.Bold) } }
    )
}

// =========================================================================
// 16. פונקציות עזר
// =========================================================================

private fun formatDjTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format("%02d:%02d", totalSec / 60L, totalSec % 60L)
}

private fun queryUriDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
}
