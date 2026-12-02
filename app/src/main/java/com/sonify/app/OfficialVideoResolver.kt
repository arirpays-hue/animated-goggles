package com.sonify.app

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class OfficialClipApiHint(
    val officialTitle: String = "",
    val officialChannel: String = "",
    val searchQuery: String = "",
    val expectedDurationMs: Long = 0L,
    val source: String = ""
)

/**
 * Multi-API Official Music Video Resolver (Quota-Saver Aware):
 * 1) Persistent on-device cache (instant 0ms, 0 API calls)
 * 2) Direct detection when track is ALREADY an official music video
 * 3) Direct YouTube Music OMV Counterpart check (free, 0 AI calls)
 * 4) Free Apple iTunes Music Video Catalog API lookup (zero API key, exact clip title & duration!)
 * 5) Optional AI API lookup (strictly gated by AiQuotaSaverStore so it never triggers 429 in background)
 * 6) Parallel YouTube Music Videos + YouTube Web searches with word-boundary scoring
 */
object OfficialVideoResolver {

    private const val PREF_NAME = "sonify_official_clips_v1"
    private const val MAX_MEMORY_CACHE = 240
    private val memoryCache = ConcurrentHashMap<String, String>()
    private val diskLock = Any()

    private val apiHttp = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .callTimeout(9, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val bannedVideoVersionWords = listOf(
        "cover", "karaoke", "reaction", "tutorial", "piano", "guitar lesson",
        "sped up", "speed up", "slowed", "reverb", "nightcore", "8d audio", "parody",
        "fan made", "fan video", "amv", "gacha", "roblox", "minecraft",
        "remix", "mashup", "live", "concert", "acoustic", "unplugged", "stripped",
        "session", "sessions", "performance", "tiny desk", "vevo ctrl", "colors show",
        "visualizer", "visualiser", "lyrics", "lyric video", "audio only", "official audio",
        "instrumental", "extended", "radio edit", "alternative version", "alternate version",
        "shorts", "#shorts", "tiktok", "trailer", "teaser", "behind the scenes",
        "making of", "interview", "podcast", "episode", "ringtone", "bass boosted",
        "קאבר", "קריוקי", "תגובה", "רמיקס", "לייב", "אקוסטי", "הופעה", "מילים", "מחרוזת",
        "טריילר", "ראיון", "מאחורי הקלעים", "פלייבק", "אינסטרומנטלי", "מעריצים", "גרסה"
    )

    private val bannedPhraseRegexes: List<Pair<String, Regex>> by lazy {
        bannedVideoVersionWords.map { phrase ->
            val pattern = if (phrase.startsWith("#")) {
                Regex("(?<![\\p{L}\\p{N}])${Regex.escape(phrase)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
            } else {
                Regex("(?<![\\p{L}\\p{N}])${Regex.escape(phrase)}(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
            }
            phrase to pattern
        }
    }

    private val mvWordRegex = Regex("(?<![\\p{L}\\p{N}])(?:m/v|mv)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

    fun clearCache(context: Context) {
        memoryCache.clear()
        synchronized(diskLock) {
            runCatching {
                context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                    .edit().clear().apply()
            }
        }
    }

    private fun readDiskCache(context: Context, trackId: String): String? {
        memoryCache[trackId]?.let { return it }
        val saved = context.applicationContext
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(trackId, null)
            ?.takeIf { it.length == 11 }
        if (saved != null) putMemoryCache(trackId, saved)
        return saved
    }

    private fun putMemoryCache(trackId: String, videoId: String) {
        if (memoryCache.size >= MAX_MEMORY_CACHE) {
            memoryCache.keys.take(50).forEach { memoryCache.remove(it) }
        }
        memoryCache[trackId] = videoId
    }

    private fun saveDiskCache(context: Context, trackId: String, videoId: String) {
        if (trackId.length != 11 || videoId.length != 11) return
        putMemoryCache(trackId, videoId)
        synchronized(diskLock) {
            runCatching {
                val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                val all = prefs.all
                val ed = prefs.edit()
                if (all.size > 160) {
                    all.keys.take(40).forEach { ed.remove(it) }
                }
                ed.putString(trackId, videoId).apply()
            }
        }
    }

    private fun hasBannedVersionMismatch(candidateTitle: String, originalTitle: String): Boolean {
        return bannedPhraseRegexes.any { (_, rx) ->
            rx.containsMatchIn(candidateTitle) && !rx.containsMatchIn(originalTitle)
        }
    }

    private fun isAlreadyOfficialMusicVideo(track: Track): Boolean {
        if (track.artist.endsWith("- Topic", ignoreCase = true)) return false
        val low = track.title.lowercase()
        return low.contains("official music video") ||
            low.contains("official video") ||
            low.contains("קליפ רשמי") ||
            low.contains("הקליפ הרשמי")
    }

    suspend fun resolveOfficialMusicVideoId(
        context: Context,
        track: Track,
        settings: AppSettings,
        aiClient: AiApiClient,
        lyricsEngine: LyricsEngine,
        fetchOmvCounterpart: suspend (String) -> String?,
        fetchMetadataById: suspend (String) -> Track?,
        searchYtmVideos: suspend (String, Int) -> List<Track>,
        searchYtWeb: suspend (String, Int) -> List<Track>
    ): String? = withContext(Dispatchers.IO) {
        if (track.source != StreamSource.YOUTUBE || track.id.length != 11) return@withContext null

        // 0. Instant cache hit (0 network calls, 0 API calls)
        readDiskCache(context, track.id)?.let { return@withContext it }

        // 0b. If the playing track is ALREADY an official music video, return immediately!
        if (isAlreadyOfficialMusicVideo(track)) {
            saveDiskCache(context, track.id, track.id)
            return@withContext track.id
        }

        val labSettings = AiSoundLabStore.ensureLoaded(context)
        val rawCleanTitle = lyricsEngine.cleanTitle(track.title).ifBlank { track.title.trim() }
        val coreTitle = stripTrackVersionSuffixes(rawCleanTitle).ifBlank { rawCleanTitle }
        val coreArtist = lyricsEngine.cleanArtist(track.artist)
            .substringBefore(",").substringBefore("&").substringBefore(" feat").substringBefore(" ft.").trim()
            .ifBlank { track.artist.trim() }

        val titleTokens = tokenizeMatchText(coreTitle)
        val artistTokens = tokenizeMatchText(coreArtist)
        val coreArtistNoSpace = coreArtist.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")

        currentCoroutineContext().ensureActive()

        // 1. Official YouTube Music Direct OMV Counterpart
        val ytmCounterpart = try {
            fetchOmvCounterpart(track.id)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
        if (!ytmCounterpart.isNullOrBlank()) {
            if (ytmCounterpart == track.id) {
                saveDiskCache(context, track.id, ytmCounterpart)
                return@withContext ytmCounterpart
            }
            val meta = try {
                fetchMetadataById(ytmCounterpart)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }
            if (meta != null) {
                val hasVersionMismatch = hasBannedVersionMismatch(meta.title, track.title)
                if (!hasVersionMismatch && isCandidateMatch(track, meta, titleTokens, artistTokens, coreArtistNoSpace, emptyList(), maxDiffSec = 110L)) {
                    saveDiskCache(context, track.id, ytmCounterpart)
                    return@withContext ytmCounterpart
                }
            }
        }

        if (titleTokens.isEmpty() || artistTokens.isEmpty()) return@withContext null
        currentCoroutineContext().ensureActive()

        // 2. Parallel API Metadata Lookup (Free Apple iTunes Music Video API + Quota-Gated AI API)
        val allowAiLookup = labSettings.aiOfficialClipApiEnabled &&
            aiClient.hasValidConfig(settings) &&
            AiQuotaSaverStore.shouldCallAiApi(context, AiCallPriority.BACKGROUND_OPTIONAL, AiQuotaFeature.OFFICIAL_CLIP_LOOKUP)

        val (aiHint, itunesHint) = coroutineScope {
            val aiJob = async {
                if (allowAiLookup) {
                    try {
                        queryAiForOfficialClip(context, coreTitle, coreArtist, track.title, settings, aiClient)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                } else null
            }
            val itunesJob = async {
                if (labSettings.itunesMusicVideoApiEnabled) {
                    try {
                        queryItunesMusicVideoApi(coreTitle, coreArtist, track.title)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        null
                    }
                } else null
            }
            aiJob.await() to itunesJob.await()
        }

        currentCoroutineContext().ensureActive()

        val apiHints = listOfNotNull(aiHint, itunesHint)
        val apiTitleTokens = apiHints.flatMap { tokenizeMatchText(stripTrackVersionSuffixes(it.officialTitle)) }.distinct()
        val apiChannelTokens = apiHints.flatMap { tokenizeMatchText(it.officialChannel) }.distinct()
        val expectedApiDurationMs = itunesHint?.expectedDurationMs?.takeIf { it > 45_000L } ?: 0L
        val hasHebrew = hasHebrewChars(coreTitle) || hasHebrewChars(coreArtist)

        // 3. Build Smart Deduplicated Search Queries from API Hints + Clean Core Title
        val webQueries = buildList {
            aiHint?.searchQuery?.takeIf { it.isNotBlank() }?.let { add(it) }
            aiHint?.let { h ->
                if (h.officialTitle.isNotBlank()) {
                    val withChan = if (h.officialChannel.isNotBlank() && !h.officialTitle.contains(h.officialChannel, true)) {
                        "${h.officialTitle} ${h.officialChannel}"
                    } else h.officialTitle
                    add(withChan)
                }
            }
            itunesHint?.officialTitle?.takeIf { it.isNotBlank() }?.let { t ->
                add("$coreArtist $t official music video")
            }
            add(if (hasHebrew) "$coreArtist $coreTitle קליפ רשמי" else "$coreArtist $coreTitle official music video")
            add("$coreArtist $coreTitle official video")
        }.map { it.trim() }.filter { it.length >= 3 }.distinct().take(4)

        val ytmQuery = aiHint?.searchQuery?.takeIf { it.isNotBlank() } ?: "$coreArtist $coreTitle"

        // 4. Parallel YouTube Music Videos + YouTube Web Fetch
        val (ytmVideos, webVideos) = coroutineScope {
            val ytmJob = async {
                try {
                    searchYtmVideos(ytmQuery, 8)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            val webJobs = webQueries.map { q ->
                async {
                    try {
                        searchYtWeb(q, 7)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        emptyList()
                    }
                }
            }
            ytmJob.await() to webJobs.awaitAll().flatten()
        }

        currentCoroutineContext().ensureActive()

        val ytmVideoIds = ytmVideos.map { it.id }.toSet()
        val candidates = (ytmVideos + webVideos).distinctBy { it.id }

        // 5. High-Precision Scoring using Track + API Hints (with word-boundary checks)
        var bestId: String? = null
        var bestScore = Int.MIN_VALUE

        for (cand in candidates) {
            if (cand.id == track.id) continue
            if (cand.artist.endsWith("- Topic", true)) continue
            if (cand.durationMs > 0L && (cand.durationMs < 70_000L || cand.durationMs > 600_000L)) continue

            val candTitleLower = cand.title.lowercase()
            val candArtistLower = cand.artist.lowercase()
            val candArtistNoSpace = candArtistLower.replace(Regex("[^\\p{L}\\p{N}]"), "")

            if (hasBannedVersionMismatch(cand.title, track.title)) continue

            if (!isCandidateMatch(track, cand, titleTokens, artistTokens, coreArtistNoSpace, apiChannelTokens, maxDiffSec = 115L)) continue

            val channelMatchesArtist = artistTokens.any { candArtistLower.contains(it) } ||
                (coreArtistNoSpace.length >= 3 && candArtistNoSpace.contains(coreArtistNoSpace))
            val channelMatchesApi = apiChannelTokens.isNotEmpty() && apiChannelTokens.any { candArtistLower.contains(it) }
            val isOfficialChannel = channelMatchesArtist ||
                channelMatchesApi ||
                candArtistLower.contains("vevo") ||
                candArtistLower.contains("official") ||
                candArtistLower.contains("records") ||
                candArtistLower.contains("music") ||
                candArtistLower.contains("riot") ||
                candArtistLower.contains("league of legends")

            val hasOfficialMusicVideoTag = candTitleLower.contains("official music video") ||
                candTitleLower.contains("קליפ רשמי") ||
                candTitleLower.contains("הקליפ הרשמי")
            val hasVideoTag = candTitleLower.contains("official video") ||
                candTitleLower.contains("music video") ||
                mvWordRegex.containsMatchIn(candTitleLower) ||
                candTitleLower.contains("קליפ")
            val fromYtmVideos = cand.id in ytmVideoIds

            if (!isOfficialChannel && !hasOfficialMusicVideoTag && !fromYtmVideos && !channelMatchesApi) continue

            val candTitleTokens = tokenizeMatchText(cand.title)
            val matchedTitleCount = titleTokens.count { t -> candTitleTokens.contains(t) || candTitleLower.contains(t) }
            val titleRatio = matchedTitleCount.toFloat() / titleTokens.size.toFloat()

            var score = (titleRatio * 42f).toInt()

            if (apiTitleTokens.isNotEmpty()) {
                val apiHits = apiTitleTokens.count { t -> candTitleTokens.contains(t) || candTitleLower.contains(t) }
                val apiRatio = apiHits.toFloat() / apiTitleTokens.size.toFloat()
                if (apiRatio >= 0.70f) score += 32
                else if (apiRatio >= 0.50f) score += 18
            }
            if (channelMatchesApi) score += 34

            if (channelMatchesArtist) score += 34
            else if (candArtistLower.contains("vevo")) score += 26
            else if (isOfficialChannel) score += 14

            if (fromYtmVideos) score += 20
            if (hasOfficialMusicVideoTag) score += 28
            else if (hasVideoTag) score += 16

            if (expectedApiDurationMs > 0L && cand.durationMs > 0L) {
                val diffApiSec = abs(expectedApiDurationMs - cand.durationMs) / 1000L
                when {
                    diffApiSec <= 8L -> score += 26
                    diffApiSec <= 20L -> score += 14
                }
            } else if (track.durationMs > 0L && cand.durationMs > 0L) {
                val diffSec = abs(track.durationMs - cand.durationMs) / 1000L
                when {
                    diffSec <= 25L -> score += 18
                    diffSec <= 60L -> score += 10
                    else -> score += 2
                }
            }

            if (score > bestScore) {
                bestScore = score
                bestId = cand.id
            }
        }

        val resolved = if (bestScore >= 76) bestId else null
        if (resolved != null) {
            saveDiskCache(context, track.id, resolved)
        }
        resolved
    }

    private suspend fun queryAiForOfficialClip(
        context: Context,
        coreTitle: String,
        coreArtist: String,
        fullOriginalTitle: String,
        settings: AppSettings,
        aiClient: AiApiClient
    ): OfficialClipApiHint? {
        val cacheKey = "ai_clip_${coreArtist.lowercase()}_${coreTitle.lowercase()}"
        val cached = AiQuotaSaverStore.readDiskCache(context, cacheKey, maxAgeHours = 720L)
        val raw = if (!cached.isNullOrBlank()) {
            cached
        } else {
            val prompt = """
                Identify the exact official YouTube music video for this song:
                Song title: "$fullOriginalTitle" (core title: "$coreTitle")
                Artist: "$coreArtist"
                
                Rules:
                - Return ONLY the real official music video (NOT lyric video, NOT live performance, NOT remix, NOT fan upload).
                - Include the exact YouTube video title and exact YouTube uploader channel name.
                - Return ONLY valid JSON:
                {"officialTitle": "exact YouTube clip title", "officialChannel": "exact YouTube channel name", "searchQuery": "best short YouTube search query to find this official clip", "hasOfficialVideo": true}
            """.trimIndent()

            val (resp, err) = aiClient.generateText(prompt, settings, expectJson = true, maxTokens = 220)
            AiQuotaSaverStore.recordRateLimitErrorIfNeeded(context, err)
            resp
        }
        if (raw.isNullOrBlank()) return null

        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val jsonStr = raw.substring(start, end + 1)
        val o = runCatching { JSONObject(jsonStr) }.getOrNull() ?: return null

        // Cache only validated JSON responses so malformed outputs never stick for 30 days
        if (cached.isNullOrBlank()) {
            AiQuotaSaverStore.writeDiskCache(context, cacheKey, jsonStr)
        }
        if (!o.optBoolean("hasOfficialVideo", true)) return null

        val offTitle = o.optString("officialTitle").trim()
        val offChannel = o.optString("officialChannel").trim()
        val query = o.optString("searchQuery").trim()
        if (offTitle.isBlank() && query.isBlank()) return null

        return OfficialClipApiHint(
            officialTitle = offTitle,
            officialChannel = offChannel,
            searchQuery = query.ifBlank { "$offTitle $offChannel".trim() },
            source = "AI API"
        )
    }

    private fun queryItunesMusicVideoApi(
        coreTitle: String,
        coreArtist: String,
        originalTitle: String
    ): OfficialClipApiHint? {
        val enc = URLEncoder.encode("$coreArtist $coreTitle", "UTF-8")
        val countries = if (hasHebrewChars(coreTitle) || hasHebrewChars(coreArtist)) listOf("IL", "US") else listOf("US")
        val titleTokens = tokenizeMatchText(coreTitle)
        val artistTokens = tokenizeMatchText(coreArtist)

        for (country in countries) {
            val url = "https://itunes.apple.com/search?term=$enc&media=music&entity=musicVideo&country=$country&limit=8"
            val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()
            val found = runCatching {
                apiHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val results = JSONObject(resp.body?.string() ?: return@use null).optJSONArray("results") ?: return@use null
                    for (i in 0 until results.length()) {
                        val item = results.optJSONObject(i) ?: continue
                        val mvTitle = item.optString("trackName").trim()
                        val mvArtist = item.optString("artistName").trim()
                        val durMs = item.optLong("trackTimeMillis", 0L)
                        if (mvTitle.isBlank() || mvArtist.isBlank()) continue
                        if (hasBannedVersionMismatch(mvTitle, originalTitle)) continue
                        val lowT = mvTitle.lowercase()
                        val lowA = mvArtist.lowercase()
                        val mvTitleTokens = tokenizeMatchText(stripTrackVersionSuffixes(mvTitle))
                        val titleHits = titleTokens.count { t -> mvTitleTokens.contains(t) || lowT.contains(t) }
                        val titleOk = when (titleTokens.size) {
                            0 -> true
                            1 -> titleHits == 1
                            2 -> titleHits == 2
                            else -> (titleHits.toFloat() / titleTokens.size.toFloat()) >= 0.70f
                        }
                        val artistOk = artistTokens.isEmpty() || artistTokens.any { lowA.contains(it) }
                        if (titleOk && artistOk) {
                            return@use OfficialClipApiHint(
                                officialTitle = mvTitle,
                                officialChannel = mvArtist,
                                searchQuery = "$mvArtist $mvTitle official music video",
                                expectedDurationMs = durMs,
                                source = "Apple Music Video API"
                            )
                        }
                    }
                    null
                }
            }.getOrNull()
            if (found != null) return found
        }
        return null
    }

    private fun isCandidateMatch(
        original: Track,
        cand: Track,
        titleTokens: List<String>,
        artistTokens: List<String>,
        coreArtistNoSpace: String,
        apiChannelTokens: List<String>,
        maxDiffSec: Long = 115L
    ): Boolean {
        if (titleTokens.isEmpty()) return false
        val candTitleLower = cand.title.lowercase()
        val candArtistLower = cand.artist.lowercase()
        val candCombinedLower = "$candTitleLower $candArtistLower"
        val candCombinedNoSpace = candCombinedLower.replace(Regex("[^\\p{L}\\p{N}]"), "")
        val candTitleTokens = tokenizeMatchText(cand.title)

        val matchedTitleCount = titleTokens.count { t -> candTitleTokens.contains(t) || candTitleLower.contains(t) }
        val titleRatio = matchedTitleCount.toFloat() / titleTokens.size.toFloat()
        val titlePass = when (titleTokens.size) {
            1 -> matchedTitleCount == 1
            2 -> matchedTitleCount == 2
            else -> titleRatio >= 0.75f
        }
        if (!titlePass) return false

        val artistMatch = artistTokens.isEmpty() ||
            artistTokens.any { candCombinedLower.contains(it) } ||
            (coreArtistNoSpace.length >= 3 && candCombinedNoSpace.contains(coreArtistNoSpace))
        val apiChannelMatch = apiChannelTokens.isNotEmpty() && apiChannelTokens.any { candCombinedLower.contains(it) }
        if (!artistMatch && !apiChannelMatch) return false

        if (original.durationMs > 30_000L && cand.durationMs > 30_000L) {
            val diffSec = abs(original.durationMs - cand.durationMs) / 1000L
            if (diffSec > maxDiffSec) return false
        }
        return true
    }

    private fun stripTrackVersionSuffixes(raw: String): String {
        var s = raw.trim()
        s = s.replace(Regex("\\s*[(\\[](?:from the|opening title|title version|radio edit|single version|album version|deluxe|remaster|with |feat\\.?|ft\\.?|prod\\.?|official|audio|music video|video|explicit|clean|bonus|מתוך |עם |גרסת )[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("\\s+-\\s+(?:from the|opening title|radio edit|single version|remaster).*$", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("\\s+"), " ").trim()
        return s.ifBlank { raw.trim() }
    }

    private fun tokenizeMatchText(raw: String): List<String> {
        val stopWords = setOf(
            "the", "and", "feat", "ft", "with", "from", "series", "version", "opening", "title",
            "official", "video", "music", "audio", "hd", "4k", "mv", "edit", "קליפ", "רשמי", "עם"
        )
        val rawTokens = raw.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
        val filtered = rawTokens.filter { it !in stopWords }
        return filtered.ifEmpty { rawTokens }
    }

    private fun hasHebrewChars(text: String): Boolean = text.any { it in '\u0590'..'\u05FF' }
}
