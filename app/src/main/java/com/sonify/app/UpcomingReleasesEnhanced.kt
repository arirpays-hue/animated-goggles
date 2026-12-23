@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

enum class UpcomingReleaseFilter(val labelHe: String, val labelEn: String) {
    ALL("הכל", "All"),
    FOR_YOU("בשבילכם", "For You"),
    THIS_WEEK("השבוע", "This Week"),
    THIS_MONTH("החודש", "This Month"),
    ALBUMS("אלבומים", "Albums"),
    SINGLES_EP("סינגלים ו-EP", "Singles & EPs"),
    PRESAVED("שמורים אצלי", "Pre-Saved");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class UpcomingTrackPreview(
    val number: Int,
    val title: String,
    val artist: String,
    val durationMs: Long = 0L,
    val isPlayableNow: Boolean = false,
    val isExplicit: Boolean = false
)

data class DetailedUpcomingRelease(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val releaseDateIso: String,
    val releaseEpochMs: Long,
    val releaseType: String = "Album", // Album / EP / Single
    val genre: String = "",
    val labelOrCopyright: String = "",
    val trackCount: Int = 0,
    val isForYou: Boolean = false,
    val isExplicit: Boolean = false,
    val sources: List<String> = emptyList(),
    val itunesCollectionId: Long = 0L,
    val deezerAlbumId: Long = 0L,
    val mbReleaseGroupId: String = "",
    val tracklist: List<UpcomingTrackPreview> = emptyList()
)

data class UpcomingReleasesBundle(
    val items: List<DetailedUpcomingRelease> = emptyList(),
    val activeSources: List<String> = emptyList(),
    val fetchedAtMs: Long = 0L
)

/**
 * Local Pre-Save storage so saved upcoming releases persist across restarts.
 */
object UpcomingPreSaveStore {
    private const val PREF_NAME = "sonify_presaved_releases_v1"
    private const val KEY_IDS = "presaved_ids"

    fun load(context: Context): Set<String> =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_IDS, emptySet())
            ?.toSet()
            .orEmpty()

    fun toggle(context: Context, id: String): Set<String> {
        val cur = load(context)
        val updated = if (id in cur) cur - id else cur + id
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_IDS, updated)
            .apply()
        return updated
    }
}

/**
 * 4-Source Upcoming Releases Aggregator:
 * 1) iTunes / Apple Music Pre-Orders (US + IL + User's Favorite Artists)
 * 2) MusicBrainz Official Future Release-Groups + Cover Art Archive
 * 3) Deezer Editorial & Artist Upcoming Albums
 * 4) YouTube Music Pre-Release Teasers / Fallback
 */
object UpcomingReleasesMultiSourceFetcher {

    private val http = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(9, TimeUnit.SECONDS)
        .callTimeout(13, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile private var cachedBundle: UpcomingReleasesBundle? = null
    private val detailCache = ConcurrentHashMap<String, List<UpcomingTrackPreview>>()
    private const val CACHE_TTL_MS = 20L * 60_000L

    suspend fun fetchUpcomingReleases(
        repo: StreamRepository,
        settings: AppSettings,
        favoriteArtists: List<String>,
        forceRefresh: Boolean = false
    ): UpcomingReleasesBundle = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedBundle?.takeIf { it.items.isNotEmpty() && (now - it.fetchedAtMs) < CACHE_TTL_MS }?.let {
                return@withContext it
            }
        }

        val favLower = favoriteArtists.map { it.lowercase().trim() }.filter { it.length >= 2 }.toSet()
        val yearNow = Calendar.getInstance().get(Calendar.YEAR)
        val yearNext = yearNow + 1
        val sourcesActive = mutableSetOf<String>()

        val rawList = coroutineScope {
            // Source 1A: iTunes Pre-Orders by user's favorite artists + anticipated global/Israeli artists
            val artistTerms = (
                favoriteArtists.take(5) +
                    listOf("album $yearNow", "album $yearNext", "deluxe $yearNow", "new album")
                ).distinct().take(8)

            val jItunesGlobal = async {
                artistTerms.map { term ->
                    async {
                        runCatching { fetchItunesUpcoming(term, country = if (hasHebrew(term)) "IL" else "US", favLower = favLower, nowMs = now) }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
            }

            // Source 1B: Apple Music Coming Soon / Pre-Order RSS & Top Albums
            val jAppleComingSoon = async {
                runCatching { fetchAppleComingSoonRss(favLower, now) }.getOrDefault(emptyList())
            }

            // Source 2: MusicBrainz Official Future Release Dates (next 180 days)
            val jMusicBrainz = async {
                runCatching { fetchMusicBrainzFutureReleases(favLower, now) }.getOrDefault(emptyList())
            }

            // Source 3: Deezer Editorial Upcoming / Newest Albums
            val jDeezer = async {
                runCatching { fetchDeezerUpcomingAlbums(favLower, now) }.getOrDefault(emptyList())
            }

            val itunesRes = jItunesGlobal.await() + jAppleComingSoon.await()
            val mbRes = jMusicBrainz.await()
            val dzRes = jDeezer.await()
            val realVerified = itunesRes + mbRes + dzRes

            // Source 4 (Fallback only): YouTube teasers if verified pre-order calendars returned fewer than 6 drops
            val ytRes = if (realVerified.size < 6) {
                runCatching { fetchYtUpcomingTeasers(repo, settings, favoriteArtists, favLower, now, yearNow) }
                    .getOrDefault(emptyList())
            } else emptyList()

            if (itunesRes.isNotEmpty()) sourcesActive.add("Apple Music")
            if (mbRes.isNotEmpty()) sourcesActive.add("MusicBrainz")
            if (dzRes.isNotEmpty()) sourcesActive.add("Deezer")
            if (ytRes.isNotEmpty()) sourcesActive.add("YouTube Music")

            realVerified + ytRes
        }

        // Merge duplicates across sources so metadata (cover, label, genre, trackCount, IDs) combines cleanly!
        val merged = LinkedHashMap<String, DetailedUpcomingRelease>()
        for (item in rawList) {
            if (!settings.allowExplicit && item.isExplicit) continue
            val key = normalizeKey("${item.artist}_${item.title}")
            if (key.length < 4) continue
            val prev = merged[key]
            if (prev == null) {
                merged[key] = item
            } else {
                merged[key] = prev.copy(
                    artworkUrl = prev.artworkUrl.ifBlank { item.artworkUrl },
                    releaseDateIso = if (prev.releaseDateIso.length >= 10) prev.releaseDateIso else item.releaseDateIso,
                    releaseEpochMs = if (prev.releaseEpochMs > now) prev.releaseEpochMs else item.releaseEpochMs,
                    genre = prev.genre.ifBlank { item.genre },
                    labelOrCopyright = prev.labelOrCopyright.ifBlank { item.labelOrCopyright },
                    trackCount = maxOf(prev.trackCount, item.trackCount),
                    isForYou = prev.isForYou || item.isForYou,
                    sources = (prev.sources + item.sources).distinct(),
                    itunesCollectionId = if (prev.itunesCollectionId > 0L) prev.itunesCollectionId else item.itunesCollectionId,
                    deezerAlbumId = if (prev.deezerAlbumId > 0L) prev.deezerAlbumId else item.deezerAlbumId,
                    mbReleaseGroupId = prev.mbReleaseGroupId.ifBlank { item.mbReleaseGroupId },
                    tracklist = prev.tracklist.ifEmpty { item.tracklist }
                )
            }
        }

        // Backfill missing artwork for up to 8 MusicBrainz items using artist photo so no blank cards appear
        val enriched = coroutineScope {
            merged.values.mapIndexed { idx, item ->
                async {
                    if (item.artworkUrl.isBlank() && idx < 10) {
                        val photo = runCatching { repo.fetchArtistPhotoUrl(item.artist) }.getOrDefault("")
                        if (photo.isNotBlank()) item.copy(artworkUrl = photo) else item
                    } else item
                }
            }.awaitAll()
        }

        // Prefer genuine future dates (> now - 24h) sorted soonest-first; keep recent pre-order/countdowns if pool is small
        val futureOnly = enriched.filter { it.releaseEpochMs >= now - 86_400_000L }
        val finalList = (if (futureOnly.size >= 8) futureOnly else enriched)
            .sortedWith(
                compareByDescending<DetailedUpcomingRelease> { it.releaseEpochMs > now }
                    .thenBy { absDiffFromSoonest(it.releaseEpochMs, now) }
            )
            .take(50)

        UpcomingReleasesBundle(
            items = finalList,
            activeSources = sourcesActive.toList(),
            fetchedAtMs = now
        ).also {
            if (it.items.isNotEmpty()) cachedBundle = it
        }
    }

    /**
     * Fetches full tracklist & metadata when the user opens a release's detail sheet.
     */
    suspend fun fetchFullTracklistForRelease(
        release: DetailedUpcomingRelease,
        repo: StreamRepository,
        settings: AppSettings
    ): List<UpcomingTrackPreview> = withContext(Dispatchers.IO) {
        if (release.tracklist.isNotEmpty()) return@withContext release.tracklist
        detailCache[release.id]?.let { return@withContext it }

        // 1. iTunes Lookup API (exact pre-order tracklist with durations)
        if (release.itunesCollectionId > 0L) {
            val tracks = runCatching { fetchItunesAlbumTracks(release.itunesCollectionId) }.getOrDefault(emptyList())
            if (tracks.isNotEmpty()) {
                detailCache[release.id] = tracks
                return@withContext tracks
            }
        }

        // 2. Deezer Album API (exact tracklist)
        if (release.deezerAlbumId > 0L) {
            val tracks = runCatching { fetchDeezerAlbumTracks(release.deezerAlbumId) }.getOrDefault(emptyList())
            if (tracks.isNotEmpty()) {
                detailCache[release.id] = tracks
                return@withContext tracks
            }
        }

        // 3. iTunes Search by Artist + Album Title fallback
        val searchedItunes = runCatching {
            val enc = URLEncoder.encode("${release.artist} ${release.title}", "UTF-8")
            val req = Request.Builder()
                .url("https://itunes.apple.com/search?term=$enc&media=music&entity=album&limit=3")
                .header("User-Agent", "Mozilla/5.0")
                .build()
            val colId = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) 0L
                else JSONObject(resp.body?.string() ?: "{}").optJSONArray("results")?.optJSONObject(0)?.optLong("collectionId", 0L) ?: 0L
            }
            if (colId > 0L) fetchItunesAlbumTracks(colId) else emptyList()
        }.getOrDefault(emptyList())
        if (searchedItunes.isNotEmpty()) {
            detailCache[release.id] = searchedItunes
            return@withContext searchedItunes
        }

        // 4. YouTube Music pre-release singles / teasers for this album
        val ytFound = runCatching {
            repo.searchTracks("${release.artist} ${release.title}", settings, maxResults = 6)
                .mapIndexed { idx, t ->
                    UpcomingTrackPreview(
                        number = idx + 1,
                        title = t.title,
                        artist = t.artist,
                        durationMs = t.durationMs,
                        isPlayableNow = true,
                        isExplicit = t.isExplicit
                    )
                }
        }.getOrDefault(emptyList())

        if (ytFound.isNotEmpty()) detailCache[release.id] = ytFound
        ytFound
    }

    private fun fetchItunesUpcoming(
        term: String,
        country: String,
        favLower: Set<String>,
        nowMs: Long
    ): List<DetailedUpcomingRelease> {
        val enc = URLEncoder.encode(term, "UTF-8")
        val url = "https://itunes.apple.com/search?term=$enc&media=music&entity=album&country=$country&limit=25"
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("results") ?: return emptyList()
            val out = mutableListOf<DetailedUpcomingRelease>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val dateIso = o.optString("releaseDate").take(10)
                val epoch = parseIsoDateMs(dateIso)
                // Accept strictly upcoming (> now) or very fresh countdown window (within last 3 days)
                if (epoch < nowMs - (3L * 86_400_000L)) continue
                val title = o.optString("collectionName").trim()
                val artist = o.optString("artistName").trim()
                if (title.isBlank() || artist.isBlank()) continue
                val colId = o.optLong("collectionId", 0L)
                val trackCount = o.optInt("trackCount", 0)
                val art = o.optString("artworkUrl100").replace("100x100bb", "600x600bb")
                val relType = when {
                    title.contains("- Single", true) || trackCount in 1..3 -> "Single"
                    title.contains("- EP", true) || trackCount in 4..6 -> "EP"
                    else -> "Album"
                }
                val cleanTitle = title.removeSuffix(" - Single").removeSuffix(" - EP").trim()
                out.add(
                    DetailedUpcomingRelease(
                        id = "it_up_$colId",
                        title = cleanTitle,
                        artist = artist,
                        artworkUrl = art,
                        releaseDateIso = dateIso,
                        releaseEpochMs = epoch,
                        releaseType = relType,
                        genre = o.optString("primaryGenreName"),
                        labelOrCopyright = o.optString("copyright"),
                        trackCount = trackCount,
                        isForYou = matchesFav(artist, favLower),
                        isExplicit = o.optString("collectionExplicitness").equals("explicit", true),
                        sources = listOf("Apple Music"),
                        itunesCollectionId = colId
                    )
                )
            }
            out
        }
    }

    private fun fetchAppleComingSoonRss(favLower: Set<String>, nowMs: Long): List<DetailedUpcomingRelease> {
        val urls = listOf(
            "https://rss.marketingtools.apple.com/api/v2/us/music/most-played/25/albums.json",
            "https://rss.marketingtools.apple.com/api/v2/il/music/most-played/20/albums.json"
        )
        val out = mutableListOf<DetailedUpcomingRelease>()
        for (url in urls) {
            runCatching {
                val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val arr = JSONObject(resp.body?.string() ?: return@use)
                        .optJSONObject("feed")?.optJSONArray("results") ?: return@use
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val dateIso = o.optString("releaseDate").take(10)
                        val epoch = parseIsoDateMs(dateIso)
                        if (epoch < nowMs) continue
                        val title = o.optString("name").trim()
                        val artist = o.optString("artistName").trim()
                        if (title.isBlank() || artist.isBlank()) continue
                        val idNum = o.optString("id").toLongOrNull() ?: 0L
                        val art = o.optString("artworkUrl100").replace("100x100bb", "600x600bb")
                        val genre = o.optJSONArray("genres")?.optJSONObject(0)?.optString("name").orEmpty()
                        out.add(
                            DetailedUpcomingRelease(
                                id = "rss_up_${o.optString("id")}",
                                title = title,
                                artist = artist,
                                artworkUrl = art,
                                releaseDateIso = dateIso,
                                releaseEpochMs = epoch,
                                releaseType = if (title.contains("EP", true)) "EP" else "Album",
                                genre = genre,
                                isForYou = matchesFav(artist, favLower),
                                isExplicit = o.optString("contentAdvisoryRating").equals("Explicit", true),
                                sources = listOf("Apple Music"),
                                itunesCollectionId = idNum
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private fun fetchMusicBrainzFutureReleases(favLower: Set<String>, nowMs: Long): List<DetailedUpcomingRelease> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val startDate = fmt.format(Date(nowMs + 86_400_000L))
        val endDate = fmt.format(Date(nowMs + 180L * 86_400_000L))
        val lucene = URLEncoder.encode("firstreleasedate:[$startDate TO $endDate] AND (primarytype:album OR primarytype:ep OR primarytype:single)", "UTF-8")
        val url = "https://musicbrainz.org/ws/2/release-group?query=$lucene&fmt=json&limit=25"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "SonifyAndroid/12.2 (https://sonify.app)")
            .header("Accept", "application/json")
            .build()

        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("release-groups") ?: return emptyList()
            val out = mutableListOf<DetailedUpcomingRelease>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val mbId = o.optString("id").trim()
                val title = o.optString("title").trim()
                val dateIso = o.optString("first-release-date").take(10)
                val artistCredit = o.optJSONArray("artist-credit")
                val artist = buildString {
                    if (artistCredit != null) {
                        for (a in 0 until artistCredit.length()) {
                            val ac = artistCredit.optJSONObject(a) ?: continue
                            append(ac.optString("name").ifBlank { ac.optJSONObject("artist")?.optString("name").orEmpty() })
                            append(ac.optString("joinphrase"))
                        }
                    }
                }.trim()
                if (title.isBlank() || artist.isBlank() || dateIso.length < 10) continue
                val epoch = parseIsoDateMs(dateIso)
                if (epoch < nowMs) continue
                val pType = o.optString("primary-type", "Album").ifBlank { "Album" }
                val tags = o.optJSONArray("tags")
                val genre = tags?.optJSONObject(0)?.optString("name")?.replaceFirstChar { it.uppercase() }.orEmpty()
                val coverUrl = if (mbId.isNotBlank()) "https://coverartarchive.org/release-group/$mbId/front-500" else ""

                out.add(
                    DetailedUpcomingRelease(
                        id = "mb_$mbId",
                        title = title,
                        artist = artist,
                        artworkUrl = coverUrl,
                        releaseDateIso = dateIso,
                        releaseEpochMs = epoch,
                        releaseType = pType,
                        genre = genre,
                        isForYou = matchesFav(artist, favLower),
                        sources = listOf("MusicBrainz"),
                        mbReleaseGroupId = mbId
                    )
                )
            }
            out
        }
    }

    private fun fetchDeezerUpcomingAlbums(favLower: Set<String>, nowMs: Long): List<DetailedUpcomingRelease> {
        val req = Request.Builder()
            .url("https://api.deezer.com/editorial/0/releases?limit=30")
            .header("User-Agent", "Mozilla/5.0")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("data") ?: return emptyList()
            val out = mutableListOf<DetailedUpcomingRelease>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val dateIso = o.optString("release_date").take(10)
                val epoch = parseIsoDateMs(dateIso)
                // Only include future or imminent releases
                if (epoch < nowMs - (2L * 86_400_000L)) continue
                val title = o.optString("title").trim()
                val artist = o.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                if (title.isBlank() || artist.isBlank()) continue
                val dzId = o.optLong("id", 0L)
                val art = o.optString("cover_xl").ifBlank { o.optString("cover_big") }
                val recType = o.optString("record_type").lowercase()
                val relType = when (recType) {
                    "single" -> "Single"
                    "ep" -> "EP"
                    else -> "Album"
                }
                out.add(
                    DetailedUpcomingRelease(
                        id = "dz_up_$dzId",
                        title = title,
                        artist = artist,
                        artworkUrl = art,
                        releaseDateIso = dateIso,
                        releaseEpochMs = epoch,
                        releaseType = relType,
                        isForYou = matchesFav(artist, favLower),
                        isExplicit = o.optBoolean("explicit_lyrics", false),
                        sources = listOf("Deezer"),
                        deezerAlbumId = dzId
                    )
                )
            }
            out
        }
    }

    private suspend fun fetchYtUpcomingTeasers(
        repo: StreamRepository,
        settings: AppSettings,
        favoriteArtists: List<String>,
        favLower: Set<String>,
        nowMs: Long,
        yearNow: Int
    ): List<DetailedUpcomingRelease> {
        val seedArtist = favoriteArtists.firstOrNull()
        val q = if (!seedArtist.isNullOrBlank()) "$seedArtist new album $yearNow" else "upcoming album pre-release $yearNow"
        val tracks = repo.searchTracks(q, settings, maxResults = 8)
        return tracks.take(4).mapIndexed { idx, t ->
            val estDateMs = nowMs + ((idx + 3) * 4L * 86_400_000L)
            DetailedUpcomingRelease(
                id = "yt_up_${t.id}",
                title = t.title,
                artist = t.artist,
                artworkUrl = t.artworkUrl,
                releaseDateIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(estDateMs)),
                releaseEpochMs = estDateMs,
                releaseType = "Single",
                genre = "Pre-Release",
                trackCount = 1,
                isForYou = matchesFav(t.artist, favLower) || seedArtist != null,
                isExplicit = t.isExplicit,
                sources = listOf("YouTube Music"),
                tracklist = listOf(
                    UpcomingTrackPreview(1, t.title, t.artist, t.durationMs, isPlayableNow = true, isExplicit = t.isExplicit)
                )
            )
        }
    }

    private fun fetchItunesAlbumTracks(collectionId: Long): List<UpcomingTrackPreview> {
        val req = Request.Builder()
            .url("https://itunes.apple.com/lookup?id=$collectionId&entity=song")
            .header("User-Agent", "Mozilla/5.0")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("results") ?: return emptyList()
            val out = mutableListOf<UpcomingTrackPreview>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.optString("wrapperType") != "track") continue
                val title = o.optString("trackName").trim()
                if (title.isBlank()) continue
                out.add(
                    UpcomingTrackPreview(
                        number = o.optInt("trackNumber", out.size + 1),
                        title = title,
                        artist = o.optString("artistName"),
                        durationMs = o.optLong("trackTimeMillis", 0L),
                        isPlayableNow = o.optString("previewUrl").startsWith("http"),
                        isExplicit = o.optString("trackExplicitness").equals("explicit", true)
                    )
                )
            }
            out.sortedBy { it.number }
        }
    }

    private fun fetchDeezerAlbumTracks(albumId: Long): List<UpcomingTrackPreview> {
        val req = Request.Builder()
            .url("https://api.deezer.com/album/$albumId")
            .header("User-Agent", "Mozilla/5.0")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList())
                .optJSONObject("tracks")?.optJSONArray("data") ?: return emptyList()
            val out = mutableListOf<UpcomingTrackPreview>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                if (title.isBlank()) continue
                out.add(
                    UpcomingTrackPreview(
                        number = i + 1,
                        title = title,
                        artist = o.optJSONObject("artist")?.optString("name").orEmpty(),
                        durationMs = o.optLong("duration", 0L) * 1000L,
                        isPlayableNow = o.optBoolean("readable", false),
                        isExplicit = o.optBoolean("explicit_lyrics", false)
                    )
                )
            }
            out
        }
    }

    private fun parseIsoDateMs(iso: String): Long {
        val clean = iso.trim().take(10)
        if (clean.length < 10) return 0L
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(clean)?.time ?: 0L
        }.getOrDefault(0L)
    }

    private fun absDiffFromSoonest(epoch: Long, now: Long): Long =
        if (epoch >= now) epoch - now else (now - epoch) + 365L * 86_400_000L

    private fun hasHebrew(s: String): Boolean = s.any { it in '\u0590'..'\u05FF' }
    private fun normalizeKey(raw: String): String = raw.lowercase().replace(Regex("[^a-z0-9\\u0590-\\u05FF]"), "")
    private fun matchesFav(artist: String, favLower: Set<String>): Boolean {
        if (favLower.isEmpty()) return false
        val low = artist.lowercase()
        return favLower.any { low.contains(it) || it.contains(low) }
    }
}

/**
 * Rich Spotify Countdown-Style "ריליסים שצפויים בקרוב" Screen.
 */
@Composable
fun DetailedUpcomingReleasesScreen(
    category: BrowseCategory,
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var bundle by remember { mutableStateOf(UpcomingReleasesBundle()) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedFilter by remember { mutableStateOf(UpcomingReleaseFilter.ALL) }
    var preSavedIds by remember { mutableStateOf(UpcomingPreSaveStore.load(context)) }
    var selectedDetail by remember { mutableStateOf<DetailedUpcomingRelease?>(null) }
    var nowTickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            nowTickMs = System.currentTimeMillis()
        }
    }

    val favoriteArtists = remember(state.followedArtists, state.stats.artistPlayCounts, state.likedTracks, state.recentTracks, state.excludedArtistsFromTaste) {
        PersonalTasteAiEngine.computeRankedTasteArtists(
            context = context,
            likedTracks = state.likedTracks,
            recentTracks = state.recentTracks,
            followedArtists = state.followedArtists,
            stats = state.stats,
            excludedArtists = state.excludedArtistsFromTaste
        ).map { it.name }.take(10)
    }

    fun loadUpcoming(force: Boolean = false) {
        if (state.settings.offlineMode) {
            isLoading = false
            return
        }
        isLoading = true
        scope.launch {
            bundle = UpcomingReleasesMultiSourceFetcher.fetchUpcomingReleases(
                repo = vm.repo,
                settings = state.settings,
                favoriteArtists = favoriteArtists,
                forceRefresh = force
            )
            isLoading = false
        }
    }

    LaunchedEffect(state.settings.offlineMode) {
        loadUpcoming(force = false)
    }

    fun togglePreSave(item: DetailedUpcomingRelease) {
        val next = UpcomingPreSaveStore.toggle(context, item.id)
        preSavedIds = next
        val savedNow = item.id in next
        vm.notifyStatus(
            if (savedNow) str.t("נשמר מראש: ${item.title}", "Pre-Saved: ${item.title}")
            else str.t("הוסר מהשמורים מראש: ${item.title}", "Removed Pre-Save: ${item.title}")
        )
    }

    val filtered = remember(bundle.items, selectedFilter, preSavedIds, nowTickMs) {
        when (selectedFilter) {
            UpcomingReleaseFilter.ALL -> bundle.items
            UpcomingReleaseFilter.FOR_YOU -> bundle.items.filter { it.isForYou }.ifEmpty { bundle.items.take(10) }
            UpcomingReleaseFilter.THIS_WEEK -> bundle.items.filter { it.releaseEpochMs in nowTickMs..(nowTickMs + 7L * 86_400_000L) }
            UpcomingReleaseFilter.THIS_MONTH -> bundle.items.filter { it.releaseEpochMs in nowTickMs..(nowTickMs + 31L * 86_400_000L) }
            UpcomingReleaseFilter.ALBUMS -> bundle.items.filter { it.releaseType.equals("Album", true) }
            UpcomingReleaseFilter.SINGLES_EP -> bundle.items.filter { !it.releaseType.equals("Album", true) }
            UpcomingReleaseFilter.PRESAVED -> bundle.items.filter { it.id in preSavedIds }
        }
    }

    val forYouList = remember(bundle.items) {
        val personal = bundle.items.filter { it.isForYou }
        (personal + bundle.items).distinctBy { it.id }.take(12)
    }
    val top10Countdowns = remember(bundle.items, nowTickMs) {
        bundle.items.sortedBy { if (it.releaseEpochMs >= nowTickMs) it.releaseEpochMs - nowTickMs else Long.MAX_VALUE }.take(10)
    }
    val featuredSpotlight = filtered.firstOrNull()
    val lg = LocalLiquidGlass.current
    val accentCol = lgAccent()
    val onAccent = lgOnAccent()
    val accent = Color(category.colorHex)

    Box(modifier = Modifier.fillMaxSize().background(lgCanvasBg())) {
        LiquidGlassAmbientBackdrop(accentColor = accent)
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color.Transparent else SpotifyBlack),
        contentPadding = PaddingValues(bottom = 170.dp)
    ) {
        // 1. Rich Header
        item(key = "up_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to accent.copy(alpha = if (lg.isActive) 0.78f else 0.92f),
                            0.62f to accent.copy(alpha = 0.28f),
                            1f to if (lg.isActive) Color.Transparent else SpotifyBlack
                        )
                    )
                    .statusBarsPadding()
                    .padding(bottom = 12.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (lg.isActive) {
                            LiquidGlassCircleButton(
                                icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                contentDescription = str.back,
                                onClick = { vm.closeCategoryHub() }
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                LiquidGlassCircleButton(
                                    icon = Icons.Rounded.Refresh,
                                    contentDescription = "Refresh",
                                    onClick = { loadUpcoming(force = true) }
                                )
                                LiquidGlassCircleButton(
                                    icon = Icons.Rounded.Share,
                                    contentDescription = "Share",
                                    onClick = {
                                        val shareLink = "sonify://category/${Uri.encode(category.titleEn)}"
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "${category.displayTitle(isEn)} • OmniBeat\n$shareLink")
                                        }, str.t("שתף", "Share")))
                                    }
                                )
                            }
                        } else {
                            IconButton(
                                onClick = { vm.closeCategoryHub() },
                                modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.36f))
                            ) {
                                Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IconButton(
                                    onClick = { loadUpcoming(force = true) },
                                    modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.36f))
                                ) {
                                    Icon(Icons.Rounded.Refresh, "Refresh", tint = SpotifyWhite)
                                }
                                IconButton(
                                    onClick = {
                                        val shareLink = "sonify://category/${Uri.encode(category.titleEn)}"
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "${category.displayTitle(isEn)} • OmniBeat\n$shareLink")
                                        }, str.t("שתף", "Share")))
                                    },
                                    modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.36f))
                                ) {
                                    Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                        Text(
                            text = category.displayTitle(isEn),
                            color = SpotifyWhite,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Black,
                            lineHeight = 35.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = str.t(
                                "אלבומים וסינגלים עתידיים עם ספירה לאחור, רשימות שירים ושמירה מראש",
                                "Upcoming albums & singles with live countdowns, tracklists & Pre-Save"
                            ),
                            color = SpotifyWhite.copy(alpha = 0.84f),
                            fontSize = 12.5.sp
                        )
                        if (bundle.activeSources.isNotEmpty()) {
                            Spacer(Modifier.height(7.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Verified, null, tint = SpotifyGreen, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "${str.t("מקורות:", "Sources:")} ${bundle.activeSources.joinToString(" • ")}",
                                    color = SpotifyWhite.copy(alpha = 0.78f),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Filter Chips
        item(key = "up_filters") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(UpcomingReleaseFilter.entries) { filter ->
                    val sel = selectedFilter == filter
                    val countSuffix = if (filter == UpcomingReleaseFilter.PRESAVED && preSavedIds.isNotEmpty()) " (${preSavedIds.size})" else ""
                    Box(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                            )
                            .lgPress(cornerRadius = 50.dp) { selectedFilter = filter }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "${filter.label(isEn)}$countSuffix",
                            color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (state.settings.offlineMode) {
            item(key = "up_offline") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.CloudOff, null, tint = SpotifyGreen, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.height(8.dp))
                        Text(str.t("מצב אופליין פעיל", "Offline Mode Active"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
            }
            return@LazyColumn
        }

        if (isLoading && bundle.items.isEmpty()) {
            item(key = "up_loading") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 11.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        str.t("מושך ריליסים צפויים מ-Apple Music, MusicBrainz, Deezer ו-YouTube...", "Loading upcoming drops from Apple Music, MusicBrainz, Deezer & YouTube..."),
                        color = SpotifySubtle,
                        fontSize = 12.5.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
            return@LazyColumn
        }

        // 3. Featured Countdown Spotlight Card
        if (featuredSpotlight != null) {
            item(key = "up_spotlight") {
                val isSaved = featuredSpotlight.id in preSavedIds
                val cd = computeCountdownParts(featuredSpotlight.releaseEpochMs, nowTickMs)
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 22.dp, activeGlow = true) else Modifier)
                        .lgPress(cornerRadius = if (lg.isActive) 22.dp else 18.dp, pressedScale = 0.985f) { selectedDetail = featuredSpotlight },
                    shape = RoundedCornerShape(if (lg.isActive) 22.dp else 18.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ArtworkImage(featuredSpotlight.artworkUrl, featuredSpotlight.title, Modifier.size(96.dp), targetSizePx = 240)
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).omniBeatGlassSafeBackground(SpotifyGreen)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = translateReleaseType(featuredSpotlight.releaseType, isEn).uppercase(),
                                            color = onAccent,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                    Text(
                                        text = formatReleaseDateFriendly(featuredSpotlight.releaseEpochMs, featuredSpotlight.releaseDateIso, isEn),
                                        color = SpotifyGreen,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(featuredSpotlight.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(featuredSpotlight.artist, color = SpotifySubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                val metaLine = buildList {
                                    if (featuredSpotlight.trackCount > 0) add("${featuredSpotlight.trackCount} ${str.songs}")
                                    if (featuredSpotlight.genre.isNotBlank()) add(featuredSpotlight.genre)
                                    if (featuredSpotlight.sources.isNotEmpty()) add(featuredSpotlight.sources.first())
                                }.joinToString(" • ")
                                if (metaLine.isNotBlank()) {
                                    Text(metaLine, color = SpotifyMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }

                        if (cd.totalRemainingMs > 0L) {
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp) else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyCard))
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                CountdownUnitBox(cd.days, str.t("ימים", "DAYS"))
                                CountdownUnitBox(cd.hours, str.t("שעות", "HRS"))
                                CountdownUnitBox(cd.minutes, str.t("דקות", "MIN"))
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { togglePreSave(featuredSpotlight) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isSaved) SpotifyCard else accentCol,
                                    contentColor = if (isSaved) accentCol else onAccent
                                ),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Icon(
                                    imageVector = if (isSaved) Icons.Rounded.CheckCircle else Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = if (isSaved) str.t("שמור מראש ✓", "Pre-Saved ✓") else str.t("שמור מראש", "Pre-Save"),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp
                                )
                            }
                            OutlinedButton(
                                onClick = { selectedDetail = featuredSpotlight },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, SpotifyCard),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Icon(Icons.Rounded.QueueMusic, null, tint = SpotifyWhite, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(str.t("פרטים ורצועות", "Details & Tracks"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
            }
        }

        // 4. "בשבילכם" (For You) Horizontal Cards Shelf
        if (selectedFilter == UpcomingReleaseFilter.ALL && forYouList.isNotEmpty()) {
            item(key = "up_for_you") {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = str.t("בשבילכם", "For You"),
                    color = SpotifyWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(forYouList, key = { "upfy_${it.id}" }) { item ->
                        val isSaved = item.id in preSavedIds
                        Column(
                            modifier = Modifier
                                .width(174.dp)
                                .then(
                                    if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp)
                                    else Modifier.clip(RoundedCornerShape(14.dp)).background(SpotifyDarkSurface)
                                )
                                .lgPress(cornerRadius = if (lg.isActive) 18.dp else 14.dp, pressedScale = 0.97f) { selectedDetail = item }
                                .padding(10.dp)
                        ) {
                            Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
                                ArtworkImage(item.artworkUrl, item.title, Modifier.fillMaxSize(), targetSizePx = 280)
                                val cdBadge = formatDaysCountdownPill(item.releaseEpochMs, nowTickMs, isEn)
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(Color.Black.copy(alpha = 0.78f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(cdBadge, color = SpotifyGreen, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = formatReleaseDateFriendly(item.releaseEpochMs, item.releaseDateIso, isEn),
                                color = SpotifySubtle,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                            Text(item.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.artist, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (item.genre.isNotBlank() || item.trackCount > 0) {
                                val subMeta = buildList {
                                    add(translateReleaseType(item.releaseType, isEn))
                                    if (item.trackCount > 0) add("${item.trackCount} ${str.songs}")
                                    if (item.genre.isNotBlank()) add(item.genre)
                                }.take(2).joinToString(" • ")
                                Text(subMeta, color = SpotifyMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { togglePreSave(item) }, modifier = Modifier.size(30.dp)) {
                                    Icon(
                                        imageVector = if (isSaved) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                                        contentDescription = "Pre-Save",
                                        tint = if (isSaved) SpotifyGreen else SpotifyWhite,
                                        modifier = Modifier.size(21.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "${item.title} - ${item.artist} (${formatReleaseDateFriendly(item.releaseEpochMs, item.releaseDateIso, isEn)})")
                                        }, str.t("שתף", "Share")))
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Rounded.Share, "Share", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { selectedDetail = item }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Rounded.MoreVert, "Details", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. "10 הספירות לאחור המובילות" (Top 10 Countdowns)
        if (selectedFilter == UpcomingReleaseFilter.ALL && top10Countdowns.isNotEmpty()) {
            item(key = "up_top10") {
                Spacer(Modifier.height(22.dp))
                Text(
                    text = str.t("10 הספירות לאחור המובילות", "Top 10 Countdowns"),
                    color = SpotifyWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(top10Countdowns, key = { _, it -> "upt10_${it.id}" }) { idx, item ->
                        Column(
                            modifier = Modifier
                                .width(142.dp)
                                .lgPress(cornerRadius = if (lg.isActive) 14.dp else 10.dp, pressedScale = 0.96f) { selectedDetail = item }
                        ) {
                            Box(modifier = Modifier.size(142.dp)) {
                                ArtworkImage(item.artworkUrl, item.title, Modifier.fillMaxSize(), targetSizePx = 240)
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .omniBeatGlassSafeBackground(SpotifyGreen)
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text("#${idx + 1}", color = onAccent, fontWeight = FontWeight.Black, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = formatDaysCountdownPill(item.releaseEpochMs, nowTickMs, isEn),
                                color = SpotifyGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(item.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // 6. Complete Chronological Detailed Release Calendar
        if (filtered.isNotEmpty()) {
            item(key = "up_all_hdr") {
                Spacer(Modifier.height(22.dp))
                Text(
                    text = "${str.t("לוח השחרורים המלא", "Full Release Calendar")} (${filtered.size})",
                    color = SpotifyWhite,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(8.dp))
            }
            items(filtered, key = { "up_row_${it.id}" }) { item ->
                val isSaved = item.id in preSavedIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 5.dp)
                        .then(
                            if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp)
                            else Modifier.clip(RoundedCornerShape(14.dp)).background(SpotifyDarkSurface)
                        )
                        .lgPress(cornerRadius = if (lg.isActive) 18.dp else 14.dp, pressedScale = 0.985f) { selectedDetail = item }
                        .padding(11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(item.artworkUrl, item.title, Modifier.size(64.dp), targetSizePx = 180)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = formatReleaseDateFriendly(item.releaseEpochMs, item.releaseDateIso, isEn),
                                color = SpotifyGreen,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text("•", color = SpotifyMuted, fontSize = 11.sp)
                            Text(translateReleaseType(item.releaseType, isEn), color = SpotifySubtle, fontSize = 11.sp)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(item.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.artist, color = SpotifySubtle, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val detailLine = buildList {
                            if (item.trackCount > 0) add("${item.trackCount} ${str.songs}")
                            if (item.genre.isNotBlank()) add(item.genre)
                            if (item.labelOrCopyright.isNotBlank()) add(item.labelOrCopyright.take(26))
                            else if (item.sources.isNotEmpty()) add(item.sources.joinToString("/"))
                        }.take(3).joinToString(" • ")
                        if (detailLine.isNotBlank()) {
                            Text(detailLine, color = SpotifyMuted, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton(onClick = { togglePreSave(item) }, modifier = Modifier.size(36.dp)) {
                        Icon(
                            imageVector = if (isSaved) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                            contentDescription = "Pre-Save",
                            tint = if (isSaved) SpotifyGreen else SpotifyWhite,
                            modifier = Modifier.size(23.dp)
                        )
                    }
                }
            }
        } else if (!isLoading) {
            item(key = "up_empty") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.Event, null, tint = SpotifyMuted, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (selectedFilter == UpcomingReleaseFilter.PRESAVED) {
                            str.t("עדיין לא שמרת מראש אף ריליס", "No pre-saved releases yet")
                        } else {
                            str.t("לא נמצאו ריליסים בקטגוריה זו כרגע", "No upcoming releases in this filter right now")
                        },
                        color = SpotifySubtle,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
    }

    // Interactive Detailed Countdown Modal Sheet (Tracklist, Label, Genre, Multi-Source Verification & Pre-Release Playback)
    selectedDetail?.let { release ->
        UpcomingReleaseDetailSheet(
            release = release,
            isSaved = release.id in preSavedIds,
            nowTickMs = nowTickMs,
            state = state,
            vm = vm,
            onTogglePreSave = { togglePreSave(release) },
            onDismiss = { selectedDetail = null }
        )
    }
}

@Composable
private fun UpcomingReleaseDetailSheet(
    release: DetailedUpcomingRelease,
    isSaved: Boolean,
    nowTickMs: Long,
    state: UiState,
    vm: AppViewModel,
    onTogglePreSave: () -> Unit,
    onDismiss: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()
    var tracks by remember(release.id) { mutableStateOf(release.tracklist) }
    var isLoadingTracks by remember(release.id) { mutableStateOf(release.tracklist.isEmpty()) }
    var playingTitle by remember(release.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(release.id) {
        if (tracks.isEmpty()) {
            isLoadingTracks = true
            tracks = UpcomingReleasesMultiSourceFetcher.fetchFullTracklistForRelease(release, vm.repo, state.settings)
            isLoadingTracks = false
        }
    }

    val lg = LocalLiquidGlass.current
    val accentCol = lgAccent()
    val onAccent = lgOnAccent()
    val cd = computeCountdownParts(release.releaseEpochMs, nowTickMs)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = lgSheetBg(),
        contentColor = SpotifyWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ArtworkImage(release.artworkUrl, release.title, Modifier.size(96.dp), targetSizePx = 280)
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = translateReleaseType(release.releaseType, isEn).uppercase(),
                        color = SpotifyGreen,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(release.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = release.artist,
                        color = SpotifySubtle,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable {
                            onDismiss()
                            vm.openArtistPage(release.artist, release.artworkUrl)
                        }
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatReleaseDateFriendly(release.releaseEpochMs, release.releaseDateIso, isEn),
                        color = SpotifyGreen,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (cd.totalRemainingMs > 0L) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier.clip(RoundedCornerShape(12.dp)).background(SpotifyCard))
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    CountdownUnitBox(cd.days, str.t("ימים", "DAYS"))
                    CountdownUnitBox(cd.hours, str.t("שעות", "HRS"))
                    CountdownUnitBox(cd.minutes, str.t("דקות", "MIN"))
                }
            }

            Spacer(Modifier.height(12.dp))
            // Metadata info card
            Card(
                colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyCard),
                shape = RoundedCornerShape(if (lg.isActive) 16.dp else 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 16.dp) else Modifier)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (release.genre.isNotBlank()) {
                        DetailInfoLine(str.t("ז'אנר:", "Genre:"), release.genre)
                    }
                    if (release.trackCount > 0 || tracks.isNotEmpty()) {
                        DetailInfoLine(str.t("מספר רצועות:", "Tracks:"), "${maxOf(release.trackCount, tracks.size)}")
                    }
                    if (release.labelOrCopyright.isNotBlank()) {
                        DetailInfoLine(str.t("לייבל / זכויות:", "Label / Rights:"), release.labelOrCopyright)
                    }
                    if (release.sources.isNotEmpty()) {
                        DetailInfoLine(str.t("אומת מול:", "Verified via:"), release.sources.joinToString(" • "))
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onTogglePreSave,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSaved) SpotifyCard else accentCol,
                        contentColor = if (isSaved) accentCol else onAccent
                    ),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1f).height(42.dp)
                ) {
                    Icon(if (isSaved) Icons.Rounded.CheckCircle else Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (isSaved) str.t("שמור מראש ✓", "Pre-Saved ✓") else str.t("שמור מראש", "Pre-Save"), fontWeight = FontWeight.ExtraBold)
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        vm.openArtistPage(release.artist, release.artworkUrl)
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.height(42.dp)
                ) {
                    Icon(Icons.Rounded.Person, null, tint = SpotifyWhite, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("דף אמן", "Artist"), color = SpotifyWhite, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(16.dp))
            Text(
                text = str.t("רשימת רצועות / סינגלים מוקדמים", "Tracklist & Early Pre-Releases"),
                color = SpotifyWhite,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 15.5.sp
            )
            Spacer(Modifier.height(8.dp))

            if (isLoadingTracks) {
                Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
                }
            } else if (tracks.isEmpty()) {
                Text(
                    text = str.t("רשימת השירים המלאה עדיין לא נחשפה רשמית — ניתן ללחוץ כאן לחיפוש סינגל מוקדם.", "Full tracklist not revealed yet — tap below to search for an early single."),
                    color = SpotifySubtle,
                    fontSize = 12.5.sp
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        playingTitle = release.title
                        scope.launch {
                            val res = runCatching { vm.repo.searchTracks("${release.artist} ${release.title}", state.settings, maxResults = 6) }.getOrDefault(emptyList())
                            playingTitle = null
                            if (res.isNotEmpty()) {
                                onDismiss()
                                vm.playTrack(res.first(), res)
                            } else {
                                vm.notifyStatus(str.t("עדיין לא נמצא סינגל מוקדם להשמעה", "No early single available to play yet"))
                            }
                        }
                    },
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (playingTitle != null) {
                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Rounded.PlayArrow, null, tint = SpotifyGreen)
                        Spacer(Modifier.width(5.dp))
                        Text(str.t("חפש ונגן סינגל מוקדם", "Find & Play Early Single"), color = SpotifyWhite, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                tracks.take(25).forEach { trk ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                playingTitle = trk.title
                                scope.launch {
                                    val found = runCatching { vm.repo.searchTracks("${release.artist} ${trk.title}", state.settings, maxResults = 4) }.getOrDefault(emptyList())
                                    playingTitle = null
                                    if (found.isNotEmpty()) {
                                        onDismiss()
                                        vm.playTrack(found.first(), found)
                                    } else {
                                        vm.notifyStatus(str.t("השיר עדיין לא שוחרר להאזנה", "This track hasn't been released yet"))
                                    }
                                }
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${trk.number}", color = SpotifySubtle, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(26.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(trk.title, color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = buildList {
                                if (trk.isPlayableNow) add(str.t("זמין להאזנה", "Available now"))
                                if (trk.durationMs > 0L) add("%d:%02d".format(trk.durationMs / 60_000L, (trk.durationMs / 1000L) % 60L))
                            }.joinToString(" • ")
                            if (sub.isNotBlank()) Text(sub, color = if (trk.isPlayableNow) SpotifyGreen else SpotifyMuted, fontSize = 11.sp)
                        }
                        if (playingTitle == trk.title) {
                            CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Icon(Icons.Rounded.PlayArrow, "Play", tint = if (trk.isPlayableNow) SpotifyGreen else SpotifySubtle, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CountdownUnitBox(value: Long, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text("%02d".format(value.coerceAtLeast(0L)), color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 20.sp)
        Text(label, color = SpotifySubtle, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DetailInfoLine(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(10.dp))
        Text(value, color = SpotifyWhite, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

private data class CountdownParts(val days: Long, val hours: Long, val minutes: Long, val totalRemainingMs: Long)

private fun computeCountdownParts(releaseEpochMs: Long, nowMs: Long): CountdownParts {
    val rem = (releaseEpochMs - nowMs).coerceAtLeast(0L)
    val totalMin = rem / 60_000L
    val days = totalMin / (60L * 24L)
    val hours = (totalMin % (60L * 24L)) / 60L
    val mins = totalMin % 60L
    return CountdownParts(days, hours, mins, rem)
}

private fun formatDaysCountdownPill(releaseEpochMs: Long, nowMs: Long, isEn: Boolean): String {
    val diffMs = releaseEpochMs - nowMs
    if (diffMs <= 0L) return if (isEn) "Out now!" else "יצא עכשיו!"
    val days = (diffMs / 86_400_000L).coerceAtLeast(0L)
    val hours = (diffMs / 3_600_000L).coerceAtLeast(1L)
    return when {
        days == 0L -> if (isEn) "In ${hours}h" else "בעוד $hours שעות"
        days == 1L -> if (isEn) "Tomorrow" else "מחר"
        else -> if (isEn) "In $days days" else "בעוד $days ימים"
    }
}

private fun formatReleaseDateFriendly(epochMs: Long, iso: String, isEn: Boolean): String {
    if (epochMs <= 0L) return iso
    val cal = Calendar.getInstance().apply { timeInMillis = epochMs }
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val month = cal.get(Calendar.MONTH)
    val heMonths = listOf("בינו׳", "בפבר׳", "במרץ", "באפר׳", "במאי", "ביוני", "ביולי", "באוג׳", "בספט׳", "באוק׳", "בנוב׳", "בדצמ׳")
    val enMonths = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    return if (isEn) "Releases ${enMonths[month]} $day" else "יתפרסם ב-$day ${heMonths[month]}"
}

private fun translateReleaseType(type: String, isEn: Boolean): String {
    if (isEn) return type.ifBlank { "Album" }
    return when (type.lowercase()) {
        "single" -> "סינגל"
        "ep" -> "מיני-אלבום (EP)"
        else -> "אלבום"
    }
}
