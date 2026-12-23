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
private val PtEmerald = omniBeatGlassSafeColor(Color(0xFF22C55E))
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

@Stable
private class ProToolWorkstationState(activeItem: ConverterInputFile?) {
    var pitchSemitones by mutableFloatStateOf(0f)
    var tempoFactor by mutableFloatStateOf(1.0f)
    var silenceDb by mutableFloatStateOf(-35f)
    var silenceMinSec by mutableFloatStateOf(0.5f)
    var boostDb by mutableFloatStateOf(8f)
    var eqBass by mutableFloatStateOf(4f)
    var eqLowMid by mutableFloatStateOf(0f)
    var eqMid by mutableFloatStateOf(0f)
    var eqHighMid by mutableFloatStateOf(2f)
    var eqTreble by mutableFloatStateOf(3f)
    var reverbPreset by mutableStateOf(ReverbRoomPreset.HALL)
    var isolateVocals by mutableStateOf(false)
    var spatialSpeedHz by mutableFloatStateOf(0.14f)
    var loopReps by mutableIntStateOf(3)
    var autoSplitSec by mutableIntStateOf(60)
    var targetAudioFmt by mutableStateOf(ConverterAudioFormat.MP3)
    var tagTitle by mutableStateOf(activeItem?.detectedTitle.orEmpty())
    var tagArtist by mutableStateOf(activeItem?.detectedArtist.orEmpty())
    var tagAlbum by mutableStateOf(activeItem?.detectedAlbum.orEmpty())
    var tagGenre by mutableStateOf("")
    var tagYear by mutableStateOf("")
    var targetMb by mutableFloatStateOf(15f)
    var maxVidHeight by mutableIntStateOf(720)
    var wmText by mutableStateOf("OmniBeat")
    var wmPos by mutableStateOf(WatermarkPosition.BOTTOM_RIGHT)
    var wmOpacity by mutableFloatStateOf(0.85f)
    var wmSize by mutableFloatStateOf(1.0f)
    var boomerangMode by mutableStateOf(true)
    var splitMode by mutableStateOf("HSTACK")
    var blurRatio by mutableStateOf(ConverterAspectRatio.RATIO_9_16)
    var blurStrength by mutableIntStateOf(18)
    var secPerPhoto by mutableFloatStateOf(3f)
    var frameIntervalSec by mutableFloatStateOf(2f)
    var maxFrames by mutableIntStateOf(10)
    var vidSpeed by mutableFloatStateOf(0.5f)
    var gradeBright by mutableFloatStateOf(0.05f)
    var gradeContrast by mutableFloatStateOf(1.12f)
    var gradeSat by mutableFloatStateOf(1.25f)
    var gradeSharp by mutableFloatStateOf(0.6f)
    var imgFmt by mutableStateOf(ImageOutputFormat.JPG)
    var imgQuality by mutableIntStateOf(80)
    var imgMaxDim by mutableIntStateOf(1920)
    var pdfTitle by mutableStateOf("Sonify_Document")
    var pdfAsPng by mutableStateOf(true)
    var collageLayout by mutableStateOf("SQUARE")
    var imgFx by mutableStateOf(ImageFxFilter.GRAYSCALE)
    var imgRot by mutableIntStateOf(0)
    var imgFlipH by mutableStateOf(false)
    var imgStamp by mutableStateOf("")
    var stickerWebp by mutableStateOf(true)
    var discordTargetMb by mutableFloatStateOf(8f)
    var bundleType by mutableStateOf(if (activeItem?.isVideo == true) "VIDEO_TRIO" else "AUDIO_TRIO")
    var viralAudioMode by mutableStateOf("NIGHTCORE")
    var subBassGain by mutableFloatStateOf(9f)
    var stereoMode by mutableStateOf("WIDE")
    var lufsTarget by mutableIntStateOf(-14)
    var voiceFxMode by mutableStateOf("ROBOT")
    var ringLenSec by mutableFloatStateOf(30f)
    var ringAutoPeak by mutableStateOf(true)
    var ringStartSec by mutableFloatStateOf(0f)
    var ringAsM4r by mutableStateOf(false)
    var analogMode by mutableStateOf("VINYL")
    var djCrossfadeSec by mutableFloatStateOf(4f)
    var channelSplitMode by mutableStateOf("LEFT")
    var waveStyleMode by mutableStateOf("WAVE")
    var waveColorHex by mutableStateOf("0x00E5FF")
    var targetFps by mutableIntStateOf(60)
    var cropAnchor by mutableStateOf("CENTER")
    var vidRotDeg by mutableIntStateOf(90)
    var vidFlipH by mutableStateOf(false)
    var vidFlipV by mutableStateOf(false)
    var kenBurnsMode by mutableStateOf("ZOOM_IN")
    var kenBurnsDurSec by mutableFloatStateOf(8f)
    var cinemaGrain by mutableStateOf(true)
    var creativeVfx by mutableStateOf("VHS")
    var privacyRegion by mutableStateOf("CENTER")
    var privacyPixelate by mutableStateOf(false)
    var hudRecLabel by mutableStateOf("REC")
    var hudDateText by mutableStateOf("HD • 60FPS • OMNIBEAT")
    var freezeAtSec by mutableFloatStateOf(3f)
    var freezeHoldSec by mutableFloatStateOf(3f)
    var muteOnlyMode by mutableStateOf(true)
    var hdrVividBoost by mutableStateOf(true)
    var cutoutSens by mutableFloatStateOf(0.55f)
    var cutoutFeather by mutableFloatStateOf(1.6f)
    var cutoutBgMode by mutableStateOf("TRANSPARENT")
    var imgCropMode by mutableStateOf("CIRCLE_PNG")
    var imgPrivMode by mutableStateOf("STORY_BLUR")
    var polaroidDark by mutableStateOf(false)
    var memeTopText by mutableStateOf("")
    var memeBottomText by mutableStateOf("")
    var igGridCols by mutableIntStateOf(3)
    var igGridRows by mutableIntStateOf(3)
    var a17CodecMode by mutableStateOf("HEVC")
    var a17Crf by mutableIntStateOf(26)
    var thumbTimeSec by mutableFloatStateOf(2f)
    var thumbHeadline by mutableStateOf("")
    var thumbBadge by mutableStateOf("NEW HD")
    var chaptersInput by mutableStateOf("0:00 Intro\n0:30 Verse 1\n1:15 Chorus")
    var v2aBitrate by mutableIntStateOf(320)
    var v2aFastCopy by mutableStateOf(false)
    var v2aNormalize by mutableStateOf(true)
    var v2aFadeOut by mutableFloatStateOf(0f)
    var underwaterMode by mutableStateOf("UNDERWATER")
    var quickTitleText by mutableStateOf("כותרת הסרטון")
    var quickTitleStyle by mutableStateOf(CapCutTextStyle.DARK_PILL)
    var quickTitlePos by mutableStateOf(CapCutOverlayPosition.BOTTOM)
    var rampStyle by mutableStateOf("VELOCITY_DROP")
    var chromaColor by mutableStateOf("0x00FF00")
    var chromaSim by mutableFloatStateOf(0.22f)
    var beatSecPerPhoto by mutableFloatStateOf(0.65f)
    var isAuditing by mutableStateOf(false)
    var pickedExtraUri by mutableStateOf<Uri?>(null)
    var pickedImages by mutableStateOf<List<Uri>>(emptyList())
    var extractedPalette by mutableStateOf<List<Pair<Int, String>>>(emptyList())
    var pickedPdfs by mutableStateOf<List<Uri>>(emptyList())
    var inspectorReport by mutableStateOf<MediaInspectorReport?>(null)
    var auditReport by mutableStateOf<LoudnessAndHardwareReport?>(null)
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
    val activeItem = ui.inputQueue.firstOrNull()
    val accent = categoryAccent(tool.category)
    val s = remember(tool, activeItem?.id) { ProToolWorkstationState(activeItem) }

    LaunchedEffect(tool, activeItem?.uri) {
        if (tool == ProToolId.UTIL_MEDIA_INFO && activeItem != null) {
            s.inspectorReport = withContext(Dispatchers.IO) {
                SonifyProToolsEngine.inspectMediaDeep(context, activeItem)
            }
        }
        if (tool == ProToolId.UTIL_LOUDNESS_AUDIT || tool == ProToolId.A17_HEVC_AV1_ENC) {
            s.isAuditing = true
            s.auditReport = withContext(Dispatchers.IO) {
                SonifyProToolsEngine.inspectLoudnessAndAndroid17Hardware(
                    context,
                    if (tool == ProToolId.UTIL_LOUDNESS_AUDIT) activeItem else null
                )
            }
            s.isAuditing = false
        }
    }

    val multiImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) s.pickedImages = uris
    }
    val multiPdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) s.pickedPdfs = uris
    }
    val singleDocPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            s.pickedExtraUri = uri
            if (tool == ProToolId.IMG_COLOR_PALETTE) {
                s.extractedPalette = SonifyProToolsEngine.extractImageColorPalette(context, uri)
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
                            text = activeItem?.let { "⁦${it.displayName}⁩" } ?: (if (isEn) "No media file selected" else "לא נבחר קובץ מדיה"),
                            color = if (activeItem != null) Color.White else PtAmber,
                            fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                        )
                        PtChip(if (isEn) "Pick" else "בחר", true, accent) { onPickPrimaryMedia() }
                    }
                }

                val pickImgs: (Array<String>) -> Unit = { multiImagePicker.launch(it) }
                val pickPdfs: (Array<String>) -> Unit = { multiPdfPicker.launch(it) }
                val pickDoc: (Array<String>) -> Unit = { singleDocPicker.launch(it) }
                when (tool.category) {
                    ProToolCategory.AUDIO -> ProToolAudioBody(tool, s, ui, controller, isEn, pickImgs, pickPdfs, pickDoc)
                    ProToolCategory.VIDEO -> ProToolVideoBody(tool, s, ui, controller, isEn, pickImgs, pickPdfs, pickDoc)
                    ProToolCategory.IMAGE_PDF -> ProToolImagePdfBody(tool, s, ui, controller, isEn, pickImgs, pickPdfs, pickDoc)
                    ProToolCategory.SOCIAL_UTILS, ProToolCategory.ALL -> ProToolSocialUtilsBody(tool, s, ui, controller, isEn, pickImgs, pickPdfs, pickDoc)
                }
            }
        },
        confirmButton = {
            if (tool != ProToolId.UTIL_MEDIA_INFO && tool != ProToolId.IMG_COLOR_PALETTE && tool != ProToolId.UTIL_LOUDNESS_AUDIT) {
                Button(
                    onClick = {
                        when (tool.category) {
                            ProToolCategory.AUDIO -> executeAudioProTool(tool, s, ui, controller)
                            ProToolCategory.VIDEO -> executeVideoProTool(tool, s, ui, controller)
                            ProToolCategory.IMAGE_PDF -> executeImagePdfProTool(tool, s, ui, controller)
                            ProToolCategory.SOCIAL_UTILS, ProToolCategory.ALL -> executeSocialUtilsProTool(tool, s, ui, controller)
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
private fun ProToolAudioBody(
    tool: ProToolId,
    s: ProToolWorkstationState,
    ui: ConverterUiState,
    controller: SonifyMediaConverterController,
    isEn: Boolean,
    onPickImages: (Array<String>) -> Unit,
    onPickPdfs: (Array<String>) -> Unit,
    onPickDoc: (Array<String>) -> Unit
) {
    val activeItem = ui.inputQueue.firstOrNull()
    val secondItem = ui.inputQueue.getOrNull(1)
    val clipboard = LocalClipboardManager.current
    when (tool) {
        ProToolId.AUDIO_PITCH_TEMPO -> {
            Text("${if (isEn) "Pitch" else "טון (חצאי טונים)"}: ${String.format("%+.0f", s.pitchSemitones)} st", color = Color.White, fontSize = 11.sp)
            Slider(value = s.pitchSemitones, onValueChange = { s.pitchSemitones = it.roundToInt().toFloat() }, valueRange = -12f..12f)
            Text("${if (isEn) "Tempo / Speed" else "מהירות"}: ${String.format("%.2fx", s.tempoFactor)}", color = Color.White, fontSize = 11.sp)
            Slider(value = s.tempoFactor, onValueChange = { s.tempoFactor = (it * 20).roundToInt() / 20f }, valueRange = 0.5f..2.0f)
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_SILENCE_REMOVE -> {
            Text("${if (isEn) "Silence Threshold" else "סף שקט"}: ${s.silenceDb.roundToInt()} dB", color = Color.White, fontSize = 11.sp)
            Slider(value = s.silenceDb, onValueChange = { s.silenceDb = it }, valueRange = -55f..-18f)
            Text("${if (isEn) "Min Silence Gap" else "משך שתיקה מינימלי"}: ${String.format("%.1fs", s.silenceMinSec)}", color = Color.White, fontSize = 11.sp)
            Slider(value = s.silenceMinSec, onValueChange = { s.silenceMinSec = (it * 10).roundToInt() / 10f }, valueRange = 0.2f..2.5f)
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_VOLUME_BOOST -> {
            val pct = (Math.pow(10.0, s.boostDb / 20.0) * 100.0).roundToInt()
            Text("${if (isEn) "Boost" else "הגברה"}: +${s.boostDb.roundToInt()} dB (~${pct}%) + Limiter", color = PtEmerald, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            Slider(value = s.boostDb, onValueChange = { s.boostDb = it }, valueRange = 2f..18f)
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_5BAND_EQ -> {
            EqBandSlider("60Hz (Sub/Bass)", s.eqBass) { s.eqBass = it }
            EqBandSlider("250Hz (Low-Mid)", s.eqLowMid) { s.eqLowMid = it }
            EqBandSlider("1kHz (Vocals)", s.eqMid) { s.eqMid = it }
            EqBandSlider("4kHz (Clarity)", s.eqHighMid) { s.eqHighMid = it }
            EqBandSlider("12kHz (Treble)", s.eqTreble) { s.eqTreble = it }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_REVERB_ECHO -> {
            Text(if (isEn) "Room / Space:" else "בחר חלל / הד:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
            ReverbRoomPreset.entries.forEach { p ->
                PtChip(if (isEn) p.labelEn else p.labelHe, s.reverbPreset == p, PtViolet) { s.reverbPreset = p }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_VOCAL_TOOL -> {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip(if (isEn) "Remove Vocals (Karaoke)" else "הסר שירה (קריוקי)", !s.isolateVocals, PtEmerald) { s.isolateVocals = false }
                PtChip(if (isEn) "Isolate Vocals" else "הדגש שירה בלבד", s.isolateVocals, PtCyan) { s.isolateVocals = true }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_8D_SPATIAL -> {
            Text("${if (isEn) "Rotation Speed" else "מהירות סיבוב 8D"}: ${String.format("%.2f Hz", s.spatialSpeedHz)}", color = Color.White, fontSize = 11.sp)
            Slider(value = s.spatialSpeedHz, onValueChange = { s.spatialSpeedHz = (it * 50).roundToInt() / 50f }, valueRange = 0.06f..0.40f)
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_DENOISE_VOICE -> {
            Text(if (isEn) "Applies FFT noise reduction, 80Hz high-pass rumble cut, 12kHz hiss filter & -16 LUFS broadcast loudness."
            else "מפעיל ניקוי רעשי רקע (FFT), חיתוך רעשי רוח נמוכים והדגשת קול פודקאסט מאוזן (-16 LUFS).", fontSize = 11.sp)
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_LOOPER -> {
            Text("${if (isEn) "Repeat Count" else "מספר חזרות"}: x${s.loopReps}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(2, 3, 4, 5, 8, 10).forEach { r -> PtChip("x$r", s.loopReps == r, PtEmerald) { s.loopReps = r } }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_AUTO_SPLIT -> {
            Text("${if (isEn) "Part Length" else "אורך כל פרק"}: ${s.autoSplitSec}s", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(30 to "30s", 60 to "1m", 180 to "3m", 300 to "5m", 600 to "10m").forEach { (secVal, lbl) ->
                    PtChip(lbl, s.autoSplitSec == secVal, PtAmber) { s.autoSplitSec = secVal }
                }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_ID3_EDITOR -> {
            OutlinedTextField(value = s.tagTitle, onValueChange = { s.tagTitle = it }, label = { Text(if (isEn) "Title" else "שם שיר", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.tagArtist, onValueChange = { s.tagArtist = it }, label = { Text(if (isEn) "Artist" else "אמן", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.tagAlbum, onValueChange = { s.tagAlbum = it }, label = { Text(if (isEn) "Album" else "אלבום", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = s.tagGenre, onValueChange = { s.tagGenre = it }, label = { Text(if (isEn) "Genre" else "ז'אנר", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = s.tagYear, onValueChange = { s.tagYear = it }, label = { Text(if (isEn) "Year" else "שנה", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.weight(1f))
            }
            OutlinedButton(onClick = { onPickDoc(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Image, null, tint = PtAmber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (s.pickedExtraUri != null) (if (isEn) "New Cover Selected ✓" else "נבחרה עטיפה חדשה ✓") else (if (isEn) "Replace Cover Art (Optional)" else "החלף תמונת שיר (אופציונלי)"), fontSize = 11.sp)
            }
        }
        ProToolId.AUDIO_NIGHTCORE_SLOWED -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("NIGHTCORE" to "Nightcore ⚡", "SLOWED" to "Slowed+Reverb 🌙", "DAYCORE" to "Daycore", "SPEDUP" to "Sped Up 1.25x").forEach { (id, lbl) ->
                    PtChip(lbl, s.viralAudioMode == id, PtPink) { s.viralAudioMode = id }
                }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_SUB_BASS -> {
            Text("${if (isEn) "Sub-Bass Boost" else "חיזוק Sub-Bass (65Hz)"}: +${s.subBassGain.roundToInt()} dB", color = Color.White, fontSize = 11.sp)
            Slider(value = s.subBassGain, onValueChange = { s.subBassGain = it }, valueRange = 3f..16f)
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_STEREO_TOOLS -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("WIDE" to (if (isEn) "Ultra Wide" else "במה רחבה"), "MONO" to "Mono", "SWAP" to (if (isEn) "Swap L/R" else "החלף L↔R"), "SIDE" to "Side Only").forEach { (id, lbl) ->
                    PtChip(lbl, s.stereoMode == id, PtEmerald) { s.stereoMode = id }
                }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_LUFS_MASTER -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(-14 to "Spotify/YT (-14)", -16 to "Podcast (-16)", -9 to "Club Loud (-9)").forEach { (v, lbl) ->
                    PtChip(lbl, s.lufsTarget == v, PtEmerald) { s.lufsTarget = v }
                }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_VOICE_CHANGER -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("ROBOT" to "🤖 רובוט", "CHIPMUNK" to "🐿 צ'יפמאנק", "DEEP" to "👹 עמוק", "RADIO" to "📻 רדיו 1950", "PHONE" to "📞 טלפון").forEach { (id, lbl) ->
                    PtChip(lbl, s.voiceFxMode == id, PtViolet) { s.voiceFxMode = id }
                }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_RINGTONE_STUDIO -> {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip(if (isEn) "Auto-Detect Peak ⚡" else "זיהוי שיא אוטומטי ⚡", s.ringAutoPeak, PtPink) { s.ringAutoPeak = true }
                PtChip(if (isEn) "Manual Start" else "התחלה ידנית", !s.ringAutoPeak, PtCyan) { s.ringAutoPeak = false }
            }
            if (!s.ringAutoPeak) {
                val maxS = ((activeItem?.durationMs ?: 120_000L) / 1000f).coerceAtLeast(30f)
                Text("${if (isEn) "Start" else "התחלה"}: ${s.ringStartSec.roundToInt()}s", color = Color.White, fontSize = 11.sp)
                Slider(value = s.ringStartSec.coerceIn(0f, maxS), onValueChange = { s.ringStartSec = it }, valueRange = 0f..maxS)
            }
            Text("${if (isEn) "Duration" else "אורך"}: ${s.ringLenSec.roundToInt()}s", color = Color.White, fontSize = 11.sp)
            Slider(value = s.ringLenSec, onValueChange = { s.ringLenSec = it }, valueRange = 10f..39f)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip("MP3 (Android)", !s.ringAsM4r, PtEmerald) { s.ringAsM4r = false }
                PtChip("M4R (iPhone)", s.ringAsM4r, PtAmber) { s.ringAsM4r = true }
            }
        }
        ProToolId.AUDIO_ANALOG_WARMTH -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("VINYL" to "ויניל חם", "TAPE" to "קלטת קסטה", "DEESS" to "ריכוך צרידות De-Ess").forEach { (id, lbl) ->
                    PtChip(lbl, s.analogMode == id, PtAmber) { s.analogMode = id }
                }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_CROSSFADE_DJ -> {
            Text(
                text = if (ui.inputQueue.size >= 2) (if (isEn) "${ui.inputQueue.size} tracks ready in queue for seamless DJ mix ✓" else "${ui.inputQueue.size} שירים מוכנים בתור למיזוג DJ רציף ✓")
                else (if (isEn) "Pick 2 or more audio files in the queue above" else "בחר 2 שירים או יותר בתור למעלה כדי למזג ב-Crossfade"),
                color = if (ui.inputQueue.size >= 2) PtEmerald else PtAmber, fontSize = 11.sp
            )
            Text("Crossfade: ${String.format(Locale.US, "%.1fs", s.djCrossfadeSec)}", color = Color.White, fontSize = 11.sp)
            Slider(value = s.djCrossfadeSec, onValueChange = { s.djCrossfadeSec = it }, valueRange = 1f..8f)
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_CHANNEL_SPLIT -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("LEFT" to "Left (L)", "RIGHT" to "Right (R)", "MID" to "Mid (Center)", "SIDE" to "Side (Diff)").forEach { (id, lbl) ->
                    PtChip(lbl, s.channelSplitMode == id, PtCyan) { s.channelSplitMode = id }
                }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.AUDIO_WAVEFORM_VIDEO -> {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("WAVE" to (if (isEn) "Waveform" else "גל קול"), "SPECTRUM" to (if (isEn) "Spectrum" else "ספקטרום"), "BARS" to "CQT Bars").forEach { (id, lbl) ->
                    PtChip(lbl, s.waveStyleMode == id, PtCyan) { s.waveStyleMode = id }
                }
            }
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_1_1).forEach { r ->
                    PtChip(if (isEn) r.labelEn.substringBefore(" ") else r.labelHe.substringBefore(" "), s.blurRatio == r, PtViolet) { s.blurRatio = r }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("0x00E5FF" to "Cyan", "0x22C55E" to "Green", "0xFF2E93" to "Pink", "0xFFB020" to "Gold").forEach { (hex, lbl) ->
                    PtChip(lbl, s.waveColorHex == hex, PtEmerald) { s.waveColorHex = hex }
                }
            }
        }
        ProToolId.AUDIO_VIDEO_TO_AUDIO -> {
            Text(if (isEn) "Extract studio-grade audio from any MP4/MKV/MOV/WEBM video:" else "חלץ פסקול נקי ואיכותי מכל סרטון וידאו:", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
            if (!s.targetAudioFmt.isLossless) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(128, 192, 256, 320).forEach { b -> PtChip("${b}k", s.v2aBitrate == b, PtCyan) { s.v2aBitrate = b } }
                }
            }
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                PtChip(if (isEn) "Normalize -14 LUFS" else "נרמול -14 LUFS", s.v2aNormalize, PtEmerald) { s.v2aNormalize = !s.v2aNormalize; if (s.v2aNormalize) s.v2aFastCopy = false }
                if (s.targetAudioFmt == ConverterAudioFormat.M4A) {
                    PtChip(if (isEn) "Fast Copy ⚡" else "חילוץ מהיר ⚡", s.v2aFastCopy, PtAmber) { s.v2aFastCopy = !s.v2aFastCopy; if (s.v2aFastCopy) s.v2aNormalize = false }
                }
                listOf(0f to "Fade 0", 2f to "Fade Out 2s").forEach { (f, lbl) ->
                    PtChip(lbl, abs(s.v2aFadeOut - f) < 0.05f, PtViolet) { s.v2aFadeOut = f; if (f > 0f) s.v2aFastCopy = false }
                }
            }
        }
        ProToolId.AUDIO_BATCH_VIDEO_TO_MP3 -> {
            Text(
                text = if (isEn) "${ui.inputQueue.size} file(s) in queue will be converted to audio in 1 tap."
                else "${ui.inputQueue.size} קבצים בתור יומרו כולם לאודיו בבת אחת!",
                color = PtEmerald, fontSize = 11.sp, fontWeight = FontWeight.Bold
            )
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
            if (!s.targetAudioFmt.isLossless) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(128, 192, 256, 320).forEach { b -> PtChip("${b}k", s.v2aBitrate == b, PtCyan) { s.v2aBitrate = b } }
                }
            }
        }
        ProToolId.AUDIO_UNDERWATER_LOFI -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("UNDERWATER" to (if (isEn) "🌊 Underwater" else "🌊 תת-ימי"), "PARTY_WALL" to (if (isEn) "🚪 Outside Club" else "🚪 מחוץ למסיבה"), "LOFI_CHILL" to "☕ Lo-Fi Soft").forEach { (id, lbl) ->
                    PtChip(lbl, s.underwaterMode == id, PtCyan) { s.underwaterMode = id }
                }
            }
            AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        else -> Unit
    }
}

@Composable
private fun ProToolVideoBody(
    tool: ProToolId,
    s: ProToolWorkstationState,
    ui: ConverterUiState,
    controller: SonifyMediaConverterController,
    isEn: Boolean,
    onPickImages: (Array<String>) -> Unit,
    onPickPdfs: (Array<String>) -> Unit,
    onPickDoc: (Array<String>) -> Unit
) {
    val activeItem = ui.inputQueue.firstOrNull()
    val secondItem = ui.inputQueue.getOrNull(1)
    val clipboard = LocalClipboardManager.current
    when (tool) {
        ProToolId.VIDEO_EXACT_MB -> {
            Text("${if (isEn) "Target Size" else "גודל יעד מדויק"}: ${s.targetMb.roundToInt()} MB", color = PtCyan, fontSize = 12.sp, fontWeight = FontWeight.Black)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(5f, 8f, 15f, 25f, 50f, 100f).forEach { mb -> PtChip("${mb.toInt()}MB", abs(s.targetMb - mb) < 0.5f, PtCyan) { s.targetMb = mb } }
            }
            Slider(value = s.targetMb, onValueChange = { s.targetMb = it.roundToInt().toFloat() }, valueRange = 2f..150f)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(0 to "מקורי", 1080 to "1080p", 720 to "720p", 480 to "480p").forEach { (h, lbl) ->
                    PtChip(lbl, s.maxVidHeight == h, PtEmerald) { s.maxVidHeight = h }
                }
            }
        }
        ProToolId.VIDEO_WATERMARK -> {
            OutlinedTextField(value = s.wmText, onValueChange = { s.wmText = it }, label = { Text(if (isEn) "Watermark Text (RTL Supported)" else "טקסט סימן מים (תומך עברית)", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { onPickDoc(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Image, null, tint = PtCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (s.pickedExtraUri != null) (if (isEn) "Logo Image Selected ✓" else "נבחר לוגו תמונה ✓") else (if (isEn) "Or Pick Logo Image (PNG)" else "או בחר תמונת לוגו מהגלריה"), fontSize = 11.sp)
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                WatermarkPosition.entries.forEach { pos -> PtChip(if (isEn) pos.labelEn else pos.labelHe, s.wmPos == pos, PtCyan) { s.wmPos = pos } }
            }
            Text("${if (isEn) "Opacity" else "שקיפות"}: ${(s.wmOpacity * 100).toInt()}% • ${if (isEn) "Size" else "גודל"}: ${String.format("%.1fx", s.wmSize)}", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.wmOpacity, onValueChange = { s.wmOpacity = it }, valueRange = 0.2f..1.0f)
            Slider(value = s.wmSize, onValueChange = { s.wmSize = it }, valueRange = 0.6f..1.8f)
        }
        ProToolId.VIDEO_BOOMERANG -> {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip(if (isEn) "Boomerang (Fwd+Rev)" else "בומרנג (קדימה+אחורה)", s.boomerangMode, PtPink) { s.boomerangMode = true }
                PtChip(if (isEn) "Loop Video" else "לופ חוזר", !s.boomerangMode, PtCyan) { s.boomerangMode = false }
            }
            if (!s.boomerangMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(2, 3, 4, 5).forEach { r -> PtChip("x$r", s.loopReps == r, PtCyan) { s.loopReps = r } }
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
                PtChip(if (isEn) "Side-by-Side" else "זה לצד זה", s.splitMode == "HSTACK", PtCyan) { s.splitMode = "HSTACK" }
                PtChip(if (isEn) "Top / Bottom" else "למעלה / למטה", s.splitMode == "VSTACK", PtCyan) { s.splitMode = "VSTACK" }
                PtChip("PiP (בפינה)", s.splitMode == "PIP", PtViolet) { s.splitMode = "PIP" }
            }
        }
        ProToolId.VIDEO_BLUR_FIT -> {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_1_1, ConverterAspectRatio.RATIO_4_5, ConverterAspectRatio.RATIO_16_9).forEach { r ->
                    PtChip(if (isEn) r.labelEn else r.labelHe, s.blurRatio == r, PtCyan) { s.blurRatio = r }
                }
            }
            Text("${if (isEn) "Background Blur" else "עוצמת טשטוש רקע"}: ${s.blurStrength}", color = Color.White, fontSize = 11.sp)
            Slider(value = s.blurStrength.toFloat(), onValueChange = { s.blurStrength = it.roundToInt() }, valueRange = 8f..36f)
        }
        ProToolId.VIDEO_SLIDESHOW -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Collections, null, tint = PtCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (s.pickedImages.isNotEmpty()) (if (isEn) "${s.pickedImages.size} Photos Selected ✓" else "נבחרו ${s.pickedImages.size} תמונות ✓") else (if (isEn) "Pick Photos from Gallery" else "בחר תמונות למצגת מהגלריה"), fontSize = 11.sp)
            }
            OutlinedButton(onClick = { onPickDoc(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.MusicNote, null, tint = PtEmerald, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (s.pickedExtraUri != null) (if (isEn) "Background Music Added ✓" else "נבחרה מוזיקת רקע ✓") else (if (isEn) "Add Music Track (Optional)" else "הוסף שיר רקע (אופציונלי)"), fontSize = 11.sp)
            }
            Text("${if (isEn) "Seconds per photo" else "שניות לכל תמונה"}: ${String.format("%.1fs", s.secPerPhoto)}", color = Color.White, fontSize = 11.sp)
            Slider(value = s.secPerPhoto, onValueChange = { s.secPerPhoto = (it * 2).roundToInt() / 2f }, valueRange = 1f..8f)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_1_1).forEach { r ->
                    PtChip(if (isEn) r.labelEn else r.labelHe, s.blurRatio == r, PtCyan) { s.blurRatio = r }
                }
            }
        }
        ProToolId.VIDEO_TO_FRAMES -> {
            Text("${if (isEn) "Every" else "פריים כל"}: ${String.format("%.1fs", s.frameIntervalSec)} • ${if (isEn) "Max" else "מקסימום"}: ${s.maxFrames}", color = Color.White, fontSize = 11.sp)
            Slider(value = s.frameIntervalSec, onValueChange = { s.frameIntervalSec = (it * 2).roundToInt() / 2f }, valueRange = 0.5f..10f)
            Slider(value = s.maxFrames.toFloat(), onValueChange = { s.maxFrames = it.roundToInt() }, valueRange = 3f..20f)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip("PNG (Lossless)", s.pdfAsPng, PtViolet) { s.pdfAsPng = true }
                PtChip("JPG", !s.pdfAsPng, PtViolet) { s.pdfAsPng = false }
            }
        }
        ProToolId.VIDEO_REVERSE -> {
            Text(if (isEn) "Reverses both video frames and audio track cleanly into MP4." else "הופך את הווידאו והשמע אחורה מהסוף להתחלה לקובץ MP4.", fontSize = 11.sp)
        }
        ProToolId.VIDEO_SLOWMO_TIME -> {
            Text("${if (isEn) "Speed" else "מהירות"}: ${String.format("%.2fx", s.vidSpeed)}", color = PtCyan, fontSize = 12.sp, fontWeight = FontWeight.Black)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(0.25f to "0.25x Slow", 0.5f to "0.5x Slow", 2f to "2x Fast", 4f to "4x Lapse", 8f to "8x Hyper").forEach { (spdVal, lbl) ->
                    PtChip(lbl, abs(s.vidSpeed - spdVal) < 0.05f, PtCyan) { s.vidSpeed = spdVal }
                }
            }
        }
        ProToolId.VIDEO_BURN_SRT -> {
            OutlinedButton(onClick = { onPickDoc(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Subtitles, null, tint = PtCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (s.pickedExtraUri != null) (if (isEn) "SRT Subtitle File Selected ✓" else "קובץ כתוביות .srt נבחר ✓") else (if (isEn) "Pick .SRT Subtitle File" else "בחר קובץ כתוביות .srt מהמכשיר"), fontSize = 11.sp)
            }
        }
        ProToolId.VIDEO_COLOR_GRADE -> {
            Text("${if (isEn) "Brightness" else "בהירות"}: ${String.format("%+.2f", s.gradeBright)}", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.gradeBright, onValueChange = { s.gradeBright = it }, valueRange = -0.35f..0.35f)
            Text("${if (isEn) "Contrast" else "ניגודיות"}: ${String.format("%.2f", s.gradeContrast)}", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.gradeContrast, onValueChange = { s.gradeContrast = it }, valueRange = 0.6f..1.8f)
            Text("${if (isEn) "Saturation" else "רוויה"}: ${String.format("%.2f", s.gradeSat)}", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.gradeSat, onValueChange = { s.gradeSat = it }, valueRange = 0f..2.2f)
            Text("${if (isEn) "Sharpness" else "חדות"}: ${String.format("%.1f", s.gradeSharp)}", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.gradeSharp, onValueChange = { s.gradeSharp = it }, valueRange = 0f..2.0f)
        }
        ProToolId.VIDEO_STABILIZE -> {
            Text(if (isEn) "Applies FFmpeg deshake optical smoothing to reduce handheld camera shake." else "מפעיל ייצוב אופטי (deshake) להחלקת רעידות צילום ביד.", fontSize = 11.sp)
        }
        ProToolId.VIDEO_FPS_CONVERT -> {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(24 to "24fps Cinema", 30 to "30fps Std", 60 to "60fps Smooth").forEach { (fps, lbl) ->
                    PtChip(lbl, s.targetFps == fps, PtCyan) { s.targetFps = fps }
                }
            }
        }
        ProToolId.VIDEO_ASPECT_CROP -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_1_1, ConverterAspectRatio.RATIO_4_5, ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_21_9).forEach { r ->
                    PtChip(if (isEn) r.labelEn.substringBefore(" ") else r.labelHe.substringBefore(" "), s.blurRatio == r, PtCyan) { s.blurRatio = r }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("TOP" to (if (isEn) "Top" else "עליון"), "CENTER" to (if (isEn) "Center" else "מרכז"), "BOTTOM" to (if (isEn) "Bottom" else "תחתון")).forEach { (a, lbl) ->
                    PtChip(lbl, s.cropAnchor == a, PtAmber) { s.cropAnchor = a }
                }
            }
        }
        ProToolId.VIDEO_ROTATE_FLIP -> {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(0, 90, 180, 270).forEach { d -> PtChip("${d}°", s.vidRotDeg == d, PtCyan) { s.vidRotDeg = d } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip(if (isEn) "Flip H ↔" else "מראה ↔", s.vidFlipH, PtViolet) { s.vidFlipH = !s.vidFlipH }
                PtChip(if (isEn) "Flip V ↕" else "היפוך ↕", s.vidFlipV, PtViolet) { s.vidFlipV = !s.vidFlipV }
            }
        }
        ProToolId.VIDEO_KEN_BURNS -> {
            OutlinedButton(onClick = { onPickDoc(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedExtraUri != null) (if (isEn) "Photo Selected ✓" else "נבחרה תמונה ✓") else (if (isEn) "Pick Photo for Motion" else "בחר תמונה לאנימציית זום"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("ZOOM_IN" to "Zoom In", "ZOOM_OUT" to "Zoom Out", "PAN_RIGHT" to "Pan →").forEach { (m, lbl) ->
                    PtChip(lbl, s.kenBurnsMode == m, PtCyan) { s.kenBurnsMode = m }
                }
            }
            Text("${if (isEn) "Duration" else "משך"}: ${s.kenBurnsDurSec.roundToInt()}s", color = Color.White, fontSize = 11.sp)
            Slider(value = s.kenBurnsDurSec, onValueChange = { s.kenBurnsDurSec = it }, valueRange = 4f..16f)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_1_1).forEach { r ->
                    PtChip(if (isEn) r.labelEn.substringBefore(" ") else r.labelHe.substringBefore(" "), s.blurRatio == r, PtAmber) { s.blurRatio = r }
                }
            }
        }
        ProToolId.VIDEO_CINEMA_BARS -> {
            Text(if (isEn) "Adds 21:9 cinema black bars, soft dark vignette & subtle film contrast." else "מוסיף פסי קולנוע 21:9, וינייט קולנועי וניגודיות סרט.", fontSize = 11.sp)
            PtChip(if (isEn) "Add Film Grain ✓" else "הוסף מרקם פילם (Grain) ✓", s.cinemaGrain, PtAmber) { s.cinemaGrain = !s.cinemaGrain }
        }
        ProToolId.VIDEO_CREATIVE_FX -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("VHS" to "VHS Retro", "GLITCH" to "RGB Glitch", "NEON" to "Neon Edge", "THERMAL" to "Thermal", "PIXEL" to "Pixelate").forEach { (id, lbl) ->
                    PtChip(lbl, s.creativeVfx == id, PtPink) { s.creativeVfx = id }
                }
            }
        }
        ProToolId.VIDEO_PRIVACY_BLUR -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("TOP" to (if (isEn) "Top Strip" else "חלק עליון"), "CENTER" to (if (isEn) "Center" else "מרכז"), "BOTTOM" to (if (isEn) "Bottom" else "חלק תחתון"), "FULL" to (if (isEn) "Full Video" else "כל המסך")).forEach { (r, lbl) ->
                    PtChip(lbl, s.privacyRegion == r, PtCyan) { s.privacyRegion = r }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip(if (isEn) "Smooth Blur" else "טשטוש חלק", !s.privacyPixelate, PtViolet) { s.privacyPixelate = false }
                PtChip(if (isEn) "Mosaic Pixelate" else "פיקסול צנזורה", s.privacyPixelate, PtPink) { s.privacyPixelate = true }
            }
        }
        ProToolId.VIDEO_REC_HUD -> {
            OutlinedTextField(value = s.hudRecLabel, onValueChange = { s.hudRecLabel = it }, label = { Text("REC Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.hudDateText, onValueChange = { s.hudDateText = it }, label = { Text(if (isEn) "Bottom Stamp" else "חותמת תחתונה (תאריך/טקסט)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        ProToolId.VIDEO_FREEZE_FRAME -> {
            val maxS = ((activeItem?.durationMs ?: 30_000L) / 1000f).coerceAtLeast(2f)
            Text("${if (isEn) "Freeze At" else "הקפא בשנייה"}: ${String.format(Locale.US, "%.1fs", s.freezeAtSec)}", color = Color.White, fontSize = 11.sp)
            Slider(value = s.freezeAtSec.coerceIn(0.3f, maxS), onValueChange = { s.freezeAtSec = it }, valueRange = 0.3f..maxS)
            Text("${if (isEn) "Hold Duration" else "משך הקפאה"}: ${String.format(Locale.US, "%.1fs", s.freezeHoldSec)}", color = Color.White, fontSize = 11.sp)
            Slider(value = s.freezeHoldSec, onValueChange = { s.freezeHoldSec = it }, valueRange = 1f..6f)
        }
        ProToolId.VIDEO_MUTE_MIX -> {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip(if (isEn) "Mute Video Audio 🔇" else "השתק סאונד 🔇", s.muteOnlyMode, PtRed) { s.muteOnlyMode = true }
                PtChip(if (isEn) "Replace Soundtrack 🎵" else "החלף פסקול 🎵", !s.muteOnlyMode, PtEmerald) { s.muteOnlyMode = false }
            }
            if (!s.muteOnlyMode) {
                OutlinedButton(onClick = { onPickDoc(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (s.pickedExtraUri != null) (if (isEn) "Audio Ready ✓" else "נבחר קובץ אודיו ✓") else (if (isEn) "Pick Replacement Audio" else "בחר קובץ אודיו להחלפה"))
                }
            }
        }
        ProToolId.VIDEO_HDR_TO_SDR -> {
            Text(if (isEn) "Converts 10-bit HLG/PQ HDR videos (Android 15–17 cameras) into accurate, vivid BT.709 SDR." else "ממיר סרטוני HDR 10-bit (ממצלמות אנדרואיד 15–17) ל-SDR BT.709 חד ועשיר ללא צבעים דהויים.", fontSize = 11.sp)
            PtChip(if (isEn) "Extra Vivid Boost ✓" else "חיזוק צבע וניגודיות ✓", s.hdrVividBoost, PtCyan) { s.hdrVividBoost = !s.hdrVividBoost }
        }
        ProToolId.VIDEO_CAPCUT_TEXT_OVERLAY -> {
            OutlinedTextField(value = s.quickTitleText, onValueChange = { s.quickTitleText = it }, label = { Text(if (isEn) "Title / Caption (RTL)" else "כותרת / כתובית (עברית או אנגלית)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                CapCutTextStyle.entries.forEach { st -> PtChip(if (isEn) st.labelEn else st.labelHe, s.quickTitleStyle == st, PtPink) { s.quickTitleStyle = st } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CapCutOverlayPosition.entries.forEach { p -> PtChip(if (isEn) p.labelEn else p.labelHe, s.quickTitlePos == p, PtCyan) { s.quickTitlePos = p } }
            }
        }
        ProToolId.VIDEO_SPEED_RAMP -> {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("VELOCITY_DROP" to "Velocity Drop ⚡", "FAST_SLOW_FAST" to "Fast→Slow→Fast", "CINEMA_SLOW" to "Cinema Slow-Mo").forEach { (id, lbl) ->
                    PtChip(lbl, s.rampStyle == id, PtPink) { s.rampStyle = id }
                }
            }
        }
        ProToolId.VIDEO_CHROMA_KEY -> {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip(if (isEn) "Green Screen 🟢" else "מסך ירוק 🟢", s.chromaColor == "0x00FF00", PtEmerald) { s.chromaColor = "0x00FF00" }
                PtChip(if (isEn) "Blue Screen 🔵" else "מסך כחול 🔵", s.chromaColor == "0x0000FF", PtCyan) { s.chromaColor = "0x0000FF" }
            }
            Text("${if (isEn) "Key Sensitivity" else "רגישות הסרה"}: ${(s.chromaSim * 100).roundToInt()}%", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.chromaSim, onValueChange = { s.chromaSim = it }, valueRange = 0.08f..0.42f)
            OutlinedButton(onClick = { onPickDoc(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedExtraUri != null) (if (isEn) "Custom BG Photo Selected ✓" else "נבחרה תמונת רקע ✓") else (if (isEn) "Pick Replacement BG Photo (Optional)" else "בחר תמונת רקע חלופית (אופציונלי)"))
            }
        }
        ProToolId.VIDEO_BEAT_MONTAGE -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "photos ready ✓" else "תמונות מוכנות ✓"}" else (if (isEn) "Pick 3–25 Photos for Beat Montage" else "בחר 3–25 תמונות למונטאז' קצבי"))
            }
            OutlinedButton(onClick = { onPickDoc(arrayOf("audio/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedExtraUri != null) (if (isEn) "Music Track Added ✓" else "נבחר שיר רקע ✓") else (if (isEn) "Pick Beat Music Track" else "בחר שיר קצבי לרקע"))
            }
            Text("${if (isEn) "Beat Cut Interval" else "קצב החלפת תמונה"}: ${String.format(Locale.US, "%.2fs", s.beatSecPerPhoto)}", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.beatSecPerPhoto, onValueChange = { s.beatSecPerPhoto = it }, valueRange = 0.35f..1.8f)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(ConverterAspectRatio.RATIO_9_16, ConverterAspectRatio.RATIO_16_9, ConverterAspectRatio.RATIO_1_1).forEach { r ->
                    PtChip(if (isEn) r.labelEn.substringBefore(" ") else r.labelHe.substringBefore(" "), s.blurRatio == r, PtCyan) { s.blurRatio = r }
                }
            }
        }
        else -> Unit
    }
}

@Composable
private fun ProToolImagePdfBody(
    tool: ProToolId,
    s: ProToolWorkstationState,
    ui: ConverterUiState,
    controller: SonifyMediaConverterController,
    isEn: Boolean,
    onPickImages: (Array<String>) -> Unit,
    onPickPdfs: (Array<String>) -> Unit,
    onPickDoc: (Array<String>) -> Unit
) {
    val activeItem = ui.inputQueue.firstOrNull()
    val secondItem = ui.inputQueue.getOrNull(1)
    val clipboard = LocalClipboardManager.current
    when (tool) {
        ProToolId.IMG_CONVERT -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Collections, null, tint = PtAmber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "Images ✓" else "תמונות נבחרו ✓"}" else (if (isEn) "Pick 1 or Multiple Images" else "בחר תמונה או עשרות תמונות"), fontSize = 11.sp)
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                ImageOutputFormat.entries.forEach { f -> PtChip(f.label, s.imgFmt == f, PtAmber) { s.imgFmt = f } }
            }
            if (s.imgFmt == ImageOutputFormat.JPG || s.imgFmt == ImageOutputFormat.WEBP) {
                Text("${if (isEn) "Quality" else "איכות"}: ${s.imgQuality}%", color = Color.White, fontSize = 11.sp)
                Slider(value = s.imgQuality.toFloat(), onValueChange = { s.imgQuality = it.roundToInt() }, valueRange = 30f..100f)
            }
        }
        ProToolId.IMG_COMPRESS -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "Images ✓" else "תמונות נבחרו ✓"}" else (if (isEn) "Pick Images to Compress" else "בחר תמונות לדחיסה"), fontSize = 11.sp)
            }
            Text("${if (isEn) "Compression Quality" else "איכות דחיסה"}: ${s.imgQuality}%", color = PtAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Slider(value = s.imgQuality.toFloat(), onValueChange = { s.imgQuality = it.roundToInt() }, valueRange = 15f..95f)
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(0 to "מקורי", 2560 to "2K", 1920 to "1080p", 1280 to "720p", 800 to "800px").forEach { (px, lbl) ->
                    PtChip(lbl, s.imgMaxDim == px, PtCyan) { s.imgMaxDim = px }
                }
            }
        }
        ProToolId.IMG_TO_PDF -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.PictureAsPdf, null, tint = PtRed, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "Pages Ready ✓" else "תמונות מוכנות ✓"}" else (if (isEn) "Pick Images for PDF Pages" else "בחר תמונות שיהפכו לעמודי PDF"), fontSize = 11.sp)
            }
            OutlinedTextField(value = s.pdfTitle, onValueChange = { s.pdfTitle = it }, label = { Text(if (isEn) "PDF File Name" else "שם קובץ ה-PDF", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        ProToolId.PDF_TO_IMAGES -> {
            OutlinedButton(onClick = { onPickDoc(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.PictureAsPdf, null, tint = PtAmber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (s.pickedExtraUri != null) (if (isEn) "PDF Selected ✓" else "קובץ PDF נבחר ✓") else (if (isEn) "Pick PDF File" else "בחר קובץ PDF מהמכשיר"), fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip("PNG (חדות מקסימלית)", s.pdfAsPng, PtAmber) { s.pdfAsPng = true }
                PtChip("JPG (קל)", !s.pdfAsPng, PtAmber) { s.pdfAsPng = false }
            }
        }
        ProToolId.IMG_COLLAGE -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "Photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick 2–4 Photos" else "בחר 2 עד 4 תמונות לקולאז'"), fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip(if (isEn) "Square Grid (1:1)" else "ריבוע (1:1)", s.collageLayout == "SQUARE", PtAmber) { s.collageLayout = "SQUARE" }
                PtChip(if (isEn) "Portrait (3:4)" else "אנכי (3:4)", s.collageLayout == "VERTICAL", PtAmber) { s.collageLayout = "VERTICAL" }
            }
        }
        ProToolId.IMG_FX_EDITOR -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "Images ✓" else "תמונות ✓"}" else (if (isEn) "Pick Images to Edit" else "בחר תמונות לעריכה"), fontSize = 11.sp)
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ImageFxFilter.entries.forEach { f -> PtChip(if (isEn) f.labelEn else f.labelHe, s.imgFx == f, PtPink) { s.imgFx = f } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(0, 90, 180, 270).forEach { d -> PtChip("${d}°", s.imgRot == d, PtAmber) { s.imgRot = d } }
                PtChip(if (isEn) "Flip H" else "מראה", s.imgFlipH, PtViolet) { s.imgFlipH = !s.imgFlipH }
            }
            OutlinedTextField(value = s.imgStamp, onValueChange = { s.imgStamp = it }, label = { Text(if (isEn) "Text Stamp (Optional)" else "טקסט על התמונה (אופציונלי)", fontSize = 10.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        ProToolId.IMG_COLOR_PALETTE -> {
            OutlinedButton(onClick = { onPickDoc(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Palette, null, tint = PtPink, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text(if (isEn) "Pick Image to Extract HEX Colors" else "בחר תמונה לשליפת צבעי HEX", fontSize = 11.sp)
            }
            if (s.extractedPalette.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.extractedPalette.forEach { (rgb, hex) ->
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
        ProToolId.IMG_REMOVE_BG -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "photos selected ✓" else "תמונות נבחרו ✓"}" else (if (isEn) "Pick Photo(s) to Cut Background" else "בחר תמונה/ות לחיתוך רקע"))
            }
            Text("${if (isEn) "Cutout Sensitivity" else "רגישות חיתוך"}: ${(s.cutoutSens * 100).roundToInt()}%", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.cutoutSens, onValueChange = { s.cutoutSens = it }, valueRange = 0.25f..0.85f)
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("TRANSPARENT" to (if (isEn) "Transparent PNG" else "שקוף PNG"), "WHITE" to (if (isEn) "White BG" else "רקע לבן"), "BLACK" to (if (isEn) "Dark Studio" else "אולפן כהה"), "STUDIO_BLUE" to (if (isEn) "Blue BG" else "כחול")).forEach { (id, lbl) ->
                    PtChip(lbl, s.cutoutBgMode == id, PtAmber) { s.cutoutBgMode = id }
                }
            }
        }
        ProToolId.IMG_CROP_AVATAR -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Photo(s)" else "בחר תמונה/ות"))
            }
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("CIRCLE_PNG" to "⭕ Avatar PNG", "1:1" to "1:1", "4:5" to "4:5", "9:16" to "9:16", "16:9" to "16:9").forEach { (id, lbl) ->
                    PtChip(lbl, s.imgCropMode == id, PtAmber) { s.imgCropMode = id }
                }
            }
        }
        ProToolId.IMG_PRIVACY_BLUR -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Photo(s)" else "בחר תמונה/ות"))
            }
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("STORY_BLUR" to "9:16 Story Blur", "PIXEL_TOP" to (if (isEn) "Pixel Top" else "פיקסל למעלה"), "PIXEL_CENTER" to (if (isEn) "Pixel Center" else "פיקסל מרכז"), "PIXEL_BOTTOM" to (if (isEn) "Pixel Bottom" else "פיקסל למטה")).forEach { (id, lbl) ->
                    PtChip(lbl, s.imgPrivMode == id, PtPink) { s.imgPrivMode = id }
                }
            }
        }
        ProToolId.IMG_POLAROID_CARD -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Photo(s)" else "בחר תמונה/ות"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip(if (isEn) "Classic White" else "לבן קלאסי", !s.polaroidDark, PtAmber) { s.polaroidDark = false }
                PtChip(if (isEn) "Dark Luxe" else "שחור יוקרתי", s.polaroidDark, PtViolet) { s.polaroidDark = true }
            }
            OutlinedTextField(value = s.memeBottomText, onValueChange = { s.memeBottomText = it }, label = { Text(if (isEn) "Polaroid Caption (RTL)" else "כיתוב מתחת לתמונה (עברית/אנגלית)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        ProToolId.IMG_WATERMARK_BATCH -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Photos for Watermark" else "בחר תמונות לסימן מים"))
            }
            OutlinedTextField(value = s.wmText, onValueChange = { s.wmText = it }, label = { Text(if (isEn) "Watermark Text" else "טקסט סימן מים") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { onPickDoc(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedExtraUri != null) (if (isEn) "Logo PNG Selected ✓" else "נבחר לוגו ✓") else (if (isEn) "Or Pick Logo Image" else "או בחר תמונת לוגו"))
            }
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                WatermarkPosition.entries.forEach { pos -> PtChip(if (isEn) pos.labelEn else pos.labelHe, s.wmPos == pos, PtAmber) { s.wmPos = pos } }
            }
        }
        ProToolId.IMG_IG_GRID_SPLIT -> {
            OutlinedButton(onClick = { onPickDoc(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedExtraUri != null) (if (isEn) "Photo Selected ✓" else "תמונה נבחרה ✓") else (if (isEn) "Pick 1 Photo to Split" else "בחר תמונה אחת לפיצול"))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip("3×3 (9)", s.igGridCols == 3 && s.igGridRows == 3, PtAmber) { s.igGridCols = 3; s.igGridRows = 3 }
                PtChip("3×2 (6)", s.igGridCols == 3 && s.igGridRows == 2, PtAmber) { s.igGridCols = 3; s.igGridRows = 2 }
                PtChip("3×1 (3)", s.igGridCols == 3 && s.igGridRows == 1, PtAmber) { s.igGridCols = 3; s.igGridRows = 1 }
                PtChip("2×2 (4)", s.igGridCols == 2 && s.igGridRows == 2, PtAmber) { s.igGridCols = 2; s.igGridRows = 2 }
            }
        }
        ProToolId.IMG_MEME_CREATOR -> {
            OutlinedButton(onClick = { onPickImages(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedImages.isNotEmpty()) "${s.pickedImages.size} ${if (isEn) "photos ✓" else "תמונות ✓"}" else (if (isEn) "Pick Meme Photo" else "בחר תמונה למם"))
            }
            OutlinedTextField(value = s.memeTopText, onValueChange = { s.memeTopText = it }, label = { Text(if (isEn) "Top Caption" else "כותרת עליונה") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.memeBottomText, onValueChange = { s.memeBottomText = it }, label = { Text(if (isEn) "Bottom Caption" else "כותרת תחתונה") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        ProToolId.PDF_MERGE_COMPRESS -> {
            OutlinedButton(onClick = { onPickPdfs(arrayOf("application/pdf")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedPdfs.isNotEmpty()) "${s.pickedPdfs.size} ${if (isEn) "PDF files selected ✓" else "קובצי PDF נבחרו ✓"}" else (if (isEn) "Pick 1 or Multiple PDF Files" else "בחר קובץ PDF אחד או יותר לאיחוד/כיווץ"))
            }
            OutlinedTextField(value = s.pdfTitle, onValueChange = { s.pdfTitle = it }, label = { Text(if (isEn) "Output PDF Name" else "שם קובץ ה-PDF המאוחד") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("${if (isEn) "Compression Quality" else "איכות כיווץ"}: ${s.imgQuality}%", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.imgQuality.toFloat(), onValueChange = { s.imgQuality = it.roundToInt() }, valueRange = 45f..95f)
        }
        else -> Unit
    }
}

@Composable
private fun ProToolSocialUtilsBody(
    tool: ProToolId,
    s: ProToolWorkstationState,
    ui: ConverterUiState,
    controller: SonifyMediaConverterController,
    isEn: Boolean,
    onPickImages: (Array<String>) -> Unit,
    onPickPdfs: (Array<String>) -> Unit,
    onPickDoc: (Array<String>) -> Unit
) {
    val activeItem = ui.inputQueue.firstOrNull()
    val secondItem = ui.inputQueue.getOrNull(1)
    val clipboard = LocalClipboardManager.current
    when (tool) {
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
                PtChip("Discord Free (<8MB)", s.discordTargetMb < 12f, PtViolet) { s.discordTargetMb = 7.5f }
                PtChip("Discord Nitro (<25MB)", s.discordTargetMb >= 12f, PtCyan) { s.discordTargetMb = 24f }
            }
        }
        ProToolId.SOC_STICKER_WEBP -> {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip("WebP Animated (512px)", s.stickerWebp, PtEmerald) { s.stickerWebp = true }
                PtChip("GIF Animated (512px)", !s.stickerWebp, PtAmber) { s.stickerWebp = false }
            }
        }
        ProToolId.UTIL_STRIP_META -> {
            Text(if (isEn) "Removes GPS coordinates, camera model, device info & embedded tags without re-encoding video/audio."
            else "מסיר מיקום GPS, דגם מצלמה, תוכנה ותגיות מזהות מהקובץ ללא איבוד איכות.", fontSize = 11.sp)
        }
        ProToolId.UTIL_MEDIA_INFO -> {
            val rep = s.inspectorReport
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
                PtChip("MP3 + M4A + WAV", s.bundleType == "AUDIO_TRIO", PtEmerald) { s.bundleType = "AUDIO_TRIO" }
                PtChip("MP4 + MP3 + GIF", s.bundleType == "VIDEO_TRIO", PtCyan) { s.bundleType = "VIDEO_TRIO" }
            }
        }
        ProToolId.A17_HEVC_AV1_ENC -> {
            s.auditReport?.let { rep ->
                Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(Color(0xFF0A101C)).padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    InfoLine("OS", rep.androidVersionLabel)
                    InfoLine("HW Encoders", rep.hwCodecsSummary)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PtChip("HEVC (H.265 MP4)", s.a17CodecMode == "HEVC", PtCyan) { s.a17CodecMode = "HEVC" }
                PtChip("VP9 (WebM)", s.a17CodecMode == "VP9", PtViolet) { s.a17CodecMode = "VP9" }
            }
            Text("CRF (${if (isEn) "Lower = Higher Quality" else "נמוך = איכות גבוהה"}): ${s.a17Crf}", color = Color.White, fontSize = 10.5.sp)
            Slider(value = s.a17Crf.toFloat(), onValueChange = { s.a17Crf = it.roundToInt() }, valueRange = 20f..34f)
        }
        ProToolId.SOC_LIVE_WALLPAPER -> {
            Text(if (isEn) "Exports a smooth muted 9:16 (1080×1920) 60fps MP4 tailored for Android Lockscreen Live Wallpapers." else "מייצא סרטון 9:16 (1080×1920) מושתק וחלק ב-60fps מותאם במיוחד לרקע חי במסך הנעילה.", fontSize = 11.sp)
        }
        ProToolId.SOC_YT_THUMBNAIL -> {
            OutlinedButton(onClick = { onPickDoc(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
                Text(if (s.pickedExtraUri != null) (if (isEn) "Custom Photo Selected ✓" else "נבחרה תמונה ✓") else (if (isEn) "Optional: Pick Photo (or uses Video Frame)" else "אופציונלי: בחר תמונה (או יצלם פריים מהווידאו)"))
            }
            if (s.pickedExtraUri == null && activeItem != null) {
                val maxS = (activeItem.durationMs / 1000f).coerceAtLeast(5f)
                Text("${if (isEn) "Frame Timestamp" else "שנייה בסרטון"}: ${s.thumbTimeSec.roundToInt()}s", color = Color.White, fontSize = 10.5.sp)
                Slider(value = s.thumbTimeSec.coerceIn(0f, maxS), onValueChange = { s.thumbTimeSec = it }, valueRange = 0f..maxS)
            }
            OutlinedTextField(value = s.thumbHeadline, onValueChange = { s.thumbHeadline = it }, label = { Text(if (isEn) "Big Headline" else "כותרת גדולה על הטאמבנייל") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = s.thumbBadge, onValueChange = { s.thumbBadge = it }, label = { Text(if (isEn) "Corner Badge" else "תגית בפינה (למשל חדש / HD)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        ProToolId.UTIL_CHAPTER_SPLIT -> {
            Text(if (isEn) "One chapter per line (MM:SS Name):" else "הדבק פרק אחד בכל שורה (למשל 0:00 פתיח):", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
            OutlinedTextField(value = s.chaptersInput, onValueChange = { s.chaptersInput = it }, minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
            if (activeItem?.isVideo != true) AudioFmtRow(s.targetAudioFmt) { s.targetAudioFmt = it }
        }
        ProToolId.SOC_CREATOR_PACK_X4 -> {
            Text(if (isEn) "Exports 4 creator deliverables in 1 tap: Reels 9:16 + WhatsApp <15MB + MP3 + 1280×720 Thumbnail!" else "מייצא 4 קבצים מוכנים לפרסום בלחיצה אחת: Reels 9:16 + WhatsApp + MP3 + טאמבנייל HD!", fontSize = 11.sp)
            OutlinedTextField(value = s.thumbHeadline, onValueChange = { s.thumbHeadline = it }, label = { Text(if (isEn) "Thumbnail Headline (optional)" else "כותרת לטאמבנייל (אופציונלי)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        ProToolId.UTIL_LOUDNESS_AUDIT -> {
            if (s.isAuditing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = PtCyan)
                    Text(if (isEn) "Scanning EBU R128 LUFS & Hardware Codecs..." else "סורק עוצמת LUFS וקודקי חומרה של המכשיר...", fontSize = 11.sp)
                }
            } else {
                s.auditReport?.let { rep ->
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
        ProToolId.UTIL_OPEN_CAPCUT_STUDIO -> {
            Text(if (isEn) "Opens the full CapCut-style Multi-Track Video & Audio Studio." else "פותח את מסך העריכה הרב-ערוצי המלא בסגנון CapCut.", fontSize = 11.sp)
        }
        else -> Unit
    }
}

private fun executeAudioProTool(
    tool: ProToolId,
    s: ProToolWorkstationState,
    ui: ConverterUiState,
    controller: SonifyMediaConverterController
) {
    val activeItem = ui.inputQueue.firstOrNull()
    val secondItem = ui.inputQueue.getOrNull(1)
    when (tool) {
        ProToolId.AUDIO_PITCH_TEMPO -> activeItem?.let {
            val semitoneRatio = Math.pow(2.0, s.pitchSemitones.toDouble() / 12.0)
            val atempoCorr = (s.tempoFactor.toDouble() / semitoneRatio).coerceIn(0.5, 2.0)
            val chain = "asetrate=44100*${String.format(Locale.US, "%.4f", semitoneRatio)},aresample=44100,atempo=${String.format(Locale.US, "%.3f", atempoCorr)}"
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "PITCH", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_SILENCE_REMOVE -> activeItem?.let {
            val thr = "${s.silenceDb.roundToInt()}dB"
            val dur = String.format(Locale.US, "%.2f", s.silenceMinSec)
            val chain = "silenceremove=start_periods=1:start_duration=0.1:start_threshold=$thr:stop_periods=-1:stop_duration=$dur:stop_threshold=$thr"
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "NOSILENCE", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_VOLUME_BOOST -> activeItem?.let {
            val chain = "volume=${String.format(Locale.US, "%.1f", s.boostDb)}dB,alimiter=limit=0.95"
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "BOOST", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_5BAND_EQ -> activeItem?.let {
            val chain = "equalizer=f=60:t=q:w=1:g=${s.eqBass.roundToInt()},equalizer=f=250:t=q:w=1:g=${s.eqLowMid.roundToInt()},equalizer=f=1000:t=q:w=1:g=${s.eqMid.roundToInt()},equalizer=f=4000:t=q:w=1:g=${s.eqHighMid.roundToInt()},equalizer=f=12000:t=q:w=1:g=${s.eqTreble.roundToInt()}"
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "EQ", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_REVERB_ECHO -> activeItem?.let {
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "REVERB", s.reverbPreset.filterExpr, s.targetAudioFmt)
        }
        ProToolId.AUDIO_VOCAL_TOOL -> activeItem?.let {
            val chain = if (s.isolateVocals) "highpass=f=250,lowpass=f=3600,stereotools=slev=0.05" else "stereotools=mlev=0.015625"
            SonifyProToolsEngine.runAudioFilterTool(controller, it, if (s.isolateVocals) "VOCALS" else "KARAOKE", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_8D_SPATIAL -> activeItem?.let {
            val chain = "apulsator=hz=${String.format(Locale.US, "%.2f", s.spatialSpeedHz)},aecho=0.8:0.85:35:0.25"
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "8D", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_DENOISE_VOICE -> activeItem?.let {
            val chain = "afftdn=nf=-24,highpass=f=80,lowpass=f=12000,loudnorm=I=-16:TP=-1.5:LRA=11"
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "CLEAN", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_LOOPER -> activeItem?.let { SonifyProToolsEngine.runAudioLooper(controller, it, s.loopReps, s.targetAudioFmt) }
        ProToolId.AUDIO_AUTO_SPLIT -> activeItem?.let { SonifyProToolsEngine.runAutoSplitAudio(controller, it, s.autoSplitSec, s.targetAudioFmt) }
        ProToolId.AUDIO_ID3_EDITOR -> activeItem?.let { SonifyProToolsEngine.runLosslessId3TagEditor(controller, it, s.tagTitle, s.tagArtist, s.tagAlbum, s.tagGenre, s.tagYear, s.pickedExtraUri) }
        ProToolId.AUDIO_NIGHTCORE_SLOWED -> activeItem?.let {
            val chain = when (s.viralAudioMode) {
                "SLOWED" -> "asetrate=44100*0.84,aresample=44100,aecho=0.8:0.88:60|110:0.42|0.25"
                "DAYCORE" -> "asetrate=44100*0.88,aresample=44100"
                "SPEDUP" -> "atempo=1.25"
                else -> "asetrate=44100*1.24,aresample=44100,atempo=1.02"
            }
            SonifyProToolsEngine.runAudioFilterTool(controller, it, s.viralAudioMode, chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_SUB_BASS -> activeItem?.let {
            val g = s.subBassGain.roundToInt()
            val chain = "equalizer=f=55:t=q:w=0.9:g=$g,bass=g=${(g * 0.6f).roundToInt()}:f=95:w=0.6,alimiter=limit=0.95"
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "SUBBASS", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_STEREO_TOOLS -> activeItem?.let {
            val chain = when (s.stereoMode) {
                "MONO" -> "pan=mono|c0=0.5*c0+0.5*c1"
                "SWAP" -> "pan=stereo|c0=c1|c1=c0"
                "SIDE" -> "stereotools=mlev=0.015625:slev=1.4"
                else -> "extrastereo=m=1.9"
            }
            SonifyProToolsEngine.runAudioFilterTool(controller, it, s.stereoMode, chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_LUFS_MASTER -> activeItem?.let {
            val chain = "loudnorm=I=${s.lufsTarget}:TP=-1.0:LRA=11"
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "LUFS${abs(s.lufsTarget)}", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_VOICE_CHANGER -> activeItem?.let {
            val chain = when (s.voiceFxMode) {
                "CHIPMUNK" -> "asetrate=44100*1.45,aresample=44100"
                "DEEP" -> "asetrate=44100*0.72,aresample=44100,bass=g=6"
                "RADIO" -> "highpass=f=450,lowpass=f=2800,acrusher=bits=8:mode=log"
                "PHONE" -> "bandpass=f=1500:width_type=h:w=1800,compand"
                else -> "afftfilt=real='hypot(re,im)*sin(0)':imag='hypot(re,im)*cos(0)':win_size=512:overlap=0.75"
            }
            SonifyProToolsEngine.runAudioFilterTool(controller, it, s.voiceFxMode, chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_RINGTONE_STUDIO -> activeItem?.let {
            SonifyProToolsEngine.runAudioRingtoneStudio(controller, it, s.ringLenSec, s.ringAutoPeak, s.ringStartSec, s.ringAsM4r)
        }
        ProToolId.AUDIO_ANALOG_WARMTH -> activeItem?.let {
            val chain = when (s.analogMode) {
                "TAPE" -> "lowpass=f=11500,bass=g=3:f=120,compand=attacks=0.05:decays=0.2"
                "DEESS" -> "equalizer=f=6800:t=q:w=2.0:g=-5,equalizer=f=9200:t=q:w=2.0:g=-4"
                else -> "highpass=f=35,lowpass=f=13500,bass=g=4:f=100,equalizer=f=3500:t=q:w=1.2:g=2"
            }
            SonifyProToolsEngine.runAudioFilterTool(controller, it, s.analogMode, chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_CROSSFADE_DJ -> SonifyProToolsEngine.runAudioCrossfadeDjMix(controller, ui.inputQueue, s.djCrossfadeSec, s.targetAudioFmt)
        ProToolId.AUDIO_CHANNEL_SPLIT -> activeItem?.let {
            val chain = when (s.channelSplitMode) {
                "RIGHT" -> "pan=mono|c0=c1"
                "MID" -> "pan=mono|c0=0.5*c0+0.5*c1"
                "SIDE" -> "pan=mono|c0=0.5*c0-0.5*c1"
                else -> "pan=mono|c0=c0"
            }
            SonifyProToolsEngine.runAudioFilterTool(controller, it, "CH_${s.channelSplitMode}", chain, s.targetAudioFmt)
        }
        ProToolId.AUDIO_WAVEFORM_VIDEO -> activeItem?.let {
            SonifyProToolsEngine.runAudioWaveformVideoPro(controller, it, s.waveStyleMode, s.blurRatio, s.waveColorHex)
        }
        ProToolId.AUDIO_VIDEO_TO_AUDIO -> activeItem?.let {
            SonifyProToolsEngine.runVideoToAudioExtractor(controller, it, s.targetAudioFmt, s.v2aBitrate, s.v2aFastCopy, s.v2aNormalize, s.v2aFadeOut)
        }
        ProToolId.AUDIO_BATCH_VIDEO_TO_MP3 -> SonifyProToolsEngine.runBatchVideoToAudio(controller, ui.inputQueue, s.targetAudioFmt, s.v2aBitrate)
        ProToolId.AUDIO_UNDERWATER_LOFI -> activeItem?.let {
            val chain = when (s.underwaterMode) {
                "PARTY_WALL" -> "lowpass=f=320,bass=g=8:f=75,aecho=0.8:0.85:70:0.4"
                "LOFI_CHILL" -> "highpass=f=120,lowpass=f=4800,bass=g=3:f=110,aecho=0.8:0.8:32:0.22"
                else -> "lowpass=f=520,aecho=0.8:0.88:55:0.42"
            }
            SonifyProToolsEngine.runAudioFilterTool(controller, it, s.underwaterMode, chain, s.targetAudioFmt)
        }
        else -> Unit
    }
}

private fun executeVideoProTool(
    tool: ProToolId,
    s: ProToolWorkstationState,
    ui: ConverterUiState,
    controller: SonifyMediaConverterController
) {
    val activeItem = ui.inputQueue.firstOrNull()
    val secondItem = ui.inputQueue.getOrNull(1)
    when (tool) {
        ProToolId.VIDEO_EXACT_MB -> activeItem?.let { SonifyProToolsEngine.runExactMbVideoCompressor(controller, it, s.targetMb, s.maxVidHeight, false) }
        ProToolId.VIDEO_WATERMARK -> activeItem?.let { SonifyProToolsEngine.runVideoWatermarkTool(controller, it, s.wmText, s.pickedExtraUri, s.wmPos, s.wmOpacity, s.wmSize) }
        ProToolId.VIDEO_BOOMERANG -> activeItem?.let { SonifyProToolsEngine.runBoomerangOrLoopVideo(controller, it, s.boomerangMode, s.loopReps) }
        ProToolId.VIDEO_SPLIT_PIP -> if (activeItem != null && secondItem != null) SonifyProToolsEngine.runSplitScreenOrPipVideo(controller, activeItem, secondItem, s.splitMode)
        ProToolId.VIDEO_BLUR_FIT -> activeItem?.let { SonifyProToolsEngine.runVideoBlurBackgroundFit(controller, it, s.blurRatio, s.blurStrength) }
        ProToolId.VIDEO_SLIDESHOW -> SonifyProToolsEngine.runPhotoSlideshowToVideo(controller, s.pickedImages, s.pickedExtraUri, s.secPerPhoto, s.blurRatio)
        ProToolId.VIDEO_TO_FRAMES -> activeItem?.let { SonifyProToolsEngine.runVideoToFrameSequence(controller, it, s.frameIntervalSec, s.maxFrames, s.pdfAsPng) }
        ProToolId.VIDEO_REVERSE -> activeItem?.let { SonifyProToolsEngine.runVideoTransformTool(controller, it, "REV", "reverse", "areverse") }
        ProToolId.VIDEO_SLOWMO_TIME -> activeItem?.let {
            val pts = String.format(Locale.US, "%.3f", 1.0 / s.vidSpeed.toDouble())
            val af = when {
                s.vidSpeed <= 0.3f -> "atempo=0.5,atempo=0.5"
                s.vidSpeed < 0.99f -> "atempo=${String.format(Locale.US, "%.2f", s.vidSpeed)}"
                s.vidSpeed <= 2.0f -> "atempo=${String.format(Locale.US, "%.2f", s.vidSpeed)}"
                s.vidSpeed <= 4.0f -> "atempo=2.0,atempo=${String.format(Locale.US, "%.2f", s.vidSpeed / 2f)}"
                else -> "atempo=2.0,atempo=2.0,atempo=2.0"
            }
            SonifyProToolsEngine.runVideoTransformTool(controller, it, "SPD${s.vidSpeed}x", "setpts=$pts*PTS", af)
        }
        ProToolId.VIDEO_BURN_SRT -> s.pickedExtraUri?.let { srtU -> if (activeItem != null) SonifyProToolsEngine.runBurnSrtSubtitles(controller, activeItem, srtU) }
        ProToolId.VIDEO_COLOR_GRADE -> activeItem?.let {
            val vf = buildString {
                append("eq=brightness=${String.format(Locale.US, "%.2f", s.gradeBright)}:contrast=${String.format(Locale.US, "%.2f", s.gradeContrast)}:saturation=${String.format(Locale.US, "%.2f", s.gradeSat)}")
                if (s.gradeSharp > 0.05f) append(",unsharp=5:5:${String.format(Locale.US, "%.2f", s.gradeSharp)}:5:5:0.0")
            }
            SonifyProToolsEngine.runVideoTransformTool(controller, it, "GRADE", vf, "")
        }
        ProToolId.VIDEO_STABILIZE -> activeItem?.let {
            SonifyProToolsEngine.runVideoTransformTool(controller, it, "STAB", "deshake=rx=24:ry=24:edge=mirror", "")
        }
        ProToolId.VIDEO_FPS_CONVERT -> activeItem?.let {
            SonifyProToolsEngine.runVideoTransformTool(controller, it, "${s.targetFps}FPS", "fps=${s.targetFps}", "")
        }
        ProToolId.VIDEO_ASPECT_CROP -> activeItem?.let {
            val tw = if (s.blurRatio.w > 0) s.blurRatio.w else 720
            val th = if (s.blurRatio.h > 0) s.blurRatio.h else 1280
            val yExpr = when (s.cropAnchor) {
                "TOP" -> "0"
                "BOTTOM" -> "ih-$th"
                else -> "(ih-$th)/2"
            }
            val vf = "scale=$tw:$th:force_original_aspect_ratio=increase,crop=$tw:$th:(iw-$tw)/2:$yExpr"
            SonifyProToolsEngine.runVideoTransformTool(controller, it, "CROP", vf, "")
        }
        ProToolId.VIDEO_ROTATE_FLIP -> activeItem?.let {
            val parts = mutableListOf<String>()
            when (s.vidRotDeg) {
                90 -> parts.add("transpose=1")
                180 -> parts.add("hflip,vflip")
                270 -> parts.add("transpose=2")
            }
            if (s.vidFlipH) parts.add("hflip")
            if (s.vidFlipV) parts.add("vflip")
            if (parts.isEmpty()) parts.add("transpose=1")
            SonifyProToolsEngine.runVideoTransformTool(controller, it, "ROT", parts.joinToString(","), "")
        }
        ProToolId.VIDEO_KEN_BURNS -> s.pickedExtraUri?.let { photo ->
            SonifyProToolsEngine.runVideoKenBurnsMotion(controller, photo, activeItem?.takeIf { !it.isVideo }?.uri, s.kenBurnsMode, s.kenBurnsDurSec, s.blurRatio)
        }
        ProToolId.VIDEO_CINEMA_BARS -> activeItem?.let {
            val grainPart = if (s.cinemaGrain) ",noise=alls=8:allf=t+u" else ""
            val vf = "drawbox=x=0:y=0:w=iw:h=ih*0.12:color=black@1:t=fill,drawbox=x=0:y=ih*0.88:w=iw:h=ih*0.12:color=black@1:t=fill,vignette=PI/4,eq=contrast=1.08:saturation=1.10$grainPart"
            SonifyProToolsEngine.runVideoTransformTool(controller, it, "CINEMA21_9", vf, "")
        }
        ProToolId.VIDEO_CREATIVE_FX -> activeItem?.let {
            val vf = when (s.creativeVfx) {
                "GLITCH" -> "rgbashift=rh=-6:bh=6:rv=2:bv=-2,eq=contrast=1.12"
                "NEON" -> "edgedetect=low=0.08:high=0.25:mode=colormix"
                "THERMAL" -> "format=gray,pseudocolor=preset=heat"
                "PIXEL" -> "scale=iw/12:ih/12:flags=neighbor,scale=iw*12:ih*12:flags=neighbor"
                else -> "rgbashift=rh=-2:bh=2,eq=contrast=1.12:saturation=1.28,noise=alls=14:allf=t+u"
            }
            SonifyProToolsEngine.runVideoTransformTool(controller, it, s.creativeVfx, vf, "")
        }
        ProToolId.VIDEO_PRIVACY_BLUR -> activeItem?.let {
            SonifyProToolsEngine.runVideoPrivacyBlur(controller, it, s.privacyRegion, s.privacyPixelate)
        }
        ProToolId.VIDEO_REC_HUD -> activeItem?.let {
            SonifyProToolsEngine.runVideoRecHudOverlay(controller, it, s.hudRecLabel, s.hudDateText)
        }
        ProToolId.VIDEO_FREEZE_FRAME -> activeItem?.let {
            SonifyProToolsEngine.runVideoFreezeFrameMoment(controller, it, s.freezeAtSec, s.freezeHoldSec)
        }
        ProToolId.VIDEO_MUTE_MIX -> activeItem?.let {
            if (s.muteOnlyMode) {
                SonifyProToolsEngine.runVideoTransformTool(controller, it, "MUTE", "null", "volume=0")
            } else if (s.pickedExtraUri != null) {
                controller.setSecondaryAudioUri(s.pickedExtraUri)
                controller.startMuxAudioIntoVideo(mixWithOriginal = false, origVol = 0f, newAudioVol = 1f)
            }
        }
        ProToolId.VIDEO_HDR_TO_SDR -> activeItem?.let {
            SonifyProToolsEngine.runVideoHdrToSdrTonemap(controller, it, s.hdrVividBoost)
        }
        ProToolId.VIDEO_CAPCUT_TEXT_OVERLAY -> activeItem?.let {
            SonifyProToolsEngine.runQuickTimedTitleBurn(controller, it, s.quickTitleText, s.quickTitleStyle, s.quickTitlePos, 0f, (it.durationMs / 1000f))
        }
        ProToolId.VIDEO_SPEED_RAMP -> activeItem?.let {
            SonifyProToolsEngine.runVideoSpeedRampVelocity(controller, it, s.rampStyle)
        }
        ProToolId.VIDEO_CHROMA_KEY -> activeItem?.let {
            SonifyProToolsEngine.runVideoChromaKey(controller, it, s.pickedExtraUri, s.chromaColor, s.chromaSim)
        }
        ProToolId.VIDEO_BEAT_MONTAGE -> SonifyProToolsEngine.runPhotoSlideshowToVideo(controller, s.pickedImages, s.pickedExtraUri, s.beatSecPerPhoto, s.blurRatio)
        else -> Unit
    }
}

private fun executeImagePdfProTool(
    tool: ProToolId,
    s: ProToolWorkstationState,
    ui: ConverterUiState,
    controller: SonifyMediaConverterController
) {
    val activeItem = ui.inputQueue.firstOrNull()
    val secondItem = ui.inputQueue.getOrNull(1)
    when (tool) {
        ProToolId.IMG_CONVERT -> SonifyProToolsEngine.runBatchImageConvertAndFx(controller, s.pickedImages, s.imgFmt, s.imgQuality, 0)
        ProToolId.IMG_COMPRESS -> SonifyProToolsEngine.runBatchImageConvertAndFx(controller, s.pickedImages, ImageOutputFormat.JPG, s.imgQuality, s.imgMaxDim, tagLabel = "COMP")
        ProToolId.IMG_TO_PDF -> SonifyProToolsEngine.runImagesToPdf(controller, s.pickedImages, s.pdfTitle)
        ProToolId.PDF_TO_IMAGES -> s.pickedExtraUri?.let { SonifyProToolsEngine.runPdfToImages(controller, it, s.pdfAsPng) }
        ProToolId.IMG_COLLAGE -> SonifyProToolsEngine.runPhotoCollage(controller, s.pickedImages, s.collageLayout)
        ProToolId.IMG_FX_EDITOR -> SonifyProToolsEngine.runBatchImageConvertAndFx(controller, s.pickedImages, ImageOutputFormat.JPG, 92, 0, s.imgRot, s.imgFlipH, s.imgFx, s.imgStamp, "FX")
        ProToolId.IMG_COLOR_PALETTE -> Unit
        ProToolId.IMG_REMOVE_BG -> SonifyProToolsEngine.runImageSmartBackgroundRemove(controller, s.pickedImages, s.cutoutSens, s.cutoutFeather, s.cutoutBgMode)
        ProToolId.IMG_CROP_AVATAR -> SonifyProToolsEngine.runImageCropOrCircleAvatar(controller, s.pickedImages, s.imgCropMode)
        ProToolId.IMG_PRIVACY_BLUR -> SonifyProToolsEngine.runImagePrivacyOrStoryFrame(controller, s.pickedImages, s.imgPrivMode)
        ProToolId.IMG_POLAROID_CARD -> SonifyProToolsEngine.runImagePolaroidOrMeme(controller, s.pickedImages, isPolaroid = true, darkFrame = s.polaroidDark, topText = "", bottomText = s.memeBottomText)
        ProToolId.IMG_WATERMARK_BATCH -> SonifyProToolsEngine.runImageBatchWatermark(controller, s.pickedImages, s.wmText, s.pickedExtraUri, s.wmPos, s.wmOpacity)
        ProToolId.IMG_IG_GRID_SPLIT -> s.pickedExtraUri?.let { SonifyProToolsEngine.runImageInstagramGridSplit(controller, it, s.igGridCols, s.igGridRows) }
        ProToolId.IMG_MEME_CREATOR -> SonifyProToolsEngine.runImagePolaroidOrMeme(controller, s.pickedImages, isPolaroid = false, darkFrame = false, topText = s.memeTopText, bottomText = s.memeBottomText)
        ProToolId.PDF_MERGE_COMPRESS -> SonifyProToolsEngine.runPdfMergeAndCompress(controller, s.pickedPdfs, s.pdfTitle, s.imgQuality)
        else -> Unit
    }
}

private fun executeSocialUtilsProTool(
    tool: ProToolId,
    s: ProToolWorkstationState,
    ui: ConverterUiState,
    controller: SonifyMediaConverterController
) {
    val activeItem = ui.inputQueue.firstOrNull()
    val secondItem = ui.inputQueue.getOrNull(1)
    when (tool) {
        ProToolId.SOC_WHATSAPP -> activeItem?.let { SonifyProToolsEngine.runExactMbVideoCompressor(controller, it, 14.5f, 720, false) }
        ProToolId.SOC_TIKTOK_REELS -> activeItem?.let { SonifyProToolsEngine.runVideoBlurBackgroundFit(controller, it, ConverterAspectRatio.RATIO_9_16, 20) }
        ProToolId.SOC_DISCORD -> activeItem?.let { SonifyProToolsEngine.runExactMbVideoCompressor(controller, it, s.discordTargetMb, 720, false) }
        ProToolId.SOC_STICKER_WEBP -> activeItem?.let { SonifyProToolsEngine.runAnimatedStickerMaker(controller, it, s.stickerWebp) }
        ProToolId.UTIL_STRIP_META -> activeItem?.let { SonifyProToolsEngine.runPrivacyMetadataStripper(controller, it) }
        ProToolId.UTIL_MEDIA_INFO -> Unit
        ProToolId.UTIL_MULTI_BUNDLE -> activeItem?.let { SonifyProToolsEngine.runMultiFormatBundle(controller, it, s.bundleType) }
        ProToolId.A17_HEVC_AV1_ENC -> activeItem?.let { SonifyProToolsEngine.runAndroid17HevcOrVp9Encode(controller, it, s.a17CodecMode, s.a17Crf) }
        ProToolId.SOC_LIVE_WALLPAPER -> activeItem?.let {
            val vf = "scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,fps=60"
            SonifyProToolsEngine.runVideoTransformTool(controller, it, "WALL60", vf, "volume=0")
        }
        ProToolId.SOC_YT_THUMBNAIL -> SonifyProToolsEngine.runYoutubeThumbnailGenerator(controller, activeItem, s.pickedExtraUri, s.thumbTimeSec, s.thumbHeadline, s.thumbBadge, android.graphics.Color.rgb(0, 229, 255))
        ProToolId.UTIL_CHAPTER_SPLIT -> activeItem?.let { SonifyProToolsEngine.runChapterListSplit(controller, it, s.chaptersInput, s.targetAudioFmt) }
        ProToolId.SOC_CREATOR_PACK_X4 -> activeItem?.let { SonifyProToolsEngine.runCreatorExportPackX4(controller, it, s.thumbHeadline) }
        ProToolId.UTIL_LOUDNESS_AUDIT -> Unit
        ProToolId.UTIL_OPEN_CAPCUT_STUDIO -> Unit
        else -> Unit
    }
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
