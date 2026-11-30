package com.sonify.app

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class PodcastCategoryEntry(
    val id: String,
    val titleHe: String,
    val titleEn: String,
    val queryHe: String,
    val queryEn: String,
    val colorHex: Long
) {
    fun title(isEn: Boolean) = if (isEn) titleEn else titleHe

    fun toBrowseCategory(groupHe: String, groupEn: String, isEn: Boolean): BrowseCategory = BrowseCategory(
        title = titleHe,
        titleEn = "POD_CAT::$titleEn",
        query = if (isEn) queryEn else queryHe,
        colorHex = colorHex,
        groupHe = groupHe,
        groupEn = groupEn,
        searchMode = SearchMode.PODCASTS
    )
}

data class PodcastCategoryGroup(
    val id: String,
    val titleHe: String,
    val titleEn: String,
    val items: List<PodcastCategoryEntry>
) {
    fun title(isEn: Boolean) = if (isEn) titleEn else titleHe
}

/**
 * Exhaustive Spotify-Style "כל הקטגוריות" (All Podcast Categories) Directory:
 * 92 distinct categories cleanly organized across 12 major groups.
 */
object PodcastAllCategoriesCatalog {

    val groups: List<PodcastCategoryGroup> = listOf(
        PodcastCategoryGroup(
            "arts_ent", "אמנויות ובידור", "Arts & Entertainment",
            listOf(
                PodcastCategoryEntry("ae_main", "אמנויות ובידור", "Arts & Entertainment", "פודקאסט ישראלי אמנויות תרבות ובידור", "arts and entertainment podcast", 0xFFA6268B),
                PodcastCategoryEntry("ae_anime", "אנימה", "Anime", "פודקאסט ישראלי אנימה ומנגה", "anime manga podcast", 0xFFE91429),
                PodcastCategoryEntry("ae_celebs", "סלבריטאים", "Celebrities", "פודקאסט ישראלי סלבריטאים רכילות בידור", "celebrity gossip entertainment podcast", 0xFFDC148C),
                PodcastCategoryEntry("ae_comedy", "קומדיה", "Comedy", "פודקאסט קומדיה ישראלי מצחיק", "comedy podcast standup", 0xFFC22B9B),
                PodcastCategoryEntry("ae_fiction", "סיפורת", "Fiction", "פודקאסט ישראלי סיפורת ודרמה", "audio drama fiction podcast", 0xFF6A1B9A),
                PodcastCategoryEntry("ae_tv_film", "סרטים וטלוויזיה", "TV & Film", "פודקאסט ישראלי סרטים קולנוע וסדרות טלוויזיה", "movies tv shows review podcast", 0xFF8C1932),
                PodcastCategoryEntry("ae_music", "מוזיקה", "Music", "פודקאסט ישראלי מוזיקה אלבומים ושירים", "music history song analysis podcast", 0xFFE8115B),
                PodcastCategoryEntry("ae_pop_cult", "תרבות הפופ", "Pop Culture", "פודקאסט ישראלי תרבות הפופ אינטרנט", "pop culture internet podcast", 0xFFAF2896),
                PodcastCategoryEntry("ae_stories", "סיפורים", "Stories", "פודקאסט ישראלי סיפורים אישיים מרתקים", "storytelling true stories podcast", 0xFF7D4B32),
                PodcastCategoryEntry("ae_theater", "תיאטרון ובמה", "Performing Arts", "פודקאסט ישראלי תיאטרון משחק ובמה", "theater performing arts podcast", 0xFF8D48C9),
                PodcastCategoryEntry("ae_design", "אמנות ועיצוב", "Visual Arts & Design", "פודקאסט ישראלי עיצוב גרפי אמנות ואדריכלות", "art architecture design podcast", 0xFFBA5D07),
                PodcastCategoryEntry("ae_books", "ספרות וכתיבה", "Books & Writing", "פודקאסט ישראלי ספרים ספרות וכתיבה", "books literature writers podcast", 0xFF1E448A),
                PodcastCategoryEntry("ae_fashion", "אופנה וסטייל", "Fashion & Beauty", "פודקאסט ישראלי אופנה סטייל וטיפוח", "fashion beauty style podcast", 0xFFD84070)
            )
        ),
        PodcastCategoryGroup(
            "edu_sci", "לימודי, מדע והיסטוריה", "Educational, Science & History",
            listOf(
                PodcastCategoryEntry("es_edu", "לימודי", "Educational", "פודקאסט ישראלי לימודי מדע ידע", "educational learning podcast", 0xFF2B7D96),
                PodcastCategoryEntry("es_hist", "היסטוריה", "History", "פודקאסט ישראלי עושים היסטוריה קטעים בהיסטוריה", "world history podcast", 0xFF7D4B32),
                PodcastCategoryEntry("es_sci", "מדע", "Science", "פודקאסט ישראלי מדע פיזיקה ביולוגיה", "science discoveries podcast", 0xFF0D73EC),
                PodcastCategoryEntry("es_psych", "פסיכולוגיה ומוח", "Psychology & Brain", "פודקאסט ישראלי פסיכולוגיה מדעי המוח נפש", "psychology neuroscience podcast", 0xFF5E3F73),
                PodcastCategoryEntry("es_phil", "פילוסופיה", "Philosophy", "פודקאסט ישראלי פילוסופיה ומחשבה", "philosophy stoicism podcast", 0xFF477D95),
                PodcastCategoryEntry("es_space", "חלל ואסטרונומיה", "Space & Astronomy", "פודקאסט ישראלי חלל אסטרונומיה ויקום", "space astronomy astrophysics podcast", 0xFF1E3264),
                PodcastCategoryEntry("es_lang", "שפות ובלשנות", "Languages & Linguistics", "פודקאסט ישראלי שפות עברית ובלשנות", "language learning linguistics podcast", 0xFF006450),
                PodcastCategoryEntry("es_nature", "טבע ובעלי חיים", "Nature & Wildlife", "פודקאסט ישראלי טבע בעלי חיים אקולוגיה", "nature wildlife earth science podcast", 0xFF537A16),
                PodcastCategoryEntry("es_math", "מתמטיקה ולוגיקה", "Math & Logic", "פודקאסט ישראלי מתמטיקה לוגיקה וחשיבה", "mathematics logic puzzles podcast", 0xFF2D46B9),
                PodcastCategoryEntry("es_teach", "חינוך והוראה", "Education & Courses", "פודקאסט ישראלי חינוך הוראה ולמידה", "education teaching podcast", 0xFF3E7B8C),
                PodcastCategoryEntry("es_arch", "ארכיאולוגיה", "Archaeology", "פודקאסט ישראלי ארכיאולוגיה ועתיקות", "archaeology ancient civilizations podcast", 0xFF9E5A28)
            )
        ),
        PodcastCategoryGroup(
            "news_soc", "חדשות, פוליטיקה וחברה", "News, Politics & Society",
            listOf(
                PodcastCategoryEntry("ns_news", "חדשות ואקטואליה", "News & Current Affairs", "פודקאסט ישראלי חדשות אקטואליה יומי", "daily news current events podcast", 0xFF1E3E8A),
                PodcastCategoryEntry("ns_pol", "פוליטיקה וממשל", "Politics & Government", "פודקאסט ישראלי פוליטיקה וממשל", "politics government analysis podcast", 0xFF8C1932),
                PodcastCategoryEntry("ns_soc", "חברה ותרבות", "Society & Culture", "פודקאסט ישראלי חברה ותרבות", "society and culture podcast", 0xFF503750),
                PodcastCategoryEntry("ns_mil", "צבא, ביטחון ומודיעין", "Military & Intelligence", "פודקאסט ישראלי צבא ביטחון מודיעין מוסד", "military geopolitics intelligence podcast", 0xFF3B5427),
                PodcastCategoryEntry("ns_law", "משפט וחוק", "Law & Justice", "פודקאסט ישראלי משפט עורכי דין ובית משפט", "law legal cases podcast", 0xFF4A5866),
                PodcastCategoryEntry("ns_geo", "יחסים בינלאומיים", "Geopolitics & World", "פודקאסט ישראלי גיאופוליטיקה ויחסים בינלאומיים", "geopolitics world affairs podcast", 0xFF0D73EC),
                PodcastCategoryEntry("ns_media", "תקשורת ועיתונות", "Media & Journalism", "פודקאסט ישראלי תקשורת עיתונות וטלוויזיה", "media journalism commentary podcast", 0xFF4B7F9E),
                PodcastCategoryEntry("ns_doc", "דוקומנטרי ותחקירים", "Documentary & Investigative", "פודקאסט ישראלי דוקומנטרי תחקירים", "investigative documentary podcast", 0xFF7D4B32)
            )
        ),
        PodcastCategoryGroup(
            "crime_mys", "פשע אמיתי ומסתורין", "True Crime & Mystery",
            listOf(
                PodcastCategoryEntry("cm_crime", "פשע אמיתי", "True Crime", "פודקאסט ישראלי פשע אמיתי חקירות", "true crime cases podcast", 0xFF6B162C),
                PodcastCategoryEntry("cm_det", "חקירות ובלשות", "Investigations", "פודקאסט ישראלי חקירות פליליות ובלשות", "criminal investigation detective podcast", 0xFF4A1B2F),
                PodcastCategoryEntry("cm_mys", "מסתורין וקונספירציות", "Mystery & Unsolved", "פודקאסט ישראלי תעלומות מסתורין וקונספירציות", "unsolved mysteries conspiracy podcast", 0xFF2B2F42),
                PodcastCategoryEntry("cm_horror", "אימה ומתח", "Horror & Thriller", "פודקאסט ישראלי סיפורי אימה ומתח", "horror thriller spooky stories podcast", 0xFF210712),
                PodcastCategoryEntry("cm_histc", "פרשיות היסטוריות", "Historical Scandals", "פודקאסט ישראלי פרשיות היסטוריות ריגול", "historical scandals espionage podcast", 0xFF703B1E),
                PodcastCategoryEntry("cm_under", "עולם הפשע והמאפיה", "Underworld & Mafia", "פודקאסט ישראלי עולם תחתון מאפיה ופשע", "mafia organized crime podcast", 0xFF3E1C1C)
            )
        ),
        PodcastCategoryGroup(
            "tech_game", "טכנולוגיה, הייטק וגיימינג", "Tech, Hi-Tech & Gaming",
            listOf(
                PodcastCategoryEntry("tg_tech", "טכנולוגיה והייטק", "Technology & Hi-Tech", "פודקאסט ישראלי הייטק וטכנולוגיה", "technology startup tech podcast", 0xFF0D73EC),
                PodcastCategoryEntry("tg_ai", "בינה מלאכותית (AI)", "Artificial Intelligence", "פודקאסט ישראלי בינה מלאכותית AI", "artificial intelligence machine learning podcast", 0xFF1DB954),
                PodcastCategoryEntry("tg_game", "גיימינג ומשחקי וידאו", "Gaming & Video Games", "פודקאסט ישראלי גיימינג ומשחקי וידאו", "video games gaming industry podcast", 0xFF6BA600),
                PodcastCategoryEntry("tg_cyber", "סייבר ואבטחת מידע", "Cybersecurity", "פודקאסט ישראלי סייבר האקרים ואבטחת מידע", "cybersecurity hacking darknet podcast", 0xFF112654),
                PodcastCategoryEntry("tg_start", "סטארטאפים ויזמות טכנולוגית", "Startups & Founders", "פודקאסט ישראלי סטארטאפים ויזמות הייטק", "tech startups founders vc podcast", 0xFF2D4CC7),
                PodcastCategoryEntry("tg_dev", "פיתוח תוכנה וקוד", "Software Engineering", "פודקאסט ישראלי פיתוח תוכנה מתכנתים", "software engineering developer podcast", 0xFF007A5E),
                PodcastCategoryEntry("tg_gad", "גאדג'טים וחומרה", "Gadgets & Hardware", "פודקאסט ישראלי גאדג'טים סמארטפונים וחומרה", "tech gadgets smartphones reviews podcast", 0xFF477D95),
                PodcastCategoryEntry("tg_crypto", "קריפטו, בלוקצ'יין ווב3", "Crypto & Web3", "פודקאסט ישראלי קריפטו ביטקוין ובלוקצ'יין", "crypto bitcoin web3 podcast", 0xFFD96B27)
            )
        ),
        PodcastCategoryGroup(
            "biz_fin", "עסקים, כלכלה וקריירה", "Business, Finance & Career",
            listOf(
                PodcastCategoryEntry("bf_biz", "עסקים ויזמות", "Business & Entrepreneurship", "פודקאסט ישראלי עסקים ויזמות", "business entrepreneurship podcast", 0xFF1E5E4B),
                PodcastCategoryEntry("bf_money", "כסף והשקעות", "Personal Finance & Investing", "פודקאסט ישראלי השקעות פיננסים וכסף", "personal finance investing podcast", 0xFF006450),
                PodcastCategoryEntry("bf_stock", "שוק ההון ובורסה", "Stock Market", "פודקאסט ישראלי שוק ההון מניות ובורסה", "stock market investing podcast", 0xFF128046),
                PodcastCategoryEntry("bf_real", "נדל\"ן", "Real Estate", "פודקאסט ישראלי השקעות נדלן", "real estate investing podcast", 0xFF8C5332),
                PodcastCategoryEntry("bf_mkt", "שיווק, מיתוג ופרסום", "Marketing & Branding", "פודקאסט ישראלי שיווק דיגיטלי פרסום ומיתוג", "digital marketing branding podcast", 0xFFAF2896),
                PodcastCategoryEntry("bf_lead", "ניהול ומנהיגות", "Management & Leadership", "פודקאסט ישראלי ניהול ומנהיגות", "leadership management podcast", 0xFF1E3264),
                PodcastCategoryEntry("bf_car", "קריירה ועולם העבודה", "Careers & Workplace", "פודקאסט ישראלי קריירה ראיונות עבודה", "career growth workplace podcast", 0xFF3A738C),
                PodcastCategoryEntry("bf_econ", "כלכלה ומאקרו", "Economics", "פודקאסט ישראלי כלכלה ומאקרו", "economics macro finance podcast", 0xFF4B7F9E)
            )
        ),
        PodcastCategoryGroup(
            "sports_health", "ספורט, כושר ובריאות", "Sports, Fitness & Health",
            listOf(
                PodcastCategoryEntry("sh_sport", "ספורט כללי", "Sports", "פודקאסט ספורט ישראלי", "sports talk analysis podcast", 0xFFD84000),
                PodcastCategoryEntry("sh_foot", "כדורגל", "Football / Soccer", "פודקאסט ישראלי כדורגל ליגת העל אירופה", "football soccer premier league podcast", 0xFF128046),
                PodcastCategoryEntry("sh_nba", "כדורסל ו-NBA", "Basketball & NBA", "פודקאסט ישראלי כדורסל NBA יורוליג", "nba basketball podcast", 0xFFD96B27),
                PodcastCategoryEntry("sh_gym", "כושר, אימונים ופיתוח גוף", "Fitness & Bodybuilding", "פודקאסט ישראלי כושר פיתוח גוף אימוני כוח", "fitness strength training bodybuilding podcast", 0xFF9E1B3B),
                PodcastCategoryEntry("sh_run", "ריצה וסיבולת", "Running & Endurance", "פודקאסט ישראלי ריצה מרתון וסיבולת", "running marathon endurance podcast", 0xFF0D73EC),
                PodcastCategoryEntry("sh_nutr", "תזונה ודיאטה", "Nutrition & Diet", "פודקאסט ישראלי תזונה בריאה חלבון ודיאטה", "nutrition health science podcast", 0xFF537A16),
                PodcastCategoryEntry("sh_med", "בריאות ורפואה", "Health & Medicine", "פודקאסט ישראלי רפואה ובריאות", "health medicine longevity podcast", 0xFF007A5E),
                PodcastCategoryEntry("sh_ment", "בריאות הנפש", "Mental Health", "פודקאסט ישראלי בריאות הנפש חרדה וטיפול", "mental health therapy podcast", 0xFF5E3F73),
                PodcastCategoryEntry("sh_sleep", "שינה, רוגע ומדיטציה", "Sleep & Meditation", "פודקאסט ישראלי מדיטציה מיינדפולנס ושינה", "sleep meditation calm podcast", 0xFF1A2F66),
                PodcastCategoryEntry("sh_mma", "אומנויות לחימה ו-UFC", "MMA & Combat Sports", "פודקאסט ישראלי UFC אומנויות לחימה אגרוף", "ufc mma combat sports podcast", 0xFF8C1932),
                PodcastCategoryEntry("sh_f1", "פורמולה 1 וספורט מוטורי", "Formula 1 & Motorsport", "פודקאסט ישראלי פורמולה 1 מרוצים", "formula 1 motorsport podcast", 0xFFE91429)
            )
        ),
        PodcastCategoryGroup(
            "life_home", "לייף סטייל, בית ואוכל", "Lifestyle, Home & Food",
            listOf(
                PodcastCategoryEntry("lh_food", "אוכל, בישול ומסעדות", "Food & Cooking", "פודקאסט ישראלי אוכל בישול קולינריה", "food cooking culinary podcast", 0xFFBA5D07),
                PodcastCategoryEntry("lh_trav", "טיולים ומסעות", "Travel & Places", "פודקאסט ישראלי טיולים חו\"ל ומסעות", "travel adventures destinations podcast", 0xFF2B7D96),
                PodcastCategoryEntry("lh_rel", "זוגיות, אהבה ודייטינג", "Relationships & Dating", "פודקאסט ישראלי זוגיות אהבה ודייטינג", "relationships dating love podcast", 0xFFA81D3E),
                PodcastCategoryEntry("lh_par", "הורות ומשפחה", "Parenting & Family", "פודקאסט ישראלי הורות משפחה וילדים", "parenting family life podcast", 0xFF8D67AB),
                PodcastCategoryEntry("lh_self", "התפתחות אישית", "Self-Improvement", "פודקאסט ישראלי התפתחות אישית מוטיבציה", "self improvement mindset podcast", 0xFF1DB954),
                PodcastCategoryEntry("lh_prod", "פרודוקטיביות והרגלים", "Productivity & Habits", "פודקאסט ישראלי הרגלים פרודוקטיביות ניהול זמן", "productivity habits routines podcast", 0xFF0F7C6C),
                PodcastCategoryEntry("lh_home", "בית, עיצוב וגינון", "Home & Garden", "פודקאסט ישראלי עיצוב הבית ואדריכלות", "home interior design garden podcast", 0xFF608108),
                PodcastCategoryEntry("lh_cars", "רכב ומוטוריקה", "Automotive & Cars", "פודקאסט ישראלי רכב מכוניות וחשמליות", "cars automotive reviews podcast", 0xFF2D46B9),
                PodcastCategoryEntry("lh_pets", "חיות מחמד וכלבים", "Pets & Animals", "פודקאסט ישראלי כלבים אילוף וחיות מחמד", "dogs pets animal care podcast", 0xFFC26D19)
            )
        ),
        PodcastCategoryGroup(
            "spirit_jewish", "יהדות, דת ורוחניות", "Judaism, Religion & Spirituality",
            listOf(
                PodcastCategoryEntry("sj_parasha", "יהדות ופרשת שבוע", "Judaism & Weekly Parasha", "פודקאסט ישראלי פרשת שבוע ויהדות", "jewish torah parasha podcast", 0xFF1E3264),
                PodcastCategoryEntry("sj_tanach", "תנ\"ך, גמרא ותלמוד", "Bible & Talmud", "פודקאסט ישראלי תנך ותלמוד", "tanakh talmud study podcast", 0xFF7D4B32),
                PodcastCategoryEntry("sj_thought", "מחשבה יהודית ופילוסופיה", "Jewish Thought", "פודקאסט ישראלי מחשבה יהודית קבלה וחסידות", "jewish philosophy thought podcast", 0xFF503750),
                PodcastCategoryEntry("sj_spirit", "רוחניות ומיינדפולנס", "Spirituality & Mindfulness", "פודקאסט ישראלי רוחניות מודעות עצמית", "spirituality mindfulness podcast", 0xFF0F7A61),
                PodcastCategoryEntry("sj_jhist", "היסטוריה יהודית וישראלית", "Jewish & Israeli History", "פודקאסט ישראלי היסטוריה של עם ישראל", "jewish history israel podcast", 0xFF0D73EC)
            )
        ),
        PodcastCategoryGroup(
            "kids_youth", "ילדים, נוער וחינוך", "Kids & Youth",
            listOf(
                PodcastCategoryEntry("ky_stories", "סיפורים לילדים", "Kids Stories", "פודקאסט לילדים סיפורים בעברית", "kids bedtime stories podcast", 0xFF7E57C2),
                PodcastCategoryEntry("ky_sci", "מדע וידע לילדים", "Kids Science & Curiosity", "פודקאסט לילדים היסטוריה מדע וידע בעברית", "kids science curiosity podcast", 0xFF2D9CDB),
                PodcastCategoryEntry("ky_teens", "פודקאסטים לנוער", "Teens & Young Adults", "פודקאסט לנוער ישראלי", "teens young adults podcast", 0xFFE8115B),
                PodcastCategoryEntry("ky_sleep", "סיפורים לפני השינה", "Bedtime Stories", "סיפורים לפני השינה לילדים פודקאסט בעברית", "calm bedtime stories kids podcast", 0xFF1A2F66)
            )
        ),
        PodcastCategoryGroup(
            "talk_comedy", "סטנדאפ, שיחות ולייט נייט", "Stand-Up, Talk & Late Night",
            listOf(
                PodcastCategoryEntry("tc_standup", "סטנדאפ ישראלי", "Stand-Up Comedy", "פודקאסט סטנדאפ ישראלי מערכונים", "standup comedy interviews podcast", 0xFFC22B9B),
                PodcastCategoryEntry("tc_friends", "שיחות חברים", "Friends & Banter", "פודקאסט ישראלי שיחות מצחיקות חברים", "funny friends talk banter podcast", 0xFFD95B16),
                PodcastCategoryEntry("tc_morning", "תוכניות בוקר ורדיו", "Morning Radio Shows", "תוכנית בוקר רדיו ישראלי פודקאסט", "morning radio comedy talk podcast", 0xFFAF2896),
                PodcastCategoryEntry("tc_satire", "סאטירה והומור", "Satire & Humor", "פודקאסט סאטירה והומור ישראלי", "satire humor commentary podcast", 0xFF9E1B3B),
                PodcastCategoryEntry("tc_inter", "ראיונות עומק", "Deep Interviews", "פודקאסט ראיונות עומק ישראלי", "long form deep interviews podcast", 0xFF3A738C)
            )
        ),
        PodcastCategoryGroup(
            "il_global", "ישראל והעולם", "Israel & Global",
            listOf(
                PodcastCategoryEntry("ig_top_il", "הפודקאסטים המובילים בישראל", "Top Podcasts in Israel", "הפודקאסטים הכי טובים בישראל", "top podcasts israel hebrew", 0xFF0D73EC),
                PodcastCategoryEntry("ig_new_il", "פודקאסטים חדשים בישראל", "New Israeli Podcasts", "פודקאסט ישראלי חדש 2026", "new podcasts 2026", 0xFF1DB954),
                PodcastCategoryEntry("ig_global", "טופ עולמי באנגלית", "Top Global (English)", "best top english podcasts joe rogan huberman diary of a ceo", "top global podcasts english", 0xFF477D95),
                PodcastCategoryEntry("ig_short", "פרקים קצרים (עד 15 דק׳)", "Quick Daily Bites", "פודקאסט ישראלי קצר יומי", "short daily news knowledge podcast", 0xFF006450)
            )
        )
    )

    val totalCount: Int = groups.sumOf { it.items.size }
}

/**
 * Full Spotify-Style "כל הקטגוריות" (All Podcast Categories) Screen with Live Search.
 */
@Composable
fun AllPodcastCategoriesScreen(
    state: UiState,
    vm: AppViewModel,
    onBack: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }

    val filteredGroups = remember(searchQuery) {
        val q = searchQuery.trim()
        if (q.isBlank()) PodcastAllCategoriesCatalog.groups
        else PodcastAllCategoriesCatalog.groups.mapNotNull { g ->
            val groupMatches = g.titleHe.contains(q, true) || g.titleEn.contains(q, true)
            val matchedItems = if (groupMatches) g.items else g.items.filter {
                it.titleHe.contains(q, true) || it.titleEn.contains(q, true) || it.queryHe.contains(q, true)
            }
            if (matchedItems.isEmpty()) null else g.copy(items = matchedItems)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SpotifyBlack)
            .statusBarsPadding()
    ) {
        // Spotify-Style Top Bar: Back arrow, Centered "כל הקטגוריות", Share icon
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onBack) {
                Icon(if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward, str.back, tint = SpotifyWhite)
            }
            Text(
                text = str.t("כל הקטגוריות", "All Categories"),
                color = SpotifyWhite,
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold
            )
            IconButton(onClick = {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Sonify • ${str.t("כל קטגוריות הפודקאסטים", "All Podcast Categories")} (${PodcastAllCategoriesCatalog.totalCount})")
                }, str.t("שתף", "Share")))
            }) {
                Icon(Icons.Rounded.Share, "Share", tint = SpotifyWhite, modifier = Modifier.size(20.dp))
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 170.dp)
        ) {
            item(key = "all_pod_title_search") {
                Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                    Text(
                        text = str.t("כל הקטגוריות", "All Categories"),
                        color = SpotifyWhite,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = str.t(
                            "${PodcastAllCategoriesCatalog.totalCount} קטגוריות פודקאסטים ב-${PodcastAllCategoriesCatalog.groups.size} תחומים",
                            "${PodcastAllCategoriesCatalog.totalCount} podcast categories across ${PodcastAllCategoriesCatalog.groups.size} topics"
                        ),
                        color = SpotifySubtle,
                        fontSize = 12.5.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text(str.t("סנן קטגוריה (למשל פשע, היסטוריה, ספורט, AI, קומדיה...)", "Filter category (e.g. crime, history, sports, AI...)"), fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = SpotifySubtle) },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            filteredGroups.forEach { group ->
                item(key = "pg_hdr_${group.id}") {
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = group.title(isEn),
                        color = SpotifyWhite,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                }
                items(group.items, key = { "pg_item_${it.id}" }) { catItem ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                vm.openCategoryHub(catItem.toBrowseCategory(group.titleHe, group.titleEn, isEn))
                            }
                            .padding(horizontal = 20.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = catItem.title(isEn),
                            color = SpotifyWhite.copy(alpha = 0.88f),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Icon(
                            imageVector = if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft,
                            contentDescription = null,
                            tint = SpotifyMuted,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (filteredGroups.isEmpty()) {
                item(key = "pg_empty") {
                    Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) {
                        Text(str.t("לא נמצאה קטגוריה תואמת.", "No matching category found."), color = SpotifySubtle, fontSize = 13.5.sp)
                    }
                }
            }
        }
    }
}
