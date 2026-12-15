package com.sonify.app

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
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
    val shakeSensitivity: Float = 1.0f, // 0.6 = רגיש יותר, 1.6 = דורש ניעור חזק יותר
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
// 3. מנוע ייצוא והעברת הורדות כ-MP3 לכל תיקייה במכשיר (SAF + FFmpeg + ID3)
//    משתמש ישירות ב-DocumentsContract של Android SDK (אפס תלויות חיצוניות!)
// =========================================================================

data class DiscoveredOfflineFile(
    val file: File,
    val displayTitle: String,
    val artist: String = "",
    val album: String = "Sonify",
    val matchedTrackId: String? = null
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

    private val AUDIO_EXTS = setOf("mp3", "m4a", "opus", "webm", "ogg", "aac", "wav", "flac", "mp4", "3gp")
    private val SKIP_DIR_NAMES = setOf("naval_audio", "webview", "app_webview", "youtubedl-android", "cache", "code_cache", "shared_prefs", "databases")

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

    /**
     * מגלה באופן אוטומטי את כל קובצי ההורדות האופליין שנמצאים באחסון הפנימי של האפליקציה.
     */
    suspend fun discoverOfflineDownloads(
        context: Context,
        engine: OfflineDownloadEngine? = null
    ): List<DiscoveredOfflineFile> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, DiscoveredOfflineFile>()
        val offlineIds = runCatching { engine?.getOfflineTrackIds().orEmpty() }.getOrDefault(emptySet())

        // שלב א: ניסיון לאתר קובץ מדויק לכל trackId דרך מנוע ההורדות
        if (engine != null && offlineIds.isNotEmpty()) {
            for (tid in offlineIds) {
                val f = resolveFileForTrackId(context, engine, tid)
                if (f != null && f.exists() && f.isFile && f.length() > 4096L) {
                    found[f.absolutePath] = DiscoveredOfflineFile(
                        file = f,
                        displayTitle = cleanTitleFromFile(f, tid),
                        matchedTrackId = tid
                    )
                }
            }
        }

        // שלב ב: סריקה משלימה של תיקיות האפליקציה (filesDir + externalFilesDir)
        val roots = buildList {
            add(context.filesDir)
            context.getExternalFilesDir(null)?.let { add(it) }
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { add(it) }
            context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)?.let { add(it) }
        }.distinctBy { it.absolutePath }

        for (root in roots) {
            if (!root.exists()) continue
            root.walkTopDown()
                .onEnter { dir -> dir.name.lowercase() !in SKIP_DIR_NAMES }
                .filter { file ->
                    file.isFile &&
                        file.length() > 8192L &&
                        file.extension.lowercase() in AUDIO_EXTS &&
                        !file.name.startsWith("export_tmp_") &&
                        !file.name.startsWith("radio_")
                }
                .forEach { file ->
                    if (!found.containsKey(file.absolutePath)) {
                        val matchedId = offlineIds.firstOrNull { id ->
                            id.length >= 4 && file.nameWithoutExtension.contains(id, ignoreCase = true)
                        }
                        found[file.absolutePath] = DiscoveredOfflineFile(
                            file = file,
                            displayTitle = cleanTitleFromFile(file, matchedId),
                            matchedTrackId = matchedId
                        )
                    }
                }
        }

        found.values.sortedByDescending { it.file.lastModified() }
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
        val prefs = SonifyEssentialsPrefsStore.ensureLoaded(context)
        if (!prefs.autoExportOnDownload) return@withContext null
        val targetUri = getSavedTargetFolderUri(context) ?: return@withContext null

        val file = resolveFileForTrackId(context, engine, track.id) ?: return@withContext null
        val item = DiscoveredOfflineFile(
            file = file,
            displayTitle = track.title.ifBlank { cleanTitleFromFile(file, track.id) },
            artist = track.artist,
            album = "Sonify",
            matchedTrackId = track.id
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
     * מעתיק או מעביר רשימת קבצים לתיקייה ש chosen ע״י המשתמש כקובצי MP3.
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
        val errors = mutableListOf<String>()

        _progress.value = Mp3ExportProgressState(
            isRunning = true,
            completed = 0,
            total = items.size,
            currentTitle = "",
            lastSummary = null
        )

        for ((index, item) in items.withIndex()) {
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

                var tempMp3: File? = null
                val readyMp3: File = if (isLikelyMp3(src)) {
                    src
                } else {
                    val tmp = File(context.cacheDir, "export_tmp_${System.currentTimeMillis()}_$index.mp3")
                    val converted = tryTranscodeWithBundledFfmpeg(
                        context = context,
                        input = src,
                        outputMp3 = tmp,
                        title = item.displayTitle,
                        artist = item.artist,
                        album = item.album
                    )
                    if (converted && tmp.exists() && tmp.length() > 4096L) {
                        tempMp3 = tmp
                        transcodedCount++
                        tmp
                    } else {
                        tmp.delete()
                        // גיבוי: אם ffmpeg לא זמין במכשיר, מעתיקים את האודיו עם סיומת mp3 כדי לא להכשיל את הייצוא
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

                    val createdUri = DocumentsContract.createDocument(resolver, parentDocUri, "audio/mpeg", targetName)
                        ?: throw IllegalStateException("נכשלה יצירת הקובץ $targetName בתיקיית היעד")

                    val writtenBytes = resolver.openOutputStream(createdUri, "w")?.use { out ->
                        writeMp3StreamWithOptionalId3(
                            sourceFile = readyMp3,
                            output = out,
                            item = item,
                            embedId3 = embedId3Tags && isLikelyMp3(readyMp3)
                        )
                    } ?: throw IllegalStateException("אין הרשאת כתיבה לקובץ $targetName")

                    if (writtenBytes < readyMp3.length()) {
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
                }
            } catch (e: Exception) {
                failed++
                errors.add("${item.displayTitle}: ${e.message ?: "שגיאה"}")
            }
        }

        val summary = buildString {
            append("$succeeded ")
            append(if (mode == Mp3ExportMode.MOVE) "הועברו" else "הועתקו")
            if (transcodedCount > 0) append(" ($transcodedCount הומרו ל-MP3)")
            if (skipped > 0) append(" • $skipped דולגו")
            if (failed > 0) append(" • $failed שגיאות")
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

    /**
     * מאתר קובץ שמור עבור trackId (דרך מתודות של OfflineDownloadEngine אם קיימות, או חיפוש מהיר בדיסק).
     */
    private fun resolveFileForTrackId(context: Context, engine: OfflineDownloadEngine, trackId: String): File? {
        // ניסיון רפלקציה בטוח על מתודות נפוצות ב-OfflineDownloadEngine (אם קיימות)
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
            if (res != null && res.exists() && res.isFile && res.length() > 4096L) return res
        }

        // חיפוש מהיר בתיקיות האפליקציה לפי trackId
        val roots = listOfNotNull(
            context.filesDir,
            context.getExternalFilesDir(null),
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
        ).distinctBy { it.absolutePath }

        for (root in roots) {
            val match = root.walkTopDown()
                .onEnter { dir -> dir.name.lowercase() !in SKIP_DIR_NAMES }
                .firstOrNull { f ->
                    f.isFile &&
                        f.length() > 4096L &&
                        f.extension.lowercase() in AUDIO_EXTS &&
                        f.nameWithoutExtension.contains(trackId, ignoreCase = true)
                }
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

    private fun cleanTitleFromFile(file: File, trackId: String?): String {
        val raw = file.nameWithoutExtension
            .replace("_", " ")
            .trim()
        return if (raw.isBlank() || (trackId != null && raw == trackId)) {
            "Sonify_${trackId ?: file.nameWithoutExtension}"
        } else {
            raw
        }
    }

    private fun buildSafeBaseName(item: DiscoveredOfflineFile): String {
        val raw = if (item.artist.isNotBlank()) {
            "${item.artist.trim()} - ${item.displayTitle.trim()}"
        } else {
            item.displayTitle.trim()
        }
        val cleaned = raw
            .replace(Regex("""[\\/:*?"<>|\r\n\t]+"""), "_")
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
     * ממיר קובץ M4A/WEBM/OPUS ל-MP3 אמיתי (192kbps) באמצעות FFmpeg הכלול ב-youtubedl-android:ffmpeg
     * (מאתר ומאתחל ברפלקציה בטוחה כדי שהקוד יתקמפל גם אם התלות הוסרה!).
     */
    private fun tryTranscodeWithBundledFfmpeg(
        context: Context,
        input: File,
        outputMp3: File,
        title: String,
        artist: String,
        album: String
    ): Boolean {
        val ffmpegBin = locateFfmpegBinary(context) ?: return false
        return runCatching {
            val cmd = mutableListOf(
                ffmpegBin.absolutePath,
                "-y",
                "-i", input.absolutePath,
                "-vn",
                "-codec:a", "libmp3lame",
                "-b:a", "192k",
                "-ar", "44100",
                "-id3v2_version", "3"
            )
            if (title.isNotBlank()) { cmd.add("-metadata"); cmd.add("title=$title") }
            if (artist.isNotBlank()) { cmd.add("-metadata"); cmd.add("artist=$artist") }
            if (album.isNotBlank()) { cmd.add("-metadata"); cmd.add("album=$album") }
            cmd.add(outputMp3.absolutePath)

            val pb = ProcessBuilder(cmd).redirectErrorStream(true)
            val env = pb.environment()
            val libPaths = listOfNotNull(
                context.applicationInfo.nativeLibraryDir,
                ffmpegBin.parentFile?.absolutePath,
                File(ffmpegBin.parentFile?.parentFile ?: context.filesDir, "lib").takeIf { it.exists() }?.absolutePath,
                env["LD_LIBRARY_PATH"]
            ).distinct().joinToString(":")
            env["LD_LIBRARY_PATH"] = libPaths

            val proc = pb.start()
            proc.inputStream.bufferedReader().use { it.readText() }
            val code = proc.waitFor()
            code == 0 && outputMp3.exists() && outputMp3.length() > 4096L
        }.getOrDefault(false)
    }

    private fun locateFfmpegBinary(context: Context): File? {
        if (!ffmpegInitAttempted) {
            ffmpegInitAttempted = true
            runCatching {
                val cls = Class.forName("com.yausername.ffmpeg.FFmpeg")
                val inst = cls.getMethod("getInstance").invoke(null)
                cls.getMethod("init", Context::class.java).invoke(inst, context.applicationContext)
            }
        }
        val candidates = mutableListOf<File>()
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        candidates.add(File(nativeDir, "libffmpeg.so"))
        candidates.add(File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"))
        candidates.add(File(context.filesDir, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"))

        return candidates.firstOrNull { it.exists() && it.isFile && (it.canExecute() || it.setExecutable(true)) }
    }

    private fun writeMp3StreamWithOptionalId3(
        sourceFile: File,
        output: OutputStream,
        item: DiscoveredOfflineFile,
        embedId3: Boolean
    ): Long {
        var written = 0L
        FileInputStream(sourceFile).use { input ->
            val probe = ByteArray(3)
            val readProbe = input.read(probe)
            val hasId3 = readProbe == 3 &&
                probe[0] == 'I'.code.toByte() &&
                probe[1] == 'D'.code.toByte() &&
                probe[2] == '3'.code.toByte()

            if (embedId3 && !hasId3 && (item.displayTitle.isNotBlank() || item.artist.isNotBlank())) {
                val id3 = buildId3v23Header(item.displayTitle, item.artist, item.album)
                output.write(id3)
                written += id3.size
            }
            if (readProbe > 0) {
                output.write(probe, 0, readProbe)
                written += readProbe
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

    private fun buildId3v23Header(title: String, artist: String, album: String): ByteArray {
        val frames = ByteArrayOutputStream()
        fun writeFrame(id: String, text: String) {
            if (text.isBlank()) return
            val encoded = text.toByteArray(StandardCharsets.UTF_16)
            val payloadSize = 1 + encoded.size
            frames.write(id.toByteArray(StandardCharsets.US_ASCII))
            frames.write((payloadSize ushr 24) and 0xFF)
            frames.write((payloadSize ushr 16) and 0xFF)
            frames.write((payloadSize ushr 8) and 0xFF)
            frames.write(payloadSize and 0xFF)
            frames.write(0x00)
            frames.write(0x00)
            frames.write(0x01) // UTF-16 עם BOM לתמיכה מושלמת בעברית
            frames.write(encoded)
        }
        writeFrame("TIT2", title)
        writeFrame("TPE1", artist)
        writeFrame("TALB", album)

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
    suspend fun scan(context: Context, engine: OfflineDownloadEngine): SonifyStorageReport = withContext(Dispatchers.IO) {
        val offline = SonifyMp3FolderExporter.discoverOfflineDownloads(context, engine)
        val offlineBytes = offline.sumOf { it.file.length() }
        val cacheBytes = context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val corrupted = listOfNotNull(context.filesDir, context.getExternalFilesDir(null))
            .flatMap { root ->
                root.walkTopDown()
                    .filter { f -> f.isFile && f.extension.lowercase() in setOf("mp3", "m4a", "opus", "webm") && f.length() in 0L..4095L }
                    .toList()
            }
            .size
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

    suspend fun deleteCorruptedAudio(context: Context): Int = withContext(Dispatchers.IO) {
        var deleted = 0
        listOfNotNull(context.filesDir, context.getExternalFilesDir(null)).forEach { root ->
            root.walkTopDown()
                .filter { f -> f.isFile && f.extension.lowercase() in setOf("mp3", "m4a", "opus", "webm") && f.length() in 0L..4095L }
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
// 8. תפריט מלא: העברת הורדות MP3 לכל תיקייה + כל הפיצ'רים ההכרחיים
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
    var storageReport by remember { mutableStateOf<SonifyStorageReport?>(null) }
    var isScanning by remember { mutableStateOf(true) }
    var savedUri by remember { mutableStateOf(SonifyMp3FolderExporter.getSavedTargetFolderUri(context)) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }

    fun refreshOfflineAndStorage() {
        scope.launch {
            isScanning = true
            val engine = OfflineDownloadCoordinator.getEngine(context)
            discoveredFiles = SonifyMp3FolderExporter.discoverOfflineDownloads(context, engine)
            storageReport = SonifyStorageDoctor.scan(context, engine)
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
                            text = if (isEn) "Move Downloads as MP3 to Any Folder" else "העברת הורדות כקובצי MP3 לכל תיקייה",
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
                            text = if (isEn) "Embed ID3 tags (Title, Artist, Album)" else "הטמעת תגיות ID3 בעברית (שם שיר, אמן, אלבום)",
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
                        enabled = !exportProgress.isRunning && !isScanning && savedUri != null && discoveredFiles.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = Color.Black),
                        onClick = {
                            val target = savedUri ?: return@Button
                            scope.launch {
                                val res = SonifyMp3FolderExporter.exportItemsToFolder(
                                    context = context,
                                    items = discoveredFiles,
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
                                if (isEn) "Scanning downloads..." else "סורק הורדות..."
                            } else if (isEn) {
                                "$actionTxt all downloads (${discoveredFiles.size} files) as MP3"
                            } else {
                                "$actionTxt את כל ההורדות (${discoveredFiles.size} קבצים) כ-MP3"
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
                                "Offline downloads: ${rep.offlineAudioCount} files (${SonifyStorageDoctor.formatSize(rep.offlineAudioBytes)}) • Cache: ${SonifyStorageDoctor.formatSize(rep.cacheBytes)}"
                            } else {
                                "הורדות אופליין: ${rep.offlineAudioCount} קבצים (${SonifyStorageDoctor.formatSize(rep.offlineAudioBytes)}) • מטמון: ${SonifyStorageDoctor.formatSize(rep.cacheBytes)}"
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
                                    val n = SonifyStorageDoctor.deleteCorruptedAudio(context)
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
