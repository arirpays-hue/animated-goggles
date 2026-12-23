package com.sonify.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

// =====================================================================
// OMNIBEAT MOVIES — DATA MODELS, SOURCES, SUBTITLES & PERSISTENCE
// =====================================================================

object OmniBeatMoviesBridge {
    private val _showMoviesHub = MutableStateFlow(false)
    val showMoviesHub: StateFlow<Boolean> = _showMoviesHub.asStateFlow()

    fun open() {
        _showMoviesHub.value = true
    }

    fun close() {
        _showMoviesHub.value = false
    }
}

data class MovieSourceSite(
    val id: String,
    val name: String,
    val baseUrl: String,
    val languageTag: String = "HE",
    val isBuiltIn: Boolean = true
)

data class MovieItem(
    val id: String,
    val title: String,
    val originalTitle: String = "",
    val pageUrl: String,
    val posterUrl: String = "",
    val backdropUrl: String = "",
    val year: String = "",
    val rating: String = "",
    val quality: String = "HD",
    val durationLabel: String = "",
    val synopsis: String = "",
    val genres: List<String> = emptyList(),
    val sourceId: String = "dooplay_milly",
    val isSeries: Boolean = false
)

data class MovieServerOption(
    val id: String,
    val label: String,
    val quality: String = "HD",
    val langLabel: String = "עברית",
    val postId: String = "",
    val nume: String = "1",
    val mediaType: String = "movie",
    val embedUrl: String = "",
    val directStreamUrl: String = ""
)

data class MovieDetailData(
    val movie: MovieItem,
    val synopsis: String = "",
    val durationLabel: String = "",
    val cast: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val servers: List<MovieServerOption> = emptyList(),
    val relatedMovies: List<MovieItem> = emptyList(),
    val detectedSubtitles: List<MovieSubtitleTrack> = emptyList()
)

data class MovieSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class MovieSubtitleTrack(
    val id: String,
    val label: String,
    val language: String = "he",
    val url: String = "",
    val cues: List<MovieSubtitleCue> = emptyList(),
    val isFromSource: Boolean = true
)

data class MovieContinueEntry(
    val movie: MovieItem,
    val positionSec: Long,
    val durationSec: Long,
    val serverIndex: Int = 0,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (durationSec > 10L) (positionSec.toFloat() / durationSec.toFloat()).coerceIn(0f, 1f) else 0f
}

data class MovieSubtitleStylePrefs(
    val enabled: Boolean = true,
    val fontSizeSp: Float = 18f,
    val textColorArgb: Long = 0xFFFFFFFFL,
    val bgAlpha: Float = 0.58f,
    val bottomPaddingDp: Float = 32f,
    val syncOffsetMs: Long = 0L
)

data class MovieGenreOption(
    val key: String,
    val labelHe: String,
    val labelEn: String,
    val slugCandidates: List<String>,
    val searchFallback: String
) {
    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

val OmniBeatMovieGenres: List<MovieGenreOption> = listOf(
    MovieGenreOption("all", "הכל", "All", emptyList(), ""),
    MovieGenreOption("action", "אקשן", "Action", listOf("action", "אקשן", "פעולה"), "אקשן"),
    MovieGenreOption("comedy", "קומדיה", "Comedy", listOf("comedy", "קומדיה"), "קומדיה"),
    MovieGenreOption("drama", "דרמה", "Drama", listOf("drama", "דרמה"), "דרמה"),
    MovieGenreOption("scifi", "מדע בדיוני", "Sci-Fi", listOf("science-fiction", "sci-fi", "מדע-בדיוני"), "מדע בדיוני"),
    MovieGenreOption("thriller", "מתח", "Thriller", listOf("thriller", "מתח"), "מתח"),
    MovieGenreOption("horror", "אימה", "Horror", listOf("horror", "אימה"), "אימה"),
    MovieGenreOption("animation", "אנימציה", "Animation", listOf("animation", "אנימציה"), "אנימציה"),
    MovieGenreOption("family", "משפחה", "Family", listOf("family", "משפחה"), "משפחה"),
    MovieGenreOption("crime", "פשע", "Crime", listOf("crime", "פשע"), "פשע"),
    MovieGenreOption("adventure", "הרפתקאות", "Adventure", listOf("adventure", "הרפתקאות"), "הרפתקאות"),
    MovieGenreOption("israeli", "ישראלי", "Israeli", listOf("israeli", "סרטים-ישראלים", "ישראלי"), "ישראלי")
)

// =====================================================================
// SUBTITLE STREAMING PARSER (WebVTT + SRT + HTML Entity Cleaner)
// =====================================================================
object MovieSubtitleParser {

    fun parse(rawContent: String): List<MovieSubtitleCue> {
        val cleaned = rawContent
            .replace("\uFEFF", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
        if (cleaned.isBlank()) return emptyList()

        val blocks = cleaned.split(Regex("\n\\s*\n+"))
        val cues = ArrayList<MovieSubtitleCue>(blocks.size)
        val timeRegex = Regex(
            """(\d{1,2}:)?(\d{1,2}):(\d{2})[.,](\d{2,3})\s*-->\s*(\d{1,2}:)?(\d{1,2}):(\d{2})[.,](\d{2,3})"""
        )

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            val firstUpper = lines.first().uppercase()
            if (firstUpper.startsWith("WEBVTT") || firstUpper.startsWith("NOTE") || firstUpper.startsWith("STYLE")) {
                continue
            }
            val timeLineIdx = lines.indexOfFirst { it.contains("-->") }
            if (timeLineIdx < 0) continue

            val m = timeRegex.find(lines[timeLineIdx]) ?: continue
            val startMs = toMillis(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
            val endMs = toMillis(m.groupValues[5], m.groupValues[6], m.groupValues[7], m.groupValues[8])
            if (endMs <= startMs) continue

            val textLines = lines.drop(timeLineIdx + 1)
                .map { cleanCueText(it) }
                .filter { it.isNotBlank() }
            if (textLines.isEmpty()) continue

            cues.add(MovieSubtitleCue(startMs = startMs, endMs = endMs, text = textLines.joinToString("\n")))
        }
        return cues.sortedBy { it.startMs }
    }

    private fun toMillis(hRaw: String, mRaw: String, sRaw: String, msRaw: String): Long {
        val h = hRaw.trimEnd(':').toLongOrNull() ?: 0L
        val m = mRaw.toLongOrNull() ?: 0L
        val s = sRaw.toLongOrNull() ?: 0L
        val ms = when (msRaw.length) {
            1 -> (msRaw.toLongOrNull() ?: 0L) * 100L
            2 -> (msRaw.toLongOrNull() ?: 0L) * 10L
            else -> (msRaw.take(3).toLongOrNull() ?: 0L)
        }
        return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    }

    private fun cleanCueText(raw: String): String {
        return raw
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("""\{\\[^}]+\}"""), "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .trim()
    }

    fun activeCueAt(cues: List<MovieSubtitleCue>, positionMs: Long, offsetMs: Long): String {
        if (cues.isEmpty()) return ""
        val target = positionMs - offsetMs
        // Binary search for fast 60fps lookup
        var lo = 0
        var hi = cues.lastIndex
        var candidate = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= target) {
                candidate = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        if (candidate < 0) return ""
        val active = mutableListOf<String>()
        var idx = candidate
        while (idx >= 0 && idx >= candidate - 2) {
            val c = cues[idx]
            if (target in c.startMs..c.endMs) {
                active.add(0, c.text)
            }
            idx--
        }
        return active.joinToString("\n")
    }
}

// =====================================================================
// PERSISTENT WATCHLIST, CONTINUE WATCHING, SOURCES & SUBTITLE PREFS
// =====================================================================
object OmniBeatMoviesStore {
    private const val PREF_NAME = "omnibeat_movies_hub_v1"

    val defaultSources: List<MovieSourceSite> = listOf(
        MovieSourceSite(
            id = "dooplay_milly",
            name = "DooPlay IL (מובנה)",
            baseUrl = "https://dooplay.milly-style.co.il",
            languageTag = "HE",
            isBuiltIn = true
        )
    )

    private val _sources = MutableStateFlow(defaultSources)
    val sources: StateFlow<List<MovieSourceSite>> = _sources.asStateFlow()

    private val _activeSourceId = MutableStateFlow(defaultSources.first().id)
    val activeSourceId: StateFlow<String> = _activeSourceId.asStateFlow()

    private val _watchlist = MutableStateFlow<List<MovieItem>>(emptyList())
    val watchlist: StateFlow<List<MovieItem>> = _watchlist.asStateFlow()

    private val _continueWatching = MutableStateFlow<List<MovieContinueEntry>>(emptyList())
    val continueWatching: StateFlow<List<MovieContinueEntry>> = _continueWatching.asStateFlow()

    private val _subtitleStyle = MutableStateFlow(MovieSubtitleStylePrefs())
    val subtitleStyle: StateFlow<MovieSubtitleStylePrefs> = _subtitleStyle.asStateFlow()

    @Volatile private var loaded = false

    fun activeSource(): MovieSourceSite {
        val id = _activeSourceId.value
        return _sources.value.firstOrNull { it.id == id } ?: defaultSources.first()
    }

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            runCatching {
                val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                val customSourcesRaw = p.getString("custom_sources", "[]").orEmpty()
                val customSources = decodeSources(customSourcesRaw)
                _sources.value = (defaultSources + customSources).distinctBy { it.baseUrl.trimEnd('/').lowercase() }
                val savedSrcId = p.getString("active_source_id", defaultSources.first().id).orEmpty()
                if (_sources.value.any { it.id == savedSrcId }) {
                    _activeSourceId.value = savedSrcId
                }
                _watchlist.value = decodeMovies(p.getString("watchlist_json", "[]").orEmpty())
                _continueWatching.value = decodeContinue(p.getString("continue_json", "[]").orEmpty())
                _subtitleStyle.value = MovieSubtitleStylePrefs(
                    enabled = p.getBoolean("sub_enabled", true),
                    fontSizeSp = p.getFloat("sub_size", 18f).coerceIn(13f, 32f),
                    textColorArgb = p.getLong("sub_color", 0xFFFFFFFFL),
                    bgAlpha = p.getFloat("sub_bg_alpha", 0.58f).coerceIn(0f, 0.92f),
                    bottomPaddingDp = p.getFloat("sub_bottom_dp", 32f).coerceIn(8f, 96f),
                    syncOffsetMs = p.getLong("sub_offset_ms", 0L).coerceIn(-15_000L, 15_000L)
                )
            }
            loaded = true
        }
    }

    fun selectSource(context: Context, sourceId: String) {
        ensureLoaded(context)
        if (_sources.value.any { it.id == sourceId }) {
            _activeSourceId.value = sourceId
            context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString("active_source_id", sourceId).apply()
        }
    }

    fun addCustomSource(context: Context, name: String, rawUrl: String): MovieSourceSite? {
        ensureLoaded(context)
        var cleanUrl = rawUrl.trim()
        if (cleanUrl.isBlank()) return null
        if (!cleanUrl.startsWith("http://", true) && !cleanUrl.startsWith("https://", true)) {
            cleanUrl = "https://$cleanUrl"
        }
        cleanUrl = cleanUrl.trimEnd('/')
        val host = runCatching { Uri.parse(cleanUrl).host.orEmpty() }.getOrDefault("")
        if (host.isBlank() || !host.contains(".")) return null

        val cleanName = name.trim().ifBlank { host.removePrefix("www.") }
        val newSrc = MovieSourceSite(
            id = "custom_${host.lowercase().replace(Regex("[^a-z0-9]"), "_")}",
            name = cleanName,
            baseUrl = cleanUrl,
            languageTag = "CUSTOM",
            isBuiltIn = false
        )
        val merged = (_sources.value.filterNot { it.baseUrl.equals(cleanUrl, true) } + newSrc)
        _sources.value = merged
        _activeSourceId.value = newSrc.id
        persistCustomSources(context, merged.filterNot { it.isBuiltIn }, newSrc.id)
        return newSrc
    }

    fun removeCustomSource(context: Context, sourceId: String) {
        ensureLoaded(context)
        val target = _sources.value.firstOrNull { it.id == sourceId } ?: return
        if (target.isBuiltIn) return
        val next = _sources.value.filterNot { it.id == sourceId }
        _sources.value = next
        if (_activeSourceId.value == sourceId) {
            _activeSourceId.value = next.first().id
        }
        persistCustomSources(context, next.filterNot { it.isBuiltIn }, _activeSourceId.value)
    }

    fun toggleWatchlist(context: Context, movie: MovieItem): Boolean {
        ensureLoaded(context)
        val cur = _watchlist.value
        val exists = cur.any { it.id == movie.id || it.pageUrl == movie.pageUrl }
        val next = if (exists) {
            cur.filterNot { it.id == movie.id || it.pageUrl == movie.pageUrl }
        } else {
            (listOf(movie) + cur).take(80)
        }
        _watchlist.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("watchlist_json", encodeMovies(next)).apply()
        return !exists
    }

    fun isInWatchlist(movie: MovieItem): Boolean {
        return _watchlist.value.any { it.id == movie.id || it.pageUrl == movie.pageUrl }
    }

    fun saveWatchProgress(context: Context, movie: MovieItem, positionSec: Long, durationSec: Long, serverIndex: Int = 0) {
        ensureLoaded(context)
        val entry = MovieContinueEntry(
            movie = movie,
            positionSec = positionSec.coerceAtLeast(0L),
            durationSec = durationSec.coerceAtLeast(0L),
            serverIndex = serverIndex,
            updatedAtMs = System.currentTimeMillis()
        )
        val next = (listOf(entry) + _continueWatching.value.filterNot {
            it.movie.id == movie.id || it.movie.pageUrl == movie.pageUrl
        }).take(25)
        _continueWatching.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("continue_json", encodeContinue(next)).apply()
    }

    fun removeContinueEntry(context: Context, movieId: String) {
        ensureLoaded(context)
        val next = _continueWatching.value.filterNot { it.movie.id == movieId }
        _continueWatching.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("continue_json", encodeContinue(next)).apply()
    }

    fun updateSubtitleStyle(context: Context, transform: (MovieSubtitleStylePrefs) -> MovieSubtitleStylePrefs) {
        ensureLoaded(context)
        val next = transform(_subtitleStyle.value)
        _subtitleStyle.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean("sub_enabled", next.enabled)
            .putFloat("sub_size", next.fontSizeSp)
            .putLong("sub_color", next.textColorArgb)
            .putFloat("sub_bg_alpha", next.bgAlpha)
            .putFloat("sub_bottom_dp", next.bottomPaddingDp)
            .putLong("sub_offset_ms", next.syncOffsetMs)
            .apply()
    }

    private fun persistCustomSources(context: Context, custom: List<MovieSourceSite>, activeId: String) {
        val arr = JSONArray()
        custom.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("baseUrl", s.baseUrl)
                put("lang", s.languageTag)
            })
        }
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("custom_sources", arr.toString())
            .putString("active_source_id", activeId)
            .apply()
    }

    private fun decodeSources(raw: String): List<MovieSourceSite> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("baseUrl").trim()
                if (url.isNotBlank()) {
                    add(MovieSourceSite(o.optString("id"), o.optString("name"), url, o.optString("lang", "CUSTOM"), false))
                }
            }
        }
    }.getOrDefault(emptyList())

    private fun encodeMovie(m: MovieItem): JSONObject = JSONObject().apply {
        put("id", m.id)
        put("title", m.title)
        put("originalTitle", m.originalTitle)
        put("pageUrl", m.pageUrl)
        put("posterUrl", m.posterUrl)
        put("backdropUrl", m.backdropUrl)
        put("year", m.year)
        put("rating", m.rating)
        put("quality", m.quality)
        put("durationLabel", m.durationLabel)
        put("synopsis", m.synopsis)
        put("sourceId", m.sourceId)
        put("isSeries", m.isSeries)
        put("genres", JSONArray(m.genres))
    }

    private fun decodeMovie(o: JSONObject): MovieItem? {
        val page = o.optString("pageUrl").trim()
        val title = o.optString("title").trim()
        if (page.isBlank() || title.isBlank()) return null
        val gArr = o.optJSONArray("genres")
        val genres = buildList {
            if (gArr != null) {
                for (i in 0 until gArr.length()) {
                    val v = gArr.optString(i).trim()
                    if (v.isNotBlank()) add(v)
                }
            }
        }
        return MovieItem(
            id = o.optString("id").ifBlank { page.hashCode().toString() },
            title = title,
            originalTitle = o.optString("originalTitle"),
            pageUrl = page,
            posterUrl = o.optString("posterUrl"),
            backdropUrl = o.optString("backdropUrl"),
            year = o.optString("year"),
            rating = o.optString("rating"),
            quality = o.optString("quality", "HD"),
            durationLabel = o.optString("durationLabel"),
            synopsis = o.optString("synopsis"),
            genres = genres,
            sourceId = o.optString("sourceId", "dooplay_milly"),
            isSeries = o.optBoolean("isSeries", false)
        )
    }

    private fun encodeMovies(list: List<MovieItem>): String {
        val arr = JSONArray()
        list.forEach { arr.put(encodeMovie(it)) }
        return arr.toString()
    }

    private fun decodeMovies(raw: String): List<MovieItem> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { decodeMovie(it)?.let { m -> add(m) } }
            }
        }
    }.getOrDefault(emptyList())

    private fun encodeContinue(list: List<MovieContinueEntry>): String {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("movie", encodeMovie(e.movie))
                put("pos", e.positionSec)
                put("dur", e.durationSec)
                put("srv", e.serverIndex)
                put("ts", e.updatedAtMs)
            })
        }
        return arr.toString()
    }

    private fun decodeContinue(raw: String): List<MovieContinueEntry> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val m = o.optJSONObject("movie")?.let { decodeMovie(it) } ?: continue
                add(MovieContinueEntry(m, o.optLong("pos", 0L), o.optLong("dur", 0L), o.optInt("srv", 0), o.optLong("ts", 0L)))
            }
        }
    }.getOrDefault(emptyList())
}

// =====================================================================
// DOOPLAY / WORDPRESS STREAMING SCRAPER, API RESOLVER & POSTER CACHE
// Supports https://dooplay.milly-style.co.il/ and any DooPlay site!
// =====================================================================
object DooPlayMoviesRepository {

    const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(16, TimeUnit.SECONDS)
            .callTimeout(22, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val posterCache = LruCache<String, Bitmap>(64)

    suspend fun loadPosterBitmap(url: String, referer: String = ""): Bitmap? {
        val clean = url.trim()
        if (clean.isBlank()) return null
        posterCache.get(clean)?.takeIf { !it.isRecycled }?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val rb = Request.Builder()
                    .url(clean)
                    .header("User-Agent", MOBILE_UA)
                    .header("Accept", "image/webp,image/avif,image/*,*/*;q=0.8")
                if (referer.isNotBlank()) rb.header("Referer", referer)
                http.newCall(rb.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val bytes = resp.body?.bytes() ?: return@use null
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    val maxDim = maxOf(opts.outWidth, opts.outHeight)
                    val sample = when {
                        maxDim > 1400 -> 4
                        maxDim > 720 -> 2
                        else -> 1
                    }
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                    if (bmp != null) posterCache.put(clean, bmp)
                    bmp
                }
            }.getOrNull()
        }
    }

    suspend fun fetchCatalog(
        source: MovieSourceSite,
        genre: MovieGenreOption = OmniBeatMovieGenres.first(),
        page: Int = 1
    ): List<MovieItem> = withContext(Dispatchers.IO) {
        val base = source.baseUrl.trimEnd('/')
        val results = mutableListOf<MovieItem>()

        // 1. Primary DooPlay HTML pages (fast, rich posters + years + ratings + quality tags)
        val urlsToTry = buildList {
            if (genre.key == "all") {
                if (page <= 1) {
                    add("$base/movies/")
                    add("$base/")
                } else {
                    add("$base/movies/page/$page/")
                    add("$base/page/$page/")
                }
            } else {
                for (slug in genre.slugCandidates) {
                    val enc = URLEncoder.encode(slug, "UTF-8")
                    if (page <= 1) add("$base/genre/$enc/")
                    else add("$base/genre/$enc/page/$page/")
                }
                if (genre.searchFallback.isNotBlank() && page <= 1) {
                    val encQ = URLEncoder.encode(genre.searchFallback, "UTF-8")
                    add("$base/?s=$encQ")
                }
            }
        }

        for (u in urlsToTry) {
            val html = httpGet(u, referer = "$base/") ?: continue
            val parsed = parseDooPlayMovieCards(html, base, source.id)
            if (parsed.isNotEmpty()) {
                results.addAll(parsed)
                if (results.size >= 14) break
            }
        }

        // 2. WordPress REST API fallback (`/wp-json/wp/v2/movies` or `/wp-json/wp/v2/posts`)
        if (results.size < 6) {
            val restUrls = listOf(
                "$base/wp-json/wp/v2/movies?per_page=20&page=$page&_embed",
                "$base/wp-json/wp/v2/posts?per_page=20&page=$page&_embed"
            )
            for (ru in restUrls) {
                val jsonStr = httpGet(ru, referer = "$base/") ?: continue
                val fromRest = parseWpRestMovies(jsonStr, base, source.id)
                if (fromRest.isNotEmpty()) {
                    results.addAll(fromRest)
                    break
                }
            }
        }

        results.distinctBy { it.pageUrl.trimEnd('/').lowercase() }
    }

    suspend fun searchMovies(source: MovieSourceSite, query: String): List<MovieItem> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim()
        if (cleanQ.isBlank()) return@withContext emptyList()
        val base = source.baseUrl.trimEnd('/')
        val enc = URLEncoder.encode(cleanQ, "UTF-8")
        val collected = mutableListOf<MovieItem>()

        // 1. DooPlay live JSON search endpoint (fastest!)
        httpGet("$base/wp-json/dooplay/search/?keyword=$enc", referer = "$base/")?.let { raw ->
            collected.addAll(parseDooPlayJsonSearch(raw, base, source.id))
        }

        // 2. Standard WordPress/DooPlay HTML search page
        httpGet("$base/?s=$enc", referer = "$base/")?.let { html ->
            collected.addAll(parseDooPlaySearchHtml(html, base, source.id))
            collected.addAll(parseDooPlayMovieCards(html, base, source.id))
        }

        // 3. WP REST search fallback
        if (collected.isEmpty()) {
            httpGet("$base/wp-json/wp/v2/movies?search=$enc&per_page=18&_embed", referer = "$base/")?.let { raw ->
                collected.addAll(parseWpRestMovies(raw, base, source.id))
            }
        }

        collected.distinctBy { it.pageUrl.trimEnd('/').lowercase() }
    }

    suspend fun fetchMovieDetails(movie: MovieItem, source: MovieSourceSite): MovieDetailData = withContext(Dispatchers.IO) {
        val base = source.baseUrl.trimEnd('/')
        val html = httpGet(movie.pageUrl, referer = "$base/") ?: return@withContext MovieDetailData(
            movie = movie,
            synopsis = movie.synopsis,
            genres = movie.genres,
            servers = listOf(
                MovieServerOption(
                    id = "page_direct",
                    label = "נגן המקור (ישיר)",
                    quality = movie.quality.ifBlank { "HD" },
                    langLabel = "מקור",
                    embedUrl = movie.pageUrl
                )
            )
        )

        val synopsis = extractSynopsis(html).ifBlank { movie.synopsis }
        val duration = extractDuration(html).ifBlank { movie.durationLabel }
        val rating = extractRating(html).ifBlank { movie.rating }
        val year = extractYear(html).ifBlank { movie.year }
        val backdrop = extractBackdrop(html, base).ifBlank { movie.backdropUrl.ifBlank { movie.posterUrl } }
        val poster = extractPoster(html, base).ifBlank { movie.posterUrl }
        val genres = extractGenres(html).ifEmpty { movie.genres }
        val cast = extractCast(html)
        val related = parseDooPlayMovieCards(html, base, source.id)
            .filterNot { it.pageUrl.equals(movie.pageUrl, ignoreCase = true) }
            .take(10)

        // Extract DooPlay server options (`dooplay_player_option`) + direct iframes
        val rawServers = extractDooPlayServerOptions(html, base).toMutableList()
        val resolvedServers = mutableListOf<MovieServerOption>()

        for ((idx, srv) in rawServers.withIndex()) {
            if (srv.embedUrl.isNotBlank() || srv.directStreamUrl.isNotBlank()) {
                resolvedServers.add(srv)
            } else if (srv.postId.isNotBlank()) {
                // Resolve first 3 servers immediately, keep rest lazy-resolvable
                val resolvedUrl = if (idx < 3) resolveDooPlayEmbedUrl(base, srv, movie.pageUrl) else ""
                resolvedServers.add(srv.copy(embedUrl = resolvedUrl))
            }
        }

        // Also capture any inline <iframe src="..."> on the movie page
        val inlineIframes = extractInlineIframes(html, base)
        inlineIframes.forEachIndexed { idx, iframeUrl ->
            if (resolvedServers.none { it.embedUrl.equals(iframeUrl, true) }) {
                resolvedServers.add(
                    MovieServerOption(
                        id = "iframe_$idx",
                        label = "שרת צפייה ${resolvedServers.size + 1}",
                        quality = movie.quality.ifBlank { "HD" },
                        langLabel = "תרגום מובנה",
                        embedUrl = iframeUrl
                    )
                )
            }
        }

        // Always keep direct movie page fallback server so playback never dead-ends
        if (resolvedServers.isEmpty()) {
            resolvedServers.add(
                MovieServerOption(
                    id = "page_fallback",
                    label = "נגן האתר המלא",
                    quality = movie.quality.ifBlank { "HD" },
                    langLabel = "עברית",
                    embedUrl = movie.pageUrl
                )
            )
        }

        // Scan HTML for any .vtt / .srt subtitle links declared directly on the page
        val inlineSubs = extractSubtitleUrlsFromHtml(html, base)

        val enrichedMovie = movie.copy(
            posterUrl = poster,
            backdropUrl = backdrop,
            year = year,
            rating = rating,
            durationLabel = duration,
            synopsis = synopsis,
            genres = genres
        )

        MovieDetailData(
            movie = enrichedMovie,
            synopsis = synopsis,
            durationLabel = duration,
            cast = cast,
            genres = genres,
            servers = resolvedServers,
            relatedMovies = related,
            detectedSubtitles = inlineSubs
        )
    }

    suspend fun resolveServerOptionUrl(
        source: MovieSourceSite,
        server: MovieServerOption,
        moviePageUrl: String
    ): String = withContext(Dispatchers.IO) {
        if (server.directStreamUrl.isNotBlank()) return@withContext server.directStreamUrl
        if (server.embedUrl.isNotBlank()) return@withContext server.embedUrl
        val base = source.baseUrl.trimEnd('/')
        if (server.postId.isNotBlank()) {
            val resolved = resolveDooPlayEmbedUrl(base, server, moviePageUrl)
            if (resolved.isNotBlank()) return@withContext resolved
        }
        moviePageUrl
    }

    suspend fun fetchSubtitleTrack(url: String, label: String = "כתוביות מהמקור", referer: String = ""): MovieSubtitleTrack? =
        withContext(Dispatchers.IO) {
            val body = httpGet(url, referer = referer) ?: return@withContext null
            val cues = MovieSubtitleParser.parse(body)
            if (cues.isEmpty()) return@withContext null
            MovieSubtitleTrack(
                id = "sub_${url.hashCode()}",
                label = label,
                language = if (url.contains("he", true) || url.contains("heb", true) || url.contains("iw", true)) "he" else "auto",
                url = url,
                cues = cues,
                isFromSource = true
            )
        }

    private fun resolveDooPlayEmbedUrl(base: String, srv: MovieServerOption, referer: String): String {
        // Method 1: DooPlay REST v2 endpoint (`/wp-json/dooplayer/v2/{post}/{type}/{nume}`)
        val restUrl = "$base/wp-json/dooplayer/v2/${srv.postId}/${srv.mediaType}/${srv.nume}"
        httpGet(restUrl, referer = referer)?.let { jsonStr ->
            val extracted = extractEmbedUrlFromJsonOrHtml(jsonStr, base)
            if (extracted.isNotBlank()) return extracted
        }

        // Method 2: DooPlay admin-ajax POST (`action=doo_player_ajax`)
        runCatching {
            val form = FormBody.Builder()
                .add("action", "doo_player_ajax")
                .add("post", srv.postId)
                .add("nume", srv.nume)
                .add("type", srv.mediaType)
                .build()
            val req = Request.Builder()
                .url("$base/wp-admin/admin-ajax.php")
                .post(form)
                .header("User-Agent", MOBILE_UA)
                .header("Referer", referer)
                .header("X-Requested-With", "XMLHttpRequest")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val extracted = extractEmbedUrlFromJsonOrHtml(body, base)
                    if (extracted.isNotBlank()) return extracted
                }
            }
        }
        return ""
    }

    private fun extractEmbedUrlFromJsonOrHtml(raw: String, base: String): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        runCatching {
            val obj = JSONObject(trimmed)
            val embed = obj.optString("embed_url").trim()
            if (embed.startsWith("http", true) || embed.startsWith("//")) {
                return resolveUrl(embed, base)
            }
            if (embed.contains("<iframe", true)) {
                val m = Regex("""src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(embed)
                if (m != null) return resolveUrl(m.groupValues[1], base)
            }
        }
        val m = Regex("""<iframe[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(trimmed)
        if (m != null) return resolveUrl(m.groupValues[1], base)
        val urlM = Regex("""https?://[^\s"'<>]+""").find(trimmed)
        return urlM?.value?.replace("\\/", "/") ?: ""
    }

    private fun httpGet(url: String, referer: String = ""): String? {
        return runCatching {
            val rb = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "he-IL,he;q=0.9,en-US;q=0.8,en;q=0.7")
            if (referer.isNotBlank()) rb.header("Referer", referer)
            http.newCall(rb.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    // ---------- HTML / JSON Parsers for DooPlay & WordPress Movie Sites ----------

    private fun parseDooPlayMovieCards(html: String, base: String, sourceId: String): List<MovieItem> {
        val out = mutableListOf<MovieItem>()
        val articleRegex = Regex("""<article\b[^>]*>([\s\S]*?)</article>""", RegexOption.IGNORE_CASE)
        for (m in articleRegex.findAll(html)) {
            val block = m.value
            val linkM = Regex("""<a[^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(block) ?: continue
            val href = resolveUrl(linkM.groupValues[1], base)
            if (href.isBlank() || href == "$base/" || href.contains("/genre/") || href.contains("/tag/")) continue

            val title = extractCardTitle(block)
            if (title.length < 2) continue

            val img = extractFirstImageSrc(block, base)
            val year = Regex("""\b(19\d{2}|20[0-3]\d)\b""").find(block)?.groupValues?.getOrNull(1).orEmpty()
            val rating = Regex("""class=["'][^"']*rating[^"']*["'][^>]*>[\s\S]*?(\d\.\d)""").find(block)?.groupValues?.getOrNull(1).orEmpty()
            val quality = Regex("""class=["'][^"']*quality[^"']*["'][^>]*>([^<]{1,14})<""").find(block)?.groupValues?.getOrNull(1)?.trim()
                ?.ifBlank { "HD" } ?: "HD"
            val isSeries = block.contains("tvshows", true) || href.contains("/tvshows/", true) || href.contains("/series/", true)

            out.add(
                MovieItem(
                    id = "${sourceId}_${href.hashCode()}",
                    title = cleanMovieTitle(title),
                    pageUrl = href,
                    posterUrl = img,
                    backdropUrl = img,
                    year = year,
                    rating = rating,
                    quality = decodeHtml(quality),
                    sourceId = sourceId,
                    isSeries = isSeries
                )
            )
        }
        return out
    }

    private fun parseDooPlaySearchHtml(html: String, base: String, sourceId: String): List<MovieItem> {
        val out = mutableListOf<MovieItem>()
        val resRegex = Regex("""<div[^>]*class=["'][^"']*result-item[^"']*["'][^>]*>([\s\S]*?)</article>""", RegexOption.IGNORE_CASE)
        for (m in resRegex.findAll(html)) {
            val block = m.value
            val linkM = Regex("""<a[^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(block) ?: continue
            val href = resolveUrl(linkM.groupValues[1], base)
            val title = extractCardTitle(block)
            if (title.length < 2) continue
            val img = extractFirstImageSrc(block, base)
            val year = Regex("""class=["']year["'][^>]*>(\d{4})<""").find(block)?.groupValues?.getOrNull(1).orEmpty()
            val rating = Regex("""class=["']rating["'][^>]*>[^0-9]*(\d\.\d)""").find(block)?.groupValues?.getOrNull(1).orEmpty()
            val syn = Regex("""<div[^>]*class=["']contenido["'][^>]*>([\s\S]*?)</div>""").find(block)?.groupValues?.getOrNull(1)
                ?.let { stripTags(it) }.orEmpty()

            out.add(
                MovieItem(
                    id = "${sourceId}_${href.hashCode()}",
                    title = cleanMovieTitle(title),
                    pageUrl = href,
                    posterUrl = img,
                    backdropUrl = img,
                    year = year,
                    rating = rating,
                    synopsis = syn,
                    sourceId = sourceId
                )
            )
        }
        return out
    }

    private fun parseDooPlayJsonSearch(raw: String, base: String, sourceId: String): List<MovieItem> = runCatching {
        val root = JSONObject(raw)
        val out = mutableListOf<MovieItem>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val o = root.optJSONObject(k) ?: continue
            val title = decodeHtml(o.optString("title")).trim()
            val url = resolveUrl(o.optString("url"), base)
            if (title.isBlank() || url.isBlank()) continue
            val img = resolveUrl(o.optString("img"), base)
            val extra = o.optJSONObject("extra")
            val year = extra?.optString("date").orEmpty()
            val rating = extra?.optString("imdb").orEmpty()
            out.add(
                MovieItem(
                    id = "${sourceId}_$k",
                    title = cleanMovieTitle(title),
                    pageUrl = url,
                    posterUrl = img,
                    backdropUrl = img,
                    year = year,
                    rating = rating,
                    sourceId = sourceId
                )
            )
        }
        out
    }.getOrDefault(emptyList())

    private fun parseWpRestMovies(raw: String, base: String, sourceId: String): List<MovieItem> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val link = resolveUrl(o.optString("link"), base)
                val title = decodeHtml(stripTags(o.optJSONObject("title")?.optString("rendered").orEmpty())).trim()
                if (title.isBlank() || link.isBlank()) continue
                val excerpt = decodeHtml(stripTags(o.optJSONObject("excerpt")?.optString("rendered").orEmpty())).trim()
                val dateYear = o.optString("date").take(4)
                val featured = o.optJSONObject("_embedded")
                    ?.optJSONArray("wp:featuredmedia")
                    ?.optJSONObject(0)
                    ?.optString("source_url")
                    .orEmpty()
                val poster = resolveUrl(featured, base)
                add(
                    MovieItem(
                        id = "${sourceId}_wp_${o.optLong("id", link.hashCode().toLong())}",
                        title = cleanMovieTitle(title),
                        pageUrl = link,
                        posterUrl = poster,
                        backdropUrl = poster,
                        year = dateYear,
                        synopsis = excerpt.take(280),
                        sourceId = sourceId
                    )
                )
            }
        }
    }.getOrDefault(emptyList())

    private fun extractDooPlayServerOptions(html: String, base: String): List<MovieServerOption> {
        val out = mutableListOf<MovieServerOption>()
        val liRegex = Regex("""<li[^>]*class=["'][^"']*dooplay_player_option[^"']*["'][^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
        for ((idx, m) in liRegex.findAll(html).withIndex()) {
            val full = m.value
            val postId = Regex("""data-post=["']([^"']+)["']""").find(full)?.groupValues?.getOrNull(1).orEmpty()
            val nume = Regex("""data-nume=["']([^"']+)["']""").find(full)?.groupValues?.getOrNull(1).orEmpty()
            val mediaType = Regex("""data-type=["']([^"']+)["']""").find(full)?.groupValues?.getOrNull(1).orEmpty().ifBlank { "movie" }
            if (postId.isBlank() || nume.isBlank()) continue
            if (nume.equals("trailer", ignoreCase = true)) continue

            val titleSpan = Regex("""<span[^>]*class=["']title["'][^>]*>([\s\S]*?)</span>""").find(full)?.groupValues?.getOrNull(1)
                ?.let { decodeHtml(stripTags(it)).trim() }.orEmpty()
            val serverSpan = Regex("""<span[^>]*class=["']server["'][^>]*>([\s\S]*?)</span>""").find(full)?.groupValues?.getOrNull(1)
                ?.let { decodeHtml(stripTags(it)).trim() }.orEmpty()
            val label = listOf(titleSpan, serverSpan).filter { it.isNotBlank() }.joinToString(" • ")
                .ifBlank { "שרת ${idx + 1}" }

            out.add(
                MovieServerOption(
                    id = "dp_${postId}_$nume",
                    label = label,
                    quality = "HD",
                    langLabel = "עברית",
                    postId = postId,
                    nume = nume,
                    mediaType = mediaType
                )
            )
        }
        return out
    }

    private fun extractInlineIframes(html: String, base: String): List<String> {
        val out = mutableListOf<String>()
        val regex = Regex("""<iframe[^>]+(?:data-src|src)=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        for (m in regex.findAll(html)) {
            val raw = m.groupValues[1].trim()
            if (raw.isBlank() || raw.startsWith("about:") || raw.contains("facebook.com", true) || raw.contains("doubleclick", true) || raw.contains("googlesyndication", true)) {
                continue
            }
            val u = resolveUrl(raw, base)
            if (u.startsWith("http", true)) out.add(u)
        }
        return out.distinct().take(6)
    }

    private fun extractSubtitleUrlsFromHtml(html: String, base: String): List<MovieSubtitleTrack> {
        val found = mutableListOf<MovieSubtitleTrack>()
        val trackRegex = Regex("""<track[^>]+src=["']([^"']+\.(?:vtt|srt)[^"']*)["'][^>]*>""", RegexOption.IGNORE_CASE)
        for ((idx, m) in trackRegex.findAll(html).withIndex()) {
            val u = resolveUrl(m.groupValues[1], base)
            val lbl = Regex("""label=["']([^"']+)["']""").find(m.value)?.groupValues?.getOrNull(1)
                ?.let { decodeHtml(it) } ?: "כתוביות ${idx + 1}"
            found.add(MovieSubtitleTrack(id = "html_sub_$idx", label = lbl, url = u, isFromSource = true))
        }
        val rawSubRegex = Regex("""https?://[^\s"'<>]+\.(?:vtt|srt)(?:\?[^\s"'<>]*)?""", RegexOption.IGNORE_CASE)
        for (m in rawSubRegex.findAll(html)) {
            val u = m.value.replace("\\/", "/")
            if (found.none { it.url == u }) {
                found.add(MovieSubtitleTrack(id = "raw_sub_${u.hashCode()}", label = "כתוביות מהמקור", url = u, isFromSource = true))
            }
        }
        return found.take(6)
    }

    private fun extractCardTitle(block: String): String {
        val patterns = listOf(
            Regex("""<h[23][^>]*>\s*<a[^>]*>([\s\S]*?)</a>\s*</h[23]>""", RegexOption.IGNORE_CASE),
            Regex("""<div[^>]*class=["']title["'][^>]*>\s*<a[^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE),
            Regex("""<img[^>]+alt=["']([^"']{2,120})["']""", RegexOption.IGNORE_CASE),
            Regex("""<a[^>]+title=["']([^"']{2,120})["']""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(block)
            if (m != null) {
                val txt = decodeHtml(stripTags(m.groupValues[1])).trim()
                if (txt.length >= 2) return txt
            }
        }
        return ""
    }

    private fun extractFirstImageSrc(block: String, base: String): String {
        val patterns = listOf(
            Regex("""data-lazy-src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""data-src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(block) ?: continue
            val raw = m.groupValues[1].trim()
            if (raw.isNotBlank() && !raw.startsWith("data:image", true)) {
                return resolveUrl(raw, base)
            }
        }
        return ""
    }

    private fun extractSynopsis(html: String): String {
        val patterns = listOf(
            Regex("""<div[^>]*class=["'][^"']*wp-content[^"']*["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE),
            Regex("""<meta[^>]+(?:name|property)=["'](?:og:description|description)["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(html) ?: continue
            val clean = decodeHtml(stripTags(m.groupValues[1])).replace(Regex("\\s+"), " ").trim()
            if (clean.length >= 20) return clean.take(650)
        }
        return ""
    }

    private fun extractDuration(html: String): String {
        val m = Regex("""class=["']runtime["'][^>]*>([^<]{2,24})<""", RegexOption.IGNORE_CASE).find(html)
        return m?.groupValues?.getOrNull(1)?.let { decodeHtml(it).trim() }.orEmpty()
    }

    private fun extractRating(html: String): String {
        val m = Regex("""(?:itemprop=["']ratingValue["']|class=["']dt_rating_vgs["'])[^>]*>(\d(?:\.\d)?)<""", RegexOption.IGNORE_CASE).find(html)
        return m?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun extractYear(html: String): String {
        val m = Regex("""class=["']date["'][^>]*>[^<]*(19\d{2}|20[0-3]\d)""", RegexOption.IGNORE_CASE).find(html)
        return m?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun extractBackdrop(html: String, base: String): String {
        val m = Regex("""<meta[^>]+property=["']og:image["'][^>]+content=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(html)
        return m?.groupValues?.getOrNull(1)?.let { resolveUrl(it, base) }.orEmpty()
    }

    private fun extractPoster(html: String, base: String): String {
        val posterBlock = Regex("""<div[^>]*class=["']poster["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE).find(html)?.value.orEmpty()
        return if (posterBlock.isNotBlank()) extractFirstImageSrc(posterBlock, base) else ""
    }

    private fun extractGenres(html: String): List<String> {
        val block = Regex("""<div[^>]*class=["']sgeneros["'][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE).find(html)?.value.orEmpty()
        if (block.isBlank()) return emptyList()
        return Regex("""<a[^>]*>([^<]+)</a>""").findAll(block)
            .map { decodeHtml(it.groupValues[1]).trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(5)
            .toList()
    }

    private fun extractCast(html: String): List<String> {
        val names = Regex("""itemprop=["']name["'][^>]*>([^<]{2,40})<""").findAll(html)
            .map { decodeHtml(it.groupValues[1]).trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(8)
            .toList()
        return names
    }

    private fun cleanMovieTitle(raw: String): String {
        return raw
            .replace(Regex("""\s*לצפייה ישירה.*$"""), "")
            .replace(Regex("""\s*\|\s*מתורגם לעברית.*$"""), "")
            .replace(Regex("""\s*-\s*צפייה ישירה.*$"""), "")
            .trim()
            .ifBlank { raw.trim() }
    }

    private fun resolveUrl(raw: String, base: String): String {
        val u = raw.trim().replace("\\/", "/")
        return when {
            u.isBlank() -> ""
            u.startsWith("http://", true) || u.startsWith("https://", true) -> u
            u.startsWith("//") -> "https:$u"
            u.startsWith("/") -> "$base$u"
            else -> "$base/$u"
        }
    }

    private fun stripTags(s: String): String = s.replace(Regex("<[^>]+>"), " ")

    private fun decodeHtml(s: String): String {
        return s
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#8211;", "–")
            .replace("&#8217;", "'")
            .replace("&#8220;", "\"")
            .replace("&#8221;", "\"")
            .replace("&#038;", "&")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
    }
}
