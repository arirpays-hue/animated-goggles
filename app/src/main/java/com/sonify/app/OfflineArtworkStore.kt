package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * Permanent Offline Track Artwork Manager:
 * Automatically downloads & caches each downloaded track's high-resolution cover image
 * inside `filesDir/offline_artwork/<trackId>.jpg` so downloaded tracks display crisp covers
 * in Library, Player, Notifications, Lockscreen & Widgets even with 0 internet connection!
 */
object OfflineArtworkStore {

    private const val DIR_NAME = "offline_artwork"
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    private val artHttp = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(11, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private fun artDir(context: Context): File =
        File(context.applicationContext.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    private fun safeKey(trackId: String): String =
        trackId.trim().replace(Regex("[^a-zA-Z0-9_-]"), "_")

    fun getLocalArtworkFile(context: Context, trackId: String): File? {
        if (trackId.isBlank()) return null
        val f = File(artDir(context), "${safeKey(trackId)}.jpg")
        return if (f.exists() && f.length() > 512L) f else null
    }

    fun getLocalArtworkUri(context: Context, trackId: String): String? =
        getLocalArtworkFile(context, trackId)?.toURI()?.toString()

    fun hasOfflineArtwork(context: Context, trackId: String): Boolean =
        getLocalArtworkFile(context, trackId) != null

    fun countSavedArtworks(context: Context): Int =
        artDir(context).listFiles()?.count { it.isFile && it.length() > 512L } ?: 0

    fun getTotalArtworkSizeMb(context: Context): Float {
        val bytes = artDir(context).listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
        return bytes / (1024f * 1024f)
    }

    fun deleteArtwork(context: Context, trackId: String) {
        if (trackId.isBlank()) return
        runCatching {
            File(artDir(context), "${safeKey(trackId)}.jpg").delete()
            _version.value = _version.value + 1
        }
    }

    fun deleteAllArtwork(context: Context) {
        runCatching {
            artDir(context).listFiles()?.forEach { it.delete() }
            _version.value = _version.value + 1
        }
    }

    /**
     * Downloads and saves a compact, crisp 500x500 max JPEG cover for the track.
     * Tries upgraded URL -> raw URL -> YouTube hqdefault -> mqdefault so it almost never fails.
     */
    suspend fun downloadArtworkForTrack(context: Context, track: Track): Boolean = withContext(Dispatchers.IO) {
        if (track.id.isBlank()) return@withContext false
        if (hasOfflineArtwork(context, track.id)) return@withContext true

        val raw = track.artworkUrl.trim().let {
            when {
                it.startsWith("//") -> "https:$it"
                it.startsWith("http://") -> it.replaceFirst("http://", "https://")
                else -> it
            }
        }
        val candidates = buildList {
            if (raw.startsWith("http")) {
                val up = upgradeArtworkUrlGlobal(raw)
                add(up)
                if (raw != up) add(raw)
                if (up.contains("/maxresdefault.jpg")) add(up.replace("/maxresdefault.jpg", "/hqdefault.jpg"))
            }
            if (track.id.length == 11) {
                add("https://i.ytimg.com/vi/${track.id}/hqdefault.jpg")
                add("https://i.ytimg.com/vi/${track.id}/mqdefault.jpg")
            }
        }.distinct()

        for (url in candidates) {
            val saved = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
                    .build()
                artHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val bytes = resp.body?.bytes() ?: return@use false
                    if (bytes.size < 512) return@use false
                    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use false
                    val maxDim = 540
                    val finalBmp = if (decoded.width > maxDim || decoded.height > maxDim) {
                        val scale = maxDim.toFloat() / max(decoded.width, decoded.height).toFloat()
                        val w = (decoded.width * scale).toInt().coerceAtLeast(1)
                        val h = (decoded.height * scale).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(decoded, w, h, true).also {
                            if (it !== decoded) decoded.recycle()
                        }
                    } else decoded

                    val target = File(artDir(context), "${safeKey(track.id)}.jpg")
                    val tmp = File(artDir(context), "${safeKey(track.id)}.tmp")
                    FileOutputStream(tmp).use { out ->
                        finalBmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
                    }
                    finalBmp.recycle()
                    if (tmp.exists() && tmp.length() > 512L) {
                        if (target.exists()) target.delete()
                        tmp.renameTo(target)
                        _version.value = _version.value + 1
                        true
                    } else {
                        tmp.delete()
                        false
                    }
                }
            }.getOrDefault(false)
            if (saved) return@withContext true
        }
        false
    }
}
