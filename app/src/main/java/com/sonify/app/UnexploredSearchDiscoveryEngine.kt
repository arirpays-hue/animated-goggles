package com.sonify.app

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

data class UnexploredGenreBlueprint(
    val id: String,
    val hashtagHe: String,
    val hashtagEn: String,
    val titleHe: String,
    val titleEn: String,
    val searchQuery: String,
    val accentHex: Long,
    val secondaryHex: Long,
    val fingerprintKeywords: List<String>
) {
    fun hashtag(isEn: Boolean): String = if (isEn) hashtagEn else hashtagHe
    fun displayTitle(isEn: Boolean): String = if (isEn) titleEn else titleHe
}

data class UnexploredSampleCard(
    val genreId: String,
    val hashtagHe: String,
    val hashtagEn: String,
    val titleHe: String,
    val titleEn: String,
    val query: String,
    val accentHex: Long,
    val secondaryHex: Long,
    val coverArtworkUrl: String = "",
    val sampleArtist: String = "",
    val sampleTitle: String = ""
) {
    fun hashtag(isEn: Boolean): String = if (isEn) hashtagEn else hashtagHe
    fun displayTitle(isEn: Boolean): String = if (isEn) titleEn else titleHe
}

data class UnexploredDiscoveryState(
    val cards: List<UnexploredSampleCard> = emptyList(),
    val generatedAtMs: Long = 0L,
    val isRefreshing: Boolean = false
)

/**
 * Unexplored Genres & 6-Hour Auto-Refreshing Song Samples Discovery Engine:
 * - Analyzes the listener's full footprint (liked songs, recent history, playlists, followed artists, stats)
 *   to identify genres and musical scenes the user DOES NOT listen to at all.
 * - Picks a diverse 6-card set strictly from unexplored genres (rotating every 6 hours without repeating
 *   the previous 6-hour batch!) and resolves real genre-authentic artwork + sample tracks.
 */
object UnexploredSearchDiscoveryEngine {

    private const val STORE_DIR = "sonify_unexplored_discovery"
    private const val STORE_FILE = "unexplored_6h_v1.json"
    const val REFRESH_INTERVAL_MS: Long = 6L * 60L * 60L * 1000L // Exact 6 hours
    private const val CARDS_PER_ROTATION = 6

    private val _state = MutableStateFlow(UnexploredDiscoveryState())
    val state: StateFlow<UnexploredDiscoveryState> = _state.asStateFlow()

    // Pre-resolved sample tracks per query so tapping a card opens its samples immediately across the 2D carousel!
    private val preloadedTracksByQuery = ConcurrentHashMap<String, Pair<List<Track>, Long>>()
    @Volatile private var previousBatchIds: Set<String> = emptySet()
    @Volatile private var loadedFromDisk = false

    val genreCatalog: List<UnexploredGenreBlueprint> = listOf(
        UnexploredGenreBlueprint(
            id = "jazz",
            hashtagHe = "#ג'אז",
            hashtagEn = "#jazz",
            titleHe = "ג'אז קלאסי ומודרני",
            titleEn = "Jazz Classics",
            searchQuery = "Miles Davis John Coltrane Chet Baker jazz",
            accentHex = 0xFF1D4E89,
            secondaryHex = 0xFF0A192F,
            fingerprintKeywords = listOf("jazz", "ג'אז", "miles davis", "coltrane", "chet baker", "bill evans", "ella fitzgerald", "nina simone", "frank sinatra", "louis armstrong", "sax", "bebop", "swing")
        ),
        UnexploredGenreBlueprint(
            id = "bossa_nova",
            hashtagHe = "#בוסה נובה",
            hashtagEn = "#bossanova",
            titleHe = "בוסה נובה וברזיל",
            titleEn = "Bossa Nova",
            searchQuery = "Antonio Carlos Jobim Joao Gilberto bossa nova",
            accentHex = 0xFF00796B,
            secondaryHex = 0xFF062925,
            fingerprintKeywords = listOf("bossa", "בוסה", "jobim", "gilberto", "brazil", "samba", "סמבה", "ברזיל", "stan getz", "astrud")
        ),
        UnexploredGenreBlueprint(
            id = "reggae",
            hashtagHe = "#רגאיי",
            hashtagEn = "#reggae",
            titleHe = "רגאיי ודאב",
            titleEn = "Reggae & Dub",
            searchQuery = "Bob Marley Damian Marley UB40 reggae hits",
            accentHex = 0xFF2E7D32,
            secondaryHex = 0xFF102A12,
            fingerprintKeywords = listOf("reggae", "רגאיי", "bob marley", "marley", "dub", "dancehall", "ub40", "sean paul", "shaggy", "chronixx", "התקווה 6")
        ),
        UnexploredGenreBlueprint(
            id = "classical",
            hashtagHe = "#קלאסי",
            hashtagEn = "#classical",
            titleHe = "מוזיקה קלאסית ופסנתר",
            titleEn = "Classical & Piano",
            searchQuery = "Ludovico Einaudi Chopin Debussy piano classical",
            accentHex = 0xFF5D4037,
            secondaryHex = 0xFF1E1310,
            fingerprintKeywords = listOf("classical", "קלאסי", "piano", "פסנתר", "chopin", "mozart", "beethoven", "bach", "vivaldi", "debussy", "einaudi", "orchestra", "symphony", "cello", "violin")
        ),
        UnexploredGenreBlueprint(
            id = "blues",
            hashtagHe = "#בלוז",
            hashtagEn = "#blues",
            titleHe = "בלוז ונשמה",
            titleEn = "Blues Essentials",
            searchQuery = "B.B. King Gary Clark Jr Stevie Ray Vaughan blues",
            accentHex = 0xFF1565C0,
            secondaryHex = 0xFF091B3A,
            fingerprintKeywords = listOf("blues", "בלוז", "b.b. king", "bb king", "muddy waters", "eric clapton", "stevie ray vaughan", "gary moore", "john mayer", "joe bonamassa")
        ),
        UnexploredGenreBlueprint(
            id = "funk_soul",
            hashtagHe = "#פאנק וסול",
            hashtagEn = "#funksoul",
            titleHe = "פאנק וסול",
            titleEn = "Funk & Soul",
            searchQuery = "Earth Wind Fire Stevie Wonder Anderson Paak funk soul",
            accentHex = 0xFFE65100,
            secondaryHex = 0xFF331200,
            fingerprintKeywords = listOf("funk", "soul", "פאנק", "סול", "stevie wonder", "james brown", "earth wind", "marvin gaye", "aretha", "vulfpeck", "anderson paak", "silk sonic", "jacksons", "מרסדס בנד")
        ),
        UnexploredGenreBlueprint(
            id = "metal",
            hashtagHe = "#מטאל",
            hashtagEn = "#metal",
            titleHe = "רוק כבד ומטאל",
            titleEn = "Heavy Metal",
            searchQuery = "Metallica Iron Maiden System of a Down metal hits",
            accentHex = 0xFF8E2424,
            secondaryHex = 0xFF1E0808,
            fingerprintKeywords = listOf("metal", "מטאל", "metallica", "iron maiden", "slipknot", "system of a down", "megadeth", "black sabbath", "avenged sevenfold", "rammstein", "disturbed", "korn", "bring me the horizon")
        ),
        UnexploredGenreBlueprint(
            id = "country",
            hashtagHe = "#קאנטרי",
            hashtagEn = "#country",
            titleHe = "קאנטרי מודרני וקלאסי",
            titleEn = "Country Roads",
            searchQuery = "Chris Stapleton Zach Bryan Morgan Wallen Luke Combs country",
            accentHex = 0xFFAD6A1F,
            secondaryHex = 0xFF281706,
            fingerprintKeywords = listOf("country", "קאנטרי", "chris stapleton", "zach bryan", "morgan wallen", "luke combs", "johnny cash", "dolly parton", "shania twain", "willie nelson", "kacey musgraves")
        ),
        UnexploredGenreBlueprint(
            id = "latin",
            hashtagHe = "#לטיני",
            hashtagEn = "#latin",
            titleHe = "לטיני ורגאטון",
            titleEn = "Latin & Reggaeton",
            searchQuery = "Bad Bunny Karol G Feid J Balvin latin hits",
            accentHex = 0xFFD81B60,
            secondaryHex = 0xFF310718,
            fingerprintKeywords = listOf("latin", "לטיני", "reggaeton", "רגאטון", "bad bunny", "karol g", "j balvin", "maluma", "daddy yankee", "ozuna", "feid", "shakira", "rosalia", "salsa", "bachata")
        ),
        UnexploredGenreBlueprint(
            id = "afrobeats",
            hashtagHe = "#אפרוביטס",
            hashtagEn = "#afrobeats",
            titleHe = "אפרוביטס",
            titleEn = "Afrobeats",
            searchQuery = "Burna Boy Rema Wizkid Tems Ayra Starr afrobeats",
            accentHex = 0xFFF57F17,
            secondaryHex = 0xFF2D1803,
            fingerprintKeywords = listOf("afrobeat", "afro", "אפרוביט", "burna boy", "rema", "wizkid", "tems", "davido", "ayra starr", "ckay", "asake", "amapiano")
        ),
        UnexploredGenreBlueprint(
            id = "kpop",
            hashtagHe = "#קיי פופ",
            hashtagEn = "#kpop",
            titleHe = "קיי-פופ",
            titleEn = "K-Pop Hits",
            searchQuery = "NewJeans Stray Kids BLACKPINK BTS Jungkook kpop",
            accentHex = 0xFF8E24AA,
            secondaryHex = 0xFF22072B,
            fingerprintKeywords = listOf("kpop", "k-pop", "קיי פופ", "bts", "blackpink", "newjeans", "stray kids", "twice", "seventeen", "jungkook", "aespa", "le sserafim", "ive", "exo")
        ),
        UnexploredGenreBlueprint(
            id = "synthwave",
            hashtagHe = "#סינת'ווייב",
            hashtagEn = "#synthwave",
            titleHe = "סינת'ווייב ורטרו 80s",
            titleEn = "Synthwave & Retrowave",
            searchQuery = "The Midnight Kavinsky Carpenter Brut synthwave",
            accentHex = 0xFF6A1B9A,
            secondaryHex = 0xFF150628,
            fingerprintKeywords = listOf("synthwave", "retrowave", "סינת", "kavinsky", "the midnight", "gunship", "pertubator", "carpenter brut", "timecop1983", "vaporwave", "outrun")
        ),
        UnexploredGenreBlueprint(
            id = "deep_house",
            hashtagHe = "#דיפ האוס",
            hashtagEn = "#deephouse",
            titleHe = "דיפ האוס ואלקטרוני",
            titleEn = "Deep & Melodic House",
            searchQuery = "Rufus Du Sol Fred again Anyma Keinemusik house",
            accentHex = 0xFF00838F,
            secondaryHex = 0xFF032327,
            fingerprintKeywords = listOf("house", "האוס", "techno", "טכנו", "edm", "electronic", "rufus du sol", "fred again", "keinemusik", "anyma", "peggy gou", "disclosure", "dom dolla", "calvin harris", "david guetta", "martin garrix")
        ),
        UnexploredGenreBlueprint(
            id = "psytrance",
            hashtagHe = "#טראנס",
            hashtagEn = "#trance",
            titleHe = "טראנס ופסייטראנס",
            titleEn = "Psytrance & Trance",
            searchQuery = "Vini Vici Infected Mushroom Astrix Armin van Buuren trance",
            accentHex = 0xFF3949AB,
            secondaryHex = 0xFF0B1033,
            fingerprintKeywords = listOf("trance", "psytrance", "טראנס", "vini vici", "infected mushroom", "astrix", "bliss", "armin van buuren", "tiesto", "skazi", "captain hook")
        ),
        UnexploredGenreBlueprint(
            id = "indie_folk",
            hashtagHe = "#אינדי פולק",
            hashtagEn = "#indiefolk",
            titleHe = "אינדי פולק אקוסטי",
            titleEn = "Indie Folk",
            searchQuery = "Bon Iver Fleet Foxes Noah Kahan Phoebe Bridgers folk",
            accentHex = 0xFF4E6E58,
            secondaryHex = 0xFF111D15,
            fingerprintKeywords = listOf("folk", "פולק", "indie", "אינדי", "bon iver", "fleet foxes", "noah kahan", "phoebe bridgers", "hozier", "lumineers", "mumford", "vance joy", "sufjan", "lord huron")
        ),
        UnexploredGenreBlueprint(
            id = "ambient",
            hashtagHe = "#אמביינט",
            hashtagEn = "#ambient",
            titleHe = "אמביינט וצ'יל אלקטרוני",
            titleEn = "Ambient & Downtempo",
            searchQuery = "Tycho Bonobo Nils Frahm Olafur Arnalds ambient",
            accentHex = 0xFF37474F,
            secondaryHex = 0xFF0D1418,
            fingerprintKeywords = listOf("ambient", "אמביינט", "lofi", "lo-fi", "לופי", "tycho", "bonobo", "nils frahm", "olafur arnalds", "brian eno", "downtempo", "chillhop")
        ),
        UnexploredGenreBlueprint(
            id = "israeli_rock",
            hashtagHe = "#רוק ישראלי",
            hashtagEn = "#israelirock",
            titleHe = "רוק ישראלי",
            titleEn = "Israeli Rock",
            searchQuery = "משינה היהודים ברי סחרוף מוניקה סקס רוק ישראלי",
            accentHex = 0xFFC62828,
            secondaryHex = 0xFF280909,
            fingerprintKeywords = listOf("רוק ישראלי", "משינה", "היהודים", "ברי סחרוף", "מוניקה סקס", "אביב גפן", "איפה הילד", "הדג נחש", "כנסיית השכל", "שייגעצ", "אלג'יר", "פורטיס")
        ),
        UnexploredGenreBlueprint(
            id = "zemer_ivri",
            hashtagHe = "#זמר עברי",
            hashtagEn = "#hebrewclassics",
            titleHe = "זמר עברי וקלאסיקות",
            titleEn = "Hebrew Classics",
            searchQuery = "אריק איינשטיין שלמה ארצי יהודית רביץ גידי גוב זמר עברי",
            accentHex = 0xFF0277BD,
            secondaryHex = 0xFF052035,
            fingerprintKeywords = listOf("זמר עברי", "אריק איינשטיין", "שלמה ארצי", "יהודית רביץ", "גידי גוב", "שלום חנוך", "כוורת", "מתי כספי", "חוה אלברשטיין", "יהורם גאון", "עפרה חזה", "נעמי שמר")
        ),
        UnexploredGenreBlueprint(
            id = "mizrahi",
            hashtagHe = "#מזרחית",
            hashtagEn = "#mizrahi",
            titleHe = "מזרחית וים תיכוני",
            titleEn = "Mizrahi & Mediterranean",
            searchQuery = "אייל גולן עומר אדם פאר טסי אושר כהן עדן חסון מזרחית",
            accentHex = 0xFFBF360C,
            secondaryHex = 0xFF2D0D04,
            fingerprintKeywords = listOf("מזרחית", "ים תיכוני", "אייל גולן", "עומר אדם", "פאר טסי", "אושר כהן", "עדן חסון", "איתי לוי", "משה פרץ", "עדן בן זקן", "אודיה", "ליאור נרקיס", "דודו אהרון", "שרית חדד", "זוהר ארגוב")
        ),
        UnexploredGenreBlueprint(
            id = "israeli_hiphop",
            hashtagHe = "#היפ הופ ישראלי",
            hashtagEn = "#israelihiphop",
            titleHe = "היפ הופ וראפ ישראלי",
            titleEn = "Israeli Hip-Hop",
            searchQuery = "טונה רביד פלוטניק ג'ימבו ג'יי פלד שחר סאול ראפ ישראלי",
            accentHex = 0xFF4527A0,
            secondaryHex = 0xFF13092D,
            fingerprintKeywords = listOf("ראפ ישראלי", "היפ הופ ישראלי", "טונה", "רביד פלוטניק", "נצ'י נצ'", "ג'ימבו ג'יי", "פלד", "שחר סאול", "נורוז", "סטטיק", "יסמין מועלם", "כהן", "סאבלימינל")
        ),
        UnexploredGenreBlueprint(
            id = "rnb_neosoul",
            hashtagHe = "#R&B",
            hashtagEn = "#rnb",
            titleHe = "R&B וניאו-סול",
            titleEn = "R&B & Neo-Soul",
            searchQuery = "Frank Ocean SZA Daniel Caesar Brent Faiyaz H.E.R. R&B",
            accentHex = 0xFF6D1B7B,
            secondaryHex = 0xFF1D0721,
            fingerprintKeywords = listOf("r&b", "rnb", "frank ocean", "sza", "daniel caesar", "brent faiyaz", "the weeknd", "usher", "alicia keys", "khalid", "summer walker", "bryson tiller", "giveon")
        ),
        UnexploredGenreBlueprint(
            id = "punk_alt",
            hashtagHe = "#פאנק רוק",
            hashtagEn = "#punkrock",
            titleHe = "פאנק ואלטרנטיב",
            titleEn = "Punk & Alt",
            searchQuery = "Green Day Blink-182 Paramore My Chemical Romance punk rock",
            accentHex = 0xFFAD1457,
            secondaryHex = 0xFF2B0516,
            fingerprintKeywords = listOf("punk", "green day", "blink-182", "blink 182", "paramore", "my chemical romance", "fall out boy", "offspring", "sum 41", "ramones", "nirvana", "foo fighters", "arctic monkeys", "imagine dragons", "linkin park")
        ),
        UnexploredGenreBlueprint(
            id = "jpop_anime",
            hashtagHe = "#ג'יי פופ",
            hashtagEn = "#jpop",
            titleHe = "ג'יי-פופ ואנימה",
            titleEn = "J-Pop & City Pop",
            searchQuery = "YOASOBI Fujii Kaze Kenshi Yonezu Tatsuro Yamashita jpop",
            accentHex = 0xFF00695C,
            secondaryHex = 0xFF05201D,
            fingerprintKeywords = listOf("jpop", "j-pop", "anime", "אנימה", "yoasobi", "fujii kaze", "kenshi yonezu", "ado", "lisa", "city pop", "eve", "vaundy", "arcane", "cyberpunk")
        ),
        UnexploredGenreBlueprint(
            id = "world_flamenco",
            hashtagHe = "#מוזיקת עולם",
            hashtagEn = "#flamenco",
            titleHe = "פלאמנקו ומוזיקת עולם",
            titleEn = "Flamenco & World",
            searchQuery = "Gipsy Kings Paco de Lucia Buena Vista Social Club flamenco",
            accentHex = 0xFF8D4E15,
            secondaryHex = 0xFF261404,
            fingerprintKeywords = listOf("flamenco", "פלאמנקו", "gipsy kings", "paco de lucia", "buena vista", "world music", "מוזיקת עולם", "greek", "יווני", "arabic", "ערבי", "celtic", "אירי", "spanish guitar")
        )
    )

    private fun storeFile(context: Context): File {
        val dir = File(context.applicationContext.filesDir, STORE_DIR)
        if (!dir.exists()) dir.mkdirs()
        return File(dir, STORE_FILE)
    }

    fun getCachedTracksForQuery(query: String): List<Track>? {
        val hit = preloadedTracksByQuery[query.trim().lowercase()] ?: return null
        return if ((System.currentTimeMillis() - hit.second) < REFRESH_INTERVAL_MS && hit.first.isNotEmpty()) {
            hit.first
        } else null
    }

    fun cacheTracksForQuery(query: String, tracks: List<Track>) {
        if (query.isBlank() || tracks.isEmpty()) return
        preloadedTracksByQuery[query.trim().lowercase()] = tracks to System.currentTimeMillis()
    }

    fun formatNextRefreshRemaining(generatedAtMs: Long, isEn: Boolean, nowMs: Long = System.currentTimeMillis()): String {
        if (generatedAtMs <= 0L) return if (isEn) "Updates every 6h" else "מתרענן כל 6 שע׳"
        val remMs = ((generatedAtMs + REFRESH_INTERVAL_MS) - nowMs).coerceAtLeast(0L)
        if (remMs < 60_000L) return if (isEn) "Refreshing now" else "מתרענן כעת"
        val remMin = (remMs / 60_000L).toInt()
        return if (remMin < 60) {
            if (isEn) "Refreshes in ${remMin}m" else "מתרענן בעוד $remMin דק׳"
        } else {
            val hrs = ((remMin + 29) / 60).coerceAtLeast(1)
            if (isEn) "Refreshes in ${hrs}h" else "מתרענן בעוד $hrs שע׳"
        }
    }

    /**
     * Scores every genre in `genreCatalog` against ALL of the user's listening history.
     * Score == 0 means the user has NEVER listened to this genre!
     */
    fun analyzeListenedGenreScores(state: UiState): Map<String, Int> {
        val scores = HashMap<String, Int>(genreCatalog.size)
        genreCatalog.forEach { scores[it.id] = 0 }

        val corpus = ArrayList<Pair<String, Int>>()
        state.likedTracks.forEach { t ->
            if (!t.isPodcastOrAudiobook) {
                corpus.add("${t.title} ${t.artist} ${t.album}".lowercase() to 3)
            }
        }
        state.recentTracks.forEach { t ->
            if (!t.isPodcastOrAudiobook) {
                corpus.add("${t.title} ${t.artist} ${t.album}".lowercase() to 2)
            }
        }
        state.playlists.filterNot { it.excludeFromTaste }.forEach { pl ->
            corpus.add("${pl.name} ${pl.description}".lowercase() to 2)
            pl.tracks.take(40).forEach { t ->
                if (!t.isPodcastOrAudiobook) {
                    corpus.add("${t.title} ${t.artist}".lowercase() to 1)
                }
            }
        }
        state.followedArtists.forEach { a -> corpus.add(a.lowercase() to 4) }
        state.stats.artistPlayCounts.forEach { (artist, plays) ->
            if (plays > 0) corpus.add(artist.lowercase() to plays.coerceAtMost(8))
        }

        if (corpus.isEmpty()) return scores

        for (genre in genreCatalog) {
            var total = 0
            for ((text, weight) in corpus) {
                if (genre.fingerprintKeywords.any { kw -> text.contains(kw) }) {
                    total += weight
                }
            }
            scores[genre.id] = total
        }
        return scores
    }

    /**
     * Picks `CARDS_PER_ROTATION` genres the user DOES NOT listen to at all (score == 0),
     * rotating away from `previousBatchIds` every 6 hours so the Search shelf always feels genuinely fresh!
     */
    private fun pickUnexploredGenres(state: UiState, seedBucket: Long): List<UnexploredGenreBlueprint> {
        val scores = analyzeListenedGenreScores(state)
        val sortedByUnheard = genreCatalog.sortedBy { scores[it.id] ?: 0 }

        // Tier 1: Strictly unheard genres (score == 0) that weren't shown in the last 6-hour batch
        val strictlyUnheard = sortedByUnheard.filter { (scores[it.id] ?: 0) == 0 }
        val freshUnheard = strictlyUnheard.filterNot { it.id in previousBatchIds }

        val rng = java.util.Random(seedBucket * 31_337L + 17L)
        val picked = mutableListOf<UnexploredGenreBlueprint>()

        fun addShuffledFrom(pool: List<UnexploredGenreBlueprint>) {
            val copy = pool.toMutableList()
            copy.shuffle(rng)
            for (g in copy) {
                if (picked.size >= CARDS_PER_ROTATION) break
                if (picked.none { it.id == g.id }) picked.add(g)
            }
        }

        addShuffledFrom(freshUnheard)
        if (picked.size < CARDS_PER_ROTATION) {
            addShuffledFrom(strictlyUnheard)
        }
        if (picked.size < CARDS_PER_ROTATION) {
            // Only if user has listened to almost every genre, pick the lowest-scored genres not in previous batch
            val leastHeardFresh = sortedByUnheard.filterNot { it.id in previousBatchIds }.take(10)
            addShuffledFrom(leastHeardFresh)
        }
        if (picked.size < CARDS_PER_ROTATION) {
            addShuffledFrom(sortedByUnheard)
        }
        return picked.take(CARDS_PER_ROTATION)
    }

    fun ensureLoadedSync(context: Context): UnexploredDiscoveryState {
        if (loadedFromDisk && _state.value.cards.isNotEmpty()) return _state.value
        val disk = loadFromDisk(context)
        loadedFromDisk = true
        if (disk != null) {
            _state.value = disk
        }
        return _state.value
    }

    /**
     * Checks if 6 hours have elapsed (or if no valid unexplored cards exist yet, or if a previously
     * shown genre is now actively listened to by the user). If so, builds & persists a fresh batch
     * of unexplored genres with REAL genre-authentic sample artwork!
     */
    suspend fun ensureFreshEvery6Hours(
        context: Context,
        state: UiState,
        repo: StreamRepository,
        forceRefresh: Boolean = false
    ) = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val current = ensureLoadedSync(appCtx)
        val now = System.currentTimeMillis()
        val ageMs = (now - current.generatedAtMs).coerceAtLeast(0L)
        val isTimeExpired = current.generatedAtMs <= 0L || ageMs >= REFRESH_INTERVAL_MS

        // Also refresh if any currently displayed card became a genre the user now listens to heavily
        val scores = analyzeListenedGenreScores(state)
        val currentHasListenedGenre = current.cards.isNotEmpty() &&
            current.cards.any { (scores[it.genreId] ?: 0) >= 6 }

        val needsNewBatch = forceRefresh ||
            current.cards.size < 3 ||
            isTimeExpired ||
            currentHasListenedGenre

        if (!needsNewBatch) {
            // If offline earlier left missing artwork, quietly hydrate missing covers without changing the 6h genres
            val missingCovers = current.cards.any { it.coverArtworkUrl.isBlank() }
            if (missingCovers && !state.settings.offlineMode) {
                val hydrated = hydrateCardArtwork(current.cards, state.settings, repo)
                val updated = current.copy(cards = hydrated, isRefreshing = false)
                _state.value = updated
                saveToDisk(appCtx, updated, previousBatchIds)
            }
            return@withContext
        }

        if (_state.value.isRefreshing) return@withContext
        _state.value = current.copy(isRefreshing = true)

        try {
            if (current.cards.isNotEmpty()) {
                previousBatchIds = current.cards.map { it.genreId }.toSet()
            }
            val sixHourBucket = now / REFRESH_INTERVAL_MS
            val chosenGenres = pickUnexploredGenres(state, sixHourBucket)
            val skeletonCards = chosenGenres.map { g ->
                UnexploredSampleCard(
                    genreId = g.id,
                    hashtagHe = g.hashtagHe,
                    hashtagEn = g.hashtagEn,
                    titleHe = g.titleHe,
                    titleEn = g.titleEn,
                    query = g.searchQuery,
                    accentHex = g.accentHex,
                    secondaryHex = g.secondaryHex
                )
            }

            // Show the freshly chosen unexplored genres immediately while covers load
            _state.value = UnexploredDiscoveryState(
                cards = skeletonCards,
                generatedAtMs = now,
                isRefreshing = !state.settings.offlineMode
            )

            val finalCards = if (!state.settings.offlineMode) {
                hydrateCardArtwork(skeletonCards, state.settings, repo)
            } else {
                skeletonCards
            }

            val finalState = UnexploredDiscoveryState(
                cards = finalCards,
                generatedAtMs = now,
                isRefreshing = false
            )
            _state.value = finalState
            saveToDisk(appCtx, finalState, previousBatchIds)
        } catch (_: Throwable) {
            _state.value = _state.value.copy(isRefreshing = false)
        }
    }

    private suspend fun hydrateCardArtwork(
        cards: List<UnexploredSampleCard>,
        settings: AppSettings,
        repo: StreamRepository
    ): List<UnexploredSampleCard> = coroutineScope {
        cards.map { card ->
            async {
                val tracks = runCatching { repo.fetchSamplesForQuery(card.query, settings) }.getOrDefault(emptyList())
                if (tracks.isNotEmpty()) {
                    preloadedTracksByQuery[card.query.trim().lowercase()] = tracks to System.currentTimeMillis()
                    val hero = tracks.firstOrNull { it.artworkUrl.isNotBlank() } ?: tracks.first()
                    card.copy(
                        coverArtworkUrl = hero.artworkUrl,
                        sampleArtist = hero.artist,
                        sampleTitle = hero.title
                    )
                } else {
                    card
                }
            }
        }.awaitAll()
    }

    private fun loadFromDisk(context: Context): UnexploredDiscoveryState? {
        return runCatching {
            val f = storeFile(context)
            if (!f.exists() || f.length() < 20L) return@runCatching null
            val root = JSONObject(f.readText(Charsets.UTF_8))
            val ts = root.optLong("generatedAtMs", 0L)
            val prevArr = root.optJSONArray("previousBatchIds")
            if (prevArr != null) {
                previousBatchIds = buildSet {
                    for (i in 0 until prevArr.length()) {
                        prevArr.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
            val arr = root.optJSONArray("cards") ?: return@runCatching null
            val cards = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val gid = o.optString("genreId")
                    if (gid.isBlank()) continue
                    add(
                        UnexploredSampleCard(
                            genreId = gid,
                            hashtagHe = o.optString("hashtagHe"),
                            hashtagEn = o.optString("hashtagEn"),
                            titleHe = o.optString("titleHe"),
                            titleEn = o.optString("titleEn"),
                            query = o.optString("query"),
                            accentHex = o.optLong("accentHex", 0xFF1DB954),
                            secondaryHex = o.optLong("secondaryHex", 0xFF121212),
                            coverArtworkUrl = o.optString("coverArtworkUrl"),
                            sampleArtist = o.optString("sampleArtist"),
                            sampleTitle = o.optString("sampleTitle")
                        )
                    )
                }
            }
            if (cards.isEmpty()) null else UnexploredDiscoveryState(cards = cards, generatedAtMs = ts, isRefreshing = false)
        }.getOrNull()
    }

    private fun saveToDisk(context: Context, st: UnexploredDiscoveryState, prevIds: Set<String>) {
        runCatching {
            val dst = storeFile(context)
            val tmp = File(dst.parentFile, "${dst.name}.tmp")
            val cardsArr = JSONArray().apply {
                st.cards.forEach { c ->
                    put(
                        JSONObject().apply {
                            put("genreId", c.genreId)
                            put("hashtagHe", c.hashtagHe)
                            put("hashtagEn", c.hashtagEn)
                            put("titleHe", c.titleHe)
                            put("titleEn", c.titleEn)
                            put("query", c.query)
                            put("accentHex", c.accentHex)
                            put("secondaryHex", c.secondaryHex)
                            put("coverArtworkUrl", c.coverArtworkUrl)
                            put("sampleArtist", c.sampleArtist)
                            put("sampleTitle", c.sampleTitle)
                        }
                    )
                }
            }
            val prevArr = JSONArray().apply { prevIds.forEach { put(it) } }
            val json = JSONObject().apply {
                put("generatedAtMs", st.generatedAtMs)
                put("previousBatchIds", prevArr)
                put("cards", cardsArr)
            }.toString()
            tmp.writeText(json, Charsets.UTF_8)
            if (dst.exists()) dst.delete()
            if (!tmp.renameTo(dst)) {
                tmp.copyTo(dst, overwrite = true)
                tmp.delete()
            }
        }
    }
}

/**
 * Search Screen "רוצים לגלות משהו חדש?" Shelf:
 * Shows vertical sample cards exclusively from genres the user DOES NOT listen to,
 * with genuine genre artwork and automatic 6-hour rotation!
 */
@Composable
fun UnexploredGenresDiscoveryShelf(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val discoveryState by UnexploredSearchDiscoveryEngine.state.collectAsState()
    var clockTick by remember { mutableIntStateOf(0) }

    // Trigger check on Search tab entry & whenever listening footprint changes or 6 hours pass
    LaunchedEffect(
        state.likedTracks.size,
        state.recentTracks.size,
        state.followedArtists.size,
        state.settings.offlineMode,
        clockTick
    ) {
        UnexploredSearchDiscoveryEngine.ensureFreshEvery6Hours(
            context = context,
            state = state,
            repo = vm.repo,
            forceRefresh = false
        )
    }

    // Periodic timer so if the app stays open across a 6-hour boundary, it auto-refreshes seamlessly
    LaunchedEffect(Unit) {
        while (true) {
            delay(15L * 60_000L)
            clockTick++
        }
    }

    val cards = discoveryState.cards
    if (cards.isEmpty()) return

    val refreshBadge = remember(discoveryState.generatedAtMs, isEn, clockTick) {
        UnexploredSearchDiscoveryEngine.formatNextRefreshRemaining(discoveryState.generatedAtMs, isEn)
    }
    val lg = LocalLiquidGlass.current

    Column(modifier = modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = str.t("רוצים לגלות משהו חדש?", "Explore something new?"),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = SpotifyGreen,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = str.t(
                            "סגנונות שעוד לא שמעת • $refreshBadge",
                            "Genres outside your routine • $refreshBadge"
                        ),
                        color = SpotifySubtle,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(
                modifier = Modifier
                    .then(
                        if (lg.isActive) Modifier.liquidGlassPill(selected = false)
                        else Modifier.clip(RoundedCornerShape(50)).background(SpotifyCard)
                    )
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Rounded.Schedule, null, tint = SpotifySubtle, modifier = Modifier.size(12.dp))
                Text(
                    text = str.t("6 שע׳", "6h"),
                    color = SpotifySubtle,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(cards, key = { _, card -> "unexp_${card.genreId}" }) { idx, card ->
                val tagLabel = card.hashtag(isEn)
                val cardCorner = if (lg.isActive) 18.dp else 14.dp
                Box(
                    modifier = Modifier
                        .width(124.dp)
                        .height(190.dp)
                        .clip(RoundedCornerShape(cardCorner))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(card.accentHex), Color(card.secondaryHex))
                            )
                        )
                        .then(if (lg.isActive) Modifier.liquidGlassTopBevel(cardCorner) else Modifier)
                        .lgPress(cornerRadius = cardCorner) {
                            vm.openSamplesFeedForGenreCards(cards, idx)
                        }
                ) {
                    if (card.coverArtworkUrl.isNotBlank()) {
                        ArtworkImage(
                            url = card.coverArtworkUrl,
                            contentDescription = card.displayTitle(isEn),
                            modifier = Modifier.fillMaxSize(),
                            targetSizePx = 280
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = SpotifyWhite.copy(alpha = 0.28f),
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }

                    // Smooth dark scrim for crisp hashtag legibility
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Black.copy(alpha = 0.12f),
                                    0.48f to Color.Black.copy(alpha = 0.22f),
                                    1f to Color.Black.copy(alpha = 0.88f)
                                )
                            )
                    )

                    // Subtle "חדש עבורך" pill at top corner
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.56f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = str.t("חדש לך", "New"),
                            color = SpotifyGreen,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = tagLabel,
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (card.sampleArtist.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = card.sampleArtist,
                                color = SpotifyWhite.copy(alpha = 0.78f),
                                fontSize = 10.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
