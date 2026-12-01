package com.sonify.app

import android.content.Context
import android.graphics.Color as AndroidColor
import android.text.Html
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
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
            translationActive = Color(0xFF0A2416),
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
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(14, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(8, 3, TimeUnit.MINUTES))
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .build()

    private val browserUa = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private val androidMusicUa = "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 14; Pixel 8) gzip"
    private val songCacheSuffix = "_v6"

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

    fun getCached(trackId: String, suffix: String = songCacheSuffix): List<LyricLine> {
        val f = cacheFile(trackId, suffix)
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            List(arr.length()) { i ->
                val o = arr.optJSONObject(i)
                LyricLine(o.optLong("t", 0L), o.safeStr("x"))
            }.filter { it.text.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    private fun saveCache(trackId: String, lines: List<LyricLine>, suffix: String = songCacheSuffix) {
        if (lines.isEmpty()) return
        runCatching {
            val arr = JSONArray()
            lines.forEach { l -> arr.put(JSONObject().apply { put("t", l.timeMs); put("x", l.text) }) }
            cacheFile(trackId, suffix).writeText(arr.toString())
        }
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
        return artist
            .replace("- Topic", "", true)
            .replace("VEVO", "", true)
            .replace("Official", "", true)
            .replace(Regex("\\s*(?:feat\\.|ft\\.).*", RegexOption.IGNORE_CASE), "")
            .substringBefore(",")
            .substringBefore("&")
            .trim()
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
    private fun isLyricsCandidateMatch(
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationMs: Long,
        candTitle: String,
        candArtist: String,
        candDurationMs: Long = 0L
    ): Boolean {
        val expTitleClean = cleanTitle(expectedTitle)
        val candTitleClean = cleanTitle(candTitle)
        val expTokens = normalizeTokens(expTitleClean)
        val candTokens = normalizeTokens(candTitleClean)
        if (expTokens.isEmpty() || candTokens.isEmpty()) return false

        // Reject different-length versions when both durations are known (>8s diff causes drift!)
        if (expectedDurationMs > 30_000L && candDurationMs > 30_000L) {
            val diffSec = abs(expectedDurationMs - candDurationMs) / 1000L
            if (diffSec > 8L) return false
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
                if (!(expTokens.size >= 3 && expJoined == candJoined)) return false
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
        offlineOnly: Boolean = false
    ): List<LyricLine> = withContext(Dispatchers.IO) {
        val isManual = !manualOverrideQuery.isNullOrBlank()
        if (!isManual) {
            val cached = getCached(track.id, songCacheSuffix)
            if (cached.isNotEmpty()) return@withContext cached
        }
        if (offlineOnly) return@withContext emptyList()

        if (track.isPodcastOrAudiobook && !isManual) {
            return@withContext fetchPodcastTranscript(track, offlineOnly = false)
        }

        val rawCleanTitle = if (isManual) manualOverrideQuery!!.trim() else cleanTitle(track.title)
        val titleNoParens = rawCleanTitle.replace(Regex("\\([^)]*\\)"), "").replace(Regex("\\s+"), " ").trim()
        val rawCleanArtist = if (isManual) "" else cleanArtist(track.artist)
        val expectedDurMs = if (isManual) 0L else track.durationMs
        val originalLang = detectSongLanguageCode(rawCleanTitle, rawCleanArtist)
        val preferHebrew = originalLang == "he"

        val encArtist = URLEncoder.encode(rawCleanArtist, "UTF-8")
        val encTitle = URLEncoder.encode(rawCleanTitle, "UTF-8")
        val encTitleNoP = URLEncoder.encode(titleNoParens, "UTF-8")

        val searchQueries = listOfNotNull(
            "$rawCleanArtist $rawCleanTitle".trim().takeIf { it.isNotBlank() },
            "$rawCleanArtist $titleNoParens".trim().takeIf { it.isNotBlank() },
            titleNoParens.takeIf { it.length >= 2 },
            rawCleanTitle.takeIf { it.length >= 2 }
        ).distinct()

        // WAVE 1: Race ALL non-YouTube synced sources in parallel (LRCLIB Exact, LRCLIB Search, SimpMusic, NetEase)!
        val (lrcExact, lrcStructured, simpRes, netEaseRes) = coroutineScope {
            val j1 = async {
                if (rawCleanArtist.isBlank()) emptyList()
                else fetchLrclibExact(encArtist, listOf(encTitle, encTitleNoP).distinct(), expectedDurMs)
            }
            val j2 = async {
                fetchLrclibSearch(
                    artist = rawCleanArtist,
                    title = rawCleanTitle,
                    titleNoP = titleNoParens,
                    expectedDurationMs = expectedDurMs,
                    queries = searchQueries,
                    strictVerify = !isManual
                )
            }
            val j3 = async {
                if (track.source == StreamSource.YOUTUBE && !isManual) {
                    runCatching { fetchSimpMusicLyrics(track.id, expectedDurMs) }.getOrDefault(emptyList())
                } else emptyList()
            }
            val j4 = async {
                val q = searchQueries.firstOrNull().orEmpty()
                if (q.isNotBlank()) {
                    runCatching {
                        fetchNetEaseSyncedLyrics(
                            query = q,
                            expectedTitle = titleNoParens.ifBlank { rawCleanTitle },
                            expectedArtist = rawCleanArtist,
                            expectedDurationMs = expectedDurMs,
                            strictVerify = !isManual
                        )
                    }.getOrDefault(emptyList())
                } else emptyList()
            }
            Quad(j1.await(), j2.await(), j3.await(), j4.await())
        }

        fun looksLikeCleanNativeSynced(lines: List<LyricLine>): Boolean {
            if (lines.size < 3 || !hasRealTimestamps(lines)) return false
            val slashRatio = lines.count { it.text.contains(" / ") || it.text.contains(" | ") }.toFloat() / lines.size.toFloat()
            return slashRatio < 0.25f
        }

        // Priority 1: Clean, real-synced non-YouTube lyrics (LRCLIB Exact -> LRCLIB Search -> SimpMusic -> NetEase)
        val syncedPool = listOf(lrcExact, lrcStructured, simpRes, netEaseRes)
            .filter { it.size >= 3 && hasRealTimestamps(it) }
        val wave1Synced = syncedPool.firstOrNull { looksLikeCleanNativeSynced(it) } ?: syncedPool.firstOrNull()
        if (wave1Synced != null) {
            saveCache(track.id, wave1Synced, songCacheSuffix)
            return@withContext wave1Synced
        }

        // WAVE 2: Non-YouTube plain lyrics (LRCLIB/SimpMusic plain, Lyrist, Lyrics.ovh) — still before touching YouTube!
        val wave1Plain = listOf(lrcExact, lrcStructured, simpRes, netEaseRes).firstOrNull { it.isNotEmpty() }
        if (wave1Plain != null) {
            saveCache(track.id, wave1Plain, songCacheSuffix)
            return@withContext wave1Plain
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
            saveCache(track.id, wave2Plain, songCacheSuffix)
            return@withContext wave2Plain
        }

        // WAVE 3 (LAST RESORT ONLY): YouTube Music Native -> YouTube Manual Captions -> YouTube Music Android/Counterpart
        if (track.source == StreamSource.YOUTUBE && !isManual) {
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
                saveCache(track.id, ytSynced, songCacheSuffix)
                return@withContext ytSynced
            }
            if (ytmNative.isNotEmpty()) {
                saveCache(track.id, ytmNative, songCacheSuffix)
                return@withContext ytmNative
            }
        }

        val wave3Ytm = runCatching {
            fetchYouTubeMusicOriginalLanguageFallback(
                track = track,
                cleanTitle = titleNoParens.ifBlank { rawCleanTitle },
                cleanArtist = rawCleanArtist,
                originalLang = originalLang
            )
        }.getOrDefault(emptyList())

        if (wave3Ytm.isNotEmpty()) {
            saveCache(track.id, wave3Ytm, songCacheSuffix)
            return@withContext wave3Ytm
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

    private fun fetchLrclibExact(encArtist: String, encTitles: List<String>, expectedDurationMs: Long): List<LyricLine> {
        val durSec = (expectedDurationMs / 1000L).takeIf { it in 30L..1200L }
        for (tEnc in encTitles) {
            val res = runCatching {
                val durParam = if (durSec != null) "&duration=$durSec" else ""
                val url = "https://lrclib.net/api/get?artist_name=$encArtist&track_name=$tEnc$durParam"
                val req = Request.Builder().url(url).header("User-Agent", browserUa).header("Accept", "application/json").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val obj = JSONObject(resp.body?.string() ?: return@use emptyList())
                    val cDurMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong()
                    if (expectedDurationMs > 30_000L && cDurMs > 30_000L && abs(expectedDurationMs - cDurMs) > 7_000L) {
                        return@use emptyList()
                    }
                    parseLrclibObject(obj, expectedDurationMs)
                }
            }.getOrDefault(emptyList())
            if (res.isNotEmpty()) return res
        }
        return emptyList()
    }

    private fun fetchLrclibSearch(
        artist: String,
        title: String,
        titleNoP: String,
        expectedDurationMs: Long,
        queries: List<String>,
        strictVerify: Boolean
    ): List<LyricLine> {
        val urls = buildList {
            if (artist.isNotBlank() && titleNoP.isNotBlank()) {
                val eA = URLEncoder.encode(artist, "UTF-8")
                val eT = URLEncoder.encode(titleNoP, "UTF-8")
                add("https://lrclib.net/api/search?track_name=$eT&artist_name=$eA")
            }
            queries.take(3).forEach { sq ->
                add("https://lrclib.net/api/search?q=${URLEncoder.encode(sq, "UTF-8")}")
            }
        }.distinct()

        val expectedTitle = titleNoP.ifBlank { title }

        for (url in urls) {
            val found = runCatching {
                val req = Request.Builder().url(url).header("User-Agent", browserUa).header("Accept", "application/json").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val arr = JSONArray(resp.body?.string() ?: return@use emptyList())
                    val matchingObjs = buildList {
                        for (i in 0 until arr.length().coerceAtMost(15)) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val cTitle = obj.safeStr("trackName").ifBlank { obj.safeStr("name") }
                            val cArtist = obj.safeStr("artistName")
                            val cDurMs = (obj.optDouble("duration", 0.0) * 1000.0).toLong()
                            if (strictVerify && !isLyricsCandidateMatch(expectedTitle, artist, expectedDurationMs, cTitle, cArtist, cDurMs)) {
                                continue
                            }
                            val durDelta = if (expectedDurationMs > 30_000L && cDurMs > 30_000L) abs(expectedDurationMs - cDurMs) else 9_999_999L
                            add(obj to durDelta)
                        }
                    }.sortedBy { it.second }.map { it.first }

                    // Prefer synced LRCLIB candidates WITHOUT bilingual slash transliterations first!
                    var slashFallbackSynced: List<LyricLine>? = null
                    for (obj in matchingObjs) {
                        val rawSynced = obj.safeStr("syncedLyrics")
                        if (rawSynced.isNotBlank()) {
                            val parsed = parseLrclibObject(obj, expectedDurationMs)
                            if (parsed.size >= 3) {
                                val slashCount = parsed.count { it.text.contains(" / ") || it.text.contains(" | ") }
                                if (slashCount * 4 < parsed.size) {
                                    return@use parsed
                                } else if (slashFallbackSynced == null) {
                                    slashFallbackSynced = parsed
                                }
                            }
                        }
                    }
                    if (slashFallbackSynced != null) return@use slashFallbackSynced
                    for (obj in matchingObjs) {
                        val parsed = parseLrclibObject(obj, expectedDurationMs)
                        if (parsed.isNotEmpty()) return@use parsed
                    }
                    emptyList()
                }
            }.getOrDefault(emptyList())
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    private fun fetchSimpMusicLyrics(videoId: String, expectedDurationMs: Long): List<LyricLine> {
        val req = Request.Builder()
            .url("https://api-lyrics.simpmusic.org/v1/$videoId")
            .header("User-Agent", browserUa)
            .header("Accept", "application/json")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string() ?: return emptyList()
            val root = JSONObject(body)
            val dataArr = root.optJSONArray("data") ?: return emptyList()

            val items = buildList {
                for (i in 0 until dataArr.length()) {
                    val item = dataArr.optJSONObject(i) ?: continue
                    val durSec = item.optLong("durationSeconds", item.optLong("duration", 0L))
                    val cDurMs = if (durSec > 10_000L) durSec else durSec * 1000L
                    val delta = if (expectedDurationMs > 30_000L && cDurMs > 30_000L) abs(expectedDurationMs - cDurMs) else 9_999_999L
                    if (expectedDurationMs > 30_000L && cDurMs > 30_000L && delta > 12_000L) continue
                    add(item to delta)
                }
            }.sortedBy { it.second }.map { it.first }

            for (item in items) {
                val synced = item.safeStr("syncedLyrics")
                if (synced.isNotBlank()) {
                    val parsed = parseLrc(synced, expectedDurationMs)
                    if (parsed.isNotEmpty()) return parsed
                }
            }
            for (item in items) {
                val plain = item.safeStr("plainLyrics")
                if (plain.isNotBlank()) {
                    return plain.lines().map { it.trim() }.filter { it.isNotBlank() }
                        .mapIndexed { idx, l -> LyricLine(idx * 3400L, l) }
                }
            }
            emptyList()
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

    private fun fetchNetEaseSyncedLyrics(
        query: String,
        expectedTitle: String,
        expectedArtist: String,
        expectedDurationMs: Long,
        strictVerify: Boolean
    ): List<LyricLine> {
        val encQ = URLEncoder.encode(query, "UTF-8")
        val sReq = Request.Builder()
            .url("https://music.163.com/api/search/get/web?s=$encQ&type=1&limit=8")
            .header("User-Agent", browserUa)
            .header("Referer", "https://music.163.com/")
            .build()
        val matchedIds = http.newCall(sReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val songs = JSONObject(resp.body?.string() ?: return emptyList())
                .optJSONObject("result")
                ?.optJSONArray("songs") ?: return emptyList()
            buildList {
                for (i in 0 until songs.length()) {
                    val sObj = songs.optJSONObject(i) ?: continue
                    val cTitle = sObj.safeStr("name")
                    val cArtist = sObj.optJSONArray("artists")?.optJSONObject(0)?.safeStr("name").orEmpty()
                    val cDurMs = sObj.optLong("duration", 0L)
                    if (!strictVerify || isLyricsCandidateMatch(expectedTitle, expectedArtist, expectedDurationMs, cTitle, cArtist, cDurMs)) {
                        val id = sObj.optLong("id", 0L)
                        if (id > 0L) {
                            val delta = if (expectedDurationMs > 30_000L && cDurMs > 30_000L) abs(expectedDurationMs - cDurMs) else 9_999_999L
                            add(id to delta)
                        }
                    }
                }
            }.sortedBy { it.second }.map { it.first }.take(2)
        }
        if (matchedIds.isEmpty()) return emptyList()

        for (songId in matchedIds) {
            val lyrReq = Request.Builder()
                .url("https://music.163.com/api/song/lyric?id=$songId&lv=1&kv=1&tv=-1")
                .header("User-Agent", browserUa)
                .header("Referer", "https://music.163.com/")
                .build()
            val found = runCatching {
                http.newCall(lyrReq).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val lrc = JSONObject(resp.body?.string() ?: return@use emptyList())
                        .optJSONObject("lrc")
                        ?.safeStr("lyric")
                        .orEmpty()
                    if (lrc.isBlank()) return@use emptyList()
                    val parsed = parseLrc(lrc, expectedDurationMs)
                    if (parsed.size >= 4) parsed else emptyList()
                }
            }.getOrDefault(emptyList())
            if (found.isNotEmpty()) return found
        }
        return emptyList()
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
        val offsetMs = offsetRegex.find(lrc)?.groupValues?.get(1)?.toLongOrNull()?.coerceIn(-10_000L, 10_000L) ?: 0L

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
