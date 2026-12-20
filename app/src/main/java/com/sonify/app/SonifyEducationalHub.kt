package com.sonify.app

import android.util.Xml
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
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileOutputStream
import java.io.StringReader
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// =========================================================================
// SONIFY EDUCATIONAL HUB (Dedicated Standalone Engine for "לימודי / Educational")
// • Fixes unrelated music/kids/news/low-view clutter via strict educational gatekeeping
// • Streams directly from verified professional educational sources (ZERO API keys!):
//   1. Apple Podcasts / iTunes Educational Directory + Live RSS XML MP3/M4A Feeds
//      (עושים היסטוריה, התשובה, חיות כיס, המעבדה, מדע גדול בקטנה, גיקונומי,
//       TED Talks Daily, Science Vs, Stuff You Should Know, Ologies, BBC 6-Min English, Radiolab)
//   2. Internet Archive Academic Lectures & University OpenCourseWare
//      (MIT OpenCourseWare, Stanford, Yale, Physics, CS, History, Philosophy — direct MP3)
//   3. LibriVox Educational Non-Fiction & Science/History/Philosophy Audiobooks (direct RSS MP3)
//   4. Strictly filtered YouTube Educational Lectures (OpenU, Davidson, Khan, Veritasium, Kurzgesagt)
// =========================================================================

object SonifyEducationalHub {

    private const val EDU_UA = "SonifyEducationalPlayer/1.0 (Android; Educational Audio)"

    private const val PREFIX_RSS_PLAYLIST = "EDU_RSS_"
    private const val PREFIX_IA_PLAYLIST = "EDU_IA_"
    private const val PREFIX_LV_PLAYLIST = "EDU_LV_"
    private const val PREFIX_YT_PLAYLIST = "EDU_YT_"
    private const val PREFIX_EDU_TRACK = "edu_"

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS)
            .readTimeout(11, TimeUnit.SECONDS)
            .callTimeout(14, TimeUnit.SECONDS)
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .followRedirects(true)
            .build()
    }

    private data class EduShowMeta(
        val playlistId: String,
        val title: String,
        val author: String,
        val artworkUrl: String,
        val feedOrResourceUrl: String,
        val sourceBadge: String,
        val isAudiobook: Boolean = false,
        val ytQuery: String = ""
    )

    private data class EduSubCategorySpec(
        val key: String,
        val labelHe: String,
        val labelEn: String,
        val hebrewPodcastSeeds: List<String>,
        val globalPodcastSeeds: List<String>,
        val itunesTermHe: String,
        val itunesTermEn: String,
        val archiveLucene: String,
        val librivoxGenre: String,
        val ytLectureQueryHe: String,
        val ytLectureQueryEn: String
    )

    private val showRegistry = ConcurrentHashMap<String, EduShowMeta>()
    private val directTrackStreamUrls = ConcurrentHashMap<String, Pair<String, String>>()
    private val rssEpisodesCache = ConcurrentHashMap<String, Pair<List<Track>, Long>>()

    private val subCategories: List<EduSubCategorySpec> = listOf(
        EduSubCategorySpec(
            key = "edu_science",
            labelHe = "מדע וטכנולוגיה",
            labelEn = "Science & Tech",
            hebrewPodcastSeeds = listOf("מדע גדול בקטנה", "המעבדה כאן", "עושים טכנולוגיה", "גיקונומי"),
            globalPodcastSeeds = listOf("Science Vs", "Ologies with Alie Ward", "Radiolab", "Huberman Lab"),
            itunesTermHe = "מדע טכנולוגיה",
            itunesTermEn = "science physics technology education",
            archiveLucene = "mediatype:audio AND (MIT OpenCourseWare OR physics lecture OR computer science lecture OR astronomy lecture)",
            librivoxGenre = "Science",
            ytLectureQueryHe = "מכון דוידסון מדע הרצאה",
            ytLectureQueryEn = "MIT OpenCourseWare Veritasium Kurzgesagt science lecture"
        ),
        EduSubCategorySpec(
            key = "edu_history",
            labelHe = "היסטוריה ותרבות",
            labelEn = "History & Culture",
            hebrewPodcastSeeds = listOf("עושים היסטוריה", "התשובה דורון פישלר", "קטעים בהיסטוריה", "היסטוריה גדולה בקטנה"),
            globalPodcastSeeds = listOf("Dan Carlin Hardcore History", "Throughline NPR", "You're Dead To Me BBC", "Stuff You Missed in History Class"),
            itunesTermHe = "היסטוריה",
            itunesTermEn = "world history documentary education",
            archiveLucene = "mediatype:audio AND (history lecture OR Yale Courses history OR ancient history lecture)",
            librivoxGenre = "History",
            ytLectureQueryHe = "עושים היסטוריה הרצאה אקדמית",
            ytLectureQueryEn = "Yale Open Courses CrashCourse world history lecture"
        ),
        EduSubCategorySpec(
            key = "edu_academic",
            labelHe = "הרצאות אקדמיות",
            labelEn = "Academic Courses",
            hebrewPodcastSeeds = listOf("האוניברסיטה המשודרת", "המעבדה כאן", "כאן הסכתים המנגנון", "שעה היסטורית"),
            globalPodcastSeeds = listOf("TED Talks Daily", "In Our Time BBC", "Sean Carroll Mindscape", "Lex Fridman Podcast"),
            itunesTermHe = "האוניברסיטה המשודרת",
            itunesTermEn = "university lecture course education",
            archiveLucene = "mediatype:audio AND (OpenCourseWare OR Stanford lecture OR Harvard lecture OR Yale lecture)",
            librivoxGenre = "Philosophy",
            ytLectureQueryHe = "האוניברסיטה הפתוחה הרצאה",
            ytLectureQueryEn = "MIT Stanford Harvard full university lecture"
        ),
        EduSubCategorySpec(
            key = "edu_mind_econ",
            labelHe = "כלכלה ופסיכולוגיה",
            labelEn = "Economy & Mind",
            hebrewPodcastSeeds = listOf("חיות כיס", "עושים פסיכולוגיה", "חושבים טוב יהודית כץ", "מחוץ לקופסה"),
            globalPodcastSeeds = listOf("Freakonomics Radio", "Hidden Brain", "Planet Money NPR", "The Happiness Lab"),
            itunesTermHe = "כלכלה פסיכולוגיה",
            itunesTermEn = "economics psychology cognitive science",
            archiveLucene = "mediatype:audio AND (economics lecture OR psychology lecture OR behavioral science)",
            librivoxGenre = "Psychology",
            ytLectureQueryHe = "חיות כיס פסיכולוגיה הרצאה",
            ytLectureQueryEn = "Stanford psychology economics lecture explained"
        ),
        EduSubCategorySpec(
            key = "edu_study_lang",
            labelHe = "לימודים ושפות",
            labelEn = "Study & Languages",
            hebrewPodcastSeeds = listOf("התשובה דורון פישלר", "לדעת יותר", "איך עושים את זה"),
            globalPodcastSeeds = listOf("6 Minute English BBC", "All Ears English", "Stuff You Should Know", "The English We Speak BBC"),
            itunesTermHe = "לימוד אנגלית",
            itunesTermEn = "learn english math study education",
            archiveLucene = "mediatype:audio AND (mathematics lecture OR calculus lecture OR English learning lesson)",
            librivoxGenre = "Education",
            ytLectureQueryHe = "הסבר מתמטיקה פיזיקה בגרות",
            ytLectureQueryEn = "Khan Academy 3Blue1Brown BBC Learning English lesson"
        ),
        EduSubCategorySpec(
            key = "edu_books",
            labelHe = "ספרי עיון והשכלה",
            labelEn = "Educational Books",
            hebrewPodcastSeeds = listOf("מה שכרוך כאן", "עושים תנך", "עושים היסטוריה"),
            globalPodcastSeeds = listOf("Philosophize This", "Literature and History", "The History of Philosophy"),
            itunesTermHe = "ספרים תרבות היסטוריה",
            itunesTermEn = "philosophy science books education",
            archiveLucene = "mediatype:audio AND (collection:librivoxaudio) AND (science OR history OR philosophy OR biography)",
            librivoxGenre = "Non-fiction",
            ytLectureQueryHe = "סיכום ספר עיון מדע פילוסופיה",
            ytLectureQueryEn = "science philosophy history non fiction audiobook"
        )
    )

    private val bannedJunkTerms = listOf(
        "מקהלת", "מלכות", "זאנוויל", "ויינברגר", "כפרות", "יום כיפור", "ראש השנה",
        "שנה טובה", "שבת קודש", "לכבוד שבת", "שמע ישראל", "shema", "yemenite",
        "ילדים שרים", "שירי ילדים", "חומר לימודי", "מדריך טיולים", "טיולים בחו",
        "קליפ רשמי", "official video", "official music", "official audio", "music video",
        "lyrics", "lyric video", "karaoke", "קריוקי", "מחרוזת", "רמיקס", "remix",
        "פלייבק", "אקורדים", "קאבר", "cover", "זמר", "אלבום חדש", "להיטים",
        "טראמפ", "trump", "נתניהו", "ביבי", "חדשות 12", "חדשות 13", "חדשות 14",
        "breaking news", "prank", "tik tok", "tiktok", "shorts", "#shorts",
        "funny fail", "gaming montage", "fortnite", "minecraft", "roblox", "gacha",
        "lofi hip hop", "chill beats", "study music", "relaxing music", "מוזיקה ללימודים",
        "מוזיקה לריכוז", "background music", "sleep music"
    )

    private val verifiedEduSignals = listOf(
        "היסטוריה", "מדע", "פיזיקה", "כימיה", "ביולוגיה", "מתמטיקה", "פסיכולוגיה",
        "כלכלה", "פילוסופיה", "טכנולוגיה", "אסטרונומיה", "רפואה", "הרצאה", "קורס",
        "אוניברסיט", "מכון דוידסון", "כאן הסכתים", "המעבדה", "חיות כיס", "התשובה",
        "עושים היסטוריה", "עושים טכנולוגיה", "עושים פסיכולוגיה", "גיקונומי", "בגרות",
        "שיעור", "הסבר", "מחקר", "אקדמ", "תאוריה", "איך עובד", "למה",
        "science", "history", "physics", "biology", "chemistry", "math", "calculus",
        "algebra", "psychology", "economics", "philosophy", "astronomy", "lecture",
        "course", "university", "mit", "stanford", "harvard", "yale", "oxford",
        "khan academy", "ted", "kurzgesagt", "veritasium", "3blue1brown", "crashcourse",
        "bbc", "radiolab", "ologies", "freakonomics", "huberman", "explained",
        "documentary", "educational", "learning", "lesson", "english"
    )

    fun isEducationalCategory(category: BrowseCategory): Boolean {
        return category.title.trim() == "לימודי" ||
            category.titleEn.equals("Educational", ignoreCase = true)
    }

    fun isEducationalPlaylistId(playlistId: String): Boolean {
        return playlistId.startsWith(PREFIX_RSS_PLAYLIST) ||
            playlistId.startsWith(PREFIX_IA_PLAYLIST) ||
            playlistId.startsWith(PREFIX_LV_PLAYLIST) ||
            playlistId.startsWith(PREFIX_YT_PLAYLIST)
    }

    fun isDirectEducationalTrack(track: Track): Boolean {
        return track.id.startsWith(PREFIX_EDU_TRACK) || directTrackStreamUrls.containsKey(track.id)
    }

    fun resolveDirectEducationalStream(track: Track): ResolvedStreams? {
        directTrackStreamUrls[track.id]?.let { (url, label) ->
            if (url.startsWith("http")) {
                return ResolvedStreams(
                    audioUrl = url,
                    userAgent = EDU_UA,
                    codecLabel = label
                )
            }
        }
        if (track.id.startsWith(PREFIX_EDU_TRACK) && !track.localUri.isNullOrBlank() && track.localUri.startsWith("http")) {
            val label = when {
                track.id.startsWith("edu_rss_") -> "Podcast RSS Audio"
                track.id.startsWith("edu_ia_") -> "Academic Lecture MP3"
                track.id.startsWith("edu_lv_") -> "LibriVox Audiobook MP3"
                else -> "Educational Audio"
            }
            return ResolvedStreams(
                audioUrl = track.localUri,
                userAgent = EDU_UA,
                codecLabel = label
            )
        }
        return null
    }

    suspend fun downloadDirectEducationalAudio(
        track: Track,
        targetFile: File,
        onProgress: (Int) -> Unit = {}
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val stream = resolveDirectEducationalStream(track)
            ?: return@withContext false to "לא נמצא קישור אודיו ישיר לתוכן הלימודי"
        val req = Request.Builder()
            .url(stream.audioUrl)
            .header("User-Agent", EDU_UA)
            .build()
        runCatching {
            targetFile.parentFile?.mkdirs()
            val tmp = File(targetFile.parentFile, "${targetFile.name}.part")
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use false to "HTTP ${resp.code}"
                val body = resp.body ?: return@use false to "Empty response"
                val total = body.contentLength()
                var copied = 0L
                var lastPct = -1
                body.byteStream().use { inp ->
                    FileOutputStream(tmp).use { out ->
                        val buf = ByteArray(16_384)
                        while (true) {
                            val r = inp.read(buf)
                            if (r < 0) break
                            out.write(buf, 0, r)
                            copied += r
                            if (total > 0L) {
                                val pct = ((copied * 100L) / total).toInt().coerceIn(1, 99)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                }
                if (tmp.exists() && tmp.length() > 8_192L) {
                    if (targetFile.exists()) targetFile.delete()
                    if (!tmp.renameTo(targetFile)) {
                        tmp.copyTo(targetFile, overwrite = true)
                        tmp.delete()
                    }
                    onProgress(100)
                    true to stream.codecLabel
                } else {
                    tmp.delete()
                    false to "קובץ האודיו שהורד ריק"
                }
            }
        }.getOrElse { ex ->
            false to (ex.message ?: "שגיאה בהורדת תוכן לימודי")
        }
    }

    fun buildEducationalSubFilters(category: BrowseCategory) =
        CategoryHubBlueprints.specFor(category).subFilters.let { existing ->
            val template = existing.firstOrNull() ?: return@let existing
            subCategories.map { sub ->
                template.copy(
                    labelHe = sub.labelHe,
                    labelEn = sub.labelEn,
                    query = sub.key
                )
            }
        }

    fun isStrictlyEducationalTrack(track: Track): Boolean {
        val combined = "${track.title} ${track.artist} ${track.album}".lowercase(Locale.ROOT)
        if (bannedJunkTerms.any { combined.contains(it) }) return false
        if (track.durationMs in 1L..210_000L && !combined.contains("ted") && !combined.contains("khan") && !combined.contains("הסבר")) {
            return false
        }
        return verifiedEduSignals.any { combined.contains(it) }
    }

    fun isStrictlyEducationalPlaylist(rp: RemotePlaylist): Boolean {
        val combined = "${rp.title} ${rp.subtitle}".lowercase(Locale.ROOT)
        if (bannedJunkTerms.any { combined.contains(it) }) return false
        val lowViewMatch = Regex("""\b(\d{1,3})\s*(?:צפיות|views)\b""").find(combined)
        if (lowViewMatch != null && !combined.contains("k") && !combined.contains("m") && !combined.contains("אלף")) {
            return false
        }
        return verifiedEduSignals.any { combined.contains(it) }
    }

    suspend fun loadEducationalHub(
        category: BrowseCategory,
        subFilterIndex: Int,
        settings: AppSettings,
        ytSearchFallback: suspend (String, Int) -> List<Track>
    ): CategoryHubState = withContext(Dispatchers.IO) {
        val isEn = settings.language == AppLanguage.ENGLISH
        val eduFilters = buildEducationalSubFilters(category)

        if (settings.offlineMode) {
            return@withContext CategoryHubState(
                category = category,
                layout = CategoryHubLayout.GRID_SHOWS,
                subFilters = eduFilters,
                selectedSubFilterIndex = subFilterIndex,
                isLoading = false
            )
        }

        val activeSub = subCategories.getOrNull(subFilterIndex)

        val bundle = coroutineScope {
            val hePodJob = async {
                val seeds = activeSub?.hebrewPodcastSeeds ?: listOf(
                    "עושים היסטוריה",
                    "התשובה דורון פישלר",
                    "חיות כיס",
                    "המעבדה כאן",
                    "מדע גדול בקטנה",
                    "גיקונומי",
                    "עושים טכנולוגיה",
                    "עושים פסיכולוגיה",
                    "קטעים בהיסטוריה"
                )
                val extraTerm = activeSub?.itunesTermHe ?: "מדע היסטוריה"
                fetchItunesEducationalShows(seeds, extraTerm, country = "IL", requireHebrew = true, limitTotal = 12)
            }

            val globalPodJob = async {
                val seeds = activeSub?.globalPodcastSeeds ?: listOf(
                    "TED Talks Daily",
                    "Stuff You Should Know",
                    "Science Vs",
                    "Ologies with Alie Ward",
                    "Radiolab",
                    "6 Minute English BBC",
                    "Huberman Lab",
                    "Freakonomics Radio"
                )
                val extraTerm = activeSub?.itunesTermEn ?: "science history education"
                fetchItunesEducationalShows(seeds, extraTerm, country = "US", requireHebrew = false, limitTotal = 10)
            }

            val archiveJob = async {
                val lucene = activeSub?.archiveLucene
                    ?: "mediatype:audio AND (MIT OpenCourseWare OR Stanford lecture OR Yale lecture OR physics lecture OR history lecture)"
                fetchInternetArchiveCourses(lucene, maxShows = 8)
            }

            val librivoxJob = async {
                val genre = activeSub?.librivoxGenre ?: "Science"
                fetchLibriVoxEducationalBooks(genre, maxBooks = 8)
            }

            val ytJob = async {
                val q = if (isEn) {
                    activeSub?.ytLectureQueryEn ?: "MIT OpenCourseWare TED-Ed Veritasium Kurzgesagt science lecture"
                } else {
                    activeSub?.ytLectureQueryHe ?: "האוניברסיטה הפתוחה מכון דוידסון עושים היסטוריה הרצאה"
                }
                runCatching { ytSearchFallback(q, 14) }
                    .getOrDefault(emptyList())
                    .filter { isStrictlyEducationalTrack(it) }
                    .map { it.copy(isPodcast = true) }
                    .take(8)
            }

            EduFetchBundle(
                hePodcasts = hePodJob.await(),
                globalPodcasts = globalPodJob.await(),
                archiveCourses = archiveJob.await(),
                librivoxBooks = librivoxJob.await(),
                ytLectures = ytJob.await()
            )
        }

        val featuredEpisodes = coroutineScope {
            val topShows = (if (isEn) bundle.globalPodcasts.take(2) + bundle.hePodcasts.take(1)
            else bundle.hePodcasts.take(3) + bundle.globalPodcasts.take(1))
                .distinctBy { it.playlistId }
                .take(3)
            val rssJobs = topShows.map { show -> async { fetchRssFeedEpisodes(show, maxEpisodes = 5) } }
            val iaJob = async {
                bundle.archiveCourses.firstOrNull()?.let { fetchInternetArchiveCourseTracks(it, maxTracks = 4) } ?: emptyList()
            }
            (rssJobs.awaitAll().flatten() + iaJob.await()).distinctBy { it.id }
        }

        val primaryGrid = when {
            activeSub?.key == "edu_academic" -> (bundle.archiveCourses + bundle.hePodcasts + bundle.globalPodcasts)
            activeSub?.key == "edu_books" -> (bundle.librivoxBooks + bundle.hePodcasts + bundle.globalPodcasts)
            isEn -> (bundle.globalPodcasts + bundle.archiveCourses + bundle.librivoxBooks)
            else -> (bundle.hePodcasts + bundle.globalPodcasts.take(4) + bundle.archiveCourses.take(3))
        }.distinctBy { it.playlistId }.take(12).map { it.toRemotePlaylist() }

        val shelves = mutableListOf<CategoryHubShelfData>()
        if (bundle.hePodcasts.isNotEmpty() && (!isEn || activeSub == null)) {
            shelves.add(
                CategoryHubShelfData(
                    id = "edu_shelf_il_$subFilterIndex",
                    title = if (isEn) "Israeli Educational Podcasts (Direct RSS)" else "פודקאסטים לימודיים מובילים בישראל (RSS)",
                    remotePlaylists = bundle.hePodcasts.map { it.toRemotePlaylist() }
                )
            )
        }
        if (bundle.archiveCourses.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "edu_shelf_archive_$subFilterIndex",
                    title = if (isEn) "University Lectures & OpenCourseWare (Archive.org)" else "הרצאות אקדמיות ואוניברסיטאות (MIT / Archive.org)",
                    remotePlaylists = bundle.archiveCourses.map { it.toRemotePlaylist() }
                )
            )
        }
        if (bundle.globalPodcasts.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "edu_shelf_global_$subFilterIndex",
                    title = if (isEn) "Top Global Knowledge Shows (TED / BBC / Science)" else "מדע, היסטוריה וידע מהעולם (TED / BBC / Science)",
                    remotePlaylists = bundle.globalPodcasts.map { it.toRemotePlaylist() }
                )
            )
        }
        if (bundle.librivoxBooks.isNotEmpty()) {
            shelves.add(
                CategoryHubShelfData(
                    id = "edu_shelf_librivox_$subFilterIndex",
                    title = if (isEn) "Free Educational Audiobooks (LibriVox)" else "ספרי עיון, מדע ופילוסופיה חינמיים (LibriVox)",
                    remotePlaylists = bundle.librivoxBooks.map { it.toRemotePlaylist() }
                )
            )
        }

        val topTracks = (featuredEpisodes + bundle.ytLectures)
            .distinctBy { it.id }
            .take(20)

        val heroArt = primaryGrid.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: shelves.firstOrNull()?.remotePlaylists?.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: topTracks.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
            ?: ""

        CategoryHubState(
            category = category,
            layout = CategoryHubLayout.GRID_SHOWS,
            subFilters = eduFilters,
            selectedSubFilterIndex = subFilterIndex,
            heroArtworkUrl = heroArt,
            shelves = shelves,
            gridShows = primaryGrid,
            topTracks = topTracks,
            isLoading = false
        )
    }

    suspend fun fetchEducationalPlaylistTracks(
        playlistId: String,
        fallbackCoverUrl: String = "",
        fallbackArtist: String = "",
        ytSearchFallback: suspend (String, Int) -> List<Track>
    ): List<Track> = withContext(Dispatchers.IO) {
        val meta = showRegistry[playlistId]
        when {
            playlistId.startsWith(PREFIX_RSS_PLAYLIST) -> {
                if (meta != null) {
                    val eps = fetchRssFeedEpisodes(meta, maxEpisodes = 40)
                    if (eps.isNotEmpty()) return@withContext eps
                    val fallbackQ = "${meta.title} ${meta.author} פודקאסט".trim()
                    return@withContext runCatching { ytSearchFallback(fallbackQ, 18) }
                        .getOrDefault(emptyList())
                        .filter { isStrictlyEducationalTrack(it) }
                        .map { it.copy(isPodcast = true) }
                }
                emptyList()
            }

            playlistId.startsWith(PREFIX_IA_PLAYLIST) -> {
                val identifier = playlistId.removePrefix(PREFIX_IA_PLAYLIST)
                val effMeta = meta ?: EduShowMeta(
                    playlistId = playlistId,
                    title = fallbackArtist.ifBlank { identifier },
                    author = "Internet Archive",
                    artworkUrl = fallbackCoverUrl.ifBlank { "https://archive.org/services/img/$identifier" },
                    feedOrResourceUrl = identifier,
                    sourceBadge = "Archive.org"
                )
                fetchInternetArchiveCourseTracks(effMeta, maxTracks = 45)
            }

            playlistId.startsWith(PREFIX_LV_PLAYLIST) -> {
                if (meta != null) {
                    val chapters = fetchRssFeedEpisodes(meta, maxEpisodes = 50)
                    if (chapters.isNotEmpty()) return@withContext chapters
                }
                emptyList()
            }

            playlistId.startsWith(PREFIX_YT_PLAYLIST) -> {
                val q = meta?.ytQuery?.takeIf { it.isNotBlank() } ?: fallbackArtist.ifBlank { "הרצאה מדעית" }
                runCatching { ytSearchFallback(q, 24) }
                    .getOrDefault(emptyList())
                    .filter { isStrictlyEducationalTrack(it) }
                    .map { it.copy(isPodcast = true) }
            }

            else -> emptyList()
        }
    }

    private suspend fun fetchItunesEducationalShows(
        seedNames: List<String>,
        extraTerm: String,
        country: String,
        requireHebrew: Boolean,
        limitTotal: Int
    ): List<EduShowMeta> = coroutineScope {
        val seedJobs = seedNames.take(6).map { name ->
            async { queryItunesPodcasts(term = name, country = country, limit = 2, requireEduGenre = false) }
        }
        val genreJob = async {
            queryItunesPodcasts(term = extraTerm, country = country, limit = 10, requireEduGenre = true)
        }
        val combined = (seedJobs.awaitAll().flatten() + genreJob.await())
            .distinctBy { it.feedOrResourceUrl.lowercase(Locale.ROOT) }
            .filter { show ->
                val txt = "${show.title} ${show.author}".lowercase(Locale.ROOT)
                val notBanned = bannedJunkTerms.none { txt.contains(it) }
                val langOk = !requireHebrew || show.title.any { it in '\u0590'..'\u05FF' } || show.author.any { it in '\u0590'..'\u05FF' }
                notBanned && langOk && show.feedOrResourceUrl.startsWith("http")
            }
            .take(limitTotal)

        combined.forEach { showRegistry[it.playlistId] = it }
        combined
    }

    private fun queryItunesPodcasts(
        term: String,
        country: String,
        limit: Int,
        requireEduGenre: Boolean
    ): List<EduShowMeta> {
        val enc = URLEncoder.encode(term.trim(), "UTF-8")
        val genreParam = if (requireEduGenre) "&genreId=1304" else ""
        val url = "https://itunes.apple.com/search?term=$enc&media=podcast&entity=podcast&country=$country&limit=$limit$genreParam"
        val body = httpGetString(url) ?: return emptyList()
        val arr = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return emptyList()

        val allowedGenreHints = setOf(
            "education", "science", "history", "technology", "business", "society & culture",
            "language learning", "courses", "how to", "self-improvement", "philosophy", "documentary",
            "natural sciences", "physics", "social sciences", "health & fitness", "books"
        )

        val out = mutableListOf<EduShowMeta>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val feedUrl = obj.optString("feedUrl").trim()
            if (!feedUrl.startsWith("http")) continue
            val title = obj.optString("collectionName").ifBlank { obj.optString("trackName") }.trim()
            if (title.isBlank()) continue
            val author = obj.optString("artistName").trim().ifBlank { "Educational Podcast" }
            val art = obj.optString("artworkUrl600").ifBlank { obj.optString("artworkUrl100") }.trim()
            val primaryGenre = obj.optString("primaryGenreName").lowercase(Locale.ROOT)
            val genresArr = obj.optJSONArray("genres")
            val allGenres = buildString {
                append(primaryGenre).append(' ')
                if (genresArr != null) {
                    for (g in 0 until genresArr.length()) append(genresArr.optString(g).lowercase(Locale.ROOT)).append(' ')
                }
            }
            if (primaryGenre == "music" || primaryGenre == "true crime" || primaryGenre == "sports") continue
            if (requireEduGenre && allowedGenreHints.none { allGenres.contains(it) }) continue

            val idHash = feedUrl.hashCode().toUInt().toString(16)
            val pid = "${PREFIX_RSS_PLAYLIST}$idHash"
            val badge = obj.optString("primaryGenreName").ifBlank { "Podcast" }
            out.add(
                EduShowMeta(
                    playlistId = pid,
                    title = title,
                    author = author,
                    artworkUrl = art,
                    feedOrResourceUrl = feedUrl,
                    sourceBadge = badge
                )
            )
        }
        return out
    }

    private fun fetchRssFeedEpisodes(show: EduShowMeta, maxEpisodes: Int): List<Track> {
        val cacheKey = "${show.playlistId}_$maxEpisodes"
        rssEpisodesCache[cacheKey]?.let { (cached, ts) ->
            if ((System.currentTimeMillis() - ts) < 30L * 60_000L && cached.isNotEmpty()) return cached
        }
        val xml = httpGetString(show.feedOrResourceUrl) ?: return emptyList()
        val parsed = parseRssXmlEpisodes(xml, show, maxEpisodes)
        if (parsed.isNotEmpty()) {
            rssEpisodesCache[cacheKey] = parsed to System.currentTimeMillis()
        }
        return parsed
    }

    private fun parseRssXmlEpisodes(xml: String, show: EduShowMeta, maxEpisodes: Int): List<Track> {
        val out = mutableListOf<Track>()
        runCatching {
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(xml))

            var inItem = false
            var epTitle = ""
            var epAudioUrl = ""
            var epDurationMs = 0L
            var epImage = ""
            var eventType = parser.eventType

            while (eventType != XmlPullParser.END_DOCUMENT && out.size < maxEpisodes) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        val tag = parser.name.orEmpty().lowercase(Locale.ROOT)
                        when {
                            tag == "item" -> {
                                inItem = true
                                epTitle = ""
                                epAudioUrl = ""
                                epDurationMs = 0L
                                epImage = ""
                            }
                            inItem && tag == "title" -> {
                                epTitle = runCatching { parser.nextText() }.getOrDefault("").trim()
                            }
                            inItem && (tag == "enclosure" || tag == "media:content") -> {
                                val u = parser.getAttributeValue(null, "url").orEmpty().trim()
                                val type = parser.getAttributeValue(null, "type").orEmpty().lowercase(Locale.ROOT)
                                if (u.startsWith("http") && (type.isBlank() || type.startsWith("audio/") || u.contains(".mp3", true) || u.contains(".m4a", true) || u.contains(".ogg", true))) {
                                    epAudioUrl = u
                                }
                            }
                            inItem && (tag == "itunes:duration" || tag == "duration") -> {
                                val rawDur = runCatching { parser.nextText() }.getOrDefault("").trim()
                                epDurationMs = parseRssDurationMs(rawDur)
                            }
                            inItem && (tag == "itunes:image" || tag == "media:thumbnail") -> {
                                val href = parser.getAttributeValue(null, "href")
                                    ?: parser.getAttributeValue(null, "url")
                                if (!href.isNullOrBlank() && href.startsWith("http")) epImage = href.trim()
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name.equals("item", ignoreCase = true) && inItem) {
                            inItem = false
                            if (epTitle.isNotBlank() && epAudioUrl.startsWith("http")) {
                                val prefix = if (show.isAudiobook) "edu_lv_" else "edu_rss_"
                                val id = "${prefix}${epAudioUrl.hashCode().toUInt().toString(16)}"
                                val codecLbl = if (show.isAudiobook) "LibriVox MP3" else "RSS Podcast Audio"
                                directTrackStreamUrls[id] = epAudioUrl to codecLbl
                                out.add(
                                    Track(
                                        id = id,
                                        title = stripHtmlTags(epTitle),
                                        artist = show.title,
                                        album = show.author,
                                        artworkUrl = epImage.ifBlank { show.artworkUrl },
                                        durationMs = epDurationMs,
                                        source = StreamSource.YOUTUBE,
                                        localUri = epAudioUrl,
                                        isPodcast = !show.isAudiobook,
                                        isAudiobook = show.isAudiobook,
                                        isExplicit = false
                                    )
                                )
                            }
                        }
                    }
                }
                eventType = parser.next()
            }
        }
        return out.distinctBy { it.id }
    }

    private fun fetchInternetArchiveCourses(luceneQuery: String, maxShows: Int): List<EduShowMeta> {
        val enc = URLEncoder.encode(luceneQuery, "UTF-8")
        val url = "https://archive.org/advancedsearch.php?q=$enc&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=${maxShows + 4}&page=1&output=json"
        val body = httpGetString(url) ?: return emptyList()
        val docs = runCatching { JSONObject(body).optJSONObject("response")?.optJSONArray("docs") }.getOrNull() ?: return emptyList()

        val out = mutableListOf<EduShowMeta>()
        for (i in 0 until docs.length()) {
            val doc = docs.optJSONObject(i) ?: continue
            val identifier = doc.optString("identifier").trim()
            if (identifier.isBlank()) continue
            val title = doc.optString("title").trim().ifBlank { identifier }
            val creator = when (val c = doc.opt("creator")) {
                is JSONArray -> c.optString(0)
                is String -> c
                else -> "University Archive"
            }.ifBlank { "University Archive" }

            val combined = "$title $creator".lowercase(Locale.ROOT)
            if (bannedJunkTerms.any { combined.contains(it) }) continue

            val pid = "${PREFIX_IA_PLAYLIST}$identifier"
            val meta = EduShowMeta(
                playlistId = pid,
                title = title.take(64),
                author = creator.take(42),
                artworkUrl = "https://archive.org/services/img/${encodePathSeg(identifier)}",
                feedOrResourceUrl = identifier,
                sourceBadge = "Archive.org Academic"
            )
            showRegistry[pid] = meta
            out.add(meta)
            if (out.size >= maxShows) break
        }
        return out
    }

    private fun fetchInternetArchiveCourseTracks(show: EduShowMeta, maxTracks: Int): List<Track> {
        val identifier = show.feedOrResourceUrl.trim()
        if (identifier.isBlank()) return emptyList()
        val cacheKey = "${show.playlistId}_$maxTracks"
        rssEpisodesCache[cacheKey]?.let { (cached, ts) ->
            if ((System.currentTimeMillis() - ts) < 45L * 60_000L && cached.isNotEmpty()) return cached
        }

        val body = httpGetString("https://archive.org/metadata/${encodePathSeg(identifier)}") ?: return emptyList()
        val files = runCatching { JSONObject(body).optJSONArray("files") }.getOrNull() ?: return emptyList()
        val out = mutableListOf<Track>()

        for (i in 0 until files.length()) {
            val f = files.optJSONObject(i) ?: continue
            val name = f.optString("name").trim()
            val low = name.lowercase(Locale.ROOT)
            if (!low.endsWith(".mp3") && !low.endsWith(".ogg") && !low.endsWith(".m4a")) continue
            if (low.contains("_64kb.mp3") && files.length() > 12) continue
            val rawTitle = f.optString("title").trim().ifBlank {
                name.substringAfterLast("/").substringBeforeLast(".").replace("_", " ").replace("-", " ")
            }
            val lenSec = f.optString("length").toDoubleOrNull() ?: parseRssDurationMs(f.optString("length")) / 1000.0
            val durMs = (lenSec * 1000.0).toLong().coerceAtLeast(0L)
            val encodedPath = name.split("/").joinToString("/") { encodePathSeg(it) }
            val dlUrl = "https://archive.org/download/${encodePathSeg(identifier)}/$encodedPath"
            val tid = "edu_ia_${dlUrl.hashCode().toUInt().toString(16)}"
            directTrackStreamUrls[tid] = dlUrl to "Academic Lecture MP3"
            out.add(
                Track(
                    id = tid,
                    title = rawTitle.take(80),
                    artist = show.title,
                    album = show.author,
                    artworkUrl = show.artworkUrl,
                    durationMs = durMs,
                    source = StreamSource.YOUTUBE,
                    localUri = dlUrl,
                    isPodcast = true,
                    isAudiobook = false,
                    isExplicit = false
                )
            )
            if (out.size >= maxTracks) break
        }

        val distinct = out.distinctBy { it.id }
        if (distinct.isNotEmpty()) {
            rssEpisodesCache[cacheKey] = distinct to System.currentTimeMillis()
        }
        return distinct
    }

    private fun fetchLibriVoxEducationalBooks(genre: String, maxBooks: Int): List<EduShowMeta> {
        val enc = URLEncoder.encode(genre.trim(), "UTF-8")
        val url = "https://librivox.org/api/feed/audiobooks/?genre=$enc&format=json&limit=${maxBooks + 4}"
        val body = httpGetString(url) ?: return emptyList()
        val books = runCatching { JSONObject(body).optJSONArray("books") }.getOrNull() ?: return emptyList()

        val out = mutableListOf<EduShowMeta>()
        for (i in 0 until books.length()) {
            val b = books.optJSONObject(i) ?: continue
            val rssUrl = b.optString("url_rss").trim()
            if (!rssUrl.startsWith("http")) continue
            val title = b.optString("title").trim()
            if (title.isBlank()) continue
            val authorsArr = b.optJSONArray("authors")
            val author = if (authorsArr != null && authorsArr.length() > 0) {
                val a0 = authorsArr.optJSONObject(0)
                "${a0?.optString("first_name").orEmpty()} ${a0?.optString("last_name").orEmpty()}".trim()
            } else ""
            val archiveUrl = b.optString("url_iarchive").trim()
            val iaId = archiveUrl.substringAfter("/details/", "").substringBefore("/").substringBefore("?")
            val cover = if (iaId.isNotBlank()) "https://archive.org/services/img/${encodePathSeg(iaId)}" else ""
            val pid = "${PREFIX_LV_PLAYLIST}${rssUrl.hashCode().toUInt().toString(16)}"
            val meta = EduShowMeta(
                playlistId = pid,
                title = title.take(64),
                author = author.ifBlank { "LibriVox" },
                artworkUrl = cover,
                feedOrResourceUrl = rssUrl,
                sourceBadge = "LibriVox",
                isAudiobook = true
            )
            showRegistry[pid] = meta
            out.add(meta)
            if (out.size >= maxBooks) break
        }
        return out
    }

    private data class EduFetchBundle(
        val hePodcasts: List<EduShowMeta>,
        val globalPodcasts: List<EduShowMeta>,
        val archiveCourses: List<EduShowMeta>,
        val librivoxBooks: List<EduShowMeta>,
        val ytLectures: List<Track>
    )

    private fun EduShowMeta.toRemotePlaylist(): RemotePlaylist {
        val sub = listOf(author, sourceBadge).filter { it.isNotBlank() }.distinct().joinToString(" • ")
        return RemotePlaylist(
            id = playlistId,
            title = title,
            subtitle = sub.ifBlank { "לימודי" },
            artworkUrl = artworkUrl
        )
    }

    private fun encodePathSeg(raw: String): String =
        URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    private fun httpGetString(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", EDU_UA)
            .header("Accept", "application/json, application/rss+xml, application/xml, text/xml, */*")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun parseRssDurationMs(raw: String): Long {
        val s = raw.trim()
        if (s.isBlank()) return 0L
        s.toLongOrNull()?.let { return it * 1000L }
        val parts = s.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            else -> 0L
        }
    }

    private fun stripHtmlTags(raw: String): String {
        return raw.replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .trim()
    }
}
