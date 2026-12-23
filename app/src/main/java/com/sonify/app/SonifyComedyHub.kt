package com.sonify.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.charset.Charset
import java.util.Locale
import java.util.Random
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ComedyTrackMeta(
    val trackId: String,
    val sourceBadge: String = "Comedy",
    val comedyStyleHe: String = "סטנדאפ",
    val comedyStyleEn: String = "Stand-Up",
    val directAudioUrl: String = "",
    val fallbackSearchQuery: String = ""
)

data class ComedyComedianSpotlight(
    val id: String,
    val nameHe: String,
    val nameEn: String,
    val searchQuery: String,
    val tagHe: String,
    val tagEn: String,
    val accentHex: Long,
    val avatarUrl: String = ""
)

data class ComedyShowCard(
    val playlistId: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val sourceTag: String,
    val isDirectRss: Boolean = false
)

data class ComedyHubData(
    val subFilterIndex: Int = -1,
    val heroArtworkUrl: String = "",
    val spotlights: List<ComedyComedianSpotlight> = emptyList(),
    val israeliStandupShows: List<ComedyShowCard> = emptyList(),
    val comedyPodcastsRss: List<ComedyShowCard> = emptyList(),
    val globalClubShows: List<ComedyShowCard> = emptyList(),
    val archiveClassics: List<ComedyShowCard> = emptyList(),
    val featuredClips: List<Track> = emptyList()
)

data class ComedyStageJoke(
    val setupHe: String,
    val punchlineHe: String,
    val setupEn: String,
    val punchlineEn: String
)

data class ComedyLiveJoke(
    val id: String,
    val setup: String,
    val punchline: String,
    val sourceName: String,
    val categoryLabel: String = ""
)

data class ComedySearchResult(
    val query: String,
    val matchingComedians: List<ComedyComedianSpotlight> = emptyList(),
    val shows: List<ComedyShowCard> = emptyList(),
    val clips: List<Track> = emptyList()
)

/**
 * Multi-Source Famous Comedy Hub for Sonify:
 * Pulls genuine Stand-Up, Satire, Sketches & Comedy Podcasts from well-known sources:
 * 1) Apple Podcasts Official Comedy Chart & Shows (genreId=1303, Israel & Global — Direct RSS MP3!)
 * 2) Famous Global Comedy Clubs (Comedy Central, Dry Bar Comedy, Laugh Factory, Don't Tell Comedy)
 * 3) Top Israeli Stand-Up & Satire (שחר חסון, אדיר מילר, אורי חזקיה, קטורזה, ארץ נהדרת, היהודים באים)
 * 4) Internet Archive Classic Comedy Radio & Stand-Up Collections (Direct Audio!)
 */
object SonifyComedyHub {

    const val PREFIX_RSS_PL = "CMD_RSS_"
    const val PREFIX_ARCHIVE_PL = "CMD_ARC_"
    const val PREFIX_CURATED_PL = "CMD_CUR_"
    const val PREFIX_COMEDIAN_PL = "CMD_ART_"
    const val PREFIX_DIRECT_TRACK = "cmd_dir_"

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

    data class ComedySubTab(
        val key: String,
        val labelHe: String,
        val labelEn: String
    )

    val subTabs: List<ComedySubTab> = listOf(
        ComedySubTab("cmd_all", "הכל", "All"),
        ComedySubTab("cmd_il_standup", "סטנדאפ ישראלי", "Israeli Stand-Up"),
        ComedySubTab("cmd_sketches", "מערכונים וסאטירה", "Sketches & Satire"),
        ComedySubTab("cmd_podcasts", "פודקאסטים מצחיקים", "Comedy Podcasts"),
        ComedySubTab("cmd_global_standup", "סטנדאפ בינלאומי", "Global Stand-Up"),
        ComedySubTab("cmd_classics", "קלאסיקות ורדיו", "Classics & Radio")
    )

    val stageJokes: List<ComedyStageJoke> = listOf(
        ComedyStageJoke(
            setupHe = "למה סטנדאפיסטים תמיד בודקים אם המיקרופון עובד לפני ההופעה?",
            punchlineHe = "כי אם אף אחד לא צוחק, חשוב לדעת מראש שאין את מי להאשים חוץ מעצמם.",
            setupEn = "Why do stand-up comedians always tap the mic first?",
            punchlineEn = "Because if nobody laughs, they want to be 100% sure it's not a technical issue."
        ),
        ComedyStageJoke(
            setupHe = "הלכתי לחדר כושר ושאלתי את המאמן על איזה מכשיר הכי כדאי לי להתאמן כדי להרשים.",
            punchlineHe = "הוא הצביע החוצה ואמר: על הכספומט שממול.",
            setupEn = "I told my friend I'm starting a comedy podcast.",
            punchlineEn = "He laughed — so technically episode one is already a hit."
        ),
        ComedyStageJoke(
            setupHe = "הדבר הכי מפחיד בשורה הראשונה בהופעת סטנדאפ?",
            punchlineHe = "כשהסטנדאפיסט שואל 'מאיפה אתם?' ואתה קולט שהשם של העיר שלך הולך להיות בדיחה ל-10 דקות.",
            setupEn = "What's the scariest thing about sitting in the front row at a comedy club?",
            punchlineEn = "Realizing your job title is about to become a 10-minute crowd-work routine."
        ),
        ComedyStageJoke(
            setupHe = "הטלפון שלי אמר לי שזמן המסך ירד ב-15% השבוע.",
            punchlineHe = "זה לא כי השתפרתי — פשוט שכחתי להטעין אותו בערב.",
            setupEn = "My phone congratulated me on 15% less screen time this week.",
            punchlineEn = "I didn't grow as a person — I just forgot my charger."
        ),
        ComedyStageJoke(
            setupHe = "אומרים שצחוק מאריך חיים.",
            punchlineHe = "אז טכנית לפתוח את קטגוריית קומדיה זה סוג של אימון כושר לבטן.",
            setupEn = "They say laughter adds years to your life.",
            punchlineEn = "So listening to stand-up basically counts as an ab workout."
        ),
        ComedyStageJoke(
            setupHe = "למה פודקאסטים של קומדיה תמיד נשמעים הכי מצחיקים באוטובוס?",
            punchlineHe = "כי לנסות לא לצחוק בקול רם מול זרים הופך כל בדיחה לפי שלוש יותר מצחיקה.",
            setupEn = "Why are comedy podcasts twice as funny on public transit?",
            punchlineEn = "Because trying not to laugh out loud in silence makes everything hilarious."
        )
    )

    private val defaultComedians: List<ComedyComedianSpotlight> = listOf(
        ComedyComedianSpotlight("shahar", "שחר חסון", "Shahar Hason", "שחר חסון סטנדאפ מלא", "סטנדאפ ישראלי", "Israeli Stand-Up", 0xFFF59E0BL),
        ComedyComedianSpotlight("adir", "אדיר מילר", "Adir Miller", "אדיר מילר סטנדאפ אילתורים", "אילתורים", "Crowd Work", 0xFFEC4899L),
        ComedyComedianSpotlight("uri", "אורי חזקיה", "Uri Hizkia", "אורי חזקיה סטנדאפ", "אבחנות", "Observational", 0xFF8B5CF6L),
        ComedyComedianSpotlight("katorza", "ישראל קטורזה", "Israel Katorza", "ישראל קטורזה סטנדאפ", "משפחה", "Family Comedy", 0xFF10B981L),
        ComedyComedianSpotlight("eretz", "ארץ נהדרת", "Eretz Nehederet", "ארץ נהדרת מערכון מצחיק", "סאטירה", "Satire", 0xFFEF4444L),
        ComedyComedianSpotlight("yehudim", "היהודים באים", "HaYehudim Baim", "היהודים באים מערכון", "מערכונים", "Sketches", 0xFF3B82F6L),
        ComedyComedianSpotlight("khart", "קווין הארט", "Kevin Hart", "Kevin Hart stand up comedy", "Global Star", "Stand-Up", 0xFFF97316L),
        ComedyComedianSpotlight("chappelle", "דייב שאפל", "Dave Chappelle", "Dave Chappelle stand up comedy", "Legend", "Stand-Up", 0xFFEAB308L),
        ComedyComedianSpotlight("conan", "קונאן אובריאן", "Conan O'Brien", "Conan O'Brien Needs a Friend funny", "Late Night", "Talk & Comedy", 0xFF06B6D4L)
    )

    private data class CuratedComedyDef(
        val id: String,
        val titleHe: String,
        val titleEn: String,
        val subtitleHe: String,
        val subtitleEn: String,
        val queries: List<String>,
        val styleHe: String,
        val styleEn: String,
        val sourceTag: String
    )

    private val israeliCuratedDefs: List<CuratedComedyDef> = listOf(
        CuratedComedyDef(
            id = "${PREFIX_CURATED_PL}il_standup_gold",
            titleHe = "ערב סטנדאפ ישראלי • הקטעים החזקים",
            titleEn = "Israeli Stand-Up Night • Best Sets",
            subtitleHe = "שחר חסון • אדיר מילר • אורי חזקיה • קטורזה",
            subtitleEn = "Shahar Hason • Adir Miller • Uri Hizkia • Katorza",
            queries = listOf("שחר חסון סטנדאפ", "אדיר מילר סטנדאפ קהל", "אורי חזקיה סטנדאפ", "ישראל קטורזה סטנדאפ", "מתן פרץ סטנדאפ", "תם אהרון סטנדאפ", "רשף לוי סטנדאפ", "גיא הוכמן סטנדאפ"),
            styleHe = "סטנדאפ ישראלי",
            styleEn = "Israeli Stand-Up",
            sourceTag = "Comedy Club IL"
        ),
        CuratedComedyDef(
            id = "${PREFIX_CURATED_PL}il_sketches_icons",
            titleHe = "מערכונים ישראליים אייקוניים",
            titleEn = "Iconic Israeli Sketches & Satire",
            subtitleHe = "ארץ נהדרת • היהודים באים • קופה ראשית • אסי וגורי",
            subtitleEn = "Eretz Nehederet • HaYehudim Baim • Kupa Rashit",
            queries = listOf("ארץ נהדרת מערכון", "היהודים באים מערכון", "קופה ראשית קטע מצחיק", "אסי וגורי מערכון", "זהו זה מערכון", "הגשש החיוור מערכון"),
            styleHe = "מערכונים וסאטירה",
            styleEn = "Sketches",
            sourceTag = "Israeli Satire"
        ),
        CuratedComedyDef(
            id = "${PREFIX_CURATED_PL}il_crowdwork",
            titleHe = "אילתורים עם הקהל (Crowd Work)",
            titleEn = "Live Crowd Work & Improv",
            subtitleHe = "רגעי אילתור ספונטניים מהבמה",
            subtitleEn = "Spontaneous live audience riffs",
            queries = listOf("אדיר מילר מאלתר עם הקהל", "שחר חסון קהל סטנדאפ", "דניאל חן סטנדאפ קהל", "ליטל שוורץ סטנדאפ", "קובי מימון סטנדאפ"),
            styleHe = "אילתורים",
            styleEn = "Crowd Work",
            sourceTag = "Live Stage IL"
        )
    )

    private val globalClubDefs: List<CuratedComedyDef> = listOf(
        CuratedComedyDef(
            id = "${PREFIX_CURATED_PL}comedy_central_club",
            titleHe = "Comedy Central • סטנדאפ עולמי",
            titleEn = "Comedy Central • Stand-Up Spotlight",
            subtitleHe = "Comedy Central • Kevin Hart • Trevor Noah • John Mulaney",
            subtitleEn = "Comedy Central • Kevin Hart • Trevor Noah • John Mulaney",
            queries = listOf("Comedy Central Stand Up Kevin Hart", "Comedy Central Trevor Noah stand up", "John Mulaney stand up comedy", "Gabriel Iglesias stand up comedy", "Nate Bargatze stand up", "Jim Gaffigan stand up"),
            styleHe = "Comedy Central",
            styleEn = "Comedy Central",
            sourceTag = "Comedy Central"
        ),
        CuratedComedyDef(
            id = "${PREFIX_CURATED_PL}drybar_laugh_factory",
            titleHe = "Dry Bar & Laugh Factory • קומדיה נקייה וחדה",
            titleEn = "Dry Bar & Laugh Factory • Sharp Stand-Up",
            subtitleHe = "Dry Bar Comedy • Laugh Factory • Don't Tell Comedy",
            subtitleEn = "Dry Bar Comedy • Laugh Factory • Don't Tell Comedy",
            queries = listOf("Dry Bar Comedy full set", "Laugh Factory stand up comedy", "Don't Tell Comedy stand up", "Jerry Seinfeld stand up", "Brian Regan stand up comedy", "Ricky Gervais stand up"),
            styleHe = "מועדוני סטנדאפ",
            styleEn = "Comedy Clubs",
            sourceTag = "Dry Bar / Laugh Factory"
        )
    )

    // Strictly blocks irrelevant music, kids, religious/advice lectures, and meme-song junk!
    private val blockedJunkTerms = listOf(
        "יידיש", "yiddish", "סיפורי ילדים", "סיפורי הילדים", "לילדים", "שירים לילדים",
        "קווין רובין", "מתיחות", "נקמו בי", "טראנס", "רמיקס", "remix", "trance",
        "אלכס חולה אהבה טראנס", "ילדים שרים", "גן ילדים", "הפעלה לילדים",
        "prank", "pranks", "slime", "fortnite", "roblox", "minecraft", "asmr",
        "kids songs", "nursery", "baby shark", "lullaby", "karaoke", "קריוקי",
        "instrumental", "אינסטרומנטלי", "official music video", "official audio",
        "lyric video", "lyrics", "קליפ רשמי", "שיר רשמי", "אודיו רשמי", "מילים לשיר",
        "type beat", "slowed", "reverb", "nightcore", "8d audio", "bass boosted",
        "chicken song", "ילד פח", "שלום בית", "הרב ", "פרשת השבוע", "שיעור תורה",
        "שיעורי תורה", "קבלה", "מדיטציה", "העצמה אישית", "נדל\"ן", "שיווק דיגיטלי",
        "השקעות", "פיננסים", "מתכונים", "איפור", "כדורגל תקציר", "משחק מלא"
    )

    private val musicChannelMarkers = listOf(" - topic", "vevo", "records", "music official", "beats", "ncs", "trap nation")

    private val musicPlaylistBlockTerms = listOf(
        "שירים", "מוזיקה", "להיטים", "מחרוזת", "פלייליסט לרכב", "שירים לנהיגה", "שירים לאימון",
        "שירים שקטים", "שירים שמחים", "מזרחית", "היפ הופ", "ראפ", "טכנו", "האוס",
        "songs", "music", "hits", "playlist 202", "top 50", "top 100", "workout", "gym",
        "chill", "lofi", "lo-fi", "study", "sleep", "party", "beats", "rap", "trap",
        "pop", "rock", "edm", "dj mix", "nonstop", "non-stop", "megamix", "soundtrack", "ost"
    )

    private val comedySignalTerms = listOf(
        "סטנדאפ", "סטנד אפ", "קומדיה", "קומדי", "מערכון", "מערכונים", "סאטירה", "הומור",
        "מצחיק", "מצחיקים", "צחוק", "צחוקים", "בדיחות", "בדיחה", "אילתור", "מאלתר",
        "ארץ נהדרת", "היהודים באים", "קופה ראשית", "הגשש החיוור", "זהו זה", "אסי וגורי",
        "החמישייה הקאמרית", "שחר חסון", "אדיר מילר", "אורי חזקיה", "ישראל קטורזה",
        "רשף לוי", "מתן פרץ", "תם אהרון", "ליטל שוורץ", "קובי מימון", "דניאל חן",
        "גורי אלפי", "אסי כהן", "טל פרידמן", "אלי פיניש", "מריאנו", "יובל סמו",
        "ערן זרחוביץ", "טייכר", "עדי אשכנזי", "שלום אסייג", "מני עוזרי", "גיא הוכמן",
        "קומדי בר", "צוותא", "קאמל קומדי", "stand up", "stand-up", "standup", "comedy",
        "comedian", "sketch", "skit", "improv", "roast", "crowd work", "funny", "hilarious",
        "laugh", "jokes", "joke", "dry bar", "laugh factory", "comedy central",
        "netflix is a joke", "just for laughs", "don't tell comedy", "conan", "seinfeld",
        "chappelle", "kevin hart", "trevor noah", "mulaney", "gervais", "bargatze", "gaffigan"
    )

    private val trustedComedyChannels = listOf(
        "כאן 11", "קשת 12", "רשת 13", "ארץ נהדרת", "קומדי בר", "comedy bar",
        "שחר חסון", "אדיר מילר", "אורי חזקיה", "ישראל קטורזה", "מתן פרץ", "תם אהרון",
        "רשף לוי", "דניאל חן", "ליטל שוורץ", "קובי מימון", "גיא הוכמן", "מני עוזרי",
        "שלום אסייג", "עדי אשכנזי", "קאמל קומדי", "comedy central", "dry bar comedy",
        "laugh factory", "don't tell comedy", "netflix is a joke", "just for laughs",
        "team coco", "conan", "stand-up", "standup", "the tonight show", "late night", "snl", "saturday night live"
    )

    private val broadComedyQueries = setOf(
        "מצחיק", "מצחיקים", "מצחיקה", "קומדיה", "קומדיות", "צחוק", "צחוקים",
        "בדיחה", "בדיחות", "סטנדאפ", "סטנד אפ", "מערכון", "מערכונים", "הומור", "סאטירה",
        "funny", "comedy", "stand up", "stand-up", "standup", "jokes", "joke", "hilarious", "laugh", "sketches"
    )

    private val validAppleComedyPrimaryGenres = setOf(
        "comedy", "stand-up", "improv", "comedy interviews", "comedy fiction"
    )

    private data class RssComedyShow(
        val playlistId: String,
        val title: String,
        val artist: String,
        val feedUrl: String,
        val artworkUrl: String,
        val isIsraeli: Boolean
    )

    private data class ArchiveComedyCollection(
        val playlistId: String,
        val identifier: String,
        val title: String,
        val creator: String,
        val artworkUrl: String
    )

    private val trackMetaMap = ConcurrentHashMap<String, ComedyTrackMeta>()
    private val comedyPlaylistIds = ConcurrentHashMap.newKeySet<String>()
    private val rssShowRegistry = ConcurrentHashMap<String, RssComedyShow>()
    private val archiveRegistry = ConcurrentHashMap<String, ArchiveComedyCollection>()
    private val comedianPlaylistQueries = ConcurrentHashMap<String, ComedyComedianSpotlight>()
    private val resolvedDirectCache = ConcurrentHashMap<String, Pair<ResolvedStreams, Long>>()
    private val hubCache = ConcurrentHashMap<String, ComedyHubData>()

    fun isComedyCategory(category: BrowseCategory): Boolean {
        val en = category.titleEn.trim().lowercase(Locale.ROOT)
        val he = category.title.trim()
        return en == "comedy" ||
            en.contains("comedy") ||
            en.contains("stand-up") ||
            en.contains("standup") ||
            he.contains("קומדיה") ||
            he.contains("סטנדאפ")
    }

    fun isComedyPlaylistId(playlistId: String): Boolean {
        return playlistId.startsWith(PREFIX_RSS_PL) ||
            playlistId.startsWith(PREFIX_ARCHIVE_PL) ||
            playlistId.startsWith(PREFIX_CURATED_PL) ||
            playlistId.startsWith(PREFIX_COMEDIAN_PL)
    }

    fun isRegisteredComedyPlaylist(playlistId: String): Boolean =
        isComedyPlaylistId(playlistId) || playlistId in comedyPlaylistIds

    fun markPlaylistAsComedy(playlistId: String) {
        if (playlistId.isNotBlank()) comedyPlaylistIds.add(playlistId)
    }

    fun isDirectComedyTrack(track: Track): Boolean =
        track.id.startsWith(PREFIX_DIRECT_TRACK)

    fun isComedyTrack(trackId: String): Boolean =
        trackId.startsWith(PREFIX_DIRECT_TRACK) || trackMetaMap.containsKey(trackId)

    fun getTrackMeta(trackId: String): ComedyTrackMeta? = trackMetaMap[trackId]

    fun clearCachedStreamForTrack(trackId: String) {
        resolvedDirectCache.remove(trackId)
    }

    fun clearHubCache() {
        hubCache.clear()
    }

    fun isCleanComedyContent(title: String, subtitle: String = ""): Boolean {
        val low = "$title $subtitle".lowercase(Locale.ROOT)
        if (blockedJunkTerms.any { low.contains(it) }) return false
        return true
    }

    fun registerComedyTrack(
        track: Track,
        sourceBadge: String = "Comedy Club",
        comedyStyleHe: String = "סטנדאפ וקומדיה",
        comedyStyleEn: String = "Stand-Up & Comedy",
        directAudioUrl: String = "",
        fallbackSearchQuery: String = ""
    ) {
        val existing = trackMetaMap[track.id]
        trackMetaMap[track.id] = ComedyTrackMeta(
            trackId = track.id,
            sourceBadge = sourceBadge.ifBlank { existing?.sourceBadge ?: "Comedy Club" },
            comedyStyleHe = comedyStyleHe.ifBlank { existing?.comedyStyleHe ?: "סטנדאפ וקומדיה" },
            comedyStyleEn = comedyStyleEn.ifBlank { existing?.comedyStyleEn ?: "Stand-Up & Comedy" },
            directAudioUrl = directAudioUrl.ifBlank { existing?.directAudioUrl.orEmpty() },
            fallbackSearchQuery = fallbackSearchQuery.ifBlank { existing?.fallbackSearchQuery ?: "${track.artist} ${track.title}".trim() }
        )
    }

    fun getComedianPlaylistId(comedian: ComedyComedianSpotlight): String {
        val id = "$PREFIX_COMEDIAN_PL${comedian.id}"
        comedianPlaylistQueries[id] = comedian
        markPlaylistAsComedy(id)
        return id
    }

    // =========================================================================
    // MAIN COMEDY CLUB HUB LOADER (APPLE COMEDY RSS + COMEDY CLUBS + ARCHIVE.ORG)
    // =========================================================================
    suspend fun loadComedyClubHub(
        subFilterIndex: Int,
        settings: AppSettings,
        repo: StreamRepository,
        forceRefresh: Boolean = false
    ): ComedyHubData = withContext(Dispatchers.IO) {
        val isEn = settings.language == AppLanguage.ENGLISH
        val cacheKey = "${subFilterIndex}_${isEn}"
        if (!forceRefresh) {
            hubCache[cacheKey]?.let { return@withContext it }
        }
        if (settings.offlineMode) {
            return@withContext ComedyHubData(subFilterIndex = subFilterIndex, spotlights = defaultComedians)
        }

        val activeKey = subTabs.getOrNull(subFilterIndex)?.key ?: "cmd_all"

        val data = coroutineScope {
            val spotlightsJob = async {
                defaultComedians.map { c ->
                    async {
                        val photo = runCatching { repo.fetchArtistPhotoUrl(if (isEn) c.nameEn else c.nameHe) }
                            .getOrDefault("")
                            .ifBlank { runCatching { repo.fetchArtistPhotoUrl(c.nameEn) }.getOrDefault("") }
                        c.copy(avatarUrl = photo)
                    }
                }.awaitAll()
            }

            val ilCuratedJob = async {
                if (activeKey in setOf("cmd_all", "cmd_il_standup", "cmd_sketches")) {
                    val defs = when (activeKey) {
                        "cmd_sketches" -> israeliCuratedDefs.filter { it.id.contains("sketches") } + israeliCuratedDefs.filterNot { it.id.contains("sketches") }
                        else -> israeliCuratedDefs
                    }
                    buildCuratedShowCards(defs, isEn, repo)
                } else emptyList()
            }

            val rssPodcastsJob = async {
                if (activeKey in setOf("cmd_all", "cmd_podcasts", "cmd_il_standup", "cmd_global_standup")) {
                    val ilPods = if (activeKey != "cmd_global_standup") {
                        fetchItunesComedyPodcasts(
                            seeds = listOf("טייכר וזרחוביץ", "סטנדאפ", "קומדיה", "צחוקים", "חוויה"),
                            country = "IL",
                            isIsraeli = true,
                            maxShows = 6
                        )
                    } else emptyList()
                    val globalPods = if (activeKey != "cmd_il_standup") {
                        fetchItunesComedyPodcasts(
                            seeds = listOf("Conan O'Brien Needs A Friend", "SmartLess", "Bad Friends", "Comedy Bang Bang", "Wait Wait Don't Tell Me", "The Dollop"),
                            country = "US",
                            isIsraeli = false,
                            maxShows = 6
                        )
                    } else emptyList()
                    (if (isEn) globalPods + ilPods else ilPods + globalPods).distinctBy { it.playlistId }
                } else emptyList()
            }

            val globalClubsJob = async {
                if (activeKey in setOf("cmd_all", "cmd_global_standup", "cmd_sketches")) {
                    buildCuratedShowCards(globalClubDefs, isEn, repo)
                } else emptyList()
            }

            val archiveJob = async {
                if (activeKey in setOf("cmd_all", "cmd_classics")) {
                    fetchArchiveOrgComedyClassics(isEn, maxItems = 8)
                } else emptyList()
            }

            val clipsJob = async {
                val clipQueries = when (activeKey) {
                    "cmd_il_standup" -> listOf("שחר חסון סטנדאפ", "אדיר מילר סטנדאפ", "אורי חזקיה סטנדאפ", "ישראל קטורזה סטנדאפ")
                    "cmd_sketches" -> listOf("ארץ נהדרת מערכון", "היהודים באים מערכון", "קופה ראשית קטע מצחיק")
                    "cmd_global_standup" -> listOf("Comedy Central stand up", "Dry Bar Comedy stand up", "Laugh Factory stand up")
                    "cmd_classics" -> listOf("הגשש החיוור מערכון", "החמישייה הקאמרית מערכון", "Jerry Seinfeld stand up")
                    "cmd_podcasts" -> listOf(if (isEn) "Conan O'Brien funny clip" else "פודקאסט קומדיה ישראלי מצחיק")
                    else -> if (isEn) listOf("Comedy Central stand up", "Dry Bar Comedy", "Conan O'Brien funny")
                    else listOf("שחר חסון סטנדאפ", "אדיר מילר סטנדאפ", "ארץ נהדרת מערכון", "Comedy Central stand up")
                }
                val fetched = clipQueries.map { q ->
                    async {
                        val webVids = runCatching { searchYouTubeComedyVideos(q, hasHebrew = q.any { it in '\u0590'..'\u05FF' }, maxLimit = 8) }
                            .getOrDefault(emptyList())
                            .filter { isGenuineComedyClip(it, requiredTokens = emptyList(), requireExplicitComedySignal = false) }
                        if (webVids.isNotEmpty()) webVids
                        else runCatching {
                            repo.searchTracks(q, settings, podcastsOnly = false, audiobooksOnly = false, maxResults = 6)
                        }.getOrDefault(emptyList())
                            .filter { isGenuineComedyClip(it, requiredTokens = emptyList(), requireExplicitComedySignal = true) }
                    }
                }.awaitAll().flatten().distinctBy { it.id }.take(16)

                fetched.forEach { t ->
                    registerComedyTrack(
                        track = t,
                        sourceBadge = if (t.title.any { it in '\u0590'..'\u05FF' }) "קומדיה ישראלית" else "Comedy Club",
                        comedyStyleHe = when (activeKey) {
                            "cmd_sketches" -> "מערכון וסאטירה"
                            "cmd_global_standup" -> "סטנדאפ בינלאומי"
                            "cmd_classics" -> "קלאסיקה"
                            else -> "סטנדאפ"
                        },
                        comedyStyleEn = when (activeKey) {
                            "cmd_sketches" -> "Sketch & Satire"
                            "cmd_global_standup" -> "Global Stand-Up"
                            "cmd_classics" -> "Comedy Classic"
                            else -> "Stand-Up"
                        }
                    )
                }
                fetched
            }

            val sp = spotlightsJob.await()
            val ilShows = ilCuratedJob.await()
            val rssPods = rssPodcastsJob.await()
            val glShows = globalClubsJob.await()
            val arcShows = archiveJob.await()
            val clips = clipsJob.await()

            val heroArt = ilShows.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
                ?: rssPods.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
                ?: clips.firstOrNull { it.artworkUrl.isNotBlank() }?.artworkUrl
                ?: ""

            ComedyHubData(
                subFilterIndex = subFilterIndex,
                heroArtworkUrl = heroArt,
                spotlights = sp,
                israeliStandupShows = ilShows,
                comedyPodcastsRss = rssPods,
                globalClubShows = glShows,
                archiveClassics = arcShows,
                featuredClips = clips
            )
        }

        hubCache[cacheKey] = data
        data
    }

    private suspend fun buildCuratedShowCards(
        defs: List<CuratedComedyDef>,
        isEn: Boolean,
        repo: StreamRepository
    ): List<ComedyShowCard> = coroutineScope {
        defs.map { def ->
            async {
                markPlaylistAsComedy(def.id)
                val cover = runCatching {
                    val firstHit = repo.searchTracks(def.queries.first(), AppSettings(), maxResults = 2).firstOrNull()
                    firstHit?.artworkUrl.orEmpty()
                }.getOrDefault("")
                ComedyShowCard(
                    playlistId = def.id,
                    title = if (isEn) def.titleEn else def.titleHe,
                    subtitle = if (isEn) def.subtitleEn else def.subtitleHe,
                    artworkUrl = cover,
                    sourceTag = def.sourceTag,
                    isDirectRss = false
                )
            }
        }.awaitAll()
    }

    private fun fetchItunesComedyPodcasts(
        seeds: List<String>,
        country: String,
        isIsraeli: Boolean,
        maxShows: Int,
        requiredQueryTokens: List<String> = emptyList()
    ): List<ComedyShowCard> {
        val out = mutableListOf<ComedyShowCard>()
        val seenFeeds = HashSet<String>()

        for (seed in seeds) {
            if (out.size >= maxShows) break
            runCatching {
                val enc = URLEncoder.encode(seed, "UTF-8")
                // genreId=1303 is Apple's official Comedy podcast genre!
                val url = "https://itunes.apple.com/search?term=$enc&media=podcast&entity=podcast&genreId=1303&country=$country&limit=10"
                val req = Request.Builder().url(url).header("User-Agent", CHROME_UA).build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val arr = JSONObject(resp.body?.string() ?: return@use).optJSONArray("results") ?: return@use
                    for (i in 0 until arr.length()) {
                        if (out.size >= maxShows) break
                        val o = arr.optJSONObject(i) ?: continue
                        val feedUrl = o.optString("feedUrl").trim()
                        val name = o.optString("collectionName").trim()
                        val artist = o.optString("artistName").trim().ifBlank { "Comedy Podcast" }
                        val primaryGenre = o.optString("primaryGenreName").trim().lowercase(Locale.ROOT)
                        val trackCount = o.optInt("trackCount", 0)
                        val art = o.optString("artworkUrl600").ifBlank { o.optString("artworkUrl100").replace("100x100bb", "600x600bb") }
                        if (feedUrl.isBlank() || name.isBlank() || art.isBlank()) continue
                        if (trackCount in 1..2) continue
                        // STRICT: primary genre MUST genuinely be Comedy (blocks Religion/Self-Help/Marriage lectures tagged with Comedy!)
                        if (primaryGenre.isNotBlank() && primaryGenre !in validAppleComedyPrimaryGenres) continue
                        if (!isCleanComedyContent(name, artist)) continue
                        if (isIsraeli && !name.any { it in '\u0590'..'\u05FF' } && !artist.any { it in '\u0590'..'\u05FF' }) continue
                        if (requiredQueryTokens.isNotEmpty()) {
                            val hay = "$name $artist".lowercase(Locale.ROOT)
                            val matched = requiredQueryTokens.count { tok -> hay.contains(tok) }
                            val minNeeded = if (requiredQueryTokens.size >= 2) 1 else 1
                            if (matched < minNeeded) continue
                        }
                        if (!seenFeeds.add(feedUrl)) continue

                        val plId = "$PREFIX_RSS_PL${kotlin.math.abs(feedUrl.hashCode())}"
                        rssShowRegistry[plId] = RssComedyShow(plId, name, artist, feedUrl, art, isIsraeli)
                        markPlaylistAsComedy(plId)
                        out.add(
                            ComedyShowCard(
                                playlistId = plId,
                                title = name,
                                subtitle = "$artist • Apple Comedy RSS",
                                artworkUrl = art,
                                sourceTag = if (isIsraeli) "פודקאסט קומדיה IL" else "Apple Comedy RSS",
                                isDirectRss = true
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    private fun fetchArchiveOrgComedyClassics(isEn: Boolean, maxItems: Int): List<ComedyShowCard> {
        return runCatching {
            val q = URLEncoder.encode("mediatype:audio AND (subject:comedy OR subject:\"stand-up\" OR collection:oldtimeradio) AND (comedy OR humor OR laugh)", "UTF-8")
            val url = "https://archive.org/advancedsearch.php?q=$q&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=12&output=json"
            val req = Request.Builder().url(url).header("User-Agent", CHROME_UA).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val docs = JSONObject(resp.body?.string() ?: return@use emptyList())
                    .optJSONObject("response")?.optJSONArray("docs") ?: return@use emptyList()
                buildList {
                    for (i in 0 until docs.length()) {
                        if (size >= maxItems) break
                        val d = docs.optJSONObject(i) ?: continue
                        val id = d.optString("identifier").trim()
                        val title = d.optString("title").trim()
                        val creator = d.optString("creator").trim().ifBlank { "Archive.org Comedy" }
                        if (id.isBlank() || title.isBlank() || !isCleanComedyContent(title, creator)) continue
                        val plId = "$PREFIX_ARCHIVE_PL$id"
                        val thumb = "https://archive.org/services/img/$id"
                        archiveRegistry[plId] = ArchiveComedyCollection(plId, id, title, creator, thumb)
                        markPlaylistAsComedy(plId)
                        add(
                            ComedyShowCard(
                                playlistId = plId,
                                title = title,
                                subtitle = if (isEn) "$creator • Archive.org Classic" else "$creator • קלאסיקת רדיו (Archive.org)",
                                artworkUrl = thumb,
                                sourceTag = "Archive.org Comedy",
                                isDirectRss = true
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    // =========================================================================
    // TRACK LOADER FOR COMEDY SHOWS, RSS PODCASTS, ARCHIVE CLASSICS & COMEDIANS
    // =========================================================================
    suspend fun fetchComedyPlaylistTracks(
        playlistId: String,
        fallbackCoverUrl: String = "",
        fallbackArtist: String = "",
        ytSearchTrack: suspend (String, Int) -> List<Track>
    ): List<Track> = withContext(Dispatchers.IO) {
        when {
            playlistId.startsWith(PREFIX_RSS_PL) -> {
                val show = rssShowRegistry[playlistId] ?: return@withContext emptyList()
                fetchRssComedyEpisodes(show, fallbackCoverUrl, fallbackArtist, maxEpisodes = 22)
            }

            playlistId.startsWith(PREFIX_ARCHIVE_PL) -> {
                val colId = playlistId.removePrefix(PREFIX_ARCHIVE_PL)
                val meta = archiveRegistry[playlistId]
                fetchArchiveOrgComedyTracks(
                    identifier = colId,
                    showTitle = meta?.title ?: "Comedy Classic",
                    creator = meta?.creator ?: fallbackArtist.ifBlank { "Archive.org" },
                    coverUrl = meta?.artworkUrl?.ifBlank { fallbackCoverUrl } ?: "https://archive.org/services/img/$colId",
                    maxTracks = 18
                )
            }

            playlistId.startsWith(PREFIX_COMEDIAN_PL) -> {
                val com = comedianPlaylistQueries[playlistId]
                    ?: defaultComedians.firstOrNull { "$PREFIX_COMEDIAN_PL${it.id}" == playlistId }
                    ?: return@withContext emptyList()
                val webRaw = runCatching {
                    searchYouTubeComedyVideos(com.searchQuery, hasHebrew = com.searchQuery.any { it in '\u0590'..'\u05FF' }, maxLimit = 18)
                }.getOrDefault(emptyList())
                    .filter { isGenuineComedyClip(it, requiredTokens = emptyList(), requireExplicitComedySignal = false) }
                val raw = (if (webRaw.size >= 4) webRaw else webRaw + runCatching { ytSearchTrack(com.searchQuery, 14) }.getOrDefault(emptyList()))
                    .filter { isCleanComedyContent(it.title, it.artist) }
                    .distinctBy { it.id }
                    .take(18)
                raw.forEach { trk ->
                    registerComedyTrack(
                        track = trk,
                        sourceBadge = com.nameHe,
                        comedyStyleHe = com.tagHe,
                        comedyStyleEn = com.tagEn
                    )
                }
                raw
            }

            playlistId.startsWith(PREFIX_CURATED_PL) -> {
                val def = (israeliCuratedDefs + globalClubDefs).firstOrNull { it.id == playlistId }
                    ?: return@withContext emptyList()
                val resolved = coroutineScope {
                    def.queries.map { q ->
                        async {
                            val webHits = runCatching {
                                searchYouTubeComedyVideos(q, hasHebrew = q.any { it in '\u0590'..'\u05FF' }, maxLimit = 4)
                            }.getOrDefault(emptyList())
                                .filter { isGenuineComedyClip(it, requiredTokens = emptyList(), requireExplicitComedySignal = false) }
                            val hits = if (webHits.isNotEmpty()) webHits else runCatching { ytSearchTrack(q, 3) }.getOrDefault(emptyList())
                                .filter { isCleanComedyContent(it.title, it.artist) }
                            hits.take(2)
                        }
                    }.awaitAll().flatten().distinctBy { it.id }.take(18)
                }
                resolved.forEach { trk ->
                    registerComedyTrack(
                        track = trk,
                        sourceBadge = def.sourceTag,
                        comedyStyleHe = def.styleHe,
                        comedyStyleEn = def.styleEn
                    )
                }
                resolved
            }

            else -> emptyList()
        }
    }

    private fun fetchRssComedyEpisodes(
        show: RssComedyShow,
        fallbackCoverUrl: String,
        fallbackArtist: String,
        maxEpisodes: Int
    ): List<Track> {
        return runCatching {
            val req = Request.Builder().url(show.feedUrl).header("User-Agent", CHROME_UA).build()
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

                        val rawTitle = ComedyLiveJokeEngine.decodeHtmlEntities(
                            Regex("<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?<\\/title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                                .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                                .replace(Regex("<[^>]+>"), "")
                        ).trim()
                        if (rawTitle.isBlank()) continue

                        val durRaw = Regex("<itunes:duration>(.*?)</itunes:duration>", RegexOption.IGNORE_CASE)
                            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                        val durMs = parseDurationMs(durRaw)
                        val epImg = Regex("<itunes:image[^>]+href=[\"']([^\"']+)[\"']", RegexOption.IGNORE_CASE)
                            .find(body)?.groupValues?.get(1)?.trim().orEmpty()
                            .ifBlank { show.artworkUrl.ifBlank { fallbackCoverUrl } }

                        val id = "$PREFIX_DIRECT_TRACK${kotlin.math.abs(audioUrl.hashCode())}_${kotlin.math.abs(rawTitle.hashCode())}"
                        val trk = Track(
                            id = id,
                            title = rawTitle,
                            artist = show.artist.ifBlank { fallbackArtist.ifBlank { show.title } },
                            album = show.title,
                            durationMs = durMs,
                            artworkUrl = epImg,
                            source = StreamSource.YOUTUBE,
                            isPodcast = true
                        )
                        registerComedyTrack(
                            track = trk,
                            sourceBadge = if (show.isIsraeli) "פודקאסט קומדיה" else "Comedy RSS",
                            comedyStyleHe = "פודקאסט מצחיק",
                            comedyStyleEn = "Comedy Podcast",
                            directAudioUrl = audioUrl,
                            fallbackSearchQuery = "${show.title} $rawTitle"
                        )
                        add(trk)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchArchiveOrgComedyTracks(
        identifier: String,
        showTitle: String,
        creator: String,
        coverUrl: String,
        maxTracks: Int
    ): List<Track> {
        return runCatching {
            val req = Request.Builder().url("https://archive.org/metadata/$identifier").header("User-Agent", CHROME_UA).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val files = JSONObject(resp.body?.string() ?: return@use emptyList()).optJSONArray("files") ?: return@use emptyList()
                buildList {
                    for (i in 0 until files.length()) {
                        if (size >= maxTracks) break
                        val f = files.optJSONObject(i) ?: continue
                        val name = f.optString("name").trim()
                        val low = name.lowercase(Locale.ROOT)
                        if (!low.endsWith(".mp3") && !low.endsWith(".ogg") && !low.endsWith(".m4a")) continue
                        val title = f.optString("title").trim()
                            .ifBlank { name.substringAfterLast('/').substringBeforeLast('.').replace('_', ' ') }
                        val lenSec = f.optString("length").toDoubleOrNull() ?: 0.0
                        val durMs = (lenSec * 1000.0).toLong().coerceAtLeast(0L)
                        val encName = URLEncoder.encode(name, "UTF-8").replace("+", "%20").replace("%2F", "/")
                        val directUrl = "https://archive.org/download/$identifier/$encName"
                        val id = "${PREFIX_DIRECT_TRACK}arc_${kotlin.math.abs(directUrl.hashCode())}"
                        val trk = Track(
                            id = id,
                            title = title,
                            artist = creator,
                            album = showTitle,
                            durationMs = durMs,
                            artworkUrl = coverUrl,
                            source = StreamSource.YOUTUBE,
                            isPodcast = true
                        )
                        registerComedyTrack(
                            track = trk,
                            sourceBadge = "Archive.org Comedy",
                            comedyStyleHe = "קלאסיקת קומדיה",
                            comedyStyleEn = "Classic Comedy",
                            directAudioUrl = directUrl,
                            fallbackSearchQuery = "$creator $title comedy"
                        )
                        add(trk)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    val quickSearchChipsHe: List<String> = listOf(
        "שחר חסון", "אדיר מילר", "אורי חזקיה", "ארץ נהדרת",
        "קופה ראשית", "היהודים באים", "הגשש החיוור", "Comedy Central"
    )

    val quickSearchChipsEn: List<String> = listOf(
        "Kevin Hart", "Dave Chappelle", "Conan O'Brien", "Comedy Central",
        "Dry Bar Comedy", "Jerry Seinfeld", "Trevor Noah", "John Mulaney"
    )

    private fun extractMeaningfulTokens(query: String): List<String> {
        val stopWords = setOf(
            "של", "עם", "את", "על", "זה", "הוא", "היא", "או", "גם", "כל", "הכי", "מאוד",
            "the", "and", "for", "with", "best", "top", "very", "most", "show", "video"
        )
        return query.lowercase(Locale.ROOT)
            .split(Regex("[^\\p{L}\\p{N}']+"))
            .map { it.trim('\'') }
            .filter { it.length >= 2 && it !in stopWords }
            .distinct()
    }

    private fun hasComedySignal(title: String, author: String): Boolean {
        val hay = "$title $author".lowercase(Locale.ROOT)
        return comedySignalTerms.any { hay.contains(it) } || trustedComedyChannels.any { hay.contains(it) }
    }

    private fun isGenuineComedyClip(
        track: Track,
        requiredTokens: List<String>,
        requireExplicitComedySignal: Boolean
    ): Boolean {
        val title = track.title.trim()
        val artist = track.artist.trim()
        if (title.isBlank()) return false
        if (!isCleanComedyContent(title, artist)) return false

        val artistLow = artist.lowercase(Locale.ROOT)
        val titleLow = title.lowercase(Locale.ROOT)
        val hay = "$titleLow $artistLow"

        // Hard-block auto-generated music channels ("- Topic", VEVO, record labels)
        if (musicChannelMarkers.any { artistLow.contains(it) }) return false

        // Hard-block pure music / song / audio tracks unless clearly comedy parody/sketch
        val isTrustedComedy = trustedComedyChannels.any { artistLow.contains(it) }
        val hasComedyWord = comedySignalTerms.any { hay.contains(it) }
        if (!isTrustedComedy && !hasComedyWord) {
            if (listOf("song", "שיר ", "קליפ", "פלייליסט", "מיקס", "mix", "album", "אלבום", "cover", "קאבר", "music", "מוזיקה")
                    .any { titleLow.contains(it) }
            ) {
                return false
            }
        }

        // Duration guard: drop tiny meme clips (< 40s) and huge 2h+ random livestreams
        if (track.durationMs in 1L..39_999L) return false
        if (track.durationMs > 2L * 3_600_000L) return false

        if (requireExplicitComedySignal && !hasComedySignal(title, artist)) return false

        // If the user searched a specific comedian/show/topic, at least one meaningful query token MUST match!
        if (requiredTokens.isNotEmpty()) {
            val matched = requiredTokens.count { tok -> hay.contains(tok) }
            if (matched == 0) return false
            // For multi-word specific searches (e.g., "שחר חסון", "אדיר מילר"), prefer at least 1 strong token (or 2 if 3+ words)
            if (requiredTokens.size >= 3 && matched < 2 && !hasComedyWord) return false
        }

        return true
    }

    private fun scoreComedyClip(track: Track, rawQuery: String, requiredTokens: List<String>): Int {
        val hay = "${track.title} ${track.artist}".lowercase(Locale.ROOT)
        val qLow = rawQuery.trim().lowercase(Locale.ROOT)
        var score = 0
        if (qLow.length >= 2 && hay.contains(qLow)) score += 60
        for (tok in requiredTokens) {
            if (hay.contains(tok)) score += 28
        }
        if (trustedComedyChannels.any { track.artist.lowercase(Locale.ROOT).contains(it) }) score += 40
        if (comedySignalTerms.any { hay.contains(it) }) score += 35
        // Sweet spot for stand-up clips / sketches / full specials: 1.5 min to 45 min
        if (track.durationMs in 90_000L..2_700_000L) score += 18
        return score
    }

    private fun isGenuineComedyPlaylist(
        title: String,
        subtitle: String,
        requiredTokens: List<String>
    ): Boolean {
        if (title.isBlank()) return false
        if (!isCleanComedyContent(title, subtitle)) return false
        val hay = "$title $subtitle".lowercase(Locale.ROOT)
        // Block generic music playlists immediately!
        if (musicPlaylistBlockTerms.any { hay.contains(it) }) return false
        // Must have a real comedy/stand-up/sketch/comedian signal
        if (!hasComedySignal(title, subtitle)) return false
        // Must match the user's specific query tokens if not a broad query
        if (requiredTokens.isNotEmpty() && requiredTokens.none { hay.contains(it) }) return false
        return true
    }

    /**
     * Direct YouTube Web Video search (`www.youtube.com/youtubei/v1/search`, Videos only) —
     * NEVER hits YouTube Music Songs so stand-up clips and sketches actually show up!
     */
    private fun searchYouTubeComedyVideos(
        query: String,
        hasHebrew: Boolean,
        maxLimit: Int = 20
    ): List<Track> {
        val bodyJson = JSONObject().apply {
            put("query", query)
            put("params", "EgIQAQ==") // Filter: Videos only (no channels/playlists/music albums)
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20260401.01.00")
                    put("hl", if (hasHebrew) "he" else "en")
                    put("gl", if (hasHebrew) "IL" else "US")
                })
            })
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", CHROME_UA)
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/")
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = JSONObject(resp.body?.string() ?: return emptyList())
            val out = mutableListOf<Track>()
            extractYtWebVideos(root, out, maxLimit)
            out.distinctBy { it.id }
        }
    }

    private fun extractYtWebVideos(node: Any?, out: MutableList<Track>, maxLimit: Int) {
        if (node == null || out.size >= maxLimit) return
        when (node) {
            is JSONObject -> {
                val vr = node.optJSONObject("videoRenderer")
                if (vr != null) {
                    val vid = vr.optString("videoId").trim()
                    if (vid.length == 11) {
                        val title = readYtRunsText(vr.optJSONObject("title"))
                        val author = readYtRunsText(vr.optJSONObject("ownerText"))
                            .ifBlank { readYtRunsText(vr.optJSONObject("longBylineText")) }
                            .ifBlank { "YouTube Comedy" }
                        val lenText = vr.optJSONObject("lengthText")?.optString("simpleText").orEmpty()
                            .ifBlank { readYtRunsText(vr.optJSONObject("lengthText")) }
                        val durMs = parseDurationMs(lenText)
                        val isLive = lenText.isBlank() && vr.toString().contains("\"LIVE\"", ignoreCase = true)
                        if (title.isNotBlank() && !isLive) {
                            val thumb = extractBestYtThumb(vr.optJSONObject("thumbnail"))
                                .ifBlank { "https://i.ytimg.com/vi/$vid/hqdefault.jpg" }
                            out.add(
                                Track(
                                    id = vid,
                                    title = title,
                                    artist = author,
                                    album = "Comedy",
                                    durationMs = durMs,
                                    artworkUrl = thumb,
                                    source = StreamSource.YOUTUBE
                                )
                            )
                        }
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < maxLimit) {
                    extractYtWebVideos(node.opt(keys.next()), out, maxLimit)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= maxLimit) break
                    extractYtWebVideos(node.opt(i), out, maxLimit)
                }
            }
        }
    }

    /**
     * Direct YouTube Web Playlist search (`www.youtube.com/youtubei/v1/search`, Playlists only) —
     * Strictly filters out music playlists & mixes so ONLY genuine stand-up/comedy collections appear!
     */
    private fun searchYouTubeComedyPlaylists(
        query: String,
        hasHebrew: Boolean,
        requiredTokens: List<String>,
        maxLimit: Int = 6
    ): List<ComedyShowCard> {
        val bodyJson = JSONObject().apply {
            put("query", query)
            put("params", "EgIQAw==") // Filter: Playlists only on YouTube Web
            put("context", JSONObject().apply {
                put("client", JSONObject().apply {
                    put("clientName", "WEB")
                    put("clientVersion", "2.20260401.01.00")
                    put("hl", if (hasHebrew) "he" else "en")
                    put("gl", if (hasHebrew) "IL" else "US")
                })
            })
        }
        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", CHROME_UA)
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/")
            .build()

        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = JSONObject(resp.body?.string() ?: return@use emptyList())
                val out = mutableListOf<ComedyShowCard>()
                extractYtWebPlaylists(root, out, requiredTokens, maxLimit)
                out.distinctBy { it.playlistId }
            }
        }.getOrDefault(emptyList())
    }

    private fun extractYtWebPlaylists(
        node: Any?,
        out: MutableList<ComedyShowCard>,
        requiredTokens: List<String>,
        maxLimit: Int
    ) {
        if (node == null || out.size >= maxLimit) return
        when (node) {
            is JSONObject -> {
                val pr = node.optJSONObject("playlistRenderer")
                if (pr != null) {
                    val rawId = pr.optString("playlistId").trim()
                    if (rawId.isNotBlank() && !rawId.startsWith("RD")) {
                        val title = pr.optJSONObject("title")?.optString("simpleText").orEmpty()
                            .ifBlank { readYtRunsText(pr.optJSONObject("title")) }
                        val author = readYtRunsText(pr.optJSONObject("shortBylineText"))
                            .ifBlank { readYtRunsText(pr.optJSONObject("longBylineText")) }
                            .ifBlank { "YouTube Comedy" }
                        val videoCount = pr.optString("videoCount").toIntOrNull() ?: 5
                        val thumb = pr.optJSONArray("thumbnails")?.optJSONObject(0)
                            ?.let { extractBestYtThumb(it) }.orEmpty()
                        if (videoCount >= 3 && thumb.isNotBlank() && isGenuineComedyPlaylist(title, author, requiredTokens)) {
                            val plId = if (rawId.startsWith("VL")) rawId else "VL$rawId"
                            markPlaylistAsComedy(plId)
                            out.add(
                                ComedyShowCard(
                                    playlistId = plId,
                                    title = title,
                                    subtitle = "$author • $videoCount קטעים",
                                    artworkUrl = thumb,
                                    sourceTag = "אוסף סטנדאפ",
                                    isDirectRss = false
                                )
                            )
                        }
                    }
                    return
                }
                val keys = node.keys()
                while (keys.hasNext() && out.size < maxLimit) {
                    extractYtWebPlaylists(node.opt(keys.next()), out, requiredTokens, maxLimit)
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    if (out.size >= maxLimit) break
                    extractYtWebPlaylists(node.opt(i), out, requiredTokens, maxLimit)
                }
            }
        }
    }

    private fun readYtRunsText(obj: JSONObject?): String {
        if (obj == null) return ""
        val simple = obj.optString("simpleText").trim()
        if (simple.isNotBlank()) return simple
        val runs = obj.optJSONArray("runs") ?: return ""
        return buildString {
            for (i in 0 until runs.length()) {
                append(runs.optJSONObject(i)?.optString("text").orEmpty())
            }
        }.trim()
    }

    private fun extractBestYtThumb(thumbObj: JSONObject?): String {
        val arr = thumbObj?.optJSONArray("thumbnails") ?: return ""
        var best = ""
        for (i in 0 until arr.length()) {
            val u = arr.optJSONObject(i)?.optString("url").orEmpty().trim()
            if (u.startsWith("http")) best = u
            else if (u.startsWith("//")) best = "https:$u"
        }
        return best
    }

    /**
     * Strict Multi-Source Comedy Search (Zero random music songs / Zero unrelated playlists!):
     * - Searches YouTube Web Videos directly (`www.youtube.com/youtubei/v1/search`) with smart comedy query expansion.
     * - Searches Apple Podcasts ONLY where `primaryGenreName` is genuinely Comedy (`genreId=1303`).
     * - Searches YouTube Web Comedy Playlists ONLY when they match query + pass anti-music & comedy-signal guards.
     * - Matches curated Comedy Club shows & Headliners.
     */
    suspend fun searchComedyContent(
        rawQuery: String,
        settings: AppSettings,
        repo: StreamRepository
    ): ComedySearchResult = withContext(Dispatchers.IO) {
        val q = rawQuery.trim()
        val isEn = settings.language == AppLanguage.ENGLISH
        if (q.isBlank() || settings.offlineMode) {
            return@withContext ComedySearchResult(query = q)
        }

        val hasHeb = q.any { it in '\u0590'..'\u05FF' }
        val qLow = q.lowercase(Locale.ROOT)
        val isBroadQuery = qLow in broadComedyQueries
        val specificTokens = if (isBroadQuery) emptyList() else extractMeaningfulTokens(q)

        val clipQueries: List<String> = when {
            isBroadQuery && hasHeb -> listOf(
                "סטנדאפ ישראלי מצחיק",
                "מערכון מצחיק ארץ נהדרת היהודים באים",
                "אדיר מילר שחר חסון אורי חזקיה סטנדאפ"
            )
            isBroadQuery && !hasHeb -> listOf(
                "stand up comedy funny set",
                "Comedy Central stand up funny",
                "Dry Bar Comedy stand up"
            )
            hasHeb -> {
                val hasStandupWord = listOf("סטנדאפ", "מערכון", "קומדיה", "קומדי", "סאטירה").any { qLow.contains(it) }
                if (hasStandupWord) listOf(q)
                else listOf("$q סטנדאפ", "$q מערכון מצחיק")
            }
            else -> {
                val hasStandupWord = listOf("stand up", "standup", "stand-up", "comedy", "sketch").any { qLow.contains(it) }
                if (hasStandupWord) listOf(q)
                else listOf("$q stand up comedy", "$q funny comedy")
            }
        }

        val ytPlaylistQuery = when {
            isBroadQuery && hasHeb -> "סטנדאפ ישראלי מערכונים מצחיקים"
            isBroadQuery && !hasHeb -> "stand up comedy specials"
            hasHeb -> "$q סטנדאפ מערכונים"
            else -> "$q stand up comedy"
        }

        val matchingComedians = defaultComedians.filter { c ->
            if (isBroadQuery) {
                if (hasHeb) c.id in setOf("shahar", "adir", "uri", "katorza", "eretz", "yehudim")
                else c.id in setOf("khart", "chappelle", "conan")
            } else {
                c.nameHe.contains(q, ignoreCase = true) ||
                    c.nameEn.contains(q, ignoreCase = true) ||
                    c.tagHe.contains(q, ignoreCase = true) ||
                    c.tagEn.contains(q, ignoreCase = true)
            }
        }

        val matchingCuratedDefs = (israeliCuratedDefs + globalClubDefs).filter { def ->
            val hay = "${def.titleHe} ${def.titleEn} ${def.subtitleHe} ${def.subtitleEn} ${def.sourceTag}".lowercase(Locale.ROOT)
            if (isBroadQuery) {
                if (hasHeb) def in israeliCuratedDefs else def in globalClubDefs
            } else {
                specificTokens.any { hay.contains(it) }
            }
        }

        coroutineScope {
            val comediansWithPhotosJob = async {
                matchingComedians.map { c ->
                    async {
                        val photo = runCatching { repo.fetchArtistPhotoUrl(if (isEn) c.nameEn else c.nameHe) }
                            .getOrDefault("")
                            .ifBlank { runCatching { repo.fetchArtistPhotoUrl(c.nameEn) }.getOrDefault("") }
                        c.copy(avatarUrl = photo)
                    }
                }.awaitAll()
            }

            val curatedShowsJob = async {
                if (matchingCuratedDefs.isNotEmpty()) buildCuratedShowCards(matchingCuratedDefs, isEn, repo)
                else emptyList()
            }

            val rssPodsJob = async {
                val il = if (hasHeb || (!isEn && isBroadQuery)) {
                    val seeds = if (isBroadQuery) listOf("טייכר וזרחוביץ", "סטנדאפ", "קומדיה") else listOf(q)
                    fetchItunesComedyPodcasts(
                        seeds = seeds,
                        country = "IL",
                        isIsraeli = hasHeb,
                        maxShows = 5,
                        requiredQueryTokens = specificTokens
                    )
                } else emptyList()
                val us = if (!hasHeb) {
                    val seeds = if (isBroadQuery) listOf("Conan O'Brien Needs A Friend", "SmartLess", "Bad Friends", "Comedy Bang Bang") else listOf(q)
                    fetchItunesComedyPodcasts(
                        seeds = seeds,
                        country = "US",
                        isIsraeli = false,
                        maxShows = 5,
                        requiredQueryTokens = specificTokens
                    )
                } else emptyList()
                (il + us).distinctBy { it.playlistId }
            }

            val ytPlsJob = async {
                searchYouTubeComedyPlaylists(
                    query = ytPlaylistQuery,
                    hasHebrew = hasHeb,
                    requiredTokens = specificTokens,
                    maxLimit = 5
                )
            }

            val archiveJob = async {
                if (!hasHeb) {
                    runCatching {
                        val term = if (isBroadQuery) "stand-up OR comedy" else q
                        val aq = URLEncoder.encode("mediatype:audio AND (subject:comedy OR subject:\"stand-up\") AND ($term)", "UTF-8")
                        val url = "https://archive.org/advancedsearch.php?q=$aq&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=5&output=json"
                        val req = Request.Builder().url(url).header("User-Agent", CHROME_UA).build()
                        httpClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use emptyList()
                            val docs = JSONObject(resp.body?.string() ?: return@use emptyList())
                                .optJSONObject("response")?.optJSONArray("docs") ?: return@use emptyList()
                            buildList<ComedyShowCard> {
                                for (i in 0 until docs.length()) {
                                    val d = docs.optJSONObject(i) ?: continue
                                    val id = d.optString("identifier").trim()
                                    val title = d.optString("title").trim()
                                    val creator = d.optString("creator").trim().ifBlank { "Archive.org Comedy" }
                                    if (id.isBlank() || title.isBlank() || !isCleanComedyContent(title, creator)) continue
                                    if (specificTokens.isNotEmpty() && specificTokens.none { "$title $creator".lowercase(Locale.ROOT).contains(it) }) continue
                                    val plId = "$PREFIX_ARCHIVE_PL$id"
                                    val thumb = "https://archive.org/services/img/$id"
                                    archiveRegistry[plId] = ArchiveComedyCollection(plId, id, title, creator, thumb)
                                    markPlaylistAsComedy(plId)
                                    add(
                                        ComedyShowCard(
                                            playlistId = plId,
                                            title = title,
                                            subtitle = "$creator • Archive.org",
                                            artworkUrl = thumb,
                                            sourceTag = "Archive.org",
                                            isDirectRss = true
                                        )
                                    )
                                }
                            }
                        }
                    }.getOrDefault(emptyList())
                } else emptyList()
            }

            val clipsJob = async {
                val rawAll = clipQueries.map { cq ->
                    async {
                        runCatching { searchYouTubeComedyVideos(cq, hasHebrew = hasHeb, maxLimit = 14) }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll().flatten().distinctBy { it.id }

                val strict = rawAll.filter { trk ->
                    isGenuineComedyClip(
                        track = trk,
                        requiredTokens = specificTokens,
                        requireExplicitComedySignal = isBroadQuery
                    )
                }

                // Relaxed fallback only if strict returned < 3 clips for a very niche specific comedian name
                val chosen = if (strict.size >= 3 || isBroadQuery) {
                    strict
                } else {
                    (strict + rawAll.filter { trk ->
                        isGenuineComedyClip(trk, requiredTokens = specificTokens, requireExplicitComedySignal = false)
                    }).distinctBy { it.id }
                }
                    .sortedByDescending { scoreComedyClip(it, q, specificTokens) }
                    .take(20)

                chosen.forEach { t ->
                    registerComedyTrack(
                        track = t,
                        sourceBadge = if (hasHeb) "קומדיה • $q".take(22) else "Comedy • $q".take(22),
                        comedyStyleHe = "סטנדאפ וקומדיה",
                        comedyStyleEn = "Stand-Up & Comedy"
                    )
                }
                chosen
            }

            val allShows = (curatedShowsJob.await() + rssPodsJob.await() + ytPlsJob.await() + archiveJob.await())
                .distinctBy { it.playlistId }
                .take(12)

            ComedySearchResult(
                query = q,
                matchingComedians = comediansWithPhotosJob.await(),
                shows = allShows,
                clips = clipsJob.await()
            )
        }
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
    // DIRECT COMEDY RSS / ARCHIVE STREAM RESOLVER + OFFLINE DOWNLOADER
    // =========================================================================
    suspend fun resolveDirectComedyStreamSuspend(
        track: Track,
        attemptIndex: Int,
        ytAudioFallback: suspend (String) -> ResolvedStreams?
    ): ResolvedStreams? = withContext(Dispatchers.IO) {
        if (attemptIndex == 0) {
            resolvedDirectCache[track.id]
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
                codecLabel = "COMEDY RSS"
            )
            resolvedDirectCache[track.id] = resolved to System.currentTimeMillis()
            return@withContext resolved
        }

        val fbQuery = meta?.fallbackSearchQuery?.ifBlank { "${track.artist} ${track.title}" } ?: track.title
        runCatching { ytAudioFallback(fbQuery) }.getOrNull()
    }

    suspend fun downloadDirectComedyAudio(
        track: Track,
        targetFile: File,
        onProgress: (Int) -> Unit
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val rawUrl = trackMetaMap[track.id]?.directAudioUrl.orEmpty()
        if (!rawUrl.startsWith("http")) return@withContext false to "לא נמצא קישור ישיר להורדה"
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
                true to "הפרק נשמר לאופליין!"
            }
        } catch (ex: Throwable) {
            runCatching { tmp.delete() }
            false to (ex.message?.take(60) ?: "שגיאה בהורדה")
        }
    }
}


/**
 * Streams live jokes dynamically from NATIVE language joke sources (ZERO machine translation!):
 * - Hebrew UI (isEn == false):
 *   1) אתר הבדיחות (bdihot.co.il) — Official JSON API (/webmasters-json/) + WordPress RSS Feeds
 *   2) יויו בדיחות (yo-yoo.co.il/jokes/mobile.php) — Auto Windows-1255/UTF-8 Hebrew parser (3,000+ jokes)
 *   3) בא-במייל בדיחות (baba-mail.co.il/jokes/) — Native Israeli jokes
 * - English UI (isEn == true):
 *   1) Official Joke API (official-joke-api.appspot.com)
 *   2) JokeAPI v2 (v2.jokeapi.dev)
 *   3) icanhazdadjoke (icanhazdadjoke.com)
 */
object ComedyLiveJokeEngine {
    private const val CHROME_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    private const val API_UA =
        "OmniBeatAndroidApp/12.5 (Comedy Club Live Jokes; https://github.com/arirpays-hue/animated-goggles)"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val seenIds = ConcurrentHashMap.newKeySet<String>()
    private val rng = Random()

    // Keep Comedy Club clean & fun (filter out explicit/offensive/spam items)
    private val blockedHeTerms = listOf(
        "( מיני )", "(מיני)", "מיני", "זונה", "שואה", "פיגוע", "אונס", "גסות",
        "סקס", "זין", "כוס ", "תחתונים", "בגידה", "הירשמו", "דירוג:", "תגובות",
        "שלח בדיחה", "עמוד הבא", "הבא >", "כל הזכויות", "מדיניות פרטיות", "תקנון",
        "קטגוריות בדיחות", "בדיחות נוספות", "עוד בדיחות באתר", "תגיות:"
    )

    // Yo-Yoo mobile categories encoded in Windows-1255 (the site's native charset!)
    private val yoYooCategories = listOf(
        "%F7%F8%F9" to "קרש",
        "%E0%E1%E0" to "בדיחות אבא",
        "%F9%E5%F0%E5%FA" to "שונות",
        "%E1%F2%EC%E9+%E7%E9%E9%ED" to "חיות",
        "%E1%E9%FA+%F1%F4%F8" to "בית ספר"
    )

    // Only use bdihot.co.il feeds/endpoints that return FULL joke content (NEVER <description> summaries!)
    private val bdihotRssFeeds = listOf(
        "https://www.bdihot.co.il/webmasters-rss/" to "אתר הבדיחות",
        "https://www.bdihot.co.il/topic/%D7%91%D7%93%D7%99%D7%97%D7%95%D7%AA-%D7%A7%D7%A8%D7%A9/feed/" to "בדיחות קרש",
        "https://www.bdihot.co.il/channel/jokes/feed/" to "אתר הבדיחות"
    )

    fun clearSeen() {
        seenIds.clear()
    }

    suspend fun fetchLiveJokesBatch(
        isEn: Boolean,
        offlineMode: Boolean
    ): List<ComedyLiveJoke> = withContext(Dispatchers.IO) {
        if (offlineMode) {
            return@withContext fallbackLocalJokes(isEn)
        }

        if (!isEn) {
            // 100% NATIVE HEBREW SOURCES — FULL UNTRUNCATED JOKES ONLY!
            val (bdihotJson, bdihotWpApi, yoYooList, babaList) = coroutineScope {
                val j1 = async { runCatching { fetchBdihotRandomJsonBatch(calls = 6) }.getOrDefault(emptyList()) }
                val j2 = async {
                    val wp = runCatching { fetchBdihotWpApiFullBatch(maxItems = 12) }.getOrDefault(emptyList())
                    if (wp.size >= 4) wp
                    else (wp + runCatching { fetchBdihotRssFullBatch(maxItems = 10) }.getOrDefault(emptyList())).distinctBy { it.id }
                }
                val j3 = async { runCatching { fetchYoYooHebrewJokes(maxCount = 12) }.getOrDefault(emptyList()) }
                val j4 = async { runCatching { fetchBabaMailHebrewJokes(maxCount = 8) }.getOrDefault(emptyList()) }
                QuadJokes(j1.await(), j2.await(), j3.await(), j4.await())
            }

            val interleaved = buildList<ComedyLiveJoke> {
                val maxLen = maxOf(bdihotJson.size, bdihotWpApi.size, yoYooList.size, babaList.size)
                for (i in 0 until maxLen) {
                    bdihotJson.getOrNull(i)?.let(::add)
                    yoYooList.getOrNull(i)?.let(::add)
                    bdihotWpApi.getOrNull(i)?.let(::add)
                    babaList.getOrNull(i)?.let(::add)
                }
            }
                .filter { it.setup.any { ch -> ch in '\u0590'..'\u05FF' } }
                .distinctBy { it.setup.take(45) }

            val fresh = interleaved.filter { it.id !in seenIds }
            val chosen = if (fresh.isNotEmpty()) fresh else interleaved

            return@withContext if (chosen.isNotEmpty()) {
                chosen.forEach { seenIds.add(it.id) }
                if (seenIds.size > 500) seenIds.clear()
                chosen.take(20)
            } else {
                fallbackLocalJokes(isEn = false)
            }
        }

        // 100% NATIVE ENGLISH SOURCES ONLY
        val (officialList, jokeApiList, dadList) = coroutineScope {
            val offJob = async { runCatching { fetchOfficialJokeApiBatch() }.getOrDefault(emptyList()) }
            val jApiJob = async { runCatching { fetchJokeApiV2Batch() }.getOrDefault(emptyList()) }
            val dadJob = async { runCatching { fetchIcanHazDadJokesBatch() }.getOrDefault(emptyList()) }
            Triple(offJob.await(), jApiJob.await(), dadJob.await())
        }

        val globalPool = buildList<ComedyLiveJoke> {
            val maxLen = maxOf(officialList.size, jokeApiList.size, dadList.size)
            for (i in 0 until maxLen) {
                officialList.getOrNull(i)?.let(::add)
                jokeApiList.getOrNull(i)?.let(::add)
                dadList.getOrNull(i)?.let(::add)
            }
        }.distinctBy { it.setup.lowercase(Locale.ROOT).take(45) }

        val freshEn = globalPool.filter { it.id !in seenIds }
        val chosenEn = if (freshEn.isNotEmpty()) freshEn else globalPool

        if (chosenEn.isNotEmpty()) {
            chosenEn.forEach { seenIds.add(it.id) }
            if (seenIds.size > 500) seenIds.clear()
            chosenEn.take(20)
        } else {
            fallbackLocalJokes(isEn = true)
        }
    }

    private data class QuadJokes(
        val a: List<ComedyLiveJoke>,
        val b: List<ComedyLiveJoke>,
        val c: List<ComedyLiveJoke>,
        val d: List<ComedyLiveJoke>
    )

    private val hebrewQuestionStarters = listOf(
        "מתי ", "למה ", "איך ", "מה ", "מי ", "איפה ", "כמה ", "מדוע ", "איזה ", "לאן ", "האם ", "כיצד "
    )

    // 3rd-person story/teaser openings that are NEVER a short riddle answer!
    private val storyOpenerPrefixes = listOf(
        "הבעל ", "בעל ", "איש ", "אישה ", "גבר ", "זוג ", "שני ", "שתי ", "פעם ",
        "בוקר ", "יום ", "ילד ", "ילדה ", "רופא ", "מורה ", "שוטר ", "חייל ", "בלונדינית ",
        "על שתי ", "על שני ", "על איש ", "על בעל ", "על זוג ", "על גבר ", "על אישה ",
        "שאלות מיותרות ", "תהליך ", "ממציא ", "שועל ", "פורטוגלי "
    )

    private val truncationMarkers = listOf(
        "[...]", "[…]", "[&#8230;]", "המשך לקרוא", "קרא עוד", "לקריאת הבדיחה",
        "לצפייה בבדיחה", "לחץ כאן להמשך", "להמשך הבדיחה", "הפוסט ", "הופיע לראשונה"
    )

    private fun looksLikeHebrewQuestion(text: String): Boolean {
        val t = text.trim()
        if (t.isBlank()) return false
        return t.endsWith("?") || hebrewQuestionStarters.any { t.startsWith(it) }
    }

    private fun looksLikeStoryOpenerOrTeaser(text: String): Boolean {
        val t = text.trim()
        if (storyOpenerPrefixes.any { t.startsWith(it) }) return true
        // Editorial summary/teaser pattern: "הבעל שואל את אשתו..." / "בעלה שסיפר לכולם..." with no dialogue/answer
        val hasTeaserVerb = listOf("שואל את", "שואלת את", "שואלים את", "שניסו להסביר", "שסיפר לכולם", "החלה להרהר")
            .any { t.contains(it) }
        val hasDialogueOrMultipleSentences = t.contains('"') || t.contains('״') || t.contains('\n') ||
            t.count { it == '.' || it == '?' || it == '!' } >= 2
        if (hasTeaserVerb && !hasDialogueOrMultipleSentences && t.length <= 130) return true
        return false
    }

    private fun looksTruncatedRawHtmlOrText(raw: String): Boolean {
        val t = raw.trim()
        if (t.isBlank()) return true
        val low = t.lowercase(Locale.ROOT)
        if (truncationMarkers.any { low.contains(it) }) return true
        if (t.endsWith("[...]") || t.endsWith("[…]") || t.endsWith("&#8230;")) return true
        // Trailing ellipsis on a short single-paragraph snippet is almost always a cut-off preview
        if ((t.endsWith("...") || t.endsWith("…")) && t.length < 110 && !t.contains('\n')) return true
        return false
    }

    private fun isUnansweredQuestionOnly(setup: String, punchline: String): Boolean {
        if (punchline.isNotBlank()) return false
        val t = setup.trim()
        if (t.contains('\n')) return false
        if (t.endsWith("?")) return true
        if (t.length <= 80 && hebrewQuestionStarters.any { t.startsWith(it) }) return true
        // Single-sentence 3rd-person summary teaser (like "הבעל שואל את אישתו מה היא הכינה לאכול היום")
        if (looksLikeStoryOpenerOrTeaser(t) && t.length <= 125 && !t.contains('\n') && !t.contains('"') && !t.contains('״')) {
            return true
        }
        return false
    }

    private val nonJokeClassKeywords = listOf(
        "tag", "cat", "menu", "nav", "link", "list", "sidebar", "footer", "header",
        "related", "share", "pager", "paging", "breadcrumb", "meta", "info", "label",
        "chip", "pill", "cloud", "topic", "subject", "search", "filter", "button", "btn",
        "title", "author", "date", "rating", "comment", "social", "ad_", "banner", "excerpt", "summary"
    )

    private val nonJokeHtmlMarkers = listOf(
        "<ul", "<ol", "<li", "<nav", "<select", "<option", "<form", "<input",
        "<button", "<table", "<script", "<style", "<iframe"
    )

    private val sentencePunctuationChars = setOf('.', '?', '!', ',', ':', '"', '\'', '״', '׳', '–', '—', '-')

    private fun isHtmlNavigationOrTagCloud(classAttr: String, rawFragment: String): Boolean {
        val clsLow = classAttr.lowercase(Locale.ROOT)
        if (clsLow.isNotBlank() && nonJokeClassKeywords.any { clsLow.contains(it) }) return true
        val fragLow = rawFragment.lowercase(Locale.ROOT)
        if (nonJokeHtmlMarkers.any { fragLow.contains(it) }) return true
        // Category/tag clouds contain multiple hyperlinks; real joke text has 0 (or at most 1) link
        val anchorCount = Regex("<a\\b", RegexOption.IGNORE_CASE).findAll(rawFragment).count()
        if (anchorCount >= 2) return true
        return false
    }

    private fun looksLikeTagOrCategoryList(text: String): Boolean {
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.size < 3) return false

        val punctCount = text.count { it in sentencePunctuationChars }
        val totalWords = lines.sumOf { ln -> ln.split(Regex("\\s+")).count { it.isNotBlank() } }
        val avgWordsPerLine = totalWords.toDouble() / lines.size.toDouble()

        val tagLikeLines = lines.count { ln ->
            val words = ln.split(Regex("\\s+")).count { it.isNotBlank() }
            val hasPunct = ln.any { it in sentencePunctuationChars }
            words <= 2 && ln.length <= 24 && !hasPunct
        }

        // Classic vertical tag/category cloud (like "בדיחה קצרה\nפסיכולוג\nלימודים\nמקצועות...")
        if (lines.size >= 4 && tagLikeLines.toDouble() / lines.size.toDouble() >= 0.55) return true
        if (lines.size >= 4 && avgWordsPerLine <= 2.25 && punctCount <= 1) return true
        if (lines.size >= 3 && punctCount == 0 && avgWordsPerLine < 2.6) return true
        if (lines.firstOrNull() in setOf("בדיחה קצרה", "בדיחות קצרות", "בדיחות קרש", "בדיחות אבא", "תגיות", "קטגוריות") && punctCount == 0) {
            return true
        }
        return false
    }

    private fun isCleanHebrewJoke(text: String): Boolean {
        val clean = text.trim()
        // Allow complete story jokes up to 1,600 chars so full jokes are never dropped!
        if (clean.length !in 14..1600) return false
        val heChars = clean.count { it in '\u0590'..'\u05FF' }
        if (heChars < 8) return false
        val low = clean.lowercase(Locale.ROOT)
        if (blockedHeTerms.any { low.contains(it) }) return false
        if (looksTruncatedRawHtmlOrText(clean)) return false
        if (looksLikeTagOrCategoryList(clean)) return false
        return true
    }

    private fun isCleanHebrewJokePair(setup: String, punchline: String): Boolean {
        val combined = "$setup $punchline".trim()
        if (!isCleanHebrewJoke(combined)) return false
        if (isUnansweredQuestionOnly(setup, punchline)) return false
        return setup.length >= 6
    }

    /**
     * Combines `title` and FULL `body` without ever turning a story headline + story opener into a fake Q&A!
     * - Treats `title` as Setup ONLY when `body` is a genuine short direct answer (not a 3rd-person story or dialogue).
     * - For story jokes (e.g. title="מה הכנת לאכול", body="\"מותק\", פונה הבעל..."), uses the FULL `body` directly!
     */
    private fun composeHebrewTitleAndBody(rawTitle: String, rawBody: String): Pair<String, String>? {
        if (looksTruncatedRawHtmlOrText(rawBody)) return null
        val title = cleanJokeText(rawTitle)
        val body = cleanJokeText(rawBody)
        if (body.isBlank()) return null

        val cleanTitleNorm = title.trimEnd('?', '!', '.', ':', '-', ' ').trim()
        val bodyNorm = body.trim()

        // Case 1: Genuine riddle/keresh where title is the question AND body is a SHORT direct answer (not a story!)
        val bodyIsDirectShortAnswer = bodyNorm.length in 3..115 &&
            !bodyNorm.contains('\n') &&
            !bodyNorm.contains('"') &&
            !bodyNorm.contains('״') &&
            !looksLikeStoryOpenerOrTeaser(bodyNorm) &&
            !looksLikeHebrewQuestion(bodyNorm)

        if (cleanTitleNorm.length in 6..135 &&
            looksLikeHebrewQuestion(title) &&
            bodyIsDirectShortAnswer &&
            !bodyNorm.startsWith(cleanTitleNorm, ignoreCase = true) &&
            !bodyNorm.equals(title, ignoreCase = true)
        ) {
            val formattedSetup = if (title.endsWith("?")) title else "$title?"
            if (isCleanHebrewJokePair(formattedSetup, bodyNorm)) {
                return formattedSetup to bodyNorm
            }
        }

        // Case 2: Body repeats the riddle question at the start, followed by the answer
        if (cleanTitleNorm.length in 6..135 &&
            looksLikeHebrewQuestion(title) &&
            bodyNorm.startsWith(cleanTitleNorm, ignoreCase = true)
        ) {
            val rest = bodyNorm.substring(cleanTitleNorm.length)
                .trimStart('?', '!', ':', '-', '–', '—', '\n', ' ')
                .trim()
            if (rest.length >= 2 && !looksLikeStoryOpenerOrTeaser(rest)) {
                val formattedSetup = if (cleanTitleNorm.endsWith("?")) cleanTitleNorm else "$cleanTitleNorm?"
                if (isCleanHebrewJokePair(formattedSetup, rest)) {
                    return formattedSetup to rest
                }
            }
        }

        // Case 3: Full joke body (riddle or full story) — split cleanly if it has a natural punchline!
        val (s, p) = splitHebrewJoke(bodyNorm)
        if (isCleanHebrewJokePair(s, p)) {
            return s to p
        }
        return null
    }

    private fun decodeHebrewResponseBytes(bytes: ByteArray, contentTypeHeader: String): String {
        val ctLow = contentTypeHeader.lowercase(Locale.ROOT)
        if (ctLow.contains("1255") || ctLow.contains("iso-8859-8")) {
            return runCatching { String(bytes, Charset.forName("windows-1255")) }
                .getOrElse { String(bytes, Charsets.UTF_8) }
        }
        val utf8 = String(bytes, Charsets.UTF_8)
        val utf8He = utf8.count { it in '\u0590'..'\u05FF' }
        val replacementChars = utf8.count { it == '\uFFFD' }
        if (utf8He >= 15 && replacementChars < utf8He / 3) {
            return utf8
        }
        val win1255 = runCatching { String(bytes, Charset.forName("windows-1255")) }.getOrDefault(utf8)
        val winHe = win1255.count { it in '\u0590'..'\u05FF' }
        return if (winHe > utf8He) win1255 else utf8
    }

    // =========================================================================
    // HEBREW SOURCE 1A: אתר הבדיחות Official JSON API (bdihot.co.il/webmasters-json/)
    // Returns FULL untruncated joke content in `joke.content`!
    // =========================================================================
    private suspend fun fetchBdihotRandomJsonBatch(calls: Int): List<ComedyLiveJoke> = coroutineScope {
        (0 until calls).map { idx ->
            async {
                runCatching {
                    val req = Request.Builder()
                        .url("https://www.bdihot.co.il/webmasters-json/?r=${System.nanoTime()}_$idx")
                        .header("User-Agent", CHROME_UA)
                        .header("Accept", "application/json")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val bytes = resp.body?.bytes() ?: return@use null
                        val rawJson = decodeHebrewResponseBytes(bytes, resp.header("Content-Type").orEmpty())
                        val root = JSONObject(rawJson)
                        val jokeObj = root.optJSONObject("joke") ?: root
                        val title = stripHtmlToText(jokeObj.optString("title"))
                        val rawContentHtml = jokeObj.optString("content").ifBlank { jokeObj.optString("text") }
                        if (looksTruncatedRawHtmlOrText(rawContentHtml)) return@use null
                        val content = stripHtmlToText(rawContentHtml)
                        if (blockedHeTerms.any { title.contains(it) || content.contains(it) }) return@use null
                        val (setup, punch) = composeHebrewTitleAndBody(title, content) ?: return@use null
                        ComedyLiveJoke(
                            id = "bdj_${kotlin.math.abs("$setup|$punch".hashCode())}",
                            setup = setup,
                            punchline = punch,
                            sourceName = "אתר הבדיחות",
                            categoryLabel = title.take(24)
                        )
                    }
                }.getOrNull()
            }
        }.awaitAll().filterNotNull().distinctBy { it.id }
    }

    // =========================================================================
    // HEBREW SOURCE 1B: אתר הבדיחות WordPress REST API (FULL `content.rendered`, NEVER excerpts!)
    // =========================================================================
    private fun fetchBdihotWpApiFullBatch(maxItems: Int): List<ComedyLiveJoke> {
        return runCatching {
            val page = 1 + rng.nextInt(18)
            val url = "https://www.bdihot.co.il/wp-json/wp/v2/posts?per_page=15&page=$page&_fields=id,title,content"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", CHROME_UA)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val bytes = resp.body?.bytes() ?: return@use emptyList()
                val raw = decodeHebrewResponseBytes(bytes, resp.header("Content-Type").orEmpty())
                val arr = JSONArray(raw)
                buildList<ComedyLiveJoke> {
                    for (i in 0 until arr.length()) {
                        if (size >= maxItems) break
                        val o = arr.optJSONObject(i) ?: continue
                        val postId = o.optInt("id", i)
                        val title = stripHtmlToText(o.optJSONObject("title")?.optString("rendered").orEmpty())
                        val renderedHtml = o.optJSONObject("content")?.optString("rendered").orEmpty()
                        if (renderedHtml.isBlank() || looksTruncatedRawHtmlOrText(renderedHtml)) continue
                        val cleanBody = stripHtmlToText(renderedHtml)
                        if (blockedHeTerms.any { title.contains(it) || cleanBody.contains(it) }) continue
                        val (setup, punch) = composeHebrewTitleAndBody(title, cleanBody) ?: continue
                        add(
                            ComedyLiveJoke(
                                id = "bdwp_$postId",
                                setup = setup,
                                punchline = punch,
                                sourceName = "אתר הבדיחות",
                                categoryLabel = title.take(24)
                            )
                        )
                    }
                }.shuffled(rng)
            }
        }.getOrDefault(emptyList())
    }

    // =========================================================================
    // HEBREW SOURCE 1C: אתר הבדיחות RSS (STRICTLY `<content:encoded>` or full post page — NEVER `<description>` teaser!)
    // =========================================================================
    private suspend fun fetchBdihotRssFullBatch(maxItems: Int): List<ComedyLiveJoke> = coroutineScope {
        val out = mutableListOf<ComedyLiveJoke>()
        val linksToFetch = mutableListOf<Pair<String, String>>() // (title, postUrl)
        val pickedFeeds = bdihotRssFeeds.shuffled(rng).take(2)

        for ((feedUrl, catLabel) in pickedFeeds) {
            if (out.size >= maxItems) break
            runCatching {
                val req = Request.Builder().url(feedUrl).header("User-Agent", CHROME_UA).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val bytes = resp.body?.bytes() ?: return@use
                    val xml = decodeHebrewResponseBytes(bytes, resp.header("Content-Type").orEmpty())
                    val itemRegex = Regex("<item\\b[^>]*>(.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                    itemRegex.findAll(xml).forEach { m ->
                        val itemXml = m.groupValues[1]
                        val title = stripHtmlToText(extractXmlTag(itemXml, "title"))
                        val contentEncoded = extractXmlTag(itemXml, "content:encoded")
                        val link = extractXmlTag(itemXml, "link").trim()

                        if (contentEncoded.isNotBlank() && !looksTruncatedRawHtmlOrText(contentEncoded)) {
                            val rawBody = stripHtmlToText(contentEncoded)
                            if (!blockedHeTerms.any { title.contains(it) || rawBody.contains(it) }) {
                                composeHebrewTitleAndBody(title, rawBody)?.let { (setup, punch) ->
                                    out.add(
                                        ComedyLiveJoke(
                                            id = "bdrss_${kotlin.math.abs("$setup|$punch".hashCode())}",
                                            setup = setup,
                                            punchline = punch,
                                            sourceName = "אתר הבדיחות",
                                            categoryLabel = catLabel
                                        )
                                    )
                                }
                            }
                        } else if (link.startsWith("http") && !blockedHeTerms.any { title.contains(it) }) {
                            // Never use RSS <description> (it's only a 1-line summary teaser on bdihot.co.il)!
                            // Queue the actual post URL to fetch the real full joke body.
                            linksToFetch.add(title to link)
                        }
                    }
                }
            }
        }

        if (out.size < maxItems && linksToFetch.isNotEmpty()) {
            val fetchedFull = linksToFetch.shuffled(rng).take(5).map { (title, postUrl) ->
                async {
                    runCatching { fetchBdihotFullPostPage(title, postUrl) }.getOrNull()
                }
            }.awaitAll().filterNotNull()
            out.addAll(fetchedFull)
        }

        out.distinctBy { it.id }.shuffled(rng).take(maxItems)
    }

    private fun fetchBdihotFullPostPage(title: String, postUrl: String): ComedyLiveJoke? {
        val req = Request.Builder().url(postUrl).header("User-Agent", CHROME_UA).build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val bytes = resp.body?.bytes() ?: return null
            val html = decodeHebrewResponseBytes(bytes, resp.header("Content-Type").orEmpty())
            val bodyPatterns = listOf(
                Regex("<div[^>]*class=[\"'][^\"']*entry-content[^\"']*[\"'][^>]*>(.*?)</div>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
                Regex("<div[^>]*class=[\"'][^\"']*post-content[^\"']*[\"'][^>]*>(.*?)</div>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            )
            for (pat in bodyPatterns) {
                val m = pat.find(html) ?: continue
                val frag = m.groupValues[1]
                val cleanBody = stripHtmlToText(frag)
                if (blockedHeTerms.any { title.contains(it) || cleanBody.contains(it) }) return null
                val (setup, punch) = composeHebrewTitleAndBody(title, cleanBody) ?: continue
                return ComedyLiveJoke(
                    id = "bdp_${kotlin.math.abs("$setup|$punch".hashCode())}",
                    setup = setup,
                    punchline = punch,
                    sourceName = "אתר הבדיחות",
                    categoryLabel = title.take(24)
                )
            }
            null
        }
    }

    // =========================================================================
    // HEBREW SOURCE 2: יויו בדיחות (yo-yoo.co.il/jokes/mobile.php — Windows-1255!)
    // =========================================================================
    private fun fetchYoYooHebrewJokes(maxCount: Int): List<ComedyLiveJoke> {
        val out = mutableListOf<ComedyLiveJoke>()
        val chosenCats = yoYooCategories.shuffled(rng).take(2)

        for ((encodedCat, catLabel) in chosenCats) {
            if (out.size >= maxCount) break
            runCatching {
                val page = 1 + rng.nextInt(10)
                val sort = if (rng.nextBoolean()) "loved" else "new"
                val url = "https://www.yo-yoo.co.il/jokes/mobile.php?cat=$encodedCat&page=$page&sort=$sort"
                val req = Request.Builder().url(url).header("User-Agent", CHROME_UA).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use
                    val bytes = resp.body?.bytes() ?: return@use
                    val html = decodeHebrewResponseBytes(bytes, resp.header("Content-Type").orEmpty())
                    if (html.length < 250) return@use

                    val extracted = mutableListOf<String>()
                    val blockRegexes = listOf(
                        Regex("<div[^>]*class=[\"']([^\"']*(?:joke|bdiha|content|box|text)[^\"']*)[\"'][^>]*>(.*?)</div>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
                        Regex("<p(?:[^>]*class=[\"']([^\"']*)[\"'])?[^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
                        Regex("<td(?:[^>]*class=[\"']([^\"']*)[\"'])?[^>]*>(.*?)</td>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                    )
                    for (pat in blockRegexes) {
                        pat.findAll(html).forEach { m ->
                            val classAttr = m.groupValues[1]
                            val rawFragment = m.groupValues[2]
                            if (isHtmlNavigationOrTagCloud(classAttr, rawFragment)) return@forEach
                            if (looksTruncatedRawHtmlOrText(rawFragment)) return@forEach
                            val txt = stripHtmlToText(rawFragment)
                            if (isCleanHebrewJoke(txt) &&
                                !txt.contains("תפריט:") &&
                                !txt.contains("בדיחות ראשי") &&
                                !txt.contains("בדיחות מצחיקות וקצרות") &&
                                !txt.contains("מאגר ענק")
                            ) {
                                extracted.add(txt)
                            }
                        }
                        if (extracted.size >= maxCount) break
                    }

                    extracted.distinct().shuffled(rng).forEach { raw ->
                        if (out.size >= maxCount) return@forEach
                        val (setup, punch) = splitHebrewJoke(raw)
                        if (!isCleanHebrewJokePair(setup, punch)) return@forEach
                        out.add(
                            ComedyLiveJoke(
                                id = "yoyoo_${kotlin.math.abs("$setup|$punch".hashCode())}",
                                setup = setup,
                                punchline = punch,
                                sourceName = "יויו בדיחות",
                                categoryLabel = catLabel
                            )
                        )
                    }
                }
            }
        }
        return out.distinctBy { it.id }
    }

    // =========================================================================
    // HEBREW SOURCE 3: בא-במייל בדיחות (baba-mail.co.il/jokes/)
    // =========================================================================
    private fun fetchBabaMailHebrewJokes(maxCount: Int): List<ComedyLiveJoke> {
        return runCatching {
            val skip = rng.nextInt(8) * 30
            val url = if (skip == 0) "https://www.baba-mail.co.il/jokes/" else "https://www.baba-mail.co.il/jokes/default.aspx?skip=$skip"
            val req = Request.Builder().url(url).header("User-Agent", CHROME_UA).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val bytes = resp.body?.bytes() ?: return@use emptyList()
                val html = decodeHebrewResponseBytes(bytes, resp.header("Content-Type").orEmpty())
                val found = mutableListOf<String>()
                val patterns = listOf(
                    Regex("<div[^>]*class=[\"']([^\"']*(?:joke_content|joke_text|joke_body|item_content|content_text)[^\"']*)[\"'][^>]*>(.*?)</div>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)),
                    Regex("<p[^>]*class=[\"']([^\"']*(?:joke_text|joke_body|joke_content|joke)[^\"']*)[\"'][^>]*>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                )
                for (pat in patterns) {
                    pat.findAll(html).forEach { m ->
                        val classAttr = m.groupValues[1]
                        val rawFragment = m.groupValues[2]
                        if (rawFragment.contains("<div", ignoreCase = true)) return@forEach
                        if (isHtmlNavigationOrTagCloud(classAttr, rawFragment)) return@forEach
                        if (looksTruncatedRawHtmlOrText(rawFragment)) return@forEach
                        val txt = stripHtmlToText(rawFragment)
                        if (isCleanHebrewJoke(txt) && !txt.contains("באתר תמצאו בדיחות")) {
                            found.add(txt)
                        }
                    }
                    if (found.size >= maxCount) break
                }
                found.distinct().shuffled(rng).mapNotNull { raw ->
                    val (setup, punch) = splitHebrewJoke(raw)
                    if (!isCleanHebrewJokePair(setup, punch)) null
                    else ComedyLiveJoke(
                        id = "baba_${kotlin.math.abs("$setup|$punch".hashCode())}",
                        setup = setup,
                        punchline = punch,
                        sourceName = "בא-במייל",
                        categoryLabel = "בדיחות"
                    )
                }.take(maxCount)
            }
        }.getOrDefault(emptyList())
    }

    // =========================================================================
    // ENGLISH NATIVE SOURCES (Used ONLY when UI language is English)
    // =========================================================================
    private fun fetchOfficialJokeApiBatch(): List<ComedyLiveJoke> {
        val req = Request.Builder()
            .url("https://official-joke-api.appspot.com/jokes/ten")
            .header("User-Agent", API_UA)
            .header("Accept", "application/json")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONArray(resp.body?.string() ?: return emptyList())
            buildList<ComedyLiveJoke> {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optInt("id", i)
                    val setup = cleanJokeText(o.optString("setup"))
                    val punch = cleanJokeText(o.optString("punchline"))
                    val type = o.optString("type").trim()
                    if (setup.length >= 6 && punch.length >= 2) {
                        add(ComedyLiveJoke("ojapi_$id", setup, punch, "Official Joke API", type.replaceFirstChar { it.uppercase() }))
                    }
                }
            }
        }
    }

    private fun fetchJokeApiV2Batch(): List<ComedyLiveJoke> {
        val url = "https://v2.jokeapi.dev/joke/Any?blacklistFlags=nsfw,religious,political,racist,sexist,explicit&amount=10"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", API_UA)
            .header("Accept", "application/json")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val root = JSONObject(resp.body?.string() ?: return emptyList())
            val arr = root.optJSONArray("jokes") ?: return emptyList()
            buildList<ComedyLiveJoke> {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optInt("id", i)
                    val cat = o.optString("category").trim()
                    val type = o.optString("type").trim()
                    if (type == "twopart") {
                        val setup = cleanJokeText(o.optString("setup"))
                        val deliv = cleanJokeText(o.optString("delivery"))
                        if (setup.length >= 6 && deliv.length >= 2) {
                            add(ComedyLiveJoke("japi_$id", setup, deliv, "JokeAPI", cat))
                        }
                    } else {
                        val single = cleanJokeText(o.optString("joke"))
                        if (single.length >= 10) {
                            val (s, p) = splitHebrewJoke(single)
                            add(ComedyLiveJoke("japi_$id", s, p, "JokeAPI", cat))
                        }
                    }
                }
            }
        }
    }

    private fun fetchIcanHazDadJokesBatch(): List<ComedyLiveJoke> {
        val page = 1 + rng.nextInt(25)
        val req = Request.Builder()
            .url("https://icanhazdadjoke.com/search?limit=12&page=$page")
            .header("User-Agent", API_UA)
            .header("Accept", "application/json")
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val arr = JSONObject(resp.body?.string() ?: return emptyList()).optJSONArray("results") ?: return emptyList()
            buildList<ComedyLiveJoke> {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val raw = cleanJokeText(o.optString("joke"))
                    if (id.isNotBlank() && raw.length >= 10) {
                        val (s, p) = splitHebrewJoke(raw)
                        add(ComedyLiveJoke("dad_$id", s, p, "icanhazdadjoke", "Dad Joke"))
                    }
                }
            }
        }
    }

    private fun fallbackLocalJokes(isEn: Boolean): List<ComedyLiveJoke> =
        SonifyComedyHub.stageJokes.mapIndexed { idx, j ->
            ComedyLiveJoke(
                id = "local_$idx",
                setup = if (isEn) j.setupEn else j.setupHe,
                punchline = if (isEn) j.punchlineEn else j.punchlineHe,
                sourceName = if (isEn) "Offline Stage" else "בדיחת במה",
                categoryLabel = if (isEn) "Stand-Up" else "עברית"
            )
        }.shuffled(rng)

    private fun extractXmlTag(xml: String, tag: String): String {
        val pat = Regex("<$tag[^>]*>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?<\\/$tag>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        return pat.find(xml)?.groupValues?.get(1)?.trim().orEmpty()
    }

    // Splits Q&A, explicit answer-marker, dash-separated, and multi-line Hebrew jokes cleanly into Setup + Punchline!
    private fun splitHebrewJoke(text: String): Pair<String, String> {
        val clean = cleanJokeText(text)

        val ansMatch = Regex("(?:^|\\s|\\n)(?:ה?תשובה|פאנץ['׳]?)\\s*[:\\-–]\\s*", RegexOption.IGNORE_CASE).find(clean)
        if (ansMatch != null && ansMatch.range.first >= 5) {
            val left = clean.substring(0, ansMatch.range.first).trim()
            val right = clean.substring(ansMatch.range.last + 1).trim()
            if (left.length >= 5 && right.length >= 2) return left to right
        }

        val qIdx = clean.indexOf('?')
        if (qIdx in 5..(clean.length - 3)) {
            val left = clean.substring(0, qIdx + 1).trim()
            val right = clean.substring(qIdx + 1).trim()
                .removePrefix("-").removePrefix("–").removePrefix("—").removePrefix(":").trim()
            if (right.length >= 2 && left.length <= 165) return left to right
        }

        val nonEmptyLines = clean.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (nonEmptyLines.size == 2 && nonEmptyLines[0].length <= 165 && nonEmptyLines[1].length >= 2) {
            val l0 = nonEmptyLines[0]
            val l1 = nonEmptyLines[1].removePrefix("-").removePrefix("–").removePrefix("—").trim()
            if (l1.length >= 2) return l0 to l1
        }
        if (nonEmptyLines.size in 3..5 && nonEmptyLines.last().length in 2..150) {
            val setupPart = nonEmptyLines.dropLast(1).joinToString("\n")
            val punchPart = nonEmptyLines.last().removePrefix("-").removePrefix("–").trim()
            if (setupPart.length <= 240 && punchPart.length >= 2) {
                return setupPart to punchPart
            }
        }

        if (hebrewQuestionStarters.any { clean.startsWith(it) }) {
            for (sep in listOf(" - ", " – ", " — ", ": ")) {
                val idx = clean.indexOf(sep)
                if (idx in 6..(clean.length - sep.length - 2)) {
                    val left = clean.substring(0, idx).trim()
                    val right = clean.substring(idx + sep.length).trim()
                    if (left.length <= 135 && right.length >= 2) {
                        val setupQ = if (left.endsWith("?")) left else "$left?"
                        return setupQ to right
                    }
                }
            }
        }

        return clean to ""
    }

    private val namedHtmlEntities = mapOf(
        "quot" to "\"",
        "apos" to "'",
        "amp" to "&",
        "lt" to "<",
        "gt" to ">",
        "nbsp" to " ",
        "ensp" to " ",
        "emsp" to " ",
        "thinsp" to " ",
        "ndash" to "–",
        "mdash" to "—",
        "hellip" to "...",
        "lsquo" to "'",
        "rsquo" to "'",
        "sbquo" to "'",
        "ldquo" to "\"",
        "rdquo" to "\"",
        "bdquo" to "\"",
        "laquo" to "\"",
        "raquo" to "\"",
        "middot" to "·",
        "bull" to "•",
        "rlm" to "",
        "lrm" to "",
        "zwj" to "",
        "zwnj" to "",
        "shy" to ""
    )

    private val numericDecEntityRegex = Regex("&#(\\d{1,7});?")
    private val numericHexEntityRegex = Regex("&#[xX]([0-9a-fA-F]{1,6});?")
    private val namedEntityRegex = Regex("&([a-zA-Z]{2,12});")

    fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        var text = input
        // Up to 2 passes handles double-encoded HTML entities like "&amp;#8230;" -> "&#8230;" -> "..."
        repeat(2) {
            val prev = text
            text = namedEntityRegex.replace(text) { m ->
                val key = m.groupValues[1].lowercase(Locale.ROOT)
                namedHtmlEntities[key] ?: m.value
            }
            text = numericDecEntityRegex.replace(text) { m ->
                val cp = m.groupValues[1].toIntOrNull() ?: return@replace ""
                codePointToDisplayString(cp)
            }
            text = numericHexEntityRegex.replace(text) { m ->
                val cp = m.groupValues[1].toIntOrNull(16) ?: return@replace ""
                codePointToDisplayString(cp)
            }
            if (text == prev) return@repeat
        }
        return text
    }

    private fun codePointToDisplayString(cp: Int): String = when (cp) {
        0x00A0, 0x2002, 0x2003, 0x2009 -> " "
        0x2026 -> "..." // &#8230; horizontal ellipsis
        0x2018, 0x2019, 0x201A -> "'"
        0x201C, 0x201D, 0x201E -> "\""
        0x2013 -> "–"
        0x2014 -> "—"
        0x00AD, 0x200B, 0x200C, 0x200D, 0x200E, 0x200F, 0xFEFF -> ""
        in 32..0x10FFFF -> runCatching { String(Character.toChars(cp)) }.getOrDefault("")
        else -> ""
    }

    private fun cleanJokeText(raw: String): String = decodeHtmlEntities(raw)
        .replace("\u00A0", " ")
        .replace(Regex("[\u200B\u200C\u200D\uFEFF]"), "")
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    private fun stripHtmlToText(rawHtml: String): String {
        val noTags = rawHtml
            .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
            .replace(Regex("<[^>]+>"), " ")
        return decodeHtmlEntities(noTags)
            .replace("\u00A0", " ")
            .replace(Regex("[\u200B\u200C\u200D\uFEFF]"), "")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex("\\n\\s+"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }
}

// OmniBeat — Every Sound. One Place.
