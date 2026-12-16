package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn as Media3OptIn
import androidx.compose.foundation.BorderStroke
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
import kotlinx.coroutines.delay
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// =========================================================================
// SONIFY CAPCUT-STYLE ADVANCED MULTI-TRACK VIDEO & AUDIO EDITOR STUDIO
// • Multi-Clip Timeline (Split, Delete, Duplicate, Reorder, Per-Clip Speed/Reverse/Volume)
// • Real Transitions between clips (Fade, Dissolve, Wipe, Slide, Circle Open)
// • Timed RTL Text / Captions Layer Track (WYSIWYG live preview + Canvas PNG FFmpeg burn)
// • Timed Stickers & Gallery PiP Overlay Track
// • Dedicated Background Music / Voiceover Track + Original vs Music Mixer + -14 LUFS
// • 10 Cinema Color Filters + Brightness/Contrast/Saturation/Sharpness/Vignette Adjust
// • Canvas Aspect Ratios (9:16, 16:9, 1:1, 4:5, 21:9) + Blur Background Fit
// • Direct 1-Tap Video → Audio Extractor right inside the Editor!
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
    SMOOTH_LEFT("מעבר רך", "Smooth", "smoothleft")
}

enum class CapCutTextStyle(val labelHe: String, val labelEn: String) {
    CLEAN_SHADOW("נקי עם צל", "Clean Shadow"),
    DARK_PILL("רקע כהה מעוגל", "Dark Pill"),
    NEON_GLOW("זוהר ניאון", "Neon Glow"),
    YELLOW_SUB("כתובית צהובה", "Cinema Sub"),
    BOLD_MEME("כותרת מם עבה", "Bold Outline")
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
    val sizeScale: Float = 1.0f
)

data class CapCutStickerOverlay(
    val id: String,
    val label: String,
    val imageUri: Uri? = null,
    val startSec: Float,
    val endSec: Float,
    val corner: WatermarkPosition = WatermarkPosition.TOP_RIGHT,
    val sizeScale: Float = 1.0f
)

data class CapCutColorAdjust(
    val brightness: Float = 0f,     // -0.35..0.35
    val contrast: Float = 1.0f,     // 0.6..1.8
    val saturation: Float = 1.0f,   // 0.0..2.2
    val sharpness: Float = 0f,      // 0.0..2.0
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
    val exportFps: Int = 30
)

private data class CapCutUndoSnap(
    val clips: List<CapCutClipSegment>,
    val texts: List<CapCutTextOverlay>,
    val stickers: List<CapCutStickerOverlay>,
    val selectedClipIdx: Int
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
                // Determine exact even output canvas dimensions
                val (outW, outH) = resolveTargetDimensions(item, cfg)
                val hasOrigAudio = !cfg.muteOriginalAudio && MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val hasBgMusic = bgMusicFile != null && bgMusicFile.exists()
                val clips = cfg.clips
                val minClipDur = clips.minOfOrNull { it.effectiveDurationSec } ?: 1f
                val useXfade = cfg.transition.ffmpegName != null && clips.size in 2..10 && minClipDur > 0.6f
                val safeTransSec = if (useXfade) cfg.transitionSec.coerceIn(0.2f, (minClipDur * 0.36f).coerceAtMost(1.5f)) else 0f
                val totalProjSec = (clips.sumOf { it.effectiveDurationSec.toDouble() }.toFloat() - safeTransSec * (clips.size - 1)).coerceAtLeast(0.4f)
                val expectedMs = (totalProjSec * 1000f).toLong().coerceAtLeast(1000L)

                val args = mutableListOf("-y", "-i", inFile.absolutePath)
                val bgMusicInputIdx: Int = if (hasBgMusic && bgMusicFile != null) {
                    args.addAll(listOf("-stream_loop", "-1", "-i", bgMusicFile.absolutePath))
                    1
                } else -1

                // Pre-render all timed Text Overlays into transparent PNGs (100% crisp Hebrew RTL!)
                val overlayInputEntries = mutableListOf<Triple<Int, Float, Float>>() // (inputIndex, startSec, endSec)
                var nextInputIdx = if (bgMusicInputIdx >= 0) 2 else 1

                cfg.textOverlays.take(8).forEachIndexed { idx, txt ->
                    if (txt.text.isNotBlank() && txt.endSec > txt.startSec + 0.1f) {
                        val png = File(ctrl.tempWorkDir, "cc_txt_${idx}_${System.currentTimeMillis()}.png")
                        if (renderTextLayerPng(png, outW, outH, txt)) {
                            tempPngs.add(png)
                            args.addAll(listOf("-i", png.absolutePath))
                            overlayInputEntries.add(Triple(nextInputIdx, txt.startSec, txt.endSec))
                            nextInputIdx++
                        }
                    }
                }

                // Pre-render all timed Sticker / Gallery PiP Overlays into transparent PNGs
                cfg.stickerOverlays.take(6).forEachIndexed { idx, st ->
                    if (st.endSec > st.startSec + 0.1f) {
                        val png = File(ctrl.tempWorkDir, "cc_stk_${idx}_${System.currentTimeMillis()}.png")
                        if (renderStickerLayerPng(ctrl.appContext, png, outW, outH, st)) {
                            tempPngs.add(png)
                            args.addAll(listOf("-i", png.absolutePath))
                            overlayInputEntries.add(Triple(nextInputIdx, st.startSec, st.endSec))
                            nextInputIdx++
                        }
                    }
                }

                // Build unified filter_complex graph
                var finalVPad: String
                var finalAPad: String? = null
                val fc = buildString {
                    // 1. Per-clip trim, speed, reverse & volume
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
                            val atempos = buildAtempoChain(spd.toDouble())
                            atempos.forEach { append(",$it") }
                            if (clip.reverse) append(",areverse")
                            val effVol = if (clip.muted) 0f else (clip.volume * cfg.originalAudioVolume).coerceIn(0f, 3.0f)
                            if (abs(effVol - 1f) > 0.03f) {
                                append(",volume=${String.format(Locale.US, "%.2f", effVol)}")
                            }
                            append(",aformat=sample_rates=44100:channel_layouts=stereo[ac$i];")
                        }
                    }

                    // 2. Stitch clips (with xfade transitions or seamless concat)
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

                    // 3. Transform (Rotate/Flip) + Canvas Fit (Blur BG or Letterbox/Crop)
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

                    if (cfg.canvasRatio != ConverterAspectRatio.ORIGINAL && cfg.blurBackgroundFill) {
                        append("${curV}split[bg][fg];[bg]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,boxblur=20:5[bgb];[fg]scale=$outW:$outH:force_original_aspect_ratio=decrease[fgs];[bgb][fgs]overlay=(W-w)/2:(H-h)/2[canV];")
                        curV = "[canV]"
                    } else {
                        append("${curV}scale=$outW:$outH:force_original_aspect_ratio=decrease,pad=$outW:$outH:(ow-iw)/2:(oh-ih)/2:black[canV];")
                        curV = "[canV]"
                    }

                    // 4. Filters + Adjust Color Grading + Video Fade In/Out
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

                    // 5. Composite all timed Text & Sticker PNG overlays!
                    overlayInputEntries.forEachIndexed { idx, (inIdx, sSec, eSec) ->
                        val nextPad = "[ov$idx]"
                        val sStr = String.format(Locale.US, "%.2f", sSec.coerceIn(0f, totalProjSec))
                        val eStr = String.format(Locale.US, "%.2f", eSec.coerceIn(sSec + 0.1f, totalProjSec + 0.2f))
                        append("${curV}[$inIdx:v]overlay=0:0:enable='between(t,$sStr,$eStr)'$nextPad;")
                        curV = nextPad
                    }
                    finalVPad = curV

                    // 6. Audio Track Mixing (Original + Optional Background Music + Fade + LUFS)
                    val totalDurStr = String.format(Locale.US, "%.3f", totalProjSec)
                    if (hasOrigAudio || hasBgMusic) {
                        val audioMixBase: String = when {
                            hasOrigAudio && hasBgMusic -> {
                                val mv = String.format(Locale.US, "%.2f", cfg.bgMusicVolume.coerceIn(0.05f, 2.5f))
                                append("[$bgMusicInputIdx:a]atrim=0:$totalDurStr,asetpts=PTS-STARTPTS,volume=$mv,aformat=sample_rates=44100:channel_layouts=stereo[bgmA];")
                                append("[stA][bgmA]amix=inputs=2:duration=first:dropout_transition=2:normalize=0[mixA];")
                                "[mixA]"
                            }
                            hasBgMusic -> {
                                val mv = String.format(Locale.US, "%.2f", cfg.bgMusicVolume.coerceIn(0.05f, 2.5f))
                                append("[$bgMusicInputIdx:a]atrim=0:$totalDurStr,asetpts=PTS-STARTPTS,volume=$mv[mixA];")
                                "[mixA]"
                            }
                            else -> "[stA]"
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
                val w = (h * aspect).roundToInt()
                w to h
            } else {
                val w = min(maxH, 1080)
                val h = (w / aspect).roundToInt()
                w to h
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
        val baseSize = (min(w, h) * 0.068f * layer.sizeScale.coerceIn(0.6f, 2.0f)).coerceIn(24f, 120f)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = baseSize
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = if (layer.style == CapCutTextStyle.YELLOW_SUB) AndroidColor.rgb(255, 224, 52) else layer.textColorArgb
        }
        val safeTxt = text.take(44)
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
                c.drawRoundRect(pill, 24f, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.argb(195, 8, 12, 22) })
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
        val boxSz = (min(w, h) * 0.22f * st.sizeScale.coerceIn(0.5f, 2.0f)).coerceIn(72f, min(w, h) * 0.55f)
        val (left, top) = when (st.corner) {
            WatermarkPosition.TOP_LEFT -> pad to pad
            WatermarkPosition.TOP_RIGHT -> (w - boxSz - pad) to pad
            WatermarkPosition.BOTTOM_LEFT -> pad to (h - boxSz - pad)
            WatermarkPosition.BOTTOM_RIGHT -> (w - boxSz - pad) to (h - boxSz - pad)
            WatermarkPosition.CENTER -> ((w - boxSz) * 0.5f) to ((h - boxSz) * 0.5f)
        }

        if (st.imageUri != null) {
            val src = runCatching { context.contentResolver.openInputStream(st.imageUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                ?: return false
            val ratio = src.width.toFloat() / src.height.coerceAtLeast(1).toFloat()
            val dw = if (ratio >= 1f) boxSz else boxSz * ratio
            val dh = if (ratio >= 1f) boxSz / ratio else boxSz
            c.drawBitmap(src, null, RectF(left, top, left + dw, top + dh), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            src.recycle()
        } else {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                textSize = boxSz * 0.58f
                textAlign = Paint.Align.CENTER
                color = AndroidColor.WHITE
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
// 2. מסך העריכה המתקדם בסגנון CapCut Pro (Multi-Track Timeline + WYSIWYG Preview + Tool Dock)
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
    val activeItem = remember(ui.inputQueue) {
        ui.inputQueue.firstOrNull { it.isVideo } ?: ui.inputQueue.firstOrNull()
    }

    LaunchedEffect(activeItem?.uri) {
        controller.loadTimelinePreview(activeItem)
    }

    if (activeItem == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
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
                    ) {
                        Icon(Icons.Rounded.Movie, null, tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    Text(
                        text = if (isEn) "Sonify CapCut-Style Pro Studio" else "עורך וידאו ואודיו מתקדם בסגנון CapCut",
                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (isEn) "Multi-Track Timeline • Split & Transitions • Timed RTL Text • Stickers & PiP • Music Mixer • Color Grading • Video → Audio"
                        else "ציר זמן רב-ערוצי • פיצול ומעברים • כותרות בעברית לפי זמן • מדבקות ולוגו • מיקסר מוזיקה • תיקון צבעים • וידאו ← אודיו",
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
        return
    }

    // --- Full Project State ---
    val initDurSec = (activeItem.durationMs / 1000f).coerceAtLeast(1f)
    var sourceDurationSec by remember(activeItem.uri) { mutableFloatStateOf(initDurSec) }
    var clips by remember(activeItem.uri) {
        mutableStateOf(listOf(CapCutClipSegment("c_0", 0f, initDurSec)))
    }
    var selectedClipIdx by remember(activeItem.uri) { mutableIntStateOf(0) }
    var textOverlays by remember(activeItem.uri) { mutableStateOf<List<CapCutTextOverlay>>(emptyList()) }
    var selectedTextId by remember(activeItem.uri) { mutableStateOf<String?>(null) }
    var stickerOverlays by remember(activeItem.uri) { mutableStateOf<List<CapCutStickerOverlay>>(emptyList()) }
    var selectedStickerId by remember(activeItem.uri) { mutableStateOf<String?>(null) }

    var transition by remember(activeItem.uri) { mutableStateOf(CapCutTransitionStyle.NONE) }
    var transitionSec by remember(activeItem.uri) { mutableFloatStateOf(0.5f) }
    var colorFilter by remember(activeItem.uri) { mutableStateOf(ConverterVideoColorFx.NONE) }
    var adjust by remember(activeItem.uri) { mutableStateOf(CapCutColorAdjust()) }
    var canvasRatio by remember(activeItem.uri) { mutableStateOf(ConverterAspectRatio.ORIGINAL) }
    var blurBgFill by remember(activeItem.uri) { mutableStateOf(true) }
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
    var activeDockTool by remember(activeItem.uri) { mutableStateOf(CapCutDockTool.EDIT) }
    var showVideoToAudioSheet by remember(activeItem.uri) { mutableStateOf(false) }

    // Undo / Redo
    var undoStack by remember(activeItem.uri) { mutableStateOf<List<CapCutUndoSnap>>(emptyList()) }
    var redoStack by remember(activeItem.uri) { mutableStateOf<List<CapCutUndoSnap>>(emptyList()) }

    fun pushUndo() {
        val snap = CapCutUndoSnap(clips, textOverlays, stickerOverlays, selectedClipIdx)
        if (undoStack.lastOrNull() != snap) {
            undoStack = (undoStack + snap).takeLast(25)
            redoStack = emptyList()
        }
    }

    fun doUndo() {
        val prev = undoStack.lastOrNull() ?: return
        redoStack = (redoStack + CapCutUndoSnap(clips, textOverlays, stickerOverlays, selectedClipIdx)).takeLast(25)
        undoStack = undoStack.dropLast(1)
        clips = prev.clips; textOverlays = prev.texts; stickerOverlays = prev.stickers
        selectedClipIdx = prev.selectedClipIdx.coerceIn(0, (prev.clips.size - 1).coerceAtLeast(0))
    }

    fun doRedo() {
        val next = redoStack.lastOrNull() ?: return
        undoStack = (undoStack + CapCutUndoSnap(clips, textOverlays, stickerOverlays, selectedClipIdx)).takeLast(25)
        redoStack = redoStack.dropLast(1)
        clips = next.clips; textOverlays = next.texts; stickerOverlays = next.stickers
        selectedClipIdx = next.selectedClipIdx.coerceIn(0, (next.clips.size - 1).coerceAtLeast(0))
    }

    // Pickers for Music Track & Image Sticker Overlay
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
                label = "IMG",
                imageUri = uri,
                startSec = 0f,
                endSec = min(5f, total)
            )
            selectedStickerId = newId
        }
    }

    // Derived timeline durations
    val totalTimelineSec = remember(clips) {
        clips.sumOf { it.effectiveDurationSec.toDouble() }.toFloat().coerceAtLeast(0.5f)
    }
    var playheadSec by remember(activeItem.uri) { mutableFloatStateOf(0f) }
    var isPlaying by remember(activeItem.uri) { mutableStateOf(false) }

    // Map project timeline time -> (clipIndex, sourceSec)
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
            val curSrc = (exoPlayer.currentPosition.coerceAtLeast(0L)) / 1000f
            // Find which clip we're in and map back to timeline seconds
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
                        val nextC = clips[foundIdx + 1]
                        exoPlayer.seekTo((nextC.sourceStartSec * 1000f).toLong())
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(CcBg)
    ) {
        // --- 1. CAPCUT TOP EXPORT BAR ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CcSurface)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Surface(
                onClick = onPickMedia,
                shape = RoundedCornerShape(8.dp),
                color = CcCard,
                border = BorderStroke(1.dp, CcBorder)
            ) {
                Row(modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Icons.Rounded.VideoLibrary, null, tint = CcCyan, modifier = Modifier.size(14.dp))
                    Text(activeItem.displayName.take(12), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }

            IconButton(onClick = { doUndo() }, enabled = undoStack.isNotEmpty(), modifier = Modifier.size(26.dp)) {
                Icon(Icons.Rounded.Undo, null, tint = if (undoStack.isNotEmpty()) Color.White else CcBorder, modifier = Modifier.size(16.dp))
            }
            IconButton(onClick = { doRedo() }, enabled = redoStack.isNotEmpty(), modifier = Modifier.size(26.dp)) {
                Icon(Icons.Rounded.Redo, null, tint = if (redoStack.isNotEmpty()) Color.White else CcBorder, modifier = Modifier.size(16.dp))
            }

            Spacer(Modifier.weight(1f))

            // Resolution/FPS quick cycle pill (CapCut signature!)
            Surface(
                onClick = {
                    exportHeightPx = when (exportHeightPx) {
                        720 -> 1080
                        1080 -> 1440
                        else -> 720
                    }
                },
                shape = RoundedCornerShape(8.dp),
                color = CcCard,
                border = BorderStroke(1.dp, CcBorder)
            ) {
                Text("${exportHeightPx}p•${exportFps}", color = Color(0xFFCBD5E1), fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp))
            }

            // Quick Video -> Audio Extractor pill
            Surface(
                onClick = { showVideoToAudioSheet = true },
                shape = RoundedCornerShape(8.dp),
                color = CcEmerald.copy(alpha = 0.22f),
                border = BorderStroke(1.dp, CcEmerald)
            ) {
                Text(if (isEn) "→MP3" else "←אודיו", color = CcEmerald, fontSize = 9.5.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp))
            }

            // CapCut Primary Export Button
            Button(
                onClick = {
                    exoPlayer.pause()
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
                            exportFps = exportFps
                        )
                    )
                },
                enabled = !ui.isRunning && clips.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = CcCyan, contentColor = Color.Black),
                shape = RoundedCornerShape(9.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Text(if (isEn) "Export ⬆" else "ייצא ⬆", fontSize = 11.sp, fontWeight = FontWeight.Black)
            }
        }

        // --- 2. SCROLLABLE WORKSPACE (Preview Stage + Multi-Track Timeline + Active Tool Controls) ---
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // A. Live Aspect-Ratio WYSIWYG Preview Stage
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
                    .height(206.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .border(1.dp, CcBorder, RoundedCornerShape(14.dp))
                    .clickable { togglePlay() },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(stageAspect, matchHeightConstraintsFirst = stageAspect < 1.3f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (blurBgFill && canvasRatio != ConverterAspectRatio.ORIGINAL) Color(0xFF101929) else Color.Black)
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
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                rotationZ = rotateDeg.toFloat()
                                scaleX = if (flipH) -1f else 1f
                                scaleY = if (flipV) -1f else 1f
                            }
                    )

                    // Live WYSIWYG Timed Text Overlays!
                    textOverlays.filter { playheadSec in it.startSec..it.endSec }.forEach { txt ->
                        val align = when (txt.position) {
                            CapCutOverlayPosition.TOP -> Alignment.TopCenter
                            CapCutOverlayPosition.CENTER -> Alignment.Center
                            CapCutOverlayPosition.BOTTOM -> Alignment.BottomCenter
                        }
                        val bgCol = if (txt.style == CapCutTextStyle.DARK_PILL) Color(0xCC0A101E) else Color.Transparent
                        val txtCol = if (txt.style == CapCutTextStyle.YELLOW_SUB) Color(0xFFFFE034) else Color(txt.textColorArgb)
                        Box(
                            modifier = Modifier
                                .align(align)
                                .padding(horizontal = 10.dp, vertical = 14.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(bgCol)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = txt.text,
                                color = txtCol,
                                fontSize = (13f * txt.sizeScale).coerceIn(10f, 24f).sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }
                    }

                    // Live WYSIWYG Timed Stickers!
                    stickerOverlays.filter { playheadSec in it.startSec..it.endSec }.forEach { st ->
                        val align = when (st.corner) {
                            WatermarkPosition.TOP_LEFT -> Alignment.TopStart
                            WatermarkPosition.TOP_RIGHT -> Alignment.TopEnd
                            WatermarkPosition.BOTTOM_LEFT -> Alignment.BottomStart
                            WatermarkPosition.BOTTOM_RIGHT -> Alignment.BottomEnd
                            WatermarkPosition.CENTER -> Alignment.Center
                        }
                        Surface(
                            color = Color.Black.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.align(align).padding(8.dp)
                        ) {
                            Text(
                                text = if (st.imageUri != null) "🖼 PiP" else st.label,
                                color = Color.White,
                                fontSize = (14f * st.sizeScale).coerceIn(11f, 24f).sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // Timecode & Active FX Badges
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
                    Surface(
                        color = CcPink.copy(alpha = 0.78f),
                        shape = RoundedCornerShape(7.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(7.dp)
                    ) {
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
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                }
            }

            // B. CapCut Transport Row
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
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    CcMiniPill("-1f") { exoPlayer.pause(); scrubTimeline(playheadSec - 0.04f) }
                    Surface(
                        onClick = { togglePlay() },
                        shape = CircleShape,
                        color = if (isPlaying) CcPink else CcCyan,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, tint = if (isPlaying) Color.White else Color.Black, modifier = Modifier.size(20.dp))
                        }
                    }
                    CcMiniPill("+1f") { exoPlayer.pause(); scrubTimeline(playheadSec + 0.04f) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        onClick = { splitClipAtPlayhead() },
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
                        controller.extractVideoSnapshot(mapTimelineToSource(playheadSec).second, asPng = true)
                    }
                }
            }

            // C. CAPCUT MULTI-TRACK STACKED TIMELINE (4 Aligned Tracks + Draggable Playhead!)
            CapCutMultiTrackTimeline(
                clips = clips,
                selectedClipIdx = selectedClipIdx,
                textOverlays = textOverlays,
                selectedTextId = selectedTextId,
                stickerOverlays = stickerOverlays,
                selectedStickerId = selectedStickerId,
                bgMusicName = bgMusicName,
                transition = transition,
                totalDurationSec = totalTimelineSec,
                playheadSec = playheadSec,
                thumbnails = preview?.videoThumbnails.orEmpty(),
                isEn = isEn,
                onScrub = { scrubTimeline(it) },
                onSelectClip = { idx ->
                    selectedClipIdx = idx
                    activeDockTool = CapCutDockTool.EDIT
                },
                onSelectText = { id ->
                    selectedTextId = id
                    activeDockTool = CapCutDockTool.TEXT
                },
                onSelectSticker = { id ->
                    selectedStickerId = id
                    activeDockTool = CapCutDockTool.OVERLAY
                },
                onTapAddMusic = {
                    activeDockTool = CapCutDockTool.AUDIO
                    musicPicker.launch(arrayOf("audio/*"))
                },
                onTapTransition = { activeDockTool = CapCutDockTool.TRANSITIONS }
            )

            // D. CONTEXTUAL TOOL WORKBENCH PANEL (Changes smoothly with Bottom Dock!)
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
                    CapCutDockTool.EDIT -> {
                        val cur = clips.getOrNull(selectedClipIdx) ?: clips.first()
                        Text(
                            text = "${if (isEn) "Clip" else "קטע"} #${selectedClipIdx + 1}/${clips.size} • ${formatCapCutTime(cur.effectiveDurationSec)}",
                            color = CcCyan, fontSize = 11.5.sp, fontWeight = FontWeight.Black
                        )
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            CcChip(if (isEn) "✂ Split" else "✂ פצל כאן", false, CcAmber) { splitClipAtPlayhead() }
                            CcChip(if (isEn) "⊕ Duplicate" else "⊕ שכפל", false, CcCyan) {
                                pushUndo()
                                val m = clips.toMutableList()
                                m.add(selectedClipIdx + 1, cur.copy(id = "dup_${System.nanoTime()}"))
                                clips = m
                            }
                            if (clips.size > 1) {
                                CcChip(if (isEn) "🗑 Delete" else "🗑 מחק קטע", false, CcRed) {
                                    pushUndo()
                                    val m = clips.toMutableList()
                                    m.removeAt(selectedClipIdx)
                                    clips = m
                                    selectedClipIdx = selectedClipIdx.coerceAtMost(m.lastIndex)
                                }
                                if (selectedClipIdx > 0) {
                                    CcChip("◀", false, CcViolet) {
                                        pushUndo()
                                        val m = clips.toMutableList()
                                        val t = m[selectedClipIdx - 1]; m[selectedClipIdx - 1] = m[selectedClipIdx]; m[selectedClipIdx] = t
                                        clips = m; selectedClipIdx--
                                    }
                                }
                                if (selectedClipIdx < clips.lastIndex) {
                                    CcChip("▶", false, CcViolet) {
                                        pushUndo()
                                        val m = clips.toMutableList()
                                        val t = m[selectedClipIdx + 1]; m[selectedClipIdx + 1] = m[selectedClipIdx]; m[selectedClipIdx] = t
                                        clips = m; selectedClipIdx++
                                    }
                                }
                            }
                        }
                        // Per-clip Speed + Reverse + Mute + Rotate
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf(0.25f, 0.5f, 1.0f, 1.5f, 2.0f, 3.0f).forEach { sp ->
                                CcChip("${sp}x", abs(cur.speed - sp) < 0.04f, CcCyan) {
                                    pushUndo()
                                    clips = clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(speed = sp) else c }
                                }
                            }
                            CcChip(if (isEn) "Rev ⏪" else "רוורס ⏪", cur.reverse, CcPink) {
                                pushUndo()
                                clips = clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(reverse = !c.reverse) else c }
                            }
                            CcChip(if (isEn) "Mute 🔇" else "השתק 🔇", cur.muted, CcRed) {
                                pushUndo()
                                clips = clips.mapIndexed { i, c -> if (i == selectedClipIdx) c.copy(muted = !c.muted) else c }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            CcChip("↻ ${rotateDeg}°", rotateDeg != 0, CcAmber) { rotateDeg = (rotateDeg + 90) % 360 }
                            CcChip(if (isEn) "Flip H ↔" else "מראה ↔", flipH, CcAmber) { flipH = !flipH }
                            CcChip(if (isEn) "Flip V ↕" else "היפוך ↕", flipV, CcAmber) { flipV = !flipV }
                            CcChip(if (isEn) "Extract Audio 🎵" else "חלץ אודיו בלבד 🎵", false, CcEmerald) { showVideoToAudioSheet = true }
                        }
                    }

                    CapCutDockTool.AUDIO -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (isEn) "Audio & Music Track Mixer" else "ערוץ אודיו ומוזיקת רקע", color = CcEmerald, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                            CcChip(if (isEn) "Video → MP3/WAV" else "וידאו ← אודיו", false, CcCyan) { showVideoToAudioSheet = true }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { musicPicker.launch(arrayOf("audio/*")) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = 5.dp)) {
                                Icon(Icons.Rounded.MusicNote, null, tint = CcEmerald, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (bgMusicName.isNotBlank()) "🎵 $bgMusicName" else (if (isEn) "Add Music / Voiceover Track" else "הוסף שיר רקע / קריינות מהמכשיר"), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (bgMusicUri != null) {
                                CcChip("✕", false, CcRed) { bgMusicUri = null; bgMusicName = "" }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${if (isEn) "Original Audio" else "שמע מקורי"}: ${if (muteOrigAudio) "MUTE" else "${(origAudioVol * 100).roundToInt()}%"}", color = Color.White, fontSize = 10.sp)
                            CcChip(if (isEn) "Mute Orig" else "השתק מקורי", muteOrigAudio, CcRed) { muteOrigAudio = !muteOrigAudio }
                        }
                        if (!muteOrigAudio) {
                            Slider(value = origAudioVol, onValueChange = { origAudioVol = it }, valueRange = 0f..2.0f, modifier = Modifier.height(22.dp))
                        }
                        if (bgMusicUri != null) {
                            Text("${if (isEn) "Added Music" else "מוזיקת רקע"}: ${(bgMusicVol * 100).roundToInt()}%", color = CcEmerald, fontSize = 10.sp)
                            Slider(value = bgMusicVol, onValueChange = { bgMusicVol = it }, valueRange = 0.05f..2.0f, modifier = Modifier.height(22.dp))
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            CcChip(if (isEn) "Normalize -14 LUFS" else "נרמול -14 LUFS", normalizeLufs, CcEmerald) { normalizeLufs = !normalizeLufs }
                            listOf(0f to "Fade 0", 1f to "Fade 1s", 2f to "Fade 2s").forEach { (f, lbl) ->
                                CcChip(lbl, abs(fadeInSec - f) < 0.05f, CcViolet) { fadeInSec = f; fadeOutSec = f }
                            }
                        }
                    }

                    CapCutDockTool.TEXT -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (isEn) "Timed Text & Captions (${textOverlays.size})" else "כותרות וטקסט לפי זמן (${textOverlays.size})", color = CcPink, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                            CcChip(if (isEn) "+ Add Text" else "+ הוסף טקסט", true, CcPink) {
                                pushUndo()
                                val id = "txt_${System.currentTimeMillis()}"
                                val st = playheadSec.coerceIn(0f, (totalTimelineSec - 0.5f).coerceAtLeast(0f))
                                val en = (st + 4f).coerceAtMost(totalTimelineSec)
                                textOverlays = textOverlays + CapCutTextOverlay(id, if (isEn) "Your Title" else "כותרת שלך", st, en)
                                selectedTextId = id
                            }
                        }
                        val activeTxt = textOverlays.firstOrNull { it.id == selectedTextId } ?: textOverlays.lastOrNull()
                        if (activeTxt == null) {
                            Text(if (isEn) "Tap '+ Add Text' to place Hebrew/English captions at the current playhead." else "לחץ '+ הוסף טקסט' כדי להוסיף כותרת בעברית/אנגלית בדיוק במיקום הסמן.", color = Color(0xFF94A3B8), fontSize = 10.5.sp)
                        } else {
                            fun updateTxt(transform: (CapCutTextOverlay) -> CapCutTextOverlay) {
                                textOverlays = textOverlays.map { if (it.id == activeTxt.id) transform(it) else it }
                            }
                            OutlinedTextField(
                                value = activeTxt.text,
                                onValueChange = { v -> updateTxt { it.copy(text = v) } },
                                label = { Text(if (isEn) "Caption Text" else "תוכן הכותרת (עברית/אנגלית)", fontSize = 10.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                CapCutTextStyle.entries.forEach { st ->
                                    CcChip(if (isEn) st.labelEn else st.labelHe, activeTxt.style == st, CcPink) { updateTxt { it.copy(style = st) } }
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                CapCutOverlayPosition.entries.forEach { pos ->
                                    CcChip(if (isEn) pos.labelEn else pos.labelHe, activeTxt.position == pos, CcCyan) { updateTxt { it.copy(position = pos) } }
                                }
                                listOf(
                                    AndroidColor.WHITE to "⚪",
                                    AndroidColor.rgb(0, 229, 255) to "🔵",
                                    AndroidColor.rgb(255, 46, 147) to "🟣",
                                    AndroidColor.rgb(255, 224, 52) to "🟡",
                                    AndroidColor.rgb(34, 197, 94) to "🟢"
                                ).forEach { (col, dot) ->
                                    CcChip(dot, activeTxt.textColorArgb == col, CcAmber) { updateTxt { it.copy(textColorArgb = col) } }
                                }
                                CcChip("🗑", false, CcRed) {
                                    pushUndo()
                                    textOverlays = textOverlays.filterNot { it.id == activeTxt.id }
                                    selectedTextId = textOverlays.lastOrNull()?.id
                                }
                            }
                            Text(
                                text = "${if (isEn) "Show" else "הופעה"}: ${formatCapCutTime(activeTxt.startSec)} → ${formatCapCutTime(activeTxt.endSec)} • ${if (isEn) "Size" else "גודל"}: ${String.format("%.1fx", activeTxt.sizeScale)}",
                                color = Color(0xFF94A3B8), fontSize = 10.sp, fontFamily = FontFamily.Monospace
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CcChip(if (isEn) "Start=Playhead" else "התחל בסמן", false, CcEmerald) {
                                    val ns = playheadSec.coerceIn(0f, (activeTxt.endSec - 0.3f).coerceAtLeast(0f))
                                    updateTxt { it.copy(startSec = ns) }
                                }
                                CcChip(if (isEn) "End=Playhead" else "סיים בסמן", false, CcCyan) {
                                    val ne = playheadSec.coerceIn((activeTxt.startSec + 0.3f).coerceAtMost(totalTimelineSec), totalTimelineSec)
                                    updateTxt { it.copy(endSec = ne) }
                                }
                                CcChip(if (isEn) "Full Video" else "כל הסרטון", false, CcViolet) {
                                    updateTxt { it.copy(startSec = 0f, endSec = totalTimelineSec) }
                                }
                            }
                            Slider(value = activeTxt.sizeScale, onValueChange = { v -> updateTxt { it.copy(sizeScale = v) } }, valueRange = 0.7f..1.8f, modifier = Modifier.height(22.dp))
                        }
                    }

                    CapCutDockTool.OVERLAY -> {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(if (isEn) "Stickers & Image PiP (${stickerOverlays.size})" else "מדבקות ותמונת לוגו (${stickerOverlays.size})", color = CcAmber, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                            CcChip(if (isEn) "+ Gallery PiP" else "+ תמונה/לוגו", true, CcCyan) {
                                stickerImgPicker.launch(arrayOf("image/*"))
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf("🔥", "🎵", "⚡", "❤️", "👑", "✨", "🎬", "LIVE", "NEW").forEach { sym ->
                                CcChip("+ $sym", false, CcAmber) {
                                    pushUndo()
                                    val id = "stk_${System.currentTimeMillis()}"
                                    val st = playheadSec.coerceIn(0f, (totalTimelineSec - 0.4f).coerceAtLeast(0f))
                                    stickerOverlays = stickerOverlays + CapCutStickerOverlay(id, sym, null, st, (st + 4f).coerceAtMost(totalTimelineSec))
                                    selectedStickerId = id
                                }
                            }
                        }
                        val activeStk = stickerOverlays.firstOrNull { it.id == selectedStickerId } ?: stickerOverlays.lastOrNull()
                        if (activeStk != null) {
                            fun updateStk(t: (CapCutStickerOverlay) -> CapCutStickerOverlay) {
                                stickerOverlays = stickerOverlays.map { if (it.id == activeStk.id) t(it) else it }
                            }
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                WatermarkPosition.entries.forEach { pos ->
                                    CcChip(if (isEn) pos.labelEn else pos.labelHe, activeStk.corner == pos, CcAmber) { updateStk { it.copy(corner = pos) } }
                                }
                                CcChip(if (isEn) "Full" else "כל הסרטון", false, CcEmerald) { updateStk { it.copy(startSec = 0f, endSec = totalTimelineSec) } }
                                CcChip("🗑", false, CcRed) {
                                    pushUndo()
                                    stickerOverlays = stickerOverlays.filterNot { it.id == activeStk.id }
                                    selectedStickerId = stickerOverlays.lastOrNull()?.id
                                }
                            }
                        }
                    }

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
                        Text("${if (isEn) "Brightness" else "בהירות"}: ${String.format("%+.2f", adjust.brightness)}  •  ${if (isEn) "Contrast" else "ניגודיות"}: ${String.format("%.2f", adjust.contrast)}", color = Color.White, fontSize = 10.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Slider(value = adjust.brightness, onValueChange = { adjust = adjust.copy(brightness = it) }, valueRange = -0.35f..0.35f, modifier = Modifier.weight(1f).height(22.dp))
                            Slider(value = adjust.contrast, onValueChange = { adjust = adjust.copy(contrast = it) }, valueRange = 0.6f..1.8f, modifier = Modifier.weight(1f).height(22.dp))
                        }
                        Text("${if (isEn) "Saturation" else "רוויה"}: ${String.format("%.2f", adjust.saturation)}  •  ${if (isEn) "Sharpness" else "חדות"}: ${String.format("%.1f", adjust.sharpness)}", color = Color.White, fontSize = 10.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Slider(value = adjust.saturation, onValueChange = { adjust = adjust.copy(saturation = it) }, valueRange = 0f..2.2f, modifier = Modifier.weight(1f).height(22.dp))
                            Slider(value = adjust.sharpness, onValueChange = { adjust = adjust.copy(sharpness = it) }, valueRange = 0f..2.0f, modifier = Modifier.weight(1f).height(22.dp))
                        }
                        CcChip(if (isEn) "Cinema Vignette ✓" else "וינייט קולנועי (הצללת פינות) ✓", adjust.vignette, CcViolet) { adjust = adjust.copy(vignette = !adjust.vignette) }
                    }

                    CapCutDockTool.CANVAS -> {
                        Text(if (isEn) "Aspect Ratio & Background Fill:" else "יחס מסך (קנבס) ומילוי רקע:", color = CcViolet, fontSize = 11.5.sp, fontWeight = FontWeight.Black)
                        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            ConverterAspectRatio.entries.forEach { ar ->
                                CcChip(if (isEn) ar.labelEn.substringBefore(" ") else ar.labelHe.substringBefore(" "), canvasRatio == ar, CcViolet) { canvasRatio = ar }
                            }
                        }
                        if (canvasRatio != ConverterAspectRatio.ORIGINAL) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CcChip(if (isEn) "Blur Video BG (Reels)" else "רקע וידאו מטושטש", blurBgFill, CcPink) { blurBgFill = true }
                                CcChip(if (isEn) "Black Bars (Cinema)" else "פסים שחורים", !blurBgFill, CcCyan) { blurBgFill = false }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(24 to "24fps", 30 to "30fps", 60 to "60fps").forEach { (fps, lbl) ->
                                CcChip(lbl, exportFps == fps, CcEmerald) { exportFps = fps }
                            }
                        }
                    }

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

        // --- 3. CAPCUT BOTTOM STUDIO TOOL DOCK ---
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
                val sel = activeDockTool == t
                val col = when (t) {
                    CapCutDockTool.EDIT -> CcCyan
                    CapCutDockTool.AUDIO -> CcEmerald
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
                    CapCutDockTool.TEXT -> Icons.Rounded.TextFields
                    CapCutDockTool.OVERLAY -> Icons.Rounded.AutoAwesome
                    CapCutDockTool.FILTERS -> Icons.Rounded.FilterVintage
                    CapCutDockTool.ADJUST -> Icons.Rounded.Tune
                    CapCutDockTool.CANVAS -> Icons.Rounded.AspectRatio
                    CapCutDockTool.TRANSITIONS -> Icons.Rounded.CompareArrows
                }
                Surface(
                    onClick = { activeDockTool = t },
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

    // Quick Video -> Audio Dialog directly inside CapCut Studio
    if (showVideoToAudioSheet) {
        var fmt by remember { mutableStateOf(ConverterAudioFormat.MP3) }
        var br by remember { mutableIntStateOf(320) }
        var fastCopy by remember { mutableStateOf(false) }
        var norm by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showVideoToAudioSheet = false },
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
                            CcChip(if (isEn) "Fast Lossless ⚡" else "חילוץ מהיר ⚡", fastCopy, CcAmber) { fastCopy = !fastCopy; if (fastCopy) norm = false }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showVideoToAudioSheet = false
                        SonifyProToolsEngine.runVideoToAudioExtractor(controller, activeItem, fmt, br, fastCopy, norm, 0f)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CcEmerald, contentColor = Color.Black),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(if (isEn) "Extract ${fmt.label}" else "חלץ ל-${fmt.label}", fontWeight = FontWeight.Black)
                }
            },
            dismissButton = {
                TextButton(onClick = { showVideoToAudioSheet = false }) { Text(if (isEn) "Cancel" else "ביטול", color = Color(0xFF94A3B8)) }
            }
        )
    }
}

@Composable
private fun CapCutMultiTrackTimeline(
    clips: List<CapCutClipSegment>,
    selectedClipIdx: Int,
    textOverlays: List<CapCutTextOverlay>,
    selectedTextId: String?,
    stickerOverlays: List<CapCutStickerOverlay>,
    selectedStickerId: String?,
    bgMusicName: String,
    transition: CapCutTransitionStyle,
    totalDurationSec: Float,
    playheadSec: Float,
    thumbnails: List<Bitmap>,
    isEn: Boolean,
    onScrub: (Float) -> Unit,
    onSelectClip: (Int) -> Unit,
    onSelectText: (String) -> Unit,
    onSelectSticker: (String) -> Unit,
    onTapAddMusic: () -> Unit,
    onTapTransition: () -> Unit
) {
    val safeDur = totalDurationSec.coerceAtLeast(0.5f)
    var trackWidthPx by remember { mutableIntStateOf(800) }
    val density = LocalDensity.current
    val latestDur by rememberUpdatedState(safeDur)
    val latestPlay by rememberUpdatedState(playheadSec)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0A0F1A))
                .border(1.dp, CcBorder, RoundedCornerShape(12.dp))
                .padding(8.dp)
                .onSizeChanged { if (it.width > 0) trackWidthPx = it.width }
                .pointerInput(safeDur) {
                    detectTapGestures { off ->
                        val frac = (off.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onScrub(frac * latestDur)
                    }
                }
                .pointerInput(safeDur) {
                    detectHorizontalDragGestures { change, dragAmount ->
                        change.consume()
                        val delta = (dragAmount / size.width.coerceAtLeast(1)) * latestDur
                        onScrub((latestPlay + delta).coerceIn(0f, latestDur))
                    }
                }
        ) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                // Ruler
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (i in 0..4) {
                        Text(formatCapCutTime((safeDur * i) / 4f), color = Color(0xFF7B8FA8), fontSize = 8.5.sp, fontFamily = FontFamily.Monospace)
                    }
                }

                // TRACK 1: Main Video Clips + Transition Diamonds
                Row(
                    modifier = Modifier.fillMaxWidth().height(48.dp),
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
                            val thumb = thumbnails.getOrNull((idx * thumbnails.size) / clips.size.coerceAtLeast(1))
                            if (thumb != null) {
                                Image(bitmap = thumb.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(), alpha = 0.52f)
                            }
                            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp), verticalArrangement = Arrangement.SpaceBetween) {
                                Text("🎬 #${idx + 1}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black, maxLines = 1)
                                val spdTxt = if (abs(clip.speed - 1f) > 0.04f) "${clip.speed}x" else formatCapCutTime(clip.effectiveDurationSec)
                                Text(spdTxt, color = CcCyan, fontSize = 8.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
                            }
                        }
                        if (idx < clips.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(if (transition != CapCutTransitionStyle.NONE) CcAmber else CcCard)
                                    .border(1.dp, CcAmber, RoundedCornerShape(4.dp))
                                    .clickable { onTapTransition() },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("◆", color = if (transition != CapCutTransitionStyle.NONE) Color.Black else CcAmber, fontSize = 9.sp)
                            }
                        }
                    }
                }

                // TRACK 2: Text Layers Bar
                if (textOverlays.isNotEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF121826))) {
                        textOverlays.forEach { txt ->
                            val startFrac = (txt.startSec / safeDur).coerceIn(0f, 0.96f)
                            val durFrac = ((txt.endSec - txt.startSec) / safeDur).coerceIn(0.08f, 1f - startFrac)
                            val xDp = with(density) { (startFrac * trackWidthPx).toDp() }
                            val wDp = with(density) { (durFrac * trackWidthPx).toDp() }
                            val sel = txt.id == selectedTextId
                            Box(
                                modifier = Modifier
                                    .offset(x = xDp)
                                    .width(wDp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(CcPink.copy(alpha = if (sel) 0.55f else 0.30f))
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

                // TRACK 3: Stickers / PiP Layers Bar
                if (stickerOverlays.isNotEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF121826))) {
                        stickerOverlays.forEach { st ->
                            val startFrac = (st.startSec / safeDur).coerceIn(0f, 0.96f)
                            val durFrac = ((st.endSec - st.startSec) / safeDur).coerceIn(0.08f, 1f - startFrac)
                            val xDp = with(density) { (startFrac * trackWidthPx).toDp() }
                            val wDp = with(density) { (durFrac * trackWidthPx).toDp() }
                            val sel = st.id == selectedStickerId
                            Box(
                                modifier = Modifier
                                    .offset(x = xDp)
                                    .width(wDp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(CcAmber.copy(alpha = if (sel) 0.55f else 0.28f))
                                    .border(1.dp, CcAmber, RoundedCornerShape(5.dp))
                                    .clickable { onSelectSticker(st.id) }
                                    .padding(horizontal = 4.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text("✨ ${st.label}", color = Color.White, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }
                }

                // TRACK 4: Audio / Background Music Track
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (bgMusicName.isNotBlank()) CcEmerald.copy(alpha = 0.24f) else Color(0xFF111A29))
                        .border(1.dp, if (bgMusicName.isNotBlank()) CcEmerald else CcBorder, RoundedCornerShape(6.dp))
                        .clickable { onTapAddMusic() }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.MusicNote, null, tint = CcEmerald, modifier = Modifier.size(13.dp))
                    Text(
                        text = if (bgMusicName.isNotBlank()) "🎵 $bgMusicName" else (if (isEn) "+ Tap to add Audio / Music Track" else "+ לחץ להוספת ערוץ אודיו / מוזיקת רקע"),
                        color = if (bgMusicName.isNotBlank()) Color.White else Color(0xFF94A3B8),
                        fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Full-Height White Playhead Needle across all 4 Tracks!
            val playFrac = (playheadSec / safeDur).coerceIn(0f, 1f)
            val needleX = with(density) { (playFrac * (trackWidthPx - 16).coerceAtLeast(1)).toDp() }
            Box(
                modifier = Modifier
                    .offset(x = needleX)
                    .width(2.5.dp)
                    .matchParentSize()
                    .background(Color.White)
            )
        }
    }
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
        Text(label, color = if (active) Color.White else Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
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
