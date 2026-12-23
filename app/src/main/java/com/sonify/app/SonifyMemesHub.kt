package com.sonify.app

import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class MemeSoundItem(
    val id: String,
    val title: String,
    val audioUrl: String,
    val accentColorHex: Long = 0xFFFF5722L,
    val sourceName: String = "MyInstants",
    val categoryTag: String = "Memes",
    val pageUrl: String = ""
)

enum class MemeFilterTab(
    val key: String,
    val labelHe: String,
    val labelEn: String
) {
    TOP_MEMES("top_memes", "ממים מובילים", "Top Memes"),
    TRENDING("trending", "טרנדים", "Trending"),
    RECENT("recent", "חדשים", "Newest"),
    ISRAELI("israeli", "בישראל", "Israel"),
    REACTIONS("reactions", "תגובות ואפקטים", "Reactions & SFX"),
    GAMING_ANIME("gaming_anime", "גיימינג ואנימה", "Gaming & Anime"),
    VIRAL("viral", "ויראלי", "Viral")
}

/**
 * Multi-Source Live Meme Soundboard Engine for Sonify:
 * Streams real meme audio buttons directly from well-known meme soundboard sources:
 * 1) MyInstants (myinstants.com/en/categories/memes/us/, /index/us/, /index/il/, /recent/, /search/)
 * 2) Voicemod Tuna Public Soundboard API (tuna-api.voicemod.net)
 */
object SonifyMemesHub {

    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(16, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val feedCache = ConcurrentHashMap<String, Pair<List<MemeSoundItem>, Long>>()

    val quickSearchChipsHe: List<String> = listOf(
        "Vine Boom", "Bruh", "Metal Pipe", "Rizz", "Fart", "Emotional Damage", "GTA", "Anime", "ישראל", "צחוק"
    )

    val quickSearchChipsEn: List<String> = listOf(
        "Vine Boom", "Bruh", "Metal Pipe", "Rizz", "Fart", "Emotional Damage", "GTA", "Anime", "Discord", "Sigma"
    )

    private val neonFallbackPalette: List<Long> = listOf(
        0xFFFF4D6DL, 0xFF00D2FFL, 0xFFF59E0BL, 0xFFA855F7L,
        0xFF10B981L, 0xFFEC4899L, 0xFF3B82F6L, 0xFFEF4444L
    )

    private val curatedFallbackMemes: List<MemeSoundItem> = listOf(
        MemeSoundItem("mi_vine_boom", "Vine Boom", "https://www.myinstants.com/media/sounds/vine-boom.mp3", 0xFFEF4444L, "MyInstants", "Memes"),
        MemeSoundItem("mi_bruh", "Bruh Sound Effect", "https://www.myinstants.com/media/sounds/movie_1.mp3", 0xFF3B82F6L, "MyInstants", "Memes"),
        MemeSoundItem("mi_metal_pipe", "Metal Pipe Falling", "https://www.myinstants.com/media/sounds/metal-pipe-clang.mp3", 0xFF00D2FFL, "MyInstants", "Memes"),
        MemeSoundItem("mi_emotional", "Emotional Damage", "https://www.myinstants.com/media/sounds/emotional-damage-meme.mp3", 0xFFEC4899L, "MyInstants", "Memes"),
        MemeSoundItem("mi_rizz", "Rizz Sound Effect", "https://www.myinstants.com/media/sounds/rizz-sound-effect.mp3", 0xFFA855F7L, "MyInstants", "Viral"),
        MemeSoundItem("mi_gta_pass", "GTA Mission Passed", "https://www.myinstants.com/media/sounds/gta-san-andreas-mission-passed.mp3", 0xFFF59E0BL, "MyInstants", "Gaming"),
        MemeSoundItem("mi_sad_violin", "Sad Violin Meme", "https://www.myinstants.com/media/sounds/tf_nemesis.mp3", 0xFF8B5CF6L, "MyInstants", "Memes"),
        MemeSoundItem("mi_badumtss", "Ba Dum Tss!", "https://www.myinstants.com/media/sounds/badumtss.swf.mp3", 0xFF10B981L, "MyInstants", "Reactions"),
        MemeSoundItem("mi_wrong_buzzer", "Wrong Answer Buzzer", "https://www.myinstants.com/media/sounds/wrong-answer-sound-effect.mp3", 0xFFEF4444L, "MyInstants", "Reactions"),
        MemeSoundItem("mi_windows_xp", "Windows XP Shutdown", "https://www.myinstants.com/media/sounds/windows-xp-shutdown.mp3", 0xFF06B6D4L, "MyInstants", "Memes"),
        MemeSoundItem("mi_discord", "Discord Notification", "https://www.myinstants.com/media/sounds/discord-notification.mp3", 0xFF6366F1L, "MyInstants", "Gaming"),
        MemeSoundItem("mi_taco_bell", "Taco Bell Bong", "https://www.myinstants.com/media/sounds/taco-bell-bong-sfx.mp3", 0xFFF97316L, "MyInstants", "Memes")
    )

    fun isMemesCategory(category: BrowseCategory): Boolean {
        val en = category.titleEn.trim().lowercase(Locale.ROOT)
        val he = category.title.trim()
        return en == "memes" ||
            en.contains("meme") ||
            he == "ממים" ||
            he.contains("ממים")
    }

    fun clearCache() {
        feedCache.clear()
    }

    suspend fun fetchMemesFeed(
        filter: MemeFilterTab,
        page: Int = 1,
        offlineMode: Boolean = false,
        forceRefresh: Boolean = false
    ): List<MemeSoundItem> = withContext(Dispatchers.IO) {
        if (offlineMode) return@withContext emptyList()
        val cacheKey = "${filter.key}_p$page"
        if (!forceRefresh) {
            feedCache[cacheKey]
                ?.takeIf { (System.currentTimeMillis() - it.second) < 12L * 60_000L }
                ?.first
                ?.let { return@withContext it }
        }

        val myInstantsUrls: List<Pair<String, String>> = when (filter) {
            MemeFilterTab.TOP_MEMES -> listOf(
                "https://www.myinstants.com/en/categories/memes/us/?page=$page" to "MyInstants Memes"
            )
            MemeFilterTab.TRENDING -> listOf(
                "https://www.myinstants.com/en/index/us/?page=$page" to "MyInstants Trending"
            )
            MemeFilterTab.RECENT -> listOf(
                "https://www.myinstants.com/en/recent/?page=$page" to "MyInstants New"
            )
            MemeFilterTab.ISRAELI -> listOf(
                "https://www.myinstants.com/en/index/il/?page=$page" to "MyInstants IL",
                "https://www.myinstants.com/en/categories/memes/il/?page=$page" to "MyInstants IL"
            )
            MemeFilterTab.REACTIONS -> listOf(
                "https://www.myinstants.com/en/categories/reactions/us/?page=$page" to "MyInstants Reactions",
                "https://www.myinstants.com/en/categories/sound%20effects/us/?page=$page" to "MyInstants SFX"
            )
            MemeFilterTab.GAMING_ANIME -> listOf(
                "https://www.myinstants.com/en/categories/games/us/?page=$page" to "MyInstants Games",
                "https://www.myinstants.com/en/categories/anime%20%26%20manga/us/?page=$page" to "MyInstants Anime"
            )
            MemeFilterTab.VIRAL -> listOf(
                "https://www.myinstants.com/en/categories/viral/us/?page=$page" to "MyInstants Viral",
                "https://www.myinstants.com/en/categories/tiktok/us/?page=$page" to "MyInstants TikTok"
            )
        }

        // Avoid querying literal "meme" on Voicemod Tuna (which returns spammy uploads literally titled "Meme"!)
        val tunaQuery: String? = when (filter) {
            MemeFilterTab.TOP_MEMES -> when (page % 3) {
                1 -> "vine boom"
                2 -> "bruh"
                else -> "emotional damage"
            }
            MemeFilterTab.TRENDING -> if (page % 2 == 1) "rizz" else "metal pipe"
            MemeFilterTab.RECENT -> if (page % 2 == 1) "cartoon" else "scream"
            MemeFilterTab.ISRAELI -> null
            MemeFilterTab.REACTIONS -> if (page % 2 == 1) "applause" else "bruh"
            MemeFilterTab.GAMING_ANIME -> if (page % 2 == 1) "gta" else "anime"
            MemeFilterTab.VIRAL -> if (page % 2 == 1) "sigma" else "oh no"
        }

        val (miItems, tunaItems) = coroutineScope {
            val miJob = async {
                val out = mutableListOf<MemeSoundItem>()
                for ((url, srcLabel) in myInstantsUrls) {
                    val parsed = runCatching { fetchMyInstantsPage(url, srcLabel, filter.labelEn) }.getOrDefault(emptyList())
                    out.addAll(parsed)
                    if (out.size >= 28) break
                }
                out
            }
            val tunaJob = async {
                if (tunaQuery != null && page <= 4) {
                    runCatching { fetchTunaMemeSounds(tunaQuery, page = page, limit = 20, tag = filter.labelEn) }
                        .getOrDefault(emptyList())
                        .take(10)
                } else emptyList()
            }
            miJob.await() to tunaJob.await()
        }

        val merged = buildList {
            // Keep MyInstants prominent and weave Voicemod Tuna gems cleanly
            val maxLen = maxOf(miItems.size, tunaItems.size)
            for (i in 0 until maxLen) {
                miItems.getOrNull(i)?.let(::add)
                if (i % 3 == 2) tunaItems.getOrNull(i / 3)?.let(::add)
            }
            if (miItems.isEmpty()) addAll(tunaItems)
        }
            .distinctBy { it.audioUrl.lowercase(Locale.ROOT) }
            .distinctBy { it.title.lowercase(Locale.ROOT).trim() }

        val finalResult = if (merged.isNotEmpty()) {
            merged
        } else if (page == 1) {
            curatedFallbackMemes
        } else {
            emptyList()
        }

        if (finalResult.isNotEmpty()) {
            feedCache[cacheKey] = finalResult to System.currentTimeMillis()
        }
        finalResult
    }

    suspend fun searchMemes(
        rawQuery: String,
        page: Int = 1,
        offlineMode: Boolean = false
    ): List<MemeSoundItem> = withContext(Dispatchers.IO) {
        val q = rawQuery.trim()
        if (q.isBlank() || offlineMode) return@withContext emptyList()

        val enc = URLEncoder.encode(q, "UTF-8")
        val miUrl = "https://www.myinstants.com/en/search/?name=$enc&page=$page"

        val (miResults, tunaResults) = coroutineScope {
            val j1 = async {
                runCatching { fetchMyInstantsPage(miUrl, "MyInstants", "Search") }.getOrDefault(emptyList())
            }
            val j2 = async {
                runCatching { fetchTunaMemeSounds(q, page = page, limit = 12, tag = "Search") }.getOrDefault(emptyList())
            }
            j1.await() to j2.await()
        }

        (miResults + tunaResults)
            .distinctBy { it.audioUrl.lowercase(Locale.ROOT) }
            .distinctBy { "${it.title.lowercase(Locale.ROOT)}_${it.sourceName}" }
    }

    private fun fetchMyInstantsPage(url: String, sourceLabel: String, categoryTag: String): List<MemeSoundItem> {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", CHROME_UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "en-US,en;q=0.9,he;q=0.8")
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val html = resp.body?.string().orEmpty()
            if (html.length < 200) return emptyList()
            parseMyInstantsHtml(html, sourceLabel, categoryTag)
        }
    }

    internal fun parseMyInstantsHtml(
        html: String,
        sourceLabel: String = "MyInstants",
        categoryTag: String = "Memes"
    ): List<MemeSoundItem> {
        val out = mutableListOf<MemeSoundItem>()
        val seenUrls = HashSet<String>()

        // Split by each `<div class="instant"` card so audio URL, button color, and title stay strictly matched!
        val cardSplitRegex = Regex("<div\\s+class=[\"']instant\\b[^>]*>", RegexOption.IGNORE_CASE)
        val chunks = cardSplitRegex.split(html).drop(1)

        val playRegex = Regex("play\\(\\s*['\"]([^'\"]+\\.(?:mp3|ogg|wav|m4a))['\"]", RegexOption.IGNORE_CASE)
        val linkTitleRegex = Regex(
            "<a[^>]*class=[\"'][^\"']*instant-link[^\"']*[\"'][^>]*href=[\"']([^\"']*)[\"'][^>]*>(.*?)</a>|" +
                "<a[^>]*href=[\"']([^\"']*)[\"'][^>]*class=[\"'][^\"']*instant-link[^\"']*[\"'][^>]*>(.*?)</a>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        val colorRegex = Regex("background-color\\s*:\\s*#([0-9a-fA-F]{6})", RegexOption.IGNORE_CASE)

        for (chunk in chunks) {
            val cardHtml = chunk.take(2600)
            val playMatch = playRegex.find(cardHtml) ?: continue
            val rawPath = playMatch.groupValues[1].trim()
            val fullAudioUrl = when {
                rawPath.startsWith("http", ignoreCase = true) -> rawPath
                rawPath.startsWith("//") -> "https:$rawPath"
                rawPath.startsWith("/") -> "https://www.myinstants.com$rawPath"
                else -> "https://www.myinstants.com/$rawPath"
            }
            if (!seenUrls.add(fullAudioUrl.lowercase(Locale.ROOT))) continue

            val linkMatch = linkTitleRegex.find(cardHtml)
            val rawHref = (linkMatch?.groupValues?.get(1)?.ifBlank { linkMatch.groupValues[3] }).orEmpty().trim()
            val rawTitleHtml = (linkMatch?.groupValues?.get(2)?.ifBlank { linkMatch.groupValues[4] }).orEmpty()

            val linkTitle = decodeMemeHtmlEntities(
                rawTitleHtml.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()
            )
            val slugFallback = rawPath.substringAfterLast('/')
                .substringBeforeLast('.')
                .replace('-', ' ')
                .replace('_', ' ')
                .replace(Regex("\\s+"), " ")
                .trim()
            val decodedTitle = when {
                linkTitle.isNotBlank() && !isGenericPlaceholderMemeTitle(linkTitle) -> linkTitle
                slugFallback.isNotBlank() && !isGenericPlaceholderMemeTitle(slugFallback) -> slugFallback
                else -> ""
            }
            if (decodedTitle.isBlank()) continue

            val hexMatch = colorRegex.find(cardHtml)?.groupValues?.get(1)
            val colorLong = hexMatch?.toLongOrNull(16)?.let { 0xFF000000L or it }
                ?: neonFallbackPalette[abs(fullAudioUrl.hashCode()) % neonFallbackPalette.size]

            val fullPageUrl = when {
                rawHref.startsWith("http", ignoreCase = true) -> rawHref
                rawHref.startsWith("/") -> "https://www.myinstants.com$rawHref"
                else -> ""
            }

            val id = "mi_${abs(fullAudioUrl.hashCode())}"
            out.add(
                MemeSoundItem(
                    id = id,
                    title = decodedTitle,
                    audioUrl = fullAudioUrl,
                    accentColorHex = colorLong,
                    sourceName = sourceLabel,
                    categoryTag = categoryTag,
                    pageUrl = fullPageUrl
                )
            )
        }
        return out
    }

    private fun fetchTunaMemeSounds(
        query: String,
        page: Int,
        limit: Int,
        tag: String
    ): List<MemeSoundItem> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://tuna-api.voicemod.net/v1/sounds/search?search=$enc&size=$limit&page=$page"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", CHROME_UA)
            .header("Accept", "application/json")
            .header("Origin", "https://tuna.voicemod.net")
            .header("Referer", "https://tuna.voicemod.net/")
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val bodyStr = resp.body?.string().orEmpty()
            if (!bodyStr.trim().startsWith("{") && !bodyStr.trim().startsWith("[")) return emptyList()
            val itemsArr: JSONArray = if (bodyStr.trim().startsWith("[")) {
                JSONArray(bodyStr)
            } else {
                val root = JSONObject(bodyStr)
                root.optJSONArray("items")
                    ?: root.optJSONArray("sounds")
                    ?: root.optJSONArray("data")
                    ?: return emptyList()
            }
            buildList {
                for (i in 0 until itemsArr.length()) {
                    val o = itemsArr.optJSONObject(i) ?: continue
                    val rawName = decodeMemeHtmlEntities(
                        o.optString("name").ifBlank { o.optString("title") }.trim()
                    )
                    val rawDesc = decodeMemeHtmlEntities(o.optString("description").trim())
                    val name = when {
                        rawName.isNotBlank() && !isGenericPlaceholderMemeTitle(rawName) -> rawName
                        rawDesc.length in 3..42 && !isGenericPlaceholderMemeTitle(rawDesc) -> rawDesc
                        else -> ""
                    }
                    val audioUrl = o.optString("oggPath").ifBlank { o.optString("mp3Path") }
                        .ifBlank { o.optString("path") }
                        .ifBlank { o.optString("audioUrl") }
                        .trim()
                    if (name.isBlank() || !audioUrl.startsWith("http")) continue
                    val rawId = o.optString("id").ifBlank { "${abs(audioUrl.hashCode())}" }
                    val col = neonFallbackPalette[abs(rawId.hashCode()) % neonFallbackPalette.size]
                    add(
                        MemeSoundItem(
                            id = "tuna_$rawId",
                            title = name,
                            audioUrl = audioUrl,
                            accentColorHex = col,
                            sourceName = "Voicemod Tuna",
                            categoryTag = tag,
                            pageUrl = "https://tuna.voicemod.net/sound/$rawId"
                        )
                    )
                }
            }
        }
    }

    private val genericMemeTitles = setOf(
        "meme", "memes", "mame", "mames", "mem", "mems",
        "sound", "sounds", "audio", "sfx", "effect", "effects",
        "funny", "funnysound", "funnymeme", "funnymemes", "viral", "viralmeme",
        "new", "test", "untitled", "clip", "button", "instant",
        "memebutton", "memesound", "memesoundeffect", "soundeffect",
        "מם", "ממים", "סאונד", "אפקט", "מצחיק"
    )

    internal fun isGenericPlaceholderMemeTitle(title: String): Boolean {
        val norm = title.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z\\u0590-\\u05FF]"), "")
            .trim()
        if (norm.length < 2) return true
        return norm in genericMemeTitles
    }

    private val memeNamedEntities = mapOf(
        "quot" to "\"",
        "apos" to "'",
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "nbsp" to " ",
        "ndash" to "–",
        "mdash" to "—",
        "hellip" to "...",
        "lsquo" to "'",
        "rsquo" to "'",
        "ldquo" to "\"",
        "rdquo" to "\"",
        "laquo" to "\"",
        "raquo" to "\"",
        "middot" to "·",
        "bull" to "•"
    )
    private val memeNamedEntityRegex = Regex("&([a-zA-Z]{2,12});")
    private val memeDecEntityRegex = Regex("&#(\\d{1,7});?")
    private val memeHexEntityRegex = Regex("&#[xX]([0-9a-fA-F]{1,6});?")

    private fun decodeMemeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        var text = input
        repeat(2) {
            val prev = text
            text = memeNamedEntityRegex.replace(text) { m ->
                memeNamedEntities[m.groupValues[1].lowercase(Locale.ROOT)] ?: m.value
            }
            text = memeDecEntityRegex.replace(text) { m ->
                val cp = m.groupValues[1].toIntOrNull() ?: return@replace ""
                codePointToMemeChar(cp)
            }
            text = memeHexEntityRegex.replace(text) { m ->
                val cp = m.groupValues[1].toIntOrNull(16) ?: return@replace ""
                codePointToMemeChar(cp)
            }
            if (text == prev) return@repeat
        }
        return text
    }

    private fun codePointToMemeChar(cp: Int): String = when (cp) {
        0x00A0, 0x2002, 0x2003, 0x2009 -> " "
        0x2026 -> "..."
        0x2018, 0x2019, 0x201A -> "'"
        0x201C, 0x201D, 0x201E -> "\""
        0x2013 -> "–"
        0x2014 -> "—"
        0x00AD, 0x200B, 0x200C, 0x200D, 0x200E, 0x200F, 0xFEFF -> ""
        in 32..0x10FFFF -> runCatching { String(Character.toChars(cp)) }.getOrDefault("")
        else -> ""
    }
}

// =========================================================================
// PERSISTENT FAVORITE MEMES STORE
// =========================================================================
object MemesFavoritesStore {
    private const val PREF_NAME = "sonify_memes_favorites_v1"
    private const val KEY_FAVS = "favorite_memes_json"

    private val _favorites = MutableStateFlow<List<MemeSoundItem>>(emptyList())
    val favorites: StateFlow<List<MemeSoundItem>> = _favorites.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): List<MemeSoundItem> {
        if (loaded) return _favorites.value
        synchronized(this) {
            if (loaded) return _favorites.value
            val raw = context.applicationContext
                .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_FAVS, "[]") ?: "[]"
            val parsed = runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id").trim()
                        val title = o.optString("title").trim()
                        val url = o.optString("audioUrl").trim()
                        if (id.isNotBlank() && title.isNotBlank() && url.isNotBlank()) {
                            add(
                                MemeSoundItem(
                                    id = id,
                                    title = title,
                                    audioUrl = url,
                                    accentColorHex = o.optLong("accentColorHex", 0xFFFF5722L),
                                    sourceName = o.optString("sourceName", "MyInstants"),
                                    categoryTag = o.optString("categoryTag", "Memes"),
                                    pageUrl = o.optString("pageUrl", "")
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
            _favorites.value = parsed
            loaded = true
            return parsed
        }
    }

    fun isFavorite(memeId: String): Boolean = _favorites.value.any { it.id == memeId }

    fun toggleFavorite(context: Context, item: MemeSoundItem): Boolean {
        val cur = ensureLoaded(context)
        val exists = cur.any { it.id == item.id || it.audioUrl.equals(item.audioUrl, ignoreCase = true) }
        val next = if (exists) {
            cur.filterNot { it.id == item.id || it.audioUrl.equals(item.audioUrl, ignoreCase = true) }
        } else {
            (listOf(item) + cur).take(250)
        }
        _favorites.value = next
        persist(context, next)
        return !exists
    }

    private fun persist(context: Context, list: List<MemeSoundItem>) {
        val arr = JSONArray()
        list.forEach { m ->
            arr.put(
                JSONObject().apply {
                    put("id", m.id)
                    put("title", m.title)
                    put("audioUrl", m.audioUrl)
                    put("accentColorHex", m.accentColorHex)
                    put("sourceName", m.sourceName)
                    put("categoryTag", m.categoryTag)
                    put("pageUrl", m.pageUrl)
                }
            )
        }
        context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FAVS, arr.toString())
            .apply()
    }
}

// =========================================================================
// INDEPENDENT MEME AUDIO PLAYER (NO FULL-SCREEN PLAYER) + DEVICE MP3 DOWNLOADER
// =========================================================================
object MemesAudioAndDownloadManager {
    private const val PREF_DOWNLOADS = "sonify_memes_downloaded_v1"
    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val _playingMemeId = MutableStateFlow<String?>(null)
    val playingMemeId: StateFlow<String?> = _playingMemeId.asStateFlow()

    private val _loadingMemeId = MutableStateFlow<String?>(null)
    val loadingMemeId: StateFlow<String?> = _loadingMemeId.asStateFlow()

    private val _downloadingIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadingIds: StateFlow<Set<String>> = _downloadingIds.asStateFlow()

    private val _downloadedIds = MutableStateFlow<Set<String>>(emptySet())
    val downloadedIds: StateFlow<Set<String>> = _downloadedIds.asStateFlow()

    // Maps meme.id -> saved MediaStore content:// URI (Android 10+) or absolute file path (Android 9-)
    private val downloadedLocations = ConcurrentHashMap<String, String>()

    private val playerLock = Any()
    @Volatile private var activePlayer: MediaPlayer? = null
    @Volatile private var activeRequestToken: Long = 0L
    @Volatile private var loadedDownloads = false

    fun ensureDownloadsLoaded(context: Context) {
        if (loadedDownloads) return
        val sp = context.applicationContext.getSharedPreferences(PREF_DOWNLOADS, Context.MODE_PRIVATE)
        val saved = sp.getStringSet("downloaded_ids", emptySet())?.toSet().orEmpty()
        val locRaw = sp.getString("downloaded_locations_json", "{}") ?: "{}"
        runCatching {
            val obj = JSONObject(locRaw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k).trim()
                if (k.isNotBlank() && v.isNotBlank()) downloadedLocations[k] = v
            }
        }
        _downloadedIds.value = saved
        loadedDownloads = true
    }

    private fun persistDownloadState(appCtx: Context, ids: Set<String>) {
        val locObj = JSONObject()
        downloadedLocations.forEach { (k, v) -> if (k in ids) locObj.put(k, v) }
        appCtx.getSharedPreferences(PREF_DOWNLOADS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet("downloaded_ids", ids)
            .putString("downloaded_locations_json", locObj.toString())
            .apply()
    }

    private fun cacheDir(context: Context): File =
        File(context.applicationContext.cacheDir, "sonify_memes_audio_v1").apply { if (!exists()) mkdirs() }

    private fun cacheFileFor(context: Context, item: MemeSoundItem): File {
        val ext = item.audioUrl.substringBefore('?').substringAfterLast('.', "mp3").lowercase(Locale.ROOT)
            .takeIf { it in setOf("mp3", "ogg", "wav", "m4a") } ?: "mp3"
        return File(cacheDir(context), "${item.id}.$ext")
    }

    fun togglePlayOrStop(
        context: Context,
        item: MemeSoundItem,
        onError: ((String) -> Unit)? = null
    ) {
        // If this meme is already playing or loading -> STOP immediately!
        if (_playingMemeId.value == item.id || _loadingMemeId.value == item.id) {
            stopPlayback()
            return
        }

        val appCtx = context.applicationContext
        val token = System.nanoTime()
        activeRequestToken = token
        stopPlayerInternalOnly()
        _playingMemeId.value = null
        _loadingMemeId.value = item.id

        scope.launch {
            val file = ensureCachedFile(appCtx, item)
            if (activeRequestToken != token) return@launch

            if (file == null || !file.exists() || file.length() < 800L) {
                _loadingMemeId.value = null
                withContext(Dispatchers.Main) {
                    onError?.invoke("לא ניתן להשמיע את המם כרגע")
                }
                return@launch
            }

            playLocalFile(file, item.id, token) { errMsg ->
                scope.launch(Dispatchers.Main) { onError?.invoke(errMsg) }
            }
        }
    }

    fun stopPlayback() {
        activeRequestToken = System.nanoTime()
        stopPlayerInternalOnly()
        _playingMemeId.value = null
        _loadingMemeId.value = null
    }

    private fun stopPlayerInternalOnly() {
        synchronized(playerLock) {
            runCatching {
                activePlayer?.stop()
                activePlayer?.release()
            }
            activePlayer = null
        }
    }

    private fun playLocalFile(
        file: File,
        memeId: String,
        token: Long,
        onError: (String) -> Unit
    ) {
        synchronized(playerLock) {
            if (activeRequestToken != token) return
            stopPlayerInternalOnly()
            try {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setDataSource(file.absolutePath)
                    setOnCompletionListener { finished ->
                        synchronized(playerLock) {
                            if (activePlayer === finished) {
                                activePlayer = null
                                _playingMemeId.value = null
                            }
                        }
                        runCatching { finished.release() }
                    }
                    setOnErrorListener { failed, _, _ ->
                        synchronized(playerLock) {
                            if (activePlayer === failed) {
                                activePlayer = null
                                _playingMemeId.value = null
                                _loadingMemeId.value = null
                            }
                        }
                        runCatching { failed.release() }
                        true
                    }
                    prepare()
                    start()
                }
                activePlayer = mp
                _loadingMemeId.value = null
                _playingMemeId.value = memeId
            } catch (ex: Throwable) {
                _loadingMemeId.value = null
                _playingMemeId.value = null
                onError("שגיאה בניגון המם")
            }
        }
    }

    private fun ensureCachedFile(appCtx: Context, item: MemeSoundItem): File? {
        val target = cacheFileFor(appCtx, item)
        if (target.exists() && target.length() >= 800L) return target
        val tmp = File(target.parentFile, "${target.name}.part")
        return runCatching {
            val referer = if (item.audioUrl.contains("voicemod", true)) "https://tuna.voicemod.net/" else "https://www.myinstants.com/"
            val req = Request.Builder()
                .url(item.audioUrl)
                .header("User-Agent", CHROME_UA)
                .header("Referer", referer)
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val ct = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
                if (ct.contains("text/html") || ct.contains("application/json")) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size < 800 || bytes.size > 12_000_000) return@use null
                tmp.writeBytes(bytes)
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                trimCacheIfNeeded(appCtx)
                target
            }
        }.getOrElse {
            runCatching { tmp.delete() }
            null
        }
    }

    private fun trimCacheIfNeeded(appCtx: Context) {
        val files = cacheDir(appCtx).listFiles()?.filter { it.isFile && !it.name.endsWith(".part") } ?: return
        if (files.size > 140) {
            files.sortedBy { it.lastModified() }.take(files.size - 100).forEach { runCatching { it.delete() } }
        }
    }

    private fun safeBaseFileNameFor(item: MemeSoundItem): String = item.title
        .replace(Regex("[\\\\/:*?\"<>|]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(55)
        .ifBlank { "meme_${item.id}" }

    /**
     * Toggles download state on tap:
     * - First tap: saves meme audio to `Downloads/OmniBeat Memes/`.
     * - Second tap (when already downloaded): deletes the saved file from device Downloads and clears badge!
     */
    fun toggleDownloadOrDelete(
        context: Context,
        item: MemeSoundItem,
        isEn: Boolean,
        onFinished: (Boolean, String) -> Unit
    ) {
        val appCtx = context.applicationContext
        ensureDownloadsLoaded(appCtx)
        if (item.id in _downloadingIds.value) return
        if (item.id in _downloadedIds.value) {
            deleteMemeFromDownloads(appCtx, item, isEn, onFinished)
        } else {
            downloadMemeToDevice(appCtx, item, isEn, onFinished)
        }
    }

    fun deleteMemeFromDownloads(
        context: Context,
        item: MemeSoundItem,
        isEn: Boolean,
        onFinished: (Boolean, String) -> Unit
    ) {
        val appCtx = context.applicationContext
        ensureDownloadsLoaded(appCtx)
        if (item.id in _downloadingIds.value) return
        _downloadingIds.update { it + item.id }

        scope.launch {
            runCatching {
                val storedLoc = downloadedLocations.remove(item.id)
                var deletedFile = false

                if (!storedLoc.isNullOrBlank()) {
                    if (storedLoc.startsWith("content://", ignoreCase = true)) {
                        val rows = runCatching {
                            appCtx.contentResolver.delete(Uri.parse(storedLoc), null, null)
                        }.getOrDefault(0)
                        deletedFile = rows > 0
                    } else {
                        val f = File(storedLoc)
                        if (f.exists()) deletedFile = f.delete()
                    }
                }

                // Fallback lookup by filename inside Downloads/OmniBeat Memes (covers files downloaded before URI tracking!)
                if (!deletedFile) {
                    val safeBase = safeBaseFileNameFor(item)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val selection = "${MediaStore.Downloads.DISPLAY_NAME} LIKE ? AND ${MediaStore.Downloads.RELATIVE_PATH} LIKE ?"
                        val args = arrayOf("$safeBase%", "%OmniBeat Memes%")
                        runCatching {
                            appCtx.contentResolver.query(
                                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                arrayOf(MediaStore.Downloads._ID),
                                selection,
                                args,
                                null
                            )?.use { cur ->
                                val idCol = cur.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                                while (cur.moveToNext()) {
                                    val rowId = cur.getLong(idCol)
                                    val rowUri = Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, rowId.toString())
                                    appCtx.contentResolver.delete(rowUri, null, null)
                                }
                            }
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        val pubDir = File(
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                            "OmniBeat Memes"
                        )
                        listOf("mp3", "ogg", "wav", "m4a").forEach { ext ->
                            val candidate = File(pubDir, "$safeBase.$ext")
                            if (candidate.exists()) runCatching { candidate.delete() }
                        }
                    }
                }

                val updated = _downloadedIds.value - item.id
                _downloadedIds.value = updated
                persistDownloadState(appCtx, updated)
            }
            _downloadingIds.update { it - item.id }
            withContext(Dispatchers.Main) {
                onFinished(
                    true,
                    if (isEn) "Deleted meme from Downloads" else "המם נמחק מההורדות"
                )
            }
        }
    }

    /**
     * Downloads the meme audio directly to the user's device storage (`Downloads/OmniBeat Memes/`)
     * via MediaStore (Android 10+) or public Downloads directory (Android 9 and below).
     */
    fun downloadMemeToDevice(
        context: Context,
        item: MemeSoundItem,
        isEn: Boolean,
        onFinished: (Boolean, String) -> Unit
    ) {
        val appCtx = context.applicationContext
        ensureDownloadsLoaded(appCtx)
        if (item.id in _downloadingIds.value) return
        _downloadingIds.update { it + item.id }

        scope.launch {
            val result: Pair<Boolean, String> = try {
                val cachedFile = ensureCachedFile(appCtx, item)
                if (cachedFile == null || !cachedFile.exists() || cachedFile.length() < 800L) {
                    false to (if (isEn) "Couldn't download meme audio" else "לא ניתן להוריד את קובץ המם")
                } else {
                    val ext = cachedFile.extension.ifBlank { "mp3" }.lowercase(Locale.ROOT)
                    val mime = when (ext) {
                        "ogg" -> "audio/ogg"
                        "wav" -> "audio/wav"
                        "m4a" -> "audio/mp4"
                        else -> "audio/mpeg"
                    }
                    val fileName = "${safeBaseFileNameFor(item)}.$ext"
                    var savedLocation: String? = null

                    val savedOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                            put(MediaStore.Downloads.MIME_TYPE, mime)
                            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/OmniBeat Memes")
                            put(MediaStore.Downloads.IS_PENDING, 1)
                        }
                        val uri = appCtx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        if (uri != null) {
                            appCtx.contentResolver.openOutputStream(uri)?.use { out ->
                                cachedFile.inputStream().use { inp -> inp.copyTo(out) }
                            }
                            val doneVals = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                            appCtx.contentResolver.update(uri, doneVals, null, null)
                            savedLocation = uri.toString()
                            true
                        } else {
                            false
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        val pubDir = File(
                            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                            "OmniBeat Memes"
                        ).apply { if (!exists()) mkdirs() }
                        val dest = File(pubDir, fileName)
                        cachedFile.copyTo(dest, overwrite = true)
                        MediaScannerConnection.scanFile(appCtx, arrayOf(dest.absolutePath), arrayOf(mime), null)
                        if (dest.exists() && dest.length() > 500L) {
                            savedLocation = dest.absolutePath
                            true
                        } else {
                            false
                        }
                    }

                    if (savedOk) {
                        if (!savedLocation.isNullOrBlank()) {
                            downloadedLocations[item.id] = savedLocation!!
                        }
                        val updated = _downloadedIds.value + item.id
                        _downloadedIds.value = updated
                        persistDownloadState(appCtx, updated)
                        true to (if (isEn) "Saved to Downloads/OmniBeat Memes" else "נשמר בהורדות (OmniBeat Memes)")
                    } else {
                        false to (if (isEn) "Failed to save to device Downloads" else "שגיאה בשמירת המם למכשיר")
                    }
                }
            } catch (ex: Throwable) {
                false to (ex.message?.take(60) ?: if (isEn) "Download failed" else "שגיאה בהורדת המם")
            } finally {
                _downloadingIds.update { it - item.id }
            }

            withContext(Dispatchers.Main) {
                onFinished(result.first, result.second)
            }
        }
    }
}

// OmniBeat — Every Sound. One Place.
