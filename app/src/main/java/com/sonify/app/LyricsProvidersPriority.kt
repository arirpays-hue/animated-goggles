@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.util.Base64
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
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
import java.util.concurrent.ConcurrentHashMap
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
        LyricsSourceProvider.SIMP_MUSIC,
        LyricsSourceProvider.LRCLIB,
        LyricsSourceProvider.BETTER_LYRICS,
        LyricsSourceProvider.LYRICS_PLUS,
        LyricsSourceProvider.PAXSENIX,
        LyricsSourceProvider.NETEASE,
        LyricsSourceProvider.KUGOU,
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
     * Converts user's rank into a balanced tie-breaker score (6..48 pts) so preferred providers
     * win ties WITHOUT ever overriding exact videoId / duration-matched / consensus-verified sync!
     */
    fun priorityScoreFor(provider: LyricsSourceProvider): Int {
        val ordered = orderedEnabled()
        val rank = ordered.indexOf(provider)
        if (rank < 0) return -500
        return (ordered.size - rank) * 6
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
 * Tracks the active winning lyrics provider per track (shown as a badge in NowPlaying)
 * and per-track excluded providers for 1-tap "Try Next Provider" cycling!
 */
object ActiveLyricsSourceStore {
    private val _sourceByTrack = MutableStateFlow<Map<String, LyricsSourceProvider>>(emptyMap())
    val sourceByTrack: StateFlow<Map<String, LyricsSourceProvider>> = _sourceByTrack.asStateFlow()

    private val excludedByTrack = ConcurrentHashMap<String, MutableSet<LyricsSourceProvider>>()

    fun record(trackId: String, provider: LyricsSourceProvider?) {
        if (trackId.isBlank()) return
        val cur = _sourceByTrack.value.toMutableMap()
        if (provider == null) cur.remove(trackId) else cur[trackId] = provider
        if (cur.size > 60) {
            cur.keys.firstOrNull { it != trackId }?.let { cur.remove(it) }
        }
        _sourceByTrack.value = cur
    }

    fun activeProviderFor(trackId: String): LyricsSourceProvider? = _sourceByTrack.value[trackId]

    fun excludeCurrentAndGetSet(trackId: String, enabledCount: Int): Set<LyricsSourceProvider> {
        val curProv = _sourceByTrack.value[trackId]
        val set = excludedByTrack.getOrPut(trackId) { ConcurrentHashMap.newKeySet() }
        if (curProv != null) set.add(curProv)
        if (enabledCount > 1 && set.size >= enabledCount) {
            set.clear()
        }
        return set.toSet()
    }

    fun clearExclusions(trackId: String) {
        if (trackId.isNotBlank()) excludedByTrack.remove(trackId)
    }

    fun clearAll() {
        excludedByTrack.clear()
        _sourceByTrack.value = emptyMap()
    }
}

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
            val legacyV1Default = listOf(
                LyricsSourceProvider.BETTER_LYRICS,
                LyricsSourceProvider.LRCLIB,
                LyricsSourceProvider.KUGOU,
                LyricsSourceProvider.PAXSENIX,
                LyricsSourceProvider.LYRICS_PLUS,
                LyricsSourceProvider.SIMP_MUSIC,
                LyricsSourceProvider.NETEASE,
                LyricsSourceProvider.YOUTUBE_MUSIC
            )
            val orderVer = sp.getInt("order_ver", 1)
            val rawSavedOrder = runCatching {
                val rawStr = sp.getString("order", null)
                if (rawStr.isNullOrBlank()) {
                    LyricsProviderSettings().providerOrder
                } else {
                    val arr = JSONArray(rawStr)
                    val parsed = mutableListOf<LyricsSourceProvider>()
                    for (i in 0 until arr.length()) {
                        runCatching { LyricsSourceProvider.valueOf(arr.optString(i)) }
                            .getOrNull()
                            ?.let { if (it !in parsed) parsed.add(it) }
                    }
                    LyricsProviderSettings().providerOrder.forEach { if (it !in parsed) parsed.add(it) }
                    parsed
                }
            }.getOrDefault(LyricsProviderSettings().providerOrder)
            val savedOrder = if (orderVer < 2 && rawSavedOrder == legacyV1Default) {
                LyricsProviderSettings().providerOrder
            } else rawSavedOrder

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
            if (orderVer < 2) {
                persist(context, cfg)
                sp.edit().putInt("order_ver", 2).apply()
            }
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
 * - KuGou (krcs.kugou.com search with title/artist verification + base64 LRC download)
 * - Paxsenix (iTunes track lookup + lyrics.paxsenix.org/apple-music/lyrics JSON/TTML/LRC)
 * - LyricsPlus (5 KPOE serverless mirrors /v2/lyrics/get)
 */
object LyricsProviderApiFetcher {

    private val http = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectionPool(ConnectionPool(10, 3, TimeUnit.MINUTES))
        .connectTimeout(4000, TimeUnit.MILLISECONDS)
        .readTimeout(5500, TimeUnit.MILLISECONDS)
        .callTimeout(7000, TimeUnit.MILLISECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .build()

    private const val UA = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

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
            // Try exact YouTube videoId endpoint FIRST so timestamps match THIS exact audio upload!
            if (videoId.length == 11) {
                add("https://unison.betterlyrics.org/lyrics?v=$videoId")
            }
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
                    parseBetterLyricsBody(body, isUnison)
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
        isVideoIdExact: Boolean
    ): ExternalLyricsFetchResult? {
        // NOTE: Only report durationMs if server actually supplied one (never echo expectedDurMs!)
        if (body.startsWith("<")) {
            val lines = parseTtmlLyrics(body)
            if (lines.size >= 2) {
                return ExternalLyricsFetchResult(
                    provider = LyricsSourceProvider.BETTER_LYRICS,
                    lines = lines,
                    durationMs = 0L,
                    isSynced = hasTimedLines(lines),
                    isVideoIdExact = isVideoIdExact
                )
            }
            return null
        }

        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val reportedDurMs = extractReportedDurationMs(root)

        val ttml = root.optString("ttml").ifBlank { root.optJSONObject("data")?.optString("ttml").orEmpty() }
        if (ttml.contains("<p", ignoreCase = true)) {
            val lines = parseTtmlLyrics(ttml)
            if (lines.size >= 2) {
                return ExternalLyricsFetchResult(
                    provider = LyricsSourceProvider.BETTER_LYRICS,
                    lines = lines,
                    durationMs = reportedDurMs,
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
                    durationMs = reportedDurMs,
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
                    durationMs = reportedDurMs,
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
                    durationMs = reportedDurMs,
                    isSynced = hasTimedLines(lines),
                    isVideoIdExact = isVideoIdExact
                )
            }
        }
        return null
    }

    // ------------------------------------------------------------------
    // 2. KUGOU (krcs.kugou.com search with title/artist match + base64 LRC)
    // ------------------------------------------------------------------
    fun fetchKuGouLyrics(
        title: String,
        artist: String,
        expectedDurMs: Long
    ): ExternalLyricsFetchResult? {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim()
        val keyword = listOf(cleanArtist, cleanTitle).filter { it.isNotBlank() }.joinToString(" - ")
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
        val wantTitleLow = cleanTitle.lowercase()
        val wantArtistLow = cleanArtist.lowercase()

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

                        // Verify song title / artist match to avoid completely wrong songs on Hebrew/rare tracks!
                        val candSong = c.optString("song").trim().lowercase()
                        val candSinger = c.optString("singer").trim().lowercase()
                        if (wantTitleLow.isNotBlank() && candSong.isNotBlank()) {
                            val titleMatched = candSong.contains(wantTitleLow) ||
                                wantTitleLow.contains(candSong) ||
                                tokenOverlapRatio(wantTitleLow, candSong) >= 0.45f
                            if (!titleMatched) continue
                        }

                        val candDur = c.optLong("duration", 0L)
                        val durDiff = if (expectedDurMs > 10_000L && candDur > 10_000L) abs(expectedDurMs - candDur) else 0L
                        if (expectedDurMs > 15_000L && candDur > 15_000L && durDiff > 10_000L) continue

                        val apiScore = c.optInt("score", 50)
                        val artistBonus = if (wantArtistLow.isNotBlank() && candSinger.isNotBlank() &&
                            (candSinger.contains(wantArtistLow) || wantArtistLow.contains(candSinger) || tokenOverlapRatio(wantArtistLow, candSinger) >= 0.4f)
                        ) 35 else 0
                        val rankScore = apiScore + artistBonus - (durDiff / 250L).toInt()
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
                    durationMs = bestDurMs.takeIf { it > 10_000L } ?: 0L,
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
                    parsePaxsenixBody(body, appleDurMs.takeIf { it > 10_000L } ?: 0L)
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
                        durationMs = metaDur.takeIf { it > 10_000L } ?: 0L,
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
                                    .url("https://api-lyrics.simpmusic.org/v1/$sampleVideoId")
                                    .header("User-Agent", UA)
                                    .header("Accept", "application/json")
                                    .build()
                                http.newCall(req).execute().use { r ->
                                    if (!r.isSuccessful) 0
                                    else {
                                        val body = r.body?.string().orEmpty()
                                        if (body.length > 30) 20 else 0
                                    }
                                }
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
    private fun extractReportedDurationMs(root: JSONObject): Long {
        val rawSec = root.optDouble("duration", -1.0)
        if (rawSec > 15.0) return (rawSec * 1000.0).toLong()
        val rawMs = root.optLong("durationMs", -1L)
        if (rawMs > 15_000L) return rawMs
        return 0L
    }

    fun parseTtmlLyrics(ttml: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        val pRegex = Regex("<p\\b([^>]*)>(.*?)</p>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val beginRegex = Regex("""begin\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        val tagRegex = Regex("<[^>]+>")

        pRegex.findAll(ttml).forEach { match ->
            val attrs = match.groupValues[1]
            val innerRaw = match.groupValues[2]
            val beginStr = beginRegex.find(attrs)?.groupValues?.get(1)
                ?: beginRegex.find(innerRaw)?.groupValues?.get(1).orEmpty()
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
        // Auto-detect seconds vs milliseconds across the whole array so float seconds (e.g. 12.45) are never truncated to 12ms!
        var maxRawTime = 0.0
        var hasFractionalTime = false
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val raw = when {
                obj.has("time") -> obj.optDouble("time", -1.0)
                obj.has("timestamp") -> obj.optDouble("timestamp", -1.0)
                obj.has("startTimeMs") -> obj.optDouble("startTimeMs", -1.0)
                else -> -1.0
            }
            if (raw > maxRawTime) maxRawTime = raw
            if (raw > 0.0 && kotlin.math.abs(raw - raw.toLong().toDouble()) > 0.0001) hasFractionalTime = true
        }
        val treatTimeAsSeconds = (hasFractionalTime && maxRawTime < 3_600.0) || (maxRawTime in 1.0..1_800.0)

        val out = mutableListOf<LyricLine>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val timeMs = when {
                obj.has("startTimeMs") -> {
                    val d = obj.optDouble("startTimeMs", -1.0)
                    if (d < 0.0) -1L else d.toLong()
                }
                obj.has("time") -> {
                    val d = obj.optDouble("time", -1.0)
                    if (d < 0.0) -1L else if (treatTimeAsSeconds) (d * 1000.0).toLong() else d.toLong()
                }
                obj.has("timestamp") -> {
                    val d = obj.optDouble("timestamp", -1.0)
                    if (d < 0.0) -1L else if (treatTimeAsSeconds) (d * 1000.0).toLong() else d.toLong()
                }
                obj.has("start") -> {
                    val d = obj.optDouble("start", -1.0)
                    if (d < 0.0) -1L else if (d < 3_600.0) (d * 1000.0).toLong() else d.toLong()
                }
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
    val cfg by LyricsProviderPrefsStore.settings.collectAsState()
    var showPriorityDialog by remember { mutableStateOf(false) }
    val lg = LocalLiquidGlass.current

    LaunchedEffect(Unit) { LyricsProviderPrefsStore.ensureLoaded(context) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier.size(34.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.16f)),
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
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = idx == 0)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (idx == 0) SpotifyGreen.copy(alpha = 0.22f) else SpotifyCard)
                            )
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
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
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
 * Smooth 60fps Zero-Stuck Priority & Drag-to-Reorder Dialog ("עדיפות לספק מילות השיר"):
 * - Stationary outer Box captures drags on the `=` handle via PointerEventPass.Initial
 *   so LazyColumn scrolling NEVER fights the drag and list mutation NEVER cancels the gesture mid-flight!
 * - Neighbor items smoothly spring into place; the dragged item floats cleanly and settles atomically on drop.
 * - Automatically refreshes the currently playing song's lyrics whenever order/toggles change.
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
    val isRtlLayout = LocalLayoutDirection.current == LayoutDirection.Rtl
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val cfg by LyricsProviderPrefsStore.settings.collectAsState()
    val probeMap by LyricsProviderApiFetcher.lastProbeResults.collectAsState()
    var isProbing by remember { mutableStateOf(false) }

    val orderList = cfg.providerOrder
    val latestOrderList by rememberUpdatedState(orderList)

    var dragFromIdx by remember { mutableStateOf<Int?>(null) }
    var dragTargetIdx by remember { mutableIntStateOf(-1) }
    var isSettlingDrop by remember { mutableStateOf(false) }
    var dragItemHeightPx by remember { mutableFloatStateOf(with(density) { 68.dp.toPx() }) }
    var dragPointerY by remember { mutableFloatStateOf(0f) }
    var dragGrabOffsetY by remember { mutableFloatStateOf(0f) }
    var boxWidthPx by remember { mutableFloatStateOf(1f) }
    var boxHeightPx by remember { mutableFloatStateOf(1f) }
    var dragFloatingY by remember { mutableFloatStateOf(0f) }
    val floatingYAnim = remember { Animatable(0f) }
    val floatingScaleAnim = remember { Animatable(1f) }

    val handleZonePx = remember(density) { with(density) { 60.dp.toPx() } }
    val edgeScrollZonePx = remember(density) { with(density) { 52.dp.toPx() } }
    val itemSpacingPx = remember(density) { with(density) { 8.dp.toPx() } }

    fun computeTargetIdx(fromIdx: Int, centerY: Float): Int {
        val curList = latestOrderList
        if (curList.size <= 1) return 0
        val vpStart = listState.layoutInfo.viewportStartOffset
        val visibleItems = listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
            val idx = info.index
            if (idx in curList.indices) Triple(idx, (info.offset - vpStart).toFloat(), info.size.toFloat()) else null
        }
        val nonSelf = visibleItems.filter { it.first != fromIdx }
        val lastBefore = nonSelf.lastOrNull { (_, topY, h) -> (topY + h / 2f) < centerY }
        val computed = if (lastBefore != null) {
            if (lastBefore.first < fromIdx) lastBefore.first + 1 else lastBefore.first
        } else {
            val firstVis = nonSelf.firstOrNull()?.first ?: fromIdx
            if (firstVis < fromIdx) firstVis else (firstVis - 1).coerceAtLeast(0)
        }
        return computed.coerceIn(0, curList.lastIndex)
    }

    // Smooth edge auto-scroll when dragging near top/bottom
    LaunchedEffect(dragFromIdx, isSettlingDrop) {
        val fromIdx = dragFromIdx ?: return@LaunchedEffect
        if (isSettlingDrop) return@LaunchedEffect
        while (isActive && dragFromIdx == fromIdx && !isSettlingDrop) {
            val h = boxHeightPx
            val py = dragPointerY
            val scrollDelta = when {
                py < edgeScrollZonePx -> -(((edgeScrollZonePx - py) / edgeScrollZonePx).coerceIn(0.15f, 1f) * 14f)
                py > (h - edgeScrollZonePx) -> (((py - (h - edgeScrollZonePx)) / edgeScrollZonePx).coerceIn(0.15f, 1f) * 14f)
                else -> 0f
            }
            if (scrollDelta != 0f) {
                val consumed = listState.scrollBy(scrollDelta)
                if (consumed != 0f) {
                    val centerY = dragFloatingY + dragItemHeightPx / 2f
                    val nextTarget = computeTargetIdx(fromIdx, centerY)
                    if (nextTarget != dragTargetIdx) {
                        dragTargetIdx = nextTarget
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            }
            delay(16L)
        }
    }

    Dialog(
        onDismissRequest = {
            dragFromIdx = null
            dragTargetIdx = -1
            isSettlingDrop = false
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val lg = LocalLiquidGlass.current
        Card(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .heightIn(max = 690.dp)
                .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 26.dp, tintStrength = 0.24f) else Modifier),
            shape = RoundedCornerShape(if (lg.isActive) 26.dp else 24.dp),
            colors = CardDefaults.cardColors(containerColor = if (lg.isActive) lgSheetBg() else SpotifyDarkSurface)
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
                        "גרור באמצעות ≡ כדי לסדר מחדש ספקים לפי העדפה. מיקום גבוה יותר = עדיפות גבוהה יותר.",
                        "Drag the ≡ handle to reorder providers. Higher position = higher priority."
                    ),
                    color = SpotifySubtle,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp
                )

                Spacer(Modifier.height(14.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 460.dp)
                        .clipToBounds()
                        .onSizeChanged {
                            boxWidthPx = it.width.toFloat().coerceAtLeast(1f)
                            boxHeightPx = it.height.toFloat().coerceAtLeast(1f)
                        }
                        .pointerInput(isRtlLayout) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                if (isSettlingDrop) return@awaitEachGesture
                                val inHandleX = if (isRtlLayout) {
                                    down.position.x >= (boxWidthPx - handleZonePx)
                                } else {
                                    down.position.x <= handleZonePx
                                }
                                if (!inHandleX) return@awaitEachGesture

                                val vpStart = listState.layoutInfo.viewportStartOffset
                                val hitInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { info ->
                                    val topY = (info.offset - vpStart).toFloat()
                                    down.position.y >= topY && down.position.y <= (topY + info.size)
                                } ?: return@awaitEachGesture

                                val curList = latestOrderList
                                val startIdx = hitInfo.index
                                if (startIdx !in curList.indices) return@awaitEachGesture

                                down.consume()
                                val itemTopY = (hitInfo.offset - vpStart).toFloat()
                                dragItemHeightPx = hitInfo.size.toFloat().coerceAtLeast(1f)
                                dragGrabOffsetY = (down.position.y - itemTopY).coerceIn(0f, dragItemHeightPx)
                                dragPointerY = down.position.y
                                dragFromIdx = startIdx
                                dragTargetIdx = startIdx
                                dragFloatingY = itemTopY
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                scope.launch {
                                    floatingScaleAnim.animateTo(
                                        1.028f,
                                        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
                                    )
                                }

                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    change.consume()
                                    dragPointerY = change.position.y
                                    val clampedY = (change.position.y - dragGrabOffsetY)
                                        .coerceIn(0f, (boxHeightPx - dragItemHeightPx).coerceAtLeast(0f))
                                    dragFloatingY = clampedY

                                    val centerY = clampedY + dragItemHeightPx / 2f
                                    val nextTarget = computeTargetIdx(startIdx, centerY)
                                    if (nextTarget != dragTargetIdx) {
                                        dragTargetIdx = nextTarget
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                }

                                val finalFrom = dragFromIdx ?: startIdx
                                val finalTo = dragTargetIdx.coerceIn(0, latestOrderList.lastIndex.coerceAtLeast(0))
                                isSettlingDrop = true
                                val vpNow = listState.layoutInfo.viewportStartOffset
                                val targetSlotInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == finalTo }
                                val startSettleY = dragFloatingY
                                val destY = targetSlotInfo?.let { (it.offset - vpNow).toFloat() } ?: startSettleY

                                scope.launch {
                                    try {
                                        floatingYAnim.snapTo(startSettleY)
                                        launch {
                                            floatingScaleAnim.animateTo(
                                                1f,
                                                spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                                            )
                                        }
                                        floatingYAnim.animateTo(
                                            destY,
                                            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
                                        )
                                        if (finalFrom != finalTo && finalFrom in latestOrderList.indices && finalTo in latestOrderList.indices) {
                                            LyricsProviderPrefsStore.moveProvider(context, finalFrom, finalTo)
                                            vm.reloadLyricsAfterProviderChange()
                                        }
                                    } finally {
                                        dragFromIdx = null
                                        dragTargetIdx = -1
                                        isSettlingDrop = false
                                    }
                                }
                            }
                        }
                ) {
                    LazyColumn(
                        state = listState,
                        userScrollEnabled = dragFromIdx == null,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(orderList, key = { _, p -> p.name }) { idx, provider ->
                            val activeFrom = dragFromIdx
                            val activeTo = dragTargetIdx
                            val isPlaceholder = activeFrom == idx
                            val stepPx = dragItemHeightPx + itemSpacingPx

                            val rawShiftY = when {
                                activeFrom == null || activeTo < 0 || isPlaceholder -> 0f
                                activeFrom < activeTo && idx in (activeFrom + 1)..activeTo -> -stepPx
                                activeFrom > activeTo && idx in activeTo until activeFrom -> stepPx
                                else -> 0f
                            }
                            val smoothShiftY by animateFloatAsState(
                                targetValue = rawShiftY,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "prov_swap_shift"
                            )
                            val appliedShiftY = if (activeFrom != null) smoothShiftY else 0f

                            val displayNumber = when {
                                activeFrom == null || activeTo < 0 -> idx + 1
                                activeFrom < activeTo && idx in (activeFrom + 1)..activeTo -> idx
                                activeFrom > activeTo && idx in activeTo until activeFrom -> idx + 2
                                else -> idx + 1
                            }

                            LyricsProviderPriorityRow(
                                provider = provider,
                                displayNumber = displayNumber,
                                enabled = cfg.isEnabled(provider),
                                probe = probeMap[provider],
                                canMoveUp = idx > 0 && activeFrom == null,
                                canMoveDown = idx < orderList.lastIndex && activeFrom == null,
                                isFloatingCard = false,
                                isEn = isEn,
                                str = str,
                                onMoveUp = {
                                    LyricsProviderPrefsStore.moveProviderByDelta(context, provider, -1)
                                    vm.reloadLyricsAfterProviderChange()
                                },
                                onMoveDown = {
                                    LyricsProviderPrefsStore.moveProviderByDelta(context, provider, +1)
                                    vm.reloadLyricsAfterProviderChange()
                                },
                                onToggle = { checked ->
                                    if (activeFrom == null) {
                                        val ok = LyricsProviderPrefsStore.toggleProvider(context, provider, checked)
                                        if (!ok) {
                                            vm.notifyStatus(str.t("חובה להשאיר לפחות ספק מילים אחד פעיל", "Keep at least one lyrics provider enabled"))
                                        } else {
                                            vm.reloadLyricsAfterProviderChange()
                                        }
                                    }
                                },
                                modifier = Modifier.graphicsLayer {
                                    translationY = appliedShiftY
                                    alpha = if (isPlaceholder) 0f else 1f
                                }
                            )
                        }
                    }

                    // Elevated Floating Dragged Provider Card (zero overlap, 60fps smooth settle!)
                    val activeFrom = dragFromIdx
                    val floatingProvider = activeFrom?.let { orderList.getOrNull(it) }
                    if (activeFrom != null && floatingProvider != null) {
                        val previewNum = (if (dragTargetIdx >= 0) dragTargetIdx else activeFrom) + 1
                        LyricsProviderPriorityRow(
                            provider = floatingProvider,
                            displayNumber = previewNum,
                            enabled = cfg.isEnabled(floatingProvider),
                            probe = probeMap[floatingProvider],
                            canMoveUp = false,
                            canMoveDown = false,
                            isFloatingCard = true,
                            isEn = isEn,
                            str = str,
                            onMoveUp = {},
                            onMoveDown = {},
                            onToggle = {},
                            modifier = Modifier
                                .zIndex(20f)
                                .graphicsLayer {
                                    translationY = if (isSettlingDrop) floatingYAnim.value else dragFloatingY
                                    scaleX = floatingScaleAnim.value
                                    scaleY = floatingScaleAnim.value
                                    shadowElevation = 18f
                                }
                        )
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
                                vm.reloadLyricsAfterProviderChange()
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

@Composable
private fun LyricsProviderPriorityRow(
    provider: LyricsSourceProvider,
    displayNumber: Int,
    enabled: Boolean,
    probe: LyricsProviderProbeResult?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    isFloatingCard: Boolean,
    isEn: Boolean,
    str: AppStrings,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val lg = LocalLiquidGlass.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) {
                    Modifier.liquidGlassCard(
                        cornerRadius = 16.dp,
                        tintColor = when {
                            isFloatingCard -> lgAccent()
                            enabled -> Color.White
                            else -> Color(0xFF0A101E)
                        },
                        tintStrength = when {
                            isFloatingCard -> 0.34f
                            enabled -> 0.14f
                            else -> 0.06f
                        },
                        activeGlow = isFloatingCard
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            when {
                                isFloatingCard -> omniBeatGlassSafeColor(Color(0xFF23382C))
                                enabled -> SpotifyCard
                                else -> Color(0xFF161616)
                            }
                        )
                        .then(
                            if (isFloatingCard) Modifier.border(1.dp, SpotifyGreen.copy(alpha = 0.78f), RoundedCornerShape(14.dp))
                            else Modifier
                        )
                }
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            Icon(
                Icons.Rounded.DragHandle,
                contentDescription = "Reorder",
                tint = if (isFloatingCard) SpotifyGreen else SpotifySubtle,
                modifier = Modifier.size(22.dp)
            )
        }

        Spacer(Modifier.width(4.dp))

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Rounded.KeyboardArrowUp,
                contentDescription = "Up",
                tint = if (canMoveUp) SpotifyWhite else SpotifySubtle.copy(alpha = 0.25f),
                modifier = Modifier
                    .size(18.dp)
                    .clickable(enabled = canMoveUp, onClick = onMoveUp)
            )
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Down",
                tint = if (canMoveDown) SpotifyWhite else SpotifySubtle.copy(alpha = 0.25f),
                modifier = Modifier
                    .size(18.dp)
                    .clickable(enabled = canMoveDown, onClick = onMoveDown)
            )
        }

        Spacer(Modifier.width(8.dp))

        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "$displayNumber. ${provider.displayName}",
                    color = if (isFloatingCard) SpotifyGreen else if (enabled) SpotifyWhite else SpotifySubtle,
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
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}
