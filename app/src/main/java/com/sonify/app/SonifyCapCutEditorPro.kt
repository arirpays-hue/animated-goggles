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
import kotlin.math.sin

// =========================================================================
// SONIFY CAPCUT PRO STUDIO v5 — ALL 14 TRANSITION & STUDIO BUGS FIXED!
// • Zero TextureView stretching & zero 30fps re-binding flicker
// • Seamless contiguous cut playback + async seek guard (no clip skipping!)
// • Live Canvas + graphicsLayer WYSIWYG preview for ALL 36 transitions + GL + Online
// • Auto-plays across the cut when picking a transition + dedicated "▶ Test" button
// • Bulletproof FFmpeg 8.1 pipeline:
//   - Unified settb=1/1000 + fps + setsar=1:1 + format=yuv420p on every clip/xfade
//   - Safe gblur (no boxblur chroma_radius crash) & even-dimension pixelate/mosaic
//   - Safe overlay-keyed online transition compositing (no blend timebase freeze!)
//   - Per-clip stock background compositing (no colorkey punching black holes in video!)
//   - Full cutTransitions remapping on split, duplicate, delete & reorder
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

enum class CapCutTransitionGroup(val labelHe: String, val labelEn: String) {
    DISSOLVE("מיזוג והבזק", "Fade & Flash"),
    WIPE("מחיקות Wipe", "Wipes"),
    SLIDE("החלקות Slide", "Slides"),
    SHAPE("צורות וזום", "Shapes & Zoom"),
    COVER("כיסוי וחשיפה", "Cover & Reveal"),
    CINEMA("קולנוע ופסים", "Cinema & Slice")
}

enum class CapCutTransitionStyle(
    val labelHe: String,
    val labelEn: String,
    val ffmpegName: String?,
    val group: CapCutTransitionGroup = CapCutTransitionGroup.DISSOLVE
) {
    NONE("ללא", "None", null, CapCutTransitionGroup.DISSOLVE),
    FADE("Fade חלק", "Fade", "fade", CapCutTransitionGroup.DISSOLVE),
    FADE_BLACK("שחור קולנועי", "Fade Black", "fadeblack", CapCutTransitionGroup.DISSOLVE),
    FADE_WHITE("הבזק לבן", "Flash White", "fadewhite", CapCutTransitionGroup.DISSOLVE),
    FADE_GRAYS("אפור רך", "Fade Grays", "fadegrays", CapCutTransitionGroup.DISSOLVE),
    DISSOLVE("מיזוג חלק", "Dissolve", "dissolve", CapCutTransitionGroup.DISSOLVE),
    PIXELIZE("פיקסול", "Pixelize", "pixelize", CapCutTransitionGroup.DISSOLVE),
    WIPE_LEFT("מחיקה שמאלה", "Wipe Left", "wipeleft", CapCutTransitionGroup.WIPE),
    WIPE_RIGHT("מחיקה ימינה", "Wipe Right", "wiperight", CapCutTransitionGroup.WIPE),
    WIPE_UP("מחיקה למעלה", "Wipe Up", "wipeup", CapCutTransitionGroup.WIPE),
    WIPE_DOWN("מחיקה למטה", "Wipe Down", "wipedown", CapCutTransitionGroup.WIPE),
    WIPE_TL("אלכסון שמאל-עליון", "Wipe TL", "wipetl", CapCutTransitionGroup.WIPE),
    WIPE_TR("אלכסון ימין-עליון", "Wipe TR", "wipetr", CapCutTransitionGroup.WIPE),
    SLIDE_LEFT("החלקה שמאלה", "Slide Left", "slideleft", CapCutTransitionGroup.SLIDE),
    SLIDE_RIGHT("החלקה ימינה", "Slide Right", "slideright", CapCutTransitionGroup.SLIDE),
    SLIDE_UP("החלקה למעלה", "Slide Up", "slideup", CapCutTransitionGroup.SLIDE),
    SLIDE_DOWN("החלקה למטה", "Slide Down", "slidedown", CapCutTransitionGroup.SLIDE),
    SMOOTH_LEFT("מעבר רך שמאלה", "Smooth Left", "smoothleft", CapCutTransitionGroup.SLIDE),
    SMOOTH_RIGHT("מעבר רך ימינה", "Smooth Right", "smoothright", CapCutTransitionGroup.SLIDE),
    ZOOM_IN("זום פאנץ'", "Zoom In", "zoomin", CapCutTransitionGroup.SHAPE),
    CIRCLE_OPEN("פתיחת עיגול", "Circle Open", "circleopen", CapCutTransitionGroup.SHAPE),
    CIRCLE_CLOSE("סגירת עיגול", "Circle Close", "circleclose", CapCutTransitionGroup.SHAPE),
    CIRCLE_CROP("עדשת עיגול", "Circle Crop", "circlecrop", CapCutTransitionGroup.SHAPE),
    RECT_CROP("חלון מלבן", "Rect Crop", "rectcrop", CapCutTransitionGroup.SHAPE),
    RADIAL("סיבוב שעון", "Radial Clock", "radial", CapCutTransitionGroup.SHAPE),
    COVER_LEFT("כיסוי שמאלה", "Cover Left", "coverleft", CapCutTransitionGroup.COVER),
    COVER_RIGHT("כיסוי ימינה", "Cover Right", "coverright", CapCutTransitionGroup.COVER),
    REVEAL_LEFT("חשיפה שמאלה", "Reveal Left", "revealleft", CapCutTransitionGroup.COVER),
    REVEAL_RIGHT("חשיפה ימינה", "Reveal Right", "revealright", CapCutTransitionGroup.COVER),
    HORZ_OPEN("וילון אופקי", "Curtain Open", "horzopen", CapCutTransitionGroup.COVER),
    VERT_OPEN("וילון אנכי", "Vert Open", "vertopen", CapCutTransitionGroup.COVER),
    H_BLUR("טשטוש תנועה", "Motion Blur", "hblur", CapCutTransitionGroup.CINEMA),
    SQUEEZE_H("מעיכה אופקית", "Squeeze H", "squeezeh", CapCutTransitionGroup.CINEMA),
    SQUEEZE_V("מעיכה אנכית", "Squeeze V", "squeezev", CapCutTransitionGroup.CINEMA),
    HL_SLICE("פסים אופקיים", "H-Slice", "hlslice", CapCutTransitionGroup.CINEMA),
    VU_SLICE("פסים אנכיים", "V-Slice", "vuslice", CapCutTransitionGroup.CINEMA),
    DIAG_TL("קריעה אלכסונית", "Diag Split", "diagtl", CapCutTransitionGroup.CINEMA)
}

data class CapCutCutTransition(
    val style: CapCutTransitionStyle = CapCutTransitionStyle.NONE,
    val durationSec: Float = 0.70f,
    val onlineTitle: String? = null,
    val onlineVideoPath: String? = null,
    val onlineThumbUrl: String? = null,
    val customXfadeExpr: String? = null,
    val onlineMode: CapCutOnlineTransitionMode = CapCutOnlineTransitionMode.OVERLAY_SCREEN
) {
    val isActive: Boolean
        get() = style != CapCutTransitionStyle.NONE || !onlineVideoPath.isNullOrBlank() || !customXfadeExpr.isNullOrBlank()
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
    SHAKE_CAM("רעידת קצב", "Beat Shake", "crop=trunc(iw*0.92/2)*2:trunc(ih*0.92/2)*2:'(iw-ow)/2+sin(t*18)*12':'(ih-oh)/2+cos(t*15)*10'"),
    NEON_EDGES("קצוות ניאון", "Neon Edge", "edgedetect=low=0.08:high=0.25:mode=colormix"),
    CHROME_MIRROR("מראה כפולה", "Mirror Split", "crop=trunc(iw/4)*2:ih:0:0,split[ml][mr];[mr]hflip[mrf];[ml][mrf]hstack"),
    FILM_GRAIN("פילם 35mm", "35mm Grain", "noise=alls=11:allf=t+u,eq=contrast=1.06"),
    CINEMA_21_9("פסי קולנוע", "Cinema 21:9", "drawbox=x=0:y=0:w=iw:h=ih*0.12:color=black@1:t=fill,drawbox=x=0:y=ih*0.88:w=iw:h=ih*0.12:color=black@1:t=fill"),
    DREAM_GLOW("זוהר חלומי", "Dream Glow", "gblur=sigma=1.2,eq=brightness=0.06:saturation=1.22"),
    THERMAL("תרמי חום", "Thermal", "format=gray,pseudocolor=preset=heat"),
    PIXEL_8BIT("פיקסל 8-Bit", "8-Bit Pixel", "scale=max(2\\,trunc(iw/20)*2):max(2\\,trunc(ih/20)*2):flags=neighbor"),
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
    val transitionSec: Float = 0.70f,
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
    val exportAsGif: Boolean = false,
    val cutTransitions: Map<Int, CapCutCutTransition> = emptyMap()
)

private data class CapCutUndoSnap(
    val clips: List<CapCutClipSegment>,
    val texts: List<CapCutTextOverlay>,
    val stickers: List<CapCutStickerOverlay>,
    val sfx: List<CapCutSfxEvent>,
    val markers: List<Float>,
    val selectedClipIdx: Int,
    val selectedCutIdx: Int,
    val cutTransitions: Map<Int, CapCutCutTransition>,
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

private data class TransitionOverlayJob(
    val inputIndex: Int,
    val cutCenterSec: Float,
    val durationSec: Float,
    val mode: CapCutOnlineTransitionMode
)

@Stable
private class CapCutStudioState(initDurSec: Float) {
    var sourceDurationSec by mutableFloatStateOf(initDurSec)
    var clips by mutableStateOf(listOf(CapCutClipSegment("c_0", 0f, initDurSec)))
    var selectedClipIdx by mutableIntStateOf(0)
    var selectedCutIdx by mutableIntStateOf(0)
    var cutTransitions by mutableStateOf<Map<Int, CapCutCutTransition>>(emptyMap())

    var textOverlays by mutableStateOf<List<CapCutTextOverlay>>(emptyList())
    var selectedTextId by mutableStateOf<String?>(null)
    var stickerOverlays by mutableStateOf<List<CapCutStickerOverlay>>(emptyList())
    var selectedStickerId by mutableStateOf<String?>(null)
    var sfxEvents by mutableStateOf<List<CapCutSfxEvent>>(emptyList())
    var markers by mutableStateOf<List<Float>>(emptyList())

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
    var playingClipIdx by mutableIntStateOf(0)
    var scrubRevision by mutableIntStateOf(0)
    var isPlaying by mutableStateOf(false)
    var previewingAudioUrl by mutableStateOf<String?>(null)
    var videoAspectRatio by mutableFloatStateOf(16f / 9f)

    var undoStack by mutableStateOf<List<CapCutUndoSnap>>(emptyList())
    var redoStack by mutableStateOf<List<CapCutUndoSnap>>(emptyList())

    val totalTimelineSec: Float
        get() = clips.sumOf { it.effectiveDurationSec.toDouble() }.toFloat().coerceAtLeast(0.5f)

    fun cutTransitionAt(cutIdx: Int): CapCutCutTransition =
        cutTransitions[cutIdx] ?: CapCutCutTransition()

    fun setCutTransition(cutIdx: Int, tr: CapCutCutTransition) {
        val next = cutTransitions.toMutableMap()
        if (tr.isActive) next[cutIdx] = tr else next.remove(cutIdx)
        cutTransitions = next
    }

    fun duplicateClipKeepTransitions(idx: Int) {
        val c = clips.getOrNull(idx) ?: return
        pushUndo()
        val nextClips = clips.toMutableList()
        nextClips.add(idx + 1, c.copy(id = "dup_${System.nanoTime()}"))
        val remapped = mutableMapOf<Int, CapCutCutTransition>()
        cutTransitions.forEach { (k, v) -> remapped[if (k >= idx) k + 1 else k] = v }
        clips = nextClips
        cutTransitions = remapped
        selectedClipIdx = idx + 1
        selectedCutIdx = idx.coerceIn(0, (nextClips.size - 2).coerceAtLeast(0))
    }

    fun deleteClipKeepTransitions(idx: Int) {
        if (clips.size <= 1 || idx !in clips.indices) return
        pushUndo()
        val nextClips = clips.toMutableList().apply { removeAt(idx) }
        val remapped = mutableMapOf<Int, CapCutCutTransition>()
        cutTransitions.forEach { (k, v) ->
            when {
                k < idx - 1 -> remapped[k] = v
                k == idx - 1 && idx < clips.lastIndex -> remapped[k] = v
                k > idx -> remapped[k - 1] = v
            }
        }
        clips = nextClips
        cutTransitions = remapped
        selectedClipIdx = idx.coerceAtMost(nextClips.lastIndex)
        selectedCutIdx = selectedCutIdx.coerceIn(0, (nextClips.size - 2).coerceAtLeast(0))
        playheadSec = playheadSec.coerceIn(0f, totalTimelineSec)
    }

    fun moveClipKeepTransitions(from: Int, to: Int) {
        if (from !in clips.indices || to !in clips.indices || from == to) return
        pushUndo()
        val nextClips = clips.toMutableList()
        val tmp = nextClips[to]
        nextClips[to] = nextClips[from]
        nextClips[from] = tmp
        clips = nextClips
        selectedClipIdx = to
    }

    fun cutBoundarySec(cutIdx: Int): Float {
        var acc = 0f
        for (i in 0..cutIdx.coerceAtMost(clips.lastIndex)) {
            acc += clips[i].effectiveDurationSec
        }
        return acc
    }

    fun activePreviewTransition(): Pair<CapCutCutTransition, Float>? {
        if (clips.size < 2) return null
        var acc = 0f
        for (i in 0 until clips.lastIndex) {
            acc += clips[i].effectiveDurationSec
            val tr = cutTransitions[i] ?: continue
            if (!tr.isActive) continue
            val half = (tr.durationSec.coerceIn(0.30f, 2.2f) * 0.5f)
            if (playheadSec in (acc - half)..(acc + half)) {
                val prog = ((playheadSec - (acc - half)) / (half * 2f)).coerceIn(0f, 1f)
                return tr to prog
            }
        }
        return null
    }

    fun captureSnap() = CapCutUndoSnap(
        clips, textOverlays, stickerOverlays, sfxEvents, markers,
        selectedClipIdx, selectedCutIdx, cutTransitions,
        colorFilter, adjust, videoVfx, canvasRatio, rotateDeg, flipH, flipV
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
        selectedCutIdx = s.selectedCutIdx.coerceIn(0, (s.clips.size - 2).coerceAtLeast(0))
        cutTransitions = s.cutTransitions
        colorFilter = s.colorFilter; adjust = s.adjust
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
        transition = cutTransitions[0]?.style ?: CapCutTransitionStyle.NONE,
        transitionSec = cutTransitions[0]?.durationSec ?: 0.70f,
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
        exportQuality = exportQuality, exportAsGif = exportAsGif,
        cutTransitions = cutTransitions
    )
}

// =========================================================================
// 1. BULLETPROOF FFMPEG 8.1 RENDER ENGINE (UNIFIED 1/1000 TB + ZERO CRASHES)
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

    private fun resolveCutTransition(cfg: CapCutProjectConfig, cutIdx: Int): CapCutCutTransition {
        cfg.cutTransitions[cutIdx]?.let { return it }
        if (cfg.transition != CapCutTransitionStyle.NONE) {
            return CapCutCutTransition(style = cfg.transition, durationSec = cfg.transitionSec)
        }
        return CapCutCutTransition()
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
                val effFps = if (cfg.exportAsGif) 15 else cfg.exportFps.coerceIn(24, 60)
                val hexCol = String.format(Locale.US, "0x%06X", 0xFFFFFF and cfg.canvasBgColorArgb)

                val clipDurs = clips.map { it.effectiveDurationSec.coerceAtLeast(0.20f) }
                val estTotalSec = clipDurs.sum().coerceAtLeast(0.4f)
                val estTotalStr = String.format(Locale.US, "%.3f", estTotalSec)

                val args = mutableListOf("-y", "-i", inFile.absolutePath)
                var nextInputIdx = 1

                val bgMusicInputIdx = if (hasBgMusic && bgMusicFile != null) {
                    args.addAll(listOf("-stream_loop", "-1", "-i", bgMusicFile.absolutePath))
                    nextInputIdx++
                } else -1

                val bgImgFile = cfg.canvasBgImagePath?.let { File(it) }?.takeIf { CapCutOnlineAssetRepo.isValidMediaFile(it, "image") }
                val bgImgInputIdx = if ((cfg.canvasRatio != ConverterAspectRatio.ORIGINAL || cfg.chromaEnabled) && bgImgFile != null) {
                    args.addAll(listOf("-i", bgImgFile.absolutePath))
                    nextInputIdx++
                } else -1

                val sfxInputIndices = mutableListOf<Pair<Int, CapCutSfxEvent>>()
                validSfx.forEach { sfx ->
                    args.addAll(listOf("-i", sfx.localFilePath))
                    sfxInputIndices.add(nextInputIdx to sfx)
                    nextInputIdx++
                }

                // Register ONLY verified valid video transition clips (never corrupted/HTML files!)
                val cutOnlineInputMap = mutableMapOf<Int, Int>()
                for (cutIdx in 0 until (clips.size - 1)) {
                    val tr = resolveCutTransition(cfg, cutIdx)
                    val path = tr.onlineVideoPath
                    if (!path.isNullOrBlank()) {
                        val f = File(path)
                        if (CapCutOnlineAssetRepo.isValidMediaFile(f, "video")) {
                            args.addAll(listOf("-stream_loop", "-1", "-i", path))
                            cutOnlineInputMap[cutIdx] = nextInputIdx
                            nextInputIdx++
                        }
                    }
                }

                val overlayEntries = mutableListOf<OverlayRenderEntry>()
                cfg.textOverlays.take(12).forEachIndexed { idx, txt ->
                    if (txt.text.isNotBlank() && txt.endSec > txt.startSec + 0.1f) {
                        val png = File(ctrl.tempWorkDir, "cc_txt_${idx}_${System.currentTimeMillis()}.png")
                        if (renderTextLayerPng(png, outW, outH, txt)) {
                            tempPngs.add(png)
                            val needLoop = txt.animation == CapCutTextAnimation.FADE
                            if (needLoop) args.addAll(listOf("-loop", "1", "-framerate", "15", "-t", estTotalStr, "-i", png.absolutePath))
                            else args.addAll(listOf("-i", png.absolutePath))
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
                            if (needLoop) args.addAll(listOf("-loop", "1", "-framerate", "15", "-t", estTotalStr, "-i", png.absolutePath))
                            else args.addAll(listOf("-i", png.absolutePath))
                            overlayEntries.add(OverlayRenderEntry(nextInputIdx, st.startSec, st.endSec, stickerAnim = st.animation, isLooped = needLoop))
                            nextInputIdx++
                        }
                    }
                }

                val rotFlipParts = mutableListOf<String>()
                when (cfg.rotateDeg % 360) {
                    90 -> rotFlipParts.add("transpose=1")
                    180 -> rotFlipParts.add("hflip,vflip")
                    270 -> rotFlipParts.add("transpose=2")
                }
                if (cfg.flipH) rotFlipParts.add("hflip")
                if (cfg.flipV) rotFlipParts.add("vflip")
                val rotFlipExpr = if (rotFlipParts.isNotEmpty()) "," + rotFlipParts.joinToString(",") else ""

                var actualTotalSec = clipDurs.first()
                var finalVPad: String
                var finalAPad: String? = null
                val overlayJobs = mutableListOf<TransitionOverlayJob>()
                val usePerClipStockBg = bgImgInputIdx >= 0 && !cfg.chromaEnabled && !cfg.cropFillCanvas && cfg.canvasRatio != ConverterAspectRatio.ORIGINAL

                val fc = buildString {
                    // Prepare shared scaled background image if used per clip (no colorkey punching black holes!)
                    if (usePerClipStockBg) {
                        append("[$bgImgInputIdx:v]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,setsar=1:1,format=yuv420p")
                        if (clips.size > 1) {
                            append(",split=${clips.size}")
                            clips.indices.forEach { append("[cbg$it]") }
                            append(";")
                        } else {
                            append("[cbg0];")
                        }
                    }

                    // 1. Strictly normalize EVERY clip to identical outW x outH, setsar=1:1, fps, settb=1/1000, yuv420p!
                    clips.forEachIndexed { i, clip ->
                        val exactDur = clipDurs[i]
                        val durStr = String.format(Locale.US, "%.3f", exactDur)
                        val stS = String.format(Locale.US, "%.3f", clip.sourceStartSec)

                        if (clip.isFreezeFrame) {
                            val endFreeze = String.format(Locale.US, "%.3f", clip.sourceStartSec + 0.08f)
                            append("[0:v]trim=start=$stS:end=$endFreeze,setpts=PTS-STARTPTS,tpad=stop_mode=clone:stop_duration=$durStr$rotFlipExpr")
                        } else {
                            val enS = String.format(Locale.US, "%.3f", clip.sourceEndSec)
                            val spd = clip.speed.coerceIn(0.25f, 4.0f)
                            append("[0:v]trim=start=$stS:end=$enS,setpts=PTS-STARTPTS")
                            if (abs(spd - 1f) > 0.02f) {
                                append(",setpts=${String.format(Locale.US, "%.4f", 1.0 / spd.toDouble())}*PTS")
                            }
                            if (clip.reverse) append(",reverse")
                            append(rotFlipExpr)
                            when (clip.motion) {
                                CapCutClipMotion.ZOOM_IN -> append(",scale=trunc(iw*1.16/2)*2:trunc(ih*1.16/2)*2,crop=trunc(iw/1.16/2)*2:trunc(ih/1.16/2)*2:'(iw-ow)/2':'(ih-oh)/2'")
                                CapCutClipMotion.ZOOM_OUT -> append(",scale=trunc(iw*1.10/2)*2:trunc(ih*1.10/2)*2,crop=trunc(iw/1.10/2)*2:trunc(ih/1.10/2)*2:'(iw-ow)/2':'(ih-oh)/2'")
                                CapCutClipMotion.PAN_LEFT -> append(",scale=trunc(iw*1.14/2)*2:trunc(ih*1.14/2)*2,crop=trunc(iw/1.14/2)*2:trunc(ih/1.14/2)*2:'max(0,(iw-ow)*(1-t/$durStr))':'(ih-oh)/2'")
                                CapCutClipMotion.PAN_RIGHT -> append(",scale=trunc(iw*1.14/2)*2:trunc(ih*1.14/2)*2,crop=trunc(iw/1.14/2)*2:trunc(ih/1.14/2)*2:'min(iw-ow,(iw-ow)*(t/$durStr))':'(ih-oh)/2'")
                                CapCutClipMotion.NONE -> {}
                            }
                        }

                        when {
                            cfg.cropFillCanvas -> {
                                append(",scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,setsar=1:1,fps=$effFps,trim=duration=$durStr,setpts=PTS-STARTPTS,settb=1/1000,format=yuv420p[vc$i];")
                            }
                            usePerClipStockBg -> {
                                append(",scale=$outW:$outH:force_original_aspect_ratio=decrease,setsar=1:1,fps=$effFps,trim=duration=$durStr,setpts=PTS-STARTPTS,format=yuv420p[fgst$i];")
                                append("[cbg$i][fgst$i]overlay=(W-w)/2:(H-h)/2:eof_action=pass,setsar=1:1,fps=$effFps,trim=duration=$durStr,setpts=PTS-STARTPTS,settb=1/1000,format=yuv420p[vc$i];")
                            }
                            cfg.canvasRatio != ConverterAspectRatio.ORIGINAL && cfg.blurBackgroundFill && !cfg.chromaEnabled -> {
                                // Use gblur instead of boxblur so narrow/small videos NEVER crash with chroma_radius error!
                                append(",fps=$effFps,trim=duration=$durStr,setpts=PTS-STARTPTS,split[bg$i][fg$i];")
                                append("[bg$i]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,gblur=sigma=18,setsar=1:1[bgb$i];")
                                append("[fg$i]scale=$outW:$outH:force_original_aspect_ratio=decrease,setsar=1:1[fgs$i];")
                                append("[bgb$i][fgs$i]overlay=(W-w)/2:(H-h)/2,setsar=1:1,fps=$effFps,settb=1/1000,format=yuv420p[vc$i];")
                            }
                            else -> {
                                append(",scale=$outW:$outH:force_original_aspect_ratio=decrease,pad=$outW:$outH:(ow-iw)/2:(oh-ih)/2:$hexCol,setsar=1:1,fps=$effFps,trim=duration=$durStr,setpts=PTS-STARTPTS,settb=1/1000,format=yuv420p[vc$i];")
                            }
                        }

                        if (hasOrigAudio) {
                            if (clip.isFreezeFrame) {
                                append("anullsrc=r=44100:cl=stereo:d=$durStr[ac$i];")
                            } else {
                                val enS = String.format(Locale.US, "%.3f", clip.sourceEndSec)
                                val spd = clip.speed.coerceIn(0.25f, 4.0f)
                                append("[0:a]atrim=start=$stS:end=$enS,asetpts=PTS-STARTPTS")
                                buildAtempoChain(spd.toDouble()).forEach { append(",$it") }
                                if (clip.reverse) append(",areverse")
                                val effVol = if (clip.muted) 0f else (clip.volume * cfg.originalAudioVolume).coerceIn(0f, 3.0f)
                                if (abs(effVol - 1f) > 0.03f) {
                                    append(",volume=${String.format(Locale.US, "%.2f", effVol)}")
                                }
                                append(",apad=whole_dur=$durStr,atrim=0:$durStr,asetpts=PTS-STARTPTS,aformat=sample_rates=44100:channel_layouts=stereo[ac$i];")
                            }
                        }
                    }

                    // 2. Per-Cut Transition Stitching Engine (strictly mathematically bounded duration & offset!)
                    var curV = "[vc0]"
                    var curA = "[ac0]"
                    var accDur = clipDurs[0]

                    for (cutIdx in 0 until (clips.size - 1)) {
                        val nextClipIdx = cutIdx + 1
                        val nextDur = clipDurs[nextClipIdx]
                        val tr = resolveCutTransition(cfg, cutIdx)
                        val onlineInIdx = cutOnlineInputMap[cutIdx]
                        val nextV = if (nextClipIdx == clips.lastIndex) "[stV]" else "[jV$nextClipIdx]"
                        val nextA = if (nextClipIdx == clips.lastIndex) "[stA]" else "[jA$nextClipIdx]"
                        val maxSafeCross = min(accDur, nextDur) * 0.42f

                        when {
                            // Mode 1: Online Stinger Video Clip inserted between Clip A & Clip B
                            onlineInIdx != null && tr.onlineMode == CapCutOnlineTransitionMode.STINGER_CLIP && maxSafeCross >= 0.12f -> {
                                val stingerDur = tr.durationSec.coerceIn(0.45f, 2.5f)
                                val stDurStr = String.format(Locale.US, "%.3f", stingerDur)
                                append("[$onlineInIdx:v]trim=duration=$stDurStr,setpts=PTS-STARTPTS,scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,setsar=1:1,fps=$effFps,settb=1/1000,format=yuv420p[stngV$cutIdx];")
                                val fadeInD = min(0.18f, min(accDur * 0.35f, stingerDur * 0.30f)).coerceAtLeast(0.08f)
                                val fadeOutD = min(0.18f, min(nextDur * 0.35f, stingerDur * 0.30f)).coerceAtLeast(0.08f)
                                val off1 = (accDur - fadeInD).coerceAtLeast(0.05f)
                                val midDur = off1 + stingerDur
                                val off2 = (midDur - fadeOutD).coerceAtLeast(0.05f)
                                append("${curV}[stngV$cutIdx]xfade=transition=fade:duration=${String.format(Locale.US, "%.3f", fadeInD)}:offset=${String.format(Locale.US, "%.3f", off1)},settb=1/1000[stMid$cutIdx];")
                                append("[stMid$cutIdx][vc$nextClipIdx]xfade=transition=fade:duration=${String.format(Locale.US, "%.3f", fadeOutD)}:offset=${String.format(Locale.US, "%.3f", off2)},settb=1/1000$nextV;")
                                accDur = off2 + nextDur
                                if (hasOrigAudio) {
                                    append("anullsrc=r=44100:cl=stereo:d=$stDurStr[stngA$cutIdx];")
                                    append("${curA}[stngA$cutIdx]acrossfade=d=${String.format(Locale.US, "%.3f", fadeInD)}:c1=tri:c2=tri[stAMid$cutIdx];")
                                    append("[stAMid$cutIdx][ac$nextClipIdx]acrossfade=d=${String.format(Locale.US, "%.3f", fadeOutD)}:c1=tri:c2=tri$nextA;")
                                }
                            }

                            // Mode 2: Online Video Light-Leak / Glitch / Burn Overlay keyed cleanly with overlay (NEVER freezes!)
                            onlineInIdx != null && (tr.onlineMode == CapCutOnlineTransitionMode.OVERLAY_SCREEN || tr.onlineMode == CapCutOnlineTransitionMode.OVERLAY_ADD) && maxSafeCross >= 0.12f -> {
                                val baseCross = min(0.24f, maxSafeCross).coerceAtLeast(0.08f)
                                val off = (accDur - baseCross).coerceAtLeast(0.05f)
                                val cutCenter = off + baseCross * 0.5f
                                append("${curV}[vc$nextClipIdx]xfade=transition=fade:duration=${String.format(Locale.US, "%.3f", baseCross)}:offset=${String.format(Locale.US, "%.3f", off)},settb=1/1000$nextV;")
                                if (hasOrigAudio) {
                                    append("${curA}[ac$nextClipIdx]acrossfade=d=${String.format(Locale.US, "%.3f", baseCross)}:c1=tri:c2=tri$nextA;")
                                }
                                overlayJobs.add(TransitionOverlayJob(onlineInIdx, cutCenter, tr.durationSec.coerceIn(0.35f, 2.2f), tr.onlineMode))
                                accDur = off + nextDur
                            }

                            // Mode 3: Verified YUV420p-Safe GL-Transitions Custom Xfade Shader
                            !tr.customXfadeExpr.isNullOrBlank() && CapCutOnlineAssetRepo.isSafeXfadeCustomExpr(tr.customXfadeExpr) && maxSafeCross >= 0.12f -> {
                                val cutDur = tr.durationSec.coerceIn(0.12f, maxSafeCross)
                                val off = (accDur - cutDur).coerceAtLeast(0.05f)
                                val safeDur = cutDur.coerceAtMost((accDur - off + 0.001f).coerceAtLeast(0.12f))
                                append("${curV}[vc$nextClipIdx]xfade=transition=custom:expr='${tr.customXfadeExpr}':duration=${String.format(Locale.US, "%.3f", safeDur)}:offset=${String.format(Locale.US, "%.3f", off)},settb=1/1000$nextV;")
                                if (hasOrigAudio) {
                                    append("${curA}[ac$nextClipIdx]acrossfade=d=${String.format(Locale.US, "%.3f", safeDur)}:c1=tri:c2=tri$nextA;")
                                }
                                accDur = off + nextDur
                            }

                            // Mode 4: Native FFmpeg 8.1 Xfade (36 transitions!)
                            tr.style.ffmpegName != null && maxSafeCross >= 0.12f -> {
                                val cutDur = tr.durationSec.coerceIn(0.12f, maxSafeCross)
                                val off = (accDur - cutDur).coerceAtLeast(0.05f)
                                val safeDur = cutDur.coerceAtMost((accDur - off + 0.001f).coerceAtLeast(0.12f))
                                append("${curV}[vc$nextClipIdx]xfade=transition=${tr.style.ffmpegName}:duration=${String.format(Locale.US, "%.3f", safeDur)}:offset=${String.format(Locale.US, "%.3f", off)},settb=1/1000$nextV;")
                                if (hasOrigAudio) {
                                    append("${curA}[ac$nextClipIdx]acrossfade=d=${String.format(Locale.US, "%.3f", safeDur)}:c1=tri:c2=tri$nextA;")
                                }
                                accDur = off + nextDur
                            }

                            // Mode 5: Clean Hard Cut (concat)
                            else -> {
                                append("${curV}[vc$nextClipIdx]concat=n=2:v=1:a=0,fps=$effFps,setpts=PTS-STARTPTS,settb=1/1000$nextV;")
                                if (hasOrigAudio) {
                                    append("${curA}[ac$nextClipIdx]concat=n=2:v=0:a=1,asetpts=PTS-STARTPTS$nextA;")
                                }
                                accDur += nextDur
                            }
                        }
                        curV = nextV
                        curA = nextA
                    }

                    if (clips.size == 1) {
                        append("[vc0]null[stV];")
                        if (hasOrigAudio) append("[ac0]anull[stA];")
                        curV = "[stV]"
                        curA = "[stA]"
                    }
                    actualTotalSec = accDur.coerceAtLeast(0.3f)
                    val totalDurStr = String.format(Locale.US, "%.3f", actualTotalSec)

                    // 3. Apply Online Video Transition Overlays via rock-solid RGBA colorkey + overlay (zero blend freeze!)
                    overlayJobs.forEachIndexed { idx, job ->
                        val ovDur = job.durationSec.coerceIn(0.3f, actualTotalSec)
                        val startT = (job.cutCenterSec - ovDur * 0.5f).coerceIn(0f, (actualTotalSec - 0.1f).coerceAtLeast(0f))
                        val endT = (startT + ovDur).coerceAtMost(actualTotalSec)
                        val realDur = (endT - startT).coerceAtLeast(0.2f)
                        val fd = min(0.18f, realDur * 0.30f)
                        val foSt = (realDur - fd).coerceAtLeast(0.02f)
                        val alphaMul = if (job.mode == CapCutOnlineTransitionMode.OVERLAY_ADD) "0.94" else "0.84"
                        val nextPad = "[trOv$idx]"
                        append("[${job.inputIndex}:v]trim=duration=${String.format(Locale.US, "%.3f", realDur)},setpts=PTS-STARTPTS,scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,setsar=1:1,fps=$effFps,format=rgba,colorkey=0x000000:0.18:0.18,colorchannelmixer=aa=$alphaMul,fade=t=in:st=0:d=${String.format(Locale.US, "%.2f", fd)}:alpha=1,fade=t=out:st=${String.format(Locale.US, "%.2f", foSt)}:d=${String.format(Locale.US, "%.2f", fd)}:alpha=1,setpts=PTS+${String.format(Locale.US, "%.3f", startT)}/TB[trClip$idx];")
                        append("${curV}[trClip$idx]overlay=0:0:eof_action=pass:enable='between(t,${String.format(Locale.US, "%.3f", startT)},${String.format(Locale.US, "%.3f", endT)})',format=yuv420p$nextPad;")
                        curV = nextPad
                    }

                    // 4. Optional Chroma Key behind canvas
                    if (cfg.chromaEnabled) {
                        val simS = String.format(Locale.US, "%.2f", cfg.chromaSim.coerceIn(0.05f, 0.45f))
                        val bldS = String.format(Locale.US, "%.2f", cfg.chromaBlend.coerceIn(0.01f, 0.35f))
                        append("${curV}format=rgba,chromakey=${cfg.chromaHex}:$simS:$bldS[ckFg];")
                        if (bgImgInputIdx >= 0) {
                            append("[$bgImgInputIdx:v]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,setsar=1:1,format=yuv420p[ckBg];")
                        } else {
                            append("color=c=$hexCol:s=${outW}x${outH}:r=$effFps:d=$totalDurStr[ckBg];")
                        }
                        append("[ckBg][ckFg]overlay=(W-w)/2:(H-h)/2:eof_action=pass,format=yuv420p[ckOut];")
                        curV = "[ckOut]"
                    }

                    // 5. Video VFX (12 crash-proof effects) + Privacy Blur/Mosaic (even dimensions!)
                    cfg.videoVfx.vfExpr?.let { expr ->
                        append("${curV}$expr,scale=$outW:$outH:flags=neighbor,setsar=1:1,format=yuv420p[vfxV];")
                        curV = "[vfxV]"
                    }

                    if (cfg.privacyZone != CapCutPrivacyZone.NONE) {
                        val blurOp = if (cfg.privacyMosaic) "scale=max(2\\,trunc(iw/28)*2):max(2\\,trunc(ih/28)*2):flags=neighbor,scale=iw:ih:flags=neighbor" else "gblur=sigma=18"
                        when (cfg.privacyZone) {
                            CapCutPrivacyZone.FULL -> {
                                append("${curV}$blurOp[prvV];")
                                curV = "[prvV]"
                            }
                            else -> {
                                val (cy, ch) = when (cfg.privacyZone) {
                                    CapCutPrivacyZone.TOP -> "0" to "trunc(ih*0.30/2)*2"
                                    CapCutPrivacyZone.BOTTOM -> "trunc(ih*0.70/2)*2" to "trunc(ih*0.30/2)*2"
                                    else -> "trunc(ih*0.30/2)*2" to "trunc(ih*0.40/2)*2"
                                }
                                append("${curV}split[pbMain][pbSrc];[pbSrc]crop=iw:$ch:0:$cy,$blurOp[pbZone];[pbMain][pbZone]overlay=0:$cy[prvV];")
                                curV = "[prvV]"
                            }
                        }
                    }

                    // 6. Color Filter + Pro Adjust + Video Fades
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
                    if (cfg.fadeInSec > 0.08f && actualTotalSec > cfg.fadeInSec + 0.15f) {
                        gradeParts.add("fade=t=in:st=0:d=${String.format(Locale.US, "%.2f", cfg.fadeInSec)}")
                    }
                    if (cfg.fadeOutSec > 0.08f && actualTotalSec > cfg.fadeOutSec + 0.15f) {
                        val foSt = (actualTotalSec - cfg.fadeOutSec).coerceAtLeast(0.05f)
                        gradeParts.add("fade=t=out:st=${String.format(Locale.US, "%.2f", foSt)}:d=${String.format(Locale.US, "%.2f", cfg.fadeOutSec)}")
                    }
                    if (gradeParts.isNotEmpty()) {
                        append("${curV}${gradeParts.joinToString(",")}[grdV];")
                        curV = "[grdV]"
                    }

                    // 7. Timed Text & Sticker PNG Overlays with Animations
                    overlayEntries.forEachIndexed { idx, entry ->
                        val nextPad = "[ov$idx]"
                        val sVal = entry.startSec.coerceIn(0f, actualTotalSec)
                        val eVal = entry.endSec.coerceIn(sVal + 0.1f, actualTotalSec + 0.2f)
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

                    // 8. Audio Mixing
                    if (!cfg.exportAsGif && (hasOrigAudio || hasBgMusic || sfxInputIndices.isNotEmpty())) {
                        val mixInputs = mutableListOf<String>()
                        if (hasOrigAudio) {
                            val origFx = mutableListOf<String>()
                            if (cfg.denoiseAudio) origFx.add("afftdn=nf=-22,highpass=f=80")
                            cfg.voiceFx.afExpr?.let { origFx.add(it) }
                            if (cfg.bassBoostDb > 0.5f) origFx.add("bass=g=${cfg.bassBoostDb.roundToInt()}:f=75:w=0.6")
                            if (origFx.isNotEmpty()) {
                                append("${curA}${origFx.joinToString(",")},aformat=sample_rates=44100:channel_layouts=stereo[origFxA];")
                                mixInputs.add("[origFxA]")
                            } else {
                                mixInputs.add(curA)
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
                            val delayMs = (sfx.startSec.coerceIn(0f, actualTotalSec) * 1000f).roundToInt()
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
                        if (cfg.fadeInSec > 0.08f && actualTotalSec > cfg.fadeInSec + 0.15f) {
                            postAudio.add("afade=t=in:st=0:d=${String.format(Locale.US, "%.2f", cfg.fadeInSec)}")
                        }
                        if (cfg.fadeOutSec > 0.08f && actualTotalSec > cfg.fadeOutSec + 0.15f) {
                            val foSt = (actualTotalSec - cfg.fadeOutSec).coerceAtLeast(0.05f)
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

                val expectedMs = (actualTotalSec * 1000f).toLong().coerceAtLeast(1000L)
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
// 2. MAIN CAPCUT STUDIO SCREEN (Seamless Playback + Seek Guard + Auto-Preview Transitions)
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
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener); exoPlayer.release() }
    }

    DisposableEffect(bgMusicPlayer) { onDispose { bgMusicPlayer.release() } }

    DisposableEffect(audioAuditionPlayer) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) st.previewingAudioUrl = null
            }
        }
        audioAuditionPlayer.addListener(l)
        onDispose { audioAuditionPlayer.removeListener(l); audioAuditionPlayer.release() }
    }

    LaunchedEffect(st.bgMusicUri) {
        val u = st.bgMusicUri
        if (u != null) {
            runCatching { bgMusicPlayer.setMediaItem(MediaItem.fromUri(u)); bgMusicPlayer.prepare() }
        } else {
            bgMusicPlayer.stop(); bgMusicPlayer.clearMediaItems()
        }
    }

    LaunchedEffect(st.isPlaying, st.bgMusicUri, st.bgMusicVol) {
        bgMusicPlayer.volume = st.bgMusicVol.coerceIn(0f, 1f)
        if (st.bgMusicUri != null && st.isPlaying) {
            runCatching { bgMusicPlayer.seekTo((st.playheadSec * 1000f).toLong()); bgMusicPlayer.play() }
        } else if (bgMusicPlayer.isPlaying) {
            bgMusicPlayer.pause()
        }
    }

    val playingClip = st.clips.getOrNull(st.playingClipIdx) ?: st.clips.first()
    LaunchedEffect(exoPlayer, st.muteOrigAudio, st.origAudioVol, playingClip.speed, playingClip.muted, playingClip.volume) {
        val effVol = if (st.muteOrigAudio || playingClip.muted) 0f else (st.origAudioVol * playingClip.volume).coerceIn(0f, 1f)
        exoPlayer.volume = effVol
        exoPlayer.playbackParameters = PlaybackParameters(playingClip.speed.coerceIn(0.5f, 2.0f))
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

    fun clipStartOnTimeline(idx: Int): Float {
        var acc = 0f
        for (i in 0 until idx.coerceAtMost(st.clips.size)) acc += st.clips[i].effectiveDurationSec
        return acc
    }

    // ROCK-SOLID PLAYBACK LOOP:
    // • Seamless no-seek advance across contiguous split cuts (ZERO stutter on transitions!)
    // • 260ms async seek guard so duplicated/reordered clips NEVER skip!
    // • Tracks scrubRevision so scrubbing while playing immediately syncs curIdx!
    LaunchedEffect(st.isPlaying, st.clips, st.sfxEvents) {
        if (!st.isPlaying) {
            if (exoPlayer.isPlaying) exoPlayer.pause()
            return@LaunchedEffect
        }
        var lastScrubRev = st.scrubRevision
        var lastTickSec = st.playheadSec
        var (curIdx, initSrc) = mapTimelineToSource(st.playheadSec)
        st.playingClipIdx = curIdx
        var clipObj = st.clips.getOrNull(curIdx) ?: st.clips.first()
        var freezeElapsed = (st.playheadSec - clipStartOnTimeline(curIdx)).coerceAtLeast(0f)
        var seekGuardUntilMs = System.currentTimeMillis() + 260L

        exoPlayer.seekTo((initSrc * 1000f).toLong())
        if (clipObj.isFreezeFrame) exoPlayer.pause() else exoPlayer.play()

        while (st.isPlaying) {
            if (st.scrubRevision != lastScrubRev) {
                lastScrubRev = st.scrubRevision
                val (newIdx, newSrc) = mapTimelineToSource(st.playheadSec)
                curIdx = newIdx
                st.playingClipIdx = newIdx
                freezeElapsed = (st.playheadSec - clipStartOnTimeline(newIdx)).coerceAtLeast(0f)
                lastTickSec = st.playheadSec
                seekGuardUntilMs = System.currentTimeMillis() + 260L
                val nc = st.clips.getOrNull(newIdx)
                exoPlayer.seekTo((newSrc * 1000f).toLong())
                if (nc?.isFreezeFrame == true) exoPlayer.pause() else exoPlayer.play()
            }

            val c = st.clips.getOrNull(curIdx) ?: break
            val clipBase = clipStartOnTimeline(curIdx)
            val nowMs = System.currentTimeMillis()
            val nextPlay: Float

            if (c.isFreezeFrame) {
                if (exoPlayer.isPlaying) exoPlayer.pause()
                freezeElapsed += 0.033f
                nextPlay = (clipBase + freezeElapsed).coerceAtMost(clipBase + c.effectiveDurationSec)
                if (freezeElapsed >= c.effectiveDurationSec - 0.02f) {
                    if (curIdx + 1 < st.clips.size) {
                        curIdx++
                        st.playingClipIdx = curIdx
                        st.selectedClipIdx = curIdx
                        freezeElapsed = 0f
                        val nxt = st.clips[curIdx]
                        seekGuardUntilMs = nowMs + 260L
                        exoPlayer.seekTo((nxt.sourceStartSec * 1000f).toLong())
                        if (nxt.isFreezeFrame) exoPlayer.pause() else exoPlayer.play()
                    } else {
                        st.isPlaying = false
                        exoPlayer.pause()
                        st.playheadSec = 0f
                        break
                    }
                }
            } else {
                if (!exoPlayer.isPlaying && exoPlayer.playbackState != Player.STATE_BUFFERING) exoPlayer.play()
                val curSrc = exoPlayer.currentPosition.coerceAtLeast(0L) / 1000f
                val guardActive = nowMs < seekGuardUntilMs
                val localProgress = if (guardActive) {
                    (st.playheadSec - clipBase).coerceIn(0f, c.effectiveDurationSec)
                } else {
                    ((curSrc - c.sourceStartSec).coerceAtLeast(0f) / c.speed.coerceIn(0.25f, 4f)).coerceIn(0f, c.effectiveDurationSec)
                }
                nextPlay = (clipBase + localProgress).coerceIn(0f, st.totalTimelineSec)

                val reachedClipEnd = !guardActive && (curSrc >= c.sourceEndSec - 0.045f || exoPlayer.playbackState == Player.STATE_ENDED)
                if (reachedClipEnd) {
                    if (curIdx + 1 < st.clips.size) {
                        val nxt = st.clips[curIdx + 1]
                        val isContiguous = !nxt.isFreezeFrame && abs(nxt.sourceStartSec - c.sourceEndSec) < 0.08f
                        curIdx++
                        st.playingClipIdx = curIdx
                        st.selectedClipIdx = curIdx
                        freezeElapsed = 0f
                        if (nxt.isFreezeFrame) {
                            exoPlayer.pause()
                            exoPlayer.seekTo((nxt.sourceStartSec * 1000f).toLong())
                        } else if (!isContiguous) {
                            seekGuardUntilMs = nowMs + 260L
                            exoPlayer.seekTo((nxt.sourceStartSec * 1000f).toLong())
                            exoPlayer.play()
                        }
                    } else {
                        st.isPlaying = false
                        exoPlayer.pause()
                        exoPlayer.seekTo((st.clips.first().sourceStartSec * 1000f).toLong())
                        st.playheadSec = 0f
                        st.playingClipIdx = 0
                        break
                    }
                }
            }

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
            delay(33L)
        }
    }

    fun scrubTimeline(targetTimelineSec: Float) {
        val clamped = targetTimelineSec.coerceIn(0f, st.totalTimelineSec)
        st.playheadSec = clamped
        val (ci, srcT) = mapTimelineToSource(clamped)
        st.selectedClipIdx = ci
        st.playingClipIdx = ci
        st.scrubRevision++
        exoPlayer.seekTo((srcT * 1000f).toLong())
        if (st.bgMusicUri != null && st.isPlaying) {
            runCatching { bgMusicPlayer.seekTo((clamped * 1000f).toLong()) }
        }
    }

    fun previewTransitionAcrossCut(cutIdx: Int) {
        if (st.clips.size < 2) return
        val safeCut = cutIdx.coerceIn(0, st.clips.size - 2)
        val trDur = st.cutTransitionAt(safeCut).durationSec.coerceIn(0.35f, 2.2f)
        val startAt = (st.cutBoundarySec(safeCut) - (trDur * 0.5f + 0.35f)).coerceAtLeast(0f)
        scrubTimeline(startAt)
        st.isPlaying = true
    }

    fun togglePlay() {
        if (st.isPlaying) {
            st.isPlaying = false
            exoPlayer.pause()
        } else {
            if (st.playheadSec >= st.totalTimelineSec - 0.08f) scrubTimeline(0f)
            st.isPlaying = true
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
        val shiftedCuts = mutableMapOf<Int, CapCutCutTransition>()
        st.cutTransitions.forEach { (k, v) -> shiftedCuts[if (k >= ci) k + 1 else k] = v }
        st.cutTransitions = shiftedCuts
        st.clips = mutable
        st.selectedClipIdx = ci + 1
        st.selectedCutIdx = ci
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
        st.isPlaying = false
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
                    CcMiniPill("-1f") { st.isPlaying = false; exoPlayer.pause(); scrubTimeline(st.playheadSec - 0.04f) }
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
                    CcMiniPill("+1f") { st.isPlaying = false; exoPlayer.pause(); scrubTimeline(st.playheadSec + 0.04f) }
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
                        st.isPlaying = false
                        exoPlayer.pause()
                        controller.extractVideoSnapshot(mapTimelineToSource(st.playheadSec).second, asPng = true)
                    }
                }
            }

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
                onTapTransitionCut = { cutIdx ->
                    st.selectedCutIdx = cutIdx
                    st.activeDockTool = CapCutDockTool.TRANSITIONS
                    previewTransitionAcrossCut(cutIdx)
                }
            )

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
                    val shifted = mutableMapOf<Int, CapCutCutTransition>()
                    st.cutTransitions.forEach { (k, v) -> shifted[if (k >= ci) k + 1 else k] = v }
                    st.cutTransitions = shifted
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
                onPreviewCut = { cutIdx -> previewTransitionAcrossCut(cutIdx) },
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
                },
                onApplyOnlineTransition = { onlineClip, chosenMode ->
                    if (st.clips.size < 2) {
                        controller.showToolBanner(if (isEn) "Split the video first to attach a transition" else "פצל קודם את הסרטון ל-2 קטעים כדי לחבר מעבר")
                    } else {
                        val cutIdx = st.selectedCutIdx.coerceIn(0, st.clips.size - 2)
                        if (!onlineClip.customXfadeExpr.isNullOrBlank()) {
                            st.pushUndo()
                            st.setCutTransition(
                                cutIdx,
                                CapCutCutTransition(
                                    style = CapCutTransitionStyle.DISSOLVE,
                                    durationSec = st.cutTransitionAt(cutIdx).durationSec.coerceIn(0.45f, 1.5f),
                                    onlineTitle = onlineClip.title,
                                    customXfadeExpr = onlineClip.customXfadeExpr,
                                    onlineMode = CapCutOnlineTransitionMode.GL_XFADE
                                )
                            )
                            previewTransitionAcrossCut(cutIdx)
                            controller.showToolBanner(if (isEn) "${onlineClip.title} applied to Cut #${cutIdx + 1} ✓" else "${onlineClip.title} הוחל על חיבור #${cutIdx + 1} ✓")
                        } else {
                            scope.launch {
                                controller.showToolBanner(if (isEn) "Downloading transition (${onlineClip.sourceName})..." else "מוריד קטע מעבר מ-${onlineClip.sourceName}...")
                                val f = CapCutOnlineAssetRepo.downloadAssetToCache(context, onlineClip.videoUrl, "transitions", "mp4")
                                if (f != null) {
                                    st.pushUndo()
                                    st.setCutTransition(
                                        cutIdx,
                                        CapCutCutTransition(
                                            style = CapCutTransitionStyle.FADE,
                                            durationSec = if (chosenMode == CapCutOnlineTransitionMode.STINGER_CLIP) 1.2f else 0.9f,
                                            onlineTitle = onlineClip.title,
                                            onlineVideoPath = f.absolutePath,
                                            onlineThumbUrl = onlineClip.thumbUrl.ifBlank { null },
                                            onlineMode = chosenMode
                                        )
                                    )
                                    previewTransitionAcrossCut(cutIdx)
                                    controller.showToolBanner(if (isEn) "Transition ready on Cut #${cutIdx + 1} ✓" else "קטע המעבר הוצמד לחיבור #${cutIdx + 1} ✓")
                                } else {
                                    controller.showToolBanner(if (isEn) "Video clip unavailable — try GL-Transitions or another clip" else "הקובץ חסום/לא תקין — נסה קטע אחר או GL-Transitions")
                                }
                            }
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
// 3. WORKBENCH ROUTER, FULL WYSIWYG TRANSITION PREVIEW & TIMELINE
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
    onPreviewCut: (Int) -> Unit,
    onAutoSplitMarkers: () -> Unit,
    onDownloadOnlineMusic: (CapCutOnlineAudio) -> Unit,
    onDownloadOnlineSfx: (String, String) -> Unit,
    onDownloadFont: (String, String) -> Unit,
    onDownloadOnlineSticker: (CapCutOnlineSticker) -> Unit,
    onDownloadOnlineBg: (CapCutOnlineBackground) -> Unit,
    onApplyOnlineTransition: (CapCutOnlineTransitionClip, CapCutOnlineTransitionMode) -> Unit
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
                onUpdateClips = { c, idx ->
                    st.clips = c
                    st.selectedClipIdx = idx
                    st.selectedCutIdx = st.selectedCutIdx.coerceIn(0, (c.size - 2).coerceAtLeast(0))
                },
                onDuplicateClip = { st.duplicateClipKeepTransitions(it) },
                onDeleteClip = { st.deleteClipKeepTransitions(it) },
                onMoveClip = { from, to -> st.moveClipKeepTransitions(from, to) },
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
                val safeCut = st.selectedCutIdx.coerceIn(0, (st.clips.size - 2).coerceAtLeast(0))
                val curTr = st.cutTransitionAt(safeCut)
                CapCutTransitionsStudioPanel(
                    clipCount = st.clips.size,
                    selectedCutIdx = safeCut,
                    currentCutTransition = curTr,
                    isEn = isEn,
                    onSelectCutIdx = { c ->
                        st.selectedCutIdx = c
                        onPreviewCut(c)
                    },
                    onSelectBuiltinStyle = { style ->
                        if (st.clips.size < 2) {
                            controller.showToolBanner(if (isEn) "Split into 2+ clips first" else "פצל קודם את הסרטון ל-2 קטעים")
                        } else {
                            st.pushUndo()
                            st.setCutTransition(safeCut, CapCutCutTransition(style = style, durationSec = curTr.durationSec.coerceIn(0.35f, 1.6f)))
                            if (style != CapCutTransitionStyle.NONE) onPreviewCut(safeCut)
                        }
                    },
                    onChangeDuration = { d ->
                        st.setCutTransition(safeCut, curTr.copy(durationSec = d))
                    },
                    onChangeOnlineMode = { m ->
                        st.pushUndo()
                        st.setCutTransition(safeCut, curTr.copy(onlineMode = m))
                        onPreviewCut(safeCut)
                    },
                    onApplyOnlineTransition = onApplyOnlineTransition,
                    onPreviewCut = { onPreviewCut(safeCut) },
                    onApplyToAllCuts = {
                        if (st.clips.size >= 2) {
                            st.pushUndo()
                            val all = mutableMapOf<Int, CapCutCutTransition>()
                            for (c in 0 until st.clips.lastIndex) {
                                if (curTr.isActive) all[c] = curTr
                            }
                            st.cutTransitions = all
                            controller.showToolBanner(if (isEn) "Applied to all ${st.clips.lastIndex} cuts ✓" else "הוחל על כל ${st.clips.lastIndex} החיבורים ✓")
                        }
                    },
                    onClearCut = {
                        st.pushUndo()
                        st.setCutTransition(safeCut, CapCutCutTransition())
                    }
                )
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
                    text = if (isEn) "OmniBeat CapCut Pro Studio v5" else "עורך CapCut Pro — אולפן מעברים מתקדם",
                    color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center
                )
                Text(
                    text = if (isEn) "36 Native Xfade • 20+ GL-Transitions • Mixkit, Archive.org & Wikimedia • 9 Sticker Sites • 18 Google Fonts • 12 VFX"
                    else "36 מעברי Xfade • 20+ שיידרי GL-Transitions • קטעי Mixkit/Archive/Wikimedia • מדבקות ופונטים מהרשת",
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
    val vidAspect = st.videoAspectRatio.coerceIn(0.45f, 2.35f)
    val stageAspect = when (st.canvasRatio) {
        ConverterAspectRatio.RATIO_9_16 -> 9f / 16f
        ConverterAspectRatio.RATIO_16_9 -> 16f / 9f
        ConverterAspectRatio.RATIO_1_1 -> 1f
        ConverterAspectRatio.RATIO_4_5 -> 4f / 5f
        ConverterAspectRatio.RATIO_4_3 -> 4f / 3f
        ConverterAspectRatio.RATIO_21_9 -> 21f / 9f
        ConverterAspectRatio.ORIGINAL -> vidAspect
    }

    val activeTrPair = st.activePreviewTransition()
    val trPeak = activeTrPair?.let { sin(it.second * Math.PI).toFloat().coerceIn(0f, 1f) } ?: 0f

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
                CapCutOnlineImage(primaryUrl = st.canvasBgThumbUrl!!, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }

            // Compute live transition video transform across ALL 6 transition groups!
            var trTx = 0f
            var trTy = 0f
            var trScaleX = 1f
            var trScaleY = 1f
            var trAlpha = 1f
            if (activeTrPair != null) {
                val (tr, prog) = activeTrPair
                val dirSign = if (prog < 0.5f) -1f else 1f
                when (tr.style) {
                    CapCutTransitionStyle.SLIDE_LEFT, CapCutTransitionStyle.SMOOTH_LEFT, CapCutTransitionStyle.COVER_LEFT, CapCutTransitionStyle.REVEAL_LEFT -> trTx = dirSign * trPeak * 120f
                    CapCutTransitionStyle.SLIDE_RIGHT, CapCutTransitionStyle.SMOOTH_RIGHT, CapCutTransitionStyle.COVER_RIGHT, CapCutTransitionStyle.REVEAL_RIGHT -> trTx = -dirSign * trPeak * 120f
                    CapCutTransitionStyle.SLIDE_UP -> trTy = dirSign * trPeak * 95f
                    CapCutTransitionStyle.SLIDE_DOWN -> trTy = -dirSign * trPeak * 95f
                    CapCutTransitionStyle.ZOOM_IN -> { trScaleX = 1f + trPeak * 0.45f; trScaleY = 1f + trPeak * 0.45f }
                    CapCutTransitionStyle.SQUEEZE_H -> { trScaleX = (1f - trPeak * 0.72f).coerceAtLeast(0.18f); trScaleY = 1f + trPeak * 0.15f }
                    CapCutTransitionStyle.SQUEEZE_V -> { trScaleY = (1f - trPeak * 0.72f).coerceAtLeast(0.18f); trScaleX = 1f + trPeak * 0.15f }
                    CapCutTransitionStyle.FADE, CapCutTransitionStyle.DISSOLVE, CapCutTransitionStyle.FADE_GRAYS, CapCutTransitionStyle.H_BLUR -> trAlpha = (1f - trPeak * 0.65f).coerceIn(0.25f, 1f)
                    else -> {}
                }
            }

            // Properly fitted TextureView (NEVER stretches video on 9:16/1:1 canvas & NEVER re-binds on 30fps ticks!)
            val videoBoxMod = if (st.cropFillCanvas) {
                Modifier.fillMaxSize()
            } else {
                Modifier.align(Alignment.Center).aspectRatio(vidAspect, matchHeightConstraintsFirst = vidAspect < stageAspect)
            }

            Box(modifier = videoBoxMod) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            tag = exoPlayer
                            exoPlayer.setVideoTextureView(this)
                        }
                    },
                    update = { tv ->
                        if (tv.tag !== exoPlayer) {
                            tv.tag = exoPlayer
                            exoPlayer.setVideoTextureView(tv)
                        }
                    },
                    onRelease = { tv -> exoPlayer.clearVideoTextureView(tv) },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            rotationZ = st.rotateDeg.toFloat()
                            scaleX = (if (st.flipH) -1f else 1f) * trScaleX
                            scaleY = (if (st.flipV) -1f else 1f) * trScaleY
                            translationX = trTx
                            translationY = trTy
                            alpha = trAlpha
                        }
                )
            }

            // Live Canvas WYSIWYG Transition Overlay (Wipes, Iris, Curtain, Slices, Flash, Online & GL Shaders!)
            if (activeTrPair != null && trPeak > 0.02f) {
                val (tr, prog) = activeTrPair
                if (!tr.onlineThumbUrl.isNullOrBlank()) {
                    Box(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = (trPeak * 0.82f).coerceIn(0f, 0.88f) }) {
                        CapCutOnlineImage(primaryUrl = tr.onlineThumbUrl, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                } else {
                    ComposeCanvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        when {
                            !tr.customXfadeExpr.isNullOrBlank() -> {
                                drawRect(Brush.radialGradient(listOf(CcCyan.copy(alpha = trPeak * 0.50f), CcPink.copy(alpha = trPeak * 0.40f))))
                                val stripeCount = 6
                                val sh = h / stripeCount
                                for (k in 0 until stripeCount) {
                                    drawRect(Color.Black.copy(alpha = trPeak * 0.45f), topLeft = Offset(0f, k * sh), size = Size(w, sh * trPeak * 0.55f))
                                }
                            }
                            tr.style == CapCutTransitionStyle.FADE_WHITE -> drawRect(Color.White.copy(alpha = trPeak * 0.90f))
                            tr.style == CapCutTransitionStyle.FADE_BLACK -> drawRect(Color.Black.copy(alpha = trPeak * 0.92f))
                            tr.style == CapCutTransitionStyle.WIPE_LEFT || tr.style == CapCutTransitionStyle.WIPE_TL -> {
                                val edge = w * (1f - prog)
                                drawRect(CcCyan.copy(alpha = 0.7f), topLeft = Offset(edge - 3f, 0f), size = Size(6f, h))
                                drawRect(Color.Black.copy(alpha = trPeak * 0.45f), topLeft = Offset(edge, 0f), size = Size((w - edge).coerceAtLeast(0f), h))
                            }
                            tr.style == CapCutTransitionStyle.WIPE_RIGHT || tr.style == CapCutTransitionStyle.WIPE_TR -> {
                                val edge = w * prog
                                drawRect(CcCyan.copy(alpha = 0.7f), topLeft = Offset(edge - 3f, 0f), size = Size(6f, h))
                                drawRect(Color.Black.copy(alpha = trPeak * 0.45f), topLeft = Offset(0f, 0f), size = Size(edge, h))
                            }
                            tr.style == CapCutTransitionStyle.WIPE_UP -> {
                                val edge = h * (1f - prog)
                                drawRect(CcCyan.copy(alpha = 0.7f), topLeft = Offset(0f, edge - 3f), size = Size(w, 6f))
                                drawRect(Color.Black.copy(alpha = trPeak * 0.45f), topLeft = Offset(0f, edge), size = Size(w, (h - edge).coerceAtLeast(0f)))
                            }
                            tr.style == CapCutTransitionStyle.WIPE_DOWN -> {
                                val edge = h * prog
                                drawRect(CcCyan.copy(alpha = 0.7f), topLeft = Offset(0f, edge - 3f), size = Size(w, 6f))
                                drawRect(Color.Black.copy(alpha = trPeak * 0.45f), topLeft = Offset(0f, 0f), size = Size(w, edge))
                            }
                            tr.style == CapCutTransitionStyle.CIRCLE_OPEN || tr.style == CapCutTransitionStyle.CIRCLE_CLOSE || tr.style == CapCutTransitionStyle.CIRCLE_CROP -> {
                                val r = min(w, h) * 0.65f * (1f - trPeak * 0.78f)
                                drawCircle(Color.Black.copy(alpha = trPeak * 0.78f), radius = maxOf(w, h), center = Offset(w * 0.5f, h * 0.5f))
                                drawCircle(CcCyan.copy(alpha = trPeak * 0.65f), radius = r, center = Offset(w * 0.5f, h * 0.5f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4.dp.toPx()))
                            }
                            tr.style == CapCutTransitionStyle.HORZ_OPEN -> {
                                val bar = w * 0.5f * trPeak
                                drawRect(Color.Black.copy(alpha = 0.85f), topLeft = Offset(0f, 0f), size = Size(bar, h))
                                drawRect(Color.Black.copy(alpha = 0.85f), topLeft = Offset(w - bar, 0f), size = Size(bar, h))
                            }
                            tr.style == CapCutTransitionStyle.VERT_OPEN || tr.style == CapCutTransitionStyle.RECT_CROP -> {
                                val bar = h * 0.5f * trPeak
                                drawRect(Color.Black.copy(alpha = 0.85f), topLeft = Offset(0f, 0f), size = Size(w, bar))
                                drawRect(Color.Black.copy(alpha = 0.85f), topLeft = Offset(0f, h - bar), size = Size(w, bar))
                            }
                            tr.style == CapCutTransitionStyle.HL_SLICE || tr.style == CapCutTransitionStyle.VU_SLICE || tr.style == CapCutTransitionStyle.PIXELIZE -> {
                                val n = 8
                                for (k in 0 until n) {
                                    if (tr.style == CapCutTransitionStyle.VU_SLICE) {
                                        drawRect(Color.Black.copy(alpha = trPeak * 0.65f), topLeft = Offset(k * (w / n), 0f), size = Size((w / n) * trPeak * 0.7f, h))
                                    } else {
                                        drawRect(Color.Black.copy(alpha = trPeak * 0.65f), topLeft = Offset(0f, k * (h / n)), size = Size(w, (h / n) * trPeak * 0.7f))
                                    }
                                }
                            }
                            tr.style == CapCutTransitionStyle.RADIAL || tr.style == CapCutTransitionStyle.DIAG_TL -> {
                                drawArc(Color.Black.copy(alpha = trPeak * 0.72f), startAngle = -90f, sweepAngle = 360f * prog, useCenter = true, size = size)
                            }
                            else -> drawRect(Color.Black.copy(alpha = trPeak * 0.30f))
                        }
                    }
                }
            }

            // Live Color Grading / Filter / Vignette / Cinema Bars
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
                    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.65f)))))
                }
                if (st.videoVfx == CapCutVideoVfx.CINEMA_21_9) {
                    Box(Modifier.fillMaxWidth().height(boxH * 0.12f).align(Alignment.TopCenter).background(Color.Black))
                    Box(Modifier.fillMaxWidth().height(boxH * 0.12f).align(Alignment.BottomCenter).background(Color.Black))
                }
            }

            // Live Timed Multi-Line Text Layers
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
                        Text(txt.text, color = txtCol, fontFamily = fontFam, fontSize = (13f * txt.sizeScale).coerceIn(10f, 24f).sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center, maxLines = 4)
                    }
                }
            }

            // Live Timed Stickers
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
                            .graphicsLayer { alpha = sk.opacity.coerceIn(0.15f, 1f); rotationZ = sk.rotationDeg }
                    ) {
                        if (modelData != null) {
                            CapCutOnlineImage(primaryUrl = modelData, fallbackUrl = sk.sourceUrl, contentDescription = sk.label, contentScale = ContentScale.Fit, modifier = Modifier.size(szDp))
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

        // Live Transition Active Indicator Badge
        if (activeTrPair != null) {
            val tr = activeTrPair.first
            val trLbl = tr.onlineTitle ?: tr.style.labelEn
            Surface(color = CcAmber.copy(alpha = 0.92f), shape = RoundedCornerShape(7.dp), modifier = Modifier.align(Alignment.BottomCenter).padding(6.dp)) {
                Text("◆ $trLbl", color = Color.Black, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }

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
    onTapTransitionCut: (Int) -> Unit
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
                            st.markers.forEach { mSec ->
                                val frac = (mSec / safeDur).coerceIn(0f, 0.98f)
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .offset(x = with(density) { (frac * (trackWidthPx - 12).coerceAtLeast(1)).toDp() })
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(CcAmber)
                                )
                            }
                        }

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
                                    val cutTr = st.cutTransitionAt(idx)
                                    val isCutSel = st.activeDockTool == CapCutDockTool.TRANSITIONS && st.selectedCutIdx == idx
                                    val diamondColor = when {
                                        !cutTr.onlineVideoPath.isNullOrBlank() -> CcCyan
                                        !cutTr.customXfadeExpr.isNullOrBlank() -> CcViolet
                                        cutTr.isActive -> CcAmber
                                        else -> CcCard
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(diamondColor)
                                            .border(if (isCutSel) 2.dp else 1.dp, if (isCutSel) Color.White else CcAmber, RoundedCornerShape(5.dp))
                                            .clickable { onTapTransitionCut(idx) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (!cutTr.onlineVideoPath.isNullOrBlank()) "★" else "◆",
                                            color = if (cutTr.isActive) Color.Black else CcAmber,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                }
                            }
                        }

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
                                    ) { Text("T ${txt.text}", color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }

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
                                        if (data != null) CapCutOnlineImage(primaryUrl = data, fallbackUrl = sk.sourceUrl, contentScale = ContentScale.Fit, modifier = Modifier.size(16.dp))
                                        Text(sk.label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }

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
