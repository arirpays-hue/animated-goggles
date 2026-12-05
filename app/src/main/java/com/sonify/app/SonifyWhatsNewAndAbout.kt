@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File

enum class WhatsNewCategoryTag(
    val labelHe: String,
    val labelEn: String,
    val accentColor: Color
) {
    NEW("חדש", "New", Color(0xFF1DB954)),
    SPEED("מהירות", "Speed", Color(0xFF38BDF8)),
    FIX("תיקון", "Fix", Color(0xFFFBBF24)),
    DESIGN("ממשק", "UI", Color(0xFFC084FC));

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

data class WhatsNewHighlight(
    val icon: ImageVector,
    val titleHe: String,
    val titleEn: String,
    val descHe: String,
    val descEn: String,
    val tag: WhatsNewCategoryTag = WhatsNewCategoryTag.NEW
) {
    fun title(isEn: Boolean): String = if (isEn) titleEn else titleHe
    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe
}

data class WhatsNewVersionRelease(
    val versionCodeLabel: String,
    val badgeHe: String,
    val badgeEn: String,
    val summaryHe: String,
    val summaryEn: String,
    val isLatest: Boolean = false,
    val items: List<WhatsNewHighlight>
) {
    fun badge(isEn: Boolean): String = if (isEn) badgeEn else badgeHe
    fun summary(isEn: Boolean): String = if (isEn) summaryEn else summaryHe
}

/**
 * Tracks installed app updates and powers both:
 * 1) The floating "What's New" popup automatically shown once after a new update is installed.
 * 2) The full version-grouped "What's New" changelog section inside the About settings screen.
 *
 * Automatically filters out automated CI/GitHub boilerplate (e.g. "Direct APK download",
 * "signed with persistent key", "Commit: <hash>") so no raw gibberish is ever shown to users.
 */
object SonifyWhatsNewManager {
    private const val PREF_NAME = "sonify_whats_new_v1"
    private const val KEY_LAST_SEEN_FP = "last_seen_build_fp"
    private const val KEY_LATEST_REMOTE_NOTES = "latest_remote_release_notes"
    private const val KEY_LATEST_REMOTE_TAG = "latest_remote_release_tag"

    const val RELEASE_TITLE_HE = "מה חדש באפליקציה"
    const val RELEASE_TITLE_EN = "What's New in Sonify"

    private const val WHATS_NEW_CONTENT_REV = "rev_2026_12_real_hd_ambient_v5"

    private val CI_GIBBERISH_TOKENS = listOf(
        "direct apk",
        "signed with persistent key",
        "in-place update",
        "github actions",
        "auto-generated",
        "automatic build",
        "workflow run",
        "full changelog:",
        "compare/",
        "sha256",
        "checksum",
        "commit:"
    )

    /**
     * Strips GitHub Actions / CI metadata, commit hashes, markdown backticks & raw URLs.
     * Returns an empty string if the text contains only technical CI boilerplate.
     */
    fun sanitizeReleaseNotes(raw: String): String {
        if (raw.isBlank()) return ""
        val cleanedLines = raw
            .replace("\r\n", "\n")
            .lines()
            .map { line ->
                line
                    .replace(Regex("`+"), "")
                    .replace(Regex("https?://\\S+"), "")
                    .replace(Regex("(?i)\\bcommit\\s*:?\\s*[0-9a-f]{6,40}\\b"), "")
                    .replace(Regex("\\b[0-9a-f]{10,40}\\b"), "")
                    .replace(Regex("^\\s*[#*>-]+\\s*"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
            }
            .filter { line ->
                if (line.length < 4) return@filter false
                val low = line.lowercase()
                if (CI_GIBBERISH_TOKENS.any { token -> low.contains(token) }) return@filter false
                val letterCount = line.count { it.isLetter() }
                letterCount >= 4
            }

        val joined = cleanedLines.joinToString("\n").trim()
        val totalLetters = joined.count { it.isLetter() }
        return if (totalLetters >= 12) joined.take(420) else ""
    }

    private fun buildSequentialVersionLabels(installedVer: String): List<String> {
        val clean = installedVer.trim().removePrefix("v").removePrefix("V")
        val nums = Regex("\\d+").findAll(clean).mapNotNull { it.value.toIntOrNull() }.toList()
        val major = nums.getOrElse(0) { 12 }
        val minor = nums.getOrElse(1) { 2 }

        fun stepBack(steps: Int): String {
            var ma = major
            var mi = minor - steps
            while (mi < 0 && ma > 1) {
                ma -= 1
                mi += 10
            }
            mi = mi.coerceAtLeast(0)
            return "v$ma.$mi"
        }

        val latestLabel = if (clean.isNotBlank()) "v$clean" else "v12.2"
        return listOf(
            latestLabel,
            stepBack(1),
            stepBack(2),
            stepBack(3)
        )
    }

    fun versionHistory(installedVer: String = AppAutoUpdaterEngine.CURRENT_APP_VERSION): List<WhatsNewVersionRelease> {
        val labels = buildSequentialVersionLabels(installedVer)
        return listOf(
            WhatsNewVersionRelease(
                versionCodeLabel = labels[0],
                badgeHe = "גרסה נוכחית",
                badgeEn = "Current",
                summaryHe = "דגימות שירים מיידיות, שירותי הזרמה מלאים וחלון עדכונים מסודר",
                summaryEn = "Instant song samples, full streaming services & clean versioned changelog",
                isLatest = true,
                items = listOf(
                    WhatsNewHighlight(
                        icon = Icons.Rounded.LocalFireDepartment,
                        titleHe = "רגעי שיא אמיתיים בדגימות שירים + ספקים מהירים",
                        titleEn = "True Song Peak Moments + Ultra-Fast Samples",
                        descHe = "דגימות השירים מזהות אוטומטית את רגע השיא האמיתי בכל שיר לפי מפת הקטעים הכי מושמעים ביוטיוב והפזמון ממילים מסונכרנות — ונטענות מראש ברקע כדי שכל החלקה תיפתח מיד בשיא השיר.",
                        descEn = "Song samples now automatically pinpoint each song's true climax using YouTube Most Replayed heatmaps and synced-lyrics chorus detection, pre-warmed ahead so every swipe opens right at the peak.",
                        tag = WhatsNewCategoryTag.SPEED
                    ),
                    WhatsNewHighlight(
                        icon = Icons.Rounded.HighQuality,
                        titleHe = "שירותי הזרמה מלאים ושחזור כל ההגדרות",
                        titleEn = "Full Streaming Services & Restored Settings",
                        descHe = "הוחזרו כל כרטיסי הסאונד, שירותי ההזרמה, פיד מסך הבית האינסופי וכפתור צלילי הרקע, לצד קטגוריות מסודרות של פיצ'רים ותכונות ואודות.",
                        descEn = "Restored every sound & UI card, Streaming Services (YouTube, InnerTube Turbo & Subsonic), Infinite Home Feed, Ambient Soundscapes & smooth Back navigation.",
                        tag = WhatsNewCategoryTag.FIX
                    ),
                    WhatsNewHighlight(
                        icon = Icons.Rounded.Spa,
                        titleHe = "צלילי רקע אמיתיים באיכות סטודיו HD (ונשמרים לאופליין)",
                        titleEn = "Real Studio HD Ambient Soundscapes (Offline Cache)",
                        descHe = "הוחלף הסינתיסייזר בהקלטות אמיתיות באיכות גבוהה של גשם, סופת רעמים, גלי ים, אח בוערת, בית קפה ויער לילה — מתנגן במקביל למוזיקה, נשמר אוטומטית לאופליין וכולל טיימר כיבוי עדין.",
                        descEn = "Replaced synthetic noise with real HD field recordings of rain, thunderstorm, ocean waves, crackling fireplace, coffee shop & night forest—layers behind music, auto-caches offline & includes fade-out timer.",
                        tag = WhatsNewCategoryTag.NEW
                    ),
                    WhatsNewHighlight(
                        icon = Icons.Rounded.ViewAgenda,
                        titleHe = "חלון מה חדש נקי ומחולק לפי גרסאות",
                        titleEn = "Clean Versioned What's New Changelog",
                        descHe = "רשימת החידושים מסודרת כעת לפי גרסאות עם תגיות ברורות וללא טקסט טכני מיותר מהשרת.",
                        descEn = "Changelogs are now grouped cleanly by version with clear category tags and zero raw CI/commit text.",
                        tag = WhatsNewCategoryTag.DESIGN
                    )
                )
            ),
            WhatsNewVersionRelease(
                versionCodeLabel = labels[1],
                badgeHe = "עדכון קודם",
                badgeEn = "Previous",
                summaryHe = "עדכונים ברקע, איפוס הגדרות אמיתי והתראות מערכת",
                summaryEn = "Background updates, full settings reset & real notifications",
                isLatest = false,
                items = listOf(
                    WhatsNewHighlight(
                        icon = Icons.Rounded.SystemUpdate,
                        titleHe = "הורדת עדכונים ברקע עם פס התקדמות",
                        titleEn = "Background Update Downloads + Live Progress",
                        descHe = "עדכוני האפליקציה ממשיכים לרדת ברקע גם כשיוצאים מהמסך, ללא לופ הורדות חוזר, עם התראת התקדמות חיה ולחיצה ישירה להתקנה בסיום.",
                        descEn = "Updates finish cleanly in the background with a live progress notification and one-tap install alert—no download loops.",
                        tag = WhatsNewCategoryTag.NEW
                    ),
                    WhatsNewHighlight(
                        icon = Icons.Rounded.RestartAlt,
                        titleHe = "איפוס הגדרות מלא וסינון תוכן פעיל",
                        titleEn = "Full Settings Reset & Live Filters",
                        descHe = "איפוס לברירת מחדל מאפס את כל המתגים והמאגרים תוך שמירה מלאה על הפלייליסטים, ההורדות ומפתח ה-API. מתגי תוכן בוטה ואודיו בלבד בפודקאסטים פועלים מיד.",
                        descEn = "Reset to Defaults resets every settings store while preserving playlists, downloads & API key, and Explicit / Audio-Only Podcast switches apply immediately.",
                        tag = WhatsNewCategoryTag.FIX
                    ),
                    WhatsNewHighlight(
                        icon = Icons.Rounded.NotificationsActive,
                        titleHe = "התראות אמיתיות וקיצורי דרך בסמל",
                        titleEn = "Real Notifications & App Icon Shortcuts",
                        descHe = "תמיכה מלאה בהרשאות התראות של אנדרואיד לשחרורים והופעות, לצד קיצורי דרך מהירים בלחיצה ארוכה על סמל האפליקציה.",
                        descEn = "Full Android notification permission handling for new releases & concerts, plus launcher long-press quick shortcuts.",
                        tag = WhatsNewCategoryTag.NEW
                    )
                )
            ),
            WhatsNewVersionRelease(
                versionCodeLabel = labels[2],
                badgeHe = "שדרוג מרכזי",
                badgeEn = "Major Update",
                summaryHe = "כרטיסיות אמן בדואטים, עדכון איכות הורדות וסאונד חכם",
                summaryEn = "Dual artist cards, bulk download quality refresh & smart audio",
                isLatest = false,
                items = listOf(
                    WhatsNewHighlight(
                        icon = Icons.Rounded.Group,
                        titleHe = "שתי כרטיסיות אמן בשיתופי פעולה",
                        titleEn = "Dual Artist Info Cards in Duets",
                        descHe = "שירים עם שני אמנים מבצעים מציגים כרטיסיית מידע נפרדת לכל אמן, כאשר אירועים חיים מוצגים לאמן הראשי בלבד.",
                        descEn = "Collaborations display separate info cards for both performing artists, with Live Events focused on the primary artist.",
                        tag = WhatsNewCategoryTag.NEW
                    ),
                    WhatsNewHighlight(
                        icon = Icons.Rounded.Sync,
                        titleHe = "עדכון כל ההורדות בשינוי איכות",
                        titleEn = "One-Tap Re-Download All Quality",
                        descHe = "בחירת איכות הורדה חדשה מציגה כפתור ייעודי שמחליף ומוריד מחדש את כל השירים השמורים לאופליין באיכות שנבחרה.",
                        descEn = "Changing offline download quality reveals a 1-tap button to refresh all downloaded tracks in the new bitrate.",
                        tag = WhatsNewCategoryTag.NEW
                    ),
                    WhatsNewHighlight(
                        icon = Icons.Rounded.QueueMusic,
                        titleHe = "תור השמעה חלק ללא היעלמות שירים",
                        titleEn = "Smooth Flicker-Free Queue Gestures",
                        descHe = "גרירה לשינוי סדר השירים והחלקה להסרה פועלות בצורה חלקה ומדויקת ללא היעלמות שורה.",
                        descEn = "Drag-to-reorder and swipe-to-remove in the queue now animate smoothly without flickering or disappearing rows.",
                        tag = WhatsNewCategoryTag.FIX
                    )
                )
            ),
            WhatsNewVersionRelease(
                versionCodeLabel = labels[3],
                badgeHe = "ליבה וביצועים",
                badgeEn = "Core Engine",
                summaryHe = "מנוע הזרמה מואץ, מעבדת אודיו וגיבוי מלא",
                summaryEn = "Turbo streaming, Audio Lab gestures & full JSON backup",
                isLatest = false,
                items = listOf(
                    WhatsNewHighlight(
                        icon = Icons.Rounded.Speed,
                        titleHe = "מנוע הזרמה והורדה מקבילית מהירה",
                        titleEn = "InnerTube Turbo & Parallel Downloads",
                        descHe = "מרוץ מקבילי בין שרתי ההזרמה והורדה במספר חיבורים במקביל לטעינת שירים והורדות מהירות יותר.",
                        descEn = "Parallel client racing and multi-range chunk downloads for instant song starts and faster offline saves.",
                        tag = WhatsNewCategoryTag.SPEED
                    ),
                    WhatsNewHighlight(
                        icon = Icons.Rounded.Equalizer,
                        titleHe = "סאונד מותאם למכשיר, שיפור AI ומעבדת ניגון",
                        titleEn = "Adaptive Device Sound, AI Enhance & Audio Lab",
                        descHe = "התאמה אוטומטית לאוזניות, רמקול ו-Bluetooth, אקולייזר 10 ערוצים, ניעור לדילוג, הפיכת מסך להשהיה וגיבוי מלא בקובץ JSON.",
                        descEn = "Auto-tuned sound profiles per device, 10-band EQ, Shake-to-Skip, Flip-to-Pause and 1-click JSON backup & restore.",
                        tag = WhatsNewCategoryTag.NEW
                    )
                )
            )
        )
    }

    fun currentHighlights(): List<WhatsNewHighlight> =
        versionHistory().first().items

    fun saveRemoteReleaseNotes(context: Context, tagName: String, notes: String) {
        val cleanNotes = sanitizeReleaseNotes(notes)
        val editor = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
        if (cleanNotes.isBlank()) {
            // Clear any stale CI gibberish so it never shows up again
            editor.remove(KEY_LATEST_REMOTE_TAG).remove(KEY_LATEST_REMOTE_NOTES).apply()
            return
        }
        editor
            .putString(KEY_LATEST_REMOTE_TAG, tagName.trim())
            .putString(KEY_LATEST_REMOTE_NOTES, cleanNotes)
            .apply()
    }

    fun getRemoteReleaseNotes(context: Context): Pair<String, String>? {
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val rawNotes = sp.getString(KEY_LATEST_REMOTE_NOTES, "").orEmpty()
        val cleanNotes = sanitizeReleaseNotes(rawNotes)
        if (cleanNotes.isBlank()) {
            if (rawNotes.isNotBlank()) {
                sp.edit().remove(KEY_LATEST_REMOTE_TAG).remove(KEY_LATEST_REMOTE_NOTES).apply()
            }
            return null
        }
        val tag = sp.getString(KEY_LATEST_REMOTE_TAG, "").orEmpty().trim()
        return tag to cleanNotes
    }

    fun installedBuildFingerprint(context: Context): String {
        val appCtx = context.applicationContext
        val verName = AppAutoUpdaterEngine.installedVersionName(appCtx)
        val verCode = AppAutoUpdaterEngine.installedVersionCode(appCtx)
        val pkgInfo = runCatching {
            val pm = appCtx.packageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(appCtx.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(appCtx.packageName, 0)
            }
        }.getOrNull()
        val apkFile = runCatching {
            val path = appCtx.applicationInfo?.sourceDir.orEmpty()
            if (path.isBlank()) null else File(path).takeIf { it.exists() }
        }.getOrNull()
        val apkSize = apkFile?.length() ?: 0L
        val lastUpdate = pkgInfo?.lastUpdateTime ?: (apkFile?.lastModified() ?: 0L)
        return "$verName|$verCode|$apkSize|$lastUpdate|$WHATS_NEW_CONTENT_REV"
    }

    fun shouldShowAfterUpdate(context: Context): Boolean {
        val appCtx = context.applicationContext
        val sp = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val seen = sp.getString(KEY_LAST_SEEN_FP, "").orEmpty()
        val current = installedBuildFingerprint(appCtx)
        return seen != current
    }

    fun markSeen(context: Context) {
        val appCtx = context.applicationContext
        val current = installedBuildFingerprint(appCtx)
        appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAST_SEEN_FP, current)
            .apply()
    }
}

@Composable
private fun WhatsNewHighlightItemRow(
    item: WhatsNewHighlight,
    isEn: Boolean
) {
    val tagColor = item.tag.accentColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(SpotifyCard)
            .padding(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(tagColor.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(item.icon, null, tint = tagColor, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.title(isEn),
                    color = SpotifyWhite,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(tagColor.copy(alpha = 0.18f))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = item.tag.label(isEn),
                        color = tagColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = item.desc(isEn),
                color = SpotifySubtle,
                fontSize = 11.5.sp,
                lineHeight = 16.5.sp
            )
        }
    }
}

@Composable
private fun WhatsNewVersionSectionBlock(
    release: WhatsNewVersionRelease,
    isEn: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
    showHeaderToggle: Boolean = true
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (release.isLatest) Color(0xFF15241C) else Color(0xFF171717))
            .animateContentSize()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (showHeaderToggle) Modifier.clickable(onClick = onToggle) else Modifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (release.isLatest) SpotifyGreen else SpotifyCard)
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = release.versionCodeLabel,
                            color = if (release.isLatest) Color.Black else SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 11.5.sp
                        )
                    }
                    Text(
                        text = release.badge(isEn),
                        color = if (release.isLatest) SpotifyGreen else SpotifySubtle,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = release.summary(isEn),
                    color = SpotifyWhite.copy(alpha = 0.88f),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (showHeaderToggle) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = if (release.isLatest) SpotifyGreen else SpotifySubtle,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(
                modifier = Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                release.items.forEach { item ->
                    WhatsNewHighlightItemRow(item = item, isEn = isEn)
                }
            }
        }
    }
}

/**
 * Floating "What's New" dialog that automatically pops up once after an update is installed,
 * or on demand from the About screen. Cleanly divided by versions with zero CI gibberish!
 */
@Composable
fun SonifyWhatsNewFloatingDialog(
    state: UiState,
    forceShow: Boolean = false,
    onDismiss: () -> Unit = {}
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    var autoVisible by remember { mutableStateOf(false) }

    LaunchedEffect(forceShow) {
        if (!forceShow && SonifyWhatsNewManager.shouldShowAfterUpdate(context)) {
            autoVisible = true
        }
    }

    val visible = forceShow || autoVisible
    if (!visible) return

    val installedVer = remember(context) { AppAutoUpdaterEngine.installedVersionName(context) }
    val releases = remember(installedVer) { SonifyWhatsNewManager.versionHistory(installedVer) }
    val remoteNotes = remember(context) { SonifyWhatsNewManager.getRemoteReleaseNotes(context) }
    var selectedTab by remember(installedVer) { mutableStateOf(releases.firstOrNull()?.versionCodeLabel ?: "ALL") }

    fun dismissAndAck() {
        SonifyWhatsNewManager.markSeen(context)
        autoVisible = false
        onDismiss()
    }

    Dialog(
        onDismissRequest = { dismissAndAck() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 650.dp),
            shape = RoundedCornerShape(24.dp),
            color = SpotifyDarkSurface,
            border = BorderStroke(1.2.dp, SpotifyGreen.copy(alpha = 0.45f)),
            shadowElevation = 18.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header banner
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF153826), Color(0xFF1A2332))
                            )
                        )
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(SpotifyGreen.copy(alpha = 0.22f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = if (isEn) SonifyWhatsNewManager.RELEASE_TITLE_EN else SonifyWhatsNewManager.RELEASE_TITLE_HE,
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 17.sp
                                )
                                Text(
                                    text = "Sonify v$installedVer • a.r. graphics",
                                    color = SpotifyGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.5.sp
                                )
                            }
                        }
                        IconButton(
                            onClick = { dismissAndAck() },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Rounded.Close, "Close", tint = SpotifySubtle, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // Version Filter Chips Bar
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(releases, key = { it.versionCodeLabel }) { rel ->
                        val active = selectedTab == rel.versionCodeLabel
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (active) SpotifyGreen else SpotifyCard)
                                .clickable { selectedTab = rel.versionCodeLabel }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (rel.isLatest) {
                                    "${rel.versionCodeLabel} • ${str.t("אחרונה", "Latest")}"
                                } else {
                                    rel.versionCodeLabel
                                },
                                color = if (active) Color.Black else SpotifyWhite,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    item(key = "ALL") {
                        val active = selectedTab == "ALL"
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (active) SpotifyGreen else SpotifyCard)
                                .clickable { selectedTab = "ALL" }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = str.t("כל הגרסאות", "All Versions"),
                                color = if (active) Color.Black else SpotifyWhite,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Scrollable Version Changelog
                val visibleReleases = remember(releases, selectedTab) {
                    if (selectedTab == "ALL") releases
                    else releases.filter { it.versionCodeLabel == selectedTab }.ifEmpty { releases.take(1) }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (remoteNotes != null && (selectedTab == "ALL" || selectedTab == releases.firstOrNull()?.versionCodeLabel)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF172D22))
                                .padding(12.dp)
                        ) {
                            Column {
                                Text(
                                    text = str.t("הערות שחרור ${remoteNotes.first}", "Release Notes ${remoteNotes.first}"),
                                    color = SpotifyGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = remoteNotes.second,
                                    color = SpotifyWhite.copy(alpha = 0.92f),
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }

                    visibleReleases.forEach { rel ->
                        WhatsNewVersionSectionBlock(
                            release = rel,
                            isEn = isEn,
                            expanded = true,
                            onToggle = {},
                            showHeaderToggle = false
                        )
                    }
                }

                // Bottom action button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 14.dp)
                ) {
                    Button(
                        onClick = { dismissAndAck() },
                        colors = ButtonDefaults.buttonColors(containerColor = SpotifyGreen, contentColor = Color.Black),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().height(46.dp)
                    ) {
                        Icon(Icons.Rounded.Check, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = str.t("מעולה, בוא נאזין!", "Awesome, Let's Listen!"),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full "אודות" (About) Settings Page:
 * - Version & Build Header
 * - App Auto-Updater Card (background downloads + progress & completion notifications)
 * - Version-Grouped "What's New" Accordion (+ Floating Popup Preview)
 * - "Having Issues? Talk to the Developer" button
 * - App Health & Diagnostics Card
 * - Developer Credit ("a.r. graphics") + Embedded A.R. graphics Lion Logo
 */
@Composable
fun SonifyAboutSectionContent(
    state: UiState,
    vm: AppViewModel,
    onOpenDeveloperEmail: () -> Unit
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val installedVer = remember(context) { AppAutoUpdaterEngine.installedVersionName(context) }
    val installedCode = remember(context) { AppAutoUpdaterEngine.installedVersionCode(context) }
    val releases = remember(installedVer) { SonifyWhatsNewManager.versionHistory(installedVer) }
    val remoteNotes = remember(context) { SonifyWhatsNewManager.getRemoteReleaseNotes(context) }
    var showWhatsNewPreview by remember { mutableStateOf(false) }
    var expandedVersions by remember(installedVer) {
        mutableStateOf(setOf(releases.firstOrNull()?.versionCodeLabel.orEmpty()))
    }

    // 1. App Version & Identity Hero Card
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.horizontalGradient(listOf(Color(0xFF142E20), SpotifyDarkSurface)))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SpotifyGreen.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.GraphicEq, null, tint = SpotifyGreen, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Sonify", color = SpotifyWhite, fontWeight = FontWeight.Black, fontSize = 20.sp)
                Text(
                    text = if (installedCode > 0L) {
                        str.t("גרסה מותקנת: v$installedVer (בנייה $installedCode)", "Installed Version: v$installedVer (Build $installedCode)")
                    } else {
                        str.t("גרסה מותקנת: v$installedVer", "Installed Version: v$installedVer")
                    },
                    color = SpotifyGreen,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp
                )
                Text(
                    text = str.t("נגן מוזיקה, פודקאסטים, קליפים ו-AI", "Music, Podcasts, Clips & AI Audio Engine"),
                    color = SpotifySubtle,
                    fontSize = 11.sp
                )
            }
        }
    }

    // 2. App Updates & Background Auto-Download Card
    AppAutoUpdaterSettingsCard(state = state, vm = vm)

    // 3. Version-Grouped "What's New" Changelog Card
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.NewReleases, null, tint = SpotifyGreen, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = if (isEn) SonifyWhatsNewManager.RELEASE_TITLE_EN else SonifyWhatsNewManager.RELEASE_TITLE_HE,
                            color = SpotifyGreen,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = str.t("מחולק לפי גרסאות (${releases.size})", "Grouped by version (${releases.size})"),
                            color = SpotifySubtle,
                            fontSize = 11.sp
                        )
                    }
                }
                TextButton(
                    onClick = { showWhatsNewPreview = true },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = str.t("חלון צף", "Popup"),
                        color = SpotifyGreen,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }

            if (remoteNotes != null) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF172D22))
                        .padding(10.dp)
                ) {
                    Text(
                        text = remoteNotes.second,
                        color = SpotifyWhite.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        lineHeight = 16.5.sp
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                releases.forEach { rel ->
                    val isExp = rel.versionCodeLabel in expandedVersions
                    WhatsNewVersionSectionBlock(
                        release = rel,
                        isEn = isEn,
                        expanded = isExp,
                        onToggle = {
                            expandedVersions = if (isExp) {
                                expandedVersions - rel.versionCodeLabel
                            } else {
                                expandedVersions + rel.versionCodeLabel
                            }
                        },
                        showHeaderToggle = true
                    )
                }
            }
        }
    }

    // 4. Developer Support Contact Button ("נתקלתם בבעיות? דברו עם המפתח")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(SpotifyDarkSurface)
            .clickable(onClick = onOpenDeveloperEmail)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(SpotifyCard),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Email, null, tint = SpotifyGreen, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = str.t("נתקלתם בבעיות? דברו עם המפתח", "Having issues? Talk to the developer"),
                color = SpotifyWhite,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp
            )
            Text(
                text = "graphicsar21@gmail.com",
                color = SpotifySubtle,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(if (isEn) Icons.Rounded.ChevronRight else Icons.Rounded.ChevronLeft, null, tint = SpotifyMuted)
    }

    // 5. App Diagnostics & Health Center
    AppDiagnosticsSettingsCard(state = state, vm = vm)

    // 6. Developer Credit Card + A.R. graphics Brand Logo
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.28f)),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0E1110))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = str.t("פותח ועוצב על ידי", "Developed & Designed by"),
                color = SpotifySubtle,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "a.r. graphics",
                color = SpotifyWhite,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.8.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(14.dp))
            ArGraphicsBrandLogo(height = 76.dp)
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Sonify v$installedVer • © a.r. graphics",
                color = SpotifyMuted,
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
    }

    if (showWhatsNewPreview) {
        SonifyWhatsNewFloatingDialog(
            state = state,
            forceShow = true,
            onDismiss = { showWhatsNewPreview = false }
        )
    }
}
