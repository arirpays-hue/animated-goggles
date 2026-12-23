@file:kotlin.OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.sonify.app

import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.net.Uri
import android.provider.CalendarContract
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.tan

data class LiveEventItem(
    val id: String,
    val artistName: String,
    val title: String,
    val venue: String,
    val city: String,
    val country: String = "Israel",
    val addressLine: String = "",
    val startTimestampMs: Long = 0L,
    val monthShort: String,
    val dayNumber: String,
    val timeText: String = "21:00",
    val dateLine: String,
    val fullDateLineHe: String = "",
    val fullDateLineEn: String = "",
    val genre: String = "הופעה חיה",
    val genres: List<String> = emptyList(),
    val artworkUrl: String = "",
    val ticketUrl: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val isWeekend: Boolean = false
)

data class LiveVenueCardData(
    val venueName: String,
    val city: String,
    val eventCount: Int,
    val artistThumbnails: List<String>,
    val accentHex: Long
)

/**
 * Real-World Verified Live Concert Fetcher + Venue Coordinate Geocoder.
 * Pulls genuine upcoming concerts from public Songkick & Bandsintown MusicEvent JSON-LD / REST feeds.
 * NEVER invents fake or non-existent events!
 */
object RealLiveEventsFetcher {

    private val http = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(13, TimeUnit.SECONDS)
        .connectionPool(ConnectionPool(6, 3, TimeUnit.MINUTES))
        .followRedirects(true)
        .build()

    private val browserUa = "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    private val geocodeCache = ConcurrentHashMap<String, Pair<Double, Double>>()

    private val heMonths = listOf("ינו'", "פבר'", "מרץ", "אפר'", "מאי", "יוני", "יולי", "אוג'", "ספט'", "אוק'", "נוב'", "דצמ'")
    private val heMonthsFull = listOf("בינואר", "בפברואר", "במרץ", "באפריל", "במאי", "ביוני", "ביולי", "באוגוסט", "בספטמבר", "באוקטובר", "בנובמבר", "בדצמבר")
    private val heDays = listOf("", "יום א'", "יום ב'", "יום ג'", "יום ד'", "יום ה'", "יום ו'", "שבת")

    /**
     * Resolves exact (latitude, longitude) for any concert venue using:
     * 1. Verified coordinates from the event feed (if present)
     * 2. Android system Geocoder (Google Play Services backend — knows Israeli venues accurately)
     * 3. OpenStreetMap Nominatim REST API (including cleaned Hebrew venue names like "קיבוץ הזורע")
     * 4. City center coordinates fallback so the map ALWAYS renders cleanly.
     */
    suspend fun resolveVenueCoordinates(context: Context, event: LiveEventItem): Pair<Double, Double> = withContext(Dispatchers.IO) {
        if (event.latitude != null && event.longitude != null &&
            event.latitude in -85.0..85.0 && event.longitude in -180.0..180.0 &&
            (event.latitude != 0.0 || event.longitude != 0.0)
        ) {
            return@withContext event.latitude to event.longitude
        }

        val cacheKey = "${event.venue.lowercase().trim()}|${event.city.lowercase().trim()}|${event.country.lowercase().trim()}"
        geocodeCache[cacheKey]?.let { return@withContext it }

        val cleanedVenue = event.venue
            .replace(Regex("^(אולם מופעים|אולם|היכל התרבות|היכל|מועדון|תיאטרון|אמפי|ביתן|מתחם)\\s+"), "")
            .trim()

        val candidates = buildList {
            if (event.venue.isNotBlank() && event.country.isNotBlank()) add("${event.venue}, ${event.country}")
            if (event.venue.isNotBlank() && event.city.isNotBlank()) add("${event.venue}, ${event.city}, ${event.country}")
            if (cleanedVenue.length >= 2 && cleanedVenue != event.venue) add("$cleanedVenue, ${event.country}")
            if (event.addressLine.isNotBlank()) add(event.addressLine)
            if (event.city.isNotBlank()) add("${event.city}, ${event.country}")
        }.distinct()

        // 1. Try Android built-in Geocoder (fast, accurate for Hebrew + English venues)
        if (Geocoder.isPresent()) {
            val geocoder = Geocoder(context.applicationContext, Locale("he", "IL"))
            for (q in candidates) {
                val hit = runCatching {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocationName(q, 1)?.firstOrNull()?.let { addr ->
                        if (addr.hasLatitude() && addr.hasLongitude()) addr.latitude to addr.longitude else null
                    }
                }.getOrNull()
                if (hit != null) {
                    geocodeCache[cacheKey] = hit
                    return@withContext hit
                }
            }
        }

        // 2. Try OpenStreetMap Nominatim public API
        for (q in candidates) {
            val hit = runCatching { geocodeViaNominatim(q) }.getOrNull()
            if (hit != null) {
                geocodeCache[cacheKey] = hit
                return@withContext hit
            }
        }

        // 3. Clean city center fallback so map never appears blank
        val fallback = when (event.city.lowercase().trim()) {
            "jerusalem", "ירושלים" -> 31.7683 to 35.2137
            "haifa", "חיפה" -> 32.7940 to 34.9896
            "beer sheva", "beersheba", "באר שבע" -> 31.2530 to 34.7915
            "amman" -> 31.9539 to 35.9106
            else -> 32.0853 to 34.7818 // Tel Aviv
        }
        geocodeCache[cacheKey] = fallback
        fallback
    }

    private fun geocodeViaNominatim(query: String): Pair<Double, Double>? {
        val enc = URLEncoder.encode(query.trim(), "UTF-8")
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=1&q=$enc"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "SonifyMusicApp/1.0 (Android)")
            .header("Accept-Language", "he,en")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val arr = JSONArray(resp.body?.string() ?: return null)
            val first = arr.optJSONObject(0) ?: return null
            val lat = first.optString("lat").toDoubleOrNull() ?: return null
            val lon = first.optString("lon").toDoubleOrNull() ?: return null
            lat to lon
        }
    }

    suspend fun fetchRealEvents(
        selectedCity: String,
        favoriteArtists: List<String>,
        resolveArtistPhoto: suspend (String) -> String
    ): List<LiveEventItem> = withContext(Dispatchers.IO) {
        val cityUrls = when (selectedCity.lowercase()) {
            "jerusalem" -> listOf(
                "https://www.songkick.com/metro-areas/30500-israel-jerusalem" to "Jerusalem",
                "https://www.bandsintown.com/c/jerusalem-israel" to "Jerusalem"
            )
            "haifa" -> listOf(
                "https://www.songkick.com/metro-areas/30499-israel-haifa" to "Haifa",
                "https://www.bandsintown.com/c/haifa-israel" to "Haifa"
            )
            "beer sheva" -> listOf(
                "https://www.bandsintown.com/c/beersheba-israel" to "Beer Sheva",
                "https://www.songkick.com/metro-areas/30502-israel-tel-aviv" to "Tel Aviv"
            )
            "all israel" -> listOf(
                "https://www.songkick.com/metro-areas/30502-israel-tel-aviv" to "Tel Aviv",
                "https://www.songkick.com/metro-areas/30500-israel-jerusalem" to "Jerusalem",
                "https://www.songkick.com/metro-areas/30499-israel-haifa" to "Haifa",
                "https://www.bandsintown.com/c/tel-aviv-israel" to "Tel Aviv"
            )
            else -> listOf(
                "https://www.songkick.com/metro-areas/30502-israel-tel-aviv" to "Tel Aviv",
                "https://www.bandsintown.com/c/tel-aviv-israel" to "Tel Aviv"
            )
        }

        val collected = coroutineScope {
            val pageJobs = cityUrls.map { (url, cityHint) ->
                async { runCatching { scrapeJsonLdMusicEvents(url, cityHint) }.getOrDefault(emptyList()) }
            }
            val artistJobs = favoriteArtists
                .filter { it.length >= 2 && !it.equals("YouTube", true) }
                .distinct()
                .take(8)
                .map { artist ->
                    async { runCatching { fetchBandsintownArtistEvents(artist) }.getOrDefault(emptyList()) }
                }

            pageJobs.awaitAll().flatten() + artistJobs.awaitAll().flatten()
        }

        val startOfTodayMs = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val deduped = collected
            .filter { it.artistName.isNotBlank() && it.venue.isNotBlank() }
            .filter { it.startTimestampMs == 0L || it.startTimestampMs >= startOfTodayMs }
            .distinctBy { "${it.artistName.lowercase().trim()}_${it.dayNumber}_${it.monthShort}_${it.venue.lowercase().take(12)}" }
            .sortedBy { if (it.startTimestampMs > 0L) it.startTimestampMs else Long.MAX_VALUE }
            .take(36)

        coroutineScope {
            deduped.map { ev ->
                async {
                    if (ev.artworkUrl.startsWith("http")) ev
                    else {
                        val photo = runCatching { resolveArtistPhoto(ev.artistName) }.getOrDefault("")
                        ev.copy(artworkUrl = photo)
                    }
                }
            }.awaitAll()
        }
    }

    private fun scrapeJsonLdMusicEvents(pageUrl: String, fallbackCity: String): List<LiveEventItem> {
        val req = Request.Builder()
            .url(pageUrl)
            .header("User-Agent", browserUa)
            .header("Accept", "text/html,application/xhtml+xml")
            .header("Accept-Language", "en-US,en;q=0.9,he;q=0.8")
            .build()

        val html = http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            resp.body?.string().orEmpty()
        }
        if (html.length < 200) return emptyList()

        val out = mutableListOf<LiveEventItem>()
        val scriptRegex = Regex(
            "<script[^>]*type=[\"']application/ld\\+json[\"'][^>]*>(.*?)</script>",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
        )
        scriptRegex.findAll(html).forEach { match ->
            val rawJson = match.groupValues[1].trim()
            if (rawJson.isBlank()) return@forEach
            runCatching {
                if (rawJson.startsWith("[")) {
                    extractMusicEventsFromNode(JSONArray(rawJson), out, fallbackCity)
                } else {
                    extractMusicEventsFromNode(JSONObject(rawJson), out, fallbackCity)
                }
            }
        }
        return out
    }

    private fun extractMusicEventsFromNode(node: Any?, out: MutableList<LiveEventItem>, fallbackCity: String) {
        if (node == null || out.size >= 40) return
        when (node) {
            is JSONArray -> {
                for (i in 0 until node.length()) extractMusicEventsFromNode(node.opt(i), out, fallbackCity)
            }
            is JSONObject -> {
                val typeStr = node.optString("@type").lowercase()
                if (typeStr.contains("musicevent") || typeStr == "event") {
                    parseSchemaMusicEvent(node, fallbackCity)?.let { out.add(it) }
                    return
                }
                node.optJSONArray("@graph")?.let { extractMusicEventsFromNode(it, out, fallbackCity) }
                node.optJSONArray("itemListElement")?.let { extractMusicEventsFromNode(it, out, fallbackCity) }
                node.optJSONObject("item")?.let { extractMusicEventsFromNode(it, out, fallbackCity) }
            }
        }
    }

    private fun parseSchemaMusicEvent(obj: JSONObject, fallbackCity: String): LiveEventItem? {
        val rawName = obj.optString("name").trim()
        val performerName = extractPerformerName(obj.opt("performer")).ifBlank {
            rawName.substringBefore(" at ").substringBefore(" @ ").trim()
        }
        if (performerName.length < 2) return null

        val startDateStr = obj.optString("startDate").trim()
        val startMs = parseIsoDateMs(startDateStr)
        if (startMs <= 0L) return null

        val loc = obj.optJSONObject("location")
        val venueName = loc?.optString("name")?.trim().orEmpty()
        if (venueName.isBlank()) return null

        val addrObj = loc?.optJSONObject("address")
        val city = addrObj?.optString("addressLocality")?.trim()?.takeIf { it.isNotBlank() } ?: fallbackCity
        val country = addrObj?.optString("addressCountry")?.let { raw ->
            if (raw.startsWith("{")) runCatching { JSONObject(raw).optString("name") }.getOrDefault("Israel")
            else raw
        }?.trim()?.takeIf { it.isNotBlank() } ?: "Israel"
        val street = addrObj?.optString("streetAddress")?.trim().orEmpty()
        val fullAddress = listOf(street, city, country).filter { it.isNotBlank() }.distinct().joinToString(", ")

        val geo = loc?.optJSONObject("geo")
        val lat = geo?.optDouble("latitude", Double.NaN)?.takeIf { !it.isNaN() && it != 0.0 }
        val lng = geo?.optDouble("longitude", Double.NaN)?.takeIf { !it.isNaN() && it != 0.0 }

        val imageUrl = extractImageUrl(obj.opt("image"))
        val ticketUrl = extractOfferUrl(obj.opt("offers")).ifBlank { obj.optString("url").trim() }

        val genresList = buildList {
            val gAny = obj.opt("genre")
            when (gAny) {
                is String -> gAny.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach { add(it) }
                is JSONArray -> for (i in 0 until gAny.length()) gAny.optString(i).trim().takeIf { it.isNotBlank() }?.let { add(it) }
            }
        }.ifEmpty { listOf("הופעה חיה", "מוזיקה") }

        return buildFormattedLiveEvent(
            artistName = performerName,
            title = rawName.ifBlank { performerName },
            venue = venueName,
            city = city,
            country = country,
            addressLine = fullAddress,
            startMs = startMs,
            genres = genresList,
            artworkUrl = imageUrl,
            ticketUrl = ticketUrl,
            lat = lat,
            lng = lng
        )
    }

    private fun fetchBandsintownArtistEvents(artistName: String): List<LiveEventItem> {
        val encArtist = URLEncoder.encode(artistName.trim(), "UTF-8").replace("+", "%20")
        val url = "https://rest.bandsintown.com/artists/$encArtist/events?app_id=squarespace-music&date=upcoming"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", browserUa)
            .header("Accept", "application/json")
            .build()

        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = resp.body?.string()?.trim().orEmpty()
            if (!body.startsWith("[")) return emptyList()
            val arr = JSONArray(body)
            buildList {
                for (i in 0 until arr.length().coerceAtMost(6)) {
                    val ev = arr.optJSONObject(i) ?: continue
                    val dtStr = ev.optString("datetime").trim()
                    val startMs = parseIsoDateMs(dtStr)
                    if (startMs <= 0L) continue
                    val venueObj = ev.optJSONObject("venue") ?: continue
                    val venueName = venueObj.optString("name").trim()
                    val city = venueObj.optString("city").trim()
                    val country = venueObj.optString("country").trim()
                    if (venueName.isBlank() || city.isBlank()) continue
                    val lat = venueObj.optString("latitude").toDoubleOrNull()
                    val lng = venueObj.optString("longitude").toDoubleOrNull()
                    val offerUrl = ev.optJSONArray("offers")?.optJSONObject(0)?.optString("url").orEmpty()
                        .ifBlank { ev.optString("url").trim() }
                    val artistImg = ev.optJSONObject("artist")?.optString("thumb_url").orEmpty()
                        .ifBlank { ev.optJSONObject("artist")?.optString("image_url").orEmpty() }
                    val lineup = ev.optJSONArray("lineup")
                    val mainArtist = lineup?.optString(0)?.takeIf { it.isNotBlank() } ?: artistName
                    val eventTitle = ev.optString("title").trim().ifBlank { mainArtist }

                    add(
                        buildFormattedLiveEvent(
                            artistName = mainArtist,
                            title = eventTitle,
                            venue = venueName,
                            city = city,
                            country = country.ifBlank { "Israel" },
                            addressLine = listOf(venueName, city, country).filter { it.isNotBlank() }.distinct().joinToString(", "),
                            startMs = startMs,
                            genres = listOf("הופעה חיה", "סיבוב הופעות"),
                            artworkUrl = artistImg,
                            ticketUrl = offerUrl,
                            lat = lat,
                            lng = lng
                        )
                    )
                }
            }
        }
    }

    private fun buildFormattedLiveEvent(
        artistName: String,
        title: String,
        venue: String,
        city: String,
        country: String,
        addressLine: String,
        startMs: Long,
        genres: List<String>,
        artworkUrl: String,
        ticketUrl: String,
        lat: Double?,
        lng: Double?
    ): LiveEventItem {
        val cal = Calendar.getInstance().apply { timeInMillis = startMs }
        val monthIdx = cal.get(Calendar.MONTH).coerceIn(0, 11)
        val dayNum = cal.get(Calendar.DAY_OF_MONTH)
        val year = cal.get(Calendar.YEAR)
        val dowIdx = cal.get(Calendar.DAY_OF_WEEK).coerceIn(1, 7)
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val timeText = if (hour == 0 && minute == 0) "21:00" else "%02d:%02d".format(hour, minute)

        val monthShort = heMonths[monthIdx]
        val dayHe = heDays[dowIdx]
        val dateLine = "$dayHe, $dayNum $monthShort • $timeText"
        val fullDateHe = "$dayHe, $dayNum ${heMonthsFull[monthIdx]} $year בשעה $timeText"
        val enFmt = SimpleDateFormat("EEE, d MMM yyyy • HH:mm", Locale.US)
        val fullDateEn = enFmt.format(cal.time)

        val nowMs = System.currentTimeMillis()
        val daysAhead = ((startMs - nowMs) / (24L * 3600L * 1000L))
        val isWeekend = daysAhead in 0L..7L && (dowIdx == Calendar.THURSDAY || dowIdx == Calendar.FRIDAY || dowIdx == Calendar.SATURDAY)

        val safeId = "real_${artistName.hashCode()}_${venue.hashCode()}_${dayNum}_${monthIdx}"
        return LiveEventItem(
            id = safeId,
            artistName = artistName,
            title = title,
            venue = venue,
            city = city,
            country = country,
            addressLine = addressLine.ifBlank { "$venue, $city, $country" },
            startTimestampMs = startMs,
            monthShort = monthShort,
            dayNumber = dayNum.toString(),
            timeText = timeText,
            dateLine = dateLine,
            fullDateLineHe = fullDateHe,
            fullDateLineEn = fullDateEn,
            genre = genres.firstOrNull() ?: "הופעה חיה",
            genres = genres.distinct().take(5),
            artworkUrl = artworkUrl,
            ticketUrl = ticketUrl,
            latitude = lat,
            longitude = lng,
            isWeekend = isWeekend
        )
    }

    private fun extractPerformerName(performerAny: Any?): String = when (performerAny) {
        is JSONObject -> performerAny.optString("name").trim()
        is JSONArray -> performerAny.optJSONObject(0)?.optString("name")?.trim().orEmpty()
        is String -> performerAny.trim()
        else -> ""
    }

    private fun extractImageUrl(imgAny: Any?): String = when (imgAny) {
        is String -> imgAny.trim().takeIf { it.startsWith("http") }.orEmpty()
        is JSONArray -> (0 until imgAny.length()).mapNotNull { imgAny.optString(it).takeIf { u -> u.startsWith("http") } }.firstOrNull().orEmpty()
        is JSONObject -> imgAny.optString("url").trim().takeIf { it.startsWith("http") }.orEmpty()
        else -> ""
    }

    private fun extractOfferUrl(offersAny: Any?): String = when (offersAny) {
        is JSONObject -> offersAny.optString("url").trim().takeIf { it.startsWith("http") }.orEmpty()
        is JSONArray -> offersAny.optJSONObject(0)?.optString("url")?.trim()?.takeIf { it.startsWith("http") }.orEmpty()
        else -> ""
    }

    private fun parseIsoDateMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        val clean = raw.trim().replace("Z", "+0000")
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd"
        )
        for (p in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(p, Locale.US).apply { isLenient = true }.parse(clean)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }
}

// =====================================================================
// 1. LIVE EVENTS HUB SCREEN (Matches Spotify Live Events + Real Venues!)
// =====================================================================
@Composable
fun LiveEventsHubView(hub: CategoryHubState, state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn

    val cities = remember { listOf("Tel Aviv", "Jerusalem", "Haifa", "Beer Sheva", "All Israel") }
    var selectedCity by remember { mutableStateOf(state.liveEventsSelectedCity) }
    var weekendOnly by remember { mutableStateOf(false) }
    var savedOnly by remember { mutableStateOf(false) }
    var showCityMenu by remember { mutableStateOf(false) }

    val realEvents = state.realLiveEvents
    val isLoadingEvents = state.isLoadingLiveEvents

    LaunchedEffect(selectedCity) {
        if (state.liveEventsSelectedCity != selectedCity || (realEvents.isEmpty() && !isLoadingEvents)) {
            vm.loadRealLiveEvents(selectedCity)
        }
    }

    val filteredEvents = remember(realEvents, weekendOnly, savedOnly, state.savedLiveEventIds) {
        realEvents.filter { ev ->
            (!weekendOnly || ev.isWeekend) &&
                (!savedOnly || ev.id in state.savedLiveEventIds)
        }
    }

    val venueGroups = remember(filteredEvents) {
        val palette = listOf(0xFF9F8FBF, 0xFFB0907E, 0xFF7FA99B, 0xFF7E8FB0)
        filteredEvents
            .groupBy { it.venue }
            .entries
            .sortedByDescending { it.value.size }
            .take(8)
            .mapIndexed { idx, (venueName, list) ->
                LiveVenueCardData(
                    venueName = venueName,
                    city = list.first().city,
                    eventCount = list.size,
                    artistThumbnails = list.map { it.artworkUrl }.filter { it.isNotBlank() }.distinct().take(3),
                    accentHex = palette[idx % palette.size]
                )
            }
    }

    val lg = LocalLiquidGlass.current
    Box(modifier = Modifier.fillMaxSize().background(lgCanvasBg())) {
        LiquidGlassAmbientBackdrop(accentColor = Color(0xFF6A1B9A))
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color.Transparent else SpotifyBlack),
        contentPadding = PaddingValues(bottom = 175.dp)
    ) {
        item(key = "le_header") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color(0xFF4A146B).copy(alpha = if (lg.isActive) 0.72f else 1f),
                                Color(0xFF1A0E24).copy(alpha = if (lg.isActive) 0.35f else 1f),
                                if (lg.isActive) Color.Transparent else SpotifyBlack
                            )
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { vm.closeCategoryHub() }) {
                            Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                        }
                        Row {
                            IconButton(onClick = { vm.loadRealLiveEvents(selectedCity, forceRefresh = true) }) {
                                Icon(Icons.Rounded.Refresh, "Refresh", tint = SpotifyWhite)
                            }
                            IconButton(onClick = { savedOnly = !savedOnly }) {
                                Icon(
                                    if (savedOnly) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    "Saved Events",
                                    tint = if (savedOnly) SpotifyGreen else SpotifyWhite
                                )
                            }
                            IconButton(onClick = {
                                val next = !state.settings.notifyConcerts
                                vm.updateSettings(state.settings.copy(notifyConcerts = next))
                                vm.notifyStatus(if (next) str.t("התראות הופעות הופעלו", "Concert alerts ON") else str.t("התראות הופעות כובו", "Concert alerts OFF"))
                            }) {
                                Icon(
                                    if (state.settings.notifyConcerts) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                                    "Alerts",
                                    tint = if (state.settings.notifyConcerts) SpotifyGreen else SpotifyWhite
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = str.t("אירועים חיים", "Live Events"),
                        color = SpotifyWhite,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    Spacer(Modifier.height(12.dp))

                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            Box {
                                OutlinedButton(
                                    onClick = { showCityMenu = true },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.2.dp, Color(0xFFE0B04B)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier.height(36.dp)
                                ) {
                                    Icon(Icons.Rounded.LocationOn, null, tint = Color(0xFFE0B04B), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(selectedCity, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                                }
                                DropdownMenu(expanded = showCityMenu, onDismissRequest = { showCityMenu = false }) {
                                    cities.forEach { c ->
                                        DropdownMenuItem(
                                            text = { Text(c) },
                                            onClick = { selectedCity = c; showCityMenu = false }
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            FilterChip(
                                selected = weekendOnly,
                                onClick = { weekendOnly = !weekendOnly },
                                label = { Text(if (weekendOnly) str.t("סוף השבוע הקרוב", "This Weekend") else str.t("כל התאריכים", "All Dates"), fontSize = 12.sp) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = savedOnly,
                                onClick = { savedOnly = !savedOnly },
                                label = { Text("${str.t("שמורים", "Saved")} (${state.savedLiveEventIds.size})", fontSize = 12.sp) }
                            )
                        }
                    }
                }
            }
        }

        if (isLoadingEvents && filteredEvents.isEmpty()) {
            item(key = "le_loading") {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 11.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(str.t("טוען הופעות אמיתיות באזור $selectedCity...", "Loading verified concerts in $selectedCity..."), color = SpotifySubtle, fontSize = 12.5.sp)
                    }
                }
            }
        } else if (filteredEvents.isEmpty()) {
            item(key = "le_empty") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Column(modifier = Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.EventBusy, null, tint = SpotifySubtle, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (savedOnly) str.t("אין לך עדיין הופעות שמורות", "No saved concerts yet")
                            else str.t("לא נמצאו כרגע הופעות מאומתות עבור $selectedCity", "No verified upcoming concerts found for $selectedCity"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = str.t("אנו מציגים רק הופעות אמיתיות ממאגרי הופעות חיות (ללא אירועים מומצאים).", "Only verified real concerts are shown (zero synthetic events)."),
                            color = SpotifySubtle,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (selectedCity != "All Israel") {
                                Button(
                                    onClick = { weekendOnly = false; savedOnly = false; selectedCity = "All Israel" },
                                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                    shape = RoundedCornerShape(50)
                                ) { Text(str.t("בדוק בכל הארץ", "Search All Israel"), fontWeight = FontWeight.Bold) }
                            }
                            OutlinedButton(
                                onClick = { vm.loadRealLiveEvents(selectedCity, forceRefresh = true) },
                                shape = RoundedCornerShape(50)
                            ) { Text(str.t("רענן", "Retry"), color = SpotifyWhite) }
                        }
                    }
                }
            }
        } else {
            val featured = filteredEvents.firstOrNull { it.isWeekend } ?: filteredEvents.first()
            item(key = "le_featured") {
                Spacer(Modifier.height(14.dp))
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(str.t("הופעות אמיתיות מתעדכנות בזמן אמת", "Verified upcoming live events"), color = SpotifySubtle, fontSize = 11.5.sp)
                    Text(
                        if (featured.isWeekend) str.t("בסוף השבוע הקרוב", "This Weekend") else str.t("האירוע הקרוב ביותר", "Next Upcoming Event"),
                        color = SpotifyWhite, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold
                    )
                    Spacer(Modifier.height(10.dp))

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier)
                            .lgPress(cornerRadius = 18.dp) { vm.openLiveEventDetail(featured) },
                        shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp),
                        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.size(106.dp)) {
                                ArtworkImage(featured.artworkUrl, featured.artistName, Modifier.fillMaxSize())
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.82f))
                                        .padding(horizontal = 7.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(featured.monthShort, color = SpotifyWhite, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                        Text(featured.dayNumber, color = SpotifyWhite, fontSize = 14.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(featured.dateLine, color = SpotifySubtle, fontSize = 11.5.sp)
                                Spacer(Modifier.height(3.dp))
                                Text(featured.artistName, color = SpotifyWhite, fontSize = 16.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(3.dp))
                                Text("${featured.venue}, ${featured.city}", color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier.clip(RoundedCornerShape(50)).omniBeatGlassSafeBackground(SpotifyGreen).padding(horizontal = 12.dp, vertical = 5.dp)
                                    ) {
                                        Text(str.t("לדף ההופעה", "Event Details"), color = lgOnAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                                    }
                                    val saved = featured.id in state.savedLiveEventIds
                                    IconButton(onClick = { vm.toggleSavedLiveEvent(featured.id) }, modifier = Modifier.size(30.dp)) {
                                        Icon(
                                            if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            "Save",
                                            tint = if (saved) SpotifyGreen else SpotifySubtle,
                                            modifier = Modifier.size(19.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "le_popular_city") {
                Spacer(Modifier.height(22.dp))
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(str.t("מה פופולרי עכשיו", "Popular right now"), color = SpotifySubtle, fontSize = 11.5.sp)
                    Text("${str.t("פופולרי בקטגוריה", "Popular in")} $selectedCity", color = SpotifyWhite, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.height(12.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredEvents.take(15), key = { "lev_${it.id}" }) { ev ->
                        val saved = ev.id in state.savedLiveEventIds
                        Column(
                            modifier = Modifier.width(148.dp).spotifyPressClickable { vm.openLiveEventDetail(ev) }
                        ) {
                            Box(modifier = Modifier.size(148.dp)) {
                                ArtworkImage(ev.artworkUrl, ev.artistName, Modifier.fillMaxSize())
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(8.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.82f))
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(ev.monthShort, color = SpotifyWhite, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                        Text(ev.dayNumber, color = SpotifyWhite, fontSize = 15.sp, fontWeight = FontWeight.Black)
                                    }
                                }
                                IconButton(
                                    onClick = { vm.toggleSavedLiveEvent(ev.id) },
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.65f))
                                ) {
                                    Icon(
                                        if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                        "Save",
                                        tint = if (saved) SpotifyGreen else SpotifyWhite,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(7.dp))
                            Text(ev.artistName, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${ev.venue}, ${ev.city}", color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 2, lineHeight = 14.sp, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            if (venueGroups.isNotEmpty()) {
                item(key = "le_venues") {
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = str.t("מיקומי הופעות שאנחנו חושבים שתאהבו", "Venues we think you'll love"),
                        color = SpotifyWhite,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(venueGroups, key = { "ven_${it.venueName}" }) { ven ->
                            val firstAtVenue = filteredEvents.firstOrNull { it.venue == ven.venueName }
                            Column(
                                modifier = Modifier.width(152.dp).spotifyPressClickable {
                                    if (firstAtVenue != null) vm.openLiveEventDetail(firstAtVenue)
                                }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(152.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFF000000L or (ven.accentHex and 0x00FFFFFFL)))
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        "VENUE",
                                        color = Color.Black.copy(alpha = 0.78f),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Black,
                                        letterSpacing = 0.8.sp,
                                        modifier = Modifier.align(Alignment.TopStart)
                                    )
                                    Row(
                                        modifier = Modifier.align(Alignment.Center),
                                        horizontalArrangement = Arrangement.spacedBy((-14).dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (ven.artistThumbnails.isEmpty()) {
                                            Box(
                                                Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.25f)),
                                                contentAlignment = Alignment.Center
                                            ) { Icon(Icons.Rounded.Stadium, null, tint = SpotifyWhite, modifier = Modifier.size(30.dp)) }
                                        } else {
                                            ven.artistThumbnails.take(3).forEachIndexed { idx, img ->
                                                ArtworkImage(
                                                    img,
                                                    ven.venueName,
                                                    Modifier.size(if (idx == 0) 64.dp else 54.dp).clip(CircleShape)
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(7.dp))
                                Text(ven.venueName, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${ven.city} • ${ven.eventCount} ${str.t("הופעות", "events")}", color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }

        if (hub.topTracks.isNotEmpty()) {
            item(key = "le_live_tracks_hdr") {
                Spacer(Modifier.height(24.dp))
                Text(str.t("הופעות חיות להאזנה עכשיו", "Live Performances to Stream"), color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(8.dp))
            }
            items(hub.topTracks.take(10), key = { "letrk_${it.id}" }) { trk ->
                Box(modifier = Modifier.padding(horizontal = 10.dp)) {
                    TrackRowItem(
                        track = trk,
                        isOffline = trk.id in state.offlineTrackIds,
                        isDownloading = trk.id in state.downloadingIds,
                        downloadPct = state.downloadProgress[trk.id],
                        isPlayingCurrent = state.currentTrack?.id == trk.id,
                        isAudioPlaying = state.isPlaying,
                        onClick = { vm.playTrack(trk, hub.topTracks) },
                        onDownloadClick = { vm.downloadOffline(trk) },
                        onMoreClick = { vm.openTrackOptions(trk) }
                    )
                }
            }
        }
    }
    }
}

// =====================================================================
// 2. DEDICATED CONCERT / LIVE EVENT DETAIL PAGE (With Native Map Card!)
// =====================================================================
@Composable
fun LiveEventDetailScreen(
    event: LiveEventItem,
    state: UiState,
    vm: AppViewModel
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    val isSaved = event.id in state.savedLiveEventIds

    var artistTracks by remember(event.id) { mutableStateOf<List<Track>>(emptyList()) }
    var isLoadingTracks by remember(event.id) { mutableStateOf(true) }
    var resolvedCoords by remember(event.id) {
        mutableStateOf(
            if (event.latitude != null && event.longitude != null) event.latitude to event.longitude
            else null
        )
    }

    LaunchedEffect(event.id) {
        isLoadingTracks = true
        artistTracks = if (!state.settings.offlineMode) {
            runCatching { vm.repo.searchTracks(event.artistName, state.settings, maxResults = 10) }.getOrDefault(emptyList())
        } else emptyList()
        isLoadingTracks = false
    }

    LaunchedEffect(event.id) {
        if (resolvedCoords == null) {
            resolvedCoords = RealLiveEventsFetcher.resolveVenueCoordinates(context, event)
        }
    }

    val similarEvents = remember(state.realLiveEvents, event.id) {
        state.realLiveEvents.filter { it.id != event.id }.take(6)
    }

    fun openTickets() {
        val target = event.ticketUrl.takeIf { it.startsWith("http") }
            ?: "https://www.google.com/search?q=${Uri.encode("${event.artistName} ${event.venue} ${event.city} tickets כרטיסים")}"
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target))) }
    }

    fun addToDeviceCalendar() {
        val start = if (event.startTimestampMs > 0L) event.startTimestampMs else System.currentTimeMillis() + 86_400_000L
        val calIntent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            putExtra(CalendarContract.Events.TITLE, "${event.artistName} - Live Concert")
            putExtra(CalendarContract.Events.EVENT_LOCATION, "${event.venue}, ${event.city}")
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, start + 2L * 3600L * 1000L)
            putExtra(CalendarContract.Events.DESCRIPTION, event.ticketUrl.ifBlank { "${event.title} @ ${event.venue}" })
        }
        runCatching { context.startActivity(calIntent) }
    }

    fun openInGoogleMaps() {
        val coords = resolvedCoords
        val q = if (coords != null) {
            "geo:${coords.first},${coords.second}?q=${coords.first},${coords.second}(${Uri.encode(event.venue)})"
        } else {
            "geo:0,0?q=${Uri.encode("${event.venue}, ${event.country}")}"
        }
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(q))) }
            .onFailure {
                val web = if (coords != null) {
                    "https://www.google.com/maps/search/?api=1&query=${coords.first},${coords.second}"
                } else {
                    "https://www.google.com/maps/search/?api=1&query=${Uri.encode("${event.venue}, ${event.country}")}"
                }
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(web))) }
            }
    }

    val lg = LocalLiquidGlass.current
    Box(modifier = Modifier.fillMaxSize().background(lgCanvasBg())) {
        LiquidGlassAmbientBackdrop(accentColor = Color(0xFF6A1B9A))
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(if (lg.isActive) Color.Transparent else SpotifyBlack),
        contentPadding = PaddingValues(bottom = 175.dp)
    ) {
        // 1. Hero Artist Image + Date Badge + Back Button
        item(key = "ev_hero") {
            Box(modifier = Modifier.fillMaxWidth().height(315.dp)) {
                ArtworkImage(event.artworkUrl, event.artistName, Modifier.fillMaxSize().clip(RoundedCornerShape(0.dp)))
                Box(
                    modifier = Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.45f),
                            0.42f to Color.Black.copy(alpha = 0.18f),
                            1f to SpotifyBlack
                        )
                    )
                )

                IconButton(
                    onClick = { vm.closeLiveEventDetail() },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.50f))
                ) {
                    Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(event.monthShort, color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(event.dayNumber, color = SpotifyWhite, fontSize = 18.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = event.artistName,
                        color = SpotifyWhite,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Black,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // 2. Genre Chips + Full Date & Venue + Artist Pill & Actions
        item(key = "ev_meta") {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                if (event.genres.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(event.genres) { g ->
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(SpotifyCard)
                                    .padding(horizontal = 13.dp, vertical = 6.dp)
                            ) {
                                Text(g, color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }

                Text(
                    text = if (isEn) event.fullDateLineEn.ifBlank { event.dateLine } else event.fullDateLineHe.ifBlank { event.dateLine },
                    color = SpotifyWhite,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = event.addressLine.ifBlank { "${event.venue}, ${event.city}, ${event.country}" },
                    color = SpotifySubtle,
                    fontSize = 13.5.sp
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(SpotifyCard)
                            .clickable {
                                vm.closeLiveEventDetail()
                                vm.openArtistPage(event.artistName, event.artworkUrl)
                            }
                            .padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtworkImage(event.artworkUrl, event.artistName, Modifier.size(28.dp).clip(CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text(event.artistName, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    IconButton(onClick = { addToDeviceCalendar() }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Rounded.EventAvailable, "Add to Calendar", tint = SpotifyWhite)
                    }

                    IconButton(onClick = { vm.toggleSavedLiveEvent(event.id) }, modifier = Modifier.size(38.dp)) {
                        Icon(
                            if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            "Save Event",
                            tint = if (isSaved) SpotifyGreen else SpotifyWhite
                        )
                    }

                    IconButton(
                        onClick = {
                            val shareText = "${event.artistName} — ${event.fullDateLineHe.ifBlank { event.dateLine }}\n${event.venue}, ${event.city}\n${event.ticketUrl}"
                            runCatching {
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText.trim())
                                }, event.artistName))
                            }
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(Icons.Rounded.Share, "Share Event", tint = SpotifyWhite)
                    }
                }
            }
        }

        // 3. Tickets Card + Start Time Card
        item(key = "ev_tickets") {
            Spacer(Modifier.height(18.dp))
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (lg.isActive) Modifier.liquidGlassSurface(cornerRadius = 18.dp, activeGlow = true) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp),
                    border = if (lg.isActive) null else BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier.size(36.dp).clip(CircleShape).background(SpotifyCard),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Rounded.ConfirmationNumber, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp)) }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(str.t("מכירה כללית", "General Sale"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                                Text(str.t("המכירה החלה", "Tickets Available"), color = SpotifyGreen, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Button(
                            onClick = { openTickets() },
                            colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Text(str.t("איתור כרטיסים", "Find Tickets"), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                            Spacer(Modifier.width(5.dp))
                            Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 18.dp) else Modifier),
                    shape = RoundedCornerShape(if (lg.isActive) 18.dp else 14.dp),
                    colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(36.dp).clip(CircleShape).background(SpotifyCard),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.MusicNote, null, tint = SpotifySubtle, modifier = Modifier.size(20.dp)) }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(str.t("תחילת ההופעה", "Event Start"), color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                            Text(
                                str.t("ההופעה מתחילה ב-${event.dayNumber} ב${event.monthShort} ב-${event.timeText}", "Starts ${event.dateLine}"),
                                color = SpotifySubtle,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }

                Text(
                    text = str.t("כל השעות המצוינות הן לפי אזור הזמן המקומי במיקום ההופעה.", "All times shown are in the local time zone of the event venue."),
                    color = SpotifyMuted,
                    fontSize = 11.5.sp
                )
            }
        }

        // 4. Artist Preview Songs / Setlist Warmup
        if (isLoadingTracks || artistTracks.isNotEmpty()) {
            item(key = "ev_artist_songs") {
                Spacer(Modifier.height(22.dp))
                Text(
                    text = str.t("שירים של ${event.artistName} לחימום", "Listen to ${event.artistName}"),
                    color = SpotifyWhite,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
                Spacer(Modifier.height(10.dp))
                if (isLoadingTracks) {
                    Box(Modifier.fillMaxWidth().padding(18.dp), contentAlignment = Alignment.Center) {
                        SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 9.dp)
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(artistTracks.take(8), key = { "evtrk_${it.id}" }) { trk ->
                            Column(
                                modifier = Modifier.width(132.dp).spotifyPressClickable { vm.playTrack(trk, artistTracks) }
                            ) {
                                ArtworkImage(trk.artworkUrl, trk.title, Modifier.size(132.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(trk.title, color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(trk.artist, color = SpotifySubtle, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }

        // 5. Venue Address + Start Time + Reliable Native Tile Map with Red Pin & Zoom
        item(key = "ev_venue_map") {
            Spacer(Modifier.height(24.dp))
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { openInGoogleMaps() }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.LocationOn, null, tint = SpotifyWhite, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(event.venue, color = SpotifyWhite, fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                        Text("${event.city}, ${event.country}", color = SpotifySubtle, fontSize = 13.sp)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Info, null, tint = SpotifyWhite, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("${str.t("תחילת ההופעה", "Show starts")}: ${event.timeText}", color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                }

                Spacer(Modifier.height(12.dp))

                VenueNativeMapCard(
                    coords = resolvedCoords,
                    venueName = event.venue,
                    isEn = isEn,
                    openMapsLabel = str.t("פתח במפות", "Open Maps"),
                    onOpenMaps = { openInGoogleMaps() }
                )
            }
        }

        // 6. Similar Events List
        if (similarEvents.isNotEmpty()) {
            item(key = "ev_similar_hdr") {
                Spacer(Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(str.t("אירועים עם ז'אנרים דומים", "Events with similar genres"), color = SpotifyWhite, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        str.t("כל האפשרויות", "See all"),
                        color = SpotifySubtle,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { vm.closeLiveEventDetail() }
                    )
                }
                Spacer(Modifier.height(10.dp))
            }

            items(similarEvents, key = { "simev_${it.id}" }) { sim ->
                val simSaved = sim.id in state.savedLiveEventIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.openLiveEventDetail(sim) }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(SpotifyCard),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(sim.monthShort, color = SpotifySubtle, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(sim.dayNumber, color = SpotifyWhite, fontSize = 17.sp, fontWeight = FontWeight.Black)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(sim.artistName, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${sim.dateLine} • ${sim.venue}", color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { vm.toggleSavedLiveEvent(sim.id) }) {
                        Icon(
                            if (simSaved) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline,
                            "Save",
                            tint = if (simSaved) SpotifyGreen else SpotifySubtle,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
    }
}

/**
 * Native Jetpack Compose 3x3 Raster Tile Map (Zero WebView iframe blocks, zero LazyColumn scroll bugs).
 * Loads crisp Google Maps tiles in Hebrew/English with automatic fallback to CartoDB Voyager & OpenStreetMap.
 */
@Composable
private fun VenueNativeMapCard(
    coords: Pair<Double, Double>?,
    venueName: String,
    isEn: Boolean,
    openMapsLabel: String,
    onOpenMaps: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var zoom by remember(coords) { mutableIntStateOf(15) }
    val tileDp = 256.dp
    val tilePx = with(density) { tileDp.toPx() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(224.dp)
            .clip(RoundedCornerShape(16.dp))
            .clipToBounds()
            .background(Color(0xFFE9ECEF))
            .clickable { onOpenMaps() },
        contentAlignment = Alignment.Center
    ) {
        if (coords == null) {
            Box(
                modifier = Modifier.fillMaxSize().background(SpotifyCard),
                contentAlignment = Alignment.Center
            ) {
                SpotifyMelodyDots(isPlaying = true, tint = SpotifyGreen, dotSize = 9.dp)
            }
        } else {
            val (lat, lng) = coords
            val clampedLat = lat.coerceIn(-85.0, 85.0)
            val n = (1 shl zoom).toDouble()
            val xExact = ((lng + 180.0) / 360.0) * n
            val latRad = Math.toRadians(clampedLat)
            val yExact = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n

            val centerTileX = floor(xExact).toInt()
            val centerTileY = floor(yExact).toInt()
            val fracX = (xExact - centerTileX).toFloat()
            val fracY = (yExact - centerTileY).toFloat()
            val maxTile = 1 shl zoom
            val langParam = if (isEn) "en" else "iw"

            // Force LTR strictly for map tile grid so West is always left and East is always right
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Column(
                    modifier = Modifier
                        .requiredSize(tileDp * 3)
                        .graphicsLayer {
                            translationX = (0.5f - fracX) * tilePx
                            translationY = (0.5f - fracY) * tilePx
                        }
                ) {
                    for (dy in -1..1) {
                        Row(modifier = Modifier.height(tileDp)) {
                            for (dx in -1..1) {
                                val tx = ((centerTileX + dx) % maxTile + maxTile) % maxTile
                                val ty = (centerTileY + dy).coerceIn(0, maxTile - 1)
                                MapTileCell(
                                    context = context,
                                    zoom = zoom,
                                    tx = tx,
                                    ty = ty,
                                    langParam = langParam,
                                    modifier = Modifier.size(tileDp)
                                )
                            }
                        }
                    }
                }
            }

            // Crisp Google-Maps-style Red Location Pin centered on the exact venue coordinate
            Canvas(
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(y = (-16).dp)
                    .size(40.dp)
            ) {
                val cx = size.width / 2f
                // Soft ground shadow
                drawOval(
                    color = Color.Black.copy(alpha = 0.28f),
                    topLeft = Offset(cx - 10.dp.toPx(), size.height - 5.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(20.dp.toPx(), 6.dp.toPx())
                )
                // Red teardrop pin
                val pinPath = Path().apply {
                    moveTo(cx, size.height - 2.dp.toPx())
                    cubicTo(
                        cx - 16.dp.toPx(), size.height * 0.58f,
                        cx - 15.dp.toPx(), 4.dp.toPx(),
                        cx, 4.dp.toPx()
                    )
                    cubicTo(
                        cx + 15.dp.toPx(), 4.dp.toPx(),
                        cx + 16.dp.toPx(), size.height * 0.58f,
                        cx, size.height - 2.dp.toPx()
                    )
                    close()
                }
                drawPath(pinPath, color = Color(0xFFEA4335))
                drawCircle(
                    color = Color(0xFF8A1812),
                    radius = 5.5.dp.toPx(),
                    center = Offset(cx, 16.dp.toPx())
                )
            }

            // Zoom +/- Controls
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
            ) {
                IconButton(
                    onClick = { if (zoom < 17) zoom++ },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.Add, "Zoom In", tint = SpotifyWhite, modifier = Modifier.size(18.dp))
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.2f), modifier = Modifier.width(34.dp))
                IconButton(
                    onClick = { if (zoom > 12) zoom-- },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Rounded.Remove, "Zoom Out", tint = SpotifyWhite, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Floating "Open Maps" Pill
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(10.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.80f))
                .clickable { onOpenMaps() }
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Directions, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(5.dp))
                Text(openMapsLabel, color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Subtle venue badge on bottom-start
        if (venueName.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
                    .widthIn(max = 190.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.70f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) {
                Text(
                    text = venueName,
                    color = SpotifyWhite,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MapTileCell(
    context: Context,
    zoom: Int,
    tx: Int,
    ty: Int,
    langParam: String,
    modifier: Modifier = Modifier
) {
    val tileKey = "${zoom}_${tx}_${ty}_$langParam"
    var providerIndex by remember(tileKey) { mutableIntStateOf(0) }

    val url = when (providerIndex) {
        0 -> "https://mt${(tx + ty) and 3}.google.com/vt/lyrs=m&hl=$langParam&x=$tx&y=$ty&z=$zoom"
        1 -> "https://a.basemaps.cartocdn.com/rastertiles/voyager/$zoom/$tx/$ty.png"
        else -> "https://tile.openstreetmap.org/$zoom/$tx/$ty.png"
    }

    val req = remember(url) {
        ImageRequest.Builder(context)
            .data(url)
            .addHeader("User-Agent", "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
            .crossfade(false)
            .build()
    }

    SubcomposeAsyncImage(
        model = req,
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = modifier,
        loading = { Box(Modifier.fillMaxSize().background(Color(0xFFE5E9EC))) },
        error = {
            if (providerIndex < 2) {
                LaunchedEffect(tileKey, providerIndex) { providerIndex++ }
            }
            Box(Modifier.fillMaxSize().background(Color(0xFFE5E9EC)))
        }
    )
}
