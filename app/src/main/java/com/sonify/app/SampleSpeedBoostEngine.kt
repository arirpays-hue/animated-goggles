package com.sonify.app

import android.content.Context
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

enum class SampleLoadMode(val labelHe: String, val labelEn: String, val descHe: String, val descEn: String) {
    INSTANT_AUDIO_PREWARM(
        "טעינה מיידית (אודיו מהיר + חימום 3 דגימות הבאות)",
        "Instant Audio + 3-Track Prewarm",
        "מדלג על טעינת וידאו כבדה בדגימות ומכין מראש 3 שירים קדימה",
        "Skips heavy video probing in samples and pre-warms the next 3 tracks"
    ),
    FAST_AUDIO_AND_WIFI_VIDEO(
        "מאוזן (אודיו מיידי + וידאו ב-Wi-Fi)",
        "Balanced (Fast Audio + Wi-Fi Video)",
        "מתחיל באודיו מהיר ומציג קליפ רק בחיבור Wi-Fi חזק",
        "Starts with fast audio and loads clip video only on strong Wi-Fi"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

object SampleSpeedStore {
    private const val PREF_NAME = "sonify_sample_speed_v1"
    private val _mode = MutableStateFlow(SampleLoadMode.INSTANT_AUDIO_PREWARM)
    val mode: StateFlow<SampleLoadMode> = _mode.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): SampleLoadMode {
        if (loaded) return _mode.value
        synchronized(this) {
            if (loaded) return _mode.value
            val saved = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString("sample_load_mode", SampleLoadMode.INSTANT_AUDIO_PREWARM.name)
            val parsed = runCatching { SampleLoadMode.valueOf(saved!!) }
                .getOrDefault(SampleLoadMode.INSTANT_AUDIO_PREWARM)
            _mode.value = parsed
            loaded = true
            return parsed
        }
    }

    fun setMode(context: Context, mode: SampleLoadMode) {
        _mode.value = mode
        loaded = true
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("sample_load_mode", mode.name).apply()
    }
}

/**
 * Ultra-Fast Verified Song Samples Accelerator:
 * 1) Races ANDROID_VR + IOS + TV_SIMPLY in parallel with a tight 3.6s deadline
 * 2) Selects lightweight 64-128kbps AAC/Opus audio streams for short 22s previews
 * 3) Performs a fast 1KB Range verification so 403/yt-ump URLs NEVER break ExoPlayer or cause stale playback
 * 4) Pre-resolves & disk-warms the next 3 upcoming samples + preloads Coil artwork
 */
object SampleSpeedBoostEngine {

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fastSampleCache = ConcurrentHashMap<String, Pair<ResolvedStreams, Long>>()
    private val inFlightJobs = ConcurrentHashMap<String, CompletableDeferred<ResolvedStreams?>>()
    private var lookaheadJob: Job? = null

    private val ultraFastHttp = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(8, 3, TimeUnit.MINUTES))
        .followRedirects(true)
        .build()

    fun getCachedSampleStream(trackId: String): ResolvedStreams? {
        val hit = fastSampleCache[trackId] ?: return null
        return if (System.currentTimeMillis() - hit.second < 25L * 60_000L) hit.first else null
    }

    fun evict(trackId: String) {
        fastSampleCache.remove(trackId)
    }

    fun clearCache() {
        lookaheadJob?.cancel()
        fastSampleCache.clear()
    }

    suspend fun resolveInstantSampleStream(
        track: Track,
        repo: StreamRepository,
        existingCache: Map<String, Pair<ResolvedStreams, Long>> = emptyMap()
    ): ResolvedStreams? = withContext(Dispatchers.IO) {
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

        getCachedSampleStream(track.id)?.let { return@withContext it }
        existingCache[track.id]?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L }?.first?.let {
            fastSampleCache[track.id] = it to System.currentTimeMillis()
            return@withContext it
        }

        if (track.source != StreamSource.YOUTUBE || track.id.length != 11) return@withContext null

        inFlightJobs[track.id]?.let { existingDeferred ->
            return@withContext withTimeoutOrNull(3_800L) { existingDeferred.await() }
        }

        val deferred = CompletableDeferred<ResolvedStreams?>()
        inFlightJobs[track.id] = deferred

        try {
            val winner = raceFastLightweightAudio(track.id)
            if (winner != null) {
                fastSampleCache[track.id] = winner to System.currentTimeMillis()
            }
            deferred.complete(winner)
            winner
        } finally {
            inFlightJobs.remove(track.id)
        }
    }

    fun prewarmUpcomingSamples(
        context: Context,
        tracks: List<Track>,
        currentIndex: Int,
        repo: StreamRepository,
        audioEngine: AudioEngine,
        existingCache: ConcurrentHashMap<String, Pair<ResolvedStreams, Long>>
    ) {
        lookaheadJob?.cancel()
        if (tracks.isEmpty()) return

        val upcoming = listOfNotNull(
            tracks.getOrNull(currentIndex + 1),
            tracks.getOrNull(currentIndex + 2),
            tracks.getOrNull(currentIndex + 3),
            tracks.getOrNull(currentIndex - 1)
        ).distinctBy { it.id }

        if (upcoming.isEmpty()) return

        lookaheadJob = bgScope.launch {
            val appCtx = context.applicationContext
            upcoming.forEach { t ->
                if (t.artworkUrl.isNotBlank()) {
                    runCatching {
                        val req = ImageRequest.Builder(appCtx)
                            .data(upgradeArtworkUrlGlobal(t.artworkUrl))
                            .size(480)
                            .build()
                        appCtx.imageLoader.enqueue(req)
                    }
                }
            }

            coroutineScope {
                upcoming.take(3).mapIndexed { idx, t ->
                    async {
                        val res = runCatching { resolveInstantSampleStream(t, repo, existingCache) }.getOrNull()
                        if (res != null && !res.isOffline) {
                            existingCache[t.id] = res to System.currentTimeMillis()
                            if (idx == 0) {
                                runCatching { audioEngine.prewarmNextTrackDiskCache(t, res) }
                            }
                        }
                    }
                }.awaitAll()
            }
        }
    }

    private suspend fun raceFastLightweightAudio(videoId: String): ResolvedStreams? {
        val winner = CompletableDeferred<ResolvedStreams?>()
        val done = AtomicBoolean(false)
        val remaining = AtomicInteger(3)

        fun launchClient(clientMode: Int) {
            bgScope.launch {
                val res = runCatching { fetchFastSingleClient(videoId, clientMode, done) }.getOrNull()
                if (res != null && done.compareAndSet(false, true)) {
                    winner.complete(res)
                } else if (remaining.decrementAndGet() == 0 && !winner.isCompleted) {
                    winner.complete(null)
                }
            }
        }

        launchClient(0) // ANDROID_VR
        launchClient(1) // IOS
        launchClient(2) // TV_SIMPLY

        val fast = withTimeoutOrNull(3_600L) { winner.await() }
        done.set(true)
        return fast
    }

    private fun verifyFastAudioUrl(url: String, ua: String): Boolean = runCatching {
        if (url.contains(".m3u8", true) || url.contains("manifest/hls", true)) {
            val req = Request.Builder().url(url).header("User-Agent", ua).build()
            return@runCatching ultraFastHttp.newCall(req).execute().use { resp ->
                resp.isSuccessful && resp.body?.string().orEmpty().contains("#EXTM3U")
            }
        }
        val probeUrl = if (url.contains("googlevideo.com") && !url.contains("range=")) {
            val sep = if (url.contains("?")) "&" else "?"
            "${url}${sep}range=0-1023"
        } else url
        val rb = Request.Builder().url(probeUrl).header("User-Agent", ua)
        if (!probeUrl.contains("range=")) rb.header("Range", "bytes=0-1023")
        ultraFastHttp.newCall(rb.build()).execute().use { resp ->
            if (resp.code !in listOf(200, 206)) return@use false
            val ct = resp.header("Content-Type").orEmpty().lowercase()
            if (ct.contains("text/html") || ct.contains("application/json") || ct.contains("yt-ump")) return@use false
            val buf = ByteArray(128)
            (resp.body?.byteStream()?.read(buf) ?: 0) > 16
        }
    }.getOrDefault(false)

    private fun fetchFastSingleClient(videoId: String, clientMode: Int, abortFlag: AtomicBoolean): ResolvedStreams? {
        if (abortFlag.get()) return null
        val (clientObj, ua, idHdr, verHdr) = when (clientMode) {
            0 -> QuadSample(
                JSONObject().apply {
                    put("clientName", "ANDROID_VR"); put("clientVersion", "1.65.10")
                    put("androidSdkVersion", 32); put("osName", "Android"); put("osVersion", "12L")
                    put("deviceMake", "Oculus"); put("deviceModel", "Quest 3"); put("hl", "he"); put("gl", "IL")
                },
                "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                "28", "1.65.10"
            )
            1 -> QuadSample(
                JSONObject().apply {
                    put("clientName", "IOS"); put("clientVersion", "20.14.2")
                    put("deviceMake", "Apple"); put("deviceModel", "iPhone16,2")
                    put("osName", "iPhone"); put("osVersion", "18.4.0.22E240"); put("hl", "he"); put("gl", "IL")
                },
                "com.google.ios.youtube/20.14.2 (iPhone16,2; U; CPU iOS 18_4_0 like Mac OS X)",
                "5", "20.14.2"
            )
            else -> QuadSample(
                JSONObject().apply {
                    put("clientName", "TVHTML5_SIMPLY_EMBEDDED_PLAYER"); put("clientVersion", "2.0")
                    put("hl", "he"); put("gl", "IL")
                },
                "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
                "85", "2.0"
            )
        }

        val body = JSONObject().apply {
            put("videoId", videoId); put("contentCheckOk", true); put("racyCheckOk", true)
            put("context", JSONObject().apply { put("client", clientObj) })
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", ua)
            .header("X-YouTube-Client-Name", idHdr)
            .header("X-YouTube-Client-Version", verHdr)
            .build()

        return ultraFastHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful || abortFlag.get()) return null
            val root = JSONObject(resp.body?.string() ?: return null)
            if (root.optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
            val sd = root.optJSONObject("streamingData") ?: return null
            val hls = sd.optString("hlsManifestUrl").takeIf { it.startsWith("http") }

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

            // Try closest to 96kbps first (fast buffering), verify playable before returning!
            val orderedCandidates = buildList {
                if (clientMode == 1 && !hls.isNullOrBlank()) add(128 to hls)
                addAll(audioOptions.sortedBy { kotlin.math.abs(it.first - 96) }.take(2))
                if (clientMode != 1 && !hls.isNullOrBlank()) add(128 to hls)
            }.distinctBy { it.second }

            val verified = orderedCandidates.firstOrNull { (_, u) ->
                if (abortFlag.get()) return null
                verifyFastAudioUrl(u, ua)
            } ?: return null

            ResolvedStreams(
                audioUrl = verified.second,
                userAgent = ua,
                codecLabel = if (verified.second == hls) "HLS Fast" else "${verified.first}kbps Fast"
            )
        }
    }

    private data class QuadSample<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
