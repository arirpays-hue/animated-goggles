package com.sonify.app

import kotlin.math.abs
import kotlin.math.min

data class SemanticSynonymCluster(
    val id: String,
    val canonicalHe: String,
    val canonicalEn: String,
    val terms: List<String>
)

/**
 * Massive Offline Bilingual Synonym, Transliteration, Phonetic & Keyboard-Layout Lexicon.
 * Powers instant offline search & 'Did you mean...?' across Settings, Offline Songs, Playlists & Library
 * with ZERO internet required (~2,400+ searchable Hebrew/English/slang/typo word forms).
 */
object OfflineSmartSearchLexicon {

    val clusters: List<SemanticSynonymCluster> = listOf(
        SemanticSynonymCluster("eq_sound", "אקולייזר 10 ערוצים", "10-Band Equalizer", listOf("אקולייזר", "אקוולייזר", "אקוליזר", "אקולייזיר", "אקו", "אקווילזר", "איקיו", "איקו", "אקוו", "ערוצים", "תדרים", "הרץ", "דציבל", "באס", "בס", "באסים", "בסים", "טרבל", "גבוהים", "נמוכים", "מידים", "צליל", "סאונד", "שמע", "אודיו", "קול", "שמיעה", "עוצמה", "הגברה", "בוסט", "באס בוסט", "ווקאל", "קולות", "שירה", "פלאט", "שטוח", "איפוס סאונד", "פריסט", "פריסטים", "הגדרות סאונד", "הגדרות שמע", "כיוון סאונד", "כיוונון", "כיוון צליל", "מיקסר", "אפקטים", "אפקט", "צלילות", "בהירות", "חמימות", "עומק", "במה", "מרחבי", "סראונד", "דולבי", "אטמוס", "היי פיי", "equalizer", "eq", "equaliser", "10 band", "ten band", "bands", "frequency", "frequencies", "hz", "khz", "db", "bass", "bass boost", "sub bass", "subbass", "lows", "mids", "highs", "treble", "clarity", "vocal", "vocals", "flat", "preset", "presets", "sound", "audio", "dsp", "mixer", "tone", "acoustic", "warmth", "punch", "surround", "spatial", "dolby", "atmos", "hifi", "hi-fi", "studio", "mastering", "tuning", "gain")),
        SemanticSynonymCluster("ai_sound_master", "שיפור מוזיקה ב-AI", "AI Music Enhancement", listOf("שיפור מוזיקה", "שיפור שיר", "שיפור סאונד", "שיפור שמע", "מאסטרינג", "מאסטר", "אולפן", "אולפני", "צרידות", "מניעת צרידות", "רעש", "עיוות", "דיסטורשן", "בוץ", "עמום", "צליל עמום", "צליל צורם", "ריכוך", "ניקוי", "שירה וכלים", "זיהוי זאנר", "זאנר אוטומטי", "התאמה לשיר", "למידת אמן", "מעבדת סאונד", "מעבדה", "סאונד לאב", "מצב נסיעה", "ראיית עטיפה", "מצב רוח", "הדרום", "מרווח", "ai sound", "ai enhance", "sound master", "ai mastering", "enhance", "enhancer", "de-harshing", "deharshing", "harsh", "harshness", "mud cut", "muddy", "muffled", "distortion", "clipping", "headroom", "limiter", "compressor", "dynamic range", "loudness", "vocal separation", "instrumental", "sound lab", "ai lab", "mood vision", "cover mood", "auto genre", "smart sound", "cleanest stream", "audio polish", "studio sound")),
        SemanticSynonymCluster("adaptive_device_audio", "התאמת סאונד למכשיר ואוזניות", "Adaptive Device & Headphones Audio", listOf("אוזניות", "אוזניה", "אזניות", "אזניה", "בלוטוס", "בלוטות", "בלוטות'", "בלותות", "אלחוטי", "אלחוטיות", "איירפודס", "איירפוד", "גלקסי באדס", "באדס", "סוני", "בוז", "גייביאל", "ג'יי בי אל", "רמקול", "רמקולים", "רמקול טלפון", "רמקול פנימי", "ספיקר", "בוקסא", "בוקסה", "מערכת רכב", "אוטו", "רכב", "חוטיות", "כבל", "אוקס", "דאק", "ממיר", "מגבר", "יו אס בי", "צליל שטוח", "התאמת מכשיר", "פרופיל מכשיר", "זיהוי אוזניות", "זיהוי מכשיר", "פלט שמע", "יציאת שמע", "התקני שמע", "התקן", "headphones", "headphone", "earbuds", "earphones", "headset", "bluetooth", "bt", "a2dp", "ble", "wireless", "airpods", "buds", "sony", "bose", "jbl", "beats", "sennheiser", "speaker", "speakers", "phone speaker", "car audio", "car stereo", "wired", "aux", "usb", "dac", "usb dac", "amp", "amplifier", "flat audio", "adaptive audio", "device profile", "output device", "audio output", "per device", "named device")),
        SemanticSynonymCluster("lyrics_sync", "מילים מסונכרנות וקיזוז זמן", "Synced Lyrics & Timing Offset", listOf("מילים", "מילות שיר", "ליריקס", "ליריק", "ליריקה", "שירה", "כתוביות", "טקסט", "תמלול", "סנכרון", "סינכרון", "מסונכרן", "מסונכרנות", "לא מסונכרן", "באיחור", "מקדים", "מאחר", "דיליי", "השהיה", "עיכוב", "קיזוז", "הזזה", "אופסט", "תזמון", "זמן מילים", "קפיצה לשורה", "באמצע שיר", "תרגום", "תרגום מילים", "מתורגם", "שפת מקור", "עברית", "אנגלית", "גופן", "גודל טקסט", "פונט", "שיתוף ציטוט", "כרטיס מילים", "תמונת מילים", "חיפוש ידני", "קריוקי", "lyrics", "lyric", "lrc", "synced", "sync", "unsynced", "offset", "delay", "latency", "timing", "drift", "out of sync", "too fast", "too slow", "early", "late", "shift", "ms", "milliseconds", "calibrate", "translate", "translation", "translated", "subtitles", "captions", "transcript", "font size", "quote card", "lrclib", "simpmusic", "netease", "karaoke", "sing along", "mid song", "snap")),
        SemanticSynonymCluster("video_clips", "וידאו וקליפים רשמיים", "Video & Official Music Clips", listOf("קליפ", "קליפים", "וידאו", "וידיאו", "סרטון", "סרטונים", "קליפ רשמי", "קליפים רשמיים", "רזולוציה", "איכות וידאו", "איכות קליפ", "מסך מלא", "פולסקרין", "לרוחב", "סיבוב מסך", "קטיעות", "קוטע", "נתקע", "תקוע", "מקרטע", "קרטוע", "לאגים", "לאג", "פריימים", "חלק", "השארת מסך דולק", "כיבוי מסך", "מסך דולק", "מסך ער", "מצב וידאו", "מעבר לאודיו", "מעבר לווידאו", "זכור קליפ", "אודיו בלבד", "יוטיוב", "קנבס", "קאנבס", "אנימציה", "הופעה חיה", "video", "videos", "clip", "clips", "music video", "official video", "omv", "mv", "resolution", "720p", "480p", "360p", "1080p", "hd", "sd", "fps", "30fps", "60fps", "h264", "avc", "avc1", "hls", "stutter", "stuttering", "lag", "lagging", "choppy", "freeze", "buffering", "smooth", "fullscreen", "landscape", "keep screen on", "screen awake", "awake", "canvas", "switch to video", "switch to audio", "always video", "always audio", "remember video", "webview", "exoplayer")),
        SemanticSynonymCluster("downloads_offline", "הורדות ומצב אופליין", "Downloads & Offline Mode", listOf("הורדה", "הורדות", "להוריד", "יורד", "ירד", "מתעכב", "איטי", "הורדה איטית", "הורדה מהירה", "אופליין", "אופ ליין", "לא מקוון", "בלי אינטרנט", "ללא אינטרנט", "בלי קליטה", "ללא קליטה", "טיסה", "מצב טיסה", "טורבו", "מקבילי", "ערוצים מקבילים", "חיבורים", "מהירות הורדה", "שיטת הורדה", "הורד פלייליסט", "הורד חסרים", "הורדה אוטומטית", "בטעינה", "מטען", "סוללה", "אחוזי סוללה", "בדיקת תקינות", "תקינות", "קובץ פגום", "קבצים פגומים", "ניקוי שאריות", "דיאגנוסטיקה", "לוג הורדות", "סלולר", "נתונים", "וויפיי", "וייפיי", "וויי פיי", "download", "downloads", "downloading", "offline", "offline mode", "no internet", "airplane", "flight", "turbo", "multi range", "parallel", "threads", "connections", "speed", "slow download", "fast download", "download method", "hls turbo", "micro burst", "ytdlp", "yt-dlp", "proxy", "bulk download", "auto offline", "smart offline", "charging", "charger", "battery", "integrity", "corrupt", "repair", "diagnostics", "telemetry", "missing tracks", "wifi only", "cellular download", "mobile data")),
        SemanticSynonymCluster("storage_cache_disk", "אחסון, מטמון ודיסק השמעה", "Storage, Cache & Playback Disk", listOf("אחסון", "זיכרון", "זכרון", "מקום", "מקום פנוי", "תפוס", "מלא", "ג'יגה", "מגה", "נפח", "מטמון", "קאש", "קש", "ניקוי", "לנקות", "נקה", "מחיקה", "מחק", "פנה מקום", "דיסק", "דיסק השמעה", "טעינה מוקדמת", "פריקאש", "פריוורם", "קבצים מקומיים", "קבצי מכשיר", "סריקה", "סרוק", "תיקייה", "תיקיות", "אמ פי 3", "פלאק", "תמונות עטיפה", "storage", "space", "memory", "disk", "playback disk", "cache", "clear cache", "clean", "cleanup", "free space", "mb", "gb", "precache", "prewarm", "pre-stream", "prestream", "local files", "device audio", "scan", "scan files", "mp3", "flac", "wav", "m4a", "opus", "temp files", "tmp", "part", "delete downloads")),
        SemanticSynonymCluster("stream_sources_innertube", "מקורות סטרים, שרתים ו-InnerTube", "Stream Sources & InnerTube Clients", listOf("מקור", "מקורות", "סטרים", "סטרימינג", "הזרמה", "איכות", "ביטרייט", "קצב נתונים", "לוסלס", "שרת", "שרתים", "מנוע", "מנוע הזרמה", "יוטיוב מיוזיק", "סאבסוניק", "נבידרום", "ג'ליפין", "אינרטוב", "טורבו", "מרוץ לקוחות", "בדיקת מהירות", "פינג", "השהיה", "סדר עדיפות", "קליטה חלשה", "רשת חלשה", "חיסכון בנתונים", "דאטה", "חבילת גלישה", "גלישה", "stream", "streaming", "source", "sources", "innertube", "android vr", "visionos", "ios", "tvhtml5", "web_remix", "web_creator", "client", "clients", "server", "subsonic", "opensubsonic", "navidrome", "lossless", "bitrate", "kbps", "quality", "wifi quality", "cellular quality", "data saver", "weak network", "weak signal", "slow internet", "4g", "5g", "lte", "race mode", "speed test", "benchmark")),
        SemanticSynonymCluster("ai_api_models", "בינה מלאכותית, API ומודלים", "AI API, Models & Quota Saver", listOf("בינה מלאכותית", "בינה", "איי איי", "אייאיי", "מפתח", "מפתח api", "קוד api", "טוקן", "חיבור", "מודל", "מודלים", "ג'מיני", "גמיני", "גוגל", "אופן איי איי", "צ'אט ג'יפיטי", "ג'יפיטי", "קלוד", "גרוק", "דיפסיק", "אופן ראוטר", "ספק", "שרת מותאם", "אנדפוינט", "בדיקת חיבור", "מכסה", "חריגה", "שגיאה 429", "צמצום קריאות", "חיסכון בקריאות", "עטיפות ai", "יצירת תמונה", "קריינות", "די ג'יי", "דיג'יי", "תקליטן", "סטודיו", "פלייליסט חכם", "ai", "api", "api key", "key", "token", "provider", "model", "models", "gemini", "flash", "pro", "openai", "gpt", "chatgpt", "claude", "anthropic", "groq", "llama", "deepseek", "openrouter", "endpoint", "custom", "quota", "quota saver", "429", "rate limit", "limit", "imagen", "dalle", "dall-e", "ai cover", "ai covers", "ai dj", "dj voice", "tts", "voice", "ai playlist", "test api")),
        SemanticSynonymCluster("playback_controls", "ניגון, מהירות, Crossfade ומעברים", "Playback, Speed & Transitions", listOf("ניגון", "השמעה", "נגן", "מהירות", "מהירות ניגון", "האצה", "האטה", "קצב", "פיץ'", "מעבר", "מעברים", "קרוספייד", "פייד", "עמעום", "חלק", "ללא הפסקות", "גאפלס", "אוטומיקס", "אוטופליי", "המשך אוטומטי", "ניגון אוטומטי", "ערבוב", "שאפל", "סמארט שאפל", "חזרה", "ריפיט", "נרמול", "נרמול עוצמה", "ווליום", "איזון", "שמאל ימין", "מונו", "סטריאו", "רקע", "ניגון ברקע", "ווייקלוק", "באפר", "טיימר", "טיימר שינה", "שינה", "כיבוי אוטומטי", "לופ", "לופ ab", "חזרה על קטע", "סימנייה", "סימניות", "רגעים", "דילוג", "15 שניות", "30 שניות", "playback", "play", "player", "speed", "rate", "tempo", "crossfade", "fade", "gapless", "automix", "autoplay", "shuffle", "smart shuffle", "repeat", "normalize", "normalization", "volume", "balance", "mono", "stereo", "background", "wakelock", "wake lock", "buffer", "sleep", "sleep timer", "timer", "ab loop", "a-b loop", "loop", "bookmark", "bookmarks", "skip", "seek", "scrub", "queue", "energy flow")),
        SemanticSynonymCluster("ui_theme_covers", "ממשק, שפה, עטיפות ופס עליון", "Interface, Language, Covers & Top Pill", listOf("ממשק", "עיצוב", "נראות", "תצוגה", "ערכה", "ערכת נושא", "צבע", "צבעים", "כהה", "שחור", "שפה", "עברית", "אנגלית", "כיוון", "ימין לשמאל", "סגנון", "עטיפה", "עטיפות", "קאבר", "חיתוך אמן", "קאטאאוט", "סגנון ישן", "קלאסי", "ספוטיפיי", "מינימליסטי", "פינות", "פס עליון", "קפסולה", "אי דינמי", "התראת מדיה", "מסך נעילה", "ווידג'ט", "וידג'ט", "מכשיר", "פיקסל", "שיאומי", "הייפראואס", "סמסונג", "וואן יו איי", "וואן פלוס", "נאתינג", "טאבלט", "כפתור לייק", "לב", "פלוס", "מחוות", "החלקה", "סווייפ", "אנימציות", "ביצועים", "60fps", "רשימת סימון", "הסתר כפתורים", "התאמה אישית", "כפתור יצירה", "פיד אינסופי", "ui", "interface", "theme", "design", "appearance", "language", "hebrew", "english", "rtl", "ltr", "cover", "covers", "artwork", "cutout", "classic", "original art", "cover studio", "top pill", "media pill", "hyperisland", "now bar", "dynamic island", "lockscreen", "widget", "material you", "pixel", "aosp", "hyperos", "xiaomi", "samsung", "one ui", "oxygenos", "nothing", "tablet", "like button", "heart", "plus", "swipe", "gestures", "animations", "performance", "battery saver", "checklist", "visibility", "hide buttons", "customize", "minimal", "nav bar", "create button", "infinite feed")),
        SemanticSynonymCluster("workout_car_ambient", "נהיגה, אימון, צלילי שינה וקריוקי", "Drive, Workout, Soundscapes & Karaoke", listOf("נהיגה", "רכב", "אוטו", "כביש", "נסיעה", "אימון", "כושר", "חדר כושר", "ריצה", "ספורט", "כפתורים גדולים", "נעילת כיס", "כיס", "לחיצות שגויות", "דק מהיר", "קוויק דק", "צלילי רקע", "צלילי שינה", "גשם", "ים", "גלים", "אוקיינוס", "יער", "אש", "מדורה", "רעש חום", "רעש לבן", "הרגעה", "מדיטציה", "ריכוז", "לימודים", "קריוקי", "הורדת שירה", "מיקסר שירה", "דירוג", "כוכבים", "הערות", "קבלה", "רצף", "סטטיסטיקות", "סיכום", "ראפד", "היסטוריה", "car", "car mode", "drive", "driving", "commute", "workout", "gym", "running", "fitness", "sport", "quick deck", "pocket lock", "pocket", "big buttons", "large controls", "ambient", "soundscape", "soundscapes", "rain", "ocean", "waves", "forest", "fire", "brown noise", "white noise", "relax", "focus", "study", "meditation", "karaoke", "sing along", "vocal remover", "rating", "stars", "notes", "receipt", "streak", "stats", "wrapped", "history", "listening stats")),
        SemanticSynonymCluster("jam_social_links", "Jam חי, צ'אט, חברים וקישורים", "Live Jam, Chat, Friends & Deep Links", listOf("ג'אם", "גאם", "האזנה משותפת", "ביחד", "חדר", "קוד חדר", "חברים", "חבר", "צ'אט", "צאט", "הודעות", "שם תצוגה", "פרופיל", "שיתוף", "שתף", "קישור", "לינק", "פתיחה אוטומטית", "ברירת מחדל", "סריקה", "ברקוד", "קיו אר", "בלנד", "מיזוג טעם", "שרת ריליי", "סנכרון חדר", "jam", "live jam", "party", "listen together", "room", "room code", "friends", "chat", "messages", "display name", "profile", "share", "link", "deep link", "open by default", "qr", "qr code", "scan", "blend", "relay", "ntfy", "sync", "tolerance", "collaborative")),
        SemanticSynonymCluster("privacy_backup_diag", "פרטיות, Snooze, גיבוי ואבחון", "Privacy, Snooze, Backup & Diagnostics", listOf("פרטיות", "פרטי", "סשן פרטי", "נסתר", "אינקוגניטו", "בוטה", "תוכן בוטה", "מילים גסות", "גס", "נקי", "מוסתר", "מוסתרים", "הסתר שיר", "החרג אמן", "השהיה", "השהיית 30 יום", "סנוז", "דלג", "גיבוי", "שחזור", "ייצוא", "ייבוא", "קובץ גיבוי", "ג'ייסון", "סשן", "שחזור סשן", "פלייליסטים מחוקים", "אבחון", "בריאות", "הרשאות", "התראות", "עדכונים", "שחרורים חדשים", "הופעות", "אירועים חיים", "איפוס", "איפוס הגדרות", "ברירת מחדל", "שירים שאהבתי", "לייקים", "מועדפים", "privacy", "private", "private session", "incognito", "explicit", "clean", "hidden", "unhide", "exclude", "snooze", "30 days", "mute track", "skip", "backup", "restore", "export", "import", "json", "session", "session restore", "recover", "deleted playlists", "diagnostics", "health", "permissions", "notifications", "new releases", "concerts", "live events", "reset", "defaults", "liked songs", "favorites")),
        SemanticSynonymCluster("genre_pop", "פופ", "Pop", listOf("פופ", "להיטים", "להיט", "מצעד", "מצעדים", "מיינסטרים", "חדש", "חדשים", "פופ ישראלי", "פופ עולמי", "pop", "hits", "top hits", "charts", "chart", "mainstream", "trending", "hot", "viral", "radio", "2025", "2026")),
        SemanticSynonymCluster("genre_hiphop", "היפ-הופ וראפ", "Hip-Hop & Rap", listOf("ראפ", "היפ הופ", "היפהופ", "טראפ", "דריל", "ביט", "ביטים", "פריסטייל", "ראפ ישראלי", "ראפר", "ראפרים", "rap", "hip hop", "hip-hop", "hiphop", "trap", "drill", "beats", "freestyle", "rapper", "bars", "boom bap", "phonk")),
        SemanticSynonymCluster("genre_mizrahi", "מזרחית וישראלי", "Mizrahi & Israeli", listOf("מזרחית", "מזרחי", "ים תיכוני", "ישראלי", "ישראלית", "מוזיקה ישראלית", "חפלה", "שמח", "מסיבה ישראלית", "דרבוקה", "סלסולים", "ים תיכונית", "עברית", "שירים בעברית", "mizrahi", "israeli", "hebrew", "mediterranean", "hafla", "israel", "tel aviv", "ivrit")),
        SemanticSynonymCluster("genre_rock_metal", "רוק ומטאל", "Rock & Metal", listOf("רוק", "רוק ישראלי", "רוק קלאסי", "רוק אלטרנטיבי", "אינדי", "פאנק", "גראנג'", "מטאל", "רוק כבד", "גיטרה", "גיטרות", "חשמלית", "תופים", "להקה", "להקות", "rock", "alt rock", "alternative", "indie", "metal", "heavy metal", "punk", "grunge", "guitar", "band", "classic rock")),
        SemanticSynonymCluster("genre_electronic", "אלקטרוני ודאנס", "Electronic & Dance", listOf("אלקטרוני", "אלקטרונית", "דאנס", "טראנס", "טכנו", "האוס", "דיפ האוס", "דאבסטפ", "סינת'ווייב", "מסיבה", "מסיבות", "קלאב", "מועדון", "רייב", "די ג'יי", "רמיקס", "מיקס", "electronic", "edm", "dance", "trance", "techno", "house", "deep house", "dubstep", "synthwave", "dnb", "drum and bass", "party", "club", "rave", "remix", "mix", "dj", "festival", "psytrance")),
        SemanticSynonymCluster("genre_chill_rnb", "צ'יל, רגוע ו-R&B", "Chill, Lo-Fi & R&B", listOf("צ'יל", "ציל", "רגוע", "שקט", "שקטים", "לילה", "ללילה", "לשינה", "לופיי", "לו-פיי", "אקוסטי", "אקוסטית", "בלדה", "בלדות", "עצוב", "עצובים", "רומנטי", "אהבה", "שבור", "געגוע", "נשמה", "ג'אז", "בלוז", "פסנתר", "chill", "calm", "quiet", "relax", "relaxing", "lofi", "lo-fi", "rnb", "r&b", "soul", "jazz", "blues", "acoustic", "unplugged", "ballad", "sad", "heartbreak", "romantic", "love", "piano", "night", "late night", "ambient")),
        SemanticSynonymCluster("genre_ost_anime_gaming", "גיימינג, אנימה ופסקולים", "Gaming, Anime & OST", listOf("גיימינג", "משחקים", "פסקול", "פסקולים", "אנימה", "סרטים", "סדרות", "אפי", "דרמטי", "ארקיין", "סייברפאנק", "וויטצ'ר", "לגו", "סטאר וורס", "מלחמת הכוכבים", "gaming", "gamer", "game", "ost", "soundtrack", "anime", "opening", "ending", "movie", "cinema", "epic", "arcane", "league of legends", "cyberpunk", "edgerunners", "witcher", "star wars", "zelda", "nintendo")),
        SemanticSynonymCluster("format_podcast_book", "פודקאסטים וספרי אודיו", "Podcasts & Audiobooks", listOf("פודקאסט", "פודקאסטים", "פרק", "פרקים", "תוכנית", "ראיון", "ראיונות", "שיחה", "שיחות", "דיבורים", "ספר", "ספרים", "ספר שמע", "ספר אודיו", "ספרי שמע", "ספרי אודיו", "ספר מוקלט", "הרצאה", "סיפור", "היסטוריה", "פשע אמיתי", "podcast", "podcasts", "episode", "episodes", "show", "interview", "talk", "audiobook", "audiobooks", "book", "story", "true crime", "documentary")),
        SemanticSynonymCluster("art_omer_adam", "עומר אדם", "Omer Adam", listOf("עומר אדם", "עומר", "אדם", "omer adam", "omer", "עמר אדם", "אומר אדם")),
        SemanticSynonymCluster("art_osher_cohen", "אושר כהן", "Osher Cohen", listOf("אושר כהן", "אושר", "כהן", "osher cohen", "osher", "אשר כהן")),
        SemanticSynonymCluster("art_eden_hason", "עדן חסון", "Eden Hason", listOf("עדן חסון", "עדן", "חסון", "eden hason", "eden hasson", "עדן חסן")),
        SemanticSynonymCluster("art_peer_tasi", "פאר טסי", "Peer Tasi", listOf("פאר טסי", "פאר", "טסי", "peer tasi", "pe'er tasi", "פר טסי")),
        SemanticSynonymCluster("art_odeya", "אודיה", "Odeya", listOf("אודיה", "אודיה אזולאי", "odeya", "odia", "אודייה")),
        SemanticSynonymCluster("art_eyal_golan", "אייל גולן", "Eyal Golan", listOf("אייל גולן", "איל גולן", "גולן", "eyal golan", "eyal")),
        SemanticSynonymCluster("art_noa_kirel", "נועה קירל", "Noa Kirel", listOf("נועה קירל", "נועה", "קירל", "noa kirel", "noa", "נעה קירל")),
        SemanticSynonymCluster("art_tuna", "טונה", "Tuna", listOf("טונה", "איתי זבולון", "tuna", "טונא")),
        SemanticSynonymCluster("art_ravid", "רביד פלוטניק", "Ravid Plotnik", listOf("רביד פלוטניק", "רביד", "פלוטניק", "נצ'י נצ'", "נצי נץ", "ravid plotnik", "nechi nech", "ravid")),
        SemanticSynonymCluster("art_idan_raichel", "עידן רייכל", "Idan Raichel", listOf("עידן רייכל", "רייכל", "הפרויקט של עידן רייכל", "idan raichel", "raichel")),
        SemanticSynonymCluster("art_ishay_ribo", "ישי ריבו", "Ishay Ribo", listOf("ישי ריבו", "ריבו", "ishay ribo", "ishai ribo", "ישיי ריבו")),
        SemanticSynonymCluster("art_hanan_ben_ari", "חנן בן ארי", "Hanan Ben Ari", listOf("חנן בן ארי", "חנן", "בן ארי", "hanan ben ari", "chanan ben ari")),
        SemanticSynonymCluster("art_itay_levi", "איתי לוי", "Itay Levi", listOf("איתי לוי", "איתיי לוי", "itay levi", "itai levi")),
        SemanticSynonymCluster("art_static", "סטטיק", "Static", listOf("סטטיק", "סטטיק ובן אל", "בן אל", "static", "static and ben el")),
        SemanticSynonymCluster("art_eden_ben_zaken", "עדן בן זקן", "Eden Ben Zaken", listOf("עדן בן זקן", "בן זקן", "eden ben zaken")),
        SemanticSynonymCluster("art_anna_zak", "אנה זק", "Anna Zak", listOf("אנה זק", "אנה", "anna zak")),
        SemanticSynonymCluster("art_jasmin_moallem", "יסמין מועלם", "Jasmin Moallem", listOf("יסמין מועלם", "יסמין", "מועלם", "jasmin moallem", "yasmin moallem")),
        SemanticSynonymCluster("art_natan_goshen", "נתן גושן", "Natan Goshen", listOf("נתן גושן", "גושן", "natan goshen", "nathan goshen")),
        SemanticSynonymCluster("art_shlomo_artzi", "שלמה ארצי", "Shlomo Artzi", listOf("שלמה ארצי", "שלמה", "ארצי", "shlomo artzi")),
        SemanticSynonymCluster("art_aviv_geffen", "אביב גפן", "Aviv Geffen", listOf("אביב גפן", "גפן", "aviv geffen")),
        SemanticSynonymCluster("art_evyatar_banai", "אביתר בנאי", "Evyatar Banai", listOf("אביתר בנאי", "בנאי", "evyatar banai")),
        SemanticSynonymCluster("art_mashina", "משינה", "Mashina", listOf("משינה", "mashina")),
        SemanticSynonymCluster("art_hayehudim", "היהודים", "HaYehudim", listOf("היהודים", "hayehudim", "the jews")),
        SemanticSynonymCluster("art_mercedes_band", "מרסדס בנד", "Mercedes Band", listOf("מרסדס בנד", "מרסדס", "mercedes band")),
        SemanticSynonymCluster("art_monica_sex", "מוניקה סקס", "Monica Sex", listOf("מוניקה סקס", "מוניקה", "monica sex")),
        SemanticSynonymCluster("art_berry_sakharof", "ברי סחרוף", "Berry Sakharof", listOf("ברי סחרוף", "סחרוף", "berry sakharof")),
        SemanticSynonymCluster("art_a_rik_einstein", "אריק איינשטיין", "Arik Einstein", listOf("אריק איינשטיין", "אריק", "איינשטיין", "arik einstein")),
        SemanticSynonymCluster("art_shahar_saul", "שחר סאול", "Shahar Saul", listOf("שחר סאול", "סאול", "shahar saul")),
        SemanticSynonymCluster("art_jimbo_j", "ג'ימבו ג'יי", "Jimbo J", listOf("ג'ימבו ג'יי", "גימבו גיי", "jimbo j")),
        SemanticSynonymCluster("art_peled", "פלד", "Peled", listOf("פלד", "peled")),
        SemanticSynonymCluster("art_ness_stilla", "נס וסטילה", "Ness & Stilla", listOf("נס וסטילה", "נס", "סטילה", "ness", "stilla", "ness and stilla")),
        SemanticSynonymCluster("art_agamm", "אגם בוחבוט", "Agam Buhbut", listOf("אגם בוחבוט", "אגם", "בוחבוט", "agam buhbut")),
        SemanticSynonymCluster("art_eliad", "אליעד", "Eliad", listOf("אליעד", "אליעד נחום", "eliad", "eliad nahum")),
        SemanticSynonymCluster("art_weeknd", "The Weeknd", "The Weeknd", listOf("דה וויקנד", "דה ויקנד", "וויקנד", "ויקנד", "the weeknd", "weeknd", "abel")),
        SemanticSynonymCluster("art_travis", "Travis Scott", "Travis Scott", listOf("טראוויס סקוט", "טרוויס סקוט", "טראויס", "travis scott", "travis", "cactus jack")),
        SemanticSynonymCluster("art_kendrick", "Kendrick Lamar", "Kendrick Lamar", listOf("קנדריק לאמאר", "קנדריק למאר", "קנדריק", "kendrick lamar", "kendrick", "kdot")),
        SemanticSynonymCluster("art_drake", "Drake", "Drake", listOf("דרייק", "דריק", "drake", "ovo")),
        SemanticSynonymCluster("art_eminem", "Eminem", "Eminem", listOf("אמינם", "אמינאם", "סלים שיידי", "eminem", "slim shady", "marshall mathers")),
        SemanticSynonymCluster("art_kanye", "Kanye West", "Kanye West", listOf("קניה ווסט", "קנייה ווסט", "קניה", "ye", "kanye west", "kanye")),
        SemanticSynonymCluster("art_billie", "Billie Eilish", "Billie Eilish", listOf("בילי אייליש", "בילי איליש", "בילי", "billie eilish", "billie")),
        SemanticSynonymCluster("art_dua_lipa", "Dua Lipa", "Dua Lipa", listOf("דואה ליפה", "דועה ליפה", "dua lipa", "dua")),
        SemanticSynonymCluster("art_taylor", "Taylor Swift", "Taylor Swift", listOf("טיילור סוויפט", "טילור סוויפט", "טיילור", "taylor swift", "swift")),
        SemanticSynonymCluster("art_imagine_dragons", "Imagine Dragons", "Imagine Dragons", listOf("אימאג'ין דרגונס", "אימגין דרגונס", "דרגונס", "imagine dragons")),
        SemanticSynonymCluster("art_linkin_park", "Linkin Park", "Linkin Park", listOf("לינקין פארק", "לינקין", "linkin park", "chester")),
        SemanticSynonymCluster("art_coldplay", "Coldplay", "Coldplay", listOf("קולדפליי", "קולדפלי", "coldplay")),
        SemanticSynonymCluster("art_arctic_monkeys", "Arctic Monkeys", "Arctic Monkeys", listOf("ארקטיק מאנקיז", "ארקטיק מנקיז", "arctic monkeys")),
        SemanticSynonymCluster("art_frank_ocean", "Frank Ocean", "Frank Ocean", listOf("פרנק אושן", "פרנק", "frank ocean")),
        SemanticSynonymCluster("art_lana", "Lana Del Rey", "Lana Del Rey", listOf("לנה דל ריי", "לאנה דל ריי", "lana del rey", "lana")),
        SemanticSynonymCluster("art_sza", "SZA", "SZA", listOf("סיזה", "סזה", "sza")),
        SemanticSynonymCluster("art_rihanna", "Rihanna", "Rihanna", listOf("ריהאנה", "ריאנה", "rihanna", "riri")),
        SemanticSynonymCluster("art_adele", "Adele", "Adele", listOf("אדל", "adele")),
        SemanticSynonymCluster("art_bruno", "Bruno Mars", "Bruno Mars", listOf("ברונו מארס", "ברונו מרס", "ברונו", "bruno mars")),
        SemanticSynonymCluster("art_ed_sheeran", "Ed Sheeran", "Ed Sheeran", listOf("אד שירן", "אד שיראן", "ed sheeran")),
        SemanticSynonymCluster("art_post_malone", "Post Malone", "Post Malone", listOf("פוסט מאלון", "פוסט מלון", "post malone")),
        SemanticSynonymCluster("art_metro", "Metro Boomin", "Metro Boomin", listOf("מטרו בומין", "מטרו", "metro boomin")),
        SemanticSynonymCluster("art_21savage", "21 Savage", "21 Savage", listOf("21 סאבאג'", "21 סבאג", "21 savage", "twenty one savage")),
        SemanticSynonymCluster("art_future", "Future", "Future", listOf("פיוצ'ר", "פיוצר", "future")),
        SemanticSynonymCluster("art_queen", "Queen", "Queen", listOf("קווין", "קוין", "פרדי מרקורי", "queen", "freddie mercury")),
        SemanticSynonymCluster("art_nirvana", "Nirvana", "Nirvana", listOf("נירוונה", "נירוואנה", "קורט קוביין", "nirvana", "kurt cobain")),
        SemanticSynonymCluster("art_rhcp", "Red Hot Chili Peppers", "Red Hot Chili Peppers", listOf("רד הוט צ'ילי פפרס", "רד הוט", "rhcp", "red hot chili peppers")),
        SemanticSynonymCluster("art_david_guetta", "David Guetta", "David Guetta", listOf("דיוויד גטה", "דויד גטה", "david guetta", "guetta")),
        SemanticSynonymCluster("art_calvin_harris", "Calvin Harris", "Calvin Harris", listOf("קלווין האריס", "קלוין האריס", "calvin harris")),
        SemanticSynonymCluster("art_bad_bunny", "Bad Bunny", "Bad Bunny", listOf("באד באני", "בד באני", "bad bunny")),
        SemanticSynonymCluster("art_olivia", "Olivia Rodrigo", "Olivia Rodrigo", listOf("אוליביה רודריגו", "אוליביה", "olivia rodrigo")),
        SemanticSynonymCluster("art_sabrina", "Sabrina Carpenter", "Sabrina Carpenter", listOf("סברינה קרפנטר", "סברינה", "sabrina carpenter")),
        SemanticSynonymCluster("art_lady_gaga", "Lady Gaga", "Lady Gaga", listOf("ליידי גאגא", "ליידי גגה", "lady gaga", "gaga")),
        SemanticSynonymCluster("art_yoasobi", "YOASOBI", "YOASOBI", listOf("יואסובי", "yoasobi")),
        SemanticSynonymCluster("art_bob_marley", "Bob Marley", "Bob Marley", listOf("בוב מארלי", "בוב מרלי", "רגאיי", "bob marley", "reggae")),
        SemanticSynonymCluster("art_michael_jackson", "Michael Jackson", "Michael Jackson", listOf("מייקל ג'קסון", "מיקל גקסון", "michael jackson", "mj")),
        SemanticSynonymCluster("art_beatles", "The Beatles", "The Beatles", listOf("הביטלס", "ביטלס", "the beatles", "beatles")),
        SemanticSynonymCluster("art_pink_floyd", "Pink Floyd", "Pink Floyd", listOf("פינק פלויד", "pink floyd")),
        SemanticSynonymCluster("art_metallica", "Metallica", "Metallica", listOf("מטאליקה", "מטליקה", "metallica")),
        SemanticSynonymCluster("art_green_day", "Green Day", "Green Day", listOf("גרין דיי", "green day")),
        SemanticSynonymCluster("art_daft_punk", "Daft Punk", "Daft Punk", listOf("דאפט פאנק", "daft punk")),
        SemanticSynonymCluster("art_avicii", "Avicii", "Avicii", listOf("אביצ'י", "אביצי", "avicii")),
        SemanticSynonymCluster("art_alan_walker", "Alan Walker", "Alan Walker", listOf("אלן ווקר", "alan walker")),
        SemanticSynonymCluster("art_marshmello", "Marshmello", "Marshmello", listOf("מרשמלו", "marshmello")),
        SemanticSynonymCluster("art_justin_bieber", "Justin Bieber", "Justin Bieber", listOf("ג'סטין ביבר", "גסטין ביבר", "justin bieber", "bieber")),
        SemanticSynonymCluster("art_ariana", "Ariana Grande", "Ariana Grande", listOf("אריאנה גרנדה", "אריאנה", "ariana grande")),
        SemanticSynonymCluster("art_harry_styles", "Harry Styles", "Harry Styles", listOf("הארי סטיילס", "הארי", "harry styles")),
        SemanticSynonymCluster("art_shawn_mendes", "Shawn Mendes", "Shawn Mendes", listOf("שון מנדס", "shawn mendes")),
        SemanticSynonymCluster("art_charlie_puth", "Charlie Puth", "Charlie Puth", listOf("צ'ארלי פות'", "צארלי פות", "charlie puth")),
        SemanticSynonymCluster("art_sam_smith", "Sam Smith", "Sam Smith", listOf("סם סמית'", "סם סמית", "sam smith")),
        SemanticSynonymCluster("art_lewis_capaldi", "Lewis Capaldi", "Lewis Capaldi", listOf("לואיס קפלדי", "lewis capaldi")),
        SemanticSynonymCluster("art_khalid", "Khalid", "Khalid", listOf("חאליד", "חליד", "khalid")),
        SemanticSynonymCluster("art_cig_after_sex", "Cigarettes After Sex", "Cigarettes After Sex", listOf("סיגרטס אפטר סקס", "cigarettes after sex", "cas")),
        SemanticSynonymCluster("ui_actions", "פעולות וניווט", "Actions & Navigation", listOf("חיפוש", "חפש", "לחפש", "מצא", "למצוא", "אתר", "סנן", "סינון", "פילטר", "מיין", "מיון", "סדר", "סידור", "גרור", "גרירה", "הוסף", "להוסיף", "הסר", "להסיר", "מחק", "למחוק", "בטל", "ביטול", "שמור", "לשמור", "ערוך", "עריכה", "שנה", "שינוי", "החלף", "החלפה", "פתח", "סגור", "חזרה", "אחורה", "קדימה", "הבא", "הקודם", "עצור", "השהה", "המשך", "נגן", "הפעל", "כבה", "כיבוי", "הדלק", "הדלקה", "נעץ", "נעיצה", "שכפל", "העתק", "הדבק", "שתף", "שלח", "ייצא", "ייבא", "עדכן", "רענן", "בדוק", "search", "find", "filter", "sort", "order", "drag", "reorder", "add", "remove", "delete", "cancel", "save", "edit", "rename", "change", "switch", "open", "close", "back", "next", "previous", "stop", "pause", "resume", "enable", "disable", "toggle", "pin", "unpin", "copy", "paste", "send", "refresh", "check")),
        SemanticSynonymCluster("music_terms", "מושגי מוזיקה ושירים", "Music & Track Terms", listOf("שיר", "שירים", "רצועה", "רצועות", "אלבום", "אלבומים", "סינגל", "סינגלים", "מיני אלבום", "דיסקוגרפיה", "פלייליסט", "פלייליסטים", "רשימת השמעה", "תור", "תור השמעה", "רדיו", "תחנה", "מיקס יומי", "דיילי מיקס", "אמן", "אמנית", "אמנים", "זמר", "זמרת", "זמרים", "יוצר", "מפיק", "מלחין", "כותב", "קרדיטים", "פזמון", "בית", "פתיחה", "סיום", "סולו", "אינסטרומנטלי", "לייב", "הופעה", "קאבר", "אקפלה", "דואט", "אורך", "זמן", "דקות", "שניות", "עטיפת אלבום", "תמונה", "ספרייה", "בית", "גילוי", "המלצות", "טעם", "song", "songs", "track", "tracks", "album", "albums", "single", "singles", "ep", "discography", "playlist", "playlists", "queue", "up next", "radio", "station", "daily mix", "discover weekly", "daylist", "release radar", "on repeat", "rewind", "artist", "artists", "singer", "producer", "composer", "credits", "chorus", "verse", "intro", "outro", "solo", "instrumental", "live", "concert", "cover", "acapella", "duet", "duration", "length", "library", "home", "discover", "recommendations", "taste", "samples", "preview")),
        SemanticSynonymCluster("tech_network", "רשת, סוללה וביצועים", "Network, Battery & Performance", listOf("אינטרנט", "רשת", "קליטה", "סלולר", "סלולרי", "דור 4", "דור 5", "וייפיי", "וויפי", "נקודה חמה", "מהירות", "איטי", "תקוע", "קריסה", "קורס", "באג", "תקלה", "שגיאה", "תיקון", "רענון", "חיבור", "מנותק", "סוללה", "בטריה", "טעינה", "מטען", "חום", "מתחמם", "מעבד", "זיכרון ראם", "מהיר", "חלק", "חיסכון", "הרשאה", "הרשאות", "אחסון פנימי", "התראה", "שירות רקע", "מערכת", "אנדרואיד", "טלפון", "מכשיר", "internet", "network", "signal", "cellular", "mobile", "wifi", "wi-fi", "hotspot", "speed", "slow", "fast", "stuck", "crash", "bug", "error", "fix", "repair", "connected", "disconnected", "timeout", "retry", "battery", "charging", "power", "cpu", "gpu", "ram", "smooth", "lightweight", "permission", "permissions", "notification", "service", "android", "system", "phone", "device", "settings", "preferences", "config"))
    )

    // Direct term -> cluster indices for O(1) synonym expansion
    private val termToClusters: Map<String, List<SemanticSynonymCluster>> by lazy {
        val map = HashMap<String, MutableList<SemanticSynonymCluster>>(2048)
        fun indexTerm(raw: String, cluster: SemanticSynonymCluster) {
            val norm = normalizeText(raw)
            if (norm.length < 2) return
            map.getOrPut(norm) { mutableListOf() }.let { if (cluster !in it) it.add(cluster) }
            val stripped = stripHebrewPrefix(norm)
            if (stripped.length >= 2 && stripped != norm) {
                map.getOrPut(stripped) { mutableListOf() }.let { if (cluster !in it) it.add(cluster) }
            }
            val phon = hebrewPhoneticKey(stripped)
            if (phon.length >= 2) {
                map.getOrPut("ph:$phon") { mutableListOf() }.let { if (cluster !in it) it.add(cluster) }
            }
        }
        clusters.forEach { c ->
            indexTerm(c.canonicalHe, c)
            indexTerm(c.canonicalEn, c)
            c.terms.forEach { t ->
                indexTerm(t, c)
                t.split(" ").filter { it.length >= 3 }.forEach { tok -> indexTerm(tok, c) }
            }
        }
        map
    }

    val allUniqueVocabularyTerms: List<String> by lazy {
        val set = LinkedHashSet<String>(1600)
        clusters.forEach { c ->
            set.add(c.canonicalHe)
            set.add(c.canonicalEn)
            c.terms.forEach { set.add(it) }
        }
        set.toList()
    }

    // Standard Israeli QWERTY <-> Hebrew keyboard map for instant wrong-language typo recovery
    private val enToHeKeyMap = mapOf(
        'q' to '/', 'w' to '\'', 'e' to 'ק', 'r' to 'ר', 't' to 'א', 'y' to 'ט', 'u' to 'ו', 'i' to 'ן', 'o' to 'ם', 'p' to 'פ',
        'a' to 'ש', 's' to 'ד', 'd' to 'ג', 'f' to 'כ', 'g' to 'ע', 'h' to 'י', 'j' to 'ח', 'k' to 'ל', 'l' to 'ך', ';' to 'ף',
        'z' to 'ז', 'x' to 'ס', 'c' to 'ב', 'v' to 'ה', 'b' to 'נ', 'n' to 'מ', 'm' to 'צ', ',' to 'ת', '.' to 'ץ'
    )
    private val heToEnKeyMap: Map<Char, Char> by lazy {
        buildMap {
            enToHeKeyMap.forEach { (en, he) -> if (he in '\u0590'..'\u05FF') put(he, en) }
        }
    }

    fun normalizeText(raw: String): String {
        return raw.lowercase()
            .replace('ך', 'כ').replace('ם', 'מ').replace('ן', 'נ').replace('ף', 'פ').replace('ץ', 'צ')
            .replace(Regex("['\"`׳״_./()\\[\\]-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun tokenize(raw: String): List<String> =
        normalizeText(raw).split(" ").filter { it.isNotBlank() }

    fun stripHebrewPrefix(word: String): String {
        if (word.length <= 3) return word
        val first = word[0]
        if (first in listOf('ה', 'ב', 'ל', 'מ', 'ש', 'ו', 'כ') && word[1] in '\u0590'..'\u05FF') {
            return word.substring(1)
        }
        return word
    }

    /** Normalizes common Hebrew sound-alike typos (א/ע/ה, ט/ת, כ/ק, ס/ש, double י/ו) */
    fun hebrewPhoneticKey(word: String): String {
        val w = normalizeText(word).replace(" ", "")
        if (w.isEmpty()) return ""
        val hasHeb = w.any { it in '\u0590'..'\u05FF' }
        if (!hasHeb) return w
        val sb = StringBuilder(w.length)
        var prev = '\u0000'
        for (ch in w) {
            val mapped = when (ch) {
                'ע', 'ה' -> 'א'
                'ת' -> 'ט'
                'ק' -> 'כ'
                'ש' -> 'ס'
                'ב' -> 'ו'
                else -> ch
            }
            if (mapped != prev || mapped !in listOf('י', 'ו', 'א')) {
                sb.append(mapped)
            }
            prev = mapped
        }
        return sb.toString()
    }

    /** Converts accidentally mistyped keyboard layout (e.g. 'tuekhhzr' -> 'אקולייזר', 'נשדד' -> 'bass'). */
    fun convertWrongKeyboardLayout(query: String): String? {
        val trimmed = query.trim().lowercase()
        if (trimmed.length < 2) return null
        val hebCount = trimmed.count { it in '\u0590'..'\u05FF' }
        val latCount = trimmed.count { it in 'a'..'z' }
        return when {
            latCount >= 2 && hebCount == 0 -> {
                val converted = buildString(trimmed.length) {
                    trimmed.forEach { ch -> append(enToHeKeyMap[ch] ?: ch) }
                }
                if (converted.any { it in '\u0590'..'\u05FF' }) converted else null
            }
            hebCount >= 2 && latCount == 0 -> {
                val converted = buildString(trimmed.length) {
                    trimmed.forEach { ch -> append(heToEnKeyMap[ch] ?: ch) }
                }
                if (converted.any { it in 'a'..'z' }) converted else null
            }
            else -> null
        }
    }

    /** Returns matching semantic clusters (direct, prefix-stripped, phonetic, or 1-2 edit typo). */
    fun findMatchingClusters(rawQuery: String): List<SemanticSynonymCluster> {
        val norm = normalizeText(rawQuery)
        if (norm.length < 2) return emptyList()
        val out = LinkedHashSet<SemanticSynonymCluster>()
        val tokens = tokenize(norm)

        fun collectFor(q: String) {
            termToClusters[q]?.let { out.addAll(it) }
            val s = stripHebrewPrefix(q)
            termToClusters[s]?.let { out.addAll(it) }
            val ph = hebrewPhoneticKey(s)
            if (ph.length >= 3) termToClusters["ph:$ph"]?.let { out.addAll(it) }
        }

        collectFor(norm)
        tokens.forEach { tok -> if (tok.length >= 2) collectFor(tok) }

        // Prefix & fuzzy fallback across cluster terms when direct lookup is empty
        if (out.isEmpty() && norm.length >= 3) {
            for (c in clusters) {
                val matched = c.terms.any { t ->
                    val nt = normalizeText(t)
                    nt.startsWith(norm) || (norm.length >= 4 && nt.contains(norm)) ||
                        (abs(nt.length - norm.length) <= 2 && damerauLevenshtein(norm, nt) <= if (norm.length >= 6) 2 else 1)
                }
                if (matched) out.add(c)
            }
        }
        return out.toList()
    }

    /** Expands any user query into a rich set of normalized synonyms & cross-language equivalents. */
    fun expandQueryTerms(rawQuery: String): Set<String> {
        val out = LinkedHashSet<String>()
        val norm = normalizeText(rawQuery)
        if (norm.isBlank()) return out
        out.add(norm)
        tokenize(norm).forEach { tok ->
            out.add(tok)
            val st = stripHebrewPrefix(tok)
            if (st.length >= 2) out.add(st)
        }
        findMatchingClusters(norm).forEach { c ->
            out.add(normalizeText(c.canonicalHe))
            out.add(normalizeText(c.canonicalEn))
            c.terms.forEach { out.add(normalizeText(it)) }
        }
        return out
    }

    /** Fast Damerau-Levenshtein edit distance (treats swapped adjacent letters as 1 edit). */
    fun damerauLevenshtein(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        if (m == 0) return n
        if (n == 0) return m
        if (abs(m - n) > 3) return abs(m - n)
        val d = Array(m + 1) { IntArray(n + 1) }
        for (i in 0..m) d[i][0] = i
        for (j in 0..n) d[0][j] = j
        for (i in 1..m) {
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = min(min(d[i - 1][j] + 1, d[i][j - 1] + 1), d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    v = min(v, d[i - 2][j - 2] + 1)
                }
                d[i][j] = v
            }
        }
        return d[m][n]
    }
}
