package com.sonify.app

import android.net.Uri
import android.view.WindowManager
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    AUDIO("אודיו / חילוץ", "Audio / Extract"),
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
                        text = if (isEn) "Video ↔ Audio • 22 Formats • Waveform Video • Compressor • Merge"
                        else "וידאו ⇄ אודיו • 22 פורמטים • גל קול לוידאו • דחיסה • מיזוג",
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
                        ConverterTab.AUDIO_TO_VIDEO -> ConvViolet
                        ConverterTab.VIDEO -> ConvCyan
                        ConverterTab.STUDIO_TOOLS -> ConvAmber
                        ConverterTab.HISTORY -> ConvPink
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
                            isEn = isEn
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

                // Trim Controls
                TrimSecondsRow(
                    enabled = settings.trimEnabled,
                    startSec = settings.trimStartSec,
                    endSec = settings.trimEndSec,
                    isEn = isEn,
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
                TrimSecondsRow(settings.trimEnabled, settings.trimStartSec, settings.trimEndSec, isEn,
                    { onSettingsChange(settings.copy(trimEnabled = it)) },
                    { onSettingsChange(settings.copy(trimStartSec = it)) },
                    { onSettingsChange(settings.copy(trimEndSec = it)) }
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

                    TrimSecondsRow(settings.trimEnabled, settings.trimStartSec, settings.trimEndSec, isEn,
                        { onSettingsChange(settings.copy(trimEnabled = it)) },
                        { onSettingsChange(settings.copy(trimStartSec = it)) },
                        { onSettingsChange(settings.copy(trimEndSec = it)) }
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

@Composable
private fun TrimSecondsRow(
    enabled: Boolean,
    startSec: Float,
    endSec: Float,
    isEn: Boolean,
    onToggle: (Boolean) -> Unit,
    onStartChange: (Float) -> Unit,
    onEndChange: (Float) -> Unit
) {
    var startTxt by remember(startSec) { mutableStateOf(if (startSec <= 0f) "0" else startSec.roundToInt().toString()) }
    var endTxt by remember(endSec) { mutableStateOf(if (endSec <= 0f) "" else endSec.roundToInt().toString()) }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (isEn) "Trim Start / End (Seconds)" else "חיתוך מדויק (התחלה / סיום בשניות)", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
        if (enabled) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = startTxt,
                    onValueChange = { startTxt = it; onStartChange(it.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f) },
                    label = { Text(if (isEn) "Start (s)" else "התחלה (שנ')", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = endTxt,
                    onValueChange = { endTxt = it; onEndChange(it.toFloatOrNull()?.coerceAtLeast(0f) ?: 0f) },
                    label = { Text(if (isEn) "End (s, 0=Full)" else "סיום (שנ', 0=סוף)", fontSize = 10.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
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
