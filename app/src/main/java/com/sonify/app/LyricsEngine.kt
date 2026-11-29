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

    // Shape card surface into a rich, Spotify-style vibrant tone (never pitch black, never blinding white)
    val hue = if (isPodcast && hsv[1] < 0.18f) 6f else hsv[0]
    val sat = if (isPodcast) hsv[1].coerceIn(0.42f, 0.78f) else hsv[1].coerceIn(0.24f, 0.72f)
    val value = if (isPodcast) hsv[2].coerceIn(0.36f, 0.64f) else hsv[2].coerceIn(0.28f, 0.54f)

    val shapedArgb = AndroidColor.HSVToColor(floatArrayOf(hue, sat, value))
    val bgColor = Color(shapedArgb)
    val bgLum = relativeLuminance(shapedArgb)

    val whiteContrast = contrastRatio(1.0, bgLum)
    val darkContrast = contrastRatio(bgLum, 0.015)

    // Choose high-contrast foreground polarity automatically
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
 * Dedicated 8-Source Synced Lyrics + YouTube Music Original-Language Fallback + Hebrew-First Podcast Transcript Engine.
 * Uses HTTP/1.1 + browser-safe headers to avoid mobile carrier / Cloudflare rejections.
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

    private val lyricsCacheDir: File
        get() = File(context.filesDir, "lyrics_cache").apply { if (!exists()) mkdirs() }

    private fun JSONObject.safeStr(key: String): String {
        if (isNull(key)) return ""
        val v = optString(key, "").trim()
        return if (v.equals("null", true)) "" else v
    }

    private fun cacheFile(trackId: String, suffix: String = ""): File {
        val safe = trackId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(lyricsCacheDir, "$safe$suffix.json")
    }

    fun clearCache() {
        runCatching { lyricsCacheDir.listFiles()?.forEach { it.delete() } }
    }

    fun getCached(trackId: String, suffix: String = ""): List<LyricLine> {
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

    private fun saveCache(trackId: String, lines: List<LyricLine>, suffix: String = "") {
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

    /**
     * Detects the song's original language code from script & title/artist markers so YouTube Music
     * returns lyrics strictly in the song's original language (never auto-translated).
     */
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

    /**
     * Dedicated timestamped transcript fetcher for Podcasts.
     * Detects Hebrew podcasts and strictly prioritizes Hebrew (manual or ASR) captions over English!
     */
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
     * 8-Source Parallel Synced Lyrics Engine + Wave 3 YouTube Music Original-Language Song Fallback.
     */
    suspend fun fetchSongLyrics(
        track: Track,
        manualOverrideQuery: String? = null,
        offlineOnly: Boolean = false
    ): List<LyricLine> = withContext(Dispatchers.IO) {
        if (manualOverrideQuery.isNullOrBlank()) {
            val cached = getCached(track.id)
            if (cached.isNotEmpty()) return@withContext cached
        }
        if (offlineOnly) return@withContext emptyList()

        // If it's a podcast, route to dedicated transcript engine
        if (track.isPodcastOrAudiobook && manualOverrideQuery.isNullOrBlank()) {
            return@withContext fetchPodcastTranscript(track, offlineOnly = false)
        }

        val rawCleanTitle = if (!manualOverrideQuery.isNullOrBlank()) manualOverrideQuery.trim() else cleanTitle(track.title)
        val titleNoParens = rawCleanTitle.replace(Regex("\\([^)]*\\)"), "").replace(Regex("\\s+"), " ").trim()
        val rawCleanArtist = if (!manualOverrideQuery.isNullOrBlank()) "" else cleanArtist(track.artist)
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

        // WAVE 1: Race 4 fastest & highest-coverage synced sources in parallel!
        val (lrcExact, lrcStructured, simpRes, ytmNative) = coroutineScope {
            val j1 = async {
                if (rawCleanArtist.isBlank()) emptyList()
                else fetchLrclibExact(encArtist, listOf(encTitle, encTitleNoP).distinct())
            }
            val j2 = async {
                fetchLrclibSearch(rawCleanArtist, rawCleanTitle, titleNoParens, searchQueries)
            }
            val j3 = async {
                if (track.source == StreamSource.YOUTUBE && manualOverrideQuery.isNullOrBlank()) {
                    runCatching { fetchSimpMusicLyrics(track.id) }.getOrDefault(emptyList())
                } else emptyList()
            }
            val j4 = async {
                if (track.source == StreamSource.YOUTUBE && manualOverrideQuery.isNullOrBlank()) {
                    runCatching { fetchYouTubeMusicNativeLyrics(track.id, originalLang) }.getOrDefault(emptyList())
                } else emptyList()
            }
            Quad(j1.await(), j2.await(), j3.await(), j4.await())
        }

        // Prefer true synced results over plain text
        val wave1Synced = listOf(lrcExact, lrcStructured, simpRes, ytmNative)
            .firstOrNull { it.size >= 3 && hasRealTimestamps(it) }
        if (wave1Synced != null) {
            saveCache(track.id, wave1Synced)
            return@withContext wave1Synced
        }
        val wave1Plain = listOf(ytmNative, lrcExact, lrcStructured, simpRes).firstOrNull { it.isNotEmpty() }
        if (wave1Plain != null) {
            saveCache(track.id, wave1Plain)
            return@withContext wave1Plain
        }

        // WAVE 2: Lyrist + NetEase Synced LRC + YouTube Captions (Original Language) + Lyrics.ovh in parallel!
        val (lyristRes, netEaseRes, ytCapRes, ovhRes) = coroutineScope {
            val j1 = async {
                if (rawCleanArtist.isNotBlank() && titleNoParens.isNotBlank()) {
                    runCatching { fetchLyristLyrics(encTitleNoP, encArtist) }.getOrDefault(emptyList())
                } else emptyList()
            }
            val j2 = async {
                val q = searchQueries.firstOrNull().orEmpty()
                if (q.isNotBlank()) runCatching { fetchNetEaseSyncedLyrics(q) }.getOrDefault(emptyList()) else emptyList()
            }
            val j3 = async {
                if (track.source == StreamSource.YOUTUBE && manualOverrideQuery.isNullOrBlank()) {
                    runCatching {
                        fetchYouTubeCaptionsMultiClient(
                            videoId = track.id,
                            allowAutoGenerated = true,
                            preferHebrew = preferHebrew,
                            mergeShortCues = false,
                            targetLangCode = originalLang,
                            allowServerTranslation = false
                        )
                    }.getOrDefault(emptyList())
                } else emptyList()
            }
            val j4 = async {
                if (rawCleanArtist.isNotBlank() && titleNoParens.isNotBlank()) {
                    runCatching { fetchLyricsOvh(encArtist, encTitleNoP) }.getOrDefault(emptyList())
                } else emptyList()
            }
            Quad(j1.await(), j2.await(), j3.await(), j4.await())
        }

        val wave2Winner = listOf(netEaseRes, ytCapRes, lyristRes, ovhRes).firstOrNull { it.isNotEmpty() }
        if (wave2Winner != null) {
            saveCache(track.id, wave2Winner)
            return@withContext wave2Winner
        }

        // WAVE 3: Dedicated YouTube Music Original-Language Song Counterpart Fallback
        // Finds the official YouTube Music Song ATV counterpart and extracts lyrics directly from YouTube Music
        // via WEB_REMIX + ANDROID_MUSIC in the track's original language (strictly without auto-translation).
        val wave3Ytm = runCatching {
            fetchYouTubeMusicOriginalLanguageFallback(
                track = track,
                cleanTitle = titleNoParens.ifBlank { rawCleanTitle },
                cleanArtist = rawCleanArtist,
                originalLang = originalLang
            )
        }.getOrDefault(emptyList())

        if (wave3Ytm.isNotEmpty()) {
            saveCache(track.id, wave3Ytm)
            return@withContext wave3Ytm
        }

        emptyList()
    }

    /**
     * Wave 3 fallback: resolves the official YouTube Music Song ID (ATV) matching the track
     * and pulls native lyrics directly from YouTube Music in the song's original language.
     */
    private fun fetchYouTubeMusicOriginalLanguageFallback(
        track: Track,
        cleanTitle: String,
        cleanArtist: String,
        originalLang: String
    ): List<LyricLine> {
        val hlCode = if (originalLang == "he") "iw" else originalLang

        // 1. Try ANDROID_MUSIC client directly on current videoId (sometimes exposes MPLYt where WEB_REMIX hides it)
        if (track.source == StreamSource.YOUTUBE && track.id.length == 11) {
            val fromAndroidMusic = runCatching { fetchYouTubeMusicAndroidClientLyrics(track.id, hlCode) }.getOrDefault(emptyList())
            if (fromAndroidMusic.isNotEmpty()) return fromAndroidMusic
        }

        // 2. Search YouTube Music specifically in the Songs tab to locate official ATV song IDs
        val searchQuery = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (searchQuery.length < 2) return emptyList()

        val candidateIds = findYouTubeMusicSongIds(searchQuery, hlCode)
            .filter { it != track.id }
            .take(3)

        // 3. Try native YouTube Music lyrics (WEB_REMIX + ANDROID_MUSIC) on each official song counterpart
        for (candId in candidateIds) {
            val fromWebRemix = runCatching { fetchYouTubeMusicNativeLyrics(candId, originalLang) }.getOrDefault(emptyList())
            if (fromWebRemix.isNotEmpty()) return fromWebRemix

            val fromAndroid = runCatching { fetchYouTubeMusicAndroidClientLyrics(candId, hlCode) }.getOrDefault(emptyList())
            if (fromAndroid.isNotEmpty()) return fromAndroid
        }

        // 4. Last resort: original-language captions on the matched YouTube Music song counterpart (never translated)
        for (candId in candidateIds.take(2)) {
            val cap = runCatching {
                fetchYouTubeCaptionsMultiClient(
                    videoId = candId,
                    allowAutoGenerated = true,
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

    private fun findYouTubeMusicSongIds(query: String, hlCode: String): List<String> {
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
                val text = resp.body?.string().orEmpty()
                Regex("\"videoId\"\\s*:\\s*\"([a-zA-Z0-9_-]{11})\"")
                    .findAll(text)
                    .map { it.groupValues[1] }
                    .distinct()
                    .take(5)
                    .toList()
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchYouTubeMusicAndroidClientLyrics(videoId: String, hlCode: String): List<LyricLine> {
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
        if (timed.size >= 3) return timed.sortedBy { it.timeMs }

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
        return d1 != 3500L || d2 != 3500L
    }

    private fun fetchLrclibExact(encArtist: String, encTitles: List<String>): List<LyricLine> {
        for (tEnc in encTitles) {
            val res = runCatching {
                val url = "https://lrclib.net/api/get?artist_name=$encArtist&track_name=$tEnc"
                val req = Request.Builder().url(url).header("User-Agent", browserUa).header("Accept", "application/json").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    parseLrclibObject(JSONObject(resp.body?.string() ?: return@use emptyList()))
                }
            }.getOrDefault(emptyList())
            if (res.isNotEmpty()) return res
        }
        return emptyList()
    }

    private fun fetchLrclibSearch(artist: String, title: String, titleNoP: String, queries: List<String>): List<LyricLine> {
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

        for (url in urls) {
            val found = runCatching {
                val req = Request.Builder().url(url).header("User-Agent", browserUa).header("Accept", "application/json").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use emptyList()
                    val arr = JSONArray(resp.body?.string() ?: return@use emptyList())
                    for (i in 0 until arr.length().coerceAtMost(10)) {
                        val obj = arr.optJSONObject(i) ?: continue
                        if (obj.safeStr("syncedLyrics").isNotBlank()) {
                            val parsed = parseLrclibObject(obj)
                            if (parsed.isNotEmpty()) return@use parsed
                        }
                    }
                    for (i in 0 until arr.length().coerceAtMost(10)) {
                        val parsed = parseLrclibObject(arr.optJSONObject(i) ?: continue)
                        if (parsed.isNotEmpty()) return@use parsed
                    }
                    emptyList()
                }
            }.getOrDefault(emptyList())
            if (found.isNotEmpty()) return found
        }
        return emptyList()
    }

    private fun fetchSimpMusicLyrics(videoId: String): List<LyricLine> {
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
            for (i in 0 until dataArr.length()) {
                val item = dataArr.optJSONObject(i) ?: continue
                val synced = item.safeStr("syncedLyrics")
                if (synced.isNotBlank()) {
                    val parsed = parseLrc(synced)
                    if (parsed.isNotEmpty()) return parsed
                }
                val plain = item.safeStr("plainLyrics")
                if (plain.isNotBlank()) {
                    return plain.lines().map { it.trim() }.filter { it.isNotBlank() }
                        .mapIndexed { idx, l -> LyricLine(idx * 3400L, l) }
                }
            }
            emptyList()
        }
    }

    private fun fetchYouTubeMusicNativeLyrics(videoId: String, originalLang: String = "he"): List<LyricLine> {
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
        if (timed.size >= 3) return timed.sortedBy { it.timeMs }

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

    private fun fetchNetEaseSyncedLyrics(query: String): List<LyricLine> {
        val encQ = URLEncoder.encode(query, "UTF-8")
        val sReq = Request.Builder()
            .url("https://music.163.com/api/search/get/web?s=$encQ&type=1&limit=4")
            .header("User-Agent", browserUa)
            .header("Referer", "https://music.163.com/")
            .build()
        val songId = http.newCall(sReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            JSONObject(resp.body?.string() ?: return emptyList())
                .optJSONObject("result")
                ?.optJSONArray("songs")
                ?.optJSONObject(0)
                ?.optLong("id", 0L) ?: 0L
        }
        if (songId <= 0L) return emptyList()

        val lyrReq = Request.Builder()
            .url("https://music.163.com/api/song/lyric?id=$songId&lv=1&kv=1&tv=-1")
            .header("User-Agent", browserUa)
            .header("Referer", "https://music.163.com/")
            .build()
        return http.newCall(lyrReq).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val lrc = JSONObject(resp.body?.string() ?: return emptyList())
                .optJSONObject("lrc")
                ?.safeStr("lyric")
                .orEmpty()
            if (lrc.isBlank()) return emptyList()
            val parsed = parseLrc(lrc)
            if (parsed.size >= 4) parsed else emptyList()
        }
    }

    /**
     * Language-aware YouTube Captions fetcher:
     * - For podcasts (`allowServerTranslation = true`): prioritizes Hebrew manual -> Hebrew ASR -> Hebrew translation.
     * - For songs (`allowServerTranslation = false`): strictly matches the song's original language (manual -> ASR -> any original).
     */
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
                        // Song original-language strict priority (never auto-translates into a foreign language)
                        targetManual
                            ?: (if (allowAutoGenerated) targetAuto else null)
                            ?: anyManual
                            ?: (if (allowAutoGenerated) anyAuto else null)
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

        // Try clean JSON3 caption format first (most reliable for both songs and podcasts)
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

        // Fallback: XML srv1 format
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

    /**
     * Merges choppy 1-2 word YouTube ASR fragments into smooth, readable podcast transcript sentences
     * while preserving exact start timestamps for tapping & auto-scrolling.
     */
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

    private fun parseLrclibObject(json: JSONObject): List<LyricLine> {
        val synced = json.safeStr("syncedLyrics")
        if (synced.isNotBlank()) {
            val parsed = parseLrc(synced)
            if (parsed.isNotEmpty()) return parsed
        }
        val plain = json.safeStr("plainLyrics")
        if (plain.isNotBlank()) {
            return plain.lines().filter { it.isNotBlank() }.mapIndexed { idx, line -> LyricLine(idx * 3500L, line.trim()) }
        }
        return emptyList()
    }

    private fun parseLrc(lrc: String): List<LyricLine> {
        val regex = Regex("\\[(\\d{1,2}):(\\d{2})(?:\\.(\\d{1,3}))?](.*)")
        return lrc.lines().mapNotNull { line ->
            val m = regex.find(line.trim()) ?: return@mapNotNull null
            val min = m.groupValues[1].toLongOrNull() ?: 0L
            val sec = m.groupValues[2].toLongOrNull() ?: 0L
            val ms = m.groupValues[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
            val text = m.groupValues[4].trim()
            if (text.isBlank()) null else LyricLine(min * 60_000L + sec * 1000L + ms, text)
        }.sortedBy { it.timeMs }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
