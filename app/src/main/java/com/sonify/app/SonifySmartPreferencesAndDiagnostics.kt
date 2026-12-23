@file:kotlin.OptIn(ExperimentalMaterial3Api::class)

package com.sonify.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class LikeIconStyle(val labelHe: String, val labelEn: String) {
    HEART_CLASSIC("לב קלאסי (♥)", "Classic Heart (♥)"),
    SPOTIFY_PLUS_CHECK("ספוטיפיי חדש (+ / ✓)", "Spotify Modern (+ / ✓)");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class TrackSwipeAction(val labelHe: String, val labelEn: String, val icon: ImageVector) {
    NONE("כבוי", "Off", Icons.Rounded.Block),
    ADD_TO_QUEUE("הוסף לתור", "Add to Queue", Icons.Rounded.QueueMusic),
    TOGGLE_LIKE("לייק / הסר לייק", "Like / Unlike", Icons.Rounded.Favorite),
    DOWNLOAD_OFFLINE("הורד לאופליין", "Download Offline", Icons.Rounded.Download),
    SNOOZE_30D("השהה ל-30 יום", "Snooze 30 Days", Icons.Rounded.Snooze);

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
}

enum class PerformanceMotionMode(val labelHe: String, val labelEn: String, val descHe: String, val descEn: String) {
    FULL_60FPS("מלא (60fps)", "Full (60fps)", "כל האנימציות, תנועת Canvas וגלילת כותרות", "All animations, Canvas motion & marquee"),
    BALANCED("מאוזן", "Balanced", "ממשק חלק בלי תנועת Canvas רציפה ברקע", "Smooth UI without continuous Canvas pulse"),
    BATTERY_SAVER("חיסכון בסוללה", "Battery Saver", "מכבה Canvas וגלילת טקסט לביצועים קלים במיוחד", "Disables Canvas & marquee for maximum battery");

    fun label(isEn: Boolean): String = if (isEn) labelEn else labelHe
    fun desc(isEn: Boolean): String = if (isEn) descEn else descHe
}

data class SonifySmartUxPrefs(
    val likeIconStyle: LikeIconStyle = LikeIconStyle.HEART_CLASSIC,
    val showDirectLikeOnRows: Boolean = true,
    val swipeRightAction: TrackSwipeAction = TrackSwipeAction.ADD_TO_QUEUE,
    val swipeLeftAction: TrackSwipeAction = TrackSwipeAction.TOGGLE_LIKE,
    val performanceMode: PerformanceMotionMode = PerformanceMotionMode.FULL_60FPS,
    val sessionAutoRestore: Boolean = true,
    val smartAutoOfflineOnLike: Boolean = false,
    val autoCheckNewReleasesWifi: Boolean = true
)

object SonifySmartPrefsStore {
    private const val PREF_NAME = "sonify_smart_ux_prefs_v1"

    private val _prefs = MutableStateFlow(SonifySmartUxPrefs())
    val prefs: StateFlow<SonifySmartUxPrefs> = _prefs.asStateFlow()

    @Volatile private var loaded = false

    fun ensureLoaded(context: Context): SonifySmartUxPrefs {
        if (loaded) return _prefs.value
        return reloadFromDisk(context)
    }

    fun reloadFromDisk(context: Context): SonifySmartUxPrefs {
        synchronized(this) {
            val p = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val likeStyle = runCatching {
                LikeIconStyle.valueOf(p.getString("like_style", LikeIconStyle.HEART_CLASSIC.name)!!)
            }.getOrDefault(LikeIconStyle.HEART_CLASSIC)
            val swipeR = runCatching {
                TrackSwipeAction.valueOf(p.getString("swipe_right", TrackSwipeAction.ADD_TO_QUEUE.name)!!)
            }.getOrDefault(TrackSwipeAction.ADD_TO_QUEUE)
            val swipeL = runCatching {
                TrackSwipeAction.valueOf(p.getString("swipe_left", TrackSwipeAction.TOGGLE_LIKE.name)!!)
            }.getOrDefault(TrackSwipeAction.TOGGLE_LIKE)
            val perf = runCatching {
                PerformanceMotionMode.valueOf(p.getString("perf_mode", PerformanceMotionMode.FULL_60FPS.name)!!)
            }.getOrDefault(PerformanceMotionMode.FULL_60FPS)

            val parsed = SonifySmartUxPrefs(
                likeIconStyle = likeStyle,
                showDirectLikeOnRows = p.getBoolean("row_direct_like", true),
                swipeRightAction = swipeR,
                swipeLeftAction = swipeL,
                performanceMode = perf,
                sessionAutoRestore = p.getBoolean("session_restore", true),
                smartAutoOfflineOnLike = p.getBoolean("auto_offline_like", false),
                autoCheckNewReleasesWifi = p.getBoolean("wifi_new_releases", true)
            )
            _prefs.value = parsed
            loaded = true
            return parsed
        }
    }

    fun update(context: Context, transform: (SonifySmartUxPrefs) -> SonifySmartUxPrefs): SonifySmartUxPrefs {
        val next = transform(ensureLoaded(context))
        _prefs.value = next
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
            .putString("like_style", next.likeIconStyle.name)
            .putBoolean("row_direct_like", next.showDirectLikeOnRows)
            .putString("swipe_right", next.swipeRightAction.name)
            .putString("swipe_left", next.swipeLeftAction.name)
            .putString("perf_mode", next.performanceMode.name)
            .putBoolean("session_restore", next.sessionAutoRestore)
            .putBoolean("auto_offline_like", next.smartAutoOfflineOnLike)
            .putBoolean("wifi_new_releases", next.autoCheckNewReleasesWifi)
            .apply()
        return next
    }

    fun likeIconVector(isLiked: Boolean, style: LikeIconStyle): ImageVector = when (style) {
        LikeIconStyle.HEART_CLASSIC -> if (isLiked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder
        LikeIconStyle.SPOTIFY_PLUS_CHECK -> if (isLiked) Icons.Rounded.CheckCircle else Icons.Rounded.AddCircleOutline
    }
}

/**
 * Smart Auto-Offline Helper: verifies Wi-Fi + Battery > 20% before auto-downloading liked tracks or synced playlists.
 */
object SmartAutoOfflineEngine {
    fun getBatteryPercent(context: Context): Int {
        return runCatching {
            val intent = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            if (level >= 0 && scale > 0) (level * 100) / scale else 100
        }.getOrDefault(100)
    }

    fun isSafeForAutoOffline(context: Context, repo: StreamRepository, settings: AppSettings): Boolean {
        if (settings.offlineMode || settings.dataSaver) return false
        if (!repo.isOnWifi()) return false
        return getBatteryPercent(context) >= 20
    }
}

// =====================================================================
// SETTINGS CARD 1: SMART UX, LIKE STYLE, SWIPE ACTIONS & PERFORMANCE
// =====================================================================
@Composable
fun SonifySmartUxSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val uxPrefs by SonifySmartPrefsStore.prefs.collectAsState()
    LaunchedEffect(Unit) { SonifySmartPrefsStore.ensureLoaded(context) }

    var expanded by remember { mutableStateOf(false) }
    val lg = LocalLiquidGlass.current

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Tune, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            str.t("התאמת כפתור לייק, מחוות החלקה וביצועים", "Like Style, Swipe Actions & Performance"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp
                        )
                        Text(
                            "${uxPrefs.likeIconStyle.label(isEn)} • ${uxPrefs.performanceMode.label(isEn)}",
                            color = SpotifyGreen,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = SpotifyWhite)
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    // 1. Like Button Style
                    Text(str.t("עיצוב כפתור הלייק באפליקציה:", "Like Button Style:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(LikeIconStyle.entries) { styleOpt ->
                            FilterChip(
                                selected = uxPrefs.likeIconStyle == styleOpt,
                                onClick = {
                                    SonifySmartPrefsStore.update(context) { it.copy(likeIconStyle = styleOpt) }
                                    vm.notifyStatus(styleOpt.label(isEn))
                                },
                                label = { Text(styleOpt.label(isEn), fontSize = 12.sp) }
                            )
                        }
                    }

                    SmartUxSwitchRow(
                        title = str.t("הצג כפתור לייק ישיר בכל שורת שיר", "Show Direct Like Button on Song Rows"),
                        subtitle = str.t("לייק בלחיצה אחת ברשימות, חיפוש ופלייליסטים", "1-tap like directly on every song row"),
                        checked = uxPrefs.showDirectLikeOnRows
                    ) { v -> SonifySmartPrefsStore.update(context) { it.copy(showDirectLikeOnRows = v) } }

                    HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 8.dp))

                    // 2. Track Row Swipe Actions
                    Text(str.t("מחווה בהחלקה ימינה על שיר:", "Swipe Right on Track Row:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(TrackSwipeAction.entries) { act ->
                            FilterChip(
                                selected = uxPrefs.swipeRightAction == act,
                                onClick = { SonifySmartPrefsStore.update(context) { it.copy(swipeRightAction = act) } },
                                label = { Text(act.label(isEn), fontSize = 11.5.sp) }
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(str.t("מחווה בהחלקה שמאלה על שיר:", "Swipe Left on Track Row:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(TrackSwipeAction.entries) { act ->
                            FilterChip(
                                selected = uxPrefs.swipeLeftAction == act,
                                onClick = { SonifySmartPrefsStore.update(context) { it.copy(swipeLeftAction = act) } },
                                label = { Text(act.label(isEn), fontSize = 11.5.sp) }
                            )
                        }
                    }

                    HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 8.dp))

                    // 3. Animation & Performance Profile
                    Text(str.t("פרופיל אנימציות וביצועים:", "Animation & Performance Profile:"), color = SpotifySubtle, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    PerformanceMotionMode.entries.forEach { pm ->
                        val sel = uxPrefs.performanceMode == pm
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp)
                                .then(
                                    if (lg.isActive) {
                                        Modifier.liquidGlassCard(
                                            cornerRadius = 14.dp,
                                            tintColor = if (sel) lgAccent() else Color.White,
                                            tintStrength = if (sel) 0.24f else 0.08f,
                                            activeGlow = sel
                                        )
                                    } else {
                                        Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (sel) omniBeatGlassSafeColor(Color(0xFF1A3A2E)) else SpotifyCard)
                                    }
                                )
                                .clickable { SonifySmartPrefsStore.update(context) { it.copy(performanceMode = pm) } }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = sel,
                                onClick = { SonifySmartPrefsStore.update(context) { it.copy(performanceMode = pm) } },
                                colors = RadioButtonDefaults.colors(selectedColor = SpotifyGreen)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(pm.label(isEn), color = if (sel) SpotifyGreen else SpotifyWhite, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(pm.desc(isEn), color = SpotifySubtle, fontSize = 11.sp)
                            }
                        }
                    }

                    HorizontalDivider(color = SpotifyCard, modifier = Modifier.padding(vertical = 8.dp))

                    // 4. Smart Automation Toggles
                    SmartUxSwitchRow(
                        title = str.t("שחזור סשן מדויק אחרי סגירת האפליקציה", "Auto-Restore Last Playback Session"),
                        subtitle = str.t("משחזר את השיר, התור והשנייה המדויקת בפתיחה הבאה", "Restores track, queue & exact timestamp on reopen"),
                        checked = uxPrefs.sessionAutoRestore
                    ) { v -> SonifySmartPrefsStore.update(context) { it.copy(sessionAutoRestore = v) } }

                    SmartUxSwitchRow(
                        title = str.t("הורדה אוטומטית חכמה לשירים שאהבת", "Smart Auto-Offline for Liked Songs"),
                        subtitle = str.t("מוריד אוטומטית ברקע (רק ב-Wi-Fi ובסוללה מעל 20%) כולל תמונת עטיפה", "Auto-downloads liked songs on Wi-Fi & battery > 20% with cover art"),
                        checked = uxPrefs.smartAutoOfflineOnLike
                    ) { v -> SonifySmartPrefsStore.update(context) { it.copy(smartAutoOfflineOnLike = v) } }

                    SmartUxSwitchRow(
                        title = str.t("בדיקת שחרורים חדשים ברקע ב-Wi-Fi", "Periodic Wi-Fi New-Releases Check"),
                        subtitle = str.t("מתריע פעם ביום ב-Wi-Fi כשאמן נעקב מוציא שיר חדש", "Checks followed artists once daily on Wi-Fi & notifies"),
                        checked = uxPrefs.autoCheckNewReleasesWifi
                    ) { v -> SonifySmartPrefsStore.update(context) { it.copy(autoCheckNewReleasesWifi = v) } }
                }
            }
        }
    }
}

@Composable
private fun SmartUxSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = SpotifyWhite, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = SpotifySubtle, fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(checkedThumbColor = lgOnAccent(), checkedTrackColor = lgAccent())
        )
    }
}

// =====================================================================
// SETTINGS CARD 2: APP HEALTH & DIAGNOSTICS CENTER
// =====================================================================
@Composable
fun AppDiagnosticsSettingsCard(
    state: UiState,
    vm: AppViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val str = state.strings
    val isEn = str.isEn
    val scope = rememberCoroutineScope()
    val quotaState by AiQuotaSaverStore.state.collectAsState()
    val adaptiveState by vm.audioEngine.adaptiveAudioState.collectAsState()
    LaunchedEffect(Unit) { AiQuotaSaverStore.ensureLoaded(context) }

    var expanded by remember { mutableStateOf(false) }
    var isCheckingReleases by remember { mutableStateOf(false) }

    val audioPermName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val hasAudioPerm = ContextCompat.checkSelfPermission(context, audioPermName) == PackageManager.PERMISSION_GRANTED
    val hasVideoPerm = DeviceVideoRepository.hasVideoPermission(context)
    val hasNotifPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    } else true

    val isWifi = remember(expanded) { vm.repo.isOnWifi() }
    val batteryPct = remember(expanded) { SmartAutoOfflineEngine.getBatteryPercent(context) }
    val offlineMb = remember(expanded, state.offlineTrackIds.size) { vm.repo.getOfflineSizeMb() }
    val coversCount = remember(expanded, state.offlineTrackIds.size) { OfflineArtworkStore.countSavedArtworks(context) }
    val cooldownSec = quotaState.cooldownSecondsRemaining()
    val lg = LocalLiquidGlass.current

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .then(if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 20.dp) else Modifier),
        shape = RoundedCornerShape(if (lg.isActive) 20.dp else 16.dp),
        colors = CardDefaults.cardColors(containerColor = if (lg.isActive) Color.Transparent else SpotifyDarkSurface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier.size(40.dp).clip(CircleShape).omniBeatGlassSafeBackground(SpotifyGreen.copy(alpha = 0.20f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.HealthAndSafety, null, tint = SpotifyGreen, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            str.t("מרכז אבחון ובריאות האפליקציה", "App Health & Diagnostics"),
                            color = SpotifyWhite,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 14.5.sp
                        )
                        Text(
                            str.t(
                                "${if (isWifi) "Wi-Fi" else "סלולר"} • סוללה $batteryPct% • ${state.offlineTrackIds.size} אופליין",
                                "${if (isWifi) "Wi-Fi" else "Cellular"} • Battery $batteryPct% • ${state.offlineTrackIds.size} offline"
                            ),
                            color = SpotifyGreen,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = SpotifyWhite)
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DiagnosticRow(
                        label = str.t("הרשאת קובצי שמע", "Audio Files Permission"),
                        ok = hasAudioPerm,
                        statusText = if (hasAudioPerm) str.t("פעיל", "Granted") else str.t("חסר", "Missing")
                    )
                    DiagnosticRow(
                        label = str.t("הרשאת קובצי וידאו", "Video Files Permission"),
                        ok = hasVideoPerm,
                        statusText = if (hasVideoPerm) str.t("פעיל", "Granted") else str.t("חסר / ידני", "Missing / Manual")
                    )
                    DiagnosticRow(
                        label = str.t("הרשאת התראות", "Notifications Permission"),
                        ok = hasNotifPerm,
                        statusText = if (hasNotifPerm) str.t("פעיל", "Granted") else str.t("כבוי", "Off")
                    )
                    DiagnosticRow(
                        label = str.t("מכסת AI API", "AI API Quota Status"),
                        ok = cooldownSec == 0,
                        statusText = if (cooldownSec == 0) str.t("זמין (${quotaState.savedCallsCount} קריאות נחסכו)", "Ready (${quotaState.savedCallsCount} saved)")
                        else str.t("המתנה ${cooldownSec}s", "Cooldown ${cooldownSec}s")
                    )
                    DiagnosticRow(
                        label = str.t("פלט שמע מחובר", "Active Audio Output"),
                        ok = true,
                        statusText = adaptiveState.deviceName
                    )
                    DiagnosticRow(
                        label = str.t("אחסון אופליין ועטיפות", "Offline Audio & Covers"),
                        ok = true,
                        statusText = "${String.format("%.1f", offlineMb)} MB • $coversCount ${str.t("עטיפות", "covers")}"
                    )

                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                    )
                                }
                            },
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, SpotifyGreen.copy(alpha = 0.65f)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Settings, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("תקן הרשאות", "Fix Permissions"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                if (isCheckingReleases) return@OutlinedButton
                                isCheckingReleases = true
                                scope.launch {
                                    val found = NewReleasesAutoChecker.checkIfDueOnWifi(
                                        context = context,
                                        followedArtists = state.followedArtists,
                                        settings = state.settings,
                                        repo = vm.repo,
                                        forceNow = true
                                    )
                                    isCheckingReleases = false
                                    vm.notifyStatus(
                                        if (found != null) str.t("נמצא שחרור חדש: ${found.artist} - ${found.title}", "New release: ${found.artist} - ${found.title}")
                                        else str.t("לא נמצאו שחרורים חדשים כרגע", "No new releases right now")
                                    )
                                }
                            },
                            enabled = !isCheckingReleases,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(1.dp, SpotifyCard),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.NotificationsActive, null, tint = SpotifyGreen, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(str.t("בדוק שחרורים", "Check Drops"), color = SpotifyWhite, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, ok: Boolean, statusText: String) {
    val lg = LocalLiquidGlass.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (lg.isActive) Modifier.liquidGlassCard(cornerRadius = 14.dp, tintStrength = 0.14f)
                else Modifier.clip(RoundedCornerShape(10.dp)).background(SpotifyCard)
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (ok) SpotifyGreen else Color(0xFFFFB74D),
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(label, color = SpotifyWhite, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            statusText,
            color = if (ok) SpotifyGreen else Color(0xFFFFB74D),
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
