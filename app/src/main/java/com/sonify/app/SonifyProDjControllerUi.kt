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
// פלטת חומרה מקצועית (Pioneer DDJ / CDJ-3000 Obsidian + Neon Cyan/Magenta)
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
    PADS("פדים & לופים", "PADS"),
    FX_XY("אפקטים XY", "FX XY"),
    STEMS("Stems", "STEMS"),
    SAMPLER("סאמפלר", "SAMPLER")
}

// =========================================================================
// 1. כפתור כניסה מעוצב ומוכן לשורה אחת בתוך תפריט ה-+ (CreateHubSheet)!
//    שימוש: SonifyCreateHubProDjButton(isEn = isEn, onClick = { vm.setShowCreateSheet(false); SonifyProDjBridge.open(state.currentTrack) })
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
                    Brush.horizontalGradient(
                        listOf(Color(0xFF0D2238), Color(0xFF1A1432), Color(0xFF30112A))
                    ),
                    shape = RoundedCornerShape(18.dp)
                )
                .border(
                    width = 1.dp,
                    brush = Brush.horizontalGradient(listOf(DeckACyan.copy(alpha = 0.7f), DeckBMagenta.copy(alpha = 0.7f))),
                    shape = RoundedCornerShape(18.dp)
                )
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Brush.sweepGradient(listOf(DeckACyan, DjViolet, DeckBMagenta, DeckACyan))),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).background(DjChassis),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = null,
                            tint = DeckACyan,
                            modifier = Modifier.size(24.dp)
                        )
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
                        Surface(
                            color = DeckACyan.copy(alpha = 0.20f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = "PRO",
                                color = DeckACyan,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = if (isEn) "Dual Decks • RGB Waveforms • 3-Band EQ • Stems • 6 FX • Loops • Live REC"
                        else "2 פלטות • גלי RGB • אקולייזר 3 ערוצים • Stems • 6 אפקטים • לופים • הקלטת מיקס",
                        color = Color(0xFFB4C0D4),
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.7f)
                )
            }
        }
    }
}

// =========================================================================
// 2. מסך הקונטרולר המלא (Landscape Club Console + Portrait Studio Console)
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
    val crateItems by controller.crate.collectAsState()
    val isLoadingCrate by controller.isLoadingCrate.collectAsState()

    var activeTab by remember { mutableStateOf(DjConsoleTab.DECKS) }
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

    // השהיית הנגן הראשי בכניסה לקונסולה + שמירת מסך דלוק + שחרור מסודר ביציאה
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

    // כפיית כיוון LTR פיזי לקונסולה (Deck A משמאל, Mixer באמצע, Deck B מימין — כמו בחומרה אמיתית!)
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(DjObsidian, DjChassis, DjObsidian)))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // --- שורה עליונה: Top Command Bar ---
                ProDjTopCommandBar(
                    mixer = mixerState,
                    deckA = deckAState,
                    deckB = deckBState,
                    isLandscapeLocked = landscapeLocked,
                    crateCount = crateItems.size,
                    isEn = isEn,
                    onToggleRecord = { controller.toggleRecording() },
                    onToggleAutoMix = { controller.toggleAutoMix() },
                    onToggleSplitCue = { controller.toggleSplitCue() },
                    onOpenCrate = { crateTargetDeck = DjDeckId.A },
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

                // --- שכבת גלי RGB כפולים מסונכרנים (Serato / Rekordbox Stacked Waveforms) ---
                DualStackedRgbWaveforms(
                    deckA = deckAState,
                    deckB = deckBState,
                    onScrubA = { frac -> controller.deckA.seekToFraction(frac) },
                    onScrubB = { frac -> controller.deckB.seekToFraction(frac) },
                    onOpenCrateA = { crateTargetDeck = DjDeckId.A },
                    onOpenCrateB = { crateTargetDeck = DjDeckId.B },
                    compact = isLandscape
                )

                // --- פס בחירת תצוגה (Tabs) ---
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
                        Surface(
                            onClick = { activeTab = tab },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) DeckACyan.copy(alpha = 0.22f) else DjPanel,
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                if (selected) DeckACyan else DjBorder
                            )
                        ) {
                            Text(
                                text = if (isEn) tab.labelEn else tab.labelHe,
                                color = if (selected) DeckACyan else Color(0xFFAAB6C8),
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                // --- אזור העבודה הראשי (מתאים אוטומטית ל-Landscape ו-Portrait!) ---
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (activeTab) {
                        DjConsoleTab.DECKS -> {
                            if (isLandscape) {
                                LandscapeDualDeckConsole(
                                    controller = controller,
                                    deckA = deckAState,
                                    deckB = deckBState,
                                    mixer = mixerState,
                                    isEn = isEn,
                                    onLoadDeck = { crateTargetDeck = it }
                                )
                            } else {
                                PortraitDualDeckConsole(
                                    controller = controller,
                                    deckA = deckAState,
                                    deckB = deckBState,
                                    isEn = isEn,
                                    onLoadDeck = { crateTargetDeck = it }
                                )
                            }
                        }
                        DjConsoleTab.MIXER_EQ -> {
                            ProDjFullMixerAndEqPanel(
                                controller = controller,
                                deckA = deckAState,
                                deckB = deckBState,
                                mixer = mixerState,
                                isEn = isEn
                            )
                        }
                        DjConsoleTab.PADS -> {
                            ProDjDualPadsAndLoopsPanel(
                                deckACtrl = controller.deckA,
                                deckBCtrl = controller.deckB,
                                deckA = deckAState,
                                deckB = deckBState,
                                deleteModeA = cueDeleteModeA,
                                deleteModeB = cueDeleteModeB,
                                onToggleDeleteA = { cueDeleteModeA = !cueDeleteModeA },
                                onToggleDeleteB = { cueDeleteModeB = !cueDeleteModeB },
                                sampler = controller.sampler,
                                isEn = isEn
                            )
                        }
                        DjConsoleTab.FX_XY -> {
                            ProDjDualFxAndXyPanel(
                                deckACtrl = controller.deckA,
                                deckBCtrl = controller.deckB,
                                deckA = deckAState,
                                deckB = deckBState,
                                isEn = isEn
                            )
                        }
                        DjConsoleTab.STEMS -> {
                            ProDjDualStemsPanel(
                                deckACtrl = controller.deckA,
                                deckBCtrl = controller.deckB,
                                deckA = deckAState,
                                deckB = deckBState,
                                isEn = isEn
                            )
                        }
                        DjConsoleTab.SAMPLER -> {
                            ProDjFullSamplerPanel(
                                sampler = controller.sampler,
                                mixer = mixerState,
                                onVolumeChanged = { controller.setSamplerVolume(it) },
                                isEn = isEn
                            )
                        }
                    }
                }

                // --- פס תחתון קבוע: Crossfader מקצועי + Auto-Fade + מדי Master VU ---
                ProDjBottomCrossfaderDock(
                    controller = controller,
                    mixer = mixerState,
                    deckA = deckAState,
                    deckB = deckBState,
                    isEn = isEn
                )
            }

            // --- חלון בחירת שירים (Track Crate Browser) ---
            crateTargetDeck?.let { initialDeck ->
                ProDjTrackCrateSheet(
                    initialDeck = initialDeck,
                    items = crateItems,
                    isLoading = isLoadingCrate,
                    isEn = isEn,
                    onLoadA = { item -> controller.deckA.loadTrack(item); crateTargetDeck = null },
                    onLoadB = { item -> controller.deckB.loadTrack(item); crateTargetDeck = null },
                    onPickExternal = { target ->
                        pendingExternalDeck = target
                        externalAudioPicker.launch(arrayOf("audio/*"))
                    },
                    onRefresh = { controller.refreshCrate(state) },
                    onDismiss = { crateTargetDeck = null }
                )
            }

            // --- הגדרות מתקדמות לקונסולה (Crossfader Curve, Reverse, Limiter, Isolator EQ) ---
            if (showSettingsDialog) {
                ProDjSettingsDialog(
                    controller = controller,
                    mixer = mixerState,
                    deckA = deckAState,
                    isEn = isEn,
                    onDismiss = { showSettingsDialog = false }
                )
            }
        }
    }
}

// =========================================================================
// 3. שורת פקודה עליונה (REC + AUTOMIX + SPLIT CUE + CRATE + ROTATE + SETTINGS)
// =========================================================================

@Composable
private fun ProDjTopCommandBar(
    mixer: DjMixerUiState,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isLandscapeLocked: Boolean,
    crateCount: Int,
    isEn: Boolean,
    onToggleRecord: () -> Unit,
    onToggleAutoMix: () -> Unit,
    onToggleSplitCue: () -> Unit,
    onOpenCrate: () -> Unit,
    onToggleOrientation: () -> Unit,
    onOpenSettings: () -> Unit,
    onExit: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0A0E16))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        // Exit
        IconButton(onClick = onExit, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }

        // Brand + Master BPM readout
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "SONIFY PRO DJ",
                    color = DeckACyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.8.sp
                )
                val masterBpm = if (deckA.isMasterDeck) deckA.effectiveBpm else deckB.effectiveBpm
                Text(
                    text = String.format("%.1f BPM", masterBpm),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // REC Live Mix Button
        Surface(
            onClick = onToggleRecord,
            shape = RoundedCornerShape(8.dp),
            color = if (mixer.isRecording) DjRed.copy(alpha = 0.25f) else DjPanel,
            border = androidx.compose.foundation.BorderStroke(1.dp, if (mixer.isRecording) DjRed else DjBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(if (mixer.isRecording) DjRed else Color(0xFF7A869A))
                )
                val recTxt = if (mixer.isRecording) {
                    val m = mixer.recordingElapsedSec / 60
                    val s = mixer.recordingElapsedSec % 60
                    String.format("%02d:%02d", m, s)
                } else "REC"
                Text(recTxt, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
        }

        // AutoMix Pill
        SmallHardwareToggle(
            label = "AI MIX",
            active = mixer.autoMixEnabled,
            activeColor = DjGreen,
            onClick = onToggleAutoMix
        )

        // Split Cue Headphones
        SmallHardwareToggle(
            label = "SPLIT",
            active = mixer.splitCueHeadphones,
            activeColor = DjAmber,
            onClick = onToggleSplitCue
        )

        // Crate Browser
        Surface(
            onClick = onOpenCrate,
            shape = RoundedCornerShape(8.dp),
            color = DjPanel,
            border = androidx.compose.foundation.BorderStroke(1.dp, DjBorder)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(Icons.Rounded.LibraryMusic, contentDescription = null, tint = DeckACyan, modifier = Modifier.size(13.dp))
                Text(
                    text = if (crateCount > 0) "$crateCount" else if (isEn) "CRATE" else "שירים",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Orientation Lock Toggle (Landscape Club Mode!)
        IconButton(onClick = onToggleOrientation, modifier = Modifier.size(30.dp)) {
            Icon(
                imageVector = Icons.Rounded.ScreenRotation,
                contentDescription = null,
                tint = if (isLandscapeLocked) DeckACyan else Color(0xFF94A3B8),
                modifier = Modifier.size(17.dp)
            )
        }

        // Settings
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(30.dp)) {
            Icon(Icons.Rounded.Tune, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(17.dp))
        }
    }
}

// =========================================================================
// 4. גלי RGB סטריאו כפולים מסונכרנים (Stacked Beatmatch Waveforms + Phase Meter)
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
    val laneHeight = if (compact) 36.dp else 44.dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF06090E))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        SingleDeckRgbWaveformLane(
            deck = deckA,
            accent = DeckACyan,
            height = laneHeight,
            onScrub = onScrubA,
            onTapTitle = onOpenCrateA
        )

        // Phase Alignment Bar between Deck A & Deck B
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(Color(0xFF141B26))
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val midX = size.width * 0.5f
                drawLine(Color.White.copy(alpha = 0.35f), Offset(midX, 0f), Offset(midX, size.height), strokeWidth = 2f)
                val barX = midX + (phaseDiff * size.width * 0.45f)
                val aligned = abs(phaseDiff) < 0.08f
                val col = if (aligned) DjGreen else DjAmber
                drawRoundRect(
                    color = col,
                    topLeft = Offset(min(midX, barX), 1f),
                    size = Size(abs(barX - midX).coerceAtLeast(6f), size.height - 2f),
                    cornerRadius = CornerRadius(3f, 3f)
                )
            }
        }

        SingleDeckRgbWaveformLane(
            deck = deckB,
            accent = DeckBMagenta,
            height = laneHeight,
            onScrub = onScrubB,
            onTapTitle = onOpenCrateB
        )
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
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0C121C))
            .border(1.dp, accent.copy(alpha = if (deck.isPlaying) 0.55f else 0.22f), RoundedCornerShape(8.dp))
            .pointerInput(deck.track?.id) {
                detectTapGestures { offset ->
                    if (!deck.isLoaded) {
                        onTapTitle()
                    } else {
                        onScrub((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val midY = h * 0.5f

            // Active loop highlight region
            if (deck.loopActive && deck.loopEndMs > deck.loopStartMs) {
                val lx1 = (deck.loopStartMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) * w
                val lx2 = (deck.loopEndMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) * w
                drawRect(
                    color = DjGreen.copy(alpha = 0.22f),
                    topLeft = Offset(lx1, 0f),
                    size = Size((lx2 - lx1).coerceAtLeast(3f), h)
                )
            }

            if (wf != null) {
                val bins = wf.lowBins.size
                val barW = (w / bins.toFloat()).coerceAtLeast(1.2f)
                for (i in 0 until bins) {
                    val x = i * barW
                    val lowH = wf.lowBins[i] * (h * 0.44f)
                    val midH = wf.midBins[i] * (h * 0.36f)
                    val hiH = wf.highBins[i] * (h * 0.26f)
                    val passed = (i.toFloat() / bins.toFloat()) <= progress
                    val alphaMult = if (passed) 0.42f else 0.95f

                    // RGB 3-band layered bars (Red/Amber = Bass, Emerald/Cyan = Mid, Blue/White = High)
                    drawLine(
                        color = Color(0xFFFF4D4D).copy(alpha = 0.85f * alphaMult),
                        start = Offset(x, midY - lowH),
                        end = Offset(x, midY + lowH),
                        strokeWidth = barW * 0.85f
                    )
                    drawLine(
                        color = Color(0xFF00E5A0).copy(alpha = 0.85f * alphaMult),
                        start = Offset(x, midY - midH),
                        end = Offset(x, midY + midH),
                        strokeWidth = barW * 0.65f
                    )
                    drawLine(
                        color = Color(0xFF7DD3FC).copy(alpha = 0.90f * alphaMult),
                        start = Offset(x, midY - hiH),
                        end = Offset(x, midY + hiH),
                        strokeWidth = barW * 0.40f
                    )
                }
            }

            // Hot Cue markers along waveform
            deck.hotCuesMs.forEachIndexed { idx, cueMs ->
                if (cueMs != null && dur > 0L) {
                    val cx = (cueMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) * w
                    drawLine(
                        color = HotCuePalette[idx % HotCuePalette.size],
                        start = Offset(cx, 0f),
                        end = Offset(cx, h),
                        strokeWidth = 2.2f
                    )
                }
            }

            // Slip ghost playhead
            if (deck.slipMode && (deck.loopActive || deck.isTouchingJog)) {
                val gx = (deck.slipGhostPositionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f) * w
                drawLine(DjAmber.copy(alpha = 0.85f), Offset(gx, 0f), Offset(gx, h), strokeWidth = 2.5f)
            }

            // Main playhead needle
            val px = progress * w
            drawLine(Color.White, Offset(px, 0f), Offset(px, h), strokeWidth = 2.6f)
        }

        // Overlay HUD: Deck Badge + Title + Time + BPM + Key
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(
                    onClick = onTapTitle,
                    shape = RoundedCornerShape(4.dp),
                    color = accent.copy(alpha = 0.25f)
                ) {
                    Text(
                        text = deck.deckId.name,
                        color = accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                Text(
                    text = deck.track?.title ?: "טען שיר לדק ${deck.deckId.name}...",
                    color = Color.White,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { onTapTitle() }
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (deck.isAnalyzing) {
                    Text("ANALYZING...", color = DjAmber, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                } else if (deck.isLoaded) {
                    Text(
                        text = deck.camelotKey,
                        color = DjAmber,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = String.format("%.1f", deck.effectiveBpm),
                        color = accent,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace
                    )
                    val remMs = (deck.durationMs - deck.positionMs).coerceAtLeast(0L)
                    Text(
                        text = "-${formatDjTime(remMs)}",
                        color = if (remMs in 1L..20_000L && deck.isPlaying) DjRed else Color(0xFFCBD5E1),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// =========================================================================
// 5. תצוגות דקים (Portrait + Landscape 3-Column Club Hardware!)
// =========================================================================

@Composable
private fun PortraitDualDeckConsole(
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
        ProDjSingleDeckColumn(
            ctrl = controller.deckA,
            deck = deckA,
            accent = DeckACyan,
            isEn = isEn,
            onSync = { controller.syncDeck(DjDeckId.A) },
            onLoadClick = { onLoadDeck(DjDeckId.A) },
            modifier = Modifier.weight(1f)
        )
        ProDjSingleDeckColumn(
            ctrl = controller.deckB,
            deck = deckB,
            accent = DeckBMagenta,
            isEn = isEn,
            onSync = { controller.syncDeck(DjDeckId.B) },
            onLoadClick = { onLoadDeck(DjDeckId.B) },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun LandscapeDualDeckConsole(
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
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ProDjSingleDeckColumn(
            ctrl = controller.deckA,
            deck = deckA,
            accent = DeckACyan,
            isEn = isEn,
            onSync = { controller.syncDeck(DjDeckId.A) },
            onLoadClick = { onLoadDeck(DjDeckId.A) },
            compact = true,
            modifier = Modifier.weight(1.15f).verticalScroll(rememberScrollState())
        )

        // Center Compact Club Mixer Strip (Landscape)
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
                ProDjRotaryKnob("FILT A", deckA.filterValue, DjAmber, size = 40.dp, onChange = { controller.deckA.setFilter(it) }, onReset = { controller.deckA.setFilter(0f) })
                ProDjLedVuMeter(peakL = deckA.vuPeakL, peakR = deckB.vuPeakL, height = 44.dp)
                ProDjRotaryKnob("FILT B", deckB.filterValue, DjAmber, size = 40.dp, onChange = { controller.deckB.setFilter(it) }, onReset = { controller.deckB.setFilter(0f) })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SmallHardwareToggle("🎧 A", deckA.cueMonitorEnabled, DjAmber) { controller.deckA.toggleCueMonitor() }
                SmallHardwareToggle("🎧 B", deckB.cueMonitorEnabled, DjAmber) { controller.deckB.toggleCueMonitor() }
            }
        }

        ProDjSingleDeckColumn(
            ctrl = controller.deckB,
            deck = deckB,
            accent = DeckBMagenta,
            isEn = isEn,
            onSync = { controller.syncDeck(DjDeckId.B) },
            onLoadClick = { onLoadDeck(DjDeckId.B) },
            compact = true,
            modifier = Modifier.weight(1.15f).verticalScroll(rememberScrollState())
        )
    }
}

@Composable
private fun ProDjSingleDeckColumn(
    ctrl: ProDjDeckController,
    deck: DjDeckUiState,
    accent: Color,
    isEn: Boolean,
    onSync: () -> Unit,
    onLoadClick: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(DjPanel)
            .border(1.dp, accent.copy(alpha = if (deck.isPlaying) 0.50f else 0.22f), RoundedCornerShape(14.dp))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Deck Header + Load + Sync + Master
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallHardwareToggle("LOAD", false, accent, onClick = onLoadClick)
                SmallHardwareToggle("SYNC", deck.isSyncActive, accent, onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onSync()
                })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallHardwareToggle("KEY", deck.keyLockEnabled, DjAmber) { ctrl.toggleKeyLock() }
                SmallHardwareToggle("SLIP", deck.slipMode, DjViolet) { ctrl.toggleSlipMode() }
            }
        }

        // Motorized Interactive Jog Wheel
        ProDjJogWheel(
            deck = deck,
            accent = accent,
            diameter = if (compact) 128.dp else 148.dp,
            onTouchStart = { ctrl.onJogTouchStart() },
            onRotateDelta = { ctrl.onJogRotateDelta(it) },
            onTouchEnd = { ctrl.onJogTouchEnd() }
        )

        // Platter Mode + Vinyl Brake + Backspin + Tap BPM
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            SmallHardwareToggle(if (deck.vinylMode) "VINYL" else "CDJ", deck.vinylMode, accent) { ctrl.toggleVinylMode() }
            SmallHardwareToggle("BRAKE", false, DjRed) { ctrl.triggerVinylBrake() }
            SmallHardwareToggle("SPIN", false, DjAmber) { ctrl.triggerBackspin() }
            SmallHardwareToggle("TAP", false, DjGreen) { ctrl.tapBpm() }
        }

        // Pitch / Tempo Fader + Range + Bend
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = String.format("%+.1f%%", deck.pitchPercent * 100f),
                    color = accent,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.clickable { ctrl.setPitchPercent(0f) }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SmallHardwareToggle(deck.pitchRange.label, false, Color.White) { ctrl.cyclePitchRange() }
                    SmallHardwareToggle("÷2", false, Color.White) { ctrl.scaleBpm(0.5f) }
                    SmallHardwareToggle("×2", false, Color.White) { ctrl.scaleBpm(2.0f) }
                }
            }
            Slider(
                value = deck.pitchPercent,
                onValueChange = { ctrl.setPitchPercent(it) },
                valueRange = -deck.pitchRange.maxPercent..deck.pitchRange.maxPercent,
                colors = SliderDefaults.colors(
                    thumbColor = accent,
                    activeTrackColor = accent,
                    inactiveTrackColor = DjBorder
                ),
                modifier = Modifier.height(26.dp)
            )
            // Quick Semitone Shift & Pitch Bend (- / +)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    SmallHardwareToggle("BEND-", false, Color.White) { ctrl.beatJump(-0.125f) }
                    SmallHardwareToggle("BEND+", false, Color.White) { ctrl.beatJump(0.125f) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallHardwareToggle("♭", false, DjAmber) { ctrl.setSemitoneShift(deck.semitoneShift - 1) }
                    Text(
                        text = if (deck.semitoneShift == 0) "0st" else "${if (deck.semitoneShift > 0) "+" else ""}${deck.semitoneShift}st",
                        color = if (deck.semitoneShift != 0) DjAmber else Color(0xFF94A3B8),
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.clickable { ctrl.setSemitoneShift(0) }
                    )
                    SmallHardwareToggle("♯", false, DjAmber) { ctrl.setSemitoneShift(deck.semitoneShift + 1) }
                }
            }
        }

        // Quick 4-Pad Hot Cue / Loop Strip right on Deck View
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (slot in 0 until 4) {
                val cueSet = deck.hotCuesMs[slot] != null
                val col = HotCuePalette[slot]
                Surface(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        ctrl.triggerHotCue(slot)
                    },
                    modifier = Modifier.weight(1f).height(30.dp),
                    shape = RoundedCornerShape(7.dp),
                    color = if (cueSet) col.copy(alpha = 0.28f) else Color(0xFF0E131D),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (cueSet) col else DjBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (cueSet) "C${slot + 1}" else "+${slot + 1}",
                            color = if (cueSet) Color.White else Color(0xFF7B879B),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }

        // Quick Loop Bar (1, 2, 4, EXIT)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf(1f to "1", 2f to "2", 4f to "4", 8f to "8").forEach { (b, lbl) ->
                val active = deck.loopActive && deck.loopBeats == b
                Surface(
                    onClick = { ctrl.toggleAutoLoop(b) },
                    modifier = Modifier.weight(1f).height(26.dp),
                    shape = RoundedCornerShape(6.dp),
                    color = if (active) DjGreen.copy(alpha = 0.28f) else Color(0xFF0E131D),
                    border = androidx.compose.foundation.BorderStroke(1.dp, if (active) DjGreen else DjBorder)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(lbl, color = if (active) DjGreen else Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Transport Buttons: CUE + PLAY/PAUSE (Hardware CDJ Circle Buttons!)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Pioneer-style CUE Button (Tap = set/return, Hold = temporary preview!)
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1D1A12))
                    .border(2.5.dp, DjAmber, CircleShape)
                    .pointerInput(deck.track?.id) {
                        detectTapGestures(
                            onTap = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                ctrl.triggerMainCue()
                            },
                            onPress = {
                                if (!deck.isPlaying && deck.isLoaded) {
                                    val released = tryAwaitRelease()
                                    if (released) { /* tap handled */ }
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Text("CUE", color = DjAmber, fontSize = 12.sp, fontWeight = FontWeight.Black)
            }

            // Pioneer-style PLAY / PAUSE Button
            val playGlow by animateColorAsState(
                targetValue = if (deck.isPlaying) DjGreen else Color(0xFF334155),
                label = "play_glow"
            )
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(CircleShape)
                    .background(if (deck.isPlaying) DjGreen.copy(alpha = 0.22f) else Color(0xFF111922))
                    .border(2.8.dp, playGlow, CircleShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        ctrl.togglePlayPause()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (deck.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = if (deck.isPlaying) DjGreen else Color.White,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

// =========================================================================
// 6. פלטת Jog Wheel ממונעת אינטראקטיבית (Canvas Hardware Vinyl/CDJ Platter)
// =========================================================================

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
                    val cx = size.width * 0.5f
                    val cy = size.height * 0.5f
                    var lastAngle = atan2(down.position.y - cy, down.position.x - cx)
                    onTouchStart()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            onTouchEnd()
                            break
                        }
                        val curAngle = atan2(change.position.y - cy, change.position.x - cx)
                        var deltaRad = curAngle - lastAngle
                        if (deltaRad > PI) deltaRad -= (2.0 * PI).toFloat()
                        if (deltaRad < -PI) deltaRad += (2.0 * PI).toFloat()
                        lastAngle = curAngle
                        val deltaDeg = (deltaRad * 180f / PI.toFloat())
                        if (abs(deltaDeg) > 0.15f) {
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

            // Brushed aluminum outer platter ring
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF283244), Color(0xFF141A24), Color(0xFF0A0D13)),
                    center = center,
                    radius = r
                ),
                radius = r
            )

            // Glowing LED status halo (brightens when touched or playing!)
            val ringAlpha = when {
                deck.isTouchingJog -> 0.98f
                deck.isPlaying -> 0.80f
                else -> 0.30f
            }
            drawCircle(
                color = if (deck.isTouchingJog) DjAmber else accent.copy(alpha = ringAlpha),
                radius = r - 3.dp.toPx(),
                style = Stroke(width = 3.dp.toPx())
            )

            // Rotating vinyl grooves + strobe dots + position needle
            rotate(degrees = deck.jogAngleDeg, pivot = center) {
                // Dark vinyl surface
                drawCircle(color = Color(0xFF0A0D12), radius = r * 0.86f)

                // Micro vinyl grooves
                for (g in 4..9) {
                    val gr = r * (0.38f + g * 0.048f)
                    drawCircle(
                        color = Color.White.copy(alpha = if (g % 2 == 0) 0.07f else 0.03f),
                        radius = gr,
                        style = Stroke(width = 1f)
                    )
                }

                // Strobe dots around platter edge (24 dots)
                val dotR = r * 0.90f
                for (d in 0 until 24) {
                    val rad = (d * 15.0) * PI / 180.0
                    val dx = center.x + cos(rad).toFloat() * dotR
                    val dy = center.y + sin(rad).toFloat() * dotR
                    drawCircle(
                        color = if (d % 6 == 0) accent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.25f),
                        radius = if (d % 6 == 0) 2.2f else 1.2f,
                        center = Offset(dx, dy)
                    )
                }

                // Vinyl Specular sheen wedge
                drawLine(
                    color = accent.copy(alpha = 0.28f),
                    start = center,
                    end = Offset(center.x, center.y - r * 0.84f),
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round
                )

                // Crisp LED position needle
                drawLine(
                    color = Color.White,
                    start = Offset(center.x, center.y - r * 0.36f),
                    end = Offset(center.x, center.y - r * 0.85f),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Inner metallic center hub ring
            drawCircle(color = DjChassis, radius = r * 0.38f)
            drawCircle(color = accent.copy(alpha = 0.6f), radius = r * 0.38f, style = Stroke(width = 1.6.dp.toPx()))
        }

        // Center Display: Artwork or BPM/Key Digital CDJ Screen
        Box(
            modifier = Modifier
                .size(diameter * 0.36f)
                .clip(CircleShape)
                .background(Color(0xFF0A0F18)),
            contentAlignment = Alignment.Center
        ) {
            val artUrl = deck.track?.artworkUrl.orEmpty()
            if (artUrl.isNotBlank()) {
                ArtworkImage(
                    url = artUrl,
                    contentDescription = deck.track?.title ?: "",
                    modifier = Modifier.fillMaxSize(),
                    trackId = deck.track?.id ?: "",
                    targetSizePx = 160
                )
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f)))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = String.format("%.1f", deck.effectiveBpm),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = deck.camelotKey,
                    color = accent,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// =========================================================================
// 7. מיקסר מועדון מלא: 3-Band Isolator EQ + Kills + Filter + Trim + VU Meters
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
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Deck A Channel Strip
            MixerChannelStripCard(
                ctrl = controller.deckA,
                deck = deckA,
                accent = DeckACyan,
                isEn = isEn,
                modifier = Modifier.weight(1f)
            )

            // Center Master Strip + Dual Stereo LED VU Meters
            Column(
                modifier = Modifier
                    .width(74.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(DjPanel)
                    .border(1.dp, DjBorder, RoundedCornerShape(14.dp))
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("MASTER", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Black)
                ProDjRotaryKnob(
                    label = "VOL",
                    value = (mixer.masterVolume / 1.2f),
                    accent = DjGreen,
                    bipolar = false,
                    size = 46.dp,
                    onChange = { controller.setMasterVolume(it * 1.2f) },
                    onReset = { controller.setMasterVolume(0.95f) }
                )
                ProDjLedVuMeter(peakL = mixer.masterPeakL, peakR = mixer.masterPeakR, height = 115.dp)
                SmallHardwareToggle("LIMIT", mixer.masterLimiterEnabled, DjGreen) { controller.toggleMasterLimiter() }
                SmallHardwareToggle("ISO", deckA.isolatorEqMode, DjAmber) {
                    controller.deckA.toggleIsolatorEq()
                    controller.deckB.toggleIsolatorEq()
                }
            }

            // Deck B Channel Strip
            MixerChannelStripCard(
                ctrl = controller.deckB,
                deck = deckB,
                accent = DeckBMagenta,
                isEn = isEn,
                modifier = Modifier.weight(1f)
            )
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("CH ${deck.deckId.name}", color = accent, fontSize = 12.sp, fontWeight = FontWeight.Black)
            SmallHardwareToggle("🎧 CUE", deck.cueMonitorEnabled, DjAmber) { ctrl.toggleCueMonitor() }
        }

        // Trim + Filter + Resonance
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ProDjRotaryKnob(
                label = "TRIM",
                value = (deck.trimGain / 1.8f),
                accent = Color.White,
                bipolar = false,
                size = 44.dp,
                onChange = { ctrl.setTrimGain(it * 1.8f) },
                onReset = { ctrl.setTrimGain(1.0f) }
            )
            ProDjRotaryKnob(
                label = "FILTER",
                value = deck.filterValue,
                accent = DjAmber,
                bipolar = true,
                size = 44.dp,
                onChange = { ctrl.setFilter(it) },
                onReset = { ctrl.setFilter(0f) }
            )
        }

        // 3-Band EQ with Hardware Kill Buttons!
        EqKnobWithKillRow("HIGH", deck.eqHigh, deck.killHigh, accent, { ctrl.setEq(high = it) }, { ctrl.setEq(high = 0f) }, { ctrl.toggleKill(2) })
        EqKnobWithKillRow("MID", deck.eqMid, deck.killMid, accent, { ctrl.setEq(mid = it) }, { ctrl.setEq(mid = 0f) }, { ctrl.toggleKill(1) })
        EqKnobWithKillRow("LOW", deck.eqLow, deck.killLow, accent, { ctrl.setEq(low = it) }, { ctrl.setEq(low = 0f) }, { ctrl.toggleKill(0) })

        // Filter Resonance + Channel Volume Fader
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Q", color = DjAmber, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Slider(
                value = deck.filterResonance,
                onValueChange = { ctrl.setFilterResonance(it) },
                valueRange = 0.707f..4.2f,
                colors = SliderDefaults.colors(thumbColor = DjAmber, activeTrackColor = DjAmber),
                modifier = Modifier.weight(1f).height(24.dp)
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (isEn) "VOL" else "עוצמה", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Slider(
                value = deck.channelVolume,
                onValueChange = { ctrl.setChannelVolume(it) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                modifier = Modifier.weight(1f).height(26.dp)
            )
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        ProDjRotaryKnob(
            label = label,
            value = value,
            accent = if (killed) DjRed else accent,
            bipolar = true,
            size = 44.dp,
            onChange = onChange,
            onReset = onReset
        )
        SmallHardwareToggle("KILL", killed, DjRed, onClick = onToggleKill)
    }
}

// =========================================================================
// 8. 8-Pad Performance Matrix לכל דק (Hot Cues / Auto Loops / Loop Roll / Sampler)
// =========================================================================

@Composable
private fun ProDjDualPadsAndLoopsPanel(
    deckACtrl: ProDjDeckController,
    deckBCtrl: ProDjDeckController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    deleteModeA: Boolean,
    deleteModeB: Boolean,
    onToggleDeleteA: () -> Unit,
    onToggleDeleteB: () -> Unit,
    sampler: ProDjSamplerEngine,
    isEn: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        DeckPerformancePadsCard(deckACtrl, deckA, DeckACyan, deleteModeA, onToggleDeleteA, sampler, isEn)
        DeckPerformancePadsCard(deckBCtrl, deckB, DeckBMagenta, deleteModeB, onToggleDeleteB, sampler, isEn)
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "DECK ${deck.deckId.name} • PADS",
                color = accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.Black
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DjPadMode.entries.forEach { mode ->
                    SmallHardwareToggle(
                        label = if (isEn) mode.labelEn else mode.labelHe,
                        active = deck.padMode == mode,
                        activeColor = accent,
                        onClick = { ctrl.setPadMode(mode) }
                    )
                }
            }
        }

        when (deck.padMode) {
            DjPadMode.HOT_CUE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (deleteMode) (if (isEn) "Tap a cue pad to DELETE" else "לחץ על פד כדי למחוק נקודת Cue")
                        else (if (isEn) "Tap to Set / Jump instantly" else "לחיצה לקביעה או קפיצה מיידית"),
                        color = if (deleteMode) DjRed else Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                    SmallHardwareToggle(if (isEn) "DELETE" else "מחק Cue", deleteMode, DjRed, onClick = onToggleDelete)
                }
                for (row in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (col in 0..3) {
                            val idx = row * 4 + col
                            val cueMs = deck.hotCuesMs[idx]
                            val padCol = HotCuePalette[idx]
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (deleteMode) ctrl.clearHotCue(idx) else ctrl.triggerHotCue(idx)
                                },
                                modifier = Modifier.weight(1f).height(50.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = if (cueMs != null) padCol.copy(alpha = 0.28f) else Color(0xFF0D121B),
                                border = androidx.compose.foundation.BorderStroke(1.4.dp, if (cueMs != null) padCol else DjBorder)
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "CUE ${idx + 1}",
                                        color = if (cueMs != null) Color.White else Color(0xFF64748B),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                    Text(
                                        text = if (cueMs != null) formatDjTime(cueMs) else "--:--",
                                        color = if (cueMs != null) padCol else Color(0xFF475569),
                                        fontSize = 9.5.sp,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }
                            }
                        }
                    }
                }
            }

            DjPadMode.AUTO_LOOP -> {
                val loopSizes = listOf(0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1", 2f to "2", 4f to "4", 8f to "8", 16f to "16")
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0..3) {
                            val (beats, lbl) = loopSizes[r * 4 + c]
                            val active = deck.loopActive && deck.loopBeats == beats
                            Surface(
                                onClick = { ctrl.toggleAutoLoop(beats) },
                                modifier = Modifier.weight(1f).height(44.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = if (active) DjGreen.copy(alpha = 0.30f) else Color(0xFF0D121B),
                                border = androidx.compose.foundation.BorderStroke(1.3.dp, if (active) DjGreen else DjBorder)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text("$lbl B", color = if (active) DjGreen else Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                        }
                    }
                }
                // Manual Loop + Beat Jump controls
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SmallHardwareToggle("IN", false, DjGreen) { ctrl.setLoopIn() }
                    SmallHardwareToggle("OUT", deck.loopActive, DjGreen) { ctrl.setLoopOut() }
                    SmallHardwareToggle("÷2", false, DjAmber) { ctrl.halveLoop() }
                    SmallHardwareToggle("×2", false, DjAmber) { ctrl.doubleLoop() }
                    SmallHardwareToggle("EXIT", false, DjRed) { ctrl.exitLoop() }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    SmallHardwareToggle("« 4B", false, accent) { ctrl.beatJump(-4f) }
                    SmallHardwareToggle("‹ 1B", false, accent) { ctrl.beatJump(-1f) }
                    SmallHardwareToggle("1B ›", false, accent) { ctrl.beatJump(1f) }
                    SmallHardwareToggle("4B »", false, accent) { ctrl.beatJump(4f) }
                    SmallHardwareToggle("GRID-", false, Color.White) { ctrl.nudgeBeatGrid(-15L) }
                    SmallHardwareToggle("GRID+", false, Color.White) { ctrl.nudgeBeatGrid(15L) }
                }
            }

            DjPadMode.LOOP_ROLL -> {
                Text(
                    text = if (isEn) "Press & HOLD any pad for momentary Beat Roll (snaps back on release!)"
                    else "לחץ והחזק ללופ רול רגעי — בשחרור השיר ממשיך מאותה נקודה בזמן אמת!",
                    color = Color(0xFF94A3B8),
                    fontSize = 11.sp
                )
                val rolls = listOf(0.0625f to "1/16", 0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1 BEAT", 2f to "2 BEATS")
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rolls.take(3).forEach { (b, lbl) ->
                        MomentaryRollPad(lbl, deck.activeRollBeats == b, DjViolet, Modifier.weight(1f), { ctrl.startLoopRoll(b) }, { ctrl.stopLoopRoll() })
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rolls.drop(3).forEach { (b, lbl) ->
                        MomentaryRollPad(lbl, deck.activeRollBeats == b, DjViolet, Modifier.weight(1f), { ctrl.startLoopRoll(b) }, { ctrl.stopLoopRoll() })
                    }
                }
            }

            DjPadMode.SAMPLER -> {
                val pads = DjSamplerPad.entries
                for (r in 0..1) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (c in 0..3) {
                            val pad = pads[r * 4 + c]
                            val col = Color(pad.colorHex)
                            Surface(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    sampler.triggerPad(pad)
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = col.copy(alpha = 0.22f),
                                border = androidx.compose.foundation.BorderStroke(1.3.dp, col)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(4.dp)) {
                                    Text(
                                        text = if (isEn) pad.titleEn else pad.titleHe,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        textAlign = TextAlign.Center,
                                        maxLines = 2
                                    )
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
private fun MomentaryRollPad(
    label: String,
    active: Boolean,
    color: Color,
    modifier: Modifier,
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit
) {
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) color.copy(alpha = 0.40f) else Color(0xFF0D121B))
            .border(1.5.dp, if (active) color else DjBorder, RoundedCornerShape(10.dp))
            .pointerInput(label) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    onPressStart()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                    }
                    onPressEnd()
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (active) Color.White else color, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
    }
}

// =========================================================================
// 9. פאנל אפקטים מקצועי (6 Real-Time Studio FX + 2D Interactive XY Touchpad!)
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
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Deck Selector + FX Power
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallHardwareToggle("FX DECK A", selectedFxDeck == DjDeckId.A, DeckACyan) { selectedFxDeck = DjDeckId.A }
                SmallHardwareToggle("FX DECK B", selectedFxDeck == DjDeckId.B, DeckBMagenta) { selectedFxDeck = DjDeckId.B }
            }
            SmallHardwareToggle(
                label = if (deck.fxEnabled) "FX ON" else "FX OFF",
                active = deck.fxEnabled,
                activeColor = DjGreen,
                onClick = { ctrl.toggleFxEnabled() }
            )
        }

        // 6 Studio FX Selector Chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DjFxType.entries.forEach { fx ->
                val sel = deck.fxType == fx
                Surface(
                    onClick = { ctrl.setFxType(fx) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (sel) accent.copy(alpha = 0.28f) else DjPanel,
                    border = androidx.compose.foundation.BorderStroke(1.2.dp, if (sel) accent else DjBorder)
                ) {
                    Text(
                        text = if (isEn) fx.labelEn else fx.labelHe,
                        color = if (sel) Color.White else Color(0xFF94A3B8),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }
        }

        // Beat Division Selector (for Echo / Gater)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (isEn) "Beat Sync:" else "סנכרון ביט:", color = Color(0xFF94A3B8), fontSize = 11.5.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(0.125f to "1/8", 0.25f to "1/4", 0.5f to "1/2", 1f to "1", 2f to "2").forEach { (div, lbl) ->
                    SmallHardwareToggle(lbl, deck.fxBeatDivision == div, accent) { ctrl.setFxBeatDivision(div) }
                }
            }
        }

        // Wet / Dry Mix Slider
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("DRY/WET ${(deck.fxWetDry * 100).toInt()}%", color = accent, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            Slider(
                value = deck.fxWetDry,
                onValueChange = { ctrl.setFxWetDry(it) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                modifier = Modifier.weight(1f)
            )
        }

        // Interactive 2D XY FX Touchpad
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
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
                val stepX = size.width / 6f
                val stepY = size.height / 4f
                for (i in 1..5) {
                    drawLine(DjBorder.copy(alpha = 0.45f), Offset(i * stepX, 0f), Offset(i * stepX, size.height), strokeWidth = 1f)
                }
                for (j in 1..3) {
                    drawLine(DjBorder.copy(alpha = 0.45f), Offset(0f, j * stepY), Offset(size.width, j * stepY), strokeWidth = 1f)
                }
                val px = deck.fxParamX * size.width
                val py = (1f - deck.fxParamY) * size.height
                drawLine(accent.copy(alpha = 0.55f), Offset(px, 0f), Offset(px, size.height), strokeWidth = 1.6f)
                drawLine(accent.copy(alpha = 0.55f), Offset(0f, py), Offset(size.width, py), strokeWidth = 1.6f)
                drawCircle(
                    brush = Brush.radialGradient(listOf(accent.copy(alpha = 0.55f), Color.Transparent), center = Offset(px, py), radius = 42.dp.toPx()),
                    radius = 42.dp.toPx(),
                    center = Offset(px, py)
                )
                drawCircle(color = accent, radius = 10.dp.toPx(), center = Offset(px, py))
                drawCircle(color = Color.White, radius = 4.dp.toPx(), center = Offset(px, py))
            }
            Text(
                text = "XY FX PAD • ${if (isEn) deck.fxType.labelEn else deck.fxType.labelHe} (X:${(deck.fxParamX * 100).toInt()}% Y:${(deck.fxParamY * 100).toInt()}%)",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
            )
        }
    }
}

// =========================================================================
// 10. פאנל Stems בזמן אמת (בידוד שירה / אינסטרומנטלי / בס / תופים!)
// =========================================================================

@Composable
private fun ProDjDualStemsPanel(
    deckACtrl: ProDjDeckController,
    deckBCtrl: ProDjDeckController,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = if (isEn) "Real-Time DSP Stems Separation (Zero Latency)"
            else "הפרדת ערוצים (Stems) בזמן אמת — בודד שירה, קצב, בס או קריוקי בלחיצה!",
            color = Color(0xFF94A3B8),
            fontSize = 11.5.sp
        )
        DeckStemCard(deckACtrl, deckA, DeckACyan, isEn)
        DeckStemCard(deckBCtrl, deckB, DeckBMagenta, isEn)
    }
}

@Composable
private fun DeckStemCard(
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
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "DECK ${deck.deckId.name} • ${deck.track?.title ?: "---"}",
                color = accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (isEn) deck.stemMode.labelEn else deck.stemMode.labelHe,
                color = DjAmber,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }

        // Live 3-Band Energy Spectrum Bars
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StemEnergyBar("BASS", deck.lowEnergy, Color(0xFFFF4D4D), Modifier.weight(1f))
            StemEnergyBar("MID/VOC", deck.midEnergy, DjGreen, Modifier.weight(1f))
            StemEnergyBar("HIGH/DRUM", deck.highEnergy, DeckACyan, Modifier.weight(1f))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DjStemMode.entries.forEach { mode ->
                val sel = deck.stemMode == mode
                Surface(
                    onClick = { ctrl.setStemMode(mode) },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = if (sel) accent.copy(alpha = 0.28f) else Color(0xFF0D121B),
                    border = androidx.compose.foundation.BorderStroke(1.3.dp, if (sel) accent else DjBorder)
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(mode.shortLabel, color = if (sel) Color.White else accent, fontSize = 11.sp, fontWeight = FontWeight.Black)
                        Text(
                            text = if (isEn) mode.labelEn.take(6) else mode.labelHe.take(8),
                            color = Color(0xFF94A3B8),
                            fontSize = 8.5.sp,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StemEnergyBar(label: String, level: Float, color: Color, modifier: Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, color = Color(0xFF94A3B8), fontSize = 9.sp, fontWeight = FontWeight.Bold)
        Box(modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF0A0E15))) {
            Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(level.coerceIn(0.03f, 1f)).background(color))
        }
    }
}

// =========================================================================
// 11. פאנל סאמפלר DJ מלא (8 פדי סאונד מסונתזים + עוצמת סאמפלר)
// =========================================================================

@Composable
private fun ProDjFullSamplerPanel(
    sampler: ProDjSamplerEngine,
    mixer: DjMixerUiState,
    onVolumeChanged: (Float) -> Unit,
    isEn: Boolean
) {
    val haptic = LocalHapticFeedback.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (isEn) "SAMPLER VOL ${(mixer.samplerVolume * 100).toInt()}%" else "עוצמת סאמפלר ${(mixer.samplerVolume * 100).toInt()}%",
                color = DjAmber,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Slider(
                value = mixer.samplerVolume,
                onValueChange = onVolumeChanged,
                valueRange = 0.05f..1f,
                colors = SliderDefaults.colors(thumbColor = DjAmber, activeTrackColor = DjAmber),
                modifier = Modifier.weight(1f)
            )
        }

        val pads = DjSamplerPad.entries
        for (r in 0..1) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (c in 0..3) {
                    val pad = pads[r * 4 + c]
                    val col = Color(pad.colorHex)
                    Surface(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            sampler.triggerPad(pad)
                        },
                        modifier = Modifier.weight(1f).height(88.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = col.copy(alpha = 0.20f),
                        border = androidx.compose.foundation.BorderStroke(1.8.dp, col)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(6.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = col, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = if (isEn) pad.titleEn else pad.titleHe,
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 12. פס תחתון קבוע: Crossfader מקצועי + Auto-Fade (`<< A` / `B >>`) + VU
// =========================================================================

@Composable
private fun ProDjBottomCrossfaderDock(
    controller: ProDjConsoleController,
    mixer: DjMixerUiState,
    deckA: DjDeckUiState,
    deckB: DjDeckUiState,
    isEn: Boolean
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0A0F18))
            .border(1.dp, DjBorder)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Auto-Fade to A
            Surface(
                onClick = { controller.triggerAutoFadeTo(DjDeckId.A) },
                shape = RoundedCornerShape(8.dp),
                color = DeckACyan.copy(alpha = 0.20f),
                border = androidx.compose.foundation.BorderStroke(1.dp, DeckACyan)
            ) {
                Text(
                    text = "« A",
                    color = DeckACyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }

            // Crossfader Track
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Slider(
                    value = mixer.crossfader,
                    onValueChange = { controller.setCrossfader(it) },
                    valueRange = -1f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = DeckACyan.copy(alpha = 0.65f),
                        inactiveTrackColor = DeckBMagenta.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier.fillMaxWidth().height(30.dp)
                )
            }

            // Auto-Fade to B
            Surface(
                onClick = { controller.triggerAutoFadeTo(DjDeckId.B) },
                shape = RoundedCornerShape(8.dp),
                color = DeckBMagenta.copy(alpha = 0.20f),
                border = androidx.compose.foundation.BorderStroke(1.dp, DeckBMagenta)
            ) {
                Text(
                    text = "B »",
                    color = DeckBMagenta,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        // Mini Footer Info: Curve + Auto-Fade Time + Deck VU Mini Bars
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("A", color = DeckACyan, fontSize = 10.sp, fontWeight = FontWeight.Black)
                Box(modifier = Modifier.width(46.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF1B2333))) {
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(deckA.vuPeakL.coerceIn(0f, 1f)).background(DeckACyan))
                }
            }
            Text(
                text = "${if (isEn) mixer.crossfaderCurve.labelEn else mixer.crossfaderCurve.labelHe} • ${mixer.autoFadeDurationSec.roundToInt()}s",
                color = Color(0xFF94A3B8),
                fontSize = 9.5.sp,
                modifier = Modifier.clickable { controller.cycleCrossfaderCurve() }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.width(46.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF1B2333))) {
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(deckB.vuPeakL.coerceIn(0f, 1f)).background(DeckBMagenta))
                }
                Text("B", color = DeckBMagenta, fontSize = 10.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

// =========================================================================
// 13. רכיבי חומרה מותאמים (Rotary DJ Knob + 14-Segment LED VU Meter)
// =========================================================================

@Composable
private fun ProDjRotaryKnob(
    label: String,
    value: Float, // bipolar: -1..+1, unipolar: 0..1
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
    val sweepAngle = 270f
    val startAngle = 135f
    val pointerAngleDeg = startAngle + norm * sweepAngle

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Box(
            modifier = Modifier
                .size(size)
                .pointerInput(bipolar) {
                    detectTapGestures(
                        onDoubleTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onReset()
                        }
                    )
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

                // Background Track Arc
                drawArc(
                    color = Color(0xFF253045),
                    startAngle = startAngle,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = tl,
                    size = arcSize,
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )

                // Active Glowing Arc
                if (bipolar) {
                    val midAngle = 270f
                    val sweep = value.coerceIn(-1f, 1f) * 135f
                    drawArc(
                        color = accent,
                        startAngle = midAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = tl,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                } else {
                    drawArc(
                        color = accent,
                        startAngle = startAngle,
                        sweepAngle = norm * sweepAngle,
                        useCenter = false,
                        topLeft = tl,
                        size = arcSize,
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                }

                // Metallic Knob Cap
                val capR = this.size.minDimension * 0.34f
                val center = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
                drawCircle(
                    brush = Brush.radialGradient(listOf(Color(0xFF334155), Color(0xFF0F172A)), center = center, radius = capR),
                    radius = capR,
                    center = center
                )
                drawCircle(color = Color.White.copy(alpha = 0.16f), radius = capR, center = center, style = Stroke(width = 1f))

                // Indicator Notch
                val rad = pointerAngleDeg * PI / 180.0
                val p1 = Offset(center.x + cos(rad).toFloat() * (capR * 0.25f), center.y + sin(rad).toFloat() * (capR * 0.25f))
                val p2 = Offset(center.x + cos(rad).toFloat() * (capR * 0.90f), center.y + sin(rad).toFloat() * (capR * 0.90f))
                drawLine(Color.White, p1, p2, strokeWidth = 2.2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        Text(label, color = Color(0xFFAAB6C8), fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ProDjLedVuMeter(
    peakL: Float,
    peakR: Float,
    height: Dp
) {
    val segments = 14
    Canvas(
        modifier = Modifier
            .width(26.dp)
            .height(height)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFF070A0F))
            .padding(3.dp)
    ) {
        val segH = (size.height - (segments - 1) * 2f) / segments.toFloat()
        val colW = (size.width - 4f) * 0.5f
        for (i in 0 until segments) {
            val frac = (i + 1).toFloat() / segments.toFloat()
            val y = size.height - (i + 1) * segH - i * 2f
            val baseColor = when {
                frac > 0.85f -> DjRed
                frac > 0.65f -> DjAmber
                else -> DjGreen
            }
            val litL = peakL >= frac * 0.92f
            val litR = peakR >= frac * 0.92f
            drawRect(
                color = if (litL) baseColor else baseColor.copy(alpha = 0.14f),
                topLeft = Offset(0f, y),
                size = Size(colW, segH)
            )
            drawRect(
                color = if (litR) baseColor else baseColor.copy(alpha = 0.14f),
                topLeft = Offset(colW + 4f, y),
                size = Size(colW, segH)
            )
        }
    }
}

@Composable
private fun SmallHardwareToggle(
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(7.dp),
        color = if (active) activeColor.copy(alpha = 0.26f) else Color(0xFF0E131D),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (active) activeColor else DjBorder)
    ) {
        Text(
            text = label,
            color = if (active) Color.White else Color(0xFF94A3B8),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
        )
    }
}

// =========================================================================
// 14. דפדפן שירים לקונסולה (Track Crate Browser — Load A / Load B / File Picker)
// =========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProDjTrackCrateSheet(
    initialDeck: DjDeckId,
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
    var filterMode by remember { mutableStateOf("ALL") } // ALL, OFFLINE, LOCAL

    val filtered = remember(items, query, filterMode) {
        items.filter { item ->
            val matchFilter = when (filterMode) {
                "OFFLINE" -> item.sourceLabel == "הורדות"
                "LOCAL" -> item.sourceLabel == "מכשיר"
                else -> true
            }
            val matchQuery = query.isBlank() ||
                item.title.contains(query, ignoreCase = true) ||
                item.artist.contains(query, ignoreCase = true)
            matchFilter && matchQuery
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF10151F),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .padding(horizontal = 14.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEn) "DJ Track Crate (${filtered.size})" else "ספריית שירים ל-DJ (${filtered.size})",
                    color = Color.White,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { onPickExternal(initialDeck) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isEn) "File" else "בחר קובץ", fontSize = 12.sp)
                    }
                    IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = DeckACyan)
                    }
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
                Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DeckACyan)
                }
            } else if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (isEn) "No tracks found — download songs or pick an audio file."
                        else "לא נמצאו שירים — הורד שירים לאופליין או בחר קובץ שמע מהמכשיר.",
                        color = Color(0xFF94A3B8),
                        textAlign = TextAlign.Center,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(DjPanel)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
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
                            Surface(
                                onClick = { onLoadA(item) },
                                shape = RoundedCornerShape(8.dp),
                                color = DeckACyan.copy(alpha = 0.22f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, DeckACyan)
                            ) {
                                Text("DECK A", color = DeckACyan, fontSize = 10.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                            }
                            Surface(
                                onClick = { onLoadB(item) },
                                shape = RoundedCornerShape(8.dp),
                                color = DeckBMagenta.copy(alpha = 0.22f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, DeckBMagenta)
                            ) {
                                Text("DECK B", color = DeckBMagenta, fontSize = 10.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 15. דיאלוג הגדרות מתקדמות לקונסולת ה-DJ
// =========================================================================

@Composable
private fun ProDjSettingsDialog(
    controller: ProDjConsoleController,
    mixer: DjMixerUiState,
    deckA: DjDeckUiState,
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141B26),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFCBD5E1),
        title = { Text(if (isEn) "Pro DJ Hardware Settings" else "הגדרות קונסולת DJ מקצועית", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Crossfader Curve" else "עקומת Crossfader", fontSize = 13.sp)
                    SmallHardwareToggle(if (isEn) mixer.crossfaderCurve.labelEn else mixer.crossfaderCurve.labelHe, true, DeckACyan) {
                        controller.cycleCrossfaderCurve()
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Reverse Crossfader (Hamster)" else "היפוך Crossfader (סקראץ')", fontSize = 13.sp)
                    Switch(checked = mixer.crossfaderReverse, onCheckedChange = { controller.toggleCrossfaderReverse() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Auto-Fade Duration" else "משך מעבר Auto-Fade", fontSize = 13.sp)
                    SmallHardwareToggle("${mixer.autoFadeDurationSec.roundToInt()}s", true, DjAmber) {
                        controller.cycleAutoFadeDuration()
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Isolator EQ Mode (-48dB Hard Kill)" else "מצב Isolator EQ (חיתוך עמוק)", fontSize = 13.sp)
                    Switch(checked = deckA.isolatorEqMode, onCheckedChange = {
                        controller.deckA.toggleIsolatorEq()
                        controller.deckB.toggleIsolatorEq()
                    })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Master Soft Limiter (Anti-Clip)" else "לימיטר מאסטר (מונע עיוותים)", fontSize = 13.sp)
                    Switch(checked = mixer.masterLimiterEnabled, onCheckedChange = { controller.toggleMasterLimiter() })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Split-Cue Headphones (L=Cue, R=Master)" else "פיצול אוזניות DJ (שמאל=Cue, ימין=Master)", fontSize = 13.sp)
                    Switch(checked = mixer.splitCueHeadphones, onCheckedChange = { controller.toggleSplitCue() })
                }
                mixer.lastRecordedFileName?.let { lastRec ->
                    Text(
                        text = (if (isEn) "Last mix saved: " else "המיקס האחרון נשמר ב: ") + lastRec,
                        color = DjGreen,
                        fontSize = 11.5.sp
                    )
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
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format("%02d:%02d", mins, secs)
}

private fun queryUriDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment
}
