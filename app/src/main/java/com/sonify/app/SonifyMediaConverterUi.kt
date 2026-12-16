package com.sonify.app

import android.net.Uri
import android.view.WindowManager
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Bitmap
import androidx.annotation.OptIn as Media3OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// =========================================================================
// פלטת סטודיו המרת מדיה (Obsidian + Emerald + Electric Cyan + Violet)
// =========================================================================

private val ConvBg = Color(0xFF070B12)
private val ConvSurface = Color(0xFF101724)
private val ConvCard = Color(0xFF161F30)
private val ConvBorder = Color(0xFF27344D)
private val ConvCyan = Color(0xFF00E5FF)
private val ConvEmerald = Color(0xFF22C55E)
private val ConvViolet = Color(0xFFA855F7)
private val ConvAmber = Color(0xFFFFB020)
private val ConvRed = Color(0xFFFF3B30)
private val ConvPink = Color(0xFFFF2E93)

private enum class ConverterTab(val labelHe: String, val labelEn: String) {
    AUDIO("וידאו ← אודיו", "Video → Audio"),
    CAPCUT_STUDIO("עורך CapCut 🎬", "CapCut Studio 🎬"),
    PRO_CUTTER("חותך פרו ✂", "Pro Cutter ✂"),
    PRO_TOOLS_36("80 כלים ⚡", "80 Tools ⚡"),
    AUDIO_TO_VIDEO("אודיו ← וידאו", "Audio → Video"),
    VIDEO("המרת וידאו", "Video / GIF"),
    STUDIO_TOOLS("מיזוג וכלים", "Merge & Tools"),
    HISTORY("קבצים שהומרו", "History")
}

// =========================================================================
// 1. כפתור כניסה לתפריט ה-+ (CreateHubSheet)
// =========================================================================

@Composable
private fun ConverterStudioEmblemIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val strokeW = (w * 0.085f).coerceAtLeast(2f)
        val pad = strokeW * 1.4f
        val arcSize = Size(w - pad * 2f, h - pad * 2f)
        val arcTl = Offset(pad, pad)

        // Top-right neon emerald conversion arc
        drawArc(
            color = ConvEmerald,
            startAngle = -142f,
            sweepAngle = 128f,
            useCenter = false,
            topLeft = arcTl,
            size = arcSize,
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )
        // Bottom-left electric cyan conversion arc
        drawArc(
            color = ConvCyan,
            startAngle = 38f,
            sweepAngle = 128f,
            useCenter = false,
            topLeft = arcTl,
            size = arcSize,
            style = Stroke(width = strokeW, cap = StrokeCap.Round)
        )

        // Arrowhead 1 (top-right end of emerald arc)
        val a1x = w * 0.86f
        val a1y = h * 0.42f
        val arrow1 = Path().apply {
            moveTo(a1x, a1y)
            lineTo(a1x - w * 0.14f, a1y - h * 0.13f)
            lineTo(a1x + w * 0.05f, a1y - h * 0.15f)
            close()
        }
        drawPath(arrow1, color = ConvEmerald)

        // Arrowhead 2 (bottom-left end of cyan arc)
        val a2x = w * 0.14f
        val a2y = h * 0.58f
        val arrow2 = Path().apply {
            moveTo(a2x, a2y)
            lineTo(a2x + w * 0.14f, a2y + h * 0.13f)
            lineTo(a2x - w * 0.05f, a2y + h * 0.15f)
            close()
        }
        drawPath(arrow2, color = ConvCyan)

        // Center Media Core: 3 crisp equalizer/audio bars (left) + video play triangle (right)
        val barW = (w * 0.072f).coerceAtLeast(1.8f)
        drawLine(Color.White, Offset(w * 0.34f, h * 0.42f), Offset(w * 0.34f, h * 0.58f), barW, StrokeCap.Round)
        drawLine(ConvCyan, Offset(w * 0.44f, h * 0.34f), Offset(w * 0.44f, h * 0.66f), barW, StrokeCap.Round)
        val playTri = Path().apply {
            moveTo(w * 0.56f, h * 0.36f)
            lineTo(w * 0.72f, h * 0.50f)
            lineTo(w * 0.56f, h * 0.64f)
            close()
        }
        drawPath(playTri, color = Color.White)
    }
}

@Composable
fun SonifyCreateHubConverterButton(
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
                    Brush.horizontalGradient(listOf(Color(0xFF092A26), Color(0xFF0F213B), Color(0xFF24143B))),
                    shape = RoundedCornerShape(18.dp)
                )
                .border(
                    width = 1.dp,
                    brush = Brush.horizontalGradient(listOf(ConvEmerald.copy(alpha = 0.78f), ConvCyan.copy(alpha = 0.75f), ConvViolet.copy(alpha = 0.75f))),
                    shape = RoundedCornerShape(18.dp)
                )
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Brush.sweepGradient(listOf(ConvEmerald, ConvCyan, ConvViolet, ConvEmerald))),
                    contentAlignment = Alignment.Center
                ) {
                    Box(modifier = Modifier.size(40.dp).clip(CircleShape).background(ConvSurface), contentAlignment = Alignment.Center) {
                        ConverterStudioEmblemIcon(modifier = Modifier.size(26.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isEn) "Pro Media Converter" else "ממיר וידאו ואודיו מקצועי",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(color = ConvEmerald.copy(alpha = 0.22f), shape = RoundedCornerShape(6.dp)) {
                            Text(
                                text = "PRO",
                                color = ConvEmerald,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                    Text(
                        text = if (isEn) "CapCut Studio 🎬 • Video → Audio • Pro Cutter ✂ • 80 Studio Tools"
                        else "עורך CapCut 🎬 • המרת וידאו לאודיו • חותך פרו ✂ • 80 כלי אולפן",
                        color = Color(0xFFB4C4D8),
                        fontSize = 11.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.75f)
                )
            }
        }
    }
}

// =========================================================================
// 2. מסך ממיר המדיה המלא (Full-Screen Studio Overlay)
// =========================================================================

@Composable
fun SonifyMediaConverterOverlay(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val isEn = state.strings.isEn
    val controller = remember { SonifyMediaConverterController(context) }
    val ui by controller.state.collectAsState()
    val initTabIdx by SonifyMediaConverterBridge.initialTabIndex.collectAsState()

    var activeTab by remember(initTabIdx) {
        mutableStateOf(ConverterTab.entries.getOrElse(initTabIdx) { ConverterTab.AUDIO })
    }
    var showEngineDiagDialog by remember { mutableStateOf(false) }

    // Per-tab persistent settings state
    var audioSettings by remember { mutableStateOf(AudioConvertSettings()) }
    var a2vSettings by remember { mutableStateOf(AudioToVideoSettings()) }
    var videoSettings by remember { mutableStateOf(VideoConvertSettings()) }

    // File Pickers
    val multiMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) controller.addInputUris(uris, replaceExisting = false)
    }

    val audioCoverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) audioSettings = audioSettings.copy(customCoverUri = uri)
    }

    val a2vImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) a2vSettings = a2vSettings.copy(customImageUri = uri)
    }

    val secondaryAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) controller.setSecondaryAudioUri(uri)
    }

    val outputFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) controller.setCustomOutputFolder(treeUri)
    }

    DisposableEffect(Unit) {
        val win = activity?.window
        win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            controller.release()
        }
    }

    LaunchedEffect(ui.bannerMessage) {
        val msg = ui.bannerMessage ?: return@LaunchedEffect
        vm.notifyStatus(msg)
        controller.clearBanner()
    }

    LaunchedEffect(ui.inputQueue.firstOrNull()?.uri) {
        controller.loadTimelinePreview(ui.inputQueue.firstOrNull())
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ConvBg, ConvSurface, ConvBg)))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // --- שורה עליונה ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0B111C))
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = if (isEn) "Media Converter" else "סטודיו המרת מדיה",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Surface(
                            onClick = { showEngineDiagDialog = true },
                            color = if (ui.ffmpegAvailable) ConvEmerald.copy(alpha = 0.22f) else ConvCyan.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, if (ui.ffmpegAvailable) ConvEmerald.copy(alpha = 0.6f) else ConvCyan.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = if (ui.ffmpegAvailable) "FFmpeg • ${ui.availableEncoderCount}" else "NATIVE HD",
                                color = if (ui.ffmpegAvailable) ConvEmerald else ConvCyan,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Black,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = if (ui.customOutputFolderName.isNotBlank())
                            (if (isEn) "Folder: ${ui.customOutputFolderName}" else "יעד שמירה: ${ui.customOutputFolderName}")
                        else (if (isEn) "Saves to Music / Movies / Pictures → Sonify_Converted" else "נשמר אוטומטית בגלריה ובתיקיית Sonify_Converted"),
                        color = Color(0xFF8FA2BC),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Output Folder (SAF) Picker
                Surface(
                    onClick = { outputFolderPicker.launch(null) },
                    shape = RoundedCornerShape(9.dp),
                    color = if (ui.customOutputFolderUri != null) ConvEmerald.copy(alpha = 0.22f) else ConvCard,
                    border = BorderStroke(1.dp, if (ui.customOutputFolderUri != null) ConvEmerald else ConvBorder)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Rounded.FolderOpen, null, tint = if (ui.customOutputFolderUri != null) ConvEmerald else ConvCyan, modifier = Modifier.size(15.dp))
                        Text(if (isEn) "Folder" else "תיקייה", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // --- לשוניות מצבי ההמרה ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0C121E))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ConverterTab.entries.forEach { tab ->
                    val sel = activeTab == tab
                    val col = when (tab) {
                        ConverterTab.AUDIO -> ConvEmerald
                        ConverterTab.CAPCUT_STUDIO -> ConvCyan
                        ConverterTab.PRO_CUTTER -> ConvPink
                        ConverterTab.PRO_TOOLS_36 -> ConvViolet
                        ConverterTab.AUDIO_TO_VIDEO -> Color(0xFFC084FC)
                        ConverterTab.VIDEO -> ConvCyan
                        ConverterTab.STUDIO_TOOLS -> ConvAmber
                        ConverterTab.HISTORY -> Color(0xFF38BDF8)
                    }
                    val suffix = if (tab == ConverterTab.HISTORY && ui.history.isNotEmpty()) " (${ui.history.size})" else ""
                    Surface(
                        onClick = { activeTab = tab },
                        shape = RoundedCornerShape(10.dp),
                        color = if (sel) col.copy(alpha = 0.24f) else ConvCard,
                        border = BorderStroke(1.2.dp, if (sel) col else ConvBorder)
                    ) {
                        Text(
                            text = (if (isEn) tab.labelEn else tab.labelHe) + suffix,
                            color = if (sel) Color.White else Color(0xFFAAB8CC),
                            fontSize = 11.5.sp,
                            fontWeight = if (sel) FontWeight.ExtraBold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (!ui.ffmpegAvailable) {
                Surface(
                    onClick = { showEngineDiagDialog = true },
                    color = ConvAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, ConvAmber.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.Info, null, tint = ConvAmber, modifier = Modifier.size(16.dp))
                        Text(
                            text = if (isEn) "Native HD active (WAV/M4A/MP4). Tap here to inspect/retry FFmpeg for MP3/FLAC/MKV."
                            else "מצב Native HD פעיל (WAV/M4A/MP4). לחץ כאן לאבחון ואתחול FFmpeg עבור MP3/FLAC/MKV.",
                            color = Color.White, fontSize = 10.5.sp, modifier = Modifier.weight(1f), maxLines = 2
                        )
                        Icon(Icons.Rounded.Refresh, null, tint = ConvAmber, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // --- תוכן הלשונית ---
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeTab) {
                    ConverterTab.AUDIO -> {
                        AudioConversionTabContent(
                            ui = ui,
                            settings = audioSettings,
                            onSettingsChange = { audioSettings = it },
                            onPickFiles = { multiMediaPicker.launch(arrayOf("audio/*", "video/*")) },
                            onPickCover = { audioCoverPicker.launch(arrayOf("image/*")) },
                            onRemoveInput = { controller.removeInput(it) },
                            onMoveUp = { controller.moveInputUp(it) },
                            onClearInputs = { controller.clearInputs() },
                            onStartConvert = { controller.startAudioBatchConversion(audioSettings) },
                            onOpenProCutter = { activeTab = ConverterTab.PRO_CUTTER },
                            isEn = isEn
                        )
                    }
                    ConverterTab.CAPCUT_STUDIO -> {
                        CapCutStudioEditorTabContent(
                            ui = ui,
                            controller = controller,
                            onPickMedia = { multiMediaPicker.launch(arrayOf("video/*")) },
                            isEn = isEn
                        )
                    }
                    ConverterTab.PRO_CUTTER -> {
                        ProMediaCutterTabContent(
                            ui = ui,
                            controller = controller,
                            onPickMedia = { multiMediaPicker.launch(arrayOf("video/*", "audio/*")) },
                            isEn = isEn
                        )
                    }
                    ConverterTab.PRO_TOOLS_36 -> {
                        ProToolsHubTabContent(
                            ui = ui,
                            controller = controller,
                            onPickMedia = { multiMediaPicker.launch(arrayOf("video/*", "audio/*", "image/*")) },
                            isEn = isEn,
                            onOpenCapCutStudio = { activeTab = ConverterTab.CAPCUT_STUDIO }
                        )
                    }
                    ConverterTab.AUDIO_TO_VIDEO -> {
                        AudioToVideoTabContent(
                            ui = ui,
                            settings = a2vSettings,
                            onSettingsChange = { a2vSettings = it },
                            onPickAudioFiles = { multiMediaPicker.launch(arrayOf("audio/*")) },
                            onPickBgImage = { a2vImagePicker.launch(arrayOf("image/*")) },
                            onRemoveInput = { controller.removeInput(it) },
                            onMoveUp = { controller.moveInputUp(it) },
                            onClearInputs = { controller.clearInputs() },
                            onStartCreate = { controller.startAudioToVideoConversion(a2vSettings) },
                            onOpenProCutter = { activeTab = ConverterTab.PRO_CUTTER },
                            isEn = isEn
                        )
                    }
                    ConverterTab.VIDEO -> {
                        VideoConversionTabContent(
                            ui = ui,
                            settings = videoSettings,
                            onSettingsChange = { videoSettings = it },
                            onPickVideoFiles = { multiMediaPicker.launch(arrayOf("video/*")) },
                            onRemoveInput = { controller.removeInput(it) },
                            onMoveUp = { controller.moveInputUp(it) },
                            onClearInputs = { controller.clearInputs() },
                            onStartConvert = { controller.startVideoBatchConversion(videoSettings) },
                            onOpenProCutter = { activeTab = ConverterTab.PRO_CUTTER },
                            isEn = isEn
                        )
                    }
                    ConverterTab.STUDIO_TOOLS -> {
                        StudioUtilitiesTabContent(
                            ui = ui,
                            controller = controller,
                            onPickPrimaryFiles = { multiMediaPicker.launch(arrayOf("audio/*", "video/*")) },
                            onPickSecondaryAudio = { secondaryAudioPicker.launch(arrayOf("audio/*")) },
                            onRemoveInput = { controller.removeInput(it) },
                            onMoveUp = { controller.moveInputUp(it) },
                            onClearInputs = { controller.clearInputs() },
                            isEn = isEn
                        )
                    }
                    ConverterTab.HISTORY -> {
                        ConverterHistoryTabContent(
                            history = ui.history,
                            onOpen = { controller.openOutputFile(it) },
                            onShare = { controller.shareOutputFile(it) },
                            onDelete = { controller.removeHistoryRecord(it) },
                            isEn = isEn
                        )
                    }
                }
            }

            // --- שורת שגיאה או פס התקדמות חי בתחתית ---
            ui.lastError?.let { err ->
                Surface(
                    color = ConvRed.copy(alpha = 0.20f),
                    border = BorderStroke(1.dp, ConvRed),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.ErrorOutline, null, tint = ConvRed, modifier = Modifier.size(18.dp))
                        Text(err, color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { controller.clearError() }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }

            if (ui.isRunning) {
                Surface(
                    color = Color(0xFF0C1524),
                    border = BorderStroke(1.2.dp, ConvCyan),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${if (isEn) "Converting" else "ממיר"} (${ui.currentFileIndex}/${ui.totalFiles}): ${ui.currentFileName}",
                                    color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                val meta = buildString {
                                    append("${(ui.progressFraction * 100).toInt()}%")
                                    if (ui.speedLabel.isNotBlank()) append(" • ${ui.speedLabel}")
                                    if (ui.etaLabel.isNotBlank()) append(" • ETA ${ui.etaLabel}")
                                }
                                Text(meta, color = ConvCyan, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = { controller.cancelActiveConversion() },
                                colors = ButtonDefaults.buttonColors(containerColor = ConvRed, contentColor = Color.White),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(if (isEn) "Cancel" else "בטל", fontSize = 11.sp, fontWeight = FontWeight.Black)
                            }
                        }
                        LinearProgressIndicator(
                            progress = { ui.progressFraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
                            color = ConvEmerald,
                            trackColor = ConvBorder
                        )
                    }
                }
            }
        }

        if (showEngineDiagDialog) {
            AlertDialog(
                onDismissRequest = { showEngineDiagDialog = false },
                containerColor = ConvSurface,
                titleContentColor = Color.White,
                textContentColor = Color(0xFFCBD5E1),
                title = {
                    Text(
                        text = if (isEn) "Media Engine Status" else "סטטוס מנוע ההמרה",
                        fontWeight = FontWeight.Bold, fontSize = 16.sp
                    )
                },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = ui.ffmpegStatusText,
                            color = if (ui.ffmpegAvailable) ConvEmerald else ConvCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp
                        )
                        Text(
                            text = if (ui.ffmpegAvailable) {
                                if (isEn) "Full FFmpeg studio engine active — all 22 audio/video formats, animated waveforms, GIF & DSP presets enabled."
                                else "מנוע FFmpeg המלא פעיל — כל 22 הפורמטים, גל קול חי, GIF, דחיסה ומיזוג זמינים."
                            } else {
                                if (isEn) "Hardware Native Android Engine active (Video↔Audio WAV/M4A, Audio→Video MP4, Trim/Rotate/Mute, Mux & HD Snapshots). Tap Retry below to re-scan FFmpeg."
                                else "מנוע החומרה המובנה של אנדרואיד פעיל (וידאו⇄אודיו WAV/M4A, אודיו←וידאו MP4, חיתוך/סיבוב/השתקה, החלפת פסקול ותמונות HD). ניתן לנסות לאתחל את FFmpeg מחדש למטה."
                            },
                            fontSize = 11.5.sp
                        )
                        val logTxt = ConverterFfmpegRuntime.detailedLog
                        if (logTxt.isNotBlank()) {
                            HorizontalDivider(color = ConvBorder)
                            Text(logTxt, color = Color(0xFF8FA2BC), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { controller.retryEngineProbe() }) {
                        Text(if (isEn) "Retry FFmpeg" else "אתחל FFmpeg מחדש", color = ConvEmerald, fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEngineDiagDialog = false }) {
                        Text(if (isEn) "Close" else "סגור", color = Color(0xFF94A3B8))
                    }
                }
            )
        }
    }
}

// =========================================================================
// 3. כרטיס תור הקבצים (תמיכה בקובץ יחיד או אצווה Batch של עשרות קבצים!)
// =========================================================================

@Composable
private fun ConverterInputQueueCard(
    queue: List<ConverterInputFile>,
    accent: Color,
    pickButtonLabel: String,
    isEn: Boolean,
    onPickFiles: () -> Unit,
    onRemove: (String) -> Unit,
    onMoveUp: (Int) -> Unit,
    onClearAll: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ConvCard)
            .border(1.dp, accent.copy(alpha = 0.40f), RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (isEn) "Selected Files (${queue.size})" else "קבצים בתור ההמרה (${queue.size})",
                color = accent, fontSize = 12.sp, fontWeight = FontWeight.Black
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (queue.isNotEmpty()) {
                    ConvMiniChip(if (isEn) "Clear" else "נקה", false, ConvRed, onClearAll)
                }
                Button(
                    onClick = onPickFiles,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(pickButtonLabel, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                }
            }
        }

        if (queue.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0E1522))
                    .border(1.dp, ConvBorder, RoundedCornerShape(10.dp))
                    .clickable(onClick = onPickFiles)
                    .padding(vertical = 18.dp, horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.FileUpload, null, tint = accent, modifier = Modifier.size(28.dp))
                    Text(
                        text = if (isEn) "Tap to select 1 or multiple files from your device" else "לחץ לבחירת קובץ אחד או עשרות קבצים מהמכשיר (המרה בקבוצות)",
                        color = Color(0xFFB8C6DA), fontSize = 11.5.sp, textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            queue.forEachIndexed { idx, item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color(0xFF0E1522))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = if (item.isVideo) Icons.Rounded.Movie else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = if (item.isVideo) ConvCyan else ConvEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("⁦${item.displayName}⁩", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val info = buildString {
                            if (item.durationMs > 0L) append(formatConvDuration(item.durationMs))
                            if (item.isVideo && item.width > 0) append(" • ${item.width}x${item.height}")
                            if (item.sizeBytes > 0L) append(" • ${formatConvSize(item.sizeBytes)}")
                        }
                        if (info.isNotBlank()) Text("⁦$info⁩", color = Color(0xFF8FA2BC), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
                        if (item.hasEmbeddedCover || item.detectedArtist.isNotBlank()) {
                            val badge = buildString {
                                if (item.hasEmbeddedCover) append(if (isEn) "Cover Art ✓" else "תמונת שיר ✓")
                                if (item.hasEmbeddedCover && item.detectedArtist.isNotBlank()) append(" • ")
                                if (item.detectedArtist.isNotBlank()) append(item.detectedArtist.take(24))
                            }
                            Text(badge, color = ConvEmerald, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (queue.size > 1 && idx > 0) {
                        IconButton(onClick = { onMoveUp(idx) }, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.ArrowUpward, null, tint = Color(0xFF94A3B8), modifier = Modifier.size(14.dp))
                        }
                    }
                    IconButton(onClick = { onRemove(item.id) }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Close, null, tint = ConvRed, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

// =========================================================================
// 4. לשונית 1: וידאו ← אודיו והמרת אודיו לכל 12 הפורמטים + DSP + תגיות
// =========================================================================

@Composable
private fun AudioConversionTabContent(
    ui: ConverterUiState,
    settings: AudioConvertSettings,
    onSettingsChange: (AudioConvertSettings) -> Unit,
    onPickFiles: () -> Unit,
    onPickCover: () -> Unit,
    onRemoveInput: (String) -> Unit,
    onMoveUp: (Int) -> Unit,
    onClearInputs: () -> Unit,
    onStartConvert: () -> Unit,
    onOpenProCutter: () -> Unit,
    isEn: Boolean
) {
    var showAdvancedDsp by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ConverterInputQueueCard(
            queue = ui.inputQueue,
            accent = ConvEmerald,
            pickButtonLabel = if (isEn) "Pick Video/Audio" else "בחר וידאו/אודיו",
            isEn = isEn,
            onPickFiles = onPickFiles,
            onRemove = onRemoveInput,
            onMoveUp = onMoveUp,
            onClearAll = onClearInputs
        )

        // 12 Audio Output Formats Grid
        ConvSectionCard(title = if (isEn) "Output Audio Format (12 Studio Formats)" else "פורמט אודיו לייצוא (12 פורמטים)", accent = ConvEmerald) {
            ConverterAudioFormat.entries.chunked(4).forEach { rowFmts ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    rowFmts.forEach { fmt ->
                        val sel = settings.format == fmt
                        Surface(
                            onClick = { onSettingsChange(settings.copy(format = fmt)) },
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(9.dp),
                            color = if (sel) ConvEmerald.copy(alpha = 0.28f) else Color(0xFF0E1522),
                            border = BorderStroke(1.2.dp, if (sel) ConvEmerald else ConvBorder)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(horizontal = 3.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                val nativeAudioOk = fmt in setOf(ConverterAudioFormat.WAV, ConverterAudioFormat.M4A, ConverterAudioFormat.M4R, ConverterAudioFormat.AAC)
                                Text(fmt.label, color = if (sel) Color.White else Color(0xFFCBD5E1), fontSize = 11.5.sp, fontWeight = FontWeight.Black, maxLines = 1)
                                when {
                                    !ui.ffmpegAvailable && !nativeAudioOk -> Text("FFmpeg", color = ConvAmber.copy(alpha = 0.85f), fontSize = 7.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    fmt.isLossless -> Text("LOSSLESS", color = ConvAmber, fontSize = 7.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
            Text(
                text = if (isEn) settings.format.descEn else settings.format.descHe,
                color = ConvEmerald, fontSize = 11.sp, fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ConvMiniChip(
                    label = if (isEn) "Keep Cover Art ✓" else "שמור תמונת שיר ✓",
                    active = settings.preserveOriginalCover,
                    color = ConvEmerald
                ) { onSettingsChange(settings.copy(preserveOriginalCover = !settings.preserveOriginalCover)) }
                ConvMiniChip(
                    label = if (isEn) "Keep Song Tags ✓" else "שמור פרטי שיר ותגיות ✓",
                    active = settings.preserveOriginalMetadata,
                    color = ConvCyan
                ) { onSettingsChange(settings.copy(preserveOriginalMetadata = !settings.preserveOriginalMetadata)) }
            }
        }

        // Quality: Bitrate + Sample Rate + Channels
        ConvSectionCard(title = if (isEn) "Audio Quality & Channels" else "איכות שמע, דגימה וערוצים", accent = ConvCyan) {
            if (!settings.format.isLossless && settings.format != ConverterAudioFormat.AMR) {
                Text(if (isEn) "Bitrate:" else "קצב סיביות (Bitrate):", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(64, 96, 128, 192, 256, 320).forEach { br ->
                        ConvMiniChip("${br}k", settings.bitrateKbps == br, ConvCyan) { onSettingsChange(settings.copy(bitrateKbps = br)) }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Sample Rate:" else "תדר דגימה:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0 to (if (isEn) "Auto" else "מקורי"), 44100 to "44.1k", 48000 to "48k", 96000 to "96k").forEach { (sr, lbl) ->
                        ConvMiniChip(lbl, settings.sampleRateHz == sr, ConvCyan) { onSettingsChange(settings.copy(sampleRateHz = sr)) }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Channels:" else "ערוצים:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0 to (if (isEn) "Auto" else "מקורי"), 2 to "Stereo", 1 to "Mono").forEach { (ch, lbl) ->
                        ConvMiniChip(lbl, settings.channels == ch, ConvCyan) { onSettingsChange(settings.copy(channels = ch)) }
                    }
                }
            }
        }

        // 8 Pro Audio DSP Presets
        ConvSectionCard(title = if (isEn) "Studio Effects & Presets" else "אפקטים ופרופילים מוכנים", accent = ConvViolet) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ConverterAudioPreset.entries.forEach { p ->
                    ConvMiniChip(if (isEn) p.labelEn else p.labelHe, settings.preset == p, ConvViolet) {
                        onSettingsChange(settings.copy(preset = p))
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ConvMiniChip(if (isEn) "Normalize" else "איזון עוצמה", settings.normalizeLoudness, ConvEmerald) { onSettingsChange(settings.copy(normalizeLoudness = !settings.normalizeLoudness)) }
                    ConvMiniChip(if (isEn) "De-Noise" else "ניקוי רעשים", settings.noiseReduction, ConvCyan) { onSettingsChange(settings.copy(noiseReduction = !settings.noiseReduction)) }
                }
                ConvMiniChip(if (showAdvancedDsp) (if (isEn) "Hide Pro ▲" else "הסתר מתקדם ▲") else (if (isEn) "Pro DSP & Trim ▼" else "עריכה, חיתוך ותגיות ▼"), showAdvancedDsp, ConvAmber) {
                    showAdvancedDsp = !showAdvancedDsp
                }
            }

            if (showAdvancedDsp) {
                HorizontalDivider(color = ConvBorder)
                Text("${if (isEn) "Volume Gain" else "הגברת עוצמה"}: ${String.format("%+.1f dB", settings.volumeGainDb)}", color = Color.White, fontSize = 11.sp)
                Slider(value = settings.volumeGainDb, onValueChange = { onSettingsChange(settings.copy(volumeGainDb = it)) }, valueRange = -12f..18f, colors = SliderDefaults.colors(thumbColor = ConvEmerald, activeTrackColor = ConvEmerald), modifier = Modifier.height(26.dp))

                Text("${if (isEn) "Bass Boost" else "חיזוק בס"}: +${settings.bassBoostDb.roundToInt()} dB", color = Color.White, fontSize = 11.sp)
                Slider(value = settings.bassBoostDb, onValueChange = { onSettingsChange(settings.copy(bassBoostDb = it)) }, valueRange = 0f..12f, colors = SliderDefaults.colors(thumbColor = ConvPink, activeTrackColor = ConvPink), modifier = Modifier.height(26.dp))

                Text("${if (isEn) "Speed / Tempo" else "מהירות ניגון"}: ${String.format("%.2fx", settings.speedFactor)}", color = Color.White, fontSize = 11.sp)
                Slider(value = settings.speedFactor, onValueChange = { onSettingsChange(settings.copy(speedFactor = (it * 20).roundToInt() / 20f)) }, valueRange = 0.5f..2.0f, colors = SliderDefaults.colors(thumbColor = ConvCyan, activeTrackColor = ConvCyan), modifier = Modifier.height(26.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Fade In: ${settings.fadeInSec.roundToInt()}s", color = Color(0xFF94A3B8), fontSize = 10.sp)
                        Slider(value = settings.fadeInSec, onValueChange = { onSettingsChange(settings.copy(fadeInSec = it)) }, valueRange = 0f..10f, modifier = Modifier.height(24.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Fade Out: ${settings.fadeOutSec.roundToInt()}s", color = Color(0xFF94A3B8), fontSize = 10.sp)
                        Slider(value = settings.fadeOutSec, onValueChange = { onSettingsChange(settings.copy(fadeOutSec = it)) }, valueRange = 0f..10f, modifier = Modifier.height(24.dp))
                    }
                }

                // Visual Mini-Timeline Trim Controls
                TrimSecondsRow(
                    enabled = settings.trimEnabled,
                    startSec = settings.trimStartSec,
                    endSec = settings.trimEndSec,
                    isEn = isEn,
                    mediaItem = ui.inputQueue.firstOrNull(),
                    timelinePreview = ui.timelinePreview,
                    onOpenProCutter = onOpenProCutter,
                    onToggle = { onSettingsChange(settings.copy(trimEnabled = it)) },
                    onStartChange = { onSettingsChange(settings.copy(trimStartSec = it)) },
                    onEndChange = { onSettingsChange(settings.copy(trimEndSec = it)) }
                )

                // ID3 Tags + Cover Art
                HorizontalDivider(color = ConvBorder)
                Text(if (isEn) "Metadata Tags & Cover Art:" else "תגיות ID3 ותמונת אלבום:", color = ConvAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = settings.metaTitle, onValueChange = { onSettingsChange(settings.copy(metaTitle = it)) }, label = { Text(if (isEn) "Title" else "שם שיר", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = settings.metaArtist, onValueChange = { onSettingsChange(settings.copy(metaArtist = it)) }, label = { Text(if (isEn) "Artist" else "אמן", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                }
                if (settings.format.supportsCoverArt) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onPickCover, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                            Icon(Icons.Rounded.Image, null, tint = ConvAmber, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (settings.customCoverUri != null) (if (isEn) "Cover Selected ✓" else "נבחרה עטיפה ✓") else (if (isEn) "Attach Cover Image" else "צרף תמונת עטיפה"), fontSize = 11.sp)
                        }
                        if (settings.customCoverUri != null) {
                            ConvMiniChip("✕", false, ConvRed) { onSettingsChange(settings.copy(customCoverUri = null)) }
                        }
                    }
                }
            }
        }

        // Convert Button
        Button(
            onClick = onStartConvert,
            enabled = !ui.isRunning && ui.inputQueue.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ConvEmerald, contentColor = Color.Black)
        ) {
            Icon(Icons.Rounded.Audiotrack, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            val cnt = if (ui.inputQueue.size > 1) " (${ui.inputQueue.size})" else ""
            Text(
                text = if (isEn) "Convert to ${settings.format.label}$cnt" else "המר עכשיו ל-${settings.format.label}$cnt",
                fontSize = 14.sp, fontWeight = FontWeight.Black
            )
        }
        Spacer(Modifier.height(14.dp))
    }
}

// =========================================================================
// 5. לשונית 2: אודיו ← וידאו (Audio to Video עם גל קול חי, ספקטרום, תמונה וכרטיס RTL!)
// =========================================================================

@Composable
private fun AudioToVideoTabContent(
    ui: ConverterUiState,
    settings: AudioToVideoSettings,
    onSettingsChange: (AudioToVideoSettings) -> Unit,
    onPickAudioFiles: () -> Unit,
    onPickBgImage: () -> Unit,
    onRemoveInput: (String) -> Unit,
    onMoveUp: (Int) -> Unit,
    onClearInputs: () -> Unit,
    onStartCreate: () -> Unit,
    onOpenProCutter: () -> Unit,
    isEn: Boolean
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ConverterInputQueueCard(
            queue = ui.inputQueue,
            accent = ConvViolet,
            pickButtonLabel = if (isEn) "Pick Audio" else "בחר קובץ אודיו",
            isEn = isEn,
            onPickFiles = onPickAudioFiles,
            onRemove = onRemoveInput,
            onMoveUp = onMoveUp,
            onClearAll = onClearInputs
        )

        // Live Visual Preview Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(118.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Brush.linearGradient(listOf(Color(settings.bgTheme.topColor), Color(settings.bgTheme.bottomColor))))
                .border(1.4.dp, Color(settings.bgTheme.accentColor), RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween, horizontalAlignment = Alignment.CenterHorizontally) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Surface(color = Color.Black.copy(alpha = 0.45f), shape = RoundedCornerShape(6.dp)) {
                        Text("${settings.format.label} • ${if (isEn) settings.aspectRatio.labelEn else settings.aspectRatio.labelHe}", color = Color(settings.bgTheme.accentColor), fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    Surface(color = Color.Black.copy(alpha = 0.45f), shape = RoundedCornerShape(6.dp)) {
                        Text(if (isEn) settings.visualMode.labelEn else settings.visualMode.labelHe, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (settings.showTitleCard) {
                        Text(
                            text = settings.overlayTitle.ifBlank { ui.inputQueue.firstOrNull()?.displayName?.substringBeforeLast(".") ?: (if (isEn) "Your Track Title" else "כותרת השיר שלך") },
                            color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (settings.overlayArtist.isNotBlank()) {
                            Text(settings.overlayArtist, color = Color(settings.bgTheme.accentColor), fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
                if (settings.visualMode != AudioToVideoVisualMode.STATIC_CARD) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.height(22.dp)) {
                        listOf(0.35f, 0.75f, 0.55f, 0.95f, 0.65f, 0.85f, 0.45f, 1f, 0.70f, 0.50f, 0.88f, 0.40f, 0.78f, 0.60f).forEach { h ->
                            Box(Modifier.width(6.dp).fillMaxHeight(h).clip(RoundedCornerShape(3.dp)).background(Color(settings.bgTheme.accentColor)))
                        }
                    }
                } else {
                    Text(if (settings.customImageUri != null) (if (isEn) "Custom Photo Background ✓" else "רקע תמונה מותאמת מהגלריה ✓") else (if (isEn) "Auto Album Cover / Studio Art" else "עטיפת אלבום אוטומטית / עיצוב אולפן"), color = Color(0xFFB4C4D8), fontSize = 10.sp)
                }
            }
        }

        // Visual Style & Format Settings
        ConvSectionCard(title = if (isEn) "Video Visual Style & Ratio" else "עיצוב הווידאו, ויזואלייזר ויחס מסך", accent = ConvViolet) {
            Text(if (isEn) "Visual Mode:" else "סגנון ויזואלי:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                AudioToVideoVisualMode.entries.forEach { vmMode ->
                    ConvMiniChip(if (isEn) vmMode.labelEn else vmMode.labelHe, settings.visualMode == vmMode, ConvViolet) {
                        onSettingsChange(settings.copy(visualMode = vmMode))
                    }
                }
            }

            Text(if (isEn) "Aspect Ratio:" else "יחס מסך (יוטיוב / טיקטוק / רילס):", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_1_1, ConverterAspectRatio.RATIO_4_5).forEach { ar ->
                    ConvMiniChip(if (isEn) ar.labelEn else ar.labelHe, settings.aspectRatio == ar, ConvCyan) {
                        onSettingsChange(settings.copy(aspectRatio = ar))
                    }
                }
            }

            Text(if (isEn) "Background Theme:" else "ערכת צבעי רקע וגל קול:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AudioToVideoBgTheme.entries.forEach { th ->
                    val sel = settings.bgTheme == th
                    Surface(
                        onClick = { onSettingsChange(settings.copy(bgTheme = th)) },
                        shape = RoundedCornerShape(8.dp),
                        color = Color(th.topColor),
                        border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) Color.White else Color(th.accentColor))
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(9.dp).clip(CircleShape).background(Color(th.accentColor)))
                            Text(th.labelHe, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Custom Photo Background + Title/Artist Text Overlay
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onPickBgImage, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 6.dp)) {
                    Icon(Icons.Rounded.Image, null, tint = ConvViolet, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        if (settings.customImageUri != null) (if (isEn) "Photo Selected ✓" else "תמונת רקע נבחרה ✓")
                        else (if (isEn) "Pick Photo from Gallery" else "בחר תמונת רקע מהגלריה"),
                        fontSize = 11.sp
                    )
                }
                if (settings.customImageUri != null) {
                    ConvMiniChip("✕", false, ConvRed) { onSettingsChange(settings.copy(customImageUri = null)) }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Show Title & Artist on Video" else "הצג שם שיר ואמן על הווידאו", color = Color.White, fontSize = 11.5.sp)
                Switch(checked = settings.showTitleCard, onCheckedChange = { onSettingsChange(settings.copy(showTitleCard = it)) })
            }
            if (settings.showTitleCard) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(value = settings.overlayTitle, onValueChange = { onSettingsChange(settings.copy(overlayTitle = it)) }, label = { Text(if (isEn) "Video Title" else "כותרת (אופציונלי)", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = settings.overlayArtist, onValueChange = { onSettingsChange(settings.copy(overlayArtist = it)) }, label = { Text(if (isEn) "Subtitle / Artist" else "אמן / כתובית", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Video Format:" else "פורמט וידאו:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(ConverterVideoFormat.MP4, ConverterVideoFormat.MKV, ConverterVideoFormat.MOV, ConverterVideoFormat.WEBM).forEach { f ->
                        ConvMiniChip(f.label, settings.format == f, ConvCyan) { onSettingsChange(settings.copy(format = f)) }
                    }
                }
            }

            TrimSecondsRow(
                enabled = settings.trimEnabled,
                startSec = settings.trimStartSec,
                endSec = settings.trimEndSec,
                isEn = isEn,
                mediaItem = ui.inputQueue.firstOrNull(),
                timelinePreview = ui.timelinePreview,
                onOpenProCutter = onOpenProCutter,
                onToggle = { onSettingsChange(settings.copy(trimEnabled = it)) },
                onStartChange = { onSettingsChange(settings.copy(trimStartSec = it)) },
                onEndChange = { onSettingsChange(settings.copy(trimEndSec = it)) }
            )
        }

        Button(
            onClick = onStartCreate,
            enabled = !ui.isRunning && ui.inputQueue.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ConvViolet, contentColor = Color.White)
        ) {
            Icon(Icons.Rounded.VideoLibrary, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (isEn) "Create ${settings.format.label} Video from Audio" else "צור וידאו ${settings.format.label} מהאודיו",
                fontSize = 14.sp, fontWeight = FontWeight.Black
            )
        }
        Spacer(Modifier.height(14.dp))
    }
}

// =========================================================================
// 6. לשונית 3: המרת וידאו לכל 10 הפורמטים + GIF + דחיסה לוואטסאפ/דיסקורד + עריכה
// =========================================================================

@Composable
private fun VideoConversionTabContent(
    ui: ConverterUiState,
    settings: VideoConvertSettings,
    onSettingsChange: (VideoConvertSettings) -> Unit,
    onPickVideoFiles: () -> Unit,
    onRemoveInput: (String) -> Unit,
    onMoveUp: (Int) -> Unit,
    onClearInputs: () -> Unit,
    onStartConvert: () -> Unit,
    onOpenProCutter: () -> Unit,
    isEn: Boolean
) {
    var showVideoEdits by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ConverterInputQueueCard(
            queue = ui.inputQueue,
            accent = ConvCyan,
            pickButtonLabel = if (isEn) "Pick Videos" else "בחר קבצי וידאו",
            isEn = isEn,
            onPickFiles = onPickVideoFiles,
            onRemove = onRemoveInput,
            onMoveUp = onMoveUp,
            onClearAll = onClearInputs
        )

        // 10 Video Formats Grid (incl. GIF!)
        ConvSectionCard(title = if (isEn) "Output Video Format (10 Formats incl. GIF)" else "פורמט וידאו לייצוא (10 פורמטים כולל GIF)", accent = ConvCyan) {
            ConverterVideoFormat.entries.chunked(5).forEach { rowFmts ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    rowFmts.forEach { fmt ->
                        val sel = settings.format == fmt
                        Surface(
                            onClick = { onSettingsChange(settings.copy(format = fmt)) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(9.dp),
                            color = if (sel) ConvCyan.copy(alpha = 0.28f) else Color(0xFF0E1522),
                            border = BorderStroke(1.2.dp, if (sel) ConvCyan else ConvBorder)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                                Text(fmt.label, color = if (sel) Color.White else Color(0xFFCBD5E1), fontSize = 11.sp, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
            }
            Text(if (isEn) settings.format.descEn else settings.format.descHe, color = ConvCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }

        if (settings.format.isGif) {
            ConvSectionCard(title = if (isEn) "High-Quality Animated GIF Settings" else "הגדרות אנימציית GIF איכותית", accent = ConvAmber) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("FPS:", color = Color(0xFF94A3B8), fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(8, 12, 15, 20).forEach { f -> ConvMiniChip("$f fps", settings.gifFps == f, ConvAmber) { onSettingsChange(settings.copy(gifFps = f)) } }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(if (isEn) "Width:" else "רוחב:", color = Color(0xFF94A3B8), fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(320, 480, 640, 720).forEach { w -> ConvMiniChip("${w}px", settings.gifWidth == w, ConvAmber) { onSettingsChange(settings.copy(gifWidth = w)) } }
                    }
                }
                TrimSecondsRow(
                    enabled = settings.trimEnabled,
                    startSec = settings.trimStartSec,
                    endSec = settings.trimEndSec,
                    isEn = isEn,
                    mediaItem = ui.inputQueue.firstOrNull(),
                    timelinePreview = ui.timelinePreview,
                    onOpenProCutter = onOpenProCutter,
                    onToggle = { onSettingsChange(settings.copy(trimEnabled = it)) },
                    onStartChange = { onSettingsChange(settings.copy(trimStartSec = it)) },
                    onEndChange = { onSettingsChange(settings.copy(trimEndSec = it)) }
                )
            }
        } else {
            ConvSectionCard(title = if (isEn) "Compression, Resolution & Speed" else "איכות, דחיסה חכמה ורזולוציה", accent = ConvEmerald) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (isEn) "Instant Remux (Zero Re-encode)" else "המרת קונטיינר מהירה (ללא איבוד איכות)", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        Text(if (isEn) "Switch MKV/MOV → MP4 in 1 second" else "החלפת מעטפת כמו MKV ← MP4 בשנייה אחת", color = Color(0xFF8FA2BC), fontSize = 9.5.sp)
                    }
                    Switch(checked = settings.fastStreamCopy, onCheckedChange = { onSettingsChange(settings.copy(fastStreamCopy = it)) })
                }

                if (!settings.fastStreamCopy) {
                    Text(if (isEn) "Quality / Size Preset:" else "רמת איכות / דחיסה:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        ConverterVideoQuality.entries.forEach { q ->
                            ConvMiniChip(if (isEn) q.labelEn else q.labelHe, settings.quality == q, ConvEmerald) { onSettingsChange(settings.copy(quality = q)) }
                        }
                    }

                    Text(if (isEn) "Resolution:" else "רזולוציה:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        ConverterResolution.entries.forEach { r ->
                            ConvMiniChip(if (isEn) r.labelEn else r.labelHe, settings.resolution == r, ConvCyan) { onSettingsChange(settings.copy(resolution = r)) }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("FPS:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(0 to (if (isEn) "Auto" else "מקורי"), 24 to "24", 30 to "30", 60 to "60").forEach { (fps, lbl) ->
                                ConvMiniChip(lbl, settings.fps == fps, ConvCyan) { onSettingsChange(settings.copy(fps = fps)) }
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    ConvMiniChip(if (isEn) "Mute Audio" else "השתק סאונד", settings.muteAudio, ConvRed) { onSettingsChange(settings.copy(muteAudio = !settings.muteAudio)) }
                    ConvMiniChip(if (showVideoEdits) (if (isEn) "Hide Edits ▲" else "הסתר עריכה ▲") else (if (isEn) "Rotate / Crop / FX / Trim ▼" else "סיבוב, חיתוך, צבעים ומהירות ▼"), showVideoEdits, ConvAmber) {
                        showVideoEdits = !showVideoEdits
                    }
                }

                if (showVideoEdits) {
                    HorizontalDivider(color = ConvBorder)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(if (isEn) "Rotate:" else "סיבוב:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(0, 90, 180, 270).forEach { deg -> ConvMiniChip("${deg}°", settings.rotateDeg == deg, ConvAmber) { onSettingsChange(settings.copy(rotateDeg = deg, fastStreamCopy = false)) } }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        ConvMiniChip(if (isEn) "Flip H" else "מראה אופקית", settings.flipHorizontal, ConvViolet) { onSettingsChange(settings.copy(flipHorizontal = !settings.flipHorizontal, fastStreamCopy = false)) }
                        ConvMiniChip(if (isEn) "Flip V" else "היפוך אנכי", settings.flipVertical, ConvViolet) { onSettingsChange(settings.copy(flipVertical = !settings.flipVertical, fastStreamCopy = false)) }
                        ConvMiniChip(if (isEn) "Reverse" else "רוורס אחורה", settings.reverseVideo, ConvPink) { onSettingsChange(settings.copy(reverseVideo = !settings.reverseVideo, fastStreamCopy = false)) }
                    }
                    Text(if (isEn) "Aspect Crop:" else "חיתוך יחס מסך:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        ConverterAspectRatio.entries.forEach { ar ->
                            ConvMiniChip(if (isEn) ar.labelEn else ar.labelHe, settings.aspectCrop == ar, ConvCyan) { onSettingsChange(settings.copy(aspectCrop = ar, fastStreamCopy = false)) }
                        }
                    }
                    Text(if (isEn) "Color Filter:" else "פילטר צבע:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        ConverterVideoColorFx.entries.forEach { fx ->
                            ConvMiniChip(if (isEn) fx.labelEn else fx.labelHe, settings.colorFx == fx, ConvPink) { onSettingsChange(settings.copy(colorFx = fx, fastStreamCopy = false)) }
                        }
                    }
                    Text("${if (isEn) "Speed" else "מהירות וידאו"}: ${String.format("%.2fx", settings.speedFactor)}", color = Color.White, fontSize = 11.sp)
                    Slider(value = settings.speedFactor, onValueChange = { onSettingsChange(settings.copy(speedFactor = (it * 4).roundToInt() / 4f, fastStreamCopy = false)) }, valueRange = 0.5f..2.0f, modifier = Modifier.height(26.dp))

                    TrimSecondsRow(
                        enabled = settings.trimEnabled,
                        startSec = settings.trimStartSec,
                        endSec = settings.trimEndSec,
                        isEn = isEn,
                        mediaItem = ui.inputQueue.firstOrNull(),
                        timelinePreview = ui.timelinePreview,
                        onOpenProCutter = onOpenProCutter,
                        onToggle = { onSettingsChange(settings.copy(trimEnabled = it)) },
                        onStartChange = { onSettingsChange(settings.copy(trimStartSec = it)) },
                        onEndChange = { onSettingsChange(settings.copy(trimEndSec = it)) }
                    )
                }
            }
        }

        Button(
            onClick = onStartConvert,
            enabled = !ui.isRunning && ui.inputQueue.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = ConvCyan, contentColor = Color.Black)
        ) {
            Icon(Icons.Rounded.Movie, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            val cnt = if (ui.inputQueue.size > 1) " (${ui.inputQueue.size})" else ""
            Text(
                text = if (isEn) "Convert Video to ${settings.format.label}$cnt" else "המר וידאו ל-${settings.format.label}$cnt",
                fontSize = 14.sp, fontWeight = FontWeight.Black
            )
        }
        Spacer(Modifier.height(14.dp))
    }
}

// =========================================================================
// 7. לשונית 4: מיזוג קבצים + החלפת/מיקס פסקול בוידאו + חילוץ תמונה + יוצר רינגטון
// =========================================================================

@Composable
private fun StudioUtilitiesTabContent(
    ui: ConverterUiState,
    controller: SonifyMediaConverterController,
    onPickPrimaryFiles: () -> Unit,
    onPickSecondaryAudio: () -> Unit,
    onRemoveInput: (String) -> Unit,
    onMoveUp: (Int) -> Unit,
    onClearInputs: () -> Unit,
    isEn: Boolean
) {
    var mergeAsVideo by remember { mutableStateOf(false) }
    var mixWithOriginal by remember { mutableStateOf(false) }
    var origVol by remember { mutableFloatStateOf(0.5f) }
    var newVol by remember { mutableFloatStateOf(1.0f) }
    var snapTimeSec by remember { mutableFloatStateOf(2f) }
    var snapAsPng by remember { mutableStateOf(true) }
    var ringStartSec by remember { mutableFloatStateOf(0f) }
    var ringDurSec by remember { mutableFloatStateOf(30f) }
    var ringAsM4r by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ConverterInputQueueCard(
            queue = ui.inputQueue,
            accent = ConvAmber,
            pickButtonLabel = if (isEn) "Add Files" else "בחר קבצים",
            isEn = isEn,
            onPickFiles = onPickPrimaryFiles,
            onRemove = onRemoveInput,
            onMoveUp = onMoveUp,
            onClearAll = onClearInputs
        )

        // Tool 1: Multi-File Merger (Audio or Video)
        ConvSectionCard(title = if (isEn) "1. Merge / Join Multiple Files" else "1. מיזוג ואיחוד מספר קבצים לקובץ אחד", accent = ConvEmerald) {
            Text(if (isEn) "Select 2 or more files above, arrange order with ▲, and merge seamlessly." else "בחר 2 קבצים או יותר למעלה, סדר עם חץ ▲ ואחד אותם ברצף לקובץ אחד.", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ConvMiniChip(if (isEn) "Merge as Audio (MP3)" else "איחוד אודיו (MP3)", !mergeAsVideo, ConvEmerald) { mergeAsVideo = false }
                ConvMiniChip(if (isEn) "Merge as Video (MP4)" else "איחוד וידאו (MP4)", mergeAsVideo, ConvCyan) { mergeAsVideo = true }
            }
            Button(
                onClick = { controller.startMergeQueue(mergeAsVideo, ConverterAudioFormat.MP3, ConverterVideoFormat.MP4) },
                enabled = !ui.isRunning && ui.inputQueue.size >= 2,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = ConvEmerald, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(if (isEn) "Merge ${ui.inputQueue.size} Files Now" else "מזג עכשיו (${ui.inputQueue.size} קבצים)", fontWeight = FontWeight.Black, fontSize = 12.sp)
            }
        }

        // Tool 2: Replace or Mix Audio Soundtrack onto Video
        ConvSectionCard(title = if (isEn) "2. Replace / Mix Video Soundtrack" else "2. החלפת או הוספת פסקול על גבי וידאו", accent = ConvCyan) {
            Text(if (isEn) "Uses 1st video above + secondary audio track below:" else "לוקח את הווידאו הראשון בתור ומלביש עליו את האודיו שתבחר כאן:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPickSecondaryAudio, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.MusicNote, null, tint = ConvCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(ui.secondaryAudioInput?.displayName ?: (if (isEn) "Pick New Audio Track" else "בחר קובץ אודיו להלבשה"), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Mix with original video sound" else "ערבב עם הסאונד המקורי (במקום להחליף)", color = Color.White, fontSize = 11.sp)
                Switch(checked = mixWithOriginal, onCheckedChange = { mixWithOriginal = it })
            }
            if (mixWithOriginal) {
                Text("${if (isEn) "Original" else "מקורי"}: ${(origVol * 100).toInt()}% • ${if (isEn) "New Audio" else "אודיו חדש"}: ${(newVol * 100).toInt()}%", color = ConvCyan, fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Slider(value = origVol, onValueChange = { origVol = it }, valueRange = 0f..1.5f, modifier = Modifier.weight(1f).height(24.dp))
                    Slider(value = newVol, onValueChange = { newVol = it }, valueRange = 0f..1.5f, modifier = Modifier.weight(1f).height(24.dp))
                }
            }
            Button(
                onClick = { controller.startMuxAudioIntoVideo(mixWithOriginal, origVol, newVol) },
                enabled = !ui.isRunning && ui.inputQueue.isNotEmpty() && ui.secondaryAudioInput != null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = ConvCyan, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(if (isEn) "Apply Audio to Video (MP4)" else "הטמע פסקול בוידאו (MP4)", fontWeight = FontWeight.Black, fontSize = 12.sp)
            }
        }

        // Tool 3: Extract HD Frame / Thumbnail from Video
        ConvSectionCard(title = if (isEn) "3. Extract HD Image from Video" else "3. חילוץ תמונת HD מפריים בוידאו", accent = ConvViolet) {
            val maxSec = ((ui.inputQueue.firstOrNull()?.durationMs ?: 60_000L) / 1000f).coerceAtLeast(5f)
            Text("${if (isEn) "Timestamp" else "שנייה בסרטון"}: ${formatConvDuration((snapTimeSec * 1000).toLong())}", color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            Slider(value = snapTimeSec.coerceIn(0f, maxSec), onValueChange = { snapTimeSec = it }, valueRange = 0f..maxSec, colors = SliderDefaults.colors(thumbColor = ConvViolet, activeTrackColor = ConvViolet), modifier = Modifier.height(26.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ConvMiniChip("PNG (Lossless)", snapAsPng, ConvViolet) { snapAsPng = true }
                    ConvMiniChip("JPG (Compact)", !snapAsPng, ConvViolet) { snapAsPng = false }
                }
                Button(
                    onClick = { controller.extractVideoSnapshot(snapTimeSec, snapAsPng) },
                    enabled = !ui.isRunning && ui.inputQueue.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = ConvViolet, contentColor = Color.White),
                    shape = RoundedCornerShape(9.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) { Text(if (isEn) "Capture" else "חלץ תמונה", fontWeight = FontWeight.Black, fontSize = 11.sp) }
            }
        }

        // Tool 4: 1-Tap Ringtone Maker (Android MP3 / iPhone M4R with Auto-Fade!)
        ConvSectionCard(title = if (isEn) "4. Quick Ringtone Maker (Auto Fade)" else "4. יוצר רינגטונים מהיר (כולל Fade חלק)", accent = ConvPink) {
            val maxSec = ((ui.inputQueue.firstOrNull()?.durationMs ?: 180_000L) / 1000f).coerceAtLeast(40f)
            Text("${if (isEn) "Start" else "התחלה"}: ${formatConvDuration((ringStartSec * 1000).toLong())} • ${if (isEn) "Length" else "אורך"}: ${ringDurSec.roundToInt()}s", color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            Slider(value = ringStartSec.coerceIn(0f, (maxSec - 5f).coerceAtLeast(1f)), onValueChange = { ringStartSec = it }, valueRange = 0f..(maxSec - 5f).coerceAtLeast(1f), colors = SliderDefaults.colors(thumbColor = ConvPink, activeTrackColor = ConvPink), modifier = Modifier.height(24.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(20f, 30f, 39f).forEach { d -> ConvMiniChip("${d.toInt()}s", ringDurSec == d, ConvPink) { ringDurSec = d } }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ConvMiniChip("MP3", !ringAsM4r, ConvEmerald) { ringAsM4r = false }
                    ConvMiniChip("M4R (iPhone)", ringAsM4r, ConvAmber) { ringAsM4r = true }
                }
            }
            Button(
                onClick = {
                    controller.startAudioBatchConversion(
                        AudioConvertSettings(
                            format = if (ringAsM4r) ConverterAudioFormat.M4R else ConverterAudioFormat.MP3,
                            bitrateKbps = 256,
                            fadeInSec = 1.2f,
                            fadeOutSec = 2.2f,
                            normalizeLoudness = true,
                            trimEnabled = true,
                            trimStartSec = ringStartSec,
                            trimEndSec = ringStartSec + ringDurSec
                        )
                    )
                },
                enabled = !ui.isRunning && ui.inputQueue.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = ConvPink, contentColor = Color.White),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(if (isEn) "Create Ringtone Now" else "צור רינגטון מוכן עכשיו", fontWeight = FontWeight.Black, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

// =========================================================================
// 8. לשונית 5: היסטוריית קבצים שהומרו (פתיחה מיידית + שיתוף + מידע)
// =========================================================================

@Composable
private fun ConverterHistoryTabContent(
    history: List<ConverterOutputRecord>,
    onOpen: (ConverterOutputRecord) -> Unit,
    onShare: (ConverterOutputRecord) -> Unit,
    onDelete: (ConverterOutputRecord) -> Unit,
    isEn: Boolean
) {
    if (history.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.History, null, tint = ConvBorder, modifier = Modifier.size(48.dp))
                Text(
                    text = if (isEn) "Converted files will appear here for instant play & share." else "הקבצים שתמיר יופיעו כאן לפתיחה, ניגון ושיתוף מיידי.",
                    color = Color(0xFF8FA2BC), fontSize = 13.sp, textAlign = TextAlign.Center
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        items(history, key = { it.id }) { rec ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(ConvCard)
                    .border(1.dp, ConvBorder, RoundedCornerShape(12.dp))
                    .clickable { onOpen(rec) }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = (if (rec.isVideo) ConvCyan else ConvEmerald).copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, if (rec.isVideo) ConvCyan else ConvEmerald)
                ) {
                    Text(
                        text = rec.formatLabel,
                        color = if (rec.isVideo) ConvCyan else ConvEmerald,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(rec.displayName, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${formatConvSize(rec.sizeBytes)} • ${rec.savedLocation}", color = Color(0xFF8FA2BC), fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { onOpen(rec) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = ConvEmerald, modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = { onShare(rec) }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Rounded.Share, null, tint = ConvCyan, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = { onDelete(rec) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Rounded.Delete, null, tint = ConvRed, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

// =========================================================================
// 9. רכיבי UI עזר
// =========================================================================

@Composable
private fun ConvSectionCard(
    title: String,
    accent: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(ConvCard)
            .border(1.dp, ConvBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(title, color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
        content()
    }
}

@Composable
private fun ConvMiniChip(label: String, active: Boolean, color: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (active) color.copy(alpha = 0.28f) else Color(0xFF0E1522),
        border = BorderStroke(1.dp, if (active) color else ConvBorder)
    ) {
        Text(
            text = label,
            color = if (active) Color.White else Color(0xFF94A3B8),
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

// =========================================================================
// 10. חותך הווידאו והאודיו המקצועי — מהדורת Ultra Studio
//     • תצוגה חיה (ExoPlayer Video + Audio Monitor) + צילום פריים HD מהסמן
//     • Undo / Redo מלא לכל פעולת חיתוך ופיצול
//     • גרירת חלון בחירה שלם (Slide [IN..OUT]) + צעד פריים-אחר-פריים (-1f / +1f)
//     • תבניות אורך מהירות (15s Story / 30s Ringtone / 60s Reels / חצי 1 / חצי 2)
//     • זום 1x–8x עם עקיבה אוטומטית אחרי הסמן + תצוגת משולשי Fade In/Out על הגל
//     • חיתוך וידאו ושמירה ישירה כאודיו MP3/WAV + מהירות + עוצמה + היפוך
// =========================================================================

private data class CutterUndoSnapshot(
    val mode: ProCutterMode,
    val startSec: Float,
    val endSec: Float,
    val splitPoints: List<Float>,
    val keptClipIndices: Set<Int>,
    val orderedClipIndices: List<Int> = emptyList(),
    val markers: List<Float> = emptyList()
)

@Media3OptIn(UnstableApi::class)
@Composable
private fun ProMediaCutterTabContent(
    ui: ConverterUiState,
    controller: SonifyMediaConverterController,
    onPickMedia: () -> Unit,
    isEn: Boolean
) {
    val context = LocalContext.current
    var selectedItemId by remember { mutableStateOf<String?>(null) }
    val activeItem = remember(ui.inputQueue, selectedItemId) {
        ui.inputQueue.firstOrNull { it.id == selectedItemId } ?: ui.inputQueue.firstOrNull()
    }

    LaunchedEffect(activeItem?.uri) {
        controller.loadTimelinePreview(activeItem)
    }

    if (activeItem == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF19132E), Color(0xFF0E1729))))
                    .border(
                        width = 1.4.dp,
                        brush = Brush.horizontalGradient(listOf(ConvPink, ConvViolet, ConvCyan)),
                        shape = RoundedCornerShape(20.dp)
                    )
                    .clickable(onClick = onPickMedia)
                    .padding(horizontal = 20.dp, vertical = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(ConvPink.copy(alpha = 0.25f), ConvCyan.copy(alpha = 0.25f))))
                            .border(1.5.dp, ConvPink, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.ContentCut, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
                    }
                    Text(
                        text = if (isEn) "Pro Video & Audio Cutter Studio" else "סטודיו חיתוך וידאו ואודיו מקצועי",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (isEn) "Frame-by-Frame • Slide Window • Undo/Redo • Zoom 8x • Cut Middle • Multi-Split • Fade Curves • Extract Audio"
                        else "פריים-אחר-פריים • גרירת חלון שלם • בטל/בצע שוב • זום 8x • מחיקת אמצע • פיצול וקטעים • Fade חזותי • חילוץ אודיו",
                        color = Color(0xFFB4C4D8),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onPickMedia,
                        colors = ButtonDefaults.buttonColors(containerColor = ConvPink, contentColor = Color.White),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (isEn) "Select Video or Audio" else "בחר וידאו או אודיו לחיתוך", fontWeight = FontWeight.Black, fontSize = 13.5.sp)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CutterFeatureBadge(Icons.Rounded.ContentCut, if (isEn) "Trim Keep" else "שמור קטע", ConvEmerald, Modifier.weight(1f))
                CutterFeatureBadge(Icons.Rounded.AutoFixHigh, if (isEn) "Cut Middle" else "מחק אמצע", ConvRed, Modifier.weight(1f))
                CutterFeatureBadge(Icons.Rounded.CallSplit, if (isEn) "Multi-Split" else "פיצול וקטעים", ConvAmber, Modifier.weight(1f))
            }
        }
        return
    }

    // --- Active Cutter State ---
    val rawDurationSec = (activeItem.durationMs / 1000f).coerceAtLeast(1f)
    var durationSec by remember(activeItem.uri) { mutableFloatStateOf(rawDurationSec) }
    var cutterMode by remember(activeItem.uri) { mutableStateOf(ProCutterMode.TRIM_KEEP) }
    var startSec by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var endSec by remember(activeItem.uri) { mutableFloatStateOf(rawDurationSec) }
    var playheadSec by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var zoomLevel by remember(activeItem.uri) { mutableFloatStateOf(1f) }
    var splitPoints by remember(activeItem.uri) { mutableStateOf<List<Float>>(emptyList()) }
    var keptClipIndices by remember(activeItem.uri) { mutableStateOf<Set<Int>>(setOf(0)) }
    var orderedClipIndices by remember(activeItem.uri) { mutableStateOf<List<Int>>(listOf(0)) }
    var markers by remember(activeItem.uri) { mutableStateOf<List<Float>>(emptyList()) }
    var crossfadeClipsSec by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var exportSeparateClips by remember(activeItem.uri) { mutableStateOf(false) }
    var isScanningSilences by remember(activeItem.uri) { mutableStateOf(false) }
    var cutterSmartBanner by remember(activeItem.uri) { mutableStateOf<String?>(null) }
    var showEqualSplitRow by remember(activeItem.uri) { mutableStateOf(false) }

    // Undo / Redo history stacks
    var undoStack by remember(activeItem.uri) { mutableStateOf<List<CutterUndoSnapshot>>(emptyList()) }
    var redoStack by remember(activeItem.uri) { mutableStateOf<List<CutterUndoSnapshot>>(emptyList()) }

    fun pushUndoSnapshot() {
        val snap = CutterUndoSnapshot(cutterMode, startSec, endSec, splitPoints, keptClipIndices, orderedClipIndices, markers)
        if (undoStack.lastOrNull() != snap) {
            undoStack = (undoStack + snap).takeLast(30)
            redoStack = emptyList()
        }
    }

    fun performUndo() {
        val prev = undoStack.lastOrNull() ?: return
        redoStack = (redoStack + CutterUndoSnapshot(cutterMode, startSec, endSec, splitPoints, keptClipIndices, orderedClipIndices, markers)).takeLast(30)
        undoStack = undoStack.dropLast(1)
        cutterMode = prev.mode
        startSec = prev.startSec
        endSec = prev.endSec
        splitPoints = prev.splitPoints
        keptClipIndices = prev.keptClipIndices
        orderedClipIndices = prev.orderedClipIndices
        markers = prev.markers
    }

    fun performRedo() {
        val next = redoStack.lastOrNull() ?: return
        undoStack = (undoStack + CutterUndoSnapshot(cutterMode, startSec, endSec, splitPoints, keptClipIndices, orderedClipIndices, markers)).takeLast(30)
        redoStack = redoStack.dropLast(1)
        cutterMode = next.mode
        startSec = next.startSec
        endSec = next.endSec
        splitPoints = next.splitPoints
        keptClipIndices = next.keptClipIndices
        orderedClipIndices = next.orderedClipIndices
        markers = next.markers
    }

    // Playback controls state
    var isPlaying by remember(activeItem.uri) { mutableStateOf(false) }
    var loopSelection by remember(activeItem.uri) { mutableStateOf(true) }
    var isMuted by remember(activeItem.uri) { mutableStateOf(false) }
    var playbackSpeed by remember(activeItem.uri) { mutableFloatStateOf(1.0f) }

    // Full Ultra Studio Export options state
    var losslessFastCut by remember(activeItem.uri) { mutableStateOf(activeItem.isVideo) }
    var extractAudioOnly by remember(activeItem.uri) { mutableStateOf(false) }
    var cutVolumeMult by remember(activeItem.uri) { mutableFloatStateOf(1.0f) }
    var cutSpeedFactor by remember(activeItem.uri) { mutableFloatStateOf(1.0f) }
    var cutPitchSemitones by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var cutNormalizeLoudness by remember(activeItem.uri) { mutableStateOf(false) }
    var cutMuteVideoAudio by remember(activeItem.uri) { mutableStateOf(false) }
    var reverseCut by remember(activeItem.uri) { mutableStateOf(false) }
    var cutRotateDeg by remember(activeItem.uri) { mutableIntStateOf(0) }
    var cutFlipH by remember(activeItem.uri) { mutableStateOf(false) }
    var cutFlipV by remember(activeItem.uri) { mutableStateOf(false) }
    var cutAspectCrop by remember(activeItem.uri) { mutableStateOf(ConverterAspectRatio.ORIGINAL) }
    var cutBlurBgFit by remember(activeItem.uri) { mutableStateOf(false) }
    var cutColorFx by remember(activeItem.uri) { mutableStateOf(ConverterVideoColorFx.NONE) }
    var cutVideoFadeSync by remember(activeItem.uri) { mutableStateOf(true) }
    var fadeInSec by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var fadeOutSec by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var preserveMetadata by remember(activeItem.uri) { mutableStateOf(true) }
    var targetAudioFmt by remember(activeItem.uri) {
        val ext = activeItem.displayName.substringAfterLast(".", "").lowercase()
        val matched = ConverterAudioFormat.entries.firstOrNull { it.ext == ext } ?: ConverterAudioFormat.MP3
        mutableStateOf(matched)
    }
    var targetVideoFmt by remember(activeItem.uri) {
        val ext = activeItem.displayName.substringAfterLast(".", "").lowercase()
        val matched = ConverterVideoFormat.entries.firstOrNull { it.ext == ext && !it.isGif } ?: ConverterVideoFormat.MP4
        mutableStateOf(matched)
    }

    val splitSegments = remember(splitPoints, durationSec) {
        val pts = splitPoints.filter { it > 0.2f && it < durationSec - 0.2f }.sorted()
        val bounds = listOf(0f) + pts + listOf(durationSec)
        (0 until bounds.size - 1).map { i -> bounds[i] to bounds[i + 1] }
    }

    val exoPlayer = remember(activeItem.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(activeItem.uri))
            prepare()
            playWhenReady = false
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
            override fun onPlaybackStateChanged(playbackState: Int) {
                val dMs = exoPlayer.duration
                if (dMs > 200L) {
                    val dSec = dMs / 1000f
                    if (abs(dSec - durationSec) > 0.3f) {
                        val wasAtEnd = abs(endSec - durationSec) < 0.5f
                        durationSec = dSec
                        if (wasAtEnd || endSec > dSec) endSec = dSec
                    }
                }
                if (playbackState == Player.STATE_ENDED) isPlaying = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, isMuted, cutMuteVideoAudio, playbackSpeed, cutSpeedFactor, cutPitchSemitones) {
        exoPlayer.volume = if (isMuted || (activeItem.isVideo && !extractAudioOnly && cutMuteVideoAudio)) 0f else 1f
        val effSpd = if (abs(cutSpeedFactor - 1f) > 0.03f) cutSpeedFactor else playbackSpeed
        val effPitch = Math.pow(2.0, cutPitchSemitones.coerceIn(-12f, 12f).toDouble() / 12.0).toFloat().coerceIn(0.5f, 2.0f)
        exoPlayer.playbackParameters = PlaybackParameters(effSpd.coerceIn(0.5f, 2.0f), effPitch)
    }

    LaunchedEffect(exoPlayer, isPlaying, cutterMode, startSec, endSec, loopSelection, splitSegments, keptClipIndices) {
        while (isPlaying) {
            val curSec = (exoPlayer.currentPosition.coerceAtLeast(0L)) / 1000f
            playheadSec = curSec.coerceIn(0f, durationSec)

            when (cutterMode) {
                ProCutterMode.TRIM_KEEP -> {
                    if (curSec >= endSec - 0.04f) {
                        if (loopSelection) {
                            exoPlayer.seekTo((startSec * 1000f).toLong()); playheadSec = startSec
                        } else {
                            exoPlayer.pause(); exoPlayer.seekTo((startSec * 1000f).toLong()); playheadSec = startSec
                        }
                    }
                }
                ProCutterMode.CUT_MIDDLE -> {
                    if (curSec in (startSec + 0.02f)..(endSec - 0.05f)) {
                        if (endSec < durationSec - 0.15f) {
                            exoPlayer.seekTo((endSec * 1000f).toLong()); playheadSec = endSec
                        } else if (loopSelection) {
                            exoPlayer.seekTo(0L); playheadSec = 0f
                        } else {
                            exoPlayer.pause()
                        }
                    } else if (curSec >= durationSec - 0.06f && loopSelection) {
                        exoPlayer.seekTo(0L); playheadSec = 0f
                    }
                }
                ProCutterMode.SPLIT_CLIPS -> {
                    val segIdx = splitSegments.indexOfFirst { curSec >= it.first && curSec < it.second }
                    if (segIdx >= 0 && segIdx !in keptClipIndices) {
                        val nextKept = (segIdx + 1 until splitSegments.size).firstOrNull { it in keptClipIndices }
                        if (nextKept != null) {
                            val t = splitSegments[nextKept].first
                            exoPlayer.seekTo((t * 1000f).toLong()); playheadSec = t
                        } else if (loopSelection) {
                            val firstKept = splitSegments.indices.firstOrNull { it in keptClipIndices } ?: 0
                            val t = splitSegments.getOrNull(firstKept)?.first ?: 0f
                            exoPlayer.seekTo((t * 1000f).toLong()); playheadSec = t
                        } else {
                            exoPlayer.pause()
                        }
                    }
                }
            }
            delay(33L)
        }
    }

    fun seekPreview(targetSec: Float) {
        val clamped = targetSec.coerceIn(0f, durationSec)
        playheadSec = clamped
        exoPlayer.seekTo((clamped * 1000f).toLong())
    }

    fun togglePlay() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            when (cutterMode) {
                ProCutterMode.TRIM_KEEP -> if (playheadSec < startSec || playheadSec >= endSec - 0.08f) seekPreview(startSec)
                ProCutterMode.CUT_MIDDLE -> if (playheadSec >= durationSec - 0.1f || (playheadSec in startSec..endSec)) seekPreview(if (startSec > 0.15f) 0f else endSec)
                ProCutterMode.SPLIT_CLIPS -> if (playheadSec >= durationSec - 0.1f) {
                    val firstKept = splitSegments.indices.firstOrNull { it in keptClipIndices } ?: 0
                    seekPreview(splitSegments.getOrNull(firstKept)?.first ?: 0f)
                }
            }
            exoPlayer.play()
        }
    }

    val activeOrderedClips: List<Int> = remember(orderedClipIndices, keptClipIndices, splitSegments.size) {
        val valid = orderedClipIndices.filter { it in splitSegments.indices }
        if (valid.isNotEmpty()) valid else splitSegments.indices.filter { it in keptClipIndices }
    }
    val rawOutSec: Float = when (cutterMode) {
        ProCutterMode.TRIM_KEEP -> (endSec - startSec).coerceAtLeast(0f)
        ProCutterMode.CUT_MIDDLE -> (durationSec - (endSec - startSec)).coerceAtLeast(0f)
        ProCutterMode.SPLIT_CLIPS -> {
            val baseSum = activeOrderedClips.mapNotNull { splitSegments.getOrNull(it) }.sumOf { (it.second - it.first).toDouble() }.toFloat()
            val xfadeDeduct = if (!exportSeparateClips && activeOrderedClips.size > 1 && crossfadeClipsSec > 0.08f) {
                crossfadeClipsSec * (activeOrderedClips.size - 1)
            } else 0f
            (baseSum - xfadeDeduct).coerceAtLeast(0f)
        }
    }
    val effectiveOutputSec = (rawOutSec / cutSpeedFactor.coerceIn(0.5f, 2.0f)).coerceAtLeast(0f)
    val preview = ui.timelinePreview?.takeIf { it.uriString == activeItem.uri.toString() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        // --- 1. File Strip + Undo / Redo ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(ConvCard)
                .border(1.dp, ConvBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (activeItem.isVideo) Icons.Rounded.Movie else Icons.Rounded.Audiotrack,
                contentDescription = null,
                tint = if (activeItem.isVideo) ConvCyan else ConvEmerald,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text("\u2066${activeItem.displayName}\u2069", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val metaInfo = buildString {
                    append(formatConvPreciseTime(durationSec))
                    if (activeItem.isVideo && activeItem.width > 0) append(" • ${activeItem.width}x${activeItem.height}")
                    if (activeItem.sizeBytes > 0L) append(" • ${formatConvSize(activeItem.sizeBytes)}")
                }
                Text("\u2066$metaInfo\u2069", color = Color(0xFF8FA2BC), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
            }
            // Undo / Redo buttons
            IconButton(onClick = { performUndo() }, enabled = undoStack.isNotEmpty(), modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Undo, null, tint = if (undoStack.isNotEmpty()) Color.White else ConvBorder, modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = { performRedo() }, enabled = redoStack.isNotEmpty(), modifier = Modifier.size(28.dp)) {
                Icon(Icons.Rounded.Redo, null, tint = if (redoStack.isNotEmpty()) Color.White else ConvBorder, modifier = Modifier.size(17.dp))
            }
            Surface(
                onClick = onPickMedia,
                shape = RoundedCornerShape(8.dp),
                color = ConvPink.copy(alpha = 0.22f),
                border = BorderStroke(1.dp, ConvPink)
            ) {
                Text(if (isEn) "Pick" else "החלף", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
            }
        }

        if (ui.inputQueue.size > 1) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ui.inputQueue.forEachIndexed { idx, itm ->
                    ConvMiniChip("${idx + 1}. ${itm.displayName.take(16)}", itm.id == activeItem.id, ConvCyan) {
                        exoPlayer.pause()
                        selectedItemId = itm.id
                    }
                }
            }
        }

        // --- 2. Live Preview Stage (Video + 1-Tap Frame Capture OR Audio Studio Monitor) ---
        if (activeItem.isVideo) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(204.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .border(1.2.dp, ConvBorder, RoundedCornerShape(14.dp))
                    .clickable { togglePlay() }
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setShutterBackgroundColor(android.graphics.Color.BLACK)
                        }
                    },
                    update = { pv -> if (pv.player !== exoPlayer) pv.player = exoPlayer },
                    modifier = Modifier.fillMaxSize()
                )
                Surface(
                    color = Color.Black.copy(alpha = 0.70f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                ) {
                    Text(
                        text = "\u2066${formatConvPreciseTime(playheadSec)} / ${formatConvPreciseTime(durationSec)}\u2069",
                        color = ConvCyan,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                // 1-Tap HD Frame Snapshot at Playhead!
                Surface(
                    onClick = {
                        exoPlayer.pause()
                        controller.extractVideoSnapshot(playheadSec, asPng = true)
                    },
                    color = Color.Black.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, ConvAmber.copy(alpha = 0.7f)),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Rounded.PhotoCamera, null, tint = ConvAmber, modifier = Modifier.size(13.dp))
                        Text(if (isEn) "Snap" else "צלם פריים", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (!isPlaying) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.58f))
                            .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF0C1A2A), Color(0xFF151228), Color(0xFF0C1826))))
                    .border(1.2.dp, ConvEmerald.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .clickable { togglePlay() }
                    .padding(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0B111C))
                            .border(1.2.dp, ConvEmerald.copy(alpha = 0.7f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val cov = preview?.coverBitmap
                        if (cov != null) {
                            Image(bitmap = cov.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(Icons.Rounded.MusicNote, null, tint = ConvEmerald, modifier = Modifier.size(30.dp))
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(activeItem.detectedTitle.ifBlank { activeItem.displayName.substringBeforeLast(".") }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (activeItem.detectedArtist.isNotBlank()) {
                            Text(activeItem.detectedArtist, color = ConvEmerald, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("\u2066${formatConvPreciseTime(playheadSec)}\u2069", color = ConvCyan, fontSize = 15.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black)
                            Text("\u2066/ ${formatConvPreciseTime(durationSec)}\u2069", color = Color(0xFF8FA2BC), fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                    val peaks = preview?.waveformPeaks.orEmpty()
                    val peakIdx = if (peaks.isNotEmpty()) ((playheadSec / durationSec) * peaks.lastIndex).toInt().coerceIn(0, peaks.lastIndex) else 0
                    val curEnergy = peaks.getOrElse(peakIdx) { 0.4f }
                    Row(modifier = Modifier.height(40.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.Bottom) {
                        listOf(0.55f, 0.92f, 0.72f, 1.0f, 0.64f).forEachIndexed { bi, mult ->
                            val hFrac = if (isPlaying) (curEnergy * mult).coerceIn(0.18f, 1f) else (0.18f + bi * 0.04f)
                            Box(Modifier.width(4.dp).fillMaxHeight(hFrac).clip(RoundedCornerShape(2.dp)).background(if (isPlaying) ConvEmerald else ConvBorder))
                        }
                    }
                }
            }
        }

        // --- 3. Pro Transport Bar (with Frame Step -1f / +1f!) ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0C1320))
                .border(1.dp, ConvBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                ConvNudgePill("-1s") { seekPreview(playheadSec - 1f) }
                ConvNudgePill("-1f") { exoPlayer.pause(); seekPreview(playheadSec - 0.034f) }
                Surface(
                    onClick = { togglePlay() },
                    shape = CircleShape,
                    color = if (isPlaying) ConvPink else ConvEmerald,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = if (isPlaying) Color.White else Color.Black,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                ConvNudgePill("+1f") { exoPlayer.pause(); seekPreview(playheadSec + 0.034f) }
                ConvNudgePill("+1s") { seekPreview(playheadSec + 1f) }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Surface(
                    onClick = { loopSelection = !loopSelection },
                    shape = RoundedCornerShape(8.dp),
                    color = if (loopSelection) ConvCyan.copy(alpha = 0.24f) else Color(0xFF141D2E),
                    border = BorderStroke(1.dp, if (loopSelection) ConvCyan else ConvBorder)
                ) {
                    Icon(Icons.Rounded.Repeat, null, tint = if (loopSelection) ConvCyan else Color(0xFF8FA2BC), modifier = Modifier.padding(6.dp).size(15.dp))
                }
                Surface(
                    onClick = { isMuted = !isMuted },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isMuted) ConvRed.copy(alpha = 0.24f) else Color(0xFF141D2E),
                    border = BorderStroke(1.dp, if (isMuted) ConvRed else ConvBorder)
                ) {
                    Icon(if (isMuted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp, null, tint = if (isMuted) ConvRed else Color.White, modifier = Modifier.padding(6.dp).size(15.dp))
                }
                Surface(
                    onClick = {
                        playbackSpeed = when {
                            playbackSpeed < 0.75f -> 1.0f
                            playbackSpeed < 1.25f -> 1.5f
                            playbackSpeed < 1.75f -> 2.0f
                            else -> 0.5f
                        }
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = if (abs(playbackSpeed - 1f) > 0.05f) ConvViolet.copy(alpha = 0.28f) else Color(0xFF141D2E),
                    border = BorderStroke(1.dp, if (abs(playbackSpeed - 1f) > 0.05f) ConvViolet else ConvBorder)
                ) {
                    Text(if (playbackSpeed == 1f) "1x" else "${playbackSpeed}x", color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp))
                }
            }
        }

        // --- 4. 3 Pro Cutting Modes ---
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ProCutterMode.entries.forEach { m ->
                val sel = cutterMode == m
                val c = when (m) {
                    ProCutterMode.TRIM_KEEP -> ConvEmerald
                    ProCutterMode.CUT_MIDDLE -> ConvRed
                    ProCutterMode.SPLIT_CLIPS -> ConvAmber
                }
                Surface(
                    onClick = {
                        pushUndoSnapshot()
                        cutterMode = m
                        if (m == ProCutterMode.CUT_MIDDLE && startSec < 0.2f && endSec > durationSec - 0.2f && durationSec > 2f) {
                            startSec = durationSec * 0.25f
                            endSec = durationSec * 0.75f
                        }
                        if (m == ProCutterMode.SPLIT_CLIPS && keptClipIndices.isEmpty()) {
                            keptClipIndices = splitSegments.indices.toSet()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = if (sel) c.copy(alpha = 0.26f) else ConvCard,
                    border = BorderStroke(1.3.dp, if (sel) c else ConvBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 7.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = when (m) {
                                ProCutterMode.TRIM_KEEP -> Icons.Rounded.ContentCut
                                ProCutterMode.CUT_MIDDLE -> Icons.Rounded.AutoFixHigh
                                ProCutterMode.SPLIT_CLIPS -> Icons.Rounded.CallSplit
                            },
                            contentDescription = null,
                            tint = if (sel) c else Color(0xFF94A3B8),
                            modifier = Modifier.size(15.dp)
                        )
                        Text(if (isEn) m.labelEn else m.labelHe, color = if (sel) Color.White else Color(0xFFAAB8CC), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                    }
                }
            }
        }

        // --- 5. Interactive Filmstrip + Waveform Timeline (Slideable Window + Visual Fade Curves + Auto-Scroll!) ---
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(ConvCard)
                .border(1.dp, ConvBorder, RoundedCornerShape(14.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ZoomIn, null, tint = ConvCyan, modifier = Modifier.size(15.dp))
                    listOf(1f, 2f, 4f, 8f).forEach { z ->
                        ConvMiniChip("${z.toInt()}x", abs(zoomLevel - z) < 0.1f, ConvCyan) { zoomLevel = z }
                    }
                }
                if (cutterMode == ProCutterMode.SPLIT_CLIPS) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Surface(
                            onClick = {
                                if (playheadSec > 0.25f && playheadSec < durationSec - 0.25f) {
                                    pushUndoSnapshot()
                                    val nextPts = (splitPoints + playheadSec).distinctBy { (it * 5f).roundToInt() }.sorted()
                                    splitPoints = nextPts
                                    keptClipIndices = (0..nextPts.size).toSet()
                                    orderedClipIndices = (0..nextPts.size).toList()
                                }
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = ConvAmber
                        ) {
                            Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Icon(Icons.Rounded.ContentCut, null, tint = Color.Black, modifier = Modifier.size(13.dp))
                                Text(if (isEn) "Split Here" else "פצל בסמן", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black)
                            }
                        }
                        if (splitPoints.isNotEmpty()) {
                            ConvMiniChip(if (isEn) "Del Split" else "מחק פיצול", false, ConvRed) {
                                pushUndoSnapshot()
                                val nearest = splitPoints.minByOrNull { abs(it - playheadSec) }
                                if (nearest != null) {
                                    val nextPts = splitPoints - nearest
                                    splitPoints = nextPts
                                    keptClipIndices = (0..nextPts.size).toSet()
                                    orderedClipIndices = (0..nextPts.size).toList()
                                }
                            }
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        ConvMiniChip(if (isEn) "[ Set IN" else "[ התחלה", false, ConvEmerald) {
                            pushUndoSnapshot()
                            startSec = playheadSec.coerceIn(0f, (endSec - 0.2f).coerceAtLeast(0f))
                        }
                        ConvMiniChip(if (isEn) "Set OUT ]" else "סיום ]", false, ConvCyan) {
                            pushUndoSnapshot()
                            endSec = playheadSec.coerceIn((startSec + 0.2f).coerceAtMost(durationSec), durationSec)
                        }
                    }
                }
            }

            // Smart DSP Auto-Edit Toolbar (Peak Drop Finder, Auto-Trim Silence, Silence Split, Equal N-Split, Chapter Markers!)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ConvMiniChip(if (isEn) "⚡ Find Drop/Peak" else "⚡ מצא שיא/פזמון", false, ConvPink) {
                    pushUndoSnapshot()
                    val peaks = preview?.waveformPeaks.orEmpty()
                    val winLen = min(30f, (durationSec * 0.45f).coerceAtLeast(10f))
                    val (pkStart, pkEnd) = MediaTimelineExtractor.findBestPeakWindow(peaks, durationSec, winLen)
                    cutterMode = ProCutterMode.TRIM_KEEP
                    startSec = pkStart; endSec = pkEnd
                    seekPreview(pkStart)
                    cutterSmartBanner = if (isEn) "Locked onto highest-energy hook (${formatConvPreciseTime(pkStart)})" else "נבחר רגע השיא האנרגטי ביותר (${formatConvPreciseTime(pkStart)})"
                }
                ConvMiniChip(if (isEn) "✂ Auto-Trim Edges" else "✂ נקה שקט בקצוות", false, ConvEmerald) {
                    pushUndoSnapshot()
                    val (ns, ne) = MediaTimelineExtractor.detectSilenceEdges(preview?.waveformPeaks.orEmpty(), durationSec)
                    cutterMode = ProCutterMode.TRIM_KEEP
                    startSec = ns; endSec = ne
                    seekPreview(ns)
                    cutterSmartBanner = if (isEn) "Trimmed quiet intro/outro" else "נוקה שקט מההתחלה ומהסוף!"
                }
                ConvMiniChip(
                    label = if (isScanningSilences) (if (isEn) "Scanning..." else "סורק שתיקות...")
                    else (if (isEn) "🔇 Auto-Split Silence" else "🔇 פצל לפי שתיקות"),
                    active = isScanningSilences,
                    color = ConvAmber
                ) {
                    if (!isScanningSilences) {
                        isScanningSilences = true
                        controller.detectSilenceSplitsAsync(activeItem) { foundPts, note ->
                            isScanningSilences = false
                            cutterSmartBanner = note
                            if (foundPts.isNotEmpty()) {
                                pushUndoSnapshot()
                                cutterMode = ProCutterMode.SPLIT_CLIPS
                                splitPoints = foundPts
                                keptClipIndices = (0..foundPts.size).toSet()
                                orderedClipIndices = (0..foundPts.size).toList()
                            }
                        }
                    }
                }
                ConvMiniChip(if (isEn) "⊞ Equal Split" else "⊞ פצל שווה", showEqualSplitRow, ConvCyan) {
                    showEqualSplitRow = !showEqualSplitRow
                }
                ConvMiniChip(if (isEn) "🚩 +Marker" else "🚩 +סימנייה", false, ConvViolet) {
                    if (playheadSec > 0.2f && playheadSec < durationSec - 0.2f) {
                        pushUndoSnapshot()
                        markers = (markers + playheadSec).distinctBy { (it * 5f).roundToInt() }.sorted()
                    }
                }
            }

            if (showEqualSplitRow) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(if (isEn) "Equal parts:" else "חלקים שווים:", color = ConvCyan, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    listOf(2, 3, 4, 5, 6, 8).forEach { n ->
                        ConvMiniChip("${n}x", false, ConvCyan) {
                            pushUndoSnapshot()
                            val pts = (1 until n).map { i -> (durationSec * i.toFloat()) / n.toFloat() }
                            cutterMode = ProCutterMode.SPLIT_CLIPS
                            splitPoints = pts
                            keptClipIndices = (0 until n).toSet()
                            orderedClipIndices = (0 until n).toList()
                            showEqualSplitRow = false
                            cutterSmartBanner = if (isEn) "Split into $n equal clips" else "פוצל ל-$n קטעים שווים!"
                        }
                    }
                }
            }

            if (markers.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🚩 ${markers.size}:", color = ConvViolet, fontSize = 10.sp, fontWeight = FontWeight.Black)
                    ConvMiniChip("◀", false, ConvViolet) {
                        val prevM = markers.lastOrNull { it < playheadSec - 0.25f } ?: markers.last()
                        seekPreview(prevM)
                    }
                    ConvMiniChip("▶", false, ConvViolet) {
                        val nextM = markers.firstOrNull { it > playheadSec + 0.25f } ?: markers.first()
                        seekPreview(nextM)
                    }
                    ConvMiniChip(if (isEn) "Markers → Splits" else "המר סימניות לפיצולים", false, ConvAmber) {
                        pushUndoSnapshot()
                        cutterMode = ProCutterMode.SPLIT_CLIPS
                        val mergedPts = (splitPoints + markers).distinctBy { (it * 5f).roundToInt() }.sorted()
                        splitPoints = mergedPts
                        keptClipIndices = (0..mergedPts.size).toSet()
                        orderedClipIndices = (0..mergedPts.size).toList()
                    }
                    ConvMiniChip(if (isEn) "Clear" else "נקה", false, ConvRed) {
                        pushUndoSnapshot()
                        markers = emptyList()
                    }
                }
            }

            cutterSmartBanner?.let { note ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ConvViolet.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(note, color = Color(0xFFE2E8F0), fontSize = 10.sp, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.Close, null, tint = Color(0xFF94A3B8), modifier = Modifier.size(14.dp).clickable { cutterSmartBanner = null })
                }
            }

            // Quick Cut Window Duration Presets (15s Story / 30s Ringtone / 60s Reels / Halves / Reset)
            if (cutterMode != ProCutterMode.SPLIT_CLIPS) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    fun applyWindowPreset(lenSec: Float) {
                        pushUndoSnapshot()
                        val st = playheadSec.coerceIn(0f, (durationSec - 0.5f).coerceAtLeast(0f))
                        val en = (st + lenSec).coerceAtMost(durationSec)
                        startSec = if (en - st < min(lenSec, durationSec) - 0.5f) (durationSec - lenSec).coerceAtLeast(0f) else st
                        endSec = (startSec + lenSec).coerceAtMost(durationSec)
                        seekPreview(startSec)
                    }
                    ConvMiniChip("15s Story", false, ConvPink) { applyWindowPreset(15f) }
                    ConvMiniChip("🔔 30s Ringtone", false, ConvEmerald) {
                        pushUndoSnapshot()
                        val (pkS, pkE) = MediaTimelineExtractor.findBestPeakWindow(preview?.waveformPeaks.orEmpty(), durationSec, min(30f, durationSec))
                        cutterMode = ProCutterMode.TRIM_KEEP
                        startSec = pkS; endSec = pkE
                        if (activeItem.isVideo) extractAudioOnly = true
                        targetAudioFmt = ConverterAudioFormat.M4R
                        fadeInSec = 1f; fadeOutSec = 2f; cutNormalizeLoudness = true; losslessFastCut = false
                        seekPreview(pkS)
                        cutterSmartBanner = if (isEn) "30s Ringtone Ready (Peak + Fade + -14 LUFS)" else "פריסט רינגטון 30 שניות מוכן (שיא + Fade + נרמול)!"
                    }
                    ConvMiniChip("60s Reels", false, ConvCyan) { applyWindowPreset(60f) }
                    ConvMiniChip(if (isEn) "1st Half" else "חצי 1", false, ConvViolet) {
                        pushUndoSnapshot(); startSec = 0f; endSec = durationSec * 0.5f; seekPreview(0f)
                    }
                    ConvMiniChip(if (isEn) "2nd Half" else "חצי 2", false, ConvViolet) {
                        pushUndoSnapshot(); startSec = durationSec * 0.5f; endSec = durationSec; seekPreview(startSec)
                    }
                    ConvMiniChip(if (isEn) "Reset" else "איפוס", false, Color(0xFF94A3B8)) {
                        pushUndoSnapshot(); startSec = 0f; endSec = durationSec; seekPreview(0f)
                    }
                }
            }

            if (preview?.isLoading == true || isScanningSilences) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)), color = ConvCyan, trackColor = ConvBorder)
            }

            ProInteractiveTimeline(
                durationSec = durationSec,
                startSec = startSec,
                endSec = endSec,
                playheadSec = playheadSec,
                mode = cutterMode,
                zoomLevel = zoomLevel,
                waveformPeaks = preview?.waveformPeaks.orEmpty(),
                videoThumbnails = preview?.videoThumbnails.orEmpty(),
                splitPointsSec = splitPoints,
                keptClipIndices = keptClipIndices,
                markerPointsSec = markers,
                fadeInSec = fadeInSec,
                fadeOutSec = fadeOutSec,
                autoFollowPlayhead = isPlaying,
                onDragStartCapture = { pushUndoSnapshot() },
                onStartChange = { newIn -> startSec = newIn; seekPreview(newIn) },
                onEndChange = { newOut -> endSec = newOut; seekPreview(newOut) },
                onWindowSlide = { newIn, newOut -> startSec = newIn; endSec = newOut; seekPreview(newIn) },
                onPlayheadScrub = { newPos -> seekPreview(newPos) }
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when (cutterMode) {
                        ProCutterMode.TRIM_KEEP -> if (isEn) "Drag handles OR slide the green window" else "גרור ידיות או החלק את כל החלון הירוק ימינה/שמאלה"
                        ProCutterMode.CUT_MIDDLE -> if (isEn) "Red middle section will be removed" else "הקטע האדום יימחק והקצוות יאוחדו חלק"
                        ProCutterMode.SPLIT_CLIPS -> if (isEn) "Tap 'Split Here' then toggle clips below" else "הזז סמן ולחץ 'פצל בסמן' • סמן אילו קטעים לשמור"
                    },
                    color = Color(0xFF94A3B8), fontSize = 9.5.sp, modifier = Modifier.weight(1f)
                )
                Surface(
                    color = ConvEmerald.copy(alpha = 0.20f),
                    border = BorderStroke(1.dp, ConvEmerald.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(7.dp)
                ) {
                    Text(
                        text = "\u2066${if (isEn) "Out" else "אורך"}: ${formatConvPreciseTime(effectiveOutputSec)}\u2069",
                        color = ConvEmerald, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // --- 6. Millisecond Fine-Tuning OR Split Clips Manager ---
        if (cutterMode == ProCutterMode.SPLIT_CLIPS) {
            ConvSectionCard(
                title = if (isEn) "Clips (${keptClipIndices.size}/${splitSegments.size} Kept)" else "קטעים מפוצלים (${keptClipIndices.size}/${splitSegments.size} לשמירה — לחץ למחיקה/שמירה)",
                accent = ConvAmber
            ) {
                if (splitPoints.isEmpty()) {
                    Text(
                        text = if (isEn) "Move the white playhead above and tap 'Split Here' to cut into multiple clips."
                        else "הזז את הסמן הלבן למעלה ולחץ 'פצל בסמן' כדי לחלק לקטעים ולמחוק חלקים מיותרים.",
                        color = Color(0xFF94A3B8), fontSize = 11.sp
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        splitSegments.forEachIndexed { idx, (s, e) ->
                            val kept = idx in keptClipIndices
                            val dupCount = activeOrderedClips.count { it == idx }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (kept) ConvEmerald.copy(alpha = 0.14f) else ConvRed.copy(alpha = 0.12f))
                                    .border(1.dp, if (kept) ConvEmerald.copy(alpha = 0.65f) else ConvRed.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                    .clickable {
                                        pushUndoSnapshot()
                                        if (kept) {
                                            keptClipIndices = keptClipIndices - idx
                                            orderedClipIndices = activeOrderedClips.filterNot { it == idx }
                                        } else {
                                            keptClipIndices = keptClipIndices + idx
                                            orderedClipIndices = activeOrderedClips + idx
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(if (kept) Icons.Rounded.CheckCircle else Icons.Rounded.DeleteOutline, null, tint = if (kept) ConvEmerald else ConvRed, modifier = Modifier.size(18.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    val dupTxt = if (dupCount > 1) " (×$dupCount)" else ""
                                    Text("${if (isEn) "Clip" else "קטע"} ${idx + 1}$dupTxt • ${if (kept) (if (isEn) "KEEP" else "נשמר") else (if (isEn) "DELETED" else "יימחק")}", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                    Text("\u2066${formatConvPreciseTime(s)} → ${formatConvPreciseTime(e)} (${formatConvPreciseTime(e - s)})\u2069", color = Color(0xFFAAB8CC), fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                }
                                IconButton(
                                    onClick = {
                                        pushUndoSnapshot()
                                        keptClipIndices = keptClipIndices + idx
                                        orderedClipIndices = activeOrderedClips + idx
                                    },
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, null, tint = ConvAmber, modifier = Modifier.size(15.dp))
                                }
                                IconButton(onClick = { seekPreview(s); if (!exoPlayer.isPlaying) exoPlayer.play() }, modifier = Modifier.size(26.dp)) {
                                    Icon(Icons.Rounded.PlayArrow, null, tint = ConvCyan, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    if (activeOrderedClips.size > 1) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (isEn) "Export Sequence Order (Reorder ◀/▶):" else "סדר איחוד הקטעים (שנה סדר עם ◀/▶):",
                            color = ConvCyan, fontSize = 10.5.sp, fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            activeOrderedClips.forEachIndexed { pos, clipIdx ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF121C2E),
                                    border = BorderStroke(1.dp, ConvCyan.copy(alpha = 0.55f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        if (pos > 0) {
                                            Text("◀", color = ConvCyan, fontSize = 10.sp, modifier = Modifier.clickable {
                                                pushUndoSnapshot()
                                                val m = activeOrderedClips.toMutableList()
                                                val tmp = m[pos - 1]; m[pos - 1] = m[pos]; m[pos] = tmp
                                                orderedClipIndices = m
                                            })
                                        }
                                        Text("#${clipIdx + 1}", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Black)
                                        if (pos < activeOrderedClips.lastIndex) {
                                            Text("▶", color = ConvCyan, fontSize = 10.sp, modifier = Modifier.clickable {
                                                pushUndoSnapshot()
                                                val m = activeOrderedClips.toMutableList()
                                                val tmp = m[pos + 1]; m[pos + 1] = m[pos]; m[pos] = tmp
                                                orderedClipIndices = m
                                            })
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ConvMiniChip(if (isEn) "Merge Kept into 1 File" else "אחד לקובץ אחד (ללא המחוקים)", !exportSeparateClips, ConvEmerald) { exportSeparateClips = false }
                        ConvMiniChip(if (isEn) "Save Separate Files" else "שמור כקבצים נפרדים", exportSeparateClips, ConvAmber) { exportSeparateClips = true }
                    }

                    if (!exportSeparateClips && activeOrderedClips.size > 1) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (isEn) "Clip Crossfade:" else "Crossfade בין קטעים:", color = Color(0xFF94A3B8), fontSize = 10.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(0f, 0.5f, 1.0f, 1.5f, 2.0f).forEach { cf ->
                                    val lbl = if (cf == 0f) "0" else "${cf}s"
                                    ConvMiniChip(lbl, abs(crossfadeClipsSec - cf) < 0.05f, ConvPink) { crossfadeClipsSec = cf }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrecisionTimeNudgeCard(
                    label = if (cutterMode == ProCutterMode.TRIM_KEEP) (if (isEn) "START (IN)" else "התחלה (IN)") else (if (isEn) "CUT FROM" else "מחק מ-"),
                    sec = startSec,
                    accent = if (cutterMode == ProCutterMode.TRIM_KEEP) ConvEmerald else ConvRed,
                    onNudge = { delta ->
                        pushUndoSnapshot()
                        val next = (startSec + delta).coerceIn(0f, (endSec - 0.15f).coerceAtLeast(0f))
                        startSec = next; seekPreview(next)
                    },
                    modifier = Modifier.weight(1f)
                )
                PrecisionTimeNudgeCard(
                    label = if (cutterMode == ProCutterMode.TRIM_KEEP) (if (isEn) "END (OUT)" else "סיום (OUT)") else (if (isEn) "CUT TO" else "מחק עד"),
                    sec = endSec,
                    accent = if (cutterMode == ProCutterMode.TRIM_KEEP) ConvCyan else ConvRed,
                    onNudge = { delta ->
                        pushUndoSnapshot()
                        val next = (endSec + delta).coerceIn((startSec + 0.15f).coerceAtMost(durationSec), durationSec)
                        endSec = next; seekPreview(next)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // --- 7. Precision, Smooth Fades, Speed/Volume FX & Output Format (incl. Extract Video Cut as Audio!) ---
        ConvSectionCard(title = if (isEn) "Cut Options, Fades, Speed & Format" else "דיוק חיתוך, מעברים, עוצמה/מהירות ופורמט", accent = ConvCyan) {
            if (activeItem.isVideo) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConvMiniChip(if (isEn) "Export as Video 🎬" else "ייצא כוידאו 🎬", !extractAudioOnly, ConvCyan) { extractAudioOnly = false }
                    ConvMiniChip(if (isEn) "Extract Cut as Audio 🎵" else "חתוך ושמור כאודיו בלבד 🎵", extractAudioOnly, ConvEmerald) {
                        extractAudioOnly = true; losslessFastCut = false
                    }
                }
            }
            if (!extractAudioOnly && (cutterMode == ProCutterMode.TRIM_KEEP || (cutterMode == ProCutterMode.SPLIT_CLIPS && exportSeparateClips))) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ConvMiniChip(if (isEn) "Fast Lossless Cut ⚡" else "חיתוך מהיר ללא איבוד איכות ⚡", losslessFastCut, ConvEmerald) {
                        losslessFastCut = true; fadeInSec = 0f; fadeOutSec = 0f; cutSpeedFactor = 1f; cutVolumeMult = 1f; reverseCut = false
                    }
                    ConvMiniChip(if (isEn) "Frame-Exact 🎯" else "מדויק לרמת פריים 🎯", !losslessFastCut, ConvCyan) { losslessFastCut = false }
                }
            }

            // Audio Studio Controls (Volume, Speed, Pitch, Reverse, -14 LUFS Normalize, Mute)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${if (isEn) "Volume" else "עוצמה"}: ${(cutVolumeMult * 100).roundToInt()}%", color = Color(0xFF94A3B8), fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0.5f to "50%", 1.0f to "100%", 1.5f to "150%", 2.0f to "200%", 3.0f to "300%").forEach { (v, lbl) ->
                        ConvMiniChip(lbl, abs(cutVolumeMult - v) < 0.05f, ConvEmerald) {
                            cutVolumeMult = v; if (abs(v - 1f) > 0.05f) losslessFastCut = false
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${if (isEn) "Speed" else "מהירות"}:", color = Color(0xFF94A3B8), fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { sp ->
                        ConvMiniChip("${sp}x", abs(cutSpeedFactor - sp) < 0.04f, ConvCyan) {
                            cutSpeedFactor = sp; if (abs(sp - 1f) > 0.04f) losslessFastCut = false
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${if (isEn) "Pitch" else "פיץ' (טון)"}:", color = Color(0xFF94A3B8), fontSize = 10.sp)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(-6f, -3f, -1f, 0f, 1f, 3f, 6f).forEach { st ->
                        val lbl = when {
                            st > 0f -> "+${st.toInt()}"
                            st < 0f -> "${st.toInt()}"
                            else -> "0"
                        }
                        ConvMiniChip(lbl, abs(cutPitchSemitones - st) < 0.1f, ConvPink) {
                            cutPitchSemitones = st; if (abs(st) > 0.1f) losslessFastCut = false
                        }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ConvMiniChip(if (isEn) "Normalize -14 LUFS" else "נרמול -14 LUFS", cutNormalizeLoudness, ConvEmerald) {
                    cutNormalizeLoudness = !cutNormalizeLoudness; if (cutNormalizeLoudness) losslessFastCut = false
                }
                ConvMiniChip(if (isEn) "Reverse ⏪" else "רוורס ⏪", reverseCut, ConvPink) {
                    reverseCut = !reverseCut; if (reverseCut) losslessFastCut = false
                }
                if (activeItem.isVideo && !extractAudioOnly) {
                    ConvMiniChip(if (isEn) "Mute Video 🔇" else "השתק פסקול 🔇", cutMuteVideoAudio, ConvRed) {
                        cutMuteVideoAudio = !cutMuteVideoAudio; if (cutMuteVideoAudio) losslessFastCut = false
                    }
                }
            }

            // Fade In / Fade Out
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Fade In:" else "כניסה חלקה:", color = Color(0xFF94A3B8), fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0f, 0.5f, 1f, 2f, 3f, 5f).forEach { f ->
                        val lbl = if (f == 0f) "0" else "${if (f % 1f == 0f) f.toInt().toString() else f.toString()}s"
                        ConvMiniChip(lbl, abs(fadeInSec - f) < 0.05f, ConvViolet) { fadeInSec = f; if (f > 0f) losslessFastCut = false }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "Fade Out:" else "יציאה חלקה:", color = Color(0xFF94A3B8), fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0f, 0.5f, 1f, 2f, 3f, 5f).forEach { f ->
                        val lbl = if (f == 0f) "0" else "${if (f % 1f == 0f) f.toInt().toString() else f.toString()}s"
                        ConvMiniChip(lbl, abs(fadeOutSec - f) < 0.05f, ConvViolet) { fadeOutSec = f; if (f > 0f) losslessFastCut = false }
                    }
                }
            }

            // Video Studio Transform, Aspect Crop, Blur-BG & Color Grading (only when exporting Video)
            val exportingAsVideo = activeItem.isVideo && !extractAudioOnly
            if (exportingAsVideo) {
                HorizontalDivider(color = ConvBorder, modifier = Modifier.padding(vertical = 2.dp))
                Text(if (isEn) "Video Transform, Framing & Color Grade:" else "עריכת וידאו: סיבוב, יחס מסך וצבעים:", color = ConvCyan, fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ConvMiniChip("↻ ${cutRotateDeg}°", cutRotateDeg != 0, ConvCyan) {
                        cutRotateDeg = (cutRotateDeg + 90) % 360; if (cutRotateDeg != 0) losslessFastCut = false
                    }
                    ConvMiniChip(if (isEn) "Flip H ↔" else "מראה ↔", cutFlipH, ConvCyan) {
                        cutFlipH = !cutFlipH; if (cutFlipH) losslessFastCut = false
                    }
                    ConvMiniChip(if (isEn) "Flip V ↕" else "היפוך ↕", cutFlipV, ConvCyan) {
                        cutFlipV = !cutFlipV; if (cutFlipV) losslessFastCut = false
                    }
                    if (fadeInSec > 0f || fadeOutSec > 0f) {
                        ConvMiniChip(if (isEn) "Video Fade Sync" else "Fade גם לוידאו", cutVideoFadeSync, ConvViolet) {
                            cutVideoFadeSync = !cutVideoFadeSync
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ConverterAspectRatio.entries.forEach { ar ->
                        ConvMiniChip(if (isEn) ar.labelEn.substringBefore(" ") else ar.labelHe.substringBefore(" "), cutAspectCrop == ar, ConvAmber) {
                            cutAspectCrop = ar; if (ar != ConverterAspectRatio.ORIGINAL) losslessFastCut = false
                        }
                    }
                }
                if (cutAspectCrop != ConverterAspectRatio.ORIGINAL) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ConvMiniChip(if (isEn) "Center Crop" else "חיתוך מלא", !cutBlurBgFit, ConvAmber) { cutBlurBgFit = false }
                        ConvMiniChip(if (isEn) "Blur BG Fit (Reels)" else "רקע מטושטש (Reels)", cutBlurBgFit, ConvPink) { cutBlurBgFit = true }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    ConverterVideoColorFx.entries.forEach { fx ->
                        ConvMiniChip(if (isEn) fx.labelEn else fx.labelHe, cutColorFx == fx, ConvPink) {
                            cutColorFx = fx; if (fx != ConverterVideoColorFx.NONE) losslessFastCut = false
                        }
                    }
                }
            }

            // Target format strip
            Text(if (isEn) "Output Format:" else "פורמט קובץ הפלט:", color = Color(0xFF94A3B8), fontSize = 10.sp)
            if (exportingAsVideo) {
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(ConverterVideoFormat.MP4, ConverterVideoFormat.MKV, ConverterVideoFormat.MOV, ConverterVideoFormat.WEBM, ConverterVideoFormat.GIF).forEach { fmt ->
                        ConvMiniChip(fmt.label, targetVideoFmt == fmt, ConvCyan) { targetVideoFmt = fmt }
                    }
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(ConverterAudioFormat.MP3, ConverterAudioFormat.M4A, ConverterAudioFormat.WAV, ConverterAudioFormat.FLAC, ConverterAudioFormat.OGG, ConverterAudioFormat.OPUS, ConverterAudioFormat.M4R).forEach { fmt ->
                        ConvMiniChip(fmt.label, targetAudioFmt == fmt, ConvEmerald) { targetAudioFmt = fmt }
                    }
                }
                ConvMiniChip(if (isEn) "Keep Cover Art & Song Tags ✓" else "שמור תמונת שיר ופרטי שיר מקוריים ✓", preserveMetadata, ConvEmerald) { preserveMetadata = !preserveMetadata }
            }
        }

        // --- 8. Primary Pro Export Button ---
        val exportingAsVideo = activeItem.isVideo && !extractAudioOnly
        val outFmtLbl = if (exportingAsVideo) targetVideoFmt.label else targetAudioFmt.label
        val canExport = !ui.isRunning && when (cutterMode) {
            ProCutterMode.TRIM_KEEP -> endSec > startSec + 0.1f
            ProCutterMode.CUT_MIDDLE -> rawOutSec > 0.2f
            ProCutterMode.SPLIT_CLIPS -> activeOrderedClips.isNotEmpty()
        }
        val btnText = when (cutterMode) {
            ProCutterMode.TRIM_KEEP -> if (isEn) "Cut & Save (${formatConvPreciseTime(effectiveOutputSec)}) • $outFmtLbl"
            else "✂ חתוך ושמור קטע (${formatConvPreciseTime(effectiveOutputSec)}) • $outFmtLbl"
            ProCutterMode.CUT_MIDDLE -> if (isEn) "Remove Middle & Export (${formatConvPreciseTime(effectiveOutputSec)}) • $outFmtLbl"
            else "✂ מחק אמצע ושמור (${formatConvPreciseTime(effectiveOutputSec)}) • $outFmtLbl"
            ProCutterMode.SPLIT_CLIPS -> if (exportSeparateClips) {
                if (isEn) "Export ${activeOrderedClips.size} Separate Clips • $outFmtLbl" else "✂ ייצא ${activeOrderedClips.size} קטעים נפרדים • $outFmtLbl"
            } else {
                if (isEn) "Merge ${activeOrderedClips.size} Clips (${formatConvPreciseTime(effectiveOutputSec)}) • $outFmtLbl"
                else "✂ אחד ${activeOrderedClips.size} קטעים (${formatConvPreciseTime(effectiveOutputSec)}) • $outFmtLbl"
            }
        }
        Button(
            onClick = {
                exoPlayer.pause()
                controller.startProCutExport(
                    item = activeItem,
                    req = ProCutterExportRequest(
                        mode = cutterMode,
                        startSec = startSec,
                        endSec = endSec,
                        splitPointsSec = splitPoints,
                        keptClipIndices = keptClipIndices,
                        orderedClipIndices = activeOrderedClips,
                        crossfadeClipsSec = crossfadeClipsSec,
                        exportSeparateClips = exportSeparateClips,
                        losslessFastCut = losslessFastCut,
                        extractAudioOnly = extractAudioOnly,
                        volumeMultiplier = cutVolumeMult,
                        speedFactor = cutSpeedFactor,
                        pitchSemitones = cutPitchSemitones,
                        normalizeLoudness = cutNormalizeLoudness,
                        muteVideoAudio = cutMuteVideoAudio,
                        reverseClip = reverseCut,
                        videoRotateDeg = cutRotateDeg,
                        videoFlipH = cutFlipH,
                        videoFlipV = cutFlipV,
                        videoAspectCrop = cutAspectCrop,
                        videoBlurBgFit = cutBlurBgFit,
                        videoColorFx = cutColorFx,
                        videoFadeSync = cutVideoFadeSync,
                        audioFormat = targetAudioFmt,
                        videoFormat = targetVideoFmt,
                        fadeInSec = fadeInSec,
                        fadeOutSec = fadeOutSec,
                        preserveMetadataAndCover = preserveMetadata
                    )
                )
            },
            enabled = canExport,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = when (cutterMode) {
                    ProCutterMode.TRIM_KEEP -> ConvEmerald
                    ProCutterMode.CUT_MIDDLE -> ConvPink
                    ProCutterMode.SPLIT_CLIPS -> ConvAmber
                },
                contentColor = if (cutterMode == ProCutterMode.CUT_MIDDLE) Color.White else Color.Black
            )
        ) {
            Icon(Icons.Rounded.ContentCut, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(btnText, fontSize = 13.5.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun CutterFeatureBadge(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, shape = RoundedCornerShape(12.dp), color = ConvCard, border = BorderStroke(1.dp, color.copy(alpha = 0.45f))) {
        Column(modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
            Text(label, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun ConvNudgePill(label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(7.dp), color = Color(0xFF151E30), border = BorderStroke(1.dp, ConvBorder)) {
        Text(text = label, color = Color(0xFFCBD5E1), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp))
    }
}

@Composable
private fun PrecisionTimeNudgeCard(label: String, sec: Float, accent: Color, onNudge: (Float) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(ConvCard).border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.Black)
        Text("\u2066${formatConvPreciseTime(sec)}\u2069", color = Color.White, fontSize = 15.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black)
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            ConvNudgePill("-1") { onNudge(-1f) }
            ConvNudgePill("-.1") { onNudge(-0.1f) }
            ConvNudgePill("+.1") { onNudge(0.1f) }
            ConvNudgePill("+1") { onNudge(1f) }
        }
    }
}

private enum class TimelineDragTarget { NONE, START_HANDLE, END_HANDLE, SELECTION_WINDOW, PLAYHEAD }

@Composable
private fun ProInteractiveTimeline(
    durationSec: Float,
    startSec: Float,
    endSec: Float,
    playheadSec: Float,
    mode: ProCutterMode,
    zoomLevel: Float,
    waveformPeaks: List<Float>,
    videoThumbnails: List<Bitmap>,
    splitPointsSec: List<Float>,
    keptClipIndices: Set<Int>,
    markerPointsSec: List<Float> = emptyList(),
    fadeInSec: Float = 0f,
    fadeOutSec: Float = 0f,
    autoFollowPlayhead: Boolean = false,
    onDragStartCapture: () -> Unit = {},
    onStartChange: (Float) -> Unit,
    onEndChange: (Float) -> Unit,
    onWindowSlide: (Float, Float) -> Unit = { _, _ -> },
    onPlayheadScrub: (Float) -> Unit,
    compactMode: Boolean = false
) {
    val safeDur = durationSec.coerceAtLeast(0.5f)
    val density = LocalDensity.current
    val hScrollState = rememberScrollState()
    var viewportWidthPx by remember { mutableIntStateOf(800) }
    var activeDrag by remember { mutableStateOf(TimelineDragTarget.NONE) }

    val latestStart by rememberUpdatedState(startSec)
    val latestEnd by rememberUpdatedState(endSec)
    val latestPlayhead by rememberUpdatedState(playheadSec)
    val latestDur by rememberUpdatedState(safeDur)
    val latestMode by rememberUpdatedState(mode)

    val handleWdp = if (compactMode) 16.dp else 18.dp
    val handleWpx = with(density) { handleWdp.toPx() }
    val stripHeight = if (compactMode) 68.dp else 98.dp
    val contentWidthPx = viewportWidthPx.coerceAtLeast(300) * zoomLevel
    val contentWidthDp = with(density) { contentWidthPx.toDp() }

    // Smooth auto-follow horizontal scroll when zoomed in during playback!
    LaunchedEffect(playheadSec, zoomLevel, autoFollowPlayhead) {
        if (autoFollowPlayhead && zoomLevel > 1.05f && activeDrag == TimelineDragTarget.NONE) {
            val targetPx = ((playheadSec / safeDur) * contentWidthPx - viewportWidthPx * 0.45f).roundToInt().coerceIn(0, hScrollState.maxValue)
            if (abs(hScrollState.value - targetPx) > 24) {
                hScrollState.scrollTo(targetPx)
            }
        }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { if (it.width > 0) viewportWidthPx = it.width },
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (activeDrag != TimelineDragTarget.NONE) {
                val badgeTxt = when (activeDrag) {
                    TimelineDragTarget.START_HANDLE -> "IN  ${formatConvPreciseTime(startSec)}"
                    TimelineDragTarget.END_HANDLE -> "OUT  ${formatConvPreciseTime(endSec)}"
                    TimelineDragTarget.SELECTION_WINDOW -> "${formatConvPreciseTime(startSec)} ↔ ${formatConvPreciseTime(endSec)}"
                    TimelineDragTarget.PLAYHEAD -> "PLAY  ${formatConvPreciseTime(playheadSec)}"
                    TimelineDragTarget.NONE -> ""
                }
                val badgeCol = when (activeDrag) {
                    TimelineDragTarget.START_HANDLE, TimelineDragTarget.SELECTION_WINDOW -> if (mode == ProCutterMode.CUT_MIDDLE) ConvRed else ConvEmerald
                    TimelineDragTarget.END_HANDLE -> if (mode == ProCutterMode.CUT_MIDDLE) ConvRed else ConvCyan
                    else -> Color.White
                }
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Surface(color = Color(0xFF0A1220), border = BorderStroke(1.2.dp, badgeCol), shape = RoundedCornerShape(8.dp)) {
                        Text(badgeTxt, color = badgeCol, fontSize = 11.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(hScrollState, enabled = zoomLevel > 1.05f && activeDrag == TimelineDragTarget.NONE)
            ) {
                Column(modifier = Modifier.width(contentWidthDp)) {
                    val tickCount = (6 * zoomLevel.toInt()).coerceIn(6, 40)
                    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = handleWdp), horizontalArrangement = Arrangement.SpaceBetween) {
                        for (i in 0..tickCount) {
                            val t = (i.toFloat() / tickCount.toFloat()) * safeDur
                            if (i % max(1, tickCount / (5 * zoomLevel.toInt()).coerceAtLeast(4)) == 0 || i == tickCount) {
                                Text(formatConvRulerTime(t), color = Color(0xFF7B8FA8), fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                            }
                        }
                    }

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(stripHeight)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF090F1A))
                            .border(1.dp, ConvBorder, RoundedCornerShape(10.dp))
                            .pointerInput(zoomLevel, safeDur) {
                                detectTapGestures { offset ->
                                    val usableW = (size.width - handleWpx * 2f).coerceAtLeast(1f)
                                    val frac = ((offset.x - handleWpx) / usableW).coerceIn(0f, 1f)
                                    onPlayheadScrub(frac * latestDur)
                                }
                            }
                            .pointerInput(zoomLevel, safeDur) {
                                detectHorizontalDragGestures(
                                    onDragStart = { startOffset ->
                                        val usableW = (size.width - handleWpx * 2f).coerceAtLeast(1f)
                                        val startX = handleWpx + (latestStart / latestDur) * usableW
                                        val endX = handleWpx + (latestEnd / latestDur) * usableW
                                        val grabRadius = handleWpx * 1.85f

                                        activeDrag = if (latestMode == ProCutterMode.SPLIT_CLIPS) {
                                            TimelineDragTarget.PLAYHEAD
                                        } else {
                                            val dStart = abs(startOffset.x - startX)
                                            val dEnd = abs(startOffset.x - endX)
                                            val windowWidth = endX - startX
                                            val isInsideWindow = startOffset.x > (startX + grabRadius) && startOffset.x < (endX - grabRadius) &&
                                                windowWidth < usableW * 0.96f && startOffset.y < size.height * 0.36f
                                            when {
                                                dStart <= grabRadius && dStart <= dEnd -> TimelineDragTarget.START_HANDLE
                                                dEnd <= grabRadius -> TimelineDragTarget.END_HANDLE
                                                isInsideWindow -> TimelineDragTarget.SELECTION_WINDOW
                                                else -> TimelineDragTarget.PLAYHEAD
                                            }
                                        }
                                        if (activeDrag != TimelineDragTarget.PLAYHEAD) onDragStartCapture()
                                        if (activeDrag == TimelineDragTarget.PLAYHEAD) {
                                            val frac = ((startOffset.x - handleWpx) / usableW).coerceIn(0f, 1f)
                                            onPlayheadScrub(frac * latestDur)
                                        }
                                    },
                                    onDragEnd = { activeDrag = TimelineDragTarget.NONE },
                                    onDragCancel = { activeDrag = TimelineDragTarget.NONE },
                                    onHorizontalDrag = { change, dragAmount ->
                                        change.consume()
                                        val usableW = (size.width - handleWpx * 2f).coerceAtLeast(1f)
                                        val deltaSec = (dragAmount / usableW) * latestDur
                                        when (activeDrag) {
                                            TimelineDragTarget.START_HANDLE -> {
                                                val minGap = min(0.2f, latestDur * 0.1f)
                                                onStartChange((latestStart + deltaSec).coerceIn(0f, (latestEnd - minGap).coerceAtLeast(0f)))
                                            }
                                            TimelineDragTarget.END_HANDLE -> {
                                                val minGap = min(0.2f, latestDur * 0.1f)
                                                onEndChange((latestEnd + deltaSec).coerceIn((latestStart + minGap).coerceAtMost(latestDur), latestDur))
                                            }
                                            TimelineDragTarget.SELECTION_WINDOW -> {
                                                val span = (latestEnd - latestStart).coerceAtLeast(0.2f)
                                                val newIn = (latestStart + deltaSec).coerceIn(0f, (latestDur - span).coerceAtLeast(0f))
                                                onWindowSlide(newIn, (newIn + span).coerceAtMost(latestDur))
                                            }
                                            TimelineDragTarget.PLAYHEAD -> {
                                                onPlayheadScrub((latestPlayhead + deltaSec).coerceIn(0f, latestDur))
                                            }
                                            TimelineDragTarget.NONE -> Unit
                                        }
                                    }
                                )
                            }
                    ) {
                        val w = size.width
                        val h = size.height
                        val usableW = (w - handleWpx * 2f).coerceAtLeast(1f)
                        val startX = handleWpx + (startSec / safeDur).coerceIn(0f, 1f) * usableW
                        val endX = handleWpx + (endSec / safeDur).coerceIn(0f, 1f) * usableW
                        val playX = handleWpx + (playheadSec / safeDur).coerceIn(0f, 1f) * usableW

                        // A. Video Filmstrip
                        val hasFilmstrip = videoThumbnails.isNotEmpty()
                        val filmH = if (hasFilmstrip) (h * 0.65f) else 0f
                        if (hasFilmstrip) {
                            val tileW = usableW / videoThumbnails.size.toFloat()
                            videoThumbnails.forEachIndexed { idx, bmp ->
                                val left = (handleWpx + idx * tileW).toInt()
                                val dstW = (tileW + 1f).toInt().coerceAtLeast(1)
                                drawImage(image = bmp.asImageBitmap(), dstOffset = IntOffset(left, 0), dstSize = IntSize(dstW, filmH.toInt().coerceAtLeast(1)))
                            }
                            drawRect(Color(0xFF0A111E), Offset(handleWpx, filmH), Size(usableW, h - filmH))
                        }

                        // B. Decoded Audio Waveform
                        val waveTop = if (hasFilmstrip) filmH + 2f else 8f
                        val waveH = (h - waveTop - 6f).coerceAtLeast(12f)
                        val waveMidY = waveTop + waveH * 0.5f
                        val bars = if (waveformPeaks.isNotEmpty()) waveformPeaks else List(80) { 0.35f }
                        val barStep = usableW / bars.size.toFloat()
                        val barW = (barStep * 0.62f).coerceIn(1.5f, 5.5f)

                        bars.forEachIndexed { idx, amp ->
                            val bx = handleWpx + (idx + 0.5f) * barStep
                            val halfBar = (amp.coerceIn(0.08f, 1f) * (waveH * 0.46f))
                            val barColor = when (mode) {
                                ProCutterMode.TRIM_KEEP -> when {
                                    bx < startX || bx > endX -> Color(0xFF33445C)
                                    bx <= playX -> ConvCyan
                                    else -> ConvEmerald
                                }
                                ProCutterMode.CUT_MIDDLE -> when {
                                    bx in startX..endX -> ConvRed.copy(alpha = 0.72f)
                                    bx <= playX -> ConvCyan
                                    else -> ConvEmerald
                                }
                                ProCutterMode.SPLIT_CLIPS -> {
                                    val barSec = ((idx + 0.5f) / bars.size.toFloat()) * safeDur
                                    val pts = splitPointsSec.filter { it > 0.2f && it < safeDur - 0.2f }.sorted()
                                    val segIdx = pts.count { it <= barSec }
                                    val kept = keptClipIndices.isEmpty() || segIdx in keptClipIndices
                                    if (!kept) ConvRed.copy(alpha = 0.45f) else if (bx <= playX) ConvCyan else ConvEmerald
                                }
                            }
                            drawLine(barColor, Offset(bx, waveMidY - halfBar), Offset(bx, waveMidY + halfBar), barW, StrokeCap.Round)
                        }

                        // C. Visual Fade-In / Fade-Out Sloped Triangles on Selection!
                        if (mode == ProCutterMode.TRIM_KEEP) {
                            if (fadeInSec > 0.08f) {
                                val fadeInW = ((fadeInSec / safeDur) * usableW).coerceAtMost((endX - startX) * 0.45f)
                                if (fadeInW > 4f) {
                                    val fiPath = Path().apply {
                                        moveTo(startX, h)
                                        lineTo(startX, 4f)
                                        lineTo(startX + fadeInW, 4f)
                                        close()
                                    }
                                    drawPath(fiPath, color = ConvViolet.copy(alpha = 0.34f))
                                    drawLine(ConvViolet, Offset(startX, h - 4f), Offset(startX + fadeInW, 4f), 2.5f)
                                }
                            }
                            if (fadeOutSec > 0.08f) {
                                val fadeOutW = ((fadeOutSec / safeDur) * usableW).coerceAtMost((endX - startX) * 0.45f)
                                if (fadeOutW > 4f) {
                                    val foPath = Path().apply {
                                        moveTo(endX, h)
                                        lineTo(endX, 4f)
                                        lineTo(endX - fadeOutW, 4f)
                                        close()
                                    }
                                    drawPath(foPath, color = ConvViolet.copy(alpha = 0.34f))
                                    drawLine(ConvViolet, Offset(endX - fadeOutW, 4f), Offset(endX, h - 4f), 2.5f)
                                }
                            }
                        }

                        // D. Mode Overlays & Handles
                        when (mode) {
                            ProCutterMode.TRIM_KEEP -> {
                                if (startX > handleWpx) drawRect(Color(0xB3050810), Offset(handleWpx, 0f), Size(startX - handleWpx, h))
                                if (endX < w - handleWpx) drawRect(Color(0xB3050810), Offset(endX, 0f), Size((w - handleWpx) - endX, h))
                                // Top grab rail (thicker so user knows they can slide the whole selection window!)
                                drawRect(ConvEmerald, Offset(startX, 0f), Size((endX - startX).coerceAtLeast(1f), 5.5f))
                                drawRect(ConvEmerald, Offset(startX, h - 4f), Size((endX - startX).coerceAtLeast(1f), 4f))

                                drawRoundRect(ConvEmerald, Offset(startX - handleWpx, 0f), Size(handleWpx, h), CornerRadius(8f, 8f))
                                val lgx = startX - handleWpx * 0.5f
                                drawLine(Color.Black, Offset(lgx - 2.2f, h * 0.34f), Offset(lgx - 2.2f, h * 0.66f), 2f, StrokeCap.Round)
                                drawLine(Color.Black, Offset(lgx + 2.2f, h * 0.34f), Offset(lgx + 2.2f, h * 0.66f), 2f, StrokeCap.Round)

                                drawRoundRect(ConvCyan, Offset(endX, 0f), Size(handleWpx, h), CornerRadius(8f, 8f))
                                val rgx = endX + handleWpx * 0.5f
                                drawLine(Color.Black, Offset(rgx - 2.2f, h * 0.34f), Offset(rgx - 2.2f, h * 0.66f), 2f, StrokeCap.Round)
                                drawLine(Color.Black, Offset(rgx + 2.2f, h * 0.34f), Offset(rgx + 2.2f, h * 0.66f), 2f, StrokeCap.Round)
                            }
                            ProCutterMode.CUT_MIDDLE -> {
                                drawRect(ConvEmerald, Offset(handleWpx, 0f), Size((startX - handleWpx).coerceAtLeast(0f), 3.5f))
                                drawRect(ConvEmerald, Offset(endX, 0f), Size(((w - handleWpx) - endX).coerceAtLeast(0f), 3.5f))
                                val midW = (endX - startX).coerceAtLeast(1f)
                                drawRect(ConvRed.copy(alpha = 0.34f), Offset(startX, 0f), Size(midW, h))
                                drawRect(ConvRed, Offset(startX, 0f), Size(midW, 5f))
                                drawRect(ConvRed, Offset(startX, h - 4f), Size(midW, 4f))
                                var hx = startX
                                while (hx < endX) {
                                    val x2 = (hx + 16f).coerceAtMost(endX)
                                    drawLine(ConvRed.copy(alpha = 0.45f), Offset(hx, h), Offset(x2, 0f), 1.6f)
                                    hx += 18f
                                }
                                drawRoundRect(ConvRed, Offset(startX - handleWpx, 0f), Size(handleWpx, h), CornerRadius(8f, 8f))
                                drawRoundRect(ConvRed, Offset(endX, 0f), Size(handleWpx, h), CornerRadius(8f, 8f))
                                val lgx = startX - handleWpx * 0.5f; val rgx = endX + handleWpx * 0.5f
                                drawLine(Color.White, Offset(lgx, h * 0.32f), Offset(lgx, h * 0.68f), 2.5f, StrokeCap.Round)
                                drawLine(Color.White, Offset(rgx, h * 0.32f), Offset(rgx, h * 0.68f), 2.5f, StrokeCap.Round)
                            }
                            ProCutterMode.SPLIT_CLIPS -> {
                                val pts = splitPointsSec.filter { it > 0.2f && it < safeDur - 0.2f }.sorted()
                                val bounds = listOf(0f) + pts + listOf(safeDur)
                                for (i in 0 until bounds.size - 1) {
                                    val bx1 = handleWpx + (bounds[i] / safeDur) * usableW
                                    val bx2 = handleWpx + (bounds[i + 1] / safeDur) * usableW
                                    val kept = keptClipIndices.isEmpty() || i in keptClipIndices
                                    if (!kept) {
                                        drawRect(Color(0x991E050A), Offset(bx1, 0f), Size((bx2 - bx1).coerceAtLeast(1f), h))
                                        drawRect(ConvRed, Offset(bx1, 0f), Size((bx2 - bx1).coerceAtLeast(1f), 3.5f))
                                    } else {
                                        drawRect(ConvEmerald, Offset(bx1, 0f), Size((bx2 - bx1).coerceAtLeast(1f), 3.5f))
                                    }
                                }
                                pts.forEach { pt ->
                                    val px = handleWpx + (pt / safeDur) * usableW
                                    drawLine(ConvAmber, Offset(px, 0f), Offset(px, h), strokeWidth = 3f)
                                    drawCircle(ConvAmber, radius = 5.5f, center = Offset(px, 7f))
                                }
                            }
                        }

                        // D2. Chapter / Bookmark Markers
                        markerPointsSec.forEach { mk ->
                            val mx = handleWpx + (mk / safeDur).coerceIn(0f, 1f) * usableW
                            drawLine(ConvViolet.copy(alpha = 0.85f), Offset(mx, 0f), Offset(mx, h), strokeWidth = 2f)
                            val diamond = Path().apply {
                                moveTo(mx, 2f)
                                lineTo(mx + 6f, 9f)
                                lineTo(mx, 16f)
                                lineTo(mx - 6f, 9f)
                                close()
                            }
                            drawPath(diamond, color = ConvPink)
                        }

                        // E. Live Playhead Needle
                        drawLine(Color.White, Offset(playX, 0f), Offset(playX, h), strokeWidth = 2.6f)
                        val capPath = Path().apply {
                            moveTo(playX - 7f, 0f); lineTo(playX + 7f, 0f); lineTo(playX, 11f); close()
                        }
                        drawPath(capPath, color = Color.White)
                    }
                }
            }
        }
    }
}

// =========================================================================
// 11. חותך מיני ויזואלי מוטמע בתוך לשוניות ההמרה (מחליף את שדות הטקסט הישנים!)
// =========================================================================

@Composable
private fun TrimSecondsRow(
    enabled: Boolean,
    startSec: Float,
    endSec: Float,
    isEn: Boolean,
    mediaItem: ConverterInputFile? = null,
    timelinePreview: MediaTimelinePreview? = null,
    onOpenProCutter: () -> Unit = {},
    onToggle: (Boolean) -> Unit,
    onStartChange: (Float) -> Unit,
    onEndChange: (Float) -> Unit
) {
    val durSec = ((mediaItem?.durationMs ?: 60_000L) / 1000f).coerceAtLeast(1f)
    val effEnd = if (endSec <= startSec + 0.1f) durSec else endSec.coerceIn(startSec + 0.1f, durSec)
    val preview = timelinePreview?.takeIf { mediaItem != null && it.uriString == mediaItem.uri.toString() }

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.ContentCut, null, tint = ConvEmerald, modifier = Modifier.size(16.dp))
                Text(if (isEn) "Visual Timeline Trim" else "חיתוך ויזואלי על ציר זמן", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
        if (enabled) {
            ProInteractiveTimeline(
                durationSec = durSec,
                startSec = startSec.coerceIn(0f, (effEnd - 0.1f).coerceAtLeast(0f)),
                endSec = effEnd,
                playheadSec = startSec.coerceIn(0f, durSec),
                mode = ProCutterMode.TRIM_KEEP,
                zoomLevel = 1f,
                waveformPeaks = preview?.waveformPeaks.orEmpty(),
                videoThumbnails = preview?.videoThumbnails.orEmpty(),
                splitPointsSec = emptyList(),
                keptClipIndices = emptySet(),
                onStartChange = { onStartChange(it) },
                onEndChange = { onEndChange(it) },
                onPlayheadScrub = { },
                compactMode = true
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ConvNudgePill("-0.5") { onStartChange((startSec - 0.5f).coerceAtLeast(0f)) }
                    Text("\u2066${formatConvPreciseTime(startSec)}\u2069", color = ConvEmerald, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    ConvNudgePill("+0.5") { onStartChange((startSec + 0.5f).coerceAtMost((effEnd - 0.2f).coerceAtLeast(0f))) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    ConvNudgePill("-0.5") { onEndChange((effEnd - 0.5f).coerceAtLeast(startSec + 0.2f)) }
                    Text("\u2066${formatConvPreciseTime(effEnd)}\u2069", color = ConvCyan, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                    ConvNudgePill("+0.5") { onEndChange((effEnd + 0.5f).coerceAtMost(durSec)) }
                }
            }
            OutlinedButton(
                onClick = onOpenProCutter,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 6.dp),
                shape = RoundedCornerShape(9.dp)
            ) {
                Icon(Icons.Rounded.ContentCut, null, tint = ConvPink, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (isEn) "Open Full Pro Cutter (Live Player, Zoom, Cut Middle & Split)"
                    else "פתח בחותך הפרו (תצוגה חיה, זום 8x, מחיקת אמצע ופיצול)",
                    color = Color.White,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun formatConvPreciseTime(sec: Float): String {
    val safe = sec.coerceAtLeast(0f)
    val totalTenths = (safe * 10f).roundToInt()
    val tenths = totalTenths % 10
    val totalSec = totalTenths / 10
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) String.format(java.util.Locale.US, "%d:%02d:%02d.%d", h, m, s, tenths)
    else String.format(java.util.Locale.US, "%02d:%02d.%d", m, s, tenths)
}

private fun formatConvRulerTime(sec: Float): String {
    val sInt = sec.roundToInt().coerceAtLeast(0)
    val m = sInt / 60
    val s = sInt % 60
    return String.format(java.util.Locale.US, "%02d:%02d", m, s)
}

private fun formatConvDuration(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val h = sec / 3600L
    val m = (sec % 3600L) / 60L
    val s = sec % 60L
    return if (h > 0L) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}

private fun formatConvSize(bytes: Long): String {
    return when {
        bytes >= 1024L * 1024L * 1024L -> String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024L -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> "${bytes / 1024L} KB"
        else -> "$bytes B"
    }
}
