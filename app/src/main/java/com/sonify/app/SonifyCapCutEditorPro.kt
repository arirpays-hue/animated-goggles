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
import androidx.compose.ui.graphics.vector.ImageVector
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// =========================================================================
// SONIFY CAPCUT PRO STUDIO (UPGRADED EDITION)
// • Fixed white-frames-bar playhead bug (Canvas needle + tiled filmstrip)
// • Timeline zoom (1x / 2x / 4x) + 5 stacked tracks (Video, Text, Stickers, BGM, SFX)
// • Real live online asset fetching per category:
//   - Stickers: Emoji Family (3D Fluent/Flat/Noto/Twemoji/OpenMoji), DiceBear, Imgflip, Wikimedia
//   - SFX & Music: Openverse CC0 (Freesound) + Internet Archive fallback + live preview
//   - Fonts: Google Fonts CSS -> cached TTF/OTF (full Hebrew RTL support!)
//   - Canvas Backgrounds: Lorem Picsum + Wikimedia Commons + Openverse Images
// =========================================================================

private val CcBg = Color(0xFF06090F)
private val CcSurface = Color(0xFF0D131F)
private val CcCard = Color(0xFF141D2D)
private val CcBorder = Color(0xFF25324A)
private val CcCyan = Color(0xFF00E5FF)
private val CcEmerald = Color(0xFF22C55E)
private val CcPink = Color(0xFFFF2E93)
private val CcViolet = Color(0xFFA855F7)
private val CcAmber = Color(0xFFFFB020)
private val CcRed = Color(0xFFFF3B30)

enum class CapCutDockTool(val labelHe: String, val labelEn: String) {
    EDIT("עריכה", "Edit"),
    AUDIO("אודיו", "Audio"),
    SFX("אפקטי קול", "SFX"),
    TEXT("טקסט", "Text"),
    OVERLAY("מדבקות", "Stickers"),
    FILTERS("פילטרים", "Filters"),
    ADJUST("התאמה", "Adjust"),
    CANVAS("קנבס", "Canvas"),
    TRANSITIONS("מעברים", "Transitions")
}

enum class CapCutTransitionStyle(val labelHe: String, val labelEn: String, val ffmpegName: String?) {
    NONE("ללא", "None", null),
    FADE("Fade חלק", "Fade", "fade"),
    DISSOLVE("מיזוג", "Dissolve", "dissolve"),
    WIPE_LEFT("מחיקה שמאלה", "Wipe Left", "wipeleft"),
    SLIDE_UP("החלקה למעלה", "Slide Up", "slideup"),
    CIRCLE_OPEN("פתיחת עיגול", "Circle Open", "circleopen"),
    SMOOTH_LEFT("מעבר רך", "Smooth", "smoothleft"),
    WIPE_RIGHT("מחיקה ימינה", "Wipe Right", "wiperight"),
    SLIDE_LEFT("החלקה שמאלה", "Slide Left", "slideleft")
}

enum class CapCutTextStyle(val labelHe: String, val labelEn: String) {
    CLEAN_SHADOW("נקי עם צל", "Clean Shadow"),
    DARK_PILL("רקע כהה מעוגל", "Dark Pill"),
    NEON_GLOW("זוהר ניאון", "Neon Glow"),
    YELLOW_SUB("כתובית צהובה", "Cinema Sub"),
    BOLD_MEME("כותרת מם עבה", "Bold Outline"),
    GRADIENT_BADGE("תגית גרדיאנט", "Gradient Badge")
}

enum class CapCutTextAnimation(val labelHe: String, val labelEn: String) {
    NONE("קבוע", "Static"),
    FADE("דהייה", "Fade"),
    SLIDE_UP("עלייה", "Slide Up")
}

enum class CapCutOverlayPosition(val labelHe: String, val labelEn: String, val yFrac: Float) {
    TOP("למעלה", "Top", 0.16f),
    CENTER("מרכז", "Center", 0.50f),
    BOTTOM("למטה", "Bottom", 0.84f)
}

data class CapCutClipSegment(
    val id: String,
    val sourceStartSec: Float,
    val sourceEndSec: Float,
    val speed: Float = 1.0f,
    val reverse: Boolean = false,
    val volume: Float = 1.0f,
    val muted: Boolean = false
) {
    val effectiveDurationSec: Float
        get() = ((sourceEndSec - sourceStartSec).coerceAtLeast(0.15f) / speed.coerceIn(0.25f, 4.0f))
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
    val animation: CapCutTextAnimation = CapCutTextAnimation.NONE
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
    val yOffsetFrac: Float = 0f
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
    val vignette: Boolean = false
) {
    val isModified: Boolean
        get() = abs(brightness) > 0.02f || abs(contrast - 1f) > 0.03f ||
            abs(saturation - 1f) > 0.03f || sharpness > 0.05f || vignette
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
    val canvasBgColorArgb: Int = AndroidColor.BLACK
)

private data class CapCutUndoSnap(
    val clips: List<CapCutClipSegment>,
    val texts: List<CapCutTextOverlay>,
    val stickers: List<CapCutStickerOverlay>,
    val sfx: List<CapCutSfxEvent>,
    val selectedClipIdx: Int
)

private data class OverlayRenderEntry(
    val inputIndex: Int,
    val startSec: Float,
    val endSec: Float,
    val animation: CapCutTextAnimation = CapCutTextAnimation.NONE,
    val isLooped: Boolean = false
)

// =========================================================================
// 1. מנוע הרינדור המלא של פרויקט CapCut ב-FFmpeg 8.1 JNI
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
        val outName = "${base}_CAPCUT_${cfg.exportHeightPx}p.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) {
                return@launchProToolTask Pair(false, "עורך CapCut דורש מנוע FFmpeg פעיל")
            }
            val inFile = ctrl.copyToolUri(item.uri, "cc_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת קובץ הווידאו")
            val bgMusicFile = cfg.bgMusicUri?.let {
                ctrl.copyToolUri(it, "cc_bgm_${System.currentTimeMillis()}.bin")
            }
            val outFile = File(ctrl.tempWorkDir, "cc_out_${System.currentTimeMillis()}.mp4")
            val tempPngs = mutableListOf<File>()

            try {
                val (outW, outH) = resolveTargetDimensions(item, cfg)
                val hasOrigAudio = !cfg.muteOriginalAudio && MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val hasBgMusic = bgMusicFile != null && bgMusicFile.exists()
                val validSfx = cfg.sfxEvents.filter { File(it.localFilePath).exists() }.take(8)
                val clips = cfg.clips
                val minClipDur = clips.minOfOrNull { it.effectiveDurationSec } ?: 1f
                val useXfade = cfg.transition.ffmpegName != null && clips.size in 2..10 && minClipDur > 0.6f
                val safeTransSec = if (useXfade) cfg.transitionSec.coerceIn(0.2f, (minClipDur * 0.36f).coerceAtMost(1.5f)) else 0f
                val totalProjSec = (clips.sumOf { it.effectiveDurationSec.toDouble() }.toFloat() - safeTransSec * (clips.size - 1)).coerceAtLeast(0.4f)
                val totalDurStr = String.format(Locale.US, "%.3f", totalProjSec)
                val expectedMs = (totalProjSec * 1000f).toLong().coerceAtLeast(1000L)

                val args = mutableListOf("-y", "-i", inFile.absolutePath)
                var nextInputIdx = 1

                val bgMusicInputIdx = if (hasBgMusic && bgMusicFile != null) {
                    args.addAll(listOf("-stream_loop", "-1", "-i", bgMusicFile.absolutePath))
                    nextInputIdx++
                } else -1

                val bgImgFile = cfg.canvasBgImagePath?.let { File(it) }?.takeIf { it.exists() }
                val bgImgInputIdx = if (cfg.canvasRatio != ConverterAspectRatio.ORIGINAL && bgImgFile != null) {
                    args.addAll(listOf("-loop", "1", "-t", totalDurStr, "-i", bgImgFile.absolutePath))
                    nextInputIdx++
                } else -1

                val sfxInputIndices = mutableListOf<Pair<Int, CapCutSfxEvent>>()
                validSfx.forEach { sfx ->
                    args.addAll(listOf("-i", sfx.localFilePath))
                    sfxInputIndices.add(nextInputIdx to sfx)
                    nextInputIdx++
                }

                val overlayEntries = mutableListOf<OverlayRenderEntry>()
                cfg.textOverlays.take(10).forEachIndexed { idx, txt ->
                    if (txt.text.isNotBlank() && txt.endSec > txt.startSec + 0.1f) {
                        val png = File(ctrl.tempWorkDir, "cc_txt_${idx}_${System.currentTimeMillis()}.png")
                        if (renderTextLayerPng(png, outW, outH, txt)) {
                            tempPngs.add(png)
                            val needLoop = txt.animation == CapCutTextAnimation.FADE
                            if (needLoop) {
                                args.addAll(listOf("-loop", "1", "-t", totalDurStr, "-i", png.absolutePath))
                            } else {
                                args.addAll(listOf("-i", png.absolutePath))
                            }
                            overlayEntries.add(OverlayRenderEntry(nextInputIdx, txt.startSec, txt.endSec, txt.animation, needLoop))
                            nextInputIdx++
                        }
                    }
                }

                cfg.stickerOverlays.take(10).forEachIndexed { idx, st ->
                    if (st.endSec > st.startSec + 0.1f) {
                        val png = File(ctrl.tempWorkDir, "cc_stk_${idx}_${System.currentTimeMillis()}.png")
                        if (renderStickerLayerPng(ctrl.appContext, png, outW, outH, st)) {
                            tempPngs.add(png)
                            args.addAll(listOf("-i", png.absolutePath))
                            overlayEntries.add(OverlayRenderEntry(nextInputIdx, st.startSec, st.endSec))
                            nextInputIdx++
                        }
                    }
                }

                var finalVPad: String
                var finalAPad: String? = null
                val fc = buildString {
                    clips.forEachIndexed { i, clip ->
                        val stS = String.format(Locale.US, "%.3f", clip.sourceStartSec)
                        val enS = String.format(Locale.US, "%.3f", clip.sourceEndSec)
                        val spd = clip.speed.coerceIn(0.25f, 4.0f)
                        append("[0:v]trim=start=$stS:end=$enS,setpts=PTS-STARTPTS")
                        if (abs(spd - 1f) > 0.02f) {
                            append(",setpts=${String.format(Locale.US, "%.4f", 1.0 / spd.toDouble())}*PTS")
                        }
                        if (clip.reverse) append(",reverse")
                        append(",fps=${cfg.exportFps},format=yuv420p[vc$i];")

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

                    when {
                        bgImgInputIdx >= 0 -> {
                            append("[$bgImgInputIdx:v]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,fps=${cfg.exportFps},format=yuv420p[bgImg];")
                            append("${curV}scale=$outW:$outH:force_original_aspect_ratio=decrease[fgs];")
                            append("[bgImg][fgs]overlay=(W-w)/2:(H-h)/2:shortest=1[canV];")
                        }
                        cfg.canvasRatio != ConverterAspectRatio.ORIGINAL && cfg.blurBackgroundFill -> {
                            append("${curV}split[bg][fg];[bg]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,boxblur=20:5[bgb];[fg]scale=$outW:$outH:force_original_aspect_ratio=decrease[fgs];[bgb][fgs]overlay=(W-w)/2:(H-h)/2[canV];")
                        }
                        else -> {
                            val hexCol = String.format(Locale.US, "0x%06X", 0xFFFFFF and cfg.canvasBgColorArgb)
                            append("${curV}scale=$outW:$outH:force_original_aspect_ratio=decrease,pad=$outW:$outH:(ow-iw)/2:(oh-ih)/2:$hexCol[canV];")
                        }
                    }
                    curV = "[canV]"

                    val gradeParts = mutableListOf<String>()
                    cfg.colorFilter.vfExpr?.let { gradeParts.add(it) }
                    if (cfg.adjust.isModified) {
                        gradeParts.add(
                            "eq=brightness=${String.format(Locale.US, "%.2f", cfg.adjust.brightness)}:contrast=${String.format(Locale.US, "%.2f", cfg.adjust.contrast)}:saturation=${String.format(Locale.US, "%.2f", cfg.adjust.saturation)}"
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

                    overlayEntries.forEachIndexed { idx, entry ->
                        val nextPad = "[ov$idx]"
                        val sVal = entry.startSec.coerceIn(0f, totalProjSec)
                        val eVal = entry.endSec.coerceIn(sVal + 0.1f, totalProjSec + 0.2f)
                        val sStr = String.format(Locale.US, "%.2f", sVal)
                        val eStr = String.format(Locale.US, "%.2f", eVal)
                        when {
                            entry.animation == CapCutTextAnimation.FADE && entry.isLooped -> {
                                val fadeDur = min(0.32f, (eVal - sVal) * 0.35f)
                                val fdStr = String.format(Locale.US, "%.2f", fadeDur)
                                val foStStr = String.format(Locale.US, "%.2f", (eVal - fadeDur).coerceAtLeast(sVal))
                                append("[${entry.inputIndex}:v]format=rgba,fade=t=in:st=$sStr:d=$fdStr:alpha=1,fade=t=out:st=$foStStr:d=$fdStr:alpha=1[ovsrc$idx];")
                                append("${curV}[ovsrc$idx]overlay=0:0:enable='between(t,$sStr,$eStr)':shortest=1$nextPad;")
                            }
                            entry.animation == CapCutTextAnimation.SLIDE_UP -> {
                                append("${curV}[${entry.inputIndex}:v]overlay=0:'if(lt(t-$sStr,0.35),(1-(t-$sStr)/0.35)*90,0)':enable='between(t,$sStr,$eStr)'$nextPad;")
                            }
                            else -> {
                                append("${curV}[${entry.inputIndex}:v]overlay=0:0:enable='between(t,$sStr,$eStr)'$nextPad;")
                            }
                        }
                        curV = nextPad
                    }
                    finalVPad = curV

                    if (hasOrigAudio || hasBgMusic || sfxInputIndices.isNotEmpty()) {
                        val mixInputs = mutableListOf<String>()
                        when {
                            hasOrigAudio && hasBgMusic -> {
                                val mv = String.format(Locale.US, "%.2f", cfg.bgMusicVolume.coerceIn(0.05f, 2.5f))
                                append("[$bgMusicInputIdx:a]atrim=0:$totalDurStr,asetpts=PTS-STARTPTS,volume=$mv,aformat=sample_rates=44100:channel_layouts=stereo[bgmA];")
                                mixInputs.add("[stA]")
                                mixInputs.add("[bgmA]")
                            }
                            hasBgMusic -> {
                                val mv = String.format(Locale.US, "%.2f", cfg.bgMusicVolume.coerceIn(0.05f, 2.5f))
                                append("[$bgMusicInputIdx:a]atrim=0:$totalDurStr,asetpts=PTS-STARTPTS,volume=$mv,aformat=sample_rates=44100:channel_layouts=stereo[bgmA];")
                                mixInputs.add("[bgmA]")
                            }
                            hasOrigAudio -> mixInputs.add("[stA]")
                            else -> {
                                append("anullsrc=r=44100:cl=stereo:d=$totalDurStr[silBase];")
                                mixInputs.add("[silBase]")
                            }
                        }

                        sfxInputIndices.forEachIndexed { k, (inIdx, sfx) ->
                            val delayMs = (sfx.startSec.coerceIn(0f, totalProjSec) * 1000f).roundToInt()
                            val volStr = String.format(Locale.US, "%.2f", sfx.volume.coerceIn(0.1f, 2.0f))
                            append("[$inIdx:a]aformat=sample_rates=44100:channel_layouts=stereo,volume=$volStr,adelay=$delayMs|$delayMs[sfx$k];")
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
                if (finalAPad != null) {
                    args.addAll(listOf("-map", finalAPad, "-c:a", "aac", "-b:a", "192k"))
                } else {
                    args.add("-an")
                }
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))

                val (ok, err) = ConverterFfmpegRuntime.executeWithProgress(
                    context = ctrl.appContext,
                    args = args,
                    expectedDurationMs = expectedMs,
                    onProcessCreated = { ctrl.registerActiveProcess(it) },
                    onSessionCreated = { ctrl.registerActiveFfmpegSession(it) },
                    onProgress = { f, spd, eta -> ctrl.reportToolProgress(0, 1, outName, f, spd, eta) }
                )

                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", isVideo = true, isImage = false, formatLabel = "CAPCUT MP4")
                    Pair(saved != null, if (saved != null) "פרויקט CapCut נשמר: ${saved.savedLocation}" else "שגיאה בשמירת הפרויקט")
                } else {
                    Pair(false, err)
                }
            } finally {
                inFile.delete()
                bgMusicFile?.delete()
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
                val h = min(maxH, 1080)
                (h * aspect).roundToInt() to h
            } else {
                val w = min(maxH, 1080)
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
        val evenW = (baseW.coerceIn(320, 1920) / 2) * 2
        val evenH = (baseH.coerceIn(320, 1920) / 2) * 2
        return evenW to evenH
    }

    private fun renderTextLayerPng(dest: File, w: Int, h: Int, layer: CapCutTextOverlay): Boolean {
        val text = layer.text.trim()
        if (text.isBlank()) return false
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val customTf = CapCutOnlineAssetRepo.getCachedTypeface(layer.fontFilePath)
            ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val baseSize = (min(w, h) * 0.068f * layer.sizeScale.coerceIn(0.6f, 2.0f)).coerceIn(24f, 120f)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = baseSize
            textAlign = Paint.Align.CENTER
            typeface = customTf
            color = if (layer.style == CapCutTextStyle.YELLOW_SUB) AndroidColor.rgb(255, 224, 52) else layer.textColorArgb
        }
        val safeTxt = text.take(48)
        while (textPaint.measureText(safeTxt) > w * 0.86f && textPaint.textSize > 22f) {
            textPaint.textSize *= 0.92f
        }
        val cx = w * 0.5f
        val cy = h * layer.position.yFrac
        val tw = textPaint.measureText(safeTxt)
        val fm = textPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val baseline = cy - (fm.ascent + fm.descent) * 0.5f

        when (layer.style) {
            CapCutTextStyle.DARK_PILL -> {
                val padX = textPaint.textSize * 0.65f
                val padY = textPaint.textSize * 0.32f
                val pill = RectF(cx - tw / 2f - padX, cy - textH / 2f - padY, cx + tw / 2f + padX, cy + textH / 2f + padY)
                c.drawRoundRect(pill, 24f, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.argb(198, 8, 12, 22) })
                c.drawText(safeTxt, cx, baseline, textPaint)
            }
            CapCutTextStyle.GRADIENT_BADGE -> {
                val padX = textPaint.textSize * 0.72f
                val padY = textPaint.textSize * 0.36f
                val pill = RectF(cx - tw / 2f - padX, cy - textH / 2f - padY, cx + tw / 2f + padX, cy + textH / 2f + padY)
                val gp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        pill.left, pill.top, pill.right, pill.bottom,
                        AndroidColor.rgb(0, 198, 255), AndroidColor.rgb(255, 46, 147),
                        Shader.TileMode.CLAMP
                    )
                }
                c.drawRoundRect(pill, 28f, 28f, gp)
                c.drawText(safeTxt, cx, baseline, textPaint)
            }
            CapCutTextStyle.NEON_GLOW -> {
                textPaint.setShadowLayer(18f, 0f, 0f, AndroidColor.rgb(0, 229, 255))
                c.drawText(safeTxt, cx, baseline, textPaint)
                textPaint.setShadowLayer(6f, 0f, 0f, AndroidColor.rgb(255, 46, 147))
                c.drawText(safeTxt, cx, baseline, textPaint)
            }
            CapCutTextStyle.BOLD_MEME, CapCutTextStyle.YELLOW_SUB -> {
                val strokeP = Paint(textPaint).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = textPaint.textSize * 0.14f
                    color = AndroidColor.BLACK
                }
                c.drawText(safeTxt, cx, baseline, strokeP)
                c.drawText(safeTxt, cx, baseline, textPaint)
            }
            CapCutTextStyle.CLEAN_SHADOW -> {
                textPaint.setShadowLayer(10f, 3f, 4f, AndroidColor.argb(230, 0, 0, 0))
                c.drawText(safeTxt, cx, baseline, textPaint)
            }
        }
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

        val localBmp = st.localFilePath?.let { path ->
            runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
        }
        val uriBmp = if (localBmp == null && st.imageUri != null) {
            runCatching { context.contentResolver.openInputStream(st.imageUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
        } else null

        val src = localBmp ?: uriBmp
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
        FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return true
    }
}

// =========================================================================
// 2. מסך העריכה המתקדם בסגנון CapCut Pro (Full Multi-Track + Online Assets)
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
    var sourceDurationSec by remember(activeItem.uri) { mutableFloatStateOf(initDurSec) }
    var clips by remember(activeItem.uri) { mutableStateOf(listOf(CapCutClipSegment("c_0", 0f, initDurSec))) }
    var selectedClipIdx by remember(activeItem.uri) { mutableIntStateOf(0) }
    var textOverlays by remember(activeItem.uri) { mutableStateOf<List<CapCutTextOverlay>>(emptyList()) }
    var selectedTextId by remember(activeItem.uri) { mutableStateOf<String?>(null) }
    var stickerOverlays by remember(activeItem.uri) { mutableStateOf<List<CapCutStickerOverlay>>(emptyList()) }
    var selectedStickerId by remember(activeItem.uri) { mutableStateOf<String?>(null) }
    var sfxEvents by remember(activeItem.uri) { mutableStateOf<List<CapCutSfxEvent>>(emptyList()) }

    var transition by remember(activeItem.uri) { mutableStateOf(CapCutTransitionStyle.NONE) }
    var transitionSec by remember(activeItem.uri) { mutableFloatStateOf(0.5f) }
    var colorFilter by remember(activeItem.uri) { mutableStateOf(ConverterVideoColorFx.NONE) }
    var adjust by remember(activeItem.uri) { mutableStateOf(CapCutColorAdjust()) }
    var canvasRatio by remember(activeItem.uri) { mutableStateOf(ConverterAspectRatio.ORIGINAL) }
    var blurBgFill by remember(activeItem.uri) { mutableStateOf(true) }
    var canvasBgImagePath by remember(activeItem.uri) { mutableStateOf<String?>(null) }
    var canvasBgThumbUrl by remember(activeItem.uri) { mutableStateOf<String?>(null) }
    var canvasBgColorArgb by remember(activeItem.uri) { mutableIntStateOf(AndroidColor.BLACK) }
    var rotateDeg by remember(activeItem.uri) { mutableIntStateOf(0) }
    var flipH by remember(activeItem.uri) { mutableStateOf(false) }
    var flipV by remember(activeItem.uri) { mutableStateOf(false) }

    var bgMusicUri by remember(activeItem.uri) { mutableStateOf<Uri?>(null) }
    var bgMusicName by remember(activeItem.uri) { mutableStateOf("") }
    var bgMusicVol by remember(activeItem.uri) { mutableFloatStateOf(0.75f) }
    var origAudioVol by remember(activeItem.uri) { mutableFloatStateOf(1.0f) }
    var muteOrigAudio by remember(activeItem.uri) { mutableStateOf(false) }
    var fadeInSec by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var fadeOutSec by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var normalizeLufs by remember(activeItem.uri) { mutableStateOf(false) }

    var exportHeightPx by remember(activeItem.uri) { mutableIntStateOf(1080) }
    var exportFps by remember(activeItem.uri) { mutableIntStateOf(30) }
    var timelineZoom by remember(activeItem.uri) { mutableFloatStateOf(1f) }
    var activeDockTool by remember(activeItem.uri) { mutableStateOf(CapCutDockTool.EDIT) }
    var showVideoToAudioSheet by remember(activeItem.uri) { mutableStateOf(false) }

    var undoStack by remember(activeItem.uri) { mutableStateOf<List<CapCutUndoSnap>>(emptyList()) }
    var redoStack by remember(activeItem.uri) { mutableStateOf<List<CapCutUndoSnap>>(emptyList()) }

    fun pushUndo() {
        val snap = CapCutUndoSnap(clips, textOverlays, stickerOverlays, sfxEvents, selectedClipIdx)
        if (undoStack.lastOrNull() != snap) {
            undoStack = (undoStack + snap).takeLast(25)
            redoStack = emptyList()
        }
    }

    fun doUndo() {
        val prev = undoStack.lastOrNull() ?: return
        redoStack = (redoStack + CapCutUndoSnap(clips, textOverlays, stickerOverlays, sfxEvents, selectedClipIdx)).takeLast(25)
        undoStack = undoStack.dropLast(1)
        clips = prev.clips; textOverlays = prev.texts; stickerOverlays = prev.stickers; sfxEvents = prev.sfx
        selectedClipIdx = prev.selectedClipIdx.coerceIn(0, (prev.clips.size - 1).coerceAtLeast(0))
    }

    fun doRedo() {
        val next = redoStack.lastOrNull() ?: return
        undoStack = (undoStack + CapCutUndoSnap(clips, textOverlays, stickerOverlays, sfxEvents, selectedClipIdx)).takeLast(25)
        redoStack = redoStack.dropLast(1)
        clips = next.clips; textOverlays = next.texts; stickerOverlays = next.stickers; sfxEvents = next.sfx
        selectedClipIdx = next.selectedClipIdx.coerceIn(0, (next.clips.size - 1).coerceAtLeast(0))
    }

    var previewingAudioUrl by remember { mutableStateOf<String?>(null) }
    val audioAuditionPlayer = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(audioAuditionPlayer) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) previewingAudioUrl = null
            }
        }
        audioAuditionPlayer.addListener(l)
        onDispose {
            audioAuditionPlayer.removeListener(l)
            audioAuditionPlayer.release()
        }
    }

    fun toggleAuditionAudio(url: String) {
        if (previewingAudioUrl == url && audioAuditionPlayer.isPlaying) {
            audioAuditionPlayer.pause()
            previewingAudioUrl = null
        } else {
            runCatching {
                audioAuditionPlayer.setMediaItem(MediaItem.fromUri(url))
                audioAuditionPlayer.prepare()
                audioAuditionPlayer.play()
                previewingAudioUrl = url
            }
        }
    }

    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            bgMusicUri = uri
            bgMusicName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Music Track"
        }
    }

    val stickerImgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pushUndo()
            val total = clips.sumOf { it.effectiveDurationSec.toDouble() }.toFloat().coerceAtLeast(1f)
            val newId = "stk_${System.currentTimeMillis()}"
            stickerOverlays = stickerOverlays + CapCutStickerOverlay(
                id = newId,
                label = "PiP",
                imageUri = uri,
                startSec = 0f,
                endSec = min(5f, total)
            )
            selectedStickerId = newId
        }
    }

    val totalTimelineSec = remember(clips) {
        clips.sumOf { it.effectiveDurationSec.toDouble() }.toFloat().coerceAtLeast(0.5f)
    }
    var playheadSec by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var isPlaying by remember(activeItem.uri) { mutableStateOf(false) }

    fun mapTimelineToSource(tSec: Float): Pair<Int, Float> {
        var acc = 0f
        clips.forEachIndexed { idx, clip ->
            val d = clip.effectiveDurationSec
            if (tSec <= acc + d || idx == clips.lastIndex) {
                val localT = (tSec - acc).coerceIn(0f, d)
                val srcT = (clip.sourceStartSec + localT * clip.speed).coerceIn(clip.sourceStartSec, clip.sourceEndSec)
                return idx to srcT
            }
            acc += d
        }
        return 0 to tSec.coerceIn(0f, sourceDurationSec)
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
                if (dMs > 300L) {
                    val dSec = dMs / 1000f
                    if (abs(dSec - sourceDurationSec) > 0.35f) {
                        sourceDurationSec = dSec
                        if (clips.size == 1 && clips[0].sourceStartSec == 0f) {
                            clips = listOf(clips[0].copy(sourceEndSec = dSec))
                        }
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

    val activeClip = clips.getOrNull(selectedClipIdx) ?: clips.first()
    LaunchedEffect(exoPlayer, muteOrigAudio, origAudioVol, activeClip.speed, activeClip.muted) {
        exoPlayer.volume = if (muteOrigAudio || activeClip.muted) 0f else origAudioVol.coerceIn(0f, 1f)
        exoPlayer.playbackParameters = PlaybackParameters(activeClip.speed.coerceIn(0.5f, 2.0f))
    }

    LaunchedEffect(exoPlayer, isPlaying, clips) {
        while (isPlaying) {
            val curSrc = exoPlayer.currentPosition.coerceAtLeast(0L) / 1000f
            var acc = 0f
            var mapped = playheadSec
            var foundIdx = -1
            for (i in clips.indices) {
                val c = clips[i]
                if (curSrc in (c.sourceStartSec - 0.08f)..(c.sourceEndSec + 0.08f)) {
                    foundIdx = i
                    mapped = acc + ((curSrc - c.sourceStartSec).coerceAtLeast(0f) / c.speed.coerceIn(0.25f, 4f))
                    break
                }
                acc += c.effectiveDurationSec
            }
            playheadSec = mapped.coerceIn(0f, totalTimelineSec)
            if (foundIdx >= 0) {
                val c = clips[foundIdx]
                if (curSrc >= c.sourceEndSec - 0.05f) {
                    if (foundIdx + 1 < clips.size) {
                        exoPlayer.seekTo((clips[foundIdx + 1].sourceStartSec * 1000f).toLong())
                    } else {
                        exoPlayer.pause()
                        exoPlayer.seekTo((clips.first().sourceStartSec * 1000f).toLong())
                        playheadSec = 0f
                    }
                }
            }
            delay(33L)
        }
    }

    fun scrubTimeline(targetTimelineSec: Float) {
        val clamped = targetTimelineSec.coerceIn(0f, totalTimelineSec)
        playheadSec = clamped
        val (ci, srcT) = mapTimelineToSource(clamped)
        selectedClipIdx = ci
        exoPlayer.seekTo((srcT * 1000f).toLong())
    }

    fun togglePlay() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            if (playheadSec >= totalTimelineSec - 0.08f) scrubTimeline(0f)
            exoPlayer.play()
        }
    }

    fun splitClipAtPlayhead() {
        val (ci, srcT) = mapTimelineToSource(playheadSec)
        val c = clips.getOrNull(ci) ?: return
        if (srcT <= c.sourceStartSec + 0.25f || srcT >= c.sourceEndSec - 0.25f) {
            controller.showToolBanner(if (isEn) "Move playhead inside the clip to split" else "הזז את הסמן לתוך הקטע כדי לפצל")
            return
        }
        pushUndo()
        val firstHalf = c.copy(id = "${c.id}_a_${System.nanoTime()}", sourceEndSec = srcT)
        val secondHalf = c.copy(id = "${c.id}_b_${System.nanoTime()}", sourceStartSec = srcT)
        val mutable = clips.toMutableList()
        mutable[ci] = firstHalf
        mutable.add(ci + 1, secondHalf)
        clips = mutable
        selectedClipIdx = ci + 1
    }

    val preview = ui.timelinePreview?.takeIf { it.uriString == activeItem.uri.toString() }

    Column(modifier = Modifier.fillMaxSize().background(CcBg)) {
        CapCutTopBar(
            fileName = activeItem.displayName,
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty(),
            exportHeightPx = exportHeightPx,
            exportFps = exportFps,
            isRunning = ui.isRunning && clips.isNotEmpty(),
            isEn = isEn,
            onPickMedia = onPickMedia,
            onUndo = { doUndo() },
            onRedo = { doRedo() },
            onCycleResolution = {
                exportHeightPx = when (exportHeightPx) { 720 -> 1080; 1080 -> 1440; else -> 720 }
            },
            onOpenAudioExtract = { showVideoToAudioSheet = true },
            onExport = {
                exoPlayer.pause()
                audioAuditionPlayer.pause()
                previewingAudioUrl = null
                CapCutProjectRenderEngine.renderFullProject(
                    ctrl = controller,
                    item = activeItem,
                    cfg = CapCutProjectConfig(
                        clips = clips,
                        textOverlays = textOverlays,
                        stickerOverlays = stickerOverlays,
                        transition = transition,
                        transitionSec = transitionSec,
                        colorFilter = colorFilter,
                        adjust = adjust,
                        canvasRatio = canvasRatio,
                        blurBackgroundFill = blurBgFill,
                        rotateDeg = rotateDeg,
                        flipH = flipH,
                        flipV = flipV,
                        bgMusicUri = bgMusicUri,
                        bgMusicName = bgMusicName,
                        bgMusicVolume = bgMusicVol,
                        originalAudioVolume = origAudioVol,
                        muteOriginalAudio = muteOrigAudio,
                        fadeInSec = fadeInSec,
                        fadeOutSec = fadeOutSec,
                        normalizeLufs = normalizeLufs,
                        exportHeightPx = exportHeightPx,
                        exportFps = exportFps,
                        sfxEvents = sfxEvents,
                        canvasBgImagePath = canvasBgImagePath,
                        canvasBgColorArgb = canvasBgColorArgb
                    )
                )
            }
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
                isPlaying = isPlaying,
                playheadSec = playheadSec,
                totalTimelineSec = totalTimelineSec,
                canvasRatio = canvasRatio,
                blurBgFill = blurBgFill,
                canvasBgThumbUrl = canvasBgThumbUrl,
                canvasBgColorArgb = canvasBgColorArgb,
                colorFilter = colorFilter,
                rotateDeg = rotateDeg,
                flipH = flipH,
                flipV = flipV,
                textOverlays = textOverlays,
                stickerOverlays = stickerOverlays,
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
                    CcMiniPill("-1f") { exoPlayer.pause(); scrubTimeline(playheadSec - 0.04f) }
                    Surface(
                        onClick = { togglePlay() },
                        shape = CircleShape,
                        color = if (isPlaying) CcPink else CcCyan,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = if (isPlaying) Color.White else Color.Black,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    CcMiniPill("+1f") { exoPlayer.pause(); scrubTimeline(playheadSec + 0.04f) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    CcMiniPill("${timelineZoom.toInt()}x") {
                        timelineZoom = when {
                            timelineZoom < 1.5f -> 2f
                            timelineZoom < 3f -> 4f
                            else -> 1f
                        }
                    }
                    Surface(
                        onClick = { splitClipAtPlayhead() },
                        shape = RoundedCornerShape(8.dp),
                        color = CcAmber
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(Icons.Rounded.ContentCut, null, tint = Color.Black, modifier = Modifier.size(13.dp))
                            Text(if (isEn) "Split" else "פצל", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    CcMiniPill(if (isEn) "Snap" else "צלם") {
                        exoPlayer.pause()
                        controller.extractVideoSnapshot(mapTimelineToSource(playheadSec).second, asPng = true)
                    }
                }
            }

            CapCutMultiTrackTimeline(
                clips = clips,
                sourceDurationSec = sourceDurationSec,
                selectedClipIdx = selectedClipIdx,
                textOverlays = textOverlays,
                selectedTextId = selectedTextId,
                stickerOverlays = stickerOverlays,
                selectedStickerId = selectedStickerId,
                sfxEvents = sfxEvents,
                bgMusicName = bgMusicName,
                transition = transition,
                totalDurationSec = totalTimelineSec,
                playheadSec = playheadSec,
                zoomLevel = timelineZoom,
                thumbnails = preview?.videoThumbnails.orEmpty(),
                isLoadingThumbs = preview?.isLoading == true,
                isEn = isEn,
                onScrub = { scrubTimeline(it) },
                onSelectClip = { idx -> selectedClipIdx = idx; activeDockTool = CapCutDockTool.EDIT },
                onSelectText = { id -> selectedTextId = id; activeDockTool = CapCutDockTool.TEXT },
                onSelectSticker = { id -> selectedStickerId = id; activeDockTool = CapCutDockTool.OVERLAY },
                onTapAddMusic = { activeDockTool = CapCutDockTool.AUDIO },
                onTapSfx = { activeDockTool = CapCutDockTool.SFX },
                onTapTransition = { activeDockTool = CapCutDockTool.TRANSITIONS }
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(13.dp))
                    .background(CcCard)
                    .border(1.dp, CcBorder, RoundedCornerShape(13.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (activeDockTool) {
                    CapCutDockTool.EDIT -> CapCutEditPanel(
                        clips = clips,
                        selectedClipIdx = selectedClipIdx,
                        sourceDurationSec = sourceDurationSec,
                        rotateDeg = rotateDeg,
                        flipH = flipH,
                        flipV = flipV,
                        isEn = isEn,
                        onPushUndo = { pushUndo() },
                        onUpdateClips = { nextClips, nextIdx -> clips = nextClips; selectedClipIdx = nextIdx },
                        onSplit = { splitClipAtPlayhead() },
                        onRotate = { rotateDeg = (rotateDeg + 90) % 360 },
                        onToggleFlipH = { flipH = !flipH },
                        onToggleFlipV = { flipV = !flipV },
                        onOpenExtractAudio = { showVideoToAudioSheet = true }
                    )

                    CapCutDockTool.AUDIO -> CapCutOnlineAudioPanel(
                        mode = CapCutAudioLibMode.MUSIC,
                        bgMusicName = bgMusicName,
                        bgMusicAdded = bgMusicUri != null,
                        origAudioVol = origAudioVol,
                        bgMusicVol = bgMusicVol,
                        muteOrigAudio = muteOrigAudio,
                        normalizeLufs = normalizeLufs,
                        fadeInSec = fadeInSec,
                        previewingUrl = previewingAudioUrl,
                        isEn = isEn,
                        onPickLocalMusic = { musicPicker.launch(arrayOf("audio/*")) },
                        onClearMusic = { bgMusicUri = null; bgMusicName = "" },
                        onOrigVolChange = { origAudioVol = it },
                        onBgVolChange = { bgMusicVol = it },
                        onToggleMuteOrig = { muteOrigAudio = !muteOrigAudio },
                        onToggleLufs = { normalizeLufs = !normalizeLufs },
                        onSelectFade = { fadeInSec = it; fadeOutSec = it },
                        onTogglePreview = { toggleAuditionAudio(it) },
                        onApplyOnlineMusic = { track ->
                            scope.launch {
                                controller.showToolBanner(if (isEn) "Downloading ${track.title}..." else "מוריד שיר רקע...")
                                val f = CapCutOnlineAssetRepo.downloadAssetToCache(context, track.streamUrl, "music", "mp3")
                                if (f != null) {
                                    bgMusicUri = Uri.fromFile(f)
                                    bgMusicName = track.title
                                    controller.showToolBanner(if (isEn) "Music added ✓" else "מוזיקת הרקע נוספה לפרויקט ✓")
                                } else {
                                    controller.showToolBanner(if (isEn) "Download failed — try another track" else "ההורדה נכשלה — נסה טראק אחר")
                                }
                            }
                        },
                        onAddSfxAtPlayhead = { _, _ -> },
                        sfxEvents = sfxEvents,
                        onRemoveSfx = { id -> pushUndo(); sfxEvents = sfxEvents.filterNot { it.id == id } },
                        onOpenExtractAudio = { showVideoToAudioSheet = true }
                    )

                    CapCutDockTool.SFX -> CapCutOnlineAudioPanel(
                        mode = CapCutAudioLibMode.SFX,
                        bgMusicName = bgMusicName,
                        bgMusicAdded = bgMusicUri != null,
                        origAudioVol = origAudioVol,
                        bgMusicVol = bgMusicVol,
                        muteOrigAudio = muteOrigAudio,
                        normalizeLufs = normalizeLufs,
                        fadeInSec = fadeInSec,
                        previewingUrl = previewingAudioUrl,
                        isEn = isEn,
                        onPickLocalMusic = { musicPicker.launch(arrayOf("audio/*")) },
                        onClearMusic = { bgMusicUri = null; bgMusicName = "" },
                        onOrigVolChange = { origAudioVol = it },
                        onBgVolChange = { bgMusicVol = it },
                        onToggleMuteOrig = { muteOrigAudio = !muteOrigAudio },
                        onToggleLufs = { normalizeLufs = !normalizeLufs },
                        onSelectFade = { fadeInSec = it; fadeOutSec = it },
                        onTogglePreview = { toggleAuditionAudio(it) },
                        onApplyOnlineMusic = { },
                        onAddSfxAtPlayhead = { title, url ->
                            scope.launch {
                                controller.showToolBanner(if (isEn) "Loading SFX..." else "מוריד אפקט קול...")
                                val f = CapCutOnlineAssetRepo.downloadAssetToCache(context, url, "sfx", "mp3")
                                if (f != null) {
                                    pushUndo()
                                    sfxEvents = sfxEvents + CapCutSfxEvent(
                                        id = "sfx_${System.currentTimeMillis()}",
                                        title = title,
                                        localFilePath = f.absolutePath,
                                        startSec = playheadSec.coerceIn(0f, totalTimelineSec)
                                    )
                                    controller.showToolBanner(if (isEn) "SFX added at ${formatCapCutTime(playheadSec)}" else "אפקט הקול נוסף ב-${formatCapCutTime(playheadSec)}")
                                } else {
                                    controller.showToolBanner(if (isEn) "Failed to download SFX" else "הורדת האפקט נכשלה — נסה תוצאה אחרת")
                                }
                            }
                        },
                        sfxEvents = sfxEvents,
                        onRemoveSfx = { id -> pushUndo(); sfxEvents = sfxEvents.filterNot { it.id == id } },
                        onOpenExtractAudio = { showVideoToAudioSheet = true }
                    )

                    CapCutDockTool.TEXT -> CapCutTextPanel(
                        textOverlays = textOverlays,
                        selectedTextId = selectedTextId,
                        playheadSec = playheadSec,
                        totalTimelineSec = totalTimelineSec,
                        isEn = isEn,
                        onPushUndo = { pushUndo() },
                        onUpdateTexts = { nextList, nextSel -> textOverlays = nextList; selectedTextId = nextSel },
                        onDownloadFont = { fam, applyToId ->
                            scope.launch {
                                controller.showToolBanner(if (isEn) "Downloading $fam..." else "מוריד פונט $fam...")
                                val res = CapCutOnlineAssetRepo.fetchAndCacheGoogleFont(context, fam)
                                if (res != null) {
                                    textOverlays = textOverlays.map {
                                        if (it.id == applyToId) it.copy(fontFamilyName = fam, fontFilePath = res.first.absolutePath) else it
                                    }
                                    controller.showToolBanner(if (isEn) "Font $fam applied ✓" else "הפונט $fam הוחל בהצלחה ✓")
                                } else {
                                    controller.showToolBanner(if (isEn) "Could not download font" else "לא הצלחתי להוריד את הפונט כרגע")
                                }
                            }
                        }
                    )

                    CapCutDockTool.OVERLAY -> CapCutOnlineStickersPanel(
                        stickerOverlays = stickerOverlays,
                        selectedStickerId = selectedStickerId,
                        playheadSec = playheadSec,
                        totalTimelineSec = totalTimelineSec,
                        isEn = isEn,
                        onPickGalleryPip = { stickerImgPicker.launch(arrayOf("image/*")) },
                        onPushUndo = { pushUndo() },
                        onUpdateStickers = { next, sel -> stickerOverlays = next; selectedStickerId = sel },
                        onSelectOnlineSticker = { stk ->
                            scope.launch {
                                controller.showToolBanner(if (isEn) "Loading sticker..." else "מוריד מדבקה...")
                                val file = CapCutOnlineAssetRepo.downloadAssetToCache(
                                    context = context,
                                    url = stk.downloadUrl,
                                    subDir = "stickers",
                                    defaultExt = "png",
                                    fallbackUrl = stk.fallbackUrl
                                )
                                if (file != null) {
                                    pushUndo()
                                    val newId = "stk_${System.currentTimeMillis()}"
                                    val stSec = playheadSec.coerceIn(0f, (totalTimelineSec - 0.4f).coerceAtLeast(0f))
                                    stickerOverlays = stickerOverlays + CapCutStickerOverlay(
                                        id = newId,
                                        label = stk.title.take(12),
                                        startSec = stSec,
                                        endSec = (stSec + 4f).coerceAtMost(totalTimelineSec),
                                        localFilePath = file.absolutePath,
                                        sourceUrl = stk.previewUrl
                                    )
                                    selectedStickerId = newId
                                } else {
                                    controller.showToolBanner(if (isEn) "Sticker download failed" else "הורדת המדבקה נכשלה — נסה מדבקה אחרת")
                                }
                            }
                        }
                    )

                    CapCutDockTool.FILTERS -> {
                        Text(if (isEn) "Cinema LUT & Color Filters:" else "פילטרים קולנועיים לוידאו:", color = CcPink, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            ConverterVideoColorFx.entries.forEach { fx ->
                                CcChip(if (isEn) fx.labelEn else fx.labelHe, colorFilter == fx, CcPink) { colorFilter = fx }
                            }
                        }
                    }

                    CapCutDockTool.ADJUST -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (isEn) "Pro Color Adjust" else "כוונון צבע וחדות מקצועי", color = CcCyan, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                            CcChip(if (isEn) "Reset" else "איפוס", false, CcRed) { adjust = CapCutColorAdjust() }
                        }
                        Text("${if (isEn) "Brightness" else "בהירות"}: ${String.format(Locale.US, "%+.2f", adjust.brightness)} • ${if (isEn) "Contrast" else "ניגודיות"}: ${String.format(Locale.US, "%.2f", adjust.contrast)}", color = Color.White, fontSize = 10.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Slider(value = adjust.brightness, onValueChange = { adjust = adjust.copy(brightness = it) }, valueRange = -0.35f..0.35f, modifier = Modifier.weight(1f).height(22.dp))
                            Slider(value = adjust.contrast, onValueChange = { adjust = adjust.copy(contrast = it) }, valueRange = 0.6f..1.8f, modifier = Modifier.weight(1f).height(22.dp))
                        }
                        Text("${if (isEn) "Saturation" else "רוויה"}: ${String.format(Locale.US, "%.2f", adjust.saturation)} • ${if (isEn) "Sharpness" else "חדות"}: ${String.format(Locale.US, "%.1f", adjust.sharpness)}", color = Color.White, fontSize = 10.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Slider(value = adjust.saturation, onValueChange = { adjust = adjust.copy(saturation = it) }, valueRange = 0f..2.2f, modifier = Modifier.weight(1f).height(22.dp))
                            Slider(value = adjust.sharpness, onValueChange = { adjust = adjust.copy(sharpness = it) }, valueRange = 0f..2.0f, modifier = Modifier.weight(1f).height(22.dp))
                        }
                        CcChip(if (isEn) "Cinema Vignette" else "וינייט קולנועי (הצללת פינות)", adjust.vignette, CcViolet) { adjust = adjust.copy(vignette = !adjust.vignette) }
                    }

                    CapCutDockTool.CANVAS -> CapCutCanvasBackgroundPanel(
                        canvasRatio = canvasRatio,
                        blurBgFill = blurBgFill,
                        selectedBgThumbUrl = canvasBgThumbUrl,
                        selectedColorArgb = canvasBgColorArgb,
                        exportFps = exportFps,
                        isEn = isEn,
                        onSelectRatio = { canvasRatio = it },
                        onSetBlurFill = { blurBgFill = it; if (it) { canvasBgImagePath = null; canvasBgThumbUrl = null } },
                        onSetSolidColor = { col -> canvasBgColorArgb = col; blurBgFill = false; canvasBgImagePath = null; canvasBgThumbUrl = null },
                        onSelectFps = { exportFps = it },
                        onSelectOnlineBg = { bg ->
                            scope.launch {
                                controller.showToolBanner(if (isEn) "Downloading background..." else "מוריד רקע HD...")
                                val f = CapCutOnlineAssetRepo.downloadAssetToCache(context, bg.fullUrl, "bg", "jpg", bg.thumbUrl)
                                if (f != null) {
                                    canvasBgImagePath = f.absolutePath
                                    canvasBgThumbUrl = bg.thumbUrl
                                    blurBgFill = false
                                    if (canvasRatio == ConverterAspectRatio.ORIGINAL) canvasRatio = ConverterAspectRatio.RATIO_9_16
                                    controller.showToolBanner(if (isEn) "Canvas background applied ✓" else "תמונת הרקע הוחלה על הקנבס ✓")
                                } else {
                                    controller.showToolBanner(if (isEn) "Background download failed" else "הורדת הרקע נכשלה — נסה תמונה אחרת")
                                }
                            }
                        }
                    )

                    CapCutDockTool.TRANSITIONS -> {
                        Text(
                            text = if (clips.size >= 2) (if (isEn) "Clip Transition (${clips.size - 1} cuts)" else "מעבר חלק בין הקטעים (${clips.size - 1} חיבורים)")
                            else (if (isEn) "Split the video into 2+ clips first to apply transitions" else "פצל את הווידאו ל-2 קטעים או יותר (כפתור 'פצל') כדי להפעיל מעברים"),
                            color = CcAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold
                        )
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            CapCutTransitionStyle.entries.forEach { tr ->
                                CcChip(if (isEn) tr.labelEn else tr.labelHe, transition == tr, CcAmber) { transition = tr }
                            }
                        }
                        if (transition != CapCutTransitionStyle.NONE) {
                            Text("${if (isEn) "Duration" else "משך מעבר"}: ${String.format(Locale.US, "%.1fs", transitionSec)}", color = Color.White, fontSize = 10.sp)
                            Slider(value = transitionSec, onValueChange = { transitionSec = (it * 10).roundToInt() / 10f }, valueRange = 0.2f..1.5f, modifier = Modifier.height(22.dp))
                        }
                    }
                }
            }
        }

        CapCutBottomDock(activeTool = activeDockTool, isEn = isEn) { activeDockTool = it }
    }

    if (showVideoToAudioSheet) {
        CapCutExtractAudioDialog(
            activeItem = activeItem,
            controller = controller,
            isEn = isEn,
            onDismiss = { showVideoToAudioSheet = false }
        )
    }
}

// =========================================================================
// 3. רכיבי UI מפוצלים ונקיים (שומרים על פונקציות קטנות וביצועים חלקים)
// =========================================================================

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
                    text = if (isEn) "Sonify CapCut Pro Studio" else "עורך וידאו ואודיו מתקדם בסגנון CapCut",
                    color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center
                )
                Text(
                    text = if (isEn) "Online Stickers & Memes • CC0 SFX & Music • Google Fonts (RTL) • HD Stock Backgrounds • Multi-Track Timeline"
                    else "מדבקות וממים אונליין • אפקטי קול ומוזיקה מהרשת • פונטים בעברית • רקעי HD • ציר זמן רב-ערוצי",
                    color = Color(0xFFB4C4D8), fontSize = 11.5.sp, textAlign = TextAlign.Center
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
    onCycleResolution: () -> Unit,
    onOpenAudioExtract: () -> Unit,
    onExport: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().background(CcSurface).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Surface(onClick = onPickMedia, shape = RoundedCornerShape(8.dp), color = CcCard, border = BorderStroke(1.dp, CcBorder)) {
            Row(modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Rounded.VideoLibrary, null, tint = CcCyan, modifier = Modifier.size(14.dp))
                Text(fileName.take(12), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(26.dp)) {
            Icon(Icons.Rounded.Undo, null, tint = if (canUndo) Color.White else CcBorder, modifier = Modifier.size(16.dp))
        }
        IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(26.dp)) {
            Icon(Icons.Rounded.Redo, null, tint = if (canRedo) Color.White else CcBorder, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.weight(1f))
        Surface(onClick = onCycleResolution, shape = RoundedCornerShape(8.dp), color = CcCard, border = BorderStroke(1.dp, CcBorder)) {
            Text("${exportHeightPx}p•$exportFps", color = Color(0xFFCBD5E1), fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp))
        }
        Surface(onClick = onOpenAudioExtract, shape = RoundedCornerShape(8.dp), color = CcEmerald.copy(alpha = 0.22f), border = BorderStroke(1.dp, CcEmerald)) {
            Text(if (isEn) "→MP3" else "←אודיו", color = CcEmerald, fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp))
        }
        Button(
            onClick = onExport,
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

@Media3OptIn(UnstableApi::class)
@Composable
private fun CapCutPreviewStage(
    exoPlayer: ExoPlayer,
    isPlaying: Boolean,
    playheadSec: Float,
    totalTimelineSec: Float,
    canvasRatio: ConverterAspectRatio,
    blurBgFill: Boolean,
    canvasBgThumbUrl: String?,
    canvasBgColorArgb: Int,
    colorFilter: ConverterVideoColorFx,
    rotateDeg: Int,
    flipH: Boolean,
    flipV: Boolean,
    textOverlays: List<CapCutTextOverlay>,
    stickerOverlays: List<CapCutStickerOverlay>,
    onTogglePlay: () -> Unit
) {
    val context = LocalContext.current
    val stageAspect = when (canvasRatio) {
        ConverterAspectRatio.RATIO_9_16 -> 9f / 16f
        ConverterAspectRatio.RATIO_16_9 -> 16f / 9f
        ConverterAspectRatio.RATIO_1_1 -> 1f
        ConverterAspectRatio.RATIO_4_5 -> 4f / 5f
        ConverterAspectRatio.RATIO_4_3 -> 4f / 3f
        ConverterAspectRatio.RATIO_21_9 -> 21f / 9f
        ConverterAspectRatio.ORIGINAL -> 16f / 9f
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black)
            .border(1.dp, CcBorder, RoundedCornerShape(14.dp))
            .clickable(onClick = onTogglePlay),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .aspectRatio(stageAspect, matchHeightConstraintsFirst = stageAspect < 1.3f)
                .clip(RoundedCornerShape(8.dp))
                .background(if (blurBgFill && canvasRatio != ConverterAspectRatio.ORIGINAL) Color(0xFF101929) else Color(canvasBgColorArgb))
        ) {
            if (canvasBgThumbUrl != null && canvasRatio != ConverterAspectRatio.ORIGINAL) {
                SubcomposeAsyncImage(
                    model = ImageRequest.Builder(context).data(canvasBgThumbUrl).crossfade(true).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setKeepContentOnPlayerReset(true)
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                    }
                },
                update = { pv -> if (pv.player !== exoPlayer) pv.player = exoPlayer },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        rotationZ = rotateDeg.toFloat()
                        scaleX = if (flipH) -1f else 1f
                        scaleY = if (flipV) -1f else 1f
                    }
            )

            textOverlays.filter { playheadSec in it.startSec..it.endSec }.forEach { txt ->
                key(txt.id) {
                    val align = when (txt.position) {
                        CapCutOverlayPosition.TOP -> Alignment.TopCenter
                        CapCutOverlayPosition.CENTER -> Alignment.Center
                        CapCutOverlayPosition.BOTTOM -> Alignment.BottomCenter
                    }
                    val bgMod = when (txt.style) {
                        CapCutTextStyle.DARK_PILL -> Modifier.background(Color(0xCC0A101E))
                        CapCutTextStyle.GRADIENT_BADGE -> Modifier.background(Brush.horizontalGradient(listOf(Color(0xFF00C6FF), CcPink)))
                        else -> Modifier
                    }
                    val txtCol = if (txt.style == CapCutTextStyle.YELLOW_SUB) Color(0xFFFFE034) else Color(txt.textColorArgb)
                    val fontFam = remember(txt.fontFilePath) {
                        CapCutOnlineAssetRepo.getCachedTypeface(txt.fontFilePath)?.let { FontFamily(it) } ?: FontFamily.Default
                    }
                    Box(
                        modifier = Modifier
                            .align(align)
                            .padding(horizontal = 10.dp, vertical = 14.dp)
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
                            maxLines = 2
                        )
                    }
                }
            }

            stickerOverlays.filter { playheadSec in it.startSec..it.endSec }.forEach { st ->
                key(st.id) {
                    val align = when (st.corner) {
                        WatermarkPosition.TOP_LEFT -> Alignment.TopStart
                        WatermarkPosition.TOP_RIGHT -> Alignment.TopEnd
                        WatermarkPosition.BOTTOM_LEFT -> Alignment.BottomStart
                        WatermarkPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
                        WatermarkPosition.CENTER -> Alignment.Center
                    }
                    val szDp = (46f * st.sizeScale).coerceIn(24f, 96f).dp
                    val modelData: Any? = when {
                        st.localFilePath != null -> File(st.localFilePath)
                        st.sourceUrl != null -> st.sourceUrl
                        st.imageUri != null -> st.imageUri
                        else -> null
                    }
                    Box(
                        modifier = Modifier
                            .align(align)
                            .padding(8.dp)
                            .graphicsLayer {
                                alpha = st.opacity.coerceIn(0.15f, 1f)
                                translationX = st.xOffsetFrac * 120f
                                translationY = st.yOffsetFrac * 120f
                            }
                    ) {
                        if (modelData != null) {
                            SubcomposeAsyncImage(
                                model = ImageRequest.Builder(context).data(modelData).crossfade(false).build(),
                                contentDescription = st.label,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(szDp)
                            )
                        } else {
                            Surface(color = Color.Black.copy(alpha = 0.55f), shape = RoundedCornerShape(8.dp)) {
                                Text(st.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                    }
                }
            }
        }

        Surface(
            color = Color.Black.copy(alpha = 0.72f),
            shape = RoundedCornerShape(7.dp),
            modifier = Modifier.align(Alignment.TopStart).padding(7.dp)
        ) {
            Text(
                text = "\u2066${formatCapCutTime(playheadSec)} / ${formatCapCutTime(totalTimelineSec)}\u2069",
                color = CcCyan, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Black,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            )
        }

        if (colorFilter != ConverterVideoColorFx.NONE || canvasRatio != ConverterAspectRatio.ORIGINAL) {
            Surface(color = CcPink.copy(alpha = 0.80f), shape = RoundedCornerShape(7.dp), modifier = Modifier.align(Alignment.TopEnd).padding(7.dp)) {
                val badge = listOfNotNull(
                    canvasRatio.takeIf { it != ConverterAspectRatio.ORIGINAL }?.labelEn?.substringBefore(" "),
                    colorFilter.takeIf { it != ConverterVideoColorFx.NONE }?.labelEn
                ).joinToString(" • ")
                Text(badge, color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
            }
        }

        if (!isPlaying) {
            Box(
                modifier = Modifier.size(46.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)).border(1.4.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
        }
    }
}

// =========================================================================
// 4. ציר זמן רב-ערוצי מתוקן (תיקון מוחלט לבאג הפס הלבן + Tiled Filmstrip + Zoom)
// =========================================================================

@Composable
private fun CapCutMultiTrackTimeline(
    clips: List<CapCutClipSegment>,
    sourceDurationSec: Float,
    selectedClipIdx: Int,
    textOverlays: List<CapCutTextOverlay>,
    selectedTextId: String?,
    stickerOverlays: List<CapCutStickerOverlay>,
    selectedStickerId: String?,
    sfxEvents: List<CapCutSfxEvent>,
    bgMusicName: String,
    transition: CapCutTransitionStyle,
    totalDurationSec: Float,
    playheadSec: Float,
    zoomLevel: Float,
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
    val context = LocalContext.current
    val safeDur = totalDurationSec.coerceAtLeast(0.5f)
    val safeSrcDur = sourceDurationSec.coerceAtLeast(0.5f)
    val validThumbs = remember(thumbnails) { thumbnails.filter { !it.isRecycled } }
    val hScroll = rememberScrollState()
    var viewportWidthPx by remember { mutableIntStateOf(800) }
    var trackWidthPx by remember { mutableIntStateOf(800) }
    val density = LocalDensity.current
    val latestDur by rememberUpdatedState(safeDur)
    val latestPlay by rememberUpdatedState(playheadSec)
    val contentWidthDp = with(density) { (viewportWidthPx.coerceAtLeast(300) * zoomLevel).toDp() }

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
            Box(modifier = Modifier.fillMaxWidth().horizontalScroll(hScroll, enabled = zoomLevel > 1.05f)) {
                Box(
                    modifier = Modifier
                        .width(contentWidthDp)
                        .onSizeChanged { if (it.width > 0) trackWidthPx = it.width }
                        .pointerInput(safeDur, zoomLevel) {
                            detectTapGestures { off ->
                                val frac = (off.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                onScrub(frac * latestDur)
                            }
                        }
                        .pointerInput(safeDur, zoomLevel) {
                            detectHorizontalDragGestures { change, dragAmount ->
                                change.consume()
                                val delta = (dragAmount / size.width.coerceAtLeast(1)) * latestDur
                                onScrub((latestPlay + delta).coerceIn(0f, latestDur))
                            }
                        }
                ) {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        val ticks = (4 * zoomLevel.toInt()).coerceIn(4, 16)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            for (i in 0..ticks) {
                                Text(formatCapCutTime((safeDur * i) / ticks.toFloat()), color = Color(0xFF7B8FA8), fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            clips.forEachIndexed { idx, clip ->
                                val weight = (clip.effectiveDurationSec / safeDur).coerceAtLeast(0.08f)
                                val isSel = idx == selectedClipIdx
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
                                        val tileCount = ((clip.effectiveDurationSec / safeDur) * 8f * zoomLevel).roundToInt().coerceIn(2, 12)
                                        Row(modifier = Modifier.fillMaxSize()) {
                                            for (ti in 0 until tileCount) {
                                                val localFrac = (ti + 0.5f) / tileCount.toFloat()
                                                val srcT = clip.sourceStartSec + localFrac * (clip.sourceEndSec - clip.sourceStartSec)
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
                                    Column(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp),
                                        verticalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("#${idx + 1}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, maxLines = 1)
                                        val badgeTxt = buildString {
                                            append(if (abs(clip.speed - 1f) > 0.04f) "${clip.speed}x" else formatCapCutTime(clip.effectiveDurationSec))
                                            if (clip.reverse) append(" R")
                                            if (clip.muted) append(" M")
                                        }
                                        Text(badgeTxt, color = CcCyan, fontSize = 8.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                                if (idx < clips.lastIndex) {
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (transition != CapCutTransitionStyle.NONE) CcAmber else CcCard)
                                            .border(1.dp, CcAmber, RoundedCornerShape(4.dp))
                                            .clickable(onClick = onTapTransition),
                                        contentAlignment = Alignment.Center
                                    ) { Text("◆", color = if (transition != CapCutTransitionStyle.NONE) Color.Black else CcAmber, fontSize = 9.sp) }
                                }
                            }
                        }

                        if (textOverlays.isNotEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF121826))) {
                                textOverlays.forEach { txt ->
                                    val startFrac = (txt.startSec / safeDur).coerceIn(0f, 0.96f)
                                    val durFrac = ((txt.endSec - txt.startSec) / safeDur).coerceIn(0.08f, 1f - startFrac)
                                    val xDp = with(density) { (startFrac * trackWidthPx).toDp() }
                                    val wDp = with(density) { (durFrac * trackWidthPx).toDp() }
                                    Box(
                                        modifier = Modifier
                                            .offset(x = xDp)
                                            .width(wDp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(CcPink.copy(alpha = if (txt.id == selectedTextId) 0.58f else 0.30f))
                                            .border(1.dp, CcPink, RoundedCornerShape(5.dp))
                                            .clickable { onSelectText(txt.id) }
                                            .padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text("T ${txt.text}", color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }

                        if (stickerOverlays.isNotEmpty()) {
                            Box(modifier = Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF121826))) {
                                stickerOverlays.forEach { st ->
                                    val startFrac = (st.startSec / safeDur).coerceIn(0f, 0.96f)
                                    val durFrac = ((st.endSec - st.startSec) / safeDur).coerceIn(0.08f, 1f - startFrac)
                                    val xDp = with(density) { (startFrac * trackWidthPx).toDp() }
                                    val wDp = with(density) { (durFrac * trackWidthPx).toDp() }
                                    Row(
                                        modifier = Modifier
                                            .offset(x = xDp)
                                            .width(wDp)
                                            .fillMaxHeight()
                                            .clip(RoundedCornerShape(5.dp))
                                            .background(CcAmber.copy(alpha = if (st.id == selectedStickerId) 0.55f else 0.28f))
                                            .border(1.dp, CcAmber, RoundedCornerShape(5.dp))
                                            .clickable { onSelectSticker(st.id) }
                                            .padding(horizontal = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        val data: Any? = st.localFilePath?.let { File(it) } ?: st.sourceUrl ?: st.imageUri
                                        if (data != null) {
                                            SubcomposeAsyncImage(
                                                model = ImageRequest.Builder(context).data(data).crossfade(false).build(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                        Text(st.label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(24.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (bgMusicName.isNotBlank()) CcEmerald.copy(alpha = 0.24f) else Color(0xFF111A29))
                                .border(1.dp, if (bgMusicName.isNotBlank()) CcEmerald else CcBorder, RoundedCornerShape(6.dp))
                                .clickable(onClick = onTapAddMusic)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.MusicNote, null, tint = CcEmerald, modifier = Modifier.size(13.dp))
                            Text(
                                text = if (bgMusicName.isNotBlank()) bgMusicName else (if (isEn) "+ Tap to browse Music Library" else "+ לחץ לבחירת מוזיקת רקע מהרשת / מהמכשיר"),
                                color = if (bgMusicName.isNotBlank()) Color.White else Color(0xFF94A3B8),
                                fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (sfxEvents.isNotEmpty()) CcViolet.copy(alpha = 0.20f) else Color(0xFF101725))
                                .border(1.dp, if (sfxEvents.isNotEmpty()) CcViolet.copy(alpha = 0.7f) else CcBorder, RoundedCornerShape(6.dp))
                                .clickable(onClick = onTapSfx)
                                .padding(horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (sfxEvents.isEmpty()) {
                                Icon(Icons.Rounded.GraphicEq, null, tint = CcViolet, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (isEn) "+ Add Sound Effects (SFX)" else "+ הוסף אפקטי קול (SFX) במיקום הסמן", color = Color(0xFF94A3B8), fontSize = 8.5.sp, fontWeight = FontWeight.Bold)
                            } else {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    sfxEvents.forEach { ev ->
                                        val frac = (ev.startSec / safeDur).coerceIn(0f, 0.90f)
                                        val xDp = with(density) { (frac * (trackWidthPx - 48).coerceAtLeast(1)).toDp() }
                                        Surface(
                                            color = CcViolet,
                                            shape = RoundedCornerShape(4.dp),
                                            modifier = Modifier.offset(x = xDp).align(Alignment.CenterStart)
                                        ) {
                                            Text(ev.title.take(10), color = Color.White, fontSize = 7.5.sp, fontWeight = FontWeight.Black, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Crisp thin playhead needle drawn in Canvas so it NEVER overrides width to fill parent!
                    ComposeCanvas(modifier = Modifier.matchParentSize()) {
                        val playFrac = (playheadSec / safeDur).coerceIn(0f, 1f)
                        val xPx = (playFrac * size.width).coerceIn(2f, (size.width - 2f).coerceAtLeast(2f))
                        drawLine(
                            color = CcCyan.copy(alpha = 0.28f),
                            start = Offset(xPx, 0f),
                            end = Offset(xPx, size.height),
                            strokeWidth = 5.dp.toPx()
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(xPx, 0f),
                            end = Offset(xPx, size.height),
                            strokeWidth = 2.dp.toPx()
                        )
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

// =========================================================================
// 5. פאנלי הכלים המשודרגים (Edit, Online Music/SFX, Google Fonts Text, Online Stickers, Canvas Backgrounds)
// =========================================================================

@Composable
private fun CapCutEditPanel(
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
    onRotate: () -> Unit,
    onToggleFlipH: () -> Unit,
    onToggleFlipV: () -> Unit,
    onOpenExtractAudio: () -> Unit
) {
    val cur = clips.getOrNull(selectedClipIdx) ?: clips.first()
    Text("${if (isEn) "Clip" else "קטע"} #${selectedClipIdx + 1}/${clips.size} • ${formatCapCutTime(cur.effectiveDurationSec)}", color = CcCyan, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        CcChip(if (isEn) "Split" else "פצל כאן", false, CcAmber, onSplit)
        CcChip(if (isEn) "Duplicate" else "שכפל", false, CcCyan) {
            onPushUndo()
            val m = clips.toMutableList()
            m.add(selectedClipIdx + 1, cur.copy(id = "dup_${System.nanoTime()}"))
            onUpdateClips(m, selectedClipIdx + 1)
        }
        if (clips.size > 1) {
            CcChip(if (isEn) "Delete" else "מחק קטע", false, CcRed) {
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
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CcChip("IN -0.2s", false, CcEmerald) {
            onPushUndo()
            val next = clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(sourceStartSec = (c.sourceStartSec - 0.2f).coerceAtLeast(0f)) else c }
            onUpdateClips(next, selectedClipIdx)
        }
        CcChip("IN +0.2s", false, CcEmerald) {
            onPushUndo()
            val next = clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(sourceStartSec = (c.sourceStartSec + 0.2f).coerceAtMost((c.sourceEndSec - 0.3f).coerceAtLeast(0f))) else c }
            onUpdateClips(next, selectedClipIdx)
        }
        CcChip("OUT -0.2s", false, CcCyan) {
            onPushUndo()
            val next = clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(sourceEndSec = (c.sourceEndSec - 0.2f).coerceAtLeast((c.sourceStartSec + 0.3f).coerceAtMost(sourceDurationSec))) else c }
            onUpdateClips(next, selectedClipIdx)
        }
        CcChip("OUT +0.2s", false, CcCyan) {
            onPushUndo()
            val next = clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(sourceEndSec = (c.sourceEndSec + 0.2f).coerceAtMost(sourceDurationSec)) else c }
            onUpdateClips(next, selectedClipIdx)
        }
    }
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(0.25f, 0.5f, 1.0f, 1.5f, 2.0f, 3.0f, 4.0f).forEach { sp ->
            CcChip("${sp}x", abs(cur.speed - sp) < 0.04f, CcCyan) {
                onPushUndo()
                onUpdateClips(clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(speed = sp) else c }, selectedClipIdx)
            }
        }
        CcChip(if (isEn) "Rev" else "רוורס", cur.reverse, CcPink) {
            onPushUndo()
            onUpdateClips(clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(reverse = !c.reverse) else c }, selectedClipIdx)
        }
        CcChip(if (isEn) "Mute" else "השתק", cur.muted, CcRed) {
            onPushUndo()
            onUpdateClips(clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(muted = !c.muted) else c }, selectedClipIdx)
        }
    }
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        CcChip("↻ $rotateDeg°", rotateDeg != 0, CcAmber, onRotate)
        CcChip(if (isEn) "Flip H" else "מראה אופקית", flipH, CcAmber, onToggleFlipH)
        CcChip(if (isEn) "Flip V" else "היפוך אנכי", flipV, CcAmber, onToggleFlipV)
        CcChip(if (isEn) "Extract Audio" else "חלץ אודיו בלבד", false, CcEmerald, onOpenExtractAudio)
    }
}

@Composable
private fun CapCutOnlineAudioPanel(
    mode: CapCutAudioLibMode,
    bgMusicName: String,
    bgMusicAdded: Boolean,
    origAudioVol: Float,
    bgMusicVol: Float,
    muteOrigAudio: Boolean,
    normalizeLufs: Boolean,
    fadeInSec: Float,
    previewingUrl: String?,
    isEn: Boolean,
    onPickLocalMusic: () -> Unit,
    onClearMusic: () -> Unit,
    onOrigVolChange: (Float) -> Unit,
    onBgVolChange: (Float) -> Unit,
    onToggleMuteOrig: () -> Unit,
    onToggleLufs: () -> Unit,
    onSelectFade: (Float) -> Unit,
    onTogglePreview: (String) -> Unit,
    onApplyOnlineMusic: (CapCutOnlineAudio) -> Unit,
    onAddSfxAtPlayhead: (String, String) -> Unit,
    sfxEvents: List<CapCutSfxEvent>,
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
        val fetched = CapCutOnlineAssetRepo.fetchAudioLibrary(mode, activeQ)
        items = fetched
        loadErr = fetched.isEmpty()
        isLoading = false
    }

    val quickChips = if (mode == CapCutAudioLibMode.SFX) {
        listOf("whoosh" to "Whoosh", "pop" to "Pop", "boom" to "Boom", "click" to "Click", "ding" to "Ding", "applause" to "Applause", "riser" to "Riser", "camera" to "Camera")
    } else {
        listOf("lofi chill beat" to "Lo-Fi", "upbeat electronic" to "Upbeat", "cinematic ambient" to "Cinematic", "acoustic guitar" to "Acoustic", "piano instrumental" to "Piano", "hip hop beat" to "Hip-Hop")
    }

    if (mode == CapCutAudioLibMode.MUSIC) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (isEn) "Audio & Online Music (Openverse / Archive)" else "מיקסר אודיו ומוזיקה (Openverse / Archive)", color = CcEmerald, fontSize = 11.sp, fontWeight = FontWeight.Black)
            CcChip(if (isEn) "Video → MP3" else "וידאו ← אודיו", false, CcCyan, onOpenExtractAudio)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onPickLocalMusic, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 4.dp)) {
                Icon(Icons.Rounded.MusicNote, null, tint = CcEmerald, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (bgMusicName.isNotBlank()) bgMusicName else (if (isEn) "Pick Local Audio File" else "בחר קובץ אודיו מהמכשיר"), fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            CcChip(if (isEn) "Normalize -14 LUFS" else "נרמול -14 LUFS", normalizeLufs, CcEmerald, onToggleLufs)
            listOf(0f to "Fade 0", 1f to "Fade 1s", 2f to "Fade 2s").forEach { (f, lbl) ->
                CcChip(lbl, abs(fadeInSec - f) < 0.05f, CcViolet) { onSelectFade(f) }
            }
        }
    } else {
        Text(if (isEn) "Online CC0 Sound Effects (Freesound / Archive)" else "אפקטי קול חופשיים (Openverse Freesound / Archive)", color = CcViolet, fontSize = 11.sp, fontWeight = FontWeight.Black)
        if (sfxEvents.isNotEmpty()) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                sfxEvents.forEach { ev ->
                    CcChip("${ev.title.take(10)} (${formatCapCutTime(ev.startSec)}) ✕", true, CcViolet) { onRemoveSfx(ev.id) }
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
        else -> Column(modifier = Modifier.fillMaxWidth().heightIn(max = 170.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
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

@Composable
private fun CapCutTextPanel(
    textOverlays: List<CapCutTextOverlay>,
    selectedTextId: String?,
    playheadSec: Float,
    totalTimelineSec: Float,
    isEn: Boolean,
    onPushUndo: () -> Unit,
    onUpdateTexts: (List<CapCutTextOverlay>, String?) -> Unit,
    onDownloadFont: (String, String) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(if (isEn) "Timed Text & Google Fonts (${textOverlays.size})" else "כותרות ופונטים של Google Fonts (${textOverlays.size})", color = CcPink, fontSize = 11.sp, fontWeight = FontWeight.Black)
        CcChip(if (isEn) "+ Add Text" else "+ הוסף טקסט", true, CcPink) {
            onPushUndo()
            val id = "txt_${System.currentTimeMillis()}"
            val st = playheadSec.coerceIn(0f, (totalTimelineSec - 0.5f).coerceAtLeast(0f))
            val en = (st + 4f).coerceAtMost(totalTimelineSec)
            onUpdateTexts(textOverlays + CapCutTextOverlay(id, if (isEn) "Your Title" else "כותרת שלך", st, en), id)
        }
    }
    val activeTxt = textOverlays.firstOrNull { it.id == selectedTextId } ?: textOverlays.lastOrNull()
    if (activeTxt == null) {
        Text(if (isEn) "Tap '+ Add Text' to place styled Hebrew/English captions at the playhead." else "לחץ '+ הוסף טקסט' כדי להוסיף כותרת עם פונטים בעברית מ-Google Fonts במיקום הסמן.", color = Color(0xFF94A3B8), fontSize = 10.sp)
        return
    }
    fun updateTxt(transform: (CapCutTextOverlay) -> CapCutTextOverlay) {
        onUpdateTexts(textOverlays.map { if (it.id == activeTxt.id) transform(it) else it }, activeTxt.id)
    }

    OutlinedTextField(
        value = activeTxt.text,
        onValueChange = { v -> updateTxt { it.copy(text = v) } },
        label = { Text(if (isEn) "Caption Text" else "תוכן הכותרת (עברית/אנגלית)", fontSize = 10.sp) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    Text(if (isEn) "Google Fonts (Live Download):" else "פונטים להורדה מ-Google Fonts:", color = CcCyan, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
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
            CcChip(if (isEn) pos.labelEn else pos.labelHe, activeTxt.position == pos, CcEmerald) { updateTxt { it.copy(position = pos) } }
        }
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(
            AndroidColor.WHITE to "לבן",
            AndroidColor.rgb(0, 229, 255) to "ציאן",
            AndroidColor.rgb(255, 46, 147) to "ורוד",
            AndroidColor.rgb(255, 224, 52) to "צהוב",
            AndroidColor.rgb(34, 197, 94) to "ירוק"
        ).forEach { (col, lbl) ->
            CcChip(lbl, activeTxt.textColorArgb == col, Color(col)) { updateTxt { it.copy(textColorArgb = col) } }
        }
        CcChip(if (isEn) "Delete" else "מחק", false, CcRed) {
            onPushUndo()
            val rem = textOverlays.filterNot { it.id == activeTxt.id }
            onUpdateTexts(rem, rem.lastOrNull()?.id)
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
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
    Slider(value = activeTxt.sizeScale, onValueChange = { v -> updateTxt { it.copy(sizeScale = v) } }, valueRange = 0.7f..1.8f, modifier = Modifier.height(20.dp))
}

@Composable
private fun CapCutOnlineStickersPanel(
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
    val context = LocalContext.current
    var source by remember { mutableStateOf(CapCutStickerSource.FLUENT_3D) }
    var groupChip by remember { mutableStateOf(CapCutStickerGroupChip.SMILEYS) }
    var searchQ by remember { mutableStateOf("") }
    var activeQ by remember { mutableStateOf("") }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<CapCutOnlineSticker>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(source, groupChip, activeQ, refreshNonce) {
        isLoading = true
        results = CapCutOnlineAssetRepo.fetchStickers(source, activeQ, groupChip)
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
            placeholder = { Text(if (isEn) "Search stickers (english)..." else "חפש מדבקה באנגלית (fire, crown...)", fontSize = 10.sp) },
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
                            SubcomposeAsyncImage(
                                model = ImageRequest.Builder(context).data(stk.previewUrl).crossfade(true).build(),
                                contentDescription = stk.title,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.size(46.dp),
                                loading = { Box(Modifier.size(46.dp).background(Color(0xFF1A2438), RoundedCornerShape(6.dp))) },
                                error = { Icon(Icons.Rounded.Image, null, tint = Color(0xFF475569), modifier = Modifier.size(24.dp)) }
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
            CcChip(if (isEn) "Full" else "כל הסרטון", false, CcEmerald) { updateStk { it.copy(startSec = 0f, endSec = totalTimelineSec) } }
            CcChip(if (isEn) "Start=Now" else "התחל בסמן", false, CcCyan) { updateStk { it.copy(startSec = playheadSec.coerceIn(0f, (activeStk.endSec - 0.3f).coerceAtLeast(0f))) } }
            CcChip(if (isEn) "Delete" else "מחק", false, CcRed) {
                onPushUndo()
                val rem = stickerOverlays.filterNot { it.id == activeStk.id }
                onUpdateStickers(rem, rem.lastOrNull()?.id)
            }
        }
        Text("${if (isEn) "Size" else "גודל"}: ${String.format(Locale.US, "%.1fx", activeStk.sizeScale)} • ${if (isEn) "Opacity" else "שקיפות"}: ${(activeStk.opacity * 100).roundToInt()}%", color = Color(0xFF94A3B8), fontSize = 9.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Slider(value = activeStk.sizeScale, onValueChange = { v -> updateStk { it.copy(sizeScale = v) } }, valueRange = 0.5f..2.0f, modifier = Modifier.weight(1f).height(20.dp))
            Slider(value = activeStk.opacity, onValueChange = { v -> updateStk { it.copy(opacity = v) } }, valueRange = 0.2f..1.0f, modifier = Modifier.weight(1f).height(20.dp))
        }
    }
}

@Composable
private fun CapCutCanvasBackgroundPanel(
    canvasRatio: ConverterAspectRatio,
    blurBgFill: Boolean,
    selectedBgThumbUrl: String?,
    selectedColorArgb: Int,
    exportFps: Int,
    isEn: Boolean,
    onSelectRatio: (ConverterAspectRatio) -> Unit,
    onSetBlurFill: (Boolean) -> Unit,
    onSetSolidColor: (Int) -> Unit,
    onSelectFps: (Int) -> Unit,
    onSelectOnlineBg: (CapCutOnlineBackground) -> Unit
) {
    val context = LocalContext.current
    var bgSource by remember { mutableStateOf(CapCutBgSource.PICSUM) }
    var searchQ by remember { mutableStateOf("neon city night") }
    var activeQ by remember { mutableStateOf("neon city night") }
    var refreshNonce by remember { mutableIntStateOf(0) }
    var bgItems by remember { mutableStateOf<List<CapCutOnlineBackground>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(bgSource, activeQ, refreshNonce) {
        isLoading = true
        bgItems = CapCutOnlineAssetRepo.fetchStockBackgrounds(bgSource, activeQ)
        isLoading = false
    }

    Text(if (isEn) "Canvas Ratio, FPS & Online Backgrounds:" else "יחס מסך, FPS ורקעי HD מהרשת:", color = CcViolet, fontSize = 11.sp, fontWeight = FontWeight.Black)
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        ConverterAspectRatio.entries.forEach { ar ->
            CcChip(if (isEn) ar.labelEn.substringBefore(" ") else ar.labelHe.substringBefore(" "), canvasRatio == ar, CcViolet) { onSelectRatio(ar) }
        }
    }
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf(24 to "24fps", 30 to "30fps", 60 to "60fps").forEach { (fps, lbl) ->
            CcChip(lbl, exportFps == fps, CcEmerald) { onSelectFps(fps) }
        }
        CcChip(if (isEn) "Blur Video BG" else "רקע וידאו מטושטש", blurBgFill && selectedBgThumbUrl == null, CcPink) { onSetBlurFill(true) }
        listOf(AndroidColor.BLACK to "שחור", AndroidColor.rgb(12, 24, 52) to "כחול", AndroidColor.WHITE to "לבן").forEach { (c, lbl) ->
            CcChip(lbl, !blurBgFill && selectedBgThumbUrl == null && selectedColorArgb == c, CcCyan) { onSetSolidColor(c) }
        }
    }

    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        CapCutBgSource.entries.forEach { src ->
            CcChip(if (isEn) src.labelEn else src.labelHe, bgSource == src, CcCyan) { bgSource = src }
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
                            SubcomposeAsyncImage(
                                model = ImageRequest.Builder(context).data(bg.thumbUrl).crossfade(true).build(),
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

@Composable
private fun CapCutBottomDock(activeTool: CapCutDockTool, isEn: Boolean, onSelect: (CapCutDockTool) -> Unit) {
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
                CapCutDockTool.FILTERS -> Color(0xFFF472B6)
                CapCutDockTool.ADJUST -> Color(0xFF38BDF8)
                CapCutDockTool.CANVAS -> CcViolet
                CapCutDockTool.TRANSITIONS -> CcAmber
            }
            val icon: ImageVector = when (t) {
                CapCutDockTool.EDIT -> Icons.Rounded.ContentCut
                CapCutDockTool.AUDIO -> Icons.Rounded.MusicNote
                CapCutDockTool.SFX -> Icons.Rounded.GraphicEq
                CapCutDockTool.TEXT -> Icons.Rounded.TextFields
                CapCutDockTool.OVERLAY -> Icons.Rounded.AutoAwesome
                CapCutDockTool.FILTERS -> Icons.Rounded.FilterVintage
                CapCutDockTool.ADJUST -> Icons.Rounded.Tune
                CapCutDockTool.CANVAS -> Icons.Rounded.AspectRatio
                CapCutDockTool.TRANSITIONS -> Icons.Rounded.CompareArrows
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
private fun CapCutExtractAudioDialog(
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
private fun CcMiniPill(label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(7.dp), color = CcCard, border = BorderStroke(1.dp, CcBorder)) {
        Text(label, color = Color(0xFFCBD5E1), fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
    }
}

@Composable
private fun CcChip(label: String, active: Boolean, color: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (active) color.copy(alpha = 0.28f) else Color(0xFF0E1522),
        border = BorderStroke(1.dp, if (active) color else CcBorder)
    ) {
        Text(label, color = if (active) Color.White else Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
    }
}

private fun formatCapCutTime(sec: Float): String {
    val safe = sec.coerceAtLeast(0f)
    val tenths = (safe * 10f).roundToInt()
    val s = (tenths / 10) % 60
    val m = (tenths / 10) / 60
    val d = tenths % 10
    return String.format(Locale.US, "%02d:%02d.%d", m, s, d)
}
