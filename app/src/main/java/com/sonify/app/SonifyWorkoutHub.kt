package com.sonify.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class WorkoutTrackMeta(
    val trackId: String,
    val bpm: Int = 0,
    val sourceBadge: String = "Workout",
    val energyZoneHe: String = "אימון אנרגטי",
    val energyZoneEn: String = "High Energy",
    val directAudioUrl: String = "",
    val fallbackSearchQuery: String = ""
)

/**
 * Multi-Source Workout Music Hub for Sonify:
 * Pulls genuine high-energy workout playlists, fixed-BPM mixes & tracks from well-known
 * global workout sources:
 * 1) Deezer Official Workout & BPM Playlists (api.deezer.com — includes real BPM per track!)
 * 2) Podrunner / Fitness Fixed-BPM Workout Mixes (Direct RSS MP3 streams — 130..180 BPM!)
 * 3) Apple iTunes High-Energy Gym, Running, HIIT, Phonk & Israeli Workout Catalog
 * 4) Curated YouTube Music Workout Playlists (strictly filtered against off-topic spam)
 */
object SonifyWorkoutHub {

    const val PREFIX_DEEZER_PL = "WRK_DZ_"
    const val PREFIX_RSS_PL = "WRK_RSS_"
    const val PREFIX_CURATED_PL = "WRK_CUR_"
    const val PREFIX_DIRECT_TRACK = "wrk_rss_"

    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .callTimeout(18, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private data class WorkoutSubSpec(
        val key: String,
        val labelHe: String,
        val labelEn: String,
        val deezerQueries: List<String>,
        val itunesTerms: List<String>,
        val ytPlaylistQuery: String,
        val ytSongsQuery: String,
        val defaultBpmRange: IntRange,
        val zoneHe: String,
        val zoneEn: String
    )

    private val subSpecs: List<WorkoutSubSpec> = listOf(
        WorkoutSubSpec(
            key = "wrk_beast",
            labelHe = "כוח וברזלים (Beast Mode)",
            labelEn = "Strength & Beast Mode",
            deezerQueries = listOf("Beast Mode Workout", "Gym Motivation", "Power Lifting Workout"),
            itunesTerms = listOf("NEFFEX gym", "Eminem Till I Collapse", "Skillet Monster", "Linkin Park Numb", "Imagine Dragons Believer"),
            ytPlaylistQuery = "Beast Mode Gym Workout Motivation playlist",
            ytSongsQuery = "NEFFEX Eminem Imagine Dragons gym workout motivation",
            defaultBpmRange = 128..148,
            zoneHe = "כוח וברזלים",
            zoneEn = "Beast Mode"
        ),
        WorkoutSubSpec(
            key = "wrk_run",
            labelHe = "ריצה וקרדיו (150+ BPM)",
            labelEn = "Running & Cardio (150+ BPM)",
            deezerQueries = listOf("Running 160 BPM", "Cardio Workout Hits", "Running Motivation"),
            itunesTerms = listOf("Running Workout 160 BPM", "Calvin Harris workout", "David Guetta workout", "The Weeknd Blinding Lights"),
            ytPlaylistQuery = "Running 160 BPM Cardio Workout playlist",
            ytSongsQuery = "running workout upbeat pop edm 160 bpm hits",
            defaultBpmRange = 152..172,
            zoneHe = "ריצה וקרדיו",
            zoneEn = "Cardio Run"
        ),
        WorkoutSubSpec(
            key = "wrk_hiit",
            labelHe = "HIIT ואינטרוולים",
            labelEn = "HIIT & Tabata",
            deezerQueries = listOf("HIIT Workout", "Tabata Workout", "High Intensity Training"),
            itunesTerms = listOf("HIIT Workout EDM", "Hardwell workout", "Tiesto workout", "Martin Garrix workout"),
            ytPlaylistQuery = "HIIT Workout High Intensity EDM playlist",
            ytSongsQuery = "HIIT tabata high intensity workout electronic hits",
            defaultBpmRange = 135..160,
            zoneHe = "HIIT אינטרוולים",
            zoneEn = "HIIT Zone"
        ),
        WorkoutSubSpec(
            key = "wrk_phonk",
            labelHe = "פונק ודריל (Gym Phonk)",
            labelEn = "Gym Phonk & Hardstyle",
            deezerQueries = listOf("Gym Phonk", "Workout Phonk", "Gym Hardstyle"),
            itunesTerms = listOf("Kordhell Murder In My Mind", "DVRST Close Eyes", "Tevvez Legend", "INTERWORLD Metamorphosis"),
            ytPlaylistQuery = "Gym Phonk Hardstyle Zyzz Workout playlist",
            ytSongsQuery = "Kordhell DVRST INTERWORLD gym phonk hardstyle",
            defaultBpmRange = 140..165,
            zoneHe = "פונק ודריל",
            zoneEn = "Gym Phonk"
        ),
        WorkoutSubSpec(
            key = "wrk_israeli",
            labelHe = "אימון ישראלי קצבי",
            labelEn = "Israeli Workout",
            deezerQueries = listOf("Israeli Workout", "Tel Aviv Gym", "Israeli Pop Hits"),
            itunesTerms = listOf("נועה קירל", "עומר אדם קצבי", "אושר כהן", "טונה", "סטטיק"),
            ytPlaylistQuery = "אימון כושר ישראלי להיטים קצביים פלייליסט",
            ytSongsQuery = "אימון כושר ישראלי נועה קירל עומר אדם אושר כהן קצבי",
            defaultBpmRange = 122..138,
            zoneHe = "אימון ישראלי",
            zoneEn = "Israeli Energy"
        ),
        WorkoutSubSpec(
            key = "wrk_edm",
            labelHe = "דאנס ו-EDM לאימון",
            labelEn = "EDM & Electro Pump",
            deezerQueries = listOf("EDM Workout", "Electro Workout", "Dance Workout Hits"),
            itunesTerms = listOf("Alan Walker Faded", "Avicii Levels", "David Guetta Titanium", "Swedish House Mafia"),
            ytPlaylistQuery = "EDM Dance Workout Mix Pump Up playlist",
            ytSongsQuery = "EDM workout pump up David Guetta Alan Walker Avicii",
            defaultBpmRange = 126..142,
            zoneHe = "דאנס ו-EDM",
            zoneEn = "EDM Pump"
        )
    )

    private data class CuratedMixDef(
        val id: String,
        val titleHe: String,
        val titleEn: String,
        val subtitleHe: String,
        val subtitleEn: String,
        val queries: List<String>,
        val targetBpm: Int,
        val zoneHe: String,
        val zoneEn: String
    )

    private val curatedMixDefs: List<CuratedMixDef> = listOf(
        CuratedMixDef(
            id = "${PREFIX_CURATED_PL}beast_anthems",
            titleHe = "המנוני Beast Mode • חדר כושר",
            titleEn = "Beast Mode Gym Anthems",
            subtitleHe = "Eminem • NEFFEX • Imagine Dragons • Linkin Park",
            subtitleEn = "Eminem • NEFFEX • Imagine Dragons • Linkin Park",
            queries = listOf("Eminem Till I Collapse", "NEFFEX Fight Back", "Imagine Dragons Thunder", "Skillet Monster", "Kanye West Stronger", "Survivor Eye of the Tiger", "Roy Jones Jr Can't Be Touched", "Fort Minor Remember The Name"),
            targetBpm = 142,
            zoneHe = "כוח וברזלים",
            zoneEn = "Beast Mode"
        ),
        CuratedMixDef(
            id = "${PREFIX_CURATED_PL}gym_phonk_elite",
            titleHe = "Gym Phonk & Hardstyle Elite",
            titleEn = "Gym Phonk & Hardstyle Elite",
            subtitleHe = "Kordhell • DVRST • Tevvez • INTERWORLD • 155 BPM",
            subtitleEn = "Kordhell • DVRST • Tevvez • INTERWORLD • 155 BPM",
            queries = listOf("Kordhell Murder In My Mind", "DVRST Close Eyes", "INTERWORLD Metamorphosis", "Tevvez Legend", "PlayaPhonk Phonky Town", "MoonDeity Neon Blade", "Hensonn Sahara", "KSLV Noh Override"),
            targetBpm = 155,
            zoneHe = "פונק והארדסטייל",
            zoneEn = "Gym Phonk"
        ),
        CuratedMixDef(
            id = "${PREFIX_CURATED_PL}cardio_160",
            titleHe = "ריצה וקרדיו 160 BPM",
            titleEn = "160 BPM Running & Cardio",
            subtitleHe = "קצב מהיר וקבוע לריצה ואירובי",
            subtitleEn = "Steady high-cadence hits for running & cardio",
            queries = listOf("The Weeknd Blinding Lights", "Dua Lipa Physical", "David Guetta Titanium", "Calvin Harris Summer", "Avicii Wake Me Up", "Macklemor Can't Hold Us", "Outkast Hey Ya", "Imagine Dragons Believer"),
            targetBpm = 160,
            zoneHe = "ריצה 160 BPM",
            zoneEn = "160 BPM Run"
        ),
        CuratedMixDef(
            id = "${PREFIX_CURATED_PL}israeli_gym",
            titleHe = "אימון כושר ישראלי • אנרגיה",
            titleEn = "Israeli Gym Power Mix",
            subtitleHe = "להיטים ישראליים קצביים לסטים ואירובי",
            subtitleEn = "High-energy Israeli workout bangers",
            queries = listOf("נועה קירל פנתרה", "עומר אדם תל אביב", "אושר כהן מנגן ושר", "סטטיק ובן אל טודו בום", "אנה זק לך לישון", "טונה רוק 30", "עומר אדם שני משוגעים", "אייל גולן מתגעגע רמיקס"),
            targetBpm = 128,
            zoneHe = "אימון ישראלי",
            zoneEn = "Israeli Workout"
        )
    )

    // Blocks irrelevant non-workout spam (such as random Punjabi/Bollywood/sleep/karaoke playlists)
    private val blockedNoiseTerms = listOf(
        "punjabi", "bhangra", "bhallwaan", "sidhu moose", "diljit", "karan aujla",
        "shokeen", "jatt", "bollywood", "hindi", "bhojpuri", "tamil", "telugu", "haryanvi",
        "sleep", "lullaby", "meditation", "guided sleep", "asmr", "rain sounds",
        "karaoke", "piano cover", "slowed", "reverb", "8d audio", "ringtone",
        "קריוקי", "שינה", "מדיטציה", "הירגעות לשינה"
    )

    private data class RssMixFeedInfo(
        val playlistId: String,
        val title: String,
        val artist: String,
        val feedUrl: String,
        val artworkUrl: String
    )

    private data class DeezerPlaylistMeta(
        val playlistId: String,
        val deezerNumericId: String,
        val title: String,
        val creator: String,
        val artworkUrl: String,
        val nbTracks: Int,
        val zoneHe: String,
        val zoneEn: String
    )

    private val trackMetaMap = ConcurrentHashMap<String, WorkoutTrackMeta>()
    private val workoutPlaylistIds = ConcurrentHashMap.newKeySet<String>()
    private val rssFeedRegistry = ConcurrentHashMap<String, RssMixFeedInfo>()
    private val deezerPlaylistRegistry = ConcurrentHashMap<String, DeezerPlaylistMeta>()
    private val resolvedDirectStreamCache = ConcurrentHashMap<String, Pair<ResolvedStreams, Long>>()

    fun isWorkoutCategory(category: BrowseCategory): Boolean {
        val en = category.titleEn.trim().lowercase(Locale.ROOT)
        val he = category.title.trim()
        return en == "workout" ||
            en.contains("workout") ||
            en.contains("fitness") ||
            en.contains("gym") ||
            he.contains("כושר") ||
            he.contains("אימון")
    }

    fun isWorkoutPlaylistId(playlistId: String): Boolean {
        return playlistId.startsWith(PREFIX_DEEZER_PL) ||
            playlistId.startsWith(PREFIX_RSS_PL) ||
            playlistId.startsWith(PREFIX_CURATED_PL)
    }

    fun isRegisteredWorkoutPlaylist(playlistId: String): Boolean {
        return isWorkoutPlaylistId(playlistId) || playlistId in workoutPlaylistIds
    }

    fun markPlaylistAsWorkout(playlistId: String) {
        if (playlistId.isNotBlank()) workoutPlaylistIds.add(playlistId)
    }

    fun isDirectWorkoutTrack(track: Track): Boolean =
        track.id.startsWith(PREFIX_DIRECT_TRACK)

    fun isWorkoutTrack(trackId: String): Boolean =
        trackId.startsWith(PREFIX_DIRECT_TRACK) || trackMetaMap.containsKey(trackId)

    fun getTrackMeta(trackId: String): WorkoutTrackMeta? = trackMetaMap[trackId]

    fun clearCachedStreamForTrack(trackId: String) {
        resolvedDirectStreamCache.remove(trackId)
    }

    fun registerWorkoutTrack(
        track: Track,
        bpm: Int = 0,
        sourceBadge: String = "Workout",
        energyZoneHe: String = "אימון אנרגטי",
        energyZoneEn: String = "High Energy",
        directAudioUrl: String = "",
        fallbackSearchQuery: String = ""
    ) {
        val existing = trackMetaMap[track.id]
        val finalBpm = when {
            bpm in 70..220 -> bpm
            existing != null && existing.bpm in 70..220 -> existing.bpm
            else -> extractBpmFromText(track.title) ?: estimateWorkoutBpm(track)
        }
        trackMetaMap[track.id] = WorkoutTrackMeta(
            trackId = track.id,
            bpm = finalBpm,
            sourceBadge = sourceBadge.ifBlank { existing?.sourceBadge ?: "Workout" },
            energyZoneHe = energyZoneHe.ifBlank { existing?.energyZoneHe ?: "אימון אנרגטי" },
            energyZoneEn = energyZoneEn.ifBlank { existing?.energyZoneEn ?: "High Energy" },
            directAudioUrl = directAudioUrl.ifBlank { existing?.directAudioUrl.orEmpty() },
            fallbackSearchQuery = fallbackSearchQuery.ifBlank { existing?.fallbackSearchQuery ?: "${track.artist} ${track.title}".trim() }
        )
    }

    fun buildWorkoutSubFilters(category: BrowseCategory) =
        CategoryHubBlueprints.specFor(category).subFilters.let { existing ->
            val template = existing.firstOrNull() ?: return@let existing
            subSpecs.map { spec ->
                template.copy(labelHe = spec.labelHe, labelEn = spec.labelEn, query = spec.key)
            }
        }

    fun isCleanWorkoutText(title: String, subtitle: String = ""): Boolean {
        val low = "$title $subtitle".lowercase(Locale.ROOT)
        if (blockedNoiseTerms.any { low.contains(it) }) return false
        return true
    }

    private fun extractBpmFromText(text: String): Int? {
        val m = Regex("(\\d{2,3})\\s*bpm", RegexOption.IGNORE_CASE).find(text) ?: return null
        return m.groupValues[1].toIntOrNull()?.takeIf { it in 80..210 }
    }

    private fun estimateWorkoutBpm(track: Track): Int {
        val low = "${track.title} ${track.artist}".lowercase(Locale.ROOT)
        return when {
            low.contains("hardstyle") || low.contains("zyzz") || low.contains("tevvez") -> 152
            low.contains("phonk") || low.contains("kordhell") || low.contains("dvrst") -> 148
            low.contains("run") || low.contains("sprint") || low.contains("cardio") -> 160
            low.contains("hiit") || low.contains("tabata") -> 144
            low.contains("edm") || low.contains("guetta") || low.contains("tiesto") || low.contains("avicii") -> 128
            low.contains("eminem") || low.contains("neffex") || low.contains("kanye") -> 136
            else -> 132 + (kotlin.math.abs(track.id.hashCode()) % 24)
        }
    }

    // =========================================================================
    // MAIN WORKOUT HUB LOADER (DEEZER + PODRUNNER RSS + ITUNES + CLEAN YT MUSIC)
    // =========================================================================
    suspend fun loadWorkoutHub(
        category: BrowseCategory,
        subFilterIndex: Int,
        settings: AppSettings,
        ytSearchPlaylists: suspend (String) -> List<RemotePlaylist>,
        ytSearchSongs: suspend (String, Int) -> List<Track>
    ): CategoryHubState = withContext(Dispatchers.IO) {
        val isEn = settings.language == AppLanguage.ENGLISH
        val baseLayout = CategoryHubBlueprints.specFor(category).layout
        val filters = buildWorkoutSubFilters(category)

        if (settings.offlineMode) {
            return@withContext CategoryHubState(
                category = category,
                layout = baseLayout,
                subFilters = filters,
                selectedSubFilterIndex = subFilterIndex,
                isLoading = false
            )
        }

        val activeSub = subSpecs.getOrNull(subFilterIndex)
        val zoneHe = activeSub?.zoneHe ?: "אימון אנרגטי"
        val zoneEn = activeSub?.zoneEn ?: "High Energy"

        val (deezerPls, podrunnerFeeds, curatedCards, ytPls, topWorkoutTracks) = coroutineScope {
            // 1. Deezer Official Workout Playlists (famous global workout source with real BPM!)
            val dzJob = async {
                val queries = activeSub?.deezerQueries ?: listOf(
                    "Beast Mode Workout",
                    "Cardio Workout",
                    "Gym Motivation",
                    "Running 160 BPM",
                    "HIIT Workout",
                    "Gym Phonk"
                )
                fetchDeezerWorkoutPlaylists(queries, zoneHe, zoneEn, maxTotal = 12)
            }

            // 2. Podrunner & Fitness Fixed-BPM Workout Mixes (Direct RSS MP3!)
            val rssJob = async {
                fetchFitnessRssMixShows(isEn, maxShows = 8)
            }

            // 3. Curated High-Energy Workout Collections (resolved on open via YouTube Music)
            val curatedJob = async {
                buildCuratedMixRemotePlaylists(isEn, activeSub?.key)
            }

            // 4. Strictly-Filtered YouTube Music Workout Playlists (Zero Punjabi / Zero Spam!)
            val ytPlJob = async {
                val q = activeSub?.ytPlaylistQuery
                    ?: if (isEn) "Beast Mode Gym Workout Motivation EDM playlist"
                    else "Gym Workout Motivation Beast Mode HIIT playlist"
                runCatching { ytSearchPlaylists(q) }
                    .getOrDefault(emptyList())
                    .filter { it.artworkUrl.isNotBlank() && isCleanWorkoutText(it.title, it.subtitle) }
                    .onEach { markPlaylistAsWorkout(it.id) }
                    .take(10)
            }

            // 5. High-Energy Top Workout Tracks (from Deezer top workout tracks + iTunes + clean YT search)
            val tracksJob = async {
                val dzQuickTracks = fetchDeezerQuickWorkoutTracks(
                    query = activeSub?.deezerQueries?.firstOrNull() ?: "Workout Motivation",
                    maxItems = 8
                )
                val ytQuery = activeSub?.ytSongsQuery
                    ?: if (isEn) "NEFFEX Eminem Imagine Dragons David Guetta gym workout hits"
                    else "NEFFEX Eminem Imagine Dragons David Guetta workout gym motivation"
                val ytTracks = runCatching { ytSearchSongs(ytQuery, 16) }
                    .getOrDefault(emptyList())
                    .filter { !it.isPodcastOrAudiobook && isCleanWorkoutText(it.title, it.artist) }

                // Resolve up to 4 Deezer BPM-tagged tracks to YouTube playable tracks in parallel
                val resolvedDz = coroutineScope {
                    dzQuickTracks.take(4).map { dz ->
                        async {
                            val hit = runCatching { ytSearchSongs("${dz.artist} ${dz.title}", 3) }
                                .getOrDefault(emptyList())
                                .firstOrNull { !it.isPodcastOrAudiobook && isCleanWorkoutText(it.title, it.artist) }
                            hit?.also {
                                registerWorkoutTrack(
                                    track = it,
                                    bpm = dz.bpm,
                                    sourceBadge = "Deezer Workout",
                                    energyZoneHe = zoneHe,
                                    energyZoneEn = zoneEn
                                )
                            }
                        }
                    }.awaitAll().filterNotNull()
                }

                ytTracks.forEach { t ->
                    registerWorkoutTrack(
                        track = t,
                        bpm = extractBpmFromText(t.title) ?: estimateWorkoutBpm(t),
                        sourceBadge = "YouTube Workout",
                        energyZoneHe = zoneHe,
                        energyZoneEn = zoneEn
                    )
                }

                (resolvedDz + ytTracks).distinctBy { it.id }.take(18)
            }

            WorkoutHubBundle(
                deezerPls = dzJob.await(),
                rssShows = rssJob.await(),
                curatedPls = curatedJob.await(),
                ytPls = ytPlJob.await(),
                tracks = tracksJob.await()
            )
        }

        val shelves = mutableListOf<CategoryHubShelfData>()

        if (deezerPls.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "wrk_shelf_deezer_$subFilterIndex",
                    title = if (isEn) "Deezer Official Workout & BPM Mixes" else "פלייליסטים מובילים לכושר • Deezer (עם מד BPM)",
                    remotePlaylists = deezerPls
                )
            )
        }

        if (curatedCards.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "wrk_shelf_curated_$subFilterIndex",
                    title = if (isEn) "Pro Gym Collections (Beast Mode / Phonk / Cardio)" else "סטים מוכנים לחדר כושר וריצה (Beast Mode / Phonk)",
                    remotePlaylists = curatedCards
                )
            )
        }

        if (podrunnerFeeds.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "wrk_shelf_podrunner_$subFilterIndex",
                    title = if (isEn) "Podrunner & Fixed-BPM Non-Stop Workout Mixes" else "מיקסים רציפים לפי BPM קבוע (Podrunner / Fitness)",
                    remotePlaylists = podrunnerFeeds
                )
            )
        }

        if (ytPls.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "wrk_shelf_yt_$subFilterIndex",
                    title = if (isEn) "High-Energy Workout Playlists (YouTube Music)" else "פלייליסטים לכושר ואנרגיה • YouTube Music",
                    remotePlaylists = ytPls
                )
            )
        }

        val heroArt = deezerPls.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: ytPls.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: topWorkoutTracks.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: ""

        CategoryHubState(
            category = category,
            layout = baseLayout,
            subFilters = filters,
            selectedSubFilterIndex = subFilterIndex,
            heroArtworkUrl = heroArt,
            shelves = shelves,
            gridShows = emptyList(),
            topTracks = topWorkoutTracks,
            isLoading = false
        )
    }

    private data class WorkoutHubBundle(
        val deezerPls: List<RemotePlaylist>,
        val rssShows: List<RemotePlaylist>,
        val curatedPls: List<RemotePlaylist>,
        val ytPls: List<RemotePlaylist>,
        val tracks: List<Track>
    )

    private data class DeezerSimpleTrack(
        val title: String,
        val artist: String,
        val bpm: Int,
        val artworkUrl: String
    )

    private fun fetchDeezerWorkoutPlaylists(
        queries: List<String>,
        zoneHe: String,
        zoneEn: String,
        maxTotal: Int
    ): List<RemotePlaylist> {
        val out = mutableListOf<RemotePlaylist>()
        val seenIds = HashSet<String>()

        for (q in queries) {
            if (out.size >= maxTotal) break
            runCatching {
                val enc = URLEncoder.encode(q, "UTF-8")
                val url = "https://api.deezer.com/search/playlist?q=$enc&limit=8"
                val req = Request.Builder().url(url).header("User-Agent", CHROME_UA).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val data = JSONObject(resp.body?.string() ?: return@use).optJSONArray("data") ?: return@use
                    for (i in 0 until data.length()) {
                        if (out.size >= maxTotal) break
                        val o = data.optJSONObject(i) ?: continue
                        val dzId = o.optString("id").trim()
                        val title = o.optString("title").trim()
                        val nbTracks = o.optInt("nb_tracks", 0)
                        val creator = o.optJSONObject("user")?.optString("name")?.trim().orEmpty().ifBlank { "Deezer Fitness" }
                        val cover = o.optString("picture_xl").ifBlank { o.optString("picture_big") }.ifBlank { o.optString("picture_medium") }
                        if (dzId.isBlank() || title.isBlank() || nbTracks < 8 || cover.isBlank()) continue
                        if (!isCleanWorkoutText(title, creator)) continue
                        if (!seenIds.add(dzId)) continue

                        val plId = "$PREFIX_DEEZER_PL$dzId"
                        deezerPlaylistRegistry[plId] = DeezerPlaylistMeta(
                            playlistId = plId,
                            deezerNumericId = dzId,
                            title = title,
                            creator = creator,
                            artworkUrl = cover,
                            nbTracks = nbTracks,
                            zoneHe = zoneHe,
                            zoneEn = zoneEn
                        )
                        markPlaylistAsWorkout(plId)
                        out.add(
                            RemotePlaylist(
                                id = plId,
                                title = title,
                                subtitle = "Deezer Workout • $nbTracks שירים",
                                artworkUrl = cover
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private fun fetchDeezerQuickWorkoutTracks(query: String, maxItems: Int): List<DeezerSimpleTrack> {
        return runCatching {
            val enc = URLEncoder.encode(query, "UTF-8")
            val searchReq = Request.Builder()
                .url("https://api.deezer.com/search/playlist?q=$enc&limit=2")
                .header("User-Agent", CHROME_UA)
                .build()
            val firstPlId = httpClient.newCall(searchReq).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val data = JSONObject(resp.body?.string() ?: return@use "").optJSONArray("data") ?: return@use ""
                (0 until data.length()).asSequence()
                    .mapNotNull { data.optJSONObject(it) }
                    .firstOrNull { isCleanWorkoutText(it.optString("title")) && it.optInt("nb_tracks") >= 8 }
                    ?.optString("id")
                    .orEmpty()
            }
            if (firstPlId.isBlank()) return@runCatching emptyList()
            fetchDeezerTracksByNumericId(firstPlId, maxItems)
        }.getOrDefault(emptyList())
    }

    private fun fetchDeezerTracksByNumericId(dzNumericId: String, maxItems: Int): List<DeezerSimpleTrack> {
        return runCatching {
            val req = Request.Builder()
                .url("https://api.deezer.com/playlist/$dzNumericId/tracks?limit=$maxItems")
                .header("User-Agent", CHROME_UA)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("data") ?: return@use emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val t = o.optString("title_short").ifBlank { o.optString("title") }.trim()
                        val a = o.optJSONObject("artist")?.optString("name")?.trim().orEmpty()
                        val bpm = o.optInt("bpm", 0)
                        val art = o.optJSONObject("album")?.let { alb ->
                            alb.optString("cover_xl").ifBlank { alb.optString("cover_big") }.ifBlank { alb.optString("cover_medium") }
                        }.orEmpty()
                        if (t.isNotBlank() && a.isNotBlank() && isCleanWorkoutText(t, a)) {
                            add(DeezerSimpleTrack(t, a, bpm, art))
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchFitnessRssMixShows(isEn: Boolean, maxShows: Int): List<RemotePlaylist> {
        val seeds = listOf(
            "Podrunner",
            "Podrunner Intervals",
            "Motion Traxx",
            "Workout Music Source",
            "Fitness Workout DJ Mix"
        )
        val out = mutableListOf<RemotePlaylist>()
        val seenFeeds = HashSet<String>()

        for (seed in seeds) {
            if (out.size >= maxShows) break
            runCatching {
                val enc = URLEncoder.encode(seed, "UTF-8")
                val url = "https://itunes.apple.com/search?term=$enc&media=podcast&entity=podcast&country=US&limit=4"
                val req = Request.Builder().url(url).header("User-Agent", CHROME_UA).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val arr = JSONObject(resp.body?.string() ?: return@use).optJSONArray("results") ?: return@use
                    for (i in 0 until arr.length()) {
                        if (out.size >= maxShows) break
                        val o = arr.optJSONObject(i) ?: continue
                        val feedUrl = o.optString("feedUrl").trim()
                        val name = o.optString("collectionName").trim()
                        val artist = o.optString("artistName").trim().ifBlank { "Fitness Mix" }
                        val art = o.optString("artworkUrl600").ifBlank { o.optString("artworkUrl100").replace("100x100bb", "600x600bb") }
                        if (feedUrl.isBlank() || name.isBlank() || art.isBlank()) continue
                        if (!isCleanWorkoutText(name, artist)) continue
                        if (!seenFeeds.add(feedUrl)) continue

                        val plId = "${PREFIX_RSS_PL}${kotlin.math.abs(feedUrl.hashCode())}"
                        rssFeedRegistry[plId] = RssMixFeedInfo(plId, name, artist, feedUrl, art)
                        markPlaylistAsWorkout(plId)
                        out.add(
                            RemotePlaylist(
                                id = plId,
                                title = name,
                                subtitle = if (isEn) "$artist • Fixed-BPM Mixes" else "$artist • מיקסים רציפים לכושר",
                                artworkUrl = art
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private fun buildCuratedMixRemotePlaylists(isEn: Boolean, activeSubKey: String?): List<RemotePlaylist> {
        val ordered = when (activeSubKey) {
            "wrk_phonk" -> curatedMixDefs.sortedByDescending { it.id.contains("phonk") }
            "wrk_run" -> curatedMixDefs.sortedByDescending { it.id.contains("cardio") }
            "wrk_israeli" -> curatedMixDefs.sortedByDescending { it.id.contains("israeli") }
            else -> curatedMixDefs
        }
        return ordered.map { def ->
            markPlaylistAsWorkout(def.id)
            val cover = fetchItunesQuickCover(def.queries.firstOrNull().orEmpty())
            RemotePlaylist(
                id = def.id,
                title = if (isEn) def.titleEn else def.titleHe,
                subtitle = if (isEn) def.subtitleEn else def.subtitleHe,
                artworkUrl = cover
            )
        }
    }

    private fun fetchItunesQuickCover(term: String): String {
        if (term.isBlank()) return ""
        return runCatching {
            val enc = URLEncoder.encode(term, "UTF-8")
            val hasHeb = term.any { it in '\u0590'..'\u05FF' }
            val country = if (hasHeb) "IL" else "US"
            val req = Request.Builder()
                .url("https://itunes.apple.com/search?term=$enc&media=music&entity=song&country=$country&limit=1")
                .header("User-Agent", CHROME_UA)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use ""
                val arr = JSONObject(resp.body?.string() ?: return@use "").optJSONArray("results") ?: return@use ""
                arr.optJSONObject(0)?.optString("artworkUrl100")?.replace("100x100bb", "600x600bb").orEmpty()
            }
        }.getOrDefault("")
    }

    // =========================================================================
    // PLAYLIST TRACKS LOADER FOR WORKOUT SOURCES (WRK_DZ_*, WRK_RSS_*, WRK_CUR_*)
    // =========================================================================
    suspend fun fetchWorkoutPlaylistTracks(
        playlistId: String,
        fallbackCoverUrl: String = "",
        fallbackArtist: String = "",
        ytSearchTrack: suspend (String, Int) -> List<Track>
    ): List<Track> = withContext(Dispatchers.IO) {
        when {
            playlistId.startsWith(PREFIX_DEEZER_PL) -> {
                val numericId = playlistId.removePrefix(PREFIX_DEEZER_PL)
                val meta = deezerPlaylistRegistry[playlistId]
                val dzTracks = fetchDeezerTracksByNumericId(numericId, maxItems = 22)
                if (dzTracks.isEmpty()) return@withContext emptyList()

                val resolved = mutableListOf<Track>()
                for (chunk in dzTracks.chunked(5)) {
                    val batch = coroutineScope {
                        chunk.map { dz ->
                            async {
                                val hit = runCatching { ytSearchTrack("${dz.artist} ${dz.title}", 3) }
                                    .getOrDefault(emptyList())
                                    .firstOrNull { !it.isPodcastOrAudiobook && isCleanWorkoutText(it.title, it.artist) }
                                hit?.copy(
                                    artworkUrl = hit.artworkUrl.ifBlank { dz.artworkUrl.ifBlank { fallbackCoverUrl } }
                                )?.also { trk ->
                                    registerWorkoutTrack(
                                        track = trk,
                                        bpm = dz.bpm,
                                        sourceBadge = "Deezer Workout",
                                        energyZoneHe = meta?.zoneHe ?: "אימון כושר",
                                        energyZoneEn = meta?.zoneEn ?: "Workout"
                                    )
                                }
                            }
                        }.awaitAll().filterNotNull()
                    }
                    resolved.addAll(batch)
                }
                resolved.distinctBy { it.id }
            }

            playlistId.startsWith(PREFIX_RSS_PL) -> {
                val feedInfo = rssFeedRegistry[playlistId] ?: return@withContext emptyList()
                fetchRssWorkoutMixTracks(feedInfo, fallbackCoverUrl, fallbackArtist, maxEpisodes = 20)
            }

            playlistId.startsWith(PREFIX_CURATED_PL) -> {
                val def = curatedMixDefs.firstOrNull { it.id == playlistId } ?: return@withContext emptyList()
                val resolved = coroutineScope {
                    def.queries.map { q ->
                        async {
                            val hit = runCatching { ytSearchTrack(q, 3) }
                                .getOrDefault(emptyList())
                                .firstOrNull { !it.isPodcastOrAudiobook && isCleanWorkoutText(it.title, it.artist) }
                            hit?.also { trk ->
                                registerWorkoutTrack(
                                    track = trk,
                                    bpm = def.targetBpm,
                                    sourceBadge = "OmniBeat Gym",
                                    energyZoneHe = def.zoneHe,
                                    energyZoneEn = def.zoneEn
                                )
                            }
                        }
                    }.awaitAll().filterNotNull()
                }
                resolved.distinctBy { it.id }
            }

            else -> emptyList()
        }
    }

    private fun fetchRssWorkoutMixTracks(
        info: RssMixFeedInfo,
        fallbackCoverUrl: String,
        fallbackArtist: String,
        maxEpisodes: Int
    ): List<Track> {
        return runCatching {
            val req = Request.Builder().url(info.feedUrl).header("User-Agent", CHROME_UA).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val xml = resp.body?.string().orEmpty()
                val itemRegex = Regex("<item\\b[^>]*>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                val matches = itemRegex.findAll(xml).take(maxEpisodes).toList()
                buildList {
                    for (m in matches) {
                        val body = m.groupValues[1]
                        val audioUrl = Regex("<enclosure[^>]+url=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                            .find(body)?.groupValues?.get(1)?.replace("&amp;", "&")?.trim().orEmpty()
                        if (audioUrl.isBlank()) continue

                        val rawTitle = Regex("<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?<\\/title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                            .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
                            .replace(Regex("<[^>]+>"), "").trim()
                        if (rawTitle.isBlank()) continue

                        val durRaw = Regex("<itunes:duration>(.*?)</itunes:duration>", RegexOption.IGNORE_CASE)
                            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                        val durMs = parseDurationMs(durRaw)
                        val epImg = Regex("<itunes:image[^>]+href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                            .ifBlank { info.artworkUrl.ifBlank { fallbackCoverUrl } }

                        val id = "$PREFIX_DIRECT_TRACK${kotlin.math.abs(audioUrl.hashCode())}_${kotlin.math.abs(rawTitle.hashCode())}"
                        val bpm = extractBpmFromText(rawTitle) ?: 145
                        val trk = Track(
                            id = id,
                            title = rawTitle,
                            artist = info.artist.ifBlank { fallbackArtist.ifBlank { "Podrunner" } },
                            album = info.title,
                            durationMs = durMs,
                            artworkUrl = epImg,
                            source = StreamSource.YOUTUBE,
                            isPodcast = false
                        )
                        registerWorkoutTrack(
                            track = trk,
                            bpm = bpm,
                            sourceBadge = "${info.title.take(16)} • $bpm BPM",
                            energyZoneHe = "מיקס $bpm BPM",
                            energyZoneEn = "$bpm BPM Mix",
                            directAudioUrl = audioUrl,
                            fallbackSearchQuery = "${info.artist} $rawTitle workout mix"
                        )
                        add(trk)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parseDurationMs(raw: String): Long {
        if (raw.isBlank()) return 0L
        raw.toLongOrNull()?.let { return it * 1000L }
        val parts = raw.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            3 -> ((parts[0] * 3600L) + (parts[1] * 60L) + parts[2]) * 1000L
            2 -> ((parts[0] * 60L) + parts[1]) * 1000L
            else -> 0L
        }
    }

    // =========================================================================
    // DIRECT RSS WORKOUT MIX STREAM RESOLVER + OFFLINE DOWNLOADER
    // =========================================================================
    suspend fun resolveDirectWorkoutStreamSuspend(
        track: Track,
        attemptIndex: Int,
        ytAudioFallback: suspend (String) -> ResolvedStreams?
    ): ResolvedStreams? = withContext(Dispatchers.IO) {
        if (attemptIndex == 0) {
            resolvedDirectStreamCache[track.id]
                ?.takeIf { (System.currentTimeMillis() - it.second) < 25L * 60_000L }
                ?.first
                ?.let { return@withContext it }
        }
        val meta = trackMetaMap[track.id]
        val rawUrl = meta?.directAudioUrl.orEmpty()
        if (attemptIndex <= 1 && rawUrl.startsWith("http")) {
            val unwrapped = runCatching {
                val req = Request.Builder()
                    .url(rawUrl)
                    .header("User-Agent", CHROME_UA)
                    .header("Range", "bytes=0-1")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful || resp.code == 206) resp.request.url.toString() else rawUrl
                }
            }.getOrDefault(rawUrl)
            val resolved = ResolvedStreams(
                audioUrl = unwrapped,
                isLossless = false,
                isOffline = false,
                codecLabel = "WORKOUT MIX"
            )
            resolvedDirectStreamCache[track.id] = resolved to System.currentTimeMillis()
            return@withContext resolved
        }

        val fbQuery = meta?.fallbackSearchQuery?.ifBlank { "${track.artist} ${track.title}" } ?: track.title
        runCatching { ytAudioFallback(fbQuery) }.getOrNull()
    }

    suspend fun downloadDirectWorkoutAudio(
        track: Track,
        targetFile: File,
        onProgress: (Int) -> Unit
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val rawUrl = trackMetaMap[track.id]?.directAudioUrl.orEmpty()
        if (!rawUrl.startsWith("http")) return@withContext false to "לא נמצא קישור ישיר להורדת המיקס"
        val tmp = File(targetFile.parentFile, "${targetFile.name}.part")
        try {
            onProgress(2)
            val req = Request.Builder().url(rawUrl).header("User-Agent", CHROME_UA).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext false to "שגיאת שרת (${resp.code})"
                val body = resp.body ?: return@withContext false to "תגובה ריקה"
                val total = body.contentLength()
                var downloaded = 0L
                var lastPct = 2
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val r = input.read(buf)
                            if (r <= 0) break
                            out.write(buf, 0, r)
                            downloaded += r
                            if (total > 0L) {
                                val pct = ((downloaded * 98L) / total).toInt().coerceIn(2, 99)
                                if (pct >= lastPct + 2) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (downloaded < 16_384L) {
                    tmp.delete()
                    return@withContext false to "קובץ השמע קטן מדי"
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tmp.renameTo(targetFile)) {
                    tmp.copyTo(targetFile, overwrite = true)
                    tmp.delete()
                }
                onProgress(100)
                true to "המיקס נשמר לאופליין!"
            }
        } catch (ex: Throwable) {
            runCatching { tmp.delete() }
            false to (ex.message?.take(60) ?: "שגיאה בהורדה")
        }
    }
}
