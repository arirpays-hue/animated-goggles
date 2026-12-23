package com.sonify.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

enum class WhatsNewKind { SINGLE, ALBUM }

enum class WhatsNewFilter(val labelHe: String, val labelEn: String) {
    ALL("הכל", "All"),
    ISRAEL("חדש בישראל", "New in Israel"),
    GLOBAL("עולמי", "Global"),
    FOLLOWED("מאמנים נעקבים", "Followed Artists"),
    SINGLES("סינגלים", "Singles"),
    ALBUMS("אלבומים", "Albums"),
    POP_HIPHOP("פופ והיפ-הופ", "Pop & Hip-Hop");

    fun label(isEn: Boolean) = if (isEn) labelEn else labelHe
}

data class WhatsNewItem(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val releaseDateIso: String,
    val releaseEpochMs: Long,
    val kind: WhatsNewKind,
    val isIsraeli: Boolean,
    val isFromFollowedArtist: Boolean,
    val genreHint: String = "",
    val sourceLabel: String = "",
    val isExplicit: Boolean = false,
    val directTrack: Track? = null,
    val sourceAlbumId: String = "",
    val hasVerifiedDate: Boolean = false
)

data class WhatsNewFeedData(
    val items: List<WhatsNewItem> = emptyList(),
    val activeSources: List<String> = emptyList(),
    val fetchedAtMs: Long = 0L
)

/**
 * Multi-source fresh releases aggregator:
 * 1) Apple Music RSS (Israel + Global songs & albums)
 * 2) Deezer Editorial New Releases & Global Chart
 * 3) iTunes Fresh Releases (Followed artists + IL/US)
 * 4) YouTube Music Fresh Songs (directly playable + Israeli drops)
 */
object WhatsNewMultiSourceFetcher {

    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(11, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile private var cachedData: WhatsNewFeedData? = null
    private const val CACHE_TTL_MS = 12L * 60_000L

    fun clearCache() {
        cachedData = null
    }

    suspend fun fetchFreshReleases(
        repo: StreamRepository,
        settings: AppSettings,
        followedArtists: Set<String>,
        tasteArtists: List<String>,
        forceRefresh: Boolean = false
    ): WhatsNewFeedData = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            cachedData?.takeIf { it.items.isNotEmpty() && (now - it.fetchedAtMs) < CACHE_TTL_MS }?.let {
                return@withContext it
            }
        }

        val followedLower = followedArtists.map { it.lowercase().trim() }.filter { it.length >= 2 }.toSet()
        val yearNow = Calendar.getInstance().get(Calendar.YEAR)

        val sourcesUsed = mutableSetOf<String>()
        val allItems = coroutineScope {
            val jAppleIl = async {
                runCatching { fetchAppleRss("https://rss.marketingtools.apple.com/api/v2/il/music/most-played/25/songs.json", isIsraeli = true, kind = WhatsNewKind.SINGLE, followedLower = followedLower) }
                    .getOrDefault(emptyList())
            }
            val jAppleUs = async {
                runCatching { fetchAppleRss("https://rss.marketingtools.apple.com/api/v2/us/music/most-played/25/songs.json", isIsraeli = false, kind = WhatsNewKind.SINGLE, followedLower = followedLower) }
                    .getOrDefault(emptyList())
            }
            val jAppleIlAlbums = async {
                runCatching { fetchAppleRss("https://rss.marketingtools.apple.com/api/v2/il/music/most-played/20/albums.json", isIsraeli = true, kind = WhatsNewKind.ALBUM, followedLower = followedLower) }
                    .getOrDefault(emptyList())
            }
            val jAppleUsAlbums = async {
                runCatching { fetchAppleRss("https://rss.marketingtools.apple.com/api/v2/us/music/most-played/25/albums.json", isIsraeli = false, kind = WhatsNewKind.ALBUM, followedLower = followedLower) }
                    .getOrDefault(emptyList())
            }
            val jDeezerReleases = async {
                runCatching { fetchDeezerEditorialReleases(followedLower) }.getOrDefault(emptyList())
            }
            val jItunesFollowed = async {
                val targetArtists = (followedArtists.toList() + tasteArtists).distinct().take(5)
                runCatching { fetchItunesRecentForArtists(targetArtists, followedLower, yearNow) }.getOrDefault(emptyList())
            }
            val jYtNewIl = async {
                runCatching {
                    repo.searchTracks("שיר חדש ישראלי $yearNow", settings, maxResults = 8).map { t ->
                        WhatsNewItem(
                            id = "yt_il_${t.id}",
                            title = t.title,
                            artist = t.artist,
                            artworkUrl = t.artworkUrl,
                            releaseDateIso = "",
                            releaseEpochMs = 0L,
                            kind = WhatsNewKind.SINGLE,
                            isIsraeli = true,
                            isFromFollowedArtist = matchesArtistSet(t.artist, followedLower),
                            genreHint = "Israeli",
                            sourceLabel = "YouTube Music",
                            isExplicit = t.isExplicit,
                            directTrack = t,
                            hasVerifiedDate = false
                        )
                    }
                }.getOrDefault(emptyList())
            }
            val jYtNewGlobal = async {
                runCatching {
                    repo.searchTracks("new music friday $yearNow official", settings, maxResults = 6).map { t ->
                        WhatsNewItem(
                            id = "yt_gl_${t.id}",
                            title = t.title,
                            artist = t.artist,
                            artworkUrl = t.artworkUrl,
                            releaseDateIso = "",
                            releaseEpochMs = 0L,
                            kind = WhatsNewKind.SINGLE,
                            isIsraeli = hasHebrew(t.title) || hasHebrew(t.artist),
                            isFromFollowedArtist = matchesArtistSet(t.artist, followedLower),
                            genreHint = "Pop / Hip-Hop",
                            sourceLabel = "YouTube Music",
                            isExplicit = t.isExplicit,
                            directTrack = t,
                            hasVerifiedDate = false
                        )
                    }
                }.getOrDefault(emptyList())
            }

            val appleCombined = jAppleIl.await() + jAppleUs.await() + jAppleIlAlbums.await() + jAppleUsAlbums.await()
            val deezerCombined = jDeezerReleases.await()
            val itunesCombined = jItunesFollowed.await()
            val ytCombined = jYtNewIl.await() + jYtNewGlobal.await()

            if (appleCombined.isNotEmpty()) sourcesUsed.add("Apple Music")
            if (deezerCombined.isNotEmpty()) sourcesUsed.add("Deezer")
            if (itunesCombined.isNotEmpty()) sourcesUsed.add("iTunes")
            if (ytCombined.isNotEmpty()) sourcesUsed.add("YouTube Music")

            appleCombined + deezerCombined + itunesCombined + ytCombined
        }

        // Deduplicate by (kind + artist + title) so an Album & its title-track Single never overwrite each other!
        val dedupMap = LinkedHashMap<String, WhatsNewItem>()
        for (item in allItems) {
            if (!settings.allowExplicit && item.isExplicit) continue
            val key = "${item.kind.name}_${normalizeKey("${item.artist}_${item.title}")}"
            if (key.length < 10) continue
            val existing = dedupMap[key]
            if (existing == null) {
                dedupMap[key] = item
            } else {
                val preferNewDate = item.hasVerifiedDate && (!existing.hasVerifiedDate || item.releaseEpochMs > existing.releaseEpochMs)
                val merged = existing.copy(
                    artworkUrl = existing.artworkUrl.ifBlank { item.artworkUrl },
                    releaseDateIso = if (preferNewDate) item.releaseDateIso else existing.releaseDateIso.ifBlank { item.releaseDateIso },
                    releaseEpochMs = if (preferNewDate) item.releaseEpochMs else maxOf(existing.releaseEpochMs, item.releaseEpochMs),
                    hasVerifiedDate = existing.hasVerifiedDate || item.hasVerifiedDate,
                    isIsraeli = existing.isIsraeli || item.isIsraeli,
                    isFromFollowedArtist = existing.isFromFollowedArtist || item.isFromFollowedArtist,
                    genreHint = existing.genreHint.ifBlank { item.genreHint },
                    directTrack = existing.directTrack ?: item.directTrack,
                    sourceAlbumId = existing.sourceAlbumId.ifBlank { item.sourceAlbumId }
                )
                dedupMap[key] = merged
            }
        }

        val maxSingleAgeMs = 120L * 86_400_000L
        val maxAlbumAgeMs = 210L * 86_400_000L
        val maxFutureMs = 3L * 86_400_000L

        val allValues = dedupMap.values.toList()
        val rawAlbums = allValues.filter { it.kind == WhatsNewKind.ALBUM }
        val rawSingles = allValues.filter { it.kind == WhatsNewKind.SINGLE }

        // Strictly prioritize truly recent verified albums (last 210 days), fallback to freshest albums if fewer than 6
        val recentAlbums = rawAlbums.filter { a ->
            a.hasVerifiedDate && (now - a.releaseEpochMs) in -maxFutureMs..maxAlbumAgeMs
        }
        val finalAlbums = (if (recentAlbums.size >= 6) recentAlbums else rawAlbums)
            .sortedWith(
                compareByDescending<WhatsNewItem> { it.hasVerifiedDate }
                    .thenByDescending { it.releaseEpochMs }
                    .thenByDescending { it.isFromFollowedArtist }
            )
            .take(26)

        // Strictly prioritize truly recent verified singles (last 120 days); unverified YT drops only supplement at the end
        val verifiedRecentSingles = rawSingles.filter { s ->
            s.hasVerifiedDate && (now - s.releaseEpochMs) in -maxFutureMs..maxSingleAgeMs
        }
        val unverifiedSingles = rawSingles.filter { !it.hasVerifiedDate }
        val chosenSingles = (if (verifiedRecentSingles.size >= 12) {
            verifiedRecentSingles + unverifiedSingles.take(8)
        } else {
            val relaxedVerified = rawSingles.filter { it.hasVerifiedDate && (now - it.releaseEpochMs) <= 365L * 86_400_000L }
            (relaxedVerified + unverifiedSingles).distinctBy { it.id }
        })
            .sortedWith(
                compareByDescending<WhatsNewItem> { it.hasVerifiedDate }
                    .thenByDescending { it.isFromFollowedArtist && it.hasVerifiedDate }
                    .thenByDescending { it.releaseEpochMs }
            )
            .take(60)

        // Merge guaranteed Albums + Fresh Singles cleanly ordered by true freshness
        val combined = (finalAlbums + chosenSingles).sortedWith(
            compareByDescending<WhatsNewItem> { it.hasVerifiedDate }
                .thenByDescending { it.isFromFollowedArtist && it.hasVerifiedDate }
                .thenByDescending { it.releaseEpochMs }
        )

        WhatsNewFeedData(
            items = combined,
            activeSources = sourcesUsed.toList(),
            fetchedAtMs = now
        ).also {
            if (it.items.isNotEmpty()) cachedData = it
        }
    }

    private fun fetchAppleRss(
        url: String,
        isIsraeli: Boolean,
        kind: WhatsNewKind,
        followedLower: Set<String>
    ): List<WhatsNewItem> {
        val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val results = JSONObject(resp.body?.string() ?: return emptyList())
                .optJSONObject("feed")
                ?.optJSONArray("results") ?: return emptyList()
            val out = mutableListOf<WhatsNewItem>()
            for (i in 0 until results.length()) {
                val o = results.optJSONObject(i) ?: continue
                val id = o.optString("id").ifBlank { "${kind.name}_$i" }
                val title = o.optString("name").trim()
                val artist = o.optString("artistName").trim()
                if (title.isBlank() || artist.isBlank()) continue
                val dateIso = o.optString("releaseDate").trim()
                val epoch = parseIsoDateMs(dateIso)
                val art = o.optString("artworkUrl100")
                    .replace("100x100bb", "500x500bb")
                    .replace("200x200bb", "500x500bb")
                val genresArr = o.optJSONArray("genres")
                val genre = buildList {
                    if (genresArr != null) {
                        for (g in 0 until genresArr.length()) {
                            val name = genresArr.optJSONObject(g)?.optString("name").orEmpty()
                            if (name.isNotBlank() && !name.equals("Music", true)) add(name)
                        }
                    }
                }.take(2).joinToString(" • ")
                val isExp = o.optString("contentAdvisoryRating").equals("Explicit", true)
                out.add(
                    WhatsNewItem(
                        id = "apple_${kind.name}_$id",
                        title = title,
                        artist = artist,
                        artworkUrl = art,
                        releaseDateIso = dateIso,
                        releaseEpochMs = epoch,
                        kind = kind,
                        isIsraeli = isIsraeli || hasHebrew(title) || hasHebrew(artist),
                        isFromFollowedArtist = matchesArtistSet(artist, followedLower),
                        genreHint = genre,
                        sourceLabel = "Apple Music",
                        isExplicit = isExp,
                        sourceAlbumId = if (kind == WhatsNewKind.ALBUM) id else "",
                        hasVerifiedDate = dateIso.length >= 10 && epoch > 0L
                    )
                )
            }
            out
        }
    }

    private fun fetchDeezerEditorialReleases(followedLower: Set<String>): List<WhatsNewItem> {
        val req = Request.Builder()
            .url("https://api.deezer.com/editorial/0/releases?limit=25")
            .header("User-Agent", "Mozilla/5.0")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("data") ?: return emptyList()
            val out = mutableListOf<WhatsNewItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                val artist = o.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                if (title.isBlank() || artist.isBlank()) continue
                val art = o.optString("cover_big").ifBlank { o.optString("cover_medium") }
                val dateIso = o.optString("release_date").trim()
                val recType = o.optString("record_type").lowercase()
                val kind = if (recType == "single") WhatsNewKind.SINGLE else WhatsNewKind.ALBUM
                out.add(
                    WhatsNewItem(
                        id = "dz_rel_${o.optLong("id", i.toLong())}",
                        title = title,
                        artist = artist,
                        artworkUrl = art,
                        releaseDateIso = dateIso,
                        releaseEpochMs = parseIsoDateMs(dateIso),
                        kind = kind,
                        isIsraeli = hasHebrew(title) || hasHebrew(artist),
                        isFromFollowedArtist = matchesArtistSet(artist, followedLower),
                        genreHint = if (recType == "ep") "EP" else if (kind == WhatsNewKind.ALBUM) "Album" else "Single",
                        sourceLabel = "Deezer",
                        isExplicit = o.optBoolean("explicit_lyrics", false),
                        sourceAlbumId = if (kind == WhatsNewKind.ALBUM) o.optLong("id", 0L).takeIf { it > 0L }?.toString().orEmpty() else "",
                        hasVerifiedDate = dateIso.length >= 10 && parseIsoDateMs(dateIso) > 0L
                    )
                )
            }
            out
        }
    }

    private fun fetchDeezerChartTracks(followedLower: Set<String>): List<WhatsNewItem> {
        val req = Request.Builder()
            .url("https://api.deezer.com/chart/0/tracks?limit=20")
            .header("User-Agent", "Mozilla/5.0")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("data") ?: return emptyList()
            val now = System.currentTimeMillis()
            val out = mutableListOf<WhatsNewItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title_short").ifBlank { o.optString("title") }.trim()
                val artist = o.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                if (title.isBlank() || artist.isBlank()) continue
                val alb = o.optJSONObject("album")
                val art = alb?.optString("cover_big").orEmpty().ifBlank { alb?.optString("cover_medium").orEmpty() }
                out.add(
                    WhatsNewItem(
                        id = "dz_trk_${o.optLong("id", i.toLong())}",
                        title = title,
                        artist = artist,
                        artworkUrl = art,
                        releaseDateIso = "",
                        releaseEpochMs = now - ((i + 2) * 24L * 3_600_000L),
                        kind = WhatsNewKind.SINGLE,
                        isIsraeli = hasHebrew(title) || hasHebrew(artist),
                        isFromFollowedArtist = matchesArtistSet(artist, followedLower),
                        genreHint = "Pop / Trending",
                        sourceLabel = "Deezer",
                        isExplicit = o.optBoolean("explicit_lyrics", false)
                    )
                )
            }
            out
        }
    }

    private suspend fun fetchItunesRecentForArtists(
        artists: List<String>,
        followedLower: Set<String>,
        currentYear: Int
    ): List<WhatsNewItem> = coroutineScope {
        if (artists.isEmpty()) return@coroutineScope emptyList()
        artists.map { artistQuery ->
            async(Dispatchers.IO) {
                runCatching {
                    val enc = URLEncoder.encode(artistQuery, "UTF-8")
                    val country = if (hasHebrew(artistQuery)) "IL" else "US"
                    val url = "https://itunes.apple.com/search?term=$enc&media=music&entity=song&country=$country&limit=10"
                    val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList<WhatsNewItem>()
                        val arr = JSONObject(resp.body?.string() ?: return@use emptyList<WhatsNewItem>()).optJSONArray("results")
                            ?: return@use emptyList<WhatsNewItem>()
                        val list = mutableListOf<WhatsNewItem>()
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val dateIso = o.optString("releaseDate").take(10)
                            val yr = dateIso.take(4).toIntOrNull() ?: 0
                            if (yr < currentYear - 1) continue
                            val title = o.optString("trackName").trim()
                            val artName = o.optString("artistName").trim()
                            if (title.isBlank() || artName.isBlank()) continue
                            val art = o.optString("artworkUrl100").replace("100x100bb", "500x500bb")
                            list.add(
                                WhatsNewItem(
                                    id = "itunes_${o.optLong("trackId", i.toLong())}",
                                    title = title,
                                    artist = artName,
                                    artworkUrl = art,
                                    releaseDateIso = dateIso,
                                    releaseEpochMs = parseIsoDateMs(dateIso),
                                    kind = WhatsNewKind.SINGLE,
                                    isIsraeli = country == "IL" || hasHebrew(title) || hasHebrew(artName),
                                    isFromFollowedArtist = matchesArtistSet(artName, followedLower) || artName.contains(artistQuery, true),
                                    genreHint = o.optString("primaryGenreName"),
                                    sourceLabel = "iTunes",
                                    isExplicit = o.optString("trackExplicitness").equals("explicit", true),
                                    hasVerifiedDate = dateIso.length >= 10 && parseIsoDateMs(dateIso) > 0L
                                )
                            )
                        }
                        list
                    }
                }.getOrDefault(emptyList())
            }
        }.awaitAll().flatten()
    }

    private fun parseIsoDateMs(raw: String): Long {
        val clean = raw.trim().take(10)
        if (clean.length < 10) return 0L
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(clean)?.time
        }.getOrNull() ?: 0L
    }

    private fun hasHebrew(s: String): Boolean = s.any { it in '\u0590'..'\u05FF' }

    private fun normalizeKey(raw: String): String =
        raw.lowercase().replace(Regex("[^a-z0-9\\u0590-\\u05FF]"), "")

    private fun matchesArtistSet(artist: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        val low = artist.lowercase()
        return set.any { low.contains(it) || it.contains(low) }
    }

    /**
     * Resolves ALL tracks of a What's New Album (never just 1 single track!):
     * Tier 1: Direct YouTube Music Album (MPRE/OLAK) browse lookup -> full official tracklist
     * Tier 2: Official tracklist from Deezer Album API or Apple iTunes Lookup API resolved on YouTube in parallel
     * Tier 3: Matching YouTube Music album playlist or multi-track search fallback
     */
    suspend fun fetchFullAlbumTracks(
        item: WhatsNewItem,
        repo: StreamRepository,
        settings: AppSettings
    ): List<Track> = withContext(Dispatchers.IO) {
        val cleanArtist = repo.lyricsEngine.cleanArtist(item.artist).ifBlank { item.artist.trim() }
        val cleanAlbum = item.title.trim()

        // Tier 1: Search YouTube Music specifically for Albums (MPRE / OLAK)
        val ytmAlbumId = runCatching { searchYtMusicAlbumBrowseId(cleanArtist, cleanAlbum) }.getOrNull()
        if (!ytmAlbumId.isNullOrBlank()) {
            val ytmTracks = runCatching {
                repo.fetchPlaylistTracks(
                    playlistId = ytmAlbumId,
                    maxTracks = 60,
                    fallbackCoverUrl = item.artworkUrl,
                    fallbackArtist = cleanArtist
                )
            }.getOrDefault(emptyList())
            if (ytmTracks.size >= 2) {
                return@withContext ytmTracks.map { t ->
                    t.copy(
                        album = t.album.ifBlank { cleanAlbum },
                        artworkUrl = t.artworkUrl.ifBlank { item.artworkUrl }
                    )
                }
            }
        }

        // Tier 2: Official Tracklist from Deezer or Apple/iTunes Catalog API -> Resolve tracks on YouTube
        val officialTitles = when {
            item.sourceAlbumId.isNotBlank() && item.sourceLabel.equals("Deezer", true) ->
                runCatching { fetchDeezerAlbumTrackNames(item.sourceAlbumId) }.getOrDefault(emptyList())
            item.sourceAlbumId.isNotBlank() && (item.sourceLabel.equals("Apple Music", true) || item.sourceLabel.equals("iTunes", true)) ->
                runCatching { fetchItunesAlbumTrackNames(item.sourceAlbumId) }.getOrDefault(emptyList())
            else -> emptyList()
        }

        if (officialTitles.size >= 2) {
            val resolved = mutableListOf<Track>()
            val cap = officialTitles.take(24)
            for (batch in cap.chunked(5)) {
                val hits = coroutineScope {
                    batch.map { (trkTitle, trkArtist) ->
                        async {
                            val effectiveArtist = trkArtist.ifBlank { cleanArtist }
                            val q = "$effectiveArtist $trkTitle"
                            runCatching {
                                repo.searchTracks(q, settings, maxResults = 3).firstOrNull()
                            }.getOrNull()?.let { found ->
                                found.copy(
                                    album = cleanAlbum,
                                    artworkUrl = found.artworkUrl.ifBlank { item.artworkUrl }
                                )
                            }
                        }
                    }.awaitAll()
                }
                hits.filterNotNull().forEach { t ->
                    if (resolved.none { it.id == t.id }) resolved.add(t)
                }
            }
            if (resolved.size >= 2) return@withContext resolved
        }

        // Tier 3: YouTube Music matching album playlist
        val plHit = runCatching {
            val query = if (cleanArtist.equals("Various Artists", true)) "$cleanAlbum album" else "$cleanArtist $cleanAlbum"
            repo.searchPlaylists(query).firstOrNull { rp ->
                val tl = rp.title.lowercase()
                tl.contains(cleanAlbum.lowercase().take(12)) || cleanAlbum.lowercase().contains(tl.take(12))
            }
        }.getOrNull()
        if (plHit != null) {
            val plTracks = runCatching {
                repo.fetchPlaylistTracks(
                    playlistId = plHit.id,
                    maxTracks = 50,
                    fallbackCoverUrl = item.artworkUrl,
                    fallbackArtist = cleanArtist
                )
            }.getOrDefault(emptyList())
            if (plTracks.size >= 2) {
                return@withContext plTracks.map { t ->
                    t.copy(album = t.album.ifBlank { cleanAlbum }, artworkUrl = t.artworkUrl.ifBlank { item.artworkUrl })
                }
            }
        }

        // Final fallback: multi-track search for album songs
        val searchQuery = if (cleanArtist.equals("Various Artists", true)) cleanAlbum else "$cleanArtist $cleanAlbum"
        runCatching {
            repo.searchTracks(searchQuery, settings, maxResults = 16).map { t ->
                t.copy(album = t.album.ifBlank { cleanAlbum }, artworkUrl = t.artworkUrl.ifBlank { item.artworkUrl })
            }
        }.getOrDefault(emptyList())
    }

    private fun searchYtMusicAlbumBrowseId(artist: String, albumTitle: String): String? {
        val query = if (artist.equals("Various Artists", true)) albumTitle else "$artist $albumTitle"
        val bodyJson = JSONObject().apply {
            put("query", query)
            put("params", "EgWKAQIYAWoKEAkQBRAKEAMQBA==")
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB_REMIX"); put("clientVersion", "1.20260401.01.00"); put("hl", "he"); put("gl", "IL")
                })
            })
        }
        val req = Request.Builder()
            .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
            .header("Origin", "https://music.youtube.com")
            .header("Referer", "https://music.youtube.com/")
            .build()

        val foundAlbums = mutableListOf<Triple<String, String, String>>() // id, title, subtitle
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            extractAlbumCandidates(JSONObject(resp.body?.string() ?: return null), foundAlbums)
        }
        if (foundAlbums.isEmpty()) return null

        val normTarget = normalizeKey(albumTitle)
        val normArtist = normalizeKey(artist)
        val best = foundAlbums.maxByOrNull { (_, t, sub) ->
            val nt = normalizeKey(t)
            val ns = normalizeKey(sub)
            var score = 0
            if (nt == normTarget) score += 100
            else if (nt.contains(normTarget) || normTarget.contains(nt)) score += 65
            if (normArtist.isNotBlank() && !artist.equals("Various Artists", true) && (ns.contains(normArtist) || nt.contains(normArtist))) score += 45
            score
        }
        return best?.first
    }

    private fun extractAlbumCandidates(node: Any?, out: MutableList<Triple<String, String, String>>) {
        if (out.size >= 10 || node == null) return
        when (node) {
            is JSONObject -> {
                if (node.has("musicResponsiveListItemRenderer")) {
                    val item = node.optJSONObject("musicResponsiveListItemRenderer") ?: return
                    val bId = item.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId").orEmpty()
                    if (bId.startsWith("MPRE") || bId.startsWith("OLAK")) {
                        val cols = item.optJSONArray("flexColumns")
                        val title = extractRuns(cols?.optJSONObject(0)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text"))
                        val sub = extractRuns(cols?.optJSONObject(1)?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text"))
                        if (title.isNotBlank()) out.add(Triple(bId, title, sub))
                    }
                } else {
                    val keys = node.keys()
                    while (keys.hasNext()) extractAlbumCandidates(node.opt(keys.next()), out)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) extractAlbumCandidates(node.opt(i), out)
            }
        }
    }

    private fun extractRuns(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText")
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString { for (i in 0 until runs.length()) append(runs.optJSONObject(i)?.optString("text").orEmpty()) }
    }

    private fun fetchDeezerAlbumTrackNames(albumId: String): List<Pair<String, String>> {
        val req = Request.Builder()
            .url("https://api.deezer.com/album/$albumId/tracks?limit=40")
            .header("User-Agent", "Mozilla/5.0")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("data") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val title = o.optString("title_short").ifBlank { o.optString("title") }.trim()
                    val artist = o.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                    if (title.isNotBlank()) add(title to artist)
                }
            }
        }
    }

    private fun fetchItunesAlbumTrackNames(collectionId: String): List<Pair<String, String>> {
        val req = Request.Builder()
            .url("https://itunes.apple.com/lookup?id=$collectionId&entity=song&limit=40")
            .header("User-Agent", "Mozilla/5.0")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("results") ?: return emptyList()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (!o.optString("wrapperType").equals("track", true)) continue
                    val title = o.optString("trackName").trim()
                    val artist = o.optString("artistName").trim()
                    if (title.isNotBlank()) add(title to artist)
                }
            }
        }
    }
}

/**
 * Dedicated Spotify-style "מה חדש?" (What's New) Category Screen.
 */
@Composable
fun WhatsNewCategoryScreen(
    category: BrowseCategory,
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var feedData by remember { mutableStateOf(WhatsNewFeedData()) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedFilter by remember { mutableStateOf(WhatsNewFilter.ALL) }
    var resolvingItemId by remember { mutableStateOf<String?>(null) }
    var isPlayingAllBatch by remember { mutableStateOf(false) }

    val tasteArtists = remember(state.likedTracks, state.recentTracks, state.stats.artistPlayCounts) {
        (
            state.followedArtists.toList() +
                state.stats.artistPlayCounts.entries.sortedByDescending { it.value }.map { it.key } +
                state.likedTracks.map { it.artist } +
                state.recentTracks.map { it.artist }
            )
            .filter { it.length >= 2 && !it.equals("YouTube", true) && !it.contains("unknown", true) && it != "אמן לא ידוע" }
            .distinct()
            .take(8)
    }

    fun loadFeed(force: Boolean) {
        if (state.settings.offlineMode) {
            isLoading = false
            return
        }
        isLoading = true
        scope.launch {
            feedData = WhatsNewMultiSourceFetcher.fetchFreshReleases(
                repo = vm.repo,
                settings = state.settings,
                followedArtists = state.followedArtists,
                tasteArtists = tasteArtists,
                forceRefresh = force
            )
            isLoading = false
        }
    }

    LaunchedEffect(state.settings.offlineMode) {
        loadFeed(force = false)
    }

    fun openOrPlayWhatsNewItem(item: WhatsNewItem, addToQueueOnly: Boolean = false, autoPlayAlbum: Boolean = false) {
        if (item.kind == WhatsNewKind.ALBUM && !addToQueueOnly) {
            vm.openWhatsNewAlbum(item, autoPlayFirst = autoPlayAlbum)
            return
        }
        if (item.directTrack != null) {
            if (addToQueueOnly) vm.addToQueue(item.directTrack)
            else vm.playTrack(item.directTrack, listOf(item.directTrack))
            return
        }
        if (resolvingItemId != null) return
        resolvingItemId = item.id
        scope.launch {
            val found = runCatching {
                vm.repo.searchTracks("${item.artist} ${item.title}", state.settings, maxResults = 6)
            }.getOrDefault(emptyList())
            resolvingItemId = null
            val match = found.firstOrNull()
            if (match != null) {
                if (addToQueueOnly) vm.addToQueue(match)
                else vm.playTrack(match, found)
            }
        }
    }

    val filteredItems = remember(feedData.items, selectedFilter) {
        when (selectedFilter) {
            WhatsNewFilter.ALL -> feedData.items
            WhatsNewFilter.ISRAEL -> feedData.items.filter { it.isIsraeli }
            WhatsNewFilter.GLOBAL -> feedData.items.filter { !it.isIsraeli }
            WhatsNewFilter.FOLLOWED -> feedData.items.filter { it.isFromFollowedArtist }
            WhatsNewFilter.SINGLES -> feedData.items.filter { it.kind == WhatsNewKind.SINGLE }
            WhatsNewFilter.ALBUMS -> feedData.items.filter { it.kind == WhatsNewKind.ALBUM }
            WhatsNewFilter.POP_HIPHOP -> feedData.items.filter {
                val g = "${it.genreHint} ${it.title}".lowercase()
                g.contains("pop") || g.contains("hip") || g.contains("rap") || g.contains("r&b") || g.contains("dance") || g.contains("פופ") || g.contains("ראפ")
            }.ifEmpty { feedData.items.filter { it.kind == WhatsNewKind.SINGLE } }
        }
    }

    val followedDrops = remember(feedData.items) {
        feedData.items.filter { it.isFromFollowedArtist && (it.hasVerifiedDate || it.directTrack != null) }.take(10)
    }
    val freshAlbums = remember(filteredItems) { filteredItems.filter { it.kind == WhatsNewKind.ALBUM }.take(14) }
    val heroDrop = remember(filteredItems) { filteredItems.firstOrNull { it.artworkUrl.isNotBlank() } ?: filteredItems.firstOrNull() }

    val nowMs = remember { System.currentTimeMillis() }
    val thisWeekItems = remember(filteredItems) {
        filteredItems.filter { it.hasVerifiedDate && it.releaseEpochMs > 0L && (nowMs - it.releaseEpochMs) <= 21L * 86_400_000L }
    }
    val earlierItems = remember(filteredItems, thisWeekItems) {
        val weekIds = thisWeekItems.map { it.id }.toSet()
        filteredItems.filterNot { it.id in weekIds }
    }

    val lg = LocalLiquidGlass.current
    val accent = Color(category.colorHex)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(lgCanvasBg())
    ) {
        LiquidGlassAmbientBackdrop(accentColor = accent)
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(if (lg.isActive) Color.Transparent else SpotifyBlack),
        contentPadding = PaddingValues(bottom = 170.dp)
    ) {
        // 1. Spotify-Style Olive-Emerald Gradient Hero Header
        item(key = "wn_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            0f to accent.copy(alpha = if (lg.isActive) 0.75f else 0.92f),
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
                                    onClick = { loadFeed(force = true) }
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
                                    onClick = { loadFeed(force = true) },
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

                    Spacer(Modifier.height(10.dp))
                    Column(modifier = Modifier.padding(horizontal = 18.dp)) {
                        Text(
                            text = category.displayTitle(isEn),
                            color = SpotifyWhite,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Black
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = str.t(
                                "הסינגלים והאלבומים החדשים ביותר מהאמנים והמצעדים המובילים",
                                "The freshest singles and albums across top charts & your artists"
                            ),
                            color = SpotifyWhite.copy(alpha = 0.85f),
                            fontSize = 13.sp
                        )
                        if (feedData.activeSources.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Rounded.Verified, null, tint = SpotifyGreen, modifier = Modifier.size(14.dp))
                                Text(
                                    text = "${str.t("מקורות מסונכרנים:", "Live sources:")} ${feedData.activeSources.joinToString(" • ")}",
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

        // 2. Filter Chips Row
        item(key = "wn_filters") {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(WhatsNewFilter.entries) { filter ->
                    val sel = selectedFilter == filter
                    Box(
                        modifier = Modifier
                            .then(
                                if (lg.isActive) Modifier.liquidGlassPill(selected = sel)
                                else Modifier.clip(RoundedCornerShape(50)).background(if (sel) SpotifyGreen else SpotifyCard)
                            )
                            .lgPress(cornerRadius = 50.dp) { selectedFilter = filter }
                            .padding(horizontal = 15.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = filter.label(isEn),
                            color = if (lg.isActive) SpotifyWhite else if (sel) Color.Black else SpotifyWhite,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (state.settings.offlineMode) {
            item(key = "wn_offline") {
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
                        Spacer(Modifier.height(4.dp))
                        Text(str.t("כבה את מצב האופליין כדי למשוך שחרורים חדשים.", "Disable Offline Mode to load fresh releases."), color = SpotifySubtle, fontSize = 12.5.sp)
                    }
                }
            }
            return@LazyColumn
        }

        if (isLoading && feedData.items.isEmpty()) {
            item(key = "wn_loading") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 11.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        str.t("מושך שחרורים חדשים מ-Apple Music, Deezer, iTunes ו-YouTube...", "Syncing fresh drops from Apple Music, Deezer, iTunes & YouTube..."),
                        color = SpotifySubtle,
                        fontSize = 12.5.sp
                    )
                }
            }
            return@LazyColumn
        }

        // 3. Featured Spotlight Drop + Play Fresh Mix Button
        if (heroDrop != null) {
            item(key = "wn_hero_drop") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 20.dp, activeGlow = true) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            ArtworkImage(heroDrop.artworkUrl, heroDrop.title, Modifier.size(86.dp), targetSizePx = 220)
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Box(
                                        modifier = Modifier.clip(RoundedCornerShape(4.dp)).omniBeatGlassSafeBackground(SpotifyGreen)
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = if (heroDrop.kind == WhatsNewKind.ALBUM) str.t("אלבום חדש", "NEW ALBUM") else str.t("שחרור חם", "HOT DROP"),
                                            color = lgOnAccent(),
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Black
                                        )
                                    }
                                    val dateBadge = formatRelativeReleaseDate(heroDrop.releaseDateIso, heroDrop.releaseEpochMs, heroDrop.hasVerifiedDate, isEn)
                                    if (dateBadge.isNotBlank()) {
                                        Text(dateBadge, color = SpotifySubtle, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(heroDrop.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(heroDrop.artist, color = SpotifySubtle, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (heroDrop.genreHint.isNotBlank()) {
                                    Text("${heroDrop.genreHint} • ${heroDrop.sourceLabel}", color = SpotifyMuted, fontSize = 11.sp, maxLines = 1)
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { openOrPlayWhatsNewItem(heroDrop) },
                                enabled = resolvingItemId != heroDrop.id,
                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                if (resolvingItemId == heroDrop.id) {
                                    CircularProgressIndicator(color = lgOnAccent(), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                } else {
                                    Icon(
                                        if (heroDrop.kind == WhatsNewKind.ALBUM) Icons.Rounded.Album else Icons.Rounded.PlayArrow,
                                        null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        if (heroDrop.kind == WhatsNewKind.ALBUM) str.t("פתח אלבום", "Open Album")
                                        else str.t("הפעל עכשיו", "Play Now"),
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    if (isPlayingAllBatch) return@OutlinedButton
                                    isPlayingAllBatch = true
                                    scope.launch {
                                        val directTracks = filteredItems.mapNotNull { it.directTrack }.toMutableList()
                                        if (directTracks.size < 8) {
                                            val extra = coroutineScope {
                                                filteredItems.filter { it.directTrack == null }.take(6).map { itm ->
                                                    async {
                                                        runCatching { vm.repo.searchTracks("${itm.artist} ${itm.title}", state.settings, maxResults = 1).firstOrNull() }.getOrNull()
                                                    }
                                                }.awaitAll().filterNotNull()
                                            }
                                            directTracks.addAll(extra)
                                        }
                                        val cleanQueue = directTracks.distinctBy { it.id }
                                        isPlayingAllBatch = false
                                        if (cleanQueue.isNotEmpty()) {
                                            vm.playTrack(cleanQueue.first(), cleanQueue)
                                        }
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, SpotifyCard),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                if (isPlayingAllBatch) {
                                    CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                } else {
                                    Icon(Icons.Rounded.Shuffle, null, tint = SpotifyGreen, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(str.t("הפעל מיקס חדשים", "Play Fresh Mix"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. New from Followed Artists Shelf (if available and on ALL filter)
        if (selectedFilter == WhatsNewFilter.ALL && followedDrops.isNotEmpty()) {
            item(key = "wn_followed_shelf") {
                Spacer(Modifier.height(14.dp))
                Text(
                    text = str.t("חדש מאמנים שאתם עוקבים אחריהם", "New From Artists You Follow"),
                    color = SpotifyWhite,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(followedDrops, key = { "wnf_${it.id}" }) { item ->
                        Column(
                            modifier = Modifier.width(138.dp).spotifyPressClickable { openOrPlayWhatsNewItem(item) }
                        ) {
                            Box(modifier = Modifier.size(138.dp)) {
                                ArtworkImage(item.artworkUrl, item.title, Modifier.fillMaxSize(), targetSizePx = 240)
                                if (resolvingItemId == item.id) {
                                    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                                        CircularProgressIndicator(color = SpotifyGreen, strokeWidth = 2.5.dp, modifier = Modifier.size(26.dp))
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(item.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // 5. Fresh Albums & EPs Shelf
        if (selectedFilter != WhatsNewFilter.SINGLES && freshAlbums.isNotEmpty()) {
            item(key = "wn_albums_shelf") {
                Spacer(Modifier.height(20.dp))
                Text(
                    text = str.t("אלבומים ומיני-אלבומים חדשים", "New Albums & EPs"),
                    color = SpotifyWhite,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(10.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(freshAlbums, key = { "wna_${it.id}" }) { alb ->
                        Column(
                            modifier = Modifier.width(142.dp).spotifyPressClickable {
                                vm.openWhatsNewAlbum(alb, autoPlayFirst = false)
                            }
                        ) {
                            Box(modifier = Modifier.size(142.dp)) {
                                ArtworkImage(alb.artworkUrl, alb.title, Modifier.fillMaxSize(), targetSizePx = 240)
                                Box(
                                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                                        .clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.72f))
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Text(str.t("אלבום", "ALBUM"), color = SpotifyGreen, fontSize = 9.sp, fontWeight = FontWeight.Black)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(alb.title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(alb.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // 6. Chronological Feed — "חדש השבוע"
        if (thisWeekItems.isNotEmpty()) {
            item(key = "wn_week_hdr") {
                Spacer(Modifier.height(22.dp))
                Text(
                    text = str.t("חדש", "New"),
                    color = SpotifyWhite,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(8.dp))
            }
            items(thisWeekItems, key = { "wnw_${it.id}" }) { item ->
                WhatsNewReleaseCard(
                    item = item,
                    isResolving = resolvingItemId == item.id,
                    isCurrentPlaying = state.currentTrack?.let { cur ->
                        cur.title.equals(item.title, true) && cur.artist.contains(item.artist.take(8), true)
                    } == true && state.isPlaying,
                    isEn = isEn,
                    onOpenCard = { openOrPlayWhatsNewItem(item, autoPlayAlbum = false) },
                    onPlay = { openOrPlayWhatsNewItem(item, autoPlayAlbum = true) },
                    onAddQueue = { openOrPlayWhatsNewItem(item, addToQueueOnly = true) },
                    onOpenArtist = { vm.openArtistPage(item.artist, item.artworkUrl) },
                    onShare = {
                        val txt = "${item.title} - ${item.artist} (${item.sourceLabel})"
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, txt)
                        }, str.t("שתף", "Share")))
                    }
                )
            }
        }

        // 7. Chronological Feed — "מוקדם יותר"
        if (earlierItems.isNotEmpty()) {
            item(key = "wn_earlier_hdr") {
                Spacer(Modifier.height(18.dp))
                Text(
                    text = str.t("מוקדם יותר", "Earlier"),
                    color = SpotifyWhite,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
                Spacer(Modifier.height(8.dp))
            }
            items(earlierItems, key = { "wne_${it.id}" }) { item ->
                WhatsNewReleaseCard(
                    item = item,
                    isResolving = resolvingItemId == item.id,
                    isCurrentPlaying = state.currentTrack?.let { cur ->
                        cur.title.equals(item.title, true) && cur.artist.contains(item.artist.take(8), true)
                    } == true && state.isPlaying,
                    isEn = isEn,
                    onOpenCard = { openOrPlayWhatsNewItem(item, autoPlayAlbum = false) },
                    onPlay = { openOrPlayWhatsNewItem(item, autoPlayAlbum = true) },
                    onAddQueue = { openOrPlayWhatsNewItem(item, addToQueueOnly = true) },
                    onOpenArtist = { vm.openArtistPage(item.artist, item.artworkUrl) },
                    onShare = {
                        val txt = "${item.title} - ${item.artist} (${item.sourceLabel})"
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, txt)
                        }, str.t("שתף", "Share")))
                    }
                )
            }
        }

        if (filteredItems.isEmpty() && !isLoading) {
            item(key = "wn_empty") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.NewReleases, null, tint = SpotifyMuted, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (selectedFilter == WhatsNewFilter.FOLLOWED) {
                            str.t("אין עדיין שחרורים חדשים מהאמנים הנעקבים — עקוב אחרי אמנים נוספים!", "No recent drops from followed artists yet — follow more artists!")
                        } else {
                            str.t("לא נמצאו שחרורים בקטגוריה זו כרגע", "No releases found in this filter right now")
                        },
                        color = SpotifySubtle,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun WhatsNewReleaseCard(
    item: WhatsNewItem,
    isResolving: Boolean,
    isCurrentPlaying: Boolean,
    isEn: Boolean,
    onOpenCard: () -> Unit,
    onPlay: () -> Unit,
    onAddQueue: () -> Unit,
    onOpenArtist: () -> Unit,
    onShare: () -> Unit
) {
    val lg = LocalLiquidGlass.current
    val dateText = remember(item.releaseDateIso, item.releaseEpochMs, isEn) {
        formatRelativeReleaseDate(item.releaseDateIso, item.releaseEpochMs, item.hasVerifiedDate, isEn)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp)
                else Modifier.clip(RoundedCornerShape(14.dp)).background(SpotifyDarkSurface)
            )
            .lgPress(cornerRadius = if (lg.isActive) 18.dp else 14.dp, pressedScale = 0.985f, onClick = onOpenCard)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(72.dp)) {
                ArtworkImage(
                    url = item.artworkUrl,
                    contentDescription = item.title,
                    modifier = Modifier.fillMaxSize(),
                    trackId = item.directTrack?.id.orEmpty(),
                    targetSizePx = 180
                )
                if (isCurrentPlaying) {
                    Box(
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.52f)),
                        contentAlignment = Alignment.Center
                    ) {
                        SpotifyPlayingBars(isPlaying = true, color = SpotifyGreen, size = 18.dp)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (dateText.isNotBlank()) {
                        Text(dateText, color = SpotifyGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("•", color = SpotifyMuted, fontSize = 11.sp)
                    Text(
                        text = if (item.kind == WhatsNewKind.ALBUM) {
                            if (isEn) "Album" else "אלבום"
                        } else {
                            if (isEn) "Single" else "סינגל"
                        },
                        color = SpotifySubtle,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (item.sourceLabel.isNotBlank()) {
                        Text("• ${item.sourceLabel}", color = SpotifyMuted, fontSize = 10.sp, maxLines = 1)
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = item.title,
                    color = if (isCurrentPlaying) SpotifyGreen else SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (item.isExplicit) {
                        Box(
                            modifier = Modifier.padding(end = 5.dp).clip(RoundedCornerShape(3.dp))
                                .background(SpotifySubtle.copy(alpha = 0.8f)).padding(horizontal = 3.5.dp, vertical = 0.5.dp)
                        ) { Text("E", color = Color.Black, fontSize = 8.5.sp, fontWeight = FontWeight.Black) }
                    }
                    Text(
                        text = item.artist,
                        color = SpotifySubtle,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(onClick = onOpenArtist)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = onAddQueue, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.AddCircleOutline, "Queue", tint = SpotifySubtle, modifier = Modifier.size(21.dp))
                }
                IconButton(onClick = onOpenArtist, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Person, "Artist", tint = SpotifySubtle, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = onShare, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Rounded.Share, "Share", tint = SpotifySubtle, modifier = Modifier.size(19.dp))
                }
            }

            val playTint = if (lg.isActive) lgOnAccent() else Color.Black
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .then(
                        if (lg.isActive) Modifier.background(lgPlayOrbBrush())
                        else Modifier.background(SpotifyWhite)
                    )
                    .lgPress(cornerRadius = 50.dp, pressedScale = 0.90f, onClick = onPlay),
                contentAlignment = Alignment.Center
            ) {
                if (isResolving) {
                    CircularProgressIndicator(color = playTint, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Icon(
                        imageVector = if (isCurrentPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                        contentDescription = "Play",
                        tint = playTint,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

private fun formatRelativeReleaseDate(iso: String, epochMs: Long, hasVerifiedDate: Boolean, isEn: Boolean): String {
    if (!hasVerifiedDate || epochMs <= 0L) {
        return if (isEn) "Trending" else "חם עכשיו"
    }
    val diffDays = ((System.currentTimeMillis() - epochMs) / 86_400_000L).coerceAtLeast(0L)
    return when {
        diffDays == 0L -> if (isEn) "Today" else "היום"
        diffDays == 1L -> if (isEn) "Yesterday" else "אתמול"
        diffDays in 2L..6L -> if (isEn) "${diffDays}d ago" else "לפני $diffDays ימים"
        diffDays in 7L..13L -> if (isEn) "This week" else "השבוע"
        diffDays in 14L..30L -> if (isEn) "This month" else "החודש"
        iso.length >= 10 -> iso
        else -> if (isEn) "Recent" else "חדש"
    }
}
