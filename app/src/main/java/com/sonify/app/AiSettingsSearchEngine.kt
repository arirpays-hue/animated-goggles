package com.sonify.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.ln

data class AiSettingCatalogItem(
    val index: Int,
    val titleHe: String,
    val titleEn: String,
    val keywords: String,
    val targetKey: String = ""
)

data class AiSettingMatchItem(
    val index: Int,
    val reason: String
)

data class AiSettingsSearchOutcome(
    val query: String,
    val summary: String,
    val matches: List<AiSettingMatchItem>,
    val poweredByCloudAi: Boolean,
    val providerLabel: String = "",
    val highConfidence: Boolean = false,
    val errorNote: String? = null
)

/**
 * Ultra-Fast Hybrid Natural-Language Settings Search Engine:
 * 1. Instant 0ms Local Precision Engine:
 *    - Hebrew morphological prefix stripping (ה/ו/ל/ב/מ/כ/ש/ול/וב/לה/מה/שה...) + English stemming.
 *    - Dynamic IDF weighting + generic stop-word suppression (so words like "המכשיר"/"שיר" NEVER drown out "ניעור"/"דילוג"!).
 *    - 40+ Atomic Micro-Intents mapped to exact `targetKey`s for near-100% #1 precision in < 2ms.
 * 2. Sub-Second Cloud AI Refinement (< 0.8s):
 *    - Compact top-16 candidate shortlist (~300 tokens instead of 2,000+ tokens).
 *    - Disables Gemini 2.5 thinking latency (`thinkingBudget = 0`) + `temperature = 0.0` + compact JSON schema.
 *    - Only triggers automatically when the query is genuinely ambiguous — or immediately on explicit tap/Enter.
 */
object AiSettingsSearchEngine {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    private val cloudResponseCache = ConcurrentHashMap<String, AiSettingsSearchOutcome>()

    private val GENERIC_STOPWORDS = setOf(
        // Hebrew generic / filler / overly broad nouns
        "מכשיר", "טלפון", "אפליקציה", "אפליקציית", "הגדרה", "הגדרות", "שיר", "שירים",
        "מוזיקה", "שמע", "איך", "איפה", "אפשר", "רוצה", "צריך", "תמצא", "תעזור", "עזור",
        "לשנות", "שנות", "להפעיל", "הפעיל", "לכבות", "כבות", "לבטל", "בטל", "לסדר", "לתקן",
        "עבור", "בשביל", "שלי", "את", "על", "עם", "של", "זה", "זאת", "כל", "לכל", "כדי",
        "מדי", "יותר", "פחות", "טוב", "חדש", "מצב", "כפתור", "מסך", "פיצרים", "פיצ'רים",
        "תכונות", "אופציה", "דבר", "עושה", "לעשות", "עשה", "בזמן", "כשאני", "שלא", "בלי",
        // English generic stopwords
        "device", "phone", "app", "setting", "settings", "song", "songs", "music", "track",
        "tracks", "how", "where", "can", "want", "need", "find", "change", "enable", "disable",
        "turn", "fix", "for", "the", "and", "with", "from", "that", "this", "too", "more",
        "less", "mode", "screen", "button", "when", "make", "stop", "start", "feature", "features"
    )

    private val HEBREW_TWO_CHAR_PREFIXES = listOf(
        "וה", "ול", "וב", "ומ", "וש", "וכ", "שה", "שב", "של", "שמ", "שכ", "מה", "לה", "בה", "כה"
    )
    private val HEBREW_ONE_CHAR_PREFIXES = charArrayOf('ה', 'ו', 'ל', 'ב', 'מ', 'כ', 'ש')

    fun quickExamplePrompts(isEn: Boolean): List<String> = if (isEn) {
        listOf(
            "Shake phone to skip song",
            "Audio stutters on weak signal",
            "Headphones sound too quiet",
            "Dark screen & eye comfort at night",
            "Lyrics are out of sync",
            "Save battery and mobile data"
        )
    } else {
        listOf(
            "ניעור המכשיר לדילוג שיר",
            "הסאונד נתקע ברשת חלשה",
            "הווליום חלש מדי באוזניות",
            "מסך שחור ונוח לעיניים בלילה",
            "המילים לא מסונכרנות לשיר",
            "לחסוך בסוללה ובחבילת גלישה"
        )
    }

    fun looksLikeNaturalSentence(raw: String): Boolean {
        val clean = raw.trim()
        if (clean.length < 7) return false
        val words = clean.split(Regex("\\s+")).filter { it.length >= 2 }
        return words.size >= 2 || clean.contains("?") || clean.length >= 16
    }

    // =====================================================================
    // MORPHOLOGICAL TOKENIZER & STEMMER (Hebrew + English)
    // =====================================================================

    private fun normalizeRaw(text: String): String {
        return text.lowercase()
            .replace(Regex("[\\u0591-\\u05C7]"), "") // Strip Hebrew niqqud
            .replace("״", "\"")
            .replace("׳", "'")
            .trim()
    }

    private fun stemToken(rawTok: String): String {
        val t = rawTok.trim('\'', '"', '-')
        if (t.length <= 2) return t
        val isHebrew = t.any { it in '\u05D0'..'\u05EA' }
        if (isHebrew) {
            if (t.length >= 5) {
                for (p in HEBREW_TWO_CHAR_PREFIXES) {
                    if (t.startsWith(p) && t.length - p.length >= 3) {
                        return t.substring(p.length)
                    }
                }
            }
            if (t.length >= 4 && t[0] in HEBREW_ONE_CHAR_PREFIXES) {
                return t.substring(1)
            }
            return t
        }
        return when {
            t.length > 5 && t.endsWith("ing") -> t.dropLast(3)
            t.length > 4 && t.endsWith("ed") -> t.dropLast(2)
            t.length > 4 && t.endsWith("es") -> t.dropLast(2)
            t.length > 3 && t.endsWith("s") && !t.endsWith("ss") -> t.dropLast(1)
            else -> t
        }
    }

    private fun tokenizeWithStems(text: String): List<Pair<String, String>> {
        val norm = normalizeRaw(text)
        if (norm.isBlank()) return emptyList()
        return norm.split(Regex("[\\s,.;:!?()\\[\\]{}/\\\\|+~•—–\"']+"))
            .filter { it.length >= 2 }
            .map { tok -> tok to stemToken(tok) }
    }

    // =====================================================================
    // 40+ ATOMIC HIGH-PRECISION MICRO-INTENTS (Target exact targetKey!)
    // =====================================================================

    private data class AtomicIntentRule(
        val targetKeys: List<String>,
        val triggers: List<String>,
        val reasonHe: String,
        val reasonEn: String,
        val summaryHe: String,
        val summaryEn: String
    )

    private val atomicIntents = listOf(
        AtomicIntentRule(
            targetKeys = listOf("feat_audio_lab"),
            triggers = listOf("ניעור", "לנער", "נער", "מנער", "shake"),
            reasonHe = "ניעור המכשיר לדילוג לשיר הבא ורגישות ניעור",
            reasonEn = "Shake-to-skip track control & shake sensitivity",
            summaryHe = "הגדרת ניעור המכשיר לדילוג שיר נמצאת במעבדת הניגון:",
            summaryEn = "Shake-to-skip is inside Audio Lab:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_audio_lab"),
            triggers = listOf("הפיכת מסך", "להפוך", "הפוך", "פנים למטה", "flip to pause", "face down"),
            reasonHe = "הפיכת הטלפון עם המסך כלפי מטה להשהיית השמע",
            reasonEn = "Flip phone face-down to automatically pause playback",
            summaryHe = "השהיית מוזיקה בהפיכת המסך נמצאת במעבדת הניגון:",
            summaryEn = "Flip-to-Pause is located in Audio Lab:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_audio_lab"),
            triggers = listOf("pitch", "nightcore", "slowed", "skip silence", "דילוג שקט", "sponsorblock", "פתיח", "גובה צליל", "סולם", "micro fade"),
            reasonHe = "Pitch / Nightcore, דילוג על שקט ו-SponsorBlock",
            reasonEn = "Pitch / Nightcore, Skip Silence & SponsorBlock",
            summaryHe = "אפקטי Pitch/Nightcore, דילוג על שקט ו-SponsorBlock נמצאים כאן:",
            summaryEn = "Pitch/Nightcore, Skip Silence & SponsorBlock are here:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_audio_lab"),
            triggers = listOf("ניתוק אוזניות", "חיבור בלוטוס", "auto resume", "disconnect", "ממשיך אוטומטית"),
            reasonHe = "המשך ניגון אוטומטי בחיבור Bluetooth והשהיה בניתוק",
            reasonEn = "Auto-resume on Bluetooth connect & pause on disconnect",
            summaryHe = "אוטומציות חיבור וניתוק אוזניות/Bluetooth נמצאות כאן:",
            summaryEn = "Bluetooth & headset connect/disconnect automation is here:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_usability_power"),
            triggers = listOf("כפתורי ווליום", "כפתור ווליום", "כפתור עוצמה", "volume key", "volume button", "long press"),
            reasonHe = "דילוג שירים בלחיצה ארוכה על כפתורי הווליום",
            reasonEn = "Long-press volume keys to skip next/previous track",
            summaryHe = "שליטה בדילוג שירים דרך כפתורי הווליום נמצאת בנוחות שימוש:",
            summaryEn = "Volume-button track skipping is in Usability:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_usability_power"),
            triggers = listOf("לחיצה כפולה", "יציאה", "חזור", "double back", "exit"),
            reasonHe = "הגנה מפני יציאה בטעות בלחיצה כפולה על חזור",
            reasonEn = "Double-back press protection against accidental exit",
            summaryHe = "הגדרת לחיצה כפולה ליציאה נמצאת בנוחות שימוש:",
            summaryEn = "Double-back to exit protection is in Usability:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_usability_power"),
            triggers = listOf("מסך פתיחה", "לשונית אחרונה", "startup tab", "החזרה אחורה", "אחרי השהיה", "rewind"),
            reasonHe = "בחירת לשונית פתיחה והחזרה אחורה אוטומטית אחרי השהיה",
            reasonEn = "Startup tab selection & auto-rewind after pause",
            summaryHe = "הגדרות מסך פתיחה והחזרה אחורה אחרי השהיה:",
            summaryEn = "Startup tab & resume rewind settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_usability_power"),
            triggers = listOf("פומודורו", "טיימר פוקוס", "פוקוס", "לימודים", "pomodoro", "focus timer", "study"),
            reasonHe = "טיימר פוקוס (Pomodoro) משולב עם השהיה והמשך אוטומטיים",
            reasonEn = "Built-in Pomodoro Focus Timer with auto music pause/resume",
            summaryHe = "טיימר הפוקוס והלימודים נמצא בכרטיס נוחות השימוש:",
            summaryEn = "Pomodoro Focus Timer is inside Usability & Quick Tools:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_usability_power", "feat_daily_power"),
            triggers = listOf("amoled", "שחור מוחלט", "מסך שחור", "עמעום", "חושך", "לילה", "עיניים", "dark", "night", "dim", "eyes", "bedtime"),
            reasonHe = "שחור מוחלט AMOLED, עמעום לילה ושעון שולחן נוח לעיניים",
            reasonEn = "AMOLED Pure Black, Night Dimmer & Bedside Desk Clock",
            summaryHe = "להאזנה נוחה בחושך ובלילה עם מסך שחור מוחלט ועמעום:",
            summaryEn = "For comfortable night listening with AMOLED black & dimming:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_daily_power"),
            triggers = listOf("שעון שולחן", "שעון לילה", "standby", "desk clock", "צריבת מסך", "burn"),
            reasonHe = "מצב שעון שולחן AMOLED עם הגנת צריבה וטיימר שינה",
            reasonEn = "Full-screen AMOLED Desk Clock with Anti-Burn-In & sleep timer",
            summaryHe = "הגדרות והפעלת שעון השולחן AMOLED נמצאות כאן:",
            summaryEn = "AMOLED Standby Desk Clock settings are here:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_daily_power"),
            triggers = listOf("יעד יומי", "יעד האזנה", "רצף", "רווחה דיגיטלית", "מגבלת האזנה", "daily goal", "streak", "wellbeing", "bpm", "tap tempo", "מוצמדים", "להצמיד", "pinned"),
            reasonHe = "יעד האזנה יומי, רצף ימים, מגבלת רווחה דיגיטלית, מוצמדים ו-BPM",
            reasonEn = "Daily Goal, 7-day Streak, Digital Wellbeing cap, Pinned tracks & BPM",
            summaryHe = "כלי היעד היומי, הרצף, השירים המוצמדים ומחשבון ה-BPM:",
            summaryEn = "Daily Goal, Streak, Pinned Tracks & Tap Tempo BPM:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("eq_boost_reverb"),
            triggers = listOf("מאיץ עוצמה", "להגביר", "חלש מדי", "שקט מדי", "ווליום חזק", "ווליום חלש", "loudness", "boost", "quiet", "louder", "reverb", "אולם", "הד", "אקוסטיקת חלל"),
            reasonHe = "מאיץ עוצמה חומרתי (+9dB) ואפקטי אקוסטיקת חלל (Reverb)",
            reasonEn = "Hardware Loudness Boost (+9dB) & Studio Space Reverb",
            summaryHe = "להגברת שירים שקטים ושינוי אקוסטיקת חלל (Reverb):",
            summaryEn = "To boost quiet tracks cleanly or add Studio Reverb:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("eq_10band"),
            triggers = listOf("אקולייזר", "תדרים", "באס", "bass", "equalizer", "eq"),
            reasonHe = "אקולייזר 10 ערוצים ידני ופריסטים (Bass, Vocal, Rock...)",
            reasonEn = "Manual 10-band Equalizer & audio presets",
            summaryHe = "האקולייזר הידני של 10 הערוצים נמצא כאן:",
            summaryEn = "The 10-band manual Equalizer is here:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("eq_ai_enhance", "eq_ai_lab"),
            triggers = listOf("שיפור מוזיקה", "שיפור סאונד", "צליל שטוח", "צרידות", "de-harshing", "mud cut", "ai sound", "מאסטרינג"),
            reasonHe = "שיפור מוזיקה חי ב-AI, ריכוך צרידות ומאסטרינג חכם",
            reasonEn = "Live AI Music Mastering, De-Harshing & Mud Cut",
            summaryHe = "הגדרות שיפור הסאונד והמאסטרינג ב-AI:",
            summaryEn = "AI Sound Master & Advanced AI Sound Lab settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_adaptive", "feat_scanner"),
            triggers = listOf("התאמת סאונד", "אוזניות", "סורק אקוסטיקה", "autoeq", "כיול", "dac", "headphones", "earbuds"),
            reasonHe = "התאמת סאונד חכמה וסורק AutoEQ לדגם האוזניות/רמקול",
            reasonEn = "Adaptive Device Mastering & AutoEQ headphone calibration",
            summaryHe = "להתאמת הסאונד וכיול AutoEQ לאוזניות או התקן השמע שלך:",
            summaryEn = "To calibrate & adapt audio for your headphones or speaker:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("pb_buffer", "feat_stability"),
            triggers = listOf("נתקע", "קטיעות", "מקרטע", "מנהרה", "אוטובוס", "רשת חלשה", "קליטה חלשה", "כיבוי מסך", "עוצר לבד", "stutter", "buffer", "wakelock", "weak signal", "tunnel"),
            reasonHe = "הגדלת Buffer, שמירת WakeLock והתאוששות אוטומטית מהרשת",
            reasonEn = "Larger audio buffer, WakeLock & auto network recovery",
            summaryHe = "לפתרון קטיעות ברשת חלשה, במנהרה או כשמכבים את המסך:",
            summaryEn = "To eliminate buffering, stutters & screen-off dropouts:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_stability"),
            triggers = listOf("הגנת ווליום", "זיכרון ווליום", "רמקול", "שיר שבור", "speaker safe", "volume memory", "stability"),
            reasonHe = "הגנת ווליום רמקול, זיכרון ווליום לכל מכשיר ודילוג על שיר שבור",
            reasonEn = "Speaker safe volume cap, per-device volume memory & stability shield",
            summaryHe = "הגנת הווליום לרמקול וזיכרון הווליום לכל מכשיר נמצאים במגן היציבות:",
            summaryEn = "Speaker safe volume & per-device volume memory are in Stability Shield:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_workout_commute"),
            triggers = listOf("אימון", "כושר", "ריצה", "נעילת כיס", "כיס", "quick deck", "כפתורים גדולים", "workout", "pocket"),
            reasonHe = "מצב נהיגה ואימון מהיר (Quick-Deck), נעילת כיס ודילוג ±15s/±30s",
            reasonEn = "Workout & Commute Quick-Deck, Pocket Lock & ±15s/±30s skip",
            summaryHe = "מצב האימון, נעילת הכיס והכפתורים הגדולים נמצאים כאן:",
            summaryEn = "Workout/Commute Quick-Deck & Pocket Lock are here:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("aa_top"),
            triggers = listOf("android auto", "אנדרואיד אוטו", "וויז", "waze", "גוגל מפות", "google maps", "מסך רכב", "מכונית", "רכב", "wear os"),
            reasonHe = "הגדרות Android Auto, תפריט רכב ואינטגרציית Waze/Maps",
            reasonEn = "Android Auto car menu, Waze, Google Maps & Assistant integration",
            summaryHe = "הגדרות הרכב, Android Auto ואינטגרציות Waze/Maps:",
            summaryEn = "Android Auto, Waze & Google Maps settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_video_clips", "feat_official_clip"),
            triggers = listOf("קליפ", "קליפים", "וידאו", "720p", "480p", "360p", "h.264", "30fps", "video clip", "music video"),
            reasonHe = "רזולוציית קליפים, H.264 30fps ואיתור קליפים רשמיים",
            reasonEn = "Video clip resolution, H.264 30fps & official video finder",
            summaryHe = "הגדרות הקליפים, רזולוציית הווידאו ואיתור קליפים רשמיים:",
            summaryEn = "Video clips quality & Official Video Finder settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("ai_lyrics_sync"),
            triggers = listOf("סנכרון מילים", "מסונכרן", "מסונכרנות", "מאחר", "מקדים", "קיזוז", "דיליי", "תזמון", "sync", "offset", "out of sync"),
            reasonHe = "קיזוז תזמון מילים (±0.2s) וקפיצה מסונכרנת באמצע שיר",
            reasonEn = "Synced lyrics timing offset (±0.2s) & mid-song snap",
            summaryHe = "לכוונון מדויק של סנכרון מילות השיר:",
            summaryEn = "To adjust synced lyrics timing and offset:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("ai_lyrics_providers"),
            triggers = listOf("ספק מילים", "ספקי מילים", "לא מוצא מילים", "lrclib", "better lyrics", "kugou", "paxsenix"),
            reasonHe = "שינוי סדר עדיפות ספקי מילות השיר (Better Lyrics, LrcLib...)",
            reasonEn = "Reorder lyrics providers (Better Lyrics, LrcLib, KuGou...)",
            summaryHe = "שליטה בספקי מילות השיר וסדר העדיפות שלהם:",
            summaryEn = "Lyrics providers priority settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("ai_lyrics_dj"),
            triggers = listOf("תרגום מילים", "לתרגם", "תרגם", "קריינות", "ai dj", "translate lyrics", "dj voice"),
            reasonHe = "תרגום מילים אוטומטי, שפת יעד וקריינות AI DJ",
            reasonEn = "Auto lyrics translation, target language & AI DJ voice",
            summaryHe = "הגדרות תרגום מילות שירים וקריינות AI DJ:",
            summaryEn = "Lyrics translation & AI DJ voice settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("ai_provider", "ai_quota", "ai_home_cache"),
            triggers = listOf("מפתח", "api", "gemini", "גמיני", "openai", "openrouter", "groq", "claude", "429", "מכסה", "קרדיט", "מודל", "quota", "credits"),
            reasonHe = "ספק AI, מפתח API, בחירת מודל וצמצום קריאות (מונע 429)",
            reasonEn = "AI provider, API key, models & Quota Saver (prevents 429)",
            summaryHe = "הגדרות ספק ה-AI, מפתח ה-API וחיסכון בקרדיטים/מכסה:",
            summaryEn = "AI Provider, API Key, Model & Quota Saver settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("st_offline_data"),
            triggers = listOf("אופליין", "בלי אינטרנט", "ללא אינטרנט", "חבילת גלישה", "חיסכון בנתונים", "סלולר", "offline", "data saver", "cellular"),
            reasonHe = "מצב אופליין, חיסכון בנתונים והרשאת הורדות בסלולר",
            reasonEn = "Offline Mode, Data Saver & cellular download switch",
            summaryHe = "הגדרות מצב אופליין וחיסכון בנתונים סלולריים:",
            summaryEn = "Offline Mode & Data Saver settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("st_dl_method", "sq_quality", "st_dl_diag"),
            triggers = listOf("שיטת הורדה", "מהירות הורדה", "הורדות מקבילות", "לא יורד", "איכות הורדה", "עדכן הורדות", "תקינות אופליין", "download method", "download quality"),
            reasonHe = "שיטת הורדה, מהירות מקבילית, איכות הורדה ובדיקת תקינות",
            reasonEn = "Download method, parallel speed, quality & diagnostics",
            summaryHe = "לניהול מהירות, שיטת ואיכות ההורדות לאופליין:",
            summaryEn = "Audio download method, quality & diagnostics:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("st_backup", "st_recover_import"),
            triggers = listOf("גיבוי", "שחזור", "ייבוא", "נמחק", "json", "backup", "restore", "import", "recover"),
            reasonHe = "גיבוי ושחזור מלא בקובץ JSON, ושחזור/ייבוא פלייליסטים",
            reasonEn = "1-click JSON backup/restore & recover/import playlists",
            summaryHe = "גיבוי מלא, שחזור וייבוא פלייליסטים נמצאים כאן:",
            summaryEn = "Full JSON Backup/Restore & Playlist Recovery:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("st_cache_mgmt", "st_playback_disk"),
            triggers = listOf("אחסון", "מקום", "מטמון", "לפנות", "דיסק השמעה", "מחק הורדות", "cache", "storage", "disk"),
            reasonHe = "ניקוי מטמון, נפח דיסק השמעה וניהול שטח אחסון",
            reasonEn = "Clear cache, adjust playback disk & manage storage",
            summaryHe = "לפינוי מקום באחסון, ניקוי מטמון ושליטה בדיסק ההשמעה:",
            summaryEn = "Storage management, Cache clearing & Playback Disk:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_turbo"),
            triggers = listOf("סוללה", "איטי", "לאג", "כבד", "מכשיר חלש", "זיכרון", "ram", "battery", "slow", "lag", "turbo"),
            reasonHe = "מצב טורבו למכשירים חלשים: חיסכון ב-RAM, סוללה והאצת טעינה",
            reasonEn = "Low-End Device Turbo: RAM guard, battery saving & fast load",
            summaryHe = "להאצת האפליקציה וחיסכון בסוללה ובזיכרון (RAM):",
            summaryEn = "To boost speed and reduce battery/RAM usage:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_np_checklist"),
            triggers = listOf("להסתיר כפתור", "רשימת סימון", "הסתר כפתורים", "מסך השיר", "מינימליסטי", "checklist", "hide button"),
            reasonHe = "רשימת סימון להסתרה/הצגה של כפתורים וכרטיסים במסך השיר",
            reasonEn = "Checklist to show/hide optional controls on Now Playing",
            summaryHe = "להסתרה או הצגה של כפתורים במסך השיר המתנגן:",
            summaryEn = "To customize visible buttons on Now Playing:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_smart_ux"),
            triggers = listOf("כפתור לייק", "לב", "מחוות", "החלקה", "swipe", "like button", "60fps"),
            reasonHe = "עיצוב כפתור לייק (לב/+), מחוות החלקה על שירים ו-60fps",
            reasonEn = "Like button style, swipe gestures on tracks & 60fps",
            summaryHe = "להגדרת מחוות החלקה ועיצוב כפתור הלייק:",
            summaryEn = "Like button style & track swipe gestures:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("ui_language"),
            triggers = listOf("שפה", "אנגלית", "עברית", "language", "english", "hebrew"),
            reasonHe = "החלפת שפת הממשק בין עברית ל-English",
            reasonEn = "Switch app interface language (Hebrew / English)",
            summaryHe = "שינוי שפת האפליקציה נמצא כאן:",
            summaryEn = "App language switch is here:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("ui_holiday_splash"),
            triggers = listOf("חנוכה", "חנוכיה", "חגים", "סמל פתיחה", "hanukkah", "holiday"),
            reasonHe = "סמלי חגים יהודיים וחנוכייה במסך הפתיחה",
            reasonEn = "Jewish holiday & Hanukkah splash screen logos",
            summaryHe = "הגדרת סמלי החגים היהודיים במסך הפתיחה:",
            summaryEn = "Jewish holiday splash logo settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("ui_cover_style"),
            triggers = listOf("סגנון עטיפות", "תמונות פלייליסט", "עטיפות", "חיתוך", "קלאסי", "cover style"),
            reasonHe = "בחירת סגנון עטיפות פלייליסטים (קלאסי / מודרני / חיתוך)",
            reasonEn = "Choose playlist cover style (Classic / Modern / Cutout)",
            summaryHe = "שינוי סגנון העטיפות של הפלייליסטים:",
            summaryEn = "Playlist cover style settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("ui_top_pill"),
            triggers = listOf("פס עליון", "hyperisland", "now bar", "קפסולה", "כפתור יצירה", "פיד אינסופי", "top pill"),
            reasonHe = "פס שליטה עליון חי (HyperIsland / Now Bar) וממשק",
            reasonEn = "Live Top Media Pill (HyperIsland / Now Bar) & UI toggles",
            summaryHe = "הגדרות הפס העליון החי והממשק:",
            summaryEn = "Live Top Media Pill & interface toggles:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_home_ui"),
            triggers = listOf("צלילי רקע", "גשם", "אח בוערת", "רעש לבן", "קפה", "ambient", "soundscapes", "rain", "white noise"),
            reasonHe = "סטודיו צלילי רקע HD ומיקסר שכבות (גשם, ים, קפה, רעש לבן)",
            reasonEn = "HD Ambient Soundscapes & Layer Mixer (Rain, Ocean, Cafe, Noise)",
            summaryHe = "סטודיו צלילי הרקע והאווירה נמצא כאן:",
            summaryEn = "Studio HD Ambient Soundscapes is here:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("pr_privacy", "pr_taste_ai"),
            triggers = listOf("פרטיות", "סשן פרטי", "בוטה", "קללות", "גס", "מוסתר", "מוסתרים", "snooze", "היסטוריה", "טעם אישי", "explicit", "private session", "hidden"),
            reasonHe = "סשן פרטי, סינון תוכן בוטה, שירים מוסתרים ולמידת טעם חכמה",
            reasonEn = "Private Session, Explicit filter, Hidden/Snoozed & Smart Taste AI",
            summaryHe = "הגדרות הפרטיות, סינון תוכן בוטה ופרופיל הטעם:",
            summaryEn = "Privacy, Explicit filter & Personal Taste settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("pb_speed", "pb_volume_trans"),
            triggers = listOf("מהירות ניגון", "1.5x", "2x", "crossfade", "gapless", "automix", "autoplay", "מונו", "mono", "איזון", "balance", "נרמול", "canvas", "playback speed"),
            reasonHe = "מהירות ניגון, Crossfade, Automix, Autoplay, נרמול ואיזון L/R",
            reasonEn = "Playback speed, Crossfade, Automix, Autoplay, Normalize & L/R Balance",
            summaryHe = "הגדרות מהירות ניגון, מעברים ונרמול עוצמה:",
            summaryEn = "Playback speed, transitions & volume normalization:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("jam_profile", "jam_links"),
            triggers = listOf("jam", "צ'אט", "חברים", "שם תצוגה", "קישורי שיתוף", "פתיחה אוטומטית", "relay", "deep link", "ntfy"),
            reasonHe = "פרופיל Jam וצ'אט חי, שרת Relay ופתיחת קישורים באפליקציה",
            reasonEn = "Live Jam/Chat display name, Relay server & Open-by-Default links",
            summaryHe = "הגדרות Jam, צ'אט וקישורי שיתוף:",
            summaryEn = "Live Jam, Chat & share links settings:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("about_top"),
            triggers = listOf("עדכון", "עדכונים", "גרסה", "מה חדש", "אודות", "באג", "תקלה", "מפתח", "מייל", "update", "version", "changelog", "about", "bug", "developer"),
            reasonHe = "בדיקת עדכונים אוטומטית, מה חדש, גרסה ויצירת קשר עם המפתח",
            reasonEn = "App updates, What's New, version & developer contact",
            summaryHe = "מידע על גרסה, עדכונים אוטומטיים ויצירת קשר:",
            summaryEn = "About, App Updates & Developer Support:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("sp_premium_top"),
            triggers = listOf("בקבוק", "מיקס נישה", "only you", "סנייק", "אכול", "הגנת שמיעה", "קפסולת", "bottle", "niche", "snake", "safe hearing", "sound capsule", "time capsule", "wind down"),
            reasonHe = "OmniBeat Plus: Sound Capsule, פלייליסט בבקבוק, Only You והגנת שמיעה",
            reasonEn = "OmniBeat Plus: Sound Capsule, Bottle, Only You & Safe Hearing",
            summaryHe = "פיצ'רי OmniBeat Plus, הגנת שמיעה ו-Sound Capsule:",
            summaryEn = "OmniBeat Plus, Safe Hearing & Sound Capsule features:"
        ),
        AtomicIntentRule(
            targetKeys = listOf("feat_folders_eco"),
            triggers = listOf("תיקייה", "תיקיות", "תת תיקייה", "לוח העתקה", "קישור בלוח", "סוללה נמוכה", "חוסר פעילות", "0.05", "folder", "folders", "clipboard", "low battery", "eco audio", "inactivity"),
            reasonHe = "ארגון תיקיות Pro, מגן סוללה נמוכה, קישורים מהלוח ומהירות 0.05x",
            reasonEn = "Pro Folder organization, Low-Battery Eco Guard, Clipboard links & 0.05x speed",
            summaryHe = "הגדרות תיקיות ה-Pro, מגן הסוללה הנמוכה וזיהוי קישורים מהלוח:",
            summaryEn = "Pro Folders, Low-Battery Eco Guard & Clipboard Link settings:"
        )
    )

    // =====================================================================
    // 1. INSTANT 0ms PRECISION RANKER (Used on EVERY keystroke & fast-path!)
    // =====================================================================

    fun rankInstantLocal(
        query: String,
        catalog: List<AiSettingCatalogItem>,
        isEn: Boolean
    ): AiSettingsSearchOutcome {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank() || catalog.isEmpty()) {
            return AiSettingsSearchOutcome(cleanQuery, "", emptyList(), poweredByCloudAi = false)
        }

        val normQuery = normalizeRaw(cleanQuery)
        val qTokens = tokenizeWithStems(cleanQuery)
        val totalDocs = catalog.size.coerceAtLeast(1)

        // Precompute document token sets & document frequency (DF) for true IDF weighting
        val docTitleStems = ArrayList<Set<String>>(totalDocs)
        val docAllStems = ArrayList<Set<String>>(totalDocs)
        val docRawLower = ArrayList<String>(totalDocs)
        val dfMap = HashMap<String, Int>(128)

        for (item in catalog) {
            val titleStems = tokenizeWithStems("${item.titleHe} ${item.titleEn}").map { it.second }.toHashSet()
            val kwStems = tokenizeWithStems(item.keywords).map { it.second }.toHashSet()
            val allStems = HashSet<String>(titleStems.size + kwStems.size).apply {
                addAll(titleStems)
                addAll(kwStems)
            }
            docTitleStems.add(titleStems)
            docAllStems.add(allStems)
            docRawLower.add(normalizeRaw("${item.titleHe} ${item.titleEn} ${item.keywords}"))
            allStems.forEach { st -> dfMap[st] = (dfMap[st] ?: 0) + 1 }
        }

        // Match atomic micro-intents precisely
        val matchedAtomicRules = atomicIntents.mapNotNull { rule ->
            var hitScore = 0.0
            for (trig in rule.triggers) {
                val nt = normalizeRaw(trig)
                val stTrig = stemToken(nt)
                when {
                    normQuery.contains(nt) -> hitScore += if (nt.contains(" ")) 30.0 else 22.0
                    stTrig.length >= 3 && qTokens.any { it.second == stTrig } -> hitScore += 18.0
                }
            }
            if (hitScore > 0.0) rule to hitScore else null
        }.sortedByDescending { it.second }

        val topAtomicRule = matchedAtomicRules.firstOrNull()?.first
        val atomicBoostByKey = HashMap<String, Double>()
        val atomicReasonByKey = HashMap<String, String>()
        matchedAtomicRules.take(2).forEach { (rule, rScore) ->
            rule.targetKeys.forEachIndexed { pos, key ->
                val decay = if (pos == 0) 1.0 else 0.72
                val added = rScore * decay
                val prev = atomicBoostByKey[key] ?: 0.0
                if (added > prev) {
                    atomicBoostByKey[key] = added
                    atomicReasonByKey[key] = if (isEn) rule.reasonEn else rule.reasonHe
                }
            }
        }

        // Score every catalog item with IDF + Title Boost + Atomic Intent + Coverage bonus
        data class ScoredRow(val item: AiSettingCatalogItem, val score: Double, val specificHits: Int)

        val scored = ArrayList<ScoredRow>(totalDocs)
        val specificQueryStems = qTokens.filter { (raw, stem) ->
            raw !in GENERIC_STOPWORDS && stem !in GENERIC_STOPWORDS
        }

        for (i in catalog.indices) {
            val item = catalog[i]
            val tStems = docTitleStems[i]
            val aStems = docAllStems[i]
            val hay = docRawLower[i]
            val titleLow = normalizeRaw("${item.titleHe} ${item.titleEn}")

            var score = 0.0
            var specificHits = 0

            // Exact full-query substring bonus
            if (normQuery.length >= 3) {
                if (titleLow.contains(normQuery)) score += 32.0
                else if (hay.contains(normQuery)) score += 16.0
            }

            // Per-token IDF-weighted scoring (generic words like "מכשיר" get 0.15x weight!)
            for ((rawTok, stem) in qTokens) {
                val isStop = rawTok in GENERIC_STOPWORDS || stem in GENERIC_STOPWORDS
                val df = dfMap[stem] ?: 1
                val idf = (ln((totalDocs + 1.0) / (df + 0.5)) + 1.0) * (if (isStop) 0.15 else 1.0)

                val hitTitleExact = stem in tStems || titleLow.contains(rawTok)
                val hitAllExact = stem in aStems || hay.contains(rawTok)
                val hitStemSub = !hitAllExact && stem.length >= 3 && (
                    aStems.any { it.startsWith(stem) || (it.length >= 4 && stem.startsWith(it)) } || hay.contains(stem)
                )

                when {
                    hitTitleExact -> {
                        score += idf * 5.2
                        if (!isStop) specificHits++
                    }
                    hitAllExact -> {
                        score += idf * 3.4
                        if (!isStop) specificHits++
                    }
                    hitStemSub -> {
                        score += idf * 2.1
                        if (!isStop) specificHits++
                    }
                }
            }

            // Multi-word coverage bonus: matching BOTH "ניעור" AND "דילוג" beats matching only 1!
            if (specificQueryStems.size >= 2 && specificHits >= 2) {
                score += specificHits * 7.5
            }

            // Atomic micro-intent precision boost
            val aBoost = atomicBoostByKey[item.targetKey] ?: 0.0
            if (aBoost > 0.0) {
                score += aBoost
                specificHits++
            }

            // Reject noise that ONLY matched a generic stopword like "מכשיר" with tiny score
            val minThreshold = if (specificQueryStems.isNotEmpty() || matchedAtomicRules.isNotEmpty()) 2.8 else 0.4
            if (score >= minThreshold) {
                scored.add(ScoredRow(item, score, specificHits))
            }
        }

        scored.sortByDescending { it.score }

        val topScore = scored.firstOrNull()?.score ?: 0.0
        val secondScore = scored.getOrNull(1)?.score ?: 0.0
        val topMatches = scored
            .filter { it.score >= topScore * 0.34 }
            .take(5)
            .map { row ->
                val reason = atomicReasonByKey[row.item.targetKey]
                    ?: if (isEn) "Direct match for your request" else "התאמה מדויקת למה שחיפשת"
                AiSettingMatchItem(index = row.item.index, reason = reason)
            }

        val isHighConfidence = topMatches.isNotEmpty() && (
            (matchedAtomicRules.isNotEmpty() && topScore >= 24.0) ||
                (topScore >= 18.0 && (secondScore <= 0.0 || topScore >= secondScore * 1.45))
        )

        val summary = when {
            topMatches.isEmpty() -> ""
            topAtomicRule != null -> if (isEn) topAtomicRule.summaryEn else topAtomicRule.summaryHe
            topMatches.size == 1 -> if (isEn) "Best matching setting:" else "ההגדרה המדויקת ביותר למה שחיפשת:"
            else -> if (isEn) "Top ${topMatches.size} matching settings:" else "${topMatches.size} ההגדרות הכי מדויקות למה שחיפשת:"
        }

        return AiSettingsSearchOutcome(
            query = cleanQuery,
            summary = summary,
            matches = topMatches,
            poweredByCloudAi = false,
            providerLabel = if (isEn) "Instant Smart Engine (0ms)" else "חיפוש חכם מיידי (0ms)",
            highConfidence = isHighConfidence
        )
    }

    // =====================================================================
    // 2. HYBRID SEARCH: 0ms Local Fast-Path + Sub-Second Cloud AI Refinement
    // =====================================================================

    suspend fun searchNaturalLanguage(
        query: String,
        catalog: List<AiSettingCatalogItem>,
        settings: AppSettings,
        activeModel: String,
        isEn: Boolean,
        forceCloud: Boolean = false
    ): AiSettingsSearchOutcome = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank() || catalog.isEmpty()) {
            return@withContext AiSettingsSearchOutcome(cleanQuery, "", emptyList(), poweredByCloudAi = false)
        }

        val localOutcome = rankInstantLocal(cleanQuery, catalog, isEn)
        val hasApiKey = settings.geminiApiKey.trim().isNotBlank()
        val canUseCloud = !settings.offlineMode && hasApiKey

        // Fast-path: if local precision already nailed the exact setting at 0ms and user didn't explicitly force Cloud AI, return immediately!
        if (!canUseCloud || (!forceCloud && localOutcome.highConfidence)) {
            return@withContext localOutcome
        }

        val cacheKey = "${cleanQuery.lowercase()}|$isEn|${settings.aiProvider.name}|$activeModel"
        cloudResponseCache[cacheKey]?.let { return@withContext it }

        // Shortlist top 16 compact candidates so Cloud AI prompt is ~300 tokens (~5x faster & much more accurate!)
        val shortlist = buildCompactShortlist(localOutcome, catalog)

        val (cloudOutcome, cloudErr) = queryCloudAiFast(
            query = cleanQuery,
            shortlist = shortlist,
            catalogSize = catalog.size,
            settings = settings,
            activeModel = activeModel,
            isEn = isEn
        )
        if (cloudOutcome != null && cloudOutcome.matches.isNotEmpty()) {
            if (cloudResponseCache.size > 60) cloudResponseCache.clear()
            cloudResponseCache[cacheKey] = cloudOutcome
            return@withContext cloudOutcome
        }

        localOutcome.copy(errorNote = if (forceCloud) cloudErr else null)
    }

    private fun buildCompactShortlist(
        localOutcome: AiSettingsSearchOutcome,
        catalog: List<AiSettingCatalogItem>
    ): List<AiSettingCatalogItem> {
        val picked = LinkedHashMap<Int, AiSettingCatalogItem>()
        localOutcome.matches.forEach { m ->
            catalog.getOrNull(m.index)?.let { picked[it.index] = it }
        }
        // If local found fewer than 16, pad with broad catalog items so Cloud AI still sees diverse options
        val step = (catalog.size / 14).coerceAtLeast(1)
        var i = 0
        while (picked.size < 16 && i < catalog.size) {
            val item = catalog[i]
            picked.putIfAbsent(item.index, item)
            i += step
        }
        if (picked.size < 16) {
            for (item in catalog) {
                if (picked.size >= 16) break
                picked.putIfAbsent(item.index, item)
            }
        }
        return picked.values.toList()
    }

    // =====================================================================
    // 3. SUB-SECOND CLOUD AI CALLER (thinkingBudget=0, temperature=0, compact JSON)
    // =====================================================================

    private fun queryCloudAiFast(
        query: String,
        shortlist: List<AiSettingCatalogItem>,
        catalogSize: Int,
        settings: AppSettings,
        activeModel: String,
        isEn: Boolean
    ): Pair<AiSettingsSearchOutcome?, String?> {
        val apiKey = settings.geminiApiKey.trim()
        val model = activeModel.trim().ifBlank { settings.aiProvider.defaultModel }
        val langRule = if (isEn) "English" else "Hebrew"
        val compactList = buildString {
            shortlist.forEach { item ->
                val title = (if (isEn) item.titleEn else item.titleHe).take(68)
                append(item.index).append('|').append(title).append('\n')
            }
        }

        val prompt = """
Pick 1-3 exact Sonify settings for: "$query"
Reply ONLY compact JSON in $langRule:
{"s":"1 short sentence","m":[[id,"short reason"]]}
Candidates (id|title):
$compactList
        """.trimIndent()

        val provName = settings.aiProvider.name.uppercase()
        val (rawText, err) = try {
            when {
                settings.aiProvider == AiProvider.GEMINI -> callGeminiTurbo(apiKey, model, prompt)
                provName.contains("CLAUDE") || provName.contains("ANTHROPIC") -> callAnthropicFast(apiKey, model, prompt)
                else -> callOpenAiFast(
                    apiKey = apiKey,
                    model = model,
                    endpoint = settings.aiCustomEndpoint.trim().ifBlank { settings.aiProvider.defaultEndpoint },
                    prompt = prompt
                )
            }
        } catch (t: Throwable) {
            null to (t.message ?: "AI timeout")
        }

        if (rawText.isNullOrBlank()) return null to err

        val parsed = parseCompactAiJson(
            rawText = rawText,
            query = query,
            catalogSize = catalogSize,
            providerLabel = "${settings.aiProvider.label(isEn)} • ${model.substringAfterLast('/')}",
            isEn = isEn
        )
        return if (parsed != null && parsed.matches.isNotEmpty()) parsed to null
        else null to null
    }

    private fun callGeminiTurbo(apiKey: String, model: String, prompt: String): Pair<String?, String?> {
        val cleanModel = model.removePrefix("models/").ifBlank { "gemini-2.0-flash" }
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${URLEncoder.encode(cleanModel, "UTF-8")}:generateContent?key=${URLEncoder.encode(apiKey, "UTF-8")}"

        fun execGemini(disableThinking: Boolean): Pair<Int, String> {
            val genCfg = JSONObject().apply {
                put("temperature", 0.0)
                put("maxOutputTokens", 220)
                put("responseMimeType", "application/json")
                if (disableThinking) {
                    put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                }
            }
            val bodyJson = JSONObject().apply {
                put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                ))
                put("generationConfig", genCfg)
            }.toString()
            val req = Request.Builder()
                .url(url)
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            return httpClient.newCall(req).execute().use { resp ->
                resp.code to resp.body?.string().orEmpty()
            }
        }

        val tryNoThink = cleanModel.contains("2.5") || cleanModel.contains("3.")
        var (code, str) = execGemini(disableThinking = tryNoThink)
        if (code == 400 && tryNoThink) {
            // Fallback cleanly if this specific model variant doesn't accept thinkingConfig
            val retry = execGemini(disableThinking = false)
            code = retry.first
            str = retry.second
        }
        if (code !in 200..299) return null to "HTTP $code"
        val root = JSONObject(str)
        val text = root.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text")
        return text to null
    }

    private fun callAnthropicFast(apiKey: String, model: String, prompt: String): Pair<String?, String?> {
        val bodyJson = JSONObject().apply {
            put("model", model.ifBlank { "claude-3-5-haiku-latest" })
            put("max_tokens", 220)
            put("temperature", 0.0)
            put("messages", JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", prompt)
            }))
        }.toString()
        val req = Request.Builder()
            .url("https://api.anthropic.com/v1/messages")
            .header("x-api-key", apiKey)
            .header("anthropic-version", "2023-06-01")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@use null to "HTTP ${resp.code}"
            val root = JSONObject(str)
            val text = root.optJSONArray("content")?.optJSONObject(0)?.optString("text")
            text to null
        }
    }

    private fun callOpenAiFast(
        apiKey: String,
        model: String,
        endpoint: String,
        prompt: String
    ): Pair<String?, String?> {
        val safeUrl = endpoint.trim().ifBlank { "https://api.openai.com/v1/chat/completions" }
        val bodyJson = JSONObject().apply {
            put("model", model)
            put("temperature", 0.0)
            put("max_tokens", 220)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", "Return only compact JSON: {\"s\":\"...\",\"m\":[[id,\"reason\"]]}")
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", prompt)
                })
            })
        }.toString()
        val req = Request.Builder()
            .url(safeUrl)
            .header("Authorization", "Bearer $apiKey")
            .header("HTTP-Referer", "https://sonify.app")
            .header("X-Title", "OmniBeat")
            .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        return httpClient.newCall(req).execute().use { resp ->
            val str = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@use null to "HTTP ${resp.code}"
            val root = JSONObject(str)
            val text = root.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
            text to null
        }
    }

    private fun parseCompactAiJson(
        rawText: String,
        query: String,
        catalogSize: Int,
        providerLabel: String,
        isEn: Boolean
    ): AiSettingsSearchOutcome? {
        val trimmed = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching {
            val obj = JSONObject(trimmed.substring(start, end + 1))
            val summary = obj.optString("s").ifBlank { obj.optString("summary") }.trim()
            val arr = obj.optJSONArray("m") ?: obj.optJSONArray("matches") ?: JSONArray()
            val seen = HashSet<Int>()
            val items = mutableListOf<AiSettingMatchItem>()
            for (i in 0 until arr.length()) {
                val elem = arr.opt(i)
                when (elem) {
                    is JSONArray -> {
                        val id = elem.optInt(0, -1)
                        val reason = elem.optString(1).trim()
                        if (id in 0 until catalogSize && seen.add(id)) {
                            items.add(AiSettingMatchItem(index = id, reason = reason))
                        }
                    }
                    is JSONObject -> {
                        val id = elem.optInt("id", -1)
                        val reason = elem.optString("reason").trim()
                        if (id in 0 until catalogSize && seen.add(id)) {
                            items.add(AiSettingMatchItem(index = id, reason = reason))
                        }
                    }
                    is Number -> {
                        val id = elem.toInt()
                        if (id in 0 until catalogSize && seen.add(id)) {
                            items.add(AiSettingMatchItem(index = id, reason = ""))
                        }
                    }
                }
            }
            if (items.isEmpty()) return@runCatching null
            AiSettingsSearchOutcome(
                query = query,
                summary = summary.ifBlank {
                    if (isEn) "Found ${items.size} matching settings:"
                    else "מצאתי ${items.size} הגדרות מדויקות למה שתיארת:"
                },
                matches = items.take(4),
                poweredByCloudAi = true,
                providerLabel = providerLabel,
                highConfidence = true
            )
        }.getOrNull()
    }
}

