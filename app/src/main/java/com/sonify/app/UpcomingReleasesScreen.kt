@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class RealUpcomingRelease(
    val id: String,
    val title: String,
    val artist: String,
    val artworkUrl: String,
    val releaseDateMs: Long,
    val releaseDateIso: String,
    val isAlbum: Boolean = true,
    val preSaveCountLabel: String = "",
    val sourceUrl: String = "",
    val matchedFavoriteArtist: Boolean = false
)

/**
 * Fetches 100% REAL scheduled upcoming album & single releases from:
 * 1. Apple iTunes Pre-Order / Upcoming Search API (for user's favorite artists + trending global/Israeli artists)
 * 2. MusicBrainz Official Scheduled Releases API (next 90 days) enriched with Cover Art Archive / iTunes HD covers
 */
object RealUpcomingReleasesFetcher {

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(14, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val mbUserAgent = "SonifyMusicApp/1.0 (https://github.com/sonify)"

    @Volatile private var cachedKey: String = ""
    @Volatile private var cachedAtMs: Long = 0L
    @Volatile private var cachedResult: Pair<List<RealUpcomingRelease>, List<RealUpcomingRelease>>? = null

    suspend fun fetchRealUpcoming(
        favoriteArtists: List<String>,
        isEn: Boolean
    ): Pair<List<RealUpcomingRelease>, List<RealUpcomingRelease>> = withContext(Dispatchers.IO) {
        val cleanFavs = favoriteArtists
            .map { it.trim() }
            .filter { it.length >= 2 && !it.equals("YouTube", true) && !it.equals("אמן", true) }
            .distinct()
            .take(8)

        val key = "${cleanFavs.joinToString(",")}_$isEn"
        val prev = cachedResult
        if (prev != null && cachedKey == key && (System.currentTimeMillis() - cachedAtMs) < 30L * 60_000L) {
            return@withContext prev
        }

        val nowMs = System.currentTimeMillis()
        val todayStartMs = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val globalRadarArtists = listOf(
            "The Weeknd", "Billie Eilish", "Taylor Swift", "Dua Lipa", "Bad Bunny",
            "Imagine Dragons", "Coldplay", "Sabrina Carpenter", "Noah Kahan", "Travis Scott",
            "Bruno Mars", "Lady Gaga", "Lana Del Rey", "Kendrick Lamar", "עומר אדם", "נועה קירל", "עדן חסון"
        )

        val (favHits, mbHits, globalHits) = coroutineScope {
            val jFav = async {
                cleanFavs.map { artist ->
                    async { fetchItunesFutureForArtist(artist, todayStartMs, isFavorite = true) }
                }.awaitAll().flatten()
            }
            val jMb = async {
                fetchMusicBrainzOfficialUpcoming(todayStartMs)
            }
            val jGlobal = async {
                globalRadarArtists.filterNot { g -> cleanFavs.any { it.equals(g, true) } }
                    .shuffled()
                    .take(8)
                    .map { artist ->
                        async { fetchItunesFutureForArtist(artist, todayStartMs, isFavorite = false) }
                    }.awaitAll().flatten()
            }
            Triple(jFav.await(), jMb.await(), jGlobal.await())
        }

        val combined = (favHits + globalHits + mbHits)
            .filter { it.title.isNotBlank() && it.artist.isNotBlank() && it.releaseDateMs >= todayStartMs }
            .distinctBy { "${it.artist.lowercase().take(16)}_${it.title.lowercase().take(20)}" }
            .sortedBy { it.releaseDateMs }

        // Enrich any MusicBrainz item missing artwork via iTunes lookup
        val enriched = coroutineScope {
            combined.take(28).map { item ->
                async {
                    if (item.artworkUrl.isNotBlank()) item
                    else {
                        val art = lookupItunesArtwork("${item.artist} ${item.title}")
                            .ifBlank { lookupItunesArtwork(item.artist) }
                        item.copy(artworkUrl = art)
                    }
                }
            }.awaitAll()
        }

        val withArt = enriched.filter { it.artworkUrl.isNotBlank() }.ifEmpty { enriched }

        val forYou = withArt
            .filter { item ->
                item.matchedFavoriteArtist ||
                    cleanFavs.any { fa -> item.artist.contains(fa, true) || fa.contains(item.artist, true) }
            }
            .ifEmpty { withArt.take(6) }
            .take(10)

        val topCountdowns = withArt
            .sortedWith(
                compareBy<RealUpcomingRelease> {
                    val days = ((it.releaseDateMs - nowMs) / 86_400_000L).coerceAtLeast(0L)
                    if (days in 1L..45L) 0 else 1
                }.thenBy { it.releaseDateMs }
            )
            .take(10)

        val out = forYou to topCountdowns
        if (forYou.isNotEmpty() || topCountdowns.isNotEmpty()) {
            cachedKey = key
            cachedAtMs = System.currentTimeMillis()
            cachedResult = out
        }
        out
    }

    private fun fetchItunesFutureForArtist(
        artistName: String,
        todayStartMs: Long,
        isFavorite: Boolean
    ): List<RealUpcomingRelease> {
        val enc = URLEncoder.encode(artistName, "UTF-8")
        val url = "https://itunes.apple.com/search?term=$enc&media=music&entity=album&limit=12&country=us"
        return runCatching {
            val req = Request.Builder().url(url).header("User-Agent", mbUserAgent).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val results = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("results") ?: return@use emptyList()
                buildList {
                    for (i in 0 until results.length()) {
                        val o = results.optJSONObject(i) ?: continue
                        val relIso = o.optString("releaseDate").trim()
                        val relMs = parseIsoDateToMs(relIso) ?: continue
                        if (relMs <= todayStartMs) continue // Strictly future scheduled releases only!

                        val title = o.optString("collectionName").trim()
                        val artist = o.optString("artistName").trim()
                        val rawArt = o.optString("artworkUrl100").trim()
                        val hdArt = rawArt.replace("100x100bb", "600x600bb")
                        val colId = o.optLong("collectionId", 0L)
                        val trackCount = o.optInt("trackCount", 1)
                        val colUrl = o.optString("collectionViewUrl").trim()
                        if (title.isBlank() || artist.isBlank()) continue

                        add(
                            RealUpcomingRelease(
                                id = "it_${if (colId > 0) colId else abs((artist + title).hashCode())}",
                                title = title,
                                artist = artist,
                                artworkUrl = hdArt,
                                releaseDateMs = relMs,
                                releaseDateIso = relIso.take(10),
                                isAlbum = trackCount >= 4,
                                sourceUrl = colUrl,
                                matchedFavoriteArtist = isFavorite
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchMusicBrainzOfficialUpcoming(todayStartMs: Long): List<RealUpcomingRelease> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val calStart = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { add(Calendar.DAY_OF_YEAR, 1) }
        val calEnd = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { add(Calendar.DAY_OF_YEAR, 90) }
        val startStr = fmt.format(calStart.time)
        val endStr = fmt.format(calEnd.time)

        val rawQuery = "date:[$startStr TO $endStr] AND status:official"
        val encQ = URLEncoder.encode(rawQuery, "UTF-8")
        val url = "https://musicbrainz.org/ws/2/release/?query=$encQ&fmt=json&limit=35"

        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", mbUserAgent)
                .header("Accept", "application/json")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("releases") ?: return@use emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val dateStr = o.optString("date").trim()
                        if (dateStr.length < 10) continue // Need exact YYYY-MM-DD for accurate countdown
                        val relMs = parseIsoDateToMs(dateStr) ?: continue
                        if (relMs <= todayStartMs) continue

                        val title = o.optString("title").trim()
                        val mbid = o.optString("id").trim()
                        val rgId = o.optJSONObject("release-group")?.optString("id").orEmpty()
                        val primaryType = o.optJSONObject("release-group")?.optString("primary-type").orEmpty()
                        val artistCredit = o.optJSONArray("artist-credit")
                        val artistName = buildString {
                            if (artistCredit != null) {
                                for (k in 0 until artistCredit.length()) {
                                    val ac = artistCredit.optJSONObject(k) ?: continue
                                    append(ac.optString("name"))
                                    append(ac.optString("joinphrase"))
                                }
                            }
                        }.trim()
                        if (title.isBlank() || artistName.isBlank() || artistName.equals("Various Artists", true)) continue

                        val coverCandidate = if (rgId.isNotBlank()) "https://coverartarchive.org/release-group/$rgId/front-500" else ""
                        add(
                            RealUpcomingRelease(
                                id = "mb_${mbid.ifBlank { abs((artistName + title).hashCode()).toString() }}",
                                title = title,
                                artist = artistName,
                                artworkUrl = "", // Will resolve HD artwork cleanly via iTunes lookup
                                releaseDateMs = relMs,
                                releaseDateIso = dateStr.take(10),
                                isAlbum = !primaryType.equals("Single", true),
                                sourceUrl = if (mbid.isNotBlank()) "https://musicbrainz.org/release/$mbid" else coverCandidate
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun lookupItunesArtwork(query: String): String {
        if (query.isBlank()) return ""
        return runCatching {
            val enc = URLEncoder.encode(query, "UTF-8")
            val url = "https://itunes.apple.com/search?term=$enc&media=music&limit=1"
            val req = Request.Builder().url(url).header("User-Agent", mbUserAgent).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val arr = JSONObject(resp.body?.string() ?: return@use "").optJSONArray("results") ?: return@use ""
                val raw = arr.optJSONObject(0)?.optString("artworkUrl100").orEmpty()
                if (raw.isNotBlank()) raw.replace("100x100bb", "600x600bb") else ""
            }
        }.getOrDefault("")
    }

    private fun parseIsoDateToMs(raw: String): Long? {
        if (raw.length < 10) return null
        val ymd = raw.take(10)
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(ymd)?.time
        }.getOrNull()
    }
}

private fun formatUpcomingDateLabel(releaseMs: Long, isEn: Boolean, preferDaysCountdown: Boolean): String {
    val nowMs = System.currentTimeMillis()
    val daysLeft = ((releaseMs - nowMs + 43_200_000L) / 86_400_000L).coerceAtLeast(0L)

    if (preferDaysCountdown && daysLeft in 1L..30L) {
        return when {
            daysLeft == 1L -> if (isEn) "Releases tomorrow" else "יפורסם מחר"
            else -> if (isEn) "Releases in $daysLeft days" else "יפורסם בעוד $daysLeft ימים"
        }
    }
    if (daysLeft == 0L) return if (isEn) "Releases today" else "מתפרסם היום"

    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = releaseMs }
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val monthIdx = cal.get(Calendar.MONTH)
    val heMonths = listOf("בינו'", "בפבר'", "במרץ", "באפר'", "במאי", "ביוני", "ביולי", "באוג'", "בספט'", "באוק'", "בנוב'", "בדצמ'")
    val enMonths = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    return if (isEn) {
        "Releases ${enMonths.getOrElse(monthIdx) { "" }} $day"
    } else {
        "יתפרסם ב-$day ${heMonths.getOrElse(monthIdx) { "" }}"
    }
}

// =====================================================================
// SPOTIFY-EXACT "UPCOMING RELEASES" / "ריליסים שצפויים בקרוב" SCREEN
// =====================================================================
@Composable
fun UpcomingReleasesHubView(
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("sonify_presaves", Context.MODE_PRIVATE) }

    val initPresaved: Set<String> = remember { prefs.getStringSet("presaved_ids", emptySet()).orEmpty() }
    var preSavedIds by remember { mutableStateOf(initPresaved) }

    val initList: List<RealUpcomingRelease> = emptyList()
    var forYouReleases by remember { mutableStateOf(initList) }
    var topCountdowns by remember { mutableStateOf(initList) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedMenuRelease by remember { mutableStateOf<RealUpcomingRelease?>(null) }

    val favArtists = remember(state.followedArtists, state.stats.artistPlayCounts, state.likedTracks, state.recentTracks) {
        (
            state.followedArtists.toList() +
                state.stats.artistPlayCounts.entries.sortedByDescending { it.value }.map { it.key } +
                state.likedTracks.map { it.artist } +
                state.recentTracks.map { it.artist }
            )
            .map { vm.repo.lyricsEngine.cleanArtist(it) }
            .filter { it.length >= 2 }
            .distinct()
            .take(10)
    }

    LaunchedEffect(favArtists, isEn, state.settings.offlineMode) {
        if (state.settings.offlineMode) {
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        val (forYou, top10) = runCatching {
            RealUpcomingReleasesFetcher.fetchRealUpcoming(favArtists, isEn)
        }.getOrDefault(emptyList<RealUpcomingRelease>() to emptyList())
        forYouReleases = forYou
        topCountdowns = top10
        isLoading = false
    }

    fun togglePreSave(item: RealUpcomingRelease) {
        val updated = if (item.id in preSavedIds) preSavedIds - item.id else preSavedIds + item.id
        preSavedIds = updated
        prefs.edit().putStringSet("presaved_ids", updated).apply()
        val msg = if (item.id in updated) {
            str.t("\"${item.title}\" נשמר מראש! נודיע כשהשיר ייצא", "Pre-saved \"${item.title}\"!")
        } else {
            str.t("השמירה מראש בוטלה", "Removed pre-save")
        }
        vm.notifyStatus(msg)
    }

    fun shareRelease(item: RealUpcomingRelease) {
        val dateLbl = formatUpcomingDateLabel(item.releaseDateMs, isEn, preferDaysCountdown = false)
        val shareText = "${item.title} - ${item.artist}\n$dateLbl\n${item.sourceUrl}".trim()
        runCatching {
            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, shareText)
            }, str.t("שתף ריליס קרוב", "Share Upcoming Release")))
        }
    }

    val lg = LocalLiquidGlass.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(lgCanvasBg())
    ) {
        LiquidGlassAmbientBackdrop(accentColor = Color(0xFF6A1B4D))
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(if (lg.isActive) Color.Transparent else SpotifyBlack),
        contentPadding = PaddingValues(bottom = 180.dp)
    ) {
        // Spotify-Exact Deep Plum Gradient Header
        item(key = "upc_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF3E132B).copy(alpha = if (lg.isActive) 0.78f else 1f),
                                Color(0xFF1F0C18).copy(alpha = if (lg.isActive) 0.36f else 1f),
                                if (lg.isActive) Color.Transparent else SpotifyBlack
                            )
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (lg.isActive) {
                            LiquidGlassCircleButton(
                                icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                contentDescription = str.back,
                                onClick = { vm.closeCategoryHub() }
                            )
                            LiquidGlassCircleButton(
                                icon = Icons.Rounded.Share,
                                contentDescription = "Share",
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "OmniBeat • ${str.t("ריליסים שצפויים בקרוב", "Upcoming Releases")}")
                                        }, str.t("שתף", "Share")))
                                    }
                                }
                            )
                        } else {
                            IconButton(onClick = { vm.closeCategoryHub() }) {
                                Icon(
                                    if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                                    contentDescription = str.back,
                                    tint = SpotifyWhite
                                )
                            }
                            IconButton(onClick = {
                                runCatching {
                                    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "OmniBeat • ${str.t("ריליסים שצפויים בקרוב", "Upcoming Releases")}")
                                    }, str.t("שתף", "Share")))
                                }
                            }) {
                                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = SpotifyWhite)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = str.t("ריליסים שצפויים בקרוב", "Upcoming Releases"),
                        color = SpotifyWhite,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.5).sp,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                }
            }
        }

        if (isLoading) {
            item(key = "upc_loading") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 11.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = str.t("בודק ריליסים רשמיים שצפויים לצאת בקרוב...", "Checking official scheduled upcoming releases..."),
                            color = SpotifySubtle,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        } else if (forYouReleases.isEmpty() && topCountdowns.isEmpty()) {
            item(key = "upc_empty") {
                Text(
                    text = if (state.settings.offlineMode) {
                        str.t("ריליסים צפויים דורשים חיבור לאינטרנט", "Upcoming releases require internet")
                    } else {
                        str.t("לא נמצאו ריליסים מתוזמנים כרגע — נסה שוב בעוד רגע", "No scheduled releases found right now")
                    },
                    color = SpotifySubtle,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            // Section 1: "בשבילכם" (For You — Exact Spotify Layout)
            if (forYouReleases.isNotEmpty()) {
                item(key = "upc_for_you") {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = str.t("בשבילכם", "For you"),
                        color = SpotifyWhite,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(forYouReleases, key = { "fy_${it.id}" }) { rel ->
                            SpotifyUpcomingReleaseCard(
                                item = rel,
                                dateLabel = formatUpcomingDateLabel(rel.releaseDateMs, isEn, preferDaysCountdown = false),
                                isPreSaved = rel.id in preSavedIds,
                                showPreSaveCounter = false,
                                isEn = isEn,
                                onCardClick = { vm.openArtistPage(rel.artist, rel.artworkUrl) },
                                onTogglePreSave = { togglePreSave(rel) },
                                onShare = { shareRelease(rel) },
                                onMore = { selectedMenuRelease = rel }
                            )
                        }
                    }
                }
            }

            // Section 2: "10 הספירות לאחור המובילות" (Top 10 Countdowns — Exact Spotify Layout)
            if (topCountdowns.isNotEmpty()) {
                item(key = "upc_top10") {
                    Spacer(Modifier.height(28.dp))
                    Text(
                        text = str.t("10 הספירות לאחור המובילות", "Top 10 Countdowns"),
                        color = SpotifyWhite,
                        fontSize = 21.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(topCountdowns, key = { "cd_${it.id}" }) { rel ->
                            SpotifyUpcomingReleaseCard(
                                item = rel,
                                dateLabel = formatUpcomingDateLabel(rel.releaseDateMs, isEn, preferDaysCountdown = true),
                                isPreSaved = rel.id in preSavedIds,
                                showPreSaveCounter = true,
                                isEn = isEn,
                                onCardClick = { vm.openArtistPage(rel.artist, rel.artworkUrl) },
                                onTogglePreSave = { togglePreSave(rel) },
                                onShare = { shareRelease(rel) },
                                onMore = { selectedMenuRelease = rel }
                            )
                        }
                    }
                }
            }
        }
    }
    }

    // Bottom sheet for More (⋮) on any upcoming release
    val menuRel = selectedMenuRelease
    if (menuRel != null) {
        ModalBottomSheet(
            onDismissRequest = { selectedMenuRelease = null },
            containerColor = lgSheetBg(),
            contentColor = SpotifyWhite
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ArtworkImage(menuRel.artworkUrl, menuRel.title, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(menuRel.title, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(menuRel.artist, color = SpotifySubtle, fontSize = 13.sp, maxLines = 1)
                        Text(
                            formatUpcomingDateLabel(menuRel.releaseDateMs, isEn, preferDaysCountdown = false),
                            color = SpotifyGreen,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        togglePreSave(menuRel)
                        selectedMenuRelease = null
                    }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (menuRel.id in preSavedIds) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                        null,
                        tint = if (menuRel.id in preSavedIds) SpotifyGreen else SpotifyWhite
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        if (menuRel.id in preSavedIds) str.t("בטל שמירה מראש", "Remove pre-save")
                        else str.t("שמור מראש לספרייה", "Pre-save to library"),
                        color = SpotifyWhite,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        selectedMenuRelease = null
                        vm.openArtistPage(menuRel.artist, menuRel.artworkUrl)
                    }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Person, null, tint = SpotifyWhite)
                    Spacer(Modifier.width(12.dp))
                    Text(str.t("עבור לעמוד האמן (${menuRel.artist})", "Go to Artist (${menuRel.artist})"), color = SpotifyWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        selectedMenuRelease = null
                        vm.closeCategoryHub()
                        vm.selectTab(MainTab.SEARCH)
                        vm.performSearch("${menuRel.artist} ${menuRel.title}", SearchMode.SONGS)
                    }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Search, null, tint = SpotifyGreen)
                    Spacer(Modifier.width(12.dp))
                    Text(str.t("חפש טיזר או סינגלים מקדימים", "Search teaser or preview singles"), color = SpotifyWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        shareRelease(menuRel)
                        selectedMenuRelease = null
                    }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Share, null, tint = SpotifyWhite)
                    Spacer(Modifier.width(12.dp))
                    Text(str.t("שתף ריליס", "Share release"), color = SpotifyWhite, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun SpotifyUpcomingReleaseCard(
    item: RealUpcomingRelease,
    dateLabel: String,
    isPreSaved: Boolean,
    showPreSaveCounter: Boolean,
    isEn: Boolean,
    onCardClick: () -> Unit,
    onTogglePreSave: () -> Unit,
    onShare: () -> Unit,
    onMore: () -> Unit
) {
    val lg = LocalLiquidGlass.current
    Column(
        modifier = Modifier
            .width(if (lg.isActive) 172.dp else 164.dp)
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp).padding(8.dp)
                else Modifier
            )
            .lgPress(cornerRadius = if (lg.isActive) 18.dp else 10.dp, onClick = onCardClick)
    ) {
        ArtworkImage(
            url = item.artworkUrl,
            contentDescription = item.title,
            modifier = Modifier
                .size(if (lg.isActive) 156.dp else 164.dp)
                .clip(RoundedCornerShape(if (lg.isActive) 12.dp else 10.dp))
                .then(if (lg.isActive) Modifier.liquidGlassTopBevel(12.dp) else Modifier)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = dateLabel,
            color = SpotifySubtle,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = item.title,
            color = SpotifyWhite,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = item.artist,
            color = SpotifySubtle,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (showPreSaveCounter) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = if (isPreSaved) {
                    if (isEn) "Pre-saved • Official countdown" else "נשמר מראש • ספירה לאחור רשמית"
                } else {
                    if (isEn) "Official countdown" else "ספירה לאחור רשמית"
                },
                color = if (isPreSaved) SpotifyGreen else SpotifySubtle.copy(alpha = 0.85f),
                fontSize = 11.5.sp,
                fontWeight = if (isPreSaved) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onTogglePreSave, modifier = Modifier.size(32.dp)) {
                Icon(
                    if (isPreSaved) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                    contentDescription = "Pre-save",
                    tint = if (isPreSaved) SpotifyGreen else SpotifyWhite.copy(alpha = 0.82f),
                    modifier = Modifier.size(22.dp)
                )
            }
            IconButton(onClick = onShare, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.Share,
                    contentDescription = "Share",
                    tint = SpotifyWhite.copy(alpha = 0.78f),
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onMore, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.MoreVert,
                    contentDescription = "More",
                    tint = SpotifyWhite.copy(alpha = 0.78f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
