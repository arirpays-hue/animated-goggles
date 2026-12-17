package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn as Media3OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// =========================================================================
// SONIFY CAPCUT PRO STUDIO v3 — CORE MODELS, FFMPEG ENGINE & STUDIO UI
// =========================================================================

enum class CapCutDockTool(val labelHe: String, val labelEn: String) {
    EDIT("עריכה", "Edit"),
    AUDIO("אודיו", "Audio"),
    SFX("אפקטי קול", "SFX"),
    TEXT("טקסט", "Text"),
    OVERLAY("מדבקות", "Stickers"),
    VFX("אפקטים", "VFX"),
    FILTERS("פילטרים", "Filters"),
    ADJUST("התאמה", "Adjust"),
    CHROMA("מסך ירוק", "Chroma"),
    CANVAS("קנבס", "Canvas"),
    TRANSITIONS("מעברים", "Transitions"),
    TEMPLATES("תבניות", "Templates")
}

enum class CapCutTransitionStyle(val labelHe: String, val labelEn: String, val ffmpegName: String?) {
    NONE("ללא", "None", null),
    FADE("Fade חלק", "Fade", "fade"),
    DISSOLVE("מיזוג", "Dissolve", "dissolve"),
    WIPE_LEFT("מחיקה שמאלה", "Wipe Left", "wipeleft"),
    WIPE_RIGHT("מחיקה ימינה", "Wipe Right", "wiperight"),
    SLIDE_UP("החלקה למעלה", "Slide Up", "slideup"),
    SLIDE_DOWN("החלקה למטה", "Slide Down", "slidedown"),
    SLIDE_LEFT("החלקה שמאלה", "Slide Left", "slideleft"),
    SLIDE_RIGHT("החלקה ימינה", "Slide Right", "slideright"),
    CIRCLE_OPEN("פתיחת עיגול", "Circle Open", "circleopen"),
    CIRCLE_CLOSE("סגירת עיגול", "Circle Close", "circleclose"),
    SMOOTH_LEFT("מעבר רך", "Smooth", "smoothleft"),
    RADIAL("סיבוב רדיאלי", "Radial", "radial"),
    PIXELIZE("פיקסול מעבר", "Pixelize", "pixelize")
}

enum class CapCutTextStyle(val labelHe: String, val labelEn: String) {
    CLEAN_SHADOW("נקי עם צל", "Clean Shadow"),
    DARK_PILL("רקע כהה מעוגל", "Dark Pill"),
    NEON_GLOW("זוהר ניאון", "Neon Glow"),
    YELLOW_SUB("כתובית צהובה", "Cinema Sub"),
    BOLD_MEME("כותרת מם עבה", "Bold Outline"),
    GRADIENT_BADGE("תגית גרדיאנט", "Gradient Badge"),
    TYPEWRITER_BOX("קופסת כתוביות", "Subtitle Box"),
    HIGHLIGHTER("מרקר מודגש", "Highlighter")
}

enum class CapCutTextAnimation(val labelHe: String, val labelEn: String) {
    NONE("קבוע", "Static"),
    FADE("דהייה", "Fade"),
    SLIDE_UP("עלייה", "Slide Up"),
    SLIDE_DOWN("ירידה", "Slide Down"),
    ZOOM_POP("פופ כניסה", "Pop In"),
    BOUNCE("קפיצה", "Bounce")
}

enum class CapCutStickerAnim(val labelHe: String, val labelEn: String) {
    NONE("קבוע", "Static"),
    FADE("דהייה", "Fade"),
    BOUNCE("קפיצה", "Bounce"),
    FLOAT("ריחוף", "Float")
}

enum class CapCutOverlayPosition(val labelHe: String, val labelEn: String, val yFrac: Float) {
    TOP("למעלה", "Top", 0.16f),
    CENTER("מרכז", "Center", 0.50f),
    BOTTOM("למטה", "Bottom", 0.84f)
}

enum class CapCutClipMotion(val labelHe: String, val labelEn: String) {
    NONE("תנועה: רגיל", "Motion: None"),
    ZOOM_IN("זום פנימה", "Zoom In"),
    ZOOM_OUT("זום החוצה", "Zoom Out"),
    PAN_LEFT("תזוזה שמאלה", "Pan Left"),
    PAN_RIGHT("תזוזה ימינה", "Pan Right")
}

enum class CapCutVoiceFx(val labelHe: String, val labelEn: String, val afExpr: String?) {
    NONE("קול רגיל", "Normal Voice", null),
    DEEP("קול עמוק", "Deep Voice", "asetrate=44100*0.76,aresample=44100,bass=g=5"),
    CHIPMUNK("צ'יפמאנק", "Chipmunk", "asetrate=44100*1.42,aresample=44100"),
    ROBOT("רובוט", "Robot", "afftfilt=real='hypot(re,im)*sin(0)':imag='hypot(re,im)*cos(0)':win_size=512:overlap=0.75"),
    RADIO("רדיו 1950", "Retro Radio", "highpass=f=450,lowpass=f=2800,acrusher=bits=8:mode=log"),
    UNDERWATER("תת-ימי", "Underwater", "lowpass=f=480,aecho=0.8:0.88:55:0.42"),
    ECHO("הד אולם", "Hall Echo", "aecho=0.8:0.88:60|120:0.42|0.25")
}

enum class CapCutVideoVfx(val labelHe: String, val labelEn: String, val vfExpr: String?) {
    NONE("ללא אפקט", "No VFX", null),
    GLITCH_RGB("RGB Glitch", "RGB Glitch", "rgbashift=rh=-6:bh=6:rv=2:bv=-2,eq=contrast=1.12"),
    VHS_RETRO("רטרו VHS", "VHS Tape", "rgbashift=rh=-2:bh=2,eq=contrast=1.12:saturation=1.24,noise=alls=14:allf=t+u"),
    SHAKE_CAM("רעידת קצב", "Beat Shake", "crop=iw*0.92:ih*0.92:'(iw-ow)/2+sin(t*18)*12':'(ih-oh)/2+cos(t*15)*10'"),
    NEON_EDGES("קצוות ניאון", "Neon Edge", "edgedetect=low=0.08:high=0.25:mode=colormix"),
    CHROME_MIRROR("מראה כפולה", "Mirror Split", "crop=iw/2:ih:0:0,split[l][r];[r]hflip[rf];[l][rf]hstack"),
    FILM_GRAIN("פילם 35mm", "35mm Grain", "noise=alls=11:allf=t+u,eq=contrast=1.06"),
    CINEMA_21_9("פסי קולנוע", "Cinema 21:9", "drawbox=x=0:y=0:w=iw:h=ih*0.12:color=black@1:t=fill,drawbox=x=0:y=ih*0.88:w=iw:h=ih*0.12:color=black@1:t=fill"),
    DREAM_GLOW("זוהר חלומי", "Dream Glow", "gblur=sigma=1.2,eq=brightness=0.06:saturation=1.22"),
    THERMAL("תרמי חום", "Thermal", "format=gray,pseudocolor=preset=heat"),
    PIXEL_8BIT("פיקסל 8-Bit", "8-Bit Pixel", "scale=iw/10:ih/10:flags=neighbor,scale=iw*10:ih*10:flags=neighbor"),
    REC_CAMCORDER("מצלמת REC", "REC HUD", "drawbox=x=24:y=24:w=18:h=18:color=red@0.95:t=fill,drawbox=x=18:y=18:w=iw-36:h=ih-36:color=white@0.22:t=2")
}

enum class CapCutPrivacyZone(val labelHe: String, val labelEn: String) {
    NONE("ללא טשטוש", "None"),
    TOP("חלק עליון", "Top Strip"),
    CENTER("מרכז מסך", "Center"),
    BOTTOM("חלק תחתון", "Bottom Strip"),
    FULL("כל המסך", "Full Blur")
}

data class CapCutClipSegment(
    val id: String,
    val sourceStartSec: Float,
    val sourceEndSec: Float,
    val speed: Float = 1.0f,
    val reverse: Boolean = false,
    val volume: Float = 1.0f,
    val muted: Boolean = false,
    val isFreezeFrame: Boolean = false,
    val freezeDurationSec: Float = 2.5f,
    val motion: CapCutClipMotion = CapCutClipMotion.NONE
) {
    val effectiveDurationSec: Float
        get() = if (isFreezeFrame) freezeDurationSec.coerceIn(0.5f, 8.0f)
        else ((sourceEndSec - sourceStartSec).coerceAtLeast(0.15f) / speed.coerceIn(0.25f, 4.0f))
}

data class CapCutTextOverlay(
    val id: String,
    val text: String,
    val startSec: Float,
    val endSec: Float,
    val position: CapCutOverlayPosition = CapCutOverlayPosition.BOTTOM,
    val style: CapCutTextStyle = CapCutTextStyle.DARK_PILL,
    val textColorArgb: Int = AndroidColor.WHITE,
    val sizeScale: Float = 1.0f,
    val fontFamilyName: String = "System",
    val fontFilePath: String? = null,
    val animation: CapCutTextAnimation = CapCutTextAnimation.NONE,
    val rotationDeg: Float = 0f,
    val xOffsetFrac: Float = 0f,
    val yOffsetFrac: Float = 0f
)

data class CapCutStickerOverlay(
    val id: String,
    val label: String,
    val imageUri: Uri? = null,
    val startSec: Float,
    val endSec: Float,
    val corner: WatermarkPosition = WatermarkPosition.TOP_RIGHT,
    val sizeScale: Float = 1.0f,
    val localFilePath: String? = null,
    val sourceUrl: String? = null,
    val opacity: Float = 1.0f,
    val xOffsetFrac: Float = 0f,
    val yOffsetFrac: Float = 0f,
    val rotationDeg: Float = 0f,
    val animation: CapCutStickerAnim = CapCutStickerAnim.NONE
)

data class CapCutSfxEvent(
    val id: String,
    val title: String,
    val localFilePath: String,
    val startSec: Float,
    val volume: Float = 0.9f
)

data class CapCutColorAdjust(
    val brightness: Float = 0f,
    val contrast: Float = 1.0f,
    val saturation: Float = 1.0f,
    val sharpness: Float = 0f,
    val vignette: Boolean = false,
    val warmth: Float = 0f,
    val gamma: Float = 1.0f
) {
    val isModified: Boolean
        get() = abs(brightness) > 0.02f || abs(contrast - 1f) > 0.03f ||
            abs(saturation - 1f) > 0.03f || sharpness > 0.05f || vignette ||
            abs(warmth) > 0.02f || abs(gamma - 1f) > 0.03f
}

data class CapCutProjectConfig(
    val clips: List<CapCutClipSegment>,
    val textOverlays: List<CapCutTextOverlay> = emptyList(),
    val stickerOverlays: List<CapCutStickerOverlay> = emptyList(),
    val transition: CapCutTransitionStyle = CapCutTransitionStyle.NONE,
    val transitionSec: Float = 0.5f,
    val colorFilter: ConverterVideoColorFx = ConverterVideoColorFx.NONE,
    val adjust: CapCutColorAdjust = CapCutColorAdjust(),
    val canvasRatio: ConverterAspectRatio = ConverterAspectRatio.ORIGINAL,
    val blurBackgroundFill: Boolean = true,
    val rotateDeg: Int = 0,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val bgMusicUri: Uri? = null,
    val bgMusicName: String = "",
    val bgMusicVolume: Float = 0.75f,
    val originalAudioVolume: Float = 1.0f,
    val muteOriginalAudio: Boolean = false,
    val fadeInSec: Float = 0f,
    val fadeOutSec: Float = 0f,
    val normalizeLufs: Boolean = false,
    val exportHeightPx: Int = 1080,
    val exportFps: Int = 30,
    val sfxEvents: List<CapCutSfxEvent> = emptyList(),
    val canvasBgImagePath: String? = null,
    val canvasBgColorArgb: Int = AndroidColor.BLACK,
    val videoVfx: CapCutVideoVfx = CapCutVideoVfx.NONE,
    val voiceFx: CapCutVoiceFx = CapCutVoiceFx.NONE,
    val bassBoostDb: Float = 0f,
    val denoiseAudio: Boolean = false,
    val chromaEnabled: Boolean = false,
    val chromaHex: String = "0x00FF00",
    val chromaSim: Float = 0.22f,
    val chromaBlend: Float = 0.08f,
    val privacyZone: CapCutPrivacyZone = CapCutPrivacyZone.NONE,
    val privacyMosaic: Boolean = false,
    val cropFillCanvas: Boolean = false,
    val exportQuality: ConverterVideoQuality = ConverterVideoQuality.HIGH,
    val exportAsGif: Boolean = false
)

private data class CapCutUndoSnap(
    val clips: List<CapCutClipSegment>,
    val texts: List<CapCutTextOverlay>,
    val stickers: List<CapCutStickerOverlay>,
    val sfx: List<CapCutSfxEvent>,
    val markers: List<Float>,
    val selectedClipIdx: Int,
    val transition: CapCutTransitionStyle,
    val colorFilter: ConverterVideoColorFx,
    val adjust: CapCutColorAdjust,
    val videoVfx: CapCutVideoVfx,
    val canvasRatio: ConverterAspectRatio,
    val rotateDeg: Int,
    val flipH: Boolean,
    val flipV: Boolean
)

private data class OverlayRenderEntry(
    val inputIndex: Int,
    val startSec: Float,
    val endSec: Float,
    val textAnim: CapCutTextAnimation = CapCutTextAnimation.NONE,
    val stickerAnim: CapCutStickerAnim = CapCutStickerAnim.NONE,
    val isLooped: Boolean = false
)

@Stable
private class CapCutStudioState(initDurSec: Float) {
    var sourceDurationSec by mutableFloatStateOf(initDurSec)
    var clips by mutableStateOf(listOf(CapCutClipSegment("c_0", 0f, initDurSec)))
    var selectedClipIdx by mutableIntStateOf(0)
    var textOverlays by mutableStateOf<List<CapCutTextOverlay>>(emptyList())
    var selectedTextId by mutableStateOf<String?>(null)
    var stickerOverlays by mutableStateOf<List<CapCutStickerOverlay>>(emptyList())
    var selectedStickerId by mutableStateOf<String?>(null)
    var sfxEvents by mutableStateOf<List<CapCutSfxEvent>>(emptyList())
    var markers by mutableStateOf<List<Float>>(emptyList())

    var transition by mutableStateOf(CapCutTransitionStyle.NONE)
    var transitionSec by mutableFloatStateOf(0.5f)
    var colorFilter by mutableStateOf(ConverterVideoColorFx.NONE)
    var adjust by mutableStateOf(CapCutColorAdjust())
    var compareOriginal by mutableStateOf(false)
    var videoVfx by mutableStateOf(CapCutVideoVfx.NONE)

    var chromaEnabled by mutableStateOf(false)
    var chromaHex by mutableStateOf("0x00FF00")
    var chromaSim by mutableFloatStateOf(0.22f)
    var chromaBlend by mutableFloatStateOf(0.08f)
    var privacyZone by mutableStateOf(CapCutPrivacyZone.NONE)
    var privacyMosaic by mutableStateOf(false)

    var canvasRatio by mutableStateOf(ConverterAspectRatio.ORIGINAL)
    var blurBgFill by mutableStateOf(true)
    var cropFillCanvas by mutableStateOf(false)
    var canvasBgImagePath by mutableStateOf<String?>(null)
    var canvasBgThumbUrl by mutableStateOf<String?>(null)
    var canvasBgColorArgb by mutableIntStateOf(AndroidColor.BLACK)
    var rotateDeg by mutableIntStateOf(0)
    var flipH by mutableStateOf(false)
    var flipV by mutableStateOf(false)

    var bgMusicUri by mutableStateOf<Uri?>(null)
    var bgMusicName by mutableStateOf("")
    var bgMusicVol by mutableFloatStateOf(0.75f)
    var origAudioVol by mutableFloatStateOf(1.0f)
    var muteOrigAudio by mutableStateOf(false)
    var voiceFx by mutableStateOf(CapCutVoiceFx.NONE)
    var bassBoostDb by mutableFloatStateOf(0f)
    var denoiseAudio by mutableStateOf(false)
    var fadeInSec by mutableFloatStateOf(0f)
    var fadeOutSec by mutableFloatStateOf(0f)
    var normalizeLufs by mutableStateOf(false)

    var exportHeightPx by mutableIntStateOf(1080)
    var exportFps by mutableIntStateOf(30)
    var exportQuality by mutableStateOf(ConverterVideoQuality.HIGH)
    var exportAsGif by mutableStateOf(false)

    var timelineZoom by mutableFloatStateOf(1f)
    var activeDockTool by mutableStateOf(CapCutDockTool.EDIT)
    var showVideoToAudioSheet by mutableStateOf(false)
    var showExportDialog by mutableStateOf(false)
    var playheadSec by mutableFloatStateOf(0f)
    var isPlaying by mutableStateOf(false)
    var previewingAudioUrl by mutableStateOf<String?>(null)
    var videoAspectRatio by mutableFloatStateOf(16f / 9f)

    var undoStack by mutableStateOf<List<CapCutUndoSnap>>(emptyList())
    var redoStack by mutableStateOf<List<CapCutUndoSnap>>(emptyList())

    val totalTimelineSec: Float
        get() = clips.sumOf { it.effectiveDurationSec.toDouble() }.toFloat().coerceAtLeast(0.5f)

    fun captureSnap() = CapCutUndoSnap(
        clips, textOverlays, stickerOverlays, sfxEvents, markers, selectedClipIdx,
        transition, colorFilter, adjust, videoVfx, canvasRatio, rotateDeg, flipH, flipV
    )

    fun pushUndo() {
        val snap = captureSnap()
        if (undoStack.lastOrNull() != snap) {
            undoStack = (undoStack + snap).takeLast(30)
            redoStack = emptyList()
        }
    }

    private fun applySnap(s: CapCutUndoSnap) {
        clips = s.clips; textOverlays = s.texts; stickerOverlays = s.stickers
        sfxEvents = s.sfx; markers = s.markers
        selectedClipIdx = s.selectedClipIdx.coerceIn(0, (s.clips.size - 1).coerceAtLeast(0))
        transition = s.transition; colorFilter = s.colorFilter; adjust = s.adjust
        videoVfx = s.videoVfx; canvasRatio = s.canvasRatio
        rotateDeg = s.rotateDeg; flipH = s.flipH; flipV = s.flipV
        playheadSec = playheadSec.coerceIn(0f, totalTimelineSec)
    }

    fun doUndo() {
        val prev = undoStack.lastOrNull() ?: return
        redoStack = (redoStack + captureSnap()).takeLast(30)
        undoStack = undoStack.dropLast(1)
        applySnap(prev)
    }

    fun doRedo() {
        val next = redoStack.lastOrNull() ?: return
        undoStack = (undoStack + captureSnap()).takeLast(30)
        redoStack = redoStack.dropLast(1)
        applySnap(next)
    }

    fun toProjectConfig() = CapCutProjectConfig(
        clips = clips, textOverlays = textOverlays, stickerOverlays = stickerOverlays,
        transition = transition, transitionSec = transitionSec,
        colorFilter = colorFilter, adjust = adjust, canvasRatio = canvasRatio,
        blurBackgroundFill = blurBgFill, rotateDeg = rotateDeg, flipH = flipH, flipV = flipV,
        bgMusicUri = bgMusicUri, bgMusicName = bgMusicName, bgMusicVolume = bgMusicVol,
        originalAudioVolume = origAudioVol, muteOriginalAudio = muteOrigAudio,
        fadeInSec = fadeInSec, fadeOutSec = fadeOutSec, normalizeLufs = normalizeLufs,
        exportHeightPx = exportHeightPx, exportFps = exportFps, sfxEvents = sfxEvents,
        canvasBgImagePath = canvasBgImagePath, canvasBgColorArgb = canvasBgColorArgb,
        videoVfx = videoVfx, voiceFx = voiceFx, bassBoostDb = bassBoostDb,
        denoiseAudio = denoiseAudio, chromaEnabled = chromaEnabled, chromaHex = chromaHex,
        chromaSim = chromaSim, chromaBlend = chromaBlend, privacyZone = privacyZone,
        privacyMosaic = privacyMosaic, cropFillCanvas = cropFillCanvas,
        exportQuality = exportQuality, exportAsGif = exportAsGif
    )
}

// =========================================================================
// 1. FFMPEG 8.1 JNI FULL RENDER ENGINE (VFX, Chroma, Privacy, Freeze, Motion, SFX, GIF)
// =========================================================================

object CapCutProjectRenderEngine {

    private fun buildAtempoChain(speed: Double): List<String> {
        var rem = speed.coerceIn(0.25, 4.0)
        if (abs(rem - 1.0) <= 0.02) return emptyList()
        val out = mutableListOf<String>()
        while (rem > 2.0) { out.add("atempo=2.0"); rem /= 2.0 }
        while (rem < 0.5) { out.add("atempo=0.5"); rem /= 0.5 }
        if (abs(rem - 1.0) > 0.02) out.add("atempo=${String.format(Locale.US, "%.3f", rem)}")
        return out
    }

    fun renderFullProject(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        cfg: CapCutProjectConfig
    ) {
        if (cfg.clips.isEmpty()) {
            ctrl.showToolBanner("אין קטעים בציר הזמן לייצוא")
            return
        }
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outExt = if (cfg.exportAsGif) "gif" else "mp4"
        val outName = "${base}_CAPCUT_${cfg.exportHeightPx}p.$outExt"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) {
                return@launchProToolTask Pair(false, "עורך CapCut דורש מנוע FFmpeg פעיל")
            }
            val inFile = ctrl.copyToolUri(item.uri, "cc_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת קובץ הווידאו")

            // Safely resolve bgMusicUri (supports both content:// and cached file:// without deleting cache!)
            var bgMusicIsTempCopy = false
            val bgMusicFile: File? = cfg.bgMusicUri?.let { uri ->
                if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                    File(uri.path!!).takeIf { it.exists() && it.length() > 256L }
                } else {
                    bgMusicIsTempCopy = true
                    ctrl.copyToolUri(uri, "cc_bgm_${System.currentTimeMillis()}.bin")
                }
            }

            val outFile = File(ctrl.tempWorkDir, "cc_out_${System.currentTimeMillis()}.$outExt")
            val tempPngs = mutableListOf<File>()

            try {
                val (outW, outH) = resolveTargetDimensions(item, cfg)
                val hasOrigAudio = !cfg.exportAsGif && !cfg.muteOriginalAudio && MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val hasBgMusic = !cfg.exportAsGif && bgMusicFile != null && bgMusicFile.exists()
                val validSfx = if (cfg.exportAsGif) emptyList() else cfg.sfxEvents.filter { File(it.localFilePath).exists() }.take(8)
                val clips = cfg.clips
                val minClipDur = clips.minOfOrNull { it.effectiveDurationSec } ?: 1f
                val useXfade = cfg.transition.ffmpegName != null && clips.size in 2..12 && minClipDur > 0.6f
                val safeTransSec = if (useXfade) cfg.transitionSec.coerceIn(0.2f, (minClipDur * 0.36f).coerceAtMost(1.5f)) else 0f
                val totalProjSec = (clips.sumOf { it.effectiveDurationSec.toDouble() }.toFloat() - safeTransSec * (clips.size - 1)).coerceAtLeast(0.4f)
                val totalDurStr = String.format(Locale.US, "%.3f", totalProjSec)
                val expectedMs = (totalProjSec * 1000f).toLong().coerceAtLeast(1000L)
                val effFps = if (cfg.exportAsGif) 15 else cfg.exportFps.coerceIn(24, 60)

                val args = mutableListOf("-y", "-i", inFile.absolutePath)
                var nextInputIdx = 1

                val bgMusicInputIdx = if (hasBgMusic && bgMusicFile != null) {
                    args.addAll(listOf("-stream_loop", "-1", "-i", bgMusicFile.absolutePath))
                    nextInputIdx++
                } else -1

                val bgImgFile = cfg.canvasBgImagePath?.let { File(it) }?.takeIf { it.exists() }
                val bgImgInputIdx = if ((cfg.canvasRatio != ConverterAspectRatio.ORIGINAL || cfg.chromaEnabled) && bgImgFile != null) {
                    args.addAll(listOf("-loop", "1", "-framerate", "15", "-t", totalDurStr, "-i", bgImgFile.absolutePath))
                    nextInputIdx++
                } else -1

                val sfxInputIndices = mutableListOf<Pair<Int, CapCutSfxEvent>>()
                validSfx.forEach { sfx ->
                    args.addAll(listOf("-i", sfx.localFilePath))
                    sfxInputIndices.add(nextInputIdx to sfx)
                    nextInputIdx++
                }

                val overlayEntries = mutableListOf<OverlayRenderEntry>()
                cfg.textOverlays.take(12).forEachIndexed { idx, txt ->
                    if (txt.text.isNotBlank() && txt.endSec > txt.startSec + 0.1f) {
                        val png = File(ctrl.tempWorkDir, "cc_txt_${idx}_${System.currentTimeMillis()}.png")
                        if (renderTextLayerPng(png, outW, outH, txt)) {
                            tempPngs.add(png)
                            val needLoop = txt.animation == CapCutTextAnimation.FADE
                            if (needLoop) {
                                args.addAll(listOf("-loop", "1", "-framerate", "15", "-t", totalDurStr, "-i", png.absolutePath))
                            } else {
                                args.addAll(listOf("-i", png.absolutePath))
                            }
                            overlayEntries.add(OverlayRenderEntry(nextInputIdx, txt.startSec, txt.endSec, textAnim = txt.animation, isLooped = needLoop))
                            nextInputIdx++
                        }
                    }
                }

                cfg.stickerOverlays.take(12).forEachIndexed { idx, st ->
                    if (st.endSec > st.startSec + 0.1f) {
                        val png = File(ctrl.tempWorkDir, "cc_stk_${idx}_${System.currentTimeMillis()}.png")
                        if (renderStickerLayerPng(ctrl.appContext, png, outW, outH, st)) {
                            tempPngs.add(png)
                            val needLoop = st.animation == CapCutStickerAnim.FADE
                            if (needLoop) {
                                args.addAll(listOf("-loop", "1", "-framerate", "15", "-t", totalDurStr, "-i", png.absolutePath))
                            } else {
                                args.addAll(listOf("-i", png.absolutePath))
                            }
                            overlayEntries.add(OverlayRenderEntry(nextInputIdx, st.startSec, st.endSec, stickerAnim = st.animation, isLooped = needLoop))
                            nextInputIdx++
                        }
                    }
                }

                var finalVPad: String
                var finalAPad: String? = null
                val fc = buildString {
                    // 1. Per-clip trim, freeze-frame, speed, reverse, Ken Burns motion & audio
                    clips.forEachIndexed { i, clip ->
                        val stS = String.format(Locale.US, "%.3f", clip.sourceStartSec)
                        if (clip.isFreezeFrame) {
                            val holdStr = String.format(Locale.US, "%.2f", clip.freezeDurationSec.coerceIn(0.5f, 8.0f))
                            val endFreeze = String.format(Locale.US, "%.3f", clip.sourceStartSec + 0.08f)
                            append("[0:v]trim=start=$stS:end=$endFreeze,setpts=PTS-STARTPTS,tpad=stop_mode=clone:stop_duration=$holdStr,trim=duration=$holdStr,fps=$effFps,format=yuv420p[vc$i];")
                            if (hasOrigAudio) {
                                append("anullsrc=r=44100:cl=stereo:d=$holdStr[ac$i];")
                            }
                        } else {
                            val enS = String.format(Locale.US, "%.3f", clip.sourceEndSec)
                            val spd = clip.speed.coerceIn(0.25f, 4.0f)
                            append("[0:v]trim=start=$stS:end=$enS,setpts=PTS-STARTPTS")
                            if (abs(spd - 1f) > 0.02f) {
                                append(",setpts=${String.format(Locale.US, "%.4f", 1.0 / spd.toDouble())}*PTS")
                            }
                            if (clip.reverse) append(",reverse")
                            when (clip.motion) {
                                CapCutClipMotion.ZOOM_IN -> append(",scale=iw*1.16:ih*1.16,crop=iw/1.16:ih/1.16:'(iw-ow)/2':'(ih-oh)/2'")
                                CapCutClipMotion.ZOOM_OUT -> append(",scale=iw*1.10:ih*1.10,crop=iw/1.10:ih/1.10:'(iw-ow)/2':'(ih-oh)/2'")
                                CapCutClipMotion.PAN_LEFT -> append(",scale=iw*1.14:ih*1.14,crop=iw/1.14:ih/1.14:'max(0,(iw-ow)*(1-t/${String.format(Locale.US, "%.2f", clip.effectiveDurationSec)}))':'(ih-oh)/2'")
                                CapCutClipMotion.PAN_RIGHT -> append(",scale=iw*1.14:ih*1.14,crop=iw/1.14:ih/1.14:'min(iw-ow,(iw-ow)*(t/${String.format(Locale.US, "%.2f", clip.effectiveDurationSec)}))':'(ih-oh)/2'")
                                CapCutClipMotion.NONE -> {}
                            }
                            append(",fps=$effFps,format=yuv420p[vc$i];")

                            if (hasOrigAudio) {
                                append("[0:a]atrim=start=$stS:end=$enS,asetpts=PTS-STARTPTS")
                                buildAtempoChain(spd.toDouble()).forEach { append(",$it") }
                                if (clip.reverse) append(",areverse")
                                val effVol = if (clip.muted) 0f else (clip.volume * cfg.originalAudioVolume).coerceIn(0f, 3.0f)
                                if (abs(effVol - 1f) > 0.03f) {
                                    append(",volume=${String.format(Locale.US, "%.2f", effVol)}")
                                }
                                append(",aformat=sample_rates=44100:channel_layouts=stereo[ac$i];")
                            }
                        }
                    }

                    // 2. Stitch clips (xfade or concat)
                    if (clips.size == 1) {
                        append("[vc0]null[stV];")
                        if (hasOrigAudio) append("[ac0]anull[stA];")
                    } else if (useXfade) {
                        val trName = cfg.transition.ffmpegName ?: "fade"
                        val dStr = String.format(Locale.US, "%.3f", safeTransSec)
                        var curV = "[vc0]"
                        var accDur = clips[0].effectiveDurationSec
                        for (i in 1 until clips.size) {
                            val off = (accDur - safeTransSec).coerceAtLeast(0.05f)
                            val offStr = String.format(Locale.US, "%.3f", off)
                            val nextV = if (i == clips.lastIndex) "[stV]" else "[xv$i]"
                            append("${curV}[vc$i]xfade=transition=$trName:duration=$dStr:offset=$offStr$nextV;")
                            curV = nextV
                            accDur = off + clips[i].effectiveDurationSec
                        }
                        if (hasOrigAudio) {
                            var curA = "[ac0]"
                            for (i in 1 until clips.size) {
                                val nextA = if (i == clips.lastIndex) "[stA]" else "[xa$i]"
                                append("${curA}[ac$i]acrossfade=d=$dStr:c1=tri:c2=tri$nextA;")
                                curA = nextA
                            }
                        }
                    } else {
                        if (hasOrigAudio) {
                            clips.indices.forEach { i -> append("[vc$i][ac$i]") }
                            append("concat=n=${clips.size}:v=1:a=1[stV][stA];")
                        } else {
                            clips.indices.forEach { i -> append("[vc$i]") }
                            append("concat=n=${clips.size}:v=1:a=0[stV];")
                        }
                    }

                    // 3. Rotate / Flip
                    val preTransform = mutableListOf<String>()
                    when (cfg.rotateDeg % 360) {
                        90 -> preTransform.add("transpose=1")
                        180 -> preTransform.add("hflip,vflip")
                        270 -> preTransform.add("transpose=2")
                    }
                    if (cfg.flipH) preTransform.add("hflip")
                    if (cfg.flipV) preTransform.add("vflip")

                    var curV = "[stV]"
                    if (preTransform.isNotEmpty()) {
                        append("${curV}${preTransform.joinToString(",")}[trV];")
                        curV = "[trV]"
                    }

                    // 4. Chroma Key + Canvas Framing (Stock BG / Blur Video / Solid Color / Fill Crop)
                    val hexCol = String.format(Locale.US, "0x%06X", 0xFFFFFF and cfg.canvasBgColorArgb)
                    if (cfg.chromaEnabled) {
                        val simS = String.format(Locale.US, "%.2f", cfg.chromaSim.coerceIn(0.05f, 0.45f))
                        val bldS = String.format(Locale.US, "%.2f", cfg.chromaBlend.coerceIn(0.01f, 0.35f))
                        append("${curV}scale=$outW:$outH:force_original_aspect_ratio=decrease,format=rgba,chromakey=${cfg.chromaHex}:$simS:$bldS[ckFg];")
                        if (bgImgInputIdx >= 0) {
                            append("[$bgImgInputIdx:v]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,fps=$effFps,format=yuv420p[ckBg];")
                        } else {
                            append("color=c=$hexCol:s=${outW}x${outH}:r=$effFps:d=$totalDurStr[ckBg];")
                        }
                        append("[ckBg][ckFg]overlay=(W-w)/2:(H-h)/2:shortest=1[canV];")
                    } else if (cfg.cropFillCanvas) {
                        append("${curV}scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH[canV];")
                    } else if (bgImgInputIdx >= 0) {
                        append("[$bgImgInputIdx:v]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,fps=$effFps,format=yuv420p[bgImg];")
                        append("${curV}scale=$outW:$outH:force_original_aspect_ratio=decrease[fgs];")
                        append("[bgImg][fgs]overlay=(W-w)/2:(H-h)/2:shortest=1[canV];")
                    } else if (cfg.canvasRatio != ConverterAspectRatio.ORIGINAL && cfg.blurBackgroundFill) {
                        append("${curV}split[bg][fg];[bg]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,boxblur=20:5[bgb];[fg]scale=$outW:$outH:force_original_aspect_ratio=decrease[fgs];[bgb][fgs]overlay=(W-w)/2:(H-h)/2[canV];")
                    } else {
                        append("${curV}scale=$outW:$outH:force_original_aspect_ratio=decrease,pad=$outW:$outH:(ow-iw)/2:(oh-ih)/2:$hexCol[canV];")
                    }
                    curV = "[canV]"

                    // 5. Video VFX (12 effects) + Privacy Blur/Mosaic
                    cfg.videoVfx.vfExpr?.let { expr ->
                        append("${curV}$expr,scale=$outW:$outH[vfxV];")
                        curV = "[vfxV]"
                    }

                    if (cfg.privacyZone != CapCutPrivacyZone.NONE) {
                        val blurOp = if (cfg.privacyMosaic) "scale=iw/14:ih/14:flags=neighbor,scale=iw*14:ih*14:flags=neighbor" else "boxblur=18:4"
                        when (cfg.privacyZone) {
                            CapCutPrivacyZone.FULL -> {
                                append("${curV}$blurOp[prvV];")
                                curV = "[prvV]"
                            }
                            else -> {
                                val (cy, ch) = when (cfg.privacyZone) {
                                    CapCutPrivacyZone.TOP -> "0" to "ih*0.30"
                                    CapCutPrivacyZone.BOTTOM -> "ih*0.70" to "ih*0.30"
                                    else -> "ih*0.30" to "ih*0.40"
                                }
                                append("${curV}split[pbMain][pbSrc];[pbSrc]crop=iw:$ch:0:$cy,$blurOp[pbZone];[pbMain][pbZone]overlay=0:$cy[prvV];")
                                curV = "[prvV]"
                            }
                        }
                    }

                    // 6. Color Filter + Pro Adjust (Brightness, Contrast, Saturation, Gamma, Warmth, Sharpness, Vignette) + Video Fades
                    val gradeParts = mutableListOf<String>()
                    cfg.colorFilter.vfExpr?.let { gradeParts.add(it) }
                    if (cfg.adjust.isModified) {
                        val gr = (cfg.adjust.gamma + cfg.adjust.warmth * 0.45f).coerceIn(0.5f, 2.0f)
                        val gb = (cfg.adjust.gamma - cfg.adjust.warmth * 0.45f).coerceIn(0.5f, 2.0f)
                        gradeParts.add(
                            "eq=brightness=${String.format(Locale.US, "%.2f", cfg.adjust.brightness)}:contrast=${String.format(Locale.US, "%.2f", cfg.adjust.contrast)}:saturation=${String.format(Locale.US, "%.2f", cfg.adjust.saturation)}:gamma=${String.format(Locale.US, "%.2f", cfg.adjust.gamma)}:gamma_r=${String.format(Locale.US, "%.2f", gr)}:gamma_b=${String.format(Locale.US, "%.2f", gb)}"
                        )
                        if (cfg.adjust.sharpness > 0.05f) {
                            gradeParts.add("unsharp=5:5:${String.format(Locale.US, "%.2f", cfg.adjust.sharpness)}:5:5:0.0")
                        }
                        if (cfg.adjust.vignette) gradeParts.add("vignette=PI/4")
                    }
                    if (cfg.fadeInSec > 0.08f && totalProjSec > cfg.fadeInSec + 0.15f) {
                        gradeParts.add("fade=t=in:st=0:d=${String.format(Locale.US, "%.2f", cfg.fadeInSec)}")
                    }
                    if (cfg.fadeOutSec > 0.08f && totalProjSec > cfg.fadeOutSec + 0.15f) {
                        val foSt = (totalProjSec - cfg.fadeOutSec).coerceAtLeast(0.05f)
                        gradeParts.add("fade=t=out:st=${String.format(Locale.US, "%.2f", foSt)}:d=${String.format(Locale.US, "%.2f", cfg.fadeOutSec)}")
                    }
                    if (gradeParts.isNotEmpty()) {
                        append("${curV}${gradeParts.joinToString(",")}[grdV];")
                        curV = "[grdV]"
                    }

                    // 7. Timed Text & Sticker PNG Overlays with Animations
                    overlayEntries.forEachIndexed { idx, entry ->
                        val nextPad = "[ov$idx]"
                        val sVal = entry.startSec.coerceIn(0f, totalProjSec)
                        val eVal = entry.endSec.coerceIn(sVal + 0.1f, totalProjSec + 0.2f)
                        val sStr = String.format(Locale.US, "%.2f", sVal)
                        val eStr = String.format(Locale.US, "%.2f", eVal)
                        when {
                            entry.isLooped && (entry.textAnim == CapCutTextAnimation.FADE || entry.stickerAnim == CapCutStickerAnim.FADE) -> {
                                val fadeDur = min(0.32f, (eVal - sVal) * 0.35f)
                                val fdStr = String.format(Locale.US, "%.2f", fadeDur)
                                val foStStr = String.format(Locale.US, "%.2f", (eVal - fadeDur).coerceAtLeast(sVal))
                                append("[${entry.inputIndex}:v]format=rgba,fade=t=in:st=$sStr:d=$fdStr:alpha=1,fade=t=out:st=$foStStr:d=$fdStr:alpha=1[ovsrc$idx];")
                                append("${curV}[ovsrc$idx]overlay=0:0:enable='between(t,$sStr,$eStr)':shortest=1$nextPad;")
                            }
                            entry.textAnim == CapCutTextAnimation.SLIDE_UP -> {
                                append("${curV}[${entry.inputIndex}:v]overlay=0:'if(lt(t-$sStr,0.35),(1-(t-$sStr)/0.35)*90,0)':enable='between(t,$sStr,$eStr)'$nextPad;")
                            }
                            entry.textAnim == CapCutTextAnimation.SLIDE_DOWN -> {
                                append("${curV}[${entry.inputIndex}:v]overlay=0:'if(lt(t-$sStr,0.35),-(1-(t-$sStr)/0.35)*90,0)':enable='between(t,$sStr,$eStr)'$nextPad;")
                            }
                            entry.textAnim == CapCutTextAnimation.BOUNCE || entry.textAnim == CapCutTextAnimation.ZOOM_POP || entry.stickerAnim == CapCutStickerAnim.BOUNCE -> {
                                append("${curV}[${entry.inputIndex}:v]overlay=0:'-abs(sin((t-$sStr)*6))*22*exp(-(t-$sStr)*1.5)':enable='between(t,$sStr,$eStr)'$nextPad;")
                            }
                            entry.stickerAnim == CapCutStickerAnim.FLOAT -> {
                                append("${curV}[${entry.inputIndex}:v]overlay=0:'sin((t-$sStr)*3)*14':enable='between(t,$sStr,$eStr)'$nextPad;")
                            }
                            else -> {
                                append("${curV}[${entry.inputIndex}:v]overlay=0:0:enable='between(t,$sStr,$eStr)'$nextPad;")
                            }
                        }
                        curV = nextPad
                    }

                    if (cfg.exportAsGif) {
                        append("${curV}scale=min(480\\,iw):-2:flags=lanczos,split[gs0][gs1];[gs0]palettegen=max_colors=128[gpal];[gs1][gpal]paletteuse=dither=bayer[gifOut];")
                        finalVPad = "[gifOut]"
                    } else {
                        finalVPad = curV
                    }

                    // 8. Audio Mixing (Original + VoiceFX + Denoise + Bass + BGM + Timed SFX + Fades + LUFS)
                    if (!cfg.exportAsGif && (hasOrigAudio || hasBgMusic || sfxInputIndices.isNotEmpty())) {
                        val mixInputs = mutableListOf<String>()
                        if (hasOrigAudio) {
                            val origFx = mutableListOf<String>()
                            if (cfg.denoiseAudio) origFx.add("afftdn=nf=-22,highpass=f=80")
                            cfg.voiceFx.afExpr?.let { origFx.add(it) }
                            if (cfg.bassBoostDb > 0.5f) origFx.add("bass=g=${cfg.bassBoostDb.roundToInt()}:f=75:w=0.6")
                            if (origFx.isNotEmpty()) {
                                append("[stA]${origFx.joinToString(",")},aformat=sample_rates=44100:channel_layouts=stereo[origFxA];")
                                mixInputs.add("[origFxA]")
                            } else {
                                mixInputs.add("[stA]")
                            }
                        }
                        if (hasBgMusic) {
                            val mv = String.format(Locale.US, "%.2f", cfg.bgMusicVolume.coerceIn(0.05f, 2.5f))
                            append("[$bgMusicInputIdx:a]atrim=0:$totalDurStr,asetpts=PTS-STARTPTS,volume=$mv,aformat=sample_rates=44100:channel_layouts=stereo[bgmA];")
                            mixInputs.add("[bgmA]")
                        }
                        if (mixInputs.isEmpty() && sfxInputIndices.isNotEmpty()) {
                            append("anullsrc=r=44100:cl=stereo:d=$totalDurStr[silBase];")
                            mixInputs.add("[silBase]")
                        }

                        sfxInputIndices.forEachIndexed { k, (inIdx, sfx) ->
                            val delayMs = (sfx.startSec.coerceIn(0f, totalProjSec) * 1000f).roundToInt()
                            val volStr = String.format(Locale.US, "%.2f", sfx.volume.coerceIn(0.1f, 2.0f))
                            append("[$inIdx:a]asetpts=PTS-STARTPTS,aformat=sample_rates=44100:channel_layouts=stereo,volume=$volStr,adelay=$delayMs|$delayMs[sfx$k];")
                            mixInputs.add("[sfx$k]")
                        }

                        val audioMixBase = if (mixInputs.size == 1) {
                            mixInputs.first()
                        } else {
                            append("${mixInputs.joinToString("")}amix=inputs=${mixInputs.size}:duration=first:dropout_transition=0:normalize=0[mixA];")
                            "[mixA]"
                        }

                        val postAudio = mutableListOf<String>()
                        if (cfg.normalizeLufs) postAudio.add("loudnorm=I=-14:TP=-1.5:LRA=11")
                        if (cfg.fadeInSec > 0.08f && totalProjSec > cfg.fadeInSec + 0.15f) {
                            postAudio.add("afade=t=in:st=0:d=${String.format(Locale.US, "%.2f", cfg.fadeInSec)}")
                        }
                        if (cfg.fadeOutSec > 0.08f && totalProjSec > cfg.fadeOutSec + 0.15f) {
                            val foSt = (totalProjSec - cfg.fadeOutSec).coerceAtLeast(0.05f)
                            postAudio.add("afade=t=out:st=${String.format(Locale.US, "%.2f", foSt)}:d=${String.format(Locale.US, "%.2f", cfg.fadeOutSec)}")
                        }
                        if (postAudio.isNotEmpty()) {
                            append("${audioMixBase}${postAudio.joinToString(",")}[outA];")
                            finalAPad = "[outA]"
                        } else {
                            finalAPad = audioMixBase
                        }
                    }
                }.trimEnd(';')

                args.addAll(listOf("-filter_complex", fc, "-map", finalVPad))
                if (cfg.exportAsGif) {
                    args.addAll(listOf("-loop", "0", outFile.absolutePath))
                } else {
                    if (finalAPad != null) {
                        args.addAll(listOf("-map", finalAPad, "-c:a", "aac", "-b:a", "192k"))
                    } else {
                        args.add("-an")
                    }
                    val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                    ctrl.appendVideoEnc(args, vEnc, cfg.exportQuality, 0, ConverterVideoFormat.MP4)
                    args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))
                }

                val (ok, err) = ConverterFfmpegRuntime.executeWithProgress(
                    context = ctrl.appContext,
                    args = args,
                    expectedDurationMs = expectedMs,
                    onProcessCreated = { ctrl.registerActiveProcess(it) },
                    onSessionCreated = { ctrl.registerActiveFfmpegSession(it) },
                    onProgress = { f, spd, eta -> ctrl.reportToolProgress(0, 1, outName, f, spd, eta) }
                )

                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val mime = if (cfg.exportAsGif) "image/gif" else "video/mp4"
                    val fmtLbl = if (cfg.exportAsGif) "CAPCUT GIF" else "CAPCUT MP4"
                    val saved = ctrl.exportToolFile(outFile, outName, mime, isVideo = !cfg.exportAsGif, isImage = cfg.exportAsGif, formatLabel = fmtLbl)
                    Pair(saved != null, if (saved != null) "פרויקט CapCut נשמר: ${saved.savedLocation}" else "שגיאה בשמירת הפרויקט")
                } else {
                    Pair(false, err)
                }
            } finally {
                inFile.delete()
                if (bgMusicIsTempCopy) bgMusicFile?.delete()
                outFile.delete()
                tempPngs.forEach { it.delete() }
            }
        }
    }

    private fun resolveTargetDimensions(item: ConverterInputFile, cfg: CapCutProjectConfig): Pair<Int, Int> {
        val maxH = cfg.exportHeightPx.coerceIn(480, 2160)
        val (baseW, baseH) = if (cfg.canvasRatio != ConverterAspectRatio.ORIGINAL && cfg.canvasRatio.w > 0 && cfg.canvasRatio.h > 0) {
            val aspect = cfg.canvasRatio.w.toFloat() / cfg.canvasRatio.h.toFloat()
            if (aspect >= 1f) {
                val h = min(maxH, 2160)
                (h * aspect).roundToInt() to h
            } else {
                val w = min(maxH, 2160)
                w to (w / aspect).roundToInt()
            }
        } else {
            val iw = if (item.width > 0) item.width else 1280
            val ih = if (item.height > 0) item.height else 720
            val rotSwap = (cfg.rotateDeg % 180) != 0
            val rw = if (rotSwap) ih else iw
            val rh = if (rotSwap) iw else ih
            if (rh > maxH) {
                val sc = maxH.toFloat() / rh.toFloat()
                (rw * sc).roundToInt() to maxH
            } else rw to rh
        }
        val evenW = (baseW.coerceIn(320, 3840) / 2) * 2
        val evenH = (baseH.coerceIn(320, 3840) / 2) * 2
        return evenW to evenH
    }

    private fun renderTextLayerPng(dest: File, w: Int, h: Int, layer: CapCutTextOverlay): Boolean {
        val rawLines = layer.text.trim().lines().map { it.trim() }.filter { it.isNotBlank() }.take(4)
        if (rawLines.isEmpty()) return false
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val customTf = CapCutOnlineAssetRepo.getCachedTypeface(layer.fontFilePath)
            ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val baseSize = (min(w, h) * 0.068f * layer.sizeScale.coerceIn(0.6f, 2.0f)).coerceIn(24f, 130f)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = baseSize
            textAlign = Paint.Align.CENTER
            typeface = customTf
            color = when (layer.style) {
                CapCutTextStyle.YELLOW_SUB -> AndroidColor.rgb(255, 224, 52)
                CapCutTextStyle.HIGHLIGHTER -> AndroidColor.BLACK
                else -> layer.textColorArgb
            }
        }
        val longest = rawLines.maxOf { textPaint.measureText(it.take(48)) }
        if (longest > w * 0.86f) {
            textPaint.textSize = (textPaint.textSize * (w * 0.86f / longest)).coerceAtLeast(20f)
        }
        val fm = textPaint.fontMetrics
        val lineH = (fm.descent - fm.ascent) * 1.18f
        val totalBlockH = lineH * rawLines.size
        val maxLineW = rawLines.maxOf { textPaint.measureText(it.take(48)) }

        val cx = (w * (0.5f + layer.xOffsetFrac)).coerceIn(w * 0.1f, w * 0.9f)
        val cy = (h * (layer.position.yFrac + layer.yOffsetFrac)).coerceIn(h * 0.08f, h * 0.92f)

        c.save()
        if (abs(layer.rotationDeg) > 0.5f) c.rotate(layer.rotationDeg, cx, cy)

        val padX = textPaint.textSize * 0.58f
        val padY = textPaint.textSize * 0.28f
        val boxRect = RectF(cx - maxLineW / 2f - padX, cy - totalBlockH / 2f - padY, cx + maxLineW / 2f + padX, cy + totalBlockH / 2f + padY)

        when (layer.style) {
            CapCutTextStyle.DARK_PILL -> {
                c.drawRoundRect(boxRect, 24f, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.argb(205, 8, 12, 22) })
            }
            CapCutTextStyle.TYPEWRITER_BOX -> {
                c.drawRoundRect(boxRect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.argb(225, 0, 0, 0) })
                c.drawRoundRect(boxRect, 8f, 8f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = AndroidColor.rgb(0, 229, 255) })
            }
            CapCutTextStyle.HIGHLIGHTER -> {
                c.drawRoundRect(boxRect, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.rgb(255, 224, 52) })
            }
            CapCutTextStyle.GRADIENT_BADGE -> {
                val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(boxRect.left, boxRect.top, boxRect.right, boxRect.bottom, AndroidColor.rgb(0, 198, 255), AndroidColor.rgb(255, 46, 147), Shader.TileMode.CLAMP)
                }
                c.drawRoundRect(boxRect, 28f, 28f, gp)
            }
            else -> {}
        }

        val startY = cy - totalBlockH / 2f + lineH * 0.5f - (fm.ascent + fm.descent) * 0.5f
        rawLines.forEachIndexed { i, ln ->
            val safeLn = ln.take(48)
            val y = startY + i * lineH
            when (layer.style) {
                CapCutTextStyle.NEON_GLOW -> {
                    textPaint.setShadowLayer(18f, 0f, 0f, AndroidColor.rgb(0, 229, 255))
                    c.drawText(safeLn, cx, y, textPaint)
                    textPaint.setShadowLayer(6f, 0f, 0f, AndroidColor.rgb(255, 46, 147))
                    c.drawText(safeLn, cx, y, textPaint)
                }
                CapCutTextStyle.BOLD_MEME, CapCutTextStyle.YELLOW_SUB -> {
                    val strokeP = Paint(textPaint).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = textPaint.textSize * 0.14f
                        color = AndroidColor.BLACK
                    }
                    c.drawText(safeLn, cx, y, strokeP)
                    c.drawText(safeLn, cx, y, textPaint)
                }
                CapCutTextStyle.CLEAN_SHADOW -> {
                    textPaint.setShadowLayer(10f, 3f, 4f, AndroidColor.argb(230, 0, 0, 0))
                    c.drawText(safeLn, cx, y, textPaint)
                }
                else -> c.drawText(safeLn, cx, y, textPaint)
            }
        }
        c.restore()
        FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return true
    }

    private fun renderStickerLayerPng(context: Context, dest: File, w: Int, h: Int, st: CapCutStickerOverlay): Boolean {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val pad = min(w, h) * 0.055f
        val boxSz = (min(w, h) * 0.24f * st.sizeScale.coerceIn(0.45f, 2.2f)).coerceIn(72f, min(w, h) * 0.58f)
        val (baseLeft, baseTop) = when (st.corner) {
            WatermarkPosition.TOP_LEFT -> pad to pad
            WatermarkPosition.TOP_RIGHT -> (w - boxSz - pad) to pad
            WatermarkPosition.BOTTOM_LEFT -> pad to (h - boxSz - pad)
            WatermarkPosition.BOTTOM_RIGHT -> (w - boxSz - pad) to (h - boxSz - pad)
            WatermarkPosition.CENTER -> ((w - boxSz) * 0.5f) to ((h - boxSz) * 0.5f)
        }
        val left = (baseLeft + st.xOffsetFrac * w * 0.45f).coerceIn(0f, (w - boxSz * 0.35f).coerceAtLeast(0f))
        val top = (baseTop + st.yOffsetFrac * h * 0.45f).coerceIn(0f, (h - boxSz * 0.35f).coerceAtLeast(0f))
        val alphaInt = (st.opacity.coerceIn(0.15f, 1.0f) * 255f).roundToInt()

        val localBmp = st.localFilePath?.let { path -> runCatching { BitmapFactory.decodeFile(path) }.getOrNull() }
        val uriBmp = if (localBmp == null && st.imageUri != null) {
            runCatching { context.contentResolver.openInputStream(st.imageUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
        } else null

        val src = localBmp ?: uriBmp
        c.save()
        if (abs(st.rotationDeg) > 0.5f) c.rotate(st.rotationDeg, left + boxSz * 0.5f, top + boxSz * 0.5f)
        if (src != null) {
            val ratio = src.width.toFloat() / src.height.coerceAtLeast(1).toFloat()
            val dw = if (ratio >= 1f) boxSz else boxSz * ratio
            val dh = if (ratio >= 1f) boxSz / ratio else boxSz
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = alphaInt }
            c.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), paint)
            src.recycle()
        } else {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = boxSz * 0.54f
                textAlign = Paint.Align.CENTER
                color = AndroidColor.WHITE
                alpha = alphaInt
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(8f, 0f, 3f, AndroidColor.BLACK)
            }
            val fm = p.fontMetrics
            val baseY = (top + boxSz * 0.5f) - (fm.ascent + fm.descent) * 0.5f
            c.drawText(st.label.take(12), left + boxSz * 0.5f, baseY, p)
        }
        c.restore()
        FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return true
    }
}

// =========================================================================
// 2. MAIN CAPCUT STUDIO SCREEN (TextureView Preview + Synced Audio + Fixed Timeline)
// =========================================================================

@Media3OptIn(UnstableApi::class)
@Composable
fun CapCutStudioEditorTabContent(
    ui: ConverterUiState,
    controller: SonifyMediaConverterController,
    onPickMedia: () -> Unit,
    isEn: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activeItem = remember(ui.inputQueue) {
        ui.inputQueue.firstOrNull { it.isVideo } ?: ui.inputQueue.firstOrNull()
    }

    LaunchedEffect(activeItem?.uri) {
        controller.loadTimelinePreview(activeItem)
    }

    if (activeItem == null) {
        CapCutEmptyWelcome(onPickMedia = onPickMedia, isEn = isEn)
        return
    }

    val initDurSec = (activeItem.durationMs / 1000f).coerceAtLeast(1f)
    val st = remember(activeItem.uri) { CapCutStudioState(initDurSec) }

    // Primary Video Player + Synced BGM Player + Audition / SFX Player
    val exoPlayer = remember(activeItem.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(activeItem.uri))
            prepare()
            playWhenReady = false
        }
    }
    val bgMusicPlayer = remember(activeItem.uri) {
        ExoPlayer.Builder(context).build().apply { repeatMode = Player.REPEAT_MODE_ALL }
    }
    val audioAuditionPlayer = remember { ExoPlayer.Builder(context).build() }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { st.isPlaying = playing }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    st.videoAspectRatio = videoSize.width.toFloat() / videoSize.height.toFloat()
                }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                val dMs = exoPlayer.duration
                if (dMs > 300L) {
                    val dSec = dMs / 1000f
                    if (abs(dSec - st.sourceDurationSec) > 0.35f) {
                        st.sourceDurationSec = dSec
                        if (st.clips.size == 1 && st.clips[0].sourceStartSec == 0f) {
                            st.clips = listOf(st.clips[0].copy(sourceEndSec = dSec))
                        }
                    }
                }
                if (playbackState == Player.STATE_ENDED) st.isPlaying = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener); exoPlayer.release() }
    }

    DisposableEffect(bgMusicPlayer) {
        onDispose { bgMusicPlayer.release() }
    }

    DisposableEffect(audioAuditionPlayer) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) st.previewingAudioUrl = null
            }
        }
        audioAuditionPlayer.addListener(l)
        onDispose { audioAuditionPlayer.removeListener(l); audioAuditionPlayer.release() }
    }

    // Load BGM into synced background music player whenever bgMusicUri changes
    LaunchedEffect(st.bgMusicUri) {
        val u = st.bgMusicUri
        if (u != null) {
            runCatching {
                bgMusicPlayer.setMediaItem(MediaItem.fromUri(u))
                bgMusicPlayer.prepare()
            }
        } else {
            bgMusicPlayer.stop()
            bgMusicPlayer.clearMediaItems()
        }
    }

    // Keep BGM play/pause & volume synced with live preview!
    LaunchedEffect(st.isPlaying, st.bgMusicUri, st.bgMusicVol) {
        bgMusicPlayer.volume = st.bgMusicVol.coerceIn(0f, 1f)
        if (st.bgMusicUri != null && st.isPlaying) {
            runCatching {
                bgMusicPlayer.seekTo((st.playheadSec * 1000f).toLong())
                bgMusicPlayer.play()
            }
        } else {
            if (bgMusicPlayer.isPlaying) bgMusicPlayer.pause()
        }
    }

    val activeClip = st.clips.getOrNull(st.selectedClipIdx) ?: st.clips.first()
    LaunchedEffect(exoPlayer, st.muteOrigAudio, st.origAudioVol, activeClip.speed, activeClip.muted, activeClip.volume) {
        val effVol = if (st.muteOrigAudio || activeClip.muted) 0f else (st.origAudioVol * activeClip.volume).coerceIn(0f, 1f)
        exoPlayer.volume = effVol
        exoPlayer.playbackParameters = PlaybackParameters(activeClip.speed.coerceIn(0.5f, 2.0f))
    }

    // Real-time playback ticker + live SFX trigger!
    LaunchedEffect(exoPlayer, st.isPlaying, st.clips, st.sfxEvents) {
        var lastTickSec = st.playheadSec
        while (st.isPlaying) {
            val curSrc = exoPlayer.currentPosition.coerceAtLeast(0L) / 1000f
            var acc = 0f
            var mapped = st.playheadSec
            var foundIdx = -1
            for (i in st.clips.indices) {
                val c = st.clips[i]
                if (!c.isFreezeFrame && curSrc in (c.sourceStartSec - 0.08f)..(c.sourceEndSec + 0.08f)) {
                    foundIdx = i
                    mapped = acc + ((curSrc - c.sourceStartSec).coerceAtLeast(0f) / c.speed.coerceIn(0.25f, 4f))
                    break
                }
                acc += c.effectiveDurationSec
            }
            val nextPlay = mapped.coerceIn(0f, st.totalTimelineSec)
            // Trigger SFX clip in live preview when playhead crosses its start timestamp!
            if (nextPlay > lastTickSec) {
                st.sfxEvents.firstOrNull { it.startSec in lastTickSec..nextPlay }?.let { sfx ->
                    val f = File(sfx.localFilePath)
                    if (f.exists()) {
                        runCatching {
                            audioAuditionPlayer.volume = sfx.volume.coerceIn(0.1f, 1f)
                            audioAuditionPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(f)))
                            audioAuditionPlayer.prepare()
                            audioAuditionPlayer.play()
                        }
                    }
                }
            }
            lastTickSec = nextPlay
            st.playheadSec = nextPlay
            if (foundIdx >= 0) {
                val c = st.clips[foundIdx]
                if (curSrc >= c.sourceEndSec - 0.05f) {
                    if (foundIdx + 1 < st.clips.size) {
                        exoPlayer.seekTo((st.clips[foundIdx + 1].sourceStartSec * 1000f).toLong())
                    } else {
                        exoPlayer.pause()
                        exoPlayer.seekTo((st.clips.first().sourceStartSec * 1000f).toLong())
                        st.playheadSec = 0f
                    }
                }
            }
            delay(33L)
        }
    }

    fun mapTimelineToSource(tSec: Float): Pair<Int, Float> {
        var acc = 0f
        st.clips.forEachIndexed { idx, clip ->
            val d = clip.effectiveDurationSec
            if (tSec <= acc + d || idx == st.clips.lastIndex) {
                val localT = (tSec - acc).coerceIn(0f, d)
                val srcT = if (clip.isFreezeFrame) clip.sourceStartSec
                else (clip.sourceStartSec + localT * clip.speed).coerceIn(clip.sourceStartSec, clip.sourceEndSec)
                return idx to srcT
            }
            acc += d
        }
        return 0 to tSec.coerceIn(0f, st.sourceDurationSec)
    }

    fun scrubTimeline(targetTimelineSec: Float) {
        val clamped = targetTimelineSec.coerceIn(0f, st.totalTimelineSec)
        st.playheadSec = clamped
        val (ci, srcT) = mapTimelineToSource(clamped)
        st.selectedClipIdx = ci
        exoPlayer.seekTo((srcT * 1000f).toLong())
        if (st.bgMusicUri != null && st.isPlaying) {
            runCatching { bgMusicPlayer.seekTo((clamped * 1000f).toLong()) }
        }
    }

    fun togglePlay() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            if (st.playheadSec >= st.totalTimelineSec - 0.08f) scrubTimeline(0f)
            exoPlayer.play()
        }
    }

    fun toggleAuditionAudio(url: String) {
        if (st.previewingAudioUrl == url && audioAuditionPlayer.isPlaying) {
            audioAuditionPlayer.pause()
            st.previewingAudioUrl = null
        } else {
            runCatching {
                audioAuditionPlayer.volume = 1f
                audioAuditionPlayer.setMediaItem(MediaItem.fromUri(url))
                audioAuditionPlayer.prepare()
                audioAuditionPlayer.play()
                st.previewingAudioUrl = url
            }
        }
    }

    fun splitClipAtSec(tSec: Float): Boolean {
        val (ci, srcT) = mapTimelineToSource(tSec)
        val c = st.clips.getOrNull(ci) ?: return false
        if (c.isFreezeFrame || srcT <= c.sourceStartSec + 0.25f || srcT >= c.sourceEndSec - 0.25f) return false
        st.pushUndo()
        val firstHalf = c.copy(id = "${c.id}_a_${System.nanoTime()}", sourceEndSec = srcT)
        val secondHalf = c.copy(id = "${c.id}_b_${System.nanoTime()}", sourceStartSec = srcT)
        val mutable = st.clips.toMutableList()
        mutable[ci] = firstHalf
        mutable.add(ci + 1, secondHalf)
        st.clips = mutable
        st.selectedClipIdx = ci + 1
        return true
    }

    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            st.bgMusicUri = uri
            st.bgMusicName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Music Track"
        }
    }

    val stickerImgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            st.pushUndo()
            val newId = "stk_${System.currentTimeMillis()}"
            val startS = st.playheadSec.coerceIn(0f, (st.totalTimelineSec - 0.4f).coerceAtLeast(0f))
            st.stickerOverlays = st.stickerOverlays + CapCutStickerOverlay(
                id = newId, label = "PiP", imageUri = uri,
                startSec = startS, endSec = (startS + 4.5f).coerceAtMost(st.totalTimelineSec)
            )
            st.selectedStickerId = newId
        }
    }

    fun launchExportNow() {
        exoPlayer.pause()
        bgMusicPlayer.pause()
        audioAuditionPlayer.pause()
        st.previewingAudioUrl = null
        CapCutProjectRenderEngine.renderFullProject(controller, activeItem, st.toProjectConfig())
    }

    val preview = ui.timelinePreview?.takeIf { it.uriString == activeItem.uri.toString() }

    Column(modifier = Modifier.fillMaxSize().background(CcBg)) {
        CapCutTopBar(
            fileName = activeItem.displayName,
            canUndo = st.undoStack.isNotEmpty(),
            canRedo = st.redoStack.isNotEmpty(),
            exportHeightPx = st.exportHeightPx,
            exportFps = st.exportFps,
            isRunning = ui.isRunning && st.clips.isNotEmpty(),
            isEn = isEn,
            onPickMedia = onPickMedia,
            onUndo = { st.doUndo() },
            onRedo = { st.doRedo() },
            onOpenExportDialog = { st.showExportDialog = true },
            onOpenAudioExtract = { st.showVideoToAudioSheet = true },
            onQuickExport = { launchExportNow() }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CapCutPreviewStage(
                exoPlayer = exoPlayer,
                st = st,
                onTogglePlay = { togglePlay() }
            )

            // Transport + Zoom + Marker + Split Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(CcSurface)
                    .border(1.dp, CcBorder, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    CcMiniPill("-1f") { exoPlayer.pause(); scrubTimeline(st.playheadSec - 0.04f) }
                    Surface(
                        onClick = { togglePlay() },
                        shape = CircleShape,
                        color = if (st.isPlaying) CcPink else CcCyan,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(if (st.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = if (st.isPlaying) Color.White else Color.Black, modifier = Modifier.size(20.dp))
                        }
                    }
                    CcMiniPill("+1f") { exoPlayer.pause(); scrubTimeline(st.playheadSec + 0.04f) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    CcMiniPill("${st.timelineZoom.toInt()}x") {
                        st.timelineZoom = when { st.timelineZoom < 1.5f -> 2f; st.timelineZoom < 3f -> 4f; else -> 1f }
                    }
                    Surface(
                        onClick = {
                            st.pushUndo()
                            st.markers = (st.markers + st.playheadSec).distinctBy { (it * 10).roundToInt() }.sorted()
                            controller.showToolBanner(if (isEn) "Marker added @ ${formatCapCutTime(st.playheadSec)}" else "סימנייה נוספה ב-${formatCapCutTime(st.playheadSec)}")
                        },
                        shape = RoundedCornerShape(7.dp),
                        color = CcCard,
                        border = BorderStroke(1.dp, CcAmber.copy(alpha = 0.6f))
                    ) {
                        Icon(Icons.Rounded.BookmarkAdd, null, tint = CcAmber, modifier = Modifier.padding(5.dp).size(15.dp))
                    }
                    Surface(
                        onClick = {
                            if (!splitClipAtSec(st.playheadSec)) {
                                controller.showToolBanner(if (isEn) "Move playhead inside the clip to split" else "הזז את הסמן לתוך הקטע כדי לפצל")
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = CcAmber
                    ) {
                        Row(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(Icons.Rounded.ContentCut, null, tint = Color.Black, modifier = Modifier.size(13.dp))
                            Text(if (isEn) "Split" else "פצל", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    CcMiniPill(if (isEn) "Snap" else "צלם") {
                        exoPlayer.pause()
                        controller.extractVideoSnapshot(mapTimelineToSource(st.playheadSec).second, asPng = true)
                    }
                }
            }

            // Fixed Multi-Track Timeline (Dedicated Scrub Ruler + Crisp Canvas Playhead + Markers + 5 Tracks)
            CapCutMultiTrackTimeline(
                st = st,
                thumbnails = preview?.videoThumbnails.orEmpty(),
                isLoadingThumbs = preview?.isLoading == true,
                isEn = isEn,
                onScrub = { scrubTimeline(it) },
                onSelectClip = { idx -> st.selectedClipIdx = idx; st.activeDockTool = CapCutDockTool.EDIT },
                onSelectText = { id -> st.selectedTextId = id; st.activeDockTool = CapCutDockTool.TEXT },
                onSelectSticker = { id -> st.selectedStickerId = id; st.activeDockTool = CapCutDockTool.OVERLAY },
                onTapAddMusic = { st.activeDockTool = CapCutDockTool.AUDIO },
                onTapSfx = { st.activeDockTool = CapCutDockTool.SFX },
                onTapTransition = { st.activeDockTool = CapCutDockTool.TRANSITIONS }
            )

            // Active Workbench Panel
            CapCutWorkbenchHost(
                st = st,
                controller = controller,
                isEn = isEn,
                onSplit = {
                    if (!splitClipAtSec(st.playheadSec)) {
                        controller.showToolBanner(if (isEn) "Move playhead inside the clip to split" else "הזז את הסמן לתוך הקטע כדי לפצל")
                    }
                },
                onFreezeFrame = { dur ->
                    val (ci, srcT) = mapTimelineToSource(st.playheadSec)
                    st.pushUndo()
                    val m = st.clips.toMutableList()
                    m.add((ci + 1).coerceAtMost(m.size), CapCutClipSegment("frz_${System.nanoTime()}", srcT, srcT + 0.1f, isFreezeFrame = true, freezeDurationSec = dur))
                    st.clips = m; st.selectedClipIdx = (ci + 1).coerceAtMost(m.lastIndex)
                    controller.showToolBanner(if (isEn) "Freeze frame (${dur}s) inserted ✓" else "נוספה הקפאת פריים (${dur}s) ✓")
                },
                onTrimLeftAtPlayhead = {
                    val (ci, srcT) = mapTimelineToSource(st.playheadSec)
                    val c = st.clips.getOrNull(ci) ?: return@CapCutWorkbenchHost
                    if (!c.isFreezeFrame && srcT > c.sourceStartSec + 0.15f && srcT < c.sourceEndSec - 0.25f) {
                        st.pushUndo()
                        st.clips = st.clips.mapIndexed { i, seg -> if (i == ci) seg.copy(sourceStartSec = srcT) else seg }
                        scrubTimeline(st.playheadSec.coerceIn(0f, st.totalTimelineSec))
                    }
                },
                onTrimRightAtPlayhead = {
                    val (ci, srcT) = mapTimelineToSource(st.playheadSec)
                    val c = st.clips.getOrNull(ci) ?: return@CapCutWorkbenchHost
                    if (!c.isFreezeFrame && srcT > c.sourceStartSec + 0.25f && srcT < c.sourceEndSec - 0.15f) {
                        st.pushUndo()
                        st.clips = st.clips.mapIndexed { i, seg -> if (i == ci) seg.copy(sourceEndSec = srcT) else seg }
                        scrubTimeline(st.playheadSec.coerceIn(0f, st.totalTimelineSec))
                    }
                },
                onPickLocalMusic = { musicPicker.launch(arrayOf("audio/*")) },
                onPickGalleryPip = { stickerImgPicker.launch(arrayOf("image/*")) },
                onTogglePreviewAudio = { toggleAuditionAudio(it) },
                onJumpToSec = { scrubTimeline(it) },
                onAutoSplitMarkers = {
                    val sorted = st.markers.sortedDescending()
                    var count = 0
                    sorted.forEach { sec -> if (splitClipAtSec(sec)) count++ }
                    controller.showToolBanner(if (isEn) "Split at $count marker(s) ✓" else "פוצל ב-$count סימניות ✓")
                },
                onDownloadOnlineMusic = { track ->
                    scope.launch {
                        controller.showToolBanner(if (isEn) "Downloading ${track.title}..." else "מוריד שיר רקע...")
                        val f = CapCutOnlineAssetRepo.downloadAssetToCache(context, track.streamUrl, "music", "mp3")
                        if (f != null) {
                            st.bgMusicUri = Uri.fromFile(f)
                            st.bgMusicName = track.title
                            controller.showToolBanner(if (isEn) "Music added ✓" else "מוזיקת הרקע נוספה ✓")
                        } else {
                            controller.showToolBanner(if (isEn) "Download failed — try another track" else "ההורדה נכשלה — נסה טראק אחר")
                        }
                    }
                },
                onDownloadOnlineSfx = { title, url ->
                    scope.launch {
                        controller.showToolBanner(if (isEn) "Loading SFX..." else "מוריד אפקט קול...")
                        val f = CapCutOnlineAssetRepo.downloadAssetToCache(context, url, "sfx", "mp3")
                        if (f != null) {
                            st.pushUndo()
                            st.sfxEvents = st.sfxEvents + CapCutSfxEvent("sfx_${System.currentTimeMillis()}", title, f.absolutePath, st.playheadSec.coerceIn(0f, st.totalTimelineSec))
                            controller.showToolBanner(if (isEn) "SFX stamped @ ${formatCapCutTime(st.playheadSec)}" else "אפקט הקול נוסף ב-${formatCapCutTime(st.playheadSec)}")
                        } else {
                            controller.showToolBanner(if (isEn) "SFX download failed" else "הורדת האפקט נכשלה")
                        }
                    }
                },
                onDownloadFont = { fam, targetId ->
                    scope.launch {
                        controller.showToolBanner(if (isEn) "Downloading $fam..." else "מוריד פונט $fam...")
                        val res = CapCutOnlineAssetRepo.fetchAndCacheGoogleFont(context, fam)
                        if (res != null) {
                            st.textOverlays = st.textOverlays.map { if (it.id == targetId) it.copy(fontFamilyName = fam, fontFilePath = res.first.absolutePath) else it }
                            controller.showToolBanner(if (isEn) "Font $fam applied ✓" else "הפונט $fam הוחל בהצלחה ✓")
                        } else {
                            controller.showToolBanner(if (isEn) "Font download failed" else "לא ניתן להוריד את הפונט כרגע")
                        }
                    }
                },
                onDownloadOnlineSticker = { stk ->
                    scope.launch {
                        controller.showToolBanner(if (isEn) "Loading sticker..." else "מוריד מדבקה...")
                        val f = CapCutOnlineAssetRepo.downloadAssetToCache(context, stk.downloadUrl, "stickers", "png", stk.fallbackUrl)
                        if (f != null) {
                            st.pushUndo()
                            val nid = "stk_${System.currentTimeMillis()}"
                            val startS = st.playheadSec.coerceIn(0f, (st.totalTimelineSec - 0.4f).coerceAtLeast(0f))
                            st.stickerOverlays = st.stickerOverlays + CapCutStickerOverlay(
                                id = nid, label = stk.title.take(12), startSec = startS,
                                endSec = (startS + 4f).coerceAtMost(st.totalTimelineSec),
                                localFilePath = f.absolutePath, sourceUrl = stk.previewUrl
                            )
                            st.selectedStickerId = nid
                        } else {
                            controller.showToolBanner(if (isEn) "Sticker download failed" else "הורדת המדבקה נכשלה")
                        }
                    }
                },
                onDownloadOnlineBg = { bg ->
                    scope.launch {
                        controller.showToolBanner(if (isEn) "Downloading HD background..." else "מוריד רקע HD...")
                        val f = CapCutOnlineAssetRepo.downloadAssetToCache(context, bg.fullUrl, "bg", "jpg", bg.thumbUrl)
                        if (f != null) {
                            st.canvasBgImagePath = f.absolutePath
                            st.canvasBgThumbUrl = bg.thumbUrl
                            st.blurBgFill = false
                            if (st.canvasRatio == ConverterAspectRatio.ORIGINAL) st.canvasRatio = ConverterAspectRatio.RATIO_9_16
                            controller.showToolBanner(if (isEn) "Background applied ✓" else "רקע ה-HD הוחל ✓")
                        } else {
                            controller.showToolBanner(if (isEn) "Background download failed" else "הורדת הרקע נכשלה")
                        }
                    }
                }
            )
        }

        CapCutBottomDock(activeTool = st.activeDockTool, isEn = isEn) { st.activeDockTool = it }
    }

    if (st.showExportDialog) {
        CapCutExportSettingsDialog(
            exportHeightPx = st.exportHeightPx,
            exportFps = st.exportFps,
            exportQuality = st.exportQuality,
            exportAsGif = st.exportAsGif,
            totalDurationSec = st.totalTimelineSec,
            isEn = isEn,
            onSelectHeight = { st.exportHeightPx = it },
            onSelectFps = { st.exportFps = it },
            onSelectQuality = { st.exportQuality = it },
            onSelectAsGif = { st.exportAsGif = it },
            onDismiss = { st.showExportDialog = false },
            onConfirmExport = { launchExportNow() }
        )
    }

    if (st.showVideoToAudioSheet) {
        CapCutExtractAudioDialog(
            activeItem = activeItem,
            controller = controller,
            isEn = isEn,
            onDismiss = { st.showVideoToAudioSheet = false }
        )
    }
}

// =========================================================================
// 3. WORKBENCH ROUTER, TEXTUREVIEW PREVIEW STAGE & FIXED MULTI-TRACK TIMELINE
// =========================================================================

@Composable
private fun CapCutWorkbenchHost(
    st: CapCutStudioState,
    controller: SonifyMediaConverterController,
    isEn: Boolean,
    onSplit: () -> Unit,
    onFreezeFrame: (Float) -> Unit,
    onTrimLeftAtPlayhead: () -> Unit,
    onTrimRightAtPlayhead: () -> Unit,
    onPickLocalMusic: () -> Unit,
    onPickGalleryPip: () -> Unit,
    onTogglePreviewAudio: (String) -> Unit,
    onJumpToSec: (Float) -> Unit,
    onAutoSplitMarkers: () -> Unit,
    onDownloadOnlineMusic: (CapCutOnlineAudio) -> Unit,
    onDownloadOnlineSfx: (String, String) -> Unit,
    onDownloadFont: (String, String) -> Unit,
    onDownloadOnlineSticker: (CapCutOnlineSticker) -> Unit,
    onDownloadOnlineBg: (CapCutOnlineBackground) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .background(CcCard)
            .border(1.dp, CcBorder, RoundedCornerShape(13.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (st.activeDockTool) {
            CapCutDockTool.EDIT -> CapCutEditPanel(
                clips = st.clips, selectedClipIdx = st.selectedClipIdx,
                sourceDurationSec = st.sourceDurationSec,
                rotateDeg = st.rotateDeg, flipH = st.flipH, flipV = st.flipV, isEn = isEn,
                onPushUndo = { st.pushUndo() },
                onUpdateClips = { c, idx -> st.clips = c; st.selectedClipIdx = idx },
                onSplit = onSplit, onFreezeFrame = onFreezeFrame,
                onTrimLeftAtPlayhead = onTrimLeftAtPlayhead, onTrimRightAtPlayhead = onTrimRightAtPlayhead,
                onRotate = { st.pushUndo(); st.rotateDeg = (st.rotateDeg + 90) % 360 },
                onToggleFlipH = { st.pushUndo(); st.flipH = !st.flipH },
                onToggleFlipV = { st.pushUndo(); st.flipV = !st.flipV },
                onOpenExtractAudio = { st.showVideoToAudioSheet = true }
            )

            CapCutDockTool.AUDIO -> CapCutOnlineAudioPanel(
                mode = CapCutAudioLibMode.MUSIC, bgMusicName = st.bgMusicName, bgMusicAdded = st.bgMusicUri != null,
                origAudioVol = st.origAudioVol, bgMusicVol = st.bgMusicVol, muteOrigAudio = st.muteOrigAudio,
                voiceFx = st.voiceFx, bassBoostDb = st.bassBoostDb, denoiseAudio = st.denoiseAudio,
                normalizeLufs = st.normalizeLufs, fadeInSec = st.fadeInSec, fadeOutSec = st.fadeOutSec,
                previewingUrl = st.previewingAudioUrl, isEn = isEn,
                onPickLocalMusic = onPickLocalMusic, onClearMusic = { st.bgMusicUri = null; st.bgMusicName = "" },
                onOrigVolChange = { st.origAudioVol = it }, onBgVolChange = { st.bgMusicVol = it },
                onToggleMuteOrig = { st.muteOrigAudio = !st.muteOrigAudio },
                onSelectVoiceFx = { st.voiceFx = it }, onBassBoostChange = { st.bassBoostDb = it },
                onToggleDenoise = { st.denoiseAudio = !st.denoiseAudio }, onToggleLufs = { st.normalizeLufs = !st.normalizeLufs },
                onFadeInChange = { st.fadeInSec = it }, onFadeOutChange = { st.fadeOutSec = it },
                onTogglePreview = onTogglePreviewAudio, onApplyOnlineMusic = onDownloadOnlineMusic,
                onAddSfxAtPlayhead = { _, _ -> }, sfxEvents = st.sfxEvents,
                onJumpToSec = onJumpToSec,
                onUpdateSfxVol = { id, v -> st.sfxEvents = st.sfxEvents.map { if (it.id == id) it.copy(volume = v) else it } },
                onRemoveSfx = { id -> st.pushUndo(); st.sfxEvents = st.sfxEvents.filterNot { it.id == id } },
                onOpenExtractAudio = { st.showVideoToAudioSheet = true }
            )

            CapCutDockTool.SFX -> CapCutOnlineAudioPanel(
                mode = CapCutAudioLibMode.SFX, bgMusicName = st.bgMusicName, bgMusicAdded = st.bgMusicUri != null,
                origAudioVol = st.origAudioVol, bgMusicVol = st.bgMusicVol, muteOrigAudio = st.muteOrigAudio,
                voiceFx = st.voiceFx, bassBoostDb = st.bassBoostDb, denoiseAudio = st.denoiseAudio,
                normalizeLufs = st.normalizeLufs, fadeInSec = st.fadeInSec, fadeOutSec = st.fadeOutSec,
                previewingUrl = st.previewingAudioUrl, isEn = isEn,
                onPickLocalMusic = onPickLocalMusic, onClearMusic = { st.bgMusicUri = null; st.bgMusicName = "" },
                onOrigVolChange = { st.origAudioVol = it }, onBgVolChange = { st.bgMusicVol = it },
                onToggleMuteOrig = { st.muteOrigAudio = !st.muteOrigAudio },
                onSelectVoiceFx = { st.voiceFx = it }, onBassBoostChange = { st.bassBoostDb = it },
                onToggleDenoise = { st.denoiseAudio = !st.denoiseAudio }, onToggleLufs = { st.normalizeLufs = !st.normalizeLufs },
                onFadeInChange = { st.fadeInSec = it }, onFadeOutChange = { st.fadeOutSec = it },
                onTogglePreview = onTogglePreviewAudio, onApplyOnlineMusic = {},
                onAddSfxAtPlayhead = onDownloadOnlineSfx, sfxEvents = st.sfxEvents,
                onJumpToSec = onJumpToSec,
                onUpdateSfxVol = { id, v -> st.sfxEvents = st.sfxEvents.map { if (it.id == id) it.copy(volume = v) else it } },
                onRemoveSfx = { id -> st.pushUndo(); st.sfxEvents = st.sfxEvents.filterNot { it.id == id } },
                onOpenExtractAudio = { st.showVideoToAudioSheet = true }
            )

            CapCutDockTool.TEXT -> CapCutTextPanel(
                textOverlays = st.textOverlays, selectedTextId = st.selectedTextId,
                playheadSec = st.playheadSec, totalTimelineSec = st.totalTimelineSec, isEn = isEn,
                onPushUndo = { st.pushUndo() },
                onUpdateTexts = { list, sel -> st.textOverlays = list; st.selectedTextId = sel },
                onDownloadFont = onDownloadFont
            )

            CapCutDockTool.OVERLAY -> CapCutOnlineStickersPanel(
                stickerOverlays = st.stickerOverlays, selectedStickerId = st.selectedStickerId,
                playheadSec = st.playheadSec, totalTimelineSec = st.totalTimelineSec, isEn = isEn,
                onPickGalleryPip = onPickGalleryPip, onPushUndo = { st.pushUndo() },
                onUpdateStickers = { list, sel -> st.stickerOverlays = list; st.selectedStickerId = sel },
                onSelectOnlineSticker = onDownloadOnlineSticker
            )

            CapCutDockTool.VFX -> CapCutVfxPanel(
                selectedVfx = st.videoVfx, isEn = isEn,
                onSelectVfx = { st.pushUndo(); st.videoVfx = it }
            )

            CapCutDockTool.FILTERS -> CapCutFiltersPanel(
                colorFilter = st.colorFilter, isEn = isEn,
                onSelectFilter = { st.pushUndo(); st.colorFilter = it },
                onApplyLookPreset = { f, a -> st.pushUndo(); st.colorFilter = f; st.adjust = a }
            )

            CapCutDockTool.ADJUST -> CapCutAdjustPanel(
                adjust = st.adjust, compareOriginal = st.compareOriginal, isEn = isEn,
                onUpdateAdjust = { st.adjust = it },
                onToggleCompare = { st.compareOriginal = !st.compareOriginal }
            )

            CapCutDockTool.CHROMA -> CapCutChromaPrivacyPanel(
                chromaEnabled = st.chromaEnabled, chromaHex = st.chromaHex,
                chromaSim = st.chromaSim, chromaBlend = st.chromaBlend,
                privacyBlurZone = st.privacyZone, privacyMosaic = st.privacyMosaic, isEn = isEn,
                onToggleChroma = { st.chromaEnabled = !st.chromaEnabled },
                onSelectChromaColor = { st.chromaHex = it },
                onChromaSimChange = { st.chromaSim = it },
                onChromaBlendChange = { st.chromaBlend = it },
                onSelectPrivacyZone = { st.privacyZone = it },
                onTogglePrivacyMosaic = { st.privacyMosaic = !st.privacyMosaic }
            )

            CapCutDockTool.CANVAS -> CapCutCanvasBackgroundPanel(
                canvasRatio = st.canvasRatio, blurBgFill = st.blurBgFill, cropFillCanvas = st.cropFillCanvas,
                selectedBgThumbUrl = st.canvasBgThumbUrl, selectedColorArgb = st.canvasBgColorArgb,
                exportFps = st.exportFps, isEn = isEn,
                onSelectRatio = { st.pushUndo(); st.canvasRatio = it },
                onSetBlurFill = { st.blurBgFill = it; if (it) { st.canvasBgImagePath = null; st.canvasBgThumbUrl = null } },
                onToggleCropFill = { st.cropFillCanvas = !st.cropFillCanvas },
                onSetSolidColor = { col -> st.canvasBgColorArgb = col; st.blurBgFill = false; st.canvasBgImagePath = null; st.canvasBgThumbUrl = null },
                onSelectFps = { st.exportFps = it },
                onSelectOnlineBg = onDownloadOnlineBg
            )

            CapCutDockTool.TRANSITIONS -> {
                Text(
                    text = if (st.clips.size >= 2) (if (isEn) "14 Clip Transitions (${st.clips.size - 1} cuts)" else "14 מעברים בין קטעים (${st.clips.size - 1} חיבורים)")
                    else (if (isEn) "Split into 2+ clips first to apply transitions" else "פצל ל-2 קטעים או יותר כדי להפעיל מעברים"),
                    color = CcAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold
                )
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    CapCutTransitionStyle.entries.forEach { tr ->
                        CcChip(if (isEn) tr.labelEn else tr.labelHe, st.transition == tr, CcAmber) { st.pushUndo(); st.transition = tr }
                    }
                }
                if (st.transition != CapCutTransitionStyle.NONE) {
                    Text("${if (isEn) "Duration" else "משך מעבר"}: ${String.format(Locale.US, "%.1fs", st.transitionSec)}", color = Color.White, fontSize = 10.sp)
                    Slider(value = st.transitionSec, onValueChange = { st.transitionSec = (it * 10).roundToInt() / 10f }, valueRange = 0.2f..1.5f, modifier = Modifier.height(22.dp))
                }
            }

            CapCutDockTool.TEMPLATES -> CapCutTemplatesAndMarkersPanel(
                markers = st.markers, playheadSec = st.playheadSec, totalDurationSec = st.totalTimelineSec,
                clipCount = st.clips.size, layerCount = st.textOverlays.size + st.stickerOverlays.size + st.sfxEvents.size,
                isEn = isEn,
                onAddMarker = { st.pushUndo(); st.markers = (st.markers + st.playheadSec).distinctBy { (it * 10).roundToInt() }.sorted() },
                onJumpMarker = onJumpToSec,
                onAutoSplitAtMarkers = onAutoSplitMarkers,
                onClearMarkers = { st.pushUndo(); st.markers = emptyList() },
                onApplyTemplate = { id ->
                    st.pushUndo()
                    when (id) {
                        "REELS_VIRAL" -> {
                            st.canvasRatio = ConverterAspectRatio.RATIO_9_16; st.blurBgFill = true
                            st.colorFilter = ConverterVideoColorFx.VIVID; st.normalizeLufs = true
                            val tid = "tpl_${System.currentTimeMillis()}"
                            st.textOverlays = st.textOverlays + CapCutTextOverlay(tid, if (isEn) "WATCH THIS!" else "חייבים לראות!", 0f, min(3.5f, st.totalTimelineSec), CapCutOverlayPosition.TOP, CapCutTextStyle.NEON_GLOW)
                            st.selectedTextId = tid
                        }
                        "CINEMA_21_9" -> {
                            st.videoVfx = CapCutVideoVfx.CINEMA_21_9; st.colorFilter = ConverterVideoColorFx.WARM
                            st.adjust = CapCutColorAdjust(contrast = 1.12f, vignette = true); st.exportFps = 24
                        }
                        "GAMING_60" -> {
                            st.exportFps = 60; st.videoVfx = CapCutVideoVfx.GLITCH_RGB; st.bassBoostDb = 8f
                            st.colorFilter = ConverterVideoColorFx.COOL_CYBER
                        }
                        "AESTHETIC_SLOW" -> {
                            st.clips = st.clips.map { it.copy(speed = 0.75f) }
                            st.videoVfx = CapCutVideoVfx.DREAM_GLOW; st.fadeInSec = 1f; st.fadeOutSec = 1.5f
                        }
                        "PODCAST_CLEAN" -> {
                            st.denoiseAudio = true; st.normalizeLufs = true
                            val tid = "pod_${System.currentTimeMillis()}"
                            st.textOverlays = st.textOverlays + CapCutTextOverlay(tid, if (isEn) "Episode Highlight" else "קטע מתוך הפרק", 0f, min(4f, st.totalTimelineSec), CapCutOverlayPosition.BOTTOM, CapCutTextStyle.TYPEWRITER_BOX)
                            st.selectedTextId = tid
                        }
                    }
                    controller.showToolBanner(if (isEn) "Template applied ✓" else "התבנית הוחלה בהצלחה ✓")
                }
            )
        }
    }
}

@Composable
private fun CapCutEmptyWelcome(onPickMedia: () -> Unit, isEn: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF0E1B30), Color(0xFF1A102E))))
                .border(1.5.dp, Brush.horizontalGradient(listOf(CcCyan, CcPink, CcViolet)), RoundedCornerShape(22.dp))
                .clickable(onClick = onPickMedia)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(66.dp).clip(CircleShape)
                        .background(Brush.linearGradient(listOf(CcCyan.copy(alpha = 0.25f), CcPink.copy(alpha = 0.25f))))
                        .border(1.5.dp, CcCyan, CircleShape),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Movie, null, tint = Color.White, modifier = Modifier.size(34.dp)) }
                Text(
                    text = if (isEn) "Sonify CapCut Pro Studio v3" else "עורך CapCut Pro מתקדם — גרסת האולפן",
                    color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center
                )
                Text(
                    text = if (isEn) "12 Pro Stations • 9 Live Sticker Sources • 18 Google Fonts • 12 VFX • Chroma Key • Freeze Frame • Synced BGM & SFX Preview"
                    else "12 תחנות עריכה • 9 מקורות מדבקות מהרשת • 18 פונטים בעברית • 12 אפקטי VFX • מסך ירוק • הקפאת פריים • ניגון מסונכרן",
                    color = Color(0xFFB4C4D8), fontSize = 11.sp, textAlign = TextAlign.Center
                )
                Button(
                    onClick = onPickMedia,
                    colors = ButtonDefaults.buttonColors(containerColor = CcCyan, contentColor = Color.Black),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp)
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isEn) "New Project — Pick Video" else "פרויקט חדש — בחר סרטון", fontWeight = FontWeight.Black, fontSize = 13.5.sp)
                }
            }
        }
    }
}

@Composable
private fun CapCutTopBar(
    fileName: String,
    canUndo: Boolean,
    canRedo: Boolean,
    exportHeightPx: Int,
    exportFps: Int,
    isRunning: Boolean,
    isEn: Boolean,
    onPickMedia: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onOpenExportDialog: () -> Unit,
    onOpenAudioExtract: () -> Unit,
    onQuickExport: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().background(CcSurface).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Surface(onClick = onPickMedia, shape = RoundedCornerShape(8.dp), color = CcCard, border = BorderStroke(1.dp, CcBorder)) {
            Row(modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Rounded.VideoLibrary, null, tint = CcCyan, modifier = Modifier.size(14.dp))
                Text(fileName.take(11), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(26.dp)) {
            Icon(Icons.Rounded.Undo, null, tint = if (canUndo) Color.White else CcBorder, modifier = Modifier.size(16.dp))
        }
        IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(26.dp)) {
            Icon(Icons.Rounded.Redo, null, tint = if (canRedo) Color.White else CcBorder, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.weight(1f))
        Surface(onClick = onOpenExportDialog, shape = RoundedCornerShape(8.dp), color = CcCard, border = BorderStroke(1.dp, CcBorder)) {
            Row(modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Rounded.Settings, null, tint = CcCyan, modifier = Modifier.size(12.dp))
                Text("${exportHeightPx}p•$exportFps", color = Color(0xFFCBD5E1), fontSize = 9.5.sp, fontWeight = FontWeight.Black)
            }
        }
        Surface(onClick = onOpenAudioExtract, shape = RoundedCornerShape(8.dp), color = CcEmerald.copy(alpha = 0.22f), border = BorderStroke(1.dp, CcEmerald)) {
            Text(if (isEn) "→MP3" else "←אודיו", color = CcEmerald, fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp))
        }
        Button(
            onClick = onQuickExport,
            enabled = !isRunning,
            colors = ButtonDefaults.buttonColors(containerColor = CcCyan, contentColor = Color.Black),
            shape = RoundedCornerShape(9.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
            modifier = Modifier.height(30.dp)
        ) {
            Text(if (isEn) "Export" else "ייצא", fontSize = 11.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun CapCutPreviewStage(
    exoPlayer: ExoPlayer,
    st: CapCutStudioState,
    onTogglePlay: () -> Unit
) {
    val stageAspect = when (st.canvasRatio) {
        ConverterAspectRatio.RATIO_9_16 -> 9f / 16f
        ConverterAspectRatio.RATIO_16_9 -> 16f / 9f
        ConverterAspectRatio.RATIO_1_1 -> 1f
        ConverterAspectRatio.RATIO_4_5 -> 4f / 5f
        ConverterAspectRatio.RATIO_4_3 -> 4f / 3f
        ConverterAspectRatio.RATIO_21_9 -> 21f / 9f
        ConverterAspectRatio.ORIGINAL -> st.videoAspectRatio.coerceIn(0.45f, 2.35f)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(216.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .border(1.dp, CcBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onTogglePlay),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxHeight()
                .aspectRatio(stageAspect, matchHeightConstraintsFirst = stageAspect < 1.35f)
                .clip(RoundedCornerShape(8.dp))
                .background(if (st.blurBgFill && st.canvasRatio != ConverterAspectRatio.ORIGINAL) Color(0xFF101929) else Color(st.canvasBgColorArgb))
        ) {
            val boxW = maxWidth
            val boxH = maxHeight

            if (st.canvasBgThumbUrl != null && (st.canvasRatio != ConverterAspectRatio.ORIGINAL || st.chromaEnabled)) {
                CapCutOnlineImage(
                    primaryUrl = st.canvasBgThumbUrl!!,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // TextureView prevents SurfaceView white flashes & supports real Compose rotation/flip/clipping!
            AndroidView(
                factory = { ctx ->
                    TextureView(ctx).apply {
                        exoPlayer.setVideoTextureView(this)
                    }
                },
                update = { tv -> exoPlayer.setVideoTextureView(tv) },
                onRelease = { tv -> exoPlayer.clearVideoTextureView(tv) },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        rotationZ = st.rotateDeg.toFloat()
                        scaleX = if (st.flipH) -1f else 1f
                        scaleY = if (st.flipV) -1f else 1f
                    }
            )

            // Live WYSIWYG Color Grading / Filter / Vignette / Cinema 21:9 Visual Preview (skipped when comparing original)
            if (!st.compareOriginal) {
                val tintOverlay: Color? = when {
                    st.adjust.warmth > 0.05f -> Color(0xFFFF9800).copy(alpha = (st.adjust.warmth * 0.35f).coerceIn(0f, 0.22f))
                    st.adjust.warmth < -0.05f -> Color(0xFF00B0FF).copy(alpha = (-st.adjust.warmth * 0.35f).coerceIn(0f, 0.22f))
                    st.colorFilter == ConverterVideoColorFx.WARM -> Color(0x28FF8C00)
                    st.colorFilter == ConverterVideoColorFx.COOL_CYBER -> Color(0x2800D5FF)
                    st.colorFilter == ConverterVideoColorFx.TEAL_ORANGE -> Color(0x20FF6D00)
                    else -> null
                }
                if (tintOverlay != null) Box(Modifier.fillMaxSize().background(tintOverlay))

                if (abs(st.adjust.brightness) > 0.03f) {
                    val bCol = if (st.adjust.brightness > 0f) Color.White.copy(alpha = (st.adjust.brightness * 0.65f).coerceIn(0f, 0.35f))
                    else Color.Black.copy(alpha = (-st.adjust.brightness * 0.85f).coerceIn(0f, 0.55f))
                    Box(Modifier.fillMaxSize().background(bCol))
                }

                if (st.adjust.vignette) {
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.radialGradient(listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.65f)))
                        )
                    )
                }

                if (st.videoVfx == CapCutVideoVfx.CINEMA_21_9) {
                    Box(Modifier.fillMaxWidth().height(boxH * 0.12f).align(Alignment.TopCenter).background(Color.Black))
                    Box(Modifier.fillMaxWidth().height(boxH * 0.12f).align(Alignment.BottomCenter).background(Color.Black))
                }
            }

            // Live WYSIWYG Timed Multi-Line Text Layers (proportional X/Y & rotation matching FFmpeg!)
            st.textOverlays.filter { st.playheadSec in it.startSec..it.endSec }.forEach { txt ->
                key(txt.id) {
                    val align = when (txt.position) {
                        CapCutOverlayPosition.TOP -> Alignment.TopCenter
                        CapCutOverlayPosition.CENTER -> Alignment.Center
                        CapCutOverlayPosition.BOTTOM -> Alignment.BottomCenter
                    }
                    val bgMod = when (txt.style) {
                        CapCutTextStyle.DARK_PILL -> Modifier.background(Color(0xCC0A101E))
                        CapCutTextStyle.TYPEWRITER_BOX -> Modifier.background(Color(0xE0000000)).border(1.dp, CcCyan, RoundedCornerShape(6.dp))
                        CapCutTextStyle.HIGHLIGHTER -> Modifier.background(Color(0xFFFFE034))
                        CapCutTextStyle.GRADIENT_BADGE -> Modifier.background(Brush.horizontalGradient(listOf(Color(0xFF00C6FF), CcPink)))
                        else -> Modifier
                    }
                    val txtCol = when (txt.style) {
                        CapCutTextStyle.YELLOW_SUB -> Color(0xFFFFE034)
                        CapCutTextStyle.HIGHLIGHTER -> Color.Black
                        else -> Color(txt.textColorArgb)
                    }
                    val fontFam = remember(txt.fontFilePath) {
                        CapCutOnlineAssetRepo.getCachedTypeface(txt.fontFilePath)?.let { FontFamily(it) } ?: FontFamily.Default
                    }
                    Box(
                        modifier = Modifier
                            .align(align)
                            .offset(x = boxW * txt.xOffsetFrac, y = boxH * txt.yOffsetFrac)
                            .padding(horizontal = 8.dp, vertical = 12.dp)
                            .graphicsLayer { rotationZ = txt.rotationDeg }
                            .clip(RoundedCornerShape(8.dp))
                            .then(bgMod)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = txt.text,
                            color = txtCol,
                            fontFamily = fontFam,
                            fontSize = (13f * txt.sizeScale).coerceIn(10f, 24f).sp,
                            fontWeight = FontWeight.Black,
                            textAlign = TextAlign.Center,
                            maxLines = 4
                        )
                    }
                }
            }

            // Live WYSIWYG Timed Stickers (proportional X/Y, rotation & opacity matching FFmpeg!)
            st.stickerOverlays.filter { st.playheadSec in it.startSec..it.endSec }.forEach { sk ->
                key(sk.id) {
                    val align = when (sk.corner) {
                        WatermarkPosition.TOP_LEFT -> Alignment.TopStart
                        WatermarkPosition.TOP_RIGHT -> Alignment.TopEnd
                        WatermarkPosition.BOTTOM_LEFT -> Alignment.BottomStart
                        WatermarkPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
                        WatermarkPosition.CENTER -> Alignment.Center
                    }
                    val szDp = (min(boxW.value, boxH.value) * 0.24f * sk.sizeScale).coerceIn(26f, 110f).dp
                    val modelData: Any? = sk.localFilePath?.let { File(it) } ?: sk.sourceUrl ?: sk.imageUri
                    Box(
                        modifier = Modifier
                            .align(align)
                            .offset(x = boxW * (sk.xOffsetFrac * 0.45f), y = boxH * (sk.yOffsetFrac * 0.45f))
                            .padding(8.dp)
                            .graphicsLayer {
                                alpha = sk.opacity.coerceIn(0.15f, 1f)
                                rotationZ = sk.rotationDeg
                            }
                    ) {
                        if (modelData != null) {
                            CapCutOnlineImage(
                                primaryUrl = modelData,
                                fallbackUrl = sk.sourceUrl,
                                contentDescription = sk.label,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(szDp)
                            )
                        } else {
                            Surface(color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(8.dp)) {
                                Text(sk.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }
                }
            }
        }

        // Top-Left Timecode
        Surface(color = Color.Black.copy(alpha = 0.72f), shape = RoundedCornerShape(7.dp), modifier = Modifier.align(Alignment.TopStart).padding(7.dp)) {
            Text(
                text = "\u2066${formatCapCutTime(st.playheadSec)} / ${formatCapCutTime(st.totalTimelineSec)}\u2069",
                color = CcCyan, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }

        // Top-Right Active FX / Ratio Badge
        val badges = listOfNotNull(
            st.canvasRatio.takeIf { it != ConverterAspectRatio.ORIGINAL }?.labelEn?.substringBefore(" "),
            st.colorFilter.takeIf { it != ConverterVideoColorFx.NONE }?.labelEn,
            st.videoVfx.takeIf { it != CapCutVideoVfx.NONE }?.labelEn,
            if (st.chromaEnabled) "CHROMA" else null
        )
        if (badges.isNotEmpty()) {
            Surface(color = CcPink.copy(alpha = 0.80f), shape = RoundedCornerShape(7.dp), modifier = Modifier.align(Alignment.TopEnd).padding(7.dp)) {
                Text(badges.take(2).joinToString(" • "), color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }

        if (!st.isPlaying) {
            Box(
                modifier = Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).border(1.4.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
        }
    }
}

@Composable
private fun CapCutMultiTrackTimeline(
    st: CapCutStudioState,
    thumbnails: List<Bitmap>,
    isLoadingThumbs: Boolean,
    isEn: Boolean,
    onScrub: (Float) -> Unit,
    onSelectClip: (Int) -> Unit,
    onSelectText: (String) -> Unit,
    onSelectSticker: (String) -> Unit,
    onTapAddMusic: () -> Unit,
    onTapSfx: () -> Unit,
    onTapTransition: () -> Unit
) {
    val safeDur = st.totalTimelineSec.coerceAtLeast(0.5f)
    val safeSrcDur = st.sourceDurationSec.coerceAtLeast(0.5f)
    val validThumbs = remember(thumbnails) { thumbnails.filter { !it.isRecycled } }
    val hScroll = rememberScrollState()
    var viewportWidthPx by remember { mutableIntStateOf(800) }
    var trackWidthPx by remember { mutableIntStateOf(800) }
    val density = LocalDensity.current
    val latestDur by rememberUpdatedState(safeDur)
    val latestPlay by rememberUpdatedState(st.playheadSec)
    val contentWidthDp = with(density) { (viewportWidthPx.coerceAtLeast(300) * st.timelineZoom).toDp() }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0A0F1A))
                .border(1.dp, CcBorder, RoundedCornerShape(12.dp))
                .padding(8.dp)
                .onSizeChanged { if (it.width > 0) viewportWidthPx = it.width }
        ) {
            Box(modifier = Modifier.fillMaxWidth().horizontalScroll(hScroll, enabled = st.timelineZoom > 1.05f)) {
                Box(
                    modifier = Modifier
                        .width(contentWidthDp)
                        .onSizeChanged { if (it.width > 0) trackWidthPx = it.width }
                ) {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        // Dedicated Interactive Time Ruler Scrub Strip (always scrubs cleanly even at 4x zoom!)
                        val ticks = (4 * st.timelineZoom.toInt()).coerceIn(4, 16)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(20.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color(0xFF10192A))
                                .pointerInput(safeDur, st.timelineZoom) {
                                    detectTapGestures { off ->
                                        val frac = (off.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        onScrub(frac * latestDur)
                                    }
                                }
                                .pointerInput(safeDur, st.timelineZoom) {
                                    detectHorizontalDragGestures { change, dragAmount ->
                                        change.consume()
                                        val delta = (dragAmount / size.width.coerceAtLeast(1)) * latestDur
                                        onScrub((latestPlay + delta).coerceIn(0f, latestDur))
                                    }
                                }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                for (i in 0..ticks) {
                                    Text(formatCapCutTime((safeDur * i) / ticks.toFloat()), color = Color(0xFF8EA3BC), fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                                }
                            }
                            // Gold Beat / Cut Marker Diamonds on the Ruler
                            st.markers.forEach { mSec ->
                                val frac = (mSec / safeDur).coerceIn(0f, 0.98f)
                                val xDp = with(density) { (frac * (trackWidthPx - 12).coerceAtLeast(1)).toDp() }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .offset(x = xDp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(CcAmber)
                                )
                            }
                        }

                        // TRACK 1: Video Clips + Tiled Filmstrip + Transitions (tap to select / scrub when 1x)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .then(
                                    if (st.timelineZoom <= 1.05f) Modifier.pointerInput(safeDur) {
                                        detectHorizontalDragGestures { change, dragAmount ->
                                            change.consume()
                                            val delta = (dragAmount / size.width.coerceAtLeast(1)) * latestDur
                                            onScrub((latestPlay + delta).coerceIn(0f, latestDur))
                                        }
                                    } else Modifier
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            st.clips.forEachIndexed { idx, clip ->
                                val weight = (clip.effectiveDurationSec / safeDur).coerceAtLeast(0.08f)
                                val isSel = idx == st.selectedClipIdx
                                Box(
                                    modifier = Modifier
                                        .weight(weight)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(7.dp))
                                        .background(Color(0xFF152238))
                                        .border(if (isSel) 2.dp else 1.dp, if (isSel) CcCyan else CcBorder, RoundedCornerShape(7.dp))
                                        .clickable { onSelectClip(idx) }
                                ) {
                                    if (validThumbs.isNotEmpty()) {
                                        val tileCount = ((clip.effectiveDurationSec / safeDur) * 8f * st.timelineZoom).roundToInt().coerceIn(2, 12)
                                        Row(modifier = Modifier.fillMaxSize()) {
                                            for (ti in 0 until tileCount) {
                                                val localFrac = (ti + 0.5f) / tileCount.toFloat()
                                                val srcT = if (clip.isFreezeFrame) clip.sourceStartSec
                                                else clip.sourceStartSec + localFrac * (clip.sourceEndSec - clip.sourceStartSec)
                                                val thumbIdx = ((srcT / safeSrcDur) * validThumbs.lastIndex).roundToInt().coerceIn(0, validThumbs.lastIndex)
                                                Image(
                                                    bitmap = validThumbs[thumbIdx].asImageBitmap(),
                                                    contentDescription = null,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                                    alpha = if (clip.muted) 0.45f else 0.85f
                                                )
                                            }
                                        }
                                        Box(modifier = Modifier.fillMaxSize().background(Color(0x33040810)))
                                    } else if (isLoadingThumbs) {
                                        Box(modifier = Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xFF132035), Color(0xFF1D314F), Color(0xFF132035)))))
                                    }
                                    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                        Text(if (clip.isFreezeFrame) "❄ #${idx + 1}" else "#${idx + 1}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, maxLines = 1)
                                        val badgeTxt = buildString {
                                            append(if (abs(clip.speed - 1f) > 0.04f) "${clip.speed}x" else formatCapCutTime(clip.effectiveDurationSec))
                                            if (clip.reverse) append(" R")
                                            if (clip.muted) append(" M")
                                        }
                                        Text(badgeTxt, color = CcCyan, fontSize = 8.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                                if (idx < st.clips.lastIndex) {
                                    Box(
                                        modifier = Modifier.size(16.dp).clip(RoundedCornerShape(4.dp))
                                            .background(if (st.transition != CapCutTransitionStyle.NONE) CcAmber else CcCard)
                                            .border(1.dp, CcAmber, RoundedCornerShape(4.dp))
                                            .clickable(onClick = onTapTransition),
                                        contentAlignment = Alignment.Center
                                    ) { Text("◆", color = if (st.transition != CapCutTransitionStyle.NONE) Color.Black else CcAmber, fontSize = 9.sp) }
                                }
                            }
                        }

                        // TRACK 2: Text Layers
                        if (st.textOverlays.isNotEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF121826))) {
                                st.textOverlays.forEach { txt ->
                                    val startFrac = (txt.startSec / safeDur).coerceIn(0f, 0.96f)
                                    val durFrac = ((txt.endSec - txt.startSec) / safeDur).coerceIn(0.08f, 1f - startFrac)
                                    Box(
                                        modifier = Modifier
                                            .offset(x = with(density) { (startFrac * trackWidthPx).toDp() })
                                            .width(with(density) { (durFrac * trackWidthPx).toDp() })
                                            .fillMaxHeight().clip(RoundedCornerShape(5.dp))
                                            .background(CcPink.copy(alpha = if (txt.id == st.selectedTextId) 0.58f else 0.30f))
                                            .border(1.dp, CcPink, RoundedCornerShape(5.dp))
                                            .clickable { onSelectText(txt.id) }.padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text("T ${txt.text}", color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }

                        // TRACK 3: Stickers
                        if (st.stickerOverlays.isNotEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF121826))) {
                                st.stickerOverlays.forEach { sk ->
                                    val startFrac = (sk.startSec / safeDur).coerceIn(0f, 0.96f)
                                    val durFrac = ((sk.endSec - sk.startSec) / safeDur).coerceIn(0.08f, 1f - startFrac)
                                    Row(
                                        modifier = Modifier
                                            .offset(x = with(density) { (startFrac * trackWidthPx).toDp() })
                                            .width(with(density) { (durFrac * trackWidthPx).toDp() })
                                            .fillMaxHeight().clip(RoundedCornerShape(5.dp))
                                            .background(CcAmber.copy(alpha = if (sk.id == st.selectedStickerId) 0.55f else 0.28f))
                                            .border(1.dp, CcAmber, RoundedCornerShape(5.dp))
                                            .clickable { onSelectSticker(sk.id) }.padding(horizontal = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        val data: Any? = sk.localFilePath?.let { File(it) } ?: sk.sourceUrl ?: sk.imageUri
                                        if (data != null) {
                                            CapCutOnlineImage(primaryUrl = data, fallbackUrl = sk.sourceUrl, contentScale = ContentScale.Fit, modifier = Modifier.size(16.dp))
                                        }
                                        Text(sk.label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }

                        // TRACK 4: Background Music
                        Row(
                            modifier = Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (st.bgMusicName.isNotBlank()) CcEmerald.copy(alpha = 0.24f) else Color(0xFF111A29))
                                .border(1.dp, if (st.bgMusicName.isNotBlank()) CcEmerald else CcBorder, RoundedCornerShape(6.dp))
                                .clickable(onClick = onTapAddMusic).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, tint = CcEmerald, modifier = Modifier.size(13.dp))
                            Text(
                                text = if (st.bgMusicName.isNotBlank()) st.bgMusicName else (if (isEn) "+ Tap to browse Music Library" else "+ לחץ לבחירת מוזיקת רקע מהרשת / מהמכשיר"),
                                color = if (st.bgMusicName.isNotBlank()) Color.White else Color(0xFF94A3B8),
                                fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }

                        // TRACK 5: Sound Effects (SFX)
                        Row(
                            modifier = Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(6.dp))
                                .background(if (st.sfxEvents.isNotEmpty()) CcViolet.copy(alpha = 0.20f) else Color(0xFF101725))
                                .border(1.dp, if (st.sfxEvents.isNotEmpty()) CcViolet.copy(alpha = 0.7f) else CcBorder, RoundedCornerShape(6.dp))
                                .clickable(onClick = onTapSfx).padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (st.sfxEvents.isEmpty()) {
                                Icon(Icons.Rounded.GraphicEq, null, tint = CcViolet, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (isEn) "+ Add Sound Effects (SFX)" else "+ הוסף אפקטי קול (SFX) במיקום הסמן", color = Color(0xFF94A3B8), fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                            } else {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    st.sfxEvents.forEach { ev ->
                                        val frac = (ev.startSec / safeDur).coerceIn(0f, 0.90f)
                                        Surface(
                                            color = CcViolet, shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier.offset(x = with(density) { (frac * (trackWidthPx - 48).coerceAtLeast(1)).toDp() }).align(Alignment.CenterStart)
                                        ) {
                                            Text(ev.title.take(10), color = Color.White, fontSize = 7.5.sp, fontWeight = FontWeight.Black, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Crisp thin playhead needle drawn in Canvas (ZERO white-bar stretching bug!)
                    ComposeCanvas(modifier = Modifier.matchParentSize()) {
                        val playFrac = (st.playheadSec / safeDur).coerceIn(0f, 1f)
                        val xPx = (playFrac * size.width).coerceIn(2f, (size.width - 2f).coerceAtLeast(2f))
                        drawLine(color = CcCyan.copy(alpha = 0.28f), start = Offset(xPx, 0f), end = Offset(xPx, size.height), strokeWidth = 5.dp.toPx())
                        drawLine(color = Color.White, start = Offset(xPx, 0f), end = Offset(xPx, size.height), strokeWidth = 2.dp.toPx())
                        val capW = 10.dp.toPx()
                        val capH = 9.dp.toPx()
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset((xPx - capW * 0.5f).coerceIn(0f, (size.width - capW).coerceAtLeast(0f)), 0f),
                            size = Size(capW, capH),
                            cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        )
                    }
                }
            }
        }
    }
}

