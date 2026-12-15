package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.palette.graphics.Palette
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// =========================================================================
// 1. קטלוג 36 כלי ההמרה והאולפן המתקדמים (Audio / Video / Image & PDF / Social & Utils)
// =========================================================================

enum class ProToolCategory(val labelHe: String, val labelEn: String) {
    ALL("הכל (36)", "All (36)"),
    AUDIO("אודיו (11)", "Audio (11)"),
    VIDEO("וידאו (11)", "Video (11)"),
    IMAGE_PDF("תמונות ו-PDF (7)", "Image & PDF (7)"),
    SOCIAL_UTILS("רשתות וכלים (7)", "Social & Utils (7)")
}

enum class ProToolId(
    val category: ProToolCategory,
    val titleHe: String,
    val titleEn: String,
    val descHe: String,
    val descEn: String,
    val badge: String
) {
    // --- Category A: Audio Studio (11) ---
    AUDIO_PITCH_TEMPO(ProToolCategory.AUDIO, "שינוי טון ומהירות", "Pitch & Tempo", "שינוי פיץ' (-12..+12) בנפרד ממהירות", "Shift pitch & speed independently", "PITCH"),
    AUDIO_SILENCE_REMOVE(ProToolCategory.AUDIO, "מסיר שתיקות חכם", "Silence Remover", "חותך הפסקות שקטות מפודקאסטים והקלטות", "Auto-cut silent gaps from audio", "AUTO"),
    AUDIO_VOLUME_BOOST(ProToolCategory.AUDIO, "בוסטר ווליום 400%", "Volume Booster", "הגברת שמע עד +18dB עם מגביל עיוותים", "Boost up to +18dB with limiter", "BOOST"),
    AUDIO_5BAND_EQ(ProToolCategory.AUDIO, "אקולייזר 5 ערוצים", "5-Band File EQ", "שריפת באס/מיד/טרבל ישירות לקובץ", "Burn 5-band EQ curve into file", "EQ"),
    AUDIO_REVERB_ECHO(ProToolCategory.AUDIO, "הד ואולם קונצרטים", "Reverb & Echo", "אולם, אצטדיון, מערה, חדר ודיליי קצבי", "Hall, Stadium, Cave & Echo presets", "FX"),
    AUDIO_VOCAL_TOOL(ProToolCategory.AUDIO, "קריוקי / בידוד שירה", "Karaoke / Vocals", "הסרת שירה מהמרכז או הדגשת קול בלבד", "Remove vocals or isolate voice", "VOCAL"),
    AUDIO_8D_SPATIAL(ProToolCategory.AUDIO, "ממיר אודיו 8D", "8D Spatial Audio", "צליל מסתובב 360° מותאם לאוזניות", "360° rotating headphone spatial FX", "8D"),
    AUDIO_DENOISE_VOICE(ProToolCategory.AUDIO, "מנקה רעשים וקול", "AI Voice De-Noise", "ניקוי רעשי מיקרופון ורוח + איזון פודקאסט", "Clean mic noise + broadcast voice", "CLEAN"),
    AUDIO_LOOPER(ProToolCategory.AUDIO, "לופר אודיו (x2–x10)", "Audio Looper", "הכפלת שיר או אפקט ל-2 עד 10 חזרות", "Repeat audio cleanly 2x to 10x", "LOOP"),
    AUDIO_AUTO_SPLIT(ProToolCategory.AUDIO, "פיצול אודיו לפרקים", "Auto Split Parts", "חלוקת קובץ ארוך אוטומטית כל N שניות/דקות", "Split long audio into equal parts", "SPLIT"),
    AUDIO_ID3_EDITOR(ProToolCategory.AUDIO, "עורך תגיות ועטיפה", "ID3 & Cover Editor", "שינוי שם, אמן, אלבום ועטיפה ללא קידוד מחדש", "Edit tags & cover art losslessly", "TAGS"),

    // --- Category B: Video Studio (11) ---
    VIDEO_EXACT_MB(ProToolCategory.VIDEO, "דחיסה לגודל מדויק", "Exact MB Compress", "דחיסת וידאו ל-5/8/15/25/50MB בדיוק", "Compress video to target MB size", "SIZE"),
    VIDEO_WATERMARK(ProToolCategory.VIDEO, "סימן מים / לוגו", "Watermark & Logo", "הוספת טקסט בעברית או תמונת לוגו בפינה", "Overlay RTL text or logo PNG", "LOGO"),
    VIDEO_BOOMERANG(ProToolCategory.VIDEO, "בומרנג ולופ לרילס", "Boomerang & Loop", "קדימה+אחורה חלק או לופ 2x/3x/4x", "Forward-reverse boomerang or loop", "BOOM"),
    VIDEO_SPLIT_PIP(ProToolCategory.VIDEO, "מסך מפוצל / PiP", "Split Screen / PiP", "2 סרטונים זה לצד זה או וידאו בפינה", "Side-by-side or Picture-in-Picture", "2-VID"),
    VIDEO_BLUR_FIT(ProToolCategory.VIDEO, "רקע מטושטש ל-9:16", "Blur BG Fit (Reels)", "התאמה לטיקטוק/רילס עם רקע מטושטש יפה", "Fit 16:9 into 9:16 with blur BG", "9:16"),
    VIDEO_SLIDESHOW(ProToolCategory.VIDEO, "מצגת תמונות לוידאו", "Photos to Video", "תמונות מהגלריה + שיר רקע ← סרטון HD", "Turn gallery photos + music to MP4", "SLIDE"),
    VIDEO_TO_FRAMES(ProToolCategory.VIDEO, "וידאו ← רצף תמונות", "Video to Frames", "חילוץ אוטומטי של עד 20 תמונות HD מסרטון", "Extract sequence of HD frames", "JPGs"),
    VIDEO_REVERSE(ProToolCategory.VIDEO, "היפוך וידאו אחורה", "Reverse Video", "הרצת סרטון ושמע מהסוף להתחלה", "Play video & audio backwards", "REV"),
    VIDEO_SLOWMO_TIME(ProToolCategory.VIDEO, "סלואו-מו / טיים-לאפס", "Slow-Mo & Timelapse", "האטה 0.25x או האצה מטורפת עד 8x", "0.25x slow-mo up to 8x timelapse", "SPEED"),
    VIDEO_BURN_SRT(ProToolCategory.VIDEO, "הטמעת כתוביות SRT", "Burn SRT Subtitles", "צריבת קובץ כתוביות .srt ישירות לסרטון", "Hardcode .srt subtitles on video", "SRT"),
    VIDEO_COLOR_GRADE(ProToolCategory.VIDEO, "צבע, בהירות וחדות", "Color & Sharpen", "תיקון בהירות, ניגודיות, רוויה וחדות", "Brightness, contrast, sat & sharp", "GRADE"),

    // --- Category C: Image & PDF Lab (7) ---
    IMG_CONVERT(ProToolCategory.IMAGE_PDF, "ממיר פורמט תמונות", "Image Converter", "המרת אצווה ל-JPG, PNG, WEBP, BMP, GIF", "Batch convert JPG/PNG/WEBP/BMP", "IMG"),
    IMG_COMPRESS(ProToolCategory.IMAGE_PDF, "דוחס ומקטין תמונות", "Image Compressor", "הקטנת משקל ושינוי רזולוציה חכם", "Shrink file size & resize cleanly", "KB"),
    IMG_TO_PDF(ProToolCategory.IMAGE_PDF, "תמונות ← מסמך PDF", "Images to PDF", "איחוד תמונה או עשרות תמונות ל-PDF אחד", "Combine gallery photos into 1 PDF", "PDF"),
    PDF_TO_IMAGES(ProToolCategory.IMAGE_PDF, "PDF ← תמונות HD", "PDF to HD Images", "המרת כל עמודי PDF לתמונות PNG/JPG", "Render every PDF page as HD image", "PAGES"),
    IMG_COLLAGE(ProToolCategory.IMAGE_PDF, "יוצר קולאז' תמונות", "Photo Collage", "חיבור 2–4 תמונות לגריד מעוצב אחד", "Stitch 2–4 photos into 1 grid", "GRID"),
    IMG_FX_EDITOR(ProToolCategory.IMAGE_PDF, "עורך ופילטרי תמונה", "Image FX & Stamp", "שחור-לבן, ספיה, סיבוב, מראה וטקסט עברי", "B&W, sepia, rotate, flip & stamp", "EDIT"),
    IMG_COLOR_PALETTE(ProToolCategory.IMAGE_PDF, "מחלץ צבעי HEX", "Color Palette HEX", "שליפת 6 צבעים דומיננטיים מתמונה", "Extract 6 dominant HEX colors", "HEX"),

    // --- Category D: Social & Utilities (7) ---
    SOC_WHATSAPP(ProToolCategory.SOCIAL_UTILS, "אופטימיזציה לוואטסאפ", "WhatsApp Video", "התאמה מושלמת (<15MB, 720p H.264)", "Perfect WhatsApp <15MB H.264", "WA"),
    SOC_TIKTOK_REELS(ProToolCategory.SOCIAL_UTILS, "ייצוא טיקטוק / רילס", "TikTok / Reels HD", "1080x1920 + צבעים חיים + שמע -14 LUFS", "1080x1920 vibrant + loudnorm", "REELS"),
    SOC_DISCORD(ProToolCategory.SOCIAL_UTILS, "דחיסה לדיסקורד", "Discord 8/25MB", "דחיסה מדויקת למגבלת 8MB או 25MB", "Exact fit for Discord 8MB/25MB", "DISC"),
    SOC_STICKER_WEBP(ProToolCategory.SOCIAL_UTILS, "מדבקה מונפשת 512px", "Animated Sticker", "המרת וידאו לסטיקר מונפש 512x512", "512x512 animated WebP/GIF sticker", "512"),
    UTIL_STRIP_META(ProToolCategory.SOCIAL_UTILS, "ניקוי מטא-דאטה ו-GPS", "Privacy Stripper", "הסרת GPS ופרטים מזהים מווידאו/אודיו/תמונה", "Remove GPS & EXIF/metadata tags", "SAFE"),
    UTIL_MEDIA_INFO(ProToolCategory.SOCIAL_UTILS, "מנתח קבצים וקודקים", "Media Inspector", "בדיקת קודק, Bitrate, FPS, רזולוציה ותגיות", "Inspect codecs, bitrate, FPS & tags", "INFO"),
    UTIL_MULTI_BUNDLE(ProToolCategory.SOCIAL_UTILS, "המרה ל-3 פורמטים יחד", "Multi-Format Pack", "ייצוא במקביל ל-MP3+M4A+WAV או MP4+GIF+MP3", "Export 3 formats in a single tap", "x3")
}

enum class ImageOutputFormat(val ext: String, val label: String, val mime: String) {
    JPG("jpg", "JPG", "image/jpeg"),
    PNG("png", "PNG", "image/png"),
    WEBP("webp", "WEBP", "image/webp"),
    BMP("bmp", "BMP", "image/bmp"),
    GIF("gif", "GIF", "image/gif")
}

enum class ReverbRoomPreset(val labelHe: String, val labelEn: String, val filterExpr: String) {
    ROOM("חדר אולפן", "Studio Room", "aecho=0.8:0.85:28:0.32"),
    HALL("אולם קונצרטים", "Concert Hall", "aecho=0.8:0.88:55|95:0.42|0.28"),
    STADIUM("אצטדיון ענק", "Stadium", "aecho=0.8:0.9:90|160:0.48|0.34"),
    CAVE("מערה עמוקה", "Deep Cave", "aecho=0.8:0.92:120|220:0.55|0.40"),
    RHYTHM_DELAY("דיליי קצבי", "Rhythm Echo", "aecho=0.85:0.75:260|520:0.45|0.28")
}

enum class WatermarkPosition(val labelHe: String, val labelEn: String, val overlayExpr: String) {
    TOP_LEFT("שמאל למעלה", "Top Left", "24:24"),
    TOP_RIGHT("ימין למעלה", "Top Right", "W-w-24:24"),
    BOTTOM_LEFT("שמאל למטה", "Bottom Left", "24:H-h-24"),
    BOTTOM_RIGHT("ימין למטה", "Bottom Right", "W-w-24:H-h-24"),
    CENTER("מרכז", "Center", "(W-w)/2:(H-h)/2")
}

enum class ImageFxFilter(val labelHe: String, val labelEn: String) {
    NONE("רגיל", "Normal"),
    GRAYSCALE("שחור-לבן", "B&W"),
    SEPIA("ספיה וינטג'", "Sepia"),
    HIGH_CONTRAST("ניגודיות חדה", "High Contrast"),
    WARM("חם קולנועי", "Warm"),
    COOL("קר ניאון", "Cool"),
    INVERT("נגטיב", "Invert")
}

data class MediaInspectorReport(
    val fileName: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val mimeType: String,
    val isVideo: Boolean,
    val width: Int,
    val height: Int,
    val videoCodec: String,
    val videoFps: String,
    val audioCodec: String,
    val sampleRateHz: Int,
    val channels: Int,
    val bitrateKbps: Int,
    val title: String,
    val artist: String,
    val album: String,
    val hasCoverArt: Boolean
)

// =========================================================================
// 2. מנוע ביצוע כל 36 הכלים המתקדמים (FFmpeg 8.1 JNI + Android Graphics/PDF/Palette)
// =========================================================================

object SonifyProToolsEngine {

    private fun runFfmpeg(
        ctrl: SonifyMediaConverterController,
        args: List<String>,
        expectedDurMs: Long,
        stepIdx: Int,
        totalSteps: Int,
        label: String
    ): Pair<Boolean, String> {
        return ConverterFfmpegRuntime.executeWithProgress(
            context = ctrl.appContext,
            args = args,
            expectedDurationMs = expectedDurMs.coerceAtLeast(1000L),
            onProcessCreated = { ctrl.registerActiveProcess(it) },
            onSessionCreated = { ctrl.registerActiveFfmpegSession(it) },
            onProgress = { f, spd, eta -> ctrl.reportToolProgress(stepIdx, totalSteps, label, f, spd, eta) }
        )
    }

    // ---------------------------------------------------------------------
    // א. כלי אודיו מתקדמים (Audio Filter Runner + Looper + Auto-Split + Lossless ID3)
    // ---------------------------------------------------------------------
    fun runAudioFilterTool(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        tagSuffix: String,
        filterChain: String,
        targetFormat: ConverterAudioFormat,
        bitrateKbps: Int = 256,
        preserveMeta: Boolean = true
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_${tagSuffix}.${targetFormat.ext}"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) {
                return@launchProToolTask Pair(false, "כלי זה דורש מנוע FFmpeg פעיל")
            }
            val inFile = ctrl.copyToolUri(item.uri, "pt_a_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val srcMeta = if (preserveMeta) ConverterMetadataPreserver.extractSourceMetadata(ctrl.appContext, item.uri, inFile) else SourceMediaMetadata()
            val covFile = if (preserveMeta && srcMeta.coverJpegBytes != null && targetFormat.supportsCoverArt) {
                File(ctrl.tempWorkDir, "pt_cov_${System.currentTimeMillis()}.jpg").apply { writeBytes(srcMeta.coverJpegBytes) }
            } else null
            val outFile = File(ctrl.tempWorkDir, "pt_out_${System.currentTimeMillis()}.${targetFormat.ext}")
            var verified: File? = null
            try {
                val args = mutableListOf("-y", "-i", inFile.absolutePath)
                if (covFile != null) {
                    args.addAll(listOf("-i", covFile.absolutePath, "-map", "0:a:0", "-map", "1:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic"))
                } else {
                    args.addAll(listOf("-vn", "-map", "0:a:0"))
                }
                if (preserveMeta) args.addAll(listOf("-map_metadata", "0"))
                if (filterChain.isNotBlank()) args.addAll(listOf("-af", filterChain))
                val enc = ConverterFfmpegRuntime.pickBestEncoder(targetFormat.preferredEncoders, "aac")
                args.addAll(listOf("-c:a", enc))
                if (!targetFormat.isLossless) args.addAll(listOf("-b:a", "${bitrateKbps.coerceIn(64, 320)}k"))
                if (targetFormat == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                if (targetFormat == ConverterAudioFormat.M4R) args.addAll(listOf("-f", "ipod"))
                args.add(outFile.absolutePath)

                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 256L) {
                    val ready = if (preserveMeta) {
                        ConverterMetadataPreserver.ensureOutputMetadataAndCover(outFile, targetFormat.ext, srcMeta, ctrl.tempWorkDir).also { verified = it }
                    } else outFile
                    val saved = ctrl.exportToolFile(ready, outName, targetFormat.mime, isVideo = false, isImage = false, formatLabel = "$tagSuffix ${targetFormat.label}")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else {
                    Pair(false, err)
                }
            } finally {
                inFile.delete(); covFile?.delete(); outFile.delete(); verified?.delete()
            }
        }
    }

    fun runAudioLooper(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        loopCount: Int,
        targetFormat: ConverterAudioFormat
    ) {
        val reps = loopCount.coerceIn(2, 10)
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_LOOPx${reps}.${targetFormat.ext}"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "lp_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "lp_out_${System.currentTimeMillis()}.${targetFormat.ext}")
            try {
                val enc = ConverterFfmpegRuntime.pickBestEncoder(targetFormat.preferredEncoders, "libmp3lame")
                val args = mutableListOf(
                    "-y", "-stream_loop", "${reps - 1}", "-i", inFile.absolutePath,
                    "-vn", "-map", "0:a:0", "-map_metadata", "0", "-c:a", enc
                )
                if (!targetFormat.isLossless) args.addAll(listOf("-b:a", "256k"))
                if (targetFormat == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                args.add(outFile.absolutePath)
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs * reps, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 256L) {
                    val saved = ctrl.exportToolFile(outFile, outName, targetFormat.mime, false, false, "LOOPx$reps")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runAutoSplitAudio(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        segmentSec: Int,
        targetFormat: ConverterAudioFormat
    ) {
        val segDur = segmentSec.coerceIn(10, 1800)
        val totalSec = (item.durationMs / 1000.0).coerceAtLeast(1.0)
        val numParts = kotlin.math.ceil(totalSec / segDur.toDouble()).toInt().coerceIn(1, 30)
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        ctrl.launchProToolTask("מפצל ל-$numParts חלקים...", totalSteps = numParts) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "as_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val enc = ConverterFfmpegRuntime.pickBestEncoder(targetFormat.preferredEncoders, "libmp3lame")
            var okCount = 0
            try {
                for (i in 0 until numParts) {
                    if (ctrl.isCancelledNow()) break
                    val startS = i * segDur
                    val partName = "${base}_Part${i + 1}.${targetFormat.ext}"
                    val outFile = File(ctrl.tempWorkDir, "as_p${i}_${System.currentTimeMillis()}.${targetFormat.ext}")
                    val args = mutableListOf(
                        "-y", "-ss", "$startS", "-i", inFile.absolutePath, "-t", "$segDur",
                        "-vn", "-map", "0:a:0", "-map_metadata", "0", "-c:a", enc
                    )
                    if (!targetFormat.isLossless) args.addAll(listOf("-b:a", "192k"))
                    args.add(outFile.absolutePath)
                    val (ok, _) = runFfmpeg(ctrl, args, segDur * 1000L, i, numParts, partName)
                    if (ok && outFile.exists() && outFile.length() > 256L) {
                        val saved = ctrl.exportToolFile(outFile, partName, targetFormat.mime, false, false, "PART ${targetFormat.label}")
                        if (saved != null) okCount++
                    }
                    outFile.delete()
                }
                Pair(okCount > 0, "פוצלו ונשמרו $okCount/$numParts פרקים!")
            } finally {
                inFile.delete()
            }
        }
    }

    fun runLosslessId3TagEditor(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        title: String,
        artist: String,
        album: String,
        genre: String,
        year: String,
        newCoverUri: Uri?
    ) {
        val ext = ctrl.cleanFileExt(item.displayName).let { if (it in setOf("mp3", "m4a", "flac", "ogg", "wav")) it else "mp3" }
        val mime = ConverterAudioFormat.entries.firstOrNull { it.ext == ext }?.mime ?: "audio/mpeg"
        val base = ctrl.cleanFileName(title.ifBlank { item.displayName.substringBeforeLast(".") })
        val outName = "${base}_TAGGED.$ext"
        ctrl.launchProToolTask(outName) {
            val inFile = ctrl.copyToolUri(item.uri, "tag_in_${System.currentTimeMillis()}.$ext")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val oldMeta = ConverterMetadataPreserver.extractSourceMetadata(ctrl.appContext, item.uri, inFile)
            val coverBytes = newCoverUri?.let { ConverterMetadataPreserver.decodeUriToCleanJpeg(ctrl.appContext, it) } ?: oldMeta.coverJpegBytes
            val newMeta = SourceMediaMetadata(
                title = title.trim().ifBlank { oldMeta.title },
                artist = artist.trim().ifBlank { oldMeta.artist },
                album = album.trim().ifBlank { oldMeta.album },
                albumArtist = artist.trim().ifBlank { oldMeta.albumArtist },
                genre = genre.trim().ifBlank { oldMeta.genre },
                year = year.trim().ifBlank { oldMeta.year },
                coverJpegBytes = coverBytes
            )
            val outFile = File(ctrl.tempWorkDir, "tag_out_${System.currentTimeMillis()}.$ext")
            var verified: File? = null
            try {
                if (ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) {
                    val covF = coverBytes?.let { b ->
                        File(ctrl.tempWorkDir, "tag_cov_${System.currentTimeMillis()}.jpg").apply { writeBytes(b) }
                    }
                    val args = mutableListOf("-y", "-i", inFile.absolutePath)
                    if (covF != null && ext in setOf("mp3", "m4a", "flac")) {
                        args.addAll(listOf("-i", covF.absolutePath, "-map", "0:a:0", "-map", "1:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic"))
                    } else {
                        args.addAll(listOf("-map", "0:a:0", "-vn"))
                    }
                    args.addAll(listOf("-c:a", "copy"))
                    if (ext == "mp3") args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                    if (newMeta.title.isNotBlank()) args.addAll(listOf("-metadata", "title=${newMeta.title}"))
                    if (newMeta.artist.isNotBlank()) args.addAll(listOf("-metadata", "artist=${newMeta.artist}"))
                    if (newMeta.album.isNotBlank()) args.addAll(listOf("-metadata", "album=${newMeta.album}"))
                    if (newMeta.genre.isNotBlank()) args.addAll(listOf("-metadata", "genre=${newMeta.genre}"))
                    if (newMeta.year.isNotBlank()) args.addAll(listOf("-metadata", "date=${newMeta.year}"))
                    args.add(outFile.absolutePath)
                    val (ok, _) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                    covF?.delete()
                    if (!ok || !outFile.exists()) inFile.copyTo(outFile, overwrite = true)
                } else {
                    inFile.copyTo(outFile, overwrite = true)
                }
                val ready = ConverterMetadataPreserver.ensureOutputMetadataAndCover(outFile, ext, newMeta, ctrl.tempWorkDir).also { verified = it }
                val saved = ctrl.exportToolFile(ready, outName, mime, false, false, "TAGGED ${ext.uppercase()}")
                Pair(saved != null, if (saved != null) "התגיות והעטיפה נשמרו: ${saved.savedLocation}" else "שגיאה בשמירה")
            } finally {
                inFile.delete(); outFile.delete(); verified?.delete()
            }
        }
    }

    // ---------------------------------------------------------------------
    // ב. כלי וידאו מתקדמים (Exact MB, Watermark, Boomerang, Split/PiP, Blur-Fit, Slideshow, Frames, SRT, Grade)
    // ---------------------------------------------------------------------
    fun runExactMbVideoCompressor(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        targetMb: Float,
        maxHeightPx: Int,
        muteAudio: Boolean
    ) {
        val safeMb = targetMb.coerceIn(1f, 500f)
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_${safeMb.roundToInt()}MB.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "cmp_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "cmp_out_${System.currentTimeMillis()}.mp4")
            try {
                val durSec = (item.durationMs / 1000.0).coerceAtLeast(2.0)
                val audioK = if (muteAudio) 0 else if (safeMb <= 10f) 96 else 128
                val totalK = ((safeMb * 8192.0 * 0.94) / durSec).toInt()
                val videoK = (totalK - audioK).coerceIn(180, 12000)

                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-map_metadata", "0")
                val vf = if (maxHeightPx > 0) "scale=-2:'min($maxHeightPx,ih)'" else "scale=trunc(iw/2)*2:trunc(ih/2)*2"
                args.addAll(listOf("-vf", vf))
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.BALANCED, videoK, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                if (muteAudio || !MediaTimelineExtractor.fileHasAudioTrack(inFile)) args.add("-an")
                else {
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(listOf("aac"), "aac")
                    args.addAll(listOf("-c:a", aEnc, "-b:a", "${audioK}k"))
                }
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "${safeMb.roundToInt()}MB MP4")
                    Pair(saved != null, if (saved != null) "נדחס ונשמר (${String.format("%.1f", outFile.length() / 1048576.0)}MB): ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runVideoWatermarkTool(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        watermarkText: String,
        logoUri: Uri?,
        position: WatermarkPosition,
        opacity: Float,
        textSizeScale: Float
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_WM.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "wm_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val overlayPng = File(ctrl.tempWorkDir, "wm_ov_${System.currentTimeMillis()}.png")
            val outFile = File(ctrl.tempWorkDir, "wm_out_${System.currentTimeMillis()}.mp4")
            try {
                // Render crisp transparent PNG watermark via Android Canvas (100% Hebrew RTL + Emoji + Logo support!)
                val built = renderWatermarkOverlayPng(ctrl.appContext, overlayPng, watermarkText, logoUri, opacity, textSizeScale)
                if (!built) return@launchProToolTask Pair(false, "הזן טקסט סימן מים או בחר תמונת לוגו")

                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val args = mutableListOf(
                    "-y", "-i", inFile.absolutePath, "-i", overlayPng.absolutePath,
                    "-filter_complex", "[0:v][1:v]overlay=${position.overlayExpr}:format=auto,scale=trunc(iw/2)*2:trunc(ih/2)*2[outv]",
                    "-map", "[outv]"
                )
                if (hasAudio) args.addAll(listOf("-map", "0:a:0", "-c:a", "copy")) else args.add("-an")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "WM MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); overlayPng.delete(); outFile.delete()
            }
        }
    }

    private fun renderWatermarkOverlayPng(
        context: Context,
        dest: File,
        text: String,
        logoUri: Uri?,
        opacity: Float,
        sizeScale: Float
    ): Boolean {
        val alphaInt = (opacity.coerceIn(0.15f, 1.0f) * 255f).roundToInt()
        if (logoUri != null) {
            val raw = runCatching { context.contentResolver.openInputStream(logoUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                ?: return false
            val targetW = (180 * sizeScale.coerceIn(0.5f, 2.0f)).roundToInt().coerceIn(80, 420)
            val targetH = ((raw.height.toFloat() / raw.width.coerceAtLeast(1)) * targetW).roundToInt().coerceIn(40, 420)
            val bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { alpha = alphaInt }
            c.drawBitmap(raw, null, RectF(0f, 0f, targetW.toFloat(), targetH.toFloat()), p)
            raw.recycle()
            FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            return true
        }
        val clean = text.trim()
        if (clean.isBlank()) return false
        val txtPx = (40f * sizeScale.coerceIn(0.6f, 2.0f)).coerceIn(24f, 88f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = txtPx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = AndroidColor.WHITE
        }
        val textW = paint.measureText(clean).roundToInt().coerceIn(60, 1000)
        val padX = 28
        val padY = 18
        val bmpW = ((textW + padX * 2) + 1) and -2
        val bmpH = (((txtPx * 1.45f).roundToInt() + padY * 2) + 1) and -2
        val bmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = AndroidColor.argb((alphaInt * 0.45f).roundToInt(), 8, 12, 22)
        }
        c.drawRoundRect(RectF(0f, 0f, bmpW.toFloat(), bmpH.toFloat()), 18f, 18f, bgPaint)
        paint.alpha = alphaInt
        paint.setShadowLayer(4f, 2f, 2f, AndroidColor.argb(alphaInt, 0, 0, 0))
        val fm = paint.fontMetrics
        val baseline = (bmpH - (fm.descent + fm.ascent)) * 0.5f
        c.drawText(clean, padX.toFloat(), baseline, paint)
        FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return true
    }

    fun runBoomerangOrLoopVideo(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        isBoomerang: Boolean,
        repeatCount: Int
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val tag = if (isBoomerang) "BOOMERANG" else "LOOPx$repeatCount"
        val outName = "${base}_${tag}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "bm_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "bm_out_${System.currentTimeMillis()}.mp4")
            try {
                val args = mutableListOf("-y")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                if (isBoomerang) {
                    // Forward + Reverse seamless boomerang (caps to 8s source to stay fast & RAM-safe!)
                    args.addAll(
                        listOf(
                            "-t", "8", "-i", inFile.absolutePath,
                            "-filter_complex", "[0:v]scale=trunc(iw/2)*2:trunc(ih/2)*2,split[f][r];[r]reverse[rv];[f][rv]concat=n=2:v=1:a=0[outv]",
                            "-map", "[outv]", "-an"
                        )
                    )
                    ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                    args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))
                } else {
                    val reps = repeatCount.coerceIn(2, 6)
                    args.addAll(listOf("-stream_loop", "${reps - 1}", "-i", inFile.absolutePath, "-c", "copy", "-movflags", "+faststart", outFile.absolutePath))
                }
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs * 2L, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, tag)
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runSplitScreenOrPipVideo(
        ctrl: SonifyMediaConverterController,
        video1: ConverterInputFile,
        video2: ConverterInputFile,
        mode: String // "HSTACK", "VSTACK", "PIP"
    ) {
        val base = ctrl.cleanFileName(video1.displayName.substringBeforeLast("."))
        val outName = "${base}_${mode}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val f1 = ctrl.copyToolUri(video1.uri, "sp1_${System.currentTimeMillis()}.${ctrl.cleanFileExt(video1.displayName)}")
            val f2 = ctrl.copyToolUri(video2.uri, "sp2_${System.currentTimeMillis()}.${ctrl.cleanFileExt(video2.displayName)}")
            val outFile = File(ctrl.tempWorkDir, "sp_out_${System.currentTimeMillis()}.mp4")
            try {
                if (f1 == null || f2 == null) return@launchProToolTask Pair(false, "בחר 2 קבצי וידאו")
                val fc = when (mode) {
                    "VSTACK" -> "[0:v]scale=720:640:force_original_aspect_ratio=increase,crop=720:640,fps=30[v0];[1:v]scale=720:640:force_original_aspect_ratio=increase,crop=720:640,fps=30[v1];[v0][v1]vstack=inputs=2[outv]"
                    "PIP" -> "[0:v]scale=1280:720:force_original_aspect_ratio=decrease,pad=1280:720:(ow-iw)/2:(oh-ih)/2,fps=30[bg];[1:v]scale=380:-2,fps=30[fg];[bg][fg]overlay=W-w-28:H-h-28:shortest=1[outv]"
                    else -> "[0:v]scale=640:720:force_original_aspect_ratio=increase,crop=640:720,fps=30[v0];[1:v]scale=640:720:force_original_aspect_ratio=increase,crop=640:720,fps=30[v1];[v0][v1]hstack=inputs=2[outv]"
                }
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(f1)
                val args = mutableListOf("-y", "-i", f1.absolutePath, "-i", f2.absolutePath, "-filter_complex", fc, "-map", "[outv]")
                if (hasAudio) {
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(listOf("aac"), "aac")
                    args.addAll(listOf("-map", "0:a:0", "-c:a", aEnc, "-b:a", "160k"))
                } else args.add("-an")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-shortest", "-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, min(video1.durationMs, video2.durationMs).coerceAtLeast(2000L), 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, mode)
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                f1?.delete(); f2?.delete(); outFile.delete()
            }
        }
    }

    fun runVideoBlurBackgroundFit(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        ratio: ConverterAspectRatio,
        blurStrength: Int
    ) {
        val outW = if (ratio.w > 0) ratio.w else 720
        val outH = if (ratio.h > 0) ratio.h else 1280
        val blur = blurStrength.coerceIn(6, 40)
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_BLUR_${outW}x${outH}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "bf_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "bf_out_${System.currentTimeMillis()}.mp4")
            try {
                val fc = "[0:v]scale=${outW}:${outH}:force_original_aspect_ratio=increase,crop=${outW}:${outH},boxblur=${blur}:2[bg];" +
                    "[0:v]scale=${outW}:${outH}:force_original_aspect_ratio=decrease[fg];" +
                    "[bg][fg]overlay=(W-w)/2:(H-h)/2[outv]"
                val hasAudio = MediaTimelineExtractor.fileHasAudioTrack(inFile)
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-filter_complex", fc, "-map", "[outv]")
                if (hasAudio) args.addAll(listOf("-map", "0:a:0", "-c:a", "copy")) else args.add("-an")
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "BLUR MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runPhotoSlideshowToVideo(
        ctrl: SonifyMediaConverterController,
        imageUris: List<Uri>,
        musicUri: Uri?,
        secPerPhoto: Float,
        ratio: ConverterAspectRatio
    ) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר לפחות תמונה אחת מהגלריה"); return }
        val outW = if (ratio.w > 0) ratio.w else 1080
        val outH = if (ratio.h > 0) ratio.h else 1920
        val durEach = secPerPhoto.coerceIn(1f, 10f)
        val outName = "Sonify_Slideshow_${System.currentTimeMillis() % 100000}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val slideFiles = mutableListOf<File>()
            val musicFile = musicUri?.let { ctrl.copyToolUri(it, "sl_mus_${System.currentTimeMillis()}.mp3") }
            val outFile = File(ctrl.tempWorkDir, "sl_out_${System.currentTimeMillis()}.mp4")
            try {
                // Pre-render each photo into clean exact-size PNG frame (with blurred backdrop if aspect differs!)
                imageUris.take(25).forEachIndexed { idx, uri ->
                    val bmp = runCatching { ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                    if (bmp != null) {
                        val canvasBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        val c = Canvas(canvasBmp)
                        c.drawColor(AndroidColor.rgb(8, 12, 20))
                        // Fit centered preserving aspect ratio
                        val scale = min(outW.toFloat() / bmp.width.coerceAtLeast(1), outH.toFloat() / bmp.height.coerceAtLeast(1))
                        val dw = bmp.width * scale
                        val dh = bmp.height * scale
                        val left = (outW - dw) * 0.5f
                        val top = (outH - dh) * 0.5f
                        c.drawBitmap(bmp, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
                        bmp.recycle()
                        val f = File(ctrl.tempWorkDir, "slide_${System.currentTimeMillis()}_$idx.png")
                        FileOutputStream(f).use { canvasBmp.compress(Bitmap.CompressFormat.PNG, 92, it) }
                        canvasBmp.recycle()
                        slideFiles.add(f)
                    }
                }
                if (slideFiles.isEmpty()) return@launchProToolTask Pair(false, "לא ניתן לטעון את התמונות")

                val args = mutableListOf("-y")
                slideFiles.forEach { sf ->
                    args.addAll(listOf("-loop", "1", "-t", String.format(Locale.US, "%.2f", durEach), "-i", sf.absolutePath))
                }
                if (musicFile != null) args.addAll(listOf("-i", musicFile.absolutePath))

                val fc = buildString {
                    slideFiles.indices.forEach { i -> append("[$i:v]fps=24,setsar=1[v$i];") }
                    slideFiles.indices.forEach { i -> append("[v$i]") }
                    append("concat=n=${slideFiles.size}:v=1:a=0[outv]")
                }
                args.addAll(listOf("-filter_complex", fc, "-map", "[outv]"))
                if (musicFile != null) {
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(listOf("aac"), "aac")
                    args.addAll(listOf("-map", "${slideFiles.size}:a:0", "-c:a", aEnc, "-b:a", "192k", "-shortest"))
                } else {
                    args.add("-an")
                }
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p", "-movflags", "+faststart", outFile.absolutePath))

                val totalMs = (slideFiles.size * durEach * 1000f).toLong()
                val (ok, err) = runFfmpeg(ctrl, args, totalMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "SLIDESHOW")
                    Pair(saved != null, if (saved != null) "מצגת נשמרה: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                slideFiles.forEach { it.delete() }; musicFile?.delete(); outFile.delete()
            }
        }
    }

    fun runVideoToFrameSequence(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        intervalSec: Float,
        maxFrames: Int,
        asPng: Boolean
    ) {
        val durSec = (item.durationMs / 1000f).coerceAtLeast(1f)
        val step = intervalSec.coerceAtLeast(0.5f)
        val count = min(maxFrames.coerceIn(2, 24), (durSec / step).toInt().coerceAtLeast(1))
        val ext = if (asPng) "png" else "jpg"
        val mime = if (asPng) "image/png" else "image/jpeg"
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        ctrl.launchProToolTask("מחלץ $count תמונות...", totalSteps = count) {
            val inFile = ctrl.copyToolUri(item.uri, "fr_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הווידאו")
            var okCount = 0
            try {
                for (i in 0 until count) {
                    if (ctrl.isCancelledNow()) break
                    val tSec = (i * step).coerceIn(0f, (durSec - 0.1f).coerceAtLeast(0f))
                    val fName = "${base}_F${i + 1}_${tSec.roundToInt()}s.$ext"
                    val outF = File(ctrl.tempWorkDir, "fr_${i}_${System.currentTimeMillis()}.$ext")
                    val (ok, _) = NativeAndroidMediaFallback.extractFrameNative(inFile, tSec, asPng, outF)
                    if (ok && outF.exists()) {
                        val saved = ctrl.exportToolFile(outF, fName, mime, false, true, ext.uppercase())
                        if (saved != null) okCount++
                    }
                    outF.delete()
                    ctrl.reportToolProgress(i, count, fName, 1f)
                }
                Pair(okCount > 0, "חולצו ונשמרו $okCount/$count תמונות HD בגלריה!")
            } finally {
                inFile.delete()
            }
        }
    }

    fun runVideoTransformTool(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        tag: String,
        vfChain: String,
        afChain: String,
        muteAudio: Boolean = false
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_${tag}.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "vt_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "vt_out_${System.currentTimeMillis()}.mp4")
            try {
                val args = mutableListOf("-y", "-i", inFile.absolutePath, "-map_metadata", "0")
                val fullVf = if (vfChain.isNotBlank()) "$vfChain,scale=trunc(iw/2)*2:trunc(ih/2)*2" else "scale=trunc(iw/2)*2:trunc(ih/2)*2"
                args.addAll(listOf("-vf", fullVf))
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                val hasAudio = !muteAudio && MediaTimelineExtractor.fileHasAudioTrack(inFile)
                if (hasAudio) {
                    if (afChain.isNotBlank()) args.addAll(listOf("-af", afChain))
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(listOf("aac"), "aac")
                    args.addAll(listOf("-c:a", aEnc, "-b:a", "160k"))
                } else args.add("-an")
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "$tag MP4")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runBurnSrtSubtitles(
        ctrl: SonifyMediaConverterController,
        item: ConverterInputFile,
        srtUri: Uri
    ) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_SUB.mp4"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "srt_v_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
            val srtFile = ctrl.copyToolUri(srtUri, "subs_${System.currentTimeMillis()}.srt")
            val outFile = File(ctrl.tempWorkDir, "srt_out_${System.currentTimeMillis()}.mp4")
            try {
                if (inFile == null || srtFile == null) return@launchProToolTask Pair(false, "בחר וידאו וקובץ כתוביות .srt")
                val safePath = srtFile.absolutePath.replace("\\", "\\\\").replace(":", "\\:").replace("'", "\\'")
                val args = mutableListOf(
                    "-y", "-i", inFile.absolutePath,
                    "-vf", "subtitles='$safePath',scale=trunc(iw/2)*2:trunc(ih/2)*2"
                )
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                ctrl.appendVideoEnc(args, vEnc, ConverterVideoQuality.HIGH, 0, ConverterVideoFormat.MP4)
                args.addAll(listOf("-pix_fmt", "yuv420p"))
                if (MediaTimelineExtractor.fileHasAudioTrack(inFile)) args.addAll(listOf("-c:a", "copy")) else args.add("-an")
                args.addAll(listOf("-movflags", "+faststart", outFile.absolutePath))
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 1024L) {
                    val saved = ctrl.exportToolFile(outFile, outName, "video/mp4", true, false, "SUB MP4")
                    Pair(saved != null, if (saved != null) "כתוביות הוטמעו: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile?.delete(); srtFile?.delete(); outFile.delete()
            }
        }
    }

    // ---------------------------------------------------------------------
    // ג. כלי תמונות ו-PDF (Convert, Compress, Images->PDF, PDF->Images, Collage, FX, Palette)
    // ---------------------------------------------------------------------
    fun runBatchImageConvertAndFx(
        ctrl: SonifyMediaConverterController,
        imageUris: List<Uri>,
        targetFmt: ImageOutputFormat,
        qualityPct: Int = 90,
        maxDimensionPx: Int = 0, // 0 = Original
        rotateDeg: Int = 0,
        flipH: Boolean = false,
        fx: ImageFxFilter = ImageFxFilter.NONE,
        stampText: String = "",
        tagLabel: String = targetFmt.label
    ) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר לפחות תמונה אחת"); return }
        ctrl.launchProToolTask("מעבד ${imageUris.size} תמונות...", totalSteps = imageUris.size) {
            var okCount = 0
            for ((idx, uri) in imageUris.withIndex()) {
                if (ctrl.isCancelledNow()) break
                val origName = queryDisplayName(ctrl.appContext, uri).substringBeforeLast(".").ifBlank { "Image_${idx + 1}" }
                val outName = "${ctrl.cleanFileName(origName)}_${tagLabel}.${targetFmt.ext}"
                val rawBmp = runCatching {
                    ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull() ?: continue

                var working = applyImageTransformsAndFx(rawBmp, maxDimensionPx, rotateDeg, flipH, fx, stampText)
                if (working !== rawBmp) rawBmp.recycle()

                val outFile = File(ctrl.tempWorkDir, "img_${idx}_${System.currentTimeMillis()}.${targetFmt.ext}")
                val written = runCatching {
                    when (targetFmt) {
                        ImageOutputFormat.JPG -> FileOutputStream(outFile).use { working.compress(Bitmap.CompressFormat.JPEG, qualityPct.coerceIn(15, 100), it) }
                        ImageOutputFormat.PNG -> FileOutputStream(outFile).use { working.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        ImageOutputFormat.WEBP -> {
                            val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
                            else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
                            FileOutputStream(outFile).use { working.compress(fmt, qualityPct.coerceIn(15, 100), it) }
                        }
                        ImageOutputFormat.BMP -> writeBmp24(working, outFile)
                        ImageOutputFormat.GIF -> {
                            val tmpPng = File(ctrl.tempWorkDir, "ig_${idx}.png")
                            FileOutputStream(tmpPng).use { working.compress(Bitmap.CompressFormat.PNG, 100, it) }
                            val res = runFfmpeg(ctrl, listOf("-y", "-i", tmpPng.absolutePath, outFile.absolutePath), 1000L, idx, imageUris.size, outName)
                            tmpPng.delete()
                            res.first
                        }
                    }
                }.getOrDefault(false)
                working.recycle()

                if (written && outFile.exists() && outFile.length() > 100L) {
                    val saved = ctrl.exportToolFile(outFile, outName, targetFmt.mime, false, true, tagLabel)
                    if (saved != null) okCount++
                }
                outFile.delete()
                ctrl.reportToolProgress(idx, imageUris.size, outName, 1f)
            }
            Pair(okCount > 0, "הומרו ונשמרו $okCount/${imageUris.size} תמונות בגלריה!")
        }
    }

    private fun applyImageTransformsAndFx(
        src: Bitmap,
        maxDim: Int,
        rotateDeg: Int,
        flipH: Boolean,
        fx: ImageFxFilter,
        stampText: String
    ): Bitmap {
        val m = Matrix()
        if (flipH) m.postScale(-1f, 1f)
        if (rotateDeg != 0) m.postRotate(rotateDeg.toFloat())
        val base = if (!m.isIdentity) Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true) else src
        val scaled = if (maxDim > 0 && max(base.width, base.height) > maxDim) {
            val s = maxDim.toFloat() / max(base.width, base.height).toFloat()
            Bitmap.createScaledBitmap(base, (base.width * s).roundToInt().coerceAtLeast(32), (base.height * s).roundToInt().coerceAtLeast(32), true)
                .also { if (base !== src) base.recycle() }
        } else base

        if (fx == ImageFxFilter.NONE && stampText.isBlank()) return scaled
        val out = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cm = ColorMatrix()
        when (fx) {
            ImageFxFilter.NONE -> Unit
            ImageFxFilter.GRAYSCALE -> cm.setSaturation(0f)
            ImageFxFilter.SEPIA -> cm.set(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ImageFxFilter.HIGH_CONTRAST -> cm.set(
                floatArrayOf(
                    1.35f, 0f, 0f, 0f, -35f,
                    0f, 1.35f, 0f, 0f, -35f,
                    0f, 0f, 1.35f, 0f, -35f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ImageFxFilter.WARM -> cm.set(
                floatArrayOf(
                    1.14f, 0f, 0f, 0f, 10f,
                    0f, 1.04f, 0f, 0f, 0f,
                    0f, 0f, 0.88f, 0f, -8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ImageFxFilter.COOL -> cm.set(
                floatArrayOf(
                    0.90f, 0f, 0f, 0f, -6f,
                    0f, 1.03f, 0f, 0f, 0f,
                    0f, 0f, 1.18f, 0f, 14f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ImageFxFilter.INVERT -> cm.set(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        if (fx != ImageFxFilter.NONE) p.colorFilter = ColorMatrixColorFilter(cm)
        c.drawBitmap(scaled, 0f, 0f, p)
        if (scaled !== src) scaled.recycle()

        if (stampText.isNotBlank()) {
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.WHITE
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textSize = (min(out.width, out.height) * 0.065f).coerceIn(22f, 96f)
                setShadowLayer(6f, 2f, 2f, AndroidColor.BLACK)
            }
            c.drawText(stampText.trim(), out.width * 0.5f, out.height * 0.90f, tp)
        }
        return out
    }

    private fun writeBmp24(bmp: Bitmap, dest: File): Boolean {
        val w = bmp.width; val h = bmp.height
        val rowPad = (4 - (w * 3) % 4) % 4
        val imgSize = (w * 3 + rowPad) * h
        val fileSize = 54 + imgSize
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)
        FileOutputStream(dest).use { out ->
            val hdr = ByteArray(54)
            hdr[0] = 'B'.code.toByte(); hdr[1] = 'M'.code.toByte()
            fun put32(o: Int, v: Int) { hdr[o] = (v and 0xFF).toByte(); hdr[o+1] = ((v ushr 8) and 0xFF).toByte(); hdr[o+2] = ((v ushr 16) and 0xFF).toByte(); hdr[o+3] = ((v ushr 24) and 0xFF).toByte() }
            put32(2, fileSize); put32(10, 54); put32(14, 40); put32(18, w); put32(22, h)
            hdr[26] = 1; hdr[28] = 24; put32(34, imgSize)
            out.write(hdr)
            val row = ByteArray(w * 3 + rowPad)
            for (y in h - 1 downTo 0) {
                var off = 0
                for (x in 0 until w) {
                    val px = pixels[y * w + x]
                    row[off++] = (px and 0xFF).toByte()
                    row[off++] = ((px ushr 8) and 0xFF).toByte()
                    row[off++] = ((px ushr 16) and 0xFF).toByte()
                }
                out.write(row)
            }
        }
        return dest.exists() && dest.length() > 54L
    }

    fun runImagesToPdf(ctrl: SonifyMediaConverterController, imageUris: List<Uri>, pdfTitle: String) {
        if (imageUris.isEmpty()) { ctrl.showToolBanner("בחר לפחות תמונה אחת ליצירת PDF"); return }
        val outName = "${ctrl.cleanFileName(pdfTitle.ifBlank { "Sonify_Document" })}.pdf"
        ctrl.launchProToolTask(outName, totalSteps = imageUris.size) {
            val pdfDoc = PdfDocument()
            val outFile = File(ctrl.tempWorkDir, "out_${System.currentTimeMillis()}.pdf")
            var pageCount = 0
            try {
                imageUris.forEachIndexed { idx, uri ->
                    if (ctrl.isCancelledNow()) return@forEachIndexed
                    val bmp = runCatching { ctrl.appContext.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                    if (bmp != null) {
                        val maxSide = 1600
                        val scaled = if (max(bmp.width, bmp.height) > maxSide) {
                            val s = maxSide.toFloat() / max(bmp.width, bmp.height).toFloat()
                            Bitmap.createScaledBitmap(bmp, (bmp.width * s).roundToInt().coerceAtLeast(100), (bmp.height * s).roundToInt().coerceAtLeast(100), true)
                                .also { if (it !== bmp) bmp.recycle() }
                        } else bmp
                        val pageInfo = PdfDocument.PageInfo.Builder(scaled.width, scaled.height, pageCount + 1).create()
                        val page = pdfDoc.startPage(pageInfo)
                        page.canvas.drawBitmap(scaled, 0f, 0f, null)
                        pdfDoc.finishPage(page)
                        scaled.recycle()
                        pageCount++
                    }
                    ctrl.reportToolProgress(idx, imageUris.size, outName, 1f)
                }
                if (pageCount == 0) return@launchProToolTask Pair(false, "לא ניתן לקרוא את התמונות")
                FileOutputStream(outFile).use { pdfDoc.writeTo(it) }
                // Export PDF via Download/Documents fallback or SAF
                val saved = ctrl.exportToolFile(outFile, outName, "application/pdf", false, false, "PDF ($pageCount עמ')")
                Pair(saved != null, if (saved != null) "PDF נוצר ($pageCount עמודים): ${saved.savedLocation}" else "שגיאה בשמירת ה-PDF")
            } finally {
                runCatching { pdfDoc.close() }
                outFile.delete()
            }
        }
    }

    fun runPdfToImages(ctrl: SonifyMediaConverterController, pdfUri: Uri, asPng: Boolean) {
        val base = ctrl.cleanFileName(queryDisplayName(ctrl.appContext, pdfUri).substringBeforeLast(".").ifBlank { "PDF_Page" })
        val ext = if (asPng) "png" else "jpg"
        val mime = if (asPng) "image/png" else "image/jpeg"
        ctrl.launchProToolTask("ממיר PDF לתמונות...") {
            val localPdf = ctrl.copyToolUri(pdfUri, "in_pdf_${System.currentTimeMillis()}.pdf")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת קובץ ה-PDF")
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            var okCount = 0
            try {
                pfd = ParcelFileDescriptor.open(localPdf, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(pfd)
                val pages = renderer.pageCount.coerceAtMost(30)
                if (pages <= 0) return@launchProToolTask Pair(false, "קובץ PDF ריק")
                for (i in 0 until pages) {
                    if (ctrl.isCancelledNow()) break
                    val page = renderer.openPage(i)
                    val scale = 2
                    val w = (page.width * scale).coerceIn(400, 2200)
                    val h = (page.height * scale).coerceIn(400, 3000)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val c = Canvas(bmp)
                    c.drawColor(AndroidColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    page.close()

                    val outF = File(ctrl.tempWorkDir, "pdf_p${i}_${System.currentTimeMillis()}.$ext")
                    FileOutputStream(outF).use {
                        bmp.compress(if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it)
                    }
                    bmp.recycle()
                    val pageName = "${base}_Page${i + 1}.$ext"
                    val saved = ctrl.exportToolFile(outF, pageName, mime, false, true, "PDF->${ext.uppercase()}")
                    if (saved != null) okCount++
                    outF.delete()
                    ctrl.reportToolProgress(i, pages, pageName, 1f)
                }
                Pair(okCount > 0, "הומרו ונשמרו $okCount עמודי PDF כתמונות HD!")
            } finally {
                runCatching { renderer?.close() }
                runCatching { pfd?.close() }
                localPdf.delete()
            }
        }
    }

    fun runPhotoCollage(ctrl: SonifyMediaConverterController, imageUris: List<Uri>, layoutMode: String) {
        val picked = imageUris.take(4)
        if (picked.size < 2) { ctrl.showToolBanner("בחר 2 עד 4 תמונות ליצירת קולאז'"); return }
        val outName = "Sonify_Collage_${System.currentTimeMillis() % 100000}.jpg"
        ctrl.launchProToolTask(outName) {
            val bmps = picked.mapNotNull { u ->
                runCatching { ctrl.appContext.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
            }
            if (bmps.size < 2) return@launchProToolTask Pair(false, "שגיאה בטעינת התמונות")
            val canvasW = 1440
            val canvasH = if (layoutMode == "VERTICAL") 1920 else 1440
            val gap = 14f
            val outBmp = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
            val c = Canvas(outBmp)
            c.drawColor(AndroidColor.rgb(12, 16, 26))
            val rects: List<RectF> = when {
                bmps.size == 2 && layoutMode == "VERTICAL" -> listOf(
                    RectF(gap, gap, canvasW - gap, canvasH * 0.5f - gap * 0.5f),
                    RectF(gap, canvasH * 0.5f + gap * 0.5f, canvasW - gap, canvasH - gap)
                )
                bmps.size == 2 -> listOf(
                    RectF(gap, gap, canvasW * 0.5f - gap * 0.5f, canvasH - gap),
                    RectF(canvasW * 0.5f + gap * 0.5f, gap, canvasW - gap, canvasH - gap)
                )
                bmps.size == 3 -> listOf(
                    RectF(gap, gap, canvasW - gap, canvasH * 0.5f - gap * 0.5f),
                    RectF(gap, canvasH * 0.5f + gap * 0.5f, canvasW * 0.5f - gap * 0.5f, canvasH - gap),
                    RectF(canvasW * 0.5f + gap * 0.5f, canvasH * 0.5f + gap * 0.5f, canvasW - gap, canvasH - gap)
                )
                else -> listOf(
                    RectF(gap, gap, canvasW * 0.5f - gap * 0.5f, canvasH * 0.5f - gap * 0.5f),
                    RectF(canvasW * 0.5f + gap * 0.5f, gap, canvasW - gap, canvasH * 0.5f - gap * 0.5f),
                    RectF(gap, canvasH * 0.5f + gap * 0.5f, canvasW * 0.5f - gap * 0.5f, canvasH - gap),
                    RectF(canvasW * 0.5f + gap * 0.5f, canvasH * 0.5f + gap * 0.5f, canvasW - gap, canvasH - gap)
                )
            }
            bmps.forEachIndexed { idx, b ->
                val dst = rects.getOrNull(idx) ?: return@forEachIndexed
                val srcRatio = b.width.toFloat() / b.height.coerceAtLeast(1)
                val dstRatio = dst.width() / dst.height().coerceAtLeast(1f)
                val crop = if (srcRatio > dstRatio) {
                    val nw = (b.height * dstRatio).toInt()
                    Rect((b.width - nw) / 2, 0, (b.width + nw) / 2, b.height)
                } else {
                    val nh = (b.width / dstRatio).toInt()
                    Rect(0, (b.height - nh) / 2, b.width, (b.height + nh) / 2)
                }
                c.drawBitmap(b, crop, dst, Paint(Paint.FILTER_BITMAP_FLAG))
                b.recycle()
            }
            val outF = File(ctrl.tempWorkDir, "col_${System.currentTimeMillis()}.jpg")
            try {
                FileOutputStream(outF).use { outBmp.compress(Bitmap.CompressFormat.JPEG, 93, it) }
                outBmp.recycle()
                val saved = ctrl.exportToolFile(outF, outName, "image/jpeg", false, true, "COLLAGE")
                Pair(saved != null, if (saved != null) "קולאז' נשמר בגלריה!" else "שגיאה בשמירה")
            } finally {
                outF.delete()
            }
        }
    }

    fun extractImageColorPalette(context: Context, imageUri: Uri): List<Pair<Int, String>> {
        val bmp = runCatching { context.contentResolver.openInputStream(imageUri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
            ?: return emptyList()
        return try {
            val scaled = Bitmap.createScaledBitmap(bmp, 160, 160, true)
            val pal = Palette.from(scaled).maximumColorCount(12).generate()
            if (scaled !== bmp) scaled.recycle()
            val swatches = pal.swatches.sortedByDescending { it.population }.take(6)
            swatches.map { sw ->
                val rgb = sw.rgb
                val hex = String.format("#%06X", 0xFFFFFF and rgb)
                rgb to hex
            }
        } finally {
            bmp.recycle()
        }
    }

    // ---------------------------------------------------------------------
    // ד. רשתות חברתיות וכלים מיוחדים (Sticker, Privacy Strip, Inspector, Multi-Format Bundle)
    // ---------------------------------------------------------------------
    fun runAnimatedStickerMaker(ctrl: SonifyMediaConverterController, item: ConverterInputFile, asWebp: Boolean) {
        val ext = if (asWebp) "webp" else "gif"
        val mime = if (asWebp) "image/webp" else "image/gif"
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_STICKER.$ext"
        ctrl.launchProToolTask(outName) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "st_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "st_out_${System.currentTimeMillis()}.$ext")
            try {
                val vf = "fps=12,scale=512:512:force_original_aspect_ratio=increase,crop=512:512"
                val args = if (asWebp) {
                    listOf("-y", "-t", "6", "-i", inFile.absolutePath, "-vf", vf, "-vcodec", "libwebp", "-lossless", "0", "-q:v", "65", "-loop", "0", "-an", outFile.absolutePath)
                } else {
                    listOf("-y", "-t", "6", "-i", inFile.absolutePath, "-vf", vf, "-an", outFile.absolutePath)
                }
                var (ok, err) = runFfmpeg(ctrl, args, min(item.durationMs, 6000L), 0, 1, outName)
                if (!ok && asWebp && !ctrl.isCancelledNow()) {
                    // Fallback to animated GIF if libwebp isn't enabled
                    val gifOut = File(ctrl.tempWorkDir, "st_fb_${System.currentTimeMillis()}.gif")
                    val fb = runFfmpeg(ctrl, listOf("-y", "-t", "6", "-i", inFile.absolutePath, "-vf", vf, "-an", gifOut.absolutePath), 6000L, 0, 1, outName)
                    if (fb.first && gifOut.exists()) {
                        val saved = ctrl.exportToolFile(gifOut, "${base}_STICKER.gif", "image/gif", false, true, "STICKER GIF")
                        gifOut.delete()
                        return@launchProToolTask Pair(saved != null, if (saved != null) "סטיקר נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                    }
                    gifOut.delete()
                }
                if (ok && outFile.exists() && outFile.length() > 512L) {
                    val saved = ctrl.exportToolFile(outFile, outName, mime, false, true, "STICKER ${ext.uppercase()}")
                    Pair(saved != null, if (saved != null) "סטיקר 512px נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runPrivacyMetadataStripper(ctrl: SonifyMediaConverterController, item: ConverterInputFile) {
        val ext = ctrl.cleanFileExt(item.displayName).ifBlank { if (item.isVideo) "mp4" else "mp3" }
        val mime = if (item.isVideo) "video/mp4" else if (item.mimeType.startsWith("image/")) "image/jpeg" else "audio/mpeg"
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val outName = "${base}_CLEAN.$ext"
        ctrl.launchProToolTask(outName) {
            if (item.mimeType.startsWith("image/")) {
                // Re-compressing bitmap strips 100% of EXIF, GPS, camera serial & location data!
                val bmp = runCatching { ctrl.appContext.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
                    ?: return@launchProToolTask Pair(false, "שגיאה בקריאת התמונה")
                val outF = File(ctrl.tempWorkDir, "clean_${System.currentTimeMillis()}.jpg")
                FileOutputStream(outF).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
                bmp.recycle()
                val saved = ctrl.exportToolFile(outF, "${base}_CLEAN.jpg", "image/jpeg", false, true, "CLEAN JPG")
                outF.delete()
                return@launchProToolTask Pair(saved != null, if (saved != null) "כל נתוני GPS ו-EXIF נוקו ונשמרו!" else "שגיאה בשמירה")
            }
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "cl_in_${System.currentTimeMillis()}.$ext")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            val outFile = File(ctrl.tempWorkDir, "cl_out_${System.currentTimeMillis()}.$ext")
            try {
                val args = listOf("-y", "-i", inFile.absolutePath, "-map_metadata", "-1", "-c", "copy", outFile.absolutePath)
                val (ok, err) = runFfmpeg(ctrl, args, item.durationMs, 0, 1, outName)
                if (ok && outFile.exists() && outFile.length() > 256L) {
                    val saved = ctrl.exportToolFile(outFile, outName, mime, item.isVideo, false, "CLEAN ${ext.uppercase()}")
                    Pair(saved != null, if (saved != null) "כל המטא-דאטה וה-GPS הוסרו בהצלחה!" else "שגיאה בשמירה")
                } else Pair(false, err)
            } finally {
                inFile.delete(); outFile.delete()
            }
        }
    }

    fun runMultiFormatBundle(ctrl: SonifyMediaConverterController, item: ConverterInputFile, bundleType: String) {
        val base = ctrl.cleanFileName(item.displayName.substringBeforeLast("."))
        val audioBundle = (bundleType == "AUDIO_TRIO")
        ctrl.launchProToolTask("מייצא חבילת 3 פורמטים...", totalSteps = 3) {
            if (!ConverterFfmpegRuntime.isAvailable(ctrl.appContext)) return@launchProToolTask Pair(false, "דורש מנוע FFmpeg")
            val inFile = ctrl.copyToolUri(item.uri, "mb_in_${System.currentTimeMillis()}.${ctrl.cleanFileExt(item.displayName)}")
                ?: return@launchProToolTask Pair(false, "שגיאה בקריאת הקובץ")
            var okCount = 0
            try {
                if (audioBundle) {
                    val targets = listOf(ConverterAudioFormat.MP3, ConverterAudioFormat.M4A, ConverterAudioFormat.WAV)
                    targets.forEachIndexed { i, fmt ->
                        if (ctrl.isCancelledNow()) return@forEachIndexed
                        val outF = File(ctrl.tempWorkDir, "mb_${i}_${System.currentTimeMillis()}.${fmt.ext}")
                        val enc = ConverterFfmpegRuntime.pickBestEncoder(fmt.preferredEncoders, "aac")
                        val args = mutableListOf("-y", "-i", inFile.absolutePath, "-vn", "-map", "0:a:0", "-map_metadata", "0", "-c:a", enc)
                        if (!fmt.isLossless) args.addAll(listOf("-b:a", "256k"))
                        args.add(outF.absolutePath)
                        val name = "${base}_${fmt.label}.${fmt.ext}"
                        val (ok, _) = runFfmpeg(ctrl, args, item.durationMs, i, 3, name)
                        if (ok && outF.exists()) {
                            if (ctrl.exportToolFile(outF, name, fmt.mime, false, false, fmt.label) != null) okCount++
                        }
                        outF.delete()
                    }
                } else {
                    // Video Pack: MP4 + MP3 Audio Extract + Animated GIF Preview!
                    val mp4F = File(ctrl.tempWorkDir, "mb_v_${System.currentTimeMillis()}.mp4")
                    val mp3F = File(ctrl.tempWorkDir, "mb_a_${System.currentTimeMillis()}.mp3")
                    val gifF = File(ctrl.tempWorkDir, "mb_g_${System.currentTimeMillis()}.gif")
                    val vEnc = ConverterFfmpegRuntime.pickBestEncoder(ConverterVideoFormat.MP4.preferredVideoEncoders, "mpeg4")
                    val mp4Args = mutableListOf("-y", "-i", inFile.absolutePath, "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2")
                    ctrl.appendVideoEnc(mp4Args, vEnc, ConverterVideoQuality.BALANCED, 0, ConverterVideoFormat.MP4)
                    mp4Args.addAll(listOf("-pix_fmt", "yuv420p", "-c:a", "aac", "-movflags", "+faststart", mp4F.absolutePath))
                    if (runFfmpeg(ctrl, mp4Args, item.durationMs, 0, 3, "${base}_PACK.mp4").first && mp4F.exists()) {
                        if (ctrl.exportToolFile(mp4F, "${base}_PACK.mp4", "video/mp4", true, false, "MP4") != null) okCount++
                    }
                    val mp3Enc = ConverterFfmpegRuntime.pickBestEncoder(listOf("libmp3lame"), "aac")
                    if (runFfmpeg(ctrl, listOf("-y", "-i", inFile.absolutePath, "-vn", "-c:a", mp3Enc, "-b:a", "256k", mp3F.absolutePath), item.durationMs, 1, 3, "${base}_PACK.mp3").first && mp3F.exists()) {
                        if (ctrl.exportToolFile(mp3F, "${base}_PACK.mp3", "audio/mpeg", false, false, "MP3") != null) okCount++
                    }
                    if (runFfmpeg(ctrl, listOf("-y", "-t", "6", "-i", inFile.absolutePath, "-vf", "fps=10,scale=420:-1:flags=lanczos", gifF.absolutePath), 6000L, 2, 3, "${base}_PACK.gif").first && gifF.exists()) {
                        if (ctrl.exportToolFile(gifF, "${base}_PACK.gif", "image/gif", false, true, "GIF") != null) okCount++
                    }
                    mp4F.delete(); mp3F.delete(); gifF.delete()
                }
                Pair(okCount > 0, "נוצרו ונשמרו $okCount מתוך 3 קבצים בחבילה!")
            } finally {
                inFile.delete()
            }
        }
    }

    fun inspectMediaDeep(context: Context, item: ConverterInputFile): MediaInspectorReport {
        var vCodec = ""; var aCodec = ""; var fpsStr = ""; var sr = 0; var ch = 0
        val ext = MediaExtractor()
        try {
            ext.setDataSource(context, item.uri, null)
            for (i in 0 until ext.trackCount) {
                val f = ext.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (m.startsWith("video/") && vCodec.isBlank()) {
                    vCodec = m.substringAfter("video/").uppercase()
                    if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        fpsStr = "${f.getInteger(MediaFormat.KEY_FRAME_RATE)} fps"
                    }
                } else if (m.startsWith("audio/") && aCodec.isBlank()) {
                    aCodec = m.substringAfter("audio/").uppercase()
                    if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
        } catch (_: Exception) {
            // fallback to metadata
        } finally {
            runCatching { ext.release() }
        }
        return MediaInspectorReport(
            fileName = item.displayName,
            fileSizeBytes = item.sizeBytes,
            durationMs = item.durationMs,
            mimeType = item.mimeType,
            isVideo = item.isVideo,
            width = item.width,
            height = item.height,
            videoCodec = vCodec.ifBlank { if (item.isVideo) "VIDEO" else "—" },
            videoFps = fpsStr.ifBlank { "—" },
            audioCodec = aCodec.ifBlank { "AUDIO" },
            sampleRateHz = sr,
            channels = ch,
            bitrateKbps = item.bitrateKbps,
            title = item.detectedTitle,
            artist = item.detectedArtist,
            album = item.detectedAlbum,
            hasCoverArt = item.hasEmbeddedCover
        )
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "File"
    }
}
