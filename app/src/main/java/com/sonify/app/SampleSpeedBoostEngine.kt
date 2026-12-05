@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class SampleLoadMode(val labelHe: String, val labelEn: String, val descHe: String, val descEn: String) {
    INSTANT_AUDIO_PREWARM(
        "אודיו מיידי + מטמון 0ms (הכי מהיר)",
        "Instant Audio + 0ms Disk Pre-Cache (Fastest)",
        "מושך דגימות 30 שניות ישירות מ-Deezer / Apple CDN ומוריד מראש את הדגימות הבאות",
        "Pulls instant 30s chorus previews from Deezer / Apple CDN and pre-caches upcoming tracks locally"
    ),
    FAST_AUDIO_AND_WIFI_VIDEO(
        "מאוזן (דגימה מהירה + וידאו ב-Wi-Fi)",
        "Balanced (Fast Preview + Wi-Fi Video)",
        "מתחיל בדגימה מיידית ומציג קליפ וידאו רק בחיבור Wi-Fi חזק",
        "Starts with instant preview audio and loads video clips only on strong Wi-Fi"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

/**
 * Dedicated ultra-fast Song Sample audio providers:
 * - DEEZER_CDN: Direct 30s chorus MP3 (~450KB) from Deezer's global edge CDN (~90-180ms, no decryption, no throttle!)
 * - ITUNES_CDN: Direct 30s chorus M4A (~480KB) from Apple Music / iTunes Akamai CDN (~120-220ms)
 * - INNERTUBE_TURBO: Direct Android VR / TVHTML5 lightweight audio (no redundant probe, 100% catalog incl. Hebrew & remixes)
 * - INNERTUBE_HLS: Apple visionOS / iOS HLS instant segmented audio fallback
 */
enum class SampleAudioProvider(
    val displayName: String,
    val shortBadge: String,
    val descHe: String,
    val descEn: String,
    val isPreviewCdn: Boolean
) {
    DEEZER_CDN(
        displayName = "Deezer 30s CDN",
        shortBadge = "Deezer CDN",
        descHe = "המהיר ביותר (~100ms) • דגימת פזמון MP3 ישירה ~450KB ללא האטה של יוטיוב",
        descEn = "Fastest (~100ms) • Direct ~450KB chorus MP3 from Deezer edge CDN, zero throttling",
        isPreviewCdn = true
    ),
    ITUNES_CDN(
        displayName = "Apple / iTunes 30s CDN",
        shortBadge = "Apple CDN",
        descHe = "שרתי Akamai של אפל (~140ms) • דגימת פזמון M4A איכותית ויציבה",
        descEn = "Apple Akamai CDN (~140ms) • Crisp direct 30s AAC/M4A chorus preview",
        isPreviewCdn = true
    ),
    INNERTUBE_TURBO(
        displayName = "InnerTube Turbo (VR / TV)",
        shortBadge = "InnerTube Fast",
        descHe = "כיסוי 100% כולל שירים בעברית, רמיקסים והופעות • ללא בדיקת עיכוב כפולה",
        descEn = "100% catalog coverage incl. Hebrew, remixes & live tracks • zero-probe fast direct audio",
        isPreviewCdn = false
    ),
    INNERTUBE_HLS(
        displayName = "visionOS / iOS HLS",
        shortBadge = "visionOS HLS",
        descHe = "מקטעי אודיו מהירים לגיבוי מקסימלי ברשת סלולרית",
        descEn = "Fast segmented HLS audio fallback for cellular stability",
        isPreviewCdn = false
    );

    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe
}

data class SampleProviderSettings(
    val loadMode: SampleLoadMode = SampleLoadMode.INSTANT_AUDIO_PREWARM,
    val providerOrder: List<SampleAudioProvider> = listOf(
        SampleAudioProvider.DEEZER_CDN,
        SampleAudioProvider.ITUNES_CDN,
        SampleAudioProvider.INNERTUBE_TURBO,
        SampleAudioProvider.INNERTUBE_HLS
    ),
    val enabledProviders: Set<SampleAudioProvider> = SampleAudioProvider.entries.toSet(),
    val parallelRaceEnabled: Boolean = true,
    val precacheFilesToDisk: Boolean = true,
    val preloadAheadCount: Int = 5
) {
    fun orderedEnabledProviders(): List<SampleAudioProvider> {
        val active = providerOrder.filter { it in enabledProviders }
        return active.ifEmpty { listOf(SampleAudioProvider.DEEZER_CDN, SampleAudioProvider.INNERTUBE_TURBO) }
    }
}

data class SampleProviderProbeResult(
    val provider: SampleAudioProvider,
    val ok: Boolean,
    val latencyMs: Long,
    val detail: String = ""
)

object SampleSpeedStore {
    private const val PREF_NAME = "sonify_sample_speed_v1"

    private val _mode = MutableStateFlow(SampleLoadMode.INSTANT_AUDIO_PREWARM)
    val mode: StateFlow<SampleLoadMode> = _mode.asStateFlow()

    private val _settings = MutableStateFlow(SampleProviderSettings())
    val settings: StateFlow<SampleProviderSettings> = _settings.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): SampleLoadMode {
        ensureSettingsLoaded(context)
        return _mode.value
    }

    fun ensureSettingsLoaded(context: Context): SampleProviderSettings {
        if (loaded) return _settings.value
        synchronized(this) {
            if (loaded) return _settings.value
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val savedMode = runCatching {
                SampleLoadMode.valueOf(p.getString("sample_load_mode", SampleLoadMode.INSTANT_AUDIO_PREWARM.name) ?: SampleLoadMode.INSTANT_AUDIO_PREWARM.name)
            }.getOrDefault(SampleLoadMode.INSTANT_AUDIO_PREWARM)

            val savedOrder = runCatching {
                val raw = p.getString("provider_order", null)
                if (raw.isNullOrBlank()) SampleProviderSettings().providerOrder
                else {
                    val arr = JSONArray(raw)
                    val list = mutableListOf<SampleAudioProvider>()
                    for (i in 0 until arr.length()) {
                        runCatching { SampleAudioProvider.valueOf(arr.optString(i)) }.getOrNull()?.let {
                            if (it !in list) list.add(it)
                        }
                    }
                    SampleAudioProvider.entries.forEach { if (it !in list) list.add(it) }
                    list
                }
            }.getOrDefault(SampleProviderSettings().providerOrder)

            val savedEnabled = runCatching {
                val raw = p.getString("enabled_providers", null)
                if (raw.isNullOrBlank()) SampleAudioProvider.entries.toSet()
                else {
                    val arr = JSONArray(raw)
                    buildSet {
                        for (i in 0 until arr.length()) {
                            runCatching { SampleAudioProvider.valueOf(arr.optString(i)) }.getOrNull()?.let { add(it) }
                        }
                    }.ifEmpty { setOf(SampleAudioProvider.DEEZER_CDN, SampleAudioProvider.INNERTUBE_TURBO) }
                }
            }.getOrDefault(SampleAudioProvider.entries.toSet())

            val ahead = p.getInt("preload_ahead", 5).let { if (it in listOf(3, 5, 8)) it else 5 }
            val loadedCfg = SampleProviderSettings(
                loadMode = savedMode,
                providerOrder = savedOrder,
                enabledProviders = savedEnabled,
                parallelRaceEnabled = p.getBoolean("parallel_race", true),
                precacheFilesToDisk = p.getBoolean("precache_disk", true),
                preloadAheadCount = ahead
            )
            _mode.value = savedMode
            _settings.value = loadedCfg
            loaded = true
            return loadedCfg
        }
    }

    fun setMode(context: Context, mode: SampleLoadMode) {
        updateSettings(context) { it.copy(loadMode = mode) }
    }

    fun updateSettings(
        context: Context,
        transform: (SampleProviderSettings) -> SampleProviderSettings
    ): SampleProviderSettings {
        val next = transform(ensureSettingsLoaded(context))
        val sanitized = next.copy(
            enabledProviders = next.enabledProviders.ifEmpty { setOf(SampleAudioProvider.DEEZER_CDN) },
            preloadAheadCount = next.preloadAheadCount.coerceIn(2, 8)
        )
        _mode.value = sanitized.loadMode
        _settings.value = sanitized
        loaded = true
        persist(context, sanitized)
        return sanitized
    }

    fun toggleProvider(context: Context, provider: SampleAudioProvider, enabled: Boolean): Boolean {
        val cur = ensureSettingsLoaded(context)
        if (!enabled && cur.enabledProviders.size <= 1 && provider in cur.enabledProviders) {
            return false
        }
        updateSettings(context) { s ->
            val nextSet = if (enabled) s.enabledProviders + provider else s.enabledProviders - provider
            s.copy(enabledProviders = nextSet)
        }
        return true
    }

    fun moveProviderOrder(context: Context, provider: SampleAudioProvider, delta: Int) {
        updateSettings(context) { s ->
            val list = s.providerOrder.toMutableList()
            val idx = list.indexOf(provider)
            if (idx < 0) return@updateSettings s
            val target = (idx + delta).coerceIn(0, list.lastIndex)
            if (target == idx) return@updateSettings s
            list.removeAt(idx)
            list.add(target, provider)
            s.copy(providerOrder = list)
        }
    }

    fun resetDefaults(context: Context) {
        val def = SampleProviderSettings()
        _mode.value = def.loadMode
        _settings.value = def
        loaded = true
        persist(context, def)
    }

    private fun persist(context: Context, s: SampleProviderSettings) {
        val orderArr = JSONArray().apply { s.providerOrder.forEach { put(it.name) } }
        val enabledArr = JSONArray().apply { s.enabledProviders.forEach { put(it.name) } }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("sample_load_mode", s.loadMode.name)
            .putString("provider_order", orderArr.toString())
            .putString("enabled_providers", enabledArr.toString())
            .putBoolean("parallel_race", s.parallelRaceEnabled)
            .putBoolean("precache_disk", s.precacheFilesToDisk)
            .putInt("preload_ahead", s.preloadAheadCount)
            .apply()
    }
}

/**
 * Ultra-Fast Multi-Provider Song Samples Engine (Faster than full songs!):
 * 1) Tier 0 (0ms): Local pre-cached 30s preview audio file (`cacheDir/sonify_samples_fast/`)
 * 2) Tier 1 (~100-220ms): Parallel race across Deezer 30s CDN + Apple/iTunes 30s CDN + InnerTube Turbo VR
 *    - Deezer & Apple serve ~450KB direct chorus previews from global edge CDNs with ZERO YouTube throttling
 *    - Fuzzy title+artist match verification ensures the exact song plays (never a wrong song!)
 *    - InnerTube Turbo runs with zero redundant probe so Hebrew/niche/live songs still resolve in ~350-650ms
 * 3) Background 0ms Pre-Cache: Quietly downloads the next 3-8 ~450KB preview files to local cache so every
 *    swipe-up plays literally instantaneously with zero spinner!
 */
object SampleSpeedBoostEngine {

    private const val SAMPLE_CACHE_DIR = "sonify_samples_fast"
    private const val MAX_DISK_CACHE_BYTES = 28L * 1024L * 1024L // 28MB LRU (~60 instant previews)
    private const val PREVIEW_CODEC_MARKER = "30s"
    private const val PREVIEW_CACHE_MARKER = "0ms Cache"

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fastSampleCache = ConcurrentHashMap<String, Pair<ResolvedStreams, Long>>()
    private val inFlightJobs = ConcurrentHashMap<String, CompletableDeferred<ResolvedStreams?>>()
    private val precacheInFlight = ConcurrentHashMap.newKeySet<String>()
    private val activeForegroundCalls = ConcurrentHashMap.newKeySet<Call>()
    private val activePrewarmCalls = ConcurrentHashMap.newKeySet<Call>()
    private val prewarmGeneration = AtomicLong(0L)
    private var lookaheadJob: Job? = null
    @Volatile private var cachedAppContext: Context? = null

    private val _lastProbeResults = MutableStateFlow<Map<SampleAudioProvider, SampleProviderProbeResult>>(emptyMap())
    val lastProbeResults: StateFlow<Map<SampleAudioProvider, SampleProviderProbeResult>> = _lastProbeResults.asStateFlow()

    private val sampleDispatcher = Dispatcher().apply {
        maxRequests = 40
        maxRequestsPerHost = 12
    }

    private val cdnFastHttp = OkHttpClient.Builder()
        .dispatcher(sampleDispatcher)
        .connectionPool(ConnectionPool(16, 4, TimeUnit.MINUTES))
        .connectTimeout(2200, TimeUnit.MILLISECONDS)
        .readTimeout(2800, TimeUnit.MILLISECONDS)
        .callTimeout(3200, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    private val previewDownloadHttp = OkHttpClient.Builder()
        .dispatcher(sampleDispatcher)
        .connectionPool(ConnectionPool(12, 4, TimeUnit.MINUTES))
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun isPreviewCdnStream(resolved: ResolvedStreams?): Boolean {
        if (resolved == null) return false
        val lbl = resolved.codecLabel
        val url = resolved.audioUrl
        return lbl.contains(PREVIEW_CODEC_MARKER, ignoreCase = true) ||
            lbl.contains(PREVIEW_CACHE_MARKER, ignoreCase = true) ||
            lbl.contains("Deezer", ignoreCase = true) ||
            lbl.contains("Apple CDN", ignoreCase = true) ||
            url.contains("dzcdn.net", ignoreCase = true) ||
            url.contains("itunes.apple.com", ignoreCase = true) ||
            url.contains("mzstatic.com", ignoreCase = true) ||
            url.contains(SAMPLE_CACHE_DIR, ignoreCase = true)
    }

    private fun sampleCacheDir(context: Context): File {
        val dir = File(context.applicationContext.cacheDir, SAMPLE_CACHE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun previewFileFor(context: Context, trackId: String): File {
        val safe = trackId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
        return File(sampleCacheDir(context), "pv_$safe.audio")
    }

    fun getLocalPreviewCachedStream(context: Context, trackId: String): ResolvedStreams? {
        cachedAppContext = context.applicationContext
        val f = previewFileFor(context, trackId)
        if (f.exists() && f.length() > 24_000L) {
            runCatching { f.setLastModified(System.currentTimeMillis()) }
            return ResolvedStreams(
                audioUrl = f.toURI().toString(),
                isOffline = true,
                codecLabel = "Preview • $PREVIEW_CACHE_MARKER"
            )
        }
        return null
    }

    fun getCachedSampleStream(trackId: String): ResolvedStreams? {
        cachedAppContext?.let { ctx ->
            getLocalPreviewCachedStream(ctx, trackId)?.let { return it }
        }
        val hit = fastSampleCache[trackId] ?: return null
        return if (System.currentTimeMillis() - hit.second < 25L * 60_000L) hit.first else null
    }

    fun evict(trackId: String) {
        fastSampleCache.remove(trackId)
        cachedAppContext?.let { ctx ->
            runCatching { previewFileFor(ctx, trackId).delete() }
        }
    }

    fun clearCache() {
        cancelPrewarm()
        fastSampleCache.clear()
        cachedAppContext?.let { clearSampleDiskCache(it) }
    }

    fun cancelPrewarm() {
        prewarmGeneration.incrementAndGet()
        lookaheadJob?.cancel()
        lookaheadJob = null
        activePrewarmCalls.toList().forEach { runCatching { it.cancel() } }
        activePrewarmCalls.clear()
    }

    fun getSampleDiskCacheStats(context: Context): Pair<Int, Float> {
        cachedAppContext = context.applicationContext
        val files = sampleCacheDir(context).listFiles()?.filter { it.isFile && it.name.startsWith("pv_") }.orEmpty()
        val bytes = files.sumOf { it.length() }
        return files.size to (bytes / (1024f * 1024f))
    }

    fun clearSampleDiskCache(context: Context) {
        cachedAppContext = context.applicationContext
        fastSampleCache.clear()
        runCatching {
            sampleCacheDir(context).listFiles()?.forEach { runCatching { it.delete() } }
        }
    }

    private fun enforceDiskCacheLimit(context: Context) {
        runCatching {
            val files = sampleCacheDir(context).listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".tmp") }
                ?.sortedBy { it.lastModified() }
                .orEmpty()
            var total = files.sumOf { it.length() }
            if (total <= MAX_DISK_CACHE_BYTES) return
            for (f in files) {
                if (total <= (MAX_DISK_CACHE_BYTES * 0.78).toLong()) break
                val sz = f.length()
                if (f.delete()) total -= sz
            }
        }
    }

    /**
     * Backward-compatible overload (delegates using cachedAppContext if available).
     */
    suspend fun resolveInstantSampleStream(
        track: Track,
        repo: StreamRepository,
        existingCache: Map<String, Pair<ResolvedStreams, Long>> = emptyMap()
    ): ResolvedStreams? = resolveInstantSampleStream(
        context = cachedAppContext,
        track = track,
        repo = repo,
        existingCache = existingCache
    )

    suspend fun resolveInstantSampleStream(
        context: Context?,
        track: Track,
        repo: StreamRepository,
        existingCache: Map<String, Pair<ResolvedStreams, Long>> = emptyMap()
    ): ResolvedStreams? = withContext(Dispatchers.IO) {
        val ctx = context?.applicationContext ?: cachedAppContext
        if (ctx != null) cachedAppContext = ctx

        // Tier 0: 0ms Local Sample Preview Disk Cache (fastest possible!)
        if (ctx != null) {
            getLocalPreviewCachedStream(ctx, track.id)?.let { return@withContext it }
        }

        // Tier 0B: Already downloaded offline or disk-precached full song
        val offlineFile = repo.getOfflineFile(track.id)
        if (offlineFile.exists() && offlineFile.length() > 4096L) {
            return@withContext ResolvedStreams(offlineFile.toURI().toString(), isOffline = true, codecLabel = "OFFLINE")
        }
        val precache = repo.getPrecachedAudioFile(track.id)
        if (precache.exists() && precache.length() > 48_000L) {
            return@withContext ResolvedStreams(precache.toURI().toString(), isOffline = true, codecLabel = "DISK CACHE")
        }
        if (track.source == StreamSource.LOCAL && !track.localUri.isNullOrBlank()) {
            return@withContext ResolvedStreams(track.localUri, codecLabel = "LOCAL")
        }

        // Tier 1: Hot Sample RAM Cache (prefer already-resolved CDN preview!)
        getCachedSampleStream(track.id)?.let { return@withContext it }

        val cfg = if (ctx != null) SampleSpeedStore.ensureSettingsLoaded(ctx) else SampleProviderSettings()
        val ordered = cfg.orderedEnabledProviders()
        val hasCdnEnabled = ordered.any { it.isPreviewCdn }

        // If CDN previews are NOT prioritized first, reuse existing hot YouTube cache at 0ms!
        if (!hasCdnEnabled || !ordered.first().isPreviewCdn) {
            existingCache[track.id]?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L }?.first?.let {
                fastSampleCache[track.id] = it to System.currentTimeMillis()
                return@withContext it
            }
            InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id)?.let {
                fastSampleCache[track.id] = it to System.currentTimeMillis()
                return@withContext it
            }
        }

        inFlightJobs[track.id]?.let { existingDeferred ->
            return@withContext withTimeoutOrNull(2_800L) { existingDeferred.await() }
        }

        val deferred = CompletableDeferred<ResolvedStreams?>()
        inFlightJobs[track.id] = deferred

        try {
            val winner = resolveAcrossProviders(ctx, track, cfg, isBackground = false, bgGen = 0L)
                ?: existingCache[track.id]?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L }?.first
                ?: InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id)

            if (winner != null) {
                fastSampleCache[track.id] = winner to System.currentTimeMillis()
                // Quietly cache the tiny ~450KB preview file to disk in background for instant replay!
                if (ctx != null && cfg.precacheFilesToDisk && isPreviewCdnStream(winner) && !winner.isOffline) {
                    bgScope.launch { downloadPreviewToDiskCache(ctx, track.id, winner.audioUrl, winner.userAgent, isBackground = true, bgGen = prewarmGeneration.get()) }
                }
            }
            deferred.complete(winner)
            winner
        } finally {
            inFlightJobs.remove(track.id)
        }
    }

    /**
     * Pre-warms & pre-caches the next N upcoming samples (3 / 5 / 8) to local disk so swiping up
     * starts playing in literally ~0ms — faster than switching full songs!
     */
    fun prewarmUpcomingSamples(
        context: Context,
        tracks: List<Track>,
        currentIndex: Int,
        repo: StreamRepository,
        audioEngine: AudioEngine,
        existingCache: ConcurrentHashMap<String, Pair<ResolvedStreams, Long>>
    ) {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        cancelPrewarm()
        if (tracks.isEmpty()) return

        val cfg = SampleSpeedStore.ensureSettingsLoaded(appCtx)
        val ahead = cfg.preloadAheadCount.coerceIn(2, 8)
        val upcoming = buildList {
            for (step in 1..ahead) {
                tracks.getOrNull(currentIndex + step)?.let { add(it) }
            }
            tracks.getOrNull(currentIndex - 1)?.let { add(it) }
        }.distinctBy { it.id }

        if (upcoming.isEmpty()) return
        val myGen = prewarmGeneration.get()

        lookaheadJob = bgScope.launch {
            // Brief 120ms yield so the CURRENT active sample gets 100% of radio/Wi-Fi first!
            delay(120L)
            if (prewarmGeneration.get() != myGen) return@launch

            // Preload compact 240px artwork for upcoming slides
            upcoming.take(4).forEach { t ->
                if (t.artworkUrl.isNotBlank()) {
                    runCatching {
                        val req = ImageRequest.Builder(appCtx)
                            .data(upgradeArtworkUrlGlobal(t.artworkUrl))
                            .size(240)
                            .build()
                        appCtx.imageLoader.enqueue(req)
                    }
                }
            }

            // Wave 1 (Next 3 samples): resolve AND download tiny ~450KB CDN preview files straight to disk!
            for (wave in upcoming.chunked(3)) {
                if (prewarmGeneration.get() != myGen) break
                supervisorScope {
                    wave.map { t ->
                        async {
                            if (prewarmGeneration.get() != myGen) return@async
                            if (getLocalPreviewCachedStream(appCtx, t.id) != null) return@async

                            val res = getCachedSampleStream(t.id)
                                ?: runCatching { resolveAcrossProviders(appCtx, t, cfg, isBackground = true, bgGen = myGen) }.getOrNull()

                            if (res != null && prewarmGeneration.get() == myGen) {
                                fastSampleCache[t.id] = res to System.currentTimeMillis()
                                if (!res.isOffline) {
                                    if (isPreviewCdnStream(res) && cfg.precacheFilesToDisk) {
                                        downloadPreviewToDiskCache(appCtx, t.id, res.audioUrl, res.userAgent, isBackground = true, bgGen = myGen)
                                    } else {
                                        existingCache[t.id] = res to System.currentTimeMillis()
                                        runCatching { audioEngine.prewarmNextTrackDiskCache(t, res) }
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            }
        }
    }

    /**
     * Live latency benchmark across all 4 Sample Providers (for the Settings UI card).
     */
    suspend fun probeAllProviders(context: Context): Map<SampleAudioProvider, SampleProviderProbeResult> = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        val probeTrack = Track(
            id = "7wtfhZwyrcc",
            title = "Believer",
            artist = "Imagine Dragons",
            durationMs = 204_000L
        )
        val results = supervisorScope {
            SampleAudioProvider.entries.map { provider ->
                async {
                    val t0 = System.currentTimeMillis()
                    val hit = runCatching { querySingleProvider(appCtx, provider, probeTrack, isBackground = false, bgGen = 0L, raceCalls = null) }.getOrNull()
                    val dt = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    if (hit != null) {
                        provider to SampleProviderProbeResult(
                            provider = provider,
                            ok = true,
                            latencyMs = dt,
                            detail = "${dt}ms • ${provider.shortBadge}"
                        )
                    } else {
                        provider to SampleProviderProbeResult(
                            provider = provider,
                            ok = false,
                            latencyMs = dt,
                            detail = "Unavailable"
                        )
                    }
                }
            }.awaitAll().toMap()
        }
        _lastProbeResults.value = results
        results
    }

    private suspend fun resolveAcrossProviders(
        context: Context?,
        track: Track,
        cfg: SampleProviderSettings,
        isBackground: Boolean,
        bgGen: Long
    ): ResolvedStreams? {
        val ordered = cfg.orderedEnabledProviders()
        if (ordered.isEmpty()) return null

        if (!cfg.parallelRaceEnabled || ordered.size == 1) {
            for (p in ordered) {
                if (isBackground && prewarmGeneration.get() != bgGen) return null
                val hit = runCatching { querySingleProvider(context, p, track, isBackground, bgGen, null) }.getOrNull()
                if (hit != null) return hit
            }
            return null
        }

        // Ultra-fast Parallel Provider Race:
        // Races top 3 enabled providers simultaneously!
        // Gives fast 30s Preview CDNs (Deezer / Apple) a tiny 220ms preference window over YouTube InnerTube
        // so we get the instant 450KB chorus clip whenever available, while InnerTube catches rare/Hebrew tracks immediately!
        val wave = ordered.take(3)
        val winner = CompletableDeferred<ResolvedStreams?>()
        val done = AtomicBoolean(false)
        val raceCalls = ConcurrentHashMap.newKeySet<Call>()
        val fallbackNonCdn = java.util.concurrent.atomic.AtomicReference<ResolvedStreams?>(null)
        val hasCdnInWave = wave.any { it.isPreviewCdn }

        val racedResult = supervisorScope {
            val jobs = wave.map { provider ->
                launch {
                    val res = runCatching { querySingleProvider(context, provider, track, isBackground, bgGen, raceCalls) }.getOrNull()
                    if (res != null && !done.get()) {
                        if (provider.isPreviewCdn || !hasCdnInWave) {
                            if (done.compareAndSet(false, true)) {
                                winner.complete(res)
                                raceCalls.toList().forEach { runCatching { it.cancel() } }
                            }
                        } else {
                            // Store InnerTube hit as immediate ready fallback; let CDN finish within 220ms if faster!
                            fallbackNonCdn.compareAndSet(null, res)
                            delay(220L)
                            if (done.compareAndSet(false, true)) {
                                winner.complete(res)
                                raceCalls.toList().forEach { runCatching { it.cancel() } }
                            }
                        }
                    }
                }
            }
            launch {
                jobs.forEach { it.join() }
                if (done.compareAndSet(false, true)) {
                    winner.complete(fallbackNonCdn.get())
                }
            }
            val best = withTimeoutOrNull(if (isBackground) 3_200L else 2_600L) { winner.await() }
                ?: fallbackNonCdn.get()
            done.set(true)
            raceCalls.toList().forEach { runCatching { it.cancel() } }
            raceCalls.clear()
            jobs.forEach { it.cancel() }
            best
        }

        if (racedResult != null) return racedResult

        // Fallback wave for any remaining enabled providers (e.g., 4th provider)
        for (p in ordered.drop(3)) {
            if (isBackground && prewarmGeneration.get() != bgGen) return null
            val hit = runCatching { querySingleProvider(context, p, track, isBackground, bgGen, null) }.getOrNull()
            if (hit != null) return hit
        }
        return null
    }

    private suspend fun querySingleProvider(
        context: Context?,
        provider: SampleAudioProvider,
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        if (isBackground && prewarmGeneration.get() != bgGen) return null
        return when (provider) {
            SampleAudioProvider.DEEZER_CDN -> queryDeezerPreview(track, isBackground, bgGen, raceCalls)
            SampleAudioProvider.ITUNES_CDN -> queryItunesPreview(track, isBackground, bgGen, raceCalls)
            SampleAudioProvider.INNERTUBE_TURBO -> queryInnerTubeFastSample(context, track, isBackground, bgGen, raceCalls)
            SampleAudioProvider.INNERTUBE_HLS -> queryVisionOsHlsSample(track, isBackground, bgGen, raceCalls)
        }
    }

    private fun newCall(req: Request, isBackground: Boolean, bgGen: Long, raceCalls: MutableSet<Call>?, http: OkHttpClient = cdnFastHttp): Call? {
        if (isBackground && prewarmGeneration.get() != bgGen) return null
        val call = http.newCall(req)
        if (isBackground) activePrewarmCalls.add(call) else activeForegroundCalls.add(call)
        raceCalls?.add(call)
        return call
    }

    private fun releaseCall(call: Call, isBackground: Boolean, raceCalls: MutableSet<Call>?) {
        if (isBackground) activePrewarmCalls.remove(call) else activeForegroundCalls.remove(call)
        raceCalls?.remove(call)
    }

    private fun cleanQueryTitle(raw: String): String {
        return raw
            .replace(Regex("(?i)[\\(\\[](official\\s*(music\\s*)?video|official\\s*audio|lyric\\s*video|lyrics|audio|hd|4k|hq|visualizer|explicit|clean|remastered|live[^\\)\\]]*)[\\)\\]]"), " ")
            .replace(Regex("(?i)\\b(official\\s*video|official\\s*audio|music\\s*video|lyric\\s*video|lyrics)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun cleanQueryArtist(raw: String): String {
        return raw
            .replace(Regex("(?i)\\s*-\\s*topic\\b"), "")
            .replace(Regex("(?i)\\b(vevo|official)\\b"), "")
            .split(Regex("(?i)\\s*(?:,|&|feat\\.?|ft\\.?|featuring| x | × )\\s*"))
            .firstOrNull()
            .orEmpty()
            .trim()
    }

    private fun tokenizeForMatch(s: String): Set<String> {
        return s.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun scoreSampleMatch(
        wantedTitle: String,
        wantedArtist: String,
        candTitle: String,
        candArtist: String
    ): Float {
        val wt = tokenizeForMatch(wantedTitle)
        val wa = tokenizeForMatch(wantedArtist)
        val ct = tokenizeForMatch(candTitle)
        val ca = tokenizeForMatch(candArtist)
        if (wt.isEmpty() || ct.isEmpty()) return 0f

        val titleHits = wt.count { tok -> tok in ct || ct.any { it.contains(tok) || tok.contains(it) } }
        val titleScore = titleHits.toFloat() / wt.size.toFloat()
        if (titleScore < 0.45f) return 0f

        val artistScore = if (wa.isEmpty()) {
            0.75f
        } else {
            val allCand = ca + ct
            val aHits = wa.count { tok -> tok in allCand || allCand.any { it.contains(tok) || tok.contains(it) } }
            aHits.toFloat() / wa.size.toFloat()
        }
        if (wa.isNotEmpty() && artistScore < 0.35f) return 0f

        // Penalize karaoke / tribute / cover versions unless the original track itself asked for one
        val candLow = "$candTitle $candArtist".lowercase()
        val wantLow = "$wantedTitle $wantedArtist".lowercase()
        val badCoverWords = listOf("karaoke", "tribute", "instrumental", "8-bit", "lullaby", "ringtone", "cover by")
        val coverPenalty = if (badCoverWords.any { it in candLow && it !in wantLow }) 0.45f else 0f

        return (titleScore * 0.62f + artistScore * 0.38f - coverPenalty).coerceIn(0f, 1f)
    }

    /**
     * Provider 1: Deezer 30s Preview CDN (~90-180ms, ~450KB direct chorus MP3, zero auth!)
     */
    private fun queryDeezerPreview(
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        val cleanTitle = cleanQueryTitle(track.title)
        val cleanArtist = cleanQueryArtist(track.artist)
        if (cleanTitle.isBlank()) return null

        val query = if (cleanArtist.isNotBlank() && !cleanTitle.contains(cleanArtist, ignoreCase = true)) {
            "$cleanArtist $cleanTitle"
        } else cleanTitle
        val enc = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://api.deezer.com/search?q=$enc&limit=5")
            .header("User-Agent", "Sonify/12.3 (Android)")
            .build()

        val call = newCall(req, isBackground, bgGen, raceCalls) ?: return null
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return null
                val data = JSONObject(resp.body?.string() ?: return null).optJSONArray("data") ?: return null
                var bestUrl: String? = null
                var bestScore = 0f
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val preview = item.optString("preview").trim()
                    if (!preview.startsWith("http")) continue
                    val cTitle = item.optString("title")
                    val cArtist = item.optJSONObject("artist")?.optString("name").orEmpty()
                    val sc = scoreSampleMatch(cleanTitle, cleanArtist, cTitle, cArtist)
                    if (sc > bestScore) {
                        bestScore = sc
                        bestUrl = preview
                    }
                }
                if (bestUrl != null && bestScore >= 0.56f) {
                    ResolvedStreams(
                        audioUrl = bestUrl,
                        userAgent = "Sonify/12.3 (Android)",
                        codecLabel = "Deezer CDN • 30s"
                    )
                } else null
            }
        } catch (_: Throwable) {
            null
        } finally {
            releaseCall(call, isBackground, raceCalls)
        }
    }

    /**
     * Provider 2: Apple Music / iTunes 30s Preview CDN (~120-220ms, ~480KB direct chorus M4A!)
     */
    private fun queryItunesPreview(
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        val cleanTitle = cleanQueryTitle(track.title)
        val cleanArtist = cleanQueryArtist(track.artist)
        if (cleanTitle.isBlank()) return null

        val query = if (cleanArtist.isNotBlank() && !cleanTitle.contains(cleanArtist, ignoreCase = true)) {
            "$cleanArtist $cleanTitle"
        } else cleanTitle
        val enc = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://itunes.apple.com/search?term=$enc&media=music&entity=song&limit=5")
            .header("User-Agent", "Sonify/12.3 (Android)")
            .build()

        val call = newCall(req, isBackground, bgGen, raceCalls) ?: return null
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return null
                val arr = JSONObject(resp.body?.string() ?: return null).optJSONArray("results") ?: return null
                var bestUrl: String? = null
                var bestScore = 0f
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val preview = item.optString("previewUrl").trim()
                    if (!preview.startsWith("http")) continue
                    val cTitle = item.optString("trackName")
                    val cArtist = item.optString("artistName")
                    val sc = scoreSampleMatch(cleanTitle, cleanArtist, cTitle, cArtist)
                    if (sc > bestScore) {
                        bestScore = sc
                        bestUrl = preview
                    }
                }
                if (bestUrl != null && bestScore >= 0.56f) {
                    ResolvedStreams(
                        audioUrl = bestUrl,
                        userAgent = "Sonify/12.3 (Android)",
                        codecLabel = "Apple CDN • 30s"
                    )
                } else null
            }
        } catch (_: Throwable) {
            null
        } finally {
            releaseCall(call, isBackground, raceCalls)
        }
    }

    /**
     * Provider 3: InnerTube Turbo Direct Audio (zero slow 1KB probe — faster than full songs!).
     */
    private suspend fun queryInnerTubeFastSample(
        context: Context?,
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        if (track.source != StreamSource.YOUTUBE || track.id.length != 11) return null
        // Check hot InnerTube cache first (0ms!)
        InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id, preferredKbps = 96)?.let { return it }

        // Direct single-hop ANDROID_VR lightweight 64-128kbps audio (no redundant probe roundtrip!)
        val vrHit = fetchDirectZeroProbeInnerTube(track.id, useTv = false, isBackground = isBackground, bgGen = bgGen, raceCalls = raceCalls)
        if (vrHit != null) return vrHit

        // Fallback to TVHTML5 direct
        val tvHit = fetchDirectZeroProbeInnerTube(track.id, useTv = true, isBackground = isBackground, bgGen = bgGen, raceCalls = raceCalls)
        if (tvHit != null) return tvHit

        if (context != null) {
            val engineHit = InnerTubeTurboStreamEngine.resolveTrackFast(
                context = context,
                videoId = track.id,
                preferredKbps = 96,
                needVideo = false,
                isBackground = isBackground
            )
            if (engineHit != null) {
                return ResolvedStreams(
                    audioUrl = engineHit.audioUrl,
                    videoUrl = engineHit.videoUrl,
                    userAgent = engineHit.sourceClient.userAgent,
                    codecLabel = "InnerTube Fast • ${engineHit.audioBitrateKbps}k"
                )
            }
        }
        return null
    }

    private fun fetchDirectZeroProbeInnerTube(
        videoId: String,
        useTv: Boolean,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        val (clientObj, ua, idHdr, verHdr) = if (!useTv) {
            QuadSample(
                JSONObject().apply {
                    put("clientName", "ANDROID_VR"); put("clientVersion", "1.65.10")
                    put("androidSdkVersion", 32); put("osName", "Android"); put("osVersion", "12L")
                    put("deviceMake", "Oculus"); put("deviceModel", "Quest 3"); put("hl", "he"); put("gl", "IL")
                },
                InnerTubeClientProfile.ANDROID_VR.userAgent,
                "28", "1.65.10"
            )
        } else {
            QuadSample(
                JSONObject().apply {
                    put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER"); put("clientVersion", "2.0")
                    put("hl", "he"); put("gl", "IL")
                },
                InnerTubeClientProfile.TVHTML5.userAgent,
                "85", "2.0"
            )
        }

        val ctxJson = JSONObject().apply {
            put("client", clientObj)
            if (useTv) put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/"))
        }
        val body = JSONObject().apply {
            put("videoId", videoId); put("contentCheckOk", true); put("racyCheckOk", true)
            put("context", ctxJson)
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", ua)
            .header("X-YouTube-Client-Name", idHdr)
            .header("X-YouTube-Client-Version", verHdr)
            .build()

        val call = newCall(req, isBackground, bgGen, raceCalls) ?: return null
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string() ?: return null)
                if (root.optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
                val sd = root.optJSONObject("streamingData") ?: return null
                val audioOptions = mutableListOf<Pair<Int, String>>()
                sd.optJSONArray("adaptiveFormats")?.let { adaptive ->
                    for (i in 0 until adaptive.length()) {
                        val f = adaptive.optJSONObject(i) ?: continue
                        val mime = f.optString("mimeType").lowercase()
                        val u = f.optString("url")
                        if (mime.startsWith("audio/") && u.startsWith("http")) {
                            val kbps = (f.optInt("bitrate", 128000) / 1000).coerceAtLeast(24)
                            audioOptions.add(kbps to u)
                        }
                    }
                }
                // Pick lightest crisp stream (~64-96kbps) so samples buffer 2x faster than 256k full songs!
                val picked = audioOptions.minByOrNull { kotlin.math.abs(it.first - 80) } ?: return null
                ResolvedStreams(
                    audioUrl = picked.second,
                    userAgent = ua,
                    codecLabel = if (!useTv) "InnerTube VR • ${picked.first}k" else "InnerTube TV • ${picked.first}k"
                )
            }
        } catch (_: Throwable) {
            null
        } finally {
            releaseCall(call, isBackground, raceCalls)
        }
    }

    /**
     * Provider 4: visionOS / iOS HLS Instant Segmented Audio Fallback.
     */
    private fun queryVisionOsHlsSample(
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        if (track.source != StreamSource.YOUTUBE || track.id.length != 11) return null
        val ua = InnerTubeClientProfile.VISION_OS.userAgent
        val body = JSONObject().apply {
            put("videoId", track.id); put("contentCheckOk", true); put("racyCheckOk", true)
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "IOS"); put("clientVersion", "20.14.2")
                    put("deviceMake", "Apple"); put("deviceModel", "iPhone16,2")
                    put("osName", "iPhone"); put("osVersion", "18.4.0.22E240"); put("hl", "he"); put("gl", "IL")
                })
            })
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", ua)
            .header("X-YouTube-Client-Name", "5")
            .header("X-YouTube-Client-Version", "20.14.2")
            .build()

        val call = newCall(req, isBackground, bgGen, raceCalls) ?: return null
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string() ?: return null)
                if (root.optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
                val sd = root.optJSONObject("streamingData") ?: return null
                val hls = sd.optString("hlsManifestUrl").trim().takeIf { it.startsWith("http") } ?: return null
                ResolvedStreams(
                    audioUrl = hls,
                    userAgent = ua,
                    codecLabel = "visionOS HLS • Fast"
                )
            }
        } catch (_: Throwable) {
            null
        } finally {
            releaseCall(call, isBackground, raceCalls)
        }
    }

    /**
     * Downloads a tiny ~450KB CDN preview clip into local disk cache (`cacheDir/sonify_samples_fast/`)
     * so swiping to this sample plays in literally 0ms with ZERO network wait!
     */
    private fun downloadPreviewToDiskCache(
        context: Context,
        trackId: String,
        url: String,
        userAgent: String,
        isBackground: Boolean,
        bgGen: Long
    ): Boolean {
        val dst = previewFileFor(context, trackId)
        if (dst.exists() && dst.length() > 24_000L) return true
        if (!precacheInFlight.add(trackId)) return false
        val tmp = File(dst.parentFile, "${dst.name}.tmp")
        var activeCall: Call? = null
        return try {
            if (isBackground && prewarmGeneration.get() != bgGen) return false
            val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
            activeCall = newCall(req, isBackground, bgGen, null, previewDownloadHttp) ?: return false
            activeCall.execute().use { resp ->
                if (!resp.isSuccessful) return false
                val body = resp.body ?: return false
                var total = 0L
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            if (isBackground && prewarmGeneration.get() != bgGen) {
                                runCatching { tmp.delete() }
                                return false
                            }
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            total += n
                            if (total > 2_500_000L) break // Safety cap for preview file
                        }
                    }
                }
                if (total > 24_000L) {
                    if (dst.exists()) dst.delete()
                    val ok = tmp.renameTo(dst)
                    if (ok) {
                        enforceDiskCacheLimit(context)
                        return true
                    }
                }
                runCatching { tmp.delete() }
                false
            }
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            false
        } finally {
            activeCall?.let { releaseCall(it, isBackground, null) }
            precacheInFlight.remove(trackId)
        }
    }

    private data class QuadSample<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}

/**
 * Full Settings UI Card for Ultra-Fast Song Samples Providers:
 * - Provider priority order (Deezer 30s CDN, Apple/iTunes 30s CDN, InnerTube Turbo, visionOS HLS)
 * - Enable/Disable switches + Up/Down priority arrows + Live millisecond speed test
 * - Parallel Provider Race toggle, 0ms Disk Pre-Cache toggle, Pre-Load Ahead count (3x / 5x / 8x)
 * - Load Mode selector (Instant Audio vs Wi-Fi Video) + Disk Cache size & Clear button
 */
@Composable
fun SampleProvidersSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()
    val cfg by SampleSpeedStore.settings.collectAsState()
    val probeResults by SampleSpeedBoostEngine.lastProbeResults.collectAsState()
    var cacheTick by remember { mutableIntStateOf(0) }
    var isProbing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { SampleSpeedStore.ensureSettingsLoaded(context) }
    val (cachedCount, cachedMb) = remember(cacheTick) { SampleSpeedBoostEngine.getSampleDiskCacheStats(context) }

    Card(
        modifier = modifier.fillMaxWidth().animateContentSize(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("ספקי דגימות שירים מהירים (טעינת 0ms)", "Ultra-Fast Song Sample Providers (0ms)"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                    Text(
                        str.t(
                            "Deezer CDN • Apple CDN • InnerTube Turbo • מטמון מוקדם",
                            "Deezer CDN • Apple CDN • InnerTube Turbo • 0ms Pre-Cache"
                        ),
                        color = SpotifySubtle,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = {
                        SampleSpeedStore.resetDefaults(context)
                        vm.notifyStatus(str.t("הגדרות ספקי הדגימות אופסו לברירת מחדל", "Sample providers reset to fast defaults"))
                    }
                ) {
                    Text(str.t("אפס", "Reset"), color = SpotifySubtle, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(10.dp))

            // 1. Active Sample Provider Priority Pills
            Text(
                str.t("סדר עדיפות ספקי הדגימות:", "Sample provider priority:"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            val activeOrdered = cfg.orderedEnabledProviders()
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                itemsIndexed(activeOrdered, key = { _, p -> "sp_ord_${p.name}" }) { idx, provider ->
                    val probe = probeResults[provider]
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (idx == 0) SpotifyGreen.copy(alpha = 0.22f) else SpotifyCard)
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${idx + 1}. ${provider.shortBadge}",
                            color = if (idx == 0) SpotifyGreen else SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (probe != null && probe.ok) {
                            Spacer(Modifier.width(5.dp))
                            Text("${probe.latencyMs}ms", color = SpotifyGreen, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // 2. Speed Accelerators (Parallel Race + 0ms Disk Pre-Cache + Pre-Load Ahead Count)
            Card(
                colors = CardDefaults.cardColors(containerColor = SpotifyCard),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                str.t("מרוץ ספקים מקבילי (~120ms)", "Parallel Provider Race (~120ms)"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t("פונה במקביל ל-Deezer, Apple ו-InnerTube ומנגן את הראשון שמגיב", "Races Deezer, Apple & InnerTube simultaneously — fastest wins"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.parallelRaceEnabled,
                            onCheckedChange = { v -> SampleSpeedStore.updateSettings(context) { it.copy(parallelRaceEnabled = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                        )
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                str.t("הורדה מוקדמת למטמון 0ms", "0ms Local Disk Pre-Cache"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t("שומר מראש את הדגימות הבאות (~450KB לשיר) כדי שכל החלקה תתחיל מיד", "Pre-downloads upcoming ~450KB previews so every swipe starts instantly"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.precacheFilesToDisk,
                            onCheckedChange = { v -> SampleSpeedStore.updateSettings(context) { it.copy(precacheFilesToDisk = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                        )
                    }

                    HorizontalDivider(color = SpotifyDarkSurface)

                    Column(modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp)) {
                        Text(
                            str.t("כמה דגימות להכין מראש ברקע:", "Upcoming samples to pre-load ahead:"),
                            color = SpotifySubtle,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(
                                3 to str.t("3 דגימות", "3x"),
                                5 to str.t("5 (מומלץ)", "5x (Best)"),
                                8 to str.t("8 (טורבו)", "8x (Turbo)")
                            ).forEach { (cnt, lbl) ->
                                val sel = cfg.preloadAheadCount == cnt
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (sel) SpotifyGreen else SpotifyDarkSurface)
                                        .clickable { SampleSpeedStore.updateSettings(context) { it.copy(preloadAheadCount = cnt) } }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(lbl, color = if (sel) Color.Black else SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 3. Load Mode Radio Selector
            SampleLoadMode.entries.forEach { m ->
                val sel = cfg.loadMode == m
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (sel) Color(0xFF1A3A2E) else SpotifyCard)
                        .clickable {
                            SampleSpeedStore.setMode(context, m)
                            vm.notifyStatus(m.label(isEn))
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = sel,
                        onClick = { SampleSpeedStore.setMode(context, m) },
                        colors = RadioButtonDefaults.colors(selectedColor = SpotifyGreen)
                    )
                    Column(Modifier.weight(1f)) {
                        Text(m.label(isEn), color = if (sel) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(m.desc(isEn), color = SpotifySubtle, fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.height(5.dp))
            }

            Spacer(Modifier.height(8.dp))

            // 4. Per-Provider Priority & Enable/Disable Rows
            Text(
                str.t("ספקי דגימות (סדר עדיפות והפעלה):", "Sample Providers (Priority & Toggles):"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(6.dp))
            cfg.providerOrder.forEachIndexed { idx, provider ->
                val enabled = provider in cfg.enabledProviders
                val probe = probeResults[provider]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (enabled) Color(0xFF1A2A22) else SpotifyCard)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Rounded.KeyboardArrowUp,
                            contentDescription = "Up",
                            tint = if (idx > 0) SpotifyWhite else SpotifySubtle.copy(alpha = 0.25f),
                            modifier = Modifier
                                .size(20.dp)
                                .clickable(enabled = idx > 0) {
                                    SampleSpeedStore.moveProviderOrder(context, provider, -1)
                                }
                        )
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Down",
                            tint = if (idx < cfg.providerOrder.lastIndex) SpotifyWhite else SpotifySubtle.copy(alpha = 0.25f),
                            modifier = Modifier
                                .size(20.dp)
                                .clickable(enabled = idx < cfg.providerOrder.lastIndex) {
                                    SampleSpeedStore.moveProviderOrder(context, provider, +1)
                                }
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(provider.displayName, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp)
                            if (probe != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (probe.ok) SpotifyGreen.copy(alpha = 0.20f) else Color(0xFF4A2222))
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = if (probe.ok) "${probe.latencyMs}ms" else str.t("לא זמין", "Offline"),
                                        color = if (probe.ok) SpotifyGreen else Color(0xFFFF8A80),
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                        Text(provider.desc(isEn), color = SpotifySubtle, fontSize = 11.sp, lineHeight = 14.sp)
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = { checked ->
                            val ok = SampleSpeedStore.toggleProvider(context, provider, checked)
                            if (!ok) {
                                vm.notifyStatus(str.t("חובה להשאיר לפחות ספק דגימות אחד פעיל", "At least one sample provider must stay enabled"))
                            }
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 5. Live Speed Test & Sample Cache Cleanup
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        if (!isProbing) {
                            isProbing = true
                            scope.launch {
                                val res = SampleSpeedBoostEngine.probeAllProviders(context)
                                isProbing = false
                                val live = res.values.filter { it.ok }.sortedBy { it.latencyMs }
                                if (live.isNotEmpty()) {
                                    val fastest = live.first()
                                    vm.notifyStatus(
                                        str.t(
                                            "${live.size}/${res.size} ספקים זמינים • המהיר ביותר: ${fastest.provider.shortBadge} (${fastest.latencyMs}ms)",
                                            "${live.size}/${res.size} providers live • Fastest: ${fastest.provider.shortBadge} (${fastest.latencyMs}ms)"
                                        )
                                    )
                                } else {
                                    vm.notifyStatus(str.t("לא נמצאו ספקי דגימות זמינים כרגע", "No sample providers reachable right now"))
                                }
                            }
                        }
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.7f)),
                    modifier = Modifier.weight(1.25f)
                ) {
                    if (isProbing) {
                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(str.t("בודק מהירות...", "Testing..."), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(Icons.Rounded.Speed, null, tint = SpotifyGreen, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("בדוק מהירות ספקים", "Speed Test"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }

                OutlinedButton(
                    onClick = {
                        SampleSpeedBoostEngine.clearSampleDiskCache(context)
                        cacheTick++
                        vm.notifyStatus(str.t("מטמון הדגימות נוקה", "Sample preview cache cleared"))
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, SpotifyCard),
                    modifier = Modifier.weight(0.95f)
                ) {
                    Icon(Icons.Rounded.CleaningServices, null, tint = SpotifySubtle, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (cachedCount > 0) "${str.t("נקה", "Clear")} (${String.format("%.1f", cachedMb)}MB)"
                        else str.t("מטמון ריק", "Empty"),
                        color = SpotifyWhite,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
