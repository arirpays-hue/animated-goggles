package com.sonify.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val PtSurface = Color(0xFF101724)
private val PtCard = Color(0xFF161F30)
private val PtBorder = Color(0xFF27344D)
private val PtCyan = Color(0xFF00E5FF)
private val PtEmerald = Color(0xFF22C55E)
private val PtViolet = Color(0xFFA855F7)
private val PtAmber = Color(0xFFFFB020)
private val PtRed = Color(0xFFFF3B30)
private val PtPink = Color(0xFFFF2E93)

@Composable
fun ProToolsHubTabContent(
    ui: ConverterUiState,
    controller: SonifyMediaConverterController,
    onPickMedia: () -> Unit,
    isEn: Boolean,
    onOpenCapCutStudio: () -> Unit = {}
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(ProToolCategory.ALL) }
    var activeTool by remember { mutableStateOf<ProToolId?>(null) }

    val filteredTools = remember(searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        ProToolId.entries.filter { tool ->
            val catOk = selectedCategory == ProToolCategory.ALL || tool.category == selectedCategory
            val qOk = q.isEmpty() ||
                tool.titleHe.lowercase().contains(q) ||
                tool.titleEn.lowercase().contains(q) ||
                tool.descHe.lowercase().contains(q) ||
                tool.descEn.lowercase().contains(q) ||
                tool.badge.lowercase().contains(q)
            catOk && qOk
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Quick Active File Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(PtCard)
                .border(1.dp, PtBorder, RoundedCornerShape(12.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Icons.Rounded.AutoFixHigh, null, tint = PtViolet, modifier = Modifier.size(18.dp))
            Column(modifier = Modifier.weight(1f)) {
                val cur = ui.inputQueue.firstOrNull()
                Text(
                    text = if (cur != null) "\u2066${cur.displayName}\u2069" else (if (isEn) "80 Pro Studio, CapCut & Android 17 Tools" else "80 כלי עריכה, CapCut, וידאו←אודיו ואנדרואיד 17"),
                    color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (cur != null) (if (isEn) "${ui.inputQueue.size} file(s) ready • Tap any tool below" else "${ui.inputQueue.size} קבצים מוכנים • לחץ על כל כלי למטה")
                    else (if (isEn) "Pick video/audio above, or tap Image/PDF tools directly" else "בחר וידאו/אודיו כאן, או הפעל ישירות כלי תמונות ו-PDF"),
                    color = Color(0xFF8FA2BC), fontSize = 9.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                onClick = onPickMedia,
                shape = RoundedCornerShape(8.dp),
                color = PtViolet.copy(alpha = 0.24f),
                border = BorderStroke(1.dp, PtViolet)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(if (isEn) "File" else "בחר קובץ", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Search Box
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text(if (isEn) "Search 80 tools (Video→Audio, CapCut, Velocity, Chroma, CutBG...)" else "חפש בין 80 כלים (וידאו לאודיו, CapCut, מסך ירוק, מהירות, רקע...)", fontSize = 11.sp) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = PtCyan, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(22.dp)) {
                        Icon(Icons.Rounded.Close, null, tint = Color(0xFF94A3B8), modifier = Modifier.size(16.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )

        // Category Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ProToolCategory.entries.forEach { cat ->
                val sel = selectedCategory == cat
                val col = categoryAccent(cat)
                Surface(
                    onClick = { selectedCategory = cat },
                    shape = RoundedCornerShape(9.dp),
                    color = if (sel) col.copy(alpha = 0.28f) else PtCard,
                    border = BorderStroke(1.2.dp, if (sel) col else PtBorder)
                ) {
                    Text(
                        text = if (isEn) cat.labelEn else cat.labelHe,
                        color = if (sel) Color.White else Color(0xFF94A3B8),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 2-Column Clean Studio Grid of All Tools
        filteredTools.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { tool ->
                    val acc = categoryAccent(tool.category)
                    Surface(
                        onClick = { if (tool == ProToolId.UTIL_OPEN_CAPCUT_STUDIO) onOpenCapCutStudio() else activeTool = tool },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(13.dp),
                        color = PtCard,
                        border = BorderStroke(1.dp, acc.copy(alpha = 0.38f))
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(acc.copy(alpha = 0.20f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(toolIcon(tool), null, tint = acc, modifier = Modifier.size(18.dp))
                                }
                                Surface(
                                    color = acc.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(5.dp)
                                ) {
                                    Text(
                                        text = tool.badge,
                                        color = acc,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.Black,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                    )
                                }
                            }
                            Text(
                                text = if (isEn) tool.titleEn else tool.titleHe,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isEn) tool.descEn else tool.descHe,
                                color = Color(0xFF94A3B8),
                                fontSize = 9.5.sp,
                                maxLines = 2,
                                lineHeight = 12.5.sp,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    activeTool?.let { tool ->
        ProToolWorkstationDialog(
            tool = tool,
            ui = ui,
            controller = controller,
            onPickPrimaryMedia = onPickMedia,
            isEn = isEn,
            onDismiss = { activeTool = null }
        )
    }
}

@Composable
private fun ProToolWorkstationDialog(
    tool: ProToolId,
    ui: ConverterUiState,
    controller: SonifyMediaConverterController,
    onPickPrimaryMedia: () -> Unit,
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val activeItem = ui.inputQueue.firstOrNull()
    val secondItem = ui.inputQueue.getOrNull(1)
    val accent = categoryAccent(tool.category)

    // Tool-specific interactive states
    var pitchSemitones by remember(tool) { mutableFloatStateOf(0f) }
    var tempoFactor by remember(tool) { mutableFloatStateOf(1.0f) }
    var silenceDb by remember(tool) { mutableFloatStateOf(-35f) }
    var silenceMinSec by remember(tool) { mutableFloatStateOf(0.5f) }
    var boostDb by remember(tool) { mutableFloatStateOf(8f) }
    var eqBass by remember(tool) { mutableFloatStateOf(4f) }
    var eqLowMid by remember(tool) { mutableFloatStateOf(0f) }
    var eqMid by remember(tool) { mutableFloatStateOf(0f) }
    var eqHighMid by remember(tool) { mutableFloatStateOf(2f) }
    var eqTreble by remember(tool) { mutableFloatStateOf(3f) }
    var reverbPreset by remember(tool) { mutableStateOf(ReverbRoomPreset.HALL) }
    var isolateVocals by remember(tool) { mutableStateOf(false) }
    var spatialSpeedHz by remember(tool) { mutableFloatStateOf(0.14f) }
    var loopReps by remember(tool) { mutableIntStateOf(3) }
    var autoSplitSec by remember(tool) { mutableIntStateOf(60) }
    var targetAudioFmt by remember(tool) { mutableStateOf(ConverterAudioFormat.MP3) }

    // ID3 Editor state
    var tagTitle by remember(tool, activeItem?.id) { mutableStateOf(activeItem?.detectedTitle.orEmpty()) }
    var tagArtist by remember(tool, activeItem?.id) { mutableStateOf(activeItem?.detectedArtist.orEmpty()) }
    var tagAlbum by remember(tool, activeItem?.id) { mutableStateOf(activeItem?.detectedAlbum.orEmpty()) }
    var tagGenre by remember(tool) { mutableStateOf("") }
    var tagYear by remember(tool) { mutableStateOf("") }
    var pickedExtraUri by remember(tool) { mutableStateOf<Uri?>(null) }
    var pickedImages by remember(tool) { mutableStateOf<List<Uri>>(emptyList()) }

    // Video Tool states
    var targetMb by remember(tool) { mutableFloatStateOf(15f) }
    var maxVidHeight by remember(tool) { mutableIntStateOf(720) }
    var wmText by remember(tool) { mutableStateOf("Sonify") }
    var wmPos by remember(tool) { mutableStateOf(WatermarkPosition.BOTTOM_RIGHT) }
    var wmOpacity by remember(tool) { mutableFloatStateOf(0.85f) }
    var wmSize by remember(tool) { mutableFloatStateOf(1.0f) }
    var boomerangMode by remember(tool) { mutableStateOf(true) }
    var splitMode by remember(tool) { mutableStateOf("HSTACK") }
    var blurRatio by remember(tool) { mutableStateOf(ConverterAspectRatio.RATIO_9_16) }
    var blurStrength by remember(tool) { mutableIntStateOf(18) }
    var secPerPhoto by remember(tool) { mutableFloatStateOf(3f) }
    var frameIntervalSec by remember(tool) { mutableFloatStateOf(2f) }
    var maxFrames by remember(tool) { mutableIntStateOf(10) }
    var vidSpeed by remember(tool) { mutableFloatStateOf(0.5f) }
    var gradeBright by remember(tool) { mutableFloatStateOf(0.05f) }
    var gradeContrast by remember(tool) { mutableFloatStateOf(1.12f) }
    var gradeSat by remember(tool) { mutableFloatStateOf(1.25f) }
    var gradeSharp by remember(tool) { mutableFloatStateOf(0.6f) }

    // Image & PDF Tool states
    var imgFmt by remember(tool) { mutableStateOf(ImageOutputFormat.JPG) }
    var imgQuality by remember(tool) { mutableIntStateOf(80) }
    var imgMaxDim by remember(tool) { mutableIntStateOf(1920) }
    var pdfTitle by remember(tool) { mutableStateOf("Sonify_Document") }
    var pdfAsPng by remember(tool) { mutableStateOf(true) }
    var collageLayout by remember(tool) { mutableStateOf("SQUARE") }
    var imgFx by remember(tool) { mutableStateOf(ImageFxFilter.GRAYSCALE) }
    var imgRot by remember(tool) { mutableIntStateOf(0) }
    var imgFlipH by remember(tool) { mutableStateOf(false) }
    var imgStamp by remember(tool) { mutableStateOf("") }
    var extractedPalette by remember(tool) { mutableStateOf<List<Pair<Int, String>>>(emptyList()) }
    var stickerWebp by remember(tool) { mutableStateOf(true) }
    var discordTargetMb by remember(tool) { mutableFloatStateOf(8f) }
    var bundleType by remember(tool) { mutableStateOf(if (activeItem?.isVideo == true) "VIDEO_TRIO" else "AUDIO_TRIO") }

    // New 36 Pro Tools states
    var viralAudioMode by remember(tool) { mutableStateOf("NIGHTCORE") }
    var subBassGain by remember(tool) { mutableFloatStateOf(9f) }
    var stereoMode by remember(tool) { mutableStateOf("WIDE") }
    var lufsTarget by remember(tool) { mutableIntStateOf(-14) }
    var voiceFxMode by remember(tool) { mutableStateOf("ROBOT") }
    var ringLenSec by remember(tool) { mutableFloatStateOf(30f) }
    var ringAutoPeak by remember(tool) { mutableStateOf(true) }
    var ringStartSec by remember(tool) { mutableFloatStateOf(0f) }
    var ringAsM4r by remember(tool) { mutableStateOf(false) }
    var analogMode by remember(tool) { mutableStateOf("VINYL") }
    var djCrossfadeSec by remember(tool) { mutableFloatStateOf(4f) }
    var channelSplitMode by remember(tool) { mutableStateOf("LEFT") }
    var waveStyleMode by remember(tool) { mutableStateOf("WAVE") }
    var waveColorHex by remember(tool) { mutableStateOf("0x00E5FF") }

    var targetFps by remember(tool) { mutableIntStateOf(60) }
    var cropAnchor by remember(tool) { mutableStateOf("CENTER") }
    var vidRotDeg by remember(tool) { mutableIntStateOf(90) }
    var vidFlipH by remember(tool) { mutableStateOf(false) }
    var vidFlipV by remember(tool) { mutableStateOf(false) }
    var kenBurnsMode by remember(tool) { mutableStateOf("ZOOM_IN") }
    var kenBurnsDurSec by remember(tool) { mutableFloatStateOf(8f) }
    var cinemaGrain by remember(tool) { mutableStateOf(true) }
    var creativeVfx by remember(tool) { mutableStateOf("VHS") }
    var privacyRegion by remember(tool) { mutableStateOf("CENTER") }
    var privacyPixelate by remember(tool) { mutableStateOf(false) }
    var hudRecLabel by remember(tool) { mutableStateOf("REC") }
    var hudDateText by remember(tool) { mutableStateOf("HD • 60FPS • SONIFY") }
    var freezeAtSec by remember(tool) { mutableFloatStateOf(3f) }
    var freezeHoldSec by remember(tool) { mutableFloatStateOf(3f) }
    var muteOnlyMode by remember(tool) { mutableStateOf(true) }
    var hdrVividBoost by remember(tool) { mutableStateOf(true) }

    var cutoutSens by remember(tool) { mutableFloatStateOf(0.55f) }
    var cutoutFeather by remember(tool) { mutableFloatStateOf(1.6f) }
    var cutoutBgMode by remember(tool) { mutableStateOf("TRANSPARENT") }
    var imgCropMode by remember(tool) { mutableStateOf("CIRCLE_PNG") }
    var imgPrivMode by remember(tool) { mutableStateOf("STORY_BLUR") }
    var polaroidDark by remember(tool) { mutableStateOf(false) }
    var memeTopText by remember(tool) { mutableStateOf("") }
    var memeBottomText by remember(tool) { mutableStateOf("") }
    var igGridCols by remember(tool) { mutableIntStateOf(3) }
    var igGridRows by remember(tool) { mutableIntStateOf(3) }
    var pickedPdfs by remember(tool) { mutableStateOf<List<Uri>>(emptyList()) }

    var a17CodecMode by remember(tool) { mutableStateOf("HEVC") }
    var a17Crf by remember(tool) { mutableIntStateOf(26) }
    var thumbTimeSec by remember(tool) { mutableFloatStateOf(2f) }
    var thumbHeadline by remember(tool) { mutableStateOf("") }
    var thumbBadge by remember(tool) { mutableStateOf("NEW HD") }
    var chaptersInput by remember(tool) { mutableStateOf("0:00 Intro\n0:30 Verse 1\n1:15 Chorus") }
    var v2aBitrate by remember(tool) { mutableIntStateOf(320) }
    var v2aFastCopy by remember(tool) { mutableStateOf(false) }
    var v2aNormalize by remember(tool) { mutableStateOf(true) }
    var v2aFadeOut by remember(tool) { mutableFloatStateOf(0f) }
    var underwaterMode by remember(tool) { mutableStateOf("UNDERWATER") }
    var quickTitleText by remember(tool) { mutableStateOf("כותרת הסרטון") }
    var quickTitleStyle by remember(tool) { mutableStateOf(CapCutTextStyle.DARK_PILL) }
    var quickTitlePos by remember(tool) { mutableStateOf(CapCutOverlayPosition.BOTTOM) }
    var rampStyle by remember(tool) { mutableStateOf("VELOCITY_DROP") }
    var chromaColor by remember(tool) { mutableStateOf("0x00FF00") }
    var chromaSim by remember(tool) { mutableFloatStateOf(0.22f) }
    var beatSecPerPhoto by remember(tool) { mutableFloatStateOf(0.65f) }

    // Inspector & Loudness/Android 17 HW reports
    var inspectorReport by remember(tool, activeItem?.id) { mutableStateOf<MediaInspectorReport?>(null) }
    var auditReport by remember(tool, activeItem?.id) { mutableStateOf<LoudnessAndHardwareReport?>(null) }
    var isAuditing by remember(tool, activeItem?.id) { mutableStateOf(false) }
    LaunchedEffect(tool, activeItem?.uri) {
        if (tool == ProToolId.UTIL_MEDIA_INFO && activeItem != null) {
            inspectorReport = withContext(Dispatchers.IO) {
                SonifyProToolsEngine.inspectMediaDeep(context, activeItem)
            }
        }
        if (tool == ProToolId.UTIL_LOUDNESS_AUDIT || tool == ProToolId.A17_HEVC_AV1_ENC) {
            isAuditing = true
            auditReport = withContext(Dispatchers.IO) {
                SonifyProToolsEngine.inspectLoudnessAndAndroid17Hardware(context, if (tool == ProToolId.UTIL_LOUDNESS_AUDIT) activeItem else null)
            }
            isAuditing = false
        }
    }

    // Pickers
    val multiImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) pickedImages = uris
    }
    val multiPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) pickedPdfs = uris
    }
    val singleDocPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pickedExtraUri = uri
            if (tool == ProToolId.IMG_COLOR_PALETTE) {
                extractedPalette = SonifyProToolsEngine.extractImageColorPalette(context, uri)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PtSurface,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFCBD5E1),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(accent.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center
                ) { Icon(toolIcon(tool), null, tint = accent, modifier = Modifier.size(18.dp)) }
                Column(modifier = Modifier.weight(1f)) {
                    Text(if (isEn) tool.titleEn else tool.titleHe, fontSize = 15.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (isEn) tool.descEn else tool.descHe, color = Color(0xFF94A3B8), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                // Show primary media file requirement for Audio / Video / Social tools (except Slideshow / Image / PDF tools)
                val needsQueueMedia = tool !in setOf(
                    ProToolId.VIDEO_SLIDESHOW, ProToolId.VIDEO_KEN_BURNS,
                    ProToolId.IMG_CONVERT, ProToolId.IMG_COMPRESS, ProToolId.IMG_TO_PDF,
                    ProToolId.PDF_TO_IMAGES, ProToolId.IMG_COLLAGE, ProToolId.IMG_FX_EDITOR, ProToolId.IMG_COLOR_PALETTE,
                    ProToolId.IMG_REMOVE_BG, ProToolId.IMG_CROP_AVATAR, ProToolId.IMG_PRIVACY_BLUR,
                    ProToolId.IMG_POLAROID_CARD, ProToolId.IMG_WATERMARK_BATCH, ProToolId.IMG_IG_GRID_SPLIT,
                    ProToolId.IMG_MEME_CREATOR, ProToolId.PDF_MERGE_COMPRESS, ProToolId.VIDEO_BEAT_MONTAGE, ProToolId.UTIL_OPEN_CAPCUT_STUDIO
                )
                if (needsQueueMedia) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(PtCard).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = activeItem?.let { "\u2066${it.displayName}\u2069" } ?: (if (isEn) "No media file selected" else "לא נבחר קובץ מדיה"),
                            color = if (activeItem != null) Color.White else PtAmber,
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        PtChip(if (isEn) "Pick" else "בחר", true, accent) { onPickPrimaryMedia() }
                    }
                }

                when (tool) {
                    ProToolId.AUDIO_PITCH_TEMPO -> {
                        Text("${if (isEn) "Pitch" else "טון (חצאי טונים)"}: ${String.format("%+.0f", pitchSemitones)} st", color = Color.White, fontSize = 11.sp)
                        Slider(value = pitchSemitones, onValueChange = { pitchSemitones = it.roundToInt().toFloat() }, valueRange = -12f..12f)
                        Text("${if (isEn) "Tempo / Speed" else "מהירות"}: ${String.format("%.2fx", tempoFactor)}", color = Color.White, fontSize = 11.sp)
                        Slider(value = tempoFactor, onValueChange = { tempoFactor = (it * 20).roundToInt() / 20f }, valueRange = 0.5f..2.0f)
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_SILENCE_REMOVE -> {
                        Text("${if (isEn) "Silence Threshold" else "סף שקט"}: ${silenceDb.roundToInt()} dB", color = Color.White, fontSize = 11.sp)
                        Slider(value = silenceDb, onValueChange = { silenceDb = it }, valueRange = -55f..-18f)
                        Text("${if (isEn) "Min Silence Gap" else "משך שתיקה מינימלי"}: ${String.format("%.1fs", silenceMinSec)}", color = Color.White, fontSize = 11.sp)
                        Slider(value = silenceMinSec, onValueChange = { silenceMinSec = (it * 10).roundToInt() / 10f }, valueRange = 0.2f..2.5f)
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_VOLUME_BOOST -> {
                        val pct = (Math.pow(10.0, boostDb / 20.0) * 100.0).roundToInt()
                        Text("${if (isEn) "Boost" else "הגברה"}: +${boostDb.roundToInt()} dB (~${pct}%) + Limiter", color = PtEmerald, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        Slider(value = boostDb, onValueChange = { boostDb = it }, valueRange = 2f..18f)
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_5BAND_EQ -> {
                        EqBandSlider("60Hz (Sub/Bass)", eqBass) { eqBass = it }
                        EqBandSlider("250Hz (Low-Mid)", eqLowMid) { eqLowMid = it }
                        EqBandSlider("1kHz (Vocals)", eqMid) { eqMid = it }
                        EqBandSlider("4kHz (Clarity)", eqHighMid) { eqHighMid = it }
                        EqBandSlider("12kHz (Treble)", eqTreble) { eqTreble = it }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_REVERB_ECHO -> {
                        Text(if (isEn) "Room / Space:" else "בחר חלל / הד:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                        ReverbRoomPreset.entries.forEach { p ->
                            PtChip(if (isEn) p.labelEn else p.labelHe, reverbPreset == p, PtViolet) { reverbPreset = p }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_VOCAL_TOOL -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip(if (isEn) "Remove Vocals (Karaoke)" else "הסר שירה (קריוקי)", !isolateVocals, PtEmerald) { isolateVocals = false }
                            PtChip(if (isEn) "Isolate Vocals" else "הדגש שירה בלבד", isolateVocals, PtCyan) { isolateVocals = true }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_8D_SPATIAL -> {
                        Text("${if (isEn) "Rotation Speed" else "מהירות סיבוב 8D"}: ${String.format("%.2f Hz", spatialSpeedHz)}", color = Color.White, fontSize = 11.sp)
                        Slider(value = spatialSpeedHz, onValueChange = { spatialSpeedHz = (it * 50).roundToInt() / 50f }, valueRange = 0.06f..0.40f)
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_DENOISE_VOICE -> {
                        Text(if (isEn) "Applies FFT noise reduction, 80Hz high-pass rumble cut, 12kHz hiss filter & -16 LUFS broadcast loudness."
                        else "מפעיל ניקוי רעשי רקע (FFT), חיתוך רעשי רוח נמוכים והדגשת קול פודקאסט מאוזן (-16 LUFS).", fontSize = 11.sp)
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_LOOPER -> {
                        Text("${if (isEn) "Repeat Count" else "מספר חזרות"}: x$loopReps", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(2, 3, 4, 5, 8, 10).forEach { r -> PtChip("x$r", loopReps == r, PtEmerald) { loopReps = r } }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_AUTO_SPLIT -> {
                        Text("${if (isEn) "Part Length" else "אורך כל פרק"}: ${autoSplitSec}s", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(30 to "30s", 60 to "1m", 180 to "3m", 300 to "5m", 600 to "10m").forEach { (s, lbl) ->
                                PtChip(lbl, autoSplitSec == s, PtAmber) { autoSplitSec = s }
                            }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_ID3_EDITOR -> {
                        OutlinedTextField(value = tagTitle, onValueChange = { tagTitle = it }, label = { Text(if (isEn) "Title" else "שם שיר", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = tagArtist, onValueChange = { tagArtist = it }, label = { Text(if (isEn) "Artist" else "אמן", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = tagAlbum, onValueChange = { tagAlbum = it }, label = { Text(if (isEn) "Album" else "אלבום", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = tagGenre, onValueChange = { tagGenre = it }, label = { Text(if (isEn) "Genre" else "ז'אנר", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = tagYear, onValueChange = { tagYear = it }, label = { Text(if (isEn) "Year" else "שנה", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                        }
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Image, null, tint = PtAmber, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (pickedExtraUri != null) (if (isEn) "New Cover Selected ✓" else "נבחרה עטיפה חדשה ✓") else (if (isEn) "Replace Cover Art (Optional)" else "החלף תמונת שיר (אופציונלי)"), fontSize = 11.sp)
                        }
                    }

                    // --- VIDEO TOOLS ---
                    ProToolId.VIDEO_EXACT_MB -> {
                        Text("${if (isEn) "Target Size" else "גודל יעד מדויק"}: ${targetMb.roundToInt()} MB", color = PtCyan, fontSize = 12.sp, fontWeight = FontWeight.Black)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(5f, 8f, 15f, 25f, 50f, 100f).forEach { mb -> PtChip("${mb.toInt()}MB", abs(targetMb - mb) < 0.5f, PtCyan) { targetMb = mb } }
                        }
                        Slider(value = targetMb, onValueChange = { targetMb = it.roundToInt().toFloat() }, valueRange = 2f..150f)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(0 to "מקורי", 1080 to "1080p", 720 to "720p", 480 to "480p").forEach { (h, lbl) ->
                                PtChip(lbl, maxVidHeight == h, PtEmerald) { maxVidHeight = h }
                            }
                        }
                    }
                    ProToolId.VIDEO_WATERMARK -> {
                        OutlinedTextField(value = wmText, onValueChange = { wmText = it }, label = { Text(if (isEn) "Watermark Text (RTL Supported)" else "טקסט סימן מים (תומך עברית)", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Image, null, tint = PtCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (pickedExtraUri != null) (if (isEn) "Logo Image Selected ✓" else "נבחר לוגו תמונה ✓") else (if (isEn) "Or Pick Logo Image (PNG)" else "או בחר תמונת לוגו מהגלריה"), fontSize = 11.sp)
                        }
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            WatermarkPosition.entries.forEach { pos -> PtChip(if (isEn) pos.labelEn else pos.labelHe, wmPos == pos, PtCyan) { wmPos = pos } }
                        }
                        Text("${if (isEn) "Opacity" else "שקיפות"}: ${(wmOpacity * 100).toInt()}% • ${if (isEn) "Size" else "גודל"}: ${String.format("%.1fx", wmSize)}", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = wmOpacity, onValueChange = { wmOpacity = it }, valueRange = 0.2f..1.0f)
                        Slider(value = wmSize, onValueChange = { wmSize = it }, valueRange = 0.6f..1.8f)
                    }
                    ProToolId.VIDEO_BOOMERANG -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip(if (isEn) "Boomerang (Fwd+Rev)" else "בומרנג (קדימה+אחורה)", boomerangMode, PtPink) { boomerangMode = true }
                            PtChip(if (isEn) "Loop Video" else "לופ חוזר", !boomerangMode, PtCyan) { boomerangMode = false }
                        }
                        if (!boomerangMode) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                listOf(2, 3, 4, 5).forEach { r -> PtChip("x$r", loopReps == r, PtCyan) { loopReps = r } }
                            }
                        }
                    }
                    ProToolId.VIDEO_SPLIT_PIP -> {
                        Text(
                            text = if (secondItem != null) (if (isEn) "2nd Video: ${secondItem.displayName}" else "וידאו שני מוכן: ${secondItem.displayName}")
                            else (if (isEn) "Add a 2nd video via 'Pick' above so 2 videos are in the queue." else "הוסף וידאו שני בכפתור 'בחר' למעלה כדי שיהיו 2 סרטונים בתור."),
                            color = if (secondItem != null) PtEmerald else PtAmber, fontSize = 11.sp
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            PtChip(if (isEn) "Side-by-Side" else "זה לצד זה", splitMode == "HSTACK", PtCyan) { splitMode = "HSTACK" }
                            PtChip(if (isEn) "Top / Bottom" else "למעלה / למטה", splitMode == "VSTACK", PtCyan) { splitMode = "VSTACK" }
                            PtChip("PiP (בפינה)", splitMode == "PIP", PtViolet) { splitMode = "PIP" }
                        }
                    }
                    ProToolId.VIDEO_BLUR_FIT -> {
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_1_1, ConverterAspectRatio.RATIO_4_5, ConverterAspectRatio.RATIO_16_9).forEach { r ->
                                PtChip(if (isEn) r.labelEn else r.labelHe, blurRatio == r, PtCyan) { blurRatio = r }
                            }
                        }
                        Text("${if (isEn) "Background Blur" else "עוצמת טשטוש רקע"}: $blurStrength", color = Color.White, fontSize = 11.sp)
                        Slider(value = blurStrength.toFloat(), onValueChange = { blurStrength = it.roundToInt() }, valueRange = 8f..36f)
                    }
                    ProToolId.VIDEO_SLIDESHOW -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Collections, null, tint = PtCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (pickedImages.isNotEmpty()) (if (isEn) "${pickedImages.size} Photos Selected ✓" else "נבחרו ${pickedImages.size} תמונות ✓") else (if (isEn) "Pick Photos from Gallery" else "בחר תמונות למצגת מהגלריה"), fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.MusicNote, null, tint = PtEmerald, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (pickedExtraUri != null) (if (isEn) "Background Music Added ✓" else "נבחרה מוזיקת רקע ✓") else (if (isEn) "Add Music Track (Optional)" else "הוסף שיר רקע (אופציונלי)"), fontSize = 11.sp)
                        }
                        Text("${if (isEn) "Seconds per photo" else "שניות לכל תמונה"}: ${String.format("%.1fs", secPerPhoto)}", color = Color.White, fontSize = 11.sp)
                        Slider(value = secPerPhoto, onValueChange = { secPerPhoto = (it * 2).roundToInt() / 2f }, valueRange = 1f..8f)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_1_1).forEach { r ->
                                PtChip(if (isEn) r.labelEn else r.labelHe, blurRatio == r, PtCyan) { blurRatio = r }
                            }
                        }
                    }
                    ProToolId.VIDEO_TO_FRAMES -> {
                        Text("${if (isEn) "Every" else "פריים כל"}: ${String.format("%.1fs", frameIntervalSec)} • ${if (isEn) "Max" else "מקסימום"}: $maxFrames", color = Color.White, fontSize = 11.sp)
                        Slider(value = frameIntervalSec, onValueChange = { frameIntervalSec = (it * 2).roundToInt() / 2f }, valueRange = 0.5f..10f)
                        Slider(value = maxFrames.toFloat(), onValueChange = { maxFrames = it.roundToInt() }, valueRange = 3f..20f)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip("PNG (Lossless)", pdfAsPng, PtViolet) { pdfAsPng = true }
                            PtChip("JPG", !pdfAsPng, PtViolet) { pdfAsPng = false }
                        }
                    }
                    ProToolId.VIDEO_REVERSE -> {
                        Text(if (isEn) "Reverses both video frames and audio track cleanly into MP4." else "הופך את הווידאו והשמע אחורה מהסוף להתחלה לקובץ MP4.", fontSize = 11.sp)
                    }
                    ProToolId.VIDEO_SLOWMO_TIME -> {
                        Text("${if (isEn) "Speed" else "מהירות"}: ${String.format("%.2fx", vidSpeed)}", color = PtCyan, fontSize = 12.sp, fontWeight = FontWeight.Black)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(0.25f to "0.25x Slow", 0.5f to "0.5x Slow", 2f to "2x Fast", 4f to "4x Lapse", 8f to "8x Hyper").forEach { (s, lbl) ->
                                PtChip(lbl, abs(vidSpeed - s) < 0.05f, PtCyan) { vidSpeed = s }
                            }
                        }
                    }
                    ProToolId.VIDEO_BURN_SRT -> {
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Subtitles, null, tint = PtCyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (pickedExtraUri != null) (if (isEn) "SRT Subtitle File Selected ✓" else "קובץ כתוביות .srt נבחר ✓") else (if (isEn) "Pick .SRT Subtitle File" else "בחר קובץ כתוביות .srt מהמכשיר"), fontSize = 11.sp)
                        }
                    }
                    ProToolId.VIDEO_COLOR_GRADE -> {
                        Text("${if (isEn) "Brightness" else "בהירות"}: ${String.format("%+.2f", gradeBright)}", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = gradeBright, onValueChange = { gradeBright = it }, valueRange = -0.35f..0.35f)
                        Text("${if (isEn) "Contrast" else "ניגודיות"}: ${String.format("%.2f", gradeContrast)}", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = gradeContrast, onValueChange = { gradeContrast = it }, valueRange = 0.6f..1.8f)
                        Text("${if (isEn) "Saturation" else "רוויה"}: ${String.format("%.2f", gradeSat)}", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = gradeSat, onValueChange = { gradeSat = it }, valueRange = 0f..2.2f)
                        Text("${if (isEn) "Sharpness" else "חדות"}: ${String.format("%.1f", gradeSharp)}", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = gradeSharp, onValueChange = { gradeSharp = it }, valueRange = 0f..2.0f)
                    }

                    // --- IMAGE & PDF LAB ---
                    ProToolId.IMG_CONVERT -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Collections, null, tint = PtAmber, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "Images ✓" else "תמונות נבחרו ✓"}" else (if (isEn) "Pick 1 or Multiple Images" else "בחר תמונה או עשרות תמונות"), fontSize = 11.sp)
                        }
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            ImageOutputFormat.entries.forEach { f -> PtChip(f.label, imgFmt == f, PtAmber) { imgFmt = f } }
                        }
                        if (imgFmt == ImageOutputFormat.JPG || imgFmt == ImageOutputFormat.WEBP) {
                            Text("${if (isEn) "Quality" else "איכות"}: $imgQuality%", color = Color.White, fontSize = 11.sp)
                            Slider(value = imgQuality.toFloat(), onValueChange = { imgQuality = it.roundToInt() }, valueRange = 30f..100f)
                        }
                    }
                    ProToolId.IMG_COMPRESS -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "Images ✓" else "תמונות נבחרו ✓"}" else (if (isEn) "Pick Images to Compress" else "בחר תמונות לדחיסה"), fontSize = 11.sp)
                        }
                        Text("${if (isEn) "Compression Quality" else "איכות דחיסה"}: $imgQuality%", color = PtAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Slider(value = imgQuality.toFloat(), onValueChange = { imgQuality = it.roundToInt() }, valueRange = 15f..95f)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(0 to "מקורי", 2560 to "2K", 1920 to "1080p", 1280 to "720p", 800 to "800px").forEach { (px, lbl) ->
                                PtChip(lbl, imgMaxDim == px, PtCyan) { imgMaxDim = px }
                            }
                        }
                    }
                    ProToolId.IMG_TO_PDF -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.PictureAsPdf, null, tint = PtRed, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "Pages Ready ✓" else "תמונות מוכנות ✓"}" else (if (isEn) "Pick Images for PDF Pages" else "בחר תמונות שיהפכו לעמודי PDF"), fontSize = 11.sp)
                        }
                        OutlinedTextField(value = pdfTitle, onValueChange = { pdfTitle = it }, label = { Text(if (isEn) "PDF File Name" else "שם קובץ ה-PDF", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ProToolId.PDF_TO_IMAGES -> {
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.PictureAsPdf, null, tint = PtAmber, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (pickedExtraUri != null) (if (isEn) "PDF Selected ✓" else "קובץ PDF נבחר ✓") else (if (isEn) "Pick PDF File" else "בחר קובץ PDF מהמכשיר"), fontSize = 11.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip("PNG (חדות מקסימלית)", pdfAsPng, PtAmber) { pdfAsPng = true }
                            PtChip("JPG (קל)", !pdfAsPng, PtAmber) { pdfAsPng = false }
                        }
                    }
                    ProToolId.IMG_COLLAGE -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "Photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick 2–4 Photos" else "בחר 2 עד 4 תמונות לקולאז'"), fontSize = 11.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip(if (isEn) "Square Grid (1:1)" else "ריבוע (1:1)", collageLayout == "SQUARE", PtAmber) { collageLayout = "SQUARE" }
                            PtChip(if (isEn) "Portrait (3:4)" else "אנכי (3:4)", collageLayout == "VERTICAL", PtAmber) { collageLayout = "VERTICAL" }
                        }
                    }
                    ProToolId.IMG_FX_EDITOR -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "Images ✓" else "תמונות ✓"}" else (if (isEn) "Pick Images to Edit" else "בחר תמונות לעריכה"), fontSize = 11.sp)
                        }
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            ImageFxFilter.entries.forEach { f -> PtChip(if (isEn) f.labelEn else f.labelHe, imgFx == f, PtPink) { imgFx = f } }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(0, 90, 180, 270).forEach { d -> PtChip("${d}°", imgRot == d, PtAmber) { imgRot = d } }
                            PtChip(if (isEn) "Flip H" else "מראה", imgFlipH, PtViolet) { imgFlipH = !imgFlipH }
                        }
                        OutlinedTextField(value = imgStamp, onValueChange = { imgStamp = it }, label = { Text(if (isEn) "Text Stamp (Optional)" else "טקסט על התמונה (אופציונלי)", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ProToolId.IMG_COLOR_PALETTE -> {
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Rounded.Palette, null, tint = PtPink, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(if (isEn) "Pick Image to Extract HEX Colors" else "בחר תמונה לשליפת צבעי HEX", fontSize = 11.sp)
                        }
                        if (extractedPalette.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                extractedPalette.forEach { (rgb, hex) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(PtCard)
                                            .clickable {
                                                clipboard.setText(AnnotatedString(hex))
                                                controller.showToolBanner("הועתק $hex")
                                            }
                                            .padding(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(Modifier.size(28.dp).clip(CircleShape).background(Color(rgb)).border(1.dp, Color.White, CircleShape))
                                        Text(hex, color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                        Icon(Icons.Rounded.ContentCopy, null, tint = PtCyan, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }

                    // --- SOCIAL & UTILITIES ---
                    ProToolId.SOC_WHATSAPP -> {
                        Text(if (isEn) "Compresses your video to <15MB, 720p H.264/AAC faststart so WhatsApp sends it instantly without re-compression artifacts."
                        else "מכווץ את הווידאו בדיוק ל-720p מתחת ל-15MB בפורמט H.264/AAC מהיר כך שוואטסאפ ישלח אותו בחדות מקסימלית.", fontSize = 11.sp)
                    }
                    ProToolId.SOC_TIKTOK_REELS -> {
                        Text(if (isEn) "Formats video to 9:16 Reels/TikTok with blurred background, vivid colors & -14 LUFS loudnorm audio."
                        else "מתאים אוטומטית לפורמט 9:16 (טיקטוק/רילס/שורטס) עם רקע מטושטש, צבעים חיים ושמע מאוזן -14 LUFS.", fontSize = 11.sp)
                    }
                    ProToolId.SOC_DISCORD -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip("Discord Free (<8MB)", discordTargetMb < 12f, PtViolet) { discordTargetMb = 7.5f }
                            PtChip("Discord Nitro (<25MB)", discordTargetMb >= 12f, PtCyan) { discordTargetMb = 24f }
                        }
                    }
                    ProToolId.SOC_STICKER_WEBP -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip("WebP Animated (512px)", stickerWebp, PtEmerald) { stickerWebp = true }
                            PtChip("GIF Animated (512px)", !stickerWebp, PtAmber) { stickerWebp = false }
                        }
                    }
                    ProToolId.UTIL_STRIP_META -> {
                        Text(if (isEn) "Removes GPS coordinates, camera model, device info & embedded tags without re-encoding video/audio."
                        else "מסיר מיקום GPS, דגם מצלמה, תוכנה ותגיות מזהות מהקובץ ללא איבוד איכות.", fontSize = 11.sp)
                    }
                    ProToolId.UTIL_MEDIA_INFO -> {
                        val rep = inspectorReport
                        if (rep == null) {
                            Text(if (isEn) "Select a file above to inspect full technical details." else "בחר קובץ למעלה להצגת כל הנתונים הטכניים.", fontSize = 11.sp)
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF0A101C)).padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                InfoLine("File", rep.fileName)
                                InfoLine("Type / MIME", rep.mimeType.ifBlank { if (rep.isVideo) "Video" else "Audio" })
                                InfoLine("Size", String.format(Locale.US, "%.2f MB", rep.fileSizeBytes / 1048576.0))
                                InfoLine("Duration", formatToolDuration(rep.durationMs))
                                if (rep.isVideo) {
                                    InfoLine("Resolution", "${rep.width} x ${rep.height}")
                                    InfoLine("Video Codec / FPS", "${rep.videoCodec} • ${rep.videoFps}")
                                }
                                InfoLine("Audio Codec", rep.audioCodec)
                                if (rep.sampleRateHz > 0) InfoLine("Sample / Ch", "${rep.sampleRateHz} Hz • ${rep.channels} ch")
                                if (rep.bitrateKbps > 0) InfoLine("Bitrate", "${rep.bitrateKbps} kbps")
                                if (rep.title.isNotBlank()) InfoLine("Title Tag", rep.title)
                                if (rep.artist.isNotBlank()) InfoLine("Artist Tag", rep.artist)
                                InfoLine("Cover Art", if (rep.hasCoverArt) "Embedded ✓" else "None")
                            }
                        }
                    }
                    ProToolId.UTIL_MULTI_BUNDLE -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip("MP3 + M4A + WAV", bundleType == "AUDIO_TRIO", PtEmerald) { bundleType = "AUDIO_TRIO" }
                            PtChip("MP4 + MP3 + GIF", bundleType == "VIDEO_TRIO", PtCyan) { bundleType = "VIDEO_TRIO" }
                        }
                    }

                    // --- NEW AUDIO TOOLS (+10) ---
                    ProToolId.AUDIO_NIGHTCORE_SLOWED -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("NIGHTCORE" to "Nightcore ⚡", "SLOWED" to "Slowed+Reverb 🌙", "DAYCORE" to "Daycore", "SPEDUP" to "Sped Up 1.25x").forEach { (id, lbl) ->
                                PtChip(lbl, viralAudioMode == id, PtPink) { viralAudioMode = id }
                            }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_SUB_BASS -> {
                        Text("${if (isEn) "Sub-Bass Boost" else "חיזוק Sub-Bass (65Hz)"}: +${subBassGain.roundToInt()} dB", color = Color.White, fontSize = 11.sp)
                        Slider(value = subBassGain, onValueChange = { subBassGain = it }, valueRange = 3f..16f)
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_STEREO_TOOLS -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("WIDE" to (if (isEn) "Ultra Wide" else "במה רחבה"), "MONO" to "Mono", "SWAP" to (if (isEn) "Swap L/R" else "החלף L↔R"), "SIDE" to "Side Only").forEach { (id, lbl) ->
                                PtChip(lbl, stereoMode == id, PtEmerald) { stereoMode = id }
                            }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_LUFS_MASTER -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(-14 to "Spotify/YT (-14)", -16 to "Podcast (-16)", -9 to "Club Loud (-9)").forEach { (v, lbl) ->
                                PtChip(lbl, lufsTarget == v, PtEmerald) { lufsTarget = v }
                            }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_VOICE_CHANGER -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("ROBOT" to "🤖 רובוט", "CHIPMUNK" to "🐿 צ'יפמאנק", "DEEP" to "👹 עמוק", "RADIO" to "📻 רדיו 1950", "PHONE" to "📞 טלפון").forEach { (id, lbl) ->
                                PtChip(lbl, voiceFxMode == id, PtViolet) { voiceFxMode = id }
                            }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_RINGTONE_STUDIO -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip(if (isEn) "Auto-Detect Peak ⚡" else "זיהוי שיא אוטומטי ⚡", ringAutoPeak, PtPink) { ringAutoPeak = true }
                            PtChip(if (isEn) "Manual Start" else "התחלה ידנית", !ringAutoPeak, PtCyan) { ringAutoPeak = false }
                        }
                        if (!ringAutoPeak) {
                            val maxS = ((activeItem?.durationMs ?: 120_000L) / 1000f).coerceAtLeast(30f)
                            Text("${if (isEn) "Start" else "התחלה"}: ${ringStartSec.roundToInt()}s", color = Color.White, fontSize = 11.sp)
                            Slider(value = ringStartSec.coerceIn(0f, maxS), onValueChange = { ringStartSec = it }, valueRange = 0f..maxS)
                        }
                        Text("${if (isEn) "Duration" else "אורך"}: ${ringLenSec.roundToInt()}s", color = Color.White, fontSize = 11.sp)
                        Slider(value = ringLenSec, onValueChange = { ringLenSec = it }, valueRange = 10f..39f)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip("MP3 (Android)", !ringAsM4r, PtEmerald) { ringAsM4r = false }
                            PtChip("M4R (iPhone)", ringAsM4r, PtAmber) { ringAsM4r = true }
                        }
                    }
                    ProToolId.AUDIO_ANALOG_WARMTH -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("VINYL" to "ויניל חם", "TAPE" to "קלטת קסטה", "DEESS" to "ריכוך צרידות De-Ess").forEach { (id, lbl) ->
                                PtChip(lbl, analogMode == id, PtAmber) { analogMode = id }
                            }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_CROSSFADE_DJ -> {
                        Text(
                            text = if (ui.inputQueue.size >= 2) (if (isEn) "${ui.inputQueue.size} tracks ready in queue for seamless DJ mix ✓" else "${ui.inputQueue.size} שירים מוכנים בתור למיזוג DJ רציף ✓")
                            else (if (isEn) "Pick 2 or more audio files in the queue above" else "בחר 2 שירים או יותר בתור למעלה כדי למזג ב-Crossfade"),
                            color = if (ui.inputQueue.size >= 2) PtEmerald else PtAmber, fontSize = 11.sp
                        )
                        Text("Crossfade: ${String.format(Locale.US, "%.1fs", djCrossfadeSec)}", color = Color.White, fontSize = 11.sp)
                        Slider(value = djCrossfadeSec, onValueChange = { djCrossfadeSec = it }, valueRange = 1f..8f)
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_CHANNEL_SPLIT -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("LEFT" to "Left (L)", "RIGHT" to "Right (R)", "MID" to "Mid (Center)", "SIDE" to "Side (Diff)").forEach { (id, lbl) ->
                                PtChip(lbl, channelSplitMode == id, PtCyan) { channelSplitMode = id }
                            }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.AUDIO_WAVEFORM_VIDEO -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("WAVE" to (if (isEn) "Waveform" else "גל קול"), "SPECTRUM" to (if (isEn) "Spectrum" else "ספקטרום"), "BARS" to "CQT Bars").forEach { (id, lbl) ->
                                PtChip(lbl, waveStyleMode == id, PtCyan) { waveStyleMode = id }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_1_1).forEach { r ->
                                PtChip(if (isEn) r.labelEn.substringBefore(" ") else r.labelHe.substringBefore(" "), blurRatio == r, PtViolet) { blurRatio = r }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("0x00E5FF" to "Cyan", "0x22C55E" to "Green", "0xFF2E93" to "Pink", "0xFFB020" to "Gold").forEach { (hex, lbl) ->
                                PtChip(lbl, waveColorHex == hex, PtEmerald) { waveColorHex = hex }
                            }
                        }
                    }

                    // --- NEW VIDEO TOOLS (+12) ---
                    ProToolId.VIDEO_STABILIZE -> {
                        Text(if (isEn) "Applies FFmpeg deshake optical smoothing to reduce handheld camera shake." else "מפעיל ייצוב אופטי (deshake) להחלקת רעידות צילום ביד.", fontSize = 11.sp)
                    }
                    ProToolId.VIDEO_FPS_CONVERT -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(24 to "24fps Cinema", 30 to "30fps Std", 60 to "60fps Smooth").forEach { (fps, lbl) ->
                                PtChip(lbl, targetFps == fps, PtCyan) { targetFps = fps }
                            }
                        }
                    }
                    ProToolId.VIDEO_ASPECT_CROP -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_1_1, ConverterAspectRatio.RATIO_4_5, ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_21_9).forEach { r ->
                                PtChip(if (isEn) r.labelEn.substringBefore(" ") else r.labelHe.substringBefore(" "), blurRatio == r, PtCyan) { blurRatio = r }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("TOP" to (if (isEn) "Top" else "עליון"), "CENTER" to (if (isEn) "Center" else "מרכז"), "BOTTOM" to (if (isEn) "Bottom" else "תחתון")).forEach { (a, lbl) ->
                                PtChip(lbl, cropAnchor == a, PtAmber) { cropAnchor = a }
                            }
                        }
                    }
                    ProToolId.VIDEO_ROTATE_FLIP -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(0, 90, 180, 270).forEach { d -> PtChip("${d}°", vidRotDeg == d, PtCyan) { vidRotDeg = d } }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip(if (isEn) "Flip H ↔" else "מראה ↔", vidFlipH, PtViolet) { vidFlipH = !vidFlipH }
                            PtChip(if (isEn) "Flip V ↕" else "היפוך ↕", vidFlipV, PtViolet) { vidFlipV = !vidFlipV }
                        }
                    }
                    ProToolId.VIDEO_KEN_BURNS -> {
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedExtraUri != null) (if (isEn) "Photo Selected ✓" else "נבחרה תמונה ✓") else (if (isEn) "Pick Photo for Motion" else "בחר תמונה לאנימציית זום"))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("ZOOM_IN" to "Zoom In", "ZOOM_OUT" to "Zoom Out", "PAN_RIGHT" to "Pan →").forEach { (m, lbl) ->
                                PtChip(lbl, kenBurnsMode == m, PtCyan) { kenBurnsMode = m }
                            }
                        }
                        Text("${if (isEn) "Duration" else "משך"}: ${kenBurnsDurSec.roundToInt()}s", color = Color.White, fontSize = 11.sp)
                        Slider(value = kenBurnsDurSec, onValueChange = { kenBurnsDurSec = it }, valueRange = 4f..16f)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_1_1).forEach { r ->
                                PtChip(if (isEn) r.labelEn.substringBefore(" ") else r.labelHe.substringBefore(" "), blurRatio == r, PtAmber) { blurRatio = r }
                            }
                        }
                    }
                    ProToolId.VIDEO_CINEMA_BARS -> {
                        Text(if (isEn) "Adds 21:9 cinema black bars, soft dark vignette & subtle film contrast." else "מוסיף פסי קולנוע 21:9, וינייט קולנועי וניגודיות סרט.", fontSize = 11.sp)
                        PtChip(if (isEn) "Add Film Grain ✓" else "הוסף מרקם פילם (Grain) ✓", cinemaGrain, PtAmber) { cinemaGrain = !cinemaGrain }
                    }
                    ProToolId.VIDEO_CREATIVE_FX -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("VHS" to "VHS Retro", "GLITCH" to "RGB Glitch", "NEON" to "Neon Edge", "THERMAL" to "Thermal", "PIXEL" to "Pixelate").forEach { (id, lbl) ->
                                PtChip(lbl, creativeVfx == id, PtPink) { creativeVfx = id }
                            }
                        }
                    }
                    ProToolId.VIDEO_PRIVACY_BLUR -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("TOP" to (if (isEn) "Top Strip" else "חלק עליון"), "CENTER" to (if (isEn) "Center" else "מרכז"), "BOTTOM" to (if (isEn) "Bottom" else "חלק תחתון"), "FULL" to (if (isEn) "Full Video" else "כל המסך")).forEach { (r, lbl) ->
                                PtChip(lbl, privacyRegion == r, PtCyan) { privacyRegion = r }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip(if (isEn) "Smooth Blur" else "טשטוש חלק", !privacyPixelate, PtViolet) { privacyPixelate = false }
                            PtChip(if (isEn) "Mosaic Pixelate" else "פיקסול צנזורה", privacyPixelate, PtPink) { privacyPixelate = true }
                        }
                    }
                    ProToolId.VIDEO_REC_HUD -> {
                        OutlinedTextField(value = hudRecLabel, onValueChange = { hudRecLabel = it }, label = { Text("REC Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = hudDateText, onValueChange = { hudDateText = it }, label = { Text(if (isEn) "Bottom Stamp" else "חותמת תחתונה (תאריך/טקסט)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ProToolId.VIDEO_FREEZE_FRAME -> {
                        val maxS = ((activeItem?.durationMs ?: 30_000L) / 1000f).coerceAtLeast(2f)
                        Text("${if (isEn) "Freeze At" else "הקפא בשנייה"}: ${String.format(Locale.US, "%.1fs", freezeAtSec)}", color = Color.White, fontSize = 11.sp)
                        Slider(value = freezeAtSec.coerceIn(0.3f, maxS), onValueChange = { freezeAtSec = it }, valueRange = 0.3f..maxS)
                        Text("${if (isEn) "Hold Duration" else "משך הקפאה"}: ${String.format(Locale.US, "%.1fs", freezeHoldSec)}", color = Color.White, fontSize = 11.sp)
                        Slider(value = freezeHoldSec, onValueChange = { freezeHoldSec = it }, valueRange = 1f..6f)
                    }
                    ProToolId.VIDEO_MUTE_MIX -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip(if (isEn) "Mute Video Audio 🔇" else "השתק סאונד 🔇", muteOnlyMode, PtRed) { muteOnlyMode = true }
                            PtChip(if (isEn) "Replace Soundtrack 🎵" else "החלף פסקול 🎵", !muteOnlyMode, PtEmerald) { muteOnlyMode = false }
                        }
                        if (!muteOnlyMode) {
                            OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (pickedExtraUri != null) (if (isEn) "Audio Ready ✓" else "נבחר קובץ אודיו ✓") else (if (isEn) "Pick Replacement Audio" else "בחר קובץ אודיו להחלפה"))
                            }
                        }
                    }
                    ProToolId.VIDEO_HDR_TO_SDR -> {
                        Text(if (isEn) "Converts 10-bit HLG/PQ HDR videos (Android 15–17 cameras) into accurate, vivid BT.709 SDR." else "ממיר סרטוני HDR 10-bit (ממצלמות אנדרואיד 15–17) ל-SDR BT.709 חד ועשיר ללא צבעים דהויים.", fontSize = 11.sp)
                        PtChip(if (isEn) "Extra Vivid Boost ✓" else "חיזוק צבע וניגודיות ✓", hdrVividBoost, PtCyan) { hdrVividBoost = !hdrVividBoost }
                    }

                    // --- NEW IMAGE & PDF TOOLS (+8) ---
                    ProToolId.IMG_REMOVE_BG -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "photos selected ✓" else "תמונות נבחרו ✓"}" else (if (isEn) "Pick Photo(s) to Cut Background" else "בחר תמונה/ות לחיתוך רקע"))
                        }
                        Text("${if (isEn) "Cutout Sensitivity" else "רגישות חיתוך"}: ${(cutoutSens * 100).roundToInt()}%", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = cutoutSens, onValueChange = { cutoutSens = it }, valueRange = 0.25f..0.85f)
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("TRANSPARENT" to (if (isEn) "Transparent PNG" else "שקוף PNG"), "WHITE" to (if (isEn) "White BG" else "רקע לבן"), "BLACK" to (if (isEn) "Dark Studio" else "אולפן כהה"), "STUDIO_BLUE" to (if (isEn) "Blue BG" else "כחול")).forEach { (id, lbl) ->
                                PtChip(lbl, cutoutBgMode == id, PtAmber) { cutoutBgMode = id }
                            }
                        }
                    }
                    ProToolId.IMG_CROP_AVATAR -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Photo(s)" else "בחר תמונה/ות"))
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("CIRCLE_PNG" to "⭕ Avatar PNG", "1:1" to "1:1", "4:5" to "4:5", "9:16" to "9:16", "16:9" to "16:9").forEach { (id, lbl) ->
                                PtChip(lbl, imgCropMode == id, PtAmber) { imgCropMode = id }
                            }
                        }
                    }
                    ProToolId.IMG_PRIVACY_BLUR -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Photo(s)" else "בחר תמונה/ות"))
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("STORY_BLUR" to "9:16 Story Blur", "PIXEL_TOP" to (if (isEn) "Pixel Top" else "פיקסל למעלה"), "PIXEL_CENTER" to (if (isEn) "Pixel Center" else "פיקסל מרכז"), "PIXEL_BOTTOM" to (if (isEn) "Pixel Bottom" else "פיקסל למטה")).forEach { (id, lbl) ->
                                PtChip(lbl, imgPrivMode == id, PtPink) { imgPrivMode = id }
                            }
                        }
                    }
                    ProToolId.IMG_POLAROID_CARD -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Photo(s)" else "בחר תמונה/ות"))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip(if (isEn) "Classic White" else "לבן קלאסי", !polaroidDark, PtAmber) { polaroidDark = false }
                            PtChip(if (isEn) "Dark Luxe" else "שחור יוקרתי", polaroidDark, PtViolet) { polaroidDark = true }
                        }
                        OutlinedTextField(value = memeBottomText, onValueChange = { memeBottomText = it }, label = { Text(if (isEn) "Polaroid Caption (RTL)" else "כיתוב מתחת לתמונה (עברית/אנגלית)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ProToolId.IMG_WATERMARK_BATCH -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Photos for Watermark" else "בחר תמונות לסימן מים"))
                        }
                        OutlinedTextField(value = wmText, onValueChange = { wmText = it }, label = { Text(if (isEn) "Watermark Text" else "טקסט סימן מים") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedExtraUri != null) (if (isEn) "Logo PNG Selected ✓" else "נבחר לוגו ✓") else (if (isEn) "Or Pick Logo Image" else "או בחר תמונת לוגו"))
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            WatermarkPosition.entries.forEach { pos -> PtChip(if (isEn) pos.labelEn else pos.labelHe, wmPos == pos, PtAmber) { wmPos = pos } }
                        }
                    }
                    ProToolId.IMG_IG_GRID_SPLIT -> {
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedExtraUri != null) (if (isEn) "Photo Selected ✓" else "תמונה נבחרה ✓") else (if (isEn) "Pick 1 Photo to Split" else "בחר תמונה אחת לפיצול"))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip("3×3 (9)", igGridCols == 3 && igGridRows == 3, PtAmber) { igGridCols = 3; igGridRows = 3 }
                            PtChip("3×2 (6)", igGridCols == 3 && igGridRows == 2, PtAmber) { igGridCols = 3; igGridRows = 2 }
                            PtChip("3×1 (3)", igGridCols == 3 && igGridRows == 1, PtAmber) { igGridCols = 3; igGridRows = 1 }
                            PtChip("2×2 (4)", igGridCols == 2 && igGridRows == 2, PtAmber) { igGridCols = 2; igGridRows = 2 }
                        }
                    }
                    ProToolId.IMG_MEME_CREATOR -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Meme Photo" else "בחר תמונה למם"))
                        }
                        OutlinedTextField(value = memeTopText, onValueChange = { memeTopText = it }, label = { Text(if (isEn) "Top Caption" else "כותרת עליונה") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = memeBottomText, onValueChange = { memeBottomText = it }, label = { Text(if (isEn) "Bottom Caption" else "כותרת תחתונה") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ProToolId.PDF_MERGE_COMPRESS -> {
                        OutlinedButton(onClick = { multiPdfPicker.launch(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedPdfs.isNotEmpty()) "${pickedPdfs.size} ${if (isEn) "PDF files selected ✓" else "קובצי PDF נבחרו ✓"}" else (if (isEn) "Pick 1 or Multiple PDF Files" else "בחר קובץ PDF אחד או יותר לאיחוד/כיווץ"))
                        }
                        OutlinedTextField(value = pdfTitle, onValueChange = { pdfTitle = it }, label = { Text(if (isEn) "Output PDF Name" else "שם קובץ ה-PDF המאוחד") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Text("${if (isEn) "Compression Quality" else "איכות כיווץ"}: $imgQuality%", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = imgQuality.toFloat(), onValueChange = { imgQuality = it.roundToInt() }, valueRange = 45f..95f)
                    }

                    // --- NEW ANDROID 17 & CREATOR TOOLS (+6) ---
                    ProToolId.A17_HEVC_AV1_ENC -> {
                        auditReport?.let { rep ->
                            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(Color(0xFF0A101C)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                InfoLine("OS", rep.androidVersionLabel)
                                InfoLine("HW Encoders", rep.hwCodecsSummary)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip("HEVC (H.265 MP4)", a17CodecMode == "HEVC", PtCyan) { a17CodecMode = "HEVC" }
                            PtChip("VP9 (WebM)", a17CodecMode == "VP9", PtViolet) { a17CodecMode = "VP9" }
                        }
                        Text("CRF (${if (isEn) "Lower = Higher Quality" else "נמוך = איכות גבוהה"}): $a17Crf", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = a17Crf.toFloat(), onValueChange = { a17Crf = it.roundToInt() }, valueRange = 20f..34f)
                    }
                    ProToolId.SOC_LIVE_WALLPAPER -> {
                        Text(if (isEn) "Exports a smooth muted 9:16 (1080×1920) 60fps MP4 tailored for Android Lockscreen Live Wallpapers." else "מייצא סרטון 9:16 (1080×1920) מושתק וחלק ב-60fps מותאם במיוחד לרקע חי במסך הנעילה.", fontSize = 11.sp)
                    }
                    ProToolId.SOC_YT_THUMBNAIL -> {
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedExtraUri != null) (if (isEn) "Custom Photo Selected ✓" else "נבחרה תמונה ✓") else (if (isEn) "Optional: Pick Photo (or uses Video Frame)" else "אופציונלי: בחר תמונה (או יצלם פריים מהווידאו)"))
                        }
                        if (pickedExtraUri == null && activeItem != null) {
                            val maxS = (activeItem.durationMs / 1000f).coerceAtLeast(5f)
                            Text("${if (isEn) "Frame Timestamp" else "שנייה בסרטון"}: ${thumbTimeSec.roundToInt()}s", color = Color.White, fontSize = 10.5.sp)
                            Slider(value = thumbTimeSec.coerceIn(0f, maxS), onValueChange = { thumbTimeSec = it }, valueRange = 0f..maxS)
                        }
                        OutlinedTextField(value = thumbHeadline, onValueChange = { thumbHeadline = it }, label = { Text(if (isEn) "Big Headline" else "כותרת גדולה על הטאמבנייל") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = thumbBadge, onValueChange = { thumbBadge = it }, label = { Text(if (isEn) "Corner Badge" else "תגית בפינה (למשל חדש / HD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ProToolId.UTIL_CHAPTER_SPLIT -> {
                        Text(if (isEn) "One chapter per line (MM:SS Name):" else "הדבק פרק אחד בכל שורה (למשל 0:00 פתיח):", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                        OutlinedTextField(value = chaptersInput, onValueChange = { chaptersInput = it }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
                        if (activeItem?.isVideo != true) AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.SOC_CREATOR_PACK_X4 -> {
                        Text(if (isEn) "Exports 4 creator deliverables in 1 tap: Reels 9:16 + WhatsApp <15MB + MP3 + 1280×720 Thumbnail!" else "מייצא 4 קבצים מוכנים לפרסום בלחיצה אחת: Reels 9:16 + WhatsApp + MP3 + טאמבנייל HD!", fontSize = 11.sp)
                        OutlinedTextField(value = thumbHeadline, onValueChange = { thumbHeadline = it }, label = { Text(if (isEn) "Thumbnail Headline (optional)" else "כותרת לטאמבנייל (אופציונלי)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                    ProToolId.UTIL_LOUDNESS_AUDIT -> {
                        if (isAuditing) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = PtCyan)
                                Text(if (isEn) "Scanning EBU R128 LUFS & Hardware Codecs..." else "סורק עוצמת LUFS וקודקי חומרה של המכשיר...", fontSize = 11.sp)
                            }
                        } else {
                            auditReport?.let { rep ->
                                Column(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF0A101C)).padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    InfoLine("System", rep.androidVersionLabel)
                                    InfoLine("HW Encoders", rep.hwCodecsSummary)
                                    InfoLine("HEVC / AV1 / VP9", "${if (rep.supportsHevcHw) "✓" else "—"} / ${if (rep.supportsAv1Hw) "✓" else "—"} / ${if (rep.supportsVp9Hw) "✓" else "—"}")
                                    HorizontalDivider(color = PtBorder, modifier = Modifier.padding(vertical = 3.dp))
                                    InfoLine("Integrated LUFS", rep.integratedLufs)
                                    InfoLine("Loudness Range", rep.loudnessRangeLu)
                                    InfoLine("True Peak", rep.truePeakDbfs)
                                    Text(if (isEn) rep.recommendationEn else rep.recommendationHe, color = PtEmerald, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    // --- NEW 8 TOOLS: VIDEO->AUDIO + CAPCUT STUDIO PACK ---
                    ProToolId.AUDIO_VIDEO_TO_AUDIO -> {
                        Text(if (isEn) "Extract studio-grade audio from any MP4/MKV/MOV/WEBM video:" else "חלץ פסקול נקי ואיכותי מכל סרטון וידאו:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                        if (!targetAudioFmt.isLossless) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                listOf(128, 192, 256, 320).forEach { b -> PtChip("${b}k", v2aBitrate == b, PtCyan) { v2aBitrate = b } }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            PtChip(if (isEn) "Normalize -14 LUFS" else "נרמול -14 LUFS", v2aNormalize, PtEmerald) { v2aNormalize = !v2aNormalize; if (v2aNormalize) v2aFastCopy = false }
                            if (targetAudioFmt == ConverterAudioFormat.M4A) {
                                PtChip(if (isEn) "Fast Copy ⚡" else "חילוץ מהיר ⚡", v2aFastCopy, PtAmber) { v2aFastCopy = !v2aFastCopy; if (v2aFastCopy) v2aNormalize = false }
                            }
                            listOf(0f to "Fade 0", 2f to "Fade Out 2s").forEach { (f, lbl) ->
                                PtChip(lbl, abs(v2aFadeOut - f) < 0.05f, PtViolet) { v2aFadeOut = f; if (f > 0f) v2aFastCopy = false }
                            }
                        }
                    }
                    ProToolId.AUDIO_BATCH_VIDEO_TO_MP3 -> {
                        Text(
                            text = if (isEn) "${ui.inputQueue.size} file(s) in queue will be converted to audio in 1 tap."
                            else "${ui.inputQueue.size} קבצים בתור יומרו כולם לאודיו בבת אחת!",
                            color = PtEmerald, fontSize = 11.sp, fontWeight = FontWeight.Bold
                        )
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                        if (!targetAudioFmt.isLossless) {
                            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                listOf(128, 192, 256, 320).forEach { b -> PtChip("${b}k", v2aBitrate == b, PtCyan) { v2aBitrate = b } }
                            }
                        }
                    }
                    ProToolId.AUDIO_UNDERWATER_LOFI -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("UNDERWATER" to (if (isEn) "🌊 Underwater" else "🌊 תת-ימי"), "PARTY_WALL" to (if (isEn) "🚪 Outside Club" else "🚪 מחוץ למסיבה"), "LOFI_CHILL" to "☕ Lo-Fi Soft").forEach { (id, lbl) ->
                                PtChip(lbl, underwaterMode == id, PtCyan) { underwaterMode = id }
                            }
                        }
                        AudioFmtRow(targetAudioFmt) { targetAudioFmt = it }
                    }
                    ProToolId.VIDEO_CAPCUT_TEXT_OVERLAY -> {
                        OutlinedTextField(value = quickTitleText, onValueChange = { quickTitleText = it }, label = { Text(if (isEn) "Title / Caption (RTL)" else "כותרת / כתובית (עברית או אנגלית)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            CapCutTextStyle.entries.forEach { st -> PtChip(if (isEn) st.labelEn else st.labelHe, quickTitleStyle == st, PtPink) { quickTitleStyle = st } }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CapCutOverlayPosition.entries.forEach { p -> PtChip(if (isEn) p.labelEn else p.labelHe, quickTitlePos == p, PtCyan) { quickTitlePos = p } }
                        }
                    }
                    ProToolId.VIDEO_SPEED_RAMP -> {
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("VELOCITY_DROP" to "Velocity Drop ⚡", "FAST_SLOW_FAST" to "Fast→Slow→Fast", "CINEMA_SLOW" to "Cinema Slow-Mo").forEach { (id, lbl) ->
                                PtChip(lbl, rampStyle == id, PtPink) { rampStyle = id }
                            }
                        }
                    }
                    ProToolId.VIDEO_CHROMA_KEY -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PtChip(if (isEn) "Green Screen 🟢" else "מסך ירוק 🟢", chromaColor == "0x00FF00", PtEmerald) { chromaColor = "0x00FF00" }
                            PtChip(if (isEn) "Blue Screen 🔵" else "מסך כחול 🔵", chromaColor == "0x0000FF", PtCyan) { chromaColor = "0x0000FF" }
                        }
                        Text("${if (isEn) "Key Sensitivity" else "רגישות הסרה"}: ${(chromaSim * 100).roundToInt()}%", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = chromaSim, onValueChange = { chromaSim = it }, valueRange = 0.08f..0.42f)
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedExtraUri != null) (if (isEn) "Custom BG Photo Selected ✓" else "נבחרה תמונת רקע ✓") else (if (isEn) "Pick Replacement BG Photo (Optional)" else "בחר תמונת רקע חלופית (אופציונלי)"))
                        }
                    }
                    ProToolId.VIDEO_BEAT_MONTAGE -> {
                        OutlinedButton(onClick = { multiImagePicker.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedImages.isNotEmpty()) "${pickedImages.size} ${if (isEn) "photos ready ✓" else "תמונות מוכנות ✓"}" else (if (isEn) "Pick 3–25 Photos for Beat Montage" else "בחר 3–25 תמונות למונטאז' קצבי"))
                        }
                        OutlinedButton(onClick = { singleDocPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (pickedExtraUri != null) (if (isEn) "Music Track Added ✓" else "נבחר שיר רקע ✓") else (if (isEn) "Pick Beat Music Track" else "בחר שיר קצבי לרקע"))
                        }
                        Text("${if (isEn) "Beat Cut Interval" else "קצב החלפת תמונה"}: ${String.format(Locale.US, "%.2fs", beatSecPerPhoto)}", color = Color.White, fontSize = 10.5.sp)
                        Slider(value = beatSecPerPhoto, onValueChange = { beatSecPerPhoto = it }, valueRange = 0.35f..1.8f)
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_1_1).forEach { r ->
                                PtChip(if (isEn) r.labelEn.substringBefore(" ") else r.labelHe.substringBefore(" "), blurRatio == r, PtCyan) { blurRatio = r }
                            }
                        }
                    }
                    ProToolId.UTIL_OPEN_CAPCUT_STUDIO -> {
                        Text(if (isEn) "Opens the full CapCut-style Multi-Track Video & Audio Studio." else "פותח את מסך העריכה הרב-ערוצי המלא בסגנון CapCut.", fontSize = 11.sp)
                    }
                }
            }
        },
        confirmButton = {
            if (tool != ProToolId.UTIL_MEDIA_INFO && tool != ProToolId.IMG_COLOR_PALETTE && tool != ProToolId.UTIL_LOUDNESS_AUDIT) {
                Button(
                    onClick = {
                        when (tool) {
                            ProToolId.AUDIO_PITCH_TEMPO -> activeItem?.let {
                                val semitoneRatio = Math.pow(2.0, pitchSemitones.toDouble() / 12.0)
                                val atempoCorr = (tempoFactor.toDouble() / semitoneRatio).coerceIn(0.5, 2.0)
                                val chain = "asetrate=44100*${String.format(Locale.US, "%.4f", semitoneRatio)},aresample=44100,atempo=${String.format(Locale.US, "%.3f", atempoCorr)}"
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "PITCH", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_SILENCE_REMOVE -> activeItem?.let {
                                val thr = "${silenceDb.roundToInt()}dB"
                                val dur = String.format(Locale.US, "%.2f", silenceMinSec)
                                val chain = "silenceremove=start_periods=1:start_duration=0.1:start_threshold=$thr:stop_periods=-1:stop_duration=$dur:stop_threshold=$thr"
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "NOSILENCE", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_VOLUME_BOOST -> activeItem?.let {
                                val chain = "volume=${String.format(Locale.US, "%.1f", boostDb)}dB,alimiter=limit=0.95"
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "BOOST", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_5BAND_EQ -> activeItem?.let {
                                val chain = "equalizer=f=60:t=q:w=1:g=${eqBass.roundToInt()},equalizer=f=250:t=q:w=1:g=${eqLowMid.roundToInt()},equalizer=f=1000:t=q:w=1:g=${eqMid.roundToInt()},equalizer=f=4000:t=q:w=1:g=${eqHighMid.roundToInt()},equalizer=f=12000:t=q:w=1:g=${eqTreble.roundToInt()}"
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "EQ", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_REVERB_ECHO -> activeItem?.let {
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "REVERB", reverbPreset.filterExpr, targetAudioFmt)
                            }
                            ProToolId.AUDIO_VOCAL_TOOL -> activeItem?.let {
                                val chain = if (isolateVocals) "highpass=f=250,lowpass=f=3600,stereotools=slev=0.05" else "stereotools=mlev=0.015625"
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, if (isolateVocals) "VOCALS" else "KARAOKE", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_8D_SPATIAL -> activeItem?.let {
                                val chain = "apulsator=hz=${String.format(Locale.US, "%.2f", spatialSpeedHz)},aecho=0.8:0.85:35:0.25"
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "8D", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_DENOISE_VOICE -> activeItem?.let {
                                val chain = "afftdn=nf=-24,highpass=f=80,lowpass=f=12000,loudnorm=I=-16:TP=-1.5:LRA=11"
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "CLEAN", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_LOOPER -> activeItem?.let { SonifyProToolsEngine.runAudioLooper(controller, it, loopReps, targetAudioFmt) }
                            ProToolId.AUDIO_AUTO_SPLIT -> activeItem?.let { SonifyProToolsEngine.runAutoSplitAudio(controller, it, autoSplitSec, targetAudioFmt) }
                            ProToolId.AUDIO_ID3_EDITOR -> activeItem?.let { SonifyProToolsEngine.runLosslessId3TagEditor(controller, it, tagTitle, tagArtist, tagAlbum, tagGenre, tagYear, pickedExtraUri) }

                            ProToolId.VIDEO_EXACT_MB -> activeItem?.let { SonifyProToolsEngine.runExactMbVideoCompressor(controller, it, targetMb, maxVidHeight, false) }
                            ProToolId.VIDEO_WATERMARK -> activeItem?.let { SonifyProToolsEngine.runVideoWatermarkTool(controller, it, wmText, pickedExtraUri, wmPos, wmOpacity, wmSize) }
                            ProToolId.VIDEO_BOOMERANG -> activeItem?.let { SonifyProToolsEngine.runBoomerangOrLoopVideo(controller, it, boomerangMode, loopReps) }
                            ProToolId.VIDEO_SPLIT_PIP -> if (activeItem != null && secondItem != null) SonifyProToolsEngine.runSplitScreenOrPipVideo(controller, activeItem, secondItem, splitMode)
                            ProToolId.VIDEO_BLUR_FIT -> activeItem?.let { SonifyProToolsEngine.runVideoBlurBackgroundFit(controller, it, blurRatio, blurStrength) }
                            ProToolId.VIDEO_SLIDESHOW -> SonifyProToolsEngine.runPhotoSlideshowToVideo(controller, pickedImages, pickedExtraUri, secPerPhoto, blurRatio)
                            ProToolId.VIDEO_TO_FRAMES -> activeItem?.let { SonifyProToolsEngine.runVideoToFrameSequence(controller, it, frameIntervalSec, maxFrames, pdfAsPng) }
                            ProToolId.VIDEO_REVERSE -> activeItem?.let { SonifyProToolsEngine.runVideoTransformTool(controller, it, "REV", "reverse", "areverse") }
                            ProToolId.VIDEO_SLOWMO_TIME -> activeItem?.let {
                                val pts = String.format(Locale.US, "%.3f", 1.0 / vidSpeed.toDouble())
                                val af = when {
                                    vidSpeed <= 0.3f -> "atempo=0.5,atempo=0.5"
                                    vidSpeed < 0.99f -> "atempo=${String.format(Locale.US, "%.2f", vidSpeed)}"
                                    vidSpeed <= 2.0f -> "atempo=${String.format(Locale.US, "%.2f", vidSpeed)}"
                                    vidSpeed <= 4.0f -> "atempo=2.0,atempo=${String.format(Locale.US, "%.2f", vidSpeed / 2f)}"
                                    else -> "atempo=2.0,atempo=2.0,atempo=2.0"
                                }
                                SonifyProToolsEngine.runVideoTransformTool(controller, it, "SPD${vidSpeed}x", "setpts=$pts*PTS", af)
                            }
                            ProToolId.VIDEO_BURN_SRT -> if (activeItem != null && pickedExtraUri != null) SonifyProToolsEngine.runBurnSrtSubtitles(controller, activeItem, pickedExtraUri!!)
                            ProToolId.VIDEO_COLOR_GRADE -> activeItem?.let {
                                val vf = buildString {
                                    append("eq=brightness=${String.format(Locale.US, "%.2f", gradeBright)}:contrast=${String.format(Locale.US, "%.2f", gradeContrast)}:saturation=${String.format(Locale.US, "%.2f", gradeSat)}")
                                    if (gradeSharp > 0.05f) append(",unsharp=5:5:${String.format(Locale.US, "%.2f", gradeSharp)}:5:5:0.0")
                                }
                                SonifyProToolsEngine.runVideoTransformTool(controller, it, "GRADE", vf, "")
                            }

                            ProToolId.IMG_CONVERT -> SonifyProToolsEngine.runBatchImageConvertAndFx(controller, pickedImages, imgFmt, imgQuality, 0)
                            ProToolId.IMG_COMPRESS -> SonifyProToolsEngine.runBatchImageConvertAndFx(controller, pickedImages, ImageOutputFormat.JPG, imgQuality, imgMaxDim, tagLabel = "COMP")
                            ProToolId.IMG_TO_PDF -> SonifyProToolsEngine.runImagesToPdf(controller, pickedImages, pdfTitle)
                            ProToolId.PDF_TO_IMAGES -> pickedExtraUri?.let { SonifyProToolsEngine.runPdfToImages(controller, it, pdfAsPng) }
                            ProToolId.IMG_COLLAGE -> SonifyProToolsEngine.runPhotoCollage(controller, pickedImages, collageLayout)
                            ProToolId.IMG_FX_EDITOR -> SonifyProToolsEngine.runBatchImageConvertAndFx(controller, pickedImages, ImageOutputFormat.JPG, 92, 0, imgRot, imgFlipH, imgFx, imgStamp, "FX")

                            ProToolId.SOC_WHATSAPP -> activeItem?.let { SonifyProToolsEngine.runExactMbVideoCompressor(controller, it, 14.5f, 720, false) }
                            ProToolId.SOC_TIKTOK_REELS -> activeItem?.let { SonifyProToolsEngine.runVideoBlurBackgroundFit(controller, it, ConverterAspectRatio.RATIO_9_16, 20) }
                            ProToolId.SOC_DISCORD -> activeItem?.let { SonifyProToolsEngine.runExactMbVideoCompressor(controller, it, discordTargetMb, 720, false) }
                            ProToolId.SOC_STICKER_WEBP -> activeItem?.let { SonifyProToolsEngine.runAnimatedStickerMaker(controller, it, stickerWebp) }
                            ProToolId.UTIL_STRIP_META -> activeItem?.let { SonifyProToolsEngine.runPrivacyMetadataStripper(controller, it) }
                            ProToolId.UTIL_MULTI_BUNDLE -> activeItem?.let { SonifyProToolsEngine.runMultiFormatBundle(controller, it, bundleType) }

                            // --- NEW AUDIO EXEC (+10) ---
                            ProToolId.AUDIO_NIGHTCORE_SLOWED -> activeItem?.let {
                                val chain = when (viralAudioMode) {
                                    "SLOWED" -> "asetrate=44100*0.84,aresample=44100,aecho=0.8:0.88:60|110:0.42|0.25"
                                    "DAYCORE" -> "asetrate=44100*0.88,aresample=44100"
                                    "SPEDUP" -> "atempo=1.25"
                                    else -> "asetrate=44100*1.24,aresample=44100,atempo=1.02"
                                }
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, viralAudioMode, chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_SUB_BASS -> activeItem?.let {
                                val g = subBassGain.roundToInt()
                                val chain = "equalizer=f=55:t=q:w=0.9:g=$g,bass=g=${(g * 0.6f).roundToInt()}:f=95:w=0.6,alimiter=limit=0.95"
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "SUBBASS", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_STEREO_TOOLS -> activeItem?.let {
                                val chain = when (stereoMode) {
                                    "MONO" -> "pan=mono|c0=0.5*c0+0.5*c1"
                                    "SWAP" -> "pan=stereo|c0=c1|c1=c0"
                                    "SIDE" -> "stereotools=mlev=0.015625:slev=1.4"
                                    else -> "extrastereo=m=1.9"
                                }
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, stereoMode, chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_LUFS_MASTER -> activeItem?.let {
                                val chain = "loudnorm=I=$lufsTarget:TP=-1.0:LRA=11"
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "LUFS${abs(lufsTarget)}", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_VOICE_CHANGER -> activeItem?.let {
                                val chain = when (voiceFxMode) {
                                    "CHIPMUNK" -> "asetrate=44100*1.45,aresample=44100"
                                    "DEEP" -> "asetrate=44100*0.72,aresample=44100,bass=g=6"
                                    "RADIO" -> "highpass=f=450,lowpass=f=2800,acrusher=bits=8:mode=log"
                                    "PHONE" -> "bandpass=f=1500:width_type=h:w=1800,compand"
                                    else -> "afftfilt=real='hypot(re,im)*sin(0)':imag='hypot(re,im)*cos(0)':win_size=512:overlap=0.75"
                                }
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, voiceFxMode, chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_RINGTONE_STUDIO -> activeItem?.let {
                                SonifyProToolsEngine.runAudioRingtoneStudio(controller, it, ringLenSec, ringAutoPeak, ringStartSec, ringAsM4r)
                            }
                            ProToolId.AUDIO_ANALOG_WARMTH -> activeItem?.let {
                                val chain = when (analogMode) {
                                    "TAPE" -> "lowpass=f=11500,bass=g=3:f=120,compand=attacks=0.05:decays=0.2"
                                    "DEESS" -> "equalizer=f=6800:t=q:w=2.0:g=-5,equalizer=f=9200:t=q:w=2.0:g=-4"
                                    else -> "highpass=f=35,lowpass=f=13500,bass=g=4:f=100,equalizer=f=3500:t=q:w=1.2:g=2"
                                }
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, analogMode, chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_CROSSFADE_DJ -> SonifyProToolsEngine.runAudioCrossfadeDjMix(controller, ui.inputQueue, djCrossfadeSec, targetAudioFmt)
                            ProToolId.AUDIO_CHANNEL_SPLIT -> activeItem?.let {
                                val chain = when (channelSplitMode) {
                                    "RIGHT" -> "pan=mono|c0=c1"
                                    "MID" -> "pan=mono|c0=0.5*c0+0.5*c1"
                                    "SIDE" -> "pan=mono|c0=0.5*c0-0.5*c1"
                                    else -> "pan=mono|c0=c0"
                                }
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, "CH_$channelSplitMode", chain, targetAudioFmt)
                            }
                            ProToolId.AUDIO_WAVEFORM_VIDEO -> activeItem?.let {
                                SonifyProToolsEngine.runAudioWaveformVideoPro(controller, it, waveStyleMode, blurRatio, waveColorHex)
                            }

                            // --- NEW VIDEO EXEC (+12) ---
                            ProToolId.VIDEO_STABILIZE -> activeItem?.let {
                                SonifyProToolsEngine.runVideoTransformTool(controller, it, "STAB", "deshake=rx=24:ry=24:edge=mirror", "")
                            }
                            ProToolId.VIDEO_FPS_CONVERT -> activeItem?.let {
                                SonifyProToolsEngine.runVideoTransformTool(controller, it, "${targetFps}FPS", "fps=$targetFps", "")
                            }
                            ProToolId.VIDEO_ASPECT_CROP -> activeItem?.let {
                                val tw = if (blurRatio.w > 0) blurRatio.w else 720
                                val th = if (blurRatio.h > 0) blurRatio.h else 1280
                                val yExpr = when (cropAnchor) {
                                    "TOP" -> "0"
                                    "BOTTOM" -> "ih-$th"
                                    else -> "(ih-$th)/2"
                                }
                                val vf = "scale=$tw:$th:force_original_aspect_ratio=increase,crop=$tw:$th:(iw-$tw)/2:$yExpr"
                                SonifyProToolsEngine.runVideoTransformTool(controller, it, "CROP", vf, "")
                            }
                            ProToolId.VIDEO_ROTATE_FLIP -> activeItem?.let {
                                val parts = mutableListOf<String>()
                                when (vidRotDeg) {
                                    90 -> parts.add("transpose=1")
                                    180 -> parts.add("hflip,vflip")
                                    270 -> parts.add("transpose=2")
                                }
                                if (vidFlipH) parts.add("hflip")
                                if (vidFlipV) parts.add("vflip")
                                if (parts.isEmpty()) parts.add("transpose=1")
                                SonifyProToolsEngine.runVideoTransformTool(controller, it, "ROT", parts.joinToString(","), "")
                            }
                            ProToolId.VIDEO_KEN_BURNS -> pickedExtraUri?.let { photo ->
                                SonifyProToolsEngine.runVideoKenBurnsMotion(controller, photo, activeItem?.takeIf { !it.isVideo }?.uri, kenBurnsMode, kenBurnsDurSec, blurRatio)
                            }
                            ProToolId.VIDEO_CINEMA_BARS -> activeItem?.let {
                                val grainPart = if (cinemaGrain) ",noise=alls=8:allf=t+u" else ""
                                val vf = "drawbox=x=0:y=0:w=iw:h=ih*0.12:color=black@1:t=fill,drawbox=x=0:y=ih*0.88:w=iw:h=ih*0.12:color=black@1:t=fill,vignette=PI/4,eq=contrast=1.08:saturation=1.10$grainPart"
                                SonifyProToolsEngine.runVideoTransformTool(controller, it, "CINEMA21_9", vf, "")
                            }
                            ProToolId.VIDEO_CREATIVE_FX -> activeItem?.let {
                                val vf = when (creativeVfx) {
                                    "GLITCH" -> "rgbashift=rh=-6:bh=6:rv=2:bv=-2,eq=contrast=1.12"
                                    "NEON" -> "edgedetect=low=0.08:high=0.25:mode=colormix"
                                    "THERMAL" -> "format=gray,pseudocolor=preset=heat"
                                    "PIXEL" -> "scale=iw/12:ih/12:flags=neighbor,scale=iw*12:ih*12:flags=neighbor"
                                    else -> "rgbashift=rh=-2:bh=2,eq=contrast=1.12:saturation=1.28,noise=alls=14:allf=t+u"
                                }
                                SonifyProToolsEngine.runVideoTransformTool(controller, it, creativeVfx, vf, "")
                            }
                            ProToolId.VIDEO_PRIVACY_BLUR -> activeItem?.let {
                                SonifyProToolsEngine.runVideoPrivacyBlur(controller, it, privacyRegion, privacyPixelate)
                            }
                            ProToolId.VIDEO_REC_HUD -> activeItem?.let {
                                SonifyProToolsEngine.runVideoRecHudOverlay(controller, it, hudRecLabel, hudDateText)
                            }
                            ProToolId.VIDEO_FREEZE_FRAME -> activeItem?.let {
                                SonifyProToolsEngine.runVideoFreezeFrameMoment(controller, it, freezeAtSec, freezeHoldSec)
                            }
                            ProToolId.VIDEO_MUTE_MIX -> activeItem?.let {
                                if (muteOnlyMode) {
                                    SonifyProToolsEngine.runVideoTransformTool(controller, it, "MUTE", "null", "volume=0")
                                } else if (pickedExtraUri != null) {
                                    controller.setSecondaryAudioUri(pickedExtraUri)
                                    controller.startMuxAudioIntoVideo(mixWithOriginal = false, origVol = 0f, newAudioVol = 1f)
                                }
                            }
                            ProToolId.VIDEO_HDR_TO_SDR -> activeItem?.let {
                                SonifyProToolsEngine.runVideoHdrToSdrTonemap(controller, it, hdrVividBoost)
                            }

                            // --- NEW IMAGE & PDF EXEC (+8) ---
                            ProToolId.IMG_REMOVE_BG -> SonifyProToolsEngine.runImageSmartBackgroundRemove(controller, pickedImages, cutoutSens, cutoutFeather, cutoutBgMode)
                            ProToolId.IMG_CROP_AVATAR -> SonifyProToolsEngine.runImageCropOrCircleAvatar(controller, pickedImages, imgCropMode)
                            ProToolId.IMG_PRIVACY_BLUR -> SonifyProToolsEngine.runImagePrivacyOrStoryFrame(controller, pickedImages, imgPrivMode)
                            ProToolId.IMG_POLAROID_CARD -> SonifyProToolsEngine.runImagePolaroidOrMeme(controller, pickedImages, isPolaroid = true, darkFrame = polaroidDark, topText = "", bottomText = memeBottomText)
                            ProToolId.IMG_WATERMARK_BATCH -> SonifyProToolsEngine.runImageBatchWatermark(controller, pickedImages, wmText, pickedExtraUri, wmPos, wmOpacity)
                            ProToolId.IMG_IG_GRID_SPLIT -> pickedExtraUri?.let { SonifyProToolsEngine.runImageInstagramGridSplit(controller, it, igGridCols, igGridRows) }
                            ProToolId.IMG_MEME_CREATOR -> SonifyProToolsEngine.runImagePolaroidOrMeme(controller, pickedImages, isPolaroid = false, darkFrame = false, topText = memeTopText, bottomText = memeBottomText)
                            ProToolId.PDF_MERGE_COMPRESS -> SonifyProToolsEngine.runPdfMergeAndCompress(controller, pickedPdfs, pdfTitle, imgQuality)

                            // --- NEW ANDROID 17 & CREATOR EXEC (+6) ---
                            ProToolId.A17_HEVC_AV1_ENC -> activeItem?.let { SonifyProToolsEngine.runAndroid17HevcOrVp9Encode(controller, it, a17CodecMode, a17Crf) }
                            ProToolId.SOC_LIVE_WALLPAPER -> activeItem?.let {
                                val vf = "scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,fps=60"
                                SonifyProToolsEngine.runVideoTransformTool(controller, it, "WALL60", vf, "volume=0")
                            }
                            ProToolId.SOC_YT_THUMBNAIL -> SonifyProToolsEngine.runYoutubeThumbnailGenerator(controller, activeItem, pickedExtraUri, thumbTimeSec, thumbHeadline, thumbBadge, android.graphics.Color.rgb(0, 229, 255))
                            ProToolId.UTIL_CHAPTER_SPLIT -> activeItem?.let { SonifyProToolsEngine.runChapterListSplit(controller, it, chaptersInput, targetAudioFmt) }
                            ProToolId.SOC_CREATOR_PACK_X4 -> activeItem?.let { SonifyProToolsEngine.runCreatorExportPackX4(controller, it, thumbHeadline) }

                            ProToolId.AUDIO_VIDEO_TO_AUDIO -> activeItem?.let {
                                SonifyProToolsEngine.runVideoToAudioExtractor(controller, it, targetAudioFmt, v2aBitrate, v2aFastCopy, v2aNormalize, v2aFadeOut)
                            }
                            ProToolId.AUDIO_BATCH_VIDEO_TO_MP3 -> SonifyProToolsEngine.runBatchVideoToAudio(controller, ui.inputQueue, targetAudioFmt, v2aBitrate)
                            ProToolId.AUDIO_UNDERWATER_LOFI -> activeItem?.let {
                                val chain = when (underwaterMode) {
                                    "PARTY_WALL" -> "lowpass=f=320,bass=g=8:f=75,aecho=0.8:0.85:70:0.4"
                                    "LOFI_CHILL" -> "highpass=f=120,lowpass=f=4800,bass=g=3:f=110,aecho=0.8:0.8:32:0.22"
                                    else -> "lowpass=f=520,aecho=0.8:0.88:55:0.42"
                                }
                                SonifyProToolsEngine.runAudioFilterTool(controller, it, underwaterMode, chain, targetAudioFmt)
                            }
                            ProToolId.VIDEO_CAPCUT_TEXT_OVERLAY -> activeItem?.let {
                                SonifyProToolsEngine.runQuickTimedTitleBurn(controller, it, quickTitleText, quickTitleStyle, quickTitlePos, 0f, (it.durationMs / 1000f))
                            }
                            ProToolId.VIDEO_SPEED_RAMP -> activeItem?.let {
                                SonifyProToolsEngine.runVideoSpeedRampVelocity(controller, it, rampStyle)
                            }
                            ProToolId.VIDEO_CHROMA_KEY -> activeItem?.let {
                                SonifyProToolsEngine.runVideoChromaKey(controller, it, pickedExtraUri, chromaColor, chromaSim)
                            }
                            ProToolId.VIDEO_BEAT_MONTAGE -> SonifyProToolsEngine.runPhotoSlideshowToVideo(controller, pickedImages, pickedExtraUri, beatSecPerPhoto, blurRatio)
                            ProToolId.UTIL_OPEN_CAPCUT_STUDIO -> Unit
                            ProToolId.UTIL_MEDIA_INFO, ProToolId.IMG_COLOR_PALETTE, ProToolId.UTIL_LOUDNESS_AUDIT -> Unit
                        }
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = Color.Black),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (isEn) "Run Tool" else "הפעל כלי עכשיו", fontWeight = FontWeight.Black, fontSize = 12.sp)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (isEn) "Close" else "סגור", color = Color(0xFF94A3B8))
            }
        }
    )
}

@Composable
private fun EqBandSlider(label: String, value: Float, onChange: (Float) -> Unit) {
    Column {
        Text("$label: ${String.format("%+.0f dB", value)}", color = Color.White, fontSize = 10.sp)
        Slider(value = value, onValueChange = onChange, valueRange = -12f..12f, modifier = Modifier.height(22.dp))
    }
}

@Composable
private fun AudioFmtRow(selected: ConverterAudioFormat, onSelect: (ConverterAudioFormat) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf(ConverterAudioFormat.MP3, ConverterAudioFormat.M4A, ConverterAudioFormat.WAV, ConverterAudioFormat.FLAC, ConverterAudioFormat.OGG, ConverterAudioFormat.OPUS).forEach { f ->
            PtChip(f.label, selected == f, PtEmerald) { onSelect(f) }
        }
    }
}

@Composable
private fun InfoLine(k: String, v: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(k, color = Color(0xFF8FA2BC), fontSize = 10.sp)
        Text("\u2066$v\u2069", color = Color.White, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PtChip(label: String, active: Boolean, color: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (active) color.copy(alpha = 0.28f) else Color(0xFF0E1522),
        border = BorderStroke(1.dp, if (active) color else PtBorder)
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

private fun categoryAccent(cat: ProToolCategory): Color = when (cat) {
    ProToolCategory.ALL -> PtViolet
    ProToolCategory.AUDIO -> PtEmerald
    ProToolCategory.VIDEO -> PtCyan
    ProToolCategory.IMAGE_PDF -> PtAmber
    ProToolCategory.SOCIAL_UTILS -> PtPink
}

private fun toolIcon(tool: ProToolId): ImageVector = when (tool) {
    ProToolId.AUDIO_PITCH_TEMPO -> Icons.Rounded.Tune
    ProToolId.AUDIO_SILENCE_REMOVE -> Icons.Rounded.GraphicEq
    ProToolId.AUDIO_VOLUME_BOOST -> Icons.Rounded.VolumeUp
    ProToolId.AUDIO_5BAND_EQ -> Icons.Rounded.Equalizer
    ProToolId.AUDIO_REVERB_ECHO -> Icons.Rounded.SurroundSound
    ProToolId.AUDIO_VOCAL_TOOL -> Icons.Rounded.Mic
    ProToolId.AUDIO_8D_SPATIAL -> Icons.Rounded.Headphones
    ProToolId.AUDIO_DENOISE_VOICE -> Icons.Rounded.AutoFixHigh
    ProToolId.AUDIO_LOOPER -> Icons.Rounded.Repeat
    ProToolId.AUDIO_AUTO_SPLIT -> Icons.Rounded.CallSplit
    ProToolId.AUDIO_ID3_EDITOR -> Icons.Rounded.Label
    ProToolId.VIDEO_EXACT_MB -> Icons.Rounded.Compress
    ProToolId.VIDEO_WATERMARK -> Icons.Rounded.BrandingWatermark
    ProToolId.VIDEO_BOOMERANG -> Icons.Rounded.AllInclusive
    ProToolId.VIDEO_SPLIT_PIP -> Icons.Rounded.ViewColumn
    ProToolId.VIDEO_BLUR_FIT -> Icons.Rounded.BlurOn
    ProToolId.VIDEO_SLIDESHOW -> Icons.Rounded.Slideshow
    ProToolId.VIDEO_TO_FRAMES -> Icons.Rounded.PhotoLibrary
    ProToolId.VIDEO_REVERSE -> Icons.Rounded.Replay
    ProToolId.VIDEO_SLOWMO_TIME -> Icons.Rounded.Speed
    ProToolId.VIDEO_BURN_SRT -> Icons.Rounded.Subtitles
    ProToolId.VIDEO_COLOR_GRADE -> Icons.Rounded.Contrast
    ProToolId.IMG_CONVERT -> Icons.Rounded.Image
    ProToolId.IMG_COMPRESS -> Icons.Rounded.PhotoSizeSelectLarge
    ProToolId.IMG_TO_PDF -> Icons.Rounded.PictureAsPdf
    ProToolId.PDF_TO_IMAGES -> Icons.Rounded.Description
    ProToolId.IMG_COLLAGE -> Icons.Rounded.GridView
    ProToolId.IMG_FX_EDITOR -> Icons.Rounded.FilterVintage
    ProToolId.IMG_COLOR_PALETTE -> Icons.Rounded.Palette
    ProToolId.SOC_WHATSAPP -> Icons.Rounded.Send
    ProToolId.SOC_TIKTOK_REELS -> Icons.Rounded.Smartphone
    ProToolId.SOC_DISCORD -> Icons.Rounded.Forum
    ProToolId.SOC_STICKER_WEBP -> Icons.Rounded.EmojiEmotions
    ProToolId.UTIL_STRIP_META -> Icons.Rounded.Security
    ProToolId.UTIL_MEDIA_INFO -> Icons.Rounded.Info
    ProToolId.UTIL_MULTI_BUNDLE -> Icons.Rounded.LibraryAdd
    ProToolId.AUDIO_NIGHTCORE_SLOWED -> Icons.Rounded.Bolt
    ProToolId.AUDIO_SUB_BASS -> Icons.Rounded.Speaker
    ProToolId.AUDIO_STEREO_TOOLS -> Icons.Rounded.SurroundSound
    ProToolId.AUDIO_LUFS_MASTER -> Icons.Rounded.GraphicEq
    ProToolId.AUDIO_VOICE_CHANGER -> Icons.Rounded.RecordVoiceOver
    ProToolId.AUDIO_RINGTONE_STUDIO -> Icons.Rounded.NotificationsActive
    ProToolId.AUDIO_ANALOG_WARMTH -> Icons.Rounded.Album
    ProToolId.AUDIO_CROSSFADE_DJ -> Icons.Rounded.QueueMusic
    ProToolId.AUDIO_CHANNEL_SPLIT -> Icons.Rounded.CompareArrows
    ProToolId.AUDIO_WAVEFORM_VIDEO -> Icons.Rounded.Waves
    ProToolId.VIDEO_STABILIZE -> Icons.Rounded.CenterFocusStrong
    ProToolId.VIDEO_FPS_CONVERT -> Icons.Rounded.SlowMotionVideo
    ProToolId.VIDEO_ASPECT_CROP -> Icons.Rounded.Crop
    ProToolId.VIDEO_ROTATE_FLIP -> Icons.Rounded.Rotate90DegreesCw
    ProToolId.VIDEO_KEN_BURNS -> Icons.Rounded.ZoomIn
    ProToolId.VIDEO_CINEMA_BARS -> Icons.Rounded.Theaters
    ProToolId.VIDEO_CREATIVE_FX -> Icons.Rounded.AutoAwesome
    ProToolId.VIDEO_PRIVACY_BLUR -> Icons.Rounded.BlurCircular
    ProToolId.VIDEO_REC_HUD -> Icons.Rounded.Videocam
    ProToolId.VIDEO_FREEZE_FRAME -> Icons.Rounded.Pause
    ProToolId.VIDEO_MUTE_MIX -> Icons.Rounded.VolumeOff
    ProToolId.VIDEO_HDR_TO_SDR -> Icons.Rounded.HdrOn
    ProToolId.IMG_REMOVE_BG -> Icons.Rounded.AutoFixNormal
    ProToolId.IMG_CROP_AVATAR -> Icons.Rounded.AccountCircle
    ProToolId.IMG_PRIVACY_BLUR -> Icons.Rounded.GridOn
    ProToolId.IMG_POLAROID_CARD -> Icons.Rounded.Photo
    ProToolId.IMG_WATERMARK_BATCH -> Icons.Rounded.Copyright
    ProToolId.IMG_IG_GRID_SPLIT -> Icons.Rounded.ViewModule
    ProToolId.IMG_MEME_CREATOR -> Icons.Rounded.TextFields
    ProToolId.PDF_MERGE_COMPRESS -> Icons.Rounded.FileCopy
    ProToolId.A17_HEVC_AV1_ENC -> Icons.Rounded.Memory
    ProToolId.SOC_LIVE_WALLPAPER -> Icons.Rounded.Wallpaper
    ProToolId.SOC_YT_THUMBNAIL -> Icons.Rounded.SmartDisplay
    ProToolId.UTIL_CHAPTER_SPLIT -> Icons.Rounded.FormatListNumbered
    ProToolId.SOC_CREATOR_PACK_X4 -> Icons.Rounded.RocketLaunch
    ProToolId.UTIL_LOUDNESS_AUDIT -> Icons.Rounded.Analytics
    ProToolId.AUDIO_VIDEO_TO_AUDIO -> Icons.Rounded.Audiotrack
    ProToolId.AUDIO_BATCH_VIDEO_TO_MP3 -> Icons.Rounded.LibraryMusic
    ProToolId.AUDIO_UNDERWATER_LOFI -> Icons.Rounded.WaterDrop
    ProToolId.VIDEO_CAPCUT_TEXT_OVERLAY -> Icons.Rounded.Title
    ProToolId.VIDEO_SPEED_RAMP -> Icons.Rounded.Speed
    ProToolId.VIDEO_CHROMA_KEY -> Icons.Rounded.FilterFrames
    ProToolId.VIDEO_BEAT_MONTAGE -> Icons.Rounded.Slideshow
    ProToolId.UTIL_OPEN_CAPCUT_STUDIO -> Icons.Rounded.Movie
}

private fun formatToolDuration(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val h = sec / 3600L
    val m = (sec % 3600L) / 60L
    val s = sec % 60L
    return if (h > 0L) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}
