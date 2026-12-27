package com.sonify.app

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

// =====================================================================
// OMNIBEAT SERIES — BRIDGE, DATA MODELS, STORE, REPOSITORY & AI ENGINE
// Shares the exact hardened streaming, security, subtitle & download
// infrastructure of OmniBeatMoviesEngine.
// =====================================================================

object OmniBeatSeriesBridge {
    private val _showSeriesHub = MutableStateFlow(false)
    val showSeriesHub: StateFlow<Boolean> = _showSeriesHub.asStateFlow()

    fun open() {
        _showSeriesHub.value = true
    }

    fun close() {
        _showSeriesHub.value = false
    }
}

data class SeriesEpisode(
    val id: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val pageUrl: String = "",
    val stillUrl: String = "",
    val airDate: String = "",
    val overview: String = "",
    val runtimeLabel: String = ""
)

data class SeriesSeason(
    val seasonNumber: Int,
    val title: String,
    val posterUrl: String = "",
    val year: String = "",
    val pageUrl: String = "",
    val episodes: List<SeriesEpisode> = emptyList()
)

data class SeriesDetailData(
    val series: MovieItem,
    val synopsis: String = "",
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val seasons: List<SeriesSeason> = emptyList(),
    val relatedSeries: List<MovieItem> = emptyList(),
    val imdbId: String = "",
    val tmdbId: String = "",
    val originalTitle: String = "",
    val requiresSourceLogin: Boolean = false,
    val statusLabel: String = ""
)

data class SeriesContinueEntry(
    val series: MovieItem,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val episodeTitle: String = "",
    val episodePageUrl: String = "",
    val positionSec: Long = 0L,
    val durationSec: Long = 0L,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (durationSec > 10L) (positionSec.toFloat() / durationSec.toFloat()).coerceIn(0f, 1f) else 0f
}

val OmniBeatSeriesGenres: List<MovieGenreOption> = listOf(
    MovieGenreOption("all", "הכל", "All", emptyList(), ""),
    MovieGenreOption("drama", "דרמה", "Drama", listOf("דרמה", "דרמות", "drama", "סדרות-דרמה"), ""),
    MovieGenreOption("action", "אקשן והרפתקאות", "Action", listOf("פעולה-והרפתקאות", "אקשן-והרפתקאות", "פעולה", "אקשן", "action-adventure", "action", "adventure", "הרפתקאות"), ""),
    MovieGenreOption("comedy", "קומדיה", "Comedy", listOf("קומדיה", "קומדיות", "comedy", "סדרות-קומדיה"), ""),
    MovieGenreOption("thriller", "מתח ומסתורין", "Mystery", listOf("מסתורין", "מתח", "מתח-ומסתורין", "מותחן", "mystery", "thriller"), ""),
    MovieGenreOption("crime", "פשע", "Crime", listOf("פשע", "crime", "סדרות-פשע"), ""),
    MovieGenreOption("scifi", "מדע בדיוני ופנטזיה", "Sci-Fi & Fantasy", listOf("מדע-בדיוני-ופנטזיה", "מדע-בדיוני", "פנטזיה", "sci-fi-fantasy", "science-fiction", "fantasy"), ""),
    MovieGenreOption("animation", "אנימציה", "Animation", listOf("אנימציה", "אנימה", "מצוירים", "animation", "anime"), ""),
    MovieGenreOption("horror", "אימה", "Horror", listOf("אימה", "horror", "סדרות-אימה"), ""),
    MovieGenreOption("family", "משפחה", "Family", listOf("משפחה", "ילדים", "ילדים-ומשפחה", "family"), ""),
    MovieGenreOption("israeli", "ישראלי", "Israeli", listOf("ישראלי", "ישראליות", "סדרות-ישראליות", "israeli"), "")
)

object OmniBeatSeriesStore {
    private const val PREF_NAME = "omnibeat_series_hub_v1"

    val defaultSources: List<MovieSourceSite> = listOf(
        MovieSourceSite(
            id = "builtin_series_he",
            name = "שרת סדרות מובנה (עברית)",
            baseUrl = "https://4pc.co.il/sdarot",
            languageTag = "HE",
            isBuiltIn = true
        )
    )

    private val _sources = MutableStateFlow(defaultSources)
    val sources: StateFlow<List<MovieSourceSite>> = _sources.asStateFlow()

    private val _activeSourceId = MutableStateFlow(defaultSources.first().id)
    val activeSourceId: StateFlow<String> = _activeSourceId.asStateFlow()

    private val _likedSeries = MutableStateFlow<List<MovieItem>>(emptyList())
    val likedSeries: StateFlow<List<MovieItem>> = _likedSeries.asStateFlow()

    private val _watchlist = MutableStateFlow<List<MovieItem>>(emptyList())
    val watchlist: StateFlow<List<MovieItem>> = _watchlist.asStateFlow()

    private val _continueWatching = MutableStateFlow<List<SeriesContinueEntry>>(emptyList())
    val continueWatching: StateFlow<List<SeriesContinueEntry>> = _continueWatching.asStateFlow()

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
                val customSources = decodeSources(p.getString("custom_sources", "[]").orEmpty())
                _sources.value = (defaultSources + customSources).distinctBy { it.baseUrl.trimEnd('/').lowercase() }
                val savedSrcId = p.getString("active_source_id", defaultSources.first().id).orEmpty()
                if (_sources.value.any { it.id == savedSrcId }) {
                    _activeSourceId.value = savedSrcId
                }
                val rawLiked = decodeSeriesList(p.getString("liked_series_json", "[]").orEmpty())
                val cleanLiked = rawLiked.filterNot { isMovieOnlyItem(it) }
                _likedSeries.value = cleanLiked
                if (cleanLiked.size != rawLiked.size) {
                    p.edit().putString("liked_series_json", encodeSeriesList(cleanLiked)).apply()
                }
                val rawWl = decodeSeriesList(p.getString("watchlist_series_json", "[]").orEmpty())
                val cleanWl = rawWl.filterNot { isMovieOnlyItem(it) }
                _watchlist.value = cleanWl
                if (cleanWl.size != rawWl.size) {
                    p.edit().putString("watchlist_series_json", encodeSeriesList(cleanWl)).apply()
                }
                val rawCw = decodeContinue(p.getString("continue_series_json", "[]").orEmpty())
                val cleanCw = rawCw.filterNot { isMovieOnlyItem(it.series) }
                _continueWatching.value = cleanCw
                if (cleanCw.size != rawCw.size) {
                    p.edit().putString("continue_series_json", encodeContinue(cleanCw)).apply()
                }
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
        if (!OmniBeatSecurityGuard.isSafePublicHttpUrl(cleanUrl)) return null
        val host = runCatching { Uri.parse(cleanUrl).host.orEmpty() }.getOrDefault("")
        if (host.isBlank() || !host.contains(".")) return null

        val cleanName = name.trim().ifBlank { host.removePrefix("www.") }
        val newSrc = MovieSourceSite(
            id = "custom_tv_${host.lowercase().replace(Regex("[^a-z0-9]"), "_")}_${cleanUrl.hashCode()}",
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

    fun toggleLikedSeries(context: Context, series: MovieItem): Boolean {
        ensureLoaded(context)
        val cur = _likedSeries.value
        val exists = cur.any { it.id == series.id || it.pageUrl == series.pageUrl }
        val next = if (exists) {
            cur.filterNot { it.id == series.id || it.pageUrl == series.pageUrl }
        } else {
            (listOf(series.copy(isSeries = true)) + cur).take(120)
        }
        _likedSeries.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("liked_series_json", encodeSeriesList(next)).apply()
        return !exists
    }

    fun toggleWatchlist(context: Context, series: MovieItem): Boolean {
        ensureLoaded(context)
        val cur = _watchlist.value
        val exists = cur.any { it.id == series.id || it.pageUrl == series.pageUrl }
        val next = if (exists) {
            cur.filterNot { it.id == series.id || it.pageUrl == series.pageUrl }
        } else {
            (listOf(series.copy(isSeries = true)) + cur).take(80)
        }
        _watchlist.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("watchlist_series_json", encodeSeriesList(next)).apply()
        return !exists
    }

    fun isMovieOnlyItem(item: MovieItem): Boolean {
        val u = item.pageUrl.lowercase()
        if (u.contains("/movies/") && !u.contains("/tv") && !u.contains("/series/") && !u.contains("/sdarot") && !u.contains("/episodes/")) {
            return true
        }
        val src = item.sourceId.lowercase()
        if (src == "dooplay_milly" && !item.isSeries) return true
        return false
    }

    fun saveEpisodeProgress(
        context: Context,
        series: MovieItem,
        seasonNumber: Int,
        episodeNumber: Int,
        episodeTitle: String,
        episodePageUrl: String,
        positionSec: Long,
        durationSec: Long
    ) {
        if (isMovieOnlyItem(series)) return
        ensureLoaded(context)
        val entry = SeriesContinueEntry(
            series = series.copy(isSeries = true),
            seasonNumber = seasonNumber.coerceAtLeast(1),
            episodeNumber = episodeNumber.coerceAtLeast(1),
            episodeTitle = episodeTitle,
            episodePageUrl = episodePageUrl,
            positionSec = positionSec.coerceAtLeast(0L),
            durationSec = durationSec.coerceAtLeast(0L),
            updatedAtMs = System.currentTimeMillis()
        )
        val next = (listOf(entry) + _continueWatching.value.filterNot {
            it.series.id == series.id || it.series.pageUrl == series.pageUrl || isMovieOnlyItem(it.series)
        }).take(25)
        _continueWatching.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("continue_series_json", encodeContinue(next)).apply()
    }

    fun updateActiveEpisodeProgress(
        context: Context,
        episodeMovie: MovieItem,
        positionSec: Long,
        durationSec: Long,
        seasonNumber: Int = 0,
        episodeNumber: Int = 0
    ) {
        ensureLoaded(context)
        val baseId = episodeMovie.id.replace(Regex("""_s\d+e\d+$""", RegexOption.IGNORE_CASE), "")
        val baseTitle = episodeMovie.title.substringBefore(" • עונה ").trim()
        val cur = _continueWatching.value
        val idx = cur.indexOfFirst { entry ->
            (episodeMovie.pageUrl.isNotBlank() && entry.episodePageUrl == episodeMovie.pageUrl) ||
                entry.series.id == baseId ||
                (baseTitle.isNotBlank() && entry.series.title.equals(baseTitle, ignoreCase = true))
        }
        if (idx < 0) return
        val existing = cur[idx]
        val effSeason = if (seasonNumber > 0) seasonNumber else existing.seasonNumber
        val effEpisode = if (episodeNumber > 0) episodeNumber else existing.episodeNumber
        val episodeChanged = effSeason != existing.seasonNumber || effEpisode != existing.episodeNumber
        val updated = existing.copy(
            seasonNumber = effSeason,
            episodeNumber = effEpisode,
            episodeTitle = if (episodeChanged) "עונה $effSeason • פרק $effEpisode" else existing.episodeTitle,
            positionSec = positionSec.coerceAtLeast(0L),
            durationSec = if (durationSec > 0L) durationSec else if (episodeChanged) 0L else existing.durationSec,
            updatedAtMs = System.currentTimeMillis()
        )
        val next = (listOf(updated) + cur.filterIndexed { i, _ -> i != idx }).take(25)
        _continueWatching.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("continue_series_json", encodeContinue(next)).apply()
    }

    /**
     * Called immediately when an in-player "Next Episode" button or episode switch is detected
     * inside any supported streaming service embed, updating Continue Watching & Last Watched
     * to the newly playing episode instead of the one originally launched from the UI.
     */
    fun updateActiveEpisodeSelection(
        context: Context,
        episodeMovie: MovieItem,
        newSeason: Int,
        newEpisode: Int,
        episodeTitle: String = "",
        episodePageUrl: String = "",
        positionSec: Long = 0L,
        durationSec: Long = 0L
    ) {
        if (newSeason <= 0 || newEpisode <= 0) return
        ensureLoaded(context)
        val baseId = episodeMovie.id.replace(Regex("""_s\d+e\d+$""", RegexOption.IGNORE_CASE), "")
        val baseTitle = episodeMovie.title.substringBefore(" • עונה ").trim()
        val cur = _continueWatching.value
        val idx = cur.indexOfFirst { entry ->
            (episodeMovie.pageUrl.isNotBlank() && entry.episodePageUrl == episodeMovie.pageUrl) ||
                entry.series.id == baseId ||
                (baseTitle.isNotBlank() && entry.series.title.equals(baseTitle, ignoreCase = true))
        }
        val safeTitle = episodeTitle.trim().ifBlank { "עונה $newSeason • פרק $newEpisode" }
        val updated = if (idx >= 0) {
            val existing = cur[idx]
            existing.copy(
                seasonNumber = newSeason,
                episodeNumber = newEpisode,
                episodeTitle = safeTitle,
                episodePageUrl = episodePageUrl.ifBlank {
                    if (newSeason == existing.seasonNumber && newEpisode == existing.episodeNumber) existing.episodePageUrl else ""
                },
                positionSec = positionSec.coerceAtLeast(0L),
                durationSec = durationSec.coerceAtLeast(0L),
                updatedAtMs = System.currentTimeMillis()
            )
        } else {
            SeriesContinueEntry(
                series = episodeMovie.copy(
                    id = baseId.ifBlank { episodeMovie.id },
                    title = baseTitle.ifBlank { episodeMovie.title },
                    isSeries = true
                ),
                seasonNumber = newSeason,
                episodeNumber = newEpisode,
                episodeTitle = safeTitle,
                episodePageUrl = episodePageUrl,
                positionSec = positionSec.coerceAtLeast(0L),
                durationSec = durationSec.coerceAtLeast(0L),
                updatedAtMs = System.currentTimeMillis()
            )
        }
        val next = (listOf(updated) + cur.filterIndexed { i, _ -> i != idx }).take(25)
        _continueWatching.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("continue_series_json", encodeContinue(next)).apply()
    }

    fun removeContinueEntry(context: Context, seriesId: String) {
        ensureLoaded(context)
        val next = _continueWatching.value.filterNot { it.series.id == seriesId }
        _continueWatching.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString("continue_series_json", encodeContinue(next)).apply()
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

    private fun encodeSeries(m: MovieItem): JSONObject = JSONObject().apply {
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
        put("genres", JSONArray(m.genres))
    }

    private fun decodeSeries(o: JSONObject): MovieItem? {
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
            id = o.optString("id").ifBlank { "tv_${page.hashCode()}" },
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
            sourceId = o.optString("sourceId", "builtin_series_he"),
            isSeries = true
        )
    }

    private fun encodeSeriesList(list: List<MovieItem>): String {
        val arr = JSONArray()
        list.forEach { arr.put(encodeSeries(it)) }
        return arr.toString()
    }

    private fun decodeSeriesList(raw: String): List<MovieItem> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { decodeSeries(it)?.let { m -> add(m) } }
            }
        }
    }.getOrDefault(emptyList())

    private fun encodeContinue(list: List<SeriesContinueEntry>): String {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(JSONObject().apply {
                put("series", encodeSeries(e.series))
                put("s", e.seasonNumber)
                put("e", e.episodeNumber)
                put("epTitle", e.episodeTitle)
                put("epUrl", e.episodePageUrl)
                put("pos", e.positionSec)
                put("dur", e.durationSec)
                put("ts", e.updatedAtMs)
            })
        }
        return arr.toString()
    }

    private fun decodeContinue(raw: String): List<SeriesContinueEntry> = runCatching {
        val arr = JSONArray(raw)
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val s = o.optJSONObject("series")?.let { decodeSeries(it) } ?: continue
                add(
                    SeriesContinueEntry(
                        series = s,
                        seasonNumber = o.optInt("s", 1).coerceAtLeast(1),
                        episodeNumber = o.optInt("e", 1).coerceAtLeast(1),
                        episodeTitle = o.optString("epTitle"),
                        episodePageUrl = o.optString("epUrl"),
                        positionSec = o.optLong("pos", 0L),
                        durationSec = o.optLong("dur", 0L),
                        updatedAtMs = o.optLong("ts", 0L)
                    )
                )
            }
        }
    }.getOrDefault(emptyList())
}

// =====================================================================
// SERIES REPOSITORY (DooPlay TV Scraper + Season Posters + TVMaze/Cinemeta Enricher)
// =====================================================================
object OmniBeatSeriesRepository {

    private val metaHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(9, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(ConnectionPool(12, 90, TimeUnit.SECONDS))
            .build()
    }

    suspend fun fetchCatalog(
        source: MovieSourceSite,
        genre: MovieGenreOption = OmniBeatSeriesGenres.first(),
        page: Int = 1
    ): List<MovieItem> = withContext(Dispatchers.IO) {
        val base = source.baseUrl.trimEnd('/')
        val results = mutableListOf<MovieItem>()

        if (genre.key == "all") {
            val urlsToTry = if (page <= 1) {
                listOf("$base/tv/", "$base/tvshows/", "$base/series/", "$base/")
            } else {
                listOf("$base/tv/page/$page/", "$base/tvshows/page/$page/", "$base/series/page/$page/", "$base/page/$page/")
            }
            for (u in urlsToTry) {
                val html = DooPlayMoviesRepository.httpGet(u, referer = "$base/") ?: continue
                val parsed = (
                    DooPlayMoviesRepository.parseDooPlayMovieCards(html, base, source.id, mainArchiveOnly = true)
                        .ifEmpty { DooPlayMoviesRepository.parseDooPlayMovieCards(html, base, source.id, mainArchiveOnly = false) }
                    )
                    .filter { isLikelySeriesCardUrl(it.pageUrl) }
                    .map { cleanSeriesItem(it) }
                if (parsed.isNotEmpty()) {
                    results.addAll(parsed)
                    if (results.size >= 14) break
                }
            }
            if (results.size < 6) {
                val restUrls = listOf(
                    "$base/wp-json/wp/v2/tvshows?per_page=20&page=$page&_embed",
                    "$base/wp-json/wp/v2/posts?per_page=20&page=$page&_embed"
                )
                for (ru in restUrls) {
                    val jsonStr = DooPlayMoviesRepository.httpGet(ru, referer = "$base/") ?: continue
                    val fromRest = DooPlayMoviesRepository.parseWpRestMovies(jsonStr, base, source.id)
                        .map { cleanSeriesItem(it) }
                    if (fromRest.isNotEmpty()) {
                        results.addAll(fromRest)
                        break
                    }
                }
            }
            return@withContext results.distinctBy { it.pageUrl.trimEnd('/').lowercase() }
        }

        // GENRE-SPECIFIC SERIES FETCH: ONLY use real taxonomy archives & WP REST taxonomy IDs —
        // NEVER fall back to `/?s=אימה` (which falsely matches "האימהות הטובות" / "Yummy Mummies"!)
        val matchedTerms = DooPlayGenreResolver.resolveMatchingTerms(base, genre)

        val archiveUrls = buildList {
            for (term in matchedTerms) {
                val cleanLink = term.link.trimEnd('/')
                if (page <= 1) add("$cleanLink/")
                else add("$cleanLink/page/$page/")
            }
            for (slug in genre.slugCandidates) {
                val enc = URLEncoder.encode(slug, "UTF-8")
                if (page <= 1) {
                    add("$base/genre/$enc/")
                    add("$base/genres/$enc/")
                    add("$base/category/$enc/")
                } else {
                    add("$base/genre/$enc/page/$page/")
                    add("$base/genres/$enc/page/$page/")
                }
            }
        }.distinct()

        for (u in archiveUrls) {
            val (finalUrl, html) = DooPlayMoviesRepository.httpGetWithFinalUrl(u, referer = "$base/") ?: continue
            if (!DooPlayMoviesRepository.isTaxonomyArchiveUrl(finalUrl, base)) continue
            val parsed = DooPlayMoviesRepository.parseDooPlayMovieCards(html, base, source.id, mainArchiveOnly = true)
                .filter { isLikelySeriesCardUrl(it.pageUrl) }
                .map { cleanSeriesItem(it).let { s -> if (s.genres.isEmpty()) s.copy(genres = listOf(genre.labelHe)) else s } }
            if (parsed.isNotEmpty()) {
                results.addAll(parsed)
                if (results.size >= 14) break
            }
        }

        // WP REST API strictly verified so unfiltered responses are NEVER accepted
        if (results.size < 6) {
            val termIds = matchedTerms.map { it.id }.filter { it > 0 }.distinct()
            for (tid in termIds) {
                val restUrls = listOf(
                    "$base/wp-json/wp/v2/tvshows?genres=$tid&per_page=20&page=$page&_embed",
                    "$base/wp-json/wp/v2/posts?categories=$tid&per_page=20&page=$page&_embed"
                )
                for (ru in restUrls) {
                    val jsonStr = DooPlayMoviesRepository.httpGet(ru, referer = "$base/") ?: continue
                    val fromRest = DooPlayMoviesRepository.parseWpRestMovies(jsonStr, base, source.id, requiredTermId = tid)
                        .map { cleanSeriesItem(it).let { s -> if (s.genres.isEmpty()) s.copy(genres = listOf(genre.labelHe)) else s } }
                    if (fromRest.isNotEmpty()) {
                        results.addAll(fromRest)
                        break
                    }
                }
                if (results.size >= 14) break
            }
        }

        // Verified curated series fallback (ONLY on page 1 if site has no archive for this genre — e.g. TMDb TV has no Horror taxonomy)
        if (results.isEmpty() && page <= 1) {
            val matchingMood = OmniBeatSeriesMoods.firstOrNull { genre.key == it.genreKeys.firstOrNull() }
                ?: OmniBeatSeriesMoods.firstOrNull { genre.key in it.genreKeys }
            if (matchingMood != null) {
                val curatedResolved = coroutineScope {
                    matchingMood.curatedTitles.take(14).map { (heT, enT) ->
                        async(Dispatchers.IO) {
                            val s1 = searchSeries(source, heT)
                            val hit1 = s1.firstOrNull { DooPlayGenreResolver.isStrictTitleMatch(it.title, it.originalTitle, heT) }
                            if (hit1 != null) return@async hit1.copy(genres = (hit1.genres + genre.labelHe).distinct())
                            val s2 = searchSeries(source, enT)
                            s2.firstOrNull { DooPlayGenreResolver.isStrictTitleMatch(it.title, it.originalTitle, enT) }
                                ?.copy(genres = listOf(genre.labelHe))
                        }
                    }.awaitAll().filterNotNull()
                }
                results.addAll(curatedResolved)
            }
        }

        results.distinctBy { it.pageUrl.trimEnd('/').lowercase() }
    }

    suspend fun searchSeries(source: MovieSourceSite, query: String): List<MovieItem> = withContext(Dispatchers.IO) {
        val cleanQ = query.trim()
        if (cleanQ.isBlank()) return@withContext emptyList()
        val base = source.baseUrl.trimEnd('/')
        val enc = URLEncoder.encode(cleanQ, "UTF-8")
        val collected = mutableListOf<MovieItem>()

        DooPlayMoviesRepository.httpGet("$base/wp-json/dooplay/search/?keyword=$enc", referer = "$base/")?.let { raw ->
            collected.addAll(
                DooPlayMoviesRepository.parseDooPlayJsonSearch(raw, base, source.id)
                    .filter { isLikelySeriesCardUrl(it.pageUrl) }
                    .map { cleanSeriesItem(it) }
            )
        }

        DooPlayMoviesRepository.httpGet("$base/?s=$enc", referer = "$base/")?.let { html ->
            val fromSearchBoxes = DooPlayMoviesRepository.parseDooPlaySearchHtml(html, base, source.id)
                .filter { isLikelySeriesCardUrl(it.pageUrl) }
                .map { cleanSeriesItem(it) }
            if (fromSearchBoxes.isNotEmpty()) {
                collected.addAll(fromSearchBoxes)
            } else {
                collected.addAll(
                    DooPlayMoviesRepository.parseDooPlayMovieCards(html, base, source.id, mainArchiveOnly = true)
                        .filter { isLikelySeriesCardUrl(it.pageUrl) }
                        .map { cleanSeriesItem(it) }
                )
            }
        }

        if (collected.isEmpty()) {
            DooPlayMoviesRepository.httpGet("$base/wp-json/wp/v2/tvshows?search=$enc&per_page=18&_embed", referer = "$base/")?.let { raw ->
                collected.addAll(DooPlayMoviesRepository.parseWpRestMovies(raw, base, source.id).map { cleanSeriesItem(it) })
            }
        }

        OmniBeatCatalogFilterEngine.rankAndFilterSearchResults(
            items = collected,
            query = cleanQ,
            isSeriesSearch = true
        )
    }

    suspend fun fetchSeriesDetails(series: MovieItem, source: MovieSourceSite): SeriesDetailData = withContext(Dispatchers.IO) {
        val base = source.baseUrl.trimEnd('/')
        val html = DooPlayMoviesRepository.httpGet(series.pageUrl, referer = "$base/")

        val synopsis = html?.let { DooPlayMoviesRepository.extractSynopsis(it) }.orEmpty().ifBlank { series.synopsis }
        val rating = html?.let { DooPlayMoviesRepository.extractRating(it) }.orEmpty().ifBlank { series.rating }
        val year = html?.let { DooPlayMoviesRepository.extractYear(it) }.orEmpty().ifBlank { series.year }
        val originalTitle = (
            html?.let { extractSeriesOriginalTitle(it) }.orEmpty()
                .ifBlank { html?.let { DooPlayMoviesRepository.extractOriginalTitle(it) }.orEmpty() }
                .ifBlank { series.originalTitle }
                .ifBlank { DooPlayMoviesRepository.extractEnglishSlugFromUrl(series.pageUrl) }
            )
        val backdrop = html?.let { DooPlayMoviesRepository.extractBackdrop(it, base) }.orEmpty()
            .ifBlank { series.backdropUrl.ifBlank { series.posterUrl } }
        val poster = html?.let { DooPlayMoviesRepository.extractPoster(it, base) }.orEmpty()
            .ifBlank { series.posterUrl }
        val genres = html?.let { DooPlayMoviesRepository.extractGenres(it) }.orEmpty().ifEmpty { series.genres }
        val cast = html?.let { DooPlayMoviesRepository.extractCast(it) }.orEmpty()
        val related = html?.let {
            DooPlayMoviesRepository.parseDooPlayMovieCards(it, base, source.id)
                .filter { card -> isLikelySeriesCardUrl(card.pageUrl) && !card.pageUrl.equals(series.pageUrl, true) }
                .map { card -> cleanSeriesItem(card) }
                .take(10)
        }.orEmpty()

        var imdbId = html?.let { DooPlayMoviesRepository.extractImdbId(it) }.orEmpty()
        var tmdbId = html?.let { DooPlayMoviesRepository.extractTmdbId(it) }.orEmpty()

        // 1. Parse Seasons & Episodes directly from DooPlay HTML
        val htmlSeasons = if (html != null) parseDooPlaySeasonsAndEpisodes(html, base, series.id, poster) else emptyList()

        // 2. Resolve IMDb & TMDb IDs accurately for TV series
        if (imdbId.isBlank() || tmdbId.isBlank()) {
            val (resImdb, resTmdb) = DooPlayMoviesRepository.resolveMediaIdsBest(
                originalTitle = originalTitle,
                hebrewTitle = series.title,
                year = year,
                isSeries = true,
                existingImdb = imdbId,
                existingTmdb = tmdbId
            )
            if (imdbId.isBlank()) imdbId = resImdb
            if (tmdbId.isBlank()) tmdbId = resTmdb
        }

        // 3. Enrich official per-season posters & full episode metadata via TVMaze & Cinemeta (parallel)
        val enrichedSeasons = enrichSeasonsWithPostersAndMetadata(
            htmlSeasons = htmlSeasons,
            imdbId = imdbId,
            seriesId = series.id,
            fallbackPoster = poster,
            fallbackBackdrop = backdrop
        )

        val finalSeasons = if (enrichedSeasons.isNotEmpty()) {
            enrichedSeasons
        } else {
            // Safe Season 1 placeholder when neither HTML nor public catalogs list episodes yet
            listOf(
                SeriesSeason(
                    seasonNumber = 1,
                    title = "עונה 1",
                    posterUrl = poster,
                    year = year,
                    episodes = (1..8).map { epNum ->
                        SeriesEpisode(
                            id = "${series.id}_s1e$epNum",
                            seasonNumber = 1,
                            episodeNumber = epNum,
                            title = "פרק $epNum",
                            stillUrl = backdrop.ifBlank { poster }
                        )
                    }
                )
            )
        }

        val enrichedSeries = cleanSeriesItem(
            series.copy(
                originalTitle = originalTitle,
                posterUrl = poster,
                backdropUrl = backdrop,
                year = year,
                rating = rating,
                synopsis = synopsis,
                genres = genres,
                isSeries = true
            )
        )

        SeriesDetailData(
            series = enrichedSeries,
            synopsis = synopsis,
            genres = genres,
            cast = cast,
            seasons = finalSeasons,
            relatedSeries = related,
            imdbId = imdbId,
            tmdbId = tmdbId,
            originalTitle = originalTitle,
            requiresSourceLogin = false
        )
    }

    /**
     * Resolves all streaming servers (source direct servers + exact S/E HD embed servers + offscreen extractor)
     * and returns a MovieDetailData ready for OmniBeatMovieCinemaPlayer & OmniBeatMovieDownloadManager!
     */
    suspend fun fetchEpisodePlaybackDetail(
        seriesDetail: SeriesDetailData,
        season: SeriesSeason,
        episode: SeriesEpisode,
        source: MovieSourceSite
    ): MovieDetailData = withContext(Dispatchers.IO) {
        val base = source.baseUrl.trimEnd('/')
        val sNum = season.seasonNumber.coerceAtLeast(1)
        val eNum = episode.episodeNumber.coerceAtLeast(1)
        val series = seriesDetail.series

        val epTitleFormatted = buildString {
            append(series.title)
            append(" • עונה ").append(sNum).append(" פרק ").append(eNum)
            val cleanEpName = episode.title.trim()
            if (cleanEpName.isNotBlank() &&
                !cleanEpName.equals("פרק $eNum", true) &&
                !cleanEpName.equals("Episode $eNum", true) &&
                !cleanEpName.contains(series.title, true)
            ) {
                append(" - ").append(cleanEpName.take(40))
            }
        }

        val epPageUrl = episode.pageUrl.ifBlank { series.pageUrl }
        val episodeMovieItem = MovieItem(
            id = "${series.id}_s${sNum}e${eNum}",
            title = epTitleFormatted,
            originalTitle = seriesDetail.originalTitle.ifBlank { series.originalTitle },
            pageUrl = epPageUrl,
            posterUrl = episode.stillUrl.ifBlank { season.posterUrl }.ifBlank { series.posterUrl },
            backdropUrl = episode.stillUrl.ifBlank { series.backdropUrl }.ifBlank { series.posterUrl },
            year = series.year,
            rating = series.rating,
            quality = "HD",
            durationLabel = episode.runtimeLabel,
            synopsis = episode.overview.ifBlank { seriesDetail.synopsis },
            genres = seriesDetail.genres,
            sourceId = source.id,
            isSeries = true
        )

        val resolvedServers = mutableListOf<MovieServerOption>()
        var epSubs: List<MovieSubtitleTrack> = emptyList()
        var epHasLoginWall = false
        var epHasVisibleDrive = false
        var epHasSourcePlayerShell = false

        // 1. Scrape episode page on the active source if we have an episode URL
        if (episode.pageUrl.isNotBlank() && OmniBeatSecurityGuard.isSafePublicHttpUrl(episode.pageUrl)) {
            val epHtml = DooPlayMoviesRepository.httpGet(episode.pageUrl, referer = series.pageUrl)
            if (epHtml != null) {
                epHasLoginWall = DooPlayMoviesRepository.hasPageLoginWall(epHtml)
                epHasVisibleDrive = epHtml.contains("מחפש קישורים ב") ||
                    epHtml.contains("drive.google.com/file/d/", true) ||
                    epHtml.contains("drive.usercontent.google.com", true)
                epHasSourcePlayerShell = epHasVisibleDrive ||
                    epHtml.contains("dooplay_player_option", true) ||
                    epHtml.contains("<video", true)

                DooPlayMoviesRepository.extractDirectDriveAndStreamLinks(epHtml, base).forEach { srv ->
                    if (resolvedServers.none {
                            it.directStreamUrl.equals(srv.directStreamUrl, true) &&
                                it.embedUrl.equals(srv.embedUrl, true)
                        }
                    ) {
                        resolvedServers.add(srv)
                    }
                }

                val rawOpts = DooPlayMoviesRepository.extractDooPlayServerOptions(epHtml, base)
                for ((idx, srv) in rawOpts.withIndex()) {
                    if (srv.directStreamUrl.isNotBlank()) {
                        resolvedServers.add(srv)
                    } else if (srv.embedUrl.isNotBlank() && DooPlayMoviesRepository.isValidExternalPlayerUrl(srv.embedUrl, base)) {
                        resolvedServers.add(srv)
                    } else if (srv.postId.isNotBlank() && idx < 4) {
                        val tvSrv = if (srv.mediaType == "movie") srv.copy(mediaType = "tv") else srv
                        val resolvedUrl = DooPlayMoviesRepository.resolveDooPlayEmbedUrl(base, tvSrv, episode.pageUrl)
                        if (resolvedUrl.isNotBlank() && DooPlayMoviesRepository.isValidExternalPlayerUrl(resolvedUrl, base)) {
                            resolvedServers.add(tvSrv.copy(embedUrl = resolvedUrl))
                        }
                    }
                }

                DooPlayMoviesRepository.extractInlineIframes(epHtml, base).forEachIndexed { idx, iframeUrl ->
                    if (DooPlayMoviesRepository.isValidExternalPlayerUrl(iframeUrl, base) &&
                        resolvedServers.none { it.embedUrl.equals(iframeUrl, true) }
                    ) {
                        resolvedServers.add(
                            MovieServerOption(
                                id = "ep_iframe_$idx",
                                label = "שרת מקור ${resolvedServers.size + 1} (עברית)",
                                quality = "HD",
                                langLabel = "עברית",
                                embedUrl = iframeUrl
                            )
                        )
                    }
                }

                epSubs = DooPlayMoviesRepository.extractSubtitleUrlsFromHtml(epHtml, base)
            }
        }

        val hasDirectHebrewSource = resolvedServers.isNotEmpty()

        // 2. Clean fullscreen Direct HD TV Embed servers for exact Season & Episode
        val directTvEmbeds = buildDirectEpisodeEmbedServers(
            imdbId = seriesDetail.imdbId,
            tmdbId = seriesDetail.tmdbId,
            seasonNumber = sNum,
            episodeNumber = eNum
        )
        directTvEmbeds.forEach { srv ->
            if (resolvedServers.none { it.embedUrl.equals(srv.embedUrl, true) }) {
                resolvedServers.add(srv)
            }
        }

        // 3. Keep source-site offscreen Drive/direct extractor active whenever the episode page is NOT behind a login wall
        if (!hasDirectHebrewSource && !epHasLoginWall && episode.pageUrl.isNotBlank() && (epHasSourcePlayerShell || resolvedServers.isEmpty())) {
            val headlessOpt = MovieServerOption(
                id = "headless_tv_extractor_s${sNum}e${eNum}",
                label = "שרת מקור / Google Drive (עברית)",
                quality = "HD",
                langLabel = "עברית",
                embedUrl = episode.pageUrl,
                isHeadlessPageExtractor = true
            )
            if (epHasVisibleDrive) {
                resolvedServers.add(0, headlessOpt)
            } else {
                resolvedServers.add(headlessOpt)
            }
        }

        val filterRes = OmniBeatServerHealthEngine.filterAndRankServersDetailed(
            servers = resolvedServers,
            referer = epPageUrl,
            sourceBaseUrl = base
        )

        MovieDetailData(
            movie = episodeMovieItem,
            synopsis = episode.overview.ifBlank { seriesDetail.synopsis },
            durationLabel = episode.runtimeLabel,
            cast = seriesDetail.cast,
            genres = seriesDetail.genres,
            servers = filterRes.servers,
            detectedSubtitles = epSubs,
            requiresSourceLogin = false,
            imdbId = seriesDetail.imdbId,
            tmdbId = seriesDetail.tmdbId,
            originalTitle = seriesDetail.originalTitle,
            isFallbackWebPageOnly = directTvEmbeds.isEmpty() && !hasDirectHebrewSource,
            seasonNumber = sNum,
            episodeNumber = eNum,
            filteredServersCount = filterRes.filteredOutCount
        )
    }

    private fun buildDirectEpisodeEmbedServers(
        imdbId: String,
        tmdbId: String,
        seasonNumber: Int,
        episodeNumber: Int
    ): List<MovieServerOption> {
        val out = mutableListOf<MovieServerOption>()
        val s = seasonNumber.coerceAtLeast(1)
        val e = episodeNumber.coerceAtLeast(1)
        val bestAnyId = tmdbId.ifBlank { imdbId }
        val bestImdbFirst = imdbId.ifBlank { tmdbId }
        if (bestAnyId.isBlank()) return out

        fun addSrv(id: String, name: String, url: String, langLabel: String = "נגן ישיר") {
            if (url.isNotBlank() && out.none { it.embedUrl.equals(url, ignoreCase = true) }) {
                out.add(
                    MovieServerOption(
                        id = id,
                        label = "שרת ישיר ${out.size + 1} ($name)",
                        quality = "HD",
                        langLabel = langLabel,
                        embedUrl = url
                    )
                )
            }
        }

        addSrv("tv_vidsrcme_${bestImdbFirst}_${s}_$e", "VidSrc ME", "https://vidsrcme.ru/embed/tv/$bestImdbFirst/$s/$e?ds_lang=he")
        if (tmdbId.isNotBlank()) {
            addSrv("tv_pstream_${tmdbId}_${s}_$e", "PStream HD", "https://iframe.pstream.org/embed/tmdb-tv-$tmdbId/$s/$e")
            addSrv("tv_vidfast_${tmdbId}_${s}_$e", "VidFast Pro", "https://vidfast.pro/tv/$tmdbId/$s/$e?autoPlay=true&nextButton=true&autoNext=true")
            addSrv("tv_vidplus_${tmdbId}_${s}_$e", "VidPlus Pro", "https://player.vidplus.to/embed/tv/$tmdbId/$s/$e?autoplay=true&nextbutton=true")
            addSrv("tv_videasy_${tmdbId}_${s}_$e", "Videasy HD", "https://player.videasy.net/tv/$tmdbId/$s/$e?nextEpisode=true&episodeSelector=true")
            addSrv("tv_vidlink_${tmdbId}_${s}_$e", "VidLink Pro", "https://vidlink.pro/tv/$tmdbId/$s/$e?nextbutton=true")
            addSrv("tv_vidora_${tmdbId}_${s}_$e", "VidOra HD", "https://vidora.su/tv/$tmdbId/$s/$e?autoplay=true&autonextepisode=true")
            addSrv("tv_vidzee_${tmdbId}_${s}_$e", "VidZee 4K", "https://player.vidzee.wtf/embed/tv/$tmdbId/$s/$e")
            addSrv("tv_vidnest_${tmdbId}_${s}_$e", "VidNest HD", "https://vidnest.fun/tv/$tmdbId/$s/$e")
            addSrv("tv_rivestream_${tmdbId}_${s}_$e", "RiveStream", "https://rivestream.org/embed?type=tv&id=$tmdbId&season=$s&episode=$e")
            addSrv("tv_vixsrc_${tmdbId}_${s}_$e", "VixSrc HD", "https://vixsrc.to/tv/$tmdbId/$s/$e")
            addSrv("tv_111movies_${tmdbId}_${s}_$e", "111Movies HD", "https://111movies.com/tv/$tmdbId/$s/$e")
            addSrv("tv_vidsrccc_${tmdbId}_${s}_$e", "VidSrc CC", "https://vidsrc.cc/v2/embed/tv/$tmdbId/$s/$e")
            addSrv("tv_vidsrcsu_${tmdbId}_${s}_$e", "VidSrc SU", "https://vidsrc.su/embed/tv/$tmdbId/$s/$e")
            addSrv("tv_vidjoy_${tmdbId}_${s}_$e", "VidJoy Pro", "https://vidjoy.pro/embed/tv/$tmdbId/$s/$e")
            addSrv("tv_vidrock_${tmdbId}_${s}_$e", "VidRock HD", "https://vidrock.net/tv/$tmdbId/$s/$e")
            addSrv("tv_autoembedco_${tmdbId}_${s}_$e", "AutoEmbed CO", "https://autoembed.co/tv/tmdb/$tmdbId-$s-$e")
            addSrv("tv_smashy_live_${tmdbId}_${s}_$e", "SmashyStream", "https://embed.smashystream.com/playere.php?tmdb=$tmdbId&season=$s&episode=$e")
        }
        addSrv("tv_vidsrcto_${bestAnyId}_${s}_$e", "VidSrc TO", "https://vidsrc.to/embed/tv/$bestAnyId/$s/$e")
        addSrv("tv_vidsrcpm_${bestAnyId}_${s}_$e", "VidSrc PM", "https://vidsrc.pm/embed/tv/$bestAnyId/$s/$e")
        addSrv("tv_vidsrcpro_${bestAnyId}_${s}_$e", "VidSrc Pro", "https://vidsrc.pro/embed/tv/$bestAnyId/$s/$e")
        addSrv("tv_nontongo_${bestAnyId}_${s}_$e", "NontonGo HD", "https://www.nontongo.win/embed/tv/$bestAnyId/$s/$e")
        val multiEmbedUrl = buildString {
            append("https://multiembed.mov/directstream.php?video_id=").append(bestImdbFirst)
            if (!bestImdbFirst.startsWith("tt")) append("&tmdb=1")
            append("&s=").append(s).append("&e=").append(e)
        }
        addSrv("tv_multiembed_${bestImdbFirst}_${s}_$e", "MultiEmbed", multiEmbedUrl, "גיבוי")
        addSrv("tv_2embed_${bestImdbFirst}_${s}_$e", "2Embed HD", "https://www.2embed.cc/embedtv/$bestImdbFirst&s=$s&e=$e", "גיבוי")
        addSrv("tv_2embedskin_${bestImdbFirst}_${s}_$e", "2Embed Skin", "https://www.2embed.skin/embedtv/$bestImdbFirst&s=$s&e=$e", "גיבוי")
        if (tmdbId.isNotBlank()) {
            addSrv("tv_vidsrcvip_${tmdbId}_${s}_$e", "VidSrc VIP", "https://vidsrc.vip/embed/tv/$tmdbId/$s/$e", "גיבוי")
            addSrv("tv_moviesapito_${tmdbId}_${s}_$e", "MoviesAPI TO", "https://moviesapi.to/tv/$tmdbId-$s-$e", "גיבוי")
        }
        addSrv("tv_hnembed_${bestImdbFirst}_${s}_$e", "HnEmbed", "https://hnembed.cc/embed/tv/$bestImdbFirst/$s/$e", "גיבוי")
        addSrv("tv_vidsrcxyz_${bestImdbFirst}_${s}_$e", "VidSrc XYZ", "https://vidsrc.xyz/embed/tv/$bestImdbFirst/$s/$e", "גיבוי")
        addSrv("tv_vidsrcembed_${bestImdbFirst}_${s}_$e", "VidSrc Embed", "https://vidsrc-embed.ru/embed/tv/$bestImdbFirst/$s/$e?ds_lang=he", "גיבוי")
        addSrv("tv_vidsrcembedsu_${bestImdbFirst}_${s}_$e", "VidSrc Embed SU", "https://vidsrc-embed.su/embed/tv/$bestImdbFirst/$s/$e?ds_lang=he", "גיבוי")
        return out
    }

    private fun parseDooPlaySeasonsAndEpisodes(
        html: String,
        base: String,
        seriesId: String,
        defaultPoster: String
    ): List<SeriesSeason> {
        val seasonsMap = LinkedHashMap<Int, SeriesSeason>()

        // Pattern A: Standard DooPlay <div class="se-c"> season blocks
        val seBlocks = html.split(Regex("""<div[^>]*class=["'][^"']*\bse-c\b[^"']*["'][^>]*>""", RegexOption.IGNORE_CASE))
        if (seBlocks.size > 1) {
            for (blockIdx in 1 until seBlocks.size) {
                val block = seBlocks[blockIdx].take(90_000)
                val seasonNum = Regex("""<span[^>]*class=["'][^"']*\bse-t\b[^"']*["'][^>]*>\s*(\d{1,3})\s*</span>""", RegexOption.IGNORE_CASE)
                    .find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: Regex("""עונה\s*(\d{1,3})""").find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: blockIdx
                if (seasonNum <= 0) continue

                val seasonTitle = Regex("""<span[^>]*class=["'][^"']*\btitle\b[^"']*["'][^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
                    .find(block)?.groupValues?.getOrNull(1)
                    ?.let { DooPlayMoviesRepository.decodeHtml(DooPlayMoviesRepository.stripTags(it)).trim() }
                    ?.ifBlank { "עונה $seasonNum" } ?: "עונה $seasonNum"

                val seasonYear = Regex("""\b(19\d{2}|20[0-3]\d)\b""").find(block.take(800))?.groupValues?.getOrNull(1).orEmpty()

                val epList = mutableListOf<SeriesEpisode>()
                val epLiRegex = Regex("""<li\b[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
                val epContainer = Regex("""<ul[^>]*class=["'][^"']*episodios[^"']*["'][^>]*>([\s\S]*?)</ul>""", RegexOption.IGNORE_CASE)
                    .find(block)?.groupValues?.getOrNull(1) ?: block

                for ((liIdx, m) in epLiRegex.findAll(epContainer).withIndex()) {
                    val li = m.groupValues[1]
                    val linkM = Regex("""<a[^>]+href=["']([^"']+)["']""", RegexOption.IGNORE_CASE).find(li) ?: continue
                    val epUrl = DooPlayMoviesRepository.resolveUrl(linkM.groupValues[1], base)
                    if (epUrl.isBlank() || epUrl.contains("/genre/", true)) continue

                    val numPair = Regex("""class=["'][^"']*numerando[^"']*["'][^>]*>\s*(\d{1,3})\s*[-–xX:]\s*(\d{1,4})""", RegexOption.IGNORE_CASE).find(li)
                    val epSeason = numPair?.groupValues?.getOrNull(1)?.toIntOrNull() ?: seasonNum
                    val epNum = numPair?.groupValues?.getOrNull(2)?.toIntOrNull()
                        ?: Regex("""(?:פרק|episode|ep\.?)\s*(\d{1,4})""", RegexOption.IGNORE_CASE).find(li)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        ?: (liIdx + 1)

                    val rawTitle = Regex("""class=["'][^"']*episodiotitle[^"']*["'][^>]*>[\s\S]*?<a[^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
                        .find(li)?.groupValues?.getOrNull(1)
                        ?.let { DooPlayMoviesRepository.decodeHtml(DooPlayMoviesRepository.stripTags(it)).trim() }
                        ?.ifBlank { "פרק $epNum" } ?: "פרק $epNum"

                    val still = extractFirstImgFromHtml(li, base)
                    val dateStr = Regex("""class=["'][^"']*date[^"']*["'][^>]*>([^<]{2,32})<""", RegexOption.IGNORE_CASE)
                        .find(li)?.groupValues?.getOrNull(1)?.let { DooPlayMoviesRepository.decodeHtml(it).trim() }.orEmpty()

                    epList.add(
                        SeriesEpisode(
                            id = "${seriesId}_s${epSeason}e${epNum}",
                            seasonNumber = epSeason,
                            episodeNumber = epNum,
                            title = rawTitle,
                            pageUrl = epUrl,
                            stillUrl = still,
                            airDate = dateStr
                        )
                    )
                }

                val existing = seasonsMap[seasonNum]
                val mergedEps = ((existing?.episodes.orEmpty()) + epList)
                    .distinctBy { it.episodeNumber }
                    .sortedBy { it.episodeNumber }
                seasonsMap[seasonNum] = SeriesSeason(
                    seasonNumber = seasonNum,
                    title = seasonTitle,
                    posterUrl = defaultPoster,
                    year = seasonYear,
                    episodes = mergedEps
                )
            }
        }

        // Pattern B: Direct /episodes/ or /seasons/ links in HTML if DooPlay se-c wasn't present
        if (seasonsMap.isEmpty()) {
            val epHrefRegex = Regex("""<a[^>]+href=["']([^"']*(?:/episodes/|/episode/|season[-_]\d+|s\d+e\d+)[^"']*)["'][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
            for (m in epHrefRegex.findAll(html)) {
                val u = DooPlayMoviesRepository.resolveUrl(m.groupValues[1], base)
                val lbl = DooPlayMoviesRepository.decodeHtml(DooPlayMoviesRepository.stripTags(m.groupValues[2])).trim()
                val seMatch = Regex("""(\d{1,2})\s*[xX]\s*(\d{1,3})|[sS](\d{1,2})[eE](\d{1,3})|(\d{1,2})-(\d{1,3})/?$""").find(u)
                    ?: Regex("""עונה\s*(\d{1,2})\s*פרק\s*(\d{1,3})""").find(lbl)
                val sNum = seMatch?.let {
                    it.groupValues[1].ifBlank { it.groupValues[3] }.ifBlank { it.groupValues[5] }.toIntOrNull()
                } ?: 1
                val eNum = seMatch?.let {
                    it.groupValues[2].ifBlank { it.groupValues[4] }.ifBlank { it.groupValues[6] }.toIntOrNull()
                } ?: continue
                if (sNum <= 0 || eNum <= 0) continue

                val prev = seasonsMap[sNum]
                val ep = SeriesEpisode(
                    id = "${seriesId}_s${sNum}e${eNum}",
                    seasonNumber = sNum,
                    episodeNumber = eNum,
                    title = lbl.ifBlank { "פרק $eNum" },
                    pageUrl = u
                )
                val nextEps = ((prev?.episodes.orEmpty()) + ep).distinctBy { it.episodeNumber }.sortedBy { it.episodeNumber }
                seasonsMap[sNum] = SeriesSeason(
                    seasonNumber = sNum,
                    title = "עונה $sNum",
                    posterUrl = defaultPoster,
                    episodes = nextEps
                )
            }
        }

        return seasonsMap.values.sortedBy { it.seasonNumber }
    }

    private suspend fun enrichSeasonsWithPostersAndMetadata(
        htmlSeasons: List<SeriesSeason>,
        imdbId: String,
        seriesId: String,
        fallbackPoster: String,
        fallbackBackdrop: String
    ): List<SeriesSeason> = coroutineScope {
        if (!imdbId.startsWith("tt")) return@coroutineScope htmlSeasons

        val tvmazeDeferred = async(Dispatchers.IO) { fetchTvMazeSeasonsAndEpisodes(imdbId, seriesId) }
        val cinemetaDeferred = async(Dispatchers.IO) { fetchCinemetaSeasonsAndEpisodes(imdbId, seriesId) }

        val tvmazeSeasons = tvmazeDeferred.await()
        val cinemetaSeasons = cinemetaDeferred.await()

        val allSeasonNums = (
            htmlSeasons.map { it.seasonNumber } +
                tvmazeSeasons.map { it.seasonNumber } +
                cinemetaSeasons.map { it.seasonNumber }
            ).filter { it > 0 }.distinct().sorted()

        if (allSeasonNums.isEmpty()) return@coroutineScope htmlSeasons

        val htmlByNum = htmlSeasons.associateBy { it.seasonNumber }
        val tvMazeByNum = tvmazeSeasons.associateBy { it.seasonNumber }
        val cinemetaByNum = cinemetaSeasons.associateBy { it.seasonNumber }

        allSeasonNums.map { sNum ->
            val hs = htmlByNum[sNum]
            val ts = tvMazeByNum[sNum]
            val cs = cinemetaByNum[sNum]

            // Prioritize official per-season poster from TVMaze, then HTML, then series poster!
            val seasonPoster = ts?.posterUrl.orEmpty()
                .ifBlank { hs?.posterUrl.orEmpty().takeIf { it != fallbackPoster }.orEmpty() }
                .ifBlank { fallbackPoster }
            val seasonYear = hs?.year.orEmpty().ifBlank { ts?.year.orEmpty() }.ifBlank { cs?.year.orEmpty() }
            val seasonTitle = hs?.title.orEmpty().ifBlank { "עונה $sNum" }

            val allEpNums = (
                hs?.episodes.orEmpty().map { it.episodeNumber } +
                    ts?.episodes.orEmpty().map { it.episodeNumber } +
                    cs?.episodes.orEmpty().map { it.episodeNumber }
                ).filter { it > 0 }.distinct().sorted()

            val hEpMap = hs?.episodes.orEmpty().associateBy { it.episodeNumber }
            val tEpMap = ts?.episodes.orEmpty().associateBy { it.episodeNumber }
            val cEpMap = cs?.episodes.orEmpty().associateBy { it.episodeNumber }

            val mergedEpisodes = allEpNums.map { eNum ->
                val he = hEpMap[eNum]
                val te = tEpMap[eNum]
                val ce = cEpMap[eNum]

                val epTitle = he?.title?.takeIf { it.isNotBlank() && !it.equals("פרק $eNum", true) && !it.equals("Episode $eNum", true) }
                    ?: te?.title?.takeIf { it.isNotBlank() }
                    ?: ce?.title?.takeIf { it.isNotBlank() }
                    ?: he?.title?.takeIf { it.isNotBlank() }
                    ?: "פרק $eNum"

                val epStill = he?.stillUrl.orEmpty()
                    .ifBlank { te?.stillUrl.orEmpty() }
                    .ifBlank { ce?.stillUrl.orEmpty() }
                    .ifBlank { seasonPoster.ifBlank { fallbackBackdrop } }

                val epDate = he?.airDate.orEmpty()
                    .ifBlank { te?.airDate.orEmpty() }
                    .ifBlank { ce?.airDate.orEmpty() }

                val epOverview = he?.overview.orEmpty()
                    .ifBlank { te?.overview.orEmpty() }
                    .ifBlank { ce?.overview.orEmpty() }

                SeriesEpisode(
                    id = "${seriesId}_s${sNum}e${eNum}",
                    seasonNumber = sNum,
                    episodeNumber = eNum,
                    title = epTitle,
                    pageUrl = he?.pageUrl.orEmpty(),
                    stillUrl = epStill,
                    airDate = epDate,
                    overview = epOverview,
                    runtimeLabel = te?.runtimeLabel.orEmpty()
                )
            }

            SeriesSeason(
                seasonNumber = sNum,
                title = seasonTitle,
                posterUrl = seasonPoster,
                year = seasonYear,
                pageUrl = hs?.pageUrl.orEmpty(),
                episodes = mergedEpisodes
            )
        }.filter { it.episodes.isNotEmpty() }
    }

    private fun fetchTvMazeSeasonsAndEpisodes(imdbId: String, seriesId: String): List<SeriesSeason> {
        val lookupRaw = metaGet("https://api.tvmaze.com/lookup/shows?imdb=$imdbId") ?: return emptyList()
        val showId = runCatching { JSONObject(lookupRaw).optInt("id", 0) }.getOrDefault(0)
        if (showId <= 0) return emptyList()

        val seasonsRaw = metaGet("https://api.tvmaze.com/shows/$showId/seasons")
        val episodesRaw = metaGet("https://api.tvmaze.com/shows/$showId/episodes")

        val seasonPosters = HashMap<Int, String>()
        val seasonYears = HashMap<Int, String>()
        if (!seasonsRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(seasonsRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val num = o.optInt("number", 0)
                    if (num <= 0) continue
                    val img = o.optJSONObject("image")
                    val poster = img?.optString("original").orEmpty().ifBlank { img?.optString("medium").orEmpty() }
                    if (poster.startsWith("http", true)) seasonPosters[num] = poster
                    val prem = o.optString("premiereDate").take(4)
                    if (prem.length == 4) seasonYears[num] = prem
                }
            }
        }

        val epsBySeason = LinkedHashMap<Int, MutableList<SeriesEpisode>>()
        if (!episodesRaw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(episodesRaw)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val sNum = o.optInt("season", 0)
                    val eNum = o.optInt("number", 0)
                    if (sNum <= 0 || eNum <= 0) continue
                    val img = o.optJSONObject("image")
                    val still = img?.optString("medium").orEmpty().ifBlank { img?.optString("original").orEmpty() }
                    val summary = DooPlayMoviesRepository.decodeHtml(DooPlayMoviesRepository.stripTags(o.optString("summary"))).trim().take(260)
                    val rt = o.optInt("runtime", 0).takeIf { it > 0 }?.let { "${it}m" }.orEmpty()
                    val ep = SeriesEpisode(
                        id = "${seriesId}_tvm_s${sNum}e${eNum}",
                        seasonNumber = sNum,
                        episodeNumber = eNum,
                        title = o.optString("name").trim().ifBlank { "פרק $eNum" },
                        stillUrl = still,
                        airDate = o.optString("airdate").trim(),
                        overview = summary,
                        runtimeLabel = rt
                    )
                    epsBySeason.getOrPut(sNum) { mutableListOf() }.add(ep)
                }
            }
        }

        val allNums = (seasonPosters.keys + epsBySeason.keys).distinct().sorted()
        return allNums.map { sNum ->
            SeriesSeason(
                seasonNumber = sNum,
                title = "עונה $sNum",
                posterUrl = seasonPosters[sNum].orEmpty(),
                year = seasonYears[sNum].orEmpty(),
                episodes = epsBySeason[sNum].orEmpty().sortedBy { it.episodeNumber }
            )
        }
    }

    private fun fetchCinemetaSeasonsAndEpisodes(imdbId: String, seriesId: String): List<SeriesSeason> {
        val raw = metaGet("https://v3-cinemeta.strem.io/meta/series/$imdbId.json") ?: return emptyList()
        return runCatching {
            val meta = JSONObject(raw).optJSONObject("meta") ?: return@runCatching emptyList()
            val videos = meta.optJSONArray("videos") ?: return@runCatching emptyList()
            val bySeason = LinkedHashMap<Int, MutableList<SeriesEpisode>>()
            for (i in 0 until videos.length()) {
                val v = videos.optJSONObject(i) ?: continue
                val sNum = v.optInt("season", 0)
                val eNum = v.optInt("episode", 0).takeIf { it > 0 } ?: v.optInt("number", 0)
                if (sNum <= 0 || eNum <= 0) continue
                val title = v.optString("name").ifBlank { v.optString("title") }.trim().ifBlank { "פרק $eNum" }
                val still = v.optString("thumbnail").trim()
                val released = v.optString("released").take(10)
                val overview = v.optString("overview").trim().take(260)
                bySeason.getOrPut(sNum) { mutableListOf() }.add(
                    SeriesEpisode(
                        id = "${seriesId}_cm_s${sNum}e${eNum}",
                        seasonNumber = sNum,
                        episodeNumber = eNum,
                        title = title,
                        stillUrl = still,
                        airDate = released,
                        overview = overview
                    )
                )
            }
            bySeason.entries.sortedBy { it.key }.map { (sNum, eps) ->
                val yr = eps.firstOrNull()?.airDate?.take(4).orEmpty()
                SeriesSeason(
                    seasonNumber = sNum,
                    title = "עונה $sNum",
                    year = yr,
                    episodes = eps.distinctBy { it.episodeNumber }.sortedBy { it.episodeNumber }
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun metaGet(url: String): String? {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DooPlayMoviesRepository.MOBILE_UA)
                .header("Accept", "application/json, */*")
                .build()
            metaHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun extractSeriesOriginalTitle(html: String): String {
        val patterns = listOf(
            Regex("""צפו בסדרה\s+([A-Za-z0-9][A-Za-z0-9\s:'\-!&.,]{1,80}?)\s+(?:בחינם|לצפייה|מתורגמת|עם|באיכות)"""),
            Regex("""הסדרה\s+[^\(]{1,60}\(\s*([A-Za-z0-9][A-Za-z0-9\s:'\-!&.,]{1,80})\s*\)""")
        )
        for (p in patterns) {
            val m = p.find(html) ?: continue
            val clean = DooPlayMoviesRepository.decodeHtml(DooPlayMoviesRepository.stripTags(m.groupValues[1]))
                .replace(Regex("\\s+"), " ").trim()
            if (clean.length in 2..90 && clean.any { it in 'A'..'Z' || it in 'a'..'z' }) return clean
        }
        return ""
    }

    private fun extractFirstImgFromHtml(block: String, base: String): String {
        val patterns = listOf(
            Regex("""data-lazy-src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""data-src=["']([^"']+)["']""", RegexOption.IGNORE_CASE),
            Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        )
        for (p in patterns) {
            val m = p.find(block) ?: continue
            val raw = m.groupValues[1].trim()
            if (raw.isNotBlank() && !raw.startsWith("data:image", true)) {
                return DooPlayMoviesRepository.resolveUrl(raw, base)
            }
        }
        return ""
    }

    private fun isLikelySeriesCardUrl(url: String): Boolean {
        val low = url.lowercase()
        if (low.contains("/episodes/") || low.contains("/seasons/") || low.contains("/genre/") || low.contains("/tag/")) return false
        return true
    }

    private fun cleanSeriesItem(item: MovieItem): MovieItem {
        val cleanedTitle = item.title
            .replace(Regex("""\s*לצפייה ישירה.*$"""), "")
            .replace(Regex("""\s*\|\s*סדרות.*$"""), "")
            .replace(Regex("""^סדרות\s+[A-Za-z]+\s*[-–|]\s*"""), "")
            .trim()
            .ifBlank { item.title.trim() }
        return item.copy(title = cleanedTitle, isSeries = true)
    }
}

// =====================================================================
// AI TV SERIES CONCIERGE (Mood Presets + Free-Text Chat + Live Series Lookup)
// =====================================================================

val OmniBeatSeriesMoods: List<MovieMoodPreset> = listOf(
    MovieMoodPreset(
        key = "adrenaline",
        labelHe = "בינג׳ אקשן",
        labelEn = "Action Binge",
        subtitleHe = "אקשן סוחף שקשה לעצור",
        subtitleEn = "Nonstop action binge",
        promptHe = "בא לי סדרת אקשן סוחפת שאי אפשר להפסיק לראות פרק אחרי פרק.",
        promptEn = "Recommend an addictive high-action TV series I can binge.",
        genreKeys = listOf("action", "crime"),
        seedKeywords = listOf("אקשן", "פעולה", "קרב", "בינג", "action", "superhero", "boys", "daredevil", "reacher"),
        curatedTitles = listOf(
            "הבנים" to "The Boys",
            "ריצ'ר" to "Reacher",
            "דרדוויל" to "Daredevil",
            "המנדלוריאן" to "The Mandalorian",
            "המכשף" to "The Witcher",
            "בית הנייר" to "Money Heist"
        )
    ),
    MovieMoodPreset(
        key = "laugh",
        labelHe = "קומדיה וסיטקום",
        labelEn = "Comedy & Chill",
        subtitleHe = "פרקים קצרים וקלילים לצחוק",
        subtitleEn = "Light, funny episodes",
        promptHe = "בא לי סדרת קומדיה קלילה ומצחיקה עם פרקים זורמים.",
        promptEn = "I want a funny, easy-to-watch comedy series.",
        genreKeys = listOf("comedy", "family"),
        seedKeywords = listOf("קומדיה", "מצחיק", "סיטקום", "קליל", "צחוק", "comedy", "funny", "sitcom", "office", "friends"),
        curatedTitles = listOf(
            "המשרד" to "The Office",
            "ברוקלין תשע-תשע" to "Brooklyn Nine-Nine",
            "טד לאסו" to "Ted Lasso",
            "ריק ומורטי" to "Rick and Morty",
            "חברים" to "Friends",
            "משפחה מודרנית" to "Modern Family"
        )
    ),
    MovieMoodPreset(
        key = "twist",
        labelHe = "מתח וטוויסטים",
        labelEn = "Mind-Bending",
        subtitleHe = "מסתורין חכם וטוויסט בכל פרק",
        subtitleEn = "Smart mystery & twists",
        promptHe = "בא לי סדרת מתח ומסתורין חכמה שמלאה בטוויסטים מפתיעים.",
        promptEn = "Give me a smart mystery thriller series full of twists.",
        genreKeys = listOf("thriller", "crime", "drama"),
        seedKeywords = listOf("מתח", "מסתורין", "טוויסט", "בלש", "חקירה", "thriller", "mystery", "severance", "dark"),
        curatedTitles = listOf(
            "ניתוק" to "Severance",
            "אפל" to "Dark",
            "בלש אמיתי" to "True Detective",
            "אוזרק" to "Ozark",
            "מר רובוט" to "Mr. Robot",
            "שרלוק" to "Sherlock"
        )
    ),
    MovieMoodPreset(
        key = "dark_night",
        labelHe = "אימה ואפל",
        labelEn = "Dark & Horror",
        subtitleHe = "אווירה מצמררת ללילה",
        subtitleEn = "Creepy late-night series",
        promptHe = "בא לי סדרת אימה או מתח אפל ומצמרר לצפייה בלילה.",
        promptEn = "Recommend a creepy horror or dark suspense TV series.",
        genreKeys = listOf("horror", "thriller"),
        seedKeywords = listOf("אימה", "מפחיד", "זומבים", "לילה", "אפל", "horror", "scary", "dark", "from", "walking dead"),
        curatedTitles = listOf(
            "מבחוץ" to "From",
            "דברים מוזרים" to "Stranger Things",
            "המתים המהלכים" to "The Walking Dead",
            "האחרון מבינינו" to "The Last of Us",
            "מי מתגורר בבית היל" to "The Haunting of Hill House",
            "אימה אמריקאית" to "American Horror Story",
            "ונסדיי" to "Wednesday",
            "טקס חצות" to "Midnight Mass",
            "חניבעל" to "Hannibal",
            "הצהובות" to "Yellowjackets",
            "סליפי הולו" to "Sleepy Hollow",
            "על טבעי" to "Supernatural",
            "רוע" to "Evil",
            "האימה" to "The Terror",
            "קאסל רוק" to "Castle Rock",
            "דקסטר" to "Dexter"
        )
    ),
    MovieMoodPreset(
        key = "scifi",
        labelHe = "מד״ב ופנטזיה",
        labelEn = "Sci-Fi & Fantasy",
        subtitleHe = "עולמות עתידניים וסייברפאנק",
        subtitleEn = "Sci-fi, cyberpunk & fantasy",
        promptHe = "בא לי סדרת מדע בדיוני, סייברפאנק או פנטזיה עם עולם מושקע.",
        promptEn = "I want an immersive sci-fi, cyberpunk, or fantasy TV series.",
        genreKeys = listOf("scifi", "animation"),
        seedKeywords = listOf("מדע בדיוני", "מדב", "סייברפאנק", "פנטזיה", "חלל", "עתיד", "scifi", "cyberpunk", "fantasy", "arcane", "fallout"),
        curatedTitles = listOf(
            "ארקיין" to "Arcane",
            "סייברפאנק" to "Cyberpunk",
            "פולאאוט" to "Fallout",
            "מראה שחורה" to "Black Mirror",
            "סילו" to "Silo",
            "משחקי הכס" to "Game of Thrones"
        )
    ),
    MovieMoodPreset(
        key = "emotional",
        labelHe = "דרמה חזקה",
        labelEn = "Prestige Drama",
        subtitleHe = "כתיבה עילית ודמויות בלתי נשכחות",
        subtitleEn = "Top-tier drama & writing",
        promptHe = "בא לי סדרת דרמה איכותית ועמוקה ברמה הכי גבוהה שיש.",
        promptEn = "Give me a top-tier, deeply engaging drama series.",
        genreKeys = listOf("drama", "crime", "israeli"),
        seedKeywords = listOf("דרמה", "עמוק", "מרגש", "איכותי", "ישראלי", "drama", "prestige", "breaking bad", "sopranos", "succession"),
        curatedTitles = listOf(
            "שובר שורות" to "Breaking Bad",
            "סמוך על סול" to "Better Call Saul",
            "יורשים" to "Succession",
            "הסופרנוס" to "The Sopranos",
            "פאודה" to "Fauda",
            "הדוב" to "The Bear"
        )
    ),
    MovieMoodPreset(
        key = "friends",
        labelHe = "אנימציה ואנימה",
        labelEn = "Animation & Anime",
        subtitleHe = "אנימציה חכמה ואנימה מרתקת",
        subtitleEn = "Top animation & anime",
        promptHe = "בא לי סדרת אנימציה או אנימה איכותית עם עלילה חזקה.",
        promptEn = "Recommend an awesome animated or anime series.",
        genreKeys = listOf("animation", "action"),
        seedKeywords = listOf("אנימציה", "אנימה", "מצויר", "anime", "animation", "invincible", "attack on titan", "arcane"),
        curatedTitles = listOf(
            "בלתי מנוצח" to "Invincible",
            "ארקיין" to "Arcane",
            "מתקפת הטיטאנים" to "Attack on Titan",
            "אווטאר" to "Avatar",
            "מאשל" to "Mashle",
            "בליץ'" to "Bleach"
        )
    ),
    MovieMoodPreset(
        key = "surprise",
        labelHe = "הפתע אותי",
        labelEn = "Surprise Me",
        subtitleHe = "הסדרות המדורגות ביותר עכשיו",
        subtitleEn = "Highest-rated surprise picks",
        promptHe = "תפתיע אותי עם הסדרות הכי שוות ומפתיעות שאפשר להתחיל עכשיו.",
        promptEn = "Surprise me with standout top-rated TV series.",
        genreKeys = listOf("drama", "thriller", "scifi"),
        seedKeywords = listOf("הפתעה", "הכי טוב", "מומלץ", "surprise", "best", "top"),
        curatedTitles = listOf(
            "הפינגווין" to "The Penguin",
            "שוגון" to "Shogun",
            "האחרונים מבינינו" to "The Last of Us",
            "משחק הדיונון" to "Squid Game",
            "בית הדרקון" to "House of the Dragon",
            "פיקי בליינדרז" to "Peaky Blinders"
        )
    )
)

object OmniBeatAiSeriesEngine {

    private val aiHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class RawPick(
        val title: String,
        val searchQuery: String,
        val altSearchQuery: String,
        val reason: String,
        val vibeTag: String,
        val matchScore: Int = 88
    )

    private data class Plan(
        val reply: String,
        val genreKeys: List<String>,
        val excludedGenres: Set<String>,
        val picks: List<RawPick>,
        val usedCloudAi: Boolean
    )

    suspend fun recommendSeries(
        source: MovieSourceSite,
        mood: MovieMoodPreset?,
        userMessage: String,
        history: List<AiMovieChatMessage>,
        catalogSeries: List<MovieItem>,
        likedSeries: List<MovieItem>,
        watchlist: List<MovieItem>,
        isEn: Boolean
    ): AiMovieChatMessage = withContext(Dispatchers.IO) {
        val cleanMsg = userMessage.trim()
        val validGenreKeys = OmniBeatSeriesGenres.map { it.key }.toSet()
        val intent = OmniBeatAiQueryAnalyzer.analyze(cleanMsg, validGenreKeys)
        val tasteGenres = OmniBeatAiQueryAnalyzer.inferTasteProfileGenres(likedSeries, watchlist, validGenreKeys)

        val effectivePrompt = when {
            cleanMsg.isNotBlank() && mood != null ->
                if (isEn) "[Mood: ${mood.labelEn}] $cleanMsg" else "[מצב רוח: ${mood.labelHe}] $cleanMsg"
            cleanMsg.isNotBlank() -> cleanMsg
            mood != null -> mood.prompt(isEn)
            else -> OmniBeatSeriesMoods.last().prompt(isEn)
        }

        val previouslyShownUrls = history
            .flatMap { it.picks }
            .mapNotNull { it.movie?.pageUrl?.trimEnd('/')?.lowercase() }
            .toSet()
        val previouslyShownTitles = history
            .flatMap { it.picks }
            .map { normKey(it.title) }
            .filter { it.isNotBlank() }
            .toSet()

        val cloudPlan = queryCloudSeriesAi(
            effectivePrompt = effectivePrompt,
            mood = mood,
            intent = intent,
            tasteGenres = tasteGenres,
            history = history,
            catalogSeries = catalogSeries,
            likedSeries = likedSeries,
            watchlist = watchlist,
            isEn = isEn
        )

        val plan = cloudPlan ?: buildLocalSmartPlan(
            mood = mood,
            userMessage = cleanMsg,
            intent = intent,
            tasteGenres = tasteGenres,
            catalogSeries = catalogSeries,
            previouslyShownUrls = previouslyShownUrls,
            previouslyShownTitles = previouslyShownTitles,
            isEn = isEn
        )

        val resolved = resolvePicksToCatalog(
            source = source,
            plan = plan,
            intent = intent,
            catalogSeries = catalogSeries,
            previouslyShownUrls = previouslyShownUrls,
            previouslyShownTitles = previouslyShownTitles,
            isEn = isEn
        )

        AiMovieChatMessage(
            id = "ais_${System.currentTimeMillis()}_${effectivePrompt.hashCode()}",
            isUser = false,
            text = plan.reply,
            moodKey = mood?.key.orEmpty(),
            picks = resolved,
            usedCloudAi = plan.usedCloudAi
        )
    }

    private fun queryCloudSeriesAi(
        effectivePrompt: String,
        mood: MovieMoodPreset?,
        intent: AiQueryIntent,
        tasteGenres: List<String>,
        history: List<AiMovieChatMessage>,
        catalogSeries: List<MovieItem>,
        likedSeries: List<MovieItem>,
        watchlist: List<MovieItem>,
        isEn: Boolean
    ): Plan? {
        val langRule = if (isEn) "Respond in concise natural English." else "Respond in natural friendly Israeli Hebrew (עברית טבעית וזורמת)."
        val catalogPreview = catalogSeries
            .filterNot { OmniBeatAiQueryAnalyzer.violatesExclusion(it, intent.excludedGenres) }
            .take(40)
            .joinToString(" | ") { m ->
                val y = if (m.year.isNotBlank()) " (${m.year})" else ""
                val r = if (m.rating.isNotBlank()) " ★${m.rating}" else ""
                val g = if (m.genres.isNotEmpty()) " [${m.genres.take(2).joinToString(",")}]" else ""
                "${m.title}$y$r$g"
            }
        val likedPreview = likedSeries.take(8).joinToString(", ") { it.title }
        val savedPreview = watchlist.take(6).joinToString(", ") { it.title }
        val validGenreList = OmniBeatSeriesGenres.filter { it.key != "all" }.joinToString(", ") { it.key }

        val systemPrompt = buildString {
            append("You are OmniBeat's expert AI TV Series Concierge inside a streaming app. ")
            append(langRule).append(" ")
            append("Do NOT use emojis anywhere. ")
            append("Recommend 5 genuine TV series (NOT movies) that accurately match the user's exact request, mood, era, and constraints. ")
            append("Never repeat series already recommended earlier in this conversation. ")
            append("CRITICAL RULE: NEVER recommend a show just because its title contains a word resembling a genre. ")
            append("Only pick from the loaded catalog sample if those shows GENUINELY match the requested genre/mood — never force unrelated titles. ")
            if (intent.excludedGenres.isNotEmpty()) {
                append("STRICT EXCLUSION — DO NOT recommend any series from these genres: ")
                    .append(intent.excludedGenres.joinToString(", ")).append(". ")
            }
            if (intent.minYear > 0) append("Prefer series premiered in ${intent.minYear} or later. ")
            if (intent.maxYear > 0) append("Prefer classic series from ${intent.maxYear} or earlier. ")
            if (intent.wantsHighRating) append("Prioritize critically acclaimed high-rated series (IMDb 8.0+). ")
            if (intent.likeTitle.isNotBlank()) {
                append("The user specifically wants series similar in tone/style/themes to: '${intent.likeTitle}'. ")
            }
            append("Return ONLY valid raw JSON (no markdown fences) in this exact schema: ")
            append("""{"reply":"short 1-2 sentence response","genres":["genre_key"],"picks":[{"title":"Series Title","searchQuery":"exact Hebrew or primary title","altSearchQuery":"exact English title","reason":"specific 1-line reason","vibeTag":"2-3 word vibe","matchScore":94}]}""")
            append("\nValid genre keys: ").append(validGenreList)
            if (tasteGenres.isNotEmpty()) append("\nUser taste affinity: ").append(tasteGenres.joinToString(", "))
            if (likedPreview.isNotBlank()) append("\nUser liked series: ").append(likedPreview)
            if (savedPreview.isNotBlank()) append("\nUser watchlist: ").append(savedPreview)
            if (catalogPreview.isNotBlank()) append("\nLoaded catalog sample: ").append(catalogPreview)
        }

        val messagesArr = JSONArray().apply {
            put(JSONObject().apply { put("role", "system"); put("content", systemPrompt) })
            history.takeLast(6).forEach { msg ->
                val content = if (msg.isUser) msg.text else {
                    val titles = msg.picks.joinToString(", ") { it.title }
                    if (titles.isNotBlank()) "${msg.text} [Recommended: $titles]" else msg.text
                }
                put(JSONObject().apply {
                    put("role", if (msg.isUser) "user" else "assistant")
                    put("content", content.take(450))
                })
            }
            put(JSONObject().apply { put("role", "user"); put("content", effectivePrompt.take(500)) })
        }

        val rawResponse = OmniBeatAiQueryAnalyzer.queryPollinationsWithFailover(aiHttp, messagesArr, temperature = 0.68)
            ?: return null

        val textContent = runCatching {
            val trimmed = rawResponse.trim()
            if (trimmed.startsWith("{")) {
                val root = JSONObject(trimmed)
                val choices = root.optJSONArray("choices")
                if (choices != null && choices.length() > 0) {
                    choices.optJSONObject(0)?.optJSONObject("message")?.optString("content").orEmpty()
                } else trimmed
            } else trimmed
        }.getOrDefault(rawResponse)

        val cleaned = textContent.replace(Regex("""```json\s*""", RegexOption.IGNORE_CASE), "").replace("```", "").trim()
        val firstBrace = cleaned.indexOf('{')
        val lastBrace = cleaned.lastIndexOf('}')
        if (firstBrace < 0 || lastBrace <= firstBrace) return null
        val jsonSlice = cleaned.substring(firstBrace, lastBrace + 1)

        return runCatching {
            val obj = JSONObject(jsonSlice)
            val reply = obj.optString("reply").trim().replace(Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF]+"""), "").trim()
            val validKeys = OmniBeatSeriesGenres.map { it.key }.toSet()
            val genres = mutableListOf<String>()
            val gArr = obj.optJSONArray("genres")
            if (gArr != null) {
                for (i in 0 until gArr.length()) {
                    val gk = gArr.optString(i).trim().lowercase()
                    if (gk in validKeys && gk != "all" && gk !in intent.excludedGenres) genres.add(gk)
                }
            }
            if (genres.isEmpty()) genres.addAll(intent.wantedGenres.filterNot { it in intent.excludedGenres })
            if (genres.isEmpty() && mood != null) genres.addAll(mood.genreKeys.filterNot { it in intent.excludedGenres })

            val picks = mutableListOf<RawPick>()
            val pArr = obj.optJSONArray("picks")
            if (pArr != null) {
                for (i in 0 until pArr.length().coerceAtMost(6)) {
                    val p = pArr.optJSONObject(i) ?: continue
                    val title = p.optString("title").trim()
                    if (title.length < 2) continue
                    val sq = p.optString("searchQuery").trim().ifBlank { title }
                    val alt = p.optString("altSearchQuery").trim()
                    val reason = p.optString("reason").trim().replace(Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF]+"""), "").trim()
                    val vibe = p.optString("vibeTag").trim().replace(Regex("""[\uD83C-\uDBFF\uDC00-\uDFFF]+"""), "").trim()
                    val score = p.optInt("matchScore", 92 - (i * 2)).coerceIn(72, 99)
                    picks.add(RawPick(title, sq, alt, reason, vibe, score))
                }
            }
            if (reply.isBlank() && picks.isEmpty()) return@runCatching null
            Plan(
                reply = reply.ifBlank { if (isEn) "Here are TV series picks for your mood:" else "הנה כמה סדרות שבחרתי בדיוק למצב הרוח שלך:" },
                genreKeys = genres.distinct().take(2),
                excludedGenres = intent.excludedGenres,
                picks = picks,
                usedCloudAi = true
            )
        }.getOrNull()
    }

    private fun buildLocalSmartPlan(
        mood: MovieMoodPreset?,
        userMessage: String,
        intent: AiQueryIntent,
        tasteGenres: List<String>,
        catalogSeries: List<MovieItem>,
        previouslyShownUrls: Set<String>,
        previouslyShownTitles: Set<String>,
        isEn: Boolean
    ): Plan {
        val inferred = mood ?: OmniBeatSeriesMoods
            .filter { preset -> preset.genreKeys.firstOrNull() !in intent.excludedGenres }
            .map { preset -> preset to preset.seedKeywords.count { kw -> DooPlayGenreResolver.containsWholeWord(userMessage, kw) } }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }
            ?.first

        val detectedGenres = mutableListOf<String>()
        detectedGenres.addAll(intent.wantedGenres.filterNot { it in intent.excludedGenres })
        if (detectedGenres.isEmpty() && inferred != null) {
            detectedGenres.addAll(inferred.genreKeys.filterNot { it in intent.excludedGenres })
        }
        if (detectedGenres.isEmpty() && tasteGenres.isNotEmpty()) {
            detectedGenres.addAll(tasteGenres.filterNot { it in intent.excludedGenres })
        }
        val activePreset = inferred ?: OmniBeatSeriesMoods.firstOrNull {
            it.genreKeys.any { gk -> gk in detectedGenres }
        } ?: OmniBeatSeriesMoods.first()
        if (detectedGenres.isEmpty()) {
            detectedGenres.addAll(activePreset.genreKeys.filterNot { it in intent.excludedGenres })
        }

        val picks = mutableListOf<RawPick>()

        val scored = catalogSeries
            .filter { it.pageUrl.trimEnd('/').lowercase() !in previouslyShownUrls }
            .filterNot { normKey(it.title) in previouslyShownTitles }
            .filterNot { OmniBeatAiQueryAnalyzer.violatesExclusion(it, intent.excludedGenres) }
            .map { m ->
                var score = 0
                var hasGenuineMatch = false
                if (detectedGenres.any { gk -> DooPlayGenreResolver.itemGenresMatch(m, gk) }) {
                    score += 36
                    hasGenuineMatch = true
                }
                if (tasteGenres.any { gk -> gk !in intent.excludedGenres && DooPlayGenreResolver.itemGenresMatch(m, gk) }) {
                    score += 10
                }
                intent.specificTokens.forEach { tok ->
                    if (DooPlayGenreResolver.containsWholeWord(m.title, tok) ||
                        DooPlayGenreResolver.containsWholeWord(m.originalTitle, tok) ||
                        DooPlayGenreResolver.containsWholeWord(m.synopsis, tok)
                    ) {
                        score += 30
                        hasGenuineMatch = true
                    }
                }
                if (hasGenuineMatch) {
                    val r = m.rating.replace(",", ".").toDoubleOrNull() ?: 0.0
                    score += (r * (if (intent.wantsHighRating) 4.0 else 2.2)).toInt()
                    val y = m.year.take(4).toIntOrNull() ?: 0
                    if (intent.minYear > 0 && y >= intent.minYear) score += 18
                    if (intent.maxYear > 0 && y in 1900..intent.maxYear) score += 18
                }
                m to (if (hasGenuineMatch) score else 0)
            }
            .filter { it.second >= 28 }
            .sortedByDescending { it.second }

        scored.take(2).forEachIndexed { idx, (m, _) ->
            picks.add(
                RawPick(
                    title = m.title,
                    searchQuery = m.title,
                    altSearchQuery = m.originalTitle,
                    reason = if (isEn) "Available now and matches what you asked for." else "זמינה לצפייה מיידית ומתאימה בדיוק למה שביקשת.",
                    vibeTag = activePreset.label(isEn),
                    matchScore = (95 - idx * 3).coerceIn(80, 97)
                )
            )
        }

        activePreset.curatedTitles
            .filterNot { (he, en) -> normKey(he) in previouslyShownTitles || normKey(en) in previouslyShownTitles }
            .shuffled()
            .take(5)
            .forEachIndexed { idx, (he, en) ->
                if (picks.none { it.title.equals(he, true) || it.altSearchQuery.equals(en, true) }) {
                    picks.add(
                        RawPick(
                            title = if (isEn) en else he,
                            searchQuery = if (isEn) en else he,
                            altSearchQuery = if (isEn) he else en,
                            reason = if (isEn) "Top ${activePreset.labelEn.lowercase()} pick — ${activePreset.subtitleEn.lowercase()}."
                            else "בחירה מעולה לאווירת ${activePreset.labelHe} — ${activePreset.subtitleHe}.",
                            vibeTag = activePreset.label(isEn),
                            matchScore = (92 - idx * 2).coerceIn(78, 95)
                        )
                    )
                }
            }

        val reply = when {
            intent.likeTitle.isNotBlank() -> if (isEn) {
                "Picked series in the style of \"${intent.likeTitle}\". Tap any series to explore seasons:"
            } else {
                "בחרתי לך סדרות בסגנון של \"${intent.likeTitle}\". לחץ על כל סדרה כדי לראות עונות ופרקים:"
            }
            inferred != null -> if (isEn) {
                "Picked these series for ${inferred.labelEn}. Tap any series to browse seasons and episodes:"
            } else {
                "בחרתי לך סדרות בול לאווירת ${inferred.labelHe}. לחץ על כל סדרה כדי לראות עונות ופרקים:"
            }
            else -> if (isEn) "Here are tailored TV series matching your message:" else "הנה המלצות סדרות מותאמות למה שכתבת:"
        }

        return Plan(
            reply = reply,
            genreKeys = detectedGenres.distinct().take(2),
            excludedGenres = intent.excludedGenres,
            picks = picks.take(6),
            usedCloudAi = false
        )
    }

    private suspend fun resolvePicksToCatalog(
        source: MovieSourceSite,
        plan: Plan,
        intent: AiQueryIntent,
        catalogSeries: List<MovieItem>,
        previouslyShownUrls: Set<String>,
        previouslyShownTitles: Set<String>,
        isEn: Boolean
    ): List<AiMoviePick> = coroutineScope {
        val usedUrls = HashSet<String>(previouslyShownUrls)

        val resolved = plan.picks.take(6).map { raw ->
            async(Dispatchers.IO) {
                val localMatch = matchSeries(catalogSeries, raw.searchQuery, raw.altSearchQuery, usedUrls)
                    ?.takeUnless { OmniBeatAiQueryAnalyzer.violatesExclusion(it, plan.excludedGenres) }
                if (localMatch != null) {
                    return@async AiMoviePick(
                        title = localMatch.title,
                        reason = raw.reason.ifBlank { if (isEn) "Matched to your mood" else "מתאימה למצב הרוח שבחרת" },
                        vibeTag = raw.vibeTag,
                        searchQuery = raw.searchQuery,
                        movie = localMatch,
                        matchScore = raw.matchScore
                    )
                }
                val qPrimary = raw.searchQuery.replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()
                val qAlt = raw.altSearchQuery.replace(Regex("""\s*\(\d{4}\)\s*$"""), "").trim()

                val s1 = if (qPrimary.isNotBlank()) OmniBeatSeriesRepository.searchSeries(source, qPrimary) else emptyList()
                val m1 = matchSeries(s1, qPrimary, qAlt, usedUrls)
                    ?.takeUnless { OmniBeatAiQueryAnalyzer.violatesExclusion(it, plan.excludedGenres) }
                val finalSeries = m1 ?: if (qAlt.isNotBlank() && !qAlt.equals(qPrimary, true)) {
                    val s2 = OmniBeatSeriesRepository.searchSeries(source, qAlt)
                    matchSeries(s2, qAlt, qPrimary, usedUrls)
                        ?.takeUnless { OmniBeatAiQueryAnalyzer.violatesExclusion(it, plan.excludedGenres) }
                } else null

                AiMoviePick(
                    title = finalSeries?.title ?: raw.title,
                    reason = raw.reason.ifBlank { if (isEn) "Recommended for your mood" else "המלצה מותאמת למצב הרוח" },
                    vibeTag = raw.vibeTag,
                    searchQuery = qPrimary.ifBlank { raw.title },
                    movie = finalSeries,
                    matchScore = raw.matchScore
                )
            }
        }.awaitAll()

        val deduped = mutableListOf<AiMoviePick>()
        val seenTitles = HashSet<String>(previouslyShownTitles)
        for (p in resolved) {
            val uKey = p.movie?.pageUrl?.trimEnd('/')?.lowercase()
            val tKey = normKey(p.title)
            if (uKey != null && !usedUrls.add(uKey)) continue
            if (tKey.isNotBlank() && !seenTitles.add(tKey)) continue
            deduped.add(p)
        }

        if (deduped.count { it.movie != null } < 4) {
            val targetGenres = plan.genreKeys
                .filterNot { it in plan.excludedGenres }
                .mapNotNull { gk -> OmniBeatSeriesGenres.firstOrNull { it.key == gk } }
                .ifEmpty { listOf(OmniBeatSeriesGenres.first()) }
            for (g in targetGenres.take(2)) {
                val list = OmniBeatSeriesRepository.fetchCatalog(source, g, page = 1)
                    .filterNot { OmniBeatAiQueryAnalyzer.violatesExclusion(it, plan.excludedGenres) }
                    .let { arr ->
                        if (intent.minYear > 0) arr.sortedByDescending { it.year.take(4).toIntOrNull() ?: 0 }
                        else if (intent.wantsHighRating) arr.sortedByDescending { it.rating.replace(",", ".").toDoubleOrNull() ?: 0.0 }
                        else arr.shuffled()
                    }
                for (m in list) {
                    val uKey = m.pageUrl.trimEnd('/').lowercase()
                    val tKey = normKey(m.title)
                    if (uKey in usedUrls || tKey in seenTitles) continue
                    usedUrls.add(uKey)
                    seenTitles.add(tKey)
                    deduped.add(
                        AiMoviePick(
                            title = m.title,
                            reason = if (isEn) "Available now in ${g.labelEn}" else "זמינה לצפייה מיידית בקטגוריית ${g.labelHe}",
                            vibeTag = g.label(isEn),
                            searchQuery = m.title,
                            movie = m,
                            matchScore = 86
                        )
                    )
                    if (deduped.count { it.movie != null } >= 5) break
                }
                if (deduped.count { it.movie != null } >= 5) break
            }
        }

        (deduped.filter { it.movie != null }.sortedByDescending { it.matchScore }.take(6) +
            deduped.filter { it.movie == null }.take(2))
    }

    private fun matchSeries(list: List<MovieItem>, q1: String, q2: String, excluded: Set<String>): MovieItem? {
        val eligible = list.filter { it.pageUrl.trimEnd('/').lowercase() !in excluded }
        if (eligible.isEmpty()) return null
        val k1 = normKey(q1)
        val k2 = normKey(q2)
        if (k1.isBlank() && k2.isBlank()) return null

        eligible.firstOrNull { m ->
            val mt = normKey(m.title); val mo = normKey(m.originalTitle)
            (k1.isNotBlank() && (mt == k1 || mo == k1)) || (k2.isNotBlank() && (mt == k2 || mo == k2))
        }?.let { return it }

        return eligible.firstOrNull { m ->
            (q1.isNotBlank() && DooPlayGenreResolver.isStrictTitleMatch(m.title, m.originalTitle, q1)) ||
                (q2.isNotBlank() && DooPlayGenreResolver.isStrictTitleMatch(m.title, m.originalTitle, q2))
        }
    }

    private fun normKey(raw: String): String = raw.lowercase().replace(Regex("""[^\p{L}\p{N}]"""), "").trim()
}


// =====================================================================
// IN-PLAYER NEXT-EPISODE & SEASON/EPISODE URL DETECTOR
// Extracts (season, episode) across all supported TV streaming embed URLs
// and API calls so switching episodes inside the embed player updates
// Continue Watching & Last Watched automatically!
// =====================================================================
object OmniBeatEpisodeSwitchDetector {
    private val PATH_TV_SLASH_RE = Regex(
        """/(?:embed/|v2/embed/|watch/)?(?:tv|series|show|tmdb-tv)/?(?:tt\d+|\d{2,10})[/-](\d{1,2})[/-](\d{1,3})(?=[/?#&]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val TMDB_TV_DASH_RE = Regex(
        """tmdb-tv-\d{2,10}/(\d{1,2})/(\d{1,3})(?=[/?#&]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val TV_TMDB_DASH_RE = Regex(
        """/tv/tmdb/\d{2,10}-(\d{1,2})-(\d{1,3})(?=[/?#&]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val SEASON_EP_PATH_RE = Regex(
        """/(?:season|s)/(\d{1,2})/(?:episode|ep|e)/(\d{1,3})(?=[/?#&]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val QUERY_SEASON_RE = Regex("""[?&](?:season|s|sea|season_number)=(\d{1,2})(?=&|#|$)""", RegexOption.IGNORE_CASE)
    private val QUERY_EPISODE_RE = Regex("""[?&](?:episode|ep|e|episode_number)=(\d{1,3})(?=&|#|$)""", RegexOption.IGNORE_CASE)
    private val SXXEXX_RE = Regex("""(?<![a-z0-9])s(\d{1,2})[._-]?e(\d{1,3})(?![0-9])""", RegexOption.IGNORE_CASE)

    fun extractSeasonEpisodeFromUrl(rawUrl: String): Pair<Int, Int>? {
        val url = rawUrl.trim()
        if (url.length < 10) return null
        val low = url.lowercase()
        val pathOnly = low.substringBefore('?').substringBefore('#')
        val staticExts = listOf(".css", ".woff", ".woff2", ".ttf", ".png", ".jpg", ".jpeg", ".webp", ".svg", ".ico", ".gif", ".ts", ".m4s")
        if (staticExts.any { pathOnly.endsWith(it) }) return null

        TMDB_TV_DASH_RE.find(url)?.let { m ->
            val s = m.groupValues[1].toIntOrNull() ?: 0
            val e = m.groupValues[2].toIntOrNull() ?: 0
            if (isValidSE(s, e)) return s to e
        }
        TV_TMDB_DASH_RE.find(url)?.let { m ->
            val s = m.groupValues[1].toIntOrNull() ?: 0
            val e = m.groupValues[2].toIntOrNull() ?: 0
            if (isValidSE(s, e)) return s to e
        }
        PATH_TV_SLASH_RE.find(url)?.let { m ->
            val s = m.groupValues[1].toIntOrNull() ?: 0
            val e = m.groupValues[2].toIntOrNull() ?: 0
            if (isValidSE(s, e)) return s to e
        }
        SEASON_EP_PATH_RE.find(url)?.let { m ->
            val s = m.groupValues[1].toIntOrNull() ?: 0
            val e = m.groupValues[2].toIntOrNull() ?: 0
            if (isValidSE(s, e)) return s to e
        }
        val qs = QUERY_SEASON_RE.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val qe = QUERY_EPISODE_RE.find(url)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        if (isValidSE(qs, qe)) return qs to qe

        if (!pathOnly.endsWith(".vtt") && !pathOnly.endsWith(".srt")) {
            SXXEXX_RE.find(url)?.let { m ->
                val s = m.groupValues[1].toIntOrNull() ?: 0
                val e = m.groupValues[2].toIntOrNull() ?: 0
                if (isValidSE(s, e)) return s to e
            }
        }
        return null
    }

    fun computeNextEpisode(
        currentSeason: Int,
        currentEpisode: Int,
        seasons: List<SeriesSeason>
    ): Pair<Int, Int> {
        val curS = currentSeason.coerceAtLeast(1)
        val curE = currentEpisode.coerceAtLeast(1)
        val seasonObj = seasons.firstOrNull { it.seasonNumber == curS }
        val maxEpInSeason = seasonObj?.episodes?.maxOfOrNull { it.episodeNumber } ?: 0
        if (maxEpInSeason > 0 && curE >= maxEpInSeason) {
            val nextSeasonObj = seasons.firstOrNull { it.seasonNumber == curS + 1 }
            if (nextSeasonObj != null) {
                val firstEp = nextSeasonObj.episodes.minOfOrNull { it.episodeNumber } ?: 1
                return nextSeasonObj.seasonNumber to firstEp
            }
        }
        return curS to (curE + 1)
    }

    private fun isValidSE(s: Int, e: Int): Boolean = s in 1..60 && e in 1..999
}
