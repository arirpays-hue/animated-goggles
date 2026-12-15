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
    isEn: Boolean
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
                    text = if (cur != null) "\u2066${cur.displayName}\u2069" else (if (isEn) "36 Pro Media & Document Tools" else "36 כלי המרה ועריכה מקצועיים"),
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
            placeholder = { Text(if (isEn) "Search 36 tools (PDF, Watermark, 8D, Silence, Collage...)" else "חפש בין 36 כלים (PDF, סימן מים, 8D, שתיקות, קולאז', סטיקר...)", fontSize = 11.sp) },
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
                        onClick = { activeTool = tool },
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

    // Inspector report
    var inspectorReport by remember(tool, activeItem?.id) { mutableStateOf<MediaInspectorReport?>(null) }
    LaunchedEffect(tool, activeItem?.uri) {
        if (tool == ProToolId.UTIL_MEDIA_INFO && activeItem != null) {
            inspectorReport = withContext(Dispatchers.IO) {
                SonifyProToolsEngine.inspectMediaDeep(context, activeItem)
            }
        }
    }

    // Pickers
    val multiImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) pickedImages = uris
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
                    ProToolId.VIDEO_SLIDESHOW,
                    ProToolId.IMG_CONVERT, ProToolId.IMG_COMPRESS, ProToolId.IMG_TO_PDF,
                    ProToolId.PDF_TO_IMAGES, ProToolId.IMG_COLLAGE, ProToolId.IMG_FX_EDITOR, ProToolId.IMG_COLOR_PALETTE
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
                }
            }
        },
        confirmButton = {
            if (tool != ProToolId.UTIL_MEDIA_INFO && tool != ProToolId.IMG_COLOR_PALETTE) {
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
                            ProToolId.UTIL_MEDIA_INFO, ProToolId.IMG_COLOR_PALETTE -> Unit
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
}

private fun formatToolDuration(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    val h = sec / 3600L
    val m = (sec % 3600L) / 60L
    val s = sec % 60L
    return if (h > 0L) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}
