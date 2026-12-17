package com.sonify.app

import android.graphics.Color as AndroidColor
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// =========================================================================
// SONIFY CAPCUT PRO — MODULAR WORKBENCH PANELS & DIALOGS
// Split cleanly from SonifyCapCutEditorPro.kt to guarantee small JVM methods,
// fast Compose recomposition, and zero MethodTooLargeException.
// =========================================================================

internal val CcBg = Color(0xFF06090F)
internal val CcSurface = Color(0xFF0D131F)
internal val CcCard = Color(0xFF141D2D)
internal val CcBorder = Color(0xFF25324A)
internal val CcCyan = Color(0xFF00E5FF)
internal val CcEmerald = Color(0xFF22C55E)
internal val CcPink = Color(0xFFFF2E93)
internal val CcViolet = Color(0xFFA855F7)
internal val CcAmber = Color(0xFFFFB020)
internal val CcRed = Color(0xFFFF3B30)

// -------------------------------------------------------------------------
// 1. EDIT PANEL (Split, Freeze Frame, Trim Left/Right, Speed, Motion, Volume)
// -------------------------------------------------------------------------

@Composable
internal fun CapCutEditPanel(
    clips: List<CapCutClipSegment>,
    selectedClipIdx: Int,
    sourceDurationSec: Float,
    rotateDeg: Int,
    flipH: Boolean,
    flipV: Boolean,
    isEn: Boolean,
    onPushUndo: () -> Unit,
    onUpdateClips: (List<CapCutClipSegment>, Int) -> Unit,
    onSplit: () -> Unit,
    onFreezeFrame: (Float) -> Unit,
    onTrimLeftAtPlayhead: () -> Unit,
    onTrimRightAtPlayhead: () -> Unit,
    onRotate: () -> Unit,
    onToggleFlipH: () -> Unit,
    onToggleFlipV: () -> Unit,
    onOpenExtractAudio: () -> Unit
) {
    val cur = clips.getOrNull(selectedClipIdx) ?: clips.first()
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${if (isEn) "Clip" else "קטע"} #${selectedClipIdx + 1}/${clips.size} • ${formatCapCutTime(cur.effectiveDurationSec)}",
            color = CcCyan, fontSize = 11.5.sp, fontWeight = FontWeight.Black
        )
        if (cur.isFreezeFrame) {
            Surface(color = CcViolet.copy(alpha = 0.25f), shape = RoundedCornerShape(6.dp)) {
                Text("FREEZE", color = CcViolet, fontSize = 8.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp))
            }
        }
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        CcChip(if (isEn) "Split" else "פצל כאן", false, CcAmber, onSplit)
        CcChip(if (isEn) "Cut Left" else "חתוך משמאל", false, CcPink, onTrimLeftAtPlayhead)
        CcChip(if (isEn) "Cut Right" else "חתוך מימין", false, CcPink, onTrimRightAtPlayhead)
        CcChip(if (isEn) "Freeze 2.5s" else "הקפא פריים 2.5s", false, CcViolet) { onFreezeFrame(2.5f) }
        CcChip(if (isEn) "Duplicate" else "שכפל", false, CcCyan) {
            onPushUndo()
            val m = clips.toMutableList()
            m.add(selectedClipIdx + 1, cur.copy(id = "dup_${System.nanoTime()}"))
            onUpdateClips(m, selectedClipIdx + 1)
        }
        if (clips.size > 1) {
            CcChip(if (isEn) "Delete" else "מחק", false, CcRed) {
                onPushUndo()
                val m = clips.toMutableList()
                m.removeAt(selectedClipIdx)
                onUpdateClips(m, selectedClipIdx.coerceAtMost(m.lastIndex))
            }
            if (selectedClipIdx > 0) {
                CcChip("◀", false, CcViolet) {
                    onPushUndo()
                    val m = clips.toMutableList()
                    val tmp = m[selectedClipIdx - 1]; m[selectedClipIdx - 1] = m[selectedClipIdx]; m[selectedClipIdx] = tmp
                    onUpdateClips(m, selectedClipIdx - 1)
                }
            }
            if (selectedClipIdx < clips.lastIndex) {
                CcChip("▶", false, CcViolet) {
                    onPushUndo()
                    val m = clips.toMutableList()
                    val tmp = m[selectedClipIdx + 1]; m[selectedClipIdx + 1] = m[selectedClipIdx]; m[selectedClipIdx] = tmp
                    onUpdateClips(m, selectedClipIdx + 1)
                }
            }
        }
    }

    // Fine IN/OUT trim
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(-0.5f to "IN -0.5", -0.1f to "IN -0.1", 0.1f to "IN +0.1", 0.5f to "IN +0.5").forEach { (d, lbl) ->
            CcChip(lbl, false, CcEmerald) {
                onPushUndo()
                val next = clips.mapIndexed { i, c ->
                    if (i == selectedClipIdx) c.copy(sourceStartSec = (c.sourceStartSec + d).coerceIn(0f, (c.sourceEndSec - 0.25f).coerceAtLeast(0f))) else c
                }
                onUpdateClips(next, selectedClipIdx)
            }
        }
        listOf(-0.5f to "OUT -0.5", -0.1f to "OUT -0.1", 0.1f to "OUT +0.1", 0.5f to "OUT +0.5").forEach { (d, lbl) ->
            CcChip(lbl, false, CcCyan) {
                onPushUndo()
                val next = clips.mapIndexed { i, c ->
                    if (i == selectedClipIdx) c.copy(sourceEndSec = (c.sourceEndSec + d).coerceIn((c.sourceStartSec + 0.25f).coerceAtMost(sourceDurationSec), sourceDurationSec)) else c
                }
                onUpdateClips(next, selectedClipIdx)
            }
        }
    }

    // Clip Speed + Reverse + Mute
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f, 4.0f).forEach { sp ->
            CcChip("${sp}x", abs(cur.speed - sp) < 0.04f, CcCyan) {
                onPushUndo()
                onUpdateClips(clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(speed = sp) else c }, selectedClipIdx)
            }
        }
        CcChip(if (isEn) "Reverse" else "רוורס", cur.reverse, CcPink) {
            onPushUndo()
            onUpdateClips(clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(reverse = !c.reverse) else c }, selectedClipIdx)
        }
        CcChip(if (isEn) "Mute" else "השתק קטע", cur.muted, CcRed) {
            onPushUndo()
            onUpdateClips(clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(muted = !c.muted) else c }, selectedClipIdx)
        }
    }

    // Per-Clip Motion (Ken Burns Zoom / Pan)
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CapCutClipMotion.entries.forEach { m ->
            CcChip(if (isEn) m.labelEn else m.labelHe, cur.motion == m, CcViolet) {
                onPushUndo()
                onUpdateClips(clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(motion = m) else c }, selectedClipIdx)
            }
        }
    }

    // Per-Clip Volume Slider
    if (!cur.muted) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${if (isEn) "Clip Vol" else "עוצמת קטע"}: ${(cur.volume * 100).roundToInt()}%", color = Color(0xFFCBD5E1), fontSize = 9.5.sp)
            Slider(
                value = cur.volume,
                onValueChange = { v -> onUpdateClips(clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(volume = v) else c }, selectedClipIdx) },
                valueRange = 0f..2.0f,
                modifier = Modifier.weight(1f).height(20.dp)
            )
        }
    }

    // Transform & Audio Extract
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        CcChip("↻ $rotateDeg°", rotateDeg != 0, CcAmber, onRotate)
        CcChip(if (isEn) "Flip H" else "מראה אופקית", flipH, CcAmber, onToggleFlipH)
        CcChip(if (isEn) "Flip V" else "היפוך אנכי", flipV, CcAmber, onToggleFlipV)
        CcChip(if (isEn) "Extract Audio" else "חלץ אודיו בלבד", false, CcEmerald, onOpenExtractAudio)
    }
}

// -------------------------------------------------------------------------
// 2. AUDIO & SFX PANEL (Voice FX, Bass, Denoise, Independent Fades, Live Online Library)
// -------------------------------------------------------------------------

@Composable
internal fun CapCutOnlineAudioPanel(
    mode: CapCutAudioLibMode,
    bgMusicName: String,
    bgMusicAdded: Boolean,
    origAudioVol: Float,
    bgMusicVol: Float,
    muteOrigAudio: Boolean,
    voiceFx: CapCutVoiceFx,
    bassBoostDb: Float,
    denoiseAudio: Boolean,
    normalizeLufs: Boolean,
    fadeInSec: Float,
    fadeOutSec: Float,
    previewingUrl: String?,
    isEn: Boolean,
    onPickLocalMusic: () -> Unit,
    onClearMusic: () -> Unit,
    onOrigVolChange: (Float) -> Unit,
    onBgVolChange: (Float) -> Unit,
    onToggleMuteOrig: () -> Unit,
    onSelectVoiceFx: (CapCutVoiceFx) -> Unit,
    onBassBoostChange: (Float) -> Unit,
    onToggleDenoise: () -> Unit,
    onToggleLufs: () -> Unit,
    onFadeInChange: (Float) -> Unit,
    onFadeOutChange: (Float) -> Unit,
    onTogglePreview: (String) -> Unit,
    onApplyOnlineMusic: (CapCutOnlineAudio) -> Unit,
    onAddSfxAtPlayhead: (String, String) -> Unit,
    sfxEvents: List<CapCutSfxEvent>,
    onJumpToSec: (Float) -> Unit,
    onUpdateSfxVol: (String, Float) -> Unit,
    onRemoveSfx: (String) -> Unit,
    onOpenExtractAudio: () -> Unit
) {
    val defaultQ = if (mode == CapCutAudioLibMode.SFX) "whoosh" else "lofi chill beat"
    var searchQ by remember(mode) { mutableStateOf(defaultQ) }
    var activeQ by remember(mode) { mutableStateOf(defaultQ) }
    var refreshNonce by remember(mode) { mutableIntStateOf(0) }
    var items by remember(mode) { mutableStateOf<List<CapCutOnlineAudio>>(emptyList()) }
    var isLoading by remember(mode) { mutableStateOf(false) }
    var loadErr by remember(mode) { mutableStateOf(false) }

    LaunchedEffect(mode, activeQ, refreshNonce) {
        isLoading = true
        loadErr = false
        val fetched = CapCutOnlineAssetRepo.fetchAudioLibrary(mode, activeQ, forceRefresh = refreshNonce > 0)
        items = fetched
        loadErr = fetched.isEmpty()
        isLoading = false
    }

    val quickChips = if (mode == CapCutAudioLibMode.SFX) {
        listOf(
            "whoosh" to "Whoosh", "pop" to "Pop", "boom" to "Boom", "glitch" to "Glitch",
            "riser" to "Riser", "ding" to "Ding", "click" to "Click", "camera" to "Camera",
            "applause" to "Applause", "bass drop" to "Bass Drop", "swoosh" to "Swoosh",
            "laugh" to "Laugh", "horn" to "Horn", "laser" to "Laser"
        )
    } else {
        listOf(
            "lofi chill beat" to "Lo-Fi", "phonk trap beat" to "Phonk/Trap",
            "upbeat electronic" to "Upbeat EDM", "cinematic epic" to "Cinematic",
            "acoustic guitar" to "Acoustic", "piano instrumental" to "Piano",
            "hip hop beat" to "Hip-Hop", "synthwave retro" to "Synthwave", "ambient" to "Ambient"
        )
    }

    if (mode == CapCutAudioLibMode.MUSIC) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (isEn) "Audio Studio & Online Music" else "אולפן אודיו ומוזיקה מהרשת", color = CcEmerald, fontSize = 11.sp, fontWeight = FontWeight.Black)
            CcChip(if (isEn) "Video → MP3" else "וידאו ← אודיו", false, CcCyan, onOpenExtractAudio)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onPickLocalMusic, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp)) {
                Icon(Icons.Rounded.MusicNote, null, tint = CcEmerald, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (bgMusicName.isNotBlank()) bgMusicName else (if (isEn) "Pick Local Audio File" else "בחר שיר/אודיו מהמכשיר"), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (bgMusicAdded) CcChip("✕", false, CcRed, onClearMusic)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("${if (isEn) "Original" else "שמע מקורי"}: ${if (muteOrigAudio) "MUTE" else "${(origAudioVol * 100).roundToInt()}%"}", color = Color.White, fontSize = 9.5.sp)
            CcChip(if (isEn) "Mute Orig" else "השתק מקורי", muteOrigAudio, CcRed, onToggleMuteOrig)
        }
        if (!muteOrigAudio) Slider(value = origAudioVol, onValueChange = onOrigVolChange, valueRange = 0f..2.0f, modifier = Modifier.height(20.dp))
        if (bgMusicAdded) {
            Text("${if (isEn) "Added Music" else "מוזיקת רקע"}: ${(bgMusicVol * 100).roundToInt()}%", color = CcEmerald, fontSize = 9.5.sp)
            Slider(value = bgMusicVol, onValueChange = onBgVolChange, valueRange = 0.05f..2.0f, modifier = Modifier.height(20.dp))
        }

        // Pro Audio FX (Voice Changer, Bass, Denoise, LUFS, Fades)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CapCutVoiceFx.entries.forEach { vfx ->
                CcChip(if (isEn) vfx.labelEn else vfx.labelHe, voiceFx == vfx, CcPink) { onSelectVoiceFx(vfx) }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CcChip(if (isEn) "Clean Denoise" else "ניקוי רעשים", denoiseAudio, CcCyan, onToggleDenoise)
            CcChip(if (isEn) "Norm -14 LUFS" else "נרמול -14 LUFS", normalizeLufs, CcEmerald, onToggleLufs)
            listOf(0f to "Bass 0", 4f to "Bass +4", 8f to "Bass +8", 12f to "Sub +12").forEach { (db, lbl) ->
                CcChip(lbl, abs(bassBoostDb - db) < 0.5f, CcAmber) { onBassBoostChange(db) }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(0f to "In 0", 1f to "In 1s", 2f to "In 2s").forEach { (f, lbl) ->
                CcChip(lbl, abs(fadeInSec - f) < 0.05f, CcViolet) { onFadeInChange(f) }
            }
            listOf(0f to "Out 0", 1f to "Out 1s", 2.5f to "Out 2.5s").forEach { (f, lbl) ->
                CcChip(lbl, abs(fadeOutSec - f) < 0.05f, CcViolet) { onFadeOutChange(f) }
            }
        }
    } else {
        Text(if (isEn) "Online CC0 Sound Effects (Freesound / Archive)" else "אפקטי קול חופשיים (Openverse Freesound / Archive)", color = CcViolet, fontSize = 11.sp, fontWeight = FontWeight.Black)
        if (sfxEvents.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                sfxEvents.forEach { ev ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(7.dp)).background(Color(0xFF0E1522)).padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            "${ev.title.take(14)} @ ${formatCapCutTime(ev.startSec)}",
                            color = CcViolet, fontSize = 9.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable { onJumpToSec(ev.startSec) }
                        )
                        Slider(value = ev.volume, onValueChange = { onUpdateSfxVol(ev.id, it) }, valueRange = 0.1f..1.8f, modifier = Modifier.weight(1f).height(18.dp))
                        CcChip("✕", false, CcRed) { onRemoveSfx(ev.id) }
                    }
                }
            }
        }
    }

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        OutlinedTextField(
            value = searchQ,
            onValueChange = { searchQ = it },
            placeholder = { Text(if (isEn) "Search..." else "חפש סאונד באנגלית...", fontSize = 10.sp) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        Surface(
            onClick = { activeQ = searchQ.trim().ifBlank { defaultQ }; refreshNonce++ },
            shape = RoundedCornerShape(9.dp),
            color = if (mode == CapCutAudioLibMode.SFX) CcViolet else CcEmerald
        ) {
            Icon(Icons.Rounded.Search, null, tint = Color.Black, modifier = Modifier.padding(10.dp).size(18.dp))
        }
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        quickChips.forEach { (q, lbl) ->
            CcChip(lbl, activeQ.equals(q, true), if (mode == CapCutAudioLibMode.SFX) CcViolet else CcEmerald) {
                searchQ = q; activeQ = q
            }
        }
    }

    when {
        isLoading -> Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CcCyan)
            Spacer(Modifier.width(8.dp))
            Text(if (isEn) "Fetching from Openverse & Archive.org..." else "מושך נתונים חיים מ-Openverse ו-Archive.org...", color = Color(0xFF94A3B8), fontSize = 10.sp)
        }
        loadErr -> Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (isEn) "No online tracks returned — check connection" else "לא התקבלו תוצאות — בדוק חיבור לאינטרנט", color = CcAmber, fontSize = 10.sp)
            CcChip(if (isEn) "Retry" else "נסה שוב", false, CcCyan) { activeQ = searchQ.trim().ifBlank { defaultQ }; refreshNonce++ }
        }
        else -> Column(modifier = Modifier.fillMaxWidth().heightIn(max = 172.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            items.forEach { item ->
                val isPrev = previewingUrl == item.streamUrl
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFF0E1522)).border(1.dp, CcBorder, RoundedCornerShape(8.dp)).padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(onClick = { onTogglePreview(item.streamUrl) }, modifier = Modifier.size(28.dp)) {
                        Icon(if (isPrev) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = CcCyan, modifier = Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val durTxt = if (item.durationMs > 0L) " • ${formatCapCutTime(item.durationMs / 1000f)}" else ""
                        Text("${item.creator.take(18)} • ${item.sourceName}$durTxt", color = Color(0xFF8FA2BC), fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    CcChip(
                        label = if (mode == CapCutAudioLibMode.SFX) (if (isEn) "+ Stamp" else "+ הוסף") else (if (isEn) "Use" else "בחר"),
                        active = true,
                        color = if (mode == CapCutAudioLibMode.SFX) CcViolet else CcEmerald
                    ) {
                        if (mode == CapCutAudioLibMode.SFX) onAddSfxAtPlayhead(item.title, item.streamUrl)
                        else onApplyOnlineMusic(item)
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------
// 3. TEXT PANEL (18 Google Fonts, 8 Styles, 6 Animations, Rotation, X/Y, Auto-Subtitles)
// -------------------------------------------------------------------------

@Composable
internal fun CapCutTextPanel(
    textOverlays: List<CapCutTextOverlay>,
    selectedTextId: String?,
    playheadSec: Float,
    totalTimelineSec: Float,
    isEn: Boolean,
    onPushUndo: () -> Unit,
    onUpdateTexts: (List<CapCutTextOverlay>, String?) -> Unit,
    onDownloadFont: (String, String) -> Unit
) {
    var showBatchSubDialog by remember { mutableStateOf(false) }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(if (isEn) "Text & 18 Google Fonts (${textOverlays.size})" else "כותרות ו-18 פונטים (${textOverlays.size})", color = CcPink, fontSize = 11.sp, fontWeight = FontWeight.Black)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CcChip(if (isEn) "Batch Subs" else "כתוביות אוט'", false, CcViolet) { showBatchSubDialog = true }
            CcChip(if (isEn) "+ Add Text" else "+ טקסט", true, CcPink) {
                onPushUndo()
                val id = "txt_${System.currentTimeMillis()}"
                val st = playheadSec.coerceIn(0f, (totalTimelineSec - 0.5f).coerceAtLeast(0f))
                val en = (st + 4f).coerceAtMost(totalTimelineSec)
                onUpdateTexts(textOverlays + CapCutTextOverlay(id, if (isEn) "Your Title" else "כותרת שלך", st, en), id)
            }
        }
    }

    if (showBatchSubDialog) {
        var batchLines by remember { mutableStateOf(if (isEn) "Line 1: Welcome!\nLine 2: Watch till the end\nLine 3: Like & Follow!" else "שורה 1: ברוכים הבאים!\nשורה 2: צפו עד הסוף\nשורה 3: תנו לייק ועוקב!") }
        AlertDialog(
            onDismissRequest = { showBatchSubDialog = false },
            containerColor = CcSurface,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFCBD5E1),
            title = { Text(if (isEn) "Auto-Timed Subtitles (1 line per caption)" else "מחולל כתוביות מהיר (שורה לכל כתובית)", fontSize = 14.sp, fontWeight = FontWeight.Black) },
            text = {
                OutlinedTextField(value = batchLines, onValueChange = { batchLines = it }, minLines = 4, maxLines = 8, modifier = Modifier.fillMaxWidth())
            },
            confirmButton = {
                Button(
                    onClick = {
                        val lines = batchLines.lines().map { it.trim() }.filter { it.isNotBlank() }.take(10)
                        if (lines.isNotEmpty()) {
                            onPushUndo()
                            val segDur = (totalTimelineSec / lines.size.toFloat()).coerceAtLeast(0.6f)
                            val generated = lines.mapIndexed { idx, ln ->
                                CapCutTextOverlay(
                                    id = "sub_${System.currentTimeMillis()}_$idx",
                                    text = ln,
                                    startSec = (idx * segDur).coerceIn(0f, totalTimelineSec),
                                    endSec = ((idx + 1) * segDur - 0.05f).coerceIn(0.2f, totalTimelineSec),
                                    position = CapCutOverlayPosition.BOTTOM,
                                    style = CapCutTextStyle.YELLOW_SUB
                                )
                            }
                            onUpdateTexts(textOverlays + generated, generated.first().id)
                        }
                        showBatchSubDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CcPink, contentColor = Color.White)
                ) { Text(if (isEn) "Generate" else "צור כתוביות", fontWeight = FontWeight.Black) }
            },
            dismissButton = { TextButton(onClick = { showBatchSubDialog = false }) { Text(if (isEn) "Cancel" else "ביטול", color = Color(0xFF94A3B8)) } }
        )
    }

    val activeTxt = textOverlays.firstOrNull { it.id == selectedTextId } ?: textOverlays.lastOrNull()
    if (activeTxt == null) {
        Text(if (isEn) "Tap '+ Add Text' or 'Batch Subs' to add styled multi-line Hebrew/English captions." else "לחץ '+ טקסט' או 'כתוביות אוט'' כדי להוסיף כותרות עם 18 פונטים מ-Google Fonts.", color = Color(0xFF94A3B8), fontSize = 10.sp)
        return
    }
    fun updateTxt(transform: (CapCutTextOverlay) -> CapCutTextOverlay) {
        onUpdateTexts(textOverlays.map { if (it.id == activeTxt.id) transform(it) else it }, activeTxt.id)
    }

    OutlinedTextField(
        value = activeTxt.text,
        onValueChange = { v -> updateTxt { it.copy(text = v) } },
        label = { Text(if (isEn) "Caption Text (Multi-line supported)" else "תוכן הכותרת (תומך מספר שורות)", fontSize = 10.sp) },
        maxLines = 3,
        modifier = Modifier.fillMaxWidth()
    )

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CcChip("System", activeTxt.fontFamilyName == "System", CcCyan) {
            updateTxt { it.copy(fontFamilyName = "System", fontFilePath = null) }
        }
        CapCutOnlineAssetRepo.googleFontCatalog.forEach { gf ->
            CcChip(gf.displayLabel, activeTxt.fontFamilyName == gf.familyName, CcCyan) {
                onDownloadFont(gf.familyName, activeTxt.id)
            }
        }
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CapCutTextStyle.entries.forEach { st ->
            CcChip(if (isEn) st.labelEn else st.labelHe, activeTxt.style == st, CcPink) { updateTxt { it.copy(style = st) } }
        }
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CapCutTextAnimation.entries.forEach { an ->
            CcChip(if (isEn) an.labelEn else an.labelHe, activeTxt.animation == an, CcViolet) { updateTxt { it.copy(animation = an) } }
        }
        CapCutOverlayPosition.entries.forEach { pos ->
            CcChip(if (isEn) pos.labelEn else pos.labelHe, activeTxt.position == pos, CcEmerald) { updateTxt { it.copy(position = pos, xOffsetFrac = 0f, yOffsetFrac = 0f) } }
        }
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(
            AndroidColor.WHITE to "לבן",
            AndroidColor.rgb(0, 229, 255) to "ציאן",
            AndroidColor.rgb(255, 46, 147) to "ורוד",
            AndroidColor.rgb(255, 224, 52) to "צהוב",
            AndroidColor.rgb(34, 197, 94) to "ירוק",
            AndroidColor.rgb(255, 130, 32) to "כתום",
            AndroidColor.rgb(168, 85, 247) to "סגול",
            AndroidColor.BLACK to "שחור"
        ).forEach { (col, lbl) ->
            CcChip(lbl, activeTxt.textColorArgb == col, Color(col)) { updateTxt { it.copy(textColorArgb = col) } }
        }
        CcChip(if (isEn) "Dup" else "שכפל", false, CcCyan) {
            onPushUndo()
            val nid = "txt_${System.currentTimeMillis()}"
            onUpdateTexts(textOverlays + activeTxt.copy(id = nid, yOffsetFrac = (activeTxt.yOffsetFrac + 0.08f).coerceAtMost(0.4f)), nid)
        }
        CcChip(if (isEn) "Delete" else "מחק", false, CcRed) {
            onPushUndo()
            val rem = textOverlays.filterNot { it.id == activeTxt.id }
            onUpdateTexts(rem, rem.lastOrNull()?.id)
        }
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        CcChip(if (isEn) "Start=Now" else "התחל בסמן", false, CcEmerald) {
            updateTxt { it.copy(startSec = playheadSec.coerceIn(0f, (activeTxt.endSec - 0.3f).coerceAtLeast(0f))) }
        }
        CcChip(if (isEn) "End=Now" else "סיים בסמן", false, CcCyan) {
            updateTxt { it.copy(endSec = playheadSec.coerceIn((activeTxt.startSec + 0.3f).coerceAtMost(totalTimelineSec), totalTimelineSec)) }
        }
        CcChip(if (isEn) "Full" else "כל הסרטון", false, CcViolet) {
            updateTxt { it.copy(startSec = 0f, endSec = totalTimelineSec) }
        }
        Text("${formatCapCutTime(activeTxt.startSec)}–${formatCapCutTime(activeTxt.endSec)}", color = Color(0xFF94A3B8), fontSize = 9.sp, fontFamily = FontFamily.Monospace)
    }

    Text("${if (isEn) "Size" else "גודל"}: ${String.format(Locale.US, "%.1fx", activeTxt.sizeScale)} • ${if (isEn) "Rotate" else "סיבוב"}: ${activeTxt.rotationDeg.roundToInt()}°", color = Color(0xFF94A3B8), fontSize = 9.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Slider(value = activeTxt.sizeScale, onValueChange = { v -> updateTxt { it.copy(sizeScale = v) } }, valueRange = 0.6f..2.0f, modifier = Modifier.weight(1f).height(20.dp))
        Slider(value = activeTxt.rotationDeg, onValueChange = { v -> updateTxt { it.copy(rotationDeg = v) } }, valueRange = -45f..45f, modifier = Modifier.weight(1f).height(20.dp))
    }
    Text("${if (isEn) "Move X / Y" else "הזזה עדינה X / Y"}", color = Color(0xFF94A3B8), fontSize = 9.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Slider(value = activeTxt.xOffsetFrac, onValueChange = { v -> updateTxt { it.copy(xOffsetFrac = v) } }, valueRange = -0.45f..0.45f, modifier = Modifier.weight(1f).height(20.dp))
        Slider(value = activeTxt.yOffsetFrac, onValueChange = { v -> updateTxt { it.copy(yOffsetFrac = v) } }, valueRange = -0.40f..0.40f, modifier = Modifier.weight(1f).height(20.dp))
    }
}

// -------------------------------------------------------------------------
// 4. ONLINE STICKERS & PiP PANEL (9 Live Sources, Auto-Fallback, Rotation, X/Y, Animation)
// -------------------------------------------------------------------------

@Composable
internal fun CapCutOnlineStickersPanel(
    stickerOverlays: List<CapCutStickerOverlay>,
    selectedStickerId: String?,
    playheadSec: Float,
    totalTimelineSec: Float,
    isEn: Boolean,
    onPickGalleryPip: () -> Unit,
    onPushUndo: () -> Unit,
    onUpdateStickers: (List<CapCutStickerOverlay>, String?) -> Unit,
    onSelectOnlineSticker: (CapCutOnlineSticker) -> Unit
) {
    var source by remember { mutableStateOf(CapCutStickerSource.FLUENT_3D) }
    var groupChip by remember { mutableStateOf(CapCutStickerGroupChip.SMILEYS) }
    var searchQ by remember { mutableStateOf("") }
    var activeQ by remember { mutableStateOf("") }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<CapCutOnlineSticker>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(source, groupChip, activeQ, refreshNonce) {
        isLoading = true
        results = CapCutOnlineAssetRepo.fetchStickers(source, activeQ, groupChip, forceRefresh = refreshNonce > 0)
        isLoading = false
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(if (isEn) "Online Stickers (${stickerOverlays.size})" else "מדבקות חיות מהרשת (${stickerOverlays.size})", color = CcAmber, fontSize = 11.sp, fontWeight = FontWeight.Black)
        CcChip(if (isEn) "+ Gallery PiP" else "+ תמונה/לוגו", true, CcCyan, onPickGalleryPip)
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CapCutStickerSource.entries.forEach { src ->
            CcChip(if (isEn) src.labelEn else src.labelHe, source == src, CcAmber) { source = src }
        }
    }

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        OutlinedTextField(
            value = searchQ,
            onValueChange = { searchQ = it },
            placeholder = { Text(if (isEn) "Search stickers (english)..." else "חפש מדבקה באנגלית (fire, crown, cat...)", fontSize = 10.sp) },
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        Surface(onClick = { activeQ = searchQ.trim(); refreshNonce++ }, shape = RoundedCornerShape(9.dp), color = CcAmber) {
            Icon(Icons.Rounded.Search, null, tint = Color.Black, modifier = Modifier.padding(10.dp).size(18.dp))
        }
    }

    if (source.packSlug != null) {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CapCutStickerGroupChip.entries.forEach { grp ->
                CcChip(if (isEn) grp.labelEn else grp.labelHe, groupChip == grp && activeQ.isBlank(), CcCyan) {
                    groupChip = grp; searchQ = ""; activeQ = ""
                }
            }
        }
    }

    when {
        isLoading -> Row(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = CcAmber)
            Spacer(Modifier.width(8.dp))
            Text(if (isEn) "Fetching stickers..." else "טוען מדבקות חיות מהאתר...", color = Color(0xFF94A3B8), fontSize = 10.sp)
        }
        results.isEmpty() -> Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (isEn) "No stickers found — check internet" else "לא נטענו מדבקות — בדוק חיבור רשת", color = CcAmber, fontSize = 10.sp)
            CcChip(if (isEn) "Retry" else "רענן", false, CcCyan) { refreshNonce++ }
        }
        else -> Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 178.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            results.chunked(4).forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowItems.forEach { stk ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(9.dp))
                                .background(Color(0xFF0E1522))
                                .border(1.dp, CcBorder, RoundedCornerShape(9.dp))
                                .clickable { onSelectOnlineSticker(stk) }
                                .padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CapCutOnlineImage(
                                primaryUrl = stk.previewUrl,
                                fallbackUrl = stk.fallbackUrl,
                                contentDescription = stk.title,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(46.dp)
                            )
                            Text(stk.title.take(10), color = Color(0xFF94A3B8), fontSize = 7.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }

    val activeStk = stickerOverlays.firstOrNull { it.id == selectedStickerId } ?: stickerOverlays.lastOrNull()
    if (activeStk != null) {
        fun updateStk(t: (CapCutStickerOverlay) -> CapCutStickerOverlay) {
            onUpdateStickers(stickerOverlays.map { if (it.id == activeStk.id) t(it) else it }, activeStk.id)
        }
        HorizontalDivider(color = CcBorder)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WatermarkPosition.entries.forEach { pos ->
                CcChip(if (isEn) pos.labelEn else pos.labelHe, activeStk.corner == pos, CcAmber) { updateStk { it.copy(corner = pos, xOffsetFrac = 0f, yOffsetFrac = 0f) } }
            }
            CapCutStickerAnim.entries.forEach { an ->
                CcChip(if (isEn) an.labelEn else an.labelHe, activeStk.animation == an, CcViolet) { updateStk { it.copy(animation = an) } }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CcChip(if (isEn) "Full" else "כל הסרטון", false, CcEmerald) { updateStk { it.copy(startSec = 0f, endSec = totalTimelineSec) } }
            CcChip(if (isEn) "Start=Now" else "התחל בסמן", false, CcCyan) { updateStk { it.copy(startSec = playheadSec.coerceIn(0f, (activeStk.endSec - 0.3f).coerceAtLeast(0f))) } }
            CcChip(if (isEn) "End=Now" else "סיים בסמן", false, CcCyan) { updateStk { it.copy(endSec = playheadSec.coerceIn((activeStk.startSec + 0.3f).coerceAtMost(totalTimelineSec), totalTimelineSec)) } }
            CcChip(if (isEn) "Dup" else "שכפל", false, CcViolet) {
                onPushUndo()
                val nid = "stk_${System.currentTimeMillis()}"
                onUpdateStickers(stickerOverlays + activeStk.copy(id = nid, xOffsetFrac = (activeStk.xOffsetFrac + 0.1f).coerceAtMost(0.45f)), nid)
            }
            CcChip(if (isEn) "Delete" else "מחק", false, CcRed) {
                onPushUndo()
                val rem = stickerOverlays.filterNot { it.id == activeStk.id }
                onUpdateStickers(rem, rem.lastOrNull()?.id)
            }
        }
        Text("${if (isEn) "Size" else "גודל"}: ${String.format(Locale.US, "%.1fx", activeStk.sizeScale)} • ${if (isEn) "Opacity" else "שקיפות"}: ${(activeStk.opacity * 100).roundToInt()}% • ${activeStk.rotationDeg.roundToInt()}°", color = Color(0xFF94A3B8), fontSize = 9.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Slider(value = activeStk.sizeScale, onValueChange = { v -> updateStk { it.copy(sizeScale = v) } }, valueRange = 0.45f..2.2f, modifier = Modifier.weight(1f).height(20.dp))
            Slider(value = activeStk.opacity, onValueChange = { v -> updateStk { it.copy(opacity = v) } }, valueRange = 0.2f..1.0f, modifier = Modifier.weight(1f).height(20.dp))
            Slider(value = activeStk.rotationDeg, onValueChange = { v -> updateStk { it.copy(rotationDeg = v) } }, valueRange = -180f..180f, modifier = Modifier.weight(1f).height(20.dp))
        }
        Text(if (isEn) "Position X / Y" else "מיקום חופשי X / Y", color = Color(0xFF94A3B8), fontSize = 9.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Slider(value = activeStk.xOffsetFrac, onValueChange = { v -> updateStk { it.copy(xOffsetFrac = v) } }, valueRange = -0.5f..0.5f, modifier = Modifier.weight(1f).height(20.dp))
            Slider(value = activeStk.yOffsetFrac, onValueChange = { v -> updateStk { it.copy(yOffsetFrac = v) } }, valueRange = -0.5f..0.5f, modifier = Modifier.weight(1f).height(20.dp))
        }
    }
}

// -------------------------------------------------------------------------
// 5. NEW: VIDEO VFX PANEL (12 Real FFmpeg Special Effects)
// -------------------------------------------------------------------------

@Composable
internal fun CapCutVfxPanel(
    selectedVfx: CapCutVideoVfx,
    isEn: Boolean,
    onSelectVfx: (CapCutVideoVfx) -> Unit
) {
    Text(if (isEn) "Video Special Effects (12 FFmpeg VFX):" else "אפקטי וידאו מיוחדים (12 אפקטי FFmpeg):", color = CcPink, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        CapCutVideoVfx.entries.chunked(3).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { fx ->
                    val sel = selectedVfx == fx
                    Surface(
                        onClick = { onSelectVfx(fx) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(9.dp),
                        color = if (sel) CcPink.copy(alpha = 0.28f) else Color(0xFF0E1522),
                        border = BorderStroke(1.dp, if (sel) CcPink else CcBorder)
                    ) {
                        Text(
                            text = if (isEn) fx.labelEn else fx.labelHe,
                            color = if (sel) Color.White else Color(0xFFCBD5E1),
                            fontSize = 9.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp)
                        )
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

// -------------------------------------------------------------------------
// 6. FILTERS & PRO LOOK PRESETS + ADJUST PANEL
// -------------------------------------------------------------------------

@Composable
internal fun CapCutFiltersPanel(
    colorFilter: ConverterVideoColorFx,
    isEn: Boolean,
    onSelectFilter: (ConverterVideoColorFx) -> Unit,
    onApplyLookPreset: (ConverterVideoColorFx, CapCutColorAdjust) -> Unit
) {
    Text(if (isEn) "Cinema LUT & Color Filters:" else "פילטרים קולנועיים לוידאו:", color = CcPink, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        ConverterVideoColorFx.entries.forEach { fx ->
            CcChip(if (isEn) fx.labelEn else fx.labelHe, colorFilter == fx, CcPink) { onSelectFilter(fx) }
        }
    }
    Text(if (isEn) "One-Tap Pro Color Grades:" else "ערכות צבע מוכנות בלחיצה:", color = CcCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        CcChip(if (isEn) "TikTok Crisp" else "טיקטוק חד", false, CcCyan) {
            onApplyLookPreset(ConverterVideoColorFx.VIVID, CapCutColorAdjust(brightness = 0.04f, contrast = 1.12f, saturation = 1.22f, sharpness = 0.7f))
        }
        CcChip(if (isEn) "Golden Hour" else "שקיעה חמה", false, CcAmber) {
            onApplyLookPreset(ConverterVideoColorFx.WARM, CapCutColorAdjust(brightness = 0.03f, contrast = 1.08f, saturation = 1.18f, warmth = 0.25f, vignette = true))
        }
        CcChip(if (isEn) "Moody Dark" else "אפל קולנועי", false, CcViolet) {
            onApplyLookPreset(ConverterVideoColorFx.TEAL_ORANGE, CapCutColorAdjust(brightness = -0.08f, contrast = 1.24f, saturation = 0.92f, vignette = true))
        }
        CcChip(if (isEn) "Cyber Neon" else "סייבר ניאון", false, CcPink) {
            onApplyLookPreset(ConverterVideoColorFx.COOL_CYBER, CapCutColorAdjust(contrast = 1.2f, saturation = 1.45f, warmth = -0.22f, sharpness = 0.5f))
        }
        CcChip(if (isEn) "Clean Reset" else "איפוס מלא", false, CcRed) {
            onApplyLookPreset(ConverterVideoColorFx.NONE, CapCutColorAdjust())
        }
    }
}

@Composable
internal fun CapCutAdjustPanel(
    adjust: CapCutColorAdjust,
    compareOriginal: Boolean,
    isEn: Boolean,
    onUpdateAdjust: (CapCutColorAdjust) -> Unit,
    onToggleCompare: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(if (isEn) "Pro Color Adjust (Live Preview)" else "כוונון צבע מקצועי (תצוגה חיה)", color = CcCyan, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CcChip(if (isEn) "Compare" else "לפני/אחרי", compareOriginal, CcAmber, onToggleCompare)
            CcChip(if (isEn) "Reset" else "איפוס", false, CcRed) { onUpdateAdjust(CapCutColorAdjust()) }
        }
    }
    Text("${if (isEn) "Brightness" else "בהירות"}: ${String.format(Locale.US, "%+.2f", adjust.brightness)} • ${if (isEn) "Contrast" else "ניגודיות"}: ${String.format(Locale.US, "%.2f", adjust.contrast)}", color = Color.White, fontSize = 9.5.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Slider(value = adjust.brightness, onValueChange = { onUpdateAdjust(adjust.copy(brightness = it)) }, valueRange = -0.35f..0.35f, modifier = Modifier.weight(1f).height(20.dp))
        Slider(value = adjust.contrast, onValueChange = { onUpdateAdjust(adjust.copy(contrast = it)) }, valueRange = 0.6f..1.8f, modifier = Modifier.weight(1f).height(20.dp))
    }
    Text("${if (isEn) "Saturation" else "רוויה"}: ${String.format(Locale.US, "%.2f", adjust.saturation)} • ${if (isEn) "Sharpness" else "חדות"}: ${String.format(Locale.US, "%.1f", adjust.sharpness)}", color = Color.White, fontSize = 9.5.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Slider(value = adjust.saturation, onValueChange = { onUpdateAdjust(adjust.copy(saturation = it)) }, valueRange = 0f..2.2f, modifier = Modifier.weight(1f).height(20.dp))
        Slider(value = adjust.sharpness, onValueChange = { onUpdateAdjust(adjust.copy(sharpness = it)) }, valueRange = 0f..2.0f, modifier = Modifier.weight(1f).height(20.dp))
    }
    Text("${if (isEn) "Warmth" else "טמפרטורה (חום/קור)"}: ${String.format(Locale.US, "%+.2f", adjust.warmth)} • ${if (isEn) "Gamma" else "גאמה"}: ${String.format(Locale.US, "%.2f", adjust.gamma)}", color = Color.White, fontSize = 9.5.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Slider(value = adjust.warmth, onValueChange = { onUpdateAdjust(adjust.copy(warmth = it)) }, valueRange = -0.35f..0.35f, modifier = Modifier.weight(1f).height(20.dp))
        Slider(value = adjust.gamma, onValueChange = { onUpdateAdjust(adjust.copy(gamma = it)) }, valueRange = 0.65f..1.55f, modifier = Modifier.weight(1f).height(20.dp))
    }
    CcChip(if (isEn) "Cinema Vignette" else "וינייט קולנועי (הצללת פינות)", adjust.vignette, CcViolet) { onUpdateAdjust(adjust.copy(vignette = !adjust.vignette)) }
}

// -------------------------------------------------------------------------
// 7. NEW: CHROMA KEY & PRIVACY BLUR PANEL
// -------------------------------------------------------------------------

@Composable
internal fun CapCutChromaPrivacyPanel(
    chromaEnabled: Boolean,
    chromaHex: String,
    chromaSim: Float,
    chromaBlend: Float,
    privacyBlurZone: CapCutPrivacyZone,
    privacyMosaic: Boolean,
    isEn: Boolean,
    onToggleChroma: () -> Unit,
    onSelectChromaColor: (String) -> Unit,
    onChromaSimChange: (Float) -> Unit,
    onChromaBlendChange: (Float) -> Unit,
    onSelectPrivacyZone: (CapCutPrivacyZone) -> Unit,
    onTogglePrivacyMosaic: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(if (isEn) "Chroma Key (Green/Blue Screen)" else "מסך ירוק / כחול (Chroma Key)", color = CcEmerald, fontSize = 11.sp, fontWeight = FontWeight.Black)
        CcChip(if (chromaEnabled) (if (isEn) "ON ✓" else "פעיל ✓") else (if (isEn) "OFF" else "כבוי"), chromaEnabled, CcEmerald, onToggleChroma)
    }
    if (chromaEnabled) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            CcChip(if (isEn) "Green 0x00FF00" else "מסך ירוק", chromaHex == "0x00FF00", CcEmerald) { onSelectChromaColor("0x00FF00") }
            CcChip(if (isEn) "Blue 0x0000FF" else "מסך כחול", chromaHex == "0x0000FF", CcCyan) { onSelectChromaColor("0x0000FF") }
            CcChip(if (isEn) "Black Luma" else "רקע שחור", chromaHex == "0x000000", CcViolet) { onSelectChromaColor("0x000000") }
        }
        Text("${if (isEn) "Sensitivity" else "רגישות"}: ${(chromaSim * 100).roundToInt()}% • ${if (isEn) "Edge Blend" else "ריכוך קצוות"}: ${(chromaBlend * 100).roundToInt()}%", color = Color(0xFFCBD5E1), fontSize = 9.5.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Slider(value = chromaSim, onValueChange = onChromaSimChange, valueRange = 0.08f..0.42f, modifier = Modifier.weight(1f).height(20.dp))
            Slider(value = chromaBlend, onValueChange = onChromaBlendChange, valueRange = 0.02f..0.30f, modifier = Modifier.weight(1f).height(20.dp))
        }
        Text(if (isEn) "Tip: Pick any HD stock background in Canvas tab to place behind your keyed video!" else "טיפ: בחר תמונת רקע HD בלשונית 'קנבס' כדי לשתול מאחורי המסך הירוק!", color = Color(0xFF94A3B8), fontSize = 9.sp)
    }

    HorizontalDivider(color = CcBorder)
    Text(if (isEn) "Privacy Blur / Censor Zone:" else "טשטוש פרטיות / צנזורת אזור:", color = CcCyan, fontSize = 11.sp, fontWeight = FontWeight.Black)
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CapCutPrivacyZone.entries.forEach { z ->
            CcChip(if (isEn) z.labelEn else z.labelHe, privacyBlurZone == z, CcCyan) { onSelectPrivacyZone(z) }
        }
    }
    if (privacyBlurZone != CapCutPrivacyZone.NONE) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            CcChip(if (isEn) "Smooth Blur" else "טשטוש חלק", !privacyMosaic, CcViolet) { if (privacyMosaic) onTogglePrivacyMosaic() }
            CcChip(if (isEn) "Pixel Mosaic" else "פיקסול צנזורה", privacyMosaic, CcPink) { if (!privacyMosaic) onTogglePrivacyMosaic() }
        }
    }
}

// -------------------------------------------------------------------------
// 8. CANVAS & ONLINE HD STOCK BACKGROUNDS (with Pagination!)
// -------------------------------------------------------------------------

@Composable
internal fun CapCutCanvasBackgroundPanel(
    canvasRatio: ConverterAspectRatio,
    blurBgFill: Boolean,
    cropFillCanvas: Boolean,
    selectedBgThumbUrl: String?,
    selectedColorArgb: Int,
    exportFps: Int,
    isEn: Boolean,
    onSelectRatio: (ConverterAspectRatio) -> Unit,
    onSetBlurFill: (Boolean) -> Unit,
    onToggleCropFill: () -> Unit,
    onSetSolidColor: (Int) -> Unit,
    onSelectFps: (Int) -> Unit,
    onSelectOnlineBg: (CapCutOnlineBackground) -> Unit
) {
    var bgSource by remember { mutableStateOf(CapCutBgSource.PICSUM) }
    var searchQ by remember { mutableStateOf("neon city night") }
    var activeQ by remember { mutableStateOf("neon city night") }
    var picsumPage by remember { mutableIntStateOf(1) }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var bgItems by remember { mutableStateOf<List<CapCutOnlineBackground>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(bgSource, activeQ, picsumPage, refreshNonce) {
        isLoading = true
        bgItems = CapCutOnlineAssetRepo.fetchStockBackgrounds(bgSource, activeQ, page = picsumPage, forceRefresh = refreshNonce > 0)
        isLoading = false
    }

    Text(if (isEn) "Canvas Ratio, Fit/Fill & HD Backgrounds:" else "יחס מסך, התאמה ורקעי HD מהרשת:", color = CcViolet, fontSize = 11.sp, fontWeight = FontWeight.Black)
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        ConverterAspectRatio.entries.forEach { ar ->
            CcChip(if (isEn) ar.labelEn.substringBefore(" ") else ar.labelHe.substringBefore(" "), canvasRatio == ar, CcViolet) { onSelectRatio(ar) }
        }
    }
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf(24 to "24fps", 30 to "30fps", 60 to "60fps").forEach { (fps, lbl) ->
            CcChip(lbl, exportFps == fps, CcEmerald) { onSelectFps(fps) }
        }
        CcChip(if (cropFillCanvas) (if (isEn) "Fill Crop" else "מלא מסך (חיתוך)") else (if (isEn) "Fit Inside" else "התאם בפנים"), cropFillCanvas, CcAmber, onToggleCropFill)
        CcChip(if (isEn) "Blur Video BG" else "רקע וידאו מטושטש", blurBgFill && selectedBgThumbUrl == null, CcPink) { onSetBlurFill(true) }
    }
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            AndroidColor.BLACK to "שחור",
            AndroidColor.rgb(12, 24, 52) to "כחול לילה",
            AndroidColor.rgb(34, 10, 56) to "סגול עמוק",
            AndroidColor.rgb(18, 42, 34) to "אמרלד",
            AndroidColor.rgb(58, 12, 28) to "בורדו",
            AndroidColor.WHITE to "לבן"
        ).forEach { (c, lbl) ->
            CcChip(lbl, !blurBgFill && selectedBgThumbUrl == null && selectedColorArgb == c, CcCyan) { onSetSolidColor(c) }
        }
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        CapCutBgSource.entries.forEach { src ->
            CcChip(if (isEn) src.labelEn else src.labelHe, bgSource == src, CcCyan) { bgSource = src }
        }
        if (bgSource == CapCutBgSource.PICSUM) {
            CcChip("◀", false, CcAmber) { if (picsumPage > 1) picsumPage-- }
            Text("P$picsumPage", color = Color(0xFFCBD5E1), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
            CcChip("▶", false, CcAmber) { picsumPage = (picsumPage % 25) + 1 }
        }
    }

    if (bgSource != CapCutBgSource.PICSUM) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            OutlinedTextField(
                value = searchQ,
                onValueChange = { searchQ = it },
                placeholder = { Text(if (isEn) "Search background..." else "חפש רקע באנגלית...", fontSize = 10.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Surface(onClick = { activeQ = searchQ.trim(); refreshNonce++ }, shape = RoundedCornerShape(9.dp), color = CcCyan) {
                Icon(Icons.Rounded.Search, null, tint = Color.Black, modifier = Modifier.padding(10.dp).size(18.dp))
            }
        }
    }

    if (isLoading) {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.Center) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CcCyan)
        }
    } else if (bgItems.isNotEmpty()) {
        Column(modifier = Modifier.fillMaxWidth().heightIn(max = 136.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            bgItems.chunked(3).forEach { rowItems ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    rowItems.forEach { bg ->
                        val isSel = selectedBgThumbUrl == bg.thumbUrl
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(if (isSel) 2.dp else 1.dp, if (isSel) CcCyan else CcBorder, RoundedCornerShape(8.dp))
                                .clickable { onSelectOnlineBg(bg) }
                        ) {
                            CapCutOnlineImage(
                                primaryUrl = bg.thumbUrl,
                                fallbackUrl = bg.fullUrl,
                                contentDescription = bg.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------
// 9. NEW: PRO TEMPLATES & BEAT MARKERS PANEL
// -------------------------------------------------------------------------

@Composable
internal fun CapCutTemplatesAndMarkersPanel(
    markers: List<Float>,
    playheadSec: Float,
    totalDurationSec: Float,
    clipCount: Int,
    layerCount: Int,
    isEn: Boolean,
    onAddMarker: () -> Unit,
    onJumpMarker: (Float) -> Unit,
    onAutoSplitAtMarkers: () -> Unit,
    onClearMarkers: () -> Unit,
    onApplyTemplate: (String) -> Unit
) {
    Text(if (isEn) "Beat / Cut Markers (${markers.size})" else "סימניות קצב וחיתוך על ציר הזמן (${markers.size})", color = CcAmber, fontSize = 11.sp, fontWeight = FontWeight.Black)
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        CcChip(if (isEn) "+ Mark @ ${formatCapCutTime(playheadSec)}" else "+ סמן ב-${formatCapCutTime(playheadSec)}", true, CcAmber, onAddMarker)
        if (markers.isNotEmpty()) {
            CcChip(if (isEn) "Auto-Split All!" else "פצל בכל הסימניות!", true, CcCyan, onAutoSplitAtMarkers)
            CcChip(if (isEn) "Clear" else "נקה", false, CcRed, onClearMarkers)
        }
    }
    if (markers.isNotEmpty()) {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            markers.sorted().forEachIndexed { i, sec ->
                CcChip("#${i + 1} ${formatCapCutTime(sec)}", false, CcEmerald) { onJumpMarker(sec) }
            }
        }
    }

    HorizontalDivider(color = CcBorder)
    Text(if (isEn) "One-Tap Studio Templates:" else "תבניות עריכה מקצועיות בלחיצה אחת:", color = CcPink, fontSize = 11.sp, fontWeight = FontWeight.Black)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf(
            "REELS_VIRAL" to (if (isEn) "🔥 Viral Reels (9:16 + Vivid + Neon Title + LUFS)" else "🔥 Reels ויראלי (9:16 + צבעים חיים + כותרת ניאון + LUFS)"),
            "CINEMA_21_9" to (if (isEn) "🎬 Cinema 21:9 (Warm Film + Bars + Vignette + 24fps)" else "🎬 קולנוע 21:9 (פסי קולנוע + חם + וינייט + 24fps)"),
            "GAMING_60" to (if (isEn) "🎮 Gaming Highlight (60fps + Glitch VFX + Bass Boost)" else "🎮 היילייט גיימינג (60fps + אפקט Glitch + חיזוק באס)"),
            "AESTHETIC_SLOW" to (if (isEn) "🌙 Aesthetic Slow-Mo (0.75x + Dream Glow + Fade)" else "🌙 אסתטי איטי (0.75x + זוהר חלומי + Fade)"),
            "PODCAST_CLEAN" to (if (isEn) "🎙 Clean Vlog / Podcast (Denoise + -14 LUFS + Subtitles)" else "🎙 וולוג / פודקאסט נקי (ניקוי רעשים + -14 LUFS + כתובית)")
        ).forEach { (id, label) ->
            Surface(
                onClick = { onApplyTemplate(id) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(9.dp),
                color = Color(0xFF0E1522),
                border = BorderStroke(1.dp, CcBorder)
            ) {
                Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
            }
        }
    }

    Text(
        text = if (isEn) "Project: $clipCount clip(s) • $layerCount overlay(s) • ${formatCapCutTime(totalDurationSec)}"
        else "סיכום פרויקט: $clipCount קטעים • $layerCount שכבות • אורך ${formatCapCutTime(totalDurationSec)}",
        color = Color(0xFF8FA2BC), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace
    )
}


// -------------------------------------------------------------------------
// 9B. PRO TRANSITIONS STUDIO PANEL
//     • Per-Cut Selector + Apply-To-All + Duration Slider
//     • 36 Built-In FFmpeg 8.1 Xfade Presets (6 Categories)
//     • Live Online Transition Clips & Shaders:
//       Mixkit Videos, Archive.org VFX, Wikimedia Video, GL-Transitions
// -------------------------------------------------------------------------

@Composable
internal fun CapCutTransitionsStudioPanel(
    clipCount: Int,
    selectedCutIdx: Int,
    currentCutTransition: CapCutCutTransition,
    isEn: Boolean,
    onSelectCutIdx: (Int) -> Unit,
    onSelectBuiltinStyle: (CapCutTransitionStyle) -> Unit,
    onChangeDuration: (Float) -> Unit,
    onChangeOnlineMode: (CapCutOnlineTransitionMode) -> Unit,
    onApplyOnlineTransition: (CapCutOnlineTransitionClip, CapCutOnlineTransitionMode) -> Unit,
    onApplyToAllCuts: () -> Unit,
    onClearCut: () -> Unit
) {
    var tabMode by remember { mutableStateOf("ONLINE") } // "BUILTIN" | "ONLINE"
    var builtinGroup by remember { mutableStateOf(CapCutTransitionGroup.DISSOLVE) }
    var webSource by remember { mutableStateOf(CapCutTransitionWebSource.MIXKIT) }
    var preferredMode by remember { mutableStateOf(CapCutOnlineTransitionMode.OVERLAY_SCREEN) }
    var searchQ by remember { mutableStateOf("transition") }
    var activeQ by remember { mutableStateOf("transition") }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var onlineItems by remember { mutableStateOf<List<CapCutOnlineTransitionClip>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(tabMode, webSource, activeQ, refreshNonce) {
        if (tabMode == "ONLINE") {
            isLoading = true
            onlineItems = CapCutOnlineAssetRepo.fetchOnlineTransitions(webSource, activeQ, forceRefresh = refreshNonce > 0)
            isLoading = false
        }
    }

    val cutsCount = (clipCount - 1).coerceAtLeast(0)
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (cutsCount > 0) {
                if (isEn) "Transitions (Cut #${selectedCutIdx + 1}/$cutsCount)" else "מעברים בין קטעים (חיבור #${selectedCutIdx + 1}/$cutsCount)"
            } else {
                if (isEn) "Split into 2+ clips first to add transitions" else "פצל ל-2 קטעים או יותר (כפתור 'פצל') להוספת מעברים"
            },
            color = CcAmber, fontSize = 11.sp, fontWeight = FontWeight.Black
        )
        if (cutsCount > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (cutsCount > 1) {
                    CcChip(if (isEn) "All Cuts" else "החל על הכל", true, CcCyan, onApplyToAllCuts)
                }
                if (currentCutTransition.isActive) {
                    CcChip(if (isEn) "Clear" else "נקה", false, CcRed, onClearCut)
                }
            }
        }
    }

    // Cut Selector Chips (when multiple cuts exist)
    if (cutsCount > 1) {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (c in 0 until cutsCount) {
                CcChip("◆ #${c + 1}→#${c + 2}", selectedCutIdx == c, CcAmber) { onSelectCutIdx(c) }
            }
        }
    }

    // Active Cut Status Badge + Duration Slider
    if (currentCutTransition.isActive) {
        val activeDesc = when {
            !currentCutTransition.onlineTitle.isNullOrBlank() -> "🌐 ${currentCutTransition.onlineTitle} (${if (isEn) currentCutTransition.onlineMode.labelEn else currentCutTransition.onlineMode.labelHe})"
            else -> "✨ ${if (isEn) currentCutTransition.style.labelEn else currentCutTransition.style.labelHe}"
        }
        Text(activeDesc, color = CcEmerald, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${if (isEn) "Duration" else "משך"}: ${String.format(Locale.US, "%.2fs", currentCutTransition.durationSec)}", color = Color.White, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace)
            Slider(
                value = currentCutTransition.durationSec,
                onValueChange = { onChangeDuration((it * 20).roundToInt() / 20f) },
                valueRange = 0.25f..2.2f,
                modifier = Modifier.weight(1f).height(20.dp)
            )
        }
        if (!currentCutTransition.onlineVideoPath.isNullOrBlank()) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    CapCutOnlineTransitionMode.OVERLAY_SCREEN,
                    CapCutOnlineTransitionMode.OVERLAY_ADD,
                    CapCutOnlineTransitionMode.STINGER_CLIP
                ).forEach { m ->
                    CcChip(if (isEn) m.labelEn else m.labelHe, currentCutTransition.onlineMode == m, CcPink) { onChangeOnlineMode(m) }
                }
            }
        }
    }

    // Switch between Built-in 36 Xfade Presets vs Online Transition Sites
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        CcChip(if (isEn) "🌐 Online Transition Sites" else "🌐 מאתרי מעברים (Mixkit / GL / Archive)", tabMode == "ONLINE", CcCyan) { tabMode = "ONLINE" }
        CcChip(if (isEn) "⚡ 36 Built-in Xfade" else "⚡ 36 מעברים מובנים", tabMode == "BUILTIN", CcAmber) { tabMode = "BUILTIN" }
    }

    if (tabMode == "BUILTIN") {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CapCutTransitionGroup.entries.forEach { grp ->
                CcChip(if (isEn) grp.labelEn else grp.labelHe, builtinGroup == grp, CcViolet) { builtinGroup = grp }
            }
        }
        val groupItems = CapCutTransitionStyle.entries.filter { it == CapCutTransitionStyle.NONE || it.group == builtinGroup }
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            groupItems.chunked(3).forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    row.forEach { tr ->
                        val sel = currentCutTransition.style == tr && currentCutTransition.onlineVideoPath == null && currentCutTransition.customXfadeExpr == null
                        Surface(
                            onClick = { onSelectBuiltinStyle(tr) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(8.dp),
                            color = if (sel) CcAmber.copy(alpha = 0.28f) else Color(0xFF0E1522),
                            border = BorderStroke(1.dp, if (sel) CcAmber else CcBorder)
                        ) {
                            Text(
                                text = if (isEn) tr.labelEn else tr.labelHe,
                                color = if (sel) Color.White else Color(0xFFCBD5E1),
                                fontSize = 9.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    } else {
        // Online Sites Selector (Mixkit / Archive.org / Wikimedia / GL-Transitions)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CapCutTransitionWebSource.entries.forEach { src ->
                CcChip(if (isEn) src.labelEn else src.labelHe, webSource == src, CcCyan) { webSource = src }
            }
        }

        // How to apply online video clips
        if (webSource != CapCutTransitionWebSource.GL_TRANSITIONS) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(
                    CapCutOnlineTransitionMode.OVERLAY_SCREEN,
                    CapCutOnlineTransitionMode.OVERLAY_ADD,
                    CapCutOnlineTransitionMode.STINGER_CLIP
                ).forEach { m ->
                    CcChip(if (isEn) m.labelEn else m.labelHe, preferredMode == m, CcPink) { preferredMode = m }
                }
            }
        }

        // Search Row
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            OutlinedTextField(
                value = searchQ,
                onValueChange = { searchQ = it },
                placeholder = { Text(if (isEn) "Search transitions (glitch, light leak, fire)..." else "חפש מעבר באנגלית (glitch, light leak, fire)...", fontSize = 10.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Surface(onClick = { activeQ = searchQ.trim().ifBlank { "transition" }; refreshNonce++ }, shape = RoundedCornerShape(9.dp), color = CcCyan) {
                Icon(Icons.Rounded.Search, null, tint = Color.Black, modifier = Modifier.padding(10.dp).size(18.dp))
            }
        }

        // Quick Preset Categories for Transition Sites
        val quickCats = if (webSource == CapCutTransitionWebSource.GL_TRANSITIONS) {
            listOf("transition" to "הכל", "cube" to "Cube 3D", "swirl" to "Swirl", "flash" to "Flash", "blinds" to "Blinds", "burn" to "Film Burn", "diamond" to "Diamond", "curl" to "Page Curl")
        } else {
            listOf(
                "transition" to "מעברים",
                "glitch" to "Glitch",
                "light leak" to "Light Leak",
                "fire" to "אש / Film Burn",
                "smoke" to "עשן",
                "neon" to "ניאון",
                "abstract" to "אבסטרקט",
                "sparkles" to "ניצוצות"
            )
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            quickCats.forEach { (q, lbl) ->
                CcChip(lbl, activeQ.equals(q, true), CcAmber) { searchQ = q; activeQ = q }
            }
        }

        when {
            isLoading -> Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = CcCyan)
                Spacer(Modifier.width(8.dp))
                Text(if (isEn) "Fetching live transitions from ${webSource.labelEn}..." else "מושך קטעי מעברים חיים מ-${webSource.labelHe}...", color = Color(0xFF94A3B8), fontSize = 10.sp)
            }
            onlineItems.isEmpty() -> Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(if (isEn) "No transitions returned — retry" else "לא התקבלו מעברים — נסה שוב", color = CcAmber, fontSize = 10.sp)
                CcChip(if (isEn) "Retry" else "רענן", false, CcCyan) { refreshNonce++ }
            }
            webSource == CapCutTransitionWebSource.GL_TRANSITIONS -> {
                Column(modifier = Modifier.fillMaxWidth().heightIn(max = 175.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    onlineItems.chunked(2).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            row.forEach { gl ->
                                val sel = currentCutTransition.onlineTitle == gl.title
                                Surface(
                                    onClick = { onApplyOnlineTransition(gl, CapCutOnlineTransitionMode.GL_XFADE) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(9.dp),
                                    color = if (sel) CcViolet.copy(alpha = 0.28f) else Color(0xFF0E1522),
                                    border = BorderStroke(1.dp, if (sel) CcViolet else CcBorder)
                                ) {
                                    Column(modifier = Modifier.padding(7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(gl.title, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("GL-Transitions Shader", color = CcCyan, fontSize = 8.sp)
                                    }
                                }
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            else -> {
                Column(modifier = Modifier.fillMaxWidth().heightIn(max = 185.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    onlineItems.chunked(3).forEach { row ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { clipItem ->
                                val sel = currentCutTransition.onlineTitle == clipItem.title
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(Color(0xFF0E1522))
                                        .border(if (sel) 2.dp else 1.dp, if (sel) CcCyan else CcBorder, RoundedCornerShape(9.dp))
                                        .clickable { onApplyOnlineTransition(clipItem, preferredMode) }
                                        .padding(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Box(modifier = Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF152033)), contentAlignment = Alignment.Center) {
                                        if (clipItem.thumbUrl.isNotBlank()) {
                                            CapCutOnlineImage(
                                                primaryUrl = clipItem.thumbUrl,
                                                contentDescription = clipItem.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Surface(color = Color.Black.copy(alpha = 0.65f), shape = RoundedCornerShape(4.dp), modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp)) {
                                            Text(clipItem.sourceName, color = CcCyan, fontSize = 7.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp))
                                        }
                                    }
                                    Text(clipItem.title, color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

// -------------------------------------------------------------------------
// 10. BOTTOM 12-STATION DOCK + EXPORT SETTINGS DIALOG + EXTRACT AUDIO DIALOG
// -------------------------------------------------------------------------

@Composable
internal fun CapCutBottomDock(activeTool: CapCutDockTool, isEn: Boolean, onSelect: (CapCutDockTool) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(CcSurface)
            .border(BorderStroke(1.dp, CcBorder))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        CapCutDockTool.entries.forEach { t ->
            val sel = activeTool == t
            val col = when (t) {
                CapCutDockTool.EDIT -> CcCyan
                CapCutDockTool.AUDIO -> CcEmerald
                CapCutDockTool.SFX -> CcViolet
                CapCutDockTool.TEXT -> CcPink
                CapCutDockTool.OVERLAY -> CcAmber
                CapCutDockTool.VFX -> Color(0xFFFF5E7E)
                CapCutDockTool.FILTERS -> Color(0xFFF472B6)
                CapCutDockTool.ADJUST -> Color(0xFF38BDF8)
                CapCutDockTool.CHROMA -> CcEmerald
                CapCutDockTool.CANVAS -> CcViolet
                CapCutDockTool.TRANSITIONS -> CcAmber
                CapCutDockTool.TEMPLATES -> CcPink
            }
            val icon: ImageVector = when (t) {
                CapCutDockTool.EDIT -> Icons.Rounded.ContentCut
                CapCutDockTool.AUDIO -> Icons.Rounded.MusicNote
                CapCutDockTool.SFX -> Icons.Rounded.GraphicEq
                CapCutDockTool.TEXT -> Icons.Rounded.TextFields
                CapCutDockTool.OVERLAY -> Icons.Rounded.AutoAwesome
                CapCutDockTool.VFX -> Icons.Rounded.Bolt
                CapCutDockTool.FILTERS -> Icons.Rounded.FilterVintage
                CapCutDockTool.ADJUST -> Icons.Rounded.Tune
                CapCutDockTool.CHROMA -> Icons.Rounded.FilterFrames
                CapCutDockTool.CANVAS -> Icons.Rounded.Crop
                CapCutDockTool.TRANSITIONS -> Icons.Rounded.CompareArrows
                CapCutDockTool.TEMPLATES -> Icons.Rounded.RocketLaunch
            }
            Surface(
                onClick = { onSelect(t) },
                shape = RoundedCornerShape(10.dp),
                color = if (sel) col.copy(alpha = 0.24f) else Color.Transparent,
                border = if (sel) BorderStroke(1.dp, col) else null
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(icon, null, tint = if (sel) col else Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
                    Text(if (isEn) t.labelEn else t.labelHe, color = if (sel) Color.White else Color(0xFF94A3B8), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
internal fun CapCutExportSettingsDialog(
    exportHeightPx: Int,
    exportFps: Int,
    exportQuality: ConverterVideoQuality,
    exportAsGif: Boolean,
    totalDurationSec: Float,
    isEn: Boolean,
    onSelectHeight: (Int) -> Unit,
    onSelectFps: (Int) -> Unit,
    onSelectQuality: (ConverterVideoQuality) -> Unit,
    onSelectAsGif: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirmExport: () -> Unit
) {
    val estMb = ((exportQuality.targetBitrateK + 192) * totalDurationSec / 8192f).coerceAtLeast(0.4f)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CcSurface,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFCBD5E1),
        title = { Text(if (isEn) "Pro Export Settings" else "הגדרות ייצוא מתקדמות", fontSize = 15.sp, fontWeight = FontWeight.Black) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (isEn) "Format:" else "פורמט פלט:", color = Color(0xFF94A3B8), fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    CcChip("MP4 Video (H.264)", !exportAsGif, CcCyan) { onSelectAsGif(false) }
                    CcChip("Animated GIF", exportAsGif, CcPink) { onSelectAsGif(true) }
                }
                Text(if (isEn) "Resolution:" else "רזולוציה:", color = Color(0xFF94A3B8), fontSize = 10.sp)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(720 to "720p HD", 1080 to "1080p FHD", 1440 to "2K QHD", 2160 to "4K UHD").forEach { (h, lbl) ->
                        CcChip(lbl, exportHeightPx == h, CcCyan) { onSelectHeight(h) }
                    }
                }
                Text(if (isEn) "Frame Rate (FPS):" else "קצב פריימים (FPS):", color = Color(0xFF94A3B8), fontSize = 10.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(24, 30, 60).forEach { fps -> CcChip("${fps}fps", exportFps == fps, CcEmerald) { onSelectFps(fps) } }
                }
                if (!exportAsGif) {
                    Text(if (isEn) "Quality / Size Preset:" else "איכות / דחיסה:", color = Color(0xFF94A3B8), fontSize = 10.sp)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(
                            ConverterVideoQuality.ULTRA,
                            ConverterVideoQuality.HIGH,
                            ConverterVideoQuality.BALANCED,
                            ConverterVideoQuality.WHATSAPP_16MB,
                            ConverterVideoQuality.DISCORD_8MB
                        ).forEach { q ->
                            CcChip(if (isEn) q.labelEn else q.labelHe, exportQuality == q, CcAmber) { onSelectQuality(q) }
                        }
                    }
                }
                Text(
                    text = if (isEn) "Est. size: ~${String.format(Locale.US, "%.1f", estMb)} MB • ${formatCapCutTime(totalDurationSec)}"
                    else "גודל משוער: ~${String.format(Locale.US, "%.1f", estMb)} MB • אורך ${formatCapCutTime(totalDurationSec)}",
                    color = CcCyan, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onDismiss(); onConfirmExport() },
                colors = ButtonDefaults.buttonColors(containerColor = CcCyan, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp)
            ) { Text(if (isEn) "Export Now" else "ייצא עכשיו", fontWeight = FontWeight.Black) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (isEn) "Cancel" else "ביטול", color = Color(0xFF94A3B8)) }
        }
    )
}

@Composable
internal fun CapCutExtractAudioDialog(
    activeItem: ConverterInputFile,
    controller: SonifyMediaConverterController,
    isEn: Boolean,
    onDismiss: () -> Unit
) {
    var fmt by remember { mutableStateOf(ConverterAudioFormat.MP3) }
    var br by remember { mutableIntStateOf(320) }
    var fastCopy by remember { mutableStateOf(false) }
    var norm by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CcSurface,
        titleContentColor = Color.White,
        textContentColor = Color(0xFFCBD5E1),
        title = { Text(if (isEn) "Extract Audio from Video" else "המרת וידאו לאודיו (חילוץ פסקול)", fontSize = 15.sp, fontWeight = FontWeight.Black) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("\u2066${activeItem.displayName}\u2069", color = CcCyan, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(ConverterAudioFormat.MP3, ConverterAudioFormat.M4A, ConverterAudioFormat.WAV, ConverterAudioFormat.FLAC, ConverterAudioFormat.OPUS, ConverterAudioFormat.OGG).forEach { f ->
                        CcChip(f.label, fmt == f, CcEmerald) { fmt = f }
                    }
                }
                if (!fmt.isLossless) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(128, 192, 256, 320).forEach { b -> CcChip("${b}k", br == b, CcCyan) { br = b } }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CcChip(if (isEn) "Normalize -14 LUFS" else "נרמול -14 LUFS", norm, CcEmerald) { norm = !norm; if (norm) fastCopy = false }
                    if (fmt == ConverterAudioFormat.M4A) {
                        CcChip(if (isEn) "Fast Lossless" else "חילוץ מהיר", fastCopy, CcAmber) { fastCopy = !fastCopy; if (fastCopy) norm = false }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    SonifyProToolsEngine.runVideoToAudioExtractor(controller, activeItem, fmt, br, fastCopy, norm, 0f)
                },
                colors = ButtonDefaults.buttonColors(containerColor = CcEmerald, contentColor = Color.Black),
                shape = RoundedCornerShape(10.dp)
            ) { Text(if (isEn) "Extract ${fmt.label}" else "חלץ ל-${fmt.label}", fontWeight = FontWeight.Black) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (isEn) "Cancel" else "ביטול", color = Color(0xFF94A3B8)) }
        }
    )
}

@Composable
internal fun CcMiniPill(label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(7.dp), color = CcCard, border = BorderStroke(1.dp, CcBorder)) {
        Text(label, color = Color(0xFFCBD5E1), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
    }
}

@Composable
internal fun CcChip(label: String, active: Boolean, color: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (active) color.copy(alpha = 0.28f) else Color(0xFF0E1522),
        border = BorderStroke(1.dp, if (active) color else CcBorder)
    ) {
        Text(label, color = if (active) Color.White else Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
    }
}

internal fun formatCapCutTime(sec: Float): String {
    val safe = sec.coerceAtLeast(0f)
    val tenths = (safe * 10f).roundToInt()
    val s = (tenths / 10) % 60
    val m = (tenths / 10) / 60
    val d = tenths % 10
    return String.format(Locale.US, "%02d:%02d.%d", m, s, d)
}
