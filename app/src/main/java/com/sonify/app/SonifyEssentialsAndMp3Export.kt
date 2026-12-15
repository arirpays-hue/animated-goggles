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
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.math.sqrt

// =========================================================================
// 1. גשר פתיחה מהירה מתוך MainActivity וכל מסך אחר באפליקציה
// =========================================================================

object SonifyEssentialsBridge {
    private val _showHub = MutableStateFlow(false)
    val showHub: StateFlow<Boolean> = _showHub.asStateFlow()

    private val _showDrivingMode = MutableStateFlow(false)
    val showDrivingMode: StateFlow<Boolean> = _showDrivingMode.asStateFlow()

    fun openHub() { _showHub.value = true }
    fun closeHub() { _showHub.value = false }

    fun openDrivingMode() {
        _showHub.value = false
        _showDrivingMode.value = true
    }

    fun closeDrivingMode() { _showDrivingMode.value = false }
}

// =========================================================================
// 2. הגדרות שמורות לפיצ'רים ההכרחיים ולייצוא MP3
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

data class SonifyEssentialsPrefs(
    val exportFolderUri: String? = null,
    val autoExportOnDownload: Boolean = false,
    val exportMode: Mp3ExportMode = Mp3ExportMode.COPY,
    val conflictPolicy: Mp3ConflictPolicy = Mp3ConflictPolicy.RENAME,
    val embedId3Tags: Boolean = true,
    val pauseOnHeadphoneDisconnect: Boolean = true,
    val safeHeadphoneVolumeGuard: Boolean = true,
    val safeHeadphoneVolumePercent: Int = 55,
    val shakeToSkipEnabled: Boolean = false,
    val shakeSensitivity: Float = 1.0f,
    val showFloatingToolsPill: Boolean = true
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
            embedId3Tags = sp.getBoolean("embed_id3", true),
            pauseOnHeadphoneDisconnect = sp.getBoolean("pause_bt_dc", true),
            safeHeadphoneVolumeGuard = sp.getBoolean("safe_hp_vol", true),
            safeHeadphoneVolumePercent = sp.getInt("safe_hp_pct", 55).coerceIn(20, 90),
            shakeToSkipEnabled = sp.getBoolean("shake_skip", false),
            shakeSensitivity = sp.getFloat("shake_sens", 1.0f).coerceIn(0.6f, 1.6f),
            showFloatingToolsPill = sp.getBoolean("show_pill", true)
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
            .putBoolean("embed_id3", next.embedId3Tags)
            .putBoolean("pause_bt_dc", next.pauseOnHeadphoneDisconnect)
            .putBoolean("safe_hp_vol", next.safeHeadphoneVolumeGuard)
            .putInt("safe_hp_pct", next.safeHeadphoneVolumePercent)
            .putBoolean("shake_skip", next.shakeToSkipEnabled)
            .putFloat("shake_sens", next.shakeSensitivity)
            .putBoolean("show_pill", next.showFloatingToolsPill)
            .apply()
    }

    fun exportToJson(context: Context): String {
        val p = ensureLoaded(context)
        return JSONObject().apply {
            put("version", 1)
            put("exportedAtMillis", System.currentTimeMillis())
            put("autoExportOnDownload", p.autoExportOnDownload)
            put("exportMode", p.exportMode.name)
            put("conflictPolicy", p.conflictPolicy.name)
            put("embedId3Tags", p.embedId3Tags)
            put("pauseOnHeadphoneDisconnect", p.pauseOnHeadphoneDisconnect)
            put("safeHeadphoneVolumeGuard", p.safeHeadphoneVolumeGuard)
            put("safeHeadphoneVolumePercent", p.safeHeadphoneVolumePercent)
            put("shakeToSkipEnabled", p.shakeToSkipEnabled)
            put("shakeSensitivity", p.shakeSensitivity.toDouble())
            put("showFloatingToolsPill", p.showFloatingToolsPill)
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
                    embedId3Tags = obj.optBoolean("embedId3Tags", cur.embedId3Tags),
                    pauseOnHeadphoneDisconnect = obj.optBoolean("pauseOnHeadphoneDisconnect", cur.pauseOnHeadphoneDisconnect),
                    safeHeadphoneVolumeGuard = obj.optBoolean("safeHeadphoneVolumeGuard", cur.safeHeadphoneVolumeGuard),
                    safeHeadphoneVolumePercent = obj.optInt("safeHeadphoneVolumePercent", cur.safeHeadphoneVolumePercent).coerceIn(20, 90),
                    shakeToSkipEnabled = obj.optBoolean("shakeToSkipEnabled", cur.shakeToSkipEnabled),
                    shakeSensitivity = obj.optDouble("shakeSensitivity", cur.shakeSensitivity.toDouble()).toFloat().coerceIn(0.6f, 1.6f),
                    showFloatingToolsPill = obj.optBoolean("showFloatingToolsPill", cur.showFloatingToolsPill)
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
    val album: String = "Sonify",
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
                album = "Sonify",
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
            put("album", meta.album.ifBlank { "Sonify" })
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
                album = obj.optString("album", "Sonify").trim().ifBlank { "Sonify" },
                artworkUrl = obj.optString("artworkUrl", "").trim()
            )
        }.getOrNull()
    }
}

// =========================================================================
// 3. מנוע ייצוא והעברת הורדות כ-MP3 לכל תיקייה במכשיר (SAF + FFmpeg + ID3 + עטיפה!)
//    מסנן החוצה ב-100% צלילי משחקים ורעשי רקע ומזהה את השם והאמן האמיתיים של כל שיר!
// =========================================================================

data class DiscoveredOfflineFile(
    val file: File,
    val displayTitle: String,
    val artist: String = "",
    val album: String = "Sonify",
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
    val errors: List<String>
)

object SonifyMp3FolderExporter {

    private val AUDIO_EXTS = setOf("mp3", "m4a", "opus", "webm", "ogg", "aac", "flac", "mp4")
    private val YT_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    // תיקיות פנימיות של האפליקציה/משחקים שלעולם לא ייסרקו כהורדות מוזיקה
    private val SKIP_DIR_NAMES = setOf(
        "naval_audio", "sfx", "ambient", "ambience", "game", "games", "arcade",
        "sounds", "sound_effects", "assets", "webview", "app_webview",
        "youtubedl-android", "cache", "code_cache", "shared_prefs", "databases",
        "no_backup", "coil", "image_cache", "lyrics", "covers", "thumbnails"
    )

    // קידומות קובצי אפקטים, משחקים ורעשי רקע — חסום לצמיתות מייצוא!
    private val BLOCKED_FILE_PREFIXES = listOf(
        "sfx_", "amb_", "env_", "comms_", "radio_", "bgm_", "ui_", "game_",
        "naval_", "click_", "beep_", "alarm_", "siren_", "sound_", "fx_",
        "jingle_", "chime_", "notif_", "export_tmp_", "preview_", "sample_",
        "brick_", "mine_", "sonar_", "torpedo_", "cannon_", "splash_"
    )

    private val _progress = MutableStateFlow(Mp3ExportProgressState())
    val progress: StateFlow<Mp3ExportProgressState> = _progress.asStateFlow()

    @Volatile
    private var ffmpegInitAttempted = false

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
        // קובצי WAV קטנים או קובצי אפקטים/משחקים לעולם אינם הורדות שירים מ-Sonify
        if (ext == "wav") return true
        if (BLOCKED_FILE_PREFIXES.any { lowerName.startsWith(it) }) return true
        // בדיקה אם הקובץ נמצא תחת תיקיית אפקטים/משחקים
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
     * אוסף את כל אובייקטי ה-Track הזמינים כרגע מתוך UiState ומנוע ההורדות (כולל פלייליסטים, מועדפים, היסטוריה והורדות).
     */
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
                album = "Sonify",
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
            // ניסיון מתודות שמחזירות Track/רשימת שירים במנוע ההורדות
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

    /**
     * מחפש פרטי שירים (id + title + artist + artworkUrl) בתוך קבצי ה-JSON השמורים של Sonify (לשירים שהורדו בעבר).
     */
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

        // סריקה מהירה של קבצי JSON בתיקיית האפליקציה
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

        // השלמה מתוך SharedPreferences של האפליקציה (למשל פלייליסטים/היסטוריה שנשמרים כ-JSON)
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

    /**
     * קורא תגיות מטא-דאטה קיימות ישירות מתוך קובץ האודיו באמצעות MediaMetadataRetriever.
     */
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
                    album = album.ifBlank { "Sonify" }
                )
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * שכבת גיבוי חכמה לשירים ישנים שמזוהים רק לפי מזהה יוטיוב (11 תווים):
     * מושכת שם שיר, אמן ותמונת אלבום מ-YouTube oEmbed (ללא מפתח API).
     */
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

                // פיצול חכם אם הכותרת כבר בפורמט "אמן - שם שיר"
                val (parsedArtist, parsedTitle) = splitArtistAndTitle(rawTitle, rawAuthor)
                val meta = CachedTrackMeta(
                    id = videoId,
                    title = parsedTitle,
                    artist = parsedArtist,
                    album = "Sonify",
                    artworkUrl = thumb
                )
                SonifyTrackMetadataVault.rememberMeta(context, meta)
                meta
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun splitArtistAndTitle(rawTitle: String, fallbackArtist: String): Pair<String, String> {
        val separators = listOf(" - ", " – ", " — ")
        for (sep in separators) {
            val idx = rawTitle.indexOf(sep)
            if (idx in 2..(rawTitle.length - 3)) {
                val left = rawTitle.substring(0, idx).trim()
                val right = rawTitle.substring(idx + sep.length).trim()
                if (left.isNotBlank() && right.isNotBlank()) {
                    return left to right
                }
            }
        }
        return fallbackArtist to rawTitle
    }

    /**
     * מגלה אך ורק את הורדות השירים האמיתיות של המשתמש (אפס אפקטים של משחקים או רעשי רקע!)
     * וממלא לכל שיר את השם, האמן, האלבום והעטיפה האמיתיים שלו.
     */
    suspend fun discoverOfflineDownloads(
        context: Context,
        engine: OfflineDownloadEngine? = null,
        uiState: UiState? = null,
        allowNetworkMetadataLookup: Boolean = true
    ): List<DiscoveredOfflineFile> = withContext(Dispatchers.IO) {
        val offlineIds = runCatching { engine?.getOfflineTrackIds().orEmpty() }.getOrDefault(emptySet())
        val matchedFilesById = linkedMapOf<String, File>()

        // שלב 1: איתור הקבצים ששייכים אך ורק למזהי ההורדות הרשמיים של המשתמש (offlineIds)
        if (engine != null && offlineIds.isNotEmpty()) {
            for (tid in offlineIds) {
                val f = resolveFileForTrackId(context, engine, tid)
                if (f != null && f.exists() && f.isFile && f.length() > 16_384L && !isBlockedInternalAudioFile(f)) {
                    matchedFilesById[tid] = f
                }
            }
        }

        // שלב 2 (גיבוי זהיר בלבד אם offlineIds ריק): סורק רק תיקיות הורדות ייעודיות וקבצים גדולים מ-250KB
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

        // שלב 3: איסוף מטא-דאטה מכל השכבות (UiState -> Vault -> קבצי JSON מקומיים -> תגיות בקובץ -> YouTube oEmbed)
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

            val title = resolvedMeta?.title?.takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            val artist = resolvedMeta?.artist.orEmpty()
            val album = resolvedMeta?.album?.ifBlank { "Sonify" } ?: "Sonify"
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
     * ייצוא אוטומטי לשיר בודד מיד בסיום ההורדה בתוך OfflineDownloadCoordinator.
     */
    suspend fun autoExportTrackIfConfigured(
        context: Context,
        engine: OfflineDownloadEngine,
        track: Track,
        isEn: Boolean
    ): String? = withContext(Dispatchers.IO) {
        SonifyTrackMetadataVault.rememberTrack(context, track)
        val prefs = SonifyEssentialsPrefsStore.ensureLoaded(context)
        if (!prefs.autoExportOnDownload) return@withContext null
        val targetUri = getSavedTargetFolderUri(context) ?: return@withContext null

        val file = resolveFileForTrackId(context, engine, track.id) ?: return@withContext null
        if (isBlockedInternalAudioFile(file)) return@withContext null

        val item = DiscoveredOfflineFile(
            file = file,
            displayTitle = track.title.ifBlank { track.id },
            artist = track.artist,
            album = "Sonify",
            artworkUrl = track.artworkUrl,
            matchedTrackId = track.id,
            isAlreadyMp3 = isLikelyMp3(file)
        )

        val res = exportItemsToFolder(
            context = context,
            items = listOf(item),
            targetTreeUri = targetUri,
            mode = prefs.exportMode,
            conflictPolicy = prefs.conflictPolicy,
            embedId3Tags = prefs.embedId3Tags
        )

        if (res.succeeded > 0) {
            val folderName = getReadableFolderName(targetUri, isEn)
            if (isEn) "Saved MP3 to $folderName" else "נשמר כ-MP3 בתיקייה: $folderName"
        } else {
            null
        }
    }

    /**
     * מעתיק או מעביר רשימת שירים לתיקייה שבחרת כקובצי MP3 אמיתיים עם שם תקין, תגיות ID3v2.3 ותמונת אלבום!
     */
    suspend fun exportItemsToFolder(
        context: Context,
        items: List<DiscoveredOfflineFile>,
        targetTreeUri: Uri,
        mode: Mp3ExportMode,
        conflictPolicy: Mp3ConflictPolicy,
        embedId3Tags: Boolean
    ): Mp3ExportBatchResult = withContext(Dispatchers.IO) {
        if (items.isEmpty()) {
            return@withContext Mp3ExportBatchResult(0, 0, 0, 0, 0, emptyList())
        }

        val resolver = context.contentResolver
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(targetTreeUri) }.getOrNull()
            ?: return@withContext Mp3ExportBatchResult(
                0, 0, items.size, 0, 0, listOf("לא ניתן לפתוח את תיקיית היעד. בחר תיקייה מחדש.")
            )
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(targetTreeUri, treeDocId)
        val existingFiles = queryExistingFilesInFolder(context, targetTreeUri, treeDocId).toMutableMap()

        var succeeded = 0
        var skipped = 0
        var failed = 0
        var transcodedCount = 0
        var movedCount = 0
        var ffmpegMissingWarn = false
        val errors = mutableListOf<String>()

        _progress.value = Mp3ExportProgressState(
            isRunning = true,
            completed = 0,
            total = items.size,
            currentTitle = "",
            lastSummary = null
        )

        for ((index, rawItem) in items.withIndex()) {
            // אם עדיין חסרים פרטי שיר והמזהה הוא YouTube ID — מנסה להשלים לפני הייצוא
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
                currentTitle = item.displayTitle,
                lastSummary = null
            )

            try {
                val src = item.file
                if (!src.exists() || src.length() == 0L) {
                    failed++
                    errors.add("${item.displayTitle}: קובץ המקור חסר")
                    continue
                }

                // הכנת תמונת אלבום להטמעה ב-ID3 (אם זמינה)
                val coverBytes: ByteArray? = if (embedId3Tags) {
                    loadCoverArtBytes(src, item.artworkUrl, item.matchedTrackId)
                } else null

                var tempMp3: File? = null
                var tempCover: File? = null
                val readyMp3: File = if (isLikelyMp3(src)) {
                    src
                } else {
                    val tmp = File(context.cacheDir, "export_tmp_${System.currentTimeMillis()}_$index.mp3")
                    if (coverBytes != null && coverBytes.isNotEmpty()) {
                        tempCover = File(context.cacheDir, "export_cov_${System.currentTimeMillis()}_$index.jpg").apply {
                            writeBytes(coverBytes)
                        }
                    }
                    val converted = tryTranscodeWithBundledFfmpeg(
                        context = context,
                        input = src,
                        outputMp3 = tmp,
                        title = item.displayTitle,
                        artist = item.artist,
                        album = item.album,
                        coverFile = tempCover
                    )
                    if (converted && tmp.exists() && tmp.length() > 4096L) {
                        tempMp3 = tmp
                        transcodedCount++
                        tmp
                    } else {
                        tmp.delete()
                        ffmpegMissingWarn = true
                        src
                    }
                }

                try {
                    val baseName = buildSafeBaseName(item)
                    val targetName = resolveFileName(existingFiles.keys, baseName, conflictPolicy)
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

                    val isRealMp3 = isLikelyMp3(readyMp3)
                    val createdUri = DocumentsContract.createDocument(resolver, parentDocUri, "audio/mpeg", targetName)
                        ?: throw IllegalStateException("נכשלה יצירת הקובץ $targetName בתיקיית היעד")

                    val writtenBytes = resolver.openOutputStream(createdUri, "w")?.use { out ->
                        writeAudioWithCleanId3(
                            sourceFile = readyMp3,
                            output = out,
                            item = item,
                            coverBytes = coverBytes,
                            injectFreshId3 = embedId3Tags && isRealMp3
                        )
                    } ?: throw IllegalStateException("אין הרשאת כתיבה לקובץ $targetName")

                    if (writtenBytes < 1024L) {
                        runCatching { DocumentsContract.deleteDocument(resolver, createdUri) }
                        throw IllegalStateException("הכתיבה נקטעה באמצע")
                    }

                    runCatching {
                        val createdId = DocumentsContract.getDocumentId(createdUri)
                        existingFiles[targetName] = createdId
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
            if (transcodedCount > 0) append(" ($transcodedCount הומרו ל-MP3 עם תגיות)")
            if (skipped > 0) append(" • $skipped דולגו")
            if (failed > 0) append(" • $failed שגיאות")
            if (ffmpegMissingWarn && transcodedCount == 0) {
                append(" • שים לב: להמרה מלאה מ-M4A ל-MP3 ודא ש-youtubedl-android:ffmpeg נוסף ל-build.gradle.kts")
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
            errors = errors
        )
    }

    private fun loadCoverArtBytes(audioFile: File, artworkUrl: String, trackId: String?): ByteArray? {
        // 1. ניסיון תמונה מוטמעת מתוך הקובץ עצמו
        val mmr = MediaMetadataRetriever()
        val embedded = try {
            mmr.setDataSource(audioFile.absolutePath)
            mmr.embeddedPicture?.takeIf { it.size in 512..(1024 * 1024) }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
        if (embedded != null) return embedded

        // 2. הורדת עטיפה מה-URL של השיר (או תמונת YouTube)
        val urlToTry = artworkUrl.takeIf { it.startsWith("http") }
            ?: trackId?.takeIf { YT_ID_REGEX.matches(it) }?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }
            ?: return null

        return runCatching {
            val conn = (URL(urlToTry).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4000
                requestMethod = "GET"
            }
            try {
                if (conn.responseCode != 200) return@runCatching null
                val rawBytes = conn.inputStream.use { it.readBytes() }
                if (rawBytes.size < 512) return@runCatching null
                val isJpeg = rawBytes[0] == 0xFF.toByte() && rawBytes[1] == 0xD8.toByte()
                val isPng = rawBytes[0] == 0x89.toByte() && rawBytes[1] == 0x50.toByte()
                if ((isJpeg || isPng) && rawBytes.size <= 600 * 1024) {
                    rawBytes
                } else {
                    val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return@runCatching null
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    bmp.recycle()
                    out.toByteArray().takeIf { it.size in 512..(1024 * 1024) }
                }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    /**
     * מאתר את הקובץ המדויק של trackId ספציפי (בלי לסרוק קובצי משחקים או אפקטים!).
     */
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

    private fun resolveFileName(existingNames: Set<String>, baseName: String, policy: Mp3ConflictPolicy): String? {
        val candidate = "$baseName.mp3"
        if (candidate !in existingNames) return candidate
        return when (policy) {
            Mp3ConflictPolicy.SKIP -> null
            Mp3ConflictPolicy.OVERWRITE -> candidate
            Mp3ConflictPolicy.RENAME -> {
                var i = 1
                while (i < 999) {
                    val alt = "$baseName ($i).mp3"
                    if (alt !in existingNames) return alt
                    i++
                }
                "${baseName}_${System.currentTimeMillis()}.mp3"
            }
        }
    }

    private fun buildSafeBaseName(item: DiscoveredOfflineFile): String {
        val cleanTitle = item.displayTitle.trim()
        val cleanArtist = item.artist.trim()
        val raw = if (cleanArtist.isNotBlank() && !cleanTitle.contains(cleanArtist, ignoreCase = true)) {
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

    /**
     * ממיר M4A/WEBM/OPUS ל-MP3 אמיתי (192kbps) עם תגיות ID3v2.3 ותמונת אלבום דרך FFmpeg הכלול ב-youtubedl-android.
     */
    private fun tryTranscodeWithBundledFfmpeg(
        context: Context,
        input: File,
        outputMp3: File,
        title: String,
        artist: String,
        album: String,
        coverFile: File?
    ): Boolean {
        val (ffmpegBin, extraLibDirs) = locateFfmpegBinary(context) ?: return false

        fun runFfmpeg(withCover: Boolean): Boolean {
            return runCatching {
                val cmd = mutableListOf(ffmpegBin.absolutePath, "-y", "-i", input.absolutePath)
                if (withCover && coverFile != null && coverFile.exists()) {
                    cmd.addAll(listOf("-i", coverFile.absolutePath, "-map", "0:a", "-map", "1:v", "-c:v", "copy"))
                    cmd.addAll(listOf("-metadata:s:v", "title=Album cover", "-metadata:s:v", "comment=Cover (front)"))
                } else {
                    cmd.add("-vn")
                }
                cmd.addAll(listOf("-codec:a", "libmp3lame", "-b:a", "192k", "-ar", "44100", "-id3v2_version", "3"))
                if (title.isNotBlank()) { cmd.add("-metadata"); cmd.add("title=$title") }
                if (artist.isNotBlank()) { cmd.add("-metadata"); cmd.add("artist=$artist") }
                if (album.isNotBlank()) { cmd.add("-metadata"); cmd.add("album=$album") }
                cmd.add(outputMp3.absolutePath)

                val pb = ProcessBuilder(cmd).redirectErrorStream(true)
                val env = pb.environment()
                val libPaths = (listOfNotNull(
                    context.applicationInfo.nativeLibraryDir,
                    ffmpegBin.parentFile?.absolutePath,
                    env["LD_LIBRARY_PATH"]
                ) + extraLibDirs).distinct().joinToString(":")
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

    private fun locateFfmpegBinary(context: Context): Pair<File, List<String>>? {
        if (!ffmpegInitAttempted) {
            ffmpegInitAttempted = true
            runCatching {
                val ytCls = Class.forName("com.yausername.youtubedl_android.YoutubeDL")
                val ytInst = ytCls.getMethod("getInstance").invoke(null)
                ytCls.getMethod("init", Context::class.java).invoke(ytInst, context.applicationContext)
            }
            runCatching {
                val cls = Class.forName("com.yausername.ffmpeg.FFmpeg")
                val inst = cls.getMethod("getInstance").invoke(null)
                cls.getMethod("init", Context::class.java).invoke(inst, context.applicationContext)
            }
        }

        val searchDirs = listOfNotNull(
            File(context.noBackupFilesDir, "youtubedl-android"),
            File(context.filesDir, "youtubedl-android"),
            File(context.applicationInfo.nativeLibraryDir)
        ).filter { it.exists() }

        val libDirs = mutableListOf<String>()
        var foundBin: File? = null

        for (dir in searchDirs) {
            dir.walkTopDown().maxDepth(6).forEach { f ->
                if (f.isDirectory && f.name == "lib") {
                    libDirs.add(f.absolutePath)
                } else if (f.isFile && (f.name == "ffmpeg" || f.name == "libffmpeg.so")) {
                    if (foundBin == null && (f.canExecute() || f.setExecutable(true))) {
                        foundBin = f
                    }
                }
            }
        }
        return foundBin?.let { it to libDirs.distinct() }
    }

    /**
     * כותב את קובץ ה-MP3 ליעד. אם injectFreshId3 פעיל, מחליף כל כותרת ID3v2 ישנה/חסרה
     * בכותרת ID3v2.3 מלאה (שם שיר, אמן, אלבום ותמונת עטיפה APIC — עם UTF-16 לתמיכה מלאה בעברית!).
     */
    private fun writeAudioWithCleanId3(
        sourceFile: File,
        output: OutputStream,
        item: DiscoveredOfflineFile,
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
                    title = item.displayTitle,
                    artist = item.artist,
                    album = item.album,
                    coverJpeg = coverBytes
                )
                output.write(freshId3)
                written += freshId3.size

                if (hasOldId3) {
                    val oldTagSize = ((head10[6].toInt() and 0x7F) shl 21) or
                        ((head10[7].toInt() and 0x7F) shl 14) or
                        ((head10[8].toInt() and 0x7F) shl 7) or
                        (head10[9].toInt() and 0x7F)
                    val hasFooter = (head10[5].toInt() and 0x10) != 0
                    val toSkip = oldTagSize.toLong() + if (hasFooter) 10L else 0L
                    var remainingSkip = toSkip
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
            val encoded = text.toByteArray(StandardCharsets.UTF_16)
            writeFrameHeader(id, 1 + encoded.size)
            frames.write(0x01) // UTF-16 עם BOM לתמיכה מושלמת בעברית ובאנגלית
            frames.write(encoded)
        }

        writeTextFrame("TIT2", title)
        writeTextFrame("TPE1", artist)
        writeTextFrame("TALB", album)

        if (coverJpeg != null && coverJpeg.size > 128) {
            val isPng = coverJpeg[0] == 0x89.toByte() && coverJpeg[1] == 0x50.toByte()
            val mime = (if (isPng) "image/png" else "image/jpeg").toByteArray(StandardCharsets.ISO_8859_1)
            // [encoding=0x00] [mime\0] [picType=0x03 Front Cover] [desc\0] [imageData]
            val payloadSize = 1 + mime.size + 1 + 1 + 1 + coverJpeg.size
            writeFrameHeader("APIC", payloadSize)
            frames.write(0x00) // ISO-8859-1 description
            frames.write(mime)
            frames.write(0x00) // null terminator for MIME
            frames.write(0x03) // Front Cover
            frames.write(0x00) // empty description null terminator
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

    // שמירה שקטה של פרטי השיר המתנגן בכספת כדי שתמיד יהיו שמורים לייצוא MP3
    LaunchedEffect(state.currentTrack?.id, state.currentTrack?.title) {
        state.currentTrack?.let { SonifyTrackMetadataVault.rememberTrack(context, it) }
    }

    // מעקב סיום שיר עבור "עצור בסיום השיר הנוכחי"
    var previousTrackId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.currentTrack?.id) {
        val cur = state.currentTrack?.id
        if (previousTrackId != null && cur != null && cur != previousTrackId) {
            SonifySmartSleepTimer.onTrackChanged(context)
        }
        previousTrackId = cur
    }

    // שומר חיבור/ניתוק אוזניות ובלוטות' (ללא צורך בהרשאות!)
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

    // ניעור לדילוג לשיר הבא (פעיל רק כשהאפליקציה בחזית ורק אם הופעל ע"י המשתמש)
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
// 7. גלולה צפה עליונה לטיימר שינה פעיל + כפתור כניסה נקי ל-"MP3 וכלים"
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

@Composable
fun SonifyQuickMp3ToolsButton(
    isEn: Boolean,
    modifier: Modifier = Modifier
) {
    val prefs by SonifyEssentialsPrefsStore.prefs.collectAsState()
    if (!prefs.showFloatingToolsPill) return

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .clickable { SonifyEssentialsBridge.openHub() },
        shape = RoundedCornerShape(50),
        color = lgSurfaceBg().copy(alpha = 0.95f),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.DriveFileMove,
                contentDescription = null,
                tint = lgAccent(),
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = if (isEn) "MP3 & Tools" else "MP3 וכלים",
                color = SpotifyWhite,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

// =========================================================================
// 8. תפריט מלא: העברת הורדות MP3 (עם תצוגה מקדימה ובחירת שירים!) + כל הכלים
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
                    text = if (isEn) "MP3 Export & Essential Tools" else "העברת הורדות MP3 וכלים הכרחיים",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = SpotifyWhite
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = null, tint = SpotifySubtle)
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

                    // תצוגה מקדימה ובחירת שירים לפני העברה (מציג רק שירים אמיתיים!)
                    if (!isScanning && discoveredFiles.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isEn) "Downloaded songs (${itemsToExport.size}/${discoveredFiles.size}):"
                                else "שירים שנמצאו להעברה (${itemsToExport.size}/${discoveredFiles.size}):",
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
                                    .heightIn(max = 190.dp)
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
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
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
                                                append(if (item.isAlreadyMp3) " • MP3" else " • המרה ל-MP3")
                                            }
                                            Text(
                                                text = sub,
                                                color = SpotifySubtle,
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isEn) "Embed ID3 tags + Cover Art (Title, Artist, Album)" else "הטמעת פרטי שיר ועטיפה (ID3 בעברית: שם, אמן, אלבום)",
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
                                    embedId3Tags = prefs.embedId3Tags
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
                                "$actionTxt ${itemsToExport.size} selected songs as MP3"
                            } else {
                                "$actionTxt ${itemsToExport.size} שירים נבחרים כ-MP3"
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
            // כרטיס 2: מצב נהיגה ענק (Driving Mode) + טיימר שינה Fade-Out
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
