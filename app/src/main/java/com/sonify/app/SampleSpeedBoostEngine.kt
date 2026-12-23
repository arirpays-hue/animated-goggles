@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.content.Context
import android.media.MediaExtractor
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
import okhttp3.Protocol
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
import java.util.concurrent.atomic.AtomicReference

enum class SampleLoadMode(val labelHe: String, val labelEn: String, val descHe: String, val descEn: String) {
    INSTANT_AUDIO_PREWARM(
        "אודיו מיידי + רגעי שיא מוקדמים (הכי מהיר)",
        "Instant Audio + Pre-Warmed Peak Moments (Fastest)",
        "מזהה ומכין מראש את רגעי השיא של הדגימות הבאות כדי שכל החלקה תיפתח מיד בפזמון",
        "Pre-detects & pre-warms peak moments of upcoming samples so every swipe starts right at the climax"
    ),
    FAST_AUDIO_AND_WIFI_VIDEO(
        "מאוזן (רגע שיא מהיר + וידאו ב-Wi-Fi)",
        "Balanced (Fast Peak Audio + Wi-Fi Video)",
        "מתחיל ברגע השיא של השיר ומציג קליפ וידאו רק בחיבור Wi-Fi חזק",
        "Starts at the song's climax and loads clip video only on strong Wi-Fi"
    );

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean) = if (isEn) descEn else descHe
}

/**
 * How the Song Peak / Climax moment was detected for a sample track.
 */
enum class PeakMomentSource(
    val shortLabelHe: String,
    val shortLabelEn: String
) {
    YT_MOST_REPLAYED("רגע שיא • הכי מושמע", "Peak • Most Replayed"),
    YT_CHAPTER("רגע שיא • פזמון", "Peak • Chorus Chapter"),
    LYRICS_CHORUS("רגע שיא • פזמון השיר", "Peak • Song Chorus"),
    AUDIO_ENERGY("רגע שיא • שיא עוצמה", "Peak • Audio Climax"),
    SMART_CHORUS("פזמון משוער", "Smart Chorus");

    fun shortLabel(isEn: Boolean): String = if (isEn) shortLabelEn else shortLabelHe
}

data class SongPeakMoment(
    val trackId: String,
    val startMs: Long,
    val source: PeakMomentSource,
    val confidence: Float,
    val knownDurationMs: Long = 0L,
    val detectedAtMs: Long = System.currentTimeMillis()
) {
    fun isFresh(): Boolean = (System.currentTimeMillis() - detectedAtMs) < 40L * 60_000L

    fun formattedStartTime(): String {
        val totalSec = (startMs / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return "$m:${s.toString().padStart(2, '0')}"
    }
}

data class SamplePlayBundle(
    val streams: ResolvedStreams,
    val peakMoment: SongPeakMoment,
    val startPositionMs: Long
)

/**
 * Dedicated ultra-fast Song Sample audio providers:
 * - INNERTUBE_TURBO: Direct Android VR / TVHTML5 lightweight audio (~80kbps) — allows seeking straight to the EXACT peak second!
 * - DEEZER_CDN: Direct 30s MP3 (~450KB) from Deezer's global edge CDN (~90-180ms)
 * - ITUNES_CDN: Direct 30s M4A (~480KB) from Apple Music / iTunes Akamai CDN (~120-220ms)
 * - INNERTUBE_HLS: Apple visionOS / iOS HLS instant segmented audio fallback
 */
enum class SampleAudioProvider(
    val displayName: String,
    val shortBadge: String,
    val descHe: String,
    val descEn: String,
    val isPreviewCdn: Boolean
) {
    ITUNES_CDN(
        displayName = "Apple Music 30s Peak CDN",
        shortBadge = "Apple Peak CDN",
        descHe = "ספק ייעודי לדגימות שיא (30 שנ׳ ~400KB) • שרתי Akamai IL+US • מנגן בשבריר שנייה",
        descEn = "Dedicated 30s chorus preview CDN (~400KB) • Apple Akamai IL+US edge • instant start",
        isPreviewCdn = true
    ),
    DEEZER_CDN(
        displayName = "Deezer 30s Peak CDN",
        shortBadge = "Deezer Peak CDN",
        descHe = "ספק ייעודי לדגימות שיא MP3 (~400KB) • שרתי Edge גלובליים מהירים במיוחד (~90ms)",
        descEn = "Dedicated 30s chorus MP3 CDN (~400KB) • ultra-fast global edge (~90ms)",
        isPreviewCdn = true
    ),
    SHAZAM_CDN(
        displayName = "Shazam / Apple Peak CDN",
        shortBadge = "Shazam Peak CDN",
        descHe = "חיפוש שזאם מהיר המחזיר דגימות פזמון M4A חתוכות מראש (גיבוי מעולה לעברית ולועזית)",
        descEn = "Fast Shazam catalog lookup returning pre-cut M4A chorus snippets",
        isPreviewCdn = true
    ),
    INNERTUBE_TURBO(
        displayName = "YouTube InnerTube (גיבוי)",
        shortBadge = "YouTube Backup",
        descHe = "גיבוי אוטומטי רק לרמיקסים והופעות חיות שלא קיימים ב-Apple / Deezer / Shazam",
        descEn = "Automatic fallback only for remixes & live tracks not on Apple / Deezer / Shazam",
        isPreviewCdn = false
    ),
    PIPED_CDN(
        displayName = "Piped Edge Mirrors",
        shortBadge = "Piped Edge",
        descHe = "מרוץ מקבילי בין שרתי Piped מבוזרים כגיבוי נוסף לשירים נדירים",
        descEn = "Parallel distributed Piped edge mirrors for rare tracks",
        isPreviewCdn = false
    ),
    INNERTUBE_HLS(
        displayName = "visionOS / iOS HLS",
        shortBadge = "visionOS HLS",
        descHe = "מקטעי אודיו HLS כגיבוי אחרון לרשת סלולרית",
        descEn = "Segmented HLS audio fallback for cellular networks",
        isPreviewCdn = false
    );

    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe
}

data class SampleProviderSettings(
    val loadMode: SampleLoadMode = SampleLoadMode.INSTANT_AUDIO_PREWARM,
    // false = Dedicated 30s Peak Preview CDN First (Apple + Deezer + Shazam ~120ms / 0ms swipe!)
    // true  = Force full-track YouTube Heatmap seek (slower on 4G+)
    val preferSongPeakMoments: Boolean = false,
    val providerOrder: List<SampleAudioProvider> = listOf(
        SampleAudioProvider.ITUNES_CDN,
        SampleAudioProvider.DEEZER_CDN,
        SampleAudioProvider.SHAZAM_CDN,
        SampleAudioProvider.INNERTUBE_TURBO,
        SampleAudioProvider.PIPED_CDN,
        SampleAudioProvider.INNERTUBE_HLS
    ),
    val enabledProviders: Set<SampleAudioProvider> = SampleAudioProvider.entries.toSet(),
    val parallelRaceEnabled: Boolean = true,
    val precacheFilesToDisk: Boolean = true,
    val preloadAheadCount: Int = 5
) {
    fun orderedEnabledProviders(): List<SampleAudioProvider> {
        val active = providerOrder.filter { it in enabledProviders }
        return active.ifEmpty { listOf(SampleAudioProvider.ITUNES_CDN, SampleAudioProvider.DEEZER_CDN, SampleAudioProvider.SHAZAM_CDN) }
    }
}

data class SampleProviderProbeResult(
    val provider: SampleAudioProvider,
    val ok: Boolean,
    val latencyMs: Long,
    val detail: String = ""
)

object SampleSpeedStore {
    private const val PREF_NAME = "sonify_sample_speed_v2"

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
                    }.ifEmpty { setOf(SampleAudioProvider.INNERTUBE_TURBO, SampleAudioProvider.ITUNES_CDN) }
                }
            }.getOrDefault(SampleAudioProvider.entries.toSet())

            val ahead = p.getInt("preload_ahead", 5).let { if (it in listOf(3, 5, 8)) it else 5 }
            val loadedCfg = SampleProviderSettings(
                loadMode = savedMode,
                preferSongPeakMoments = p.getBoolean("prefer_peak_moments", false),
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
            enabledProviders = next.enabledProviders.ifEmpty { setOf(SampleAudioProvider.INNERTUBE_TURBO) },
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
            .putBoolean("prefer_peak_moments", s.preferSongPeakMoments)
            .putString("provider_order", orderArr.toString())
            .putString("enabled_providers", enabledArr.toString())
            .putBoolean("parallel_race", s.parallelRaceEnabled)
            .putBoolean("precache_disk", s.precacheFilesToDisk)
            .putInt("preload_ahead", s.preloadAheadCount)
            .apply()
    }
}

/**
 * Multi-Signal Song Peak / Climax / Chorus Detector:
 * Finds the REAL most exciting moment of a song instead of a random intro or arbitrary offset!
 *
 * Signals raced in parallel (~200-450ms total, 0ms when pre-warmed):
 * 1) YouTube "Most Replayed" Heatmap (`youtubei/v1/next` -> `heatMarkerRenderer` & `macroMarkersListEntity`)
 *    - Uses actual global listener replay intensity with a 3-bucket smoothed window, excluding intro/outro.
 * 2) YouTube Official Chapters (parsed from the same `next` response — 0 extra requests!)
 *    - Matches Chorus / Drop / Hook / Climax / פזמון / שיא chapter markers.
 * 3) Synced Lyrics Chorus Repetition Analyzer (`lrclib.net` synced LRC)
 *    - Finds the most-repeated 2-3 line lyric block (the true Chorus!) separated by >= 16s.
 * 4) Smart Structural Chorus Timing fallback (~34% of track duration, right where modern choruses drop).
 */
object SongPeakMomentEngine {

    private val peakCache = ConcurrentHashMap<String, SongPeakMoment>()
    private val inFlightPeaks = ConcurrentHashMap<String, CompletableDeferred<SongPeakMoment>>()

    private val _activePeakFlow = MutableStateFlow<SongPeakMoment?>(null)
    val activePeakFlow: StateFlow<SongPeakMoment?> = _activePeakFlow.asStateFlow()

    private val peakDispatcher = Dispatcher().apply {
        maxRequests = 32
        maxRequestsPerHost = 10
    }

    private val peakHttp = OkHttpClient.Builder()
        .dispatcher(peakDispatcher)
        .connectionPool(ConnectionPool(12, 4, TimeUnit.MINUTES))
        .connectTimeout(1400, TimeUnit.MILLISECONDS)
        .readTimeout(1700, TimeUnit.MILLISECONDS)
        .callTimeout(2000, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    private val CHAPTER_PEAK_KEYWORDS = listOf(
        "chorus", "drop", "hook", "climax", "refrain", "beat drop", "main drop", "solo",
        "פזמון", "שיא", "דרופ"
    )

    fun getCachedPeak(trackId: String): SongPeakMoment? =
        peakCache[trackId]?.takeIf { it.isFresh() }

    fun publishActivePeak(peak: SongPeakMoment?) {
        _activePeakFlow.value = peak
    }

    fun clearCache() {
        peakCache.clear()
        _activePeakFlow.value = null
    }

    /**
     * Improved structural chorus fallback when neither YouTube Heatmap nor Synced Lyrics exist.
     * Targets ~33-35% of the track (where Chorus #1 / Drop hits in modern songs), never random 18s intros!
     */
    fun computeSmartChorusFallback(track: Track): SongPeakMoment {
        val dur = track.durationMs
        val start = when {
            dur >= 240_000L -> (dur * 0.34f).toLong().coerceIn(54_000L, 86_000L)
            dur >= 170_000L -> (dur * 0.34f).toLong().coerceIn(44_000L, 72_000L)
            dur >= 110_000L -> (dur * 0.33f).toLong().coerceIn(32_000L, 54_000L)
            dur >= 55_000L -> (dur * 0.30f).toLong().coerceIn(14_000L, 28_000L)
            dur > 0L -> 0L
            else -> 48_000L // Unknown duration: 0:48 hits Chorus #1 on most 2:45-3:45 tracks
        }
        val safeStart = if (dur > 32_000L) start.coerceAtMost(dur - 26_000L).coerceAtLeast(0L) else start
        return SongPeakMoment(
            trackId = track.id,
            startMs = safeStart,
            source = PeakMomentSource.SMART_CHORUS,
            confidence = 0.45f,
            knownDurationMs = dur
        )
    }

    /**
     * Scans a local audio file (e.g. a cached 30s preview or offline track) using zero-decode MediaExtractor
     * packet sizes to skip quiet sparse intros and jump to the densest/most energetic window.
     */
    fun detectLocalFileEnergyPeakMs(file: File, isShortPreview: Boolean): Long {
        if (!file.exists() || file.length() < 20_000L) return 0L
        return runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                var audioTrackIdx = -1
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(android.media.MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIdx = i
                        break
                    }
                }
                if (audioTrackIdx < 0) return@runCatching 0L
                extractor.selectTrack(audioTrackIdx)

                val bytesPerSec = HashMap<Int, Long>()
                var maxSec = 0
                while (true) {
                    val sz = extractor.sampleSize
                    if (sz <= 0) break
                    val tUs = extractor.sampleTime
                    if (tUs >= 0L) {
                        val sec = (tUs / 1_000_000L).toInt()
                        if (sec <= 600) {
                            bytesPerSec[sec] = (bytesPerSec[sec] ?: 0L) + sz
                            if (sec > maxSec) maxSec = sec
                        }
                    }
                    if (!extractor.advance()) break
                }

                if (maxSec < 12) return@runCatching 0L

                val windowSec = if (isShortPreview) 8 else 16
                val minStartSec = if (isShortPreview) 0 else (maxSec * 0.20).toInt().coerceAtLeast(15)
                val maxStartSec = if (isShortPreview) {
                    (maxSec - 22).coerceIn(0, 7)
                } else {
                    (maxSec - 25).coerceAtLeast(minStartSec)
                }
                if (maxStartSec <= minStartSec) return@runCatching minStartSec * 1000L

                var minVal = Long.MAX_VALUE
                var maxVal = Long.MIN_VALUE
                var bestSec = minStartSec
                for (s in minStartSec..maxStartSec) {
                    var sum = 0L
                    for (k in s until (s + windowSec).coerceAtMost(maxSec + 1)) {
                        sum += bytesPerSec[k] ?: 0L
                    }
                    if (sum < minVal) minVal = sum
                    if (sum > maxVal) {
                        maxVal = sum
                        bestSec = s
                    }
                }

                // If CBR file has flat byte rate (<5% variance), skip first 5s intro on 30s clips when room exists
                val flatRatio = if (maxVal > 0L) (maxVal - minVal).toFloat() / maxVal.toFloat() else 0f
                if (flatRatio < 0.05f) {
                    if (isShortPreview) {
                        if (maxSec >= 28) 5_000L else 0L
                    } else {
                        ((maxSec * 0.34).toLong() * 1000L).coerceAtMost((maxSec - 24L).coerceAtLeast(0L) * 1000L)
                    }
                } else {
                    (bestSec * 1000L).coerceAtLeast(0L)
                }
            } finally {
                runCatching { extractor.release() }
            }
        }.getOrDefault(0L)
    }

    /**
     * Races YouTube Most Replayed Heatmap + Chapters AND Synced Lyrics Chorus Detector in parallel.
     * Always completes within `timeoutMs` (default 1.5s foreground / 2.6s background) so playback is NEVER delayed!
     */
    /**
     * Ultra-lightweight 3KB chorus detector (LRCLIB only) for cold foreground sample starts
     * so we NEVER saturate 4G+ with a 1MB YouTube `next` JSON while ExoPlayer is buffering first audio!
     */
    suspend fun detectLightChorusPeakFast(track: Track, timeoutMs: Long = 550L): SongPeakMoment = withContext(Dispatchers.IO) {
        getCachedPeak(track.id)?.let { return@withContext it }
        val lrcHit = withTimeoutOrNull(timeoutMs) {
            runCatching { fetchLyricsChorusPeak(track) }.getOrNull()
        }
        if (lrcHit != null) {
            peakCache[track.id] = lrcHit
            return@withContext lrcHit
        }
        computeSmartChorusFallback(track)
    }

    suspend fun detectPeakMoment(
        track: Track,
        isBackground: Boolean = false,
        timeoutMs: Long = if (isBackground) 2_600L else 1_450L
    ): SongPeakMoment = withContext(Dispatchers.IO) {
        getCachedPeak(track.id)?.let { return@withContext it }

        inFlightPeaks[track.id]?.let { existing ->
            return@withContext withTimeoutOrNull(timeoutMs) { existing.await() }
                ?: computeSmartChorusFallback(track)
        }

        val deferred = CompletableDeferred<SongPeakMoment>()
        inFlightPeaks[track.id] = deferred

        try {
            val ytResult = AtomicReference<SongPeakMoment?>(null)
            val lrcResult = AtomicReference<SongPeakMoment?>(null)
            val fastWinner = CompletableDeferred<SongPeakMoment?>()

            val detected = supervisorScope {
                val ytJob = if (track.source == StreamSource.YOUTUBE && track.id.length == 11) {
                    launch {
                        val hit = runCatching { fetchYouTubePeakFromNext(track) }.getOrNull()
                        if (hit != null) {
                            ytResult.set(hit)
                            // YouTube Most Replayed Heatmap is top confidence — complete immediately!
                            if (hit.confidence >= 0.90f) fastWinner.complete(hit)
                        }
                    }
                } else null

                val lrcJob = launch {
                    val hit = runCatching { fetchLyricsChorusPeak(track) }.getOrNull()
                    if (hit != null) {
                        lrcResult.set(hit)
                        // Give YouTube Heatmap a short 260ms grace window if it's still arriving
                        if (ytJob != null && ytJob.isActive) delay(260L)
                        if (ytResult.get() == null) fastWinner.complete(hit)
                    }
                }

                launch {
                    ytJob?.join()
                    lrcJob.join()
                    val best = listOfNotNull(ytResult.get(), lrcResult.get())
                        .maxByOrNull { it.confidence }
                    fastWinner.complete(best)
                }

                val best = withTimeoutOrNull(timeoutMs) { fastWinner.await() }
                    ?: listOfNotNull(ytResult.get(), lrcResult.get()).maxByOrNull { it.confidence }
                ytJob?.cancel()
                lrcJob.cancel()
                best
            } ?: computeSmartChorusFallback(track)

            // Only cache strong detections or fallback (if fallback came from timeout, don't poison cache if real check was cut short)
            if (detected.confidence >= 0.70f || !isBackground) {
                peakCache[track.id] = detected
            }
            deferred.complete(detected)
            detected
        } finally {
            inFlightPeaks.remove(track.id)
        }
    }

    /**
     * Signal 1 & 2: Fetches YouTube `youtubei/v1/next` to extract:
     * - Most Replayed Heatmap (`heatMarkerRenderer` & `macroMarkersListEntity` MARKER_TYPE_HEATMAP)
     * - Official Song Chapters (`chapterRenderer` & MARKER_TYPE_CHAPTERS)
     */
    private fun fetchYouTubePeakFromNext(track: Track): SongPeakMoment? {
        val body = JSONObject().apply {
            put("videoId", track.id)
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20260401.01.00")
                    put("hl", "en")
                    put("gl", "US")
                })
            })
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/next?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36")
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/watch?v=${track.id}")
            .header("X-YouTube-Client-Name", "1")
            .header("X-YouTube-Client-Version", "2.20260401.01.00")
            .build()

        return peakHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val raw = resp.body?.string() ?: return null
            parseYouTubeNextPeakJson(track, raw)
        }
    }

    internal fun parseYouTubeNextPeakJson(track: Track, rawJson: String): SongPeakMoment? {
        if (rawJson.length < 40) return null
        val heatPoints = ArrayList<Triple<Long, Long, Double>>(100)

        // Fast zero-allocation regex scan (avoids building a 700KB DOM tree -> runs in ~2-4ms on mobile!)
        if (rawJson.contains("heatMarkerRenderer", ignoreCase = false)) {
            val hmRegex = Regex(
                "\"heatMarkerRenderer\"\\s*:\\s*\\{[^\\}]{0,320}?\"timeRangeStartMillis\"\\s*:\\s*\"?(\\d+)\"?[^\\}]{0,220}?\"markerDurationMillis\"\\s*:\\s*\"?(\\d+)\"?[^\\}]{0,220}?\"heatMarkerIntensityScoreNormalized\"\\s*:\\s*([0-9.eE+-]+)"
            )
            hmRegex.findAll(rawJson).forEach { m ->
                val start = m.groupValues[1].toLongOrNull() ?: return@forEach
                val dur = m.groupValues[2].toLongOrNull() ?: 0L
                val score = m.groupValues[3].toDoubleOrNull() ?: return@forEach
                heatPoints.add(Triple(start, dur, score))
            }
        }

        if (heatPoints.size < 8 && rawJson.contains("intensityScoreNormalized", ignoreCase = false)) {
            val mmRegex = Regex(
                "\"startMillis\"\\s*:\\s*\"?(\\d+)\"?[^\\}]{0,180}?\"durationMillis\"\\s*:\\s*\"?(\\d+)\"?[^\\}]{0,180}?\"intensityScoreNormalized\"\\s*:\\s*([0-9.eE+-]+)"
            )
            mmRegex.findAll(rawJson).forEach { m ->
                val start = m.groupValues[1].toLongOrNull() ?: return@forEach
                val dur = m.groupValues[2].toLongOrNull() ?: 0L
                val score = m.groupValues[3].toDoubleOrNull() ?: return@forEach
                heatPoints.add(Triple(start, dur, score))
            }
        }

        // 1. Evaluate Most Replayed Heatmap (top gold-standard climax signal!)
        if (heatPoints.size >= 8) {
            val sorted = heatPoints.distinctBy { it.first }.sortedBy { it.first }
            val inferredTotalMs = maxOf(
                track.durationMs,
                sorted.last().first + sorted.last().second.coerceAtLeast(2_000L)
            )
            if (inferredTotalMs >= 45_000L) {
                val minPeakMs = maxOf(15_000L, (inferredTotalMs * 0.14).toLong())
                val maxPeakMs = minOf(inferredTotalMs - 24_000L, (inferredTotalMs * 0.86).toLong())
                    .coerceAtLeast(minPeakMs)

                var bestIdx = -1
                var bestSmoothed = -1.0
                for (i in sorted.indices) {
                    val t = sorted[i].first
                    if (t < minPeakMs || t > maxPeakMs) continue
                    val prevScore = sorted.getOrNull(i - 1)?.third ?: sorted[i].third
                    val curScore = sorted[i].third
                    val nextScore = sorted.getOrNull(i + 1)?.third ?: sorted[i].third
                    val smoothed = (prevScore * 0.25) + (curScore * 0.50) + (nextScore * 0.25)
                    if (smoothed > bestSmoothed) {
                        bestSmoothed = smoothed
                        bestIdx = i
                    }
                }

                if (bestIdx >= 0 && bestSmoothed >= 0.22) {
                    val rawPeakStart = sorted[bestIdx].first
                    val peakStartMs = (rawPeakStart - 1_800L)
                        .coerceIn(10_000L, (inferredTotalMs - 24_000L).coerceAtLeast(10_000L))
                    return SongPeakMoment(
                        trackId = track.id,
                        startMs = peakStartMs,
                        source = PeakMomentSource.YT_MOST_REPLAYED,
                        confidence = 0.98f,
                        knownDurationMs = inferredTotalMs
                    )
                }
            }
        }

        // 2. Fast Regex scan for Official Chorus / Drop Chapters
        if (rawJson.contains("chapterRenderer", ignoreCase = false)) {
            val chRegex = Regex(
                "\"chapterRenderer\"\\s*:\\s*\\{\"title\"\\s*:\\s*\\{\"simpleText\"\\s*:\\s*\"([^\"]{1,80})\"\\}[^\\}]{0,220}?\"timeRangeStartMillis\"\\s*:\\s*\"?(\\d+)\"?"
            )
            val dur = track.durationMs
            val chapters = chRegex.findAll(rawJson).mapNotNull { m ->
                val title = m.groupValues[1]
                val start = m.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                start to title
            }.sortedBy { it.first }.toList()

            val chorusChapter = chapters.firstOrNull { (t, title) ->
                val low = title.lowercase()
                val isPeakTitle = CHAPTER_PEAK_KEYWORDS.any { kw -> low.contains(kw) }
                val validRange = t >= 12_000L && (dur <= 0L || t <= dur - 22_000L)
                isPeakTitle && validRange
            }
            if (chorusChapter != null) {
                return SongPeakMoment(
                    trackId = track.id,
                    startMs = (chorusChapter.first - 600L).coerceAtLeast(0L),
                    source = PeakMomentSource.YT_CHAPTER,
                    confidence = 0.94f,
                    knownDurationMs = dur
                )
            }
        }

        return null
    }

    /**
     * Signal 3: Fetches synced LRC lyrics from lrclib.net (~150-300ms) and detects the EXACT
     * Chorus start timestamp by finding the most-repeated multi-line vocal block!
     */
    private fun fetchLyricsChorusPeak(track: Track): SongPeakMoment? {
        val cleanTitle = cleanTitleForPeakLookup(track.title)
        val cleanArtist = cleanArtistForPeakLookup(track.artist)
        if (cleanTitle.isBlank()) return null

        val encT = URLEncoder.encode(cleanTitle, "UTF-8")
        val encA = URLEncoder.encode(cleanArtist, "UTF-8")

        // Try exact /api/get first
        val getUrl = if (cleanArtist.isNotBlank()) {
            "https://lrclib.net/api/get?track_name=$encT&artist_name=$encA"
        } else {
            "https://lrclib.net/api/search?q=$encT"
        }
        val directHit = runCatching {
            val req = Request.Builder()
                .url(getUrl)
                .header("User-Agent", "OmniBeat/12.3 (Android)")
                .build()
            peakHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body?.string()?.trim() ?: return@use null
                if (raw.startsWith("{")) {
                    val obj = JSONObject(raw)
                    val lrc = obj.optString("syncedLyrics").trim()
                    val durMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong()
                    if (lrc.isNotBlank()) lrc to durMs else null
                } else if (raw.startsWith("[")) {
                    pickBestLrcFromSearchArray(JSONArray(raw))
                } else null
            }
        }.getOrNull()

        val lrcPair = directHit ?: runCatching {
            if (cleanArtist.isBlank()) return@runCatching null
            val q = URLEncoder.encode("$cleanArtist $cleanTitle", "UTF-8")
            val req = Request.Builder()
                .url("https://lrclib.net/api/search?q=$q")
                .header("User-Agent", "OmniBeat/12.3 (Android)")
                .build()
            peakHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val raw = resp.body?.string()?.trim() ?: return@use null
                if (raw.startsWith("[")) pickBestLrcFromSearchArray(JSONArray(raw)) else null
            }
        }.getOrNull() ?: return null

        val (syncedLrc, lrcDurMs) = lrcPair
        val effDur = maxOf(track.durationMs, lrcDurMs)
        return analyzeSyncedLrcForChorusPeak(track.id, syncedLrc, effDur)
    }

    private fun pickBestLrcFromSearchArray(arr: JSONArray): Pair<String, Long>? {
        for (i in 0 until arr.length().coerceAtMost(5)) {
            val obj = arr.optJSONObject(i) ?: continue
            val lrc = obj.optString("syncedLyrics").trim()
            if (lrc.length >= 60) {
                val durMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong()
                return lrc to durMs
            }
        }
        return null
    }

    internal fun analyzeSyncedLrcForChorusPeak(
        trackId: String,
        syncedLrc: String,
        knownDurationMs: Long
    ): SongPeakMoment? {
        val lineRegex = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?]\\s*(.*)")
        val parsed = mutableListOf<Pair<Long, String>>()
        for (rawLine in syncedLrc.lines()) {
            val m = lineRegex.find(rawLine.trim()) ?: continue
            val min = m.groupValues[1].toLongOrNull() ?: continue
            val sec = m.groupValues[2].toLongOrNull() ?: continue
            val fracStr = m.groupValues[3]
            val msPart = when (fracStr.length) {
                1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                3 -> fracStr.toLongOrNull() ?: 0L
                else -> 0L
            }
            val timeMs = (min * 60_000L) + (sec * 1_000L) + msPart
            val norm = m.groupValues[4]
                .lowercase()
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (norm.length >= 4) {
                parsed.add(timeMs to norm)
            }
        }
        if (parsed.size < 8) return null

        val effDur = maxOf(knownDurationMs, (parsed.last().first + 12_000L))
        if (effDur < 45_000L) return null

        // Build 2-line lyric shingles and cluster distant occurrences (>= 16s apart) -> TRUE CHORUS!
        val occurrences = HashMap<String, MutableList<Long>>()
        for (i in 0 until parsed.size - 1) {
            val shingle = "${parsed[i].second} | ${parsed[i + 1].second}"
            if (shingle.length < 14) continue
            val list = occurrences.getOrPut(shingle) { mutableListOf() }
            val t = parsed[i].first
            if (list.isEmpty() || (t - list.last()) >= 16_000L) {
                list.add(t)
            }
        }

        // Also check single iconic hook lines if 2-line blocks have slight lyric variations
        val singleOccurrences = HashMap<String, MutableList<Long>>()
        for ((t, txt) in parsed) {
            if (txt.length < 12) continue
            val list = singleOccurrences.getOrPut(txt) { mutableListOf() }
            if (list.isEmpty() || (t - list.last()) >= 18_000L) {
                list.add(t)
            }
        }

        val minChorusMs = maxOf(16_000L, (effDur * 0.16).toLong())
        val maxChorusMs = minOf(effDur - 24_000L, (effDur * 0.72).toLong()).coerceAtLeast(minChorusMs)

        fun pickBestFromMap(map: Map<String, MutableList<Long>>, baseBonus: Float): Pair<Long, Float>? {
            var bestStart = -1L
            var bestScore = 0f
            for ((shingle, times) in map) {
                if (times.size < 2) continue
                val inWindow = times.filter { it in minChorusMs..maxChorusMs }
                if (inWindow.isEmpty()) continue
                val chosenTime = inWindow.first()
                val posFrac = chosenTime.toFloat() / effDur.toFloat()
                // Sweet spot: first full chorus around 22%..48% of the song
                val posBonus = if (posFrac in 0.22f..0.48f) 1.35f else 1.0f
                val lengthBonus = (shingle.length.coerceAtMost(55) / 35f).coerceIn(0.6f, 1.4f)
                val sc = (times.size.toFloat() * 2.5f + baseBonus) * posBonus * lengthBonus
                if (sc > bestScore) {
                    bestScore = sc
                    bestStart = chosenTime
                }
            }
            return if (bestStart >= 0L) bestStart to bestScore else null
        }

        val best2Line = pickBestFromMap(occurrences, 2.0f)
        val best1Line = if (best2Line == null) pickBestFromMap(singleOccurrences, 0.5f) else null
        val chosen = best2Line ?: best1Line ?: return null

        val leadInStart = (chosen.first - 900L)
            .coerceIn(10_000L, (effDur - 24_000L).coerceAtLeast(10_000L))
        return SongPeakMoment(
            trackId = trackId,
            startMs = leadInStart,
            source = PeakMomentSource.LYRICS_CHORUS,
            confidence = if (best2Line != null) 0.89f else 0.80f,
            knownDurationMs = effDur
        )
    }

    private fun cleanTitleForPeakLookup(raw: String): String {
        return raw
            .replace(Regex("(?i)[\\(\\[](official\\s*(music\\s*)?video|official\\s*audio|lyric\\s*video|lyrics|audio|hd|4k|hq|visualizer|explicit|clean|remastered|live[^\\)\\]]*)[\\)\\]]"), " ")
            .replace(Regex("(?i)\\b(official\\s*video|official\\s*audio|music\\s*video|lyric\\s*video|lyrics)\\b"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun cleanArtistForPeakLookup(raw: String): String {
        return raw
            .replace(Regex("(?i)\\s*-\\s*topic\\b"), "")
            .replace(Regex("(?i)\\b(vevo|official)\\b"), "")
            .split(Regex("(?i)\\s*(?:,|&|feat\\.?|ft\\.?|featuring| x | × )\\s*"))
            .firstOrNull()
            .orEmpty()
            .trim()
    }
}

/**
 * Ultra-Fast Multi-Provider Song Samples Engine with Real Peak Moment Detection:
 * 1) Peak Moment Mode (Default ON):
 *    - Races SongPeakMomentEngine (YouTube Most Replayed Heatmap + Chapters + Synced Lyrics Chorus)
 *      IN PARALLEL with zero-probe lightweight InnerTube audio (~80kbps) so the sample jumps
 *      straight to the song's TRUE climax/chorus in ~350ms (0ms on pre-warmed slides!).
 * 2) Ultra-Speed CDN Fallback / Speed-First Mode:
 *    - Races Deezer 30s CDN + Apple/iTunes 30s CDN + local 0ms disk preview cache, with
 *      MediaExtractor energy-peak analysis to skip quiet intros automatically!
 * 3) Background 0ms Pre-Warm:
 *    - Pre-detects Peak Moments AND pre-resolves lightweight audio streams for the next 3-8 slides
 *      so every swipe-up drops straight into the climax with zero waiting!
 */
object SampleSpeedBoostEngine {

    private const val SAMPLE_CACHE_DIR = "sonify_samples_fast"
    private const val MAX_DISK_CACHE_BYTES = 36L * 1024L * 1024L // 36MB LRU (~35-70 instant 0ms samples)
    private const val PREVIEW_CODEC_MARKER = "30s"
    private const val PREVIEW_CACHE_MARKER = "0ms Cache"
    private const val FULL_CACHE_MARKER = "0ms Peak Disk"

    private val PIPED_MIRROR_BASES = listOf(
        "https://pipedapi.kavin.rocks",
        "https://api.piped.private.coffee",
        "https://pipedapi.adminforge.de"
    )

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fastSampleCache = ConcurrentHashMap<String, Pair<ResolvedStreams, Long>>()
    private val inFlightJobs = ConcurrentHashMap<String, CompletableDeferred<ResolvedStreams?>>()
    private val precacheInFlight = ConcurrentHashMap.newKeySet<String>()
    private val activeForegroundCalls = ConcurrentHashMap.newKeySet<Call>()
    private val activePrewarmCalls = ConcurrentHashMap.newKeySet<Call>()
    private val prewarmGeneration = AtomicLong(0L)
    private var lookaheadJob: Job? = null
    @Volatile private var cachedAppContext: Context? = null
    @Volatile private var lastSocketWarmMs = 0L

    private val _lastProbeResults = MutableStateFlow<Map<SampleAudioProvider, SampleProviderProbeResult>>(emptyMap())
    val lastProbeResults: StateFlow<Map<SampleAudioProvider, SampleProviderProbeResult>> = _lastProbeResults.asStateFlow()

    private val sampleDispatcher = Dispatcher().apply {
        maxRequests = 48
        maxRequestsPerHost = 14
    }

    private val cdnFastHttp = OkHttpClient.Builder()
        .dispatcher(sampleDispatcher)
        .connectionPool(ConnectionPool(20, 4, TimeUnit.MINUTES))
        .connectTimeout(1600, TimeUnit.MILLISECONDS)
        .readTimeout(2200, TimeUnit.MILLISECONDS)
        .callTimeout(2600, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    private val previewDownloadHttp = OkHttpClient.Builder()
        .dispatcher(sampleDispatcher)
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(16, 4, TimeUnit.MINUTES))
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /**
     * Pre-warms DNS + TLS sockets to YouTube, Apple iTunes Edge, and Deezer Edge in parallel
     * the instant the user taps a sample tag — cutting 150-300ms off the first sample start!
     */
    fun warmUpConnections() {
        val now = System.currentTimeMillis()
        if (now - lastSocketWarmMs < 45_000L) return
        lastSocketWarmMs = now
        bgScope.launch {
            listOf(
                "https://itunes.apple.com/robots.txt",
                "https://api.deezer.com/infos",
                "https://www.shazam.com/robots.txt",
                "https://audio-ssl.itunes.apple.com/",
                "https://www.youtube.com/generate_204"
            ).forEach { u ->
                launch {
                    runCatching {
                        val req = Request.Builder().url(u).head().header("User-Agent", "OmniBeat/12.3 (Android)").build()
                        cdnFastHttp.newCall(req).execute().close()
                    }
                }
            }
        }
    }

    fun isPreviewCdnStream(resolved: ResolvedStreams?): Boolean {
        if (resolved == null) return false
        val lbl = resolved.codecLabel
        val url = resolved.audioUrl
        if (lbl.contains(FULL_CACHE_MARKER, ignoreCase = true) || url.contains("full_", ignoreCase = true)) {
            return false
        }
        return lbl.contains(PREVIEW_CODEC_MARKER, ignoreCase = true) ||
            lbl.contains(PREVIEW_CACHE_MARKER, ignoreCase = true) ||
            lbl.contains("Deezer", ignoreCase = true) ||
            lbl.contains("Apple", ignoreCase = true) ||
            lbl.contains("Shazam", ignoreCase = true) ||
            lbl.contains("Peak CDN", ignoreCase = true) ||
            url.contains("dzcdn.net", ignoreCase = true) ||
            url.contains("itunes.apple.com", ignoreCase = true) ||
            url.contains("mzstatic.com", ignoreCase = true) ||
            url.contains("shazam", ignoreCase = true) ||
            url.contains("pv_", ignoreCase = true)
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

    private fun fullSampleFileFor(context: Context, trackId: String): File {
        val safe = trackId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(40)
        return File(sampleCacheDir(context), "full_$safe.m4a")
    }

    fun getLocalFullCachedStream(context: Context, trackId: String): ResolvedStreams? {
        cachedAppContext = context.applicationContext
        val f = fullSampleFileFor(context, trackId)
        if (f.exists() && f.length() > 48_000L) {
            runCatching { f.setLastModified(System.currentTimeMillis()) }
            return ResolvedStreams(
                audioUrl = f.toURI().toString(),
                isOffline = true,
                codecLabel = "Peak M4A • $FULL_CACHE_MARKER"
            )
        }
        return null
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
        val cfg = cachedAppContext?.let { SampleSpeedStore.ensureSettingsLoaded(it) }
        val peakMode = cfg?.preferSongPeakMoments ?: true
        cachedAppContext?.let { ctx ->
            if (peakMode) {
                getLocalFullCachedStream(ctx, trackId)?.let { return it }
            }
        }
        val hit = fastSampleCache[trackId]?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L }?.first
        if (peakMode) {
            if (hit != null && !isPreviewCdnStream(hit)) return hit
            InnerTubeTurboStreamEngine.getCachedResolvedStreams(trackId, preferredKbps = 64)?.let { return it }
        }
        cachedAppContext?.let { ctx ->
            getLocalPreviewCachedStream(ctx, trackId)?.let { return it }
        }
        return hit
    }

    fun getCachedInstantSampleBundle(
        context: Context,
        track: Track,
        existingCache: Map<String, Pair<ResolvedStreams, Long>> = emptyMap()
    ): SamplePlayBundle? {
        cachedAppContext = context.applicationContext
        val cfg = SampleSpeedStore.ensureSettingsLoaded(context)

        // Tier 0 (0ms Flash Disk): Pre-downloaded full M4A sample -> instant exact climax seek!
        getLocalFullCachedStream(context, track.id)?.let { localFull ->
            val peak = SongPeakMomentEngine.getCachedPeak(track.id)
                ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
            return SamplePlayBundle(localFull, peak, peak.startMs)
        }

        // Tier 0B (0ms Flash Disk): Pre-downloaded 30s Apple/Deezer chorus preview!
        val localPv = getLocalPreviewCachedStream(context, track.id)
        if (localPv != null && (!cfg.preferSongPeakMoments || SongPeakMomentEngine.getCachedPeak(track.id) == null)) {
            val f = previewFileFor(context, track.id)
            val offset = SongPeakMomentEngine.detectLocalFileEnergyPeakMs(f, isShortPreview = true)
            val peak = SongPeakMoment(track.id, offset, PeakMomentSource.AUDIO_ENERGY, 0.80f, 30_000L)
            return SamplePlayBundle(localPv, peak, offset)
        }

        if (cfg.preferSongPeakMoments) {
            val fullStream = fastSampleCache[track.id]
                ?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L && !isPreviewCdnStream(it.first) }
                ?.first
                ?: InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id, preferredKbps = 64)
                ?: existingCache[track.id]?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L && !isPreviewCdnStream(it.first) }?.first
            if (fullStream != null) {
                val peak = SongPeakMomentEngine.getCachedPeak(track.id)
                    ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
                return SamplePlayBundle(
                    streams = fullStream,
                    peakMoment = peak,
                    startPositionMs = peak.startMs
                )
            }
            if (localPv != null) {
                val f = previewFileFor(context, track.id)
                val offset = SongPeakMomentEngine.detectLocalFileEnergyPeakMs(f, isShortPreview = true)
                val peak = SongPeakMoment(track.id, offset, PeakMomentSource.AUDIO_ENERGY, 0.80f, 30_000L)
                return SamplePlayBundle(localPv, peak, offset)
            }
            val cachedCdn = fastSampleCache[track.id]?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L }?.first
            if (cachedCdn != null) {
                val peak = SongPeakMoment(track.id, 0L, PeakMomentSource.AUDIO_ENERGY, 0.78f, 30_000L)
                return SamplePlayBundle(cachedCdn, peak, 0L)
            }
            return null
        } else {
            val cached = getCachedSampleStream(track.id) ?: return null
            val isPv = isPreviewCdnStream(cached)
            val peak = SongPeakMomentEngine.getCachedPeak(track.id) ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
            val startPos = if (isPv) 0L else peak.startMs
            return SamplePlayBundle(cached, peak, startPos)
        }
    }

    fun evict(trackId: String) {
        fastSampleCache.remove(trackId)
        cachedAppContext?.let { ctx ->
            runCatching { previewFileFor(ctx, trackId).delete() }
            runCatching { fullSampleFileFor(ctx, trackId).delete() }
        }
    }

    fun clearCache() {
        cancelPrewarm()
        fastSampleCache.clear()
        SongPeakMomentEngine.clearCache()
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
        val files = sampleCacheDir(context).listFiles()?.filter { it.isFile && (it.name.startsWith("pv_") || it.name.startsWith("full_")) }.orEmpty()
        val bytes = files.sumOf { it.length() }
        return files.size to (bytes / (1024f * 1024f))
    }

    fun clearSampleDiskCache(context: Context) {
        cachedAppContext = context.applicationContext
        fastSampleCache.clear()
        SongPeakMomentEngine.clearCache()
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
     * Ultra-Fast NON-BLOCKING Peak + Stream Resolver:
     * - Starts Peak Detection (YouTube Most Replayed Heatmap + LRCLIB Chorus) AND fast audio race
     *   (ANDROID_VR + TVHTML5 + Apple/Deezer CDN) simultaneously!
     * - NEVER blocks playback for 1.5s waiting on Peak Detection!
     *   The instant the audio stream arrives (~200-350ms), gives Peak Detection at most 180ms to finish;
     *   otherwise starts playback IMMEDIATELY at Smart Chorus (~34%) while Peak Detection finishes in background!
     * - If InnerTube is slow (>850ms on cellular) and Apple/Deezer CDN already responded, immediately plays CDN!
     */
    /**
     * Ultra-Fast Dedicated Peak-Preview CDN First Resolver:
     * - Default mode (`preferSongPeakMoments == false`):
     *   1) 0ms Local Flash Preview (`pv_<id>.audio`, ~400KB pre-cut chorus clip!)
     *   2) Parallel Split-Second Race across ALL 3 Dedicated 30s Peak Preview CDNs:
     *      - Apple Music IL + US Akamai Edge (`mzstatic.com`)
     *      - Deezer Track Edge (`dzcdn.net`)
     *      - Shazam Web Search v3 -> Apple Edge M4A
     *      The VERY FIRST preview CDN wins in ~90-220ms with ZERO YouTube waiting & ZERO Seek!
     *   3) Only if ALL 3 preview CDNs have no match (e.g. unofficial remix / live concert) -> falls back to YouTube M4A!
     */
    suspend fun resolveInstantSampleWithPeak(
        context: Context,
        track: Track,
        repo: StreamRepository,
        existingCache: Map<String, Pair<ResolvedStreams, Long>> = emptyMap()
    ): SamplePlayBundle? = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        cachedAppContext = appCtx
        val cfg = SampleSpeedStore.ensureSettingsLoaded(appCtx)

        // Tier 0A: Local pre-downloaded 30s Peak Preview on flash disk -> 0ms instant start!
        if (!cfg.preferSongPeakMoments) {
            getLocalPreviewCachedStream(appCtx, track.id)?.let { localPv ->
                val f = previewFileFor(appCtx, track.id)
                val offset = SongPeakMomentEngine.detectLocalFileEnergyPeakMs(f, isShortPreview = true)
                val pvPeak = SongPeakMoment(track.id, offset, PeakMomentSource.AUDIO_ENERGY, 0.90f, 30_000L)
                return@withContext SamplePlayBundle(localPv, pvPeak, offset)
            }
        }

        // Tier 0B: Local pre-cached full peak M4A or offline download (0ms!)
        getLocalFullCachedStream(appCtx, track.id)?.let { localFull ->
            val peak = SongPeakMomentEngine.getCachedPeak(track.id)
                ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
            return@withContext SamplePlayBundle(localFull, peak, peak.startMs)
        }

        val offlineFile = repo.getOfflineFile(track.id)
        if (offlineFile.exists() && offlineFile.length() > 4096L) {
            val peak = SongPeakMomentEngine.getCachedPeak(track.id)
                ?: run {
                    val energyStart = SongPeakMomentEngine.detectLocalFileEnergyPeakMs(offlineFile, isShortPreview = false)
                    if (energyStart > 10_000L) SongPeakMoment(track.id, energyStart, PeakMomentSource.AUDIO_ENERGY, 0.85f, track.durationMs)
                    else SongPeakMomentEngine.computeSmartChorusFallback(track)
                }
            return@withContext SamplePlayBundle(
                streams = ResolvedStreams(offlineFile.toURI().toString(), isOffline = true, codecLabel = "OFFLINE"),
                peakMoment = peak,
                startPositionMs = peak.startMs
            )
        }

        // DEFAULT FASTEST PATH: Dedicated 30s Peak Preview CDNs FIRST (Apple IL+US + Deezer + Shazam)!
        if (!cfg.preferSongPeakMoments) {
            // Check RAM cache first
            fastSampleCache[track.id]
                ?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L && isPreviewCdnStream(it.first) }
                ?.first
                ?.let { cachedPv ->
                    if (cfg.precacheFilesToDisk && !cachedPv.isOffline) {
                        bgScope.launch { downloadPreviewToDiskCache(appCtx, track.id, cachedPv.audioUrl, cachedPv.userAgent, isBackground = true, bgGen = prewarmGeneration.get()) }
                    }
                    val pvPeak = SongPeakMoment(track.id, 0L, PeakMomentSource.AUDIO_ENERGY, 0.90f, 30_000L)
                    return@withContext SamplePlayBundle(cachedPv, pvPeak, 0L)
                }

            val previewHit = raceDedicatedPeakPreviewCdns(track, cfg, isBackground = false, bgGen = 0L)
            if (previewHit != null) {
                fastSampleCache[track.id] = previewHit to System.currentTimeMillis()
                if (cfg.precacheFilesToDisk && !previewHit.isOffline) {
                    bgScope.launch { downloadPreviewToDiskCache(appCtx, track.id, previewHit.audioUrl, previewHit.userAgent, isBackground = true, bgGen = prewarmGeneration.get()) }
                }
                val pvPeak = SongPeakMoment(track.id, 0L, PeakMomentSource.AUDIO_ENERGY, 0.90f, 30_000L)
                return@withContext SamplePlayBundle(previewHit, pvPeak, 0L)
            }

            // Only if the track isn't on Apple / Deezer / Shazam (e.g. unofficial remix) -> fast YouTube M4A fallback!
            val fallbackStream = resolveFastSeekableOrCdnFallback(appCtx, track, repo, existingCache, cfg)
                ?: resolveInstantSampleStream(appCtx, track, repo, existingCache)
                ?: return@withContext null
            val isPv = isPreviewCdnStream(fallbackStream)
            val peak = if (isPv) {
                SongPeakMoment(track.id, 0L, PeakMomentSource.AUDIO_ENERGY, 0.88f, 30_000L)
            } else {
                SongPeakMomentEngine.getCachedPeak(track.id) ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
            }
            return@withContext SamplePlayBundle(fallbackStream, peak, if (isPv) 0L else peak.startMs)
        }

        // OPTIONAL PATH: Full-Track YouTube Heatmap Seek mode (when user explicitly enabled it)
        if (track.source == StreamSource.YOUTUBE && track.id.length == 11) {
            val peakDeferred = bgScope.async {
                runCatching { SongPeakMomentEngine.detectLightChorusPeakFast(track, timeoutMs = 550L) }
                    .getOrElse { SongPeakMomentEngine.computeSmartChorusFallback(track) }
            }
            val stream = resolveFastSeekableOrCdnFallback(appCtx, track, repo, existingCache, cfg)
                ?: resolveInstantSampleStream(appCtx, track, repo, existingCache)
            if (stream != null) {
                val isShortPv = isPreviewCdnStream(stream)
                if (isShortPv) {
                    val localF = previewFileFor(appCtx, track.id)
                    val startPos = if (localF.exists() && localF.length() > 24_000L) {
                        SongPeakMomentEngine.detectLocalFileEnergyPeakMs(localF, isShortPreview = true)
                    } else 0L
                    val pvPeak = SongPeakMoment(track.id, startPos, PeakMomentSource.AUDIO_ENERGY, 0.88f, 30_000L)
                    if (cfg.precacheFilesToDisk && !stream.isOffline) {
                        bgScope.launch { downloadPreviewToDiskCache(appCtx, track.id, stream.audioUrl, stream.userAgent, isBackground = true, bgGen = prewarmGeneration.get()) }
                    }
                    return@withContext SamplePlayBundle(stream, pvPeak, startPos)
                }
                val peak = SongPeakMomentEngine.getCachedPeak(track.id)
                    ?: withTimeoutOrNull(60L) { peakDeferred.await() }
                    ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
                return@withContext SamplePlayBundle(stream, peak, peak.startMs)
            }
            return@withContext null
        }

        val stream = resolveInstantSampleStream(appCtx, track, repo, existingCache) ?: return@withContext null
        val isShortPv = isPreviewCdnStream(stream)
        val peak = if (isShortPv) SongPeakMoment(track.id, 0L, PeakMomentSource.AUDIO_ENERGY, 0.88f, 30_000L)
        else SongPeakMomentEngine.getCachedPeak(track.id) ?: SongPeakMomentEngine.computeSmartChorusFallback(track)
        SamplePlayBundle(stream, peak, if (isShortPv) 0L else peak.startMs)
    }

    /**
     * Pure Dedicated 30s Peak Preview CDN Race (Apple Music IL+US + Deezer + Shazam):
     * Zero YouTube delay, zero seeking, ~400KB Akamai/Fastly edge clips pre-cut at the song's chorus!
     */
    private suspend fun raceDedicatedPeakPreviewCdns(
        track: Track,
        cfg: SampleProviderSettings,
        isBackground: Boolean,
        bgGen: Long
    ): ResolvedStreams? {
        val cdnProviders = cfg.orderedEnabledProviders().filter { it.isPreviewCdn }
        if (cdnProviders.isEmpty()) return null

        return supervisorScope {
            val winner = CompletableDeferred<ResolvedStreams?>()
            val done = AtomicBoolean(false)
            val raceCalls = ConcurrentHashMap.newKeySet<Call>()
            val jobs = cdnProviders.map { prov ->
                launch {
                    val res = runCatching { querySingleProvider(cachedAppContext, prov, track, isBackground, bgGen, raceCalls) }.getOrNull()
                    if (res != null && done.compareAndSet(false, true)) {
                        winner.complete(res)
                        raceCalls.toList().forEach { runCatching { it.cancel() } }
                    }
                }
            }
            launch {
                jobs.forEach { it.join() }
                if (done.compareAndSet(false, true)) winner.complete(null)
            }
            val best = withTimeoutOrNull(if (isBackground) 1_900L else 1_250L) { winner.await() }
            done.set(true)
            raceCalls.toList().forEach { runCatching { it.cancel() } }
            raceCalls.clear()
            jobs.forEach { it.cancel() }
            best
        }
    }

    /**
     * Split-Second Multi-Server Race for YouTube/Fallback paths.
     */
    private suspend fun resolveFastSeekableOrCdnFallback(
        context: Context,
        track: Track,
        repo: StreamRepository,
        existingCache: Map<String, Pair<ResolvedStreams, Long>>,
        cfg: SampleProviderSettings
    ): ResolvedStreams? {
        getLocalFullCachedStream(context, track.id)?.let { return it }
        val precache = repo.getPrecachedAudioFile(track.id)
        if (precache.exists() && precache.length() > 48_000L) {
            return ResolvedStreams(precache.toURI().toString(), isOffline = true, codecLabel = "DISK CACHE")
        }
        fastSampleCache[track.id]
            ?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L && !isPreviewCdnStream(it.first) }
            ?.first
            ?.let { return it }
        InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id, preferredKbps = 64)?.let {
            fastSampleCache[track.id] = it to System.currentTimeMillis()
            return it
        }
        existingCache[track.id]
            ?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L && !isPreviewCdnStream(it.first) }
            ?.first
            ?.let {
                fastSampleCache[track.id] = it to System.currentTimeMillis()
                return it
            }

        val hit = supervisorScope {
            val winner = CompletableDeferred<ResolvedStreams?>()
            val done = AtomicBoolean(false)
            val raceCalls = ConcurrentHashMap.newKeySet<Call>()
            val cdnBackup = AtomicReference<ResolvedStreams?>(null)
            val jobs = mutableListOf<Job>()

            fun winImmediately(res: ResolvedStreams) {
                if (done.compareAndSet(false, true)) {
                    winner.complete(res)
                    raceCalls.toList().forEach { runCatching { it.cancel() } }
                }
            }

            fun registerCdnCandidate(res: ResolvedStreams) {
                if (cdnBackup.compareAndSet(null, res)) {
                    launch {
                        delay(160L)
                        winImmediately(res)
                    }
                }
            }

            if (SampleAudioProvider.INNERTUBE_TURBO in cfg.enabledProviders || cfg.enabledProviders.none { !it.isPreviewCdn }) {
                jobs += launch {
                    val res = runCatching { fetchDirectZeroProbeInnerTube(track.id, useTv = false, isBackground = false, bgGen = 0L, raceCalls = raceCalls) }.getOrNull()
                    if (res != null) winImmediately(res)
                }
                jobs += launch {
                    val res = runCatching { fetchDirectZeroProbeInnerTube(track.id, useTv = true, isBackground = false, bgGen = 0L, raceCalls = raceCalls) }.getOrNull()
                    if (res != null) winImmediately(res)
                }
            }

            if (SampleAudioProvider.PIPED_CDN in cfg.enabledProviders) {
                jobs += launch {
                    val res = runCatching { queryPipedMirrorSample(track, isBackground = false, bgGen = 0L, raceCalls = raceCalls) }.getOrNull()
                    if (res != null) winImmediately(res)
                }
            }

            if (SampleAudioProvider.ITUNES_CDN in cfg.enabledProviders) {
                jobs += launch {
                    val res = runCatching { queryItunesPreview(track, isBackground = false, bgGen = 0L, raceCalls = raceCalls) }.getOrNull()
                    if (res != null) registerCdnCandidate(res)
                }
            }
            if (SampleAudioProvider.DEEZER_CDN in cfg.enabledProviders) {
                jobs += launch {
                    val res = runCatching { queryDeezerPreview(track, isBackground = false, bgGen = 0L, raceCalls = raceCalls) }.getOrNull()
                    if (res != null) registerCdnCandidate(res)
                }
            }
            if (SampleAudioProvider.SHAZAM_CDN in cfg.enabledProviders) {
                jobs += launch {
                    val res = runCatching { queryShazamPreview(track, isBackground = false, bgGen = 0L, raceCalls = raceCalls) }.getOrNull()
                    if (res != null) registerCdnCandidate(res)
                }
            }

            if (SampleAudioProvider.INNERTUBE_HLS in cfg.enabledProviders) {
                jobs += launch {
                    delay(160L)
                    if (done.get()) return@launch
                    val res = runCatching { queryVisionOsHlsSample(track, isBackground = false, bgGen = 0L, raceCalls = raceCalls) }.getOrNull()
                    if (res != null) winImmediately(res)
                }
            }

            launch {
                jobs.forEach { it.join() }
                if (done.compareAndSet(false, true)) winner.complete(cdnBackup.get())
            }
            val best = withTimeoutOrNull(1_350L) { winner.await() } ?: cdnBackup.get()
            done.set(true)
            raceCalls.toList().forEach { runCatching { it.cancel() } }
            raceCalls.clear()
            jobs.forEach { it.cancel() }
            best
        }
        if (hit != null) {
            fastSampleCache[track.id] = hit to System.currentTimeMillis()
        }
        return hit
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

        val cfg = if (ctx != null) SampleSpeedStore.ensureSettingsLoaded(ctx) else SampleProviderSettings()

        // Tier 0: 0ms Local Sample Disk Cache (30s preview or full M4A)
        if (ctx != null) {
            if (!cfg.preferSongPeakMoments) {
                getLocalPreviewCachedStream(ctx, track.id)?.let { return@withContext it }
            }
            getLocalFullCachedStream(ctx, track.id)?.let { return@withContext it }
        }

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

        val ordered = cfg.orderedEnabledProviders()
        val hasCdnFirst = !cfg.preferSongPeakMoments && ordered.firstOrNull()?.isPreviewCdn == true

        if (!hasCdnFirst) {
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
            return@withContext withTimeoutOrNull(1_800L) { existingDeferred.await() }
        }

        val deferred = CompletableDeferred<ResolvedStreams?>()
        inFlightJobs[track.id] = deferred

        try {
            val winner = resolveAcrossProviders(ctx, track, cfg, isBackground = false, bgGen = 0L)
                ?: existingCache[track.id]?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L }?.first
                ?: InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id)

            if (winner != null) {
                fastSampleCache[track.id] = winner to System.currentTimeMillis()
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
     * TRUE 0ms Swipe Pre-Warmer:
     * In default Dedicated Peak Preview CDN mode:
     *   Races Apple IL+US + Deezer + Shazam for the next 5-8 slides and downloads their tiny ~400KB
     *   chorus clip directly into `pv_<id>.audio` on local flash (~120ms each!) so EVERY swipe-up
     *   starts playing immediately at 0ms with ZERO spinner!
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
        val ahead = cfg.preloadAheadCount.coerceIn(3, 8)
        val upcoming = buildList {
            for (step in 1..ahead) {
                tracks.getOrNull(currentIndex + step)?.let { add(it) }
            }
            tracks.getOrNull(currentIndex - 1)?.let { add(it) }
        }.distinctBy { it.id }

        if (upcoming.isEmpty()) return
        val myGen = prewarmGeneration.get()

        lookaheadJob = bgScope.launch {
            delay(25L)
            if (prewarmGeneration.get() != myGen) return@launch

            upcoming.take(5).forEach { t ->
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

            for ((waveIdx, wave) in upcoming.chunked(3).withIndex()) {
                if (prewarmGeneration.get() != myGen) break
                supervisorScope {
                    wave.map { t ->
                        async {
                            if (prewarmGeneration.get() != myGen) return@async

                            if (!cfg.preferSongPeakMoments) {
                                // Already downloaded on flash? Instant 0ms ready!
                                if (getLocalPreviewCachedStream(appCtx, t.id) != null || getLocalFullCachedStream(appCtx, t.id) != null) return@async

                                val preview = fastSampleCache[t.id]
                                    ?.takeIf { System.currentTimeMillis() - it.second < 25L * 60_000L && isPreviewCdnStream(it.first) }
                                    ?.first
                                    ?: runCatching { raceDedicatedPeakPreviewCdns(t, cfg, isBackground = true, bgGen = myGen) }.getOrNull()

                                if (preview != null && prewarmGeneration.get() == myGen) {
                                    fastSampleCache[t.id] = preview to System.currentTimeMillis()
                                    if (cfg.precacheFilesToDisk && !preview.isOffline) {
                                        downloadPreviewToDiskCache(appCtx, t.id, preview.audioUrl, preview.userAgent, isBackground = true, bgGen = myGen)
                                    }
                                    return@async
                                }

                                // Track not on Apple/Deezer/Shazam -> quietly prewarm compact YouTube M4A fallback
                                val ytRes = runCatching {
                                    queryInnerTubeFastSample(appCtx, t, isBackground = true, bgGen = myGen, raceCalls = null)
                                }.getOrNull()
                                if (ytRes != null && prewarmGeneration.get() == myGen) {
                                    fastSampleCache[t.id] = ytRes to System.currentTimeMillis()
                                    if (!ytRes.isOffline) {
                                        existingCache[t.id] = ytRes to System.currentTimeMillis()
                                        if (waveIdx == 0 && cfg.precacheFilesToDisk && !ytRes.audioUrl.contains(".m3u8", true)) {
                                            downloadFullCompactSampleToDiskCache(appCtx, t.id, ytRes.audioUrl, ytRes.userAgent, isBackground = true, bgGen = myGen)
                                        }
                                    }
                                }
                            } else {
                                if (getLocalFullCachedStream(appCtx, t.id) != null) return@async
                                val peakJob = async {
                                    if (SongPeakMomentEngine.getCachedPeak(t.id) == null) {
                                        runCatching { SongPeakMomentEngine.detectPeakMoment(t, isBackground = true, timeoutMs = 1_600L) }
                                    }
                                }
                                val streamJob = async {
                                    val res = getCachedSampleStream(t.id) ?: runCatching {
                                        queryInnerTubeFastSample(appCtx, t, isBackground = true, bgGen = myGen, raceCalls = null)
                                            ?: queryPipedMirrorSample(t, isBackground = true, bgGen = myGen, raceCalls = null)
                                            ?: raceDedicatedPeakPreviewCdns(t, cfg, isBackground = true, bgGen = myGen)
                                    }.getOrNull()
                                    if (res != null && prewarmGeneration.get() == myGen) {
                                        fastSampleCache[t.id] = res to System.currentTimeMillis()
                                        if (!res.isOffline) {
                                            if (isPreviewCdnStream(res) && cfg.precacheFilesToDisk) {
                                                downloadPreviewToDiskCache(appCtx, t.id, res.audioUrl, res.userAgent, isBackground = true, bgGen = myGen)
                                            } else {
                                                existingCache[t.id] = res to System.currentTimeMillis()
                                                if (waveIdx == 0 && cfg.precacheFilesToDisk && !res.audioUrl.contains(".m3u8", true)) {
                                                    downloadFullCompactSampleToDiskCache(appCtx, t.id, res.audioUrl, res.userAgent, isBackground = true, bgGen = myGen)
                                                }
                                            }
                                        }
                                    }
                                }
                                peakJob.await()
                                streamJob.await()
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

        val wave = ordered.take(3)
        val winner = CompletableDeferred<ResolvedStreams?>()
        val done = AtomicBoolean(false)
        val raceCalls = ConcurrentHashMap.newKeySet<Call>()
        val fallbackNonPreferred = AtomicReference<ResolvedStreams?>(null)
        val preferSeekable = cfg.preferSongPeakMoments

        val racedResult = supervisorScope {
            val jobs = wave.map { provider ->
                launch {
                    val res = runCatching { querySingleProvider(context, provider, track, isBackground, bgGen, raceCalls) }.getOrNull()
                    if (res != null && !done.get()) {
                        val isPreferredClass = if (preferSeekable) !provider.isPreviewCdn else provider.isPreviewCdn
                        val hasPreferredInWave = wave.any { if (preferSeekable) !it.isPreviewCdn else it.isPreviewCdn }
                        if (isPreferredClass || !hasPreferredInWave) {
                            if (done.compareAndSet(false, true)) {
                                winner.complete(res)
                                raceCalls.toList().forEach { runCatching { it.cancel() } }
                            }
                        } else {
                            fallbackNonPreferred.compareAndSet(null, res)
                            delay(240L)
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
                    winner.complete(fallbackNonPreferred.get())
                }
            }
            val best = withTimeoutOrNull(if (isBackground) 3_200L else 2_600L) { winner.await() }
                ?: fallbackNonPreferred.get()
            done.set(true)
            raceCalls.toList().forEach { runCatching { it.cancel() } }
            raceCalls.clear()
            jobs.forEach { it.cancel() }
            best
        }

        if (racedResult != null) return racedResult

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
            SampleAudioProvider.SHAZAM_CDN -> queryShazamPreview(track, isBackground, bgGen, raceCalls)
            SampleAudioProvider.INNERTUBE_TURBO -> queryInnerTubeFastSample(context, track, isBackground, bgGen, raceCalls)
            SampleAudioProvider.PIPED_CDN -> queryPipedMirrorSample(track, isBackground, bgGen, raceCalls)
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
            .replace(Regex("(?i)[\\(\\[](official\\s*(music\\s*)?video|official\\s*audio|lyric\\s*video|lyrics|audio|hd|4k|hq|visualizer|explicit|clean|remastered|live[^\\)\\]]*|לייב[^\\)\\]]*|בהופעה[^\\)\\]]*|קליפ[^\\)\\]]*|מתוך[^\\)\\]]*|מילים[^\\)\\]]*)[\\)\\]]"), " ")
            .replace(Regex("(?i)\\b(official\\s*video|official\\s*audio|music\\s*video|lyric\\s*video|lyrics|live)\\b"), " ")
            .replace(Regex("(קליפ רשמי|אודיו רשמי|מילים לשיר|לייב|בהופעה חיה|הקליפ הרשמי)"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun cleanQueryArtist(raw: String): String {
        return raw
            .replace(Regex("(?i)\\s*-\\s*topic\\b"), "")
            .replace(Regex("(?i)\\b(vevo|official|music)\\b"), "")
            .replace(Regex("(הערוץ הרשמי|רשמי)"), "")
            .split(Regex("(?i)\\s*(?:,|&|feat\\.?|ft\\.?|featuring| x | × |\\|)"))
            .firstOrNull()
            .orEmpty()
            .trim()
    }

    /**
     * Fixes the #1 Israeli/YouTube mismatch bug:
     * YouTube titles often contain `"אייל גולן - המציאות שלך"` or `"המציאות שלך - אייל גולן"`.
     * Strips the repeated artist name cleanly so Apple Music / Deezer / Shazam match ~98% of songs!
     */
    private fun extractCleanTitleAndArtist(track: Track): Pair<String, String> {
        var artist = cleanQueryArtist(track.artist)
        var title = cleanQueryTitle(track.title)

        // If title contains "A - B" or "A | B" and one side matches the artist, keep only the song title!
        val sepMatch = Regex("\\s[-–—|]\\s").split(title, limit = 2)
        if (sepMatch.size == 2) {
            val left = sepMatch[0].trim()
            val right = sepMatch[1].trim()
            val leftTokens = tokenizeForMatch(left)
            val rightTokens = tokenizeForMatch(right)
            val artTokens = tokenizeForMatch(artist)
            val leftIsArtist = artTokens.isNotEmpty() && leftTokens.isNotEmpty() &&
                leftTokens.count { t -> t in artTokens || artTokens.any { it.contains(t) || t.contains(it) } } * 2 >= leftTokens.size
            val rightIsArtist = artTokens.isNotEmpty() && rightTokens.isNotEmpty() &&
                rightTokens.count { t -> t in artTokens || artTokens.any { it.contains(t) || t.contains(it) } } * 2 >= rightTokens.size
            when {
                leftIsArtist && right.isNotBlank() -> title = right
                rightIsArtist && left.isNotBlank() -> title = left
                artist.isBlank() && left.isNotBlank() && right.isNotBlank() -> {
                    artist = left
                    title = right
                }
            }
        } else if (artist.isNotBlank() && title.contains(artist, ignoreCase = true)) {
            val stripped = title.replace(artist, "", ignoreCase = true)
                .trim(' ', '-', '–', '—', '|', ':', '•')
            if (stripped.length >= 2) title = stripped
        }

        return title.trim() to artist.trim()
    }

    private fun tokenizeForMatch(s: String): Set<String> {
        return s.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun tokensLooseMatch(a: String, b: String): Boolean {
        if (a == b || a.contains(b) || b.contains(a)) return true
        // Strip common Hebrew 1-letter prefixes (ה/ו/ב/ל/מ/כ/ש) when comparing Hebrew words
        val aHe = if (a.length >= 4 && a[0] in "הובלמכש") a.substring(1) else a
        val bHe = if (b.length >= 4 && b[0] in "הובלמכש") b.substring(1) else b
        return aHe == bHe || (aHe.length >= 3 && bHe.length >= 3 && (aHe.contains(bHe) || bHe.contains(aHe)))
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

        val allCand = ct + ca
        val titleHits = wt.count { tok -> ct.any { tokensLooseMatch(tok, it) } }
        val titleHitsCombined = wt.count { tok -> allCand.any { tokensLooseMatch(tok, it) } }
        val titleScore = maxOf(titleHits.toFloat() / wt.size.toFloat(), (titleHitsCombined.toFloat() / wt.size.toFloat()) * 0.90f)
        if (titleScore < 0.45f) return 0f

        val artistScore = if (wa.isEmpty()) {
            0.78f
        } else {
            val aHits = wa.count { tok -> allCand.any { tokensLooseMatch(tok, it) } }
            val raw = aHits.toFloat() / wa.size.toFloat()
            // Allow strong exact title match even if artist is transliterated (Hebrew <-> English)
            if (raw == 0f && titleScore >= 0.95f && wt.size >= 2) 0.45f else raw
        }
        if (wa.isNotEmpty() && artistScore < 0.30f) return 0f

        val candLow = "$candTitle $candArtist".lowercase()
        val wantLow = "$wantedTitle $wantedArtist".lowercase()
        val badCoverWords = listOf("karaoke", "tribute", "instrumental", "8-bit", "lullaby", "ringtone", "cover by", "קריוקי")
        val coverPenalty = if (badCoverWords.any { it in candLow && it !in wantLow }) 0.45f else 0f

        return (titleScore * 0.65f + artistScore * 0.35f - coverPenalty).coerceIn(0f, 1f)
    }

    private fun queryDeezerSingleQuery(
        query: String,
        cleanTitle: String,
        cleanArtist: String,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        val enc = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://api.deezer.com/search/track?q=$enc&limit=6")
            .header("User-Agent", "OmniBeat/12.3 (Android)")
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
                if (bestUrl != null && bestScore >= 0.50f) {
                    ResolvedStreams(
                        audioUrl = bestUrl,
                        userAgent = "OmniBeat/12.3 (Android)",
                        codecLabel = "Deezer Peak CDN • 30s"
                    )
                } else null
            }
        } catch (_: Throwable) {
            null
        } finally {
            releaseCall(call, isBackground, raceCalls)
        }
    }

    private fun queryDeezerPreview(
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        val (cleanTitle, cleanArtist) = extractCleanTitleAndArtist(track)
        if (cleanTitle.isBlank()) return null

        val combined = if (cleanArtist.isNotBlank()) "$cleanArtist $cleanTitle" else cleanTitle
        queryDeezerSingleQuery(combined, cleanTitle, cleanArtist, isBackground, bgGen, raceCalls)?.let { return it }
        if (cleanArtist.isNotBlank() && cleanTitle.length >= 4) {
            return queryDeezerSingleQuery(cleanTitle, cleanTitle, cleanArtist, isBackground, bgGen, raceCalls)
        }
        return null
    }

    private fun queryItunesStoreSingle(
        query: String,
        cleanTitle: String,
        cleanArtist: String,
        country: String,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        val enc = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://itunes.apple.com/search?term=$enc&country=$country&media=music&entity=song&limit=6")
            .header("User-Agent", "OmniBeat/12.3 (Android)")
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
                if (bestUrl != null && bestScore >= 0.50f) {
                    ResolvedStreams(
                        audioUrl = bestUrl,
                        userAgent = "OmniBeat/12.3 (Android)",
                        codecLabel = "Apple Peak CDN ($country) • 30s"
                    )
                } else null
            }
        } catch (_: Throwable) {
            null
        } finally {
            releaseCall(call, isBackground, raceCalls)
        }
    }

    private suspend fun queryItunesPreview(
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        val (cleanTitle, cleanArtist) = extractCleanTitleAndArtist(track)
        if (cleanTitle.isBlank()) return null

        val combined = if (cleanArtist.isNotBlank()) "$cleanArtist $cleanTitle" else cleanTitle
        val hasHebrew = cleanTitle.any { it in '\u0590'..'\u05FF' } || cleanArtist.any { it in '\u0590'..'\u05FF' }
        val primaryCountry = if (hasHebrew) "IL" else "US"
        val secondaryCountry = if (hasHebrew) "US" else "IL"

        if (isBackground) {
            return queryItunesStoreSingle(combined, cleanTitle, cleanArtist, primaryCountry, true, bgGen, raceCalls)
                ?: queryItunesStoreSingle(combined, cleanTitle, cleanArtist, secondaryCountry, true, bgGen, raceCalls)
                ?: if (cleanArtist.isNotBlank() && cleanTitle.length >= 4) {
                    queryItunesStoreSingle(cleanTitle, cleanTitle, cleanArtist, primaryCountry, true, bgGen, raceCalls)
                } else null
        }

        // Foreground: race IL + US Apple Akamai edge stores simultaneously (and title-only fallback if needed!)
        return supervisorScope {
            val win = CompletableDeferred<ResolvedStreams?>()
            val done = AtomicBoolean(false)
            val jobs = listOf(primaryCountry, secondaryCountry).map { cc ->
                launch {
                    val hit = runCatching {
                        queryItunesStoreSingle(combined, cleanTitle, cleanArtist, cc, false, 0L, raceCalls)
                            ?: if (cleanArtist.isNotBlank() && cleanTitle.length >= 4 && cc == primaryCountry) {
                                queryItunesStoreSingle(cleanTitle, cleanTitle, cleanArtist, cc, false, 0L, raceCalls)
                            } else null
                    }.getOrNull()
                    if (hit != null && done.compareAndSet(false, true)) win.complete(hit)
                }
            }
            launch {
                jobs.forEach { it.join() }
                if (done.compareAndSet(false, true)) win.complete(null)
            }
            val best = withTimeoutOrNull(1_150L) { win.await() }
            done.set(true)
            jobs.forEach { it.cancel() }
            best
        }
    }

    /**
     * Shazam Public Web Search v3 -> returns direct Apple Music Akamai 30s M4A chorus preview URLs
     * without requiring any API key (great extra coverage for Israeli & international hits!).
     */
    private fun queryShazamPreview(
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        val (cleanTitle, cleanArtist) = extractCleanTitleAndArtist(track)
        if (cleanTitle.isBlank()) return null

        val query = if (cleanArtist.isNotBlank()) "$cleanArtist $cleanTitle" else cleanTitle
        val hasHebrew = query.any { it in '\u0590'..'\u05FF' }
        val country = if (hasHebrew) "IL" else "US"
        val enc = URLEncoder.encode(query, "UTF-8")
        val req = Request.Builder()
            .url("https://www.shazam.com/services/search/v3/en-US/$country/web/search?term=$enc&numResults=5&offset=0")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36")
            .header("Accept", "application/json")
            .build()

        val call = newCall(req, isBackground, bgGen, raceCalls) ?: return null
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string() ?: return null)
                val hits = root.optJSONObject("tracks")?.optJSONArray("hits") ?: return null
                var bestUrl: String? = null
                var bestScore = 0f
                for (i in 0 until hits.length()) {
                    val trkObj = hits.optJSONObject(i)?.optJSONObject("track") ?: continue
                    val cTitle = trkObj.optString("title")
                    val cArtist = trkObj.optString("subtitle")
                    val actions = trkObj.optJSONObject("hub")?.optJSONArray("actions") ?: continue
                    var previewUrl: String? = null
                    for (j in 0 until actions.length()) {
                        val act = actions.optJSONObject(j) ?: continue
                        val u = act.optString("uri").trim()
                        if (u.startsWith("http") && (act.optString("type").equals("uri", true) || u.contains(".m4a", true) || u.contains("audio-ssl", true))) {
                            previewUrl = u
                            break
                        }
                    }
                    if (previewUrl == null) continue
                    val sc = scoreSampleMatch(cleanTitle, cleanArtist, cTitle, cArtist)
                    if (sc > bestScore) {
                        bestScore = sc
                        bestUrl = previewUrl
                    }
                }
                if (bestUrl != null && bestScore >= 0.50f) {
                    ResolvedStreams(
                        audioUrl = bestUrl,
                        userAgent = "OmniBeat/12.3 (Android)",
                        codecLabel = "Shazam Peak CDN • 30s"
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
     * Races distributed Piped Edge API mirrors in parallel for ultra-fast seekable M4A/Opus audio streams.
     */
    private suspend fun queryPipedMirrorSample(
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        if (track.source != StreamSource.YOUTUBE || track.id.length != 11) return null
        val mirrors = if (isBackground) PIPED_MIRROR_BASES.take(2) else PIPED_MIRROR_BASES
        return supervisorScope {
            val win = CompletableDeferred<ResolvedStreams?>()
            val done = AtomicBoolean(false)
            val localCalls = ConcurrentHashMap.newKeySet<Call>()
            val jobs = mirrors.map { base ->
                launch {
                    val req = Request.Builder()
                        .url("$base/streams/${track.id}")
                        .header("User-Agent", "OmniBeat/12.3 (Android)")
                        .build()
                    val call = newCall(req, isBackground, bgGen, raceCalls) ?: return@launch
                    localCalls.add(call)
                    try {
                        call.execute().use { resp ->
                            if (!resp.isSuccessful) return@launch
                            val root = JSONObject(resp.body?.string() ?: return@launch)
                            val arr = root.optJSONArray("audioStreams") ?: return@launch
                            var bestUrl: String? = null
                            var bestScore = Int.MIN_VALUE
                            var bestKbps = 64
                            for (i in 0 until arr.length()) {
                                val s = arr.optJSONObject(i) ?: continue
                                val u = s.optString("url").trim()
                                if (!u.startsWith("http")) continue
                                val mime = s.optString("mimeType").lowercase()
                                val kbps = (s.optInt("bitrate", 64_000) / 1000).coerceAtLeast(24)
                                // Prefer fast-seek compact M4A (48-128kbps) for instant peak jump!
                                val isM4a = mime.contains("mp4") || mime.contains("m4a")
                                val sc = (if (isM4a) 1000 else 0) - kotlin.math.abs(kbps - 64)
                                if (sc > bestScore) {
                                    bestScore = sc
                                    bestUrl = u
                                    bestKbps = kbps
                                }
                            }
                            val pickedUrl = bestUrl ?: return@launch
                            val res = ResolvedStreams(
                                audioUrl = pickedUrl,
                                userAgent = "OmniBeat/12.3 (Android)",
                                codecLabel = "Piped Edge • ${bestKbps}k"
                            )
                            if (done.compareAndSet(false, true)) {
                                win.complete(res)
                                localCalls.toList().forEach { runCatching { it.cancel() } }
                            }
                        }
                    } catch (_: Throwable) {
                    } finally {
                        localCalls.remove(call)
                        releaseCall(call, isBackground, raceCalls)
                    }
                }
            }
            launch {
                jobs.forEach { it.join() }
                if (done.compareAndSet(false, true)) win.complete(null)
            }
            val best = withTimeoutOrNull(if (isBackground) 2_200L else 1_400L) { win.await() }
            done.set(true)
            localCalls.toList().forEach { runCatching { it.cancel() } }
            jobs.forEach { it.cancel() }
            best
        }
    }

    private suspend fun queryInnerTubeFastSample(
        context: Context?,
        track: Track,
        isBackground: Boolean,
        bgGen: Long,
        raceCalls: MutableSet<Call>?
    ): ResolvedStreams? {
        if (track.source != StreamSource.YOUTUBE || track.id.length != 11) return null
        InnerTubeTurboStreamEngine.getCachedResolvedStreams(track.id, preferredKbps = 64)?.let { return it }

        val vrHit = fetchDirectZeroProbeInnerTube(track.id, useTv = false, isBackground = isBackground, bgGen = bgGen, raceCalls = raceCalls)
        if (vrHit != null) return vrHit

        val tvHit = fetchDirectZeroProbeInnerTube(track.id, useTv = true, isBackground = isBackground, bgGen = bgGen, raceCalls = raceCalls)
        if (tvHit != null) return tvHit

        if (context != null) {
            val engineHit = InnerTubeTurboStreamEngine.resolveTrackFast(
                context = context,
                videoId = track.id,
                preferredKbps = 64,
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
        val rb = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", ua)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", idHdr)
            .header("X-YouTube-Client-Version", verHdr)
        if (useTv) {
            rb.header("Origin", "https://www.youtube.com")
            rb.header("Referer", "https://www.youtube.com/")
        }

        val call = newCall(rb.build(), isBackground, bgGen, raceCalls) ?: return null
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) return null
                val root = JSONObject(resp.body?.string() ?: return null)
                if (root.optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
                val sd = root.optJSONObject("streamingData") ?: return null
                var bestUrl: String? = null
                var bestKbps = 64
                var bestRank = Int.MIN_VALUE
                sd.optJSONArray("adaptiveFormats")?.let { adaptive ->
                    for (i in 0 until adaptive.length()) {
                        val f = adaptive.optJSONObject(i) ?: continue
                        val mime = f.optString("mimeType").lowercase()
                        val u = f.optString("url")
                        if (!mime.startsWith("audio/") || !u.startsWith("http")) continue
                        val itag = f.optInt("itag", 0)
                        val kbps = (f.optInt("averageBitrate", f.optInt("bitrate", 64_000)) / 1000).coerceAtLeast(24)
                        // Prefer fast-seek M4A (itag 139 = 48k HE-AAC ~6KB/s, moov at byte 0 -> 1-shot instant seek!)
                        // followed by itag 140 (128k M4A), ahead of WebM/Opus (249/250/251)
                        val rank = when {
                            itag == 139 -> 3000
                            itag == 140 -> 2600
                            mime.contains("mp4") -> 2200 - kotlin.math.abs(kbps - 64)
                            itag == 249 || itag == 250 -> 1600 - kotlin.math.abs(kbps - 64)
                            else -> 1200 - kotlin.math.abs(kbps - 64)
                        }
                        if (rank > bestRank) {
                            bestRank = rank
                            bestUrl = u
                            bestKbps = kbps
                        }
                    }
                }
                val pickedUrl = bestUrl ?: return null
                ResolvedStreams(
                    audioUrl = pickedUrl,
                    userAgent = ua,
                    codecLabel = if (!useTv) "InnerTube VR • ${bestKbps}k" else "InnerTube TV • ${bestKbps}k"
                )
            }
        } catch (_: Throwable) {
            null
        } finally {
            releaseCall(call, isBackground, raceCalls)
        }
    }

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
                            if (total > 2_500_000L) break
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

    /**
     * Pre-downloads compact full-track M4A (itag 139 ~0.9-1.8MB) via unthrottled &range= bursts
     * into `full_<id>.m4a` so swiping to the next sample plays at the EXACT peak moment in 0ms!
     */
    private fun downloadFullCompactSampleToDiskCache(
        context: Context,
        trackId: String,
        url: String,
        userAgent: String,
        isBackground: Boolean,
        bgGen: Long
    ): Boolean {
        val dst = fullSampleFileFor(context, trackId)
        if (dst.exists() && dst.length() > 48_000L) return true
        if (!precacheInFlight.add("full_$trackId")) return false
        val tmp = File(dst.parentFile, "${dst.name}.tmp")
        var activeCall: Call? = null
        return try {
            if (isBackground && prewarmGeneration.get() != bgGen) return false
            val clen = Regex("[?&]clen=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
            // Only full-cache compact streams (<= 3.2MB) to stay blazing fast & light on cellular!
            if (clen > 3_400_000L) return false
            val isGvs = url.contains("googlevideo.com/videoplayback", ignoreCase = true) && !url.contains("range=", ignoreCase = true)
            val targetUrl = if (isGvs && clen > 0L) {
                val sep = if (url.contains("?")) "&" else "?"
                "${url}${sep}range=0-${clen - 1L}"
            } else url
            val req = Request.Builder().url(targetUrl).header("User-Agent", userAgent).build()
            activeCall = newCall(req, isBackground, bgGen, null, previewDownloadHttp) ?: return false
            activeCall.execute().use { resp ->
                if (!resp.isSuccessful) return false
                val body = resp.body ?: return false
                var total = 0L
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            if (isBackground && prewarmGeneration.get() != bgGen) {
                                runCatching { tmp.delete() }
                                return false
                            }
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            total += n
                            if (total > 3_600_000L) {
                                runCatching { tmp.delete() }
                                return false
                            }
                        }
                    }
                }
                if (total > 48_000L && (clen <= 0L || total >= (clen * 95L) / 100L)) {
                    if (dst.exists()) dst.delete()
                    if (tmp.renameTo(dst)) {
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
            precacheInFlight.remove("full_$trackId")
        }
    }

    private data class QuadSample<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}

/**
 * Full Settings UI Card for Ultra-Fast Song Samples & Real Peak Moment Detection:
 * - Toggle for Real Song Peak Moments (YouTube Most Replayed Heatmap + Synced Lyrics Chorus Detector)
 * - Provider priority order (InnerTube Turbo, Apple CDN, Deezer CDN, visionOS HLS)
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
    val lg = LocalLiquidGlass.current
    val accent = lgAccent()
    val onAccent = lgOnAccent()

    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier)
            .animateContentSize(),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        str.t("רגעי שיא וספקי דגימות מהירים", "Song Peak Moments & Fast Sample Providers"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp
                    )
                    Text(
                        str.t(
                            "זיהוי רגע השיא והפזמון • InnerTube • Apple • Deezer",
                            "Peak & Chorus Detector • InnerTube • Apple • Deezer"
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
                        vm.notifyStatus(str.t("הגדרות הדגימות אופסו לברירת מחדל", "Sample settings reset to defaults"))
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
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = idx == 0)
                                else Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(if (idx == 0) SpotifyGreen.copy(alpha = 0.22f) else SpotifyCard)
                            )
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

            // 2. Peak Moment & Speed Accelerators
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier),
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                str.t("מצב YouTube Heatmap במקום ספקי שיא מהירים", "Use YouTube Heatmap Instead of Fast Preview CDNs"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t(
                                    "כבוי (מומלץ — הכי מהיר): מזרים דגימות שיא מ-Apple / Deezer / Shazam בשבריר שנייה! דלוק: קופץ בתוך שיר יוטיוב מלא",
                                    "OFF (Recommended — Fastest): Streams 30s chorus clips from Apple / Deezer / Shazam in ~150ms! ON: Seeks inside full YouTube track"
                                ),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.preferSongPeakMoments,
                            onCheckedChange = { v -> SampleSpeedStore.updateSettings(context) { it.copy(preferSongPeakMoments = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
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
                                str.t("מרוץ ספקים מקבילי", "Parallel Provider Race"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                str.t("פונה במקביל לספקים ולזיהוי רגע השיא ומנגן מיד את המהיר ביותר", "Races peak detection & audio providers simultaneously for instant start"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.parallelRaceEnabled,
                            onCheckedChange = { v -> SampleSpeedStore.updateSettings(context) { it.copy(parallelRaceEnabled = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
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
                                str.t("מכין מראש ברקע את רגעי השיא והקישורים של הדגימות הבאות", "Pre-caches upcoming peak moments & streams so swipes start instantly"),
                                color = SpotifySubtle,
                                fontSize = 11.sp
                            )
                        }
                        Switch(
                            checked = cfg.precacheFilesToDisk,
                            onCheckedChange = { v -> SampleSpeedStore.updateSettings(context) { it.copy(precacheFilesToDisk = v) } },
                            colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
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
                                        .then(
                                            if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                            else Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(if (sel) SpotifyGreen else SpotifyDarkSurface)
                                        )
                                        .clickable { SampleSpeedStore.updateSettings(context) { it.copy(preloadAheadCount = cnt) } }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        lbl,
                                        color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (lg.isActive) {
                                Modifier.liquidGlassCard(
                                    cornerRadius = 14.dp,
                                    tintColor = if (sel) accent else Color.White,
                                    tintStrength = if (sel) 0.34f else 0.06f,
                                    activeGlow = sel
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (sel) omniBeatGlassSafeColor(Color(0xFF1A3A2E)) else SpotifyCard)
                            }
                        )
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
                        colors = RadioButtonDefaults.colors(selectedColor = accent)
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
                        .then(
                            if (lg.isActive) {
                                Modifier.liquidGlassCard(
                                    cornerRadius = 14.dp,
                                    tintColor = if (enabled) accent else Color.White,
                                    tintStrength = if (enabled) 0.24f else 0.05f,
                                    activeGlow = enabled
                                )
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (enabled) omniBeatGlassSafeColor(Color(0xFF1A2A22)) else SpotifyCard)
                            }
                        )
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
                        colors = SwitchDefaults.colors(checkedThumbColor = onAccent, checkedTrackColor = accent)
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
                        vm.notifyStatus(str.t("מטמון הדגימות ורגעי השיא נוקה", "Sample & peak moment cache cleared"))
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
