package com.sonify.app

import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.text.Html
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.pow

data class LyricsContrastPalette(
    val cardBackground: Color,
    val headerText: Color,
    val activeLine: Color,
    val pastLine: Color,
    val upcomingLine: Color,
    val translationActive: Color,
    val translationInactive: Color,
    val pillBackground: Color,
    val pillText: Color
)

/**
 * WCAG 2.1 Perceptual Contrast Engine for Lyrics & Podcast Transcripts.
 * Guarantees crisp readability on dark, bright, saturated, or monochrome album covers
 * so lyrics NEVER vanish into the background!
 */
fun computeLyricsContrastPalette(accentColorLong: Long, isPodcast: Boolean = false): LyricsContrastPalette {
    val rawArgb = accentColorLong.toInt()
    val hsv = FloatArray(3)
    AndroidColor.colorToHSV(rawArgb, hsv)

    val hue = if (isPodcast && hsv[1] < 0.18f) 6f else hsv[0]
    val sat = if (isPodcast) hsv[1].coerceIn(0.42f, 0.78f) else hsv[1].coerceIn(0.24f, 0.72f)
    val value = if (isPodcast) hsv[2].coerceIn(0.36f, 0.64f) else hsv[2].coerceIn(0.28f, 0.54f)

    val shapedArgb = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
    val bgColor = Color(shapedArgb)
    val bgLum = relativeLuminance(shapedArgb)

    val whiteContrast = contrastRatio(1.0, bgLum)
    val darkContrast = contrastRatio(bgLum, 0.015)

    val preferLightText = whiteContrast >= darkContrast || whiteContrast >= 4.2

    return if (preferLightText) {
        LyricsContrastPalette(
            cardBackground = bgColor,
            headerText = Color.White,
            activeLine = Color.White,
            pastLine = Color.White.copy(alpha = 0.74f),
            upcomingLine = Color.White.copy(alpha = 0.46f),
            translationActive = Color(0xFFE8FFF0),
            translationInactive = Color.White.copy(alpha = 0.62f),
            pillBackground = Color.Black.copy(alpha = 0.34f),
            pillText = Color.White
        )
    } else {
        LyricsContrastPalette(
            cardBackground = bgColor,
            headerText = Color(0xFF101010),
            activeLine = Color(0xFF0A0A0A),
            pastLine = Color(0xFF181818).copy(alpha = 0.74f),
            upcomingLine = Color(0xFF181818).copy(alpha = 0.46f),
            translationActive = omniBeatGlassSafeColor(Color(0xFF0A2416)),
            translationInactive = Color(0xFF181818).copy(alpha = 0.64f),
            pillBackground = Color.White.copy(alpha = 0.42f),
            pillText = Color(0xFF0A0A0A)
        )
    }
}

private fun relativeLuminance(argb: Int): Double {
    fun linearize(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * linearize(AndroidColor.red(argb)) +
        0.7152 * linearize(AndroidColor.green(argb)) +
        0.0722 * linearize(AndroidColor.blue(argb))
}

private fun contrastRatio(l1: Double, l2: Double): Double {
    val lighter = maxOf(l1, l2)
    val darker = minOf(l1, l2)
    return (lighter + 0.05) / (darker + 0.05)
}

/**
 * Dedicated 8-Source Duration-Matched Synced Lyrics Engine
 * + Multi-Timestamp & Offset-Aware LRC Parser
 * + Strictly-Verified YouTube Music Original-Language Fallback
 * + Hebrew-First Podcast Transcript Engine.
 */
class LyricsEngine(private val context: Context) {

    private val http = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .cache(Cache(File(context.cacheDir, "lyrics_http_cache"), 10L * 1024L * 1024L))
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(14, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(6, 3, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .build()

    private val fastMetaHttp = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(1200, TimeUnit.MILLISECONDS)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .callTimeout(1800, TimeUnit.MILLISECONDS)
        .followRedirects(true)
        .build()

    private val sponsorBlockCache = java.util.concurrent.ConcurrentHashMap<String, OffTopicTiming>()

    private val browserUa = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private val androidMusicUa = "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14; Pixel 8) gzip"
    private val songCacheSuffix = "_v11"

    private data class CachedLyricsPayload(
        val lines: List<LyricLine>,
        val savedDurationMs: Long = 0L,
        val isRealSynced: Boolean = true,
        val provider: LyricsSourceProvider? = null,
        val savedAtMs: Long = 0L,
        val isNegativeMiss: Boolean = false
    )

    private data class LyricsCandidate(
        val lines: List<LyricLine>,
        val candidateDurationMs: Long = 0L,
        val isVideoIdExact: Boolean = false,
        val isSynced: Boolean = false,
        val sourcePriority: Int = 0,
        val provider: LyricsSourceProvider = LyricsSourceProvider.LRCLIB
    )

    private data class OffTopicTiming(
        val introOffsetMs: Long = 0L,
        val totalOffTopicMs: Long = 0L
    )

    private val lyricsCacheDir: File
        get() = File(context.filesDir, "lyrics_cache").apply { if (!exists()) mkdirs() }

    private fun JSONObject.safeStr(key: String): String {
        if (isNull(key)) return ""
        val v = optString(key, "").trim()
        return if (v.equals("null", true)) "" else v
    }

    private fun cacheFile(trackId: String, suffix: String = songCacheSuffix): File {
        val safe = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(lyricsCacheDir, "$safe$suffix.json")
    }

    fun clearCache() {
        runCatching { lyricsCacheDir.listFiles()?.forEach { it.delete() } }
    }

    private fun isNetworkAvailable(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    private fun isOnWifi(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }.getOrDefault(false)
    }

    private fun buildMetaCacheKey(track: Track): String {
        val t = normalizeTokens(cleanTitle(track.title)).joinToString("_")
        val a = normalizeTokens(cleanArtist(track.artist)).joinToString("_")
        if (t.isBlank()) return ""
        val raw = "${a}__${t}"
        return "meta_${raw.hashCode().toUInt().toString(16)}"
    }

    private fun getCachedPayload(trackId: String, suffix: String = songCacheSuffix): CachedLyricsPayload? {
        val f = cacheFile(trackId, suffix)
        if (!f.exists()) return null
        return runCatching {
            val raw = f.readText().trim()
            if (raw.startsWith("{")) {
                val obj = JSONObject(raw)
                val savedAt = obj.optLong("ts", f.lastModified())
                if (obj.optBoolean("empty", false)) {
                    return@runCatching CachedLyricsPayload(emptyList(), obj.optLong("dur", 0L), false, null, savedAt, isNegativeMiss = true)
                }
                val dur = obj.optLong("dur", 0L)
                val synced = obj.optBoolean("synced", true)
                val provName = obj.safeStr("prov")
                val prov = if (provName.isNotBlank()) runCatching { LyricsSourceProvider.valueOf(provName) }.getOrNull() else null
                val arr = obj.optJSONArray("lines") ?: return@runCatching null
                val lines = List(arr.length()) { i ->
                    val o = arr.optJSONObject(i)
                    LyricLine(o.optLong("t", 0L), o.safeStr("x"))
                }.filter { it.text.isNotBlank() }
                if (lines.isEmpty()) null else CachedLyricsPayload(lines, dur, synced, prov, savedAt, isNegativeMiss = false)
            } else {
                val arr = JSONArray(raw)
                val lines = List(arr.length()) { i ->
                    val o = arr.optJSONObject(i)
                    LyricLine(o.optLong("t", 0L), o.safeStr("x"))
                }.filter { it.text.isNotBlank() }
                if (lines.isEmpty()) null else CachedLyricsPayload(lines, 0L, hasRealTimestamps(lines))
            }
        }.getOrNull()
    }

    fun getCached(trackId: String, suffix: String = songCacheSuffix): List<LyricLine> =
        getCachedPayload(trackId, suffix)?.lines.orEmpty()

    /**
     * Multi-tier offline cache lookup (current version -> legacy versions -> normalized title+artist key)
     * so cached songs & local audio files keep their lyrics even with zero reception or after app updates.
     */
    private fun getCachedOfflineFallback(track: Track): CachedLyricsPayload? {
        val suffixes = listOf(songCacheSuffix, "_v10", "_v8", "_v7", "_v6", "_v5", "")
        for (suf in suffixes) {
            val hit = getCachedPayload(track.id, suf)
            if (hit != null && hit.lines.isNotEmpty()) return hit
        }
        val metaKey = buildMetaCacheKey(track)
        if (metaKey.isNotBlank()) {
            val metaHit = getCachedPayload(metaKey, "_meta")
            if (metaHit != null && metaHit.lines.isNotEmpty()) return metaHit
        }
        return null
    }

    private fun saveCache(
        trackId: String,
        lines: List<LyricLine>,
        suffix: String = songCacheSuffix,
        trackForMetaKey: Track? = null,
        savedDurationMs: Long = 0L,
        isRealSynced: Boolean = true,
        provider: LyricsSourceProvider? = null
    ) {
        if (lines.isEmpty()) return
        if (provider != null) ActiveLyricsSourceStore.record(trackId, provider)
        runCatching {
            val arr = JSONArray()
            lines.forEach { l -> arr.put(JSONObject().apply { put("t", l.timeMs); put("x", l.text) }) }
            val wrapper = JSONObject().apply {
                put("dur", savedDurationMs.coerceAtLeast(0L))
                put("synced", isRealSynced)
                put("ts", System.currentTimeMillis())
                if (provider != null) put("prov", provider.name)
                put("lines", arr)
            }
            val serialized = wrapper.toString()
            cacheFile(trackId, suffix).writeText(serialized)
            if (trackForMetaKey != null) {
                val metaKey = buildMetaCacheKey(trackForMetaKey)
                if (metaKey.isNotBlank()) {
                    cacheFile(metaKey, "_meta").writeText(serialized)
                }
            }
        }
    }

    private fun saveNegativeMissCache(trackId: String, expectedDurationMs: Long) {
        runCatching {
            val wrapper = JSONObject().apply {
                put("empty", true)
                put("dur", expectedDurationMs.coerceAtLeast(0L))
                put("ts", System.currentTimeMillis())
            }
            cacheFile(trackId, songCacheSuffix).writeText(wrapper.toString())
        }
    }

    /**
     * Progress-bar-based lyric position alignment for no-reception / offline / unsynced playback:
     * - When lyrics have no real timestamps (plain text or synthetic 3.2-3.5s spacing), distributes
     *   every line proportionally across the song's real progress bar `[intro .. outro]` weighted by
     *   line character/word length so the active highlight tracks the progress bar smoothly 0% -> 100%.
     * - When offline/no-reception cached synced lyrics overflow or are heavily misaligned with the
     *   local audio file's actual progress-bar duration, rescales/clamps them cleanly onto `[0 .. durationMs]`.
     */
    fun alignLyricsToProgressBar(
        lines: List<LyricLine>,
        trackDurationMs: Long,
        forceProgressBarMapping: Boolean = false
    ): List<LyricLine> {
        if (lines.isEmpty()) return emptyList()
        val sorted = lines.filter { it.text.isNotBlank() }.sortedBy { it.timeMs }
        if (sorted.isEmpty()) return emptyList()
        if (trackDurationMs < 15_000L) return sorted

        val hasRealSync = hasRealTimestamps(sorted) && !forceProgressBarMapping
        val lastMs = sorted.last().timeMs

        // If timestamps are genuinely synced and fit comfortably within the progress bar, keep exact sync!
        if (hasRealSync && lastMs in (trackDurationMs / 3L)..(trackDurationMs + 2_500L)) {
            val maxClamp = (trackDurationMs - 300L).coerceAtLeast(0L)
            return sorted.map { l ->
                if (l.timeMs > maxClamp) l.copy(timeMs = maxClamp) else l
            }
        }

        // If synced lyrics overflow the offline/local track's progress bar, rescale proportionally to preserve pacing!
        if (hasRealSync && lastMs > trackDurationMs + 2_500L) {
            val targetEndMs = (trackDurationMs * 0.95).toLong().coerceAtLeast(10_000L)
            val scale = targetEndMs.toDouble() / lastMs.toDouble()
            return sorted.map { l ->
                l.copy(timeMs = (l.timeMs * scale).toLong().coerceIn(0L, targetEndMs))
            }
        }

        // Unsynced / plain / no-reception progress-bar alignment weighted by each line's sung text length
        val introPadMs = (trackDurationMs * 0.012).toLong().coerceIn(400L, 2_200L)
        val outroEndMs = (trackDurationMs * 0.94).toLong().coerceAtLeast(introPadMs + 6_000L)
        val usableSpanMs = (outroEndMs - introPadMs).coerceAtLeast(4_000L)

        if (sorted.size == 1) {
            return listOf(sorted.first().copy(timeMs = introPadMs))
        }

        val weights = sorted.map { line ->
            val charWeight = line.text.length.coerceIn(6, 72).toDouble()
            val wordWeight = line.text.split(Regex("\\s+")).count { it.isNotBlank() }.coerceIn(1, 18) * 2.5
            charWeight + wordWeight
        }
        val totalWeight = weights.sum().coerceAtLeast(1.0)
        var cumulative = 0.0
        return sorted.mapIndexed { idx, line ->
            val frac = (cumulative / totalWeight).coerceIn(0.0, 1.0)
            cumulative += weights[idx]
            val mappedMs = introPadMs + (usableSpanMs * frac).toLong()
            line.copy(timeMs = mappedMs.coerceIn(0L, outroEndMs))
        }
    }

    /**
     * Resolves the active lyric line index directly from the progress bar `(positionMs / durationMs)`
     * as an offline/no-reception safety helper when timestamps are missing or unsynced.
     */
    fun resolveLyricIndexForProgress(
        lines: List<LyricLine>,
        positionMs: Long,
        durationMs: Long
    ): Int {
        if (lines.isEmpty()) return 0
        if (hasRealTimestamps(lines) && (durationMs <= 0L || lines.last().timeMs <= durationMs + 5_000L)) {
            return lines.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
        }
        if (durationMs <= 0L) return 0
        val aligned = alignLyricsToProgressBar(lines, durationMs, forceProgressBarMapping = true)
        return aligned.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0)
    }

    fun cleanTitle(title: String): String {
        return title
            .replace(Regex("\\([^)]*(official|video|audio|lyric|prod|remaster|feat|ft\\.|קליפ|מילים|רשמי|from the series|visualizer)[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[[^]]*]"), "")
            .replace(Regex("\\s*-\\s*(official|audio|video|קליפ).*", RegexOption.IGNORE_CASE), "")
            .replace("Official Music Video", "", true)
            .replace("Official Video", "", true)
            .replace("Official Audio", "", true)
            .replace("קליפ רשמי", "")
            .replace("|", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun cleanArtist(artist: String): String {
        var cleaned = artist
            .replace("- Topic", "", true)
            .replace("VEVO", "", true)
            .replace("Official", "", true)
            .replace(Regex("\\s*(?:feat\\.|ft\\.).*", RegexOption.IGNORE_CASE), "")
            .substringBefore(",")
            .substringBefore("&")
            .trim()
        // Split CamelCase YouTube fan/channel handles (e.g. "ImagineDragonsSongs" -> "Imagine Dragons")
        if (!cleaned.contains(" ") && cleaned.length >= 6 && cleaned.any { it in 'a'..'z' } && cleaned.any { it in 'A'..'Z' }) {
            cleaned = cleaned.replace(Regex("([a-z])([A-Z])"), "$1 $2")
        }
        cleaned = cleaned
            .replace(Regex("\\s+(songs|lyrics|music|audio|videos|video|channel|tv|hd|records|entertainment|vevo|official)$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return cleaned
    }

    private fun containsHebrew(text: String): Boolean = text.any { it in '\u0590'..'\u05FF' }

    private fun normalizeTokens(text: String): List<String> {
        val stopWords = setOf("the", "a", "an", "of", "official", "video", "audio", "music", "lyrics", "feat", "ft", "topic")
        return text.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.length >= 2 && it !in stopWords }
            .distinct()
    }

    /**
     * Strict song identity verification so lyrics from a DIFFERENT song by the same artist
     * or a different-length version (e.g. extended intro / live) are NEVER accepted.
     */
    private fun effectiveDurationDeltaMs(
        expectedDurationMs: Long,
        candDurationMs: Long,
        musicOnlyDurationMs: Long = 0L
    ): Long {
        if (candDurationMs <= 20_000L) return 9_999_999L
        val rawDelta = if (expectedDurationMs > 20_000L) abs(expectedDurationMs - candDurationMs) else 9_999_999L
        val musicDelta = if (musicOnlyDurationMs > 20_000L) abs(musicOnlyDurationMs - candDurationMs) else 9_999_999L
        return minOf(rawDelta, musicDelta)
    }

    private fun isLyricsCandidateMatch(
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationMs: Long,
        candTitle: String,
        candArtist: String,
        candDurationMs: Long = 0L,
        musicOnlyDurationMs: Long = 0L
    ): Boolean {
        val expTitleClean = cleanTitle(expectedTitle)
        val candTitleClean = cleanTitle(candTitle)
        val expTokens = normalizeTokens(expTitleClean)
        val candTokens = normalizeTokens(candTitleClean)
        if (expTokens.isEmpty() || candTokens.isEmpty()) return false

        // Reject different-length versions when both durations are known (>8s diff causes drift!)
        if (expectedDurationMs > 30_000L && candDurationMs > 30_000L) {
            val bestDiffSec = effectiveDurationDeltaMs(expectedDurationMs, candDurationMs, musicOnlyDurationMs) / 1000L
            if (bestDiffSec > 8L) return false
        }

        val expJoined = expTokens.joinToString(" ")
        val candJoined = candTokens.joinToString(" ")
        val titleMatches = if (expJoined == candJoined) {
            true
        } else {
            val forwardMatches = expTokens.count { t -> candTokens.any { c -> c == t || (t.length >= 4 && c.contains(t)) } }
            val reverseMatches = candTokens.count { c -> expTokens.any { t -> t == c || (c.length >= 4 && t.contains(c)) } }
            val forwardRatio = forwardMatches.toFloat() / expTokens.size.toFloat()
            val reverseRatio = reverseMatches.toFloat() / candTokens.size.toFloat()

            when (expTokens.size) {
                1 -> forwardMatches == 1 && reverseRatio >= 0.50f
                2 -> forwardMatches == 2 && reverseRatio >= 0.55f
                else -> forwardRatio >= 0.72f && reverseRatio >= 0.50f
            }
        }
        if (!titleMatches) return false

        val expArtistTokens = normalizeTokens(cleanArtist(expectedArtist))
        val candArtistTokens = normalizeTokens(cleanArtist(candArtist))
        if (expArtistTokens.isNotEmpty() && candArtistTokens.isNotEmpty()) {
            val artistOverlap = expArtistTokens.any { ea ->
                candArtistTokens.any { ca -> ca == ea || (ea.length >= 3 && (ca.contains(ea) || ea.contains(ca))) }
            }
            if (!artistOverlap) {
                val expNonLatin = expectedArtist.any { it.code > 0x024F }
                val candNonLatin = candArtist.any { it.code > 0x024F }
                val crossScriptArtist = expNonLatin != candNonLatin
                val tightDurMatch = expectedDurationMs > 30_000L && candDurationMs > 30_000L &&
                    effectiveDurationDeltaMs(expectedDurationMs, candDurationMs, musicOnlyDurationMs) <= 3_500L
                val exactTitleAcceptable = expJoined == candJoined && (
                    expTokens.size >= 3 ||
                        (crossScriptArtist && (tightDurMatch || expTokens.size >= 2))
                    )
                if (!exactTitleAcceptable) return false
            }
        }
        return true
    }

    private fun detectSongLanguageCode(title: String, artist: String): String {
        val sample = "$title $artist"
        return when {
            sample.any { it in '\u0590'..'\u05FF' } -> "he"
            sample.any { it in '\u0600'..'\u06FF' } -> "ar"
            sample.any { it in '\u0400'..'\u04FF' } -> "ru"
            sample.any { it in '\u3040'..'\u30FF' } -> "ja"
            sample.any { it in '\uAC00'..'\uD7AF' } -> "ko"
            sample.any { it in '\u4E00'..'\u9FFF' } -> "zh"
            Regex("[áéíóúñ¿¡]", RegexOption.IGNORE_CASE).containsMatchIn(sample) -> "es"
            Regex("[àâçèêëîïôùûüÿœ]", RegexOption.IGNORE_CASE).containsMatchIn(sample) -> "fr"
            else -> "en"
        }
    }

    suspend fun fetchPodcastTranscript(track: Track, offlineOnly: Boolean = false): List<LyricLine> = withContext(Dispatchers.IO) {
        val preferHebrew = containsHebrew(track.title) || containsHebrew(track.artist)
        val cacheSuffix = "_pod_v2"
        val cached = getCached(track.id, cacheSuffix)
        if (cached.isNotEmpty()) return@withContext cached
        if (offlineOnly || track.source != StreamSource.YOUTUBE) return@withContext emptyList()

        val captions = runCatching {
            fetchYouTubeCaptionsMultiClient(
                videoId = track.id,
                allowAutoGenerated = true,
                preferHebrew = preferHebrew,
                mergeShortCues = true,
                targetLangCode = if (preferHebrew) "he" else "en",
                allowServerTranslation = true
            )
        }.getOrDefault(emptyList())

        if (captions.isNotEmpty()) {
            saveCache(track.id, captions, cacheSuffix)
            return@withContext captions
        }
        emptyList()
    }

    /**
     * 8-Source Duration-Matched Synced Lyrics Engine + Wave 3 YouTube Music Original-Language Fallback.
     */
    suspend fun fetchSongLyrics(
        track: Track,
        manualOverrideQuery: String? = null,
        offlineOnly: Boolean = false,
        forceRefresh: Boolean = false,
        excludedProviders: Set<LyricsSourceProvider> = emptySet()
    ): List<LyricLine> = withContext(Dispatchers.IO) {
        val isManual = !manualOverrideQuery.isNullOrBlank()
        val hasReception = !offlineOnly && isNetworkAvailable()
        val legacyNet = NetworkUsageModeStore.isLegacyEnabled(context)
        if (!isManual && !forceRefresh && excludedProviders.isEmpty()) {
            val cachedPayload = getCachedPayload(track.id, songCacheSuffix)
            val nowMs = System.currentTimeMillis()
            if (cachedPayload != null) {
                if (cachedPayload.isNegativeMiss) {
                    // In Smart Data-Saving mode, don't re-blast lyrics APIs for instrumentals (re-check after 3 days or manual Retry!)
                    if (!legacyNet && (nowMs - cachedPayload.savedAtMs) < 3L * 24L * 3_600_000L) {
                        return@withContext emptyList()
                    }
                } else if (cachedPayload.lines.isNotEmpty()) {
                    val durMismatch = hasReception &&
                        track.durationMs > 15_000L &&
                        cachedPayload.savedDurationMs > 15_000L &&
                        abs(track.durationMs - cachedPayload.savedDurationMs) >= 2_500L
                    val unsyncedExpired = hasReception && !cachedPayload.isRealSynced &&
                        (legacyNet || (nowMs - cachedPayload.savedAtMs) >= 7L * 24L * 3_600_000L)
                    if (!durMismatch && !unsyncedExpired) {
                        ActiveLyricsSourceStore.record(track.id, cachedPayload.provider)
                        return@withContext alignLyricsToProgressBar(
                            cachedPayload.lines,
                            track.durationMs,
                            forceProgressBarMapping = !cachedPayload.isRealSynced
                        )
                    }
                }
            }
        }
        if (!hasReception) {
            val offlineCached = getCachedOfflineFallback(track)
            if (offlineCached != null && offlineCached.lines.isNotEmpty()) {
                ActiveLyricsSourceStore.record(track.id, offlineCached.provider)
                return@withContext alignLyricsToProgressBar(
                    offlineCached.lines,
                    track.durationMs,
                    forceProgressBarMapping = !offlineCached.isRealSynced
                )
            }
            return@withContext emptyList()
        }

        if (track.isPodcastOrAudiobook && !isManual) {
            return@withContext fetchPodcastTranscript(track, offlineOnly = false)
        }

        val rawCleanArtist = if (isManual) "" else cleanArtist(track.artist)
        val manualClean = manualOverrideQuery?.trim().orEmpty()
        val baseCleanTitle = if (isManual) manualClean else cleanTitle(track.title)
        val rawCleanTitle = if (!isManual && rawCleanArtist.length >= 2 && baseCleanTitle.contains(" - ")) {
            val leftPart = baseCleanTitle.substringBefore(" - ").trim()
            val rightPart = baseCleanTitle.substringAfter(" - ").trim()
            if (rightPart.length >= 2 && (leftPart.equals(rawCleanArtist, ignoreCase = true) ||
                    leftPart.contains(rawCleanArtist, ignoreCase = true) ||
                    rawCleanArtist.contains(leftPart, ignoreCase = true))
            ) rightPart else baseCleanTitle
        } else baseCleanTitle
        val titleNoParens = rawCleanTitle.replace(Regex("\\([^)]*\\)"), "").replace(Regex("\\s+"), " ").trim()
        val expectedDurMs = if (isManual) 0L else track.durationMs
        val originalLang = detectSongLanguageCode(rawCleanTitle, rawCleanArtist)
        val preferHebrew = originalLang == "he"

        val encArtist = URLEncoder.encode(rawCleanArtist, "UTF-8")
        val encTitle = URLEncoder.encode(rawCleanTitle, "UTF-8")
        val encTitleNoP = URLEncoder.encode(titleNoParens, "UTF-8")
        val cleanAlbum = if (isManual) "" else track.album.trim().takeIf { it.length in 2..60 && !it.equals("unknown", true) }.orEmpty()
        val encAlbum = if (cleanAlbum.isNotBlank()) URLEncoder.encode(cleanAlbum, "UTF-8") else ""

        val searchQueries = listOfNotNull(
            "$rawCleanArtist $rawCleanTitle".trim().takeIf { it.isNotBlank() },
            "$rawCleanArtist $titleNoParens".trim().takeIf { it.isNotBlank() },
            titleNoParens.takeIf { it.length >= 2 },
            rawCleanTitle.takeIf { it.length >= 2 }
        ).distinct()

        // SponsorBlock off-topic intro check: cached in memory & skipped on cellular unless Legacy Network mode is ON
        val offTopicTiming = if (track.source == StreamSource.YOUTUBE && track.id.length == 11 && !isManual) {
            sponsorBlockCache[track.id] ?: if (legacyNet || isOnWifi()) {
                runCatching { fetchSponsorBlockOffTopicTiming(track.id) }.getOrDefault(OffTopicTiming())
                    .also { sponsorBlockCache[track.id] = it }
            } else OffTopicTiming()
        } else OffTopicTiming()
        val musicOnlyDurMs = if (expectedDurMs > 30_000L && offTopicTiming.totalOffTopicMs in 1_200L..(expectedDurMs - 30_000L)) {
            expectedDurMs - offTopicTiming.totalOffTopicMs
        } else 0L

        // Load user's custom Lyrics Provider Priority & Enable toggles (Better Lyrics, LrcLib, KuGou, Paxsenix, LyricsPlus, SimpMusic, NetEase, YouTube Music)
        val providerCfg = LyricsProviderPrefsStore.ensureLoaded(context)
        fun isAllowed(p: LyricsSourceProvider): Boolean = providerCfg.isEnabled(p) && p !in excludedProviders
        val primaryTitle = titleNoParens.ifBlank { rawCleanTitle }

        // WAVE 1 (DATA-SAVING TIERED WATERFALL): Query enabled providers in user's priority order in small pairs
        // and SHORT-CIRCUIT immediately once a clean duration-matched synced LRC is found (saves ~80% of lyrics HTTP traffic!)
        var simpCandRef: LyricsCandidate? = null
        val collectedWave1 = mutableListOf<LyricsCandidate>()

        suspend fun fetchSingleProvider(p: LyricsSourceProvider): List<LyricsCandidate> = when (p) {
            LyricsSourceProvider.BETTER_LYRICS -> listOfNotNull(
                runCatching {
                    LyricsProviderApiFetcher.fetchBetterLyrics(
                        videoId = if (track.source == StreamSource.YOUTUBE && !isManual) track.id else "",
                        title = primaryTitle,
                        artist = rawCleanArtist,
                        album = cleanAlbum,
                        expectedDurMs = expectedDurMs
                    )
                }.getOrNull()?.let { res ->
                    LyricsCandidate(
                        lines = res.lines,
                        candidateDurationMs = res.durationMs,
                        isVideoIdExact = res.isVideoIdExact,
                        isSynced = res.isSynced,
                        sourcePriority = providerCfg.priorityScoreFor(LyricsSourceProvider.BETTER_LYRICS),
                        provider = LyricsSourceProvider.BETTER_LYRICS
                    )
                }
            )
            LyricsSourceProvider.KUGOU -> listOfNotNull(
                runCatching {
                    LyricsProviderApiFetcher.fetchKuGouLyrics(
                        title = primaryTitle,
                        artist = rawCleanArtist,
                        expectedDurMs = expectedDurMs
                    )
                }.getOrNull()?.let { res ->
                    LyricsCandidate(
                        lines = res.lines,
                        candidateDurationMs = res.durationMs,
                        isSynced = res.isSynced,
                        sourcePriority = providerCfg.priorityScoreFor(LyricsSourceProvider.KUGOU),
                        provider = LyricsSourceProvider.KUGOU
                    )
                }
            )
            LyricsSourceProvider.PAXSENIX -> listOfNotNull(
                runCatching {
                    LyricsProviderApiFetcher.fetchPaxsenixLyrics(
                        title = primaryTitle,
                        artist = rawCleanArtist,
                        expectedDurMs = expectedDurMs
                    )
                }.getOrNull()?.let { res ->
                    LyricsCandidate(
                        lines = res.lines,
                        candidateDurationMs = res.durationMs,
                        isSynced = res.isSynced,
                        sourcePriority = providerCfg.priorityScoreFor(LyricsSourceProvider.PAXSENIX),
                        provider = LyricsSourceProvider.PAXSENIX
                    )
                }
            )
            LyricsSourceProvider.LYRICS_PLUS -> listOfNotNull(
                runCatching {
                    LyricsProviderApiFetcher.fetchLyricsPlus(
                        title = primaryTitle,
                        artist = rawCleanArtist,
                        album = cleanAlbum,
                        expectedDurMs = expectedDurMs
                    )
                }.getOrNull()?.let { res ->
                    LyricsCandidate(
                        lines = res.lines,
                        candidateDurationMs = res.durationMs,
                        isSynced = res.isSynced,
                        sourcePriority = providerCfg.priorityScoreFor(LyricsSourceProvider.LYRICS_PLUS),
                        provider = LyricsSourceProvider.LYRICS_PLUS
                    )
                }
            )
            LyricsSourceProvider.SIMP_MUSIC -> listOfNotNull(
                if (track.source == StreamSource.YOUTUBE && !isManual) {
                    runCatching { fetchSimpMusicCandidate(track.id, expectedDurMs) }.getOrNull()?.copy(
                        sourcePriority = providerCfg.priorityScoreFor(LyricsSourceProvider.SIMP_MUSIC),
                        provider = LyricsSourceProvider.SIMP_MUSIC
                    )?.also { simpCandRef = it }
                } else null
            )
            LyricsSourceProvider.LRCLIB -> {
                val exact = if (rawCleanArtist.isNotBlank()) {
                    fetchLrclibExactCandidate(encArtist, listOf(encTitle, encTitleNoP).distinct(), encAlbum, expectedDurMs, musicOnlyDurMs, legacyNet)?.copy(
                        sourcePriority = providerCfg.priorityScoreFor(LyricsSourceProvider.LRCLIB) + 12,
                        provider = LyricsSourceProvider.LRCLIB
                    )
                } else null
                if (!legacyNet && exact != null && exact.isSynced && exact.lines.size >= 4) {
                    listOf(exact)
                } else {
                    val searched = fetchLrclibSearchCandidates(
                        artist = rawCleanArtist,
                        title = rawCleanTitle,
                        titleNoP = titleNoParens,
                        expectedDurationMs = expectedDurMs,
                        musicOnlyDurationMs = musicOnlyDurMs,
                        queries = searchQueries,
                        strictVerify = !isManual,
                        legacyNet = legacyNet
                    ).map {
                        it.copy(
                            sourcePriority = providerCfg.priorityScoreFor(LyricsSourceProvider.LRCLIB),
                            provider = LyricsSourceProvider.LRCLIB
                        )
                    }
                    listOfNotNull(exact) + searched
                }
            }
            LyricsSourceProvider.NETEASE -> listOfNotNull(
                searchQueries.firstOrNull()?.takeIf { it.isNotBlank() }?.let { q ->
                    runCatching {
                        fetchNetEaseCandidate(
                            query = q,
                            expectedTitle = primaryTitle,
                            expectedArtist = rawCleanArtist,
                            expectedDurationMs = expectedDurMs,
                            musicOnlyDurationMs = musicOnlyDurMs,
                            strictVerify = !isManual
                        )
                    }.getOrNull()?.copy(
                        sourcePriority = providerCfg.priorityScoreFor(LyricsSourceProvider.NETEASE),
                        provider = LyricsSourceProvider.NETEASE
                    )
                }
            )
            LyricsSourceProvider.YOUTUBE_MUSIC -> emptyList()
        }

        val orderedWave1Providers = providerCfg.orderedEnabled()
            .filter { it != LyricsSourceProvider.YOUTUBE_MUSIC && isAllowed(it) }

        fun hasStrongSyncedHit(list: List<LyricsCandidate>): Boolean = list.any { c ->
            if (!c.isSynced || c.lines.size < 4 || !hasRealTimestamps(c.lines)) return@any false
            val delta = effectiveDurationDeltaMs(expectedDurMs, c.candidateDurationMs, musicOnlyDurMs)
            c.isVideoIdExact || expectedDurMs <= 30_000L || delta <= 3_000L
        }

        if (legacyNet) {
            // Legacy Network Mode: race ALL enabled providers in parallel at once!
            val legacyResults = coroutineScope {
                orderedWave1Providers.map { p -> async { fetchSingleProvider(p) } }.flatMap { it.await() }
            }.filter { it.lines.isNotEmpty() }
            collectedWave1.addAll(legacyResults)
        } else {
            val batchSize = if (isOnWifi()) 2 else 1
            for (tier in orderedWave1Providers.chunked(batchSize)) {
                val tierResults = coroutineScope {
                    tier.map { p -> async { fetchSingleProvider(p) } }.flatMap { it.await() }
                }.filter { it.lines.isNotEmpty() }
                collectedWave1.addAll(tierResults)
                if (hasStrongSyncedHit(collectedWave1)) break
            }
        }
        val allWave1: List<LyricsCandidate> = collectedWave1
        val simpCand = simpCandRef

        val syncedPool = allWave1.filter { it.isSynced && it.lines.size >= 3 && hasRealTimestamps(it.lines) }

        fun firstVerseAnchorMs(lines: List<LyricLine>): Long =
            lines.firstOrNull { it.text.trim().length >= 5 }?.timeMs ?: lines.first().timeMs

        fun midSongAnchorMs(lines: List<LyricLine>): Long =
            lines[lines.size / 2].timeMs

        // Pre-compute majority consensus cluster across synced providers so shifted outliers are penalized automatically!
        val consensusCluster: List<LyricsCandidate> = if (syncedPool.size >= 2) {
            syncedPool.map { anchor ->
                val aFirst = firstVerseAnchorMs(anchor.lines)
                val aMid = midSongAnchorMs(anchor.lines)
                syncedPool.filter { other ->
                    abs(firstVerseAnchorMs(other.lines) - aFirst) <= 1_300L &&
                        abs(midSongAnchorMs(other.lines) - aMid) <= 2_000L
                }
            }.maxByOrNull { it.size }.orEmpty()
        } else emptyList()
        val hasStrongConsensus = consensusCluster.size >= 2
        val consensusFirstMs = if (hasStrongConsensus) consensusCluster.map { firstVerseAnchorMs(it.lines) }.sorted()[consensusCluster.size / 2] else 0L
        val consensusMidMs = if (hasStrongConsensus) consensusCluster.map { midSongAnchorMs(it.lines) }.sorted()[consensusCluster.size / 2] else 0L

        fun scoreSyncedCandidate(c: LyricsCandidate): Int {
            var score = c.sourcePriority
            val delta = effectiveDurationDeltaMs(expectedDurMs, c.candidateDurationMs, musicOnlyDurMs)
            // Exact YouTube videoId match (SimpMusic / Unison) is synced directly to THIS exact audio upload!
            if (c.isVideoIdExact) {
                score += if (delta <= 2_500L || delta >= 9_000_000L) 115 else 45
            }
            score += when {
                delta <= 600L -> 120
                delta <= 1_200L -> 94
                delta <= 2_200L -> 62
                delta <= 3_500L -> 26
                delta <= 5_000L -> -18
                delta < 9_000_000L -> -60
                // Unknown duration on non-videoId source gets a small penalty so duration-verified sources win!
                !c.isVideoIdExact && expectedDurMs > 30_000L -> -22
                else -> 0
            }
            // Cross-source timestamp consensus + shifted-outlier rejection
            if (syncedPool.size >= 2) {
                val myFirst = firstVerseAnchorMs(c.lines)
                val myMid = midSongAnchorMs(c.lines)
                val agreeingPeers = syncedPool.count { other ->
                    other !== c &&
                        abs(firstVerseAnchorMs(other.lines) - myFirst) <= 1_300L &&
                        abs(midSongAnchorMs(other.lines) - myMid) <= 2_000L
                }
                if (agreeingPeers >= 1) {
                    score += (agreeingPeers * 35).coerceAtMost(70)
                } else if (hasStrongConsensus && !c.isVideoIdExact) {
                    val driftFromConsensus = maxOf(abs(myFirst - consensusFirstMs), abs(myMid - consensusMidMs))
                    if (driftFromConsensus > 2_500L) score -= 55
                }
            }
            // Sub-second centisecond precision bonus (studio LRCs have real ms decimals, rough uploads round to .00)
            val preciseLines = c.lines.count { (it.timeMs % 1000L) != 0L }
            if (preciseLines * 2 >= c.lines.size) score += 18

            // Prefer clean native script over bilingual "translit / translation" lines
            val slashRatio = c.lines.count { it.text.contains(" / ") || it.text.contains(" | ") }.toFloat() / c.lines.size.toFloat()
            if (slashRatio < 0.25f) score += 20 else score -= 14
            // Reward full-song lyric timeline coverage
            if (c.lines.size >= 12) score += 8
            if (expectedDurMs > 45_000L) {
                val lastMs = c.lines.last().timeMs
                if (lastMs in (expectedDurMs / 3L)..(expectedDurMs + 4_000L)) score += 10
                else if (lastMs < expectedDurMs / 4L) score -= 28
            }
            return score
        }

        val bestSyncedCand = syncedPool.maxByOrNull { scoreSyncedCandidate(it) }

        if (bestSyncedCand != null) {
            val offsetCalibrated = calibrateSyncOffset(
                chosen = bestSyncedCand,
                videoIdExactAnchor = simpCand?.takeIf { it.isSynced && it.lines.size >= 5 && hasRealTimestamps(it.lines) },
                expectedDurMs = expectedDurMs,
                offTopic = offTopicTiming
            )
            val calibrated = alignLyricsToProgressBar(offsetCalibrated, expectedDurMs)
            saveCache(track.id, calibrated, songCacheSuffix, trackForMetaKey = track, savedDurationMs = expectedDurMs, isRealSynced = true, provider = bestSyncedCand.provider)
            return@withContext calibrated
        }

        // WAVE 2: Non-YouTube plain lyrics ordered by user's provider priority — aligned to progress bar!
        val wave1PlainCand = allWave1
            .sortedByDescending { it.sourcePriority }
            .firstOrNull { it.lines.isNotEmpty() }
        if (wave1PlainCand != null) {
            val alignedPlain = alignLyricsToProgressBar(wave1PlainCand.lines, expectedDurMs)
            saveCache(track.id, alignedPlain, songCacheSuffix, trackForMetaKey = track, savedDurationMs = expectedDurMs, isRealSynced = false, provider = wave1PlainCand.provider)
            return@withContext alignedPlain
        }

        val (lyristRes, ovhRes) = coroutineScope {
            val j1 = async {
                if (rawCleanArtist.isNotBlank() && titleNoParens.isNotBlank()) {
                    runCatching { fetchLyristLyrics(encTitleNoP, encArtist) }.getOrDefault(emptyList())
                } else emptyList()
            }
            val j2 = async {
                if (rawCleanArtist.isNotBlank() && titleNoParens.isNotBlank()) {
                    runCatching { fetchLyricsOvh(encArtist, encTitleNoP) }.getOrDefault(emptyList())
                } else emptyList()
            }
            j1.await() to j2.await()
        }
        val wave2Plain = listOf(lyristRes, ovhRes).firstOrNull { it.isNotEmpty() }
        if (wave2Plain != null) {
            val alignedPlain = alignLyricsToProgressBar(wave2Plain, expectedDurMs)
            saveCache(track.id, alignedPlain, songCacheSuffix, trackForMetaKey = track, savedDurationMs = expectedDurMs, isRealSynced = false)
            return@withContext alignedPlain
        }

        // WAVE 3 (LAST RESORT ONLY): YouTube Music Native -> YouTube Manual Captions -> YouTube Music Android/Counterpart
        val allowYouTubeMusicProvider = isAllowed(LyricsSourceProvider.YOUTUBE_MUSIC)
        if (allowYouTubeMusicProvider && track.source == StreamSource.YOUTUBE && !isManual) {
            val (ytmNative, ytCapRes) = coroutineScope {
                val j1 = async {
                    runCatching { fetchYouTubeMusicNativeLyrics(track.id, originalLang, expectedDurMs) }.getOrDefault(emptyList())
                }
                val j2 = async {
                    runCatching {
                        fetchYouTubeCaptionsMultiClient(
                            videoId = track.id,
                            allowAutoGenerated = false,
                            preferHebrew = preferHebrew,
                            mergeShortCues = false,
                            targetLangCode = originalLang,
                            allowServerTranslation = false
                        )
                    }.getOrDefault(emptyList())
                }
                j1.await() to j2.await()
            }
            val ytSynced = listOf(ytmNative, ytCapRes).firstOrNull { it.size >= 3 && hasRealTimestamps(it) }
            if (ytSynced != null) {
                val alignedYt = alignLyricsToProgressBar(ytSynced, expectedDurMs)
                saveCache(track.id, alignedYt, songCacheSuffix, trackForMetaKey = track, savedDurationMs = expectedDurMs, isRealSynced = true, provider = LyricsSourceProvider.YOUTUBE_MUSIC)
                return@withContext alignedYt
            }
            if (ytmNative.isNotEmpty()) {
                val alignedYtPlain = alignLyricsToProgressBar(ytmNative, expectedDurMs)
                saveCache(track.id, alignedYtPlain, songCacheSuffix, trackForMetaKey = track, savedDurationMs = expectedDurMs, isRealSynced = false, provider = LyricsSourceProvider.YOUTUBE_MUSIC)
                return@withContext alignedYtPlain
            }
        }

        val wave3Ytm = if (!allowYouTubeMusicProvider) emptyList() else runCatching {
            fetchYouTubeMusicOriginalLanguageFallback(
                track = track,
                cleanTitle = titleNoParens.ifBlank { rawCleanTitle },
                cleanArtist = rawCleanArtist,
                originalLang = originalLang
            )
        }.getOrDefault(emptyList())

        if (wave3Ytm.isNotEmpty()) {
            val alignedW3 = alignLyricsToProgressBar(wave3Ytm, expectedDurMs)
            saveCache(track.id, alignedW3, songCacheSuffix, trackForMetaKey = track, savedDurationMs = expectedDurMs, isRealSynced = hasRealTimestamps(wave3Ytm), provider = LyricsSourceProvider.YOUTUBE_MUSIC)
            return@withContext alignedW3
        }

        // Final safety net if reception dropped mid-request: use any locally cached version aligned to progress bar!
        val fallbackOffline = getCachedOfflineFallback(track)
        if (fallbackOffline != null && fallbackOffline.lines.isNotEmpty()) {
            return@withContext alignLyricsToProgressBar(
                fallbackOffline.lines,
                expectedDurMs,
                forceProgressBarMapping = !fallbackOffline.isRealSynced
            )
        }

        // Save lightweight 3-day negative miss marker in Smart Data-Saving mode so instrumentals don't re-query every play!
        if (!legacyNet && !isManual && excludedProviders.isEmpty() && isNetworkAvailable()) {
            saveNegativeMissCache(track.id, expectedDurMs)
        }
        emptyList()
    }

    private fun fetchYouTubeMusicOriginalLanguageFallback(
        track: Track,
        cleanTitle: String,
        cleanArtist: String,
        originalLang: String
    ): List<LyricLine> {
        val hlCode = if (originalLang == "he") "iw" else originalLang

        if (track.source == StreamSource.YOUTUBE && track.id.length == 11) {
            val fromAndroidMusic = runCatching { fetchYouTubeMusicAndroidClientLyrics(track.id, hlCode, track.durationMs) }.getOrDefault(emptyList())
            if (fromAndroidMusic.isNotEmpty()) return fromAndroidMusic
        }

        val searchQuery = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (searchQuery.length < 2) return emptyList()

        val verifiedSongIds = findVerifiedYouTubeMusicSongIds(
            query = searchQuery,
            expectedTitle = cleanTitle,
            expectedArtist = cleanArtist,
            expectedDurationMs = track.durationMs,
            hlCode = hlCode
        ).filter { it != track.id }.take(2)

        for (candId in verifiedSongIds) {
            val fromWebRemix = runCatching { fetchYouTubeMusicNativeLyrics(candId, originalLang, track.durationMs) }.getOrDefault(emptyList())
            if (fromWebRemix.isNotEmpty()) return fromWebRemix

            val fromAndroid = runCatching { fetchYouTubeMusicAndroidClientLyrics(candId, hlCode, track.durationMs) }.getOrDefault(emptyList())
            if (fromAndroid.isNotEmpty()) return fromAndroid
        }

        val captionIds = (listOf(track.id).filter { it.length == 11 } + verifiedSongIds).distinct()
        for (cid in captionIds.take(2)) {
            val cap = runCatching {
                fetchYouTubeCaptionsMultiClient(
                    videoId = cid,
                    allowAutoGenerated = false,
                    preferHebrew = originalLang == "he",
                    mergeShortCues = false,
                    targetLangCode = originalLang,
                    allowServerTranslation = false
                )
            }.getOrDefault(emptyList())
            if (cap.isNotEmpty()) return cap
        }

        return emptyList()
    }

    private data class YtmSongCandidate(val videoId: String, val title: String, val artist: String)

    private fun findVerifiedYouTubeMusicSongIds(
        query: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationMs: Long,
        hlCode: String
    ): List<String> {
        val bodyJson = JSONObject().apply {
            put("query", query)
            put("params", "EgWKAQIIAWoKEAkQBRAKEAMQBA==")
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB_REMIX")
                    put("clientVersion", "1.20260401.01.00")
                    put("hl", hlCode)
                    put("gl", if (hlCode == "iw" || hlCode == "he") "IL" else "US")
                })
            })
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", browserUa)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()

        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = JSONObject(resp.body?.string() ?: return@use emptyList())
                val parsed = mutableListOf<YtmSongCandidate>()
                extractYtmSongCandidates(root, parsed)
                parsed
                    .filter { cand ->
                        isLyricsCandidateMatch(
                            expectedTitle = expectedTitle,
                            expectedArtist = expectedArtist,
                            expectedDurationMs = expectedDurationMs,
                            candTitle = cand.title,
                            candArtist = cand.artist
                        )
                    }
                    .map { it.videoId }
                    .distinct()
                    .take(3)
            }
        }.getOrDefault(emptyList())
    }

    private fun extractYtmSongCandidates(node: Any?, out: MutableList<YtmSongCandidate>) {
        if (out.size >= 12 || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("musicResponsiveListItemRenderer")) {
                    val item = node.optJSONObject("musicResponsiveListItemRenderer") ?: return
                    val vid = item.optJSONObject("playlistItemData")?.optString("videoId").orEmpty()
                        .ifBlank {
                            item.optJSONObject("overlay")
                                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                                ?.optJSONObject("content")
                                ?.optJSONObject("musicPlayButtonRenderer")
                                ?.optJSONObject("playNavigationEndpoint")
                                ?.optJSONObject("watchEndpoint")
                                ?.optString("videoId").orEmpty()
                        }
                    if (vid.length == 11) {
                        val cols = item.optJSONArray("flexColumns")
                        val title = extractRuns(cols?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text"))
                        val metaRuns = cols?.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")?.optJSONArray("runs")
                        val artist = buildString {
                            if (metaRuns != null) {
                                for (i in 0 until metaRuns.length()) {
                                    val t = metaRuns.optJSONObject(i)?.optString("text")?.trim().orEmpty()
                                    if (t.isNotBlank() && t != "•" && t != "·" && t != "שיר" && !t.equals("Song", true) && !t.equals("Video", true)) {
                                        append(t)
                                        break
                                    }
                                }
                            }
                        }
                        if (title.isNotBlank()) out.add(YtmSongCandidate(vid, title, artist))
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) extractYtmSongCandidates(node.opt(keys.next()), out)
            }
            is JSONArray -> {
                for (i in 0 until node.length()) extractYtmSongCandidates(node.opt(i), out)
            }
        }
    }

    private fun fetchYouTubeMusicAndroidClientLyrics(videoId: String, hlCode: String, expectedDurMs: Long): List<LyricLine> {
        val ytCtx = JSONObject().apply {
            put("client", JSONObject().apply {
                put("clientName", "ANDROID_MUSIC")
                put("clientVersion", "7.29.52")
                put("androidSdkVersion", 34)
                put("osName", "Android")
                put("osVersion", "14")
                put("hl", hlCode)
                put("gl", if (hlCode == "iw" || hlCode == "he") "IL" else "US")
            })
        }
        val nextBody = JSONObject().apply {
            put("videoId", videoId)
            put("isAudioOnly", true)
            put("enablePersistentPlaylistPanel", true)
            put("context", ytCtx)
        }
        val nextReq = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
            .post(nextBody.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", androidMusicUa)
            .header("X-YouTube-Client-Name", "21")
            .header("X-YouTube-Client-Version", "7.29.52")
            .build()

        val lyricsBrowseId = http.newCall(nextReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val text = resp.body?.string().orEmpty()
            Regex("\"(MPLYt[^\"]+)\"").find(text)?.groupValues?.get(1)
        } ?: return emptyList()

        val browseBody = JSONObject().apply {
            put("browseId", lyricsBrowseId)
            put("context", ytCtx)
        }
        val browseReq = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false")
            .post(browseBody.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", androidMusicUa)
            .header("X-YouTube-Client-Name", "21")
            .header("X-YouTube-Client-Version", "7.29.52")
            .build()

        val browseRoot = http.newCall(browseReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            JSONObject(resp.body?.string() ?: return emptyList())
        }

        val timed = mutableListOf<LyricLine>()
        extractTimedLyricsRenderer(browseRoot, timed)
        val cleanedTimed = sanitizeTimedLyrics(timed, expectedDurMs)
        if (cleanedTimed.size >= 3) return cleanedTimed

        val rawLyricsText = findFirstMusicDescriptionText(browseRoot)
        if (rawLyricsText.isBlank()) return emptyList()
        val lines = rawLyricsText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("Source:", true) && !it.startsWith("מקור:") }
        if (lines.size < 3) return emptyList()
        return lines.mapIndexed { idx, line -> LyricLine(idx * 3200L, line) }
    }

    private fun hasRealTimestamps(lines: List<LyricLine>): Boolean {
        if (lines.size < 3) return false
        val d1 = lines[1].timeMs - lines[0].timeMs
        val d2 = lines[2].timeMs - lines[1].timeMs
        val d3 = if (lines.size > 3) lines[3].timeMs - lines[2].timeMs else -1L
        val uniformSynthetic = (d1 == d2 && (d1 == 3200L || d1 == 3400L || d1 == 3500L)) && (d3 < 0L || d3 == d1)
        return !uniformSynthetic
    }

    private fun sanitizeTimedLyrics(raw: List<LyricLine>, expectedDurationMs: Long): List<LyricLine> {
        if (raw.isEmpty()) return emptyList()
        val maxAllowed = if (expectedDurationMs > 30_000L) expectedDurationMs + 15_000L else Long.MAX_VALUE
        return raw
            .filter { it.text.isNotBlank() && it.timeMs in 0L..maxAllowed }
            .sortedBy { it.timeMs }
            .distinctBy { "${it.timeMs / 150L}_${it.text.lowercase()}" }
    }

    private fun fetchSponsorBlockOffTopicTiming(videoId: String): OffTopicTiming {
        // Strictly use ONLY "music_offtopic" (never generic "intro" which users submit for actual song openings!)
        val url = "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&categories=%5B%22music_offtopic%22%5D"
        val req = Request.Builder().url(url).header("User-Agent", browserUa).header("Accept", "application/json").build()
        return fastMetaHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return OffTopicTiming()
            val arr = JSONArray(resp.body?.string() ?: return OffTopicTiming())
            var introEndMs = 0L
            var totalOffMs = 0L
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val seg = o.optJSONArray("segment") ?: continue
                if (seg.length() < 2) continue
                val startSec = seg.optDouble(0, -1.0)
                val endSec = seg.optDouble(1, -1.0)
                if (startSec < 0.0 || endSec <= startSec) continue
                val segLenMs = ((endSec - startSec) * 1000.0).toLong()
                totalOffMs += segLenMs
                // Only treat as a non-music cinematic intro if it starts at the very beginning (<=0.8s) and lasts >=5.5s
                if (startSec <= 0.8 && endSec in 5.5..45.0) {
                    introEndMs = maxOf(introEndMs, (endSec * 1000.0).toLong())
                }
            }
            OffTopicTiming(introOffsetMs = introEndMs, totalOffTopicMs = totalOffMs.coerceAtMost(90_000L))
        }
    }

    /**
     * Automatic millisecond offset calibration for studio LRCs (LRCLIB / NetEase):
     * 1. If SimpMusic has a verified YouTube `videoId`-exact timeline for this exact audio upload
     *    and another source won (e.g. cleaner native Hebrew text from LRCLIB), computes the exact
     *    median line-offset between matching lines and shifts the cleaner LRC onto the exact audio!
     * 2. Else if SponsorBlock detected a verified leading non-music intro (`>= 1.2s`) and YouTube
     *    audio is longer than the studio master, shifts all timestamps by `+introOffsetMs`.
     */
    private fun calibrateSyncOffset(
        chosen: LyricsCandidate,
        videoIdExactAnchor: LyricsCandidate?,
        expectedDurMs: Long,
        offTopic: OffTopicTiming
    ): List<LyricLine> {
        if (chosen.isVideoIdExact) return chosen.lines

        // 1. Cross-source offset calibration against videoId-exact SimpMusic timeline (only when durations closely match!)
        val anchorDurOk = videoIdExactAnchor != null && (
            expectedDurMs <= 30_000L || videoIdExactAnchor.candidateDurationMs <= 30_000L ||
                abs(expectedDurMs - videoIdExactAnchor.candidateDurationMs) <= 3_000L
            )
        if (anchorDurOk && videoIdExactAnchor != null && videoIdExactAnchor !== chosen) {
            val anchorLines = videoIdExactAnchor.lines
            val chosenLines = chosen.lines
            val deltas = mutableListOf<Long>()
            val anchorByNorm = HashMap<String, MutableList<Long>>()
            for (al in anchorLines) {
                val norm = normalizeTokens(al.text).joinToString(" ")
                if (norm.length >= 6) {
                    anchorByNorm.getOrPut(norm) { mutableListOf() }.add(al.timeMs)
                }
            }
            for (cl in chosenLines) {
                val norm = normalizeTokens(cl.text).joinToString(" ")
                val matches = anchorByNorm[norm] ?: continue
                val nearest = matches.minByOrNull { abs(it - cl.timeMs) } ?: continue
                val diff = nearest - cl.timeMs
                if (abs(diff) in 600L..12_000L) {
                    deltas.add(diff)
                }
            }
            if (deltas.size >= 3) {
                deltas.sort()
                val medianDelta = deltas[deltas.size / 2]
                val tightAgreement = deltas.count { abs(it - medianDelta) <= 900L }
                if (tightAgreement * 2 >= deltas.size && abs(medianDelta) in 600L..12_000L) {
                    return chosenLines.map { it.copy(timeMs = (it.timeMs + medianDelta).coerceAtLeast(0L)) }
                }
            }
        }

        // 2. SponsorBlock verified leading non-music cinematic intro calibration (strictly guarded against double-shifting!)
        if (offTopic.introOffsetMs >= 5_500L) {
            val cDur = chosen.candidateDurationMs
            val firstLyricMs = chosen.lines.firstOrNull { it.text.trim().length >= 5 }?.timeMs ?: 0L
            if (expectedDurMs > 30_000L && cDur > 30_000L && firstLyricMs < offTopic.introOffsetMs) {
                val ytLongerBy = expectedDurMs - cDur
                if (ytLongerBy >= 4_500L) {
                    val shiftMs = offTopic.introOffsetMs.coerceAtMost(ytLongerBy.coerceAtMost(45_000L))
                    return chosen.lines.map { it.copy(timeMs = it.timeMs + shiftMs) }
                }
            }
        }

        return chosen.lines
    }

    private fun fetchLrclibExactCandidate(
        encArtist: String,
        encTitles: List<String>,
        encAlbum: String,
        expectedDurationMs: Long,
        musicOnlyDurationMs: Long,
        legacyNet: Boolean = false
    ): LyricsCandidate? {
        val durCandidatesSec = listOfNotNull(
            (expectedDurationMs / 1000L).takeIf { it in 30L..1200L },
            (musicOnlyDurationMs / 1000L).takeIf { it in 30L..1200L }
        ).distinct()

        val urls = buildList {
            for (tEnc in encTitles) {
                for (dSec in durCandidatesSec) {
                    if (encAlbum.isNotBlank()) {
                        add("https://lrclib.net/api/get?artist_name=$encArtist&track_name=$tEnc&album_name=$encAlbum&duration=$dSec")
                    }
                    add("https://lrclib.net/api/get?artist_name=$encArtist&track_name=$tEnc&duration=$dSec")
                }
                if (durCandidatesSec.isEmpty()) {
                    if (encAlbum.isNotBlank()) {
                        add("https://lrclib.net/api/get?artist_name=$encArtist&track_name=$tEnc&album_name=$encAlbum")
                    }
                    add("https://lrclib.net/api/get?artist_name=$encArtist&track_name=$tEnc")
                }
            }
        }.distinct().take(if (legacyNet) 4 else 2)

        var best: LyricsCandidate? = null
        var bestDelta = Long.MAX_VALUE
        for (url in urls) {
            val cand = runCatching {
                val req = Request.Builder().url(url).header("User-Agent", browserUa).header("Accept", "application/json").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val obj = JSONObject(resp.body?.string() ?: return@use null)
                    val cDurMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong()
                    val delta = effectiveDurationDeltaMs(expectedDurationMs, cDurMs, musicOnlyDurationMs)
                    if (expectedDurationMs > 30_000L && cDurMs > 30_000L && delta > 7_000L) {
                        return@use null
                    }
                    val hasSynced = obj.safeStr("syncedLyrics").isNotBlank()
                    val parsed = parseLrclibObject(obj, expectedDurationMs)
                    if (parsed.isEmpty()) null
                    else LyricsCandidate(parsed, cDurMs, isVideoIdExact = false, isSynced = hasSynced && hasRealTimestamps(parsed), sourcePriority = 12)
                }
            }.getOrNull() ?: continue

            val delta = effectiveDurationDeltaMs(expectedDurationMs, cand.candidateDurationMs, musicOnlyDurationMs)
            if (cand.isSynced && (best == null || !best.isSynced || delta < bestDelta)) {
                best = cand
                bestDelta = delta
                if (delta <= 1_200L) return best
            } else if (best == null) {
                best = cand
                bestDelta = delta
            }
        }
        return best
    }

    private fun fetchLrclibSearchCandidates(
        artist: String,
        title: String,
        titleNoP: String,
        expectedDurationMs: Long,
        musicOnlyDurationMs: Long,
        queries: List<String>,
        strictVerify: Boolean,
        legacyNet: Boolean = false
    ): List<LyricsCandidate> {
        val urls = buildList {
            if (artist.isNotBlank() && titleNoP.isNotBlank()) {
                val eA = URLEncoder.encode(artist, "UTF-8")
                val eT = URLEncoder.encode(titleNoP, "UTF-8")
                add("https://lrclib.net/api/search?track_name=$eT&artist_name=$eA")
            }
            queries.take(if (legacyNet) 3 else 2).forEach { sq ->
                add("https://lrclib.net/api/search?q=${URLEncoder.encode(sq, "UTF-8")}")
            }
        }.distinct()

        val expectedTitle = titleNoP.ifBlank { title }
        val seenIds = HashSet<Long>()
        val syncedOut = mutableListOf<LyricsCandidate>()
        var bestPlain: LyricsCandidate? = null

        for (url in urls) {
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", browserUa).header("Accept", "application/json").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val arr = JSONArray(resp.body?.string() ?: return@use)
                    val matchingObjs = buildList {
                        for (i in 0 until arr.length().coerceAtMost(20)) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val recId = obj.optLong("id", -1L)
                            if (recId > 0L && !seenIds.add(recId)) continue
                            val cTitle = obj.safeStr("trackName").ifBlank { obj.safeStr("name") }
                            val cArtist = obj.safeStr("artistName")
                            val cDurMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong()
                            if (strictVerify && !isLyricsCandidateMatch(expectedTitle, artist, expectedDurationMs, cTitle, cArtist, cDurMs, musicOnlyDurationMs)) {
                                continue
                            }
                            val durDelta = effectiveDurationDeltaMs(expectedDurationMs, cDurMs, musicOnlyDurationMs)
                            add(Triple(obj, cDurMs, durDelta))
                        }
                    }.sortedBy { it.third }

                    for ((obj, cDurMs, _) in matchingObjs) {
                        val rawSynced = obj.safeStr("syncedLyrics")
                        if (rawSynced.isNotBlank()) {
                            val parsed = parseLrclibObject(obj, expectedDurationMs)
                            if (parsed.size >= 3 && hasRealTimestamps(parsed)) {
                                syncedOut.add(LyricsCandidate(parsed, cDurMs, isVideoIdExact = false, isSynced = true, sourcePriority = 10))
                                if (syncedOut.size >= (if (legacyNet) 6 else 2)) break
                            }
                        } else if (bestPlain == null) {
                            val parsed = parseLrclibObject(obj, expectedDurationMs)
                            if (parsed.isNotEmpty()) {
                                bestPlain = LyricsCandidate(parsed, cDurMs, isVideoIdExact = false, isSynced = false, sourcePriority = 5)
                            }
                        }
                    }
                }
            }
            if (syncedOut.size >= (if (legacyNet) 4 else 2)) break
        }
        return if (syncedOut.isNotEmpty()) syncedOut else listOfNotNull(bestPlain)
    }

    private fun fetchSimpMusicCandidate(videoId: String, expectedDurationMs: Long): LyricsCandidate? {
        val req = Request.Builder()
            .url("https://api-lyrics.simpmusic.org/v1/$videoId")
            .header("User-Agent", browserUa)
            .header("Accept", "application/json")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = resp.body?.string() ?: return null
            val root = JSONObject(body)
            val dataArr = root.optJSONArray("data") ?: return null

            val items = buildList {
                for (i in 0 until dataArr.length()) {
                    val item = dataArr.optJSONObject(i) ?: continue
                    val durSec = item.optLong("durationSeconds", item.optLong("duration", 0L))
                    val cDurMs = if (durSec > 10_000L) durSec else durSec * 1000L
                    val delta = if (expectedDurationMs > 30_000L && cDurMs > 30_000L) abs(expectedDurationMs - cDurMs) else 9_999_999L
                    if (expectedDurationMs > 30_000L && cDurMs > 30_000L && delta > 10_000L) continue
                    val votes = item.optInt("vote", 0)
                    add(Triple(item, cDurMs, delta to -votes))
                }
            }.sortedWith(compareBy<Triple<JSONObject, Long, Pair<Long, Int>>> { it.third.first }.thenBy { it.third.second })

            for ((item, cDurMs, _) in items) {
                val synced = item.safeStr("syncedLyrics")
                if (synced.isNotBlank()) {
                    val parsed = parseLrc(synced, expectedDurationMs)
                    if (parsed.size >= 3 && hasRealTimestamps(parsed)) {
                        return LyricsCandidate(parsed, cDurMs, isVideoIdExact = true, isSynced = true, sourcePriority = 15)
                    }
                }
            }
            for ((item, cDurMs, _) in items) {
                val plain = item.safeStr("plainLyrics")
                if (plain.isNotBlank()) {
                    val lines = plain.lines().map { it.trim() }.filter { it.isNotBlank() }
                        .mapIndexed { idx, l -> LyricLine(idx * 3400L, l) }
                    if (lines.isNotEmpty()) {
                        return LyricsCandidate(lines, cDurMs, isVideoIdExact = true, isSynced = false, sourcePriority = 4)
                    }
                }
            }
            null
        }
    }

    private fun fetchYouTubeMusicNativeLyrics(videoId: String, originalLang: String = "he", expectedDurMs: Long = 0L): List<LyricLine> {
        val hlCode = if (originalLang == "he") "iw" else originalLang
        val ytCtx = JSONObject().apply {
            put("client", JSONObject().apply {
                put("clientName", "WEB_REMIX")
                put("clientVersion", "1.20260401.01.00")
                put("hl", hlCode)
                put("gl", if (originalLang == "he") "IL" else "US")
            })
        }
        val nextBody = JSONObject().apply {
            put("videoId", videoId)
            put("isAudioOnly", true)
            put("enablePersistentPlaylistPanel", true)
            put("context", ytCtx)
        }
        val nextReq = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
            .post(nextBody.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", browserUa)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()

        val lyricsBrowseId = http.newCall(nextReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val text = resp.body?.string().orEmpty()
            Regex("\"(MPLYt[^\"]+)\"").find(text)?.groupValues?.get(1)
        } ?: return emptyList()

        val browseBody = JSONObject().apply {
            put("browseId", lyricsBrowseId)
            put("context", ytCtx)
        }
        val browseReq = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/browse?prettyPrint=false")
            .post(browseBody.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", browserUa)
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()

        val browseRoot = http.newCall(browseReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            JSONObject(resp.body?.string() ?: return emptyList())
        }

        val timed = mutableListOf<LyricLine>()
        extractTimedLyricsRenderer(browseRoot, timed)
        val cleanedTimed = sanitizeTimedLyrics(timed, expectedDurMs)
        if (cleanedTimed.size >= 3) return cleanedTimed

        val rawLyricsText = findFirstMusicDescriptionText(browseRoot)
        if (rawLyricsText.isBlank()) return emptyList()
        val lines = rawLyricsText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("Source:", true) && !it.startsWith("מקור:") }
        if (lines.size < 3) return emptyList()
        return lines.mapIndexed { idx, line -> LyricLine(idx * 3200L, line) }
    }

    private fun extractTimedLyricsRenderer(node: Any?, out: MutableList<LyricLine>) {
        if (node == null) return
        when (node) {
            is JSONObject -> {
                node.optJSONArray("timedLyricsData")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val txt = o.safeStr("lyricLine")
                        val ms = o.optJSONObject("cueRange")?.optString("startTimeMilliseconds")?.toLongOrNull() ?: continue
                        if (txt.isNotBlank()) out.add(LyricLine(ms, txt))
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext()) extractTimedLyricsRenderer(node.opt(keys.next()), out)
            }
            is JSONArray -> {
                for (i in 0 until node.length()) extractTimedLyricsRenderer(node.opt(i), out)
            }
        }
    }

    private fun findFirstMusicDescriptionText(node: Any?): String {
        if (node == null) return ""
        when (node) {
            is JSONObject -> {
                node.optJSONObject("musicDescriptionShelfRenderer")?.let { shelf ->
                    val descObj = shelf.optJSONObject("description")
                    val txt = extractRuns(descObj)
                    if (txt.length > 25) return txt
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val found = findFirstMusicDescriptionText(node.opt(keys.next()))
                    if (found.isNotBlank()) return found
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = findFirstMusicDescriptionText(node.opt(i))
                    if (found.isNotBlank()) return found
                }
            }
        }
        return ""
    }

    private fun extractRuns(obj: JSONObject?): String {
        if (obj == null) return ""
        val s = obj.safeStr("simpleText")
        if (s.isNotBlank()) return s
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString { for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty()) }
    }

    private fun fetchLyristLyrics(encTitle: String, encArtist: String): List<LyricLine> {
        val req = Request.Builder()
            .url("https://lyrist.vercel.app/api/$encTitle/$encArtist")
            .header("User-Agent", browserUa)
            .header("Accept", "application/json")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val plain = JSONObject(resp.body?.string() ?: return emptyList()).safeStr("lyrics")
            if (plain.length < 30) return emptyList()
            plain.lines().map { it.trim() }.filter { it.isNotBlank() }
                .mapIndexed { idx, l -> LyricLine(idx * 3400L, l) }
        }
    }

    private fun fetchNetEaseCandidate(
        query: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationMs: Long,
        musicOnlyDurationMs: Long,
        strictVerify: Boolean
    ): LyricsCandidate? {
        val encQ = URLEncoder.encode(query, "UTF-8")
        val sReq = Request.Builder()
            .url("https://music.163.com/api/search/get/web?s=$encQ&type=1&limit=8")
            .header("User-Agent", browserUa)
            .header("Referer", "https://music.163.com/")
            .build()
        val matchedItems = http.newCall(sReq).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val songs = JSONObject(resp.body?.string() ?: return null)
                .optJSONObject("result")
                ?.optJSONArray("songs") ?: return null
            buildList {
                for (i in 0 until songs.length()) {
                    val sObj = songs.optJSONObject(i) ?: continue
                    val cTitle = sObj.safeStr("name")
                    val cArtist = sObj.optJSONArray("artists")?.optJSONObject(0)?.safeStr("name").orEmpty()
                    val cDurMs = sObj.optLong("duration", 0L)
                    if (!strictVerify || isLyricsCandidateMatch(expectedTitle, expectedArtist, expectedDurationMs, cTitle, cArtist, cDurMs, musicOnlyDurationMs)) {
                        val id = sObj.optLong("id", 0L)
                        if (id > 0L) {
                            val delta = effectiveDurationDeltaMs(expectedDurationMs, cDurMs, musicOnlyDurationMs)
                            add(Triple(id, cDurMs, delta))
                        }
                    }
                }
            }.sortedBy { it.third }.take(2)
        }
        if (matchedItems.isEmpty()) return null

        val creditMetaRegex = Regex("^(作词|作曲|编曲|制作人|混音|母带|监制|词|曲|by)\\s*[:：]", RegexOption.IGNORE_CASE)
        for ((songId, cDurMs, _) in matchedItems) {
            val lyrReq = Request.Builder()
                .url("https://music.163.com/api/song/lyric?id=$songId&lv=1&kv=1&tv=-1")
                .header("User-Agent", browserUa)
                .header("Referer", "https://music.163.com/")
                .build()
            val found = runCatching {
                http.newCall(lyrReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val lrc = JSONObject(resp.body?.string() ?: return@use null)
                        .optJSONObject("lrc")
                        ?.safeStr("lyric")
                        .orEmpty()
                    if (lrc.isBlank()) return@use null
                    val parsed = parseLrc(lrc, expectedDurationMs)
                        .filterNot { it.timeMs < 6_000L && creditMetaRegex.containsMatchIn(it.text) }
                    if (parsed.size >= 4 && hasRealTimestamps(parsed)) {
                        LyricsCandidate(parsed, cDurMs, isVideoIdExact = false, isSynced = true, sourcePriority = 8)
                    } else null
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun fetchYouTubeCaptionsMultiClient(
        videoId: String,
        allowAutoGenerated: Boolean,
        preferHebrew: Boolean,
        mergeShortCues: Boolean,
        targetLangCode: String = if (preferHebrew) "he" else "en",
        allowServerTranslation: Boolean = true
    ): List<LyricLine> {
        val hlCode = if (targetLangCode == "he") "iw" else targetLangCode
        val clientConfigs = listOf(
            Triple("ANDROID_VR", "1.65.10", "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L) gzip"),
            Triple("IOS", "20.14.2", "com.google.ios.youtube/20.14.2 (iPhone16,2; U; CPU iOS 18_4_0 like Mac OS X)"),
            Triple("WEB", "2.20260401.01.00", browserUa)
        )

        var captionUrl: String? = null
        for ((cName, cVer, ua) in clientConfigs) {
            val body = JSONObject().apply {
                put("videoId", videoId)
                put("context", JSONObject().apply {
                    put("client", JSONObject().apply {
                        put("clientName", cName)
                        put("clientVersion", cVer)
                        put("hl", hlCode)
                        put("gl", if (preferHebrew) "IL" else "US")
                    })
                })
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .post(body.toString().toRequestBody("application/json".toMediaType()))
                .header("User-Agent", ua)
                .build()

            captionUrl = runCatching {
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val root = JSONObject(resp.body?.string() ?: return@use null)
                    val tracks = root.optJSONObject("captions")
                        ?.optJSONObject("playerCaptionsTracklistRenderer")
                        ?.optJSONArray("captionTracks") ?: return@use null

                    var targetManual: String? = null
                    var targetAuto: String? = null
                    var heManual: String? = null
                    var heAuto: String? = null
                    var enManual: String? = null
                    var enAuto: String? = null
                    var anyManual: String? = null
                    var anyAuto: String? = null
                    var translatableToHe: String? = null

                    for (i in 0 until tracks.length()) {
                        val ct = tracks.optJSONObject(i) ?: continue
                        val base = ct.safeStr("baseUrl")
                        if (!base.startsWith("http")) continue
                        val lang = ct.safeStr("languageCode").lowercase()
                        val isAsr = ct.safeStr("kind").equals("asr", true) || ct.safeStr("vssId").startsWith("a.")
                        val isHeb = lang == "he" || lang == "iw" || lang.startsWith("he-") || lang.startsWith("iw-")
                        val isEng = lang == "en" || lang.startsWith("en-")
                        val matchesTarget = (targetLangCode == "he" && isHeb) ||
                            lang == targetLangCode ||
                            lang.startsWith("$targetLangCode-")
                        val isTranslatable = ct.optBoolean("isTranslatable", false)

                        if (matchesTarget) {
                            if (!isAsr && targetManual == null) targetManual = base
                            if (isAsr && targetAuto == null) targetAuto = base
                        }
                        if (isHeb) {
                            if (!isAsr && heManual == null) heManual = base
                            if (isAsr && heAuto == null) heAuto = base
                        } else if (isEng) {
                            if (!isAsr && enManual == null) enManual = base
                            if (isAsr && enAuto == null) enAuto = base
                        }
                        if (!isAsr && anyManual == null) anyManual = base
                        if (isAsr && anyAuto == null) anyAuto = base
                        if (isTranslatable && translatableToHe == null) translatableToHe = base
                    }

                    if (!allowServerTranslation) {
                        targetManual ?: (if (allowAutoGenerated) targetAuto else null)
                    } else if (preferHebrew) {
                        val hebrewTranslated = translatableToHe?.let { u ->
                            val sep = if (u.contains("?")) "&" else "?"
                            if (u.contains("tlang=")) u.replace(Regex("tlang=[^&]+"), "tlang=iw") else "${u}${sep}tlang=iw"
                        }
                        heManual
                            ?: (if (allowAutoGenerated) heAuto else null)
                            ?: hebrewTranslated
                            ?: enManual
                            ?: (if (allowAutoGenerated) enAuto ?: anyAuto else anyManual)
                    } else {
                        enManual
                            ?: heManual
                            ?: anyManual
                            ?: (if (allowAutoGenerated) enAuto ?: heAuto ?: anyAuto else null)
                    }
                }
            }.getOrNull()
            if (!captionUrl.isNullOrBlank()) break
        }
        val baseCap = captionUrl ?: return emptyList()

        val json3Url = if (baseCap.contains("fmt=")) baseCap.replace(Regex("fmt=[^&]+"), "fmt=json3") else "$baseCap&fmt=json3"
        val fromJson3 = runCatching {
            http.newCall(Request.Builder().url(json3Url).header("User-Agent", browserUa).build()).execute().use { r ->
                if (!r.isSuccessful) return@use emptyList()
                val events = JSONObject(r.body?.string() ?: return@use emptyList()).optJSONArray("events") ?: return@use emptyList()
                buildList {
                    for (i in 0 until events.length()) {
                        val ev = events.optJSONObject(i) ?: continue
                        val startMs = ev.optLong("tStartMs", -1L)
                        if (startMs < 0L) continue
                        val segs = ev.optJSONArray("segs") ?: continue
                        val rawLine = buildString {
                            for (j in 0 until segs.length()) append(segs.optJSONObject(j)?.optString("utf8").orEmpty())
                        }
                        val line = Html.fromHtml(rawLine, Html.FROM_HTML_MODE_LEGACY).toString()
                            .replace("\n", " ")
                            .replace(Regex("\\s+"), " ")
                            .trim()
                        if (line.isNotBlank() && line != "[Music]" && line != "[מוזיקה]" && line != "♪") {
                            add(LyricLine(startMs, line))
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
        if (fromJson3.size >= 3) {
            val sorted = fromJson3.sortedBy { it.timeMs }
            return if (mergeShortCues) mergeShortTranscriptLines(sorted) else sorted
        }

        val xmlUrl = if (baseCap.contains("fmt=")) baseCap else "$baseCap&fmt=srv1"
        val xml = http.newCall(Request.Builder().url(xmlUrl).header("User-Agent", browserUa).build()).execute().use { r ->
            if (!r.isSuccessful) return emptyList()
            r.body?.string().orEmpty()
        }
        val regex = Regex("<text[^>]*start=\"([0-9.]+)\"[^>]*>(.*?)</text>", RegexOption.DOT_MATCHES_ALL)
        val parsedXml = regex.findAll(xml).mapNotNull { m ->
            val startSec = m.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
            val rawText = Html.fromHtml(m.groupValues[2], Html.FROM_HTML_MODE_LEGACY).toString()
                .replace("\n", " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (rawText.isBlank() || rawText == "[Music]" || rawText == "[מוזיקה]") null
            else LyricLine((startSec * 1000).toLong(), rawText)
        }.toList().sortedBy { it.timeMs }

        return if (mergeShortCues) mergeShortTranscriptLines(parsedXml) else parsedXml
    }

    private fun mergeShortTranscriptLines(raw: List<LyricLine>): List<LyricLine> {
        if (raw.size <= 2) return raw
        val merged = mutableListOf<LyricLine>()
        var curTime = raw.first().timeMs
        val buf = StringBuilder(raw.first().text)

        for (i in 1 until raw.size) {
            val next = raw[i]
            val gapMs = (next.timeMs - curTime).coerceAtLeast(0L)
            val endsSentence = buf.endsWith(".") || buf.endsWith("?") || buf.endsWith("!")
            val combinedLen = buf.length + 1 + next.text.length

            if (!endsSentence && gapMs <= 4_500L && combinedLen <= 96) {
                buf.append(' ').append(next.text)
            } else {
                merged.add(LyricLine(curTime, buf.toString().trim()))
                curTime = next.timeMs
                buf.clear()
                buf.append(next.text)
            }
        }
        if (buf.isNotBlank()) {
            merged.add(LyricLine(curTime, buf.toString().trim()))
        }
        return merged
    }

    private fun fetchLyricsOvh(encArtist: String, encTitle: String): List<LyricLine> {
        val req = Request.Builder()
            .url("https://api.lyrics.ovh/v1/$encArtist/$encTitle")
            .header("User-Agent", browserUa)
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val plain = JSONObject(resp.body?.string() ?: return emptyList()).safeStr("lyrics")
            plain.lines().map { it.trim() }.filter { it.isNotBlank() && !it.startsWith("Paroles de", true) }
                .mapIndexed { idx, line -> LyricLine(idx * 3200L, line) }
        }
    }

    private fun parseLrclibObject(json: JSONObject, expectedDurationMs: Long = 0L): List<LyricLine> {
        val synced = json.safeStr("syncedLyrics")
        if (synced.isNotBlank()) {
            val parsed = parseLrc(synced, expectedDurationMs)
            if (parsed.isNotEmpty()) return parsed
        }
        val plain = json.safeStr("plainLyrics")
        if (plain.isNotBlank()) {
            return plain.lines().filter { it.isNotBlank() }.mapIndexed { idx, line -> LyricLine(idx * 3500L, line.trim()) }
        }
        return emptyList()
    }

    /**
     * Full LRC parser:
     * - Parses ALL `[mm:ss.xx]` timestamps on each line (fixes repeated chorus jumps)
     * - Applies standard `[offset:+/-ms]` LRC tag automatically (clamped safely to ±10s)
     * - Strips inline enhanced-LRC `<mm:ss.xx>` word tags
     * - Drops corrupted timestamps exceeding song duration
     */
    private fun parseLrc(lrc: String, expectedDurationMs: Long = 0L): List<LyricLine> {
        val offsetRegex = Regex("\\[offset\\s*:\\s*([+-]?\\d+)\\s*]", RegexOption.IGNORE_CASE)
        val offsetMs = offsetRegex.find(lrc)?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(-5_000L, 5_000L) ?: 0L

        val tsTagRegex = Regex("\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        val enhancedWordTag = Regex("<\\d{1,2}:\\d{2}(?:[.:]\\d{1,3})?>")
        val out = mutableListOf<LyricLine>()

        lrc.lines().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isBlank()) return@forEach
            val matches = tsTagRegex.findAll(trimmed).toList()
            if (matches.isEmpty()) return@forEach

            val text = trimmed
                .replace(tsTagRegex, "")
                .replace(enhancedWordTag, "")
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isBlank()) return@forEach

            matches.forEach { m ->
                val min = m.groupValues[1].toLongOrNull() ?: 0L
                val sec = m.groupValues[2].toLongOrNull() ?: 0L
                val fracRaw = m.groupValues[3]
                val ms = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                val rawTimeMs = min * 60_000L + sec * 1000L + ms
                val adjustedMs = (rawTimeMs - offsetMs).coerceAtLeast(0L)
                out.add(LyricLine(adjustedMs, text))
            }
        }
        return sanitizeTimedLyrics(out, expectedDurationMs)
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
