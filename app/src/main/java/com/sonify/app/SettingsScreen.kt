package com.sonify.app

import androidx.activity.compose.BackHandler
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class LocalExtraSettingsPage {
    NONE,
    LIQUID_GLASS_MODE,
    FEATURES,
    SPOTIFY_PREMIUM,
    ANDROID_AUTO,
    MOVIE_DATA_SAVER,
    ABOUT
}

private enum class StreamingSettingsTab(val labelHe: String, val labelEn: String) {
    ALL("הכל", "All"),
    QUALITY_320("איכות ו-320", "Quality & 320"),
    ENGINE_SERVERS("מנוע ושרתים", "Engine & Servers"),
    NETWORK_STABILITY("רשת ויציבות", "Network & Buffer");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

private data class SettingsSearchEntry(
    val titleHe: String,
    val titleEn: String,
    val keywords: String,
    val section: SettingsSection,
    val icon: ImageVector,
    val targetKey: String = "",
    val extraPage: LocalExtraSettingsPage = LocalExtraSettingsPage.NONE,
    val isDeveloperSupportEmail: Boolean = false
)

@Composable
fun SettingsScreen(state: UiState, vm: AppViewModel) {
    val str = state.strings
    val isEn = str.isEn
    val s = state.settings
    val context = LocalContext.current
    val lgRuntime = LocalLiquidGlass.current
    val uiAccent = if (lgRuntime.isActive) lgRuntime.resolvedAccent else lgAccent()
    val onUiAccent = if (lgRuntime.isActive) lgRuntime.onResolvedAccent else Color.Black
    val lgDesignPrefs by LiquidGlassDesignStore.prefs.collectAsState()
    val movieDisplayPrefs by OmniBeatMoviesStore.displayPrefs.collectAsState()
    val verifiedServersPrefs by VerifiedStreamingServersStore.prefs.collectAsState()
    LaunchedEffect(Unit) {
        LiquidGlassDesignStore.ensureLoaded(context)
        OmniBeatMoviesStore.ensureLoaded(context)
        VerifiedStreamingServersStore.ensureLoaded(context)
    }
    val adaptiveAudioState by vm.audioEngine.adaptiveAudioState.collectAsState()
    val ambientState by AmbientSoundscapeEngine.state.collectAsState()
    val deviceAudioSpec = remember(adaptiveAudioState.detectedType, adaptiveAudioState.deviceName, isEn) {
        DeviceAudioTuningStore.buildUiSpec(adaptiveAudioState.detectedType, adaptiveAudioState.deviceName, isEn)
    }
    var settingsSearch by remember { mutableStateOf("") }
    var aiSearchResult by remember { mutableStateOf<AiSettingsSearchOutcome?>(null) }
    var isRunningAiSearch by remember { mutableStateOf(false) }
    var showAiPromptExamples by remember { mutableStateOf(false) }
    val aiSearchScope = rememberCoroutineScope()
    var showResetConfirm by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val settingsScrollState = rememberScrollState()
    val anchorYMap = remember { mutableStateMapOf<String, Int>() }
    var extraPage by remember { mutableStateOf(LocalExtraSettingsPage.NONE) }
    var pendingScrollTarget by remember { mutableStateOf<Triple<SettingsSection, LocalExtraSettingsPage, String>?>(null) }
    var highlightedAnchorKey by remember { mutableStateOf<String?>(null) }
    var streamSettingsTab by remember { mutableStateOf(StreamingSettingsTab.ALL) }
    var showReceiptStreakSheet by remember { mutableStateOf(false) }
    var showAmbientSoundscapesSheet by remember { mutableStateOf(false) }
    var showAutomixStudioSheet by remember { mutableStateOf(false) }
    var showListeningCardSheet by remember { mutableStateOf(false) }
    var showSoundCapsuleSheet by remember { mutableStateOf(false) }
    var showNicheMixesSheet by remember { mutableStateOf(false) }
    var showPlaylistBottleSheet by remember { mutableStateOf(false) }
    var showOnlyYouSheet by remember { mutableStateOf(false) }
    var showEatPlaylistFromSettings by remember { mutableStateOf(false) }
    var quickDeckLaunchMode by remember { mutableStateOf<QuickDeckMode?>(null) }
    var showBookmarksHubSheet by remember { mutableStateOf(false) }
    var showFreeTextImporterSheet by remember { mutableStateOf(false) }
    var showSmartRuleBuilderSheet by remember { mutableStateOf(false) }
    var showSavedQueuesSheet by remember { mutableStateOf(false) }
    var showPlaylistSplitterSheet by remember { mutableStateOf(false) }
    var showTripPlannerSheet by remember { mutableStateOf(false) }
    var showTrackTagsSheet by remember { mutableStateOf(false) }
    var showPlaylistLocatorSheet by remember { mutableStateOf(false) }
    var showListenLaterSheet by remember { mutableStateOf(false) }
    var showPlaylistSorterSheet by remember { mutableStateOf(false) }

    val searchableIndex = remember {
        listOf(
            SettingsSearchEntry(
                titleHe = "אודות, מספר גרסה, מה חדש ו-a.r. graphics",
                titleEn = "About, Version, What's New & a.r. graphics",
                keywords = "אודות גרסה מה חדש חידושים קרדיט מפתח לוגו סמל about version whats new changelog ar graphics a.r. graphics",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.Info,
                targetKey = "about_top",
                extraPage = LocalExtraSettingsPage.ABOUT
            ),
            SettingsSearchEntry(
                titleHe = "התראות והורדת עדכונים לאפליקציה (ברקע)",
                titleEn = "App Update Alerts & Background Auto-Download",
                keywords = "עדכון עדכונים גרסה חדשה הורדת apk הרשאת התקנה רקע פס התקדמות update auto updater",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.SystemUpdate,
                targetKey = "about_top",
                extraPage = LocalExtraSettingsPage.ABOUT
            ),
            SettingsSearchEntry(
                titleHe = "נתקלתם בבעיות? דברו עם המפתח",
                titleEn = "Having issues? Talk to the developer",
                keywords = "בעיות תקלה באג מפתח תמיכה מייל אימייל דואל צור קשר graphicsar21 support bug email contact developer feedback",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.Email,
                extraPage = LocalExtraSettingsPage.ABOUT,
                isDeveloperSupportEmail = true
            ),
            SettingsSearchEntry(
                titleHe = "פלייליסט בבקבוק, מיקסי נישה, Only You, אכול פלייליסט והגנת שמיעה",
                titleEn = "Playlist in a Bottle, Niche Mixes, Only You, Eat Playlist & Safe Hearing",
                keywords = "bottle בקבוק פלייליסט בבקבוק niche mix מיקס נישה only you אישיות מפה מוזיקלית birth chart eat this playlist סנייק snake משחק smart downloads הורדות חכמות voice boost הגברת קול פודקאסט safe hearing הגנת שמיעה אוזניות ווליום exclude track החרג שיר",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.AutoAwesome,
                targetKey = "sp_premium_top",
                extraPage = LocalExtraSettingsPage.SPOTIFY_PREMIUM
            ),
            SettingsSearchEntry(
                titleHe = "OmniBeat Plus: Sound Capsule, פודקאסטים, מסנני אווירה ו-Wind-Down",
                titleEn = "OmniBeat Plus: Sound Capsule, Podcast Pro, Liked Moods & Wind-Down",
                keywords = "sonify plus pro פרימיום sound capsule קפסולת צלילים time capsule קפסולת זמן forgotten gems שירים שנשכחו podcast pro פודקאסט מהירות דילוג wind down לילה duplicate כפילויות mood filter אווירה שירים שאהבתי recommended מומלצים audiobook 15h ספרי אודיו credits קרדיטים",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.WorkspacePremium,
                targetKey = "sp_premium_top",
                extraPage = LocalExtraSettingsPage.SPOTIFY_PREMIUM
            ),
            SettingsSearchEntry(
                titleHe = "Android Auto, תפריט מסך רכב ואינטגרציות (Waze, Maps, Assistant)",
                titleEn = "Android Auto, Car Screen Menu & Integrations (Waze, Maps, Assistant)",
                keywords = "android auto אנדרואיד אוטו רכב מסך רכב מכונית נהיגה waze וויז google maps גוגל מפות assistant קולי wear os שעון scrobbler lastfm tasker wavelet bluetooth avrcp אינטגרציות",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.DirectionsCar,
                targetKey = "aa_top",
                extraPage = LocalExtraSettingsPage.ANDROID_AUTO
            ),
            SettingsSearchEntry(
                titleHe = "אינטגרציית Waze (וויז) ו-Google Maps — נגן שמע בניווט",
                titleEn = "Waze & Google Maps Navigation Audio Integration",
                keywords = "waze וויז ניווט google maps מפות נגן שמע הנחיות הנמכה ducking car",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.Navigation,
                targetKey = "aa_top",
                extraPage = LocalExtraSettingsPage.ANDROID_AUTO
            ),
            SettingsSearchEntry(
                titleHe = "נוחות שימוש: אנימציית מיני-נגן, כפתורי ווליום, יציאה כפולה, AMOLED ופוקוס",
                titleEn = "Usability: Mini-Player Animation, Volume Skip, Double-Back, AMOLED & Focus",
                keywords = "אנימציה אנימציית מיני נגן הגדלה משיכה ביטול מכשיר חלש ווליום דילוג יציאה מסך פתיחה לשונית אחרונה החזרה אחורה השהיה amoled שחור פוקוס פומודורו קיצורים עמעום mini player morph animation disable weak device volume skip back exit startup rewind focus pomodoro",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.Bolt,
                targetKey = "feat_usability_power",
                extraPage = LocalExtraSettingsPage.FEATURES
            ),
            SettingsSearchEntry(
                titleHe = "מצב עיצוב חדש: זכוכית נוזלית (Liquid Glass) — השתקפות, עיוות והברקה",
                titleEn = "Design Mode: Liquid Glass — Reflection, Refraction, Gloss & Glint",
                keywords = "זכוכית נוזלית מצב עיצוב עיצוב חדש קריסטל השתקפות עיוות עדשה ניצנוץ הברקה זווית שקיפות פריזמה liquid glass design mode theme reflection refraction distortion gloss glint tilt crystal",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.AutoAwesome,
                targetKey = "lg_top",
                extraPage = LocalExtraSettingsPage.LIQUID_GLASS_MODE
            ),
            SettingsSearchEntry(
                titleHe = "סגנון הסרגל התחתון: זכוכית נוזלית / סגנון רגיל",
                titleEn = "Bottom Navigation Style: Liquid Glass / Regular Classic",
                keywords = "זכוכית נוזלית זכוכית liquid glass סרגל תחתון ניווט סמלים סגנון רגיל קלאסי classic regular bottom nav bar style",
                section = SettingsSection.UI_LANGUAGE,
                icon = Icons.Rounded.ViewAgenda,
                targetKey = "ui_usability"
            ),
            SettingsSearchEntry(
                titleHe = "התאמת כיוון ההשתקפות לפי כיוון המכשיר בסרגל התחתון (מכשירים תומכים)",
                titleEn = "Bottom Bar Reflection Direction by Device Orientation (Supported Devices)",
                keywords = "השתקפות כיוון מכשיר הטיה סיבוב גיירו חיישן סרגל תחתון זכוכית נוזלית reflection direction orientation tilt gyro sensor bottom bar liquid glass",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.ScreenRotation,
                targetKey = "lg_top",
                extraPage = LocalExtraSettingsPage.LIQUID_GLASS_MODE
            ),
            SettingsSearchEntry(
                titleHe = "התאמת כיוון עיוות הכתב שמתחת לפי כיוון המכשיר (מכשירים תומכים)",
                titleEn = "Underlying Text Distortion Direction by Device Orientation (Supported Devices)",
                keywords = "עיוות כתב טקסט כיוון עיוות שבירת אור עדשה מכשיר הטיה סיבוב גיירו חיישן סרגל תחתון זכוכית נוזלית distortion refraction text direction orientation tilt gyro sensor bottom bar agsl liquid glass",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.ScreenRotation,
                targetKey = "lg_top",
                extraPage = LocalExtraSettingsPage.LIQUID_GLASS_MODE
            ),
            SettingsSearchEntry(
                titleHe = "אנימציית הגדלת המיני-נגן (כיבוי ידני ואוטומטי במכשירים חלשים)",
                titleEn = "Mini-Player Expand Morph Animation (Manual & Weak-Device Auto-Off)",
                keywords = "אנימציה אנימציית מיני נגן הגדלת הגדלה משיכה ביטול לבטל כבה מכשיר חלש ביצועים מורפינג mini player expand morph animation disable turn off weak device",
                section = SettingsSection.UI_LANGUAGE,
                icon = Icons.Rounded.Animation,
                targetKey = "ui_usability"
            ),
            SettingsSearchEntry("התאמת סאונד חכמה למכשיר המחובר (אוזניות / Bluetooth / DAC)", "Adaptive Device Sound Mastering (Headphones / Bluetooth / DAC)", "אוזניות bluetooth רמקול dac בס בהירות סאונד שטוח מאסטרינג התאמת מכשיר פיצרים", SettingsSection.ROOT, Icons.Rounded.Headphones, "feat_adaptive", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("סורק אקוסטיקת המכשיר והאוזניות (AutoEQ)", "Device Acoustic Scanner & AutoEQ Calibration", "סורק אקוסטיקה אוזניות דגם autoeq כיול מכשיר פיצרים", SettingsSection.ROOT, Icons.Rounded.Radar, "feat_scanner", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("מעבדת ניגון: ניעור לדילוג, הפיכת מסך, Pitch/Nightcore, Bluetooth ו-SponsorBlock", "Audio Lab: Shake-to-Skip, Flip-to-Pause, Pitch/Nightcore, Bluetooth & SponsorBlock", "pitch nightcore slowed skip silence דילוג שקט סולם גובה צליל ניעור shake הפיכת מסך הפוך פנים למטה עצירה flip pause bluetooth auto resume disconnect speaker ניתוק אוזניות רמקול השהיה sponsorblock פתיח פודקאסט double tap עמעום micro fade פיצרים תכונות", SettingsSection.ROOT, Icons.Rounded.GraphicEq, "feat_audio_lab", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("מצב נהיגה ואימון מהיר (Quick-Deck, נעילת כיס, ±15s/±30s)", "Workout & Commute Quick-Deck (Pocket Lock, ±15s/±30s)", "נהיגה אימון כושר נסיעה quick deck כיס נעילה לחיצות שגויות כפתורים גדולים 15 30 דילוג workout commute car פיצרים", SettingsSection.ROOT, Icons.Rounded.DirectionsCar, "feat_workout_commute", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("מגן יציבות, התאוששות מרשת, הגנת ווליום רמקול וזיכרון ווליום לכל מכשיר", "Stability Shield, Network Recovery, Speaker Safe Volume & Per-Device Volume Memory", "יציבות התאוששות אינטרנט מנהרה 4g שיר שבור דילוג אוטומטי הגנת ווליום רמקול זיכרון ווליום מכשיר יומן יציבות stability network recover speaker safe volume memory log פיצרים", SettingsSection.ROOT, Icons.Rounded.Shield, "feat_stability", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("וידאו, קליפים, H.264 30fps, השארת מסך דולק וקליטה חלשה", "Video Clips, H.264 30fps, Keep Screen Awake & Weak-Signal Shield", "קליפ קליפים וידאו רזולוציה 720p 480p 360p h264 30fps מסך דולק קטיעות קליטה חלשה חיסכון בנתונים תג איכות זכור קליפ video clip resolution weak signal פיצרים", SettingsSection.ROOT, Icons.Rounded.OndemandVideo, "feat_video_clips", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("איתור חכם של קליפים רשמיים דרך API", "API-Powered Official Music Video Finder", "קליפ רשמי וידאו api itunes ai official clip music video פיצרים", SettingsSection.ROOT, Icons.Rounded.Movie, "feat_official_clip", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("רגעי שיא בדגימות שירים וספקים מהירים (פזמון, הכי מושמע, CDN)", "Song Sample Peak Moments & Fast Providers (Chorus, Heatmap, CDN)", "דגימות שיר דגימות שירים רגעי שיא רגע שיא פזמון הכי מושמע ספקי דגימות deezer apple itunes cdn heatmap chorus peak climax טעינה מהירה מטמון 0ms samples speed prewarm פיצרים", SettingsSection.ROOT, Icons.Rounded.LocalFireDepartment, "feat_samples", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("טורבו למכשירים חלשים והאצת טעינה (RAM, RGB_565, DNS Pre-Warm)", "Low-End Device Turbo & Fast Loader (RAM Guard, RGB_565)", "מכשיר חלש מהירות טעינה איטי ram זיכרון rgb565 dns prewarm turbo low end boost פיצרים", SettingsSection.ROOT, Icons.Rounded.Bolt, "feat_turbo", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("עיצוב כפתור לייק (לב/+), מחוות החלקה וביצועים (60fps)", "Like Button Style, Swipe Actions & Performance Profile", "לייק לב favorite swipe החלקה מחוות ביצועים אנימציות סוללה 60fps אופליין חכם פיצרים", SettingsSection.ROOT, Icons.Rounded.Favorite, "feat_smart_ux", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("רשימת סימון למסך השיר (הסתר/הצג כפתורים וכרטיסים)", "Now Playing Screen Checklist (Show/Hide Optional Controls)", "רשימת סימון מסך שיר נגן הסתר הצג צלילי רקע לופ קריוקי דירוג כוכבים הערות סימניות כרטיסים מינימליסטי פיצרים", SettingsSection.ROOT, Icons.Rounded.Checklist, "feat_np_checklist", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("התאמת ממשק למכשיר (Material You / Pixel / HyperOS / One UI)", "Device & OS Interface Adaptation (Pixel / HyperOS / One UI)", "ממשק מכשיר pixel aosp material you hyperos one ui oxygenos nothing טאבלט התאמה פיצרים", SettingsSection.ROOT, Icons.Rounded.DevicesOther, "feat_device_adapt", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("שיפור מוזיקה ב-AI (AI Sound Master)", "AI Music Enhancement (AI Sound Master)", "שיפור מוזיקה ai מאסטרינג צרידות headroom bass clarity enhance סאונד אולפני", SettingsSection.EQUALIZER, Icons.Rounded.AutoAwesome, "eq_ai_enhance"),
            SettingsSearchEntry("מעבדת שיפור סאונד AI (De-Harshing, Mud Cut, אווירה, נסיעה, אמנים)", "Advanced AI Sound Lab (De-Harshing, Mud Cut, Mood, Drive, Artists)", "ai sound lab מעבדת סאונד de-harshing mud cut vocal instrumental mood vision loudness artist נהיגה ריכוך בוץ שירה כלים למידה אמן זרם נקי", SettingsSection.EQUALIZER, Icons.Rounded.Tune, "eq_ai_lab"),
            SettingsSearchEntry("אקולייזר 10 ערוצים (EQ ידני)", "10-Band Equalizer (Manual EQ)", "אקולייזר באס bass vocal pop rock eq flat תדרים 10 ערוצים", SettingsSection.EQUALIZER, Icons.Rounded.Equalizer, "eq_10band"),
            SettingsSearchEntry("מאיץ עוצמה חומרתי ואקוסטיקת חלל (Loudness Boost & Reverb)", "Hardware Loudness Boost & Studio Reverb", "מאיץ עוצמה הגברה ווליום חזק reverb אולם אקוסטיקה boost loudness", SettingsSection.EQUALIZER, Icons.Rounded.VolumeUp, "eq_boost_reverb"),
            SettingsSearchEntry("שעון שולחן AMOLED, יעד האזנה יומי, רצף, שירים מוצמדים ו-BPM", "AMOLED Desk Clock, Daily Goal, Streak, Pinned Tracks & BPM", "שעון שולחן לילה standby amoled יעד יומי רצף streak רווחה דיגיטלית bpm קצב מוצמדים pinned", SettingsSection.ROOT, Icons.Rounded.AccessTime, "feat_daily_power", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("תיקיות Pro, מגן סוללה Eco-Audio, קישורים מהלוח וכוונון מהירות 0.05x", "Pro Folders, Low-Battery Eco Guard, Clipboard Links & 0.05x Speed", "תיקיות תיקייה תת תיקייה קולאז הסתר פלייליסטים סוללה נמוכה eco לוח העתקה קישור מהירות 0.05 השהיה אוטומטית חוסר פעילות folder battery clipboard speed inactivity", SettingsSection.ROOT, Icons.Rounded.FolderSpecial, "feat_folders_eco", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("מצב צמצום קריאות API (מונע שגיאות 429)", "API Quota Saver Mode (Prevents 429)", "צמצום קריאות api 429 מכסה quota saver חיסכון חריגה", SettingsSection.AI_NOTIFICATIONS, Icons.Rounded.Shield, "ai_quota"),
            SettingsSearchEntry("שמירת מסך הבית ורענון אוטומטי (חיסכון בקרדיטי AI)", "Home Screen Cache & Auto-Refresh Interval (Save AI Credits)", "מסך ראשי מסך הבית שמירה מטמון רענון אוטומטי פרק זמן שעות קרדיטים קרדיטי ai חיסכון ידני home screen cache refresh interval credits", SettingsSection.AI_NOTIFICATIONS, Icons.Rounded.Cached, "ai_home_cache"),
            SettingsSearchEntry("ספק AI, מפתח API ומודלים", "AI Provider, API Key & Models", "api gemini openai groq claude deepseek openrouter מודל מפתח בינה מלאכותית", SettingsSection.AI_NOTIFICATIONS, Icons.Rounded.AutoAwesome, "ai_provider"),
            SettingsSearchEntry("משיכת עטיפות פלייליסטים מה-AI דרך API", "AI Playlist Covers via API", "עטיפות תמונות imagen dalle ai covers api", SettingsSection.AI_NOTIFICATIONS, Icons.Rounded.Image, "ai_covers"),
            SettingsSearchEntry("תרגום מילים וקריינות AI DJ", "Lyrics Translation & AI DJ Voice", "תרגום מילים קריינות dj קול שפת יעד translate voice", SettingsSection.AI_NOTIFICATIONS, Icons.Rounded.Translate, "ai_lyrics_dj"),
            SettingsSearchEntry("עדיפות לספק מילות השיר (Better Lyrics, LrcLib, KuGou, Paxsenix)", "Lyrics Provider Priority (Better Lyrics, LrcLib, KuGou, Paxsenix)", "better lyrics lrclib kugou paxsenix lyricsplus simpmusic netease עדיפות ספק מילים ספקי מילות שיר lyrics provider priority", SettingsSection.AI_NOTIFICATIONS, Icons.Rounded.QueueMusic, "ai_lyrics_providers"),
            SettingsSearchEntry("סנכרון מילים, קיזוז זמן (±0.2s) וקפיצה באמצע שיר", "Synced Lyrics Offset (±0.2s) & Mid-Song Snap", "מילים סנכרון סינכרון קיזוז אופסט דיליי עיכוב תזמון שורה אמצע שיר lyrics sync offset delay ms", SettingsSection.AI_NOTIFICATIONS, Icons.Rounded.Timer, "ai_lyrics_sync"),
            SettingsSearchEntry("התראות והרשאות (שחרורים, הופעות ופודקאסטים)", "Notifications & Permissions (New Releases, Concerts & Podcasts)", "התראות התרעות הרשאות שחרורים חדשים הופעות פודקאסטים notifications alerts permissions", SettingsSection.AI_NOTIFICATIONS, Icons.Rounded.Notifications, "ai_notifications"),
            SettingsSearchEntry("גיבוי ושחזור מלא בקובץ JSON + שחזור סשן אוטומטי", "Full 1-Click Backup & Restore (JSON) + Session Restore", "גיבוי שחזור json backup restore סשן session אוטומטי", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.Backup, "st_backup"),
            SettingsSearchEntry("דיאגנוסטיקת הורדות, טעינה/סוללה ובדיקת תקינות אופליין", "Download Diagnostics, Battery/Charging Rules & Offline Integrity Check", "דיאגנוסטיקה הורדות מהירות מקור הורדה טעינה מטען סוללה תקינות קובץ פגום שאריות ניקוי integrity telemetry battery charging", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.Verified, "st_dl_diag"),
            SettingsSearchEntry("מרכז אבחון ובריאות האפליקציה (הרשאות, API, סוללה)", "App Health & Diagnostics Center", "אבחון בריאות הרשאות diagnostics סוללה מכסה api שחרורים", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.HealthAndSafety, "st_app_diag"),
            SettingsSearchEntry("שיטת הורדת אודיו וחיבורים מקבילים", "Audio Download Method & Parallel Speed", "הורדה שיטת הורדה שיטות הורדה hls turbo micro burst ytdlp proxy הורדות מקבילות download method", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.Download, "st_dl_method"),
            SettingsSearchEntry("מצב אופליין, חיסכון בנתונים והורדה בסלולר", "Offline Mode, Data Saver & Cellular Downloads", "אופליין offline חיסכון נתונים data saver סלולר הורדה", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.CloudOff, "st_offline_data"),
            SettingsSearchEntry(
                titleHe = "חיסכון בנתונים בסרטים (שליטה בכל אפשרות או חזרה למצב רגיל)",
                titleEn = "Movie Data Saver (Toggle Each Option or Return to Normal Mode)",
                keywords = "חיסכון בנתונים בסרטים סרטים סדרות תעבורה גיגה דאטה סלולרי מצב רגיל ביטול חיסכון פוסטרים שרתים טעינה מקדימה 720p webview cache movie data saver movies series normal mode",
                section = SettingsSection.ROOT,
                icon = Icons.Rounded.Movie,
                targetKey = "mds_top",
                extraPage = LocalExtraSettingsPage.MOVIE_DATA_SAVER
            ),
            SettingsSearchEntry("שימוש ברשת הישן (טעינה מלאה מראש / ביטול חיסכון נתונים חכם)", "Legacy Network Usage (Full Preload / Classic Network)", "שימוש ברשת הישן רשת ישנה טעינה מראש חיסכון נתונים חכם ביטול חיסכון דאטה גלישה legacy network classic preload data saver", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.Sync, "st_legacy_network"),
            SettingsSearchEntry("מד שימוש בנתונים בזמן אמת ותקרת סלולר חודשית", "Live Data Usage Monitor & Monthly Cellular Limit", "מד נתונים שימוש דאטה גלישה סלולר wifi מכסה חודשית תקרה מגה גיגה data usage monitor cellular budget limit", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.NetworkCheck, "st_data_usage"),
            SettingsSearchEntry("סורק ומנקה כפילויות ושירים חסומים בכל הפלייליסטים", "Global Playlist Health & Duplicate Cleaner", "כפילויות כפול מנקה ניקוי סורק פלייליסטים חסומים duplicate cleaner playlist health remove duplicates", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.CleaningServices, "st_playlist_cleaner"),
            SettingsSearchEntry("ייבוא פלייליסט חופשי מטקסט (הדבק רשימת שירים מווטסאפ/AI)", "Free-Text Playlist Importer (Paste Any Song List)", "ייבוא טקסט הדבק רשימת שירים ווטסאפ פתקים paste text import playlist", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.PlaylistAdd, "st_recover_import"),
            SettingsSearchEntry("חיתוך פתיח וסיום מותאם לכל שיר (דילוג אוטומטי)", "Per-Track Custom Intro / Outro Trim (Auto-Skip)", "חיתוך פתיח סיום התחלה דילוג אוטומטי אינטרו אאוטרו trim intro outro skip start end", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.SkipNext, "pb_track_trim"),
            SettingsSearchEntry("כיבוי לילה אוטומטי ועמעום הדרגתי בשינה (שחזור ווליום בבוקר)", "Nightly Bedtime Auto-Stop & Gentle Sleep Fade-Out", "כיבוי לילה שעת שינה עמעום הדרגתי ווליום בוקר bedtime sleep fade out auto stop", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.DarkMode, "pb_bedtime_fade"),
            SettingsSearchEntry("סימניות זמן ורגעים אהובים בשירים ופודקאסטים", "Multi-Timestamp Bookmarks & Favorite Moments", "סימניות זמן רגע אהוב סולו פודקאסט ציטוט bookmarks timestamps moments", SettingsSection.ROOT, Icons.Rounded.Timer, "feat_track_trim", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("מגן גרסאות אוטומטי (דילוג על Sped Up / Slowed / Live / Karaoke)", "Version Skip Shield (Auto-Skip Sped Up / Slowed / Live / Karaoke)", "מגן גרסאות סינון sped up slowed reverb nightcore karaoke live 8d instrumental remix skip shield version", SettingsSection.PRIVACY_TASTE, Icons.Rounded.Shield, "pr_version_shield"),
            SettingsSearchEntry("זיכרון מהירות ניגון לכל שיר בנפרד (Per-Track Speed)", "Per-Track Playback Speed Memory", "מהירות ניגון לכל שיר קצב שמור speed per track 0.75x 1.25x 1.5x memory", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.Speed, "pb_track_speed"),
            SettingsSearchEntry("השכמת מוזיקה עדינה יומית (עלייה הדרגתית בווליום)", "Gentle Music Wake-Up (Daily Gradual Volume Ramp)", "השכמה שעון מעורר בוקר מוזיקה עלייה הדרגתית ווליום wake alarm morning ramp", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.AccessTime, "pb_gentle_wake"),
            SettingsSearchEntry("מפצל ומייצא פלייליסטים, בונה פלייליסטים חכם ותורים שמורים", "Playlist Splitter, Clean Text Export, Smart Rules & Saved Queues", "פיצול פלייליסט ייצוא טקסט חוקים בונה חכם תורים שמורים split export smart rule queue snapshot", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.Tune, "st_playlist_splitter"),
            SettingsSearchEntry("חזרה ספורה לשיר (2× / 3× / 5× / 10× פעמים)", "Finite Track Repeat Counter (Repeat 2x / 3x / 5x / 10x)", "חזרה ספורה מספר פעמים לופ לולאה repeat n times counter loop 2x 3x 5x", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.RestartAlt, "pb_repeat_counter"),
            SettingsSearchEntry("איזון עוצמה שמור לכל שיר בנפרד (-6dB עד +6dB)", "Per-Track Volume Gain Memory (-6dB to +6dB)", "עוצמה ווליום לכל שיר חלש חזק הגברה איזון gain db per track volume loudness", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.VolumeUp, "pb_track_gain"),
            SettingsSearchEntry("מגן אחסון אופליין וניקוי חכם לפי מיעוט האזנות", "Smart Offline Storage Cap & Least-Played Cleanup", "תקרת אחסון אופליין ניקוי חכם פחות מושמעים פינוי מקום offline cap cleanup least played storage", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.CleaningServices, "st_offline_cap"),
            SettingsSearchEntry("מתכנן נסיעה וזמן מדויק, תגיות אישיות ומאתר/השוואת פלייליסטים", "Exact Duration Trip Planner, Personal Track Tags & Playlist Compare", "מתכנן נסיעה זמן מדויק דקות אימון תגיות אישיות מאתר שירים השוואת פלייליסטים חפיפה trip duration tags locator compare overlap", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.Timer, "st_playlist_splitter"),
            SettingsSearchEntry("פריסטים שמורים אישיים לאקולייזר 10 ערוצים (Custom EQ Presets)", "Custom Saved 10-Band EQ Presets", "אקולייזר פריסט שמור מותאם אישית עקומת סאונד custom eq presets save curve", SettingsSection.EQUALIZER, Icons.Rounded.Equalizer, "eq_custom_presets"),
            SettingsSearchEntry("המשך אוטומטי למיקסים, סטים של DJ ושירים ארוכים", "Auto-Resume Long Tracks & DJ Mixes", "מיקס ארוך סט dj המשך אוטומטי מיקום שמור long track resume mix concert", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.History, "pb_long_resume"),
            SettingsSearchEntry("מגן אורך שירים (דילוג קצרים/ארוכים) ומניעת רצף של אותו אמן (Artist Cooldown)", "Track Duration Guard & Artist Cooldown Shield", "אורך שיר קצר ארוך דילוג קטע מעבר מניעת רצף אמן הפרש שירים duration guard skit artist cooldown shuffle", SettingsSection.PRIVACY_TASTE, Icons.Rounded.Shield, "pr_playback_guards"),
            SettingsSearchEntry("תיבת אשמע אחר כך (Listen Later) ומיון קבוע וניתוח פלייליסטים", "Listen Later Inbox & Permanent Playlist Sorter & Deep Insights", "אשמע אחר כך תיבה לשמוע מאוחר מיון קבוע פלייליסט סידור ניתוח עומק listen later inbox sort playlist stats", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.BarChart, "st_playlist_splitter"),
            SettingsSearchEntry("דיסק השמעה (נפח מטמון ומעבר מיידי בין שירים)", "Playback Disk Cache (Size & Instant Switching)", "דיסק השמעה playback disk cache נפח אחסון מעבר מיידי", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.Storage, "st_playback_disk"),
            SettingsSearchEntry("ניהול אחסון, ניקוי מטמון, סריקת מכשיר ומחיקת הורדות", "Storage, Clear Cache, Scan Device & Delete Downloads", "אחסון מטמון cache מילים סריקת קבצים מחק הורדות storage clear", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.CleaningServices, "st_cache_mgmt"),
            SettingsSearchEntry("שחזור וייבוא פלייליסטים", "Recover & Import Playlists", "ייבוא שחזור פלייליסטים import recover playlist", SettingsSection.STORAGE_OFFLINE, Icons.Rounded.FileDownload, "st_recover_import"),
            SettingsSearchEntry("פרופילים מהירים להזרמת מוזיקה (320kbps / מאוזן / חיסכון / יציבות)", "One-Tap Music Streaming Presets (320kbps / Balanced / Saver / Stability)", "פרופיל הזרמה מוכן מהיר 320 מאוזן חיסכון יציבות streaming presets quick setup", SettingsSection.STREAM_QUALITY, Icons.Rounded.Bolt, "sq_presets"),
            SettingsSearchEntry("מקור המוזיקה הראשי (YouTube / OpenSubsonic / קבצי מכשיר)", "Primary Music Source (YouTube / OpenSubsonic / Local Files)", "שירותי הזרמה שירות הזרמה ספקי הזרמה youtube subsonic navidrome lossless flac local מקור שרת streaming services", SettingsSection.STREAM_QUALITY, Icons.Rounded.HighQuality, "sq_source"),
            SettingsSearchEntry("איכות שמע, הורדות, קודק אודיו (Opus / AAC) ותווית שרת בנגן", "Audio & Download Quality, Preferred Codec (Opus / AAC) & Player Badge", "איכות שמע 320 320kbps קודק opus aac m4a wifi סלולר איכות הורדה עדכן הורדות תווית שרת youtube stream webview bitrate codec quality", SettingsSection.STREAM_QUALITY, Icons.Rounded.GraphicEq, "sq_quality"),
            SettingsSearchEntry("שרתי הזרמה באיכות Lossless FLAC (Hi-Res 24-bit, Tidal HiFi, Qobuz, Archive)", "Lossless FLAC Streaming Servers (24-bit Hi-Res, HiFi-API, Qobuz, Archive)", "lossless flac hi-res hires 24bit 16bit לוסלס פלאק ללא דחיסה איכות אולפן tidal qobuz hifi monochrome archive שרת מותאם אישית", SettingsSection.STREAM_QUALITY, Icons.Rounded.HighQuality, "sq_lossless"),
            SettingsSearchEntry("שרתי 320kbps מאומתים (JioSaavn / Audius / Cobalt), זמן המתנה והתאמה", "Verified 320kbps Servers (JioSaavn / Audius / Cobalt), Timeout & Match Tolerance", "320 320kbps איכות 320 שרתים 320 jiosaavn saavn aac audius cobalt mp3 timeout משך התאמה high bitrate", SettingsSection.STREAM_QUALITY, Icons.Rounded.HighQuality, "sq_320kbps"),
            SettingsSearchEntry("הזרמת מוזיקה דרך YouTube Stream בלבד (ללא InnerTube / 320kbps)", "Stream Music via YouTube Stream Only (Direct YouTube Stream)", "יוטיוב סטרים בלבד יוטיוב סטרים youtube stream only webview web direct הזרמה ישירה ללא שרתים חיצוניים", SettingsSection.STREAM_QUALITY, Icons.Rounded.PlayCircleOutline, "sq_yt_stream_only"),
            SettingsSearchEntry("מנוע YouTube, גיבוי WebView, מגן תקיעת 15 שניות ומגן פרסומות", "YouTube Engine, WebView Fallback, 15s Freeze Guard & Ad Shield", "מנוע הזרמה youtube engine webview exoplayer 15 שניות תקיעה po token probe פרסומות חסויות sponsorblock ad shield fallback", SettingsSection.STREAM_QUALITY, Icons.Rounded.PlayArrow, "sq_yt_engine"),
            SettingsSearchEntry("14 שרתי InnerTube Turbo (Android VR, visionOS, Smart TV, Speed Test)", "14 InnerTube Turbo Servers (Android VR, visionOS, Smart TV, Speed Test)", "שירותי הזרמה ספקי הזרמה מקורות סטרים 14 שרתים אינרטוב innertube speed test android vr music embed studio ios producer visionos tvhtml5 smart tv mweb web_remix web_creator מרוץ לקוחות ערוצי הורדה מקבילים 4x 6x 8x מהירות streaming", SettingsSection.STREAM_QUALITY, Icons.Rounded.Speed, "sq_innertube"),
            SettingsSearchEntry("רשת שרתי גיבוי מאומתים (Piped / Invidious / Cobalt / Audius / Archive.org)", "Verified Backup Streaming Network (Piped / Invidious / Cobalt / Audius / Archive.org)", "שרתי גיבוי גיבוי piped invidious cobalt audius archive internet archive מאגרים רשמיים ריענון אוטומטי לא זדוניים https backup mirrors fallback", SettingsSection.STREAM_QUALITY, Icons.Rounded.Shield, "sq_backup_servers"),
            SettingsSearchEntry("הזרמה ב-Wi-Fi בלבד, חיסכון בנתונים, באפר רשת חלשה ו-WakeLock", "Wi-Fi Only Streaming, Data Saver, Weak-Network Buffer & WakeLock", "wifi בלבד הזרמה סלולר חיסכון נתונים מצב אופליין קליפ אוטומטי פודקאסטים אודיו בלבד באפר buffer wakelock יציבות קטיעות wifi only streaming data saver", SettingsSection.STREAM_QUALITY, Icons.Rounded.NetworkCheck, "sq_net_stability"),
            SettingsSearchEntry("מהירות ניגון", "Playback Speed", "מהירות ניגון speed 1.5x 2x קצב", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.Speed, "pb_speed"),
            SettingsSearchEntry("הגנת רשת חלשה, Buffer ו-WakeLock", "Weak-Network Shield, Buffer & WakeLock", "buffer wakelock קטיעות כיבוי מסך רשת חלשה", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.NetworkCheck, "pb_buffer"),
            SettingsSearchEntry("עוצמה, נרמול, Crossfade, Automix, Autoplay, Canvas ופודקאסטים באודיו בלבד", "Volume, Normalization, Crossfade, Automix, Autoplay, Canvas & Audio-Only Podcasts", "crossfade gapless automix autoplay mono איזון canvas נרמול עוצמה מעברים אודיו בלבד פודקאסט", SettingsSection.PLAYBACK_AUDIO, Icons.Rounded.PlayCircleOutline, "pb_volume_trans"),
            SettingsSearchEntry("שפת האפליקציה (עברית / English)", "App Language (Hebrew / English)", "שפה עברית אנגלית language hebrew english", SettingsSection.UI_LANGUAGE, Icons.Rounded.Translate, "ui_language"),
                    SettingsSearchEntry("סמלי חגים יהודיים במסך הפתיחה", "Jewish Holiday Splash Logos", "חנוכה חנוכיה נרות חגים יהודיים סמל פתיחה פסח פורים ראש השנה סוכות שבועות עצמאות hanukkah holiday splash", SettingsSection.UI_LANGUAGE, Icons.Rounded.AutoAwesome, "ui_holiday_splash"),
            SettingsSearchEntry("סגנון תמונות פלייליסטים (קלאסי / מודרני / חיתוך)", "Playlist Cover Style (Classic / Modern / Cutout)", "עטיפות סגנון ישן קלאסי מודרני חיתוך תמונות פלייליסטים covers", SettingsSection.UI_LANGUAGE, Icons.Rounded.Palette, "ui_cover_style"),
            SettingsSearchEntry("פיד AI אינסופי במסך הבית (מסך הבית האינסופי)", "Infinite AI Home Feed", "פיד אינסופי אין סופי מסך הבית המלצות ai infinite home feed load more", SettingsSection.ROOT, Icons.Rounded.AutoAwesome, "feat_home_ui", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("פס שליטה עליון חי וממשק (HyperIsland / Now Bar / פיד אינסופי / כפתור +)", "Live Top Media Pill & Interface (HyperIsland / Now Bar / Infinite Home)", "פס עליון hyperisland now bar pill קפסולה פיד אינסופי אין סופי מסך הבית כפתור יצירה מצב נהיגה שירים לא זמינים infinite home", SettingsSection.UI_LANGUAGE, Icons.Rounded.ViewAgenda, "ui_top_pill"),
            SettingsSearchEntry("סטודיו צלילי רקע HD ומיקסר שכבות (גשם, נחל, אח, ים, קפה, רעש לבן)", "Studio HD Ambient Soundscapes & Layer Mixer (Rain, Stream, Cafe, Noise)", "צלילי רקע אווירה מיקסר שכבות גשם נחל ים אח קפה יער רעש לבן ורוד חום פוקוס שינה ambient soundscapes mixer spa", SettingsSection.ROOT, Icons.Rounded.Spa, "feat_home_ui", LocalExtraSettingsPage.FEATURES),
            SettingsSearchEntry("AI חכם לטעם אישי (סינון דילוגים ומשקל האזנה חד-פעמית)", "Smart Personal Taste AI (Skip-Aware & 1-Time Weight)", "טעם אישי ai דילוג דילוגים האזנה חד פעמית פעם אחת מעביר שיר לרגע taste skip learning", SettingsSection.PRIVACY_TASTE, Icons.Rounded.AutoAwesome, "pr_taste_ai"),
            SettingsSearchEntry("פרטיות, תוכן בוטה (Explicit), Snooze, היסטוריה ושירים מוסתרים", "Privacy, Explicit Filter, Snooze, History & Hidden Songs", "פרטיות סשן פרטי explicit תוכן בוטה מוסתרים מושהים snooze היסטוריה אמנים אחרונים", SettingsSection.PRIVACY_TASTE, Icons.Rounded.Lock, "pr_privacy"),
            SettingsSearchEntry("Jam חי, שם תצוגה, צ'אט ושרת Relay", "Live Jam, Display Name, Chat & Relay Server", "jam צ'אט חברים ntfy סנכרון שם תצוגה relay", SettingsSection.JAM_SOCIAL, Icons.Rounded.Groups, "jam_profile"),
            SettingsSearchEntry("פתיחת קישורי שיתוף אוטומטית באפליקציה", "Open Shared Links Directly in OmniBeat", "שיתוף קישורים פתיחה אוטומטית deep links ברירת מחדל", SettingsSection.JAM_SOCIAL, Icons.Rounded.Link, "jam_links")
        )
    }

    val aiSearchCatalog = remember(searchableIndex) {
        searchableIndex.mapIndexed { idx, entry ->
            AiSettingCatalogItem(
                index = idx,
                titleHe = entry.titleHe,
                titleEn = entry.titleEn,
                keywords = entry.keywords,
                targetKey = entry.targetKey
            )
        }
    }

    fun triggerAiSettingsSearch(rawQuery: String, forceCloud: Boolean = true) {
        val clean = rawQuery.trim()
        if (clean.isBlank()) {
            aiSearchResult = null
            isRunningAiSearch = false
            return
        }
        focusManager.clearFocus()
        // Show 0ms instant smart local match immediately so user NEVER waits on an empty spinner!
        val instant = AiSettingsSearchEngine.rankInstantLocal(clean, aiSearchCatalog, isEn)
        if (instant.matches.isNotEmpty()) {
            aiSearchResult = instant
        }
        val canCloud = !s.offlineMode && s.geminiApiKey.trim().isNotBlank()
        if (!canCloud || (!forceCloud && instant.highConfidence)) {
            isRunningAiSearch = false
            return
        }
        isRunningAiSearch = true
        val modelId = runCatching { vm.repo.aiClient.activeModelFor(s) }.getOrDefault(s.aiProvider.defaultModel)
        aiSearchScope.launch {
            val res = AiSettingsSearchEngine.searchNaturalLanguage(
                query = clean,
                catalog = aiSearchCatalog,
                settings = s,
                activeModel = modelId,
                isEn = isEn,
                forceCloud = forceCloud
            )
            if (settingsSearch.trim() == clean) {
                aiSearchResult = res
                isRunningAiSearch = false
            }
        }
    }

    LaunchedEffect(settingsSearch) {
        val clean = settingsSearch.trim()
        if (clean.isBlank()) {
            aiSearchResult = null
            isRunningAiSearch = false
            return@LaunchedEffect
        }
        // Step 1: 0ms Instant Precision Local Engine runs immediately on every keystroke!
        val instant = AiSettingsSearchEngine.rankInstantLocal(clean, aiSearchCatalog, isEn)
        aiSearchResult = if (instant.matches.isNotEmpty()) instant else null
        isRunningAiSearch = false

        // Step 2: Only invoke Cloud AI automatically if local match isn't already high-confidence!
        val canCloud = !s.offlineMode && s.geminiApiKey.trim().isNotBlank()
        if (canCloud && !instant.highConfidence && AiSettingsSearchEngine.looksLikeNaturalSentence(clean)) {
            delay(320L)
            if (settingsSearch.trim() == clean) {
                isRunningAiSearch = true
                val modelId = runCatching { vm.repo.aiClient.activeModelFor(s) }.getOrDefault(s.aiProvider.defaultModel)
                val res = AiSettingsSearchEngine.searchNaturalLanguage(
                    query = clean,
                    catalog = aiSearchCatalog,
                    settings = s,
                    activeModel = modelId,
                    isEn = isEn,
                    forceCloud = true
                )
                if (settingsSearch.trim() == clean) {
                    aiSearchResult = res
                    isRunningAiSearch = false
                }
            }
        }
    }

    fun navigateTo(
        section: SettingsSection,
        page: LocalExtraSettingsPage = LocalExtraSettingsPage.NONE,
        targetKey: String = ""
    ) {
        if (section == SettingsSection.STREAM_QUALITY && targetKey.isNotBlank()) {
            streamSettingsTab = StreamingSettingsTab.ALL
        }
        if (targetKey.isNotBlank()) {
            pendingScrollTarget = Triple(section, page, targetKey)
        }
        extraPage = page
        vm.setSettingsSection(section)
    }

    // Handle Android system Back button cleanly when inside Features or About sub-pages
    BackHandler(enabled = extraPage != LocalExtraSettingsPage.NONE) {
        extraPage = LocalExtraSettingsPage.NONE
        vm.setSettingsSection(SettingsSection.ROOT)
    }

    // Only clear extraPage when an external trigger navigates to a non-ROOT section (NEVER on extraPage change!)
    LaunchedEffect(state.settingsSection) {
        if (state.settingsSection != SettingsSection.ROOT && extraPage != LocalExtraSettingsPage.NONE) {
            extraPage = LocalExtraSettingsPage.NONE
        }
    }

    // Reset scroll to top on ordinary section switches (when not jumping to a search target)
    LaunchedEffect(state.settingsSection, extraPage) {
        val target = pendingScrollTarget
        if (target == null || target.first != state.settingsSection || target.second != extraPage) {
            settingsScrollState.scrollTo(0)
        }
    }

    // Precision scroll + highlight when arriving at a searched setting
    LaunchedEffect(pendingScrollTarget, state.settingsSection, extraPage, settingsSearch) {
        val target = pendingScrollTarget ?: return@LaunchedEffect
        val matchesPage = if (target.second != LocalExtraSettingsPage.NONE) {
            extraPage == target.second
        } else {
            extraPage == LocalExtraSettingsPage.NONE && state.settingsSection == target.first
        }
        if (!matchesPage) return@LaunchedEffect
        if (state.settingsSection == SettingsSection.ROOT && extraPage == LocalExtraSettingsPage.NONE && settingsSearch.isNotBlank()) return@LaunchedEffect
        val ns = if (target.second != LocalExtraSettingsPage.NONE) target.second.name else target.first.name
        val fullKey = "$ns:${target.third}"
        var targetY: Int? = null
        repeat(15) {
            targetY = anchorYMap[fullKey]
            if (targetY != null) return@repeat
            delay(35L)
        }
        val y = targetY
        if (y != null) {
            val topPadPx = with(density) { 10.dp.roundToPx() }
            settingsScrollState.animateScrollTo((y - topPadPx).coerceAtLeast(0))
            highlightedAnchorKey = fullKey
            pendingScrollTarget = null
            delay(2_200L)
            if (highlightedAnchorKey == fullKey) {
                highlightedAnchorKey = null
            }
        } else {
            pendingScrollTarget = null
        }
    }

    val isInsideSubPage = state.settingsSection != SettingsSection.ROOT || extraPage != LocalExtraSettingsPage.NONE

    Box(
        modifier = Modifier.fillMaxSize().background(if (lgRuntime.isActive) Color(0xFF06080D) else SpotifyBlack)
    ) {
        if (lgRuntime.isActive) {
            LiquidGlassAmbientBackdrop(accentColor = Color(state.dynamicAccentColor))
        }
        Column(
            modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
        ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (lgRuntime.isActive) 14.dp else 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidGlassCircleButton(
                icon = if (isEn) Icons.Rounded.ArrowBack else Icons.Rounded.ArrowForward,
                contentDescription = str.back,
                onClick = {
                    when {
                        extraPage != LocalExtraSettingsPage.NONE -> {
                            extraPage = LocalExtraSettingsPage.NONE
                            vm.setSettingsSection(SettingsSection.ROOT)
                        }
                        state.settingsSection != SettingsSection.ROOT -> vm.setSettingsSection(SettingsSection.ROOT)
                        else -> vm.setShowSettings(false)
                    }
                }
            )
            Spacer(Modifier.width(if (lgRuntime.isActive) 12.dp else 6.dp))
            Text(
                text = when {
                    extraPage == LocalExtraSettingsPage.LIQUID_GLASS_MODE -> str.t("מצב עיצוב • זכוכית נוזלית", "Design Mode • Liquid Glass")
                    extraPage == LocalExtraSettingsPage.FEATURES -> str.t("פיצ'רים ותכונות", "Features & Smart Tools")
                    extraPage == LocalExtraSettingsPage.SPOTIFY_PREMIUM -> str.t("OmniBeat Plus", "OmniBeat Plus")
                    extraPage == LocalExtraSettingsPage.ANDROID_AUTO -> str.t("Android Auto ואינטגרציות", "Android Auto & Integrations")
                    extraPage == LocalExtraSettingsPage.MOVIE_DATA_SAVER -> str.t("חיסכון בנתונים בסרטים", "Movie Data Saver")
                    extraPage == LocalExtraSettingsPage.ABOUT -> str.t("אודות ועדכונים", "About & Updates")
                    else -> when (state.settingsSection) {
                        SettingsSection.ROOT -> str.settings
                        SettingsSection.UI_LANGUAGE -> str.t("שפה, ממשק, עטיפות ופס עליון", "Language, UI, Covers & Top Pill")
                        SettingsSection.STREAM_QUALITY -> str.t("הגדרות הזרמת מוזיקה", "Music Streaming Settings")
                        SettingsSection.PLAYBACK_AUDIO -> str.t("סאונד מותאם למכשיר וניגון", "Adaptive Sound & Playback")
                        SettingsSection.EQUALIZER -> str.t("אקולייזר 10 ערוצים ושיפור AI", "10-Band EQ & AI Sound Master")
                        SettingsSection.PRIVACY_TASTE -> str.t("פרטיות ופרופיל טעם", "Privacy & Taste Profile")
                        SettingsSection.STORAGE_OFFLINE -> str.t("אחסון, דיסק השמעה והורדות", "Storage, Playback Disk & Downloads")
                        SettingsSection.AI_NOTIFICATIONS -> str.t("בינה מלאכותית, API והתראות", "AI API, Lyrics & Notifications")
                        SettingsSection.JAM_SOCIAL -> str.t("Jam חי, צ'אט וקישורים", "Live Jam, Chat & Links")
                    }
                },
                color = SpotifyWhite, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isInsideSubPage) {
                Box(
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .then(
                            if (lgRuntime.isActive) {
                                Modifier
                                    .liquidGlassPill(selected = true)
                                    .liquidGlassClickable(cornerRadius = 50.dp) {
                                        extraPage = LocalExtraSettingsPage.NONE
                                        vm.setSettingsSection(SettingsSection.ROOT)
                                    }
                            } else {
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(lgAccent().copy(alpha = 0.18f))
                                    .clickable {
                                        extraPage = LocalExtraSettingsPage.NONE
                                        vm.setSettingsSection(SettingsSection.ROOT)
                                    }
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(str.t("סיום", "Done"), color = if (lgRuntime.isActive) Color.White else lgAccent(), fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
                }
            }
        }

        val pageKey = if (extraPage != LocalExtraSettingsPage.NONE) "EXTRA_${extraPage.name}" else "SEC_${state.settingsSection.name}"
        AnimatedContent(
            targetState = pageKey,
            transitionSpec = {
                val enteringSub = targetState != "SEC_ROOT"
                val dir = (if (isEn) 1 else -1) * (if (enteringSub) 1 else -1)
                (fadeIn(tween(200)) + slideInHorizontally(tween(220)) { it / 12 * dir })
                    .togetherWith(fadeOut(tween(140)) + slideOutHorizontally(tween(160)) { -it / 16 * dir })
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "settings_page_transition"
        ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(settingsScrollState)
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                extraPage == LocalExtraSettingsPage.LIQUID_GLASS_MODE -> {
                    SettingsAnchorBox("LIQUID_GLASS_MODE:lg_top", anchorYMap, highlightedAnchorKey) {
                        LiquidGlassDesignSettingsPage(state = state, vm = vm)
                    }
                }

                extraPage == LocalExtraSettingsPage.FEATURES -> {
                    SettingsAnchorBox("FEATURES:feat_usability_power", anchorYMap, highlightedAnchorKey) {
                        UsabilityAndQuickToolsSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_daily_power", anchorYMap, highlightedAnchorKey) {
                        DailyPowerToolsSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_folders_eco", anchorYMap, highlightedAnchorKey) {
                        SmartExtrasAndFoldersSettingsCard(state = state, vm = vm)
                    }

                    HardwareBoostAndReverbSettingsCard(state = state, vm = vm)

                    AiMusicEnhanceSettingsCard(state = state, vm = vm)

                    AdaptiveDeviceMasteringCard(
                        state = state,
                        vm = vm,
                        anchorFullKey = "FEATURES:feat_adaptive",
                        anchorYMap = anchorYMap,
                        highlightedAnchorKey = highlightedAnchorKey,
                        onOpenEqualizer = { navigateTo(SettingsSection.EQUALIZER) }
                    )

                    SettingsAnchorBox("FEATURES:feat_scanner", anchorYMap, highlightedAnchorKey) {
                        DeviceAcousticScannerSettingsCard(
                            state = state,
                            vm = vm,
                            adaptiveAudioState = adaptiveAudioState
                        )
                    }

                    SettingsAnchorBox("FEATURES:feat_audio_lab", anchorYMap, highlightedAnchorKey) {
                        AudioLabAndAutomationSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_workout_commute", anchorYMap, highlightedAnchorKey) {
                        WorkoutCommuteSettingsCard(
                            state = state,
                            vm = vm,
                            onOpenQuickDeck = { mode -> quickDeckLaunchMode = mode },
                            onOpenAutomix = { showAutomixStudioSheet = true }
                        )
                    }

                    SettingsAnchorBox("FEATURES:feat_stability", anchorYMap, highlightedAnchorKey) {
                        StabilityAndResilienceSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_video_clips", anchorYMap, highlightedAnchorKey) {
                        VideoClipsAndWeakSignalSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_official_clip", anchorYMap, highlightedAnchorKey) {
                        OfficialClipApiSettingsCard(state = state, vm = vm)
                    }

                    FastSamplesLoadingCard(
                        state = state,
                        vm = vm,
                        anchorFullKey = "FEATURES:feat_samples",
                        anchorYMap = anchorYMap,
                        highlightedAnchorKey = highlightedAnchorKey
                    )

                    SettingsAnchorBox("FEATURES:feat_turbo", anchorYMap, highlightedAnchorKey) {
                        LowEndDeviceTurboSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_smart_ux", anchorYMap, highlightedAnchorKey) {
                        SonifySmartUxSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_np_checklist", anchorYMap, highlightedAnchorKey) {
                        NowPlayingVisibilityChecklistCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_device_adapt", anchorYMap, highlightedAnchorKey) {
                        DeviceInterfaceAdaptationSettingsCard(state = state, vm = vm)
                    }

                    HomeFeedCacheSettingsCard(state = state, vm = vm)

                    SettingsAnchorBox("FEATURES:feat_track_trim", anchorYMap, highlightedAnchorKey) {
                        TrackIntroOutroTrimSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_bedtime_fade", anchorYMap, highlightedAnchorKey) {
                        BedtimeFadeOutSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_track_speed", anchorYMap, highlightedAnchorKey) {
                        PerTrackSpeedSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_gentle_wake", anchorYMap, highlightedAnchorKey) {
                        GentleWakeSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_repeat_counter", anchorYMap, highlightedAnchorKey) {
                        RepeatCounterSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_track_gain", anchorYMap, highlightedAnchorKey) {
                        PerTrackGainSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_long_resume", anchorYMap, highlightedAnchorKey) {
                        LongTrackResumeSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("FEATURES:feat_custom_eq", anchorYMap, highlightedAnchorKey) {
                        CustomEqPresetsSettingsCard(state = state, vm = vm)
                    }

                    LiveTopPillAndHomeFeedCard(
                        state = state,
                        vm = vm,
                        anchorFullKey = "FEATURES:feat_home_ui",
                        anchorYMap = anchorYMap,
                        highlightedAnchorKey = highlightedAnchorKey,
                        onOpenAmbientSoundscapes = { showAmbientSoundscapesSheet = true }
                    )
                }

                extraPage == LocalExtraSettingsPage.SPOTIFY_PREMIUM -> {
                    SettingsAnchorBox("SPOTIFY_PREMIUM:sp_premium_top", anchorYMap, highlightedAnchorKey) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SpotifyPremiumExtrasSettingsContent(
                                state = state,
                                vm = vm,
                                onOpenSoundCapsule = { showSoundCapsuleSheet = true }
                            )
                            SonifyPlusExperiencesSettingsExtension(
                                state = state,
                                vm = vm,
                                onOpenNicheMixes = { showNicheMixesSheet = true },
                                onOpenBottle = { showPlaylistBottleSheet = true },
                                onOpenOnlyYou = { showOnlyYouSheet = true },
                                onOpenEatPlaylist = { showEatPlaylistFromSettings = true }
                            )
                        }
                    }
                }

                extraPage == LocalExtraSettingsPage.ANDROID_AUTO -> {
                    SettingsAnchorBox("ANDROID_AUTO:aa_top", anchorYMap, highlightedAnchorKey) {
                        AndroidAutoAndIntegrationsSettingsContent(
                            state = state,
                            vm = vm,
                            onOpenQuickDriveDeck = { quickDeckLaunchMode = QuickDeckMode.COMMUTE }
                        )
                    }
                }

                extraPage == LocalExtraSettingsPage.MOVIE_DATA_SAVER -> {
                    SettingsAnchorBox("MOVIE_DATA_SAVER:mds_top", anchorYMap, highlightedAnchorKey) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            MovieDataSaverSettingsCategory(
                                displayPrefs = movieDisplayPrefs,
                                isEn = isEn,
                                expandedByDefault = true,
                                onStatusMessage = { msg -> vm.notifyStatus(msg) },
                                onUpdateDisplayPrefs = { transform ->
                                    OmniBeatMoviesStore.updateDisplayPrefs(context, transform)
                                }
                            )
                            SettingsSectionCard(
                                title = str.t("שקיפות מלאה • בלי למחוק אף תכונה", "Full Control • Zero Features Removed")
                            ) {
                                Text(
                                    text = str.t(
                                        "כל מנגנוני החיסכון פועלים בשקט ברקע (ללא פגיעה בהזרמה, הורדה, כתוביות, אוזניות או תצוגה). ניתן לכבות כל אפשרות בנפרד או ללחוץ על \"החזר למצב הרגיל\" כדי לבטל את כל מגבלות החיסכון מיידית.",
                                        "All optimizations run silently without removing streaming, downloads, subtitles, headphone controls or display tools. Turn off any single option or tap \"Return to Normal Mode\" to restore full unthrottled behavior anytime."
                                    ),
                                    color = SpotifySubtle,
                                    fontSize = 12.sp,
                                    lineHeight = 17.5.sp
                                )
                            }
                        }
                    }
                }

                extraPage == LocalExtraSettingsPage.ABOUT -> {
                    SettingsAnchorBox("ABOUT:about_top", anchorYMap, highlightedAnchorKey) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SonifyAboutSectionContent(
                                state = state,
                                vm = vm,
                                onOpenDeveloperEmail = {
                                    openDeveloperSupportEmail(context, isEn) { msg -> vm.notifyStatus(msg) }
                                }
                            )
                        }
                    }
                }

                else -> when (state.settingsSection) {
                SettingsSection.ROOT -> {
                    val hasCloudAiKey = s.geminiApiKey.trim().isNotBlank() && !s.offlineMode
                    OutlinedTextField(
                        value = settingsSearch,
                        onValueChange = { settingsSearch = it },
                        placeholder = {
                            Text(
                                str.t(
                                    "חפש הגדרה או תאר בשפה חופשית (למשל: הסאונד נתקע, מסך שחור ללילה...)",
                                    "Search or ask in free language (e.g. audio stutters, dark mode at night...)"
                                ),
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                if (settingsSearch.isNotBlank() || showAiPromptExamples) Icons.Rounded.AutoAwesome else Icons.Rounded.Search,
                                null,
                                tint = if (settingsSearch.isNotBlank() || showAiPromptExamples) uiAccent else SpotifySubtle
                            )
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (settingsSearch.isNotBlank()) {
                                    IconButton(
                                        onClick = { triggerAiSettingsSearch(settingsSearch) },
                                        enabled = !isRunningAiSearch
                                    ) {
                                        if (isRunningAiSearch) {
                                            CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                        } else {
                                            Icon(Icons.Rounded.AutoAwesome, "AI Search", tint = lgAccent(), modifier = Modifier.size(19.dp))
                                        }
                                    }
                                    IconButton(onClick = {
                                        settingsSearch = ""
                                        aiSearchResult = null
                                        isRunningAiSearch = false
                                    }) {
                                        Icon(Icons.Rounded.Close, "Clear", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(if (showAiPromptExamples) uiAccent else uiAccent.copy(alpha = 0.16f))
                                            .clickable { showAiPromptExamples = !showAiPromptExamples }
                                            .padding(horizontal = 9.dp, vertical = 5.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Icon(
                                                Icons.Rounded.AutoAwesome,
                                                null,
                                                tint = if (showAiPromptExamples) onUiAccent else uiAccent,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                "AI",
                                                color = if (showAiPromptExamples) onUiAccent else uiAccent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Black
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { triggerAiSettingsSearch(settingsSearch) }),
                        shape = RoundedCornerShape(if (lgRuntime.isActive) 50.dp else 12.dp),
                        colors = if (lgRuntime.isActive) OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = Color(0xFF151923).copy(alpha = 0.76f),
                            unfocusedContainerColor = Color(0xFF131720).copy(alpha = 0.68f),
                            focusedBorderColor = lgRuntime.resolvedAccent.copy(alpha = 0.55f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.14f)
                        ) else OutlinedTextFieldDefaults.colors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Collapsible 1-Tap Natural Language AI Example Prompts Strip
                    AnimatedVisibility(
                        visible = settingsSearch.isBlank() && showAiPromptExamples,
                        enter = fadeIn(tween(140)) + expandVertically(tween(180)),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(160))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(lgHighlightTint())
                                .border(1.dp, lgAccent().copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    str.t("תאר ל-AI בשפה חופשית מה אתה רוצה לשנות:", "Ask AI in plain language what you want to change:"),
                                    color = lgAccent(),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                                Text(
                                    if (hasCloudAiKey) s.aiProvider.label(isEn) else str.t("חכם מקומי", "Local AI"),
                                    color = SpotifySubtle,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            val examples = remember(isEn) { AiSettingsSearchEngine.quickExamplePrompts(isEn) }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(examples) { exPrompt ->
                                    AssistChip(
                                        onClick = {
                                            settingsSearch = exPrompt
                                            showAiPromptExamples = false
                                            triggerAiSettingsSearch(exPrompt)
                                        },
                                        leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, tint = lgAccent(), modifier = Modifier.size(14.dp)) },
                                        label = { Text(exPrompt, fontSize = 11.5.sp) }
                                    )
                                }
                            }
                        }
                    }

                    val q = settingsSearch.trim()
                    if (q.isNotBlank()) {
                        val outcome = remember(q, isEn) {
                            OfflineSmartSearchEngine.searchSmart(
                                rawQuery = q,
                                items = searchableIndex,
                                isEn = isEn,
                                primaryText = { if (isEn) it.titleEn else it.titleHe },
                                searchableText = { "${it.titleHe} ${it.titleEn} ${it.keywords}" }
                            )
                        }

                        // Instant 0ms Smart Results + Optional Sub-Second Cloud AI Refinement
                        val activeAiRes = aiSearchResult?.takeIf { it.query == q }
                        if (activeAiRes == null && !isRunningAiSearch && hasCloudAiKey) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(lgHighlightTint())
                                    .border(1.dp, lgAccent().copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                                    .clickable { triggerAiSettingsSearch(q, forceCloud = true) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Rounded.AutoAwesome, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        str.t("חפש בשפה חופשית עם AI בענן", "Ask Cloud AI in Free Language"),
                                        color = SpotifyWhite,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp
                                    )
                                }
                                Icon(if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, null, tint = lgAccent())
                            }
                        }

                        // Compact Non-Blocking Cloud AI Progress Strip (Instant 0ms matches stay visible below!)
                        if (isRunningAiSearch) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(lgHighlightTint())
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                                Text(
                                    str.t("מדייק תוצאות עם AI בענן...", "Refining with Cloud AI..."),
                                    color = lgAccent(),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        // Rich Precision Results Card (0ms Instant Local OR Cloud AI)
                        activeAiRes?.let { aiRes ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = lgHighlightTint()),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.55f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Rounded.AutoAwesome, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                            Text(
                                                if (aiRes.poweredByCloudAi) str.t("תוצאות AI בענן", "Cloud AI Results")
                                                else str.t("התאמה מדויקת (מיידי)", "Instant Precision Match"),
                                                color = lgAccent(),
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 13.sp
                                            )
                                        }
                                        if (!aiRes.poweredByCloudAi && hasCloudAiKey && !isRunningAiSearch) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(50))
                                                    .background(lgCardBg())
                                                    .clickable { triggerAiSettingsSearch(q, forceCloud = true) }
                                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                                            ) {
                                                Text(
                                                    str.t("דייק בענן ✨", "Cloud AI ✨"),
                                                    color = lgAccent(),
                                                    fontSize = 10.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        } else if (aiRes.providerLabel.isNotBlank()) {
                                            Text(
                                                aiRes.providerLabel,
                                                color = SpotifySubtle,
                                                fontSize = 10.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.widthIn(max = 135.dp)
                                            )
                                        }
                                    }

                                    if (aiRes.summary.isNotBlank()) {
                                        Text(aiRes.summary, color = SpotifyWhite, fontSize = 13.sp, lineHeight = 18.sp)
                                    }

                                    aiRes.errorNote?.takeIf { it.isNotBlank() }?.let { note ->
                                        Text(note, color = Color(0xFFFFCC80), fontSize = 11.sp)
                                    }

                                    aiRes.matches.forEach { m ->
                                        val hit = searchableIndex.getOrNull(m.index)
                                        if (hit != null) {
                                            SettingsNavTile(
                                                icon = hit.icon,
                                                title = if (isEn) hit.titleEn else hit.titleHe,
                                                subtitle = m.reason.ifBlank { if (hit.isDeveloperSupportEmail) "graphicsar21@gmail.com" else "" },
                                                isEn = isEn
                                            ) {
                                                focusManager.clearFocus()
                                                settingsSearch = ""
                                                aiSearchResult = null
                                                if (hit.isDeveloperSupportEmail) {
                                                    openDeveloperSupportEmail(context, isEn) { msg -> vm.notifyStatus(msg) }
                                                } else {
                                                    navigateTo(hit.section, hit.extraPage, hit.targetKey)
                                                }
                                            }
                                        }
                                    }

                                    if (!aiRes.poweredByCloudAi && !s.offlineMode && s.geminiApiKey.isBlank()) {
                                        TextButton(
                                            onClick = {
                                                focusManager.clearFocus()
                                                settingsSearch = ""
                                                aiSearchResult = null
                                                navigateTo(SettingsSection.AI_NOTIFICATIONS, LocalExtraSettingsPage.NONE, "ai_provider")
                                            },
                                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                        ) {
                                            Icon(Icons.Rounded.Key, null, tint = lgAccent(), modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                str.t("חבר מפתח AI API לחיפוש חופשי מתקדם בענן", "Connect AI API Key for deeper cloud search"),
                                                color = lgAccent(),
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Deduplicated Keyword Matches below AI Results (never hides normal search!)
                        val aiMatchedIndices = remember(activeAiRes) {
                            activeAiRes?.matches?.map { it.index }?.toSet().orEmpty()
                        }
                        val remainingKeywordHits = remember(outcome.results, aiMatchedIndices, activeAiRes, searchableIndex) {
                            val deduped = if (aiMatchedIndices.isEmpty()) outcome.results
                            else outcome.results.filter { hit -> searchableIndex.indexOf(hit) !in aiMatchedIndices }
                            if (activeAiRes?.highConfidence == true) deduped.take(2) else deduped.take(5)
                        }

                        if (outcome.results.isEmpty() && (activeAiRes == null || activeAiRes.matches.isEmpty()) && !isRunningAiSearch) {
                            DidYouMeanOfflineScreen(
                                query = q,
                                suggestions = outcome.didYouMean,
                                keyboardFixedQuery = outcome.keyboardFixedQuery,
                                quickFallbackTopics = if (isEn) {
                                    listOf("Audio stutters", "320kbps", "Backup servers", "Dark screen at night", "Lyrics out of sync", "Downloads")
                                } else {
                                    listOf("הסאונד נתקע", "320kbps", "שרתי גיבוי", "מסך שחור בלילה", "מילים לא מסונכרנות", "הורדות")
                                },
                                isEn = isEn,
                                emptyHeadlineHe = "לא נמצאה הגדרה תואמת",
                                emptyHeadlineEn = "No matching setting found",
                                onSelectSuggestion = { sug ->
                                    settingsSearch = sug
                                    triggerAiSettingsSearch(sug)
                                },
                                onClearQuery = {
                                    settingsSearch = ""
                                    aiSearchResult = null
                                }
                            )
                        } else if (remainingKeywordHits.isNotEmpty()) {
                            if (activeAiRes != null && activeAiRes.matches.isNotEmpty()) {
                                Text(
                                    str.t("התאמות נוספות לפי מילות מפתח:", "More keyword matches:"),
                                    color = SpotifySubtle,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            } else if (outcome.usedFuzzyOrSynonymFallback || !outcome.keyboardFixedQuery.isNullOrBlank()) {
                                DidYouMeanInlineStrip(
                                    suggestions = outcome.didYouMean,
                                    isEn = isEn,
                                    onSelectSuggestion = { sug -> settingsSearch = sug }
                                )
                            }
                            remainingKeywordHits.forEach { hit ->
                                SettingsNavTile(
                                    hit.icon,
                                    if (isEn) hit.titleEn else hit.titleHe,
                                    if (hit.isDeveloperSupportEmail) "graphicsar21@gmail.com" else "",
                                    isEn
                                ) {
                                    focusManager.clearFocus()
                                    settingsSearch = ""
                                    aiSearchResult = null
                                    if (hit.isDeveloperSupportEmail) {
                                        openDeveloperSupportEmail(context, isEn) { msg -> vm.notifyStatus(msg) }
                                    } else {
                                        navigateTo(hit.section, hit.extraPage, hit.targetKey)
                                    }
                                }
                            }
                        }
                    } else {
                        if (lgRuntime.isActive) {
                            val quickActionsRow1 = listOf(
                                Triple(Icons.Rounded.Bolt, str.t("פקודות מהירות", "Quick Hub")) { SonifyQuickOverlaysBridge.openQuickHub() },
                                Triple(Icons.Rounded.BarChart, str.t("סטטיסטיקות", "Wrapped")) { vm.setShowStatsSheet(true) },
                                Triple(Icons.Rounded.Devices, str.t("מכשירים ו-Jam", "Devices")) { vm.setShowDevicesSheet(true) },
                                Triple(Icons.Rounded.History, str.t("היסטוריה", "History")) { vm.setShowHistorySheet(true) },
                                Triple(Icons.Rounded.Tune, "Automix") { showAutomixStudioSheet = true },
                                Triple(Icons.Rounded.Spa, if (ambientState.isActive) "${str.t("צלילי רקע", "Ambience")} (${ambientState.activeLayerCount})" else str.t("צלילי רקע", "Soundscapes")) { showAmbientSoundscapesSheet = true },
                                Triple(Icons.Rounded.Timer, str.t("טיימר פוקוס", "Focus Timer")) { SonifyQuickOverlaysBridge.openFocusTimer() },
                                Triple(Icons.Rounded.PlaylistAdd, str.t("ייבוא מטקסט", "Text Import")) { showFreeTextImporterSheet = true },
                                Triple(Icons.Rounded.Favorite, str.t("סימניות רגעים", "Moments")) { showBookmarksHubSheet = true },
                                Triple(Icons.Rounded.AutoFixHigh, str.t("בונה חכם", "Smart Rules")) { showSmartRuleBuilderSheet = true },
                                Triple(Icons.Rounded.QueueMusic, str.t("תורים שמורים", "Saved Queues")) { showSavedQueuesSheet = true },
                                Triple(Icons.Rounded.Tune, str.t("פיצול וייצוא", "Split & Export")) { showPlaylistSplitterSheet = true },
                                Triple(Icons.Rounded.Timer, str.t("מתכנן זמן", "Trip Timer")) { showTripPlannerSheet = true },
                                Triple(Icons.Rounded.Star, str.t("תגיות שירים", "Track Tags")) { showTrackTagsSheet = true },
                                Triple(Icons.Rounded.Search, str.t("מאתר והשוואה", "Locate & Diff")) { showPlaylistLocatorSheet = true },
                                Triple(Icons.Rounded.AccessTime, str.t("אשמע אחר כך", "Listen Later")) { showListenLaterSheet = true },
                                Triple(Icons.Rounded.BarChart, str.t("מיון פלייליסט", "Sort & Stats")) { showPlaylistSorterSheet = true }
                            )
                            val quickActionsRow2 = listOf(
                                Triple(Icons.Rounded.ReceiptLong, str.t("קבלה ורצף", "Receipt")) { showReceiptStreakSheet = true },
                                Triple(Icons.Rounded.Badge, str.t("כרטיס נתונים", "Summary Card")) { showListeningCardSheet = true },
                                Triple(Icons.Rounded.AutoAwesome, str.t("קפסולת צלילים", "Sound Capsule")) { showSoundCapsuleSheet = true },
                                Triple(Icons.Rounded.HistoryToggleOff, str.t("קפסולת זמן", "Time Capsule")) { vm.createTimeCapsulePlaylist() },
                                Triple(Icons.Rounded.Diamond, str.t("נשכחו", "Forgotten")) { vm.createForgottenGemsPlaylist() },
                                Triple(Icons.Rounded.FitnessCenter, str.t("מצב אימון", "Workout")) { quickDeckLaunchMode = QuickDeckMode.WORKOUT },
                                Triple(Icons.Rounded.DirectionsCar, str.t("מצב נהיגה", "Drive")) { quickDeckLaunchMode = QuickDeckMode.COMMUTE },
                                Triple(Icons.Rounded.DarkMode, str.t("AMOLED שחור", "AMOLED")) {
                                    val next = !SonifyUsabilityStore.ensureLoaded(context).amoledPureBlackNowPlaying
                                    SonifyUsabilityStore.update(context) { it.copy(amoledPureBlackNowPlaying = next) }
                                    vm.notifyStatus(if (next) str.t("AMOLED שחור הופעל", "AMOLED Black ON") else str.t("AMOLED שחור כובה", "AMOLED Black OFF"))
                                }
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(quickActionsRow1) { (ic, lbl, act) ->
                                    QuickSettingsChip(ic, lbl, onClick = act)
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(quickActionsRow2) { (ic, lbl, act) ->
                                    QuickSettingsChip(ic, lbl, onClick = act)
                                }
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickSettingsChip(Icons.Rounded.BarChart, str.t("סטטיסטיקות", "Wrapped"), Modifier.weight(1f)) { vm.setShowStatsSheet(true) }
                                QuickSettingsChip(Icons.Rounded.Devices, str.t("מכשירים ו-Jam", "Devices"), Modifier.weight(1f)) { vm.setShowDevicesSheet(true) }
                                QuickSettingsChip(Icons.Rounded.History, str.t("היסטוריה", "History"), Modifier.weight(1f)) { vm.setShowHistorySheet(true) }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickSettingsChip(Icons.Rounded.ReceiptLong, str.t("קבלה ורצף", "Receipt"), Modifier.weight(1f)) { showReceiptStreakSheet = true }
                                QuickSettingsChip(Icons.Rounded.Badge, str.t("כרטיס נתונים", "Summary Card"), Modifier.weight(1f)) { showListeningCardSheet = true }
                                QuickSettingsChip(Icons.Rounded.Tune, str.t("Automix", "Automix"), Modifier.weight(1f)) { showAutomixStudioSheet = true }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickSettingsChip(Icons.Rounded.FitnessCenter, str.t("מצב אימון מהיר", "Workout Deck"), Modifier.weight(1f)) { quickDeckLaunchMode = QuickDeckMode.WORKOUT }
                                QuickSettingsChip(Icons.Rounded.DirectionsCar, str.t("מצב נהיגה מהיר", "Drive Deck"), Modifier.weight(1f)) { quickDeckLaunchMode = QuickDeckMode.COMMUTE }
                                QuickSettingsChip(Icons.Rounded.Spa, if (ambientState.isActive) "${str.t("רקע", "Ambience")} (${ambientState.activeLayerCount})" else str.t("צלילי רקע", "Soundscapes"), Modifier.weight(1f)) { showAmbientSoundscapesSheet = true }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickSettingsChip(Icons.Rounded.AutoAwesome, str.t("קפסולת צלילים", "Sound Capsule"), Modifier.weight(1f)) { showSoundCapsuleSheet = true }
                                QuickSettingsChip(Icons.Rounded.HistoryToggleOff, str.t("קפסולת זמן", "Time Capsule"), Modifier.weight(1f)) { vm.createTimeCapsulePlaylist() }
                                QuickSettingsChip(Icons.Rounded.Diamond, str.t("נשכחו", "Forgotten"), Modifier.weight(1f)) { vm.createForgottenGemsPlaylist() }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickSettingsChip(Icons.Rounded.Bolt, str.t("פקודות מהירות", "Quick Hub"), Modifier.weight(1f)) { SonifyQuickOverlaysBridge.openQuickHub() }
                                QuickSettingsChip(Icons.Rounded.Timer, str.t("טיימר פוקוס", "Focus Timer"), Modifier.weight(1f)) { SonifyQuickOverlaysBridge.openFocusTimer() }
                                QuickSettingsChip(Icons.Rounded.DarkMode, str.t("AMOLED שחור", "AMOLED"), Modifier.weight(1f)) {
                                    val next = !SonifyUsabilityStore.ensureLoaded(context).amoledPureBlackNowPlaying
                                    SonifyUsabilityStore.update(context) { it.copy(amoledPureBlackNowPlaying = next) }
                                    vm.notifyStatus(if (next) str.t("AMOLED שחור הופעל", "AMOLED Black ON") else str.t("AMOLED שחור כובה", "AMOLED Black OFF"))
                                }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickSettingsChip(Icons.Rounded.Favorite, str.t("סימניות רגעים", "Moments"), Modifier.weight(1f)) { showBookmarksHubSheet = true }
                                QuickSettingsChip(Icons.Rounded.PlaylistAdd, str.t("ייבוא מטקסט", "Text Import"), Modifier.weight(1f)) { showFreeTextImporterSheet = true }
                                QuickSettingsChip(Icons.Rounded.NetworkCheck, str.t("מד נתונים", "Data Usage"), Modifier.weight(1f)) { navigateTo(SettingsSection.STORAGE_OFFLINE, LocalExtraSettingsPage.NONE, "st_data_usage") }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickSettingsChip(Icons.Rounded.AutoFixHigh, str.t("בונה חכם", "Smart Rules"), Modifier.weight(1f)) { showSmartRuleBuilderSheet = true }
                                QuickSettingsChip(Icons.Rounded.QueueMusic, str.t("תורים שמורים", "Saved Queues"), Modifier.weight(1f)) { showSavedQueuesSheet = true }
                                QuickSettingsChip(Icons.Rounded.Tune, str.t("פיצול וייצוא", "Split & Export"), Modifier.weight(1f)) { showPlaylistSplitterSheet = true }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickSettingsChip(Icons.Rounded.Timer, str.t("מתכנן זמן", "Trip Timer"), Modifier.weight(1f)) { showTripPlannerSheet = true }
                                QuickSettingsChip(Icons.Rounded.Star, str.t("תגיות שירים", "Track Tags"), Modifier.weight(1f)) { showTrackTagsSheet = true }
                                QuickSettingsChip(Icons.Rounded.Search, str.t("מאתר והשוואה", "Locate & Diff"), Modifier.weight(1f)) { showPlaylistLocatorSheet = true }
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuickSettingsChip(Icons.Rounded.AccessTime, str.t("אשמע אחר כך", "Listen Later"), Modifier.weight(1f)) { showListenLaterSheet = true }
                                QuickSettingsChip(Icons.Rounded.BarChart, str.t("מיון וניתוח", "Sort & Stats"), Modifier.weight(1f)) { showPlaylistSorterSheet = true }
                                QuickSettingsChip(Icons.Rounded.Equalizer, str.t("פריסטי EQ", "EQ Presets"), Modifier.weight(1f)) { navigateTo(SettingsSection.EQUALIZER, LocalExtraSettingsPage.NONE, "eq_custom_presets") }
                            }
                        }

                        val diskLabel = if (s.playbackDiskLimitMb >= 1024) "${String.format("%.1f", s.playbackDiskLimitMb / 1024f)}GB" else "${s.playbackDiskLimitMb}MB"
                        val eqSummary = buildList {
                            if (state.aiMusicEnhanceEnabled) add(str.t("שיפור AI פעיל", "AI Enhance ON"))
                            add(if (s.eqEnabled) str.t("אקולייזר פעיל", "EQ ON") else str.t("אקולייזר כבוי", "EQ OFF"))
                        }.joinToString(" • ")
                        val privacySummary = buildList {
                            add("${state.hiddenTrackIds.size} ${str.t("מוסתרים", "hidden")}")
                            if (state.snoozedTracks.isNotEmpty()) add("${state.snoozedTracks.size} ${str.t("מושהים ל-30 יום", "snoozed")}")
                        }.joinToString(" • ")
                        val installedVer = remember(context) { AppAutoUpdaterEngine.installedVersionName(context) }
                        val designModeSummary = if (lgDesignPrefs.designMode == AppDesignMode.LIQUID_GLASS) {
                            str.t("זכוכית נוזלית פעילה • עיוות ${(lgDesignPrefs.refractionIntensity * 100f).toInt()}% • הברקה ${(lgDesignPrefs.specularGlossIntensity * 100f).toInt()}%", "Liquid Glass Active • Refraction ${(lgDesignPrefs.refractionIntensity * 100f).toInt()}% • Gloss ${(lgDesignPrefs.specularGlossIntensity * 100f).toInt()}%")
                        } else {
                            str.t("סגנון רגיל • עבור למצב זכוכית נוזלית מלא עם השתקפות ועיוות", "Classic Mode • Switch to full Liquid Glass with reflection & refraction")
                        }
                        val hasAny320 = !s.dataSaver && verifiedServersPrefs.enable320KbpsServers && (
                            s.wifiQuality == AudioQuality.VERY_HIGH || s.wifiQuality == AudioQuality.LOSSLESS || s.wifiQuality.kbps >= 256 ||
                                s.cellularQuality == AudioQuality.VERY_HIGH || s.cellularQuality == AudioQuality.LOSSLESS || s.cellularQuality.kbps >= 256 ||
                                s.downloadQuality == AudioQuality.VERY_HIGH || s.downloadQuality == AudioQuality.LOSSLESS || s.downloadQuality.kbps >= 256
                            )
                        val streamTileSummary = buildList {
                            add(s.streamSource.label(isEn).substringBefore(" ("))
                            add(s.wifiQuality.shortLabel(isEn, s.streamSource))
                            if (verifiedServersPrefs.wifiOnlyStreaming) add(str.t("Wi-Fi בלבד", "Wi-Fi Only"))
                            if (s.streamSource == StreamSource.YOUTUBE) {
                                if (verifiedServersPrefs.youtubeStreamOnly) {
                                    add("YouTube Stream בלבד".takeIf { !isEn } ?: "YouTube Stream Only")
                                } else {
                                    if (!s.dataSaver && verifiedServersPrefs.enableLosslessServers) {
                                        add(if (verifiedServersPrefs.preferHiRes24BitLossless) "FLAC 24-bit ✓" else "Lossless FLAC ✓")
                                    } else if (hasAny320) {
                                        add("320kbps ✓")
                                    }
                                    add(verifiedServersPrefs.preferredAudioCodec.label(isEn).substringBefore(" ("))
                                }
                            }
                        }.joinToString(" • ")

                        SettingsNavTile(
                            Icons.Rounded.AutoAwesome,
                            str.t("מצב עיצוב • זכוכית נוזלית / רגיל", "Design Mode • Liquid Glass / Classic"),
                            designModeSummary,
                            isEn
                        ) { navigateTo(SettingsSection.ROOT, LocalExtraSettingsPage.LIQUID_GLASS_MODE, "lg_top") }
                        SettingsNavTile(
                            Icons.Rounded.AutoFixHigh,
                            str.t("פיצ'רים ותכונות", "Features & Smart Tools"),
                            str.t("ניעור, הפיכת מסך, סאונד למכשיר, קליפים, מחוות ויציבות", "Shake, Flip-to-Pause, Adaptive Device Sound, Clips & Gestures"),
                            isEn
                        ) { navigateTo(SettingsSection.ROOT, LocalExtraSettingsPage.FEATURES) }
                        SettingsNavTile(
                            Icons.Rounded.WorkspacePremium,
                            str.t("OmniBeat Plus", "OmniBeat Plus"),
                            str.t("Sound Capsule, קפסולת זמן, Podcast Pro, מסנני אווירה ו-Wind-Down", "Sound Capsule, Time Capsule, Podcast Pro, Mood Filters & Wind-Down"),
                            isEn
                        ) { navigateTo(SettingsSection.ROOT, LocalExtraSettingsPage.SPOTIFY_PREMIUM) }
                        SettingsNavTile(
                            Icons.Rounded.DirectionsCar,
                            str.t("Android Auto ואינטגרציות", "Android Auto & Integrations"),
                            str.t("תפריט מסך רכב, סאונד לרכב, Waze, Google Maps, Assistant ועוד", "Car screen menu, Car EQ, Waze, Google Maps, Assistant & more"),
                            isEn
                        ) { navigateTo(SettingsSection.ROOT, LocalExtraSettingsPage.ANDROID_AUTO) }
                        SettingsNavTile(Icons.Rounded.AutoAwesome, str.t("בינה מלאכותית, API והתראות", "AI API, Lyrics & Notifications"), "${s.aiProvider.label(isEn)} • ${vm.repo.aiClient.activeModelFor(s)}", isEn) { navigateTo(SettingsSection.AI_NOTIFICATIONS) }
                        SettingsNavTile(Icons.Rounded.HighQuality, str.t("הגדרות הזרמת מוזיקה", "Music Streaming Settings"), streamTileSummary, isEn) { navigateTo(SettingsSection.STREAM_QUALITY) }
                        SettingsNavTile(Icons.Rounded.Storage, str.t("אחסון, דיסק השמעה והורדות", "Storage, Playback Disk & Downloads"), "${str.t("דיסק", "Disk")}: $diskLabel • ${s.downloadMethod.label(isEn)}", isEn) { navigateTo(SettingsSection.STORAGE_OFFLINE) }
                        val movieSaverCount = movieDisplayPrefs.activeDataSaverOptionsCount
                        val movieSaverSummary = when {
                            movieSaverCount == 6 -> str.t("מופעל כברירת מחדל (6/6) • חוסך נתונים ברקע בלי לפגוע בנוחות", "Active by default (6/6) • Seamless background data savings")
                            movieSaverCount > 0 -> str.t("מותאם אישית ($movieSaverCount/6 פעילים) • ניתן לכבות כל אפשרות בנפרד", "Custom ($movieSaverCount/6 active) • Control each option individually")
                            else -> str.t("כבוי • מצב רגיל (ללא חיסכון בנתונים בסרטים)", "Off • Normal Mode (unrestricted movie data)")
                        }
                        SettingsNavTile(
                            Icons.Rounded.Movie,
                            str.t("חיסכון בנתונים בסרטים", "Movie Data Saver"),
                            movieSaverSummary,
                            isEn
                        ) { navigateTo(SettingsSection.ROOT, LocalExtraSettingsPage.MOVIE_DATA_SAVER, "mds_top") }
                        SettingsNavTile(Icons.Rounded.Headphones, str.t("התאמת סאונד למכשיר, שיפור AI וניגון", "Adaptive Device Sound, AI Enhance & Playback"), adaptiveAudioState.badge(isEn), isEn) { navigateTo(SettingsSection.PLAYBACK_AUDIO) }
                        SettingsNavTile(Icons.Rounded.Equalizer, str.t("אקולייזר 10 ערוצים ושיפור מוזיקה ב-AI", "10-Band EQ & AI Sound Master"), eqSummary, isEn) { navigateTo(SettingsSection.EQUALIZER) }
                        SettingsNavTile(Icons.Rounded.Groups, str.t("Jam חי, צ'אט וקישורים", "Live Jam, Chat & Share Links"), s.jamUserDisplayName.ifBlank { str.t("שם תצוגה, צ'אט ופתיחת קישורים", "Display name, chat & deep links") }, isEn) { navigateTo(SettingsSection.JAM_SOCIAL) }
                        SettingsNavTile(Icons.Rounded.Translate, str.t("שפה, ממשק, עטיפות ופס עליון", "Language, UI, Covers & Top Pill"), "${s.playlistCoverStyle.label(isEn)} • ${if (s.enableTopMediaPill) str.t("פס עליון פעיל", "Top Pill ON") else str.t("פס עליון כבוי", "Top Pill OFF")}", isEn) { navigateTo(SettingsSection.UI_LANGUAGE) }
                        SettingsNavTile(Icons.Rounded.Lock, str.t("פרטיות ופרופיל טעם", "Privacy & Taste Profile"), privacySummary, isEn) { navigateTo(SettingsSection.PRIVACY_TASTE) }
                        SettingsNavTile(
                            Icons.Rounded.Info,
                            str.t("אודות", "About"),
                            str.t("גרסה v$installedVer • עדכונים, מה חדש, יצירת קשר ו-a.r. graphics", "v$installedVer • Updates, What's New, Contact & a.r. graphics"),
                            isEn
                        ) { navigateTo(SettingsSection.ROOT, LocalExtraSettingsPage.ABOUT) }

                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = { showResetConfirm = true },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, lgCardBg()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.RestartAlt, null, tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("אפס את כל ההגדרות לברירת מחדל", "Reset All Settings to Defaults"), color = SpotifySubtle, fontSize = 13.sp)
                        }
                        Text("OmniBeat v$installedVer • a.r. graphics", color = SpotifyMuted, fontSize = 11.sp, modifier = Modifier.align(Alignment.CenterHorizontally))
                    }
                }

                SettingsSection.AI_NOTIFICATIONS -> {
                    SettingsAnchorBox("AI_NOTIFICATIONS:ai_quota", anchorYMap, highlightedAnchorKey) {
                        AiQuotaSaverSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("AI_NOTIFICATIONS:ai_home_cache", anchorYMap, highlightedAnchorKey) {
                        HomeFeedCacheSettingsCard(state = state, vm = vm)
                    }

                    val clipboard = LocalClipboardManager.current
                    var showKey by remember { mutableStateOf(false) }
                    var customModelInput by remember(s.aiProvider, s.aiModelId) { mutableStateOf(vm.repo.aiClient.activeModelFor(s)) }
                    var imageModelInput by remember(s.aiProvider, s.aiImageModelId) { mutableStateOf(s.aiImageModelId) }
                    var endpointInput by remember(s.aiProvider, s.aiCustomEndpoint) { mutableStateOf(s.aiCustomEndpoint) }
                    var apiKeyInput by remember(s.geminiApiKey) { mutableStateOf(s.geminiApiKey) }
                    var modelFilter by remember { mutableStateOf("") }

                    SettingsSectionCard(str.t("ספק AI ומודלים (לפלייליסטים, תרגום מילים ופיד חכם)", "AI Provider & Models (Playlists, Lyrics & Taste)"), anchorFullKey = "AI_NOTIFICATIONS:ai_provider", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        Text(str.t("בחר ספק API:", "Select AI Provider:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(AiProvider.entries) { prov ->
                                val sel = s.aiProvider == prov
                                FilterChip(
                                    selected = sel,
                                    onClick = {
                                        customModelInput = prov.defaultModel
                                        endpointInput = prov.defaultEndpoint
                                        modelFilter = ""
                                        vm.updateSettings(s.copy(aiProvider = prov, aiModelId = prov.defaultModel, aiCustomEndpoint = if (prov == AiProvider.CUSTOM_COMPAT) s.aiCustomEndpoint else ""))
                                    },
                                    label = { Text(prov.label(isEn), fontSize = 12.sp) }
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = apiKeyInput,
                            onValueChange = { apiKeyInput = it; vm.updateSettings(s.copy(geminiApiKey = it.trim())) },
                            label = { Text("${str.t("מפתח API", "API Key")} (${s.aiProvider.keyHint})") },
                            singleLine = true,
                            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                Row {
                                    IconButton(onClick = { clipboard.getText()?.text?.trim()?.let { apiKeyInput = it; vm.updateSettings(s.copy(geminiApiKey = it)) } }) {
                                        Icon(Icons.Rounded.ContentPaste, "Paste", tint = lgAccent(), modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { showKey = !showKey }) {
                                        Icon(if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, "Show", tint = SpotifySubtle, modifier = Modifier.size(18.dp))
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (s.aiProvider == AiProvider.CUSTOM_COMPAT || s.aiProvider == AiProvider.OPENROUTER) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = endpointInput,
                                onValueChange = { endpointInput = it; vm.updateSettings(s.copy(aiCustomEndpoint = it.trim())) },
                                label = { Text(str.t("כתובת Endpoint (תואם OpenAI)", "API Endpoint URL (OpenAI-compatible)")) },
                                placeholder = { Text(s.aiProvider.defaultEndpoint) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { vm.fetchLiveAiModels() },
                            enabled = !state.isFetchingAiModels,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, lgAccent()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (state.isFetchingAiModels) {
                                CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(str.t("טוען את כל המודלים הזמינים מהשרת...", "Fetching all live models..."), color = SpotifyWhite, fontSize = 12.sp)
                            } else {
                                Icon(Icons.Rounded.Refresh, null, tint = lgAccent(), modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.t("טען את כל המודלים החיים מה-API", "Fetch All Live Models from API"), color = lgAccent(), fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }

                        state.aiModelsError?.let { err ->
                            Spacer(Modifier.height(6.dp))
                            Text(err, color = Color(0xFFFF8A80), fontSize = 11.5.sp)
                        }

                        val allModels = remember(state.liveAiModels, s.aiProvider) {
                            (state.liveAiModels + s.aiProvider.presetModels).distinct()
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            if (state.liveAiModels.isNotEmpty()) str.t("כל המודלים הזמינים בחשבון (${state.liveAiModels.size}):", "Live models available (${state.liveAiModels.size}):")
                            else str.t("מודלים מומלצים ל-${s.aiProvider.labelHe} (${s.aiProvider.presetModels.size}):", "Preset models (${s.aiProvider.presetModels.size}):"),
                            color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold
                        )
                        if (allModels.size > 10) {
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(
                                value = modelFilter,
                                onValueChange = { modelFilter = it },
                                placeholder = { Text(str.t("סנן מודלים (למשל flash, pro, gpt, llama)...", "Filter models (e.g. flash, pro, gpt, llama)..."), fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        val filteredModels = remember(allModels, modelFilter) {
                            if (modelFilter.isBlank()) allModels else allModels.filter { it.contains(modelFilter.trim(), true) }
                        }
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(filteredModels.take(60)) { mId ->
                                val active = vm.repo.aiClient.activeModelFor(s) == mId
                                FilterChip(
                                    selected = active,
                                    onClick = {
                                        customModelInput = mId
                                        vm.updateSettings(s.copy(aiModelId = mId))
                                    },
                                    label = { Text(mId, fontSize = 11.sp, maxLines = 1) }
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = customModelInput,
                            onValueChange = { customModelInput = it; vm.updateSettings(s.copy(aiModelId = it.trim())) },
                            label = { Text(str.t("מזהה מודל פעיל (או הקלד כל מודל חדש)", "Active Model ID (or type any model)")) },
                            placeholder = { Text(s.aiProvider.defaultModel) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { vm.testAiApiConnection() },
                            enabled = !state.isTestingAiApi,
                            colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (state.isTestingAiApi) {
                                CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(str.t("בודק חיבור למודל...", "Testing API connection..."), fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(str.t("בדוק חיבור API עכשיו", "Test API Connection Now"), fontWeight = FontWeight.ExtraBold)
                            }
                        }

                        state.aiTestResult?.let { (ok, msg) ->
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(if (ok) lgHighlightTint() else Color(0xFF3E1C1C))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null, tint = if (ok) lgAccent() else Color(0xFFFF8A80), modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(msg, color = SpotifyWhite, fontSize = 12.sp)
                            }
                        }
                    }

                    SettingsSectionCard(str.t("משיכת עטיפות פלייליסטים מה-AI דרך ה-API", "AI Playlist Covers via API"), anchorFullKey = "AI_NOTIFICATIONS:ai_covers", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        SettingsSwitchRow(
                            title = str.t("צור עטיפות פלייליסטים מה-AI דרך ה-API", "Generate Playlist Covers via AI API"),
                            subtitle = str.t(
                                "מושך עטיפות מקוריות מ-Gemini Image / OpenAI / OpenRouter אוטומטית לפלייליסטים חדשים ודרך עורך העטיפות",
                                "Fetches custom artwork from Gemini Image / OpenAI / OpenRouter for new playlists & Cover Studio"
                            ),
                            checked = s.aiGenerateCoversApi
                        ) { vm.updateSettings(s.copy(aiGenerateCoversApi = it)) }

                        if (s.aiGenerateCoversApi) {
                            Spacer(Modifier.height(8.dp))
                            val imgPresets = remember(s.aiProvider) {
                                when (s.aiProvider) {
                                    AiProvider.GEMINI -> listOf("gemini-2.0-flash-exp-image-generation", "gemini-2.5-flash-image-preview", "imagen-3.0-generate-002")
                                    AiProvider.OPENAI -> listOf("gpt-image-1", "dall-e-3")
                                    AiProvider.OPENROUTER -> listOf("google/gemini-2.5-flash-image-preview", "openai/gpt-image-1")
                                    else -> listOf("gemini-2.0-flash-exp-image-generation", "gpt-image-1", "dall-e-3")
                                }
                            }
                            Text(str.t("מודל תמונות מומלץ (או השאר ריק לברירת מחדל):", "Preferred image model (or leave blank for auto):"), color = SpotifySubtle, fontSize = 11.5.sp)
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(imgPresets) { m ->
                                    FilterChip(
                                        selected = imageModelInput == m,
                                        onClick = {
                                            imageModelInput = m
                                            vm.updateSettings(s.copy(aiImageModelId = m))
                                        },
                                        label = { Text(m, fontSize = 11.sp, maxLines = 1) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = imageModelInput,
                                onValueChange = { imageModelInput = it; vm.updateSettings(s.copy(aiImageModelId = it.trim())) },
                                label = { Text(str.t("מזהה מודל תמונות (אופציונלי)", "AI Image Model ID (Optional)")) },
                                placeholder = { Text(imgPresets.first()) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    SettingsSectionCard(str.t("תרגום מילים וקריינות AI DJ", "Lyrics Translation & AI DJ Voice"), anchorFullKey = "AI_NOTIFICATIONS:ai_lyrics_dj", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        Text(str.t("שפת יעד לתרגום מילות שירים:", "Lyrics translation target language:"), color = SpotifySubtle, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(LyricsLanguage.entries) { lang ->
                                FilterChip(selected = s.lyricsTargetLanguage == lang, onClick = { vm.updateSettings(s.copy(lyricsTargetLanguage = lang)) }, label = { Text(lang.label(isEn), fontSize = 12.sp) })
                            }
                        }
                        SettingsSwitchRow(str.t("תרגם מילים אוטומטית", "Auto-Translate Lyrics"), str.t("מתרגם אוטומטית בעזרת ה-API שהגדרת", "Uses your configured AI API automatically"), s.autoTranslateLyrics) { vm.updateSettings(s.copy(autoTranslateLyrics = it)) }
                        SettingsSwitchRow(str.t("קריינות AI בפתיחת DJ", "AI DJ Start Intro Voice"), "", s.djIntroVoice) { vm.updateSettings(s.copy(djIntroVoice = it, djVoiceEnabled = it || s.djBetweenTracksVoice)) }
                        SettingsSwitchRow(str.t("קריינות AI בין שירים", "AI DJ Voice Between Tracks"), "", s.djBetweenTracksVoice) { vm.updateSettings(s.copy(djBetweenTracksVoice = it, djVoiceEnabled = it || s.djIntroVoice)) }
                    }

                    SettingsAnchorBox("AI_NOTIFICATIONS:ai_lyrics_providers", anchorYMap, highlightedAnchorKey) {
                        LyricsProvidersPrioritySettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("AI_NOTIFICATIONS:ai_lyrics_sync", anchorYMap, highlightedAnchorKey) {
                        LyricsSyncSettingsCard(state = state, vm = vm)
                    }

                    OfficialClipApiSettingsCard(state = state, vm = vm)

                    SettingsAnchorBox("AI_NOTIFICATIONS:ai_notifications", anchorYMap, highlightedAnchorKey) {
                        SonifyNotificationsSettingsCard(state = state, vm = vm)
                    }
                }

                SettingsSection.STORAGE_OFFLINE -> {
                    SettingsAnchorBox("STORAGE_OFFLINE:st_backup", anchorYMap, highlightedAnchorKey) {
                    FullBackupRestoreSettingsCard(
                        state = state,
                        vm = vm,
                        onReloadAllStores = { vm.reloadAllStateAfterBackupRestore() }
                    )
                    }

                    SettingsAnchorBox("STORAGE_OFFLINE:st_dl_diag", anchorYMap, highlightedAnchorKey) {
                        DownloadDiagnosticsAndIntegrityCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("STORAGE_OFFLINE:st_app_diag", anchorYMap, highlightedAnchorKey) {
                        AppDiagnosticsSettingsCard(state = state, vm = vm)
                    }

                    SettingsSectionCard(str.t("שיטת הורדת אודיו (בחר את המהירה ביותר ברשת שלך)", "Audio Download Method (Pick Fastest for Your Network)"), anchorFullKey = "STORAGE_OFFLINE:st_dl_method", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        DownloadMethod.entries.forEach { method ->
                            val selected = s.downloadMethod == method
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) lgHighlightTint() else lgCardBg())
                                    .clickable { vm.updateSettings(s.copy(downloadMethod = method)) }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { vm.updateSettings(s.copy(downloadMethod = method)) },
                                    colors = RadioButtonDefaults.colors(selectedColor = lgAccent())
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(method.label(isEn), color = if (selected) lgAccent() else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                    Text(method.sub(isEn), color = SpotifySubtle, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(str.t("מספר חיבורים מקבילים (מהירות):", "Parallel connections (Speed):"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(DownloadSpeedMode.entries) { mode ->
                                FilterChip(selected = s.downloadSpeedMode == mode, onClick = { vm.updateSettings(s.copy(downloadSpeedMode = mode)) }, label = { Text(mode.label(isEn), fontSize = 12.sp) })
                            }
                        }
                    }

                    SettingsSectionCard(str.t("אופליין ונתונים", "Offline & Data"), anchorFullKey = "STORAGE_OFFLINE:st_offline_data", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        SettingsSwitchRow(str.t("מצב אופליין", "Offline Mode"), str.t("מנגן רק הורדות וקבצי מכשיר • חוסם קליפים ושימוש ברשת", "Plays downloaded & local files only • disables videos"), s.offlineMode) { vm.updateSettings(s.copy(offlineMode = it)) }
                        SettingsSwitchRow(str.t("חיסכון בנתונים", "Data Saver"), str.t("מוריד איכות שמע ומכבה אנימציות Canvas", "Lowers audio bitrate & disables Canvas"), s.dataSaver) { vm.updateSettings(s.copy(dataSaver = it)) }
                        SettingsSwitchRow(str.t("הורדה דרך רשת סלולרית", "Download over Cellular"), str.t("מאפשר הורדות גם ללא Wi-Fi", "Allows downloads without Wi-Fi"), s.downloadUsingCellular) { vm.updateSettings(s.copy(downloadUsingCellular = it)) }
                    }

                    SettingsNavTile(
                        Icons.Rounded.Movie,
                        str.t("חיסכון בנתונים בסרטים", "Movie Data Saver"),
                        if (movieDisplayPrefs.isNormalMovieNetworkMode) {
                            str.t("מצב רגיל • לחץ להפעלת אפשרויות חיסכון", "Normal Mode • Tap to enable saving options")
                        } else {
                            str.t("פעיל (${movieDisplayPrefs.activeDataSaverOptionsCount}/6) • שליטה בכל אפשרות או חזרה למצב רגיל", "Active (${movieDisplayPrefs.activeDataSaverOptionsCount}/6) • Toggle each option or Normal Mode")
                        },
                        isEn
                    ) { navigateTo(SettingsSection.ROOT, LocalExtraSettingsPage.MOVIE_DATA_SAVER, "mds_top") }

                    SettingsAnchorBox("STORAGE_OFFLINE:st_legacy_network", anchorYMap, highlightedAnchorKey) {
                        LegacyNetworkUsageSettingsCard(str = str, vm = vm)
                    }

                    SettingsAnchorBox("STORAGE_OFFLINE:st_data_usage", anchorYMap, highlightedAnchorKey) {
                        LiveDataUsageMonitorSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("STORAGE_OFFLINE:st_playlist_cleaner", anchorYMap, highlightedAnchorKey) {
                        PlaylistHealthCleanerSettingsCard(state = state, vm = vm)
                    }

                    SettingsSectionCard(
                        title = str.t("כלי פלייליסטים ותורים מתקדמים", "Advanced Playlist & Queue Tools"),
                        anchorFullKey = "STORAGE_OFFLINE:st_playlist_splitter",
                        anchorYMap = anchorYMap,
                        highlightedKey = highlightedAnchorKey
                    ) {
                        Text(
                            text = str.t(
                                "פצל פלייליסטים גדולים, ייצא רשימת שירים נקייה, בנה פלייליסט לפי חוקים או שמור והחלף בין תורי השמעה.",
                                "Split large playlists, export clean song lists, build rule-based playlists, or save & swap queues."
                            ),
                            color = SpotifySubtle,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { showPlaylistSplitterSheet = true },
                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = Color.Black),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(str.t("פיצול וייצוא", "Split & Export"), fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { showSmartRuleBuilderSheet = true },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(str.t("בונה חכם", "Smart Rules"), color = SpotifyWhite, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { showSavedQueuesSheet = true },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.QueueMusic, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("פתח תורי השמעה שמורים (Queue Snapshots)", "Open Saved Queue Snapshots"), color = SpotifyWhite, fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showTripPlannerSheet = true },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) { Text(str.t("מתכנן זמן", "Trip Timer"), color = SpotifyWhite, fontSize = 11.5.sp, maxLines = 1) }
                            OutlinedButton(
                                onClick = { showTrackTagsSheet = true },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) { Text(str.t("תגיות שירים", "Track Tags"), color = SpotifyWhite, fontSize = 11.5.sp, maxLines = 1) }
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { showPlaylistLocatorSheet = true },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Search, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("מאתר שירים והשוואת פלייליסטים", "Track Locator & Playlist Compare"), color = SpotifyWhite, fontSize = 12.sp)
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showListenLaterSheet = true },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) { Text(str.t("אשמע אחר כך", "Listen Later"), color = SpotifyWhite, fontSize = 11.5.sp, maxLines = 1) }
                            OutlinedButton(
                                onClick = { showPlaylistSorterSheet = true },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) { Text(str.t("מיון וניתוח", "Sort & Stats"), color = SpotifyWhite, fontSize = 11.5.sp, maxLines = 1) }
                        }
                    }

                    SettingsAnchorBox("STORAGE_OFFLINE:st_offline_cap", anchorYMap, highlightedAnchorKey) {
                        SmartOfflineStorageCapCard(state = state, vm = vm)
                    }

                    SettingsSectionCard(str.t("דיסק השמעה (מעבר מיידי בין שירים)", "Playback Disk Cache (Instant Track Switching)"), anchorFullKey = "STORAGE_OFFLINE:st_playback_disk", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        val diskStats = remember(state.storageRefreshKey, s.playbackDiskLimitMb) { vm.getPlaybackDiskStats() }
                        val limitLabel = if (s.playbackDiskLimitMb >= 1024) {
                            "${String.format("%.1f", s.playbackDiskLimitMb / 1024f)} GB"
                        } else {
                            "${s.playbackDiskLimitMb} MB"
                        }
                        val fillFrac = (diskStats.usedMb / s.playbackDiskLimitMb.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(str.t("בשימוש כרגע:", "Currently used:"), color = SpotifySubtle, fontSize = 13.sp)
                            Text(
                                "${String.format("%.1f", diskStats.usedMb)} MB / $limitLabel (${diskStats.cachedItemsCount} ${str.songs})",
                                color = lgAccent(),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { fillFrac },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50)),
                            color = lgAccent(),
                            trackColor = lgCardBg()
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(str.t("נפח מוקצה לדיסק ההשמעה: $limitLabel", "Allocated Playback Disk: $limitLabel"), color = SpotifyWhite, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Slider(
                            value = s.playbackDiskLimitMb.toFloat(),
                            onValueChange = { nv ->
                                val stepped = ((nv / 50f).toInt() * 50).coerceIn(PlaybackDiskManager.MIN_LIMIT_MB, PlaybackDiskManager.MAX_LIMIT_MB)
                                vm.updateSettings(s.copy(playbackDiskLimitMb = stepped))
                            },
                            valueRange = PlaybackDiskManager.MIN_LIMIT_MB.toFloat()..PlaybackDiskManager.MAX_LIMIT_MB.toFloat(),
                            colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent())
                        )

                        val presetsMb = listOf(150 to "150MB", 300 to "300MB", 500 to "500MB", 1024 to "1GB", 2048 to "2GB", 4096 to "4GB")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(presetsMb) { (mb, lbl) ->
                                FilterChip(
                                    selected = s.playbackDiskLimitMb == mb,
                                    onClick = { vm.updateSettings(s.copy(playbackDiskLimitMb = mb)) },
                                    label = { Text(lbl, fontSize = 11.5.sp) }
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { vm.clearPlaybackDiskOnly() },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.CleaningServices, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("נקה דיסק השמעה (שומר הורדות אופליין)", "Clear Playback Disk (Keeps Offline)"), color = SpotifyWhite, fontSize = 12.sp)
                        }
                    }

                    SettingsSectionCard(str.t("ניהול אחסון ומטמונים", "Storage & Cache Management"), anchorFullKey = "STORAGE_OFFLINE:st_cache_mgmt", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        val cacheMb = remember(state.storageRefreshKey) { vm.repo.getCacheSizeMb() }
                        val offlineMb = remember(state.storageRefreshKey, state.offlineTrackIds.size) { vm.repo.getOfflineSizeMb() }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(str.t("מטמון כללי (Cache):", "Total App Cache:"), color = SpotifySubtle, fontSize = 14.sp)
                            Text("${String.format("%.1f", cacheMb)} MB", color = SpotifyWhite, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(6.dp))
                        val savedArtCount = remember(state.storageRefreshKey, state.offlineTrackIds.size) { OfflineArtworkStore.countSavedArtworks(context) }
                        val savedArtMb = remember(state.storageRefreshKey, state.offlineTrackIds.size) { OfflineArtworkStore.getTotalArtworkSizeMb(context) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${str.t("הורדות אופליין", "Offline Audio")} (${state.offlineTrackIds.size}):", color = SpotifySubtle, fontSize = 14.sp)
                            Text("${String.format("%.1f", offlineMb)} MB", color = lgAccent(), fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${str.t("תמונות עטיפה שמורות לאופליין", "Saved Offline Covers")} ($savedArtCount):", color = SpotifySubtle, fontSize = 12.5.sp)
                            Text("${String.format("%.1f", savedArtMb)} MB", color = SpotifySubtle, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { vm.clearAppCache() }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) {
                                Text(str.t("נקה מטמון", "Clear Cache"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                            OutlinedButton(onClick = { vm.clearLyricsCache() }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) {
                                Text(str.t("נקה מטמון מילים", "Clear Lyrics"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { vm.scanLocalFiles() }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.FolderOpen, null, tint = lgAccent(), modifier = Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(str.t("סרוק קובצי מכשיר", "Scan Device"), color = SpotifyWhite, fontSize = 11.5.sp)
                            }
                            OutlinedButton(onClick = { vm.removeAllDownloads() }, shape = RoundedCornerShape(50), border = BorderStroke(1.dp, Color(0xFFFF6B6B)), modifier = Modifier.weight(1f)) {
                                Text(str.t("מחק הורדות", "Delete Downloads"), color = Color(0xFFFF8A80), fontSize = 11.5.sp)
                            }
                        }
                    }

                    SettingsSectionCard(str.t("פלייליסטים — שחזור וייבוא", "Playlists — Recover & Import"), anchorFullKey = "STORAGE_OFFLINE:st_recover_import", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { vm.setShowRecoverSheet(true) }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Restore, null, tint = SpotifyWhite, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(5.dp)); Text(str.t("שחזור", "Recover"), color = SpotifyWhite)
                            }
                            Button(onClick = { vm.setShowImportSheet(true) }, colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()), shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.FileDownload, null, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(5.dp)); Text(str.t("ייבוא", "Import"), fontWeight = FontWeight.Bold)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { showFreeTextImporterSheet = true },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, lgAccent()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.PlaylistAdd, null, tint = lgAccent(), modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("ייבוא פלייליסט חופשי מטקסט (הדבק רשימת שירים)", "Import Playlist from Free Text (Paste Song List)"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }

                SettingsSection.STREAM_QUALITY -> {
                    val isWifiNow = remember(state.storageRefreshKey, s.offlineMode) { vm.repo.isOnWifi() }
                    val activeStreamLabel = when {
                        state.currentTrack == null -> str.t("אין שיר מתנגן כרגע", "No track playing")
                        s.offlineMode -> str.t("אופליין • קובץ מקומי", "Offline • Local File")
                        state.isUsingWebEngine -> if (verifiedServersPrefs.friendlyWebViewLabel) "YouTube Stream (Web)" else "YouTube WebView"
                        state.resolvedStreams != null -> state.resolvedStreams.codecLabel
                        state.isResolvingStream -> str.t("מתחבר לשרת...", "Connecting...")
                        else -> s.streamSource.label(isEn).substringBefore(" (")
                    }
                    val active320Scopes = remember(s.wifiQuality, s.cellularQuality, s.downloadQuality, isEn) {
                        buildList {
                            if (s.wifiQuality == AudioQuality.VERY_HIGH || s.wifiQuality == AudioQuality.LOSSLESS || s.wifiQuality.kbps >= 256) add("Wi-Fi")
                            if (s.cellularQuality == AudioQuality.VERY_HIGH || s.cellularQuality == AudioQuality.LOSSLESS || s.cellularQuality.kbps >= 256) add(str.t("סלולר", "Cellular"))
                            if (s.downloadQuality == AudioQuality.VERY_HIGH || s.downloadQuality == AudioQuality.LOSSLESS || s.downloadQuality.kbps >= 256) add(str.t("הורדות", "Downloads"))
                        }
                    }

                    // 1. Live Streaming Status Header + Quick Actions (Single source of truth — zero duplicate banners!)
                    SettingsSectionCard(str.t("מצב הזרמה חי ופעולות מהירות", "Live Streaming Status & Quick Actions")) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(lgHighlightTint())
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeStreamLabel,
                                    color = lgAccent(),
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildList {
                                        add(
                                            when {
                                                s.offlineMode -> str.t("מצב אופליין", "Offline Mode")
                                                isWifiNow -> "Wi-Fi"
                                                else -> str.t("רשת סלולרית", "Cellular")
                                            }
                                        )
                                        if (s.dataSaver) add(str.t("חיסכון נתונים", "Data Saver"))
                                        if (verifiedServersPrefs.wifiOnlyStreaming) add(str.t("Wi-Fi בלבד", "Wi-Fi Only"))
                                        if (s.streamSource == StreamSource.YOUTUBE && verifiedServersPrefs.youtubeStreamOnly) {
                                            add(str.t("מצב YouTube Stream בלבד", "YouTube Stream Only"))
                                        } else {
                                            if (s.streamSource == StreamSource.YOUTUBE && !s.dataSaver && verifiedServersPrefs.enableLosslessServers) {
                                                add(if (verifiedServersPrefs.preferHiRes24BitLossless) "Lossless FLAC 24-bit" else "Lossless FLAC")
                                            }
                                            if (s.streamSource == StreamSource.YOUTUBE && !s.dataSaver && verifiedServersPrefs.enable320KbpsServers && active320Scopes.isNotEmpty()) {
                                                add("320kbps (${active320Scopes.joinToString("/")})")
                                            }
                                        }
                                    }.joinToString(" • "),
                                    color = SpotifySubtle,
                                    fontSize = 11.5.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = when {
                                    s.offlineMode -> Icons.Rounded.CloudOff
                                    isWifiNow -> Icons.Rounded.Cloud
                                    else -> Icons.Rounded.NetworkCheck
                                },
                                contentDescription = null,
                                tint = lgAccent(),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { vm.forceReloadCurrentStreamAtPosition(silent = false) },
                                enabled = state.currentTrack != null && !s.offlineMode,
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.7f)),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Refresh, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(str.t("רענן שיר נוכחי", "Reload Track"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { vm.clearStreamingCachesOnly() },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, lgCardBg()),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.CleaningServices, null, tint = SpotifySubtle, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(str.t("נקה מטמון זרמים", "Reset Streams"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                    }

                    // 2. Easy Category Filter Tabs so every user finds any streaming setting in 1 tap!
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(StreamingSettingsTab.entries) { tab ->
                            val selected = streamSettingsTab == tab
                            FilterChip(
                                selected = selected,
                                onClick = { streamSettingsTab = tab },
                                label = {
                                    Text(
                                        tab.label(isEn),
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold
                                    )
                                }
                            )
                        }
                    }

                    val showQualityTab = streamSettingsTab == StreamingSettingsTab.ALL || streamSettingsTab == StreamingSettingsTab.QUALITY_320
                    val showEngineTab = streamSettingsTab == StreamingSettingsTab.ALL || streamSettingsTab == StreamingSettingsTab.ENGINE_SERVERS
                    val showNetworkTab = streamSettingsTab == StreamingSettingsTab.ALL || streamSettingsTab == StreamingSettingsTab.NETWORK_STABILITY

                    if ((showQualityTab || showEngineTab) && s.streamSource == StreamSource.YOUTUBE) {
                        SettingsSectionCard(
                            title = str.t("YouTube Stream בלבד (ברירת מחדל • הזרמה ישירה)", "YouTube Stream Only (Default • Direct Stream)"),
                            anchorFullKey = "STREAM_QUALITY:sq_yt_stream_only",
                            anchorYMap = anchorYMap,
                            highlightedKey = highlightedAnchorKey
                        ) {
                            SettingsSwitchRow(
                                title = str.t("הזרם מוזיקה דרך YouTube Stream בלבד", "Stream Music via YouTube Stream Only"),
                                subtitle = str.t(
                                    "מופעל כברירת מחדל ליציבות מירבית — מזרים אונליין ישירות דרך YouTube Stream ללא שרתי InnerTube / Lossless / 320kbps חיצוניים. כבה כדי להשתמש בשרתי Lossless FLAC, 320kbps ו-EQ 10 ערוצים.",
                                    "ON by default for maximum reliability — streams online directly via YouTube Stream without external Lossless/320kbps/InnerTube servers. Turn off to use Lossless FLAC, 320kbps & 10-band EQ."
                                ),
                                checked = verifiedServersPrefs.youtubeStreamOnly
                            ) { on ->
                                VerifiedStreamingServersStore.update(context) {
                                    it.copy(
                                        youtubeStreamOnly = on,
                                        friendlyWebViewLabel = if (on) true else it.friendlyWebViewLabel
                                    )
                                }
                                vm.clearStreamingCachesOnly()
                                val curTrack = state.currentTrack
                                val isOnlineYt = curTrack != null &&
                                    curTrack.source == StreamSource.YOUTUBE &&
                                    !s.offlineMode &&
                                    curTrack.id !in state.offlineTrackIds
                                if (isOnlineYt) {
                                    vm.forceReloadCurrentStreamAtPosition(silent = true)
                                }
                                vm.notifyStatus(
                                    if (on) str.t("הופעל: הזרמת מוזיקה דרך YouTube Stream בלבד", "Enabled: Streaming via YouTube Stream Only")
                                    else str.t("כובה: חזרה להזרמה חכמה רגילה", "Disabled: Returned to normal smart streaming")
                                )
                            }
                            if (verifiedServersPrefs.youtubeStreamOnly) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = str.t(
                                        "פעיל כעת: כל שיר אונליין מנוגן ישירות דרך YouTube Stream (כולל ברקע ומהווידג׳ט). שים לב: EQ ידני של 10 ערוצים פועל רק ב-ExoPlayer.",
                                        "Active: All online tracks play directly via YouTube Stream (including background & widget). Note: 10-band manual EQ applies to ExoPlayer streams."
                                    ),
                                    color = lgAccent(),
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp
                                )
                            }
                        }
                    }

                    // ==================== TAB 1: QUALITY, SOURCE & 320KBPS ====================
                    if (showQualityTab) {
                        // One-Tap Quick Streaming Presets
                        if (s.streamSource == StreamSource.YOUTUBE) {
                            SettingsSectionCard(
                                title = str.t("פרופילים מוכנים בלחיצה אחת", "One-Tap Streaming Presets"),
                                anchorFullKey = "STREAM_QUALITY:sq_presets",
                                anchorYMap = anchorYMap,
                                highlightedKey = highlightedAnchorKey
                            ) {
                                val qualsYt = s.streamSource.supportedQualities()
                                val top320 = qualsYt.lastOrNull { it == AudioQuality.VERY_HIGH || it == AudioQuality.LOSSLESS || it.kbps >= 256 } ?: AudioQuality.VERY_HIGH
                                val smartYtEngine = YouTubeEngineMode.entries.firstOrNull {
                                    it != YouTubeEngineMode.WEB_DIRECT && it != YouTubeEngineMode.EXOPLAYER_ONLY
                                } ?: YouTubeEngineMode.entries.first()
                                val maxStabilityBuffer = AudioBufferProfile.entries.maxByOrNull { it.maxMs } ?: AudioBufferProfile.HIGH_STABILITY
                                OutlinedButton(
                                    onClick = {
                                        vm.updateSettings(
                                            s.copy(
                                                wifiQuality = top320,
                                                cellularQuality = AudioQuality.HIGH,
                                                downloadQuality = top320,
                                                dataSaver = false,
                                                autoAdjustQuality = false,
                                                audioBufferProfile = maxStabilityBuffer,
                                                ytEngineMode = smartYtEngine
                                            )
                                        )
                                        VerifiedStreamingServersStore.update(context) {
                                            it.copy(
                                                youtubeStreamOnly = false,
                                                enableLosslessServers = true,
                                                preferHiRes24BitLossless = true,
                                                enableHiFiApiLossless = true,
                                                enableQobuzProxyLossless = true,
                                                enableArchiveFlacLossless = true,
                                                enable320KbpsServers = true,
                                                preferredAudioCodec = PreferredAudioCodec.OPUS,
                                                wifiOnlyStreaming = false
                                            )
                                        }
                                        vm.clearStreamingCachesOnly()
                                        if (state.currentTrack != null && state.currentTrack.source == StreamSource.YOUTUBE && !s.offlineMode && state.currentTrack.id !in state.offlineTrackIds) {
                                            vm.forceReloadCurrentStreamAtPosition(silent = true)
                                        }
                                        vm.notifyStatus(str.t("הופעל פרופיל Lossless FLAC Hi-Res (24-bit/16-bit + גיבוי 320kbps)", "Lossless FLAC Hi-Res profile applied (24/16-bit + 320kbps fallback)"))
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    border = BorderStroke(1.2.dp, lgAccent().copy(alpha = 0.85f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                        Icon(Icons.Rounded.Album, null, tint = lgAccent(), modifier = Modifier.size(19.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Column(horizontalAlignment = Alignment.Start) {
                                            Text(str.t("Lossless FLAC (איכות אולפן 16/24-bit)", "Lossless FLAC (Studio 16/24-bit Hi-Res)"), color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                            Text(str.t("HiFi-API • Qobuz • Archive FLAC + גיבוי 320kbps ובאפר מוגדל", "HiFi-API • Qobuz • Archive FLAC + 320kbps fallback & anti-stall buffer"), color = SpotifySubtle, fontSize = 10.5.sp, maxLines = 1)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            vm.updateSettings(
                                                s.copy(
                                                    wifiQuality = top320,
                                                    cellularQuality = AudioQuality.HIGH,
                                                    downloadQuality = top320,
                                                    dataSaver = false,
                                                    autoAdjustQuality = false,
                                                    ytEngineMode = smartYtEngine
                                                )
                                            )
                                            VerifiedStreamingServersStore.update(context) {
                                                it.copy(
                                                    youtubeStreamOnly = false,
                                                    enable320KbpsServers = true,
                                                    enablePoToken320KbProbe = true,
                                                    preferredAudioCodec = PreferredAudioCodec.OPUS,
                                                    wifiOnlyStreaming = false
                                                )
                                            }
                                            vm.notifyStatus(str.t("הופעל פרופיל איכות מקסימלית (320kbps + Opus)", "Max Quality profile applied (320kbps + Opus)"))
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.65f)),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Rounded.HighQuality, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.height(3.dp))
                                            Text(str.t("320kbps מקסימלי", "Max 320kbps"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                            Text(str.t("Wi-Fi והורדות 320", "320 Wi-Fi & DL"), color = SpotifySubtle, fontSize = 10.sp, maxLines = 1)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            vm.updateSettings(
                                                s.copy(
                                                    wifiQuality = AudioQuality.HIGH,
                                                    cellularQuality = AudioQuality.NORMAL,
                                                    downloadQuality = AudioQuality.HIGH,
                                                    dataSaver = false,
                                                    autoAdjustQuality = true,
                                                    audioBufferProfile = AudioBufferProfile.HIGH_STABILITY,
                                                    ytEngineMode = smartYtEngine
                                                )
                                            )
                                            VerifiedStreamingServersStore.update(context) {
                                                it.copy(
                                                    youtubeStreamOnly = false,
                                                    preferredAudioCodec = PreferredAudioCodec.AUTO,
                                                    enablePoToken320KbProbe = true,
                                                    allowWebViewAutoFallback = true,
                                                    wifiOnlyStreaming = false
                                                )
                                            }
                                            vm.notifyStatus(str.t("הופעל פרופיל מאוזן ומהיר", "Balanced & Fast profile applied"))
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, lgCardBg()),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Rounded.Bolt, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.height(3.dp))
                                            Text(str.t("מאוזן ומהיר", "Balanced Fast"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                            Text(str.t("פתיחה מיידית", "Instant start"), color = SpotifySubtle, fontSize = 10.sp, maxLines = 1)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = {
                                            vm.updateSettings(
                                                s.copy(
                                                    wifiQuality = AudioQuality.NORMAL,
                                                    cellularQuality = AudioQuality.LOW,
                                                    dataSaver = true,
                                                    autoAdjustQuality = true,
                                                    autoVideoOnWifi = false
                                                )
                                            )
                                            VerifiedStreamingServersStore.update(context) {
                                                it.copy(preferredAudioCodec = PreferredAudioCodec.AAC_M4A)
                                            }
                                            vm.notifyStatus(str.t("הופעל פרופיל חיסכון נתונים בסלולר", "Cellular Data Saver profile applied"))
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, lgCardBg()),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Rounded.NetworkCheck, null, tint = Color(0xFFFFB74D), modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.height(3.dp))
                                            Text(str.t("חיסכון בסלולר", "Data Saver"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                            Text(str.t("מינימום MB", "Minimum data"), color = SpotifySubtle, fontSize = 10.sp, maxLines = 1)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            vm.updateSettings(
                                                s.copy(
                                                    wifiQuality = AudioQuality.HIGH,
                                                    cellularQuality = AudioQuality.NORMAL,
                                                    dataSaver = false,
                                                    autoAdjustQuality = true,
                                                    audioBufferProfile = maxStabilityBuffer,
                                                    keepWakeLockAudio = true,
                                                    ytEngineMode = smartYtEngine
                                                )
                                            )
                                            VerifiedStreamingServersStore.update(context) {
                                                it.copy(
                                                    youtubeStreamOnly = false,
                                                    enableLosslessServers = false,
                                                    enablePoToken320KbProbe = true,
                                                    allowWebViewAutoFallback = true,
                                                    enableBackupProxyMirrors = true,
                                                    preferredAudioCodec = PreferredAudioCodec.AAC_M4A
                                                )
                                            }
                                            vm.notifyStatus(str.t("הופעל פרופיל יציבות מירבית (ללא תקיעות)", "Zero-Freeze Stability profile applied"))
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, lgCardBg()),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Rounded.Shield, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.height(3.dp))
                                            Text(str.t("יציבות ללא תקיעות", "Anti-Freeze"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                                            Text(str.t("באפר גבוה + גיבוי", "Max buffer + guard"), color = SpotifySubtle, fontSize = 10.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }

                        // Primary Music Source (YouTube / OpenSubsonic / Local Files)
                        SettingsSectionCard(
                            title = str.t("מקור המוזיקה הראשי", "Primary Music Source"),
                            anchorFullKey = "STREAM_QUALITY:sq_source",
                            anchorYMap = anchorYMap,
                            highlightedKey = highlightedAnchorKey
                        ) {
                            StreamSource.entries.forEach { src ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .background(if (s.streamSource == src) lgHighlightTint() else lgCardBg())
                                        .clickable { vm.updateSettings(s.copy(streamSource = src)) }
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = s.streamSource == src, onClick = { vm.updateSettings(s.copy(streamSource = src)) }, colors = RadioButtonDefaults.colors(selectedColor = lgAccent()))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(src.label(isEn), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text(src.sub(isEn), color = SpotifySubtle, fontSize = 11.5.sp)
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                            }

                            if (s.streamSource == StreamSource.OPENSUBSONIC) {
                                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 8.dp))
                                Text("OpenSubsonic / Navidrome", color = lgAccent(), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(value = s.subsonicUrl, onValueChange = { vm.updateSettings(s.copy(subsonicUrl = it)) }, label = { Text("Server URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(value = s.subsonicUser, onValueChange = { vm.updateSettings(s.copy(subsonicUser = it)) }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(value = s.subsonicPass, onValueChange = { vm.updateSettings(s.copy(subsonicPass = it)) }, label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                                Spacer(Modifier.height(10.dp))
                                Button(onClick = { vm.testSubsonicServer() }, colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()), shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth()) {
                                    Text(str.t("בדוק חיבור לשרת", "Test Server Connection"), fontWeight = FontWeight.Bold)
                                }
                            }

                            if (s.streamSource == StreamSource.LOCAL) {
                                Spacer(Modifier.height(6.dp))
                                Button(onClick = { vm.scanLocalFiles() }, colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()), shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth()) {
                                    Text(str.t("סרוק קובצי שמע במכשיר", "Scan Device Audio Files"), fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        // Audio & Download Quality + Preferred Codec + Player Display
                        val quals = s.streamSource.supportedQualities()
                        if (quals.isNotEmpty()) {
                            SettingsSectionCard(
                                title = str.t("איכות שמע, קודק והורדות", "Audio Quality, Codec & Downloads"),
                                anchorFullKey = "STREAM_QUALITY:sq_quality",
                                anchorYMap = anchorYMap,
                                highlightedKey = highlightedAnchorKey
                            ) {
                                QualityRow(str.t("הזרמה ב-Wi-Fi", "Wi-Fi Streaming"), quals, s.wifiQuality, isEn, s.streamSource) { vm.updateSettings(s.copy(wifiQuality = it)) }
                                QualityRow(str.t("הזרמה בסלולר", "Cellular Streaming"), quals, s.cellularQuality, isEn, s.streamSource) { vm.updateSettings(s.copy(cellularQuality = it)) }
                                QualityRow(str.t("איכות הורדה לאופליין (~2–4.5MB לשיר)", "Offline Download Quality (~2–4.5MB/song)"), quals, s.downloadQuality, isEn, s.streamSource) { vm.updateSettings(s.copy(downloadQuality = it)) }

                                val isRedownloadingAll = state.activeBulkDownloadPlaylistId == REDOWNLOAD_OFFLINE_PLAYLIST_ID
                                val downloadQualityChanged = state.lastAppliedDownloadQuality != null &&
                                    s.downloadQuality != state.lastAppliedDownloadQuality
                                AnimatedVisibility(
                                    visible = isRedownloadingAll || downloadQualityChanged,
                                    enter = fadeIn(tween(200)) + expandVertically(tween(240)),
                                    exit = fadeOut(tween(180)) + shrinkVertically(tween(200))
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp, bottom = 8.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(lgHighlightTint())
                                            .border(1.dp, lgAccent().copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                            .padding(12.dp)
                                    ) {
                                        if (isRedownloadingAll) {
                                            val pct = if (state.bulkDownloadTotal > 0) {
                                                (state.bulkDownloadDone.toFloat() / state.bulkDownloadTotal.toFloat()).coerceIn(0f, 1f)
                                            } else 0f
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = str.t(
                                                        "מעדכן את כל ההורדות (${state.bulkDownloadDone}/${state.bulkDownloadTotal})",
                                                        "Updating all downloads (${state.bulkDownloadDone}/${state.bulkDownloadTotal})"
                                                    ),
                                                    color = lgAccent(),
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.5.sp
                                                )
                                                TextButton(
                                                    onClick = { vm.redownloadAllOfflineInCurrentQuality() },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                                ) {
                                                    Text(str.cancel, color = Color(0xFFFF8A80), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                                }
                                            }
                                            LinearProgressIndicator(
                                                progress = { pct },
                                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                                                color = lgAccent(),
                                                trackColor = lgCardBg()
                                            )
                                        } else {
                                            val selectedQualLabel = s.downloadQuality.shortLabel(isEn, s.streamSource)
                                            Text(
                                                text = if (state.offlineTrackIds.isNotEmpty()) {
                                                    str.t(
                                                        "נבחרה איכות $selectedQualLabel • לחיצה תמחק ותוריד מחדש את כל ${state.offlineTrackIds.size} ההורדות באיכות החדשה",
                                                        "Selected $selectedQualLabel • Tapping deletes and re-downloads all ${state.offlineTrackIds.size} offline songs"
                                                    )
                                                } else {
                                                    str.t(
                                                        "נבחרה איכות הורדה חדשה ($selectedQualLabel) • אין כרגע הורדות קיימות במכשיר",
                                                        "New download quality ($selectedQualLabel) • No offline songs downloaded yet"
                                                    )
                                                },
                                                color = SpotifySubtle,
                                                fontSize = 11.5.sp,
                                                lineHeight = 15.sp
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Button(
                                                onClick = { vm.redownloadAllOfflineInCurrentQuality() },
                                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                                shape = RoundedCornerShape(50),
                                                modifier = Modifier.fillMaxWidth().height(42.dp)
                                            ) {
                                                Icon(Icons.Rounded.Sync, null, modifier = Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(
                                                    str.t("עדכן את כל ההורדות", "Update All Downloads"),
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontSize = 13.5.sp
                                                )
                                            }
                                        }
                                    }
                                }

                                if (s.streamSource == StreamSource.YOUTUBE) {
                                    HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 8.dp))
                                    Text(
                                        str.t("קודק אודיו מועדף (Audio Codec)", "Preferred Audio Codec"),
                                        color = SpotifyWhite,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        verifiedServersPrefs.preferredAudioCodec.desc(isEn),
                                        color = SpotifySubtle,
                                        fontSize = 11.sp
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(PreferredAudioCodec.entries) { codec ->
                                            FilterChip(
                                                selected = verifiedServersPrefs.preferredAudioCodec == codec,
                                                onClick = {
                                                    VerifiedStreamingServersStore.update(context) { it.copy(preferredAudioCodec = codec) }
                                                    InnerTubeTurboStreamEngine.clearCache()
                                                },
                                                label = { Text(codec.label(isEn), fontSize = 11.5.sp) }
                                            )
                                        }
                                    }
                                }

                                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 8.dp))
                                SettingsSwitchRow(
                                    title = str.t("הצג תווית איכות ושרת בראש הנגן", "Show Stream & Codec Badge in Player"),
                                    subtitle = str.t("מציג את מקור הזרם הפעיל (320kbps / Opus / HLS) מתחת ל׳מנגן כעת׳", "Displays active source & bitrate under Now Playing"),
                                    checked = verifiedServersPrefs.showStreamSourceBadgeInPlayer
                                ) { on ->
                                    VerifiedStreamingServersStore.update(context) { it.copy(showStreamSourceBadgeInPlayer = on) }
                                }
                                if (s.streamSource == StreamSource.YOUTUBE && verifiedServersPrefs.showStreamSourceBadgeInPlayer) {
                                    SettingsSwitchRow(
                                        title = str.t("הצג \"YouTube Stream\" במקום \"YouTube WebView\"", "Show \"YouTube Stream\" Instead of \"YouTube WebView\""),
                                        subtitle = str.t("כבוי כדי להבחין בבירור מתי פועל גיבוי WebView מול ExoPlayer", "Turn off to clearly distinguish WebView fallback from ExoPlayer"),
                                        checked = verifiedServersPrefs.friendlyWebViewLabel
                                    ) { on ->
                                        VerifiedStreamingServersStore.update(context) { it.copy(friendlyWebViewLabel = on) }
                                    }
                                }
                            }
                        }

                        // Verified Lossless FLAC Streaming Servers Card
                        if (s.streamSource == StreamSource.YOUTUBE) {
                            VerifiedLosslessServersSettingsCard(
                                state = state,
                                vm = vm,
                                anchorFullKey = "STREAM_QUALITY:sq_lossless",
                                anchorYMap = anchorYMap,
                                highlightedAnchorKey = highlightedAnchorKey
                            )
                        }

                        // Verified 320kbps Streaming Servers Card
                        if (s.streamSource == StreamSource.YOUTUBE) {
                            Verified320KbpsServersSettingsCard(
                                state = state,
                                vm = vm,
                                anchorFullKey = "STREAM_QUALITY:sq_320kbps",
                                anchorYMap = anchorYMap,
                                highlightedAnchorKey = highlightedAnchorKey
                            )
                        }
                    }

                    // ==================== TAB 2: ENGINE, 14 SERVERS & BACKUPS ====================
                    if (showEngineTab && s.streamSource == StreamSource.YOUTUBE) {
                        SettingsSectionCard(
                            title = str.t("מנוע הזרמה והגנות YouTube", "YouTube Engine & Stream Protection"),
                            anchorFullKey = "STREAM_QUALITY:sq_yt_engine",
                            anchorYMap = anchorYMap,
                            highlightedKey = highlightedAnchorKey
                        ) {
                            YouTubeEngineMode.entries.forEach { mode ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .background(if (s.ytEngineMode == mode) lgHighlightTint() else lgCardBg())
                                        .clickable { vm.updateSettings(s.copy(ytEngineMode = mode)) }
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = s.ytEngineMode == mode, onClick = { vm.updateSettings(s.copy(ytEngineMode = mode)) }, colors = RadioButtonDefaults.colors(selectedColor = lgAccent()))
                                    Column(Modifier.weight(1f)) {
                                        Text(mode.label(isEn), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                        Text(mode.sub(isEn), color = SpotifySubtle, fontSize = 11.sp)
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                            }

                            HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 8.dp))

                            SettingsSwitchRow(
                                title = str.t("מגן תקיעת 15 שניות (בדיקת PO-Token ב-320KB)", "15-Second Freeze Guard (320KB PO-Token Probe)"),
                                subtitle = str.t(
                                    "בודק מראש את בייט 320KB לפני הניגון ופוסל אוטומטית זרמים שנחסמים ב-403 אחרי 15 שניות",
                                    "Probes byte 320KB before playback to reject PO-Token streams that freeze at 0:15"
                                ),
                                checked = verifiedServersPrefs.enablePoToken320KbProbe
                            ) { on ->
                                VerifiedStreamingServersStore.update(context) { it.copy(enablePoToken320KbProbe = on) }
                                InnerTubeTurboStreamEngine.clearCache()
                            }

                            SettingsSwitchRow(
                                title = str.t("גיבוי WebView אוטומטי בחסימת שרתים", "Auto WebView Fallback When Servers Are Blocked"),
                                subtitle = str.t(
                                    "אם כל שרתי ExoPlayer חסומים לשיר מסוים — עובר אוטומטית לניגון WebView כדי שלא ייעצר. כבה כדי לשמור תמיד על EQ 10 ערוצים.",
                                    "Falls back to WebView if all ExoPlayer servers fail. Turn off to strictly keep 10-band EQ."
                                ),
                                checked = verifiedServersPrefs.allowWebViewAutoFallback
                            ) { on ->
                                VerifiedStreamingServersStore.update(context) { it.copy(allowWebViewAutoFallback = on) }
                            }

                            SettingsSwitchRow(
                                title = str.t("מגן דילוג אוטומטי על פרסומות וחסויות (SponsorBlock)", "Auto-Skip Embedded Ads & Sponsors (SponsorBlock)"),
                                subtitle = str.t(
                                    "מדלג אוטומטית על קטעי חסות ופרסומות מוטמעות בשירים ובפודקאסטים",
                                    "Automatically skips embedded sponsor & self-promo segments in tracks & podcasts"
                                ),
                                checked = verifiedServersPrefs.enableSponsorBlockAdShield
                            ) { on ->
                                VerifiedStreamingServersStore.update(context) { it.copy(enableSponsorBlockAdShield = on) }
                            }
                        }

                        SettingsAnchorBox("STREAM_QUALITY:sq_innertube", anchorYMap, highlightedAnchorKey) {
                            InnerTubeStreamSourcesCard(str = str, vm = vm)
                        }

                        VerifiedBackupServersSettingsCard(
                            state = state,
                            vm = vm,
                            anchorFullKey = "STREAM_QUALITY:sq_backup_servers",
                            anchorYMap = anchorYMap,
                            highlightedAnchorKey = highlightedAnchorKey
                        )
                    } else if (showEngineTab && s.streamSource != StreamSource.YOUTUBE) {
                        SettingsSectionCard(str.t("מנוע ושרתי YouTube", "YouTube Engine & Servers")) {
                            Text(
                                str.t(
                                    "הגדרות מנוע YouTube, 14 שרתי InnerTube ושרתי הגיבוי זמינות כאשר המקור הראשי הוא YouTube Music.",
                                    "YouTube Engine, 14 InnerTube servers & backup mirrors are available when YouTube Music is selected as primary source."
                                ),
                                color = SpotifySubtle,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // ==================== TAB 3: NETWORK, DATA SAVER & BUFFER ====================
                    if (showNetworkTab) {
                        SettingsSectionCard(
                            title = str.t("רשת, נתונים, וידאו ויציבות", "Network, Data, Video & Stability"),
                            anchorFullKey = "STREAM_QUALITY:sq_net_stability",
                            anchorYMap = anchorYMap,
                            highlightedKey = highlightedAnchorKey
                        ) {
                            SettingsSwitchRow(
                                title = str.t("הזרמה ב-Wi-Fi בלבד", "Wi-Fi Only Streaming"),
                                subtitle = str.t("חוסם הזרמה בסלולר ומנגן רק הורדות אופליין/מטמון כשאתה מחוץ ל-Wi-Fi", "Blocks cellular streaming and plays only downloaded/cached tracks off Wi-Fi"),
                                checked = verifiedServersPrefs.wifiOnlyStreaming
                            ) { on ->
                                VerifiedStreamingServersStore.update(context) { it.copy(wifiOnlyStreaming = on) }
                            }
                            SettingsSwitchRow(
                                title = str.t("מצב אופליין", "Offline Mode"),
                                subtitle = str.t("מנגן רק הורדות וקבצי מכשיר • חוסם קליפים ושימוש ברשת", "Plays downloaded & local files only • blocks network & videos"),
                                checked = s.offlineMode
                            ) { vm.updateSettings(s.copy(offlineMode = it)) }
                            SettingsSwitchRow(
                                title = str.t("חיסכון בנתונים (Data Saver)", "Data Saver"),
                                subtitle = str.t("מוריד איכות שמע אוטומטית ומכבה אנימציות Canvas", "Lowers audio bitrate & disables Canvas animations"),
                                checked = s.dataSaver
                            ) { vm.updateSettings(s.copy(dataSaver = it)) }
                            SettingsSwitchRow(
                                title = str.t("התאמת איכות אוטומטית ברשת חלשה", "Auto-Adjust Quality on Weak Signal"),
                                subtitle = str.t("מוריד ביטרייט זמנית בקליטה חלשה למניעת קטיעות", "Temporarily lowers bitrate on weak signal to avoid stalls"),
                                checked = s.autoAdjustQuality
                            ) { vm.updateSettings(s.copy(autoAdjustQuality = it)) }
                            SettingsSwitchRow(
                                title = str.t("פתח קליפ וידאו אוטומטית ב-Wi-Fi", "Auto-Video on Wi-Fi"),
                                subtitle = str.t("עובר אוטומטית לקליפ הרשמי כשמחובר ל-Wi-Fi", "Automatically switches to official music video on Wi-Fi"),
                                checked = s.autoVideoOnWifi
                            ) { vm.updateSettings(s.copy(autoVideoOnWifi = it)) }
                            SettingsSwitchRow(
                                title = str.t("אודיו בלבד בפודקאסטים", "Audio-Only Podcasts"),
                                subtitle = str.t("חוסם מעבר לווידאו בפרקי פודקאסט לחיסכון בסוללה ונתונים", "Disables video clip mode for podcasts to save data & battery"),
                                checked = s.audioOnlyPodcasts
                            ) { vm.updateSettings(s.copy(audioOnlyPodcasts = it)) }

                            HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 8.dp))
                            Text(
                                str.t("פרופיל באפר (Buffer) נגד קטיעות:", "Anti-Stutter Audio Buffer Profile:"),
                                color = SpotifyWhite,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(6.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(AudioBufferProfile.entries) { p ->
                                    FilterChip(
                                        selected = s.audioBufferProfile == p,
                                        onClick = { vm.updateSettings(s.copy(audioBufferProfile = p)) },
                                        label = { Text(p.label(isEn), fontSize = 12.sp) }
                                    )
                                }
                            }
                            SettingsSwitchRow(
                                title = str.t("שמור WakeLock בניגון ברקע", "Keep WakeLock in Background"),
                                subtitle = str.t("מונע קטיעות בכיבוי מסך ומצב חיסכון סוללה", "Prevents screen-off stutters"),
                                checked = s.keepWakeLockAudio
                            ) { vm.updateSettings(s.copy(keepWakeLockAudio = it)) }
                        }

                        // Clean Non-Duplicated Shortcuts to Related Storage & Video Settings
                        SettingsSectionCard(str.t("הגדרות קשורות (גישה מהירה)", "Related Settings (Quick Access)")) {
                            SettingsNavTile(
                                Icons.Rounded.Storage,
                                str.t("שיטת הורדה, דיסק השמעה והורדות בסלולר", "Download Method, Playback Disk & Cellular Downloads"),
                                str.t("דיסק השמעה, בחירת מנוע הורדה וניהול אחסון", "Playback disk cache, download engine & storage"),
                                isEn
                            ) { navigateTo(SettingsSection.STORAGE_OFFLINE, targetKey = "st_dl_method") }
                            Spacer(Modifier.height(6.dp))
                            SettingsNavTile(
                                Icons.Rounded.NetworkCheck,
                                str.t("מד שימוש בנתונים ומצב רשת ישן", "Live Data Usage Monitor & Legacy Network Mode"),
                                str.t("תקרת סלולר חודשית וטעינה מלאה מראש", "Monthly cellular budget & full preload mode"),
                                isEn
                            ) { navigateTo(SettingsSection.STORAGE_OFFLINE, targetKey = "st_data_usage") }
                            Spacer(Modifier.height(6.dp))
                            SettingsNavTile(
                                Icons.Rounded.OndemandVideo,
                                str.t("איכות קליפים (720p/480p/360p) ויציבות", "Video Clip Quality (720p/480p/360p) & Stability"),
                                str.t("מגבלת רזולוציה ב-Wi-Fi/סלולר ודילוג על שירים לא זמינים", "Resolution caps & unplayable track protection"),
                                isEn
                            ) { navigateTo(SettingsSection.PLAYBACK_AUDIO, targetKey = "pb_video_clips") }
                        }
                    }
                }

                SettingsSection.PLAYBACK_AUDIO -> {
                    AiMusicEnhanceSettingsCard(state = state, vm = vm)

                    AdaptiveDeviceMasteringCard(
                        state = state,
                        vm = vm,
                        anchorFullKey = "PLAYBACK_AUDIO:pb_adaptive",
                        anchorYMap = anchorYMap,
                        highlightedAnchorKey = highlightedAnchorKey,
                        onOpenEqualizer = { navigateTo(SettingsSection.EQUALIZER) }
                    )

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_scanner", anchorYMap, highlightedAnchorKey) {
                        DeviceAcousticScannerSettingsCard(
                            state = state,
                            vm = vm,
                            adaptiveAudioState = adaptiveAudioState
                        )
                    }

                    FastSamplesLoadingCard(
                        state = state,
                        vm = vm,
                        anchorFullKey = "PLAYBACK_AUDIO:pb_samples",
                        anchorYMap = anchorYMap,
                        highlightedAnchorKey = highlightedAnchorKey
                    )

                    SettingsSectionCard(str.t("מהירות ניגון", "Playback Speed"), anchorFullKey = "PLAYBACK_AUDIO:pb_speed", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        val speeds = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f, 3.5f)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(speeds) { spd ->
                                FilterChip(
                                    selected = s.playbackSpeed == spd,
                                    onClick = { vm.updateSettings(s.copy(playbackSpeed = spd)) },
                                    label = { Text("${spd}x", fontSize = 12.sp) }
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = { SonifyExtraOverlaysBridge.openFineSpeedTuner() }) {
                            Icon(Icons.Rounded.Tune, null, tint = lgAccent(), modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("כוונון מדויק בצעדי 0.05x", "Fine-Tune Speed (0.05x steps)"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    SettingsSectionCard(str.t("הגנת רשת חלשה ודיסק השמעה", "Weak-Network Shield & Disk Buffer"), anchorFullKey = "PLAYBACK_AUDIO:pb_buffer", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(AudioBufferProfile.entries) { p ->
                                FilterChip(selected = s.audioBufferProfile == p, onClick = { vm.updateSettings(s.copy(audioBufferProfile = p)) }, label = { Text(p.label(isEn), fontSize = 12.sp) })
                            }
                        }
                        SettingsSwitchRow(str.t("שמור WakeLock בניגון ברקע", "Keep WakeLock in Background"), str.t("מונע קטיעות בכיבוי מסך", "Prevents screen-off stutters"), s.keepWakeLockAudio) { vm.updateSettings(s.copy(keepWakeLockAudio = it)) }
                    }

                    SettingsSectionCard(str.t("עוצמה ומעברים", "Volume & Transitions"), anchorFullKey = "PLAYBACK_AUDIO:pb_volume_trans", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        SettingsSwitchRow(str.t("נרמול עוצמת קול", "Normalize Volume"), "", s.normalizeVolume) { vm.updateSettings(s.copy(normalizeVolume = it)) }
                        if (s.normalizeVolume) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(NormalizationLevel.entries) { lvl ->
                                    FilterChip(selected = s.normalizationLevel == lvl, onClick = { vm.updateSettings(s.copy(normalizationLevel = lvl)) }, label = { Text(lvl.label(isEn), fontSize = 12.sp) })
                                }
                            }
                        }
                        SettingsSwitchRow(str.t("ניגון ללא הפסקות (Gapless)", "Gapless Playback"), "", s.gaplessPlayback) { vm.updateSettings(s.copy(gaplessPlayback = it)) }
                        SettingsSwitchRow("Automix", str.t("מעברים חלקים בין שירים", "Smooth cross-track blends"), s.automixEnabled) { vm.updateSettings(s.copy(automixEnabled = it)) }
                        Text("Crossfade: ${s.crossfadeSeconds}s", color = SpotifyWhite, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        Slider(value = s.crossfadeSeconds.toFloat(), onValueChange = { vm.updateSettings(s.copy(crossfadeSeconds = it.toInt())) }, valueRange = 0f..12f, colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent()))
                        SettingsSwitchRow("Autoplay", str.t("ממשיך להשמיע שירים דומים בסיום התור", "Play similar songs when queue ends"), s.autoplayEnabled) { vm.updateSettings(s.copy(autoplayEnabled = it)) }
                        SettingsSwitchRow(str.t("שמע מונו (Mono)", "Mono Audio"), "", s.monoAudio) { vm.updateSettings(s.copy(monoAudio = it)) }
                        Text("${str.t("איזון שמאל / ימין", "L/R Balance")}: ${String.format("%.1f", s.audioBalance)}", color = SpotifyWhite, fontSize = 13.sp)
                        Slider(value = s.audioBalance, onValueChange = { vm.updateSettings(s.copy(audioBalance = it)) }, valueRange = -1f..1f, colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent()))
                        SettingsSwitchRow("Canvas", str.t("תנועה עדינה לעטיפה בזמן ניגון", "Subtle artwork motion"), s.canvasEnabled) { vm.updateSettings(s.copy(canvasEnabled = it)) }
                        SettingsSwitchRow(str.t("פתח קליפ אוטומטית ב-Wi-Fi", "Auto-Video on Wi-Fi"), "", s.autoVideoOnWifi) { vm.updateSettings(s.copy(autoVideoOnWifi = it)) }
                        SettingsSwitchRow(str.t("אודיו בלבד בפודקאסטים", "Audio-only Podcasts"), str.t("חוסם מעבר לווידאו בפרקי פודקאסט", "Disables video clip mode for podcasts"), s.audioOnlyPodcasts) { vm.updateSettings(s.copy(audioOnlyPodcasts = it)) }
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_audio_lab", anchorYMap, highlightedAnchorKey) {
                        AudioLabAndAutomationSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_stability", anchorYMap, highlightedAnchorKey) {
                        StabilityAndResilienceSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_video_clips", anchorYMap, highlightedAnchorKey) {
                        VideoClipsAndWeakSignalSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_track_trim", anchorYMap, highlightedAnchorKey) {
                        TrackIntroOutroTrimSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_bedtime_fade", anchorYMap, highlightedAnchorKey) {
                        BedtimeFadeOutSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_track_speed", anchorYMap, highlightedAnchorKey) {
                        PerTrackSpeedSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_gentle_wake", anchorYMap, highlightedAnchorKey) {
                        GentleWakeSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_repeat_counter", anchorYMap, highlightedAnchorKey) {
                        RepeatCounterSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_track_gain", anchorYMap, highlightedAnchorKey) {
                        PerTrackGainSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_long_resume", anchorYMap, highlightedAnchorKey) {
                        LongTrackResumeSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PLAYBACK_AUDIO:pb_official_clip", anchorYMap, highlightedAnchorKey) {
                        OfficialClipApiSettingsCard(state = state, vm = vm)
                    }
                }

                SettingsSection.EQUALIZER -> {
                    val presets = listOf(
                        "Flat" to listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
                        "Bass Boost" to listOf(7, 6, 4, 2, 0, 0, 0, 1, 2, 2),
                        "Vocal" to listOf(-2, -1, 0, 2, 4, 5, 4, 2, 0, -1),
                        "Pop" to listOf(2, 3, 2, 0, -1, 1, 3, 3, 2, 1),
                        "Rock" to listOf(5, 4, 2, 0, -1, 1, 3, 4, 5, 4),
                        "Electronic" to listOf(6, 5, 2, 0, -2, 0, 2, 4, 5, 6),
                        "Late Night" to listOf(3, 2, 0, -1, 0, 1, 1, 0, -2, -3)
                    )
                    val freqs = listOf("31Hz", "62Hz", "125Hz", "250Hz", "500Hz", "1kHz", "2kHz", "4kHz", "8kHz", "16kHz")

                    SettingsAnchorBox("EQUALIZER:eq_ai_enhance", anchorYMap, highlightedAnchorKey) {
                        AiMusicEnhanceSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("EQUALIZER:eq_ai_lab", anchorYMap, highlightedAnchorKey) {
                        AiSoundLabAdvancedSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("EQUALIZER:eq_boost_reverb", anchorYMap, highlightedAnchorKey) {
                        HardwareBoostAndReverbSettingsCard(state = state, vm = vm)
                    }

                    SettingsSectionCard(str.t("פרופיל מכשיר פעיל", "Active Device Mastering")) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(adaptiveAudioState.badge(isEn), color = lgAccent(), fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = { navigateTo(SettingsSection.PLAYBACK_AUDIO, LocalExtraSettingsPage.NONE, "pb_adaptive") }) {
                                Text(str.t("כוונן מכשיר", "Tune Device"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                        }
                    }
                    SettingsSectionCard(str.t("אקולייזר 10 ערוצים (מצטרף לפרופיל המכשיר)", "10-Band Equalizer (Layered on Device Profile)"), anchorFullKey = "EQUALIZER:eq_10band", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        SettingsSwitchRow(str.t("הפעל אקולייזר ידני", "Enable Manual Equalizer"), "", s.eqEnabled) { vm.updateSettings(s.copy(eqEnabled = it)) }
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(presets.indices.toList()) { idx ->
                                val (pName, pBands) = presets[idx]
                                FilterChip(
                                    selected = s.eqPresetIndex == idx,
                                    onClick = { vm.updateSettings(s.copy(eqEnabled = true, eqPresetIndex = idx, eqBands = pBands)) },
                                    label = { Text(pName, fontSize = 12.sp) }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        freqs.forEachIndexed { idx, label ->
                            val v = s.eqBands.getOrElse(idx) { 0 }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(label, color = SpotifySubtle, fontSize = 11.5.sp, modifier = Modifier.width(46.dp))
                                Slider(
                                    value = v.toFloat(),
                                    onValueChange = { nv ->
                                        val mutable = s.eqBands.toMutableList()
                                        while (mutable.size < 10) mutable.add(0)
                                        mutable[idx] = nv.toInt()
                                        vm.updateSettings(s.copy(eqEnabled = true, eqPresetIndex = -1, eqBands = mutable))
                                    },
                                    valueRange = -12f..12f,
                                    enabled = s.eqEnabled,
                                    colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent()),
                                    modifier = Modifier.weight(1f)
                                )
                                Text("${if (v > 0) "+" else ""}${v}dB", color = SpotifyWhite, fontSize = 11.sp, modifier = Modifier.width(38.dp))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { vm.updateSettings(s.copy(eqPresetIndex = 0, eqBands = List(10) { 0 })) },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(str.t("אפס אקולייזר (Flat)", "Reset Equalizer (Flat)"), color = SpotifyWhite, fontSize = 12.5.sp) }
                    }

                    SettingsAnchorBox("EQUALIZER:eq_custom_presets", anchorYMap, highlightedAnchorKey) {
                        CustomEqPresetsSettingsCard(state = state, vm = vm)
                    }
                }

                SettingsSection.UI_LANGUAGE -> {
                    SettingsAnchorBox("UI_LANGUAGE:ui_usability", anchorYMap, highlightedAnchorKey) {
                        UsabilityAndQuickToolsSettingsCard(state = state, vm = vm)
                    }

                    DailyPowerToolsSettingsCard(state = state, vm = vm)

                    SmartExtrasAndFoldersSettingsCard(state = state, vm = vm)

                    SettingsAnchorBox("UI_LANGUAGE:ui_turbo", anchorYMap, highlightedAnchorKey) {
                        LowEndDeviceTurboSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("UI_LANGUAGE:ui_smart_ux", anchorYMap, highlightedAnchorKey) {
                        SonifySmartUxSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("UI_LANGUAGE:ui_workout_commute", anchorYMap, highlightedAnchorKey) {
                        WorkoutCommuteSettingsCard(
                            state = state,
                            vm = vm,
                            onOpenQuickDeck = { mode -> quickDeckLaunchMode = mode },
                            onOpenAutomix = { showAutomixStudioSheet = true }
                        )
                    }

                    SettingsAnchorBox("UI_LANGUAGE:ui_np_checklist", anchorYMap, highlightedAnchorKey) {
                        NowPlayingVisibilityChecklistCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("UI_LANGUAGE:ui_holiday_splash", anchorYMap, highlightedAnchorKey) {
                        JewishHolidaySplashSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("UI_LANGUAGE:ui_device_adapt", anchorYMap, highlightedAnchorKey) {
                        DeviceInterfaceAdaptationSettingsCard(state = state, vm = vm)
                    }

                    SettingsSectionCard(str.t("שפה", "Language"), anchorFullKey = "UI_LANGUAGE:ui_language", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            AppLanguage.entries.forEach { lang ->
                                FilterChip(selected = s.language == lang, onClick = { vm.updateSettings(s.copy(language = lang)) }, label = { Text(lang.label) })
                            }
                        }
                    }

                    SettingsSectionCard(str.t("סגנון תמונות פלייליסטים (קלאסי / מודרני / חיתוך)", "Playlist Cover Style (Classic / Modern / Cutout)"), anchorFullKey = "UI_LANGUAGE:ui_cover_style", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        PlaylistCoverStyleMode.entries.forEach { mode ->
                            val selected = s.playlistCoverStyle == mode
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) lgHighlightTint() else lgCardBg())
                                    .clickable {
                                        vm.updateSettings(
                                            s.copy(
                                                playlistCoverStyle = mode,
                                                aiUniqueCovers = mode != PlaylistCoverStyleMode.ORIGINAL_ART
                                            )
                                        )
                                    }
                                    .padding(horizontal = 10.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = {
                                        vm.updateSettings(
                                            s.copy(
                                                playlistCoverStyle = mode,
                                                aiUniqueCovers = mode != PlaylistCoverStyleMode.ORIGINAL_ART
                                            )
                                        )
                                    },
                                    colors = RadioButtonDefaults.colors(selectedColor = lgAccent())
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mode.label(isEn), color = if (selected) lgAccent() else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                                    Text(mode.sub(isEn), color = SpotifySubtle, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                    }

                    HomeFeedCacheSettingsCard(state = state, vm = vm)

                    LiveTopPillAndHomeFeedCard(
                        state = state,
                        vm = vm,
                        anchorFullKey = "UI_LANGUAGE:ui_top_pill",
                        anchorYMap = anchorYMap,
                        highlightedAnchorKey = highlightedAnchorKey,
                        onOpenAmbientSoundscapes = { showAmbientSoundscapesSheet = true }
                    )
                }

                SettingsSection.PRIVACY_TASTE -> {
                    SettingsAnchorBox("PRIVACY_TASTE:pr_taste_ai", anchorYMap, highlightedAnchorKey) {
                        PersonalTasteAiSettingsCard(state = state, vm = vm)
                    }

                    SettingsSectionCard(str.t("פרטיות ותוכן", "Privacy & Content"), anchorFullKey = "PRIVACY_TASTE:pr_privacy", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        SettingsSwitchRow(str.t("אפשר תוכן בוטה (Explicit)", "Allow Explicit Content"), "", s.allowExplicit) { vm.updateSettings(s.copy(allowExplicit = it)) }
                        val spPrivPrefs by SpotifyPremiumExtrasStore.prefs.collectAsState()
                        SettingsSwitchRow(str.t("סשן פרטי", "Private Session"), str.t("לא שומר היסטוריה וסטטיסטיקות ולא משפיע על הטעם", "Pauses history, stats & taste recommendations"), s.privateSession) { vm.updateSettings(s.copy(privateSession = it)) }
                        SettingsSwitchRow(str.t("כיבוי אוטומטי לסשן פרטי אחרי 6 שעות", "Auto-Disable Private Session after 6h"), str.t("מחזיר המלצות והיסטוריה אוטומטית אחרי 6 שעות", "Automatically ends Private Session after 6 hours"), spPrivPrefs.privateSessionAutoDisable6h) { on ->
                            SpotifyPremiumExtrasStore.update(context) { it.copy(privateSessionAutoDisable6h = on) }
                        }
                        SettingsSwitchRow(str.t("שתף פעילות האזנה", "Share Listening Activity"), str.t("מציג לחברים בצ'אט וב-Jam מה מתנגן אצלך כרגע", "Shares your currently playing song with Jam & Chat friends"), s.shareListeningActivity) { vm.updateSettings(s.copy(shareListeningActivity = it)) }
                        SettingsSwitchRow(str.t("הצג אמנים שהושמעו לאחרונה", "Show Recently Played Artists"), "", s.showRecentlyPlayedArtists) { vm.updateSettings(s.copy(showRecentlyPlayedArtists = it)) }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(onClick = { vm.clearRecentHistory() }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) {
                                Text(str.t("נקה היסטוריה", "Clear History"), color = SpotifyWhite, fontSize = 12.sp)
                            }
                            OutlinedButton(onClick = { vm.clearAllHiddenTracks() }, shape = RoundedCornerShape(50), modifier = Modifier.weight(1f)) {
                                Text("${str.t("שחזר מוסתרים", "Unhide All")} (${state.hiddenTrackIds.size})", color = SpotifyWhite, fontSize = 12.sp)
                            }
                        }
                        if (state.snoozedTracks.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { vm.clearAllSnoozedTracks() },
                                shape = RoundedCornerShape(50),
                                border = BorderStroke(1.dp, lgAccent()),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Snooze, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("${str.t("שחזר שירים מושהים ל-30 יום", "Unsnooze All Tracks")} (${state.snoozedTracks.size})", color = SpotifyWhite, fontSize = 12.sp)
                            }
                        }
                    }
                    SettingsAnchorBox("PRIVACY_TASTE:pr_version_shield", anchorYMap, highlightedAnchorKey) {
                        VersionSkipShieldSettingsCard(state = state, vm = vm)
                    }

                    SettingsAnchorBox("PRIVACY_TASTE:pr_playback_guards", anchorYMap, highlightedAnchorKey) {
                        PlaybackGuardsSettingsCard(state = state, vm = vm)
                    }
                    BlockedArtistsSettingsCard(str = str, vm = vm)
                    if (state.excludedArtistsFromTaste.isNotEmpty()) {
                        SettingsSectionCard(str.t("אמנים מוחרגים מהמלצות", "Excluded Artists")) {
                            state.excludedArtistsFromTaste.forEach { art ->
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text(art, color = SpotifyWhite, fontSize = 14.sp)
                                    TextButton(onClick = { vm.toggleExcludeArtistFromTaste(art) }) { Text(str.t("החזר", "Restore"), color = lgAccent()) }
                                }
                            }
                        }
                    }
                }

                SettingsSection.JAM_SOCIAL -> {
                    SettingsSectionCard(str.t("פרופיל Jam וצ'אט ללא ענן", "Cloudless Jam & Chat Profile"), anchorFullKey = "JAM_SOCIAL:jam_profile", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        OutlinedTextField(
                            value = s.jamUserDisplayName,
                            onValueChange = { vm.updateSettings(s.copy(jamUserDisplayName = it)) },
                            label = { Text(str.t("שם תצוגה בחדרים וצ'אט", "Your Display Name")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        SettingsSwitchRow(str.t("סנכרון חי בחדרי Jam", "Live Real-Time Jam Sync"), str.t("ללא חשבון ענן — דרך שרת Relay", "Zero accounts — via lightweight relay"), s.jamLiveSyncEnabled) { vm.updateSettings(s.copy(jamLiveSyncEnabled = it)) }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = s.jamSyncServerUrl,
                            onValueChange = { vm.updateSettings(s.copy(jamSyncServerUrl = it.trim())) },
                            label = { Text(str.t("שרת Relay (ברירת מחדל: https://ntfy.sh)", "Relay Server URL")) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Text("${str.t("סבילות סנכרון זמן:", "Timeline drift tolerance:")} ${s.jamSyncToleranceSec}s", color = SpotifySubtle, fontSize = 12.sp)
                        Slider(value = s.jamSyncToleranceSec.toFloat(), onValueChange = { vm.updateSettings(s.copy(jamSyncToleranceSec = it.toInt())) }, valueRange = 1f..8f, colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent()))
                    }

                    SettingsSectionCard(str.t("פתיחת קישורי שיתוף אוטומטית באפליקציה", "Open Shared Links Directly in OmniBeat"), anchorFullKey = "JAM_SOCIAL:jam_links", anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        Text(
                            str.t(
                                "קישורי שיתוף חדשים משתמשים בפורמט sonify:// שנפתח מיד באפליקציה. ניתן גם לאשר פתיחה אוטומטית של קישורי YouTube Music בהגדרות המכשיר:",
                                "Share links use direct sonify:// deep links that open straight into Sonify. You can also enable automatic YouTube link handling in Android settings:"
                            ),
                            color = SpotifySubtle,
                            fontSize = 12.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                val pkgUri = Uri.parse("package:${context.packageName}")
                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, pkgUri)
                                } else {
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                                }
                                runCatching { context.startActivity(intent) }.onFailure {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)) }
                                }
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, lgAccent()),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Link, null, tint = lgAccent(), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("הגדר פתיחת קישורים כברירת מחדל", "Configure Open-by-Default Links"), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
                }
            }
        }
        }

        // Pinned bottom finish/navigation bar for Features / Audio / EQ menus (never get stuck!)
        val isFeaturesOrAudio = extraPage == LocalExtraSettingsPage.FEATURES || state.settingsSection == SettingsSection.PLAYBACK_AUDIO
        if (isFeaturesOrAudio || state.settingsSection == SettingsSection.EQUALIZER) {
            Surface(
                color = if (lgRuntime.isActive) liquidGlassSheetContainerColor(lgRuntime) else lgSurfaceBg(),
                tonalElevation = if (lgRuntime.isActive) 0.dp else 6.dp,
                modifier = Modifier.fillMaxWidth().then(if (lgRuntime.isActive) Modifier.liquidGlassTopBevel(20.dp) else Modifier)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = lgCardBg())
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                vm.notifyStatus(str.t("ההגדרות נשמרו", "Settings saved"))
                                extraPage = LocalExtraSettingsPage.NONE
                                vm.setSettingsSection(SettingsSection.ROOT)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = uiAccent, contentColor = onUiAccent),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.weight(1.15f).height(44.dp)
                        ) {
                            Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (isFeaturesOrAudio) deviceAudioSpec.finishButtonLabel
                                else str.t("סיום וחזרה להגדרות", "Done • Back to Settings"),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                if (isFeaturesOrAudio) {
                                    navigateTo(SettingsSection.EQUALIZER)
                                } else {
                                    navigateTo(SettingsSection.PLAYBACK_AUDIO)
                                }
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, uiAccent.copy(alpha = 0.55f)),
                            modifier = Modifier.weight(0.85f).height(44.dp)
                        ) {
                            Icon(
                                if (isFeaturesOrAudio) Icons.Rounded.AutoAwesome else deviceAudioSpec.icon,
                                null,
                                tint = uiAccent,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                if (isFeaturesOrAudio) str.t("שיפור השיר", "AI Sound")
                                else deviceAudioSpec.deviceShortName,
                                color = SpotifyWhite,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp,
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

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = lgSurfaceBg(),
            title = { Text(str.t("איפוס הגדרות", "Reset Settings?"), color = SpotifyWhite) },
            text = { Text(str.t("יאפס את כל ההגדרות והפיצ'רים באפליקציה לברירת המחדל (הפלייליסטים, השירים שאהבת, ההורדות, ההיסטוריה ומפתח ה-API יישמרו במלואם).", "Resets ALL app settings & features to factory defaults (playlists, liked songs, downloads, history & API key are fully preserved)."), color = SpotifySubtle) },
            confirmButton = {
                TextButton(onClick = {
                    VerifiedStreamingServersStore.resetDefaults(context)
                    vm.resetSettingsToDefaults()
                    showResetConfirm = false
                }) {
                    Text(str.t("אפס", "Reset"), color = lgAccent(), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text(str.cancel, color = SpotifySubtle) } }
        )
    }

    if (showReceiptStreakSheet) {
        ListeningStreakAndReceiptSheet(
            state = state,
            vm = vm,
            onDismiss = { showReceiptStreakSheet = false }
        )
    }

    if (showAmbientSoundscapesSheet) {
        AmbientSoundscapesSheet(
            str = str,
            isOfflineMode = s.offlineMode,
            onDismiss = { showAmbientSoundscapesSheet = false }
        )
    }

    if (showAutomixStudioSheet) {
        AutomixTransitionStudioSheet(
            state = state,
            vm = vm,
            onDismiss = { showAutomixStudioSheet = false }
        )
    }

    if (showListeningCardSheet) {
        ListeningSummaryCardSheet(
            state = state,
            vm = vm,
            onDismiss = { showListeningCardSheet = false }
        )
    }

    if (showSoundCapsuleSheet) {
        SoundCapsuleAndTimeCapsuleSheet(
            state = state,
            vm = vm,
            onDismiss = { showSoundCapsuleSheet = false }
        )
    }

    if (showNicheMixesSheet) {
        NicheMixesStudioSheet(
            state = state,
            vm = vm,
            onDismiss = { showNicheMixesSheet = false }
        )
    }

    if (showPlaylistBottleSheet) {
        PlaylistInABottleSheet(
            state = state,
            vm = vm,
            onDismiss = { showPlaylistBottleSheet = false }
        )
    }

    if (showOnlyYouSheet) {
        OnlyYouPersonalitySheet(
            state = state,
            vm = vm,
            onDismiss = { showOnlyYouSheet = false }
        )
    }

    if (showEatPlaylistFromSettings) {
        val gamePool = (state.likedTracks + state.recentTracks + state.trendingSongs)
            .filterNot { it.isPodcastOrAudiobook }
            .distinctBy { it.id }
            .take(30)
        EatThisPlaylistGameDialog(
            playlistName = str.t("האוסף שלך", "Your Favorites"),
            tracks = gamePool,
            vm = vm,
            isEn = isEn,
            onDismiss = { showEatPlaylistFromSettings = false }
        )
    }

    if (showBookmarksHubSheet) {
        MomentBookmarksHubSheet(
            state = state,
            vm = vm,
            onDismiss = { showBookmarksHubSheet = false }
        )
    }

    if (showFreeTextImporterSheet) {
        FreeTextPlaylistImporterSheet(
            state = state,
            vm = vm,
            onDismiss = { showFreeTextImporterSheet = false }
        )
    }

    if (showSmartRuleBuilderSheet) {
        SmartRulePlaylistBuilderSheet(
            state = state,
            vm = vm,
            onDismiss = { showSmartRuleBuilderSheet = false }
        )
    }

    if (showSavedQueuesSheet) {
        SavedQueueSnapshotsSheet(
            state = state,
            vm = vm,
            onDismiss = { showSavedQueuesSheet = false }
        )
    }

    if (showPlaylistSplitterSheet) {
        PlaylistSplitterAndExportSheet(
            state = state,
            vm = vm,
            onDismiss = { showPlaylistSplitterSheet = false }
        )
    }

    if (showTripPlannerSheet) {
        ExactDurationTripPlannerSheet(
            state = state,
            vm = vm,
            onDismiss = { showTripPlannerSheet = false }
        )
    }

    if (showTrackTagsSheet) {
        PersonalTrackTagsSheet(
            state = state,
            vm = vm,
            onDismiss = { showTrackTagsSheet = false }
        )
    }

    if (showPlaylistLocatorSheet) {
        CrossPlaylistLocatorAndCompareSheet(
            state = state,
            vm = vm,
            onDismiss = { showPlaylistLocatorSheet = false }
        )
    }

    if (showListenLaterSheet) {
        ListenLaterInboxSheet(
            state = state,
            vm = vm,
            onDismiss = { showListenLaterSheet = false }
        )
    }

    if (showPlaylistSorterSheet) {
        PlaylistSorterAndStatsSheet(
            state = state,
            vm = vm,
            onDismiss = { showPlaylistSorterSheet = false }
        )
    }

    quickDeckLaunchMode?.let { launchMode ->
        WorkoutCommuteQuickDeckDialog(
            state = state,
            vm = vm,
            initialMode = launchMode,
            onDismiss = { quickDeckLaunchMode = null }
        )
    }
}

@Composable
private fun VerifiedLosslessServersSettingsCard(
    state: UiState,
    vm: AppViewModel,
    anchorFullKey: String,
    anchorYMap: MutableMap<String, Int>,
    highlightedAnchorKey: String?
) {
    val context = LocalContext.current
    val str = state.strings
    val s = state.settings
    val prefs by VerifiedStreamingServersStore.prefs.collectAsState()
    LaunchedEffect(Unit) { VerifiedStreamingServersStore.ensureLoaded(context) }

    var liveStatus by remember { mutableStateOf(vm.repo.getLosslessServersStatus()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var customServerInput by remember(prefs.customLosslessServerUrl) { mutableStateOf(prefs.customLosslessServerUrl) }

    val isLiveNow = prefs.enableLosslessServers && !s.dataSaver && !prefs.youtubeStreamOnly

    SettingsSectionCard(
        title = str.t("שרתי הזרמה באיכות Lossless (FLAC 16/24-bit)", "Lossless FLAC Streaming Servers (16/24-bit)"),
        anchorFullKey = anchorFullKey,
        anchorYMap = anchorYMap,
        highlightedKey = highlightedAnchorKey
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (isLiveNow) lgHighlightTint() else lgCardBg())
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    if (isLiveNow) Icons.Rounded.CheckCircle else Icons.Rounded.Album,
                    null,
                    tint = if (isLiveNow) lgAccent() else SpotifySubtle,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        s.dataSaver -> str.t("מושהה (חיסכון בנתונים פעיל)", "Paused (Data Saver ON)")
                        prefs.youtubeStreamOnly -> str.t("מושהה (מצב YouTube Stream בלבד פעיל)", "Paused (YouTube Stream Only is ON)")
                        isLiveNow && prefs.preferHiRes24BitLossless -> str.t("פעיל • FLAC 24-bit Hi-Res / 16-bit Lossless", "Active • FLAC 24-bit Hi-Res / 16-bit Lossless")
                        isLiveNow -> str.t("פעיל • FLAC 16-bit CD Lossless (+ גיבוי 320kbps)", "Active • FLAC 16-bit CD Lossless (+ 320kbps fallback)")
                        else -> str.t("כבוי — הפעל להזרמה והורדה באיכות FLAC ללא דחיסה", "Off — enable for uncompressed FLAC streaming & downloads")
                    },
                    color = if (isLiveNow) SpotifyWhite else SpotifySubtle,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val pills = buildList {
                add("HiFi-API: ${liveStatus.hifiApiCount}")
                add("Qobuz Proxy: ${liveStatus.qobuzProxyCount}")
                add("Archive FLAC")
                if (liveStatus.hasCustomServer) add(str.t("שרת אישי ✓", "Custom ✓"))
                if (liveStatus.cooledDownCount > 0) {
                    add(str.t("בהשהיה: ${liveStatus.cooledDownCount}", "Cooldown: ${liveStatus.cooledDownCount}"))
                }
            }
            items(pills) { txt ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(lgCardBg())
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(txt, color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (prefs.youtubeStreamOnly && !s.dataSaver) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    VerifiedStreamingServersStore.update(context) {
                        it.copy(enableLosslessServers = true, youtubeStreamOnly = false)
                    }
                    vm.clearStreamingCachesOnly()
                    if (state.currentTrack != null && state.currentTrack.source == StreamSource.YOUTUBE && !s.offlineMode && state.currentTrack.id !in state.offlineTrackIds) {
                        vm.forceReloadCurrentStreamAtPosition(silent = true)
                    }
                    vm.notifyStatus(str.t("מצב YouTube Stream בלבד כובה ושרתי Lossless FLAC הופעלו!", "Switched from YouTube Stream Only to Lossless FLAC servers!"))
                },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.75f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Album, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(str.t("כבה YouTube Stream בלבד והפעל Lossless FLAC", "Switch Off YouTube Stream Only & Enable Lossless"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
            }
        }

        Spacer(Modifier.height(6.dp))
        SettingsSwitchRow(
            title = str.t("הפעל שרתי הזרמה באיכות Lossless (FLAC)", "Enable Lossless FLAC Streaming Servers"),
            subtitle = str.t(
                "מחפש ומנגן קובצי FLAC מקוריים ללא אובדן דחיסה (עדיפות #1 לפני 320kbps ו-YouTube, עם מנגנון באפר מוגדל למניעת קטיעות)",
                "Streams true lossless FLAC audio (#1 priority before 320kbps & YouTube, with anti-stall buffer protection)"
            ),
            checked = prefs.enableLosslessServers
        ) { on ->
            VerifiedStreamingServersStore.update(context) {
                it.copy(
                    enableLosslessServers = on,
                    youtubeStreamOnly = if (on) false else it.youtubeStreamOnly
                )
            }
            vm.clearStreamingCachesOnly()
            if (state.currentTrack != null && state.currentTrack.source == StreamSource.YOUTUBE && !s.offlineMode && state.currentTrack.id !in state.offlineTrackIds) {
                vm.forceReloadCurrentStreamAtPosition(silent = true)
            }
            vm.notifyStatus(
                if (on) str.t("שרתי Lossless FLAC הופעלו (YouTube Stream בלבד כובה)", "Lossless FLAC servers enabled")
                else str.t("שרתי Lossless FLAC כובו", "Lossless FLAC servers disabled")
            )
        }

        AnimatedVisibility(visible = prefs.enableLosslessServers) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 4.dp))
                SettingsSwitchRow(
                    title = str.t("העדף Hi-Res 24-bit (עד 192kHz) כשזמין", "Prefer Hi-Res 24-bit (up to 192kHz) When Available"),
                    subtitle = str.t(
                        "כבוי = 16-bit/44.1kHz CD FLAC (מהיר ויציב יותר) • דלוק = מנסה 24-bit Hi-Res תחילה",
                        "Off = 16-bit/44.1kHz CD FLAC (faster & smoother) • On = tries 24-bit Hi-Res first"
                    ),
                    checked = prefs.preferHiRes24BitLossless
                ) { on ->
                    VerifiedStreamingServersStore.update(context) { it.copy(preferHiRes24BitLossless = on) }
                    vm.clearStreamingCachesOnly()
                }
                SettingsSwitchRow(
                    title = str.t("Lossless ב-Wi-Fi בלבד (מגן על חבילת הסלולר)", "Lossless on Wi-Fi Only (Saves Cellular Data)"),
                    subtitle = str.t(
                        "קבצי FLAC שוקלים ~20–45MB לשיר • בסלולר יורד אוטומטית ל-320kbps/רגיל כשדלוק",
                        "FLAC tracks are ~20–45MB/song • automatically falls back to 320kbps on cellular when ON"
                    ),
                    checked = prefs.losslessWifiOnly
                ) { on ->
                    VerifiedStreamingServersStore.update(context) { it.copy(losslessWifiOnly = on) }
                }

                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 4.dp))
                SettingsSwitchRow(
                    title = str.t("שרתי HiFi-API (Tidal 16/24-bit FLAC)", "HiFi-API Servers (Tidal 16/24-bit FLAC)"),
                    subtitle = str.t(
                        "רשת שרתי HiFi קוד-פתוח עם מעקב זמינות אוטומטי והתאמת שיר קשיחה",
                        "Open-source HiFi-API mirror mesh with live uptime discovery & strict track matching"
                    ),
                    checked = prefs.enableHiFiApiLossless
                ) { on ->
                    VerifiedStreamingServersStore.update(context) { it.copy(enableHiFiApiLossless = on) }
                }
                SettingsSwitchRow(
                    title = str.t("שרתי Qobuz Lossless Proxy (FLAC)", "Qobuz Lossless Proxy Servers (FLAC)"),
                    subtitle = str.t(
                        "פרוקסי Qobuz בקוד פתוח להזרמת FLAC 16-bit ו-24-bit",
                        "Open-source Qobuz proxy mirrors for 16-bit & 24-bit FLAC streaming"
                    ),
                    checked = prefs.enableQobuzProxyLossless
                ) { on ->
                    VerifiedStreamingServersStore.update(context) { it.copy(enableQobuzProxyLossless = on) }
                }
                SettingsSwitchRow(
                    title = str.t("Internet Archive Official FLAC (archive.org)", "Internet Archive Official FLAC (archive.org)"),
                    subtitle = str.t(
                        "מאגר האודיו הציבורי הרשמי לקובצי FLAC מאומתים",
                        "Official public audio archive strictly filtered to verified .flac files"
                    ),
                    checked = prefs.enableArchiveFlacLossless
                ) { on ->
                    VerifiedStreamingServersStore.update(context) { it.copy(enableArchiveFlacLossless = on) }
                }

                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 6.dp))
                Text(
                    str.t("זמן המתנה מרבי לשרתי Lossless לפני נפילה ל-320kbps:", "Max Lossless Wait Before 320kbps Fallback:"),
                    color = SpotifyWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(5.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            3500 to str.t("3.5 ש׳ (מהיר)", "3.5s (Fast)"),
                            5500 to str.t("5.5 ש׳ (מומלץ)", "5.5s (Best)"),
                            8000 to str.t("8.0 ש׳ (סבלני)", "8.0s (Patient)")
                        )
                    ) { (ms, lbl) ->
                        FilterChip(
                            selected = prefs.timeoutLosslessMs == ms,
                            onClick = { VerifiedStreamingServersStore.update(context) { it.copy(timeoutLosslessMs = ms) } },
                            label = { Text(lbl, fontSize = 11.5.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = customServerInput,
                    onValueChange = { nv ->
                        customServerInput = nv
                        VerifiedStreamingServersStore.update(context) { it.copy(customLosslessServerUrl = nv.trim().trimEnd('/')) }
                    },
                    label = { Text(str.t("כתובת שרת Lossless אישי (אופציונלי • HTTPS)", "Custom Lossless HiFi-API URL (Optional • HTTPS)"), fontSize = 12.sp) },
                    placeholder = { Text("https://your-hifi-api.example.com", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (!isRefreshing) {
                                isRefreshing = true
                                vm.repo.forceRefreshLosslessServersNow { updated ->
                                    liveStatus = updated
                                    isRefreshing = false
                                    vm.notifyStatus(
                                        str.t(
                                            "רשימת שרתי Lossless רועננה: ${updated.hifiApiCount} HiFi-API • ${updated.qobuzProxyCount} Qobuz",
                                            "Lossless servers refreshed: ${updated.hifiApiCount} HiFi-API • ${updated.qobuzProxyCount} Qobuz"
                                        )
                                    )
                                }
                            }
                        },
                        enabled = !isRefreshing && !s.offlineMode,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.7f)),
                        modifier = Modifier.weight(1.25f)
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("מרענן שרתים...", "Refreshing..."), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Rounded.Refresh, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("רענן שרתי Lossless", "Refresh Lossless"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            vm.repo.clearBackupServerCooldowns()
                            liveStatus = vm.repo.getLosslessServersStatus()
                            vm.notifyStatus(str.t("השהיות שרתי Lossless אופסו", "Lossless server health reset"))
                        },
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(1.dp, lgCardBg()),
                        modifier = Modifier.weight(0.85f)
                    ) {
                        Text(str.t("אפס השהיות", "Reset Health"), color = SpotifyWhite, fontSize = 11.5.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun Verified320KbpsServersSettingsCard(
    state: UiState,
    vm: AppViewModel,
    anchorFullKey: String,
    anchorYMap: MutableMap<String, Int>,
    highlightedAnchorKey: String?
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val s = state.settings
    val prefs by VerifiedStreamingServersStore.prefs.collectAsState()
    LaunchedEffect(Unit) { VerifiedStreamingServersStore.ensureLoaded(context) }

    val quals = remember(s.streamSource) { s.streamSource.supportedQualities() }
    val top320Quality = remember(quals) {
        quals.lastOrNull { it == AudioQuality.VERY_HIGH || it == AudioQuality.LOSSLESS || it.kbps >= 256 }
    }
    val wifi320 = s.wifiQuality == AudioQuality.VERY_HIGH || s.wifiQuality == AudioQuality.LOSSLESS || s.wifiQuality.kbps >= 256
    val cell320 = s.cellularQuality == AudioQuality.VERY_HIGH || s.cellularQuality == AudioQuality.LOSSLESS || s.cellularQuality.kbps >= 256
    val dl320 = s.downloadQuality == AudioQuality.VERY_HIGH || s.downloadQuality == AudioQuality.LOSSLESS || s.downloadQuality.kbps >= 256
    val any320Selected = wifi320 || cell320 || dl320
    val isLiveNow = prefs.enable320KbpsServers && any320Selected && !s.dataSaver && !prefs.youtubeStreamOnly

    SettingsSectionCard(
        title = str.t("שרתי הזרמה מאומתים באיכות 320kbps", "Verified 320kbps Streaming Servers"),
        anchorFullKey = anchorFullKey,
        anchorYMap = anchorYMap,
        highlightedKey = highlightedAnchorKey
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(if (isLiveNow) lgHighlightTint() else lgCardBg())
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    if (isLiveNow) Icons.Rounded.CheckCircle else Icons.Rounded.HighQuality,
                    null,
                    tint = if (isLiveNow) lgAccent() else SpotifySubtle,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        s.dataSaver -> str.t("מושהה (חיסכון בנתונים פעיל)", "Paused (Data Saver ON)")
                        prefs.youtubeStreamOnly -> str.t("מושהה (מצב YouTube Stream בלבד פעיל)", "Paused (YouTube Stream Only is ON)")
                        !prefs.enable320KbpsServers -> str.t("כבוי ידנית", "Manually Disabled")
                        isLiveNow -> str.t("מוכן ופעיל ל-320kbps (HTTPS מאומת)", "Active for 320kbps (Verified HTTPS)")
                        else -> str.t("בהמתנה — יופעל אוטומטית כשתבחר 320kbps", "Standby — activates when 320kbps is picked")
                    },
                    color = if (isLiveNow) SpotifyWhite else SpotifySubtle,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
        }

        if (!any320Selected && top320Quality != null && !s.dataSaver) {
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    vm.updateSettings(s.copy(wifiQuality = top320Quality, downloadQuality = top320Quality))
                    VerifiedStreamingServersStore.update(context) { it.copy(enable320KbpsServers = true, youtubeStreamOnly = false) }
                    vm.notifyStatus(
                        str.t(
                            "איכות 320kbps הופעלה ל-Wi-Fi ולהורדות (שרתי JioSaavn / Audius / Cobalt פעילים)",
                            "320kbps enabled for Wi-Fi & Downloads (JioSaavn / Audius / Cobalt active)"
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                shape = RoundedCornerShape(50),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.HighQuality, null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    str.t("הפעל איכות 320kbps ל-Wi-Fi ולהורדות", "Enable 320kbps for Wi-Fi & Downloads"),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.5.sp
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        SettingsSwitchRow(
            title = str.t("הפעל שרתי 320kbps כשנבחרה איכות 320", "Use Verified 320kbps Servers When 320kbps Is Selected"),
            subtitle = str.t(
                "פונה לשרתים מאומתים בלבד עם התאמה קשיחה של שם שיר, אמן ומשך (±${prefs.durationTolerance320Sec} שניות) וחסימת קאברים/רמיקסים",
                "Races verified non-malicious 320kbps servers with strict title/artist/duration (±${prefs.durationTolerance320Sec}s) matching"
            ),
            checked = prefs.enable320KbpsServers
        ) { on ->
            VerifiedStreamingServersStore.update(context) { it.copy(enable320KbpsServers = on) }
        }

        AnimatedVisibility(visible = prefs.enable320KbpsServers) {
            Column(modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 4.dp))
                SettingsSwitchRow(
                    title = str.t("JioSaavn רשמי + מראת קוד פתוח (320kbps AAC)", "JioSaavn Official + FOSS Mirror (320kbps AAC)"),
                    subtitle = str.t(
                        "אימות דומיין קשיח לשרת הרשמי aac.saavncdn.com בלבד",
                        "Strict HTTPS whitelist to official aac.saavncdn.com CDN only"
                    ),
                    checked = prefs.enableJioSaavn320
                ) { on ->
                    VerifiedStreamingServersStore.update(context) { it.copy(enableJioSaavn320 = on) }
                }
                SettingsSwitchRow(
                    title = str.t("Audius Open Audio Protocol (עד 320kbps MP3)", "Audius Open Audio Protocol (up to 320kbps MP3)"),
                    subtitle = str.t(
                        "רשת הזרמת מוזיקה פתוחה ומבוזרת (api.audius.co)",
                        "Open-source decentralized audio streaming protocol (api.audius.co)"
                    ),
                    checked = prefs.enableAudius320
                ) { on ->
                    VerifiedStreamingServersStore.update(context) { it.copy(enableAudius320 = on) }
                }
                SettingsSwitchRow(
                    title = str.t("Cobalt 320kbps (audioBitrate=320)", "Cobalt 320kbps (audioBitrate=320)"),
                    subtitle = str.t(
                        "מבקש ביטרייט 320kbps בשרתי Cobalt המאומתים + תעדוף Opus/AAC גבוה ב-YouTube",
                        "Requests 320kbps on verified Cobalt mirrors + prioritizes high-bitrate Opus/AAC on YouTube"
                    ),
                    checked = prefs.enableCobalt320
                ) { on ->
                    VerifiedStreamingServersStore.update(context) { it.copy(enableCobalt320 = on) }
                }

                HorizontalDivider(color = lgCardBg(), modifier = Modifier.padding(vertical = 6.dp))
                Text(
                    str.t("זמן המתנה מרבי לשרתי 320kbps לפני נפילה ליוטיוב:", "Max 320kbps Server Wait Before YouTube Fallback:"),
                    color = SpotifyWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(5.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            2500 to str.t("2.5 ש׳ (מהיר)", "2.5s (Fast)"),
                            4500 to str.t("4.5 ש׳ (מומלץ)", "4.5s (Best)"),
                            6500 to str.t("6.5 ש׳ (סבלני)", "6.5s (Patient)")
                        )
                    ) { (ms, lbl) ->
                        FilterChip(
                            selected = prefs.timeout320Ms == ms,
                            onClick = { VerifiedStreamingServersStore.update(context) { it.copy(timeout320Ms = ms) } },
                            label = { Text(lbl, fontSize = 11.5.sp) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    str.t("סטייה מותרת באורך שיר בהתאמת 320kbps:", "Allowed Song Duration Difference for 320kbps Match:"),
                    color = SpotifyWhite,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(5.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            15 to str.t("±15 ש׳ (מחמיר)", "±15s (Strict)"),
                            28 to str.t("±28 ש׳ (מאוזן)", "±28s (Balanced)"),
                            45 to str.t("±45 ש׳ (גמיש)", "±45s (Flexible)")
                        )
                    ) { (sec, lbl) ->
                        FilterChip(
                            selected = prefs.durationTolerance320Sec == sec,
                            onClick = { VerifiedStreamingServersStore.update(context) { it.copy(durationTolerance320Sec = sec) } },
                            label = { Text(lbl, fontSize = 11.5.sp) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VerifiedBackupServersSettingsCard(
    state: UiState,
    vm: AppViewModel,
    anchorFullKey: String,
    anchorYMap: MutableMap<String, Int>,
    highlightedAnchorKey: String?
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val prefs by VerifiedStreamingServersStore.prefs.collectAsState()
    LaunchedEffect(Unit) { VerifiedStreamingServersStore.ensureLoaded(context) }

    var liveStatus by remember { mutableStateOf(vm.repo.getBackupServersStatus()) }
    var isRefreshing by remember { mutableStateOf(false) }

    val totalMirrors = liveStatus.pipedCount + liveStatus.invidiousCount + liveStatus.cobaltCount

    SettingsSectionCard(
        title = str.t("רשת שרתי גיבוי מאומתים (ללא שרתים זדוניים)", "Verified Backup Streaming Network (Non-Malicious)"),
        anchorFullKey = anchorFullKey,
        anchorYMap = anchorYMap,
        highlightedKey = highlightedAnchorKey
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val pills = buildList {
                add("Piped: ${liveStatus.pipedCount}")
                add("Invidious: ${liveStatus.invidiousCount}")
                add("Cobalt: ${liveStatus.cobaltCount}")
                add("Audius + Archive.org")
                if (liveStatus.cooledDownCount > 0) {
                    add(str.t("בהשהיה: ${liveStatus.cooledDownCount}", "Cooldown: ${liveStatus.cooledDownCount}"))
                }
            }
            items(pills) { txt ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(lgCardBg())
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(txt, color = SpotifyWhite, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = str.t(
                "סה״כ $totalMirrors שרתי גיבוי HTTPS פעילים + סינון אבטחה אוטומטי (חוסם HTTP, כתובות IP, .onion ודומיינים חשודים).",
                "Total $totalMirrors vetted HTTPS backup mirrors + automatic security filter (blocks HTTP, raw IPs, .onion & suspicious TLDs)."
            ),
            color = SpotifySubtle,
            fontSize = 11.5.sp,
            lineHeight = 16.sp
        )

        Spacer(Modifier.height(6.dp))
        SettingsSwitchRow(
            title = str.t("מרוץ שרתי גיבוי מקבילי (Piped / Invidious / Cobalt)", "Parallel Backup Proxy Race (Piped / Invidious / Cobalt)"),
            subtitle = str.t(
                "בודק 9 שרתים במקביל (4 Piped + 3 Invidious + 2 Cobalt) ומבטל את השאר ברגע שמנצח מאומת",
                "Races 9 mirrors in parallel (4 Piped + 3 Invidious + 2 Cobalt) and cancels losers immediately"
            ),
            checked = prefs.enableBackupProxyMirrors
        ) { on ->
            VerifiedStreamingServersStore.update(context) { it.copy(enableBackupProxyMirrors = on) }
        }

        SettingsSwitchRow(
            title = str.t("ריענון אוטומטי ממאגרי קוד פתוח רשמיים (כל 12 שעות)", "Auto-Refresh Official Open-Source Registries (12h)"),
            subtitle = str.t(
                "מושך רק מ-TeamPiped ו-Invidious הרשמיים שרתים עם זמינות 85%+ תחת מסנן אבטחה",
                "Fetches only 85%+ uptime HTTPS instances from official TeamPiped & Invidious registries"
            ),
            checked = prefs.enableLiveRegistryRefresh
        ) { on ->
            VerifiedStreamingServersStore.update(context) { it.copy(enableLiveRegistryRefresh = on) }
        }

        SettingsSwitchRow(
            title = str.t("גיבוי חוצה-קטלוג (Audius + Internet Archive)", "Cross-Catalog Open-Music Fallback (Audius + Archive.org)"),
            subtitle = str.t(
                "אם שיר חסום או נמחק מיוטיוב — מחפש אודיו רשמי תואם ב-Audius וב-Archive.org",
                "If blocked on YouTube, searches strict title+artist matches on Audius & Internet Archive"
            ),
            checked = prefs.enableOpenMusicFallback
        ) { on ->
            VerifiedStreamingServersStore.update(context) { it.copy(enableOpenMusicFallback = on) }
        }

        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    if (!isRefreshing) {
                        isRefreshing = true
                        vm.repo.forceRefreshVerifiedBackupServersNow { updated ->
                            liveStatus = updated
                            isRefreshing = false
                            vm.notifyStatus(
                                str.t(
                                    "רשימת שרתי הגיבוי רועננה: ${updated.pipedCount} Piped • ${updated.invidiousCount} Invidious • ${updated.cobaltCount} Cobalt",
                                    "Backup servers refreshed: ${updated.pipedCount} Piped • ${updated.invidiousCount} Invidious • ${updated.cobaltCount} Cobalt"
                                )
                            )
                        }
                    }
                },
                enabled = !isRefreshing && !state.settings.offlineMode,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.7f)),
                modifier = Modifier.weight(1.25f)
            ) {
                if (isRefreshing) {
                    CircularProgressIndicator(color = lgAccent(), strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(str.t("מרענן מאגרים...", "Refreshing..."), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                } else {
                    Icon(Icons.Rounded.Refresh, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(str.t("רענן מאגרים רשמיים", "Refresh Registries"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = {
                    vm.repo.clearBackupServerCooldowns()
                    liveStatus = vm.repo.getBackupServersStatus()
                    vm.notifyStatus(str.t("השהיות וזמני השרתים אופסו", "Server cooldowns & latency reset"))
                },
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, lgCardBg()),
                modifier = Modifier.weight(0.85f)
            ) {
                Text(str.t("אפס השהיות", "Reset Health"), color = SpotifyWhite, fontSize = 11.5.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun AdaptiveDeviceMasteringCard(
    state: UiState,
    vm: AppViewModel,
    anchorFullKey: String,
    anchorYMap: MutableMap<String, Int>,
    highlightedAnchorKey: String?,
    onOpenEqualizer: () -> Unit
) {
    val str = state.strings
    val isEn = str.isEn
    val s = state.settings
    val context = LocalContext.current
    val adaptiveAudioState by vm.audioEngine.adaptiveAudioState.collectAsState()
    val deviceAudioSpec = remember(adaptiveAudioState.detectedType, adaptiveAudioState.deviceName, isEn) {
        DeviceAudioTuningStore.buildUiSpec(adaptiveAudioState.detectedType, adaptiveAudioState.deviceName, isEn)
    }
    var showDeepHeadphoneTuning by remember { mutableStateOf(false) }

                    SettingsSectionCard(str.t("התאמת סאונד חכמה למכשיר המחובר (מונע צליל שטוח)", "Adaptive Device Sound Mastering (Fixes Flat Audio)"), anchorFullKey = anchorFullKey, anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                .background(lgHighlightTint()).padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(deviceAudioSpec.icon, null, tint = lgAccent(), modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(str.t("פלט שמע מזוהה כרגע:", "Active Detected Output:"), color = SpotifySubtle, fontSize = 11.sp)
                                    Text(adaptiveAudioState.badge(isEn), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            IconButton(onClick = { vm.audioEngine.refreshAdaptiveAudioOutput() }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Refresh, "Refresh", tint = lgAccent(), modifier = Modifier.size(18.dp))
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        SettingsSwitchRow(
                            title = str.t("התאם אוטומטית את הסאונד למכשיר המחובר", "Auto-Adapt Sound to Connected Device"),
                            subtitle = str.t("מאסטרינג 10 ערוצים + קומפרסור רב-תחומי והגנת עיוות לאוזניות, Bluetooth, DAC ורמקול", "10-band mastering + multi-band punch & safe limiter for Bluetooth, Wired, DAC & Speaker"),
                            checked = s.adaptiveAudioEnabled
                        ) { vm.updateSettings(s.copy(adaptiveAudioEnabled = it)) }

                        if (s.adaptiveAudioEnabled) {
                            Spacer(Modifier.height(8.dp))
                            if (!showDeepHeadphoneTuning) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(
                                        onClick = { showDeepHeadphoneTuning = true },
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, lgAccent()),
                                        modifier = Modifier.weight(1.1f)
                                    ) {
                                        Icon(Icons.Rounded.Tune, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(5.dp))
                                        Text(deviceAudioSpec.openTuningButtonLabel, color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    OutlinedButton(
                                        onClick = onOpenEqualizer,
                                        shape = RoundedCornerShape(50),
                                        border = BorderStroke(1.dp, lgCardBg()),
                                        modifier = Modifier.weight(0.75f)
                                    ) {
                                        Icon(Icons.Rounded.AutoAwesome, null, tint = lgAccent(), modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(str.t("שיפור שיר", "AI Sound"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                    }
                                }
                            } else {
                            Spacer(Modifier.height(6.dp))
                            Text(deviceAudioSpec.acousticTip, color = SpotifySubtle, fontSize = 11.5.sp, lineHeight = 16.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(str.t("פרופיל יצוא שמע:", "Audio Output Profile:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            AudioOutputProfileMode.entries.forEach { mode ->
                                val selected = s.audioOutputProfile == mode
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                        .background(if (selected) lgHighlightTint() else lgCardBg())
                                        .clickable { vm.updateSettings(s.copy(audioOutputProfile = mode)) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { vm.updateSettings(s.copy(audioOutputProfile = mode)) },
                                        colors = RadioButtonDefaults.colors(selectedColor = lgAccent())
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(mode.label(isEn), color = if (selected) lgAccent() else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(mode.desc(isEn), color = SpotifySubtle, fontSize = 11.sp)
                                    }
                                }
                                Spacer(Modifier.height(5.dp))
                            }

                            val clampedBass = s.adaptiveBassDepth.coerceIn(0f, deviceAudioSpec.maxSafeBass)
                            val clampedSpatial = s.adaptiveSpatialWidth.coerceIn(0f, deviceAudioSpec.maxSafeSpatial)

                            Spacer(Modifier.height(8.dp))
                            Text("${deviceAudioSpec.bassLabel}: ${(clampedBass * 100).toInt()}%", color = SpotifyWhite, fontSize = 13.sp)
                            Slider(
                                value = clampedBass,
                                onValueChange = { nv ->
                                    vm.updateSettings(s.copy(adaptiveBassDepth = nv))
                                    DeviceAudioTuningStore.saveForDevice(context, adaptiveAudioState.detectedType, adaptiveAudioState.deviceName, nv, s.adaptiveClarity, clampedSpatial)
                                },
                                valueRange = 0f..deviceAudioSpec.maxSafeBass,
                                colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent())
                            )

                            Text("${deviceAudioSpec.clarityLabel}: ${(s.adaptiveClarity * 100).toInt()}%", color = SpotifyWhite, fontSize = 13.sp)
                            Slider(
                                value = s.adaptiveClarity,
                                onValueChange = { nv ->
                                    vm.updateSettings(s.copy(adaptiveClarity = nv))
                                    DeviceAudioTuningStore.saveForDevice(context, adaptiveAudioState.detectedType, adaptiveAudioState.deviceName, clampedBass, nv, clampedSpatial)
                                },
                                valueRange = 0f..1f,
                                colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent())
                            )

                            Text("${deviceAudioSpec.spatialLabel}: ${(clampedSpatial * 100).toInt()}%", color = SpotifyWhite, fontSize = 13.sp)
                            Slider(
                                value = clampedSpatial,
                                onValueChange = { nv ->
                                    vm.updateSettings(s.copy(adaptiveSpatialWidth = nv))
                                    DeviceAudioTuningStore.saveForDevice(context, adaptiveAudioState.detectedType, adaptiveAudioState.deviceName, clampedBass, s.adaptiveClarity, nv)
                                },
                                valueRange = 0f..deviceAudioSpec.maxSafeSpatial,
                                colors = SliderDefaults.colors(thumbColor = lgAccent(), activeTrackColor = lgAccent())
                            )

                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    DeviceAudioTuningStore.saveForDevice(context, adaptiveAudioState.detectedType, adaptiveAudioState.deviceName, clampedBass, s.adaptiveClarity, clampedSpatial)
                                    showDeepHeadphoneTuning = false
                                    vm.notifyStatus(deviceAudioSpec.savedToastLabel)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(deviceAudioSpec.finishButtonLabel, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        showDeepHeadphoneTuning = false
                                        onOpenEqualizer()
                                    },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.6f)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(str.t("חזור לשיפור השיר", "Back to AI Sound"), color = lgAccent(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val def = DeviceAudioTuningStore.defaultPresetForDevice(adaptiveAudioState.detectedType)
                                        vm.updateSettings(s.copy(adaptiveBassDepth = def.bassDepth, adaptiveClarity = def.clarity, adaptiveSpatialWidth = def.spatialWidth))
                                        DeviceAudioTuningStore.saveForDevice(context, adaptiveAudioState.detectedType, adaptiveAudioState.deviceName, def.bassDepth, def.clarity, def.spatialWidth)
                                        vm.notifyStatus(str.t("אופס להגדרות האופטימליות של ${deviceAudioSpec.deviceShortName}", "Reset to ${deviceAudioSpec.deviceShortName} optimal"))
                                    },
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(1.dp, lgCardBg()),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(str.t("ערכים אופטימליים", "Optimal Preset"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            var savedProfilesTick by remember { mutableIntStateOf(0) }
                            val savedNamedProfiles = remember(savedProfilesTick, adaptiveAudioState.deviceName) {
                                DeviceAudioTuningStore.listSavedNamedDeviceProfiles(context)
                            }
                            if (savedNamedProfiles.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    str.t("פרופילי Bluetooth / מכשירים שמורים לפי שם (${savedNamedProfiles.size}):", "Saved Per-Device Named Profiles (${savedNamedProfiles.size}):"),
                                    color = SpotifySubtle,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.height(6.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    items(savedNamedProfiles, key = { it.first }) { (key, label) ->
                                        InputChip(
                                            selected = adaptiveAudioState.deviceName.equals(label, ignoreCase = true),
                                            onClick = {},
                                            label = { Text(label, fontSize = 11.5.sp) },
                                            trailingIcon = {
                                                Icon(
                                                    Icons.Rounded.Close,
                                                    "Delete Profile",
                                                    modifier = Modifier.size(15.dp).clickable {
                                                        DeviceAudioTuningStore.deleteSavedProfile(context, key)
                                                        savedProfilesTick++
                                                        vm.notifyStatus(str.t("נמחק פרופיל שמור: $label", "Deleted profile: $label"))
                                                    }
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                            }
                        }
                    }


}

@Composable
private fun FastSamplesLoadingCard(
    state: UiState,
    vm: AppViewModel,
    anchorFullKey: String,
    anchorYMap: MutableMap<String, Int>,
    highlightedAnchorKey: String?
) {
    SettingsAnchorBox(anchorFullKey, anchorYMap, highlightedAnchorKey) {
        SampleProvidersSettingsCard(state = state, vm = vm)
    }
}


@Composable
private fun HomeFeedCacheSettingsCard(
    state: UiState,
    vm: AppViewModel
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val cacheState by HomeFeedCacheManager.state.collectAsState()
    val prefs = cacheState.prefs

    LaunchedEffect(Unit) { HomeFeedCacheManager.ensureLoaded(context) }

    SettingsSectionCard(
        title = str.t(
            "שמירת המסך הראשי ורענון אוטומטי (חיסכון בקרדיטי AI)",
            "Home Screen Cache & Auto-Refresh (Save AI Credits)"
        )
    ) {
        SettingsSwitchRow(
            title = str.t("שמור את המסך הראשי במטמון (מומלץ)", "Cache Home Screen Between Launches (Recommended)"),
            subtitle = str.t(
                "טוען את מסך הבית מיידית מהזיכרון בלי לבזבז קרדיטי AI בכל הפעלה מחדש",
                "Restores Home instantly from disk without spending AI credits on every launch"
            ),
            checked = prefs.cacheEnabled
        ) { enabled ->
            HomeFeedCacheManager.updatePrefs(context) { it.copy(cacheEnabled = enabled) }
            vm.notifyStatus(
                if (enabled) str.t("שמירת המסך הראשי הופעלה", "Home Screen caching enabled")
                else str.t("שמירת המסך הראשי כובתה", "Home Screen caching disabled")
            )
        }

        if (prefs.cacheEnabled) {
            SettingsSwitchRow(
                title = str.t("שמור גם מדפי גלילה אינסופית (AI)", "Also Cache Infinite AI Feed Sections"),
                subtitle = str.t(
                    "שומר עד 12 מדפי המלצות AI שנטענו בגלילה למניעת קריאות חוזרות",
                    "Saves up to 12 scrolled AI sections so scrolling doesn't re-spend credits"
                ),
                checked = prefs.saveInfiniteSections
            ) { enabled ->
                HomeFeedCacheManager.updatePrefs(context) { it.copy(saveInfiniteSections = enabled) }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = str.t("כל כמה זמן לרענן את המסך הראשי אוטומטית:", "Auto-refresh Home Screen every:"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                items(HomeFeedRefreshInterval.entries, key = { it.name }) { interval ->
                    val sel = prefs.refreshInterval == interval
                    FilterChip(
                        selected = sel,
                        onClick = {
                            HomeFeedCacheManager.updatePrefs(context) { it.copy(refreshInterval = interval) }
                            vm.notifyStatus(
                                str.t(
                                    "תדירות רענון מסך הבית עודכנה: ${interval.labelHe}",
                                    "Home refresh interval: ${interval.labelEn}"
                                )
                            )
                        },
                        label = { Text(interval.label(isEn), fontSize = 11.5.sp) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            val lastUpdated = HomeFeedCacheManager.formatRelativeLastUpdated(cacheState.lastSavedAtMs, isEn)
            val nextRefresh = HomeFeedCacheManager.formatNextRefreshRemaining(cacheState.lastSavedAtMs, prefs, isEn)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(lgCardBg())
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("עודכן לאחרונה:", "Last updated:"), color = SpotifySubtle, fontSize = 11.5.sp)
                    Text(lastUpdated, color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(str.t("רענון אוטומטי הבא:", "Next auto-refresh:"), color = SpotifySubtle, fontSize = 11.5.sp)
                    Text(nextRefresh, color = lgAccent(), fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                if (cacheState.cachedFilesCount > 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(str.t("גודל מטמון בית:", "Home cache size:"), color = SpotifySubtle, fontSize = 11.sp)
                        Text(
                            "${cacheState.cacheSizeKb} KB (${cacheState.cachedFilesCount})",
                            color = SpotifySubtle,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        vm.refreshHomeContent(forceRefresh = true)
                        vm.notifyStatus(str.t("מרענן את המסך הראשי עכשיו...", "Refreshing Home Screen now..."))
                    },
                    enabled = !state.isLoadingHome && !state.settings.offlineMode,
                    colors = ButtonDefaults.buttonColors(containerColor = lgAccent(), contentColor = lgOnAccent()),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.weight(1.2f)
                ) {
                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        str.t("רענן בית עכשיו", "Refresh Home"),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = {
                        HomeFeedCacheManager.clearAllCachedSnapshots(context)
                        vm.notifyStatus(str.t("מטמון המסך הראשי נוקה", "Home Screen cache cleared"))
                    },
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, lgCardBg()),
                    modifier = Modifier.weight(0.85f)
                ) {
                    Text(str.t("נקה מטמון", "Clear"), color = SpotifyWhite, fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun LiveTopPillAndHomeFeedCard(
    state: UiState,
    vm: AppViewModel,
    anchorFullKey: String,
    anchorYMap: MutableMap<String, Int>,
    highlightedAnchorKey: String?,
    onOpenAmbientSoundscapes: () -> Unit
) {
    val str = state.strings
    val s = state.settings

                    SettingsSectionCard(str.t("פס שליטה עליון חי וממשק", "Live Top Media Pill & Interface"), anchorFullKey = anchorFullKey, anchorYMap = anchorYMap, highlightedKey = highlightedAnchorKey) {
                        SettingsSwitchRow(
                            title = str.t("פס שליטה עליון חי (HyperIsland / Now Bar)", "Live Top Media Pill (HyperIsland / Now Bar)"),
                            subtitle = str.t("מציג את השיר, העטיפה וגלי הקול בקפסולה העליונה ובמסך הנעילה", "Shows artwork, waveform & playback controls in the top pill & lockscreen"),
                            checked = s.enableTopMediaPill
                        ) { vm.updateSettings(s.copy(enableTopMediaPill = it)) }
                        SettingsSwitchRow(str.t("הצג כפתור + בסרגל התחתון", "Show Create (+) Nav Button"), "", s.showCreateNavButton) { vm.updateSettings(s.copy(showCreateNavButton = it)) }
                        SettingsSwitchRow(str.t("פיד AI אינסופי במסך הבית", "Infinite AI Home Feed"), "", s.infiniteAiHome) { vm.updateSettings(s.copy(infiniteAiHome = it)) }
                        SettingsSwitchRow(str.t("הצג פלייליסטים מוכנים מיוטיוב בבית", "Show YouTube Playlists on Home"), "", s.showYoutubePlaylistsHome) { vm.updateSettings(s.copy(showYoutubePlaylistsHome = it)) }
                        SettingsSwitchRow(str.t("מצב נהיגה (כפתורים גדולים)", "Car Mode Large Controls"), "", s.carModeOptimized) { vm.updateSettings(s.copy(carModeOptimized = it)) }
                        SettingsSwitchRow(str.t("הצג שירים לא זמינים באפור", "Show Unplayable Songs"), str.t("במצב אופליין — מציג שירים שלא הורדו באפור במקום להסתירם", "In Offline Mode — dims unavailable songs instead of hiding them"), s.showUnplayableSongs) { vm.updateSettings(s.copy(showUnplayableSongs = it)) }
                    
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = onOpenAmbientSoundscapes,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, lgAccent().copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Spa, null, tint = lgAccent(), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(str.t("פתח צלילי רקע ואווירה (גשם, ים, קפה)", "Open Ambient Soundscapes (Rain, Ocean, Cafe)"), color = SpotifyWhite, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
}

@Composable
private fun QuickSettingsChip(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    Row(
        modifier = modifier
            .then(
                if (lg.isActive) {
                    Modifier
                        .liquidGlassCard(cornerRadius = 50.dp, tintStrength = 0.22f)
                        .liquidGlassClickable(cornerRadius = 50.dp, onClick = onClick)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(lgSurfaceBg())
                        .clickable(onClick = onClick)
                        .padding(horizontal = 10.dp, vertical = 11.dp)
                }
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = SpotifyWhite, fontSize = if (lg.isActive) 12.sp else 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SettingsNavTile(icon: ImageVector, title: String, subtitle: String, isEn: Boolean, onClick: () -> Unit) {
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) {
                    Modifier
                        .liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.22f)
                        .liquidGlassClickable(cornerRadius = 20.dp, onClick = onClick)
                } else {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(lgSurfaceBg())
                        .clickable(onClick = onClick)
                }
            )
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(
                if (lg.isActive) accent.copy(alpha = 0.14f) else lgCardBg()
            ),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (subtitle.isNotBlank()) Text(subtitle, color = SpotifySubtle, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, null, tint = if (lg.isActive) SpotifyWhite.copy(alpha = 0.52f) else SpotifyMuted)
    }
}

@Composable
private fun SettingsAnchorBox(
    fullKey: String,
    anchorYMap: MutableMap<String, Int>,
    highlightedKey: String?,
    content: @Composable () -> Unit
) {
    val isHighlighted = highlightedKey == fullKey
    val borderColor by animateColorAsState(
        targetValue = if (isHighlighted) lgAccent() else Color.Transparent,
        animationSpec = tween(durationMillis = 360),
        label = "settings_anchor_highlight"
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                anchorYMap[fullKey] = coords.positionInParent().y.toInt()
            }
            .then(
                if (borderColor != Color.Transparent) {
                    Modifier.border(1.8.dp, borderColor, RoundedCornerShape(16.dp))
                } else Modifier
            )
    ) {
        content()
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    anchorFullKey: String = "",
    anchorYMap: MutableMap<String, Int>? = null,
    highlightedKey: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val isHighlighted = anchorFullKey.isNotBlank() && highlightedKey == anchorFullKey
    val borderColor by animateColorAsState(
        targetValue = if (isHighlighted) lgAccent() else Color.Transparent,
        animationSpec = tween(durationMillis = 360),
        label = "settings_card_highlight"
    )
    val baseMod = if (anchorFullKey.isNotBlank() && anchorYMap != null) {
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                anchorYMap[anchorFullKey] = coords.positionInParent().y.toInt()
            }
    } else {
        Modifier.fillMaxWidth()
    }
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    Card(
        modifier = baseMod.then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp, tintStrength = 0.20f) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        border = if (borderColor != Color.Transparent) BorderStroke(1.8.dp, borderColor) else null,
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else lgSurfaceBg())
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(title, color = accent, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val lg = LocalLiquidGlass.current
    val accent = if (lg.isActive) lg.resolvedAccent else lgAccent()
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle.isNotBlank()) Text(subtitle, color = SpotifySubtle, fontSize = 11.5.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF070A0F), checkedTrackColor = accent))
    }
}

@Composable
private fun QualityRow(title: String, options: List<AudioQuality>, current: AudioQuality, isEn: Boolean, source: StreamSource, onSelect: (AudioQuality) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(options) { q ->
                FilterChip(selected = current == q, onClick = { onSelect(q) }, label = { Text(q.shortLabel(isEn, source), fontSize = 11.5.sp) })
            }
        }
    }
}

private fun openDeveloperSupportEmail(
    context: Context,
    isEn: Boolean,
    onFeedback: (String) -> Unit
) {
    val devEmail = "graphicsar21@gmail.com"
    val subject = if (isEn) "OmniBeat Support / Bug Report" else "פנייה למפתח OmniBeat / דיווח על בעיה"
    val deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    val installedVer = AppAutoUpdaterEngine.installedVersionName(context)
    val body = if (isEn) {
        "Hi developer,\n\nDescribe the issue here:\n\n---\nApp: OmniBeat v$installedVer\nDevice: $deviceInfo\n"
    } else {
        "היי,\n\nתיאור הבעיה:\n\n---\nאפליקציה: OmniBeat v$installedVer\nמכשיר: $deviceInfo\n"
    }

    val mailtoUri = Uri.parse(
        "mailto:$devEmail?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
    )
    val sendToIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    val openedDirect = runCatching {
        context.startActivity(sendToIntent)
        true
    }.getOrDefault(false)
    if (openedDirect) return

    val fallbackIntent = Intent(Intent.ACTION_SEND).apply {
        type = "message/rfc822"
        putExtra(Intent.EXTRA_EMAIL, arrayOf(devEmail))
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    val openedChooser = runCatching {
        val chooser = Intent.createChooser(
            fallbackIntent,
            if (isEn) "Send email to developer" else "שלח מייל למפתח"
        )
        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
        true
    }.getOrDefault(false)
    if (openedChooser) return

    runCatching {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Developer Email", devEmail))
    }
    onFeedback(
        if (isEn) "No email app found — copied $devEmail to clipboard"
        else "לא נמצאה אפליקציית מייל — הכתובת $devEmail הועתקה ללוח"
    )
}
