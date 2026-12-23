@file:kotlin.OptIn(ExperimentalMaterial3Api::class)
@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LocalMediaKind { AUDIO, VIDEO }

enum class LocalMediaSortMode(val labelHe: String, val labelEn: String) {
    RECENT("חדש ביותר", "Newest"),
    NAME("א'-ב'", "Name A-Z"),
    SIZE_DESC("גדול ביותר", "Largest"),
    DURATION_DESC("ארוך ביותר", "Longest");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class LocalMediaFileItem(
    val mediaId: Long,
    val uri: Uri,
    val displayName: String,
    val title: String,
    val artistOrFolder: String,
    val relativePath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val dateModifiedSec: Long,
    val width: Int = 0,
    val height: Int = 0,
    val kind: LocalMediaKind
) {
    val sizeLabel: String
        get() = when {
            sizeBytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", sizeBytes / (1024.0 * 1024.0 * 1024.0))
            sizeBytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", sizeBytes / (1024.0 * 1024.0))
            sizeBytes >= 1024L -> "${sizeBytes / 1024L} KB"
            else -> "$sizeBytes B"
        }

    val durationLabel: String
        get() {
            val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
            val h = totalSec / 3600L
            val m = (totalSec % 3600L) / 60L
            val s = totalSec % 60L
            return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
        }

    val nameWithoutExtension: String
        get() {
            val dot = displayName.lastIndexOf('.')
            return if (dot > 0) displayName.substring(0, dot) else displayName
        }

    val extensionWithDot: String
        get() {
            val dot = displayName.lastIndexOf('.')
            return if (dot > 0 && dot < displayName.length - 1) displayName.substring(dot) else ""
        }

    fun toLocalTrack(): Track = Track(
        id = "local_$mediaId",
        title = title.ifBlank { nameWithoutExtension },
        artist = artistOrFolder.ifBlank { "אמן לא ידוע" },
        artworkUrl = "",
        durationMs = durationMs,
        source = StreamSource.LOCAL,
        localUri = uri.toString()
    )
}

object LocalMediaFileOps {

    fun queryAllLocalMedia(context: Context, kind: LocalMediaKind): List<LocalMediaFileItem> {
        val collection = if (kind == LocalMediaKind.AUDIO) {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.TITLE)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DURATION)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
            }
            if (kind == LocalMediaKind.AUDIO) {
                add(MediaStore.Audio.Media.ARTIST)
            } else {
                add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                add(MediaStore.Video.Media.WIDTH)
                add(MediaStore.Video.Media.HEIGHT)
            }
        }.toTypedArray()

        val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        return runCatching {
            val out = mutableListOf<LocalMediaFileItem>()
            context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { c ->
                val idCol = c.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val titleCol = c.getColumnIndex(MediaStore.MediaColumns.TITLE)
                val mimeCol = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val durCol = c.getColumnIndex(MediaStore.MediaColumns.DURATION)
                val modCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
                val artOrBucketCol = if (kind == LocalMediaKind.AUDIO) c.getColumnIndex(MediaStore.Audio.Media.ARTIST) else c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val wCol = if (kind == LocalMediaKind.VIDEO) c.getColumnIndex(MediaStore.Video.Media.WIDTH) else -1
                val hCol = if (kind == LocalMediaKind.VIDEO) c.getColumnIndex(MediaStore.Video.Media.HEIGHT) else -1

                while (c.moveToNext()) {
                    val id = if (idCol >= 0) c.getLong(idCol) else continue
                    val uri = ContentUris.withAppendedId(collection, id)
                    val disp = if (nameCol >= 0) c.getString(nameCol).orEmpty() else ""
                    val title = if (titleCol >= 0) c.getString(titleCol).orEmpty() else disp
                    val mime = if (mimeCol >= 0) c.getString(mimeCol).orEmpty() else if (kind == LocalMediaKind.AUDIO) "audio/*" else "video/*"
                    val sz = if (sizeCol >= 0) c.getLong(sizeCol).coerceAtLeast(0L) else 0L
                    val dur = if (durCol >= 0) c.getLong(durCol).coerceAtLeast(0L) else 0L
                    val mod = if (modCol >= 0) c.getLong(modCol).coerceAtLeast(0L) else 0L
                    val rel = if (relCol >= 0) c.getString(relCol).orEmpty() else ""
                    val rawSub = if (artOrBucketCol >= 0) c.getString(artOrBucketCol).orEmpty() else ""
                    val cleanSub = if (rawSub == "<unknown>") "" else rawSub
                    val w = if (wCol >= 0) c.getInt(wCol).coerceAtLeast(0) else 0
                    val h = if (hCol >= 0) c.getInt(hCol).coerceAtLeast(0) else 0

                    out.add(
                        LocalMediaFileItem(
                            mediaId = id,
                            uri = uri,
                            displayName = disp.ifBlank { title.ifBlank { "media_$id" } },
                            title = title.ifBlank { disp.substringBeforeLast('.') },
                            artistOrFolder = cleanSub.ifBlank { rel.trimEnd('/') },
                            relativePath = rel,
                            mimeType = mime,
                            sizeBytes = sz,
                            durationMs = dur,
                            dateModifiedSec = mod,
                            width = w,
                            height = h,
                            kind = kind
                        )
                    )
                }
            }
            out
        }.getOrDefault(emptyList())
    }

    fun resolveAudioContentUriForTrack(context: Context, track: Track): Uri? {
        val raw = track.localUri?.trim().orEmpty()
        if (raw.startsWith("content://", ignoreCase = true)) {
            return runCatching { Uri.parse(raw) }.getOrNull()
        }
        val numId = Regex("(\\d+)$").find(track.id)?.groupValues?.getOrNull(1)?.toLongOrNull()
        if (numId != null && numId > 0L) {
            val candidate = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, numId)
            val exists = runCatching {
                context.contentResolver.query(candidate, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.moveToFirst() } == true
            }.getOrDefault(false)
            if (exists) return candidate
        }
        // Fallback: lookup by title in MediaStore.Audio
        val found = queryAllLocalMedia(context, LocalMediaKind.AUDIO).firstOrNull {
            it.title.equals(track.title, ignoreCase = true) ||
                it.nameWithoutExtension.equals(track.title, ignoreCase = true)
        }
        if (found != null) return found.uri
        if (raw.startsWith("file://", ignoreCase = true) || raw.startsWith("/")) {
            return runCatching { Uri.parse(if (raw.startsWith("/")) "file://$raw" else raw) }.getOrNull()
        }
        return null
    }

    fun inspectFileByUri(context: Context, uri: Uri, kind: LocalMediaKind): LocalMediaFileItem? {
        if (uri.scheme.equals("file", ignoreCase = true)) {
            val f = File(uri.path ?: return null)
            if (!f.exists()) return null
            return LocalMediaFileItem(
                mediaId = 0L,
                uri = uri,
                displayName = f.name,
                title = f.nameWithoutExtension,
                artistOrFolder = f.parentFile?.name.orEmpty(),
                relativePath = f.parent.orEmpty(),
                mimeType = if (kind == LocalMediaKind.AUDIO) "audio/*" else "video/*",
                sizeBytes = f.length(),
                durationMs = 0L,
                dateModifiedSec = f.lastModified() / 1000L,
                kind = kind
            )
        }
        val projection = buildList {
            add(MediaStore.MediaColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.TITLE)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DURATION)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(MediaStore.MediaColumns.RELATIVE_PATH)
            if (kind == LocalMediaKind.AUDIO) add(MediaStore.Audio.Media.ARTIST)
            else {
                add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                add(MediaStore.Video.Media.WIDTH)
                add(MediaStore.Video.Media.HEIGHT)
            }
        }.toTypedArray()

        return runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (!c.moveToFirst()) return@use null
                val id = c.getColumnIndex(MediaStore.MediaColumns._ID).let { if (it >= 0) c.getLong(it) else 0L }
                val disp = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME).let { if (it >= 0) c.getString(it).orEmpty() else "" }
                val title = c.getColumnIndex(MediaStore.MediaColumns.TITLE).let { if (it >= 0) c.getString(it).orEmpty() else disp }
                val mime = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE).let { if (it >= 0) c.getString(it).orEmpty() else "" }
                val sz = c.getColumnIndex(MediaStore.MediaColumns.SIZE).let { if (it >= 0) c.getLong(it) else 0L }
                val dur = c.getColumnIndex(MediaStore.MediaColumns.DURATION).let { if (it >= 0) c.getLong(it) else 0L }
                val mod = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED).let { if (it >= 0) c.getLong(it) else 0L }
                val rel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH).let { if (it >= 0) c.getString(it).orEmpty() else "" } else ""
                val sub = if (kind == LocalMediaKind.AUDIO) {
                    c.getColumnIndex(MediaStore.Audio.Media.ARTIST).let { if (it >= 0) c.getString(it).orEmpty() else "" }
                } else {
                    c.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME).let { if (it >= 0) c.getString(it).orEmpty() else "" }
                }
                val w = if (kind == LocalMediaKind.VIDEO) c.getColumnIndex(MediaStore.Video.Media.WIDTH).let { if (it >= 0) c.getInt(it) else 0 } else 0
                val h = if (kind == LocalMediaKind.VIDEO) c.getColumnIndex(MediaStore.Video.Media.HEIGHT).let { if (it >= 0) c.getInt(it) else 0 } else 0
                LocalMediaFileItem(
                    mediaId = id,
                    uri = uri,
                    displayName = disp.ifBlank { title },
                    title = title.ifBlank { disp.substringBeforeLast('.') },
                    artistOrFolder = if (sub == "<unknown>") "" else sub,
                    relativePath = rel,
                    mimeType = mime.ifBlank { if (kind == LocalMediaKind.AUDIO) "audio/*" else "video/*" },
                    sizeBytes = sz,
                    durationMs = dur,
                    dateModifiedSec = mod,
                    width = w,
                    height = h,
                    kind = kind
                )
            }
        }.getOrNull()
    }

    sealed class FileActionResult {
        object Success : FileActionResult()
        data class NeedsUserConsent(val request: IntentSenderRequest) : FileActionResult()
        data class Failed(val reason: String) : FileActionResult()
    }

    /**
     * Deletes one or more local Audio/Video files using full Android 10-15 Scoped Storage support:
     * - API 30+: uses MediaStore.createDeleteRequest (works on ALL files, even from other apps!)
     * - API 29: uses ContentResolver.delete + RecoverableSecurityException fallback
     * - Direct file:// URIs: deletes via File.delete()
     */
    fun deleteMediaUris(context: Context, uris: List<Uri>): FileActionResult {
        if (uris.isEmpty()) return FileActionResult.Failed("No files selected")
        val contentUris = uris.filter { it.scheme.equals("content", ignoreCase = true) }
        val fileUris = uris.filter { it.scheme.equals("file", ignoreCase = true) }

        var fileDeleted = 0
        fileUris.forEach { fu ->
            val f = fu.path?.let { File(it) }
            if (f != null && f.exists() && runCatching { f.delete() }.getOrDefault(false)) {
                fileDeleted++
            }
        }
        if (contentUris.isEmpty()) {
            return if (fileDeleted > 0) FileActionResult.Success else FileActionResult.Failed("Could not delete file")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return runCatching {
                val pi = MediaStore.createDeleteRequest(context.contentResolver, contentUris)
                FileActionResult.NeedsUserConsent(IntentSenderRequest.Builder(pi.intentSender).build())
            }.getOrElse { err ->
                FileActionResult.Failed(err.message ?: "Delete request failed")
            }
        }

        return try {
            var count = 0
            for (u in contentUris) {
                count += context.contentResolver.delete(u, null, null)
            }
            if (count > 0 || fileDeleted > 0) FileActionResult.Success
            else FileActionResult.Failed("File could not be deleted")
        } catch (sec: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                val req = IntentSenderRequest.Builder(sec.userAction.actionIntent.intentSender).build()
                FileActionResult.NeedsUserConsent(req)
            } else {
                FileActionResult.Failed("Missing storage delete permission")
            }
        } catch (t: Throwable) {
            FileActionResult.Failed(t.message ?: "Delete failed")
        }
    }

    /**
     * Renames a local Audio or Video file cleanly while preserving its original file extension.
     * On Android 11+ if the file belongs to another app, requests write permission via MediaStore.createWriteRequest!
     */
    fun renameMediaUri(
        context: Context,
        uri: Uri,
        kind: LocalMediaKind,
        newNameInput: String,
        newArtistInput: String? = null
    ): Pair<FileActionResult, Uri?> {
        val cleanBase = newNameInput.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_").trim()
        if (cleanBase.isBlank()) return FileActionResult.Failed("Empty name") to null

        if (uri.scheme.equals("file", ignoreCase = true)) {
            val oldFile = uri.path?.let { File(it) } ?: return FileActionResult.Failed("Invalid file") to null
            if (!oldFile.exists()) return FileActionResult.Failed("File not found") to null
            val ext = oldFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" }.orEmpty()
            val finalName = if (ext.isNotBlank() && !cleanBase.endsWith(ext, ignoreCase = true)) "$cleanBase$ext" else cleanBase
            val target = File(oldFile.parentFile, finalName)
            return if (oldFile.renameTo(target)) {
                FileActionResult.Success to Uri.fromFile(target)
            } else {
                FileActionResult.Failed("Rename failed") to null
            }
        }

        val info = inspectFileByUri(context, uri, kind)
        val ext = info?.extensionWithDot.orEmpty()
        val finalDisplayName = if (ext.isNotBlank() && !cleanBase.endsWith(ext, ignoreCase = true)) "$cleanBase$ext" else cleanBase
        val titleNoExt = finalDisplayName.substringBeforeLast('.')

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, finalDisplayName)
            put(MediaStore.MediaColumns.TITLE, titleNoExt)
            if (kind == LocalMediaKind.AUDIO && !newArtistInput.isNullOrBlank()) {
                put(MediaStore.Audio.Media.ARTIST, newArtistInput.trim())
            }
        }

        return try {
            val rows = context.contentResolver.update(uri, values, null, null)
            if (rows > 0) FileActionResult.Success to uri
            else FileActionResult.Failed("Rename returned 0 rows") to null
        } catch (sec: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    val pi = MediaStore.createWriteRequest(context.contentResolver, listOf(uri))
                    FileActionResult.NeedsUserConsent(IntentSenderRequest.Builder(pi.intentSender).build()) to null
                }.getOrElse { FileActionResult.Failed(it.message ?: "Write consent failed") to null }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                val req = IntentSenderRequest.Builder(sec.userAction.actionIntent.intentSender).build()
                FileActionResult.NeedsUserConsent(req) to null
            } else {
                FileActionResult.Failed("Missing write permission") to null
            }
        } catch (t: Throwable) {
            FileActionResult.Failed(t.message ?: "Rename failed") to null
        }
    }

    fun shareMediaFile(context: Context, uri: Uri, mimeType: String, title: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, title))
        }
    }

    fun formatDate(sec: Long): String {
        if (sec <= 0L) return ""
        return runCatching { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(sec * 1000L)) }.getOrDefault("")
    }
}

// =====================================================================
// SINGLE-TRACK LOCAL AUDIO FILE EDITOR DIALOGS (Rename / Delete / Details)
// =====================================================================

enum class LocalAudioEditAction { RENAME, DELETE, DETAILS }

@Composable
fun LocalAudioTrackFileEditHost(
    track: Track,
    action: LocalAudioEditAction,
    vm: AppViewModel,
    str: AppStrings,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val resolvedUri = remember(track.id, track.localUri) {
        LocalMediaFileOps.resolveAudioContentUriForTrack(context, track)
    }
    val fileInfo = remember(resolvedUri) {
        resolvedUri?.let { LocalMediaFileOps.inspectFileByUri(context, it, LocalMediaKind.AUDIO) }
    }
    var renameText by remember(track.id, fileInfo) {
        mutableStateOf(fileInfo?.nameWithoutExtension?.ifBlank { track.title } ?: track.title)
    }
    var artistText by remember(track.id, fileInfo) {
        val rawArt = fileInfo?.artistOrFolder?.ifBlank { track.artist }.orEmpty()
        mutableStateOf(if (rawArt == "אמן לא ידוע" || rawArt.contains("unknown", true)) "" else rawArt)
    }
    var pendingRetryRename by remember { mutableStateOf(false) }

    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            if (action == LocalAudioEditAction.DELETE) {
                // On Android 11+ createDeleteRequest already deleted the file; on Android 10 retry delete once.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && resolvedUri != null) {
                    runCatching { context.contentResolver.delete(resolvedUri, null, null) }
                }
                vm.handleLocalAudioFileDeleted(track.id, resolvedUri?.toString() ?: track.localUri)
                onDismiss()
            } else if (pendingRetryRename && resolvedUri != null) {
                pendingRetryRename = false
                val (retryRes, newUri) = LocalMediaFileOps.renameMediaUri(context, resolvedUri, LocalMediaKind.AUDIO, renameText, artistText.takeIf { it.isNotBlank() })
                if (retryRes is LocalMediaFileOps.FileActionResult.Success) {
                    vm.handleLocalAudioFileRenamed(track.id, resolvedUri.toString(), newUri?.toString(), renameText.trim(), artistText.trim().takeIf { it.isNotBlank() })
                    onDismiss()
                } else {
                    vm.notifyStatus(str.t("לא ניתן היה לשנות את שם הקובץ", "Could not rename file"))
                    onDismiss()
                }
            }
        } else {
            pendingRetryRename = false
            vm.notifyStatus(str.t("הפעולה בוטלה", "Action canceled"))
        }
    }

    when (action) {
        LocalAudioEditAction.RENAME -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                containerColor = lgSheetBg(),
                title = { Text(str.t("שינוי שם קובץ אודיו", "Rename Audio File"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = renameText,
                            onValueChange = { renameText = it },
                            label = { Text(str.t("שם הקובץ החדש", "New file name")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = artistText,
                            onValueChange = { artistText = it },
                            label = { Text(str.t("שם אמן (אופציונלי)", "Artist tag (optional)")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        fileInfo?.extensionWithDot?.takeIf { it.isNotBlank() }?.let { ext ->
                            Text(str.t("סיומת הקובץ ($ext) תישמר אוטומטית.", "File extension ($ext) is preserved automatically."), color = SpotifySubtle, fontSize = 11.5.sp)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val uri = resolvedUri
                            if (uri == null) {
                                vm.notifyStatus(str.t("לא נמצא נתיב הקובץ במכשיר", "Could not locate file on device"))
                                onDismiss()
                                return@Button
                            }
                            val (res, newUri) = LocalMediaFileOps.renameMediaUri(context, uri, LocalMediaKind.AUDIO, renameText, artistText.takeIf { it.isNotBlank() })
                            when (res) {
                                is LocalMediaFileOps.FileActionResult.Success -> {
                                    vm.handleLocalAudioFileRenamed(track.id, uri.toString(), newUri?.toString(), renameText.trim(), artistText.trim().takeIf { it.isNotBlank() })
                                    onDismiss()
                                }
                                is LocalMediaFileOps.FileActionResult.NeedsUserConsent -> {
                                    pendingRetryRename = true
                                    consentLauncher.launch(res.request)
                                }
                                is LocalMediaFileOps.FileActionResult.Failed -> {
                                    vm.notifyStatus(str.t("שינוי השם נכשל: ${res.reason}", "Rename failed: ${res.reason}"))
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent())
                    ) { Text(str.save, fontWeight = FontWeight.Bold) }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text(str.cancel, color = SpotifySubtle) } }
            )
        }

        LocalAudioEditAction.DELETE -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                containerColor = lgSheetBg(),
                title = { Text(str.t("מחיקת קובץ מהמכשיר", "Delete File from Device?"), color = Color(0xFFFF8A80), fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            str.t("האם למחוק את קובץ השמע \"${fileInfo?.displayName ?: track.title}\" מאחסון המכשיר?", "Permanently delete \"${fileInfo?.displayName ?: track.title}\" from device storage?"),
                            color = SpotifyWhite,
                            fontSize = 14.sp
                        )
                        fileInfo?.let {
                            Text("${it.sizeLabel} • ${it.relativePath.ifBlank { str.t("אחסון מקומי", "Local storage") }}", color = SpotifySubtle, fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val uri = resolvedUri
                            if (uri == null) {
                                vm.notifyStatus(str.t("הקובץ לא נמצא במכשיר", "File not found on device"))
                                onDismiss()
                                return@Button
                            }
                            when (val res = LocalMediaFileOps.deleteMediaUris(context, listOf(uri))) {
                                is LocalMediaFileOps.FileActionResult.Success -> {
                                    vm.handleLocalAudioFileDeleted(track.id, uri.toString())
                                    onDismiss()
                                }
                                is LocalMediaFileOps.FileActionResult.NeedsUserConsent -> {
                                    consentLauncher.launch(res.request)
                                }
                                is LocalMediaFileOps.FileActionResult.Failed -> {
                                    vm.notifyStatus(str.t("מחיקה נכשלה: ${res.reason}", "Delete failed: ${res.reason}"))
                                    onDismiss()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White)
                    ) { Text(str.t("מחק קובץ", "Delete File"), fontWeight = FontWeight.ExtraBold) }
                },
                dismissButton = { TextButton(onClick = onDismiss) { Text(str.cancel, color = SpotifySubtle) } }
            )
        }

        LocalAudioEditAction.DETAILS -> {
            AlertDialog(
                onDismissRequest = onDismiss,
                containerColor = lgSheetBg(),
                title = { Text(str.t("פרטי קובץ שמע", "Audio File Details"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        DetailInfoLine(str.t("שם קובץ", "File name"), fileInfo?.displayName ?: track.title)
                        DetailInfoLine(str.t("תיקייה / נתיב", "Folder"), fileInfo?.relativePath?.ifBlank { str.t("אחסון פנימי", "Internal Storage") } ?: str.t("אחסון פנימי", "Internal Storage"))
                        DetailInfoLine(str.t("גודל", "Size"), fileInfo?.sizeLabel ?: "—")
                        DetailInfoLine(str.t("אורך", "Duration"), fileInfo?.durationLabel ?: "—")
                        DetailInfoLine(str.t("פורמט", "Format"), fileInfo?.mimeType ?: "audio/*")
                        val dateStr = fileInfo?.let { LocalMediaFileOps.formatDate(it.dateModifiedSec) }.orEmpty()
                        if (dateStr.isNotBlank()) DetailInfoLine(str.t("עודכן", "Modified"), dateStr)
                    }
                },
                confirmButton = {
                    TextButton(onClick = onDismiss) { Text(str.t("סגור", "Close"), color = SpotifyGreen, fontWeight = FontWeight.Bold) }
                }
            )
        }
    }
}

@Composable
private fun DetailInfoLine(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = SpotifySubtle, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Text(value, color = SpotifyWhite, fontSize = 13.5.sp)
    }
}

// =====================================================================
// FULL INTERNAL LOCAL AUDIO & VIDEO FILE MANAGER SHEET
// (Browse, Play, Search, Sort, Rename, Share, Info & Multi-Select Delete!)
// =====================================================================

@Composable
fun LocalMediaFileManagerSheet(
    initialKind: LocalMediaKind,
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()

    var activeKind by remember { mutableStateOf(initialKind) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(LocalMediaSortMode.RECENT) }
    var isLoading by remember { mutableStateOf(true) }
    var files by remember { mutableStateOf<List<LocalMediaFileItem>>(emptyList()) }
    var selectedUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    var multiSelectMode by remember { mutableStateOf(false) }

    var renameTarget by remember { mutableStateOf<LocalMediaFileItem?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var artistInput by remember { mutableStateOf("") }
    var detailsTarget by remember { mutableStateOf<LocalMediaFileItem?>(null) }
    var confirmDeleteTargets by remember { mutableStateOf<List<LocalMediaFileItem>>(emptyList()) }
    var previewVideoItem by remember { mutableStateOf<LocalMediaFileItem?>(null) }

    // Track pending consent action
    var pendingDeleteTargets by remember { mutableStateOf<List<LocalMediaFileItem>>(emptyList()) }
    var pendingRenameTarget by remember { mutableStateOf<LocalMediaFileItem?>(null) }
    var inlineBannerMsg by remember { mutableStateOf<String?>(null) }

    fun reloadCurrentKind() {
        isLoading = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { LocalMediaFileOps.queryAllLocalMedia(context, activeKind) }
            files = loaded
            isLoading = false
            if (activeKind == LocalMediaKind.AUDIO) {
                vm.scanLocalFilesSilently()
            } else {
                runCatching {
                    if (DeviceVideoRepository.hasVideoPermission(context)) {
                        DeviceVideoRepository.scanDeviceVideos(context)
                    }
                }
            }
        }
    }

    LaunchedEffect(activeKind) {
        selectedUris = emptySet()
        multiSelectMode = false
        reloadCurrentKind()
    }

    LaunchedEffect(inlineBannerMsg) {
        if (inlineBannerMsg != null) {
            delay(3_200L)
            inlineBannerMsg = null
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val delList = pendingDeleteTargets
            val renItem = pendingRenameTarget
            if (delList.isNotEmpty()) {
                pendingDeleteTargets = emptyList()
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    delList.forEach { runCatching { context.contentResolver.delete(it.uri, null, null) } }
                }
                delList.forEach { item ->
                    if (item.kind == LocalMediaKind.AUDIO) {
                        vm.handleLocalAudioFileDeleted("local_${item.mediaId}", item.uri.toString())
                    }
                }
                val cnt = delList.size
                inlineBannerMsg = str.t("נמחקו $cnt קבצים מהמכשיר!", "Deleted $cnt file(s) from device!")
                selectedUris = emptySet()
                multiSelectMode = false
                if (previewVideoItem != null && delList.any { it.uri == previewVideoItem?.uri }) {
                    previewVideoItem = null
                }
                reloadCurrentKind()
            } else if (renItem != null) {
                pendingRenameTarget = null
                val (retryRes, newUri) = LocalMediaFileOps.renameMediaUri(
                    context = context,
                    uri = renItem.uri,
                    kind = renItem.kind,
                    newNameInput = renameInput,
                    newArtistInput = artistInput.takeIf { renItem.kind == LocalMediaKind.AUDIO && it.isNotBlank() }
                )
                if (retryRes is LocalMediaFileOps.FileActionResult.Success) {
                    if (renItem.kind == LocalMediaKind.AUDIO) {
                        vm.handleLocalAudioFileRenamed("local_${renItem.mediaId}", renItem.uri.toString(), newUri?.toString(), renameInput.trim(), artistInput.trim().takeIf { it.isNotBlank() })
                    }
                    inlineBannerMsg = str.t("שם הקובץ עודכן בהצלחה!", "File renamed successfully!")
                    renameTarget = null
                    reloadCurrentKind()
                } else {
                    inlineBannerMsg = str.t("לא הצלחנו לשנות את שם הקובץ", "Could not rename file")
                }
            }
        } else {
            pendingDeleteTargets = emptyList()
            pendingRenameTarget = null
            inlineBannerMsg = str.t("הפעולה בוטלה", "Canceled")
        }
    }

    fun executeDelete(targets: List<LocalMediaFileItem>) {
        if (targets.isEmpty()) return
        val uris = targets.map { it.uri }
        when (val res = LocalMediaFileOps.deleteMediaUris(context, uris)) {
            is LocalMediaFileOps.FileActionResult.Success -> {
                targets.forEach { item ->
                    if (item.kind == LocalMediaKind.AUDIO) {
                        vm.handleLocalAudioFileDeleted("local_${item.mediaId}", item.uri.toString())
                    }
                }
                inlineBannerMsg = str.t("נמחקו ${targets.size} קבצים!", "Deleted ${targets.size} file(s)!")
                selectedUris = emptySet()
                multiSelectMode = false
                if (previewVideoItem != null && targets.any { it.uri == previewVideoItem?.uri }) {
                    previewVideoItem = null
                }
                reloadCurrentKind()
            }
            is LocalMediaFileOps.FileActionResult.NeedsUserConsent -> {
                pendingDeleteTargets = targets
                consentLauncher.launch(res.request)
            }
            is LocalMediaFileOps.FileActionResult.Failed -> {
                inlineBannerMsg = str.t("שגיאת מחיקה: ${res.reason}", "Delete error: ${res.reason}")
            }
        }
    }

    fun executeRename(item: LocalMediaFileItem) {
        val (res, newUri) = LocalMediaFileOps.renameMediaUri(
            context = context,
            uri = item.uri,
            kind = item.kind,
            newNameInput = renameInput,
            newArtistInput = artistInput.takeIf { item.kind == LocalMediaKind.AUDIO && it.isNotBlank() }
        )
        when (res) {
            is LocalMediaFileOps.FileActionResult.Success -> {
                if (item.kind == LocalMediaKind.AUDIO) {
                    vm.handleLocalAudioFileRenamed("local_${item.mediaId}", item.uri.toString(), newUri?.toString(), renameInput.trim(), artistInput.trim().takeIf { it.isNotBlank() })
                }
                inlineBannerMsg = str.t("שם הקובץ עודכן!", "File renamed!")
                renameTarget = null
                reloadCurrentKind()
            }
            is LocalMediaFileOps.FileActionResult.NeedsUserConsent -> {
                pendingRenameTarget = item
                consentLauncher.launch(res.request)
            }
            is LocalMediaFileOps.FileActionResult.Failed -> {
                inlineBannerMsg = str.t("שגיאה בשינוי שם: ${res.reason}", "Rename failed: ${res.reason}")
            }
        }
    }

    val displayedFiles = remember(files, searchQuery, sortMode) {
        val q = searchQuery.trim()
        val filtered = if (q.isBlank()) files else files.filter {
            it.displayName.contains(q, ignoreCase = true) ||
                it.title.contains(q, ignoreCase = true) ||
                it.artistOrFolder.contains(q, ignoreCase = true)
        }
        when (sortMode) {
            LocalMediaSortMode.RECENT -> filtered.sortedByDescending { it.dateModifiedSec }
            LocalMediaSortMode.NAME -> filtered.sortedBy { it.displayName.lowercase() }
            LocalMediaSortMode.SIZE_DESC -> filtered.sortedByDescending { it.sizeBytes }
            LocalMediaSortMode.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding()) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        if (activeKind == LocalMediaKind.AUDIO) Icons.Rounded.LibraryMusic else Icons.Rounded.VideoLibrary,
                        null,
                        tint = SpotifyGreen,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(str.t("עריכת קבצי המכשיר", "Device Media File Editor"), fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        Text(
                            str.t("מחיקה, שינוי שם, פרטים ושיתוף לאודיו ווידאו", "Delete, rename, details & share for local audio & video"),
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = {
                        multiSelectMode = !multiSelectMode
                        if (!multiSelectMode) selectedUris = emptySet()
                    }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            if (multiSelectMode) Icons.Rounded.CheckBox else Icons.Rounded.Checklist,
                            "Multi-select",
                            tint = if (multiSelectMode) SpotifyGreen else SpotifyWhite
                        )
                    }
                    IconButton(onClick = { reloadCurrentKind() }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Refresh, "Refresh", tint = SpotifySubtle)
                    }
                }
            }

            // Inline Feedback Banner (always visible inside ModalBottomSheet!)
            inlineBannerMsg?.let { msg ->
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(lgHighlightTint()).padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(msg, color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Switch between Local Audio Files and Local Video Files
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = activeKind == LocalMediaKind.AUDIO,
                    onClick = { activeKind = LocalMediaKind.AUDIO },
                    leadingIcon = { Icon(Icons.Rounded.MusicNote, null, modifier = Modifier.size(16.dp)) },
                    label = { Text(str.t("קבצי אודיו", "Audio Files"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold) },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = activeKind == LocalMediaKind.VIDEO,
                    onClick = { activeKind = LocalMediaKind.VIDEO },
                    leadingIcon = { Icon(Icons.Rounded.Movie, null, modifier = Modifier.size(16.dp)) },
                    label = { Text(str.t("קבצי וידאו", "Video Files"), fontSize = 12.5.sp, fontWeight = FontWeight.Bold) },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(8.dp))

            // Search + Sort Chips
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(str.t("חפש קובץ לפי שם או תיקייה...", "Search file by name or folder..."), fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = SpotifySubtle, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(LocalMediaSortMode.entries) { m ->
                    FilterChip(
                        selected = sortMode == m,
                        onClick = { sortMode = m },
                        label = { Text(m.label(isEn), fontSize = 11.5.sp) }
                    )
                }
            }

            // Multi-Select Batch Delete Action Bar
            if (multiSelectMode) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFF3A1A1A))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        str.t("נבחרו ${selectedUris.size} מתוך ${displayedFiles.size}", "${selectedUris.size} / ${displayedFiles.size} selected"),
                        color = SpotifyWhite,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            selectedUris = if (selectedUris.size == displayedFiles.size) emptySet()
                            else displayedFiles.map { it.uri }.toSet()
                        }) {
                            Text(
                                if (selectedUris.size == displayedFiles.size) str.t("נקה בחירה", "None") else str.t("בחר הכל", "All"),
                                color = SpotifyWhite,
                                fontSize = 12.sp
                            )
                        }
                        Button(
                            onClick = {
                                val targets = displayedFiles.filter { it.uri in selectedUris }
                                if (targets.isNotEmpty()) confirmDeleteTargets = targets
                            },
                            enabled = selectedUris.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White),
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Icon(Icons.Rounded.Delete, null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("מחק נבחרים", "Delete"), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            if (isLoading) {
                Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SpotifyGreen)
                }
            } else if (displayedFiles.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (activeKind == LocalMediaKind.AUDIO) str.t("לא נמצאו קבצי אודיו במכשיר.", "No local audio files found.")
                        else str.t("לא נמצאו קבצי וידאו במכשיר (בדוק הרשאת וידאו).", "No local video files found."),
                        color = SpotifySubtle,
                        fontSize = 13.5.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    items(displayedFiles, key = { "${it.kind.name}_${it.mediaId}_${it.uri}" }) { item ->
                        val isSel = item.uri in selectedUris
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSel) lgHighlightTint() else SpotifyCard)
                                .clickable {
                                    if (multiSelectMode) {
                                        selectedUris = if (isSel) selectedUris - item.uri else selectedUris + item.uri
                                    } else if (item.kind == LocalMediaKind.AUDIO) {
                                        val allTracks = displayedFiles.map { it.toLocalTrack() }
                                        val clickedTrack = item.toLocalTrack()
                                        onDismiss()
                                        vm.playTrack(clickedTrack, allTracks)
                                    } else {
                                        previewVideoItem = item
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (multiSelectMode) {
                                Checkbox(
                                    checked = isSel,
                                    onCheckedChange = { checked ->
                                        selectedUris = if (checked) selectedUris + item.uri else selectedUris - item.uri
                                    },
                                    colors = CheckboxDefaults.colors(checkedColor = SpotifyGreen)
                                )
                            } else {
                                Box(
                                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp))
                                        .background(if (item.kind == LocalMediaKind.AUDIO) Color(0xFF1E3264) else Color(0xFF3E2753)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (item.kind == LocalMediaKind.AUDIO) Icons.Rounded.MusicNote else Icons.Rounded.Movie,
                                        null,
                                        tint = SpotifyWhite,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.displayName, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val meta = buildList {
                                    if (item.durationMs > 0L) add(item.durationLabel)
                                    add(item.sizeLabel)
                                    if (item.kind == LocalMediaKind.VIDEO && item.width > 0 && item.height > 0) add("${item.width}x${item.height}")
                                    if (item.artistOrFolder.isNotBlank()) add(item.artistOrFolder.take(18))
                                }.joinToString(" • ")
                                Text(meta, color = SpotifySubtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (!multiSelectMode) {
                                IconButton(
                                    onClick = {
                                        renameInput = item.nameWithoutExtension
                                        artistInput = if (item.kind == LocalMediaKind.AUDIO) item.artistOrFolder else ""
                                        renameTarget = item
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.Rounded.Edit, "Rename", tint = SpotifyWhite, modifier = Modifier.size(18.dp)) }

                                IconButton(
                                    onClick = { LocalMediaFileOps.shareMediaFile(context, item.uri, item.mimeType, item.displayName) },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.Rounded.Share, "Share", tint = SpotifySubtle, modifier = Modifier.size(17.dp)) }

                                IconButton(
                                    onClick = { detailsTarget = item },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.Rounded.Info, "Info", tint = SpotifySubtle, modifier = Modifier.size(17.dp)) }

                                IconButton(
                                    onClick = { confirmDeleteTargets = listOf(item) },
                                    modifier = Modifier.size(32.dp)
                                ) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFFF8A80), modifier = Modifier.size(19.dp)) }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }

    // Rename Dialog
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = lgSheetBg(),
            title = { Text(str.t("שינוי שם קובץ", "Rename File"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = renameInput,
                        onValueChange = { renameInput = it },
                        label = { Text(str.t("שם קובץ חדש", "New file name")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (target.kind == LocalMediaKind.AUDIO) {
                        OutlinedTextField(
                            value = artistInput,
                            onValueChange = { artistInput = it },
                            label = { Text(str.t("שם אמן (אופציונלי)", "Artist (optional)")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (target.extensionWithDot.isNotBlank()) {
                        Text(str.t("הסיומת ${target.extensionWithDot} תישמר אוטומטית", "Extension ${target.extensionWithDot} preserved"), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { executeRename(target) },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent())
                ) { Text(str.save, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    // Delete Confirmation Dialog
    if (confirmDeleteTargets.isNotEmpty()) {
        val count = confirmDeleteTargets.size
        val firstName = confirmDeleteTargets.first().displayName
        AlertDialog(
            onDismissRequest = { confirmDeleteTargets = emptyList() },
            containerColor = lgSheetBg(),
            title = { Text(str.t("מחיקה מאחסון המכשיר", "Delete from Device Storage?"), color = Color(0xFFFF8A80), fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    if (count == 1) str.t("למחוק לצמיתות את הקובץ \"$firstName\"?", "Permanently delete \"$firstName\"?")
                    else str.t("למחוק לצמיתות $count קבצים נבחרים מהמכשיר?", "Permanently delete $count selected files from your device?"),
                    color = SpotifyWhite,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val list = confirmDeleteTargets
                        confirmDeleteTargets = emptyList()
                        executeDelete(list)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White)
                ) { Text(str.t("מחק", "Delete"), fontWeight = FontWeight.ExtraBold) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteTargets = emptyList() }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    // Details Dialog
    detailsTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { detailsTarget = null },
            containerColor = lgSheetBg(),
            title = { Text(str.t("פרטי קובץ", "File Details"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailInfoLine(str.t("שם קובץ", "File Name"), item.displayName)
                    DetailInfoLine(str.t("נתיב", "Path"), item.relativePath.ifBlank { item.artistOrFolder.ifBlank { str.t("אחסון מקומי", "Local Storage") } })
                    DetailInfoLine(str.t("גודל", "Size"), item.sizeLabel)
                    if (item.durationMs > 0L) DetailInfoLine(str.t("אורך", "Duration"), item.durationLabel)
                    if (item.kind == LocalMediaKind.VIDEO && item.width > 0 && item.height > 0) {
                        DetailInfoLine(str.t("רזולוציה", "Resolution"), "${item.width} × ${item.height}")
                    }
                    DetailInfoLine(str.t("סוג MIME", "MIME Type"), item.mimeType)
                    val dt = LocalMediaFileOps.formatDate(item.dateModifiedSec)
                    if (dt.isNotBlank()) DetailInfoLine(str.t("תאריך שינוי", "Modified"), dt)
                }
            },
            confirmButton = { TextButton(onClick = { detailsTarget = null }) { Text(str.t("סגור", "Close"), color = SpotifyGreen, fontWeight = FontWeight.Bold) } }
        )
    }

    // Internal Video Player with Built-In Rename / Share / Info / Delete Controls!
    previewVideoItem?.let { vid ->
        LocalVideoQuickPlayerWithEditDialog(
            item = vid,
            str = str,
            onRename = {
                renameInput = vid.nameWithoutExtension
                artistInput = ""
                renameTarget = vid
            },
            onShare = { LocalMediaFileOps.shareMediaFile(context, vid.uri, vid.mimeType, vid.displayName) },
            onDetails = { detailsTarget = vid },
            onDelete = { confirmDeleteTargets = listOf(vid) },
            onDismiss = { previewVideoItem = null }
        )
    }
}

@Composable
private fun LocalVideoQuickPlayerWithEditDialog(
    item: LocalMediaFileItem,
    str: AppStrings,
    onRename: () -> Unit,
    onShare: () -> Unit,
    onDetails: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val exo = remember(item.uri) {
        ExoPlayer.Builder(context.applicationContext).build().apply {
            setMediaItem(MediaItem.fromUri(item.uri))
            prepare()
            playWhenReady = true
        }
    }
    var isPlaying by remember { mutableStateOf(true) }
    var posMs by remember { mutableLongStateOf(0L) }
    var durMs by remember { mutableLongStateOf(item.durationMs.coerceAtLeast(1L)) }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
        }
        exo.addListener(listener)
        onDispose {
            exo.removeListener(listener)
            runCatching { exo.release() }
        }
    }

    LaunchedEffect(exo) {
        while (isActive) {
            posMs = exo.currentPosition.coerceAtLeast(0L)
            val d = exo.duration
            if (d > 0L) durMs = d
            delay(250L)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()
        ) {
            // Top Bar with Built-in File Editing Actions!
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Close", tint = SpotifyWhite) }
                Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(item.displayName, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${item.sizeLabel} • ${item.durationLabel}", color = SpotifySubtle, fontSize = 11.5.sp)
                }
                IconButton(onClick = onRename) { Icon(Icons.Rounded.Edit, "Rename", tint = SpotifyGreen) }
                IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite) }
                IconButton(onClick = onDetails) { Icon(Icons.Rounded.Info, "Details", tint = SpotifySubtle) }
                IconButton(onClick = onDelete) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFFF6B6B)) }
            }

            // Video Surface
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                var surf: Surface? = null
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    surf = Surface(st)
                                    exo.setVideoSurface(surf)
                                }
                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    exo.clearVideoSurface(surf)
                                    surf?.release()
                                    surf = null
                                    return true
                                }
                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Bottom Transport Controls
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Slider(
                    value = (posMs.toFloat() / durMs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f),
                    onValueChange = { frac -> exo.seekTo((frac * durMs).toLong()) },
                    colors = SliderDefaults.colors(thumbColor = SpotifyGreen, activeTrackColor = SpotifyGreen)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { exo.seekTo((exo.currentPosition - 10_000L).coerceAtLeast(0L)) }) {
                        Icon(Icons.Rounded.Replay10, "-10s", tint = SpotifyWhite, modifier = Modifier.size(30.dp))
                    }
                    Box(
                        modifier = Modifier.size(54.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen)
                            .clickable { if (exo.isPlaying) exo.pause() else exo.play() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play/Pause", tint = lgOnAccent(), modifier = Modifier.size(32.dp))
                    }
                    IconButton(onClick = { exo.seekTo((exo.currentPosition + 10_000L).coerceAtMost(durMs)) }) {
                        Icon(Icons.Rounded.Forward10, "+10s", tint = SpotifyWhite, modifier = Modifier.size(30.dp))
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onRename,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Edit, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("שנה שם", "Rename"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = onDelete,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("מחק וידאו", "Delete Video"), fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
        }
    }
}
// =====================================================================
// SELF-CONTAINED AppViewModel EXTENSIONS FOR LOCAL AUDIO DELETE & RENAME
// =====================================================================

fun AppViewModel.handleLocalAudioFileDeleted(trackId: String, localUri: String?) {
    val st = _uiState.value
    val s = st.strings
    fun matchesTarget(t: Track): Boolean =
        t.id == trackId || (!localUri.isNullOrBlank() && t.localUri == localUri)

    val wasCurrent = st.currentTrack?.let { matchesTarget(it) } == true
    val newLocal = st.localAudioTracks.filterNot { matchesTarget(it) }
    val newRecent = st.recentTracks.filterNot { matchesTarget(it) }
    val newLiked = st.likedTracks.filterNot { matchesTarget(it) }
    val newQueue = st.queue.filterNot { matchesTarget(it) }

    if (wasCurrent) {
        audioEngine.stopImmediately()
    }

    prefs.edit()
        .putString("recent_tracks", AppStatePersistence.encodeTracks(newRecent))
        .putString("liked_tracks", AppStatePersistence.encodeTracks(newLiked))
        .apply()

    _uiState.update { cur ->
        val refreshedOpen = when (cur.openedPlaylist?.id) {
            "virtual_local" -> cur.openedPlaylist.copy(
                tracks = newLocal,
                description = "${newLocal.size} ${cur.strings.songs}"
            )
            "virtual_liked" -> cur.openedPlaylist.copy(tracks = newLiked)
            else -> cur.openedPlaylist?.copy(tracks = cur.openedPlaylist.tracks.filterNot { matchesTarget(it) })
        }
        cur.copy(
            localAudioTracks = newLocal,
            recentTracks = newRecent,
            likedTracks = newLiked,
            queue = newQueue,
            currentTrack = if (wasCurrent) null else cur.currentTrack,
            currentIndex = if (wasCurrent) -1 else newQueue.indexOfFirst { it.id == cur.currentTrack?.id }.coerceAtLeast(-1),
            isPlaying = if (wasCurrent) false else cur.isPlaying,
            showNowPlaying = if (wasCurrent) false else cur.showNowPlaying,
            openedPlaylist = refreshedOpen,
            statusMessage = s.t("הקובץ נמחק מהמכשיר", "Audio file deleted from device")
        )
    }
    scanLocalFilesSilently()
}

fun AppViewModel.handleLocalAudioFileRenamed(
    trackId: String,
    oldUri: String?,
    newUri: String?,
    newTitle: String,
    newArtist: String?
) {
    val s = _uiState.value.strings
    fun transformTrack(t: Track): Track {
        val match = t.id == trackId || (!oldUri.isNullOrBlank() && t.localUri == oldUri)
        if (!match) return t
        return t.copy(
            title = newTitle.ifBlank { t.title },
            artist = newArtist?.takeIf { it.isNotBlank() } ?: t.artist,
            localUri = newUri?.takeIf { it.isNotBlank() } ?: t.localUri
        )
    }

    _uiState.update { cur ->
        val updLocal = cur.localAudioTracks.map(::transformTrack)
        val updRecent = cur.recentTracks.map(::transformTrack)
        val updLiked = cur.likedTracks.map(::transformTrack)
        val updQueue = cur.queue.map(::transformTrack)
        val updCurrent = cur.currentTrack?.let(::transformTrack)
        val updOpen = cur.openedPlaylist?.let { open ->
            if (open.id == "virtual_local") open.copy(tracks = updLocal)
            else open.copy(tracks = open.tracks.map(::transformTrack))
        }
        cur.copy(
            localAudioTracks = updLocal,
            recentTracks = updRecent,
            likedTracks = updLiked,
            queue = updQueue,
            currentTrack = updCurrent,
            openedPlaylist = updOpen,
            statusMessage = s.t("שם הקובץ עודכן ל-\"$newTitle\"", "Renamed file to \"$newTitle\"")
        )
    }
    scanLocalFilesSilently()
}
// =====================================================================
// VIDEO THUMBNAIL CACHE (60fps Smooth Scrolling for Device Videos)
// =====================================================================

private object LocalVideoThumbCache {
    private val cache = object : android.util.LruCache<String, android.graphics.Bitmap>(60) {}

    fun get(key: String): android.graphics.Bitmap? = cache.get(key)

    fun loadBlocking(context: Context, item: LocalMediaFileItem): android.graphics.Bitmap? {
        val key = "${item.mediaId}_${item.dateModifiedSec}"
        cache.get(key)?.let { return it }
        val bmp = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(item.uri, android.util.Size(260, 160), null)
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Video.Thumbnails.getThumbnail(
                    context.contentResolver,
                    item.mediaId,
                    MediaStore.Video.Thumbnails.MINI_KIND,
                    null
                )
            }
        }.getOrNull()
        if (bmp != null) {
            cache.put(key, bmp)
        }
        return bmp
    }
}

@Composable
private fun LocalVideoThumbnailBox(
    item: LocalMediaFileItem,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cacheKey = "${item.mediaId}_${item.dateModifiedSec}"
    var bitmap by remember(cacheKey) { mutableStateOf(LocalVideoThumbCache.get(cacheKey)) }

    LaunchedEffect(cacheKey) {
        if (bitmap == null) {
            bitmap = withContext(Dispatchers.IO) { LocalVideoThumbCache.loadBlocking(context, item) }
        }
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1F1929)),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
            androidx.compose.foundation.Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = item.displayName,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Rounded.Movie, null, tint = SpotifySubtle.copy(alpha = 0.7f), modifier = Modifier.size(24.dp))
        }

        // Subtle duration pill on bottom-end
        if (item.durationMs > 0L) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
            ) {
                Text(item.durationLabel, color = Color.White, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Resolution badge (4K / 1080p) on top-start when HD+
        val resTag = when {
            item.height >= 2000 || item.width >= 3500 -> "4K"
            item.height >= 1000 || item.width >= 1800 -> "HD"
            else -> ""
        }
        if (resTag.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(resTag, color = SpotifyGreen, fontSize = 8.5.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

// =====================================================================
// NATIVE IN-PLACE AUDIO EDITING COMPONENTS (Inside "קבצי שמע במכשיר")
// =====================================================================

@Composable
fun LocalAudioInlineEditableRow(
    track: Track,
    selected: Boolean,
    isPlayingCurrent: Boolean,
    onToggleSelect: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) lgHighlightTint() else SpotifyDarkSurface)
            .clickable(onClick = onToggleSelect)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = "Select",
            tint = if (selected) SpotifyGreen else SpotifySubtle,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) Color(0xFF1E3264) else SpotifyCard),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.MusicNote,
                null,
                tint = if (isPlayingCurrent) SpotifyGreen else SpotifyWhite,
                modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isPlayingCurrent) SpotifyGreen else SpotifyWhite,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val durTxt = if (track.durationMs > 0L) {
                val sec = track.durationMs / 1000L
                " • %d:%02d".format(sec / 60L, sec % 60L)
            } else ""
            Text(
                text = "${track.artist}$durTxt",
                color = SpotifySubtle,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onRenameClick, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Edit, "Rename", tint = SpotifyWhite.copy(alpha = 0.85f), modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = onDeleteClick, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFFF8A80), modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
fun LocalAudioInlineSelectionBar(
    visible: Boolean,
    selectedCount: Int,
    totalCount: Int,
    str: AppStrings,
    onToggleSelectAll: () -> Unit,
    onRenameSingle: () -> Unit,
    onDetailsSingle: () -> Unit,
    onShareSingle: () -> Unit,
    onDeleteSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it / 2 },
        exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it / 2 },
        modifier = modifier
    ) {
        val lg = LocalLiquidGlass.current
        Surface(
            color = if (lg.isActive) Color.Transparent else Color(0xF51A1F1D),
            shape = RoundedCornerShape(if (lg.isActive) 20.dp else 18.dp),
            border = if (lg.isActive) null else BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.35f)),
            shadowElevation = if (lg.isActive) 0.dp else 10.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .then(if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 20.dp, tintColor = Color(0xFF0E1A30), tintStrength = 0.56f) else Modifier)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (selectedCount > 0) {
                            str.t("נבחרו $selectedCount מתוך $totalCount", "$selectedCount / $totalCount selected")
                        } else {
                            str.t("בחר קבצים לעריכה או מחיקה", "Tap files to edit or delete")
                        },
                        color = SpotifyWhite,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (selectedCount == totalCount && totalCount > 0) str.t("נקה בחירה", "Clear") else str.t("בחר הכל", "Select All"),
                        color = SpotifyGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.clickable(onClick = onToggleSelectAll).padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selectedCount == 1) {
                        OutlinedButton(
                            onClick = onRenameSingle,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.6f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f).height(36.dp)
                        ) {
                            Icon(Icons.Rounded.Edit, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(str.t("שנה שם", "Rename"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        IconButton(onClick = onShareSingle, modifier = Modifier.size(36.dp).clip(CircleShape).background(SpotifyCard)) {
                            Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(17.dp))
                        }
                        IconButton(onClick = onDetailsSingle, modifier = Modifier.size(36.dp).clip(CircleShape).background(SpotifyCard)) {
                            Icon(Icons.Rounded.Info, "Details", tint = SpotifySubtle, modifier = Modifier.size(17.dp))
                        }
                    }
                    Button(
                        onClick = onDeleteSelected,
                        enabled = selectedCount > 0,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        modifier = Modifier.weight(if (selectedCount == 1) 1f else 1f).height(36.dp)
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(
                            if (selectedCount > 0) str.t("מחק ($selectedCount)", "Delete ($selectedCount)")
                            else str.t("מחק נבחרים", "Delete"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun LocalAudioBulkDeleteHost(
    tracksToDelete: List<Track>,
    vm: AppViewModel,
    str: AppStrings,
    onCompleted: () -> Unit,
    onDismiss: () -> Unit
) {
    if (tracksToDelete.isEmpty()) return
    val context = LocalContext.current
    val resolvedPairs = remember(tracksToDelete) {
        tracksToDelete.mapNotNull { t ->
            LocalMediaFileOps.resolveAudioContentUriForTrack(context, t)?.let { uri -> t to uri }
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                resolvedPairs.forEach { (_, uri) -> runCatching { context.contentResolver.delete(uri, null, null) } }
            }
            resolvedPairs.forEach { (trk, uri) ->
                vm.handleLocalAudioFileDeleted(trk.id, uri.toString())
            }
            vm.notifyStatus(str.t("נמחקו ${resolvedPairs.size} קבצי שמע מהמכשיר", "Deleted ${resolvedPairs.size} audio file(s)"))
            onCompleted()
        } else {
            vm.notifyStatus(str.t("המחיקה בוטלה", "Delete canceled"))
            onDismiss()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        title = { Text(str.t("מחיקה מאחסון המכשיר", "Delete from Device Storage?"), color = Color(0xFFFF8A80), fontWeight = FontWeight.ExtraBold) },
        text = {
            Text(
                if (tracksToDelete.size == 1) {
                    str.t("למחוק לצמיתות את הקובץ \"${tracksToDelete.first().title}\"?", "Permanently delete \"${tracksToDelete.first().title}\"?")
                } else {
                    str.t("למחוק לצמיתות ${tracksToDelete.size} קבצי שמע נבחרים מאחסון המכשיר?", "Permanently delete ${tracksToDelete.size} selected audio files from device storage?")
                },
                color = SpotifyWhite,
                fontSize = 14.sp
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val uris = resolvedPairs.map { it.second }
                    if (uris.isEmpty()) {
                        vm.notifyStatus(str.t("הקבצים לא נמצאו באחסון המכשיר", "Files could not be located on device"))
                        onDismiss()
                        return@Button
                    }
                    when (val res = LocalMediaFileOps.deleteMediaUris(context, uris)) {
                        is LocalMediaFileOps.FileActionResult.Success -> {
                            resolvedPairs.forEach { (trk, uri) -> vm.handleLocalAudioFileDeleted(trk.id, uri.toString()) }
                            vm.notifyStatus(str.t("נמחקו ${resolvedPairs.size} קבצים מהמכשיר", "Deleted ${resolvedPairs.size} file(s)"))
                            onCompleted()
                        }
                        is LocalMediaFileOps.FileActionResult.NeedsUserConsent -> {
                            consentLauncher.launch(res.request)
                        }
                        is LocalMediaFileOps.FileActionResult.Failed -> {
                            vm.notifyStatus(str.t("מחיקה נכשלה: ${res.reason}", "Delete failed: ${res.reason}"))
                            onDismiss()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White)
            ) { Text(str.t("מחק", "Delete"), fontWeight = FontWeight.ExtraBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str.cancel, color = SpotifySubtle) } }
    )
}

// =====================================================================
// SLEEK FULL-SCREEN VIDEO FILES & EDITOR STUDIO
// (Real Video Thumbnails, Folder Filters, Clean ⋮ Menus, Multi-Select Delete & Integrated Player)
// =====================================================================

@Composable
fun LocalVideoManagerFullScreenDialog(
    state: UiState,
    vm: AppViewModel,
    onOpenCinemaView: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()

    var videos by remember { mutableStateOf<List<LocalMediaFileItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearchField by remember { mutableStateOf(false) }
    var selectedFolder by remember { mutableStateOf("ALL") }
    var sortMode by remember { mutableStateOf(LocalMediaSortMode.RECENT) }

    var editMode by remember { mutableStateOf(false) }
    var selectedUris by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    var optionsItem by remember { mutableStateOf<LocalMediaFileItem?>(null) }
    var renameTarget by remember { mutableStateOf<LocalMediaFileItem?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var detailsTarget by remember { mutableStateOf<LocalMediaFileItem?>(null) }
    var confirmDeleteTargets by remember { mutableStateOf<List<LocalMediaFileItem>>(emptyList()) }
    var playingVideo by remember { mutableStateOf<LocalMediaFileItem?>(null) }

    var pendingDeleteTargets by remember { mutableStateOf<List<LocalMediaFileItem>>(emptyList()) }
    var pendingRenameTarget by remember { mutableStateOf<LocalMediaFileItem?>(null) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    fun reloadVideos() {
        isLoading = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { LocalMediaFileOps.queryAllLocalMedia(context, LocalMediaKind.VIDEO) }
            videos = loaded
            isLoading = false
            runCatching {
                if (DeviceVideoRepository.hasVideoPermission(context)) {
                    DeviceVideoRepository.scanDeviceVideos(context)
                }
            }
        }
    }

    LaunchedEffect(Unit) { reloadVideos() }

    LaunchedEffect(toastMsg) {
        if (toastMsg != null) {
            delay(3_000L)
            toastMsg = null
        }
    }

    val consentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val delList = pendingDeleteTargets
            val renItem = pendingRenameTarget
            if (delList.isNotEmpty()) {
                pendingDeleteTargets = emptyList()
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                    delList.forEach { runCatching { context.contentResolver.delete(it.uri, null, null) } }
                }
                toastMsg = str.t("נמחקו ${delList.size} קובצי וידאו!", "Deleted ${delList.size} video(s)!")
                selectedUris = emptySet()
                editMode = false
                if (playingVideo != null && delList.any { it.uri == playingVideo?.uri }) playingVideo = null
                reloadVideos()
            } else if (renItem != null) {
                pendingRenameTarget = null
                val (retryRes, _) = LocalMediaFileOps.renameMediaUri(context, renItem.uri, LocalMediaKind.VIDEO, renameInput)
                if (retryRes is LocalMediaFileOps.FileActionResult.Success) {
                    toastMsg = str.t("שם הסרטון עודכן!", "Video renamed!")
                    renameTarget = null
                    reloadVideos()
                } else {
                    toastMsg = str.t("לא ניתן היה לשנות את שם הסרטון", "Could not rename video")
                }
            }
        } else {
            pendingDeleteTargets = emptyList()
            pendingRenameTarget = null
            toastMsg = str.t("הפעולה בוטלה", "Action canceled")
        }
    }

    fun executeDelete(targets: List<LocalMediaFileItem>) {
        if (targets.isEmpty()) return
        when (val res = LocalMediaFileOps.deleteMediaUris(context, targets.map { it.uri })) {
            is LocalMediaFileOps.FileActionResult.Success -> {
                toastMsg = str.t("נמחקו ${targets.size} קובצי וידאו!", "Deleted ${targets.size} video(s)!")
                selectedUris = emptySet()
                editMode = false
                if (playingVideo != null && targets.any { it.uri == playingVideo?.uri }) playingVideo = null
                reloadVideos()
            }
            is LocalMediaFileOps.FileActionResult.NeedsUserConsent -> {
                pendingDeleteTargets = targets
                consentLauncher.launch(res.request)
            }
            is LocalMediaFileOps.FileActionResult.Failed -> {
                toastMsg = str.t("שגיאה במחיקה: ${res.reason}", "Delete error: ${res.reason}")
            }
        }
    }

    fun executeRename(item: LocalMediaFileItem) {
        val (res, _) = LocalMediaFileOps.renameMediaUri(context, item.uri, LocalMediaKind.VIDEO, renameInput)
        when (res) {
            is LocalMediaFileOps.FileActionResult.Success -> {
                toastMsg = str.t("שם הסרטון עודכן!", "Video renamed!")
                renameTarget = null
                reloadVideos()
            }
            is LocalMediaFileOps.FileActionResult.NeedsUserConsent -> {
                pendingRenameTarget = item
                consentLauncher.launch(res.request)
            }
            is LocalMediaFileOps.FileActionResult.Failed -> {
                toastMsg = str.t("שגיאה בשינוי שם: ${res.reason}", "Rename failed: ${res.reason}")
            }
        }
    }

    val folders = remember(videos) {
        videos.map { it.artistOrFolder.trim() }.filter { it.isNotBlank() }.distinct().take(12)
    }
    val totalSizeLabel = remember(videos) {
        val total = videos.sumOf { it.sizeBytes }
        when {
            total >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", total / (1024.0 * 1024.0 * 1024.0))
            total >= 1024L * 1024L -> String.format(Locale.US, "%.0f MB", total / (1024.0 * 1024.0))
            else -> "${total / 1024L} KB"
        }
    }
    val displayedVideos = remember(videos, searchQuery, selectedFolder, sortMode) {
        val q = searchQuery.trim()
        val byFolder = when (selectedFolder) {
            "ALL" -> videos
            "LONG" -> videos.filter { it.durationMs >= 10L * 60_000L }
            else -> videos.filter { it.artistOrFolder.equals(selectedFolder, ignoreCase = true) }
        }
        val filtered = if (q.isBlank()) byFolder else byFolder.filter {
            it.displayName.contains(q, true) || it.title.contains(q, true) || it.artistOrFolder.contains(q, true)
        }
        when (sortMode) {
            LocalMediaSortMode.RECENT -> filtered.sortedByDescending { it.dateModifiedSec }
            LocalMediaSortMode.NAME -> filtered.sortedBy { it.displayName.lowercase() }
            LocalMediaSortMode.SIZE_DESC -> filtered.sortedByDescending { it.sizeBytes }
            LocalMediaSortMode.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
        }
    }
    val selectedBytesLabel = remember(displayedVideos, selectedUris) {
        val bytes = displayedVideos.filter { it.uri in selectedUris }.sumOf { it.sizeBytes }
        when {
            bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes > 0L -> "${bytes / 1024L} KB"
            else -> ""
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(lgCanvasBg())
        ) {
            LiquidGlassAmbientBackdrop()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Clean Spotify-Style Top Header Bar
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        if (editMode) {
                            editMode = false
                            selectedUris = emptySet()
                        } else {
                            onDismiss()
                        }
                    }) {
                        Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            if (editMode) str.t("עריכת קובצי וידאו", "Edit Video Files")
                            else str.t("קובצי וידאו במכשיר", "Device Video Files"),
                            color = SpotifyWhite,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${videos.size} ${str.t("סרטונים", "videos")} • $totalSizeLabel",
                            color = SpotifySubtle,
                            fontSize = 11.5.sp
                        )
                    }
                    IconButton(onClick = { showSearchField = !showSearchField; if (!showSearchField) searchQuery = "" }) {
                        Icon(Icons.Rounded.Search, "Search", tint = if (showSearchField) SpotifyGreen else SpotifyWhite, modifier = Modifier.size(21.dp))
                    }
                    if (editMode) {
                        TextButton(onClick = { editMode = false; selectedUris = emptySet() }) {
                            Text(str.t("סיום", "Done"), color = SpotifyGreen, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                        }
                    } else {
                        IconButton(onClick = { editMode = true }) {
                            Icon(Icons.Rounded.Checklist, str.t("עריכה ובחירה מרובה", "Edit & Select"), tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                        }
                        if (onOpenCinemaView != null) {
                            IconButton(onClick = { onDismiss(); onOpenCinemaView() }) {
                                Icon(Icons.Rounded.Movie, str.t("מסך קולנוע", "Cinema View"), tint = SpotifyWhite, modifier = Modifier.size(21.dp))
                            }
                        }
                    }
                }

                // Inline Toast Banner
                toastMsg?.let { msg ->
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp)).background(lgHighlightTint())
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(msg, color = SpotifyGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Expandable Search Field
                if (showSearchField) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(str.t("חפש סרטון לפי שם או תיקייה...", "Search video by name or folder..."), fontSize = 13.sp) },
                        singleLine = true,
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                // Folder & Sort Filter Chips
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    item {
                        FilterChip(
                            selected = selectedFolder == "ALL",
                            onClick = { selectedFolder = "ALL" },
                            label = { Text(str.t("הכל (${videos.size})", "All (${videos.size})"), fontSize = 11.5.sp) }
                        )
                    }
                    if (videos.any { it.durationMs >= 10L * 60_000L }) {
                        item {
                            FilterChip(
                                selected = selectedFolder == "LONG",
                                onClick = { selectedFolder = "LONG" },
                                label = { Text(str.t("סרטים / ארוכים", "Movies / Long"), fontSize = 11.5.sp) }
                            )
                        }
                    }
                    items(folders, key = { "vf_$it" }) { fName ->
                        FilterChip(
                            selected = selectedFolder == fName,
                            onClick = { selectedFolder = fName },
                            label = { Text(fName.take(16), fontSize = 11.5.sp) }
                        )
                    }
                }

                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(LocalMediaSortMode.entries) { m ->
                        val sel = sortMode == m
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (sel) SpotifyGreen.copy(alpha = 0.2f) else SpotifyCard)
                                .clickable { sortMode = m }
                                .padding(horizontal = 11.dp, vertical = 5.dp)
                        ) {
                            Text(
                                m.label(isEn),
                                color = if (sel) SpotifyGreen else SpotifySubtle,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))

                // Main Video List
                if (isLoading) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = SpotifyGreen)
                    }
                } else if (displayedVideos.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(str.t("לא נמצאו קובצי וידאו תואמים", "No matching video files found"), color = SpotifySubtle, fontSize = 14.sp)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = if (editMode) 128.dp else 28.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(displayedVideos, key = { "vitem_${it.mediaId}_${it.uri}" }) { item ->
                            val isSel = item.uri in selectedUris
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (editMode && isSel) lgHighlightTint() else SpotifyDarkSurface)
                                    .clickable {
                                        if (editMode) {
                                            selectedUris = if (isSel) selectedUris - item.uri else selectedUris + item.uri
                                        } else {
                                            playingVideo = item
                                        }
                                    }
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (editMode) {
                                    Icon(
                                        imageVector = if (isSel) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = "Select",
                                        tint = if (isSel) SpotifyGreen else SpotifySubtle,
                                        modifier = Modifier.padding(end = 8.dp).size(22.dp)
                                    )
                                }

                                LocalVideoThumbnailBox(
                                    item = item,
                                    modifier = Modifier.width(96.dp).height(58.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        item.nameWithoutExtension.ifBlank { item.displayName },
                                        color = SpotifyWhite,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 2,
                                        lineHeight = 17.sp,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(3.dp))
                                    val meta = buildList {
                                        add(item.sizeLabel)
                                        if (item.artistOrFolder.isNotBlank()) add(item.artistOrFolder.take(18))
                                    }.joinToString(" • ")
                                    Text(meta, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }

                                if (editMode) {
                                    IconButton(
                                        onClick = { renameInput = item.nameWithoutExtension; renameTarget = item },
                                        modifier = Modifier.size(34.dp)
                                    ) { Icon(Icons.Rounded.Edit, "Rename", tint = SpotifyWhite, modifier = Modifier.size(18.dp)) }
                                    IconButton(
                                        onClick = { confirmDeleteTargets = listOf(item) },
                                        modifier = Modifier.size(34.dp)
                                    ) { Icon(Icons.Rounded.DeleteOutline, "Delete", tint = Color(0xFFFF8A80), modifier = Modifier.size(19.dp)) }
                                } else {
                                    IconButton(
                                        onClick = { optionsItem = item },
                                        modifier = Modifier.size(34.dp)
                                    ) { Icon(Icons.Rounded.MoreVert, "Options", tint = SpotifySubtle, modifier = Modifier.size(20.dp)) }
                                }
                            }
                        }
                    }
                }
            }

            // Sleek Floating Multi-Select Action Bar at Bottom when in Edit Mode
            if (editMode) {
                val lgBar = LocalLiquidGlass.current
                Surface(
                    color = if (lgBar.isActive) Color.Transparent else Color(0xF51A1F1D),
                    shape = RoundedCornerShape(if (lgBar.isActive) 20.dp else 18.dp),
                    border = if (lgBar.isActive) null else BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.35f)),
                    shadowElevation = if (lgBar.isActive) 0.dp else 12.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .then(if (lgBar.isActive) Modifier.liquidGlassSurface(cornerRadius = 20.dp, tintColor = Color(0xFF0E1A30), tintStrength = 0.56f) else Modifier)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (selectedUris.isNotEmpty()) {
                                    val freed = if (selectedBytesLabel.isNotBlank()) " • $selectedBytesLabel" else ""
                                    str.t("נבחרו ${selectedUris.size} סרטונים$freed", "${selectedUris.size} selected$freed")
                                } else {
                                    str.t("בחר סרטונים לעריכה או מחיקה", "Tap videos to edit or delete")
                                },
                                color = SpotifyWhite,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (selectedUris.size == displayedVideos.size && displayedVideos.isNotEmpty()) str.t("נקה", "None") else str.t("בחר הכל", "Select All"),
                                color = SpotifyGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.clickable {
                                    selectedUris = if (selectedUris.size == displayedVideos.size) emptySet()
                                    else displayedVideos.map { it.uri }.toSet()
                                }.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (selectedUris.size == 1) {
                                val onlyItem = displayedVideos.firstOrNull { it.uri in selectedUris }
                                OutlinedButton(
                                    onClick = {
                                        if (onlyItem != null) {
                                            renameInput = onlyItem.nameWithoutExtension
                                            renameTarget = onlyItem
                                        }
                                    },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.6f)),
                                    modifier = Modifier.weight(1f).height(38.dp)
                                ) {
                                    Icon(Icons.Rounded.Edit, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(str.t("שנה שם", "Rename"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Button(
                                onClick = {
                                    val targets = displayedVideos.filter { it.uri in selectedUris }
                                    if (targets.isNotEmpty()) confirmDeleteTargets = targets
                                },
                                enabled = selectedUris.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f).height(38.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    if (selectedUris.isNotEmpty()) str.t("מחק (${selectedUris.size})", "Delete (${selectedUris.size})")
                                    else str.t("מחק נבחרים", "Delete"),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    // Clean Spotify-Style 3-Dot Bottom Sheet for Single Video
    optionsItem?.let { item ->
        ModalBottomSheet(
            onDismissRequest = { optionsItem = null },
            containerColor = lgSheetBg(),
            contentColor = SpotifyWhite
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LocalVideoThumbnailBox(item = item, modifier = Modifier.width(68.dp).height(44.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.displayName, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${item.sizeLabel} • ${item.durationLabel}", color = SpotifySubtle, fontSize = 12.sp)
                    }
                }
                HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 12.dp))
                VideoActionRow(Icons.Rounded.PlayArrow, str.t("נגן סרטון", "Play Video"), SpotifyGreen) {
                    optionsItem = null; playingVideo = item
                }
                VideoActionRow(Icons.Rounded.Edit, str.t("שינוי שם קובץ וידאו", "Rename Video File"), SpotifyWhite) {
                    optionsItem = null; renameInput = item.nameWithoutExtension; renameTarget = item
                }
                VideoActionRow(Icons.Rounded.Share, str.t("שתף סרטון", "Share Video"), SpotifyWhite) {
                    optionsItem = null; LocalMediaFileOps.shareMediaFile(context, item.uri, item.mimeType, item.displayName)
                }
                VideoActionRow(Icons.Rounded.Info, str.t("פרטי קובץ (גודל, רזולוציה, נתיב)", "File Details (Size, Resolution, Path)"), SpotifyWhite) {
                    optionsItem = null; detailsTarget = item
                }
                VideoActionRow(Icons.Rounded.DeleteForever, str.t("מחק סרטון מהמכשיר", "Delete Video from Device"), Color(0xFFFF6B6B)) {
                    optionsItem = null; confirmDeleteTargets = listOf(item)
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    // Rename Dialog
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = lgSheetBg(),
            title = { Text(str.t("שינוי שם סרטון", "Rename Video"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = renameInput,
                        onValueChange = { renameInput = it },
                        label = { Text(str.t("שם הקובץ החדש", "New file name")) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (target.extensionWithDot.isNotBlank()) {
                        Text(str.t("הסיומת ${target.extensionWithDot} תישמר אוטומטית.", "Extension ${target.extensionWithDot} is preserved."), color = SpotifySubtle, fontSize = 11.5.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { executeRename(target) },
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent())
                ) { Text(str.save, fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    // Delete Confirmation Dialog
    if (confirmDeleteTargets.isNotEmpty()) {
        val count = confirmDeleteTargets.size
        val firstName = confirmDeleteTargets.first().displayName
        AlertDialog(
            onDismissRequest = { confirmDeleteTargets = emptyList() },
            containerColor = lgSheetBg(),
            title = { Text(str.t("מחיקה מאחסון המכשיר", "Delete from Device Storage?"), color = Color(0xFFFF8A80), fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    if (count == 1) str.t("למחוק לצמיתות את הסרטון \"$firstName\"?", "Permanently delete \"$firstName\"?")
                    else str.t("למחוק לצמיתות $count סרטונים נבחרים מאחסון המכשיר?", "Permanently delete $count selected videos from device storage?"),
                    color = SpotifyWhite,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val list = confirmDeleteTargets
                        confirmDeleteTargets = emptyList()
                        executeDelete(list)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF5252), contentColor = Color.White)
                ) { Text(str.t("מחק", "Delete"), fontWeight = FontWeight.ExtraBold) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteTargets = emptyList() }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    // Details Dialog
    detailsTarget?.let { item ->
        AlertDialog(
            onDismissRequest = { detailsTarget = null },
            containerColor = lgSheetBg(),
            title = { Text(str.t("פרטי קובץ וידאו", "Video File Details"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailInfoLine(str.t("שם קובץ", "File Name"), item.displayName)
                    DetailInfoLine(str.t("תיקייה / נתיב", "Path"), item.relativePath.ifBlank { item.artistOrFolder.ifBlank { str.t("אחסון מקומי", "Local Storage") } })
                    DetailInfoLine(str.t("גודל", "Size"), item.sizeLabel)
                    if (item.durationMs > 0L) DetailInfoLine(str.t("אורך", "Duration"), item.durationLabel)
                    if (item.width > 0 && item.height > 0) DetailInfoLine(str.t("רזולוציה", "Resolution"), "${item.width} × ${item.height}")
                    DetailInfoLine(str.t("פורמט", "Format"), item.mimeType)
                    val dt = LocalMediaFileOps.formatDate(item.dateModifiedSec)
                    if (dt.isNotBlank()) DetailInfoLine(str.t("תאריך שינוי", "Modified"), dt)
                }
            },
            confirmButton = { TextButton(onClick = { detailsTarget = null }) { Text(str.t("סגור", "Close"), color = SpotifyGreen, fontWeight = FontWeight.Bold) } }
        )
    }

    // Built-In Video Player with Clean Edit Controls
    playingVideo?.let { vid ->
        LocalVideoQuickPlayerWithEditDialog(
            item = vid,
            str = str,
            onRename = { renameInput = vid.nameWithoutExtension; renameTarget = vid },
            onShare = { LocalMediaFileOps.shareMediaFile(context, vid.uri, vid.mimeType, vid.displayName) },
            onDetails = { detailsTarget = vid },
            onDelete = { confirmDeleteTargets = listOf(vid) },
            onDismiss = { playingVideo = null }
        )
    }
}

@Composable
private fun VideoActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}
