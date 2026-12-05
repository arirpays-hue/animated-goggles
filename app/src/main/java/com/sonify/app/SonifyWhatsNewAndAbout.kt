@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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

data class WhatsNewHighlight(
    val icon: ImageVector,
    val titleHe: String,
    val titleEn: String,
    val descHe: String,
    val descEn: String
) {
    fun title(isEn: Boolean): String = if (isEn) titleEn else titleHe
    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe
}

/**
 * Tracks installed app updates and powers both:
 * 1) The floating "What's New" popup automatically shown once after a new update is installed.
 * 2) The full "What's New" changelog section inside the About settings screen.
 */
object SonifyWhatsNewManager {
    private const val PREF_NAME = "sonify_whats_new_v1"
    private const val KEY_LAST_SEEN_FP = "last_seen_build_fp"
    private const val KEY_LATEST_REMOTE_NOTES = "latest_remote_release_notes"
    private const val KEY_LATEST_REMOTE_TAG = "latest_remote_release_tag"

    const val RELEASE_TITLE_HE = "מה חדש בגרסה האחרונה"
    const val RELEASE_TITLE_EN = "What's New in This Version"

    private const val WHATS_NEW_CONTENT_REV = "rev_2026_12_samples_cdn_v2"

    fun currentHighlights(): List<WhatsNewHighlight> = listOf(
        WhatsNewHighlight(
            icon = Icons.Rounded.Bolt,
            titleHe = "ספקי דגימות שירים חדשים ומהירים בטירוף (0ms)",
            titleEn = "Ultra-Fast Multi-Provider Song Samples (0ms)",
            descHe = "דגימות השירים רצות כעת במקביל מול Deezer 30s CDN, Apple/iTunes CDN ו-InnerTube Turbo עם הורדה מוקדמת למטמון 0ms (נטען מהר יותר משירים רגילים!), כולל מסך הגדרות ספקים מלא ובדיקת מהירות חיה.",
            descEn = "Song samples now race Deezer 30s CDN, Apple/iTunes CDN & zero-probe InnerTube Turbo with 0ms local disk pre-caching (faster than full tracks!), plus full provider settings & live speed test."
        ),
        WhatsNewHighlight(
            icon = Icons.Rounded.HighQuality,
            titleHe = "שחזור מלא של כל ההגדרות, שירותי ההזרמה וצלילי הרקע",
            titleEn = "All Settings, Streaming Services & Soundscapes Restored",
            descHe = "הוחזרו כל כרטיסי הסאונד, שירותי ההזרמה (YouTube / InnerTube Turbo / Subsonic), פיד AI אינסופי במסך הבית, כפתור צלילי רקע וניווט Back חלק, לצד קטגוריות \"פיצ'רים ותכונות\" ו\"אודות\".",
            descEn = "Restored every sound & UI card, Streaming Services (YouTube / InnerTube Turbo / Subsonic), Infinite AI Home Feed, Ambient Soundscapes chip & smooth Back navigation alongside Features & About."
        ),
        WhatsNewHighlight(
            icon = Icons.Rounded.SystemUpdate,
            titleHe = "הורדת עדכונים ברקע + פס התקדמות והתראת התקנה",
            titleEn = "Background Update Downloads + Live Progress",
            descHe = "עדכונים יורדים ברקע גם כשיוצאים מהאפליקציה, ללא לופ הורדות חוזר, עם התראת התקדמות חיה ולחיצה ישירה להתקנה בסיום.",
            descEn = "Updates finish cleanly in the background with a live progress bar notification and one-tap install alert—no download loops."
        ),
        WhatsNewHighlight(
            icon = Icons.Rounded.RestartAlt,
            titleHe = "איפוס הגדרות אמיתי ומלא + תיקון תוכן בוטה ופודקאסטים",
            titleEn = "Full Settings Reset & Live Filter Enforcement",
            descHe = "איפוס ההגדרות מאפס כעת את כל המתגים והמאגרים (כולל ספקי דגימות והתאמות) תוך שמירה על פלייליסטים, הורדות ומפתח API, ומתגי תוכן בוטה ואודיו בלבד בפודקאסטים פועלים מיד.",
            descEn = "Reset to Defaults now resets every store across the app while keeping playlists, downloads & API key, and Explicit / Audio-Only Podcast filters apply immediately."
        ),
        WhatsNewHighlight(
            icon = Icons.Rounded.Group,
            titleHe = "שתי כרטיסיות אמן בדואטים + עדכון כל ההורדות + התראות",
            titleEn = "Dual Artist Cards, Re-Download All & Live Notifications",
            descHe = "דואטים מציגים מידע מלא על שני האמנים (אירועים חיים לראשי בלבד), שינוי איכות הורדה מאפשר לעדכן את כל ההורדות בלחיצה, ונוספו התראות אמיתיות וקיצורי דרך בסמל האפליקציה.",
            descEn = "Duets show full cards for both performers (Live Events for main artist only), 1-tap Re-Download All quality update, real Android notifications & launcher shortcuts."
        )
    )

    fun saveRemoteReleaseNotes(context: Context, tagName: String, notes: String) {
        val cleanNotes = notes.trim()
        if (cleanNotes.isBlank()) return
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_LATEST_REMOTE_TAG, tagName.trim())
            .putString(KEY_LATEST_REMOTE_NOTES, cleanNotes)
            .apply()
    }

    fun getRemoteReleaseNotes(context: Context): Pair<String, String>? {
        val sp = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val notes = sp.getString(KEY_LATEST_REMOTE_NOTES, "").orEmpty().trim()
        if (notes.isBlank()) return null
        val tag = sp.getString(KEY_LATEST_REMOTE_TAG, "").orEmpty().trim()
        return tag to notes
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

/**
 * Floating "What's New" dialog that automatically pops up once after an update is installed,
 * or on demand from the About screen.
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
    val highlights = remember { SonifyWhatsNewManager.currentHighlights() }
    val remoteNotes = remember(context) { SonifyWhatsNewManager.getRemoteReleaseNotes(context) }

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
                .heightIn(max = 620.dp),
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
                        .padding(horizontal = 20.dp, vertical = 18.dp)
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

                // Scrollable Highlights
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (remoteNotes != null && remoteNotes.second.length >= 12) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF172D22))
                                .padding(12.dp)
                        ) {
                            Column {
                                Text(
                                    text = str.t(
                                        "הערות שחרור ${remoteNotes.first}",
                                        "Release Notes ${remoteNotes.first}"
                                    ),
                                    color = SpotifyGreen,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = remoteNotes.second,
                                    color = SpotifyWhite.copy(alpha = 0.9f),
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }

                    highlights.forEach { item ->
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
                                    .background(SpotifyGreen.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(item.icon, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title(isEn),
                                    color = SpotifyWhite,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.desc(isEn),
                                    color = SpotifySubtle,
                                    fontSize = 11.5.sp,
                                    lineHeight = 16.sp
                                )
                            }
                        }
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
 * - Full "What's New in the Latest Version" Card (+ Preview Floating Popup)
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
    val highlights = remember { SonifyWhatsNewManager.currentHighlights() }
    val remoteNotes = remember(context) { SonifyWhatsNewManager.getRemoteReleaseNotes(context) }
    var showWhatsNewPreview by remember { mutableStateOf(false) }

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

    // 3. What's New in the Latest Version Card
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
                    Text(
                        text = if (isEn) SonifyWhatsNewManager.RELEASE_TITLE_EN else SonifyWhatsNewManager.RELEASE_TITLE_HE,
                        color = SpotifyGreen,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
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

            if (remoteNotes != null && remoteNotes.second.length >= 12) {
                Spacer(Modifier.height(6.dp))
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

            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                highlights.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SpotifyCard)
                            .padding(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(item.icon, null, tint = SpotifyGreen, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                        Spacer(Modifier.width(9.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title(isEn), color = SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(item.desc(isEn), color = SpotifySubtle, fontSize = 11.5.sp, lineHeight = 16.sp)
                        }
                    }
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
