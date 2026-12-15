package com.sonify.app

import android.app.Activity
import android.content.Context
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
private val DjGreen = Color(0xFF22C55E)
private val DjRed = Color(0xFFFF3B30)
private val DjViolet = Color(0xFF8B5CF6)

private val HotCuePalette = listOf(
    Color(0xFFFF3B30), Color(0xFFFF9500), Color(0xFFFFCC00), Color(0xFF34C759),
    Color(0xFF00E5FF), Color(0xFF3B82F6), Color(0xFFA855F7), Color(0xFFFF2E93)
)

private enum class DjConsoleTab(val labelHe: String, val labelEn: String) {
    DECKS("פלטות", "DECKS"),
    MIXER_EQ("מיקסר & EQ", "MIXER"),
    PADS("פדים (8 מצבים)", "PADS"),
    FX_XY("אפקטים XY", "FX XY"),
    STEMS("Stems 4-Band", "STEMS"),
    DRUMS("מכונת תופים", "DRUMS"),
    SAMPLER("סאמפלר 16", "SAMPLER")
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
                            Text("PRO v2", color = DeckACyan, fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                        }
                    }
                    Text(
                        text = if (isEn) "Portrait & Club Mode • 4-Band Stems • 12 Beat FX • 6 Color FX • Slicer • Drum Machine • WAV REC"
                        else "מאונך נוח + אופקי • Stems 4 ערוצים • 12 אפקטים • 6 Color FX • סלייסר • מכונת תופים • הקלטת WAV",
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
// 2. מסך הקונטרולר המלא (Portrait Focus / Stacked / Dual + Landscape Club)
// =========================================================================

@Composable
fun SonifyProDjControllerOverlay(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val isEn = state.strings.isEn
    val config = LocalConfiguration.current
    val isLandscape = config.screenWidthDp > config.screenHeightDp

    val controller = remember { ProDjConsoleController(context) }
    val deckAState by controller.deckA.state.collectAsState()
    val deckBState by controller.deckB.state.collectAsState()
    val mixerState by controller.mixer.collectAsState()
    val drumState by controller.drumSequencer.state.collectAsState()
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

    val externalAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val name = queryUriDisplayName(context, uri) ?: "Audio Track"
            controller.loadExternalAudioUri(pendingExternalDeck, uri, name)
            crateTargetDeck = null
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

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(DjObsidian, DjChassis, DjObsidian)))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // --- שורת פקודה עליונה ---
                ProDjTopCommandBar(
                    mixer = mixerState,
                    deckA = deckAState,
                    deckB = deckBState,
                    isLandscape = isLandscape,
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

                // --- גלי RGB כפולים מסונכרנים + מד פאזה + תאימות הרמונית Camelot ---
                DualStackedRgbWaveforms(
                    deckA = deckAState,
                    deckB = deckBState,
                    onScrubA = { controller.deckA.seekToFraction(it) },
                    onScrubB = { controller.deckB.seekToFraction(it) },
                    onOpenCrateA = { crateTargetDeck = DjDeckId.A },
                    onOpenCrateB = { crateTargetDeck = DjDeckId.B },
                    compact = isLandscape
                )

                // --- סרגל לשוניות (7 מצבי עבודה מקצועיים) ---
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
                        val activeCol = if (tab == DjConsoleTab.DRUMS && drumState.isPlaying) DjGreen else DeckACyan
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
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // --- אזור העבודה הראשי ---
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        DjConsoleTab.DECKS -> {
                            if (isLandscape) {
                                LandscapeDualDeckConsole(
                                    controller = controller,
                                    deckA = deckAState,
                                    deckB = deckBState,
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
                                            focusedDeckId = focusedDeckId,
                                            onSelectFocusedDeck = { focusedDeckId = it },
                                            isEn = isEn,
                                            onLoadDeck = { crateTargetDeck = it }
                                        )
                                    }
                                    DjPortraitLayout.STACKED_VERTICAL -> {
                                        PortraitStackedDecksConsole(
                                            controller = controller,
                                            deckA = deckAState,
                                            deckB = deckBState,
                                            isEn = isEn,
                                            onLoadDeck = { crateTargetDeck = it }
                                        )
                                    }
                                    DjPortraitLayout.DUAL_COMPACT -> {
                                        PortraitDualColumnConsole(
                                            controller = controller,
                                            deckA = deckAState,
                                            deckB = deckBState,
                                            isEn = isEn,
                                            onLoadDeck = { crateTargetDeck = it }
                                        )
                                    }
                                }
                            }
                        }
                        DjConsoleTab.MIXER_EQ -> {
                            ProDjFullMixerAndEqPanel(controller, deckAState, deckBState, mixerState, isEn)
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
                            ProDjDualFxAndXyPanel(controller.deckA, controller.deckB, deckAState, deckBState, isEn)
                        }
                        DjConsoleTab.STEMS -> {
                            ProDjDualStemsPanel(controller, deckAState, deckBState, isEn)
                        }
                        DjConsoleTab.DRUMS -> {
                            ProDjDrumMachinePanel(
                                sequencer = controller.drumSequencer,
                                drumState = drumState,
                                masterBpm = if (deckAState.isMasterDeck) deckAState.effectiveBpm else deckBState.effectiveBpm,
                                isEn = isEn
                            )
                        }
                        DjConsoleTab.SAMPLER -> {
                            ProDjFullSamplerPanel(
                                sampler = controller.sampler,
                                mixer = mixerState,
                                onVolumeChanged = { controller.setSamplerVolume(it) },
                                onToggleBank = { controller.toggleSamplerBank() },
                                isEn = isEn
                            )
                        }
                    }
                }

                // --- פס תחתון קבוע: Crossfader + Transition FX + Auto-Fade + כפתור Play מהיר לדק המשני במאונך ---
                ProDjBottomCrossfaderDock(
                    controller = controller,
                    mixer = mixerState,
                    deckA = deckAState,
                    deckB = deckBState,
                    showOtherDeckQuickTransport = (!isLandscape && portraitLayout == DjPortraitLayout.FOCUS_SINGLE),
                    focusedDeckId = focusedDeckId,
                    isEn = isEn
                )
            }

            // --- ספריית שירים (Track Crate Browser) ---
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

            // --- הגדרות מתקדמות + היסטוריית סט ---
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
// 3. שורת פקודה עליונה
// =========================================================================

@Composable
private fun ProDjTopCommandBar(
    mixer: DjMixerUiState,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isLandscape: Boolean,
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
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        IconButton(onClick = onExit, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(19.dp))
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

        // REC Live WAV
        Surface(
            onClick = onToggleRecord,
            shape = RoundedCornerShape(7.dp),
            color = if (mixer.isRecording) DjRed.copy(alpha = 0.28f) else DjPanel,
            border = BorderStroke(1.dp, if (mixer.isRecording) DjRed else DjBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (mixer.isRecording) DjRed else Color(0xFF7A869A)))
                val recTxt = if (mixer.isRecording) String.format("%02d:%02d", mixer.recordingElapsedSec / 60, mixer.recordingElapsedSec % 60) else "REC"
                Text(recTxt, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
        }

        SmallHardwareToggle("AI", mixer.autoMixEnabled, DjGreen, onToggleAutoMix)

        // Portrait Ergonomic Layout Switcher (1 tap: Focus / Stacked / Dual!)
        if (!isLandscape) {
            val layoutIcon = when (portraitLayout) {
                DjPortraitLayout.FOCUS_SINGLE -> Icons.Rounded.CropPortrait
                DjPortraitLayout.STACKED_VERTICAL -> Icons.Rounded.ViewAgenda
                DjPortraitLayout.DUAL_COMPACT -> Icons.Rounded.ViewColumn
            }
            IconButton(onClick = onCyclePortraitLayout, modifier = Modifier.size(30.dp)) {
                Icon(layoutIcon, contentDescription = null, tint = DjAmber, modifier = Modifier.size(18.dp))
            }
        }

        // Crate Browser
        Surface(
            onClick = onOpenCrate,
            shape = RoundedCornerShape(7.dp),
            color = DjPanel,
            border = BorderStroke(1.dp, DjBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = DeckACyan, modifier = Modifier.size(13.dp))
                Text(if (crateCount > 0) "$crateCount" else if (isEn) "CRATE" else "שירים", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        IconButton(onClick = onToggleOrientation, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.ScreenRotation, contentDescription = null, tint = if (isLandscapeLocked) DeckACyan else Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
        }

        IconButton(onClick = onOpenSettings, modifier = Modifier.size(28.dp)) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
        }
    }
}

// =========================================================================
// 4. גלי RGB סטריאו כפולים מסונכרנים + מד פאזה (Stacked Beatmatch Waveforms)
// =========================================================================

@Composable
private fun DualStackedRgbWaveforms(
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    onScrubA: (Float) -> Unit,
    onScrubB: (Float) -> Unit,
    onOpenCrateA: () -> Unit,
    onOpenCrateB: () -> Unit,
    compact: Boolean
) {
    val laneHeight = if (compact) 34.dp else 40.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF06090E))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(2.5.dp)
    ) {
        SingleDeckRgbWaveformLane(deckA, DeckACyan, laneHeight, onScrubA, onOpenCrateA)

        val phaseDiff = remember(deckA.positionMs, deckB.positionMs, deckA.effectiveBpm, deckB.effectiveBpm) {
            val beatA = (60_000f / deckA.effectiveBpm.coerceIn(55f, 220f)).coerceAtLeast(180f)
            val beatB = (60_000f / deckB.effectiveBpm.coerceIn(55f, 220f)).coerceAtLeast(180f)
            val pA = ((deckA.positionMs - deckA.beatGridOffsetMs) % beatA.toLong()).toFloat() / beatA
            val pB = ((deckB.positionMs - deckB.beatGridOffsetMs) % beatB.toLong()).toFloat() / beatB
            var d = pB - pA
            if (d > 0.5f) d -= 1f
            if (d < -0.5f) d += 1f
            d.coerceIn(-0.5f, 0.5f)
        }
        Box(modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF141B26))) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val midX = size.width * 0.5f
                drawLine(Color.White.copy(alpha = 0.35f), Offset(midX, 0f), Offset(midX, size.height), strokeWidth = 2f)
                val barX = midX + (phaseDiff * size.width * 0.45f)
                val col = if (abs(phaseDiff) < 0.08f) DjGreen else DjAmber
                drawRoundRect(
                    color = col,
                    topLeft = Offset(min(midX, barX), 0.5f),
                    size = Size(abs(barX - midX).coerceAtLeast(6f), size.height - 1f),
                    cornerRadius = CornerRadius(3f, 3f)
                )
            }
        }

        SingleDeckRgbWaveformLane(deckB, DeckBMagenta, laneHeight, onScrubB, onOpenCrateB)
    }
}

@Composable
private fun SingleDeckRgbWaveformLane(
    deck: DjDeckUiState,
    accent: Color,
    height: Dp,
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
            .clip(RoundedCornerShape(7.dp))
            .background(Color(0xFF0C121C))
            .border(1.dp, accent.copy(alpha = if (deck.isPlaying) 0.55f else 0.22f), RoundedCornerShape(7.dp))
            .pointerInput(deck.track?.id) {
                detectTapGestures { offset ->
                    if (!deck.isLoaded) onTapTitle()
                    else onScrub((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height; val midY = h * 0.5f
            if (deck.loopActive && deck.loopEndMs > deck.loopStartMs) {
                val lx1 = (deck.loopStartMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) * w
                val lx2 = (deck.loopEndMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) * w
                drawRect(DjGreen.copy(alpha = 0.24f), Offset(lx1, 0f), Size((lx2 - lx1).coerceAtLeast(3f), h))
            }
            if (wf != null) {
                val bins = wf.lowBins.size
                val barW = (w / bins.toFloat()).coerceAtLeast(1.2f)
                for (i in 0 until bins) {
                    val x = i * barW
                    val lowH = wf.lowBins[i] * (h * 0.44f)
                    val midH = wf.midBins[i] * (h * 0.35f)
                    val hiH = wf.highBins[i] * (h * 0.25f)
                    val passed = (i.toFloat() / bins.toFloat()) <= progress
                    val aM = if (passed) 0.40f else 0.95f
                    drawLine(Color(0xFFFF4D4D).copy(alpha = 0.85f * aM), Offset(x, midY - lowH), Offset(x, midY + lowH), barW * 0.85f)
                    drawLine(Color(0xFF00E5A0).copy(alpha = 0.85f * aM), Offset(x, midY - midH), Offset(x, midY + midH), barW * 0.65f)
                    drawLine(Color(0xFF7DD3FC).copy(alpha = 0.90f * aM), Offset(x, midY - hiH), Offset(x, midY + hiH), barW * 0.40f)
                }
            }
            deck.hotCuesMs.forEachIndexed { idx, cueMs ->
                if (cueMs != null) {
                    val cx = (cueMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) * w
                    drawLine(HotCuePalette[idx % HotCuePalette.size], Offset(cx, 0f), Offset(cx, h), 2.2f)
                }
            }
            if (deck.slipMode && (deck.loopActive || deck.isTouchingJog)) {
                val gx = (deck.slipGhostPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) * w
                drawLine(DjAmber.copy(alpha = 0.85f), Offset(gx, 0f), Offset(gx, h), 2.5f)
            }
            val px = progress * w
            drawLine(Color.White, Offset(px, 0f), Offset(px, h), 2.6f)
        }

        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.weight(1f)) {
                Surface(onClick = onTapTitle, shape = RoundedCornerShape(4.dp), color = accent.copy(alpha = 0.26f)) {
                    Text(deck.deckId.name, color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                }
                Text(
                    text = deck.track?.title ?: "טען שיר לדק ${deck.deckId.name}...",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onTapTitle() }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                if (deck.isAnalyzing) {
                    Text("BPM...", color = DjAmber, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                } else if (deck.isLoaded) {
                    Text(deck.camelotKey, color = DjAmber, fontSize = 9.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                    Text(String.format("%.1f", deck.effectiveBpm), color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, fontFamily = FontFamily.Monospace)
                    val remMs = (deck.durationMs - deck.positionMs).coerceAtLeast(0L)
                    Text(
                        text = "-${formatDjTime(remMs)}",
                        color = if (remMs in 1L..20_000L && deck.isPlaying) DjRed else Color(0xFFCBD5E1),
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// =========================================================================
// 5A. תצוגת מסך מאונך נוחה #1 — FOCUS DECK (ברירת מחדל — פלטת ענק וכפתורים מרווחים!)
// =========================================================================

@Composable
private fun PortraitFocusDeckConsole(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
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
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // --- פס מעבר מהיר בין DECK A ל-DECK B עם מצב ניגון חי ו-Play/Pause מהיר ---
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PortraitDeckSwitchPill(
                deck = deckA,
                accent = DeckACyan,
                selected = focusedDeckId == DjDeckId.A,
                onSelect = { onSelectFocusedDeck(DjDeckId.A) },
                onQuickPlay = { controller.deckA.togglePlayPause() },
                modifier = Modifier.weight(1f)
            )
            PortraitDeckSwitchPill(
                deck = deckB,
                accent = DeckBMagenta,
                selected = focusedDeckId == DjDeckId.B,
                onSelect = { onSelectFocusedDeck(DjDeckId.B) },
                onQuickPlay = { controller.deckB.togglePlayPause() },
                modifier = Modifier.weight(1f)
            )
        }

        // --- גוף הדק המרווח ---
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(DjPanel)
                .border(1.2.dp, accent.copy(alpha = if (deck.isPlaying) 0.60f else 0.25f), RoundedCornerShape(16.dp))
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Controls Row: LOAD | SYNC | Q | SLIP | KEY | INSTANT DOUBLE
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmallHardwareToggle(if (isEn) "LOAD" else "טען", false, accent) { onLoadDeck(deck.deckId) }
                SmallHardwareToggle("SYNC", deck.isSyncActive, accent) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    controller.syncDeck(deck.deckId)
                }
                SmallHardwareToggle("Q", deck.quantizeEnabled, DjGreen) { ctrl.toggleQuantize() }
                SmallHardwareToggle("SLIP", deck.slipMode, DjViolet) { ctrl.toggleSlipMode() }
                SmallHardwareToggle("KEY", deck.keyLockEnabled, DjAmber) { ctrl.toggleKeyLock() }
                SmallHardwareToggle(if (deck.deckId == DjDeckId.A) "A→B" else "B→A", false, Color.White) {
                    controller.instantDouble(deck.deckId)
                }
                SmallHardwareToggle("A⇄B", false, Color.White) { controller.swapDecks() }
            }

            // Live 4-Beat Counter LEDs + Bar.Beat Digital Display
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    for (b in 1..4) {
                        val lit = deck.isLoaded && deck.currentBeatInBar == b
                        Box(
                            modifier = Modifier
                                .size(width = 22.dp, height = 7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    when {
                                        lit && b == 1 -> DjRed
                                        lit -> accent
                                        else -> Color(0xFF1F2A3E)
                                    }
                                )
                        )
                    }
                }
                Text(
                    text = String.format("BAR %03d.%d • %s", deck.currentBar, deck.currentBeatInBar, formatDjTime(deck.positionMs)),
                    color = Color(0xFFCBD5E1),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }

            // --- אזור פלטה ענקית + כפתורי צד נוחים לאגודלים! ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Left Thumb Column: VINYL/CDJ, BRAKE, SPIN, TAP
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(64.dp)
                ) {
                    SmallHardwareToggle(if (deck.vinylMode) "VINYL" else "CDJ", deck.vinylMode, accent) { ctrl.toggleVinylMode() }
                    SmallHardwareToggle("BRAKE", false, DjRed) { ctrl.triggerVinylBrake() }
                    SmallHardwareToggle("SPIN", false, DjAmber) { ctrl.triggerBackspin() }
                    SmallHardwareToggle("TAP", false, DjGreen) { ctrl.tapBpm() }
                }

                // Giant Ergonomic Jog Wheel (188dp — super comfortable for scratching!)
                ProDjJogWheel(
                    deck = deck,
                    accent = accent,
                    diameter = 188.dp,
                    onTouchStart = { ctrl.onJogTouchStart() },
                    onRotateDelta = { ctrl.onJogRotateDelta(it) },
                    onTouchEnd = { ctrl.onJogTouchEnd() }
                )

                // Right Thumb Column: Pitch Bend Hold (- / +), Semitone, Cue Monitor
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.width(64.dp)
                ) {
                    MomentaryHoldToggle("BEND+", accent, { ctrl.setPitchBend(+0.06f) }, { ctrl.releasePitchBend() })
                    MomentaryHoldToggle("BEND-", accent, { ctrl.setPitchBend(-0.06f) }, { ctrl.releasePitchBend() })
                    SmallHardwareToggle("🎧 PFL", deck.cueMonitorEnabled, DjAmber) { ctrl.toggleCueMonitor() }
                    SmallHardwareToggle("GRID", false, Color.White) { ctrl.setBeatGridDownbeatHere() }
                }
            }

            // --- Big Tactile CDJ Transport Row: CUE (True Hold Preview!) + PLAY/PAUSE + Quick Loops ---
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Big CDJ CUE + PLAY
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    PioneerCueCircleButton(
                        deck = deck,
                        size = 64.dp,
                        onDown = { ctrl.onCueButtonDown() },
                        onUp = { ctrl.onCueButtonUp() }
                    )
                    PioneerPlayCircleButton(
                        isPlaying = deck.isPlaying,
                        size = 70.dp,
                        onClick = { ctrl.togglePlayPause() }
                    )
                }

                // Quick 2x2 Loop Cluster right next to Play!
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.width(134.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        QuickLoopMiniBtn("1B", deck.loopActive && deck.loopBeats == 1f, Modifier.weight(1f)) { ctrl.toggleAutoLoop(1f) }
                        QuickLoopMiniBtn("4B", deck.loopActive && deck.loopBeats == 4f, Modifier.weight(1f)) { ctrl.toggleAutoLoop(4f) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        QuickLoopMiniBtn("÷2", false, Modifier.weight(1f)) { ctrl.halveLoop() }
                        QuickLoopMiniBtn(if (deck.loopActive) "EXIT" else "8B", deck.loopActive, Modifier.weight(1f)) {
                            if (deck.loopActive) ctrl.exitLoop() else ctrl.toggleAutoLoop(8f)
                        }
                    }
                }
            }

            // --- Tempo / Pitch Fader Bar ---
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = String.format("TEMPO %+.1f%% (%.1f BPM)", deck.pitchPercent * 100f, deck.effectiveBpm),
                        color = accent,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { ctrl.setPitchPercent(0f) }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        SmallHardwareToggle(deck.pitchRange.label, false, Color.White) { ctrl.cyclePitchRange() }
                        SmallHardwareToggle("♭", false, DjAmber) { ctrl.setSemitoneShift(deck.semitoneShift - 1) }
                        Text(
                            text = "${if (deck.semitoneShift > 0) "+" else ""}${deck.semitoneShift}st",
                            color = if (deck.semitoneShift != 0) DjAmber else Color(0xFF94A3B8),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.clickable { ctrl.setSemitoneShift(0) }
                        )
                        SmallHardwareToggle("♯", false, DjAmber) { ctrl.setSemitoneShift(deck.semitoneShift + 1) }
                    }
                }
                Slider(
                    value = deck.pitchPercent,
                    onValueChange = { ctrl.setPitchPercent(it) },
                    valueRange = -deck.pitchRange.maxPercent..deck.pitchRange.maxPercent,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = DjBorder),
                    modifier = Modifier.height(30.dp)
                )
            }

            // --- Inline Quick EQ & 1-Knob Color FX Strip (Instant control without changing tabs!) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0E1420))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ProDjRotaryKnob("LOW", deck.eqLow, if (deck.killLow) DjRed else accent, size = 48.dp, onChange = { ctrl.setEq(low = it) }, onReset = { ctrl.setEq(low = 0f) })
                ProDjRotaryKnob("MID", deck.eqMid, if (deck.killMid) DjRed else accent, size = 48.dp, onChange = { ctrl.setEq(mid = it) }, onReset = { ctrl.setEq(mid = 0f) })
                ProDjRotaryKnob("HIGH", deck.eqHigh, if (deck.killHigh) DjRed else accent, size = 48.dp, onChange = { ctrl.setEq(high = it) }, onReset = { ctrl.setEq(high = 0f) })
                ProDjRotaryKnob(deck.colorFxType.shortLabel, deck.filterValue, DjAmber, size = 50.dp, onChange = { ctrl.setFilter(it) }, onReset = { ctrl.setFilter(0f) })
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    SmallHardwareToggle(deck.colorFxType.shortLabel, deck.colorFxType != DjColorFxType.FILTER, DjAmber) {
                        val all = DjColorFxType.entries
                        ctrl.setColorFxType(all[(all.indexOf(deck.colorFxType) + 1) % all.size])
                    }
                    SmallHardwareToggle("RST", false, Color.White) { ctrl.resetEqAndFilter() }
                }
            }

            // --- Quick 4 Hot Cue Pads Strip ---
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (slot in 0 until 4) {
                    val cueMs = deck.hotCuesMs[slot]
                    val col = HotCuePalette[slot]
                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            ctrl.triggerHotCue(slot)
                        },
                        modifier = Modifier.weight(1f).height(42.dp),
                        shape = RoundedCornerShape(9.dp),
                        color = if (cueMs != null) col.copy(alpha = 0.28f) else Color(0xFF0E131D),
                        border = BorderStroke(1.3.dp, if (cueMs != null) col else DjBorder)
                    ) {
                        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (cueMs != null) "CUE ${slot + 1}" else "+ CUE ${slot + 1}", color = if (cueMs != null) Color.White else Color(0xFF7B879B), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                            if (cueMs != null) {
                                Text(formatDjTime(cueMs), color = col, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                            }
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
        modifier = modifier.height(48.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accent.copy(alpha = 0.20f) else DjPanel,
        border = BorderStroke(if (selected) 1.8.dp else 1.dp, if (selected) accent else DjBorder)
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                onClick = onQuickPlay,
                shape = CircleShape,
                color = if (deck.isPlaying) DjGreen.copy(alpha = 0.28f) else Color(0xFF0C121D),
                border = BorderStroke(1.2.dp, if (deck.isPlaying) DjGreen else accent.copy(alpha = 0.5f)),
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (deck.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = if (deck.isPlaying) DjGreen else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "DECK ${deck.deckId.name} • ${String.format("%.1f", deck.effectiveBpm)}",
                    color = accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = deck.track?.title ?: "---",
                    color = Color.White,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

// =========================================================================
// 5B. תצוגת מסך מאונך נוחה #2 — STACKED VERTICAL (דק A מעל דק B ברוחב מלא!)
// =========================================================================

@Composable
private fun PortraitStackedDecksConsole(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean,
    onLoadDeck: (DjDeckId) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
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
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DjPanel)
            .border(1.2.dp, accent.copy(alpha = if (deck.isPlaying) 0.55f else 0.24f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("DECK ${deck.deckId.name}", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Black)
                SmallHardwareToggle("LOAD", false, accent, onLoadClick)
                SmallHardwareToggle("SYNC", deck.isSyncActive, accent) { controller.syncDeck(deck.deckId) }
                SmallHardwareToggle("Q", deck.quantizeEnabled, DjGreen) { ctrl.toggleQuantize() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallHardwareToggle("BRAKE", false, DjRed) { ctrl.triggerVinylBrake() }
                SmallHardwareToggle("🎧", deck.cueMonitorEnabled, DjAmber) { ctrl.toggleCueMonitor() }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ProDjJogWheel(
                deck = deck,
                accent = accent,
                diameter = 112.dp,
                onTouchStart = { ctrl.onJogTouchStart() },
                onRotateDelta = { ctrl.onJogRotateDelta(it) },
                onTouchEnd = { ctrl.onJogTouchEnd() }
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    PioneerCueCircleButton(deck, size = 50.dp, onDown = { ctrl.onCueButtonDown() }, onUp = { ctrl.onCueButtonUp() })
                    PioneerPlayCircleButton(deck.isPlaying, size = 54.dp, onClick = { ctrl.togglePlayPause() })
                    ProDjRotaryKnob(deck.colorFxType.shortLabel, deck.filterValue, DjAmber, size = 44.dp, onChange = { ctrl.setFilter(it) }, onReset = { ctrl.setFilter(0f) })
                }
                Slider(
                    value = deck.pitchPercent,
                    onValueChange = { ctrl.setPitchPercent(it) },
                    valueRange = -deck.pitchRange.maxPercent..deck.pitchRange.maxPercent,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = DjBorder),
                    modifier = Modifier.height(24.dp)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (slot in 0..3) {
                        val set = deck.hotCuesMs[slot] != null
                        val col = HotCuePalette[slot]
                        Surface(
                            onClick = { ctrl.triggerHotCue(slot) },
                            modifier = Modifier.weight(1f).height(28.dp),
                            shape = RoundedCornerShape(6.dp),
                            color = if (set) col.copy(alpha = 0.28f) else Color(0xFF0E131D),
                            border = BorderStroke(1.dp, if (set) col else DjBorder)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(if (set) "C${slot + 1}" else "+${slot + 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 5C. תצוגת 2 עמודות (Dual Columns) + תצוגת מועדון אופקית (Landscape 3-Col)
// =========================================================================

@Composable
private fun PortraitDualColumnConsole(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean,
    onLoadDeck: (DjDeckId) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ProDjCompactDeckColumn(controller, controller.deckA, deckA, DeckACyan, isEn, { onLoadDeck(DjDeckId.A) }, modifier = Modifier.weight(1f))
        ProDjCompactDeckColumn(controller, controller.deckB, deckB, DeckBMagenta, isEn, { onLoadDeck(DjDeckId.B) }, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun LandscapeDualDeckConsole(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean,
    onLoadDeck: (DjDeckId) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ProDjCompactDeckColumn(controller, controller.deckA, deckA, DeckACyan, isEn, { onLoadDeck(DjDeckId.A) }, compact = true, modifier = Modifier.weight(1.15f).verticalScroll(rememberScrollState()))

        // Center Club Mixer Column
        Column(
            modifier = Modifier
                .weight(0.95f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(12.dp))
                .background(DjPanel)
                .border(1.dp, DjBorder, RoundedCornerShape(12.dp))
                .verticalScroll(rememberScrollState())
                .padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("CLUB MIXER", color = Color(0xFF94A3B8), fontSize = 9.5.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ProDjRotaryKnob("HI A", deckA.eqHigh, DeckACyan, size = 38.dp, onChange = { controller.deckA.setEq(high = it) }, onReset = { controller.deckA.setEq(high = 0f) })
                ProDjRotaryKnob("HI B", deckB.eqHigh, DeckBMagenta, size = 38.dp, onChange = { controller.deckB.setEq(high = it) }, onReset = { controller.deckB.setEq(high = 0f) })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ProDjRotaryKnob("MID A", deckA.eqMid, DeckACyan, size = 38.dp, onChange = { controller.deckA.setEq(mid = it) }, onReset = { controller.deckA.setEq(mid = 0f) })
                ProDjRotaryKnob("MID B", deckB.eqMid, DeckBMagenta, size = 38.dp, onChange = { controller.deckB.setEq(mid = it) }, onReset = { controller.deckB.setEq(mid = 0f) })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ProDjRotaryKnob("LOW A", deckA.eqLow, DeckACyan, size = 38.dp, onChange = { controller.deckA.setEq(low = it) }, onReset = { controller.deckA.setEq(low = 0f) })
                ProDjRotaryKnob("LOW B", deckB.eqLow, DeckBMagenta, size = 38.dp, onChange = { controller.deckB.setEq(low = it) }, onReset = { controller.deckB.setEq(low = 0f) })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                ProDjRotaryKnob(deckA.colorFxType.shortLabel, deckA.filterValue, DjAmber, size = 40.dp, onChange = { controller.deckA.setFilter(it) }, onReset = { controller.deckA.setFilter(0f) })
                ProDjLedVuMeter(peakL = deckA.vuPeakL, peakR = deckB.vuPeakL, height = 46.dp)
                ProDjRotaryKnob(deckB.colorFxType.shortLabel, deckB.filterValue, DjAmber, size = 40.dp, onChange = { controller.deckB.setFilter(it) }, onReset = { controller.deckB.setFilter(0f) })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SmallHardwareToggle("🎧 A", deckA.cueMonitorEnabled, DjAmber) { controller.deckA.toggleCueMonitor() }
                SmallHardwareToggle("🎧 B", deckB.cueMonitorEnabled, DjAmber) { controller.deckB.toggleCueMonitor() }
            }
        }

        ProDjCompactDeckColumn(controller, controller.deckB, deckB, DeckBMagenta, isEn, { onLoadDeck(DjDeckId.B) }, compact = true, modifier = Modifier.weight(1.15f).verticalScroll(rememberScrollState()))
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
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(DjPanel)
            .border(1.dp, accent.copy(alpha = if (deck.isPlaying) 0.50f else 0.22f), RoundedCornerShape(14.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallHardwareToggle("LOAD", false, accent, onLoadClick)
                SmallHardwareToggle("SYNC", deck.isSyncActive, accent) { controller.syncDeck(deck.deckId) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                SmallHardwareToggle("Q", deck.quantizeEnabled, DjGreen) { ctrl.toggleQuantize() }
                SmallHardwareToggle("SLIP", deck.slipMode, DjViolet) { ctrl.toggleSlipMode() }
            }
        }

        ProDjJogWheel(
            deck = deck,
            accent = accent,
            diameter = if (compact) 124.dp else 142.dp,
            onTouchStart = { ctrl.onJogTouchStart() },
            onRotateDelta = { ctrl.onJogRotateDelta(it) },
            onTouchEnd = { ctrl.onJogTouchEnd() }
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            SmallHardwareToggle(if (deck.vinylMode) "VNL" else "CDJ", deck.vinylMode, accent) { ctrl.toggleVinylMode() }
            SmallHardwareToggle("BRK", false, DjRed) { ctrl.triggerVinylBrake() }
            SmallHardwareToggle("SPN", false, DjAmber) { ctrl.triggerBackspin() }
            SmallHardwareToggle("TAP", false, DjGreen) { ctrl.tapBpm() }
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(String.format("%+.1f%%", deck.pitchPercent * 100f), color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, modifier = Modifier.clickable { ctrl.setPitchPercent(0f) })
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    SmallHardwareToggle(deck.pitchRange.label, false, Color.White) { ctrl.cyclePitchRange() }
                    SmallHardwareToggle("KEY", deck.keyLockEnabled, DjAmber) { ctrl.toggleKeyLock() }
                }
            }
            Slider(
                value = deck.pitchPercent,
                onValueChange = { ctrl.setPitchPercent(it) },
                valueRange = -deck.pitchRange.maxPercent..deck.pitchRange.maxPercent,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent, inactiveTrackColor = DjBorder),
                modifier = Modifier.height(24.dp)
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    MomentaryHoldToggle("B-", Color.White, { ctrl.setPitchBend(-0.06f) }, { ctrl.releasePitchBend() })
                    MomentaryHoldToggle("B+", Color.White, { ctrl.setPitchBend(+0.06f) }, { ctrl.releasePitchBend() })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallHardwareToggle("♭", false, DjAmber) { ctrl.setSemitoneShift(deck.semitoneShift - 1) }
                    Text("${deck.semitoneShift}", color = DjAmber, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.clickable { ctrl.setSemitoneShift(0) })
                    SmallHardwareToggle("♯", false, DjAmber) { ctrl.setSemitoneShift(deck.semitoneShift + 1) }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (slot in 0..3) {
                val cueSet = deck.hotCuesMs[slot] != null
                val col = HotCuePalette[slot]
                Surface(
                    onClick = { ctrl.triggerHotCue(slot) },
                    modifier = Modifier.weight(1f).height(28.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = if (cueSet) col.copy(alpha = 0.28f) else Color(0xFF0E131D),
                    border = BorderStroke(1.dp, if (cueSet) col else DjBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) { Text(if (cueSet) "C${slot + 1}" else "+${slot + 1}", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            PioneerCueCircleButton(deck, size = 50.dp, onDown = { ctrl.onCueButtonDown() }, onUp = { ctrl.onCueButtonUp() })
            PioneerPlayCircleButton(deck.isPlaying, size = 56.dp, onClick = { ctrl.togglePlayPause() })
        }
    }
}

// =========================================================================
// 6. פלטת Jog Wheel ממונעת + כפתורי CDJ CUE (True Hold!) ו-PLAY
// =========================================================================

@Composable
private fun PioneerCueCircleButton(
    deck: DjDeckUiState,
    size: Dp,
    onDown: () -> Unit,
    onUp: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (deck.isCuePreviewHolding) DjAmber.copy(alpha = 0.32f) else Color(0xFF1D1A12))
            .border(2.5.dp, DjAmber, CircleShape)
            .pointerInput(deck.track?.id) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDown()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                    }
                    onUp()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text("CUE", color = if (deck.isCuePreviewHolding) Color.White else DjAmber, fontSize = 12.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun PioneerPlayCircleButton(
    isPlaying: Boolean,
    size: Dp,
    onClick: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val glow by animateColorAsState(if (isPlaying) DjGreen else Color(0xFF334155), label = "play_glow")
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (isPlaying) DjGreen.copy(alpha = 0.24f) else Color(0xFF111922))
            .border(2.8.dp, glow, CircleShape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = null,
            tint = if (isPlaying) DjGreen else Color.White,
            modifier = Modifier.size(size * 0.50f)
        )
    }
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
    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .pointerInput(deck.track?.id, deck.vinylMode) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val cx = size.width * 0.5f; val cy = size.height * 0.5f
                    var lastAngle = atan2(down.position.y - cy, down.position.x - cx)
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
                        if (abs(deltaDeg) > 0.15f) { change.consume(); onRotateDelta(deltaDeg) }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension * 0.5f
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFF283244), Color(0xFF141A24), Color(0xFF0A0D13)), center, r), r)

            val ringAlpha = when {
                deck.isTouchingJog -> 0.98f
                deck.isPlaying -> 0.82f
                else -> 0.30f
            }
            drawCircle(if (deck.isTouchingJog) DjAmber else accent.copy(alpha = ringAlpha), r - 3.dp.toPx(), style = Stroke(3.dp.toPx()))

            rotate(degrees = deck.jogAngleDeg, pivot = center) {
                drawCircle(Color(0xFF0A0D12), r * 0.86f)
                for (g in 4..9) {
                    drawCircle(Color.White.copy(alpha = if (g % 2 == 0) 0.07f else 0.03f), r * (0.38f + g * 0.048f), style = Stroke(1f))
                }
                val dotR = r * 0.90f
                for (d in 0 until 24) {
                    val rad = (d * 15.0) * PI / 180.0
                    drawCircle(
                        color = if (d % 6 == 0) accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.25f),
                        radius = if (d % 6 == 0) 2.2f else 1.2f,
                        center = Offset(center.x + cos(rad).toFloat() * dotR, center.y + sin(rad).toFloat() * dotR)
                    )
                }
                drawLine(accent.copy(alpha = 0.30f), center, Offset(center.x, center.y - r * 0.84f), 4.dp.toPx(), StrokeCap.Round)
                drawLine(Color.White, Offset(center.x, center.y - r * 0.37f), Offset(center.x, center.y - r * 0.85f), 2.6.dp.toPx(), StrokeCap.Round)
            }
            drawCircle(DjChassis, r * 0.38f)
            drawCircle(accent.copy(alpha = 0.65f), r * 0.38f, style = Stroke(1.6.dp.toPx()))
        }

        Box(
            modifier = Modifier.size(diameter * 0.36f).clip(CircleShape).background(Color(0xFF0A0F18)),
            contentAlignment = Alignment.Center
        ) {
            val artUrl = deck.track?.artworkUrl.orEmpty()
            if (artUrl.isNotBlank()) {
                ArtworkImage(artUrl, deck.track?.title ?: "", Modifier.fillMaxSize(), trackId = deck.track?.id ?: "", targetSizePx = 160)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.44f)))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(String.format("%.1f", deck.effectiveBpm), color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                Text("${deck.camelotKey} • ${deck.currentBeatInBar}/4", color = accent, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// =========================================================================
// 7. מיקסר מועדון מלא (3-Band EQ + Kills + 6 Color FX + Master EQ + Cue Mix + Mono)
// =========================================================================

@Composable
private fun ProDjFullMixerAndEqPanel(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    mixer: DjMixerUiState,
    isEn: Boolean
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MixerChannelStripCard(controller.deckA, deckA, DeckACyan, isEn, Modifier.weight(1f))

            // Master Column + 14-LED VU Meters
            Column(
                modifier = Modifier
                    .width(74.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(DjPanel)
                    .border(1.dp, DjBorder, RoundedCornerShape(14.dp))
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text("MASTER", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black)
                ProDjRotaryKnob("VOL", mixer.masterVolume / 1.2f, DjGreen, bipolar = false, size = 44.dp, onChange = { controller.setMasterVolume(it * 1.2f) }, onReset = { controller.setMasterVolume(0.95f) })
                ProDjLedVuMeter(mixer.masterPeakL, mixer.masterPeakR, height = 104.dp)
                SmallHardwareToggle("LIMIT", mixer.masterLimiterEnabled, DjGreen) { controller.toggleMasterLimiter() }
                SmallHardwareToggle("MONO", mixer.monoOutputEnabled, DjAmber) { controller.toggleMonoOutput() }
                SmallHardwareToggle("SPLIT", mixer.splitCueHeadphones, DjAmber) { controller.toggleSplitCue() }
                SmallHardwareToggle("ISO", deckA.isolatorEqMode, DeckACyan) {
                    controller.deckA.toggleIsolatorEq(); controller.deckB.toggleIsolatorEq()
                }
            }

            MixerChannelStripCard(controller.deckB, deckB, DeckBMagenta, isEn, Modifier.weight(1f))
        }

        // Global Master 3-Band EQ + Headphone Cue/Master Blend
        Card(
            colors = CardDefaults.cardColors(containerColor = DjPanel),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, DjBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (isEn) "MASTER OUTPUT EQ & HEADPHONE CUE MIX" else "אקולייזר מאסטר ראשי + מיקס אוזניות Cue/Master", color = Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.Black)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ProDjRotaryKnob("M-LOW", mixer.masterEqLow, DjGreen, size = 44.dp, onChange = { controller.setMasterEq(low = it) }, onReset = { controller.setMasterEq(low = 0f) })
                    ProDjRotaryKnob("M-MID", mixer.masterEqMid, DjGreen, size = 44.dp, onChange = { controller.setMasterEq(mid = it) }, onReset = { controller.setMasterEq(mid = 0f) })
                    ProDjRotaryKnob("M-HI", mixer.masterEqHigh, DjGreen, size = 44.dp, onChange = { controller.setMasterEq(high = it) }, onReset = { controller.setMasterEq(high = 0f) })
                    ProDjRotaryKnob("🎧 MIX", mixer.headphoneCueMix, DjAmber, bipolar = false, size = 44.dp, onChange = { controller.setHeadphoneCueMix(it) }, onReset = { controller.setHeadphoneCueMix(0.5f) })
                }
            }
        }
    }
}

@Composable
private fun MixerChannelStripCard(
    ctrl: ProDjDeckController,
    deck: DjDeckUiState,
    accent: Color,
    isEn: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(DjPanel)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("CH ${deck.deckId.name}", color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
            SmallHardwareToggle("🎧", deck.cueMonitorEnabled, DjAmber) { ctrl.toggleCueMonitor() }
        }

        // Color FX Type Selector
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            DjColorFxType.entries.forEach { cfx ->
                SmallHardwareToggle(cfx.shortLabel, deck.colorFxType == cfx, DjAmber) { ctrl.setColorFxType(cfx) }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ProDjRotaryKnob("TRIM", deck.trimGain / 1.8f, Color.White, bipolar = false, size = 42.dp, onChange = { ctrl.setTrimGain(it * 1.8f) }, onReset = { ctrl.setTrimGain(1.0f) })
            ProDjRotaryKnob(deck.colorFxType.shortLabel, deck.filterValue, DjAmber, size = 42.dp, onChange = { ctrl.setFilter(it) }, onReset = { ctrl.setFilter(0f) })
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
private fun EqKnobWithKillRow(
    label: String,
    value: Float,
    killed: Boolean,
    accent: Color,
    onChange: (Float) -> Unit,
    onReset: () -> Unit,
    onToggleKill: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
        ProDjRotaryKnob(label, value, if (killed) DjRed else accent, size = 42.dp, onChange = onChange, onReset = onReset)
        SmallHardwareToggle("KILL", killed, DjRed, onToggleKill)
    }
}

// =========================================================================
// 8. פאנל 8 מצבי פדים (Hot Cues, Loops, Roll, Slicer, Pitch Play, Tone FX, Saved Loops, Sampler)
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
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (isPortrait) {
            // Spacious single-deck selector in Portrait so pads are HUGE and effortless to tap!
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallHardwareToggle("PADS DECK A", focusedDeckId == DjDeckId.A, DeckACyan) { onSelectFocusedDeck(DjDeckId.A) }
                SmallHardwareToggle("PADS DECK B", focusedDeckId == DjDeckId.B, DeckBMagenta) { onSelectFocusedDeck(DjDeckId.B) }
            }
            if (focusedDeckId == DjDeckId.A) {
                DeckPerformancePadsCard(deckACtrl, deckA, DeckACyan, deleteModeA, onToggleDeleteA, sampler, mixer, onToggleSamplerBank, isEn)
            } else {
                DeckPerformancePadsCard(deckBCtrl, deckB, DeckBMagenta, deleteModeB, onToggleDeleteB, sampler, mixer, onToggleSamplerBank, isEn)
            }
        } else {
            DeckPerformancePadsCard(deckACtrl, deckA, DeckACyan, deleteModeA, onToggleDeleteA, sampler, mixer, onToggleSamplerBank, isEn)
            DeckPerformancePadsCard(deckBCtrl, deckB, DeckBMagenta, deleteModeB, onToggleDeleteB, sampler, mixer, onToggleSamplerBank, isEn)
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
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DjPanel)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("DECK ${deck.deckId.name} • ${if (isEn) deck.padMode.labelEn else deck.padMode.labelHe}", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Black)
            SmallHardwareToggle("Q", deck.quantizeEnabled, DjGreen) { ctrl.toggleQuantize() }
        }

        // Scrollable 8-Mode Pad Bar
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            DjPadMode.entries.forEach { mode ->
                SmallHardwareToggle(if (isEn) mode.labelEn else mode.labelHe, deck.padMode == mode, accent) { ctrl.setPadMode(mode) }
            }
        }

        when (deck.padMode) {
            DjPadMode.HOT_CUE -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (deleteMode) (if (isEn) "Tap pad to DELETE Cue" else "לחץ על פד למחיקת נקודת Cue")
                        else (if (isEn) "Tap to Set / Jump (Quantized)" else "לחיצה לקביעה או קפיצה מיידית"),
                        color = if (deleteMode) DjRed else Color(0xFF94A3B8), fontSize = 11.sp
                    )
                    SmallHardwareToggle(if (isEn) "DEL" else "מחק", deleteMode, DjRed, onToggleDelete)
                }
                for (row in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (col in 0..3) {
                            val idx = row * 4 + col; val cueMs = deck.hotCuesMs[idx]; val padCol = HotCuePalette[idx]
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (deleteMode) ctrl.clearHotCue(idx) else ctrl.triggerHotCue(idx)
                                },
                                modifier = Modifier.weight(1f).height(58.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = if (cueMs != null) padCol.copy(alpha = 0.28f) else Color(0xFF0D121B),
                                border = BorderStroke(1.5.dp, if (cueMs != null) padCol else DjBorder)
                            ) {
                                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("CUE ${idx + 1}", color = if (cueMs != null) Color.White else Color(0xFF64748B), fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(if (cueMs != null) formatDjTime(cueMs) else "--:--", color = if (cueMs != null) padCol else Color(0xFF475569), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.AUTO_LOOP -> {
                val loopSizes = listOf(0.0625f to "1/16", 0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1", 2f to "2", 4f to "4", 8f to "8")
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0..3) {
                            val (beats, lbl) = loopSizes[r * 4 + c]
                            val active = deck.loopActive && deck.loopBeats == beats
                            Surface(
                                onClick = { ctrl.toggleAutoLoop(beats) },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = if (active) DjGreen.copy(alpha = 0.30f) else Color(0xFF0D121B),
                                border = BorderStroke(1.3.dp, if (active) DjGreen else DjBorder)
                            ) { Box(contentAlignment = Alignment.Center) { Text("$lbl B", color = if (active) DjGreen else Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold) } }
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SmallHardwareToggle("IN", false, DjGreen) { ctrl.setLoopIn() }
                    SmallHardwareToggle("OUT", deck.loopActive, DjGreen) { ctrl.setLoopOut() }
                    SmallHardwareToggle("REL", false, DjGreen) { ctrl.reloopLast() }
                    SmallHardwareToggle("÷2", false, DjAmber) { ctrl.halveLoop() }
                    SmallHardwareToggle("×2", false, DjAmber) { ctrl.doubleLoop() }
                    SmallHardwareToggle("EXIT", false, DjRed) { ctrl.exitLoop() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SmallHardwareToggle("« 8B", false, accent) { ctrl.beatJump(-8f) }
                    SmallHardwareToggle("« 4B", false, accent) { ctrl.beatJump(-4f) }
                    SmallHardwareToggle("‹ 1B", false, accent) { ctrl.beatJump(-1f) }
                    SmallHardwareToggle("1B ›", false, accent) { ctrl.beatJump(1f) }
                    SmallHardwareToggle("4B »", false, accent) { ctrl.beatJump(4f) }
                    SmallHardwareToggle("8B »", false, accent) { ctrl.beatJump(8f) }
                }
            }

            DjPadMode.LOOP_ROLL -> {
                Text(if (isEn) "HOLD any pad for Slip Loop Roll" else "לחץ והחזק ללופ רול רגעי (חוזר בדיוק לקצב בשחרור!)", color = Color(0xFF94A3B8), fontSize = 11.sp)
                val rolls = listOf(0.03125f to "1/32", 0.0625f to "1/16", 0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1 B", 2f to "2 B", 4f to "4 B")
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0..3) {
                            val (b, lbl) = rolls[r * 4 + c]
                            MomentaryHoldPad(lbl, deck.activeRollBeats == b, DjViolet, Modifier.weight(1f), { ctrl.startLoopRoll(b) }, { ctrl.stopLoopRoll() })
                        }
                    }
                }
            }

            DjPadMode.SLICER -> {
                Text(if (isEn) "Live 8-Beat Phrase Slicer — Tap any beat slice to remix!" else "סלייסר 8 ביטים חי — הפד המואר מראה איפה הביט עכשיו, לחץ על כל פד לרימיקס!", color = Color(0xFF94A3B8), fontSize = 11.sp)
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0..3) {
                            val idx = r * 4 + c
                            val isNow = deck.isPlaying && deck.activeSliceIndex == idx
                            Surface(
                                onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); ctrl.triggerSlicePad(idx) },
                                modifier = Modifier.weight(1f).height(56.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = if (isNow) DjRed.copy(alpha = 0.55f) else Color(0xFF1A1018),
                                border = BorderStroke(1.6.dp, if (isNow) Color.White else DjRed.copy(alpha = 0.65f))
                            ) {
                                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("SLICE ${idx + 1}", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Black)
                                    Text("BEAT ${idx + 1}", color = if (isNow) Color.White else DjAmber, fontSize = 9.sp)
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.PITCH_PLAY -> {
                Text(if (isEn) "Plays active Hot Cue across 8 musical pitches!" else "מנגן את נקודת ה-Hot Cue הפעילה ב-8 גבהי צליל מוזיקליים (Serato Pitch Play)!", color = Color(0xFF94A3B8), fontSize = 11.sp)
                val semis = listOf(-4, -2, -1, 0, +2, +4, +5, +7)
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0..3) {
                            val st = semis[r * 4 + c]
                            val isRoot = st == 0
                            val active = deck.semitoneShift == st
                            Surface(
                                onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); ctrl.triggerPitchPlayPad(st) },
                                modifier = Modifier.weight(1f).height(56.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = when {
                                    active -> accent.copy(alpha = 0.40f)
                                    isRoot -> Color.White.copy(alpha = 0.16f)
                                    else -> Color(0xFF0D121B)
                                },
                                border = BorderStroke(1.5.dp, if (isRoot) Color.White else accent)
                            ) {
                                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(if (st > 0) "+$st st" else "$st st", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
                                    if (isRoot) Text("ROOT", color = DjAmber, fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.TONE_FX -> {
                Text(if (isEn) "HOLD pads for instant club transition FX!" else "לחץ והחזק לפעלולי FX רגעיים בזמן המיקס!", color = Color(0xFF94A3B8), fontSize = 11.sp)
                val fxLabels = listOf(
                    "ECHO FREEZE" to DeckACyan, "AIR BRAKE" to DjRed, "BACKSPIN" to DjAmber, "WASH OUT" to DjViolet,
                    "CUT MUTE" to DjRed, "STUTTER 1/8" to DjGreen, "JET SWEEP" to DeckBMagenta, "SPIRAL UP" to DeckACyan
                )
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0..3) {
                            val idx = r * 4 + c; val (lbl, col) = fxLabels[idx]
                            MomentaryHoldPad(lbl, false, col, Modifier.weight(1f), { ctrl.triggerInstantToneFx(idx, true) }, { ctrl.triggerInstantToneFx(idx, false) })
                        }
                    }
                }
            }

            DjPadMode.SAVED_LOOPS -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (deleteMode) (if (isEn) "Tap slot to DELETE" else "לחץ למחיקת לופ שמור") else (if (isEn) "Save & recall 8 favorite loops per song" else "שמור ושחזר עד 8 לופים קבועים לכל שיר"), color = if (deleteMode) DjRed else Color(0xFF94A3B8), fontSize = 11.sp)
                    SmallHardwareToggle(if (isEn) "DEL" else "מחק", deleteMode, DjRed, onToggleDelete)
                }
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0..3) {
                            val idx = r * 4 + c; val lp = deck.savedLoops[idx]
                            Surface(
                                onClick = { if (deleteMode) ctrl.clearSavedLoop(idx) else ctrl.triggerSavedLoop(idx) },
                                modifier = Modifier.weight(1f).height(54.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = if (lp != null) DjGreen.copy(alpha = 0.25f) else Color(0xFF0D121B),
                                border = BorderStroke(1.3.dp, if (lp != null) DjGreen else DjBorder)
                            ) {
                                Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("LOOP ${idx + 1}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(if (lp != null) "${lp.beats}B • ${formatDjTime(lp.startMs)}" else "+ SAVE", color = if (lp != null) DjGreen else Color(0xFF64748B), fontSize = 8.5.sp)
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.SAMPLER -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (mixer.samplerBankB) "BANK B (Perc & Hype)" else "BANK A (Club Classics)", color = DjAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    SmallHardwareToggle(if (mixer.samplerBankB) "BANK B" else "BANK A", mixer.samplerBankB, DjAmber, onToggleSamplerBank)
                }
                val bankPads = DjSamplerPad.entries.filter { it.bank == (if (mixer.samplerBankB) 1 else 0) }
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0..3) {
                            val pad = bankPads[r * 4 + c]; val col = Color(pad.colorHex)
                            Surface(
                                onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); sampler.triggerPad(pad) },
                                modifier = Modifier.weight(1f).height(54.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = col.copy(alpha = 0.22f),
                                border = BorderStroke(1.3.dp, col)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                                    Text(if (isEn) pad.titleEn else pad.titleHe, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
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
private fun MomentaryHoldPad(
    label: String,
    active: Boolean,
    color: Color,
    modifier: Modifier,
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit
) {
    var pressed by remember { mutableStateOf(false) }
    val lit = active || pressed
    Box(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (lit) color.copy(alpha = 0.42f) else Color(0xFF0D121B))
            .border(1.5.dp, if (lit) Color.White else color.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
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
    ) {
        Text(label, color = if (lit) Color.White else color, fontSize = 10.5.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, modifier = Modifier.padding(4.dp))
    }
}

// =========================================================================
// 9. פאנל 12 אפקטי Beat FX + FREEZE + משטח XY דו-ממדי
// =========================================================================

@Composable
private fun ProDjDualFxAndXyPanel(
    deckACtrl: ProDjDeckController,
    deckBCtrl: ProDjDeckController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean
) {
    var selectedFxDeck by remember { mutableStateOf(DjDeckId.A) }
    val ctrl = if (selectedFxDeck == DjDeckId.A) deckACtrl else deckBCtrl
    val deck = if (selectedFxDeck == DjDeckId.A) deckA else deckB
    val accent = if (selectedFxDeck == DjDeckId.A) DeckACyan else DeckBMagenta

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallHardwareToggle("FX DECK A", selectedFxDeck == DjDeckId.A, DeckACyan) { selectedFxDeck = DjDeckId.A }
                SmallHardwareToggle("FX DECK B", selectedFxDeck == DjDeckId.B, DeckBMagenta) { selectedFxDeck = DjDeckId.B }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallHardwareToggle("FREEZE", deck.fxFreeze, DjAmber) { ctrl.setFxFreeze(!deck.fxFreeze) }
                SmallHardwareToggle(if (deck.fxEnabled) "FX ON" else "FX OFF", deck.fxEnabled, DjGreen) { ctrl.toggleFxEnabled() }
            }
        }

        // 12 Studio FX Grid Chips
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DjFxType.entries.forEach { fx ->
                val sel = deck.fxType == fx
                Surface(
                    onClick = { ctrl.setFxType(fx) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (sel) accent.copy(alpha = 0.28f) else DjPanel,
                    border = BorderStroke(1.2.dp, if (sel) accent else DjBorder)
                ) {
                    Text(if (isEn) fx.labelEn else fx.labelHe, color = if (sel) Color.White else Color(0xFF94A3B8), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (isEn) "Beat Sync:" else "סנכרון ביט:", color = Color(0xFF94A3B8), fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1", 2f to "2").forEach { (div, lbl) ->
                    SmallHardwareToggle(lbl, deck.fxBeatDivision == div, accent) { ctrl.setFxBeatDivision(div) }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("WET ${(deck.fxWetDry * 100).toInt()}%", color = accent, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            Slider(value = deck.fxWetDry, onValueChange = { ctrl.setFxWetDry(it) }, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent), modifier = Modifier.weight(1f))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(185.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0A0F18))
                .border(1.5.dp, if (deck.fxEnabled) accent else DjBorder, RoundedCornerShape(16.dp))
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
                drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.55f), Color.Transparent), Offset(px, py), 42.dp.toPx()), 42.dp.toPx(), Offset(px, py))
                drawCircle(accent, 10.dp.toPx(), Offset(px, py))
                drawCircle(Color.White, 4.dp.toPx(), Offset(px, py))
            }
            Text(
                text = "XY PAD • ${if (isEn) deck.fxType.labelEn else deck.fxType.labelHe} (X:${(deck.fxParamX * 100).toInt()}% Y:${(deck.fxParamY * 100).toInt()}%)",
                color = Color.White.copy(alpha = 0.78f), fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
            )
        }
    }
}

// =========================================================================
// 10. פאנל 4-Band Real-Time Stems + 1-Tap Stem Mashup A↔B!
// =========================================================================

@Composable
private fun ProDjDualStemsPanel(
    controller: ProDjConsoleController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1-Tap Live Stem Mashup Buttons!
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { controller.applyStemMashupAOverB() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = DeckACyan.copy(alpha = 0.25f), contentColor = Color.White),
                border = BorderStroke(1.dp, DeckACyan),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Text(if (isEn) "Vocals A + Beat B" else "שירה A + קצב B", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
            Button(
                onClick = { controller.applyStemMashupBOverA() },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = DeckBMagenta.copy(alpha = 0.25f), contentColor = Color.White),
                border = BorderStroke(1.dp, DeckBMagenta),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Text(if (isEn) "Vocals B + Beat A" else "שירה B + קצב A", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
        }

        DeckFourBandStemCard(controller.deckA, deckA, DeckACyan, isEn)
        DeckFourBandStemCard(controller.deckB, deckB, DeckBMagenta, isEn)
    }
}

@Composable
private fun DeckFourBandStemCard(
    ctrl: ProDjDeckController,
    deck: DjDeckUiState,
    accent: Color,
    isEn: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DjPanel)
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("DECK ${deck.deckId.name} • ${deck.track?.title ?: "---"}", color = accent, fontSize = 12.5.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            SmallHardwareToggle("FULL", deck.stemMode == DjStemMode.FULL, DjGreen) { ctrl.setStemMode(DjStemMode.FULL) }
        }

        // Instant Stem Presets
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(DjStemMode.VOCALS, DjStemMode.INSTRUMENTAL, DjStemMode.BASS, DjStemMode.DRUMS).forEach { m ->
                SmallHardwareToggle(if (isEn) m.labelEn else m.labelHe, deck.stemMode == m, accent) { ctrl.setStemMode(m) }
            }
        }

        // 4 Independent Continuous Stems Faders + Mute Buttons!
        StemFaderRow(if (isEn) "VOCALS" else "שירה", deck.stemVocals, deck.muteVocals, Color(0xFF00E5FF), { ctrl.setStemLevel(vocals = it) }, { ctrl.toggleStemMute(0) })
        StemFaderRow(if (isEn) "DRUMS" else "תופים", deck.stemDrums, deck.muteDrums, Color(0xFFFFB020), { ctrl.setStemLevel(drums = it) }, { ctrl.toggleStemMute(1) })
        StemFaderRow(if (isEn) "BASS" else "בס", deck.stemBass, deck.muteBass, Color(0xFFFF4D4D), { ctrl.setStemLevel(bass = it) }, { ctrl.toggleStemMute(2) })
        StemFaderRow(if (isEn) "MELODY" else "מנגינה", deck.stemMelody, deck.muteMelody, Color(0xFFA855F7), { ctrl.setStemLevel(melody = it) }, { ctrl.toggleStemMute(3) })
    }
}

@Composable
private fun StemFaderRow(
    label: String,
    value: Float,
    muted: Boolean,
    color: Color,
    onChange: (Float) -> Unit,
    onToggleMute: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            onClick = onToggleMute,
            shape = RoundedCornerShape(7.dp),
            color = if (muted) DjRed.copy(alpha = 0.28f) else color.copy(alpha = 0.20f),
            border = BorderStroke(1.dp, if (muted) DjRed else color),
            modifier = Modifier.width(68.dp)
        ) {
            Text(
                text = if (muted) "MUTE" else label,
                color = if (muted) DjRed else Color.White,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(vertical = 5.dp)
            )
        }
        Slider(
            value = if (muted) 0f else value,
            onValueChange = onChange,
            valueRange = 0f..1.4f,
            colors = SliderDefaults.colors(thumbColor = if (muted) DjRed else color, activeTrackColor = if (muted) DjRed else color, inactiveTrackColor = DjBorder),
            modifier = Modifier.weight(1f).height(26.dp)
        )
        Text("${((if (muted) 0f else value) * 100).toInt()}%", color = Color(0xFF94A3B8), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(34.dp))
    }
}

// =========================================================================
// 11. מכונת תופים 16 צעדים מסונכרנת ל-Master BPM (Live Drum Sequencer!)
// =========================================================================

@Composable
private fun ProDjDrumMachinePanel(
    sequencer: ProDjDrumSequencer,
    drumState: DjDrumSequencerState,
    masterBpm: Float,
    isEn: Boolean
) {
    val laneMeta = listOf(
        ("KICK" to Color(0xFFFF3B30)),
        ("CLAP" to Color(0xFF3B82F6)),
        ("HAT" to Color(0xFF14B8A6)),
        ("PERC" to Color(0xFFFACC15))
    )

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { sequencer.togglePlay() },
                colors = ButtonDefaults.buttonColors(containerColor = if (drumState.isPlaying) DjRed else DjGreen, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(if (drumState.isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(if (drumState.isPlaying) (if (isEn) "STOP DRUMS" else "עצור תופים") else (if (isEn) "START DRUMS" else "הפעל תופים"), fontWeight = FontWeight.Black)
            }
            Text(String.format("SYNC %.1f BPM", masterBpm), color = DeckACyan, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.ExtraBold)
        }

        // Club Groove Presets
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DjDrumPreset.entries.forEach { preset ->
                SmallHardwareToggle(if (isEn) preset.labelEn else preset.labelHe, drumState.activePreset == preset, DjAmber) {
                    sequencer.applyPreset(preset)
                }
            }
        }

        // Drum Volume Slider
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("DRUM VOL ${(drumState.volume * 100).toInt()}%", color = DjAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Slider(value = drumState.volume, onValueChange = { sequencer.setVolume(it) }, valueRange = 0.05f..1f, colors = SliderDefaults.colors(thumbColor = DjAmber, activeTrackColor = DjAmber), modifier = Modifier.weight(1f))
        }

        // 4-Lane x 16-Step Grid (Displayed in 2 crisp rows of 8 steps per lane for comfortable touch on mobile!)
        for (lane in 0 until 4) {
            val (name, col) = laneMeta[lane]
            val muted = drumState.mutedLanes[lane]
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(DjPanel)
                    .border(1.dp, col.copy(alpha = if (muted) 0.15f else 0.45f), RoundedCornerShape(12.dp))
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(name, color = if (muted) Color(0xFF64748B) else col, fontSize = 11.sp, fontWeight = FontWeight.Black)
                    SmallHardwareToggle(if (muted) "MUTED" else "ON", !muted, col) { sequencer.toggleLaneMute(lane) }
                }
                for (half in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (s in 0 until 8) {
                            val stepIdx = half * 8 + s
                            val active = drumState.grid[lane][stepIdx]
                            val isCursor = drumState.isPlaying && drumState.currentStep == stepIdx
                            val isQuarter = stepIdx % 4 == 0
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(30.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        when {
                                            isCursor && active -> Color.White
                                            active -> col.copy(alpha = if (muted) 0.25f else 0.78f)
                                            isCursor -> col.copy(alpha = 0.28f)
                                            isQuarter -> Color(0xFF1A2233)
                                            else -> Color(0xFF0E131D)
                                        }
                                    )
                                    .border(1.dp, if (isCursor) Color.White else if (active) col else DjBorder, RoundedCornerShape(6.dp))
                                    .clickable { sequencer.toggleStep(lane, stepIdx) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${stepIdx + 1}", color = if (isCursor && active) Color.Black else Color.White.copy(alpha = 0.7f), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 12. פאנל סאמפלר DJ מלא (16 פדים ב-2 בנקים!)
// =========================================================================

@Composable
private fun ProDjFullSamplerPanel(
    sampler: ProDjSamplerEngine,
    mixer: DjMixerUiState,
    onVolumeChanged: (Float) -> Unit,
    onToggleBank: () -> Unit,
    isEn: Boolean
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallHardwareToggle("BANK A", !mixer.samplerBankB, DeckACyan) { if (mixer.samplerBankB) onToggleBank() }
            SmallHardwareToggle("BANK B", mixer.samplerBankB, DeckBMagenta) { if (!mixer.samplerBankB) onToggleBank() }
            Spacer(Modifier.width(4.dp))
            Text("${(mixer.samplerVolume * 100).toInt()}%", color = DjAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Slider(value = mixer.samplerVolume, onValueChange = onVolumeChanged, valueRange = 0.05f..1f, colors = SliderDefaults.colors(thumbColor = DjAmber, activeTrackColor = DjAmber), modifier = Modifier.weight(1f))
        }

        val pads = DjSamplerPad.entries.filter { it.bank == (if (mixer.samplerBankB) 1 else 0) }
        for (r in 0..1) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in 0..3) {
                    val pad = pads[r * 4 + c]; val col = Color(pad.colorHex)
                    Surface(
                        onClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); sampler.triggerPad(pad) },
                        modifier = Modifier.weight(1f).height(92.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = col.copy(alpha = 0.20f),
                        border = BorderStroke(1.8.dp, col)
                    ) {
                        Column(modifier = Modifier.fillMaxSize().padding(6.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = col, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.height(4.dp))
                            Text(if (isEn) pad.titleEn else pad.titleHe, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 13. פס תחתון קבוע: Crossfader + Transition FX + Auto-Fade + Quick Play לדק המשני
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
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0A0F18))
            .border(1.dp, DjBorder)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = { controller.triggerAutoFadeTo(DjDeckId.A) },
                shape = RoundedCornerShape(8.dp),
                color = DeckACyan.copy(alpha = 0.20f),
                border = BorderStroke(1.dp, DeckACyan)
            ) {
                Text("« A", color = DeckACyan, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }

            Slider(
                value = mixer.crossfader,
                onValueChange = { controller.setCrossfader(it) },
                valueRange = -1f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = DeckACyan.copy(alpha = 0.65f),
                    inactiveTrackColor = DeckBMagenta.copy(alpha = 0.65f)
                ),
                modifier = Modifier.weight(1f).height(28.dp)
            )

            Surface(
                onClick = { controller.triggerAutoFadeTo(DjDeckId.B) },
                shape = RoundedCornerShape(8.dp),
                color = DeckBMagenta.copy(alpha = 0.20f),
                border = BorderStroke(1.dp, DeckBMagenta)
            ) {
                Text("B »", color = DeckBMagenta, fontSize = 11.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("A", color = DeckACyan, fontSize = 10.sp, fontWeight = FontWeight.Black)
                Box(modifier = Modifier.width(38.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF1B2333))) {
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(deckA.vuPeakL.coerceIn(0f, 1f)).background(DeckACyan))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallHardwareToggle(
                    label = if (isEn) mixer.transitionFx.labelEn else mixer.transitionFx.labelHe,
                    active = mixer.transitionFx != DjTransitionFx.NONE,
                    activeColor = DjAmber,
                    onClick = { controller.cycleTransitionFx() }
                )
                if (showOtherDeckQuickTransport) {
                    val otherDeck = if (focusedDeckId == DjDeckId.A) deckB else deckA
                    val otherCtrl = if (focusedDeckId == DjDeckId.A) controller.deckB else controller.deckA
                    val otherCol = if (focusedDeckId == DjDeckId.A) DeckBMagenta else DeckACyan
                    SmallHardwareToggle(
                        label = "${if (otherDeck.isPlaying) "⏸" else "▶"} ${otherDeck.deckId.name}",
                        active = otherDeck.isPlaying,
                        activeColor = otherCol,
                        onClick = { otherCtrl.togglePlayPause() }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.width(38.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF1B2333))) {
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(deckB.vuPeakL.coerceIn(0f, 1f)).background(DeckBMagenta))
                }
                Text("B", color = DeckBMagenta, fontSize = 10.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

// =========================================================================
// 14. רכיבי חומרה (Rotary Knob, 14-LED VU Meter, Momentary Hold Toggle)
// =========================================================================

@Composable
private fun QuickLoopMiniBtn(label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(30.dp),
        shape = RoundedCornerShape(7.dp),
        color = if (active) DjGreen.copy(alpha = 0.28f) else Color(0xFF0E131D),
        border = BorderStroke(1.dp, if (active) DjGreen else DjBorder)
    ) { Box(contentAlignment = Alignment.Center) { Text(label, color = if (active) DjGreen else Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold) } }
}

@Composable
private fun MomentaryHoldToggle(
    label: String,
    activeColor: Color,
    onDown: () -> Unit,
    onUp: () -> Unit
) {
    var held by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (held) activeColor.copy(alpha = 0.35f) else Color(0xFF0E131D))
            .border(1.dp, if (held) activeColor else DjBorder, RoundedCornerShape(7.dp))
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
            .padding(horizontal = 7.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (held) Color.White else Color(0xFF94A3B8), fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold)
    }
}

@Composable
private fun ProDjRotaryKnob(
    label: String,
    value: Float,
    accent: Color,
    bipolar: Boolean = true,
    size: Dp = 46.dp,
    onChange: (Float) -> Unit,
    onReset: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var latestVal by remember(value) { mutableFloatStateOf(value) }
    val minV = if (bipolar) -1f else 0f
    val maxV = 1f
    val norm = ((value - minV) / (maxV - minV)).coerceIn(0f, 1f)
    val startAngle = 135f
    val sweepAngle = 270f
    val pointerAngleDeg = startAngle + norm * sweepAngle

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(
            modifier = Modifier
                .size(size)
                .pointerInput(bipolar) {
                    detectTapGestures(onDoubleTap = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onReset()
                    })
                }
                .pointerInput(bipolar) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val prev = latestVal
                        val delta = -dragAmount / 135f * (maxV - minV)
                        val next = (prev + delta).coerceIn(minV, maxV)
                        if (bipolar && ((prev < 0f && next >= 0f) || (prev > 0f && next <= 0f))) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        latestVal = next
                        onChange(next)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = 3.2.dp.toPx()
                val arcSize = Size(this.size.width - strokeW, this.size.height - strokeW)
                val tl = Offset(strokeW * 0.5f, strokeW * 0.5f)
                drawArc(Color(0xFF253045), startAngle, sweepAngle, false, tl, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))
                if (bipolar) {
                    drawArc(accent, 270f, value.coerceIn(-1f, 1f) * 135f, false, tl, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))
                } else {
                    drawArc(accent, startAngle, norm * sweepAngle, false, tl, arcSize, style = Stroke(strokeW, cap = StrokeCap.Round))
                }
                val capR = this.size.minDimension * 0.34f
                val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
                drawCircle(Brush.radialGradient(listOf(Color(0xFF334155), Color(0xFF0F172A)), center, capR), capR, center)
                drawCircle(Color.White.copy(alpha = 0.16f), capR, center, style = Stroke(1f))
                val rad = pointerAngleDeg * PI / 180.0
                drawLine(
                    Color.White,
                    Offset(center.x + cos(rad).toFloat() * (capR * 0.25f), center.y + sin(rad).toFloat() * (capR * 0.25f)),
                    Offset(center.x + cos(rad).toFloat() * (capR * 0.90f), center.y + sin(rad).toFloat() * (capR * 0.90f)),
                    2.2.dp.toPx(),
                    StrokeCap.Round
                )
            }
        }
        Text(label, color = Color(0xFFAAB6C8), fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ProDjLedVuMeter(peakL: Float, peakR: Float, height: Dp) {
    val segments = 14
    Canvas(modifier = Modifier.width(26.dp).height(height).clip(RoundedCornerShape(4.dp)).background(Color(0xFF070A0F)).padding(3.dp)) {
        val segH = (size.height - (segments - 1) * 2f) / segments.toFloat()
        val colW = (size.width - 4f) * 0.5f
        for (i in 0 until segments) {
            val frac = (i + 1).toFloat() / segments.toFloat()
            val y = size.height - (i + 1) * segH - i * 2f
            val baseColor = when { frac > 0.85f -> DjRed; frac > 0.65f -> DjAmber; else -> DjGreen }
            drawRect(if (peakL >= frac * 0.92f) baseColor else baseColor.copy(alpha = 0.14f), Offset(0f, y), Size(colW, segH))
            drawRect(if (peakR >= frac * 0.92f) baseColor else baseColor.copy(alpha = 0.14f), Offset(colW + 4f, y), Size(colW, segH))
        }
    }
}

@Composable
private fun SmallHardwareToggle(label: String, active: Boolean, activeColor: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = if (active) activeColor.copy(alpha = 0.26f) else Color(0xFF0E131D),
        border = BorderStroke(1.dp, if (active) activeColor else DjBorder)
    ) {
        Text(label, color = if (active) Color.White else Color(0xFF94A3B8), fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
    }
}

// =========================================================================
// 15. ספריית שירים (Track Crate Browser) + דיאלוג הגדרות מתקדם והיסטוריית סט
// =========================================================================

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
            val matchFilter = when (filterMode) {
                "OFFLINE" -> item.sourceLabel == "הורדות"
                "LOCAL" -> item.sourceLabel == "מכשיר"
                else -> true
            }
            val matchQuery = query.isBlank() || item.title.contains(query, ignoreCase = true) || item.artist.contains(query, ignoreCase = true)
            matchFilter && matchQuery
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xFF10151F), contentColor = Color.White) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(horizontal = 14.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "DJ Track Crate (${filtered.size}) • Key $masterKey" else "ספריית שירים (${filtered.size}) • מפתח $masterKey", color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onPickExternal(initialDeck) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Icon(Icons.Rounded.AudioFile, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isEn) "File" else "בחר קובץ", fontSize = 12.sp)
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) { Icon(Icons.Rounded.Refresh, null, tint = DeckACyan) }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(if (isEn) "Search songs or artists..." else "חפש שיר או אמן...", fontSize = 13.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = filterMode == "ALL", onClick = { filterMode = "ALL" }, label = { Text(if (isEn) "All" else "הכל") })
                FilterChip(selected = filterMode == "OFFLINE", onClick = { filterMode = "OFFLINE" }, label = { Text(if (isEn) "Sonify Offline" else "הורדות Sonify") })
                FilterChip(selected = filterMode == "LOCAL", onClick = { filterMode = "LOCAL" }, label = { Text(if (isEn) "Device Audio" else "קבצים במכשיר") })
            }

            if (isLoading) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DeckACyan) }
            } else if (filtered.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    Text(if (isEn) "No tracks found — download songs or pick an audio file." else "לא נמצאו שירים — הורד שירים לאופליין או בחר קובץ שמע.", color = Color(0xFF94A3B8), textAlign = TextAlign.Center, fontSize = 13.sp)
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(DjPanel).padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sub = buildString {
                                    append(item.artist)
                                    if (item.durationMs > 0L) append(" • ${formatDjTime(item.durationMs)}")
                                    if (item.sourceLabel.isNotBlank()) append(" • ${item.sourceLabel}")
                                }
                                Text(sub, color = Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Surface(onClick = { onLoadA(item) }, shape = RoundedCornerShape(8.dp), color = DeckACyan.copy(alpha = 0.22f), border = BorderStroke(1.dp, DeckACyan)) {
                                Text("DECK A", color = DeckACyan, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                            }
                            Surface(onClick = { onLoadB(item) }, shape = RoundedCornerShape(8.dp), color = DeckBMagenta.copy(alpha = 0.22f), border = BorderStroke(1.dp, DeckBMagenta)) {
                                Text("DECK B", color = DeckBMagenta, fontSize = 10.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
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
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141B26),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFCBD5E1),
        title = { Text(if (isEn) "Pro DJ Hardware & Layout" else "הגדרות קונסולת DJ ותצוגה", fontWeight = FontWeight.Bold) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (isEn) "Portrait Screen Layout:" else "תצוגה נוחה במסך מאונך:", color = DeckACyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    DjPortraitLayout.entries.forEach { l ->
                        SmallHardwareToggle(if (isEn) l.labelEn else l.labelHe, portraitLayout == l, DeckACyan) { onSelectPortraitLayout(l) }
                    }
                }

                HorizontalDivider(color = DjBorder)

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Crossfader Curve" else "עקומת Crossfader", fontSize = 12.5.sp)
                    SmallHardwareToggle(if (isEn) mixer.crossfaderCurve.labelEn else mixer.crossfaderCurve.labelHe, true, DeckACyan) { controller.cycleCrossfaderCurve() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Transition FX" else "אפקט מעבר Crossfader", fontSize = 12.5.sp)
                    SmallHardwareToggle(if (isEn) mixer.transitionFx.labelEn else mixer.transitionFx.labelHe, mixer.transitionFx != DjTransitionFx.NONE, DjAmber) { controller.cycleTransitionFx() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Auto-Fade Time" else "משך מעבר Auto-Fade", fontSize = 12.5.sp)
                    SmallHardwareToggle("${mixer.autoFadeDurationSec.roundToInt()}s", true, DjAmber) { controller.cycleAutoFadeDuration() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Fader Start (Auto Play on Slide)" else "Fader Start (ניגון אוטומטי בהזזת פיידר)", fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.faderStartEnabled, onCheckedChange = { controller.toggleFaderStart() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Reverse Crossfader (Hamster)" else "היפוך Crossfader (סקראץ')", fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.crossfaderReverse, onCheckedChange = { controller.toggleCrossfaderReverse() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Isolator EQ (-48dB Hard Kill)" else "Isolator EQ (חיתוך תדרים מוחלט)", fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(checked = deckA.isolatorEqMode, onCheckedChange = { controller.deckA.toggleIsolatorEq(); controller.deckB.toggleIsolatorEq() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Master Soft Limiter" else "לימיטר מאסטר (מונע עיוות)", fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.masterLimiterEnabled, onCheckedChange = { controller.toggleMasterLimiter() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Mono Club Output" else "פלט מונו (לרמקול/מועדון)", fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.monoOutputEnabled, onCheckedChange = { controller.toggleMonoOutput() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Split-Cue Headphones" else "פיצול אוזניות DJ (שמאל=Cue)", fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                    Switch(checked = mixer.splitCueHeadphones, onCheckedChange = { controller.toggleSplitCue() })
                }

                mixer.lastRecordedFileName?.let { lastRec ->
                    Text((if (isEn) "Last mix saved: " else "המיקס האחרון נשמר ב: ") + lastRec, color = DjGreen, fontSize = 11.sp)
                }

                if (mixer.sessionHistory.isNotEmpty()) {
                    HorizontalDivider(color = DjBorder)
                    Text(if (isEn) "Session Setlist History (${mixer.sessionHistory.size}):" else "היסטוריית השירים בסט (${mixer.sessionHistory.size}):", color = DjAmber, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    mixer.sessionHistory.take(8).forEachIndexed { idx, line ->
                        Text("${idx + 1}. $line", color = Color(0xFF94A3B8), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isEn) "Done" else "סגור", color = DeckACyan, fontWeight = FontWeight.Bold)
            }
        }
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
