package com.sonify.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

// =========================================================================
// 1. גשר פתיחה מהירה מתוך MainActivity, תפריט 3 הנקודות וכל מסך אחר
// =========================================================================

data class SingleExportTarget(
    val trackId: String,
    val title: String,
    val artist: String = "",
    val artworkUrl: String = "",
    val existingFile: DiscoveredOfflineFile? = null,
    val originalTrack: Track? = null
)

object SonifyEssentialsBridge {
    private val _showHub = MutableStateFlow(false)
    val showHub: StateFlow<Boolean> = _showHub.asStateFlow()

    private val _showDrivingMode = MutableStateFlow(false)
    val showDrivingMode: StateFlow<Boolean> = _showDrivingMode.asStateFlow()

    private val _singleTrackExport = MutableStateFlow<SingleExportTarget?>(null)
    val singleTrackExport: StateFlow<SingleExportTarget?> = _singleTrackExport.asStateFlow()

    fun openHub() { _showHub.value = true }
    fun closeHub() { _showHub.value = false }

    fun openDrivingMode() {
        _showHub.value = false
        _showDrivingMode.value = true
    }

    fun closeDrivingMode() { _showDrivingMode.value = false }

    fun openSingleTrackExport(track: Track) {
        _singleTrackExport.value = SingleExportTarget(
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            artworkUrl = track.artworkUrl,
            existingFile = null,
            originalTrack = track
        )
    }

    fun openSingleFileExport(item: DiscoveredOfflineFile) {
        _singleTrackExport.value = SingleExportTarget(
            trackId = item.matchedTrackId ?: item.file.nameWithoutExtension,
            title = item.displayTitle,
            artist = item.artist,
            artworkUrl = item.artworkUrl,
            existingFile = item,
            originalTrack = null
        )
    }

    fun closeSingleTrackExport() {
        _singleTrackExport.value = null
    }
}

// =========================================================================
// 2. הגדרות שמורות לפיצ'רים ההכרחיים, איכות ייצוא MP3, תמונת שיר ומיקום כפתור
// =========================================================================

enum class Mp3ExportMode {
    COPY, // מעתיק לתיקייה ומשאיר עותק פנימי באפליקציה
    MOVE  // מעביר לתיקייה ומוחק את המקור הפנימי רק אחרי אימות כתיבה מלא
}

enum class Mp3ConflictPolicy {
    RENAME,    // יוצר שם חדש: Artist - Song (1).mp3
    SKIP,      // מדלג אם הקובץ כבר קיים ביעד
    OVERWRITE  // דורס קובץ קיים באותו שם
}

enum class Mp3ExportQuality(
    val kbps: Int,
    val ffmpegBitrate: String,
    val sampleRate: Int,
    val shortLabel: String,
    val labelHe: String,
    val labelEn: String
) {
    SMART_AUTO(192, "192k", 44100, "אוטומטי", "תואם למקור (מומלץ)", "Match Source (Recommended)"),
    ECONOMY_128(128, "128k", 44100, "128k", "חסכוני (128k)", "Economy (128k)"),
    STANDARD_192(192, "192k", 44100, "192k", "מאוזן (192k)", "Balanced (192k)"),
    HIGH_256(256, "256k", 44100, "256k", "גבוה (256k)", "High (256k)"),
    STUDIO_320(320, "320k", 48000, "320k", "320k (למקורות גבוהים)", "320k (High-res sources)")
}

enum class QuickToolsButtonMode {
    EDGE_TAB,      // לשונית צד דקה וניתנת לגרירה על קצה המסך (לא מפריעה לגלילה!)
    SETTINGS_ONLY  // ללא כפתור צף בספרייה — גישה מתוך מסך ההגדרות ומתפריט 3 הנקודות בלבד
}

data class SonifyEssentialsPrefs(
    val exportFolderUri: String? = null,
    val autoExportOnDownload: Boolean = false,
    val exportMode: Mp3ExportMode = Mp3ExportMode.COPY,
    val conflictPolicy: Mp3ConflictPolicy = Mp3ConflictPolicy.RENAME,
    val exportQuality: Mp3ExportQuality = Mp3ExportQuality.SMART_AUTO,
    val embedId3Tags: Boolean = true,
    val embedCoverArt: Boolean = true,
    val exportSeparateCoverJpg: Boolean = false,
    val includeArtistInFileName: Boolean = false,
    val quickButtonMode: QuickToolsButtonMode = QuickToolsButtonMode.EDGE_TAB,
    val edgeTabTopFraction: Float = 0.28f, // מיקום אנכי שמור ללשונית הצד (0.16..0.72)
    val pauseOnHeadphoneDisconnect: Boolean = true,
    val safeHeadphoneVolumeGuard: Boolean = true,
    val safeHeadphoneVolumePercent: Int = 55,
    val shakeToSkipEnabled: Boolean = false,
    val shakeSensitivity: Float = 1.0f
)

object SonifyEssentialsPrefsStore {
    private const val PREFS_NAME = "sonify_essentials_v1_prefs"
    private val _prefs = MutableStateFlow(SonifyEssentialsPrefs())
    val prefs: StateFlow<SonifyEssentialsPrefs> = _prefs.asStateFlow()

    @Volatile
    private var loaded = false

    fun ensureLoaded(context: Context): SonifyEssentialsPrefs {
        if (loaded) return _prefs.value
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val parsed = SonifyEssentialsPrefs(
            exportFolderUri = sp.getString("export_folder_uri", null),
            autoExportOnDownload = sp.getBoolean("auto_export", false),
            exportMode = runCatching {
                Mp3ExportMode.valueOf(sp.getString("export_mode", Mp3ExportMode.COPY.name) ?: Mp3ExportMode.COPY.name)
            }.getOrDefault(Mp3ExportMode.COPY),
            conflictPolicy = runCatching {
                Mp3ConflictPolicy.valueOf(sp.getString("conflict_policy", Mp3ConflictPolicy.RENAME.name) ?: Mp3ConflictPolicy.RENAME.name)
            }.getOrDefault(Mp3ConflictPolicy.RENAME),
            exportQuality = runCatching {
                Mp3ExportQuality.valueOf(sp.getString("export_quality", Mp3ExportQuality.SMART_AUTO.name) ?: Mp3ExportQuality.SMART_AUTO.name)
            }.getOrDefault(Mp3ExportQuality.SMART_AUTO),
            embedId3Tags = sp.getBoolean("embed_id3", true),
            embedCoverArt = sp.getBoolean("embed_cover_art", true),
            exportSeparateCoverJpg = sp.getBoolean("export_sep_cover", false),
            includeArtistInFileName = sp.getBoolean("artist_in_fname", false),
            quickButtonMode = runCatching {
                QuickToolsButtonMode.valueOf(sp.getString("quick_btn_mode", QuickToolsButtonMode.EDGE_TAB.name) ?: QuickToolsButtonMode.EDGE_TAB.name)
            }.getOrDefault(QuickToolsButtonMode.EDGE_TAB),
            edgeTabTopFraction = sp.getFloat("edge_tab_y_frac", 0.28f).coerceIn(0.16f, 0.72f),
            pauseOnHeadphoneDisconnect = sp.getBoolean("pause_bt_dc", true),
            safeHeadphoneVolumeGuard = sp.getBoolean("safe_hp_vol", true),
            safeHeadphoneVolumePercent = sp.getInt("safe_hp_pct", 55).coerceIn(20, 90),
            shakeToSkipEnabled = sp.getBoolean("shake_skip", false),
            shakeSensitivity = sp.getFloat("shake_sens", 1.0f).coerceIn(0.6f, 1.6f)
        )
        _prefs.value = parsed
        loaded = true
        return parsed
    }

    fun update(context: Context, transform: (SonifyEssentialsPrefs) -> SonifyEssentialsPrefs) {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit()
            .putString("export_folder_uri", next.exportFolderUri)
            .putBoolean("auto_export", next.autoExportOnDownload)
            .putString("export_mode", next.exportMode.name)
            .putString("conflict_policy", next.conflictPolicy.name)
            .putString("export_quality", next.exportQuality.name)
            .putBoolean("embed_id3", next.embedId3Tags)
            .putBoolean("embed_cover_art", next.embedCoverArt)
            .putBoolean("export_sep_cover", next.exportSeparateCoverJpg)
            .putBoolean("artist_in_fname", next.includeArtistInFileName)
            .putString("quick_btn_mode", next.quickButtonMode.name)
            .putFloat("edge_tab_y_frac", next.edgeTabTopFraction.coerceIn(0.16f, 0.72f))
            .putBoolean("pause_bt_dc", next.pauseOnHeadphoneDisconnect)
            .putBoolean("safe_hp_vol", next.safeHeadphoneVolumeGuard)
            .putInt("safe_hp_pct", next.safeHeadphoneVolumePercent)
            .putBoolean("shake_skip", next.shakeToSkipEnabled)
            .putFloat("shake_sens", next.shakeSensitivity)
            .apply()
    }

    fun exportToJson(context: Context): String {
        val p = ensureLoaded(context)
        return JSONObject().apply {
            put("version", 2)
            put("exportedAtMillis", System.currentTimeMillis())
            put("autoExportOnDownload", p.autoExportOnDownload)
            put("exportMode", p.exportMode.name)
            put("conflictPolicy", p.conflictPolicy.name)
            put("exportQuality", p.exportQuality.name)
            put("embedId3Tags", p.embedId3Tags)
            put("embedCoverArt", p.embedCoverArt)
            put("exportSeparateCoverJpg", p.exportSeparateCoverJpg)
            put("includeArtistInFileName", p.includeArtistInFileName)
            put("quickButtonMode", p.quickButtonMode.name)
            put("edgeTabTopFraction", p.edgeTabTopFraction.toDouble())
            put("pauseOnHeadphoneDisconnect", p.pauseOnHeadphoneDisconnect)
            put("safeHeadphoneVolumeGuard", p.safeHeadphoneVolumeGuard)
            put("safeHeadphoneVolumePercent", p.safeHeadphoneVolumePercent)
            put("shakeToSkipEnabled", p.shakeToSkipEnabled)
            put("shakeSensitivity", p.shakeSensitivity.toDouble())
        }.toString(2)
    }

    fun importFromJson(context: Context, rawJson: String): Boolean {
        return runCatching {
            val obj = JSONObject(rawJson)
            update(context) { cur ->
                cur.copy(
                    autoExportOnDownload = obj.optBoolean("autoExportOnDownload", cur.autoExportOnDownload),
                    exportMode = runCatching {
                        Mp3ExportMode.valueOf(obj.optString("exportMode", cur.exportMode.name))
                    }.getOrDefault(cur.exportMode),
                    conflictPolicy = runCatching {
                        Mp3ConflictPolicy.valueOf(obj.optString("conflictPolicy", cur.conflictPolicy.name))
                    }.getOrDefault(cur.conflictPolicy),
                    exportQuality = runCatching {
                        Mp3ExportQuality.valueOf(obj.optString("exportQuality", cur.exportQuality.name))
                    }.getOrDefault(cur.exportQuality),
                    embedId3Tags = obj.optBoolean("embedId3Tags", cur.embedId3Tags),
                    embedCoverArt = obj.optBoolean("embedCoverArt", cur.embedCoverArt),
                    exportSeparateCoverJpg = obj.optBoolean("exportSeparateCoverJpg", cur.exportSeparateCoverJpg),
                    includeArtistInFileName = obj.optBoolean("includeArtistInFileName", cur.includeArtistInFileName),
                    quickButtonMode = runCatching {
                        QuickToolsButtonMode.valueOf(obj.optString("quickButtonMode", cur.quickButtonMode.name))
                    }.getOrDefault(cur.quickButtonMode),
                    edgeTabTopFraction = obj.optDouble("edgeTabTopFraction", cur.edgeTabTopFraction.toDouble()).toFloat().coerceIn(0.16f, 0.72f),
                    pauseOnHeadphoneDisconnect = obj.optBoolean("pauseOnHeadphoneDisconnect", cur.pauseOnHeadphoneDisconnect),
                    safeHeadphoneVolumeGuard = obj.optBoolean("safeHeadphoneVolumeGuard", cur.safeHeadphoneVolumeGuard),
                    safeHeadphoneVolumePercent = obj.optInt("safeHeadphoneVolumePercent", cur.safeHeadphoneVolumePercent).coerceIn(20, 90),
                    shakeToSkipEnabled = obj.optBoolean("shakeToSkipEnabled", cur.shakeToSkipEnabled),
                    shakeSensitivity = obj.optDouble("shakeSensitivity", cur.shakeSensitivity.toDouble()).toFloat().coerceIn(0.6f, 1.6f)
                )
            }
            true
        }.getOrDefault(false)
    }
}

// =========================================================================
// 2B. כספת פרטי שירים (Track Metadata Vault) — שומרת שם, אמן, אלבום ועטיפה לכל trackId
// =========================================================================

data class CachedTrackMeta(
    val id: String,
    val title: String,
    val artist: String = "",
    val album: String = "OmniBeat",
    val artworkUrl: String = ""
)

object SonifyTrackMetadataVault {
    private const val PREFS_NAME = "sonify_track_meta_vault_v1"

    fun rememberTrack(context: Context, track: Track) {
        if (track.id.isBlank() || track.title.isBlank()) return
        rememberMeta(
            context,
            CachedTrackMeta(
                id = track.id,
                title = track.title.trim(),
                artist = track.artist.trim(),
                album = "OmniBeat",
                artworkUrl = track.artworkUrl.trim()
            )
        )
    }

    fun rememberMeta(context: Context, meta: CachedTrackMeta) {
        if (meta.id.isBlank() || meta.title.isBlank()) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val obj = JSONObject().apply {
            put("title", meta.title)
            put("artist", meta.artist)
            put("album", meta.album.ifBlank { "OmniBeat" })
            put("artworkUrl", meta.artworkUrl)
        }
        sp.edit().putString(meta.id, obj.toString()).apply()
    }

    fun get(context: Context, trackId: String): CachedTrackMeta? {
        if (trackId.isBlank()) return null
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString(trackId, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val title = obj.optString("title", "").trim()
            if (title.isBlank()) return@runCatching null
            CachedTrackMeta(
                id = trackId,
                title = title,
                artist = obj.optString("artist", "").trim(),
                album = obj.optString("album", "OmniBeat").trim().ifBlank { "OmniBeat" },
                artworkUrl = obj.optString("artworkUrl", "").trim()
            )
        }.getOrNull()
    }
}

// =========================================================================
// 3. מנוע ייצוא והעברת הורדות כ-MP3 לכל תיקייה במכשיר
//    כולל שליטה באיכות (128k/192k/256k/320k), תמונת שיר מוטמעת + JPG נפרד,
//    ותור ייצוא אוטומטי לשיר בודד מתפריט 3 הנקודות!
// =========================================================================

data class DiscoveredOfflineFile(
    val file: File,
    val displayTitle: String,
    val artist: String = "",
    val album: String = "OmniBeat",
    val artworkUrl: String = "",
    val matchedTrackId: String? = null,
    val isAlreadyMp3: Boolean = false
)

data class Mp3ExportProgressState(
    val isRunning: Boolean = false,
    val completed: Int = 0,
    val total: Int = 0,
    val currentTitle: String = "",
    val lastSummary: String? = null
)

data class Mp3ExportBatchResult(
    val succeeded: Int,
    val skipped: Int,
    val failed: Int,
    val transcodedCount: Int,
    val movedCount: Int,
    val coversSavedCount: Int,
    val embeddedCoversCount: Int = 0,
    val m4aTaggedCount: Int = 0,
    val errors: List<String> = emptyList()
)

data class PendingSingleTrackExport(
    val trackId: String,
    val targetTreeUri: Uri,
    val mode: Mp3ExportMode,
    val conflictPolicy: Mp3ConflictPolicy,
    val quality: Mp3ExportQuality,
    val embedId3Tags: Boolean,
    val embedCoverArt: Boolean,
    val exportSeparateCoverJpg: Boolean
)


enum class AudioContainer(val ext: String, val mime: String) {
    MP3("mp3", "audio/mpeg"),
    M4A("m4a", "audio/mp4"),
    WEBM("webm", "audio/webm"),
    OGG("ogg", "audio/ogg"),
    FLAC("flac", "audio/flac"),
    UNKNOWN("m4a", "audio/mp4")
}

/**
 * כותב תגיות מטא-דאטה אמיתיות (שם שיר, אמן, אמן אלבום, אלבום ותמונת שיר JPEG)
 * ישירות לתוך קובצי M4A/MP4 ב-100% Kotlin טהור — ללא צורך ב-FFmpeg ובלי להעמיס על ה-RAM!
 */
object PureKotlinMp4Tagger {
    private val CONTAINER_BOXES = setOf("moov", "trak", "mdia", "minf", "stbl", "edts")

    fun writeTaggedM4a(
        sourceFile: File,
        output: OutputStream,
        title: String,
        artist: String,
        album: String,
        coverJpeg: ByteArray?
    ): Long {
        if (!sourceFile.exists() || sourceFile.length() < 32L) return 0L

        var moovStart = -1L
        var moovSize = 0L
        var moovHdr = 8
        val earlySidxPositions = mutableListOf<Long>()
        val fileLen = sourceFile.length()

        RandomAccessFile(sourceFile, "r").use { raf ->
            var pos = 0L
            val hdr16 = ByteArray(16)
            while (pos + 8L <= fileLen) {
                raf.seek(pos)
                val r = raf.read(hdr16, 0, minOf(16L, fileLen - pos).toInt())
                if (r < 8) break
                val size32 = readUInt32BE(hdr16, 0)
                val btype = String(hdr16, 4, 4, StandardCharsets.ISO_8859_1)
                var boxSize = size32
                var hdrLen = 8
                if (size32 == 1L && r >= 16) {
                    boxSize = readUInt64BE(hdr16, 8)
                    hdrLen = 16
                } else if (size32 == 0L) {
                    boxSize = fileLen - pos
                }
                if (boxSize < hdrLen || pos + boxSize > fileLen) break

                if (btype == "moov") {
                    moovStart = pos
                    moovSize = boxSize
                    moovHdr = hdrLen
                    break
                } else if (btype == "sidx") {
                    earlySidxPositions.add(pos)
                }
                pos += boxSize
            }
        }

        // אם לא נמצא moov או שהוא גדול מדי לזיכרון (מעל 16MB), נחזיר 0 כדי שהמערכת תעתיק רגיל
        if (moovStart < 0L || moovSize <= moovHdr || moovSize > 16L * 1024L * 1024L) {
            return 0L
        }

        val oldMoov = ByteArray(moovSize.toInt())
        RandomAccessFile(sourceFile, "r").use { raf ->
            raf.seek(moovStart)
            raf.readFully(oldMoov)
        }

        // בונים moov חדש ללא udta ישן + מוסיפים udta חדש עם ©nam, ©ART, aART, ©alb, covr
        val children = ByteArrayOutputStream(oldMoov.size + (coverJpeg?.size ?: 0) + 1024)
        var cpos = moovHdr
        while (cpos + 8 <= oldMoov.size) {
            val cSize32 = readUInt32BE(oldMoov, cpos)
            val ctype = String(oldMoov, cpos + 4, 4, StandardCharsets.ISO_8859_1)
            var cSize = cSize32
            var cHdr = 8
            if (cSize32 == 1L && cpos + 16 <= oldMoov.size) {
                cSize = readUInt64BE(oldMoov, cpos + 8)
                cHdr = 16
            } else if (cSize32 == 0L) {
                cSize = (oldMoov.size - cpos).toLong()
            }
            if (cSize < cHdr || cpos + cSize > oldMoov.size) break
            if (ctype != "udta") {
                children.write(oldMoov, cpos, cSize.toInt())
            }
            cpos += cSize.toInt()
        }

        val udtaBox = buildUdtaBox(title, artist, album, coverJpeg)
        if (udtaBox.isNotEmpty()) {
            children.write(udtaBox)
        }

        val newMoov = makeBox("moov", children.toByteArray())
        val moovOldEnd = moovStart + moovSize
        val delta = newMoov.size.toLong() - moovSize
        if (delta != 0L) {
            patchChunkOffsets(newMoov, 8, newMoov.size, moovOldEnd, delta)
        }

        // כתיבה זורמת ליעד (חלק לפני moov + newMoov + חלק אחרי moov)
        var totalWritten = 0L
        val buf = ByteArray(64 * 1024)
        FileInputStream(sourceFile).use { input ->
            // 1. לפני moov
            if (moovStart > 0L) {
                if (earlySidxPositions.isEmpty()) {
                    totalWritten += copyExact(input, output, moovStart, buf)
                } else {
                    val preBytes = ByteArray(moovStart.toInt())
                    readFully(input, preBytes)
                    for (sPos in earlySidxPositions) {
                        val idx = sPos.toInt() + 4
                        if (idx + 4 <= preBytes.size) {
                            preBytes[idx] = 'f'.code.toByte()
                            preBytes[idx + 1] = 'r'.code.toByte()
                            preBytes[idx + 2] = 'e'.code.toByte()
                            preBytes[idx + 3] = 'e'.code.toByte()
                        }
                    }
                    output.write(preBytes)
                    totalWritten += preBytes.size
                }
            }
            // 2. דילוג על oldMoov וכתיבת newMoov
            skipExact(input, moovSize)
            output.write(newMoov)
            totalWritten += newMoov.size
            // 3. כתיבת שאר הקובץ (mdat / moof / וכו')
            val remaining = fileLen - moovOldEnd
            if (remaining > 0L) {
                totalWritten += copyExact(input, output, remaining, buf)
            }
            output.flush()
        }
        return totalWritten
    }

    private fun buildUdtaBox(title: String, artist: String, album: String, coverJpeg: ByteArray?): ByteArray {
        val ilstBody = ByteArrayOutputStream()
        if (title.isNotBlank()) {
            ilstBody.write(makeIlstTextAtom(byteArrayOf(0xA9.toByte(), 'n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte()), title))
        }
        if (artist.isNotBlank()) {
            ilstBody.write(makeIlstTextAtom(byteArrayOf(0xA9.toByte(), 'A'.code.toByte(), 'R'.code.toByte(), 'T'.code.toByte()), artist))
            ilstBody.write(makeIlstTextAtom("aART".toByteArray(StandardCharsets.ISO_8859_1), artist))
        }
        if (album.isNotBlank()) {
            ilstBody.write(makeIlstTextAtom(byteArrayOf(0xA9.toByte(), 'a'.code.toByte(), 'l'.code.toByte(), 'b'.code.toByte()), album))
        }
        if (coverJpeg != null && coverJpeg.size > 128) {
            val dataPayload = ByteArrayOutputStream(8 + coverJpeg.size)
            writeInt32BE(dataPayload, 13) // 13 (0x0D) = JPEG
            writeInt32BE(dataPayload, 0)  // locale = 0
            dataPayload.write(coverJpeg)
            ilstBody.write(makeBox("covr", makeBox("data", dataPayload.toByteArray())))
        }
        val ilstBytes = ilstBody.toByteArray()
        if (ilstBytes.isEmpty()) return ByteArray(0)

        val hdlrPayload = ByteArrayOutputStream(26)
        writeInt32BE(hdlrPayload, 0) // version + flags
        writeInt32BE(hdlrPayload, 0) // pre_defined
        hdlrPayload.write("mdir".toByteArray(StandardCharsets.ISO_8859_1))
        hdlrPayload.write("appl".toByteArray(StandardCharsets.ISO_8859_1))
        hdlrPayload.write(ByteArray(9)) // reserved(8) + empty name null terminator(1)

        val metaPayload = ByteArrayOutputStream()
        writeInt32BE(metaPayload, 0) // FullBox version + flags
        metaPayload.write(makeBox("hdlr", hdlrPayload.toByteArray()))
        metaPayload.write(makeBox("ilst", ilstBytes))

        return makeBox("udta", makeBox("meta", metaPayload.toByteArray()))
    }

    private fun makeIlstTextAtom(atomType: ByteArray, text: String): ByteArray {
        val utf8 = text.toByteArray(StandardCharsets.UTF_8)
        val dataPayload = ByteArrayOutputStream(8 + utf8.size)
        writeInt32BE(dataPayload, 1) // 1 = UTF-8 text
        writeInt32BE(dataPayload, 0) // locale = 0
        dataPayload.write(utf8)
        return makeBox(atomType, makeBox("data", dataPayload.toByteArray()))
    }

    private fun makeBox(type: String, payload: ByteArray): ByteArray =
        makeBox(type.toByteArray(StandardCharsets.ISO_8859_1), payload)

    private fun makeBox(type4: ByteArray, payload: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(8 + payload.size)
        writeInt32BE(out, 8 + payload.size)
        out.write(type4, 0, 4)
        out.write(payload)
        return out.toByteArray()
    }

    private fun patchChunkOffsets(data: ByteArray, start: Int, end: Int, moovOldEnd: Long, delta: Long) {
        var pos = start
        while (pos + 8 <= end) {
            val size32 = readUInt32BE(data, pos)
            val btype = String(data, pos + 4, 4, StandardCharsets.ISO_8859_1)
            var size = size32
            var hdr = 8
            if (size32 == 1L && pos + 16 <= end) {
                size = readUInt64BE(data, pos + 8)
                hdr = 16
            } else if (size32 == 0L) {
                size = (end - pos).toLong()
            }
            if (size < hdr || pos + size > end) break
            val boxEnd = pos + size.toInt()
            if (btype in CONTAINER_BOXES) {
                patchChunkOffsets(data, pos + hdr, boxEnd, moovOldEnd, delta)
            } else if (btype == "stco" && pos + hdr + 8 <= boxEnd) {
                val count = readUInt32BE(data, pos + hdr + 4).toInt()
                var off = pos + hdr + 8
                for (i in 0 until count) {
                    if (off + 4 > boxEnd) break
                    val cur = readUInt32BE(data, off)
                    if (cur >= moovOldEnd) {
                        writeUInt32BEInPlace(data, off, cur + delta)
                    }
                    off += 4
                }
            } else if (btype == "co64" && pos + hdr + 8 <= boxEnd) {
                val count = readUInt32BE(data, pos + hdr + 4).toInt()
                var off = pos + hdr + 8
                for (i in 0 until count) {
                    if (off + 8 > boxEnd) break
                    val cur = readUInt64BE(data, off)
                    if (cur >= moovOldEnd) {
                        writeUInt64BEInPlace(data, off, cur + delta)
                    }
                    off += 8
                }
            }
            pos = boxEnd
        }
    }

    private fun readUInt32BE(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFFL) shl 24) or
            ((b[o + 1].toLong() and 0xFFL) shl 16) or
            ((b[o + 2].toLong() and 0xFFL) shl 8) or
            (b[o + 3].toLong() and 0xFFL)

    private fun readUInt64BE(b: ByteArray, o: Int): Long =
        (readUInt32BE(b, o) shl 32) or readUInt32BE(b, o + 4)

    private fun writeInt32BE(out: ByteArrayOutputStream, v: Int) {
        out.write((v ushr 24) and 0xFF)
        out.write((v ushr 16) and 0xFF)
        out.write((v ushr 8) and 0xFF)
        out.write(v and 0xFF)
    }

    private fun writeUInt32BEInPlace(b: ByteArray, o: Int, v: Long) {
        b[o] = ((v ushr 24) and 0xFFL).toByte()
        b[o + 1] = ((v ushr 16) and 0xFFL).toByte()
        b[o + 2] = ((v ushr 8) and 0xFFL).toByte()
        b[o + 3] = (v and 0xFFL).toByte()
    }

    private fun writeUInt64BEInPlace(b: ByteArray, o: Int, v: Long) {
        writeUInt32BEInPlace(b, o, v ushr 32)
        writeUInt32BEInPlace(b, o + 4, v and 0xFFFFFFFFL)
    }

    private fun copyExact(input: FileInputStream, output: OutputStream, count: Long, buf: ByteArray): Long {
        var left = count
        var copied = 0L
        while (left > 0L) {
            val toRead = minOf(buf.size.toLong(), left).toInt()
            val n = input.read(buf, 0, toRead)
            if (n <= 0) break
            output.write(buf, 0, n)
            left -= n
            copied += n
        }
        return copied
    }

    private fun readFully(input: FileInputStream, target: ByteArray) {
        var off = 0
        while (off < target.size) {
            val n = input.read(target, off, target.size - off)
            if (n <= 0) break
            off += n
        }
    }

    private fun skipExact(input: FileInputStream, count: Long) {
        var left = count
        while (left > 0L) {
            val s = input.skip(left)
            if (s <= 0L) {
                if (input.read() < 0) break
                left--
            } else {
                left -= s
            }
        }
    }
}

object SonifyMp3FolderExporter {

    private val AUDIO_EXTS = setOf("mp3", "m4a", "opus", "webm", "ogg", "aac", "flac", "mp4")
    private val YT_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    private val SKIP_DIR_NAMES = setOf(
        "naval_audio", "sfx", "ambient", "ambience", "game", "games", "arcade",
        "sounds", "sound_effects", "assets", "webview", "app_webview",
        "youtubedl-android", "cache", "code_cache", "shared_prefs", "databases",
        "no_backup", "coil", "image_cache", "lyrics", "covers", "thumbnails"
    )

    private val BLOCKED_FILE_PREFIXES = listOf(
        "sfx_", "amb_", "env_", "comms_", "radio_", "bgm_", "ui_", "game_",
        "naval_", "click_", "beep_", "alarm_", "siren_", "sound_", "fx_",
        "jingle_", "chime_", "notif_", "export_tmp_", "preview_", "sample_",
        "brick_", "mine_", "sonar_", "torpedo_", "cannon_", "splash_"
    )

    // תור בקשות חד-פעמיות לשירים שהמשתמש ביקש "הורד ושמור כ-MP3 בתיקייה" מתפריט 3 הנקודות
    private val pendingSingleExports = ConcurrentHashMap<String, PendingSingleTrackExport>()

    private val _progress = MutableStateFlow(Mp3ExportProgressState())
    val progress: StateFlow<Mp3ExportProgressState> = _progress.asStateFlow()

    @Volatile
    private var ffmpegInitAttempted = false

    @Volatile
    private var cachedFfmpegPair: Pair<File, List<String>>? = null

    @Volatile
    private var ffmpegCheckedOnce = false

    @Volatile
    var lastFfmpegDiagnostic: String = "טרם נבדק"
        private set

    fun isFfmpegAvailableNow(context: Context): Boolean {
        if (ConverterFfmpegRuntime.isAvailable(context)) {
            lastFfmpegDiagnostic = ConverterFfmpegRuntime.diagnostic
            return true
        }
        return locateFfmpegBinary(context) != null
    }

    /**
     * מזהה את פורמט הקובץ האמיתי לפי הבייטים הראשונים (לעולם לא מסתמך על סיומת .media!).
     */
    fun detectAudioContainer(file: File): AudioContainer {
        if (!file.exists() || file.length() < 12) return AudioContainer.UNKNOWN
        val h = ByteArray(16)
        val n = runCatching { FileInputStream(file).use { it.read(h) } }.getOrDefault(0)
        if (n < 12) return AudioContainer.UNKNOWN

        // MP3: כותרת ID3 או MPEG Frame Sync
        val isId3 = h[0] == 'I'.code.toByte() && h[1] == 'D'.code.toByte() && h[2] == '3'.code.toByte()
        val isMpegSync = (h[0].toInt() and 0xFF) == 0xFF && ((h[1].toInt() and 0xE0) == 0xE0)
        if (isId3 || isMpegSync) return AudioContainer.MP3

        // MP4 / M4A: bytes 4..7 == "ftyp"
        if (h[4] == 'f'.code.toByte() && h[5] == 't'.code.toByte() && h[6] == 'y'.code.toByte() && h[7] == 'p'.code.toByte()) {
            return AudioContainer.M4A
        }

        // WebM / Matroska: 1A 45 DF A3
        if ((h[0].toInt() and 0xFF) == 0x1A && (h[1].toInt() and 0xFF) == 0x45 &&
            (h[2].toInt() and 0xFF) == 0xDF && (h[3].toInt() and 0xFF) == 0xA3
        ) {
            return AudioContainer.WEBM
        }

        // Ogg: "OggS"
        if (h[0] == 'O'.code.toByte() && h[1] == 'g'.code.toByte() && h[2] == 'g'.code.toByte() && h[3] == 'S'.code.toByte()) {
            return AudioContainer.OGG
        }

        // FLAC: "fLaC"
        if (h[0] == 'f'.code.toByte() && h[1] == 'L'.code.toByte() && h[2] == 'a'.code.toByte() && h[3] == 'C'.code.toByte()) {
            return AudioContainer.FLAC
        }

        return AudioContainer.UNKNOWN
    }

    fun queueSingleTrackExportAfterDownload(request: PendingSingleTrackExport) {
        pendingSingleExports[request.trackId] = request
    }

    fun hasPendingExportFor(trackId: String): Boolean = pendingSingleExports.containsKey(trackId)

    fun saveTargetFolderUri(context: Context, treeUri: Uri): Boolean {
        val granted = try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
            true
        } catch (_: SecurityException) {
            false
        }
        SonifyEssentialsPrefsStore.update(context) { it.copy(exportFolderUri = treeUri.toString()) }
        return granted
    }

    fun getSavedTargetFolderUri(context: Context): Uri? {
        val raw = SonifyEssentialsPrefsStore.ensureLoaded(context).exportFolderUri ?: return null
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        val hasPerm = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
        return if (hasPerm) uri else null
    }

    fun isAutoExportEnabled(context: Context): Boolean {
        val prefs = SonifyEssentialsPrefsStore.ensureLoaded(context)
        return prefs.autoExportOnDownload && getSavedTargetFolderUri(context) != null
    }

    fun shouldRunPostDownloadExport(context: Context, trackId: String): Boolean {
        return pendingSingleExports.containsKey(trackId) || isAutoExportEnabled(context)
    }

    fun getReadableFolderName(treeUri: Uri?, isEn: Boolean = false): String {
        if (treeUri == null) return if (isEn) "No folder selected" else "לא נבחרה תיקייה"
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val parts = docId.split(":", limit = 2)
            if (parts.size == 2) {
                val rootLabel = if (parts[0].equals("primary", ignoreCase = true)) {
                    if (isEn) "Internal Storage" else "אחסון פנימי"
                } else {
                    parts[0]
                }
                val sub = parts[1].ifBlank { if (isEn) "Root" else "תיקייה ראשית" }
                "$rootLabel / $sub"
            } else {
                docId
            }
        }.getOrElse { if (isEn) "Selected Folder" else "תיקייה נבחרת" }
    }

    private fun isBlockedInternalAudioFile(file: File): Boolean {
        val lowerName = file.name.lowercase()
        val ext = file.extension.lowercase()
        if (ext == "wav") return true
        if (BLOCKED_FILE_PREFIXES.any { lowerName.startsWith(it) }) return true
        var parent = file.parentFile
        while (parent != null) {
            if (parent.name.lowercase() in SKIP_DIR_NAMES) return true
            parent = parent.parentFile
        }
        return false
    }

    private fun looksLikeRawTrackId(text: String, trackId: String?): Boolean {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return true
        if (trackId != null && trimmed.equals(trackId, ignoreCase = true)) return true
        if (trackId != null && trimmed.replace(" ", "_").equals(trackId, ignoreCase = true)) return true
        if (YT_ID_REGEX.matches(trimmed) && !trimmed.contains(" ")) return true
        return false
    }

    /**
     * בודק אם לשיר ספציפי כבר קיים קובץ שמור בהורדות האופליין ומחזיר אותו כ-DiscoveredOfflineFile.
     */
    suspend fun findDownloadedItemForTrack(
        context: Context,
        engine: OfflineDownloadEngine,
        track: Track
    ): DiscoveredOfflineFile? = withContext(Dispatchers.IO) {
        SonifyTrackMetadataVault.rememberTrack(context, track)
        val file = resolveFileForTrackId(context, engine, track.id) ?: return@withContext null
        if (!file.exists() || !file.isFile || file.length() <= 16_384L || isBlockedInternalAudioFile(file)) {
            return@withContext null
        }
        val (cleanT, cleanA) = cleanPairTitleAndArtist(track.title.ifBlank { track.id }, track.artist)
        DiscoveredOfflineFile(
            file = file,
            displayTitle = cleanT,
            artist = cleanA,
            album = "OmniBeat",
            artworkUrl = track.artworkUrl,
            matchedTrackId = track.id,
            isAlreadyMp3 = isLikelyMp3(file)
        )
    }

    private fun harvestKnownTracks(
        context: Context,
        uiState: UiState?,
        engine: OfflineDownloadEngine?
    ): Map<String, CachedTrackMeta> {
        val map = linkedMapOf<String, CachedTrackMeta>()

        fun addTrack(t: Track) {
            if (t.id.isBlank() || t.title.isBlank()) return
            if (looksLikeRawTrackId(t.title, t.id) && map.containsKey(t.id)) return
            val meta = CachedTrackMeta(
                id = t.id,
                title = t.title.trim(),
                artist = t.artist.trim(),
                album = "OmniBeat",
                artworkUrl = t.artworkUrl.trim()
            )
            map[t.id] = meta
            SonifyTrackMetadataVault.rememberMeta(context, meta)
        }

        fun scanObject(obj: Any?, depth: Int, visited: MutableSet<Int>) {
            if (obj == null || depth > 3) return
            val identity = System.identityHashCode(obj)
            if (!visited.add(identity)) return

            when (obj) {
                is Track -> addTrack(obj)
                is Collection<*> -> {
                    for (item in obj) {
                        if (item is Track) addTrack(item)
                        else if (depth < 3 && item != null && item.javaClass.name.startsWith("com.sonify.")) {
                            scanObject(item, depth + 1, visited)
                        }
                    }
                }
                is Map<*, *> -> {
                    for (v in obj.values) {
                        if (v is Track) addTrack(v)
                        else if (depth < 3 && v != null && v.javaClass.name.startsWith("com.sonify.")) {
                            scanObject(v, depth + 1, visited)
                        }
                    }
                }
                else -> {
                    val clsName = obj.javaClass.name
                    if (!clsName.startsWith("com.sonify.")) return
                    runCatching {
                        for (field in obj.javaClass.declaredFields) {
                            val typeName = field.type.name
                            if (typeName.startsWith("java.lang.") || field.type.isPrimitive) continue
                            field.isAccessible = true
                            val value = field.get(obj)
                            if (value is Track || value is Collection<*> || value is Map<*, *> ||
                                (value != null && value.javaClass.name.startsWith("com.sonify."))
                            ) {
                                scanObject(value, depth + 1, visited)
                            }
                        }
                    }
                }
            }
        }

        val visited = hashSetOf<Int>()
        if (uiState != null) {
            uiState.currentTrack?.let { addTrack(it) }
            scanObject(uiState, 0, visited)
        }
        if (engine != null) {
            scanObject(engine, 0, visited)
            val listMethods = listOf("getOfflineTracks", "getDownloadedTracks", "getAllTracks", "getAllOfflineTracks", "listOfflineTracks")
            for (mName in listMethods) {
                runCatching {
                    val m = engine.javaClass.methods.firstOrNull { it.name == mName && it.parameterTypes.isEmpty() }
                    if (m != null) scanObject(m.invoke(engine), 1, visited)
                }
            }
        }
        return map
    }

    private fun harvestMetadataFromLocalJsonFiles(
        context: Context,
        neededIds: Set<String>
    ): Map<String, CachedTrackMeta> {
        if (neededIds.isEmpty()) return emptyMap()
        val result = linkedMapOf<String, CachedTrackMeta>()

        fun extractFromJsonNode(node: Any?) {
            if (node == null || result.size >= neededIds.size) return
            when (node) {
                is JSONObject -> {
                    val id = node.optString("id", "").ifBlank { node.optString("trackId", "") }
                    if (id in neededIds && !result.containsKey(id)) {
                        val title = node.optString("title", "").ifBlank { node.optString("name", "") }.trim()
                        val artist = node.optString("artist", "").ifBlank { node.optString("author", "") }.trim()
                        val artwork = node.optString("artworkUrl", "").ifBlank { node.optString("thumbnailUrl", "") }.trim()
                        if (title.isNotBlank() && !looksLikeRawTrackId(title, id)) {
                            result[id] = CachedTrackMeta(id = id, title = title, artist = artist, artworkUrl = artwork)
                        }
                    }
                    val keys = node.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val child = node.opt(k)
                        if (k in neededIds && child is JSONObject && !result.containsKey(k)) {
                            val title = child.optString("title", "").ifBlank { child.optString("name", "") }.trim()
                            val artist = child.optString("artist", "").ifBlank { child.optString("author", "") }.trim()
                            val artwork = child.optString("artworkUrl", "").ifBlank { child.optString("thumbnailUrl", "") }.trim()
                            if (title.isNotBlank() && !looksLikeRawTrackId(title, k)) {
                                result[k] = CachedTrackMeta(id = k, title = title, artist = artist, artworkUrl = artwork)
                            }
                        }
                        if (child is JSONObject || child is JSONArray) {
                            extractFromJsonNode(child)
                        }
                    }
                }
                is JSONArray -> {
                    for (i in 0 until node.length()) {
                        extractFromJsonNode(node.opt(i))
                        if (result.size >= neededIds.size) break
                    }
                }
            }
        }

        val roots = listOfNotNull(context.filesDir, context.getExternalFilesDir(null)).distinctBy { it.absolutePath }
        for (root in roots) {
            if (!root.exists()) continue
            root.walkTopDown()
                .maxDepth(3)
                .onEnter { dir -> dir.name.lowercase() !in SKIP_DIR_NAMES }
                .filter { f -> f.isFile && f.extension.equals("json", ignoreCase = true) && f.length() in 20L..(4 * 1024 * 1024L) }
                .forEach { jsonFile ->
                    if (result.size >= neededIds.size) return@forEach
                    runCatching {
                        val text = jsonFile.readText(Charsets.UTF_8).trim()
                        if (text.startsWith("{")) extractFromJsonNode(JSONObject(text))
                        else if (text.startsWith("[")) extractFromJsonNode(JSONArray(text))
                    }
                }
        }

        if (result.size < neededIds.size) {
            val prefsDir = File(context.applicationInfo.dataDir, "shared_prefs")
            if (prefsDir.exists() && prefsDir.isDirectory) {
                prefsDir.listFiles { f -> f.isFile && f.extension.equals("xml", ignoreCase = true) && f.length() < 3 * 1024 * 1024L }
                    ?.forEach { xmlFile ->
                        if (result.size >= neededIds.size) return@forEach
                        val prefName = xmlFile.nameWithoutExtension
                        runCatching {
                            val sp = context.getSharedPreferences(prefName, Context.MODE_PRIVATE)
                            for ((_, value) in sp.all) {
                                val str = value as? String ?: continue
                                val trimmed = str.trim()
                                if (trimmed.length > 20 && (trimmed.startsWith("{") || trimmed.startsWith("["))) {
                                    if (neededIds.any { id -> trimmed.contains(id) }) {
                                        if (trimmed.startsWith("{")) extractFromJsonNode(JSONObject(trimmed))
                                        else extractFromJsonNode(JSONArray(trimmed))
                                    }
                                }
                            }
                        }
                    }
            }
        }

        result.values.forEach { SonifyTrackMetadataVault.rememberMeta(context, it) }
        return result
    }

    private fun extractEmbeddedFileMeta(file: File, trackId: String?): CachedTrackMeta? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim().orEmpty()
            val artist = (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))?.trim().orEmpty()
            val album = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim().orEmpty()
            if (title.isNotBlank() && !looksLikeRawTrackId(title, trackId)) {
                CachedTrackMeta(
                    id = trackId ?: file.nameWithoutExtension,
                    title = title,
                    artist = artist,
                    album = album.ifBlank { "OmniBeat" }
                )
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun fetchYouTubeOEmbedMeta(context: Context, videoId: String): CachedTrackMeta? {
        if (!YT_ID_REGEX.matches(videoId)) return null
        return runCatching {
            val encodedUrl = URLEncoder.encode("https://www.youtube.com/watch?v=$videoId", "UTF-8")
            val conn = (URL("https://www.youtube.com/oembed?url=$encodedUrl&format=json").openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 4500
                requestMethod = "GET"
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = JSONObject(body)
                val rawTitle = json.optString("title", "").trim()
                val rawAuthor = json.optString("author_name", "")
                    .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
                    .trim()
                val thumb = json.optString("thumbnail_url", "").trim()
                    .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }

                if (rawTitle.isBlank()) return@runCatching null

                val (parsedArtist, parsedTitle) = splitArtistAndTitle(rawTitle, rawAuthor)
                val meta = CachedTrackMeta(
                    id = videoId,
                    title = parsedTitle,
                    artist = parsedArtist,
                    album = "OmniBeat",
                    artworkUrl = thumb
                )
                SonifyTrackMetadataVault.rememberMeta(context, meta)
                meta
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun stripJunkTitleTags(raw: String): String {
        return raw
            .replace(Regex("""\s*[\(\[]\s*(?:official\s*(?:music\s*)?(?:video|audio|lyric\s*video|visualizer)|lyrics?|hd|4k|audio|קליפ\s*רשמי|אודיו\s*רשמי|הקליפ\s*הרשמי|מילים)\s*[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '–', '—', '|')
    }

    private fun normalizeCompareKey(s: String): String {
        return s.lowercase()
            .replace(Regex("""\s*-\s*topic$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\b(?:official|vevo|music|records|channel)\b""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""[^\p{L}\p{N}]+"""), "")
            .trim()
    }

    private fun artistLooksSame(candidate: String, knownArtist: String): Boolean {
        val a = normalizeCompareKey(candidate)
        val b = normalizeCompareKey(knownArtist)
        if (a.length < 2 || b.length < 2) return false
        return a == b || (a.length >= 3 && b.contains(a)) || (b.length >= 3 && a.contains(b))
    }

    /**
     * מפריד בצורה חכמה בין שם השיר לשם האמן — תומך גם בפורמט אנגלי ("Artist - Song")
     * וגם בפורמט עברי נפוץ ביוטיוב ("שם השיר - שם האמן"), כך ששם האמן לעולם לא ייכתב בשורת שם השיר!
     */
    private fun splitArtistAndTitle(rawTitle: String, fallbackArtist: String): Pair<String, String> {
        val cleanAuthor = fallbackArtist
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*Official$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val cleanedRaw = stripJunkTitleTags(rawTitle)
        val separators = listOf(" - ", " – ", " — ", " | ")

        for (sep in separators) {
            val idx = cleanedRaw.indexOf(sep)
            if (idx in 2..(cleanedRaw.length - 3)) {
                val left = cleanedRaw.substring(0, idx).trim()
                val right = cleanedRaw.substring(idx + sep.length).trim()
                if (left.isBlank() || right.isBlank()) continue

                if (cleanAuthor.isNotBlank()) {
                    val leftIsAuthor = artistLooksSame(left, cleanAuthor)
                    val rightIsAuthor = artistLooksSame(right, cleanAuthor)
                    if (rightIsAuthor && !leftIsAuthor) {
                        return right to left
                    }
                    if (leftIsAuthor && !rightIsAuthor) {
                        return left to right
                    }
                }

                val rightHasFeat = right.contains("feat.", ignoreCase = true) || right.contains("ft.", ignoreCase = true)
                val leftHasFeat = left.contains("feat.", ignoreCase = true) || left.contains("ft.", ignoreCase = true)
                if (leftHasFeat && !rightHasFeat) {
                    return right to left
                }
                return left to right
            }
        }
        return cleanAuthor to cleanedRaw
    }

    /**
     * מנקה זוג (title, artist) קיים מ-Track/Vault כדי לוודא ששם האמן לא מופיע בטעות בתוך שורת שם השיר.
     */
    private fun cleanPairTitleAndArtist(rawTitle: String, rawArtist: String): Pair<String, String> {
        val cleanArtist = rawArtist
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val cleanedTitle = stripJunkTitleTags(rawTitle)
        if (cleanedTitle.isBlank()) return rawTitle.trim() to cleanArtist

        val separators = listOf(" - ", " – ", " — ", " | ")
        for (sep in separators) {
            val idx = cleanedTitle.indexOf(sep)
            if (idx in 2..(cleanedTitle.length - 3)) {
                val left = cleanedTitle.substring(0, idx).trim()
                val right = cleanedTitle.substring(idx + sep.length).trim()
                if (cleanArtist.isNotBlank()) {
                    if (artistLooksSame(left, cleanArtist) && !artistLooksSame(right, cleanArtist)) {
                        return right to cleanArtist
                    }
                    if (artistLooksSame(right, cleanArtist) && !artistLooksSame(left, cleanArtist)) {
                        return left to cleanArtist
                    }
                } else {
                    return right to left
                }
            }
        }
        return cleanedTitle to cleanArtist
    }

    suspend fun discoverOfflineDownloads(
        context: Context,
        engine: OfflineDownloadEngine? = null,
        uiState: UiState? = null,
        allowNetworkMetadataLookup: Boolean = true
    ): List<DiscoveredOfflineFile> = withContext(Dispatchers.IO) {
        val offlineIds = runCatching { engine?.getOfflineTrackIds().orEmpty() }.getOrDefault(emptySet())
        val matchedFilesById = linkedMapOf<String, File>()

        if (engine != null && offlineIds.isNotEmpty()) {
            for (tid in offlineIds) {
                val f = resolveFileForTrackId(context, engine, tid)
                if (f != null && f.exists() && f.isFile && f.length() > 16_384L && !isBlockedInternalAudioFile(f)) {
                    matchedFilesById[tid] = f
                }
            }
        }

        if (matchedFilesById.isEmpty() && offlineIds.isEmpty()) {
            val dedicatedFolders = listOfNotNull(
                File(context.filesDir, "offline"),
                File(context.filesDir, "downloads"),
                File(context.filesDir, "offline_audio"),
                File(context.filesDir, "tracks"),
                context.getExternalFilesDir(Environment.DIRECTORY_MUSIC),
                context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ).filter { it.exists() && it.isDirectory }

            for (dir in dedicatedFolders) {
                dir.walkTopDown()
                    .onEnter { d -> d.name.lowercase() !in SKIP_DIR_NAMES }
                    .filter { f ->
                        f.isFile &&
                            f.length() >= 250_000L &&
                            f.extension.lowercase() in AUDIO_EXTS &&
                            !isBlockedInternalAudioFile(f)
                    }
                    .forEach { f ->
                        val key = f.nameWithoutExtension
                        if (!matchedFilesById.containsKey(key)) {
                            matchedFilesById[key] = f
                        }
                    }
            }
        }

        if (matchedFilesById.isEmpty()) return@withContext emptyList()

        val liveMeta = harvestKnownTracks(context, uiState, engine)
        val stillMissingIds = matchedFilesById.keys.filter { id ->
            val m = liveMeta[id] ?: SonifyTrackMetadataVault.get(context, id)
            m == null || looksLikeRawTrackId(m.title, id)
        }.toSet()
        val localJsonMeta = if (stillMissingIds.isNotEmpty()) {
            harvestMetadataFromLocalJsonFiles(context, stillMissingIds)
        } else emptyMap()

        val result = mutableListOf<DiscoveredOfflineFile>()
        for ((tid, file) in matchedFilesById) {
            val resolvedMeta = liveMeta[tid]?.takeUnless { looksLikeRawTrackId(it.title, tid) }
                ?: SonifyTrackMetadataVault.get(context, tid)?.takeUnless { looksLikeRawTrackId(it.title, tid) }
                ?: localJsonMeta[tid]?.takeUnless { looksLikeRawTrackId(it.title, tid) }
                ?: extractEmbeddedFileMeta(file, tid)
                ?: if (allowNetworkMetadataLookup) fetchYouTubeOEmbedMeta(context, tid) else null

            val rawT = resolvedMeta?.title?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            val rawA = resolvedMeta?.artist.orEmpty()
            val (title, artist) = cleanPairTitleAndArtist(rawT, rawA)
            val album = resolvedMeta?.album?.ifBlank { "OmniBeat" } ?: "OmniBeat"
            val artworkUrl = resolvedMeta?.artworkUrl.orEmpty()

            result.add(
                DiscoveredOfflineFile(
                    file = file,
                    displayTitle = title,
                    artist = artist,
                    album = album,
                    artworkUrl = artworkUrl,
                    matchedTrackId = tid,
                    isAlreadyMp3 = isLikelyMp3(file)
                )
            )
        }

        result.sortedByDescending { it.file.lastModified() }
    }

    /**
     * מטפל בייצוא מיד בסיום הורדה ב-DownloadService:
     * נותן עדיפות לבקשה חד-פעמית מתפריט 3 הנקודות (PendingSingleTrackExport), ואחרת להגדרת Auto-Export הגלובלית.
     */
    suspend fun autoExportTrackIfConfigured(
        context: Context,
        engine: OfflineDownloadEngine,
        track: Track,
        isEn: Boolean
    ): String? = withContext(Dispatchers.IO) {
        SonifyTrackMetadataVault.rememberTrack(context, track)
        val pendingReq = pendingSingleExports.remove(track.id)
        val prefs = SonifyEssentialsPrefsStore.ensureLoaded(context)

        val targetUri: Uri
        val mode: Mp3ExportMode
        val conflictPolicy: Mp3ConflictPolicy
        val quality: Mp3ExportQuality
        val embedId3: Boolean
        val embedCover: Boolean
        val separateCoverJpg: Boolean

        if (pendingReq != null) {
            targetUri = pendingReq.targetTreeUri
            mode = pendingReq.mode
            conflictPolicy = pendingReq.conflictPolicy
            quality = pendingReq.quality
            embedId3 = pendingReq.embedId3Tags
            embedCover = pendingReq.embedCoverArt
            separateCoverJpg = pendingReq.exportSeparateCoverJpg
        } else {
            if (!prefs.autoExportOnDownload) return@withContext null
            targetUri = getSavedTargetFolderUri(context) ?: return@withContext null
            mode = prefs.exportMode
            conflictPolicy = prefs.conflictPolicy
            quality = prefs.exportQuality
            embedId3 = prefs.embedId3Tags
            embedCover = prefs.embedCoverArt
            separateCoverJpg = prefs.exportSeparateCoverJpg
        }

        val file = resolveFileForTrackId(context, engine, track.id) ?: return@withContext null
        if (isBlockedInternalAudioFile(file)) return@withContext null

        val (cleanT, cleanA) = cleanPairTitleAndArtist(track.title.ifBlank { track.id }, track.artist)
        val item = DiscoveredOfflineFile(
            file = file,
            displayTitle = cleanT,
            artist = cleanA,
            album = "OmniBeat",
            artworkUrl = track.artworkUrl,
            matchedTrackId = track.id,
            isAlreadyMp3 = isLikelyMp3(file)
        )

        val res = exportItemsToFolder(
            context = context,
            items = listOf(item),
            targetTreeUri = targetUri,
            mode = mode,
            conflictPolicy = conflictPolicy,
            quality = quality,
            embedId3Tags = embedId3,
            embedCoverArt = embedCover,
            exportSeparateCoverJpg = separateCoverJpg
        )

        if (res.succeeded > 0) {
            val folderName = getReadableFolderName(targetUri, isEn)
            if (isEn) "Saved \"${item.displayTitle}\" (${quality.shortLabel} MP3) to $folderName"
            else "נשמר \"${item.displayTitle}\" (${quality.shortLabel} MP3) בתיקייה: $folderName"
        } else {
            null
        }
    }

    /**
     * מעתיק או מעביר רשימת שירים לתיקייה שבחרת כקובצי MP3 עם שליטה מלאה באיכות, תגיות ID3v2.3 ותמונת שיר!
     */
    suspend fun exportItemsToFolder(
        context: Context,
        items: List<DiscoveredOfflineFile>,
        targetTreeUri: Uri,
        mode: Mp3ExportMode,
        conflictPolicy: Mp3ConflictPolicy,
        quality: Mp3ExportQuality = Mp3ExportQuality.SMART_AUTO,
        embedId3Tags: Boolean = true,
        embedCoverArt: Boolean = true,
        exportSeparateCoverJpg: Boolean = false
    ): Mp3ExportBatchResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) {
            return@withContext Mp3ExportBatchResult(
                succeeded = 0,
                skipped = 0,
                failed = 0,
                transcodedCount = 0,
                movedCount = 0,
                coversSavedCount = 0,
                embeddedCoversCount = 0,
                m4aTaggedCount = 0,
                errors = emptyList()
            )
        }

        val resolver = context.contentResolver
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(targetTreeUri) }.getOrNull()
            ?: return@withContext Mp3ExportBatchResult(
                succeeded = 0,
                skipped = 0,
                failed = items.size,
                transcodedCount = 0,
                movedCount = 0,
                coversSavedCount = 0,
                embeddedCoversCount = 0,
                m4aTaggedCount = 0,
                errors = listOf("לא ניתן לפתוח את תיקיית היעד. בחר תיקייה מחדש.")
            )
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(targetTreeUri, treeDocId)
        val existingFiles = queryExistingFilesInFolder(context, targetTreeUri, treeDocId).toMutableMap()

        var succeeded = 0
        var skipped = 0
        var failed = 0
        var transcodedCount = 0
        var movedCount = 0
        var coversSavedCount = 0
        var embeddedCoversCount = 0
        var m4aTaggedCount = 0
        var ffmpegMissingWarn = false
        val includeArtistInFileName = SonifyEssentialsPrefsStore.ensureLoaded(context).includeArtistInFileName
        val errors = mutableListOf<String>()

        _progress.value = Mp3ExportProgressState(
            isRunning = true,
            completed = 0,
            total = items.size,
            currentTitle = "",
            lastSummary = null
        )

        for ((index, rawItem) in items.withIndex()) {
            val item = if (looksLikeRawTrackId(rawItem.displayTitle, rawItem.matchedTrackId) && rawItem.matchedTrackId != null) {
                val fetched = fetchYouTubeOEmbedMeta(context, rawItem.matchedTrackId)
                if (fetched != null) {
                    rawItem.copy(
                        displayTitle = fetched.title,
                        artist = fetched.artist,
                        album = fetched.album,
                        artworkUrl = fetched.artworkUrl.ifBlank { rawItem.artworkUrl }
                    )
                } else rawItem
            } else rawItem

            _progress.value = Mp3ExportProgressState(
                isRunning = true,
                completed = index,
                total = items.size,
                currentTitle = "${item.displayTitle} (${quality.shortLabel})",
                lastSummary = null
            )

            try {
                val src = item.file
                if (!src.exists() || src.length() == 0L) {
                    failed++
                    errors.add("${item.displayTitle}: קובץ המקור חסר")
                    continue
                }

                // ניקוי זוג שם שיר / אמן כדי להבטיח ששם האמן לעולם לא ייכתב בשדה שם השיר
                val (finalTitle, finalArtist) = cleanPairTitleAndArtist(item.displayTitle, item.artist)
                val cleanItem = item.copy(displayTitle = finalTitle, artist = finalArtist)

                // טעינת תמונת השיר (עבור הטמעה ב-MP3 ו/או שמירה כקובץ JPG נפרד)
                val coverBytes: ByteArray? = if (embedCoverArt || exportSeparateCoverJpg) {
                    loadCoverArtBytes(src, cleanItem.artworkUrl, cleanItem.matchedTrackId, cleanItem.displayTitle, cleanItem.artist)
                } else null

                val srcIsMp3 = isLikelyMp3(src)
                val srcBitrateKbps = readAudioBitrateKbps(src)
                // קביעת איכות הקידוד האמיתית:
                // - לא עושים Upscaling מזויף ל-MP3 קיים (160k -> 320k לא מוסיף איכות, רק מנפח!).
                // - במצב SMART_AUTO: מקור 128-160k Opus/AAC מומר ל-192k MP3 לשימור מקסימלי של המקור בלי בזבוז נפח.
                val effectiveBitrateKbps = when (quality) {
                    Mp3ExportQuality.SMART_AUTO -> when {
                        srcBitrateKbps <= 0 -> 192
                        srcBitrateKbps <= 112 -> 128
                        srcBitrateKbps <= 185 -> 192
                        srcBitrateKbps <= 250 -> 256
                        else -> 320
                    }
                    else -> quality.kbps
                }
                val effectiveSampleRate = if (effectiveBitrateKbps >= 320 && srcBitrateKbps >= 256) 48000 else 44100

                // ממירים אודיו רק אם המקור אינו MP3, או אם הוא MP3 באיכות גבוהה יותר והמשתמש בחר לדחוס מטה
                val needsAudioReencode = !srcIsMp3 || (quality != Mp3ExportQuality.SMART_AUTO && srcBitrateKbps > effectiveBitrateKbps + 24)
                val useFfmpegCopyForTags = !needsAudioReencode && srcIsMp3 && (embedId3Tags || (embedCoverArt && coverBytes != null))

                var tempMp3: File? = null
                var tempCover: File? = null
                var ffmpegWroteTagsAndCover = false

                val readyMp3: File = if (!needsAudioReencode && !useFfmpegCopyForTags) {
                    src
                } else {
                    val tmp = File(context.cacheDir, "export_tmp_${System.currentTimeMillis()}_$index.mp3")
                    if (embedCoverArt && coverBytes != null && coverBytes.isNotEmpty()) {
                        tempCover = File(context.cacheDir, "export_cov_${System.currentTimeMillis()}_$index.jpg").apply {
                            writeBytes(coverBytes)
                        }
                    }
                    val converted = tryTranscodeWithBundledFfmpeg(
                        context = context,
                        input = src,
                        outputMp3 = tmp,
                        copyAudioStream = !needsAudioReencode,
                        bitrateKbps = effectiveBitrateKbps,
                        sampleRate = effectiveSampleRate,
                        title = if (embedId3Tags) cleanItem.displayTitle else "",
                        artist = if (embedId3Tags) cleanItem.artist else "",
                        album = if (embedId3Tags) cleanItem.album else "",
                        coverFile = tempCover
                    )
                    if (converted && tmp.exists() && tmp.length() > 4096L) {
                        tempMp3 = tmp
                        if (needsAudioReencode) transcodedCount++
                        ffmpegWroteTagsAndCover = verifyEmbeddedCoverPresent(tmp, expectCover = (embedCoverArt && tempCover != null))
                        tmp
                    } else {
                        tmp.delete()
                        if (!srcIsMp3) ffmpegMissingWarn = true
                        src
                    }
                }

                try {
                    val baseName = buildSafeBaseName(cleanItem, includeArtistInFileName)
                    val container = detectAudioContainer(readyMp3)
                    val isRealMp3 = (container == AudioContainer.MP3)
                    val isRealM4a = (container == AudioContainer.M4A)
                    val outputExt = container.ext
                    val outputMime = container.mime

                    val targetName = resolveFileName(existingFiles.keys, baseName, outputExt, conflictPolicy)
                    if (targetName == null) {
                        skipped++
                        continue
                    }

                    if (conflictPolicy == Mp3ConflictPolicy.OVERWRITE) {
                        existingFiles[targetName]?.let { existingDocId ->
                            val existingUri = DocumentsContract.buildDocumentUriUsingTree(targetTreeUri, existingDocId)
                            runCatching { DocumentsContract.deleteDocument(resolver, existingUri) }
                            existingFiles.remove(targetName)
                        }
                    }

                    val createdUri = DocumentsContract.createDocument(resolver, parentDocUri, outputMime, targetName)
                        ?: throw IllegalStateException("נכשלה יצירת הקובץ $targetName בתיקיית היעד")

                    var coverEmbeddedThisFile = false
                    val writtenBytes = resolver.openOutputStream(createdUri, "w")?.use { out ->
                        when {
                            isRealMp3 -> {
                                val shouldInjectCustomId3 = !ffmpegWroteTagsAndCover && (embedId3Tags || (embedCoverArt && coverBytes != null))
                                if (ffmpegWroteTagsAndCover && embedCoverArt && coverBytes != null) {
                                    coverEmbeddedThisFile = true
                                } else if (shouldInjectCustomId3 && embedCoverArt && coverBytes != null) {
                                    coverEmbeddedThisFile = true
                                }
                                writeAudioWithCleanId3(
                                    sourceFile = readyMp3,
                                    output = out,
                                    title = if (embedId3Tags) cleanItem.displayTitle else "",
                                    artist = if (embedId3Tags) cleanItem.artist else "",
                                    album = if (embedId3Tags) cleanItem.album else "",
                                    coverBytes = if (embedCoverArt) coverBytes else null,
                                    injectFreshId3 = shouldInjectCustomId3
                                )
                            }
                            isRealM4a && (embedId3Tags || (embedCoverArt && coverBytes != null)) -> {
                                val taggedLen = runCatching {
                                    PureKotlinMp4Tagger.writeTaggedM4a(
                                        sourceFile = readyMp3,
                                        output = out,
                                        title = if (embedId3Tags) cleanItem.displayTitle else "",
                                        artist = if (embedId3Tags) cleanItem.artist else "",
                                        album = if (embedId3Tags) cleanItem.album else "",
                                        coverJpeg = if (embedCoverArt) coverBytes else null
                                    )
                                }.getOrDefault(0L)
                                if (taggedLen > 1024L) {
                                    m4aTaggedCount++
                                    if (embedCoverArt && coverBytes != null) coverEmbeddedThisFile = true
                                    taggedLen
                                } else {
                                    writeAudioWithCleanId3(readyMp3, out, "", "", "", null, false)
                                }
                            }
                            else -> {
                                writeAudioWithCleanId3(readyMp3, out, "", "", "", null, false)
                            }
                        }
                    } ?: throw IllegalStateException("אין הרשאת כתיבה לקובץ $targetName")

                    if (coverEmbeddedThisFile) embeddedCoversCount++

                    // סריקת מדיה מיידית כדי שמנהל הקבצים והנגן יציגו מיד את התמונה ואת שם השיר/האמן!
                    triggerMediaScanForTreeFile(context, treeDocId, targetName)

                    if (writtenBytes < 1024L) {
                        runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
                        throw IllegalStateException("הכתיבה נקטעה באמצע")
                    }

                    runCatching {
                        val createdId = DocumentsContract.getDocumentId(createdUri)
                        existingFiles[targetName] = createdId
                    }

                    // שמירת קובץ תמונת עטיפה נפרד (.jpg) ליד השיר אם המשתמש הפעיל את האפשרות
                    if (exportSeparateCoverJpg && coverBytes != null && coverBytes.size > 512) {
                        val jpgName = resolveFileName(existingFiles.keys, baseName, "jpg", conflictPolicy)
                        if (jpgName != null) {
                            if (conflictPolicy == Mp3ConflictPolicy.OVERWRITE) {
                                existingFiles[jpgName]?.let { oldJpgId ->
                                    val oldUri = DocumentsContract.buildDocumentUriUsingTree(targetTreeUri, oldJpgId)
                                    runCatching { DocumentsContract.deleteDocument(resolver, oldUri) }
                                    existingFiles.remove(jpgName)
                                }
                            }
                            runCatching {
                                val jpgUri = DocumentsContract.createDocument(resolver, parentDocUri, "image/jpeg", jpgName)
                                if (jpgUri != null) {
                                    resolver.openOutputStream(jpgUri, "w")?.use { jOut ->
                                        jOut.write(coverBytes)
                                        jOut.flush()
                                    }
                                    existingFiles[jpgName] = DocumentsContract.getDocumentId(jpgUri)
                                    coversSavedCount++
                                }
                            }
                        }
                    }

                    if (mode == Mp3ExportMode.MOVE) {
                        if (src.delete()) {
                            movedCount++
                        }
                    }
                    succeeded++
                } finally {
                    tempMp3?.delete()
                    tempCover?.delete()
                }
            } catch (e: Exception) {
                failed++
                errors.add("${item.displayTitle}: ${e.message ?: "שגיאה"}")
            }
        }

        val summary = buildString {
            append("$succeeded ")
            append(if (mode == Mp3ExportMode.MOVE) "הועברו" else "הועתקו")
            if (transcodedCount > 0) append(" • $transcodedCount הומרו ל-MP3 (${quality.shortLabel})")
            if (m4aTaggedCount > 0) append(" • $m4aTaggedCount נשמרו כ-M4A עם תגיות")
            if (embeddedCoversCount > 0) append(" • $embeddedCoversCount עם תמונת שיר")
            if (coversSavedCount > 0) append(" • $coversSavedCount JPG")
            if (skipped > 0) append(" • $skipped דולגו")
            if (failed > 0) append(" • $failed שגיאות")
            if (ffmpegMissingWarn && transcodedCount == 0) {
                append(" ($lastFfmpegDiagnostic)")
            }
        }

        _progress.value = Mp3ExportProgressState(
            isRunning = false,
            completed = items.size,
            total = items.size,
            currentTitle = "",
            lastSummary = summary
        )

        Mp3ExportBatchResult(
            succeeded = succeeded,
            skipped = skipped,
            failed = failed,
            transcodedCount = transcodedCount,
            movedCount = movedCount,
            coversSavedCount = coversSavedCount,
            embeddedCoversCount = embeddedCoversCount,
            m4aTaggedCount = m4aTaggedCount,
            errors = errors
        )
    }

    private fun readAudioBitrateKbps(file: File): Int {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(file.absolutePath)
            val bps = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
            bps / 1000
        } catch (_: Throwable) {
            0
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * טוען וממיר תמונת שיר ל-Baseline JPEG נקי (מקסימום 640px) כדי שכל נגן ומנהל קבצים באנדרואיד יציג אותה!
     */
    private fun loadCoverArtBytes(audioFile: File, artworkUrl: String, trackId: String?, fallbackTitle: String = "", fallbackArtist: String = ""): ByteArray? {
        fun normalizeToJpeg(raw: ByteArray): ByteArray? {
            if (raw.size < 512) return null
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: return null
            return try {
                val maxSide = 640
                val scaled = if (bmp.width > maxSide || bmp.height > maxSide) {
                    val ratio = maxSide.toFloat() / max(bmp.width, bmp.height).toFloat()
                    val w = (bmp.width * ratio).roundToInt().coerceAtLeast(1)
                    val h = (bmp.height * ratio).roundToInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(bmp, w, h, true)
                } else bmp
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
                if (scaled !== bmp) scaled.recycle()
                out.toByteArray().takeIf { it.size in 512..(900 * 1024) }
            } finally {
                bmp.recycle()
            }
        }

        // 1. תמונה מוטמעת בקובץ האודיו עצמו
        val mmr = MediaMetadataRetriever()
        val embedded = try {
            mmr.setDataSource(audioFile.absolutePath)
            mmr.embeddedPicture
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
        if (embedded != null) {
            normalizeToJpeg(embedded)?.let { return it }
        }

        fun downloadImageWithRedirects(startUrl: String): ByteArray? {
            var currentUrl = startUrl
            for (hop in 0..3) {
                val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    setRequestProperty("Accept", "image/*,*/*;q=0.8")
                }
                try {
                    val code = conn.responseCode
                    if (code in 301..308) {
                        val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                        if (loc.isBlank()) return null
                        currentUrl = if (loc.startsWith("http")) loc else URL(URL(currentUrl), loc).toString()
                        continue
                    }
                    if (code != 200) return null
                    val rawBytes = conn.inputStream.use { it.readBytes() }
                    return normalizeToJpeg(rawBytes)
                } finally {
                    conn.disconnect()
                }
            }
            return null
        }

        // 2. תמונה מקומית אם קיימת
        if (artworkUrl.startsWith("/") || artworkUrl.startsWith("file://")) {
            val localImg = File(artworkUrl.removePrefix("file://"))
            if (localImg.exists() && localImg.isFile) {
                runCatching { normalizeToJpeg(localImg.readBytes()) }.getOrNull()?.let { return it }
            }
        }

        val cleanYtId = trackId?.let { id ->
            val stripped = id.removePrefix("yt_").removePrefix("youtube_").removePrefix("online_")
            if (YT_ID_REGEX.matches(stripped)) stripped else null
        }
        val urlsToTry = buildList {
            if (artworkUrl.startsWith("http")) add(artworkUrl)
            if (cleanYtId != null) {
                add("https://i.ytimg.com/vi/$cleanYtId/hqdefault.jpg")
                add("https://i.ytimg.com/vi/$cleanYtId/sddefault.jpg")
                add("https://i.ytimg.com/vi/$cleanYtId/mqdefault.jpg")
            }
        }.distinct()

        for (u in urlsToTry) {
            runCatching { downloadImageWithRedirects(u) }.getOrNull()?.let { return it }
        }

        // 3. גיבוי iTunes Search API (ללא מפתח) להורדת עטיפת אלבום רשמית 600x600 כשהקישור חסר!
        val queryStr = listOf(fallbackArtist, fallbackTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (queryStr.length >= 2) {
            val itunesArtUrl = runCatching {
                val enc = URLEncoder.encode(queryStr, "UTF-8")
                val conn = (URL("https://itunes.apple.com/search?term=$enc&entity=song&limit=1").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4500
                    readTimeout = 4500
                    requestMethod = "GET"
                }
                try {
                    if (conn.responseCode != 200) return@runCatching null
                    val txt = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val arr = JSONObject(txt).optJSONArray("results") ?: return@runCatching null
                    if (arr.length() == 0) return@runCatching null
                    val u100 = arr.getJSONObject(0).optString("artworkUrl100", "").trim()
                    if (u100.isBlank()) null else u100.replace("100x100bb", "600x600bb")
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (itunesArtUrl != null) {
                runCatching { downloadImageWithRedirects(itunesArtUrl) }.getOrNull()?.let { return it }
            }
        }
        return null
    }

    private fun resolveFileForTrackId(context: Context, engine: OfflineDownloadEngine, trackId: String): File? {
        val candidateMethods = listOf("getOfflineFile", "getAudioFile", "getLocalFile", "getTrackFile", "findOfflineFile", "fileFor")
        for (methodName in candidateMethods) {
            val res = runCatching {
                val m = engine.javaClass.methods.firstOrNull {
                    it.name == methodName && it.parameterTypes.size == 1 && it.parameterTypes[0] == String::class.java
                } ?: return@runCatching null
                when (val v = m.invoke(engine, trackId)) {
                    is File -> v
                    is String -> File(v)
                    else -> null
                }
            }.getOrNull()
            if (res != null && res.exists() && res.isFile && res.length() > 16_384L && !isBlockedInternalAudioFile(res)) {
                return res
            }
        }

        val roots = listOfNotNull(
            context.filesDir,
            context.getExternalFilesDir(null),
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC),
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        ).distinctBy { it.absolutePath }

        val cleanId = trackId.trim()
        for (root in roots) {
            if (!root.exists()) continue
            val match = root.walkTopDown()
                .onEnter { dir -> dir.name.lowercase() !in SKIP_DIR_NAMES }
                .filter { f ->
                    f.isFile &&
                        f.length() > 16_384L &&
                        f.extension.lowercase() in AUDIO_EXTS &&
                        !isBlockedInternalAudioFile(f) &&
                        (f.nameWithoutExtension.equals(cleanId, ignoreCase = true) ||
                            (cleanId.length >= 6 && f.nameWithoutExtension.contains(cleanId, ignoreCase = true)))
                }
                .maxByOrNull { it.length() }
            if (match != null) return match
        }
        return null
    }

    private fun queryExistingFilesInFolder(context: Context, treeUri: Uri, parentDocId: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (idIdx >= 0 && nameIdx >= 0) {
                        val docId = cursor.getString(idIdx)
                        val name = cursor.getString(nameIdx)
                        if (!name.isNullOrBlank() && !docId.isNullOrBlank()) {
                            map[name] = docId
                        }
                    }
                }
            }
        }
        return map
    }

    private fun resolveFileName(existingNames: Set<String>, baseName: String, ext: String, policy: Mp3ConflictPolicy): String? {
        val candidate = "$baseName.$ext"
        if (candidate !in existingNames) return candidate
        return when (policy) {
            Mp3ConflictPolicy.SKIP -> null
            Mp3ConflictPolicy.OVERWRITE -> candidate
            Mp3ConflictPolicy.RENAME -> {
                var i = 1
                while (i < 999) {
                    val alt = "$baseName ($i).$ext"
                    if (alt !in existingNames) return alt
                    i++
                }
                "${baseName}_${System.currentTimeMillis()}.$ext"
            }
        }
    }

    private fun buildSafeBaseName(item: DiscoveredOfflineFile, includeArtist: Boolean = false): String {
        val cleanTitle = item.displayTitle
            .replace(Regex("""\.media$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val cleanArtist = item.artist.trim()
        val raw = if (includeArtist && cleanArtist.isNotBlank() && !cleanTitle.contains(cleanArtist, ignoreCase = true)) {
            "$cleanArtist - $cleanTitle"
        } else {
            cleanTitle
        }
        val cleaned = raw
            .replace(Regex("""[\\/:*?"<>|\r\n\t]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '.', '_')
        return cleaned.ifBlank { "sonify_audio_${System.currentTimeMillis()}" }.take(120)
    }

    private fun isLikelyMp3(file: File): Boolean {
        if (!file.exists() || file.length() < 4) return false
        val header = ByteArray(3)
        FileInputStream(file).use { fis ->
            if (fis.read(header) < 3) return false
        }
        val isId3 = header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()
        val isSync = (header[0].toInt() and 0xFF) == 0xFF && ((header[1].toInt() and 0xE0) == 0xE0)
        return isId3 || isSync
    }

    private fun verifyEmbeddedCoverPresent(mp3File: File, expectCover: Boolean): Boolean {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(mp3File.absolutePath)
            val hasPic = mmr.embeddedPicture?.let { it.size > 128 } == true
            val hasTitle = !mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).isNullOrBlank()
            if (expectCover) hasPic && hasTitle else hasTitle
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun triggerMediaScanForTreeFile(context: Context, treeDocId: String, fileName: String) {
        runCatching {
            val parts = treeDocId.split(":", limit = 2)
            if (parts.size == 2 && parts[0].equals("primary", ignoreCase = true)) {
                val relDir = parts[1].trim('/')
                val baseDir = Environment.getExternalStorageDirectory()
                val fullFile = if (relDir.isBlank()) File(baseDir, fileName) else File(File(baseDir, relDir), fileName)
                MediaScannerConnection.scanFile(context.applicationContext, arrayOf(fullFile.absolutePath), null, null)
            }
        }
    }

    private fun tryTranscodeWithBundledFfmpeg(
        context: Context,
        input: File,
        outputMp3: File,
        copyAudioStream: Boolean,
        bitrateKbps: Int,
        sampleRate: Int,
        title: String,
        artist: String,
        album: String,
        coverFile: File?
    ): Boolean {
        // Android 15/16/17 (16KB page size): prefer In-Process FFmpegKit 8.1 JNI first!
        if (ConverterFfmpegRuntime.isAvailable(context) && ConverterFfmpegRuntime.isUsingInProcessJni()) {
            fun runInProcess(withCover: Boolean): Boolean {
                val args = mutableListOf("-y", "-i", input.absolutePath)
                if (withCover && coverFile != null && coverFile.exists()) {
                    args.addAll(
                        listOf(
                            "-i", coverFile.absolutePath,
                            "-map", "0:a:0",
                            "-map", "1:v:0",
                            "-c:v", "copy",
                            "-disposition:v:0", "attached_pic",
                            "-metadata:s:v", "title=Album cover",
                            "-metadata:s:v", "comment=Cover (front)"
                        )
                    )
                } else {
                    args.addAll(listOf("-map", "0:a:0", "-vn"))
                }
                if (copyAudioStream) {
                    args.addAll(listOf("-c:a", "copy", "-id3v2_version", "3", "-write_id3v1", "1"))
                } else {
                    args.addAll(
                        listOf(
                            "-c:a", "libmp3lame",
                            "-b:a", "${bitrateKbps}k",
                            "-ar", sampleRate.toString(),
                            "-id3v2_version", "3",
                            "-write_id3v1", "1"
                        )
                    )
                }
                args.addAll(listOf("-map_metadata", "-1"))
                if (title.isNotBlank()) { args.add("-metadata"); args.add("title=$title") }
                if (artist.isNotBlank()) { args.add("-metadata"); args.add("artist=$artist"); args.add("-metadata"); args.add("album_artist=$artist") }
                if (album.isNotBlank()) { args.add("-metadata"); args.add("album=$album") }
                args.add(outputMp3.absolutePath)
                val (ok, _) = ConverterFfmpegRuntime.executeWithProgress(context, args, 180_000L) { _, _, _ -> }
                return ok && outputMp3.exists() && outputMp3.length() > 4096L
            }
            if (coverFile != null && runInProcess(withCover = true)) return true
            if (runInProcess(withCover = false)) return true
        }

        val (ffmpegBin, extraLibDirs) = locateFfmpegBinary(context) ?: return false

        fun runFfmpeg(withCover: Boolean): Boolean {
            return runCatching {
                val cmd = mutableListOf(ffmpegBin.absolutePath, "-y", "-i", input.absolutePath)
                if (withCover && coverFile != null && coverFile.exists()) {
                    cmd.addAll(
                        listOf(
                            "-i", coverFile.absolutePath,
                            "-map", "0:a:0",
                            "-map", "1:v:0",
                            "-c:v", "copy",
                            "-disposition:v:0", "attached_pic",
                            "-metadata:s:v", "title=Album cover",
                            "-metadata:s:v", "comment=Cover (front)"
                        )
                    )
                } else {
                    cmd.addAll(listOf("-map", "0:a:0", "-vn"))
                }
                if (copyAudioStream) {
                    cmd.addAll(listOf("-c:a", "copy", "-id3v2_version", "3", "-write_id3v1", "1"))
                } else {
                    cmd.addAll(
                        listOf(
                            "-c:a", "libmp3lame",
                            "-b:a", "${bitrateKbps}k",
                            "-ar", sampleRate.toString(),
                            "-id3v2_version", "3",
                            "-write_id3v1", "1"
                        )
                    )
                }
                cmd.addAll(listOf("-map_metadata", "-1"))
                if (title.isNotBlank()) { cmd.add("-metadata"); cmd.add("title=$title") }
                if (artist.isNotBlank()) { cmd.add("-metadata"); cmd.add("artist=$artist"); cmd.add("-metadata"); cmd.add("album_artist=$artist") }
                if (album.isNotBlank()) { cmd.add("-metadata"); cmd.add("album=$album") }
                cmd.add(outputMp3.absolutePath)

                val pb = ProcessBuilder(cmd).redirectErrorStream(true)
                val env = pb.environment()
                val libPaths = (extraLibDirs + listOfNotNull(
                    context.applicationInfo.nativeLibraryDir,
                    ffmpegBin.parentFile?.absolutePath,
                    env["LD_LIBRARY_PATH"]
                )).distinct().joinToString(":")
                env["LD_LIBRARY_PATH"] = libPaths

                val proc = pb.start()
                proc.inputStream.bufferedReader().use { it.readText() }
                val code = proc.waitFor()
                code == 0 && outputMp3.exists() && outputMp3.length() > 4096L
            }.getOrDefault(false)
        }

        if (coverFile != null && runFfmpeg(withCover = true)) return true
        return runFfmpeg(withCover = false)
    }

    /**
     * מאתר את קובץ ההרצה של FFmpeg בצורה תואמת Android 10–15 (targetSdk=35):
     * מעדיף קודם את nativeLibraryDir/libffmpeg.so (מותר להרצה תחת SELinux!)
     * ומאמת בפועל עם -version לפני שימוש.
     */
    private fun locateFfmpegBinary(context: Context): Pair<File, List<String>>? {
        if (ffmpegCheckedOnce && cachedFfmpegPair != null) return cachedFfmpegPair

        var initNote = ""
        if (!ffmpegInitAttempted) {
            ffmpegInitAttempted = true
            runCatching {
                val ytCls = Class.forName("com.yausername.youtubedl_android.YoutubeDL")
                val ytInst = ytCls.getMethod("getInstance").invoke(null)
                ytCls.getMethod("init", Context::class.java).invoke(ytInst, context.applicationContext)
            }
            val ffInitRes = runCatching {
                val cls = Class.forName("com.yausername.ffmpeg.FFmpeg")
                val inst = cls.getMethod("getInstance").invoke(null)
                cls.getMethod("init", Context::class.java).invoke(inst, context.applicationContext)
            }
            if (ffInitRes.isFailure) {
                val ex = ffInitRes.exceptionOrNull()
                initNote = if (ex is ClassNotFoundException) "חסרה תלות youtubedl-android:ffmpeg ב-build.gradle.kts"
                else "שגיאת אתחול FFmpeg: ${ex?.javaClass?.simpleName}"
            }
        }

        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val unpackDirs = listOfNotNull(
            File(context.noBackupFilesDir, "youtubedl-android"),
            File(context.filesDir, "youtubedl-android")
        ).filter { it.exists() }

        val libDirs = mutableListOf<String>()
        val candidates = mutableListOf<File>()

        if (nativeDir.exists()) {
            libDirs.add(nativeDir.absolutePath)
            nativeDir.listFiles()?.forEach { f ->
                val n = f.name.lowercase()
                if (f.isFile && n.contains("ffmpeg") && !n.endsWith(".zip.so")) {
                    candidates.add(f)
                }
            }
        }

        for (dir in unpackDirs) {
            dir.walkTopDown().maxDepth(7).forEach { f ->
                if (f.isDirectory && f.name == "lib") {
                    libDirs.add(f.absolutePath)
                } else if (f.isFile && (f.name == "ffmpeg" || (f.name.lowercase().contains("ffmpeg") && !f.name.endsWith(".zip.so")))) {
                    candidates.add(f)
                }
            }
        }

        val distinctLibs = libDirs.distinct()
        val ldPath = distinctLibs.joinToString(":")

        var lastRunErr = ""
        for (bin in candidates.distinctBy { it.absolutePath }) {
            runCatching { if (!bin.canExecute()) bin.setExecutable(true) }
            val probeRes = runCatching {
                val pb = ProcessBuilder(bin.absolutePath, "-version").redirectErrorStream(true)
                val env = pb.environment()
                env["LD_LIBRARY_PATH"] = listOfNotNull(ldPath.takeIf { it.isNotBlank() }, env["LD_LIBRARY_PATH"]).joinToString(":")
                val p = pb.start()
                val out = p.inputStream.bufferedReader().use { it.readText() }
                val code = p.waitFor()
                if (code != 0) lastRunErr = "${bin.name} exit=$code (${out.take(80)})"
                code == 0
            }
            if (probeRes.getOrDefault(false)) {
                val pair = bin to distinctLibs
                cachedFfmpegPair = pair
                ffmpegCheckedOnce = true
                lastFfmpegDiagnostic = "פעיל (${bin.name})"
                return pair
            } else if (probeRes.isFailure) {
                lastRunErr = "${bin.name}: ${probeRes.exceptionOrNull()?.message?.take(60)}"
            }
        }

        ffmpegCheckedOnce = true
        lastFfmpegDiagnostic = when {
            initNote.isNotBlank() -> initNote
            candidates.isEmpty() -> "לא נמצא קובץ FFmpeg ב-APK (ודא youtubedl-android:ffmpeg ב-build.gradle.kts)"
            lastRunErr.isNotBlank() -> lastRunErr
            else -> "FFmpeg לא זמין"
        }
        return null
    }

    private fun writeAudioWithCleanId3(
        sourceFile: File,
        output: OutputStream,
        title: String,
        artist: String,
        album: String,
        coverBytes: ByteArray?,
        injectFreshId3: Boolean
    ): Long {
        var written = 0L
        FileInputStream(sourceFile).use { input ->
            if (injectFreshId3) {
                val head10 = ByteArray(10)
                val n10 = input.read(head10)
                val hasOldId3 = n10 == 10 &&
                    head10[0] == 'I'.code.toByte() &&
                    head10[1] == 'D'.code.toByte() &&
                    head10[2] == '3'.code.toByte()

                val freshId3 = buildId3v23Header(
                    title = title,
                    artist = artist,
                    album = album,
                    coverJpeg = coverBytes
                )
                if (freshId3.size > 10) {
                    output.write(freshId3)
                    written += freshId3.size
                }

                if (hasOldId3) {
                    val oldTagSize = ((head10[6].toInt() and 0x7F) shl 21) or
                        ((head10[7].toInt() and 0x7F) shl 14) or
                        ((head10[8].toInt() and 0x7F) shl 7) or
                        (head10[9].toInt() and 0x7F)
                    val hasFooter = (head10[5].toInt() and 0x10) != 0
                    var remainingSkip = oldTagSize.toLong() + if (hasFooter) 10L else 0L
                    while (remainingSkip > 0L) {
                        val skippedNow = input.skip(remainingSkip)
                        if (skippedNow <= 0L) break
                        remainingSkip -= skippedNow
                    }
                } else if (n10 > 0) {
                    output.write(head10, 0, n10)
                    written += n10
                }
            }

            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                output.write(buf, 0, n)
                written += n
            }
            output.flush()
        }
        return written
    }

    private fun buildId3v23Header(
        title: String,
        artist: String,
        album: String,
        coverJpeg: ByteArray?
    ): ByteArray {
        val frames = ByteArrayOutputStream()

        fun writeFrameHeader(id: String, payloadSize: Int) {
            frames.write(id.toByteArray(StandardCharsets.US_ASCII))
            frames.write((payloadSize ushr 24) and 0xFF)
            frames.write((payloadSize ushr 16) and 0xFF)
            frames.write((payloadSize ushr 8) and 0xFF)
            frames.write(payloadSize and 0xFF)
            frames.write(0x00)
            frames.write(0x00)
        }

        fun writeTextFrame(id: String, text: String) {
            if (text.isBlank()) return
            val encoded = text.toByteArray(StandardCharsets.UTF_16LE)
            val payloadSize = 1 + 2 + encoded.size + 2
            writeFrameHeader(id, payloadSize)
            frames.write(0x01)
            frames.write(0xFF)
            frames.write(0xFE)
            frames.write(encoded)
            frames.write(0x00)
            frames.write(0x00)
        }

        writeTextFrame("TIT2", title)
        writeTextFrame("TPE1", artist)
        writeTextFrame("TPE2", artist)
        writeTextFrame("TALB", album)

        if (coverJpeg != null && coverJpeg.size > 128) {
            val mime = "image/jpeg".toByteArray(StandardCharsets.ISO_8859_1)
            val payloadSize = 1 + mime.size + 1 + 1 + 1 + coverJpeg.size
            writeFrameHeader("APIC", payloadSize)
            frames.write(0x00) // ISO-8859-1 description encoding
            frames.write(mime)
            frames.write(0x00) // MIME null terminator
            frames.write(0x03) // Front Cover
            frames.write(0x00) // Empty description null terminator
            frames.write(coverJpeg)
        }

        val body = frames.toByteArray()
        val size = body.size
        val header = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(),
            0x03, 0x00, 0x00,
            ((size ushr 21) and 0x7F).toByte(),
            ((size ushr 14) and 0x7F).toByte(),
            ((size ushr 7) and 0x7F).toByte(),
            (size and 0x7F).toByte()
        )
        return header + body
    }
}

// =========================================================================
// 4. טיימר שינה חכם (Smart Sleep Timer) עם Fade-Out הדרגתי + סוף השיר
// =========================================================================

data class SonifySleepTimerState(
    val active: Boolean = false,
    val stopAtEndOfTrack: Boolean = false,
    val remainingSec: Int = 0
)

object SonifySmartSleepTimer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(SonifySleepTimerState())
    val state: StateFlow<SonifySleepTimerState> = _state.asStateFlow()

    private var job: Job? = null
    private var initialVolumeBeforeFade: Int? = null

    fun startMinutes(context: Context, minutes: Int) {
        cancel(context)
        val total = (minutes * 60).coerceAtLeast(30)
        val appCtx = context.applicationContext
        _state.value = SonifySleepTimerState(active = true, stopAtEndOfTrack = false, remainingSec = total)

        job = scope.launch {
            val am = appCtx.getSystemService(AudioManager::class.java)
            var left = total
            val fadeWindow = 10
            while (left > 0) {
                _state.value = SonifySleepTimerState(active = true, stopAtEndOfTrack = false, remainingSec = left)
                if (left <= fadeWindow && am != null) {
                    if (initialVolumeBeforeFade == null) {
                        initialVolumeBeforeFade = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    }
                    val startVol = initialVolumeBeforeFade ?: 0
                    if (startVol > 0) {
                        val stepped = ((startVol * left) / fadeWindow).coerceAtLeast(0)
                        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, stepped, 0) }
                    }
                }
                delay(1000L)
                left--
            }
            dispatchMediaPause(appCtx)
            delay(350L)
            restoreVolumeIfFaded(appCtx)
            _state.value = SonifySleepTimerState()
        }
    }

    fun startEndOfTrack(context: Context) {
        cancel(context)
        _state.value = SonifySleepTimerState(active = true, stopAtEndOfTrack = true, remainingSec = 0)
    }

    fun onTrackChanged(context: Context) {
        if (_state.value.active && _state.value.stopAtEndOfTrack) {
            dispatchMediaPause(context.applicationContext)
            cancel(context)
        }
    }

    fun cancel(context: Context) {
        job?.cancel()
        job = null
        restoreVolumeIfFaded(context.applicationContext)
        _state.value = SonifySleepTimerState()
    }

    private fun restoreVolumeIfFaded(context: Context) {
        val saved = initialVolumeBeforeFade ?: return
        initialVolumeBeforeFade = null
        val am = context.getSystemService(AudioManager::class.java) ?: return
        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, saved, 0) }
    }
}

internal fun dispatchMediaPause(context: Context) {
    val am = context.getSystemService(AudioManager::class.java) ?: return
    runCatching {
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
    }
}

internal fun dispatchMediaPlayPause(context: Context) {
    val am = context.getSystemService(AudioManager::class.java) ?: return
    runCatching {
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
    }
}

// =========================================================================
// 5. דוקטור אחסון ומטמון (Offline Storage & Cache Cleaner)
// =========================================================================

data class SonifyStorageReport(
    val offlineAudioCount: Int,
    val offlineAudioBytes: Long,
    val cacheBytes: Long,
    val corruptedCount: Int
)

object SonifyStorageDoctor {
    suspend fun scan(context: Context, engine: OfflineDownloadEngine, uiState: UiState? = null): SonifyStorageReport = withContext(Dispatchers.IO) {
        val offline = SonifyMp3FolderExporter.discoverOfflineDownloads(
            context = context,
            engine = engine,
            uiState = uiState,
            allowNetworkMetadataLookup = false
        )
        val offlineBytes = offline.sumOf { it.file.length() }
        val cacheBytes = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val offlineIds = runCatching { engine.getOfflineTrackIds() }.getOrDefault(emptySet())
        val corrupted = if (offlineIds.isEmpty()) 0 else {
            listOfNotNull(context.filesDir, context.getExternalFilesDir(null))
                .flatMap { root ->
                    root.walkTopDown()
                        .filter { f ->
                            f.isFile &&
                                f.length() in 0L..4095L &&
                                f.nameWithoutExtension in offlineIds
                        }
                        .toList()
                }
                .size
        }
        SonifyStorageReport(
            offlineAudioCount = offline.size,
            offlineAudioBytes = offlineBytes,
            cacheBytes = cacheBytes,
            corruptedCount = corrupted
        )
    }

    suspend fun clearCache(context: Context): Long = withContext(Dispatchers.IO) {
        var freed = 0L
        context.cacheDir.walkTopDown().filter { it.isFile }.forEach { f ->
            val len = f.length()
            if (f.delete()) freed += len
        }
        freed
    }

    suspend fun deleteCorruptedAudio(context: Context, engine: OfflineDownloadEngine): Int = withContext(Dispatchers.IO) {
        val offlineIds = runCatching { engine.getOfflineTrackIds() }.getOrDefault(emptySet())
        if (offlineIds.isEmpty()) return@withContext 0
        var deleted = 0
        listOfNotNull(context.filesDir, context.getExternalFilesDir(null)).forEach { root ->
            root.walkTopDown()
                .filter { f -> f.isFile && f.length() in 0L..4095L && f.nameWithoutExtension in offlineIds }
                .forEach { f -> if (f.delete()) deleted++ }
        }
        deleted
    }

    fun formatSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb < 1.0) "${bytes / 1024} KB" else String.format("%.1f MB", mb)
    }
}

// =========================================================================
// 6. שומרי רקע אוטומטיים (ניתוק אוזניות, הגנת ווליום, ניעור לדילוג, טיימר סוף שיר)
// =========================================================================

@Composable
fun SonifyEssentialGuardsEffect(
    state: UiState,
    vm: AppViewModel,
    appInForeground: Boolean
) {
    val context = LocalContext.current
    val prefs by SonifyEssentialsPrefsStore.prefs.collectAsState()
    val isEn = state.strings.isEn
    val latestTrackId by rememberUpdatedState(state.currentTrack?.id)
    val latestPrefs by rememberUpdatedState(prefs)

    LaunchedEffect(Unit) {
        SonifyEssentialsPrefsStore.ensureLoaded(context)
    }

    LaunchedEffect(state.currentTrack?.id, state.currentTrack?.title) {
        state.currentTrack?.let { SonifyTrackMetadataVault.rememberTrack(context, it) }
    }

    var previousTrackId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.currentTrack?.id) {
        val cur = state.currentTrack?.id
        if (previousTrackId != null && cur != null && cur != previousTrackId) {
            SonifySmartSleepTimer.onTrackChanged(context)
        }
        previousTrackId = cur
    }

    DisposableEffect(context) {
        val am = context.getSystemService(AudioManager::class.java)
        val mainHandler = Handler(Looper.getMainLooper())

        fun isHeadphoneDevice(info: AudioDeviceInfo): Boolean {
            return info.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                info.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                info.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }

        val deviceCallback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (!latestPrefs.safeHeadphoneVolumeGuard || am == null) return
                if (addedDevices.any { isHeadphoneDevice(it) }) {
                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val safeCap = ((maxVol * latestPrefs.safeHeadphoneVolumePercent) / 100).coerceIn(1, maxVol)
                    if (curVol > safeCap) {
                        runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, safeCap, 0) }
                        vm.notifyStatus(
                            if (isEn) "Safe headphone volume applied (${latestPrefs.safeHeadphoneVolumePercent}%)"
                            else "הגנת אוזניים: הווליום הונמך לבטיחות (${latestPrefs.safeHeadphoneVolumePercent}%)"
                        )
                    }
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                if (!latestPrefs.pauseOnHeadphoneDisconnect || latestTrackId == null) return
                if (removedDevices.any { isHeadphoneDevice(it) }) {
                    dispatchMediaPause(context)
                }
            }
        }

        val noisyReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && latestPrefs.pauseOnHeadphoneDisconnect) {
                    dispatchMediaPause(context)
                }
            }
        }

        runCatching { am?.registerAudioDeviceCallback(deviceCallback, mainHandler) }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_EXPORTED
            )
        }

        onDispose {
            runCatching { am?.unregisterAudioDeviceCallback(deviceCallback) }
            runCatching { context.unregisterReceiver(noisyReceiver) }
        }
    }

    DisposableEffect(context, prefs.shakeToSkipEnabled, appInForeground) {
        if (!prefs.shakeToSkipEnabled || !appInForeground) {
            return@DisposableEffect onDispose {}
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || accel == null) return@DisposableEffect onDispose {}

        var lastShakeMs = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (latestTrackId == null) return
                val x = event.values[0] / SensorManager.GRAVITY_EARTH
                val y = event.values[1] / SensorManager.GRAVITY_EARTH
                val z = event.values[2] / SensorManager.GRAVITY_EARTH
                val gForce = sqrt(x * x + y * y + z * z)
                val threshold = 2.35f * latestPrefs.shakeSensitivity.coerceIn(0.6f, 1.6f)
                val now = System.currentTimeMillis()
                if (gForce > threshold && (now - lastShakeMs) > 1500L) {
                    lastShakeMs = now
                    vm.skipNext()
                    vm.notifyStatus(if (isEn) "Skipped track (Shake)" else "שיר הבא (ניעור)")
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        runCatching { sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI) }
        onDispose { runCatching { sm.unregisterListener(listener) } }
    }
}

// =========================================================================
// 7. גלולת טיימר + לשונית צד דקה וניתנת לגרירה (לא נלחצת בטעות!) + כפתור להטמעה
// =========================================================================

@Composable
fun SonifySleepTimerFloatingPill(
    isEn: Boolean,
    modifier: Modifier = Modifier
) {
    val sleepState by SonifySmartSleepTimer.state.collectAsState()
    if (!sleepState.active) return

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .clickable { SonifyEssentialsBridge.openHub() },
        shape = RoundedCornerShape(50),
        color = lgSurfaceBg().copy(alpha = 0.94f),
        tonalElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Bedtime,
                contentDescription = null,
                tint = lgAccent(),
                modifier = Modifier.size(16.dp)
            )
            val txt = if (sleepState.stopAtEndOfTrack) {
                if (isEn) "Sleep: End of track" else "שינה: בסוף השיר"
            } else {
                val m = sleepState.remainingSec / 60
                val s = sleepState.remainingSec % 60
                String.format("%02d:%02d", m, s)
            }
            Text(text = txt, color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * לשונית צד קומפקטית וצמודה לקצה המסך (כמו Edge Panel) — ניתנת לגרירה למעלה/למטה!
 * יושבת הרחק מאזור הגלילה והנגן המוקטן כדי שלעולם לא תילחץ בטעות.
 */
@Composable
fun SonifyEdgeDockedMp3Tab(
    isSettingsScreen: Boolean,
    isEn: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs by SonifyEssentialsPrefsStore.prefs.collectAsState()

    if (!isSettingsScreen && prefs.quickButtonMode == QuickToolsButtonMode.SETTINGS_ONLY) {
        return
    }

    if (isSettingsScreen) {
        // במסך הגדרות: כפתור עליון נקי ומסודר שלא מכסה כלום
        Surface(
            modifier = modifier
                .clip(RoundedCornerShape(50))
                .clickable { SonifyEssentialsBridge.openHub() },
            shape = RoundedCornerShape(50),
            color = lgSurfaceBg().copy(alpha = 0.92f),
            shadowElevation = 4.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DriveFileMove,
                    contentDescription = null,
                    tint = lgAccent(),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isEn) "MP3" else "MP3",
                    color = SpotifyWhite,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        return
    }

    // במסך הספרייה: לשונית צד דקה וצמודה למסגרת המסך שניתנת לגרירה אנכית לכל גובה שנוח לך
    val density = LocalDensity.current
    val screenHeightPx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }.coerceAtLeast(600f)
    var yFraction by remember(prefs.edgeTabTopFraction) { mutableFloatStateOf(prefs.edgeTabTopFraction.coerceIn(0.16f, 0.72f)) }
    val offsetYPx = (screenHeightPx * yFraction).roundToInt()

    // פינה עגולה בצד הפנימי וישרה בצד הצמוד למסגרת (End = קצה שמאל בעברית, קצה ימין באנגלית)
    val tabShape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp, topEnd = 0.dp, bottomEnd = 0.dp)

    Surface(
        modifier = modifier
            .offset { IntOffset(0, offsetYPx) }
            .clip(tabShape)
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.16f),
                shape = tabShape
            )
            .pointerInput(screenHeightPx) {
                detectVerticalDragGestures(
                    onDragEnd = {
                        SonifyEssentialsPrefsStore.update(context) { it.copy(edgeTabTopFraction = yFraction) }
                    }
                ) { change, dragAmount ->
                    change.consume()
                    yFraction = (yFraction + (dragAmount / screenHeightPx)).coerceIn(0.16f, 0.72f)
                }
            }
            .clickable { SonifyEssentialsBridge.openHub() },
        shape = tabShape,
        color = Color(0xFF161D2A).copy(alpha = 0.86f),
        shadowElevation = 4.dp
    ) {
        Column(
            modifier = Modifier.padding(start = 7.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.DriveFileMove,
                contentDescription = if (isEn) "MP3 & Tools" else "MP3 וכלים",
                tint = lgAccent(),
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "MP3",
                color = SpotifyWhite.copy(alpha = 0.88f),
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * שורה מוכנה לשילוב של שורה אחת בתוך TrackOptionsBottomSheet (תפריט 3 הנקודות של כל שיר):
 * SonifyTrackOptionSaveMp3Row(track = track, state = state, vm = vm, onDismiss = { ... })
 */
@Composable
fun SonifyTrackOptionSaveMp3Row(
    track: Track,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit = {}
) {
    val context = LocalContext.current
    val isEn = state.strings.isEn
    val isDownloaded = remember(track.id) {
        runCatching { track.id in OfflineDownloadCoordinator.getEngine(context).getOfflineTrackIds() }.getOrDefault(false)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                SonifyTrackMetadataVault.rememberTrack(context, track)
                onDismiss()
                SonifyEssentialsBridge.openSingleTrackExport(track)
            }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.DriveFileMove,
            contentDescription = null,
            tint = lgAccent(),
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (isDownloaded) {
                    if (isEn) "Save MP3 to Device Folder..." else "שמור כ-MP3 בתיקייה במכשיר..."
                } else {
                    if (isEn) "Download & Save MP3 to Folder..." else "הורד ושמור כ-MP3 בתיקייה במכשיר..."
                },
                color = SpotifyWhite,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = if (isDownloaded) {
                    if (isEn) "Choose folder, quality (128k–320k) & cover art" else "בחירת תיקייה, איכות ייצוא ותמונת שיר"
                } else {
                    if (isEn) "Downloads audio and saves directly as MP3" else "מוריד את השיר ושומר אותו אוטומטית כ-MP3 בתיקייה שתבחר"
                },
                color = SpotifySubtle,
                fontSize = 12.sp
            )
        }
    }
}

// =========================================================================
// 7B. חלון ייצוא / הורדה ושמירה לתיקייה עבור שיר בודד (מתפריט 3 הנקודות או מההורדות!)
// =========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SonifySingleTrackExportSheet(
    target: SingleExportTarget,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEn = state.strings.isEn
    val prefs by SonifyEssentialsPrefsStore.prefs.collectAsState()
    val exportProgress by SonifyMp3FolderExporter.progress.collectAsState()

    var downloadedItem by remember(target.trackId) { mutableStateOf(target.existingFile) }
    var checkingOffline by remember(target.trackId) { mutableStateOf(target.existingFile == null) }
    var targetUri by remember { mutableStateOf(SonifyMp3FolderExporter.getSavedTargetFolderUri(context)) }
    var selectedQuality by remember { mutableStateOf(prefs.exportQuality) }
    var selectedMode by remember { mutableStateOf(prefs.exportMode) }
    var embedId3 by remember { mutableStateOf(prefs.embedId3Tags) }
    var embedCover by remember { mutableStateOf(prefs.embedCoverArt) }
    var separateCoverJpg by remember { mutableStateOf(prefs.exportSeparateCoverJpg) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(target.trackId) {
        if (target.existingFile != null) {
            downloadedItem = target.existingFile
            checkingOffline = false
        } else {
            checkingOffline = true
            val engine = OfflineDownloadCoordinator.getEngine(context)
            downloadedItem = target.originalTrack?.let { trk ->
                SonifyMp3FolderExporter.findDownloadedItemForTrack(context, engine, trk)
            }
            checkingOffline = false
        }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            SonifyMp3FolderExporter.saveTargetFolderUri(context, uri)
            targetUri = uri
            statusMsg = (if (isEn) "Folder selected: " else "תיקייה נבחרה: ") +
                SonifyMp3FolderExporter.getReadableFolderName(uri, isEn)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141820),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(modifier = Modifier.size(54.dp).clip(RoundedCornerShape(10.dp))) {
                    ArtworkImage(
                        url = target.artworkUrl,
                        contentDescription = target.title,
                        modifier = Modifier.fillMaxSize(),
                        trackId = target.trackId,
                        targetSizePx = 180
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = target.title,
                        color = SpotifyWhite,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (target.artist.isNotBlank()) {
                        Text(
                            text = target.artist,
                            color = SpotifySubtle,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = when {
                            checkingOffline -> if (isEn) "Checking downloads..." else "בודק סטטוס הורדה..."
                            downloadedItem != null -> if (isEn) "Ready in offline downloads" else "קיים בהורדות — מוכן לייצוא מיידי"
                            else -> if (isEn) "Will download & save directly as MP3" else "יירד ויישמר אוטומטית כ-MP3 בתיקייה"
                        },
                        color = lgAccent(),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = SpotifySubtle)
                }
            }

            // תיקיית יעד
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2330)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = (if (isEn) "Save to folder: " else "שמירה בתיקייה: ") +
                            SonifyMp3FolderExporter.getReadableFolderName(targetUri, isEn),
                        color = SpotifyWhite,
                        fontSize = 13.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { folderPicker.launch(targetUri) }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (targetUri == null) (if (isEn) "Choose Folder" else "בחר תיקייה") else (if (isEn) "Change Folder" else "שנה תיקייה"))
                        }
                        if (downloadedItem != null) {
                            FilterChip(
                                selected = selectedMode == Mp3ExportMode.COPY,
                                onClick = { selectedMode = Mp3ExportMode.COPY },
                                label = { Text(if (isEn) "Copy" else "העתקה") }
                            )
                            FilterChip(
                                selected = selectedMode == Mp3ExportMode.MOVE,
                                onClick = { selectedMode = Mp3ExportMode.MOVE },
                                label = { Text(if (isEn) "Move" else "העברה") }
                            )
                        }
                    }
                }
            }

            // שליטה באיכות הייצוא
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (isEn) "MP3 Export Quality (${selectedQuality.labelEn}):" else "איכות ייצוא MP3 (${selectedQuality.labelHe}):",
                    color = SpotifyWhite,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (isEn) "Note: Raising bitrate above the source (e.g. 160k -> 320k) adds no audio detail; 'Auto' matches source cleanly."
                    else "לתשומת לבך: העלאת איכות מעל המקור (למשל 160k -> 320k) לא משפרת סאונד; 'אוטומטי' משמר את המקור בלי לנפח סתם.",
                    color = SpotifySubtle,
                    fontSize = 11.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Mp3ExportQuality.entries.forEach { q ->
                        FilterChip(
                            selected = selectedQuality == q,
                            onClick = {
                                selectedQuality = q
                                SonifyEssentialsPrefsStore.update(context) { it.copy(exportQuality = q) }
                            },
                            label = { Text(q.shortLabel, fontSize = 12.sp) }
                        )
                    }
                }
            }

            // אפשרויות תמונת שיר ופרטי ID3
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEn) "Include song cover art inside MP3" else "כלול תמונת שיר בתוך קובץ ה-MP3",
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Switch(checked = embedCover, onCheckedChange = { embedCover = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEn) "Embed song details (Title, Artist, Album)" else "הטמעת פרטי שיר (שם, אמן, אלבום)",
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Switch(checked = embedId3, onCheckedChange = { embedId3 = it })
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEn) "Also save separate cover image (.jpg)" else "שמור גם תמונת עטיפה כקובץ JPG נפרד",
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f)
                )
                Switch(checked = separateCoverJpg, onCheckedChange = { separateCoverJpg = it })
            }

            if (exportProgress.isRunning) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = lgAccent())
                Text(exportProgress.currentTitle, fontSize = 12.sp, color = SpotifySubtle)
            }

            Button(
                enabled = !checkingOffline && !exportProgress.isRunning && targetUri != null,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = Color.Black),
                onClick = {
                    val uri = targetUri ?: return@Button
                    // שמירת העדפות אחרונות
                    SonifyEssentialsPrefsStore.update(context) {
                        it.copy(
                            exportQuality = selectedQuality,
                            embedId3Tags = embedId3,
                            embedCoverArt = embedCover,
                            exportSeparateCoverJpg = separateCoverJpg
                        )
                    }
                    val existing = downloadedItem
                    if (existing != null) {
                        scope.launch {
                            val res = SonifyMp3FolderExporter.exportItemsToFolder(
                                context = context,
                                items = listOf(existing),
                                targetTreeUri = uri,
                                mode = selectedMode,
                                conflictPolicy = prefs.conflictPolicy,
                                quality = selectedQuality,
                                embedId3Tags = embedId3,
                                embedCoverArt = embedCover,
                                exportSeparateCoverJpg = separateCoverJpg
                            )
                            if (res.succeeded > 0) {
                                vm.scanLocalFilesSilently()
                                val folderLabel = SonifyMp3FolderExporter.getReadableFolderName(uri, isEn)
                                vm.notifyStatus(
                                    if (isEn) "Saved \"${target.title}\" (${selectedQuality.shortLabel} MP3) to $folderLabel"
                                    else "נשמר \"${target.title}\" (${selectedQuality.shortLabel} MP3) בתיקייה: $folderLabel"
                                )
                                onDismiss()
                            } else {
                                statusMsg = res.errors.firstOrNull() ?: (if (isEn) "Export failed" else "השמירה נכשלה")
                            }
                        }
                    } else if (target.originalTrack != null) {
                        val trk = target.originalTrack
                        SonifyTrackMetadataVault.rememberTrack(context, trk)
                        SonifyMp3FolderExporter.queueSingleTrackExportAfterDownload(
                            PendingSingleTrackExport(
                                trackId = trk.id,
                                targetTreeUri = uri,
                                mode = Mp3ExportMode.COPY,
                                conflictPolicy = prefs.conflictPolicy,
                                quality = selectedQuality,
                                embedId3Tags = embedId3,
                                embedCoverArt = embedCover,
                                exportSeparateCoverJpg = separateCoverJpg
                            )
                        )
                        OfflineDownloadCoordinator.enqueueSingle(context, trk, state.settings)
                        val folderLabel = SonifyMp3FolderExporter.getReadableFolderName(uri, isEn)
                        vm.notifyStatus(
                            if (isEn) "Downloading \"${trk.title}\" -> will save as ${selectedQuality.shortLabel} MP3 to $folderLabel"
                            else "מוריד את \"${trk.title}\" — יישמר אוטומטית כ-${selectedQuality.shortLabel} MP3 בתיקייה: $folderLabel"
                        )
                        onDismiss()
                    } else {
                        statusMsg = if (isEn) "Audio file not found" else "קובץ האודיו לא נמצא"
                    }
                }
            ) {
                val btnText = if (downloadedItem != null) {
                    val v = if (selectedMode == Mp3ExportMode.MOVE) (if (isEn) "Move" else "העבר") else (if (isEn) "Save" else "שמור")
                    if (isEn) "$v as ${selectedQuality.shortLabel} MP3 to Folder" else "$v כ-${selectedQuality.shortLabel} MP3 לתיקייה הנבחרת"
                } else {
                    if (isEn) "Download & Save as ${selectedQuality.shortLabel} MP3" else "הורד ושמור כ-${selectedQuality.shortLabel} MP3 בתיקייה"
                }
                Text(text = btnText, fontWeight = FontWeight.Bold)
            }

            statusMsg?.let { Text(text = it, color = lgAccent(), fontSize = 12.sp) }
        }
    }
}

// =========================================================================
// 8. תפריט מלא: העברת הורדות MP3 (איכות + תמונת שיר + 3 נקודות לכל שיר!) + כל הכלים
// =========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SonifyEssentialsAndExportSheet(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEn = state.strings.isEn
    val prefs by SonifyEssentialsPrefsStore.prefs.collectAsState()
    val exportProgress by SonifyMp3FolderExporter.progress.collectAsState()
    val sleepState by SonifySmartSleepTimer.state.collectAsState()

    var discoveredFiles by remember { mutableStateOf<List<DiscoveredOfflineFile>>(emptyList()) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var storageReport by remember { mutableStateOf<SonifyStorageReport?>(null) }
    var isScanning by remember { mutableStateOf(true) }
    var savedUri by remember { mutableStateOf(SonifyMp3FolderExporter.getSavedTargetFolderUri(context)) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    fun refreshOfflineAndStorage() {
        scope.launch {
            isScanning = true
            val engine = OfflineDownloadCoordinator.getEngine(context)
            val list = SonifyMp3FolderExporter.discoverOfflineDownloads(
                context = context,
                engine = engine,
                uiState = state,
                allowNetworkMetadataLookup = true
            )
            discoveredFiles = list
            selectedPaths = list.map { it.file.absolutePath }.toSet()
            storageReport = SonifyStorageDoctor.scan(context, engine, state)
            savedUri = SonifyMp3FolderExporter.getSavedTargetFolderUri(context)
            isScanning = false
        }
    }

    LaunchedEffect(Unit) { refreshOfflineAndStorage() }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            SonifyMp3FolderExporter.saveTargetFolderUri(context, uri)
            savedUri = uri
            val label = SonifyMp3FolderExporter.getReadableFolderName(uri, isEn)
            feedbackBanner = if (isEn) "Target folder set: $label" else "תיקיית היעד נשמרה: $label"
        }
    }

    val backupExportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    val json = SonifyEssentialsPrefsStore.exportToJson(context)
                    context.contentResolver.openOutputStream(uri, "w")?.use {
                        it.write(json.toByteArray(Charsets.UTF_8))
                        it.flush()
                    }
                    true
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    vm.notifyStatus(
                        if (ok) (if (isEn) "Settings backup saved!" else "הגיבוי נשמר בהצלחה!")
                        else (if (isEn) "Backup failed" else "הגיבוי נכשל")
                    )
                }
            }
        }
    }

    val backupImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    val txt = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        ?: return@runCatching false
                    SonifyEssentialsPrefsStore.importFromJson(context, txt)
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    vm.notifyStatus(
                        if (ok) (if (isEn) "Backup restored!" else "ההגדרות שוחזרו מהגיבוי!")
                        else (if (isEn) "Invalid backup file" else "קובץ גיבוי לא תקין")
                    )
                }
            }
        }
    }

    val itemsToExport = remember(discoveredFiles, selectedPaths) {
        discoveredFiles.filter { it.file.absolutePath in selectedPaths }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF141820),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isEn) "MP3 Export & Essential Tools" else "ייצוא MP3 וכלים הכרחיים",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = SpotifyWhite
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = SpotifySubtle)
                }
            }

            // כניסה ישירה לקונטרולר ה-DJ המקצועי (גם מתוך תפריט הכלים)
            SonifyCreateHubProDjButton(
                isEn = isEn,
                onClick = {
                    onDismiss()
                    SonifyProDjBridge.open(state.currentTrack)
                }
            )

            // קיצור מהיר לשיר שמתנגן כרגע (הורדה ושמירה ישירה כ-MP3!)
            state.currentTrack?.let { nowTrack ->
                if (nowTrack.source != StreamSource.LOCAL) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            SonifyEssentialsBridge.openSingleTrackExport(nowTrack)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.DownloadForOffline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isEn) "Save current song as MP3: ${nowTrack.title}" else "הורד/שמור את השיר המתנגן כ-MP3: ${nowTrack.title}",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // ---------------------------------------------------------
            // כרטיס 1: העברת / העתקת הורדות כקובצי MP3 לכל תיקייה במכשיר
            // ---------------------------------------------------------
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2330)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.DriveFileMove, contentDescription = null, tint = lgAccent())
                        Text(
                            text = if (isEn) "Move Downloads as MP3 to Any Folder" else "העברת שירים שהורדו כ-MP3 לכל תיקייה",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = SpotifyWhite
                        )
                    }

                    Text(
                        text = (if (isEn) "Target folder: " else "תיקיית יעד: ") +
                            SonifyMp3FolderExporter.getReadableFolderName(savedUri, isEn),
                        fontSize = 13.sp,
                        color = SpotifySubtle
                    )
                    var ffmpegReady by remember { mutableStateOf<Boolean?>(null) }
                    LaunchedEffect(Unit) {
                        ffmpegReady = withContext(Dispatchers.IO) { SonifyMp3FolderExporter.isFfmpegAvailableNow(context) }
                    }
                    ffmpegReady?.let { ready ->
                        Text(
                            text = if (ready) {
                                if (isEn) "MP3 Converter (FFmpeg): Active" else "מנוע המרה ל-MP3 (FFmpeg): פעיל"
                            } else {
                                if (isEn) "Direct M4A/MP3 tagger active (FFmpeg unavailable: ${SonifyMp3FolderExporter.lastFfmpegDiagnostic})"
                                else "ייצוא ישיר עם תגיות ותמונת שיר פעיל (FFmpeg לא זמין: ${SonifyMp3FolderExporter.lastFfmpegDiagnostic})"
                            },
                            fontSize = 11.sp,
                            color = if (ready) omniBeatGlassSafeColor(Color(0xFF4ADE80)) else Color(0xFFFBBF24)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { folderPickerLauncher.launch(savedUri) }) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (savedUri == null) (if (isEn) "Choose Folder" else "בחר תיקייה")
                                else (if (isEn) "Change Folder" else "שנה תיקייה")
                            )
                        }
                        FilterChip(
                            selected = prefs.exportMode == Mp3ExportMode.MOVE,
                            onClick = { SonifyEssentialsPrefsStore.update(context) { it.copy(exportMode = Mp3ExportMode.MOVE) } },
                            label = { Text(if (isEn) "Move" else "העברה") }
                        )
                        FilterChip(
                            selected = prefs.exportMode == Mp3ExportMode.COPY,
                            onClick = { SonifyEssentialsPrefsStore.update(context) { it.copy(exportMode = Mp3ExportMode.COPY) } },
                            label = { Text(if (isEn) "Copy" else "העתקה") }
                        )
                    }

                    // שליטה באיכות הייצוא (Bitrate)
                    Text(
                        text = if (isEn) "Export Quality (${prefs.exportQuality.labelEn}):"
                        else "איכות ייצוא MP3 (${prefs.exportQuality.labelHe}):",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = SpotifyWhite
                    )
                    Text(
                        text = if (isEn) "Tip: Upscaling a 160k source to 320k won't add detail; 'Auto' preserves source quality without bloat."
                        else "שים לב: מקור 160k לא משתפר ב-320k; מצב 'אוטומטי' משמר את איכות המקור בלי לנפח את הקובץ.",
                        fontSize = 11.sp,
                        color = SpotifySubtle
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Mp3ExportQuality.entries.forEach { q ->
                            FilterChip(
                                selected = prefs.exportQuality == q,
                                onClick = { SonifyEssentialsPrefsStore.update(context) { it.copy(exportQuality = q) } },
                                label = { Text(q.shortLabel, fontSize = 12.sp) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = prefs.conflictPolicy == Mp3ConflictPolicy.RENAME,
                            onClick = { SonifyEssentialsPrefsStore.update(context) { it.copy(conflictPolicy = Mp3ConflictPolicy.RENAME) } },
                            label = { Text(if (isEn) "Rename" else "שנה שם") }
                        )
                        FilterChip(
                            selected = prefs.conflictPolicy == Mp3ConflictPolicy.SKIP,
                            onClick = { SonifyEssentialsPrefsStore.update(context) { it.copy(conflictPolicy = Mp3ConflictPolicy.SKIP) } },
                            label = { Text(if (isEn) "Skip" else "דלג") }
                        )
                        FilterChip(
                            selected = prefs.conflictPolicy == Mp3ConflictPolicy.OVERWRITE,
                            onClick = { SonifyEssentialsPrefsStore.update(context) { it.copy(conflictPolicy = Mp3ConflictPolicy.OVERWRITE) } },
                            label = { Text(if (isEn) "Overwrite" else "דרוס") }
                        )
                    }

                    // רשימת השירים שבהורדות (עם כפתור 3 נקודות לייצוא אישי של כל שיר!)
                    if (!isScanning && discoveredFiles.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isEn) "Downloaded songs (${itemsToExport.size}/${discoveredFiles.size}):"
                                else "שירים שנמצאו בהורדות (${itemsToExport.size}/${discoveredFiles.size}):",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = SpotifyWhite
                            )
                            TextButton(
                                onClick = {
                                    selectedPaths = if (selectedPaths.size == discoveredFiles.size) emptySet()
                                    else discoveredFiles.map { it.file.absolutePath }.toSet()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (selectedPaths.size == discoveredFiles.size) (if (isEn) "Unselect all" else "נקה בחירה")
                                    else (if (isEn) "Select all" else "בחר הכל"),
                                    fontSize = 12.sp
                                )
                            }
                        }

                        Surface(
                            color = Color(0xFF121721),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 210.dp)
                                    .verticalScroll(rememberScrollState())
                                    .padding(vertical = 4.dp)
                            ) {
                                discoveredFiles.forEach { item ->
                                    val path = item.file.absolutePath
                                    val checked = path in selectedPaths
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                selectedPaths = if (checked) selectedPaths - path else selectedPaths + path
                                            }
                                            .padding(start = 8.dp, end = 2.dp, top = 5.dp, bottom = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = { isChk ->
                                                selectedPaths = if (isChk) selectedPaths + path else selectedPaths - path
                                            },
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.displayTitle,
                                                color = SpotifyWhite,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            val sub = buildString {
                                                if (item.artist.isNotBlank()) {
                                                    append(item.artist)
                                                    append(" • ")
                                                }
                                                append(SonifyStorageDoctor.formatSize(item.file.length()))
                                                append(if (item.isAlreadyMp3) " • MP3" else " • יומר ל-MP3")
                                            }
                                            Text(
                                                text = sub,
                                                color = SpotifySubtle,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        // כפתור 3 נקודות לשמירה אישית של שיר בודד לתיקייה ואיכות ספציפית
                                        IconButton(
                                            onClick = {
                                                onDismiss()
                                                SonifyEssentialsBridge.openSingleFileExport(item)
                                            },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.MoreVert,
                                                contentDescription = if (isEn) "Export this song" else "ייצא שיר זה",
                                                tint = SpotifySubtle,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Include song cover art inside MP3" else "כלול תמונת שיר בתוך קובץ ה-MP3",
                            fontSize = 13.sp,
                            color = SpotifyWhite,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.embedCoverArt,
                            onCheckedChange = { enabled ->
                                SonifyEssentialsPrefsStore.update(context) { it.copy(embedCoverArt = enabled) }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Also save cover image as separate .jpg" else "שמור גם תמונת עטיפה כקובץ JPG נפרד",
                            fontSize = 13.sp,
                            color = SpotifyWhite,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.exportSeparateCoverJpg,
                            onCheckedChange = { enabled ->
                                SonifyEssentialsPrefsStore.update(context) { it.copy(exportSeparateCoverJpg = enabled) }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Embed ID3 tags (Title, Artist, Album)" else "הטמעת פרטי שיר (ID3 בעברית: שם, אמן, אלבום)",
                            fontSize = 13.sp,
                            color = SpotifyWhite,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.embedId3Tags,
                            onCheckedChange = { enabled ->
                                SonifyEssentialsPrefsStore.update(context) { it.copy(embedId3Tags = enabled) }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Include artist name in filename (Artist - Song)" else "כלול שם אמן בשם הקובץ (כבוי = שם השיר בלבד)",
                            fontSize = 13.sp,
                            color = SpotifyWhite,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.includeArtistInFileName,
                            onCheckedChange = { enabled ->
                                SonifyEssentialsPrefsStore.update(context) { it.copy(includeArtistInFileName = enabled) }
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Auto-save new downloads to this folder as MP3" else "שמירה אוטומטית כ-MP3 לתיקייה בכל הורדה חדשה",
                            fontSize = 13.sp,
                            color = SpotifyWhite,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.autoExportOnDownload,
                            onCheckedChange = { enabled ->
                                SonifyEssentialsPrefsStore.update(context) { it.copy(autoExportOnDownload = enabled) }
                            }
                        )
                    }

                    if (exportProgress.isRunning) {
                        LinearProgressIndicator(
                            progress = {
                                if (exportProgress.total <= 0) 0f
                                else exportProgress.completed.toFloat() / exportProgress.total.toFloat()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            color = lgAccent()
                        )
                        Text(
                            text = "${exportProgress.completed}/${exportProgress.total} • ${exportProgress.currentTitle}",
                            fontSize = 12.sp,
                            color = SpotifySubtle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        enabled = !exportProgress.isRunning && !isScanning && savedUri != null && itemsToExport.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = Color.Black),
                        onClick = {
                            val target = savedUri ?: return@Button
                            scope.launch {
                                val res = SonifyMp3FolderExporter.exportItemsToFolder(
                                    context = context,
                                    items = itemsToExport,
                                    targetTreeUri = target,
                                    mode = prefs.exportMode,
                                    conflictPolicy = prefs.conflictPolicy,
                                    quality = prefs.exportQuality,
                                    embedId3Tags = prefs.embedId3Tags,
                                    embedCoverArt = prefs.embedCoverArt,
                                    exportSeparateCoverJpg = prefs.exportSeparateCoverJpg
                                )
                                feedbackBanner = SonifyMp3FolderExporter.progress.value.lastSummary
                                if (res.succeeded > 0) {
                                    vm.scanLocalFilesSilently()
                                    refreshOfflineAndStorage()
                                }
                            }
                        }
                    ) {
                        val actionTxt = if (prefs.exportMode == Mp3ExportMode.MOVE) {
                            if (isEn) "Move" else "העבר"
                        } else {
                            if (isEn) "Copy" else "העתק"
                        }
                        Text(
                            text = if (isScanning) {
                                if (isEn) "Identifying downloaded songs..." else "מזהה שמות ופרטי שירים..."
                            } else if (isEn) {
                                "$actionTxt ${itemsToExport.size} songs (${prefs.exportQuality.shortLabel} MP3)"
                            } else {
                                "$actionTxt ${itemsToExport.size} שירים נבחרים (${prefs.exportQuality.shortLabel} MP3)"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }

                    (feedbackBanner ?: exportProgress.lastSummary)?.let { msg ->
                        Text(text = msg, fontSize = 12.sp, color = lgAccent())
                    }
                }
            }

            // ---------------------------------------------------------
            // כרטיס 2: מיקום הכפתור + מצב נהיגה + טיימר שינה Fade-Out
            // ---------------------------------------------------------
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2330)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Show draggable side edge tab in Library" else "הצג לשונית צד דקה בספרייה (ניתנת לגרירה)",
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.quickButtonMode == QuickToolsButtonMode.EDGE_TAB,
                            onCheckedChange = { on ->
                                SonifyEssentialsPrefsStore.update(context) {
                                    it.copy(quickButtonMode = if (on) QuickToolsButtonMode.EDGE_TAB else QuickToolsButtonMode.SETTINGS_ONLY)
                                }
                            }
                        )
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    Button(
                        onClick = { SonifyEssentialsBridge.openDrivingMode() },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF283447), contentColor = SpotifyWhite)
                    ) {
                        Icon(Icons.Rounded.DirectionsCar, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (isEn) "Open Driving / Car Mode (Giant Controls)" else "פתח מצב נהיגה (כפתורי ענק + AMOLED)",
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                            Text(
                                text = if (isEn) "Smart Sleep Timer (Fade-Out)" else "טיימר שינה חכם (כולל Fade-Out)",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                        }
                        if (sleepState.active) {
                            TextButton(onClick = { SonifySmartSleepTimer.cancel(context) }) {
                                Text(if (isEn) "Cancel" else "בטל", color = Color(0xFFFF6B6B))
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 45, 60).forEach { mins ->
                            AssistChip(
                                onClick = {
                                    SonifySmartSleepTimer.startMinutes(context, mins)
                                    vm.notifyStatus(if (isEn) "Sleep timer: ${mins}m" else "טיימר שינה הופעל ל-$mins דקות")
                                },
                                label = { Text(if (isEn) "${mins}m" else "$mins דק'") }
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            SonifySmartSleepTimer.startEndOfTrack(context)
                            vm.notifyStatus(if (isEn) "Will stop after current track" else "הניגון ייעצר בסיום השיר הנוכחי")
                        }
                    ) {
                        Text(if (isEn) "Stop at end of current track" else "עצור בסיום השיר הנוכחי")
                    }
                }
            }

            // ---------------------------------------------------------
            // כרטיס 3: אוזניות, הגנת אוזניים וניעור לדילוג
            // ---------------------------------------------------------
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2330)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Headphones, contentDescription = null, tint = lgAccent())
                        Text(
                            text = if (isEn) "Smart Audio & Motion Controls" else "שליטה חכמה באוזניות ותנועה",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Auto-pause when headphones/BT disconnect" else "השהיה אוטומטית בניתוק אוזניות או בלוטות'",
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.pauseOnHeadphoneDisconnect,
                            onCheckedChange = { v -> SonifyEssentialsPrefsStore.update(context) { it.copy(pauseOnHeadphoneDisconnect = v) } }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Safe volume guard on headphone connect (${prefs.safeHeadphoneVolumePercent}%)"
                            else "הגנת אוזניים בחיבור אוזניות (מקסימום ${prefs.safeHeadphoneVolumePercent}%)",
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.safeHeadphoneVolumeGuard,
                            onCheckedChange = { v -> SonifyEssentialsPrefsStore.update(context) { it.copy(safeHeadphoneVolumeGuard = v) } }
                        )
                    }

                    if (prefs.safeHeadphoneVolumeGuard) {
                        Slider(
                            value = prefs.safeHeadphoneVolumePercent.toFloat(),
                            onValueChange = { v -> SonifyEssentialsPrefsStore.update(context) { it.copy(safeHeadphoneVolumePercent = v.toInt()) } },
                            valueRange = 25f..85f
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Shake phone to skip to next track" else "ניעור הטלפון למעבר לשיר הבא",
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = prefs.shakeToSkipEnabled,
                            onCheckedChange = { v -> SonifyEssentialsPrefsStore.update(context) { it.copy(shakeToSkipEnabled = v) } }
                        )
                    }
                }
            }

            // ---------------------------------------------------------
            // כרטיס 4: ניהול אחסון, ניקוי מטמון וגיבוי הגדרות ל-JSON
            // ---------------------------------------------------------
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1C2330)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, tint = lgAccent())
                        Text(
                            text = if (isEn) "Storage Doctor & Backup" else "ניהול אחסון, ניקוי וגיבוי",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }

                    storageReport?.let { rep ->
                        Text(
                            text = if (isEn) {
                                "Offline songs: ${rep.offlineAudioCount} files (${SonifyStorageDoctor.formatSize(rep.offlineAudioBytes)}) • Cache: ${SonifyStorageDoctor.formatSize(rep.cacheBytes)}"
                            } else {
                                "שירים באופליין: ${rep.offlineAudioCount} קבצים (${SonifyStorageDoctor.formatSize(rep.offlineAudioBytes)}) • מטמון: ${SonifyStorageDoctor.formatSize(rep.cacheBytes)}"
                            },
                            fontSize = 12.5.sp,
                            color = SpotifySubtle
                        )
                        if (rep.corruptedCount > 0) {
                            Text(
                                text = if (isEn) "Found ${rep.corruptedCount} corrupted/incomplete files" else "נמצאו ${rep.corruptedCount} קבצים פגומים או חלקיים",
                                fontSize = 12.sp,
                                color = Color(0xFFFF7B7B)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch {
                                val freed = SonifyStorageDoctor.clearCache(context)
                                vm.notifyStatus(
                                    if (isEn) "Cleared ${SonifyStorageDoctor.formatSize(freed)} cache"
                                    else "נוקה מטמון: ${SonifyStorageDoctor.formatSize(freed)}"
                                )
                                refreshOfflineAndStorage()
                            }
                        }) {
                            Text(if (isEn) "Clear Cache" else "נקה מטמון")
                        }

                        if ((storageReport?.corruptedCount ?: 0) > 0) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    val engine = OfflineDownloadCoordinator.getEngine(context)
                                    val n = SonifyStorageDoctor.deleteCorruptedAudio(context, engine)
                                    vm.notifyStatus(if (isEn) "Removed $n broken files" else "נמחקו $n קבצים פגומים")
                                    refreshOfflineAndStorage()
                                }
                            }) {
                                Text(if (isEn) "Clean Broken" else "מחק פגומים")
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { backupExportLauncher.launch("sonify_tools_backup.json") }) {
                            Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isEn) "Backup JSON" else "גבה הגדרות")
                        }
                        OutlinedButton(onClick = { backupImportLauncher.launch(arrayOf("application/json")) }) {
                            Text(if (isEn) "Restore" else "שחזר גיבוי")
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 9. מסך נהיגה ענק (Driving / Car Mode Overlay — AMOLED + Keep Screen On)
// =========================================================================

@Composable
fun SonifyDrivingModeOverlay(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isEn = state.strings.isEn
    val track = state.currentTrack

    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF0A0E16), Color.Black, Color.Black)
                )
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = lgAccent(), modifier = Modifier.size(26.dp))
                Text(
                    text = if (isEn) "Driving Mode" else "מצב נהיגה",
                    color = SpotifyWhite,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            FilledTonalButton(onClick = onDismiss) {
                Icon(Icons.Rounded.Close, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (isEn) "Exit" else "יציאה")
            }
        }

        Column(
            modifier = Modifier.align(Alignment.Center).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (track != null) {
                Box(
                    modifier = Modifier.size(180.dp).clip(RoundedCornerShape(24.dp))
                ) {
                    ArtworkImage(
                        url = track.artworkUrl,
                        contentDescription = track.title,
                        modifier = Modifier.fillMaxSize(),
                        trackId = track.id,
                        targetSizePx = 420
                    )
                }
                Text(
                    text = track.title,
                    color = SpotifyWhite,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = track.artist,
                    color = SpotifySubtle,
                    fontSize = 18.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = if (isEn) "No track playing" else "אין שיר מתנגן כרגע",
                    color = SpotifySubtle,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 18.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = { vm.skipPrevious() },
                shape = CircleShape,
                color = Color(0xFF1D2430),
                modifier = Modifier.size(84.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = null, tint = SpotifyWhite, modifier = Modifier.size(46.dp))
                }
            }

            Surface(
                onClick = { dispatchMediaPlayPause(context) },
                shape = CircleShape,
                color = lgAccent(),
                modifier = Modifier.size(104.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.Black, modifier = Modifier.size(58.dp))
                }
            }

            Surface(
                onClick = { vm.skipNext() },
                shape = CircleShape,
                color = Color(0xFF1D2430),
                modifier = Modifier.size(84.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = null, tint = SpotifyWhite, modifier = Modifier.size(46.dp))
                }
            }
        }
    }
}
