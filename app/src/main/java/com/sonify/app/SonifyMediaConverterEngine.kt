package com.sonify.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import android.system.Os
import java.io.ByteArrayOutputStream
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.RandomAccessFile
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.ByteOrder
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// =========================================================================
// 1. גשר פתיחה מהירה מתוך תפריט ה-+ (CreateHubSheet) ו-MainActivity
// =========================================================================

object SonifyMediaConverterBridge {
    private val _showConverter = MutableStateFlow(false)
    val showConverter: StateFlow<Boolean> = _showConverter.asStateFlow()

    private val _initialTabIndex = MutableStateFlow(0)
    val initialTabIndex: StateFlow<Int> = _initialTabIndex.asStateFlow()

    fun open(initialTab: Int = 0) {
        _initialTabIndex.value = initialTab.coerceIn(0, 7)
        _showConverter.value = true
    }

    fun close() {
        _showConverter.value = false
    }
}

// =========================================================================
// 2. מודלים ופורמטים (12 פורמטי אודיו + 10 פורמטי וידאו + אפקטים + אודיו-לוידאו + כלים)
// =========================================================================

enum class ConverterAudioFormat(
    val ext: String,
    val label: String,
    val descHe: String,
    val descEn: String,
    val mime: String,
    val preferredEncoders: List<String>,
    val isLossless: Boolean = false,
    val supportsCoverArt: Boolean = false
) {
    MP3("mp3", "MP3", "אוניברסלי (LAME)", "Universal MP3", "audio/mpeg", listOf("libmp3lame", "mp2"), false, true),
    M4A("m4a", "M4A", "איכותי וקטן (AAC)", "Apple / Android AAC", "audio/mp4", listOf("aac", "libfdk_aac"), false, true),
    WAV("wav", "WAV", "אולפני לא דחוס PCM", "Uncompressed Studio", "audio/wav", listOf("pcm_s16le"), true, false),
    FLAC("flac", "FLAC", "איכות מאסטר Lossless", "Hi-Res Lossless", "audio/flac", listOf("flac"), true, true),
    OGG("ogg", "OGG", "Vorbis לווב ומשחקים", "Ogg Vorbis", "audio/ogg", listOf("libvorbis", "vorbis", "libopus"), false, false),
    OPUS("opus", "OPUS", "דחיסה מקסימלית וחדות", "Ultra-Compact Opus", "audio/opus", listOf("libopus", "opus"), false, false),
    AAC("aac", "AAC", "זרם AAC גולמי", "Raw ADTS AAC", "audio/aac", listOf("aac"), false, false),
    WMA("wma", "WMA", "Windows Media Audio", "Windows Media", "audio/x-ms-wma", listOf("wmav2", "wmav1"), false, false),
    AIFF("aiff", "AIFF", "אולפן Apple Lossless", "Apple Studio AIFF", "audio/aiff", listOf("pcm_s16be"), true, false),
    AC3("ac3", "AC3", "דולבי דיגיטל", "Dolby Digital", "audio/ac3", listOf("ac3"), false, false),
    AMR("amr", "AMR", "הקלטות קול זעירות", "Tiny Voice AMR", "audio/amr", listOf("libopencore_amrnb", "amr_nb", "aac"), false, false),
    M4R("m4r", "M4R", "רינגטון iPhone (עד 40 שנ')", "iPhone Ringtone (<=40s)", "audio/mp4", listOf("aac"), false, false)
}

enum class ConverterVideoFormat(
    val ext: String,
    val label: String,
    val descHe: String,
    val descEn: String,
    val mime: String,
    val preferredVideoEncoders: List<String>,
    val preferredAudioEncoders: List<String>,
    val isGif: Boolean = false
) {
    MP4("mp4", "MP4", "הכי נפוץ (כל מכשיר)", "Universal H.264/MP4", "video/mp4", listOf("libx264", "h264_mediacodec", "libopenh264", "mpeg4"), listOf("aac", "libmp3lame")),
    MKV("mkv", "MKV", "Matroska איכות גבוהה", "Matroska Container", "video/x-matroska", listOf("libx264", "h264_mediacodec", "mpeg4"), listOf("aac", "libopus", "libmp3lame")),
    MOV("mov", "MOV", "QuickTime / iPhone", "Apple QuickTime", "video/quicktime", listOf("libx264", "h264_mediacodec", "mpeg4"), listOf("aac")),
    WEBM("webm", "WEBM", "קל לווב / דיסקורד", "Web / Discord VP8-9", "video/webm", listOf("libvpx-vp9", "libvpx", "vp8", "mpeg4"), listOf("libopus", "libvorbis", "vorbis")),
    AVI("avi", "AVI", "קלאסי למחשב / טלוויזיה", "Classic AVI", "video/x-msvideo", listOf("mpeg4", "libx264", "mjpeg"), listOf("libmp3lame", "mp2", "pcm_s16le")),
    FLV("flv", "FLV", "סטרימינג Flash", "Flash Video", "video/x-flv", listOf("flv", "libx264", "mpeg4"), listOf("libmp3lame", "aac")),
    THREE_GP("3gp", "3GP", "מובייל קל במיוחד", "Ultra-Light Mobile", "video/3gpp", listOf("mpeg4", "h263", "libx264"), listOf("aac", "amr_nb")),
    TS("ts", "TS", "שידור MPEG-TS", "MPEG Transport Stream", "video/mp2t", listOf("libx264", "mpeg2video", "mpeg4"), listOf("aac", "mp2")),
    WMV("wmv", "WMV", "Windows Media Video", "Windows Media", "video/x-ms-wmv", listOf("wmv2", "wmv1", "mpeg4"), listOf("wmav2", "wmav1", "libmp3lame")),
    GIF("gif", "GIF", "אנימציית GIF איכותית", "Palette Animated GIF", "image/gif", listOf("gif"), emptyList(), isGif = true)
}

enum class ConverterResolution(val heightPx: Int, val labelHe: String, val labelEn: String) {
    ORIGINAL(0, "מקורי", "Original"),
    P2160(2160, "4K (2160p)", "4K (2160p)"),
    P1080(1080, "Full HD (1080p)", "1080p FHD"),
    P720(720, "HD (720p)", "720p HD"),
    P480(480, "SD (480p)", "480p SD"),
    P360(360, "קל (360p)", "360p Compact")
}

enum class ConverterVideoQuality(
    val crf: Int,
    val mpeg4Q: Int,
    val targetBitrateK: Int,
    val maxTargetMb: Int?,
    val labelHe: String,
    val labelEn: String
) {
    ULTRA(17, 2, 8500, null, "אולטרה (ללא איבוד נראה)", "Ultra Quality"),
    HIGH(21, 4, 4800, null, "גבוהה (מומלץ)", "High Quality"),
    BALANCED(25, 6, 2600, null, "מאוזנת (גודל חכם)", "Balanced"),
    WHATSAPP_16MB(28, 9, 1400, 15, "דחיסה לוואטסאפ (<15MB)", "WhatsApp (<15MB)"),
    DISCORD_8MB(30, 11, 900, 8, "דחיסה לדיסקורד (<8MB)", "Discord (<8MB)"),
    TINY(34, 15, 550, null, "חיסכון מקסימלי", "Ultra Compact")
}

enum class ConverterAspectRatio(val w: Int, val h: Int, val labelHe: String, val labelEn: String) {
    ORIGINAL(0, 0, "מקורי", "Original"),
    RATIO_16_9(1280, 720, "16:9 יוטיוב / רחב", "16:9 Landscape"),
    RATIO_9_16(720, 1280, "9:16 טיקטוק / רילס", "9:16 Reels/TikTok"),
    RATIO_1_1(1080, 1080, "1:1 ריבוע אינסטגרם", "1:1 Square"),
    RATIO_4_5(1080, 1350, "4:5 פיד אנכי", "4:5 Portrait"),
    RATIO_4_3(960, 720, "4:3 קלאסי", "4:3 Classic"),
    RATIO_21_9(1680, 720, "21:9 קולנועי רחב", "21:9 Cinema")
}

enum class ConverterVideoColorFx(val labelHe: String, val labelEn: String, val vfExpr: String?) {
    NONE("רגיל", "None", null),
    VIVID("צבעים חיים", "Vivid", "eq=saturation=1.45:contrast=1.10"),
    WARM("קולנועי חם", "Warm Cinema", "eq=saturation=1.20:gamma_r=1.08:gamma_b=0.92"),
    TEAL_ORANGE("קולנוע Teal-Orange", "Teal & Orange", "colorbalance=rs=.12:gs=-.02:bs=-.12:rm=.06:bm=-.06:rh=.08:bh=-.08,eq=contrast=1.08:saturation=1.18"),
    COOL_CYBER("קר ניאון", "Cool Cyber", "eq=saturation=1.25:contrast=1.12:gamma_b=1.12:gamma_r=0.90"),
    VHS_RETRO("רטרו VHS", "Retro VHS", "eq=contrast=1.14:saturation=1.28:brightness=0.02,noise=alls=14:allf=t+u"),
    SEPIA("וינטג' ספיה", "Sepia", "colorchannelmixer=.393:.769:.189:0:.349:.686:.168:0:.272:.534:.131"),
    GRAYSCALE("שחור-לבן", "B&W", "format=gray"),
    NOIR_DRAMATIC("נואר דרמטי", "Film Noir", "format=gray,eq=contrast=1.35:brightness=-0.04"),
    INVERT("נגטיב", "Invert", "negate")
}

enum class ConverterAudioPreset(val labelHe: String, val labelEn: String) {
    NONE("רגיל", "Normal"),
    NIGHTCORE("נייטקור (מהיר+גבוה)", "Nightcore"),
    SLOWED_REVERB("Slowed + Reverb", "Slowed + Reverb"),
    BASS_HEAD("באס בוסט מועדון", "Club Bass Boost"),
    PODCAST_VOICE("קול צלול (פודקאסט)", "Crisp Podcast"),
    KARAOKE_NO_VOCAL("קריוקי (הפחתת שירה)", "Karaoke Cut"),
    SPATIAL_8D("אודיו 8D מסתובב", "8D Spatial"),
    REVERSE("היפוך אחורה", "Reverse Audio")
}

enum class AudioToVideoVisualMode(val labelHe: String, val labelEn: String) {
    STATIC_CARD("תמונה / כרטיס מעוצב", "Cover / Studio Card"),
    LIVE_WAVEFORM("גל קול חי זז (Waveform)", "Animated Waveform"),
    LIVE_SPECTRUM("ספקטרום תדרים חי", "Live Spectrum Bars"),
    LIVE_VECTORSCOPE("ראדאר אודיו (Scope)", "Audio Vectorscope")
}

enum class AudioToVideoBgTheme(val labelHe: String, val topColor: Int, val bottomColor: Int, val accentColor: Int, val waveHex: String) {
    OBSIDIAN_NEON("ניאון כחול", 0xFF071426.toInt(), 0xFF0A0D16.toInt(), 0xFF00E5FF.toInt(), "0x00E5FF"),
    CYBER_MAGENTA("סייבר ורוד", 0xFF280A26.toInt(), 0xFF0B0A18.toInt(), 0xFFFF2E93.toInt(), "0xFF2E93"),
    ROYAL_VIOLET("סגול מלכותי", 0xFF1D1138.toInt(), 0xFF0A0A14.toInt(), 0xFFA855F7.toInt(), "0xA855F7"),
    EMERALD_STUDIO("אולפן ירוק", 0xFF09241B.toInt(), 0xFF080E12.toInt(), 0xFF22C55E.toInt(), "0x22C55E"),
    SUNSET_GOLD("זהב שקיעה", 0xFF2E1B08.toInt(), 0xFF100B08.toInt(), 0xFFFFB020.toInt(), "0xFFB020"),
    CRIMSON_CLUB("אדום מועדון", 0xFF2E0B10.toInt(), 0xFF0D080A.toInt(), 0xFFFF3B30.toInt(), "0xFF3B30"),
    OCEAN_DEEP("ים עמוק", 0xFF082032.toInt(), 0xFF060B12.toInt(), 0xFF38BDF8.toInt(), "0x38BDF8"),
    PURE_BLACK("שחור נקי", 0xFF050507.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), "0xFFFFFF")
}

data class SourceMediaMetadata(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val genre: String = "",
    val year: String = "",
    val trackNumber: String = "",
    val composer: String = "",
    val coverJpegBytes: ByteArray? = null
)

data class ConverterInputFile(
    val id: String,
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val isVideo: Boolean,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "",
    val bitrateKbps: Int = 0,
    val detectedTitle: String = "",
    val detectedArtist: String = "",
    val detectedAlbum: String = "",
    val hasEmbeddedCover: Boolean = false
)

data class ConverterOutputRecord(
    val id: String,
    val displayName: String,
    val savedLocation: String,
    val publicUriString: String?,
    val localCachePath: String?,
    val sizeBytes: Long,
    val formatLabel: String,
    val isVideo: Boolean,
    val timestampMs: Long = System.currentTimeMillis()
)

data class AudioConvertSettings(
    val format: ConverterAudioFormat = ConverterAudioFormat.MP3,
    val bitrateKbps: Int = 320,
    val sampleRateHz: Int = 44100,   // 0 = Original
    val channels: Int = 2,           // 0 = Original, 1 = Mono, 2 = Stereo
    val volumeGainDb: Float = 0f,    // -12..+18 dB
    val bassBoostDb: Float = 0f,     // 0..+12 dB
    val speedFactor: Float = 1.0f,   // 0.5..2.0
    val normalizeLoudness: Boolean = false,
    val noiseReduction: Boolean = false,
    val fadeInSec: Float = 0f,
    val fadeOutSec: Float = 0f,
    val preset: ConverterAudioPreset = ConverterAudioPreset.NONE,
    val trimEnabled: Boolean = false,
    val trimStartSec: Float = 0f,
    val trimEndSec: Float = 0f,
    val preserveOriginalMetadata: Boolean = true,
    val preserveOriginalCover: Boolean = true,
    val metaTitle: String = "",
    val metaArtist: String = "",
    val metaAlbum: String = "",
    val customCoverUri: Uri? = null
)

data class AudioToVideoSettings(
    val format: ConverterVideoFormat = ConverterVideoFormat.MP4,
    val aspectRatio: ConverterAspectRatio = ConverterAspectRatio.RATIO_16_9,
    val visualMode: AudioToVideoVisualMode = AudioToVideoVisualMode.LIVE_WAVEFORM,
    val bgTheme: AudioToVideoBgTheme = AudioToVideoBgTheme.OBSIDIAN_NEON,
    val customImageUri: Uri? = null,
    val overlayTitle: String = "",
    val overlayArtist: String = "",
    val showTitleCard: Boolean = true,
    val fps: Int = 24,
    val audioBitrateKbps: Int = 192,
    val trimEnabled: Boolean = false,
    val trimStartSec: Float = 0f,
    val trimEndSec: Float = 0f
)

data class VideoConvertSettings(
    val format: ConverterVideoFormat = ConverterVideoFormat.MP4,
    val fastStreamCopy: Boolean = false,
    val resolution: ConverterResolution = ConverterResolution.ORIGINAL,
    val quality: ConverterVideoQuality = ConverterVideoQuality.HIGH,
    val fps: Int = 0,               // 0 = Original, 24, 30, 60
    val rotateDeg: Int = 0,         // 0, 90, 180, 270
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val aspectCrop: ConverterAspectRatio = ConverterAspectRatio.ORIGINAL,
    val speedFactor: Float = 1.0f,  // 0.5..2.0
    val muteAudio: Boolean = false,
    val reverseVideo: Boolean = false,
    val colorFx: ConverterVideoColorFx = ConverterVideoColorFx.NONE,
    val gifFps: Int = 12,
    val gifWidth: Int = 480,
    val trimEnabled: Boolean = false,
    val trimStartSec: Float = 0f,
    val trimEndSec: Float = 0f
)

data class ConverterUiState(
    val ffmpegAvailable: Boolean = false,
    val ffmpegStatusText: String = "בודק מנוע FFmpeg...",
    val availableEncoderCount: Int = 0,
    val inputQueue: List<ConverterInputFile> = emptyList(),
    val secondaryAudioInput: ConverterInputFile? = null, // For Video+Audio Mux / Replace Soundtrack
    val customOutputFolderUri: Uri? = null,
    val customOutputFolderName: String = "",
    val isRunning: Boolean = false,
    val currentFileIndex: Int = 0,
    val totalFiles: Int = 0,
    val currentFileName: String = "",
    val progressFraction: Float = 0f,
    val speedLabel: String = "",
    val etaLabel: String = "",
    val statusMessage: String = "",
    val lastError: String? = null,
    val bannerMessage: String? = null,
    val history: List<ConverterOutputRecord> = emptyList(),
    val timelinePreview: MediaTimelinePreview? = null
)

enum class ProCutterMode(val labelHe: String, val labelEn: String) {
    TRIM_KEEP("שמור קטע", "Trim / Keep"),
    CUT_MIDDLE("מחק אמצע", "Cut Middle"),
    SPLIT_CLIPS("פיצול וקטעים", "Split / Multi-Cut")
}

data class MediaTimelinePreview(
    val uriString: String,
    val durationMs: Long,
    val isVideo: Boolean,
    val waveformPeaks: List<Float> = emptyList(),
    val videoThumbnails: List<Bitmap> = emptyList(),
    val coverBitmap: Bitmap? = null,
    val isLoading: Boolean = false
)

data class ProCutterExportRequest(
    val mode: ProCutterMode = ProCutterMode.TRIM_KEEP,
    val startSec: Float = 0f,
    val endSec: Float = 0f,
    val splitPointsSec: List<Float> = emptyList(),
    val keptClipIndices: Set<Int> = emptySet(),
    val orderedClipIndices: List<Int> = emptyList(),
    val crossfadeClipsSec: Float = 0f,
    val exportSeparateClips: Boolean = false,
    val losslessFastCut: Boolean = false,
    val extractAudioOnly: Boolean = false,
    val volumeMultiplier: Float = 1.0f,
    val speedFactor: Float = 1.0f,
    val pitchSemitones: Float = 0f,
    val normalizeLoudness: Boolean = false,
    val muteVideoAudio: Boolean = false,
    val reverseClip: Boolean = false,
    val videoRotateDeg: Int = 0,
    val videoFlipH: Boolean = false,
    val videoFlipV: Boolean = false,
    val videoAspectCrop: ConverterAspectRatio = ConverterAspectRatio.ORIGINAL,
    val videoBlurBgFit: Boolean = false,
    val videoColorFx: ConverterVideoColorFx = ConverterVideoColorFx.NONE,
    val videoFadeSync: Boolean = true,
    val audioFormat: ConverterAudioFormat = ConverterAudioFormat.MP3,
    val videoFormat: ConverterVideoFormat = ConverterVideoFormat.MP4,
    val audioBitrateKbps: Int = 256,
    val fadeInSec: Float = 0f,
    val fadeOutSec: Float = 0f,
    val preserveMetadataAndCover: Boolean = true
)

// =========================================================================
// 3. ליבת הרצת FFmpeg (אתחול מלא + שחזור Symlinks אמיתי ב-Os.symlink + בדיקת ELF/ZIP)
//    + מנוע שימור מטא-דאטה ותמונת שיר מלא (ID3v2.3 + MP4 covr + WAV RIFF INFO)
// =========================================================================

object ConverterMetadataPreserver {

    fun extractSourceMetadata(context: Context, uri: Uri, fileFallback: File? = null): SourceMediaMetadata {
        val mmr = MediaMetadataRetriever()
        return try {
            try {
                mmr.setDataSource(context, uri)
            } catch (_: Exception) {
                if (fileFallback != null && fileFallback.exists()) {
                    mmr.setDataSource(fileFallback.absolutePath)
                } else {
                    return SourceMediaMetadata()
                }
            }
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
            val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty()
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
            val albumArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim().orEmpty()
            val genre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim().orEmpty()
            val year = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE))?.trim()?.take(10).orEmpty()
            val trackNo = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)?.trim().orEmpty()
            val composer = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)?.trim().orEmpty()
            val rawPic = runCatching { mmr.embeddedPicture }.getOrNull()
            val cleanJpeg = rawPic?.let { normalizeToCleanJpeg(it) }
            SourceMediaMetadata(
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist,
                genre = genre,
                year = year,
                trackNumber = trackNo,
                composer = composer,
                coverJpegBytes = cleanJpeg
            )
        } catch (_: Exception) {
            SourceMediaMetadata()
        } finally {
            runCatching { mmr.release() }
        }
    }

    fun decodeUriToCleanJpeg(context: Context, uri: Uri): ByteArray? {
        return runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
            normalizeToCleanJpeg(raw)
        }.getOrNull()
    }

    fun normalizeToCleanJpeg(rawBytes: ByteArray): ByteArray? {
        if (rawBytes.size < 64) return null
        // Already clean small-enough baseline JPEG? Keep exact bytes for zero quality loss!
        val isJpeg = (rawBytes[0].toInt() and 0xFF) == 0xFF && (rawBytes[1].toInt() and 0xFF) == 0xD8
        if (isJpeg && rawBytes.size <= 1_800_000) return rawBytes
        return runCatching {
            val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return@runCatching rawBytes
            val maxDim = 1080
            val finalBmp = if (bmp.width > maxDim || bmp.height > maxDim) {
                val scale = maxDim.toFloat() / max(bmp.width, bmp.height).toFloat()
                val nw = (bmp.width * scale).roundToInt().coerceAtLeast(64)
                val nh = (bmp.height * scale).roundToInt().coerceAtLeast(64)
                Bitmap.createScaledBitmap(bmp, nw, nh, true).also { if (it !== bmp) bmp.recycle() }
            } else bmp
            val baos = ByteArrayOutputStream()
            finalBmp.compress(Bitmap.CompressFormat.JPEG, 92, baos)
            finalBmp.recycle()
            baos.toByteArray()
        }.getOrDefault(rawBytes)
    }

    fun hasEmbeddedCoverInFile(file: File): Boolean {
        if (!file.exists() || file.length() < 256L) return false
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val pic = mmr.embeddedPicture
            pic != null && pic.size > 128
        } catch (_: Exception) {
            false
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * מוודא שבפלט (MP3 / M4A / M4R / WAV) כל הפרטים ותמונת השיר מוטמעים בפועל ולא אבדו!
     */
    fun ensureOutputMetadataAndCover(
        outputFile: File,
        formatExt: String,
        meta: SourceMediaMetadata,
        workDir: File
    ): File {
        if (!outputFile.exists() || outputFile.length() < 256L) return outputFile
        val hasAnyMeta = meta.title.isNotBlank() || meta.artist.isNotBlank() || meta.album.isNotBlank() || meta.coverJpegBytes != null
        if (!hasAnyMeta) return outputFile

        val ext = formatExt.lowercase()
        return when (ext) {
            "mp3" -> {
                val needsInject = (meta.coverJpegBytes != null && !hasEmbeddedCoverInFile(outputFile))
                if (!needsInject) return outputFile
                val tagged = File(workDir, "id3_${System.currentTimeMillis()}.mp3")
                val ok = runCatching { injectId3v23ToMp3(outputFile, tagged, meta) }.getOrDefault(false)
                if (ok && tagged.exists() && tagged.length() > outputFile.length()) {
                    outputFile.delete(); tagged
                } else {
                    tagged.delete(); outputFile
                }
            }
            "m4a", "m4r" -> {
                val needsInject = (meta.coverJpegBytes != null && !hasEmbeddedCoverInFile(outputFile)) ||
                    !hasAnyTextTagInFile(outputFile)
                if (!needsInject) return outputFile
                val tagged = File(workDir, "m4a_tag_${System.currentTimeMillis()}.$ext")
                val written = runCatching {
                    FileOutputStream(tagged).use { out ->
                        PureKotlinMp4Tagger.writeTaggedM4a(
                            sourceFile = outputFile,
                            output = out,
                            title = meta.title,
                            artist = meta.artist,
                            album = meta.album,
                            coverJpeg = meta.coverJpegBytes
                        )
                    }
                }.getOrDefault(0L)
                if (written > 1024L && tagged.exists() && tagged.length() > 1024L) {
                    outputFile.delete(); tagged
                } else {
                    tagged.delete(); outputFile
                }
            }
            "wav" -> {
                // Append standard RIFF LIST/INFO + 'id3 ' chunk so players read title, artist, album AND cover art on WAV!
                runCatching { appendWavInfoAndId3Chunks(outputFile, meta) }
                outputFile
            }
            else -> outputFile
        }
    }

    private fun hasAnyTextTagInFile(file: File): Boolean {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            !mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).isNullOrBlank() ||
                !mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).isNullOrBlank()
        } catch (_: Exception) {
            false
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun injectId3v23ToMp3(sourceMp3: File, destMp3: File, meta: SourceMediaMetadata): Boolean {
        val id3Bytes = buildId3v23Tag(meta)
        if (id3Bytes.size <= 10) return false
        FileInputStream(sourceMp3).use { inp ->
            FileOutputStream(destMp3).use { out ->
                out.write(id3Bytes)
                val head10 = ByteArray(10)
                val n10 = inp.read(head10)
                val hasOldId3 = n10 == 10 && head10[0] == 'I'.code.toByte() && head10[1] == 'D'.code.toByte() && head10[2] == '3'.code.toByte()
                if (hasOldId3) {
                    val oldSize = ((head10[6].toInt() and 0x7F) shl 21) or
                        ((head10[7].toInt() and 0x7F) shl 14) or
                        ((head10[8].toInt() and 0x7F) shl 7) or
                        (head10[9].toInt() and 0x7F)
                    val hasFooter = (head10[5].toInt() and 0x10) != 0
                    var toSkip = oldSize.toLong() + if (hasFooter) 10L else 0L
                    while (toSkip > 0L) {
                        val s = inp.skip(toSkip)
                        if (s <= 0L) break
                        toSkip -= s
                    }
                } else if (n10 > 0) {
                    out.write(head10, 0, n10)
                }
                val buf = ByteArray(65536)
                while (true) {
                    val r = inp.read(buf)
                    if (r <= 0) break
                    out.write(buf, 0, r)
                }
            }
        }
        return destMp3.exists() && destMp3.length() > id3Bytes.size
    }

    private fun buildId3v23Tag(meta: SourceMediaMetadata): ByteArray {
        val frames = ByteArrayOutputStream()
        fun writeFrame(id: String, payload: ByteArray) {
            frames.write(id.toByteArray(StandardCharsets.ISO_8859_1))
            val sz = payload.size
            frames.write((sz ushr 24) and 0xFF)
            frames.write((sz ushr 16) and 0xFF)
            frames.write((sz ushr 8) and 0xFF)
            frames.write(sz and 0xFF)
            frames.write(0); frames.write(0)
            frames.write(payload)
        }
        fun writeTextFrame(id: String, text: String) {
            if (text.isBlank()) return
            val utf16 = text.toByteArray(StandardCharsets.UTF_16)
            val p = ByteArray(1 + utf16.size)
            p[0] = 0x01 // UTF-16 with BOM (100% compatible with ID3v2.3 Hebrew/English!)
            System.arraycopy(utf16, 0, p, 1, utf16.size)
            writeFrame(id, p)
        }

        writeTextFrame("TIT2", meta.title)
        writeTextFrame("TPE1", meta.artist)
        writeTextFrame("TALB", meta.album)
        writeTextFrame("TPE2", meta.albumArtist.ifBlank { meta.artist })
        writeTextFrame("TCON", meta.genre)
        writeTextFrame("TYER", meta.year.take(4))
        writeTextFrame("TRCK", meta.trackNumber)
        writeTextFrame("TCOM", meta.composer)

        meta.coverJpegBytes?.takeIf { it.size > 128 }?.let { jpg ->
            val apic = ByteArrayOutputStream()
            apic.write(0x00) // ISO-8859-1 description encoding
            apic.write("image/jpeg".toByteArray(StandardCharsets.ISO_8859_1))
            apic.write(0x00) // MIME null terminator
            apic.write(0x03) // Front Cover
            apic.write(0x00) // Empty description terminator
            apic.write(jpg)
            writeFrame("APIC", apic.toByteArray())
        }

        val body = frames.toByteArray()
        if (body.isEmpty()) return ByteArray(0)
        val out = ByteArrayOutputStream(10 + body.size)
        out.write("ID3".toByteArray(StandardCharsets.ISO_8859_1))
        out.write(0x03); out.write(0x00); out.write(0x00) // ID3v2.3.0
        val sz = body.size
        out.write((sz ushr 21) and 0x7F)
        out.write((sz ushr 14) and 0x7F)
        out.write((sz ushr 7) and 0x7F)
        out.write(sz and 0x7F)
        out.write(body)
        return out.toByteArray()
    }

    private fun appendWavInfoAndId3Chunks(wavFile: File, meta: SourceMediaMetadata) {
        if (wavFile.length() < 44L) return
        val extra = ByteArrayOutputStream()
        fun writeLe32(baos: ByteArrayOutputStream, v: Int) {
            baos.write(v and 0xFF); baos.write((v ushr 8) and 0xFF); baos.write((v ushr 16) and 0xFF); baos.write((v ushr 24) and 0xFF)
        }
        // Build LIST INFO subchunks
        val infoBuf = ByteArrayOutputStream()
        infoBuf.write("INFO".toByteArray(StandardCharsets.ISO_8859_1))
        fun addInfo(fourCc: String, value: String) {
            if (value.isBlank()) return
            val b = value.toByteArray(StandardCharsets.UTF_8)
            val lenWithNull = b.size + 1
            infoBuf.write(fourCc.toByteArray(StandardCharsets.ISO_8859_1))
            writeLe32(infoBuf, lenWithNull)
            infoBuf.write(b); infoBuf.write(0)
            if (lenWithNull % 2 == 1) infoBuf.write(0)
        }
        addInfo("INAM", meta.title)
        addInfo("IART", meta.artist)
        addInfo("IPRD", meta.album)
        addInfo("IGNR", meta.genre)
        addInfo("ICRD", meta.year)
        val infoBytes = infoBuf.toByteArray()
        if (infoBytes.size > 4) {
            extra.write("LIST".toByteArray(StandardCharsets.ISO_8859_1))
            writeLe32(extra, infoBytes.size)
            extra.write(infoBytes)
        }
        // Also embed full ID3v2.3 chunk ('id3 ') with APIC cover art!
        val id3 = buildId3v23Tag(meta)
        if (id3.size > 10) {
            extra.write("id3 ".toByteArray(StandardCharsets.ISO_8859_1))
            writeLe32(extra, id3.size)
            extra.write(id3)
            if (id3.size % 2 == 1) extra.write(0)
        }
        val extraBytes = extra.toByteArray()
        if (extraBytes.isEmpty()) return

        RandomAccessFile(wavFile, "rw").use { raf ->
            if (raf.length() % 2L == 1L) {
                raf.seek(raf.length()); raf.write(0)
            }
            raf.seek(raf.length())
            raf.write(extraBytes)
            val newRiffSize = (raf.length() - 8L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            raf.seek(4L)
            raf.write(newRiffSize and 0xFF)
            raf.write((newRiffSize ushr 8) and 0xFF)
            raf.write((newRiffSize ushr 16) and 0xFF)
            raf.write((newRiffSize ushr 24) and 0xFF)
        }
    }
}

object ConverterFfmpegRuntime {
    @Volatile private var jniVerified: Boolean = false
    @Volatile private var jniProbeAttempted: Boolean = false
    @Volatile private var cachedBin: Pair<File, List<String>>? = null
    @Volatile private var cachedEncoders: Set<String> = emptySet()
    @Volatile var diagnostic: String = "בודק מנוע FFmpeg 8.1..."
        private set
    @Volatile var detailedLog: String = ""
        private set

    /**
     * בודק האם מנוע FFmpeg זמין:
     * 1) עדיפות ראשונה (Android 8–17 + 16KB Page Size): FFmpegKit 8.1 JNI רץ בתוך האפליקציה (ללא ProcessBuilder/SELinux!)
     * 2) גיבוי משני: בינארי חיצוני של youtubedl-android אם מותקן ופועל
     */
    fun isAvailable(context: Context, forceRetry: Boolean = false): Boolean {
        if (probeFfmpegKitInProcess(forceRetry)) return true
        return locateBinary(context, forceRetry) != null
    }

    fun isUsingInProcessJni(): Boolean = jniVerified

    fun cancelSession(sessionId: Long?) {
        runCatching {
            if (sessionId != null && sessionId > 0L) FFmpegKit.cancel(sessionId)
            else FFmpegKit.cancel()
        }
    }

    private fun probeFfmpegKitInProcess(forceRetry: Boolean = false): Boolean {
        if (jniVerified && !forceRetry) return true
        if (jniProbeAttempted && !forceRetry) return false
        jniProbeAttempted = true
        return runCatching {
            val sess = FFmpegKit.executeWithArguments(arrayOf("-hide_banner", "-encoders"))
            val ok = ReturnCode.isSuccess(sess.returnCode)
            val logs = sess.allLogsAsString.orEmpty()
            val found = mutableSetOf<String>()
            val regex = Regex("""^\s*[VASF\.XBD]{6}\s+([A-Za-z0-9_\-]+)\s+""")
            logs.lineSequence().forEach { ln ->
                regex.find(ln)?.groupValues?.getOrNull(1)?.let { found.add(it.lowercase()) }
            }
            if (ok || found.size >= 10) {
                cachedEncoders = found
                jniVerified = true
                diagnostic = "FFmpeg 8.1 JNI פעיל (${found.size} מקודדים • 16KB / Android ${Build.VERSION.RELEASE})"
                detailedLog = "Engine: FFmpegKit 8.1 In-Process JNI (16KB Page Aligned)\n" +
                    "Device: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n" +
                    "Encoders loaded: ${found.size}\n" +
                    "Codecs check: mp3=${"libmp3lame" in found}, x264=${"libx264" in found}, flac=${"flac" in found}, opus=${"libopus" in found}, vorbis=${"libvorbis" in found}, gif=${"gif" in found}"
                true
            } else {
                detailedLog = "FFmpegKit JNI probe returned rc=${sess.returnCode}: ${logs.take(180)}"
                false
            }
        }.getOrElse { ex ->
            detailedLog = "FFmpegKit JNI unavailable (${ex.javaClass.simpleName}: ${ex.message?.take(120)})"
            false
        }
    }

    fun locateBinary(context: Context, forceRetry: Boolean = false): Pair<File, List<String>>? {
        if (!forceRetry) {
            cachedBin?.let { return it }
        } else {
            cachedBin = null
        }

        val logLines = mutableListOf<String>()
        if (detailedLog.isNotBlank()) logLines.add(detailedLog)

        invokeLibraryInit("com.yausername.youtubedl_android.YoutubeDL", context, logLines)
        invokeLibraryInit("com.yausername.ffmpeg.FFmpeg", context, logLines)

        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val officialRoots = listOf(
            File(context.noBackupFilesDir, "youtubedl-android"),
            File(context.filesDir, "youtubedl-android")
        ).filter { it.exists() }

        var officialHasFfmpegLibs = false
        for (r in officialRoots) {
            val foundLib = r.walkTopDown().maxDepth(7).any { it.isFile && it.name.startsWith("libavcodec") }
            if (foundLib) { officialHasFfmpegLibs = true; break }
        }

        val selfUnpackRoot = File(context.noBackupFilesDir, "sonify_ffmpeg_runtime_v3")
        if (nativeDir.exists()) {
            val nativeFiles = nativeDir.listFiles().orEmpty()
            logLines.add("nativeLibDir(${nativeFiles.size}): " + nativeFiles.joinToString(",") { it.name }.take(220))
            if (!officialHasFfmpegLibs) {
                nativeFiles.forEach { f ->
                    if (f.isFile && isZipFile(f)) {
                        val subDir = File(selfUnpackRoot, f.name.removeSuffix(".so").removeSuffix(".zip"))
                        ensureZipExtractedWithSymlinks(f, subDir, logLines)
                    }
                }
            }
        }

        val libDirs = linkedSetOf<String>()
        val candidates = mutableListOf<File>()

        fun scanRoot(root: File) {
            if (!root.exists()) return
            root.walkTopDown().maxDepth(8).forEach { f ->
                if (f.isDirectory && (f.name == "lib" || f.name == "lib64")) {
                    libDirs.add(f.absolutePath)
                } else if (f.isFile) {
                    val n = f.name.lowercase()
                    if ((n.endsWith(".so") || n.contains(".so.")) && !isZipFile(f)) {
                        f.parentFile?.absolutePath?.let { libDirs.add(it) }
                    }
                    if ((n == "ffmpeg" || (n.contains("ffmpeg") && !n.endsWith(".zip.so"))) && isElfBinary(f)) {
                        candidates.add(f)
                    }
                }
            }
        }

        officialRoots.forEach { scanRoot(it) }
        if (nativeDir.exists()) {
            libDirs.add(nativeDir.absolutePath)
            nativeDir.listFiles()?.forEach { f ->
                val n = f.name.lowercase()
                if (f.isFile && n.contains("ffmpeg") && !n.endsWith(".zip.so") && isElfBinary(f)) {
                    candidates.add(f)
                }
            }
        }
        if (!officialHasFfmpegLibs && selfUnpackRoot.exists()) {
            scanRoot(selfUnpackRoot)
        }

        val distinctLibs = libDirs.toList()
        val ldPath = distinctLibs.joinToString(":")
        val orderedCandidates = candidates
            .distinctBy { it.absolutePath }
            .sortedByDescending { it.absolutePath.startsWith(nativeDir.absolutePath) }

        var lastProbeErr = ""
        for (bin in orderedCandidates) {
            runCatching { if (!bin.canExecute()) bin.setExecutable(true, false) }
            val probe = probeFfmpegCandidate(context, bin, ldPath)
            if (probe.first) {
                val pair = bin to distinctLibs
                cachedBin = pair
                probeEncoders(context, pair)
                diagnostic = "FFmpeg PRO פעיל (${cachedEncoders.size} מקודדים)"
                logLines.add("SUCCESS binary: ${bin.name} (${cachedEncoders.size} encoders)")
                detailedLog = logLines.joinToString("\n")
                return pair
            } else {
                lastProbeErr = "${bin.name}: ${probe.second}"
                logLines.add("FAIL $lastProbeErr")
            }
        }

        diagnostic = if (lastProbeErr.isNotBlank()) {
            "FFmpeg לא הופעל (${lastProbeErr.take(90)})"
        } else {
            "מנוע Native HD פעיל (Android ${Build.VERSION.RELEASE})"
        }
        detailedLog = logLines.joinToString("\n")
        return null
    }

    private fun isZipFile(file: File): Boolean {
        if (!file.exists() || file.length() < 4L) return false
        return runCatching {
            FileInputStream(file).use {
                val b0 = it.read(); val b1 = it.read()
                b0 == 0x50 && b1 == 0x4B
            }
        }.getOrDefault(false)
    }

    private fun isElfBinary(file: File): Boolean {
        if (!file.exists() || file.length() < 16L) return false
        return runCatching {
            FileInputStream(file).use {
                val h = ByteArray(4)
                it.read(h) == 4 && h[0] == 0x7F.toByte() && h[1] == 'E'.code.toByte() && h[2] == 'L'.code.toByte() && h[3] == 'F'.code.toByte()
            }
        }.getOrDefault(false)
    }

    private fun invokeLibraryInit(className: String, context: Context, log: MutableList<String>) {
        val shortName = className.substringAfterLast('.')
        val res = runCatching {
            val cls = Class.forName(className)
            val inst: Any? = runCatching { cls.getMethod("getInstance").invoke(null) }.getOrNull()
                ?: runCatching { cls.getField("INSTANCE").get(null) }.getOrNull()
            val initMethod = cls.methods.firstOrNull {
                it.name == "init" && it.parameterTypes.size == 1 && Context::class.java.isAssignableFrom(it.parameterTypes[0])
            } ?: cls.declaredMethods.firstOrNull {
                it.name == "init" && it.parameterTypes.size == 1 && Context::class.java.isAssignableFrom(it.parameterTypes[0])
            } ?: error("no init(Context) method")
            initMethod.isAccessible = true
            initMethod.invoke(inst, context.applicationContext)
            "ok"
        }
        if (res.isSuccess) log.add("init $shortName: ok")
        else {
            val raw = res.exceptionOrNull()
            val real = if (raw is InvocationTargetException) raw.targetException ?: raw else raw
            log.add("init $shortName err: ${real?.javaClass?.simpleName}: ${real?.message?.take(80)}")
        }
    }

    private fun ensureZipExtractedWithSymlinks(zipSoFile: File, targetDir: File, log: MutableList<String>) {
        val marker = File(targetDir, ".done_v3_${zipSoFile.length()}")
        if (marker.exists()) return
        runCatching {
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()
            val canonicalRoot = targetDir.canonicalPath
            var count = 0
            val pendingSymlinks = mutableListOf<Pair<File, String>>()

            ZipInputStream(FileInputStream(zipSoFile)).use { zis ->
                var entry = zis.nextEntry
                val buf = ByteArray(16384)
                while (entry != null) {
                    val outFile = File(targetDir, entry.name)
                    if (outFile.canonicalPath.startsWith(canonicalRoot)) {
                        if (entry.isDirectory) outFile.mkdirs()
                        else {
                            outFile.parentFile?.mkdirs()
                            val baos = ByteArrayOutputStream()
                            var totalRead = 0
                            var isSmall = true
                            var fos: FileOutputStream? = null
                            var r: Int
                            while (zis.read(buf).also { r = it } > 0) {
                                if (isSmall && totalRead + r <= 200) baos.write(buf, 0, r)
                                else {
                                    if (isSmall) {
                                        isSmall = false
                                        fos = FileOutputStream(outFile)
                                        val prev = baos.toByteArray()
                                        if (prev.isNotEmpty()) fos?.write(prev)
                                    }
                                    fos?.write(buf, 0, r)
                                }
                                totalRead += r
                            }
                            fos?.close()

                            if (isSmall) {
                                val bytes = baos.toByteArray()
                                val textTarget = String(bytes, StandardCharsets.UTF_8).trim()
                                val looksLikeSymlink = bytes.size in 3..160 && !textTarget.contains('\n') &&
                                    (bytes[0] != 0x7F.toByte()) &&
                                    (textTarget.contains(".so") || textTarget.startsWith("../") || textTarget.startsWith("./") || textTarget.endsWith("ffmpeg"))
                                if (looksLikeSymlink) pendingSymlinks.add(outFile to textTarget)
                                else FileOutputStream(outFile).use { it.write(bytes) }
                            } else if (outFile.name == "ffmpeg" || outFile.name.endsWith(".so") || outFile.name.contains(".so.")) {
                                outFile.setExecutable(true, false)
                            }
                            count++
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            var symOk = 0
            pendingSymlinks.forEach { (linkFile, targetName) ->
                runCatching {
                    if (linkFile.exists()) linkFile.delete()
                    Os.symlink(targetName, linkFile.absolutePath)
                    symOk++
                }
            }
            targetDir.walkTopDown().maxDepth(6).forEach { f ->
                if (f.isFile && f.name.contains(".so.")) {
                    val alias = File(f.parentFile, f.name.substringBefore(".so.") + ".so")
                    if (!alias.exists()) runCatching { Os.symlink(f.name, alias.absolutePath) }
                }
            }
            marker.writeText("ok:$count,sym:$symOk")
            log.add("unzipped ${zipSoFile.name} -> $count files ($symOk symlinks)")
        }.onFailure {
            log.add("unzip ${zipSoFile.name} fail: ${it.message}")
        }
    }

    private fun probeFfmpegCandidate(context: Context, bin: File, ldPath: String): Pair<Boolean, String> {
        return runCatching {
            val pb = ProcessBuilder(bin.absolutePath, "-version").redirectErrorStream(true)
            val env = pb.environment()
            env["LD_LIBRARY_PATH"] = listOfNotNull(
                ldPath.takeIf { it.isNotBlank() },
                bin.parentFile?.absolutePath,
                env["LD_LIBRARY_PATH"]
            ).distinct().joinToString(":")
            env["HOME"] = context.cacheDir.absolutePath
            env["TMPDIR"] = context.cacheDir.absolutePath
            val p = pb.start()
            val out = p.inputStream.bufferedReader().use { it.readText() }
            val code = p.waitFor()
            if (code == 0) true to "OK"
            else false to "exit=$code ${out.lineSequence().firstOrNull().orEmpty().take(100)}"
        }.getOrElse { ex ->
            false to (ex.message?.take(100) ?: ex.javaClass.simpleName)
        }
    }

    private fun probeEncoders(context: Context, pair: Pair<File, List<String>>) {
        val (bin, libs) = pair
        val found = mutableSetOf<String>()
        runCatching {
            val pb = ProcessBuilder(bin.absolutePath, "-hide_banner", "-encoders").redirectErrorStream(true)
            val env = pb.environment()
            env["LD_LIBRARY_PATH"] = (libs + listOfNotNull(context.applicationInfo.nativeLibraryDir, bin.parentFile?.absolutePath, env["LD_LIBRARY_PATH"])).distinct().joinToString(":")
            val p = pb.start()
            val regex = Regex("""^\s*[VASF\.XBD]{6}\s+([A-Za-z0-9_\-]+)\s+""")
            p.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { ln ->
                    regex.find(ln)?.groupValues?.getOrNull(1)?.let { found.add(it.lowercase()) }
                }
            }
            p.waitFor()
        }
        cachedEncoders = found
    }

    fun availableEncoders(): Set<String> = cachedEncoders

    fun pickBestEncoder(preferred: List<String>, fallback: String): String {
        val avail = cachedEncoders
        if (avail.isEmpty()) return preferred.firstOrNull() ?: fallback
        return preferred.firstOrNull { it.lowercase() in avail } ?: fallback
    }

    fun executeWithProgress(
        context: Context,
        args: List<String>,
        expectedDurationMs: Long,
        onProcessCreated: (Process) -> Unit = {},
        onSessionCreated: (Long) -> Unit = {},
        onProgress: (fraction: Float, speed: String, eta: String) -> Unit
    ): Pair<Boolean, String> {
        // TIER 1: Native In-Process FFmpegKit 8.1 JNI (Android 8–17 + 16KB Page Size!)
        if (probeFfmpegKitInProcess(forceRetry = false)) {
            return executeViaFfmpegKitJni(args, expectedDurationMs, onSessionCreated, onProgress)
        }

        // TIER 2: Fallback binary ProcessBuilder
        val pair = locateBinary(context) ?: return false to "מנוע FFmpeg לא זמין"
        val (bin, extraLibs) = pair
        val cmd = listOf(bin.absolutePath) + args
        val pb = ProcessBuilder(cmd).redirectErrorStream(true)
        val env = pb.environment()
        env["LD_LIBRARY_PATH"] = (extraLibs + listOfNotNull(
            context.applicationInfo.nativeLibraryDir,
            bin.parentFile?.absolutePath,
            env["LD_LIBRARY_PATH"]
        )).distinct().joinToString(":")
        env["HOME"] = context.cacheDir.absolutePath
        env["TMPDIR"] = context.cacheDir.absolutePath

        val proc = try {
            pb.start()
        } catch (e: Exception) {
            return false to "שגיאת הפעלת FFmpeg: ${e.message}"
        }
        onProcessCreated(proc)

        val timeRegex = Regex("""time=(\d+):(\d+):(\d+(?:\.\d+)?)""")
        val speedRegex = Regex("""speed=\s*([0-9\.]+x)""")
        val durRegex = Regex("""Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)""")
        var totalDurSec = (expectedDurationMs / 1000.0).coerceAtLeast(0.0)
        val tailLog = ArrayDeque<String>(24)

        try {
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val ln = line ?: continue
                    if (tailLog.size >= 20) tailLog.removeFirst()
                    tailLog.addLast(ln)

                    if (totalDurSec <= 0.5) {
                        durRegex.find(ln)?.let { m ->
                            val h = m.groupValues[1].toDoubleOrNull() ?: 0.0
                            val mi = m.groupValues[2].toDoubleOrNull() ?: 0.0
                            val s = m.groupValues[3].toDoubleOrNull() ?: 0.0
                            val d = h * 3600.0 + mi * 60.0 + s
                            if (d > 0.2) totalDurSec = d
                        }
                    }

                    val tm = timeRegex.find(ln)
                    if (tm != null && totalDurSec > 0.2) {
                        val h = tm.groupValues[1].toDoubleOrNull() ?: 0.0
                        val mi = tm.groupValues[2].toDoubleOrNull() ?: 0.0
                        val s = tm.groupValues[3].toDoubleOrNull() ?: 0.0
                        val curSec = h * 3600.0 + mi * 60.0 + s
                        val frac = (curSec / totalDurSec).toFloat().coerceIn(0.01f, 0.99f)
                        val spdStr = speedRegex.find(ln)?.groupValues?.getOrNull(1).orEmpty()
                        val spdNum = spdStr.removeSuffix("x").toDoubleOrNull() ?: 0.0
                        val etaStr = if (spdNum > 0.05 && totalDurSec > curSec) {
                            val remSec = ((totalDurSec - curSec) / spdNum).toInt().coerceAtLeast(1)
                            String.format("%02d:%02d", remSec / 60, remSec % 60)
                        } else ""
                        onProgress(frac, spdStr, etaStr)
                    }
                }
            }
            val exitCode = proc.waitFor()
            return if (exitCode == 0) {
                onProgress(1f, "", "00:00")
                true to "OK"
            } else {
                val errSummary = tailLog.lastOrNull {
                    it.contains("Error", true) || it.contains("Invalid", true) || it.contains("Unknown", true) || it.contains("failed", true)
                } ?: tailLog.lastOrNull().orEmpty()
                false to "שגיאת המרה (קוד $exitCode): ${errSummary.take(140)}"
            }
        } catch (e: Exception) {
            runCatching { proc.destroyForcibly() }
            return false to (e.message ?: "ההמרה בוטלה")
        }
    }

    private fun executeViaFfmpegKitJni(
        args: List<String>,
        expectedDurationMs: Long,
        onSessionCreated: (Long) -> Unit,
        onProgress: (fraction: Float, speed: String, eta: String) -> Unit
    ): Pair<Boolean, String> {
        val timeRegex = Regex("""time=(\d+):(\d+):(\d+(?:\.\d+)?)""")
        val speedRegex = Regex("""speed=\s*([0-9\.]+x)""")
        val durRegex = Regex("""Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)""")
        val totalDurSecRef = AtomicReference((expectedDurationMs / 1000.0).coerceAtLeast(0.0))
        val tailLog = ArrayDeque<String>(24)
        val latch = CountDownLatch(1)
        val completedRef = AtomicReference<com.arthenica.ffmpegkit.FFmpegSession?>(null)

        return try {
            val session = FFmpegKit.executeWithArgumentsAsync(
                args.toTypedArray(),
                { finished ->
                    completedRef.set(finished)
                    latch.countDown()
                },
                { log ->
                    val ln = log?.message
                    if (ln != null) {
                        synchronized(tailLog) {
                            if (tailLog.size >= 22) tailLog.removeFirst()
                            tailLog.addLast(ln)
                        }
                        if (totalDurSecRef.get() <= 0.5) {
                            durRegex.find(ln)?.let { m ->
                                val h = m.groupValues[1].toDoubleOrNull() ?: 0.0
                                val mi = m.groupValues[2].toDoubleOrNull() ?: 0.0
                                val s = m.groupValues[3].toDoubleOrNull() ?: 0.0
                                val d = h * 3600.0 + mi * 60.0 + s
                                if (d > 0.2) totalDurSecRef.set(d)
                            }
                        }
                        val durNow = totalDurSecRef.get()
                        val tm = timeRegex.find(ln)
                        if (tm != null && durNow > 0.2) {
                            val h = tm.groupValues[1].toDoubleOrNull() ?: 0.0
                            val mi = tm.groupValues[2].toDoubleOrNull() ?: 0.0
                            val s = tm.groupValues[3].toDoubleOrNull() ?: 0.0
                            val curSec = h * 3600.0 + mi * 60.0 + s
                            val frac = (curSec / durNow).toFloat().coerceIn(0.01f, 0.99f)
                            val spdStr = speedRegex.find(ln)?.groupValues?.getOrNull(1).orEmpty()
                            val spdNum = spdStr.removeSuffix("x").toDoubleOrNull() ?: 0.0
                            val etaStr = if (spdNum > 0.05 && durNow > curSec) {
                                val remSec = ((durNow - curSec) / spdNum).toInt().coerceAtLeast(1)
                                String.format("%02d:%02d", remSec / 60, remSec % 60)
                            } else ""
                            onProgress(frac, spdStr, etaStr)
                        }
                    }
                },
                { stats ->
                    val durNow = totalDurSecRef.get()
                    if (stats != null && durNow > 0.2) {
                        val curMs = stats.time.toDouble()
                        if (curMs > 20.0) {
                            val curSec = curMs / 1000.0
                            val frac = (curSec / durNow).toFloat().coerceIn(0.01f, 0.99f)
                            val spdNum = stats.speed.toDouble()
                            val spdStr = if (spdNum > 0.05) String.format(java.util.Locale.US, "%.1fx", spdNum) else ""
                            val etaStr = if (spdNum > 0.05 && durNow > curSec) {
                                val remSec = ((durNow - curSec) / spdNum).toInt().coerceAtLeast(1)
                                String.format("%02d:%02d", remSec / 60, remSec % 60)
                            } else ""
                            onProgress(frac, spdStr, etaStr)
                        }
                    }
                }
            )
            onSessionCreated(session.sessionId)
            latch.await()

            val done = completedRef.get() ?: session
            val rc = done.returnCode
            when {
                ReturnCode.isSuccess(rc) -> {
                    onProgress(1f, "", "00:00")
                    true to "OK"
                }
                ReturnCode.isCancel(rc) -> false to "ההמרה בוטלה"
                else -> {
                    val errSummary = synchronized(tailLog) {
                        tailLog.lastOrNull {
                            it.contains("Error", true) || it.contains("Invalid", true) || it.contains("Unknown", true) || it.contains("failed", true)
                        } ?: tailLog.lastOrNull().orEmpty()
                    }
                    false to "שגיאת המרה ($rc): ${errSummary.take(150)}"
                }
            }
        } catch (e: InterruptedException) {
            FFmpegKit.cancel()
            false to "ההמרה בוטלה"
        } catch (e: Exception) {
            false to "שגיאת FFmpegKit: ${e.message?.take(120)}"
        }
    }
}

// =========================================================================
// 3B. מנוע גיבוי אנדרואיד חומרתי מלא (Native MediaExtractor + MediaCodec + MediaMuxer)
//     מבטיח שההמרה (וידאו->אודיו, אודיו->וידאו MP4, חיתוך/סיבוב/השתקה, החלפת פסקול ותמונות HD)
//     תעבוד חלק ב-100% גם במכשירים ללא FFmpeg!
// =========================================================================

object NativeAndroidMediaFallback {

    fun convertAudioToWavOrM4a(
        inputFile: File,
        outputFile: File,
        targetWav: Boolean,
        settings: AudioConvertSettings,
        srcDurationMs: Long,
        onProgress: (Float) -> Unit
    ): Pair<Boolean, String> {
        // Fast stream-copy path when target is M4A/M4R/AAC and source audio is already AAC without DSP changes!
        val needsDsp = abs(settings.volumeGainDb) > 0.3f || settings.fadeInSec > 0.1f || settings.fadeOutSec > 0.1f
        if (!targetWav && !needsDsp) {
            val fast = tryRemuxAudioToM4a(inputFile, outputFile, settings, srcDurationMs, onProgress)
            if (fast) return true to "OK"
        }

        // Full hardware MediaCodec PCM Decode -> optional DSP -> WAV or AAC M4A Encode!
        return runCatching {
            val extractor = MediaExtractor()
            extractor.setDataSource(inputFile.absolutePath)
            var audioIdx = -1; var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioIdx = i; fmt = f; break
                }
            }
            if (audioIdx < 0 || fmt == null) {
                extractor.release()
                return@runCatching false to "לא נמצא ערוץ שמע בקובץ"
            }
            extractor.selectTrack(audioIdx)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            val sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 96000)
            val ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            val startUs = if (settings.trimEnabled && settings.trimStartSec > 0.05f) (settings.trimStartSec * 1_000_000L).toLong() else 0L
            val endUs = when {
                settings.trimEnabled && settings.trimEndSec > settings.trimStartSec + 0.3f -> (settings.trimEndSec * 1_000_000L).toLong()
                settings.format == ConverterAudioFormat.M4R -> startUs + 39_500_000L
                else -> Long.MAX_VALUE
            }
            if (startUs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val tempWav = if (targetWav) outputFile else File(outputFile.parentFile, "tmp_pcm_${System.currentTimeMillis()}.wav")
            val gainMult = Math.pow(10.0, (settings.volumeGainDb / 20.0)).toFloat().coerceIn(0.1f, 8.0f)

            val decoder = MediaCodec.createDecoderByType(mime)
            var dataBytes = 0L
            try {
                decoder.configure(fmt, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var sawIn = false; var sawOut = false
                val totalUs = ((if (endUs < Long.MAX_VALUE) (endUs - startUs) else srcDurationMs * 1000L)).coerceAtLeast(1_000_000L)

                FileOutputStream(tempWav).use { fos ->
                    fos.write(ByteArray(44)) // placeholder WAV header
                    while (!sawOut) {
                        if (!sawIn) {
                            val inIdx = decoder.dequeueInputBuffer(8_000L)
                            if (inIdx >= 0) {
                                val buf = decoder.getInputBuffer(inIdx)
                                val sz = if (buf != null) extractor.readSampleData(buf, 0) else -1
                                val pts = extractor.sampleTime
                                if (sz < 0 || pts > endUs) {
                                    decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    sawIn = true
                                } else {
                                    decoder.queueInputBuffer(inIdx, 0, sz, pts, 0)
                                    extractor.advance()
                                }
                            }
                        }
                        val outIdx = decoder.dequeueOutputBuffer(info, 8_000L)
                        if (outIdx >= 0) {
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0 && info.presentationTimeUs >= startUs - 30_000L) {
                                val chunk = ByteArray(info.size)
                                outBuf.position(info.offset)
                                outBuf.get(chunk)
                                if (abs(gainMult - 1f) > 0.02f) {
                                    val bb = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
                                    for (pos in 0 until chunk.size - 1 step 2) {
                                        val s = (bb.getShort(pos) * gainMult).toInt().coerceIn(-32768, 32767).toShort()
                                        bb.putShort(pos, s)
                                    }
                                }
                                fos.write(chunk)
                                dataBytes += chunk.size
                                val frac = ((info.presentationTimeUs - startUs).toFloat() / totalUs.toFloat()).coerceIn(0.02f, if (targetWav) 0.98f else 0.52f)
                                onProgress(frac)
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOut = true
                        }
                    }
                }
            } finally {
                runCatching { decoder.stop(); decoder.release() }
                runCatching { extractor.release() }
            }

            if (dataBytes < 1024L) {
                tempWav.delete()
                return@runCatching false to "לא חולץ שמע מהקובץ"
            }

            // Write final WAV header
            RandomAccessFile(tempWav, "rw").use { raf ->
                raf.seek(0)
                raf.write(buildWavHeader(dataBytes, sr, ch, 16))
            }

            if (targetWav) {
                onProgress(1f)
                true to "OK"
            } else {
                val encRes = encodeWavToAacM4a(tempWav, outputFile, sr, ch, settings.bitrateKbps.coerceIn(64, 320)) { f ->
                    onProgress(0.52f + f * 0.48f)
                }
                tempWav.delete()
                encRes
            }
        }.getOrElse { false to "שגיאת מנוע Native: ${it.message}" }
    }

    private fun tryRemuxAudioToM4a(
        inputFile: File,
        outputFile: File,
        settings: AudioConvertSettings,
        srcDurationMs: Long,
        onProgress: (Float) -> Unit
    ): Boolean {
        return runCatching {
            val ext = MediaExtractor()
            ext.setDataSource(inputFile.absolutePath)
            var audioIdx = -1; var fmt: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val f = ext.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (m == MediaFormat.MIMETYPE_AUDIO_AAC) { audioIdx = i; fmt = f; break }
            }
            if (audioIdx < 0 || fmt == null) { ext.release(); return@runCatching false }
            ext.selectTrack(audioIdx)
            val startUs = if (settings.trimEnabled && settings.trimStartSec > 0.05f) (settings.trimStartSec * 1_000_000L).toLong() else 0L
            val endUs = when {
                settings.trimEnabled && settings.trimEndSec > settings.trimStartSec + 0.3f -> (settings.trimEndSec * 1_000_000L).toLong()
                settings.format == ConverterAudioFormat.M4R -> startUs + 39_500_000L
                else -> Long.MAX_VALUE
            }
            if (startUs > 0L) ext.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            val muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val outTrack = muxer.addTrack(fmt)
            muxer.start()
            val buf = ByteBuffer.allocate(256 * 1024)
            val info = MediaCodec.BufferInfo()
            var basePts = -1L
            val totalUs = (srcDurationMs * 1000L).coerceAtLeast(1_000_000L)
            try {
                while (true) {
                    val sz = ext.readSampleData(buf, 0)
                    if (sz < 0) break
                    val pts = ext.sampleTime
                    if (pts > endUs) break
                    if (basePts < 0L) basePts = pts
                    info.offset = 0; info.size = sz
                    info.presentationTimeUs = (pts - basePts).coerceAtLeast(0L)
                    info.flags = if ((ext.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(outTrack, buf, info)
                    onProgress((info.presentationTimeUs.toFloat() / totalUs.toFloat()).coerceIn(0.05f, 0.99f))
                    ext.advance()
                }
            } finally {
                runCatching { muxer.stop(); muxer.release() }
                runCatching { ext.release() }
            }
            onProgress(1f)
            outputFile.exists() && outputFile.length() > 512L
        }.getOrDefault(false)
    }

    private fun encodeWavToAacM4a(
        wavFile: File,
        outputM4a: File,
        sr: Int,
        ch: Int,
        bitrateKbps: Int,
        onProgress: (Float) -> Unit
    ): Pair<Boolean, String> {
        return runCatching {
            val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, ch).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateKbps * 1000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32768)
            }
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            val muxer = MediaMuxer(outputM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxTrack = -1; var muxStarted = false
            val totalBytes = (wavFile.length() - 44L).coerceAtLeast(1L)
            var readBytes = 0L
            val bytesPerFrame = ch * 2
            var sampleCursor = 0L

            try {
                encoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()
                val info = MediaCodec.BufferInfo()
                var sawIn = false; var sawOut = false
                FileInputStream(wavFile).use { fis ->
                    fis.skip(44L)
                    val readBuf = ByteArray(8192)
                    while (!sawOut) {
                        if (!sawIn) {
                            val inIdx = encoder.dequeueInputBuffer(8_000L)
                            if (inIdx >= 0) {
                                val inBuf = encoder.getInputBuffer(inIdx)
                                val maxRead = min(readBuf.size, inBuf?.capacity() ?: readBuf.size)
                                val n = fis.read(readBuf, 0, maxRead)
                                if (n <= 0) {
                                    encoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    sawIn = true
                                } else {
                                    inBuf?.clear(); inBuf?.put(readBuf, 0, n)
                                    val ptsUs = (sampleCursor * 1_000_000L) / sr
                                    sampleCursor += (n / bytesPerFrame)
                                    readBytes += n
                                    encoder.queueInputBuffer(inIdx, 0, n, ptsUs, 0)
                                    onProgress((readBytes.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 0.98f))
                                }
                            }
                        }
                        val outIdx = encoder.dequeueOutputBuffer(info, 8_000L)
                        when {
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                muxTrack = muxer.addTrack(encoder.outputFormat)
                                muxer.start(); muxStarted = true
                            }
                            outIdx >= 0 -> {
                                val outBuf = encoder.getOutputBuffer(outIdx)
                                if (outBuf != null && info.size > 0 && muxStarted && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                    outBuf.position(info.offset); outBuf.limit(info.offset + info.size)
                                    muxer.writeSampleData(muxTrack, outBuf, info)
                                }
                                encoder.releaseOutputBuffer(outIdx, false)
                                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) sawOut = true
                            }
                        }
                    }
                }
            } finally {
                runCatching { encoder.stop(); encoder.release() }
                if (muxStarted) runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
            onProgress(1f)
            (outputM4a.exists() && outputM4a.length() > 512L) to "OK"
        }.getOrElse { false to "שגיאת קידוד AAC: ${it.message}" }
    }

    /**
     * אודיו ← וידאו MP4 מלא באמצעות מקודד H.264 חומרתי + MediaMuxer (עובד גם בלי FFmpeg!)
     */
    fun createMp4FromAudioAndPoster(
        audioFile: File,
        posterPng: File,
        outputMp4: File,
        width: Int,
        height: Int,
        settings: AudioToVideoSettings,
        srcDurationMs: Long,
        onProgress: (Float) -> Unit
    ): Pair<Boolean, String> {
        return runCatching {
            val w = (width - (width % 16)).coerceIn(320, 1280)
            val h = (height - (height % 16)).coerceIn(320, 1280)
            val m4aAudio = File(outputMp4.parentFile, "a2v_aac_${System.currentTimeMillis()}.m4a")
            val audioConv = convertAudioToWavOrM4a(
                inputFile = audioFile,
                outputFile = m4aAudio,
                targetWav = false,
                settings = AudioConvertSettings(
                    format = ConverterAudioFormat.M4A,
                    bitrateKbps = settings.audioBitrateKbps,
                    trimEnabled = settings.trimEnabled,
                    trimStartSec = settings.trimStartSec,
                    trimEndSec = settings.trimEndSec
                ),
                srcDurationMs = srcDurationMs
            ) { f -> onProgress(f * 0.45f) }

            if (!audioConv.first || !m4aAudio.exists()) {
                m4aAudio.delete()
                return@runCatching false to audioConv.second
            }

            val bmp = BitmapFactory.decodeFile(posterPng.absolutePath)
                ?: return@runCatching false to "שגיאה ביצירת תמונת הרקע"
            val scaledBmp = Bitmap.createScaledBitmap(bmp, w, h, true)
            if (scaledBmp !== bmp) bmp.recycle()

            val aExt = MediaExtractor()
            aExt.setDataSource(m4aAudio.absolutePath)
            var aIdx = -1; var aFmt: MediaFormat? = null
            for (i in 0 until aExt.trackCount) {
                val f = aExt.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) { aIdx = i; aFmt = f; break }
            }
            if (aIdx < 0 || aFmt == null) {
                scaledBmp.recycle(); aExt.release(); m4aAudio.delete()
                return@runCatching false to "שגיאת ערוץ שמע"
            }
            aExt.selectTrack(aIdx)
            val durUs = if (aFmt.containsKey(MediaFormat.KEY_DURATION)) aFmt.getLong(MediaFormat.KEY_DURATION) else (srcDurationMs.coerceAtLeast(3000L) * 1000L)
            val totalSec = ((durUs / 1_000_000.0).coerceIn(1.0, 3600.0)).toInt()

            val fps = 2 // 2fps static HD card -> super-fast hardware render & ultra-compatible MP4!
            val vFmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 1_200_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            val vEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var vTrack = -1; var aTrack = -1; var muxStarted = false

            try {
                vEnc.configure(vFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                val inputSurface = vEnc.createInputSurface()
                vEnc.start()
                val vInfo = MediaCodec.BufferInfo()
                val totalFrames = (totalSec * fps).coerceAtLeast(4)

                fun drainVideo(eos: Boolean) {
                    if (eos) vEnc.signalEndOfInputStream()
                    while (true) {
                        val outIdx = vEnc.dequeueOutputBuffer(vInfo, if (eos) 12_000L else 0L)
                        when {
                            outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!eos) break
                            outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                vTrack = muxer.addTrack(vEnc.outputFormat)
                                aTrack = muxer.addTrack(aFmt)
                                muxer.start(); muxStarted = true
                            }
                            outIdx >= 0 -> {
                                val outBuf = vEnc.getOutputBuffer(outIdx)
                                if (outBuf != null && vInfo.size > 0 && muxStarted && (vInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                    outBuf.position(vInfo.offset); outBuf.limit(vInfo.offset + vInfo.size)
                                    muxer.writeSampleData(vTrack, outBuf, vInfo)
                                }
                                vEnc.releaseOutputBuffer(outIdx, false)
                                if ((vInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                            }
                        }
                    }
                }

                for (f in 0 until totalFrames) {
                    val c = inputSurface.lockCanvas(null)
                    c.drawBitmap(scaledBmp, 0f, 0f, null)
                    inputSurface.unlockCanvasAndPost(c)
                    drainVideo(false)
                    if (f % 4 == 0) onProgress(0.45f + (f.toFloat() / totalFrames.toFloat()) * 0.40f)
                }
                drainVideo(true)
                runCatching { inputSurface.release() }

                // Write AAC audio track samples cleanly
                if (muxStarted && aTrack >= 0) {
                    val aBuf = ByteBuffer.allocate(256 * 1024)
                    val aInfo = MediaCodec.BufferInfo()
                    while (true) {
                        val sz = aExt.readSampleData(aBuf, 0)
                        if (sz < 0) break
                        aInfo.offset = 0; aInfo.size = sz
                        aInfo.presentationTimeUs = aExt.sampleTime.coerceAtLeast(0L)
                        aInfo.flags = if ((aExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        muxer.writeSampleData(aTrack, aBuf, aInfo)
                        aExt.advance()
                    }
                }
            } finally {
                scaledBmp.recycle()
                runCatching { vEnc.stop(); vEnc.release() }
                if (muxStarted) runCatching { muxer.stop() }
                runCatching { muxer.release() }
                runCatching { aExt.release() }
                m4aAudio.delete()
            }
            onProgress(1f)
            (outputMp4.exists() && outputMp4.length() > 1024L) to "OK"
        }.getOrElse { false to "שגיאת יצירת וידאו Native: ${it.message}" }
    }

    fun remuxVideoNative(
        inputFile: File,
        outputMp4: File,
        settings: VideoConvertSettings,
        srcDurationMs: Long,
        onProgress: (Float) -> Unit
    ): Pair<Boolean, String> {
        return runCatching {
            val ext = MediaExtractor()
            ext.setDataSource(inputFile.absolutePath)
            val muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (settings.rotateDeg in listOf(90, 180, 270)) muxer.setOrientationHint(settings.rotateDeg)
            val trackMap = mutableMapOf<Int, Int>()
            for (i in 0 until ext.trackCount) {
                val f = ext.getTrackFormat(i)
                val m = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (m.startsWith("video/") || (!settings.muteAudio && m.startsWith("audio/"))) {
                    ext.selectTrack(i)
                    trackMap[i] = muxer.addTrack(f)
                }
            }
            if (trackMap.isEmpty()) { ext.release(); muxer.release(); return@runCatching false to "פורמט לא נתמך ללא FFmpeg" }
            val startUs = if (settings.trimEnabled && settings.trimStartSec > 0.05f) (settings.trimStartSec * 1_000_000L).toLong() else 0L
            val endUs = if (settings.trimEnabled && settings.trimEndSec > settings.trimStartSec + 0.3f) (settings.trimEndSec * 1_000_000L).toLong() else Long.MAX_VALUE
            if (startUs > 0L) ext.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            muxer.start()
            val buf = ByteBuffer.allocate(512 * 1024)
            val info = MediaCodec.BufferInfo()
            var basePts = -1L
            val totalUs = (srcDurationMs * 1000L).coerceAtLeast(1_000_000L)
            try {
                while (true) {
                    val sz = ext.readSampleData(buf, 0)
                    if (sz < 0) break
                    val tIdx = ext.sampleTrackIndex
                    val dstTrack = trackMap[tIdx]
                    val pts = ext.sampleTime
                    if (pts > endUs) break
                    if (dstTrack != null) {
                        if (basePts < 0L) basePts = pts
                        info.offset = 0; info.size = sz
                        info.presentationTimeUs = (pts - basePts).coerceAtLeast(0L)
                        info.flags = if ((ext.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        muxer.writeSampleData(dstTrack, buf, info)
                        onProgress((info.presentationTimeUs.toFloat() / totalUs.toFloat()).coerceIn(0.05f, 0.98f))
                    }
                    ext.advance()
                }
            } finally {
                runCatching { muxer.stop(); muxer.release() }
                runCatching { ext.release() }
            }
            onProgress(1f)
            (outputMp4.exists() && outputMp4.length() > 1024L) to "OK"
        }.getOrElse { false to "שגיאת המרת וידאו Native: ${it.message}" }
    }

    fun muxAudioIntoVideoNative(
        videoFile: File,
        audioFile: File,
        outputMp4: File,
        videoDurMs: Long,
        onProgress: (Float) -> Unit
    ): Pair<Boolean, String> {
        return runCatching {
            val m4a = File(outputMp4.parentFile, "mux_aac_${System.currentTimeMillis()}.m4a")
            val aOk = convertAudioToWavOrM4a(audioFile, m4a, false, AudioConvertSettings(format = ConverterAudioFormat.M4A), videoDurMs) {
                onProgress(it * 0.45f)
            }
            if (!aOk.first) return@runCatching false to aOk.second

            val vExt = MediaExtractor(); vExt.setDataSource(videoFile.absolutePath)
            val aExt = MediaExtractor(); aExt.setDataSource(m4a.absolutePath)
            var vIdx = -1; var vFmt: MediaFormat? = null
            for (i in 0 until vExt.trackCount) {
                val f = vExt.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) { vIdx = i; vFmt = f; break }
            }
            var aIdx = -1; var aFmt: MediaFormat? = null
            for (i in 0 until aExt.trackCount) {
                val f = aExt.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) { aIdx = i; aFmt = f; break }
            }
            if (vIdx < 0 || vFmt == null || aIdx < 0 || aFmt == null) {
                vExt.release(); aExt.release(); m4a.delete()
                return@runCatching false to "לא נמצאו ערוצי וידאו/אודיו תואמים"
            }
            vExt.selectTrack(vIdx); aExt.selectTrack(aIdx)
            val muxer = MediaMuxer(outputMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val dstV = muxer.addTrack(vFmt); val dstA = muxer.addTrack(aFmt)
            muxer.start()
            val buf = ByteBuffer.allocate(512 * 1024); val info = MediaCodec.BufferInfo()
            var maxVPts = 0L
            try {
                while (true) {
                    val sz = vExt.readSampleData(buf, 0); if (sz < 0) break
                    info.offset = 0; info.size = sz; info.presentationTimeUs = vExt.sampleTime.coerceAtLeast(0L)
                    if (info.presentationTimeUs > maxVPts) maxVPts = info.presentationTimeUs
                    info.flags = if ((vExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(dstV, buf, info); vExt.advance()
                }
                onProgress(0.75f)
                while (true) {
                    val sz = aExt.readSampleData(buf, 0); if (sz < 0) break
                    val pts = aExt.sampleTime.coerceAtLeast(0L)
                    if (maxVPts > 0L && pts > maxVPts) break
                    info.offset = 0; info.size = sz; info.presentationTimeUs = pts
                    info.flags = if ((aExt.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(dstA, buf, info); aExt.advance()
                }
            } finally {
                runCatching { muxer.stop(); muxer.release() }
                runCatching { vExt.release(); aExt.release() }
                m4a.delete()
            }
            onProgress(1f)
            (outputMp4.exists() && outputMp4.length() > 1024L) to "OK"
        }.getOrElse { false to "שגיאת Mux Native: ${it.message}" }
    }

    fun extractFrameNative(videoFile: File, timestampSec: Float, asPng: Boolean, outputFile: File): Pair<Boolean, String> {
        return runCatching {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(videoFile.absolutePath)
                val bmp = mmr.getFrameAtTime((timestampSec * 1_000_000L).toLong().coerceAtLeast(0L), MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: mmr.getFrameAtTime(0L)
                    ?: return@runCatching false to "לא ניתן לשלוף פריים מהווידאו"
                FileOutputStream(outputFile).use { out ->
                    bmp.compress(if (asPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 94, out)
                }
                bmp.recycle()
                (outputFile.exists() && outputFile.length() > 512L) to "OK"
            } finally {
                runCatching { mmr.release() }
            }
        }.getOrElse { false to "שגיאת חילוץ פריים: ${it.message}" }
    }

    private fun buildWavHeader(dataSize: Long, sampleRate: Int, channels: Int, bitsPerSample: Int): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII)); putInt((36L + dataSize).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII)); put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16); putShort(1); putShort(channels.toShort()); putInt(sampleRate)
            putInt(byteRate); putShort(blockAlign.toShort()); putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII)); putInt(dataSize.toInt())
        }.array()
    }
}

// =========================================================================
// 3C. מחלץ ציר זמן מקצועי (גלי קול אמיתיים מ-PCM + סטריפ פריימים מוידאו + עטיפת אלבום)
// =========================================================================

object MediaTimelineExtractor {

    fun extractWaveformPeaks(context: Context, uri: Uri, durationMs: Long, barCount: Int = 110): List<Float> {
        val count = barCount.coerceIn(48, 160)
        // 1. Try fast sparse PCM RMS decoding via MediaExtractor + MediaCodec (real audio amplitudes!)
        val decoded = runCatching { extractSparsePcmPeaks(context, uri, durationMs, count) }.getOrNull()
        if (decoded != null && decoded.size == count && decoded.any { it > 0.08f }) {
            return smoothAndNormalizePeaks(decoded)
        }
        // 2. Ultra-fast fallback: sample compressed audio frame sizes via MediaExtractor (very accurate VBR energy!)
        val pktPeaks = runCatching { extractPacketSizePeaks(context, uri, durationMs, count) }.getOrNull()
        if (pktPeaks != null && pktPeaks.size == count && pktPeaks.any { it > 0.08f }) {
            return smoothAndNormalizePeaks(pktPeaks)
        }
        // 3. Deterministic visual waveform fallback if container is unreadable by MediaExtractor
        val seed = uri.toString().hashCode().toLong()
        return List(count) { i ->
            val phase = (i.toDouble() / count) * Math.PI * 14.0 + (seed % 97)
            val env = 0.45 + 0.35 * kotlin.math.sin(phase) * kotlin.math.cos(phase * 0.37)
            val jitter = (((i * 31 + seed.toInt()) and 0x1F) / 31.0) * 0.25
            (env + jitter).toFloat().coerceIn(0.15f, 0.96f)
        }
    }

    private fun extractSparsePcmPeaks(context: Context, uri: Uri, durationMs: Long, count: Int): List<Float>? {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            var audioIdx = -1
            var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioIdx = i; fmt = f; break
                }
            }
            if (audioIdx < 0 || fmt == null) return null
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION)
            else (durationMs * 1000L)
            if (durUs <= 200_000L) return null

            extractor.selectTrack(audioIdx)
            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(fmt, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            val peaks = FloatArray(count)
            val deadlineMs = System.currentTimeMillis() + 2600L

            for (i in 0 until count) {
                if (System.currentTimeMillis() > deadlineMs) {
                    // Fill remaining slots with packet-size energy so we never stall the UI!
                    val targetUs = ((i.toDouble() + 0.5) / count.toDouble() * durUs).toLong()
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    val sz = extractor.sampleSize
                    peaks[i] = if (sz > 0) (sz.toFloat() / 2048f).coerceIn(0.1f, 1f) else 0.35f
                    continue
                }
                val targetUs = ((i.toDouble() + 0.5) / count.toDouble() * durUs).toLong()
                extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                decoder.flush()

                var maxAmp = 0f
                var decodedFrames = 0
                var attempts = 0
                while (decodedFrames < 2 && attempts < 8) {
                    attempts++
                    val inIdx = decoder.dequeueInputBuffer(4_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        val sz = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (sz > 0) {
                            decoder.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, 0)
                            break
                        }
                    }
                    val outIdx = decoder.dequeueOutputBuffer(info, 4_000L)
                    if (outIdx >= 0) {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size >= 2) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val n = shortBuf.remaining()
                            val step = (n / 256).coerceAtLeast(1)
                            var sumSq = 0.0
                            var samples = 0
                            var k = 0
                            while (k < n) {
                                val s = shortBuf.get(k).toFloat() / 32768f
                                sumSq += (s * s).toDouble()
                                samples++
                                k += step
                            }
                            if (samples > 0) {
                                val rms = kotlin.math.sqrt(sumSq / samples).toFloat()
                                if (rms > maxAmp) maxAmp = rms
                            }
                            decodedFrames++
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                    }
                }
                peaks[i] = maxAmp
            }
            return peaks.toList()
        } finally {
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun extractPacketSizePeaks(context: Context, uri: Uri, durationMs: Long, count: Int): List<Float>? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            var audioIdx = -1
            var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    audioIdx = i; fmt = f; break
                }
            }
            if (audioIdx < 0 || fmt == null) return null
            val durUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else (durationMs * 1000L)
            if (durUs <= 200_000L) return null
            extractor.selectTrack(audioIdx)

            val peaks = FloatArray(count)
            for (i in 0 until count) {
                val tUs = ((i.toDouble() + 0.5) / count.toDouble() * durUs).toLong()
                extractor.seekTo(tUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                var sum = 0L
                var n = 0
                repeat(4) {
                    val sz = extractor.sampleSize
                    if (sz > 0) { sum += sz; n++ }
                    extractor.advance()
                }
                peaks[i] = if (n > 0) (sum.toFloat() / n.toFloat()) else 0f
            }
            peaks.toList()
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun smoothAndNormalizePeaks(raw: List<Float>): List<Float> {
        val maxV = raw.maxOrNull()?.coerceAtLeast(0.001f) ?: 1f
        val norm = raw.map { (it / maxV).coerceIn(0f, 1f) }
        return norm.indices.map { i ->
            val prev = norm.getOrElse(i - 1) { norm[i] }
            val next = norm.getOrElse(i + 1) { norm[i] }
            val avg = (prev * 0.18f + norm[i] * 0.64f + next * 0.18f)
            // Lift quiet passages slightly for studio visual clarity (like CapCut / Audacity)
            (0.11f + Math.pow(avg.toDouble(), 0.72).toFloat() * 0.89f).coerceIn(0.11f, 1.0f)
        }
    }

    fun extractVideoFilmstrip(context: Context, uri: Uri, durationMs: Long, frameCount: Int = 12): List<Bitmap> {
        if (durationMs <= 100L) return emptyList()
        val mmr = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        try {
            mmr.setDataSource(context, uri)
            val durUs = durationMs * 1000L
            for (i in 0 until frameCount) {
                val tUs = ((i.toDouble() + 0.5) / frameCount.toDouble() * durUs).toLong().coerceAtLeast(0L)
                val bmp: Bitmap? = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        mmr.getScaledFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 180, 112)
                    } else {
                        mmr.getFrameAtTime(tUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                            val scaled = Bitmap.createScaledBitmap(raw, 160, 96, true)
                            if (scaled !== raw) raw.recycle()
                            scaled
                        }
                    }
                }.getOrNull()
                if (bmp != null) frames.add(bmp)
            }
        } catch (_: Exception) {
            // ignore
        } finally {
            runCatching { mmr.release() }
        }
        return frames
    }

    fun extractCoverBitmap(context: Context, uri: Uri): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            val bytes = mmr.embeddedPicture ?: return null
            val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            if (raw.width > 360 || raw.height > 360) {
                val scale = 360f / max(raw.width, raw.height).toFloat()
                val nw = (raw.width * scale).roundToInt().coerceAtLeast(64)
                val nh = (raw.height * scale).roundToInt().coerceAtLeast(64)
                Bitmap.createScaledBitmap(raw, nw, nh, true).also { if (it !== raw) raw.recycle() }
            } else raw
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    fun fileHasAudioTrack(file: File): Boolean {
        val ext = MediaExtractor()
        return try {
            ext.setDataSource(file.absolutePath)
            for (i in 0 until ext.trackCount) {
                val m = ext.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (m.startsWith("audio/")) return true
            }
            false
        } catch (_: Exception) {
            true
        } finally {
            runCatching { ext.release() }
        }
    }

    /**
     * Scans decoded waveform peaks with a sliding energy window to locate the highest-impact chorus/drop.
     */
    fun findBestPeakWindow(peaks: List<Float>, durationSec: Float, windowSec: Float): Pair<Float, Float> {
        val safeDur = durationSec.coerceAtLeast(1f)
        val win = windowSec.coerceIn(3f, safeDur)
        if (peaks.size < 8 || win >= safeDur - 0.5f) return 0f to safeDur
        val barsPerSec = peaks.size.toFloat() / safeDur
        val winBars = (win * barsPerSec).roundToInt().coerceIn(3, peaks.size)
        val minStartBar = if (safeDur > win * 1.5f) (peaks.size * 0.08f).toInt() else 0
        val maxStartBar = (peaks.size - winBars).coerceAtLeast(minStartBar)
        var bestIdx = minStartBar
        var bestScore = -1f
        for (i in minStartBar..maxStartBar) {
            var sum = 0f
            var peakMax = 0f
            for (j in i until (i + winBars).coerceAtMost(peaks.size)) {
                val v = peaks[j]
                sum += v * v
                if (v > peakMax) peakMax = v
            }
            val score = (sum / winBars) + peakMax * 0.25f
            if (score > bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        val st = ((bestIdx.toFloat() / peaks.size.toFloat()) * safeDur).coerceIn(0f, (safeDur - win).coerceAtLeast(0f))
        return st to (st + win).coerceAtMost(safeDur)
    }

    /**
     * Instantly detects dead silence at the start and end of a waveform for 1-tap edge trimming.
     */
    fun detectSilenceEdges(peaks: List<Float>, durationSec: Float, threshold: Float = 0.11f): Pair<Float, Float> {
        val safeDur = durationSec.coerceAtLeast(1f)
        if (peaks.size < 8) return 0f to safeDur
        val firstLoud = peaks.indexOfFirst { it >= threshold }.let { if (it < 0) 0 else it }
        val lastLoud = peaks.indexOfLast { it >= threshold }.let { if (it < 0) peaks.lastIndex else it }
        if (lastLoud <= firstLoud) return 0f to safeDur
        val startSec = (((firstLoud - 1).coerceAtLeast(0).toFloat() / peaks.size.toFloat()) * safeDur).coerceIn(0f, safeDur - 0.5f)
        val endSec = (((lastLoud + 2).coerceAtMost(peaks.size).toFloat() / peaks.size.toFloat()) * safeDur).coerceIn(startSec + 0.3f, safeDur)
        return startSec to endSec
    }

    /**
     * Scans waveform valleys to locate silent pauses and suggest automatic split timestamps.
     */
    fun detectSilenceSplitPoints(
        peaks: List<Float>,
        durationSec: Float,
        threshold: Float = 0.13f,
        minGapSec: Float = 1.6f
    ): List<Float> {
        val safeDur = durationSec.coerceAtLeast(2f)
        if (peaks.size < 16) return emptyList()
        val splits = mutableListOf<Float>()
        var inSilent = false
        var silStart = 0
        for (i in peaks.indices) {
            val quiet = peaks[i] <= threshold
            if (quiet && !inSilent) {
                inSilent = true
                silStart = i
            } else if (!quiet && inSilent) {
                inSilent = false
                val midBar = (silStart + i) * 0.5f
                val sec = (midBar / peaks.size.toFloat()) * safeDur
                if (sec > 1.0f && sec < safeDur - 1.0f && (splits.isEmpty() || sec - splits.last() >= minGapSec)) {
                    splits.add(sec)
                }
            }
        }
        return splits.take(24)
    }
}

// =========================================================================
// 4. בקר כלי ההמרה המתקדם (אודיו / וידאו / אודיו-לוידאו / מיזוג / החלפת פסקול / תור אצווה)
// =========================================================================

class SonifyMediaConverterController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val workDir = File(context.cacheDir, "sonify_converter_work").apply { mkdirs() }
    private val historyPrefs = context.applicationContext.getSharedPreferences("sonify_media_converter_v1", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(ConverterUiState())
    val state: StateFlow<ConverterUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    @Volatile private var activeProcess: Process? = null
    @Volatile private var activeFfmpegSessionId: Long? = null
    @Volatile private var cancelRequested = false

    init {
        loadHistory()
        restoreCustomFolder()
        scope.launch(Dispatchers.IO) {
            val ok = ConverterFfmpegRuntime.isAvailable(context)
            _state.update {
                it.copy(
                    ffmpegAvailable = ok,
                    ffmpegStatusText = ConverterFfmpegRuntime.diagnostic,
                    availableEncoderCount = ConverterFfmpegRuntime.availableEncoders().size
                )
            }
        }
    }

    fun clearBanner() { _state.update { it.copy(bannerMessage = null) } }
    fun clearError() { _state.update { it.copy(lastError = null) } }

    fun retryEngineProbe() {
        _state.update { it.copy(ffmpegStatusText = "מאתחל מנוע FFmpeg 8.1 JNI...") }
        scope.launch(Dispatchers.IO) {
            val ok = ConverterFfmpegRuntime.isAvailable(context, forceRetry = true)
            _state.update {
                it.copy(
                    ffmpegAvailable = ok,
                    ffmpegStatusText = ConverterFfmpegRuntime.diagnostic,
                    availableEncoderCount = ConverterFfmpegRuntime.availableEncoders().size,
                    bannerMessage = if (ok) "מנוע FFmpeg 8.1 PRO פעיל (Android 17 Ready)!" else "מנוע Native HD פעיל (WAV/M4A/MP4)"
                )
            }
        }
    }

    fun setCustomOutputFolder(treeUri: Uri?) {
        if (treeUri == null) {
            historyPrefs.edit().remove("custom_out_folder").apply()
            _state.update { it.copy(customOutputFolderUri = null, customOutputFolderName = "") }
            return
        }
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        historyPrefs.edit().putString("custom_out_folder", treeUri.toString()).apply()
        val readable = readableTreeName(treeUri)
        _state.update {
            it.copy(
                customOutputFolderUri = treeUri,
                customOutputFolderName = readable,
                bannerMessage = "תיקיית יעד נשמרה: $readable"
            )
        }
    }

    private fun restoreCustomFolder() {
        val raw = historyPrefs.getString("custom_out_folder", null) ?: return
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return
        val ok = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        if (ok) _state.update { it.copy(customOutputFolderUri = uri, customOutputFolderName = readableTreeName(uri)) }
    }

    fun addInputUris(uris: List<Uri>, replaceExisting: Boolean = false) {
        if (uris.isEmpty()) return
        scope.launch(Dispatchers.IO) {
            val probed = uris.mapNotNull { inspectUri(it) }
            if (probed.isEmpty()) return@launch
            _state.update { cur ->
                val next = if (replaceExisting) probed else (cur.inputQueue + probed).distinctBy { it.uri.toString() }
                cur.copy(inputQueue = next, lastError = null)
            }
        }
    }

    fun setSecondaryAudioUri(uri: Uri?) {
        if (uri == null) { _state.update { it.copy(secondaryAudioInput = null) }; return }
        scope.launch(Dispatchers.IO) {
            val info = inspectUri(uri)
            _state.update { it.copy(secondaryAudioInput = info) }
        }
    }

    fun removeInput(id: String) {
        _state.update { cur -> cur.copy(inputQueue = cur.inputQueue.filterNot { it.id == id }) }
    }

    fun moveInputUp(index: Int) {
        _state.update { cur ->
            if (index <= 0 || index >= cur.inputQueue.size) return@update cur
            val list = cur.inputQueue.toMutableList()
            val item = list.removeAt(index)
            list.add(index - 1, item)
            cur.copy(inputQueue = list)
        }
    }

    fun clearInputs() { _state.update { it.copy(inputQueue = emptyList(), secondaryAudioInput = null) } }

    fun cancelActiveConversion() {
        cancelRequested = true
        ConverterFfmpegRuntime.cancelSession(activeFfmpegSessionId)
        activeFfmpegSessionId = null
        runCatching { activeProcess?.destroyForcibly() }
        activeProcess = null
        activeJob?.cancel()
        activeJob = null
        _state.update { it.copy(isRunning = false, statusMessage = "ההמרה בוטלה", bannerMessage = "ההמרה הופסקה") }
    }

    // ---------------------------------------------------------------------
    // א. המרת אודיו / חילוץ אודיו מוידאו (12 פורמטים + שימור מלא של תמונת שיר ותגיות + DSP + Batch!)
    // ---------------------------------------------------------------------
    fun startAudioBatchConversion(settings: AudioConvertSettings) {
        val inputs = _state.value.inputQueue
        if (inputs.isEmpty()) {
            _state.update { it.copy(bannerMessage = "בחר לפחות קובץ אודיו או וידאו אחד מהמכשיר") }
            return
        }
        launchBatchJob(inputs) { idx, item ->
            val localIn = copyUriToTemp(item.uri, "in_a_${idx}_${sanitizeExt(item.displayName)}")
                ?: return@launchBatchJob Pair(false, "לא ניתן לקרוא את הקובץ ${item.displayName}")
            val baseName = item.displayName.substringBeforeLast(".").ifBlank { "Converted_Audio" }

            // 1. Extract ALL original metadata + embedded album cover art so NOTHING is ever destroyed!
            val srcMeta = if (settings.preserveOriginalMetadata || settings.preserveOriginalCover) {
                ConverterMetadataPreserver.extractSourceMetadata(context, item.uri, localIn)
            } else SourceMediaMetadata()

            val customCoverBytes = settings.customCoverUri?.let { ConverterMetadataPreserver.decodeUriToCleanJpeg(context, it) }
            val effectiveCoverBytes = customCoverBytes ?: if (settings.preserveOriginalCover) srcMeta.coverJpegBytes else null
            val effectiveMeta = SourceMediaMetadata(
                title = settings.metaTitle.trim().ifBlank { if (settings.preserveOriginalMetadata) srcMeta.title else "" },
                artist = settings.metaArtist.trim().ifBlank { if (settings.preserveOriginalMetadata) srcMeta.artist else "" },
                album = settings.metaAlbum.trim().ifBlank { if (settings.preserveOriginalMetadata) srcMeta.album else "" },
                albumArtist = if (settings.preserveOriginalMetadata) srcMeta.albumArtist else "",
                genre = if (settings.preserveOriginalMetadata) srcMeta.genre else "",
                year = if (settings.preserveOriginalMetadata) srcMeta.year else "",
                trackNumber = if (settings.preserveOriginalMetadata) srcMeta.trackNumber else "",
                composer = if (settings.preserveOriginalMetadata) srcMeta.composer else "",
                coverJpegBytes = effectiveCoverBytes
            )

            val tempCoverFile: File? = effectiveCoverBytes?.let { bytes ->
                runCatching {
                    File(workDir, "cov_${idx}_${System.currentTimeMillis()}.jpg").also { f ->
                        FileOutputStream(f).use { it.write(bytes) }
                    }
                }.getOrNull()
            }

            val outName = "${sanitizeFileName(baseName)}_${settings.format.label}.${settings.format.ext}"
            val tempOut = File(workDir, "out_a_${System.currentTimeMillis()}.${settings.format.ext}")
            var finalFileToDelete: File? = null

            try {
                // Re-probe FFmpeg if it wasn't cached yet
                if (!ConverterFfmpegRuntime.isAvailable(context)) {
                    val nativeSupported = settings.format in setOf(
                        ConverterAudioFormat.WAV,
                        ConverterAudioFormat.M4A,
                        ConverterAudioFormat.M4R,
                        ConverterAudioFormat.AAC
                    )
                    if (!nativeSupported) {
                        return@launchBatchJob Pair(
                            false,
                            "המרה אמיתית ל-${settings.format.label} דורשת מנוע FFmpeg (${ConverterFfmpegRuntime.diagnostic}). לחץ על תגית המנוע למעלה לאבחון, או המר ל-WAV / M4A במצב Native."
                        )
                    }
                    val useWav = (settings.format == ConverterAudioFormat.WAV)
                    val natExt = if (useWav) "wav" else settings.format.ext
                    val natMime = settings.format.mime
                    val natOut = File(workDir, "nat_a_${System.currentTimeMillis()}.$natExt")
                    val (nOk, nErr) = NativeAndroidMediaFallback.convertAudioToWavOrM4a(localIn, natOut, useWav, settings, item.durationMs) { f ->
                        updateItemProgress(idx, inputs.size, item.displayName, f, "NATIVE", "")
                    }
                    if (!nOk || !natOut.exists()) {
                        natOut.delete()
                        return@launchBatchJob Pair(false, nErr)
                    }
                    // Preserve 100% of title, artist, album AND embedded album cover art in Native mode too!
                    val taggedOut = ConverterMetadataPreserver.ensureOutputMetadataAndCover(natOut, natExt, effectiveMeta, workDir)
                    finalFileToDelete = taggedOut
                    val saved = exportOutputToDevice(taggedOut, outName, natMime, isVideo = false, isImage = false, formatLabel = settings.format.label)
                    natOut.delete()
                    return@launchBatchJob Pair(saved != null, if (saved != null) "נשמר עם כל הפרטים: ${saved.savedLocation}" else "שגיאה בשמירת הקובץ")
                }

                // Real FFmpeg conversion with full metadata + cover art preservation!
                val cmd = buildAudioFfmpegArgs(localIn, tempOut, settings, item.durationMs, tempCoverFile, effectiveMeta)
                val expDur = computeExpectedDurationMs(item.durationMs, settings.trimEnabled, settings.trimStartSec, settings.trimEndSec, settings.speedFactor, settings.format == ConverterAudioFormat.M4R)
                var (ok, err) = ConverterFfmpegRuntime.executeWithProgress(
                    context = context,
                    args = cmd,
                    expectedDurationMs = expDur,
                    onProcessCreated = { activeProcess = it },
                    onSessionCreated = { activeFfmpegSessionId = it },
                    onProgress = { f, spd, eta -> updateItemProgress(idx, inputs.size, item.displayName, f, spd, eta) }
                )
                // Clean retry without optional filters / cover stream if an optional filter failed (cover will STILL be injected below!)
                if (!ok && !cancelRequested) {
                    val safeArgs = buildAudioFfmpegArgs(localIn, tempOut, settings.copy(normalizeLoudness = false, noiseReduction = false, preset = ConverterAudioPreset.NONE), item.durationMs, null, effectiveMeta)
                    val retry = ConverterFfmpegRuntime.executeWithProgress(
                        context = context,
                        args = safeArgs,
                        expectedDurationMs = expDur,
                        onProcessCreated = { activeProcess = it },
                    onSessionCreated = { activeFfmpegSessionId = it },
                        onProgress = { f, spd, eta -> updateItemProgress(idx, inputs.size, item.displayName, f, spd, eta) }
                    )
                    ok = retry.first; err = retry.second
                }
                if (ok && tempOut.exists() && tempOut.length() > 256L) {
                    // Verify & guarantee embedded album cover art + ID3/MP4/WAV metadata are intact!
                    val verifiedOut = ConverterMetadataPreserver.ensureOutputMetadataAndCover(tempOut, settings.format.ext, effectiveMeta, workDir)
                    finalFileToDelete = verifiedOut
                    val saved = exportOutputToDevice(verifiedOut, outName, settings.format.mime, isVideo = false, isImage = false, formatLabel = settings.format.label)
                    Pair(saved != null, if (saved != null) "נשמר עם כל הפרטים: ${saved.savedLocation}" else "שגיאה בשמירת הקובץ")
                } else {
                    Pair(false, err)
                }
            } finally {
                localIn.delete()
                tempCoverFile?.delete()
                tempOut.delete()
                finalFileToDelete?.delete()
            }
        }
    }

    private fun buildAudioFfmpegArgs(
        input: File,
        output: File,
        s: AudioConvertSettings,
        srcDurationMs: Long,
        coverFile: File?,
        meta: SourceMediaMetadata
    ): List<String> {
        val args = mutableListOf("-y")
        if (s.trimEnabled && s.trimStartSec > 0.05f) {
            args.addAll(listOf("-ss", String.format(java.util.Locale.US, "%.2f", s.trimStartSec)))
        }
        args.addAll(listOf("-i", input.absolutePath))

        val useCover = coverFile != null && coverFile.exists() && s.format.supportsCoverArt
        if (useCover && coverFile != null) {
            args.addAll(listOf("-i", coverFile.absolutePath))
        }

        // Trim duration (M4R iPhone Ringtone auto-clamps to <= 40s!)
        val maxDurSec = when {
            s.trimEnabled && s.trimEndSec > s.trimStartSec + 0.3f -> {
                val raw = s.trimEndSec - s.trimStartSec
                if (s.format == ConverterAudioFormat.M4R) min(raw, 39.5f) else raw
            }
            s.format == ConverterAudioFormat.M4R -> 39.5f
            else -> 0f
        }
        if (maxDurSec > 0.2f) {
            args.addAll(listOf("-t", String.format(java.util.Locale.US, "%.2f", maxDurSec)))
        }

        if (useCover) {
            args.addAll(
                listOf(
                    "-map", "0:a:0",
                    "-map", "1:v:0",
                    "-c:v", "copy",
                    "-disposition:v:0", "attached_pic",
                    "-metadata:s:v", "title=Album cover",
                    "-metadata:s:v", "comment=Cover (front)"
                )
            )
        } else {
            args.addAll(listOf("-vn", "-map", "0:a:0"))
        }

        // Preserve ALL original source tags (lyrics, comments, disc, year, genre, etc.)!
        if (s.preserveOriginalMetadata) {
            args.addAll(listOf("-map_metadata", "0"))
        }

        // Build Studio Audio Filter Chain
        val af = mutableListOf<String>()
        if (abs(s.volumeGainDb) > 0.2f) {
            af.add("volume=${String.format(java.util.Locale.US, "%.1f", s.volumeGainDb)}dB")
        }
        if (s.bassBoostDb > 0.3f) {
            af.add("bass=g=${String.format(java.util.Locale.US, "%.1f", s.bassBoostDb)}:f=110:w=0.6")
        }
        if (s.noiseReduction) {
            af.add("afftdn=nf=-22")
        }
        when (s.preset) {
            ConverterAudioPreset.NONE -> Unit
            ConverterAudioPreset.NIGHTCORE -> af.add("asetrate=44100*1.22,aresample=44100,atempo=1.03")
            ConverterAudioPreset.SLOWED_REVERB -> af.add("asetrate=44100*0.86,aresample=44100,aecho=0.8:0.88:55:0.45")
            ConverterAudioPreset.BASS_HEAD -> af.add("bass=g=8:f=95:w=0.55,compand")
            ConverterAudioPreset.PODCAST_VOICE -> af.add("highpass=f=80,lowpass=f=12000,loudnorm=I=-16:TP=-1.5:LRA=11")
            ConverterAudioPreset.KARAOKE_NO_VOCAL -> af.add("stereotools=mlev=0.015625")
            ConverterAudioPreset.SPATIAL_8D -> af.add("apulsator=hz=0.14")
            ConverterAudioPreset.REVERSE -> af.add("areverse")
        }
        if (abs(s.speedFactor - 1.0f) > 0.02f && s.preset != ConverterAudioPreset.NIGHTCORE && s.preset != ConverterAudioPreset.SLOWED_REVERB) {
            val sp = s.speedFactor.coerceIn(0.5f, 2.0f)
            af.add("atempo=${String.format(java.util.Locale.US, "%.2f", sp)}")
        }
        if (s.fadeInSec > 0.1f) {
            af.add("afade=t=in:st=0:d=${String.format(java.util.Locale.US, "%.2f", s.fadeInSec)}")
        }
        if (s.fadeOutSec > 0.1f) {
            val effTotal = if (maxDurSec > 0.5f) maxDurSec else (srcDurationMs / 1000f)
            val fadeStart = (effTotal - s.fadeOutSec).coerceAtLeast(0.5f)
            if (effTotal > s.fadeOutSec + 0.5f) {
                af.add("afade=t=out:st=${String.format(java.util.Locale.US, "%.2f", fadeStart)}:d=${String.format(java.util.Locale.US, "%.2f", s.fadeOutSec)}")
            }
        }
        if (s.normalizeLoudness && s.preset != ConverterAudioPreset.PODCAST_VOICE) {
            af.add("loudnorm=I=-14:TP=-1.0:LRA=11")
        }
        if (af.isNotEmpty()) {
            args.addAll(listOf("-af", af.joinToString(",")))
        }

        // Pick best compiled encoder for target audio format
        val enc = ConverterFfmpegRuntime.pickBestEncoder(s.format.preferredEncoders, "aac")
        args.addAll(listOf("-c:a", enc))

        when (s.format) {
            ConverterAudioFormat.AMR -> {
                if (enc.contains("amr")) {
                    args.addAll(listOf("-ar", "8000", "-ac", "1", "-b:a", "12.2k"))
                } else {
                    args.addAll(listOf("-ar", "22050", "-ac", "1", "-b:a", "32k"))
                }
            }
            ConverterAudioFormat.OPUS -> {
                val opusSr = if (s.sampleRateHz in listOf(8000, 12000, 16000, 24000, 48000)) s.sampleRateHz else 48000
                args.addAll(listOf("-ar", opusSr.toString(), "-b:a", "${s.bitrateKbps.coerceIn(32, 320)}k"))
                if (s.channels in 1..2) args.addAll(listOf("-ac", s.channels.toString()))
            }
            ConverterAudioFormat.M4R -> {
                args.addAll(listOf("-b:a", "${s.bitrateKbps.coerceIn(96, 256)}k", "-f", "ipod"))
                if (s.sampleRateHz > 0) args.addAll(listOf("-ar", s.sampleRateHz.toString()))
                if (s.channels in 1..2) args.addAll(listOf("-ac", s.channels.toString()))
            }
            else -> {
                if (!s.format.isLossless) {
                    args.addAll(listOf("-b:a", "${s.bitrateKbps.coerceIn(64, 320)}k"))
                }
                if (s.sampleRateHz > 0) args.addAll(listOf("-ar", s.sampleRateHz.toString()))
                if (s.channels in 1..2) args.addAll(listOf("-ac", s.channels.toString()))
                if (s.format == ConverterAudioFormat.MP3) {
                    args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                }
            }
        }

        if (meta.title.isNotBlank()) args.addAll(listOf("-metadata", "title=${meta.title}"))
        if (meta.artist.isNotBlank()) args.addAll(listOf("-metadata", "artist=${meta.artist}"))
        if (meta.album.isNotBlank()) args.addAll(listOf("-metadata", "album=${meta.album}"))
        if (meta.albumArtist.isNotBlank()) args.addAll(listOf("-metadata", "album_artist=${meta.albumArtist}"))
        if (meta.genre.isNotBlank()) args.addAll(listOf("-metadata", "genre=${meta.genre}"))
        if (meta.year.isNotBlank()) args.addAll(listOf("-metadata", "date=${meta.year}"))

        args.add(output.absolutePath)
        return args
    }

    // ---------------------------------------------------------------------
    // ב. המרת אודיו לוידאו (Audio -> Video עם תמונה / רקע מעוצב / גל קול חי / ספקטרום!)
    // ---------------------------------------------------------------------
    fun startAudioToVideoConversion(settings: AudioToVideoSettings) {
        val inputs = _state.value.inputQueue
        if (inputs.isEmpty()) {
            _state.update { it.copy(bannerMessage = "בחר קובץ אודיו (או יותר) להמרה לוידאו") }
            return
        }
        val targetFmt = if (settings.format.isGif) ConverterVideoFormat.MP4 else settings.format
        val outW = if (settings.aspectRatio.w > 0) settings.aspectRatio.w else 1280
        val outH = if (settings.aspectRatio.h > 0) settings.aspectRatio.h else 720

        launchBatchJob(inputs) { idx, item ->
            val localAudio = copyUriToTemp(item.uri, "in_a2v_${idx}_${sanitizeExt(item.displayName)}")
                ?: return@launchBatchJob false to "שגיאה בקריאת קובץ האודיו"
            val posterPng = File(workDir, "poster_${System.currentTimeMillis()}.png")
            val baseName = item.displayName.substringBeforeLast(".").ifBlank { "Audio_Video" }
            val outName = "${sanitizeFileName(baseName)}_VIDEO.${targetFmt.ext}"
            val tempOut = File(workDir, "out_a2v_${System.currentTimeMillis()}.${targetFmt.ext}")

            try {
                // Render a crisp 100% RTL-compatible studio backdrop PNG via Android Canvas!
                renderAudioToVideoBackdropPng(
                    destFile = posterPng,
                    width = outW,
                    height = outH,
                    audioUri = item.uri,
                    customImgUri = settings.customImageUri,
                    theme = settings.bgTheme,
                    title = settings.overlayTitle.ifBlank { baseName },
                    artist = settings.overlayArtist,
                    showTextCard = settings.showTitleCard,
                    leaveSpaceForVisualizer = settings.visualMode != AudioToVideoVisualMode.STATIC_CARD
                )

                if (!ConverterFfmpegRuntime.isAvailable(context)) {
                    val natMp4 = File(workDir, "nat_a2v_${System.currentTimeMillis()}.mp4")
                    val natName = "${sanitizeFileName(baseName)}_VIDEO.mp4"
                    val (nOk, nErr) = NativeAndroidMediaFallback.createMp4FromAudioAndPoster(localAudio, posterPng, natMp4, outW, outH, settings, item.durationMs) { f ->
                        updateItemProgress(idx, inputs.size, item.displayName, f, "HW-AVC", "")
                    }
                    val resPair = if (nOk && natMp4.exists()) {
                        val saved = exportOutputToDevice(natMp4, natName, "video/mp4", isVideo = true, isImage = false, formatLabel = "MP4")
                        Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                    } else Pair(false, nErr)
                    natMp4.delete()
                    return@launchBatchJob resPair
                }
                val vEnc = ConverterFfmpegRuntime.pickBestEncoder(targetFmt.preferredVideoEncoders, "mpeg4")
                val aEnc = ConverterFfmpegRuntime.pickBestEncoder(targetFmt.preferredAudioEncoders, "aac")
                val expDur = computeExpectedDurationMs(item.durationMs, settings.trimEnabled, settings.trimStartSec, settings.trimEndSec, 1.0f, false)

                fun buildCmd(visualMode: AudioToVideoVisualMode): List<String> {
                    val cmd = mutableListOf("-y", "-loop", "1", "-framerate", settings.fps.toString(), "-i", posterPng.absolutePath)
                    if (settings.trimEnabled && settings.trimStartSec > 0.05f) {
                        cmd.addAll(listOf("-ss", String.format(java.util.Locale.US, "%.2f", settings.trimStartSec)))
                    }
                    cmd.addAll(listOf("-i", localAudio.absolutePath))
                    if (settings.trimEnabled && settings.trimEndSec > settings.trimStartSec + 0.4f) {
                        cmd.addAll(listOf("-t", String.format(java.util.Locale.US, "%.2f", settings.trimEndSec - settings.trimStartSec)))
                    }

                    val waveH = (outH * 0.24f).toInt().coerceIn(120, 320)
                    val waveW = (outW * 0.88f).toInt().let { it - (it % 2) }
                    val waveY = outH - waveH - (outH * 0.07f).toInt()
                    val waveCol = settings.bgTheme.waveHex

                    when (visualMode) {
                        AudioToVideoVisualMode.STATIC_CARD -> {
                            cmd.addAll(listOf("-map", "0:v:0", "-map", "1:a:0"))
                        }
                        AudioToVideoVisualMode.LIVE_WAVEFORM -> {
                            val fc = "[1:a]showwaves=s=${waveW}x${waveH}:mode=cline:rate=${settings.fps}:colors=${waveCol}[wv];[0:v][wv]overlay=(W-w)/2:${waveY}:format=auto[outv]"
                            cmd.addAll(listOf("-filter_complex", fc, "-map", "[outv]", "-map", "1:a:0"))
                        }
                        AudioToVideoVisualMode.LIVE_SPECTRUM -> {
                            val fc = "[1:a]showfreqs=s=${waveW}x${waveH}:mode=bar:fscale=log:ascale=sqrt:colors=${waveCol}[sp];[0:v][sp]overlay=(W-w)/2:${waveY}:format=auto[outv]"
                            cmd.addAll(listOf("-filter_complex", fc, "-map", "[outv]", "-map", "1:a:0"))
                        }
                        AudioToVideoVisualMode.LIVE_VECTORSCOPE -> {
                            val scopeSz = min(outW, outH) / 3
                            val evenSz = scopeSz - (scopeSz % 2)
                            val fc = "[1:a]avectorscope=s=${evenSz}x${evenSz}:rate=${settings.fps}:draw=line:zoom=1.5[vs];[0:v][vs]overlay=(W-w)/2:${outH - evenSz - 48}:format=auto[outv]"
                            cmd.addAll(listOf("-filter_complex", fc, "-map", "[outv]", "-map", "1:a:0"))
                        }
                    }

                    appendVideoEncoderArgs(cmd, vEnc, ConverterVideoQuality.HIGH, 0, targetFmt)
                    cmd.addAll(listOf("-c:a", aEnc, "-b:a", "${settings.audioBitrateKbps}k", "-pix_fmt", "yuv420p", "-shortest"))
                    if (targetFmt == ConverterVideoFormat.MP4 || targetFmt == ConverterVideoFormat.MOV) {
                        cmd.addAll(listOf("-movflags", "+faststart"))
                    }
                    cmd.add(tempOut.absolutePath)
                    return cmd
                }

                var (ok, err) = ConverterFfmpegRuntime.executeWithProgress(
                    context = context,
                    args = buildCmd(settings.visualMode),
                    expectedDurationMs = expDur,
                    onProcessCreated = { activeProcess = it },
                    onSessionCreated = { activeFfmpegSessionId = it },
                    onProgress = { f, spd, eta -> updateItemProgress(idx, inputs.size, item.displayName, f, spd, eta) }
                )
                // If showwaves/showfreqs filter isn't compiled into a custom FFmpeg build, gracefully fall back to Static Card!
                if (!ok && !cancelRequested && settings.visualMode != AudioToVideoVisualMode.STATIC_CARD) {
                    val retry = ConverterFfmpegRuntime.executeWithProgress(
                        context = context,
                        args = buildCmd(AudioToVideoVisualMode.STATIC_CARD),
                        expectedDurationMs = expDur,
                        onProcessCreated = { activeProcess = it },
                    onSessionCreated = { activeFfmpegSessionId = it },
                        onProgress = { f, spd, eta -> updateItemProgress(idx, inputs.size, item.displayName, f, spd, eta) }
                    )
                    ok = retry.first; err = retry.second
                }

                if (ok && tempOut.exists() && tempOut.length() > 1024L) {
                    val saved = exportOutputToDevice(tempOut, outName, targetFmt.mime, isVideo = true, isImage = false, formatLabel = targetFmt.label)
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירת הווידאו")
                } else {
                    false to err
                }
            } finally {
                localAudio.delete(); posterPng.delete(); tempOut.delete()
            }
        }
    }

    // ---------------------------------------------------------------------
    // ג. המרת וידאו לכל הפורמטים + דחיסה (WhatsApp/Discord) + GIF + עריכה (סיבוב/חיתוך/מהירות/צבע)
    // ---------------------------------------------------------------------
    fun startVideoBatchConversion(settings: VideoConvertSettings) {
        val inputs = _state.value.inputQueue
        if (inputs.isEmpty()) {
            _state.update { it.copy(bannerMessage = "בחר לפחות קובץ וידאו אחד מהמכשיר") }
            return
        }
        launchBatchJob(inputs) { idx, item ->
            val localIn = copyUriToTemp(item.uri, "in_v_${idx}_${sanitizeExt(item.displayName)}")
                ?: return@launchBatchJob false to "שגיאה בקריאת הקובץ ${item.displayName}"
            val baseName = item.displayName.substringBeforeLast(".").ifBlank { "Converted_Video" }
            val outName = "${sanitizeFileName(baseName)}_${settings.format.label}.${settings.format.ext}"
            val tempOut = File(workDir, "out_v_${System.currentTimeMillis()}.${settings.format.ext}")
            val paletteFile = File(workDir, "pal_${System.currentTimeMillis()}.png")

            try {
                if (!ConverterFfmpegRuntime.isAvailable(context)) {
                    val nativeVidOk = settings.format in setOf(ConverterVideoFormat.MP4, ConverterVideoFormat.MOV, ConverterVideoFormat.THREE_GP)
                    if (!nativeVidOk) {
                        return@launchBatchJob Pair(
                            false,
                            "המרה ל-${settings.format.label} דורשת מנוע FFmpeg (${ConverterFfmpegRuntime.diagnostic}). לחץ על תגית המנוע למעלה לאבחון, או בחר MP4 במצב Native."
                        )
                    }
                    val natOut = File(workDir, "nat_v_${System.currentTimeMillis()}.${settings.format.ext}")
                    val (nOk, nErr) = NativeAndroidMediaFallback.remuxVideoNative(localIn, natOut, settings, item.durationMs) { f ->
                        updateItemProgress(idx, inputs.size, item.displayName, f, "NATIVE", "")
                    }
                    val resPair = if (nOk && natOut.exists()) {
                        val saved = exportOutputToDevice(natOut, outName, settings.format.mime, isVideo = true, isImage = false, formatLabel = settings.format.label)
                        Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                    } else Pair(false, nErr)
                    natOut.delete()
                    return@launchBatchJob resPair
                }
                val expDur = computeExpectedDurationMs(item.durationMs, settings.trimEnabled, settings.trimStartSec, settings.trimEndSec, settings.speedFactor, false)

                if (settings.format.isGif) {
                    // 2-Pass High-Quality Animated GIF with custom palette!
                    val gifVfBase = buildString {
                        append("fps=${settings.gifFps.coerceIn(6, 24)},scale=${settings.gifWidth.coerceIn(240, 720)}:-1:flags=lanczos")
                        settings.colorFx.vfExpr?.let { append(",$it") }
                    }
                    val trimArgs = buildTrimArgs(settings.trimEnabled, settings.trimStartSec, settings.trimEndSec)
                    val pass1 = listOf("-y") + trimArgs + listOf("-i", localIn.absolutePath, "-vf", "$gifVfBase,palettegen", paletteFile.absolutePath)
                    val (p1Ok, p1Err) = ConverterFfmpegRuntime.executeWithProgress(context, pass1, expDur, { activeProcess = it }, { activeFfmpegSessionId = it }) { f, s, e ->
                        updateItemProgress(idx, inputs.size, item.displayName, f * 0.45f, s, e)
                    }
                    val (ok, err) = if (p1Ok && paletteFile.exists()) {
                        val pass2 = listOf("-y") + trimArgs + listOf("-i", localIn.absolutePath, "-i", paletteFile.absolutePath, "-lavfi", "$gifVfBase [x]; [x][1:v] paletteuse", tempOut.absolutePath)
                        ConverterFfmpegRuntime.executeWithProgress(context, pass2, expDur, { activeProcess = it }, { activeFfmpegSessionId = it }) { f, s, e ->
                            updateItemProgress(idx, inputs.size, item.displayName, 0.45f + f * 0.55f, s, e)
                        }
                    } else {
                        // Single-pass fallback
                        val single = listOf("-y") + trimArgs + listOf("-i", localIn.absolutePath, "-vf", gifVfBase, tempOut.absolutePath)
                        ConverterFfmpegRuntime.executeWithProgress(context, single, expDur, { activeProcess = it }, { activeFfmpegSessionId = it }) { f, s, e ->
                            updateItemProgress(idx, inputs.size, item.displayName, f, s, e)
                        }
                    }
                    if (ok && tempOut.exists() && tempOut.length() > 512L) {
                        val saved = exportOutputToDevice(tempOut, outName, "image/gif", isVideo = false, isImage = true, formatLabel = "GIF")
                        return@launchBatchJob Pair(saved != null, saved?.savedLocation ?: p1Err)
                    } else {
                        return@launchBatchJob false to err
                    }
                }

                val canRemux = settings.fastStreamCopy &&
                    settings.resolution == ConverterResolution.ORIGINAL &&
                    settings.rotateDeg == 0 && !settings.flipHorizontal && !settings.flipVertical &&
                    settings.aspectCrop == ConverterAspectRatio.ORIGINAL &&
                    abs(settings.speedFactor - 1f) < 0.02f && !settings.reverseVideo &&
                    settings.colorFx == ConverterVideoColorFx.NONE && settings.fps == 0

                val cmd = buildVideoFfmpegArgs(localIn, tempOut, settings, expDur, forceCopy = canRemux)
                var (ok, err) = ConverterFfmpegRuntime.executeWithProgress(
                    context = context,
                    args = cmd,
                    expectedDurationMs = expDur,
                    onProcessCreated = { activeProcess = it },
                    onSessionCreated = { activeFfmpegSessionId = it },
                    onProgress = { f, spd, eta -> updateItemProgress(idx, inputs.size, item.displayName, f, spd, eta) }
                )

                // If stream-copy container mismatch failed, automatically transcode cleanly!
                if (!ok && canRemux && !cancelRequested) {
                    val transCmd = buildVideoFfmpegArgs(localIn, tempOut, settings, expDur, forceCopy = false)
                    val retry = ConverterFfmpegRuntime.executeWithProgress(
                        context = context,
                        args = transCmd,
                        expectedDurationMs = expDur,
                        onProcessCreated = { activeProcess = it },
                    onSessionCreated = { activeFfmpegSessionId = it },
                        onProgress = { f, spd, eta -> updateItemProgress(idx, inputs.size, item.displayName, f, spd, eta) }
                    )
                    ok = retry.first; err = retry.second
                }

                if (ok && tempOut.exists() && tempOut.length() > 1024L) {
                    val saved = exportOutputToDevice(tempOut, outName, settings.format.mime, isVideo = true, isImage = false, formatLabel = settings.format.label)
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירת הקובץ")
                } else {
                    false to err
                }
            } finally {
                localIn.delete(); tempOut.delete(); paletteFile.delete()
            }
        }
    }

    private fun buildVideoFfmpegArgs(
        input: File,
        output: File,
        s: VideoConvertSettings,
        expectedDurMs: Long,
        forceCopy: Boolean
    ): List<String> {
        val args = mutableListOf("-y")
        args.addAll(buildTrimArgs(s.trimEnabled, s.trimStartSec, s.trimEndSec))
        args.addAll(listOf("-i", input.absolutePath))

        args.addAll(listOf("-map_metadata", "0"))
        if (forceCopy) {
            args.addAll(listOf("-c:v", "copy"))
            if (s.muteAudio) args.add("-an") else args.addAll(listOf("-c:a", "copy"))
            if (s.format == ConverterVideoFormat.MP4 || s.format == ConverterVideoFormat.MOV) {
                args.addAll(listOf("-movflags", "+faststart"))
            }
            args.add(output.absolutePath)
            return args
        }

        val vf = mutableListOf<String>()
        when (s.rotateDeg) {
            90 -> vf.add("transpose=1")
            180 -> vf.add("transpose=1,transpose=1")
            270 -> vf.add("transpose=2")
        }
        if (s.flipHorizontal) vf.add("hflip")
        if (s.flipVertical) vf.add("vflip")

        if (s.aspectCrop != ConverterAspectRatio.ORIGINAL && s.aspectCrop.w > 0 && s.aspectCrop.h > 0) {
            val ratio = s.aspectCrop.w.toFloat() / s.aspectCrop.h.toFloat()
            vf.add("crop=w='if(gt(iw/ih,${String.format(java.util.Locale.US, "%.4f", ratio)}),ih*${String.format(java.util.Locale.US, "%.4f", ratio)},iw)':h='if(gt(iw/ih,${String.format(java.util.Locale.US, "%.4f", ratio)}),ih,iw/${String.format(java.util.Locale.US, "%.4f", ratio)})'")
        }
        if (s.resolution != ConverterResolution.ORIGINAL) {
            vf.add("scale=-2:${s.resolution.heightPx}")
        } else {
            // Ensure even dimensions for YUV420P compatibility
            vf.add("scale=trunc(iw/2)*2:trunc(ih/2)*2")
        }
        s.colorFx.vfExpr?.let { vf.add(it) }
        if (abs(s.speedFactor - 1f) > 0.02f) {
            val ptsMult = (1.0 / s.speedFactor.coerceIn(0.5f, 2.0f))
            vf.add("setpts=${String.format(java.util.Locale.US, "%.3f", ptsMult)}*PTS")
        }
        if (s.reverseVideo) vf.add("reverse")
        if (s.fps > 0) vf.add("fps=${s.fps}")

        if (vf.isNotEmpty()) args.addAll(listOf("-vf", vf.joinToString(",")))

        // Compute dynamic bitrate if WhatsApp/Discord target-size compression is chosen!
        val computedTargetBitrateK = s.quality.maxTargetMb?.let { maxMb ->
            val durSec = (expectedDurMs / 1000.0).coerceAtLeast(3.0)
            val totalKbps = ((maxMb * 8192.0) / durSec).toInt()
            (totalKbps - (if (s.muteAudio) 0 else 112)).coerceIn(260, 4500)
        } ?: 0

        val vEnc = ConverterFfmpegRuntime.pickBestEncoder(s.format.preferredVideoEncoders, "mpeg4")
        appendVideoEncoderArgs(args, vEnc, s.quality, computedTargetBitrateK, s.format)
        args.addAll(listOf("-pix_fmt", "yuv420p"))

        if (s.muteAudio) {
            args.add("-an")
        } else {
            val aEnc = ConverterFfmpegRuntime.pickBestEncoder(s.format.preferredAudioEncoders, "aac")
            val af = mutableListOf<String>()
            if (abs(s.speedFactor - 1f) > 0.02f) {
                af.add("atempo=${String.format(java.util.Locale.US, "%.2f", s.speedFactor.coerceIn(0.5f, 2.0f))}")
            }
            if (s.reverseVideo) af.add("areverse")
            if (af.isNotEmpty()) args.addAll(listOf("-af", af.joinToString(",")))
            args.addAll(listOf("-c:a", aEnc, "-b:a", if (s.quality == ConverterVideoQuality.TINY || s.quality == ConverterVideoQuality.DISCORD_8MB) "96k" else "160k"))
        }

        if (s.format == ConverterVideoFormat.MP4 || s.format == ConverterVideoFormat.MOV) {
            args.addAll(listOf("-movflags", "+faststart"))
        }
        args.add(output.absolutePath)
        return args
    }

    // ---------------------------------------------------------------------
    // ד. כלי אולפן מתקדמים: מיזוג קבצים / החלפת פסקול בוידאו / חילוץ פריים תמונה / יוצר רינגטון
    // ---------------------------------------------------------------------
    fun startMergeQueue(asVideo: Boolean, audioFormat: ConverterAudioFormat, videoFormat: ConverterVideoFormat) {
        val inputs = _state.value.inputQueue
        if (inputs.size < 2) {
            _state.update { it.copy(bannerMessage = "בחר לפחות 2 קבצים למיזוג") }
            return
        }
        cancelRequested = false
        activeJob?.cancel()
        activeJob = scope.launch(Dispatchers.IO) {
            _state.update { it.copy(isRunning = true, currentFileIndex = 1, totalFiles = 1, currentFileName = "ממזג ${inputs.size} קבצים...", progressFraction = 0.05f, lastError = null) }
            val temps = mutableListOf<File>()
            val outExt = if (asVideo) videoFormat.ext else audioFormat.ext
            val outMime = if (asVideo) videoFormat.mime else audioFormat.mime
            val outLabel = if (asVideo) "MERGE ${videoFormat.label}" else "MERGE ${audioFormat.label}"
            val tempOut = File(workDir, "merged_${System.currentTimeMillis()}.$outExt")
            val totalDurMs = inputs.sumOf { it.durationMs.coerceAtLeast(3000L) }

            try {
                inputs.forEachIndexed { idx, item ->
                    val f = copyUriToTemp(item.uri, "m_${idx}_${sanitizeExt(item.displayName)}")
                    if (f != null) temps.add(f)
                }
                if (temps.size < 2) {
                    _state.update { it.copy(isRunning = false, lastError = "שגיאה בקריאת הקבצים למיזוג") }
                    return@launch
                }

                val args = mutableListOf("-y")
                temps.forEach { args.addAll(listOf("-i", it.absolutePath)) }

                if (asVideo) {
                    // Normalize resolution & fps across mixed videos then concat cleanly!
                    val fc = buildString {
                        temps.indices.forEach { i ->
                            append("[$i:v]scale=1280:720:force_original_aspect_ratio=decrease,pad=1280:720:(ow-iw)/2:(oh-ih)/2,setsar=1,fps=30[v$i];")
                            append("[$i:a]aformat=sample_rates=44100:channel_layouts=stereo[a$i];")
                        }
                        temps.indices.forEach { i -> append("[v$i][a$i]") }
                        append("concat=n=${temps.size}:v=1:a=1[outv][outa]")
                    }
                    val vEnc = ConverterFfmpegRuntime.pickBestEncoder(videoFormat.preferredVideoEncoders, "mpeg4")
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(videoFormat.preferredAudioEncoders, "aac")
                    args.addAll(listOf("-filter_complex", fc, "-map", "[outv]", "-map", "[outa]"))
                    appendVideoEncoderArgs(args, vEnc, ConverterVideoQuality.HIGH, 0, videoFormat)
                    args.addAll(listOf("-c:a", aEnc, "-b:a", "192k", "-pix_fmt", "yuv420p", tempOut.absolutePath))
                } else {
                    val fc = buildString {
                        temps.indices.forEach { i -> append("[$i:a]") }
                        append("concat=n=${temps.size}:v=0:a=1[outa]")
                    }
                    val aEnc = ConverterFfmpegRuntime.pickBestEncoder(audioFormat.preferredEncoders, "libmp3lame")
                    args.addAll(listOf("-filter_complex", fc, "-map", "[outa]", "-c:a", aEnc))
                    if (!audioFormat.isLossless) args.addAll(listOf("-b:a", "256k"))
                    args.add(tempOut.absolutePath)
                }

                val (ok, err) = ConverterFfmpegRuntime.executeWithProgress(context, args, totalDurMs, { activeProcess = it }, { activeFfmpegSessionId = it }) { f, spd, eta ->
                    _state.update { it.copy(progressFraction = f, speedLabel = spd, etaLabel = eta) }
                }
                if (ok && tempOut.exists() && tempOut.length() > 512L) {
                    val outName = "Sonify_Merged_${System.currentTimeMillis() % 100000}.$outExt"
                    val saved = exportOutputToDevice(tempOut, outName, outMime, isVideo = asVideo, isImage = false, formatLabel = outLabel)
                    _state.update { it.copy(isRunning = false, progressFraction = 1f, statusMessage = "המיזוג הושלם!", bannerMessage = "קובץ ממוזג נשמר: ${saved?.savedLocation ?: outName}") }
                } else {
                    _state.update { it.copy(isRunning = false, lastError = err) }
                }
            } finally {
                temps.forEach { it.delete() }; tempOut.delete(); activeProcess = null
            }
        }
    }

    fun startMuxAudioIntoVideo(mixWithOriginal: Boolean, origVol: Float, newAudioVol: Float) {
        val videoItem = _state.value.inputQueue.firstOrNull()
        val audioItem = _state.value.secondaryAudioInput
        if (videoItem == null || audioItem == null) {
            _state.update { it.copy(bannerMessage = "בחר וידאו בתור הראשי + קובץ אודיו להחלפה/מיקס") }
            return
        }
        cancelRequested = false
        activeJob?.cancel()
        activeJob = scope.launch(Dispatchers.IO) {
            _state.update { it.copy(isRunning = true, currentFileIndex = 1, totalFiles = 1, currentFileName = videoItem.displayName, progressFraction = 0.05f, lastError = null) }
            val vIn = copyUriToTemp(videoItem.uri, "mux_v_${sanitizeExt(videoItem.displayName)}")
            val aIn = copyUriToTemp(audioItem.uri, "mux_a_${sanitizeExt(audioItem.displayName)}")
            val tempOut = File(workDir, "mux_out_${System.currentTimeMillis()}.mp4")
            try {
                if (vIn == null || aIn == null) {
                    _state.update { it.copy(isRunning = false, lastError = "שגיאה בקריאת הקבצים") }; return@launch
                }
                if (!ConverterFfmpegRuntime.isAvailable(context)) {
                    val (nOk, nErr) = NativeAndroidMediaFallback.muxAudioIntoVideoNative(vIn, aIn, tempOut, videoItem.durationMs) { f ->
                        _state.update { it.copy(progressFraction = f, speedLabel = "NATIVE") }
                    }
                    if (nOk && tempOut.exists()) {
                        val outName = "${sanitizeFileName(videoItem.displayName.substringBeforeLast("."))}_MUX.mp4"
                        val saved = exportOutputToDevice(tempOut, outName, "video/mp4", isVideo = true, isImage = false, formatLabel = "MUX MP4")
                        _state.update { it.copy(isRunning = false, progressFraction = 1f, statusMessage = "פסקול הוטמע!", bannerMessage = "נשמר: ${saved?.savedLocation ?: outName}") }
                    } else {
                        _state.update { it.copy(isRunning = false, lastError = nErr) }
                    }
                    return@launch
                }
                val aEnc = ConverterFfmpegRuntime.pickBestEncoder(listOf("aac"), "aac")
                val args = mutableListOf("-y", "-i", vIn.absolutePath, "-i", aIn.absolutePath)
                if (mixWithOriginal) {
                    val fc = "[0:a]volume=${String.format(java.util.Locale.US, "%.2f", origVol)}[a0];[1:a]volume=${String.format(java.util.Locale.US, "%.2f", newAudioVol)}[a1];[a0][a1]amix=inputs=2:duration=first:dropout_transition=2[outa]"
                    args.addAll(listOf("-filter_complex", fc, "-map", "0:v:0", "-map", "[outa]", "-c:v", "copy", "-c:a", aEnc, "-b:a", "192k", "-shortest", "-movflags", "+faststart", tempOut.absolutePath))
                } else {
                    args.addAll(listOf("-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-c:a", aEnc, "-b:a", "192k", "-shortest", "-movflags", "+faststart", tempOut.absolutePath))
                }

                val (ok, err) = ConverterFfmpegRuntime.executeWithProgress(context, args, videoItem.durationMs, { activeProcess = it }, { activeFfmpegSessionId = it }) { f, spd, eta ->
                    _state.update { it.copy(progressFraction = f, speedLabel = spd, etaLabel = eta) }
                }
                if (ok && tempOut.exists() && tempOut.length() > 1024L) {
                    val outName = "${sanitizeFileName(videoItem.displayName.substringBeforeLast("."))}_MUX.mp4"
                    val saved = exportOutputToDevice(tempOut, outName, "video/mp4", isVideo = true, isImage = false, formatLabel = "MUX MP4")
                    _state.update { it.copy(isRunning = false, progressFraction = 1f, statusMessage = "פסקול הוטמע!", bannerMessage = "נשמר: ${saved?.savedLocation ?: outName}") }
                } else {
                    _state.update { it.copy(isRunning = false, lastError = err) }
                }
            } finally {
                vIn?.delete(); aIn?.delete(); tempOut.delete(); activeProcess = null
            }
        }
    }

    fun extractVideoSnapshot(timestampSec: Float, asPng: Boolean) {
        val videoItem = _state.value.inputQueue.firstOrNull()
        if (videoItem == null) {
            _state.update { it.copy(bannerMessage = "בחר קובץ וידאו לחילוץ תמונה") }; return
        }
        activeJob?.cancel()
        activeJob = scope.launch(Dispatchers.IO) {
            _state.update { it.copy(isRunning = true, currentFileIndex = 1, totalFiles = 1, currentFileName = videoItem.displayName, progressFraction = 0.25f, lastError = null) }
            val ext = if (asPng) "png" else "jpg"
            val mime = if (asPng) "image/png" else "image/jpeg"
            val tempOut = File(workDir, "frame_${System.currentTimeMillis()}.$ext")
            val vIn = copyUriToTemp(videoItem.uri, "snap_${sanitizeExt(videoItem.displayName)}")
            try {
                if (vIn == null) { _state.update { it.copy(isRunning = false, lastError = "שגיאה בקריאת הווידאו") }; return@launch }
                val (ok, err) = if (ConverterFfmpegRuntime.isAvailable(context)) {
                    val args = listOf("-y", "-ss", String.format(java.util.Locale.US, "%.2f", timestampSec.coerceAtLeast(0f)), "-i", vIn.absolutePath, "-frames:v", "1", "-q:v", "2", tempOut.absolutePath)
                    ConverterFfmpegRuntime.executeWithProgress(context, args, 1000L, { activeProcess = it }, { activeFfmpegSessionId = it }) { f, s, e ->
                        _state.update { it.copy(progressFraction = f, speedLabel = s, etaLabel = e) }
                    }
                } else {
                    NativeAndroidMediaFallback.extractFrameNative(vIn, timestampSec, asPng, tempOut)
                }
                if (ok && tempOut.exists() && tempOut.length() > 512L) {
                    val outName = "${sanitizeFileName(videoItem.displayName.substringBeforeLast("."))}_${timestampSec.roundToInt()}s.$ext"
                    val saved = exportOutputToDevice(tempOut, outName, mime, isVideo = false, isImage = true, formatLabel = ext.uppercase())
                    _state.update { it.copy(isRunning = false, progressFraction = 1f, statusMessage = "תמונה חולצה!", bannerMessage = "נשמרה בגלריה: ${saved?.savedLocation ?: outName}") }
                } else {
                    _state.update { it.copy(isRunning = false, lastError = err) }
                }
            } finally {
                vIn?.delete(); tempOut.delete(); activeProcess = null
            }
        }
    }

    // ---------------------------------------------------------------------
    // ה. חותך וידאו ואודיו מקצועי (גלי קול + פריימים + שמור קטע / מחק אמצע / פיצול וקטעים!)
    // ---------------------------------------------------------------------
    private var timelineLoadJob: Job? = null

    fun loadTimelinePreview(item: ConverterInputFile?) {
        timelineLoadJob?.cancel()
        if (item == null) {
            _state.update { it.copy(timelinePreview = null) }
            return
        }
        val key = item.uri.toString()
        val existing = _state.value.timelinePreview
        if (existing != null && existing.uriString == key && !existing.isLoading && existing.waveformPeaks.isNotEmpty()) {
            return
        }
        _state.update {
            it.copy(
                timelinePreview = MediaTimelinePreview(
                    uriString = key,
                    durationMs = item.durationMs,
                    isVideo = item.isVideo,
                    isLoading = true
                )
            )
        }
        timelineLoadJob = scope.launch(Dispatchers.IO) {
            val peaks = MediaTimelineExtractor.extractWaveformPeaks(context, item.uri, item.durationMs, 112)
            _state.update { cur ->
                if (cur.timelinePreview?.uriString != key) cur
                else cur.copy(timelinePreview = cur.timelinePreview.copy(waveformPeaks = peaks))
            }
            val thumbs = if (item.isVideo) {
                MediaTimelineExtractor.extractVideoFilmstrip(context, item.uri, item.durationMs, 12)
            } else emptyList()
            val cover = if (!item.isVideo) {
                MediaTimelineExtractor.extractCoverBitmap(context, item.uri)
            } else null
            _state.update { cur ->
                if (cur.timelinePreview?.uriString != key) cur
                else cur.copy(
                    timelinePreview = cur.timelinePreview.copy(
                        waveformPeaks = peaks,
                        videoThumbnails = thumbs,
                        coverBitmap = cover,
                        isLoading = false
                    )
                )
            }
        }
    }

    /**
     * Deep FFmpeg `silencedetect` scanner for ultra-accurate podcast/lecture pause splitting
     * (falls back cleanly to instant waveform valley scan if FFmpeg is unavailable).
     */
    fun detectSilenceSplitsAsync(
        item: ConverterInputFile,
        noiseDb: Int = -32,
        minSilenceSec: Float = 0.65f,
        onResult: (List<Float>, String) -> Unit
    ) {
        scope.launch(Dispatchers.IO) {
            val durSec = (item.durationMs / 1000f).coerceAtLeast(1f)
            if (!ConverterFfmpegRuntime.isAvailable(context)) {
                val peaks = _state.value.timelinePreview?.waveformPeaks.orEmpty()
                val localPts = MediaTimelineExtractor.detectSilenceSplitPoints(peaks, durSec)
                withContext(Dispatchers.Main) {
                    onResult(localPts, if (localPts.isNotEmpty()) "זוהו ${localPts.size} הפסקות מהגל" else "לא זוהו הפסקות שקטות בולטות")
                }
                return@launch
            }
            val localIn = copyUriToTemp(item.uri, "sil_scan_${System.currentTimeMillis()}_${sanitizeExt(item.displayName)}")
            if (localIn == null) {
                withContext(Dispatchers.Main) { onResult(emptyList(), "שגיאה בקריאת הקובץ לסריקת שתיקות") }
                return@launch
            }
            try {
                val filterExpr = "silencedetect=noise=${noiseDb}dB:d=${String.format(java.util.Locale.US, "%.2f", minSilenceSec.coerceIn(0.25f, 3.0f))}"
                val args = listOf("-hide_banner", "-i", localIn.absolutePath, "-af", filterExpr, "-f", "null", "-")
                val rawLogs = StringBuilder()
                val cmdLine = args.joinToString(" ") { a ->
                    if (a.any { it.isWhitespace() || it == '"' || it == '\'' }) "\"${a.replace("\"", "\\\"")}\"" else a
                }
                runCatching {
                    val session = FFmpegKit.execute(cmdLine)
                    rawLogs.append(session?.allLogsAsString.orEmpty())
                }
                val text = rawLogs.toString()
                val startMatches = Regex("silence_start:\\s*([0-9.]+)").findAll(text).mapNotNull { it.groupValues[1].toFloatOrNull() }.toList()
                val endMatches = Regex("silence_end:\\s*([0-9.]+)").findAll(text).mapNotNull { it.groupValues[1].toFloatOrNull() }.toList()
                val splits = mutableListOf<Float>()
                val count = min(startMatches.size, endMatches.size)
                for (i in 0 until count) {
                    val mid = (startMatches[i] + endMatches[i]) * 0.5f
                    if (mid > 0.6f && mid < durSec - 0.6f && (splits.isEmpty() || mid - splits.last() >= 0.8f)) {
                        splits.add(mid)
                    }
                }
                val finalPts = if (splits.isNotEmpty()) splits.take(30) else {
                    MediaTimelineExtractor.detectSilenceSplitPoints(_state.value.timelinePreview?.waveformPeaks.orEmpty(), durSec)
                }
                withContext(Dispatchers.Main) {
                    onResult(
                        finalPts,
                        if (finalPts.isNotEmpty()) "זוהו אוטומטית ${finalPts.size} הפסקות שתיקה!"
                        else "לא נמצאו שתיקות משמעותיות בקובץ"
                    )
                }
            } finally {
                localIn.delete()
            }
        }
    }

    private fun buildAtempoFilterChain(targetFactor: Double): List<String> {
        var rem = targetFactor.coerceIn(0.25, 4.0)
        if (abs(rem - 1.0) <= 0.015) return emptyList()
        val out = mutableListOf<String>()
        while (rem > 2.0) {
            out.add("atempo=2.0")
            rem /= 2.0
        }
        while (rem < 0.5) {
            out.add("atempo=0.5")
            rem /= 0.5
        }
        if (abs(rem - 1.0) > 0.015) {
            out.add("atempo=${String.format(java.util.Locale.US, "%.4f", rem)}")
        }
        return out
    }

    private fun buildVideoBaseTransforms(req: ProCutterExportRequest, includeAspectCrop: Boolean): MutableList<String> {
        val parts = mutableListOf<String>()
        when (req.videoRotateDeg % 360) {
            90 -> parts.add("transpose=1")
            180 -> parts.add("hflip,vflip")
            270 -> parts.add("transpose=2")
        }
        if (req.videoFlipH) parts.add("hflip")
        if (req.videoFlipV) parts.add("vflip")
        if (includeAspectCrop && req.videoAspectCrop != ConverterAspectRatio.ORIGINAL && req.videoAspectCrop.w > 0 && req.videoAspectCrop.h > 0) {
            val tw = req.videoAspectCrop.w
            val th = req.videoAspectCrop.h
            parts.add("scale=$tw:$th:force_original_aspect_ratio=increase,crop=$tw:$th")
        } else {
            parts.add("scale=trunc(iw/2)*2:trunc(ih/2)*2")
        }
        req.videoColorFx.vfExpr?.let { parts.add(it) }
        return parts
    }

    private fun buildVideoFadeFilters(fadeInSec: Float, fadeOutSec: Float, effDurSec: Float, syncVideoFade: Boolean): List<String> {
        if (!syncVideoFade) return emptyList()
        val out = mutableListOf<String>()
        if (fadeInSec > 0.08f && effDurSec > fadeInSec + 0.15f) {
            out.add("fade=t=in:st=0:d=${String.format(java.util.Locale.US, "%.2f", fadeInSec)}")
        }
        if (fadeOutSec > 0.08f && effDurSec > fadeOutSec + 0.15f) {
            val st = (effDurSec - fadeOutSec).coerceAtLeast(0.05f)
            out.add("fade=t=out:st=${String.format(java.util.Locale.US, "%.2f", st)}:d=${String.format(java.util.Locale.US, "%.2f", fadeOutSec)}")
        }
        return out
    }

    private fun hasAnyProCutterFx(req: ProCutterExportRequest, isVideo: Boolean): Boolean {
        val audioFx = req.fadeInSec > 0.08f || req.fadeOutSec > 0.08f ||
            abs(req.volumeMultiplier - 1f) > 0.03f || abs(req.speedFactor - 1f) > 0.03f ||
            abs(req.pitchSemitones) > 0.15f || req.normalizeLoudness || req.reverseClip ||
            req.extractAudioOnly || req.muteVideoAudio
        val videoFx = isVideo && (
            (req.videoRotateDeg % 360) != 0 ||
                req.videoFlipH || req.videoFlipV ||
                req.videoAspectCrop != ConverterAspectRatio.ORIGINAL ||
                req.videoColorFx != ConverterVideoColorFx.NONE
            )
        return audioFx || videoFx
    }

    fun startProCutExport(item: ConverterInputFile, req: ProCutterExportRequest) {
        val totalSec = (item.durationMs / 1000f).coerceAtLeast(0.5f)
        val safeStart = req.startSec.coerceIn(0f, (totalSec - 0.1f).coerceAtLeast(0f))
        val safeEnd = (if (req.endSec <= safeStart + 0.05f) totalSec else req.endSec).coerceIn(safeStart + 0.1f, totalSec)

        // Build target keep segments depending on Cutter Mode (with custom clip reordering & duplication support!)
        val keepSegments: List<Pair<Float, Float>> = when (req.mode) {
            ProCutterMode.TRIM_KEEP -> listOf(safeStart to safeEnd)
            ProCutterMode.CUT_MIDDLE -> buildList {
                if (safeStart > 0.15f) add(0f to safeStart)
                if (safeEnd < totalSec - 0.15f) add(safeEnd to totalSec)
            }
            ProCutterMode.SPLIT_CLIPS -> {
                val pts = req.splitPointsSec
                    .filter { it > 0.2f && it < totalSec - 0.2f }
                    .distinctBy { (it * 10f).roundToInt() }
                    .sorted()
                val bounds = listOf(0f) + pts + listOf(totalSec)
                val allSegs = (0 until bounds.size - 1).map { i -> bounds[i] to bounds[i + 1] }
                if (req.orderedClipIndices.isNotEmpty()) {
                    req.orderedClipIndices.mapNotNull { idx -> allSegs.getOrNull(idx) }
                } else {
                    val keepSet = if (req.keptClipIndices.isEmpty()) allSegs.indices.toSet() else req.keptClipIndices
                    allSegs.filterIndexed { idx, _ -> idx in keepSet }
                }
            }
        }

        if (keepSegments.isEmpty()) {
            _state.update { it.copy(bannerMessage = "לא נשארו קטעים לייצוא — ודא שלפחות קטע אחד מסומן לשמירה") }
            return
        }

        cancelRequested = false
        activeJob?.cancel()
        activeJob = scope.launch(Dispatchers.IO) {
            val baseName = item.displayName.substringBeforeLast(".").ifBlank { "Sonify_Cut" }
            val isVid = item.isVideo && !req.extractAudioOnly
            val outExt = if (isVid) req.videoFormat.ext else req.audioFormat.ext
            val outMime = if (isVid) req.videoFormat.mime else req.audioFormat.mime
            val outFmtLabel = if (isVid) req.videoFormat.label else req.audioFormat.label
            val modeTag = when (req.mode) {
                ProCutterMode.TRIM_KEEP -> if (req.audioFormat == ConverterAudioFormat.M4R) "RINGTONE" else "CUT"
                ProCutterMode.CUT_MIDDLE -> "TRIMMED"
                ProCutterMode.SPLIT_CLIPS -> if (req.exportSeparateClips) "PART" else "EDITED"
            }

            _state.update {
                it.copy(
                    isRunning = true,
                    currentFileIndex = 1,
                    totalFiles = if (req.mode == ProCutterMode.SPLIT_CLIPS && req.exportSeparateClips) keepSegments.size else 1,
                    currentFileName = item.displayName,
                    progressFraction = 0.03f,
                    speedLabel = "",
                    etaLabel = "",
                    statusMessage = "מכין עריכה וחיתוך מקצועי...",
                    lastError = null
                )
            }

            val localIn = copyUriToTemp(item.uri, "cut_in_${System.currentTimeMillis()}_${sanitizeExt(item.displayName)}")
            if (localIn == null) {
                _state.update { it.copy(isRunning = false, lastError = "שגיאה בקריאת הקובץ לחיתוך") }
                return@launch
            }

            val srcMeta = if (!isVid && req.preserveMetadataAndCover) {
                ConverterMetadataPreserver.extractSourceMetadata(context, item.uri, localIn)
            } else SourceMediaMetadata()
            val tempCoverFile: File? = if (!isVid && req.preserveMetadataAndCover && srcMeta.coverJpegBytes != null && req.audioFormat.supportsCoverArt) {
                runCatching {
                    File(workDir, "cut_cov_${System.currentTimeMillis()}.jpg").also { f ->
                        FileOutputStream(f).use { it.write(srcMeta.coverJpegBytes) }
                    }
                }.getOrNull()
            } else null

            val ffmpegReady = ConverterFfmpegRuntime.isAvailable(context)

            try {
                // CASE 1: Export each kept split segment as a separate file (Part 1, Part 2, ...)
                if (req.mode == ProCutterMode.SPLIT_CLIPS && req.exportSeparateClips) {
                    var okCount = 0
                    var lastErr: String? = null
                    for ((partIdx, seg) in keepSegments.withIndex()) {
                        if (!isActive || cancelRequested) break
                        val segName = "${sanitizeFileName(baseName)}_Part${partIdx + 1}.$outExt"
                        _state.update { it.copy(currentFileIndex = partIdx + 1, totalFiles = keepSegments.size, currentFileName = segName) }
                        val (ok, msg) = executeSingleSegmentCut(
                            localIn = localIn,
                            isVideo = isVid,
                            startSec = seg.first,
                            endSec = seg.second,
                            outDisplayName = segName,
                            outExt = outExt,
                            outMime = outMime,
                            outFmtLabel = outFmtLabel,
                            req = req,
                            meta = srcMeta,
                            coverFile = tempCoverFile,
                            ffmpegReady = ffmpegReady
                        ) { f, spd, eta ->
                            updateItemProgress(partIdx, keepSegments.size, segName, f, spd, eta)
                        }
                        if (ok) okCount++ else lastErr = msg
                    }
                    val summary = when {
                        cancelRequested -> "הפיצול בוטל ($okCount נשמרו)"
                        okCount == keepSegments.size -> "נשמרו בהצלחה $okCount קטעים נפרדים!"
                        okCount > 0 -> "נשמרו $okCount/${keepSegments.size} קטעים"
                        else -> "הפיצול נכשל"
                    }
                    _state.update {
                        it.copy(
                            isRunning = false,
                            progressFraction = if (okCount > 0) 1f else 0f,
                            statusMessage = summary,
                            lastError = if (okCount == 0 && !cancelRequested) lastErr else null,
                            bannerMessage = summary
                        )
                    }
                    return@launch
                }

                // CASE 2: Single kept segment (TRIM_KEEP or reduced CUT_MIDDLE / SPLIT_CLIPS)
                if (keepSegments.size == 1) {
                    val seg = keepSegments.first()
                    val outName = "${sanitizeFileName(baseName)}_${modeTag}.$outExt"
                    val (ok, msg) = executeSingleSegmentCut(
                        localIn = localIn,
                        isVideo = isVid,
                        startSec = seg.first,
                        endSec = seg.second,
                        outDisplayName = outName,
                        outExt = outExt,
                        outMime = outMime,
                        outFmtLabel = outFmtLabel,
                        req = req,
                        meta = srcMeta,
                        coverFile = tempCoverFile,
                        ffmpegReady = ffmpegReady
                    ) { f, spd, eta ->
                        updateItemProgress(0, 1, outName, f, spd, eta)
                    }
                    _state.update {
                        it.copy(
                            isRunning = false,
                            progressFraction = if (ok) 1f else 0f,
                            statusMessage = if (ok) "החיתוך הושלם!" else "החיתוך נכשל",
                            lastError = if (!ok && !cancelRequested) msg else null,
                            bannerMessage = if (ok) msg else "החיתוך נכשל"
                        )
                    }
                    return@launch
                }

                // CASE 3: Multi-Segment Seamless Stitch (with optional Crossfade, Reorder, Duplicate & Full FX!)
                if (!ffmpegReady) {
                    _state.update {
                        it.copy(
                            isRunning = false,
                            lastError = "מחיקת אמצע / מיזוג מספר קטעים דורשים מנוע FFmpeg (${ConverterFfmpegRuntime.diagnostic})."
                        )
                    }
                    return@launch
                }

                val outName = "${sanitizeFileName(baseName)}_${modeTag}.$outExt"
                val tempOut = File(workDir, "cut_stitch_${System.currentTimeMillis()}.$outExt")
                var verifiedOut: File? = null
                try {
                    val minSegSec = keepSegments.minOfOrNull { (it.second - it.first).coerceAtLeast(0.1f) } ?: 1f
                    val safeXfade = if (req.crossfadeClipsSec > 0.08f && minSegSec > 0.6f) {
                        req.crossfadeClipsSec.coerceIn(0.15f, (minSegSec * 0.38f).coerceAtMost(2.0f))
                    } else 0f
                    val rawTotalSec = keepSegments.sumOf { (it.second - it.first).toDouble() }.toFloat()
                    val stitchedDurSec = (rawTotalSec - safeXfade * (keepSegments.size - 1)).coerceAtLeast(0.4f)
                    val effDurSec = (stitchedDurSec / req.speedFactor.coerceIn(0.25f, 4.0f)).coerceAtLeast(0.3f)
                    val totalKeepMs = (effDurSec * 1000f).toLong().coerceAtLeast(500L)
                    val args = mutableListOf("-y", "-i", localIn.absolutePath)

                    if (isVid) {
                        val hasAudio = !req.muteVideoAudio && MediaTimelineExtractor.fileHasAudioTrack(localIn)
                        val useBlurBg = req.videoBlurBgFit && req.videoAspectCrop != ConverterAspectRatio.ORIGINAL && req.videoAspectCrop.w > 0
                        val useXfade = safeXfade > 0.1f && !req.videoFormat.isGif && keepSegments.size <= 10

                        val postVParts = mutableListOf<String>()
                        if (!useBlurBg) {
                            postVParts.addAll(buildVideoBaseTransforms(req, includeAspectCrop = true))
                        } else {
                            when (req.videoRotateDeg % 360) {
                                90 -> postVParts.add("transpose=1")
                                180 -> postVParts.add("hflip,vflip")
                                270 -> postVParts.add("transpose=2")
                            }
                            if (req.videoFlipH) postVParts.add("hflip")
                            if (req.videoFlipV) postVParts.add("vflip")
                            req.videoColorFx.vfExpr?.let { postVParts.add(it) }
                        }
                        if (abs(req.speedFactor - 1f) > 0.03f) {
                            postVParts.add("setpts=${String.format(java.util.Locale.US, "%.4f", 1.0 / req.speedFactor.coerceIn(0.25f, 4.0f))}*PTS")
                        }
                        if (req.reverseClip) postVParts.add("reverse")
                        postVParts.addAll(buildVideoFadeFilters(req.fadeInSec, req.fadeOutSec, effDurSec, req.videoFadeSync))
                        if (req.videoFormat.isGif) postVParts.add("fps=12,scale=480:-1:flags=lanczos")

                        val aFx = if (hasAudio) {
                            buildAudioFadeChain(
                                fadeInSec = req.fadeInSec,
                                fadeOutSec = req.fadeOutSec,
                                totalDurSec = stitchedDurSec,
                                volumeMult = req.volumeMultiplier,
                                speedFactor = req.speedFactor,
                                reverse = req.reverseClip,
                                pitchSemitones = req.pitchSemitones,
                                normalizeLoudness = req.normalizeLoudness
                            )
                        } else ""

                        var finalVPad: String
                        var finalAPad = "[catA]"
                        val fc = buildString {
                            keepSegments.forEachIndexed { i, (st, en) ->
                                val stS = String.format(java.util.Locale.US, "%.3f", st)
                                val enS = String.format(java.util.Locale.US, "%.3f", en)
                                append("[0:v]trim=start=$stS:end=$enS,setpts=PTS-STARTPTS")
                                if (useXfade) append(",format=yuv420p")
                                append("[v$i];")
                                if (hasAudio) {
                                    append("[0:a]atrim=start=$stS:end=$enS,asetpts=PTS-STARTPTS[a$i];")
                                }
                            }
                            if (useXfade) {
                                val dStr = String.format(java.util.Locale.US, "%.3f", safeXfade)
                                var curV = "[v0]"
                                var accDur = (keepSegments[0].second - keepSegments[0].first)
                                for (i in 1 until keepSegments.size) {
                                    val off = (accDur - safeXfade).coerceAtLeast(0.05f)
                                    val offStr = String.format(java.util.Locale.US, "%.3f", off)
                                    val nextV = if (i == keepSegments.lastIndex) "[catV]" else "[xv$i]"
                                    append("${curV}[v$i]xfade=transition=fade:duration=$dStr:offset=$offStr$nextV;")
                                    curV = nextV
                                    accDur = off + (keepSegments[i].second - keepSegments[i].first)
                                }
                                if (hasAudio) {
                                    var curA = "[a0]"
                                    for (i in 1 until keepSegments.size) {
                                        val nextA = if (i == keepSegments.lastIndex) "[catA]" else "[xa$i]"
                                        append("${curA}[a$i]acrossfade=d=$dStr:c1=tri:c2=tri$nextA;")
                                        curA = nextA
                                    }
                                }
                            } else {
                                if (hasAudio) {
                                    keepSegments.indices.forEach { i -> append("[v$i][a$i]") }
                                    append("concat=n=${keepSegments.size}:v=1:a=1[catV][catA];")
                                } else {
                                    keepSegments.indices.forEach { i -> append("[v$i]") }
                                    append("concat=n=${keepSegments.size}:v=1:a=0[catV];")
                                }
                            }

                            var workV = "[catV]"
                            if (postVParts.isNotEmpty()) {
                                append("${workV}${postVParts.joinToString(",")}[vfx];")
                                workV = "[vfx]"
                            }
                            if (useBlurBg) {
                                val tw = req.videoAspectCrop.w
                                val th = req.videoAspectCrop.h
                                append("${workV}split[bg][fg];[bg]scale=$tw:$th:force_original_aspect_ratio=increase,crop=$tw:$th,boxblur=20:5[bgb];[fg]scale=$tw:$th:force_original_aspect_ratio=decrease[fgs];[bgb][fgs]overlay=(W-w)/2:(H-h)/2[outv]")
                                finalVPad = "[outv]"
                            } else {
                                finalVPad = workV
                            }

                            if (hasAudio && aFx.isNotEmpty()) {
                                if (!endsWith(";")) append(";")
                                append("[catA]$aFx[outa]")
                                finalAPad = "[outa]"
                            }
                        }.trimEnd(';')

                        args.addAll(listOf("-filter_complex", fc, "-map", finalVPad))
                        if (hasAudio && !req.videoFormat.isGif) args.addAll(listOf("-map", finalAPad))
                        args.addAll(listOf("-map_metadata", "0"))
                        if (!req.videoFormat.isGif) {
                            val vEnc = ConverterFfmpegRuntime.pickBestEncoder(req.videoFormat.preferredVideoEncoders, "mpeg4")
                            appendVideoEncoderArgs(args, vEnc, ConverterVideoQuality.HIGH, 0, req.videoFormat)
                            args.addAll(listOf("-pix_fmt", "yuv420p"))
                            if (hasAudio) {
                                val aEnc = ConverterFfmpegRuntime.pickBestEncoder(req.videoFormat.preferredAudioEncoders, "aac")
                                args.addAll(listOf("-c:a", aEnc, "-b:a", "192k"))
                            } else {
                                args.add("-an")
                            }
                            if (req.videoFormat == ConverterVideoFormat.MP4 || req.videoFormat == ConverterVideoFormat.MOV) {
                                args.addAll(listOf("-movflags", "+faststart"))
                            }
                        }
                        args.add(tempOut.absolutePath)
                    } else {
                        val useCov = tempCoverFile != null && tempCoverFile.exists()
                        if (useCov && tempCoverFile != null) args.addAll(listOf("-i", tempCoverFile.absolutePath))
                        val fadeChain = buildAudioFadeChain(
                            fadeInSec = req.fadeInSec,
                            fadeOutSec = req.fadeOutSec,
                            totalDurSec = stitchedDurSec,
                            volumeMult = req.volumeMultiplier,
                            speedFactor = req.speedFactor,
                            reverse = req.reverseClip,
                            pitchSemitones = req.pitchSemitones,
                            normalizeLoudness = req.normalizeLoudness
                        )
                        val fc = buildString {
                            keepSegments.forEachIndexed { i, (st, en) ->
                                val stS = String.format(java.util.Locale.US, "%.3f", st)
                                val enS = String.format(java.util.Locale.US, "%.3f", en)
                                append("[0:a]atrim=start=$stS:end=$enS,asetpts=PTS-STARTPTS[a$i];")
                            }
                            if (safeXfade > 0.1f) {
                                val dStr = String.format(java.util.Locale.US, "%.3f", safeXfade)
                                var curA = "[a0]"
                                for (i in 1 until keepSegments.size) {
                                    val nextA = if (i == keepSegments.lastIndex) "[catA]" else "[xa$i]"
                                    append("${curA}[a$i]acrossfade=d=$dStr:c1=tri:c2=tri$nextA;")
                                    curA = nextA
                                }
                            } else {
                                keepSegments.indices.forEach { i -> append("[a$i]") }
                                append("concat=n=${keepSegments.size}:v=0:a=1[catA];")
                            }
                            if (fadeChain.isNotEmpty()) append("[catA]$fadeChain[outa]")
                        }.trimEnd(';')
                        val outAudioPad = if (fadeChain.isNotEmpty()) "[outa]" else "[catA]"
                        args.addAll(listOf("-filter_complex", fc, "-map", outAudioPad))
                        if (useCov) {
                            args.addAll(listOf("-map", "1:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic"))
                        }
                        if (req.preserveMetadataAndCover) args.addAll(listOf("-map_metadata", "0"))
                        val aEnc = ConverterFfmpegRuntime.pickBestEncoder(req.audioFormat.preferredEncoders, "aac")
                        args.addAll(listOf("-c:a", aEnc))
                        if (!req.audioFormat.isLossless) args.addAll(listOf("-b:a", "${req.audioBitrateKbps.coerceIn(96, 320)}k"))
                        if (req.audioFormat == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                        if (req.audioFormat == ConverterAudioFormat.M4R) args.addAll(listOf("-f", "ipod"))
                        args.add(tempOut.absolutePath)
                    }

                    val (ok, err) = ConverterFfmpegRuntime.executeWithProgress(
                        context = context,
                        args = args,
                        expectedDurationMs = totalKeepMs,
                        onProcessCreated = { activeProcess = it },
                        onSessionCreated = { activeFfmpegSessionId = it },
                        onProgress = { f, spd, eta -> updateItemProgress(0, 1, outName, f, spd, eta) }
                    )
                    if (ok && tempOut.exists() && tempOut.length() > 256L) {
                        val readyFile = if (!isVid && req.preserveMetadataAndCover) {
                            ConverterMetadataPreserver.ensureOutputMetadataAndCover(tempOut, outExt, srcMeta, workDir).also { verifiedOut = it }
                        } else tempOut
                        val saved = exportOutputToDevice(readyFile, outName, outMime, isVideo = isVid, isImage = req.videoFormat.isGif, formatLabel = "$modeTag $outFmtLabel")
                        val msg = if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירת הקובץ"
                        _state.update { it.copy(isRunning = false, progressFraction = if (saved != null) 1f else 0f, statusMessage = msg, bannerMessage = msg) }
                    } else {
                        _state.update { it.copy(isRunning = false, lastError = err) }
                    }
                } finally {
                    tempOut.delete()
                    verifiedOut?.delete()
                }
            } finally {
                localIn.delete()
                tempCoverFile?.delete()
                activeProcess = null
                activeFfmpegSessionId = null
            }
        }
    }

    private fun buildAudioFadeChain(
        fadeInSec: Float,
        fadeOutSec: Float,
        totalDurSec: Float,
        volumeMult: Float = 1.0f,
        speedFactor: Float = 1.0f,
        reverse: Boolean = false,
        pitchSemitones: Float = 0f,
        normalizeLoudness: Boolean = false
    ): String {
        val parts = mutableListOf<String>()
        val safeSpeed = speedFactor.coerceIn(0.25f, 4.0f).toDouble()
        val hasPitch = abs(pitchSemitones) > 0.15f

        if (hasPitch) {
            val pitchRatio = Math.pow(2.0, pitchSemitones.coerceIn(-12f, 12f).toDouble() / 12.0)
            val newRate = (44100.0 * pitchRatio).roundToInt().coerceIn(8000, 192000)
            parts.add("aresample=44100")
            parts.add("asetrate=$newRate")
            parts.add("aresample=44100")
            val tempoComp = safeSpeed / pitchRatio
            parts.addAll(buildAtempoFilterChain(tempoComp))
        } else if (abs(safeSpeed - 1.0) > 0.03) {
            parts.addAll(buildAtempoFilterChain(safeSpeed))
        }

        if (reverse) {
            parts.add("areverse")
        }
        if (normalizeLoudness) {
            parts.add("loudnorm=I=-14:TP=-1.5:LRA=11")
        }
        if (abs(volumeMult - 1.0f) > 0.03f) {
            parts.add("volume=${String.format(java.util.Locale.US, "%.2f", volumeMult.coerceIn(0.1f, 3.5f))}")
            if (volumeMult > 1.35f) parts.add("alimiter=limit=0.95")
        }

        val effDur = (totalDurSec / safeSpeed.toFloat()).coerceAtLeast(0.2f)
        if (fadeInSec > 0.08f && effDur > fadeInSec + 0.15f) {
            parts.add("afade=t=in:st=0:d=${String.format(java.util.Locale.US, "%.2f", fadeInSec)}")
        }
        if (fadeOutSec > 0.08f && effDur > fadeOutSec + 0.15f) {
            val st = (effDur - fadeOutSec).coerceAtLeast(0.05f)
            parts.add("afade=t=out:st=${String.format(java.util.Locale.US, "%.2f", st)}:d=${String.format(java.util.Locale.US, "%.2f", fadeOutSec)}")
        }
        return parts.joinToString(",")
    }

    private fun executeSingleSegmentCut(
        localIn: File,
        isVideo: Boolean,
        startSec: Float,
        endSec: Float,
        outDisplayName: String,
        outExt: String,
        outMime: String,
        outFmtLabel: String,
        req: ProCutterExportRequest,
        meta: SourceMediaMetadata,
        coverFile: File?,
        ffmpegReady: Boolean,
        onProgress: (Float, String, String) -> Unit
    ): Pair<Boolean, String> {
        val segDurSec = (endSec - startSec).coerceAtLeast(0.15f)
        val effDurSec = (segDurSec / req.speedFactor.coerceIn(0.25f, 4.0f)).coerceAtLeast(0.15f)
        val segDurMs = (effDurSec * 1000f).toLong().coerceAtLeast(200L)
        val tempOut = File(workDir, "seg_out_${System.currentTimeMillis()}.$outExt")
        var verifiedFile: File? = null

        return try {
            if (!ffmpegReady) {
                val res = if (isVideo) {
                    NativeAndroidMediaFallback.remuxVideoNative(
                        localIn, tempOut,
                        VideoConvertSettings(format = req.videoFormat, trimEnabled = true, trimStartSec = startSec, trimEndSec = endSec),
                        segDurMs
                    ) { f -> onProgress(f, "NATIVE", "") }
                } else {
                    val useWav = (req.audioFormat == ConverterAudioFormat.WAV)
                    NativeAndroidMediaFallback.convertAudioToWavOrM4a(
                        localIn, tempOut, useWav,
                        AudioConvertSettings(format = req.audioFormat, bitrateKbps = req.audioBitrateKbps, trimEnabled = true, trimStartSec = startSec, trimEndSec = endSec),
                        segDurMs
                    ) { f -> onProgress(f, "NATIVE", "") }
                }
                if (res.first && tempOut.exists() && tempOut.length() > 256L) {
                    val ready = if (!isVideo && req.preserveMetadataAndCover) {
                        ConverterMetadataPreserver.ensureOutputMetadataAndCover(tempOut, outExt, meta, workDir).also { verifiedFile = it }
                    } else tempOut
                    val saved = exportOutputToDevice(ready, outDisplayName, outMime, isVideo = isVideo, isImage = false, formatLabel = "CUT $outFmtLabel")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else {
                    Pair(false, res.second)
                }
            } else {
                val hasFx = hasAnyProCutterFx(req, isVideo)
                val srcExt = localIn.extension.lowercase()
                val sameContainer = (srcExt == outExt.lowercase()) || (srcExt == "mp4" && outExt.equals("mov", true))
                val tryFastCopy = req.losslessFastCut && !hasFx && !req.videoFormat.isGif && (isVideo || sameContainer)

                fun runCut(useCopy: Boolean): Pair<Boolean, String> {
                    val args = mutableListOf("-y")
                    if (startSec > 0.02f) args.addAll(listOf("-ss", String.format(java.util.Locale.US, "%.3f", startSec)))
                    args.addAll(listOf("-i", localIn.absolutePath))
                    val useCov = !isVideo && !useCopy && coverFile != null && coverFile.exists()
                    if (useCov && coverFile != null) args.addAll(listOf("-i", coverFile.absolutePath))
                    args.addAll(listOf("-t", String.format(java.util.Locale.US, "%.3f", segDurSec)))
                    if (req.preserveMetadataAndCover) args.addAll(listOf("-map_metadata", "0"))

                    if (useCopy) {
                        if (isVideo) {
                            args.addAll(listOf("-c", "copy", "-avoid_negative_ts", "make_zero"))
                            if (req.videoFormat == ConverterVideoFormat.MP4 || req.videoFormat == ConverterVideoFormat.MOV) {
                                args.addAll(listOf("-movflags", "+faststart"))
                            }
                        } else {
                            args.addAll(listOf("-c:a", "copy", "-avoid_negative_ts", "make_zero"))
                        }
                    } else if (isVideo) {
                        val useBlurBg = !req.videoFormat.isGif && req.videoBlurBgFit &&
                            req.videoAspectCrop != ConverterAspectRatio.ORIGINAL && req.videoAspectCrop.w > 0
                        val hasAudio = !req.muteVideoAudio && !req.videoFormat.isGif && MediaTimelineExtractor.fileHasAudioTrack(localIn)

                        if (req.videoFormat.isGif) {
                            val gifVf = buildVideoBaseTransforms(req, includeAspectCrop = true)
                            if (abs(req.speedFactor - 1f) > 0.03f) {
                                gifVf.add("setpts=${String.format(java.util.Locale.US, "%.4f", 1.0 / req.speedFactor.coerceIn(0.25f, 4.0f))}*PTS")
                            }
                            if (req.reverseClip) gifVf.add("reverse")
                            gifVf.add("fps=12,scale=480:-1:flags=lanczos")
                            args.addAll(listOf("-vf", gifVf.joinToString(",")))
                        } else if (useBlurBg) {
                            val preParts = mutableListOf<String>()
                            when (req.videoRotateDeg % 360) {
                                90 -> preParts.add("transpose=1")
                                180 -> preParts.add("hflip,vflip")
                                270 -> preParts.add("transpose=2")
                            }
                            if (req.videoFlipH) preParts.add("hflip")
                            if (req.videoFlipV) preParts.add("vflip")
                            req.videoColorFx.vfExpr?.let { preParts.add(it) }
                            if (abs(req.speedFactor - 1f) > 0.03f) {
                                preParts.add("setpts=${String.format(java.util.Locale.US, "%.4f", 1.0 / req.speedFactor.coerceIn(0.25f, 4.0f))}*PTS")
                            }
                            if (req.reverseClip) preParts.add("reverse")
                            val postFade = buildVideoFadeFilters(req.fadeInSec, req.fadeOutSec, effDurSec, req.videoFadeSync)
                            val tw = req.videoAspectCrop.w
                            val th = req.videoAspectCrop.h
                            val preStr = if (preParts.isNotEmpty()) "${preParts.joinToString(",")}," else ""
                            val fadeStr = if (postFade.isNotEmpty()) ",${postFade.joinToString(",")}" else ""
                            val fc = "[0:v]${preStr}split[bg][fg];[bg]scale=$tw:$th:force_original_aspect_ratio=increase,crop=$tw:$th,boxblur=20:5[bgb];[fg]scale=$tw:$th:force_original_aspect_ratio=decrease[fgs];[bgb][fgs]overlay=(W-w)/2:(H-h)/2${fadeStr}[outv]"
                            args.addAll(listOf("-filter_complex", fc, "-map", "[outv]"))
                            if (hasAudio) {
                                args.addAll(listOf("-map", "0:a:0"))
                                val fadeChain = buildAudioFadeChain(req.fadeInSec, req.fadeOutSec, segDurSec, req.volumeMultiplier, req.speedFactor, req.reverseClip, req.pitchSemitones, req.normalizeLoudness)
                                if (fadeChain.isNotEmpty()) args.addAll(listOf("-af", fadeChain))
                                val aEnc = ConverterFfmpegRuntime.pickBestEncoder(req.videoFormat.preferredAudioEncoders, "aac")
                                args.addAll(listOf("-c:a", aEnc, "-b:a", "192k"))
                            } else {
                                args.add("-an")
                            }
                            val vEnc = ConverterFfmpegRuntime.pickBestEncoder(req.videoFormat.preferredVideoEncoders, "mpeg4")
                            appendVideoEncoderArgs(args, vEnc, ConverterVideoQuality.HIGH, 0, req.videoFormat)
                            args.addAll(listOf("-pix_fmt", "yuv420p"))
                            if (req.videoFormat == ConverterVideoFormat.MP4 || req.videoFormat == ConverterVideoFormat.MOV) {
                                args.addAll(listOf("-movflags", "+faststart"))
                            }
                        } else {
                            val vfParts = buildVideoBaseTransforms(req, includeAspectCrop = true)
                            if (abs(req.speedFactor - 1f) > 0.03f) {
                                val ptsMult = 1.0 / req.speedFactor.coerceIn(0.25f, 4.0f)
                                vfParts.add("setpts=${String.format(java.util.Locale.US, "%.4f", ptsMult)}*PTS")
                            }
                            if (req.reverseClip) vfParts.add("reverse")
                            vfParts.addAll(buildVideoFadeFilters(req.fadeInSec, req.fadeOutSec, effDurSec, req.videoFadeSync))
                            args.addAll(listOf("-vf", vfParts.joinToString(",")))
                            val vEnc = ConverterFfmpegRuntime.pickBestEncoder(req.videoFormat.preferredVideoEncoders, "mpeg4")
                            appendVideoEncoderArgs(args, vEnc, ConverterVideoQuality.HIGH, 0, req.videoFormat)
                            args.addAll(listOf("-pix_fmt", "yuv420p"))
                            if (hasAudio) {
                                val fadeChain = buildAudioFadeChain(req.fadeInSec, req.fadeOutSec, segDurSec, req.volumeMultiplier, req.speedFactor, req.reverseClip, req.pitchSemitones, req.normalizeLoudness)
                                if (fadeChain.isNotEmpty()) args.addAll(listOf("-af", fadeChain))
                                val aEnc = ConverterFfmpegRuntime.pickBestEncoder(req.videoFormat.preferredAudioEncoders, "aac")
                                args.addAll(listOf("-c:a", aEnc, "-b:a", "192k"))
                            } else {
                                args.add("-an")
                            }
                            if (req.videoFormat == ConverterVideoFormat.MP4 || req.videoFormat == ConverterVideoFormat.MOV) {
                                args.addAll(listOf("-movflags", "+faststart"))
                            }
                        }
                    } else {
                        if (useCov) {
                            args.addAll(listOf("-map", "0:a:0", "-map", "1:v:0", "-c:v", "copy", "-disposition:v:0", "attached_pic"))
                        } else {
                            args.addAll(listOf("-vn", "-map", "0:a:0"))
                        }
                        val fadeChain = buildAudioFadeChain(req.fadeInSec, req.fadeOutSec, segDurSec, req.volumeMultiplier, req.speedFactor, req.reverseClip, req.pitchSemitones, req.normalizeLoudness)
                        if (fadeChain.isNotEmpty()) args.addAll(listOf("-af", fadeChain))
                        val aEnc = ConverterFfmpegRuntime.pickBestEncoder(req.audioFormat.preferredEncoders, "aac")
                        args.addAll(listOf("-c:a", aEnc))
                        if (!req.audioFormat.isLossless) args.addAll(listOf("-b:a", "${req.audioBitrateKbps.coerceIn(96, 320)}k"))
                        if (req.audioFormat == ConverterAudioFormat.MP3) args.addAll(listOf("-id3v2_version", "3", "-write_id3v1", "1"))
                        if (req.audioFormat == ConverterAudioFormat.M4R) args.addAll(listOf("-f", "ipod"))
                    }
                    args.add(tempOut.absolutePath)
                    return ConverterFfmpegRuntime.executeWithProgress(
                        context = context,
                        args = args,
                        expectedDurationMs = segDurMs,
                        onProcessCreated = { activeProcess = it },
                        onSessionCreated = { activeFfmpegSessionId = it },
                        onProgress = onProgress
                    )
                }

                var (ok, err) = runCut(tryFastCopy)
                if (!ok && tryFastCopy && !cancelRequested) {
                    val retry = runCut(false)
                    ok = retry.first; err = retry.second
                }

                if (ok && tempOut.exists() && tempOut.length() > 256L) {
                    val ready = if (!isVideo && req.preserveMetadataAndCover) {
                        ConverterMetadataPreserver.ensureOutputMetadataAndCover(tempOut, outExt, meta, workDir).also { verifiedFile = it }
                    } else tempOut
                    val saved = exportOutputToDevice(ready, outDisplayName, outMime, isVideo = isVideo, isImage = req.videoFormat.isGif, formatLabel = "CUT $outFmtLabel")
                    Pair(saved != null, if (saved != null) "נשמר: ${saved.savedLocation}" else "שגיאה בשמירה")
                } else {
                    Pair(false, err)
                }
            }
        } finally {
            tempOut.delete()
            verifiedFile?.delete()
        }
    }

    // ---------------------------------------------------------------------
    // עזר: מנוע אצווה, רינדור רקע Android Canvas ל-Audio->Video, וייצוא ל-MediaStore / SAF
    // ---------------------------------------------------------------------
    private fun launchBatchJob(
        inputs: List<ConverterInputFile>,
        worker: suspend (index: Int, item: ConverterInputFile) -> Pair<Boolean, String>
    ) {
        cancelRequested = false
        activeJob?.cancel()
        activeJob = scope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(
                    isRunning = true,
                    currentFileIndex = 1,
                    totalFiles = inputs.size,
                    currentFileName = inputs.first().displayName,
                    progressFraction = 0.02f,
                    speedLabel = "",
                    etaLabel = "",
                    statusMessage = "מתחיל המרה...",
                    lastError = null
                )
            }
            var okCount = 0
            var lastErr: String? = null
            for (i in inputs.indices) {
                if (!isActive || cancelRequested) break
                val item = inputs[i]
                _state.update { it.copy(currentFileIndex = i + 1, currentFileName = item.displayName, progressFraction = i.toFloat() / inputs.size.toFloat()) }
                val (ok, msg) = worker(i, item)
                if (ok) okCount++ else lastErr = msg
            }
            activeProcess = null
            val summary = when {
                cancelRequested -> "ההמרה בוטלה ($okCount הושלמו)"
                okCount == inputs.size -> "הושלמו בהצלחה $okCount מתוך ${inputs.size} קבצים!"
                okCount > 0 -> "הושלמו $okCount/${inputs.size} קבצים (שגיאה: ${lastErr.orEmpty().take(70)})"
                else -> "ההמרה נכשלה"
            }
            _state.update {
                it.copy(
                    isRunning = false,
                    progressFraction = if (okCount > 0) 1f else 0f,
                    statusMessage = summary,
                    lastError = if (okCount == 0 && !cancelRequested) lastErr else null,
                    bannerMessage = summary
                )
            }
        }
    }

    private fun updateItemProgress(idx: Int, total: Int, name: String, itemFrac: Float, spd: String, eta: String) {
        val overall = ((idx.toFloat() + itemFrac.coerceIn(0f, 1f)) / total.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        _state.update {
            it.copy(
                currentFileIndex = idx + 1,
                totalFiles = total,
                currentFileName = name,
                progressFraction = overall,
                speedLabel = spd,
                etaLabel = eta,
                statusMessage = "${(overall * 100).toInt()}% • $name"
            )
        }
    }

    private fun appendVideoEncoderArgs(
        args: MutableList<String>,
        vEnc: String,
        quality: ConverterVideoQuality,
        targetBitrateK: Int,
        format: ConverterVideoFormat
    ) {
        args.addAll(listOf("-c:v", vEnc))
        when {
            vEnc == "libx264" -> {
                args.addAll(listOf("-preset", "veryfast"))
                if (targetBitrateK > 0) args.addAll(listOf("-b:v", "${targetBitrateK}k", "-maxrate", "${(targetBitrateK * 1.25).toInt()}k", "-bufsize", "${targetBitrateK * 2}k"))
                else args.addAll(listOf("-crf", quality.crf.toString()))
            }
            vEnc.startsWith("libvpx") -> {
                val br = if (targetBitrateK > 0) targetBitrateK else quality.targetBitrateK
                args.addAll(listOf("-b:v", "${br}k", "-crf", quality.crf.toString(), "-deadline", "realtime", "-cpu-used", "6"))
            }
            vEnc == "mpeg4" || vEnc == "flv" || vEnc.startsWith("wmv") || vEnc == "mpeg2video" -> {
                if (targetBitrateK > 0) args.addAll(listOf("-b:v", "${targetBitrateK}k"))
                else args.addAll(listOf("-q:v", quality.mpeg4Q.toString()))
                if (format == ConverterVideoFormat.MP4 && vEnc == "mpeg4") args.addAll(listOf("-vtag", "mp4v"))
            }
            else -> {
                val br = if (targetBitrateK > 0) targetBitrateK else quality.targetBitrateK
                args.addAll(listOf("-b:v", "${br}k"))
            }
        }
    }

    private fun buildTrimArgs(enabled: Boolean, startSec: Float, endSec: Float): List<String> {
        if (!enabled) return emptyList()
        val list = mutableListOf<String>()
        if (startSec > 0.05f) list.addAll(listOf("-ss", String.format(java.util.Locale.US, "%.2f", startSec)))
        if (endSec > startSec + 0.3f) list.addAll(listOf("-t", String.format(java.util.Locale.US, "%.2f", endSec - startSec)))
        return list
    }

    private fun computeExpectedDurationMs(
        srcDurMs: Long,
        trimEnabled: Boolean,
        trimStart: Float,
        trimEnd: Float,
        speed: Float,
        clamp40s: Boolean
    ): Long {
        var dur = srcDurMs.coerceAtLeast(1000L)
        if (trimEnabled) {
            dur = if (trimEnd > trimStart + 0.3f) ((trimEnd - trimStart) * 1000f).toLong()
            else (srcDurMs - (trimStart * 1000f).toLong()).coerceAtLeast(1000L)
        }
        if (clamp40s) dur = min(dur, 40_000L)
        return (dur / speed.coerceIn(0.5f, 2.0f)).toLong().coerceAtLeast(1000L)
    }

    /**
     * מצייר רקע HD מעוצב (תמונה מותאמת / עטיפת אלבום / גרדיאנט + כותרת RTL בעברית/אנגלית)
     * ישירות ל-PNG כדי שהמרת אודיו->וידאו תיראה כמו קליפ יוטיוב/טיקטוק מקצועי ללא תלות בפונטים ב-FFmpeg!
     */
    private fun renderAudioToVideoBackdropPng(
        destFile: File,
        width: Int,
        height: Int,
        audioUri: Uri,
        customImgUri: Uri?,
        theme: AudioToVideoBgTheme,
        title: String,
        artist: String,
        showTextCard: Boolean,
        leaveSpaceForVisualizer: Boolean
    ) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 1. Background gradient
        paint.shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), theme.topColor, theme.bottomColor, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null

        // 2. Load custom photo OR embedded album art from the audio file
        val userPhoto: Bitmap? = customImgUri?.let { uri ->
            runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
        }
        val embeddedArt: Bitmap? = if (userPhoto == null) {
            runCatching {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context, audioUri)
                    mmr.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                } finally { runCatching { mmr.release() } }
            }.getOrNull()
        } else null

        val activeImg = userPhoto ?: embeddedArt
        if (activeImg != null) {
            if (userPhoto != null && !showTextCard && !leaveSpaceForVisualizer) {
                // Full bleed center-crop photo
                drawCenterCropBitmap(canvas, activeImg, RectF(0f, 0f, width.toFloat(), height.toFloat()))
            } else {
                // Dimmed ambient backdrop + crisp centered album square!
                paint.alpha = 72
                drawCenterCropBitmap(canvas, activeImg, RectF(0f, 0f, width.toFloat(), height.toFloat()), paint)
                paint.alpha = 255
                paint.color = 0x9905080F.toInt()
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)

                val artSize = (min(width, height) * (if (leaveSpaceForVisualizer) 0.42f else 0.54f))
                val artLeft = (width - artSize) * 0.5f
                val artTop = if (leaveSpaceForVisualizer) (height * 0.10f) else (height * 0.16f)
                val rect = RectF(artLeft, artTop, artLeft + artSize, artTop + artSize)
                // Glow border
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 6f
                paint.color = theme.accentColor
                canvas.drawRoundRect(rect, 28f, 28f, paint)
                paint.style = Paint.Style.FILL
                drawCenterCropBitmap(canvas, activeImg, rect)
            }
            activeImg.recycle()
        } else {
            // Subtle decorative vinyl disc emblem when no artwork is available
            val cx = width * 0.5f
            val cy = height * (if (leaveSpaceForVisualizer) 0.31f else 0.40f)
            val rad = min(width, height) * 0.21f
            paint.color = 0xFF0D131F.toInt()
            canvas.drawCircle(cx, cy, rad, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f
            paint.color = theme.accentColor
            canvas.drawCircle(cx, cy, rad, paint)
            paint.strokeWidth = 2f
            paint.alpha = 90
            canvas.drawCircle(cx, cy, rad * 0.72f, paint)
            canvas.drawCircle(cx, cy, rad * 0.48f, paint)
            paint.style = Paint.Style.FILL
            paint.alpha = 255
            paint.color = theme.accentColor
            canvas.drawCircle(cx, cy, rad * 0.18f, paint)
        }

        // 3. Crisp RTL-safe Title & Artist Overlay
        if (showTextCard) {
            val baseY = if (leaveSpaceForVisualizer) height * 0.62f else height * 0.78f
            paint.color = 0xFFFFFFFF.toInt()
            paint.textAlign = Paint.Align.CENTER
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.textSize = (min(width, height) * 0.056f).coerceIn(28f, 64f)
            canvas.drawText(title.take(36), width * 0.5f, baseY, paint)

            if (artist.isNotBlank()) {
                paint.color = theme.accentColor
                paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                paint.textSize = (min(width, height) * 0.036f).coerceIn(20f, 44f)
                canvas.drawText(artist.take(40), width * 0.5f, baseY + paint.textSize * 1.45f, paint)
            }
        }

        FileOutputStream(destFile).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 95, out) }
        bmp.recycle()
    }

    private fun drawCenterCropBitmap(canvas: Canvas, src: Bitmap, dst: RectF, p: Paint? = null) {
        val srcRatio = src.width.toFloat() / src.height.coerceAtLeast(1).toFloat()
        val dstRatio = dst.width() / dst.height().coerceAtLeast(1f)
        val cropRect = if (srcRatio > dstRatio) {
            val newW = (src.height * dstRatio).toInt()
            val xOff = (src.width - newW) / 2
            android.graphics.Rect(xOff, 0, xOff + newW, src.height)
        } else {
            val newH = (src.width / dstRatio).toInt()
            val yOff = (src.height - newH) / 2
            android.graphics.Rect(0, yOff, src.width, yOff + newH)
        }
        canvas.drawBitmap(src, cropRect, dst, p)
    }

    private fun inspectUri(uri: Uri): ConverterInputFile? {
        return runCatching {
            var name = "MediaFile"
            var size = 0L
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    name = c.getString(0)?.takeIf { it.isNotBlank() } ?: name
                    size = c.getLong(1).coerceAtLeast(0L)
                }
            }
            val mime = context.contentResolver.getType(uri).orEmpty()
            var durMs = 0L; var w = 0; var h = 0; var hasVideo = mime.startsWith("video/"); var br = 0
            var dTitle = ""; var dArtist = ""; var dAlbum = ""; var hasCov = false
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, uri)
                durMs = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                br = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0) / 1000
                dTitle = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
                dArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim().orEmpty()
                dAlbum = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
                hasCov = runCatching { mmr.embeddedPicture?.let { it.size > 128 } ?: false }.getOrDefault(false)
                if (w > 0 && h > 0) hasVideo = true
            } catch (_: Exception) {
                val extL = name.substringAfterLast(".", "").lowercase()
                if (extL in setOf("mp4", "mkv", "mov", "avi", "webm", "flv", "3gp", "ts", "wmv", "m4v")) hasVideo = true
            } finally {
                runCatching { mmr.release() }
            }
            ConverterInputFile(
                id = "${uri}_${System.nanoTime()}",
                uri = uri,
                displayName = name,
                sizeBytes = size,
                durationMs = durMs,
                isVideo = hasVideo,
                width = w,
                height = h,
                mimeType = mime,
                bitrateKbps = br,
                detectedTitle = dTitle,
                detectedArtist = dArtist,
                detectedAlbum = dAlbum,
                hasEmbeddedCover = hasCov
            )
        }.getOrNull()
    }

    private fun copyUriToTemp(uri: Uri, tempName: String): File? {
        return runCatching {
            val f = File(workDir, tempName)
            context.contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(f).use { out -> inp.copyTo(out) }
            } ?: return@runCatching null
            if (f.length() > 0L) f else null
        }.getOrNull()
    }

    private fun exportOutputToDevice(
        sourceFile: File,
        displayName: String,
        mimeType: String,
        isVideo: Boolean,
        isImage: Boolean,
        formatLabel: String
    ): ConverterOutputRecord? {
        val customTree = _state.value.customOutputFolderUri
        var savedUriStr: String? = null
        var savedLoc = ""

        // 1. Custom SAF folder if user selected one!
        if (customTree != null) {
            val savedCustom = runCatching {
                val rootDoc = DocumentFile.fromTreeUri(context, customTree) ?: return@runCatching null
                val doc = rootDoc.createFile(mimeType, displayName) ?: return@runCatching null
                context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                    FileInputStream(sourceFile).use { inp -> inp.copyTo(out) }
                }
                doc.uri.toString()
            }.getOrNull()
            if (savedCustom != null) {
                savedUriStr = savedCustom
                savedLoc = "${_state.value.customOutputFolderName}/$displayName"
            }
        }

        // 2. Public MediaStore (Music / Movies / Pictures -> Sonify_Converted)
        if (savedUriStr == null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val (collection, relDir) = when {
                    isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_PICTURES}/Sonify_Converted"
                    isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/Sonify_Converted"
                    else -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/Sonify_Converted"
                }
                val uri = runCatching {
                    val cv = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                        put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                        put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                    val inserted = context.contentResolver.insert(collection, cv) ?: return@runCatching null
                    context.contentResolver.openOutputStream(inserted)?.use { out ->
                        FileInputStream(sourceFile).use { inp -> inp.copyTo(out) }
                    }
                    cv.clear(); cv.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(inserted, cv, null, null)
                    inserted
                }.getOrNull()
                if (uri != null) {
                    savedUriStr = uri.toString()
                    savedLoc = "$relDir/$displayName"
                }
            }
        }

        // 3. Fallback app-external folder (works on Android 8/9 or restricted MIME types like MKV/FLV/WMA!)
        var fallbackLocalPath: String? = null
        if (savedUriStr == null) {
            val baseDir = when {
                isImage -> Environment.DIRECTORY_PICTURES
                isVideo -> Environment.DIRECTORY_MOVIES
                else -> Environment.DIRECTORY_MUSIC
            }
            val destDir = File(context.getExternalFilesDir(baseDir), "Sonify_Converted").apply { mkdirs() }
            val dest = File(destDir, displayName)
            runCatching {
                sourceFile.copyTo(dest, overwrite = true)
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
                fallbackLocalPath = dest.absolutePath
                savedLoc = "Sonify_Converted/$displayName"
            }
        }

        if (savedUriStr == null && fallbackLocalPath == null) return null

        val record = ConverterOutputRecord(
            id = "conv_${System.currentTimeMillis()}",
            displayName = displayName,
            savedLocation = savedLoc,
            publicUriString = savedUriStr,
            localCachePath = fallbackLocalPath,
            sizeBytes = sourceFile.length(),
            formatLabel = formatLabel,
            isVideo = isVideo
        )
        _state.update { cur -> cur.copy(history = (listOf(record) + cur.history).take(40)) }
        persistHistory()
        return record
    }

    fun openOutputFile(record: ConverterOutputRecord) {
        val uri = resolveShareableUri(record) ?: return
        val mime = if (record.isVideo) "video/*" else if (record.formatLabel in setOf("PNG", "JPG", "GIF")) "image/*" else "audio/*"
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, record.displayName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            _state.update { s -> s.copy(bannerMessage = "לא נמצאה אפליקציה לפתיחת ${record.formatLabel}") }
        }
    }

    fun shareOutputFile(record: ConverterOutputRecord) {
        val uri = resolveShareableUri(record) ?: return
        val mime = if (record.isVideo) "video/*" else if (record.formatLabel in setOf("PNG", "JPG", "GIF")) "image/*" else "audio/*"
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, record.displayName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun removeHistoryRecord(record: ConverterOutputRecord) {
        _state.update { cur -> cur.copy(history = cur.history.filterNot { it.id == record.id }) }
        persistHistory()
    }

    private fun resolveShareableUri(record: ConverterOutputRecord): Uri? {
        record.publicUriString?.let { return runCatching { Uri.parse(it) }.getOrNull() }
        record.localCachePath?.let { p ->
            val f = File(p)
            if (f.exists()) {
                return runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                }.getOrElse { Uri.fromFile(f) }
            }
        }
        return null
    }

    private fun loadHistory() {
        val raw = historyPrefs.getString("history_json", null) ?: return
        val list = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        ConverterOutputRecord(
                            id = o.optString("id"),
                            displayName = o.optString("name"),
                            savedLocation = o.optString("loc"),
                            publicUriString = o.optString("uri").takeIf { it.isNotBlank() },
                            localCachePath = o.optString("path").takeIf { it.isNotBlank() },
                            sizeBytes = o.optLong("sz", 0L),
                            formatLabel = o.optString("fmt", "MEDIA"),
                            isVideo = o.optBoolean("vid", false),
                            timestampMs = o.optLong("ts", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
        _state.update { it.copy(history = list) }
    }

    private fun persistHistory() {
        runCatching {
            val arr = JSONArray()
            _state.value.history.forEach { r ->
                arr.put(
                    JSONObject()
                        .put("id", r.id)
                        .put("name", r.displayName)
                        .put("loc", r.savedLocation)
                        .put("uri", r.publicUriString ?: "")
                        .put("path", r.localCachePath ?: "")
                        .put("sz", r.sizeBytes)
                        .put("fmt", r.formatLabel)
                        .put("vid", r.isVideo)
                        .put("ts", r.timestampMs)
                )
            }
            historyPrefs.edit().putString("history_json", arr.toString()).apply()
        }
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().take(54).ifBlank { "Sonify_File" }

    private fun sanitizeExt(name: String): String =
        name.substringAfterLast(".", "bin").replace(Regex("[^A-Za-z0-9]"), "").lowercase().take(6).ifBlank { "bin" }

    private fun readableTreeName(uri: Uri): String {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val parts = docId.split(":", limit = 2)
            if (parts.size == 2) parts[1].ifBlank { "אחסון פנימי" } else docId
        }.getOrElse { "תיקייה נבחרת" }
    }

    // ---------------------------------------------------------------------
    // גשר פנימי ל-SonifyMediaProToolsEngine (36+ כלים והמרות מתקדמות)
    // ---------------------------------------------------------------------
    internal val appContext: Context get() = context
    internal val tempWorkDir: File get() = workDir
    internal fun isCancelledNow(): Boolean = cancelRequested
    internal fun copyToolUri(uri: Uri, tempName: String): File? = copyUriToTemp(uri, tempName)
    internal fun cleanFileName(raw: String): String = sanitizeFileName(raw)
    internal fun cleanFileExt(name: String): String = sanitizeExt(name)
    internal fun registerActiveProcess(p: Process) { activeProcess = p }
    internal fun registerActiveFfmpegSession(id: Long) { activeFfmpegSessionId = id }
    internal fun showToolBanner(msg: String) { _state.update { it.copy(bannerMessage = msg) } }
    internal fun appendVideoEnc(args: MutableList<String>, vEnc: String, q: ConverterVideoQuality, targetK: Int, fmt: ConverterVideoFormat) =
        appendVideoEncoderArgs(args, vEnc, q, targetK, fmt)

    internal fun exportToolFile(
        sourceFile: File,
        displayName: String,
        mimeType: String,
        isVideo: Boolean,
        isImage: Boolean,
        formatLabel: String
    ): ConverterOutputRecord? = exportOutputToDevice(sourceFile, displayName, mimeType, isVideo, isImage, formatLabel)

    internal fun reportToolProgress(idx: Int, total: Int, name: String, frac: Float, spd: String = "", eta: String = "") {
        updateItemProgress(idx, total, name, frac, spd, eta)
    }

    internal fun launchProToolTask(
        initialName: String,
        totalSteps: Int = 1,
        block: suspend () -> Pair<Boolean, String>
    ) {
        cancelRequested = false
        activeJob?.cancel()
        activeJob = scope.launch(Dispatchers.IO) {
            _state.update {
                it.copy(
                    isRunning = true,
                    currentFileIndex = 1,
                    totalFiles = totalSteps.coerceAtLeast(1),
                    currentFileName = initialName,
                    progressFraction = 0.04f,
                    speedLabel = "",
                    etaLabel = "",
                    statusMessage = initialName,
                    lastError = null
                )
            }
            val (ok, msg) = try {
                block()
            } catch (e: Exception) {
                Pair(false, e.message ?: "שגיאה בהפעלת הכלי")
            } finally {
                activeProcess = null
                activeFfmpegSessionId = null
            }
            _state.update {
                it.copy(
                    isRunning = false,
                    progressFraction = if (ok) 1f else 0f,
                    statusMessage = if (ok) msg else "הפעולה נכשלה",
                    lastError = if (!ok && !cancelRequested) msg else null,
                    bannerMessage = msg
                )
            }
        }
    }

    fun release() {
        cancelRequested = true
        ConverterFfmpegRuntime.cancelSession(activeFfmpegSessionId)
        runCatching { activeProcess?.destroyForcibly() }
        timelineLoadJob?.cancel()
        activeJob?.cancel()
        scope.cancel()
    }
}
