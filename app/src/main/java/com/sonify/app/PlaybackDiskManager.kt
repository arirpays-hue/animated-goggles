@file:androidx.annotation.OptIn(UnstableApi::class)

package com.sonify.app

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class PlaybackDiskStats(
    val usedMb: Float,
    val limitMb: Int,
    val cachedItemsCount: Int
)

/**
 * Dedicated Playback Disk Manager for instant track-to-track transitions.
 * Manages both ExoPlayer's SimpleCache (keyed safely by Track ID + itag so seeking never corrupts)
 * and instant-start local disk audio files under a single user-configurable MB quota (100MB–4GB).
 * Completely separate from permanent Offline Downloads!
 */
object PlaybackDiskManager {

    private const val PREFS_NAME = "sonify_prefs"
    private const val KEY_LIMIT_MB = "playback_disk_limit_mb"
    const val DEFAULT_LIMIT_MB = 500
    const val MIN_LIMIT_MB = 100
    const val MAX_LIMIT_MB = 4096

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var cacheInstance: SimpleCache? = null
    @Volatile private var configuredLimitMb: Int = DEFAULT_LIMIT_MB
    @Volatile private var activeCacheWriter: CacheWriter? = null
    @Volatile private var quotaEnforceJob: Job? = null
    private val cacheLock = Any()
    private val activePrewarm = AtomicBoolean(false)

    /**
     * Format-safe cache key: includes YouTube `itag` when present so seeking across byte ranges
     * never mixes m4a/aac bytes with webm/opus bytes under the same track ID.
     */
    fun cacheKeyFor(trackId: String, audioUrl: String = ""): String {
        val safeId = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val itag = Regex("[?&]itag=(\\d+)").find(audioUrl)?.groupValues?.get(1)
        return if (!itag.isNullOrBlank()) "sonify_track_${safeId}_i$itag" else "sonify_track_$safeId"
    }

    fun getLimitMb(context: Context): Int {
        val saved = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_LIMIT_MB, DEFAULT_LIMIT_MB)
            .coerceIn(MIN_LIMIT_MB, MAX_LIMIT_MB)
        configuredLimitMb = saved
        return saved
    }

    /**
     * Updates the disk quota safely without blocking the Main/UI thread when dragging the slider;
     * debounces and runs LRU eviction asynchronously on Dispatchers.IO.
     */
    fun setLimitMb(context: Context, limitMb: Int) {
        val clamped = limitMb.coerceIn(MIN_LIMIT_MB, MAX_LIMIT_MB)
        configuredLimitMb = clamped
        val appCtx = context.applicationContext
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LIMIT_MB, clamped)
            .apply()
        quotaEnforceJob?.cancel()
        quotaEnforceJob = ioScope.launch {
            delay(350L)
            enforceQuotaNow(appCtx, clamped)
        }
    }

    fun exoCacheDir(context: Context): File =
        File(context.applicationContext.cacheDir, "exo_stream_cache").apply { if (!exists()) mkdirs() }

    fun instantDiskDir(context: Context): File =
        File(context.applicationContext.cacheDir, "stream_precache").apply { if (!exists()) mkdirs() }

    fun getInstantAudioFile(context: Context, trackId: String): File {
        val safe = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(instantDiskDir(context), "$safe.cache")
    }

    fun getSimpleCache(context: Context): SimpleCache {
        return cacheInstance ?: synchronized(cacheLock) {
            cacheInstance ?: run {
                val limitMb = getLimitMb(context)
                val maxBytes = limitMb.toLong() * 1024L * 1024L
                val dir = exoCacheDir(context)
                val db = StandaloneDatabaseProvider(context.applicationContext)
                SimpleCache(dir, LeastRecentlyUsedCacheEvictor(maxBytes), db).also { cacheInstance = it }
            }
        }
    }

    fun isTrackWarmedOnDisk(context: Context, trackId: String): Boolean {
        val instant = getInstantAudioFile(context, trackId)
        if (instant.exists() && instant.length() > 48_000L) return true
        // Fast path: if SimpleCache isn't initialized yet and exo_stream_cache dir has no cached files, return false in ~0ms
        val existingCache = cacheInstance
        if (existingCache == null) {
            val dir = File(context.applicationContext.cacheDir, "exo_stream_cache")
            if (!dir.exists() || dir.listFiles().isNullOrEmpty()) return false
        }
        return runCatching {
            val cache = existingCache ?: getSimpleCache(context)
            val prefix = "sonify_track_${trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")}"
            cache.keys.any { k ->
                k.startsWith(prefix) && cache.getCachedBytes(k, 0L, 512L * 1024L) >= 131_072L
            }
        }.getOrDefault(false)
    }

    fun buildCacheDataSourceFactory(
        context: Context,
        userAgent: String,
        cookie: String? = null
    ): CacheDataSource.Factory {
        val headers = mutableMapOf<String, String>()
        if (!cookie.isNullOrBlank()) headers["Cookie"] = cookie
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(userAgent)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(8_000)
            .setReadTimeoutMs(12_000)
            .setDefaultRequestProperties(headers)
        val upstream = DefaultDataSource.Factory(context.applicationContext, httpFactory)
        return CacheDataSource.Factory()
            .setCache(getSimpleCache(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun cancelActivePrewarm() {
        runCatching { activeCacheWriter?.cancel() }
        activeCacheWriter = null
    }

    /**
     * Streams the first ~2.2MB of an upcoming track into ExoPlayer's SimpleCache under its
     * format-safe cache key. Serialized via `activePrewarm` and cancellable when switching tracks.
     */
    fun prewarmTrackHeadOnDisk(
        context: Context,
        trackId: String,
        audioUrl: String,
        userAgent: String,
        cookie: String? = null,
        maxBytes: Long = 2_200_000L
    ): Boolean {
        if (audioUrl.startsWith("file:") || audioUrl.startsWith("content:") || audioUrl.contains(".m3u8", true)) return false
        if (isTrackWarmedOnDisk(context, trackId)) return true
        if (!activePrewarm.compareAndSet(false, true)) return false
        return try {
            val cache = getSimpleCache(context)
            val key = cacheKeyFor(trackId, audioUrl)
            val dataSource = buildCacheDataSourceFactory(context, userAgent, cookie).createDataSource()
            val dataSpec = DataSpec.Builder()
                .setUri(Uri.parse(audioUrl))
                .setKey(key)
                .setPosition(0L)
                .setLength(maxBytes)
                .build()
            val writer = CacheWriter(dataSource, dataSpec, ByteArray(32 * 1024)) { _, _, _ ->
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedException("Prewarm interrupted")
                }
            }
            activeCacheWriter = writer
            writer.cache()
            enforceQuotaNow(context, getLimitMb(context))
            cache.getCachedBytes(key, 0L, maxBytes) > 96_000L
        } catch (ce: CancellationException) {
            runCatching { activeCacheWriter?.cancel() }
            throw ce
        } catch (_: Throwable) {
            false
        } finally {
            activeCacheWriter = null
            activePrewarm.set(false)
        }
    }

    /**
     * Enforces the user-selected Playback Disk limit immediately using TRUE LRU eviction
     * (oldest `lastTouchTimestamp` evicted first so the actively playing song is never deleted!).
     */
    fun enforceQuotaNow(context: Context, limitMb: Int = getLimitMb(context)) {
        runCatching {
            val maxBytes = limitMb.toLong().coerceIn(MIN_LIMIT_MB.toLong(), MAX_LIMIT_MB.toLong()) * 1024L * 1024L
            var total = dirSizeBytes(instantDiskDir(context)) + dirSizeBytes(exoCacheDir(context))
            if (total <= maxBytes) return

            val instantFiles = instantDiskDir(context)
                .listFiles()
                ?.filter { it.isFile }
                ?.sortedBy { it.lastModified() }
                .orEmpty()
            for (f in instantFiles) {
                if (total <= maxBytes) break
                val len = f.length()
                if (f.delete()) total -= len
            }

            if (total > maxBytes) {
                val cache = cacheInstance ?: return
                val lruOrderedKeys = cache.keys
                    .map { k ->
                        val spans = runCatching { cache.getCachedSpans(k) }.getOrNull().orEmpty()
                        val lastTouched = spans.maxOfOrNull { it.lastTouchTimestamp } ?: 0L
                        val bytes = spans.sumOf { it.length }
                        Triple(k, lastTouched, bytes)
                    }
                    .sortedBy { it.second } // Oldest accessed first!

                for ((k, _, spansBytes) in lruOrderedKeys) {
                    if (total <= (maxBytes * 9L) / 10L) break
                    runCatching { cache.removeResource(k) }
                    total = (total - spansBytes).coerceAtLeast(0L)
                }
            }
        }
    }

    fun getDiskStats(context: Context): PlaybackDiskStats {
        val limitMb = getLimitMb(context)
        val instantDir = instantDiskDir(context)
        val exoDir = exoCacheDir(context)
        val instantBytes = dirSizeBytes(instantDir)
        val exoBytes = dirSizeBytes(exoDir)
        val usedMb = (instantBytes + exoBytes) / (1024f * 1024f)

        val instantIds = instantDir.listFiles()
            ?.filter { it.isFile && it.extension == "cache" && it.length() > 16_384 }
            ?.map { it.nameWithoutExtension }
            ?.toSet()
            .orEmpty()

        val exoCount = runCatching {
            val live = cacheInstance
            if (live != null) {
                live.keys.map { k -> k.removePrefix("sonify_track_").substringBefore("_i") }.toSet().size
            } else {
                // Count cached .exo data files safely without blocking UI thread on SimpleCache DB init
                countExoFiles(exoDir)
            }
        }.getOrDefault(0)

        return PlaybackDiskStats(
            usedMb = usedMb,
            limitMb = limitMb,
            cachedItemsCount = maxOf(instantIds.size, exoCount)
        )
    }

    fun clearPlaybackDisk(context: Context) {
        quotaEnforceJob?.cancel()
        cancelActivePrewarm()
        runCatching {
            instantDiskDir(context).listFiles()?.forEach { it.delete() }
        }
        runCatching {
            val c = cacheInstance ?: getSimpleCache(context)
            c.keys.toList().forEach { key -> runCatching { c.removeResource(key) } }
        }
    }

    private fun countExoFiles(f: File): Int {
        if (!f.exists()) return 0
        if (!f.isDirectory) return if (f.name.endsWith(".exo") && f.length() > 16_384L) 1 else 0
        return f.listFiles()?.sumOf { countExoFiles(it) } ?: 0
    }

    private fun dirSizeBytes(f: File): Long {
        if (!f.exists()) return 0L
        return if (f.isDirectory) f.listFiles()?.sumOf { dirSizeBytes(it) } ?: 0L else f.length()
    }
}

object AudioCacheHolder {
    fun cacheKeyFor(trackId: String): String = PlaybackDiskManager.cacheKeyFor(trackId)
    fun isTrackWarmed(context: Context, trackId: String): Boolean = PlaybackDiskManager.isTrackWarmedOnDisk(context, trackId)
    fun clearAllEntries() {
        PlaybackDiskManager.cancelActivePrewarm()
    }
}
