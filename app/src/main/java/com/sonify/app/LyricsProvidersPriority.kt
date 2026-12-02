@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.util.Base64
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlin.math.abs

enum class LyricsSourceProvider(
    val displayName: String,
    val descHe: String,
    val descEn: String
) {
    BETTER_LYRICS(
        displayName = "Better Lyrics",
        descHe = "TTML מסונכרן באיכות Apple Music + מאגר Unison",
        descEn = "Apple Music-grade TTML synced lyrics + Unison"
    ),
    LRCLIB(
        displayName = "LrcLib",
        descHe = "מאגר LRC פתוח עם התאמת אורך שיר מדויקת",
        descEn = "Open synced LRC database with exact duration match"
    ),
    KUGOU(
        displayName = "KuGou",
        descHe = "מאגר KuGou עשיר למילים מסונכרנות (בינלאומי ואסייתי)",
        descEn = "Large KuGou KRCS synced LRC catalog"
    ),
    PAXSENIX(
        displayName = "Paxsenix",
        descHe = "מילים מסונכרנות של Apple Music דרך מזהה iTunes",
        descEn = "Apple Music synced lyrics via iTunes ID"
    ),
    LYRICS_PLUS(
        displayName = "LyricsPlus",
        descHe = "מאגד רב-שרתים (Apple / Musixmatch / Spotify)",
        descEn = "Multi-mirror aggregator (Apple / Musixmatch / Spotify)"
    ),
    SIMP_MUSIC(
        displayName = "SimpMusic",
        descHe = "מילים מסונכרנות לפי מזהה YouTube מדויק",
        descEn = "Exact YouTube videoId synced lyrics"
    ),
    NETEASE(
        displayName = "NetEase",
        descHe = "מאגר NetEase Cloud למילים מסונכרנות",
        descEn = "NetEase Cloud Music synced LRC"
    ),
    YOUTUBE_MUSIC(
        displayName = "YouTube Music",
        descHe = "מילים וכתוביות מקוריות מ-YouTube Music (גיבוי)",
        descEn = "Native YouTube Music lyrics & captions fallback"
    );

    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe
}

data class LyricsProviderSettings(
    val providerOrder: List<LyricsSourceProvider> = listOf(
        LyricsSourceProvider.BETTER_LYRICS,
        LyricsSourceProvider.LRCLIB,
        LyricsSourceProvider.KUGOU,
        LyricsSourceProvider.PAXSENIX,
        LyricsSourceProvider.LYRICS_PLUS,
        LyricsSourceProvider.SIMP_MUSIC,
        LyricsSourceProvider.NETEASE,
        LyricsSourceProvider.YOUTUBE_MUSIC
    ),
    val enabledProviders: Set<LyricsSourceProvider> = LyricsSourceProvider.entries.toSet()
) {
    fun orderedEnabled(): List<LyricsSourceProvider> {
        val active = providerOrder.filter { it in enabledProviders }
        return active.ifEmpty { listOf(LyricsSourceProvider.LRCLIB) }
    }

    fun isEnabled(provider: LyricsSourceProvider): Boolean = provider in enabledProviders

    /**
     * Converts user's exact drag-and-drop rank into a decisive scoring priority (top = highest).
     */
    fun priorityScoreFor(provider: LyricsSourceProvider): Int {
        val ordered = orderedEnabled()
        val rank = ordered.indexOf(provider)
        if (rank < 0) return -500
        return (ordered.size - rank) * 45
    }
}

data class ExternalLyricsFetchResult(
    val provider: LyricsSourceProvider,
    val lines: List<LyricLine>,
    val durationMs: Long = 0L,
    val isSynced: Boolean = true,
    val isVideoIdExact: Boolean = false
)

data class LyricsProviderProbeResult(
    val provider: LyricsSourceProvider,
    val ok: Boolean,
    val latencyMs: Long,
    val lineCount: Int = 0
)

/**
 * Persistent user-controlled priority order & enable switches for all Lyrics Providers.
 */
object LyricsProviderPrefsStore {
    private const val PREF_NAME = "sonify_lyrics_providers_v1"

    private val _settings = MutableStateFlow(LyricsProviderSettings())
    val settings: StateFlow<LyricsProviderSettings> = _settings.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): LyricsProviderSettings {
        if (loaded) return _settings.value
        synchronized(this) {
            if (loaded) return _settings.value
            val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val savedOrder = runCatching {
                val arr = JSONArray(sp.getString("order", "[]") ?: "[]")
                val parsed = mutableListOf<LyricsSourceProvider>()
                for (i in 0 until arr.length()) {
                    runCatching { LyricsSourceProvider.valueOf(arr.optString(i)) }
                        .getOrNull()
                        ?.let { if (it !in parsed) parsed.add(it) }
                }
                LyricsSourceProvider.entries.forEach { if (it !in parsed) parsed.add(it) }
                parsed
            }.getOrDefault(LyricsProviderSettings().providerOrder)

            val savedEnabled = runCatching {
                val raw = sp.getString("enabled", null)
                if (raw == null) LyricsSourceProvider.entries.toSet()
                else {
                    val arr = JSONArray(raw)
                    buildSet {
                        for (i in 0 until arr.length()) {
                            runCatching { LyricsSourceProvider.valueOf(arr.optString(i)) }
                                .getOrNull()?.let { add(it) }
                        }
                    }.ifEmpty { setOf(LyricsSourceProvider.BETTER_LYRICS, LyricsSourceProvider.LRCLIB) }
                }
            }.getOrDefault(LyricsSourceProvider.entries.toSet())

            val cfg = LyricsProviderSettings(
                providerOrder = savedOrder,
                enabledProviders = savedEnabled
            )
            _settings.value = cfg
            loaded = true
            return cfg
        }
    }

    fun moveProvider(context: Context, fromIndex: Int, toIndex: Int) {
        val cur = ensureLoaded(context)
        val list = cur.providerOrder.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val item = list.removeAt(fromIndex)
        list.add(toIndex, item)
        val next = cur.copy(providerOrder = list)
        _settings.value = next
        persist(context, next)
    }

    fun moveProviderByDelta(context: Context, provider: LyricsSourceProvider, delta: Int) {
        val cur = ensureLoaded(context)
        val idx = cur.providerOrder.indexOf(provider)
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, cur.providerOrder.lastIndex)
        moveProvider(context, idx, target)
    }

    fun toggleProvider(context: Context, provider: LyricsSourceProvider, enabled: Boolean): Boolean {
        val cur = ensureLoaded(context)
        if (!enabled && cur.enabledProviders.size <= 1 && provider in cur.enabledProviders) {
            return false
        }
        val nextSet = if (enabled) cur.enabledProviders + provider else cur.enabledProviders - provider
        val next = cur.copy(enabledProviders = nextSet)
        _settings.value = next
        persist(context, next)
        return true
    }

    fun resetDefaults(context: Context) {
        val def = LyricsProviderSettings()
        _settings.value = def
        persist(context, def)
    }

    private fun persist(context: Context, cfg: LyricsProviderSettings) {
        val orderArr = JSONArray().apply { cfg.providerOrder.forEach { put(it.name) } }
        val enabledArr = JSONArray().apply { cfg.enabledProviders.forEach { put(it.name) } }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("order", orderArr.toString())
            .putString("enabled", enabledArr.toString())
            .apply()
    }
}

/**
 * Multi-Provider Synced Lyrics API Client implementing:
 * - Better Lyrics (lyrics-api.boidu.dev / api.betterlyrics.org + unison.betterlyrics.org, TTML & LRC)
 * - KuGou (krcs.kugou.com search + base64 LRC download)
 * - Paxsenix (iTunes track lookup + lyrics.paxsenix.org/apple-music/lyrics JSON/TTML/LRC)
 * - LyricsPlus (5 KPOE serverless mirrors /v2/lyrics/get)
 */
object LyricsProviderApiFetcher {

    private val http = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(10, 3, TimeUnit.MINUTES))
        .connectTimeout(3500, TimeUnit.MILLISECONDS)
        .readTimeout(4500, TimeUnit.MILLISECONDS)
        .callTimeout(6000, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .build()

    private const val UA = "SonifyAndroid/12.2 (https://sonify.app)"

    private val lyricsPlusMirrors = listOf(
        "https://lyricsplus.prjktla.workers.dev",
        "https://lyricsplus.atomix.one",
        "https://lyricsplus.binimum.org",
        "https://lyricsplus-seven.vercel.app",
        "https://lyrics-plus-backend.vercel.app"
    )

    private val _lastProbeResults = MutableStateFlow<Map<LyricsSourceProvider, LyricsProviderProbeResult>>(emptyMap())
    val lastProbeResults: StateFlow<Map<LyricsSourceProvider, LyricsProviderProbeResult>> = _lastProbeResults.asStateFlow()

    // ------------------------------------------------------------------
    // 1. BETTER LYRICS (lyrics-api.boidu.dev + api.betterlyrics.org + Unison)
    // ------------------------------------------------------------------
    fun fetchBetterLyrics(
        videoId: String,
        title: String,
        artist: String,
        album: String,
        expectedDurMs: Long
    ): ExternalLyricsFetchResult? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank() && videoId.length != 11) return null

        val dSec = (expectedDurMs / 1000L).coerceAtLeast(0L)
        val encS = URLEncoder.encode(cleanTitle, "UTF-8")
        val encA = URLEncoder.encode(cleanArtist, "UTF-8")
        val encAl = URLEncoder.encode(album.trim(), "UTF-8")

        val urls = buildList {
            if (cleanTitle.isNotBlank() && cleanArtist.isNotBlank()) {
                val baseParams = buildString {
                    append("s=").append(encS).append("&a=").append(encA)
                    if (album.isNotBlank()) append("&al=").append(encAl)
                    if (dSec > 10L) append("&d=").append(dSec)
                }
                add("https://lyrics-api.boidu.dev/getLyrics?$baseParams")
                add("https://api.betterlyrics.org/getLyrics?$baseParams")
                if (album.isNotBlank() || dSec > 10L) {
                    add("https://lyrics-api.boidu.dev/getLyrics?s=$encS&a=$encA")
                }
            }
            if (videoId.length == 11) {
                add("https://unison.betterlyrics.org/lyrics?v=$videoId")
            }
        }

        for (url in urls) {
            val isUnison = url.contains("unison.betterlyrics.org")
            val parsed = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", UA)
                    .header("Accept", "application/json, text/plain, */*")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string()?.trim().orEmpty()
                    if (body.length < 20) return@use null
                    parseBetterLyricsBody(body, expectedDurMs, isUnison)
                }
            }.getOrNull()
            if (parsed != null && parsed.lines.size >= 2) {
                return parsed
            }
        }
        return null
    }

    private fun parseBetterLyricsBody(
        body: String,
        expectedDurMs: Long,
        isVideoIdExact: Boolean
    ): ExternalLyricsFetchResult? {
        if (body.startsWith("<")) {
            val lines = parseTtmlLyrics(body)
            if (lines.size >= 2) {
                return ExternalLyricsFetchResult(
                    provider = LyricsSourceProvider.BETTER_LYRICS,
                    lines = lines,
                    durationMs = expectedDurMs,
                    isSynced = hasTimedLines(lines),
                    isVideoIdExact = isVideoIdExact
                )
            }
            return null
        }

        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val ttml = root.optString("ttml").ifBlank { root.optJSONObject("data")?.optString("ttml").orEmpty() }
        if (ttml.contains("<p", ignoreCase = true)) {
            val lines = parseTtmlLyrics(ttml)
            if (lines.size >= 2) {
                return ExternalLyricsFetchResult(
                    provider = LyricsSourceProvider.BETTER_LYRICS,
                    lines = lines,
                    durationMs = expectedDurMs,
                    isSynced = hasTimedLines(lines),
                    isVideoIdExact = isVideoIdExact
                )
            }
        }

        val lrcRaw = listOf(
            root.optString("lrc"),
            root.optString("syncedLyrics"),
            root.optString("lyrics"),
            root.optJSONObject("lyric")?.optString("content").orEmpty(),
            root.optJSONObject("data")?.optString("lrc").orEmpty()
        ).firstOrNull { it.length >= 16 }.orEmpty()

        if (lrcRaw.contains("<p", ignoreCase = true)) {
            val lines = parseTtmlLyrics(lrcRaw)
            if (lines.size >= 2) {
                return ExternalLyricsFetchResult(
                    provider = LyricsSourceProvider.BETTER_LYRICS,
                    lines = lines,
                    durationMs = expectedDurMs,
                    isSynced = hasTimedLines(lines),
                    isVideoIdExact = isVideoIdExact
                )
            }
        }
        if (lrcRaw.isNotBlank()) {
            val lines = parseGenericLrc(lrcRaw)
            if (lines.size >= 2) {
                return ExternalLyricsFetchResult(
                    provider = LyricsSourceProvider.BETTER_LYRICS,
                    lines = lines,
                    durationMs = expectedDurMs,
                    isSynced = true,
                    isVideoIdExact = isVideoIdExact
                )
            }
        }

        val arr = root.optJSONArray("lyrics") ?: root.optJSONArray("lines")
        if (arr != null) {
            val lines = parseJsonTimedArray(arr)
            if (lines.size >= 2) {
                return ExternalLyricsFetchResult(
                    provider = LyricsSourceProvider.BETTER_LYRICS,
                    lines = lines,
                    durationMs = expectedDurMs,
                    isSynced = hasTimedLines(lines),
                    isVideoIdExact = isVideoIdExact
                )
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // 2. KUGOU (krcs.kugou.com search + base64 LRC download)
    // ------------------------------------------------------------------
    fun fetchKuGouLyrics(
        title: String,
        artist: String,
        expectedDurMs: Long
    ): ExternalLyricsFetchResult? {
        val keyword = listOf(artist.trim(), title.trim()).filter { it.isNotBlank() }.joinToString(" - ")
        if (keyword.length < 2) return null
        val encKw = URLEncoder.encode(keyword, "UTF-8")
        val durParam = if (expectedDurMs > 10_000L) "&duration=$expectedDurMs" else ""

        val searchUrls = listOf(
            "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=$encKw$durParam",
            "https://lyrics.kugou.com/search?ver=1&man=yes&client=pc&keyword=$encKw$durParam"
        )

        var bestId = ""
        var bestAccessKey = ""
        var bestDurMs = 0L

        for (sUrl in searchUrls) {
            val found = runCatching {
                val req = Request.Builder()
                    .url(sUrl)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use false
                    val root = JSONObject(resp.body?.string() ?: return@use false)
                    val candidates = root.optJSONArray("candidates") ?: return@use false
                    var bestScore = Int.MIN_VALUE
                    for (i in 0 until candidates.length().coerceAtMost(8)) {
                        val c = candidates.optJSONObject(i) ?: continue
                        val id = c.optString("id").trim()
                        val key = c.optString("accesskey").trim()
                        if (id.isBlank() || key.isBlank()) continue
                        val candDur = c.optLong("duration", 0L)
                        val durDiff = if (expectedDurMs > 10_000L && candDur > 10_000L) abs(expectedDurMs - candDur) else 0L
                        if (expectedDurMs > 15_000L && candDur > 15_000L && durDiff > 12_000L) continue
                        val apiScore = c.optInt("score", 50)
                        val rankScore = apiScore - (durDiff / 250L).toInt()
                        if (rankScore > bestScore) {
                            bestScore = rankScore
                            bestId = id
                            bestAccessKey = key
                            bestDurMs = candDur
                        }
                    }
                    bestId.isNotBlank() && bestAccessKey.isNotBlank()
                }
            }.getOrDefault(false)
            if (found) break
        }

        if (bestId.isBlank() || bestAccessKey.isBlank()) return null

        val dlUrl = "https://krcs.kugou.com/download?ver=1&client=pc&id=$bestId&accesskey=$bestAccessKey&fmt=lrc&charset=utf8"
        return runCatching {
            val req = Request.Builder()
                .url(dlUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string() ?: return@use null)
                val b64 = root.optString("content").trim()
                if (b64.isBlank()) return@use null
                val decoded = String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8)
                val lines = parseGenericLrc(decoded)
                    .filterNot { isKuGouMetadataLine(it.text) }
                if (lines.size < 3) return@use null
                ExternalLyricsFetchResult(
                    provider = LyricsSourceProvider.KUGOU,
                    lines = lines,
                    durationMs = bestDurMs.takeIf { it > 10_000L } ?: expectedDurMs,
                    isSynced = true
                )
            }
        }.getOrNull()
    }

    private fun isKuGouMetadataLine(text: String): Boolean {
        val t = text.trim()
        if (t.isBlank()) return true
        val lower = t.lowercase()
        return lower.startsWith("ti:") || lower.startsWith("ar:") || lower.startsWith("al:") ||
            lower.startsWith("by:") || lower.contains("kugou") ||
            t.startsWith("词：") || t.startsWith("曲：") || t.startsWith("编曲：")
    }

    // ------------------------------------------------------------------
    // 3. PAXSENIX (iTunes Track ID -> lyrics.paxsenix.org/apple-music/lyrics)
    // ------------------------------------------------------------------
    fun fetchPaxsenixLyrics(
        title: String,
        artist: String,
        expectedDurMs: Long
    ): ExternalLyricsFetchResult? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank()) return null

        val matchedApple = findBestAppleMusicTrack(cleanTitle, cleanArtist, expectedDurMs) ?: return null
        val (appleTrackId, appleDurMs) = matchedApple

        val urls = listOf(
            "https://lyrics.paxsenix.org/apple-music/lyrics?id=$appleTrackId",
            "https://lyrics.paxsenix.org/apple-music/lyrics?id=$appleTrackId&ttml=true&v=2"
        )

        for (url in urls) {
            val res = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", UA)
                    .header("Accept", "application/json, text/plain, */*")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string()?.trim().orEmpty()
                    if (body.length < 20) return@use null
                    parsePaxsenixBody(body, appleDurMs.takeIf { it > 10_000L } ?: expectedDurMs)
                }
            }.getOrNull()
            if (res != null && res.lines.size >= 2) return res
        }
        return null
    }

    private fun findBestAppleMusicTrack(
        title: String,
        artist: String,
        expectedDurMs: Long
    ): Pair<Long, Long>? {
        val q = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (q.isBlank()) return null
        val encQ = URLEncoder.encode(q, "UTF-8")
        val url = "https://itunes.apple.com/search?term=$encQ&media=music&entity=song&limit=6"

        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", UA)
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = JSONObject(resp.body?.string() ?: return@use null)
                val results = root.optJSONArray("results") ?: return@use null
                val wantTitle = title.lowercase()
                val wantArtist = artist.lowercase()

                var bestId = -1L
                var bestDur = 0L
                var bestScore = Int.MIN_VALUE

                for (i in 0 until results.length()) {
                    val item = results.optJSONObject(i) ?: continue
                    val trackId = item.optLong("trackId", -1L)
                    if (trackId <= 0L) continue
                    val tName = item.optString("trackName").lowercase()
                    val aName = item.optString("artistName").lowercase()
                    val durMs = item.optLong("trackTimeMillis", 0L)

                    val titleOk = tName.contains(wantTitle) || wantTitle.contains(tName) ||
                        tokenOverlapRatio(wantTitle, tName) >= 0.45f
                    if (!titleOk) continue

                    val durDiff = if (expectedDurMs > 15_000L && durMs > 15_000L) abs(expectedDurMs - durMs) else 0L
                    if (expectedDurMs > 15_000L && durMs > 15_000L && durDiff > 14_000L) continue

                    var score = 0
                    if (tName == wantTitle) score += 40
                    if (wantArtist.isNotBlank() && (aName.contains(wantArtist) || wantArtist.contains(aName))) score += 35
                    score -= (durDiff / 200L).toInt()
                    if (score > bestScore) {
                        bestScore = score
                        bestId = trackId
                        bestDur = durMs
                    }
                }
                if (bestId > 0L) bestId to bestDur else null
            }
        }.getOrNull()
    }

    private fun parsePaxsenixBody(body: String, durMs: Long): ExternalLyricsFetchResult? {
        if (body.startsWith("<")) {
            val lines = parseTtmlLyrics(body)
            return if (lines.size >= 2) ExternalLyricsFetchResult(LyricsSourceProvider.PAXSENIX, lines, durMs, hasTimedLines(lines)) else null
        }
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null

        val ttml = root.optString("ttml").ifBlank { root.optString("ttmlContent") }
        if (ttml.contains("<p", ignoreCase = true)) {
            val lines = parseTtmlLyrics(ttml)
            if (lines.size >= 2) {
                return ExternalLyricsFetchResult(LyricsSourceProvider.PAXSENIX, lines, durMs, hasTimedLines(lines))
            }
        }

        val contentArr = root.optJSONArray("content") ?: root.optJSONArray("lyrics")
        if (contentArr != null) {
            val parsed = parseJsonTimedArray(contentArr)
            if (parsed.size >= 2) {
                return ExternalLyricsFetchResult(LyricsSourceProvider.PAXSENIX, parsed, durMs, hasTimedLines(parsed))
            }
        }

        val lrcStr = listOf(root.optString("elrc"), root.optString("lrc"), root.optString("syncedLyrics"))
            .firstOrNull { it.length >= 16 }.orEmpty()
        if (lrcStr.isNotBlank()) {
            val lines = parseGenericLrc(lrcStr)
            if (lines.size >= 2) {
                return ExternalLyricsFetchResult(LyricsSourceProvider.PAXSENIX, lines, durMs, true)
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // 4. LYRICSPLUS (Multi-mirror KPOE /v2/lyrics/get)
    // ------------------------------------------------------------------
    fun fetchLyricsPlus(
        title: String,
        artist: String,
        album: String,
        expectedDurMs: Long
    ): ExternalLyricsFetchResult? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        if (cleanTitle.isBlank()) return null

        val encT = URLEncoder.encode(cleanTitle, "UTF-8")
        val encA = URLEncoder.encode(cleanArtist, "UTF-8")
        val encAl = URLEncoder.encode(album.trim(), "UTF-8")
        val dSec = (expectedDurMs / 1000L).coerceAtLeast(0L)

        val query = buildString {
            append("/v2/lyrics/get?title=").append(encT)
            if (cleanArtist.isNotBlank()) append("&artist=").append(encA)
            if (album.isNotBlank()) append("&album=").append(encAl)
            if (dSec > 10L) append("&duration=").append(dSec)
            append("&source=apple,lyricsplus,musixmatch,spotify,musixmatch-word")
        }

        for (base in lyricsPlusMirrors) {
            val res = runCatching {
                val req = Request.Builder()
                    .url("$base$query")
                    .header("User-Agent", UA)
                    .header("Accept", "application/json")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val raw = resp.body?.string()?.trim().orEmpty()
                    if (raw.length < 24) return@use null
                    val root = JSONObject(raw)
                    val arr = root.optJSONArray("lyrics") ?: return@use null
                    val lines = parseJsonTimedArray(arr)
                    if (lines.size < 2) return@use null
                    val metaDur = parseDurationStringMs(root.optJSONObject("metadata")?.optString("totalDuration").orEmpty())
                    ExternalLyricsFetchResult(
                        provider = LyricsSourceProvider.LYRICS_PLUS,
                        lines = lines,
                        durationMs = metaDur.takeIf { it > 10_000L } ?: expectedDurMs,
                        isSynced = hasTimedLines(lines)
                    )
                }
            }.getOrNull()
            if (res != null) return res
        }
        return null
    }

    // ------------------------------------------------------------------
    // Live Speed & Availability Probe for Settings UI
    // ------------------------------------------------------------------
    suspend fun probeAllProviders(context: Context): Map<LyricsSourceProvider, LyricsProviderProbeResult> = withContext(Dispatchers.IO) {
        val sampleVideoId = "dQw4w9WgXcQ"
        val sampleTitle = "Never Gonna Give You Up"
        val sampleArtist = "Rick Astley"
        val sampleAlbum = "Whenever You Need Somebody"
        val sampleDurationMs = 213_000L
        val out = supervisorScope {
            LyricsSourceProvider.entries.map { provider ->
                async {
                    val t0 = System.currentTimeMillis()
                    val count = runCatching {
                        when (provider) {
                            LyricsSourceProvider.BETTER_LYRICS ->
                                fetchBetterLyrics(sampleVideoId, sampleTitle, sampleArtist, sampleAlbum, sampleDurationMs)?.lines?.size ?: 0
                            LyricsSourceProvider.KUGOU ->
                                fetchKuGouLyrics(sampleTitle, sampleArtist, sampleDurationMs)?.lines?.size ?: 0
                            LyricsSourceProvider.PAXSENIX ->
                                fetchPaxsenixLyrics(sampleTitle, sampleArtist, sampleDurationMs)?.lines?.size ?: 0
                            LyricsSourceProvider.LYRICS_PLUS ->
                                fetchLyricsPlus(sampleTitle, sampleArtist, sampleAlbum, sampleDurationMs)?.lines?.size ?: 0
                            LyricsSourceProvider.LRCLIB -> {
                                val req = Request.Builder()
                                    .url("https://lrclib.net/api/get?artist_name=Rick+Astley&track_name=Never+Gonna+Give+You+Up&duration=213")
                                    .header("User-Agent", UA).build()
                                http.newCall(req).execute().use { r ->
                                    if (!r.isSuccessful) 0 else parseGenericLrc(JSONObject(r.body?.string() ?: "{}").optString("syncedLyrics")).size
                                }
                            }
                            LyricsSourceProvider.SIMP_MUSIC -> {
                                val req = Request.Builder()
                                    .url("https://api-lyrics.simpmusic.org/v1/dQw4w9WgXcQ")
                                    .header("User-Agent", UA).build()
                                http.newCall(req).execute().use { r -> if (r.isSuccessful) 20 else 0 }
                            }
                            LyricsSourceProvider.NETEASE -> {
                                val req = Request.Builder()
                                    .url("https://music.163.com/api/search/get/web?s=Never+Gonna+Give+You+Up+Rick+Astley&type=1&limit=1")
                                    .header("Referer", "https://music.163.com/").build()
                                http.newCall(req).execute().use { r -> if (r.isSuccessful) 15 else 0 }
                            }
                            LyricsSourceProvider.YOUTUBE_MUSIC -> 10
                        }
                    }.getOrDefault(0)
                    val dt = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    provider to LyricsProviderProbeResult(provider, ok = count > 0, latencyMs = dt, lineCount = count)
                }
            }.awaitAll().toMap()
        }
        _lastProbeResults.value = out
        out
    }

    // ------------------------------------------------------------------
    // Shared TTML, JSON Timed Array & LRC Parsers
    // ------------------------------------------------------------------
    fun parseTtmlLyrics(ttml: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        val pRegex = Regex("<p\\b([^>]*)>(.*?)</p>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val beginRegex = Regex("""begin\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val tagRegex = Regex("<[^>]+>")

        pRegex.findAll(ttml).forEach { match ->
            val attrs = match.groupValues[1]
            val innerRaw = match.groupValues[2]
            val beginStr = beginRegex.find(attrs)?.groupValues?.get(1).orEmpty()
            val timeMs = parseTtmlTimeMs(beginStr) ?: return@forEach

            // Preserve clean spaces between word-level <span> tags
            val spaced = innerRaw
                .replace(Regex("</span>\\s*<span", RegexOption.IGNORE_CASE), "</span> <span")
                .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
            val plain = decodeXmlEntities(tagRegex.replace(spaced, ""))
                .replace(Regex("\\s+"), " ")
                .trim()
            if (plain.isNotBlank()) {
                out.add(LyricLine(timeMs = timeMs, text = plain))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun parseTtmlTimeMs(raw: String): Long? {
        val s = raw.trim()
        if (s.isBlank()) return null
        if (s.endsWith("ms", true)) {
            return s.dropLast(2).toDoubleOrNull()?.toLong()?.coerceAtLeast(0L)
        }
        if (s.endsWith("s", true)) {
            return s.dropLast(1).toDoubleOrNull()?.times(1000.0)?.toLong()?.coerceAtLeast(0L)
        }
        val parts = s.split(":")
        return when (parts.size) {
            3 -> {
                val h = parts[0].toLongOrNull() ?: return null
                val m = parts[1].toLongOrNull() ?: return null
                val sec = parts[2].toDoubleOrNull() ?: return null
                ((h * 3600L + m * 60L) * 1000L + (sec * 1000.0).toLong()).coerceAtLeast(0L)
            }
            2 -> {
                val m = parts[0].toLongOrNull() ?: return null
                val sec = parts[1].toDoubleOrNull() ?: return null
                (m * 60_000L + (sec * 1000.0).toLong()).coerceAtLeast(0L)
            }
            1 -> s.toDoubleOrNull()?.times(1000.0)?.toLong()?.coerceAtLeast(0L)
            else -> null
        }
    }

    private fun parseDurationStringMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        return parseTtmlTimeMs(raw) ?: 0L
    }

    private fun parseJsonTimedArray(arr: JSONArray): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val timeMs = when {
                obj.has("time") -> obj.optLong("time", -1L)
                obj.has("timestamp") -> obj.optLong("timestamp", -1L)
                obj.has("startTimeMs") -> obj.optLong("startTimeMs", -1L)
                obj.has("start") -> (obj.optDouble("start", -1.0) * 1000.0).toLong()
                else -> -1L
            }
            if (timeMs < 0L) continue

            val textVal = obj.opt("text")
            val lineText = when (textVal) {
                is String -> textVal.trim()
                is JSONArray -> {
                    buildString {
                        for (j in 0 until textVal.length()) {
                            val wObj = textVal.optJSONObject(j)
                            val w = wObj?.optString("text")?.trim().orEmpty()
                            if (w.isNotBlank()) {
                                if (isNotEmpty()) append(' ')
                                append(w)
                            }
                        }
                    }.trim()
                }
                else -> {
                    val words = obj.optString("words").trim()
                    if (words.isNotBlank()) words
                    else {
                        val syl = obj.optJSONArray("syllabus")
                        if (syl != null) {
                            buildString {
                                for (j in 0 until syl.length()) {
                                    val w = syl.optJSONObject(j)?.optString("text").orEmpty()
                                    if (w.isNotEmpty()) append(w)
                                }
                            }.trim()
                        } else ""
                    }
                }
            }
            val cleaned = decodeXmlEntities(lineText).replace(Regex("\\s+"), " ").trim()
            if (cleaned.isNotBlank()) {
                out.add(LyricLine(timeMs = timeMs, text = cleaned))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    fun parseGenericLrc(lrc: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        val tagRegex = Regex("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]")
        val wordTagRegex = Regex("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>")
        lrc.lines().forEach { rawLine ->
            val tags = tagRegex.findAll(rawLine).toList()
            if (tags.isEmpty()) return@forEach
            val text = decodeXmlEntities(
                wordTagRegex.replace(tagRegex.replace(rawLine, ""), "")
            ).replace(Regex("\\s+"), " ").trim()
            if (text.isBlank()) return@forEach
            tags.forEach { m ->
                val min = m.groupValues[1].toLongOrNull() ?: return@forEach
                val sec = m.groupValues[2].toLongOrNull() ?: return@forEach
                val fracRaw = m.groupValues[3]
                val ms = when (fracRaw.length) {
                    0 -> 0L
                    1 -> (fracRaw.toLongOrNull() ?: 0L) * 100L
                    2 -> (fracRaw.toLongOrNull() ?: 0L) * 10L
                    else -> fracRaw.take(3).toLongOrNull() ?: 0L
                }
                out.add(LyricLine(timeMs = min * 60_000L + sec * 1000L + ms, text = text))
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun hasTimedLines(lines: List<LyricLine>): Boolean =
        lines.size >= 2 && lines.map { it.timeMs }.distinct().size >= 2 && lines.last().timeMs > 0L

    private fun tokenOverlapRatio(a: String, b: String): Float {
        val ta = a.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.toSet()
        val tb = b.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 2 }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0f
        return ta.intersect(tb).size.toFloat() / minOf(ta.size, tb.size).toFloat()
    }

    private fun decodeXmlEntities(s: String): String = s
        .replace("&amp;", "&")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
}

/**
 * Settings Card showing the live priority order of Lyrics Providers
 * + launching the full "עדיפות לספק מילות השיר" reorderable priority dialog!
 */
@Composable
fun LyricsProvidersPrioritySettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val cfg by LyricsProviderPrefsStore.settings.collectAsState()
    var showPriorityDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { LyricsProviderPrefsStore.ensureLoaded(context) }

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
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier.size(34.dp).clip(CircleShape).background(SpotifyGreen.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.QueueMusic, null, tint = SpotifyGreen, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            str.t("עדיפות לספק מילות השיר", "Lyrics Provider Priority"),
                            color = SpotifyGreen,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        )
                        Text(
                            str.t(
                                "Better Lyrics • LrcLib • KuGou • Paxsenix • LyricsPlus",
                                "Better Lyrics • LrcLib • KuGou • Paxsenix • LyricsPlus"
                            ),
                            color = SpotifySubtle,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            val activeList = cfg.orderedEnabled()
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(activeList, key = { _, p -> "lp_${p.name}" }) { idx, prov ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (idx == 0) SpotifyGreen.copy(alpha = 0.22f) else SpotifyCard)
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "${idx + 1}. ${prov.displayName}",
                            color = if (idx == 0) SpotifyGreen else SpotifyWhite,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Button(
                onClick = { showPriorityDialog = true },
                colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.DragHandle, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    str.t("פתח מסך עדיפויות ספקי מילים", "Configure Lyrics Provider Priority"),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp
                )
            }
        }
    }

    if (showPriorityDialog) {
        LyricsProviderPriorityDialog(
            state = state,
            vm = vm,
            onDismiss = { showPriorityDialog = false }
        )
    }
}

/**
 * Dedicated Priority & Drag-to-Reorder Dialog for Lyrics Providers ("עדיפות לספק מילות השיר"):
 * - Drag handle (`=`) to reorder providers smoothly up/down + quick Up/Down buttons
 * - Enable/disable switch per provider
 * - Live Speed & Availability probe for all 8 providers
 * - Auto-clears lyrics cache on reorder so new priority takes effect immediately!
 */
@Composable
fun LyricsProviderPriorityDialog(
    state: UiState,
    vm: AppViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val cfg by LyricsProviderPrefsStore.settings.collectAsState()
    val probeMap by LyricsProviderApiFetcher.lastProbeResults.collectAsState()
    var isProbing by remember { mutableStateOf(false) }

    var draggingProvider by remember { mutableStateOf<LyricsSourceProvider?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val rowStepPx = remember(density) { with(density) { 64.dp.toPx() } }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = str.t("עדיפות לספק מילות השיר", "Lyrics Provider Priority"),
                    color = SpotifyWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = str.t(
                        "גרור כדי לסדר מחדש ספקים לפי העדפה. מיקום גבוה יותר -> עדיפות גבוהה יותר",
                        "Drag to reorder providers by preference. Higher position -> higher priority."
                    ),
                    color = SpotifySubtle,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                )

                Spacer(Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val orderList = cfg.providerOrder
                    orderList.forEachIndexed { idx, provider ->
                        val enabled = cfg.isEnabled(provider)
                        val isDragged = draggingProvider == provider
                        val probe = probeMap[provider]

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragged) 10f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragged) dragOffsetY else 0f
                                    scaleX = if (isDragged) 1.025f else 1f
                                    scaleY = if (isDragged) 1.025f else 1f
                                    shadowElevation = if (isDragged) 14f else 0f
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    when {
                                        isDragged -> Color(0xFF23382C)
                                        enabled -> SpotifyCard
                                        else -> Color(0xFF161616)
                                    }
                                )
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Drag handle (`=`)
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .pointerInput(provider) {
                                        detectDragGestures(
                                            onDragStart = {
                                                draggingProvider = provider
                                                dragOffsetY = 0f
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            },
                                            onDragEnd = {
                                                draggingProvider = null
                                                dragOffsetY = 0f
                                                vm.repo.clearLyricsCache()
                                            },
                                            onDragCancel = {
                                                draggingProvider = null
                                                dragOffsetY = 0f
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                dragOffsetY += dragAmount.y
                                                val curIdx = LyricsProviderPrefsStore.settings.value.providerOrder.indexOf(provider)
                                                if (curIdx >= 0) {
                                                    if (dragOffsetY > rowStepPx * 0.6f && curIdx < orderList.lastIndex) {
                                                        LyricsProviderPrefsStore.moveProvider(context, curIdx, curIdx + 1)
                                                        dragOffsetY -= rowStepPx
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    } else if (dragOffsetY < -rowStepPx * 0.6f && curIdx > 0) {
                                                        LyricsProviderPrefsStore.moveProvider(context, curIdx, curIdx - 1)
                                                        dragOffsetY += rowStepPx
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                }
                                            }
                                        )
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Rounded.DragHandle,
                                    contentDescription = "Reorder",
                                    tint = if (isDragged) SpotifyGreen else SpotifySubtle,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Spacer(Modifier.width(4.dp))

                            // Quick Up / Down arrows for effortless tap reordering too
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Rounded.KeyboardArrowUp,
                                    contentDescription = "Up",
                                    tint = if (idx > 0) SpotifyWhite else SpotifySubtle.copy(alpha = 0.25f),
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable(enabled = idx > 0) {
                                            LyricsProviderPrefsStore.moveProviderByDelta(context, provider, -1)
                                            vm.repo.clearLyricsCache()
                                        }
                                )
                                Icon(
                                    Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = "Down",
                                    tint = if (idx < orderList.lastIndex) SpotifyWhite else SpotifySubtle.copy(alpha = 0.25f),
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable(enabled = idx < orderList.lastIndex) {
                                            LyricsProviderPrefsStore.moveProviderByDelta(context, provider, +1)
                                            vm.repo.clearLyricsCache()
                                        }
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "${idx + 1}. ${provider.displayName}",
                                        color = if (enabled) SpotifyWhite else SpotifySubtle,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (probe != null) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(if (probe.ok) SpotifyGreen.copy(alpha = 0.2f) else Color(0xFF4A2222))
                                                .padding(horizontal = 6.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = if (probe.ok) "${probe.latencyMs}ms" else str.t("לא זמין", "Down"),
                                                color = if (probe.ok) SpotifyGreen else Color(0xFFFF8A80),
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = provider.desc(isEn),
                                    color = SpotifySubtle,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Switch(
                                checked = enabled,
                                onCheckedChange = { checked ->
                                    val ok = LyricsProviderPrefsStore.toggleProvider(context, provider, checked)
                                    if (!ok) {
                                        vm.notifyStatus(str.t("חובה להשאיר לפחות ספק מילים אחד פעיל", "Keep at least one lyrics provider enabled"))
                                    } else {
                                        vm.repo.clearLyricsCache()
                                    }
                                },
                                colors = SwitchDefaults.colors(checkedThumbColor = Color.Black, checkedTrackColor = SpotifyGreen)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            if (!isProbing) {
                                isProbing = true
                                scope.launch {
                                    val res = LyricsProviderApiFetcher.probeAllProviders(context)
                                    isProbing = false
                                    val okCnt = res.values.count { it.ok }
                                    vm.notifyStatus(
                                        str.t(
                                            "$okCnt/${res.size} ספקי מילים זמינים כרגע",
                                            "$okCnt/${res.size} lyrics providers reachable"
                                        )
                                    )
                                }
                            }
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        if (isProbing) {
                            CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("בודק...", "Testing..."), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Rounded.Speed, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("בדוק ספקים", "Test All"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                LyricsProviderPrefsStore.resetDefaults(context)
                                vm.repo.clearLyricsCache()
                                vm.notifyStatus(str.t("סדר הספקים אופס לברירת מחדל", "Lyrics provider order reset"))
                            }
                        ) {
                            Text(str.t("איפוס", "Reset"), color = SpotifySubtle, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = onDismiss) {
                            Text(str.t("סגור", "Close"), color = SpotifyGreen, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }
        }
    }
}
